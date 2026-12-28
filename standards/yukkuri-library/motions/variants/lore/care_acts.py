"""What a parent does with its young, both bodies on one clock: licking its rear, feeding it mouth to mouth, rubbing cheeks
(user 2026-12-26: accepted takes 1A, 1C, 1D and 3A, 3B, 3C; cheek rubbing is closeness, and the small one does the moving).

Every act is a handful of numbers here and becomes lore rows, one clip for each body: height, pitch, yaw, roll, reach and sway keys, hops, faces.
How far a body has to go to touch the other is no number of a clip: `near` only says when it is there (0 upright on its own stand, 1 skin
on skin, `press` model units of give), and the game measures the way on the two as they stand (pose/SkinGap), for every size and kind. A braid
is laid for a newborn at the stand of the care contact instead; `stand` brings the parent to that distance.

    <py> standards/yukkuri-library/motions/variants/lore/care_acts.py --write     # the rows into recipe.json
    <py> standards/yukkuri-library/motions/variants/lore/care_acts.py --check     # recipe.json has these rows
    <py> standards/yukkuri-library/motions/variants/lore/care_acts.py --scene F   # the staged acts for preview.py video --scene F

Times in seconds, heights as a share of the body, angles in degrees: a negative pitch leans toward the face, a positive yaw turns the face
toward the body's own right (-X). Braid tips are in the parent's standing frame, the young's middle at (0, 0, -STAND).
"""
from pathlib import Path
import argparse, json, math, runpy, sys
import numpy as np

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
sys.path.insert(0, str(ROOT/'scripts'))
RECIPE = HERE/'recipe.json'
NEWBORN = .15       # scale of a newborn against its parent (family.json growth.birth.live: 0.10-0.19)
STAND = 12.8*(1+NEWBORN)*.5+.05*16  # 8.16 model units, ContactStand.feeding: the distance of the two middles
CHANNELS = dict(pitch_keys=0, height_keys=1, yaw_keys=0, roll_keys=0, reach_keys=0, sway_keys=0)
TIPPED = 'a newborn a seventh as large as the tongue that pushes it is tipped by it like a ball; the parent stays within the 12 degree budget'
EASED = 60          # a face span past the end of the clip: it stays


def merge(*groups):
    """Channel dictionaries joined in time order; a later group overrides a key at the same time."""
    out = {}
    for group in groups:
        for channel, keys in group.items():
            if channel == 'hops':
                out.setdefault(channel, []).extend(keys); continue
            row = {k[0]: k for k in out.get(channel, [])}
            row.update({round(k[0], 3): [round(k[0], 3), *k[1:]] for k in keys})
            out[channel] = [row[t] for t in sorted(row)]
    return out


def row(label, seconds, faces, *groups, **more):
    """One body's clip: its channels closed at both ends, idle channels left out; upright and away from the other at both ends unless it loops."""
    near, press, stand = (more.pop(k, None) for k in ('near', 'press', 'stand'))
    body, loop = merge({c: [[0, v], [seconds, v]] for c, v in CHANNELS.items()}, *groups), more.pop('loop', False)
    out = dict(label=label, duration=round(seconds, 3), loop=loop, requires=more.pop('requires', ['all']), faces=faces)
    out.update({c: keys for c, keys in body.items() if c == 'height_keys' or any(k[1] != CHANNELS.get(c, 0) for k in keys)})
    if near or stand:
        ends = lambda keys: keys if loop else merge(dict(k=[[0, 0], *keys, [seconds, 0]]))['k']
        out['approach_keys'] = {**({'near': ends(near), 'press': press or [[0, .06]]} if near else {}),
                                **({'stand': ends(stand), 'distance': round(STAND, 3)} if stand else {})}
    return dict(out, **more)


def laps(starts, period, pitch, height, off):
    """The parent's licks: the tongue is set low, drags up as she stretches, and comes off to swing down again."""
    out = dict(pitch_keys=[], height_keys=[]); near = []
    for t in starts:
        a, b, c = t+.12*period, t+.6*period, t+.8*period
        out['pitch_keys'] += [[a, pitch[0]], [b, pitch[1]]]
        out['height_keys'] += [[a, height[0]], [b, height[1]]]
        near += [[t, 1], [b, 1], [c, off]]
    return out, near+[[starts[-1]+period, off]]


