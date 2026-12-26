"""Draft: the birth as films, live and from the stalk, what the game shows today beside the new acting (user 2026-12-26 on the versions before:
「都不行 包子褶那个有漩涡花纹很丑 那个弹射更是有夸张的水波纹效果 而且凸出来有点恶心的感觉」, 「不需要看孩子的互动啊 胎生咋可能孩子生到一半眨眨眼的
胎生出生到帽子里前都是闭眼的 另外茎生的动画也可以优化」). The user on the fourth live birth (12-27):
「这完全是开个口没有挤压感」. So her soft skin bulges where the child pushes, the line of the opening is stretched to a ring by the child itself and closes with
the skin, and the child, asleep all the way, is squeezed narrow and long until it slips out at once; the acting (acting.json) tells the rest.

`<py> .../birth-board/show.py strip FILM --at 100 128 ... [--only new] [--view front]` draws moments side by side, `film FILM` the whole film, `sheet FILM` its
contact sheet; all into .local/tmp/birth-board/. Drawn frames are kept there, so an interruption loses little. Nothing here is read by the game."""
import argparse
import functools
import hashlib
import json
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts')); sys.path.insert(0, str(HERE))
import preview as P
import mother as M
import stalk as S

ASSETS, OUT, LIBRARY = ROOT/'src/main/resources/assets/mcyukkuri', M.OUT, ROOT/'standards/yukkuri-library'
ACTING = P.read(HERE/'acting.json')
PREPARATION, STRAIN, LATER, EMERGENCE, RESTING = 100, 28, 20, 64, 48       # LiveBirthGeometry
BIRTH = .185        # within what a live child may be (family.json, growth.birth.live: 0.10 to 0.19)
GRAVITY, DRAG = 1.28, .98       # the server's fall, model units a tick
# One pixel of the face's mouths on her body, and half the thickness of the line of the opening.
PIXEL, LIP = [.255, .286], [.13, .145]
# The outline and the inside of the face's open mouths (tools/face_palette.py, mouth.open_oval_wide), the soft outline of the closed ones, two greens of the floor, the green of the stalk, the line and the two
# tones of the mark she has today.
PALETTE = [[72, 53, 46], [166, 84, 72], [220, 137, 116], [128, 80, 68], [176, 190, 148], [168, 182, 141], [66, 186, 57], [137, 97, 82], [230, 185, 135], [251, 215, 166]]
smooth, keyed = S.smooth, M.keyed


# ---------------------------------------------------------------- live birth: the clock of the game
def starts(i): return PREPARATION+sum((LATER if k else STRAIN)+EMERGENCE+RESTING for k in range(i))
def born_at(i): return starts(i)+(LATER if i else STRAIN)+EMERGENCE


def course(tick, count):
    """Which child is on its way, the frame of the labour clip, how many are out; past the last birth no child and the ticks of the rest."""
    if tick >= born_at(count-1): return None, tick-born_at(count-1), count
    if tick < PREPARATION: return 0, M.CYCLE+tick, 0
    i = 0
    while tick >= starts(i+1): i += 1
    phase = tick-starts(i)
    if i: phase = phase*STRAIN/LATER if phase < LATER else phase-LATER+STRAIN
    return i, phase, i+(phase >= STRAIN+EMERGENCE)


def face_of(clip, seconds):
    face = next((f for a, b, f in clip['expression_spans'] if a <= seconds < b), clip['expression_spans'][-1][2] if clip['expression_spans'] else 'neutral')
    began = next((a for a, b, f in clip['expression_spans'] if a <= seconds < b), 0); return turning(face, (seconds-began)*20)


TURNS = P.read(ASSETS/'yukkuri_presentation/face_library.json')['animations']


def turning(face, ticks):
    """Some faces are two pictures in turn."""
    if face not in TURNS: return face
    t = TURNS[face]; left = ticks % sum(t['frame_ticks'])
    for name, n in zip(t['frames'], t['frame_ticks']):
        if left < n: return name
        left -= n
    return t['frames'][-1]


HOLD = 45       # a short face (holds.json, SHORT)


def present_face(tick, count, clip, seconds):
    """What she shows today: the faces the server asks for lie over those of the clip (LiveBirth.labourBeats)."""
    asked = [(1, 'confused_small'), (PREPARATION/2, 'surprise')]
    for i in range(count): asked += [(starts(i), 'pursed'), (starts(i)+(LATER if i else STRAIN)+36, 'pursed'), (born_at(i), 'sleepy' if i else 'closed_smile')]
    last = max((a for a in asked if a[0] <= tick), default=None)
    return last[1] if last and tick-last[0] < HOLD else face_of(clip, seconds)


