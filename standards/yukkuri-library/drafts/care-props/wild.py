"""Self-built nests of wild yukkuri.

Ordinary wild yukkuri (forest_burrow, personal_leaf_nest, bedding_bundle, large_wild_nest) use the hand-drawn wild_kit atlas:
loose dry grass pressed down in layers, a leaf-litter pad, big leaves, square twigs and stems, every
texture at 1 texel per unit. The predator species' twig nest (predator_nest) keeps its vanilla texture references
(minecraft:textures/..., never copied, plains tint on leaves and grass) through Builder below; its unfinished frame
stages (predator_nest_frames) are the same twigs as native block-model elements.
Units are 1/16 block, origin at the centre of the bed, ground Y = 0, +Z is the south side.

Real body sizes: standard adult 12.8 wide x 10.7 deep (individual target up to 1.2x, deibu 1.5x), children grow from 0.2 to
0.8. Every bed keeps a level hollow wide enough for an adult: the shared family bed keeps its whole 16 x 16 cell as the
hollow (the rim's inner foot 7.8 from the centre) and builds its rim in the block space around it (exposed sides only);
the personal bed of a growing child, which it keeps as a subadult and adult, has an oval hollow about 15.6 x 14.4.

Render units follow client/ShelterRenderer: forest_burrow 1 = bedding, 2..5 = side mids north / east / south / west,
6..9 = corner arcs NE / SE / SW / NW, 10..17 = side ends (see forest_burrow); personal_leaf_nest 1 = a few leaves,
2 = rough ring, 3 = finished nest; bedding_bundle, large_wild_nest and predator_nest are unit 0.
"""
import math
from kit import Prop, deterministic
from wild_kit import WildProp, PathLine, pressed_rim, wad, rng_of, smooth

V = 'minecraft:textures/'
LEAF = (V + 'block/oak_leaves.png', (138, 196, 58))        # plains foliage tint
LEAF_DRY = (V + 'block/oak_leaves.png', (206, 170, 72))    # withered leaves: the same texture in a dry tint
LEAF_BIRCH = (V + 'block/birch_leaves.png', (128, 167, 85))
LEAF_SPRUCE = (V + 'block/spruce_leaves.png', (97, 153, 97))
GRASS = (V + 'block/short_grass.png', (145, 189, 89))       # plains grass tint
MOSS = (V + 'block/moss_block.png', None)
PODZOL = (V + 'block/podzol_top.png', None)
COARSE = (V + 'block/coarse_dirt.png', None)
DIRT = (V + 'block/dirt.png', None)
LOG = (V + 'block/oak_log.png', None)
LOG_DARK = (V + 'block/spruce_log.png', None)
HAY = (V + 'block/hay_block_top.png', (214, 204, 168))   # softened straw
HAY_SIDE = (V + 'block/hay_block_side.png', None)
DEAD_BUSH = (V + 'block/dead_bush.png', None)
WHEAT = (V + 'item/wheat.png', None)
FEATHER = (V + 'item/feather.png', None)
WOOL = (V + 'block/white_wool.png', None)
FULL = [(0, 1), (1, 1), (1, 0), (0, 0)]


class Builder:
    """Collects vanilla-textured parts of one prop by (material, unit)."""

    def __init__(self, prop, seed):
        self.p, self.rng, self.cache = prop, deterministic(seed), {}

    def part(self, mat, unit):
        key = (mat, unit)
        if key not in self.cache:
            extra = {'texture': mat[0]}
            if mat[1]:
                extra['tint'] = list(mat[1])
            name = mat[0].rsplit('/', 1)[1][:-4] + ('' if not mat[1] else '_t%02x%02x%02x' % mat[1]) + f'_u{unit}'
            self.cache[key] = self.p.part(name, unit, **extra)
        return self.cache[key]

    # -- oriented box with planar vanilla-density mapping -------------------------------------------
    def box(self, mat, unit, centre, half, yaw=0.0, pitch=0.0, density=1.0, grain=False, bottom=False):
        hx, hy, hz = half
        cy, sy = math.cos(yaw), math.sin(yaw)
        cp, sp = math.cos(pitch), math.sin(pitch)

        def place(x, y, z):
            x2, y2 = x * cp - y * sp, x * sp + y * cp          # pitch about local z
            return [centre[0] + x2 * cy + z * sy, centre[1] + y2, centre[2] - x2 * sy + z * cy]

        def rot_n(n):
            x2, y2 = n[0] * cp - n[1] * sp, n[0] * sp + n[1] * cp
            return [x2 * cy + n[2] * sy, y2, -x2 * sy + n[2] * cy]
        part = self.part(mat, unit)
        faces = [
            ('top', [(-hx, hy, -hz), (-hx, hy, hz), (hx, hy, hz), (hx, hy, -hz)], (0, 1, 0), 0, 2, 2 * hx, 2 * hz),
            ('s', [(-hx, -hy, hz), (hx, -hy, hz), (hx, hy, hz), (-hx, hy, hz)], (0, 0, 1), 0, 1, 2 * hx, 2 * hy),
            ('n', [(hx, -hy, -hz), (-hx, -hy, -hz), (-hx, hy, -hz), (hx, hy, -hz)], (0, 0, -1), 0, 1, 2 * hx, 2 * hy),
            ('e', [(hx, -hy, hz), (hx, -hy, -hz), (hx, hy, -hz), (hx, hy, hz)], (1, 0, 0), 2, 1, 2 * hz, 2 * hy),
            ('w', [(-hx, -hy, -hz), (-hx, -hy, hz), (-hx, hy, hz), (-hx, hy, -hz)], (-1, 0, 0), 2, 1, 2 * hz, 2 * hy),
        ]
        if bottom:
            faces.append(('bottom', [(-hx, -hy, -hz), (hx, -hy, -hz), (hx, -hy, hz), (-hx, -hy, hz)], (0, -1, 0), 0, 2, 2 * hx, 2 * hz))
        for key, corners, normal, ax_a, ax_b, ext_a, ext_b in faces:
            ea, eb = min(ext_a * density, 16.0), min(ext_b * density, 16.0)
            oa, ob = self.rng.uniform(0, 16 - ea), self.rng.uniform(0, 16 - eb)
            uvs = []
            for c in corners:
                a = (c[ax_a] + ext_a / 2) * density
                b = ((ext_b / 2) - c[ax_b]) * density if key not in ('top', 'bottom') else (c[ax_b] + ext_b / 2) * density
                a, b = max(0.0, min(ea, a)), max(0.0, min(eb, b))
                uvs.append(((ob + b) / 16, (oa + a) / 16) if grain else ((oa + a) / 16, (ob + b) / 16))
            self.p.quad(part, [place(*c) for c in corners], None, uvs=uvs, normal=rot_n(normal))

    def sprite(self, mat, unit, centre, size, yaw, up=False, tilt=0.0, density=None):
        """Square vanilla sprite: lying flat (slightly tilted) or standing as one plane; double sided."""
        part = self.part(mat, unit)
        h = size / 2
        pts = []
        for sx, sz in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
            a, b = sx * h, sz * h
            if up:
                x, y, z = a, b + h, 0.0
            else:
                x, y, z = a, a * tilt, b
            pts.append([centre[0] + x * math.cos(yaw) - z * math.sin(yaw), centre[1] + y, centre[2] + x * math.sin(yaw) + z * math.cos(yaw)])
        self.p.quad(part, pts, None, uvs=FULL, normal=[0, 1, 0])

    def tuft(self, unit, x, z, y, size=4.5, mat=GRASS):
        yaw = self.rng.uniform(0, math.pi)
        for off in (0, math.pi / 2):
            self.sprite(mat, unit, (x, y, z), size, yaw + off, up=True)


