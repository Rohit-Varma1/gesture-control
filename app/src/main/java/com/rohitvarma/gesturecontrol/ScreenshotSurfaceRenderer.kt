package com.rohitvarma.gesturecontrol

import android.graphics.*
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** The drafts' continuous surface on HWUI's GPU. Only the camera bounds are evaluated on the CPU. */
@RequiresApi(34)
internal class ScreenshotSurfaceRenderer(
    private val density: Float,
    private val widthPx: Int,
    private val heightPx: Int,
    wormhole: Boolean,
    depth: Float,
    twist: Float,
    private val gloss: Float,
    private val shadowStrength: Float,
) {
    val scene = ScreenshotSurfaceScene(wormhole, widthPx / density, heightPx / density).apply {
        this.depth = depth; this.twist = twist
    }
    private val shader = RuntimeShader(SURFACE_GEOMETRY_AGSL + SURFACE_PAINT_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = this@ScreenshotSurfaceRenderer.shader }
    private val shadowPaint = Paint().apply { color = Color.BLACK }
    private val shadowNode = RenderNode("Screenshot surface shadow").apply {
        setPosition(0, 0, (widthPx + 1) / 2, (heightPx + 1) / 2)
    }
    private val mesh: Mesh
    private var picture: Bitmap? = null
    private val levels = ArrayList<Bitmap>(3)
    private var shadowBlur = -1f

    init {
        val nx = if (wormhole) 72 else 24
        val ny = if (wormhole) 128 else 160
        val vertices = ByteBuffer.allocateDirect((nx + 1) * (ny + 1) * 8).order(ByteOrder.nativeOrder()).asFloatBuffer()
        // A small outside strip lets the fragment shader antialias the silhouette, including corners.
        for (j in 0..ny) for (i in 0..nx) {
            vertices.put(when(i) { 0 -> -.002f; nx -> 1.002f; else -> i.toFloat() / nx })
            vertices.put(when(j) { 0 -> -.002f; ny -> 1.002f; else -> j.toFloat() / ny })
        }
        vertices.rewind()
        scene.frame(.6f)
        val point = FloatArray(3)
        val depths = FloatArray(nx * ny) { q ->
            scene.surface((q % nx + .5f) / nx, (q / nx + .5f) / ny, point)
            point[2]
        }
        val indices = ByteBuffer.allocateDirect(nx * ny * 6 * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        // Both surfaces are continuous and do not intersect themselves. Back-to-front patches preserve
        // Ribbon's near lip over its inside; this order is stable throughout the accepted motion.
        for (q in depths.indices.sortedBy { depths[it] }) {
            val k = q / nx * (nx + 1) + q % nx
            indices.put(k.toShort()); indices.put((k + 1).toShort()); indices.put((k + nx + 1).toShort())
            indices.put((k + 1).toShort()); indices.put((k + nx + 2).toShort()); indices.put((k + nx + 1).toShort())
        }
        indices.rewind()
        mesh = Mesh(specification, Mesh.TRIANGLES, vertices, (nx + 1) * (ny + 1), indices,
            RectF(-64f, -64f, scene.width + 64f, scene.height + 64f))
        mesh.setFloatUniform("uSize", scene.width, scene.height)
        mesh.setFloatUniform("uKind", if (wormhole) 1f else 0f)
        mesh.setFloatUniform("uDepth", depth); mesh.setFloatUniform("uTwist", twist)
        shader.setFloatUniform("uSize", scene.width, scene.height)
        shader.setFloatUniform("uKind", if (wormhole) 1f else 0f)
        shader.setFloatUniform("uDepth", depth); shader.setFloatUniform("uTwist", twist)
        shader.setFloatUniform("uDp", density)
        shader.setFloatUniform("uGloss", gloss)
        scene.frame(0f)
    }

    fun warm(screen: Bitmap, blur: Bitmap) {
        if (picture === screen) return
        fun bitmapShader(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            // Like the WebGL draft: mipmaps and anisotropic sampling keep the compressed tunnel
            // and the grazing edges of the roll from shimmering as the source pixels converge.
            setMaxAnisotropy(8)
            setLocalMatrix(Matrix().apply { setScale(widthPx.toFloat() / bitmap.width, heightPx.toFloat() / bitmap.height) })
        }
        shader.setInputShader("shot", bitmapShader(screen))
        shader.setInputShader("blurred", bitmapShader(blur))
        levels.forEach { it.recycle() }; levels.clear()
        // RuntimeShader child sampling does not reliably choose a mip level for our returned mesh
        // coordinates. Prepare explicit levels so thin text and wallpaper remain smooth in the funnel.
        var previous = if (screen.config == Bitmap.Config.HARDWARE) screen.copy(Bitmap.Config.ARGB_8888, false) else screen
        repeat(6) { index ->
            val next = Bitmap.createScaledBitmap(previous, max(1, previous.width / 2), max(1, previous.height / 2), true)
            if (previous !== screen && previous !in levels && previous !== next) previous.recycle()
            if (index % 2 == 1) levels += next
            previous = next
        }
        levels.forEachIndexed { i, bitmap -> shader.setInputShader("shot${1 shl ((i + 1) * 2)}", bitmapShader(bitmap)) }
        shader.setFloatUniform("uTexelRatio", screen.width.toFloat() / widthPx)
        picture = screen
    }

    fun frame(seconds: Float) = scene.frame(seconds)

    fun draw(canvas: Canvas, dx: Float, fade: Float) {
        val s = scene
        mesh.setFloatUniform("uShape", s.bend, s.yaw, s.spin, s.envelope)
        mesh.setFloatUniform("uView", s.centerX + dx, s.centerY, s.scale, ScreenshotSurfaceScene.FOCUS)
        mesh.setFloatUniform("uOffset", s.offsetX, s.offsetY)
        mesh.setFloatUniform("uShadow", 0f)
        shader.setFloatUniform("uShape", s.bend, s.yaw, s.spin, s.envelope)
        shader.setFloatUniform("uView", s.centerX + dx, s.centerY, s.scale, ScreenshotSurfaceScene.FOCUS)
        shader.setFloatUniform("uRadius", s.radius)
        shader.setFloatUniform("uAlpha", fade)
        if (shadowStrength > 0f && s.radius > 0f) {
            val blur = (3f + 10f * s.envelope) * density * .5f
            if (abs(blur - shadowBlur) > .1f) {
                shadowNode.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL))
                shadowBlur = blur
            }
            mesh.setFloatUniform("uShadow", 1f)
            val c = shadowNode.beginRecording((widthPx + 1) / 2, (heightPx + 1) / 2)
            c.scale(density * .5f, density * .5f)
            c.drawMesh(mesh, BlendMode.MODULATE, shadowPaint)
            shadowNode.endRecording()
            shadowNode.alpha = (.26f * shadowStrength * fade * min(1f, s.radius / 8f)).coerceIn(0f, 1f)
            canvas.save()
            canvas.scale(2f, 2f)
            canvas.drawRenderNode(shadowNode)
            canvas.restore()
            mesh.setFloatUniform("uShadow", 0f)
        }
        canvas.save()
        canvas.scale(density, density)
        canvas.drawMesh(mesh, BlendMode.MODULATE, paint)
        canvas.restore()
    }

    fun release() { shadowNode.discardDisplayList(); picture = null; levels.forEach { it.recycle() }; levels.clear() }

    companion object {
        private val specification: MeshSpecification by lazy {
            MeshSpecification.make(
                arrayOf(MeshSpecification.Attribute(MeshSpecification.TYPE_FLOAT2, 0, "tex")), 8,
                arrayOf(MeshSpecification.Varying(MeshSpecification.TYPE_FLOAT3, "uvq")),
                SURFACE_GEOMETRY_AGSL + SURFACE_VERTEX_AGSL,
                """float2 main(const Varyings v, out half4 color) {
                    color = half4(1.0); return v.uvq.xy / v.uvq.z;
                }""",
            )
        }
    }
}

