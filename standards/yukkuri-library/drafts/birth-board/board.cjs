/* Draft: the stills of the birth storyboard (board.py writes the job). The body, the belly and the faces are the game's own pose service;
   the opening is a flat pixel drawing laid on her unchanged skin, and the child looks out over its lower edge like out of a pocket. */
'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm');
const job=JSON.parse(fs.readFileSync(process.argv[2],'utf8')),root=job.root;
const {RuntimePose}=require(path.join(root,'preview/review/pose.js'));
const raster={};vm.runInNewContext(fs.readFileSync(path.join(root,'standards/yukkuri-library/runtime/render.js'),'utf8'),raster);
const read=p=>JSON.parse(fs.readFileSync(p,'utf8')),assets=path.join(root,'src/main/resources/assets/mcyukkuri'),shown=path.join(assets,'yukkuri_presentation');
const corrections=read(path.join(shown,'motion_corrections.json')).models,fits=read(path.join(shown,'placement_fit.json')).models,library=read(path.join(shown,'face_library.json'));
const figure=(id,scale)=>{
 const model=read(path.join(assets,'yukkuri',id+'.json'));model.expression_patches={...model.expression_patches,...library.models[id].expression_patches};
 return new RuntimePose(model,scale,corrections[id],fits[id]);
};
const mother=figure(job.mother,1),kids={};
const body=mother.model.parts.filter(p=>p.name.includes('body_surface'));
const rad=a=>a*Math.PI/180;

