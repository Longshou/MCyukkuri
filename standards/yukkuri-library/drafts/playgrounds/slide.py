"""The slide: four steps from -z, a deck at y 16 and a chute that runs out at +z; bodies touch the treads and the chute bed.

steel:  a tower of bent galvanised tube with pickets and a riveted teal side sheet, chequer-plate treads with worn yellow noses, and an
        enamelled chute with rolled lips, strap bands and a track rubbed down to the metal.
timber: posts, stepped side boards and plank treads joined by iron brackets, and a polished steel bed between teal side boards whose
        paint is peeling.
"""
import math
from surface import (GOLD, IRON, PLANK, TEAL, WOOD, Model, Paint, add, bar, end_grain, lerp, mul, norm, pipe, rng, rust, steel, sub, unit,
                     wood)

STEPS = ((-36, 4), (-28, 8), (-20, 12), (-12, 16))
DECK = (-4.0, 16.0)
K = 15 / 34
RUN = (31.0, 38.0)
LIP_Y = 16 - (RUN[0] - 2) * K - K * (RUN[1] - RUN[0]) / 2
CHUTE_END = 40.0
STATIONS = [DECK[0], 1.0, 3.0, 9.0, 15.0, 21.0, 27.0, RUN[0], 33.5, 36.0, RUN[1], CHUTE_END - .1]


def chute_y(z):
    if z <= 1:
        return 16.0
    if z <= 3:
        return 16 - K * (z - 1) ** 2 / 4
    if z <= RUN[0]:
        return 16 - (z - 2) * K
    if z <= RUN[1]:
        return LIP_Y + K / (2 * (RUN[1] - RUN[0])) * (z - RUN[1]) ** 2
    return LIP_Y


def guard(z):
    t = max(0.0, min(1.0, z / 6.0))
    return 6.0 - 2.0 * t * t * (3 - 2 * t)


def rail_y(z):
    """Handrail top: 10 at the foot, rising to 22 over the last step and level along the deck."""
    return 10.0 if z <= -37 else lerp(10.0, 22.0, (z + 37.0) / 25.0) if z <= -12 else 22.0


def collision():
    result = [[-9, 0, z, 9, top, z + 8] for z, top in STEPS[:-1]] + [[-9, 0, -12, 9, 16, 1]]
    for z in range(1, int(CHUTE_END)):
        lo = max(0.0, chute_y(z + 1) - 1.5)
        result.append([-9, round(lo, 4), z, 9, round(chute_y(z), 4), z + 1])
    for z in range(int(DECK[0]), int(CHUTE_END)):
        lo = round(max(0.0, chute_y(z + 1) - 1.5), 4)
        hi = round(chute_y(z) + guard(z), 4)
        result += [[-10.5, lo, z, -9, hi, z + 1], [9, lo, z, 10.5, hi, z + 1]]
    for z in range(-37, int(DECK[0])):
        hi = round(max(rail_y(z), rail_y(z + 1)), 4)
        result += [[-10.5, 0, z, -9, hi, z + 1], [9, 0, z, 10.5, hi, z + 1]]
    return result


# ---- chute ------------------------------------------------------------------------------------------------------------
# The trough's section from the left foot round: underside, right outside, right top edge, right inside, bed, and back up the left.
COLUMNS = (0, 20, 26, 27, 33, 51, 57, 58, 64)
BED = (33, 51)
LENGTH = 48


def section(h, wall):
    return [(-wall, -1.2), (wall, -1.2), (wall, h), (9.0, h), (9.0, 0.0), (-9.0, 0.0), (-9.0, h), (-wall, h)]


def trough(m, part, patch, drop, wall):
    """The chute as one folded sheet whose sides end `drop` under the guard height."""
    rows = [[(x, chute_y(z) + y, z) for x, y in section(guard(z) - drop, wall)] for z in STATIONS]
    along = [0.0]
    for a, b in zip(STATIONS, STATIONS[1:]):
        along.append(along[-1] + math.hypot(b - a, chute_y(b) - chute_y(a)))
    sec = section(4, wall)

    def facing(i, j, c):
        (xa, ya), (xb, yb) = sec[j], sec[(j + 1) % len(sec)]
        return (yb - ya, -(xb - xa), 0.0)
    m.grid(part, rows, patch, COLUMNS, [LENGTH * a / along[-1] for a in along], facing, 'chute', closed=True, smooth=False,
           smooth_rows=range(1, len(rows) - 1))
    return rows


