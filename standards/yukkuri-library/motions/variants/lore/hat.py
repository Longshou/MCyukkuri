"""Marisa's braid takes her hat off, sets it down turned over as a cradle, holds it, puts it back on and pulls it straight.

Compiled into the Marisa model by author.compile_clips for the recipe's clips with a `hat` block.
The hat (hat_follow, which carries the hat and its bow) moves as one rigid body turning about one
brim point (hat_vessel.json `grip_worn`). The braid lies against the face of the brim there: as long as
that is within its length it runs on past the edge, the tuft (hand_right_tip) hooked up round it, so the
short thick braid never has to fold up to bring its end to her own brim; beyond its length its lobes move
apart evenly and keep their size.
The hat ends where the game puts the cradle (hat_vessel.json `placements`): beside the helper
when a Marisa catches for her mate, or before her own outlet when a mother catches alone. The
aquatic variants carry her larger hat; the game scales the hat bone about `anchor_worn`, so the
track here places the unscaled hat with its anchor where the larger cradle's anchor lies.
"""
from pathlib import Path
import json, math, sys
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'contact-safe'))
import braid_chain

ROOT = Path(__file__).resolve().parents[5]
METRICS = ROOT/'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json'
BASIN = ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_props/aquatic_basin_hat.json'
ANCHOR = np.array(json.loads(METRICS.read_text(encoding='utf-8'))['anchor_worn'])  # the basin hat is drawn larger about this point


def smooth(x):
    x = min(1., max(0., x)); return x*x*(3-2*x)


def bump(x):
    return math.sin(math.pi*min(1., max(0., x)))**2


def rot_x(a):
    c, s = math.cos(a), math.sin(a); return np.array([[1, 0, 0], [0, c, -s], [0, s, c]])


def rot_y(a):
    c, s = math.cos(a), math.sin(a); return np.array([[c, 0, s], [0, 1, 0], [-s, 0, c]])


def euler(r):
    x, y, z = np.radians(r)
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    return np.array([[cz*cy, cz*sy*sx-sz*cx, cz*sy*cx+sz*sx], [sz*cy, sz*sy*sx+cz*cx, sz*sy*cx-cz*sx], [-sy, cy*sx, cy*cx]])


def to_euler(R):
    """Degrees [x, y, z] with R = Rz Ry Rx (the game's rotateZYX)."""
    y = math.asin(max(-1., min(1., -R[2, 0])))
    if abs(R[2, 0]) < .9999:
        x = math.atan2(R[2, 1], R[2, 2]); z = math.atan2(R[1, 0], R[0, 0])
    else:
        x = math.atan2(-R[1, 2], R[1, 1]); z = 0.
    return [math.degrees(x), math.degrees(y), math.degrees(z)]


def quat(R):
    t = np.trace(R)
    if t > 0:
        s = math.sqrt(t+1)*2; q = [.25*s, (R[2, 1]-R[1, 2])/s, (R[0, 2]-R[2, 0])/s, (R[1, 0]-R[0, 1])/s]
    elif R[0, 0] > R[1, 1] and R[0, 0] > R[2, 2]:
        s = math.sqrt(1+R[0, 0]-R[1, 1]-R[2, 2])*2; q = [(R[2, 1]-R[1, 2])/s, .25*s, (R[0, 1]+R[1, 0])/s, (R[0, 2]+R[2, 0])/s]
    elif R[1, 1] > R[2, 2]:
        s = math.sqrt(1+R[1, 1]-R[0, 0]-R[2, 2])*2; q = [(R[0, 2]-R[2, 0])/s, (R[0, 1]+R[1, 0])/s, .25*s, (R[1, 2]+R[2, 1])/s]
    else:
        s = math.sqrt(1+R[2, 2]-R[0, 0]-R[1, 1])*2; q = [(R[1, 0]-R[0, 1])/s, (R[0, 2]+R[2, 0])/s, (R[1, 2]+R[2, 1])/s, .25*s]
    q = np.array(q); return q/np.linalg.norm(q)


def mat(q):
    w, x, y, z = q
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)], [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)], [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])


def slerp(A, B, q):
    a, b = quat(A), quat(B); d = float(a@b)
    if d < 0: b, d = -b, -d
    if d > .9995: r = a+(b-a)*q
    else:
        th = math.acos(d); r = (math.sin((1-q)*th)*a+math.sin(q*th)*b)/math.sin(th)
    return mat(r/np.linalg.norm(r))


