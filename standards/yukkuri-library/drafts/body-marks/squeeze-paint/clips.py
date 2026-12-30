"""Three ways a squeezed body can gush, as short looping clips: 1 bits, 2 paste, 3 strand. Run: <py> clips.py <folder> [way ...] [--stills t,t]

Everything leaves the drawn mouth of the squeezed body, moves under gravity in blocks and ticks as in the game, and stays where it lands."""
import argparse
import json
import math
from pathlib import Path
import random
import subprocess
import tempfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from author import palettes
from draw import Body, CRACK_TEXEL, FILLING, LIFT, MOUTH_TEXEL, NODE, ROOT, corners, cracks, picture

FPS, SECONDS = 30, 4.0
SCALE, UP = .55, 13.0             # half-grown, held with her underside 13/16 block above the ground
OPEN, SLACK = 1.05, 2.05          # seconds: the mouth is forced open; it hangs slack
PULSES = (1.05, 1.36, 1.66)       # three heaves
G = .04*16                        # vanilla particle gravity, model units per tick squared
TONES = 'kdblgshvw'


def ease(a, b, t):
    q = min(1, max(0, (t-a)/(b-a)))
    return q*q*(3-2*q)


def heave(t):
    return sum(math.exp(-((t-p-.07)/.09)**2) for p in PULSES)


class Held:
    """The squeezed half-grown Reimu at one time of the clip, and places on her mouth."""
    def __init__(self, stain_from):
        self.body, self.stain_from = Body('reimu'), stain_from

    def at(self, t, way):
        cheek = ease(.3, .95, t)
        if t > OPEN:
            left = 1-ease(OPEN, OPEN+.18, t) if way != 2 else 1-sum(ease(p, p+.16, t) for p in PULSES)/3
            if way == 3:
                left = 1-ease(OPEN, OPEN+.7, t)
            cheek = min(cheek, left)
        face = 'squeezed_frown' if t < .3 else 'mouth_full_worried' if t < OPEN else 'squeezed_sob' if t < SLACK else 'teary_frown'
        tremble = ease(.35, .95, t)*(t < OPEN)
        beat = heave(t) if way != 3 else .5*heave(t)
        pressure = .92+.03*math.sin(t*9)+.05*tremble*math.sin(t*55)-.07*beat-.05*ease(SLACK, SLACK+.4, t)
        pitch = math.radians(-7*beat+2.2*ease(SLACK, SLACK+.4, t)*math.sin((t-SLACK)*5))
        roll = math.radians(1.6*math.sin(t*7.3)*(1-.6*ease(SLACK, SLACK+.4, t))+1.1*tremble*math.sin(t*48))
        rows = cracks(self.body, 'CLAMP', 1, (1, 1, 0))
        rows += self.stain(t)
        mouth = self.pool(1)
        fill = ease(OPEN-.02, OPEN+.12, t)*(1-ease(SLACK-.15, SLACK+.1, t))
        if face == 'squeezed_sob' and fill > .1:
            rows.append(self.pool(fill))
        shown = len(rows)
        parts, inks = self.body.draw(face=face, scale=SCALE, squeeze=dict(mode='CLAMP', pressure=pressure), cheek=cheek, ink=[*rows, mouth, self.chin(24)])
        turn = (np.array([[1, 0, 0], [0, math.cos(pitch), -math.sin(pitch)], [0, math.sin(pitch), math.cos(pitch)]])
                @ np.array([[math.cos(roll), -math.sin(roll), 0], [math.sin(roll), math.cos(roll), 0], [0, 0, 1]]))
        middle = np.array([0, 4.8*SCALE, 0])
        def place(v):
            v = v.copy()
            v[:, :3] = (v[:, :3]-middle)@turn.T+middle+(0, UP, 0)
            v[:, 5:8] = v[:, 5:8]@turn.T
            return v
        atlas = ROOT/f'src/main/resources/assets/mcyukkuri/textures/entity/reimu/{face}.png'
        solid = [(place(v), atlas) for v in parts.values()]+[(place(v), row['picture']) for v, row in zip(inks[:shown], rows)]
        laid, run = place(inks[-2]), place(inks[-1])
        return solid, lambda x, y: spot(laid, x, y), lambda y: spot(run, .5, y), turn@np.array([0, 0, -1.])

    def pool(self, fill):
        return dict(at=[0, 1.62], radius=[14*MOUTH_TEXEL[0]/2, 9*MOUTH_TEXEL[1]/2], lift=LIFT, picture=cut('pool', fill, bottom=True))

    def chin(self, rows):
        """The chosen run over the chin, laid from its top down as far as it has come."""
        (lx, ly), _ = corners(self.body, 'teary_frown')
        w, h = MOUTH_TEXEL
        x, middle = lx+w*.5, ly-h*8.5
        top = middle+12*h
        return dict(at=[x, top-rows*h/2], radius=[8*w/2, rows*h/2], lift=LIFT, picture=cut('chin', rows/24))

    def stain(self, t):
        rows = round(24*ease(self.stain_from, self.stain_from+1.1, t))
        if rows < 2:
            return []
        _, (rx, ry) = corners(self.body, 'teary_frown')
        w, h = MOUTH_TEXEL
        return [self.chin(rows), dict(at=[rx-w*1.2, ry-h*.2], radius=[7*w/2, 6*h/2], lift=LIFT, picture=picture('reimu', 'mouth_right'))]


