package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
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
import android.util.Half
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.CopyOnWriteArraySet

/*
 * Unlock animations (Rohit, 2026-11-10: "Wonderland... craziness, physics, dynamism"). Home's
 * wallpaper hears the unlock 3 to 8 ms after the keyguard starts going away, so it starts covered
 * in thick liquid glass and plays one of these as Pixel brings its icons in on top. Impact, Vortex
 * and Plughole are real simulations: the drafts' own GLSL, run on a small offscreen GLES context on
 * the wallpaper's render thread; each frame's field is read back and the wallpaper's AGSL program
 * bends the Home photo with it. Burst is drawn from a model of a bursting film. Drafts:
 * work/unlock-round2 (live WebGL on his wallpaper), which he approved all four of.
 */

internal const val UNLOCK_TAG = "GestureUnlockLook"

/** Seconds of simulation time an unlock plays for; the last [UNLOCK_FADE] seconds ease into the plain photo. */
internal const val UNLOCK_END = 1.6f
internal const val UNLOCK_FADE = 0.3f

internal enum class UnlockLook(val storageValue: String, val displayName: String, val hint: String, val simulated: Boolean) {
    OFF("off", "Off", "Nothing plays as you unlock.", false),
    IMPACT(
        "impact", "Impact",
        "Your fingerprint hits the glass like a stone: rings of thick liquid glass race out, bounce off the edges and clear it.",
        true,
    ),
    PLUGHOLE(
        "plughole", "Plughole",
        "The sheet of liquid glass flows downhill into the fingerprint, piles up and drains away there.",
        true,
    ),
    BURST(
        "burst", "Burst",
        "The liquid film bursts open at five points; fat rims of glass race out and merge until it is gone.",
        false,
    ),
    // Whole-screen only (it needs a picture of Home): the wallpaper has no version of it.
    SHATTER(
        "shatter", "Shatter",
        "Home lies under thick frosted glass; your fingerprint cracks it and the shards fly at you, tumbling, and melt into drops of glass.",
        false,
    ),
    HOMECOMING(
        "homecoming", "Homecoming",
        "The glass pulls back into your fingerprint as one drop, which splits into a drop for every app; each lands on its icon and soaks in.",
        false,
    ),
    // Round six (2026-11-10): neither is glass or liquid. One program each over Home's picture.
    WHIPLASH(
        "whiplash", "Whiplash",
        "Home is a heavy sheet cracked like a whip: one tall wave races up it, and the far end flicks up at you and slaps down flat.",
        false,
    ),
    SKYLINE(
        "skyline", "Skyline",
        "Home tips back into a city: every app and widget shoots up as a tower in its own colours while a low sun throws their shadows, then all sinks flat.",
        false,
    ),
    ORBIT(
        "orbit", "Orbit",
        "Home is a planet seen from orbit, air glowing on its edge. You fall toward it: it swells past the screen and flattens into Home.",
        false,
    ),
    LENS(
        "lens", "Lens",
        "Something heavy and unseen bends Home into a bright ring, dark inside; it shrinks into your thumb and Home straightens out.",
        false,
    ),
    LANDING(
        "landing", "Landing",
        "Your apps and widgets are solid pieces falling out of the air onto your wallpaper, each with its shadow closing in, nearest your thumb first.",
        false,
    ),
    RELEASE("release", "Release", "Home bends and tilts as one polished surface, its pressure and reflected light settling together.", false),
    // Round eighteen (2026-11-15, "Build both"). Both read Home's picture at every softness.
    MELTDOWN(
        "meltdown", "Meltdown",
        "The frosted glass over Home melts from your fingerprint outward and runs down the screen, round your icons: a new pour every time.",
        false,
    ),
    TURN(
        "turn", "Turn",
        "Home is the bright face of one sheet of glass, its frosted back showing. A twist leaves your fingerprint and the whole sheet turns over.",
        false,
    ),
    // Round 23 (2026-11-17, "Build it into the app").
    MURMURATION(
        "murmuration", "Murmuration",
        "Your apps and widgets are a flock far out over your wallpaper, in an S. They swoop toward you, banking together, and land in place, the bottom rows last.",
        false,
    ),
    // Round 24 (2026-11-17, "the most beautiful, most complex unlock animation ever").
    LAGOON(
        "lagoon", "Lagoon",
        "Home leans back into a lagoon: your wallpaper lies deep under clear water, your apps float on rafts of glass, and bands of light race out from your fingerprint beneath them as the view rises and the water drains.",
        false,
    ),
    // Round 26 (2026-12-08, "the top row... the row for murmuration"): UnlockHelix.kt, made from Murmuration's tiles.
    HELIX(
        "helix", "Helix",
        "Your apps are wound round a tall column of glass turning in front of your wallpaper, the far side showing through it. It unwinds and lies flat as Home.",
        false,
    ),
    CREST(
        "crest", "Crest",
        "Home is there at once. One wave leaves your fingerprint under your apps and lifts each toward you as it passes, leaning into its light, then sets it down.",
        false,
    ),
    // LockStar's transitions (2026-11-17, UnlockLockstar.kt): from the lock screen's picture to Home, in LockStar's order.
    LS_SLIDE("ls_slide", "Slide", "The lock screen slides off the way you choose and Home is under it.", false),
    LS_EXPAND("ls_expand", "Expand", "Home grows out of the middle of the lock screen until it fills the screen.", false),
    LS_SPREAD("ls_spread", "Spread", "The screen turns one colour and a circle, flower or heart opens onto Home.", false),
    LS_WAVE("ls_wave", "Wave", "A wavy edge comes down the screen, the pictures swaying as it passes; Home is behind it.", false),
    LS_WARP("ls_warp", "Warp", "The lock screen rushes at you in streaks and Home arrives out of them.", false),
    LS_RIPPLE("ls_ripple", "Ripple", "A ring runs out from the middle, bending what it crosses; Home is inside it.", false),
    LS_MOSAIC("ls_mosaic", "Mosaic", "The lock screen breaks into blocks, turns into Home while they are biggest, and comes back together.", false),
    LS_FADE("ls_fade", "Fade", "The lock screen fades into Home.", false),
    LS_WIPER("ls_wiper", "Wiper", "The screen turns one colour and a hand sweeps round like a clock's, uncovering Home.", false),
    LS_PAINT("ls_paint", "Paint", "The screen turns one colour and Home is painted over it strip by strip; Paint stages is how many strips.", false),
    LS_GLITCH("ls_glitch", "Glitch", "Scan lines, rows knocked sideways and split colours; Home comes through row by row.", false),
    LS_SWIRL("ls_swirl", "Swirl", "Home spins up out of a dot in the middle while the lock screen turns away.", false),
    // Samsung's own wave, from Rohit's recording of his Samsung (2026-11-17); Wave above stays as it is ("yours is also cute")
    LS_WAVE_2("ls_wave_2", "Wave 2", "Home is there at once and sways from side to side like a snake, top to bottom, until it comes to rest.", false),
    // Original LockStar-class optical transitions (2026-11-25)
    LS_FLUTED("ls_fluted", "Fluted", "Home glows through wide architectural crystal flutes; a curved luminous wave sweeps across and melts the glass clear.", false),
    LS_IRIS("ls_iris", "Iris", "Curved smoked-glass camera blades uncoil smoothly from your thumb or the middle as Home glides forward into focus.", false),
    ;

