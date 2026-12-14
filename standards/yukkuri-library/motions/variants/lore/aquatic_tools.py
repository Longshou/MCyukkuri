"""Aquatic Marisa tool clips: the paddle twig, the braid cradle, the mouth bite, capsize and self-rescue (project original).

Imported by author.py (compile_clips). Every number that the game or a preview needs at run time is written into the
exported clip itself, so both read the same data:

- ``props.item``: the one held stack (the twig prop) placed in the frame of ``bone`` (the braid tuft,
  ``hand_right_tip``) at that bone's pivot; a rowing clip and the braid's own hold pose share this slot. Keys are ``[t, px, py, pz, rx, ry, rz]`` in model units and degrees, rotation composed
  Rz*Ry*Rx like every bone track; the prop's own ``socket`` (its grip) is the origin that the keys place.
- ``markers``: named clip seconds (``power_start``/``power_end`` for the stroke, contact beats for the others).
- ``contacts``: where a body touches something, as a bone and a rest-space point on it (``mouth`` uses the game's
  mouth attachment instead of a bone point).

The braid is the only tool besides the mouth (no rope or knot): the tuft wraps the twig's grip, curls into a scoop
for a young, or hooks over a brim. Whole-body pitch plus roll stays within about 12 degrees; effort is squash,
stretch, small shifts, yaw and the face.
"""
from pathlib import Path
import json, math, sys
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'contact-safe'))
import braid_chain
sys.path.insert(0, str(Path(__file__).resolve().parent))
import braid_keys

ROOT = Path(__file__).resolve().parents[5]
sys.path.insert(0, str(ROOT/'scripts'))
from pose_client import compose as core_compose
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
BRAID = ASSETS/'yukkuri_presentation/braid_rescue.json'
WORN_HAT = ASSETS/'yukkuri_props/aquatic_basin_hat.json'  # the hat an aquatic Marisa is drawn wearing
BOUNDS = json.loads((ASSETS/'yukkuri_presentation/hull_bounds/aquatic_basin_hat_turned.json').read_text(encoding='utf-8'))
RECIPE = json.loads((Path(__file__).resolve().parent/'recipe.json').read_text(encoding='utf-8'))
SHARED, BOAT_BRAID = RECIPE['paddle_shared'], RECIPE['boat_braid']
PULL = (0., 1.)  # the whole power half, as fractions of power_start..power_end, where the blade and the tuft must be under water
FOLLOW = json.loads((Path(__file__).resolve().parents[1]/'contact-safe/recipe.json').read_text(encoding='utf-8'))['braid_chain']

PADDLE_CLIPS = ('boat_paddle', 'hat_brim_offer', 'boat_nudge_young')
NEW_CLIPS = ('braid_cradle_lift', 'be_cradled', 'mouth_bite_hold', 'boat_thrown', 'water_hat_climb', 'water_hat_right',
             'boat_cargo_stow', 'boat_cargo_fetch', 'boat_jettison', 'boat_rim_peek', 'braid_rescue_reach', 'braid_rescue_hold',
             'braid_rescue_settle', 'boat_board', 'boat_feed_young', 'hat_hop_up', 'boat_drift', 'boat_steady', 'kid_brim_splash',
             'kid_mimic_paddle', 'kid_hide_behind', 'bank_beckon', 'water_beckon', 'braid_head_set', 'braid_head_take', 'boat_labor',
             'boat_paddle_braid', 'boat_shelter')
# Beats were authored on these lengths; the recipe duration rescales them (boat_thrown 0.6 s, water_hat_right 1.6 s).
AUTHORED = {'boat_thrown': 1.2, 'water_hat_right': 2.0}
# A real item held in the braid tuft (the same vanilla stick the paddle clips row with): the hold overlay ashore, pick and place.
# Aboard the hold is boat_paddle's own loop start (the game samples it at 0), so rowing and holding share one grip.
HELD_CLIPS = ('braid_item_hold', 'braid_item_pick', 'braid_item_place')
EXPORT_CLIPS = PADDLE_CLIPS+NEW_CLIPS+HELD_CLIPS+('boat_puff',)


def smooth(x):
    x = min(1., max(0., x)); return x*x*(3-2*x)


def bump(x):
    return math.sin(math.pi*min(1., max(0., x)))**2


def lerp(a, b, q): return a+(b-a)*q


def keyed(t, keys):
    if t <= keys[0][0]: return keys[0][1]
    for (a, x), (b, y) in zip(keys, keys[1:]):
        if t <= b: return lerp(x, y, smooth((t-a)/(b-a)))
    return keys[-1][1]


def keyed_linear(t, rows):
    """Piecewise-linear map through [[x, y], ...] (x ascending)."""
    for (a, x), (b, y) in zip(rows, rows[1:]):
        if t <= b: return x+(y-x)*min(1., max(0., (t-a)/(b-a)))
    return rows[-1][1]


def euler(r):
    return braid_chain.euler(r)


def to_euler(R):
    """Degrees [x, y, z] with R = Rz Ry Rx."""
    y = math.asin(max(-1., min(1., -R[2, 0])))
    if abs(R[2, 0]) < .9999:
        x = math.atan2(R[2, 1], R[2, 2]); z = math.atan2(R[1, 0], R[0, 0])
    else:
        x = math.atan2(-R[1, 2], R[1, 1]); z = 0.
    return [math.degrees(x), math.degrees(y), math.degrees(z)]


def aim(v, d):
    """Smallest rotation turning direction v onto d."""
    v, d = v/np.linalg.norm(v), d/np.linalg.norm(d); axis = np.cross(v, d); s = np.linalg.norm(axis); c = float(v@d)
    if s < 1e-9: return np.eye(3)
    k = axis/s; K = np.array([[0, -k[2], k[1]], [k[2], 0, -k[0]], [-k[1], k[0], 0]])
    return np.eye(3)+s*K+(1-c)*K@K


def polar(A):
    U, _, Vt = np.linalg.svd(A); R = U@Vt
    if np.linalg.det(R) < 0: U[:, -1] *= -1; R = U@Vt
    return R


def unwrap(rows):
    """Keep consecutive Euler samples continuous so linear key interpolation never spins the long way round."""
    out = []
    for row in rows:
        if out: row = [v+360*round((p-v)/360) for v, p in zip(row, out[-1])]
        out.append(row)
    return out


# ---- whole-body root poses -------------------------------------------------------------------------------------------

def paddle_spec(c):
    """The clip's paddle block over the shared one (`aim` merges one level)."""
    p = dict(SHARED, **c['paddle']); p['aim'] = dict(SHARED['aim'], **c['paddle']['aim']); return p


def paddle_phase(t, c):
    """Stroke phase u in [0, 1): the power half is u < .5, from power_start to power_end."""
    m = c['markers']; return ((t-m['power_start'])/c['duration']) % 1.


