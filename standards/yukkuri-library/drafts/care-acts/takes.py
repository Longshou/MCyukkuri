"""The takes of drafts/care-acts: parameters only, read by author.py. Times in seconds; heights as a share of the body; angles in
degrees, a negative pitch leans toward the face, a positive yaw turns the face toward the body's own right hand of the picture seen
from behind (-X); `near` 0 stands upright on its own feet, 1 touches the young. Pairs stand as FamilyFeedingContact places them:
behind the young for its rear, face to face for its face and its meal. Braid tips are in the parent's standing frame, the young's
middle at (0, 0, -DIST)."""

DIST = 8.16
KID = .15
CHANNELS = dict(pitch_keys=0, height_keys=1, yaw_keys=0, roll_keys=0, reach_keys=0, sway_keys=0)


def merge(*groups):
    """Channel dictionaries joined in time order; a later group overrides a key at the same time."""
    out = {}
    for group in groups:
        for channel, keys in group.items():
            if channel == 'hops':
                out.setdefault(channel, []).extend(keys); continue
            row = {k[0]: k for k in out.get(channel, [])}
            row.update({round(k[0], 4): [round(k[0], 4), *k[1:]] for k in keys})
            out[channel] = [row[t] for t in sorted(row)]
    return out


def laps(starts, period, pitch, height, off, **side):
    """The parent's licks: the tongue is set low, drags up as she stretches, and comes off to swing down again. `side` holds
    channels that take turns from lick to lick (yaw_keys, sway_keys, roll_keys)."""
    out = dict(pitch_keys=[], height_keys=[], near=[], **{c: [] for c in side})
    for i, t in enumerate(starts):
        a, b, c = t+.12*period, t+.6*period, t+.8*period
        out['pitch_keys'] += [[a, pitch[0]], [b, pitch[1]]]
        out['height_keys'] += [[a, height[0]], [b, height[1]]]
        out['near'] += [[t, 1], [b, 1], [c, off]]
        for channel, values in side.items(): out[channel] += [[a, values[i % len(values)]], [b, values[i % len(values)]]]
    out['near'].append([starts[-1]+period, off])
    return out


def rocked(starts, period, pitch, height, reach, roll=(0,), yaw=(0,), toss=0.):
    """The young under those licks: carried up and forward by the tongue, tossed a little, dropped, rocking back past its rest."""
    out = dict(pitch_keys=[], height_keys=[], reach_keys=[], roll_keys=[], yaw_keys=[], hops=[])
    for i, t in enumerate(starts):
        a, b, c = t+.12*period, t+.6*period, t+.88*period
        out['pitch_keys'] += [[a, pitch[0]], [b, pitch[1]], [c, pitch[2]]]
        out['height_keys'] += [[a, height[0]], [b, height[1]], [c, height[0]]]
        out['reach_keys'] += [[a, 0], [b, reach], [c, reach*.2]]
        out['roll_keys'] += [[a, 0], [b, roll[i % len(roll)]], [c, -.4*roll[i % len(roll)]]]
        out['yaw_keys'] += [[a, 0], [b, yaw[i % len(yaw)]], [c, 0]]
        if toss: out['hops'].append([t+.3*period, t+.42*period, t+.82*period, t+.98*period, toss, 0])
    return out


def tongue(starts, period, width=1.7, length=1.75):
    """The flat tongue over the mouth of these licks (width and length in model units): out before it is set, long while it drags,
    still hanging out when the face comes off the young, drawn in at the end."""
    keys = [[starts[0]-.2, [width*.8, 0, 1]]]
    for t in starts:
        keys += [[t, [width, length*.7, 1]], [t+.6*period, [width, length, 1]], [t+.85*period, [width*.95, length*.8, 1]]]
    return keys+[[starts[-1]+period, [width*.9, length*.55, 1]], [starts[-1]+period+.2, [width*.8, 0, 1]]]


