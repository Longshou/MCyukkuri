"""Reimu's side locks grown out of her hair: square strands in the paint the rest of it has (presentation/placement-fit/
styles), gathered into the paper tube and loose again below it, on fine joints (pose/LockJoints.java).

Coordinates are model units in the seated rest pose for the side x > 0; the other side is its mirror image. A strand is a list of rows
(height, x, z, half width, half depth) from its lower end up. Its top lies in the hair of the head and moves with the scalp, from HAND down
it is the lock's, below TUBE's top it is held by the tube.
"""
from pathlib import Path
import random
import sys

from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parents[2]/'presentation/placement-fit/styles'))
import reimu

STEP = .3            # height of a bending row, up to BENDS
BENDS = 7.0
SETTLED = 256          # the small offsets of the strands with which none lies on the plane of another (check.py planes)
PIXEL = .25          # width of a painted hair, as on the panels beside
# The joints below the hand bone (9.33): five to the tube, the tube's own and three in the tuft; (height, x, z) and half the height over
# which the hair passes from one to the next, short at the two ends of the tube.
JOINTS = ((7.75, 6.90, -3.36, .42), (6.80, 6.98, -3.46, .30), (6.15, 6.98, -3.50, .32), (5.50, 6.96, -3.53, .32), (4.85, 6.94, -3.55, .30),
          (4.30, 6.93, -3.56, .20), (2.18, 6.93, -3.56, .16), (1.58, 6.97, -3.57, .28), (.98, 7.0, -3.58, .28))
TUBE = 2.2, 4.1      # today 1.73 to 4.0: a little shorter, so that the tuft has room to open
HAND, SCALP = 8.0, 8.59925   # between these the hair passes from the head (the slice of this height) to the hand bone

