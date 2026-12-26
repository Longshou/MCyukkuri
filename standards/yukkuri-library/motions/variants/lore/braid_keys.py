"""Marisa's braid laid by authored key poses (braid_brim_lift, braid_brim_lower; project design).

The braid is too short and thick to hook over her own brim (root under the brim, 9.7 units long, ~2.5 thick), so these clips
never ask it to: it curls under a young on the ground beside her braid side, swings it out in an arc that stays outside her
body and hat, rises along the outside of the brim edge and holds the young level with the brim just outside it; the young
steps onto the brim itself (user 2026-11-05). The lowering is its own loop: the tuft curls up close outside her cheek, then
swings out wide and down, so it never retraces the way up (a recipe `mirror` still plays a clip's keys and body backwards).

A key (`braid_keys`: [t, "rest"] or [t, {"tip", "root", "arrive"}], then "stop" and/or "turn") gives the tuft end (the
farthest tuft vertex, where the young sits) and two directions in the model frame at that moment: the braid leaves its root
along `root` and reaches the tip coming from `arrive`. A clip with `braid_frame: "body"` gives its keys in the body's own
rest frame instead (they turn and lean with the root track), for clips whose body turns while the braid works before it. The chain is laid along a cubic Bezier guide through them, every segment
keeping its authored length, the guide's handles scaled until the last joint lands on the tip. Between keys the tip and both
directions follow C1 cubics with Catmull-Rom tangents, zero only at keys marked "stop" (holds, the ends), and the chain is laid
again on every sample, so the braid passes its other keys without stopping, turning back or re-folding.

A key marked "turn" is reached by turning the chain bones from the key before's laid pose to its own instead (shortest arc).
Between the hanging rest and a raised pose the braid has slack the guide can only take up by folding back on itself, and a
chain laid on such a fold kinks and jumps from sample to sample (seen as the braid spinning round as it rises). Off rest the
tuft leads and the root follows (`LEAD`), so the tuft curls up close beside her before the braid lifts; onto rest the root
leads, the same curl played back. A key also marked "swap_lead" swaps the two (root first off rest, tuft first onto rest), for a braid that
reaches out low beside her rather than curling up.

The exported clip carries `tip`: the tuft end per sample from the exported tracks' own forward kinematics, which is where
the game seats the young (family/ParentCarry). `gate` checks every sample: braid against her body skin (beyond its rest
contact) and every hat cuboid, the floor, and the young (a cylinder on the tip, smallest and largest brim size) against body
and hat while it rides, and `continuity` the chain's turn between samples. Run with `--check` for the report on the exported
clips (`continuity` on every Marisa braid_* clip).
"""
from pathlib import Path
import bisect, json, math, sys
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
sys.path.insert(0, str(HERE.parent/'contact-safe'))
import braid_chain

RECIPE = json.loads((HERE/'recipe.json').read_text(encoding='utf-8'))

TOUCH = .1  # model units a surface may be pressed in between the drawn meshes (resting contact)
YOUNG = ((.7, .53), (1.7, 1.28))  # radius and height (model units) of the smallest and largest young the brim seats
HAT = ('brim_', 'hat_', 'bow_')
LEAD = .6  # share of a "turn" span the root starts after the tuft (project design: the tuft curls up beside her cheek first)
# Degrees a braid joint may turn between two exported samples (0.04 s): the chain's whole per-joint bend allowance
# (motor/geom/BraidChain MAX_TURN). A joint turning further inside one sample jumps rather than swings, and the game lerps
# each Euler channel between samples (pose/Clips.sample), so a channel stepping half a turn or more spins it.
STEP = braid_chain.MAX_TURN


def smooth(x):
    x = min(1., max(0., x)); return x*x*(3-2*x)


def bump(x):
    return math.sin(math.pi*min(1., max(0., x)))**2


def keyed(t, keys):
    if t <= keys[0][0]: return keys[0][1]
    for (a, x), (b, y) in zip(keys, keys[1:]):
        if t <= b: return x+(y-x)*smooth((t-a)/(b-a))
    return keys[-1][1]


def linear(t, rows):
    for (a, x), (b, y) in zip(rows, rows[1:]):
        if t <= b: return x+(y-x)*min(1., max(0., (t-a)/(b-a)))
    return rows[-1][1]


def source(name, c):
    """The clip whose keys and body this one plays, the time map onto it and back (identity, or the recipe mirror)."""
    if 'mirror' not in c: return name, c, (lambda t: t), (lambda t: t)
    rows = c['mirror']['map']; back = sorted([y, x] for x, y in rows)
    return c['mirror']['of'], RECIPE['clips'][c['mirror']['of']], (lambda t: linear(t, rows)), (lambda t: linear(t, back))