# =====================================================================================================================
# Self-built nests of ordinary wild yukkuri (wild_kit atlas, hand drawn). A bird's-nest bowl: wild yukkuri have no hands
# and only carry in the mouth, push, press and pile (user ruling), so the rim is mouthfuls of loose dry grass pushed into a
# ring and pressed down in layers, stems lying round the bed; a floor of fallen leaves and straw, a few big leaves laid in
# as lining, a couple of square twigs pushed into the rim and loose stems poking out. Nothing is tied or bound. Wiki: dry-grass bowl nests lined with green leaves (EH19, M04),
# a hay bed wider than the sleeping circle (N103), leaves and twigs gathered in autumn (N38), moss layers (N23).
# Arrangement, sizes and the moss / twig mix are project design.

# Side frame: a = along the edge, t = outward from the bed centre. Sides 0..3 = north, east, south, west.
def to_world(side, a, t):
    return ((-a, -t), (t, -a), (a, t), (-t, a))[side]


SIDE_H = (5.0, 4.0, 2.4, 4.0)          # crest height by side: back (north) highest, front (south, entrance side) lowest
CREST = 10.3                           # crest line distance from the bed centre
BED_IN, BED_OUT = 2.5, 2.8             # rim half widths at the foot: inner foot near t 7.8, outer foot near t 13.1
PAD_Y = .18                            # top of the leaf pad; the sleeping surface stays at y 0
ARC_SIDES = {(-1, -1): (0, 3), (-1, 1): (3, 2), (1, 1): (2, 1), (1, -1): (1, 0)}     # corner -> (side before, side after)


def side_line(side):
    """Crest line of one side, parametrised by a + 8 (a = -8..8 along the edge)."""
    nx, nz = to_world(side, 0, 1)
    pts = []
    for k in range(17):
        x, z = to_world(side, k - 8, CREST)
        pts.append((x, z, nx, nz))
    return PathLine(pts)


def arc_line(sx, sz, n=12):
    a_side, b_side = ARC_SIDES[(sx, sz)]
    da, db = to_world(a_side, 0, 1), to_world(b_side, 0, 1)
    a0, a1 = math.atan2(da[1], da[0]), math.atan2(db[1], db[0])
    while a1 - a0 > math.pi:
        a1 -= math.tau
    while a0 - a1 > math.pi:
        a1 += math.tau
    pts = []
    for i in range(n + 1):
        ang = a0 + (a1 - a0) * i / n
        pts.append((4.0 * sx + math.cos(ang) * (CREST - 4), 4.0 * sz + math.sin(ang) * (CREST - 4), math.cos(ang), math.sin(ang)))
    return PathLine(pts), SIDE_H[a_side], SIDE_H[b_side]


def tufts(p, part, rng, line, s_lo, s_hi, h, count):
    """Loose stems breaking the rim outline: about half poke out of the outer slope, the rest cross the top of the rim."""
    for k in range(count):
        s = rng.uniform(s_lo, s_hi)
        x, z, nx, nz = line.at(s)
        if k % 2 == 0:
            t = rng.uniform(.4, 1.2)
            p.straw(part, [x + nx * t, h * rng.uniform(.5, .85), z + nz * t], math.atan2(nz, nx) + rng.uniform(-1.0, 1.0),
                    rng.uniform(.05, .6), rng.uniform(2.0, 3.8), s0=rng.randrange(8))
        else:
            tx, tz = -nz, nx
            base = math.atan2(tz, tx) + rng.choice((0, math.pi))
            dev = rng.uniform(0, .35)                       # along the crest, swung outward, never into the hollow
            a = max(base + dev, base - dev, key=lambda q: math.cos(q) * nx + math.sin(q) * nz)
            o = rng.uniform(-.1, .5)
            p.straw(part, [x + nx * o, h * rng.uniform(.88, 1.0), z + nz * o], a,
                    rng.uniform(-.15, .2), rng.uniform(2.5, 4.0), s0=rng.randrange(8))


