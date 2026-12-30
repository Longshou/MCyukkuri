"""A held stick stood upright with the mouth alone (recipe `stick`, first used by grave_acts.py): its path is solved from the posed lips and
written as the clip's `props.item`, the keys the game draws a held stack by. Lengths in model units of a standard adult (9.6 high).
"""
import math
import numpy as np


def smooth(a, b, t):
    q = min(1., max(0., (t-a)/(b-a))); return q*q*(3-2*q)


def lips(tools, model, tracks, t, skin):
    """Middle of the outer lip plane and the mouth's turn, as the game grips (pose/LipGrip)."""
    M = tools['palette'](model, tracks, t); R = tools['polar'](M[tools['bone_index'](model, 'face_mouth')][:3, :3])
    at = tools['posed'](M, skin)@R; low, high = at.min(0), at.max(0)
    return R@np.array([(low[0]+high[0])/2, (low[1]+high[1])/2, low[2]]), R


def propped(foot, spec):
    """Slope (degrees) of a stick whose foot stands `foot` units before the hole and whose top lies on the edge of the heap."""
    slopes = [math.degrees(math.atan2(y+spec['thick'], foot+z)) for z, y in spec['heap'] if math.hypot(y, foot+z) <= spec['length']]
    return max(slopes)


def placed(tools, model, tracks, c, height):
    """The clip with the hole where this body's own lips meet the leaning stick while it bites and presses: `side` to her side (+X) and `hole`
    before her middle, in model units for the solver and in body heights for the game. Every build bites as low and reaches as far as it can."""
    s = c['stick']; skin = tools['skinned'](model, lambda n: n == 'face_mouth'); lean = math.radians(propped(0, s))
    held = [lips(tools, model, tracks, t, skin)[0] for t in np.arange(s['bite'], s['presses'][-1][1]+.15, .1)]
    side = float(np.mean([L[0] for L in held])); need = [-(L[2]+(L[1]-s['thick'])/math.tan(lean)-s['thick']/math.sin(lean)) for L in held]
    hole = (min(need)+max(need))/2+.1                              # a little ahead of the middle: she leans on it with her lips, not with her chin
    return dict(c, stick=dict(s, side=side, hole=hole), side=round(side/height, 4), hole=round(hole/height, 4))


def stand_stick(tools, model, samples, tracks, c):
    """`props.item` of a clip that stands the held stick up with the mouth alone: the stick's grip frame per sample, on `world_motion` (the ground
    she stands on), +Y toward its top end, the grip `grip` below it. Held crosswise she lays it down (`set_down`), bites it again at its end
    (`take`), swings the far end over until it lies on the heap (`swung`), lets the near end down (`down`), shoves it along the ground until it
    leans steep on the heap at the hole, bites it (`bite`), sinks it with her weight and draws it up from `straight` on until it leans no more than `lean`, then lets go (`free`; the lean left is put into the clip). What the lips hold or push
    follows the lips; nothing else moves it."""
    s = c['stick']; skin = tools['skinned'](model, lambda n: n == 'face_mouth'); at = lambda t: lips(tools, model, tracks, t, skin)
    chin = tools['skinned'](model, lambda n: 'body_surface' in n)
    drops = [at(a)[0][1]-at(b)[0][1] for a, b in s['presses']]; give = s['sunk']/sum(drops)      # how far the lips go down in each press
    unit = lambda v: v/np.linalg.norm(v); rows, frame, sunk, upright = [], None, 0., None
    drop = lambda foot, since, t: np.array([foot[0], foot[1]+(s['thick']-foot[1])*min(1., ((t-since)/.12)**2), foot[2]])   # it falls to the ground
    for t in samples:
        L, R = at(t)
        if t <= s['set_down']: up = R[:, 0]; foot = let = L-up*s['length']/2
        elif t <= s['take']: up = unit(R0[:, 0]*[1, 0, 1]); foot = drop(let, s['set_down'], t)
        elif t <= s['down']:
            q = smooth(s['swing'], s['swung'], t)
            far = np.array([s['side'], s['heap'][1][1]+s['thick']+.4*math.sin(math.pi*q), -s['hole']-s['heap'][1][0]])
            up = unit(taken*(1-q)+unit(far-L)*q+[0, .35*math.sin(math.pi*q), -.8*math.sin(math.pi*q)]); foot = let = L-up*s['bite_end']
            foot[1] = max(foot[1], s['thick']); slope = math.degrees(math.asin(up[1])); way = math.atan2(up[0], -up[2])
        else:
            foot = drop(let, s['down'], t); z = foot[2] if t <= s['down']+.12 else z
            if t <= s['bite']:                                      # shoved along the ground by what is in front of her
                low = tools['posed'](tools['palette'](model, tracks, t), chin); low = low[(abs(low[:, 0]-foot[0]) < 5) & (low[:, 1] < 1.8), 2]
                for _ in range(6):
                    lean = math.radians(propped(z+s['hole'], s))
                    z = max(-s['hole'], min(z, L[2]-s['thick']/math.sin(lean)+max(0, L[1]-s['thick'])/math.tan(lean), *(low-s['thick'])))
            else:
                sunk = max(sunk, give*sum(max(0., at(a)[0][1]-at(min(b, max(a, t)))[0][1]) for a, b in s['presses']))
            slope += (propped(z+s['hole'], s)-slope)*.35
            if s['straight'] <= t <= s['free']:                     # drawn up by the lips that hold it
                pull = math.degrees(math.atan2(L[1]-s['thick'], max(.02, -s['hole']-L[2]+s['thick'])))
                upright = max(upright or slope, slope+(min(pull, 90-s['lean'])-slope)*smooth(s['straight'], s['straight']+.12, t))
            lean = math.radians(upright or slope); turn = way*(1-smooth(s['down'], s['down']+.4, t))
            up = np.array([math.cos(lean)*math.sin(turn), math.sin(lean), -math.cos(lean)*math.cos(turn)])
            foot = np.array([foot[0]+(s['side']-foot[0])*smooth(s['down'], s['down']+.8, t), foot[1], z])-up*sunk
        if t <= s['set_down']: R0 = R
        if t <= s['swing']: taken = up
        frame = tools['polar'](np.c_[np.cross(up, R[:, 2]), up, R[:, 2]]) if frame is None else tools['polar'](tools['aim'](frame[:, 1], up)@frame)  # the smallest turn from the last sample
        rows.append([t, *(foot+up*(s['length']-s['grip'])), *tools['to_euler'](frame)])
    turned = tools['unwrap']([r[4:] for r in rows])
    keys = [[round(r[0], 8), *[round(float(v), 5) for v in (*r[1:4], *e)]] for r, e in zip(rows, turned)]
    stick_gate(tools, model, samples, tracks, keys, c, skin); c['lean'] = round(90-upright, 2)
    return {'item': {'prop': 'held_item', 'bone': 'world_motion', 'keys': keys}}