def state(action, t, c):
    """Root (scale, rotation, lift, [x, z] shift). She leans and looks to her braid side while the braid reaches the young on
    the ground (roll -7, pitch -3: tilt 10), squashes a little with the effort of the lift and is upright again by place."""
    of, c, at, _ = source(action, c); t = at(t)
    if of == 'braid_brim_lift':
        lean = keyed(t, [(0, 0), (.45, 1), (.6, 1), (1.3, .15), (1.65, 0)])
        look = keyed(t, [(0, 0), (.45, 1), (.7, 1), (1.65, 0)]); effort = bump((t-.55)/1.1)
        return ([1+.03*lean+.02*effort, 1-.08*lean-.04*effort, 1+.03*lean+.02*effort], [-3*lean, -10*look, -7*lean], 0.,
                [.3*lean, 0.])
    if of == 'braid_brim_lower':
        # The same body the other way round: upright while the young steps on, leaning and looking to her braid side as the
        # braid sets it on the ground (tilt 10), the effort of the carry in between.
        lean = keyed(t, [(0, 0), (1.15, 0), (1.85, 1), (2.0, 1), (2.6, 0)])
        look = keyed(t, [(0, 0), (.8, 0), (1.85, 1), (2.15, 1), (2.6, 0)]); effort = bump((t-.8)/1.1)
        return ([1+.03*lean+.02*effort, 1-.08*lean-.04*effort, 1+.03*lean+.02*effort], [-3*lean, -10*look, -7*lean], 0.,
                [.3*lean, 0.])
    raise KeyError(of)


def authored(c):
    """Whether a recipe clip lays its braid by key poses (its own, or its mirror source's)."""
    return 'braid_keys' in c or 'braid_keys' in RECIPE['clips'].get(c.get('mirror', {}).get('of', ''), {})


class Chain:
    """The model's hair chain at rest: bones root to tip, their pivots and the end vertex, the segment lengths. Marisa's braid
    (no `root`) ends on the farthest braid tuft vertex; any other chain (Reimu's and Patchouli's locks, named by its root bone)
    on the farthest vertex skinned to one of its bones."""
    def __init__(self, model, root=None):
        self.model = model; names = {b['name']: i for i, b in enumerate(model['bones'])}
        V = np.array(model['vertices']).reshape(-1, 8)[:, :3]
        if root is None:
            self.bones = braid_chain.chain(names)
            tuft = [i for p in model['parts'] if p['name'].startswith('braid_lock_tuft') for i in range(p['start'], p['start']+p['count'])]
        else:
            self.bones = braid_chain.named_chain(names, root); on = set(self.bones)
            tuft = [i for i, w in enumerate(model['weights']) if int(w[0]) in on]
        top = np.array(model['bones'][self.bones[0]]['pivot'], float)
        self.end = tuft[int(np.argmax(np.linalg.norm(V[tuft]-top, axis=1)))]
        self.rest = np.array([model['bones'][i]['pivot'] for i in self.bones]+[V[self.end].tolist()], float)
        self.seg = np.linalg.norm(np.diff(self.rest, axis=0), axis=1)

    def along(self, curve):
        """Joints at the segment lengths along a dense polyline from its start, or None when the polyline runs out first."""
        J, k = [curve[0]], 0
        for s in self.seg:
            c = J[-1]; away = curve[k+1:]-c; reached = np.sqrt((away*away).sum(1)) >= s
            if not reached.any(): return None
            k += int(np.argmax(reached))
            a, d = curve[k], curve[k+1]-curve[k]; f = a-c
            A, B, C = d@d, 2*f@d, f@f-s*s; J.append(a+d*(-B+math.sqrt(max(B*B-4*A*C, 0)))/(2*A))
        return np.array(J)

    def lay(self, tip, root, arrive, root_weight=1.0):
        """Joints (local frame) along the Bezier guide root -> tip, its handles scaled until the chain ends on the tip.
        `root_weight` > 1 lengthens the root handle so upper segments hang closer to `root` (gravity vertical) while curvature
        concentrates toward the lower segments and tip."""
        u = np.linspace(0, 1, 2000)[:, None]; r = self.rest[0]
        d0 = np.asarray(root, float)/np.linalg.norm(root); d1 = np.asarray(arrive, float)/np.linalg.norm(arrive)
        rw = float(root_weight)
        y_floor = 0.2
        def bez(lam):
            p1 = r + lam * rw * d0
            if d0[1] < 0 and p1[1] < y_floor:
                p1 = np.array([p1[0], y_floor, p1[2]])
            return (1-u)**3*r+3*(1-u)**2*u*p1+3*(1-u)*u**2*(tip+lam*d1)+u**3*tip
        if np.linalg.norm(tip-r) >= self.seg.sum(): raise ValueError(f'braid key tip {tip} out of the braid reach')
        lo, hi = 0., 30.
        for _ in range(60):
            mid = (lo+hi)/2
            if self.along(bez(mid)) is None: lo = mid
            else: hi = mid
        return self.along(bez(hi))

    def swing(self, out, fwd, side, weights, sag=0., droop=0.):
        """Local rotation vectors (one per chain bone) of a hanging lock whose tip chord is swung `out` degrees away from the
        head (`side` +1 / -1 gives the head side) and `fwd` degrees forward about the root pivot. Every segment turns about
        the one axis that carries the rest chord onto the swung one, by the cumulative share of `weights` (root .. tip joints):
        the upper segments hang near rest and the curvature grows toward the tip, one smooth arc. Gravity then lets the
        lower segments fall back toward vertical, `sag` (0..1) of the way at the tip. The total turn is solved so the chord
        of the bent lock, not just its end segment, lies the swung angle off its rest chord; each joint turns at most 40 degrees.
        `droop` (0..1) lets the end segment hang that share of the way back toward the segment above it (a straight tube with a
        hair tip hanging below it)."""
        n = len(self.bones); v0 = self.rest[-1]-self.rest[0]
        c = braid_chain.euler([fwd, 0, side*out])@v0; axis = np.cross(v0, c); s = float(np.linalg.norm(axis))
        if s < 1e-9: return np.zeros((n, 3))
        axis /= s; K = np.array([[0, -axis[2], axis[1]], [axis[2], 0, -axis[0]], [-axis[1], axis[0], 0]])
        target = math.acos(max(-1., min(1., float(c@v0)/(np.linalg.norm(c)*np.linalg.norm(v0)))))
        w = np.asarray(weights, float); w = w/w.sum(); share = np.cumsum(w)*(1-sag*((np.arange(n)+1)/n)**2)
        if droop: share[-1] = share[-2]*(1-droop)
        dirs = np.diff(self.rest, axis=0)  # segment vectors at rest
        def bend(total):
            a = total*share; R = np.eye(3)[None]+np.sin(a)[:, None, None]*K+(1-np.cos(a))[:, None, None]*(K@K)
            chord = np.einsum('nij,nj->ni', R, dirs).sum(0)
            return a, math.acos(max(-1., min(1., float(chord@v0)/(np.linalg.norm(chord)*np.linalg.norm(v0)))))
        step = np.abs(np.diff(np.r_[0., share])).max(); lo, hi = 0., math.radians(40)/step
        for _ in range(36):
            mid = (lo+hi)/2
            if bend(mid)[1] < target: lo = mid
            else: hi = mid
        a, _ = bend(lo)
        return axis[None]*np.diff(np.r_[0., a])[:, None]


