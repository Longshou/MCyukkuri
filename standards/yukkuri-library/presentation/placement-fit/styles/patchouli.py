"""Patchouli: a fan of five fringe groups with an off-centre part, long back hair, the gathered cap with the moon and one bow
on each side lock.

The cap is the sister of the predators' (drafts/predator-redesign, build_cap): the same frill, neck and crown of pixel
patches. Her own: wide and low, no ribbon round the neck; over each ear the crown is drawn in by a ribbon, so that the
same cloth puffs out and hangs a little there."""
import math
from bisect import bisect

import kit

PALETTE = ('402963', '553c85', '644793', '7051a1', '805fb0', '9474c3', 'ab8dd2')
TONE = 3
FRINGE_TONES = (3, 3, 4, 3, 3)

# left and right edge at the root, x and y of the tip, half width of the tip, front surface, columns of old hair panels.
FRINGE = ((-6.91, -4.52, -6.14, 6.24, .53, -5.19, 8), (-4.52, -.77, -2.94, 7.02, .89, -5.47, 13),
          (-.77, 1.73, .29, 7.18, .57, -5.70, 9), (1.73, 4.65, 3.26, 7.08, .76, -5.53, 10),
          (4.65, 6.93, 6.19, 6.28, .53, -5.23, 8))
BACK = (1.21, .71, 1.16, .85, 1.04, .71, 1.26)

CLOTH = 'c698b4', 'dfbbd0', 'f3dce7', 'fff1f7'      # crease, shade, cloth, light
GOLD = 'c79a2c', 'f0cc45', 'fff0a0'
# Dark, plain and light of the bow on the side lock at -X and +X. The ribbon on the cap has the colour of the other side.
RIBBON = {-1: ('263f8c', '3557b4', '4a72d6'), 1: ('8c1f2b', 'b32a35', 'd23c44')}
CAP_Z, PLEATS = .15, 18
ROUND = [math.tau*i/64 for i in range(64)]
# Frill: height, half width and depth, how far a fold stands out and hangs down.
FRILL = ((10.36, 6.9, 5.2, 0, 0), (10.30, 7.9, 6.1, .04, .04), (9.66, 8.70, 6.85, .26, .30), (9.69, 8.90, 7.03, .26, .30),
         (9.93, 8.90, 7.03, .26, .30), (10.05, 8.72, 6.87, .24, .25), (10.74, 8.50, 6.82, .06, .03), (10.88, 7.0, 5.7, .03, .03))
NECK = (10.70, 7.12, 5.90), (10.86, 7.14, 5.92), (11.22, 7.10, 5.88), (11.62, 7.06, 5.84)
# Crown: height, size, depth of the folds, how far the puffs stand out, row of the swatch.
CROWN = ((11.38, .90, .03, .05, 16), (11.64, .975, .20, .140, 14.2), (12.10, 1, .28, .185, 12), (12.72, 1, .28, .165, 9),
         (13.16, .990, .28, .085, 7.4), (13.42, .965, .26, 0, 6.2), (14.05, .870, .32, 0, 4.6), (14.60, .660, .36, 0, 2.6),
         (14.89, .400, .26, 0, 1), (14.96, .16, 0, 0, 0))
BADGE = -3.2, 11.55      # where the badge hangs on the box of the base model (yukkuri/badge_mounts.json)


def fringe(h):
    for i, (left, right, x, y, w, z, n) in enumerate(FRINGE):
        mid, width = (left+right)/2, (right-left)/2
        h.lock('fan', [(y, x, z+.56, w, .44), (y+.34, x, z+.54, w, .46), (y+.38, (x+mid)/2, z+.54, width*.76, .50),
                       (y+.68, (x+mid)/2, z+.55, width*.76, .52), (y+.72, mid, z+.58, width+.03, .58),
                       (8.86, mid, z+.63, width+.05, .59), (9.59, mid*.95, z+.87, width+.04, .63),
                       (10.19, mid*.89, z+1.19, width, .66)])
        slots = [f'patchouli_soft_fringe_{i}_{col}_{k}' for col in range(n) for k in range(3)]
        if 1 <= i <= 3:
            slots.append(f'patchouli_fringe_soft_sheen_{i-1}')
        h.split('fan', slots)