def aim(v, d):
    """Smallest rotation turning direction v onto d."""
    v, d = v/np.linalg.norm(v), d/np.linalg.norm(d); axis = np.cross(v, d); s = np.linalg.norm(axis); c = float(v@d)
    if s < 1e-9: return np.eye(3)
    k = axis/s; K = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]])
    return np.eye(3)+s*K+(1-c)*K@K


def affine(R, t):
    m = np.eye(4); m[:3, :3] = R; m[:3, 3] = t; return m


class Rig:
    def __init__(self, model, root):
        self.m = model; self.names = {b['name']: i for i, b in enumerate(model['bones'])}; self.root = root
        B = model['bones']; self.pivot = lambda i: np.array(B[i]['pivot'], float)
        self.hat = self.names['hat_follow']; self.braid = self.names['hand_right']
        self.tips = [self.names[n] for n in ('hand_right_tip', 'hand_right_ribbon') if n in self.names]
        chain = braid_chain.chain(self.names) or [self.braid, self.tips[0]]
        self.inner = chain[1:-1]; self.joints = np.array([B[i]['pivot'] for i in chain], float)
        assert B[self.hat]['parent'] == B[self.braid]['parent']
        self.parent = B[self.hat]['parent']
        # only what the parts draw: the placement fit leaves the vertices it replaced behind, a brim higher up among them
        V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
        group = {self.hat} | {i for i, b in enumerate(B) if b['parent'] == self.hat}
        worn = [i for p in model['parts'] for i in range(p['start'], p['start']+p['count']) if int(W[i][0]) in group]
        self.hat_points = np.unique(np.round(V[worn], 3), axis=0)
        self.hang = (self.joints[1]-self.joints[0])/np.linalg.norm(self.joints[1]-self.joints[0])

    def worn(self, variant, k):
        """The points of the hat as she wears it, in the head's rest frame: her own, or the larger basin hat the game draws in its place."""
        if variant == 'land': return self.hat_points
        V = np.array(json.loads(BASIN.read_text(encoding='utf-8'))['vertices']).reshape(-1, 8)[:, :3]
        return ANCHOR+k*(np.unique(np.round(V, 4), axis=0)-ANCHOR)

    def chain(self, root_pose):
        """World matrix of the hat/braid parent for a root (position, rotation, scale); other bones rest."""
        B = self.m['bones']; mats = {}
        def world(i):
            if i in mats: return mats[i]
            m = np.eye(4)
            if i == self.root:
                pos, rot, scl = root_pose; R = euler(rot)*np.array(scl); pv = self.pivot(i)
                m[:3, :3] = R; m[:3, 3] = pv+np.array(pos)-R@pv
            mats[i] = world(B[i]['parent'])@m if B[i]['parent'] >= 0 else m
            return mats[i]
        return world(self.parent)


def brim_seat(metrics, variant):
    """The middle of the worn hat's brim face as the game draws it, in rest coordinates: the anchor, or below it by the scaled
    worn_drop for a hat whose mesh is worn lower than this frame (the aquatic basin hat; marisa-hat-vessel placements). The
    hat still scales about the anchor; the set-down pose and the crown squash go by this point."""
    place = metrics['placements'][variant]
    return np.array(metrics['anchor_worn'])-np.array([0, place['scale']*place.get('worn_drop', 0.), 0])


def target_pose(metrics, variant, role):
    """Where the game sets the hat down (hat_vessel.json placements), in the catcher's model space.

    Returns the rigid transform that turns the unscaled worn hat over and puts its brim seat (brim_seat)
    where the set-down hat's brim lies, the crown squash that presses it down as
    the game draws it, the hat scale, the brim point the braid takes on the head, and the brim point it holds."""
    place = metrics['placements'][variant]; k = place['scale']; p = place[role]
    anchor = brim_seat(metrics, variant)
    Mv = np.array([[0, 0, -1], [0, -1, 0], [-1, 0, 0]], float)  # worn -> vessel (build.worn_to_vessel)
    Ry = rot_y(math.radians(-p['yaw']))  # hat frame -> catcher frame
    # afloat the brim is a freeboard over the water line; on land the pressed crown stands the brim at the nest height
    lift = np.array([0, (metrics['bowl']['freeboard'] if p['mode'] == 'bowl' else metrics['nest']['height'])*k, 0])
    R = Ry@Mv
    t = np.array(p['offset'])+Ry@lift-R@anchor
    rim = np.array(p['offset'])+Ry@(np.array(p['rim'])*k+lift)
    return affine(R, t), metrics['squash'][p['mode']], k, np.array(p['grip_worn']), rim


