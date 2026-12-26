"""The orange-juice tub (id yukkuri_pool, kept for saves), its juice, and the numbers the soak reads.

Floor 1, rim 7, a bench step of 3.25 at z < -6.5, and a step stool outside the front wall, top 3.5. The inner wall is the same in every
style, because the juice planes end on it.

enamel: a pressed sheet-iron tub in white enamel with a rolled blue rim and two pressed beads, chipped to the black iron where it is knocked,
        a slatted bench, bar handles on riveted plates and a plug on a chain.
cooper: a coopered tub: staves of uneven tone and thickness in two riveted iron hoops, board floor and bench, juice-stained inside, with
        rope handles.
"""
import math
from surface import (AMBER, CREAM, DRUM, INK, IRON, JUICE, PLANK, RED, ROPE, SKY, WHITE, WOOD, Model, Paint, add, bar, columns, end_grain, lerp, mul,
                     norm, pipe, rng, rust, sub, unit, wood)

HX, HZ, RC = 21.0, 14.5, 7.5                # inner half-extents at the wall top, corner radius
FLOOR_Y, WALL_TOP, RIM_Y = 1.0, 6.1, 7.0
WALL_FOOT = -1.5                            # the wall leans out from floor to rim
BENCH = (-6.5, 3.25)
LEVELS = (1.6, 2.8, 4.0, 5.2)
STOOL = ((-4.5, -21.5), (4.5, -16.6), 3.5)
CORNER = 5                                  # facets of a corner


def loop(o, y):
    """The plan at offset o: a rounded rectangle from +x toward +z."""
    cx, cz, r = HX - RC, HZ - RC, max(.5, RC + o)
    pts = []
    for q, (sx, sz) in enumerate(((1, 1), (-1, 1), (-1, -1), (1, -1))):
        a0 = q * math.pi / 2
        pts += [(sx * cx + r * math.cos(a), y, sz * cz + r * math.sin(a)) for a in (a0 + math.pi / 2 * k / CORNER for k in range(CORNER + 1))]
    return pts


def offset(x, z):
    """Signed distance of (x, z) from the inner rim."""
    dx, dz = max(0.0, abs(x) - (HX - RC)), max(0.0, abs(z) - (HZ - RC))
    return math.hypot(dx, dz) - RC if dx > 0 or dz > 0 else max(abs(x) - HX, abs(z) - HZ)


def wall_offset(y):
    return WALL_FOOT + (y - FLOOR_Y) * -WALL_FOOT / (WALL_TOP - FLOOR_Y)


def x_span(z, o):
    """Half-width in x at offset o along line z."""
    r, dz = max(.5, RC + o), max(0.0, abs(z) - (HZ - RC))
    return 0.0 if dz >= r else HX - RC + math.sqrt(max(0.0, r * r - dz * dz))


def collision():
    (x0, z0), (x1, z1), stool = STOOL
    cells = {}
    for x in range(-24, 24):
        for z in range(-24, 24):
            xc, zc = x + .5, z + .5
            if x0 <= xc <= x1 and z0 <= zc <= z1:
                cells[(x, z)] = (0.0, stool)
                continue
            o = offset(xc, zc)
            if o > 1.25:
                continue
            top = RIM_Y if o >= 0 else max(FLOOR_Y, FLOOR_Y + (o - WALL_FOOT) * (WALL_TOP - FLOOR_Y) / -WALL_FOOT)
            if zc < BENCH[0] and o < wall_offset(BENCH[1]):
                top = max(top, BENCH[1])
            cells[(x, z)] = (0.0, round(top * 4) / 4)
    return columns(cells)


# ---- shared pieces ----------------------------------------------------------------------------------------------------
AROUND = 128                                # texels round the wall


def around():
    """Texel positions of the plan's corners when AROUND texels run round it."""
    ref = loop(0, 0)
    run = [0.0]
    for a, b in zip(ref, ref[1:] + ref[:1]):
        run.append(run[-1] + norm(sub(b, a)))
    return [AROUND * t / run[-1] for t in run]


def outward(c):
    """Horizontal direction from the tub's core to a point of its wall."""
    return tuple(max(0.0, abs(v) - k) * math.copysign(1, v) for v, k in ((c[0], HX - RC), (c[1], 1e9), (c[2], HZ - RC)))