def state(action, t, c, height):
    """Root (scale, rotation, lift, [x, z] shift) for the clips owned here; None when author.py keeps its own."""
    s, r, lift, shift = [1., 1., 1.], [0., 0., 0.], 0., [0., 0.]
    d = c['duration']
    if action in AUTHORED: t, d = t*AUTHORED[action]/d, AUTHORED[action]
    if action in ('boat_paddle', 'boat_paddle_braid'):
        # Seated low in the hull: lean into the catch, drive back through the power half with a small squash and a
        # shoulder twist toward the braid side, the body leading the braid by `body_lead_seconds`; the recovery
        # straightens. Pitch -5..+.5, roll <= 1 (more would dip the held-out braid onto the gunwale). No aft shift and
        # little lean back: at the stern seat her rear hair is at the lily-pad hull's lip when she turns.
        u = paddle_phase(t+c['body_lead_seconds'], c); power = u < .5; q = smooth(u/.5) if power else smooth((u-.5)/.5)
        drive = bump(u/.5) if power else 0.
        s = [c['width']+.02*drive, c['height']-.03*drive, c['width']+.015*drive]
        r = [lerp(-5, .5, q) if power else lerp(.5, -5, q), c.get('twist', 1.)*(lerp(-7, 6, q) if power else lerp(6, -7, q)), -.5-.5*drive]
        if 'lean' in c:
            # Without a stick (boat_paddle_braid) her braid itself must reach the water beyond the brim: she rolls out to her
            # braid side by `lean` degrees (her pitch scaled by `pitch_share`, so pitch and roll together stay within 12) and
            # shifts `lean_out` that way from the catch through the pull, comes upright early in the recovery and sits as
            # boat_paddle does at the loop's seam, where a drift turn hands over.
            k = lean_share(paddle_phase(t, c)); r[0] *= c['pitch_share']; r[2] -= c['lean']*k; shift = [v*k for v in c['lean_out']]
        if 'anchor' in c:
            # User 12-08 (PD-09): a young huddles on the brim against her non-braid side while she rows home in the rain. That
            # side where it leans keeps its place across the stroke (`anchor`: the point held): she leans out over it like a hinge,
            # her seat sliding that way, and twists her shoulders `twist` of the full turn; path_tracks keeps the tuft's stroke
            # in the water off her braid side (`lean_out` x there is how far out it strokes).
            shift[0] = held_side(c['anchor'], s, r, c['width'])
    elif action == 'bank_beckon':
        # Ashore at the water's edge (Beckon): she turns her braid side to the water before her (yaw is free) and leans
        # sideways over the bank edge (21..24.5 deg roll, only mild residual squash height 0.90..0.86; approved tilt_max
        # and tilt_why in recipe.json) so the braid reaches under the surface without flattening her body; she eases up
        # slightly as it lifts out, swaying a little with the stroke. braid_path 'stroke'.
        u = paddle_phase(t, c); b = c['stroke']; press = min(1., max(0., -stroke(u, b)[0]/b['depth']))
        s = [1.02+.02*press, .90-.04*press, 1.02+.02*press]
        r = to_euler(euler([0, b['turn']+4*math.sin(2*math.pi*u), 0])@euler([-2-1.5*press, 0, -21-3.5*press]))
        shift[1] = -b['lean_out']
    elif action == 'water_beckon':
        # Beckon while swimming beside her hat: treading water she turns her braid side to it (yaw free) and leans into each
        # stroke, the face kept up; the tuft follows `stroke` like bank_beckon's, reaching out toward the hat under the surface
        # and drawing in to her side through the pull, then lifting clear and swinging back out. Pitch +.5..+2, roll 7..9 (<= 12).
        u = paddle_phase(t, c); b = c['stroke']; press = min(1., max(0., -stroke(u, b)[0]/b['depth']))
        s = [1.02+.03*press, .95-.05*press, 1.02+.03*press]
        r = to_euler(euler([0, b['turn']+4*math.sin(2*math.pi*u), 0])@euler([2-1.5*press, 0, -7-2*press]))
        shift[1] = -b['lean_out']
    elif action == 'braid_cradle_lift':
        # Reach toward the young beside the hull (lean and look to the braid side), scoop, lift it in front of her and set it
        # down, watching it the whole way. Lean <= 6; the yaw follows the braid round to the front, the body edging forward
        # off the stern wall while she turns so her rear hair stays clear of the lip.
        lean = keyed(t, [(0, 0), (.5, 1), (.8, 1), (1.5, .4), (2.0, .6), (2.4, 0)])
        effort = bump((t-.8)/.7)
        s = [1+.03*lean+.03*effort, 1-.05*lean-.05*effort, 1+.02*lean+.03*effort]
        r = [-4*lean, keyed(t, [(0, 0), (.5, -14), (.8, -14), (1.3, -8), (1.8, -6), (2.4, 0)]), -5*lean*(1-smooth((t-.8)/.6))]
        shift[0] = .25*lean; shift[1] = -.6*lean
    elif action == 'braid_head_set':
        # braid_cradle_lift's structure with the endpoint on her own head: lean and look to the braid side to take the child,
        # come upright and sink a little while the braid raises it over her crown, a small weight bob as it lands (place),
        # then settle. Lean <= 6; like braid_cradle_lift she edges forward off the stern wall while turned, so her rear hair
        # stays clear of the lip.
        lean = keyed(t, [(0, 0), (.5, 1), (.9, 1), (1.4, 0), (d, 0)])
        sink = bump((t-1.05)/.85); bob = bump((t-1.88)/.3)
        s = [1+.03*lean+.02*sink+.035*bob, 1-.05*lean-.04*sink-.07*bob, 1+.02*lean+.02*sink+.03*bob]
        r = [-3*lean, keyed(t, [(0, 0), (.5, -14), (.9, -14), (1.5, -4), (2.4, 0)]), -5*lean]
        shift[0] = .25*lean; shift[1] = -.6*max(lean, abs(r[1])/14)
    elif action == 'braid_head_take':
        # braid_head_set run backwards through matching markers (recipe mirror.map), so both read as one motion.
        m = c['mirror']['map']; u = keyed_linear(t, m)
        return state('braid_head_set', u, RECIPE['clips']['braid_head_set'], height)
    elif action == 'be_cradled':
        # A young held in the curled tuft: sags into the scoop (wider, lower), a little limp, swaying with the carrier.
        w = 2*math.pi*t/d
        s = [1.07+.012*math.sin(w), .88-.015*math.sin(w), 1.06]; r = [4+1.5*math.sin(w+.7), 0, 3*math.sin(w)]
    elif action == 'mouth_bite_hold':
        # Bite and hold a brim or a young's headwear: head forward to the contact, then two hard backward yanks per loop
        # (quick heave back with the whole body squashed and widened, slower ease forward) with a yaw worry. Pitch -8..-3.
        u = (t % (d/2))/(d/2); tug = smooth(u/.3) if u < .3 else 1-smooth((u-.3)/.7)
        s = [1+.12*tug, .93-.17*tug, 1+.1*tug]; r = [-8+6*tug, 10*math.sin(2*math.pi*t/d), 2*math.sin(4*math.pi*t/d)]
        shift[1] = -1.6+4.2*tug
    elif action == 'boat_thrown':
        # Pitched out as the hat capsizes: a stretched startle with a half yaw spin and a wobble (pitch + roll <= 12),
        # then the splash squash. The server owns the arc; no lift is added.
        spin = smooth(t/.8); splash = bump((t-.82)/.38)
        s = [.94+.13*splash, 1.1-.08*smooth(t/.8)-.2*splash, .94+.11*splash]
        r = [-4*math.sin(math.pi*min(1, t/.8))+3*splash, 200*spin, 7*math.sin(2*math.pi*t/.55)*(1-smooth((t-.7)/.3))]
        shift[1] = -.71*(1-math.cos(math.radians(r[1])))  # the spin turns about the root pivot, .71 behind the body's middle
    elif action == 'water_hat_climb':
        # Boarding from water over the floating brim: reach & bite (0..0.35), hook braid & coil (0.35..0.85),
        # heave up and crest over the brim in one arc (0.85..1.35), drop into the crown with a landing squash
        # (1.35..1.58), and rebound-settle to upright rest (1.58..1.80). |pitch| + |roll| <= 10.5 deg throughout.
        bite = keyed(t, [(0, 0), (.35, 1), (.85, 1), (1.35, .6), (1.55, 0), (1.8, 0)])
        coil = bump((t-.62)/.30)
        heave = bump((t-.85)/.46)
        land = bump((t-1.44)/.24)
        sy = 1 + .04*bump(t/.40) - .16*coil + .12*heave - .17*land
        sx = 1 - .02*bump(t/.40) + .08*coil - .05*heave + .09*land
        sz = 1 + .02*bump(t/.40) + .07*coil - .04*heave + .08*land
        s = [sx, sy, sz]
        pitch = keyed(t, [(0, 0), (.35, -6), (.75, -6), (.98, -8), (1.22, 2.5), (1.42, 3), (1.55, -4), (1.68, 1), (1.8, 0)])
        yaw = keyed(t, [(0, 0), (.35, -4), (.75, -10), (1.05, -6), (1.30, 3), (1.55, 0), (1.8, 0)])
        roll = keyed(t, [(0, 0), (.45, -2.5), (.78, -3), (1.05, -2), (1.28, 2), (1.55, -2), (1.68, 1), (1.8, 0)])
        r = [pitch, yaw, roll]
        arc = bump((t-.85)/.68)
        lift = height*.24*arc
        shift[1] = -1.0*bite - height*.10*bump((t-.85)/.56)
    elif action == 'water_hat_right':
        # Righting the capsized hat: bite its brim, tug and twist it up (yaw is free), push the far side over with the braid,
        # let go and sit back. Pitch -6..+5, roll <= 4.
        bite = keyed(t, [(0, 0), (.3, 1), (1.5, 1), (1.8, 0)])
        heave = keyed(t, [(0, 0), (.6, 0), (.9, -1), (1.2, 1), (1.5, .4), (2.0, 0)])
        s = [1+.06*max(0, -heave)-.02*max(0, heave), 1-.12*max(0, -heave)+.07*max(0, heave), 1+.05*max(0, -heave)]
        r = [-6*bite+5*max(0, heave)*bite, keyed(t, [(0, 0), (.6, 0), (1.2, -24), (1.6, -18), (2.0, 0)]), 4*math.sin(math.pi*min(1, max(0, t-.6)/.9))]
        shift[1] = -.5*bite+.4*max(0, heave)
    elif action == 'boat_rim_peek':
        # A baby on the bow perch by day leaning out over the front rim to look at the water: stretched 4 % toward it,
        # tipped 7 degrees forward, scanning left and right, an excited little bob, then one glance back at its mother
        # over its shoulder (the body turns 60 degrees, the lean relaxes, it stays forward off the wall) and back to the water.
        look_back = keyed(t, [(0, 0), (3.5, 0), (3.8, 1), (4.3, 1), (4.7, 0)])
        lean = 1-look_back; bob = bump((t-1.0)/.35)+bump((t-1.45)/.35)
        s = [1-.01*lean+.03*bob, 1+.04*lean-.06*bob, 1-.01*lean+.02*bob]
        r = [-7*lean, keyed(t, [(0, 0), (.8, -14), (1.6, -14), (2.3, 12), (3.1, 12), (3.5, 0)])+60*look_back,
             1.5*math.sin(2*math.pi*t/d)*lean]
        lift = .04*height*(bump((t-1.1)/.3)+bump((t-1.55)/.3))  # two little hops of excitement
        shift[1] = -.35
    elif action == 'boat_cargo_stow':
        # Head down into the opening before her to the crown larder: stow lets the mouthful go at the bottom.
        # Pitch to -10, a squash and a small forward reach.
        dip = keyed(t, [(0, 0), (.35, 1), (.65, 1), (1.0, 0)])
        s = [c['width']+.05*dip, c['height']-.12*dip, c['width']+.07*dip]; r = [-10*dip, 0, 1.5*math.sin(math.pi*t/d)]
        shift[1] = -1.3*dip
    elif action == 'boat_cargo_fetch':
        # Bend clearly down into the hat bowl toward the crown larder, take one portion at bite (0.5 s / 10 t) with a
        # crisp extra nod, and lift back upright with a light settle so consecutive fetches read as distinct dips.
        # Seated behind the 4 mu brim, pitching to -28 deg (approved tilt_max 30, root_support body, body_hull_gate 0.3)
        # brings her mouth down to the hat floor while shifting slightly aft (+0.85..+0.93) keeps her clear of the bow wall;
        # the braid stays laid over the brim (braid_path rest).
        dip = keyed(t, [(0., 0.), (.36, 1.), (.60, 1.), (.86, 0.), (1., 0.)])
        bite = bump((t-.38)/.24)
        settle = bump((t-.78)/.22)
        s = [1.+.03*dip+.015*bite-.008*settle, 1.-.10*dip-.02*bite+.015*settle, 1.+.03*dip+.015*bite-.008*settle]
        r = [-25.*dip-3.*bite+2.5*settle, 0., 0.]
        shift[1] = .85*dip+.08*bite
    elif action == 'boat_jettison':
        # Shove spoiled food or dirt over the brim: twist to the braid side, the braid sweeps it over, a short look after it.
        sweep = keyed(t, [(0, 0), (.3, 1), (.6, 1), (1.0, 0)])
        s = [c['width']+.02*sweep, c['height']-.03*sweep, c['width']]; r = [-5*sweep, -14*sweep, -4*sweep]; shift[0] = .3*sweep
    elif action == 'kid_brim_splash':
        # A child on the brim edge, braid side to the water (boat_rim_peek's lean and bob): it rolls out up to 10 degrees
        # (pitch -2, so <= 12) and turns a little toward the water while the braid (braid_path) rises and slaps down twice,
        # a delighted bounce after each slap, then it sits back up. Free of floor support: it leans about its bottom.
        lean = keyed(t, [(0, 0), (.35, 1), (1.85, 1), (2.3, 0)])
        bob = bump((t-.62)/.3)+.7*bump((t-1.42)/.28)
        s = [1+.04*bob, 1-.07*bob+.02*lean, 1+.03*bob]
        r = [-2*lean, -8*lean+3*math.sin(2*math.pi*t/d), -10*lean]
    elif action == 'kid_mimic_paddle':
        # boat_paddle's stroke copied by a child without a stick: lean into the catch, an overdone shoulder twist through
        # the power half, a clumsy wobble mid-stroke, then the recovery; it rolls out 10 degrees in the pull (kid_brim_splash's
        # lean, so the tuft dips as deep as there) and its braid tip skims the water. Pitch -2..+.5, roll <= 11, together <= 12.
        u = paddle_phase(t, c); power = u < .5; q = smooth(u/.5) if power else smooth((u-.5)/.5)
        drive = bump(u/.5) if power else 0.; wobble = bump((u-.28)/.16)
        s = [1+.03*drive, 1-.05*drive, 1+.02*drive]
        r = [lerp(-2, .5, q) if power else lerp(.5, -2, q), lerp(-10, 9, q) if power else lerp(9, -10, q),
             -10*drive+wobble*math.sin(2*math.pi*u*6)]
    elif action == 'kid_hide_behind':
        # Scared: a quick crouch-spring scoot toward its mother (the server moves it; boat_alarm_wait), then it
        # cowers low and wide under her braid, trembling, peeking out once. Pitch <= 5, roll <= 3.
        crouch = keyed(t, [(0, 0), (.12, 1), (.2, -.4), (.42, .8), (.6, 1.2), (d, 1.2)])
        tremble = math.sin(2*math.pi*7*t)*smooth((t-.6)/.2)*(1-.6*bump((t-1.5)/.5))
        s = [1+.06*max(0, crouch), 1-.13*max(0, crouch)+.08*max(0, -crouch)+.008*tremble, 1+.05*max(0, crouch)]
        r = [-4*max(0, crouch)+3*bump((t-1.5)/.5), keyed(t, [(0, 0), (.2, -14), (.6, -10), (1.5, -10), (1.75, 6), (2.05, -10), (d, -10)]),
             2*tremble]
        lift = .05*height*bump((t-.2)/.22)  # the little scoot hop; the server owns the move across
    elif action == 'boat_puff':
        # The seated captain's puff at an attacker (project design): the land puff's swell and glare kept inside the basin (no
        # hop, a smaller swell) with the braid at its boat rest (braid_path), so neither presses into the hull.
        k = keyed(t, [(0, 0), (.28, 1), (2.35, 1), (d, 0)]); tremble = .01*math.sin(2*math.pi*t/.35)*k
        s = [1+.05*k+tremble, 1+.04*k-tremble, 1+.05*k+tremble]
        r = [-3*k, 0., math.sin(2*math.pi*t/1.4)*k]
    elif action in HELD_CLIPS:
        # Project design: she leans and looks a little to her braid side while the tuft takes or sets down the item on the
        # ground there (`reach` keys, 0..1); the holds keep the body still (only their braid and item are used, as an overlay).
        reach = keyed(t, c['reach']) if 'reach' in c else 0.
        s = [1+.03*reach, 1-.05*reach, 1+.02*reach]
        r = [-4*reach, -10*reach, 4*reach]
        shift[0] = .3*reach; shift[1] = -.3*reach
    else:
        return None
    return s, r, lift, shift