def forest_burrow():
    """Shared family bed cell. Unit 1: leaf pad over the whole cell (seamless with neighbouring cells). Units 2..5 = side
    mids N/E/S/W (|a| <= 4), 6..9 = corner arcs NE/SE/SW/NW (both adjoining sides exposed), 10..17 = side ends where the edge
    runs on over the next bed: N-west N-east E-north E-south S-east S-west W-south W-north. Each piece is loose dry grass
    carried in by mouth and pressed down in layers (pressed_rim), reaching a little past its ends, so joined pieces
    overlap into one lumpy rim round the whole bed; nothing is tied."""
    p = WildProp('forest_burrow')
    rng = rng_of('forest_burrow')
    pad = p.mat('leaf_pad', 1)
    p.planar(pad, [[-8, PAD_Y, -8], [-8, PAD_Y, 8], [8, PAD_Y, 8], [8, PAD_Y, -8]], [[0, 1, 0]] * 4, 'litter', (8, 8))
    p.patch(pad, (-3.5, 2.8), (2.4, 1.8), PAD_Y + .03, 'moss', rng)
    lining = p.mat('lining', 1)
    p.leaf(lining, 'leaf_green', (2.6, PAD_Y + .03, -2.0), 2.2, fold=.06, curl=.02)      # pressed flat under the sleepers
    p.leaf(lining, 'leaf_dry', (-2.4, PAD_Y + .05, -3.2), 4.1, fold=.05, curl=.02)
    p.leaf(lining, 'leaf_old', (3.4, PAD_Y + .04, 3.6), .9, fold=.04, curl=.02)
    for side in range(4):
        part = p.mat(f'rim_side_{"nesw"[side]}', 2 + side)
        line = side_line(side)
        h = SIDE_H[side]
        pressed_rim(p, part, rng, line, 4.0, 12.0, h, BED_IN, BED_OUT, PAD_Y, overlap=.8)   # a = -4 .. 4
        if side != 2:                                                     # a twig pushed in at the crest, leaning outward
            x0, z0, nx, nz = line.at(rng.uniform(6.0, 10.0))
            j = rng.uniform(-1.0, 1.0)
            p.stick(part, [x0 + nx * .3, h - .15, z0 + nz * .3], [x0 + nx * 3.4 - nz * j, h * .4, z0 + nz * 3.4 + nx * j], .42,
                    s0=rng.randrange(16))
        tufts(p, part, rng, line, 4.0, 12.0, h, 6)
        if side in (1, 3):                                                # a green lining leaf lying over the rim crest, clear of the hollow
            x, z, nx, nz = line.at(8.0 + (2 if side == 1 else -2))
            p.leaf(part, 'leaf_slim', (x + nx * .4, h * .85, z + nz * .4), math.atan2(nx, nz) + math.pi / 2, fold=.35, tilt=-.2)
    for unit, corner in zip((6, 7, 8, 9), ((1, -1), (1, 1), (-1, 1), (-1, -1))):
        part = p.mat('rim_corner_' + {(1, -1): 'ne', (1, 1): 'se', (-1, 1): 'sw', (-1, -1): 'nw'}[corner], unit)
        line, ha, hb = arc_line(*corner)
        pressed_rim(p, part, rng, line, 0.0, line.length, (ha + hb) / 2 + .2, BED_IN, BED_OUT, PAD_Y, overlap=.5)
        x, z, nx, nz = line.at(line.length / 2)
        p.ball(part, [x + nx * 2.2, .5, z + nz * 2.2], 1.1, 'moss', rng, seg=6, squash=.55)
        tufts(p, part, rng, line, 1.0, line.length - 1.0, ha, 3)
    for unit, side, sign in ((10, 0, 1), (11, 0, -1), (12, 1, 1), (13, 1, -1), (14, 2, 1), (15, 2, -1), (16, 3, 1), (17, 3, -1)):
        part = p.mat(f'rim_end_{unit}', unit)
        line = side_line(side)
        lo, hi = (12.0, 16.0) if sign > 0 else (0.0, 4.0)                  # a = 4 .. 8 or -8 .. -4
        pressed_rim(p, part, rng, line, lo, hi, SIDE_H[side], BED_IN, BED_OUT, PAD_Y, overlap=.7)
        tufts(p, part, rng, line, lo + 1, hi - 1, SIDE_H[side], 3)
    return p


def oval_line(rx, rz, n=32):
    pts = []
    for i in range(n):
        a = math.tau * i / n
        nx, nz = math.cos(a) / rx, math.sin(a) / rz
        d = math.hypot(nx, nz)
        pts.append((math.cos(a) * rx, math.sin(a) * rz, nx / d, nz / d))
    return PathLine(pts, closed=True)


def front_drop(x, z):
    """0 at the back, 1 at the front (+z, the entrance side)."""
    a = math.atan2(z, x)
    return smooth((math.sin(a) + .25) * 1.2)


def pressed_ring(p, part, rng, line, count, h_back, h_front, inner, outer, foot, layers=3, gaps=()):
    """A closed rim of pressed loose grass in `count` stretches, each as high as its place between back and front."""
    step = line.length / count
    start = rng.uniform(0, step)
    for k in range(count):
        if k in gaps:
            continue
        s0, s1 = start + k * step, start + (k + 1) * step
        x, z, _, _ = line.at((s0 + s1) / 2)
        h = h_back - (h_back - h_front) * front_drop(x, z)
        pressed_rim(p, part, rng, line, s0, s1, h, inner, outer, foot, layers=layers, overlap=.6)


