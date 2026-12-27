#!/usr/bin/env python3
"""Fit the stem to the number of young it carries: length per count and where each fruit hangs.

The stem keeps its reference arc (standards/yukkuri-v1/components/common/stem.json, from Hakkei U)
and is scaled per brood size. For each count the shortest stem is chosen on which every ripe
fruit (at the size standard's full fruit size, docs/FEATURES.md) hangs:

- clear in front of the mother, so it drops straight to the ground without touching her face,
  hat or ears (the mother's runtime model, in the column the fruit falls through). At rest a fruit
  hangs plumb: its hanging anchor (crown top when none is registered) lies directly below its socket;
- apart from the other fruit front to back: no fruit's mesh cuts into its neighbour's, neither on the stalk at rest nor on the
  ripe one that hangs down under their weight (recipe.json `drop`, family/StemDrop), and the hanging fruit read as separate;
- hung directly below each socket on a vertical pedicel; the current recipe has zero horizontal reach,
  so spacing and maternal clearance must come from the sockets and main stalk instead of sideways twigs;
- above the ground.

The longest, for five, is less than half of what it was before (user 12-27: 「最大的长度，也就是演示中的这个长度的一半」): the
fruit hang as close as they can, out to near the tip, and the more there are the smaller they are born
(profiles/growth.json `max_scale_by_count`).

Every stem-bearing mother and every child kind is checked, at the shortest individual variation (brood.variation). The
sockets lie along the outer part of the arc: the farthest near the tip, the nearest as far out as the mother asks and never
past the Hakkei near socket, the others evenly between them, seen on the ground between the stalk at rest and the hanging one.
Fruit are measured at the largest a fruit of this brood can be. The mother clearance measures her silhouette only where the
fruit hangs (her own height band), so a fruit that hangs over her hat brim is not mistaken for one inside her face; it may not
reach into her. The stalk itself must stay out of every hanging fruit's real mesh (ribbons and hat crowns included).

Writes count_length_scale to recipe.json, and socket_layouts and capacity_scale (the old preview's
copy of the lengths) to the stem component; then run scripts/export_family_assets.py.

  python fit_stem.py [--check]
"""
from pathlib import Path
import argparse, json, math
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
RECIPE = HERE/'recipe.json'
STEM = ROOT/'standards/yukkuri-v1/components/common/stem.json'
GROWTH = ROOT/'standards/yukkuri-v1/profiles/growth.json'
MODELS = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri'
MOTHERS = ['reimu', 'marisa', 'chen', 'alice', 'patchouli', 'remilia', 'flandre']
SPACING = ['reimu', 'marisa']  # the young measured for spacing; tails and wings of other kinds are soft
FIT = {'mother_clear': 0.0, 'fruit_cut': 0.06, 'stalk_clear': 0.0, 'ground_clear': 1.0, 'variation_min': 0.93, 'min_length': 0.6,
       'far_socket': [-1.46, 1.93]}


_MODELS = {}


def bounds(ident):
    """A runtime model's vertex positions (model units), read once."""
    if ident not in _MODELS:
        _MODELS[ident] = np.array(json.loads((MODELS/f'{ident}.json').read_text(encoding='utf-8'))['vertices']).reshape(-1, 8)[:, :3]
    return _MODELS[ident]


class Stem:
    def __init__(self, recipe, stem):
        self.r, self.s = recipe, stem
        line = np.array(stem['centerline'], float)
        seg = np.linalg.norm(np.diff(line, axis=0), axis=1); self.u = np.r_[0, np.cumsum(seg)]/seg.sum(); self.line = line

    def at(self, u):
        """Reference (z, y) on the centerline at arc fraction u."""
        return np.array([np.interp(u, self.u, self.line[:, k]) for k in (0, 1)])

    def fraction(self, zy):
        """Arc fraction of the centerline point nearest a reference point."""
        uu = np.linspace(0, 1, 2001); pts = np.array([self.at(u) for u in uu])
        return float(uu[np.argmin(np.linalg.norm(pts-np.array(zy), axis=1))])

    def point(self, zy, length, mother):
        """FamilyGeometry.point at mother scale 1, model units."""
        var = self.r['variants'][mother]; units = self.s['reference_units_to_model']
        rise = (zy[1]-self.s['reference_origin'][1])*units*length
        depth = var.get('depth_clearance', self.s['depth_clearance']); route = var.get('clearance_rise', .3*units)
        clearance = depth*min(1, max(0, rise/route))
        root = var['root']
        return np.array([root[0], root[1]+rise, root[2]+zy[0]*units*length-clearance])


def largest(count):
    """The largest a fruit of so many on one stem is born (GrowthSize.largestBirth)."""
    return json.loads(GROWTH.read_text(encoding='utf-8'))['birth']['stem']['max_scale_by_count'][count-1]


_POINTS = {}


def points(kind):
    """The corners of the child's idle mesh, model units at size 1."""
    if kind not in _POINTS:
        import stem_growth
        _POINTS[kind] = np.unique(np.asarray(stem_growth.triangles(kind)).reshape(-1, 3).round(3), axis=0)
    return _POINTS[kind]