def tongue(starts, period, short=.8, long=1.2):
    """The tongue of the licking face under those licks: short as it is set, long while it drags, drawn back before the next."""
    return [[round(t+q*period, 3), h] for t in starts for q, h in ((.1, short), (.6, long), (.88, short+.1))]


def rocked(starts, period, pitch, height, reach, roll=(0,), toss=0.):
    """The young under those licks: carried up and forward by the tongue, tossed a little, dropped, rocking back past its rest."""
    out = dict(pitch_keys=[], height_keys=[], reach_keys=[], roll_keys=[], hops=[])
    for i, t in enumerate(starts):
        a, b, c = t+.12*period, t+.6*period, t+.88*period
        out['pitch_keys'] += [[a, pitch[0]], [b, pitch[1]], [c, pitch[2]]]
        out['height_keys'] += [[a, height[0]], [b, height[1]], [c, height[0]]]
        out['reach_keys'] += [[a, 0], [b, reach], [c, reach*.2]]
        out['roll_keys'] += [[a, 0], [b, roll[i % len(roll)]], [c, round(-.4*roll[i % len(roll)], 2)]]
        if toss: out['hops'].append([round(t+q*period, 3) for q in (.3, .42, .82, .98)]+[toss, 0])
    return out


def shaken(channel, start, end, period, amount, lean=0.):
    """A regular shake about `lean` on one channel, both extremes keyed, ending on the lean."""
    n = max(1, round((end-start)/period*2))
    return {channel: [[start, lean]]+[[start+(i+.5)*(end-start)/n, lean+amount*(1 if i % 2 else -1)] for i in range(n)]+[[end, lean]]}


LOOK = dict(pitch_keys=[[.3, 4], [.8, -7]], height_keys=[[.3, 1.07], [.8, .96]])   # up to see it, then down to it
FRET = merge(shaken('roll_keys', .1, .75, .3, 5), dict(pitch_keys=[[.8, -3]]))     # the young cannot wait: it shifts from side to side
CLIPS = {}


# ---- 1. licking the rear so that it can relieve itself -------------------------------------------------------------------------
def rear(name, licked, label, starts, period, parent, child, near=None, lore='', **more):
    """Both bodies of one way to lick: `done` is where the young lets go; then she draws back, strains along with it while it pushes
    (2 s), sees it is done and nods."""
    end = round(starts[-1]+period, 3); done = round(end+.1, 3); d = round(end+3.6, 3)
    after = merge(dict(pitch_keys=[[done, 1], [done+.45, -5]], height_keys=[[done, 1.05], [done+.45, .98]]),
                  dict(height_keys=[[done+.65, .94], [done+.95, .985], [done+1.3, .93], [done+1.75, 1.05]],
                       pitch_keys=[[done+1.3, -6], [done+1.75, 2], [done+2.2, -6], [done+2.6, 1], [done+3, -3]]))
    if 'mouth_keys' in more:   # drawn out only while the licking face is on
        more['mouth_keys'] = [[0, 1], [.75, 1], [.8, more['mouth_keys'][0][1]], *more['mouth_keys'], [end, 1]]
    CLIPS[name] = row(label+'：亲油', d, [[0, .8, 'look_down'], [.8, end, more.pop('face', 'licking')], [end, end+1.6, 'pursed'], [end+1.6, end+EASED, 'closed_smile']],
                      LOOK, parent, after, near=near and [[.5, 0], *near, [end+.4, 0]], markers={'done': done}, lore=lore,
                      triggers=['CareAct: the first toilet of a newborn, the assisted toilet and the cleaning of a swaddled one'], **more)
    CLIPS[licked] = row(label+'：孩子', done, [[0, starts[0], 'confused_small'], [starts[0], EASED, 'landing']], FRET, child, tilt_max=70, tilt_why=TIPPED,
                        lore=f'The young under {name}, on the same clock.', triggers=[f'CareAct: the receiver of {name}'])


S = [.95+.8*i for i in range(4)]
parent, near = laps(S, .8, (-11, 8), (.9, 1.16), .6)
rear('rear_lick_long', 'rear_licked_long', '慢慢长舔', S, .8, parent, rocked(S, .8, (-6, -30, 5), (.92, 1.08), .2, (6, -6), toss=.3), near, mouth_keys=tongue(S, .8),
     lore='EH08-008: a parent licks a newborn so that it can relieve itself. User 2026-12-26 (take 1A): four long licks from below, the young is '
          'tipped up by each. One tongue only, the painted one of the licking face, drawn longer as it drags.')

