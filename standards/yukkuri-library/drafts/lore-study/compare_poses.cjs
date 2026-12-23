/* Same clips, times and faces on two builds of a model: what does the new shape make worse?
   node compare_poses.cjs APPROVED_ROOT NEW_ROOT MODEL... (roots that hold src/main/resources) */
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {RuntimePose} = require('../../../../preview/review/pose.js');
const {request} = require('../../../../scripts/pose_client.cjs');
const ASSETS = 'src/main/resources/assets/mcyukkuri';
const live = path.resolve(__dirname,'../../../..',ASSETS);
const read = (dir,name) => JSON.parse(fs.readFileSync(path.join(dir,name+'.json'),'utf8'));
const LAYERS = ['motion_corrections','house_ecology','toilet_contact','face_library'];
const layers = LAYERS.map(n=>read(live,'yukkuri_presentation/'+n).models);
const mounts = read(live,'yukkuri/badge_mounts').variants;
const living = read(live,'yukkuri_presentation/living').variants;
const sub = (a,b)=>[a[0]-b[0],a[1]-b[1],a[2]-b[2]];
const dot = (a,b)=>a[0]*b[0]+a[1]*b[1]+a[2]*b[2];
const cross = (a,b)=>[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]];
const unit = v=>{const n=Math.hypot(...v)||1;return v.map(x=>x/n);};