def flight(start, end, ticks=None):
    """The server's way from the outlet to where the child comes to lie (BirthLaunch, Ballistic): thrown so that it lands after `ticks`, or just let
    drop and sliding on. Its places tick by tick and the moment it touches down."""
    air, slide, reach = .91, .6*.91, [e-s for s, e in zip(start, end)]
    def down(v):
        y = [0.]
        while ticks is None and (len(y) < 3 or y[-1] > reach[1]) or ticks is not None and len(y) <= ticks: y.append(y[-1]+v); v = (v-GRAVITY)*DRAG
        return y
    y = down(.16) if ticks is None else down((reach[1]-down(0)[-1])/(down(1)[-1]-down(0)[-1])); land = len(y)-1 if ticks else len(y)-2+(y[-2]-reach[1])/(y[-2]-y[-1])
    steps = [1.]; way = [0.]
    while len(way) < 60: way.append(way[-1]+steps[-1]); steps.append(steps[-1]*(air if len(way) <= land+1 else slide))
    whole = way[int(land)]+(way[int(land)+1]-way[int(land)])*(land % 1) if ticks else way[-1]
    def at(since):
        n = min(int(since), 58); x = min(whole, way[n]+(way[n+1]-way[n])*min(1, since-n))/whole; high = reach[1] if since >= land else y[n]+(y[n+1]-y[n])*(since-n)
        return [start[0]+reach[0]*x, start[1]+high, start[2]+reach[2]*x]
    return at, land


def fall(film, i, since, start, side):
    """A child that is out: over the brim into the hat, or down on the cushion and a little on. Asleep; today it wakes half a second after it lands."""
    way, land = flight(start, film['seats'][side][i], film['air'][side]); at, after = way(since), since-land
    if side != 'new':
        wake = film['wake']; seconds = max(0, after)/20
        return dict(at=at, clip='first_wake' if after >= 0 else 'idle', time=min(seconds, 2) if after >= 0 else 0, face=face_of(wake, seconds) if after >= 0 else 'sleep')
    spring = [keyed(ACTING['live']['way'][k], since) for k in ('wide', 'tall', 'deep')]; lies = laid_down(after, film['yaw'][i], (10, 0, 0), min(1, since/land)); wide, tall = lies['soft']
    return dict(at=at, **dict(lies, soft=[wide*spring[0], tall*spring[1], wide*spring[2]]))


def soft_landing(after, pitch, yaw, roll, from_turn=(0, 0, 0), q=1):
    """Flat for a moment, one small bounce, one that is hardly one, then it lies there and breathes, tipped a little to one side."""
    hop, flat = 0., 0.
    if after >= 0:
        for begin, long, high, squash in ((2, 8, 1.0, .26), (12, 5, .25, .12)):
            if begin <= after < begin+long: x = (after-begin)/long; hop = high*4*x*(1-x)
            flat += squash*max(0, 1-abs(after-begin+1)/2.2)
        flat -= .06*max(0, 1-abs(after-6)/3)
        flat += .1*max(0, 1-abs(after-18)/3)
    tip = smooth(q*.4+max(0, after)/20*.8); turn = [a+(b-a)*tip for a, b in zip(from_turn, (pitch, yaw, roll))]
    breath = .015*math.sin(2*math.pi*after/44) if after > 20 else 0
    return dict(clip='idle', time=0, face=turning('sleep', max(0, after)), soft=[1+.5*flat-.5*breath, 1-flat+breath], turn=turn, lift=hop)


def laid_down(after, yaw, leave, q):
    """Flat for a moment, one small bounce, one that is hardly one, then it lies on the floor and breathes. Its place is that of its lowest point."""
    hop, flat = 0., 0.
    if after >= 0:
        for begin, long, high, squash in ((2, 8, 1.0, .26), (12, 5, .25, .12)):
            if begin <= after < begin+long: x = (after-begin)/long; hop = high*4*x*(1-x)
            flat += squash*max(0, 1-abs(after-begin+1)/2.2)
        flat += -.06*max(0, 1-abs(after-6)/3)+.1*max(0, 1-abs(after-18)/3)
    tip = smooth(q); flat += .05*smooth((after-14)/10); breath = .015*math.sin(2*math.pi*after/44) if after > 20 else 0
    return dict(clip='idle', time=0, face=turning('sleep', max(0, after)), soft=[1+.5*flat-.5*breath, 1-flat+breath], turn=[leave[0]*(1-tip), leave[1]+(yaw-leave[1])*tip, leave[2]*(1-tip)], lift=hop, low=True)


def wobble(frame):
    """What is soft swings on a little each time something comes free: the last bits that came, together (1 is the swing of the last one)."""
    row = ACTING['live']['wobble']; return sum(much*math.exp(-(frame-at)/row['fade'])*math.sin(2*math.pi*(frame-at)/row['beat']) for at, much in row['at'] if frame > at)


def tick_of(i, frame): return starts(i)+(frame*LATER/STRAIN if i and frame < STRAIN else frame-(STRAIN-LATER if i else 0))


