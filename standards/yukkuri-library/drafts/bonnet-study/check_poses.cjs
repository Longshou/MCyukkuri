/* Run after author.py. Check the staged models without changing a runtime resource. */
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {RuntimePose} = require('../../../../preview/review/pose.js');
const {request} = require('../../../../scripts/pose_client.cjs');
const only = process.argv.includes('--model') ? process.argv[process.argv.indexOf('--model')+1] : '';
const variants = process.argv.includes('--variants');
const folder = variants?'variant-models':'ordinary-models'+(only?'-'+only:'');
const root = path.resolve(__dirname, '../../../../.local/tmp/'+folder+'/src/main/resources/assets/mcyukkuri');
const familyOf = id=>id.startsWith('house_')?id.slice(6):id.split('_')[0];
const live = path.resolve(__dirname, '../../../../src/main/resources/assets/mcyukkuri');
const read = (name,dir=root) => JSON.parse(fs.readFileSync(path.join(dir, name+'.json'), 'utf8'));
const layer = name => read('yukkuri_presentation/'+name).models;
const fit = layer('placement_fit');
const revisions = ['motion_corrections','house_ecology','toilet_contact','face_library'].map(layer);

// Matching tip heights alone misses the width, lateral offset and
// negative space at the brows. Check both cuts of all seven locks.
function cut(model, part) {
    const v = model.vertices, end = (part.start+part.count)*8;
    let bottom = Infinity, left = Infinity, right = -Infinity;
    for (let p=part.start*8; p<end; p+=8) bottom = Math.min(bottom,v[p+1]);
    for (let p=part.start*8; p<end; p+=8) {
        if (v[p+1] > bottom+.001) continue;
        left = Math.min(left,v[p]);
        right = Math.max(right,v[p]);
    }
    return [left,right,bottom];
}

