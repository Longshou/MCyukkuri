"""The tunnel: a round pipe lying along z, with a raised collar at both mouths and a flat floor at y 3 inside.

glazed: a thrown clay pipe. The barrel is bare terracotta with finger ridges, the collars were dipped in a cream glaze that has run
        down in drops and chipped at the lips; two timber chocks keep it from rolling.
brick:  a vault of bricks. Courses run along the barrel with lime mortar, a ring of upright bricks makes each mouth, single bricks are
        burnt dark, pushed out or mossy, and brick footings hold it.
"""
import math
from surface import (ANKO, CREAM, IRON, LEAF, PAPER, PLANK, SAND, TERRA, WOOD, Model, Paint, add, boxes, end_grain, lerp, mul, rng, unit, wood)

CY, RO, RS, RB, FLOOR = 14.5, 14.5, 15.8, 13.0, 3.0
TZ0, TZ1 = -22.0, 22.0
COLLAR_Z = 16.5


def collision():
    cells = set()
    for z in range(int(TZ0), int(TZ1)):
        r = RS if abs(z + .5) >= COLLAR_Z else RO
        for x in range(-17, 17):
            for y in range(0, 32):
                d = (x + .5) ** 2 + (y + .5 - CY) ** 2
                if (d <= r * r or (y < 3 and abs(x + .5) <= 10.0)) and not (d < RB * RB and y + .5 > FLOOR):
                    cells.add((x, y, z))
    return boxes(cells)


def arch(r, clip, n):
    """n + 1 points of the circle above y = clip, from the right foot over the crown to the left foot."""
    s = (clip - CY) / r
    a0 = -math.pi / 2 if s <= -1 else math.asin(s)
    return [(r * math.cos(a), CY + r * math.sin(a)) for a in (a0 + (math.pi - 2 * a0) * k / n for k in range(n + 1))]


def shell(m, part, prof, patch, vs, n, key, smooth=True, smooth_rows=()):
    """The outside: profile [(z, radius)] along the pipe over an arch that stops just above the ground."""
    rows = [[(x, y, z) for x, y in arch(r, .06, n)] for z, r in prof]

    def facing(i, j, c):
        (z0, r0), (z1, r1) = prof[i], prof[i + 1]
        return add(mul(unit((c[0], c[1] - CY, 0)), z1 - z0), (0, 0, r0 - r1))
    m.grid(part, rows, patch, [patch.w * j / n for j in range(n + 1)], vs, facing, key, smooth=smooth, smooth_rows=smooth_rows)


def bore(m, part, walls, floor, zs, n, key, smooth=True):
    """The inside: the vault over the floor, and the floor as its own plane."""
    vs = [z - TZ0 for z in zs]
    rows = [[(x, y, z) for x, y in arch(RB, FLOOR, n)] for z in zs]
    m.grid(part, rows, walls, [walls.w * j / n for j in range(n + 1)], vs, lambda i, j, c: (-c[0], CY - c[1], 0), key, smooth=smooth)
    x = arch(RB, FLOOR, n)[0][0]
    m.grid(part, [[(x, FLOOR, z), (-x, FLOOR, z)] for z in zs], floor, [0, floor.w], vs, lambda i, j, c: (0, 1, 0), key + '_floor', smooth=False)


def depth_shade(p):
    """Daylight falls off from both mouths."""
    for v in range(p.h):
        d = min(v, p.h - 1 - v)
        p.row(v, -(0 if d < 2 else .5 if d < 5 else 1 if d < 9 else 1.5 if d < 14 else 2))


ZS = [TZ0 + .7, -16.0, -10.0, 0.0, 10.0, 16.0, TZ1 - .7]


