/* Draft: frames of a birth, live or from the stalk (show.py writes the job). Bodies, bellies, faces and hats are the game's own pose service, one
   server for all frames; the new opening is a flat pixel drawing laid on her skin, a line stretched to a ring by the child that is squeezed through it.
   Drawn on the processor. */
'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm');
const job=JSON.parse(fs.readFileSync(process.argv[2],'utf8')),root=job.root;
const {RuntimePose}=require(path.join(root,'preview/review/pose.js')),{request}=require(path.join(root,'scripts/pose_client.cjs'));
const raster={};vm.runInNewContext(fs.readFileSync(path.join(root,'standards/yukkuri-library/runtime/render.js'),'utf8'),raster);
const read=p=>JSON.parse(fs.readFileSync(p,'utf8')),assets=path.join(root,'src/main/resources/assets/mcyukkuri'),shown=path.join(assets,'yukkuri_presentation');
const corrections=read(path.join(shown,'motion_corrections.json')).models,fits=read(path.join(shown,'placement_fit.json')).models,library=read(path.join(shown,'face_library.json'));
const living={...read(path.join(shown,'subspecies.json')),...read(path.join(shown,'living.json')).variants};
const unpack=s=>{if(typeof s!=='string')return Float32Array.from(s||[]);const b=Buffer.from(s||'','base64');return new Float32Array(b.buffer.slice(b.byteOffset,b.byteOffset+b.length));};
const figures={},kept=new Map();
/* One registered body a name; `clips` are this draft's own. */
const figure=(name,id,scale)=>figures[name]??=(()=>{
 const model=read(path.join(assets,'yukkuri',id+'.json'));model.expression_patches={...model.expression_patches,...library.models[id].expression_patches,...job.faces?.[id]};
 for(const [clip,data] of Object.entries(job.clips?.[id]||{}))model.clips[clip]=data;
 const pose=new RuntimePose(model,scale,corrections[id],fits[id]);
 // What a bareheaded one leaves out.
 const bare=living[id]?.accessory_prefixes||[];pose.bare=pose.model.parts.filter(p=>bare.some(b=>p.name.startsWith(b))).map(p=>[p.start*8,(p.start+p.count)*8]);
 pose.body=pose.model.parts.filter(p=>p.name.includes('body_surface')).map(p=>[p.start*8,(p.start+p.count)*8]);
 return pose;
})();
/* `whole`: with the turn of her body, which only the longer answer has. */
function posed(a,whole){
 const pose=figure(a.name,a.id,a.scale||1),key=JSON.stringify([a.name,a.clip,a.time,a.face,a.belly,a.birth,!!whole]);
 if(kept.has(key))return kept.get(key);
 const r=request({op:'render',id:pose.id,action:a.clip,time:a.time,expression:a.face,scale:pose.scale,...(whole?{}:{vertexFormat:'float32le'}),...(a.belly?{belly:{amount:a.belly[0],contraction:a.belly[1]}}:{}),
  ...(a.birth?{birth:{...a.birth,...(a.birth.child?{child:figure(a.birth.child,a.birth.child,a.birth.scale).id}:{})}}:{})});
 const out={mesh:unpack(r.vertices),skin:unpack(r.skin),toned:unpack(r.birth_skin),paint:unpack(r.belly_paint),child:unpack(r.birth_child),world:r.world?.[pose.rootBone],pose};
 if(kept.size>150)kept.delete(kept.keys().next().value);
 kept.set(key,out);return out;
}
/* A growing list of numbers, eight a vertex; a negative u is a plain colour of the palette. */
class List{
 constructor(){this.a=new Float64Array(1<<19);this.length=0;}
 room(n){while(this.length+n>this.a.length){const b=new Float64Array(this.a.length*2);b.set(this.a);this.a=b;}}
 push(...v){this.room(v.length);for(const x of v)this.a[this.length++]=x;}
}
const rad=a=>a*Math.PI/180;
/* pitch, yaw, roll about a point: first roll, then pitch, then yaw. */
const turned=(v,at,[pitch,yaw,roll])=>{
 for(const [o,n] of [[0,1],[5,0]]){
  let x=v[o]-n*at[0],y=v[o+1]-n*at[1],z=v[o+2]-n*at[2],c,s;
  c=Math.cos(rad(roll));s=Math.sin(rad(roll));[x,y]=[x*c-y*s,x*s+y*c];
  c=Math.cos(rad(pitch));s=Math.sin(rad(pitch));[y,z]=[y*c+z*s,-y*s+z*c];
  c=Math.cos(rad(yaw));s=Math.sin(rad(yaw));[x,z]=[x*c+z*s,-x*s+z*c];
  v[o]=x+n*at[0];v[o+1]=y+n*at[1];v[o+2]=z+n*at[2];
 }
};
/* Back from the world into her own space (she upright, unpressed). */
const undone=m=>{
 const [a,b,c,x,d,e,f,y,g,h,i,z]=m,D=a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g),n=[e*i-f*h,c*h-b*i,b*f-c*e,f*g-d*i,a*i-c*g,c*d-a*f,d*h-e*g,b*g-a*h,a*e-b*d].map(v=>v/D);
 return v=>{const p=[v[0]-x,v[1]-y,v[2]-z];return [0,3,6].map(k=>n[k]*p[0]+n[k+1]*p[1]+n[k+2]*p[2]);};
};
const through=(m,v)=>{for(const [o,w] of [[0,1],[5,0]]){const [x,y,z]=[v[o],v[o+1],v[o+2]];for(let r=0;r<3;r++)v[o+r]=m[r*4]*x+m[r*4+1]*y+m[r*4+2]*z+w*m[r*4+3];}};
/* A way of moving places, with the light following the surface it makes (the normal through the neighbourhood of each place). */
const lit=move=>{
 const near=[0,1,2].map(()=>new Float64Array(3)),e=.01;
 return v=>{
  const n=[v[5],v[6],v[7]];for(let k=0;k<3;k++){const q=near[k];q[0]=v[0];q[1]=v[1];q[2]=v[2];q[k]+=e;move(q);}
  move(v);const [a,b,c]=near.map(q=>[(q[0]-v[0])/e,(q[1]-v[1])/e,(q[2]-v[2])/e]),cross=(p,q)=>[p[1]*q[2]-p[2]*q[1],p[2]*q[0]-p[0]*q[2],p[0]*q[1]-p[1]*q[0]],x=cross(b,c),y=cross(c,a),z=cross(a,b);
  const m=[0,1,2].map(k=>x[k]*n[0]+y[k]*n[1]+z[k]*n[2]),l=Math.hypot(...m)||1;v[5]=m[0]/l;v[6]=m[1]/l;v[7]=m[2]/l;
 };
};
function put(list,mesh,slot,place,skip=[]){
 const s=job.slots[slot];if(!s)throw Error('No picture '+slot);list.room(mesh.length);
 for(let i=0;i<mesh.length;i+=8){
  if(skip.some(([a,b])=>i>=a&&i<b))continue;
  const v=Array.from(mesh.subarray(i,i+8));place?.(v);
  v[3]=(s.x+(v[3]-s.low[0])*s.size)/job.textureSize;v[4]=(s.y+(v[4]-s.low[1])*s.size)/job.textureSize;for(const x of v)list.a[list.length++]=x;
 }
}
/* The same for vertices worked out already. */
function list(out,vertices,s,place){
 out.room(vertices.length);const v=new Float64Array(8),a=out.a;let n=out.length;
 for(let i=0;i<vertices.length;i+=8,n+=8){for(let k=0;k<8;k++)v[k]=vertices[i+k];place?.(v);v[3]=(s.x+(v[3]-s.low[0])*s.size)/job.textureSize;v[4]=(s.y+(v[4]-s.low[1])*s.size)/job.textureSize;a.set(v,n);}
 out.length=n;
}
/* How far forward her skin stands at every point of the middle of her front (she upright), read off a grid. */
const STEP=.08,LEFT=-3.2,WIDE=80,HIGH=80;
const fronts=skin=>{
 const g=new Float64Array(WIDE*HIGH).fill(Infinity);
 for(let i=0;i<skin.length;i+=24){
  const [ax,ay,az]=[skin[i],skin[i+1],skin[i+2]],[bx,by,bz]=[skin[i+8],skin[i+9],skin[i+10]],[cx,cy,cz]=[skin[i+16],skin[i+17],skin[i+18]],d=(by-cy)*(ax-cx)+(cx-bx)*(ay-cy);if(Math.abs(d)<1e-9||Math.min(az,bz,cz)>0)continue;
  const x0=Math.max(0,Math.ceil((Math.min(ax,bx,cx)-LEFT)/STEP)),x1=Math.min(WIDE-1,Math.floor((Math.max(ax,bx,cx)-LEFT)/STEP)),y0=Math.max(0,Math.ceil(Math.min(ay,by,cy)/STEP)),y1=Math.min(HIGH-1,Math.floor(Math.max(ay,by,cy)/STEP));
  for(let m=x0;m<=x1;m++)for(let n=y0;n<=y1;n++){
   const x=LEFT+m*STEP,y=n*STEP,u=((by-cy)*(x-cx)+(cx-bx)*(y-cy))/d,v=((cy-ay)*(x-cx)+(ax-cx)*(y-cy))/d,w=1-u-v;if(u<-1e-6||v<-1e-6||w<-1e-6)continue;
   g[n*WIDE+m]=Math.min(g[n*WIDE+m],u*az+v*bz+w*cz);
  }
 }
 return (x,y)=>{const m=Math.min(WIDE-2,Math.max(0,(x-LEFT)/STEP)),n=Math.min(HIGH-2,Math.max(6,y/STEP)),i=Math.floor(m),j=Math.floor(n),e=m-i,f=n-j,at=k=>isFinite(g[k])?g[k]:-6;return (at(j*WIDE+i)*(1-e)+at(j*WIDE+i+1)*e)*(1-f)+(at((j+1)*WIDE+i)*(1-e)+at((j+1)*WIDE+i+1)*e)*f;};
};
/* The same triangles, those with a corner where `soft(x,y,z)` holds halved at their longest edge until none is longer than `most`: what bends has to bend
   alike in every layer of skin, face and hair, and neighbours halve the edge they share alike, so nothing opens between them. */
