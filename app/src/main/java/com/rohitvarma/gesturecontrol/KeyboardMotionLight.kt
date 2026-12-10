package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import kotlin.math.roundToInt

/** The two selected key studies. Resample the theme and the learned letter shapes together. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardMotionLight {
    private val program = RuntimeShader(MOTION_LIGHT_AGSL)
    private val paint = Paint().apply { shader = program }
    private val fallback = createBitmap(1, 1)
    private var source: Bitmap? = null
    private var letters: List<KeyboardThemeArt.Cover>? = null
    private var configured = false
    private var wholeLetters = false
    private val points = FloatArray(24)

    /**
     * [whole]: each letter at its full strength (every light that bends the keys). A learned letter's coverage often peaks well under 1
     * (his g on the letters page: 0.64), so letters these lights repainted came out grey, with Keel the whole keyboard at
     * each press. Scaled so its body is 1 ([letterBody]); one whose body is under a quarter is left alone (not a letter's shape).
     */
    fun bindPage(board: Bitmap?, glyphs: List<KeyboardThemeArt.Cover>?, whole: Boolean = false) {
        if (configured && board === source && glyphs == letters && whole == wholeLetters) return
        configured = true
        wholeLetters = whole
        source = board
        letters = glyphs
        val complete = board != null && !glyphs.isNullOrEmpty()
        val ink = if (complete) {
            val image = createBitmap(board.width, board.height)
            val canvas = Canvas(image)
            val unknown = Paint().apply { color = Color.MAGENTA }
            for (g in glyphs.orEmpty()) {
                val mask = g.label
                if (mask == null || g.labelWidth <= 0) {
                    canvas.drawRect(g.left.toFloat(), g.top.toFloat(), g.right.toFloat(), g.bottom.toFloat(), unknown)
                    continue
                }
                val h = mask.size / g.labelWidth
                if (h == 0 || g.labelLeft < 0 || g.labelTop < 0 ||
                    g.labelLeft + g.labelWidth > image.width || g.labelTop + h > image.height) continue
                val col = g.labelColour
                // (the strength of the letter's body, not of its one strongest pixel: x peaked at 1 with a body near 0.6)
                val peak = if (whole) letterBody(mask) else 1f
                val pixels = IntArray(mask.size) { i ->
                    Color.argb((255 * mask[i] / peak).roundToInt().coerceIn(0, 255), col[0], col[1], col[2])
                }
                image.setPixels(pixels, 0, g.labelWidth, g.labelLeft, g.labelTop, g.labelWidth, h)
            }
            image
        } else fallback
        fun sample(b: Bitmap) = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        program.setInputShader("board", sample(board ?: fallback))
        program.setInputShader("ink", sample(ink))
        program.setFloatUniform("complete", if (complete) 1f else 0f)
    }

    fun draw(canvas: Canvas, width: Int, now: Long, plates: KeyboardPlates, settings: KeyboardLightSettings,
             presses: List<KeyboardPress>, board: Bitmap?, glyphs: List<KeyboardThemeArt.Cover>?) {
        bindPage(board, glyphs, settings.style.wholeLetters)
        points.fill(-1f)
        val lifetime = motionLightLife(settings.style) * settings.lengthPercent / 100f
        presses.takeLast(8).forEachIndexed { index, press ->
            val box = KeyboardGlassLightRenderer.plateUnder(plates, press.x, press.y) ?: return@forEachIndexed
            points[index * 3] = (box.left + box.right) / 2
            points[index * 3 + 1] = (box.top + box.bottom) / 2
            points[index * 3 + 2] = (now - press.atMillis) / lifetime
        }
        val mode = when (settings.style) {
            KeyboardLightStyle.UNDERTOW -> 1f
            KeyboardLightStyle.LOUVER -> 2f
            KeyboardLightStyle.KEEL -> 5f
            KeyboardLightStyle.BREATHE -> 6f
            KeyboardLightStyle.LEVITATE -> 7f
            else -> 0f
        }
        // the light's own dial is how far it bends the keys
        val dial = settings.style.dials.firstOrNull() ?: KeyboardLightDial.BELLOWS_DEPTH
        // the three of 2026-11-21 reach a little past the key rows, so the top and bottom rows move as whole keys
        val margin = if (mode > 2.5f) .024f * width else 0f
        val top = (plates.keysTop - margin).coerceAtLeast(0f)
        val bottom = plates.keysBottom + margin
        val spanH = (plates.keysBottom - plates.keysTop).coerceAtLeast(1f)
        // Estimate row pitch from the actual plate heights so horizontal slats align cleanly on letters, symbols, and numpad.
        val distinctRows = plates.plates.map { ((it.top + it.bottom) * 0.5f / 40f).roundToInt() }.distinct().size.coerceAtLeast(1)
        val rowPitch = spanH / distinctRows
        program.setFloatUniform("mode", mode)
        program.setFloatUniform("hits", points)
        program.setFloatUniform("boardWidth", width.toFloat())
        program.setFloatUniform("bounds", top, bottom)
        program.setFloatUniform("rowPitch", rowPitch)
        program.setFloatUniform("strength", settings.strengthPercent / 100f)
        program.setFloatUniform("reach", settings.sizePercent / 100f)
        program.setFloatUniform("depth", settings.dial(dial))
        val tint = if (settings.usesOneColour) KeyboardLightRenderer.hueColour(settings.hue) else null
        program.setFloatUniform("tint", tint ?: floatArrayOf(1f, 1f, 1f))
        program.setFloatUniform("custom", if (tint != null) 1f else 0f)
        canvas.drawRect(0f, top, width.toFloat(), bottom, paint)
    }
}