def rotvec(R):
    c = max(-1., min(1., (np.trace(R)-1)/2)); a = math.acos(c)
    if a < 1e-9: return np.zeros(3)
    if a > math.pi-1e-6: w, v = np.linalg.eigh((R+R.T)/2); return v[:, np.argmax(w)]*a
    return np.array([R[2, 1]-R[1, 2], R[0, 2]-R[2, 0], R[1, 0]-R[0, 1]])/(2*math.sin(a))*a


def matrix(v):
    a = float(np.linalg.norm(v))
    if a < 1e-12: return np.eye(3)
    k = v/a; K = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]])
    return np.eye(3)+math.sin(a)*K+(1-math.cos(a))*K@K


def hermite(times, values, stops, t):
    """C1 cubic through `values` at `times`: Catmull-Rom tangents, zero at stopping keys and the ends."""
    n = len(times)
    if t <= times[0]: return values[0]
    if t >= times[-1]: return values[-1]
    i = max(j for j in range(n-1) if times[j] <= t)
    def tangent(j):
        if stops[j] or j in (0, n-1): return np.zeros_like(values[j])
        return (values[j+1]-values[j-1])/(times[j+1]-times[j-1])
    h = times[i+1]-times[i]; s = (t-times[i])/h
    return ((2*s**3-3*s**2+1)*values[i]+(s**3-2*s**2+s)*h*tangent(i)+(-2*s**3+3*s**2)*values[i+1]+(s**3-s**2)*h*tangent(i+1))


