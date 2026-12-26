/* Draft: frames of a birth, live or from the stalk (show.py writes the job). Bodies, bellies, faces and hats are the game's own pose service, one
   server for all frames; the new opening is a flat pixel drawing laid on her unchanged skin, and the child comes through it as through a window.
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
 const model=read(path.join(assets,'yukkuri',id+'.json'));model.expression_patches={...model.expression_patches,...library.models[id].expression_patches};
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
const through=(m,v)=>{for(const [o,w] of [[0,1],[5,0]]){const [x,y,z]=[v[o],v[o+1],v[o+2]];for(let r=0;r<3;r++)v[o+r]=m[r*4]*x+m[r*4+1]*y+m[r*4+2]*z+w*m[r*4+3];}};
function put(list,mesh,slot,place,skip=[]){
 const s=job.slots[slot];if(!s)throw Error('No picture '+slot);list.room(mesh.length);
 for(let i=0;i<mesh.length;i+=8){
  if(skip.some(([a,b])=>i>=a&&i<b))continue;
  const v=Array.from(mesh.subarray(i,i+8));place?.(v);
  v[3]=(s.x+(v[3]-s.low[0])*s.size)/job.textureSize;v[4]=(s.y+(v[4]-s.low[1])*s.size)/job.textureSize;for(const x of v)list.a[list.length++]=x;
 }
}
/* How far forward her skin stands at this point of her front (she upright). */
const front=(skin,x,y)=>{
 let best=Infinity;
 for(let i=0;i<skin.length;i+=24){
  const ax=skin[i],ay=skin[i+1],bx=skin[i+8],by=skin[i+9],cx=skin[i+16],cy=skin[i+17];
  if(Math.min(ax,bx,cx)>x||Math.max(ax,bx,cx)<x||Math.min(ay,by,cy)>y||Math.max(ay,by,cy)<y)continue;
  const d=(by-cy)*(ax-cx)+(cx-bx)*(ay-cy);if(Math.abs(d)<1e-9)continue;
  const u=((by-cy)*(x-cx)+(cx-bx)*(y-cy))/d,v=((cy-ay)*(x-cx)+(ax-cx)*(y-cy))/d,w=1-u-v;if(u<-1e-6||v<-1e-6||w<-1e-6)continue;
  best=Math.min(best,u*skin[i+2]+v*skin[i+10]+w*skin[i+18]);
 }
 return best;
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
 const [wide,tall]=c.soft||[1,1],mid=(c.middle||0)*tall;v[0]*=wide;v[2]*=wide;v[1]*=tall;v[5]/=wide;v[7]/=wide;v[6]/=tall;const n=Math.hypot(v[5],v[6],v[7])||1;for(const k of [5,6,7])v[k]/=n;
 turned(v,[0,mid,0],c.turn||[0,0,0]);for(let k=0;k<3;k++)v[k]+=at[k];
};
function frame(f){
 const solid=new List(),window=new List(),paint=new List(),child=new List();let edge=-Infinity;
 for(const a of f.actors){
  const p=posed(a,a.name==='mother'&&!!(f.opening||f.coming)),slot=a.id+'/'+a.face,place=a.at?v=>{turned(v,[0,0,0],[0,a.yaw||0,0]);for(let k=0;k<3;k++)v[k]+=a.at[k];}:null;
  put(solid,p.mesh,slot,place,a.bareheaded?p.pose.bare:[]);if(p.skin.length)put(solid,p.skin,slot,place);
  if(p.toned.length)put(solid,p.toned,slot,place);if(p.paint.length)put(paint,p.paint,f.opening?'belly:open':'belly',place);
  if(p.child.length)put(solid,p.child,a.birth.child+'/sleep',place);
  if(!f.opening&&!f.coming)continue;
  if(a.name!=='mother')continue;
  // Her own skin as she sits still; what is drawn on it goes with her body.
  const calm=posed({...a,clip:'idle',time:0}),skin=calm.skin.length?calm.skin:new Float32Array([].concat(...p.pose.body.map(([s,e])=>Array.from(calm.mesh.subarray(s,e))))),ride=v=>{through(p.world,v);place?.(v);};
  const [px,py]=job.pixel,[ox,oy]=f.opening?.mark||job.mark,stand=(x,y)=>{let z=front(skin,x,y);return isFinite(z)?z:front(skin,x,Math.max(y,.35));};
  let low=oy;
  if(f.opening){
   const rows=f.opening.rows,w=rows[0].length,x0=ox+w/2*px,top=oy+f.opening.above*py,bottom=[];
   rows.forEach((row,r)=>[...row].forEach((c,i)=>{
    if(c==='.')return;const l=x0-i*px,t=top-r*py,q=[[l,t],[l-px,t],[l-px,t-py],[l,t-py]].map(([x,y])=>[x,y,stand(x,y)-.05]),inner=c==='B'||c==='C';bottom[i]=t;
    for(const k of [0,1,2,0,2,3]){const v=[...q[k],-1-'ABCD'.indexOf(c),0,0,0,-1];ride(v);(inner?window:solid).push(...v);}
   }));
   low=Math.min(...bottom.filter(b=>b!==undefined));
  }
  if(f.coming){
   // Its feet: so far over the lower edge of the opening and so far out of her skin; what is under the edge is still in her.
   const c=f.coming,q=posed(c),at=[c.side||0,low+c.up,stand(c.side||0,Math.max(low,.4))-c.out,0,0,0,0,0];ride(at);if(process.env.TIMES)console.log('its feet at',at.slice(0,3).map(x=>x.toFixed(2)).join(' '));
   put(child,q.mesh,c.id+'/'+c.face,set(c,at));
   if(c.under!==undefined){const v=[ox,low+c.under,stand(ox,low),0,0,0,0,0];ride(v);edge=v[1];}
  }
 }
 for(const c of f.children||[])put(solid,posed(c).mesh,c.id+'/'+c.face,set(c,c.at));
 for(const t of f.tubes||[])sweep(solid,t.points,t.radii,t.colour);
 for(const p of [...job.props,...(f.props||[])]){
  const model=job.models[p.id]??=read(path.join(assets,'yukkuri_props',p.id+'.json'));if(!(model.vertices instanceof Float32Array))model.vertices=Float32Array.from(model.vertices);
  model.parts.forEach((part,k)=>put(solid,model.vertices.subarray(part.start*8,(part.start+part.count)*8),p.slots[k],v=>{
   for(let a=0;a<3;a++){v[a]*=p.scale[a];v[a+5]/=p.scale[a];}turned(v,[0,0,0],p.turn||[0,0,0]);const n=Math.hypot(v[5],v[6],v[7])||1;for(let a=0;a<3;a++){v[a]+=p.at[a];v[a+5]/=n;}
  }));
 }
 const g=job.ground;
 for(let x=-40;x<40;x+=4)for(let z=-52;z<28;z+=4)for(const [dx,dz] of [[0,0],[0,1],[1,1],[0,0],[1,1],[1,0]])solid.push(x+dx*4,g,z+dz*4,-5-((x/4+z/4)&1),0,0,1,0);
 return {solid,window,paint,child,edge};
}
const texture=fs.readFileSync(job.texture);
/* The light, culling and order of runtime/render.js in passes: the solid picture; the inside of the opening, which is a window; the thin paint of the
   belly; then the child, seen where it is before everything or, behind her skin, through the window, and not under the lower edge while it is held there. */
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
      if(u*y0+v*y1+k*y2+oy<scene.edge)continue;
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
job.frames.forEach((f,i)=>{
 const began=Date.now(),scene=frame(f),posedAt=Date.now();
 for(const v of job.views)fs.writeFileSync(path.join(job.work,`${i}-${v.name}.rgba`),Buffer.from(draw(scene,v).buffer));
 if(process.env.TIMES)console.log(i,'posed',posedAt-began,'drawn',Date.now()-posedAt,'triangles',scene.solid.length/24);
});