const fine=(mesh,most,soft)=>{
 let out=new Float32Array(Math.max(4096,mesh.length*2)),n=0;const emit=t=>{if(n+24>out.length){const more=new Float32Array(out.length*2);more.set(out);out=more;}out.set(t,n);n+=24;},stack=[],edges=[[0,8,16],[8,16,0],[16,0,8]];
 for(let i=0;i<mesh.length;i+=24){
  if(![0,8,16].some(k=>soft(mesh[i+k],mesh[i+k+1],mesh[i+k+2]))){emit(mesh.subarray(i,i+24));continue;}
  stack.push(mesh.subarray(i,i+24));
  while(stack.length){
   const t=stack.pop();let long=most*most,at=null;
   for(const e of edges){const [p,q]=e,l=(t[p]-t[q])**2+(t[p+1]-t[q+1])**2+(t[p+2]-t[q+2])**2;if(l>long){long=l;at=e;}}
   if(!at){emit(t);continue;}
   const [p,q,o]=at,one=new Float32Array(24),two=new Float32Array(24);
   for(let k=0;k<8;k++){const m=(t[p+k]+t[q+k])/2;one[k]=t[p+k];one[k+8]=m;one[k+16]=t[o+k];two[k]=m;two[k+8]=t[q+k];two[k+16]=t[o+k];}
   stack.push(one,two);
  }
 }
 return out.slice(0,n);
};
/* Tapering tube of eight sides (client/FamilyRenderer.sweep), closed at its ends. */
function sweep(list,points,radii,colour){
 const n=points.length,sub=(a,b)=>a.map((x,k)=>x-b[k]),add=(a,b,s)=>a.map((x,k)=>x+b[k]*s),dot=(a,b)=>a[0]*b[0]+a[1]*b[1]+a[2]*b[2],cross=(a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]],unit=a=>{const l=Math.hypot(...a)||1;return a.map(x=>x/l);};
 const along=points.map((p,k)=>unit(sub(points[Math.min(n-1,k+1)],points[Math.max(0,k-1)])));
 let u=unit(cross(along[0],Math.abs(along[0][2])<.9?[0,0,1]:[1,0,0]));const rings=[],normals=[];
 for(let k=0;k<n;k++){
  if(k)u=unit(add(u,along[k],-dot(u,along[k])));const v=cross(along[k],u);
  normals.push([...Array(8)].map((_,j)=>add(u.map(x=>x*Math.cos(j*Math.PI/4)),v,Math.sin(j*Math.PI/4))));rings.push(normals[k].map(m=>add(points[k],m,radii[k])));
 }
 const vertex=(p,m)=>[...p,-1-colour,0,...m];
 for(let k=1;k<n;k++)for(let j=0;j<8;j++){const m=(j+1)%8;for(const [r,i] of [[k-1,j],[k-1,m],[k,m],[k-1,j],[k,m],[k,j]])list.push(...vertex(rings[r][i],normals[r][i]));}
 for(const [k,way] of [[0,-1],[n-1,1]])for(let j=0;j<8;j++){const m=(j+1)%8,normal=along[k].map(x=>x*way),pair=way>0?[j,m]:[m,j];list.push(...vertex(points[k],normal),...vertex(rings[k][pair[0]],normal),...vertex(rings[k][pair[1]],normal));}
}
/* A child: its own body, softly flattened or drawn out, turned about its middle, its feet at `at`. */
const set=(c,at)=>v=>{
 const [wide,tall,long=wide]=c.soft||[1,1],mid=(c.middle||0)*tall;
 v[0]*=wide;v[2]*=long;v[1]*=tall;v[5]/=wide;v[7]/=long;v[6]/=tall;const n=Math.hypot(v[5],v[6],v[7])||1;for(const k of [5,6,7])v[k]/=n;
 turned(v,[0,mid,0],c.turn||[0,0,0]);for(let k=0;k<3;k++)v[k]+=at[k];
};
/* The lowest point of a child so turned over its feet; with `low` its place is that of this point: it lies on the floor, not in it. */
const lowest=(c,mesh)=>{const place=set(c,[0,0,0]);let low=Infinity;for(let i=0;i<mesh.length;i+=8){const v=Array.from(mesh.subarray(i,i+8));place(v);low=Math.min(low,v[1]);}return low;};
/* Her skin alone, all of one texel, without the clear cards of the face that lie a little before it. */
const bare=p=>{
 if(!p.skin.length)return new Float32Array([].concat(...p.pose.body.map(([s,e])=>Array.from(p.mesh.subarray(s,e)))));
 const m=p.skin,out=[];for(let i=0;i<m.length;i+=24)if(m[i+3]===m[i+11]&&m[i+4]===m[i+12]&&m[i+3]===m[i+19]&&m[i+4]===m[i+20])for(let k=0;k<24;k++)out.push(m[i+k]);return new Float32Array(out);
};
const ease=q=>{q=Math.min(1,Math.max(0,q));return q*q*(3-2*q);};
/* What her soft body does under a press, in her own space: drawn together above (`draw`, a share), bulging low in front (`low`, units), and the skin
   round the opening giving to what pushes from inside (`give`, units; `y`: the height of the opening). `lit` lets the light follow. */