/* Triangles of eight floats a vertex; a negative u is a plain colour of the palette. */
function put(out,mesh,slot,place){
 for(let i=0;i<mesh.length;i+=8){
  const v=Array.from(mesh.slice(i,i+8));place?.(v);
  if(slot){v[3]=(slot.x+(v[3]-slot.low[0])*slot.size)/job.textureSize;v[4]=(slot.y+(v[4]-slot.low[1])*slot.size)/job.textureSize;}
  out.push(...v);
 }
}
const turned=(v,at,[pitch,yaw,roll])=>{
 for(const [o,n] of [[0,1],[5,0]]){
  let x=v[o]-n*at[0],y=v[o+1]-n*at[1],z=v[o+2]-n*at[2],c,s;
  c=Math.cos(rad(roll));s=Math.sin(rad(roll));[x,y]=[x*c-y*s,x*s+y*c];
  c=Math.cos(rad(pitch));s=Math.sin(rad(pitch));[y,z]=[y*c+z*s,-y*s+z*c];
  c=Math.cos(rad(yaw));s=Math.sin(rad(yaw));[x,z]=[x*c+z*s,-x*s+z*c];
  v[o]=x+n*at[0];v[o+1]=y+n*at[1];v[o+2]=z+n*at[2];
 }
};
/* How far forward her skin stands at this point of her front. */
const front=(skin,x,y)=>{
 let best=Infinity;
 for(let i=0;i<skin.length;i+=24){
  const [ax,ay,az]=skin.slice(i,i+3),[bx,by,bz]=skin.slice(i+8,i+11),[cx,cy,cz]=skin.slice(i+16,i+19),d=(by-cy)*(ax-cx)+(cx-bx)*(ay-cy);if(Math.abs(d)<1e-9)continue;
  const u=((by-cy)*(x-cx)+(cx-bx)*(y-cy))/d,v=((cy-ay)*(x-cx)+(ax-cx)*(y-cy))/d,w=1-u-v;if(u<-1e-6||v<-1e-6||w<-1e-6)continue;
  best=Math.min(best,u*az+v*bz+w*cz);
 }
 return best;
};
function frame(f){
 const solid=[],paint=[],child=[],m=f.mother;let edge=-Infinity;
 mother.expression(m.face);mother.belly=m.belly>0?{amount:m.belly,contraction:m.press||0}:null;
 const mesh=mother.frame('idle',0);
 // What she does with her whole body in this still: lower and wider, taller and slimmer, a bow.
 const place=v=>{v[0]*=m.wide;v[2]*=m.wide;v[1]*=m.tall;turned(v,[0,0,0],[m.bow||0,m.yaw||0,m.roll||0]);v[1]+=m.lift||0;};
 put(solid,mesh,job.slots[job.mother+'/'+m.face],place);
 if(mother.skin)put(solid,mother.skin,job.slots[job.mother+'/'+m.face],place);
 // No glossy mark or line of the belly's own where the opening is drawn.
 if(mother.bellyPaint)put(paint,mother.bellyPaint,job.slots.belly,place);
 const skin=mother.skin?.length?Array.from(mother.skin):[].concat(...body.map(p=>Array.from(mesh.slice(p.start*8,(p.start+p.count)*8))));
 const [px,py]=job.pixel,[ox,oy]=f.opening?.mark||job.mark,at=(x,y,over)=>{let z=front(skin,x,y);if(!isFinite(z))z=front(skin,x,Math.max(y,.35));return [x,y,z-over];};
 const quad=(out,c,colour,over)=>{const p=c.map(([x,y])=>at(x,y,over));for(const k of [0,1,2,0,2,3]){const v=[...p[k],-1-colour,0,0,0,-1];place(v);out.push(...v);}};
 let low=null;
 if(f.opening){
  const rows=f.opening.rows,w=rows[0].length,x0=ox+w/2*px,top=oy+f.opening.above*py,bottom=[];
  rows.forEach((row,r)=>[...row].forEach((c,i)=>{
   if(c==='.')return;const l=x0-i*px,t=top-r*py;quad(solid,[[l,t],[l-px,t],[l-px,t-py],[l,t-py]],'ABCD'.indexOf(c),.05);bottom[i]=t;
  }));
  // Nothing of the child is seen below the upper side of its lowest line.
  const ends=bottom.filter(b=>b!==undefined);
  low=Math.min(...ends);const v=[ox,low+(f.opening.lip||1)*py,front(skin,ox,low),0,0,0,0,0];place(v);edge=v[1];
 }
 if(f.child){
  const c=f.child,pose=kids[c.id]??=figure(c.id,job.birth);pose.expression(c.face);
  const own=pose.frame('idle',0),mid=9.6*job.birth/2;let to=c.at;
  if(c.out!==undefined){const z=front(skin,ox+c.at[0],Math.max(low,.4))-c.out;const v=[ox+c.at[0],low+c.at[1],z,0,0,0,0,0];place(v);to=v.slice(0,3);}
  put(child,own,job.slots[c.id+'/'+c.face],v=>{
   const flat=c.flat||0;v[0]*=1+flat*.5;v[2]*=1+flat*.5;v[1]*=1-flat;turned(v,[0,mid,0],c.turn||[0,0,0]);v[0]+=to[0];v[1]+=to[1];v[2]+=to[2];
  });
 }
 for(const p of job.props){
  const model=p.model??=read(path.join(assets,'yukkuri_props',p.id+'.json'));
  model.parts.forEach((part,k)=>put(solid,model.vertices.slice(part.start*8,(part.start+part.count)*8),job.slots[p.slots[k]],v=>{for(let a=0;a<3;a++)v[a]=v[a]*p.scale[a]+p.at[a];}));
 }
 const g=job.ground;
 for(let x=-24;x<24;x+=4)for(let z=-32;z<20;z+=4)for(const [dx,dz] of [[0,0],[0,1],[1,1],[0,0],[1,1],[1,0]])solid.push(x+dx*4,g.y,z+dz*4,-5-((x/4+z/4)&1),0,0,1,0);
 return {solid,paint,child,edge:f.child?.out!==undefined&&!f.child.over?edge:-Infinity};
}
const texture=fs.readFileSync(job.texture);
/* The light, culling and order of runtime/render.js, with passes: the solid picture, the thin paint of the belly, the child (cut at the lower edge of the opening while it is inside). */
function draw(scene,view){
 const {width:w,height:h,textureSize:size}=job,{right,up,eye}=raster.orthographicBasis(rad(view.az),rad(view.el)),scale=h/(2*view.radius),[ox,oy,oz]=view.center;
 const pixels=new Uint8ClampedArray(w*h*4),depth=new Float64Array(w*h).fill(-Infinity);
 const pass=(a,mode)=>{
  for(let i=0;i<a.length;i+=24){
   const p=[0,8,16].map(k=>{const x=a[i+k]-ox,y=a[i+k+1]-oy,z=a[i+k+2]-oz;return [w/2+(x*right[0]+z*right[2])*scale,h/2-(x*up[0]+y*up[1]+z*up[2])*scale,x*eye[0]+y*eye[1]+z*eye[2],
    .78+.22*Math.max(0,a[i+k+5]*-.35+a[i+k+6]*.8+a[i+k+7]*-.48),[x,y,z]];});
   if(mode!=='paint'){
    let n=a.slice(i+5,i+8);
    if([5,6,7].some(k=>a[i+k]!==a[i+8+k]||a[i+k]!==a[i+16+k])){const e=[0,1,2].map(k=>p[1][4][k]-p[0][4][k]),g=[0,1,2].map(k=>p[2][4][k]-p[0][4][k]);n=[e[1]*g[2]-e[2]*g[1],e[2]*g[0]-e[0]*g[2],e[0]*g[1]-e[1]*g[0]];}
    if(n[0]*eye[0]+n[1]*eye[1]+n[2]*eye[2]<=0)continue;
   }
   const [A,B,C]=p,det=(B[1]-C[1])*(A[0]-C[0])+(C[0]-B[0])*(A[1]-C[1]);if(Math.abs(det)<1e-8)continue;
   const x0=Math.max(0,Math.floor(Math.min(A[0],B[0],C[0]))),x1=Math.min(w-1,Math.ceil(Math.max(A[0],B[0],C[0]))),y0=Math.max(0,Math.floor(Math.min(A[1],B[1],C[1]))),y1=Math.min(h-1,Math.ceil(Math.max(A[1],B[1],C[1])));
   const colour=a[i+3]<0?job.palette[-1-a[i+3]]:null;
   for(let y=y0;y<=y1;y++)for(let x=x0;x<=x1;x++){
    const u=((B[1]-C[1])*(x+.5-C[0])+(C[0]-B[0])*(y+.5-C[1]))/det,v=((C[1]-A[1])*(x+.5-C[0])+(A[0]-C[0])*(y+.5-C[1]))/det,k=1-u-v;if(u<-1e-7||v<-1e-7||k<-1e-7)continue;
    const z=u*A[2]+v*B[2]+k*C[2],q=y*w+x;
    if(mode==='child'&&u*A[4][1]+v*B[4][1]+k*C[4][1]+oy<scene.edge)continue;
    if(mode==='paint'?z<depth[q]-.001:z<=depth[q]+1e-7)continue;
    let t=0;const shade=u*A[3]+v*B[3]+k*C[3];
    if(!colour){
     t=(Math.max(0,Math.min(size-1,Math.floor((u*a[i+4]+v*a[i+12]+k*a[i+20])*size)))*size+Math.max(0,Math.min(size-1,Math.floor((u*a[i+3]+v*a[i+11]+k*a[i+19])*size))))*4;
     if(mode==='paint'){const s=texture[t+3]/255;if(s>.01)for(let c=0;c<3;c++)pixels[q*4+c]=Math.round(texture[t+c]*s+pixels[q*4+c]*(1-s));continue;}
     if(texture[t+3]<128)continue;
    }
    depth[q]=z;for(let c=0;c<3;c++)pixels[q*4+c]=Math.floor((colour?colour[c]:texture[t+c])*shade);pixels[q*4+3]=255;
   }
  }
 };
 pass(scene.solid);pass(scene.paint,'paint');pass(scene.child,'child');return pixels;
}
job.frames.forEach((f,i)=>{const scene=frame(f);for(const v of job.views)fs.writeFileSync(path.join(job.work,`${i}-${v.name}.rgba`),Buffer.from(draw(scene,v).buffer));});
