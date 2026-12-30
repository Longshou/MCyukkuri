"""Reimu's side locks after the pictures the user chose (README.md): a long red sleeve that comes out from under the side hair between the
fringe and the rear hair, wider at its frilled lower end, and one full brush of black hair out of it with a few points.

Coordinates are model units in the seated rest pose for the side x > 0; the other side is its mirror image. A piece is a list of rows
(height, x, z, half width, half depth) from its lower end up. The sleeve bends with the lock: it is cloth, on the same fine joints as the hair
(pose/LockJoints.java).
"""
from pathlib import Path
import math
import random
import sys

from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[2]/'presentation/placement-fit/styles'))
import reimu

STEP = .3            # height of a bending row, up to BENDS
BENDS = 7.6
SETTLED = 248          # the small offsets of the strands with which none lies on the plane of another (check.py planes)
RED = ('8e0815', 'a41827', 'c4121d', 'd4222d', 'de2c37', 'e5333e')     # of the sleeve today, dark to light
CREAM = ('d9cdb4', 'efe5cf', 'fff5df', 'ffffed')
PALE = 'ffd29b'
# The joints below the hand bone (9.33): one under the hair, five along the sleeve, three in the brush; (height, x, z) and half the
# height over which the lock passes from one to the next.
JOINTS = ((7.70, 6.62, -3.12, .40), (6.85, 6.76, -3.20, .24), (6.05, 6.90, -3.32, .36), (5.25, 7.00, -3.47, .36), (4.45, 7.07, -3.64, .36),
          (3.70, 7.12, -3.82, .34), (2.95, 7.15, -4.00, .26), (1.95, 7.16, -4.21, .28), (1.10, 7.11, -4.38, .26))
HAND, SCALP = 8.0, 8.59925   # between these the hair passes from the head (the slice of this height) to the hand bone

# The sleeve (height, half width, half depth): narrow where it leaves the hair, wide at the frill; its axis runs through the joints.
SLEEVE = ((2.935, .76, .80), (3.35, .74, .78), (4.0, .68, .72), (4.8, .61, .65), (5.6, .55, .59), (6.4, .50, .54), (7.4, .44, .48))
HEM = 2.92                   # the lower end of its red
COLLAR = 5.94                # the small upper frill, right under the hair
BEVEL = .13
# The brush: half as long as the sleeve and at once wider than it, fullest low down, one mass that parts only at its points.
FULL = 1.72, 7.18, -4.24, 1.16, 1.20     # height, x, z, half width and half depth where it is fullest
# Each lock on its outside: the way it lies from the middle (degrees from outward, toward the face), lower end, half width, tone. One main point
# toward the face, the others shorter the further back: ends of one length read as fingers.
LOCKS = ((72, .24, .66, 2), (14, .66, .60, 3), (128, .58, .58, 2), (184, .84, .58, 1), (240, 1.12, .60, 2), (302, .92, .62, 2), (340, 1.30, .34, 3))

# Scalp hair behind the root: closes the strip between fringe and side hair whatever the lock does.
BED = (
    [(6.35, 5.78, -3.95, .42, .62), (6.80, 5.80, -3.92, .46, .68), (6.84, 5.74, -3.60, .55, 1.15), (7.9, 5.58, -3.50, .62, 1.25), (8.7, 5.10, -3.30, .66, 1.20), (9.075, 4.75, -3.1, .6, 1.05)],
)
# Hair of the head that hangs over the top of the sleeve, cut in steps like the panels beside it: a long pointed one at the fringe, one at the
# rear hair, and between them a short one that moves with the lock, since the sleeve comes out from under it.
BESIDE = (
    [(4.92, 6.52, -4.52, .28, .22), (5.32, 6.58, -4.50, .30, .25), (5.37, 6.62, -4.42, .46, .40), (6.0, 6.70, -4.36, .50, .46), (6.9, 6.66, -4.26, .56, .54), (7.7, 6.42, -4.12, .62, .60), (8.4, 5.98, -3.94, .62, .62), (8.9, 5.40, -3.74, .60, .60), (9.13, 4.96, -3.62, .5, .5)],
    [(5.22, 7.12, -2.44, .28, .24), (5.62, 7.16, -2.42, .30, .27), (5.67, 7.08, -2.40, .48, .42), (6.3, 7.06, -2.38, .54, .48), (7.1, 6.92, -2.36, .60, .54), (7.8, 6.66, -2.32, .64, .58), (8.4, 6.18, -2.26, .64, .60), (8.9, 5.56, -2.18, .62, .60), (9.13, 5.08, -2.12, .5, .5)],
)
OVER = (
    [(6.04, 7.38, -3.66, .22, .24), (6.26, 7.38, -3.66, .24, .27), (6.30, 7.18, -3.36, .46, .78), (7.1, 7.08, -3.34, .50, .78), (7.8, 6.76, -3.28, .56, .74), (8.4, 6.28, -3.20, .60, .76), (8.9, 5.66, -3.10, .60, .74), (9.13, 5.18, -3.02, .5, .6)],
)