function verifyFit(id, pose) {
    // Compare the fully fitted buffers by part. The loader may relocate a
    // fitted mesh after a different part gains or loses vertices.
    const isHair = /^(bang_(tip_)?[0-6]|centre_bang_tip|rear_side_hair_(left|right)|back_lock_[0-4]|(chen|alice)_bang_((tip_|point_)?[0-6]|centre_point)|alice_hair_(side_swell\d_(left|right)|back_(lock|hem|tip)_\d)|chen_(ragged_side_(left|right)\d|back_(lock|point|point_tip)_\d)|patchouli_(soft_fringe_\d_\d+_\d|fringe_soft_sheen_\d|(long_back_hem|back_lock)_\d))$/;
    const source = read('yukkuri/'+id,live);
    const finish = read(id+'-finish');
    const base = read('yukkuri_presentation/placement_fit',live).models[id];
    const mount = read('yukkuri/badge_mounts',live).variants[id];
    const prefixes = id==='marisa_tsumuri'?['shell_']:read('yukkuri_presentation/living',live).variants[familyOf(id)].accessory_prefixes;
    const original = new RuntimePose(source,1,null,base);
    const accessories = [];
    try {
        const a = original.model, b = pose.model;
        assert.deepEqual(a.bones,b.bones);
        assert.deepEqual(a.parts.map(p=>p.name),b.parts.map(p=>p.name));
        for (let i=0; i<a.parts.length; i++) {
            const l = a.parts[i], r = b.parts[i];
            if (/^(alice_|chen_)?bang_(tip_|point_)?\d$/.test(l.name)) {
                const stock = cut(a,l), draft = cut(b,r);
                const tol = id==='marisa' ? .025 : familyOf(id)==='myon' && l.name.includes('point') ? .15 : .04;
                assert.ok(Math.abs(stock[2]-draft[2])<.025 &&
                    (!l.name.includes('tip_') && !l.name.includes('point_') && id!=='marisa'
                        || stock.every((v,j)=>Math.abs(v-draft[j])<tol)),
                    l.name+' stock '+stock+' vs draft '+draft);
            }
            if (/^chen_(side_|tuft_|ragged_side_|crown_tuft_)/.test(l.name)) {
                for (let j=r.start; j<r.start+r.count; j++)
                    assert(Math.abs(b.vertices[j*8])<=7.37,l.name+' lateral ridge');
                if (!finish[l.name]) continue;
            }
            if (/^(house_(hair_|bang_|temple_)|bean_(bang_|hair_cap))/.test(l.name) ||
                /^reimu_(deibu|wasa)/.test(id) && /^(back_hair|rear_side_hair_|hair_deibu_|forehead_root_|wasa_(scalp_|crown_|fringe_|rear_))/.test(l.name)) {
                for(let k=r.start;k<r.start+r.count;k++) {
                    const [lo,hi,t]=b.weights[k];
                    assert(b.bones[lo].name.startsWith('soft_head_slice_') &&
                           b.bones[hi].name.startsWith('soft_head_slice_') && t>=0 && t<=1,l.name);
                }
                continue;
            }
            if (isHair.test(l.name) && !finish[l.name]) continue;
            if (finish[l.name]) {
                assert(!/^(face_|rounded_|peni_|mamu_|chen_tail_)/.test(l.name));
                if (finish[l.name]==='translated') {
                    // BadgeDraw uses the same three vertices and barycentric
                    // weights. Permit only a uniform vertical translation.
                    assert.equal(l.name,mount.part);
                    assert.equal(l.name,'bow_outer_1');
                    assert.equal(l.count,r.count);
                    const dy=b.vertices[r.start*8+1]-a.vertices[l.start*8+1];
                    assert(dy<0 && dy>-.7);
                    for (let k=0;k<l.count;k++) {
                        for (let j=0;j<3;j++) assert(Math.abs(b.vertices[(r.start+k)*8+j]-
                            a.vertices[(l.start+k)*8+j]-(j===1?dy:0))<2e-6,l.name);
                        assert.deepEqual(a.weights[l.start+k],b.weights[r.start+k]);
                    }
                } else if (finish[l.name]==='surface') {
                    assert.equal(l.count,r.count,l.name);
                    for (let k=0;k<l.count;k++) {
                        // Raw inputs pass through the fit loader's float32 storage.
                        for (let j=0;j<3;j++) assert(Math.abs(a.vertices[(l.start+k)*8+j]-b.vertices[(r.start+k)*8+j])<2e-6,l.name);
                    }
                    for (let k=0;k<l.count;k++) assert(a.weights[l.start+k].every((w,j)=>Math.abs(w-b.weights[r.start+k][j])<1e-6),l.name);
                } else {
                    assert.notEqual(l.name,mount.part);
                    for (let k=0;k<r.count;k++) {
                        const w = a.weights[l.start+(l.count===r.count?k:0)];
                        assert(w.every((v,j)=>Math.abs(v-b.weights[r.start+k][j])<1e-6),l.name);
                    }
                }
            } else {
                assert.equal(l.count,r.count,l.name);
                assert.deepEqual(a.vertices.slice(l.start*8,(l.start+l.count)*8),
                                 b.vertices.slice(r.start*8,(r.start+r.count)*8),l.name);
                assert.deepEqual(a.weights.slice(l.start,l.start+l.count),
                                 b.weights.slice(r.start,r.start+r.count),l.name);
            }
            if (prefixes.some(p=>l.name.startsWith(p))) accessories.push(l.name);
            if (l.name===mount.part) {
                assert.equal(l.start,r.start);
                assert(mount.triangle>=r.start && mount.triangle+2<r.start+r.count);
            }
        }
        assert(accessories.includes(mount.part));
        if (id==='marisa_kotatsu') {
            // All the fabric and the badge share the same rigid hat bone.
            // Reserve the entire badge square in model units in front of the sash.
            const [x,y,z]=mount.rest_point, half=8*mount.diameter;
            for (const p of b.parts.filter(p=>accessories.includes(p.name) && p.name!==mount.part)) {
                for(let i=p.start*8;i<(p.start+p.count)*8;i+=24) {
                    const v=b.vertices;
                    if (Math.min(v[i+2],v[i+10],v[i+18])>=z) continue;
                    const outside=(j,centre)=>Math.max(v[j],v[j+8],v[j+16])<centre-half ||
                        Math.min(v[j],v[j+8],v[j+16])>centre+half;
                    assert(outside(i,x) || outside(i+1,y),p.name+' overlaps badge');
                }
            }
        }
        console.log(id,accessories.length,'accessory slots, mount and untouched parts verified');
    } finally {
        original.dispose();
    }
}

// Centre overlap alone misses a daylight gap at either temple. Track the
// same four points on the hair through deformation, and cast a vertical
// ray through the closed, posed lining at each point.
function hatContact(model,cap) {
    const lining=model.parts.filter(p=>p.name.startsWith('chen_hat_scallop_'));
    assert.equal(lining.length,9);
    const probes=[];
    const rest=model.vertices;
    for (const x of [-4,4]) for (const z of [-2.7,2.7]) {
        let best=Infinity,index;
        for (let i=cap.start*8;i<(cap.start+cap.count)*8;i+=8) {
            const d=(rest[i]-x)**2+(rest[i+1]-10.1)**2+(rest[i+2]-z)**2;
            if (d<best) { best=d; index=i; }
        }
        assert(best<.25);
        probes.push(index);
    }
    return v=>probes.map(index=>{
        const x=v[index], y=v[index+1], z=v[index+2];
        let hits=0;
        for (const {start,count} of lining) for (let i=start*8;i<(start+count)*8;i+=24) {
            const ax=v[i], az=v[i+2], bx=v[i+8]-ax, bz=v[i+10]-az;
            const cx=v[i+16]-ax, cz=v[i+18]-az, det=bx*cz-bz*cx;
            if (Math.abs(det)<1e-9) continue;
            const b=((x-ax)*cz-(z-az)*cx)/det, c=((z-az)*bx-(x-ax)*bz)/det;
            if (b>=0 && c>=0 && b+c<=1 && (1-b-c)*v[i+1]+b*v[i+9]+c*v[i+17]>y) hits++;
        }
        return hits%2;
    });
}