/** The coverage a learned letter's body has: the value a tenth of its covered pixels reach. 1 for one too faint to be a letter. */
internal fun letterBody(mask: FloatArray): Float {
    val covered = mask.filter { it > .1f }.sorted()
    if (covered.size < 8) return 1f
    return covered[(covered.size * 9) / 10].takeIf { it >= .25f } ?: 1f
}

/** How long one press of a light that bends the keys plays at Length 100% (ms). */
internal fun motionLightLife(style: KeyboardLightStyle): Float = when (style) {
    KeyboardLightStyle.KEEL -> 1050f
    KeyboardLightStyle.BREATHE -> 1150f
    KeyboardLightStyle.LEVITATE -> 1250f
    else -> 980f
}

internal const val MOTION_LIGHT_AGSL = """
uniform shader board;
uniform shader ink;
uniform float complete, mode, boardWidth, rowPitch, strength, reach, depth, custom;
uniform float2 bounds;
uniform float3 hits[8], tint;
half4 main(float2 xy) {
    float2 offset = float2(0);
    float3 light = float3(0);
    float shade = 0., weight = 0., lift = 0.;
    for (int i=0; i<8; i++) {
        float t = hits[i].z;
        if(t < 0. || t >= 1.) continue;
        float2 p = (xy-hits[i].xy)/(boardWidth*reach);
        float e = smoothstep(0.,.09,t)*(1.-smoothstep(.46,1.,t));
        if(mode > 2.5) {
            // Keel, Breathe and Levitate (2026-11-21), as drafted (work/keyboard-lights-20261121/site/draft.js), but for
            // Breathe's light: about 0.6 of the draft's, which in eight fast presses added up to a pale haze over the keys.
            // (Marble and Eddy, modes 3 and 4, were removed at Rohit's word.) Nothing here raises to a power (see the unit test).
            float r = length(p);
            if(mode < 5.5) {
                // Keel: the whole keyboard is one slab afloat; a press dips it at that point, the far side lifts and catches the light
                float2 centre = float2(boardWidth * .5, (bounds.x + bounds.y) * .5);
                float2 n = (hits[i].xy - centre) / boardWidth * 2.3;
                float2 q = (xy - centre) / boardWidth;
                float g = smoothstep(0., .15, t) * (1. - smoothstep(.2, 1., t));
                float z = dot(q, n) + .26;
                offset += q * (.14 * z * g) / reach;
                shade += g * clamp(dot(q, n), 0., 1.) * .55;
                float nl = length(n);
                float2 nh = nl > .02 ? n / nl : float2(0., 1.);
                float u = dot(q, nh) + .34 - .5 * smoothstep(0., 1., t);
                float band = exp(-u * u / .012);
                light += g * (clamp(-dot(q, n), 0., 1.) * .45 + band * (.16 + .34 * min(nl, 1.))) * float3(.26, .50, .60);
                weight += g;
            } else if(mode < 6.5) {
                // Breathe: the keys round the press swell toward you like a breath under a sheet, then let it out
                float g = smoothstep(0., .3, t) * (1. - smoothstep(.34, 1., t));
                float rho = .27;
                float f = max(0., 1. - r * r / (rho * rho));
                float fall = f * f;
                offset += -p * (.3 * g * fall);
                float2 lp = p - float2(-.05, -.06), sp = p - float2(.06, .075);
                light += g * exp(-dot(lp, lp) / (rho * rho * .16)) * float3(.46, .32, .62) * .55;
                shade += g * exp(-dot(sp, sp) / (rho * rho * .2)) * .26 * (1. - fall);
                weight += g * smoothstep(0., .25, f);
            } else {
                // Levitate: the letters lift off their keys as a soft wave passes outward from the press, and settle again
                float g = smoothstep(0., .07, t) * (1. - smoothstep(.5, 1., t));
                float R = .02 + .5 * (1. - exp(-3. * t));
                float h = exp(-(r - R) * (r - R) / .0085) * g;
                lift += h;
                // with no keyboard theme there are no letters to lift: a faint cold ring passes instead
                // (at .45 four presses laid a pale fog over the plain keyboard's letters)
                light += h * float3(.34, .52, .62) * .1 * (1. - complete);
                weight += h;
            }
        } else if(mode > 1.5) {
            float spanX = .09 + .42 * (1. - exp(-3.8 * t));
            float spanY = .08 + .24 * (1. - exp(-3.4 * t));
            float reachMask = (1. - smoothstep(.45, 1., abs(p.x) / spanX)) * exp(-(p.y * p.y) / (spanY * spanY)) * e;
            float localY = fract((xy.y - bounds.x) / max(1., rowPitch)) - .5;
            float waveDelay = clamp(t * 2.2 - abs(p.x) * 2.6 - abs(p.y) * 1.4, 0., 1.);
            float tilt = max(0., sin(waveDelay * 3.14159265) * reachMask);
            offset += float2(.004 * (p.x >= 0. ? 1. : -1.) * tilt, -localY * .036 * tilt);
            shade += clamp(.56 * tilt * smoothstep(-.08, .46, localY), 0., .62);
            float gap = exp(-((abs(localY) - .48) / .045) * ((abs(localY) - .48) / .045)) * tilt;
            shade += .44 * gap;
            float flash = exp(-((localY + .34) / .12) * ((localY + .34) / .12)) * (tilt * sqrt(tilt));
            light += flash * float3(.28, .44, .58) + tilt * smoothstep(.2, -.45, localY) * float3(.06, .10, .15);
            weight += tilt;
        } else if(mode > .5) {
            float u=p.y+.34*t-.046+1.8*p.x*p.x;
            float w=exp(-u*u/.0024-p.x*p.x/.044)*e;
            float lip=exp(-((u+.024)/.013)*((u+.024)/.013)-p.x*p.x/.044)*e;
            offset+=float2(.13*p.x,.044)*w;
            light+=w*float3(.018,.18,.15)+lip*float3(.22,.53,.43);
            shade+=.48*w*smoothstep(-.01,.035,u);
            weight+=w+lip;
        } else {
            float span=.085+.32*(1.-exp(-4.*t));
            float x=p.x+.23*p.y;
            float cover=(1.-smoothstep(.55,1.,abs(x)/span))*exp(-p.y*p.y/.034)*e;
            float phase=x*76.+1.9*sin(t*3.14159265)-1.4*p.y;
            float slope=sin(phase);
            offset+=cover*float2(.016*asin(.97*slope),.008*cos(phase));
            shade+=cover*.46*max(0.,-slope);
            light+=cover*(pow(max(0.,slope),3.)*float3(.53,.23,.14)+pow(max(0.,cos(phase-.82)),18.)*float3(.18,.16,.11));
            weight+=cover;
        }
    }
    if(weight < .0001) return half4(0);
    // Keel: several presses share one slab, so they are averaged, never added
    if(mode > 4.5 && mode < 5.5) { float share = 1. / max(1., weight); offset *= share; shade *= share; light *= share; }
    float edge=smoothstep(0.,.018*boardWidth,min(xy.y-bounds.x,bounds.y-xy.y));
    if(custom>.5) light=tint*max(light.r,max(light.g,light.b));
    light=clamp(light*strength*edge,float3(0.),float3(4.));
    float2 clampedOffset=clamp(offset,float2(-.08),float2(.08));
    float2 src=xy+clampedOffset*boardWidth*reach*depth*edge*min(strength,1.);
    src.y=clamp(src.y,bounds.x,bounds.y);
    float4 label=ink.eval(src), atRest=ink.eval(xy);
    if(mode > 6.5) {
        // the letter where it floats; its shadow stays on the key, soft, and its halo is a cold light
        lift = min(lift, 1.2) * edge * min(strength, 1.);
        float2 up = float2(0., .023 * boardWidth * reach * depth * lift);
        label = ink.eval(xy + up);
        float2 fall = float2(3., 4.) * boardWidth / 1080.;
        float ring = 5. * boardWidth / 1080.;
        float sh = 0., halo = 0.;
        for (int j=0; j<6; j++) {
            float an = float(j) * 1.0472;
            sh += ink.eval(xy + fall + float2(cos(an), sin(an)) * ring).a;
            halo += ink.eval(xy + up + float2(cos(an + .5), sin(an + .5)) * ring * 1.4).a;
        }
        float down = min(lift, 1.) * min(depth, 1.);
        shade += 1.4 * (sh / 6. * .6 + ink.eval(xy + fall).a * .4) * down;
        light += clamp(halo / 6. * down * float3(.34, .52, .62) * 1.3 * strength, float3(0.), float3(4.));
        if(custom>.5) light=tint*max(light.r,max(light.g,light.b));
    }
    if(complete<.5 || label.r-label.g>.75 || atRest.r-atRest.g>.75) {
        float a=min(.75,max(light.r,max(light.g,light.b)));
        return half4(half3(min(light,float3(a))),half(a));
    }
    float4 page=board.eval(src);
    // The letter is laid over the key at its full strength, as the theme itself does (KeyboardThemeArt's covers). Added under
    // the page's see-through part instead (page.rgb+(ground+label)*(1.-page.a)), every letter a light repainted came out at
    // about half its brightness: with Keel the whole keyboard at each press; Undertow, Bellows and Louver did the same to the
    // keys under the light until 2026-11-22 (Undertow: 20,185 near-white pixels at rest, 11,720 at its peak).
    float3 base=clamp((page.rgb+float3(16.,19.,28.)/255.*(1.-page.a))*(1.-label.a)+label.rgb,0.,1.);
    float white=smoothstep(.58,.90,min(base.r,min(base.g,base.b)));
    float3 rgb=base*(1.-min(.6,shade*strength)*edge*(1.-white))+(1.-base)*light/(1.+light)*(1.-white);
    float a=smoothstep(0.,.08,weight)*edge*min(strength,1.);
    return half4(half3(rgb*a),half(a));
}
"""
