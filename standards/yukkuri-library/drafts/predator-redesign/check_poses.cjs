/* Offline draft check. Reuse the preview's actual revision splice, transforms and skinning. */
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const {RuntimePose} = require('../../../../preview/review/pose.js');
const {request} = require('../../../../scripts/pose_client.cjs');

const read = p => JSON.parse(fs.readFileSync(p, 'utf8'));
const assets = path.resolve(__dirname, '../../../../src/main/resources/assets/mcyukkuri');
const library = file => read(path.join(assets, 'yukkuri_presentation', file + '.json'));
const motion = library('motion_corrections').models;
const layers = ['house_ecology', 'toilet_contact'].map(file => library(file).models);
const faces = library('face_library').models;
const living = library('living').variants;
const keys = obj => Object.keys(obj).sort();

// Compare against another standard body independently of the Marisa import.
// Bone and part indices differ by species, so resolve them by name first.
function blush(model) {
    const {parts,bones,vertices,weights,expression_patches} = model;
    return ['face_blush_left','face_blush_right'].map(name => {
        const index = parts.findIndex(p => p.name === name);
        assert(index >= 0, model.id+' missing '+name);
        const {start,count,feature_bone} = parts[index];
        const patches = {};
        for (const [face,edits] of Object.entries(expression_patches)) {
            const patch = edits.find(edit => edit.index === index);
            if (patch) patches[face] = patch.vertices;
        }
        return {
            slot: bones[feature_bone].name,
            mesh: vertices.slice(8*start,8*(start+count)),
            binding: weights.slice(start,start+count).map(([a,b,t]) => [bones[a].name,bones[b].name,t]),
            patches
        };
    });
}

const commonBlush = blush(read(path.join(assets, 'yukkuri', 'reimu.json')));

function checkRig(model, live, revision, isLive) {
    assert.deepEqual(blush(model),commonBlush,model.id+' shared blush');
    const {bones, vertices, parts, weights, id} = model;
    const names = bones.map(b => b.name);
    assert.deepEqual(names, live.bones.map(b => b.name));
    assert.deepEqual(bones.map(b => b.parent), live.bones.map(b => b.parent));
    assert.deepEqual(names, revision.bone_names);
    assert.deepEqual(names, faces[id].bone_names);
    assert.equal(weights.length * 8, vertices.length);
    assert(vertices.every(Number.isFinite));
    assert.equal(new Set(parts.map(p => p.name)).size, parts.length);
    let next = 0;
    for (const part of parts) {
        const {name, start, count} = part;
        assert(start === next && count > 0 && count % 3 === 0, name);
        next += count;
        if (name.startsWith('face_')) assert.equal(names[part.feature_bone], name);
        const side = name.includes('_left') ? 'left' : 'right';
        let required;
        if (living[id].accessory_prefixes.some(p => name.startsWith(p))) required = 'hat';
        if (/^predator_(wing|membrane)_/.test(name)) required = 'predator_wing_' + side;
        if (name.startsWith('predator_crystal_')) {
            required = name.replace('_link_', '_');
            assert.equal(names[bones[names.indexOf(required)].parent], 'predator_wing_' + side);
        }
        for (let j = start; j < next; j++) {
            const [a,b,t] = weights[j];
            assert(bones[a] && bones[b] && t >= 0 && t <= 1, name);
            if (required) assert(names[a] === required && names[b] === required, name);
        }
    }
    assert.equal(next, weights.length);
    const allPatches = isLive
        ? {...model.expression_patches, ...faces[id].expression_patches, ...revision.expression_patches}
        : model.expression_patches;
    assert.deepEqual(keys(allPatches), keys({...live.expression_patches, ...faces[id].expression_patches, ...motion.marisa.expression_patches}));
    for (const [face, patches] of Object.entries(allPatches)) {
        assert(faces[id].selectable.includes(face), face);
        for (const patch of patches) {
            const p = parts[patch.index];
            assert(p.name.startsWith('face_') && patch.vertices.length === p.count * 8, face);
            assert(patch.vertices.every(Number.isFinite), face);
            for (let i = 0; i < patch.vertices.length; i += 8) {
                // Model positions and UVs are rounded to seven decimals at export.
                assert(Math.abs(patch.vertices[i+3] - vertices[p.start*8+i+3]) <= 1e-7, face + ' U');
                assert(Math.abs(patch.vertices[i+4] - vertices[p.start*8+i+4]) <= 1e-7, face + ' V');
            }
        }
    }
}

// Cast a +Z ray from a vertex of one part through another closed mesh.
// Odd crossing parity indicates the surfaces are still in contact.
function inside(v, k, part) {
    const x = v[k], y = v[k+1], z = v[k+2];
    let hits = 0;
    for (let j = part.start*8; j < (part.start+part.count)*8; j += 24) {
        const ax = v[j+8]-v[j], ay = v[j+9]-v[j+1];
        const bx = v[j+16]-v[j], by = v[j+17]-v[j+1];
        const det = ax*by-ay*bx;
        if (!det) continue;
        const dx = x-v[j], dy = y-v[j+1];
        const a = (dx*by-dy*bx)/det, b = (ax*dy-ay*dx)/det;
        if (a >= 0 && b >= 0 && a+b <= 1 && v[j+2]+a*(v[j+10]-v[j+2])+b*(v[j+18]-v[j+2]) > z) hits++;
    }
    return hits%2 === 1;
}