def back_hair(h):
    """The seven locks reach almost to the ground; the cheek curtains in front of them stay the live side hair."""
    kit.falling_back(h, BACK, .03, (.67, .85, .88), lambda i: [f'patchouli_{k}_{i}' for k in ('back_lock', 'long_back_hem')])


# ---- blocks of ribbon and metal
def unit(v):
    n = math.sqrt(sum(x*x for x in v))
    return [x/n for x in v]


def cross(a, b):
    return [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]]


def frame(origin, along, face):
    """place(x, y, z) of a flat piece: x runs along it, z in the direction it looks at."""
    u = unit(along)
    v = unit(cross(face, u))
    w = unit(cross(u, v))
    return lambda x, y, z: tuple(o+x*a+y*b+z*c for o, a, b, c in zip(origin, u, v, w))


def stack(h, rows, place, colours):
    """Plain blocks in a row: (way, half width, half depth), two rows on one way make a step. place takes (way, across, out)."""
    deep, base, light = [h.cell(c) for c in colours]
    section = (-.88, -1), (.88, -1), (1, -.70), (1, .70), (.88, 1), (-.88, 1), (-1, .70), (-1, -.70)
    return h.loft([[place(t, w*a, -d*b) for a, b in section] for t, w, d in rows],
                  lambda j, i: deep if i in (3, 4, 5) or rows[j+1][0]-rows[j][0] < .02 else light if i in (1, 7) else base)


def ribbon_end(h, rows, place, colours):
    """A loose end with one fold on each face: rows of (way, half width, half depth)."""
    deep, base, light = [h.cell(c) for c in colours]
    section = ((-.86, -1), (-.34, -.94), (0, -.2), (.34, -.94), (.86, -1), (1, -.55), (1, .55), (.86, 1), (.34, .94), (0, .2),
               (-.34, .94), (-.86, 1), (-1, .55), (-1, -.55))
    return h.loft([[place(x, w*a, d*b) for a, b in section] for x, w, d in rows],
                  lambda j, i: deep if i in (1, 8, 12, 13) else light if i in (4, 5, 6) else base)


def lock_bow(h, s, side):
    """Two loops of two blocks each and the knot in front of them. The bow rides on the lock as one piece, at the bone the
    lock hangs on there."""
    at, face, thick, colours = (s*8.55, 2.1, -6.95), (s*.12, .06, -1), .34, RIBBON[s]
    deep, base, light = colours
    ride = min((r for n in h.slots('patchouli_cheek_lock_'+side) for r in h.rows(n)), key=lambda r: abs(r[1]-at[1]))[5:]
    for name, away in (('neck', (-1, .10, 0)), ('tie', (1, .10, 0))):
        place = frame(at, away, face)
        loop = stack(h, [(.1, .40, .272), (.6156, .48, .272), (.6156, .64, thick), (1.62, .80, thick)], place, (deep, base, base))
        fold = stack(h, [(.1, .128, .05), (1.1664, .128, .05)], lambda t, a, o: place(t, a, o+thick), (deep, light, light))
        h.fill([f'patchouli_terminal_{name}_{side}'], loop+fold, ride)
    place = frame(at, (1, 0, 0), face)
    knot = stack(h, [(-.42, .36, .34), (.42, .36, .34)], lambda t, a, o: place(a, t, o+thick*.6), (base, light, light))
    h.fill([f'patchouli_terminal_knot_{side}'], knot, ride)


# ---- the cap
def outline(ring, rx, rz, power):
    """A rounded rectangle. ring holds the angles from the middle of the front, running towards +X."""
    bend = lambda v: math.copysign(abs(v)**power, v)
    return [(rx*bend(math.sin(a)), -rz*bend(math.cos(a))) for a in ring]