private const val SURFACE_GEOMETRY_AGSL = """
uniform float2 uSize;
uniform float4 uShape;
uniform float4 uView;
uniform float uKind;
uniform float uDepth;
uniform float uTwist;
float3 surfaceTurn(float3 p) {
    float cy=cos(uShape.y), sy=sin(uShape.y), cz=cos(uShape.z), sz=sin(uShape.z);
    float3 q=float3(cy*p.x+sy*p.z,p.y,-sy*p.x+cy*p.z);
    return float3(cz*q.x-sz*q.y,sz*q.x+cz*q.y,q.z);
}
float3 surfacePoint(float2 uv) {
    if(uKind>.5) {
        float2 q=uv*2.-1.;
        float2 disc=float2(q.x*sqrt(max(.001,1.-q.y*q.y*.5)),q.y*sqrt(max(.001,1.-q.x*q.x*.5)));
        float2 v=mix(q,disc,uShape.x);float r=clamp(length(disc),0.,1.);
        float a=uTwist*uShape.x*6.2*(1.-r)*(1.-r);
        v=float2(cos(a)*v.x-sin(a)*v.y,sin(a)*v.x+cos(a)*v.y);
        float bowl=max(0.,1.-r*r);
        return float3(v.x*uSize.x*.5,v.y*mix(uSize.y,uSize.x,uShape.x)*.5,-uDepth*uShape.x*2100.*bowl*bowl);
    }
    float2 v=(uv-.5)*uSize;float cb=cos(.14),sb=sin(.14);
    float a=cb*v.x+sb*v.y,b=-sb*v.x+cb*v.y,k=uShape.x/uSize.y;
    float theta=k*b,y=b,z=0.;
    if(abs(k)>.000001){y=sin(theta)/k;z=(1.-cos(theta))/k;}
    return float3(cb*a-sb*y,sb*a+cb*y,z);
}
"""