def shaken(channel, start, end, period, amount, lean=0.):
    """A regular shake about `lean` on one channel, both extremes keyed, ending on the lean."""
    n = max(1, round((end-start)/period*2))
    return {channel: [[start, lean]]+[[start+(i+.5)*(end-start)/n, lean+amount*(1 if i % 2 else -1)] for i in range(n)]+[[end, lean]]}


ACTS = {}


def act(name, model, seconds, parent, child, near, faces, child_faces, face_to_face=False, kid_seconds=None, **more):
    def full(row, d):
        ends = {c: [[0, v], [d, v]] for c, v in CHANNELS.items()}
        return merge(ends, row)
    d = kid_seconds or seconds
    ACTS[name] = dict(model=model, face_to_face=face_to_face, near=merge(dict(near=[[0, 0], *near, [seconds, 0]]))['near'],
                      press=more.pop('press', [[0, .06]]), aim=more.pop('aim', 0),
                      step=more.pop('step', [[0, 0]]), tongue=more.pop('tongue', None),
                      parent=dict(duration=seconds, faces=faces, **{k: v for k, v in full(parent, seconds).items() if k not in ('reach_keys', 'near')}, **more),
                      child=dict(duration=d, faces=child_faces, **full(child, d)))


LOOK = dict(pitch_keys=[[.3, 4], [.8, -7]], height_keys=[[.3, 1.07], [.8, .96]])   # up to see it, then down to it
FRET = merge(shaken('roll_keys', .1, .75, .3, 5), dict(pitch_keys=[[.8, -3]]))     # the young cannot wait: it shifts from side to side


def after(t):
    """She draws back, strains along with it while it pushes (2 s), sees it is done and nods."""
    return merge(dict(pitch_keys=[[t, 1], [t+.45, -5]], height_keys=[[t, 1.05], [t+.45, .98]]),
                 dict(height_keys=[[t+.65, .94], [t+.95, .985], [t+1.3, .93], [t+1.75, 1.05]], pitch_keys=[[t+1.3, -6], [t+1.75, 2], [t+2.2, -6], [t+2.6, 1], [t+3, -3]]))


def rear(name, model, starts, period, parent, child, **more):
    end = round(starts[-1]+period, 3)
    act(name, model, end+3.6, merge(LOOK, parent, after(end+.1)), merge(FRET, child),
        [[.5, 0], *parent.pop('near'), [end+.4, 0]],
        [[0, .8, 'look_down'], [.8, end, 'licking'], [end, end+1.6, 'pursed'], [end+1.6, end+63, 'closed_smile']],
        [[0, starts[0], 'confused_small'], [starts[0], 60, 'landing']], kid_seconds=end+.1, **more)


# ---- 1. licking the rear so that it can relieve itself -------------------------------------------------------------------------
S = [.95+.8*i for i in range(4)]
rear('rear_long', 'reimu', S, .8, laps(S, .8, (-11, 8), (.9, 1.16), .6), rocked(S, .8, (-6, -30, 5), (.92, 1.08), .2, (6, -6), toss=.3),
     tongue=tongue(S, .8))

# Three bursts of quick laps, she looks at it from one side and the other between them.
P, T = .24, []
for burst in (.95, 2.3, 3.65): T.append([burst+P*i for i in range(4)])
flick = [laps(b, P, (-11, -4), (.93, 1.0), .8, yaw_keys=(y,), roll_keys=(0,)) for b, y in zip(T, (0, 14, -14))]
peer = merge(dict(near=[[2.05, .35], [2.2, .5], [3.4, .35], [3.55, .5]], pitch_keys=[[2.05, -2], [3.4, -2]], height_keys=[[2.05, 1.03], [3.4, 1.03]],
                  yaw_keys=[[2.05, 10], [3.4, -10]], roll_keys=[[1.8, 0], [2.05, 7], [2.3, 0], [3.15, 0], [3.4, -7], [3.65, 0]]))
