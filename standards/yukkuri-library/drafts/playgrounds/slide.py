"""The slide, all of wood: four steps from -z, a deck at y 16 and a chute that runs out at +z; bodies touch the treads and the chute bed.

log:    treads and deck of split trunks on a pile of whole ones, posts with their bark on and peeled poles tied to them, and a chute that is
        one thick trunk, hollowed out and rubbed smooth, lying on another.
joiner: two wide cheek boards cut in one sweep from the stairs to the end of the chute, with a round window beside the deck; treads and
        cross pieces are tenoned through them, the bed is long boards rubbed pale.
"""
import math
from surface import LEAF, PLANK, ROPE, WOOD, Model, Paint, add, end_grain, lerp, norm, pipe, rng, sub, wood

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


LENGTH = 48                                                        # texels down the chute


# ---- log --------------------------------------------------------------------------------------------------------------
def rings(w, h, key, cy=None, bark=True):
    """A sawn trunk: growth rings round the heart, a dark line of bark where the cut ends."""
    p, r = Paint(w, h, PLANK, 3), rng(key)
    cx, cy = (p.w - 1) / 2, (p.h - 1) / 2 if cy is None else cy
    far = max(cx, .5)
    for y in range(p.h):
        for x in range(p.w):
            d = math.hypot(x - cx, y - cy)
            if bark and d > far - .35:
                p.set(x, y, WOOD, 1)
            elif round(d) % 2 == 1:
                p.add(x, y, -.5 if r.random() < .8 else -1)
            elif d < .8:
                p.add(x, y, -1)
    return p


def bark(w, h, key, step=1.5):
    """Bark along the trunk: long ridges and a few dark cracks between them."""
    p, r = Paint(w, h, WOOD, step, True), rng(key)
    for x in range(p.w):
        y = -r.randint(0, 5)
        while y < p.h:
            n, d = r.randint(5, 12), r.choice((-.5, 0, 0, 0, .5))
            for v in range(max(0, y), min(p.h, y + n)):
                p.add(x, v, d)
            if r.random() < .4:
                p.add(x, y + n, -1)
            y += n + 1
    return p


def round_log(m, part, a, b, r, key, sides=8, paint=None, up=(0.0, 1.0, 0.0)):
    n = norm(sub(b, a))
    d = max(2, round(2 * r))
    m.sweep(part, pipe(r, sides), [a, b], paint or bark(max(6, round(math.tau * r)), max(2, round(n)), key), key, smooth=True, up=up,
            cap=rings(d, d, key + 'end', bark=r > 1.2))


def split_log(m, part, z0, z1, top, reach, key, foot=False):
    """Half a trunk laid across with its flat side up: a tread. The bark hangs below, the ends show the rings."""
    w = (z1 - z0) / 2
    section = [(-w, 0), (w, 0), (w * .93, -1.5), (w * .66, -3.05), (w * .3, -3.85), (-w * .3, -3.85), (-w * .66, -3.05), (-w * .93, -1.5)]
    flat = round(2 * w)
    p = bark(flat + 13, 20, key)
    face = wood(flat, 20, key + 'face', PLANK, 3, 'y')
    r = rng(key + 'wear')
    for v in range(20):
        for u in range(flat):
            p.px[v][u] = face.px[v][u]
        for u in (0, flat - 1):
            p.add(u, v, .5 if r.random() < .6 else 0)
        if foot and 5 < v < 14:                                      # rubbed pale where everybody climbs
            for u in range(1, flat - 1):
                if r.random() < .5:
                    p.add(u, v, .5)
    p.shade(2, 4 + r.randint(0, 8), 3, 12 + r.randint(0, 6), -1)      # one drying crack
    m.sweep(part, section, [(-reach, top, (z0 + z1) / 2), (reach, top, (z0 + z1) / 2)], p, key,
            cap=rings(round(2 * w), 8, key + 'end', cy=4))