def squashed(G, anchor, sigma):
    """G after pressing the worn hat's crown toward its brim (worn Y about the anchor)."""
    S = np.eye(4); S[1, 1] = sigma; S[1, 3] = anchor[1]*(1-sigma)
    return G@S


def bone_track(inv, G, pivot, keep=None):
    """Local position, rotation and scale of hat_follow that draw the hat as G, and the matrix they make (in the frame of its parent).

    The bone hangs under her body: its own scale undoes a crouch as far as a scale along the hat's own axes can, and the point `keep`
    of the hat (its pivot by default) lies exactly where G has it."""
    L = inv@G; scale = np.linalg.norm(L[:3, :3], axis=0); u, _, v = np.linalg.svd(L[:3, :3]/scale); R = u@v
    keep = pivot if keep is None else keep; pos = L[:3, :3]@keep+L[:3, 3]-R@(scale*(keep-pivot))-pivot
    return list(pos), to_euler(R), list(scale), affine(R*scale, pos+pivot-R@(scale*pivot))


def rotation(axis, degrees):
    k = np.asarray(axis, float)/np.linalg.norm(axis); K = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]]); a = math.radians(degrees)
    return np.eye(3)+math.sin(a)*K+(1-math.cos(a))*K@K


def glide(keys, t):
    """C1 through (time, values) keys, still at both ends and wherever two keys hold the same values."""
    times = [k[0] for k in keys]; v = [np.asarray(k[1], float) for k in keys]; n = len(keys)
    if t <= times[0]: return v[0]
    if t >= times[-1]: return v[-1]
    i = max(j for j in range(n-1) if times[j] <= t); h = times[i+1]-times[i]; s = (t-times[i])/h
    def slope(j):
        if j in (0, n-1): return np.zeros_like(v[j])
        a, b = (v[j]-v[j-1])/(times[j]-times[j-1]), (v[j+1]-v[j])/(times[j+1]-times[j])
        return np.where(a*b > 0, (v[j+1]-v[j-1])/(times[j+1]-times[j-1]), 0.)
    return (2*s**3-3*s**2+1)*v[i]+(s**3-2*s**2+s)*h*slope(i)+(-2*s**3+3*s**2)*v[i+1]+(s**3-s**2)*h*slope(i+1)


# How the tail closes round the brim of each hat: the last joint (hand_right_tip) out from the edge and up from it, on the crown side
# (model units), how far the lobe before it and the tuft lean in over the brim from standing straight up beside it (degrees), and how
# far the curve above keeps hanging from the root and comes up beside the edge, against each other. Fitted to the two brims along the
# whole way of the hat, so that no lobe lies more than .07 deep in one.
GRIP = {'land': (1.8, .44, -8.5, 47, 1.85, 2.15), 'aquatic': (2.18, .24, -9.6, 48.5, 1.2, 1.)}
FAR, SHORT = 1.2, 1.5  # moved apart more than this, the tail holds the edge that much less far down instead, up to so many units
# The same tail beside the edge, open, on its way round it and out again; and under the big brim, the tuft's end against it, pushing it up.
BESIDE = {'land': (1.5, .2, -10, -4), 'aquatic': (2.5, .4, -14, -5)}
UNDER = {'aquatic': (.28, -2.19, -76, -39)}
# Free poses of the braid: the way it curls up to, in the head's frame, and every joint's turn in degrees, the root first and the tuft last.
POSES = {
    'cock': dict(toward=[.6, 0., .8], angles=[8, 8, 18, 30, 38, 40, 40]),
    'open': dict(toward=[1., 0., -.1], angles=[26, 14, 14, 14, 12, 6, -8]),
    'fling': dict(toward=[1., 0., -.35], angles=[46, 26, 26, 24, 20, 14, 6]),
}


def brim_edge(rig, variant, k, spec):
    """The edge of the worn hat's brim that the tail closes round, on the mesh she wears: its middle and the way it faces.

    `out` is that way in degrees forward of her braid side, `along` how far along the edge, forward, from the middle of the hat."""
    a = math.radians(spec['out']); out = np.array([math.cos(a), 0., -math.sin(a)]); points = rig.worn(variant, k)-[0., 0., ANCHOR[2]]
    brim = points[points[:, 1] < points[:, 1].min()+2*k]; far = float((brim@out).max()); lip = brim[brim@out > far-.02*k, 1]
    return np.array([0., (lip.min()+lip.max())/2, ANCHOR[2]])+out*far+np.array([-math.sin(a), 0., -math.cos(a)])*spec.get('along', 0.), out