def personal_leaf_nest():
    """A growing child's own bed (kept as a subadult and adult), oval hollow about 15.6 x 14.4. Stage 1 (unit 1): a scrap of leaf litter, a few big leaves and
    fallen stems on the spot. Stage 2 (unit 2): a low, thin ring of pressed loose grass with gaps round a wider pad. Stage 3
    (unit 3): more grass pushed on and pressed in layers into a bowl (back highest, front low), twigs pushed in, stems poking out and
    a leaf hanging over the rim."""
    p = WildProp('personal_leaf_nest')
    rng = rng_of('personal_leaf_nest')
    RX, RZ = 9.8, 9.2
    s1 = p.mat('scattered_leaves', 1)
    p.patch(s1, (.4, -.3), (5.4, 4.4), .1, 'litter', rng, seg=12, wobble=.3)
    p.leaf(s1, 'leaf_dry', (-3.2, .12, .8), .5, fold=.06, curl=.02)
    p.leaf(s1, 'leaf_green', (3.4, .13, -1.2), 2.6, fold=.06, curl=.02)
    p.leaf(s1, 'leaf_old', (.8, .14, 3.8), 4.4, fold=.05, curl=.02)
    for k in range(4):                                             # a few fallen stems
        p.straw(s1, [-3.0 + k * .9, .2, -3.4 + k * .4], .4 + k * .5, 0.0, 3.0 + k * .4, s0=k * 5)
    s2 = p.mat('rough_ring', 2)
    p.patch(s2, (0, 0), (RX - .4, RZ - .4), .12, 'litter_dry', rng, seg=14, wobble=.06)
    pressed_ring(p, s2, rng, oval_line(RX - .5, RZ - .5), 8, 1.6, 1.0, 1.3, 1.2, .1, layers=1, gaps=(5,))
    s3 = p.mat('pressed_bowl', 3)
    line = oval_line(RX, RZ)
    pressed_ring(p, s3, rng, line, 9, 3.4, 1.9, 2.0, 2.1, .14)
    for f0, f1, o in ((.05, .2, .3), (.55, .68, .2)):
        x0, z0, nx0, nz0 = line.at(line.length * f0)
        x1, z1, nx1, nz1 = line.at(line.length * f1)
        h0 = 3.4 - 1.5 * front_drop(x0, z0)
        h1 = 3.4 - 1.5 * front_drop(x1, z1)
        p.stick(s3, [x0 + nx0 * o, h0 - .2, z0 + nz0 * o], [x1 + nx1 * (o + .3), h1 - .1, z1 + nz1 * (o + .3)], .38, s0=int(f0 * 40))
    for _ in range(22):
        x, z, nx, nz = line.at(rng.uniform(0, line.length))
        h = 3.4 - 1.5 * front_drop(x, z)
        t = rng.uniform(.3, .9)
        p.straw(s3, [x + nx * t, h * rng.uniform(.55, .8), z + nz * t], math.atan2(nz, nx) + rng.uniform(-.9, .9), rng.uniform(.05, .5),
                rng.uniform(1.5, 2.8), s0=rng.randrange(16))
    x, z, nx, nz = line.at(line.length * .82)
    p.leaf(s3, 'leaf_slim', (x + nx * .3, 3.4 * .8, z + nz * .3), math.atan2(nx, nz) + math.pi / 2, fold=.35, tilt=-.2)
    return p


def bedding_bundle():
    """One carried portion: a small loose mouthful of dry grass and leaves as it was set down - two pressed wads, a green
    leaf caught in them and stems sticking out every way. Nothing is tied."""
    p = WildProp('bedding_bundle')
    rng = rng_of('bedding_bundle')
    part = p.mat('mouthful')
    line = PathLine([(-2.6, .4, -.15, .99), (2.6, -.4, -.15, .99)])
    wad(p, part, line, 0.0, line.length, 0.0, 1.9, 1.6, 1.5, droop=.15, tex0=3)
    wad(p, part, line, .8, line.length - 1.2, .9, 2.7, 1.0, 1.0, shift=.3, droop=-.2, tex0=9, old=True)
    p.leaf(part, 'leaf_slim', (.3, 2.2, .3), 1.9, fold=.35, curl=.1, scale=.7)
    for k in range(9):
        a = rng.uniform(0, math.tau)
        p.straw(part, [math.cos(a) * 1.2, rng.uniform(.6, 2.2), math.sin(a) * .6], a + rng.uniform(-.6, .6), rng.uniform(-.2, .5),
                rng.uniform(1.6, 2.8), s0=k)
    return p


# ---- 2x2 wild family nest -------------------------------------------------------------------------------------------
# 32 units across (two blocks, centred on the bed block; outline within 16 of the centre), entrance on +z. Collision
# (life/CareBlock.largeWildShape): floor 0.5, rim 2.6 outside a 14.75 rounded square, the front open to the floor across
# |x| < 7, then 1.5 to 10 and 2.3 to 12. The pressed grass rim follows that profile and stays within 3.0 high; two adults
# up to about 1.1x lie side by side on the leaf floor with four newborns.
LARGE_CREST = 14.9


def squircle(theta, r):
    c, s = math.cos(theta), math.sin(theta)
    k = (c ** 4 + s ** 4) ** -.25
    x, z = r * c * k, r * s * k
    nx, nz = x ** 3, z ** 3
    d = math.hypot(nx, nz) or 1
    return x, z, nx / d, nz / d


def large_rim_height(x, z):
    if z <= 0:
        return 2.72
    a = abs(x)
    pts = ((7.0, 1.05), (8.0, 1.45), (9.6, 1.6), (10.8, 2.25), (12.4, 2.72))
    if a <= pts[0][0]:
        return pts[0][1]
    for (a0, h0), (a1, h1) in zip(pts, pts[1:]):
        if a <= a1:
            return h0 + (h1 - h0) * smooth((a - a0) / (a1 - a0))
    return 2.72