def wall(m, part, profile, patch, vs, key, smooth=True, smooth_rows=()):
    """A profile [(offset, y)] carried round the plan; it runs from the foot outside up over the rim and down to the floor inside."""
    def facing(i, j, c):
        (o0, y0), (o1, y1) = profile[i], profile[i + 1]
        return add(mul(unit(outward(c)), y1 - y0), (0.0, o0 - o1, 0.0))
    m.grid(part, [loop(o, y) for o, y in profile], patch, around(), vs, facing, key, closed=True, smooth=smooth, smooth_rows=smooth_rows)


def wall_point(t, o, y):
    """The point at texel t round the plan."""
    us, ring = around(), loop(o, y)
    i = max(k for k in range(len(us) - 1) if us[k] <= t + 1e-6)
    f = (t - us[i]) / (us[i + 1] - us[i])
    return tuple(lerp(p, q, f) for p, q in zip(ring[i], ring[(i + 1) % len(ring)]))


def texel_at(x, front):
    """The texel round the plan that lies at x on the front (-z) or the back wall."""
    return min((t for t in range(AROUND) if (wall_point(t, 0, 0)[2] < 0) == front), key=lambda t: abs(wall_point(t + .5, 0, 0)[0] - x))


def bench(m, part, slats, riser):
    """Two boards across the front of the tub on a riser."""
    zb, yb = BENCH
    o = wall_offset(yb) - .12
    corners = [p for p in loop(o, yb) if p[2] < zb]
    for k, (lo, hi) in enumerate(((None, -10.4), (-10.1, zb))):
        side = [p for p in corners if p[2] < hi and (lo is None or p[2] > lo)]
        if lo is not None:
            side += [(s * x_span(lo, o), yb, lo) for s in (-1, 1)]
        x = x_span(hi, o)
        left = sorted((p for p in side if p[0] < 0), key=lambda p: (-p[2], p[0]))
        right = sorted((p for p in side if p[0] > 0), key=lambda p: (p[2], p[0]))
        m.polygon(part, [(-x, yb, hi), *left, *right, (x, yb, hi)], (0, 1, 0), slats[k], lambda p, hi=hi, k=k: (p[0] + 22, slats[k].h - (hi - p[2])), f'bench{k}')
        if k == 0:                                                   # the gap between the boards
            m.quad(part, [(-x, yb, hi), (x, yb, hi), (x, yb - 1, hi), (-x, yb - 1, hi)], (0, 0, 1), 'bench0', [(1, 0), (43, 0), (43, 1), (1, 1)])
    x, foot = x_span(zb, o), x_span(zb, wall_offset(FLOOR_Y))
    m.quad(part, [(-x, yb, zb), (x, yb, zb), (foot, FLOOR_Y, zb), (-foot, FLOOR_Y, zb)], (0, 0, 1), m.reg(riser, 'riser'), [(1, 0), (43, 0), (43, 3), (1, 3)])


def stool(m):
    """The step stool: two thick boards on plank sides and a rail between them."""
    part = m.part('stool')
    (x0, z0), (x1, z1), h = STOOL
    for k, (a, b) in enumerate(((z0, -19.15), (-18.95, z1))):
        top = wood(9, 3, f'step{k}', PLANK, 2.5)
        top.row(0 if k == 0 else 2, .5)
        for u in (1, 7):
            top.set(u, 1, IRON, .5)
        for u in range(3, 6):
            top.add(u, 1, .5)
        edge, end = (f'edge{k}', wood(9, 1, f'edge{k}', PLANK, 1.5)), (f'end{k}', end_grain(3, 1, f'end{k}', PLANK, 2))
        m.box(part, (x0, h - 1.1, a), (x1, h, b), {'up': (f'step{k}', top), 'down': edge, 'north': edge, 'south': edge, 'east': end, 'west': end})
    leg = wood(4, 3, 'leg', WOOD, 2, 'y')
    leg.row(2, -.5)
    for a, b in ((x0 + .5, x0 + 1.7), (x1 - 1.7, x1 - .5)):
        m.box(part, (a, 0, z0 + .5), (b, h - 1.1, z1 - .5), {f: ('leg', leg) for f in ('north', 'south', 'east', 'west')})
    m.sweep(part, bar(.8, 1.0, .15), [(x0 + 1.7, 1.2, -19.05), (x1 - 1.7, 1.2, -19.05)], wood(4, 6, 'rail', WOOD, 2.5, 'y'), 'rail')