squirm = [merge(shaken('roll_keys', b[0], b[-1]+P, P, 9), rocked(b, P, (-8, -17, -6), (.93, 1.0), .05)) for b in T]
restless = merge(shaken('yaw_keys', 1.95, 2.3, .23, 14), shaken('yaw_keys', 3.3, 3.65, .175, 20))
parent = merge(*flick, peer)
rear('rear_quick', 'reimu', T[-1], P, parent, merge(*[{k: v for k, v in q.items() if k != 'yaw_keys'} for q in squirm], restless), tongue=
     [k for b in T for k in tongue(b, P, length=1.4)])

# She gets her mouth under it and holds its rear up while she licks: it stands on its forehead.
S = [1.5+.5*i for i in range(5)]
parent = merge(laps(S, .5, (-7, 0), (.99, 1.08), .97), dict(near=[[.95, 1]], pitch_keys=[[.95, -12], [1.4, -4]], height_keys=[[.95, .88], [1.4, 1.02]]))
hoisted = merge(dict(pitch_keys=[[.95, -6], [1.4, -50]], reach_keys=[[.95, 0], [1.4, .1]], height_keys=[[.95, .94], [1.4, 1.05]]),
                *[dict(pitch_keys=[[t+.06, -48], [t+.3, -58]], roll_keys=[[t+.06, 0], [t+.3, r], [t+.45, 0]]) for t, r in zip(S, (7, -7, 7, -7, 7))],
                dict(pitch_keys=[[S[-1]+.5, -48]]))
rear('rear_up', 'reimu', S, .5, parent, hoisted, tongue=tongue(S, .5, length=1.5))

# Marisa turns her braid side to it and strokes its rear upward with the tuft, watching it over her cheek.
def brush(starts, period, low, high, away):
    """Braid keys of upward strokes: set at `low`, drawn up to `high`, swung back down through `away`."""
    keys = []
    for t in starts: keys += [[t+.1*period, low], [t+.55*period, high], [t+.8*period, away]]
    return keys


def tuft(x, y, z, root=(.45, -1, -.7), arrive=(.4, .8, -.2)): return dict(tip=[x, y, z], root=list(root), arrive=list(arrive))


TURN = 46
S = [1.4+.75*i for i in range(4)]
E = S[-1]+.75
parent = dict(near=[], yaw_keys=[[.5, 0], [1.15, TURN], [E, TURN], [E+.8, 0]], pitch_keys=[[1.3, -4], *[k for t in S for k in ([t+.08, -5], [t+.42, 0])], [E, -3]],
              height_keys=[[1.3, .98], *[k for t in S for k in ([t+.08, .97], [t+.42, 1.03])], [E, 1]], roll_keys=[[1.3, -4], [E, -4], [E+.7, 0]])
rear('rear_tuft', 'marisa', S, .75, parent, rocked(S, .75, (-4, -28, 4), (.93, 1.06), .12, (7, -7), toss=.3), step=[[.5, 0], [1.15, -.08], [E, -.08], [E+.8, 0]],
     root_weight=1.2, braid=[[0, "rest", "stop"], [.6, "rest", "stop"], [1.3, tuft(1.2, 1.2, -6.5), "turn", "swap_lead"],
                             *brush(S, .75, tuft(.8, .5, -6.8), tuft(.2, 1.9, -7.1), tuft(1.5, 1.4, -6.8)), [E+.1, tuft(1.6, 1.6, -6.4)], [E+.8, "rest", "stop", "turn", "swap_lead"], [E+3.6, "rest", "stop"]])

act('relief', 'reimu', 1.6, {}, merge(shaken('yaw_keys', .1, .7, .3, 16), dict(height_keys=[[.1, .97], [.8, 1.05], [1.2, .98]]), dict(hops=[[.75, .85, 1.1, 1.25, .5]], reach_keys=[[.75, 0], [1.15, .75], [1.6, .75]])),   # one hop off what it left, so that it shows
    [], [[0, 60, 'closed_smile']], [[0, 60, 'satisfied']])


