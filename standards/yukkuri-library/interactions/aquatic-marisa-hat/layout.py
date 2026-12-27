"""Where the riders of the lily-pad hat boat sit and what they reach (offline study; no game).

Rules (user 2026-11-01/11-04, docs/FEATURES.md 水生魔理沙): the captain sits at the stern wall facing the bow; before her in the
basin the young that fit with their worn hats clear of her face (cabin_hats: measured, project design); others go on her bare
head (head_cap) or the brim edge, where the visible performances are measured on the exported clips (brim_acts, head_acts). Every body is the runtime Marisa posed by an exported clip at its growth (scene.Shape) and rests by its
real underside; two bodies may not share a cell where their bodies' own columns overlap (hats, hair and braid are soft).

    python layout.py [--set key.path=value ...]   # prints the seat, capacity, reach and clip gate numbers

bounds() is the seat part of the runtime bounds contract (export.py writes it); checks() the numbers above.
"""
from pathlib import Path
import argparse, importlib.util, json, math, sys, time
import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import scene as S
B = S.B; P = S.P

GAP = .03                 # model units between two bodies' columns
BABY, SMALL, CHILD = .20, .30, .45
BASIN_YOUNG = .38         # rest-pose bangs and braid tuft clear the mouth lip (aq-clips-b)
HAIR_LEAN = 2             # grid cells (.25 model units) her loose back hair may lean into the soft wall behind her seat
CHAIN = S.BRAID['braid_chain_length']                  # the braid's joints end to end (adult model units)
ROOT_AT = np.array(S.BRAID['braid_root'], float)       # its root on the body (adult rest pose)
MOUTH_AT = np.array(S.BRAID['mouth_root'], float)
YAW = 15.                                              # the paddle's captain_yaw (aquatic_tools SHARED)
LEAN = 10.                                             # degrees: a whole-body lean toward the water (limit about 12)
GATE_CLIPS = ('boat_rim_peek', 'boat_paddle', 'braid_rescue_reach', 'braid_rescue_hold', 'braid_rescue_settle',
              'braid_cradle_lift', 'hat_brim_offer', 'boat_nudge_young', 'boat_board', 'hat_hop_up', 'boat_thrown',
              'boat_mouth_feed_press', 'boat_drift', 'boat_steady', 'braid_head_set', 'braid_head_take', 'boat_shelter')


def captain_shape(scale=1., yaw=0.): return S.Shape.posed('boat_drift', .3, 'closed_smile', scale, yaw)
def young_shape(scale, yaw=0.): return S.Shape.posed('boat_drift', 1.2, 'closed_smile', scale, yaw, hat=True)


def captain(hull, scale=1.):
    """Her seat (x, z, lift): from the middle toward the stern (+z) as far as she goes without rising off the floor, her
    hair clear of the hull, turned within the paddle's captain_yaw."""
    sh = captain_shape(scale); base = sh.rest(hull.field, 0, 0); seat = (0., 0., base); wall = yielding(hull.field, HAIR_LEAN)
    turns = [captain_shape(scale, yaw) for yaw in (-YAW, YAW)]
    for z in np.arange(.25, 8.01, .25):
        y = sh.rest(hull.field, 0, z)
        if y is None or y > base+.08 or not all(clear(t, wall, 0, z, y) for t in [sh]+turns): break
        seat = (0., float(z), y)
    return sh, seat


def yielding(field, cells):
    """The field with every wall standing back by this many grid cells."""
    f = np.where(np.isfinite(field), field, np.inf); out = f
    for di in range(-cells, cells+1):
        for dj in range(-cells, cells+1):
            if di*di+dj*dj <= cells*cells: out = np.minimum(out, np.roll(f, (di, dj), (0, 1)))
    return out


def clear(sh, field, x, z, y):
    """The firm underside (body and hair; the braid drapes) stays on or over the hull's top."""
    si, sj, _ = sh.window(x, z); f = field[si, sj]; u = sh.firm+y; both = np.isfinite(f) & np.isfinite(u)
    return not (both & (u < f-.05)).any()


def column(sh, x, z, y): return sh.full('low', x, z, y), sh.full('btop', x, z, y)


def free(sh, x, z, y, columns):
    si, sj, _ = sh.window(x, z); lo, hi = sh.low+y, sh.btop+y
    for cu, ct in columns:
        cw, tw = cu[si, sj], ct[si, sj]; both = np.isfinite(lo) & np.isfinite(cw)
        if (both & (lo < tw+GAP) & (hi > cw-GAP)).any(): return False
    return True


def seat_young(hull, scales, cap, ahead=0.):
    """Young in the basin before the captain, largest first, each at the free spot nearest her front (`ahead` further
    toward the bow) and lowest:
    [(shape, x, z, lift)], or None when one does not fit."""
    osh, (ox, oz, oy) = cap; columns = [column(osh, ox, oz, oy)]
    front = oz+float(S.GRID.z[np.isfinite(osh.full('low', ox, oz, oy))].min())
    floor = float(hull.field[hull.cavity].min()); out = []
    for i, s in enumerate(sorted(scales, reverse=True)):
        side = (-1 if i % 2 else 1)*(i > 0 or len(scales) > 1); best = None
        for yaw in (-20., 0., 20.):
            sh = young_shape(s, yaw)
            for x in np.arange(-9, 9.01, .5):
                for z in np.arange(-9, oz+.01, .5):
                    y = sh.rest(hull.field, x, z)
                    if y is None: continue
                    si, sj, _ = sh.window(x, z)
                    if not hull.cavity[si, sj][np.isfinite(sh.low)].all() or not free(sh, x, z, y, columns): continue
                    score = math.hypot(x-2.6*side*s/BABY, z-(front-6.4*s-ahead))+.4*(y+sh.bottom-floor)
                    if best is None or score < best[0]: best = (score, sh, x, z, y)
        if best is None: return None
        _, sh, x, z, y = best; out.append((sh, x, z, y)); columns.append(column(sh, x, z, y))
    return out