# ---- enamel -----------------------------------------------------------------------------------------------------------
def chip(p, u, v, r, big=False):
    """Enamel knocked off: black iron, and rust creeping from it."""
    for x, y in [(0, 0), (1, 0)] + ([(0, 1), (1, 1), (2, 1)] if big else [(0, 1)] if r.random() < .5 else []):
        p.set(u + x, v + y, DRUM, r.choice((.5, 1, 1)))
    if r.random() < .7:
        rust(p, u + 1, v + (2 if big else 1), f'chip{u}.{v}', 2)


def enamel():
    m = Model('yukkuri_pool')
    tub = m.part('tub')
    p = Paint(AROUND, 6, WHITE, 3, wrap=True)
    p.row(0, -.5)
    p.row(5, -.5)
    p.grain('inner', .05, (2, 6), 'x', .5, .3)
    r = rng('stain')
    for v, gap in ((2, 5), (4, 12)):                                 # two broken tide lines the juice left
        u = r.randint(0, 6)
        while u < AROUND:
            n = r.randint(3, 9)
            for x in range(u, min(AROUND, u + n)):
                p.set(x, v, CREAM, 3 if r.random() < .85 else 2.5)
            u += n + r.randint(1, gap)
    wall(m, tub, [(0.0, WALL_TOP), (WALL_FOOT, FLOOR_Y + .35), (-2.5, FLOOR_Y)], p, [0, 5, 6], 'inner', smooth_rows=[1])

    blue = Paint(AROUND, 5, SKY, 2, wrap=True)
    for v, d in enumerate((-1, 0, 1, .5, -.5)):
        blue.row(v, d)
    blue.grain('rim', .05, (2, 5), 'x', .5, .6)
    r = rng('rim chips')
    for u in (9, 37, 52, 71, 96, 97, 118):
        for x in range(u, u + r.randint(1, 3)):
            blue.set(x, r.choice((1, 2)), DRUM, 1)
    for u in range(texel_at(-3, True), texel_at(3, True)):           # the rim over the stool is worn bright
        blue.fill(u, 1 + u % 2, u + 1, 4, IRON, 3)
    wall(m, tub, [(.8, 5.85), (1.3, 6.05), (1.35, 6.6), (.95, 7.0), (.25, 7.0), (-.05, 6.6), (0.0, WALL_TOP)], blue,
         [0, .6, 1.4, 2.4, 3.6, 4.4, 5], 'rim', smooth_rows=[1, 2, 3, 4, 5])

    q = Paint(AROUND, 8, WHITE, 3, wrap=True)
    q.grain('outer', .04, (2, 6), 'x', .5, .4)
    for v, d in enumerate((-1, 0, .5, -.5, 0, .5, -.5, -1.5)):
        q.row(v, d)
    r = rng('outer chips')
    for u, v, big in ((14, 5, True), (30, 2, False), (47, 5, False), (58, 1, False), (69, 5, True), (88, 3, False), (103, 5, False), (121, 2, True)):
        chip(q, u, v, r, big)
    q.wrap = True
    # Two pressed beads run round the wall; the foot ring is set in.
    wall(m, tub, [(-.4, .02), (-.35, .7), (-.55, .9), (-.2, 1.6), (.15, 1.9), (.2, 2.3), (-.05, 2.6), (.4, 4.0), (.75, 4.3), (.8, 4.7), (.55, 5.0), (.8, 5.85)],
         q, [8, 7, 6.6, 5.6, 5.2, 4.6, 4.3, 2.6, 2, 1.4, 1, 0], 'outer', smooth_rows=[4, 5, 8, 9])

    floor = Paint(44, 32, WHITE, 2.5)
    floor.grain('floor', .04, (3, 7), 'x', .5, .6)
    r = rng('floor')
    for v in range(32):
        for u in range(44):
            x, z = u + .5 - 22, v + .5 - 16
            if offset(x, z) > -3.6 or (r.random() < .10 and abs(x) < 15):
                floor.add(u, v, -.5)
            d = math.hypot(x, z - 3)
            if d < 2.9:                                              # the drain: a sunk ring with a rubber plug in it
                floor.set(u, v, *((IRON, 2.5) if d > 2 else (INK, .5) if d > 1.2 else (RED, 2)))
    chip(floor, 33, 22, r)
    m.polygon(tub, loop(-2.5, FLOOR_Y), (0, 1, 0), floor, lambda q: (q[0] + 22, q[2] + 16), 'floor')
    links = Paint(4, 16, IRON, 3)
    for v in range(0, 16, 2):
        links.row(v, -1.5)
    m.sweep(tub, pipe(.3, 4), [(.2, 1.2, 3.2), (1.2, 1.25, 7.0), (2.4, 1.25, 10.6), (2.9, 2.0, 12.9), (3.1, 6.2, 14.25), (3.1, 7.2, 14.9)], links, 'chain')

    slats = [wood(44, 8, 'slat0', PLANK, 2.5), wood(44, 4, 'slat1', PLANK, 2.5)]
    for s in slats:
        s.row(s.h - 1, .5)
        s.row(0, -.5)
        for u in (5, 38):
            s.set(u, s.h - 2, IRON, 1)
        for u in range(14, 30):
            if rng(f'sat{u}').random() < .6:
                s.add(u, s.h - 2, .5)
    riser = Paint(44, 3, WHITE, 2.5)
    riser.row(0, .5)
    riser.row(2, -.5)
    bench(m, m.part('bench'), slats, riser)

    lugs = m.part('handles')
    grip = Paint(6, 9, SKY, 2)
    for x, d in enumerate((0, .5, 1, 0, -.5, -1)):
        grip.col(x, d)
    grip.shade(0, 3, 6, 6, .5)
    plate = Paint(3, 3, WHITE, 3).bevel(.5, 1)
    plate.set(1, 1, IRON, 1)
    for s in (-1, 1):
        x = s * 21.5
        m.sweep(lugs, pipe(.45, 6), [(x, 4.9, -3.4), (s * 22.5, 4.9, -3.0), (s * 22.5, 4.9, 3.0), (x, 4.9, 3.4)], grip, 'grip', smooth=True)
        lo, hi = sorted((s * 21.2, s * 21.95))
        for z in (-3.4, 3.4):
            m.box(lugs, (lo, 3.7, z - 1.2), (hi, 5.7, z + 1.2), {f: ('plate', plate) for f in ('north', 'south', 'up', 'down', 'east' if s > 0 else 'west')})
    stool(m)
    return m