def dense(rows):
    """More rows where the lock bends, so that it bends and does not break."""
    out = [rows[0]]
    for a, b in zip(rows, rows[1:]):
        n = max(1, round((b[0]-a[0])/STEP)) if a[0] < BENDS else 1
        out += [tuple(round(p+(q-p)*i/n, 5) for p, q in zip(a, b)) for i in range(1, n+1)]
    return out


def axis(y):
    """(x, z) of the middle of the lock at a height."""
    path = [(0, 7.1, -4.1), *((h, x, z) for h, x, z, _ in reversed(JOINTS)), (9.33, 6.2, -3.0)]
    (a, x, z), (b, p, r) = next(pair for pair in zip(path, path[1:]) if y <= pair[1][0])
    q = (y-a)/(b-a)
    return x+(p-x)*q, z+(r-z)*q


def brush(turn, low, w):
    """One lock of the brush: out of the frill, over the fullest place and on into its own point, which turns a little to the face."""
    full, x, z, wide, deep = FULL
    a = math.radians(turn)
    ox, oz = math.cos(a), -math.sin(a)
    top = HEM+.04
    tx, tz = axis(top)

    def at(y, share, half):
        q = max(0, (y-full)/(top-full))**1.7
        cx, cz = x+(tx-x)*q, z+(tz-z)*q-.16*max(0, full-y)
        out = share*(1-q)+.42*q
        return y, cx+ox*(wide-half*.8)*out, cz+oz*(deep-half*.8)*out, half, half
    # Two steps to the point, as the cut ends of her hair have one.
    a, b = low+(full-low)*.30, low+(full-low)*.62
    return [at(low, .66, w*.32), at(a, .74, w*.38), at(a+.04, .76, w*.62), at(b, .88, w*.70), at(b+.04, .92, w*.94), at(full, 1, w), at(full+.35, 1, w),
            at(top-.12, 1, w*.86), at(top, 1, w*.72)]


def heart():
    """The inside of the brush, which keeps it one mass between the locks."""
    full, x, z, wide, deep = FULL
    tx, tz = axis(HEM)
    return [(.72, x-.02, z-.42, wide*.36, deep*.34), (1.1, x, z-.20, wide*.58, deep*.56), (full, x, z, wide*.76, deep*.76), (2.4, (x+tx)/2, (z+tz)/2, wide*.70, deep*.70),
            (HEM+.22, tx, tz, .5, .5)]


def ramp(colours):
    return [tuple(bytes.fromhex(rgb))+(255,) for rgb in colours]


