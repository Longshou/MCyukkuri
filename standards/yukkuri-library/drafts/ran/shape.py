"""Ran adult. Nine separate brushes grow from the rump. The bonnet comes off over the ears."""
from math import cos, sin, tau

from adult_study import shade_eyes
import kit
from patchouli import cross, unit

PALETTE = ('874122', 'b46023', 'da862d', 'ffbb42', 'ffda69', 'ffe992', 'fff6ce')
TONE = 3
FRINGE_TONES = (3, 4, 3, 4, 3, 4, 3)
FACE_INK = ('804018', 'da771b', 'ffbf43', 'b56324', '834727')
FACES = ('neutral', 'closed_smile', 'smug', 'open_smile')
CAP_PIVOT = [0, 10.2, .15]
OCT = ((-.60, -1), (.60, -1), (1, -.54), (1, .54), (.6, 1), (-.6, 1), (-1, .54), (-1, -.54))
SIDES = ((-1, 'left'), (1, 'right'))


# Draw the warm wing separately on smiling eyes so it stays at the lash line.
EYE_COLOURS = dict(p='ffc580', r='da5a32', l='71301f', m='b35e1d', g=FACE_INK[2])
OPEN = (
    '...............',
    '...............',
    'ppprrr.........',
    '.rrll..........',
    '..ll...........',
    '...l...........',
    '...............',
    '...............',
    '....mm...mm....',
    '......mmm......',
    '......gg.......',
    '...............')
CLOSED = (
    '...............',
    '...............',
    '...............',
    '...............',
    '....pppp.......',
    'prprrr.........',
    '.rll...........',
    '...l...........',
    '...............',
    '...............',
    '...............',
    '...............')


def finish_atlas(face, image):
    shade_eyes(image, CLOSED if face == 'closed_smile' else OPEN, EYE_COLOURS)


def pigment(h, colour):
    return tuple(c+.5 for c in h.cell(colour))


# The lower two pairs turn forward alongside the cheeks. The remaining five
# rise behind the cap. Each cubic describes the centreline of one brush, root first.
FAN = [
    ((0, 3.4, 5.12), (.26, 4.9, 11.6), (-1.26, 12.7, 13.30), (.85, 16.86, 9.94)),
    ((.86, 3.37, 5.02), (2.32, 5.45, 11.68), (6.90, 11.08, 11.52), (3.94, 15.96, 8.74)),
    ((1.59, 3.13, 4.89), (4.72, 4.1, 10.84), (10.61, 8.91, 9.65), (9.85, 13.50, 6.85)),
    ((2.33, 2.80, 4.62), (6.56, 2.62, 9.35), (13.56, 5.12, 7.54), (12.68, 9.95, 3.21)),
    ((2.91, 2.43, 4.48), (7.81, 2.95, 7.05), (10.84, 1.02, 2.18), (14.69, 5.54, .06))]
TAILS = {'tail_0': FAN[0]}
for i, path in enumerate(FAN[1:], 1):
    for sign, side in SIDES:
        TAILS[f'tail_{side}_{i}'] = [(sign*x, y+sign*(.34, -.27, .38, -.32)[i-1]*(j/3)**3,
                                     z-sign*(.48, .21, -.56, 1.01)[i-1]*(j/3)**2)
                                    for j, (x, y, z) in enumerate(path)]

LOCK_PIVOTS = {name: path[0] for name, path in TAILS.items()}
LOCK_PIVOTS.update({f'ear_{side}': [sign*4.3, 9.36, 0] for sign, side in SIDES})
PARENTS = {name: 'rump' for name in TAILS}

# Each joint sits on a cross-section, including the start of the cream and the narrow tip.
PROFILE = [(0, .63), (.14, .91), (.28, 1.31), (.45, 1.81), (.56, 2.06), (.64, 2.13),
           (.717, 2.04), (.81, 1.74), (.90, 1.05), (.96, .49), (1, .12)]
JOINT_RINGS = (0, 1, 2, 3, 4, 6, 8)


