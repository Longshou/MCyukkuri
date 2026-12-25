"""Draft: what a parent does with its newborn in the first care, both bodies together (user 2026-12-26: one cannot tell the acts apart).

Every take is a handful of numbers in takes.py: the parent's and the child's body keys and how near the parent's face is to the
child. The parent's reach is not authored: at every sample it is solved so that its skin touches the child as posed then
(`near` 1) or stays short of it (`near` 0 is standing upright on its own feet), so contact holds through every stroke and
neither body enters the other. The clips are written as ordinary lore rows (height, pitch, yaw, roll, reach and sway keys)
and compiled by the lore author, so a chosen take moves into lore/recipe.json as data.

    <py> standards/yukkuri-library/drafts/care-acts/author.py            # clips and scenes into .local/drafts/care-acts/
    <py> scripts/preview.py video <topic> --scene .local/drafts/care-acts/scenes.json ...
"""
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import hashlib, json, math, os, runpy, sys
os.environ.setdefault('OPENBLAS_NUM_THREADS', '1')   # the takes are built side by side, each on one core
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
OUT = ROOT/'.local/drafts/care-acts'
sys.path.insert(0, str(ROOT/'scripts'))
sys.path.insert(1, str(HERE.parents[1]/'motions/variants/lore'))
import placement_fit, aquatic_tools, check_presentation
LORE = runpy.run_path(str(HERE.parents[1]/'motions/variants/lore/author.py'))
CONTACT = runpy.run_path(str(HERE.parents[1]/'motions/variants/contact-safe/author.py'))
RECIPE = json.loads((HERE.parents[1]/'motions/variants/lore/recipe.json').read_text(encoding='utf-8'))
CONTACT_RECIPE = json.loads((HERE.parents[1]/'motions/variants/contact-safe/recipe.json').read_text(encoding='utf-8'))
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
euler, keyed = LORE['TOOLS']['euler'], LORE['keyed']
WORKERS = 4         # takes built at once; the user plays on this computer
STEP = .04          # seconds between solved samples, the lore grid
NEWBORN = .15       # scale of a newborn against its parent (family.json growth.birth.live: 0.10-0.19)
WIDTH = 12.8        # model units of a standard body, for the stand below
STAND = WIDTH*(1+NEWBORN)*.5+.05*16  # 8.16, ContactStand.feeding: the distance of the two middles in every care contact
MOUTH = [0, 2.0034, -5.215]   # living.json, both representative parents
CHILD_TILT = ('a newborn a seventh as large as the tongue that pushes it is tipped by it like a ball; the parent stays within the 12 degree budget')


