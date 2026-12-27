"""The shell of the shell Marisa as it breaks: chipped (1), broken (2) and fitted together again (3).

It is broken shell, not the cut cloth of the hats: pieces are gone with a jagged outline, the break shows how thick the shell is and
its pale layers, cracks run out from it, horns are snapped to a stump; a mended shell has every piece back, the cracks stay fine.
All of it is made from the whole shell of author.py. Every break is described on the surface, seen from the middle of a whorl:
degrees round from the face toward +X and up, then an outline in units there, so that it goes straight through to the inside.
The state is the shell's own (1 to 3), nothing here asks about the body.
"""
from pathlib import Path
import math
import random
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import author as A  # noqa: E402
from author import CENTRE, INSIDE, RING, SECOND, TURN, add, cross, depth, dot, heading, reach, unit  # noqa: E402

# Colours of the break from the green skin in: the skin's edge, the chalk, the smooth inner layer; the line of a crack, the bottom of a flake.
SKIN, CHALK, NACRE, CRACK, FLAKE, STUMP = (128, 140, 100), (236, 229, 206), (206, 190, 172), (74, 82, 60), (214, 210, 180), (190, 178, 150)
FLAKE_LOW = (198, 193, 162)
LIFT = .07            # a crack lies this far before the surface
FINE = .42            # triangles are cut down to this size along an outline


class Spot:
    """A place on a whorl and the flat map round it."""
    def __init__(self, lump, around, up):
        self.lump, self.n = lump, heading(around, up)
        self.right = unit(cross([0, 1, 0], self.n)) if abs(self.n[1]) < .95 else [1, 0, 0]
        self.up = cross(self.n, self.right)
        self.far = reach(lump, self.n)

    def flat(self, p):
        d = add(p, self.lump[0], -1)
        k = dot(d, self.n)
        return (dot(d, self.right)/k*self.far, dot(d, self.up)/k*self.far) if k > .15*math.sqrt(dot(d, d)) else None

    def way(self, x, y): return unit(add(add(self.n, self.right, x/self.far), self.up, y/self.far))

    def on(self, x, y, lift=0., lump=None):
        d = self.way(x, y)
        lump = lump or self.lump
        return add(lump[0], d, reach(lump, d)+lift)


def jagged(seed, wide, high, corners, rough=.32):
    """An outline of straight breaks with uneven corners."""
    r = random.Random(seed)
    out = []
    for i in range(corners):
        a = TURN*(i+r.uniform(-.3, .3))/corners
        k = 1+(rough if i % 2 else -rough)*r.uniform(.45, 1)
        out.append((wide*k*math.cos(a), high*k*math.sin(a)))
    return out


def centre(outline): return tuple(sum(q[k] for q in outline)/len(outline) for k in (0, 1))


def outside(outline, q):
    """Distance to the outline, negative within it."""
    best, within = 1e9, False
    for (x0, y0), (x1, y1) in zip(outline, outline[1:]+outline[:1]):
        dx, dy = x1-x0, y1-y0
        t = max(0, min(1, ((q[0]-x0)*dx+(q[1]-y0)*dy)/(dx*dx+dy*dy)))
        best = min(best, math.hypot(q[0]-x0-t*dx, q[1]-y0-t*dy))
        if (y0 > q[1]) != (y1 > q[1]) and q[0] < x0+(q[1]-y0)/(y1-y0)*dx: within = not within
    return -best if within else best


def cut(triangles, spot, outline):
    """(what stays, the edges of the break). A triangle is three (point, (u, v) or colour)."""
    stay, rim = [], []
    size = max(math.hypot(*q) for q in outline)

    def side(p):
        q = spot.flat(p)
        return outside(outline, q) if q else 99.

    def middle(a, b, k=.5):
        return (add(a[0], add(b[0], a[0], -1), k), tuple(s+(t-s)*k for s, t in zip(a[1], b[1])))

    def split(t):
        d = [side(p) for p, _ in t]
        long = max(math.dist(t[i][0], t[i-1][0]) for i in range(3))
        if min(d) > long:
            stay.append(t); return
        if long > FINE and min(abs(v) for v in d) < long:
            i = max(range(3), key=lambda i: math.dist(t[i][0], t[(i+1) % 3][0]))
            a, b, c = t[i], t[(i+1) % 3], t[(i+2) % 3]
            m = middle(a, b)
            split((a, m, c)); split((m, b, c)); return
        if min(d) >= 0: stay.append(t); return
        if max(d) <= 0: return
        ring, open_ = [], []
        for i in range(3):
            j = (i+1) % 3
            if d[i] >= 0: ring.append(t[i])
            if (d[i] >= 0) != (d[j] >= 0):
                c = middle(t[i], t[j], d[i]/(d[i]-d[j]))
                ring.append(c); open_.append(c[0])
        stay.extend((ring[0], ring[k], ring[k+1]) for k in range(1, len(ring)-1))
        if len(open_) == 2: rim.append(tuple(open_))

    for t in triangles:
        q = [spot.flat(p) for p, _ in t]
        if all(p is None or math.hypot(*p) > size+3 for p in q): stay.append(t)
        else: split(t)
    return stay, rim