def along(path, t):
    s = 1-t
    centre = [s**3*i+3*t*s*s*j+3*t*t*s*k+t**3*l for i, j, k, l in zip(*path)]
    tangent = unit([s*s*(j-i)+2*s*t*(k-j)+t*t*(l-k) for i, j, k, l in zip(*path)])
    return centre, tangent


# Append children after the ears so existing bone indices stay stable.
CHAINS = {}
for name, path in TAILS.items():
    chain = [name]
    for k, ring in enumerate(JOINT_RINGS[1:], 1):
        child = name + ('_tip' if ring == JOINT_RINGS[-1] else f'_seg_{k}')
        LOCK_PIVOTS[child] = along(path, PROFILE[ring][0])[0]
        PARENTS[child] = chain[-1]
        chain.append(child)
    CHAINS[name] = chain


def brush(h, name, path, bones):
    """Sweep a faceted pelt along a cubic, with a broken cream blaze around the tip."""

    # Transport the previous cross-section along the curve without rolling it.
    rings = []
    axis = [1, 0, 0] if name == 'tail_0' else [0, 1, 0]
    for j, (t, r) in enumerate(PROFILE):
        origin, direction = along(path, t)
        other = unit(cross(direction, axis))
        axis = unit(cross(other, direction))
        ring = []
        for i in range(12):
            angle = tau*(i+.5)/12
            # Short tufts break the change of colour on the full part of the brush.
            tuft = (.44, -.78, .38, -.24)[i%4]
            step = tuft*{4: .32, 5: .68, 6: 1, 7: .43}.get(j, 0)
            width = r + (.18 if i%2 == 0 and j in (5, 6) else 0)
            ring.append(tuple(o+width*(u*cos(angle)+v*sin(angle))+w*step
                              for o, u, v, w in zip(origin, axis, other, direction)))
        rings.append(ring)

    def fur(j, i):
        gold = ('9b4214', 'bf5318', 'e47918', 'ffa026', 'ffb934', 'ffce56', 'ffdd79')
        cream = ('f8d49b', 'ffedc4', 'fff5db', 'fff9eb', 'fffdf9')
        glint = (0, 1, 0, 0, -1, 0, 1, 0, 1, 0, -1, 0)[i]
        if j < 6:
            return pigment(h, gold[(1, 2, 3, 4, 4, 5)[j]+glint])
        return pigment(h, cream[(1, 2, 3, 3)[j-6]+glint])
    # Loft once: adjoining meshes share one ring, with no internal caps. Give every
    # copy of that ring the same two weights, even across the jagged colour edge.
    faces = h.loft(rings, fur)
    n = len(rings[0])
    chain = CHAINS[name]
    seams = {p: (bones[a], bones[b], .5)
             for j, a, b in zip(JOINT_RINGS[1:], chain[:-1], chain[1:], strict=True)
             for p in rings[j]}
    for joint, start, end in zip(chain, JOINT_RINGS, (*JOINT_RINGS[1:], len(rings)-1), strict=True):
        section = faces[2*n*start:2*n*end]
        if start == 0:
            section.extend(faces[-2*n:-n])
        if end == len(rings)-1:
            section.extend(faces[-n:])
        rigid = (bones[joint], bones[joint], 0)
        h.parts[joint] = [[(*p, *seams.get(p[:3], rigid)) for p in tri] for tri in section]