def held_side(a, s, r, width):
    """The x shift (model units) that keeps the point `a` (model units from the root pivot, unscaled) where her upright seat
    pose has it (scaled `width` across, unturned) under the root scale `s` and rotation `r`."""
    p = np.array(a, float); return float(p[0]*width-(euler(r)@(p*np.array(s)))[0])


def lean_share(u):
    """boat_paddle_braid's lean-out at stroke phase u (paddle_phase): full through the power half, released over the first
    40 % of the recovery, upright from there to its last quarter (the loop's seam at t=0 lies there) and leaning back in for
    the catch."""
    if u < .5: return 1.
    q = (u-.5)/.5; return 1-smooth(q/.4)+smooth((q-.75)/.25)


# ---- braid tracks -----------------------------------------------------------------------------------------------------

def braid_rotation(action, t, c, side):
    """Rotation of the braid root (hand_right side=1, hand_left side=-1) or None to leave that lock at rest."""
    d = c['duration']
    if action in AUTHORED: t, d = t*AUTHORED[action]/d, AUTHORED[action]
    if action == 'boat_paddle' and side > 0:
        # The root swings a little forward at the catch and aft through the pull (the lower braid does the rest, paddle_tracks).
        u = paddle_phase(t, c); power = u < .5; q = smooth(u/.5) if power else smooth((u-.5)/.5)
        sweep = lerp(c['braid_sweep'][0], c['braid_sweep'][1], q) if power else lerp(c['braid_sweep'][1], c['braid_sweep'][0], q)
        return [sweep, 0, c['braid_out']]
    if action in ('braid_cradle_lift', 'braid_head_set', 'braid_head_take') and side < 0:
        return [0, 0, -(8+4*bump(t/d))]  # the braid itself follows the clip's braid_path
    if action == 'be_cradled':
        return [0, 0, side*(14+3*math.sin(2*math.pi*t/d))]  # limp locks hanging off the scoop
    if action == 'mouth_bite_hold':
        u = (t % (d/2))/(d/2); tug = smooth(u/.3) if u < .3 else 1-smooth((u-.3)/.7); return [-5*tug, 0, side*(8+10*tug)]
    if action == 'boat_thrown':
        if 'hair_chain_keys' in c and side > 0: return None
        # Short non-braid side lock: follows the body naturally with small inertial lag and gravity flare, never flailing like a braid.
        lag_spin = bump((t - .10) / .72)
        splash = bump((t - .84) / .34)
        return [6*lag_spin - 3*splash, 0, -(3 + 8*lag_spin + 4*splash)]
    if action == 'water_hat_climb':
        if side < 0: return [0, 0, -(10+8*bump((t-.80)/.75))]
        return None
    if action == 'water_hat_right':
        if 'hair_chain_keys' in c and side > 0: return None
        if side < 0: return [0, 0, -(10+6*bump((t-.6)/1.0))]
        # Rest, then swing forward-up under the lifting far brim and push it over.
        return [keyed(t, [(0, 0), (.8, 20), (1.0, 55), (1.4, 92), (1.7, 70), (2.0, 0)]), 0,
                keyed(t, [(0, 0), (.8, 18), (1.2, 10), (1.6, 8), (2.0, 0)])]
    if action == 'boat_jettison' and side > 0:
        if 'hair_chain_keys' in c: return None
        return [keyed(t, [(0, 0), (.3, 30), (.6, 8), (1.0, 0)]), 0, keyed(t, [(0, 0), (.3, 14), (.6, 44), (1.0, 0)])]
    if action == 'boat_cargo_stow':
        return [0, 0, side*(10+6*bump(t/c['duration']))]  # locks swing aside as the head goes down
    return None


def tip_rotation(action, t, c):
    """Rotation of the braid tuft (hand_right_tip) for the curl, hook and push; paddle clips aim it along the stick instead."""
    if action in AUTHORED: t = t*AUTHORED[action]/c['duration']
    if action == 'boat_jettison':
        if 'hair_chain_keys' in c: return None
        flat = keyed(t, [(0, 0), (.3, 1), (.6, 1), (1.0, 0)]); return [-30*flat, 0, 0]
    if action == 'water_hat_climb':
        hook = keyed(t, [(0, 0), (.55, .15), (.75, 1), (1.10, 1), (1.30, 0), (1.8, 0)])
        return [48*hook, 0, -8*hook]  # tuft folds down over the brim lip while hooked, then opens on release
    if action == 'water_hat_right':
        if 'hair_chain_keys' in c: return None
        flat = keyed(t, [(0, 0), (.9, 0), (1.1, 1), (1.6, 1), (2.0, 0)]); return [-35*flat, 0, 0]  # open tuft pressing like a palm
    return None


# ---- braid tip paths ---------------------------------------------------------------------------------------------------

def stroke(u, p):
    """A water stroke at phase u (paddle_phase): height over the water and fore-aft. The power half (power_start..power_end)
    runs under the water by `depth` from `catch_z` to `finish_z`; the recovery lifts out over its first `entry` of the
    phase to `air` plus an `arc`, swings forward and drops back in over its last `entry`, so the loop closes."""
    if u < .5: return -p['depth'], lerp(p['catch_z'], p['finish_z'], smooth(u/.5))
    q, e = (u-.5)/.5, p['entry']/.5; out = smooth(q/e)*(1-smooth((q-1+e)/e))
    return -p['depth']*(1-out)+(p['air']+p['arc']*bump(q))*out, lerp(p['finish_z'], p['catch_z'], smooth(q))


def path_target(t, c):
    """The braid_path tuft-end target at t (model units in the clip's seat frame): keys [t, x, y, z], or [t, 'rest'] for
    the shared boat_braid rest tuck, eased between (`braid_curve` "loop": one closed curve through them, `looped`);
    'stroke' strokes the water before her (`stroke`, in its own frame). A trailing "turn" on a key is read by `path_tracks`."""
    if c['braid_path'] == 'stroke':
        b = c['stroke']; y, z = stroke(paddle_phase(t, c), b); return np.array([b['x'], b['water']+y, z])
    keys = [(k[0], np.array(BOAT_BRAID['rest'] if k[1] == 'rest' else k[1:4], float)) for k in c['braid_path']]
    return looped(t, keys, c['duration']) if c.get('braid_curve') == 'loop' else keyed(t, keys)


def looped(t, keys, d):
    """A looping clip's closed path through its keys (the last key the first again, at d): Catmull-Rom tangents from the
    neighbouring keys, across the seam too, so the tuft neither stops at a key nor kinks where the loop closes."""
    times = [k[0] for k in keys[:-1]]; points = [k[1] for k in keys[:-1]]; n = len(points)
    at = lambda j: (times[j % n]+d*(j//n), points[j % n])

    def tangent(j):
        (ta, a), (tb, b) = at(j-1), at(j+1); return (b-a)/(tb-ta)
    t %= d; i = max(j for j in range(n) if times[j] <= t)
    (t0, p0), (t1, p1) = at(i), at(i+1); h = t1-t0; s = (t-t0)/h
    return (2*s**3-3*s**2+1)*p0+(s**3-2*s**2+s)*h*tangent(i)+(-2*s**3+3*s**2)*p1+(s**3-s**2)*h*tangent(i+1)


def path_tracks(model, action, samples, tracks, c):
    """Rotation tracks of every braid chain bone that lay the tuft's end (its farthest vertex from the root) on the clip's braid_path, bent as the game bends it (braid_chain.arc). The target turns with the
    body's yaw about the root pivot and moves with its x/z shift, so a tuck stays where she sits; height is the seat's.
    The tuft keeps the clip's own tip_rotation (curl, hook) on top. A water stroke's target stays in its own frame, and its
    root lock keeps its natural size on her squashed body (the inverse of her scale, unturned), the braid below it reaching
    as far as it really is long. `lean_stretch` (boat_paddle_braid): leaning out she draws the braid taut over the brim, up to
    that share longer along it (hat.py stretches the braid the same way, its tuft kept its size).
    A key ending in "turn" is reached as braid_keys reaches its "turn" keys (`braid_keys.turned`): every chain bone turns
    from the pose laid at the key before to the one laid at this key, instead of laying each sample on the arc. Between
    the rest tuck over the brim and her crown the target's chord swings through upright, where the arc's bulge flips
    side and the braid whips round from one sample to the next."""
    bones = model['bones']; names = {b['name']: i for i, b in enumerate(bones)}; chain = braid_chain.chain(names)
    body = names['root']; pivot = np.array(bones[body]['pivot'], float)
    own = {tr['channel']: tr['keys'] for tr in tracks if tr['bone'] == body}; lock = []; water = c['braid_path'] == 'stroke'
    if water:
        lock = [{'bone': chain[0], 'channel': 'scale', 'keys': [[k[0], *[round(1/v, 5) for v in k[1:]]] for k in own['scale']]}]
        chain = chain[1:]; tracks = tracks+lock
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]
    tuft = np.concatenate([V[p['start']:p['start']+p['count']] for p in model['parts'] if p['name'].startswith('braid_lock_tuft')])
    top = np.array(bones[chain[0]]['pivot'], float); end = tuft[np.argmax(np.linalg.norm(tuft-top, axis=1))]
    rest = np.array([bones[i]['pivot'] for i in chain]+[end.tolist()], float)
    rows, last, sizes = {i: [] for i in chain}, {}, []; stretch = c.get('lean_stretch')
    def size(t): return 1+(stretch-1)*lean_share(paddle_phase(t, c)) if stretch else 1.
    drape = c.get('braid_drape')
    drape_chain = None
    if drape:
        # Gravity-draped Bezier solver on the same chain slice: upper segments hang close to vertical while
        # lower segments and tip carry the reach, stroke pull and drooped recovery instead of a stiff circular arc.
        class _SubChain:
            def __init__(self, r): self.rest = r; self.seg = np.linalg.norm(np.diff(r, axis=0), axis=1)
            def along(self, curve):
                J, k = [curve[0]], 0
                for s in self.seg:
                    cc = J[-1]
                    while k < len(curve)-1 and np.linalg.norm(curve[k+1]-cc) < s: k += 1
                    if k >= len(curve)-1: return None
                    a, dd = curve[k], curve[k+1]-curve[k]; f = a-cc
                    A, B, C = dd@dd, 2*f@dd, f@f-s*s; J.append(a+dd*(-B+math.sqrt(max(B*B-4*A*C, 0)))/(2*A))
                return np.array(J)
            def lay(self, tip, d0, d1, rw):
                u = np.linspace(0, 1, 1600)[:, None]; r0 = self.rest[0]
                d0 = np.asarray(d0, float)/np.linalg.norm(d0); d1 = np.asarray(d1, float)/np.linalg.norm(d1)
                y_floor = min(r0[1], tip[1]) + 0.15
                def bez(lam):
                    p1 = r0 + lam * rw * d0
                    if d0[1] < 0 and p1[1] < y_floor:
                        p1 = np.array([p1[0], y_floor, p1[2]])
                    return (1-u)**3*r0+3*(1-u)**2*u*p1+3*(1-u)*u**2*(tip+lam*d1)+u**3*tip
                lo, hi = 0., 30.
                for _ in range(50):
                    mid = (lo+hi)/2
                    if self.along(bez(mid)) is None: lo = mid
                    else: hi = mid
                return self.along(bez(hi))
        drape_chain = _SubChain
    def laid(t):
        yaw = sample(own['rotation'], t)[1] if 'rotation' in own else 0.
        shift = sample(own['position'], t) if 'position' in own else [0., 0., 0.]
        # An `anchor`ed stroke slides her seat and twists her shoulders `twist` as far to hold her other side still; the tuft
        # strokes where the lean, `lean_out` x and the full twist put it, not after her seat.
        held = 'anchor' in c and 'lean' in c
        x, y, z = path_target(t, c); flat = euler([0, yaw/c.get('twist', 1.) if held else yaw, 0])@(np.array([x, 0., z])-[pivot[0], 0., pivot[2]])
        across = c['lean_out'][0]*lean_share(paddle_phase(t, c)) if held else shift[0]
        world = np.array([x, y, z]) if water else np.array([flat[0]+pivot[0]+across, y, flat[2]+pivot[2]+shift[2]])
        M = palette(model, tracks, t); local = (np.linalg.inv(M[bones[chain[0]]['parent']])@np.r_[world, 1])[:3]
        taut = rest[0]+(rest-rest[0])*[1., size(t), 1.]
        joints = None
        if drape:
            sub = drape_chain(taut)
            if np.linalg.norm(local - taut[0]) < sub.seg.sum() * 0.992:
                arr = np.asarray(drape.get('arrive', [0.15, 0.92, 0.25]), float)
                d0 = np.asarray(drape.get('root', [0.10, -1.0, -0.05]), float)
                joints = sub.lay(local, d0, arr, float(drape.get('root_weight', 1.7)))
        if joints is None:
            joints = braid_chain.arc(taut, local)
        solved = braid_chain.rotations(taut, joints)
        curl = tip_rotation(action, t, c)
        if curl is not None: solved[-1] = solved[-1]@euler(curl)
        return solved
    keys = [] if water else c['braid_path']
    turns = [(a[0], b[0], a[1] == 'rest') for a, b in zip(keys, keys[1:]) if 'turn' in b[2:]]
    ends = {span: (laid(span[0]), laid(span[1])) for span in turns}
    for t in samples:
        sizes.append((t, size(t)))
        span = next((s for s in turns if s[0] < t <= s[1]), None)
        solved = laid(t) if span is None else braid_keys.turned(*ends[span], (t-span[0])/(span[1]-span[0]), span[2])
        for i, R in zip(chain, solved):
            last[i] = braid_chain.to_euler(R, last.get(i)); rows[i].append([round(t, 8), *[round(v, 5) for v in last[i]]])
    out = lock+[{'bone': i, 'channel': 'rotation', 'keys': rows[i]} for i in chain]
    if stretch:
        out += [{'bone': chain[0], 'channel': 'scale', 'keys': [[round(t, 8), 1., round(sy, 5), 1.] for t, sy in sizes]},
                {'bone': chain[-1], 'channel': 'scale', 'keys': [[round(t, 8), 1., round(1/sy, 5), 1.] for t, sy in sizes]}]
    return out


def braid_stroke_tracks(model, samples, c):
    """Whole-braid FK water-beckoning paddle sweep (`braid_stroke`) over all 7 braid bones (`hand_right`..`hand_right_tip`).

    Drives `hand_right` directly in the hat-safe outward sweep range (`root` keys over `paddle_phase`) while distributing
    smooth progressive paddling curvature (`curl` keys weighted by `weights` with travelling-wave `lag`) across `braid_1..tip`,
    eliminating the frozen-root / terminal-tuft corkscrew produced by `chain[1:]` + `braid_drape`. Optional single
    `braid_length_scale` compensates mild vertical root squash on `bank_beckon` (restoring natural ~9.7 mu rest length, with
    `1/sy` on `hand_right_tip` keeping the tuft unstretched and zero scale-track collision)."""
    spec = c['braid_stroke']
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    chain = braid_chain.chain(names)
    d, lag = c['duration'], float(spec.get('lag', 0.02))
    weights = spec['weights']
    if len(weights) != len(chain):
        raise ValueError(f'{model["id"]}: braid_stroke weights len {len(weights)} != chain len {len(chain)}')

    def sample_vec(t_q, kpts):
        u = paddle_phase(t_q, c)
        if u <= kpts[0][0]: return list(kpts[0][1])
        for (ua, va), (ub, vb) in zip(kpts, kpts[1:]):
            if u <= ub:
                q = smooth((u - ua) / (ub - ua)) if ub > ua else 0.0
                return [a + (b - a) * q for a, b in zip(va, vb)]
        return list(kpts[-1][1])

    rows, last = {b: [] for b in chain}, {}
    for t in samples:
        for k, b in enumerate(chain):
            tk = (t - k * lag) % d
            v0 = sample_vec(t, spec['root']) if k == 0 else [0.0, 0.0, 0.0]
            vd = sample_vec(tk, spec['curl'])
            w = float(weights[k])
            ang = [v0[a] + w * vd[a] for a in range(3)]
            last[b] = braid_chain.to_euler(braid_chain.euler(ang), last.get(b))
            rows[b].append([round(t, 8), *[round(v, 5) for v in last[b]]])
    if c['loop']:
        for b in chain:
            rows[b][-1][1:] = rows[b][0][1:]
    out = [{'bone': b, 'channel': 'rotation', 'keys': rows[b]} for b in chain]
    sy = spec.get('braid_length_scale')
    if sy and abs(float(sy) - 1.0) > 1e-6:
        sy = float(sy)
        out += [{'bone': chain[0], 'channel': 'scale', 'keys': [[round(t, 8), 1., round(sy, 5), 1.] for t in samples]},
                {'bone': chain[-1], 'channel': 'scale', 'keys': [[round(t, 8), 1., round(1.0 / sy, 5), 1.] for t in samples]}]
    return out


# ---- skeleton -----------------------------------------------------------------------------------------------------------

def sample(keys, t):
    if t <= keys[0][0]: return keys[0][1:]
    for a, b in zip(keys, keys[1:]):
        if t <= b[0]:
            q = (t-a[0])/(b[0]-a[0]) if b[0] > a[0] else 0
            return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]
    return keys[-1][1:]


