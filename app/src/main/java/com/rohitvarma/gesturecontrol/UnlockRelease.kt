package com.rohitvarma.gesturecontrol

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Half
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The retained round-thirteen draft. Three immutable field textures total 270 KiB; no simulation,
 * bitmap upload, readback or blur is performed while an unlock is drawing. Stage thread only. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class UnlockRelease {
    private val program = RuntimeShader(SOURCE)
    private val paint = Paint()
    private val coefficients = FloatArray(4)

    init {
        repeat(3) { mode -> program.setInputBuffer("uMode$mode", linear(makeBasis(mode))) }
    }

    fun draw(canvas: Canvas, shot: BitmapShader, blur: BitmapShader, width: Int, height: Int,
             seconds: Float, strength: Float, originX: Float, originY: Float, top: Float = 0f) {
        UnlockReleaseMotion.coefficients(seconds, coefficients)
        program.setInputShader("uHome", shot)
        program.setInputShader("uBlur", blur)
        program.setFloatUniform("uScreen", width.toFloat(), height.toFloat())
        program.setFloatUniform("uOrigin", originX, originY)
        program.setFloatUniform("uModes", coefficients[0], coefficients[1], coefficients[2])
        program.setFloatUniform("uSupport", coefficients[3])
        program.setFloatUniform("uP", (seconds / UnlockReleaseMotion.DURATION).coerceIn(0f, 1f))
        // 35% is the approved draft; cap deformation at the proven default to avoid folding at 200%.
        // Higher strength increases the material, without turning the picture inside out.
        program.setFloatUniform("uStrength", (strength / .35f).coerceIn(0f, 200f / 35f))
        program.setFloatUniform("uTop", top)
        paint.shader = program
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    companion object {
        fun linear(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }

        @Suppress("HalfFloat")
        private fun makeBasis(mode: Int): Bitmap {
            val nx = UnlockReleaseMotion.NX; val ny = UnlockReleaseMotion.NY
            val bytes = ByteBuffer.allocateDirect(nx * ny * 8).order(ByteOrder.nativeOrder())
            val basis = FloatArray(3)
            for (y in 0 until ny) for (x in 0 until nx) {
                UnlockReleaseMotion.basis(mode, x, y, basis)
                for (v in basis) bytes.putShort(Half.toHalf(v))
                bytes.putShort(Half.toHalf(1f))
            }
            bytes.rewind()
            return Bitmap.createBitmap(nx, ny, Bitmap.Config.RGBA_F16).apply { copyPixelsFromBuffer(bytes) }
        }

        /** Precomputed on the worker. Three box passes approximate the draft's 14px Gaussian.
         * Kept at half preview resolution, with the same normalized blur on any screen size. */
        fun blur(shot: Bitmap): Bitmap {
            val soft = shot.copy(Bitmap.Config.ARGB_8888, false)
            val small = Bitmap.createScaledBitmap(soft, 270, 603, true)
            if (soft !== small) soft.recycle()
            val w = small.width; val h = small.height
            var pixels = IntArray(w * h); var temp = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            fun pass(horizontal: Boolean, radius: Int) {
                val major = if (horizontal) h else w; val minor = if (horizontal) w else h
                for (line in 0 until major) {
                    fun at(i: Int) = if (horizontal) line * w + i.coerceIn(0, w - 1) else i.coerceIn(0, h - 1) * w + line
                    var r = 0; var g = 0; var b = 0
                    fun add(i: Int, sign: Int) { val c = pixels[at(i)]; r += sign * ((c ushr 16) and 255); g += sign * ((c ushr 8) and 255); b += sign * (c and 255) }
                    for (i in -radius..radius) add(i, 1)
                    val n = radius * 2 + 1
                    for (i in 0 until minor) {
                        temp[at(i)] = (255 shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                        add(i - radius, -1); add(i + radius + 1, 1)
                    }
                }
                val old = pixels; pixels = temp; temp = old
            }
            for (r in intArrayOf(6, 6, 7)) { pass(true, r); pass(false, r) }
            small.recycle()
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        }

        const val SOURCE = """
uniform shader uHome; uniform shader uBlur;
uniform shader uMode0; uniform shader uMode1; uniform shader uMode2;
uniform float2 uScreen; uniform float2 uOrigin;
uniform float3 uModes; uniform float uSupport; uniform float uP; uniform float uStrength; uniform float uTop;
float ease(float x){x=clamp(x,0.,1.);return x*x*x*(x*(x*6.-15.)+10.);}
float sq(float x){return x*x;}
half4 main(float2 p){
 float2 s=(p+uOrigin)/uScreen;
 if(uP>=1. || uStrength<=0. || p.y+uOrigin.y<uTop) return uHome.eval(s*uScreen);
 float2 q=s*float2(71.,159.)+.5;
 float3 field=float3(uMode0.eval(q).rgb)*uModes.x+float3(uMode1.eval(q).rgb)*uModes.y+float3(uMode2.eval(q).rgb)*uModes.z;
 field+=uSupport*float3(-.50*(s.x-.5)*(540./1205.)+.55*(s.y-.5),-.50,.55);
 float settle=(1.-ease((uP-.80)/.20))*min(uStrength,1.);
 float h=field.x*settle; float2 grad=field.yz*settle;
 float2 safe=clamp(s,float2(.000001),float2(.999999));
 float2 source=1./(1.+exp(-(log(safe/(1.-safe))+grad*float2(.85,1.6))));
 float3 n=normalize(float3(-grad*2.1,1.));float3 reflected=reflect(float3(0,0,-1),n);
 float upper=exp(-sq((reflected.x+.50)/.24)-sq((reflected.y+.12)/1.3));
 float lower=exp(-sq((reflected.x-.65)/.34)-sq((reflected.y-.25)/.85));
 float body=clamp((abs(h)*11.+length(grad)*.38)*min(uStrength,1.4),0.,.90);
 float3 ink=mix(float3(uHome.eval(source*uScreen).rgb),float3(uBlur.eval(source*float2(270.,603.)).rgb),body*.38);
 float3 environment=float3(.14,.17,.24)+upper*float3(.40,.37,.43)+lower*float3(.18,.25,.32);
 float fresnel=.16+.45*sq(1.-n.z);
 float3 c=mix(ink,environment,body*(.38+fresnel));
 c+=body*(upper*float3(.21,.19,.23)+lower*float3(.075,.10,.13));
 c*=1.-body*.12*clamp(-n.y,0.,1.);
 return half4(half3(c),1.);
}
"""
    }
}