class Body {
    constructor(root,id) {
        const dir = path.resolve(root,ASSETS);
        const model = read(dir,'yukkuri/'+id);
        const merged = {bone_names:model.bones.map(b=>b.name),clips:{},expression_patches:{}};
        for (const layer of layers) if (layer[id]) {
            Object.assign(merged.clips,layer[id].clips);
            Object.assign(merged.expression_patches,layer[id].expression_patches);
            if (layer[id].patch_source) merged.patch_source = layer[id].patch_source;
        }
        this.pose = new RuntimePose(model,1,merged,read(dir,'yukkuri_presentation/placement_fit').models[id]);
        this.rest = this.pose.model.vertices;
        const family = id.split('_')[0];
        this.worn = living[family].accessory_prefixes;
        const parts = this.pose.model.parts;
        const rows = test=>parts.filter(p=>test(p.name)).flatMap(p=>Array.from({length:p.count},(_,i)=>p.start+i));
        const bare = n=>/^(face_|rounded_|mamu_|peni_)/.test(n);
        const hat = n=>this.worn.some(a=>n.startsWith(a));
        this.hair = rows(n=>!bare(n)&&!hat(n));
        this.hat = rows(hat);
        this.cover = [...this.hair,...this.hat];
        this.skin = rows(n=>n==='rounded_body_surface');
        this.head = [...this.hair,...this.skin];
        // Nine points on each eye, given on its triangles.
        this.eyes = parts.filter(p=>/^face_eye_(left|right)$/.test(p.name)).flatMap(p=>this.grid(p));
        // Scalp: skin that hair or hat has to cover from every side.
        const seen = new Set();
        this.scalp = [];
        for (let i=0;i<this.skin.length;i+=3) {
            const t = this.skin.slice(i,i+3), c = this.centre(this.rest,t);
            const key = c.map(v=>v.toFixed(1)).join();
            if (seen.has(key) || c[1]<8 && !(c[2]>1 && c[1]>5)) continue;
            seen.add(key);
            this.scalp.push(t);
        }
        const m = mounts[id];
        this.badge = m && {rows:[0,1,2].map(i=>m.triangle+i),w:m.weights,half:m.diameter*8};
        // The lower edge of everything that is worn.
        const low = Math.min(...this.hat.map(i=>this.rest[i*8+1]));
        this.seat = [...new Map(this.hat.filter(i=>this.rest[i*8+1]<low+1.2)
            .map(i=>[[0,1,2].map(a=>this.rest[i*8+a].toFixed(0)).join(),i])).values()];
        // About forty even samples of each are plenty.
        const thin = list=>list.filter((_,i)=>i%Math.max(1,Math.round(list.length/40))===0);
        this.seat = thin(this.seat);
        this.scalp = thin(this.scalp);
        this.hands = ['left','right'].map(s=>{
            const bones = this.pose.model.bones.map((b,i)=>b.name.startsWith('hand_'+s)?i:-1);
            const own = this.hair.filter(i=>bones.includes(this.pose.model.weights[i][0]));
            return own.length ? own.reduce((a,b)=>this.rest[a*8+1]<=this.rest[b*8+1]?a:b) : null;
        });
    }
    at(v,i) { return [v[i*8],v[i*8+1],v[i*8+2]]; }
    centre(v,t) { const p=t.map(i=>this.at(v,i));return [0,1,2].map(a=>(p[0][a]+p[1][a]+p[2][a])/3); }
    grid(p) {
        const tri = Array.from({length:p.count/3},(_,k)=>[0,1,2].map(j=>p.start+3*k+j));
        const c = tri.map(t=>this.centre(this.rest,t));
        const box = [0,1].map(a=>[Math.min(...c.map(q=>q[a])),Math.max(...c.map(q=>q[a]))]);
        const out = new Set();
        for (const u of [.1,.5,.9]) for (const w of [.1,.5,.9]) {
            const q = [box[0][0]+(box[0][1]-box[0][0])*u,box[1][0]+(box[1][1]-box[1][0])*w];
            out.add(c.reduce((b,r,k)=>Math.hypot(r[0]-q[0],r[1]-q[1])<Math.hypot(c[b][0]-q[0],c[b][1]-q[1])?k:b,0));
        }
        return [...out].map(k=>tri[k]);
    }
    sample(action,time,expression) {
        const data = request({op:'render',id:this.pose.id,action,time,expression,scale:1,vertexFormat:'float32le'});
        const buf = Buffer.from(data.vertices,'base64');
        const v = new Float32Array(buf.buffer,buf.byteOffset,buf.length/4);
        for (let i=0;i<v.length;i++) assert(Number.isFinite(v[i]),[action,time,i].join(' '));
        return this.measure(v);
    }
    /* One bounding ball per triangle keeps the rays cheap. */
    balls(v,rows) {
        const out = new Float32Array(rows.length/3*4);
        for (let k=0,j=0;k<rows.length;k+=3,j+=4) {
            const a=rows[k]*8,b=rows[k+1]*8,c=rows[k+2]*8;
            const x=(v[a]+v[b]+v[c])/3,y=(v[a+1]+v[b+1]+v[c+1])/3,z=(v[a+2]+v[b+2]+v[c+2])/3;
            let r=0;
            for (const i of [a,b,c]) r=Math.max(r,(v[i]-x)**2+(v[i+1]-y)**2+(v[i+2]-z)**2);
            out[j]=x;out[j+1]=y;out[j+2]=z;out[j+3]=r*1.0001;
        }
        return out;
    }
    /* Nearest hit on the given triangles; side: +1 leaves a shell, -1 enters one. */
    hit(v,rows,ball,o,d,far) {
        let best = far, side = 0;
        for (let k=0,j=0;k<rows.length;k+=3,j+=4) {
            const mx=ball[j]-o[0],my=ball[j+1]-o[1],mz=ball[j+2]-o[2],along=mx*d[0]+my*d[1]+mz*d[2];
            if (mx*mx+my*my+mz*mz-along*along>ball[j+3]) continue;
            const a=rows[k]*8,b=rows[k+1]*8,c=rows[k+2]*8;
            const ax=v[a]-o[0],ay=v[a+1]-o[1],az=v[a+2]-o[2];
            const ux=v[b]-v[a],uy=v[b+1]-v[a+1],uz=v[b+2]-v[a+2],wx=v[c]-v[a],wy=v[c+1]-v[a+1],wz=v[c+2]-v[a+2];
            const nx=uy*wz-uz*wy,ny=uz*wx-ux*wz,nz=ux*wy-uy*wx;
            const det=nx*d[0]+ny*d[1]+nz*d[2];
            if (Math.abs(det)<1e-10) continue;
            const t=(nx*ax+ny*ay+nz*az)/det;
            if (t<=1e-3||t>=best) continue;
            const px=d[0]*t-ax,py=d[1]*t-ay,pz=d[2]*t-az,nn=nx*nx+ny*ny+nz*nz;
            const g=((uy*pz-uz*py)*nx+(uz*px-ux*pz)*ny+(ux*py-uy*px)*nz)/nn;
            const h=((py*wz-pz*wy)*nx+(pz*wx-px*wz)*ny+(px*wy-py*wx)*nz)/nn;
            if (g<0||h<0||g+h>1) continue;
            best=t; side=Math.sign(det);
        }
        return [best,side];
    }
    normal(v,t) { const [a,b,c]=t.map(i=>this.at(v,i));return unit(cross(sub(b,a),sub(c,a))); }
    measure(v) {
        const core=[0,0,0]; let n=0;
        for (const i of this.skin) if (this.rest[i*8+1]>5&&this.rest[i*8+1]<8.6) { this.at(v,i).forEach((x,a)=>core[a]+=x); n++; }
        const mid=core.map(x=>x/n);
        const cover = this.balls(v,this.cover), head = this.balls(v,this.head);
        const out = {ground:0,eyes:0,scalp:0,hover:0,badge:0};
        let low=Infinity, floor=Infinity;
        for (const i of this.cover) low=Math.min(low,v[i*8+1]);
        for (const i of this.skin) floor=Math.min(floor,v[i*8+1]);
        out.ground=Math.max(0,floor-low);
        for (const t of this.eyes) if (this.hit(v,this.cover,cover,this.centre(v,t),this.normal(v,t),7)[1]) out.eyes+=1/this.eyes.length;
        for (const t of this.scalp) if (!this.hit(v,this.cover,cover,this.centre(v,t),this.normal(v,t),7)[1]) out.scalp++;
        // Cloth that starts inside the hair touches it. Outside, the way to the hair is the gap.
        const gaps = this.seat.map(i=>{
            const o=this.at(v,i),[t,side]=this.hit(v,this.head,head,o,unit(sub(mid,o)),12);
            return side<0?t:0;
        }).sort((a,b)=>a-b);
        out.hover=gaps.length?gaps[Math.floor(gaps.length/2)]:0;
        if (this.badge) {
            const p=this.badge.rows.map(i=>this.at(v,i)),w=this.badge.w;
            const o=[0,1,2].map(a=>p[0][a]*w[0]+p[1][a]*w[1]+p[2][a]*w[2]);
            const nrm=this.normal(v,this.badge.rows),side=unit(cross([0,1,0],nrm)),up=cross(nrm,side);
            for (const [a,b] of [[0,0],[-.7,-.7],[.7,-.7],[.7,.7],[-.7,.7]]) {
                const q=o.map((c,k)=>c+this.badge.half*(a*side[k]+b*up[k])+.03*nrm[k]);
                if (this.hit(v,this.cover,cover,q,nrm,7)[1]) out.badge+=.2;
            }
        }
        return out;
    }
}