const working=w=>v=>{
 const u=(v[1]-8)/3.2,b=(v[1]-2.2)/2.6,k=1-w.draw*Math.exp(-u*u),m=Math.exp(-b*b),ahead=ease(-v[2]/6);
 v[0]*=k*(1+.045*w.low*m);v[2]=.5+(v[2]-.5)*k-w.low*m*ahead;
 const x=v[0]/1.8,y=(v[1]-w.y)/1.5;v[2]-=w.give*Math.exp(-x*x-y*y)*ease((-v[2]-3)/3);
};
/* A child on its way through, in her space: soft, drawn out along its way (`long`), and no wider at her skin than the opening lets it (`sx`, `sy`, shares of
   its own size); what is out swells up again within `swell`, to `broad` and `high`, and its way bends down by `bend` degrees over the first BENT units. Every
   point passes her skin where it stands (`stand`), so what is still inside never shows through it. */
const BENT=1.6,squeezed=(c,stand)=>{
 const base=stand(0,c.y),turn=rad(c.bend);
 return v=>{
  // What it has on its head lies pressed on it until it is free.
  if(v[1]>c.crown)v[1]=c.crown+(v[1]-c.crown)*(.35+.65*c.free);
  v[1]-=c.middle;turned(v,[0,0,0],c.turn);v[2]*=c.long;
  const d=c.out-v[2],q=ease(d/c.swell),h=.35*ease(-d/1.6),wide=d>0?c.sx+(c.broad-c.sx)*q:c.sx+(1-c.sx)*h,tall=d>0?c.sy+(c.high-c.sy)*q:c.sy+(1-c.sy)*h;
  const t=turn*Math.min(1,Math.max(0,d)/BENT),far=Math.max(0,d-BENT),up=v[1]*tall,down=turn?(1-Math.cos(t))*BENT/turn:0,ahead=d<=0?d-.08*Math.min(1,-d/.04):!turn?d:Math.sin(t)*BENT/turn+far*Math.cos(t);
  v[0]*=wide;v[1]=c.y-down-far*Math.sin(t)+up*Math.cos(t);const skin=stand(v[0],v[1]);v[2]=skin+(base-skin)*ease(d/1.5)-ahead-up*Math.sin(t);
 };
};
/* The outline of these points, drawn tight like skin. */
const hull=points=>{
 const by=points.slice().sort((a,b)=>a[0]-b[0]||a[1]-b[1]),half=list=>{const out=[];for(const p of list){while(out.length>1){const [a,b]=out.slice(-2);if((b[0]-a[0])*(p[1]-a[1])-(b[1]-a[1])*(p[0]-a[0])>1e-9)break;out.pop();}out.push(p);}return out.slice(0,-1);};
 return [...half(by),...half(by.reverse())];
};
/* How far this outline is from a point inside it, in the direction (x,y). */
const reach=(outline,[cx,cy],x,y)=>{
 let far=0;outline.forEach((p,k)=>{const q=outline[(k+1)%outline.length],ex=q[0]-p[0],ey=q[1]-p[1],D=x*ey-y*ex;if(Math.abs(D)<1e-12)return;const t=((p[0]-cx)*ey-(p[1]-cy)*ex)/D,u=((p[0]-cx)*y-(p[1]-cy)*x)/D;if(u>=-1e-6&&u<=1+1e-6)far=Math.max(far,t);});return far;
};
/* What holds the opening apart, with a taut skin round it: bands of [half width, half height, colour (, colour of the lower half)] from the inside out. */
const ring=(solid,window,apart,bands,inside,stand,ride)=>{
 const outlines=[hull(apart),...bands.map(([x,y])=>hull(apart.flatMap(p=>[[p[0]-x,p[1]-y],[p[0]+x,p[1]-y],[p[0]-x,p[1]+y],[p[0]+x,p[1]+y]])))],middle=[0,1].map(k=>(Math.max(...apart.map(p=>p[k]))+Math.min(...apart.map(p=>p[k])))/2);
 const turns=[...Array(48)].map((_,k)=>k*Math.PI/24-Math.PI);for(const p of outlines.flat())turns.push(Math.atan2(p[1]-middle[1],p[0]-middle[0]));turns.sort((a,b)=>a-b);
 const rays=turns.map(a=>[Math.cos(a),Math.sin(a)]).map(([x,y])=>[x,y,...outlines.map(o=>reach(o,middle,x,y))]),on=(ray,far,lift)=>{const x=middle[0]+ray[0]*far,y=middle[1]+ray[1]*far;return [x,y,stand(x,y)-lift];};
 const quad=(to,a,b,c,d,colour)=>{for(const p of [a,b,c,a,c,d]){const v=[...p,-1-colour,0,0,0,-1];ride(v);to.push(...v);}};
 rays.forEach((a,k)=>{
  const b=rays[(k+1)%rays.length];
  bands.forEach(([,,above,below=above],n)=>quad(solid,on(a,a[n+2],.05),on(a,a[n+3],.05),on(b,b[n+3],.05),on(b,b[n+2],.05),a[1]+b[1]<0?below:above));
  for(let n=0;n<5;n++)quad(window,on(a,a[2]*n/5,.04),on(a,a[2]*(n+1)/5,.04),on(b,b[2]*(n+1)/5,.04),on(b,b[2]*n/5,.04),inside);
 });
};
/* Where the child of today's birth passes the plane it is cut off at: the plane is the furthest back that many of its points lie on (z=a+b*y). */
const section=mesh=>{
 const rows=new Map();for(let i=0;i<mesh.length;i+=8){const k=Math.round(mesh[i+1]*12);if(!rows.has(k)||mesh[i+2]>rows.get(k)[1])rows.set(k,[mesh[i+1],mesh[i+2]]);}
 const far=[...rows.values()];let best=[0];
 for(const p of far)for(const q of far){
  if(q[0]-p[0]<.15)continue;const b=(q[1]-p[1])/(q[0]-p[0]),a=p[1]-b*p[0];let n=0;for(const [y,z] of far){const over=z-a-b*y;if(over>.004){n=-1;break;}if(over>-.004)n++;}
  if(n>best[0])best=[n,a,b];
 }
 const out=[];if(best[0]<3){let last=-Infinity;for(const p of far)last=Math.max(last,p[1]);for(let i=0;i<mesh.length;i+=8)if(mesh[i+2]>last-.03)out.push([mesh[i],mesh[i+1]]);return out;}
 for(let i=0;i<mesh.length;i+=8)if(Math.abs(mesh[i+2]-best[1]-best[2]*mesh[i+1])<.004)out.push([mesh[i],mesh[i+1]]);return out.length>8?out:[];
};
function frame(f){
 const solid=new List(),window=new List(),paint=new List(),child=new List();
 for(const a of f.actors){
  const own=a.name==='mother'&&!!f.birth,p=posed(a,own),slot=a.id+'/'+a.face,place=a.at?v=>{turned(v,[0,0,0],[0,a.yaw||0,0]);for(let k=0;k<3;k++)v[k]+=a.at[k];}:null;
  if(a.name==='mother'&&f.seam){
   // The child as it comes today; but the mark parts along its line and lies round the child as a rim, where today it stays shut above its head.
   const whole=posed({...a,birth:undefined},true),back=undone(whole.world),ride=v=>through(whole.world,v),home=mesh=>{const out=new Float32Array(mesh);for(let i=0;i<out.length;i+=8)out.set(back(out.subarray(i,i+3)),i);return out;};
   const stand=fronts(home(fine(bare(whole),.6,(x,y,z)=>z<-2.5&&y<9.5)));
   const mark=home(posed({...a,birth:{...a.birth,progress:0}}).skin.subarray(whole.skin.length));let top=-Infinity,bottom=Infinity;for(let i=0;i<mark.length;i+=8){top=Math.max(top,mark[i+1]);bottom=Math.min(bottom,mark[i+1]);}
   const k=f.seam.after,cut=!k&&p.child.length?section(home(p.child)):[],high=top-.06,low=bottom+.06;
   if(cut.length||k>0){
    // The two ends of the line draw in to the child as it widens the opening, and come out again when the opening closes behind it.
    const middle=(high+low)/2,wide=cut.length?Math.max(...cut.map(q=>q[0]))-Math.min(...cut.map(q=>q[0])):0,still=Math.max(0,1-wide/1.1),centre=cut.length?(Math.max(...cut.map(q=>q[1]))+Math.min(...cut.map(q=>q[1])))/2:middle;
    const apart=[...[high,low].map(y=>[0,centre+(y-centre)*still]),...cut];if(k>0)for(let n=0;n<16;n++)apart.push([1.2*k*Math.cos(n*Math.PI/8),middle+(high-middle)*Math.sin(n*Math.PI/8)]);
    put(solid,whole.mesh,slot,null);if(whole.skin.length)put(solid,whole.skin,slot,null);if(whole.paint.length)put(paint,whole.paint,'belly:open',null);if(p.child.length)put(child,p.child,a.birth.child+'/sleep',null);
    ring(solid,window,apart,[[.055,.05,7],[.29,.09,8,9]],7,stand,ride);continue;
   }
  }
  if(!own){
   put(solid,p.mesh,slot,place,a.bareheaded?p.pose.bare:[]);if(p.skin.length)put(solid,p.skin,slot,place);
   if(p.toned.length)put(solid,p.toned,slot,place);if(p.paint.length)put(paint,p.paint,'belly',place);
   if(p.child.length)put(solid,p.child,a.birth.child+'/sleep',place);
   continue;
  }
  const g=f.birth,back=undone(p.world),work=working(g),ride=v=>through(p.world,v),press=lit(v=>{const at=back(v);v[0]=at[0];v[1]=at[1];v[2]=at[2];work(v);for(let r=0;r<3;r++)at[r]=p.world[r*4]*v[0]+p.world[r*4+1]*v[1]+p.world[r*4+2]*v[2]+p.world[r*4+3];v[0]=at[0];v[1]=at[1];v[2]=at[2];}),bend=mesh=>fine(mesh,.6,(x,y,z)=>z<-2.5&&y<9.5);
  if(!job.measure){list(solid,bend(p.mesh),job.slots[slot],press);if(p.skin.length)list(solid,bend(p.skin),job.slots[slot],press);if(p.paint.length)list(paint,bend(p.paint),job.slots['belly:open'],press);}
  // Her skin at this moment, read off in her own space.
  const skin=bend(bare(p));for(let i=0;i<skin.length;i+=8){const v=skin.subarray(i,i+3);v.set(back(v));work(v);}const stand=fronts(skin);
  if(job.measure&&!f.coming){const v=[0,g.y,stand(0,g.y),0,0,0,0,0];ride(v);return {skin:v.slice(0,3),up:p.world[5],on:p.world[10]};}
  // What holds the opening apart: the two ends of the line it is when shut, and whatever of the child passes through it.
  const [tx,ty]=job.lip,ends=Math.max(0,g.shut*job.pixel[0]/2-tx);let apart=g.shut>.5?[[-ends,g.y],[ends,g.y]]:[];
  if(f.coming){
   const c=f.coming,q=posed(c),m=p.world,base=stand(0,g.y);c.y=g.y;c.out=base-(c.ahead-m[9]*g.y-m[11])/m[10];const form=squeezed(c,stand);
   // Its skin under the hair is left out: the hair always covers it, but not when both are pressed so small.
   if(!q.fine){
    const kept=[];for(let t=0;t<q.mesh.length;t+=24)if(!q.pose.body.some(([s,e])=>t>=s&&t<e)||(q.mesh[t+1]+q.mesh[t+9]+q.mesh[t+17])/3<7.7*c.scale)kept.push(t);
    const some=new Float32Array(kept.length*24);kept.forEach((t,k)=>some.set(q.mesh.subarray(t,t+24),k*24));q.fine=fine(some,.32,()=>true);
   }
   const points=Float64Array.from(q.fine);for(let i=0;i<points.length;i+=8)form(points.subarray(i,i+8));
   const deep=new Float64Array(points.length/8);for(let i=0;i<deep.length;i++)deep[i]=points[i*8+2]-stand(points[i*8],points[i*8+1]);
   for(let i=0;i<deep.length;i+=3)for(const [m,n] of [[0,1],[1,2],[2,0]]){
    const a=(i+m)*8,b=(i+n)*8,da=deep[i+m],db=deep[i+n];if(da*db<0){const k=da/(da-db);apart.push([points[a]+(points[b]-points[a])*k,points[a+1]+(points[b+1]-points[a+1])*k]);}
   }
   // Free of her it hangs upright again, whatever her own tilt is.
   const centre=[0,c.y,base-c.out,0,0,0,0,0],still=[...centre];ride(centre);let bottom=Infinity;
   const settle=v=>{const w=Array.from(v);ride(w);for(let k=0;k<3;k++)v[k]=w[k]*(1-c.free)+(v[k]-still[k]+centre[k])*c.free;bottom=Math.min(bottom,v[1]);};
   if(job.measure){for(let i=0;i<points.length;i+=8)settle(points.subarray(i,i+8));return {middle:centre.slice(0,3),lowest:bottom};}
   list(child,points,job.slots[c.id+'/'+c.face],settle);
  }
  // The line of a closed mouth, stretched to a ring by what is pushed through it; the inside shows where the child leaves it free.
  if(apart.length)ring(solid,window,apart,[[tx,ty,3]],1,stand,ride);
 }
 for(const c of f.children||[]){const mesh=posed(c).mesh;put(solid,mesh,c.id+'/'+c.face,set(c,c.low?[c.at[0],c.at[1]-lowest(c,mesh),c.at[2]]:c.at));}
 for(const t of f.tubes||[])sweep(solid,t.points,t.radii,t.colour);
 for(const p of [...job.props,...(f.props||[])]){
  const model=job.models[p.id]??=read(path.join(assets,'yukkuri_props',p.id+'.json'));if(!(model.vertices instanceof Float32Array))model.vertices=Float32Array.from(model.vertices);
  model.parts.forEach((part,k)=>put(solid,model.vertices.subarray(part.start*8,(part.start+part.count)*8),p.slots[k],v=>{
   for(let a=0;a<3;a++){v[a]*=p.scale[a];v[a+5]/=p.scale[a];}turned(v,[0,0,0],p.turn||[0,0,0]);const n=Math.hypot(v[5],v[6],v[7])||1;for(let a=0;a<3;a++){v[a]+=p.at[a];v[a+5]/=n;}
  }));
 }
 const g=job.ground;
 for(let x=-40;x<40;x+=4)for(let z=-52;z<28;z+=4)for(const [dx,dz] of [[0,0],[0,1],[1,1],[0,0],[1,1],[1,0]])solid.push(x+dx*4,g,z+dz*4,-5-((x/4+z/4)&1),0,0,1,0);
 return {solid,window,paint,child};
}
const texture=job.texture&&fs.readFileSync(job.texture);
/* The light, culling and order of runtime/render.js in passes: the solid picture; the inside of the opening, which is a window; the thin paint of the
   belly; then the child, seen where it is before everything or, behind her skin, through the window only. */