def even_ring(n, rx, rz, power):
    """Angles that cut an outline into equal lengths, so that all folds are as wide."""
    fine = [math.tau*i/2880 for i in range(2881)]
    line = outline(fine, rx, rz, power)
    way = [0]
    for a, b in zip(line, line[1:]):
        way.append(way[-1]+math.dist(a, b))
    return [fine[bisect(way, way[-1]*i/n+1e-9)-1] for i in range(n)]


def rim(x, z):
    """The hem rises a little towards the front and the back."""
    return .23*(z/6)**2-.12


def mix(a, b, t):
    return '%02x%02x%02x' % tuple(round(x+(y-x)*t) for x, y in zip(bytes.fromhex(a), bytes.fromhex(b)))


def frill(h, hang):
    """Dark underside, piped edge, upper side. Each fold is four faces wide, round below and pinched above."""
    deep, shade, base, light = CLOTH
    ring, rings = even_ring(4*PLEATS, 8.9, 7.03, .74), []
    for y, rx, rz, gather, drape in FRILL:
        fold = [(1, .5, -1, .5)[i%4] for i in range(4*PLEATS)]
        rings.append([(x*(1+gather*k/rx), y+rim(x, z)-drape*k, CAP_Z+z*(1+gather*k/rz))
                      for (x, z), k in zip(outline(ring, rx, rz, .74), fold)])
    valley, ridge = [[h.cell(c) for c in row] for row in ((deep, shade, shade, light, base, shade, base),
                                                          (shade, base, base, light, light, base, light))]
    h.fill(h.slots('patchouli_frill_'), h.loft(rings, lambda j, i: (valley if i%4 in (1, 2) else ridge)[j]), hang)


def neck(h, hang):
    """The cloth drawn in. Under the puffs it is the ribbon that draws it."""
    deep, shade, base, light = CLOTH
    rings = [[(x, y+rim(x, z), CAP_Z+z) for x, z in outline(ROUND, rx, rz, .80)] for y, rx, rz in NECK]
    plain = [h.cell(c) for c in (deep, mix(shade, deep, .65), mix(shade, deep, .40))]
    left, right = [[h.cell(c) for c in RIBBON[s]] for s in (1, -1)]
    h.fill(['patchouli_bonnet_rim'], h.loft(rings, lambda j, i: (right if 9 <= i < 20 else left if 44 <= i < 55 else plain)[j]), hang)


def crown_fold(i):
    """Place in the fold of column i, -1 to 1, and whether that fold is a puff."""
    i = i if i <= 32 else 64-i
    a, b = next((a, b) for a, b in ((-3, 3), (3, 9), (9, 23), (23, 29), (29, 35)) if a <= i <= b)
    return (2*i-a-b)/(b-a), b-a == 14


def crown(h, hang):
    deep, shade, base, light = CLOTH
    rings = []
    for y, size, gather, puff, _ in CROWN:
        line = []
        for i, (x, z) in enumerate(outline(ROUND, 7.75*size, 6.75*size, .82)):
            t, full = crown_fold(i)
            k = 1+gather*math.cos(math.pi*t)/7.3+(puff*(1.2*math.sqrt(1-t*t)-.2) if full else 0)
            sag = .42*min(1, (y-10.7)*1.2, (13.42-y)*1.2)*math.sqrt(1-t*t) if full and y < 13.42 else 0
            line.append((x*k, y-sag+rim(x, z)*(1-(y-11)/3.6), CAP_Z+z*k))
        rings.append(line)

    # Pixel patches two faces wide, the same on both sides: the columns run from the middle of the front to that of the back.
    ramp = [tuple(bytes.fromhex(c)) for c in (mix(base, shade, .80), mix(base, shade, .45), base, mix(base, light, .55))]

    def patch(x, y):
        t, full = crown_fold(2*x+1)
        if y < 5:
            tone = 3 if y < 3 else 2
        elif abs(t) == 1 and y >= 6:
            tone = 0 if y >= 14 or x in (4, 11) else 1
        else:
            tone = 1 if y >= 14 else 3 if abs(t) < .4 and y <= 10-2*(x%2) else 2
        return ramp[tone]
    u, v = h.swatch(kit.weave(patch))

    def cotton(j, i):
        low, high = [min(15.97, max(.03, CROWN[k][-1])) for k in (j, j+1)]
        x = u+.5+min(i, 63-i)//2
        return (x, v+low), (x, v+high)
    h.fill(h.slots('patchouli_bonnet_top', 'patchouli_bonnet_corner_'), h.loft(rings, cotton), hang)