def largest_young(hull, cap, lo=SMALL, hi=.7):
    """The largest single young that still fits in the basin with the captain (bisection on growth)."""
    if seat_young(hull, [lo], cap) is None: return None
    for _ in range(7):
        mid = round((lo+hi)/2, 4)
        if seat_young(hull, [mid], cap) is None: hi = mid
        else: lo = mid
    return lo


def brim_ring(scale=SMALL):
    """The brim-edge seat for a young of this growth: its middle half its own half width inside the brim's edge (the rest over the
    water), its braid side (+x) toward the water. The runtime bounds keep the 0.30 reference ring."""
    return B.BRIM["radius"]*B.K-6.4*scale*.5


def turned(p, yaw):
    a = math.radians(yaw); return np.array([p[0]*math.cos(a)-p[2]*math.sin(a), p[1], p[0]*math.sin(a)+p[2]*math.cos(a)])


# Visible baby performances (user 2026-11-04: every performance must be seen from the bank; water acts face the braid side to the
# water; a rider on the head does no water act). Each act names its facing on a brim spot: braid_out (its braid side, +x,
# radially outward: the water acts), face_out (its face outward) or face_in (toward her, along the brim).
BRIM_ACTS = {'kid_brim_splash': 'braid_out', 'kid_mimic_paddle': 'braid_out', 'boat_rim_peek': 'face_out', 'hat_cradle': 'face_out',
             'kid_hide_behind': 'face_in'}
WATER_ACTS = ('kid_brim_splash', 'kid_mimic_paddle')
HEAD_ACTS = ('boat_rim_peek', 'kid_hide_behind', 'greet')
BEARING = -50.            # degrees in the hull frame: a brim spot on her braid side toward the bow, where a lift from the seat reaches
SINK = .2                 # model units a posed rider may dip into a sloping support (clips are landed on a flat floor; grid .125)


def facing(kind, bearing):
    """The rider's yaw (scene.place) for a facing at a brim bearing."""
    return {'braid_out': -bearing, 'face_out': -(bearing+90), 'face_in': 90-bearing, 'bow': 0.}[kind]


def act(clip, scale, support, x, z, yaw, face='happy', step=.04):
    """An exported clip posed at growth `scale` turned by `yaw` at (x, z), standing where its upright young pose rests on
    `support` (a hull or head field): per sample (t, tuft depth under the water past the brim's edge, least gap of the rest of
    the mesh over the support, least gap of the braid over it)."""
    up = young_shape(scale, yaw); y0 = up.rest(support, x, z, overhang=True); _, _, (sx, sz) = up.window(x, z)
    water, edge, G = -B.WATER*B.K, B.BRIM['radius']*B.K, S.GRID
    def over(P):
        i = np.floor((P[:, 0]+G.half)/G.step).astype(int); j = np.floor((P[:, 2]+G.half)/G.step).astype(int)
        ok = (i >= 0) & (i < G.n) & (j >= 0) & (j < G.n); f = np.full(len(P), np.nan); f[ok] = support[i[ok], j[ok]]
        gap = P[:, 1]-np.where(np.isfinite(f), f, np.nan); return float(np.nanmin(gap)) if np.isfinite(gap).any() else math.inf
    d = S.body().clips[clip]['duration']; rows = []
    for k in range(int(round(d/step))+1):
        tris, kinds = S.body().mesh(clip, k*step, face=face, hat=B.worn_mesh())
        P = S.place(tris, (sx, y0, sz), yaw, scale); braid = P[kinds == 2][:, :, :3].reshape(-1, 3); rest = P[kinds != 2][:, :, :3].reshape(-1, 3)
        out = np.hypot(braid[:, 0], braid[:, 2]) > edge
        rows.append((k*step, float(water-braid[out, 1].min()) if out.any() else -math.inf, over(rest), over(braid)))
    return rows


def brim_acts(hull, scales=(.12, .15, BABY)):
    """The brim repertoire on its brim spot (brim_ring at BEARING) at 赤油 sizes: the water acts' tuft depth under the water at
    their contact markers and whether it is wet anywhere else, and the deepest dip of any act into the brim."""
    out = {}
    for clip, kind in BRIM_ACTS.items():
        marks = S.body().clips[clip].get('markers', {}); per = {}
        for s in scales:
            r = brim_ring(s); a = math.radians(BEARING)
            rows = act(clip, s, hull.field, r*math.cos(a), r*math.sin(a), facing(kind, BEARING))
            per[s] = dict(sink=round(-min(q[2] for q in rows), 2), tuft=round(max(q[1] for q in rows), 2),
                          **({'at': {n: round(next(q[1] for q in rows if q[0] >= v-1e-6), 2) for n, v in marks.items()
                                     if n in ('slap_1', 'slap_2', 'dip')}} if clip in WATER_ACTS else {}))
        out[clip] = {'facing': kind, **per}
    return out


def head_acts(hull, cap, scales=(.15, BABY)):
    """The head repertoire on her bare head (front spot, facing the bow): the deepest dip into the hair top; no braid past the brim."""
    osh, (ox, oz, oy) = cap; top = osh.full('top', ox, oz, oy); out = {}
    for clip in HEAD_ACTS:
        out[clip] = {s: dict(sink=round(-min(q[2] for q in rows), 2), wet=max(q[1] for q in rows) > 0)
                     for s in scales for rows in [act(clip, s, top, ox, oz-2.4, facing('bow', 0.))]}
    return out