    /** One of LockStar's transitions: from the lock screen's picture to Home, drawn by [UnlockLockstar]. */
    val lockstar: Boolean get() = ordinal >= LS_SLIDE.ordinal

    /** LockStar looks that use a precomputed soft frosted copy of Home for ghost-free crystal glass. */
    val lockstarSoft: Boolean get() = this == LS_FLUTED || this == LS_IRIS

    /** The choices a look has of its own (a colour, a direction...), in the order shown. Only LockStar's have any. */
    val choices: List<UnlockChoice> get() = if (!lockstar) emptyList() else when (this) {
        LS_SLIDE -> listOf(UnlockChoices.DIRECTION)
        LS_SPREAD -> listOf(UnlockChoices.SHAPE, UnlockChoices.COLOUR)
        LS_WIPER -> listOf(UnlockChoices.COLOUR)
        LS_PAINT -> listOf(UnlockChoices.STAGES, UnlockChoices.COLOUR)
        LS_SWIRL -> listOf(UnlockChoices.SPIN)
        LS_FLUTED -> listOf(UnlockChoices.SWEEP_DIRECTION, UnlockChoices.FLUTE_ANGLE)
        LS_IRIS -> listOf(UnlockChoices.IRIS_ORIGIN, UnlockChoices.IRIS_BLADES)
        else -> emptyList()
    } + UnlockChoices.CURVE

    /** What Strength is called for this look, or null where it changes nothing. */
    val strengthLabel: Pair<String, String>? get() = when (this) {
        LS_WAVE -> "Sway" to "How far the pictures sway as the edge passes; 0 is a plain wavy edge"
        LS_WARP -> "Streaks" to "How long the streaks are"
        LS_RIPPLE -> "Bend" to "How much the ring bends what it crosses; 0 is a plain ring"
        LS_MOSAIC -> "Intensity" to "How big the blocks get; 0 is a plain fade"
        LS_GLITCH -> "Noise size" to "How coarse and how strong the glitch is"
        LS_WAVE_2 -> "Sway" to "How far Home sways from side to side; 0 is no wave"
        LS_SWIRL -> "Turns" to "How many times Home turns on its way; 100% is one and a half"
        LS_FLUTED -> "Depth" to "How deeply the crystal flutes refract and frost Home; 0 is a light glass sweep"
        LS_IRIS -> "Depth" to "How deeply the glass blades smoke, refract and lift Home from depth; 0 is a light glass iris"
        else -> if (lockstar) null else "Strength" to "How strong the animation is; 35% is as drafted"
    }

    /** Made from Home's own tiles and the wallpaper behind them ([UnlockFlock]): Murmuration flies them, Lagoon floats them. */
    val flies: Boolean get() = this == MURMURATION || this == LAGOON || this == HELIX || this == CREST

    /** Reads the softer copies of the wallpaper and the tiles' faces as well. */
    val floats: Boolean get() = this == LAGOON

    /** Dials a look has besides Strength and Speed (0 to 200%, 100% as made; 0 is none of it). No look has any now. */
    val extraDials: List<UnlockDial> get() = emptyList()
    /** Plays only over the whole screen (it needs a picture of Home); the wallpaper has no version. */
    val screenOnly: Boolean get() = ordinal >= SHATTER.ordinal

    /** Drawn by a class of its own; the others are one program over the whole picture, set up the same way. */
    val drawnOnCanvas: Boolean get() = this == SHATTER || this == HOMECOMING || this == SKYLINE || this == LANDING || this == RELEASE || flies || readsLevels || lockstar

    /** Reads Home's picture at every softness ([UnlockLevels]), made ahead with each picture of Home kept. */
    val readsLevels: Boolean get() = this == MELTDOWN || this == TURN

    /** How long it plays at Speed 100%. */
    val seconds: Float get() = when (this) {
        RELEASE -> UnlockReleaseMotion.DURATION
        MELTDOWN -> UnlockMeltMotion.DURATION
        TURN -> UnlockTurnMotion.DURATION
        MURMURATION -> UnlockMurmurationMotion.DURATION
        LAGOON -> UnlockLagoonMotion.DURATION
        HELIX -> UnlockHelixMotion.DURATION
        CREST -> UnlockCrestMotion.DURATION
        else -> if (lockstar) UnlockLockstarMotion.DURATION else UNLOCK_END
    }

    /** How much of the animation's window shows over the live Home at [t]: its last moments dissolve into it. */
    fun liveFade(t: Float): Float = when (this) {
        RELEASE -> UnlockReleaseMotion.liveFade(t)
        MELTDOWN -> UnlockMeltMotion.liveFade(t)
        TURN -> UnlockTurnMotion.liveFade(t)
        MURMURATION -> UnlockMurmurationMotion.liveFade(t)
        LAGOON -> UnlockLagoonMotion.liveFade(t)
        HELIX -> UnlockHelixMotion.liveFade(t)
        CREST -> UnlockCrestMotion.liveFade(t)
        else -> if (lockstar) UnlockLockstarMotion.liveFade(t) else unlockFade(t)
    }