def large_wild_nest():
    """Wild family bedding on a 2x2 footprint: a rim of loose dry grass pressed down in layers round three sides and the front shoulders, a pad of
    fallen leaves at the collision floor with big green and dry leaves, moss and loose hay laid in, square twigs worked
    into the roll and dry tufts poking out of it. Open across the +z front."""
    p = WildProp('large_wild_nest')
    rng = rng_of('large_wild_nest')
    FLOOR = .55
    floor = p.mat('leaf_floor')
    ring = [squircle(math.tau * k / 40, 15.1)[:2] for k in range(40)]
    centre = [0.0, FLOOR, 0.0]
    for k in range(40):
        a, b = ring[k], ring[(k + 1) % 40]
        p.planar(floor, [centre, [b[0], FLOOR, b[1]], [a[0], FLOOR, a[1]]], [[0, 1, 0]] * 3, 'litter')
        if a[1] > 10 and b[1] > 10:                                # the floor edge shows across the open front
            n = [(a[1] + b[1]) / 2 / 15, 0, 0]
            nrm = [0, 0, 1]
            p.face(floor, [[a[0], 0, a[1]], [b[0], 0, b[1]], [b[0], FLOOR, b[1]], [a[0], FLOOR, a[1]]], [nrm] * 4, 'litter_dry',
                   [(a[0], 8), (b[0], 8), (b[0], 8 - FLOOR), (a[0], 8 - FLOOR)])
    lining = p.mat('lining')
    for (x, z), tile, r in (((-6.5, -6.0), 'moss', (3.6, 2.6)), ((6.5, 5.0), 'hay', (3.4, 2.4))):
        p.patch(lining, (x, z), r, FLOOR + .03, tile, rng, seg=10)
    for name, x, z, yaw in (('leaf_green', -2.0, -1.5, .7), ('leaf_green', 3.0, 1.0, 2.2), ('leaf_dry', 5.5, -6.5, 4.0),
                            ('leaf_slim', -6.5, 5.0, 5.4)):
        p.leaf(lining, name, (x, FLOOR + .04 + rng.uniform(0, .03), z), yaw, fold=.06, curl=.02)
    # roll: from the front-right end round the back to the front-left end
    start = math.atan2(1, 0)                                       # +z
    pts = []
    for k in range(361):
        th = start + math.radians(k)
        x, z, nx, nz = squircle(th, LARGE_CREST)
        pts.append((x, z, nx, nz))
    pts = [q for q in pts if not (q[1] > 0 and abs(q[0]) < 7.0)]
    # order: begin just right of the gap (x > 0), go clockwise seen from above (toward -z), end left of the gap
    i0 = min(range(len(pts)), key=lambda i: (pts[i][0] < 0, abs(pts[i][0] - 7) if pts[i][1] > 0 else 99))
    pts = pts[i0:] + pts[:i0]
    if pts[1][1] > pts[0][1]:
        pts = pts[::-1]
    line = PathLine(pts)
    rim = p.mat('pressed_rim')
    stretches = 9                                                      # pressed loose grass, kept inside the footprint
    step = line.length / stretches
    for k in range(stretches):
        s0, s1 = k * step, (k + 1) * step
        x, z, _, _ = line.at((s0 + s1) / 2)
        pressed_rim(p, rim, rng, line, s0, s1, min(large_rim_height(x, z), 2.6), 2.6, .8, FLOOR, overlap=.8, bias=-.45)
    for k in range(27):                                                # loose stems crossing the rim top and the inner slope
        x, z, nx, nz = line.at(line.length * (k + rng.uniform(.1, .9)) / 27)
        tx, tz = -nz, nx
        if k % 3 == 2:
            a, base = math.atan2(-nz, -nx) + rng.uniform(-.8, .8), [x - nx * 1.2, 1.4, z - nz * 1.2]
        else:
            a, base = math.atan2(tz, tx) + rng.choice((0, math.pi)) + rng.uniform(-.4, .4), [x - nx * rng.uniform(.4, 1.0), 2.4, z - nz * rng.uniform(.4, 1.0)]
        p.straw(rim, base, a, rng.uniform(-.12, .08), rng.uniform(2.2, 3.4), s0=rng.randrange(8))
    for f0, f1, o in ((.12, .2, -.4), (.36, .45, -.3), (.6, .69, -.5), (.82, .9, -.3)):     # twigs worked into the rim
        x0, z0, nx0, nz0 = line.at(line.length * f0)
        x1, z1, nx1, nz1 = line.at(line.length * f1)
        h0, h1 = large_rim_height(x0, z0), large_rim_height(x1, z1)
        p.stick(rim, [x0 + nx0 * o, h0 - .55, z0 + nz0 * o], [x1 + nx1 * o, h1 - .45, z1 + nz1 * o], .4, s0=int(f0 * 50))
    for f, name in ((.22, 'leaf_green'), (.64, 'leaf_green')):         # lining leaves spilling over the inner slope
        x, z, nx, nz = line.at(line.length * f)
        p.leaf(rim, name, (x - nx * 6.4, .95, z - nz * 6.4), math.atan2(-nx, -nz), fold=.2, tilt=-.1)
    for f in (.16, .48, .8):                                           # moss clumps at the outer foot
        x, z, nx, nz = line.at(line.length * f)
        p.ball(rim, [x - nx * .1, .45, z - nz * .1], .9, 'moss', rng, seg=6, squash=.5)
    return p