WORK = None


def cut(name, share, bottom=False):
    """A picture shown only from its top as far as `share`, or (pool) risen from its lower edge."""
    with Image.open(picture('reimu', name)) as im:
        rows = max(1, round(im.height*share))
        out = WORK/f'{name}-{rows}-{bottom}.png'
        if not out.exists():
            if bottom:
                full = Image.new('RGBA', im.size); full.paste(im.crop((0, im.height-rows, im.width, im.height)), (0, im.height-rows)); full.save(out)
            else:
                im.crop((0, 0, im.width, rows)).save(out)
        return out


def spot(ink, u, v):
    """The point of the posed skin under one place of a laid picture."""
    a, b, c = ink[0::3], ink[1::3], ink[2::3]
    e, f, g = b[:, 3:5]-a[:, 3:5], c[:, 3:5]-a[:, 3:5], np.array([u, v])-a[:, 3:5]
    det = e[:, 0]*f[:, 1]-e[:, 1]*f[:, 0]
    det = np.where(abs(det) < 1e-12, 1e-12, det)
    p, q = (g[:, 0]*f[:, 1]-g[:, 1]*f[:, 0])/det, (e[:, 0]*g[:, 1]-e[:, 1]*g[:, 0])/det
    i = np.argmin(np.maximum(0, np.maximum(np.maximum(-p, -q), p+q-1)))
    return a[i, :3]+p[i]*(b[i, :3]-a[i, :3])+q[i]*(c[i, :3]-a[i, :3])


# ---- solids in the tones of the filling

def tone_uv(tone):
    return (TONES.index(tone)+.5)/len(TONES), .5


SUN = np.array([-.35, .8, -.48])


def solid(points, faces, rng=None, bias=0):
    """Triangles in flat tones: lit from above and the front, as the props are painted; `rng` adds bits of bean."""
    p = np.asarray(points)
    out = []
    for i, face in enumerate(faces):
        a, b, c = p[list(face)]
        n = np.cross(b-a, c-a); length = np.linalg.norm(n)
        if length < 1e-9:
            continue
        n /= length
        lit = n@SUN+bias
        tone = 'g' if lit > .975 else 'l' if lit > .3 else 'b' if lit > -.25 else 'd'
        if rng is not None and tone != 'g' and rng[i % len(rng)] < .12:
            tone = 'd' if tone == 'b' else 'b'
        for q in (a, b, c):
            out.append([*q, *tone_uv(tone), *n])
    return np.array(out).reshape(-1, 8)


def ball(detail=2):
    t = (1+5**.5)/2
    v = [(-1, t, 0), (1, t, 0), (-1, -t, 0), (1, -t, 0), (0, -1, t), (0, 1, t), (0, -1, -t), (0, 1, -t), (t, 0, -1), (t, 0, 1), (-t, 0, -1), (-t, 0, 1)]
    f = [(0, 11, 5), (0, 5, 1), (0, 1, 7), (0, 7, 10), (0, 10, 11), (1, 5, 9), (5, 11, 4), (11, 10, 2), (10, 7, 6), (7, 1, 8),
         (3, 9, 4), (3, 4, 2), (3, 2, 6), (3, 6, 8), (3, 8, 9), (4, 9, 5), (2, 4, 11), (6, 2, 10), (8, 6, 7), (9, 8, 1)]
    v = [np.array(p)/np.linalg.norm(p) for p in v]
    for _ in range(detail):
        seen, nf = {}, []
        def mid(a, b):
            key = (min(a, b), max(a, b))
            if key not in seen:
                m = v[a]+v[b]; v.append(m/np.linalg.norm(m)); seen[key] = len(v)-1
            return seen[key]
        for a, b, c in f:
            x, y, z = mid(a, b), mid(b, c), mid(c, a)
            nf += [(a, x, z), (b, y, x), (c, z, y), (x, y, z)]
        f = nf
    return np.array(v), f