# ---- glazed clay ------------------------------------------------------------------------------------------------------
def glazed():
    m = Model('ceramic_tunnel')
    part = m.part('pipe')
    n, W, H = 28, 80, 48
    # Finger ridges on the barrel are real steps in the profile; the lips are rounded over.
    ridge = [(-12.5, 0), (-11.9, .35), (-10.9, .35), (-10.3, 0), (-.9, 0), (-.4, .3), (.4, .3), (.9, 0), (10.3, 0), (10.9, .35), (11.9, .35), (12.5, 0)]
    prof = [(TZ0, RS - 1.1), (TZ0 + .5, RS - .2), (TZ0 + 1.3, RS), (-COLLAR_Z - .6, RS), (-COLLAR_Z, RS - .4), (-COLLAR_Z + .6, RO)]
    prof += [(z, RO + d) for z, d in ridge]
    prof += [(-z, r) for z, r in reversed(prof[:6])]
    vs = [(z - TZ0) * H / 44 for z, _ in prof]
    p, r = Paint(W, H, TERRA, 2.5), rng('clay')
    p.grain('turn', .045, (5, 14), 'x', .5, .4)                      # the clay was turned: every streak runs round
    p.grain('grit', .015, (1, 2), 'x', .5, .3)
    row = lambda z: round((z - TZ0) * H / 44)
    for z in (-10.2, 1.0, 12.6):
        p.row(row(z), -.5)
    for z in (-11.6, -.4, 11.0):
        p.row(row(z), .5)
    edge = row(-COLLAR_Z)                                            # first bare row behind the collar
    for back in (False, True):
        at = (lambda v: H - 1 - v) if back else (lambda v: v)
        u, tips = 0, []
        while u < W:                                                 # the edge of the glaze: a wave with drops hanging from it
            broad, run = r.choice(((2, 6), (2, 8), (3, 4), (3, 9), (4, 1), (5, 0), (5, 1), (6, 0), (4, 2)))
            tips += [run - (1 if broad > 2 and i in (0, broad - 1) and run else 0) for i in range(broad)]
            u += broad
        for u, run in enumerate(tips[:W]):
            for v in range(edge + 1 + run):
                p.set(u, at(v), CREAM, 3)
                if v in (0, 2):
                    p.add(u, at(v), .5)
                if v == edge - 1:
                    p.add(u, at(v), -.5)
            if run > 2:                                              # a drop is thick at its tip
                p.add(u, at(edge + run), -.5)
                p.add(u, at(edge + run - 1), .5)
            p.add(u, at(edge + run + 1), -1)                         # and the glaze stands proud of the clay
        for _ in range(5):                                           # lips and collar chipped down to the clay
            u, v = r.randint(2, W - 4), r.choice((0, 0, 3, 5))
            for i in range(r.randint(1, 3)):
                p.set(u + i, at(v), TERRA, 2)
    for v in range(H):                                               # shade and damp toward the ground, moss at the foot
        for k, d in ((0, -1), (1, -.5), (2, -.5), (3, -.5)):
            p.add(k, v, d)
            p.add(W - 1 - k, v, d)
        for u in (0, 1, 2, W - 1, W - 2, W - 3):
            if r.random() < (.6 if u in (0, W - 1) else .25):
                p.set(u, v, LEAF, r.choice((1, 1.5, 2)))
    shell(m, part, prof, p, vs, n, 'shell', smooth_rows=[1, 2, 3, 4, 7, 8, 11, 12, 13, 14, 17, 18, 19, 20])

    walls = Paint(64, 44, TERRA, 2)
    walls.grain('inside', .05, (5, 12), 'x', .5, .4)
    for v in (5, 11, 17, 22, 27, 33, 39):
        walls.row(v, -.5)
        walls.row(v + 1, .5)
    for v in range(44):
        for u in (0, 1, 62, 63):
            walls.add(u, v, -.5)
    depth_shade(walls)
    for v in range(4, 40):
        for u in range(64):
            ramp, step = walls.px[v][u]
            if step < .6:
                walls.set(u, v, ANKO, step + .5)
    floor = Paint(13, 44, TERRA, 2.5)
    floor.grain('floor', .12, (2, 5), 'y', .5, .5)
    for v in range(44):                                              # the middle rubbed pale by those who crawl through, sand along the sides
        for u in range(4, 9):
            floor.add(u, v, .5)
        for u in (0, 1, 11, 12):
            if r.random() < .6:
                floor.set(u, v, SAND, 1.5)
    depth_shade(floor)
    bore(m, part, walls, floor, ZS, 28, 'bore')
    lip = Paint(64, 2, CREAM, 3.5)
    lip.row(1, -1)
    for _ in range(9):
        u = r.randint(0, 61)
        for i in range(r.randint(1, 3)):
            lip.set(u + i, r.choice((0, 1)), TERRA, 2)
    n, us = 28, [64 * j / 28 for j in range(29)]
    a0 = math.asin((FLOOR - .5 - CY) / (RB + .7))
    at = lambda r, a, z: (r * math.cos(a), max(.06, CY + r * math.sin(a)), z)
    angles = [a0 + (math.pi - 2 * a0) * k / n for k in range(n + 1)]
    for z, sign in ((TZ0, -1), (TZ1, 1)):                            # the lip turns in over its thickness; under the floor it is a sill
        o, i = [at(RS - .97, a, z) for a in angles], [at(RB + .7, a, z) for a in angles]
        b = [(x, y, z - sign * .7) for x, y in arch(RB, FLOOR, n)]
        m.grid(part, [o, i, b], lip, us, [0, 1, 2], lambda k, j, c, s=sign: (0, 0, s) if k == 0 else (-c[0], CY - c[1], s * 9), 'lip')
        sill = Paint(28, 3, CREAM, 3)
        for v, d in enumerate((.5, -.5, -1.5)):
            sill.row(v, d)
        low = [at(RS - .97, a, z) for a in (a0 - .12, a0 - .24, a0 - .36)]
        m.polygon(part, [i[0], o[0], *low, *[(-x, y, w) for x, y, w in reversed(low)], o[-1], i[-1]], (0, 0, sign), sill,
                  lambda q: (q[0] + 14, 3 - q[1]), 'sill')
        m.quad(part, [i[0], i[-1], b[-1], b[0]], (0, 1, sign), 'sill', [(1, 0), (27, 0), (27, 1), (1, 1)])
    chocks(m, part)
    return m