def fruit_boxes(recipe, size):
    """Per child kind: (front z, back z, height) of the hanging fruit relative to its base, its crown offset and hanging anchor."""
    out = {}
    for kind in MOTHERS:
        V = bounds(kind); var = recipe['variants'][kind]
        out[kind] = dict(size=size, front=float(V[:, 2].min())*size, back=float(V[:, 2].max())*size, height=float(V[:, 1].max())*size,
                         half=float(np.abs(V[:, 0]).max())*size, crown=var.get('hang_clearance_height', var['crown_height'])*size,
                         anchor=[v*size for v in var.get('hanging_anchor', [0, 0, 0])])
    return out


_FRONT = {}


def mother_front(mother, x0, x1, y0, y1):
    """The mother's foremost point where a fruit hangs: her vertices inside the fruit's own column (x0..x1) and height
    band (y0..y1), model units. A fruit above her body meets only what reaches that height (hair or hat), never her face;
    an empty band falls back to the whole column."""
    key = (mother, round(x0, 3), round(x1, 3), round(y0, 2), round(y1, 2))
    if key not in _FRONT:
        V = bounds(mother)
        col = V[(V[:, 0] >= x0) & (V[:, 0] <= x1) & (V[:, 1] >= y0) & (V[:, 1] <= y1)]
        if not len(col): col = V[(V[:, 0] >= x0) & (V[:, 0] <= x1)]
        _FRONT[key] = float(col[:, 2].min()) if len(col) else float(V[:, 2].min())
    return _FRONT[key]


def hang_offset(recipe, count, index):
    """FamilyGeometry.hangOffset at mother scale 1, model units: where a pedicel's plumb tip hangs from."""
    if count < 2:
        return [0, 0, -recipe['pedicel_reach']]
    side = recipe['pedicel_side']*(1 if (count-1-index) % 2 == 0 else -1)
    return [side*recipe['pedicel_reach'], 0, -(1-recipe['pedicel_side']**2)**.5*recipe['pedicel_reach']]


_SOLIDS = {}


def solid(kind):
    """The child's idle runtime mesh as an inside test (stem_growth.Solid), model units at size 1."""
    if kind not in _SOLIDS:
        import stem_growth  # its geometry imports this module, so load it only when fitting
        _SOLIDS[kind] = stem_growth.Solid(stem_growth.triangles(kind))
    return _SOLIDS[kind]


def heavy(stem, length, mother):
    """The stalk when its fruit are ripe (StemLine.heavy): how far along it each point is (shares), at rest and hanging down."""
    import stem_growth
    share = np.linspace(0, 1, 121); line = np.array([stem.point(stem.at(u), length, mother) for u in share])
    along = np.r_[0, np.cumsum(np.linalg.norm(np.diff(line, axis=0), axis=1))]
    hangs = stem_growth.wilt(line[0], line-line[0], along, along[-1], np.zeros(len(line)), math.radians(stem.r['drop']['bend']), math.radians(80))
    return share, line, hangs


def bases(stem, fruit, sockets):
    """Where the feet of a fruit are that hangs from each of these sockets, all of one kind."""
    pend = stem.s['pendant_length_reference']*stem.s['reference_units_to_model']; out = []
    for index, sk in enumerate(sockets):  # the pedicel tip hangs plumb: the anchor sits right under its hang point
        reach = hang_offset(stem.r, len(sockets), index)
        out.append(np.array([sk[0]+reach[0]-fruit['anchor'][0], sk[1]-pend-fruit['crown'], sk[2]+reach[2]-fruit['anchor'][2]]))
    return out


def clear(stem, fruits, length, layout, mothers, spacing_kinds):
    """Whether fruit at these reference sockets (far to near) hang clear of every mother, the ground and the stalk; the worst margins."""
    worst = dict(mother=9e9, ground=9e9, stalk=-9e9)
    for mother in mothers:
        sockets = [stem.point(zy, length, mother) for zy in layout]
        for f in fruits.values():
            for base in bases(stem, f, sockets):
                front_z = mother_front(mother, base[0]-f['half'], base[0]+f['half'], base[1], base[1]+f['height'])
                worst['mother'] = min(worst['mother'], front_z-(base[2]+f['back']))
                worst['ground'] = min(worst['ground'], base[1])
        # The stalk itself (densely sampled) stays out of every hanging fruit's real mesh, ribbons and hat crowns included.
        arc = np.array([stem.point(stem.at(u), length, mother) for u in np.linspace(0, 1, 160)])
        for kind in spacing_kinds:
            f = fruits[kind]
            for base in bases(stem, f, sockets):
                worst['stalk'] = max(worst['stalk'], float(solid(kind).depth((arc-base)/f['size']).max())*f['size'])
    return worst['mother'] >= FIT['mother_clear'] and worst['ground'] >= FIT['ground_clear'] and worst['stalk'] <= FIT['stalk_clear'], worst