BALL = ball(2)


def lumpy(seed):
    """A soft irregular lump of radius about one, with folds as squeezed paste has."""
    rng = random.Random(seed)
    v = BALL[0].copy()
    bumps = [(np.array([rng.gauss(0, 1) for _ in range(3)]), rng.uniform(.25, .55), rng.uniform(4, 9)) for _ in range(8)]
    r = np.ones(len(v))
    for d, high, sharp in bumps:
        d = d/np.linalg.norm(d); r += high*np.exp(sharp*(v@d-1))
    r /= r.mean()
    return v*r[:, None]*(1+.05*np.sin(v[:, 1:2]*9+rng.uniform(0, 6)))


def tube(path, radii, sides=12):
    """A round strand along a path, closed at both ends."""
    path = np.asarray(path); points, faces = [], []
    for i, (p, r) in enumerate(zip(path, radii)):
        along = path[min(i+1, len(path)-1)]-path[max(i-1, 0)]
        along = along/(np.linalg.norm(along)+1e-9)
        side = np.cross(along, [0, 0, 1.]); side /= np.linalg.norm(side)+1e-9
        front = np.cross(side, along)
        for k in range(sides):
            a = 2*math.pi*k/sides
            points.append(p+r*(math.cos(a)*side+math.sin(a)*front))
    n = len(path)
    points += [path[0], path[-1]]
    for i in range(n-1):
        for k in range(sides):
            a, b = i*sides+k, i*sides+(k+1) % sides
            faces += [(a, b, a+sides), (b, b+sides, a+sides)]
    for k in range(sides):
        faces += [(n*sides, (k+1) % sides, k), (n*sides+1, (n-1)*sides+k, (n-1)*sides+(k+1) % sides)]
    q = np.array(points); a, b, c = q[faces[2*sides+0][0]], q[faces[2*sides+0][1]], q[faces[2*sides+0][2]]
    if np.cross(b-a, c-a)@((a+b+c)/3-path[1]) < 0:
        faces = [(a, c, b) for a, b, c in faces]
    return q, faces