def hooked(rig, edge, out, up, grip, holds=True):
    """The braid with its tail closed round an edge: every joint's own turn and how far the lobes move apart.

    `edge`, `out` (the way the edge faces) and `up` (to the crown side) are in the frame the braid hangs in. The tail is the same whatever
    way the hat turns: the braid comes along the open side of the brim, passes the edge at half its own thickness and folds in over the
    crown side (`grip`: GRIP). The lobes above run on one curve from the root, whose handles take up what the braid is longer than its
    way. Where the way is much the longer one the tail closes less far round the edge; what is still missing the lobes give by moving
    apart evenly, keeping their size. A tail that does not hold the brim (`holds`) only comes as near as the braid is long.
    The square tuft lies flat on the brim and does not roll in its grip: the lobes above take that turn up between them."""
    joints, stretch = laid(rig, edge, out, up, grip); limit, less = (FAR, np.array([0., -SHORT, 0., 0., 0., 0.])) if holds else (1.001, None); lo, hi = 0., 1.
    if stretch > limit:
        for _ in range(12):
            mid = (lo+hi)/2
            joints, stretch = laid(rig, edge, out, up, grip+less*mid) if holds else laid(rig, edge+(rig.joints[1]-edge)*mid, out, up, grip)
            lo, hi = (mid, hi) if stretch > limit else (lo, mid)
    bones = np.diff(rig.joints, axis=0); ways = [*np.diff(joints, axis=0), inward(out, up, grip[3])]; whole = []; above = np.eye(3)
    for bone, way in zip([*bones, np.array([0., -1., 0.])], ways): above = aim(above@bone, way)@above; whole.append(above)
    side = above@np.array([1., 0., 0.]); flat = np.cross(out, up); roll = math.degrees(math.atan2(float(np.cross(side, flat)@ways[-1]), float(side@flat)))
    whole = [rotation(way, max(-90., min(90., roll))*i/(len(ways)-1))@R for i, (way, R) in enumerate(zip(ways, whole))]
    return [a.T@b for a, b in zip([np.eye(3), *whole], whole)], np.linalg.norm(np.diff(joints, axis=0), axis=1)/np.linalg.norm(bones, axis=1)-1


def inward(out, up, degrees):
    """The way that leans in over the brim by this angle from standing straight up beside its edge."""
    return math.cos(math.radians(degrees))*up-math.sin(math.radians(degrees))*out


def laid(rig, edge, out, up, grip):
    """The braid's joints from the root to the last one, held at `grip` from the edge, and how much longer their way is than the braid."""
    lengths = np.linalg.norm(np.diff(rig.joints, axis=0), axis=1); upper = lengths[:-1]; root = rig.joints[0]
    last = edge+grip[0]*out+grip[1]*up; q = np.linspace(0, 1, 160)[:, None]; stretch = 1.
    def along(handle, end):
        """The joints on the curve with these handles, every lobe the same share of its own length, and that share."""
        points = (1-q)**3*root+3*(1-q)**2*q*(root+handle*grip[4]*rig.hang)+3*(1-q)*q*q*(end-handle*grip[5]*inward(out, up, grip[2]*.35))+q**3*end
        run = np.r_[0., np.cumsum(np.linalg.norm(np.diff(points, axis=0), axis=1))]; share = upper/upper.sum()
        for _ in range(4):
            at = np.r_[0., np.cumsum(share)]*run[-1]; joints = np.stack([np.interp(at, run, points[:, i]) for i in range(3)], 1)
            ratio = np.linalg.norm(np.diff(joints, axis=0), axis=1)/upper; share = share/ratio; share /= share.sum()
        return joints, float(ratio.mean())
    for _ in range(8):  # the lobe on the edge moves out as far as the others
        end = last-inward(out, up, grip[2])*lengths[-1]*stretch; lo, hi = .2*float(np.linalg.norm(end-root)), 12.
        joints, way = along(lo, end)
        if way < 1:
            for _ in range(20):
                mid = (lo+hi)/2; joints, way = along(mid, end); lo, hi = (mid, hi) if way < 1 else (lo, mid)
        before, stretch = stretch, max(1., way)
        if abs(stretch-before) < 1e-3: break
    return np.vstack([joints, last]), stretch