const TOL = {ground:.12,eyes:.06,scalp:1.5,hover:.15,badge:.1};
const [before,after,...ids] = process.argv.slice(2);
for (const id of ids) {
    const bodies = [before,after].map(r=>new Body(r,id));
    const [a,b] = bodies;
    const reach = b.hands.map((i,k)=>i===null?'-':Math.hypot(...sub(b.at(b.rest,i),a.at(a.rest,a.hands[k]))).toFixed(2));
    const worse = Object.fromEntries(Object.keys(TOL).map(k=>[k,new Map()])), better = Object.fromEntries(Object.keys(TOL).map(k=>[k,0]));
    const sum = Object.fromEntries(Object.keys(TOL).map(k=>[k,[0,0]]));
    let samples = 0;
    const began = Date.now();
    const take = (action,time,face)=>{
        const [p,q] = bodies.map(m=>m.sample(action,time,face));
        if (++samples%200===0) console.error(id,samples,Math.round((Date.now()-began)/1000)+' s');
        for (const k in TOL) {
            sum[k][0]+=p[k]; sum[k][1]+=q[k];
            if (q[k]-p[k]>TOL[k]) {
                const old = worse[k].get(action);
                if (!old || old.new-old.old<q[k]-p[k]) worse[k].set(action,{time:+time.toFixed(2),old:+p[k].toFixed(2),new:+q[k].toFixed(2)});
            } else if (p[k]-q[k]>TOL[k]) better[k]++;
        }
    };
    for (const [action,clip] of Object.entries(b.pose.clips)) {
        for (const f of [0,.2,.4,.6,.8,1]) take(action,f*clip.duration,b.pose.expressionFor(action,f*clip.duration));
    }
    for (const face of layers.at(-1)[id].selectable) take('idle',0,face);
    console.log('==',id,{clips:Object.keys(b.pose.clips).length,samples,handTipMoved:reach.join('/')});
    for (const k in TOL) {
        console.log(k.padEnd(7),'mean',(sum[k][0]/samples).toFixed(3),'->',(sum[k][1]/samples).toFixed(3),
            '| clips worse',worse[k].size,'| samples better',better[k]);
        for (const [action,w] of [...worse[k]].sort((x,y)=>y[1].new-y[1].old-x[1].new+x[1].old).slice(0,6))
            console.log('   ',action,JSON.stringify(w));
    }
    bodies.forEach(m=>m.pose.dispose());
}
process.exit(0);