class Body:
    """One runtime model: its fitted mesh, its floor and the points of it that meet another body."""
    def __init__(self, ident):
        self.model = placement_fit.fitted(ASSETS/'yukkuri'/f'{ident}.json', placement_fit.load())
        self.root = next(i for i, b in enumerate(self.model['bones']) if b['name'] == 'root')
        self.pivot = np.array(self.model['bones'][self.root]['pivot'], float)
        self.support = CONTACT['support_points'](self.model); self.floor = float(self.support[:, 1].min())
        self.height = LORE['height_of'](self.model)
        raw = np.array(self.model['vertices'], float).reshape(-1, 8)[:, :3]
        def points(pick):
            rows = [raw[p['start']:p['start']+p['count']] for p in self.model['parts'] if not p.get('anatomy') and pick(p['name'])]
            return np.concatenate(rows)
        self.skin = np.unique(points(lambda n: 'body_surface' in n), axis=0)
        # Everything of the young that a face can meet: skin, hair, ornament; not the flat face cards.
        self.shell = np.unique(points(lambda n: not n.startswith(('face_', 'puff_'))).round(1), axis=0)
        tri = points(lambda n: 'body_surface' in n).reshape(-1, 3, 3)
        n = np.cross(tri[:, 1]-tri[:, 0], tri[:, 2]-tri[:, 0]); length = np.linalg.norm(n, axis=1); n = n[length > 1e-9]/length[length > 1e-9, None]
        n = np.unique(n.round(1), axis=0); n = np.concatenate([n, -n]); n = n[np.linalg.norm(n, axis=1) > .1]; n /= np.linalg.norm(n, axis=1)[:, None]
        self.planes = n, (n@self.skin.T).max(1)      # the skin's convex hull as half spaces

    def ground(self, scale, rot):
        row = euler(rot)[1]*scale
        return float(self.floor-((self.support-self.pivot)@row+self.pivot[1]).min())

    def place(self, points, pose, shift=(0, 0)):
        """Rest points under a root pose (scale, rotation, lift) landed on the floor."""
        s, r, lift = pose
        return ((points-self.pivot)*s)@euler(r).T+self.pivot+[shift[0], self.ground(s, r)+lift, shift[1]]

    def reach(self, points, pose, side, press):
        """How far this body moves toward -Z until its skin lies `press` deep on the first of the points."""
        s, r, lift = pose
        turn = euler(r)/s
        back = (points-self.pivot-[side, self.ground(s, r)+lift, 0])@turn+self.pivot
        n, d = self.planes
        slack, gain = d-back@n.T, -(np.array([0, 0, 1.])@turn)@n.T   # of each half space, and what a unit of the move adds to it
        come = gain > 1e-9
        first = ((press-slack[:, come])/gain[come]).max(1)
        kept = (slack[:, ~come]+np.maximum(first, 0)[:, None]*gain[~come]).min(1) >= press
        return float(np.clip(first[kept].min(initial=math.inf), 0, STAND))

    def inside(self, points, pose, shift=(0, 0)):
        """How deep each point lies in the posed skin (model units, negative outside)."""
        s, r, lift = pose
        back = ((points-self.pivot-[shift[0], self.ground(s, r)+lift, shift[1]])@euler(r))/s+self.pivot
        n, d = self.planes
        return (d-back@n.T).min(1)


def braid_touch(name, parent, kid, act, turned, clip):
    """Contact of the drawn braid with the young: both as the compiled clip and the young's row pose them, the braid's vertices against the
    young's skin."""
    names = {b['name']: i for i, b in enumerate(parent.model['bones'])}
    tracks = [dict(tr, bone=names[tr['bone']]) for tr in clip['tracks']]
    braid = [i for p in parent.model['parts'] if p['name'].startswith('braid_lock_') for i in range(p['start'], p['start']+p['count'])]
    child, touch, deep = act['child'], [], (-math.inf, 0.)
    for t, _ in dense(lambda t: 0, act['parent']['duration']):
        P = LORE['BRAID_KEYS']['posed'](parent.model, aquatic_tools.palette(parent.model, tracks, t), braid)-[0, 0, -STAND]
        if turned: P = P*[-1, 1, -1]
        pose, shift = row_pose(child, min(t, child['duration']), kid.height)
        depth = float(kid.inside(P/NEWBORN, pose, shift).max()*NEWBORN)
        if depth > -.15: touch.append(t)
        deep = max(deep, (depth, t))
    spans = []
    for t in touch:
        if spans and t-spans[-1][1] < STEP*1.5: spans[-1][1] = t
        else: spans.append([t, t])
    print(f'{name}: braid on the young '+', '.join(f'{a:.2f}-{b:.2f}' for a, b in spans)+f'; deepest {deep[0]:+.3f} model units at {deep[1]:.2f}s', flush=True)


BODIES = {}
def body(ident):
    if ident not in BODIES: BODIES[ident] = Body(ident)
    return BODIES[ident]


def row_pose(row, t, height):
    """The root pose of a lore height_keys row, as its evaluator gives it."""
    s, r, lift, shift = LORE['height_keys'](None, t, row, height)
    return (np.array(s), r, lift), shift


def dense(value, duration):
    """Keys on the sample grid, so the eased evaluator runs through exactly these values."""
    n = math.ceil(duration/STEP)
    return [[round(duration*i/n, 6), value(duration*i/n)] for i in range(n+1)]


def child_points(kid, row, t, turned):
    """The young's shell at time t in the parent's model units, `turned` when it faces the parent."""
    pose, shift = row_pose(row, t, kid.height)
    P = kid.place(kid.shell, pose, shift)*NEWBORN
    if turned: P = P*[-1, 1, -1]
    return P+[0, 0, -STAND]