def chocks(m, part):
    """A timber on each side, cut to the round of the pipe and pinned with iron spikes."""
    top = wood(3, 38, 'chock_top', PLANK, 2, 'y')
    side = wood(38, 3, 'chock_side', WOOD, 2)
    side.row(2, -1)
    end = end_grain(3, 3, 'chock_end', WOOD, 2.5)
    for v in (5, 32):
        top.set(1, v, IRON, 3)
        top.add(1, v + 1, -1)
    for s in (-1, 1):
        lo, hi = sorted((s * 6.6, s * 10.0))
        m.box(part, (lo, 0, -19), (hi, 2.7, 19), {'up': ('chock_top', top), ('east' if s > 0 else 'west'): ('chock_side', side),
                                                  'north': ('chock_end', end), 'south': ('chock_end', end)})


# ---- brick ------------------------------------------------------------------------------------------------------------
def brick(p, u, v, w, h, r, base=1.5):
    """One brick of w x h texels with its mortar on the right and below."""
    tone = base + r.choice((-.5, 0, 0, 0, .5, .5))
    burnt = r.random() < .08
    for y in range(h):
        for x in range(w):
            if x == w - 1 or y == h - 1:
                p.set(u + x, v + y, PAPER, .5 if r.random() < .8 else 0)
            else:
                p.set(u + x, v + y, *((ANKO, 1.5) if burnt else (TERRA, tone)))
                if y == 0 or x == 0:
                    p.add(u + x, v + y, .5)
                if y == h - 2 and h > 3:
                    p.add(u + x, v + y, -.5)
    if r.random() < .3:
        p.add(u + r.randint(0, w - 2), v + r.randint(0, h - 2), -1)