@functools.cache
def way_of(name, i):
    """The way of this child, worked out over the whole birth: how far the skin round the opening is pushed out, how high the opening is, and where in the
    world the middle of the child is. It is carried on by the skin and never goes back: when the skin lets go, it slides back over the child."""
    film, row = films()[name], ACTING['live']; body, way, wave = row['body'], row['way'], row['wobble']; end = way['slip']['from']; steps = [k/4 for k in range(4*92)]
    seen = measured(film, [dict(live(film, tick_of(i, f), 'new', bare=True), measure=1) for f in range(92)]); z0 = seen[0]['skin'][2]
    at = lambda f, get: get(seen[int(f)])*(1-f % 1)+get(seen[min(91, int(f)+1)])*(f % 1); own = lambda f: z0-at(f, lambda s: s['skin'][2]); high = lambda f: at(f, lambda s: s['skin'][1])
    def give(f):
        if f > 91.2: return give(91.2)*(1-smooth((f-91.2)/1.5))-wave['skin']*wobble(f)
        return smooth((f-12)/8)*max(-.3, (keyed(body['front'], f)-wave['skin']*wobble(f)-own(f))/at(f, lambda s: s['on']))
    ahead, low, most, least, out = {}, {}, -99., 99., way['out']
    for f in steps:
        if STRAIN <= f <= end:      # carried on by the skin; where the skin gives way, it stays and is that much further out
            skin = own(f)+give(f)*at(f, lambda s: s['on']); out = max(out, most-skin); most, least = skin+out, min(least, high(f))
        ahead[f], low[f] = most, least
    def middle(f):
        q = math.floor(f*4)/4; a, b = ahead[q], ahead.get(q+.25, ahead[q]); return z0-(a+(b-a)*(f-q)*4)-way['slip']['far']*max(0, (f-end)/(M.BORN-end))**way['slip']['power']
    def mouth(f):
        if f <= STRAIN: return keyed(way['y'], f)
        g = min(f, 91.75); q = math.floor(g*4)/4; y = keyed(way['y'], g)+(low[q]-high(g))/at(g, lambda s: s['up']); return y if f < M.BORN else y+(keyed(way['y'], f)-y)*smooth((f-M.BORN)/6)
    return give, mouth, middle


def live(film, tick, side, bare=False):
    """One moment of a live birth: as it is (`old`), with its opening and the face after it put right (`fixed`), or the new one; `bare`: only she, her skin not yet pushed."""
    kids, new = film['kids'], side == 'new'; count = len(kids); nxt, frame, out = course(tick, count); row = ACTING['live']; f = dict(children=[], tubes=[])
    clip = 'postpartum' if nxt is None else 'labor'; seconds = frame/20; data = (film['clips'] if new else film['today'])[clip]
    if nxt is None: belly = P.LEFT*max(0, 1-frame/160)+(1-P.TAKEN-P.LEFT)*(1-.55*smooth((frame-6)/20)-.45*smooth((frame-30)/20)); press = 0
    else:
        under = STRAIN < frame <= STRAIN+EMERGENCE and nxt == out; q = frame-STRAIN; progress = (.42*smooth(q/24) if q <= 36 else .42+.58*smooth((q-36)/28)) if under else 0
        belly = 1-P.TAKEN*out/count; press = P.contraction(seconds); belly *= 1-P.TAKEN/count/(1-P.TAKEN*out/count)*smooth((progress-.42)/.58)
    her = dict(name='mother', id='reimu', clip=('new:' if new else '')+clip, time=round(seconds, 4), belly=[round(belly, 4), round(press, 4)])
    her['face'] = face_of(data, seconds) if new else present_face(tick, count, data, seconds)
    if side == 'fixed' and (frame < 88 if nxt is None else M.BORN <= frame < M.CYCLE): her['face'] = 'birth_worn'
    if new:
        cycle = frame if nxt is not None else M.BORN+min(frame, M.CYCLE-M.BORN-.01); work, way = row['body'], row['way']; i = min(count-1, nxt if nxt is not None and nxt == out else out-1)
        own = 0 <= cycle < 100 and i >= 0 and not (tick < PREPARATION); give, mouth, middle = way_of(film['name'], i) if own and not bare else (lambda f: keyed(work['give'], f), lambda f: keyed(way['y'], f), None)
        f['birth'] = dict({k: round(keyed(work[k], cycle), 4) for k in ('draw', 'low')}, give=0 if bare else round(give(cycle), 4), shut=0 if out == count and cycle > 95 else round(keyed(work['shut'], cycle), 4), y=round(mouth(cycle), 4))
        if not bare and nxt is not None and nxt == out and STRAIN < frame < M.BORN:
            at = lambda key: keyed(way[key], frame); swing = row['wobble']['child']*wobble(frame)
            f['coming'] = dict(name=f'kid{nxt}', id=kids[nxt], scale=BIRTH, middle=6.1*BIRTH, crown=9.9*BIRTH, swell=.85, broad=round(at('broad')*(1+swing), 4), high=round(at('high')*(1-swing), 4), clip='idle', time=0, face=turning('sleep', tick),
                               ahead=round(middle(frame)+.035*at('shiver')*math.sin(2*math.pi*8*frame/20), 4), bend=round(at('bend'), 4), sx=round(at('sx'), 4), sy=round(at('sy'), 4), long=round(at('long')*(1-.5*swing), 4), turn=[0, 0, round(at('roll'), 4)], free=round(at('free'), 4))
    else:
        close = smooth((belly/(1-P.TAKEN)-.87)/.11) if nxt is None else smooth(tick/5)
        if close > 0: her['birth'] = dict(child=kids[min(count-1, nxt if nxt is not None else count-1)], scale=BIRTH, progress=round(progress, 5) if nxt is not None else 0, extension=round(close, 4))
        # Today the child is through when 81 of the frames are gone; the opening then draws together.
        if side == 'fixed' and close > 0 and nxt == out and STRAIN < frame < 88: f['seam'] = dict(after=round(1-smooth((frame-80.5)/4), 4) if frame > 80.5 else 0)
    f['actors'] = [her, *[{**h, 'time': round(film['helper'](tick, count), 4), 'face': face_of(film['hold'], film['helper'](tick, count))} for h in film['others']]]
    if bare: return f
    for i in range(count):
        since = tick-born_at(i)
        if since < 0: continue
        c = fall(film, i, since, born_from(film['name'], i) if new else film['start'][i], side); c['at'] = [c['at'][0], c['at'][1]+c.pop('lift', 0), c['at'][2]]
        f['children'].append(dict(name=f'kid{i}', id=kids[i], scale=BIRTH, middle=4.8*BIRTH, **c))
    return f


