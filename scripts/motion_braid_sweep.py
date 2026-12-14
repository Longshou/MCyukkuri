#!/usr/bin/env python3
"""Write the captain-relative Marisa braid sweep (born from the paddle/drift clips) read by motor.geom.BraidSweep.

Usage:
    <py> scripts/motion_braid_sweep.py          # regenerate src/main/resources/data/mcyukkuri/braid_sweep.json
    <py> scripts/motion_braid_sweep.py --check  # exit 1 when the committed sweep differs or is stale
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / 'src/main/resources/assets/mcyukkuri/yukkuri/marisa.json'
MOTIONS = ROOT / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'
FIT = ROOT / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json'
OUT = ROOT / 'src/main/resources/data/mcyukkuri/braid_sweep.json'
MODEL = 'marisa'
CLIPS = ('boat_drift', 'boat_paddle', 'boat_paddle_braid')
TICKS = 20
CHAIN = ['hand_right'] + [f'hand_right_braid_{k}' for k in range(1, 6)] + ['hand_right_tip']


def _mul(a, b):
    return [sum(a[i * 4 + k] * b[k * 4 + j] for k in range(4)) for i in range(4) for j in range(4)]


def _trans(x, y, z):
    return [1.0, 0.0, 0.0, x, 0.0, 1.0, 0.0, y, 0.0, 0.0, 1.0, z, 0.0, 0.0, 0.0, 1.0]


def _rot(axis, degrees):
    a = math.radians(degrees)
    c, s = math.cos(a), math.sin(a)
    if axis == 'x':
        return [1.0, 0.0, 0.0, 0.0, 0.0, c, -s, 0.0, 0.0, s, c, 0.0, 0.0, 0.0, 0.0, 1.0]
    if axis == 'y':
        return [c, 0.0, s, 0.0, 0.0, 1.0, 0.0, 0.0, -s, 0.0, c, 0.0, 0.0, 0.0, 0.0, 1.0]
    return [c, -s, 0.0, 0.0, s, c, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0]


def _scale(x, y, z):
    return [x, 0.0, 0.0, 0.0, 0.0, y, 0.0, 0.0, 0.0, 0.0, z, 0.0, 0.0, 0.0, 0.0, 1.0]


def _apply(m, p):
    x, y, z = p
    return (m[0] * x + m[1] * y + m[2] * z + m[3],
            m[4] * x + m[5] * y + m[6] * z + m[7],
            m[8] * x + m[9] * y + m[10] * z + m[11])


def _local(bone, v):
    px, py, pz = bone['pivot']
    m = _trans(px + v[0], py + v[1], pz + v[2])
    m = _mul(m, _rot('z', v[5]))
    m = _mul(m, _rot('y', v[4]))
    m = _mul(m, _rot('x', v[3]))
    m = _mul(m, _scale(v[6], v[7], v[8]))
    return _mul(m, _trans(-px, -py, -pz))


def _sample_clip(clip, time, default):
    pose = {i: list(default[i]) for i in range(len(default))}
    for track in clip['tracks']:
        off = {'position': 0, 'rotation': 3, 'scale': 6}[track['channel']]
        keys = track['keys']
        lo, hi = 0, len(keys) - 1
        while hi - lo > 1:
            mid = (lo + hi) // 2
            if keys[mid][0] <= time:
                lo = mid
            else:
                hi = mid
        a, b = keys[lo], keys[min(lo + 1, len(keys) - 1)]
        q = 0.0 if b[0] == a[0] else max(0.0, min(1.0, (time - a[0]) / (b[0] - a[0])))
        target = pose[track['bone']]
        for i in range(len(a) - 1):
            target[off + i] = a[i + 1] + (b[i + 1] - a[i + 1]) * q
    return pose


def _world(bones, pose):
    out = []
    for i, bone in enumerate(bones):
        m = _local(bone, pose[i])
        out.append(m if bone['parent'] < 0 else _mul(out[bone['parent']], m))
    return out


def _segment_dist(p, a, b):
    ax, ay, az = a
    bx, by, bz = b
    px, py, pz = p
    dx, dy, dz = bx - ax, by - ay, bz - az
    length = dx * dx + dy * dy + dz * dz
    t = 0.0 if length == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy + (pz - az) * dz) / length))
    return math.dist(p, (ax + t * dx, ay + t * dy, az + t * dz))


def build():
    base = json.loads(BASE.read_text(encoding='utf-8'))
    motions = json.loads(MOTIONS.read_text(encoding='utf-8'))['models'][MODEL]
    fit = json.loads(FIT.read_text(encoding='utf-8'))['models'][MODEL]
    bones = [dict(b) for b in base['bones']]
    for moved in fit.get('bone_pivots', []):
        index = moved['index']
        assert bones[index]['name'] == moved['name'], 'placement fit bone mismatch'
        bones[index]['pivot'] = moved['pivot']
    clips = {**base['clips'], **motions['clips']}
    names = [b['name'] for b in bones]
    chain = [names.index(name) for name in CHAIN]

    default = [[0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0] for _ in bones]
    for track in clips['idle']['tracks']:
        off = {'position': 0, 'rotation': 3, 'scale': 6}[track['channel']]
        for i in range(len(track['keys'][0]) - 1):
            default[track['bone']][off + i] = track['keys'][0][i + 1]

    poses = []
    radius = 0.0
    mesh_bones = set(chain)
    weights = base['weights']
    vertices = base['vertices']
    braid_parts = [p for p in base['parts'] if p['name'].startswith('braid_lock')]
    for clip_name in CLIPS:
        clip = clips[clip_name]
        duration = clip['duration']
        for step in range(int(round(duration * TICKS))):
            time = step / TICKS % duration
            pose = _sample_clip(clip, time, default)
            world = _world(bones, pose)
            points = [_apply(world[bi], bones[bi]['pivot']) for bi in chain]
            poses.append([round(coord, 4) for point in points for coord in point])
            for part in braid_parts:
                for vi in range(part['start'], part['start'] + part['count']):
                    a, b, w = weights[vi]
                    rest = vertices[vi * 8:vi * 8 + 3]
                    point = _apply(world[a], rest)
                    if w > 0:
                        other = _apply(world[b], rest)
                        point = tuple(point[k] + (other[k] - point[k]) * w for k in range(3))
                    if a not in mesh_bones and b not in mesh_bones:
                        continue
                    nearest = min(_segment_dist(point, p, q) for p, q in zip(points, points[1:]))
                    radius = max(radius, nearest)
    return {
        'format': 1,
        'model': MODEL,
        'sources': ['yukkuri/marisa.json', 'yukkuri_presentation/motion_corrections.json',
                    'yukkuri_presentation/placement_fit.json'],
        'clips': list(CLIPS),
        'ticks': TICKS,
        'joints': len(CHAIN),
        'radius': math.ceil(radius * 100) / 100,
        'poses': poses,
    }


def text(data):
    return json.dumps(data, ensure_ascii=True, separators=(',', ':')) + '\n'


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--check', action='store_true')
    args = ap.parse_args()
    output = text(build())
    if args.check:
        if not OUT.exists() or OUT.read_text(encoding='utf-8') != output:
            print(f'{OUT.relative_to(ROOT).as_posix()}: stale; run scripts/motion_braid_sweep.py')
            return 1
        print(f'{OUT.relative_to(ROOT).as_posix()}: up to date')
        return 0
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(output, encoding='utf-8', newline='\n')
    print(f'wrote {OUT.relative_to(ROOT).as_posix()}')
    return 0


if __name__ == '__main__':
    sys.exit(main())
