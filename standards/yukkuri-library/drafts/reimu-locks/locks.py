"""Three designs of Reimu's side locks, built of cubes on the bone chain and around the paper tube she already has.

A strand is a stack of cubes. Coordinates are model units in the seated rest pose for the side x > 0; the other side is its
mirror image. Every cube is cut into rows that take the chain weights of their height (features/hair-chains/author.py), so
the cubes of one height bend together and never slide through each other. Heights that matter: the root bones hold still
above 7.1, the tube is rigid from 1.73 to 4.0 and leaves x 6.34..7.52, z -4.32..-2.80 for the hair inside it.
"""
import random

PIXEL = .27          # one painted hair pixel, the size of a pixel of the face
STEP = .45           # height of a bending row
PALETTE = ('211d21', '292427', '302d2d', '393535', '484042', '554d4e', '6b6060')   # styles/reimu.py
GLOW = 7.0, 4.95, 1.2   # heights of the light on the strands: on the root, on the lock, on the tuft

# Hair of the head itself behind every root: closes the strip of skin between fringe and side hair, whatever the lock does.
BED = ((5.77, 6.27, 6.59, 8.20, -4.23, -2.03, 2), (5.47, 5.92, 8.01, 9.02, -4.01, -1.61, 2))


def root(x0, x1, bottom, z0, z1, tone, shadow=None):
    """A strand that grows out of the hair cap: two more cubes step inwards up the round of the head, those over the fringe also
    back with it. No two strands end at quite the same height, so their tops never share a plane."""
    lift, back = round(-z0*7 % 1*.12, 3), .42 if z0 < -4.6 else .09
    low, high = max(6.28+lift/3, x0-.30), max(6.04+lift/3, x0-.70)
    return [('side_hair', x0, x1, bottom, 7.42+lift, z0, z1, tone, shadow),
            ('side_climb', low, max(x1-.32, low+.60), 7.36+lift, 8.04+lift, z0+back/2, z1-.04, tone, None),
            ('side_climb', high, max(x1-.98, high+.50), 7.98+lift, 8.66+lift, z0+back, z1-.09, tone, None)]


# (part, x0, x1, bottom, top, z0, z1, tone, height just under which another cube ends and throws its shadow)
DESIGNS = {
    # Three tiers laid over each other like roof tiles, each shorter and wider than the one below it: a thick cone into the tube.
    'A': (
        ('tied_lock', 6.40, 7.44, 1.62, 6.90, -4.20, -2.90, 1, 4.72),
        ('side_hair', 6.32, 7.78, 4.72, 7.10, -4.60, -3.54, 2, 5.62),
        ('side_hair', 6.42, 7.70, 5.04, 7.06, -3.62, -2.50, 1, 6.16),
        *root(6.20, 8.12, 5.62, -5.02, -3.80, 2),
        *root(6.38, 7.98, 6.16, -3.88, -2.08, 2),
        ('lock_tip', 6.48, 7.24, .52, 1.90, -4.28, -3.34, 2, 1.60),
        ('lock_tip', 6.74, 7.52, .82, 1.88, -3.69, -2.79, 1, 1.60),
    ),
    # A fan spread along the temple that runs together towards the tube, and one strand laid across it from behind.
    'B': (
        ('tied_lock', 6.42, 7.38, 1.62, 6.60, -4.18, -2.94, 1, 4.50),
        *root(6.26, 7.44, 6.20, -5.24, -4.47, 2),
        *root(6.42, 7.56, 4.92, -4.63, -3.60, 2),
        *root(6.48, 7.50, 5.48, -3.67, -2.62, 1),
        *root(6.52, 7.62, 6.56, -2.80, -1.70, 2),
        ('side_hair', 7.10, 8.16, 6.52, 7.88, -3.10, -1.86, 3, None),
        ('side_hair', 7.04, 8.04, 5.34, 6.72, -3.86, -2.66, 3, None),
        ('side_hair', 6.98, 7.90, 4.20, 5.54, -4.68, -3.42, 3, None),
        ('lock_tip', 6.38, 7.40, .70, 1.72, -4.96, -4.04, 2, None),
        ('lock_tip', 6.46, 7.50, .52, 1.90, -4.10, -3.08, 3, 1.60),
        ('lock_tip', 6.40, 7.36, .82, 1.72, -3.14, -2.22, 1, None),
    ),
    # A bundle of slim strands with grooves between them, every end cut at its own height, and a full tuft below the tube.
    'C': (
        ('tied_lock', 6.36, 6.90, 1.68, 7.30, -4.28, -3.62, 2, None),
        ('tied_lock', 6.98, 7.50, 1.66, 7.34, -4.20, -3.54, 2, None),
        ('tied_lock', 6.42, 6.94, 1.72, 7.24, -3.54, -2.88, 1, None),
        ('tied_lock', 7.02, 7.46, 1.64, 7.18, -3.46, -2.82, 1, None),
        ('tied_lock', 6.62, 7.24, 1.74, 7.10, -3.98, -3.06, 0, None),
        *root(6.12, 6.90, 5.72, -5.04, -4.36, 2),
        *root(7.06, 7.86, 5.06, -4.92, -4.18, 3),
        *root(7.52, 8.22, 4.40, -4.04, -3.32, 2),
        *root(7.00, 7.88, 5.90, -3.18, -2.36, 3),
        *root(6.38, 6.98, 4.94, -2.94, -2.22, 1),
        ('lock_tip', 6.52, 7.34, 1.10, 1.92, -4.08, -3.10, 0, None),
        ('lock_tip', 6.10, 6.80, .74, 1.72, -4.80, -4.02, 2, None),
        ('lock_tip', 7.02, 7.78, .60, 1.72, -4.62, -3.78, 3, None),
        ('lock_tip', 6.16, 6.96, .66, 1.72, -3.60, -2.72, 1, None),
        ('lock_tip', 7.08, 7.86, .84, 1.72, -3.44, -2.52, 2, None),
    ),
}
REPLACED = 'tied_lock', 'side_hair', 'lock_tip'