def tracks(model, name, c, samples, root_tracks, palette):
    """Rotation tracks of the chain bones for clip `name` (its own keys, or its mirror source's played through the time map, the
    source's keys posed on this clip's root tracks read back through the same map). Every sample lays the chain on a guide whose
    tip, root and arrival directions follow C1 cubics through the keys', so the braid between keys is itself a guide-laid curve
    and the tip runs one smooth path; a "rest" key is the rest braid's own guide, its small difference from the exact rest pose
    easing out over the next key's span. A key marked "turn" is reached by turning every chain bone from the key before's laid
    pose to its own (shortest arc, each bone eased over its share of the span, the tuft first off rest, the root first back)."""
    chain = Chain(model); of, c, at, back = source(name, c)
    own = [{'bone': tr['bone'], 'channel': tr['channel'], 'keys': [[k[0], *sample_root(tr['keys'], back(k[0]))] for k in tr['keys']]}
           for tr in root_tracks] if of != name else root_tracks
    parent = model['bones'][chain.bones[0]]['parent']
    rest = {'tip': chain.rest[-1], 'root': chain.rest[1]-chain.rest[0], 'arrive': chain.rest[-2]-chain.rest[-1], 'tip_curl': np.zeros(3)}
    keys = c['braid_keys']; times = [k[0] for k in keys]; stops = ['stop' in k[2:] for k in keys]
    specs = [rest if k[1] == 'rest' else {**{f: np.asarray(v, float) for f, v in k[1].items()},
             'tip_curl': np.asarray(k[1].get('tip_curl', [0., 0., 0.]), float)} for k in keys]
    has_curl = any(np.linalg.norm(s['tip_curl']) > 1e-6 for s in specs)
    root_weight = float(c.get('root_weight', 1.0))
    body = c.get('braid_frame') == 'body'  # keys in the body's own rest frame, turning and leaning with the root
    root = next(i for i, b in enumerate(model['bones']) if b['name'] == 'root')
    def lay(spec, t, frame):
        M = palette(model, own, t) if frame else None
        inv = np.linalg.inv(M[parent])@(M[root] if body else np.eye(4)) if frame else np.eye(4)
        tip = (inv@np.r_[spec['tip'], 1])[:3]; dirs = [inv[:3, :3]@spec[f] for f in ('root', 'arrive')]
        return np.array([rotvec(R) for R in braid_chain.rotations(chain.rest, chain.lay(tip, *dirs, root_weight=root_weight))])
    # The rest guide is laid in the chain's own rest frame; its offset from the true rest eases out away from each rest key.
    offset = -lay(rest, 0, False)
    def laid(u):
        v = lay({f: hermite(times, [s[f] for s in specs], stops, u) for f in ('tip', 'root', 'arrive')}, u, True)
        for j, k in enumerate(keys):
            if k[1] != 'rest': continue
            span = times[j+1]-times[j] if j+1 < len(keys) else times[j]-times[j-1]
            v = v+offset*(1-smooth(abs(u-times[j])/span))
        return v
    ends = {j: [[matrix(x) for x in laid(times[i])] for i in (j-1, j)] for j, k in enumerate(keys) if 'turn' in k[2:]}
    def pose(u):
        j = next((j for j in ends if times[j-1] < u <= times[j]), None)
        v = laid(u) if j is None else np.array([rotvec(R) for R in turned(*ends[j], (u-times[j-1])/(times[j]-times[j-1]), (keys[j-1][1] == 'rest') != ('swap_lead' in keys[j][2:]))])
        if has_curl:
            curl = hermite(times, [s['tip_curl'] for s in specs], stops, u)
            if np.linalg.norm(curl) > 1e-6:
                v[-1] = rotvec(matrix(v[-1])@braid_chain.euler(curl))
        return v
    rows, last = {b: [] for b in chain.bones}, {}
    for t in samples:
        v = pose(at(t))
        for b, x in zip(chain.bones, v):
            last[b] = braid_chain.to_euler(matrix(x), last.get(b)); rows[b].append([round(t, 8), *[round(y, 5) for y in last[b]]])
    return [{'bone': b, 'channel': 'rotation', 'keys': rows[b]} for b in chain.bones]


def glide(times, values, t):
    """C1 monotone cubic (Fritsch-Carlson) through `values` at `times`: it runs through a key without stopping, stands still
    between equal keys and never swings past one."""
    if t <= times[0]: return values[0]
    if t >= times[-1]: return values[-1]
    h = np.diff(times); d = np.diff(values)/h
    def slope(j):
        if j in (0, len(times)-1) or d[j-1]*d[j] <= 0: return 0.
        a, b = 2*h[j]+h[j-1], h[j]+2*h[j-1]
        return (a+b)/(a/d[j-1]+b/d[j])
    i = bisect.bisect_right(times, t)-1; s = (t-times[i])/h[i]
    return ((2*s**3-3*s**2+1)*values[i]+(s**3-2*s**2+s)*h[i]*slope(i)+(-2*s**3+3*s**2)*values[i+1]+(s**3-s**2)*h[i]*slope(i+1))