# Scalp hair behind the root: closes the strip between fringe and side hair whatever the lock does.
BED = (
    [(6.35, 5.78, -3.95, .42, .62), (6.80, 5.80, -3.92, .46, .68), (6.84, 5.74, -3.60, .55, 1.15), (7.9, 5.58, -3.50, .62, 1.25), (8.7, 5.10, -3.30, .66, 1.20), (9.075, 4.75, -3.1, .6, 1.05)],
)
# The strands that run together into the tube.
GATHERED = (
    # from the corner of the fringe, back and down
    [(3.6, 6.86, -3.98, .36, .26), (4.3, 6.86, -3.98, .38, .28), (5.0, 6.84, -4.08, .42, .36), (5.8, 6.76, -4.24, .46, .44), (6.6, 6.62, -4.40, .50, .50), (7.4, 6.42, -4.48, .52, .54), (8.1, 6.12, -4.42, .52, .56), (8.7, 5.66, -4.18, .52, .56), (9.12, 5.10, -3.85, .5, .5)],
    # the outer one, straight from under the crown
    [(3.6, 7.10, -3.52, .32, .36), (4.3, 7.12, -3.52, .34, .38), (5.0, 7.18, -3.50, .38, .42), (5.8, 7.20, -3.46, .42, .48), (6.6, 7.14, -3.42, .46, .54), (7.4, 6.96, -3.38, .50, .58), (8.1, 6.62, -3.32, .52, .60), (8.7, 6.04, -3.22, .54, .60), (9.12, 5.42, -3.05, .5, .55)],
    # from behind the temple, over the first panel of the side hair and forward
    [(3.6, 6.92, -3.12, .36, .24), (4.3, 6.92, -3.12, .38, .26), (5.0, 6.98, -3.00, .42, .34), (5.8, 7.06, -2.80, .46, .42), (6.6, 7.08, -2.58, .50, .50), (7.4, 6.98, -2.42, .52, .55), (8.1, 6.66, -2.32, .54, .58), (8.7, 6.02, -2.24, .54, .58), (9.12, 5.36, -2.12, .5, .5)],
    # the heart of the lock
    [(3.6, 6.62, -3.55, .22, .50), (4.3, 6.62, -3.55, .22, .52), (5.2, 6.62, -3.52, .28, .58), (6.4, 6.60, -3.48, .32, .70), (7.4, 6.42, -3.40, .36, .80), (8.2, 6.02, -3.30, .40, .82), (8.8, 5.50, -3.15, .4, .8)],
)
# Shorter ones laid over them, each cut at its own height like the rest of her hair.
OVER = (
    [(5.42, 7.18, -4.02, .28, .24), (5.80, 7.16, -4.04, .30, .27), (5.84, 7.10, -4.02, .40, .38), (6.7, 7.00, -4.05, .44, .42), (7.5, 6.78, -4.02, .46, .46), (8.2, 6.42, -3.92, .47, .48), (8.75, 5.94, -3.78, .46, .48), (9.08, 5.46, -3.62, .42, .44)],
    [(4.78, 7.36, -3.08, .24, .26), (5.16, 7.37, -3.02, .26, .29), (5.20, 7.33, -2.98, .36, .40), (6.1, 7.36, -2.92, .39, .44), (7.0, 7.30, -2.88, .42, .47), (7.8, 7.02, -2.84, .44, .50), (8.4, 6.62, -2.78, .45, .50), (8.85, 6.12, -2.70, .44, .48), (9.1, 5.70, -2.62, .4, .44)],
)
# Below the tube: a loose tuft, every strand with its own length and its own way. (x, z) out of the tube, at its fullest and at the tip.
TUFT = (
    # out of the tube, fullest at, tip at, half width, tone; the first two are its heart, the others lie on it, each cut at its own height
    ((6.93, -3.50), (7.02, -3.34, 1.00), (7.06, -3.30, .42), .46, 1),
    ((6.95, -3.68), (7.08, -3.92, .92), (7.12, -4.00, .20), .46, 2),
    ((6.76, -3.90), (6.76, -4.28, 1.12), (6.80, -4.46, .56), .32, 2),
    ((7.12, -3.94), (7.36, -4.42, 1.22), (7.42, -4.64, .74), .32, 3),
    ((7.22, -3.64), (7.62, -3.86, 1.02), (7.72, -3.98, .38), .36, 2),
    ((7.20, -3.26), (7.60, -3.06, 1.18), (7.74, -2.94, .66), .34, 3),
    ((6.92, -3.16), (7.06, -2.72, 1.04), (7.14, -2.56, .34), .36, 2),
    ((6.78, -3.24), (6.76, -2.92, 1.26), (6.78, -2.74, .84), .28, 1),
    ((7.22, -3.42), (7.80, -3.40, 1.50), (8.04, -3.42, 1.10), .24, 3),
)


def tuft(leave, full, tip, w):
    """Out of the tube, opening evenly to its fullest place low down, and on into a tip of half the width."""
    (x0, z0), (x1, z1, y1), (x2, z2, y2) = leave, full, tip
    top = TUBE[0]+.08

    def at(y, w):
        q, (x, z), (p, r) = ((y-y1)/(top-y1), (x1, z1), (x0, z0)) if y >= y1 else ((y1-y)/(y1-y2), (x1, z1), (x2, z2))
        q = min(1, q)**(1.25 if y >= y1 else 1.3)
        return y, x+(p-x)*q, z+(r-z)*q, w, w
    step = (y1-y2)*.40
    return [at(y2, w*.50), at(y2+step, w*.62), at(y2+step+.03, w*.88), at(y1, w), at((y1+top)/2, w*.80), at(top, .24), (top+.4, *at(top, 0)[1:3], .2, .2)]


def dense(rows):
    """More rows where the lock bends, so that the strand bends and does not break."""
    out = [rows[0]]
    for a, b in zip(rows, rows[1:]):
        bends = a[0] < BENDS and (b[0] < TUBE[0]+.1 or b[0] > TUBE[1])
        n = max(1, round((b[0]-a[0])/STEP)) if bends else 1
        out += [tuple(round(p+(q-p)*i/n, 5) for p, q in zip(a, b)) for i in range(1, n+1)]
    return out