def flat_triangle(a, b, c, colour): return ((a, colour), (b, colour), (c, colour))
def facing(triangles, way):
    """Turned so that each is seen from where `way(middle)` points."""
    out = []
    for a, b, c in triangles:
        n = cross(add(b[0], a[0], -1), add(c[0], a[0], -1))
        out.append((a, b, c) if dot(n, way([sum(p[k] for p, _ in (a, b, c))/3 for k in range(3)])) >= 0 else (a, c, b))
    return out


def quad(a, b, c, d, colour): return [flat_triangle(a, b, c, colour), flat_triangle(a, c, d, colour)]


def wall(rim, spot, bottom, middle):
    """The broken edge between the skin and `bottom(point)`, in its layers, seen from the middle of the break."""
    out, heart = [], spot.on(*middle, -.5)
    for a, b in rim:
        low_a, low_b = bottom(a), bottom(b)
        at = lambda p, low, k: add(p, add(low, p, -1), k)
        for k0, k1, colour in ((0, .16, SKIN), (.16, .72, CHALK), (.72, 1, NACRE)):
            out += quad(at(a, low_a, k0), at(b, low_b, k0), at(b, low_b, k1), at(a, low_a, k1), colour)
    return facing(out, lambda p: add(heart, p, -1))


def hole(parts, spot, outline):
    """A piece gone, right through."""
    parts['shell_ring'], rim = cut(parts['shell_ring'], spot, outline)
    parts['shell_inside'], _ = cut(parts['shell_inside'], spot, outline)
    def bottom(p):
        d = unit(add(p, CENTRE, -1))
        return add(CENTRE, d, min(reach(INSIDE, d), math.dist(p, CENTRE)-.05))
    parts['break'] += wall(rim, spot, bottom, centre(outline))


def flake(parts, name, spot, outline, deep=.42):
    """The green skin sprung off, the pale layer under it bare."""
    parts[name], rim = cut(parts[name], spot, outline)
    middle = centre(outline)
    parts['break'] += wall(rim, spot, lambda p: add(p, unit(add(p, spot.lump[0], -1)), -deep), middle)
    r, bottom = random.Random(len(outline)), []
    rings = [[(middle[0]+(x-middle[0])*k, middle[1]+(y-middle[1])*k) for x, y in even(outline, .5)] for k in (1.04, .55)]
    sink = lambda q: spot.on(*q, -deep)
    n = len(rings[0])
    for i in range(n):
        j = (i+1) % n
        bottom += quad(sink(rings[0][i]), sink(rings[0][j]), sink(rings[1][j]), sink(rings[1][i]), r.choice((FLAKE, FLAKE_LOW)))
        bottom.append(flat_triangle(sink(rings[1][i]), sink(rings[1][j]), sink(tuple(middle)), FLAKE))
    parts['break'] += facing(bottom, lambda p: spot.n)


def even(line, step, closed=True):
    out = []
    for a, b in zip(line, line[1:]+line[:1] if closed else line[1:]):
        n = max(1, round(math.dist(a, b)/step))
        out += [(a[0]+(b[0]-a[0])*i/n, a[1]+(b[1]-a[1])*i/n) for i in range(n)]
    return out if closed else out+[line[-1]]


def crack(parts, spot, line, wide=.26, thin=.10, closed=False):
    """A dark line on the surface, running out thin."""
    points = even(line, .45, closed)
    if closed: points.append(points[0])
    lump = spot.lump
    def shown(p):
        if lump is RING:
            d = add(p, CENTRE, -1)
            round_ = math.degrees(math.atan2(d[0], -d[2]))
            return depth(SECOND, p) > 1.0 and p[1] > A.edge_soft(round_)+.35
        return depth(RING, p) > 1.0 and depth(A.TIP, p) > 1.0
    for i, (a, b) in enumerate(zip(points, points[1:])):
        w0, w1 = (wide+(thin-wide)*k/(len(points)-1) if not closed else wide for k in (i, i+1))
        dx, dy = b[0]-a[0], b[1]-a[1]
        n = math.hypot(dx, dy)
        if n < 1e-6: continue
        side = (-dy/n, dx/n)
        c = [spot.on(q[0]+side[0]*s, q[1]+side[1]*s, LIFT) for q, s in ((a, w0/2), (a, -w0/2), (b, -w1/2), (b, w1/2))]
        if all(shown(p) for p in c): parts['cracks'] += quad(*c, CRACK)


