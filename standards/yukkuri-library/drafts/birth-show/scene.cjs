/* Draft: frames of a whole birth, the mother, her children and what they fall into, by the software rasterizer (no graphics card).
   show.py writes the job; the drawing of the birth itself is the game's own (pose/BirthOpening through pose/cli). */
'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm');
const job=JSON.parse(fs.readFileSync(process.argv[2],'utf8')),root=job.root;
const {RuntimePose}=require(path.join(root,'preview/review/pose.js')),{request}=require(path.join(root,'scripts/pose_client.cjs'));
/* The same pose service, its meshes packed: a birth has many small triangles. */
const unpack=s=>{const b=Buffer.from(s||'','base64');return new Float32Array(b.buffer.slice(b.byteOffset,b.byteOffset+b.length));};
class Figure extends RuntimePose{
 frame(action,time){
  const r=request({op:'render',id:this.id,action,time,expression:this.selectedExpression,scale:this.scale,vertexFormat:'float32le',...(this.wornHat?{hat:this.wornHat}:{}),...(this.belly?{belly:this.belly}:{}),...(this.birth?{birth:this.birth}:{})});
  this.skin=unpack(r.skin);this.toned=unpack(r.birth_skin);this.bellyPaint=unpack(r.belly_paint);this.specks=unpack(r.birth_specks);this.birthChild=unpack(r.birth_child);return unpack(r.vertices);
 }
}
const raster={};vm.runInNewContext(fs.readFileSync(path.join(root,'standards/yukkuri-library/runtime/render.js'),'utf8'),raster);
const read=p=>JSON.parse(fs.readFileSync(p,'utf8')),assets=path.join(root,'src/main/resources/assets/mcyukkuri');
const shown=path.join(assets,'yukkuri_presentation'),corrections=read(path.join(shown,'motion_corrections.json')).models,fits=read(path.join(shown,'placement_fit.json')).models;
const library=read(path.join(shown,'face_library.json')),living={...read(path.join(shown,'subspecies.json')),...read(path.join(shown,'living.json')).variants};
const figure=(id,scale,clips)=>{
 const model=read(path.join(assets,'yukkuri',id+'.json'));
 model.expression_patches={...model.expression_patches,...library.models[id].expression_patches};
 if(clips)for(const [name,clip] of Object.entries(clips))model.clips['show:'+name]=clip;
 const pose=new Figure(model,scale,corrections[id],fits[id]);pose.named=id;return pose;
};
const smooth=q=>{q=Math.min(1,Math.max(0,q));return q*q*(3-2*q);};
const mother=figure(job.mother.id,1,job.mother.clips);
if(job.aboard)mother.wornHat={scale:1,anchor:[0,0,0],accessories:living[job.mother.id].accessory_prefixes};
const children=job.children.map(c=>figure(c.id,c.scale,null));
// The picture of a face at this moment: some are two frames in turn.
const picture=(name,elapsed)=>{
 const turns=library.animations[name];if(!turns)return name;
 const cycle=turns.frame_ticks.reduce((a,b)=>a+b,0);let tick=Math.floor(turns.hold_last?Math.min(elapsed,cycle-1):elapsed%cycle),k=0;
 while(tick>=turns.frame_ticks[k])tick-=turns.frame_ticks[k++];return turns.frames[k];
};
const starts=[],known=b=>b?.child?{...b,child:children[job.children.findIndex(c=>c.id===b.child)].id}:b;
/* A growing list of numbers. */
class List{
 constructor(){this.a=new Float64Array(1<<20);this.length=0;}
 room(n){while(this.length+n>this.a.length){const b=new Float64Array(this.a.length*2);b.set(this.a);this.a=b;}}
 push(...v){this.room(v.length);for(const x of v)this.a[this.length++]=x;}
}
function frame(f){
 const out=new List(),glass=new List();
 const add=(mesh,name,place,list=out)=>{
  const slot=job.slots[name];if(!slot)throw Error('No picture '+name);const v=new Float64Array(8);
  list.room(mesh.length);const a=list.a,su=slot.size/job.textureSize,x0=slot.x/job.textureSize,y0=slot.y/job.textureSize;let at=list.length;
  for(let i=0;i<mesh.length;i+=8,at+=8){
   if(place){for(let k=0;k<8;k++)v[k]=mesh[i+k];place(v);for(let k=0;k<8;k++)a[at+k]=v[k];}else for(let k=0;k<8;k++)a[at+k]=mesh[i+k];
   a[at+3]=x0+a[at+3]*su;a[at+4]=y0+a[at+4]*su;
  }
  list.length=at;
 };
 const clip=(job.mother.clips?'show:':'')+f.clip,span=mother.expressionSpan(clip,f.time),face=picture(f.face||span?.[2]||'neutral',(f.time-(span?.[0]||0))*20);
 mother.expression(face);mother.belly={amount:f.belly[0],contraction:f.belly[1]};mother.birth=known(f.birth);
 const body=mother.frame(clip,f.time),skin=job.mother.id+'/'+face;
 add(body,skin);add(mother.skin||[],skin);
 add(mother.toned,'tones');
 add(mother.bellyPaint||[],'belly',null,glass);add(mother.specks||[],'specks');
 if(f.birth?.child)add(mother.birthChild||[],f.birth.child+'/sleep');
 for(const {i,since} of f.born){
  const c=job.children[i],pose=children[i];
  if(!starts[i]){
   // Where it is when it comes free: the last moment of its way out.
   const was=mother.birth;mother.birth=known(f.last);mother.belly={amount:f.lastBelly[0],contraction:f.lastBelly[1]};
   mother.frame((job.mother.clips?'show:':'')+f.lastClip,f.lastTime);const m=mother.birthChild;let low=Infinity,l=Infinity,h=-Infinity,n=Infinity,r=-Infinity;
   for(let k=0;k<m.length;k+=8){low=Math.min(low,m[k+1]);l=Math.min(l,m[k]);h=Math.max(h,m[k]);n=Math.min(n,m[k+2]);r=Math.max(r,m[k+2]);}
   starts[i]=[(l+h)/2,low,(n+r)/2];mother.birth=was;
  }
  const q=Math.min(1,since/c.flight),s=starts[i],e=c.seat,after=since-c.flight,bounce=c.bounce||0,hop=after>0&&after<8&&bounce?bounce*4*(after/8)*(1-after/8):0;
  let x=s[0]+(e[0]-s[0])*q,y=s[1]+(e[1]-s[1])*(c.arc>0?q:q*q)+4*c.arc*q*(1-q)+hop,z=s[2]+(e[2]-s[2])*q;
  // It lands soft: flat for a moment, then a little too tall, then still.
  let flat=after>=0?(bounce?(after<2?.2*(1-after/2):after>8&&after<13?.16*(1-(after-8)/5):0):.22*Math.exp(-after/3)*Math.cos(after*.9)):0;
  const wake=after-c.wake,turn=c.spin?540*(1-Math.pow(1-Math.min(1,since/(c.flight+12)),2)):smooth((wake-6)/10)*180,call=wake>20&&wake<48?Math.abs(Math.sin((wake-20)/7*Math.PI/2))*.5:0;
  pose.expression(wake<0?'sleep':wake<12?'waking':wake<20?'neutral':'open_smile');
  const mesh=pose.frame('idle',(since/20)%2),a=turn*Math.PI/180,ca=Math.cos(a),sa=Math.sin(a);
  add(mesh,c.id+'/'+pose.selectedExpression,v=>{
   let [px,py,pz]=v;const wide=1+flat*.5;px*=wide;pz*=wide;py*=1-flat;
   [px,pz]=[px*ca+pz*sa,-px*sa+pz*ca];
   v[0]=x+px;v[1]=y+call+py;v[2]=z+pz;[v[5],v[7]]=[v[5]*ca+v[7]*sa,-v[5]*sa+v[7]*ca];
  });
 }
 for(const p of job.props){
  const c=Math.cos(p.yaw*Math.PI/180),s=Math.sin(p.yaw*Math.PI/180),model=p.model??=read(path.join(assets,'yukkuri_props',p.id+'.json'));
  model.parts.forEach((part,k)=>{
   const slot=job.slots[p.slots[k]];
   for(let i=part.start;i<part.start+part.count;i++){
    const v=model.vertices.slice(i*8,i*8+8),x=v[0]*p.scale[0],z=v[2]*p.scale[2];let nx=v[5]/p.scale[0],ny=v[6]/p.scale[1],nz=v[7]/p.scale[2];const n=Math.hypot(nx,ny,nz)||1;
    out.push(p.at[0]+x*c+z*s,p.at[1]+v[1]*p.scale[1],p.at[2]-x*s+z*c,(slot.x+(v[3]-slot.low[0])*slot.size)/job.textureSize,(slot.y+(v[4]-slot.low[1])*slot.size)/job.textureSize,(nx*c+nz*s)/n,ny/n,(-nx*s+nz*c)/n);
   }
  });
 }
 // The ground in tiles of a quarter block, or the water.
 const g=job.ground;
 for(let x=-24;x<24;x+=g.tile)for(let z=-44;z<20;z+=g.tile)
  if(!g.hollow||Math.hypot(x+g.tile/2-g.hollow[0],z+g.tile/2-g.hollow[1])>g.hollow[2])for(const [dx,dz] of [[0,0],[0,1],[1,1],[0,0],[1,1],[1,0]])out.push(x+dx*g.tile,g.y,z+dz*g.tile,-1-((Math.round(x/g.tile)+Math.round(z/g.tile))&1),0,0,1,0);
 return {out,glass};
}
const texture=fs.readFileSync(job.texture);
/* The picture runtime/render.js draws (same light, culling and order), without a list a triangle: a birth has very many of them. The thin
   paint of the belly is blended over it where nothing is before it. */