def courses(p, key, w=4, length=8, base=1.5):
    """Bricks lying along the pipe: courses `w` texels wide round it, every other one shifted by half a brick."""
    r = rng(key)
    q = Paint(p.h + length, p.w, PAPER, .5)                            # painted lying down, then turned
    for k in range(math.ceil(p.w / w)):
        for x in range(-(length // 2) * (k % 2), p.h + length, length):
            brick(q, x, k * w, length, w, r, base)
    for v in range(p.h):
        for u in range(p.w):
            p.px[v][u] = q.px[u][v]
    return p


def bricks():
    m = Model('ceramic_tunnel')
    part = m.part('pipe')
    n, W = 21, 84
    r = rng('vault')
    barrel = courses(Paint(W, 32, TERRA), 'barrel')
    for v in range(32):                                              # damp and moss climb from the ground
        for u in range(W):
            foot = min(u, W - 1 - u)
            if foot < 8:
                p = .5 - foot * .06
                if barrel.px[v][u][0] is PAPER and r.random() < p + .15:
                    barrel.set(u, v, LEAF, r.choice((1, 1.5, 2)))
                elif r.random() < p * .4:
                    barrel.set(u, v, LEAF, r.choice((1.5, 2)))
                else:
                    barrel.add(u, v, -.5 if foot < 4 else 0)
    shell(m, part, [(-COLLAR_Z + .5, RO), (COLLAR_Z - .5, RO)], barrel, [0, 32], n, 'barrel', smooth=False)

    # Upright bricks round each mouth: every one its own block, a few pushed out. All rings share the angles of the outer one.
    count = 19
    a0 = math.asin((.06 - CY) / RS)
    angles = [a0 + (math.pi - 2 * a0) * k / count for k in range(count + 1)]
    at = lambda rad, k: (rad * math.cos(angles[k]), max(.06, CY + rad * math.sin(angles[k])))
    for sign in (-1, 1):
        for k in range(count):
            q = rng(f'ring{sign}.{k}')
            rad = RS + q.choice((-.2, -.05, .1))
            z_out, z_in = sign * (22.0 - q.choice((0, 0, .25, .5))), sign * (COLLAR_Z - q.choice((0, .3)))
            face, top = Paint(4, 4, PAPER, .5), Paint(4, 6, PAPER, .5)
            tone = 1.5 + q.choice((-.5, 0, 0, .5, .5))
            for img in (face, top):
                img.fill(0, 0, 3, img.h, TERRA, tone)
                img.shade(0, 0, 1, img.h, .5)
                img.shade(0, 0, 3, 1, .5)
                img.shade(0, img.h - 1, 4, img.h, -.5)
            if q.random() < .3:
                top.add(q.randint(0, 2), q.randint(1, 4), -1)
            if k in (0, count - 1):
                for img in (face, top):
                    img.set(3, q.randint(0, img.h - 1), LEAF, 2)
                    img.set(q.randint(0, 2), img.h - 1, LEAF, 1.5)
            f, t = m.reg(face, f'vf{sign}{k}'), m.reg(top, f'vt{sign}{k}')
            a, b, i, j = at(rad, k), at(rad, k + 1), at(RB, k), at(RB, k + 1)
            half = (angles[k] + angles[k + 1]) / 2
            out = (math.cos(half), math.sin(half), 0)
            p3 = lambda c, z: (c[0], c[1], z)
            m.quad(part, [p3(a, z_out), p3(b, z_out), p3(j, z_out), p3(i, z_out)], (0, 0, sign), f, [(0, 0), (4, 0), (4, 4), (0, 4)])
            m.quad(part, [p3(a, z_out), p3(b, z_out), p3(b, z_in), p3(a, z_in)], out, t, [(0, 0), (4, 0), (4, 6), (0, 6)])
            m.quad(part, [p3(a, z_in), p3(b, z_in), p3(j, z_in), p3(i, z_in)], (0, 0, -sign), t, [(0, 5), (4, 5), (4, 6), (0, 6)])
            for c, d, side, u in ((a, i, -1, 0), (b, j, 1, 3)):      # its sides, seen where the neighbour lies lower or further back
                c = (c[0] + side * out[1] * .06, c[1] - side * out[0] * .06)     # a little inside its own brick
                e = (lerp(c[0], d[0], .4), lerp(c[1], d[1], .4))
                m.quad(part, [p3(c, z_out), p3(e, z_out), p3(e, z_in), p3(c, z_in)], (-side * out[1], side * out[0], 0), t,
                       [(u, 0), (u + 1, 0), (u + 1, 6), (u, 6)])

    walls = courses(Paint(68, 44, TERRA), 'vault', base=1.5)
    depth_shade(walls)
    for v in range(5, 39):
        for u in range(68):
            ramp, step = walls.px[v][u]
            if ramp is PAPER:
                walls.set(u, v, ANKO, 1.5 if min(v, 43 - v) < 9 else 0)
            elif step < .3:
                walls.set(u, v, ANKO, .5)
    floor = courses(Paint(13, 44, TERRA), 'floor', w=4, length=8, base=2)
    for v in range(44):
        for u in range(4, 9):
            floor.add(u, v, .5)
    depth_shade(floor)
    bore(m, part, walls, floor, [TZ0 + .3, *ZS[1:-1], TZ1 - .3], 17, 'bore', smooth=False)
    for z, sign in ((TZ0 + .55, -1), (TZ1 - .55, 1)):                # the sill under the floor, a course of bricks on edge
        sill = Paint(28, 3, PAPER, .5)
        q = rng(f'sill{sign}')
        for u in range(0, 28, 4):
            brick(sill, u, 0, 4, 4, q, 2)
        x = arch(RB, FLOOR, 4)[0][0] + 1
        m.polygon(part, [(-x, .06, z), (x, .06, z), (x, FLOOR, z), (-x, FLOOR, z)], (0, 0, sign), sill, lambda p: (p[0] + 14, 3 - p[1]), f'sill{sign}')
    footing(m, part)
    return m


def footing(m, part):
    """Two courses of bricks along each side."""
    r = rng('footing')
    side, top = Paint(32, 3, PAPER, .5), Paint(3, 32, PAPER, .5)
    for u in range(0, 32, 8):
        brick(side, u, 0, 8, 4, r, 1)
    lying = Paint(32, 4, PAPER, .5)
    for u in range(-4, 32, 8):
        brick(lying, u, 0, 8, 4, r, 2)
    for v in range(32):
        for u in range(3):
            top.px[v][u] = lying.px[u][v]
    for u in range(32):
        if r.random() < .3:
            side.set(u, 2, LEAF, 1.5)
    end = Paint(4, 3, TERRA, 1.5).bevel()
    for s in (-1, 1):
        lo, hi = sorted((s * 6.6, s * 10.0))
        m.box(part, (lo, 0, -15.9), (hi, 2.8, 15.9), {'up': ('foot_top', top), ('east' if s > 0 else 'west'): ('foot_side', side),
                                                       'north': ('foot_end', end), 'south': ('foot_end', end)})


STYLES = {'glazed': glazed, 'brick': bricks}


def ceramic_tunnel(style):
    return STYLES[style](), collision(), {}
