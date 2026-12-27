"""The slide, all of wood: four steps from -z, a deck at y 16 and a chute that runs out at +z; bodies touch the treads and the chute bed.

A joiner's piece: two wide cheek boards cut in one sweep from the stairs to the end of the chute, with a round window beside the deck;
treads and cross pieces are tenoned through them, the bed is long boards rubbed pale.
"""
import math
from surface import PLANK, WOOD, Model, Paint, end_grain, lerp, rng, wood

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


# ---- joiner -----------------------------------------------------------------------------------------------------------
HOLE = (-5.6, 19.1, 2.5)                                             # a round window beside the deck


def outline():
    """The cheek board from the side, (z, y): up the stairs, level at the deck, down with the chute, and a low arch under it."""
    top = [(-37.6, 0.0), (-37.6, 8.4), (-37.0, 9.9), (-35.6, 10.9), (-15.0, 20.9), (-12.0, 22.1), (-8.6, 22.6), (-2.6, 22.6), (0.0, 22.3)]
    top += [(z, chute_y(z) + guard(z) + .3) for z in (2.0, 4.0, 6.5, 12.0, 18.0, 24.0, 29.0, 33.0, 36.0)]
    top += [(38.4, 4.0), (39.5, 3.0), (39.85, 1.6), (39.85, 0.0), (33.6, 0.0)]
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


def yukkuri_slide():
    return joiner_slide(), collision(), {}