function draw(scene,view){
 const {width:w,height:h,textureSize:size}=job,{right,up,eye}=raster.orthographicBasis(rad(view.az),rad(view.el)),scale=h/(2*view.radius),[ox,oy,oz]=view.center;
 const pixels=new Uint8ClampedArray(w*h*4),depth=new Float64Array(w*h).fill(-Infinity),own=new Float64Array(w*h).fill(-Infinity),open=new Uint8Array(w*h);
 const lit=(a,k)=>.78+.22*Math.max(0,a[k+5]*-.35+a[k+6]*.8+a[k+7]*-.48);
 const pass=(list,mode)=>{
  const a=list.a;
  for(let i=0;i<list.length;i+=24){
   const x0=a[i]-ox,y0=a[i+1]-oy,z0=a[i+2]-oz,x1=a[i+8]-ox,y1=a[i+9]-oy,z1=a[i+10]-oz,x2=a[i+16]-ox,y2=a[i+17]-oy,z2=a[i+18]-oz;
   if(mode!=='paint'){
    let nx=a[i+5],ny=a[i+6],nz=a[i+7];
    if(nx!==a[i+13]||ny!==a[i+14]||nz!==a[i+15]||nx!==a[i+21]||ny!==a[i+22]||nz!==a[i+23]){const ax=x1-x0,ay=y1-y0,az=z1-z0,bx=x2-x0,by=y2-y0,bz=z2-z0;nx=ay*bz-az*by;ny=az*bx-ax*bz;nz=ax*by-ay*bx;}
    if(nx*eye[0]+ny*eye[1]+nz*eye[2]<=0)continue;
   }
   const ax=w/2+(x0*right[0]+z0*right[2])*scale,bx=w/2+(x1*right[0]+z1*right[2])*scale,cx=w/2+(x2*right[0]+z2*right[2])*scale;
   const left=Math.max(0,Math.floor(Math.min(ax,bx,cx))),last=Math.min(w-1,Math.ceil(Math.max(ax,bx,cx)));if(left>last)continue;
   const ay=h/2-(x0*up[0]+y0*up[1]+z0*up[2])*scale,by=h/2-(x1*up[0]+y1*up[1]+z1*up[2])*scale,cy=h/2-(x2*up[0]+y2*up[1]+z2*up[2])*scale;
   const top=Math.max(0,Math.floor(Math.min(ay,by,cy))),low=Math.min(h-1,Math.ceil(Math.max(ay,by,cy)));if(top>low)continue;
   const det=(by-cy)*(ax-cx)+(cx-bx)*(ay-cy);if(Math.abs(det)<1e-8)continue;
   const da=x0*eye[0]+y0*eye[1]+z0*eye[2],db=x1*eye[0]+y1*eye[1]+z1*eye[2],dc=x2*eye[0]+y2*eye[1]+z2*eye[2],flat=a[i+3]<0?job.palette[-1-a[i+3]]:null;
   const la=lit(a,i),lb=lit(a,i+8),lc=lit(a,i+16),ux=(by-cy)/det,uy=(cx-bx)/det,vx=(cy-ay)/det,vy=(ax-cx)/det;
   for(let y=top;y<=low;y++){
    let u=ux*(left+.5-cx)+uy*(y+.5-cy),v=vx*(left+.5-cx)+vy*(y+.5-cy),p=y*w+left;
    for(let x=left;x<=last;x++,p++,u+=ux,v+=vx){
     const k=1-u-v;if(u<-1e-7||v<-1e-7||k<-1e-7)continue;
     const z=u*da+v*db+k*dc;
     if(mode==='child'){
      if(z<=own[p]+1e-7||z<=depth[p]&&!open[p])continue;
     }else if(mode==='paint'?z<depth[p]-.001:z<=depth[p]+1e-7)continue;
     let t=0;
     if(!flat){
      t=(Math.max(0,Math.min(size-1,Math.floor((u*a[i+4]+v*a[i+12]+k*a[i+20])*size)))*size+Math.max(0,Math.min(size-1,Math.floor((u*a[i+3]+v*a[i+11]+k*a[i+19])*size))))*4;
      if(mode==='paint'){const m=texture[t+3]/255;if(m>.01)for(let c=0;c<3;c++)pixels[p*4+c]=Math.round(texture[t+c]*m+pixels[p*4+c]*(1-m));continue;}
      if(texture[t+3]<128)continue;
     }
     if(mode==='child')own[p]=z;else depth[p]=z;
     open[p]=mode==='window'?1:mode==='solid'?0:open[p];
     const shade=u*la+v*lb+k*lc;
     pixels[p*4]=Math.floor((flat?flat[0]:texture[t])*shade);pixels[p*4+1]=Math.floor((flat?flat[1]:texture[t+1])*shade);pixels[p*4+2]=Math.floor((flat?flat[2]:texture[t+2])*shade);pixels[p*4+3]=255;
    }
   }
  }
 };
 pass(scene.solid,'solid');pass(scene.window,'window');pass(scene.paint,'paint');pass(scene.child,'child');return pixels;
}
job.models={};
if(job.measure)fs.writeFileSync(path.join(job.work,'measured.json'),JSON.stringify(job.frames.map(frame)));
else job.frames.forEach((f,i)=>{
 const began=Date.now(),scene=frame(f),posedAt=Date.now();
 for(const v of job.views)fs.writeFileSync(path.join(job.work,`${i}-${v.name}.rgba`),Buffer.from(draw(scene,{...v,...f.camera?.[v.name]}).buffer));
 if(process.env.TIMES)console.log(i,'posed',posedAt-began,'drawn',Date.now()-posedAt,'triangles',scene.solid.length/24);
});