# She gets her mouth under it and holds its rear up while she licks: it stands on its forehead.
S = [1.5+.5*i for i in range(5)]
parent, near = laps(S, .5, (-7, 0), (.99, 1.08), .97)
hoisted = merge(dict(pitch_keys=[[.95, -6], [1.4, -50]], reach_keys=[[.95, 0], [1.4, .1]], height_keys=[[.95, .94], [1.4, 1.05]]),
                *[dict(pitch_keys=[[t+.06, -48], [t+.3, -58]], roll_keys=[[t+.06, 0], [t+.3, r], [t+.45, 0]]) for t, r in zip(S, (7, -7, 7, -7, 7))],
                dict(pitch_keys=[[S[-1]+.5, -48]]))
rear('rear_lick_hoist', 'rear_licked_hoist', '托起来舔', S, .5, merge(parent, dict(pitch_keys=[[.95, -12], [1.4, -4]], height_keys=[[.95, .88], [1.4, 1.02]])), hoisted,
     [[.95, 1], *near], mouth_keys=tongue(S, .5, long=1.1), lore='User 2026-12-26 (take 1C): she lifts its rear on her mouth and licks it while it stands on its forehead.')


# Marisa turns her braid side to it and strokes its rear upward with the tuft, watching it over her cheek.
def tuft(x, y, z, root=(.45, -1, -.7), arrive=(.4, .8, -.2)): return dict(tip=[x, y, z], root=list(root), arrive=list(arrive))


def brush(starts, period, low, high, away):
    """Braid keys of upward strokes: set at `low`, drawn up to `high`, swung back down through `away`."""
    return [k for t in starts for k in ([t+.1*period, low], [t+.55*period, high], [t+.8*period, away])]


TURN = 46
S = [1.4+.75*i for i in range(4)]
E = S[-1]+.75
parent = dict(yaw_keys=[[.5, 0], [1.15, TURN], [E, TURN], [E+.8, 0]], pitch_keys=[[1.3, -4], *[k for t in S for k in ([t+.08, -5], [t+.42, 0])], [E, -3]],
              height_keys=[[1.3, .98], *[k for t in S for k in ([t+.08, .97], [t+.42, 1.03])], [E, 1]], roll_keys=[[1.3, -4], [E, -4], [E+.7, 0]],
              reach_keys=[[.5, 0], [1.15, -.08], [E, -.08], [E+.8, 0]])
rear('rear_lick_braid', 'rear_licked_braid', '辫梢扫一扫', S, .75, parent, rocked(S, .75, (-4, -28, 4), (.93, 1.06), .12, (7, -7), toss=.3), face='quiet_content',
     requires=['marisa_braid'], stand=[[.5, 0], [1.15, 1], [E, 1], [E+.8, 0]], root_weight=1.2, braid_frame='body',
     braid=[[0, 'rest', 'stop'], [.6, 'rest', 'stop'], [1.3, tuft(1.2, 1.2, -6.5), 'turn', 'swap_lead'], *brush(S, .75, tuft(.8, .5, -6.8), tuft(.2, 1.9, -7.1), tuft(1.5, 1.4, -6.8)),
            [E+.1, tuft(1.6, 1.6, -6.4)], [E+.8, 'rest', 'stop', 'turn', 'swap_lead'], [E+3.6, 'rest', 'stop']],
     lore='User 2026-12-26 (take 1D): Marisa turns her braid side to it and strokes its rear upward with the tuft.')

CLIPS['rear_relieved'] = row('排完松口气', 1.6, [[0, EASED, 'closed_smile']], shaken('yaw_keys', .1, .6, .25, 16), dict(height_keys=[[.1, .97], [.65, .97], [.75, .86], [.85, 1.12], [1.1, .9], [1.3, 1.02]]),
                             markers={'hop': .8}, lore='The young relieved: it shakes itself and hops once, one real step away from what it left, so that it shows.',
                             triggers=['CareAct: after the release'])