function draw(solid,glass,view){
 const {width:w,height:h,textureSize:size}=job,{right,up,eye}=raster.orthographicBasis(view.az*Math.PI/180,view.el*Math.PI/180),scale=h/(2*view.radius);
 const pixels=new Uint8ClampedArray(w*h*4),depth=new Float64Array(w*h).fill(-Infinity),[ox,oy,oz]=view.center,colours=job.ground.colours;
 const lit=(a,k)=>.78+.22*Math.max(0,a[k+5]*-.35+a[k+6]*.8+a[k+7]*-.48);
 const pass=(list,thin)=>{
  const a=list.a;
  for(let i=0;i<list.length;i+=24){
   const x0=a[i]-ox,y0=a[i+1]-oy,z0=a[i+2]-oz,x1=a[i+8]-ox,y1=a[i+9]-oy,z1=a[i+10]-oz,x2=a[i+16]-ox,y2=a[i+17]-oy,z2=a[i+18]-oz;
   if(!thin){
    let nx=a[i+5],ny=a[i+6],nz=a[i+7];
    if(nx!==a[i+13]||ny!==a[i+14]||nz!==a[i+15]||nx!==a[i+21]||ny!==a[i+22]||nz!==a[i+23]){
     const ax=x1-x0,ay=y1-y0,az=z1-z0,bx=x2-x0,by=y2-y0,bz=z2-z0;nx=ay*bz-az*by;ny=az*bx-ax*bz;nz=ax*by-ay*bx;
    }
    if(nx*eye[0]+ny*eye[1]+nz*eye[2]<=0)continue;
   }
   const ax=w/2+(x0*right[0]+z0*right[2])*scale,bx=w/2+(x1*right[0]+z1*right[2])*scale,cx=w/2+(x2*right[0]+z2*right[2])*scale;
   const left=Math.max(0,Math.floor(Math.min(ax,bx,cx))),last=Math.min(w-1,Math.ceil(Math.max(ax,bx,cx)));if(left>last)continue;
   const ay=h/2-(x0*up[0]+y0*up[1]+z0*up[2])*scale,by=h/2-(x1*up[0]+y1*up[1]+z1*up[2])*scale,cy=h/2-(x2*up[0]+y2*up[1]+z2*up[2])*scale;
   const top=Math.max(0,Math.floor(Math.min(ay,by,cy))),low=Math.min(h-1,Math.ceil(Math.max(ay,by,cy)));if(top>low)continue;
   const det=(by-cy)*(ax-cx)+(cx-bx)*(ay-cy);if(Math.abs(det)<1e-8)continue;
   const da=x0*eye[0]+y0*eye[1]+z0*eye[2],db=x1*eye[0]+y1*eye[1]+z1*eye[2],dc=x2*eye[0]+y2*eye[1]+z2*eye[2],flat=a[i+3]<0?colours[-1-a[i+3]]:null;
   const la=lit(a,i),lb=lit(a,i+8),lc=lit(a,i+16),ux=(by-cy)/det,uy=(cx-bx)/det,vx=(cy-ay)/det,vy=(ax-cx)/det;
   for(let y=top;y<=low;y++){
    let u=ux*(left+.5-cx)+uy*(y+.5-cy),v=vx*(left+.5-cx)+vy*(y+.5-cy),p=y*w+left;
    for(let x=left;x<=last;x++,p++,u+=ux,v+=vx){
     const k=1-u-v;if(u<-1e-7||v<-1e-7||k<-1e-7)continue;
     const z=u*da+v*db+k*dc;if(thin?z<depth[p]-.001:z<=depth[p]+1e-7)continue;
     let t=0;
     if(!flat){
      t=(Math.max(0,Math.min(size-1,Math.floor((u*a[i+4]+v*a[i+12]+k*a[i+20])*size)))*size+Math.max(0,Math.min(size-1,Math.floor((u*a[i+3]+v*a[i+11]+k*a[i+19])*size))))*4;
      if(thin){const m=texture[t+3]/255;if(m>.01)for(let c=0;c<3;c++)pixels[p*4+c]=Math.round(texture[t+c]*m+pixels[p*4+c]*(1-m));continue;}
      if(texture[t+3]<128)continue;
     }
     depth[p]=z;const shade=u*la+v*lb+k*lc;
     pixels[p*4]=Math.floor((flat?flat[0]:texture[t])*shade);pixels[p*4+1]=Math.floor((flat?flat[1]:texture[t+1])*shade);pixels[p*4+2]=Math.floor((flat?flat[2]:texture[t+2])*shade);pixels[p*4+3]=255;
    }
   }
  }
 };
 pass(solid,false);pass(glass,true);return pixels;
}
for(let i=0;i<job.frames.length;i++){
 const began=Date.now(),{out,glass}=frame(job.frames[i]),posed=Date.now();
 for(const v of job.views)fs.writeFileSync(path.join(job.work,`${i}-${v.name}.rgba`),Buffer.from(draw(out,glass,v).buffer));
 if(process.env.TIMES)console.log(i,'posed',posed-began,'drawn',Date.now()-posed,'triangles',out.length/24);
}