def shared(a, b):
    """The faces of cube b that lie on one plane with a face of cube a and overlap it there, as indices into b[1:7]."""
    spans = [[(c[1+2*k], c[2+2*k]) for k in range(3)] for c in (a, b)]
    return [2*k+i for k in range(3) for i, q in enumerate(spans[1][k]) if any(abs(p-q) < .018 for p in spans[0][k])
            and all(min(spans[0][j][1], spans[1][j][1])-max(spans[0][j][0], spans[1][j][0]) > .01 for j in range(3) if j != k)]


def cubes(design):
    """The cubes of a design over the bed; a face that would flicker on the plane of an earlier cube is drawn in by a hair."""
    settled = []
    for cube in [*(('forehead_root', *c, None) for c in BED), *DESIGNS[design]]:
        cube = list(cube)
        while faces := {f for other in settled for f in shared(other, cube)}:
            for f in faces:
                cube[1+f] = round(cube[1+f]+(-.02 if f % 2 else .02), 3)
        settled.append(cube)
    return settled


def box(x0, x1, y0, y1, z0, z1, cuts):
    """Quads of a closed cube, cut at these heights: (which side, four corners turning outwards)."""
    levels = [y0, *(y for y in cuts if y0+.06 < y < y1-.06), y1]
    ring = (x0, z0), (x1, z0), (x1, z1), (x0, z1)
    for low, high in zip(levels, levels[1:]):
        for side, (a, b) in enumerate(zip(ring, ring[1:]+ring[:1])):
            yield side, ((a[0], low, a[1]), (a[0], high, a[1]), (b[0], high, b[1]), (b[0], low, b[1]))
    yield 'top', tuple((x, y1, z) for x, z in ring[::-1])
    yield 'bottom', tuple((x, y0, z) for x, z in ring)


def paint(sheet, corner, cells, strand, count, y0, y1, tone, shadow, ends):
    """Paint one cube's strip, one side beside the other: a dark groove at the edge of the strand, one lighter hair running down
    it, light at the heights where the head's own hair has it, the shadow of the strand above and a dark cut end."""
    rng = random.Random(1230+strand)
    left, top = corner
    rows = max(2, min(cells, round((y1-y0)/PIXEL)))
    column = 0
    for across in count:
        bright = 1+rng.randrange(max(1, across-2))
        for i in range(across):
            hair = -1 if i == across-1 else 1 if i == bright else 0
            for row in range(rows):
                y = y1-(row+.5)*(y1-y0)/rows
                value = tone+hair
                if hair >= 0 and any(abs(y-level) < (.55 if hair else .15) for level in GLOW):
                    value += 1
                if shadow is not None and shadow-.30 < y < shadow+.05:
                    value -= 1
                if ends and row == rows-1:
                    value -= 1
                sheet.putpixel((left+column, top+row), (*bytes.fromhex(PALETTE[max(0, min(6, value))]), 255))
            column += 1
    return rows


def build(design, bind, follow, sheet, origin=(64, 32), size=(192, 32)):
    """Triangles [(x, y, z, u, v, bone a, bone b, weight) * 3] by part name for both sides, painted into the free part of the
    form's swatch sheet. bind(part, side, y) gives a chain weight, follow(y) that of the head's own hair."""
    parts, spare, column, strand = {}, [], 0, 0
    for part, x0, x1, y0, y1, z0, z1, tone, shadow in cubes(design):
        tall = (y1-y0)/PIXEL > 16
        strand += part != 'side_climb'
        if not tall and spare:
            corner = spare.pop()
        else:
            assert column+8 <= size[0], 'the swatch sheet is full'
            corner = origin[0]+column, origin[1]
            column += 8
            if not tall:
                spare.append((corner[0], corner[1]+16))
        wide, deep = (max(2, min(4, round(size/PIXEL))) for size in (x1-x0, z1-z0))
        rows = paint(sheet, corner, 32 if tall else 16, strand, (wide, deep), y0, y1, tone, shadow, part not in ('forehead_root', 'side_climb'))
        cuts = [STEP*i for i in range(1, 21)]
        for s, side in ((-1, 'left'), (1, 'right')):
            name = f'forehead_root_{side}' if part == 'forehead_root' else f'{part}_{s}'.replace('climb', 'hair')
            for face, quad in box(x0, x1, y0, y1, z0, z1, cuts):
                corners = []
                for x, y, z in quad:
                    if face in ('top', 'bottom'):
                        u, v = 3.5, .5 if face == 'top' else rows-.5
                    else:
                        along, low, high = (x, x0, x1) if face in (0, 2) else (z, z0, z1)
                        first, count = (0, wide) if face in (0, 2) else (wide, deep)
                        u = first+.05+(count-.1)*(along-low)/(high-low)
                        v = .05+(rows-.1)*(y1-y)/(y1-y0)
                    weight = follow(y) if part == 'forehead_root' else bind(name, side, y)
                    corners.append((round(s*x, 5), round(y, 5), round(z, 5), round((corner[0]+u)/256, 7),
                                    round((192+corner[1]+v)/256, 7), *weight))
                if s < 0:
                    corners.reverse()
                a, b, c, d = corners
                parts.setdefault(name, []).extend([(a, b, c), (a, c, d)])
    return parts