def tile(rows, tone, i):
    """The paint of kit.strand_tile for one lock: a dark hair at its edge, a light one down it and one light band across at the height where the
    hair beside has it. In the brush the light runs down from the frill instead: a band across it reads as knuckles."""
    colours = ramp(reimu.PALETTE)
    low, high = rows[0][0], rows[-1][0]
    across = max(3, min(6, round(2*max(r[3] for r in rows)/.25)))
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        height = high-(y+.5)*(high-low)/16
        for x in range(16):
            u = x*across//16
            if i % 2:
                u = across-1-u
            value = tone-(u == 0)
            if high < 4:
                if u == 1 and height > 1.2+.35*(i % 3) or u == across-2 and height > 2.0-.2*(i % 2):
                    value += 1
                if u == 1 and height > 2.1:
                    value += 1
                if height < low+.3:
                    value -= 1
            else:
                glint = 7.05+.25*(i % 3)
                if u == 1 and glint-1.4 < height < glint+.9:
                    value += 1
                if 0 < u < across-1 and abs(height-glint) < .26:
                    value += 1
                if y == 15:
                    value -= 1
            image.putpixel((x, y), colours[max(0, min(6, value))])
    return image


def cloth():
    """The sleeve's red, one side of it: folds down it, darker under the hair, pale dashes above the frill as on her ribbon."""
    colours, pale = ramp(RED), ramp([PALE])[0]
    image = Image.new('RGBA', (16, 16))
    low, high = SLEEVE[0][0], SLEEVE[-1][0]
    for y in range(16):
        height = high-(y+.5)*(high-low)/16
        for x in range(16):
            u = x//2     # a pixel as large as one of the face
            value = 2 if u in (0, 7) or u == 5 and height < 5.2 else 4 if u == 2 and height < 5.6 else 3
            if height > 5.9:
                value -= 1
            image.putpixel((x, y), pale if y == 12 and u % 4 in (1, 2) else colours[value])
    return image


def frill():
    colours = ramp(CREAM)
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            image.putpixel((x, y), colours[3 if y < 4 else 1 if x in (0, 15) or y > 12 else 2])
    return image


