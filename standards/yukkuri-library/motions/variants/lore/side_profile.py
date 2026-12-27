"""Side reach of every fitted runtime model through the rain huddle and snuggle clips.

For each model the clip rain_huddle_right is posed over its whole loop (the game's composition: idle at 0 under the clip, the
fitted mesh, two-bone weights) and the farthest point of its surface toward +X (the body's right) is kept per cell of height and
depth (model units, front -Z to back +Z): every triangle is sampled at under half a cell, so a wide flat face such as a hat brim
fills every cell it spans, not only the cells of its corners; rain_huddle_left gives the reach toward -X. Hair, hat, braid and bow count; the anatomy and face
decals do not. The server adds two such reaches cell by cell (motor/geom/SideProfile) to stand two bodies side by side, the
second a little in front or behind when that lets their bows and hair pass each other: at the nestle they just meet and nothing
passes through. The nuzzle (snuggle, for a partner of any size) is the bare skin's alone, in finer height cells: two turned
to each other meet cheek to cheek, a small one lower than a big one, and the clips keep hats and hair aside.
The embrace (kin_hug, the parent's side, and kin_nestle, the young's) is taken over its hold alone, without the limb that goes round
the young, and lies EMBRACE_GIVE deeper on each body: the two press into each other there instead of only touching.
The press (sumo_shove) is the reach toward the front while two push each other face to face, per cell of height and of the way
across: `right` counts across from the body's left to its right, `left` the other way round, so the `right` of the one added to the
`left` of the other facing it gives the distance at which hair, hat and skin just meet, PRESS_GIVE deeper on each. Only the wide
flat brims do not count: pose/BrimTip lifts them off the other.
Called after a weather, base-motions, comfort or sumo export; writes yukkuri_presentation/side_profile.json.
"""
from functools import cache as once
from pathlib import Path
import hashlib, json, runpy, sys
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
sys.path.insert(0, str(ROOT/'scripts'))
from motion_compile_cache import map_models, shared_cache
BAND = 1.          # model units per cell, in height and in depth
SNUGGLE_HEIGHT_BAND = .25  # model units; the front corner of a cheek is upright for a few units only
EMBRACE_HEIGHT_BAND = .5  # model units; a small young's hat meets the parent's cheek within one unit
EMBRACE_GIVE = .6  # model units each soft cheek gives in the embrace (project design)
PRESS_HEIGHT_BAND = .5  # model units
PRESS_GIVE = .2  # model units each head gives where it is pressed: hair and cheek are soft (project design)
PRESS = 'sumo_shove'
LIMBS = ('hand_left', 'hand_right', 'predator_wing_left', 'predator_wing_right')  # the side locks, the braid and the wings
SAMPLE = .05       # seconds between posed samples of the loop
HOLD_SAMPLE = .2   # the same over the embrace's hold, where the two only breathe
GRID = 64          # cells of the working grid in height and depth (the depth centred on 0)
SKIP = ('face_', 'puff_', 'mamu', 'peni')
STEP = BAND*.4     # surface sample spacing (model units), under half a cell; poses stretch the rest mesh only a little


def surface(V, keep):
    """Sample points on the kept triangles of the rest mesh as (triangle vertex indices, barycentric weights) groups: a
    triangle is split n ways along its edges, n from its longest rest edge, so the posed samples lie under STEP apart."""
    tris = keep.reshape(-1, 3)
    E = V[tris]
    longest = np.max(np.linalg.norm(E - np.roll(E, 1, axis=1), axis=2), axis=1)
    n = np.maximum(1, np.ceil(longest/STEP).astype(int))
    groups = []
    for k in np.unique(n):
        w = np.array([(i, j, k-i-j) for i in range(k+1) for j in range(k+1-i)], float)/k
        groups.append((tris[n == k], w))
    return groups