# ---- the brim huddle (user 12-08, PD-09: in the rain a young the cabin cannot take hops onto the brim and huddles against its
# parent, shivering; standalone clip kid_brim_huddle). The young sits beside her facing the way she faces (user 12-13: not the
# opposite way), so its braid side (+x) is toward her axis and it leans that way (huddle_yaw), at a bearing from her axis (hull
# frame degrees, 180: abeam on her non-braid side, -X). She keeps rowing home meanwhile (her rain pull), so the seat is fitted against every pose she plays
# while it huddles (HUDDLE_HERS: boat_shelter where she would drift, both strokes, whose `anchor` holds that side still). The
# spacing comes from the real posed meshes: its worn hat's brim meets her side hair first, the bodies stay apart. Gaps are taken
# along the press (from the young to her axis) cell by cell of (height, across) for every pair of a young sample and one of hers,
# so both the closest (a cut) and the widest (sitting alone) pair count. It is seated as the game seats young on the hull:
# HullBounds.SEAT_LIFT above the support.
HUDDLE, SHELTER = 'kid_brim_huddle', 'boat_shelter'
HUDDLE_HERS = (SHELTER, 'boat_paddle', 'boat_paddle_braid')   # her poses while a young huddles (Paddle.strokeClip either way)
HUDDLE_LIFT = .2*B.K      # model units: HullBounds.SEAT_LIFT (hull units) the game adds to a young's seat on the round hull
HUDDLE_BIN = .25          # model units: the (height, across) cells the gap along the press is taken in
HUDDLE_STEP = .12         # seconds between the young's samples measured
HUDDLE_CLOTH = -.6       # model units the young's middle lies at least outside the mouth: a small young sits on the lip itself, its
                          # inner side over the mouth her body fills there
HUDDLE_TOUCH = .3         # model units: the widest gap to her that still reads as leaning on her (under 0.02 block)
HUDDLE_FACE = 3.          # degrees: how close to the bow she settles before it huddles (Face.FACE_ARRIVED)
HUDDLE_TURN = 15.         # degrees: the paddle's captain_yaw, her widest heading off the bow
HUDDLE_EDGE = .002*16       # model units: HullBounds.EPSILON keeps a brim place inside the hull's outer radius
HUDDLE_OTHERS = ('boat_drift', 'boat_steady')   # reported only: boat_shelter stands in for her drift while it huddles; steady has no caller
_ROWS, _COLS, _H0, _V0 = 88, 200, -6., -25.


def dense(tris, n=4):
    """Points spread over each triangle (a barycentric grid of n), so a face between far vertices still counts."""
    P = tris[:, :, :3]
    return np.concatenate([P[:, 0]*(i/n)+P[:, 1]*(j/n)+P[:, 2]*(1-(i+j)/n) for i in range(n+1) for j in range(n+1-i)])


def press_cells(P, d, far):
    """Points by (height, across) cell of the horizontal unit direction d as an array: their nearest extent along d (far: the
    obstacle beyond, +inf where empty) or their farthest (the near body, -inf where empty)."""
    u = P[:, 0]*d[0]+P[:, 2]*d[1]; v = -P[:, 0]*d[1]+P[:, 2]*d[0]
    i = np.clip(((P[:, 1]-_H0)/HUDDLE_BIN).astype(int), 0, _ROWS-1); j = np.clip(((v-_V0)/HUDDLE_BIN).astype(int), 0, _COLS-1)
    out = np.full((_ROWS, _COLS), np.inf if far else -np.inf); (np.minimum if far else np.maximum).at(out, (i, j), u)
    return out


def press_gap(near, far):
    """The least gap along the press between press_cells arrays (far's nearest minus near's farthest; negative: they overlap) over
    the trailing two axes; inf where they share no cell."""
    return (far-near).reshape(*np.broadcast_shapes(near.shape, far.shape)[:-2], -1).min(-1)


_HER = {}


def her_points(cap, clip, t, yaw=0.):
    """Her posed mesh at the stern seat turned `yaw` degrees in the hull, as dense points: (body and hair, braid)."""
    key = (clip, round(float(t), 3), yaw)
    if key not in _HER:
        _, (ox, oz, oy) = cap; tris, kinds = S.body().mesh(clip, float(t), face='closed_smile')
        m = S.place(tris, (ox, oy, oz), yaw); _HER[key] = (dense(m[kinds != 2]), dense(m[kinds == 2]))
    return _HER[key]


def her_samples(clip, step=None):
    d = S.body().clips[clip]['duration']; return np.arange(0., d-1e-6, step or (.08 if 'paddle' in clip else .1))


def her_cells(cap, d, poses):
    """press_cells of her body and hair for each (clip, yaw) in poses, every sample: {(clip, yaw): array (samples, rows, cols)}."""
    return {(c, yw): np.stack([press_cells(her_points(cap, c, t, yw)[0], d, True) for t in her_samples(c)]) for c, yw in poses}


_YOUNG = {}


def huddle_yaw(bearing):
    """The huddler's yaw (scene.place) at a bearing from her axis in her frame: its braid side (+x) toward her axis (facing
    braid_out turned half round), so abeam (180) it faces her heading, the bow."""
    return 180.-bearing


def huddle_young(hull, growth, x, z, yaw, t):
    """The young posed by the huddle clip at t at (x, z), seated as the game seats it: where its upright pose rests on the hull
    there (layout.act's support) plus HUDDLE_LIFT: {part: dense points} for body cloth, the rest of it, its braid and its worn hat."""
    up = young_shape(growth, yaw); y0 = up.rest(hull.field, x, z, overhang=True)
    if y0 is None: return None
    if t not in _YOUNG:
        tris, kinds = S.body().mesh(HUDDLE, t, face='cold', hat=B.worn_mesh()); hat = np.arange(len(tris)) >= len(tris)-len(B.worn_mesh())
        _YOUNG[t] = dict(body=dense(tris[kinds == 1]), rest=dense(tris[(kinds == 0) & ~hat]), braid=dense(tris[kinds == 2]), hat=dense(tris[hat]))
    R = P.euler([0, yaw, 0])*growth
    return {k: v@R.T+[x, y0+HUDDLE_LIFT, z] for k, v in _YOUNG[t].items()}


def huddle_times():
    return [round(float(t), 2) for t in np.arange(0., S.body().clips[HUDDLE]['duration']+1e-6, HUDDLE_STEP)]