def palette(model, tracks, t):
    """World matrices exactly as the game composes them: idle at 0 under this clip's tracks."""
    world = core_compose(model['bones'], tracks, model['clips']['idle']['tracks'], t)
    return np.array([m+[[0, 0, 0, 1]] for m in world])


def bone_index(model, name):
    return next(i for i, b in enumerate(model['bones']) if b['name'] == name)


_FORMS = {}


def hull_forms(units, profiles=None):
    """Hull sections and fixed presentation waterline, viewed from the captain's seat (model units)."""
    if profiles is None and units in _FORMS: return _FORMS[units]
    forms = []
    if profiles is None:
        b = BOUNDS; f = b['floor']; m = b['mouth']['radius']; r = b['brim']; c = b['captain_seat']
        profiles = [dict(name=b['hull'], waterline_y=b['waterline_y'], seat=[c['x'], c['y'], c['z']],
                         section=[[0, b['keel_y']], [f['radius'], b['keel_y']], [r['outer_radius'], r['edge_y']],
                                  [r['level_radius'], r['y']], [m, r['y']], [f['radius'], f['y']], [0, f['y']]])]
    for h in profiles:
        sx, seat, sz = h['seat']; ring = (np.array(h['section'], float)-[0, seat])*units
        forms.append(dict(name=h['name'], azimuths=np.radians(np.arange(0., 360., 45.)), rings=[ring]*8,
                          water=(h['waterline_y']-seat)*units, seat=(sx*units, sz*units)))
    if profiles is None: _FORMS[units] = forms
    return forms


def clearance(form, P, yaw):
    """Signed distance (model units) of the points P from the hull solid with the captain turned `yaw` degrees on her
    seat (the form's seat offset from the hull's middle); negative inside. `yaw` may be several angles: the result then
    holds the points once per angle."""
    a = np.radians(np.atleast_1d(np.asarray(yaw, float)))[:, None]; sx, sz = form['seat']
    x = (P[:, 0]*np.cos(a)-P[:, 2]*np.sin(a)+sx).ravel(); z = (P[:, 0]*np.sin(a)+P[:, 2]*np.cos(a)+sz).ravel()
    if 'edges' not in form:   # each ray's ring edges, once per form
        form['edges'] = []
        for A in form['rings']:
            AB = np.roll(A, -1, 0)-A; rise = np.where(AB[:, 1] == 0, 1e-12, AB[:, 1])
            form['edges'].append((A, AB, A+AB, 1/np.maximum((AB*AB).sum(-1), 1e-12), AB[:, 0]/rise))
    ray = np.argmin(np.abs((np.arctan2(z, x)[:, None]-form['azimuths'][None]+math.pi) % (2*math.pi)-math.pi), axis=1)
    Q = np.c_[np.hypot(x, z), np.tile(P[:, 1], len(a))]; out = np.empty(len(Q))
    for k in np.unique(ray):
        sel = ray == k; q = Q[sel][:, None]; A, AB, B, inv, slope = form['edges'][k]; d = q-A
        s = np.clip((d*AB).sum(-1)*inv, 0, 1)
        gap = np.sqrt((((d-s[..., None]*AB))**2).sum(-1).min(1))
        crosses = ((A[:, 1] > q[..., 1]) != (B[:, 1] > q[..., 1])) & (q[..., 0] < A[:, 0]+(q[..., 1]-A[:, 1])*slope)
        out[sel] = np.where(crosses.sum(1) % 2 == 1, -gap, gap)
    return out


def paddle_targets(action, t, c, water):
    """Blade-end target (y, z) in the captain's model space and the twig's feather angle about its own axis."""
    p = paddle_spec(c)
    if action != 'boat_paddle':
        return water+p['rest_height'], p['rest_z'], p['rest_feather']
    u = paddle_phase(t, c); y, z = stroke(u, p)
    return water+y, z, p['feather']*smooth((u-.5)/.12)*(1-smooth((u-.9)/.1)) if u >= .5 else 0.


