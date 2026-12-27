"""The round mini trampoline, 38.8 units across.

`bed` (unit 2, pivot at y 8) is what bodies stand on; the renderer presses it down by up to 2 units. Springs, rim and legs stay
still, and under them the `well`, a cone of the bed's own cloth, shows as the stretched dish while the bed is down.

A woven black mat with a sewn hem and webbing tabs, coil springs, a stuffed gold vinyl pad in eight pieces with pinched stitched seams and
one mended patch, over a galvanised tube frame with welded collars, struts and rubber feet.
"""
import math
from surface import CREAM, DRUM, GOLD, INK, IRON, RED, TAU, Model, Paint, add, columns, lerp, mul, pipe, polar, rng, rust, steel

BED, RIM = 8.0, 9.0
BED_R, PAD_OUT = 13.8, 19.4
WELL = ((15.7, 7.90), (5.0, 5.65))
LEGS, LEG_R = 6, 18.2
SEGS = 48


def circle(r, y, n=SEGS, start=0.0):
    return [polar(r, start + TAU * k / n, y) for k in range(n)]


def collision():
    """Only the bed disc tops at 8, the pad ring at 9 over 6, the legs reach 6."""
    cells = {}
    for x in range(-20, 20):
        for z in range(-20, 20):
            r = math.hypot(x + .5, z + .5)
            if r < 14.6:
                cells[(x, z)] = (BED - 1, BED)
            elif r <= PAD_OUT:
                cells[(x, z)] = (6.0, RIM)
    result = columns(cells)
    legs = set()
    for k in range(LEGS):
        cx, _, cz = polar(LEG_R, TAU * (k + .5) / LEGS, 0)
        legs |= {(x, z) for x in range(-20, 20) for z in range(-20, 20) if math.hypot(x + .5 - cx, z + .5 - cz) < 1.0}
    return result + columns({c: (0.0, 6.0) for c in legs})


def cloth_well(m, top, dark):
    """The cone under the bed. Outside the bed it is a dark skirt between the springs; inside it carries the bed's own cloth, painted as
    seen from above, so when the bed is down the cloth just looks pulled into a dish."""
    part, half = m.part('well'), top.w / 2
    (r_out, y_out), (r_in, y_in) = WELL
    y_edge = lerp(y_in, y_out, (BED_R - r_in) / (r_out - r_in))
    skirt = Paint(56, 2, dark, 0, wrap=True)
    m.revolve(part, [(BED_R, y_edge), (r_out, y_out)], skirt, [2, 0], SEGS, 'skirt')
    key, rows = m.reg(top, 'bed'), [circle(r_in, y_in), circle(BED_R, y_edge)]
    for j in range(SEGS):
        k = (j + 1) % SEGS
        pts = [rows[0][j], rows[0][k], rows[1][k], rows[1][j]]
        m.quad(part, pts, (0, 1, 0), key, [(p[0] + half, p[2] + half) for p in pts])


def bed(m, top, edge, bottom):
    part = m.part('bed', unit=2)
    half = top.w / 2
    m.polygon(part, circle(BED_R, BED), (0, 1, 0), top, lambda p: (p[0] + half, p[2] + half), 'bed')
    m.polygon(part, circle(BED_R - .3, BED - .7), (0, -1, 0), bottom, lambda p: (p[0] + half, p[2] + half), 'bed_under')
    m.revolve(part, [(BED_R - .3, BED - .7), (BED_R, BED)], edge, [edge.h, 0], SEGS, 'bed_edge')
    return part


def weave(size, ramp, step):
    """Plain weave seen from above: every other crossing lies lower, and every fourth thread is a thicker one."""
    p = Paint(size, size, ramp, step)
    for v in range(size):
        for u in range(size):
            p.add(u, v, -.5 if (u + v) % 2 else .5 if u % 4 == 0 or v % 4 == 0 else 0)
    return p


def stitch(angle, count):
    """Whether a stitch lies on top at this angle of a round seam."""
    return int((angle / TAU + 1) * count * 2) % 2 == 0


def ring_marks(p, spots):
    """spots(radius, angle, r, x, y) recolours a texel of a top view by where it sits."""
    for v in range(p.h):
        for u in range(p.w):
            x, z = u + .5 - p.w / 2, v + .5 - p.h / 2
            spots(u, v, math.hypot(x, z), math.atan2(z, x))