@functools.cache
def born_from(name, i):
    """Where the child is at the moment it is born: its middle, and its lowest point."""
    film = films()[name]; got = measured(film, [dict(live(film, tick_of(i, M.BORN)-1e-3, 'new'), children=[], measure=1)])[0]
    return [0, round(got['lowest'], 3), round(got['middle'][2], 3)]


# ---------------------------------------------------------------- birth from the stalk
def stem(film, tick, side):
    """One moment of a birth from the stalk; tick 0 is the first release."""
    new = side == 'new'
    s, count = film['stalk'], len(film['kids']); apart = s.a['apart'] if new else 8; f = dict(children=[]); landed = []
    f['actors'] = [dict(name='mother', id='reimu', clip='idle', time=round((tick-film['ticks'][0])/20 % 2, 4), face='closed_smile' if 0 <= tick < 8*(count-1)+100 and not new or new and 0 <= tick < apart*(count-1)+100 else 'neutral', yaw=0, at=[0, 0, 0]),
                   *[{**h, 'time': round(((tick-film['ticks'][0])/20) % 2.4, 4), 'face': face_of(film['hold'], ((tick-film['ticks'][0])/20) % 2.4)} for h in film['others']]]
    for i, kid in enumerate(film['kids']):
        gone = i*apart; before = s.at(gone-1e-3, new, 1e9)[1]; hung = next(h for h in before if h['i'] == i); feet = hung['head']-hung['anchor']; end = film['seats'][i]
        steps = 0; y, v = feet[1], .24; path = [y]
        while y > end[1]: y -= v; v = (v+GRAVITY)*DRAG; path.append(y); steps += 1
        ticks = steps-1+(path[-2]-end[1])/(path[-2]-path[-1]); landed.append(gone+ticks); since = tick-gone
        if since < 0: continue
        at = lambda k: feet[k]+(end[k]-feet[k])*min(1, since/ticks); after = since-ticks; n = int(since)
        height = end[1] if after >= 0 else path[n]+(path[n+1]-path[n])*(since-n); c = dict(at=[at(0), height, at(2)])
        if new: c.update(soft_landing(after, *film['tilt'][i], from_turn=[hung['turn'][0], 0, hung['turn'][1]], q=min(1, since/ticks))); c['at'][1] += c.pop('lift')
        else: seconds = max(0, after)/20; c.update(clip='first_wake' if after >= 0 else 'idle', time=min(seconds, 2) if after >= 0 else 0, face=face_of(film['wake'], seconds) if after >= 0 else 'sleep')
        f['children'].append(dict(name=f'kid{i}', id=kid, scale=film['sizes'][i], middle=4.8*film['sizes'][i], **c))
    # Today the stalk is gone the moment the last one has landed; the new one is still there when it has swung out.
    f['tubes'], hanging = s.at(tick, new, 1e9 if new else max(landed))
    for h in hanging:
        full = 1+.05*h['heavy']; middle = 4.8*h['size']; at = h['head']-h['anchor']
        f['children'].append(dict(name=f"kid{h['i']}", id=film['kids'][h['i']], scale=film['sizes'][h['i']], middle=0, clip='idle', time=0, face='sleep', hang=1, soft=[h['size']/film['sizes'][h['i']]*(1-.02*h['heavy']), h['size']/film['sizes'][h['i']]*full],
                                  turn=[h['turn'][0], 0, h['turn'][1]], at=hung_at(h, full)))
    return f


