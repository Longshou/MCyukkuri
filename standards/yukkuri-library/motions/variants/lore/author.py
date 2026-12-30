"""World-setting motions, compiled per runtime model by contact-safe/author.py.

Each clip is a whole-body root transform sampled every `sample_seconds`: scale, rotation
(degrees, composed Rz*Ry*Rx as in the game), lift above the landed pose and an x/z shift,
both in model units. The caller lands every sample on the lowest visible point, so a lean
pivots on the floor instead of sinking into it. Forward is -Z (the face side); a negative
X rotation leans the head forward. Flourishes add rotation tracks to hand bones that carry a
true multi-bone braid chain (`braid_chain`), while non-Marisa single-bone appendages (sideburns,
cheek/front locks, Chen's tails, predator wings) are classified by `appendage_group` and driven
explicitly by recipe variants (`appendage_keys`) with clearance, water-depth and eye-occlusion
gates (`appendage_gate`). The hat clips (hat.py) move Marisa's braid and hat as well: Marisa's braid
waves, Reimu's sideburns flick, locks tremble in labor. Each clip
carries an expression timeline, resolved per model against its textures, and is compiled
only into the models that have every capability tag its `requires` names (recipe groups). See README.md and recipe.json.
"""
from fnmatch import fnmatch
from pathlib import Path
import hashlib, inspect, json, math, runpy
import numpy as np

ROOT = Path(__file__).resolve().parents[5]
TEXTURES = ROOT/'src/main/resources/assets/mcyukkuri/textures/entity'
# Deliberate whole-body turns beyond 12 degrees declare tilt_max and tilt_why per clip.
NEW_BRAID_CLIPS=('hat_brim_offer','hat_hop_up','water_bob_lunge','hat_slide_over','water_mouth_grip','water_hat_shake','water_hat_push','boat_nudge_young')
# Full and family exports use the same recipe revision.
RUNTIME_REVISION=json.loads((Path(__file__).parent/'recipe.json').read_text(encoding='utf-8'))['runtime_revision']
_BRAID_RESCUE=None
# Aquatic clip compilation and contact gates.
TOOLS=runpy.run_path(str(Path(__file__).resolve().parent/'aquatic_tools.py'))
# Braid chains laid by key poses with their tuft track and clearance gate (braid_keys.py), selected in recipe export_families.
BRAID_KEYS=runpy.run_path(str(Path(__file__).resolve().parent/'braid_keys.py'))
STICK=runpy.run_path(str(Path(__file__).resolve().parent/'stick.py'))


def smooth(x):
    x = min(1.0, max(0.0, x)); return x*x*(3-2*x)


def bump(x):
    """0 -> 1 -> 0 over x in [0, 1]."""
    return math.sin(math.pi*min(1.0, max(0.0, x)))**2


def lerp(a, b, q): return a+(b-a)*q


def squash(a, wide=.06, low=.1, deep=.04): return [1+wide*a, 1-low*a, 1+deep*a]


def times(scale, other): return [x*y for x, y in zip(scale, other)]


def hop(t, start, takeoff, land, end, height, crouch=1.):
    """Crouch, jump and land. Returns (scale, lift, air) for a small hop; `crouch` scales the take-off crouch."""
    if t < start or t >= end:
        return [1., 1., 1.], 0., 0.
    if t < takeoff:
        return squash(crouch*smooth((t-start)/(takeoff-start))), 0., 0.
    if t < land:
        air = (t-takeoff)/(land-takeoff); e = math.sin(math.pi*air)
        release = 1-smooth(air/.25)  # the crouch springs open at take-off
        return times(squash(crouch*release), [1-.04*e, 1+.1*e, 1-.03*e]), height*4*air*(1-air), e
    return squash(bump((t-land)/(end-land)), .05, .08, .03), 0., 0.


def stroke_beats(c):
    """Sukkiri strokes laid end to end, per segment [from, to, period_from, period_to, push_from, push_to]:
    (start, peak, end, push). A stroke pushes out over its first 40% and eases back; only whole strokes fit."""
    out = []
    for a, b, pa, pb, xa, xb in c.get('strokes', []):
        t = a
        while True:
            q = (t-a)/(b-a); period = lerp(pa, pb, q)
            if t+period > b+1e-9: break
            out.append((t, t+.4*period, t+period, lerp(xa, xb, q)))
            t += period
    return out


def push_at(t, c):
    p = keyed(t, c['push_keys']) if 'push_keys' in c else 0.
    for s, peak, e, x in stroke_beats(c):
        if s <= t <= e:
            p = max(p, x*(smooth((t-s)/(peak-s)) if t <= peak else 1-smooth((t-peak)/(e-peak))))
    return p


PUSH_SLICES = 13  # the lower ~40% of the soft body carries the stroke; the top, face and hat stay put


def push_tracks(model, c, height):
    """Project design (sukkiri, user-approved proposal): the father's lower-body stroke (`push_role: drive`) shears the
    lower soft-body slices and the rump forward with a little front-to-back effort stretch, no whole-body pitch; the
    partner (`take`) answers each stroke `push_delay` later with a small forward shove and a pressed squash. Push is in
    model units for a standard 9.2-unit body; keyed at the stroke beats only, so long acts stay small."""
    if 'strokes' not in c and 'push_keys' not in c:
        return []
    bones = {b['name']: i for i, b in enumerate(model['bones'])}
    d, delay, k = c['duration'], c.get('push_delay', 0.), height/9.2
    beats = {0., d} | {x for beat in stroke_beats(c) for x in beat[:3]}
    if 'push_keys' in c:
        a, b = c['push_keys'][0][0], c['push_keys'][-1][0]
        beats |= {key[0] for key in c['push_keys']} | {a+i*.04 for i in range(int((b-a)/.04)+1)}
    if c.get('loop') and delay:
        times = sorted({round((t+delay) % d, 6) for t in beats} | {0., d})
        p = [push_at((t-delay) % d, c) for t in times]
        p[-1] = p[0]
    else:
        times = sorted({round(min(d, t+delay), 6) for t in beats} | {0.})
        p = [push_at(max(0., t-delay), c) for t in times]
    rows = {}
    def put(name, channel, f):
        if name in bones:
            rows[(bones[name], channel)] = [[t, *[round(v, 5) for v in f(x)]] for t, x in zip(times, p)]
    if c.get('push_role', 'drive') == 'drive':
        for i in range(PUSH_SLICES):
            w = (1-i/PUSH_SLICES)**1.5
            put(f'soft_head_slice_{i}_bend', 'position', lambda x, w=w: [0, 0, -x*w*k])
        put('rump_sway', 'position', lambda x: [0, 0, -.7*x*k])
        put('body_stretch', 'scale', lambda x: [1, 1-.03*x/1.7, 1+.04*x/1.7])
    else:
        put('body_motion', 'position', lambda x: [0, 0, -.3*x*k])
        put('body_stretch', 'scale', lambda x: [1+.015*x/1.7, 1-.03*x/1.7, 1+.015*x/1.7])
    return [{'bone': bone, 'channel': channel, 'keys': keys} for (bone, channel), keys in rows.items()]


# One `rump_dance` cycle as (fraction of the cycle, sway): the rear swings out to one side, flicks back a little and out
# again there (左甩甩), crosses to the other side and does the same (右甩甩). -1 is the model's -X side, +1 its +X side.
DANCE_BEATS = ((0.0, -1.0), (0.11, -0.62), (0.22, -1.0), (0.5, 1.0), (0.61, 0.62), (0.72, 1.0), (1.0, -1.0))


def dance_keys(c):
    """The sway beats of the whole `rump_dance` loop as (seconds, sway) keys; a one-shot dance (`shake` [from, to] seconds) beats
    only between its tip-in and its sit-back."""
    a, b = c.get('shake', (0, c['duration']))
    n = c.get('cycles', 2); cyc = (b - a) / n
    return [(round(a + (k + f) * cyc, 6), v) for k in range(n) for f, v in (DANCE_BEATS if k == 0 else DANCE_BEATS[1:])]


def dance_sway(t, c):
    """Rear sway -1..1 of `rump_dance` at t: eased holds at each flick, a smooth crossing between the sides. A one-shot dance eases
    the rear out to its first side while it tips in and back to the middle while it sits back (`dance_in`)."""
    if 'shake' not in c:
        return keyed(t % c['duration'], dance_keys(c))
    return dance_in(t, c) * keyed(t, dance_keys(c))


def dance_in(t, c):
    """0 -> 1 over a one-shot dance's tip-in (0..shake[0]), 1 -> 0 over its sit-back (shake[1]..duration)."""
    a, b = c['shake']
    return smooth(t / a) * (1 - smooth((t - b) / (c['duration'] - b)))


# The hat boat's toilet lean (interactions/toilet-contact/recipe.json `boat_toilet`): forward onto her front, the rear raised over
# the brim. The one source of that pose: the boat rump dance (`base_pose`) holds its key at `base_tick` and shakes on top of it.
TOILET_CONTACT = ROOT/'standards/yukkuri-library/interactions/toilet-contact/recipe.json'


def toilet_pose(clip, tick):
    """The toilet-contact key [rx, ry, rz, sx, sy, sz, shift_x, shift_z] of `clip` at exactly `tick`."""
    keys = json.loads(TOILET_CONTACT.read_text(encoding='utf-8'))['clips'][clip]['keys']
    key = next(k for k in keys if k[0] == tick)
    return list(key[1:]) + [0, 0] if len(key) == 7 else list(key[1:])


def dance_pose_keys(c):
    """Expands the hair/tail poses of `rump_dance` onto its sway beats: a key list written as {"rest", "plus", "minus"} becomes
    one key per beat, the pose blended from rest toward `plus` (rear on +X) or `minus` (rear on -X) by the beat's sway, so every
    lock and tail keeps time with the body without a hand-timed key table."""
    beats = dance_keys(c)
    def blend(v, pose):
        far = pose['plus'] if v > 0 else pose['minus']
        if isinstance(far, list):
            return [round(r + (f - r) * abs(v), 4) for r, f in zip(pose['rest'], far)]
        return round(pose['rest'] + (far - pose['rest']) * abs(v), 4)
    def walk(x):
        if isinstance(x, dict):
            if set(x) == {'rest', 'plus', 'minus'}:
                return [[t, blend(v, x)] for t, v in beats]
            return {k: walk(v) for k, v in x.items()}
        return x
    return {**c, **{k: walk(c[k]) for k in ('hair_chain_keys', 'appendage_keys') if k in c}}


def rump_dance_tracks(model, samples, c, height):
    """Rump-swing tracks for `rump_dance`: drives `rump_sway` / `rump_roll` (and Chen's tail parent) plus
    face-pivoted `soft_head_slice_*_bend` (and `*_skin_anchor` where face decals are anchored) so the visible
    rounded rear swings prominently left and right while the face and hat stay steady; `rump_push_z` pushes the rear out."""
    rd = c.get('rump_dance')
    if not rd:
        return []
    bones = {b['name']: i for i, b in enumerate(model['bones'])}
    k_scale = height / 9.2
    tracks = []

    def wave(t):
        return dance_sway(t, c)

    if rd.get('rump_bones', True):
        sway_x = float(rd.get('rump_sway_x', 0.7)) * k_scale
        sway_y = float(rd.get('rump_sway_yaw', 12.0))
        roll_z = float(rd.get('rump_roll_z', 5.0))
        push_z = float(rd.get('rump_push_z', 0.0)) * k_scale
        # rump_lift_y raises the rear while it is pushed out (the aquatic dances: 屁股更翘), eased in with a one-shot dance's tip-in.
        lift_y = float(rd.get('rump_lift_y', 0.0)) * k_scale
        out = (lambda t: dance_in(t, c)) if 'shake' in c else (lambda t: 1.0)
        if 'rump_sway' in bones:
            bi = bones['rump_sway']
            pkeys = [[round(t, 8), round(sway_x * wave(t), 5), round(lift_y * out(t), 5), round(push_z * out(t), 5)] for t in samples]
            rkeys = [[round(t, 8), 0.0, round(sway_y * wave(t), 5), 0.0] for t in samples]
            pkeys[-1][1:] = pkeys[0][1:]
            rkeys[-1][1:] = rkeys[0][1:]
            tracks.append({'bone': bi, 'channel': 'position', 'keys': pkeys})
            tracks.append({'bone': bi, 'channel': 'rotation', 'keys': rkeys})
        if 'rump_roll' in bones:
            bi = bones['rump_roll']
            rkeys = [[round(t, 8), 0.0, 0.0, round(roll_z * wave(t), 5)] for t in samples]
            rkeys[-1][1:] = rkeys[0][1:]
            tracks.append({'bone': bi, 'channel': 'rotation', 'keys': rkeys})

    amp_low = float(rd.get('slice_amp_low', 10.5))
    amp_top = float(rd.get('slice_amp_top', 2.0))
    if amp_low > 0.0 or amp_top > 0.0:
        if 'origin_z' in rd:
            origin_z = float(rd['origin_z'])
        elif height < 5.0:
            origin_z = -1.45
        elif height > 11.5:
            origin_z = -2.17
        else:
            origin_z = -4.5
        fe = next((p for p in model['parts'] if p['name'] == 'face_eye_left'), None)
        uses_anchors = fe is not None and model['bones'][int(model['weights'][fe['start']][0])]['name'] == 'face_eye_left'
        is_house = bool(rd.get('house_features_lift', False))
        # Keep the face zone twist-free so mouth/eye decals never shear behind the curved cheek skin:
        # on tall beans (height > 11.5) the face sits high (h >= 0.65), so taper the rump below it and hold
        # amp_top across the face/crown; on standard and house bodies hold amp_low across the rump & face
        # (h <= 0.68) and taper smoothly across the upper forehead/scalp up to amp_top under the headwear.
        def slice_amp(h_norm):
            if height > 11.5:
                return lerp(amp_low, amp_top, smooth(h_norm / 0.62))
            cut = 0.86 if height < 5.0 else 0.80
            if h_norm <= cut:
                return amp_low
            return lerp(amp_low, amp_top, smooth((h_norm - cut) / (1.0 - cut)))
        headwear_follow = frozenset({
            'hat_follow', 'bow_knot', 'bow_left', 'bow_right',
            'chen_hat', 'patchouli_bonnet', 'alice_headband',
            'crown', 'chen_ear_left', 'chen_ear_right',
            'sideburn_left', 'sideburn_right',
        })
        for bi, bone in enumerate(model['bones']):
            bname = bone['name']
            if bname.startswith('soft_head_slice_'):
                pass
            elif uses_anchors and bname.endswith('_skin_anchor'):
                pass
            elif is_house and bname == 'features_lift':
                pass
            elif rd.get('hat_follow') and bname == 'hat_follow':
                pass  # the worn hat turns with the crown slice it sits on, so the bending body never swings into it
            elif not is_house and rd.get('headwear_follow') and bname in headwear_follow:
                pass  # headwear, crown and attached ears/sideburns turn with the scalp/back-hair slices so the swaying body never swings into them
            else:
                continue
            x, y, z = bone['pivot']
            h_norm = min(1.0, max(0.0, y / max(height, 1e-6)))
            amp = amp_top if bname == 'features_lift' else slice_amp(h_norm)
            rkeys, pkeys = [], []
            for t in samples:
                deg = amp * wave(t)
                ang = math.radians(deg)
                ca, sa = math.cos(ang), math.sin(ang)
                rkeys.append([round(t, 8), 0.0, round(deg, 5), 0.0])
                pkeys.append([round(t, 8),
                              round(ca * x + sa * (z - origin_z) - x, 5),
                              0.0,
                              round(-sa * x + ca * (z - origin_z) + origin_z - z, 5)])
            rkeys[-1][1:] = rkeys[0][1:]
            pkeys[-1][1:] = pkeys[0][1:]
            tracks.append({'bone': bi, 'channel': 'rotation', 'keys': rkeys})
            tracks.append({'bone': bi, 'channel': 'position', 'keys': pkeys})
    return tracks


def apply_rump_braid_follow(model, samples, tracks, c, height):
    """Keep a seated braid root riding with its temple slice during rump_dance so the swaying head never sweeps into it."""
    rd = c.get('rump_dance')
    if not rd or not rd.get('braid_root_follow'):
        return
    bones = {b['name']: i for i, b in enumerate(model['bones'])}
    bi = bones.get('hand_right')
    if bi is None or not any(p['name'] == 'braid_lock_root' for p in model['parts']):
        return
    amp_low = float(rd.get('slice_amp_low', 10.5))
    amp_top = float(rd.get('slice_amp_top', 2.0))
    if amp_low <= 0.0 and amp_top <= 0.0:
        return
    origin_z = float(rd['origin_z']) if 'origin_z' in rd else (-1.45 if height < 5.0 else -2.17 if height > 11.5 else -4.5)
    follow_y = float(rd.get('braid_root_follow_y', 8.0)) * (height / 9.6)
    h_norm = min(1.0, max(0.0, follow_y / max(height, 1e-6)))
    if height > 11.5:
        amp = lerp(amp_low, amp_top, smooth(h_norm / 0.62))
    else:
        cut = 0.86 if height < 5.0 else 0.80
        amp = amp_low if h_norm <= cut else lerp(amp_low, amp_top, smooth((h_norm - cut) / (1.0 - cut)))
    x, _, z = model['bones'][bi]['pivot']
    pkeys = []
    for t in samples:
        deg = amp * dance_sway(t, c)
        ang = math.radians(deg)
        ca, sa = math.cos(ang), math.sin(ang)
        pkeys.append([round(t, 8), round(ca * x + sa * (z - origin_z) - x, 5), 0.0, round(-sa * x + ca * (z - origin_z) + origin_z - z, 5)])
    pkeys[-1][1:] = pkeys[0][1:]
    tracks.append({'bone': bi, 'channel': 'position', 'keys': pkeys})
    for tr in tracks:
        if tr['bone'] == bi and tr['channel'] == 'rotation':
            for k in tr['keys']:
                k[2] = round(k[2] + amp * dance_sway(k[0], c), 5)
            break


def body_hull_gate(model, name, samples, tracks, c):
    """A seated hull clip (`body_hull_gate`: the depth allowed, model units): at every seat heading (each 45 degrees) her body (no braid,
    worn hat or cheek puffs) may not enter the hull deeper than her seated rest pose does by more than that; the toilet's own check.
    Prints the worst extra depth and how high the rump mark rises over the brim plane."""
    form = TOOLS['hull_forms'](model['units_per_block'])[0]
    pick = TOOLS['body_part'](model)
    body = TOOLS['skinned'](model, lambda n: pick(n) and not n.startswith('hand_'))
    mark = TOOLS['skinned'](model, lambda n: n == 'rounded_rump_mark')
    yaws = list(range(0, 360, 45)); n = len(yaws)
    def depth(M):
        d = TOOLS['clearance'](form, TOOLS['posed'](M, body), yaws).reshape(n, -1)
        return np.minimum(d.min(1), 0)
    rest = depth(TOOLS['palette'](model, [], 0))
    brim = (TOOLS['BOUNDS']['brim']['y'] - TOOLS['BOUNDS']['captain_seat']['y']) * model['units_per_block']
    worst, high = 0.0, -math.inf
    for t in samples:
        M = TOOLS['palette'](model, tracks, t)
        worst = max(worst, float((rest - depth(M)).max()))
        if len(mark[0]): high = max(high, float(TOOLS['posed'](M, mark)[:, 1].mean()) - brim)
    print(f'  {name} ({model["id"]}): body enters the hull {worst:.2f} deeper than seated (allowed {c["body_hull_gate"]}); '
          f'rump mark peaks {high:.2f} model units over the brim plane', flush=True)
    if worst > c['body_hull_gate']:
        raise ValueError(f'{model["id"]} {name}: the body enters the hull {worst:.2f} model units deeper than seated')


def curled(c):
    """Base pose of a body sitting low in the hat boat."""
    return [c['width'], c['height'], c['width']]


def keyed(t, keys):
    """Deliberate beats with eased holds, rather than one periodic wobble for every state."""
    if t <= keys[0][0]:return keys[0][1]
    for (a,x),(b,y) in zip(keys,keys[1:]):
        if t <= b:return lerp(x,y,smooth((t-a)/(b-a)))
    return keys[-1][1]


# Per-clip root poses: each clip id maps to the function that poses its body. The dispatcher below looks
# a clip up instead of walking the old if/elif chain, so a clip edit touches that clip's function alone.
CLIP_STATES = {}
PREFIX_STATES = []


def clip(*names):
    def register(function):
        for name in names:
            CLIP_STATES[name] = function
        return function
    return register


def clip_prefix(prefix):
    def register(function):
        PREFIX_STATES.append((prefix, function))
        return function
    return register