def huddle_at(hull, cap, growth, bearing, rho, poses):
    """The young at distance rho from her axis on this bearing against her poses ((clip, yaw) pairs): per pose the least and
    widest of the pairwise gaps, the gap of its own body cloth, and how its body and braid sit over the cloth and the water."""
    _, (ox, oz, _) = cap; a = math.radians(bearing); x, z = ox+rho*math.cos(a), oz+rho*math.sin(a)
    d = np.array([-math.cos(a), -math.sin(a)]); G = S.GRID; water = -B.WATER*B.K
    hers = her_cells(cap, d, poses); per = {k: [math.inf, -math.inf] for k in hers}; body, sink, lowest, braid_over, cgs = math.inf, -math.inf, math.inf, math.inf, []
    def over(Pts):
        i = np.floor((Pts[:, 0]+G.half)/G.step).astype(int); j = np.floor((Pts[:, 2]+G.half)/G.step).astype(int)
        ok = (i >= 0) & (i < G.n) & (j >= 0) & (j < G.n); f = np.full(len(Pts), np.nan); f[ok] = hull.field[i[ok], j[ok]]
        gap = Pts[:, 1]-f; return float(np.nanmin(gap)) if np.isfinite(gap).any() else math.inf
    for t in huddle_times():
        parts = huddle_young(hull, growth, x, z, huddle_yaw(bearing), t)
        if parts is None: return (x, z), None
        whole = press_cells(np.concatenate(list(parts.values())), d, False); own = press_cells(parts['body'], d, False)
        for k, F in hers.items():
            g = press_gap(whole, F); per[k] = [min(per[k][0], float(g.min())), max(per[k][1], float(g.max()))]
            body = min(body, float(press_gap(own, F).min()))
        lift = over(parts['body']); sink = max(sink, -lift); lowest = min(lowest, lift)
        braid_over = min(braid_over, over(parts['braid']), float(parts['braid'][:, 1].min()-water)); cgs.append(parts['body'].mean(0)[[0, 2]])
    cgs = np.array(cgs)
    return (x, z), dict(per=per, body=body, sink=sink, lowest=lowest, braid_over=braid_over, sway=float(np.hypot(*(cgs-cgs.mean(0)).T).max()))


def huddle_glance(bearing):
    """Where the young looks at the hold of its glance (the clip's `glance` window up..hold, root yaw and pitch) from a seat at this
    bearing: the widest angle (degrees) between its facing (model -Z) and the way to her axis (under about 45 its line of sight
    meets her: her side lies about 7.7 out at 9-12 from it)."""
    c = S.body().clips[HUDDLE]; root = next(tr for tr in c['tracks'] if tr['channel'] == 'rotation')
    a = math.radians(bearing); d = np.array([-math.cos(a), -math.sin(a)]); seat = P.euler([0, huddle_yaw(bearing), 0]); worst = 0.
    for k in root['keys']:
        if not 5.4 <= k[0] <= 6.0: continue
        f = seat@P.euler(k[1:4])@[0., 0., -1.]; h = f[[0, 2]]/np.hypot(f[0], f[2])
        worst = max(worst, math.degrees(math.acos(float(np.clip(h@d, -1, 1)))))
    return round(worst, 1)


def huddle_edge(growth, x, z, yaw):
    """How far inside HullBounds.brimPlaces' limit the young's middle lies: the hull's outer radius less EPSILON, less the farther of
    its upright body's reach outward from its middle (BodyFootprint, body cloth only) and the eye box (0.4 of its width)."""
    up = young_shape(growth, yaw); pts = up.tris[up.mask][:, :, :3].reshape(-1, 3); r = math.hypot(x, z); out = np.array([x/r, z/r])
    reach = max(float((pts[:, [0, 2]]@out).max()), .4*.75*16*growth)   # YukkuriVariant MARISA width .75 blocks at growth 1
    return B.BRIM['radius']*B.K-HUDDLE_EDGE-reach-r


def huddle_seat(hull, cap, growth, bearing):
    """The huddle seat at this growth and bearing in her own frame (bearing and distance from her axis, relative to her heading when
    the young lands, so turned with her) against every pose she plays while it huddles (HUDDLE_HERS): the distance where the young's
    nearest part meets her (least pairwise gap about 0), its middle kept HUDDLE_CLOTH outside the mouth. With the measured gaps
    there (overall and per pose of hers, closest and widest); the gap if her heading then
    drifted HUDDLE_FACE or turned HUDDLE_TURN under it, and her other poses for reference; the brimPlaces margin and the cloth
    under its middle for her heading anywhere within HUDDLE_TURN of the bow when it lands."""
    held = [(c, 0.) for c in HUDDLE_HERS]; rho = 8.+6.4*growth; _, (ox, oz, _) = cap; a = math.radians(bearing)
    for _ in range(4):
        (x, z), q = huddle_at(hull, cap, growth, bearing, rho, held)
        if q is None: return None
        least = min(v[0] for v in q['per'].values())
        if 0 <= least < .06: break
        rho -= least-.02
    heads = (-HUDDLE_TURN, 0., HUDDLE_TURN)
    def at(h): q_ = math.radians(bearing+h); return ox+rho*math.cos(q_), oz+rho*math.sin(q_)
    inner = B.IN['opening']*B.K+HUDDLE_CLOTH
    if min(math.hypot(*at(h)) for h in heads) < inner:   # its middle stays over the cloth: a smaller young keeps a gap
        rho = min(r for r in np.arange(rho, rho+4., .01) if min(math.hypot(ox+r*math.cos(math.radians(bearing+h)), oz+r*math.sin(math.radians(bearing+h))) for h in heads) >= inner)
    poses = held+[(SHELTER, h) for h in (-HUDDLE_FACE, HUDDLE_FACE, -HUDDLE_TURN, HUDDLE_TURN)]+[(c, 0.) for c in HUDDLE_OTHERS]
    (x, z), q = huddle_at(hull, cap, growth, bearing, rho, poses)
    if q is None: return None
    g = lambda keys: [round(min(q['per'][k][0] for k in keys), 2), round(max(q['per'][k][1] for k in keys), 2)]
    gap = g(held); edge = min(huddle_edge(growth, *at(h), huddle_yaw(bearing+h)) for h in heads); cloth = min(math.hypot(*at(h)) for h in heads)-B.IN['opening']*B.K
    return dict(bearing=bearing, rho=round(rho, 2), x=round(x, 2), z=round(z, 2), yaw=huddle_yaw(bearing), hull_radius=round(math.hypot(x, z), 2),
                gap=gap, drifted=g([(SHELTER, -HUDDLE_FACE), (SHELTER, HUDDLE_FACE)]), turned=g([(SHELTER, -HUDDLE_TURN), (SHELTER, HUDDLE_TURN)]),
                hers={c[5:]: g([(c, 0.)]) for c in HUDDLE_HERS}, others={c: g([(c, 0.)]) for c in HUDDLE_OTHERS}, body_gap=round(q['body'], 2), sink=round(q['sink'], 2),
                lowest=round(q['lowest'], 2), braid_over=round(q['braid_over'], 2), sway=round(q['sway'], 2), edge=round(edge, 2),
                over_cloth=round(cloth, 2), glance_off=huddle_glance(bearing), usable=bool(gap[0] >= 0 and edge >= 0 and q['sink'] <= SINK),
                ok=bool(gap[0] >= 0 and gap[1] <= HUDDLE_TOUCH and edge >= 0 and q['sink'] <= SINK))