def paddle_tracks(model, action, samples, tracks, c):
    """Lay the twig where the braid really carries it. The braid stroke runs down its chain first (braid_chain.follow,
    loaded through the power half by `paddle.braid_load`); then the last joints (`paddle.aim.bones`) share the turn that
    heads the tuft (in the sweep plane, about the vertical) toward the twig's blade target (`shares`, tail last), each
    `lag_seconds` after the joint above and none turning faster than `degrees_per_second`. The twig hangs from the wrap at the tuft's grip at its own pitch, so the
    braid stays held out over the gunwale. The blade aims under the lowest waterline of the hull forms.
    Returns (rotation tracks of every chain joint below the root, prop block, per-sample twig (grip, direction))."""
    p = paddle_spec(c); water = min(f['water'] for f in hull_forms(model['units_per_block']))
    names = {b['name']: i for i, b in enumerate(model['bones'])}; bones = model['bones']; chain = braid_chain.chain(names)
    load = p.get('braid_load')  # only boat_paddle pulls against the water; the held-out clips have no load window
    spec = dict(FOLLOW, load=dict(load, start=c['markers']['power_start'], end=c['markers']['power_end'])) if load else FOLLOW
    followed = braid_chain.follow(chain, {'duration': c['duration'], 'loop': c['loop'], 'tracks': tracks}, spec)
    # The braid hangs from its root and its lower joints bend outboard (`curl`, degrees per joint below the root), so it
    # reaches over the gunwale tip first instead of lifting stiff from the head; boat_paddle's recovery curls the tail
    # further (`braid_raise`, a share of the curl), lifting the tip out of the water as the stick swings forward.
    lift = lambda t: 1+c['braid_raise']*bump((paddle_phase(t, c)-.5)/.5) if action == 'boat_paddle' else 1.
    own = {t['bone']: dict(t, keys=[[k[0], *braid_chain.to_euler(braid_chain.euler(k[1:])@braid_chain.euler([0, 0, a*lift(k[0])]))] for k in t['keys']])
           for t, a in zip(sorted((t for t in followed['tracks'] if t['bone'] in chain[1:]), key=lambda t: chain.index(t['bone'])), p['curl'])}
    tip = chain[-1]; aim = [names[n] for n in p['aim']['bones']]; share = p['aim']['shares']
    base = tracks+[own[b] for b in chain[1:] if b not in aim]
    joint_rest = np.array(bones[tip]['pivot'], float)
    tuft = np.array(json.loads(BRAID.read_text(encoding='utf-8'))['braid_tip'], float)-joint_rest; tuft /= np.linalg.norm(tuft)
    flat = lambda v: np.array([v[0], 0., v[2]])
    held = lambda local: [{'bone': b, 'channel': 'rotation', 'keys': [[0., *braid_chain.to_euler(local[b])]]} for b in aim]

    def twig(M, y, z):
        """Tuft direction, grip and twig direction (blade end on the target) for the bone matrices M."""
        u = polar(M[tip][:3, :3])@tuft; G = (M[bones[tip]['parent']]@np.r_[joint_rest, 1])[:3]+u*p['grip_offset']
        dy, dz, reach = y-G[1], z-G[2], p['blade_length']
        if dy*dy+dz*dz > (reach*.97)**2:
            scale = reach*.97/math.hypot(dy, dz); dy *= scale; dz *= scale
        return u, G, np.array([math.sqrt(max(0., reach*reach-dy*dy-dz*dz)), dy, dz])/reach
    rows = []
    for t in samples:
        local = {b: braid_chain.euler(sample(own[b]['keys'], t)) for b in aim}
        y, z, _ = paddle_targets(action, t, c, water)
        for _ in range(4):  # the grip moves as the joints above it turn
            M = palette(model, base+held(local), t); u, _, d = twig(M, y, z)
            Q = braid_chain.aim(flat(u), flat(d))
            for b, s in zip(aim, share):
                Rp = polar(M[bones[b]['parent']][:3, :3]); local[b] = Rp.T@braid_chain.partial(Q, s)@Rp@local[b]
        rows.append(local)
    # Each aimed joint takes its share `lag_seconds` after the one above it, so the turn also runs down the tail.
    dt = samples[1]-samples[0]; lag, n = round(p['aim']['lag_seconds']/dt), len(samples)
    for j, b in enumerate(aim):
        rest = [braid_chain.euler(sample(own[b]['keys'], t)) for t in samples]; turn = [r[b]@q.T for r, q in zip(rows, rest)]
        at = (lambda i: (i-j*lag) % (n-1)) if c['loop'] else (lambda i: max(0, i-j*lag))
        for i in range(n): rows[i][b] = turn[at(i)]@rest[i]
    limited = {b: braid_chain.rate_limited([r[b] for r in rows], p['aim']['degrees_per_second']*dt, c['loop']) for b in aim}
    keys, prop_rows, sticks, last = {b: [] for b in aim}, [], [], {}
    for n, t in enumerate(samples):
        local = {b: limited[b][n] for b in aim}
        y, z, feather = paddle_targets(action, t, c, water)
        M = palette(model, base+held(local), t); _, G, d = twig(M, y, z)
        for b in aim:
            last[b] = braid_chain.to_euler(local[b], last.get(b)); keys[b].append([round(t, 8), *[round(v, 5) for v in last[b]]])
        sticks.append((G, d))
        # Twig frame: +Y toward its cut top (away from the blade), Z the blade normal facing the stroke, then feathered.
        y_axis = -d; z_axis = np.array([0., 0., 1.])-y_axis*y_axis[2]; z_axis /= np.linalg.norm(z_axis)
        x_axis = np.cross(y_axis, z_axis); Rw = np.c_[x_axis, y_axis, z_axis]@euler([0, feather, 0])
        A = M[tip]@np.r_[np.c_[np.eye(3), joint_rest], [[0, 0, 0, 1]]]
        key = np.linalg.inv(A)@np.r_[np.c_[Rw, G], [[0, 0, 0, 1]]]
        prop_rows.append([*key[:3, 3], *to_euler(polar(key[:3, :3]))])
    prop_rows = [r[:3]+e for r, e in zip(prop_rows, unwrap([r[3:] for r in prop_rows]))]
    prop = {'prop': 'paddle_stick', 'bone': 'hand_right_tip',
            'keys': [[round(t, 8), *[round(float(v), 5) for v in row]] for t, row in zip(samples, prop_rows)]}
    out = [own[b] for b in chain[1:] if b not in aim]+[{'bone': b, 'channel': 'rotation', 'keys': keys[b]} for b in aim]
    return out, prop, sticks


def held_window(c):
    """Clip seconds during which the item is in the braid: from the `from` marker to the `until` marker (whole clip by default)."""
    h = c['held_item']; m = c.get('markers', {})
    return m.get(h.get('from'), 0.)-1e-9, m.get(h.get('until'), c['duration'])+1e-9


def held_tracks(model, action, samples, tracks, c):
    """The held item where the tuft really grips it: the paddle's grip (the tuft joint plus `grip_offset` along the tuft) and
    the same twig frame (+Y toward the short top end, the long end `blade_length` along -Y), its long end pointing along the
    clip's `held_item.dir` keys ([t, x, y, z] in the seat frame, turned with the body's yaw). Keys cover held_window only:
    outside it the item is not in the braid. Returns (prop block, per-key (grip, direction), rest-space grip on hand_right_tip)."""
    h = c['held_item']; names = {b['name']: i for i, b in enumerate(model['bones'])}; bones = model['bones']
    tip = names['hand_right_tip']; body = names['root']; joint_rest = np.array(bones[tip]['pivot'], float)
    tuft = np.array(json.loads(BRAID.read_text(encoding='utf-8'))['braid_tip'], float)-joint_rest; tuft /= np.linalg.norm(tuft)
    own = {tr['channel']: tr['keys'] for tr in tracks if tr['bone'] == body}
    start, end = held_window(c); dirs = [(k[0], np.array(k[1:4], float)) for k in h['dir']]
    rows, sticks = [], []
    for t in samples:
        if not start <= t <= end: continue
        M = palette(model, tracks, t)
        u = polar(M[tip][:3, :3])@tuft; G = (M[bones[tip]['parent']]@np.r_[joint_rest, 1])[:3]+u*h['grip_offset']
        yaw = sample(own['rotation'], t)[1] if 'rotation' in own else 0.
        d = euler([0, yaw, 0])@keyed(t, dirs); d /= np.linalg.norm(d)
        y_axis = -d; z_axis = np.array([0., 0., 1.])-y_axis*y_axis[2]; z_axis /= np.linalg.norm(z_axis)
        Rw = np.c_[np.cross(y_axis, z_axis), y_axis, z_axis]
        A = M[tip]@np.r_[np.c_[np.eye(3), joint_rest], [[0, 0, 0, 1]]]
        key = np.linalg.inv(A)@np.r_[np.c_[Rw, G], [[0, 0, 0, 1]]]
        rows.append((t, [*key[:3, 3], *to_euler(polar(key[:3, :3]))])); sticks.append((G, d))
    eul = unwrap([r[3:] for _, r in rows])
    prop = {'prop': 'held_item', 'bone': 'hand_right_tip',
            'keys': [[round(t, 8), *[round(float(v), 5) for v in list(r[:3])+list(e)]] for (t, r), e in zip(rows, eul)]}
    return prop, sticks, [round(float(v), 4) for v in joint_rest+tuft*h['grip_offset']]


def held_gate(model, action, samples, tracks, sticks, c):
    """Fail a held-item clip whose stick (less `twig_radius`) enters her body or her worn hat, whose braid sinks deeper into
    her body than at rest (TOUCH), or, ashore, whose stick goes under the ground (y 0); afloat (root_support free_water) the
    stick must stay out of the hull forms with the captain turned within captain_yaw. A loop must close. Prints the worst values."""
    h = c['held_item']; along = np.linspace(-h['top_length'], h['blade_length'], 25); afloat = c.get('root_support') == 'free_water'
    if c['loop']:
        for tr in tracks:
            a, z = np.array(tr['keys'][0][1:]), np.array(tr['keys'][-1][1:])
            gap = abs(z-a) if tr['channel'] in ('position', 'scale') else abs((z-a+180) % 360-180)
            if gap.max() > 1e-3: raise ValueError(f'{model["id"]} {action}: the loop does not close on {tr["bone"]} {tr["channel"]}')
    names = {b['name']: i for i, b in enumerate(model['bones'])}; lock = names['hand_right']
    braid = skinned(model, lambda n: n.startswith('braid_lock_')); hanging = ~((braid[1] == lock) & (braid[2] == lock))
    body = skinned(model, lambda n: 'body_surface' in n); hat = skinned(model, lambda n: n.startswith(('brim_', 'hat_')))
    def outside(points, B):
        near = B[np.argmin(((points[:, None]-B[None])**2).sum(-1), axis=1)]
        out = (near-B.mean(0))/np.linalg.norm(near-B.mean(0), axis=1, keepdims=True); return float(((points-near)*out).sum(1).min())
    M = palette(model, [], 0); rest = outside(posed(M, braid)[hanging], posed(M, body))
    inside, twig, crown, low, hull = math.inf, math.inf, math.inf, math.inf, math.inf
    start, end = held_window(c); held = iter(sticks)
    forms = hull_forms(model['units_per_block']) if afloat else []
    yaws = range(-SHARED['captain_yaw'], SHARED['captain_yaw']+1, SHARED['captain_yaw_step'])
    for t in samples:
        M = palette(model, tracks, t); B = posed(M, body); inside = min(inside, outside(posed(M, braid)[hanging], B)-rest)
        if not start <= t <= end: continue
        G, d = next(held); S = G+np.outer(along, d)
        twig = min(twig, outside(S, B)-h['twig_radius'])
        crown = min(crown, float(np.sqrt(((S[:, None]-posed(M, hat)[None])**2).sum(-1)).min())-h['twig_radius'])
        if afloat: hull = min(hull, min(float(clearance(f, S, yaws).min()) for f in forms)-h['twig_radius'])
        else: low = min(low, float(S[:, 1].min())-h['twig_radius'])
    print(f'  {action}: braid clears her body by {inside:.2f} beyond rest, stick clears her body by {twig:.2f} and her hat mesh by {crown:.2f}'
          + (f', the hull by {hull:.2f}' if afloat else f', the ground by {low:.2f}'), flush=True)
    if inside < -TOUCH or twig < -TOUCH or crown < -TOUCH or (hull < -TOUCH if afloat else low < -TOUCH):
        raise ValueError(f'{model["id"]} {action}: the braid or held stick enters her body, hat, the ground or the hull')


# ---- the held stack through a hat clip (hat.stick): it stays in the tuft, laid along the brim the tuft grips ---------------

HOLD = RECIPE['clips']['braid_item_hold']['held_item']  # the hold's grip and twig, so handing over never slides it in the tuft