def hung_at(h, full):
    """Feet of a fruit whose crown stays at the end of its twig when it is turned about its feet."""
    x, y, z = h['anchor'][0], h['anchor'][1]*full, h['anchor'][2]; pitch, roll = (math.radians(a) for a in h['turn'])
    x, y = x*math.cos(roll)-y*math.sin(roll), x*math.sin(roll)+y*math.cos(roll); y, z = y*math.cos(pitch)+z*math.sin(pitch), -y*math.sin(pitch)+z*math.cos(pitch)
    return [float(h['head'][0]-x), float(h['head'][1]-y), float(h['head'][2]-z)]


# ---------------------------------------------------------------- the films
SIZE, FPS, GAP, BAR = [720, 520], 30, 6, 36


def look(name, az, el, *boxes):
    """A view that just holds these boxes [low corner, high corner] (runtime/render.js, orthographicBasis)."""
    a, e = math.radians(az), math.radians(el); right, up = (-math.cos(a), 0, -math.sin(a)), (-math.sin(a)*math.sin(e), math.cos(e), math.cos(a)*math.sin(e))
    corners = [[box[k >> n & 1][n] for n in range(3)] for box in boxes for k in range(8)]; across, high = ([sum(p*q for p, q in zip(c, v)) for c in corners] for v in (right, up))
    x, y = (min(across)+max(across))/2, (min(high)+max(high))/2; radius = max((max(high)-min(high))/2, (max(across)-min(across))/2*SIZE[1]/SIZE[0])
    return dict(name=name, az=az, el=el, center=[round(right[k]*x+up[k]*y, 3) for k in range(3)], radius=round(radius*1.03, 3))


def hold_time(tick, count):
    """The helper's clip on the clock of the labour (LiveBirthGeometry.hatAnimationTick), then on by itself."""
    nxt, frame, _ = course(tick, count)
    if nxt is None: frame = M.BORN+min(frame, M.CYCLE-M.BORN-.01)
    elif frame >= M.CYCLE: frame = M.BORN+(frame-M.CYCLE)*RESTING/PREPARATION
    return (frame*36/M.BORN if frame <= M.BORN else 36+(frame-M.BORN)*12/RESTING)/20


HAT, FLAT = 'marisa_hat_turned', .2935
# What a view has to hold: her face and front, the hat across before her or along under the stalk, the fruit.
HER, CAP, LONG, FRUIT, WHOLE = [[-8.5, 0, -8], [8.5, 11.5, -5]], [[-9.5, 1, -32], [9.5, 3.2, -19]], [[-6, 0, -23], [6, 3.2, -5]], [[-3, 12, -17], [2, 20.5, -4]], [[-9, 0, -8], [9, 12, 4]]
LOW, NEAR = [[-3, 8, -14], [2, 17, -4]], [[-8.6, 0, -9], [8.6, 9.6, -6]]
# Close to the opening, a little from the side; when the child is out this picture draws back to where it lands.
CLOSE = look('near', -40, 20, [[-4.6, 0, -14], [4.6, 9, -4]])
def helper(x, z, yaw): return dict(name='helper', id='marisa', clip='hat_hold', at=[x, 0, z], yaw=yaw, bareheaded=True)