def worked(rig, t, keys, grips):
    """The braid at `t` between its keys [time, pose, lead]: "rest", one of the POSES, or, at the brim as it is then (`grips(t)`), "hook"
    (closed round it), "beside" (open, outside the edge) and "under" (against it from below). A hold it goes over from or to without
    touching the brim in between stays where that key had it: thrown off, the hat flies on without the braid.

    It moves as a hand does, from its end: a key's time is the tuft's, and every joint above follows later, the root `lead` seconds
    after it. With a negative lead (a braid let go) the root falls first and the tail trails behind."""
    n = len(rig.joints); now = grips(t)
    def pose(k, other):
        if keys[k][1] in now: return (now if keys[other][1] in now or keys[k][1] != 'hook' else grips(keys[k][0]))[keys[k][1]]
        if keys[k][1] == 'rest': return [np.eye(3)]*n, np.zeros(n-1)
        axis = np.cross([0., -1., 0.], POSES[keys[k][1]]['toward']); return [rotation(axis, a) for a in POSES[keys[k][1]]['angles']], np.zeros(n-1)
    turns, spread, seen = [], np.zeros(n-1), {}
    for i in range(n):
        times = [k[0]+(k[2] if len(k) > 2 else 0.)*(1-i/(n-1)) for k in keys]
        j = max([j for j, x in enumerate(times) if x <= t], default=-1); pair = max(j, 0), min(j+1, len(keys)-1)
        if pair not in seen: seen[pair] = pose(*pair), pose(*pair[::-1])
        a, b = seen[pair]; q = smooth((t-times[j])/(times[j+1]-times[j])) if 0 <= j < len(keys)-1 else 0.
        turns.append(a[0][i]@braid_chain.partial(a[0][i].T@b[0][i], q))
        if i: spread[i-1] = a[1][i-1]*(1-q)+b[1][i-1]*q
    bones = np.diff(rig.joints, axis=0)
    return dict(braid_r=to_euler(turns[0]), tip_r=to_euler(turns[-1]), tip_p=spread[-1]*bones[-1], inner=[to_euler(R) for R in turns[1:-1]],
                **{f'inner_{i}_p': e*b for i, (e, b) in enumerate(zip(spread, bones[:-1]))}), 1+float(spread.max())


class Keys:
    NAMES = ('root_p', 'root_r', 'root_s', 'hat_p', 'hat_r', 'hat_s', 'braid_r', 'tip_r', 'tip_p')

    def __init__(self): self.keys = {k: [] for k in self.NAMES}; self.prev = {}

    def add(self, t, inner=(), **vals):
        vals.update({f'inner_{i}_r': v for i, v in enumerate(inner)})
        for key, val in vals.items():
            self.keys.setdefault(key, [])
            val = [float(x) for x in val]
            if key.endswith('_r') and key in self.prev:  # keep Euler angles continuous between samples
                val = [v+360*round((p-v)/360) for v, p in zip(val, self.prev[key])]
            self.prev[key] = val; self.keys[key].append([round(t, 8), *[round(x, 5) for x in val]])

    def tracks(self, root, rig):
        k = self.keys
        out = [{'bone': root, 'channel': c, 'keys': k['root_'+c[0]]} for c in ('position', 'rotation', 'scale')]
        return out+[{'bone': rig.hat, 'channel': c, 'keys': k['hat_'+c[0]]} for c in ('position', 'rotation', 'scale')]+self.braid(rig)

    def braid(self, rig):
        k = self.keys; out = [{'bone': rig.braid, 'channel': 'rotation', 'keys': k['braid_r']}]
        for i, b in enumerate(rig.inner):
            out += [{'bone': b, 'channel': 'rotation', 'keys': k[f'inner_{i}_r']}, {'bone': b, 'channel': 'position', 'keys': k[f'inner_{i}_p']}]
        out += [{'bone': tip, 'channel': 'rotation', 'keys': k['tip_r']} for tip in rig.tips]
        return out+[{'bone': rig.tips[0], 'channel': 'position', 'keys': k['tip_p']}]