def stow_tracks(model, samples, tracks, c):
    """props.item for a hat clip whose `hat.stick` keys ([t, x, y, z]) name the stick's long end in the worn hat's frame
    (model units at rest): the tuft keeps the held stack at the hold's own grip while it hooks the brim, the stick laid along
    the brim beside it, turning with the hat (the hat bone's rotation, its crown squash left out) and between keys re-aimed
    in the tuft (`keyed`), so it can lie one way on the worn brim and another on the hat set down turned over. Before `braid_busy` and after `braid_free` the
    key holds its value at that marker: there the game hands the stick over from and back to the hold's key with the braid
    (YukkuriModel.braidHoldShare), so it travels in the tuft and lies on the brim from the moment the tuft takes the brim."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}; bones = model['bones']
    tip, hat = names['hand_right_tip'], names['hat_follow']; joint_rest = np.array(bones[tip]['pivot'], float)
    tuft = np.array(json.loads(BRAID.read_text(encoding='utf-8'))['braid_tip'], float)-joint_rest; tuft /= np.linalg.norm(tuft)
    keys = [(k[0], np.array(k[1:4], float)) for k in c['hat']['stick']]
    def lay(t):  # the twig frame of held_tracks in the hat, its long end along the keyed direction
        y_axis = keyed(t, keys); y_axis = -y_axis/np.linalg.norm(y_axis)
        ref = np.array([0., 0., 1.]) if abs(y_axis[2]) < .9 else np.array([1., 0., 0.])
        z_axis = ref-y_axis*(y_axis@ref); z_axis /= np.linalg.norm(z_axis)
        return np.c_[np.cross(y_axis, z_axis), y_axis, z_axis]
    m = c.get('markers', {}); busy, free = m.get('braid_busy', 0.), m.get('braid_free', c['duration'])
    rows = []
    for t in samples:
        t = min(max(t, busy), free); M = palette(model, tracks, t)
        u = polar(M[tip][:3, :3])@tuft; G = (M[bones[tip]['parent']]@np.r_[joint_rest, 1])[:3]+u*HOLD['grip_offset']
        A = M[tip]@np.r_[np.c_[np.eye(3), joint_rest], [[0, 0, 0, 1]]]
        key = np.linalg.inv(A)@np.r_[np.c_[polar(M[hat][:3, :3])@lay(t), G], [[0, 0, 0, 1]]]
        rows.append([*key[:3, 3], *to_euler(polar(key[:3, :3]))])
    eul = unwrap([r[3:] for r in rows])
    return {'prop': 'held_item', 'bone': 'hand_right_tip',
            'keys': [[round(t, 8), *[round(float(v), 5) for v in r[:3]+e]] for t, r, e in zip(samples, rows, eul)]}


def _quat(R):
    w = math.sqrt(max(0., 1+R[0, 0]+R[1, 1]+R[2, 2]))/2; x = math.sqrt(max(0., 1+R[0, 0]-R[1, 1]-R[2, 2]))/2
    y = math.sqrt(max(0., 1-R[0, 0]+R[1, 1]-R[2, 2]))/2; z = math.sqrt(max(0., 1-R[0, 0]-R[1, 1]+R[2, 2]))/2
    q = np.array([w, math.copysign(x, R[2, 1]-R[1, 2]), math.copysign(y, R[0, 2]-R[2, 0]), math.copysign(z, R[1, 0]-R[0, 1])])
    return q/np.linalg.norm(q)


def _slerp_matrix(A, B, s):
    """Rotation s of the way from A to B along the shorter arc (JOML Quaternionf.slerp)."""
    a, b = _quat(A), _quat(B); dot = float(a@b)
    if dot < 0: b, dot = -b, -dot
    if dot > .9995: q = a+(b-a)*s
    else: th = math.acos(dot); q = (math.sin((1-s)*th)*a+math.sin(s*th)*b)/math.sin(th)
    w, x, y, z = q/np.linalg.norm(q)
    return np.array([[1-2*(y*y+z*z), 2*(x*y-z*w), 2*(x*z+y*w)], [2*(x*y+z*w), 1-2*(x*x+z*z), 2*(y*z-x*w)], [2*(x*z-y*w), 2*(y*z+x*w), 1-2*(x*x+y*y)]])


def _crossing_points(a, b, T):
    """Where the segment a-b passes through the triangles T (n, 3, 3), one point per triangle crossed (Moller-Trumbore)."""
    d = b-a; e1 = T[:, 1]-T[:, 0]; e2 = T[:, 2]-T[:, 0]; p = np.cross(d, e2); det = (e1*p).sum(1)
    ok = np.abs(det) > 1e-9; inv = np.where(ok, 1/np.where(ok, det, 1), 0); s = a-T[:, 0]
    u = (s*p).sum(1)*inv; q = np.cross(s, e1); v = (q*d).sum(1)*inv; w = (q*e2).sum(1)*inv
    return a+np.outer(w[ok & (u >= 0) & (v >= 0) & (u+v <= 1) & (w >= 0) & (w <= 1)], d)


def _crossings(a, b, T):
    """How many triangles T (n, 3, 3) the segment a-b passes through."""
    return len(_crossing_points(a, b, T))


def stow_gate(model, action, tracks, prop, holds, c):
    """Fail a hat clip whose held stick, as the game draws it, passes through her body (face and hair included) or the hat,
    or crosses in front of her face. The game is replayed per tick for each hold the stick may come from (`holds`: name ->
    exported hold clip; ashore braid_item_hold, aboard boat_paddle at 0): her braid blends from that hold's braid over
    [0, braid_busy] and back over [braid_free, end], the stick's key from the hold's key the same share (position and the
    shorter arc), the aquatic hat bone scales about the worn anchor (hat_vessel.json), carries the basin hat prop she is drawn wearing instead of the model's own hat, and rides the tuft end between the
    grip and release markers (ParentCarryPresentation, BraidPose.holdHat). A crossing of the hat within the tuft's own length of
    the tuft end is the grip itself (the tuft hooks the brim and holds the stick in the same hair) and does not count.
    Prints the counts and the stick's lowest point."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}; bones = model['bones']
    tip, hat, braid, root = names['hand_right_tip'], names['hat_follow'], names['hand_right'], names['root']
    vessel = json.loads((ASSETS/'yukkuri_presentation/hat_vessel.json').read_text(encoding='utf-8'))
    spec = c['hat']; k = vessel['scale']['aquatic_marisa'] if spec['variant'] == 'aquatic' else 1.
    anchor = np.array(vessel['anchor_worn'], float); grip = np.array(vessel['placements'][spec['variant']][spec['role']]['grip_worn'], float)
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; Wt = np.array(model['weights'])
    tufts = [i for p in model['parts'] if p['name'].startswith('braid_lock_tuft') for i in range(p['start'], p['start']+p['count'])]
    tuft_end = V[tufts][np.argmax(((V[tufts]-np.array(bones[braid]['pivot']))**2).sum(1))]
    tuft_reach = float(np.linalg.norm(tuft_end-np.array(bones[tip]['pivot'], float)))  # the tuft's own length
    hats = tuple(json.loads((ASSETS/'yukkuri_presentation/living.json').read_text(encoding='utf-8'))['variants'][model['id']]['accessory_prefixes'])
    overlay = ('face_brow', 'face_blush', 'face_tear', 'face_effect')
    pick = lambda f: sorted(i for p in model['parts'] if not p.get('anatomy') and f(p['name']) for i in range(p['start'], p['start']+p['count']))
    body_v, hat_v = pick(lambda n: not n.startswith(('braid_lock_', 'puff_')+hats+overlay)), pick(lambda n: n.startswith(hats))
    # The aquatic body's own hat is hidden and the basin hat prop is drawn on the hat bone in its place (YukkuriModel.renderReplacementHat).
    worn = np.array(json.loads(WORN_HAT.read_text(encoding='utf-8'))['vertices']).reshape(-1, 8)[:, :3] if spec['variant'] == 'aquatic' else None
    face = V[pick(lambda n: n.startswith('face_'))]; face = (np.abs(face[:, 0]).max(), face[:, 1].max(), face[:, 2].min())  # no stick before it
    under_hat = [i for i in range(len(bones)) if any(j == hat for j in _ancestry(bones, i))]
    m = c['markers']; d = c['duration']; busy, free = m.get('braid_busy'), m.get('braid_free')
    g0, r0 = round(m['grip']*20), round(m['release']*20)
    along = np.linspace(-HOLD['top_length'], HOLD['blade_length'], 2); r = HOLD['twig_radius']
    tri = lambda P, idx: P[idx].reshape(-1, 3, 3)
    for hold_name, held in holds.items():
        braid_keys = [tr for tr in held['tracks'] if bones[tr['bone']]['name'].startswith('hand_right')]
        hk = sample(held['props']['item']['keys'], 0.)
        through_body = through_hat = before_face = 0; lowest = math.inf; hat_ticks = []
        for tick in range(round(d*20)+1):
            t = tick/20; share = 1-smooth(t/busy) if busy is not None and t < busy else smooth((t-free)/max(1e-3, d-free)) if free is not None and t > free else 0.
            pose = {}
            for tr in model['clips']['idle']['tracks']: pose.setdefault(tr['bone'], {})[tr['channel']] = np.array(sample(tr['keys'], 0), float)
            for tr in tracks: pose.setdefault(tr['bone'], {})[tr['channel']] = np.array(sample(tr['keys'], t), float)
            for tr in braid_keys:
                h = np.array(sample(tr['keys'], 0), float); now = pose.setdefault(tr['bone'], {}).get(tr['channel'], np.ones(3) if tr['channel'] == 'scale' else np.zeros(3))
                pose[tr['bone']][tr['channel']] = now+(h-now)*share
            values = [list(pose.get(i, {}).get('position', [0, 0, 0]))+
                      list(pose.get(i, {}).get('rotation', [0, 0, 0]))+
                      list(pose.get(i, {}).get('scale', [1, 1, 1])) for i in range(len(bones))]
            world = core_compose(bones, values=values, hat=hat, hat_scale=k, hat_anchor=anchor.tolist())
            M = np.array([m+[[0, 0, 0, 1]] for m in world]); q = (tick-g0)/max(1, r0-g0); ride = smooth(q*4)*smooth((1-q)*4)
            if ride > 0:
                T = np.eye(4); T[:3, 3] = ((M[tip]@np.r_[tuft_end, 1])[:3]-(M[hat]@np.r_[grip, 1])[:3])*ride
                for i in under_hat: M[i] = T@M[i]
            ck = sample(prop['keys'], t); pos = np.array(ck[:3])+(np.array(hk[:3])-np.array(ck[:3]))*share
            R = _slerp_matrix(euler(ck[3:6]), euler(hk[3:6]), share)
            A = M[tip]@np.r_[np.c_[np.eye(3), np.array(bones[tip]['pivot'], float)], [[0, 0, 0, 1]]]
            S = A@np.r_[np.c_[R, pos], [[0, 0, 0, 1]]]; G = S[:3, 3]; u = -S[:3, 1]; u /= np.linalg.norm(u)
            side = np.cross(u, [0., 1., 0.]); side = side/np.linalg.norm(side) if np.linalg.norm(side) > 1e-6 else np.array([1., 0., 0.]); up = np.cross(side, u)
            P = posed(M, skinned_all(V, Wt))
            ends = [(G+u*along[0]+o, G+u*along[1]+o) for o in (np.zeros(3), side*r, -side*r, up*r, -up*r)]
            through_body += any(_crossings(a, b, tri(P, body_v)) for a, b in ends)
            hat_tri = tri(P, hat_v) if worn is None else (worn@M[hat][:3, :3].T+M[hat][:3, 3]).reshape(-1, 3, 3)
            held = (M[tip]@np.r_[tuft_end, 1])[:3]  # inside the tuft the brim it hooks and the stick it holds are one grip, hidden by its hair
            hit = any((np.linalg.norm(_crossing_points(a, b, hat_tri)-held, axis=1) > tuft_reach).any() for a, b in ends); through_hat += hit
            if hit: hat_ticks.append(tick)
            pts = G+np.outer(np.linspace(along[0], along[1], 25), u); lowest = min(lowest, float(pts[:, 1].min()))
            own = (np.linalg.inv(M[root])@np.c_[pts, np.ones(len(pts))].T).T[:, :3]  # in her body's frame, as she bows
            before_face += bool(((np.abs(own[:, 0]) < face[0]) & (own[:, 1] > 0) & (own[:, 1] < face[1]) & (own[:, 2] < face[2])).any())
        print(f'  {action} from the {hold_name} hold: the stick passes through her body in {through_body}, the hat in {through_hat}'
              f' and crosses before her face in {before_face} of {round(d*20)+1} ticks; lowest point {lowest:.2f}'
              +(f'; hat ticks {hat_ticks[0]}-{hat_ticks[-1]}' if hat_ticks else ''), flush=True)
        if through_body or through_hat or before_face:
            raise ValueError(f'{model["id"]} {action}: the held stick goes through her body or hat, or across her face, from the {hold_name} hold')


def _ancestry(bones, i):
    while i >= 0: yield i; i = bones[i]['parent']


def skinned_all(V, W):
    return np.c_[V, np.ones(len(V))], W[:, 0].astype(int), W[:, 1].astype(int), W[:, 2:3]