def tail_chain(model, root_bone=None):
    """A chain root to tip (Marisa's braid without a `root_bone`) with the hair tip's own bones below the tip bone."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    bones = braid_chain.chain(names) if root_bone is None else braid_chain.named_chain(names, root_bone)
    tip, k = model['bones'][bones[-1]]['name'], 2
    while f'{tip}_{k}' in names: bones.append(names[f'{tip}_{k}']); k += 1
    return bones


# Shares of a strand's length (root 0, tip 1) at which the poses of a `curl_limb` give their angles: the middles of the links of
# Reimu's sideburn, on which the user passed the hug (12-24).
CURL_STATIONS = (.0823, .2327, .3707, .5082, .697, .8532, .9429)
GROUND_TOUCH = .02  # model units a hanging tip may rest in the ground before the strand yields


def curl_shape(limb, pose, partner):
    """The curl and front of a pose at the CURL_STATIONS. A pose given for each size of the partner is read for `partner`, the
    way from the strand's root to the middle of the partner's head in lengths of the strand, between the sizes it is given for."""
    if 'curl' in pose: return pose
    sizes = sorted(pose, key=limb['partner_at'].get); at = [limb['partner_at'][k] for k in sizes]
    return {f: [float(np.interp(partner, at, row)) for row in zip(*(pose[k][f] for k in sizes))] for f in ('curl', 'front')}


class Strand:
    """A hanging strand of hair as its links root to tip, laid by the angles of each link: `curl` out of its hanging rest and `front`, the heading of
    that turn (radians, see curl_tracks), in the frame of the head that carries it. A lock on one bone is a single link."""

    def __init__(self, model, bones, side):
        self.bones, self.side, n = bones, side, len(bones)
        V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
        pivots = np.array([model['bones'][b]['pivot'] for b in bones], float)
        own = V[(W[:, 0] == bones[-1]) & (W[:, 2] < .5) | (W[:, 1] == bones[-1]) & (W[:, 2] >= .5)]
        self.rest = np.vstack([pivots, own[int(np.argmax(np.linalg.norm(own-pivots[-1], axis=1)))]]); self.seg = np.diff(self.rest, axis=0)
        run = np.concatenate([[0.], np.cumsum(np.linalg.norm(self.seg, axis=1))]); self.middle = (run[1:]+run[:-1])/2/run[-1]
        order = {b: i for i, b in enumerate(bones)}; hair = np.array([i for i, w in enumerate(W) if int(w[0]) in order and int(w[1]) in order])
        self.first, self.second = (np.array([order[int(x)] for x in W[hair, k]]) for k in (0, 1)); self.blend = W[hair, 2:3]; self.hair = V[hair]

    def at(self, values): return np.interp(self.middle, CURL_STATIONS, values)

    def laid(self, angles):
        """The joints and the turn of each link relative to the one above."""
        joints = [self.rest[0]]
        for i, (c, f) in enumerate(angles):
            turn = np.cross([0., -1., 0.], [self.side*math.cos(f), 0., -math.sin(f)])*c
            joints.append(joints[-1]+matrix(turn)@self.seg[i])
        joints = np.array(joints); return joints, braid_chain.rotations(self.rest, joints)

    def points(self, M, pose):
        """The laid hair under the matrix that carries the strand."""
        joints, turns = pose; own, above = [], np.eye(3)
        for i, R in enumerate(turns): above = above@R; own.append((self.hair-self.rest[i])@above.T+joints[i])
        own = np.array(own); at = np.arange(len(self.hair)); return (own[self.first, at]*(1-self.blend)+own[self.second, at]*self.blend)@M[:3, :3].T+M[:3, 3]

    def clear_of_ground(self, M, angles):
        """The pose of these angles; where it would dip into the ground the lower links curl as much further as clears it, the root not at all."""
        yields = np.clip((self.middle-.2)/.5, 0., 1.)  # the share of the links in clearing the ground: none at the root, whole from the middle down
        further = lambda more: self.laid([(c+more*y, f) for (c, f), y in zip(angles, yields)])
        lowest = lambda pose: float(self.points(M, pose)[:, 1].min()); pose = further(0.)
        if lowest(pose) < -GROUND_TOUCH:
            low, high = 0., math.radians(60.)
            for _ in range(9):
                half = (low+high)/2; low, high = (half, high) if lowest(further(half)) < -GROUND_TOUCH else (low, half)
            pose = further(high)
        return pose


def curl_tracks(model, samples, limb, keys, side, head, partner=0., inward=0., root_bone=None, cheek=None):
    """Rotation tracks of a hair chain that moves as an animal's tail or a hand does, from its tip. A key is [t, "rest", lead] or
    [t, name of one of the limb's `poses`, lead]. A pose gives two angles at each of the CURL_STATIONS, and every segment of this
    strand takes them at its own middle, so one table serves strands of any links and length: `curl` is how far the segment is turned out of its hanging rest (degrees: 0 hangs, 90 points level away
    from the head on its `side`, more points up), `front` how far that turn heads forward (degrees, 0 straight out to the side).
    Both are read in the head's own frame, so the lock rides the head; `inward` turns the heading of the poses that
    lie `round` the partner back toward the body, by that many degrees at the tip and none at the root (a strand longer than its
    way round). The key time is
    the tip's: the root comes `lead` seconds later (a wanted movement: the tip goes first and the strand follows it) or earlier
    with a negative lead (a strand let go: it falls from above and the tip trails). Every segment glides through its own keys
    (`glide`) and the bones are turned onto the segments without twisting. Where the strand would dip into the ground (`head(t)` is
    the matrix that carries it) its lower links curl as much further as clears it, the root not at all."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    strand = Strand(model, tail_chain(model, root_bone) if f'{root_bone or "hand_right"}_tip' in names else [names[root_bone]], side)
    n = len(strand.bones); idx = np.arange(n); aside = limb.get('aside')
    share = share_aside(model, strand, limb['poses'][aside], head, cheek) if aside else 1.
    posed = [(k[0], k[1], curl_shape(limb, limb['poses'][k[1]], partner)) for k in keys if k[1] != 'rest']; times, curl, front = [], [], []
    for t, name, *lead in keys:
        # A hanging strand heads nowhere: it leaves and meets rest on the heading of the pose nearest to it.
        _, near, pose = min(posed, key=lambda k: abs(k[0]-t))
        times.append(t+(lead[0] if lead else 0.)*(1-idx/max(1, n-1)))
        curl.append(np.zeros(n) if name == 'rest' else strand.at(pose['curl'])*(share if name == aside else 1.))
        front.append(strand.at(pose['front'])-inward*strand.middle*(near in limb.get('round', ())))
    times, curl, front = np.array(times), np.radians(np.array(curl, float)), np.radians(np.array(front, float))
    if (np.diff(times, axis=0) <= 0).any(): raise ValueError(f'{model["id"]}: two curl keys of one segment meet')
    rows, last = {b: [] for b in strand.bones}, {}
    for t in samples:
        pose = strand.clear_of_ground(np.asarray(head(t)), [(glide(times[:, i], curl[:, i], t), glide(times[:, i], front[:, i], t)) for i in idx])
        for b, R in zip(strand.bones, pose[1]):
            last[b] = braid_chain.to_euler(R, last.get(b)); rows[b].append([round(t, 8), *[round(y, 5) for y in last[b]]])
    return [{'bone': b, 'channel': 'rotation', 'keys': rows[b]} for b in strand.bones]


ASIDE_BAND, ASIDE_TOUCH = .5, .1  # model units: the height in which a strand is held against the head's own hair, and how far it may reach past it


def share_aside(model, strand, pose, head, cheek):
    """How much of the `aside` pose of its clip a strand takes that hangs between two cheek to cheek: the least that brings all of it, over the whole of
    the contact, no farther to the side than the other's cheek (`cheek`: the moments of the contact and how far beside the feet the two meet) and
    the head's own hair at its height, or as near to that as the pose brings it. One share for the clip, so the strand lies still while they rub."""
    curl, front = (np.radians(strand.at(pose[k])) for k in ('curl', 'front')); moments, meets = cheek
    own = np.array(model['vertices']).reshape(-1, 8)[head_vertices(model), :3]; held = []
    band = lambda P: np.maximum(P[:, 1]/ASIDE_BAND, 0).astype(int)+1
    for t in moments:
        M = np.asarray(head(t)); P = own@M[:3, :3].T+M[:3, 3]
        reach = np.full(band(P).max()+3, float(meets)); np.maximum.at(reach, band(P), P[:, 0]*strand.side)
        held.append((M, np.maximum(reach, np.maximum(np.roll(reach, 1), np.roll(reach, -1)))))
    def past(share):
        laid = strand.laid(list(zip(curl*share, front))); P = [strand.points(M, laid) for M, _ in held]
        return max(float((p[:, 0]*strand.side-reach[np.minimum(band(p), len(reach)-1)]).max()) for p, (_, reach) in zip(P, held))
    shares = np.linspace(0., 1., 41); left = np.array([past(q) for q in shares])
    return float(shares[np.argmax(left <= max(left.min(), 0.)+ASIDE_TOUCH)])


def head_vertices(model):
    """The skin and the hair that sits on it: all that the head bone itself carries, no strand, bow, hat, wing or tail."""
    on = {next(i for i, b in enumerate(model['bones']) if b['name'] == 'head')}
    for i, b in enumerate(model['bones']):  # parents come before their children
        if b['parent'] in on: on.add(i)
    return np.array([i for p in model['parts'] if not p.get('anatomy') and not p['name'].startswith(('face_', 'puff_'))
                     for i in range(p['start'], p['start']+p['count']) if int(model['weights'][i][0]) in on])


def lock_tracks(model, root_bone, samples, duration, loop, swing, spec):
    """Rotation tracks of a hair lock's chain (Reimu's sideburn, Patchouli's cheek lock) swung by its tip. `swing(t)` gives
    (out, fwd) degrees: the chord the lock's tip takes away from the head and forward, about the root pivot. Every sample the
    lock is bent by `Chain.swing` into one arc, the root hanging and the curvature growing toward the tip (`weights`, root to
    tip, the species' stiffness), the lower segments falling back toward vertical by `sag`. These tracks are the posed target
    only: the game's lock simulation (`pose/HairSim.java`) adds the follow-through, so no joint is delayed here."""
    chain = Chain(model, root_bone); n = len(chain.bones)
    side = 1. if chain.rest[0][0] > 0 else -1.
    weights, sag = spec['weights'], float(spec.get('sag', .3))
    droop = float(spec.get('droop', 0.))
    if len(weights) != n: raise ValueError(f'{model["id"]} {root_bone}: lock weights {len(weights)} != chain {n}')
    rows, last = {b: [] for b in chain.bones}, {}
    for t in samples:
        u = t % duration if loop else min(max(t, 0.), duration)
        for b, v in zip(chain.bones, chain.swing(*swing(u), side, weights, sag, droop)):
            last[b] = braid_chain.to_euler(matrix(v), last.get(b)); rows[b].append([round(t, 8), *[round(y, 5) for y in last[b]]])
    if loop:
        for b in chain.bones: rows[b][-1][1:] = rows[b][0][1:]
    return [{'bone': b, 'channel': 'rotation', 'keys': rows[b]} for b in chain.bones]


def turned(start, end, s, off):
    """The chain bones (rotations, root first) a share s of a "turn" span from the poses `start` to `end`: each bone turns
    by the shortest arc over its own share of the span, the tuft first when the span leaves rest (`off`), the root first
    otherwise. Shared with the braid_path clips (aquatic_tools.path_tracks)."""
    n = len(start)-1
    delay = [LEAD*(n-k)/n if off else LEAD*k/n for k in range(n+1)]  # chain bones root (k = 0) to tuft (k = n)
    return [A@braid_chain.partial(A.T@B, smooth((s-d)/(1-LEAD))) for d, A, B in zip(delay, start, end)]


def sample_root(keys, t):
    if t <= keys[0][0]: return keys[0][1:]
    for a, b in zip(keys, keys[1:]):
        if t <= b[0]:
            q = (t-a[0])/(b[0]-a[0]) if b[0] > a[0] else 0
            return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]
    return keys[-1][1:]