def limb_vertices(model):
    """The vertices carried by the side locks, the braid and the wings (LIMBS and every bone under them)."""
    on = set()
    for i, bone in enumerate(model['bones']):  # parents come before their children
        if bone['name'] in LIMBS or bone['parent'] in on: on.add(i)
    return {i for i, w in enumerate(model['weights']) if int(w[0]) in on}


def clip_of(action, side): return action if action == PRESS else action+side


def reach_of(body, action, height_band, hold, give):
    """One model's cells per side as [height, depth, reach] over the whole clip, or (`hold`, seconds) over that part of
    it without the limbs, `give` less. The nuzzle's are those of the bare skin. The press reaches toward the front, its cells lie
    across, and it is taken without the brims."""
    keep = np.concatenate([np.arange(p['start'], p['start']+p['count']) for p in body.m['parts']
                           if not p.get('anatomy') and not p['name'].startswith(SKIP) and (action != 'snuggle' or 'body_surface' in p['name'])
                           and not (action == PRESS and p['name'].startswith('brim_'))])
    if hold and action != PRESS:
        limb = limb_vertices(body.m)
        keep = np.array([t for t in keep.reshape(-1, 3) if not limb.intersection(t)]).ravel()
    groups = surface(body.V, keep)
    out = {}
    for side, sign in (('right', 1), ('left', -1)):
        clip = clip_of(action, '_'+side)
        grid = np.full((int(GRID / height_band), GRID), -np.inf)   # [height][depth + GRID/2]
        start, end = hold or (0, body.raw[clip]['duration'])
        step = HOLD_SAMPLE if hold and action != PRESS else SAMPLE
        for i in range(int(round((end-start)/step))+1):
            posed = body.posed(body.palette([(body.clips[clip], start+i*step)]))
            P = np.concatenate([np.einsum('kc,tcd->tkd', w, posed[t]).reshape(-1, 3) for t, w in groups])
            along, reach = (P[:, 0]*sign, -P[:, 2]) if action == PRESS else (P[:, 2], P[:, 0]*sign)
            ys, zs = np.floor(P[:, 1]/height_band).astype(int), np.floor(along/BAND).astype(int)+GRID//2
            np.maximum.at(grid, (np.clip(ys, 0, grid.shape[0]-1), zs), reach)
        out[side] = [[int(y), int(z)-GRID//2, float(grid[y, z])-give] for y, z in zip(*np.nonzero(np.isfinite(grid)))]
    return out


@once
def carry_preview():
    """The preview's bodies and clips, loaded once in each process."""
    return runpy.run_path(str(HERE/'carry_hold_preview.py'))


def model_reach(ident, scope, specs):
    """One model in a worker process: its reach for every spec it has the clips of, and its cache."""
    carry = carry_preview()
    revision = carry['MOTION'][ident]
    path = ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json'
    cache = shared_cache(ROOT, scope)
    # Only the clips posed here, their bones by name, so another clip's edit costs nothing.
    clips = {clip_of(action, side): dict(clip, tracks=[dict(t, bone=revision['bone_names'][t['bone']]) for t in clip['tracks']])
             for action, *_ in specs for side in ('_right', '_left')
             if (clip := revision['clips'].get(clip_of(action, side))) is not None}
    inputs = [hashlib.sha256(path.read_bytes()).hexdigest(), carry['FITS'].get(ident), clips, specs]
    def build():
        body = carry['Body'](ident)
        return [reach_of(body, *spec) if clip_of(spec[0], '_right') in revision['clips'] else None for spec in specs]
    return cache.memo('side-profile', ident, inputs, build), cache


def profiles(reaches, index, height_band):
    """Reach grids per model and side for the spec at `index`, on the depth origin they share."""
    found = {ident: reach[index] for ident, reach in reaches.items() if reach[index] is not None}
    z0 = min([0, *(z for sides in found.values() for cells in sides.values() for _, z, _ in cells)])
    models = {}
    for ident, sides in found.items():
        for side, rows_of in sides.items():
            cells = {(y, z): value for y, z, value in rows_of}
            rows, cols = max(y for y, _ in cells)+1, max(z for _, z in cells)-z0+1
            models.setdefault(ident, {})[side] = [[round(max(0., cells.get((y, z+z0), 0.)), 2) for z in range(cols)] for y in range(rows)]
    return models, z0*BAND


def build():
    recipe = json.loads((HERE/'recipe.json').read_text(encoding='utf-8'))
    hold = [recipe['clips']['kin_hug_right']['markers'][k] for k in ('hold', 'release')]
    pressed = [recipe['clips'][PRESS]['markers'][k] for k in ('impact', 'give')]
    specs = [['rain_huddle', BAND, None, 0.], ['snuggle', SNUGGLE_HEIGHT_BAND, None, 0.],
             ['kin_hug', EMBRACE_HEIGHT_BAND, hold, EMBRACE_GIVE], ['kin_nestle', EMBRACE_HEIGHT_BAND, hold, EMBRACE_GIVE],
             [PRESS, PRESS_HEIGHT_BAND, pressed, PRESS_GIVE]]
    scope = {path.name: hashlib.sha256(path.read_bytes()).hexdigest() for path in
             (Path(__file__), HERE/'carry_hold_preview.py', ROOT/'scripts/placement_fit.py',
              ROOT/'scripts/runtime_model_fingerprint.py')}
    carry = carry_preview()
    reaches = dict(map_models(model_reach, {ident: (ident, scope, specs) for ident in sorted(carry['MOTION'])}))
    huddle, huddle_z0 = profiles(reaches, 0, BAND)
    snuggle, snuggle_z0 = profiles(reaches, 1, SNUGGLE_HEIGHT_BAND)
    embrace = {}
    for part, index in (('parent', 2), ('young', 3)):
        models, z0 = profiles(reaches, index, EMBRACE_HEIGHT_BAND)
        embrace[part] = {'z0': z0, 'models': models}
    press, press_z0 = profiles(reaches, 4, PRESS_HEIGHT_BAND)
    compact = dict(ensure_ascii=False, separators=(',', ':'))
    header = json.dumps({'format': 1, 'units_per_block': 16, 'band': BAND, 'z0': huddle_z0,
                         'clips': ['rain_huddle_right', 'rain_huddle_left'],
                         'note': 'Farthest reach toward each side (model units from the centre line) per cell [height][depth from z0]. '
                                 'Zero where the pose has no surface.', 'models': huddle}, **compact)
    snuggle_header = json.dumps({'height_band': SNUGGLE_HEIGHT_BAND, 'z0': snuggle_z0}, **compact)
    lines = [json.dumps(name)+':'+json.dumps(model, **compact) for name, model in snuggle.items()]
    embrace_header = json.dumps({'height_band': EMBRACE_HEIGHT_BAND, 'give': EMBRACE_GIVE, 'hold': hold}, **compact)
    parts = [json.dumps(part)+':{"z0":'+json.dumps(data['z0'])+',"models":{\n'
             + ',\n'.join(json.dumps(name)+':'+json.dumps(model, **compact) for name, model in data['models'].items())+'\n}}'
             for part, data in embrace.items()]
    return (header[:-1]+',\n"snuggle":'+snuggle_header[:-1]+',"models":{\n'+',\n'.join(lines)+'\n}},\n"embrace":'
            + embrace_header[:-1]+',\n'+',\n'.join(parts)+'},\n"press":'
            + json.dumps({'height_band': PRESS_HEIGHT_BAND, 'give': PRESS_GIVE, 'z0': press_z0}, **compact)[:-1]+',"models":{\n'
            + ',\n'.join(json.dumps(name)+':'+json.dumps(model, **compact) for name, model in press.items())+'\n}}}\n')


if __name__ == '__main__':
    print(build()[:400])