private const val SURFACE_VERTEX_AGSL = """
uniform float2 uOffset;
uniform float uShadow;
Varyings main(const Attributes a) {
    Varyings v;float3 p=surfaceTurn(surfacePoint(a.tex));
    float q=uView.w/(uView.w-p.z);
    v.position=uView.xy+uView.z*(p.xy*q-uOffset);
    if(uShadow>.5)v.position+=float2(7.+18.*uShape.w,12.+24.*uShape.w)*uShape.w;
    // HWUI's position is 2D. Carry reciprocal depth explicitly for perspective-correct sampling.
    v.uvq=float3(a.tex*uSize*q,q);
    return v;
}
"""

private const val SURFACE_PAINT_AGSL = """
uniform shader shot;
uniform shader shot4;
uniform shader shot16;
uniform shader shot64;
uniform shader blurred;
uniform float uTexelRatio;
uniform float uDp;
uniform float uGloss;
uniform float uRadius;
uniform float uAlpha;
float surfaceBox(float2 p,float2 h,float r){r=min(r,min(h.x,h.y));float2 q=abs(p)-h+r;return length(max(q,0.))+min(max(q.x,q.y),0.)-r;}
half4 main(float2 xy) {
    float2 uv=xy/uSize;float3 p=surfacePoint(uv);
    float3 n,du,dv;
    if(uKind>.5){
        du=(surfacePoint(uv+float2(.0003,0.))-surfacePoint(uv-float2(.0003,0.)))/(.0006*uSize.x);
        dv=(surfacePoint(uv+float2(0.,.0003))-surfacePoint(uv-float2(0.,.0003)))/(.0006*uSize.y);
        n=normalize(cross(du,dv));
    }else{
        float2 q=(uv-.5)*uSize;float theta=uShape.x/uSize.y*(-sin(.14)*q.x+cos(.14)*q.y);
        float cb=cos(.14),sb=sin(.14),ct=cos(theta),st=sin(theta);
        n=float3(sb*st,-cb*st,ct);
        du=float3(cb*cb+sb*sb*ct,cb*sb*(1.-ct),-sb*st);
        dv=float3(cb*sb*(1.-ct),sb*sb+cb*cb*ct,cb*st);
    }
    p=surfaceTurn(p);n=normalize(surfaceTurn(n));du=surfaceTurn(du);dv=surfaceTurn(dv);
    float d=surfaceBox(xy-uSize*.5,uSize*.5,uRadius/max(uView.z,.01));
    float pixelScale=uView.z*uView.w/max(50.,uView.w-p.z)*uDp;
    float alpha=clamp(.5-d*pixelScale,0.,1.)*uAlpha;
    if(alpha<=0.)return half4(0.);
    float3 v=normalize(float3(0.,0.,uView.w)-p),l=normalize(float3(-.42,-.58,.77));
    bool front=dot(n,v)>0.;if(!front)n=-n;
    float diffuse=clamp(1.+.55*(dot(n,l)-.77),.50,1.16);
    float cameraZ=max(50.,uView.w-p.z),projection=uView.z*uView.w/cameraZ;
    float2 jx=projection*(du.xy+p.xy*du.z/cameraZ),jy=projection*(dv.xy+p.xy*dv.z/cameraZ);
    float footprint=abs(jx.x*jy.y-jx.y*jy.x)/max(.0001,max(length(jx),length(jy)));
    float lod=clamp(log2(uTexelRatio/max(.001,footprint)),0.,6.);
    float2 tex=xy*uDp;float3 c;
    if(lod<2.)c=mix(float3(shot.eval(tex).rgb),float3(shot4.eval(tex).rgb),lod*.5);
    else if(lod<4.)c=mix(float3(shot4.eval(tex).rgb),float3(shot16.eval(tex).rgb),(lod-2.)*.5);
    else c=mix(float3(shot16.eval(tex).rgb),float3(shot64.eval(tex).rgb),(lod-4.)*.5);
    if(!front){
        float3 reflected=float3(blurred.eval(float2(uSize.x-xy.x,xy.y)*uDp).rgb);
        c=mix(float3(.38,.42,.49),reflected,.34)+float3(.065,.07,.08)*sin(uv.y*3.14159);
        float edge=1.-abs(dot(n,v));c+=float3(.08,.07,.09)*edge*edge;
    }
    c*=diffuse;
    float spec=pow(max(dot(reflect(-v,n),l),0.),24.);
    float sb=(dot(reflect(-v,n),normalize(float3(.3,-.2,.93)))-.94)/.055;
    float band=exp(-sb*sb);
    c+=float3(.89,.95,1.)*(spec*.20+band*.10)*uGloss*uShape.w;
    float edge=exp(-abs(d+1.2/max(uView.z,.05))*uView.z/.8);
    c+=float3(.16,.20,.25)*edge*min(1.,uShape.w*4.+.5);
    return half4(half3(clamp(c,0.,1.)*alpha),half(alpha));
}
"""