# Leaves opened, laid and wrapped at the young's rear with the closed lips: small nudges, no licking.
S = [.45+.5*i for i in range(3)]
parent, near = laps(S, .5, (-9, -2), (.93, 1.02), .7)
CLIPS['rear_tuck'] = row('用嘴掖好叶片：亲油', 2.4, [[0, EASED, 'pursed']], parent, dict(pitch_keys=[[.3, -6]], height_keys=[[.3, .96]]), near=[[.1, 0], *near, [2.35, 0]],
                         lore='Opening, wrapping and closing a leaf swaddle at the young\'s rear (family/LeafSwaddle): nudges with the closed mouth.', triggers=['CareAct: leaf swaddle work'])
CLIPS['rear_tucked'] = row('用嘴掖好叶片：孩子', 2.4, [[0, EASED, 'closed_smile']], rocked(S, .5, (-2, -10, 2), (.97, 1.03), .05, (4, -4)),
                           lore='The young under rear_tuck, on the same clock.', triggers=['CareAct: the receiver of rear_tuck'])


# ---- 2. rubbing cheeks: closeness, not washing -----------------------------------------------------------------------------------
# The young faces its parent. How much of the rubbing falls to whom follows the two sizes without a step (SkinGap.part): each clip is
# the even share, `still` is the way of one with a tiny partner and `lively` that of one with a huge partner, and the game mixes them.
D = 5.2
P = .78
S = [1.0+P*i for i in range(4)]
E = S[-1]+P                                                 # 4.12: the last stroke is over, they lean on each other a moment


def rubbing(yaw, lean, nod, slide, stretch, roll, push, near, faces, label, **more):
    """One body of the pair, face to face with the other. `yaw` turns the cheek to it and rocks the cheek on it, `lean` bends to it; a stroke goes up
    along the other's cheek (`stretch`, the head nodding up with it by `nod`) and rolls into it (`roll`), hardly sideways (`slide`, a share of the height) and never off it; `push` is a
    gentle press forward and back."""
    strokes = dict(sway_keys=[], pitch_keys=[], height_keys=[], roll_keys=[], yaw_keys=[], reach_keys=[])
    for i, t in enumerate(S):
        way = 1 if i % 2 else -1
        strokes['sway_keys'] += [[t, round(-way*slide, 3)], [t+.7*P, round(way*slide, 3)]]
        strokes['height_keys'] += [[t+.05*P, round(1-stretch*.55, 3)], [t+.6*P, round(1+stretch, 3)]]
        if nod: strokes['pitch_keys'] += [[t+.05*P, lean-nod], [t+.6*P, lean+nod]]
        strokes['roll_keys'] += [[t+.1*P, round(-way*roll, 2)], [t+.65*P, round(way*roll, 2)]]
        strokes['yaw_keys'] += [[t+.1*P, round(yaw[0]-way*yaw[1], 2)], [t+.75*P, round(yaw[0]+way*yaw[1], 2)]]
        if i % 2: strokes['reach_keys'] += [[t+.1*P, 0], [t+.5*P, push], [t+.95*P, 0]]
    return row(label, D, faces, dict(pitch_keys=[[.35, 4], [.95, lean], [E+.3, lean], [E+.8, 1]], height_keys=[[.35, 1.05], [E+.3, .985]], sway_keys=[[.6, 0], [E+.25, 0]],
                                     yaw_keys=[[.35, 0], [E+.3, yaw[0]], [E+.45, yaw[0]]], roll_keys=[[.6, 0], [E+.3, 0]], reach_keys=[[.95, 0], [E+.2, 0]]), strokes,
               near=[[.45, 0], [.98, near], [E+.45, near], [E+.85, 0]] if near else None, press=[[0, .1]], **more)


CHEEK = [[0, .95, 'quiet_content'], [.95, E+.5, 'closed_smile'], [E+.5, EASED, 'satisfied']]
SMALL = dict(yaw=(0, 15), lean=5, nod=8, slide=.08, stretch=.16, roll=12, push=0, near=1)
BIG = dict(yaw=(20, 0), lean=-7, nod=0, slide=0, stretch=.012, roll=1.5, push=.022, near=0)
EVEN = {k: (tuple((a+b)/2 for a, b in zip(SMALL[k], BIG[k])) if isinstance(SMALL[k], tuple) else round((SMALL[k]+BIG[k])/2, 4)) for k in SMALL}
LORE = ('すーりすーり (E06, N2). User 2026-12-26: rubbing the face is no cleaning but closeness, like a nuzzle; of a big and a small one the small '
        'one does the moving, of two alike both. ')