def predator_nest(twigs=None):
    """Woven twig bowl of the flying (Remilia / Flandre) species on a ledge: four courses of oak and spruce twigs, a floor of
    straw, moss and dry leaves at the block's standing height (2.4) with pale feathers, a few sticks poking out.
    Interior 15.4 across so a 12.8 body fits with its wings folded. `twigs` collects the course twigs for the frame."""
    p = Prop('predator_nest')
    b = Builder(p, 7302)
    rng = b.rng
    FLOOR = 2.4
    for gx in range(-2, 2):
        for gz in range(-2, 2):
            cx, cz = (gx + .5) * 4.0, (gz + .5) * 4.0
            if math.hypot(cx, cz) > 7.2:
                continue
            e = math.hypot(cx, cz) / 9.0
            top = FLOOR - .15 + .35 * e ** 2 + rng.uniform(-.03, .03)
            b.box(rng.choice((HAY_SIDE, MOSS, PODZOL, PODZOL)), 0, (cx, top - 1.0, cz), (1.96, 1.0, 1.96))
    for i in range(22):
        a = rng.uniform(0, math.tau)
        r = math.sqrt(rng.uniform(0, 1)) * 6.6
        b.box(LEAF_DRY if i % 3 else LEAF_BIRCH, 0, (math.cos(a) * r, FLOOR + .02 + i * .022, math.sin(a) * r), (rng.uniform(1.0, 1.6), .1, rng.uniform(.9, 1.3)), yaw=rng.uniform(0, math.pi))
    for i in range(5):
        a = rng.uniform(0, math.tau)
        r = rng.uniform(1.0, 5.5)
        b.sprite(FEATHER, 0, (math.cos(a) * r, FLOOR + .3 + i * .02, math.sin(a) * r), rng.uniform(2.6, 3.6), rng.uniform(0, 6.28), tilt=rng.uniform(-.2, .2))
    count = 15
    for course in range(4):
        R = 8.3 + course * .3
        y = FLOOR - .6 + course * 1.05
        for k in range(count):
            a = math.tau * (k + .5 * (course % 2)) / count + rng.uniform(-.04, .04)
            x, z = math.cos(a) * R, math.sin(a) * R
            length = math.tau * R / count * 1.45 / 2
            centre, yaw = (x, y + rng.uniform(-.12, .12), z), -a + math.pi / 2 + rng.uniform(-.12, .12)
            b.box(LOG if (k + course) % 3 else LOG_DARK, 0, centre, (length, .55, .55),
                  yaw=yaw, pitch=rng.uniform(-.06, .06), grain=True)
            if twigs is not None:
                twigs.append((course, k, 'spruce' if (k + course) % 3 == 0 else 'oak', centre, (length, .55, .55), yaw))
    for i in range(6):                                   # sticks poking out of the weave, bound at slight angles
        a = math.tau * (i + rng.uniform(-.2, .2)) / 6
        y = FLOOR + rng.uniform(.4, 2.2)
        r0, r1 = 7.0, rng.uniform(10.2, 11.2)
        rc = (r0 + r1) / 2
        b.box(LOG if i % 2 else LOG_DARK, 0, (math.cos(a) * rc, y + .3, math.sin(a) * rc), ((r1 - r0) / 2, .5, .5),
              yaw=-a, pitch=rng.uniform(.06, .2), grain=True)
    for i in range(4):
        a = rng.uniform(0, math.tau)
        b.tuft(0, math.cos(a) * 8.4, math.sin(a) * 8.4, FLOOR + 1.2, 4.0, mat=DEAD_BUSH)
    return p