# ---- 2. its face: licked or wiped clean -----------------------------------------------------------------------------------------
def face(name, model, start, end, parent, child, faces, child_faces, **more):
    """She sees the smudge, comes down, works at it, draws back to see whether it is clean; it shakes itself and beams at her."""
    look = dict(pitch_keys=[[.3, 4], [.8, -6], [end+.45, 3], [end+1.2, -5], [end+1.8, 0]], height_keys=[[.3, 1.06], [.8, .97], [end+.45, 1.06], [end+1.2, .97]],
                roll_keys=[[end+.3, 0], [end+.65, 6], [end+1.1, 0]])
    done = merge(shaken('yaw_keys', end+.35, end+.95, .24, 20), dict(height_keys=[[end+.2, .96], [end+1, 1.04], [end+1.5, 1]], pitch_keys=[[end+.2, 0], [end+1.1, 8], [end+1.9, 6]]),
                 dict(hops=[[end+1.05, end+1.15, end+1.4, end+1.55, .5]]))
    act(name, model, end+2, merge(look, parent), merge(dict(pitch_keys=[[.5, 5]]), child, done), parent.pop('near'),
        [[0, .8, 'look_down'], *faces, [end, end+60, 'closed_smile']], [[0, start, 'neutral'], [start, end+.35, 'landing'], [end+.35, end+60, 'open_smile']], face_to_face=True, **more)


S = [.95+.8*i for i in range(4)]
E = S[-1]+.8
face('face_lick', 'reimu', S[0], E, merge(laps(S, .8, (-11, 8), (.9, 1.16), .55), dict(near=[[.5, 0], [E+.35, 0]])),
     rocked(S, .8, (-4, 26, -5), (.92, 1.08), -.14, (8, -8), (10, -10), toss=.25), [[.8, E, 'licking']], [], tongue=tongue(S, .8))

# Her cheek like a towel: the whole face is drawn across it from one side to the other, and it rolls along.
P = .62
S = [1.1+P*i for i in range(5)]
E = S[-1]+P
swing = [30*(1 if i % 2 else -1) for i in range(6)]
wipe = dict(near=[[.55, 0], [1.0, 1], [E, 1], [E+.4, 0]], yaw_keys=[[.55, 0]]+[[1.0+P*i, y] for i, y in enumerate(swing)]+[[E+.45, 0]],
            pitch_keys=[[1.0, -6], [E, -6]], height_keys=[[1.0, .95], [E, .95]])
rolled = dict(roll_keys=[[.95, 0]]+[[1.05+P*i, y*.6] for i, y in enumerate(swing)]+[[E+.3, 0]], sway_keys=[[.95, 0]]+[[1.05+P*i, y*.006] for i, y in enumerate(swing)]+[[E+.4, 0]],
              yaw_keys=[[.95, 0]]+[[1.05+P*i, y*.7] for i, y in enumerate(swing)]+[[E+.3, 0]], height_keys=[[1.05, .93], [E, .93]])
face('face_cheek', 'reimu', 1.0, E, wipe, rolled, [[.8, E, 'closed_smile']], [])

# Marisa's tuft as a cloth: she sits back, looks closely and wipes it from side to side, last a dab on the nose.
P = .5
S = [1.4+P*i for i in range(6)]
E = S[-1]+P+.35
side = [1 if i % 2 else -1 for i in range(6)]
wipe = dict(near=[], yaw_keys=[[.5, 0], [1.15, TURN], [E, TURN], [E+.8, 0]], pitch_keys=[[1.2, -6], [E, -5]], height_keys=[[1.2, .98], [E, .98]], roll_keys=[[1.2, -4]]+[[t+.25, -4+2*q] for t, q in zip(S, side)]+[[E, -4], [E+.7, 0]])
rolled = dict(roll_keys=[[1.35, 0]]+[[t+.32, 13*q] for t, q in zip(S, side)]+[[E-.3, 0]], yaw_keys=[[1.35, 0]]+[[t+.32, 24*q] for t, q in zip(S, side)]+[[E-.3, 0]],
              sway_keys=[[1.35, 0]]+[[t+.32, .1*q] for t, q in zip(S, side)]+[[E-.3, 0]], height_keys=[[1.4, .94], [E-.3, .95], [E-.15, .84], [E+.05, 1.02]], pitch_keys=[[E-.3, 2], [E-.15, 12], [E+.1, -4]])