def hair(h):
    # Offset part, a long point in the gap between the brows and two swept wings.
    for i, (x, end, y, z) in enumerate((
            (-5.52, -6.19, 5.56, -4.48), (-3.69, -4.5, 6.85, -4.76),
            (-1.87, -2.60, 7.09, -4.85), (0, -.66, 5.93, -5.07),
            (1.83, 1.34, 6.82, -4.72), (3.70, 4.39, 7.05, -4.79),
            (5.49, 5.99, 5.71, -4.46))):
        h.lock(f'bang_{i}', [
            (y, end, z-.13, .22, .29), (y+.37, end*.4+x*.6, z-.12, .54, .45),
            (y+.42, end*.4+x*.6, z-.09, .73, .52), (y+.92, x, z, .95, .64),
            (8.36, x+.37, z+.13, 1.10, .74), (9.29, x*.84+.65, z+.87, 1.13, .78),
            (9.93, x*.7+.76, z+1.82, 1.08, .76)], corner=(.73, .67))
    h.lock('hair_crown', [(7.30, 0, .1, 6.47, 4.57), (8.43, 0, .13, 6.36, 4.78),
                          (9.28, 0, .14, 6.04, 4.60), (9.91, 0, .25, 5.29, 4.15),
                          (10.42, 0, .32, 3.78, 3.27), (10.65, 0, .4, 1.62, 1.67)],
           corner=(.71, .67))
    kit.falling_back(h, (3.24, 3.56, 3.96, 4.22, 3.83, 3.57, 3.13), -.10,
                     (.28, .60, .92), lambda i: [f'hair_nape_{i}'])
    for sign, side in SIDES:
        # Full at the temples, kick outward just above each cheek.
        for i, (z, root, low, out) in enumerate((
                (-3.40, 6.21, 2.40, -.2), (-1.49, 6.57, 2.89, 1.89),
                (.58, 6.64, 2.35, 1.36), (2.50, 6.44, 2.97, 1.51), (4.47, 5.80, 3.23, .73))):
            sweep = -.49 if i == 0 else .45
            rows = [(low, out, sweep, .23, .41), (low+.41, .71*out, .73*sweep, .59, .64),
                    (low+.52, .55*out, .53*sweep, .72, .79), (low+1.29, .41*out, .13*sweep, .95, 1.08),
                    (5.70, .30, 0, 1.05, 1.24), (7.48, 0, 0, 1.09, 1.28),
                    (8.50, -.65, -.11*z, 1, 1.19), (9.53, -1.71, -.28*z, .91, 1.02)]
            h.lock(f'hair_{side}_{i}', [(y, sign*(root+x), z+dz, w, d) for y, x, dz, w, d in rows],
                   corner=(.69, .64))
        ear(h, sign, side)
    bones = {b['name']: i for i, b in enumerate(h.model['bones'])}
    for name, path in TAILS.items():
        brush(h, name, path, bones)


def ear(h, sign, side):
    # A recessed peach lining stays inside the gold rim. Both go with the body.
    profile = ((8.68, 4.04, 2.22, 1.31), (10.33, 4.62, 2.17, 1.48),
               (11.44, 5.10, 1.94, 1.19), (13.78, 6.35, 1.10, .80),
               (14.64, 6.80, .71, .50), (15.59, 7.21, .14, .18))
    edge = ((-.6, -1), (-.51, -.69), (.51, -.69), (.6, -1),
            (1, -.52), (1, .43), (.55, 1), (-.55, 1), (-1, .43), (-1, -.52))
    rings = [[(sign*(x+w*u), y, d*v) for u, v in edge] for y, x, w, d in profile]

    def shade(j, i):
        if j == 4:
            return pigment(h, '713434')
        if i in (0, 2):
            return pigment(h, 'ffdf87')
        if i == 1:
            return pigment(h, ('ffbe63', 'ffe09e', 'fa9a78', 'e66c50')[j])
        return pigment(h, ('dd7f1d', 'f8a228', 'ffc23c', 'a45727')[j])
    h.parts['ear_'+side] = h.loft(rings, shade)