// A ribbon tail alone can touch the nape while the knot hangs in midair.
// Probe the inner corners against the actual posed back of the crown.
function ribbonContact(model) {
    const hair=[], probes=new Map();
    for (const part of model.parts) {
        if (part.name.startsWith('house_hair_')) hair.push(part);
        if (!part.name.startsWith('bow_knot')) continue;
        for (let i=8*part.start;i<8*(part.start+part.count);i+=8) {
            const [x,y,z]=model.vertices.slice(i,i+3);
            if (z<1.3) probes.set([x,y,z].join(','),i);
        }
    }
    assert(probes.size && hair.length);
    return v=>[...probes.values()].some(index=>{
        const x=v[index], y=v[index+1], z=v[index+2];
        for (const {start,count} of hair) for (let i=start*8;i<(start+count)*8;i+=24) {
            const dx=x-v[i],dy=y-v[i+1];
            const bx=v[i+8]-v[i],by=v[i+9]-v[i+1],cx=v[i+16]-v[i],cy=v[i+17]-v[i+1];
            const det=bx*cy-by*cx;
            if (Math.abs(det)<1e-9) continue;
            const b=(dx*cy-dy*cx)/det,c=(dy*bx-dx*by)/det;
            if (b>=0 && c>=0 && b+c<=1 && (1-b-c)*v[i+2]+b*v[i+10]+c*v[i+18]>=z) return true;
        }
        return false;
    });
}