/** The same mid-tone glass shelf, adapted to the available two, three or four screenshot actions. */
internal const val SCREENSHOT_SURFACE_BG_AGSL = """
uniform float4 uSurface;
uniform float4 uTray;
uniform float4 uRows;
uniform float2 uActions;
half4 main(float2 xy){
    float2 p=xy/uDp;float env=uSurface.x,opening=uSurface.y;
    float k=1.-.23*env;float4 acc=float4(0.);
    if(opening>.001){
        float d=sdBox(p,uTray.xy,uTray.zw,19.);
        float ds=sdBox(p-float2(0.,9.),uTray.xy,uTray.zw,19.);
        k*=1.-.23*(1.-ss(-1.,18.,ds));
        if(d<2.){
            float2 n=normalize((p-uTray.xy)/max(uTray.zw,float2(1.))+float2(.001));
            float rim=pow(clamp(1.+d/14.,0.,1.),3.);
            float3 glass=blurLAt(p-n*rim*18.);
            glass=mix(glass,float3(.23,.25,.31),.35);glass*=.31/max(luma(glass),.035);
            glass+=float3(.12,.15,.19)*rim*max(dot(n,normalize(float2(-.5,-.8))),0.);
            glass+=float3(.21)*exp(-abs(d+.6)/.55);
            for(int i=0;i<4;i++){
                if(float(i)<uRows.z){
                    float2 center=float2(uRows.x,uRows.y+52.*float(i));
                    float tile=sdBox(p,center,float2(62.,22.),12.);
                    glass*=1.-.12*cover(tile);
                    if(abs(uActions.x-float(i))<.5)glass+=float3(.12)*cover(tile);
                }
            }
            acc=over(acc,glass,cover(d));
        }
    }
    return outp(acc,k,.32*env,blurLAt(p),float3(0.));
}
"""