face('face_tuft', 'marisa', 1.4, E, wipe, rolled, [[.8, E, 'fond_look']], [], step=[[.5, 0], [1.15, -.3], [E, -.3], [E+.8, 0]], root_weight=1.2,
     braid=[[0, "rest", "stop"], [.6, "rest", "stop"], [1.3, tuft(1.4, 1.0, -6.5), "turn", "swap_lead"], *[[t+.25, tuft(1.5 if q < 0 else -.25, .9, -6.85)] for t, q in zip(S, side)],
            [E-.3, tuft(1.0, 1.6, -6.9)], [E-.15, tuft(.4, 1.0, -7.0)], [E+.1, tuft(1.6, 1.6, -6.4)], [E+.8, "rest", "stop", "turn", "swap_lead"], [E+2, "rest", "stop"]])


# ---- 3. mash from mouth to mouth -------------------------------------------------------------------------------------------------
def chewed(end, d):
    """What the young does with it: it chews with its whole body and hops for joy."""
    n = int((d-end-.9)/.4); keys = [k for i in range(n) for k in ([end+.4*i+.1, .9], [end+.4*i+.3, 1.08])]
    return merge(dict(height_keys=keys, pitch_keys=[[end, 4], [d-.9, 3]]), shaken('roll_keys', end+.05, end+.05+.4*n, .8, 6), dict(hops=[[d-.8, d-.7, d-.45, d-.3, .7]]))


def lips(keys): return keys


def meal(name, model, E, parent, child, faces, child_faces, mash, tail=2.6, **more):
    """She shows it the mash at her lips, comes down, hands it over, licks her lips and watches it chew."""
    d = E+tail
    look = dict(pitch_keys=[[.35, 3], [E+.5, 3], [E+1.2, -5], [E+2, -3]], height_keys=[[.35, 1.06], [E+.5, 1.05], [E+1.2, .98]])
    act(name, model, d, merge(look, parent), merge(child, chewed(E+.1, d)), parent.pop('near'), [*faces, [E, E+.9, 'licking'], [E+.9, 60+E, 'closed_smile']],
        [*child_faces, [E, d-.9, 'chewing'], [d-.9, 60+d, 'satisfied']], face_to_face=True, **more)
    ACTS[name]['mash'] = mash


# One long hand-over: it stretches up to her lips and she presses three times.
def nods(starts, period, low, high): return dict(pitch_keys=[k for t in starts for k in ([t+.3*period, low[0]], [t+.8*period, high[0]])],
                                                 height_keys=[k for t in starts for k in ([t+.3*period, low[1]], [t+.8*period, high[1]])])
S = [1.35, 2.0, 2.65]
E = 3.4
ask = merge(dict(height_keys=[[.3, 1], [.55, 1.14], [.9, 1.1]], pitch_keys=[[.3, 4], [.6, 14], [1.1, 12]]), shaken('yaw_keys', .3, .9, .3, 10))
gulp = merge(ask, *[dict(height_keys=[[t+.2, 1.0], [t+.5, 1.14]], pitch_keys=[[t+.2, 15], [t+.5, 8]], reach_keys=[[t, 0], [t+.2, -.07], [t+.5, 0]]) for t in S], dict(height_keys=[[E, 1]], pitch_keys=[[E, 4]]))
meal('feed_press', 'reimu', E, merge(dict(near=[[.6, 0], [1.2, 1], [E-.1, 1], [E+.4, 0]]), nods(S, .65, (-10, .9), (-4, .98)), dict(pitch_keys=[[1.2, -6]], height_keys=[[1.2, .95]])),
     gulp, [[0, .7, 'closed_smile'], [.7, E, 'pursed']], [[0, .9, 'sparkle'], [.9, E, 'mouth_full']],
     [[0, 1], [1.5, 1], [1.65, .72], [2.15, .72], [2.3, .42], [2.8, .42], [2.95, .0]], press=[[0, -.55], [1.5, -.55], [2.3, -.3], [3, .05]])