CLIPS['cheek_rub'] = rubbing(**EVEN, faces=CHEEK, label='面对面蹭脸', still='cheek_rub_still', lively='cheek_rub_lively', lore=LORE+'Both alike.',
                             triggers=['CareAct: a parent and its young rub cheeks'])
CLIPS['cheek_rub_still'] = rubbing(**BIG, faces=CHEEK, label='面对面蹭脸（对方小得多）', lore=LORE+'The big one: she turns her cheek to it, leans down, holds still and presses back a little.',
                                   triggers=['cheek_rub, mixed in by the sizes'])
CLIPS['cheek_rub_lively'] = rubbing(**SMALL, faces=CHEEK, label='面对面蹭脸（对方大得多）', lore=LORE+'User 2026-12-27: it faces her and rubs, no hopping from side to side. The small one: its face stays on her cheek and rubs up along it, nodding, stretching and rolling into it.',
                                    triggers=['cheek_rub, mixed in by the sizes'])


# ---- 3. mash from mouth to mouth -------------------------------------------------------------------------------------------------
def chewed(end, d):
    """What the young does with it: it chews with its whole body and hops for joy."""
    n = int((d-end-.9)/.4); keys = [k for i in range(n) for k in ([end+.4*i+.1, .93], [end+.4*i+.3, 1.05])]
    return merge(dict(height_keys=keys, pitch_keys=[[end, 4], [d-.9, 3]]), shaken('roll_keys', end+.05, end+.05+.4*n, .8, 5), dict(hops=[[d-.8, d-.7, d-.45, d-.3, .6]]))


FED = 'User 2026-12-26: a small open mouth gives and takes, closed once the mash has passed, no tongue afterwards. '


def meal(name, fed, label, E, parent, child, near, press, serving, opened, tail=2.6, lore='', **more):
    """She shows it the mash at her lips, comes down and hands it over (`pass`: the last of it is through), then watches it chew with her mouth closed."""
    d = round(E+tail, 3); given = serving[-1][0]
    look = dict(pitch_keys=[[.35, 3], [E+.5, 3], [E+1.2, -5], [E+2, -3]], height_keys=[[.35, 1.06], [E+.5, 1.05], [E+1.2, .98]])
    lips = lambda shut, wide: [[0, 1], *[k for t in opened for k in ([round(t-.12, 3), shut], [round(t+.16, 3), wide], [round(t+.42, 3), shut])], [round(given+.25, 3), 1]]
    CLIPS[name] = row(label+'：亲油', d, [[0, .7, 'closed_smile'], [.7, given+.2, 'feeding'], [given+.2, d+EASED, more.pop('after', 'closed_smile')]], look, parent, near=near, press=press,
                      serving_keys=serving, mouth_keys=lips(.7, 1.15), lips_on_skin=True, markers={'pass': given}, lore=FED+lore,
                      triggers=['CareAct: a parent feeds its young'], **more)
    CLIPS[fed] = row(label+'：孩子', d, [[0, .8, 'sparkle'], [.8, given+.2, 'suckling'], [given+.2, d-.9, 'mouth_full'], [d-.9, d+EASED, 'closed_smile']], child, chewed(E+.1, d),
                     mouth_keys=lips(.6, 1.2), lips_on_skin=True, lore=f'The young fed by {name}, on the same clock.', triggers=[f'CareAct: the receiver of {name}'], tilt_max=20,
                     tilt_why='a newborn with its mouth at the height of her lower lip looks up to it')


# One long hand-over: it stretches up to her lips and she presses three times.
S = [1.35, 2.0, 2.65]
E = 3.4
nods = dict(pitch_keys=[[1.2, -6], *[k for t in S for k in ([t+.2, -10], [t+.52, -4])]], height_keys=[[1.2, .95], *[k for t in S for k in ([t+.2, .9], [t+.52, .98])]])
ask = merge(dict(height_keys=[[.3, 1], [.55, 1.14], [.9, 1.1]], pitch_keys=[[.3, 4], [.6, 14], [1.1, 12]]), shaken('yaw_keys', .3, .9, .3, 10))
gulp = merge(ask, *[dict(height_keys=[[t+.2, 1.0], [t+.5, 1.14]], pitch_keys=[[t+.2, 15], [t+.5, 8]], reach_keys=[[t, 0], [t+.2, -.07], [t+.5, 0]]) for t in S], dict(height_keys=[[E, 1]], pitch_keys=[[E, 4]]))
stays = dict(near=[[.6, 0], [1.2, 1], [E-.1, 1], [E+.4, 0]], press=[[0, -.55], [1.5, -.55], [2.3, -.3], [3, .05]], serving=[[0, 1], [1.5, 1], [1.65, .72], [2.15, .72], [2.3, .42], [2.8, .42], [2.95, 0]])
meal('mouth_feed_press', 'mouth_fed_press', '贴着嘴喂', E, nods, gulp, **stays, opened=S, lore='Take 3A: her mouth stays on its mouth, three pushes.')