def solve(parent, kid, act, turned):
    """The reach (and with `aim` the sway that keeps the mouth before the young however she is turned) that keeps the parent's skin on the young (`near` 1, `press` model units of give) or off it."""
    row, child = act['parent'], act['child']; d = row['duration']; reach, sway = [], []
    for t, _ in dense(lambda t: 0, d):
        pose, shift = row_pose(row, t, parent.height)
        near = keyed(t, act['near'])
        if act['aim']:
            mouth = parent.place(np.array([MOUTH]), pose)[0]
            shift = [shift[0]-mouth[0]*near*act['aim'], shift[1]]
        P = child_points(kid, child, min(t, child['duration']), turned)
        lo = parent.reach(P, pose, shift[0], keyed(t, act['press']))
        reach.append([round(t, 6), round(near*lo/parent.height+keyed(t, act['step']), 6)]); sway.append([round(t, 6), round(shift[0]/parent.height, 6)])
    return dict(reach_keys=reach, sway_keys=sway)


def lore_row(row, **extra):
    return dict({'label': row.get('label', ''), 'loop': False, 'requires': ['all'], 'faces': row['faces']}, **{k: v for k, v in row.items() if k not in ('label', 'faces')}, **extra)


def compiled(ident, rows):
    """The rows through the lore compiler and its braid and hair follow, bones by name as the draft clips of the preview take them."""
    b = body(ident); cfg = dict(RECIPE, clips=rows)
    clips = LORE['compile_clips'](b.model, cfg, b.root, b.ground, b.height, recipe=cfg)
    follow = [n for n, r in rows.items() if 'braid_keys' not in r and 'display' not in r]
    clips = CONTACT['follow_and_chain'](b.model, dict(CONTACT_RECIPE, braid_follow=dict(CONTACT_RECIPE['braid_follow'], actions=follow)), clips, set())
    names = [x['name'] for x in b.model['bones']]
    for clip in clips.values():
        for track in clip['tracks']: track['bone'] = names[track['bone']]
    return clips


def braid_rows(parent, row, keys):
    """Marisa's braid keys, given where the young stands, in her own body frame (lore `braid_frame: body`): what the tip holds
    stays in its place while she moves above it, so two keys with the same target are joined by keys on the way."""
    full, chain = [], LORE['BRAID_KEYS']['Chain'](parent.model)
    # braid_keys.py blends a rest key into the true rest over the span after it only: a long wait before a short start would drift.
    # The wait is cut into even spans no longer than the one that follows.
    if keys[0][1] == keys[1][1] == 'rest':
        n = max(1, round((keys[1][0]-keys[0][0])/(keys[2][0]-keys[1][0])))
        keys = [[keys[0][0]+(keys[1][0]-keys[0][0])*i/n, 'rest', 'stop'] for i in range(n)]+list(keys[1:])
    for a, b in zip(keys, keys[1:]+[None]):
        full.append(a)
        if b and a[1] != 'rest' and a[1] == b[1]:
            n = max(1, round((b[0]-a[0])/.12)); full += [[a[0]+(b[0]-a[0])*i/n, a[1]] for i in range(1, n)]
    out = []
    for t, spec, *flags in full:
        if spec != 'rest':
            pose, shift = row_pose(row, t, parent.height); (s, r, lift), R = pose, euler(pose[1])
            tip = ((np.array(spec['tip'], float)-parent.pivot-[shift[0], parent.ground(s, r)+lift, shift[1]])@R)/s+parent.pivot
            spec = dict(tip=tip.round(4).tolist(), **{k: ((np.array(spec[k], float)@R)/s).round(4).tolist() for k in ('root', 'arrive')},
                        tip_curl=spec.get('tip_curl', [0, 0, 0]))
            away = float(np.linalg.norm(tip-chain.rest[0]))
            if away > .985*chain.seg.sum(): raise ValueError(f'braid target at {t:.2f}s is {away:.2f} away, the braid is {chain.seg.sum():.2f} long')
        out.append([round(t, 4), spec, *flags])
    return out