def run(seed, start, angle, length, bend=34):
    """A crack that changes its way by jerks."""
    r = random.Random(seed)
    line, a = [start], angle
    while length > 0:
        step = r.uniform(.7, 1.5)
        line.append((line[-1][0]+step*math.cos(math.radians(a)), line[-1][1]+step*math.sin(math.radians(a))))
        a = angle+r.uniform(-bend, bend)
        length -= step
    return line


def cracks_from(parts, spot, outline, seed, count, length):
    """Cracks out of the sharp corners of an outline, some with a branch."""
    r = random.Random(seed)
    far = sorted(outline, key=lambda q: -math.hypot(*q))[:count]
    for i, q in enumerate(far):
        angle = math.degrees(math.atan2(q[1], q[0]))
        line = run(seed*31+i, (q[0]*.96, q[1]*.96), angle, length*r.uniform(.6, 1.15))
        crack(parts, spot, line)
        if len(line) > 3 and i % 2 == 0:
            crack(parts, spot, run(seed*57+i, line[2], angle+r.choice((-55, 55)), length*.4), .18, .08)


def stump(parts, index, share, seed):
    """A horn snapped off: a jagged stump, pale inside."""
    owner, around, up, length = A.HORNS[index]
    lump = {'ring': RING, 'second': SECOND}[owner]
    r = random.Random(seed)
    whole = parts[f'shell_horn_{index}']
    foot = add(lump[0], heading(around, up), reach(lump, heading(around, up)))
    points = [p for t in whole for p, _ in t]
    tip = max(points, key=lambda p: math.dist(p, lump[0]))
    axis = unit(add(tip, foot, -1))
    side = unit(cross(axis, [0, 1, 0] if abs(axis[1]) < .9 else [0, 0, 1]))
    other = cross(axis, side)
    n = 9
    heights = [share*length+r.uniform(-.34, .34) for _ in range(n)]
    def height(p):
        d = add(p, foot, -1)
        a = (math.atan2(dot(d, other), dot(d, side)) % TURN)/TURN*n
        i = int(a) % n
        return dot(d, axis)-(heights[i]+(heights[(i+1) % n]-heights[i])*(a-int(a)))
    stay, rim = [], []
    def lerp(a, b, k): return (add(a[0], add(b[0], a[0], -1), k), tuple(s+(t-s)*k for s, t in zip(a[1], b[1])))
    def split(t, deep=0):
        d = [height(p) for p, _ in t]
        if max(d) <= 0: stay.append(t); return
        long = max(math.dist(t[i][0], t[i-1][0]) for i in range(3))
        if min(d) >= long: return
        if long > .3 and deep < 6:
            i = max(range(3), key=lambda i: math.dist(t[i][0], t[(i+1) % 3][0])); a, b, c = t[i], t[(i+1) % 3], t[(i+2) % 3]; m = lerp(a, b, .5)
            split((a, m, c), deep+1); split((m, b, c), deep+1); return
        if min(d) >= 0: return
        ring, open_ = [], []
        for i in range(3):
            j = (i+1) % 3
            if d[i] <= 0: ring.append(t[i])
            if (d[i] <= 0) != (d[j] <= 0):
                c = lerp(t[i], t[j], d[i]/(d[i]-d[j])); ring.append(c); open_.append(c[0])
        stay.extend((ring[0], ring[k], ring[k+1]) for k in range(1, len(ring)-1))
        if len(open_) == 2: rim.append(tuple(open_))
    for t in whole: split(t)
    parts[f'shell_horn_{index}'] = stay
    core = add(foot, axis, share*length-.3)
    inner = lambda p: add(core, add(p, core, -1), .62)
    for a, b in rim:
        parts['break'] += facing([*quad(a, b, inner(b), inner(a), CHALK), flat_triangle(inner(a), inner(b), core, STUMP)], lambda p: axis)