@functools.cache
def films():
    hold, wake = P.resolved_clip(ROOT, 'marisa', 'hat_hold'), P.resolved_clip(ROOT, 'marisa', 'first_wake')
    today = {name: P.resolved_clip(ROOT, 'reimu', name) for name in ('labor', 'postpartum')}
    base = dict(moment=live, sides=dict(old='现在的', fixed='现在的，改过', new='新的，改过'), clips=M.clips('reimu', ACTING['live']['mother']), today=today, hold=hold, wake=wake, helper=hold_time, others=[])
    grown = dict(moment=stem, sides=dict(old='现在的', new='新的'), hold=hold, wake=wake, others=[])
    side = lambda name: dict(id=HAT, at=[0, 3.2, -25.5], scale=[1, FLAT, 1], turn=[0, -90, 0]) if name == 'across' else dict(id=HAT, at=[0, 3.2, -13.3], scale=[1, FLAT, 1], turn=[0, 0, 0])
    nest = lambda z, yaw: dict(id='large_yukkuri_nest', at=[0, -1.75, z], scale=[1, 1, 1], turn=[0, yaw, 0])
    table = {
        # The hat lies where the game puts it before the outlet, the helper beside its end with her braid on the brim (hat_vessel.json, helper).
        'live-hat': dict(base, ticks=[96, 262], kids=['reimu'], others=[helper(14, -13, 105)], props=[side('across')], ground=0,
                         start=[[0, 2.13, -10.57]], seats=dict.fromkeys(('old', 'fixed', 'new'), [[0, 1.14, -24.9]]), air=dict(old=5, fixed=5, new=4), yaw=[0],
                         near=[CLOSE, look('above', -40, 38, WHOLE, CAP)], views=[look('near', -40, 20, NEAR, [[-5, 1, -29], [5, 3.2, -20]]), look('above', -40, 38, WHOLE, CAP)]),
        # She lies in the big nest, nobody helps.
        'live-nest': dict(base, ticks=[96, 262], kids=['marisa'], props=[nest(-12.5, 0)], ground=-1.75,
                          start=[[0, 1.23, -10.72]], seats=dict(old=[[2.3, 0, -16.2]], fixed=[[2.3, 0, -16.2]], new=[[2.3, 0, -17]]), air=dict(old=None, fixed=None, new=None), yaw=[10],
                          near=[dict(CLOSE, el=30), look('above', -40, 38, WHOLE, [[-7, 0, -21], [7, 2, -12]])], views=[look('near', -40, 30, NEAR, [[-4, 0, -21], [5, 2, -14]]), look('above', -40, 38, WHOLE, [[-7, 0, -21], [7, 2, -12]])]),
        # The hat lies along under the stalk and she helps from its far end.
        'stem-hat': dict(grown, ticks=[-84, 92], kids=['marisa', 'reimu', 'marisa'], sizes=[.145, .152, .138], others=[helper(12.49, -26, 195)], props=[side('along')], ground=0,
                         seats=[[-1.7, 1.14, -15.9], [-1.2, 1.14, -12.7], [-1.9, 1.79, -9.4]], tilt=[[0, 8, 10], [0, -10, -9], [0, 5, 7]],
                         views=[look('front', -26, 16, HER, FRUIT, LONG), look('above', -58, 32, HER, FRUIT, LONG)]),
        'stem-nest': dict(grown, ticks=[-84, 76], kids=['reimu', 'marisa'], sizes=[.15, .142], props=[nest(-9.5, 45)], ground=-1.75,
                          seats=[[-2.4, 0, -12.8], [-1.0, 0, -8.9]], tilt=[[0, 10, -10], [0, -8, 9]],
                          views=[look('front', -26, 29, HER, LOW, [[-6, 0, -17], [6, 1, -5]]), look('above', -58, 32, HER, LOW, [[-6, 0, -17], [6, 1, -5]])]),
    }
    for name, film in table.items():
        film['name'] = name
        if film['moment'] is stem: film['stalk'] = S.Stalk('reimu', film['kids'], film['sizes'], ACTING['stem'])
    return table


DRAFTS = {p.stem: P.read(p) for p in sorted((HERE/'faces').glob('*.json'))}


@functools.cache
def drafted(ident, face):
    """A face of this draft on this model: its picture and the places of its parts (runtime_face_library.compose_preset)."""
    from runtime_face_library import compose_preset
    row = P.read(LIBRARY/'expressions/runtime.json')['models'][ident]; common = {e['name']: e for e in P.read(LIBRARY/'components/common/face.json')['elements']}
    model = P.read(ASSETS/f'yukkuri/{ident}.json'); drawn, places = compose_preset(model, DRAFTS[face], ROOT/row['neutral_source'], common, library=LIBRARY)
    whole = Image.open(ASSETS/f'textures/entity/{ident}/neutral.png').convert('RGBA')       # the face goes on the model's own finished picture
    for p in model['parts']:
        if not p['name'].startswith('face_'): continue
        front = [v for k in range(p['start'], p['start']+p['count']) if (v := model['vertices'][k*8:k*8+8])[7] < -.5]; box = [round(f(v[c] for v in front)*whole.width) for f, c in ((min, 3), (min, 4), (max, 3), (max, 4))]
        whole.paste(drawn.crop(box), box[:2])
    return whole, places


def pictures(film):
    """Everything drawn on: name -> (picture, first tile, width of a tile), and the props with the names of their pictures."""
    who = {'reimu', 'marisa'}; images = {}
    for ident in who:
        for face in sorted(film['faces'] & DRAFTS.keys()): images[f'{ident}/{face}'] = (drafted(ident, face)[0], [0, 0])
        for path in sorted((ASSETS/f'textures/entity/{ident}').glob('*.png')):
            if path.stem in film['faces']: images[f'{ident}/{path.stem}'] = (Image.open(path).convert('RGBA'), [0, 0])
    belly = Image.open(ASSETS/'textures/entity/belly.png').convert('RGBA'); images['belly'] = (belly, [0, 0]); bare = belly.copy(); props = []
    for x in range(bare.width):     # without the mark in its middle, where the opening is drawn
        for y in range(bare.height):
            if bare.getpixel((x, y))[0] < 200: bare.putpixel((x, y), (0, 0, 0, 0))
    images['belly:open'] = (bare, [0, 0])
    for p in film['props']:
        _, textures = P.actor(None, p['id'], None, [0, 0, 0]); slots = []
        for k, (path, tint, start, extent) in enumerate(textures):
            image = Image.open(path).convert('RGBA'); image = image.resize((max(image.size),)*2, Image.NEAREST); tiled = Image.new('RGBA', (image.width*extent[0], image.height*extent[1]))
            for a in range(extent[0]):
                for b in range(extent[1]): tiled.paste(image, (a*image.width, b*image.height))
            if tint: tiled = Image.merge('RGBA', [c.point(lambda v, t=t: round(v*t/255)) for c, t in zip(tiled.split()[:3], tint)]+[tiled.split()[3]])
            name = next((n for n, (im, st, *_) in images.items() if n.startswith('prop:') and im.size == tiled.size and st == start and im.tobytes() == tiled.tobytes()), f"prop:{p['id']}:{k}")
            images[name] = (tiled, start, image.width); slots.append(name)
        props.append(dict(p, slots=slots))
    return images, props