def sweep(rows, corner, bevel=0):
    """The triangles of a square piece through its rows, the tile at corner of the sheet laid once around each side; a bevel cuts its edges."""
    u, v = corner[0]+.5, 192.5+corner[1]
    base, top = rows[0][0], rows[-1][0]
    rings = []
    for y, x, z, w, d in rows:
        c = [(x+w*a, y, z+d*b) for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
        rings.append([tuple(p+(q-p)*t for p, q in zip(c[j], c[j-3])) for j in range(4) for t in ((bevel, 1-bevel) if bevel else (0,))])
    level = [v+(top-r[0])*15/(top-base) for r in rows]
    n = len(rings[0])
    corners = lambda *points: tuple((*p, s/256, t/256) for p, s, t in points)
    for a, b, low, high in zip(rings, rings[1:], level, level[1:]):
        for j in range(n):
            right = u+1 if bevel and j % 2 else u+15
            p, q, r, t = (a[j], u, low), (a[(j+1) % n], right, low), (b[j], u, high), (b[(j+1) % n], right, high)
            yield corners(p, r, t)
            yield corners(p, t, q)
    for ring, shade in ((rings[0], v+15), (rings[-1][::-1], v)):
        fan = [(p, u+15*k/n, shade) for k, p in enumerate(ring)]
        for k in range(1, n-1):
            yield corners(fan[0], fan[k], fan[k+1])


def tabs(y, w, d, count, high, thick, flare, corner):
    """A frill: folds standing around the sleeve, their lower ends further out, every second one longer."""
    x, z = axis(y)
    for k in range(4*count):
        side, i = divmod(k, count)
        nx, nz = ((1, 0), (0, 1), (-1, 0), (0, -1))[side]
        half, reach = (d, w) if nx else (w, d)
        wide, along = half/count*.94, (i+.5)*2*half/count-half
        rows = []
        for t in (0, 1):
            out = reach+thick*.5-.08*t+flare*(1-t)
            rows.append((y+.015*k-high*(1 if k % 2 else .8)*(1-t), x+nx*out+(0 if nx else along), z+nz*out+(along if nx else 0),
                         thick*.5 if nx else wide, wide if nx else thick*.5))
        yield from sweep(rows, corner)


def strands():
    """(part, rows, tone) of the hair of one side."""
    every = [*(('side_hair', rows, 2) for rows in BESIDE), *(('tied_lock', rows, 3) for rows in OVER), ('lock_tip', heart(), 1),
             *(('lock_tip', brush(*lock[:3]), lock[3]) for lock in LOCKS), *(('forehead_root', rows, 2) for rows in BED)]
    chance = random.Random(SETTLED)
    for i, (part, rows, tone) in enumerate(every):   # no two ends at one height, no two sides on one plane
        x0, z0, w0, d0 = (chance.uniform(-.03, .03) for _ in range(4))
        low, high = rows[0], rows[-1]
        middle = [(y, x+x0, z+z0, w+w0*.6, d+d0*.6) for y, x, z, w, d in rows[1:-1]]
        yield part, [(low[0]-.016*(i % 9), *low[1:]), *middle, (high[0]+.016*(i % 9), *high[1:])], tone


def sleeve():
    """(part, colour, triangles by the corner of their tile) of the cloth: the red, the band and the frill at its hem, the band at the hair."""
    def band(y, high, w, d):
        return [(y, *axis(y), w, d), (y+high, *axis(y+high), w*.985, d*.985)]
    return (('cuff', 'red', lambda c: sweep(dense([(y, *axis(y), w, d) for y, w, d in SLEEVE]), c, BEVEL)),
            ('cuff_fold', 'cream', lambda c: sweep(band(HEM-.10, .285, .82, .86), c, BEVEL)),
            ('cuff_hem', 'cream', lambda c: tabs(HEM+.215, .81, .85, 2, .64, .17, .16, c)),
            ('cuff_top', 'cream', lambda c: sweep(band(COLLAR, .30, .64, .68), c, BEVEL)))


def smooth(q):
    q = max(0, min(1, q))
    return q*q*(3-2*q)


def lock_weight(y, chain):
    """(bone, bone, share of the second) of a height on the lock: chain is the hand bone and its joints."""
    for k, (height, _, _, reach) in enumerate(JOINTS):
        if y > height-reach:
            return (chain[k], chain[k+1], round(smooth((height+reach-y)/(2*reach)), 6)) if y < height+reach else (chain[k], chain[k], 0.)
    return chain[-1], chain[-1], 0.


def build(chains, follow, sheet):
    """Triangles [(x, y, z, u, v, bone a, bone b, weight) * 3] by part name for both sides, painted into the free part of the form's
    swatch sheet. chains: the hand bone and its joints by side; follow(y): the weight of the head's own hair."""
    parts, free = {}, [*range(36, 48), *range(52, 64)]
    scalp = follow(SCALP)
    scalp = scalp[1] if scalp[2] > .5 else scalp[0]

    def corner(image):
        cell = free.pop(0)
        at = 16*(cell % 16), 16*(cell//16)
        sheet.paste(image, at)
        return at

    def add(part, faces, still):
        for s, side in ((-1, 'left'), (1, 'right')):
            def weight(y):
                if still or y >= SCALP:
                    return follow(y)
                if y > HAND:
                    return chains[side][0], scalp, round(smooth((y-HAND)/(SCALP-HAND)), 6)
                return lock_weight(y, chains[side])
            name = f'forehead_root_{side}' if part == 'forehead_root' else f'{part}_{s}'
            for tri in faces:
                corners = [(round(s*x, 5), round(y, 5), round(z, 5), round(u, 7), round(v, 7), *weight(y)) for x, y, z, u, v in tri]
                parts.setdefault(name, []).append(tuple(corners[::s]))
    for i, (part, rows, tone) in enumerate(strands()):
        rows = dense(rows)
        add(part, list(sweep(rows, corner(tile(rows, tone, i)))), part in ('forehead_root', 'side_hair'))
    fabric = dict(red=corner(cloth()), cream=corner(frill()))
    for part, colour, faces in sleeve():
        add(part, list(faces(fabric[colour])), False)
    return parts


REPLACED = 'tied_lock', 'side_hair', 'lock_tip', 'cuff', 'cuff_top', 'cuff_hem', 'cuff_fold'