# Like a bird: dip after dip, she rises to look and it hops up begging between them.
S = [.8, 1.85, 2.9]
E = 3.85
near = [[.5, 0], *[k for t in S for k in ([t, .15], [t+.28, 1], [t+.5, 1], [t+.72, .15])], [E, 0]]
dips = merge(*[dict(pitch_keys=[[t, 3], [t+.3, -11], [t+.48, -9], [t+.8, 4]], height_keys=[[t, 1.06], [t+.3, .88], [t+.48, .92], [t+.8, 1.08]]) for t in S])
beg = merge(*[dict(height_keys=[[t-.1, 1.1], [t+.25, 1.16], [t+.42, .86], [t+.65, 1.05]], pitch_keys=[[t-.1, 12], [t+.25, 15], [t+.42, 2], [t+.65, 5]]) for t in S],
            dict(hops=[[round(t-q, 3) for q in (.42, .34, .16, .06)]+[.5] for t in S]))
meal('mouth_feed_peck', 'mouth_fed_peck', '一口一口喂', E, dips, beg, near, [[0, -.5], [1.2, -.5], [2.3, -.3], [3.4, .05]],
     [[0, 1], [1.15, 1], [1.25, .7], [2.2, .7], [2.3, .42], [3.25, .42], [3.35, 0]], [t+.25 for t in S], lore='Take 3B: like a bird, dip after dip, and it hops up begging between them.')

# Marisa feeds the same way, then turns her braid side to it and strokes its back with the tuft: down softly, a rest on the back, a little up.
S = [1.35, 2.0, 2.65]
E = 3.4
PAT = 1.0
pats = [E+1.35+PAT*i for i in range(3)]
F = pats[-1]+PAT+.1
TURN = 46
on, off = tuft(.1, 1.95, -8.35), tuft(.35, 2.65, -8.2)
turned = dict(pitch_keys=[[E+.45, 0], [E+1.1, -5], *[k for t in pats for k in ([t+.05, -4], [t+.45, -5.5])], [F, -4], [F+.9, 0]], height_keys=[[E+.45, 1.02], [E+1.1, .98], [F, .98]],
              yaw_keys=[[E+.3, 0], [E+1.15, TURN], [F, TURN], [F+.9, 0]], roll_keys=[[E+.4, 0], [E+1.15, -4], [F, -4], [F+.8, 0]],
              reach_keys=[[E+.3, 0], [E+1.15, -.34], [F, -.34], [F+.9, 0]])
patted = merge(*[dict(height_keys=[[t+.1, 1.0], [t+.45, .955], [t+.8, 1.0]], pitch_keys=[[t+.1, 1], [t+.45, -3], [t+.8, 1]]) for t in pats], dict(pitch_keys=[[F+.3, 5]]))
meal('mouth_feed_pat', 'mouth_fed_pat', '喂完轻拍背', E, merge(nods, turned), gulp, **stays, opened=S, tail=round(F+1.3-E, 3), after='closed_smile', requires=['marisa_braid'],
     stand=[[E+.4, 0], [E+1.15, 1], [F, 1], [F+.9, 0]], root_weight=1.2, braid_frame='body',
     braid=[[0, 'rest', 'stop'], [E+.5, 'rest', 'stop'], [E+1.25, off, 'turn', 'swap_lead'], *[k for t in pats for k in ([t+.42, on, 'stop'], [t+.72, on, 'stop'], [t+1.02, off])],
            [F+.9, 'rest', 'stop', 'turn', 'swap_lead'], [F+1.3, 'rest', 'stop']],
     lore='Take 3C: as 3A by Marisa, then she lays the tuft on its back three times, slowly, each time resting on it (user 2026-12-26: softer, no hammering).')