def stick_line(tools, key, s):
    """Foot and top of the stick at one key."""
    up = tools['euler'](key[4:7])[:, 1]; grip = np.array(key[1:4]); return grip-up*(s['length']-s['grip']), grip+up*s['grip']


def stick_gate(tools, model, samples, tracks, keys, c, skin):
    """Fail the clip where the stick lies deeper in her body, hair or headwear than `deep` (how far forward it would have to move to be out;
    what is within the lips is not counted; hanging locks are printed only: a stick held crosswise lies through
    Patchouli's in every hold and pushes them aside), or is further than `touch` from the lips that hold it."""
    s = c['stick']; V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
    parts = [p for p in model['parts'] if not p.get('anatomy') and not p['name'].startswith(('puff_', 'face_'))]
    pick = [i for p in parts for i in range(p['start'], p['start']+p['count'])]; names = [p['name'] for p in parts for _ in range(p['count']//3)]
    points = (np.c_[V[pick], np.ones(len(pick))], W[pick, 0].astype(int), W[pick, 1].astype(int), W[pick, 2:3])
    deep, away = {}, (0., 0.)
    for t, key in zip(samples, keys):
        A, B = stick_line(tools, key, s); L = lips(tools, model, tracks, t, skin)[0]; along = (B-A)/s['length']
        if t <= s['set_down'] or s['take'] <= t <= s['down'] or s['bite'] <= t <= s['free']:
            away = max(away, (float(np.linalg.norm(L-A-along*min(s['length'], max(0., (L-A)@along)))), t))
        P = tools['posed'](tools['palette'](model, tracks, t), points).reshape(-1, 3, 3); a, b, d = P[:, 0], P[:, 1], P[:, 2]
        det = (b[:, 1]-d[:, 1])*(a[:, 0]-d[:, 0])+(d[:, 0]-b[:, 0])*(a[:, 1]-d[:, 1]); ok = abs(det) > 1e-7; det = np.where(ok, det, 1)
        for q in np.arange(0, s['length']+.01, .5):
            x, y, z = A+along*q
            if np.linalg.norm([x, y, z]-L) < 1.5: continue
            u = ((b[:, 1]-d[:, 1])*(x-d[:, 0])+(d[:, 0]-b[:, 0])*(y-d[:, 1]))/det; v = ((d[:, 1]-a[:, 1])*(x-d[:, 0])+(a[:, 0]-d[:, 0])*(y-d[:, 1]))/det
            hit = np.nonzero(ok & (u >= 0) & (v >= 0) & (u+v <= 1))[0]
            if not len(hit): continue
            at = u[hit]*a[hit, 2]+v[hit]*b[hit, 2]+(1-u[hit]-v[hit])*d[hit, 2]
            for kind in {names[i] for i in hit}:                       # each part on its own: a brim over her face is a sheet, not a body
                own = np.sort(at[[names[i] == kind for i in hit]])
                if len(own) > 1 and own[0] < z < own[-1]:
                    deep[kind] = max(deep.get(kind, (0.,)), (round(float(z-own[0]), 2), round(t, 2), round(float(y), 1)))
    worst = sorted(((*v, k) for k, v in deep.items()), reverse=True)[:5]
    print(f"  stick on {model['id']}: lips at most {away[0]:.2f} from it ({away[1]:.2f}s), deepest {worst}", flush=True)
    loose = {p['name'] for p in parts if model['bones'][int(W[p['start'], 0])]['name'].startswith('hand_')}
    if away[0] > s['touch'] or any(v[0] > s['deep'] for k, v in deep.items() if k not in loose): raise ValueError(f"{model['id']}: the stick runs through her or leaves her lips")