def posed(model, M, idx):
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3][idx]; W = np.array(model['weights'])[idx]
    hv = np.c_[V, np.ones(len(V))]; a, b, q = W[:, 0].astype(int), W[:, 1].astype(int), W[:, 2:3]
    return (np.einsum('nij,nj->ni', M[a], hv)*(1-q)+np.einsum('nij,nj->ni', M[b], hv)*q)[:, :3]


def tip_track(model, samples, all_tracks, palette):
    """The tuft end per sample, model units, as the game poses the exported clip."""
    end = Chain(model).end
    return [[round(t, 8), *[round(float(x), 5) for x in posed(model, palette(model, all_tracks, t), [end])[0]]] for t in samples]


# ---- the gate ---------------------------------------------------------------------------------------------------------

def _inward(poly):
    tri = poly.reshape(-1, 3, 3); n = np.cross(tri[:, 1]-tri[:, 0], tri[:, 2]-tri[:, 0]); ln = np.linalg.norm(n, axis=1); ok = ln > 1e-9
    n = n[ok]/ln[ok, None]; o = tri[ok, 0]; n = n*np.sign(((poly.mean(0)-o)*n).sum(1))[:, None]
    return n, o


def depth(points, poly):
    """How deep each point lies inside the convex part `poly` (its triangles), negative outside."""
    n, o = _inward(poly); return (((points[:, None, :]-o[None])*n[None]).sum(-1)).min(1)