    /** Built from the launcher's own picture: each icon and widget of the Home page is a piece of it. */
    val standsOnIcons: Boolean get() = this == SKYLINE || this == LANDING || flies

    companion object {
        // Vortex was removed at Rohit's word (2026-11-10: "too intense in a weird way... especially ending");
        // a stored one plays Impact.
        fun fromPreference(value: String?) =
            if (value == "vortex") IMPACT else entries.firstOrNull { it.storageValue == value } ?: OFF
    }
}

/** Phone-wide unlock choice and dials. Kept in backups, but excluded from saved dock looks. */
internal data class UnlockSettings(
    val look: UnlockLook,
    val strengthPercent: Int,
    val speedPercent: Int,
    /** The look's [UnlockLook.extraDials], by their keys, in percent. */
    val extraPercent: Map<String, Int> = emptyMap(),
    /** The look's [UnlockLook.choices], by their keys. */
    val choices: Map<String, String> = emptyMap(),
) {
    val strength: Float get() = strengthPercent / 100f
    val speed: Float get() = speedPercent / 100f
    /** An extra dial as a share (1 is as made); a dial the look does not have reads 1. */
    fun extra(key: String): Float = (extraPercent[key] ?: UnlockDial.DEFAULT) / 100f

    companion object {
        const val KEY_LOOK = "dock_unlock_look"
        const val STRENGTH_DEFAULT = 100
        /** Where each look's Strength starts: 35% (Rohit set Impact to 35% and found full strength too strong). */
        fun strengthDefault(look: UnlockLook): Int = if (look == UnlockLook.OFF || look.lockstar) STRENGTH_DEFAULT else 35
        const val SPEED_DEFAULT = 100
        val STRENGTH_RANGE = 0..200
        val SPEED_RANGE = 25..200

        fun strengthKey(look: UnlockLook) = "dock_unlock_${look.storageValue}_strength_percent"
        fun speedKey(look: UnlockLook) = "dock_unlock_${look.storageValue}_speed_percent"

        fun choiceKey(look: UnlockLook, choice: UnlockChoice) = "dock_unlock_${look.storageValue}_${choice.key}"

        fun extraKey(look: UnlockLook, dial: UnlockDial) = "dock_unlock_${look.storageValue}_${dial.key}_percent"

        fun read(preferences: SharedPreferences): UnlockSettings =
            of(preferences, UnlockLook.fromPreference(preferences.getString(KEY_LOOK, null)))

        fun of(preferences: SharedPreferences, look: UnlockLook) = UnlockSettings(
            look,
            preferences.getInt(strengthKey(look), strengthDefault(look)).coerceIn(STRENGTH_RANGE),
            preferences.getInt(speedKey(look), SPEED_DEFAULT).coerceIn(SPEED_RANGE),
            look.extraDials.associate { it.key to preferences.getInt(extraKey(look, it), UnlockDial.DEFAULT).coerceIn(UnlockDial.RANGE) },
            look.choices.associate { choice ->
                val stored = preferences.getString(choiceKey(look, choice), null)
                choice.key to (stored?.takeIf { value -> choice.options.any { it.first == value } } ?: choice.default)
            },
        )
    }
}

/** A dial one unlock look has of its own (stored per look, 0 to 200%, 100% as made). */
internal data class UnlockDial(val key: String, val label: String, val hint: String) {
    companion object {
        const val DEFAULT = 100
        val RANGE = 0..200
    }
}

/** A test hook (and anything else) asking the Home wallpaper to play an unlock now. */
internal object UnlockTrigger {
    private val listeners = CopyOnWriteArraySet<(UnlockLook?) -> Unit>()
    fun add(listener: (UnlockLook?) -> Unit) = listeners.add(listener)
    fun remove(listener: (UnlockLook?) -> Unit) = listeners.remove(listener)
    fun play(look: UnlockLook?) = listeners.forEach { it(look) }
    val heard: Boolean get() = listeners.isNotEmpty()
}

