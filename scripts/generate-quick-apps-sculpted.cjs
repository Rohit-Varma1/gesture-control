#!/usr/bin/env node
/** Offline lighting maps from the approved October 9, 2026 Quick Apps drafts.
 * Requires Playwright + Chrome. Run: node scripts/generate-quick-apps-sculpted.cjs
 * No app icons are baked in. Geometry, normals, sidewalls and shadows are canonical.
 * R = diffuse / 1.5; G = sheen / 128; B = 0; alpha = coverage. (The drafts' grain moved a
 * pixel by at most 0.3 of one step, invisible, and made the PNGs six times bigger.)
 * Native ColorMatrix reconstruction supplies the panel hue without repainting geometry.
 */
const { chromium } = require('playwright');
const fs = require('node:fs');
const path = require('node:path');
const output = path.resolve(__dirname, '../app/src/main/res/drawable-nodpi');
(async () => {
const browser = await chromium.launch({headless:true,channel:'chrome'});
const page = await browser.newPage();
const maps = await page.evaluate(() => {
  const W=440,R=2;
  let rows=4,H=390;
  const xs=[65,168,272,375];
  let ys=[58,143,228,313];
  const palettes={Olive:[72,88,57],Ink:[40,59,66],Slate:[65,69,82],Clay:[94,67,57]};
  const design={tone:'Olive'};
  const surfaces={};
  const clamp=(x,a=0,b=1)=>Math.min(b,Math.max(a,x));
  const smooth=t=>{t=clamp(t);return t*t*(3-2*t)};
  function union(a,b,k=10){const h=clamp(.5+.5*(a-b)/k);return b*(1-h)+a*h+k*h*(1-h)}
  // Canonical geometry, in panel pixels. The same centres are used for every draft.
  function rr(x,y,cx,cy,w,h,r){const qx=Math.abs(x-cx)-w/2+r,qy=Math.abs(y-cy)-h/2+r;return -(Math.hypot(Math.max(qx,0),Math.max(qy,0))+Math.min(Math.max(qx,qy),0)-r)}
  function segment(x,y,ax,ay,bx,by){const dx=bx-ax,dy=by-ay,t=clamp(((x-ax)*dx+(y-ay)*dy)/(dx*dx+dy*dy));return Math.hypot(x-ax-t*dx,y-ay-t*dy)}
  const spiralCorners=[[65,58],[375,58],[375,313],[65,313],[65,143],[272,143],[272,228],[168,228]];
  const spiralPath=[spiralCorners[0]];
  for(let i=1;i<spiralCorners.length-1;i++){
    const a=spiralCorners[i-1],b=spiralCorners[i],c=spiralCorners[i+1],ab=Math.hypot(b[0]-a[0],b[1]-a[1]),bc=Math.hypot(c[0]-b[0],c[1]-b[1]),r=23;
    const start=[b[0]-(b[0]-a[0])*r/ab,b[1]-(b[1]-a[1])*r/ab],end=[b[0]+(c[0]-b[0])*r/bc,b[1]+(c[1]-b[1])*r/bc];
    spiralPath.push(start);
    for(let j=1;j<=9;j++){const t=j/9,k=1-t;spiralPath.push([k*k*start[0]+2*k*t*b[0]+t*t*end[0],k*k*start[1]+2*k*t*b[1]+t*t*end[1]])}
  }
  spiralPath.push(spiralCorners[spiralCorners.length-1]);
  const lengths=[0];for(let n=1;n<spiralPath.length;n++)lengths.push(lengths[n-1]+Math.hypot(spiralPath[n][0]-spiralPath[n-1][0],spiralPath[n][1]-spiralPath[n-1][1]));
  function spiralDistance(x,y){let d=1e4,s=0;for(let n=1;n<spiralPath.length;n++){const a=spiralPath[n-1],b=spiralPath[n],dx=b[0]-a[0],dy=b[1]-a[1],t=clamp(((x-a[0])*dx+(y-a[1])*dy)/(dx*dx+dy*dy)),v=Math.hypot(x-a[0]-t*dx,y-a[1]-t*dy);if(v<d){d=v;s=(lengths[n-1]+t*(lengths[n]-lengths[n-1]))/lengths[lengths.length-1]}}return [d,s]}
  function edgeHeight(d,b=5){return b*Math.sin(clamp(d/b)*Math.PI/2)}
  // Capacity variants use the same occupied grid centres and margins. The approved four-row
  // branch below is deliberately unchanged; short cards do not crush its unused three rows.
  const compactSpirals={
    1:[[65,58],[375,58]],
    2:[[168,58],[375,58],[375,143],[65,143],[65,58]],
    3:[[65,58],[375,58],[375,228],[65,228],[65,143],[272,143]],
  };
  const compactPaths={};
  for(const [capacity,corners] of Object.entries(compactSpirals)){
    const points=[corners[0]],lengths=[0];
    for(let i=1;i<corners.length-1;i++){
      const a=corners[i-1],b=corners[i],c=corners[i+1];
      const ab=Math.hypot(b[0]-a[0],b[1]-a[1]),bc=Math.hypot(c[0]-b[0],c[1]-b[1]),radius=23;
      const start=[b[0]-(b[0]-a[0])*radius/ab,b[1]-(b[1]-a[1])*radius/ab];
      const end=[b[0]+(c[0]-b[0])*radius/bc,b[1]+(c[1]-b[1])*radius/bc];
      points.push(start);
      for(let j=1;j<=9;j++){
        const t=j/9,k=1-t;
        points.push([k*k*start[0]+2*k*t*b[0]+t*t*end[0],k*k*start[1]+2*k*t*b[1]+t*t*end[1]]);
      }
    }
    points.push(corners[corners.length-1]);
    for(let i=1;i<points.length;i++)lengths.push(lengths[i-1]+Math.hypot(points[i][0]-points[i-1][0],points[i][1]-points[i-1][1]));
    compactPaths[capacity]={points,lengths};
  }
  function compactSpiralDistance(x,y){
    const {points,lengths}=compactPaths[rows];let distance=1e4,along=0;
    for(let i=1;i<points.length;i++){
      const a=points[i-1],b=points[i],dx=b[0]-a[0],dy=b[1]-a[1];
      const t=clamp(((x-a[0])*dx+(y-a[1])*dy)/(dx*dx+dy*dy));
      const current=Math.hypot(x-a[0]-t*dx,y-a[1]-t*dy);
      if(current<distance){distance=current;along=(lengths[i-1]+t*(lengths[i]-lengths[i-1]))/lengths[lengths.length-1]}
    }
    return [distance,along];
  }
  function compactField(kind,x,y){
    const cut=(4-rows)*85,centre=185.5-cut/2;
    let d,z;
    if(kind==='spiral'){
      const [t,along]=compactSpiralDistance(x,y);d=36-t;
      if(d<0)return null;
      return[d,6+25*smooth(along)+edgeHeight(d,3.5)+9*Math.cos(t/36*Math.PI/2)];
    }
    if(kind==='core'){
      let island;
      if(rows===1){
        // No unoccupied island row: the central pair remains raised, joined to the outer
        // landings by the same low cross-member. Every glyph still has a complete landing.
        island=rr(x,y,220,centre,169,72,34);
        const ends=Math.max(rr(x,y,65,centre,78,72,35),rr(x,y,375,centre,78,72,35));
        const bridge=rr(x,y,220,centre,350,23,11);
        d=union(union(ends,island,6),bridge,9);
      }else{
        const outside=rr(x,y,220,centre,388,327-cut,37);
        const inside=rr(x,y,220,centre,249,rows===2?127:177-cut,rows===2?28:43);
        island=rr(x,y,220,centre,169,rows===2?157:156-cut,34);
        const vertical=rr(x,y,220,centre,25,292-cut,12);
        const horizontal=rr(x,y,220,centre,350,23,11);
        d=union(union(Math.min(outside,-inside),island,6),union(vertical,horizontal,8),9);
      }
      if(d<0)return null;
      const nearIsland=clamp((island+62)/72);
      return[d,9+24*smooth(nearIsland)+edgeHeight(d,4)+4*Math.sin(clamp(d/35)*Math.PI/2)];
    }
    if(kind==='cantilever'){
      const spine=rr(x,y,35,186-cut/2,32,306-cut,14);d=spine;z=24+edgeHeight(d,4);
      for(const cy of ys){
        const u=(x-220)/196,bow=6*(1-u*u),sd=rr(x,y,220,cy+bow,396,66,14);
        if(sd>d){d=sd;const v=clamp((y-cy-bow+33)/66),weight=smooth((x-32)/42);z=(20-14*v+16*Math.pow(u,4)+edgeHeight(d,3.2)+3*Math.sin(v*Math.PI))*weight+28*(1-weight);}
      }
      d=union(d,spine,9);
      return d<0?null:[d,z];
    }
    if(kind==='tension'){
      const halfHeight=169-cut/2,u=(x-220)/202,v=(y-centre)/halfHeight;
      // The side pinch was 20; at 10 a square icon in an outer column clears the edge up to 115%.
      const horizontalHalf=202-10*Math.pow(Math.max(0,1-v*v),2);
      // Keep the inward bow proportional to the shorter sheet, so its first/last row does
      // not intersect the edge when only one or two rows fit in the real panel.
      const verticalHalf=halfHeight-18*(halfHeight/169)*Math.pow(Math.max(0,1-u*u),2);
      d=Math.min(rr(x,y,220,centre,horizontalHalf*2,verticalHalf*2,22),rr(x,y,220,centre,404,halfHeight*2,22));
      if(d<0)return null;
      const foldOffset=.045*Math.sin(v*3.2),relief=.55+.45*(rows-1)/3;
      z=4+relief*(16*(u*u+v*v)+28*u*u*v*v+6*Math.exp(-Math.pow((Math.abs(u)-Math.abs(v)-foldOffset)/.105,2))*(u*u+v*v))+edgeHeight(d,2.6);
      return[d,z];
    }
    if(kind==='lattice'){
      d=-1000;
      for(const cy of ys)d=union(d,21-segment(x,y,65,cy,375,cy),14);
      for(const cx of xs)d=union(d,17-(rows===1?Math.hypot(x-cx,y-58):segment(x,y,cx,58,cx,ys[rows-1])),13);
      for(const cy of ys)for(const cx of xs)d=union(d,32-Math.hypot(x-cx,y-cy),12);
      if(d<0)return null;
      return[d,10+12*Math.sin(clamp(d/32)*Math.PI/2)+edgeHeight(d,3)];
    }
    return null;
  }
  function field(kind,x,y){
    if(rows<4)return compactField(kind,x,y);
    let d,z;
    if(kind==='spiral'){
      const [t,along]=spiralDistance(x,y);d=36-t;
      if(d<0)return null;
      z=6+25*smooth(along)+edgeHeight(d,3.5)+9*Math.cos(t/36*Math.PI/2);
      return [d,z];
    }
    if(kind==='core'){
      const outside=rr(x,y,220,185.5,388,327,37);
      const inside=rr(x,y,220,185.5,249,177,43);
      const island=rr(x,y,220,185.5,169,156,34);
      const vertical=rr(x,y,220,185.5,25,292,12);
      const horizontal=rr(x,y,220,185.5,350,23,11);
      d=union(union(Math.min(outside,-inside),island,6),union(vertical,horizontal,8),9);
      if(d<0)return null;
      const nearIsland=clamp((island+62)/72);
      z=9+24*smooth(nearIsland)+edgeHeight(d,4)+4*Math.sin(clamp(d/35)*Math.PI/2);
      return [d,z];
    }
    if(kind==='cantilever'){
      const spine=rr(x,y,35,186,32,306,14);d=spine;z=24+edgeHeight(d,4);
      for(let row=0;row<4;row++){
        const cy=ys[row],u=(x-220)/196,bow=6*(1-u*u),sd=rr(x,y,220,cy+bow,396,66,14);
        if(sd>d){d=sd;const v=clamp((y-cy-bow+33)/66),weight=smooth((x-32)/42);z=(20-14*v+16*Math.pow(u,4)+edgeHeight(d,3.2)+3*Math.sin(v*Math.PI))*weight+28*(1-weight);}
      }
      d=union(d,spine,9);
      if(d<0)return null;
      return[d,z];
    }
    if(kind==='tension'){
      const u=(x-220)/202,v=(y-185.5)/169;
      // The side pinch was 20; at 10 a square icon in an outer column clears the edge up to 115%.
      const horizontalHalf=202-10*Math.pow(Math.max(0,1-v*v),2);
      const verticalHalf=169-18*Math.pow(Math.max(0,1-u*u),2);
      d=Math.min(rr(x,y,220,185.5,horizontalHalf*2,verticalHalf*2,22),rr(x,y,220,185.5,404,338,22));
      if(d<0)return null;
      z=4+16*(u*u+v*v)+28*u*u*v*v+edgeHeight(d,2.6);
      const foldOffset=.045*Math.sin(v*3.2);
      z+=6*Math.exp(-Math.pow((Math.abs(u)-Math.abs(v)-foldOffset)/.105,2))*(u*u+v*v);
      return[d,z];
    }
    if(kind==='fold'){
      d=rr(x,y,220,185.5,400,338,14);
      if(d<0)return null;
      const u=(x-20)/200,v=(y-16.5)/169,col=clamp(Math.floor(u),0,1),row=clamp(Math.floor(v),0,1),a=u-col,b=v-row;
      const vertices=[[12,29,5],[44,8,37],[7,46,16]],z00=vertices[row][col],z10=vertices[row][col+1],z01=vertices[row+1][col],z11=vertices[row+1][col+1];
      if((col+row)%2===0){if(a+b<1)z=z00+(z10-z00)*a+(z01-z00)*b;else z=z11+(z01-z11)*(1-a)+(z10-z11)*(1-b)}
      else{if(a>b)z=z00+(z10-z00)*a+(z11-z10)*b;else z=z00+(z11-z01)*a+(z01-z00)*b}
      z+=edgeHeight(d,2.2);
      return[d,z];
    }
    if(kind==='lattice'){
      d=-1000;
      for(const cy of ys)d=union(d,21-segment(x,y,65,cy,375,cy),14);
      for(const cx of xs)d=union(d,17-segment(x,y,cx,58,cx,313),13);
      for(const cy of ys)for(const cx of xs)d=union(d,32-Math.hypot(x-cx,y-cy),12);
      if(d<0)return null;
      z=10+12*Math.sin(clamp(d/32)*Math.PI/2)+edgeHeight(d,3);
      return[d,z];
    }
    return null;
  }
  function softenSpiralBends(width,height,z,distance,mask){
    const corners=(rows===4?spiralCorners:compactSpirals[rows]).slice(1,-1);
    if(!corners.length)return;
    // Three separable box passes approximate a 10 px Gaussian on the surface height.
    // Normalise by coverage so a transparent opening never pulls its neighbours downward.
    // The original mask and outer bevel remain exact; only the bend's inner landing changes.
    let heights=new Float32Array(z.length),weights=new Float32Array(z.length);
    for(let i=0;i<z.length;i++)if(mask[i]){
      heights[i]=z[i]-edgeHeight(distance[i],3.5);weights[i]=1;
    }
    const radius=10*R,span=radius*2+1;
    function blur(source,horizontal){
      const result=new Float32Array(source.length);
      const lines=horizontal?height:width,length=horizontal?width:height,stride=horizontal?1:width;
      for(let line=0;line<lines;line++){
        const start=horizontal?line*width:line;
        let sum=0;
        for(let n=0;n<=radius;n++)sum+=source[start+n*stride];
        for(let n=0;n<length;n++){
          result[start+n*stride]=sum/span;
          if(n-radius>=0)sum-=source[start+(n-radius)*stride];
          if(n+radius+1<length)sum+=source[start+(n+radius+1)*stride];
        }
      }
      return result;
    }
    for(let pass=0;pass<3;pass++)for(const horizontal of [true,false]){
      heights=blur(heights,horizontal);weights=blur(weights,horizontal);
    }
    for(let iy=0;iy<height;iy++)for(let ix=0;ix<width;ix++){
      const at=iy*width+ix;if(!mask[at]||weights[at]<.001)continue;
      const x=(ix+.5)/R,y=(iy+.5)/R;
      let nearest=1e4;for(const corner of corners)nearest=Math.min(nearest,Math.hypot(x-corner[0],y-corner[1]));
      const influence=(1-smooth((nearest-48)/32))*smooth((distance[at]-4)/10);
      const softened=heights[at]/weights[at]+edgeHeight(distance[at],3.5);
      z[at]+=(softened-z[at])*influence;
    }
  }
  function prepare(kind){
    // A mirrored kind is the same shape reflected left to right (for a panel opened from the
    // left handle), still lit from the top left like every other map.
    const mirrored=kind.endsWith('_mirrored'),shape=mirrored?kind.slice(0,-9):kind;
    const width=W*R,height=H*R,count=width*height;
    const z=new Float32Array(count),distance=new Float32Array(count),mask=new Uint8Array(count);
    for(let iy=0;iy<height;iy++)for(let ix=0;ix<width;ix++){
      const x=(ix+.5)/R,at=iy*width+ix,f=field(shape,mirrored?W-x:x,(iy+.5)/R);
      if(f){mask[at]=1;distance[at]=f[0];z[at]=f[1]}
    }
    if(shape==='spiral')softenSpiralBends(width,height,z,distance,mask);
    return {width,height,z,distance,mask};
  }
  function paint(kind,canvas){
    const cacheKey=kind+rows;
    const data=surfaces[cacheKey]||(surfaces[cacheKey]=prepare(kind));
    const {width,height,z,distance,mask}=data;
    canvas.width=width;canvas.height=height;
    const ctx=canvas.getContext('2d'),out=ctx.createImageData(width,height);
    const base=palettes[design.tone];
    for(let y=1;y<height-1;y++)for(let x=1;x<width-1;x++){
      const i=y*width+x;if(!mask[i])continue;
      const zi=z[i];
      const dx=((mask[i+1]?z[i+1]:zi-1)-(mask[i-1]?z[i-1]:zi-1))*R/2;
      const dy=((mask[i+width]?z[i+width]:zi-1)-(mask[i-width]?z[i-width]:zi-1))*R/2;
      const len=Math.hypot(dx,dy,1),nx=-dx/len,ny=-dy/len,nz=1/len;
      const lightX=-160-x/R,lightY=-260-y/R,lightZ=420-zi,lightLen=Math.hypot(lightX,lightY,lightZ),lx=lightX/lightLen,ly=lightY/lightLen,lz=lightZ/lightLen;
      const diffuse=Math.max(0,nx*lx+ny*ly+nz*lz);
      const hl=Math.hypot(lx,ly,lz+1),spec=Math.pow(Math.max(0,(nx*lx+ny*ly+nz*(lz+1))/hl),kind==='tension'?15:28);
      const fresnel=Math.pow(1-nz,3);
      const edge=clamp(distance[i]*R);
      let occlusion=0;
      for(const step of [5,13,25]){const k=step*R;for(const j of [i-k,i+k,i-width*k,i+width*k])if(j>=0&&j<mask.length&&mask[j])occlusion+=clamp((z[j]-zi-1)/step)*.07}
      let intensity=(.28+diffuse*1.1)*(1-Math.min(.42,occlusion));
      const sheen=spec*(kind==='tension'?54:75)+fresnel*16;
      const global=.97-.13*y/height;
      const p=i*4;
      out.data[p]=intensity*global/1.5*255;
      out.data[p+1]=sheen/128*255;
      out.data[p+2]=0;
      out.data[p+3]=edge*255;
    }
    const top=document.createElement('canvas');top.width=width;top.height=height;top.getContext('2d').putImageData(out,0,0);
    const silhouette=document.createElement('canvas');silhouette.width=width;silhouette.height=height;
    const side=ctx.createImageData(width,height);
    for(let y=0;y<height;y++)for(let x=0;x<width;x++){
      const i=y*width+x;if(!mask[i])continue;
      const depth=kind==='tension'?4:kind==='fold'?Math.max(4,z[i]*.28):Math.max(4,z[i]*.48);
      for(let step=1;step<=depth*R&&y+step<height;step++){
        const index=((y+step)*width+x)*4,t=step/(depth*R),shade=.31-.16*t;
        side.data[index]=shade/1.5*255;side.data[index+1]=0;side.data[index+2]=0;side.data[index+3]=255;
      }
    }
    silhouette.getContext('2d').putImageData(side,0,0);
    ctx.clearRect(0,0,width,height);
    ctx.save();ctx.shadowColor='rgba(0,0,0,.6666666667)';ctx.shadowBlur=10*R;ctx.shadowOffsetY=7*R;ctx.drawImage(silhouette,0,0);ctx.restore();
    ctx.drawImage(top,0,0);
    canvas.dataset.ready='true';
  }
  const result={};
  for(const capacity of [4,1,2,3]){
    rows=capacity;H=390-(4-rows)*85;ys=Array.from({length:rows},(_,row)=>58+85*row);
    for(const kind of ['spiral','core','cantilever','cantilever_mirrored','tension','lattice']){
      const canvas=document.createElement('canvas');paint(kind,canvas);
      const suffix=rows===4?'':`_rows${rows}`;
      result[kind+suffix]=canvas.toDataURL('image/png').split(',')[1];
    }
  }
  return result;
});
fs.mkdirSync(output,{recursive:true});
for(const [kind,png] of Object.entries(maps)){
  const dest=path.join(output,`qa_sculpted_${kind}.png`);
  fs.writeFileSync(dest,Buffer.from(png,'base64'));
  console.log(path.basename(dest),fs.statSync(dest).size);
}
await browser.close();
})().catch(error=>{console.error(error);process.exitCode=1});