def _closest(points, tris):
    sys.path.insert(0, str(ROOT/'standards/yukkuri-library/body-standard/features/marisa-single-braid'))
    import check_runtime_clearance
    return check_runtime_clearance.closest(points, tris)


def cylinder(feet, r, h, n=10):
    a = np.linspace(0, 2*math.pi, n, endpoint=False)
    ring = np.c_[np.cos(a)*r, np.zeros(n), np.sin(a)*r]
    return np.vstack([feet+ring+[0, y, 0] for y in (0, h/2, h)]+[feet+[0, h, 0], feet+[0, h/2, 0]])


def gate(model, name, samples, all_tracks, tip, c, palette):
    """Worst braid-in-body, braid-in-hat, braid-below-floor, young-in-body and young-in-hat depths (model units) over the
    samples, with the time of each; raises when any passes TOUCH."""
    parts = {p['name']: p for p in model['parts']}; span = lambda p: list(range(p['start'], p['start']+p['count']))
    braid = [i for p in model['parts'] if p['name'].startswith('braid_lock_') for i in span(p)]
    body = next(p for p in model['parts'] if 'body_surface' in p['name']); tri = np.array(span(body)).reshape(-1, 3)
    hats = [span(p) for p in model['parts'] if p['name'].startswith(HAT)]
    def skin(M):
        P = posed(model, M, list(range(len(model['weights'])))); t3 = P[tri]
        n = np.cross(t3[:, 1]-t3[:, 0], t3[:, 2]-t3[:, 0]); cc = t3.mean(1)
        return P, P[tri[:, ::-1] if (n*(cc-np.array([0, 1, 0])*cc[:, 1:2])).sum(-1).mean() < 0 else tri]
    P0, S0 = skin(palette(model, [], 0)); base = np.maximum(-_closest(P0[braid], S0), 0)
    m = c.get('markers', {}); ride = (m['lift_start'], m['place']) if 'lift_start' in m else (math.inf, -math.inf)  # a young rides it
    worst = {k: [-math.inf, 0.] for k in ('braid_body', 'braid_hat', 'braid_floor', 'young_body', 'young_hat')}
    def note(k, v, t):
        if v > worst[k][0]: worst[k] = [round(float(v), 3), round(t, 3)]
    for t, row in zip(samples, tip):
        P, S = skin(palette(model, all_tracks, t)); B = P[braid]
        note('braid_body', (-_closest(B, S)-base).max(), t)
        note('braid_hat', max((depth(B, P[h]).max() for h in hats), default=-math.inf), t)  # a hatless form (tsumuri)
        note('braid_floor', -B[:, 1].min(), t)
        if ride[0] <= t <= ride[1]:
            for r, h in YOUNG:
                Y = cylinder(np.array(row[1:]), r, h)
                note('young_body', -_closest(Y, S).min(), t)
                note('young_hat', max((depth(Y, P[q]).max() for q in hats), default=-math.inf), t)
    print(f'  {name}: '+', '.join(f'{k} {v[0]:+.2f}@{v[1]:.2f}' for k, v in worst.items()), flush=True)
    continuity(model, name, all_tracks)
    bad = {k: v for k, v in worst.items() if v[0] > TOUCH}
    if bad: raise ValueError(f'{model["id"]} {name}: braid or young passes into her body, hat or the floor {bad}')
    return worst


