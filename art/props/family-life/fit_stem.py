#!/usr/bin/env python3
"""Fit the stalk to the number of children it carries: for each number the places on which they all hang free and apart.

The shape and the length are drawn by hand (standards/yukkuri-v1/components/common/stem.json `shape`, built by stalk.py); this script
chooses where along the stalk the children hang and how far to the side, as far apart as it goes (user 12-28: not crowded together,
uneven), and makes the stalk longer only where they would not hang free, so that every ripe child (at its largest,
profiles/growth.json `max_scale_by_count`)

- hangs in front of the mother, so that it drops straight to the ground: no part of it over any part of her below it;
- is not cut by another one, neither on the stalk at rest nor on the ripe one that hangs down under their weight (recipe.json `drop`);
- is not touched by the stalk itself;
- stays above the ground.

Every mother that bears on a stalk is checked, at the shortest individual variation (brood.variation).
Writes `stalks` into stem.json and `count_length_scale` (each length as a share of the longest) into recipe.json; then run
scripts/export_family_assets.py.

  python fit_stem.py [--check]
"""
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import argparse, json, math
import numpy as np
import stalk

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
RECIPE = HERE/'recipe.json'
STEM = ROOT/'standards/yukkuri-v1/components/common/stem.json'
GROWTH = ROOT/'standards/yukkuri-v1/profiles/growth.json'
MOTHERS = ['reimu', 'marisa', 'chen', 'alice', 'patchouli', 'remilia', 'flandre']
SPACING = ['reimu', 'marisa']  # the young measured for spacing; tails and wings of other kinds are soft
FIT = {'cut': 0.06, 'mother': 0.1, 'stalk': 0.15, 'variation_min': 0.93, 'step': 0.3, 'near': [0.66, 0.58, 0.5, 0.42, 0.34, 0.28], 'last': [0.14, 0.2, 0.26, 0.32], 'reach': [0.9, 1.05, 1.2]}


class Stem:
    """One stalk in the mother's frame (FamilyGeometry at her size 1, model units)."""
    def __init__(self, recipe, stem):
        self.r, self.s = recipe, stem

    def place(self, points, mother, variance=1.0):
        var = self.r['variants'][mother]
        P = np.asarray(points, float)*variance
        out = np.clip(P[:, 1]/var['clearance_rise'], 0, 1)*var['depth_clearance']
        return P-np.c_[0*out, 0*out, out]+var['root']

    def hang(self, count, index, sides, reach):
        """FamilyGeometry.hangOffset: from the knot to above the child's crown."""
        if not sides[index]:
            return np.zeros(3)
        ahead = self.s['pedicel']['forward']
        return np.array([sides[index]*(1-ahead**2)**.5, 0, -ahead])*reach[index]


def largest(count):
    """The largest a child of so many on one stalk is born (GrowthSize.largestOnStem)."""
    return json.loads(GROWTH.read_text(encoding='utf-8'))['birth']['stem']['max_scale_by_count'][count-1]


_SOLIDS, _POINTS, _FRONT = {}, {}, {}


def solid(kind):
    import stem_growth  # its geometry imports this module, so load it only when fitting
    if kind not in _SOLIDS:
        _SOLIDS[kind] = stem_growth.Solid(stem_growth.triangles(kind))
        _POINTS[kind] = np.unique(np.asarray(stem_growth.triangles(kind)).reshape(-1, 3).round(3), axis=0)
    return _SOLIDS[kind]


def within(kind, at, size):
    """How deep the deepest of these points (relative to a child's feet) lies in it. A column of the mesh with a seam reads as filled
    where nothing is, so a point counts only when the places around it are inside as well."""
    body, at = solid(kind), at/size
    at = at[(np.abs(at[:, 0]) < 11) & (np.abs(at[:, 2]) < 9) & (at[:, 1] > 0) & (at[:, 1] < 22)]
    if not len(at):
        return 0.0
    deep = body.depth(at)
    at, deep = at[deep > 0], deep[deep > 0]
    if not len(at):
        return 0.0
    around = sum((body.depth(at+np.array(d)*2*body.STEP) > 0).astype(int) for d in ((1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1)))
    return float(np.where(around >= 3, deep, 0).max())*size


def points(kind):
    solid(kind)
    return _POINTS[kind]


def front(mother, x0, x1, top):
    """Her foremost point (Z) between x0 and x1 below this height: what a falling child would meet."""
    key = (mother, round(x0, 1), round(x1, 1), round(top, 1))
    if key not in _FRONT:
        V = points(mother)
        V = V[(V[:, 0] >= x0) & (V[:, 0] <= x1) & (V[:, 1] <= top)]
        _FRONT[key] = float(V[:, 2].min()) if len(V) else 0.0
    return _FRONT[key]


def hanging(recipe, kind, size):
    var = recipe['variants'][kind]
    anchor = np.array(var.get('hanging_anchor', [0, var['crown_height'], 0]), float)*size
    return anchor, var.get('hang_clearance_height', var['crown_height'])*size


def ripe(line, recipe):
    """The stalk hanging down under its ripe children (StemLine.heavy)."""
    import stem_growth
    along = np.r_[0, np.cumsum(np.linalg.norm(np.diff(line, axis=0), axis=1))]
    return stem_growth.wilt(line[0], line-line[0], along, along[-1], np.zeros(len(line)), math.radians(recipe['drop']['bend']), math.radians(80))


def bases(stem, made, line, reach, kind, size):
    anchor, crown = hanging(stem.r, kind, size)
    return np.array([line[k]+stem.hang(len(made['sockets']), i, made['side'], reach)-[anchor[0], made['drop'][i]+crown, anchor[2]]
                     for i, k in enumerate(made['sockets'])])