function check(id) {
    const model = read('yukkuri/'+id);
    const names = model.bones.map(b=>b.name);
    const merged = {bone_names:names, clips:{}, expression_patches:{}};
    for (const group of revisions) {
        const entry = group[id];
        if (!entry) continue;
        assert.deepEqual(entry.bone_names,names);
        Object.assign(merged.clips,entry.clips);
        Object.assign(merged.expression_patches,entry.expression_patches);
        if (entry.patch_source) merged.patch_source = entry.patch_source;
    }
    const faceIds = revisions.at(-1)[id].selectable;
    const pose = new RuntimePose(model,1,merged,fit[id]);
    const parts = Object.fromEntries(pose.model.parts.map(p=>[p.name,p]));
    // Keep the fringe attached to the scalp and the tips on each lock.
    const range = (n,fn)=>Array.from({length:n},(_,i)=>fn(i));
    const family = familyOf(id);
    const prefix = family==='chen'?'chen_':'alice_';
    const back = family==='chen'?'chen_back':'alice_hair_back';
    const joints = id.startsWith('house_') ? range(7,i=>['house_bang_'+i+'_*','house_hair_*']) :
        id.endsWith('_bean') ? range(7,i=>['bean_bang_'+i,'bean_hair_cap']) :
        id.endsWith('_sparse') ? [1,3,5].map(i=>['bang_'+i,'rounded_body_surface']) :
        id.startsWith('reimu_wasa') || id==='reimu_deibu' ?
            range(7,i=>['bang_tip_'+i,'bang_'+i,id==='reimu_deibu'?'hair_deibu_pointed_scalp_*':'wasa_scalp_*']) :
        id==='patchouli' ? [
        ...range(5,i=>['patchouli_soft_fringe_'+i+'_*','patchouli_cap']),
        ...range(7,i=>['patchouli_long_back_hem_'+i,'patchouli_back_lock_'+i,'patchouli_back'])
    ] : ['alice','myon','chen'].includes(family) ? [
        ...range(7,i=>[prefix+'bang_point_'+i,prefix+'bang_tip_'+i,prefix+'bang_'+i,
            family==='chen'?'chen_cap':'alice_hair_cap_'+(i<3?'left':'right')]),
        ...range(7,i=>family==='chen' ? [back+'_point_tip_'+i,back+'_point_'+i,back+'_lock_'+i,back]
            : [back+'_tip_'+i,back+'_hem_'+i,back+'_lock_'+i,back+(i<3?'_left':'_right')])
    ] : [
        ...Array.from({length:7},(_,i)=>['bang_tip_'+i,'bang_'+i,'hair_cap']),
        ...Array.from({length:5},(_,i)=>['back_lock_'+i,'back_hair']),
        ['rear_side_hair_left','hair_cap','rear_side_hair_right']
    ];
    if (id.startsWith('house_') || id.endsWith('_bean')) {
        const cap = id.startsWith('house_') ? 'house_hair_*' : 'bean_hair_cap';
        if (family==='marisa') joints.push([cap,'brim_*','hat_*'],['hat_band','bow_left_*','bow_knot','bow_right_*']);
        else joints.push([cap,'bow_tail_*','bow_knot'],['bow_inner_-1','bow_knot','bow_inner_1']);
    }
    const groups = {};
    for (const name of new Set(joints.flat())) {
        groups[name] = name.endsWith('*') ? pose.model.parts.filter(p=>p.name.startsWith(name.slice(0,-1))) : [parts[name]];
        assert(groups[name].length && groups[name].every(Boolean),name);
    }
    let samples = 0;
    const issues = new Set();
    const contact=family==='chen' ? hatContact(pose.model,parts.chen_cap) : null;
    const seated=id==='house_reimu' ? ribbonContact(pose.model) : null;
    function sample(action,time,expression) {
        const data = request({op:'render',id:pose.id,action,time,expression,scale:1,vertexFormat:'float32le'});
        const buf = Buffer.from(data.vertices,'base64');
        const v = new Float32Array(buf.buffer,buf.byteOffset,buf.length/4);
        assert.equal(v.length,pose.model.vertices.length);
        if (seated && !seated(v)) issues.add(action+' ribbon contact');
        if (contact) {
            const held=contact(v);
            if (!held.every(Boolean)) issues.add([action,'hat contact',held.join('')].join(' '));
        }
        for (let i=0;i<v.length;i++) if (!Number.isFinite(v[i])) {
            throw Error([id,action,time,expression,i].join(' ')+' non-finite');
        }
        // Coarse rejection of visible gaps: adjacent shells must overlap
        // or touch on all three projected axes even during a stretch.
        for (const chain of joints) for (let axis=0;axis<3;axis++) {
            let previous;
            for (const name of chain) {
                let low=Infinity,high=-Infinity;
                for (const {start,count} of groups[name]) for (let i=start*8+axis; i<(start+count)*8; i+=8) {
                    low=Math.min(low,v[i]);
                    high=Math.max(high,v[i]);
                }
                if (previous && Math.max(previous.low-high,low-previous.high)>1e-4) {
                    issues.add([action,previous.name,name,'axis',axis,'gap',
                        Math.max(previous.low-high,low-previous.high).toFixed(4)].join(' '));
                }
                previous={name,low,high};
            }
        }
        samples++;
    }
    try {
        verifyFit(id,pose);
        if (!process.argv.includes('--quick')) for (const [action,clip] of Object.entries(pose.clips)) {
            const times = new Set([0,.25,.5,.75,1].map(f=>f*clip.duration));
            for (const [a,b,face] of clip.expression_spans || []) {
                assert(faceIds.includes(face),action+' '+face);
                times.add((a+b)/2);
            }
            for (const time of [...times].sort((a,b)=>a-b)) sample(action,time,pose.expressionFor(action,time));
        }
        for (const face of process.argv.includes('--quick')?['neutral']:faceIds) sample('idle',0,face);
        console.log(id,{clips:Object.keys(pose.clips).length,faces:faceIds.length,samples,
            patches:Object.keys(pose.model.expression_patches).length,parts:pose.model.parts.length});
        if (issues.size) {
            console.error('Hair separation', [...issues]);
            process.exitCode = 1;
        } else if (process.argv.includes('--studio')) {
            // Blender needs the fitted geometry, not the unmodified base mesh.
            const {parts,vertices,weights,bones} = pose.model;
            const model={parts,vertices,weights,bones};
            if (variants && id==='marisa') {
                const {fit}=request({op:'prop',mesh:'aquatic_basin_hat',form:'aquatic_marisa'});
                const accessories=read('yukkuri_presentation/living').variants[id].accessory_prefixes;
                pose.wornHat={scale:fit.scale,anchor:fit.anchor,accessories};
                pose.frame('idle',0);
                assert(pose.hatRows);
                model.hatRows=pose.hatRows;
                model.parts=parts.filter(p=>!accessories.some(a=>p.name.startsWith(a)));
            }
            fs.writeFileSync(path.join(root,id+'-studio.json'), JSON.stringify(model));
        }
    } finally {
        pose.dispose();
    }
}

const models = variants ? read('variant-ids') : ['reimu','alice','myon','chen','patchouli','marisa'];
const start=process.argv.indexOf('--batch');
const selected=start<0?models:process.argv.slice(start+1);
for (const id of only?[only]:selected) {
    assert(only || models.includes(id));
    check(id);
}