fed = CLIPS['mouth_fed_pat']; d = fed['duration']
CLIPS['mouth_fed_pat'] = row(fed['label'], d, fed['faces'], gulp, {k: [q for q in v if q[0] < pats[0]] for k, v in chewed(E+.1, E+1.8).items() if k != 'hops'}, patted,
                             dict(hops=[[round(F+q, 3) for q in (.25, .35, .6, .75)]+[.5]]), **{k: fed[k] for k in ('mouth_keys', 'lips_on_skin', 'lore', 'triggers', 'tilt_max', 'tilt_why')})


# ---- 4. licking a hurt one's face ------------------------------------------------------------------------------------------------
# One slow lick after the other as long as they touch. Of two alike neither hat may reach the other's face: she only leans in; to a small one she
# comes down until her tongue is on it (mixed in by the sizes, as the rubbing is).
S = [.1, 1.3]
def soothing(pitch, height, near, off, label, **more):
    body, reach = laps(S, 1.2, pitch, height, off)
    reach = [[t, round(q*near, 3)] for t, q in reach[:-1]]
    return row(label, 2.4, [[0, EASED, 'teary_tongue']], body, dict(pitch_keys=[[0, pitch[0]*.6], [2.4, pitch[0]*.6]], height_keys=[[0, height[0]+.01], [2.4, height[0]+.01]]), loop=True,
               near=[[0, round(off*near, 3)], *reach, [2.4, round(off*near, 3)]], mouth_keys=[[0, .85], *[k for k in tongue(S, 1.2, .8, 1.15) if 0 < k[0] < 2.4], [2.4, .85]], **more)


HURT = ("Wiki: a worried, crying lick on a companion's hurt (deibu.html: ぺーろぺーろした跡). It soothes and closes small wounds only (N65). One tongue, the painted one. ")
CLIPS['comfort_lick'] = soothing((-5, 2), (.97, 1.04), .4, .5, '担心地舔舐安抚', still='comfort_lick_small', lore=HURT, triggers=['a recognised mate or kin licking an injured companion beside it'])
CLIPS['comfort_lick_small'] = soothing((-10, 5), (.91, 1.1), 1, .6, '担心地舔舐安抚（对方小得多）', lore=HURT+'The way of a big one with a small one.', triggers=['comfort_lick, mixed in by the sizes'])


# ---- aboard ------------------------------------------------------------------------------------------------------------------------
# In her hat boat her braid lies over the brim, as in every seated clip, and is not free for the young: the ways without it, on the same clocks.
for name in ('rear_lick_long', 'rear_lick_hoist', 'mouth_feed_press', 'mouth_feed_peck', 'cheek_rub', 'cheek_rub_still', 'cheek_rub_lively'):
    clip = CLIPS[name]
    CLIPS['boat_'+name] = dict(base=name, label=clip['label']+'（帽船上）', requires=['aquatic_marisa'], braid_path=[[0, 'rest'], [clip['duration'], 'rest']],
                               **{way: 'boat_'+clip[way] for way in ('still', 'lively') if way in clip},
                               # She sits: sliding along the other, her braid would come in over the brim.
                               **({'sway_keys': [[t, round(v*.2, 4)] for t, v in clip['sway_keys']], 'roll_keys': [[t, round(v*.4, 3)] for t, v in clip['roll_keys']], 'hops': []} if 'sway_keys' in clip else {}), lore=f'{name} by the captain of a hat boat.', triggers=[f'CareAct aboard: {name}'])


# ---- the braid, laid on the model ------------------------------------------------------------------------------------------------
def tools():
    return runpy.run_path(str(HERE/'author.py'))


def standing(lore, ident='marisa'):
    """The fitted model with its root, its floor under a pose and its height."""
    import placement_fit
    contact = runpy.run_path(str(HERE.parent/'contact-safe/author.py'))
    model = placement_fit.fitted(ROOT/f'src/main/resources/assets/mcyukkuri/yukkuri/{ident}.json', placement_fit.load())
    root = next(i for i, b in enumerate(model['bones']) if b['name'] == 'root'); pivot = np.array(model['bones'][root]['pivot'], float)
    support = contact['support_points'](model); floor = float(support[:, 1].min())
    def ground(scale, rot):
        turn = lore['TOOLS']['euler'](rot)[1]*scale
        return float(floor-((support-pivot)@turn+pivot[1]).min())
    return model, root, pivot, ground, lore['height_of'](model)