def lip_line(x, drop):
    """Along the top of a side; it ends a hair outside the sheet, so their ends never share a plane."""
    zs = [STATIONS[0] - .06, *STATIONS[1:-1], STATIONS[-1] + .05]
    return [(x, chute_y(z) + guard(z) - drop, z) for z in zs]


def seam_rows():
    return range(10, LENGTH - 4, 12)


def worn_track(p, key, ramp, step, width):
    """The middle of the bed rubbed down by many bodies: one long ragged patch that widens to the bottom, and loose streaks beside it."""
    r = rng(key)
    for x in range(BED[0] + 2, BED[1] - 2):
        off = abs(x - (BED[0] + BED[1] - 1) / 2)
        for y in range(5, LENGTH):
            if off < width * (y / LENGTH) ** .6 - r.random() * .8:
                p.set(x, y, ramp, step + (.5 if off < 1 else 0))
        for _ in range(2):
            y = r.randint(4, LENGTH - 6)
            for v in range(y, y + r.randint(3, 7)):
                p.add(x, v, .5)


# ---- steel ------------------------------------------------------------------------------------------------------------
def chequer(w, h, key):
    """Chequer plate: raised lozenges leaning one way and the other, rubbed flat where everybody steps."""
    p, r = Paint(w, h, IRON, 2), rng(key)
    for v in range(h):
        for u in range(w):
            x, y = u % 4, v % 4
            if (x, y) in ((0, 1), (1, 0), (2, 2), (3, 3)):
                trodden = abs(u - w / 2) < w / 4 and r.random() < .35
                p.add(u, v, .5 if trodden else 1)
            elif (x, y) in ((1, 1), (2, 3)):
                p.add(u, v, -.5)
    return p


def steel_steps(m):
    part = m.part('steps')
    tread = chequer(18, 9, 'tread')
    nose = Paint(18, 1, GOLD, 2)
    r = rng('nose')
    for u in range(18):
        worn = r.random() < (.7 if 5 < u < 13 else .15)
        tread.set(u, 0, *((IRON, 3.5) if worn else (GOLD, 3)))
        tread.add(u, 8, -1.5)
        if worn:
            nose.set(u, 0, IRON, 3)
    riser = Paint(18, 4, IRON, 1)
    riser.row(0, -1)
    riser.row(1, -.5)
    for u in range(2, 16, 3):
        riser.set(u, 2, IRON, 0)
        riser.set(u + 1, 2, IRON, 0)
    for i, (z0, top) in enumerate(STEPS):
        z1 = z0 + 8 if i < 3 else 1
        m.box(part, (-9.0, 0.0, z0), (9.0, top - 1.0, z1), {'north': ('riser', riser)})
        m.box(part, (-9.0, top - 1.0, z0 - .4), (9.0, top, z1 if i < 3 else DECK[0]), {
            'up': ('tread', tread), 'north': ('nose', nose), 'down': ('nose_under', Paint(18, 2, IRON, .5))})
    back = sheet(18, 15, 'back')
    m.box(part, (-9.0, 0.0, 0.0), (9.0, 14.6, 1.0), {'south': ('back', back)})


def sheet(w, h, key):
    """A painted sheet with pressed fields: each field is sunk, so its top and left edge lie in shade and the others catch the light.
    Rivets sit between the fields, a few with a rust run, and rain has splashed soil on the lowest row."""
    p, r = Paint(w, h, TEAL, 2), rng(key)
    p.grain(key, .02, (3, 5), 'x', .5, .8)
    fw, fh = 12, 9
    for v in range(h):
        for u in range(w):
            x, y = u % fw, (h - 1 - v) % fh
            if 2 <= x <= fw - 2 and 2 <= y <= fh - 2:
                p.add(u, v, -.5)
                if x == 2 or y == fh - 2:
                    p.add(u, v, -.5)
                elif x == fw - 2 or y == 2:
                    p.add(u, v, 1)
    for u in range(0, w, fw):
        for v in range(h - 1, -1, -fh):
            if v < h - 1:
                p.set(u, v, IRON, 3)
                if r.random() < .4:
                    rust(p, u, v + 1, f'{key}{u}.{v}', 2)
    p.row(h - 1, -1)
    u = r.randint(0, 3)
    while u < w:
        n = r.randint(2, 6)
        for x in range(u, u + n):
            p.set(x, h - 1, WOOD, r.choice((1, 1.5)))
        u += n + r.randint(2, 7)
    return p