def measured(film, frames):
    """What the renderer finds for these moments without drawing them, kept on disk."""
    folder = OUT/'measured'; folder.mkdir(parents=True, exist_ok=True); path = folder/(hashlib.sha256((HERE/'show.cjs').read_bytes()+json.dumps([frames, film['clips'], LIP], sort_keys=True).encode()).hexdigest()[:24]+'.json')
    if not path.is_file():
        with tempfile.TemporaryDirectory(dir=OUT) as work:
            P.write_json(Path(work)/'job.json', dict(root=str(ROOT), work=work, measure=True, pixel=PIXEL, lip=LIP, clips={'reimu': {f'new:{k}': v for k, v in film['clips'].items()}}, frames=frames))
            subprocess.run([os.environ.get('NODE', 'node'), str(HERE/'show.cjs'), str(Path(work)/'job.json')], check=True); path.write_bytes((Path(work)/'measured.json').read_bytes())
    return P.read(path)


def draw(film, wanted, size, looks):
    """(side, tick, view) -> picture, kept on disk by what is in it."""
    frames = {(side, t): film['moment'](film, t, side) for side, t in wanted}
    if 'near' in film:
        for (_, t), f in frames.items():
            q = smooth((t-190)/6); f['camera'] = {near['name']: dict(center=[round(a+(b-a)*q, 3) for a, b in zip(near['center'], far['center'])], radius=round(near['radius']+(far['radius']-near['radius'])*q, 3)) for near, far in zip(film['near'], film['views'])}
    film['faces'] = {a['face'] for f in frames.values() for a in [*f['actors'], *f['children'], *([f['coming']] if 'coming' in f else [])]} | {'sleep'}
    source = hashlib.sha256((HERE/'show.cjs').read_bytes()+b''.join(drafted(i, f)[0].tobytes() for i in ('reimu', 'marisa') for f in sorted(film['faces'] & DRAFTS.keys()))+json.dumps([film['props'], film['ground'], size, film.get('clips'), PALETTE, PIXEL, LIP], sort_keys=True).encode()).hexdigest()
    folder = OUT/'frames'; folder.mkdir(parents=True, exist_ok=True)
    name = lambda key, v: folder/(hashlib.sha256((source+json.dumps([frames[key], v], sort_keys=True)).encode()).hexdigest()[:24]+'.png')
    missing = [k for k in frames if not all(name(k, v).is_file() for v in looks)]
    if missing:
        images, props = pictures(film); side = max(max(i[0].size) for i in images.values()); columns = math.ceil(math.sqrt(len(images))); sheet = Image.new('RGBA', (side*columns,)*2); slots = {}
        for n, (key, (image, start, *tile)) in enumerate(images.items()):
            x, y = n % columns*side, n//columns*side; sheet.paste(image, (x, y)); slots[key] = dict(x=x, y=y, size=tile[0] if tile else image.width, low=start)
        with tempfile.TemporaryDirectory(dir=OUT) as work:
            work = Path(work); (work/'t.rgba').write_bytes(sheet.tobytes())
            for begin in range(0, len(missing), 90):
                part = missing[begin:begin+90]
                P.write_json(work/'job.json', dict(root=str(ROOT), work=str(work), texture=str(work/'t.rgba'), textureSize=sheet.width, slots=slots, width=size[0], height=size[1], views=looks, palette=PALETTE, pixel=PIXEL, lip=LIP,
                                                   ground=film['ground'], props=props, faces={ident: {face: drafted(ident, face)[1] for face in film['faces'] & DRAFTS.keys()} for ident in ('reimu', 'marisa')}, clips={'reimu': {f'new:{k}': v for k, v in film.get('clips', {}).items()}}, frames=[frames[k] for k in part]))
                subprocess.run([os.environ.get('NODE', 'node'), str(HERE/'show.cjs'), str(work/'job.json')], check=True)
                for i, k in enumerate(part):
                    for v in looks:
                        image = Image.frombytes('RGBA', tuple(size), (work/f"{i}-{v['name']}.rgba").read_bytes()); flat = Image.new('RGB', size, P.REVIEW_BG); flat.paste(image, (0, 0), image); flat.save(name(k, v), compress_level=1)
                print(f'drawn {begin+len(part)} of {len(missing)}', flush=True)
    return {(*k, v['name']): Image.open(name(k, v)) for k in frames for v in looks}