def badge_seat(h, hang):
    """The box that carries the badge becomes a thin seat on the cloth. Its triangles keep their order, and the badge's place
    on the box comes to lie in the middle of the seat."""
    name, at, normal, size, (u, v) = 'patchouli_bonnet_body', (-3.2, 12.0, -6.02), unit((-.07, -.27, -.96)), .5, h.cell('eacddd')
    rows = h.rows(name)
    (x0, x1), (y0, y1), (z0, z1) = [(min(a), max(a)) for a in kit.axes(rows)]
    along = unit(cross(normal, (0, 1, 0)))
    along = along if along[0] > 0 else [-c for c in along]
    rise = unit(cross([-c for c in normal], along))
    box = [((x-BADGE[0])/(x1-x0)*size, (y-BADGE[1])/(y1-y0)*size, .012-.2*(z-z0)/(z1-z0)) for x, y, z, *_ in rows]
    seat = [(*(o+a*p+b*q+c*r for o, a, b, c in zip(at, along, rise, normal)), u/256, (192+v)/256, *hang) for p, q, r in box]
    h.parts[name] = [seat[k:k+3] for k in range(0, len(seat), 3)]


def moon(h, hang):
    """A crescent with two sharp tips and a rounded rim, open towards the upper outside, leaning back with the cloth."""
    deep, base, light = [h.cell(c) for c in GOLD]
    place, radius, n, rings = frame((3.05, 12.4, -6.29), (1, 0, 0), (.10, .32, -1)), 1.72, 14, []
    for k in range(n+1):
        a, full = math.radians(168-246*k/n), max(0, math.sin(math.pi*k/n))
        w, d = .03+.62*full**.8, .10+.18*full
        rings.append([place((radius-w+w*p)*math.cos(a), (radius-w+w*p)*math.sin(a), d*q) for p, q in (
            (-.72, -1), (.72, -1), (1, -.4), (1, .6), (.72, 1), (-.72, 1), (-1, .6), (-1, -.4))])
    h.fill(h.slots('patchouli_crescent_'), h.loft(rings, lambda j, i: (deep, deep, base, light, base, light, base, deep)[i]), hang)


def cap(h):
    hang = h.rows('patchouli_bonnet_rim')[0][5:]
    frill(h, hang)
    neck(h, hang)
    crown(h, hang)
    badge_seat(h, hang)
    moon(h, hang)
    for s in (-1, 1):
        # The ends of the ribbon come out of the crease in front of the puff.
        at, colours = (s*6.75, 11.05, -4.85), RIBBON[-s]
        place = frame(at, (1, 0, 0), (s*.55, .05, -1))
        ends = stack(h, [(-.42, .40, .34), (.42, .40, .34)], lambda t, a, o: place(a, t, o), colours)
        for along in ((s, -.06, -.30), (s*.60, -.80, -.42)):
            ends += ribbon_end(h, [(.1, .30, .17), (.9, .42, .17), (2.05, .56, .14)], frame(at, along, (s*.35, .1, -1)), colours)
        h.fill(h.slots(f'patchouli_side_frill_{s}_', f'patchouli_hat_ribbon_{s}'), ends, hang)


def cut(h):
    fringe(h)
    back_hair(h)
    cap(h)
    for s, side in ((-1, 'left'), (1, 'right')):
        lock_bow(h, s, side)


def grain_range(h, name):
    """Height range one swatch covers. The fine cheek pieces form one long lock: they share a phase instead of repeating
    the shine at every joint."""
    if name.startswith(('patchouli_cheek_', 'patchouli_lock_sheen')):
        return 0, 10
    return None