def bent(points, bend=1.6):
    """A tube's centre line with its corners rounded off in two pieces."""
    out = [points[0]]
    for a, b, c in zip(points, points[1:], points[2:]):
        out += [add(b, mul(unit(sub(a, b)), bend)), add(mul(b, .6), mul(add(add(b, mul(unit(sub(a, b)), bend)), add(b, mul(unit(sub(c, b)), bend))), .2)),
                add(b, mul(unit(sub(c, b)), bend))]
    return out + [points[-1]]


def tube_paint(length, key, step=2.5):
    p = steel(6, max(2, round(length)), key, step, 'y')
    for x, d in enumerate((-.5, .5, 1, .5, -.5, -1)):
        p.col(x, d)
    return p


def length(path):
    return sum(norm(sub(b, a)) for a, b in zip(path, path[1:]))


def steel_slide():
    m = Model('yukkuri_slide')
    steel_steps(m)
    panels, rails, chute = m.part('panels'), m.part('handrails'), m.part('chute')
    side = sheet(38, 18, 'side')
    outline = [(-36.6, 0.0), (1.0, 0.0), (1.0, 17.2), (-12.2, 17.2), (-36.6, 5.2)]
    for s in (-1, 1):
        x = s * 9.75
        for face, sign in ((s * 9.2, -s), (s * 9.87, s)):
            m.polygon(panels, [(face, y, z) for z, y in outline], (sign, 0, 0), side, lambda p: (p[2] + 37, 18 - p[1]), 'side')
        flange = steel(8, 28, 'flange', 2, 'y')                      # the folded top edge of the sheet
        for v in range(3, 28, 5):
            flange.set(3, v, IRON, 4)
        m.sweep(rails, bar(1.5, .8, .15), [(s * 9.6, 5.0, -37.0), (s * 9.6, 17.2, -12.2), (s * 9.6, 17.2, -4.0)], flange, 'flange')

        # One bent tube makes the front post and the handrail; the deck posts and pickets are welded in under it.
        line = bent([(x, .3, -37.0), (x, 9.3, -37.0), (x, 21.25, -12.0), (x, 21.25, -4.6), (x, .3, -4.6)])
        m.sweep(rails, pipe(.78, 6), line, tube_paint(length(line), 'rail'), 'rail', smooth=True, up=(1, 0, 0))
        for z in (-21.0, .4):
            top = rail_y(z) - .8 if z < 0 else 21.6
            m.sweep(rails, pipe(.82, 6), [(s * 9.8, top, z), (s * 9.8, .3, z)], tube_paint(18, 'post'), 'post', smooth=True, up=(0, 0, 1),
                    cap=Paint(3, 3, IRON, 3))
        for z in (-33, -29, -25, -17, -13, -8.4):
            foot = 5.2 + (z + 36.6) * 12 / 24.4 if z < -12.2 else 17.2
            m.sweep(rails, pipe(.36, 4), [(x, rail_y(z) - 1.1, z), (x, foot, z)], tube_paint(5, 'picket', 2), 'picket', smooth=True, up=(0, 0, 1))
        plate = Paint(4, 4, IRON, 1.5)
        plate.set(0, 0, IRON, 3.5)
        plate.set(3, 3, IRON, 3.5)
        for z in (-37.0, -21.0, -4.6, .4):
            m.block(rails, (min(s * 8.95, s * 10.75), 0, z - 1.05), (max(s * 8.95, s * 10.75), .5, z + 1.05), lambda w, h, k, f: plate if f == 'up' else Paint(w, h, IRON, 1),
                    'plate')

    p = Paint(64, LENGTH, TEAL, 2.5, wrap=True)
    p.fill(0, 0, 20, LENGTH, TEAL, 1)
    p.grain('enamel', .05, (2, 6), 'y', .5, .6)
    p.shade(BED[0], 0, BED[1], LENGTH, .5)
    for x in (BED[0], BED[1] - 1):
        p.col(x, -1)
    for x in (BED[0] - 1, BED[1]):
        p.col(x, -.5)
    worn_track(p, 'track', IRON, 3, 4.5)
    for v in seam_rows():                                            # lapped sheets: a dark joint and the lit edge below it
        p.row(v, -1.5)
        p.row(v + 1, .5)
        for x in (24, 30, 36, 47, 53, 60):
            p.set(x, v + 2, IRON, 3.5)
    for v, x in zip(seam_rows(), (24, 60, 60)):                      # rust running from a few of the joint bolts
        rust(p, x, v + 3, f'chute{v}', 2)
    rows = trough(m, chute, p, .75, 9.95)
    cap = Paint(22, 8, TEAL, 1.5)
    m.polygon(chute, rows[-1], (0, 0, 1), cap, lambda q: (q[0] + 11, 7 - (q[1] - LIP_Y)), 'chute_end')
    m.polygon(chute, rows[0], (0, 0, -1), cap, lambda q: (q[0] + 11, 23 - q[1]), 'chute_end')
    lip = Paint(6, LENGTH, TEAL, 3)
    for x, d in enumerate((-.5, 0, .5, .5, 0, -1)):
        lip.col(x, d)
    for v in range(LENGTH):
        if rng(f'lip{v}').random() < .22:                            # paint gone where bodies hold on
            lip.set(2, v, IRON, 3.5)
            lip.set(3, v, IRON, 3)
    for s in (-1, 1):
        m.sweep(chute, pipe(.76, 6), lip_line(s * 9.72, .76), lip, 'lip', smooth=True, cap=Paint(3, 3, TEAL, 1.5))
    m.sweep(chute, pipe(.6, 6), [(-9.0, LIP_Y - .45, 39.3), (9.0, LIP_Y - .45, 39.3)], Paint(6, 18, IRON, 3), 'run_lip', smooth=True)
    band = Paint(40, 2, IRON, 2.5)
    band.row(1, -1)
    for x in (2, 13, 27, 37):
        band.set(x, 0, IRON, 4)
    for z in (9.0, 20.5, 32.0):
        y, h = chute_y(z), guard(z) - 1.6
        line = [(10.2, h), (10.2, -1.45), (-10.2, -1.45), (-10.2, h)]
        slope = -K if z < RUN[0] else -K * .85
        rows = [[(a, y + b + d * slope, z + d) for a, b in line] for d in (-.8, .8)]
        m.grid(rails, rows, band, [0, 9, 31, 40], [0, 2], lambda i, j, c, y=y: ((1, 0, 0), (0, -1, 0), (-1, 0, 0))[j], 'band', smooth=False)
    leg = tube_paint(7, 'leg', 2)
    for s in (-1, 1):
        m.sweep(rails, pipe(.6, 6), [(s * 8.6, chute_y(20.5) - 1.3, 20.5), (s * 9.9, .25, 20.5)], leg, 'leg', smooth=True, up=(0, 0, 1))
        m.sweep(rails, pipe(.55, 6), [(s * 8.6, LIP_Y - .9, 36.0), (s * 8.6, .05, 36.0)], leg, 'leg', smooth=True, up=(0, 0, 1))
    m.sweep(rails, pipe(.45, 5), [(-9.0, 3.4, 20.5), (9.0, 3.4, 20.5)], tube_paint(18, 'tie', 2), 'tie', smooth=True)
    return m