def braid_rows(lore, body, clip):
    """The braid keys of a row in the body's own frame (`braid_frame: body`): what the tip holds stays in its place while she moves above it, so
    two keys with the same target are joined by keys on the way."""
    model, _, pivot, ground, height = body
    keys, chain, full = clip['braid'], lore['BRAID_KEYS']['Chain'](model), []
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
            s, r, lift, shift = lore['height_keys'](None, t, clip, height); s, turn = np.array(s), lore['TOOLS']['euler'](r)
            tip = ((np.array(spec['tip'], float)-pivot-[shift[0], ground(s, r)+lift, shift[1]])@turn)/s+pivot
            away = float(np.linalg.norm(tip-chain.rest[0])); whole = float(chain.seg.sum())
            if not .7*whole < away < .985*whole: raise ValueError(f'{clip["label"]}: braid target at {t:.2f}s is {away:.2f} away, the braid is {whole:.2f} long')
            spec = dict(tip=tip.round(4).tolist(), **{k: ((np.array(spec[k], float)@turn)/s).round(4).tolist() for k in ('root', 'arrive')})
        out.append([round(t, 4), spec, *flags])
    return out


def rows():
    """Every clip as recipe.json holds it."""
    lore = tools(); body = standing(lore)
    out = {}
    for name, clip in CLIPS.items():
        clip = dict(clip)
        if 'braid' in clip: clip['braid_keys'] = braid_rows(lore, body, clip); del clip['braid']
        out[name] = json.loads(json.dumps(clip))
    return out


# ---- recipe, checks and the review scenes ----------------------------------------------------------------------------------------
def recipe_text(clips):
    """recipe.json with these clips, one to a line, in place of the ones it had."""
    text = RECIPE.read_text(encoding='utf-8'); decoder = json.JSONDecoder()
    start = text.index('"clips": {', text.index('\n  "clips": {'))+len('"clips": {')
    found = {}
    at = start
    while True:
        while text[at] in ' \n,': at += 1
        if text[at] == '}': break
        name, end = decoder.raw_decode(text, at); at = text.index(':', end)+1
        while text[at] == ' ': at += 1
        _, stop = decoder.raw_decode(text, at); found[name] = (at, stop); last = stop; at = stop
    new = [(at, stop, json.dumps(clips[name], ensure_ascii=False)) for name, (at, stop) in found.items() if name in clips]
    more = ''.join(f',\n    {json.dumps(name)}: {json.dumps(clip, ensure_ascii=False)}' for name, clip in clips.items() if name not in found)
    for at, stop, line in sorted([*new, (last, last, more)], reverse=True): text = text[:at]+line+text[stop:]
    assert {k: json.loads(text)['clips'][k] for k in clips} == clips
    return text


def listed(text):
    """The export family of these clips, and the ones whose hair only follows the body."""
    recipe = json.loads(text)
    own = [n for n in CLIPS if not n.startswith('comfort_')]
    family = f'"care-acts": {json.dumps(dict(clips=own, braid_follow=True))}'
    old = f'"care-acts": {json.dumps(recipe["export_families"]["care-acts"])}' if 'care-acts' in recipe['export_families'] else None
    text = text.replace(old, family) if old else text.replace('    "comfort": {"clips": ["comfort_lick",', f'    {family},\n    "comfort": {{"clips": ["comfort_lick", "comfort_lick_small",')
    follow = [n for n, c in CLIPS.items() if 'braid' not in c and 'braid_path' not in c and n not in recipe['braid_follow']]
    if follow: text = text.replace('\n  "braid_follow": [', '\n  "braid_follow": ['+''.join(f'\n    {json.dumps(n)},' for n in follow))
    recipe = json.loads(text)
    assert set(own) == set(recipe['export_families']['care-acts']['clips']) and not [n for n, c in CLIPS.items() if 'braid' not in c and 'braid_path' not in c and n not in recipe['braid_follow']]
    return text


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--write', action='store_true'); parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    text = recipe_text(rows())
    text = listed(text)
    if args.write: RECIPE.write_text(text, encoding='utf-8', newline='\n'); print('wrote', len(CLIPS), 'clips into', RECIPE.relative_to(ROOT).as_posix())
    if args.check:
        if text != RECIPE.read_text(encoding='utf-8'): raise SystemExit('recipe.json differs from care_acts.py: run --write')
        print('PASS', len(CLIPS), 'care clips')