@clip('shelter_dig')
def clip_shelter_dig(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # One scrape a loop (recipe lore): lean and push in, drag back with the effort and a twist, upright again. The body is
    # the same with or without a braid; Marisa's braid keys (braid_keys.py) ride on it.
    lean = keyed(t, c['lean_keys']); drag = bump((t-.4)/.45)
    r = [c['pitch']*lean, c['twist']*drag, c['roll']*lean]
    s = squash(.5*drag, .05, .08, .03)
    shift[1] = -c['reach']*height*(lean-drag)
    return s, r, lift, shift


@clip('braid_eat')
def clip_braid_eat(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Braid to mouth (recipe lore): turn the braid side toward the food and lean in while the tuft curls onto it (pick), turn
    # back as it swings the food up before the face (lift) to the lips (mouth), a small chomp, then settle on eat's first pose.
    m = c['markers']; P, L, M = m['pick'], m['lift'], m['mouth']
    turn = keyed(t, [(0, 0), (P-.1, 1), (L, 1), (M-.1, .12), (d, 0)])
    lean = keyed(t, [(0, 0), (P-.1, 1), (L, 1), (M-.15, 0)])
    r = [keyed(t, [(0, 0), (P-.1, c['reach_pitch']), (L, c['reach_pitch']), (M-.15, -2), (M, c['bite_pitch']), (d, c['end_lean'])]),
         c['yaw']*turn, c['roll']*lean]
    effort = bump((t-(P-.2))/.45) if P-.2 <= t <= P+.25 else 0.
    chomp = bump((t-(M-.05))/.3) if M-.05 <= t <= M+.25 else 0.
    s = squash(effort, .02, .04, .02); s = times(s, squash(chomp, .015, .03, .015))
    return s, r, lift, shift


@clip('paper_pull')
def clip_paper_pull(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Bow to bite a folded sheet corner, brace with small loosening yaw twists, yank back on `tug` and settle upright.
    # Marisa's braid keys (braid_keys.py) press the bundle steady during the tug and return to rest.
    reach = keyed(t, [(0, 0), (.34, 1), (.72, .85), (.84, 0), (d, 0)])
    recoil = bump((t-.72)/.34) if .72 <= t <= 1.06 else 0.
    h = 1-.04*reach-.045*recoil
    sz = (h**-.5)*(1+.035*reach-.015*recoil)
    s = [1/(h*sz), h, sz]
    r = [keyed(t, [(0, 0), (.34, -7.2), (.68, -4.8), (.84, 3.8), (1.08, -1.0), (d, 0)]),
         keyed(t, [(0, 0), (.34, 0), (.48, -4.0), (.62, 4.2), (.78, -5.5), (.92, 3.2), (1.12, 0), (d, 0)]),
         keyed(t, [(0, 0), (.48, -1.2), (.62, 1.2), (.82, -2.0), (1.04, 0), (d, 0)])]
    shift[1] = height*keyed(t, [(0, 0), (.34, -.055), (.70, -.035), (.84, .055), (1.08, .012), (d, 0)])
    return s, r, lift, shift


@clip('paper_cover_under')
def clip_paper_cover_under(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Dip nose to catch the sheet edge, flip chin up to lift it, push forward under it on `drape` with a quick nestle.
    h = keyed(t, [(0, 1), (.36, .94), (.58, 1.04), (.78, .925), (1.06, .96), (d, 1)])
    w = h**-.5; s = [w, h, w]
    r = [keyed(t, [(0, 0), (.36, -7.2), (.58, 5.5), (.78, -5.8), (1.08, -2.5), (d, 0)]),
         keyed(t, [(0, 0), (.68, 0), (.82, 5.2), (.98, -4.5), (1.14, 2.0), (1.28, 0), (d, 0)]),
         keyed(t, [(0, 0), (.68, 0), (.82, 2.2), (.98, -2.0), (1.16, 0), (d, 0)])]
    shift = [height*keyed(t, [(0, 0), (.68, 0), (.82, .015), (.98, -.014), (1.16, 0), (d, 0)]),
             height*keyed(t, [(0, 0), (.36, -.045), (.58, .018), (.78, -.055), (1.08, -.02), (d, 0)])]
    return s, r, lift, shift


@clip('paper_cover_child')
def clip_paper_cover_child(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Stretch slightly upward to lift the mouth-held sheet clear, bow gently forward onto the baby's back at `drape`,
    # then withdraw upright with a warm reassuring nod; Marisa's free braid steadies the corner via braid_keys.
    reach = keyed(t, [(0, 0), (.36, .45), (.76, 1.0), (1.08, .22), (d, 0)])
    h = keyed(t, [(0, 1), (.36, 1.04), (.76, .93), (1.08, 1.00), (d, 1)])
    sz = (h**-.5)*(1+.04*reach)
    s = [1/(h*sz), h, sz]
    r = [keyed(t, [(0, 0), (.36, 2.2), (.76, -9.2), (1.08, -3.2), (1.28, -.8), (d, 0)]),
         keyed(t, [(0, 0), (.52, 0), (.76, -1.6), (1.04, 1.4), (1.26, 0), (d, 0)]),
         keyed(t, [(0, 0), (.52, 0), (.76, -1.0), (1.08, .7), (1.26, 0), (d, 0)])]
    shift = [0., height*keyed(t, [(0, 0), (.36, -.035), (.76, -.125), (1.08, -.025), (d, 0)])]
    return s, r, lift, shift


@clip('cold_shiver')
def clip_cold_shiver(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Drawn in (flatter, tucked) and shivering in small fast tremors (23 cycles / 2.4 s = 9.58 Hz) with two crisp shudder bursts per cycle.
    b1 = bump((t-.25)/.80) if .25 <= t <= 1.05 else 0.
    b2 = .85*bump((t-1.35)/.75) if 1.35 <= t <= 2.10 else 0.
    env = b1+b2
    phase = 2*math.pi*23*t/d
    trem = (.18 + .82*env)*math.sin(phase)
    h = .90 + .012*(1-math.cos(2*math.pi*t/d))/2 - .025*env
    w = 1 + (1-h)*.45
    s = [w, h, w]
    r = [-5.5-1.5*env, 1.4*trem, 1.6*math.sin(phase+.7)*(.18+.82*env)]
    shift = [.008*height*trem, -.020*height*(1+.25*env)]
    return s, r, lift, shift


@clip('cold_curl')
def clip_cold_curl(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Curling into the freeze (R5): shivers hard while tucking low (0..1.0), tremors weaken as stiffness locks in (1.0..1.75),
    # then freezes rigid (1.75..2.4) at the exact cold_stiff hold pose. Composed tilt <= 9.0 deg.
    tuck = keyed(t, [(0, 0), (.45, .45), (1.10, .82), (1.75, 1.0), (d, 1.0)])
    trem_env = keyed(t, [(0, .15), (.25, 1.0), (.95, .85), (1.45, .30), (1.75, 0.0), (d, 0.0)])
    freq = 9.0 - 3.0*tuck
    trem = trem_env*math.sin(2*math.pi*freq*t)
    h = 1.0 - .12*tuck
    w = 1 + (1-h)*.45
    s = [w, h, w]
    r = [-7.0*tuck - 1.2*trem_env, 1.8*trem, 1.6*trem_env*math.sin(2*math.pi*freq*t+.7)]
    shift = [.008*height*trem, -.024*height*tuck]
    return s, r, lift, shift


@clip('cold_stiff')
def clip_cold_stiff(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Frozen single-frame hold (R5): completely motionless at the exact end pose of cold_curl; zero breathing or wag.
    h = .88
    w = 1 + (1-h)*.45
    s = [w, h, w]
    r = [-7.0, 0.0, 0.0]
    shift = [0.0, -.024*height]
    return s, r, lift, shift


@clip('seize_rigid')
def clip_seize_rigid(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Non-yukkuri locked spasm (F8): motionless taut tall posture frozen askew mid-spasm, zero breathing or squash. Composed tilt 9.69 deg.
    s = [.94, 1.07, .94]
    r = [6.5, 11.5, 7.2]
    shift = [0.0, 0.0]
    return s, r, lift, shift


@clip('seize_tremble')
def clip_seize_tremble(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Non-yukkuri convulsive seizure tremor (F8): taut strained posture with two uneven spasm bursts per 1.2 s loop,
    # non-aliased jagged roll/yaw jerks and in-place jitter (never cowering or shrinking). Composed tilt <= 8.5 deg.
    tau = 2*math.pi*t/d
    b1 = bump((t-.08)/.52) if .08 <= t <= .60 else 0.
    b2 = .85*bump((t-.66)/.46) if .66 <= t <= 1.12 else 0.
    env = .30 + .70*(b1 + b2)
    spasm = (.50*math.sin(5*tau) + .35*math.sin(7*tau + .6) + .15*math.sin(9*tau + 1.4))*env
    roll_w = (.50*math.sin(5*tau + .5) + .35*math.sin(7*tau + 1.4) + .15*math.sin(9*tau + 2.3))*env
    yaw_w = (.45*math.sin(3*tau) + .40*math.sin(5*tau + .9) + .15*math.sin(7*tau + 1.8))*env
    h = 1.028 + .026*(b1 + b2) + .008*spasm
    w = h**-.5
    s = [w, h, w]
    r = [4.2 + 1.6*(b1 + b2) + 1.2*math.sin(5*tau + .2)*env, 15.5*yaw_w, .8 + 7.0*roll_w]
    shift = [.032*height*spasm, .010*height*(b1 - b2)]
    return s, r, lift, shift


@clip('cold_thaw')
def clip_cold_thaw(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Thawing out (R5): cracking tremor from the stiff pose (0..0.75), crisp lateral yaw shake-off (0.75..1.55),
    # bewildered dazed look (1.55..2.55), then a small relieved stretch with a lingering shiver back to neutral (2.55..3.6).
    crack_env = bump((t-.08)/.68) if .08 <= t <= .76 else 0.
    shake_env = bump((t-.72)/.82) if .72 <= t <= 1.54 else 0.
    shiver_env = bump((t-2.65)/.80) if 2.65 <= t <= 3.45 else 0.
    crack_trem = crack_env*math.sin(2*math.pi*8.5*t)
    shake_yaw = 18.0*shake_env*math.sin(2*math.pi*3.5*(t-.72))
    shake_roll = 3.2*shake_env*math.sin(2*math.pi*3.5*(t-.72)+.4)
    shiver_trem = shiver_env*math.sin(2*math.pi*7.5*t)
    h = keyed(t, [(0, .88), (.55, .91), (.85, .96), (1.15, 1.03), (1.55, .97), (2.25, .97), (2.85, 1.02), (3.25, .99), (d, 1.0)])
    w = 1 + (1-h)*.45
    s = [w, h, w]
    pitch = keyed(t, [(0, -7.0), (.55, -5.2), (.95, -1.5), (1.25, 2.0), (1.65, -1.2), (2.25, .8), (2.85, 1.6), (3.30, -.8), (d, 0.0)])
    daze_yaw = keyed(t, [(0, 0), (1.55, 0), (1.85, 9.5), (2.25, -8.5), (2.60, 0), (d, 0)])
    r = [pitch, daze_yaw + shake_yaw + 1.4*crack_trem + 1.2*shiver_trem,
         shake_roll + 1.4*crack_env*math.sin(2*math.pi*8.5*t+.6) + 1.1*shiver_env*math.sin(2*math.pi*7.5*t+.6)]
    shift = [.010*height*(crack_trem + .8*shiver_trem) + .018*height*shake_env*math.sin(2*math.pi*3.5*(t-.72)),
             height*keyed(t, [(0, -.024), (.75, -.016), (1.15, .005), (1.65, -.006), (2.55, -.004), (d, 0.0)])]
    return s, r, lift, shift


@clip('sumo_ready')
def clip_sumo_ready(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Ritual sumo ready stance: low wide squat leaning forward in a locked stare with two shiko-style stomp-sways per 1.6 s loop.
    w = 2*math.pi*t/d
    stomp_l = bump((t-.10)/.24) if .10 <= t <= .34 else 0.
    stomp_r = bump((t-.90)/.24) if .90 <= t <= 1.14 else 0.
    plant_l = bump((t-.32)/.26) if .32 <= t <= .58 else 0.
    plant_r = bump((t-1.12)/.26) if 1.12 <= t <= 1.38 else 0.
    plant = plant_l + plant_r
    sway = math.sin(w)
    h = .88 - .04*plant + .02*(stomp_l + stomp_r)
    wide = 1.07 + .03*plant - .015*(stomp_l + stomp_r)
    s = [wide, h, wide]
    r = [-6.8 - 1.5*plant, -6.5*sway, 4.4*sway]
    lift = .038*height*(stomp_l + stomp_r)
    shift = [-.055*height*sway, -.035*height*(1 + .3*plant)]
    return s, r, lift, shift


@clip('sumo_shove')
def clip_sumo_shove(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # One shove, cheek to cheek: sink back and wiggle the rear (0..launch), dart in with a small hop (..impact), flatten on the
    # other's face and strain in two swelling heaves (..give), burst through as it gives way and right itself. Both turn their heads
    # the same way (`turn`), so each lays its cheek on the other's and the noses pass, and the pressed fronts push each other up a
    # little (`rise`): leaning over instead, hair and hats meet long before the cheeks do. From impact to give only the heaves move
    # the front; where two such fronts meet, hair and all, is measured on this clip (side_profile press) and is the motor's touch (Clash).
    m = c['markers']; L, I, G, S = m['launch'], m['impact'], m['give'], m['settled']; M = (I+G)/2; d = c['duration']
    F, reach, fl, rise = c['front_ratio'], c['reach'], c['flatten'], c['rise']
    q = fl*keyed(t, [(0, 0), (I-.02, 0), (I+.06, 1), (I+.18, .62), (M, .92), (M+.1, .7), (G-.06, 1.15), (G+.06, 0), (d, 0)])
    up = keyed(t, [(0, 1), (L-.08, 1-c['crouch']), (L, 1-c['crouch']), (I-.03, 1.07), (I+.06, .95), (I+.18, .9), (M, .97), (M+.1, .89),
                   (G-.06, .95), (G+.08, 1.05), (G+.26, .95), (S, 1), (d, 1)])
    s = [(1+.62*q)*up**-.5, (1+.1*q)*up, (1-q)*up**-.35]
    strain = keyed(t, [(0, 0), (I+.04, 0), (I+.16, .5), (G-.1, 1), (G+.04, 0), (d, 0)])
    wiggle = math.sin(2*math.pi*t/(L*.52))*keyed(t, [(0, 0), (L*.3, 1), (L*.75, 1), (L, 0)])
    grind, shudder = math.sin(2*math.pi*(t-I)/.44), math.sin(2*math.pi*9*t)
    r = [keyed(t, [(0, 0), (L, 5), ((L+I)/2, -6), (I, .7*rise), (I+.1, rise), (M+.1, .8*rise), (G-.04, rise), (G+.1, -6), (G+.3, 2), (S, 0)]),
         c['wiggle']*wiggle + c['turn']*keyed(t, [(0, 0), (L, 0), (I-.02, 1), (G, 1), (G+.24, 0), (d, 0)]) + 1.5*strain*grind,
         2.2*wiggle + .8*shudder*strain]
    # The stretched front holds still on the other's face: what flattening takes off the front, the body behind it makes good.
    front = keyed(t, [(0, 0), (L, -c['draw_back']), (I, reach), (G-.02, reach), (G+.12, reach+c['follow']), (G+.34, .02), (S, 0)])
    shift = [.006*height*strain*shudder, -height*(front + F*(1-s[2])*keyed(t, [(0, 0), (L, 0), (I, 1), (G, 1), (G+.12, 0), (d, 0)]))]
    lift = height*(.05*bump((t-L)/(I-.02-L)) + .02*bump((t-G-.02)/.24))
    return s, r, lift, shift


@clip('sumo_win')
def clip_sumo_win(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Winner's proud pose: rise tall & puffed (0..0.28), victory hop (0.25..0.78), chin-up swagger hold (0.78..1.58), settle (1.58..2.0).
    tall = keyed(t, [(0, 0), (.26, 1), (1.55, 1), (d, 0)])
    hs, hlift, hair = hop(t, .22, .36, .66, .80, height*.16, .7)
    s = times([1 + .045*tall, 1 + .095*tall, 1 + .045*tall], hs)
    r = [keyed(t, [(0, 0), (.26, 7.0), (.50, 8.5), (.85, 6.5), (1.55, 6.5), (d, 0)]),
         keyed(t, [(0, 0), (.45, -8.0), (.85, -13.0), (1.25, 13.0), (1.58, -5.0), (d, 0)]),
         keyed(t, [(0, 0), (.75, 0), (.95, 4.0), (1.30, -4.0), (1.60, 1.5), (d, 0)])]
    lift = hlift
    shift = [height*keyed(t, [(0, 0), (.95, -.025), (1.30, .025), (1.65, 0), (d, 0)]),
             height*keyed(t, [(0, 0), (.26, -.03), (1.55, -.02), (d, 0)])]
    return s, r, lift, shift


@clip('braid_brim_lift', 'braid_brim_lower')
def clip_braid_brim_lift(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    s, r, lift, shift = BRAID_KEYS['state'](action, t, c)
    return s, r, lift, shift


@clip_prefix('braid_rescue_')
def clip_braid_rescue(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    global _BRAID_RESCUE
    if _BRAID_RESCUE is None:_BRAID_RESCUE=json.loads((ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/braid_rescue.json').read_text(encoding='utf-8'))
    r=list(_BRAID_RESCUE['root_rotation']);lift=_BRAID_RESCUE['root_lift']  # v4: root_pitch_degrees is 0, no whole-body tilt
    return s, r, lift, shift


@clip('braid_reach_low')
def clip_braid_reach_low(action, t, c, height):
    global _BRAID_RESCUE
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Project original (2026-10-18): the parent sinks her braid side toward an infant floating low beside the hull.
    # The pose is braid_rescue.json reach_lean (also the server's braid root), eased in over its ease_ticks and then held.
    if _BRAID_RESCUE is None:_BRAID_RESCUE=json.loads((ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/braid_rescue.json').read_text(encoding='utf-8'))
    lean=_BRAID_RESCUE['reach_lean'];q=smooth(t/(lean['ease_ticks']/20))
    s=[1+(v-1)*q for v in lean['scale']];r=[lean['pitch']*q,lean['yaw']*q,lean['roll']*q]
    lift=(lean['shift'][1]+_BRAID_RESCUE['reach_lean_lift'])*q;shift=[lean['shift'][0]*q,lean['shift'][2]*q]
    return s, r, lift, shift


@clip('boat_alarm_call', 'boat_answer_call')
def clip_boat_alarm_call(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q=keyed(t,[(0,.1),(.16,1),(.4,.55),(.75,.3),(d,.2)])
    s=[1+.03*q,1-.065*q,1+.025*q];r=[-3*q,keyed(t,[(0,0),(.25,-9),(.65,5),(d,0)]),0]
    return s, r, lift, shift


@clip('boat_alarm_wait')
def clip_boat_alarm_wait(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    q=keyed(t,[(0,.3),(.4,.6),(.8,.25),(1.2,.5),(2,.3)])
    s=[1.02,.95+.015*q,1.02];r=[-3,keyed(t,[(0,-10),(.55,-16),(1.05,8),(1.5,10),(2,-10)]),0]
    return s, r, lift, shift


@clip('boat_calm')
def clip_boat_calm(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q=1-smooth(t/d);s=[1+.025*q,1-.055*q,1+.02*q]
    r=[-3*q,keyed(t,[(0,-13),(.6,8),(1.4,-5),(2.3,3),(4,0)]),0]
    return s, r, lift, shift


@clip('water_hat_flip', 'water_held_breath')
def clip_water_hat_flip(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # The held hat pivots at a world-space rim contact. Keep the body frame
    # used by SelfRescueHatGeometry stable while the real braid does the work.
    s=[1.,1.,1.];r=[0.,0.,0.]
    return s, r, lift, shift


@clip('water_hat_grip')
def clip_water_hat_grip(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Mouth hold on the rim (project original): the head rides a few degrees low and eases back before the loop wraps, braids only touch.
    q=min(1,max(0,t/d));s=[1,1,1];r=[keyed(q,[(0,0),(.72,-6),(1,0)]),0,-3*math.sin(math.pi*q)**2]
    return s, r, lift, shift


@clip('water_hat_pull')
def clip_water_hat_pull(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q=min(1,max(0,t/d))
    progress=.58*smooth((q-.15)/.23)+.42*smooth((q-.62)/.23)
    pulse=lambda v:math.sin(math.pi*v)**2 if 0<v<1 else 0
    s=[1,1,1];r=[-7-3*progress,0,3*(pulse((q-.15)/.23)-pulse((q-.62)/.23))]
    return s, r, lift, shift


@clip('water_hat_over')
def clip_water_hat_over(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q=min(1,max(0,t/d))
    pulse=lambda v:math.sin(math.pi*v)**2 if 0<v<1 else 0
    s=[1,1,1];r=[-10+10*smooth((q-.42)/.58),0,-3*pulse((q-.08)/.34)]
    return s, r, lift, shift


@clip('hat_brim_offer')
def clip_hat_brim_offer(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project original: the captain settles her weight toward the near rim (the hull dip itself is the boat's).
    w=2*math.pi*t/d;lean=.72+.28*math.sin(w)
    s=[1+.04*lean,1-.06*lean,1+.03*lean];r=[-4.5*lean,3*math.sin(w+1),3*math.sin(w+.6)];shift[1]=-.3*lean
    return s, r, lift, shift


@clip('hat_hop_up')
def clip_hat_hop_up(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Crouch, spring, land compressed; HatBoarding supplies the arc so there is no lift here.
    a=keyed(t,[(0,0),(.3,1),(.4,-.5),(.55,-.2),(.62,.7),(.8,0)])
    s=squash(a,.065,.12,.045)
    r=[keyed(t,[(0,0),(.3,-4),(.42,-6),(.55,3),(.68,1),(.8,0)]),keyed(t,[(0,0),(.3,2),(.55,-2),(.8,0)]),0]
    return s, r, lift, shift


@clip('hop_leg')
def clip_hop_leg(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # The Hop action's one leg (every species): hat_hop_up's crouch and spring at a readable pace. Crouch to takeoff, the
    # stretched air pose up to land (held by the presentation for the physical airtime; the server owns the arc, no lift),
    # landing squash and recovery to settled. Pitch -5..+2, roll 0.
    m=c['markers'];tk,ld,st=m['takeoff'],m['land'],m['settled']
    a=keyed(t,[(0,0),(tk,1),(tk+.08,-.5),(ld,-.2),(ld+.08,.7),(st,0)])
    s=squash(a,.065,.12,.045)
    r=[keyed(t,[(0,0),(tk,-4),(tk+.1,-5),(ld,2),(ld+.12,1),(st,0)]),0,0]
    return s, r, lift, shift


@clip('water_bob_lunge')
def clip_water_bob_lunge(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # One darting surge up the dipped rim: squash, stretch, release; both ends match so it can repeat.
    a=keyed(t,[(0,.35),(.22,1),(.36,-.8),(.5,-.35),(.7,.35)])
    s=squash(a,.07,.14,.05)
    r=[keyed(t,[(0,1),(.22,-2),(.36,-8),(.52,-4),(.7,1)]),keyed(t,[(0,0),(.22,-3),(.4,4),(.7,0)]),keyed(t,[(0,0),(.22,-3),(.38,3),(.7,0)])]
    return s, r, lift, shift


@clip('hat_slide_over')
def clip_hat_slide_over(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # zuri-zuri: the belly presses on the rim and the body wriggles over it; HatBoarding keeps the lowest point supported.
    w=2*math.pi*t/.7;press=keyed(t,[(0,.3),(.2,1),(.9,1),(1.4,.1)])
    s=squash(press,.08,.15,.05)
    r=[-8*(1-smooth((t-.15)/1.2)),8*math.sin(w)*(1-smooth((t-.9)/.5)),3*math.sin(w+.8)*(1-smooth((t-1)/.4))]
    return s, r, lift, shift


@clip('water_mouth_grip')
def clip_water_mouth_grip(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project original: the mouth holds the brim, so the head rides back a little; breathing and a small tremble only.
    w=2*math.pi*t/d
    s=[1.03,.95+.012*math.sin(w),1.03];r=[5+1*math.sin(2*w),2*math.sin(w+.5),2*math.sin(w)]
    return s, r, lift, shift


@clip('water_hat_shake')
def clip_water_hat_shake(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    env=smooth(t/.15)*(1-smooth((t-1.0)/.2));sw=math.sin(2*math.pi*2.5*t);q=abs(sw)*env
    s=[1+.04*q,1-.05*q,1+.03*q];r=[keyed(t,[(0,0),(.15,2),(.6,-2),(1.2,0)]),14*env*sw,3*env*math.sin(2*math.pi*2.5*t+1.2)]
    return s, r, lift, shift


@clip('water_hat_push')
def clip_water_hat_push(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    a=keyed(t,[(0,.2),(.2,1),(.38,-.9),(.55,-.3),(.8,.2)])
    s=squash(a,.07,.13,.05)
    r=[keyed(t,[(0,0),(.2,2),(.38,-8),(.6,-3),(.8,0)]),keyed(t,[(0,0),(.2,-4),(.4,4),(.8,0)]),keyed(t,[(0,0),(.2,-3),(.4,4),(.8,0)])]
    return s, r, lift, shift


@clip('boat_nudge_young')
def clip_boat_nudge_young(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Project original: a short chest-first nudge at the child's back, never a lift.
    a=keyed(t,[(0,.2),(.18,.8),(.34,-.7),(.5,-.3),(.8,.2)])
    s=squash(a,.05,.1,.04)
    r=[keyed(t,[(0,0),(.18,1),(.34,-8),(.55,-3),(.8,-1)]),0,0]  # a small wind-up: at the stern seat her rear hair is at the lip
    shift[1]=keyed(t,[(0,0),(.18,0),(.34,-.9),(.6,-.3),(.8,0)])
    return s, r, lift, shift


@clip('hat_stumble')
def clip_hat_stumble(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    press=keyed(t,[(0,.15),(.10,1),(.25,.45),(.40,.85),(.65,.35),(.83,.65),(1.2,.15)])
    s=[1+.065*press,1-.16*press,1+.07*press]
    r=[-6*press,keyed(t,[(0,0),(.25,-5),(.6,4),(1.2,0)]),keyed(t,[(0,0),(.12,-4),(.36,3),(.65,-2),(1.2,0)])]
    return s, r, lift, shift


@clip('hat_jostle')
def clip_hat_jostle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    press=keyed(t,[(0,.4),(.16,1),(.32,.65),(.52,.95),(.76,.45),(1,.4)])
    s=[1+.075*press,1-.15*press,1+.06*press]
    r=[-9*press,keyed(t,[(0,-3),(.32,5),(.62,-4),(1,-3)]),keyed(t,[(0,-2),(.18,4),(.5,-3),(1,-2)])]
    return s, r, lift, shift


@clip('water_plunge')
def clip_water_plunge(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    impact=keyed(t,[(0,.1),(.12,1),(.28,.55),(.45,.2),(.6,.12)])
    s=[1+.10*impact,1-.22*impact,1+.08*impact]
    r=[keyed(t,[(0,-7),(.12,-9.5),(.28,4),(.44,9.5),(.6,6.5)]),
       keyed(t,[(0,0),(.14,-6),(.30,11),(.46,-9),(.6,3)]),
       keyed(t,[(0,-3.5),(.16,5.5),(.34,-4.5),(.50,3.5),(.6,-1.5)])]
    lift = keyed(t,[(0,.02),(.12,-.07),(.32,.04),(.50,-.02),(.6,.01)])*height
    return s, r, lift, shift


@clip('water_struggle')
def clip_water_struggle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Panicked in-place flail crying for help: uneven bobbing, head-up tilting and sputtering water-spit head-shakes
    # across the full loop (no dead pause), while braided/appendage forms slap via braid_keys/appendage_keys. Tilt <= 10.5 deg.
    bob = keyed(t, [(0, .35), (.22, -.5), (.44, .45), (.72, -.45), (.90, .48), (1.04, .5), (1.28, -.55), (1.6, .35)])
    effort = keyed(t, [(0, .2), (.22, .95), (.44, .3), (.72, .85), (.94, -.3), (1.06, .25), (1.28, 1.), (1.6, .2)])
    s = [1+.035*effort, .97-.04*effort, 1+.035*effort]
    r = [keyed(t, [(0, 6.5), (.22, 2.0), (.44, 8.0), (.72, 2.5), (.90, 7.8), (1.04, 7.5), (1.28, 1.5), (1.6, 6.5)]),
         keyed(t, [(0, -6), (.26, 12), (.54, -11), (.80, 10), (.92, -16), (1.04, 14), (1.18, -12), (1.42, 7), (1.6, -6)]),
         keyed(t, [(0, 3.0), (.22, -5.5), (.44, 4.0), (.72, -5.0), (.90, 3.8), (1.04, 3.5), (1.28, -6.0), (1.6, 3.0)])]
    lift = .06*height*bob
    return s, r, lift, shift


@clip('water_flail')
def clip_water_flail(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Panicked water flail (Swim, replacing the non-existent orderly swimming stroke): body bobs and tilts unevenly on the
    # water line in three frantic bursts (0.24 s, 0.68 s, 1.28 s) with a sputtering water-spit head-shake at 0.84-1.08 s;
    # Marisa's braid and non-Marisa appendages slap the surface via braid_keys/appendage_keys. Composed tilt <= 10.5 deg.
    bob = keyed(t, [(0, .3), (.24, -.55), (.44, .45), (.68, -.45), (.88, .52), (1.02, .55), (1.28, -.65), (1.6, .3)])
    slap = keyed(t, [(0, .15), (.24, 1.0), (.44, .2), (.68, .85), (.94, -.35), (1.06, .1), (1.28, 1.0), (1.6, .15)])
    s = [1+.035*slap, .975-.045*slap, 1+.035*slap]
    r = [keyed(t, [(0, 5.5), (.24, -1.5), (.44, 6.5), (.68, -.5), (.88, 7.5), (1.02, 7.0), (1.28, -2.0), (1.6, 5.5)]),
         keyed(t, [(0, -8), (.24, 11), (.48, -12), (.72, 10), (.86, -16), (.96, 15), (1.08, -14), (1.28, 13), (1.6, -8)]),
         keyed(t, [(0, 3.5), (.24, -6.0), (.44, 4.0), (.68, -5.0), (.88, 4.2), (1.00, 4.5), (1.28, -6.5), (1.6, 3.5)])]
    lift = .065*height*bob
    return s, r, lift, shift


@clip('water_gasp')
def clip_water_gasp(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    breath=keyed(t,[(0,.1),(.26,0),(.50,1),(.78,.15),(1.02,.05),(1.24,.65),(1.46,.1),(1.6,.1)])
    s=[1.025-.01*breath,.94+.05*breath,1.025-.01*breath]
    r=[keyed(t,[(0,2.5),(.28,1.5),(.50,9.0),(.80,2.0),(1.04,1.5),(1.24,6.5),(1.6,2.5)]),
       keyed(t,[(0,-3),(.42,4.5),(.86,-5.0),(1.26,3.5),(1.6,-3)]),
       keyed(t,[(0,-3.5),(.50,-1.5),(.92,-4.5),(1.24,-2.0),(1.6,-3.5)])]
    return s, r, lift, shift


@clip('water_recover')
def clip_water_recover(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    regain=smooth((t-1.5)/1.3)
    breath=keyed(t,[(0,0),(.22,.7),(.5,0),(.85,1),(1.2,0),(2.8,0)])
    s=[lerp(1.07,1,regain),lerp(.80,1,regain)+.035*breath,lerp(1.06,1,regain)]
    r=[lerp(-8,0,regain)-2*breath,keyed(t,[(0,0),(1.3,0),(1.7,-17),(2.1,10),(2.8,0)]),0]
    return s, r, lift, shift


@clip('boat_reassure')
def clip_boat_reassure(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    offer=keyed(t,[(0,0),(.4,.7),(.7,1),(1.25,.65),(1.7,.15),(2,0)])
    s=[1.025,.95-.025*offer,1.025];r=[-6*offer,3*offer,1.5*offer]
    return s, r, lift, shift


@clip('boat_paddle', 'boat_gather', 'boat_eat', 'boat_drink', 'boat_board', 'boat_toilet', 'boat_first_balance')
def clip_boat_paddle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    s = curled(c)
    phase = 2*math.pi*t/d
    if action == 'boat_first_balance':
        settle = 1-smooth(t/d)
        r = [-2, 12*bump((t-.7)/1.3), 7*settle*math.sin(phase*2)]
        s[1] -= .04*settle
    elif action == 'boat_toilet':
        # The boat has already selected the water-facing rear yaw.  This clip only lowers
        # the seated body there, keeping the face out of the child-care interaction.
        brace = .75+.25*math.sin(phase)
        r = [9*brace, 0, 0]; s = [1.02, c['height']-.035*brace, 1.05]
    elif action == 'boat_gather':
        reach = bump(t/d); r = [-7*reach, -9*reach, -3*reach]
        s[1] -= .025*reach
    elif action == 'boat_eat':
        chew = bump((t % .4)/.4); r[0] = -5-2*chew; s[1] -= .025*chew
    elif action == 'boat_drink':
        sip = bump(t/d); r[0] = -9*sip; r[2] = -2*sip; s[1] -= .02*sip
    else:
        s = [1.03, .94, 1.03]  # physical flight supplies lift; never double the arc
    return s, r, lift, shift


@clip('eat')
def clip_eat(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    q = bump((t % c['chew_seconds'])/c['chew_seconds'])
    r[0] = c['lean']+c['chew_nod']*q
    k = c['chew_squash']; s = [1+.6*k*q, 1-k*q, 1+.6*k*q]
    return s, r, lift, shift


@clip('joy_hop')
def clip_joy_hop(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    s, lift, e = hop(t, 0, .3, .75, .95, height*c['hop_ratio'])
    r[0] = c['look_up']*e
    if t >= .95:
        fade = (1-(t-.95)/(d-.95))**2
        r[2] = c['wiggle']*math.sin(2*math.pi*(t-.95)/.52)*fade
    return s, r, lift, shift


@clip('drink')
def clip_drink(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Two gentle tongue laps at the water on the original 0.8s sip rhythm.
    q = bump((t % c['sip_seconds'])/c['sip_seconds'])
    r[0] = c['lean'] + c['sip']*q
    s = [1+.012*q, 1-.022*q, 1+.012*q]
    shift = [0., -.02*height*q]
    return s, r, lift, shift


@clip('sleep')
def clip_sleep(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    b = (1-math.cos(2*math.pi*t/d))/2
    wide = 1+(1-c['height'])*.6-c['breath']*.3*b
    s = [wide, c['height']+c['breath']*b, wide]; r = [c['slump'], 0., c['tilt']]
    return s, r, lift, shift


def height_keys(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Storyboarded life beats (wake stretch, call_child, meal_content): eased height keys with a volume-keeping width,
    # an optional quiver while held at the top, forward reach (share of the body height, toward the face) and angle keys.
    h = keyed(t, c['height_keys'])
    if 'quiver' in c:
        a, b, amount, hz = c['quiver']
        if a <= t <= b: h += amount*math.sin(2*math.pi*hz*(t-a))*bump((t-a)/(b-a))
    # swell_keys: a uniform enlargement on top (puku).
    g = keyed(t, c['swell_keys']) if 'swell_keys' in c else 1.
    w = h**-.5; s = [w*g, h*g, w*g]
    # hops: [start, take-off, land, end, height ratio[, crouch]] crouch-spring-land hops on top (a bounding run or reflex pop).
    for a, takeoff, land, end, ratio, *crouch in c.get('hops', []):
        hs, hl, _ = hop(t, a, takeoff, land, end, height*ratio, *crouch)
        s = times(s, hs); lift += hl
    if 'snap' in c:
        a, b, depth = c['snap']
        if a <= t <= b:
            q = bump((t-a)/(b-a)); s = times(s, [1-.4*depth*q, 1-.2*depth*q, 1+depth*q])
    r = [keyed(t, c[k]) if k in c else 0. for k in ('pitch_keys', 'yaw_keys', 'roll_keys')]
    if 'reach_keys' in c: shift[1] = -keyed(t, c['reach_keys'])*height
    if 'sway_keys' in c: shift[0] = keyed(t, c['sway_keys'])*height
    return s, r, lift, shift


@clip('aquatic_hat_care')
def clip_aquatic_hat_care(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    shake = (1-smooth(t/.9))*math.sin(2*math.pi*t/.22)
    tidy = smooth((t-.6)/.5)*(1-smooth((t-1.8)/.6))
    r = [-2*tidy, 10*shake, -2*tidy]; s[1] = 1-.02*abs(shake)
    return s, r, lift, shift


@clip('nuzzle')
def clip_nuzzle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    w = math.sin(2*math.pi*c.get('rub_cycles', 1)*t/d)
    r = [c['lean'], c.get('rub_yaw', 0.)*w, c['rub']*w]; shift[0] = c['rub_shift']*height*w; s = [1., 1-.015*abs(w), 1.]
    return s, r, lift, shift


@clip('boat_carry_young')
def clip_boat_carry_young(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    r[0] = -6; s = [1.015, .97, c['depth']]
    return s, r, lift, shift


@clip('boat_be_carried', 'boat_prepare_carry', 'boat_release_carry')
def clip_boat_be_carried(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q = smooth(t/d) if action == 'boat_prepare_carry' else 1-smooth(t/d) if action == 'boat_release_carry' else 1
    # The tuck is a flatten with the hat leaning a little forward, away from a carrier biting the scruff behind it. The lean
    # stays small so the hold's own hang keeps the 12 degree budget; no yaw, which would swing the held scruff out of the bite.
    r[0] = c['tilt']*q
    k = c['tuck']*q; s = [1+.45*k, 1-k, 1+.45*k]
    return s, r, lift, shift


@clip('newborn_crawl', 'hat_walk')
def clip_newborn_crawl(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    phase = 2*math.pi*t/d
    s = [1.04, c['height'], 1.07]
    r = [c['lean'], 0., c['wobble']*math.sin(phase)]
    shift[1] = -c['push']*height*(.5+.5*math.sin(phase))
    return s, r, lift, shift


@clip('nest_harvest')
def clip_nest_harvest(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    reach = smooth(t/.55)*(1-smooth((t-1.25)/.55))
    r[0] = c['bend']*reach; s = [1+.025*reach, 1-.06*reach, 1+.025*reach]
    shift[1] = -.018*height*reach
    return s, r, lift, shift


@clip('nest_place')
def clip_nest_place(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    bend = bump(t/d)
    r[0] = c['bend']*bend; s[1] = 1-.08*bend
    return s, r, lift, shift


@clip('nest_spread')
def clip_nest_spread(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    sweep = math.sin(math.tau*t/d)
    r = [c['bend'], 8*sweep, 3*sweep]; s[1] = .94
    shift[0] = .025*height*sweep
    return s, r, lift, shift


@clip('nest_press')
def clip_nest_press(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    press = .5-.5*math.cos(4*math.pi*t/d)
    s = [1+.055*press, 1-.11*press, 1+.055*press]
    r[0] = -5*press
    return s, r, lift, shift


@clip('sing')
def clip_sing(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q = bump((2*t/d) % 1)
    r = [c['chin_up'], 0., c['sway']*math.sin(2*math.pi*t/d)]
    lift = c['bounce_ratio']*height*q; s = [1-.01*q, 1+.02*q, 1-.01*q]
    return s, r, lift, shift


@clip('sway')
def clip_sway(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    r = [c['chin_up'], 0., c['sway']*math.sin(2*math.pi*t/d)]
    return s, r, lift, shift


@clip('boat_rump_dance')
def clip_boat_rump_dance(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # The rump dance seated in the hat boat (user 12-01: 水生摇臀夸张些把脸埋进帽子里，屁股更翘朝外; 如果动作相似可以考虑合并): she
    # tips onto her front into the toilet's lean (toilet_pose, the shared source), face down in the hollow and rear up over the
    # brim, shakes it left-left right-right there (the rump tracks, dance_sway) with a little extra dip and body rock, and sits
    # back up. One shot: tip-in 0..shake[0], shakes, sit-back shake[1]..duration.
    base = toilet_pose(c['base_pose'], c['base_tick'])
    q = dance_in(t, c); p = dance_sway(t, c)
    r = [q * (base[0] + c.get('pitch_add', 0.0)), c.get('yaw', 4.0) * p, q * base[2] + c.get('roll', 2.0) * p]
    s = [1 + q * (x - 1) for x in base[3:6]]
    shift = [c.get('shift_x', 0.0) * height * p, q * base[7]]
    return s, r, lift, shift


@clip('rump_dance')
def clip_rump_dance(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Rump-shake dance shown with the back to the audience (八景 ケツ振り; the game turns the body round first, user 11-30
    # 「转身…稍微前倾突出左甩甩右甩甩」): a steady small forward lean so the rear sticks out, then the rear swings left with a
    # second flick there and right with a second flick (dance_sway), feet planted (no bounce, no squash), the whole body rocking
    # a little with the rear (yaw and roll in step with it); the rump tracks carry the big sideways swing.
    p = dance_sway(t, c)
    amp = c.get('amp', 1.0)
    r = [c.get('pitch', -9.0), c.get('yaw', 4.0) * amp * p, c.get('roll', 3.0) * amp * p]
    shift = [c.get('shift_x', 0.0) * amp * height * p, 0.0]
    return s, r, lift, shift


@clip('push')
def clip_push(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    back, out = c['windup_shift']*height, -c['lunge_shift']*height
    if t < .45:
        a = smooth(t/.45); shift[1] = back*a; r[0] = c['windup_lean']*a; s = [1+.03*a, 1-.06*a, 1+.02*a]
    elif t < .62:
        b = smooth((t-.45)/.17); shift[1] = lerp(back, out, b); r[0] = lerp(c['windup_lean'], c['lunge_lean'], b)
        s = [lerp(1.03, .98, b), lerp(.94, 1.02, b), lerp(1.02, 1.06, b)]
    else:
        q = smooth((t-.62)/(d-.62)); shift[1] = lerp(out, 0, q); r[0] = lerp(c['lunge_lean'], 0, q)
        s = [lerp(.98, 1, q), lerp(1.02, 1, q), lerp(1.06, 1, q)]
    return s, r, lift, shift


@clip('greet')
def clip_greet(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    if c.get('style') == 'genki':
        # Marisa: a big hop, a second skip and a proud chin-up; the braid waves above the head.
        if t < .6:
            s, lift, e = hop(t, 0, .12, .5, .6, height*c['hop_ratio']); r[0] = c['look_up']*.6*e
        elif t < .95:
            s, lift, e = hop(t, .6, .62, .85, .95, height*c['second_hop_ratio'])
        else:
            r[0] = c['look_up']*bump((t-.95)/(d-.95))
    else:
        # A readable anticipation: a deeper, slightly longer crouch springs into the hop, then the bow after landing.
        s, lift, _ = hop(t, 0, .28, .68, .83, height*c['hop_ratio'], c['crouch'])
        r[0] = c['bow']*bump((t-.86)/.5) if .86 <= t <= 1.36 else 0.
    return s, r, lift, shift


@clip('tremble')
def clip_tremble(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    w = math.sin(2*math.pi*c['shiver_hz']*t); k = c['shrink']
    r = [c['lean_back'], 0., c['shiver_roll']*w]; s = [1-.6*k, 1-k, 1-.6*k]; shift[0] = c['shiver_ratio']*height*w
    return s, r, lift, shift


@clip('droop')
def clip_droop(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    b = (1-math.cos(2*math.pi*t/d))/2; wide = 1+(1-c['height'])*.5
    s = [wide, c['height']-c['sigh']*b, wide]; r = [c['head_down'], 0., c['sway']*math.sin(2*math.pi*t/d)]
    return s, r, lift, shift


@clip('look_around')
def clip_look_around(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    T = c['turn']; keys = [(0, 0), (.6, -T), (1.6, -T), (2.4, T), (3.4, T), (d, 0)]
    for (t0, a0), (t1, a1) in zip(keys, keys[1:]):
        if t0 <= t <= t1:
            r[1] = lerp(a0, a1, smooth((t-t0)/(t1-t0))); break
    # At each side it cranes: a slow extra stretch with the chin slightly up while it holds the look.
    q = bump((t-.6)/1.0)+bump((t-2.4)/1.0); h = c['stand']+c['crane']*q
    s = [h**-.5, h, h**-.5]; r[0] = c['peer']*q
    return s, r, lift, shift


@clip('shake')
def clip_shake(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    fade = (1-t/d)**2; w = math.sin(2*math.pi*t/c['shake_seconds'])
    r[1] = c['turn']*w*fade; s = [1+.03*abs(w)*fade, 1-.03*abs(w)*fade, 1+.03*abs(w)*fade]
    return s, r, lift, shift


@clip('kin_hug_right', 'kin_nestle_left')
def clip_kin_hug(action, t, c, height):
    # Project design (MD-35): a cowed parent holds her own young against her cheek, and the young pressing to her (kin_nestle). The body
    # is authored by the keyed channels for a partner on model +X and mirrored for a partner on -X; `breaths` are slow swells
    # [start, end, share of the height] that both bodies of a pair keep on one clock. The limb that takes the young in is `curl_limb`.
    s, r, lift, shift = height_keys(action, t, c, height)
    for a, b, amount in c.get('breaths', []):
        q = amount*bump((t-a)/(b-a)); s = [s[0]*(1+.4*q), s[1]*(1+q), s[2]*(1+.4*q)]
    return s, [r[0], c['side']*r[1], c['side']*r[2]], lift, [c['side']*shift[0], shift[1]]


@clip('rain_huddle_left', 'rain_huddle_right')
def clip_rain_huddle_left(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project design (TODO 陆 14): pressed against a partner on its `side` (+1: toward +X, the body's right). A nestle opens each cycle (squash
    # low and wide, slide and lean into the partner), then the pressed hold with a shiver and a breath. The shiver is not
    # mirrored: two partners on one clip clock shiver in step. Pitch |lean| + roll + shiver roll stay under 12 degrees.
    # `shiver` scales the shiver (1 in the rain).
    side, nest = c['side'], c['nestle']
    press = c['hold']+(1-c['hold'])*bump(t/nest)
    hold = min(1., max(0., (t-nest)/(d-nest)))
    calm = 1-.5*smooth(hold)
    w = c.get('shiver', 1)*math.sin(2*math.pi*c['shiver_hz']*t)
    k, wide = c['squash']*press, c['widen']*press
    s = [1+wide, 1-k+c['breath']*math.sin(math.pi*hold)**2, 1+.4*wide]
    r = [c['lean'], 0., -side*c['roll']*press+c['shiver_roll']*w*calm]
    shift[0] = side*c['slide']*height*press+c['shiver_ratio']*height*w*calm
    return s, r, lift, shift


@clip('snuggle_right')
def clip_snuggle(action, t, c, height):
    # Project design (user 2026-12-24: a nuzzle without any squeezing of models): two stand side by side, turn to each other and rub
    # cheeks. The cheek is the pivot of everything: it is brought in once (`near_keys`) to a point straight beside the feet and only
    # slides up and down there, so the partner's skin is met and never entered whatever the partner's kind and size. `rub_keys` are the
    # strokes, up for the partner on the right while the other goes down; the body swings and stretches behind the cheek.
    # Cheek comes to cheek of another size too: a small one lifts its near side by leaning back (`lean`, degrees), a big one sinks down (`sink`, share of the height).
    side, near, rub = c['side'], keyed(t, c['near_keys']), c['side']*keyed(t, c['rub_keys'])
    swing = c['side']*keyed(t-c['swing_lag'], c['rub_keys'])
    h = 1+c['stretch']*rub-c['sink']*near+c['breath']*sum(bump((t-a)/(b-a)) for a, b in c['breaths'])
    s = [h**-.5, h, h**-.5]
    turn = keyed(t, c['turn_keys'])
    r = [c['pitch']*near, -side*(c['turn']*turn+c['swing_yaw']*swing), side*(c['swing_roll']*rub+c['lean']*near)]
    x, y, z = c['cheek']; angle = math.radians(c['turn'])
    cheek = TOOLS['euler'](r) @ (np.array(s)*[side*x, y, z])
    shift = [near*(side*(x*math.cos(angle)-z*math.sin(angle)+c['slide']*height)-cheek[0]), -near*(cheek[2]+c['root_z'])]
    return s, r, 0., shift


@clip('kid_brim_huddle')
def clip_kid_brim_huddle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project design (user 12-08, PD-09): a young seated on the hat boat's brim leans into its parent (on its `side`, +1: model +X,
    # its braid side, as it faces the way she faces, user 12-13) with its head tucked a little, breathing; a soft shiver comes only on the in-breath of the
    # breaths listed in `shudders` and fades out (never a constant tremble). Once a cycle it turns its face to her (her axis is
    # straight off its `side` on every huddle seat) and looks up, still leaning, then nestles back in. No shift: the seat never
    # slides along the brim; the whole clip sits `seat_drop` lower so its body rests on the brim under the hull's young seat lift
    # (HullBounds.SEAT_LIFT). Pitch + roll stay within 11 degrees.
    side, g, n = c['side'], c['glance'], c['nestle']; lift = -c['seat_drop']
    look = keyed(t, [(0, 0), (g['start'], 0), (g['up'], 1), (g['hold'], 1), (g['back'], 0), (d, 0)])
    snug = bump((t-n['start'])/(n['end']-n['start']))
    breath = math.sin(math.pi*t/c['breath_seconds'])**2
    env = sum(k*bump((t-a)/(b-a)) for a, b, k in c['shudders'])
    w = math.sin(2*math.pi*c['shiver_hz']*t); w2 = math.sin(2*math.pi*c['shiver_hz']*t+1.3)
    k = c['press']+n['press']*snug; wide = c['widen']*(1+n['press']/c['press']*snug)
    s = [1+wide+.4*c['breath']*breath+c['shiver_scale']*w*env, 1-k+c['breath']*breath-c['shiver_scale']*w*env,
         1+.6*wide+.4*c['breath']*breath+c['shiver_scale']*w*env]
    r = [lerp(c['tuck'], g['pitch'], look), -side*g['yaw']*look+c['shiver_yaw']*w2*env,
         -side*(c['roll']*(1-g['ease']*look)+n['roll']*snug)+c['shiver_roll']*w*env]
    return s, r, lift, shift


@clip('cower')
def clip_cower(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project design (TODO 陆 14 thunderstorm): flattened, leaning back from the open side and trembling; it rises a little to
    # peek out with a small look aside (yaw only), then a rumble flattens it again. Pitch back <= lean_back, roll <= 1.5.
    p0, p1 = c['peek_start'], c['peek_end']
    rise = keyed(t, [(0, 0), (p0, 0), (p0+.35, 1), (p1-.2, 1), (p1, 0), (d, 0)])
    flinch = bump((t-p1)/.35) if p1 <= t < p1+.35 else 0.
    k = c['flat']*(1-.6*rise)+.03*flinch
    trem = 1-.7*rise
    w = math.sin(2*math.pi*c['shiver_hz']*t)
    s = [1+.5*k, 1-k, 1+.4*k]
    glance = keyed(t, [(0, 0), (p0+.35, 0), (p0+.6, 1), (p1-.3, 1), (p1, 0), (d, 0)])
    r = [c['lean_back']*(1-.5*rise), c['glance']*glance, 1.5*w*trem]
    shift[0] = c['shiver_ratio']*height*w*trem
    return s, r, lift, shift


@clip('cover_hide')
def clip_cover_hide(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project design (WT-27 grass cover hiding): crouched deep and flat with chin tucked into the grass, shivering
    # tensely, then cautiously raising partway to peek left and right over the foliage before briskly ducking flat again.
    p0, p1 = c['peek_start'], c['peek_end']
    rise = keyed(t, [(0, 0), (p0, 0), (p0+.35, 1), (p1-.15, 1), (p1+.15, 0), (d, 0)])
    duck = bump((t-p1)/.35) if p1 <= t < p1+.35 else 0.
    k = c['flat']*(1-.55*rise)+.04*duck
    trem = 1-.75*rise
    w = math.sin(2*math.pi*c['shiver_hz']*t)
    b = c['breath']*math.sin(2*math.pi*c['breath_hz']*t)*(1-.5*rise)
    s = [1+.52*k-.4*b, 1-k+b, 1+.45*k-.4*b]
    scan = keyed(t, [(0, 0), (p0+.30, 0), (p0+.65, -1), (p0+1.00, -1), (p0+1.45, 1), (p1-.10, 1), (p1+.12, 0), (d, 0)])
    pitch = c['tuck_pitch']*(1-rise)+c['peek_pitch']*rise-2.0*duck
    r = [pitch, c['glance']*scan, c['peek_roll']*scan+1.6*w*trem]
    shift[0] = c['shiver_ratio']*height*w*trem
    return s, r, lift, shift


@clip('sunbathe')
def clip_sunbathe(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Project design (art-dir-life 晒太阳): settles flat in the winter sun, face a little up and eyes closed, slow breaths and a
    # soft sway, then rounds back up warm. Pitch up <= chin_up, roll <= sway.
    settle = keyed(t, [(0, 0), (c['settle'], 1), (d-c['rise'], 1), (d, 0)])
    k = c['flat']*settle
    b = math.sin(2*math.pi*t/c['breath_seconds'])
    s = [1+.55*k, 1-k+c['breath']*settle*b, 1+.45*k]
    r = [c['chin_up']*settle, 0., c['sway']*settle*math.sin(2*math.pi*t/c['sway_seconds'])]
    return s, r, lift, shift


@clip('brood')
def clip_brood(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    b = (1-math.cos(2*math.pi*t/d))/2
    s = [1-c['breath']*.3*b, 1+c['breath']*b, 1-c['breath']*.3*b]
    r = [c['look_down'], 0., c['rock']*math.sin(2*math.pi*t/d)]
    return s, r, lift, shift


@clip('labor')
def clip_labor(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # The shared 140-tick cycle: brace, first push, a held half-emerged child while
    # catching breath, final push, then 48 ticks of relief. Retain the recoil at birth.
    # v26: pitch stays at or under 8 degrees; effort is squash, a small forward shift (-Z), shiver and the face.
    # Frames 0..7 s are one child's cycle, 7..12 s the lead-in of labour signs (restless shuffle, three pains).
    a = keyed(t, c['effort_keys']); k = c['brace']; cycle = c['cycle_seconds']
    s = [1+.5*k*a, 1-k*a, 1+.5*k*a]
    r[0] = keyed(t, c['pitch_keys'])
    shiver = a*math.sin(2*math.pi*9*t)
    shift[0] = c['shiver_ratio']*height*shiver; r[2] = 1.2*shiver
    shift[1] = -c['push_shift']*height*a
    if t >= c['omen_start']:
        fade = smooth((t-c['omen_start'])/.5)*(1-smooth((t-d+.6)/.6)); w = 2*math.pi*c['restless_hz']*(t-c['omen_start'])
        r[1] = c['restless_yaw']*math.sin(w)*fade; shift[0] += c['restless_shift']*height*math.sin(2*w)*fade
    elif t >= c['birth_seconds']:
        breath = bump(((t-c['birth_seconds'])/.8) % 1)*bump((t-c['birth_seconds'])/(cycle-c['birth_seconds']))
        s = [1-.012*breath, 1+.024*breath, 1-.012*breath]
    return s, r, lift, shift


def soft_labour(t, c, height):
    """Her soft body pressing: lower and wider under a press, taller for a breath; each time something comes free she shakes and it dies away."""
    frame = 20*t; k = lambda name: keyed(frame, c[name]) if name in c else 0.
    press, rise = c['brace']*k('press'), k('rise')
    s = [1+.5*press-.45*rise, 1-press+rise, 1+.5*press-.45*rise]
    shake = c['jelly']*sum(much*math.sin(2*math.pi*c['jelly_hz']*since)*math.exp(-since*c['jelly_fade']) for at, much in c['jelly_at'] if (since := (frame-at)/20) > 0)
    s = [s[0]-.6*shake, s[1]+shake, s[2]-.6*shake]
    breath = k('pant')*bump(c.get('pant_hz', 0)*t % 1); s = [s[0]-.4*breath, s[1]+breath, s[2]-.4*breath]
    tremble = k('tremble')*math.sin(2*math.pi*9*t)
    return s, [k('pitch'), 0., tremble], 0., [height*.005*tremble, 0.]


@clip('labor_squeezed')
def clip_labor_squeezed(action, t, c, height):
    s, r, lift, shift = soft_labour(t, c, height)
    return [v*c.get(side, 1.) for v, side in zip(s, ('width', 'height', 'width'))], r, lift, shift


@clip('postpartum_squeezed')
def clip_postpartum_squeezed(action, t, c, height):
    """She gets her breath back, and nothing else: deep breaths that grow calm, sunk a little and up again."""
    f = min(20*t, 160.); s, r, lift, shift = soft_labour(min(t, 2.4), c, height)
    phase = (1.4*f-.35*f*f/80)/20 if f < 80 else 4.2+.7*(f-80)/20       # from quick breaths to breaths half as quick
    breath = keyed(f, c['rest_pant'])*bump(phase % 1); low = .03*smooth((f-8)/16)*(1-smooth((f-60)/60))
    return [s[0]+.5*low-.4*breath, s[1]-low+breath, s[2]+.5*low-.4*breath], [keyed(f, c['rest_pitch']), r[1], r[2]], lift, shift


@clip('midwife')
def clip_midwife(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    k = c['crouch']
    s = [1+.5*k, 1-k, 1+.5*k]; r[0] = c['lean']
    if .3 <= t < 4.6: r[0] += c['nod']*bump(((t-.3)/.8) % 1)
    if 4.3 <= t < 5.3:  # meet the actual newborn, with no invented entity movement
        e = bump((t-4.3)/1.0); lift = .02*height*e; r[0] -= 3*e
    if 5.3 <= t < 6.5:
        e=bump((t-5.3)/1.2);w = math.sin(2*math.pi*(t-5.3)/.8)*e
        r[2] = c['rub']*w; shift[0] = .015*height*w
    return s, r, lift, shift


@clip('postpartum')
def clip_postpartum(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    a = keyed(t, [(0,0),(.8,1),(3.2,1),(5.8,.4),(d,0)])
    h = lerp(1, c['slump'], a); s = [lerp(1, 1+(1-c['slump'])*.5, a), h, lerp(1, 1+(1-c['slump'])*.5, a)]
    r[0] = c['start_pitch']*(1-smooth(t/.8))+c['head_down']*a
    if t >= 3.2:
        r[0] += c['look_up']*bump((t-3.2)/(d-3.2))
        r[1] = c['look_young']*bump((t-3.2)/(d-3.2))
    breath = bump((t/1.2) % 1)*a
    s[1] += .025*breath;s[0] -= .01*breath;s[2] -= .01*breath
    # Project original: she nuzzles the newborn (すーりすーり, wiki E06), then licks it once (extending EH08's lick-to-stimulate care).
    n = c['nuzzle']
    if n['start'] <= t < n['end']:
        q = (t-n['start'])/(n['end']-n['start']); e = bump(q); w = math.sin(2*math.pi*n['hz']*(t-n['start']))
        shift[0] = n['shift']*height*w*e; r[1] += n['yaw']*w*e; r[2] = n['roll']*w*e; s[1] += .01*e
    l = c['lick']
    if l['start'] <= t < l['end']:
        q = (t-l['start'])/(l['end']-l['start']); pulse = bump((q*l['licks']) % 1)*bump(q)
        shift[1] = -l['forward']*height*pulse; r[0] += l['pitch']*pulse
    return s, r, lift, shift


@clip('first_wake')
def clip_first_wake(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    cu, st = c['curl'], c['stretch']
    if t < .5:
        s = [1+(1-cu)*.5, cu, 1+(1-cu)*.5]; r[2] = 6
        if t < c['land_seconds']:  # landed wet: a quick squash before curling up (project original)
            q = 1-smooth(t/c['land_seconds']); s = [s[0]*(1+.09*q), s[1]*(1-(1-c['land'])*q), s[2]*(1+.09*q)]
    elif t < .9:
        a = smooth((t-.5)/.4); s = [lerp(1+(1-cu)*.5, .97, a), lerp(cu, st, a), lerp(1+(1-cu)*.5, .97, a)]; r[2] = lerp(6, 0, a)
    elif t < 1.5:
        a = smooth((t-.9)/.25); s = [lerp(.97, 1, a), lerp(st, 1, a), lerp(.97, 1, a)]
        r[2] = c['wobble']*math.sin(2*math.pi*(t-.9)/.3)*(1-(t-.9)/.6)
    else:
        r[2] = 0.
    return s, r, lift, shift


@clip('birth_slip')
def clip_birth_slip(action, t, c, height):
    return [keyed(t, [(row[0], row[k]) for row in c['spring']]) for k in (1, 2, 3)], [0., 0., 0.], 0., [0., 0.]


@clip('first_wake_late')
def clip_first_wake_late(action, t, c, height):
    """Flat for a moment, one small bounce, one that is hardly one, then it lies and breathes; it wakes when it has slept on."""
    if t >= c['sleep_on']+.5: return clip_first_wake(action, t-c['sleep_on'], c, height)
    lift = flat = 0.
    for start, long, high, squash in c['hop']:
        if start <= t < start+long: x = (t-start)/long; lift = high*height*4*x*(1-x)
        flat += squash*max(0., 1-abs(t-start+.05)/.11)
    flat += -.06*max(0., 1-abs(t-.3)/.15)+.1*max(0., 1-abs(t-.9)/.15)+.05*smooth((t-.7)/.5)
    breath = .015*math.sin(2*math.pi*t/2.2)*smooth((t-1)/.4); wide, tall = (keyed(t, [(row[0], row[k]) for row in c['spring']]) for k in (1, 2))
    # Then it curls as the waking one does.
    q = smooth((t-c['sleep_on'])/.4); s = [(1+.5*flat-.5*breath)*wide, (1-flat+breath)*tall, (1+.5*flat-.5*breath)*wide]
    return [lerp(v, end, q) for v, end in zip(s, (1+(1-c['curl'])*.5, c['curl'], 1+(1-c['curl'])*.5))], [0., 0., 6*q], lift, [0., 0.]


@clip('boat_drift')
def clip_boat_drift(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    s = curled(c); lift = c['bob']*(1+math.sin(2*math.pi*t/d))/2  # bob up from the seat, never into it
    r = [c['pitch']*math.sin(4*math.pi*t/d+1), c['glance']*bump((t-2.2)/1.0) if 2.2 <= t <= 3.2 else 0., c['roll']*math.sin(2*math.pi*t/d)]
    return s, r, lift, shift


@clip('boat_steady')
def clip_boat_steady(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    s = curled(c); r = [c['pitch']*math.sin(2*math.pi*t/.75), 0., c['roll']*math.sin(2*math.pi*t/.5)]
    return s, r, lift, shift


@clip('boat_shelter')
def clip_boat_shelter(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Project design (user 12-08, PD-09): instead of boat_drift while a young huddles on the brim at her non-braid side (model -X),
    # between her strokes home: upright, turned a little to it and looking down, she only breathes, on kid_brim_huddle's clock
    # (same length and breaths); when the young looks up at her (its `glance`) she bows a little further to it and back (a bow
    # only: turning would swing the side it leans on). No bob, sway or roll, so that side stays put; `seat_shift` (model units,
    # x z) sets her toward her braid side so that side lies where her strokes hold it (their `anchor`). Pitch stays within
    # 5 degrees.
    a = c['answer']; ans = keyed(t, [(0, 0), (a['start'], 0), (a['down'], 1), (a['hold'], 1), (a['back'], 0), (c['duration'], 0)])
    shift = list(c['seat_shift'])
    breath = math.sin(math.pi*t/c['breath_seconds'])**2
    s = [c['width']+.4*c['breath']*breath, c['height']+c['breath']*breath, c['width']+.4*c['breath']*breath]
    r = [c['look_down']+a['pitch']*ans, c['turn'], 0.]
    return s, r, lift, shift


@clip('boat_call')
def clip_boat_call(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    q = bump((2*t/d) % 1)
    s = [1., c['rise']+.02*q, 1.]; r = [c['chin_up'], 0., c['sway']*math.sin(2*math.pi*t/d)]; lift = c['bounce_ratio']*height*q
    return s, r, lift, shift


@clip('boat_brood')
def clip_boat_brood(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    s = curled(c); lift = c['bob']*(1+math.sin(2*math.pi*t/d))/2; r[2] = c['rock']*math.sin(2*math.pi*t/d)
    return s, r, lift, shift


@clip('boat_labor')
def clip_boat_labor(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    base = curled(c); k = c['brace']; cycle = c['cycle_seconds']
    r[0] = keyed(t, c['pitch_keys'])
    if t < c['birth_seconds'] or t >= c['omen_start']:
        a = keyed(t,c['effort_keys'])
        s = [base[0]+.5*k*a, base[1]-k*a, base[2]+.5*k*a]
        shiver = a*math.sin(2*math.pi*9*t); shift[0] = c['shiver_ratio']*height*shiver
        shift[1] = -c['push_shift']*height*a
        if t >= c['omen_start']:  # lead-in afloat: a restless sway in the hat
            fade = smooth((t-c['omen_start'])/.5)*(1-smooth((t-d+.6)/.6)); w = 2*math.pi*c['restless_hz']*(t-c['omen_start'])
            r[1] = c['restless_yaw']*math.sin(w)*fade; r[2] = 2*math.sin(w+.5)*fade
    else:
        # Lean over the newborn that dropped into the basin straight before her, and come back (no turn).
        e = bump((t-c['birth_seconds'])/(cycle-c['birth_seconds'])); s = base
        s[1]+=.015*bump(((t-c['birth_seconds'])/.8)%1)*e
        r = [keyed(t, c['pitch_keys'])+c['tuck_lean']*e, 0., 0.]
    return s, r, lift, shift


@clip('bereaved')
def clip_bereaved(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    if t < 1.6:  # frozen, sinking a little: the blank stare
        a = smooth(t/.4); s = [1+c['sink']*.5*a, 1-c['sink']*a, 1+c['sink']*.5*a]
    elif t < 2.4:  # the wail rises
        a = smooth((t-1.6)/.4); s = [lerp(1+c['sink']*.5, 1-.01, a), lerp(1-c['sink'], 1+c['wail_rise'], a), lerp(1+c['sink']*.5, 1-.01, a)]
        r[0] = c['wail_chin']*a
    else:  # sobbing, head down, settling back to rest at the end
        fade = 1-smooth((t-4.3)/.7); u = smooth((t-2.4)/.5)
        w = math.sin(2*math.pi*c['sob_hz']*(t-2.4))
        s = [1-.01*fade, 1+(c['wail_rise']*(1-u)-c['sob']*abs(w)*u)*fade, 1-.01*fade]
        r[0] = (c['wail_chin']*(1-u)+c['head_down']*u)*fade; r[2] = 1.5*w*u*fade
    return s, r, lift, shift


@clip('hat_cradle')
def clip_hat_cradle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    lift = c['bob']*(1+math.sin(2*math.pi*t/d))/2; r[2] = c['sway']*math.sin(2*math.pi*t/d)
    return s, r, lift, shift


@clip('think')
def clip_think(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # No-hands body thinking: slow tilt to one side, paused pondering hold with a gentle look up and breath sway,
    # small contemplative sway to the other side, then settle upright for a seamless loop; no emotional squash.
    roll = keyed(t, [(0, 0), (.45, c['tilt']), (1.15, c['tilt']), (1.55, c['sway_tilt']), (1.75, c['sway_tilt']), (d, 0)])
    roll += .6*math.sin(2*math.pi*(t-.45)/.7)*bump((t-.45)/.7) if .45 <= t <= 1.15 else 0.
    yaw = keyed(t, [(0, 0), (.45, c['turn']), (1.15, c['turn']), (1.55, c['sway_turn']), (1.75, c['sway_turn']), (d, 0)])
    pitch = keyed(t, [(0, 0), (.45, c['look_up']*.75), (.85, c['look_up']), (1.15, c['look_up']*.75), (1.55, c['look_up']*.5), (1.75, c['look_up']*.4), (d, 0)])
    h = 1 + c['stretch']*keyed(t, [(0, 0), (.45, 1), (1.15, 1), (1.55, .6), (1.75, .5), (d, 0)])
    w = h**-.5; s = [w, h, w]; r = [pitch, yaw, roll]
    shift[0] = c['sway']*height*keyed(t, [(0, 0), (.45, 1), (1.15, 1), (1.55, -.65), (1.75, -.65), (d, 0)])
    return s, r, lift, shift


@clip('nervous')
def clip_nervous(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Grounded uneasy fidget (PD-31, HD-04): no high-frequency tremble or hopping; slow cautious left-pause-right glance
    # with subtle uneasy breathing and slight hesitant weight shift, keeping combined pitch+roll well under 6 degrees.
    glance_u = keyed(t, [(0, 0), (.38, 1), (.86, 1), (1.2, 0), (1.58, -1), (2.06, -1), (d, 0)])
    breath = math.sin(2 * math.pi * c['breath_cycles'] * t / d)
    k = c['shrink'] + c['breath_amp'] * (1 - breath) * .5
    s = [1 + .35 * k, 1 - k, 1 + .35 * k]
    shift[0] = c['sway_units'] * glance_u
    r = [c['tuck_pitch'] + .5 * breath, c['glance'] * glance_u, c['tilt'] * glance_u]
    return s, r, lift, shift


@clip('proud')
def clip_proud(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Chest puffed by a vertical stretch with only a slight lean back, hold, then settle with a small overshoot.
    if t < .5:
        a = smooth(t/.5)
    elif t < 1.5:
        a = 1.
    else:
        a = 1-smooth((t-1.5)/.5)
    k = c['stretch']*a; r = [c['lean_back']*a+c['chin_up']*bump((t-.5)/1.0), 0., 0.]
    s = [1-.3*k, 1+k, 1-.3*k]
    if t >= 1.5: e = bump((t-1.5)/.5); s = [s[0]*(1+.03*e), s[1]*(1-.04*e), s[2]*(1+.03*e)]
    return s, r, lift, shift


@clip('joy_jump')
def clip_joy_jump(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    def leap(t0, tk, tl, te, h):
        if t < t0 or t >= te: return None
        if t < tk:
            a = smooth((t-t0)/(tk-t0)); return squash(a, .09, .17, .06), 0., 0.
        if t < tl:
            air = (t-tk)/(tl-tk); e = math.sin(math.pi*air); release = 1-smooth(air/.2)
            return times(squash(release, .09, .17, .06), [1-.06*e, 1+.14*e, 1-.05*e]), h*4*air*(1-air), e
        return squash(bump((t-tl)/(te-tl)), .08, .14, .05), 0., 0.
    got = leap(0, .22, .62, .8, height*c['hop_ratio']) or leap(.8, 1.0, 1.4, 1.6, height*c['second_hop_ratio'])
    if got: s, lift, e = got; r[0] = c['look_up']*e
    return s, r, lift, shift


@clip('sulk')
def clip_sulk(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Turned away and a little sunk; one slow sob per cycle heaves the body up, dips it and turns it further away (no shudder).
    a, b = c['sob']; q = bump((t-a)/(b-a)) if a <= t <= b else 0.
    s = [c['width'], c['height'], c['width']]
    r = [c['head_down']+c['sob_dip']*q, c['turn']+c['sob_turn']*q, c['tilt']]
    lift = c['sob_lift']*height*q
    return s, r, lift, shift


@clip('hide_face')
def clip_hide_face(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Crouched with the front pushed into the box: shorter in depth, wider, a gentle nose-down pitch
    # (the rear reads as raised from the squash), and a wiggle made of yaw, a touch of roll and a
    # small push-in pulse rather than a big pitch swing.
    w = 2*math.pi*c['wiggle_hz']*t; sw = math.sin(w)
    r = [c['lean']+c['wiggle']*sw, c['yaw']*sw, c['roll']*math.sin(w+1)]
    s = [c['width']*(1+.012*sw), c['height']*(1-.01*sw), c['depth']]
    shift = [c['sway']*height*sw, -c['push']*height*(1+.2*math.sin(w+.6))]
    return s, r, lift, shift


@clip('beg')
def clip_beg(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Low eager crouch, body wide and flat: each bounce is a small forward hop with a slight rise
    # and a total pitch of only a few degrees; the pleading look comes from the face.
    q = bump((t % c['bounce_seconds'])/c['bounce_seconds']); k = c['crouch']*(1-.55*q)
    r = [c['lean']+c['lean_bounce']*q, 0., c['sway']*math.sin(2*math.pi*t/d)]
    s = [1+.5*k, 1-k, 1+.5*k]; lift = c['bounce_ratio']*height*q
    shift = [0., -c['hop_shift']*height*q]
    return s, r, lift, shift


@clip('bow')
def clip_bow(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # `repeat` dips share the clip evenly, each one the 1.2 s bow's down / hold / up beats scaled to its share (the nod preset).
    n = c.get('repeat', 1); p = d/n; u = (t-p*min(int(t/p), n-1))*(1.2/p)
    if u < .45: a = smooth(u/.45)
    elif u < .65: a = 1.
    else: a = 1-smooth((u-.65)/.55)
    r[0] = c['bow']*a; k = c['squash']*a; s = [1+.5*k, 1-k, 1+.5*k]; shift[1] = -c['push']*height*a
    return s, r, lift, shift


@clip('lunge_ram')
def clip_lunge_ram(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Base ram (project design; wiki home invasion / defence pushes N1, F15, F07): crouch and draw back (wind-up), dart forward
    # stretched with a small hop (launch..impact), flatten on the near contact face (impact..hold: the front stays where the dart
    # left it, the body behind it squeezes forward, so nothing passes the surface), spring back with a small recoil hop, settle.
    # Travel is the motor's; the clip's forward shift stays within the body. Pitch -8..+4, roll 0.
    m = c['markers']; L, I, S = m['launch'], m['impact'], m['settled']; R = I+c['hold']; B = (R+S)/2
    cr, st, fl, F = c['crouch'], c['stretch'], c['flatten'], c['front_ratio']
    front = -c['lunge']-st*F  # the dart's farthest front, held through the flatten (fractions of the height, -Z forward)
    s = [keyed(t, [(0, 1), (L, 1+.5*cr), (I-.04, 1-.3*st), (I, 1+.6*fl), (R, 1+.6*fl), (B, .99), (S, 1)]),
         keyed(t, [(0, 1), (L, 1-cr), (I-.04, 1-.3*st), (I, 1+.4*fl), (R, 1+.4*fl), (B, 1.02), (S, 1)]),
         keyed(t, [(0, 1), (L, 1+.4*cr), (I-.04, 1+st), (I, 1-fl), (R, 1-fl), (B, 1+.3*st), (S, 1)])]
    r[0] = keyed(t, [(0, 0), (L, c['windup_lean']), (I-.04, c['dart_lean']), (I, c['impact_lean']), (R, c['impact_lean']), (B, c['recoil_lean']), (S, 0)])
    shift[1] = height*keyed(t, [(0, 0), (L, c['draw_back']), (I-.04, front+st*F), (I, front-fl*F), (R, front-fl*F), (B, c['recoil']), (S, 0)])
    lift = height*(c['dart_hop']*bump((t-L)/(I-.04-L)) + c['recoil_hop']*bump((t-R)/(S-R)))
    return s, r, lift, shift


@clip('glass_press')
def clip_glass_press(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    # Face squashed on a pane (project design): an eager rise and small draw-back, lean in until the face meets the glass
    # (launch..contact), squash flat against it with one slow extra push (contact..impact: the front stays on the pane, the body
    # behind it squeezes in, a physical squash), then peel back with a small sticky stretch and settle (impact..settled).
    # Travel is the motor's (GlassPress, from the same RamContact front sweep); the clip's forward shift stays within the body.
    m = c['markers']; L, C, I, S = m['launch'], m['contact'], m['impact'], m['settled']
    fl, F, st = c['flatten'], c['front_ratio'], c['stretch']
    p0, p1 = c['push_window']
    q = keyed(t, [(0, 0), (C, 0), (C+.2, 1), (I, 1), (I+.3, 0), (S, 0)])*fl + c['push']*(bump((t-p0)/(p1-p0)) if p0 <= t <= p1 else 0.)
    up = keyed(t, [(0, 1), (L, 1+st), (C, 1), (I, 1), (I+.3, 1+.5*st), (S, 1)])
    s = [1+.6*q, (1+.25*q)*up, 1-q]
    r[0] = keyed(t, [(0, 0), (L, c['rise_lean']), (C, c['lean']), (I, c['lean']), (I+.3, c['peel_lean']), (S, 0)])
    a = keyed(t, [(0, 0), (L, -c['draw_back']), (C, c['reach']), (I, c['reach']), (S, 0)])
    shift[1] = -height*(a + q*F)
    return s, r, lift, shift


@clip('bin_nose_in')
def clip_bin_nose_in(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    if c.get('braid_rummage'):
        # Appendage trash-bin rummage (Marisa braid, Chen tail, or two-lock rim brush/pat): stops at the bin rim without
        # diving in or flattening the face, turns by `yaw` (unlimited), leans within the 12 deg tilt cap while the species'
        # appendage reaches/sweeps (contact..pull), then bobs back upright on `pull` and settles at rest.
        m = c['markers']; L, C, I = m['launch'], m['contact'], m['impact']
        turn = keyed(t, [(0, 0), (L, .78), (C, 1), (I, 1), (I+.35, .22), (d, 0)])
        lean = keyed(t, [(0, 0), (L, .65), (C, 1), (I, 1), (I+.35, 0), (d, 0)])
        env = keyed(t, [(0, 0), (C, 0), (C+.15, 1), (I-.15, 1), (I, 0), (d, 0)])
        sweep = math.sin(2*math.pi*1.45*(t-C))*env
        pull_bob = bump((t-I)/.38) if I <= t <= I+.38 else 0.
        s = [1+.02*lean+.015*pull_bob, 1-.035*lean-.025*pull_bob, 1+.02*lean]
        r = [c['reach_pitch']*lean + c.get('sweep_pitch', .8)*sweep + 2.4*pull_bob,
             c['yaw']*turn + c.get('sweep_yaw', 5.0)*sweep,
             c['roll']*lean + c.get('sweep_roll', .9)*sweep]
        shift[1] = -height*(c.get('reach_shift', .025)*lean - .015*pull_bob)
        lift = .018*height*pull_bob
    else:
        # Nose into a fallen bin's mouth (recipe lore): a small eager rise and draw-back, lean in until the face meets the mouth
        # (launch..contact), face pressed flat into it while the body wriggles and digs (contact..impact: yaw and roll wiggle,
        # short forward pumps; the front stays on the mouth plane), yank back out with the find on `pull` (= impact) with the
        # chin up, then settle into eat's first pose. Travel is the motor's (RamContact front sweep of this clip).
        m = c['markers']; L, C, I = m['launch'], m['contact'], m['impact']
        fl, F, hz = c['flatten'], c['front_ratio'], c['wiggle_hz']
        q = fl*keyed(t, [(0, 0), (C, 0), (C+.12, 1), (I, 1), (I+.1, 0), (d, 0)])
        env = keyed(t, [(0, 0), (C+.05, 0), (C+.2, 1), (I-.2, 1), (I-.05, 0), (d, 0)])
        ph = 2*math.pi*hz*(t-C)
        a = keyed(t, [(0, 0), (L, -c['draw_back']), (C, c['reach']), (I, c['reach']), (I+.14, -c['recoil']), (I+.4, 0), (d, 0)])
        a += c['dig']*env*math.sin(2*ph)
        yank = bump((t-I)/.3) if I <= t <= I+.3 else 0.
        s = [1+.6*q, 1+.25*q+.03*yank, 1-q+.02*yank]
        r = [keyed(t, [(0, 0), (L, c['rise_lean']), (C, c['lean']), (I, c['lean']), (I+.14, c['yank_lean']), (I+.4, -4), (d, c['end_lean'])]),
             c['wiggle_yaw']*env*math.sin(ph), c['wiggle_roll']*env*math.sin(ph+1.3)]
        shift[1] = -height*(a + q*F)
        lift = c['yank_hop']*height*yank
    return s, r, lift, shift


@clip('shy')
def clip_shy(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Bashful turn-away and gentle downward tuck with a small fidget, one quick bashful peek toward viewer, then flustered look-away.
    yaw = keyed(t, [(0, 0.), (.35, c['turn']), (.90, c['turn']),
                    (1.12, c['peek_yaw']), (1.34, c['peek_yaw']), (1.65, c['turn']*1.05), (d, 0.)])
    pitch = keyed(t, [(0, -2.0), (.35, -4.2), (.90, -4.5), (1.12, -0.8), (1.34, -1.0), (1.65, -4.0), (d, -2.0)])
    fidget = math.sin(2*math.pi*t/d)
    roll = c['sway']*keyed(t, [(0, .4), (.4, 1.0), (.75, .5), (.95, .85), (1.20, -.4), (1.50, .75), (d, .4)])
    tuck = c['tuck']*keyed(t, [(0, .5), (.35, 1.0), (.90, 1.0), (1.12, 0.0), (1.38, .35), (1.65, .95), (d, .5)])
    s = [1+.5*tuck, 1-tuck, 1+.5*tuck]
    r = [pitch, yaw, roll]
    shift[0] = c['shift']*height*fidget
    shift[1] = .018*height*keyed(t, [(0, .4), (.35, 1.0), (.90, .9), (1.15, .05), (1.65, .85), (d, .4)])
    return s, r, lift, shift


@clip('doze_off')
def clip_doze_off(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Starts upright and ends in the exact sleep pose (height, slump, tilt) so the sleep clip takes over unseen.
    p = smooth(t/d); h = lerp(1., c['height'], p)
    nod = keyed(t, [(0, 0), (.6, 0), (1., -5), (1.25, -1.5), (1.9, -1.5), (2.3, -6), (2.55, -2.5), (3.2, -2.5), (3.7, c['slump']-.5), (d, c['slump'])])
    dip = bump((t-.75)/.7)+bump((t-2.05)/.7)
    wide = 1+(1-h)*.6
    s = [wide, h-.012*dip, wide]; r = [nod, 0., c['tilt']*p+1.2*math.sin(2*math.pi*t/1.5)*(1-p)]
    shift[0] = .004*height*math.sin(2*math.pi*t/1.5)*(1-p)
    return s, r, lift, shift


@clip('struggle')
def clip_struggle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    ph = 2*math.pi*c['wiggle_hz']*t
    r = [-1., c['yaw']*math.sin(ph), c['roll']*math.sin(ph+1.2)]
    sq = math.sin(2*ph+.5); s = [1+.04*sq, 1-.06*sq, 1+.04*sq]
    q = bump((t % (d/2))/(d/2)); lift = c['hop_ratio']*height*q; shift[0] = c['shift']*height*math.sin(ph+.4)
    return s, r, lift, shift


@clip('pinned_struggle')
def clip_pinned_struggle(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Held flat under a predator's weight (predator_mantle 2.4 s cycle): sustained heavy downward squash (sy 0.640..0.683,
    # zero hop/lift, vertical heave tightly matched to predator_mantle's 0.00..0.46 lift), frantic asymmetric yaw/roll
    # straining during guarding glances (0.72..1.24, 1.84..2.28), and crushed flattest on re-press clamps (0.36, 1.48).
    press = pinned_press(t, d)
    s = [1.150+.045*press, .685-.045*press, 1.130+.035*press]
    pitch = -3.6*press - .4*(1.-press)
    yaw = keyed(t, [(0., -4.), (.18, 11.), (.36, 14.), (.52, 9.), (.72, -16.), (.90, 15.),
                    (1.08, -17.), (1.24, 12.), (1.48, -13.), (1.66, -8.), (1.86, 16.), (2.04, -15.), (2.22, 11.), (d, -4.)])
    roll = keyed(t, [(0., .6), (.18, -1.6), (.36, -2.2), (.54, -1.2), (.76, 2.2), (.96, -2.1),
                     (1.14, 2.2), (1.30, -1.4), (1.48, 2.2), (1.66, 1.2), (1.88, -2.2), (2.06, 2.1), (2.24, -1.4), (d, .6)])
    r = [pitch, yaw, roll]
    shift[0] = height*keyed(t, [(0., -.006), (.20, .020), (.36, .012), (.54, .006), (.74, -.026), (.94, .024),
                                (1.10, -.026), (1.26, .018), (1.48, -.012), (1.66, -.006), (1.88, .026), (2.06, -.024), (2.24, .016), (d, -.006)])
    shift[1] = height*keyed(t, [(0., -.004), (.18, -.016), (.36, .010), (.54, .006), (.84, -.024), (1.06, -.028),
                                (1.24, -.018), (1.48, .010), (1.66, .006), (1.94, -.024), (2.14, -.026), (d, -.004)])
    return s, r, lift, shift


def eased(t, keys):
    """Keyed beats whose segments each pick their easing (third item of the key a segment ends on): 's' eased at both keys
    (as keyed), 'in' accelerating out of the previous key (a fall, a heave gravity finishes), 'out' leaving fast and settling."""
    if t <= keys[0][0]: return keys[0][1]
    for (a, x, *_), (b, y, *e) in zip(keys, keys[1:]):
        if t <= b:
            u = (t-a)/(b-a); kind = e[0] if e else 's'
            return lerp(x, y, u*u if kind == 'in' else 1-(1-u)**2 if kind == 'out' else smooth(u))
    return keys[-1][1]


def contact_keys(samples, c, name, height, ground):
    """Key times for a clip that rolls on its contact (`contact_tolerance`, model units). The game interpolates each channel
    of two keys on its own (Clips.Track.sample), which carries a turning body along a chord, off the floor or into it, while
    only the keys are grounded. Keys every marker, then halves each span whose interpolated pose's lowest visible point leaves
    the straight line between its keys' heights over the floor by more than half the tolerance (probed at 1/4, 1/2 and 3/4),
    so a finer check between the probes (export.py motion --contact) stays within the whole tolerance. A switch between
    distant contacts (wingtips, shell or skirt corners) can still break tolerance below 2 ms: test those spans at the
    gate's full resolution before accepting them."""
    assert 'root_support' not in c, f'{name}: contact_tolerance keys the default floor support only'
    tol, motion = c['contact_tolerance'], c.get('motion', name)
    def key(t):
        s, r, lift, _ = state(motion, t, c, height)
        return s, r, ground(s, r)+lift, lift  # scale, rotation, root height, lowest point over the floor
    def drift(a, b, q):
        s, r = [lerp(x, y, q) for x, y in zip(a[0], b[0])], [lerp(x, y, q) for x, y in zip(a[1], b[1])]
        return lerp(a[2], b[2], q)-ground(s, r)-lerp(a[3], b[3], q)
    times = sorted({round(t, 8) for t in samples} | {round(m, 8) for m in c.get('markers', {}).values() if 0 <= m <= c['duration']})
    keys = {t: key(t) for t in times}
    i = 0
    while i < len(times)-1:
        a, b = times[i], times[i+1]
        probes, limit = ((.25, .5, .75), tol/2) if b-a > .002 else ((j/16 for j in range(1, 16)), tol)
        if any(abs(drift(keys[a], keys[b], q)) > limit for q in probes):
            m = round((a+b)/2, 8); keys[m] = key(m); times.insert(i+1, m)
        else:
            i += 1
    return times


def supine_folds(model, c):
    """Spread Chen's tails along the floor, tuck predator wings down against the sides, and press soft rear headwear
    (Reimu's bow, soft rear hat brims) flush to the back of the head so the body rests on the floor instead of hovering
    on a stiff accessory. Release after the base lands."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    idle = {tr['bone']: tr['keys'][0][1:] for tr in model['clips']['idle']['tracks'] if tr['channel'] == 'rotation'}
    tracks = []
    def fold(bone, angles, rest, channel='rotation'):
        keys = [[0., *angles]]
        if 'over' in c['markers']:
            start = c['markers']['over']
            keys += [[round(start+.48*q, 4), *[lerp(x, y, smooth(q)) for x, y in zip(angles, rest)]]
                     for q in np.linspace(0., 1., 13)]
        tracks.append(dict(bone=bone, channel=channel, keys=keys))
    for side, sign in (('left', -1), ('right', 1)):
        wing, tail = 'predator_wing_'+side, 'chen_tail_'+side
        if wing in names:
            # Flatten the rearward sweep of the spar and fold its tip down beside the cheek.
            fold(names[wing], [0., sign*7., -sign*24.], idle[names[wing]])
        if model['id'] == 'chen_roundtail':  # Only the root carries the round tail, despite the inherited chain.
            fold(names[tail], [0., sign*70., 0.], [0., 0., 0.])
        elif chain := hair_chain_bones(model, tail):
            for bone, yaw in zip(chain, (70, 17, 2, -2, -3, -2, 3)):
                fold(bone, [0., sign*yaw, 0.], [0., 0., 0.])
    # Press soft rear headwear flush with the back of the head/hair (skip rigid kotatsu furniture and snail shells).
    if model['id'] not in ('marisa_kotatsu', 'marisa_tsumuri'):
        verts = np.array(model['vertices'], dtype=float).reshape(-1, 8)
        weights = np.array(model['weights'])
        back_parts = [p for p in model['parts']
                      if not p.get('anatomy') and p['count'] > 0
                      and not p['name'].startswith(('puff_', 'face_', 'braid_'))
                      and ('body_surface' in p['name'] or 'hair' in p['name'])]
        if back_parts:
            back_z = max(float(verts[p['start']:p['start']+p['count'], 2].max()) for p in back_parts)
            bow_bones = [names[n] for n in ('bow_left', 'bow_right', 'bow_knot') if n in names]
            if bow_bones:
                bset = set(bow_bones)
                mask = np.isin(weights[:, 0], list(bset)) | ((weights[:, 2] > 0) & np.isin(weights[:, 1], list(bset)))
                if mask.any():
                    bow_zmax = float(verts[mask, 2].max())
                    if bow_zmax > back_z + .02:
                        z_piv = float(model['bones'][bow_bones[0]]['pivot'][2])
                        sz = 0.55
                        dz = round(back_z - (z_piv + sz*(bow_zmax - z_piv)), 5)
                        for bi in bow_bones:
                            fold(bi, [1., 1., sz], [1., 1., 1.], channel='scale')
                            fold(bi, [0., 0., dz], [0., 0., 0.], channel='position')
            if 'hat_follow' in names:
                hf = names['hat_follow']
                hat_bones = {i for i, b in enumerate(model['bones']) if i == hf or b['parent'] == hf}
                mask = np.isin(weights[:, 0], list(hat_bones)) | ((weights[:, 2] > 0) & np.isin(weights[:, 1], list(hat_bones)))
                if mask.any():
                    hat_zmax = float(verts[mask, 2].max())
                    if hat_zmax > back_z + .02:
                        dz = round(back_z - hat_zmax, 5)
                        fold(hf, [0., 0., dz], [0., 0., 0.], channel='position')
    return tracks


# Degrees each joint of a plait turns toward the ground beside one on her back, root to tuft; its swing at the blow; how far the root turns out from the cheek; and
# how deep it may lie in the cheek (model units): a root in its place matters more than a little contact (user 2026-12-27).
SUPINE_BEND, SUPINE_SWING, SUPINE_OUT, SUPINE_TOUCH = (18, 30, 26, 14, 6, 0, 0), (0, 1, 3, 5, 7, 8, 8), 15, .25


def supine_braid(model, name, samples, tracks, c, height):
    """The plait of one on her back hangs from its root, which stays where it grows, down the side of the head: joint turns only, no joint is moved.
    It trails the roll of the body, the tuft last, and swings out from the blow that threw her down."""
    chain = hair_chain_bones(model, 'hand_right'); n = len(chain)
    # A kotatsu's fixed skirt catches the plait at its front edge, before it can hang down.
    caught = model['id'] == 'marisa_kotatsu'
    bend = (2, 3, 3, 2, 2, 0, -2) if caught else SUPINE_BEND
    pitch = [k[:2] for k in tracks[1]['keys']]; end = c['duration']
    for k, bone in enumerate(chain):
        keys = []
        for t, _ in pitch:
            amount = smooth(float(np.interp(t-.09*k/(n-1), *zip(*pitch)))/c['lie']); swing = 0.
            if 'impact' in c['markers'] and not caught: swing = SUPINE_SWING[k]*math.sin(2*math.pi*max(0., t/.6-.15*k/(n-1)))*(1-t/end)**2
            keys.append([t, round(swing-bend[k]*amount, 5), 0., round(SUPINE_OUT*amount, 5) if k == 0 and not caught else 0.])
        tracks.append(dict(bone=bone, channel='rotation', keys=keys))
    BRAID_KEYS['continuity'](model, name, tracks)
    appendage_gate(model, name, samples, tracks, {'hair_chain_keys': {'hand_right': {'group': 'braid_chain'}}, 'loop': False, 'touch': SUPINE_TOUCH}, height, TOOLS['palette'])


def supine_body(pitch, flat, length, squash, c):
    """Scale and z shift of a body turned `pitch` degrees onto its back (+90: lying on it, face up). It turns about the body's
    vertical midpoint `(0, body_center_y, 0)` horizontally — matching motor/BodyRoll's center-pivoted tumble so the supine body
    stays directly over the entity origin and shadow instead of drifting behind it (`turn_pivot`: the root pivot's z, model
    units). `flat` presses it along its own z, the world's vertical while it lies, fading out as it rights; `length` stretches
    it along its height axis (head to base); `squash` presses it along that axis, the world's vertical once it stands."""
    lying = math.sin(math.radians(max(0., min(90., pitch))))**2
    f, k = flat*lying, length-1
    s = [(1+.55*f)*(1-.5*k)*(1+.5*squash), (1+.45*f)*(1+k)*(1-squash), (1-f)*(1-.5*k)*(1+.5*squash)]
    rad = math.radians(pitch)
    return s, c['turn_pivot']*(math.cos(rad)-1) - c['body_center_y']*s[1]*math.sin(rad)


@clip('supine_slide')
def clip_supine_slide(action, t, c, height):
    # Knocked onto the back (user 12-11: 仰躺着滑行). t=0 is the touchdown motor/BodyRoll hands over, the body turned `lie` onto
    # its back (face up, base toward the model's front) and round. The ground travel and its friction are the server's: here the
    # body flattens under the impact, rebounds a little, stays pressed while the ground drags it, rocks a few degrees along and
    # across its back with the scrape, and lies still from `rest`, pressed by `sag` under its own weight: both attempts start here.
    rest, sag, hit, press, d = c['markers']['rest'], c['sag'], c['impact_flatten'], c['slide_press'], c['duration']
    flat = keyed(t, [(0, 0), (.08, hit), (.22, .45*hit), (.42, press), (.7, .75*press), (rest, sag), (d, sag)])
    flat -= .012*bump((t-rest)/(d-rest))  # one slow breath while it lies still
    pitch = c['lie']+keyed(t, [(0, 0), (.1, 2.6), (.3, -1.8), (.52, 1.1), (.76, -.5), (rest, 0)])
    roll = keyed(t, [(0, 0), (.14, 3.4), (.36, -2.4), (.6, 1.3), (.82, -.4), (rest, 0)])
    s, back = supine_body(pitch, flat, 1., 0., c)
    lift = c['rebound']*height*bump((t-.08)/.24)
    return s, [pitch, 0., roll], lift, [0., back]


@clip('supine_struggle')
def clip_supine_struggle(action, t, c, height):
    # The deeper failed rock: hang short of tipping, bounce back and settle exactly into the slide's last pose.
    peak, lie = c['markers']['rock'], c['lie']
    pitch = eased(t, [(0, lie), (peak-.26, lie+8), (peak, lie-30), (peak+.14, lie-27),
                      (peak+.34, lie+4, 'in'), (peak+.46, lie-1, 'out'), (c['duration'], lie)])
    flat = c['sag']+.06*bump((t-peak-.3)/.22)
    length = keyed(t, [(0, 1), (peak-.26, .94), (peak, 1.06), (peak+.14, 1.03), (peak+.34, 1)])
    elapsed = t-(peak-.1)
    wiggle = 6*bump(elapsed/.36)*math.sin(2*math.pi*c['wiggle_hz']*elapsed)
    s, back = supine_body(pitch, flat, length, 0., c)
    return s, [pitch, 0., wiggle], 0., [0., back]


@clip('supine_getup')
def clip_supine_getup(action, t, c, height):
    # Gather deeper, pass the tipping point and let gravity finish the roll onto the base.
    H, O = c['markers']['heave'], c['markers']['over']
    lie = c['lie']
    pitch = eased(t, [(0, lie), (H-.2, lie), (H, lie+11), (O, 0, 'in'), (O+.1, -7, 'out'), (O+.26, 2.5), (O+.42, 0)])
    length = keyed(t, [(0, 1), (H-.2, 1), (H, .93), (H+.14, 1.06), (O, 1)])
    squash = keyed(t, [(0, 0), (O, 0), (O+.05, .14), (O+.18, -.04), (O+.34, 0)])
    wiggle = 4*bump((t-H)/(O-.06-H))*math.sin(2*math.pi*c['wiggle_hz']*(t-H))
    s, back = supine_body(pitch, c['sag'], length, squash, c)
    return s, [pitch, 0., wiggle], 0., [0., back]


@clip('basket_in')
def clip_basket_in(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    s, lift, e = hop(t, 0, .3, .6, .8, height*c['hop_ratio'])
    shift[1] = -c['reach']*height*smooth((t-.3)/.3); r[0] = c['lean']*e
    return s, r, lift, shift


@clip('basket_out')
def clip_basket_out(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    s, lift, e = hop(t, 0, .12, .45, .75, height*c['hop_ratio'])
    shift[1] = -c['reach']*height*bump(t/.6); r[0] = c['lean']*e
    r[1] = keyed(t, [(0, 0), (.75, 0), (1.0, -c['look']), (1.3, c['look']), (1.55, 0), (d, 0)])
    return s, r, lift, shift


@clip('ignore')
def clip_ignore(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    r = [c['chin_up']*smooth((t-.2)/.4)*(1-smooth((t-1.2)/.4)), keyed(t, [(0, 0), (.45, c['turn']), (1.1, c['turn']), (d, c['turn']*c['return'])]), 0.]
    up = smooth((t-.2)/.4)*(1-smooth((t-1.2)/.4)); k = c['rise']*up; s = [1-.4*k, 1+k, 1-.4*k]
    return s, r, lift, shift


@clip('restrain')
def clip_restrain(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Holding back: compressed and tense, a fine shiver, a small lean back and a glance away.
    shiver = math.sin(2*math.pi*c['shiver_hz']*t); glance = .5-.5*math.cos(2*math.pi*t/d)
    s = [1+.5*c['squash'], 1-c['squash'], 1+.5*c['squash']]; r = [c['lean_back'], -c['glance']*glance, 1.0*shiver]
    shift[0] = c['shiver_ratio']*height*shiver
    return s, r, lift, shift


@clip('snatch_pull')
def clip_snatch_pull(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Bite and yank (B8): draw back, dart forward-up with a small hop, then tug back hard with a squash and a quick
    # side-to-side shake of the yaw; pitch never passes 8 degrees, the force is squash, stretch and shift.
    k = keyed(t, [(0, 0), (.2, -.8), (.34, 1), (.48, .3), (.6, -1), (.72, .15), (.9, -.3), (d, 0)])  # + stretch, - squash
    s = [1-.4*c['stretch']*k, 1+c['stretch']*k, 1-.4*c['stretch']*k]
    if k < 0: s = [1-.5*c['squash']*k, 1+c['squash']*k, 1-.5*c['squash']*k]
    r = [keyed(t, [(0, 0), (.2, 3), (.34, c['lunge_pitch']), (.48, -2), (.6, c['tug_pitch']), (.8, 1), (d, 0)]),
         keyed(t, [(0, 0), (.2, 3), (.34, -4), (.52, 0), (.6, 7), (.7, -6), (.8, 3), (.95, 0), (d, 0)]),
         keyed(t, [(0, 0), (.6, 0), (.66, 3.5), (.74, -3.5), (.84, 1.5), (.95, 0), (d, 0)])]
    shift[1] = height*keyed(t, [(0, 0), (.2, c['draw_back']), (.34, -c['lunge']), (.48, -c['lunge']*.55), (.6, c['draw_back']*.8), (.8, 0), (d, 0)])
    lift = c['hop_ratio']*height*bump((t-.24)/.3)
    return s, r, lift, shift


@clip('stand_ground')
def clip_stand_ground(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Planted wide and low with the chest swollen a little (B5/B9): a firm little stomp-hop twice per cycle, a tiny
    # forward lean and a slow glare to either side; every term repeats each cycle so the loop has no seam.
    cyc = c['stomp_seconds']; p = (t % cyc)/cyc; w = 2*math.pi*t/d
    rise = bump(p/.3) if p < .3 else 0.; hit = bump((p-.3)/.28) if .3 <= p < .58 else 0.
    swell = c['swell']*(.7+.3*math.sin(2*w))
    base = c['crouch']
    s = [1+.5*base+swell-.012*hit+.03*hit, 1-base+.4*swell-.05*hit-.01*rise, 1+.5*base+swell-.012*hit+.03*hit]
    r = [c['lean']-1.5*hit, c['glare']*math.sin(w), c['rock']*math.sin(2*w+.6)*(1-.5*hit)]
    lift = c['stomp_ratio']*height*rise; shift[1] = -c['push']*height*(.4+.6*hit); shift[0] = c['sway']*height*math.sin(w)
    return s, r, lift, shift


@clip('offer_bite')
def clip_offer_bite(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Giving a mouthful (B4): lean in, push the mouth area forward with a squash, hold it out, then settle back.
    lean = keyed(t, [(0, 0), (.38, 1), (1.0, 1), (d, 0)]); push = bump((t-.3)/.62) if .3 <= t < .92 else 0.
    s = [1+c['squash']*.5*(lean+push), 1-c['squash']*(.5*lean+push), 1+c['squash']*.5*(lean+push)]
    r = [c['lean']*lean+c['push_lean']*push, c['yaw']*keyed(t, [(0, 0), (.4, 1), (.9, 1), (d, 0)]), 0.]
    shift[1] = -height*(c['lean_shift']*lean+c['push']*push)
    lift = c['hop_ratio']*height*bump((t-.88)/.3)
    return s, r, lift, shift


@clip('hat_brim')
def clip_hat_brim(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    r = [2, c['turn']*math.sin(2*math.pi*t/d), c['sway']*math.sin(4*math.pi*t/d)]
    s[1] = 1.025  # upright, but no idle floating above the supporting brim
    return s, r, lift, shift


@clip('mouth_item_pick', 'mouth_item_place')
def clip_mouth_item_pick(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # A held item taken from or set on the ground by mouth (project design): bow and sink until the lips are at the
    # item (bite / release), then straighten. Pitch <= 8; the reach is squash and a forward shift.
    beat = c['markers'].get('bite', c['markers'].get('release'))
    lean = keyed(t, [(0, 0), (beat-.1, 1), (beat+.2, 1), (d, 0)])
    s = [1+.04*lean, 1-.08*lean, 1+.04*lean]
    r = [-8*lean, 0., 0.]
    shift[1] = -.06*height*lean
    return s, r, lift, shift


@clip('mouth_release')
def clip_mouth_release(action, t, c, height):
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    # Reimu lets a young out of her mouth (rule 灵梦口含多只, project design): bow low and gape (open), the young slides out
    # over her lower lip (open..release), a small push as it drops free (release), then she rises and her mouth closes (closed).
    m = c['markers']
    bow = keyed(t, [(0, 0), (m['open'], 1), (m['release'], 1), (m['closed'], .3), (d, 0)])
    gape = keyed(t, [(0, 0), (m['open'], 1), (m['release']-.1, 1), (m['closed'], 0), (d, 0)])
    push = bump((t-(m['release']-.18))/.3)
    s = [1+.03*gape+.03*push, 1-.05*gape-.06*push, 1+.03*gape+.02*push]
    r = [-7*bow-1*push, 0., 0.]
    shift[1] = -.04*height*bow
    lift = .02*height*bump((t-m['closed'])/(d-m['closed']))
    return s, r, lift, shift


def state(action, t, c, height):
    owned = TOOLS['state'](action, t, c, height) if action in TOOLS['EXPORT_CLIPS'] else None
    if owned is not None:
        s, r, lift, shift = owned
    else:
        function = CLIP_STATES.get(action) or next((f for prefix, f in PREFIX_STATES if action.startswith(prefix)), None)
        if function is None and 'height_keys' in c:
            function = height_keys
        if function is None:
            raise KeyError(action)
        s, r, lift, shift = function(action, t, c, height)
    comp = c.get('mouth_comp')
    if comp:
        # A shallower lean must still bring the mouth to its target: trade the lost pitch for a forward
        # shift and a sink in height (keeping the volume), in proportion to how far the clip is leaning.
        env = min(1., max(0., -r[0]/comp['pitch']))
        shift[1] -= comp['forward']*height*env
        s = [s[0]*(1+.5*comp['sink']*env), s[1]*(1-comp['sink']*env), s[2]*(1+.5*comp['sink']*env)]
    return s, r, lift, shift


# ---- compile fingerprints (motion compile cache keys) --------------------------------------------------
# aquatic_tools functions that pose and lay only the aquatic clips' own bodies. Everything else in that
# module (palette, hull, stow, skin helpers) is reached by other clips' tracks and stays in the shared hash.
AQUATIC_CLIP_FUNCTIONS = (
    'state', 'paddle_spec', 'paddle_phase', 'lean_share', 'braid_rotation', 'tip_rotation', 'stroke',
    'path_target', 'looped', 'path_tracks', 'braid_stroke_tracks', 'held_window', 'held_tracks',
    'held_gate', 'paddle_targets', 'paddle_tracks', 'extras', 'braid_tracks',
)
_FINGERPRINTS = None


def _sha(text):
    return hashlib.sha256(text.encode('utf-8')).hexdigest()


def _without(path, functions):
    """The module source with these functions' lines removed, and the functions' own source concatenated."""
    text = Path(path).read_text(encoding='utf-8')
    lines = text.splitlines(keepends=True)
    removed, kept = set(), []
    for function in functions:
        source, start = inspect.getsourcelines(function)
        removed.update(range(start - 1, start - 1 + len(source)))
        kept.append(''.join(source))
    return ''.join(line for number, line in enumerate(lines) if number not in removed), ''.join(kept)


def fingerprints():
    """This compiler's source sections, hashed once per process: each clip function, this module's helpers,
    and the other compiler modules a clip may use."""
    global _FINGERPRINTS
    if _FINGERPRINTS is None:
        here = Path(__file__).resolve().parent
        helpers, _ = _without(Path(__file__), [*set(CLIP_STATES.values()), height_keys])
        aquatic_shared, aquatic_clip = _without(here/'aquatic_tools.py', [TOOLS[name] for name in AQUATIC_CLIP_FUNCTIONS])
        clips = {name: _sha(''.join(inspect.getsourcelines(function)[0])) for name, function in CLIP_STATES.items()}
        clips['height_keys'] = _sha(''.join(inspect.getsourcelines(height_keys)[0]))
        _FINGERPRINTS = {
            'clips': clips,
            'helpers': _sha(helpers),
            'braid_keys': _sha((here/'braid_keys.py').read_text(encoding='utf-8')),
            'hat': _sha((here/'hat.py').read_text(encoding='utf-8')),
            'stick': _sha((here/'stick.py').read_text(encoding='utf-8')),
            'aquatic_clip': _sha(aquatic_clip),
            'aquatic_shared': _sha(aquatic_shared),
        }
    return _FINGERPRINTS


def shared_fingerprint():
    """The compiler sections no single clip owns (the puff stage reads these too)."""
    prints = fingerprints()
    return {name: prints[name] for name in ('helpers', 'braid_keys', 'aquatic_shared')}


def _braid_keys_used(c, name, cfg):
    """The compiled payload reads braid_keys.py: its authored keys, a hair chain, a mood display, a lock
    flourish, or (for a front-lock model) a hand-rooted gesture the lock arc gate measures."""
    flourish = cfg['flourishes']
    return (BRAID_KEYS['authored'](c) or 'hair_chain_keys' in c or 'curl_limb' in c or 'appendage_keys' in c or 'display' in c
            or any(name in flourish[k]['clips'] for k in ('braid_wave', 'sideburn_piko', 'lock_arc', 'lock_tremble'))
            or name in ('boat_gather', 'boat_drink'))


def clip_compilers(c, name, cfg):
    """The compiler sections this clip's compiled payload depends on, for its compile-cache key."""
    prints = fingerprints()
    motion = c.get('motion', name)
    used = {'function': prints['clips'].get(motion, prints['clips']['height_keys']), 'helpers': prints['helpers']}
    if 'hat' in c or motion == 'aquatic_hat_care':
        used['hat'] = prints['hat']
    if 'stick' in c:
        used['stick'] = prints['stick']
    aquatic = motion in TOOLS['EXPORT_CLIPS']
    # aquatic_tools imports braid_keys itself (path_tracks turns, the beckon audit), beyond the predicate's reach.
    if aquatic or _braid_keys_used(c, motion, cfg):
        used['braid_keys'] = prints['braid_keys']
    if aquatic:
        used['aquatic'] = prints['aquatic_clip']
    return used


def carried(model, bone):
    """Bone index and the non-skin, non-anatomy parts it (or any descendant bone) carries."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    if bone not in names:
        return None, []
    hand = names[bone]; group = {hand}
    for i, b in enumerate(model['bones']):  # the whole chain under the bone (Marisa's braid, Flandre's wing crystals)
        if b['parent'] in group: group.add(i)
    parts = [p for p in model['parts'] if 'body_surface' not in p['name'] and not p.get('anatomy')
             and any(int(model['weights'][i][0]) in group for i in range(p['start'], p['start']+p['count']))]
    return hand, parts


def appendage_group(model, bone):
    """Classify the active appendage carried by `bone`: (bone_idx, group_name, parts).

    Only species whose hair/tail acts as a bin-rummage or water-flail limb get active groups:
      - `braid_chain`: Marisa's 7-bone braid (hand_right + hand_right_braid_1..5 + tip)
      - `sideburn`: Reimu's cuffed sideburns (6-bone chain on rounded/face/deibu)
      - `cheek_lock`: Patchouli's long cheek locks (6-bone chain)
      - `chen_tail`: Chen's two tails (used only on Chen's occasional *_tail clips)
    Alice/Youmu front locks, Chen side locks, and predator wings/locks return `loose_hair`
    and are never driven as active rummage/flail limbs.
    """
    idx, parts = carried(model, bone)
    if idx is None or not parts:
        return idx, None, []
    pnames = [p['name'] for p in parts]
    bnames = {b['name'] for b in model['bones']}
    if any(n.startswith('braid_lock_') for n in pnames) and 'hand_right_braid_1' in bnames:
        return idx, 'braid_chain', parts
    if bone.startswith('chen_tail_') or any(n.startswith('chen_tail_') for n in pnames):
        return idx, 'chen_tail', parts
    if any(n.startswith(('tied_lock_', 'cuff_')) for n in pnames):
        return idx, 'sideburn', parts
    if any(n.startswith('patchouli_cheek_lock_') for n in pnames):
        return idx, 'cheek_lock', parts
    return idx, 'loose_hair', parts


def hair_chain_bones(model, root_bone):
    """Return ordered bone indices [root, seg_1, ..., tip] for a multi-bone braid, hair-lock or tail chain, or None."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    if root_bone not in names:
        return None
    tip = f'{root_bone}_tip'
    if tip not in names:
        return None
    for prefix in ('braid', 'lock', 'seg'):
        if f'{root_bone}_{prefix}_1' in names:
            out, k = [names[root_bone]], 1
            while f'{root_bone}_{prefix}_{k}' in names:
                out.append(names[f'{root_bone}_{prefix}_{k}'])
                k += 1
            return out + [names[tip]]
    return None


def braid_carried(model, bone):
    """Hand bone index and the braid parts it carries when the bone owns a true multi-bone braid chain."""
    hand, group, parts = appendage_group(model, bone)
    if group != 'braid_chain':
        return hand, []
    return hand, [p for p in parts if p['name'].startswith('braid_lock_')]


FRONT_LOCK_GROUPS = {'sideburn', 'cheek_lock'}
HEADWEAR_PREFIXES = ('brim_', 'hat_', 'bow_', 'chen_hat', 'alice_band', 'patchouli_bonnet', 'predator_cap_')


def _keyed_vec(t, keys, duration, loop):
    """Smoothly sample [[t, [rx, ry, rz]], ...], wrapping seamlessly when `loop` is True."""
    if not keys:
        return [0.0, 0.0, 0.0]
    if loop:
        t = t % duration
    if t <= keys[0][0]:
        return list(keys[0][1])
    for (ta, va), (tb, vb) in zip(keys, keys[1:]):
        if t <= tb:
            q = smooth((t - ta) / (tb - ta)) if tb > ta else 0.0
            return [a + (b - a) * q for a, b in zip(va, vb)]
    return list(keys[-1][1])


def lock_arc(model, root_bone, group, samples, c, cfg, swing, over=None):
    """Rotation tracks of a hair lock (Reimu's sideburn, Patchouli's cheek lock) bent into one arc by its swinging tip
    (`braid_keys.lock_tracks`): `swing(t)` is the tip chord's [out, forward] degrees, the species' `weights`, `sag` and `droop`
    come from `flourishes.lock_arc[group]` and may be overridden per clip entry."""
    spec = {**cfg['flourishes']['lock_arc'][group], **(over or {})}
    return BRAID_KEYS['lock_tracks'](model, root_bone, samples, c['duration'], c['loop'], swing, spec)


def hair_chain_tracks(model, samples, c, cfg):
    """Gravity-draped, follow-through, tip-driven multi-bone chain tracks from `hair_chain_keys`.

    Each entry maps a chain root bone (`hand_right`, `hand_left`) to:
      - `group`: expected active appendage group (`braid_chain`, `sideburn`, `cheek_lock`, `chen_tail`)
      - `guide` (`sideburn`, `cheek_lock` only, replaces everything below): `keys` [[t, [out, forward]], ...] is the chord the
        lock's tip takes away from the head and forward (degrees) and the lock is bent into one arc, tip first (see `lock_arc`)
      - `weights`: per-bone share of `drive_keys` (small at root, rising toward tip)
      - `lag`: per-joint phase lag in seconds (travelling wave from root to tip)
      - `sag`: per-bone gravity droop in degrees toward world -Y whenever lifted off rest
      - `root_keys`: optional gentle root sway on bone 0 (degrees)
      - `drive_keys`: wave-propagated bend along the chain (degrees)
      - `tip_keys`: sharp terminal force (slap/hook/scoop/flick) concentrated on distal joints
      - `tip_shares`: weights of `tip_keys` on the final N joints (default `[0.35, 0.65]`)
    """
    spec_map = c.get('hair_chain_keys')
    if not spec_map:
        return []
    bc = BRAID_KEYS['braid_chain']
    d, loop = c['duration'], c['loop']
    settle = float(c.get('settle', 0.30))
    tracks = []
    for root_bone, spec in spec_map.items():
        idx, group, parts = appendage_group(model, root_bone)
        expected = spec['group']
        if idx is None or group != expected or not parts:
            raise ValueError(f'{model["id"]}: hair_chain_keys[{root_bone}] expected group {expected!r}, got {group!r}')
        if 'guide' in spec:
            guide = dict(spec['guide']); keys = guide.pop('keys')
            tracks += lock_arc(model, root_bone, group, samples, c, cfg, lambda t, keys=keys: _keyed_vec(t, keys, d, loop)[:2], guide)
            continue
        chain = hair_chain_bones(model, root_bone)
        if not chain or len(chain) < 3:
            raise ValueError(f'{model["id"]}: hair_chain_keys[{root_bone}] requires a multi-bone chain (>= 3 bones), got {chain}')
        n = len(chain)
        weights = spec['weights']
        if len(weights) != n:
            raise ValueError(f'{model["id"]}: hair_chain_keys[{root_bone}] weights len {len(weights)} != chain len {n}')
        sag_vals = spec.get('sag', [0.0] * n)
        if isinstance(sag_vals, (int, float)):
            sag_vals = [float(sag_vals) * (k / max(1, n - 1)) for k in range(n)]
        lag = float(spec.get('lag', 0.035))
        tip_shares = spec.get('tip_shares', [0.35, 0.65])
        root_keys = spec.get('root_keys', [])
        drive_keys = spec.get('drive_keys', [])
        tip_keys = spec.get('tip_keys', [])
        tip_lag = float(spec.get('tip_lag', (n - 1) * lag))
        # Rest segment directions in chain-local space (used so gravity sag pulls along actual bone axis).
        pivots = [np.array(model['bones'][b]['pivot'], float) for b in chain]
        seg_dirs = []
        for k in range(n):
            if k + 1 < n:
                v = pivots[k + 1] - pivots[k]
                ln = float(np.linalg.norm(v))
                seg_dirs.append(v / ln if ln > 1e-6 else np.array([0.0, -1.0, 0.0]))
            else:
                seg_dirs.append(seg_dirs[-1] if seg_dirs else np.array([0.0, -1.0, 0.0]))
        rows = {b: [] for b in chain}
        last = {}
        down = np.array([0.0, -1.0, 0.0])
        for t in samples:
            fade = 1.0 if loop else min(1.0, max(0.0, (d - t) / settle)) if settle > 0 else 1.0
            r0 = _keyed_vec(t, root_keys, d, loop) if root_keys else [0.0, 0.0, 0.0]
            tip_t = (t - tip_lag) % d if loop else max(0.0, t - tip_lag * fade)
            tv = _keyed_vec(tip_t, tip_keys, d, loop) if tip_keys else [0.0, 0.0, 0.0]
            above = np.eye(3)
            for k, b in enumerate(chain):
                tk = (t - k * lag) % d if loop else max(0.0, t - k * lag * fade)
                dv = _keyed_vec(tk, drive_keys, d, loop) if drive_keys else [0.0, 0.0, 0.0]
                ang = [weights[k] * dv[a] + (r0[a] if k == 0 else 0.0) for a in range(3)]
                tail_pos = k - (n - len(tip_shares))
                if tail_pos >= 0:
                    sh = tip_shares[tail_pos]
                    ang = [ang[a] + sh * tv[a] for a in range(3)]
                R_local = bc.euler(ang)
                world = above @ R_local
                # Apply gravity droop toward -Y proportional to how far this segment lifted from rest.
                sag_deg = float(sag_vals[k]) if k < len(sag_vals) else 0.0
                if sag_deg > 0.0:
                    rest_dir = seg_dirs[k]
                    cur_dir = world @ rest_dir
                    rest_sin = float(np.linalg.norm(np.cross(rest_dir, down)))
                    cur_sin = float(np.linalg.norm(np.cross(cur_dir, down)))
                    lifted = max(0.0, cur_sin - rest_sin)
                    if lifted > 1e-4:
                        # Scale by lifted/cur_sin so sag is 0 at rest and full when held out.
                        world = bc._sag(world, rest_dir, sag_deg * min(1.0, lifted / max(cur_sin, 1e-4)))
                local = above.T @ world
                above = world
                last[b] = bc.to_euler(local, last.get(b))
                rows[b].append([round(t, 8), *[round(v, 5) for v in last[b]]])
        for b in chain:
            tracks.append({'bone': b, 'channel': 'rotation', 'keys': rows[b]})
    return tracks


def curl_limbs(model, c):
    """The hair strands a `curl_limb` clip moves from the tip, as (root bone, group, keys, side): the one on the partner's side by
    the clip's `curl_keys`, the other by its `curl_keys_far`. A body without such a strand on a side, or with one that has no
    links, has none there (Marisa's only braid is on her right); but where the limb takes `any` strand, a loose lock on one bone moves too."""
    out = []
    for keys, side in (('curl_keys', c['side']), ('curl_keys_far', -c['side'])) if 'curl_limb' in c else ():
        for bone in (f'{kind}_{"right" if side > 0 else "left"}' for kind in ('hand', 'sideburn')) if c.get(keys) else ():
            group = appendage_group(model, bone)[1]
            if group and c['curl_limb'].get('any') or group in (*FRONT_LOCK_GROUPS, 'braid_chain') and hair_chain_bones(model, bone):
                out.append((bone, group, c[keys], side))
    return out


def curl_limb_tracks(model, samples, tracks, c):
    """The strands of a `curl_limb` clip moved from their tips (braid_keys.curl_tracks). How far the partner is follows from its
    size (the clip's `partner`). What a body forces is a number of its own: `partner_farther` where its hat keeps the partner off,
    `curl_inward` where its strand is longer than the way round."""
    head = lambda bone: lambda t: TOOLS['palette'](model, tracks, t)[model['bones'][carried(model, bone)[0]]['parent']]
    limb = c.get('curl_limb', {}); far = limb.get('partner_at', {}).get(c.get('partner'), 0.)+c.get('partner_farther', 0.)
    return [track for bone, group, keys, side in curl_limbs(model, c)
            for track in BRAID_KEYS['curl_tracks'](model, samples, limb, keys, side, head(bone), far, c.get('curl_inward', 0.), None if group == 'braid_chain' else bone)]


def appendage_tracks(model, samples, c):
    """Explicit single-bone appendage rotation tracks from `appendage_keys` (Chen's tails on *_tail clips)."""
    spec_map = c.get('appendage_keys')
    if not spec_map:
        return []
    tracks = []
    for bone, spec in spec_map.items():
        idx, group, parts = appendage_group(model, bone)
        expected = spec['group']
        if idx is None or group != expected or not parts:
            raise ValueError(f'{model["id"]}: appendage_keys[{bone}] expected group {expected!r}, got {group!r}')
        keys = spec['keys']
        ch = [[(k[0], k[1][axis]) for k in keys] for axis in range(3)]
        rows = [[round(t, 8), *[round(keyed(t, ch[axis]), 5) for axis in range(3)]] for t in samples]
        tracks.append({'bone': idx, 'channel': 'rotation', 'keys': rows})
    return tracks


def appendage_gate(model, name, samples, all_tracks, c, height, palette):
    """Clearance, water-depth, front eye non-occlusion and step smoothness gate for `appendage_keys` and `hair_chain_keys`."""
    spec_map = {}
    for field in ('appendage_keys', 'hair_chain_keys'):
        if c.get(field):
            spec_map.update(c[field])
    if not spec_map:
        return {}
    touch = c.get('touch', BRAID_KEYS['TOUCH'])
    span = lambda p: list(range(p['start'], p['start']+p['count']))
    bmap = {b['name']: i for i, b in enumerate(model['bones'])}
    root = bmap['root']
    app_verts = []
    body_check_verts = []
    water_check_verts = []  # wet hair hangs into the water: a front lock (sideburn, cheek lock) is not held above the waterline
    front_lock_verts = []
    loose_ends = set()  # joints of the free part of Reimu's brush, which the game bends on the floor (HairPenetrationGateTest measures that)
    authored_bones = set()
    root_bones = set()
    distal_bones = set()
    raw_v = np.array(model['vertices']).reshape(-1, 8)[:, :3]
    corners = {}  # a corner that several triangles share is measured once
    for i, at in enumerate(zip(map(tuple, raw_v), map(tuple, model['weights']))): corners.setdefault(at, i)
    single = set(corners.values())
    for bone, spec in spec_map.items():
        idx, group, parts = appendage_group(model, bone)
        root_bones.add(idx)
        chain = hair_chain_bones(model, bone)
        if chain:
            loose_ends.update([*BRAID_KEYS['fine_joints'](model, chain)][-BRAID_KEYS['LOOSE']:])
            authored_bones.update(chain)
            distal_bones.update(chain[1:])
        else:
            authored_bones.add(idx)
        verts = sorted({i for p in parts for i in span(p) if i in single})
        app_verts.extend(verts)
        if group == 'chen_tail':
            # Chen's single-bone tail pivot sits slightly behind the rump (z=6.27 vs body_z=5.90); the short buried
            # root plug (rest_z < pivot_z) rotates inside the socket while the exposed shaft (rest_z >= pivot_z) must clear the body.
            pz = model['bones'][idx]['pivot'][2]
            checked = [i for i in verts if raw_v[i, 2] >= pz - 0.05]
        else:
            checked = verts
        body_check_verts.extend(checked)
        if group in FRONT_LOCK_GROUPS:
            front_lock_verts.extend(verts)
        else:
            water_check_verts.extend(checked)
    app_verts = sorted(set(app_verts))
    on_floor = np.array([int(model['weights'][i][model['weights'][i][2] > .5]) not in loose_ends for i in app_verts])
    body_check_verts = sorted(set(body_check_verts))
    water_check_verts = sorted(set(water_check_verts))
    front_lock_verts = sorted(set(front_lock_verts))
    body_p = next(p for p in model['parts'] if 'body_surface' in p['name'])
    tri = np.array(span(body_p)).reshape(-1, 3)
    # Headwear parts excluding scalp hair shells and appendage-weighted parts.
    app_bone_set = set(authored_bones)
    for i, b in enumerate(model['bones']):
        if b['parent'] in app_bone_set:
            app_bone_set.add(i)
    hw_convex, hw_meshes = [], []
    for p in model['parts']:
        if p.get('anatomy') or 'body_surface' in p['name'] or p['name'].startswith('face_'):
            continue
        if not p['name'].startswith(HEADWEAR_PREFIXES):
            continue
        sp = span(p)
        if any(int(model['weights'][i][0]) in app_bone_set for i in sp):
            continue
        if p['count'] <= 36:
            hw_convex.append(sp)
        else:
            hw_meshes.append(np.array(sp).reshape(-1, 3))
    eye_verts = sorted({i for p in model['parts'] if 'face_eye' in p['name'] for i in span(p)})
    all_idx = list(range(len(model['weights'])))
    def to_root(M, pts):
        inv = np.linalg.inv(M[root])
        return (inv @ np.c_[pts, np.ones(len(pts))].T).T[:, :3]
    def mesh_pen(pts, T_pts):
        """Signed penetration for non-cuboid headwear meshes in body-root frame.

        Only vertices both inside the headwear AABB and within 0.45 mu of the actual mesh surface
        count as touching (eliminates empty rectangular AABB corners around curved caps/ruffles and
        far-away open-sheet normal flips).
        """
        flat = T_pts.reshape(-1, 3)
        hmin, hmax = flat.min(0), flat.max(0)
        inside = ((pts >= hmin) & (pts <= hmax)).all(1)
        out = np.full(len(pts), -1.0, float)
        if inside.any():
            p_in = pts[inside]
            uniq = np.unique(np.round(flat, 3), axis=0)
            d_surf = np.linalg.norm(p_in[:, None, :] - uniq[None, :, :], axis=-1).min(1)
            box_d = np.minimum(p_in - hmin, hmax - p_in).min(1)
            out[inside] = np.where(d_surf < 0.45, np.minimum(box_d, 0.45 - d_surf), -d_surf)
        return out
    def skin(M):
        P = BRAID_KEYS['posed'](model, M, all_idx)
        t3 = P[tri]; n = np.cross(t3[:, 1]-t3[:, 0], t3[:, 2]-t3[:, 0]); cc = t3.mean(1)
        S = P[tri[:, ::-1] if (n*(cc-np.array([0, 1, 0])*cc[:, 1:2])).sum(-1).mean() < 0 else tri]
        return P, S
    M0 = palette(model, [], 0)
    P0, S0 = skin(M0)
    P0_loc = to_root(M0, P0)
    base_body = np.maximum(-BRAID_KEYS['_closest'](P0[body_check_verts], S0), 0)
    base_hat_c = [np.maximum(BRAID_KEYS['depth'](P0[app_verts], P0[h]), 0) for h in hw_convex]
    base_hat_m = [np.maximum(mesh_pen(P0_loc[app_verts], P0_loc[T]), 0) for T in hw_meshes]
    # Rest eye box in root frame + rest overlap mask so only NEW eye occlusion fails.
    eye_mask_rest = None
    if front_lock_verts and eye_verts:
        E0, F0 = P0_loc[eye_verts], P0_loc[front_lock_verts]
        ex0, ex1 = float(E0[:, 0].min()), float(E0[:, 0].max())
        ey0, ey1 = float(E0[:, 1].min()), float(E0[:, 1].max())
        ez_cut = float(E0[:, 2].max()) + 0.25
        eye_mask_rest = (F0[:, 2] < ez_cut) & (F0[:, 0] >= ex0) & (F0[:, 0] <= ex1) & (F0[:, 1] >= ey0) & (F0[:, 1] <= ey1)
    # Water-depth minimum Y (BRAID.md §4/§7: floating waterline 4.0, max dip 2.2 => min y 1.8 at standard 9.6 height).
    water_flail = name.startswith(('water_flail', 'water_struggle'))
    water_min_y = 1.8 * (height / 9.6) if (c.get('root_support') == 'free_water' and water_flail and water_check_verts) else None
    check_floor = c.get('root_support') != 'free_water' or water_flail
    worst = {k: [-math.inf, 0.] for k in ('app_body', 'app_hat') + (('app_floor',) if check_floor else ())}
    if water_min_y is not None:
        worst['app_water'] = [-math.inf, 0.]
    min_y_seen, max_y_seen = math.inf, -math.inf
    eye_hits = []
    def note(k, v, t):
        if v > worst[k][0]:
            worst[k] = [round(float(v), 3), round(t, 3)]
    for t in samples:
        M = palette(model, all_tracks, t)
        P, S = skin(M); B = P[app_verts]
        P_loc = to_root(M, P)
        note('app_body', (-BRAID_KEYS['_closest'](P[body_check_verts], S) - base_body).max(), t)
        hat_pen = -math.inf
        for h, bh in zip(hw_convex, base_hat_c):
            hat_pen = max(hat_pen, float((BRAID_KEYS['depth'](B, P[h]) - bh).max()))
        for T, bm in zip(hw_meshes, base_hat_m):
            hat_pen = max(hat_pen, float((mesh_pen(P_loc[app_verts], P_loc[T]) - bm).max()))
        note('app_hat', hat_pen, t)
        by_min, by_max = float(P[body_check_verts, 1].min()), float(P[body_check_verts, 1].max())
        min_y_seen = min(min_y_seen, by_min); max_y_seen = max(max_y_seen, by_max)
        if check_floor:
            note('app_floor', -float(B[on_floor, 1].min()), t)
        if water_min_y is not None:
            note('app_water', water_min_y - float(P[water_check_verts, 1].min()), t)
        if front_lock_verts and eye_verts:
            F = P_loc[front_lock_verts]
            occl = (F[:, 2] < ez_cut) & (F[:, 0] >= ex0) & (F[:, 0] <= ex1) & (F[:, 1] >= ey0) & (F[:, 1] <= ey1) & (~eye_mask_rest)
            if occl.any():
                eye_hits.append((round(t, 3), int(occl.sum())))
    # Smoothness, loop-seam continuity & root-vs-distal bend report on authored appendage bones.
    max_step, seam_err = 0.0, 0.0
    root_max, distal_max = 0.0, 0.0
    for tr in all_tracks:
        if tr['channel'] != 'rotation' or tr['bone'] not in authored_bones:
            continue
        ks = tr['keys']
        peak = max(math.sqrt(k[1]**2 + k[2]**2 + k[3]**2) for k in ks)
        if tr['bone'] in root_bones:
            root_max = max(root_max, peak)
        elif tr['bone'] in distal_bones:
            distal_max = max(distal_max, peak)
        for a, b in zip(ks, ks[1:]):
            diff = max(abs(y - x) for x, y in zip(a[1:], b[1:]))
            max_step = max(max_step, diff)
        if c['loop']:
            seam_err = max(seam_err, max(abs(y - x) for x, y in zip(ks[0][1:], ks[-1][1:])))
    summary = ', '.join(f'{k} {v[0]:+.2f}@{v[1]:.2f}' for k, v in worst.items())
    extra = f', root_max {root_max:.1f} deg, distal_max {distal_max:.1f} deg' if distal_bones else ''
    print(f'  {model["id"]} {name} (appendage): {summary}, y=[{min_y_seen:.2f},{max_y_seen:.2f}], step {max_step:.1f} deg, eye_hits {len(eye_hits)}{extra}', flush=True)
    bad = {k: v for k, v in worst.items() if v[0] > touch}
    if bad or eye_hits or max_step > BRAID_KEYS['STEP'] or seam_err > 1e-3:
        raise ValueError(f'{model["id"]} {name}: appendage gate failed bad={bad} eye_hits={eye_hits[:4]} max_step={max_step:.1f} seam={seam_err:.4f}')
    return worst


ARC_SWING = 15.    # degrees the lock's tip chord must be off rest before the arc is judged
ARC_ROOT = .12     # largest share of the total joint turn the root may carry
ARC_TAIL = .40     # smallest share the last three joints carry together
ARC_SINGLE = .40   # largest share one joint may carry (a hinge)
ARC_SPREAD = 2.    # degrees a joint must turn to count as bending (all but two of them must)


def lock_arc_gate(model, name, samples, all_tracks, c):
    """Arc gate for a clip that bends a hair lock's whole chain (Reimu's sideburns, Patchouli's cheek locks).
    At every sample where the lock's tip chord lies more than ARC_SWING degrees off its rest chord the joint turns must be one
    arc and not a rigid pole or a hinge: the root carries at most ARC_ROOT of the total turn, the last three joints at least
    ARC_TAIL, no joint more than ARC_SINGLE, all but two joints turn at least ARC_SPREAD degrees, and the joints turn the same
    way (the last, which droops under gravity, excepted). Prints the worst of each and raises on a failure."""
    bc = BRAID_KEYS['braid_chain']; rotvec = BRAID_KEYS['rotvec']
    by_bone = {t['bone']: t['keys'] for t in all_tracks if t['channel'] == 'rotation'}
    for root_bone in ('hand_right', 'hand_left'):
        idx, group, parts = appendage_group(model, root_bone)
        chain = hair_chain_bones(model, root_bone)
        if group not in FRONT_LOCK_GROUPS or not chain or len(chain) < 4 or any(b not in by_bone for b in chain): continue
        rest = BRAID_KEYS['Chain'](model, root_bone).rest; v0 = rest[-1]-rest[0]; n = len(chain)
        worst = {'root': 0., 'tail': 1., 'single': 0., 'spread': n, 'dev': 0.}; bad = []
        turn = np.array([[np.degrees(np.linalg.norm(rotvec(bc.euler(k[1:4])))) for k in by_bone[b]] for b in chain])  # degrees, joint x sample
        for i, t in enumerate(samples):
            Rs = [bc.euler(by_bone[b][i][1:4]) for b in chain]; above = np.eye(3); chord = np.zeros(3)
            for j, R in enumerate(Rs):
                above = above@R; chord = chord+above@(rest[j+1]-rest[j])
            dev = math.degrees(math.acos(max(-1., min(1., float(chord@v0)/(np.linalg.norm(chord)*np.linalg.norm(v0))))))
            vec = [rotvec(R) for R in Rs]; ang = turn[:, i]; total = float(ang.sum())
            worst['dev'] = max(worst['dev'], dev)
            if dev <= ARC_SWING: continue
            axis = sum(vec); axis = axis/np.linalg.norm(axis)
            checks = {'root': ang[0]/total, 'tail': ang[-3:].sum()/total, 'single': ang.max()/total,
                      'spread': int((ang >= ARC_SPREAD).sum())}
            worst['root'] = max(worst['root'], checks['root']); worst['tail'] = min(worst['tail'], checks['tail'])
            worst['single'] = max(worst['single'], checks['single']); worst['spread'] = min(worst['spread'], checks['spread'])
            sign = [float(v@axis) for v in vec[:-1]]
            if checks['root'] > ARC_ROOT: bad.append(('root', round(t, 2), round(checks['root'], 2)))
            if checks['tail'] < ARC_TAIL: bad.append(('tail', round(t, 2), round(checks['tail'], 2)))
            if checks['single'] > ARC_SINGLE: bad.append(('single', round(t, 2), round(checks['single'], 2)))
            if checks['spread'] < n-2: bad.append(('spread', round(t, 2), checks['spread']))
            if min(sign) < -1e-3 and total > 0: bad.append(('sign', round(t, 2), round(min(sign), 3)))
        print(f'  {model["id"]} {name} ({root_bone} arc): chord up to {worst["dev"]:.0f} deg, root share {worst["root"]:.2f}, last-three share {worst["tail"]:.2f}, '
              f'one joint {worst["single"]:.2f}, joints bending >= {worst["spread"]}/{n}', flush=True)
        if bad: raise ValueError(f'{model["id"]} {name} {root_bone}: lock is not one drape arc {bad[:5]}')


def braid_length(model, hand, parts):
    pivot = model['bones'][hand]['pivot']; V = model['vertices']
    return max(math.dist(V[i*8:i*8+3], pivot) for p in parts for i in range(p['start'], p['start']+p['count']))


def flourish_tracks(model, action, samples, cfg, c):
    """Rotation flourishes on the hand bones that carry a braid. Side hair, front locks and a ponytail sit on
    the same bones on other variants and only follow the body: a hair lock never paddles, lifts or flaps."""
    tracks = []
    if action in ('hat_stumble','hat_jostle','water_plunge','water_gasp','water_recover','water_held_breath','boat_reassure'):
        for bone,side in (('hand_right',1),('hand_left',-1)):
            hand,braid=braid_carried(model,bone)
            if not braid:continue
            def gesture(t):
                if action=='water_plunge':
                    q=keyed(t,[(0,.1),(.14,1),(.35,.3),(.6,.15)])
                    return [-12*q,0,side*(9+22*q)]
                if action=='water_gasp':
                    q=keyed(t,[(0,0),(.72,0),(.8,.3),(.94,0),(1.6,0)])
                    return [4-7*q,0,side*(8+9*q)]
                if action=='water_held_breath':
                    q=keyed(t,[(0,0),(.22,.6),(.48,0),(.88,.8),(1.16,0),(1.6,0)])
                    return [2-4*q,0,side*(6+5*q)]
                if action=='water_recover':
                    return [-5*(1-smooth(t/2.8)),0,side*9*(1-smooth(t/2.8))]
                if action=='boat_reassure':
                    q=keyed(t,[(0,0),(.45,1),(1.2,.7),(2,0)])
                    return [-8*q,side*3*q,side*15*q]
                q=keyed(t,[(0,.3),(.15,1),(.35,.5),(.58,.9),(c['duration'],.3)])
                return [10*q,side*5*q,side*(12+19*q)]
            tracks.append({'bone':hand,'channel':'rotation','keys':[[round(t,8),*[round(v,5) for v in gesture(t)]] for t in samples]})
    if action in NEW_BRAID_CLIPS and 'braid_path' not in c:  # a braid_path (aquatic_tools) lays the braid itself
        d=c['duration'];paddle=action in ('hat_brim_offer','boat_nudge_young')
        def lunge(t):return bump((t-.22)/.3)
        def shaker(t):return smooth(t/.15)*(1-smooth((t-1.0)/.2))*math.sin(2*math.pi*2.5*t)
        for bone,side in (('hand_right',1),('hand_left',-1)):
            hand,braid=braid_carried(model,bone)
            if not braid:continue
            def gesture(t):
                if paddle:  # the right braid keeps holding the paddle out over every hull form's gunwale (aquatic_tools.hull_gate); the other rests
                    return [4,0,c['braid_out']+2*math.sin(2*math.pi*t/d)] if side>0 else [0,0,side*(8+3*math.sin(2*math.pi*t/d))]
                if action=='water_mouth_grip':
                    q=.5+.5*math.sin(2*math.pi*t/d);return [2-3*q,0,side*(8+5*q)]
                if action=='water_bob_lunge':
                    q=lunge(t);return [-6*q,0,side*(8+16*q)]
                if action=='hat_slide_over':
                    w=math.sin(2*math.pi*t/.7);return [0,side*3*w,side*(8+5*(.5+.5*w))]
                if action=='water_hat_shake':
                    w=shaker(t);return [0,side*10*w,side*(10+14*abs(w))]
                if action=='water_hat_push':
                    q=bump((t-.2)/.3);return [-8*q,0,side*(8+14*q)]
                q=bump((t-.3)/.3);return [-8*q,0,side*(8+16*q)]  # hat_hop_up
            tracks.append({'bone':hand,'channel':'rotation','keys':[[round(t,8),*[round(v,5) for v in gesture(t)]] for t in samples]})
    if action in ('boat_gather', 'boat_drink'):
        hand, parts = carried(model, 'hand_right')
        if parts:
            def rowing(t):
                phase = 2*math.pi*t/c['duration']
                a = bump(t/c['duration']); return [-18*a, -8*a, 12+12*a]
            tracks.append({'bone': hand, 'channel': 'rotation', 'keys': [[round(t, 8), *[round(v, 5) for v in rowing(t)]] for t in samples]})
    wave = cfg['flourishes']['braid_wave']
    if action in wave['clips'] and c.get('style') == 'genki':
        hand, parts = carried(model, 'hand_right')
        braid = [p for p in parts if p['name'].startswith('braid_lock_')]
        if braid:
            R, F, W, N = wave['raise'], wave['forward'], wave['wave'], wave['waves']
            def lift(t):
                if t < .1: return 0.
                if t < .35: return smooth((t-.1)/.25)
                if t < 1.1: return 1.
                return 1-smooth((t-1.1)/.3)
            def z(t):
                a = lift(t); w = W*math.sin(2*math.pi*N*(t-.35)/.75) if .35 <= t < 1.1 else 0.
                return R*a+w
            bc = BRAID_KEYS['braid_chain']
            names = {b['name']: i for i, b in enumerate(model['bones'])}
            swing = {'bone': hand, 'channel': 'rotation', 'keys': [[round(t, 8), round(F*lift(t), 5), 0, round(z(t), 5)] for t in samples]}
            chain = bc.chain(names)
            if chain is None:
                tracks.append(swing)
            else:
                # Keep main's open straight wave (passed down the chain with shared contact-safe lag), with zero root
                # translation so the root never floats. The root takes `root_share` of the swing and the upper braid
                # joint(s) take the rest so the braid clears the brim cleanly from its anchored head root.
                spec = json.loads((Path(__file__).resolve().parent.parent/'contact-safe/recipe.json').read_text(encoding='utf-8'))['braid_chain']
                laid = bc.follow(chain, dict(c, tracks=[swing]), spec)
                keys = {t['bone']: t['keys'] for t in laid['tracks'] if t['channel'] == 'rotation'}
                root, first = [], []
                for k0, k1 in zip(keys[chain[0]], keys[chain[1]]):
                    R0 = bc.euler(np.array(k0[1:])); kept = bc.partial(R0, wave['root_share'])
                    root.append([k0[0], *[round(v, 5) for v in bc.to_euler(kept, root[-1][1:] if root else None)]])
                    first.append([k0[0], *[round(v, 5) for v in bc.to_euler(kept.T@R0@bc.euler(np.array(k1[1:])), first[-1][1:] if first else None)]])
                tracks += [{'bone': chain[0], 'channel': 'rotation', 'keys': root}, {'bone': chain[1], 'channel': 'rotation', 'keys': first}]
                tracks += [{'bone': b, 'channel': 'rotation', 'keys': keys[b]} for b in chain[2:]]
            hat = names.get('hat_follow')
            brim = next((p for p in model['parts'] if p['name'] == 'brim_center'), None)
            if hat is not None and brim is not None:
                V = model['vertices']
                bx = [V[(brim['start']+i)*8] for i in range(brim['count'])]
                by = [V[(brim['start']+i)*8+1] for i in range(brim['count'])]
                # Only tilt an actual wide hat brim (not kotatsu's 0.4-wide centre knob); derive the far-edge hinge
                # from the brim itself so marisa, marisa_face, marisa_bean and house_marisa all pivot cleanly.
                if max(bx) - min(bx) > 2.0:
                    P = np.array(model['bones'][hat]['pivot'])
                    H = np.array([min(bx) * 0.687, min(by) + 0.74 * (max(by) - min(by)), P[2]])
                    tilt = lambda t: wave['hat_tilt']*lift(t)
                    tracks.append({'bone': hat, 'channel': 'rotation', 'keys': [[round(t, 8), 0, 0, round(tilt(t), 5)] for t in samples]})
                    tracks.append({'bone': hat, 'channel': 'position', 'keys': [[round(t, 8), *[round(float(v), 5) for v in (bc.euler(np.array([0, 0, tilt(t)]))-np.eye(3))@(P-H)]]
                                                                                for t in samples]})
    piko = cfg['flourishes']['sideburn_piko']
    if action in piko['clips']:
        start, end = {'greet': (.2, 1.2), 'joy_hop': (.3, 1.5)}[action]
        def flick(t):
            if not start <= t <= end: return 0.
            return piko['flick']*bump(((t-start)/((end-start)/piko['flicks'])) % 1)
        for bone, side in (('hand_right', 1), ('hand_left', -1)):
            hand, group, parts = appendage_group(model, bone)
            if group == 'sideburn' and parts:
                tracks.append({'bone': hand, 'channel': 'rotation', 'keys': [[round(t, 8), 0, 0, round(side*flick(t), 5)] for t in samples]})
    tremble = cfg['flourishes']['lock_tremble']
    if action in tremble['clips']:
        d = c['duration']
        def shake(t): return tremble['degrees']*keyed(t,c['effort_keys'])*math.sin(2*math.pi*tremble['hz']*t)
        for bone, side in (('hand_right', 1), ('hand_left', -1)):
            hand, parts = carried(model, bone)
            if parts:
                tracks.append({'bone': hand, 'channel': 'rotation', 'keys': [[round(t, 8), 0, 0, round(side*shake(t), 5)] for t in samples]})
    display = c.get('display')
    if display:
        # Mood displays (flourishes.mood_display): the braid, Reimu's sideburns and Chen's tails show the feeling themselves.
        names = {b['name']: i for i, b in enumerate(model['bones'])}
        def wag(spec, t, key='wags'):
            return sum(deg*math.sin(2*math.pi*hz*(t-a))*bump((t-a)/(b-a)) for a, b, deg, hz in spec.get(key, []) if a <= t <= b)
        def held(spec, key, t): return keyed(t, spec[key]) if key in spec else 0.
        def track(bone, value):
            tracks.append({'bone': bone, 'channel': 'rotation', 'keys': [[round(t, 8), *[round(v, 5) for v in value(t)]] for t in samples]})
        hand, braid = braid_carried(model, 'hand_right')
        if braid and 'braid' in display and model['id'] not in display['braid'].get('exclude', ()):
            spec = display['braid']
            track(hand, lambda t: [held(spec, 'forward_keys', t), 0, held(spec, 'out_keys', t)+wag(spec, t)])
            if spec.get('whip'):
                for k in range(1, 6):  # the wag runs down the joints, each a little later
                    joint = names.get(f'hand_right_braid_{k}')
                    if joint is not None: track(joint, lambda t, k=k: [0, 0, spec['whip']*wag(spec, t-k*spec['lag'])])
        elif 'sideburn' in display or 'cheek_lock' in display:
            for bone, side in (('hand_right', 1), ('hand_left', -1)):
                hand, group, parts = appendage_group(model, bone)
                if group in ('sideburn', 'cheek_lock') and group in display and parts:
                    spec = display[group]
                    if action in cfg['flourishes']['lock_arc']['clips'] and hair_chain_bones(model, bone):
                        # The keys are the chord the lock's tip takes (degrees away from the head and forward); the lock bends into an arc, tip first.
                        tracks += lock_arc(model, bone, group, samples, c, cfg, lambda t, spec=spec: [held(spec, 'out_keys', t)+wag(spec, t), held(spec, 'forward_keys', t)+wag(spec, t, 'forward_wags')])
                        continue
                    track(hand, lambda t, side=side, spec=spec: [held(spec, 'forward_keys', t)+wag(spec, t, 'forward_wags'), 0, side*(held(spec, 'out_keys', t)+wag(spec, t))])
        if 'tail' in display:
            spec = display['tail']
            for bone, side in (('chen_tail_right', 1), ('chen_tail_left', -1)):
                hand, group, parts = appendage_group(model, bone)
                if group == 'chen_tail' and parts:
                    late = spec.get('lag', 0.) if side < 0 else 0.
                    track(hand, lambda t, side=side, late=late: [-held(spec, 'out_keys', t), side*held(spec, 'forward_keys', t)+wag(spec, t-late), 0])
    return tracks


def family_braid_tracks(model, action, samples, keys, root, hat, c):
    """Move the braid only when it performs actual hat care at the enlarged worn brim.

    Food exchange is deliberately excluded: family feeding is mouth-to-mouth and the renderer
    follows the server's single serving from the caregiver mouth to the child's mouth.
    """
    if action=='boat_carry_young' and model['id'].startswith('marisa'):
        return [{'bone':i,'channel':'rotation','keys':[[round(t,8),*c['braid_fold']] for t in samples]}
                for i,b in enumerate(model['bones']) if b['name'] in ('hand_left','hand_right')]
    return hat['care_tracks'](model, root, samples, keys, c) if action == 'aquatic_hat_care' else []


def pinned_press(t, d=2.4):
    """Normalized top-down pin weight [0..1] synchronized with predator_mantle's press_a (0.36) and press_b (1.48)."""
    return keyed(t % d if d > 0 else t, [
        (0.00, 0.45), (0.16, 0.20), (0.36, 1.00), (0.54, 0.88),
        (0.80, 0.12), (1.06, 0.05), (1.24, 0.18), (1.48, 1.00),
        (1.66, 0.88), (1.92, 0.12), (2.14, 0.08), (d, 0.45),
    ])


def headwear_press_tracks(model, samples, c):
    """Declarative headwear compression or droop under top-down pin weight (`headwear_press`)."""
    hp = c.get('headwear_press')
    if not hp:
        return []
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    tracks = []
    for bone, spec in hp.items():
        if bone not in names:
            continue
        bi = names[bone]
        for ch in ('position', 'rotation', 'scale'):
            if ch not in spec:
                continue
            slack_v, press_v = spec[ch]['slack'], spec[ch]['press']
            rows = []
            for t in samples:
                p = pinned_press(t, c['duration'])
                rows.append([round(t, 8), *[round(lerp(a, b, p), 5) for a, b in zip(slack_v, press_v)]])
            tracks.append({'bone': bi, 'channel': ch, 'keys': rows})
    return tracks


def hat_tip_tracks(model, samples, c, height):
    """`hat_tip`: the worn hat tipped up on the side of the partner. `keys` are degrees (times a form's own `gain`, for a lower hanging
    hat), `hinge` the half width of the crown it sits on (share of the body height): it tips over the far
    edge of the crown, which keeps the far brim off her hair and face. The partner is straight beside her."""
    if 'hat_tip' not in c: return []
    tip = c['hat_tip']; bone = next(i for i, b in enumerate(model['bones']) if b['name'] == tip.get('bone', 'hat_follow'))
    gain = tip.get('gain', {}).get(model['id'], 1.); hinge = tip['hinge']*height; turn, move = [], []
    for t in samples:
        q = math.radians(gain*keyed(t, tip['keys']))
        turn.append([round(t, 8), 0., 0., round(math.degrees(c['side']*q), 5)+0.])
        move.append([round(t, 8), round(-c['side']*hinge*(1-math.cos(q)), 5)+0., round(hinge*math.sin(q), 5), 0.])
    return [{'bone': bone, 'channel': 'rotation', 'keys': turn}, {'bone': bone, 'channel': 'position', 'keys': move}]


def predator_wing_tracks(model, action, samples, c, height=9.6):
    """Articulated wing and crystal tracks for predator species (Remilia/Flandre) when declared by `predator_wings`."""
    pw = c.get('predator_wings')
    if not pw:
        return []
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    if 'predator_wing_left' not in names or 'predator_wing_right' not in names:
        return []
    d, loop = c['duration'], c['loop']
    lag = float(pw.get('crystal_lag', 0.12))

    # Read each predator model's own resting wing pose from `idle` so backward-folded redesign wings
    # stay anchored behind the shoulders instead of inheriting legacy forward-fold (+48 deg) angles.
    base_pitch, base_yaw, base_roll = 0.0, float(pw.get('fold_yaw', 48.0)), float(pw.get('fold_roll', -22.0))
    idle_clip = model.get('clips', {}).get('idle')
    if idle_clip:
        r_bi = names['predator_wing_right']
        for tr in idle_clip.get('tracks', []):
            if tr.get('bone') == r_bi and tr.get('channel') == 'rotation' and tr.get('keys'):
                k0 = tr['keys'][0]
                base_pitch, base_yaw, base_roll = float(k0[1]), float(k0[2]), float(k0[3])
                break
    tucked_back = base_yaw < 0.0
    open_scale = min(1.0, abs(base_yaw) / 36.0) if tucked_back else 1.0

    # For rump_dance on tucked-back wings, follow the back slice's rotation and XY-plane orbit around origin_z.
    rd = c.get('rump_dance') if action == 'rump_dance' else None
    rd_origin_z = -4.5
    rd_amp_low = float(rd.get('slice_amp_low', 10.5)) if isinstance(rd, dict) else 0.0
    rd_amp_top = float(rd.get('slice_amp_top', 2.0)) if isinstance(rd, dict) else 0.0
    if isinstance(rd, dict):
        if 'origin_z' in rd:
            rd_origin_z = float(rd['origin_z'])
        elif height < 5.0:
            rd_origin_z = -1.45
        elif height > 11.5:
            rd_origin_z = -2.17

    def rd_slice_amp(y):
        h_norm = min(1.0, max(0.0, y / max(height, 1e-6)))
        if height > 11.5:
            return lerp(rd_amp_low, rd_amp_top, smooth(h_norm / 0.62))
        cut = 0.86 if height < 5.0 else 0.80
        if h_norm <= cut:
            return rd_amp_low
        return lerp(rd_amp_low, rd_amp_top, smooth((h_norm - cut) / (1.0 - cut)))

    labour, resting = action in ('labor', 'labor_squeezed'), action in ('postpartum', 'postpartum_squeezed')

    def wing_rot(t, sign, slice_amp_y=0.0):
        if loop:
            t = t % d
        if labour:
            a = keyed(t, c['effort_keys'])
            if tucked_back:
                if t >= c['omen_start']:
                    yaw = base_yaw + pw['omen_open_yaw'] * open_scale * a
                    roll = base_roll + pw['omen_lift_roll'] * a
                    pitch = base_pitch + pw['omen_pitch'] * a
                elif t < c['birth_seconds']:
                    tremor = a * math.sin(2 * math.pi * pw['tremor_hz'] * t)
                    yaw = base_yaw + pw['push_open_yaw'] * open_scale * a + pw['tremor_yaw'] * tremor
                    roll = base_roll + pw['push_lift_roll'] * a + pw['tremor_roll'] * tremor
                    pitch = base_pitch + pw['push_pitch'] * a
                else:
                    span = c['cycle_seconds'] - c['birth_seconds']
                    relax = bump((t - c['birth_seconds']) / span)
                    breath = bump(((t - c['birth_seconds']) / 0.8) % 1.0) * relax
                    yaw = base_yaw + (pw['relief_open_yaw'] * relax + pw['breath_yaw'] * breath) * open_scale
                    roll = base_roll + pw['relief_droop_roll'] * relax + pw['breath_roll'] * breath
                    pitch = base_pitch + pw['relief_pitch'] * relax
                yaw = min(0.0, yaw)
                return [pitch, sign * yaw, sign * roll]
            fold_y, fold_r = pw['fold_yaw'], pw['fold_roll']
            if t >= c['omen_start']:
                yaw = fold_y - pw['omen_open_yaw'] * a
                roll = fold_r + pw['omen_lift_roll'] * a
                pitch = pw['omen_pitch'] * a
            elif t < c['birth_seconds']:
                tremor = a * math.sin(2 * math.pi * pw['tremor_hz'] * t)
                yaw = fold_y - pw['push_open_yaw'] * a + pw['tremor_yaw'] * tremor
                roll = fold_r + pw['push_lift_roll'] * a + pw['tremor_roll'] * tremor
                pitch = pw['push_pitch'] * a
            else:
                span = c['cycle_seconds'] - c['birth_seconds']
                relax = bump((t - c['birth_seconds']) / span)
                breath = bump(((t - c['birth_seconds']) / 0.8) % 1.0) * relax
                yaw = fold_y - pw['relief_open_yaw'] * relax - pw['breath_yaw'] * breath
                roll = fold_r + pw['relief_droop_roll'] * relax + pw['breath_roll'] * breath
                pitch = pw['relief_pitch'] * relax
            return [pitch, sign * yaw, sign * roll]
        if resting:
            yaw_k = keyed(t, pw['yaw_keys'])
            roll_k = keyed(t, pw['roll_keys'])
            pitch_k = keyed(t, pw['pitch_keys'])
            a_slump = keyed(t, [(0, 0), (0.8, 1), (3.2, 1), (4.4, 0), (d, 0)])
            breath = bump((t / 1.2) % 1.0) * a_slump
            roll_delta = pw['breath_roll'] * breath
            open_delta = pw['breath_yaw'] * breath
            n = c['nuzzle']
            if n['start'] <= t < n['end']:
                q = (t - n['start']) / (n['end'] - n['start'])
                e = bump(q)
                w = math.sin(2 * math.pi * n['hz'] * (t - n['start']))
                roll_delta += pw['nuzzle_roll'] * e * (0.5 + 0.5 * sign * w)
                open_delta += pw['nuzzle_yaw'] * e * abs(w)
            l = c['lick']
            if l['start'] <= t < l['end']:
                q = (t - l['start']) / (l['end'] - l['start'])
                pulse = bump((q * l['licks']) % 1.0) * bump(q)
                roll_delta += pw['lick_roll'] * pulse
            if tucked_back:
                fold_y0, fold_r0, fold_p0 = pw['yaw_keys'][0][1], pw['roll_keys'][0][1], pw['pitch_keys'][0][1]
                yaw = min(0.0, base_yaw + ((fold_y0 - yaw_k) + open_delta) * open_scale)
                roll = base_roll + (roll_k - fold_r0) + roll_delta
                pitch = base_pitch + (pitch_k - fold_p0)
                return [pitch, sign * yaw, sign * roll]
            return [pitch_k, sign * (yaw_k - open_delta), sign * (roll_k + roll_delta)]
        if 'embrace_keys' in pw:  # degrees off the resting wings: the wing on the partner's side covers it (by its size), the other only eases
            keys = pw['embrace_keys'][c['partner']] if sign == c['side'] else pw['far_keys']
            turn = [keyed(t, [(k, v[axis]) for k, v in keys]) for axis in range(3)]
            return [base_pitch+turn[0], sign*(base_yaw+turn[1]), sign*(base_roll+turn[2])]
        if action == 'rump_dance':
            asym = dance_sway(t, c)
            beat = abs(asym)
            if tucked_back:
                slice_deg = slice_amp_y * asym
                flutter = pw['flutter_yaw'] * open_scale * beat
                yaw_rel = min(0.0, base_yaw + flutter) - sign * pw.get('asym_yaw', 0.0) * open_scale * asym
                roll = base_roll + pw['flutter_roll'] * beat + sign * pw.get('asym_roll', 0.0) * asym
                pitch = base_pitch + pw.get('pitch', 0.0) * beat
                return [pitch, slice_deg + sign * yaw_rel, sign * roll]
            yaw = pw['fold_yaw'] - pw['flutter_yaw'] * beat - sign * pw.get('asym_yaw', 0.0) * asym
            roll = pw['fold_roll'] + pw['flutter_roll'] * beat + sign * pw.get('asym_roll', 0.0) * asym
            pitch = pw.get('pitch', 0.0) * beat
            return [pitch, sign * yaw, sign * roll]
        return [0.0, 0.0, 0.0]

    tracks = []
    for side, sign in (('left', -1), ('right', 1)):
        bi = names[f'predator_wing_{side}']
        wx, wy, wz = model['bones'][bi]['pivot']
        slice_amp_y = rd_slice_amp(wy) if (tucked_back and isinstance(rd, dict) and (rd_amp_low > 0.0 or rd_amp_top > 0.0)) else 0.0
        if slice_amp_y > 0.0:
            pkeys = []
            for t in samples:
                deg = slice_amp_y * dance_sway(t % d if loop else t, c)
                ang = math.radians(deg)
                ca, sa = math.cos(ang), math.sin(ang)
                pkeys.append([round(t, 8),
                              round(ca * wx + sa * (wz - rd_origin_z) - wx, 5),
                              0.0,
                              round(-sa * wx + ca * (wz - rd_origin_z) + rd_origin_z - wz, 5)])
            tracks.append({'bone': bi, 'channel': 'position', 'keys': pkeys})
        keys = [[round(t, 8), *[round(v, 5) for v in wing_rot(t, sign, slice_amp_y)]] for t in samples]
        tracks.append({'bone': bi, 'channel': 'rotation', 'keys': keys})
        for idx_c in range(4):
            cname = f'predator_crystal_{side}_{idx_c}'
            if cname not in names:
                continue
            scale_c = 0.75 + 0.12 * idx_c
            ckeys = []
            for t in samples:
                t_prev = (t - lag) % d if loop else max(0.0, t - lag)
                r_now = wing_rot(t, sign, slice_amp_y)
                r_prev = wing_rot(t_prev, sign, slice_amp_y)
                swing = (r_now[2] - r_prev[2]) * 0.45
                if labour:
                    tm = t % d
                    a = keyed(tm, c['effort_keys']) if tm < c['birth_seconds'] else 0.0
                    swing += pw.get('crystal_tremor', 0.0) * a * math.sin(2 * math.pi * pw['tremor_hz'] * tm + idx_c * 0.65)
                elif resting:
                    n = c['nuzzle']
                    if n['start'] <= t <= n['end'] + lag:
                        q = (t - n['start']) / (n['end'] - n['start'] + lag)
                        swing += pw.get('crystal_sway', 0.0) * bump(q) * math.sin(2 * math.pi * n['hz'] * (t - n['start'] - lag) + idx_c * 0.4)
                fade = 1.0 if loop else smooth(t / 0.2) * (1.0 - smooth((t - (d - 0.25)) / 0.25))
                if tucked_back:
                    ang = max(-28.0, min(28.0, -r_now[2] * 0.92 + max(-6.5, min(6.5, swing * scale_c * fade))))
                else:
                    ang = max(-6.5, min(6.5, swing * scale_c * fade))
                ckeys.append([round(t, 8), 0.0, 0.0, round(ang, 5)])
            tracks.append({'bone': names[cname], 'channel': 'rotation', 'keys': ckeys})
    return tracks


def applies(cfg, requires, ident):
    """A clip is authored into a model that has every capability tag in `requires` (a tag is a recipe group)."""
    for tag in requires:
        rule = cfg['groups'][tag]
        only, exclude = (rule, []) if isinstance(rule, list) else (rule['only'], rule.get('except', []))
        if not (any(fnmatch(ident, p) for p in only) and not any(fnmatch(ident, p) for p in exclude)): return False
    return True


def variant(c, ident):
    for v in c.get('variants', {}).values():
        if any(fnmatch(ident, p) for p in v['match']):
            return {**c, **{k: x for k, x in v.items() if k != 'match'}}
    return c


def faces(cfg, c, ident):
    """Expression timeline with every face resolved to a texture the model has."""
    folder = TEXTURES/ident; out = []
    def resolve(face):
        for f in [face]+cfg['face_fallback'].get(face, [])+['neutral']:
            if (folder/f'{f}.png').exists(): return f
        raise FileNotFoundError(f'{ident}: no texture for {face}')
    known = json.loads((ROOT/'standards/yukkuri-library/expressions/registry.json').read_text(encoding='utf-8'))['faces']
    for start, end, face in c['faces']:
        # A face the registry does not know would silently resolve to neutral through the fallback below.
        if face not in known: raise ValueError(f'{ident}: unknown face id {face!r} in a clip face timeline')
        out.append([start, end, resolve(face)])
    return out


def resolve(clips, name):
    """A preset: its `base` clip (itself possibly a preset) with its own overrides, authored once. `motion` names the clip whose
    motion code it plays (rain_huddle_left plays rain_huddle_right's, nod plays bow's)."""
    entry = clips[name]
    if 'base' not in entry: return entry
    base = resolve(clips, entry['base'])
    return {**base, 'motion': base.get('motion', entry['base']), **{k: v for k, v in entry.items() if k != 'base'}}


MOUTH_HOLD = .6  # the upper lip on the mouth card, a share of its half height above its middle


def mouth_tracks(model, samples, c):
    """`mouth_keys` [second, height]: the painted mouth drawn longer or shorter than it is, held at its upper lip, so the tongue of a licking
    face reaches down and draws back and lips open and close on the one face."""
    bone = next((i for i, b in enumerate(model['bones']) if b['name'] == 'face_mouth'), None)
    if 'mouth_keys' not in c or bone is None: return []
    card = [model['vertices'][i*8+1] for p in model['parts'] if p['name'] == 'face_mouth' for i in range(p['start'], p['start']+p['count'])]
    lip = MOUTH_HOLD*(max(card)-model['bones'][bone]['pivot'][1])
    heights = [(round(t, 8), keyed(t, c['mouth_keys'])) for t in samples]
    out = lips_out(model, bone, lip) if c.get('lips_on_skin') else lambda h: 0.
    return [{'bone': bone, 'channel': 'scale', 'keys': [[t, 1., round(h, 5), 1.] for t, h in heights]},
            {'bone': bone, 'channel': 'position', 'keys': [[t, 0., round((1-h)*lip, 5), round(out(h), 5)] for t, h in heights]}]


def lips_out(model, bone, lip):
    """How far the mouth card comes forward at a height, so that its lower lip, drawn up from where the chin falls back, does not sink into the skin
    (`lips_on_skin`). Measured over the middle of the card, where the small mouths are painted."""
    rest = sorted({(round(model['vertices'][i*8+1], 4), round(model['vertices'][i*8+2], 4)) for p in model['parts'] if p['name'] == 'face_mouth'
                   for i in range(p['start'], p['start']+p['count'])})
    ys, zs = zip(*rest); hold = model['bones'][bone]['pivot'][1]+lip; low = ys[0]+(ys[-1]-ys[0])/4
    painted = [low+(hold-low)*k/12 for k in range(13)]
    return lambda h: min(0., min(float(np.interp(hold-(hold-y)*h, ys, zs)-np.interp(y, ys, zs)) for y in painted))


def pair_fields(c):
    """What a clip of two bodies says besides its tracks, for the game to work out on the two as they stand (pose/SkinGap): `approach_keys`
    with `near` [second, share of the way to the other's skin], `press` [second, how deep it then lies on it], `stand` [second, share of the
    way to the `distance` of the two middles the clip was authored at]; `serving_keys` [second, size of the food left at the lips]; `still`
    and `lively`: the clips this one leans to when the other body is much smaller or much bigger."""
    pair = {}
    if 'approach_keys' in c:
        n = math.ceil(c['duration']/.05); rows = []
        for i in range(n+1):
            t = c['duration']*i/n
            rows.append([round(t, 4), *[round(keyed(t, c['approach_keys'].get(k, [[0, 0]])), 4) for k in ('near', 'press', 'stand')]])
        pair['approach'] = [r for i, r in enumerate(rows) if i in (0, n) or not rows[i-1][1:] == r[1:] == rows[i+1][1:]]
        if 'stand' in c['approach_keys']: pair['distance'] = c['approach_keys']['distance']
    if 'serving_keys' in c: pair['serving'] = c['serving_keys']
    pair.update({k: c[k] for k in ('still', 'lively') if c.get(k)})
    return pair


def lift_to_posed_skin(model, samples, tracks, keys):
    """A clip whose bones bend the skin after the root is grounded (the rump dance swings the rear down) is grounded again on
    the final posed body skin (not hair, which hangs on its own chains): the root rises by what the posed lowest point sits
    below the rest floor, never lower."""
    skin = TOOLS['skinned'](model, lambda n: 'body_surface' in n or n.startswith(('house_rump_core', 'house_rump_round_end')))
    floor = float(TOOLS['posed'](TOOLS['palette'](model, [], 0), skin)[:, 1].min())
    for key in keys['position']:
        lowest = float(TOOLS['posed'](TOOLS['palette'](model, tracks, key[0]), skin)[:, 1].min())
        key[2] = round(key[2]+max(0., floor-lowest), 7)


def compile_clips(model, cfg, root, ground, height, cache=None, recipe=None):
    """ground(scale, rotation) -> y offset that keeps the lowest visible point on the floor. `recipe` is the whole
    recipe the cache keys are read from, where cfg holds only some of its clips."""
    out = {}; ident = model['id']
    hat = runpy.run_path(str(Path(__file__).resolve().parent/'hat.py'))
    root_pivot = np.array(model['bones'][root]['pivot'], dtype=float)
    raw_verts = np.array(model['vertices'], dtype=float).reshape(-1, 8)
    body_parts = [raw_verts[p['start']:p['start']+p['count'], :3] for p in model['parts'] if 'body_surface' in p['name']]
    body_pts = np.unique(np.concatenate(body_parts), axis=0) if body_parts else None
    body_floor = float(body_pts[:, 1].min()) if body_pts is not None else 0.0
    def body_ground(scale, rot):
        if body_pts is None: return ground(scale, rot)
        x, y, z = map(math.radians, rot)
        cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
        row = np.array([sz*cy, (sz*sy*sx+cz*cx), (sz*sy*cx-cz*sx)]) * scale
        return float(body_floor - ((body_pts - root_pivot) @ row + root_pivot[1]).min())
    for name in cfg['clips']:
        base = resolve(cfg['clips'], name)
        if 'library_only' in cfg['clips'][name] or not applies(cfg, base['requires'], ident): continue  # library_only: authored, no runtime track
        c = variant(base, ident)
        if c.get('motion', name) == 'rump_dance': c = dance_pose_keys(c)
        if cache:
            from motion_compile_cache import lore_inputs
            key = cache.key('lore', name, [lore_inputs(recipe or cfg, name), clip_compilers(c, name, cfg)])
            saved = cache.get(key)
            if saved is not None:
                out[name] = saved
                continue
        if 'hat' in c:  # the braid works the hat (hat.py): its own root, hat and braid tracks
            tracks, worst = (hat['compile_straighten'](model, cfg, root, ground, height, c) if c['hat']['role'] == 'straighten'
                             else hat['compile_hold'](model, cfg, root, ground, height, c) if 'phases' not in c or not c['phases']
                             else hat['compile_hat'](model, cfg, root, ground, height, name, c))
            print(f"  {name} ({ident}): the braid's lobes move apart to {worst['stretch']:.2f} of their length", flush=True)
            out[name] = {'duration': c['duration'], 'loop': c['loop'], 'tracks': tracks,
                         'expression_spans': faces(cfg, c, ident), 'expression_yield': cfg['expression_yield'],
                         **({'markers': dict(c['markers'])} if 'markers' in c else {})}
            if 'stick' in c['hat'] and 'hand_right_tip' in {b['name'] for b in model['bones']}:  # the held stack stays in the tuft on the brim
                n = math.ceil(c['duration']/cfg['sample_seconds'])
                out[name]['props'] = {'item': TOOLS['stow_tracks'](model, [c['duration']*i/n for i in range(n+1)], tracks, c)}
            if cache:
                cache.put(key, out[name])
            continue
        carry_pose=name in ('boat_carry_young','boat_be_carried','boat_prepare_carry','boat_release_carry')
        # Contact preparation uses exact server-tick samples; extra keys also bound sub-tick floor drift.
        d = c['duration']; step = c.get('sample_seconds', cfg['sample_seconds'])  # a long slow clip may be sampled wider
        n = math.ceil(d/(min(.01, step) if carry_pose else step)); samples = [d*i/n for i in range(n+1)]
        carry_floor=min(model['vertices'][(p['start']+i)*8+1] for p in model['parts'] if not p.get('anatomy') and not p['name'].startswith('puff_') for i in range(p['count'])) if carry_pose else 0
        folded = []
        support_height = ground
        supine = name in cfg['export_families']['knockdown']['clips']
        if supine:
            body_ys = [model['vertices'][i*8+1] for p in model['parts']
                       if 'body_surface' in p['name'] and not p.get('anatomy') and not p['name'].startswith(('puff_', 'face_'))
                       for i in range(p['start'], p['start']+p['count'])]
            c = dict(c, turn_pivot=root_pivot[2], body_center_y=(min(body_ys)+max(body_ys))/2 if body_ys else height/2)
            folded = supine_folds(model, c)
            if folded:
                contact = runpy.run_path(str(Path(__file__).resolve().parent.parent/'contact-safe/author.py'))
                points = contact['support_points'](model, folded)
                def support_height(scale, rot):
                    row = TOOLS['euler'](rot)[1]*scale
                    return float(points[:, 1].min()-((points-root_pivot)@row+root_pivot[1]).min())
        if c.get('motion', name) == 'snuggle_right':  # the front corner of the cheek, seen from the root
            corner = body_pts-root_pivot; c = dict(c, cheek=corner[np.argmax(corner[:, 0]-corner[:, 2])], root_z=float(root_pivot[2]))
        if 'contact_tolerance' in c: samples = contact_keys(samples, c, name, height, support_height)
        keys = {'position': [], 'rotation': [], 'scale': []}
        for t in samples:
            s, r, lift, shift = state(c.get('motion', name), t, c, height)
            support=0 if c.get('root_support') in ('free_water','shared_braid') else TOOLS['bank_support'](model,s,r,shift,c['stroke']['edge']) if c.get('root_support')=='bank' else body_ground(s,r) if c.get('root_support')=='body' else support_height(s,r)-carry_floor
            for channel, value in (('position', [shift[0], support+lift, shift[1]]), ('rotation', r), ('scale', s)):
                keys[channel].append([round(t, 8), *[round(x, 7) for x in value]])
        tracks = [{'bone': root, 'channel': ch, 'keys': k} for ch, k in keys.items()]
        tracks += folded
        if supine and braid_carried(model, 'hand_right')[1]:
            supine_braid(model, name, samples, tracks, c, height)
        tracks += flourish_tracks(model, name, samples, cfg, c)+family_braid_tracks(model, name, samples, keys, root, hat, c)
        tracks += predator_wing_tracks(model, name, samples, c, height)
        tracks += headwear_press_tracks(model, samples, c)+hat_tip_tracks(model, samples, c, height)
        tracks += rump_dance_tracks(model, samples, c, height)+mouth_tracks(model, samples, c)
        if c.get('rump_dance'): lift_to_posed_skin(model, samples, tracks, keys)
        tracks += push_tracks(model, c, height)
        tracks += appendage_tracks(model, samples, c)
        tracks += hair_chain_tracks(model, samples, c, cfg)
        tracks += curl_limb_tracks(model, samples, tracks, c)
        apply_rump_braid_follow(model, samples, tracks, c, height)
        curled = curl_limbs(model, c)
        if not curled: lock_arc_gate(model, name, samples, tracks, c)  # a lock laid round a partner rests on it, it does not hang
        if 'body_hull_gate' in c: body_hull_gate(model, name, samples, tracks, c)
        fields = {}
        if BRAID_KEYS['authored'](c):
            tracks += BRAID_KEYS['tracks'](model, name, c, samples, tracks, TOOLS['palette'])
            tip = BRAID_KEYS['tip_track'](model, samples, tracks, TOOLS['palette'])
            BRAID_KEYS['gate'](model, name, samples, tracks, tip, c, TOOLS['palette'])
            fields = {**({'markers': dict(c['markers'])} if 'markers' in c else {}), 'tip': tip}
            if 'contacts' in c: fields['contacts'] = json.loads(json.dumps(c['contacts']))
        elif name in TOOLS['EXPORT_CLIPS']:
            if name not in NEW_BRAID_CLIPS: tracks += TOOLS['braid_tracks'](model, name, samples, c)
            more, fields = TOOLS['extras'](model, name, samples, tracks, c); tracks += more
        elif 'braid_path' in c:  # a land clip played by the captain of a hat boat: only her braid lies elsewhere
            tracks += TOOLS['path_tracks'](model, name, samples, tracks, c)
            TOOLS['hull_gate'](model, name, samples, tracks, None, c)
            if 'markers' in c: fields = {'markers': dict(c['markers'])}
        elif 'markers' in c: fields = {'markers': dict(c['markers'])}  # beats the game reads (ClipMarkers), e.g. hop_leg
        if 'hair_chain_keys' in c and any(v.get('group') == 'braid_chain' for v in c['hair_chain_keys'].values()):
            tip = BRAID_KEYS['tip_track'](model, samples, tracks, TOOLS['palette'])
            BRAID_KEYS['continuity'](model, name, tracks)
            fields['tip'] = tip
        if curled:
            if any(group == 'braid_chain' for _, group, *_ in curled): fields['tip'] = BRAID_KEYS['tip_track'](model, samples, tracks, TOOLS['palette'])
            appendage_gate(model, name, samples, tracks, {**c, 'hair_chain_keys': {bone: {'group': group} for bone, group, *_ in curled}}, height, TOOLS['palette'])
        elif 'appendage_keys' in c or 'hair_chain_keys' in c:
            appendage_gate(model, name, samples, tracks, c, height, TOOLS['palette'])
        if 'stick' in c:
            c = STICK['placed'](TOOLS, model, tracks, c, height)
            fields['props'] = STICK['stand_stick'](TOOLS, model, samples, tracks, c)
        if pair_fields(c): fields['pair'] = pair_fields(c)
        out[name] = {'duration': d, 'loop': c['loop'], 'tracks': tracks,
                     'expression_spans': faces(cfg, c, ident), 'expression_yield': cfg['expression_yield'], **fields}
        if 'tilt_max' in c:
            if 'tilt_why' not in c:
                raise ValueError(f'{name}: tilt_max requires tilt_why')
            out[name].setdefault('parameters', {}).update({'tilt_max': c['tilt_max'], 'tilt_why': c['tilt_why']})
        if 'game_parameters' in c:  # recipe numbers the game reads with the clip (ClipMarkers.parameters)
            out[name].setdefault('parameters', {}).update({k: c[k] for k in c['game_parameters']})
        if 'hat_transfer' in c:out[name]['hat_transfer']=c['hat_transfer']
        if cache:
            cache.put(key, out[name])
    for name in cfg.get('braid_use', {}).get('clips', ()):
        if name in out: out[name]['braid_use'] = True  # its own braid grips, carries or strokes (recipe braid_use)
    for name in ('boat_paddle', 'boat_paddle_braid'):
        if name in out:
            source = cfg['clips'][name]
            out[name].setdefault('parameters', {})['stroke'] = dict(source['capture_stroke'] if 'capture_stroke' in source else source['stroke'])
    holds = {where: out[clip] for where, clip in (('ashore', 'braid_item_hold'), ('aboard', 'boat_paddle')) if clip in out}
    for name, clip in out.items():
        if 'hat' in cfg['clips'][name] and 'props' in clip:  # the hat clips that keep the held stick (hat.stick), from either hold
            if len(holds) == 2:
                def gate():
                    TOOLS['stow_gate'](model, name, clip['tracks'], clip['props']['item'], holds, variant(cfg['clips'][name], ident))
                    return True
                if cache:
                    # stow_gate also measures the stick from HOLD (top, blade, twig radius),
                    # which the exported clip and hold payloads do not carry.
                    cache.memo('stow-gate', name, [clip, holds, variant(cfg['clips'][name], ident), TOOLS['HOLD']], gate)
                else:
                    gate()
            else: print(f'  {name}: stick gate skipped (the hold clips are not in this export)', flush=True)
    return out


def height_of(model):
    raw = np.array(model['vertices']).reshape(-1, 8)
    body = np.concatenate([raw[p['start']:p['start']+p['count'], :3] for p in model['parts'] if 'body_surface' in p['name']])
    return float(body[:, 1].max()-body[:, 1].min())


def compile_selected(path, model_hash, fits, cfg, recipe, contact_cfg, compiler_hashes, names, follows):
    """One model of a family export in a worker process: the family's clips and its cache."""
    import sys
    sys.path.insert(0, str(ROOT/'scripts'))
    import placement_fit
    from motion_compile_cache import model_cache
    model = placement_fit.fitted(path, fits); ident = model['id']
    # 'family': this export measures floor and height its own way, so its entries stay apart from the full export's.
    cache = model_cache(ROOT, ident, model_hash, fits.get(ident), [compiler_hashes, contact_cfg, 'family'])
    contact_author = runpy.run_path(str(Path(__file__).resolve().parent.parent/'contact-safe/author.py'))
    root = next(i for i, bone in enumerate(model['bones']) if bone['name'] == 'root')
    pivot = np.array(model['bones'][root]['pivot'])
    points = contact_author['support_points'](model); floor = float(points[:, 1].min())
    def ground(scale, rot):
        x, y, z = map(math.radians, rot); cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
        row = np.array([sz*cy, (sz*sy*sx+cz*cx), (sz*sy*cx-cz*sx)])*scale
        return float(floor-((points-pivot)@row+pivot[1]).min())
    authored = compile_clips(model, cfg, root, ground, height_of(model), cache=cache, recipe=recipe)
    # A clip whose braid this model lays by key poses keeps them; the follow would replace its chain root.
    actions = [name for name in cfg['braid_follow'] if name in names and name in authored
               and not BRAID_KEYS['authored'](variant(cfg['clips'][name], ident))
               and 'hair_chain_keys' not in variant(cfg['clips'][name], ident)
               and not curl_limbs(model, variant(cfg['clips'][name], ident))] if follows else []
    follow = dict(contact_cfg['braid_follow'], actions=actions)
    authored = contact_author['follow_and_chain'](model, dict(contact_cfg, braid_follow=follow), authored,
                                                  set(TOOLS['EXPORT_CLIPS']), cache)
    return authored, cache


def said(row):
    """A row of data without the words about it."""
    return {k: said(v) for k, v in row.items() if k != 'about'} if isinstance(row, dict) else row


def write_colours(path, colours, check):
    """The colours of the mark of a birth, a column each of an 8 x 8 picture (pose/BirthOpening)."""
    from PIL import Image
    picture = Image.new('RGBA', (8, 8))
    for x, colour in enumerate(colours): picture.paste(colour, (x, 0, x+1, 8))
    if check:
        with Image.open(path) as known: assert known.convert('RGBA').tobytes() == picture.tobytes(), f'Stale export: {path.relative_to(ROOT)}'
    else: picture.save(path)


def export_family(family, prune_only=False, check=False):
    """Export only this new clip family, preserving unrelated selected meshes, cheek morphs and existing clips."""
    import hashlib,sys
    sys.path.insert(0,str(ROOT/'scripts'))
    import headless_server, placement_fit
    from motion_compile_cache import compiler_scope, map_models
    headless_server.below_normal_priority()
    from motion_layout import dump_resource
    def write(path, text):
        if check:
            assert path.read_text(encoding='utf-8') == text, f'Stale export: {path.relative_to(ROOT)}'
        else:
            path.write_text(text,encoding='utf-8',newline='\n')
    here=Path(__file__).resolve().parent
    resource=ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'
    manifest=ROOT/'art/source/motion-corrections/manifest.json'
    cfg=json.loads((here/'recipe.json').read_text(encoding='utf-8'))
    contact_cfg=json.loads((here.parent/'contact-safe/recipe.json').read_text(encoding='utf-8'))
    authored_names=set(cfg['clips']) | set(contact_cfg['actions']) | set(contact_cfg['sequences']) | set(contact_cfg['braid_follow']['actions'])
    selection=cfg['export_families'][family]
    follows=selection.get('braid_follow',False)
    include_birth=selection.get('birth_pose')
    include_side_profile=selection.get('side_profile',False)
    contact_author=runpy.run_path(str(here.parent/'contact-safe/author.py'))
    names=selection['clips'] if 'clips' in selection else runpy.run_path(str(here/selection['clip_source']))[selection['clip_field']]
    recipe=cfg
    cfg=dict(cfg,clips={name:resolve(cfg['clips'],name) for name in names})
    payload=json.loads(resource.read_text(encoding='utf-8'));fits=placement_fit.load()
    payload['revision']=RUNTIME_REVISION
    births=json.loads((here/'births.json').read_text(encoding='utf-8')); ways=births['ways']; ways_clips=[clip for way in ways.values() for clip in way['clips'].values() if 'labor' in clip]
    birth_poses={'format':1,'units':'model_pixels','ticks_per_second':20,'ways':said(ways),'variants':{}}
    compiled={}
    if not prune_only:
        compiler_hashes=compiler_scope(ROOT,fingerprints()['aquatic_shared'])[1]
        sources={ident:ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json' for ident in payload['models']}
        compiled=map_models(compile_selected,{ident:(path,hashlib.sha256(path.read_bytes()).hexdigest(),fits,cfg,recipe,contact_cfg,
                                                     compiler_hashes,names,follows) for ident,path in sources.items()})
        compiled=dict(compiled)
    for ident,revision in payload['models'].items():
        model=placement_fit.fitted(ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json',fits)
        revision['clips']={name:clip for name,clip in revision['clips'].items() if name in authored_names or name in model['clips']}
        if prune_only: continue
        root=next(i for i,bone in enumerate(model['bones']) if bone['name']=='root')
        pivot=np.array(model['bones'][root]['pivot'])
        authored=compiled[ident]
        if include_birth:
            clips={}
            # Those of other families stand in the resource already, with its own bone names.
            for name in [*ways_clips,*include_birth]:
                clip,bone=(authored[name],root) if name in authored else (revision['clips'].get(name),revision['bone_names'].index('root'))
                if clip:clips[name]=dict(duration=clip['duration'],loop=clip['loop'],**{tr['channel']:tr['keys'] for tr in clip['tracks'] if tr['bone']==bone})
            if clips:birth_poses['variants'][ident]=dict(pivot=pivot.tolist(),clips=clips)
        for clip in authored.values():
            for track in clip['tracks']:
                name=model['bones'][track['bone']]['name']
                if name not in revision['bone_names']:revision['bone_names'].append(name)
                track['bone']=revision['bone_names'].index(name)
        revision['clips'].update(authored)
        contact_author['close_loops'](model,revision['clips'])
        print('Exported selected lore clips:',ident,flush=True)
    if include_birth:
        write(resource.parent/'live_birth_pose.json',json.dumps(birth_poses,ensure_ascii=False,separators=(',',':'))+'\n')
        write_colours(resource.parent.parent/'textures/entity/birth.png',births['colours'],check)
    write(resource,dump_resource(payload))
    if include_side_profile:
        sys.path.insert(0,str(here))  # imported, not run by path: its worker processes must find it
        import side_profile
        write(resource.parent/'side_profile.json',side_profile.build())
    entry=json.loads(manifest.read_text(encoding='utf-8'))
    for field,path in (('recipe',here.parent/'contact-safe/recipe.json'),('author',here.parent/'contact-safe/author.py'),
                       ('lore_recipe',here/'recipe.json'),('lore_author',here/'author.py'),('lore_aquatic_tools',here/'aquatic_tools.py'),('runtime',resource),
                       ('braid_rescue_recipe',ROOT/'standards/yukkuri-library/interactions/braid-water-rescue/recipe.json'),
                       ('braid_rescue_author',ROOT/'standards/yukkuri-library/interactions/braid-water-rescue/author.py'),
                       ('braid_rescue_geometry',ROOT/'src/main/resources/assets/mcyukkuri/yukkuri_presentation/braid_rescue.json')):
        entry[field]=path.relative_to(ROOT).as_posix();entry[field+'_sha256']=hashlib.sha256(path.read_bytes()).hexdigest()
    if include_side_profile:
        profile_path=resource.parent/'side_profile.json'
        entry['side_profile']=profile_path.relative_to(ROOT).as_posix()
        entry['side_profile_sha256']=hashlib.sha256(profile_path.read_bytes()).hexdigest()
    if include_birth:
        pose_path=resource.parent/'live_birth_pose.json'
        entry['birth_pose']=pose_path.relative_to(ROOT).as_posix()
        entry['birth_pose_sha256']=hashlib.sha256(pose_path.read_bytes()).hexdigest()
    write(manifest,json.dumps(entry,ensure_ascii=False,indent=2)+'\n')


if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser(description='Export recipe-selected lore motion families.')
    parser.add_argument('--check',action='store_true',help='Compare selected exports without writing files.')
    parser.add_argument('--prune',action='store_true',help='Remove clips absent from both authoring recipes, preserving every retained clip.')
    parser.add_argument('--family',required=True,choices=json.loads((Path(__file__).parent/'recipe.json').read_text(encoding='utf-8'))['export_families'])
    args=parser.parse_args()
    export_family(args.family,prune_only=args.prune,check=args.check)