def face_picture(path):
    """The face after a birth as a still: the two she has today, and the touched-up ones of this draft."""
    shown = [('closed_smile', '现在：先是这张'), ('sleepy', '现在：接着这张'), ('birth_worn', '改过的 1（动画里用的）'), ('birth_worn_glad', '改过的 2')]; film = dict(films()['live-hat'], props=[]); film.pop('near'); size, view = [480, 380], dict(name='front', az=0, el=8, center=[0, 5, 0], radius=6)
    film['moment'] = lambda _, k, who: dict(children=[], tubes=[], actors=[dict(name='still-'+who, id=who, clip='idle', time=0, face=shown[k][0])]); drawn = draw(film, [(who, k) for who in ('reimu', 'marisa') for k in range(4)], size, [view])
    sheet = Image.new('RGB', (4*(size[0]+GAP)-GAP, 2*(size[1]+GAP)-GAP+BAR), '#fff'); pen = ImageDraw.Draw(sheet)
    for k, (_, text) in enumerate(shown):
        pen.text((k*(size[0]+GAP)+10, 4), text, font=P.font(24), fill='#222')
        for n, who in enumerate(('reimu', 'marisa')): sheet.paste(drawn[who, k, 'front'], (k*(size[0]+GAP), BAR+n*(size[1]+GAP)))
    sheet.save(path); print(path, sheet.size); return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); sub = ap.add_subparsers(dest='do', required=True)
    for name in ('strip', 'film', 'sheet'):
        p = sub.add_parser(name); p.add_argument('film'); p.add_argument('--size', type=int, nargs=2)
        if name == 'strip': p.add_argument('--at', type=float, nargs='+'); p.add_argument('--only', choices=['old', 'fixed', 'new']); p.add_argument('--view'); p.add_argument('--columns', type=int); p.add_argument('--near', type=float, nargs=4, help='center and radius of the picture'); p.add_argument('--out', default='strip')
        if name == 'sheet': p.add_argument('--moments', type=int, default=24); p.add_argument('--cell', type=int, default=480); p.add_argument('--columns', type=int, default=6)
    sub.add_parser('faces'); args = ap.parse_args()
    if args.do == 'faces': return face_picture(OUT/'faces.png')
    film = films()[args.film]; size = args.size or film.get('size', SIZE)
    if args.do == 'strip':
        looks = [v for v in film['views'] if not args.view or v['name'] == args.view]
        if args.near: looks = [dict(v, center=args.near[:3], radius=args.near[3]) for v in looks]
        sides = [s for s in film['sides'] if args.only in (None, s)]; drawn = draw(film, [(s, t) for s in sides for t in args.at], size, looks)
        cells = [(s, v['name'], t) for s in sides for v in looks for t in args.at]; columns = args.columns or len(args.at); w, h = size
        sheet = Image.new('RGB', (w*columns, h*math.ceil(len(cells)/columns))); pen = ImageDraw.Draw(sheet)
        for n, (s, v, t) in enumerate(cells): x, y = n % columns*w, n//columns*h; sheet.paste(drawn[s, t, v], (x, y)); pen.text((x+6, y+4), f'{s} {t:g}', font=P.font(18), fill='#222')
        sheet.save(OUT/f'{args.out}.png'); print(OUT/f'{args.out}.png', sheet.size)
        return 0
    first, last = film['ticks']; n = round((last-first)*FPS/20); ticks = [round(first+k*20/FPS, 3) for k in range(n+1)]
    if args.do == 'sheet': ticks = ticks[::max(1, len(ticks)//args.moments)]
    drawn = draw(film, [(s, t) for t in ticks for s in film['sides']], size, film['views']); w, h = size
    def page(t):
        sheet = Image.new('RGB', (len(film['sides'])*(w+GAP)-GAP, len(film['views'])*(h+GAP)-GAP+BAR), '#fff'); pen = ImageDraw.Draw(sheet)
        for c, (side, text) in enumerate(film['sides'].items()):
            pen.text((c*(w+GAP)+10, 4), text, font=P.font(24), fill='#222')
            for k, v in enumerate(film['views']): sheet.paste(drawn[side, t, v['name']], (c*(w+GAP), BAR+k*(h+GAP)))
        return sheet
    if args.do == 'film':
        frames = [page(t) for t in ticks]; frames += frames[-1:]*FPS; P.encode_video(frames, OUT/f'{args.film}.mp4', FPS); print(OUT/f'{args.film}.mp4', len(frames)); return 0
    cells = [page(t) for t in ticks]; small = [c.resize((c.width*args.cell//c.width, c.height*args.cell//c.width), Image.LANCZOS) for c in cells]; cw, ch = small[0].size; columns = args.columns
    sheet = Image.new('RGB', (columns*(cw+6), math.ceil(len(small)/columns)*(ch+22)), '#fff'); pen = ImageDraw.Draw(sheet)
    for n, (t, c) in enumerate(zip(ticks, small)): x, y = n % columns*(cw+6), n//columns*(ch+22); pen.text((x+4, y+2), f'{t:g}', font=P.font(14), fill='#a00'); sheet.paste(c, (x, y+20))
    sheet.save(OUT/f'{args.film}-sheet.png'); print(OUT/f'{args.film}-sheet.png', sheet.size)
    return 0


if __name__ == '__main__':
    sys.exit(main())
