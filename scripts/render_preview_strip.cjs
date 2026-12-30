/* Command-line adapter. Bone composition and rasterization stay in their shared modules. */
'use strict';
const fs=require('fs'),path=require('path'),vm=require('vm');
const {Worker}=require('worker_threads');
const readline=require('readline');
const {RuntimePose}=require('../preview/review/pose.js');
const {request}=require('./pose_client.cjs');
const rootCache=new Map();
const loadRoot=root=>{
 let ctx=rootCache.get(root);
 if(ctx)return ctx;
 const raster={};
 vm.runInNewContext(fs.readFileSync(path.join(root,'standards/yukkuri-library/runtime/render.js'),'utf8'),raster);
 const assets=path.join(root,'src/main/resources/assets/mcyukkuri');
 const read=p=>JSON.parse(fs.readFileSync(p,'utf8'));
 const revisions=read(path.join(assets,'yukkuri_presentation/motion_corrections.json')).models;
 const fits=read(path.join(assets,'yukkuri_presentation/placement_fit.json')).models;
 // The loader's later clip revisions (YukkuriModelLoader order), each only on the skeleton it was exported for.
 const later=['house_ecology','toilet_contact'].map(f=>path.join(assets,'yukkuri_presentation',f+'.json')).filter(fs.existsSync).map(p=>read(p).models);
 const revised=(id,model)=>{
  const names=JSON.stringify(model.bones.map(b=>b.name));let revision=revisions[id];
  for(const models of later)if(revision&&models[id]&&JSON.stringify(models[id].bone_names)===names)revision={...revision,clips:{...revision.clips,...models[id].clips}};
  return revision;
 };
 // A --before checkout can predate the face library; its ordinary strips still render.
 const facePath=path.join(assets,'yukkuri_presentation/face_library.json');
 const faces=fs.existsSync(facePath)?read(facePath):null;
 const livingPath=path.join(assets,'yukkuri_presentation/living.json');
 const livingFile=fs.existsSync(livingPath)?read(livingPath):{variants:{}},living={...read(path.join(assets,'yukkuri_presentation/subspecies.json')),...livingFile.variants};
 ctx={raster,assets,read,fits,revised,faces,livingFile,living};
 rootCache.set(root,ctx);
 return ctx;
};
function renderJob(job){
const {raster,assets,read,fits,revised,faces,livingFile,living}=loadRoot(job.root);
const actors=job.actors.map((a,index)=>{
 const model=read(a.path);
 if(!a.prop&&faces)model.expression_patches={...model.expression_patches,...faces.models[a.id].expression_patches};
 if(!a.prop&&a.draftFace)model.expression_patches={...model.expression_patches,[a.face]:a.draftFace};
 // A draft clip, and a staged scene's own clips (preview.py video --scene), stand over the shipped ones of the same name.
 const drafts={...(a.draftClip?{[a.clip]:a.draftClip}:{}),...a.draftClips};
 model.clips={...model.clips,...drafts};
 // Faces of a staged scene that the game does not know yet: the geometry patches of each.
 if(a.draftFaces)model.expression_patches={...model.expression_patches,...a.draftFaces};
 let revision=a.prop?null:revised(a.id,model);
 if(revision)revision={...revision,clips:{...revision.clips,...drafts}};
 const pose=a.prop?null:new RuntimePose(model,a.scale,revision,fits[a.id]);
 // A worn prop hat (the aquatic basin hat): the game hides the model's own hat and draws the prop on hat_follow at its form's size.
 if(pose&&a.hat){
  const {fit}=request({op:'prop',mesh:a.hat.mesh,form:a.hat.form});
  pose.wornHat={scale:fit.scale,anchor:fit.anchor,accessories:living[a.id].accessory_prefixes};
  a.hat.model=read(a.hat.path);
 }
 // Held between the lips: the mouth closes on it as in the game (YukkuriModel.setMouthHolding).
 if(pose&&a.held){pose.heldProp={joint:'mouth',mouthBone:livingFile.mouth_bone,closed:true};a.held.model=read(a.held.path);}
 // Food in the open mouth of a staged scene: where the game holds it, on the lips as they are drawn.
 if(pose&&(a.carried||[]).some(c=>c.point==='mouth'))pose.heldProp={joint:'mouth',mouthBone:livingFile.mouth_bone};
 // Seated in a hull (the hat boat): the hull prop at its hull_bounds scale, the rider's feet on the captain seat (aquatic_paddle_preview).
 if(pose&&a.hull){
  const bounds=read(path.join(assets,'yukkuri_presentation/hull_bounds',a.hull.form+'.json'));
  a.hull.model=read(path.join(assets,'yukkuri_props',bounds.hull+'.json'));
  const c=bounds.captain_seat;a.hull.scale=bounds.scale;a.hull.seat=[c.x*16,c.y*16,c.z*16];
  pose.wornHat={scale:1,anchor:[0,0,0],accessories:living[a.id].accessory_prefixes};
 }
 // A world-motion preset (turn, hop, walk) on the video clock (job.clocks: seconds since the video started, per frame).
 if(pose&&a.motion)pose.motion=a.motion;
 // Walls stand beside the first actor only: it turns by the wall's yaw and, with yield, gives way as in the game.
 if(pose){
  const clipAt=frame=>a.clipSchedule?a.clipSchedule[frame]:a.clip;
  if(a.clipSchedule&&a.clipSchedule.length!==job.times.length)throw Error('Clip schedule length mismatch: '+a.id);
  for(let f=0;f<job.times.length;f++){
   const c=clipAt(f);
   if(!pose.clips[c])throw Error('Unknown clip '+a.id+'/'+c);
   if(a.clipTimes)continue;
   // The clock is the first actor's; a partner's looping clip goes round on it.
   if(!(index&&pose.clips[c].loop)&&job.times[f]>pose.clips[c].duration)throw Error('Beat time exceeds clip duration: '+a.id+'/'+c);
  }
 }
 return {...a,model,pose};
});
// Where an actor stands in one frame: on its way from its offset to "to" at an even pace.
const starts=actors.map(a=>a.offset);
const stand=frame=>actors.forEach((a,k)=>{if(a.track){a.offset=a.track[frame].slice(0,3);a.yaw=a.track[frame][3];}if(a.to)a.offset=starts[k].map((v,i)=>v+(a.to[i]-v)*frame/Math.max(1,job.times.length-1));});
// Actors standing together see each other as neighbours in the game do: a brim gives way to the other's head and hat.
const neighbours=a=>{
 a.pose.yaw=a.yaw;
 a.pose.beside=actors.filter(b=>b!==a&&b.pose).map(b=>({id:b.pose.id,scale:b.scale,yaw:b.yaw||0,offset:b.offset.map((v,i)=>v-a.offset[i])}));
};
const together=!job.wall&&actors.filter(a=>a.pose).length>1;
// Two in the game's nuzzle stand one distance apart for the whole of it (SideProfile.nuzzle); their clips keep them out of each other.
const side=name=>{
 const a=actors.find(x=>x.pose&&(x.clipSchedule||[x.clip]).some(c=>c.startsWith(name)));
 return a&&{a,at:{id:a.pose.id,action:(a.clipSchedule||[a.clip]).find(c=>c.startsWith(name)),time:0,expression:'neutral',scale:a.scale,...(a.belly?{belly:{amount:a.belly[0][0],contraction:0}}:{})}};
};
const still=side('snuggle_left'),mover=side('snuggle_right');
if(still&&mover){
 const spacing=request({op:'render',...still.at,partner:mover.at}).partnerSpacing;
 actors[1].offset=[actors[1]===still.a?spacing:-spacing,0,0];
}
// A care pair: this body goes to the other as its clip says, and the motion they share falls to them by their sizes (pose/SkinGap).
const approach=(a,other,frame)=>{
 const turn=-a.yaw*Math.PI/180,[x,y,z]=other.offset.map((v,i)=>v-a.offset[i]);
 a.pose.size=a.scale/other.scale;
 return {id:other.pose.id,action:other.clipSchedule?other.clipSchedule[frame]:other.clip,time:other.clipTimes?other.clipTimes[frame]:job.times[frame],scale:other.scale,
  yaw:other.yaw-a.yaw,offset:[x*Math.cos(turn)+z*Math.sin(turn),y,z*Math.cos(turn)-x*Math.sin(turn)]};
};
// A child under way; once born it no longer moves with her, slides out and drops before her as in a ground birth (BirthLaunch) and lies there.
const child=(a,frame)=>{
 const n=a.birth.air[frame];
 if(!n)return a.pose.birthChild||[];
 const mesh=a.birth.born??=(()=>{
  // As it was drawn last on its way.
  const kept=a.pose.birth,belly=a.pose.belly,skin=[a.pose.skin,a.pose.birthMark,a.pose.bellyPaint];a.pose.birth={...kept,frame:91.99};a.pose.belly={amount:.78,contraction:0};a.pose.frame(kept.way==='squeezed'?'labor_squeezed':'labor',4.5999);
  const out=a.pose.birthChild.slice();a.pose.birth=kept;a.pose.belly=belly;[a.pose.skin,a.pose.birthMark,a.pose.bellyPaint]=skin;return out;
 })();let low=Infinity;
 for(let k=1;k<mesh.length;k+=8)low=Math.min(low,mesh[k]);
 let x=0,y=0,v=.44/4.4,w=.01;
 for(let left=n;left>0&&v>1e-4;left--){const q=Math.min(1,left),down=16*y<=-low&&w<0;x+=q*v;y+=q*w;v*=down?.546:.91;w=(w-.08)*.98;}
 const up=Math.max(-low,16*y);
 return mesh.map((c,k)=>k%8===1?c+up:k%8===2?c-16*x:c);
};
const posed=(clock,frame)=>{
 const vertices=[],translucent=[];
 let t=clock;
 stand(frame);
 // Each hat answers the other as last drawn: a still frame, and the first one of a video, is drawn settled.
 if(together&&(!job.step||frame===0))for(let pass=0;pass<3;pass++)for(const a of actors)if(a.pose){neighbours(a);a.pose.step=null;a.pose.frame(a.clipSchedule?a.clipSchedule[frame]:a.clip,a.clipTimes?a.clipTimes[frame]:t);}
 for(const a of actors){
  t=a.clipTimes?a.clipTimes[frame]:clock;
  const firstVertex=vertices.length,firstTranslucent=translucent.length;
  // Each actor stands beside its own copy of the walls: it turns by this frame's yaw and, with yield, gives way as in the game.
  if(a.pose&&job.wall)a.pose.wall={yaw:job.wall.yaws[frame],faces:job.wall.faces,yield:job.wall.yield};
  if(a.pose&&together){neighbours(a);a.pose.step=job.step;}
  if(a.pose&&job.clocks)a.pose.clock=job.clocks[frame];
  if(a.pose)a.pose.paperCover=a.paperSlots?(living[a.id]?.accessory_prefixes||[]):null;
  if(a.pose)a.pose.belly=a.belly?{amount:a.belly[frame][0],contraction:a.belly[frame][1]}:null;
  // A birth: the child is another model, how far it is comes per frame.
  if(a.pose&&a.birth){
   a.birth.pose??=new RuntimePose(read(a.birth.path),a.birth.scale,null,fits[a.birth.id]);
   a.pose.birth={child:a.birth.pose.id,scale:a.birth.scale,way:a.birth.way,frame:a.birth.frame[frame],shown:a.birth.shown[frame]};
  }
  if(a.pose&&a.bow)a.pose.bow={anchor:living[a.id].mouth,y:0,toward:'GROUND'};
  if(a.pose)a.pose.leashLoop=a.leashSlot!=null?true:null;
  if(a.pose)a.pose.iceShell=a.iceSlot!=null?(Array.isArray(a.iceSchedule)?a.iceSchedule[frame]:(a.iceSpec||{growth:1,crack:0})):null;
  if(a.pose)a.pose.blend=a.blendSchedule?a.blendSchedule[frame]:null;
  let phase=0;
  let selectedFace;
  const clip=a.clipSchedule?a.clipSchedule[frame]:a.clip;
  if(a.pose){
   // A staged scene can say its faces itself: one per frame, on the clock of the scene.
   const span=!a.face&&!a.faceTrack&&a.pose.expressionSpan(clip,t);
   let face=a.faceTrack?.[frame]||a.face||span?.[2]||'neutral';
   const animation=a.draftFace?null:faces?.animations[face];
   if(animation){
    const elapsed=Math.floor((animation.hold_last&&span?t-span[0]:a.faceTrack?job.times[frame]:t)*20),cycle=animation.frame_ticks.reduce((a,b)=>a+b,0);
    let tick=animation.hold_last?Math.min(elapsed,cycle-1):elapsed%cycle;
    while(tick>=animation.frame_ticks[phase])tick-=animation.frame_ticks[phase++];
    face=animation.frames[phase];
   }
   if(faces&&!a.draftFace&&!a.draftFaces?.[face]&&!faces.models[a.id].selectable.includes(face))throw Error('Unknown face id: '+face);
   if(a.face&&!faces)throw Error('Checkout has no face library: '+job.root);
   a.pose.expression(face);selectedFace=face;
  }
  if(a.pose)a.pose.approach=a.tends!=null?approach(a,actors[a.tends],frame):null;
  const raw=a.pose?a.pose.frame(clip,t):a.model.vertices;
  // A dead body in one of the remains forms: squashed, then tilted about its ground contact (RemainsRenderer.drawPose).
  if(a.form){
   const [sx,sy,sz,roll]=a.form,q=roll*Math.PI/180,c=Math.cos(q),s=Math.sin(q);
   for(let k=0;k<raw.length;k+=8){
    const x=raw[k]*sx,y=raw[k+1]*sy,nx=raw[k+5]/sx,ny=raw[k+6]/sy,nz=raw[k+7]/sz,n=Math.hypot(nx,ny,nz)||1;
    raw[k]=x*c-y*s;raw[k+1]=x*s+y*c;raw[k+2]*=sz;raw[k+5]=(nx*c-ny*s)/n;raw[k+6]=(nx*s+ny*c)/n;raw[k+7]=nz/n;
   }
  }
  const parts=a.rows?[]:a.pose?[{start:0,count:raw.length/8,slot:a.faceSlots?a.faceSlots[selectedFace]:a.slots[a.face?phase:0]}]:a.model.parts.map((p,i)=>({...p,slot:a.slots[i]}));
  for(const p of parts){
   const out=p.translucent?translucent:vertices;
   for(let i=p.start;i<p.start+p.count;i++){
    const k=i*8,v=Array.from(raw.slice(k,k+8));
    for(let c=0;c<3;c++)v[c]=(a.prop?v[c]*(a.sizes?a.sizes[frame]:a.scale):v[c])+a.offset[c];
    const slot=job.slots[p.slot];
    v[3]=(slot.x+(v[3]-slot.low[0])*slot.size)/job.textureSize;
    v[4]=(slot.y+(v[4]-slot.low[1])*slot.size)/job.textureSize;
    out.push(...v);
   }
  }
  // Prop meshes placed by a 3x4 row matrix (model units); each part on its own atlas slot.
  const placed=(prop,slots,m)=>prop.parts.forEach((p,pi)=>{
   const slot=job.slots[slots[pi]];
   for(let i=p.start;i<p.start+p.count;i++){
    const k=i*8,s=prop.vertices,v=new Array(8);
    for(let r=0;r<3;r++){v[r]=m[r][0]*s[k]+m[r][1]*s[k+1]+m[r][2]*s[k+2]+m[r][3]+a.offset[r];v[5+r]=m[r][0]*s[k+5]+m[r][1]*s[k+6]+m[r][2]*s[k+7];}
    const n=Math.hypot(v[5],v[6],v[7])||1;v[5]/=n;v[6]/=n;v[7]/=n;
    v[3]=(slot.x+(s[k+3]-slot.low[0])*slot.size)/job.textureSize;
    v[4]=(slot.y+(s[k+4]-slot.low[1])*slot.size)/job.textureSize;
    (p.translucent?translucent:vertices).push(...v);
   }
  });
  if(a.rows?.[frame])placed({...a.model,parts:a.unit==null?a.model.parts:a.model.parts.map(p=>p.unit===a.unit?p:{...p,count:0})},a.slots,a.rows[frame]);   // a prop that moves in a staged scene
  if(a.pose&&a.hat)placed(a.hat.model,a.hat.slots,a.pose.hatRows);
  if(a.pose&&a.held)placed(a.held.model,a.held.slots,a.pose.heldRows);
  // Props of a staged scene carried by this body: at a rest point of its root (which moves with the pose) or on its `mouth`, each frame its own size (0: not there; upright: in the world, else of the body).
  if(a.pose)for(const c of a.carried||[]){
   const size=c.sizes[frame];if(!size.some(v=>v))continue;
   c.model??=read(c.path);
   if(c.point==='mouth'){placed(c.model,c.slots,a.pose.heldRows.map(r=>r.map((v,i)=>i<3?v*size[i]:v)));continue;}
   const m=a.pose.world[a.pose.rootBone],k=a.scale,rows=[0,1,2].map(r=>{const w=[0,1,2,3].map(i=>m[r*4+i]);
    const n=c.upright?[0,1,2].map(i=>i===r?1/k:0):w.slice(0,3);
    return [...n.map((v,i)=>v*k*size[i]),k*(w[0]*c.point[0]+w[1]*c.point[1]+w[2]*c.point[2]+w[3])];});
   placed(c.model,c.slots,rows);
  }
  if(a.pose&&a.hull){const k=a.hull.scale*a.scale,o=a.hull.seat.map(x=>-x*a.scale);placed(a.hull.model,a.hull.slots,[[k,0,0,o[0]],[0,k,0,o[1]],[0,0,k,o[2]]]);}
  if(a.pose&&a.paperSlots){
   for(const [sheet,slotIdx] of [[a.pose.paperTop,a.paperSlots[0]],[a.pose.paperUnder,a.paperSlots[1]]])if(sheet){
    const slot=job.slots[slotIdx];
    for(let k=0;k<sheet.length;k+=8){
     const v=sheet.slice(k,k+8);
     for(let c=0;c<3;c++)v[c]+=a.offset[c];
     v[3]=(slot.x+(v[3]-slot.low[0])*slot.size)/job.textureSize;
     v[4]=(slot.y+(v[4]-slot.low[1])*slot.size)/job.textureSize;
     vertices.push(...v);
    }
   }
  }
  if(a.pose&&a.pose.belly)for(const [mesh,slotIdx] of [[a.pose.skin||[],parts[0].slot],[a.birth?child(a,frame):[],a.birth?.slot],[a.birth&&a.pose.birthMark||[],a.birth?.mark],[a.pose.bellyPaint||[],a.bellySlot]]){
   const slot=job.slots[slotIdx];
   for(let k=0;k<mesh.length;k+=8){
    const v=mesh.slice(k,k+8);
    for(let c=0;c<3;c++)v[c]+=a.offset[c];
    v[3]=(slot.x+(v[3]-slot.low[0])*slot.size)/job.textureSize;v[4]=(slot.y+(v[4]-slot.low[1])*slot.size)/job.textureSize;
    (mesh===a.pose.bellyPaint?translucent:vertices).push(...v);
   }
  }
  if(a.pose&&a.leashSlot!=null&&a.pose.leashMesh){
   const slot=job.slots[a.leashSlot],mesh=a.pose.leashMesh;
   for(let k=0;k<mesh.length;k+=8){
    const v=mesh.slice(k,k+8);
    for(let c=0;c<3;c++)v[c]+=a.offset[c];
    const u=((v[3]%1)+1)%1,vv=((v[4]%1)+1)%1;
    v[3]=(slot.x+u*slot.size)/job.textureSize;
    v[4]=(slot.y+vv*slot.size)/job.textureSize;
    vertices.push(...v);
   }
  }
  if(a.pose&&a.iceSlot!=null&&a.pose.iceShellMesh){
   const slot=job.slots[a.iceSlot],mesh=a.pose.iceShellMesh;
   for(let k=0;k<mesh.length;k+=8){
    const v=mesh.slice(k,k+8);
    for(let c=0;c<3;c++)v[c]+=a.offset[c];
    const u=((v[3]%1)+1)%1,vv=((v[4]%1)+1)%1;
    v[3]=(slot.x+u*slot.size)/job.textureSize;
    v[4]=(slot.y+vv*slot.size)/job.textureSize;
    translucent.push(...v);
   }
  }
  // The rump-dance rock of the hull (HullPresentation.danceRock, aquatic_hull.json): the hull and its rider roll together about the
  // hull's bow-stern axis through the middle of the brim face, in step with the clip's own time.
  if(a.pose&&a.hull&&a.hull.rock&&clip==='boat_rump_dance'){
   const r=a.hull.rock,ticks=t*20,on=ticks>=r.from&&ticks<=r.from+r.period*r.cycles;
   const angle=on?r.degrees*Math.PI/180*Math.sin((ticks-r.from)*2*Math.PI/r.period):0,c=Math.cos(angle),s=Math.sin(angle);
   const ox=a.offset[0]-a.hull.seat[0]*a.scale,oy=a.offset[1]-a.hull.seat[1]*a.scale;
   for(const [list,first] of [[vertices,firstVertex],[translucent,firstTranslucent]])for(let k=first;k<list.length;k+=8){
    const x=list[k]-ox,y=list[k+1]-oy,nx=list[k+5],ny=list[k+6];
    list[k]=ox+x*c-y*s;list[k+1]=oy+x*s+y*c;list[k+5]=nx*c-ny*s;list[k+6]=nx*s+ny*c;
   }
  }
  // An actor turned against the others stands on its own feet: everything drawn with it turns about them.
  if(a.yaw){
   const angle=a.yaw*Math.PI/180,c=Math.cos(angle),s=Math.sin(angle),[ox,,oz]=a.offset;
   for(const [list,first] of [[vertices,firstVertex],[translucent,firstTranslucent]])for(let k=first;k<list.length;k+=8){
    const x=list[k]-ox,z=list[k+2]-oz,nx=list[k+5],nz=list[k+7];
    list[k]=ox+x*c+z*s;list[k+2]=oz-x*s+z*c;list[k+5]=nx*c+nz*s;list[k+7]=-nx*s+nz*c;
   }
  }
 }
 // Each wall face as a slab thick enough to hide the brim corner the game cuts off: a checkered sheet of quarter-block tiles toward the body, then its top and ends.
 for(const a of actors)for(const [nx,nz,distance,low,high] of a.pose&&job.wall?job.wall.faces:[]){
  const o=a.offset,span=16,tile=4,thick=6;
  const corner=(along,up,out)=>[o[0]+nx*(distance*16+out)-nz*along,o[1]+up,o[2]+nz*(distance*16+out)+nx*along];
  const quad=(q,colour)=>{
   const a=q[1].map((v,k)=>v-q[0][k]),b=q[2].map((v,k)=>v-q[0][k]);
   const n=[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]],length=Math.hypot(...n);
   for(const index of [0,1,2,0,2,3])vertices.push(...q[index],colour,0,...n.map(v=>v/length));
  };
  for(let s=-span;s<span;s+=tile){
   for(let h=low*16;h<high*16-1e-6;h+=tile)
    quad([corner(s,h,0),corner(s+tile,h,0),corner(s+tile,h+tile,0),corner(s,h+tile,0)],-1-((Math.round(s/tile)+Math.round(h/tile))&1));
   quad([corner(s,high*16,0),corner(s+tile,high*16,0),corner(s+tile,high*16,thick),corner(s,high*16,thick)],-3);
  }
  quad([corner(-span,low*16,thick),corner(-span,low*16,0),corner(-span,high*16,0),corner(-span,high*16,thick)],-3);
  quad([corner(span,low*16,0),corner(span,low*16,thick),corner(span,high*16,thick),corner(span,high*16,0)],-3);
 }
 // The ground of a staged scene: one block to a tile, just under the soles (or explicit floorY when bodies drop below start y).
 if(job.floor){
  const [x0,x1,z0,z1]=job.floor;
  const fy=typeof job.floorY==='number'?job.floorY:-.02;
  for(let x=x0;x<x1;x+=16)for(let z=z0;z<z1;z+=16)for(const v of [[x,z],[x,z+16],[x+16,z+16],[x,z],[x+16,z+16],[x+16,z]])
   vertices.push(v[0],fy,v[1],-1-((Math.round(x/16)+Math.round(z/16))&1),0,0,1,0);
 }
 return {vertices,translucent};
};
// Lock one camera to the union of all samples, so motion is visible between frames. A given camera needs no frame kept.
const frames=job.camera?[]:job.times.map(posed);
let min=[Infinity,Infinity,Infinity],max=[-Infinity,-Infinity,-Infinity];
for(const f of frames)for(const v of [f.vertices,f.translucent])for(let i=0;i<v.length;i+=8)for(let c=0;c<3;c++){
 min[c]=Math.min(min[c],v[i+c]);max[c]=Math.max(max[c],v[i+c]);
}
const camera=job.camera||{center:min.map((v,i)=>(v+max[i])/2),radius:Math.hypot(...max.map((v,i)=>(v-min[i])/2))};
fs.writeFileSync(path.join(job.work,'camera.json'),JSON.stringify(camera));
const texture=fs.readFileSync(job.texture);
function blendTranslucent(pixels,opaqueVerts,transVerts,width,height,az,el,span,textureSize){
 const {right,up,eye}=raster.orthographicBasis(az,el),scale=height/(2*span);
 const depth=new Float64Array(width*height);depth.fill(-Infinity);
 const fillDepth=verts=>{
  for(let i=0;i<verts.length;i+=24){
   let nx=verts[i+5],ny=verts[i+6],nz=verts[i+7];
   if(nx!==verts[i+13]||ny!==verts[i+14]||nz!==verts[i+15]||nx!==verts[i+21]||ny!==verts[i+22]||nz!==verts[i+23]){
    const a=[0,1,2].map(k=>verts[i+8+k]-verts[i+k]),b=[0,1,2].map(k=>verts[i+16+k]-verts[i+k]);
    nx=a[1]*b[2]-a[2]*b[1];ny=a[2]*b[0]-a[0]*b[2];nz=a[0]*b[1]-a[1]*b[0];
   }
   if(nx*eye[0]+ny*eye[1]+nz*eye[2]<=0)continue;
   const tri=[];
   for(let j=0;j<3;j++){const k=i+j*8,x=verts[k],y=verts[k+1],z=verts[k+2];
    tri.push([width/2+(x*right[0]+z*right[2])*scale,height/2-(x*up[0]+y*up[1]+z*up[2])*scale,x*eye[0]+y*eye[1]+z*eye[2],verts[k+3]*textureSize,verts[k+4]*textureSize]);}
   const [a,b,d]=tri,det=(b[1]-d[1])*(a[0]-d[0])+(d[0]-b[0])*(a[1]-d[1]);if(Math.abs(det)<1e-8)continue;
   const x0=Math.max(0,Math.floor(Math.min(a[0],b[0],d[0]))),x1=Math.min(width-1,Math.ceil(Math.max(a[0],b[0],d[0])));
   const y0=Math.max(0,Math.floor(Math.min(a[1],b[1],d[1]))),y1=Math.min(height-1,Math.ceil(Math.max(a[1],b[1],d[1])));
   for(let y=y0;y<=y1;y++)for(let x=x0;x<=x1;x++){
    const wa=((b[1]-d[1])*(x+.5-d[0])+(d[0]-b[0])*(y+.5-d[1]))/det,wb=((d[1]-a[1])*(x+.5-d[0])+(a[0]-d[0])*(y+.5-d[1]))/det,wc=1-wa-wb;
    if(wa<-1e-7||wb<-1e-7||wc<-1e-7)continue;
    const z=wa*a[2]+wb*b[2]+wc*d[2],idx=y*width+x;if(z<=depth[idx]+1e-7)continue;
    if(verts[i+3]>=0){const u=Math.max(0,Math.min(textureSize-1,Math.floor(wa*a[3]+wb*b[3]+wc*d[3]))),v=Math.max(0,Math.min(textureSize-1,Math.floor(wa*a[4]+wb*b[4]+wc*d[4])));
     if(texture[(v*textureSize+u)*4+3]<128)continue;}
    depth[idx]=z;
   }
  }
 };
 fillDepth(opaqueVerts);
 const tris=[];
 for(let i=0;i<transVerts.length;i+=24){
  const cz=((transVerts[i]+transVerts[i+8]+transVerts[i+16])/3)*eye[0]+((transVerts[i+1]+transVerts[i+9]+transVerts[i+17])/3)*eye[1]+((transVerts[i+2]+transVerts[i+10]+transVerts[i+18])/3)*eye[2];
  tris.push([cz,i]);
 }
 tris.sort((a,b)=>a[0]-b[0]);
 for(const [,i] of tris){
  const light=.78+.22*Math.max(0,transVerts[i+5]*-.35+transVerts[i+6]*.8+transVerts[i+7]*-.48);
  const tri=[];
  for(let j=0;j<3;j++){const k=i+j*8,x=transVerts[k],y=transVerts[k+1],z=transVerts[k+2];
   tri.push([width/2+(x*right[0]+z*right[2])*scale,height/2-(x*up[0]+y*up[1]+z*up[2])*scale,x*eye[0]+y*eye[1]+z*eye[2],transVerts[k+3]*textureSize,transVerts[k+4]*textureSize]);}
  const [a,b,d]=tri,det=(b[1]-d[1])*(a[0]-d[0])+(d[0]-b[0])*(a[1]-d[1]);if(Math.abs(det)<1e-8)continue;
  const x0=Math.max(0,Math.floor(Math.min(a[0],b[0],d[0]))),x1=Math.min(width-1,Math.ceil(Math.max(a[0],b[0],d[0])));
  const y0=Math.max(0,Math.floor(Math.min(a[1],b[1],d[1]))),y1=Math.min(height-1,Math.ceil(Math.max(a[1],b[1],d[1])));
  for(let y=y0;y<=y1;y++)for(let x=x0;x<=x1;x++){
   const wa=((b[1]-d[1])*(x+.5-d[0])+(d[0]-b[0])*(y+.5-d[1]))/det,wb=((d[1]-a[1])*(x+.5-d[0])+(a[0]-d[0])*(y+.5-d[1]))/det,wc=1-wa-wb;
   if(wa<-1e-7||wb<-1e-7||wc<-1e-7)continue;
   const z=wa*a[2]+wb*b[2]+wc*d[2],idx=y*width+x;if(z<=depth[idx]+1e-7)continue;
   const u=Math.max(0,Math.min(textureSize-1,Math.floor(wa*a[3]+wb*b[3]+wc*d[3]))),v=Math.max(0,Math.min(textureSize-1,Math.floor(wa*a[4]+wb*b[4]+wc*d[4])));
   const t=(v*textureSize+u)*4,sa=texture[t+3]/255;if(sa<=0.01)continue;
   const p=idx*4,da=pixels[p+3]/255,outA=sa+da*(1-sa);
   for(let c=0;c<3;c++)pixels[p+c]=Math.round((texture[t+c]*light*sa+pixels[p+c]*da*(1-sa))/Math.max(outA,1e-6));
   pixels[p+3]=Math.round(outA*255);
  }
 }
}
// One picture per frame, or one per camera of a staged scene (job.views), all of the same posed bodies.
const views=job.views||[{az:job.az,el:job.el,...camera}];
for(let i=0;i<job.times.length;i++){
 const posing=frames[i]||posed(job.times[i],i);
 for(const [n,{az,el,center,radius}] of views.entries()){
 const [v,tv]=[posing.vertices,posing.translucent].map(arr=>arr.map((x,k)=>k%8<3?x-center[k%8]:x));
 const span=radius*1.1*Math.max(1,job.height/job.width);
 const pixels=raster.renderModel(v,texture,job.width,job.height,az,el,
  span,{centerY:0,textureSize:job.textureSize,colors:[[176,172,164],[150,146,140],[120,116,112]]});
 if(tv.length)blendTranslucent(pixels,v,tv,job.width,job.height,az,el,span,job.textureSize);
 fs.writeFileSync(path.join(job.work,(job.views?n+'-':'')+i+'.rgba'),Buffer.from(pixels));
 }
}
}
if(process.argv[2]==='--serve'){
 const rl=readline.createInterface({input:process.stdin,crlfDelay:Infinity});
 rl.on('line',line=>{
  const trimmed=line.trim();
  if(!trimmed)return;
  try{
   const jobPath=trimmed.startsWith('{')?null:trimmed;
   const job=jobPath?JSON.parse(fs.readFileSync(jobPath,'utf8')):JSON.parse(trimmed);
   renderJob(job);
   process.stdout.write('{"ok":true}\n');
  }catch(e){
   process.stdout.write(JSON.stringify({ok:false,error:String(e&&e.stack||e)})+'\n');
  }
 });
 rl.on('close',()=>process.exit(0));
}else{
 renderJob(JSON.parse(fs.readFileSync(process.argv[2],'utf8')));
}