def hull_gate(model, action, samples, tracks, sticks, c, profiles=None):
    """Fail the clip if the skinned braid (braid_lock_*) or the twig axis (less `twig_radius`) enters any hull form with
    the captain on its seat facing its bow within `captain_yaw` degrees (Paddle.FACING; every `captain_yaw_step`); boat_paddle's blade must also be under every
    form's waterline by half its `depth` through the middle of the pull. Prints per form the worst braid and twig clearance.
    `sticks` None: a stroke without a stick (boat_paddle_braid), its braid alone.
    `profiles`: hull dicts in memory instead of the exported files (hull_forms)."""
    p = paddle_spec(c) if 'paddle' in c else SHARED; forms = hull_forms(model['units_per_block'], profiles)
    yaws = range(-SHARED['captain_yaw'], SHARED['captain_yaw']+1, p['captain_yaw_step'])
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
    braid = sorted({i for q in model['parts'] if q['name'].startswith('braid_lock_') for i in range(q['start'], q['start']+q['count'])})
    braid = np.unique(np.c_[V[braid], W[braid]].round(5), axis=0)
    hv = np.c_[braid[:, :3], np.ones(len(braid))]; a, b, w = braid[:, 3].astype(int), braid[:, 4].astype(int), braid[:, 5:6]
    along = np.linspace(-p['top_length'], p['blade_length'], 25) if sticks else None
    worst = {f['name']: [0, math.inf, math.inf, -math.inf] for f in forms}  # penetrating samples, braid, twig, blade under water
    if action == 'boat_paddle': m = c['markers']; core = [m['power_start']+q*(m['power_end']-m['power_start']) for q in PULL]
    for t, stick in zip(samples, sticks or [None]*len(samples)):
        M = palette(model, tracks, t)
        P = (np.einsum('nij,nj->ni', M[a], hv)*(1-w)+np.einsum('nij,nj->ni', M[b], hv)*w)[:, :3]
        S = stick[0]+np.outer(along, stick[1]) if stick else None
        pull = action == 'boat_paddle' and core[0] <= t <= core[1]
        for f in forms:
            r = worst[f['name']]
            hair = clearance(f, P, yaws).min(); twig = clearance(f, S, yaws).min()-p['twig_radius'] if stick else math.inf
            r[0] += hair < 0 or twig < 0; r[1] = min(r[1], hair); r[2] = min(r[2], twig)
            if pull: r[3] = f['water']-S[-1, 1] if r[3] == -math.inf else min(r[3], f['water']-S[-1, 1])
    failed = [name for name, (bad, _, _, wet) in worst.items() if bad or (action == 'boat_paddle' and not wet >= p['depth']/2)]
    for name, (bad, hair, twig, wet) in worst.items():
        print(f'  {action} in {name}: {bad}/{len(samples)} samples penetrate; braid clears by {hair:.2f}, twig by {twig:.2f} model units'
              + (f'; blade {wet:.2f} under water' if action == 'boat_paddle' else ''), flush=True)
    if failed:
        raise ValueError(f'{model["id"]} {action}: the braid or twig enters, or the blade misses the water of, {failed}')
    return worst


def body_part(model):
    """Her own body for standing ashore: no braid, cheek puffs or worn accessories (the hat is afloat while she beckons)."""
    hidden = tuple(json.loads((ASSETS/'yukkuri_presentation/living.json').read_text(encoding='utf-8'))['variants'][model['id']]['accessory_prefixes'])
    return lambda n: not n.startswith(('braid_lock_', 'puff_')+hidden)


def bank_support(model, s, r, shift, edge):
    """Root lift (model units) that sets her lowest body point over the bank (no farther than `edge` toward the water, -z)
    on its top (y 0) under the root scale `s`, rotation `r` and [x, z] `shift`: she stands on the bank, leaning out over its
    edge, while the braid hanging below is laid into the water afterwards (path_tracks)."""
    pick = body_part(model); V = np.array(model['vertices']).reshape(-1, 8)[:, :3]
    P = np.unique(np.concatenate([V[p['start']:p['start']+p['count']] for p in model['parts'] if not p.get('anatomy') and pick(p['name'])]), axis=0)
    pivot = np.array(model['bones'][bone_index(model, 'root')]['pivot'], float)
    Q = (P-pivot)@(euler(r)*np.array(s)).T+pivot+[shift[0], 0, shift[1]]
    return -float(Q[-Q[:, 2] <= edge, 1].min())


def skinned(model, pick):
    """Unique skinned vertices of the non-anatomy parts whose names `pick` accepts: (homogeneous rest points, bone a, bone b, weight)."""
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
    keep = sorted({i for q in model['parts'] if not q.get('anatomy') and pick(q['name']) for i in range(q['start'], q['start']+q['count'])})
    rows = np.unique(np.c_[V[keep], W[keep]].round(5), axis=0)
    return np.c_[rows[:, :3], np.ones(len(rows))], rows[:, 3].astype(int), rows[:, 4].astype(int), rows[:, 5:6]


def posed(M, points):
    hv, a, b, w = points; return (np.einsum('nij,nj->ni', M[a], hv)*(1-w)+np.einsum('nij,nj->ni', M[b], hv)*w)[:, :3]


def prop_sticks(model, tracks, prop):
    """The twig as the game places it from the props.item keys: per key its grip and unit axis toward the blade."""
    tip = bone_index(model, prop['bone']); rest = np.array(model['bones'][tip]['pivot'], float); out = []
    for k in prop['keys']:   # the tuft joint's frame times the key
        M = palette(model, tracks, k[0]); A = M[tip]@np.r_[np.c_[np.eye(3), rest], [[0, 0, 0, 1]]]
        G = (A@np.r_[k[1:4], 1])[:3]; d = -(polar(A[:3, :3])@euler(k[4:7]))[:, 1]; out.append((G, d/np.linalg.norm(d)))
    return out


def stroke_gate(model, action, samples, tracks, c, prop=None):
    """Fail a water stroke (boat_paddle, boat_paddle_braid, bank_beckon, water_beckon) whose loop does not close (every track's and the props.item
    keys' last key on its first), whose braid below its root lock sinks more than TOUCH deeper into her body than at rest (its
    upper lobes already lie into the body surface there; along the outward normal at the nearest body point) or whose rendered
    twig (prop keys, less `twig_radius`) enters her body. A braid stroke (`stroke`) also fails unless its deepest point is under
    the stroke's `water` by half its `depth` through the whole power phase (PULL) and its `contact`/`stroke` markers are where
    the tuft really enters and leaves that water (within one sample). bank_beckon (root_support bank) also fails unless her
    lowest body point over the bank rests on its top (within TOUCH), no body point sinks into the bank or reaches the water and
    the braid stays out of the bank (below its top short of `edge` ahead). Prints the worst values."""
    for tr in tracks+([dict(prop, bone=prop['bone'], channel='prop')] if prop else []):
        a, z = np.array(tr['keys'][0][1:]), np.array(tr['keys'][-1][1:])
        gap = abs(z-a) if tr['channel'] in ('position', 'scale') else np.r_[abs(z-a)[:3], abs((z-a+180) % 360-180)[3:]] if tr['channel'] == 'prop' else abs((z-a+180) % 360-180)
        if gap.max() > 1e-3: raise ValueError(f'{model["id"]} {action}: the loop does not close on {tr["bone"]} {tr["channel"]}')
    names = {b['name']: i for i, b in enumerate(model['bones'])}; lock = names['hand_right']
    braid = skinned(model, lambda n: n.startswith('braid_lock_')); hanging = ~((braid[1] == lock) & (braid[2] == lock))
    body = skinned(model, lambda n: 'body_surface' in n); whole = skinned(model, body_part(model))
    tuft = skinned(model, lambda n: n.startswith('braid_lock_tuft')); ashore = c.get('root_support') == 'bank'; wets = []
    m = c['markers']; core = [m['power_start']+q*(m['power_end']-m['power_start']) for q in PULL]
    p = paddle_spec(c) if prop else None; along = np.linspace(-p['top_length'], p['blade_length'], 25) if prop else None
    sticks = prop_sticks(model, tracks, prop) if prop else [None]*len(samples)

    def outside(points, B):   # least signed distance of points out of the body B along its outward normal
        near = B[np.argmin(((points[:, None]-B[None])**2).sum(-1), axis=1)]
        out = (near-B.mean(0))/np.linalg.norm(near-B.mean(0), axis=1, keepdims=True); return float(((points-near)*out).sum(1).min())
    M = palette(model, [], 0); rest = outside(posed(M, braid)[hanging], posed(M, body))
    inside, twig, bank, wet, rests, sinks = math.inf, math.inf, math.inf, math.inf, [], math.inf
    for t, stick in zip(samples, sticks):
        M = palette(model, tracks, t); P = posed(M, braid); B = posed(M, body); inside = min(inside, outside(P[hanging], B)-rest)
        if stick: twig = min(twig, outside(stick[0]+np.outer(along, stick[1]), B)-p['twig_radius'])
        if 'stroke' in c:
            b = c['stroke']; wets.append((t, float(posed(M, tuft)[:, 1].min()) < b['water']))
            if core[0] <= t <= core[1]: wet = min(wet, float(b['water']-P[:, 1].min()))
        if ashore:
            W = posed(M, whole); over = -W[:, 2] <= b['edge']; rests.append(float(W[over, 1].min()))
            sinks = min(sinks, float(W[over, 1].min()), float(W[:, 1].min()-b['water']))
            below = P[:, 1] < 0
            if below.any(): bank = min(bank, float((-P[below, 2]).min()-b['edge']))
    beats, d = {}, c['duration']
    for (_, was), (t, now) in zip(wets, wets[1:]):
        if now != was: beats['contact' if now else 'stroke'] = round(t % d, 6)
    step = d/(len(samples)-1); off = {k: min(abs(m[k]-v), d-abs(m[k]-v)) if k in m else math.inf for k, v in beats.items()}
    print(f'  {action}: loop closes; braid clears her body by {inside:.2f} beyond rest'+(f', twig by {twig:.2f}' if prop else '')
          + (f'; body on the bank {min(rests):.2f}..{max(rests):.2f}, the braid clears the bank by {bank:.2f}' if ashore else '')
          + (f'; tuft {wet:.2f} under water, in at {beats.get("contact")} out at {beats.get("stroke")}' if 'stroke' in c else ''), flush=True)
    if inside < -TOUCH or twig < -TOUCH or 'stroke' in c and (wet < c['stroke']['depth']/2 or set(beats) != {'contact', 'stroke'} or max(off.values()) > step+1e-6)             or ashore and (max(abs(r) for r in rests) > TOUCH or sinks < -TOUCH or bank < 0):
        raise ValueError(f'{model["id"]} {action}: the braid or twig enters her body, misses the water or its contact/stroke markers {beats}, '
                         'or she does not stand on the bank or the braid enters the bank')