HUDDLE_BEARINGS = (180., 165., 150., 135., -165.)   # abeam on her non-braid side and toward her stern, and one toward her
                                                   # face; her braid side is where her braid lies and strokes, so no seat there


def huddle_reach(hull, growth, seat):
    """The young's whole posed mesh over the clip (worn hat included) as horizontal points about its seat."""
    pts = [np.concatenate(list(huddle_young(hull, growth, seat['x'], seat['z'], seat['yaw'], t).values()))[:, [0, 2]] for t in huddle_times()[::3]]
    return np.concatenate(pts)


def huddle_blocks(hull, cap, growth, seat, others=(.12, .2, .3)):
    """The ordinary brim stops (HullBounds.brimStops, hull-frame degrees) another young of these growths must not take while this
    one huddles: its worn hat at that stop (pulled in like brimPlaces, facing braid_out) would come within HAT_GAP of the huddler's
    whole reach over the clip, the seat turned with her heading anywhere within HUDDLE_TURN of the bow when it landed."""
    _, (ox, oz, _) = cap; reach = huddle_reach(hull, growth, seat)-[ox, oz]; ring = brim_ring(SMALL); out = set()
    mine = np.concatenate([reach@np.array([[math.cos(h), math.sin(h)], [-math.sin(h), math.cos(h)]])+[ox, oz]
                           for h in np.radians([-HUDDLE_TURN, 0., HUDDLE_TURN])])
    for g in others:
        up = young_shape(g); hat = float(np.hypot(*up.tris[:, :, [0, 2]].reshape(-1, 2).T).max())
        for k in range(72):
            q = math.radians(k*5.); x, z = ring*math.cos(q), ring*math.sin(q); e = huddle_edge(g, x, z, -k*5.)
            if e < 0: x, z = x*(1+e/ring), z*(1+e/ring)
            if float(np.hypot(mine[:, 0]-x, mine[:, 1]-z).min()) < hat+HAT_GAP: out.add(k*5 if k*5 <= 180 else k*5-360)
    return sorted(out)


def brim_huddle(hull=None, growths=(.12, .15, BABY, .25, SMALL), bearings=HUDDLE_BEARINGS):
    """The huddle seats on her non-braid side, per growth (huddle_seat; `usable`: no cut, inside brimPlaces' limit, no sink; `ok`:
    usable and never farther from her than HUDDLE_TOUCH), and the ordinary brim stops each usable seat blocks. One young huddles
    at a time (the user's case: the one head rider the cabin cannot take)."""
    hull = hull or S.Hull(); cap = captain(hull)
    out = {'mouth': round(B.IN['opening']*B.K, 2), 'level': round(B.R['brim']['droop_from']*B.K, 2), 'edge': round(B.BRIM['radius']*B.K, 2)}
    for g in growths:
        row = {str(int(b)): huddle_seat(hull, cap, g, b) for b in bearings}
        for q in row.values():
            if q and q['usable']: q['blocks'] = huddle_blocks(hull, cap, g, q)
        out[g] = row
    return out


# ---- with worn hats (user 2026-11-04: a baby's hat easily clips the captain's face): whole posed meshes as column intervals
HAT_GAP = .3              # model units between whole meshes (body, hair, hats)


def intervals(sh, x, z, y):
    """Lowest and highest surface of the whole mesh per cell (one where the other is missing)."""
    u, t = sh.full('under', x, z, y), sh.full('top', x, z, y)
    return np.where(np.isfinite(u), u, t), np.where(np.isfinite(t), t, u)


def apart(sh, x, z, y, others, gap=HAT_GAP):
    si, sj, _ = sh.window(x, z); u, t = sh.under, sh.top
    lo, hi = np.where(np.isfinite(u), u, t)+y, np.where(np.isfinite(t), t, u)+y
    for cu, ct in others:
        cw, tw = cu[si, sj], ct[si, sj]; both = np.isfinite(lo) & np.isfinite(hi) & np.isfinite(cw) & np.isfinite(tw)
        if (both & (lo < tw+gap) & (hi > cw-gap)).any(): return False
    return True


def in_hull(hull, sh, x, z, y):
    """The whole mesh (hat brim included) stays on or over the hull's cloth, the body inside the opening."""
    si, sj, _ = sh.window(x, z); f = hull.field[si, sj]; u = sh.under+y; both = np.isfinite(f) & np.isfinite(u)
    return hull.cavity[si, sj][np.isfinite(sh.low)].all() and not (both & (u < f-.05)).any()