def cuts(stem, fruits, length, layout, mother, spacing_kinds):
    """How deep neighbouring fruit of any two kinds cut into one another, on the stalk at rest and on the ripe one."""
    share, line, hangs = heavy(stem, length, mother); at = [stem.fraction(zy) for zy in layout]; worst = 0.
    for pose in (line, hangs):
        sockets = np.array([[np.interp(u, share, pose[:, k]) for k in range(3)] for u in at])
        put = {kind: bases(stem, fruits[kind], sockets) for kind in spacing_kinds}
        for i in range(len(at)-1):
            for a in spacing_kinds:
                for b in spacing_kinds:
                    size, apart = fruits[a]['size'], put[b][i+1]-put[a][i]
                    worst = max(worst, float(solid(b).depth(points(a)-apart/size).max())*size, float(solid(a).depth(points(b)+apart/size).max())*size)
                    if worst > FIT['fruit_cut']: return worst
    return worst


def on_arc(stem, z_ref):
    """The centerline point whose reference z is z_ref (the arc runs steadily forward)."""
    uu = np.linspace(0, 1, 4001); pts = np.array([stem.at(u) for u in uu])
    i = int(np.argmin(np.abs(pts[:, 0]-z_ref))); return pts[i]


def layouts(stem, length, count, mother):
    """The ways to spread so many sockets between the farthest and a nearest one: evenly as they hang at rest, when ripe, or between."""
    far = FIT['far_socket'][0]
    if count == 1:
        yield [on_arc(stem, far)]
        return
    share, line, hangs = heavy(stem, length, mother); spots = [on_arc(stem, z) for z in np.linspace(far, stem.s['reference_sockets'][2][0], 60)]
    at = np.array([stem.fraction(zy) for zy in spots])
    for near in range(len(spots)-1, count, -2):
        for ripe in (.5, 0, 1):
            z = np.interp(at, share, (1-ripe)*line[:, 2]+ripe*hangs[:, 2])
            yield [on_arc(stem, np.interp(v, z[:near+1], [zy[0] for zy in spots[:near+1]])) for v in np.linspace(z[0], z[near], count)]


def solve(stem, fruits, count, mothers, spacing_kinds, least):
    """The shortest stem, no shorter than `least`, on which count fruit hang clear of the mother and of each other."""
    for length in np.arange(least, 4.0, .02):
        L = length*FIT['variation_min']
        for layout in layouts(stem, L, count, mothers[0]):
            ok, worst = clear(stem, fruits, L, layout, mothers, spacing_kinds)
            if not ok: continue
            worst['cut'] = cuts(stem, fruits, L, layout, mothers[0], spacing_kinds)
            if worst['cut'] <= FIT['fruit_cut']: return round(float(length), 2), layout, worst
    raise SystemExit(f'no stem fits {count} fruit')


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('--check', action='store_true'); args = ap.parse_args()
    recipe = json.loads(RECIPE.read_text(encoding='utf-8')); stem_json = json.loads(STEM.read_text(encoding='utf-8'))
    stem = Stem(recipe, stem_json)
    lengths, layouts = [], {}
    for count in range(1, 6):
        length, layout, worst = solve(stem, fruit_boxes(recipe, largest(count)), count, MOTHERS, SPACING, lengths[-1] if lengths else FIT['min_length'])
        lengths.append(length); layouts[str(count)] = [[round(float(v), 4) for v in zy] for zy in layout]
        print(count, 'length', length, 'sockets', layouts[str(count)], {k: round(v, 2) for k, v in worst.items()})
    new_recipe = dict(recipe, count_length_scale=lengths)
    recipe_text = RECIPE.read_text(encoding='utf-8')  # keep each source's own layout: replace only the fitted entries
    i = recipe_text.index('  "count_length_scale": ['); j = recipe_text.index('  ],', i)+4
    recipe_text = recipe_text[:i]+'  "count_length_scale": [\n'+',\n'.join(f'    {v}' for v in lengths)+'\n  ],'+recipe_text[j:]
    assert json.loads(recipe_text)['count_length_scale'] == lengths
    text = STEM.read_text(encoding='utf-8')
    i = text.index('  "socket_layouts": {'); j = text.index('  },', i)+4
    rows = ',\n'.join(f'    "{k}": [' + ', '.join(f'[{z}, {y}]' for z, y in v) + ']' for k, v in layouts.items())
    text = text[:i]+'  "socket_layouts": {\n'+rows+'\n  },'+text[j:]
    i = text.index('  "capacity_scale": {'); j = text.index('},', i)+2
    text = text[:i]+'  "capacity_scale": {'+', '.join(f'"{k+1}": {v}' for k, v in enumerate(lengths))+'},'+text[j:]
    assert json.loads(text)['socket_layouts'] == layouts
    texts = {RECIPE: recipe_text, STEM: text}
    for path, text in texts.items():
        if args.check: assert path.read_text(encoding='utf-8') == text, f'stale {path}'
        else: path.write_text(text, encoding='utf-8', newline=chr(10))
    print('stem fit', 'checked' if args.check else 'written', lengths)


if __name__ == '__main__':
    main()