def tile(rows, tone, i):
    """The paint of kit.strand_tile for a slim strand: as many hairs across as pixels of that size fit, one broken light down one of
    them and across at the height where the side hair has it, a dark hair at the edge, a darker lip at the cut end."""
    ramp = [tuple(bytes.fromhex(rgb))+(255,) for rgb in reimu.PALETTE]
    low, high = rows[0][0], rows[-1][0]
    across = max(3, min(6, round(2*max(r[3] for r in rows)/PIXEL)))
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        height = high-(y+.5)*(high-low)/16
        for x in range(16):
            u = x*across//16
            if i % 2:
                u = across-1-u
            value = tone
            if u == 0:
                value -= 1
            glint = 6.9+.3*(i % 3) if low > 3 else 1.35+.12*(i % 3)
            if u == 1 and glint-(1.5 if low > 3 else .1) < height < glint+(1.0 if low > 3 else .3):
                value += 1
            if 0 < u < across-1 and abs(height-glint) < (.28 if low > 3 else .12):
                value += 1
            if y > 13 and low < 3 or y == 15:
                value -= 1
            image.putpixel((x, y), ramp[max(0, min(6, value))])
    return image


def sweep(rows, corner):
    """The triangles of a square strand through its rows, the tile at corner of the sheet laid once around each side."""
    u, v = corner[0]+.5, 192.5+corner[1]
    base, top = rows[0][0], rows[-1][0]
    rings = [[(x+w*a, y, z+d*b) for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))] for y, x, z, w, d in rows]
    level = [v+(top-r[0])*15/(top-base) for r in rows]
    corners = lambda *points: tuple((*p, s/256, t/256) for p, s, t in points)
    for a, b, low, high in zip(rings, rings[1:], level, level[1:]):
        for j in range(4):
            p, q, r, t = (a[j], u, low), (a[j-3], u+15, low), (b[j], u, high), (b[j-3], u+15, high)
            yield corners(p, r, t)
            yield corners(p, t, q)
    for ring, shade in ((rings[0], v+15), (rings[-1][::-1], v)):
        a, b, c, d = ((p, u+5*k, shade) for k, p in enumerate(ring))
        yield corners(a, b, c)
        yield corners(a, c, d)


def strands():
    """(part, rows, tone) of one side."""
    every = [*(('tied_lock', rows, tone) for rows, tone in zip(GATHERED, (2, 3, 2, 1))), *(('side_hair', rows, 2) for rows in OVER),
             *(('lock_tip', tuft(*t[:4]), t[4]) for t in TUFT), *(('forehead_root', rows, 2) for rows in BED)]
    chance = random.Random(SETTLED)
    for i, (part, rows, tone) in enumerate(every):   # no two ends at one height, no two sides on one plane
        x0, z0, w0, d0 = (chance.uniform(-.03, .03) for _ in range(4))
        low, high = rows[0], rows[-1]
        middle = [(y, x+x0, z+z0, w+w0*.6, d+d0*.6) for y, x, z, w, d in rows[1:-1]]
        yield part, [(low[0]-.03*(i % 5), *low[1:]), *middle, (high[0]+.03*(i % 10), *high[1:])], tone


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
    for i, (part, rows, tone) in enumerate(strands()):
        rows = dense(rows)
        corner = 16*(free[i] % 16), 16*(free[i]//16)
        sheet.paste(tile(rows, tone, i), corner)
        faces = list(sweep(rows, corner))
        for s, side in ((-1, 'left'), (1, 'right')):
            def weight(y):
                if part == 'forehead_root' or y >= SCALP:
                    return follow(y)
                if y > HAND:
                    return chains[side][0], scalp, round(smooth((y-HAND)/(SCALP-HAND)), 6)
                return lock_weight(y, chains[side])
            name = f'forehead_root_{side}' if part == 'forehead_root' else f'{part}_{s}'
            for tri in faces:
                corners = [(round(s*x, 5), round(y, 5), round(z, 5), round(u, 7), round(v, 7), *weight(y)) for x, y, z, u, v in tri]
                parts.setdefault(name, []).append(tuple(corners[::s]))
    return parts


REPLACED = 'tied_lock', 'side_hair', 'lock_tip'