def cabin_hats(hull, scales, mirror=False):
    """Young wearing their hats in the basin before the captain, clear of her face over her paddle turn (-YAW..YAW), of the hull
    and of each other: [(growth, x, z)] or None. mirror: two equal young placed as a mirrored pair."""
    osh, (ox, oz, oy) = captain(hull); others = []
    for yaw in (-YAW, 0., YAW):
        t = captain_shape(1., yaw); others.append(intervals(t, ox, oz, t.rest(hull.field, ox, oz)))
    if mirror:
        s = scales[0]
        for yaw in (-20., 0., 20.):
            a, b = young_shape(s, yaw), young_shape(s, -yaw)
            for z in np.arange(-10, oz+.01, .25):
                for x in np.arange(1., 9.01, .25):
                    ya, yb = a.rest(hull.field, x, z), b.rest(hull.field, -x, z)
                    if ya is None or yb is None or not (in_hull(hull, a, x, z, ya) and in_hull(hull, b, -x, z, yb)): continue
                    if apart(a, x, z, ya, others) and apart(b, -x, z, yb, others) and apart(a, x, z, ya, [intervals(b, -x, z, yb)]):
                        return [(s, float(x), float(z)), (s, float(-x), float(z))]
        return None
    out = []
    for s in sorted(scales, reverse=True):
        best = None
        for yaw in (-20., 0., 20.):
            sh = young_shape(s, yaw)
            for x in np.arange(-9, 9.01, .5):
                for z in np.arange(-10, oz+.01, .25):
                    y = sh.rest(hull.field, x, z)
                    if y is None or not in_hull(hull, sh, x, z, y) or not apart(sh, x, z, y, others): continue
                    score = abs(z+6)+.2*abs(x)
                    if best is None or score < best[0]: best = (score, sh, x, z, y)
        if best is None: return None
        _, sh, x, z, y = best; out.append((s, float(x), float(z))); others.append(intervals(sh, x, z, y))
    return out


def cabin_limit(hull, n):
    """The largest growth at which n equal hatted young fit the basin (bisection; a pair is placed mirrored)."""
    lo, hi = .08, .45
    for _ in range(6):
        mid = round((lo+hi)/2, 3)
        if cabin_hats(hull, [mid]*n, mirror=n == 2) is None: hi = mid
        else: lo = mid
    return lo


HEAD_BAND = .5            # model units under the head's peak that still count as its flat top (export_hat_interactions HEAD_BAND)


def head_cap(hull):
    """The captain's bare head top: its peak above the brim face and the extent within HEAD_BAND of it, and where a hatted
    young of each growth rests on it (underside, fully supported)."""
    osh, (ox, oz, oy) = captain(hull); top = osh.full('top', ox, oz, oy)
    peak = float(top[np.isfinite(top)].max()); m = np.isfinite(top) & (top > peak-HEAD_BAND)
    out = dict(peak=round(peak, 2), x=[round(float(S.GRID.x[m].min()), 1), round(float(S.GRID.x[m].max()), 1)],
               z=[round(float(S.GRID.z[m].min()-oz), 1), round(float(S.GRID.z[m].max()-oz), 1)])
    for s in (.15, .20, .30):
        sh = young_shape(s); y = sh.rest(top, ox, oz+.5, overhang=True); si, sj, _ = sh.window(ox, oz+.5)
        ok = np.isfinite(sh.low) & np.isfinite(top[si, sj])
        out[str(s)] = dict(underside=round(y+sh.bottom, 2), supported=int(ok.sum()) == int(np.isfinite(sh.low).sum()))
    return out


# ---- own-hat birth (user 2026-11-04 feedback 8: one or two newborns straight into her own hat on the water; project design)
LABOR = 'boat_labor'      # the shared 12 s labour clock (LiveBirthGeometry.animationTick): frames 0-7 s one child's cycle
GEO = json.loads((S.ASSETS/'yukkuri_presentation/body_geometry.json').read_text(encoding='utf-8'))['variants']['marisa']
LIVE = json.loads((S.ASSETS/'yukkuri_presentation/family.json').read_text(encoding='utf-8'))['growth']['birth']['live']
GRAVITY = 1.28            # model units per tick squared: Minecraft's 0.08 blocks (marisa-hat-vessel delivery.gravity)
PUSHES = ((2.2, .7), (3.9, 1.), (10., .32))            # the next child's strain, second push and lead-in (seconds, contraction)


def marker(name): return S.body().clips[LABOR]['markers'][name]


def belly_after(born, count): return 1-.78*born/count  # LiveBirthGeometry.belly at full term


def labor_shape(belly, t, squeeze=0.): return S.Shape.posed(LABOR, t, 'teary', 1., 0., belly=belly, squeeze=squeeze)


def after_poses(): return tuple((round(float(t), 2), 0.) for t in np.arange(marker('exit'), 7.001, .4))   # release, lean, rest


def perch(sh, field, x, z):
    """The lift that sets her firm underside (body and hair, not the braid) on the field: swollen, her low side hair meets the
    basin wall before her body cloth meets the floor, and then she rests on it."""
    si, sj, _ = sh.window(x, z); f = field[si, sj]; both = np.isfinite(f) & np.isfinite(sh.firm)
    return float((f[both]-sh.firm[both]).max())


_LIFTS = {}


def seat_lift(hull, z, belly):
    """Her one height through the labour clip at this belly on the seat line at z: the highest perch over its poses."""
    key = (z, round(belly, 4))
    if key not in _LIFTS: _LIFTS[key] = max(perch(labor_shape(belly, t, sq), hull.field, 0., z) for t, sq in PUSHES+after_poses())
    return _LIFTS[key]


def mother(hull, z, belly, poses):
    """Her whole posed mesh at this belly on the seat line at z, at her seat lift: column intervals per pose."""
    key = (z, round(belly, 4), poses)
    if key not in _LIFTS: _LIFTS[key] = [intervals(sh, 0., z, seat_lift(hull, z, belly)) for t, sq in poses for sh in [labor_shape(belly, t, sq)]]
    return list(_LIFTS[key])


def sinks(hull, sh, x, z, y):
    """How far the body and hair (firm) and the whole mesh with the braid (under) dip below the hull's top."""
    si, sj, _ = sh.window(x, z); f = hull.field[si, sj]
    return tuple(round(float(np.max(np.where(np.isfinite(f) & np.isfinite(u), f-(u+y), -np.inf))), 2) for u in (sh.firm, sh.under))


def released(local):
    """A model-unit point of hers placed by boat_labor's exported root pose at the exit marker (LiveBirthGeometry.releasePose)."""
    who = S.body(); pose = {}
    for tr in who.clips[LABOR]['tracks']:
        if who.model['bones'][tr['bone']]['name'] == 'root': pose[tr['channel']] = P.sample(tr['keys'], marker('exit'))
    pv = np.array(who.model['bones'][who.bones['root']]['pivot'], float)
    return (P.euler(pose.get('rotation', [0, 0, 0]))@((np.asarray(local, float)-pv)*np.array(pose.get('scale', [1, 1, 1])))
            + pv+np.array(pose.get('position', [0, 0, 0])))