# ---- cooper's work ----------------------------------------------------------------------------------------------------
STAVE = 4                                   # texels across a stave


def staves(h, key, ramp, step):
    """Upright boards side by side, each with its own tone, a dark joint and a lit edge."""
    p, r = Paint(AROUND, h, ramp, wrap=True), rng(key)
    for k in range(AROUND // STAVE):
        board = wood(STAVE, h, f'{key}{k}', ramp, step + r.choice((-.5, 0, 0, .5)), 'y')
        for v in range(h):
            for u in range(STAVE):
                p.px[v][k * STAVE + u] = board.px[v][u]
            p.add(k * STAVE, v, -1.5)
            p.add(k * STAVE + 1, v, .5)
    return p


def lean(y):
    """Offset of the staves' outer face: the wall leans out as it rises."""
    return lerp(-1.0, .95, y / 6.75)


def outer_staves(m, part, skin):
    """Every stave stands a little further out or in than its neighbour; where it does, its edge shows."""
    r, us, count = rng('thick'), around(), AROUND // STAVE
    out = [r.choice((0, 0, .12, .22)) for _ in range(count)]
    for k, d in enumerate(out):
        t0, t1 = k * STAVE, (k + 1) * STAVE
        stops = [t0] + [t for t in us if t0 + .4 < t < t1 - .4] + [t1]
        m.grid(part, [[wall_point(t % AROUND, lean(y) + d, y) for t in stops] for y in (6.75, .02)], skin, stops, [0, 7],
               lambda i, j, c: outward(c), 'skin')
        for t, other in ((t0, out[k - 1]), (t1, out[(k + 1) % count])):
            if d > other + .05:
                a, b, c, e = (wall_point(t % AROUND, lean(y) + q, y) for q, y in ((d, 6.75), (d, .02), (other, .02), (other, 6.75)))
                u = min(t, AROUND - 1)
                m.quad(part, [a, e, c, b], sub(wall_point(t % AROUND, 0, 3), wall_point((t0 + t1) / 2, 0, 3)), 'skin',
                       [(u, 0), (u + 1, 0), (u + 1, 7), (u, 7)])


def cooper():
    m = Model('yukkuri_pool')
    tub = m.part('tub')
    inside, r = staves(6, 'in', PLANK, 2), rng('tide')
    for u in range(AROUND):                                          # juice has soaked in up to a ragged line
        for v in range(r.choice((2, 2, 3)), 6):
            inside.set(u, v, AMBER, inside.px[v][u][1] - .5)
        inside.add(u, 5, -.5)
    wall(m, tub, [(0.0, 6.75), (0.0, WALL_TOP), (WALL_FOOT, FLOOR_Y), (-2.5, FLOOR_Y)], inside, [0, .7, 5.2, 6], 'inner', smooth=False)
    ends = Paint(AROUND, 2, PLANK, 3, wrap=True)                     # end grain of the staves
    for u in range(AROUND):
        if u % STAVE == 0:
            ends.col(u, -2)
        elif (u // STAVE) % 3 == 1:
            ends.add(u, u % 2, -.5)
    wall(m, tub, [(1.25, 6.75), (1.0, RIM_Y), (.25, RIM_Y), (0.0, 6.75)], ends, [0, .5, 1.5, 2], 'rim', smooth=False)
    skin, r = staves(7, 'out', WOOD, 2.5), rng('wet')
    skin.row(0, .5)
    skin.row(6, -1)
    for u in range(AROUND):
        if r.random() < .5:
            skin.add(u, 5, -.5)
    for u in (22, 61, 62, 105):                                      # juice ran over the edge here and there
        for v in range(r.randint(3, 6)):
            skin.set(u, v, AMBER, 2.5 - v * .25)
    outer_staves(m, tub, skin)
    hoop = Paint(AROUND, 2, IRON, 2, wrap=True)
    hoop.row(0, .5)
    hoop.row(1, -.5)
    hoop.grain('hoop', .10, (2, 5))
    for u in (texel_at(8, False), texel_at(-10, True)):              # the lapped ends with their two rivets
        hoop.shade(u - 3, 0, u + 3, 2, .5)
        hoop.shade(u - 3, 0, u - 2, 2, -1.5)
        for x in (u - 1, u + 1):
            hoop.set(x, 0, IRON, 4)
        rust(hoop, u + 2, 0, f'hoop{u}', 2)
    for y in (1.3, 4.5):
        wall(m, tub, [(lean(y) + .2, y - .05), (lean(y) + .5, y), (lean(y + 1.3) + .5, y + 1.3), (lean(y + 1.3) + .22, y + 1.35)], hoop, [2, 1.6, .4, 0], 'hoop')

    floor = Paint(44, 32, PLANK, 2)
    for k in range(8):                                               # boards along the tub, soaked darker toward the walls
        board = wood(44, 4, f'floor{k}', PLANK, 2 + (k % 3 - 1) * .5)
        for v in range(4):
            floor.px[k * 4 + v] = board.px[v]
        floor.row(k * 4 + 3, -1.5)
    r = rng('soak')
    for v in range(32):
        for u in range(44):
            x, z = u + .5 - 22, v + .5 - 16
            if offset(x, z) > -4 - r.random() * 1.5:
                floor.set(u, v, AMBER, floor.px[v][u][1] - .5)
            d = math.hypot(x, z - 3)
            if d < 2:                                                # the bung
                floor.set(u, v, WOOD, 1 if d > 1.2 else 3)
    m.polygon(tub, loop(-2.5, FLOOR_Y), (0, 1, 0), floor, lambda q: (q[0] + 22, q[2] + 16), 'floor')
    slats = [wood(44, 8, 'seat0', WOOD, 3), wood(44, 4, 'seat1', WOOD, 3)]
    for s in slats:
        s.row(s.h - 1, .5)
        s.row(0, -.5)
        for u in (4, 39):
            s.set(u, s.h - 2, PLANK, .5)
    riser = wood(44, 3, 'seat_front', WOOD, 1.5)
    riser.row(0, -.5)
    bench(m, m.part('bench'), slats, riser)

    lugs = m.part('handles')                                         # rope through two iron eyes at each end
    strand = Paint(4, 8, ROPE, 3)
    for v in range(8):
        for u in range(4):
            strand.add(u, v, (-1, 0, .5)[(u + v) % 3])
    for s in (-1, 1):
        x = s * 21.7
        m.sweep(lugs, pipe(.5, 5), [(x, 4.0, -3.6), (s * 22.6, 3.3, -2.6), (s * 22.8, 2.6, 0), (s * 22.6, 3.3, 2.6), (x, 4.0, 3.6)], strand, 'rope', smooth=True)
        lo, hi = sorted((s * 21.3, s * 22.35))
        for z in (-3.7, 3.7):
            m.block(lugs, (lo, 3.35, z - .6), (hi, 4.55, z + .6), lambda w, h, k, f: Paint(w, h, IRON, 2.5 if f == 'up' else 1.5), 'eye',
                    skip=('west' if s > 0 else 'east',))
    stool(m)
    return m


# ---- juice ------------------------------------------------------------------------------------------------------------
def juice_loop(o, y):
    """The surface at height y: the whole inner contour above the bench, cut off at the bench riser below it."""
    ring = loop(o, y)
    if y >= BENCH[1]:
        return ring
    cut = BENCH[0] + .06
    x = x_span(cut, o)
    return [(x, y, cut)] + [p for p in ring if p[2] > cut] + [(-x, y, cut)]


def yukkuri_pool_juice(style):
    """Four juice planes (juice_u1..juice_u4, units 1..4, one per level): deep orange when full and brighter toward the floor. A dark rim
    sits against the wall with a glint inside it, the light lies on it in broken ripples, and pulp floats about."""
    m = Model('yukkuri_pool_juice')
    for k, y in enumerate(LEVELS, 1):
        o = wall_offset(y) - .06
        w, h = 2 * math.ceil(HX + o) + 2, 2 * math.ceil(HZ + o) + 2
        p, r = Paint(w, h, JUICE, (3, 2.5, 2.5, 2)[k - 1]), rng(f'juice{k}')
        for v in range(h):
            for u in range(w):
                x, z = u + .5 - w / 2, v + .5 - h / 2
                edge = o - offset(x, z)
                if y < BENCH[1]:
                    edge = min(edge, z - BENCH[0] - .06)
                lit = z < 2 and x > -8
                wave = math.sin((math.hypot(x * .8 + 6, z - 14)) * 1.55 + math.sin(x * .45))
                if edge < 1:
                    p.set(u, v, JUICE, .5 if not lit else 1)
                elif edge < 2:
                    p.add(u, v, .5 if lit else -.5)
                elif edge < 3.5 and not lit:
                    p.add(u, v, -.5)
                elif wave > .93 and r.random() < .8:
                    p.add(u, v, .5 if k < 4 else 1)
                if edge > 2 and r.random() < .012:                    # pulp
                    p.set(u, v, JUICE, 4)
                if k == 1 and math.hypot(x, z - 3) < 2.2:            # the plug shows through the last of it
                    p.set(u, v, JUICE, 1.5)
        for x, z, n in ((-10, 4, 5), (-9, 5, 3), (7, -2, 4)):        # where the sky is mirrored
            for i in range(n):
                p.set(int(x + w / 2) + i, int(z + h / 2), JUICE, 4)
        m.polygon(m.part(f'juice_u{k}', unit=k), juice_loop(o, y), (0, 1, 0), p, lambda q, w=w, h=h: (q[0] + w / 2, q[2] + h / 2), f'juice{k}')
    return m, None, {}


def tub_data():
    """The numbers the soak gameplay reads, in model units from the root block's floor."""
    seats = [{'id': 'adult_left', 'size': 'adult', 'x': -9.0, 'z': 3.0, 'y': FLOOR_Y},
             {'id': 'adult_right', 'size': 'adult', 'x': 9.0, 'z': 3.0, 'y': FLOOR_Y},
             {'id': 'adult_alone', 'size': 'adult', 'x': 0.0, 'z': 3.0, 'y': FLOOR_Y},
             {'id': 'small_bench_left', 'size': 'small', 'x': -7.0, 'z': -9.6, 'y': BENCH[1]},
             {'id': 'small_bench_middle', 'size': 'small', 'x': 0.0, 'z': -9.6, 'y': BENCH[1]},
             {'id': 'small_bench_right', 'size': 'small', 'x': 7.0, 'z': -9.6, 'y': BENCH[1]}]
    for seat in seats:
        seat['soak'] = [round(max(0.0, y - seat['y']), 4) for y in LEVELS]
    return {'fill_mesh': 'yukkuri_pool_juice', 'levels': list(LEVELS), 'floor_top': FLOOR_Y, 'bench_top': BENCH[1],
            'bench_edge_z': BENCH[0], 'rim_top': RIM_Y, 'stool_top': STOOL[2],
            'stool': [STOOL[0][0], STOOL[0][1], STOOL[1][0], STOOL[1][1]], 'seats': seats}


STYLES = {'enamel': enamel, 'cooper': cooper}


def yukkuri_pool(style):
    return STYLES[style](), collision(), {}
