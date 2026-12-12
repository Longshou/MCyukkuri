/* Run after author.py. Check the staged models without changing a runtime resource. */
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {RuntimePose} = require('../../../../preview/review/pose.js');
const {request} = require('../../../../scripts/pose_client.cjs');
const root = path.resolve(__dirname, '../../../../.local/tmp/bonnet-study/src/main/resources/assets/mcyukkuri');
const read = name => JSON.parse(fs.readFileSync(path.join(root, name+'.json'), 'utf8'));
const layer = name => read('yukkuri_presentation/'+name).models;
const fit = layer('placement_fit');
const revisions = ['motion_corrections','house_ecology','toilet_contact','face_library'].map(layer);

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
    // Only check attachments inside the accessory. Some actions deliberately
    // remove the entire hat, so its distance from the head is not a defect.
    const joints = id === 'reimu'
        ? [-1,1].flatMap(side=>[
            ['bow_knot',...['inner','middle','outer','hem','edge'].map(s=>'bow_'+s+'_'+side)],
            ['bow_knot',...['top','mid','end','hem'].map(s=>'bow_tail_'+s+'_'+side)],
            ...['bottom',0,1,2,3,'top'].map(j=>['bow_edge_'+side,'bow_frill_'+j+'_'+side])
          ])
        : [['brim_center','hat_base','hat_taper_1','hat_taper_2','hat_taper_3','hat_tip_bend','hat_tip','hat_tip_end'],
           ['brim_center','brim_sides','brim_front','brim_back','brim_center'],
           ['hat_base','hat_band','bow_knot'],
           ['bow_left_outer','bow_left_inner','bow_knot','bow_right_inner','bow_right_outer'],
           ['bow_left_tail','bow_knot','bow_right_tail']];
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
            console.error('Accessory separation', [...issues]);
            process.exitCode = 1;
        }
    } finally {
        pose.dispose();
    }
}

for (const id of ['reimu','marisa']) check(id);
