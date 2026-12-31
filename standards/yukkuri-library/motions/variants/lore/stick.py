"""A held stick tossed up with the mouth so that it comes down upright (recipe `stick`, first used by grave_acts.py): its path starts at the posed lips and is
written as the clip's `props.item`, the keys the game draws a held stack by. Lengths in model units of a standard adult (9.6 high).
"""
import math
import numpy as np

TALL = 9.6


def lips(tools, model, tracks, t, skin):
    """Middle of the outer lip plane and the mouth's turn, as the game grips (pose/LipGrip)."""
    M = tools['palette'](model, tracks, t); R = tools['polar'](M[tools['bone_index'](model, 'face_mouth')][:3, :3])
    at = tools['posed'](M, skin)@R; low, high = at.min(0), at.max(0)
    return R@np.array([(low[0]+high[0])/2, (low[1]+high[1])/2, low[2]]), R


def toss_stick(tools, model, samples, tracks, c):
    """`props.item` of a clip that tosses the held stick up to stand in a heap: the stick's grip frame per sample, on `world_motion` (the ground
    she stands on), +Y toward its top end, the grip `grip` below it. Held crosswise it follows the lips until `release`; then its middle flies
    as anything thrown does (`fall`, units per second squared) while it turns `turns` times and a quarter end over end, and at `land` its foot
    meets the leaves. It slides `depth` into them along its own line, quivers about its foot and stands still at `free`: foot `side` to her side
    (+X), `hole` before her middle and `sunk` under the ground (above it when negative), in heights of a standard adult, leaning `lean` degrees
    away from her. The same place for every build; only the way there starts at its own lips."""
    s = c['stick']; skin = tools['skinned'](model, lambda n: n == 'face_mouth'); unit = lambda v: v/np.linalg.norm(v)
    lean = math.radians(c['lean']); stands = np.array([0, math.cos(lean), -math.sin(lean)]); half = s['length']/2
    foot = np.array([c['side'], -c['sunk'], -c['hole']])*TALL; fall = np.array([0, -s['fall'], 0])
    start, R = lips(tools, model, tracks, s['release'], skin); held = R[:, 0]; time = s['land']-s['release']
    speed = (foot+stands*(s['depth']+half)-start)/time-fall*time/2; slide = 2*s['depth']/-(speed+fall*time)[1]    # it comes to rest from the speed it lands with
    axis = unit(np.cross(held, stands)); whole = 2*math.pi*s['turns']+math.acos(held@stands); swing = whole/time/(2*math.pi*s['quiver'])
    rows, frame = [], None
    for t in samples:
        if t <= s['release']: L, R = lips(tools, model, tracks, t, skin); up, middle = R[:, 0], L
        else:
            q, after = t-s['release'], max(0., t-s['land'])
            left = max(0., whole*(1-q/time)) if not after else -swing*math.exp(-s['calm']*after)*math.sin(2*math.pi*s['quiver']*after)*(t < s['free'])
            up = stands*math.cos(left)-np.cross(axis, stands)*math.sin(left)
            middle = start+speed*q+fall*q*q/2 if not after else foot+stands*s['depth']*(1-min(1., after/slide))**2+up*half
        frame = tools['polar'](np.c_[np.cross(up, R[:, 2]), up, R[:, 2]]) if frame is None else tools['polar'](tools['aim'](frame[:, 1], up)@frame)  # the smallest turn from the last sample
        rows.append([t, *(middle+up*(half-s['grip'])), *tools['to_euler'](frame)])
    turned = tools['unwrap']([r[4:] for r in rows])
    keys = [[round(r[0], 8), *[round(float(v), 5) for v in (*r[1:4], *e)]] for r, e in zip(rows, turned)]
    stick_gate(tools, model, samples, tracks, keys, c, skin)
    return {'item': {'prop': 'held_item', 'bone': 'world_motion', 'keys': keys}}


def stick_line(tools, key, s):
    """Foot and top of the stick at one key."""
    up = tools['euler'](key[4:7])[:, 1]; grip = np.array(key[1:4]); return grip-up*(s['length']-s['grip']), grip+up*s['grip']


def stick_gate(tools, model, samples, tracks, keys, c, skin):
    """Fail the clip where the stick lies deeper in her body, hair or headwear than `deep` (how far forward it would have to move to be out;
    what is within the lips is not counted; hanging locks are printed only: a stick held crosswise lies through
    Patchouli's in every hold and pushes them aside), is further than `touch` from the lips that hold it, or swings through the ground."""
    s = c['stick']; V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
    parts = [p for p in model['parts'] if not p.get('anatomy') and not p['name'].startswith(('puff_', 'face_'))]
    pick = [i for p in parts for i in range(p['start'], p['start']+p['count'])]; names = [p['name'] for p in parts for _ in range(p['count']//3)]
    points = (np.c_[V[pick], np.ones(len(pick))], W[pick, 0].astype(int), W[pick, 1].astype(int), W[pick, 2:3])
    deep, away, low = {}, (0., 0.), math.inf
    for t, key in zip(samples, keys):
        A, B = stick_line(tools, key, s); L = lips(tools, model, tracks, t, skin)[0]; along = (B-A)/s['length']; low = min(low, A[1], B[1])
        if t <= s['release']:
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
    print(f"  stick on {model['id']}: lips at most {away[0]:.2f} from it ({away[1]:.2f}s), {low:.2f} over the ground, deepest {worst}", flush=True)
    loose = {p['name'] for p in parts if model['bones'][int(W[p['start'], 0])]['name'].startswith('hand_')}
    if away[0] > s['touch'] or low < s['thick'] or any(v[0] > s['deep'] for k, v in deep.items() if k not in loose): raise ValueError(f"{model['id']}: the stick runs through her or the ground or leaves her lips")