def boxes(a, b, wide, high, tone):
    """A box from a to b (an arm)."""
    d = (b-a)/np.linalg.norm(b-a); s = np.cross(d, [0, 1., 0]); s /= np.linalg.norm(s); u = np.cross(s, d)
    c = [p+i*s*wide/2+j*u*high/2 for p in (a, b) for i, j in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    out = []
    for q in ((0, 1, 2, 3), (5, 4, 7, 6), (4, 0, 3, 7), (1, 5, 6, 2), (3, 2, 6, 7), (4, 5, 1, 0)):
        p = [c[i] for i in q]; n = np.cross(p[1]-p[0], p[2]-p[0]); n /= np.linalg.norm(n)
        if n@(sum(p)/4-sum(c)/8) < 0:
            p, n = p[::-1], -n
        for i in (0, 1, 2, 0, 2, 3):
            out.append([*p[i], *tone_uv(tone), *n])
    return np.array(out)


def flat(at, name, wide, turn, order):
    """A splat on the ground: its height is its number, from the moment it lands."""
    c, s = math.cos(turn)*wide/2, math.sin(turn)*wide/2
    y = .03+order*.012
    p = [np.array([at[0]+x*c+z*s, y, at[2]-x*s+z*c]) for x, z in ((-1, 1), (1, 1), (1, -1), (-1, -1))]
    uv = ((0, 1), (1, 1), (1, 0), (0, 0))
    order_ = (0, 1, 2, 0, 2, 3) if np.cross(p[1]-p[0], p[2]-p[0])[1] > 0 else (0, 2, 1, 0, 3, 2)
    return np.array([[*p[i], *uv[i], 0, 1, 0] for i in order_]), picture('reimu', name)


# ---- the three ways. Each is stepped 60 times a second and leaves (solids, bits, splats) for a frame.

class Bits:
    """1: many small square bits thrown out by three heaves, spatter where they fall, late drips from the chin."""
    stain_from = 1.5

    def __init__(self):
        self.rng, self.air, self.spots, self.splats, self.drips = random.Random(7), [], [], [], []
        self.plan = []
        for p, count in zip(PULSES, (75, 95, 60)):
            self.plan += [p+abs(self.rng.gauss(0, .055)) for _ in range(count)]
        self.plan += [self.rng.uniform(1.75, 2.15) for _ in range(12)]
        self.plan.sort()
        self.late = [2.35, 2.85, 3.3]

    def step(self, t, dt, mouth, chin, ahead):
        r = self.rng
        while self.plan and self.plan[0] <= t:
            born = self.plan.pop(0)
            strong = t < 1.75
            at = mouth(r.uniform(.12, .88), r.uniform(.25, .75))
            push = r.uniform(.25, .95) if strong else r.uniform(.1, .35)
            v = ahead*push+np.array([r.gauss(0, .24 if strong else .08), r.uniform(-.15, .8) if strong else 0, 0])
            size = r.choice((.12, .15, .18, .18, .22, .27, .33))*(1.25 if r.random() < .12 else 1)
            self.air.append([at, v, size, r.choice('ddbbbbllllllg'), False])
        for bit in self.air:
            self.fall(bit, dt)
        down = [b for b in self.air if b[0][1] <= .02]
        self.air = [b for b in self.air if b[0][1] > .02]
        for bit in down:
            self.land(bit)
        while self.late and t >= self.late[0]+.45:
            self.late.pop(0)
            self.air.append([chin(.97)+(0, -.45, 0), np.zeros(3), .42, 'l', True])
        self.hang = None
        if self.late and t > self.late[0]:
            q = (t-self.late[0])/.45
            self.hang = chin(.97)+(0, -.1-.35*q, -.05), .16+.26*q

    @staticmethod
    def fall(bit, dt):
        ticks = dt*20
        bit[1] = bit[1]*.98**ticks-np.array([0, G*ticks, 0])
        bit[0] = bit[0]+bit[1]*ticks

    def land(self, bit):
        r, (at, v, size, tone, drip) = self.rng, bit
        self.spots.append((at[0], at[2], size*r.uniform(1, 1.7), tone if tone != 'g' else 'l', r.uniform(0, 1.6)))
        if size > .28 or drip:
            self.splats.append((at.copy(), f'splat_{r.choice((1, 1, 2)) if not drip else 2}{r.choice("ab")}', size*r.uniform(3.4, 5), r.uniform(0, 6.3)))
        if size > .13:         # it breaks into finer spatter
            for _ in range(5 if drip else r.choice((0, 1, 1, 2))):
                self.air.append([at+(0, .06, 0), np.array([r.gauss(0, .22)+v[0]*.25, r.uniform(.5, 1.15), r.gauss(0, .22)+v[2]*.25]), r.choice((.1, .12)), r.choice('bbl'), False])

    def frame(self, t):
        solids = []
        spots = [dict(at=(x, .16, z), size=s, tone=tone, turn=a, lies=True) for x, z, s, tone, a in self.spots]
        bits = [dict(at=b[0], size=b[2], tone=b[3]) for b in self.air]
        if self.hang:
            bits += [dict(at=self.hang[0], size=self.hang[1], tone='l'), dict(at=self.hang[0]+(0, self.hang[1]*.8, 0), size=self.hang[1]*.55, tone='b')]
        for b in self.air:       # a drip is drawn out as it falls
            if b[4]:
                bits += [dict(at=b[0]+(0, k*b[2]*.62, .02*k), size=b[2]*(1-.25*k), tone='lbb'[k]) for k in (1, 2)]
        return solids, bits+spots, self.splats


class Paste:
    """2: soft lumps pushed through the lips, turning as they fall, lying as low heaps that sink into their splat."""
    stain_from = 1.75

    def __init__(self):
        r = random.Random(11)
        self.lumps = []
        for p, sizes in zip(PULSES, ((.56, .36, .30), (.64, .44, .34, .26), (.50, .34, .28))):
            for k, size in enumerate(sizes):
                self.lumps.append(dict(born=p-.02+k*.065, long=r.uniform(1, 1.25), size=size, x=.5+(r.uniform(-.16, .16) if k == 0 else r.choice((-1, 1))*r.uniform(.2, .3)), mesh=lumpy(r.random()),
                                       spin=np.array([r.uniform(-.5, -.15), r.uniform(-.2, .2), r.uniform(-.3, .3)]), turn=np.eye(3), at=None, v=None, land=None,
                                       push=r.uniform(.25, .55), side=r.gauss(0, .13), noise=[r.random() for _ in range(97)]))
        self.splats, self.crumbs, self.r = [], [], r

    def step(self, t, dt, mouth, chin, ahead):
        ticks = dt*20
        for n, l in enumerate(self.lumps):
            if t < l['born']:
                continue
            if l['v'] is None:
                age = (t-l['born'])/.13
                lip = mouth(l['x'], .55)
                l['grown'] = min(1, .25+.75*age)
                l['at'] = lip+ahead*l['size']*(-.35+1.0*min(1, age))+np.array([0, -.35*l['size']*min(1, age)**2, 0])
                if age >= 1:
                    l['v'] = ahead*l['push']+np.array([l['side'], .1, 0])
                    for _ in range(3):
                        self.crumbs.append([l['at'].copy(), l['v']*self.r.uniform(.3, 1.1)+np.array([self.r.gauss(0, .2), self.r.uniform(0, .3), 0]), self.r.choice((.16, .2, .26)), self.r.choice('bbl'), 0])
            elif l['land'] is None:
                l['v'] = l['v']*.98**ticks-np.array([0, G*ticks, 0])
                l['at'] = l['at']+l['v']*ticks
                a, b, c = l['spin']*ticks
                x = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
                z = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
                l['turn'] = x@z@l['turn']
                if l['at'][1] <= l['size']*.5:
                    l['land'] = t
                    self.splats.append((l['at'].copy(), f'splat_{3 if l["size"] > .48 else 2}{"ab"[n % 2]}', l['size']*6.4, n*1.9, t))
                    for _ in range(4):
                        self.crumbs.append([l['at'].copy(), np.array([self.r.gauss(0, .45), self.r.uniform(.3, .8), self.r.gauss(-.1, .4)]), self.r.choice((.14, .18, .22)), self.r.choice('bbl'), 0])
        for c in self.crumbs:
            if c[0][1] > .15 or c[1][1] > 0:
                c[1] = c[1]*.98**ticks-np.array([0, G*ticks, 0]); c[0] = c[0]+c[1]*ticks
                if c[0][1] <= .15 and c[1][1] < 0:
                    c[0][1] = .15; c[1] = np.zeros(3)

    def frame(self, t):
        solids = []
        for l in self.lumps:
            if l['at'] is None:
                continue
            p = (l['mesh']*np.array([1, 1, l['long']]))@l['turn'].T*l['size']
            if l['v'] is None:       # squeezed through the lips: flat and wide at first
                p = p*l['grown']*np.array([1.05, .72+.28*l['grown'], 1.1])
            elif l['land'] is None:
                p = p*np.array([.94, 1.1, .94])
            else:                    # flops, quivers, sinks slowly
                age = t-l['land']
                low = .40+.30*math.exp(-age*9)*math.cos(age*26)-.17*ease(.4, 2.2, age)
                p = p*np.array([1.32+.18*ease(0, .15, age)+.2*ease(.4, 2.2, age), low, 1.32+.18*ease(0, .15, age)+.2*ease(.4, 2.2, age)])
                p[:, 1] = np.maximum(p[:, 1]-(-l['size']*low*.62), 0)
                l['at'][1] = 0.05
            solids.append(solid(p+l['at'], BALL[1], l['noise']))
        bits = [dict(at=c[0], size=c[2], tone=c[3]) for c in self.crumbs]
        splats = [(at, name, wide*(.55+.3*ease(0, .15, t-born)+.25*ease(.3, 2.2, t-born)), turn) for at, name, wide, turn, born in self.splats]
        return solids, bits, splats


class Strand:
    """3: thick filling wells up, hangs from the lip as one strand, thins, parts and drops; the rest runs over the chin."""
    stain_from = 1.45

    def __init__(self):
        # when it starts to hang, when it parts, how far it reaches by then, radius of the heavy end
        self.plan = [(1.10, 1.95, 4.4, .62, .47), (1.99, 2.62, 3.2, .42, .56), (2.80, 3.40, 2.3, .28, .50)]
        self.falling, self.lying, self.splats, self.done, self.sway, self.tip = [], [], [], set(), np.zeros(3), None
        self.noise = [random.Random(3).random() for _ in range(131)]
        self.now = None

    def curve(self, t, start, part, reach, radius, x, mouth, ahead):
        q = (t-start)/(part-start)
        length = reach*(.10+.32*q+.58*q**3.2)
        root = mouth(x, .56)+ahead*(-.12)
        top = root+ahead*.34*min(1, q*5)
        end = top+np.array([0, -length, 0])+self.sway*q
        points, radii = [root], [radius*.62]
        n = 22
        for i in range(n+1):
            s = i/n
            points.append(top*(1-s)+end*s+self.sway*q*(-.25*math.sin(s*math.pi)))
            neck = radius*(.72*(1-q)**.75+.10)            # the middle thins as the end grows heavy
            bulb = radius*(.45+.55*min(1, q*1.7))
            width = neck*(1-.45*math.sin(s*math.pi)*q)+max(0, radius*.72-neck)*math.exp(-s*length/.5)
            below = (1-s)*length/bulb              # how far above the lowest point, in radii of the heavy end
            if below < 1:                          # round below its middle, drawn out into the strand above it
                width = bulb*math.sqrt(max(0, 1-(1-below)**2))
            elif below < 4.2:
                k = (below-1)/3.2; width = max(width, width+(bulb-width)*(1-k*k*(3-2*k))**1.6)
            radii.append(max(.03, width))
        return points, radii, end, bulb

    def step(self, t, dt, mouth, chin, ahead):
        ticks = dt*20
        self.now = None
        for n, (start, part, reach, radius, x) in enumerate(self.plan):
            if start <= t < part:
                points, radii, end, bulb = self.curve(t, start, part, reach, radius, x, mouth, ahead)
                if self.tip is not None:
                    pull = (self.tip-mouth(x, .56))*np.array([1, 0, 1])
                    self.sway = self.sway*.93+(pull-self.sway)*.03
                self.tip = mouth(x, .56) if self.tip is None else self.tip*.9+mouth(x, .56)*.1
                self.now = points, radii
            elif t >= part and n not in self.done:
                self.done.add(n)
                points, radii, end, bulb = self.curve(part-.001, start, part, reach, radius, x, mouth, ahead)
                self.falling.append(dict(at=end+np.array([0, bulb, 0]), v=np.array([0, -.45, 0])+ahead*.04, r=bulb, born=t, tail=reach*.42))
                self.back = (t, points[:9], radii[:9])
        for f in self.falling[:]:
            f['v'] = f['v']-np.array([0, G*ticks, 0]); f['at'] = f['at']+f['v']*ticks
            if f['at'][1] <= f['r']*.6:
                self.falling = [g for g in self.falling if g is not f]; self.lying.append(dict(f, land=t))
                self.splats.append((f['at'].copy(), 'splat_3a' if f['r'] > .4 else 'splat_2b', f['r']*7, len(self.splats)*2.1, t))

    def frame(self, t):
        solids = []
        if self.now:
            solids.append(solid(*tube(*self.now), self.noise, .06))
        elif self.done and t-self.back[0] < .3:       # what is left at the lip draws back up
            q = ease(0, .3, t-self.back[0])
            points = [self.back[1][0]+(p-self.back[1][0])*(1-.85*q) for p in self.back[1]]
            solids.append(solid(*tube(points, [r*(1-.75*q) for r in self.back[2]]), self.noise, .06))
        for f in self.falling:
            q = ease(0, .3, t-f['born'])
            tail = f['tail']*(1-.75*q)
            n = 16; points, radii = [], []
            for i in range(n+1):
                s = i/n; y = f['r']+tail-(f['r']*2+tail)*s
                body = math.sqrt(max(0, 1-min(1, abs(y)/f['r'])**2)) if y < f['r'] else 0
                thin = .10+.55*max(0, 1-(y-f['r']*.2)/(tail+f['r'])) if y > f['r']*.2 else 0
                points.append(f['at']+np.array([0, y, 0])); radii.append(max(.03, f['r']*max(body, thin*(1 if y > f['r']*.6 else .0))))
            solids.append(solid(*tube(points, radii), self.noise, .06))
        for f in self.lying:
            age = t-f['land']
            low = .30+.34*math.exp(-age*10)*math.cos(age*24)-.16*ease(.2, 1.6, age)
            wide = 1.35+.35*ease(0, .16, age)+.35*ease(.2, 1.6, age)
            p = BALL[0]*np.array([wide, low, wide])*f['r']
            p[:, 1] = np.maximum(p[:, 1]+f['r']*low*.5, 0)
            solids.append(solid(p+f['at']*np.array([1, 0, 1])+np.array([0, .05, 0]), BALL[1], self.noise, .05))
        splats = [(at, name, wide*(.5+.35*ease(0, .18, t-born)+.25*ease(.2, 1.6, t-born)), turn) for at, name, wide, turn, born in self.splats]
        return solids, [], splats


# ---- camera and film

class Camera:
    def __init__(self, eye, look, fov):
        self.eye, look = np.array(eye, float), np.array(look, float)
        self.f = (look-self.eye)/np.linalg.norm(look-self.eye)
        self.r = np.cross(self.f, [0, 1., 0]); self.r /= np.linalg.norm(self.r)
        self.u = np.cross(self.r, self.f)
        self.span = math.tan(math.radians(fov/2))

    def view(self, v):
        """Seen through this camera and laid out for the shared orthographic rasterizer; back faces go by winding."""
        v, p = v.copy(), v[:, :3]-self.eye
        d = p@self.f
        v[:, 0], v[:, 1], v[:, 2] = -(p@self.r)/d, (p@self.u)/d, -1/d
        v[1::3, 5] += 1e-7
        return v

    def bit(self, b):
        """A square bit: faces the camera in the air, lies flat once it has landed."""
        h = b['size']/2; at = np.array(b['at'], float)
        if b.get('lies'):
            c, s = math.cos(b['turn'])*h, math.sin(b['turn'])*h
            q = [at+(x*c+z*s, 0, -x*s+z*c) for x, z in ((-1, 1), (1, 1), (1, -1), (-1, -1))]; n = (0, 1., 0)
        else:
            q = [at+x*h*self.r+y*h*self.u for x, y in ((-1, -1), (1, -1), (1, 1), (-1, 1))]; n = (0, .5, -.8)
        return np.array([[*q[i], *tone_uv(b['tone']), *n] for i in (0, 1, 2, 0, 2, 3)])


def stone(folder):
    rng = random.Random(1)
    im = Image.new('RGBA', (16, 16))
    for x in range(16):
        for y in range(16):
            g = 158+rng.choice((-6, -3, 0, 0, 3, 5))-(22 if x in (0, 15) or y in (0, 15) else 0)
            im.putpixel((x, y), (g, g, g, 255))
    im.save(folder/'stone.png')
    shade = Image.new('RGBA', (48, 48))
    for x in range(48):
        for y in range(48):
            if math.hypot(x-23.5, y-23.5) < 23:
                shade.putpixel((x, y), (132, 132, 134, 255))
    shade.save(folder/'shade.png')
    strip = Image.new('RGBA', (len(TONES), 1))
    tones = dict(palettes()[FILLING['reimu']], s=(172, 110, 86), h=(0, 158, 158), v=(0, 130, 130), w=(255, 255, 255))
    for i, name in enumerate(TONES):
        strip.putpixel((i, 0), (*tones[name], 255))
    strip.save(folder/'tones.png')


def ground():
    rows = []
    for x in range(-64, 64, 16):
        for z in range(-16, 96, 16):
            q = [(x, z+16), (x+16, z+16), (x+16, z), (x, z)]; uv = ((0, 1), (1, 1), (1, 0), (0, 0))
            for i in (0, 1, 2, 0, 2, 3):
                rows.append([q[i][0], 0, q[i][1], *uv[i], 0, 1, 0])
    return np.array(rows, float)


def arms(way_out=1):
    out = []
    for side in (-1, 1):
        hand = np.array([side*2.1, UP+3.1, -.4]); along = np.array([side*.74, -.28, -.61]); along /= np.linalg.norm(along)
        out += [boxes(hand, hand+along*9, 3.75, 3.75, 's'), boxes(hand+along*9, hand+along*12, 4.4, 4.4, 'h')]
    return out


WAYS = {1: Bits, 2: Paste, 3: Strand}
CAMERAS = [Camera((0, 27, -27), (0, 9.3, -.5), 48), Camera((-6.8, 18.5, -17), (.1, 12.2, -.8), 42)]
SIZE = (640, 720)


def film(way, stills=None):
    course = WAYS[way]()
    held = Held(course.stain_from)
    frames, base = [], ground()
    count = round(FPS*SECONDS)
    for i in range(count):
        t = i/FPS
        body, mouth, chin, ahead = held.at(t, way)
        for k in range(2):
            course.step(t+k/60, 1/60, mouth, chin, ahead)
        if stills and i not in stills:
            continue
        solids, bits, splats = course.frame(t)
        scene = [(base, WORK/'stone.png'), *body]
        shade, _ = flat((0, 0, 0), 'splat_1a', 7.5, 0, -1); scene.append((shade, WORK/'shade.png'))
        scene += [(v, WORK/'tones.png') for v in solids]
        scene += [flat(at, name, wide, turn, n) for n, (at, name, wide, turn) in enumerate(splats)]
        frames.append((scene, bits))
    return render(frames)


def render(frames, fine=2):
    pictures = {str(WORK/"tones.png"): 0}
    for scene, _ in frames:
        for _, name in scene:
            pictures.setdefault(str(name), len(pictures))
    images = [Image.open(p).convert('RGBA') for p in pictures]
    side = max(max(im.size) for im in images); columns = math.ceil(math.sqrt(len(images)))
    atlas = Image.new('RGBA', (side*columns,)*2); spots = {}
    for (name, i), im in zip(pictures.items(), images):
        spots[name] = (i % columns*side, i//columns*side, im.width, im.height); atlas.paste(im, spots[name][:2])
    (WORK/'atlas').write_bytes(atlas.tobytes())
    def mapped(v, name):
        x, y, w, h = spots[str(name)]; v = v.copy()
        v[:, 3] = (x+np.clip(v[:, 3], 1e-5, 1-1e-5)*w)/atlas.width; v[:, 4] = (y+np.clip(v[:, 4], 1e-5, 1-1e-5)*h)/atlas.width
        return v
    jobs = []
    for n, (scene, bits) in enumerate(frames):
        for c, camera in enumerate(CAMERAS):       # close up, the arm between the camera and her is left out
            held = [(v, WORK/'tones.png') for v in arms()[2*c:]]
            rows = [mapped(v, name) for v, name in scene+held]+[mapped(camera.bit(b), WORK/'tones.png') for b in bits]
            camera.view(np.concatenate(rows)).astype('<f8').tofile(WORK/f'{n}-{c}.v')
            jobs.append(dict(v=str(WORK/f'{n}-{c}.v'), o=str(WORK/f'{n}-{c}.o'), span=camera.span))
    code = ("const fs=require('fs'),r=require(process.argv[1]),j=JSON.parse(fs.readFileSync(process.argv[2]));const t=fs.readFileSync(j.t);"
            "for(const q of j.jobs){const b=fs.readFileSync(q.v),v=new Float64Array(b.buffer.slice(b.byteOffset,b.byteOffset+b.length));"
            "fs.writeFileSync(q.o,Buffer.from(r.renderModel(v,t,j.w,j.h,0,0,q.span,{centerY:0,textureSize:j.side}).buffer));fs.unlinkSync(q.v);}")
    w, h = SIZE[0]*fine, SIZE[1]*fine
    (WORK/'job.json').write_text(json.dumps(dict(t=str(WORK/'atlas'), jobs=jobs, w=w, h=h, side=atlas.width)))
    subprocess.run([NODE, '-e', code, str(ROOT/'standards/yukkuri-library/runtime/render.js'), str(WORK/'job.json')], check=True)
    out = []
    for n in range(len(frames)):
        sheet = Image.new('RGB', (SIZE[0]*2+8, SIZE[1]), (255, 255, 255))
        for c in range(2):
            file = WORK/f'{n}-{c}.o'
            im = Image.frombytes('RGBA', (w, h), file.read_bytes()).resize(SIZE, Image.BOX); file.unlink()
            tile = Image.new('RGB', SIZE, (120, 120, 122)); tile.paste(im, (0, 0), im); sheet.paste(tile, (c*(SIZE[0]+8), 0))
        out.append(sheet)
    return out


def main():
    global WORK
    parser = argparse.ArgumentParser(); parser.add_argument('folder', type=Path); parser.add_argument('ways', nargs='*', type=int)
    parser.add_argument('--stills'); args = parser.parse_args()
    args.folder.mkdir(parents=True, exist_ok=True)
    import preview
    for way in args.ways or WAYS:
        with tempfile.TemporaryDirectory() as work:
            WORK = Path(work); stone(WORK)
            stills = [round(float(t)*FPS) for t in args.stills.split(',')] if args.stills else None
            frames = film(way, stills)
            if stills:
                sheet = Image.new('RGB', (frames[0].width, frames[0].height*len(frames)))
                for i, f in enumerate(frames):
                    sheet.paste(f, (0, i*f.height))
                sheet.save(args.folder/f'stills-{way}.png')
            else:
                preview.encode_video(frames, args.folder/f'gush-{way}.mp4', FPS)
        print(way, flush=True)


if __name__ == '__main__':
    main()