def cap(h):
    # One open bonnet. The cool white border follows the scallops of the fabric.
    # y, radius X/Z, pleat depth, vertical relief, light and shadow.
    profile = [
        (11.66, 3.61, 3.02, .00, .00, '998eaa', 'a095ae'),
        (10.61, 6.47, 5.48, .00, .00, 'cac3d7', 'aba2bd'),
        (9.48, 7.81, 6.34, .20, .19, 'eee0e0', 'c5b5cd'),
        (9.13, 8.32, 6.74, .29, .30, 'bbb5d0', '948dab'),
        (9.37, 8.39, 6.85, .32, .30, 'f7f6ff', 'd0c9e6'),
        (9.49, 8.29, 6.77, .29, .28, 'fff6e9', 'e3dce4'),
        (10.13, 7.83, 6.28, .17, .13, 'fffcf4', 'e1dcec'),
        (10.45, 7.23, 5.79, .05, .02, 'c7bfdc', 'b8afcf'),
        (10.60, 7.29, 5.85, .03, .01, 'edeafa', 'dfd9ef'),
        (11.08, 7.19, 5.80, .03, .01, 'c5bbdb', 'b6aaca'),
        (11.19, 7.46, 5.99, .06, .01, 'ede6ee', 'd2cde0'),
        (11.72, 7.82, 6.29, .15, .08, 'fffaf5', 'ede9f5'),
        (12.57, 7.60, 6.02, .15, .07, 'fffcf5', 'eeeafa'),
        (13.27, 6.08, 5.21, .10, .04, 'fffcf3', 'f6f1fd'),
        (13.70, 3.83, 3.49, .03, .00, 'fffdf6', 'f6f3fe'),
        (13.83, 1.69, 1.84, .00, .00, 'fffdf6', 'fffdf6')]
    def widen(x):
        return x*(1+.19*(1-x*x))

    rings = []
    for j, (y, w, d, relief, drop, *_) in enumerate(profile):
        ring = []
        for i in range(72):
            a = tau*i/72
            u, v = sin(a), -cos(a)
            fold = (.94, .51, -1, .51)[i%4] if j <= 7 else cos(8*a)
            ring.append((widen(u)*(w+fold*relief), y-drop*fold-.41*u*u, .19+widen(v)*(d+fold*relief)))
        rings.append(ring)

    def paint(j, i):
        shadow = i%4 in (1, 2) if j <= 7 else cos(tau*(i+.5)/9) < -.52
        return pigment(h, profile[j][-1 if shadow else -2])
    h.parts['hat_bonnet'] = h.loft(rings, paint)
    stamp = seal_pattern(h)
    for sign, side in SIDES:
        hood(h, sign, side)
        tassel(h, sign, side)
        # Small lateral slips on the back half of the crown, clear of the ear pockets.
        seal(h, stamp, 'side_'+side, [(sign*x, y, z, sign*2.57) for x, y, z in (
            (5.78, 9.53, 6.23), (5.59, 10.40, 5.98), (5.40, 11.46, 5.88),
            (5.24, 11.83, 5.77), (5.17, 12.02, 5.49))], .79)
    # Two differing angles keep the front tags distinct from the symmetrical tips.
    seal(h, stamp, 'left', [(-3.97, 9.64, -6.77, -.33), (-3.62, 10.63, -6.35, -.30),
                     (-3.29, 11.79, -6.06, -.26), (-3.07, 12.31, -5.83, -.24),
                     (-2.92, 12.71, -5.34, -.23)], .86)
    seal(h, stamp, 'right', [(2.82, 9.93, -6.50, .24), (2.72, 10.75, -6.22, .21),
                      (2.60, 11.85, -6.13, .18), (2.46, 12.47, -5.98, .19),
                      (2.36, 12.89, -5.22, .16)], .85)


def hood(h, sign, side):
    # Broad cloth pockets rise over the ear tips, then fall slightly outwards.
    profile = ((10.78, 4.76, 2.50, 2.02, 0), (12.18, 5.32, 2.60, 2.12, 0),
               (13.14, 5.64, 2.56, 2.14, .18), (14.56, 6.42, 2.02, 1.71, .63),
               (15.80, 7.36, 1.31, 1.13, .74), (16.02, 8.27, .67, .63, .41),
               (15.78, 8.94, .28, .31, .32))
    rings = [[(sign*(x+u*w), y-u*fall, v*d) for u, v in OCT] for y, x, w, d, fall in profile]
    shades = ('fffcf3', 'f0edf5', 'e5deec', 'ece8f3', 'faf7ff', 'e6e2f3', 'd9d4e9', 'f3eff7')
    h.parts['hat_hood_'+side] = h.loft(rings, lambda j, i: pigment(h, shades[i]))