private fun smoothstep(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** How much of the dock look shows during an unlock: it comes in as the liquid finishes. */
internal fun unlockDockShare(t: Float): Float = smoothstep(UNLOCK_END - 0.55f, UNLOCK_END - 0.05f, t)

/** The composite's fade back to the plain photo over the last [UNLOCK_FADE] seconds. */
internal fun unlockFade(t: Float): Float = 1f - smoothstep(UNLOCK_END - UNLOCK_FADE, UNLOCK_END, t)

// ---------------------------------------------------------------------------------------------
// The simulations: the drafts' GLSL ES 3.00, unchanged, on an offscreen context.
// ---------------------------------------------------------------------------------------------

private const val SIM_VS = """#version 300 es
in vec2 p; out vec2 vUv; void main(){ vUv=p*0.5+0.5; gl_Position=vec4(p,0.,1.); }"""

private const val SIM_HEAD = """#version 300 es
precision highp float; in vec2 vUv; out vec4 o;
const float ASP=0.44813; const vec2 FP=vec2(0.5,0.893);
float hash(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }
float vnoise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f);
 float a=hash(i), b=hash(i+vec2(1,0)), c=hash(i+vec2(0,1)), d=hash(i+vec2(1,1));
 return mix(mix(a,b,f.x),mix(c,d,f.x),f.y); }
"""

private val SIM_FS = mapOf(
    "clear" to "uniform vec4 uV; void main(){ o=uV; }",
    // Impact: 2D wave equation.
    "impStep" to """uniform sampler2D uS; uniform vec2 uTex; uniform float uImp; uniform vec2 uImpC; uniform float uDamp; uniform float uWid; uniform float uSponge;
void main(){ vec2 s=texture(uS,vUv).rg; float h=s.r, hp=s.g;
 float l=texture(uS,vUv+vec2(uTex.x,0.)).r+texture(uS,vUv-vec2(uTex.x,0.)).r+texture(uS,vUv+vec2(0.,uTex.y)).r+texture(uS,vUv-vec2(0.,uTex.y)).r-4.*h;
 vec2 e2=min(vUv,1.-vUv)/uTex; float edge=1.-smoothstep(0.,14.,min(e2.x,e2.y));
 float n=(2.*h-hp+0.48*l)*uDamp*(1.-uSponge*edge);
 vec2 d=(vUv-uImpC)/uTex; n-=uImp*exp(-dot(d,d)/uWid);
 o=vec4(n,h,0.,1.); }""",
    // What the wallpaper needs from the wave: its slope and curvature, measured on the screen's y-down axis.
    "impPack" to """uniform sampler2D uS; uniform vec2 uTex;
void main(){ float h=texture(uS,vUv).r;
 float hr=texture(uS,vUv+vec2(uTex.x,0.)).r, hl=texture(uS,vUv-vec2(uTex.x,0.)).r;
 float hd=texture(uS,vUv-vec2(0.,uTex.y)).r, hu=texture(uS,vUv+vec2(0.,uTex.y)).r;
 o=vec4((hr-hl)*0.5,(hd-hu)*0.5,hr+hl+hd+hu-4.*h,1.); }""",
    // Plughole: virtual-pipe shallow water.
    "pInit" to "void main(){ vec2 s=vec2(vUv.x,1.-vUv.y); o=vec4(0.92+0.22*vnoise(s*vec2(4.,9.))+0.08*vnoise(s*vec2(13.,29.)),0.,0.,1.); }",
    "pFlux" to """uniform sampler2D uH, uF; uniform vec2 uTex; uniform float uTilt, uDt;
float bed(vec2 uv){ vec2 s=vec2(uv.x,1.-uv.y); return uTilt*length(vec2((s.x-FP.x)*ASP, s.y-FP.y)); }
float tot(vec2 uv){ return texture(uH,uv).r+bed(uv); }
void main(){ float h=texture(uH,vUv).r; vec4 f=texture(uF,vUv); float t0=h+bed(vUv);
 float tL= vUv.x-uTex.x<0. ? 1e3 : tot(vUv-vec2(uTex.x,0.));
 float tR= vUv.x+uTex.x>1. ? 1e3 : tot(vUv+vec2(uTex.x,0.));
 float tB= vUv.y-uTex.y<0. ? -4. : tot(vUv-vec2(0.,uTex.y));
 float tT= vUv.y+uTex.y>1. ? 1e3 : tot(vUv+vec2(0.,uTex.y));
 f=max(vec4(0.), f*0.996+uDt*(t0-vec4(tL,tR,tB,tT)));
 float out_=(f.x+f.y+f.z+f.w)*uDt; if(out_>h) f*=h/max(out_,1e-6);
 o=f; }""",
    "pH" to """uniform sampler2D uH, uF; uniform vec2 uTex; uniform float uDt, uSink, uEvap;
void main(){ float h=texture(uH,vUv).r; vec4 f=texture(uF,vUv);
 float fin=0.;
 if(vUv.x-uTex.x>0.) fin+=texture(uF,vUv-vec2(uTex.x,0.)).y;
 if(vUv.x+uTex.x<1.) fin+=texture(uF,vUv+vec2(uTex.x,0.)).x;
 if(vUv.y-uTex.y>0.) fin+=texture(uF,vUv-vec2(0.,uTex.y)).w;
 if(vUv.y+uTex.y<1.) fin+=texture(uF,vUv+vec2(0.,uTex.y)).z;
 h+=uDt*(fin-(f.x+f.y+f.z+f.w));
 vec2 s=vec2(vUv.x,1.-vUv.y); float d=length(vec2((s.x-FP.x)*ASP,s.y-FP.y));
 h-=uDt*uSink*exp(-d*d/0.004)*h; h-=uDt*uEvap;
 o=vec4(max(h,0.),0.,0.,1.); }""",
    "pPack" to """uniform sampler2D uH; uniform vec2 uTex;
void main(){ float h=texture(uH,vUv).r;
 float hr=texture(uH,vUv+vec2(uTex.x,0.)).r, hl=texture(uH,vUv-vec2(uTex.x,0.)).r;
 float hd=texture(uH,vUv-vec2(0.,uTex.y)).r, hu=texture(uH,vUv+vec2(0.,uTex.y)).r;
 o=vec4(h,(hr-hl)*0.5,(hd-hu)*0.5,1.); }""",
)

/**
 * Runs Impact, Vortex and Plughole on an offscreen GLES 3 context. [warmAsync] makes it on a
 * thread of its own; after that every call comes from the wallpaper's render thread (HWUI draws on
 * its own thread, so nothing else uses GL there).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockSim {
    private class Target(val w: Int, val h: Int, val tex: Int, val fb: Int)
    private class Pair(val w: Int, val h: Int, var a: Target, var b: Target) {
        fun swap() { val x = a; a = b; b = x }
    }

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    @Volatile private var state = 0 // 0 not made yet, 1 ready, -1 failed for good
    private val programs = HashMap<String, Int>()
    private val locations = HashMap<Int, HashMap<String, Int>>()
    private var quad = 0
    private var readHalf = false

    // Impact
    private var impS: Pair? = null
    private var impPack: Target? = null
    private var impSteps = 0
    // Plughole
    private var pH: Pair? = null
    private var pF: Pair? = null
    private var pPack: Target? = null

    // Impact's damping per step and the fingerprint's kick: the wallpaper's as drafted; the
    // whole-screen version rings for longer.
    var impactDamp = 0.9952f
    var impactKick = 0.32f
    // The kick's spread (texels squared) and how much the edges soak up instead of throwing back.
    var impactWidth = 40f
    var impactSponge = 0f
    private var look = UnlockLook.OFF
    var simTime = 0f
        private set
    private val fields = HashMap<UnlockLook, Array<Bitmap>>()
    private var flip = 0
    private var floats: FloatBuffer? = null
    private var halves: ShortBuffer? = null
    var lastError: String? = null
        private set

    fun stepSeconds(look: UnlockLook): Float = when (look) {
        UnlockLook.IMPACT -> 1f / 1100f
        UnlockLook.PLUGHOLE -> 1f / 1500f
        else -> 1f / 60f
    }

    fun gridOf(look: UnlockLook): IntArray = when (look) {
        UnlockLook.IMPACT -> intArrayOf(180, 402)
        else -> intArrayOf(135, 301)
    }

    // Held while the context is being made, on whichever thread makes it.
    private val making = java.util.concurrent.locks.ReentrantLock()

    /**
     * Makes the context on a thread of its own and lets go of it there, so the render thread can
     * take it up later. Making it took 1.9 s on the Pixel, which on the render thread held up the
     * wallpaper's frames. It also runs each simulation a few steps, so the driver has finished
     * every program before an unlock plays.
     */
    fun warmAsync() {
        if (state != 0 || dropped || making.isLocked) return
        Thread({
            if (!making.tryLock()) return@Thread
            try {
                if (state == 0 && make()) {
                    val started = android.os.SystemClock.uptimeMillis()
                    for (look in UnlockLook.entries) {
                        if (!look.simulated) continue
                        reset(look)
                        advanceTo(stepSeconds(look) * 4)
                        field()
                    }
                    this.look = UnlockLook.OFF
                    GLES30.glFinish()
                    Log.i(UNLOCK_TAG, "Simulations run once in ${android.os.SystemClock.uptimeMillis() - started} ms")
                }
                if (dropped) {
                    drop()
                } else if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                }
            } finally {
                making.unlock()
            }
        }, "UnlockSimWarm").apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /**
     * Takes up the context on the calling thread; false if this phone cannot run the simulations
     * or the context is still being made elsewhere (never waits for it).
     */
    fun ensure(): Boolean {
        if (state < 0) return false
        if (!making.tryLock()) {
            lastError = "still getting ready"
            return false
        }
        try {
            if (state == 1) return makeCurrent()
            return make()
        } finally {
            making.unlock()
        }
    }

    private fun make(): Boolean {
        val started = android.os.SystemClock.uptimeMillis()
        return runCatching {
            initEgl()
            initGl()
            state = 1
            Log.i(UNLOCK_TAG, "Simulation context ready in ${android.os.SystemClock.uptimeMillis() - started} ms on ${Thread.currentThread().name} (half-float reads ${if (readHalf) "direct" else "converted"})")
            true
        }.getOrElse {
            lastError = "${it.javaClass.simpleName}: ${it.message}"
            Log.w(UNLOCK_TAG, "Simulation context failed: $lastError", it)
            state = -1
            drop()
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
        check(makeCurrent()) { "eglMakeCurrent failed" }
    }

    private fun makeCurrent(): Boolean =
        EGL14.eglGetCurrentContext() == context || EGL14.eglMakeCurrent(display, surface, surface, context)

    private fun initGl() {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        check("GL_EXT_color_buffer_float" in extensions || "GL_EXT_color_buffer_half_float" in extensions) { "no float render targets" }
        val buffers = IntArray(1)
        GLES30.glGenBuffers(1, buffers, 0)
        quad = buffers[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quad)
        val vertices = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).apply { position(0) }
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 8 * 4, vertices, GLES30.GL_STATIC_DRAW)
        for ((name, body) in SIM_FS) programs[name] = program(SIM_HEAD + body, name)
        impS = pair(180, 402)
        impPack = target(180, 402)
        pH = pair(135, 301); pF = pair(135, 301); pPack = target(135, 301)
        // Read half floats straight into the field bitmaps when the driver offers it.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, impPack!!.fb)
        val type = IntArray(1)
        val format = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_IMPLEMENTATION_COLOR_READ_TYPE, type, 0)
        GLES30.glGetIntegerv(GLES30.GL_IMPLEMENTATION_COLOR_READ_FORMAT, format, 0)
        readHalf = type[0] == GLES30.GL_HALF_FLOAT && format[0] == GLES30.GL_RGBA
        val error = GLES30.glGetError()
        check(error == GLES30.GL_NO_ERROR) { "GL error $error while setting up" }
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
        GLES30.glAttachShader(id, shader(GLES30.GL_VERTEX_SHADER, SIM_VS, "vertex"))
        GLES30.glAttachShader(id, shader(GLES30.GL_FRAGMENT_SHADER, fragment, name))
        GLES30.glBindAttribLocation(id, 0, "p")
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "$name: ${GLES30.glGetProgramInfoLog(id)}" }
        return id
    }

    private fun target(w: Int, h: Int): Target {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val tex = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glGenFramebuffers(1, ids, 0)
        val fb = ids[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fb)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "half-float target incomplete ($status)" }
        return Target(w, h, tex, fb)
    }

    private fun pair(w: Int, h: Int) = Pair(w, h, target(w, h), target(w, h))

    private inner class Pass(private val program: Int) {
        private var unit = 0
        private fun loc(name: String): Int =
            locations.getOrPut(program) { HashMap() }.getOrPut(name) { GLES30.glGetUniformLocation(program, name) }

        fun tex(name: String, target: Target) {
            val l = loc(name)
            if (l < 0) return
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, target.tex)
            GLES30.glUniform1i(l, unit)
            unit++
        }

        fun f(name: String, v: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform1f(l, v) }
        fun f2(name: String, a: Float, b: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform2f(l, a, b) }
        fun f4(name: String, a: Float, b: Float, c: Float, d: Float) { val l = loc(name); if (l >= 0) GLES30.glUniform4f(l, a, b, c, d) }
    }

    private fun run(name: String, target: Target, setup: Pass.() -> Unit = {}) {
        val program = programs.getValue(name)
        GLES30.glUseProgram(program)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.fb)
        GLES30.glViewport(0, 0, target.w, target.h)
        Pass(program).setup()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quad)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun clear(target: Target, a: Float = 0f, b: Float = 0f, c: Float = 0f, d: Float = 1f) =
        run("clear", target) { f4("uV", a, b, c, d) }

    /** Starts [look] from its lock-screen state. */
    fun reset(look: UnlockLook) {
        this.look = look
        simTime = 0f
        if (!ensure()) return
        when (look) {
            UnlockLook.IMPACT -> {
                val s = impS!!
                clear(s.a); clear(s.b)
                impSteps = 0
            }
            UnlockLook.PLUGHOLE -> {
                run("pInit", pH!!.a)
                run("pInit", pH!!.b)
                clear(pF!!.a, d = 0f)
                clear(pF!!.b, d = 0f)
            }
            else -> Unit
        }
    }

    /** Steps the simulation on until [t] seconds, at most [maxSteps] steps this call. */
    fun advanceTo(t: Float, maxSteps: Int = 90) {
        if (!look.simulated || state != 1 || !makeCurrent()) return
        val dt = stepSeconds(look)
        var n = 0
        while (simTime + dt * 0.5f <= t && n < maxSteps) {
            when (look) {
                UnlockLook.IMPACT -> impactStep()
                UnlockLook.PLUGHOLE -> plugholeStep(simTime)
                else -> Unit
            }
            simTime += dt
            n++
        }
    }

    private fun impactStep() {
        val s = impS!!
        run("impStep", s.b) {
            tex("uS", s.a)
            f2("uTex", 1f / s.w, 1f / s.h)
            f("uImp", if (impSteps < 3) impactKick else 0f)
            f("uDamp", impactDamp)
            f("uWid", impactWidth)
            f("uSponge", impactSponge)
            f2("uImpC", 0.5f, 1f - 0.893f)
        }
        s.swap()
        impSteps++
    }

    private fun plugholeStep(t: Float) {
        val h = pH!!
        val f = pF!!
        val tx = 1f / h.w
        val ty = 1f / h.h
        val tilt = 9f * smoothstep(0f, 0.1f, t)
        run("pFlux", f.b) { tex("uH", h.a); tex("uF", f.a); f2("uTex", tx, ty); f("uTilt", tilt); f("uDt", 0.2f) }
        f.swap()
        run("pH", h.b) {
            tex("uH", h.a); tex("uF", f.a); f2("uTex", tx, ty); f("uDt", 0.2f); f("uSink", 0.14f)
            f("uEvap", 0.012f * smoothstep(0.6f, 1.0f, t))
        }
        h.swap()
    }

    /**
     * The field the wallpaper bends the photo with, as of [simTime]: half floats, row 0 at the
     * screen's bottom (GL's order). Two bitmaps take turns, so the one HWUI may still be drawing
     * from is never written.
     */
    // RGBA_F16 pixels are written as Half's bits in a ShortBuffer, which lint reads as widening.
    @android.annotation.SuppressLint("HalfFloat")
    fun field(): Bitmap? {
        if (!look.simulated || state != 1 || !makeCurrent()) return null
        val pack: Target
        when (look) {
            UnlockLook.IMPACT -> {
                pack = impPack!!
                val s = impS!!
                run("impPack", pack) { tex("uS", s.a); f2("uTex", 1f / s.w, 1f / s.h) }
            }
            UnlockLook.PLUGHOLE -> {
                pack = pPack!!
                val h = pH!!
                run("pPack", pack) { tex("uH", h.a); f2("uTex", 1f / h.w, 1f / h.h) }
            }
            else -> return null
        }
        val count = pack.w * pack.h * 4
        val pair = fields.getOrPut(look) {
            Array(2) { Bitmap.createBitmap(pack.w, pack.h, Bitmap.Config.RGBA_F16) }
        }
        flip = 1 - flip
        val bitmap = pair[flip]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pack.fb)
        val out = halves?.takeIf { it.capacity() >= count } ?: ByteBuffer.allocateDirect(count * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().also { halves = it }
        out.position(0)
        if (readHalf) {
            GLES30.glReadPixels(0, 0, pack.w, pack.h, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, out)
        } else {
            val read = floats?.takeIf { it.capacity() >= count } ?: ByteBuffer.allocateDirect(count * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().also { floats = it }
            read.position(0)
            GLES30.glReadPixels(0, 0, pack.w, pack.h, GLES30.GL_RGBA, GLES30.GL_FLOAT, read)
            read.position(0)
            for (i in 0 until count) out.put(i, Half.toHalf(read.get(i)))
        }
        out.position(0)
        out.limit(count)
        bitmap.copyPixelsFromBuffer(out)
        out.limit(out.capacity())
        return bitmap
    }

    @Volatile private var dropped = false

    /** Lets go of the context; if it is still being made elsewhere, that thread lets go of it once done. */
    fun release() {
        dropped = true
        if (!making.tryLock()) return
        try {
            drop()
        } finally {
            making.unlock()
        }
    }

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

// ---------------------------------------------------------------------------------------------
// The wallpaper's side: AGSL programs that bend the Home photo with the field, ported from the
// drafts' composites. The screen point s (0..1, y down) is where the eye sees the pixel: the
// system shows the wallpaper [uRest] times bigger than its surface at rest.
// ---------------------------------------------------------------------------------------------

private const val UNLOCK_PRELUDE = """
uniform shader uWall;
uniform shader uBlur;
uniform shader uField;
uniform float2 uSize;
uniform float2 uCenter;
uniform float uRest;
uniform float uT;
uniform float uStrength;
uniform float uFade;
uniform float2 uGrid;
const float2 FP = float2(0.5, 0.893);
float aspect() { return uSize.x / uSize.y; }
float2 surf(float2 s) { return uCenter + (clamp(s, float2(0.001), float2(0.999)) * uSize - uCenter) / uRest; }
float3 wall(float2 s) { return uWall.eval(surf(s)).rgb; }
float3 blurw(float2 s) { return uBlur.eval(surf(s)).rgb; }
float4 fieldAt(float2 s) { return float4(uField.eval(float2(s.x, 1.0 - s.y) * uGrid)); }
float2 screenUv(float2 p) { return (uCenter + (p - uCenter) * uRest) / uSize; }
float hash(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float vnoise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    float a = hash(floor(i + float2(0.5, 0.5)));
    float b = hash(floor(i + float2(1.5, 0.5)));
    float c = hash(floor(i + float2(0.5, 1.5)));
    float d = hash(floor(i + float2(1.5, 1.5)));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}
// Thick liquid glass lying over the lock screen: the photo softened, deepened to violet.
float3 glassBody(float2 s, float depth) {
    float3 c = mix(wall(s), blurw(s), clamp(0.3 + 0.45 * depth, 0.0, 1.0));
    return c * mix(float3(1.0), float3(0.66, 0.62, 0.98), clamp(depth, 0.0, 1.0)) + float3(0.035, 0.03, 0.08) * clamp(depth, 0.0, 1.4);
}
float3 spec(float3 n, float pw) {
    float3 l = normalize(float3(-0.45, -0.75, 0.85));
    float3 h = normalize(l + float3(0.0, 0.0, 1.0));
    return float3(1.0, 0.97, 1.0) * pow(max(dot(n, h), 0.0), pw);
}
float bevel(float2 s) { float e = min(min(s.x, 1.0 - s.x) * aspect(), min(s.y, 1.0 - s.y)); return exp(-e / 0.012); }
float2 toS(float2 offH) { return float2(offH.x / aspect(), offH.y); }
half4 finish(float2 s, float3 col) { return half4(half3(mix(wall(s), col, uFade)), 1.0); }
"""

private const val IMPACT_AGSL = """
half4 main(float2 p) {
    float2 s = screenUv(p);
    float2 tx = 1.0 / uGrid;
    float4 f = fieldAt(s);
    float2 g = f.xy; float lap = f.z;
    float dist = length(float2((s.x - FP.x) * aspect(), s.y - FP.y));
    float R = uT * 1.72;
    float front = dist - R;
    float L = uT <= 0.0 ? 1.0 : smoothstep(-0.006, 0.045, front);
    float k = mix(0.35 * exp(-uT * 2.2), 1.0, L) * uStrength;
    float2 offH = g * 2.6 * k; float2 off = toS(offH);
    float lens = 0.006 * (vnoise(s * float2(5.0, 11.0)) - 0.5);
    float3 home = float3(wall(s + off * 0.8).r, wall(s + off).g, wall(s + off * 1.25).b);
    float3 lk = glassBody(s + off * 1.6 + lens, 1.0);
    float3 col = mix(home, lk, L);
    col += float3(0.7, 0.66, 1.0) * clamp(-lap * 55.0 * uStrength, 0.0, 0.75) * (0.15 * exp(-uT * 2.0) + 0.85 * L);
    float3 n = normalize(float3(-offH * 16.0, 1.0));
    col += spec(n, 70.0) * (0.2 * exp(-uT * 2.0) + 0.8 * L) * 0.9;
    col += float3(0.8, 0.76, 1.0) * 0.28 * bevel(s) * L;
    return finish(s, col);
}
"""

private const val PLUGHOLE_AGSL = """
half4 main(float2 p) {
    float2 s = screenUv(p);
    float2 tx = 1.0 / uGrid;
    float4 f = fieldAt(s);
    float h = f.r; float2 g = f.gb;
    float lap = (fieldAt(s + float2(tx.x, 0.0)).g - fieldAt(s - float2(tx.x, 0.0)).g) * 0.5
        + (fieldAt(s + float2(0.0, tx.y)).b - fieldAt(s - float2(0.0, tx.y)).b) * 0.5;
    float L = smoothstep(0.012, 0.07, h);
    float2 offH = g * 0.55 * uStrength; float2 off = toS(offH);
    float3 home = wall(s + off * 0.3);
    float3 lk = glassBody(s + off * 1.4, clamp(0.55 + h * 0.45, 0.0, 1.5));
    float3 col = mix(home, lk, L);
    col += float3(0.72, 0.68, 1.0) * clamp(-lap * 9.0 * uStrength, 0.0, 0.6) * L;
    float3 n = normalize(float3(-offH * 30.0, 1.0));
    col += spec(n, 60.0) * L * 0.95;
    col += float3(0.88, 0.84, 1.0) * 0.75 * exp(-pow((h - 0.03) / 0.022, 2.0)) * step(0.001, uT);
    col += float3(0.8, 0.76, 1.0) * 0.28 * bevel(s) * L;
    return finish(s, col);
}
"""

// Burst: five holes, unrolled (AGSL has no array constructors).
private const val BURST_AGSL = """
float rOf(float t0) { float t = max(uT - t0, 0.0); return 0.82 * t * (1.0 - exp(-t * 14.0)); }
float sminf(float a, float b, float k) { float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0); return mix(b, a, h) - k * h * (1.0 - h); }
float hole(float2 s, float2 c, float t0, float i) {
    if (uT <= t0) return 1000.0;
    float2 q = float2((s.x - c.x) * aspect(), s.y - c.y);
    float di = length(q) - rOf(t0);
    float ang = atan(q.y, q.x);
    return di + 0.0045 * smoothstep(0.05, 0.45, uT) * (sin(ang * 6.0 + i * 2.1) * 0.6 + sin(ang * 9.0 - i * 1.3) * 0.4);
}
float join(float d, float di) { return d > 999.0 ? di : (di > 999.0 ? d : sminf(d, di, 0.035)); }
float sdf(float2 s) {
    float d = hole(s, float2(0.5, 0.893), 0.0, 0.0);
    d = join(d, hole(s, float2(0.26, 0.33), 0.10, 1.0));
    d = join(d, hole(s, float2(0.78, 0.52), 0.17, 2.0));
    d = join(d, hole(s, float2(0.36, 0.62), 0.24, 3.0));
    d = join(d, hole(s, float2(0.68, 0.14), 0.30, 4.0));
    return d;
}
float nearR(float2 s) {
    float best = 1000.0; float r = 0.0;
    float d0 = hole(s, float2(0.5, 0.893), 0.0, 0.0); if (d0 < best) { best = d0; r = rOf(0.0); }
    float d1 = hole(s, float2(0.26, 0.33), 0.10, 1.0); if (d1 < best) { best = d1; r = rOf(0.10); }
    float d2 = hole(s, float2(0.78, 0.52), 0.17, 2.0); if (d2 < best) { best = d2; r = rOf(0.17); }
    float d3 = hole(s, float2(0.36, 0.62), 0.24, 3.0); if (d3 < best) { best = d3; r = rOf(0.24); }
    float d4 = hole(s, float2(0.68, 0.14), 0.30, 4.0); if (d4 < best) { best = d4; r = rOf(0.30); }
    return r;
}
half4 main(float2 p) {
    float2 s = screenUv(p);
    float d = sdf(s);
    // Inside a hole, and on the film past where its ripples have died out, nothing bends: skip the
    // gradient (four more sdf calls), which made Burst the one look under 120 frames a second.
    if (d < 0.0) return finish(s, wall(s));
    if (d > 0.27) return finish(s, glassBody(s, 1.0) + float3(0.8, 0.76, 1.0) * 0.28 * bevel(s));
    float w = 0.011 + 0.03 * sqrt(nearR(s));
    float e = 0.0025;
    float2 gd = float2(sdf(s + float2(e / aspect(), 0.0)) - sdf(s - float2(e / aspect(), 0.0)),
                       sdf(s + float2(0.0, e)) - sdf(s - float2(0.0, e))) / (2.0 * e);
    float2 nd = gd / (length(gd) + 1e-5);
    float3 col;
    if (d < 0.0) {
        col = wall(s);
    } else if (d < 2.0 * w) {
        float x = (d - w) / w; float hgt = sqrt(max(1.0 - x * x, 0.0)); float slope = -x / max(hgt, 0.18);
        float2 offH = nd * slope * w * 1.6 * uStrength; float2 off = toS(offH);
        float3 base = mix(wall(s + off), glassBody(s + off, 0.6), 0.35);
        col = float3(wall(s + off * 0.85).r, base.g, wall(s + off * 1.3).b);
        float3 n = normalize(float3(nd * slope * 0.9, 1.0));
        col += spec(n, 55.0) * 1.1;
        col += float3(0.82, 0.78, 1.0) * 0.35 * pow(1.0 - hgt, 3.0);
        col *= 0.88 + 0.25 * hgt;
    } else {
        float rip = sin((d - 2.0 * w) * 220.0) * exp(-(d - 2.0 * w) / 0.03) * smoothstep(0.0, 0.05, uT);
        float2 off = toS(nd * rip * 0.006 * uStrength);
        col = glassBody(s + off, 1.0);
        col += float3(0.75, 0.7, 1.0) * max(rip, 0.0) * 0.18;
        col += float3(0.8, 0.76, 1.0) * 0.28 * bevel(s);
    }
    return finish(s, col);
}
"""

internal fun unlockSource(look: UnlockLook): String = UNLOCK_PRELUDE + when (look) {
    UnlockLook.IMPACT -> IMPACT_AGSL
    UnlockLook.PLUGHOLE -> PLUGHOLE_AGSL
    UnlockLook.BURST, UnlockLook.SHATTER, UnlockLook.HOMECOMING, UnlockLook.WHIPLASH, UnlockLook.SKYLINE, UnlockLook.ORBIT, UnlockLook.LENS, UnlockLook.LANDING, UnlockLook.RELEASE,
    UnlockLook.MELTDOWN, UnlockLook.TURN, UnlockLook.MURMURATION, UnlockLook.LAGOON -> BURST_AGSL
    UnlockLook.OFF -> ""
    else -> BURST_AGSL
}

/** Draws one unlock frame over the whole wallpaper surface. Render thread only. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockRenderer {
    private val programs = HashMap<UnlockLook, RuntimeShader?>()
    private val paint = Paint()
    private var shaderPhoto: DockPhoto? = null
    private var sharpShader: BitmapShader? = null
    private var blurShader: BitmapShader? = null
    private val localMatrix = Matrix()
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.RGBA_F16)
    private val fieldShaders = HashMap<Bitmap, BitmapShader>()

    fun program(look: UnlockLook): RuntimeShader? = programs.getOrPut(look) {
        if (look == UnlockLook.OFF) null
        else runCatching { RuntimeShader(unlockSource(look)) }
            .onFailure { Log.w(UNLOCK_TAG, "${look.displayName} program failed to compile", it) }
            .getOrNull()
    }

    fun draw(
        canvas: Canvas,
        look: UnlockLook,
        photo: DockPhoto,
        photoMatrix: Matrix,
        width: Int,
        height: Int,
        restScale: Float,
        t: Float,
        strength: Float,
        field: Bitmap?,
        grid: IntArray,
    ): Boolean {
        val program = program(look) ?: return false
        return runCatching {
            if (photo !== shaderPhoto) {
                shaderPhoto = photo
                sharpShader = BitmapShader(photo.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
                blurShader = BitmapShader(photo.blurB, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
            sharpShader!!.setLocalMatrix(photoMatrix)
            localMatrix.set(photoMatrix)
            localMatrix.preScale(photo.sharp.width / photo.blurB.width.toFloat(), photo.sharp.height / photo.blurB.height.toFloat())
            blurShader!!.setLocalMatrix(localMatrix)
            program.setInputShader("uWall", sharpShader!!)
            program.setInputShader("uBlur", blurShader!!)
            val source = field ?: blank
            val fieldShader = fieldShaders.getOrPut(source) {
                BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
            }
            program.setInputBuffer("uField", fieldShader)
            program.setFloatUniform("uSize", width.toFloat(), height.toFloat())
            program.setFloatUniform("uCenter", width / 2f, height / 2f)
            program.setFloatUniform("uRest", restScale)
            program.setFloatUniform("uT", t)
            program.setFloatUniform("uStrength", strength)
            program.setFloatUniform("uFade", unlockFade(t))
            program.setFloatUniform("uGrid", grid[0].toFloat(), grid[1].toFloat())
            paint.shader = program
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
            true
        }.onFailure { Log.w(UNLOCK_TAG, "${look.displayName} could not draw", it) }.getOrDefault(false)
    }
}