class Hat:
    """The hat of one clip: worn, set down as a cradle, and on its way between them, always held by one edge of its brim."""

    def __init__(self, metrics, rig, c):
        spec = c['hat']; self.rig = rig; self.variant = spec['variant']; self.way = c.get('way', [])
        self.down, self.sigma, k, *_ = target_pose(metrics, self.variant, spec['role']); self.seat = brim_seat(metrics, self.variant)
        self.edge, self.out = brim_edge(rig, self.variant, k, c['edge']); self.points = rig.worn(self.variant, k)
        self.set = squashed(self.down, self.seat, self.sigma); self.floor = float(self.at(self.set, self.points)[:, 1].min())
        # set down it is the worn hat turned half round a level axis; on the way its opening faces her
        w, v = np.linalg.eigh((self.down[:3, :3]+self.down[:3, :3].T)/2); axis = v[:, np.argmax(w)]
        crown = rotation(axis, 90)@np.array([0., 1., 0.]); self.axis = axis if crown@self.at(self.down, self.seat) > 0 else -axis

    @staticmethod
    def at(G, points): return np.asarray(points)@G[:3, :3].T+G[:3, 3]

    def pose(self, q, head):
        """The hat at `q` from set down (0) to worn on `head` (1), its crown pressed in as far as it is."""
        if q <= 0: return self.set
        if q >= 1: return head
        ends = {'down': self.at(self.set, self.edge), 'worn': self.at(head, self.edge)}
        turn, *edge = glide([(k[0], [k[1], *(ends[k[2]]+np.array(k[3] if len(k) > 3 else [0., 0., 0.], float))]) for k in self.way], q)
        R = rotation(self.axis, turn)@braid_chain.partial(head[:3, :3], smooth(1-turn/90)); G = affine(R, np.array(edge)-R@self.edge)
        # the soft crown stays pressed on the ground (or in the water) until the brim is high enough for all of it
        low = lambda s: float(self.at(squashed(G, self.edge, s), self.points)[:, 1].min())
        lo, hi = self.sigma, 1.
        if turn < 90 or low(hi) >= self.floor: return G
        for _ in range(24):
            mid = (lo+hi)/2; lo, hi = (mid, hi) if low(mid) >= self.floor else (lo, mid)
        return squashed(G, self.edge, lo)

    def drawn(self, q, head):
        """The hat at `q` on its bone (position, rotation, scale), and the braid at its edge: closed round it, open beside it, and under it."""
        *track, L = bone_track(np.linalg.inv(head), self.pose(q, head), self.rig.pivot(self.rig.hat), self.edge)
        R = L[:3, :3]/np.linalg.norm(L[:3, :3], axis=0); at = self.at(L, self.edge), R@self.out, R@np.array([0., 1., 0.]); grip = np.array(GRIP[self.variant])
        open_ = {name: hooked(self.rig, *at, np.r_[pose[self.variant], grip[4:]], False) for name, pose in (('beside', BESIDE), ('under', UNDER)) if self.variant in pose}
        return track, {'hook': hooked(self.rig, *at, grip), **open_}


def reaching(c, share):
    """Her body while she is out toward the set-down hat, as far as `share`: scale, rotation and shift (`reach_body`: pitch, yaw, roll, crouch, and the step she takes, to her braid side and back)."""
    pitch, yaw, roll, crouch, *step = (v*share for v in c['reach_body'])
    return [1+.5*crouch, 1-crouch, 1+.5*crouch], [pitch, yaw, roll], step


def compile_hat(model, cfg, root, ground, height, name, c):
    """Tracks for one hat clip: root, hat_follow (position, rotation, crown squash) and the braid.

    The tail closes round the edge of the brim and carries the hat by it (`phases.carry`: from when to when, along `way`), turning it over
    with its opening toward her, so that it comes over her head like a lid; `reverse` puts it on, otherwise she takes it off and sets it
    down. `braid` holds the keys of the braid itself (worked), `phases.body` how far she is out toward the set-down hat."""
    a, b = c['phases']['carry']; on = c['hat'].get('reverse', False)
    def state(t):
        q = min(1., max(0., (t-a)/(b-a))); s, r, step = reaching(c, keyed(t, c['phases']['body']))
        return [step[0], ground(s, r), step[1]], r, s, q if on else 1-q
    return worn_tracks(model, cfg, root, c, state, c['braid'])