def ring_crack(parts, index, share):
    """The line round a horn that was set on again."""
    owner, around, up, length = A.HORNS[index]
    lump = {'ring': RING, 'second': SECOND}[owner]
    foot = add(lump[0], heading(around, up), reach(lump, heading(around, up)))
    points = [p for t in parts[f'shell_horn_{index}'] for p, _ in t]
    axis = unit(add(max(points, key=lambda p: math.dist(p, lump[0])), foot, -1))
    side = unit(cross(axis, [0, 1, 0] if abs(axis[1]) < .9 else [0, 0, 1])); other = cross(axis, side)
    radius = next(r0+(r1-r0)*(share-s0)/(s1-s0) for (s0, r0), (s1, r1) in zip(A.HORN_LINE, A.HORN_LINE[1:]) if s0 <= share <= s1)+.09
    r = random.Random(index)
    n = 14
    rise = [share*length+r.uniform(-.2, .2) for _ in range(n)]
    at = lambda i, h: add(add(add(foot, axis, h), side, radius*math.cos(TURN*i/n)), other, radius*math.sin(TURN*i/n))
    for i in range(n):
        j = (i+1) % n
        parts['cracks'] += quad(at(i, rise[i]-.08), at(j, rise[j]-.08), at(j, rise[j]+.08), at(i, rise[i]+.08), CRACK)


def whole():
    parts = {}
    for e in A.elements():
        parts[e['name']] = [tuple((e['vertices'][v], tuple(c/A.ATLAS for c in f['uv'][v])) for v in f['vertices']) for f in e['faces'].values()]
    return parts | {'break': [], 'cracks': []}


# Where it breaks. The front bite takes a piece out of the edge, the side break goes through the wall, the back one shows from behind.
FRONT, SIDE, BACK, TOP = (RING, 38, 6), (RING, -62, 22), (RING, 152, 14), (SECOND, 40, 38)


def chipped():
    parts = whole()
    front, side, back = Spot(*FRONT), Spot(*SIDE), Spot(*BACK)
    bite = jagged(3, 2.1, 2.0, 9)
    hole(parts, front, bite)
    cracks_from(parts, front, bite, 5, 3, 4.2)
    knock = jagged(8, 1.25, .95, 8)
    flake(parts, 'shell_ring', side, [(x+2.6, y-.3) for x, y in knock])
    crack(parts, side, run(12, (3.7, .1), 20, 3.2))
    flake(parts, 'shell_ring', back, jagged(15, 1.3, 1., 8))
    crack(parts, back, run(17, (-1.1, .5), 150, 4.2))
    stump(parts, 0, .62, 4)
    return parts


def shattered():
    parts = whole()
    front, side, back, top = Spot(*FRONT), Spot(*SIDE), Spot(*BACK), Spot(*TOP)
    bite = jagged(3, 3.0, 3.1, 11)
    gap = jagged(21, 3.3, 2.7, 12)
    rear = jagged(27, 2.8, 2.3, 11)
    for spot, outline, seed in ((front, bite, 5), (side, gap, 9), (back, rear, 13)):
        hole(parts, spot, outline)
        cracks_from(parts, spot, outline, seed, 5, 5.4)
    parts['shell_horn_1'] = []                       # it stood on the piece that is gone
    flake(parts, 'shell_second', top, jagged(33, 1.5, 1.1, 8))
    crack(parts, top, run(35, (-1.2, .4), 165, 4.5))
    crack(parts, top, run(36, (1.1, -.5), -20, 3.))
    for index, share, seed in ((0, .42, 4), (5, .5, 6), (3, .36, 7), (8, .55, 9)): stump(parts, index, share, seed)
    return parts


def mended():
    parts = whole()
    front, side, back, top = Spot(*FRONT), Spot(*SIDE), Spot(*BACK), Spot(*TOP)
    for spot, outline, seed in ((front, jagged(3, 3.0, 3.1, 11), 5), (side, jagged(21, 3.3, 2.7, 12), 9), (back, jagged(27, 2.8, 2.3, 11), 13)):
        crack(parts, spot, outline, .16, .16, closed=True)
        r = random.Random(seed)
        knot = (r.uniform(-.5, .5), r.uniform(-.4, .4))
        for q in outline[::3]: crack(parts, spot, [knot, (q[0]*.5+r.uniform(-.3, .3), q[1]*.5+r.uniform(-.3, .3)), q], .14, .14)
        cracks_from(parts, spot, outline, seed, 3, 3.)
        # A crumb is missing where pieces meet.
        x, y = max(outline, key=lambda q: q[1])
        flake(parts, 'shell_ring', spot, [(x+a*.55, y+b*.55) for a, b in jagged(seed+1, .8, .7, 6)], .25)
    crack(parts, top, run(35, (-1.2, .4), 165, 4.5), .14, .08)
    for index, share in ((0, .42), (5, .5), (3, .36), (8, .55), (1, .3)): ring_crack(parts, index, share)
    return parts


STATES = {1: chipped, 2: shattered, 3: mended}