# ---- timber -----------------------------------------------------------------------------------------------------------
def boards(ramp, step):
    """A material for block(): sawn boards along the longer side, end grain on the small ends."""
    def paint(w, h, key, face):
        if max(w, h) <= 3 or (face in ('north', 'south') and w <= 3):
            return end_grain(w, h, key, ramp, step + .5)
        p = wood(w, h, key, ramp, step, 'x' if w >= h else 'y')
        return p.bevel(.5, 1)
    return paint


def timber_slide():
    m = Model('yukkuri_slide')
    steps, panels, rails, chute = m.part('steps'), m.part('panels'), m.part('handrails'), m.part('chute')
    # Two boards make a tread; the front one is rounded and pale where it is stepped on.
    for i, (z0, top) in enumerate(STEPS):
        z1 = z0 + 8 if i < 3 else DECK[0]
        riser = wood(18, 4, f'riser{i}', WOOD, 1)
        riser.row(0, -1)
        m.box(steps, (-9.0, 0.0, z0 + .4), (9.0, top - 1.4, z1 if i < 3 else .8), {'north': (f'riser{i}', riser)})
        for j, (a, b) in enumerate(((z0 - .4, z0 + 3.6), (z0 + 3.85, z1))):
            top_paint = wood(18, 4, f'tread{i}{j}', PLANK, 2.5)
            top_paint.row(3, -1)
            top_paint.row(0, .5)
            for u in range(5, 13):
                if j == 0 and rng(f'foot{i}{u}').random() < .7:
                    top_paint.add(u, 0, .5)
                    top_paint.add(u, 1, .5)
            for u in (1, 16):
                top_paint.set(u, 1, IRON, .5)
            front = wood(18, 1, f'front{i}{j}', PLANK, 1.5)
            m.box(steps, (-9.0, top - 1.4, a), (9.0, top, b), {'up': (f'tread{i}{j}', top_paint), 'north': (f'front{i}{j}', front),
                                                               'down': ('under', Paint(4, 2, WOOD, .5))})
    back = Paint(18, 15, WOOD, 1.5)
    for k in range(4):
        plank = wood(18, 4, f'back{k}', WOOD, 1.5)
        for v in range(4):
            for u in range(18):
                if k * 4 + v < 15:
                    back.px[k * 4 + v][u] = plank.px[v][u]
                    if v == 3:
                        back.add(u, k * 4 + v, -1)
    m.box(steps, (-9.0, 0.0, 0.0), (9.0, 14.6, .8), {'south': ('back', back)})

    bracket = Paint(3, 3, IRON, 1.5).bevel(1, .5)
    bracket.set(1, 1, IRON, 3.5)
    for s in (-1, 1):
        # Side boards stepped like the stairs, each a little proud of or behind the next.
        for k, (z0, top) in enumerate(STEPS):
            shift = (.0, .22, .08, .3)[k]
            lo, hi = sorted((s * (9.15 + shift / 2), s * (9.95 + shift)))
            m.block(panels, (lo, top - 4 + (.12 if k else 0), z0 - .3), (hi, top - .1, .4), boards(PLANK, 2 - .5 * (k % 2)), f'board{k}', skip=('down',))
        lo, hi = sorted((s * 9.3, s * 10.1))
        m.block(panels, (lo, 17.6, -11.6), (hi, 20.2, -3.6), boards(PLANK, 2), 'guard_board')
        x = s * 9.85
        post = wood(8, 23, 'post', WOOD, 2, 'y')
        post.shade(0, 21, 8, 23, -1)
        head = end_grain(3, 3, 'head', WOOD, 3)
        for z, top in ((-37.2, 10.9), (-20.6, 18.7), (-4.4, 23.0), (.6, 23.0)):
            m.sweep(rails, bar(2.1, 2.1, .3), [(x, top - .4, z), (x, .02, z)], post, 'post', up=(0, 0, 1))
            m.sweep(rails, bar(2.1, 2.1, .3), [(x, top, z), (x, top - .4, z)], Paint(8, 1, WOOD, 3), 'post_head', up=(0, 0, 1), cap=head,
                    size=lambda i: .72 if i == 0 else 1)
        beam = wood(8, 28, 'beam', PLANK, 2.5, 'y')
        for a, b, w in (((x, 9.3, -36.9), (x, 17.2, -20.4), 1.3), ((x, 17.2, -20.4), (x, 21.3, -11.8), 1.42), ((x, 21.3, -11.8), (x, 21.3, -4.5), 1.3)):
            m.sweep(rails, bar(w, w + .1, .25), [a, b], beam, 'beam')
        picket = wood(6, 6, 'picket', PLANK, 1.5, 'y')
        for z, foot in ((-32.4, 4), (-25.4, 8), (-15.6, 12)):
            m.sweep(rails, bar(1.0, 1.2, .2), [(x, rail_y(z) - 1.4, z), (x, foot - .3, z)], picket, 'picket', up=(0, 0, 1))
        # Iron angle plates on the posts, bolted through.
        face = s * 10.98
        for z, y in ((-37.2, 2.0), (-20.6, 2.0), (-20.6, 10.0), (-4.4, 2.0), (-4.4, 14.0), (.6, 14.0), (.6, 2.0)):
            lo, hi = sorted((s * 10.6, face))
            m.box(rails, (lo, y - 1.2, z - 1.2), (hi, y + 1.2, z + 1.2), {
                ('east' if s > 0 else 'west'): ('bracket', bracket), 'up': ('bracket_edge', Paint(1, 1, IRON, 3)),
                'north': ('bracket_edge', Paint(1, 1, IRON, 3)), 'south': ('bracket_edge', Paint(1, 1, IRON, 3))})

    p = Paint(64, LENGTH, IRON, 3, wrap=True)
    p.fill(0, 0, 20, LENGTH, IRON, 1)
    p.grain('sheet', .10, (4, 9), 'y', .5, .5)
    for x in (BED[0], BED[1] - 1):
        p.col(x, -1.5)
    for x in (BED[0] + 1, BED[1] - 2):
        p.col(x, -.5)
    worn_track(p, 'polish', IRON, 3.5, 6)
    for v in seam_rows():
        p.row(v, -1)
        for x in (34, 39, 44, 49):
            p.set(x, v + 1, IRON, 1)
    rows = trough(m, chute, p, 1.2, 9.24)
    m.polygon(chute, rows[-1], (0, 0, 1), Paint(22, 8, IRON, 2), lambda q: (q[0] + 11, 7 - (q[1] - LIP_Y)), 'chute_end')
    m.polygon(chute, rows[0], (0, 0, -1), Paint(22, 8, IRON, 1), lambda q: (q[0] + 11, 23 - q[1]), 'chute_start')
    m.sweep(chute, pipe(.6, 6), [(-9.0, LIP_Y - .45, 39.3), (9.0, LIP_Y - .45, 39.3)], Paint(6, 18, IRON, 3.5), 'run_lip', smooth=True)
    # Side boards: teal paint over wood, peeled along the top edge and at the foot.
    paint = Paint(16, LENGTH, TEAL, 2, wrap=True)
    paint.grain('peel', .12, (2, 6), 'y', .5, .5)
    r = rng('peel')
    for v in range(LENGTH):
        for u in range(16):
            edge = u in (5, 6, 7, 13, 14, 15, 0)
            if r.random() < (.33 if edge else .07):
                for i in range(r.randint(1, 4)):
                    paint.set(u, v + i, PLANK, 2.5 if edge else 2)
    for v in seam_rows():
        paint.row(v, -1)
    for s in (-1, 1):
        for a, b in ((-1.3, 2.15), (2.3, 0)):                        # two boards on edge, one above the other
            rows = []
            for z in STATIONS:
                top = b if b else guard(z)
                y, z = chute_y(z), z + (-.08 if z == STATIONS[0] else .05 if z == STATIONS[-1] else 0)
                x0, x1 = (9.12, 10.4) if b else (9.12, 10.5)
                rows.append([(s * q, y + w, z) for q, w in ((x0, a), (x1, a), (x1, top - .3), (x1 - .3, top), (x0 + .3, top), (x0, top - .3))])
            sec = ((0, -1), (1, 0), (.7, .7), (0, 1), (-.7, .7), (-1, 0))
            m.grid(chute, rows, paint, [0, 2, 6, 7, 8, 9, 14], [LENGTH * k / (len(rows) - 1) for k in range(len(rows))],
                   lambda i, j, c, s=s: (s * sec[j][0], sec[j][1], 0), 'side_board', closed=True, smooth=False, smooth_rows=range(1, len(rows) - 1))
            for k, n in ((0, -1), (-1, 1)):
                m.polygon(chute, rows[k], (0, 0, n), end_grain(3, 5, 'board_end', PLANK, 2.5), lambda q, r0=rows[k][0]: (abs(q[0]) - 9, 4.5 - (q[1] - r0[1])), 'board_end')
        # A crossed pair of posts carries the chute half way down, a block its end.
        m.sweep(rails, bar(1.6, 1.6, .25), [(s * 9.0, chute_y(20) - 1.3, 20.0), (s * 9.8, .2, 20.0)], wood(8, 7, 'prop', WOOD, 2, 'y'), 'prop', up=(0, 0, 1))
        lo, hi = sorted((s * 7.4, s * 10.2))
        m.block(rails, (lo, 0, 34.6), (hi, LIP_Y - 1.25 + .9, 37.4), boards(WOOD, 2), 'sill')
    m.sweep(rails, bar(1.2, 1.4, .2), [(-9.2, 3.2, 20.0), (9.2, 3.2, 20.0)], wood(8, 18, 'tie', WOOD, 2, 'y'), 'tie')
    return m


STYLES = {'steel': steel_slide, 'timber': timber_slide}


def yukkuri_slide(style):
    return STYLES[style](), collision(), {}