# Like a bird: dip after dip, she rises to look and it hops up begging between them.
S = [.8, 1.85, 2.9]
E = 3.85
dips = merge(*[dict(near=[[t, .15], [t+.28, 1], [t+.5, 1], [t+.72, .15]], pitch_keys=[[t, 3], [t+.3, -11], [t+.48, -9], [t+.8, 4]], height_keys=[[t, 1.06], [t+.3, .88], [t+.48, .92], [t+.8, 1.08]]) for t in S], dict(near=[[.5, 0], [E, 0]]))
beg = merge(*[dict(height_keys=[[t-.1, 1.1], [t+.25, 1.16], [t+.42, .86], [t+.65, 1.05]], pitch_keys=[[t-.1, 12], [t+.25, 15], [t+.42, 2], [t+.65, 5]]) for t in S],
            dict(hops=[h for t in S for h in ([t-.42, t-.34, t-.16, t-.06, .5],)]))
meal('feed_peck', 'reimu', E, dips, beg, [[0, E, 'pursed']], [[0, 1.2, 'sparkle'], [1.2, E, 'chewing']], [[0, 1], [1.15, 1], [1.25, .7], [2.2, .7], [2.3, .42], [3.25, .42], [3.35, 0]],
     press=[[0, -.5], [1.2, -.5], [2.3, -.3], [3.4, .05]])

# Marisa feeds the same way, then turns her braid side to it and pats its back until it burps.
E = 3.4
A = ACTS['feed_press']
S = [E+1.35, E+1.8, E+2.25]
F = E+2.6
pat = dict(yaw_keys=[[E+.3, 0], [E+1.05, TURN], [F, TURN], [F+.8, 0]], roll_keys=[[E+.4, 0], [E+1.1, -4], [F, -4], [F+.7, 0]], pitch_keys=[[E+1.1, -5], *[k for t in S for k in ([t, -3], [t+.15, -6])], [F, -4], [F+.8, 0]], height_keys=[[E+1.1, .98], [F, .98]])
patted = merge(*[dict(height_keys=[[t+.05, 1.02], [t+.17, .84], [t+.32, 1.03]], pitch_keys=[[t+.05, 2], [t+.17, -12], [t+.32, 3]]) for t in S], dict(hops=[[F+.1, F+.2, F+.45, F+.6, .7]], pitch_keys=[[F+.2, 10], [F+.8, 6]]))
act('feed_pat', 'marisa', F+1.2, merge({k: [q for q in A['parent'][k] if q[0] <= E+.5] for k in ('pitch_keys', 'height_keys')}, pat),
    merge({k: [q for q in A['child'][k] if q[0] <= E+1.2] for k in CHANNELS}, patted), [q for q in A['near'] if q[0] < E+.5],
    [[0, .7, 'closed_smile'], [.7, E, 'pursed'], [E, E+.9, 'licking'], [E+.9, 60+F, 'fond_look']],
    [[0, .9, 'sparkle'], [.9, E, 'mouth_full'], [E, F, 'chewing'], [F, 60+F, 'satisfied']], face_to_face=True, press=A['press'], step=[[E+.3, 0], [E+1.05, -.36], [F, -.36], [F+.8, 0]], root_weight=1.2,
    braid=[[0, "rest", "stop"], [E+.5, "rest", "stop"], [E+1.2, tuft(.3, 2.7, -8.1), "turn", "swap_lead"], *[k for t in S for k in ([t, tuft(.2, 2.7, -8.3)], [t+.15, tuft(0, 1.3, -8.4)])],
           [F, tuft(.8, 2.4, -7.6)], [F+.8, "rest", "stop", "turn", "swap_lead"], [F+1.2, "rest", "stop"]])