def exit_point(hull, z, belly, growth):
    """Where a newborn of this growth is free (hull frame, its feet): LiveBirthGeometry.localExit with the cabin front, its
    centre half its own width beyond her swollen outlet (the ground rule's clearance of her whole collision box would put it
    on the bow lip), her pose at the exit marker at her seat lift."""
    o = S.BELLY.Shape(body=GEO).swell([GEO['outlet']], belly)[0]; width = (GEO['bounds'][0][1]-GEO['bounds'][0][0])*growth
    p = released([0., max(.015*16, o[1]-GEO['height']*growth/2), o[2]-width/2])
    return np.array([p[0], p[1]+seat_lift(hull, z, belly), p[2]+z])


def flight(hull, a, b, growth, others):
    """Gravity from the exit a to the landing spot b (feet) in the most whole ticks that never rise above a (so it cannot pass
    over the brim): ticks, deepest dip of the whole hatted body into the hull, and whether it stays clear of `others`."""
    drop = a[1]-b[1]; ticks = max(1, int(math.floor(math.sqrt(2*max(drop, 0.)/GRAVITY))))
    sh = young_shape(growth); dip, free_ = -math.inf, True
    for k in range(1, 4*ticks+1):
        t = k/4; p = a+(b-a)*t/ticks; p[1] += GRAVITY/2*t*(ticks-t)
        dip = max(dip, sinks(hull, sh, p[0], p[2], p[1])[1]); free_ = free_ and apart(sh, p[0], p[2], p[1], others, gap=0.)
    return ticks, round(dip, 2), free_


def check_spots(hull, z, count, growth, spots):
    """Spots (x, z) for `count` newborns of this growth: each lands fully on the cloth, clear (HAT_GAP) of her later poses at
    the bellies after its birth and of the siblings before it, and falls there from its exit (at the belly before its birth)
    clear of her and of them. (ok, per child: exit, land, ticks, dip into the hull on the way, clear)."""
    sh = young_shape(growth); placed, rows = [], []
    for k, (x, zz) in enumerate(spots):
        y = sh.rest(hull.field, x, zz); belly = belly_after(k+1, count)
        if y is None or not in_hull(hull, sh, x, zz, y): return False, rows
        later = mother(hull, z, belly, (PUSHES if k+1 < count else ())+after_poses())+placed
        if k+1 < count: later += mother(hull, z, belly_after(count, count), after_poses())
        if not apart(sh, x, zz, y, later): return False, rows
        ex = exit_point(hull, z, belly_after(k, count), growth); land = np.array([x, y, zz])
        ticks, dip, clear_ = flight(hull, ex, land, growth, mother(hull, z, belly, after_poses()[:1])+placed)
        rows.append(dict(exit=[round(float(v), 2) for v in ex], land=[round(float(v), 2) for v in land], ticks=ticks, dip=dip, clear=clear_))
        if not clear_ or dip > SINK: return False, rows
        placed.append(intervals(sh, x, zz, y))
    return True, rows


def birth_spots(hull, z, count, growth):
    """The landing spots before her for `count` newborns of this growth that pass check_spots, mirrored about her line for two
    (the first on her braid side, +x), nearest the first exit's ground point; None when none do."""
    ex = exit_point(hull, z, 1., growth)
    cands = [(x, float(zz)) for x in (np.arange(0., 6.01, .25) if count == 2 else [0.]) for zz in np.arange(-10., z+.01, .125)]
    for x, zz in sorted(cands, key=lambda c: math.hypot(c[0], c[1]-ex[2])):
        spots = [(float(x), zz), (float(-x), zz)][:count]
        if check_spots(hull, z, count, growth, spots)[0]: return spots
    return None


def hat_birth(hull=None, z=None):
    """The own-hat birth on the captain's seat line: her seat lift (underside) by belly, her body and braid dip into the hull
    and her body's reach over the brim face, and for one and for two the largest newborn that lands clear, their fixed spots
    and, at the smallest, middle and largest allowed growth, the exits, drops and clearances."""
    hull = hull or S.Hull(); z = captain(hull)[1][1] if z is None else z; out = dict(seat_z=z)
    bellies = (1., belly_after(1, 2), belly_after(1, 1), 0.); dips, reach = {}, 0.
    out['underside'] = {b: round(seat_lift(hull, z, b)+labor_shape(b, marker('exit')).bottom, 2) for b in bellies}
    for b in bellies:
        for t, sq in PUSHES+after_poses():
            sh = labor_shape(b, t, sq); y = seat_lift(hull, z, b); d = sinks(hull, sh, 0., z, y)
            dips[b] = max(dips.get(b, d), d, key=lambda v: v[1])
            pts = sh.mesh(0., z, y)[sh.mask][:, :, :3].reshape(-1, 3); up = pts[pts[:, 1] > 0.]
            if len(up): reach = max(reach, float(np.hypot(up[:, 0], up[:, 2]).max()))
    out['mother_dip'] = dips; out['body_reach_over_brim'] = round(reach, 2)
    lo, hi = LIVE['min_scale'], LIVE['max_scale']
    for count in (1, 2):
        if birth_spots(hull, z, count, lo) is None: out[count] = None; continue
        a, b = lo, hi
        if birth_spots(hull, z, count, hi) is not None: a = hi
        while b-a > .005:
            mid = round((a+b)/2, 4)
            if birth_spots(hull, z, count, mid) is None: b = mid
            else: a = mid
        g = math.floor(a*200+1e-9)/200; spots = birth_spots(hull, z, count, g); row = dict(growth_max=g, spots=spots)
        for s_ in sorted({lo, round((lo+g)/2, 3), g}):
            row[s_] = dict(zip(('ok', 'children'), check_spots(hull, z, count, s_, spots)))
        out[count] = row
    return out