def continuity(model, name, tracks):
    """The braid chain's largest turn between two samples as the game draws it (each Euler channel lerped between the keys,
    degrees, with its bone and time) and its whole turns: a channel stepping half a turn or more between two samples, or
    starting or ending the clip past half a turn (carried into whatever the game blends next). Raises past STEP or on any."""
    chain = braid_chain.chain({b['name']: i for i, b in enumerate(model['bones'])})
    worst, turns = [0., 0., ''], []
    for tr in tracks:
        if tr['channel'] != 'rotation' or tr['bone'] not in chain: continue
        bone, keys = model['bones'][tr['bone']]['name'], tr['keys']
        turns += [f'{bone}@{k[0]:.2f} ends at {k[1:]}' for k in (keys[0], keys[-1]) if max(map(abs, k[1:])) > 180]
        for a, b in zip(keys, keys[1:]):
            x, y = np.array(a[1:]), np.array(b[1:])
            if abs(y-x).max() >= 180: turns.append(f'{bone}@{a[0]:.2f} steps {np.round(y-x, 1).tolist()}')
            R = [braid_chain.euler(x+(y-x)*q) for q in np.linspace(0, 1, 9)]
            swept = sum(math.degrees(math.acos(max(-1., min(1., (np.trace(P.T@Q)-1)/2)))) for P, Q in zip(R, R[1:]))
            if swept > worst[0]: worst = [round(swept, 1), round(a[0], 3), bone]
    print(f'  {name}: braid joint step {worst[0]:.1f} deg@{worst[1]:.2f} ({worst[2]}), whole turns {len(turns)}', flush=True)
    if worst[0] > STEP or turns:
        raise ValueError(f'{model["id"]} {name}: braid joint turns {worst[0]} degrees at {worst[1]:.3f}s ({worst[2]}) in one sample (> {STEP:g}) or whole turns {turns[:4]}')
    return worst


if __name__ == '__main__':
    import argparse
    ap = argparse.ArgumentParser(description='Gate the exported braid-key clips and the braid continuity of every braid_* clip (no re-authoring).')
    ap.add_argument('--check', action='store_true')
    ap.parse_args()
    sys.path.insert(0, str(HERE)); import aquatic_tools as A
    model = A.runtime_model(); names = {b['name']: i for i, b in enumerate(model['bones'])}
    rev = json.loads((ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json').read_text(encoding='utf-8'))['models']['marisa']
    # Marisa's own recipe for each clip: a variant matching her may carry the braid keys (shelter_dig).
    own = {name: next(({**c, **{k: x for k, x in v.items() if k != 'match'}} for v in c.get('variants', {}).values() if 'marisa' in v['match']), c)
           for name, c in RECIPE['clips'].items()}
    keyed = [name for name, c in own.items() if authored(c)]
    extra = sorted(n for n in rev['clips'] if (n.startswith('braid_') or 'hair_chain_keys' in own.get(n, {})) and n not in keyed)
    failed = []
    for name in keyed+extra:
        clip = rev['clips'][name]
        tr = [dict(t, bone=names[rev['bone_names'][t['bone']]]) for t in clip['tracks'] if rev['bone_names'][t['bone']] in names]
        try:
            if name in keyed: gate(model, name, [k[0] for k in clip['tip']], tr, clip['tip'], dict(own[name], markers=clip.get('markers', {})), A.palette)
            else: continuity(model, name, tr)
        except ValueError as error:
            print(f'  FAIL {error}', flush=True); failed.append(name)
    print(f'braid_keys: {"FAIL "+", ".join(failed) if failed else "PASS"}', flush=True)
    sys.exit(1 if failed else 0)