ACTS['feed_pat']['mash'] = A['mash']


# ---- scenes: every take beside what the game plays now --------------------------------------------------------------------------
MOUTH = [0, 2.0034, -5.215]
OLD_REAR = [0, .04*16, -16*(.8*(1+KID)*.5+.05)+16*.8*KID*.55]
OUTLET = [0, 2.4153, 5.2751]


def sections(out):
    import json
    outline = [(0, .8), (.25, 1), (.8, 1), (1, .55)]; card = []
    for (a, p), (b, q) in zip(outline, outline[1:]):
        for k, z in ((1, -1), (-1, 1)):
            for x, y in ((-p, a), (-q, b), (q, b), (-p, a), (q, b), (p, a))[::k]: card += [x/2, -y, 0, .5, .5, 0, 0, z]
    path = out/'tongue.json'
    path.write_text(json.dumps(dict(vertices=card, parts=[dict(start=0, count=len(card)//8, texture='mcyukkuri:textures/entity/care_tongue.png')])), encoding='utf-8')
    def views(center, near): return [dict(label='玩家站在三格外看', angle=[50, 25], center=center, radius=10.5), dict(label='近看', angle=[62, 14], center=near, radius=6)]
    def carried(keys, point=(0, 1.75, -4.95)): return dict(mesh=str(path), point=list(point), sizes=keys)
    def kid(steps, turned=False, **more): return dict(model='reimu', scale=KID, offset=[0, 0, -DIST], yaw=180 if turned else 0, steps=steps, **more)
    def stool(t0, z=-DIST+1.35):   # pushed out from tick 12 to 34 of the straining clip, then lying where it fell
        grown = [.065]*3      # WastePresentation.scale of a newborn two thirds full; an upright carried prop has its size in the world
        return (dict(mesh='yukkuri_waste', point=OUTLET, upright=True, sizes=[[t0+.6, [v*.35 for v in grown]], [t0+1.7, grown]]),
                dict(mesh='yukkuri_waste', at=[0, 0, z], size=.065*.98, **{'from': t0+1.7}))
    def rear_take(name, label, question):
        a = ACTS[name]; t = a['child']['duration']; coming, lying = stool(t)
        return dict(label=label, question=question, seconds=a['parent']['duration'], props=[lying], actors=[
            dict(model=a['model'], steps=[[name+'_parent', 99]], carried=[carried(a['tongue'])] if a['tongue'] else []),
            kid([[name+'_child', t], ['ground_toilet', 2.0], ['relief_child', 9]], carried=[coming])])
    coming, lying = stool(2.5)
    old_rear = dict(label='原来', seconds=6, props=[lying], actors=[
        dict(model='reimu', steps=[['idle', .5], ['first_toilet_assist', 2.0], ['care_finish', 9]],
             care=dict(anchor=MOUTH, target=OLD_REAR, blend=[[.5, .35], [2.5, 1]], **{'from': .5, 'until': 2.5})),
        kid([['first_toilet_wait', .5], ['first_toilet_stimulated', 2.0], ['ground_toilet', 2.0], ['idle', 9]], carried=[coming])])
    def facing(name, label, question):
        a = ACTS[name]; mum, young = dict(model=a['model'], steps=[[name+'_parent', 99]]), kid([[name+'_child', 99]], turned=True)
        if a['tongue']: mum['carried'] = [carried(a['tongue'])]
        if 'mash' in a: mum['carried'] = [dict(mesh='food_mash_serving', point=[0, 1.45, -5.2], sizes=[[t, [q]*3] for t, q in a['mash']])]
        return dict(label=label, question=question, seconds=a['parent']['duration'], actors=[mum, young])
    def pick(rows, build): return [build(n, l, q) for n, l, q in rows if n in ACTS]
    old_face = dict(label='原来', seconds=6, actors=[dict(model='reimu', steps=[['idle', .5], ['nuzzle', 2.4], ['idle', 9]]), kid([['idle', 9]], turned=True)])
    old_feed = dict(label='原来', seconds=6, actors=[
        dict(model='reimu', steps=[['idle', .5], ['feed_child', 1.2], ['care_finish', 9]], carried=[dict(mesh='food_mash_serving', point=[0, 1.6, -5.2], sizes=[[0, [1]*3], [1.7, [1]*3]])],
             care=dict(anchor=MOUTH, target=[0, MOUTH[1]*KID, -DIST-MOUTH[2]*KID], blend=[[.5, .35], [1.5, 1]], **{'from': .5, 'until': 1.7})),
        kid([['idle', 1.7], ['eat', 3.6], ['idle', 9]], turned=True, carried=[dict(mesh='food_mash_serving', point=[0, 1.6, -5.2], sizes=[[1.7, [1]*3], [5.3, [.3]*3]])])])
    far, near = [0, 5, -4], [0, 2.6, -6.5]
    choose = '最左边是现在游戏里的样子。可以选一种，也可以选几种轮着用。'
    return [
        dict(id='rear', title='一、舔屁股帮孩子排便', views=views(far, near), text=[
            '亲油先看见孩子憋得左右晃，凑到它屁股后面舔；舔完退开半步陪它使劲，看见拉出来了点点头，孩子松一口气往前蹦一步，露出身后拉的那一小粒。', choose],
            takes=[old_rear, *pick((
                ('rear_long', '1A 长舔', '1A 长舔：舌头从下往上慢慢舔四下，孩子每次都被舔得翘起来。要这种吗？'),
                ('rear_quick', '1B 快舔', '1B 快舔：三阵小快舔，中间歪头从左右两边看看好了没有。要这种吗？'),
                ('rear_up', '1C 托起来舔', '1C 托起来舔：用嘴把孩子的屁股托高，让它额头着地再舔。要这种吗？'),
                ('rear_tuft', '1D 辫子扫', '1D 辫子扫：魔理沙侧过身，用辫梢往上扫孩子的屁股。要这种吗？')), rear_take)]),
        dict(id='face', title='二、擦擦脸', views=views(far, near), text=[
            '亲油低头凑近给孩子弄干净脸，再退开看看干净没有；孩子眯着眼被弄得东倒西歪，最后甩甩头、笑着蹦一下。', choose],
            takes=[old_face, *pick((
                ('face_lick', '2A 舔脸', '2A 舔脸：舌头从下往上舔四下，孩子被舔得往后仰。要这种吗？'),
                ('face_cheek', '2B 脸颊蹭', '2B 脸颊蹭：用自己的脸当毛巾左右来回擦，孩子跟着滚来滚去。要这种吗？'),
                ('face_tuft', '2C 辫子擦', '2C 辫子擦：魔理沙侧过身，用辫梢左右擦，最后在脸上点一下。要这种吗？')), facing)]),
        dict(id='feed', title='三、嘴对嘴喂食', views=views(far, near), text=[
            '亲油嘴边先露出嚼好的糊糊，孩子伸长身子要；嘴对嘴喂过去，糊糊一口口变少，亲油舔舔嘴看着它嚼，孩子吃完蹦一下。', choose],
            takes=[old_feed, *pick((
                ('feed_press', '3A 贴着喂', '3A 贴着喂：嘴一直贴着孩子，分三口推过去。要这种吗？'),
                ('feed_peck', '3B 一口一口喂', '3B 一口一口喂：像鸟喂食，低头喂一口就抬起来看看，孩子在中间蹦着要。要这种吗？'),
                ('feed_pat', '3C 喂完拍背', '3C 喂完拍背：魔理沙贴着喂完，再侧过身用辫梢拍三下，孩子吃饱蹦一下。要这种吗？')), facing)])]
