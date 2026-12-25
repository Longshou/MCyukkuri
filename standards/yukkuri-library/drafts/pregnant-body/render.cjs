// Draws .bbmodel drafts with the renderer of scripts/preview.py (standards/yukkuri-library/runtime/render.js).
// node render.cjs job.json; job: {width,height,camera:[cx,cy,cz,span],light:'preview'|'game',items:[{file,rgba,out,views:[[az,el]..]}]}
'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm');
const job=JSON.parse(fs.readFileSync(process.argv[2],'utf8'));
let src=fs.readFileSync(path.join(__dirname,'../../runtime/render.js'),'utf8');
if(job.light==='game')src=src.replace(/const (light|lightB|lightC)=\.78\+\.22\*Math\.max\(0,([^;]*)\);/g,(m,n)=>`const ${n}=L(${n==='light'?'nx,ny,nz':n==='lightB'?'vertices[i+13],vertices[i+14],vertices[i+15]':'vertices[i+21],vertices[i+22],vertices[i+23]'});`)
 +'\nfunction L(x,y,z){const a=Math.max(0,(x*.2+y-z*.7)/1.237),b=Math.max(0,(-x*.2+y+z*.7)/1.237);return Math.min(1,.4+.6*(a+b));}';
const raster={};vm.runInNewContext(src,raster);
const CUBE={north:[[1,1,0],[0,1,0],[0,0,0],[1,0,0]],south:[[0,1,1],[1,1,1],[1,0,1],[0,0,1]],west:[[0,1,0],[0,1,1],[0,0,1],[0,0,0]],east:[[1,1,1],[1,1,0],[1,0,0],[1,0,1]],up:[[0,1,0],[1,1,0],[1,1,1],[0,1,1]],down:[[0,0,1],[1,0,1],[1,0,0],[0,0,0]]};
function turn(p,r,o){let [x,y,z]=p.map((v,i)=>v-o[i]);const [a,b,c]=r.map(v=>v*Math.PI/180);
 [y,z]=[y*Math.cos(a)-z*Math.sin(a),y*Math.sin(a)+z*Math.cos(a)];[x,z]=[x*Math.cos(b)+z*Math.sin(b),-x*Math.sin(b)+z*Math.cos(b)];[x,y]=[x*Math.cos(c)-y*Math.sin(c),x*Math.sin(c)+y*Math.cos(c)];return [x+o[0],y+o[1],z+o[2]];}
// A mesh with its own `normals` (one per vertex, as in body.json) is lit by them; the face lies in the light of the skin under it.
function mesh(file){
 const d=JSON.parse(fs.readFileSync(file,'utf8')),R=d.resolution.width,out=[];
 const skin=[];const under=p=>{let z=0,n=null;for(const [a,b,c] of skin){const [ax,ay]=a.p,ux=b.p[0]-ax,uy=b.p[1]-ay,vx=c.p[0]-ax,vy=c.p[1]-ay,D=ux*vy-uy*vx;if(Math.abs(D)<1e-6)continue;const x=p[0]-ax,y=p[1]-ay,u=(x*vy-y*vx)/D,v=(ux*y-uy*x)/D;
   if(u<-1e-3||v<-1e-3||u+v>1.001)continue;const q=a.p[2]+u*(b.p[2]-a.p[2])+v*(c.p[2]-a.p[2]);if(q<z){z=q;n=[0,1,2].map(i=>a.n[i]*(1-u-v)+b.n[i]*u+c.n[i]*v);const l=Math.hypot(...n);n=n.map(x=>x/l);}}return n;};
 const tri=(a,b,c)=>{const u=[0,1,2].map(k=>b.p[k]-a.p[k]),v=[0,1,2].map(k=>c.p[k]-a.p[k]);const n=[u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0]],l=Math.hypot(...n);if(l<1e-7)return;
  for(const q of [a,b,c])out.push(...q.p,q.t[0]/R,q.t[1]/R,...(q.n||[n[0]/l,n[1]/l,n[2]/l]));};
 d.elements.sort((a,b)=>!!b.normals-!!a.normals);
 for(const e of d.elements){if(e.visibility===false||e.export===false)continue;const o=e.origin||[0,0,0],r=e.rotation||[0,0,0];
  if(e.type==='mesh'){const P={};for(const [k,v] of Object.entries(e.vertices))P[k]=turn(v.map((x,i)=>x+o[i]),r,o);
   const N=e.normals||{},laid=skin.length&&e.name.startsWith('face_');
   for(const f of Object.values(e.faces)){const q=f.vertices.map(k=>({p:P[k],t:f.uv[k],n:N[k]||(laid?under(P[k]):null)}));
    if(q.length===3)tri(...q);else if(q.length===4){
     // A bent quad folds along its shorter diagonal, as the exporter does.
     const D=(a,b)=>Math.hypot(...a.p.map((x,i)=>x-b.p[i]));if(D(q[0],q[2])<=D(q[1],q[3])+1e-6){tri(q[0],q[1],q[2]);tri(q[0],q[2],q[3]);}else{tri(q[1],q[2],q[3]);tri(q[1],q[3],q[0]);}}
    if(N[f.vertices[0]]&&q.every(v=>v.p[2]<-2)){skin.push([q[0],q[1],q[2]]);if(q[3])skin.push([q[0],q[2],q[3]]);}}}
  else for(const [side,f] of Object.entries(e.faces)){if(f.texture==null)continue;const [u0,v0,u1,v1]=f.uv,T=[[u0,v0],[u1,v0],[u1,v1],[u0,v1]];
   const q=CUBE[side].map((c,i)=>({p:turn(c.map((x,k)=>x?e.to[k]:e.from[k]),r,o),t:T[i]}));tri(q[0],q[2],q[1]);tri(q[0],q[3],q[2]);}
 }
 return out;
}
const [cx,cy,cz,span]=job.camera;
for(const it of job.items){const v=mesh(it.file),t=fs.readFileSync(it.rgba);for(let k=0;k<v.length;k+=8){v[k]-=cx;v[k+1]-=cy;v[k+2]-=cz;}
 it.views.forEach((w,j)=>fs.writeFileSync(`${it.out}_${j}.rgba`,Buffer.from(raster.renderModel(v,t,job.width,job.height,w[0]*Math.PI/180,w[1]*Math.PI/180,span,{centerY:0,textureSize:Math.sqrt(t.length/4)}))));}