# ---- vinyl and steel --------------------------------------------------------------------------------------------------
PANELS = 8
PUFF = ((0.0, 0.0), (.05, .55), (.13, .85), (.3, 1.0), (.5, 1.0), (.7, 1.0), (.87, .85), (.95, .55))   # share of a panel, fullness
PANEL_W = 14


def vinyl_pad(m, part):
    steps = [(k + f) / PANELS for k in range(PANELS) for f, _ in PUFF]
    full = [a for _ in range(PANELS) for _, a in PUFF]
    n = len(steps)
    prof = [   # radius and height pulled in at a seam, and full in the middle of a panel; texel row
        ((16.1, 7.35), (16.0, 7.3), 0), ((15.85, 7.8), (15.6, 7.75), 1), ((16.1, 8.2), (15.75, 8.45), 2), ((16.8, 8.4), (16.5, 8.9), 3),
        ((17.5, 8.45), (17.5, RIM), 4), ((18.2, 8.4), (18.5, 8.9), 5), ((18.85, 8.1), (19.2, 8.4), 6), ((19.05, 7.6), (PAD_OUT, 7.7), 7),
        ((19.0, 6.5), (19.25, 6.4), 9), ((18.6, 6.5), (18.75, 6.4), 10)]
    rows = [[polar(lerp(a[0], b[0], f), TAU * t, lerp(a[1], b[1], f)) for t, f in zip(steps, full)] for a, b, _ in prof]
    p = Paint(PANELS * PANEL_W, 10, GOLD, 2.5, wrap=True)
    r = rng('pad')
    for v, d in enumerate((-1.5, -.5, .5, .5, 0, 0, -.5, -.5, -1, -1.5)):
        p.row(v, d)
    for k in range(PANELS):
        x0 = k * PANEL_W
        for v in range(10):
            p.add(x0, v, -1.5)                                       # the pinched seam and its stitches on both sides
            for x in (x0 + 1, x0 + PANEL_W - 1):
                p.add(x, v, -.5)
                if v % 2 == 0 and v < 9:
                    p.set(x, v, CREAM, 3)
        for v in (2, 3):                                             # light on the full middle, not one clean line
            a = x0 + r.randint(4, 6)
            p.shade(a, v, a + r.randint(3, 5), v + 1, .5)
        for _ in range(3):                                           # pull creases running out of the seams
            x, v = x0 + r.choice((2, 3, 11, 12)), r.randint(3, 6)
            p.shade(x, v, x + 2, v + 1, -.5)
        for x in range(x0 + 2, x0 + PANEL_W - 1, 2):                 # hem stitches of the skirt
            p.set(x, 8, CREAM, 2.5)
    faded = 5 * PANEL_W                                              # a panel the sun has bleached, one with a patch sewn on
    p.shade(faded + 2, 2, faded + PANEL_W - 1, 8, .5)
    x0 = 2 * PANEL_W + 5
    p.fill(x0, 2, x0 + 6, 6, RED, 2)
    for x in range(x0, x0 + 6):
        for v in range(2, 6):
            if x in (x0, x0 + 5) or v in (2, 5):
                p.set(x, v, *((CREAM, 3.5) if (x + v) % 2 else (RED, 1.5)))
    p.set(x0 + 2, 3, RED, 2.5)
    us = [p.w * t for t in steps] + [p.w]
    m.grid(part, rows, p, us, [v for _, _, v in prof], lambda i, j, c: (c[0] * (i - 3), 40.0 * (4.5 - abs(i - 4)) if 2 <= i <= 6 else 0.0, c[2] * (i - 3)),
           'pad', closed=True, smooth_rows=range(1, 8))


def coil_spring(m, part, angle, r0, r1, y, turns=4):
    """A close-wound spring: the wire rises and falls along it, lit wraps between dark gaps."""
    p = Paint(2 * turns, 3, IRON, 3)
    for u in range(p.w):
        p.shade(u, 0, u + 1, 3, 1 if u % 2 else -2)
    p.row(2, -1)
    side = polar(1, angle + TAU / 4, 0)
    top, low_a, low_b = [], [], []
    for i in range(2 * turns + 1):
        c = polar(lerp(r0, r1, i / (2 * turns)), angle, y + (.42 if i % 2 else .18))
        w = .55 if i % 2 else .4
        top.append((add(c, mul(side, -w)), add(c, mul(side, w))))
        low_a.append(add(add(c, mul(side, -w)), (0, -.8, 0)))
        low_b.append(add(add(c, mul(side, w)), (0, -.8, 0)))
    us = list(range(p.w + 1))
    m.grid(part, [[a for a, _ in top], [b for _, b in top]], p, us, [0, 2], lambda i, j, c: (0, 1, 0), 'spring', smooth=False)
    m.grid(part, [[a for a, _ in top], low_a], p, us, [1, 3], lambda i, j, c: mul(side, -1), 'spring', smooth=False)
    m.grid(part, [[b for _, b in top], low_b], p, us, [1, 3], lambda i, j, c: side, 'spring', smooth=False)