function check(model, isLive) {
    const {id,parts} = model;
    const live = read(path.join(assets, 'yukkuri', id+'.json'));
    const revision = {...motion[id], clips:{...motion[id].clips}};
    if (isLive) {
        revision.expression_patches = {...faces[id].expression_patches, ...motion[id].expression_patches};
    } else {
        // Drafts embed all curved expression patches directly on the model.
        delete revision.expression_patches;
    }
    for (const layer of layers) {
        if (!layer[id]) continue;
        assert.deepEqual(layer[id].bone_names, revision.bone_names);
        Object.assign(revision.clips, layer[id].clips);
    }
    checkRig(model, live, revision, isLive);
    const shoulders = parts.filter(p => /^predator_wing_(ridge|frame)_(left|right)_0$/.test(p.name));
    const rear = parts.filter(p => p.name.startsWith('predator_hair_back_'));
    const wing = parts.filter(p => /^predator_(wing|membrane|crystal)_/.test(p.name));
    const crown = parts.find(p => p.name === 'predator_hair_crown');
    const bangs = parts.filter(p => p.name.startsWith('predator_bang_'));
    assert.equal(bangs.length, 7);
    const hat = parts.filter(p => ['predator_cap_band','predator_cap_brim_base','predator_cap_crown'].includes(p.name));
    assert.equal(hat.length,3);
    assert.equal(shoulders.length, 2);
    const pose = new RuntimePose(model, 1, revision);
    const warnings = new Map();
    let samples = 0;
    function sample(action, time, expression) {
        // Packed transport is the same Java render op as RuntimePose.frame;
        // skip JSON conversion of hundreds of thousands of floats per pose.
        const result = request({op:'render', id:pose.id, action, time, expression, scale:1, vertexFormat:'float32le'});
        const buffer = Buffer.from(result.vertices,'base64');
        const v = new Float32Array(buffer.buffer, buffer.byteOffset, buffer.length/4);
        assert.equal(v.length,model.vertices.length);
        for (let j = 0; j < v.length; j++) if (!Number.isFinite(v[j])) {
            throw Error(id+' '+action+' '+time+' nonfinite at '+j);
        }
        function contact(p, shells) {
            for (let j = (p.start+p.count-1)*8; j >= p.start*8; j -= 8) {
                if (shells.some(shell => inside(v,j,shell))) return;
            }
            const key = action+' no embedded vertex: '+p.name;
            if (!warnings.has(key)) warnings.set(key,time);
        }
        for (const p of shoulders) contact(p, rear);
        for (const p of bangs) contact(p, [crown]);
        contact(crown,hat);
        if (action.startsWith('predator_')) {
            let lowest = Infinity;
            for (const p of wing) for (let j = p.start*8+1; j < (p.start+p.count)*8; j += 8) lowest = Math.min(lowest,v[j]);
            if (lowest < -.01) warnings.set(action+' wing minY='+lowest.toFixed(3),time);
        }
        samples++;
    }
    try {
        assert.deepEqual(keys(pose.clips), keys({...live.clips,...live.behavior_clips,...revision.clips}));
        for (const [action,clip] of Object.entries(pose.clips)) {
            assert(clip.duration > 0,action);
            for (const track of clip.tracks) assert(model.bones[track.bone],action);
            const steps = action.startsWith('predator_') || action === 'rump_dance' ? Math.ceil(20*clip.duration) : 4;
            const times = new Set(Array.from({length:steps+1},(_,i)=>clip.duration*i/steps));
            for (const [a,b,face] of clip.expression_spans || []) {
                assert(faces[id].selectable.includes(face), action+' '+face);
                times.add((a+b)/2);
            }
            for (const time of [...times].sort((a,b)=>a-b)) sample(action,time,pose.expressionFor(action,time));
        }
        for (const face of faces[id].selectable) sample('idle',0,face);
        const patchCount = isLive
            ? keys({...model.expression_patches, ...faces[id].expression_patches, ...motion[id].expression_patches}).length
            : keys(model.expression_patches).length;
        console.log(id, {mode: isLive ? 'live' : 'draft', bones:model.bones.length,clips:keys(pose.clips).length,
            faces:faces[id].selectable.length,patches:patchCount,samples});
        if (warnings.size) {
            for (const [reason,t] of warnings) console.error(id,reason,'at',t.toFixed(3)+'s');
            process.exitCode = 1;
        }
    } finally {
        pose.dispose();
    }
}

const isLive = process.argv.includes('--live');
for (const id of ['remilia','flandre']) {
    const src = isLive ? path.join(assets, 'yukkuri', id+'.json') : path.join(__dirname,'output',id+'.json');
    check(read(src), isLive);
}