def fits(stem, made, reach, size):
    """The worst of each measure, or None as soon as one is too bad."""
    variance = FIT['variation_min']
    poses = [stem.place(made['points'], 'reimu', variance)]
    poses.append(ripe(poses[0], stem.r))
    worst = dict(cut=0.0, stalk=0.0, mother=0.0, ground=9e9)
    count = len(made['sockets'])
    for mother in MOTHERS:
        line = stem.place(made['points'], mother, variance)
        for kind in SPACING:
            V = points(kind)*size
            for b in bases(stem, made, ripe(line, stem.r), reach, kind, size):
                inside = b[2]+V[:, 2].max()-front(mother, b[0]+V[:, 0].min(), b[0]+V[:, 0].max(), b[1]+V[:, 1].max())
                worst['mother'] = max(worst['mother'], float(inside)); worst['ground'] = min(worst['ground'], float(b[1]))
                if worst['mother'] > FIT['mother'] or worst['ground'] < 1:
                    return None
    for line in poses:
        put = {kind: bases(stem, made, line, reach, kind, size) for kind in SPACING}
        dense = np.concatenate([np.linspace(line[k], line[k+1], 6) for k in range(len(line)-1)])
        for kind in SPACING:
            for b in put[kind]:
                worst['stalk'] = max(worst['stalk'], within(kind, dense-b, size))
        if worst['stalk'] > FIT['stalk']:  # the folded tip of a small Marisa's hat may lean against it
            return None
        for i in range(count):
            for j in range(i+1, count):
                for a in SPACING:
                    for b in SPACING:
                        apart = put[b][j]-put[a][i]
                        if np.abs(apart).max() > 24*size:
                            continue
                        worst['cut'] = max(worst['cut'], within(b, points(a)*size-apart, size),
                                           within(a, points(b)*size+apart, size))
                        if worst['cut'] > FIT['cut']:
                            return None
    return worst


def apart(stem, made, reach, size):
    """How far the two nearest children hang from one another (Reimu), at rest or ripe, also as seen from the front and from the side."""
    line = stem.place(made['points'], 'reimu', 1); least = 9e9
    for pose in (line, ripe(line, stem.r)):
        b = bases(stem, made, pose, reach, 'reimu', size)
        for i in range(len(b)):
            for j in range(i+1, len(b)):
                x, y, z = np.abs(b[i]-b[j])
                least = min(least, math.hypot(x, y, z)+math.hypot(x, y)+math.hypot(z, y))
    return least


def solve(count):
    stem = Stem(json.loads(RECIPE.read_text(encoding='utf-8')), json.loads(STEM.read_text(encoding='utf-8'))); size = largest(count)
    uneven = stem.s['shape']['uneven']['reach']
    for length in np.arange(stem.s['shape']['length'][count-1], 16, FIT['step']):
        tries = []
        for wide in FIT['reach'] if count > 1 else [0]:
            reach = [round(wide*size*8*u, 3) for u in uneven[:count]]
            for near, last in [(n, v) for n in FIT['near'] for v in FIT['last'] if n <= 1-v-.08*(count-2)] if count > 1 else [(1, 0)]:
                made = stalk.build(stem.s, count, length, near, last)
                tries.append((apart(stem, made, reach, size) if count > 1 else 0, near, last, reach, made))
        for gap, near, last, reach, made in sorted(tries, key=lambda t: -t[0]):  # the widest first
            worst = fits(stem, made, reach, size)
            if worst:
                return round(float(length), 2), near, last, reach, made, dict(worst, apart=gap/size)
    raise SystemExit(f'no stalk fits {count} children')


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('--check', action='store_true'); args = ap.parse_args()
    lengths, rows = [], []
    n3 = lambda v: '['+', '.join(f'{x:g}' for x in v)+']'
    with ProcessPoolExecutor(5) as pool:
        found = list(pool.map(solve, range(1, 6)))
    for count, (length, near, last, reach, made, worst) in enumerate(found, 1):
        lengths.append(length)
        rows.append(f'    "{count}": {{"length": {length}, "near": {near}, "last": {last}, "reach": {json.dumps(reach)}, "drop": {json.dumps(made["drop"])}, "sockets": {json.dumps(made["sockets"])}, "side": {json.dumps(made["side"])},\n'
                    f'      "points": [{", ".join(n3(p) for p in made["points"].round(3)+0.0)}],\n      "radius": {n3(made["radius"].round(3))}}}')
        print(count, 'length', length, 'from', near, 'last', last, 'reach', reach, {k: round(v, 2) for k, v in worst.items()})
    share = [round(v/max(lengths), 3) for v in lengths]
    texts = {}
    text = RECIPE.read_text(encoding='utf-8')  # keep each source's own layout: replace only the fitted entries
    i = text.index('  "count_length_scale": ['); j = text.index('],', i)+2
    texts[RECIPE] = text[:i]+'  "count_length_scale": '+json.dumps(share)+','+text[j:]
    text = STEM.read_text(encoding='utf-8')
    i = text.index('  "stalks": {'); j = text.index('  "reference": {', i)
    texts[STEM] = text[:i]+'  "stalks": {\n'+',\n'.join(rows)+'\n  },\n'+text[j:]
    for path, text in texts.items():
        json.loads(text)
        if args.check: assert path.read_text(encoding='utf-8') == text, f'stale {path}'
        else: path.write_text(text, encoding='utf-8', newline=chr(10))
    print('stem fit', 'checked' if args.check else 'written', lengths)


if __name__ == '__main__':
    main()
