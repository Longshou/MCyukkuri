/* Run after author.py. Check the staged models without changing a runtime resource. */
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {RuntimePose} = require('../../../../preview/review/pose.js');
const {request} = require('../../../../scripts/pose_client.cjs');
const root = path.resolve(__dirname, '../../../../.local/tmp/bonnet-study/src/main/resources/assets/mcyukkuri');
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
    const isHair = /^(bang_(tip_)?[0-6]|centre_bang_tip|rear_side_hair_(left|right)|back_lock_[0-4])$/;
    const source = read('yukkuri/'+id,live);
    const base = read('yukkuri_presentation/placement_fit',live).models[id];
    const mount = read('yukkuri/badge_mounts',live).variants[id];
    const prefixes = read('yukkuri_presentation/living',live).variants[id].accessory_prefixes;
    const original = new RuntimePose(source,1,null,base);
    const accessories = [];
    try {
        const a = original.model, b = pose.model;
        assert.deepEqual(a.bones,b.bones);
        assert.deepEqual(a.parts.map(p=>p.name),b.parts.map(p=>p.name));
        for (let i=0; i<a.parts.length; i++) {
            const l = a.parts[i], r = b.parts[i];
            if (id==='marisa' && l.name.startsWith('bang_')) {
                const stock = cut(a,l), draft = cut(b,r);
                assert.ok(stock.every((v,j)=>Math.abs(v-draft[j])<.025),
                    l.name+' stock '+stock+' vs draft '+draft);
            }
            if (isHair.test(l.name)) continue;
            assert.equal(l.count,r.count,l.name);
            assert.deepEqual(a.vertices.slice(l.start*8,(l.start+l.count)*8),
                             b.vertices.slice(r.start*8,(r.start+r.count)*8),l.name);
            assert.deepEqual(a.weights.slice(l.start,l.start+l.count),
                             b.weights.slice(r.start,r.start+r.count),l.name);
            if (prefixes.some(p=>l.name.startsWith(p))) accessories.push(l.name);
            if (l.name===mount.part) {
                assert.equal(l.start,r.start);
                assert(mount.triangle>=r.start && mount.triangle+2<r.start+r.count);
            }
        }
        assert(accessories.includes(mount.part));
        console.log(id,accessories.length,'original accessory parts, badge mount and non-hair vertices unchanged');
    } finally {
        original.dispose();
    }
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
    const joints = [
        ...Array.from({length:7},(_,i)=>['bang_tip_'+i,'bang_'+i,'hair_cap']),
        ...Array.from({length:5},(_,i)=>['back_lock_'+i,'back_hair']),
        ['rear_side_hair_left','hair_cap','rear_side_hair_right']
    ];
    let samples = 0;
    const issues = new Set();
    function sample(action,time,expression) {
        const data = request({op:'render',id:pose.id,action,time,expression,scale:1,vertexFormat:'float32le'});
        const buf = Buffer.from(data.vertices,'base64');
        const v = new Float32Array(buf.buffer,buf.byteOffset,buf.length/4);
        assert.equal(v.length,pose.model.vertices.length);
        for (let i=0;i<v.length;i++) if (!Number.isFinite(v[i])) {
            throw Error([id,action,time,expression,i].join(' ')+' non-finite');
        }
        // Coarse rejection of visible gaps: adjacent shells must overlap
        // or touch on all three projected axes even during a stretch.
        for (const chain of joints) for (let axis=0;axis<3;axis++) {
            let previous;
            for (const name of chain) {
                const {start,count} = parts[name];
                let low=Infinity,high=-Infinity;
                for (let i=start*8+axis; i<(start+count)*8; i+=8) {
                    low=Math.min(low,v[i]);
                    high=Math.max(high,v[i]);
                }
                if (previous && Math.max(previous.low-high,low-previous.high)>1e-4) {
                    issues.add([action,previous.name,name].join(' '));
                }
                previous={name,low,high};
            }
        }
        samples++;
    }
    try {
        verifyFit(id,pose);
        for (const [action,clip] of Object.entries(pose.clips)) {
            const times = new Set([0,.25,.5,.75,1].map(f=>f*clip.duration));
            for (const [a,b,face] of clip.expression_spans || []) {
                assert(faceIds.includes(face),action+' '+face);
                times.add((a+b)/2);
            }
            for (const time of [...times].sort((a,b)=>a-b)) sample(action,time,pose.expressionFor(action,time));
        }
        for (const face of faceIds) sample('idle',0,face);
        console.log(id,{clips:Object.keys(pose.clips).length,faces:faceIds.length,samples,
            patches:Object.keys(pose.model.expression_patches).length,parts:pose.model.parts.length});
        if (issues.size) {
            console.error('Hair separation', [...issues]);
            process.exitCode = 1;
        } else if (process.argv.includes('--studio')) {
            // Blender needs the fitted geometry, not the unmodified base mesh.
            const {parts,vertices,weights,bones} = pose.model;
            fs.writeFileSync(path.join(root,id+'-studio.json'), JSON.stringify({parts,vertices,weights,bones}));
        }
    } finally {
        pose.dispose();
    }
}

for (const id of ['reimu','marisa']) check(id);