def report(name, parent, kid, act, turned, solved):
    """Contact and overlap of a take: how long the skins touch, and the worst depth of each body in the other."""
    row = dict(act['parent'], **solved); touch = 0; deep = 0.; tilt = (0., 0.)
    for t, _ in solved['reach_keys']:
        pose, shift = row_pose(row, t, parent.height)
        depth = parent.inside(child_points(kid, act['child'], min(t, act['child']['duration']), turned), pose, shift).max()
        touch += depth > -.05; deep = max(deep, depth); tilt = max(tilt, (abs(pose[1][0])+abs(pose[1][2]), t))
    print(f'{name}: touching {touch*STEP:.2f}s of {row["duration"]:.2f}s, deepest {deep:.3f} model units, parent tilt {tilt[0]:.1f} deg at {tilt[1]:.2f}s', flush=True)
    if deep > .3 or tilt[0] > 12.05: raise ValueError(f'{name}: overlap {deep:.2f} or tilt {tilt[0]:.1f}')


def kept_clip(ident, clip, row):
    """The compiled clip; an unchanged row keeps it from the last run, the braid gates take a minute each."""
    kept = OUT/'kept'/(hashlib.sha256(json.dumps([ident, clip, row], sort_keys=True).encode()).hexdigest()[:20]+'.json')
    if not kept.is_file():
        kept.parent.mkdir(parents=True, exist_ok=True)
        kept.write_text(json.dumps(compiled(ident, {clip: row})[clip]), encoding='utf-8')
    return json.loads(kept.read_text(encoding='utf-8'))


def take(name):
    """One act solved, measured and compiled: [model, clip, row, compiled clip] of the parent and of the young."""
    act = runpy.run_path(str(HERE/'takes.py'))['ACTS'][name]
    parent, kid = body(act['model']), body(act.get('kid', 'reimu'))
    turned = act['face_to_face']
    solved = solve(parent, kid, act, turned)
    report(name, parent, kid, act, turned, solved)
    row = dict(act['parent'], **solved)
    if 'braid' in row: row.update(braid_keys=braid_rows(parent, row, row.pop('braid')), braid_frame='body')
    rows = [(act['model'], name+'_parent', lore_row(row)),
            (act.get('kid', 'reimu'), name+'_child', lore_row(act['child'], tilt_max=70, tilt_why=CHILD_TILT))]
    for _, clip, own in rows:
        bad = check_presentation.findings(check_presentation.Timeline('clip', clip, own['duration'], False, [list(s) for s in own['faces']]))
        if bad: raise ValueError(f'{clip}: faces {bad}')
    out = [(ident, clip, row, kept_clip(ident, clip, row)) for ident, clip, row in rows]
    if 'braid' in act['parent']: braid_touch(name, parent, kid, act, turned, out[0][3])
    return out


def build(only=None):
    takes = runpy.run_path(str(HERE/'takes.py'))
    clips, rows, failed = {}, {'reimu': {}, 'marisa': {}}, []
    with ProcessPoolExecutor(WORKERS) as pool:
        jobs = {name: pool.submit(take, name) for name in takes['ACTS'] if not only or name in only}
        for name, job in jobs.items():
            try:
                for ident, clip, row, value in job.result(): rows[ident][clip] = row; clips.setdefault(clip, {})[ident] = value
            except ValueError as error: failed.append(f'{name}: {error}')
    if failed: raise SystemExit('\n'.join(failed))
    if only: return print('kept', *only)
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT/'clips.json').write_text(json.dumps(clips, ensure_ascii=False), encoding='utf-8')
    (OUT/'rows.json').write_text(json.dumps(rows, ensure_ascii=False, indent=1), encoding='utf-8')
    (OUT/'scenes.json').write_text(json.dumps(dict(clips='clips.json', sections=takes['sections'](OUT)), ensure_ascii=False, indent=1), encoding='utf-8')
    print('wrote', OUT.relative_to(ROOT).as_posix(), len(clips), 'clips', flush=True)


if __name__ == '__main__':
    build(set(sys.argv[1:]) or None)