def tassel(h, sign, side):
    # The ends of the cap turn out above the temples. A ball and two folds
    # of a pale tassel hang free of the ear pocket.
    def make(name, profile, shades):
        rings = [[(sign*(x+u*w), y, z+v*d) for u, v in OCT] for y, x, z, w, d in profile]
        h.parts['hat_'+name+'_'+side] = h.loft(rings, lambda j, i: pigment(h, shades[i]))

    make('pompom', [(15.15, 8.94, -.14, .28, .29), (15.37, 8.95, -.14, .56, .55),
                    (15.67, 8.94, -.15, .65, .62), (16.02, 8.93, -.15, .55, .54),
                    (16.23, 8.92, -.15, .26, .27)],
         ('f7f6ff', 'ecefff', 'ced8fa', 'c3cdf2', 'dce5fe', 'ccd3f3', 'b2bddf', 'd2d9f8'))
    for i, (offset, drop) in enumerate(((-.22, .30), (.20, -.23))):
        rows = [(12.49+drop, 9.78+offset*1.8, -.11, .12, .12),
                (12.90+drop, 9.59+offset*1.7, -.22, .26, .22),
                (13.39+drop, 9.23+offset*1.6, -.24+offset*.56, .28, .24),
                (13.91, 9.10+offset*1.32, -.16+offset*.42, .23, .21),
                (14.73, 9.06+offset*.47, -.11, .16, .16),
                (15.41, 8.99+offset*.33, -.14, .15, .15)]
        make('tassel_'+str(i), rows, ('d6e2ff', 'bfcdf5', 'aabcea', 'bdccf3',
                                      'd1dcfa', 'becbf0', '97abde', 'b5c4f2'))


def seal_pattern(h):
    # A lozenge, a ring and the forked stroke below, shared by all four slips.
    mark = ('.........', '....#....', '...#.#...', '..#...#..', '...#.#...', '....#....',
            '.........', '...###...', '..#...#..', '.#..#..#.', '.#.#.#.#.', '.#..#..#.',
            '..#...#..', '...###...', '....#....', '...###...', '..#.#.#..', '....#....',
            '...#.#...', '..#...#..', '..#.#.#..', '...###...', '.........', '.........')

    def stamp(x, y):
        if x in (0, 15) or y in (0, 23):
            return bytes.fromhex('d87b24')
        ink = y < 24 and mark[y][round(x*8/15)] == '#'
        return bytes.fromhex('c93528' if ink else 'ffed87')

    return h.area(1, 2, stamp)


def seal(h, stamp, name, rows, width):
    """Short papers bent over the crown. Only the top fold enters the white cloth.
    Rows run from free end to anchor, with the horizontal tangent of the paper.
    """
    rings = []
    for x, y, z, angle in rows:
        c, s = cos(angle), sin(angle)
        rings.append([(x+u*width*c-v*.075*s, y, z+u*width*s+v*.075*c)
                      for u, v in ((-1, -1), (1, -1), (1, 1), (-1, 1))])
    colours = ('fff29a', 'c67627', 'ffda68', 'ee9c32')
    faces = h.loft(rings, lambda j, i: pigment(h, colours[i]))
    u, v = stamp
    for j in range(len(rows)-1):
        for k in (j*8, j*8+1):
            faces[k] = [(x, y, z, (u+(.5 if (x, y, z) in (rings[j][0], rings[j+1][0]) else 15.5))/256,
                         (192+v+.5+23*(rows[-1][1]-y)/(rows[-1][1]-rows[0][1]))/256)
                        for x, y, z, *_ in faces[k]]
    h.parts['hat_seal_'+name] = faces