def rescue_reach(cap):
    """From the captain's seat, turning in place, her braid root to the water just outside the brim: the distance as a
    share of the braid's length (best bearing, and over the beam)."""
    osh, (ox, oz, oy) = cap; water, ring = -B.WATER*B.K, B.BRIM['radius']*B.K+.5; best, beam = 9e9, 9e9
    for yaw in range(0, 360, 5):
        root = np.array([ox, oy, oz])+turned(ROOT_AT, yaw)
        for bearing in range(0, 360, 5):
            a = math.radians(bearing); d = float(np.linalg.norm(root-[ring*math.cos(a), water, ring*math.sin(a)]))
            best = min(best, d)
            if bearing in (0, 180) and abs(((yaw+90) % 360)-180) <= 90: beam = min(beam, d)
    return dict(best=round(best, 2), best_share=round(best/CHAIN, 3), beam=round(beam, 2), beam_share=round(beam/CHAIN, 3),
                chain=round(CHAIN, 2), cradle_reach=round(S.braid_envelope()[0], 2))


def bounds(hull=None):
    """The captain's stern seat and the brim ring (blocks, hull frame) for the runtime bounds contract."""
    hull = hull or S.Hull(); cap = captain(hull); osh, (ox, oz, oy) = cap; hb = hat_birth(hull, oz)
    return dict(boarding_yaw=120.,
                load=dict(weight_coefficient=1., capacity_over_seat=1.05),
                captain_seat=dict(growth=1., x=round(ox/16, 4), y=round((oy+osh.bottom)/16, 4), z=round(oz/16, 4)),
                brim_ring=dict(radius=round(brim_ring()/16, 4)),
                seating=dict(young_max_growth=BASIN_YOUNG),
                hat_birth=dict(clip=LABOR, underside_by_belly=[[round(b, 2), round(y/16, 4)] for b, y in hb['underside'].items()],
                               **{str(n): dict(growth_max=hb[n]['growth_max'], spots=[[round(x/16, 4), round(z/16, 4)] for x, z in hb[n]['spots']])
                                  for n in (1, 2)}))


def tools():
    spec = importlib.util.spec_from_file_location('aquatic_tools', S.LORE/'aquatic_tools.py')
    T = importlib.util.module_from_spec(spec); spec.loader.exec_module(T); return T


def checks(gates=True):
    hull = S.Hull(); cap = captain(hull); osh, (ox, oz, oy) = cap; out = {}
    out['captain'] = dict(z=oz, underside=round(oy+osh.bottom, 2), top=round(oy+osh.bottom+osh.height, 2))
    babies = {}
    for s in (.15, BABY):
        placed = seat_young(hull, [s, s], cap)
        babies[s] = None if placed is None else [dict(x=x, z=z, underside=round(y+sh.bottom, 2), top=round(y+sh.bottom+sh.height, 2),
                                                      body_top=round(y+sh.bottom+sh.tall, 2)) for sh, x, z, y in placed]
    out['babies_below_mouth'] = babies
    out['body_column_limit'] = largest_young(hull, cap)
    out['basin_young_limit'] = BASIN_YOUNG
    out['brim_acts'] = brim_acts(hull); out['head_acts'] = head_acts(hull, cap)
    out['cabin_hats'] = dict(single=cabin_limit(hull, 1), pair=cabin_limit(hull, 2),
                             triple_010=cabin_hats(hull, [.1, .1, .1]) is not None, baby_020=cabin_hats(hull, [BABY]) is not None)
    out['hat_birth'] = hb = hat_birth(hull, oz)
    fails = [n for n in (1, 2) if hb[n] is None or not all(v['ok'] for k, v in hb[n].items() if isinstance(k, float))]
    if fails or max(d[0] for d in hb['mother_dip'].values()) > SINK: raise ValueError(f'hat birth fails: {fails} {hb["mother_dip"]}')
    out['head'] = head_cap(hull)
    out['rescue'] = rescue_reach(cap)
    wet = all(v['at'][n] > 0 for c in WATER_ACTS for s, v in out['brim_acts'][c].items() if s != 'facing' for n in v['at'])
    sunk = max([v['sink'] for c in out['brim_acts'].values() for s, v in c.items() if s != 'facing']
               + [v['sink'] for c in out['head_acts'].values() for v in c.values()])
    dry = not any(v['wet'] for c in out['head_acts'].values() for v in c.values())
    out['acts_gate'] = dict(tuft_wet_at_contacts=wet, worst_sink=sunk, head_dry=dry)
    if not (wet and sunk <= SINK and dry): raise ValueError(f'brim/head acts fail: {out["acts_gate"]}')
    if gates:
        # This directory's export.py by path: a bare `import export` finds scripts/export.py first (scene.py puts scripts/ ahead).
        spec = importlib.util.spec_from_file_location('hat_export', HERE/'export.py'); E = importlib.util.module_from_spec(spec); spec.loader.exec_module(E)
        T = tools(); lily = [E.gate_profile(bounds(hull))]; start = time.time()
        out['paddle'] = {n: {k: [v[0], round(float(v[1]), 2), round(float(v[2]), 2), round(float(v[3]), 2)] for k, v in T.gate_exported(n, lily).items()}
                         for n in ('boat_paddle', 'hat_brim_offer', 'boat_nudge_young')}
        out['clips'] = {n: T.body_clearance(n, lily, (-YAW, 0., YAW))[E.HULL_ID] for n in GATE_CLIPS}
        out['gate_seconds'] = round(time.time()-start, 1)
    return out


def main():
    ap = argparse.ArgumentParser(); ap.add_argument('--set', action='append', metavar='KEY=VALUE')
    ap.add_argument('--no-gates', action='store_true')
    ap.add_argument('--huddle', action='store_true', help='only the brim huddle seats (brim_huddle)'); args = ap.parse_args(); start = time.time()
    with B.override(B.parse_sets(args.set)):
        data = brim_huddle() if args.huddle else checks(not args.no_gates)
    for k, v in data.items(): print(k, json.dumps(v, ensure_ascii=False, separators=(',', ':'), default=float))
    print(f'{time.time()-start:.1f}s')


if __name__ == '__main__':
    main()