def compile_hold(model, cfg, root, ground, height, c):
    """The helper keeps the set-down hat's brim in her braid and cheers with each contraction."""
    def state(t):  # (in the game the set-down hat is its own entity)
        s, r, step = reaching(c, 1.)
        if .3 <= t < 1.4: r[0] += c['nod']*bump(((t-.3)/.55) % 1)
        lift = .03*height*bump((t-1.8)/.6) if t >= 1.8 else 0.  # the birth: a little hop of joy
        return [step[0], ground(s, r)+lift, step[1]], r, s, 0.
    return worn_tracks(model, cfg, root, c, state, [[0, 'hook']])


def worn_tracks(model, cfg, root, c, state, braid_keys):
    """The body, the hat and the braid of a clip from `state(t)`: her position, rotation and scale, and how far the hat is on her head."""
    rig = Rig(model, root); hat = Hat(json.loads(METRICS.read_text(encoding='utf-8')), rig, c); d = c['duration']; n = math.ceil(d/cfg['sample_seconds'])
    drawn = lambda t: hat.drawn(state(t)[3], rig.chain(state(t)[:3])); keys = Keys(); stretch = 1.
    for t in (d*i/n for i in range(n+1)):
        pos, r, s, _ = state(t); (hp, hr, hs), _ = drawn(t); braid, far = worked(rig, t, braid_keys, lambda u: drawn(u)[1]); stretch = max(stretch, far)
        keys.add(t, root_p=pos, root_r=r, root_s=s, hat_p=hp, hat_r=hr, hat_s=hs, **braid)
    return keys.tracks(root, rig), {'stretch': stretch}


def care_tracks(model, root, samples, keys, c):
    """The braid of a clip whose body is authored elsewhere (`keys`: its root track): the tail curls up against the big brim she wears."""
    rig = Rig(model, root); hat = Hat(json.loads(METRICS.read_text(encoding='utf-8')), rig, dict(hat=dict(variant='aquatic', role='self'), edge=c['edge']))
    out = Keys()
    for i, t in enumerate(samples):
        _, grips = hat.drawn(1., rig.chain(tuple(keys[channel][i][1:] for channel in ('position', 'rotation', 'scale'))))
        out.add(t, **worked(rig, t, c['braid'], lambda _: grips)[0])
    return out.braid(rig)


def keyed(t, keys):
    """Smooth between (time, value) keys, held past either end."""
    for (t0, a), (t1, b) in zip(keys, keys[1:]):
        if t < t1: return a+(b-a)*smooth((t-t0)/(t1-t0))
    return keys[-1][1]


def crooked(anchor, k, pitch, roll, spec):
    """The worn hat pushed back by `pitch` degrees, as pose/Overlays.basinHat leaves it, relative to its proper seat.

    At `spec['pitch']` it rests on the crown at `spec['seat']` and has slid back; at 0 this is the identity, so the clip starts on
    the knock-down's last frame and ends on the hat she wears every day. `roll` tips it toward the braid that pulls it."""
    a = math.radians(pitch); share = min(1., max(0., pitch/spec['pitch']))
    proper = anchor[1]+(9-anchor[1])*k; seat = proper+(spec['seat']-proper)*share
    back = anchor[2]*math.cos(a)-9*math.sin(a)
    pushed = affine(rot_x(a), rot_x(a)@(np.array([0., seat, back])+k*(anchor-np.array([0., 9., anchor[2]]))-anchor))
    crown = np.array([0., 9., 0.]); R = euler([0., 0., roll])
    return affine(R, crown-R@crown)@pushed


def along(points, shares):
    """The points at the given shares of a sampled curve's length, and that length."""
    run = np.r_[0., np.cumsum(np.linalg.norm(np.diff(points, axis=0), axis=1))]
    return np.stack([np.interp(np.array(shares)*run[-1], run, points[:, i]) for i in range(3)], 1), run[-1]


