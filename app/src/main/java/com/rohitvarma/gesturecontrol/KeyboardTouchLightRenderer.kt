package com.rohitvarma.gesturecontrol

import android.graphics.*
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.*

/** The three approved touch-led studies. Cached geometry protects learned Gboard ink, not whole key faces. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class KeyboardTouchLightRenderer {
    private val shader = runCatching { RuntimeShader(TOUCH_LIGHT_AGSL) }
        .onFailure { Log.e(KeyboardLightView.TAG, "Touch light program did not compile", it) }.getOrNull()
    private val paint = Paint().apply { shader = this@KeyboardTouchLightRenderer.shader }
    private var geometry: Bitmap? = null
    private var geometryKey: List<Any?>? = null
    private val fallback = Bitmap.createBitmap(intArrayOf(Color.rgb(48,53,67)), 1, 1, Bitmap.Config.ARGB_8888)
    private val points = FloatArray(32)
    private val rectangles = FloatArray(32)

    fun draw(canvas: Canvas, width: Int, height: Int, now: Long, plates: KeyboardPlates,
             glyphs: List<KeyboardThemeArt.Cover>?, settings: KeyboardLightSettings, presses: List<KeyboardPress>, density: Float, backdrop: Bitmap?) {
        val shader = shader ?: return
        if (settings.strengthPercent == 0 || width <= 0 || height <= 0) return
        val length = settings.lengthPercent / 100f
        val life = when (settings.style) { KeyboardLightStyle.SATIN_GLINT -> 2600; KeyboardLightStyle.INNER_AMBER -> 3200; else -> 3400 } * length
        val last = presses.lastOrNull() ?: return
        if (now - last.atMillis >= life) return
        val chosen = presses.takeLast(8).filter { settings.style == KeyboardLightStyle.SATIN_CURRENT || now - it.atMillis < life }
        points.fill(0f); rectangles.fill(0f)
        chosen.forEachIndexed { i, p ->
            val r = plates.plates.minByOrNull { hypot(p.x-(it.left+it.right)/2, p.y-(it.top+it.bottom)/2) } ?: return@forEachIndexed
            points[i*4] = (r.left+r.right)/2/width; points[i*4+1] = (r.top+r.bottom)/2/width
            points[i*4+2] = (now-p.atMillis)/1000f; points[i*4+3] = 1f
            rectangles[i*4] = r.left/width; rectangles[i*4+1] = r.top/width
            rectangles[i*4+2] = r.right/width; rectangles[i*4+3] = r.bottom/width
        }
        val key = listOf(width, height, plates.plates, glyphs, density)
        if (key != geometryKey) { geometry?.recycle(); geometry = makeGeometry(width, height, plates, glyphs, density); geometryKey = key }
        shader.setInputShader("uBoard", BitmapShader(backdrop ?: fallback, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setInputShader("uGeometry", BitmapShader(geometry!!, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        shader.setFloatUniform("uP", points); shader.setFloatUniform("uR", rectangles)
        shader.setIntUniform("uN", chosen.size); shader.setIntUniform("uStyle", settings.style.mode-17)
        shader.setFloatUniform("uBrightness", settings.strengthPercent/100f)
        shader.setFloatUniform("uLength", length); shader.setFloatUniform("uSize", settings.sizePercent/100f)
        shader.setFloatUniform("uHue", settings.hue.toFloat()); shader.setFloatUniform("uOneColour", if (settings.oneColour) 1f else 0f)
        shader.setFloatUniform("uAdds", if (KeyboardThemeArt.screenAddsLight) 1f else 0f)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun makeGeometry(w: Int, h: Int, plates: KeyboardPlates, glyphs: List<KeyboardThemeArt.Cover>?, density: Float): Bitmap {
        val pixels = IntArray(w*h)
        val k = density/2.625f
        for (y in 0 until h) {
            val top = ((y-plates.keysTop+7*k)/(16*k)).coerceIn(0f,1f)
            val bottom = ((plates.keysBottom-12*k-y)/(14*k)).coerceIn(0f,1f)
            val alpha = (255*top*top*(3-2*top)*bottom*bottom*(3-2*bottom)).roundToInt()
            for (x in 0 until w) pixels[y*w+x] = alpha shl 24
        }
        for (r in plates.plates) {
            val cx=(r.left+r.right)/2; val cy=(r.top+r.bottom)/2
            val hw=(r.right-r.left)/2; val hh=(r.bottom-r.top)/2
            if (hw<=0 || hh<=0) continue
            val radius=min(23*k,min(hw,hh))
            for (y in max(0,floor(r.top).toInt()) until min(h,ceil(r.bottom).toInt()))
                for (x in max(0,floor(r.left).toInt()) until min(w,ceil(r.right).toInt())) {
                    val qx=abs(x+.5f-cx)-hw+radius; val qy=abs(y+.5f-cy)-hh+radius
                    val sd=hypot(max(qx,0f),max(qy,0f))+min(max(qx,qy),0f)-radius
                    val face=(-sd/(3*k)).coerceIn(0f,1f)
                    val red=(((x+.5f-cx)/hw+1)*127.5f).roundToInt().coerceIn(0,255)
                    val green=(((y+.5f-cy)/hh+1)*127.5f).roundToInt().coerceIn(0,255)
                    pixels[y*w+x]=(pixels[y*w+x] and -0x1000000) or (red shl 16) or (green shl 8) or (face*255).roundToInt()
                }
        }
        // Without learned ink, reserve each whole face; never invent rectangular holes around text.
        if (glyphs == null) for (r in plates.plates) {
            for (y in max(0,r.top.toInt()) until min(h,r.bottom.toInt()))
                for (x in max(0,r.left.toInt()) until min(w,r.right.toInt())) pixels[y*w+x]=0
        } else for (g in glyphs) {
            val ink=g.label
            if (ink == null || g.labelWidth<=0) {
                for (y in max(0,g.top) until min(h,g.bottom)) for (x in max(0,g.left) until min(w,g.right)) pixels[y*w+x]=0
                continue
            }
            val pad=max(1,(2*k).roundToInt())
            for (i in ink.indices) if (ink[i]>.05f) {
                val xx=g.labelLeft+i%g.labelWidth; val yy=g.labelTop+i/g.labelWidth
                for (y in max(0,yy-pad)..min(h-1,yy+pad)) for (x in max(0,xx-pad)..min(w-1,xx+pad)) pixels[y*w+x]=0
            }
        }
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)
    }
    fun release() { geometry?.recycle(); geometry=null; geometryKey=null }
}

internal val TOUCH_LIGHT_AGSL = """
uniform float2 uResolution;
uniform shader uGeometry;
uniform shader uBoard;
uniform float4 uP[8];uniform float4 uR[8];uniform int uN;uniform int uStyle;
uniform float uBrightness;uniform float uLength;uniform float uSize;uniform float uHue;uniform float uOneColour;uniform float uAdds;
float3 hsv(float h){float3 c=clamp(abs(fract(float3(h)+float3(0.,.6666667,.3333333))*6.-3.)-1.,0.,1.);return mix(float3(.22),float3(1.),c);}
float segment(float2 p,float2 a,float2 b){float2 v=b-a;float t=clamp(dot(p-a,v)/max(dot(v,v),.000001),0.,1.);return length(p-a-v*t);}
half4 main(float2 coord){
 float2 xy=coord/uResolution.x;
 float4 geom=uGeometry.eval(coord);geom.rgb/=max(geom.a,.001);float mask=geom.a*(uStyle==2?1.:geom.b);
 if(mask<.002||uBrightness<=0.){return half4(0.);}
 float3 light=float3(0.);float scale=sqrt(max(uSize,.25));
 if(uStyle<2){
  for(int i=0;i<8;i++){
   if(i>=uN)break;float age=uP[i].z/max(uLength,.25);float life=uStyle==0?2.6:3.2;
   if(age<0.||age>=life)continue;float phase=age/life;float env=(1.-exp(-age/.035))*pow(max(0.,1.-phase),1.25);
   float2 center=(uR[i].xy+uR[i].zw)*.5;float2 span=max((uR[i].zw-uR[i].xy)*.90,float2(.11,.12))*scale;
   float2 away=(xy-center)/span;float reach=exp(-dot(away,away)*.85);float2 q=geom.rg*2.-1.;float3 field;
   if(uStyle==0){
    float sweep=q.x*.65+q.y*.85-(-.55+phase*2.15);
    float sheen=exp(-sweep*sweep/(.10*scale));float shoulder=exp(-(sweep+.22)*(sweep+.22)/(.20*scale));
    field=float3(.76,.84,1.)*sheen*.46+float3(.55,.46,.91)*shoulder*.14;
   }else{
    float level=.30+.16*sin(phase*4.2+q.x*1.5);
    float body=exp(-q.x*q.x*.65-(q.y-.40)*(q.y-.40)*.80)*smoothstep(level-.40,level+.20,q.y);
    float meniscus=exp(-(q.y-level)*(q.y-level)/.025)*exp(-q.x*q.x*1.2);
    field=float3(1.,.47,.17)*body*.65+float3(1.,.83,.52)*meniscus*.22;
   }
   light=max(light,field*env*reach);
  }
 }else if(uN>0){
  float youngest=10000.;for(int i=0;i<8;i++){if(i>=uN)break;youngest=min(youngest,uP[i].z);}
  float age=youngest/max(uLength,.25);float phase=age/3.4;
  if(age>=0.&&phase<1.){
   float distance=100.;
   if(uN==1)distance=length(xy-uP[0].xy);
   for(int i=0;i<7;i++){if(i>=uN-1)break;distance=min(distance,segment(xy,uP[i].xy,uP[i+1].xy));}
   // A quadratic spline replaces the sharp polyline once three touches exist.
   if(uN>=3){distance=min(length(xy-uP[0].xy),100.);for(int i=0;i<6;i++){
    if(i>=uN-2)break;float2 a=(uP[i].xy+uP[i+1].xy)*.5,b=uP[i+1].xy,c=(uP[i+1].xy+uP[i+2].xy)*.5;
    if(i==0)distance=min(distance,segment(xy,uP[0].xy,a));
    float2 prev=a;for(int j=1;j<=8;j++){float t=float(j)/8.;float2 cur=(1.-t)*(1.-t)*a+2.*(1.-t)*t*b+t*t*c;distance=min(distance,segment(xy,prev,cur));prev=cur;}
    if(i==uN-3)distance=min(distance,segment(xy,c,uP[i+2].xy));
   }}
   float width=.014*scale;float body=exp(-distance*distance/(width*width));float gloss=exp(-distance*distance/(width*width*.18));
   float attackAge=uP[0].z/max(uLength,.25);
   float env=(1.-exp(-attackAge/.035))*pow(max(0.,1.-phase),1.3);
   light=(float3(.45,.60,1.)*body*.36+float3(.92,.86,.71)*gloss*.22)*env;
  }
 }
 if(uOneColour>.5)light=hsv(uHue/360.)*max(light.r,max(light.g,light.b));
 light=(float3(1.)-exp(-light*uBrightness*1.6))*mask;
 float4 board=uBoard.eval(coord);
 float3 under=clamp(board.rgb+float3(16.,19.,28.)/255.*(1.-board.a),float3(0.),float3(1.));
 // added as drawn where the screen adds light (KeyboardThemeArt.screenAddsLight); elsewhere plain see-through pixels
 // landing on under+light*(1-under): the Oppo Find X9's display hardware drops colour with alpha 0
 if(uAdds>.5)return half4(half3(light*(1.-under)),0.);
 float a=clamp(max(light.r,max(light.g,light.b)),0.,1.);
 return half4(half3(clamp(light*(1.-under)+under*a,float3(0.),float3(a))),half(a));
}

"""