def lashing(m, part, at, r, key, up=(0.0, 0.0, 1.0)):
    """Rope wound round a post where a rail is tied on."""
    p = Paint(8, 3, ROPE, 2.5)
    for v in range(3):
        for u in range(8):
            p.add(u, v, (-.5, .5, -1)[(v + u // 3) % 3])
    m.sweep(part, pipe(r, 8), [add(at, (0, -1.25, 0)), add(at, (0, 1.25, 0))], p, 'lashing', smooth=True, up=up, cap=Paint(3, 3, ROPE, 1.5))


TRUNK = (11.6, 1.0, 7.2)                                             # half width, height of the widest place over the bed, depth below it
HOLLOW = ((-9.0, None), (-8.75, 1.7), (-7.3, .4), (-4.6, 0.0), (4.6, 0.0), (7.3, .4), (8.75, 1.7), (9.0, None))
LOG_STATIONS = [.9, 3.0, 8.0, 13.0, 18.0, 23.0, 28.0, RUN[0], 33.5, 36.0, RUN[1], CHUTE_END - .1]


def trunk_side(z, s):
    """The bark's line from the rim down to the belly of the trunk, or to the grass where it lies on the ground."""
    wide, mid, deep = TRUNK
    y, h = chute_y(z), guard(z)
    end = math.asin(min(1.0, max(0.0, (y + mid - .03) / deep)))
    line = [(wide * math.sqrt(1 - ((h - mid) / 16) ** 2), h)]
    line += [(wide * math.cos(end * k / 5), mid - deep * math.sin(end * k / 5)) for k in range(6)]
    return [(s * x, y + v, z) for x, v in line]


def log_slide():
    m = Model('yukkuri_slide')
    steps, panels, rails, chute = m.part('steps'), m.part('panels'), m.part('handrails'), m.part('chute')
    # Treads: split trunks, each reaching back under the next.
    for i, (z0, top) in enumerate(STEPS[:-1]):
        split_log(m, steps, z0, z0 + 10.5, top, (9.7, 9.4, 9.8)[i], f'tread{i}', True)
    split_log(m, steps, -12.0, -5.65, 16.0, 9.6, 'deck0', True)
    split_log(m, steps, -5.55, .85, 16.0, 9.8, 'deck1')
    # What they rest on: a pile of whole trunks.
    for k, (z, y, r, reach) in enumerate(((-22.9, 2.0, 2.0, 9.2), (-14.7, 4.0, 4.0, 9.5), (-6.6, 4.0, 4.0, 9.1), (-10.7, 8.5, 2.05, 9.6), (-2.3, 9.1, 2.6, 9.3),
                                          (-18.7, 1.4, 1.4, 9.4), (-1.3, 1.5, 1.5, 9.5))):
        round_log(m, panels, (-reach, y + .03, z), (reach, y + .03, z), r, f'pile{k}', 10 if r > 3 else 8)
    peeled = wood(6, 27, 'peeled', PLANK, 2.5, 'y', True)
    for u in range(6):
        peeled.col(u, (.5, .5, 0, -.5, -1, 0)[u])
    for s in (-1, 1):
        x = s * 11.2
        for k, (z, top) in enumerate(((-35.6, 12.2), (-19.4, 19.6), (-10.9, 24.2), (-1.1, 24.2))):
            round_log(m, rails, (x, .03, z), (x + s * .15, top, z + (.2, -.3, .1, 0)[k]), 1.5, f'post{k}', 8, up=(0, 0, 1))
            rail = rail_y(z) - .9 if z < -12 else 21.3
            lashing(m, rails, (x - s * .1, rail, z), 1.95, f'lash{k}')
        inner = s * 9.75
        for drop in (0, 6.2):                                        # peeled poles tied to the inside of the posts
            lo, hi = (-37.4, 9.0 - drop), (-10.2, 22.05 - drop)
            if drop:
                lo = (-34.6, 10.35 - drop)
            m.sweep(rails, pipe(.85, 6), [(inner, lo[1], lo[0]), (inner, hi[1], hi[0])], peeled, 'pole', smooth=True, cap=rings(2, 2, 'pole_end', bark=False))
        for y in (21.3, 18.3):
            m.sweep(rails, pipe(.8, 6), [(inner + s * .1, y, -13.0), (inner + s * .1, y, .8)], peeled, 'pole', smooth=True, cap=rings(2, 2, 'pole_end', bark=False))

    # The chute: one thick trunk, hollowed out and rubbed smooth.
    along = [0.0]
    for a, b in zip(LOG_STATIONS, LOG_STATIONS[1:]):
        along.append(along[-1] + math.hypot(b - a, chute_y(b) - chute_y(a)))
    vs = [LENGTH * a / along[-1] for a in along]
    inner = Paint(31, LENGTH, PLANK, 2.5)
    grain = wood(31, LENGTH, 'hollow', PLANK, 2.5, 'y')
    inner.px = grain.px
    inner.grain('hollow+', .05, (4, 10), 'y', .5, .3)
    for u, d in ((0, 0), (5, -.5), (6, -1), (7, -.5), (23, -.5), (24, -1), (25, -.5)):
        inner.col(u, d)
    r = rng('slid')
    for x in range(9, 22):                                           # the way everybody slides
        off = abs(x - 15)
        for y in range(3, LENGTH):
            if off < 5.5 * (y / LENGTH) ** .4 - r.random():
                inner.add(x, y, .5 if off > 2 else 1)
    for x, y0, y1 in ((8, 6, 17), (22, 20, 35), (3, 26, 38), (28, 8, 20)):
        inner.shade(x, y0, x + 1, y1, -1)
    rows = [[(x, chute_y(z) + (guard(z) if y is None else y), z) for x, y in HOLLOW] for z in LOG_STATIONS]
    m.grid(chute, rows, inner, [0, 5, 7, 10, 21, 24, 26, 31], vs, lambda i, j, c: (-c[0] * .2, 1, 0), 'hollow', smooth=True,
           smooth_rows=range(1, len(rows) - 1))
    rim = Paint(3, LENGTH, PLANK, 3.5)
    rim.grain('rim', .12, (2, 5), 'y', .5, .3)
    rim.col(2, -1)
    outer = bark(18, LENGTH, 'trunk')
    outer.wrap = False
    for u in range(7, 18):                                           # moss creeps up from where it lies in the grass
        reach = 17 - abs(u - 12) + rng(f'moss{u}').randint(-2, 2)
        for v in range(LENGTH - reach, LENGTH):
            outer.set(u, v, LEAF, rng(f'm{u // 2}.{v // 2}').choice((1, 1.5, 1.5, 2)))
    face = rings(26, 18, 'butt', cy=8, bark=False)
    for s in (-1, 1):
        side = [trunk_side(z, s) for z in LOG_STATIONS]
        m.grid(chute, side, outer, [0, 5, 7, 10, 13, 16, 18], vs, lambda i, j, c, s=s: (s, -.2 if j == 0 else -.6 * j, 0), 'trunk', smooth=True,
               smooth_rows=range(1, len(side) - 1))
        m.grid(chute, [[(s * 9.0, line[0][1], line[0][2]), line[0]] for line in side], rim, [0, 3], vs, lambda i, j, c: (0, 1, 0), 'rim', smooth=False)
        for z, n in ((LOG_STATIONS[0], -1), (LOG_STATIONS[-1], 1)):
            y = chute_y(z)
            half = trunk_side(z, s)
            bottom = half[-1][1]
            ring = half + ([(0.0, bottom, z)] if abs(half[-1][0]) > .01 else [])
            ring += [(s * q, y + (guard(z) if v is None else v), z) for q, v in ((0.0, 0.0), (4.6, 0.0), (7.3, .4), (8.75, 1.7), (9.0, None))]
            m.polygon(chute, ring, (0, 0, n), face, lambda q, y=y: (13 + q[0], 8.5 - (q[1] - y - 1)), 'butt')
    # Two sawn-off branches, and the trunk it lies on.
    for s, z, h, r, out in ((1, 11.5, .6, 1.7, (3.4, 1.7, 1.2)), (-1, 24.0, 1.2, 1.3, (2.6, 1.6, -1.0))):
        foot = (s * 10.9, chute_y(z) + h, z)
        round_log(m, chute, foot, add(foot, (s * out[0], out[1], out[2])), r, f'branch{s}', 8)
    y = chute_y(17.0) + TRUNK[1] - TRUNK[2]
    round_log(m, panels, (-13.4, y / 2 + .1, 17.0), (13.0, y / 2 + .1, 17.0), y / 2 + .05, 'cradle', 8)
    return m


# ---- joiner -----------------------------------------------------------------------------------------------------------
HOLE = (-5.6, 19.1, 2.5)                                             # a round window beside the deck


def outline():
    """The cheek board from the side, (z, y): up the stairs, level at the deck, down with the chute, and a low arch under it."""
    top = [(-37.6, 0.0), (-37.6, 8.4), (-37.0, 9.9), (-35.6, 10.9), (-15.0, 20.9), (-12.0, 22.1), (-8.6, 22.6), (-2.6, 22.6), (0.0, 22.3)]
    top += [(z, chute_y(z) + guard(z) + .3) for z in (2.0, 4.0, 6.5, 12.0, 18.0, 24.0, 29.0, 33.0, 36.0)]
    top += [(38.4, 4.0), (39.6, 3.0), (40.0, 1.6), (40.0, 0.0), (33.6, 0.0)]
    arch = [(32.0, 1.3), (29.0, 2.2), (24.0, 3.9), (18.0, 6.0), (13.0, 7.2), (9.0, 7.0), (6.2, 5.4), (4.6, 3.0), (4.0, 0.0)]
    return top + arch


def joiner_slide():
    m = Model('yukkuri_slide')
    steps, panels, rails, chute = m.part('steps'), m.part('panels'), m.part('handrails'), m.part('chute')
    line = outline()
    cheek = Paint(78, 24, PLANK, 2)
    for k, v0 in enumerate(range(0, 24, 6)):                         # four wide boards glued edge to edge
        plank = wood(78, 6, f'cheek{k}', PLANK, (3.5, 3, 3.5, 3)[k])
        for v in range(6):
            cheek.px[v0 + v] = plank.px[v]
        if k:
            cheek.row(v0, -1)
    z0, y0, r = HOLE
    cut = [(z0 + r * math.sin(math.pi * k / 6), y0 + r * math.cos(math.pi * k / 6)) for k in range(7)]
    k = next(i for i in range(len(line)) if line[i][0] <= z0 < line[i + 1][0])
    a, b = line[k], line[k + 1]
    peak = (z0, lerp(a[1], b[1], (z0 - a[0]) / (b[0] - a[0])))
    front = line[:k + 1] + [peak] + [(2 * z0 - z, y) for z, y in cut] + [(z0, 0.0)]
    rear = [peak] + line[k + 1:] + [(z0, 0.0)] + cut[::-1]
    edge = Paint(2, 128, PLANK, 3.5, True)
    edge.grain('edge', .12, (3, 7), 'y', .5, .4)
    edge.col(1, -.5)
    for s in (-1, 1):
        for x, sign in ((s * 9.0, -s), (s * 10.5, s)):
            for half in (front, rear):
                m.polygon(panels, [(x, y, z) for z, y in half], (sign, 0, 0), cheek, lambda p: (p[2] + 38, 24 - p[1]), 'cheek')
        walk = [i for i in range(len(line)) if line[i][1] > 0 or line[(i + 1) % len(line)][1] > 0]
        far = 0.0
        for i in walk:
            (za, ya), (zb, yb) = line[i], line[(i + 1) % len(line)]
            n = math.hypot(zb - za, yb - ya)
            face = (0, zb - za, -(yb - ya))                           # the outline runs over the top towards +z: its left side is outside
            v = far % 100
            m.quad(panels, [(s * 9.0, ya, za), (s * 10.5, ya, za), (s * 10.5, yb, zb), (s * 9.0, yb, zb)], face, m.reg(edge, 'edge'),
                   [(0, v), (2, v), (2, v + n), (0, v + n)])
            far += n
        whole = cut + [(2 * z0 - z, y) for z, y in cut[-2:0:-1]]
        for (za, ya), (zb, yb) in zip(whole, whole[1:] + whole[:1]):
            m.quad(panels, [(s * 9.0, ya, za), (s * 10.5, ya, za), (s * 10.5, yb, zb), (s * 9.0, yb, zb)],
                   (0, y0 - (ya + yb) / 2, z0 - (za + zb) / 2), m.reg(edge, 'edge'), [(0, 0), (2, 0), (2, 1.4), (0, 1.4)])

    # Thick treads on darker risers, their tenons pushed through the cheeks and pegged.
    tenon = end_grain(5, 2, 'tenon', WOOD, 3)
    for i, (a, top) in enumerate(STEPS):
        b = a + 8 if i < 3 else 1.0
        riser = wood(18, 4, f'riser{i}', WOOD, 1.5)
        riser.row(0, -1)
        m.box(steps, (-9.0, 0.0, a + .6), (9.0, top - 1.5, b + (.6 if i < 3 else 0)), {'north': (f'riser{i}', riser)})
        tread = wood(18, round(b - a), f'tread{i}', PLANK, 3)
        tread.row(tread.h - 1, -1)
        for v in range(4):
            for u in range(4, 14):
                if rng(f'foot{i}.{u}.{v}').random() < .6 - .12 * v:
                    tread.add(u, v, .5)
        nose = wood(18, 2, f'nose{i}', PLANK, 2)
        nose.row(0, 1)
        m.box(steps, (-9.0, top - 1.5, a - .4), (9.0, top, b), {'up': (f'tread{i}', tread), 'north': (f'nose{i}', nose), 'down': ('under', Paint(4, 2, WOOD, .5))})
        for s in (-1, 1):
            lo, hi = sorted((s * 10.4, s * 11.15))
            c = a + 3.4
            m.box(rails, (lo, top - 1.8, c - 2.2), (hi, top - .1, c + 2.2), {('east' if s > 0 else 'west'): ('tenon', tenon), 'up': ('tenon_up', Paint(1, 4, WOOD, 3.5)),
                  'down': ('tenon_down', Paint(1, 4, WOOD, .5)), 'north': ('tenon_side', Paint(1, 2, WOOD, 2)), 'south': ('tenon_side', Paint(1, 2, WOOD, 2))})
    m.box(steps, (-9.0, 0.0, .2), (9.0, 14.8, 1.0), {'south': ('back', wood(18, 15, 'back', WOOD, 1.5))})

    # Five long boards make the bed, rubbed pale and smooth down the middle.
    bed = Paint(18, LENGTH, PLANK, 2.5)
    for k, (u0, u1) in enumerate(((0, 4), (4, 7), (7, 11), (11, 14), (14, 18))):
        board = wood(u1 - u0, LENGTH, f'bed{k}', PLANK, 2.5, 'y')
        for v in range(LENGTH):
            bed.px[v][u0:u1] = board.px[v]
        if u0:
            bed.col(u0, -1)
    bed.col(0, -1)
    bed.col(17, -1)
    r = rng('rubbed')
    for x in range(2, 16):
        off = abs(x - 8.5)
        for y in range(3, LENGTH):
            if off < 5.5 * (y / LENGTH) ** .4 - r.random():
                bed.add(x, y, .5 if off > 2 else 1)
    zs = [.98, *STATIONS[2:-1], CHUTE_END - .6]
    along = [0.0]
    for a, b in zip(zs, zs[1:]):
        along.append(along[-1] + math.hypot(b - a, chute_y(b) - chute_y(a)))
    vs = [LENGTH * a / along[-1] for a in along]
    m.grid(chute, [[(-9.0, chute_y(z), z), (9.0, chute_y(z), z)] for z in zs], bed, [0, 18], vs, lambda i, j, c: (0, 1, 0), 'bed', smooth=False,
           smooth_rows=range(1, len(zs) - 1))
    low = [z for z in zs if chute_y(z) > 1.6]
    m.grid(chute, [[(-9.0, chute_y(z) - 1.4, z), (9.0, chute_y(z) - 1.4, z)] for z in low], wood(18, 36, 'bed_under', WOOD, 1, 'y'), [0, 18],
           [36 * i / (len(low) - 1) for i in range(len(low))], lambda i, j, c: (0, -1, 0), 'bed_under', smooth=False)
    m.box(chute, (-9.0, 0.03, CHUTE_END - .7), (9.0, LIP_Y, CHUTE_END - .6), {'south': ('bed_end', Paint(18, 1, PLANK, 1.5))})
    for z in (10.0, 21.5, 32.0):                                     # cross pieces under the bed, tenoned like the treads
        y = chute_y(z) - 1.4
        if y - 1.6 > .1:
            m.box(chute, (-9.0, y - 1.6, z - 1.2), (9.0, y + .4, z + 1.2), {f: ('cross', wood(18, 2, 'cross', WOOD, 2)) for f in ('down', 'north', 'south')})
        for s in (-1, 1):
            lo, hi = sorted((s * 10.4, s * 11.15))
            m.box(rails, (lo, y - .5, z - 1.6), (hi, y + 1.1, z + 1.6), {('east' if s > 0 else 'west'): ('tenon', tenon), 'up': ('tenon_up', Paint(1, 4, WOOD, 3.5)),
                  'down': ('tenon_down', Paint(1, 4, WOOD, .5)), 'north': ('tenon_side', Paint(1, 2, WOOD, 2)), 'south': ('tenon_side', Paint(1, 2, WOOD, 2))})
    return m


STYLES = {'log': log_slide, 'joiner': joiner_slide}


def yukkuri_slide(style):
    return STYLES[style](), collision(), {}