def compile_straighten(model, cfg, root, ground, height, c):
    """Her braid pulls the crooked hat straight: it swings out under the raised brim and up past its edge, the tuft folds over the
    top, two tugs bring the brim down, and only then does it let go. The hat has no motion of its own: from the grip to the
    release the tail joint stays on one point of the brim, and before and after that the hat rests.

    The braid runs below the brim to the edge (a hat this wide hides her braid root), so no lobe passes through the hat; where
    that way is longer than the braid, the lobes move apart evenly and keep their size."""
    metrics = json.loads(METRICS.read_text(encoding='utf-8'))
    rig = Rig(model, root); spec = c['hat']; k = metrics['placements'][spec['variant']]['scale']; P = c['phases']
    anchor = np.array(metrics['anchor_worn']); pv_hat = rig.pivot(rig.hat); up = np.array([0., 1., 0.])
    turn = math.radians(spec['grip_angle']); radial = np.array([math.cos(turn), 0., -math.sin(turn)])  # from the crown out to the grip
    on_hat = lambda r, y: np.array([0., y, anchor[2]])+radial*r  # a point of the worn, scaled hat above the grip direction
    grip = on_hat(*spec['grip']); rest = rig.joints; bones = np.diff(rest, axis=0); lengths = np.linalg.norm(bones, axis=1)
    shares = np.r_[0., np.cumsum(lengths)]/lengths.sum(); hang = bones/lengths[:, None]
    q = np.linspace(0, 1, 97)[:, None]

    def held(L):
        """Joint directions and the stretch of the braid that holds the brim at `grip` with the hat posed by L."""
        inv = np.linalg.inv(L); start = (inv@np.r_[rest[0], 1])[:3]
        def curve(slack):
            p1 = start+radial*spec['leave'][0]-up*(spec['leave'][1]+slack); p2 = grip+radial*spec['arrive'][0]-up*(spec['arrive'][1]+slack)
            return along((1-q)**3*start+3*q*(1-q)**2*p1+3*q*q*(1-q)*p2+q**3*grip, shares)
        lo, hi = 0., 8.
        if curve(0.)[1] >= lengths.sum(): hi = 0.
        for _ in range(24 if hi else 0):  # nearer than the braid is long: it hangs in a deeper bow
            mid = (lo+hi)/2; lo, hi = (mid, hi) if curve(mid)[1] < lengths.sum() else (lo, mid)
        points, length = curve(hi); d = np.diff(points, axis=0)@L[:3, :3].T
        return d/np.linalg.norm(d, axis=1)[:, None], length/lengths.sum()

    d = c['duration']; n = math.ceil(d/cfg['sample_seconds']); samples = [d*i/n for i in range(n+1)]
    keys = Keys(); worst = dict(stretch=1.)
    for t in samples:
        tug = sum(bump((t-a)/(b-a)) for a, b in (P['pull'], P['pull_again']))
        r = [c['bow']*tug, 0., c['side_lean']*tug]; s = [1+.5*c['dip']*tug, 1-c['dip']*tug, 1+.5*c['dip']*tug]
        L = crooked(anchor, k, keyed(t, spec['pitch_keys']), keyed(t, spec['roll_keys']), spec)
        ends, sy = held(L); joints = [rest[0]]; whole = 0.
        for i, (b, e) in enumerate(zip(hang, ends)):  # out the tail leads and the root follows, back the root falls first and the tail trails
            share = i/(len(ends)-1); whole = 1.
            for sign, (a, z), late in ((1, P['reach'], spec['lag']*(1-share)), (-1, P['back'], spec['lag']*share)):
                w = smooth((t-a-late)/(z-a-spec['lag'])); whole = whole*(w if sign > 0 else 1-w)
            joints.append(joints[-1]+braid_chain.partial(aim(b, e), whole)@b*lengths[i]*(1+(sy-1)*whole))
        Rb = braid_chain.rotations(rest, np.array(joints)); carried = np.linalg.multi_dot([*Rb, np.eye(3)])
        spread = [np.linalg.norm(np.subtract(b, a))/l-1 for a, b, l in zip(joints, joints[1:], lengths)]
        worst['stretch'] = max(worst['stretch'], 1+max(spread))
        # the tuft turns outside the edge: down, outward, up, and in over the top
        fold = math.radians(keyed(t, spec['tuft_keys'])); lean = braid_chain.partial(L[:3, :3], whole)
        tuft = aim(np.array([0., -1., 0.]), carried.T@lean@(radial*math.cos(fold)+up*math.sin(fold))) if fold > math.radians(-90) else np.eye(3)
        hp, hr, hs, _ = bone_track(np.eye(4), L, pv_hat)
        keys.add(t, root_p=[0., ground(s, r), 0.], root_r=r, root_s=s, hat_p=hp, hat_r=hr, hat_s=hs, braid_r=to_euler(Rb[0]),
                 tip_r=to_euler(tuft), tip_p=spread[-1]*bones[-1], inner=[to_euler(R) for R in Rb[1:]],
                 **{f'inner_{i}_p': e*b for i, (e, b) in enumerate(zip(spread, bones[:-1]))})
    return keys.tracks(root, rig), worst