def vinyl():
    m = Model('yukkuri_trampoline')
    frame = m.part('frame')
    vinyl_pad(m, frame)

    # The tube ring under the pad, its welds dark and a little rusty over the legs.
    hoop = Paint(6, 112, IRON, 2.5)
    hoop.grain('hoop', .12, (2, 5), 'y')
    for x, d in enumerate((0, .5, 1, .5, -.5, -1)):
        hoop.col(x, d)
    for k in range(LEGS):
        v = round(112 * (k + .5) / LEGS)
        hoop.shade(0, v - 1, 6, v + 1, -1)
        rust(hoop, 1 + k % 3, v + 1, f'hoop{k}', 2)
    m.sweep(frame, pipe(.95, 6), circle(18.0, 5.75, 36), hoop, 'hoop', smooth=True, closed=True)

    leg = steel(6, 6, 'leg', 2.5, 'y')
    leg.shade(0, 0, 6, 1, -1)
    leg.shade(0, 5, 6, 6, -.5)
    collar = Paint(6, 2, IRON, 3)
    collar.row(1, -1.5)
    strut = steel(4, 5, 'strut', 2, 'y')
    rubber = Paint(8, 3, INK, 1)
    rubber.row(0, 1)
    rubber.row(2, -1)
    for x in range(0, 8, 2):
        rubber.add(x, 1, .5)
    cap = Paint(4, 4, INK, 1.5)
    for k in range(LEGS):
        ang = TAU * (k + .5) / LEGS
        out = polar(1, ang, 0)
        cx, _, cz = polar(LEG_R, ang, 0)
        at = lambda y: (cx, y, cz)
        m.sweep(frame, pipe(.8, 6), [at(5.6), at(.9)], leg, 'leg', smooth=True, up=out)
        m.sweep(frame, pipe(1.15, 6), [at(4.9), at(3.7)], collar, 'collar', smooth=True, up=out, cap=Paint(4, 4, IRON, 2))
        m.sweep(frame, pipe(1.4, 8), [at(1.5), at(.05)], rubber, 'foot', smooth=True, up=out, cap=cap)
        for s in (-1, 1):
            m.sweep(frame, pipe(.45, 4), [at(3.1), polar(18.0, ang + s * .19, 5.4)], strut, 'strut', smooth=False, up=out)

    for k in range(24):
        coil_spring(m, frame, TAU * (k + .5) / 24, 13.9, 16.4, 7.55)
    mat = weave(28, INK, 2)

    def spots(u, v, r, a):
        if 12.3 <= r:                                                # the hem: a doubled band with a gold stitch line
            mat.set(u, v, INK, 1 if r > 13.2 else 1.5)
        if 11.5 <= r < 12.3:
            mat.set(u, v, *((GOLD, 2) if stitch(a, 24) else (INK, 1)))
        if 4.2 <= r < 5.3:                                           # the landing ring, scuffed through in places
            mat.set(u, v, GOLD, 2.5 if (u * 7 + v * 3) % 5 else 1.5)
        if (u, v) in ((13, 13), (14, 13), (13, 14), (14, 14)):
            mat.set(u, v, GOLD, 2.5)
        if r < 9 and rng(f'scuff{u}.{v}').random() < .3 * (1 - r / 9):
            mat.add(u, v, .5)
    ring_marks(mat, spots)
    hem = Paint(56, 2, INK, 1.5, wrap=True)
    hem.row(1, -1)
    cloth_well(m, mat, DRUM)
    part = bed(m, mat, hem, Paint(28, 28, INK, .5))
    tab = Paint(2, 2, GOLD, 2.5)
    tab.row(1, -1)
    for k in range(24):                                              # webbing tabs that take the spring hooks
        a = TAU * (k + .5) / 24
        m.sweep(part, ((.75, -.25), (.75, .25), (-.75, .25), (-.75, -.25)), [polar(13.0, a, BED - .1), polar(14.3, a, BED - .2)], tab, 'tab', cap=tab)
    return m


def yukkuri_trampoline():
    return vinyl(), collision(), {'origin': {'bed': [0, BED, 0]}}