def predator_nest_large():
    """2x2 canopy aerie (wp-aerie-block, promoted from wp-pred-nest-family's draft at
    standards/yukkuri-library/drafts/pred-nest-family/build.py build_stage('finished'), the finished mesh only -- the
    draft's four build-stage frame meshes stay there for the follow-up package that wires the 2x2 frame).

    Five stacked woven courses of oak and spruce twigs flaring outward like a real eagle aerie, slanted overhanging
    sticks woven out of the rim, and a dished straw/moss/podzol lining over a heavy cross-braced foundation. Floor at
    y = 3.0 (life/LargeNestBlock "large_predator_nest" flat platform); interior clear radius >= 16.0 u at the floor,
    matching the circular NestResting.PREDATOR_AERIE (R = 15.5 u) so two adults with folded wings plus two young sleep
    with zero rim clipping. Coordinate convention matches LargeNestBlock / CareRenderer: 16 units = 1 block, footprint
    2x2 ([-16, +16] in X and Z), origin at the shared corner of the four cells, ground Y = 0."""
    p = Prop('predator_nest_large')
    b = Builder(p, 9147)

    def emit_box(section_seed, slot_idx, *args, **kwargs):
        b.rng = deterministic(section_seed * 10007 + slot_idx * 97 + 13)
        b.box(*args, **kwargs)

    def emit_tuft(section_seed, slot_idx, *args, **kwargs):
        b.rng = deterministic(section_seed * 10007 + slot_idx * 97 + 29)
        b.tuft(*args, **kwargs)

    FLOOR = 3.0

    # 1. Heavy interlaced foundation boughs forming a 2x2 cross-braced crib (lowest bottom >= 0.18 u).
    boughs = [
        (LOG_DARK, (0.0, 0.96, 2.2), (14.0, 0.56, 0.62), 0.10, 0.014),
        (LOG, (2.2, 1.56, -0.4), (13.8, 0.54, 0.58), math.pi / 2 + 0.11, 0.012),
        (LOG, (-0.4, 1.98, 0.2), (14.4, 0.52, 0.56), -math.pi / 4 - 0.07, -0.015),
        (LOG_DARK, (0.6, 1.24, -0.5), (14.6, 0.52, 0.56), math.pi / 4 + 0.05, 0.015),
        (LOG, (-0.8, 1.02, -3.2), (13.6, 0.56, 0.60), -0.11, -0.014),
        (LOG_DARK, (-3.4, 1.62, 0.9), (13.4, 0.54, 0.58), math.pi / 2 - 0.12, -0.013),
        (LOG, (0.2, 0.92, 8.0), (10.4, 0.48, 0.52), 0.14, 0.010),
        (LOG_DARK, (-0.4, 0.94, -8.2), (10.2, 0.48, 0.52), -0.15, -0.010),
    ]
    for i, (mat, centre, half, yaw, pitch) in enumerate(boughs):
        emit_box(101, i, mat, 0, centre, half, yaw=yaw, pitch=pitch, grain=True, bottom=True)

    # 2. Inner floor twig lattice bridging the hollow.
    lattice_rng = deterministic(20201)
    for i in range(10):
        a = math.tau * (i + lattice_rng.uniform(-0.12, 0.12)) / 10 + 0.17
        offset = lattice_rng.uniform(-7.0, 7.0)
        cx, cz = -math.sin(a) * offset, math.cos(a) * offset
        half_len = math.sqrt(max(18.0, 13.4 ** 2 - offset ** 2))
        cy = 2.04 + (i % 3) * 0.22 + lattice_rng.uniform(-0.04, 0.04)
        pitch = lattice_rng.uniform(-0.025, 0.025)
        mat = LOG if i % 2 == 0 else LOG_DARK
        emit_box(202, i, mat, 0, (cx, cy, cz), (half_len, 0.40, 0.44), yaw=a, pitch=pitch, grain=True, bottom=True)

    # 3. Five stacked woven courses, flaring outward (interior clear radius >= 16.0 u at y = 3.55, >= 17.2 u at y = 5.75).
    courses = [
        (0, 13.5, 1.48, 18, 0.58, 0.56, 1.48, 0.04),
        (1, 15.2, 2.48, 20, 0.56, 0.55, 1.48, 0.05),
        (2, 16.8, 3.55, 22, 0.55, 0.55, 1.50, 0.05),
        (3, 17.6, 4.68, 22, 0.52, 0.54, 1.48, 0.06),
        (4, 18.1, 5.75, 18, 0.46, 0.46, 1.42, 0.07),
    ]
    for spec in courses:
        course, R, base_y, count, thick, hy, lmult, pitch_span = spec
        crng = deterministic(30300 + course * 997)
        for k in range(count):
            a = math.tau * (k + 0.5 * (course % 2)) / count + crng.uniform(-0.04, 0.04)
            dip = -0.32 * max(0.0, math.cos(2 * a - 0.5)) if course >= 3 else 0.0
            r_var = R + crng.uniform(-0.18, 0.22)
            x, z = math.cos(a) * r_var, math.sin(a) * r_var
            length = math.tau * R / count * lmult / 2.0
            cy = base_y + dip + crng.uniform(-0.12, 0.12)
            yaw = -a + math.pi / 2 + crng.uniform(-0.10, 0.10)
            pitch = crng.uniform(-pitch_span, pitch_span)
            mat = LOG_DARK if (k + course) % 3 == 0 else LOG
            emit_box(300 + course, k, mat, 0, (x, cy, z), (length, hy, thick), yaw=yaw, pitch=pitch, grain=True, bottom=(course <= 1))

    # 4. Organic slanted overhanging eagle-nest twigs woven out of the outer rim (bounded within R <= 19.2 u).
    overhang_rng = deterministic(40409)
    base_angles = [0.28, 0.94, 1.68, 2.34, 2.98, 3.74, 4.38, 5.08]
    for i, base_a in enumerate(base_angles):
        a = base_a + overhang_rng.uniform(-0.10, 0.10)
        y = FLOOR + 0.65 + (i % 4) * 0.58 + overhang_rng.uniform(-0.10, 0.10)
        r_anchor = overhang_rng.uniform(16.4, 17.2)
        half_len = overhang_rng.uniform(2.3, 3.2)
        sgn = 1.0 if i % 2 == 0 else -1.0
        slant = sgn * overhang_rng.uniform(0.62, 0.95)
        yaw = -a + slant
        pitch = overhang_rng.uniform(0.08, 0.19)
        thick = overhang_rng.uniform(0.38, 0.46)
        cx = math.cos(a) * r_anchor + math.cos(a - slant) * 0.65
        cz = math.sin(a) * r_anchor + math.sin(a - slant) * 0.65
        mat = LOG if i % 2 == 0 else LOG_DARK
        emit_box(404, i, mat, 0, (cx, y, cz), (half_len, thick, thick), yaw=yaw, pitch=pitch, grain=True, bottom=True)

    # 5. Dished straw/moss/podzol mattress inside the 2x2 hollow.
    bedding_rng = deterministic(50503)
    rings = [(0.0, 1, 3.8), (5.2, 6, 3.5), (10.0, 12, 3.2), (13.8, 16, 2.6)]
    idx = 0
    for rad, cnt, half_w in rings:
        for k in range(cnt):
            a = (math.tau * k / cnt + rad * 0.13 + bedding_rng.uniform(-0.12, 0.12)) if cnt > 1 else 0.37
            cx = math.cos(a) * rad + (bedding_rng.uniform(-0.22, 0.22) if cnt > 1 else 0.0)
            cz = math.sin(a) * rad + (bedding_rng.uniform(-0.22, 0.22) if cnt > 1 else 0.0)
            r_norm = math.hypot(cx, cz) / 15.8
            top = FLOOR - 0.12 + 0.34 * (r_norm ** 2) + idx * 0.0085
            hy = 0.52
            mat = bedding_rng.choice((HAY, MOSS, PODZOL, PODZOL))
            yaw = -a + bedding_rng.uniform(-0.28, 0.28)
            pitch = (0.032 + 0.025 * r_norm + bedding_rng.uniform(0.0, 0.018)) if cnt > 1 else 0.018
            hx = half_w * bedding_rng.uniform(0.94, 1.08)
            hz = half_w * bedding_rng.uniform(0.90, 1.06)
            emit_box(505, idx, mat, 0, (cx, top - hy, cz), (hx, hy, hz), yaw=yaw, pitch=pitch)
            idx += 1

    # 6. Dry leaves, fresh green sprigs, pale feathers, outer dead-bush tufts.
    dry_rng = deterministic(60601)
    for i in range(40):
        a = dry_rng.uniform(0, math.tau)
        r = math.sqrt(dry_rng.uniform(0, 1)) * 14.4
        cx, cz = math.cos(a) * r, math.sin(a) * r
        r_norm = r / 15.8
        y = FLOOR + 0.14 + 0.28 * (r_norm ** 2) + i * 0.016
        mat = LEAF_DRY if i % 3 else LEAF_BIRCH
        hx, hz = dry_rng.uniform(1.1, 1.85), dry_rng.uniform(0.95, 1.45)
        yaw = dry_rng.uniform(0, math.pi)
        pitch = dry_rng.choice((-1.0, 1.0)) * dry_rng.uniform(0.025, 0.055)
        emit_box(606, i, mat, 0, (cx, y, cz), (hx, 0.10, hz), yaw=yaw, pitch=pitch)

    green_rng = deterministic(60707)
    for i in range(12):
        a = math.tau * (i + green_rng.uniform(-0.20, 0.20)) / 12 + 0.42
        r = green_rng.uniform(15.3, 16.7)
        y = FLOOR + 1.25 + green_rng.uniform(0.0, 1.10) + i * 0.022
        hx, hz = green_rng.uniform(1.2, 1.7), green_rng.uniform(0.9, 1.25)
        yaw = -a + green_rng.uniform(-0.40, 0.40)
        pitch = green_rng.uniform(-0.26, -0.09)
        emit_box(607, i, LEAF, 0, (math.cos(a) * r, y, math.sin(a) * r), (hx, 0.14, hz), yaw=yaw, pitch=pitch)

    feather_rng = deterministic(60811)
    golden = 2.399963229728653
    for i in range(9):
        a = i * golden + 0.65 + feather_rng.uniform(-0.28, 0.28)
        r = 2.2 + 8.8 * math.sqrt((i + 0.5) / 9.0) + feather_rng.uniform(-0.8, 0.8)
        y = FLOOR + 0.56 + i * 0.036
        sz = feather_rng.uniform(2.5, 3.6)
        yaw = feather_rng.uniform(0, math.tau)
        tilt = feather_rng.uniform(-0.16, 0.16)
        b.sprite(FEATHER, 0, (math.cos(a) * r, y, math.sin(a) * r), sz, yaw, tilt=tilt)

    tuft_rng = deterministic(60917)
    for i, base_a in enumerate((0.22, 0.78, 2.38, 3.02, 4.08, 5.22)):
        a = base_a + tuft_rng.uniform(-0.10, 0.10)
        r = tuft_rng.uniform(17.7, 18.1)
        emit_tuft(609, i, 0, math.cos(a) * r, math.sin(a) * r, FLOOR + 1.55 + (i % 2) * 0.30, 3.2, mat=DEAD_BUSH)

    return p