def extras(model, action, samples, tracks, c):
    """Extra bone tracks and clip fields (props, markers, contacts) for the clips owned here."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    more, fields = [], {}
    if 'markers' in c: fields['markers'] = dict(c['markers'])
    if action == 'boat_paddle': fields['parameters'] = {'captain_yaw': SHARED['captain_yaw']}
    if 'base_pose' in c: fields['base_pose'] = c['base_pose']  # where the presentation watchdog falls back to
    if 'contacts' in c: fields['contacts'] = json.loads(json.dumps(c['contacts']))
    if action in PADDLE_CLIPS and 'hand_right_tip' in names and 'paddle' in c:
        braid, prop, sticks = paddle_tracks(model, action, samples, tracks, c)
        more += braid; fields['props'] = {'item': prop}
        fields.setdefault('markers', {})
        hull_gate(model, action, samples, tracks+braid, sticks, c)
    if 'braid_stroke' in c and braid_chain.chain(names):
        more += braid_stroke_tracks(model, samples, c)
    if 'braid_path' in c and braid_chain.chain(names):
        more += path_tracks(model, action, samples, tracks, c)
    if 'held_item' in c and 'hand_right_tip' in names:
        prop, sticks, grip = held_tracks(model, action, samples, tracks+more, c)
        fields['props'] = {'item': prop}
        fields.setdefault('contacts', {})['braid_grip'] = {'bone': 'hand_right_tip', 'point': grip, 'kind': 'BRAID_GRIP'}
        held_gate(model, action, samples, tracks+more, sticks, c)
    if c.get('stroke', {}).get('water') == 'hull':  # the hull's own waterline from her seat (hull_forms), as boat_paddle's blade aims
        c = dict(c, stroke=dict(c['stroke'], water=min(f['water'] for f in hull_forms(model['units_per_block']))))
    if action == 'boat_paddle_braid' and 'hand_right_tip' in names:
        hull_gate(model, action, samples, tracks+more, None, c)
    if action in ('boat_paddle', 'boat_paddle_braid', 'bank_beckon', 'water_beckon') and 'hand_right_tip' in names:
        stroke_gate(model, action, samples, tracks+more, c, fields.get('props', {}).get('item'))
    rotation = None if action in PADDLE_CLIPS or 'braid_path' in c else [tip_rotation(action, t, c) for t in samples]
    if rotation and rotation[0] is not None and 'hand_right_tip' in names:
        more.append({'bone': names['hand_right_tip'], 'channel': 'rotation',
                     'keys': [[round(t, 8), *[round(v, 5) for v in row]] for t, row in zip(samples, rotation)]})
    return more, fields


def braid_tracks(model, action, samples, c):
    names = {b['name']: i for i, b in enumerate(model['bones'])}; out = []
    for bone, side in (('hand_right', 1), ('hand_left', -1)):
        if bone not in names or (side > 0 and 'braid_path' in c and braid_chain.chain(names)): continue
        if model['id'] == 'patchouli' and action in ('be_cradled', 'mouth_bite_hold'):
            d = c['duration']
            if action == 'be_cradled':
                rows = [[4+2*math.sin(2*math.pi*t/d), 0, side*(4+1*math.sin(2*math.pi*t/d))] for t in samples]
            else:
                def mbh(t):
                    u = (t % (d/2))/(d/2); tug = smooth(u/.3) if u < .3 else 1-smooth((u-.3)/.7)
                    return [5*tug, 0, side*(3+3*tug)]
                rows = [mbh(t) for t in samples]
        else:
            rows = [braid_rotation(action, t, c, side) for t in samples]
        if rows[0] is None: continue
        out.append({'bone': names[bone], 'channel': 'rotation', 'keys': [[round(t, 8), *[round(v, 5) for v in row]] for t, row in zip(samples, rows)]})
    return out


# ---- gates on the exported clips: no re-authoring, any hull passed in -------------------------------------------------
_MODEL = {}
TOUCH = .1  # model units: a body resting on a hull surface may sink this far between the cut and the drawn mesh


def runtime_model():
    """The fitted runtime Marisa (placement_fit) the clips are authored on."""
    if not _MODEL:
        sys.path.insert(0, str(ROOT/'scripts')); import placement_fit
        _MODEL['m'] = placement_fit.fitted(ASSETS/'yukkuri/marisa.json', placement_fit.load())
    return _MODEL['m']


def exported(action):
    """An exported clip as the game reads it (motion_corrections.json): the model, its tracks on the model's bones, its
    samples (the paddle keys' times, else every recipe sample_seconds), the twig's grip and direction per sample from its
    paddle keys (None without) and its recipe entry."""
    model = runtime_model(); names = {b['name']: i for i, b in enumerate(model['bones'])}
    if 'clips' not in _MODEL: _MODEL['clips'] = json.loads((ASSETS/'yukkuri_presentation/motion_corrections.json').read_text(encoding='utf-8'))['models']
    rev = _MODEL['clips'][model['id']]
    clip = rev['clips'][action]; cfg = json.loads((Path(__file__).resolve().parent/'recipe.json').read_text(encoding='utf-8'))
    tracks = [dict(t, bone=names[rev['bone_names'][t['bone']]]) for t in clip['tracks'] if rev['bone_names'][t['bone']] in names]
    prop = clip.get('props', {}).get('item'); sticks = None
    if prop:
        samples = [k[0] for k in prop['keys']]; sticks = prop_sticks(model, tracks, prop)
    else:
        n = math.ceil(clip['duration']/cfg['sample_seconds']); samples = [clip['duration']*i/n for i in range(n+1)]
    return model, tracks, samples, sticks, cfg['clips'][action]


def gate_exported(action, profiles=None):
    """hull_gate on the exported clip (same samples, tracks and twig as the game reads), against the exported hull
    profiles or the `profiles` passed in."""
    model, tracks, samples, sticks, c = exported(action)
    return hull_gate(model, action, samples, tracks, sticks, c, profiles)


def body_clearance(action, profiles=None, yaws=None):
    """The whole posed Marisa of an exported clip against each hull form, on the captain's seat turned within `yaws`
    degrees (default the paddle captain_yaw sweep): per form and part (`braid`: braid_lock_*; `body`: body and hair, no
    hat or accessories) the samples that sink more than TOUCH into the hull and the least clearance (model units)."""
    model, tracks, samples, _, _ = exported(action)
    hidden = tuple(json.loads((ASSETS/'yukkuri_presentation/living.json').read_text(encoding='utf-8'))['variants'][model['id']]['accessory_prefixes'])
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; Wt = np.array(model['weights']); sets = {}
    for part, pick in (('body', lambda n: not n.startswith(('braid_lock_',)+hidden)), ('braid', lambda n: n.startswith('braid_lock_'))):
        keep = sorted({i for q in model['parts'] if not q.get('anatomy') and pick(q['name']) for i in range(q['start'], q['start']+q['count'])})
        rows = np.unique(np.c_[V[keep], Wt[keep]].round(3), axis=0)
        sets[part] = (np.c_[rows[:, :3], np.ones(len(rows))], rows[:, 3].astype(int), rows[:, 4].astype(int), rows[:, 5:6])
    yaws = range(-SHARED['captain_yaw'], SHARED['captain_yaw']+1, SHARED['captain_yaw_step']) if yaws is None else yaws
    forms = hull_forms(model['units_per_block'], profiles)
    out = {f['name']: {part: [0, math.inf] for part in sets} for f in forms}
    for t in samples:
        M = palette(model, tracks, t)
        for part, (hv, a, b, w) in sets.items():
            P = (np.einsum('nij,nj->ni', M[a], hv)*(1-w)+np.einsum('nij,nj->ni', M[b], hv)*w)[:, :3]
            for f in forms:
                gap = clearance(f, P, yaws).min(); r = out[f['name']][part]; r[0] += gap < -TOUCH; r[1] = min(r[1], gap)
    return {k: {part: dict(penetrating=v[0], clearance=round(float(v[1]), 2)) for part, v in parts.items()} | {'samples': len(samples)}
            for k, parts in out.items()}


def audit_beckon(clips_path=None, clip_names=('bank_beckon', 'water_beckon')):
    """Negative-control audit for Marisa water-beckoning clips: fails frozen-root or tip-spinning exports (such as
    origin/main's bank_beckon tip rx range 129.5 deg and water_beckon 418.1 deg), checks per-sample joint step <= 35 deg,
    worn-hat clearance (braid_hat <= 0.10), and zero face-box occlusion."""
    model = runtime_model()
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    chain = braid_chain.chain(names)
    src = Path(clips_path) if clips_path else ASSETS/'yukkuri_presentation/motion_corrections.json'
    rev = json.loads(src.read_text(encoding='utf-8'))['models'][model['id']]
    cfg = json.loads((Path(__file__).resolve().parent/'recipe.json').read_text(encoding='utf-8'))
    span = lambda p: list(range(p['start'], p['start']+p['count']))
    hat_parts = [span(p) for p in model['parts'] if p['name'].startswith(('brim_', 'hat_', 'bow_')) and not p.get('anatomy')]
    braid_verts = sorted({i for p in model['parts'] if p['name'].startswith('braid_lock_') for i in span(p)})
    face_verts = sorted({i for p in model['parts'] if p['name'].startswith('face_') for i in span(p)})
    all_idx = list(range(len(model['weights'])))
    M0 = palette(model, [], 0); P0 = braid_keys.posed(model, M0, all_idx)
    base_hat = [np.maximum(braid_keys.depth(P0[braid_verts], P0[h]), 0) for h in hat_parts]
    root_idx = names['root']
    failures = []
    for name in clip_names:
        clip = rev['clips'][name]
        tracks = [dict(t, bone=names[rev['bone_names'][t['bone']]]) for t in clip['tracks'] if rev['bone_names'][t['bone']] in names]
        by_bone = {tr['bone']: tr['keys'] for tr in tracks if tr['channel'] == 'rotation'}
        hr_keys = by_bone.get(chain[0])
        tip_keys = by_bone.get(chain[-1])
        hr_span = max(max(k[a] for k in hr_keys) - min(k[a] for k in hr_keys) for a in (1, 2, 3)) if hr_keys else 0.0
        tip_spans = [max(k[a] for k in tip_keys) - min(k[a] for k in tip_keys) for a in (1, 2, 3)] if tip_keys else [0., 0., 0.]
        max_step = 0.0
        for b in chain:
            ks = by_bone.get(b, [])
            for a, z in zip(ks, ks[1:]):
                max_step = max(max_step, max(abs(y - x) for x, y in zip(a[1:4], z[1:4])))
        d = clip['duration']; n = math.ceil(d / cfg['sample_seconds']); samples = [d * i / n for i in range(n + 1)]
        max_hat, hat_t, face_hits = -math.inf, 0.0, 0
        for t in samples:
            M = palette(model, tracks, t); P = braid_keys.posed(model, M, all_idx); B = P[braid_verts]
            hp = max(float((braid_keys.depth(B, P[h]) - bh).max()) for h, bh in zip(hat_parts, base_hat))
            if hp > max_hat: max_hat, hat_t = hp, t
            inv = np.linalg.inv(M[root_idx])
            Bloc = (inv @ np.c_[B, np.ones(len(B))].T).T[:, :3]
            Floc = (inv @ np.c_[P[face_verts], np.ones(len(face_verts))].T).T[:, :3]
            in_face = ((Bloc[:, 0] >= Floc[:, 0].min()) & (Bloc[:, 0] <= Floc[:, 0].max()) &
                       (Bloc[:, 1] >= Floc[:, 1].min()) & (Bloc[:, 1] <= Floc[:, 1].max()) &
                       (Bloc[:, 2] < Floc[:, 2].max() + 0.25))
            face_hits = max(face_hits, int(in_face.sum()))
        reasons = []
        if hr_span < 10.0: reasons.append(f'root_span={hr_span:.1f}<10')
        if max(tip_spans) > 45.0: reasons.append(f'tip_span={[round(v,1) for v in tip_spans]}>45')
        if max_step > 35.0: reasons.append(f'max_step={max_step:.1f}>35')
        if max_hat > TOUCH: reasons.append(f'braid_hat={max_hat:+.3f}>0.10')
        if face_hits > 0: reasons.append(f'face_hits={face_hits}')
        status = 'FAIL' if reasons else 'PASS'
        print(f'  audit {name} ({src.name}): {status} | root_span={hr_span:.1f} deg, tip_span=[{tip_spans[0]:.1f},{tip_spans[1]:.1f},{tip_spans[2]:.1f}] deg, max_step={max_step:.1f} deg, braid_hat={max_hat:+.3f}@{hat_t:.2f}s, face_hits={face_hits}', flush=True)
        if reasons:
            failures.append(f'{name}: {", ".join(reasons)}')
    if failures:
        raise ValueError('beckon audit failed: ' + '; '.join(failures))


if __name__ == '__main__':
    import argparse, time
    ap = argparse.ArgumentParser(description='Gate exported aquatic clips against the exported hull profiles (no re-authoring).')
    ap.add_argument('clips', nargs='?', default='', help='comma-separated clip names')
    ap.add_argument('--body', action='store_true', help='whole-body clearance instead of the paddle braid and twig gate')
    ap.add_argument('--audit', nargs='?', const='', default=None, help='audit bank_beckon/water_beckon root sweep, tip range, hat & face clearance (optional path to motion_corrections.json)')
    args = ap.parse_args(); start = time.time()
    if args.audit is not None:
        audit_beckon(args.audit or None)
    else:
        for name in args.clips.split(','):
            if not name: continue
            if args.body: print(name, body_clearance(name), flush=True)
            else: gate_exported(name)
    print(f'{time.time()-start:.1f}s')