# Predator nest frame (art/props/predators/build.py writes it as native block models, one per `twigs` 1..7 of
# predator/PredatorNestFrameBlock; the 8th twig turns the block into predator_nest). The same bowl unfinished: twigs 1-3
# lay three loose sticks across the support (one along x, one diagonal beside it, one along z resting on both), twigs
# 4-7 raise the finished nest's own lower courses in place as an empty ring resting on those sticks: course 0 (4),
# course 1 in two halves (5, 6), half of course 2 (7). Every stage keeps the twigs of the last. A native element only
# turns about one axis in steps of 22.5 degrees, so each twig keeps its place, size and wood and takes the nearest such
# yaw with no pitch. Faces sample the vanilla log side with the bark running along the twig.
FRAME_TWIGS = 7
FRAME_STICKS = (('oak', (0.0, .55, 1.5), (10.0, .55, .55), 0.0),              # 1: along x
                ('oak', (-1.5, 1.6, 0.0), (9.0, .5, .5), math.pi / 2),        # 2: along z, resting on 1 and 3
                ('spruce', (.5, .45, -.5), (9.5, .45, .45), math.pi / 4))     # 3: diagonal, crossing 1 on the support
FRAME_LAID = {0: (4, 4), 1: (5, 6), 2: (7, 8)}                               # course -> stage of its first / second half


def frame_element(index, wood, centre, half, yaw):
    """One twig as a native block-model element (block corner origin: +8 on x and z)."""
    steps = round(math.degrees(yaw) / 22.5) % 8                    # the box is symmetric: yaw modulo 180 degrees
    along_z = steps in (3, 4, 5)
    angle = (steps - 4 if along_z else steps - 8 if steps > 5 else steps) * 22.5
    hx, hy, hz = (half[2], half[1], half[0]) if along_z else half
    cx, cy, cz = centre[0] + 8, centre[1], centre[2] + 8
    length, thick = 2 * half[0], 2 * half[1]
    u = index * 5 % (16 - math.ceil(thick))                        # a fixed patch of bark per twig
    v = index * 7 % max(1, 16 - math.ceil(length))
    bark = [u, v, round(u + thick, 4), round(v + min(length, 16), 4)]
    end = {'uv': [u, v, round(u + thick, 4), round(v + thick, 4)], 'texture': '#' + wood}
    side, lie = {'uv': bark, 'texture': '#' + wood, 'rotation': 90}, {'uv': bark, 'texture': '#' + wood}
    faces = ({'up': lie, 'down': lie, 'east': side, 'west': side, 'north': end, 'south': end} if along_z else
             {'up': side, 'down': side, 'north': side, 'south': side, 'east': end, 'west': end})
    element = {'from': [round(cx - hx, 4), round(cy - hy, 4), round(cz - hz, 4)],
               'to': [round(cx + hx, 4), round(cy + hy, 4), round(cz + hz, 4)], 'faces': faces}
    if angle:
        element['rotation'] = {'origin': [round(cx, 4), round(cy, 4), round(cz, 4)], 'axis': 'y', 'angle': angle}
    return element


def predator_nest_frames():
    """Native block models of the frame after 1..FRAME_TWIGS trips."""
    twigs = []
    predator_nest(twigs)
    laid = [(n, wood, centre, half, yaw) for n, (wood, centre, half, yaw) in enumerate(FRAME_STICKS, 1)]
    for course, k, wood, centre, half, yaw in twigs:
        if course in FRAME_LAID:
            laid.append((FRAME_LAID[course][(k + 4 * course) % 15 >= 8], wood, centre, half, yaw))
    textures = {'particle': 'minecraft:block/oak_log', 'oak': 'minecraft:block/oak_log', 'spruce': 'minecraft:block/spruce_log'}
    return [{'ambientocclusion': False, 'textures': textures,
             'elements': [frame_element(i, wood, centre, half, yaw) for i, (stage, wood, centre, half, yaw) in enumerate(laid)
                          if stage <= n]} for n in range(1, FRAME_TWIGS + 1)]


WILD = {'forest_burrow': forest_burrow, 'personal_leaf_nest': personal_leaf_nest, 'bedding_bundle': bedding_bundle,
        'large_wild_nest': large_wild_nest, 'predator_nest': predator_nest, 'predator_nest_large': predator_nest_large}
