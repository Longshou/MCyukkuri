"""Reimu's side locks: a long red sleeve that comes out from under the side hair between the fringe and the rear hair, wider at its frilled
lower end, and one full brush of black hair out of it with a few points. After the pictures the user chose (SIDE-LOCKS.md of this package).

Coordinates are model units on the big head in the seated rest pose for the side x > 0; the other side is its mirror image. A piece is a list
of rows (height, x, z, half width, half depth) from its lower end up. The sleeve bends with the lock: it is cloth, on the same fine joints as
the hair (body-standard/features/hair-chains/author.py: STRANDS). Heads without these joints wear the same lock in one piece, a small head a
smaller and simpler one (SEATS).
"""
from collections import defaultdict
import math
from pathlib import Path
import random
import runpy

from PIL import Image

import kit
import thin

LIB = Path(__file__).resolve().parents[3]
STRANDS = runpy.run_path(str(LIB/'body-standard/features/hair-chains/author.py'))['STRANDS']
PALETTE = '211d21', '292427', '302d2d', '393535', '484042', '554d4e', '6b6060'
BLUISH = '201d22', '26232a', '2b282d', '322e35', '3a363e', '444048', '4e4a53'     # the fat one's hair (soft_reimu.grain)
STEP = .3            # height of a bending row, up to BENDS
BENDS = 7.6
SETTLED = {'house_reimu': 15, 'reimu_bean': 5}     # the small offsets of the strands with which none lies on the plane of another
RED = '8e0815', 'a41827', 'c4121d', 'd4222d', 'de2c37', 'e5333e'     # dark to light
CREAM = 'd9cdb4', 'efe5cf', 'fff5df', 'ffffed'
PALE = 'ffd29b'
# Half the height over which the lock passes from one joint to the next, for each of STRANDS.
REACH = .40, .24, .36, .36, .36, .34, .26, .28, .26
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
# What is left of it on the sparse Reimu: one lock from the cap on her crown into the sleeve (height, distance off the bare skin, half width,
# half depth), and below the sleeve a few hairs too thin for it (from its middle outward and to the back, lower end, half width, tone).
THIN_ROOT = (5.6, .85, .36, .42), (6.3, .72, .37, .44), (7.0, .56, .40, .50), (7.75, .4, .49, .64), (8.6, .3, .6, .8), (9.2, 0, .6, .8)
THIN = (.04, -.22, .62, .30, 2), (.26, .14, 1.16, .25, 3), (-.24, .20, 1.44, .23, 1)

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
# A small head: the size of its lock against the big one, the height on it of the big head's floor, and the way down its side
# (height, x, z on the small head) that takes the place of the joints'.
# It follows the cheek, not the crown: her head narrows upward, and a lock that starts at the crown's width and goes straight stands off like an arm.
SEATS = {
    'house_reimu': (.275, .56, ((.6, 2.14, -1.72), (1.1, 2.28, -1.66), (1.9, 2.25, -1.48), (2.4, 2.13, -1.35), (2.9, 1.86, -1.20), (3.4, 1.46, -1.04))),
    'reimu_bean': (.50, 7.75, ((7.8, 4.14, -2.72), (8.7, 4.14, -2.6), (10.6, 3.72, -2.32), (11.8, 3.26, -2.14), (12.6, 2.50, -1.92))),
}
# Where the pieces go on a head whose base model names its locks otherwise.
SLOTS = {
    'reimu_bean': dict(tied_lock=['bean_braid_{}_0'], side_hair=['bean_braid_{}_0'], lock_tip=['bean_braid_{}_1'], cuff=['bean_braid_tie_{}'],
                       cuff_top=['bean_braid_rim_top_{}'], cuff_hem=['bean_braid_rim_low_{}']),
    'house_reimu': dict(cuff_hem=['cuff_hem_{}', 'cuff_fold_{}']),
    'reimu_sparse': dict(cuff_fold=['cuff_hem_{}']),
}


def dense(rows):
    """More rows where the lock bends, so that it bends and does not break."""
    out = [rows[0]]
    for a, b in zip(rows, rows[1:]):
        n = max(1, round((b[0]-a[0])/STEP)) if a[0] < BENDS else 1
        out += [tuple(round(p+(q-p)*i/n, 5) for p, q in zip(a, b)) for i in range(1, n+1)]
    return out


def along(path, y):
    """(x, z) at a height of a path of (height, x, z) from its lower end up."""
    (a, x, z), (b, p, r) = next((pair for pair in zip(path, path[1:]) if y <= pair[1][0]), path[-2:])
    q = (y-a)/(b-a)
    return x+(p-x)*q, z+(r-z)*q


def axis(y):
    """(x, z) of the middle of the lock at a height."""
    return along([(0, 7.1, -4.1), *((h, x, z) for x, h, z in reversed(STRANDS)), (9.33, 6.2, -3.0)], y)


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


def tile(rows, tone, i, palette=PALETTE):
    """The paint of kit.strand_tile for one lock: a dark hair at its edge, a light one down it and one light band across at the height where the
    hair beside has it. In the brush the light runs down from the frill instead: a band across it reads as knuckles."""
    colours = ramp(palette)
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
        wide, middle = half/count*.94, (i+.5)*2*half/count-half
        rows = []
        for t in (0, 1):
            out = reach+thick*.5-.08*t+flare*(1-t)
            rows.append((y+.015*k-high*(1 if k % 2 else .8)*(1-t), x+nx*out+(0 if nx else middle), z+nz*out+(middle if nx else 0),
                         thick*.5 if nx else wide, wide if nx else thick*.5))
        yield from sweep(rows, corner)


def strands(form):
    """(part, rows, tone) of the hair of one side."""
    apart = 1/SEATS[form][0] if form in SEATS else 1     # as far from one another on a small head
    every = [*(('side_hair', rows, 2) for rows in BESIDE), *(('tied_lock', rows, 3) for rows in OVER), ('lock_tip', heart(), 1),
             *(('lock_tip', brush(*lock[:3]), lock[3]) for lock in LOCKS), *(('forehead_root', rows, 2) for rows in BED)]
    chance = random.Random(SETTLED.get(form, 248))
    for i, (part, rows, tone) in enumerate(every):   # no two ends at one height, no two sides on one plane
        x0, z0, w0, d0 = (apart*chance.uniform(-.03, .03) for _ in range(4))
        low, high = rows[0], rows[-1]
        middle = [(y, x+x0, z+z0, w+w0*.6, d+d0*.6) for y, x, z, w, d in rows[1:-1]]
        yield part, [(low[0]-.016*apart*(i % 9), *low[1:]), *middle, (high[0]+.016*apart*(i % 9), *high[1:])], tone


def sleeve(simple=False, top=SLEEVE[-1][0]):
    """(part, colour, triangles by the corner of their tile) of the cloth: the red up to a height, the band and the frill at its hem, the band
    at the hair."""
    def band(y, high, w, d):
        return [(y, *axis(y), w, d), (y+high, *axis(y+high), w*.985, d*.985)]
    red = [(y, *axis(y), w, d) for y, w, d in SLEEVE if y < top]
    red.append((top, *axis(top), *(a+(b-a)*(top-SLEEVE[-2][0])/(SLEEVE[-1][0]-SLEEVE[-2][0]) for a, b in zip(SLEEVE[-2][1:], SLEEVE[-1][1:]))))
    if simple:
        return (('cuff', 'red', lambda c: sweep(red[::2], c)),
                ('cuff_hem', 'cream', lambda c: sweep([(HEM-.42, *axis(HEM-.42), 1.10, 1.14), (HEM+.35, *axis(HEM+.35), .86, .90)], c)),
                ('cuff_top', 'cream', lambda c: sweep(band(COLLAR-.1, .42, .68, .72), c)))
    return (('cuff', 'red', lambda c: sweep(dense(red), c, BEVEL)),
            ('cuff_fold', 'cream', lambda c: sweep(band(HEM-.10, .285, .82, .86), c, BEVEL)),
            ('cuff_hem', 'cream', lambda c: tabs(HEM+.215, .81, .85, 2, .64, .17, .16, c)),
            ('cuff_top', 'cream', lambda c: sweep(band(COLLAR, .30, .64, .68), c, BEVEL)))


def smooth(q):
    q = max(0, min(1, q))
    return q*q*(3-2*q)


def lock_weight(y, chain):
    """(bone, bone, share of the second) of a height on the lock: chain is the hand bone and its joints."""
    for k, ((_, height, _), reach) in enumerate(zip(STRANDS, REACH, strict=True)):
        if y > height-reach:
            return (chain[k], chain[k+1], round(smooth((height+reach-y)/(2*reach)), 6)) if y < height+reach else (chain[k], chain[k], 0.)
    return chain[-1], chain[-1], 0.


def weights(h, side):
    """The weight of a height on the lock of a side (left or right), None where it follows the head as the other hair does. The house one
    has only the hand bone to turn hers by; the bean and the sparse one have none that moves."""
    names = {b['name']: i for i, b in enumerate(h.model['bones'])}
    jointed = f'hand_{side}_strand_1' in names
    if not jointed and h.form != 'house_reimu':
        return lambda y: None
    chain = [names[f'hand_{side}']]+[names[f'hand_{side}_strand_{k}'] for k in range(1, len(STRANDS)+1) if jointed]
    level = seated(h.form, (*axis(SCALP)[:1], SCALP, 0))[1]
    slices = sorted((abs(b['pivot'][1]-level), i) for i, b in enumerate(h.model['bones']) if b['name'].startswith('soft_head_slice_'))
    scalp = slices[0][1]
    return lambda y: None if y >= SCALP else (chain[0], scalp, round(smooth((y-HAND)/(SCALP-HAND)), 6)) if y > HAND else lock_weight(y, chain) if jointed else (chain[0], chain[0], 0.)


def seated(form, point):
    """A point of the big head's lock on this head."""
    if form not in SEATS:
        return point
    size, floor, way = SEATS[form]
    x, y, z = point
    cx, cz = axis(y)
    px, pz = along(way, floor+y*size)
    return px+(x-cx)*size, floor+y*size, pz+(z-cz)*size


def palette(h):
    return BLUISH if h.form == 'reimu_deibu' else PALETTE


def hang(h, part, faces, moves=True):
    """Add the triangles of a piece to both sides, on the joints or, if it does not move with the lock, on the head."""
    for s in (-1, 1):
        weight = weights(h, 'left' if s < 0 else 'right') if moves else lambda y: None
        for tri in faces:
            corners = [(*(round(c, 5) for c in seated(h.form, p[:3])), *(round(c, 7) for c in p[3:]), *(weight(round(p[1], 5)) or ())) for p in tri]
            h.pieces[part, s].append([(round(s*x, 5), *etc) for x, *etc in corners[::s]])


def thin_hair():
    """(part, rows, tone) of the sparse Reimu's lock."""
    z = -3.3
    yield 'tied_lock', [(y, thin.skin(y, 'side', z)+out, z+max(0, y-7)*.27, w, d) for y, out, w, d in THIN_ROOT], 2
    for i, (out, back, low, w, tone) in enumerate(THIN):
        x, z = axis(HEM)
        yield 'lock_tip', [(low, x+out*1.5, z+back*1.5-.3, w*.5, w*.5), (low+.4, x+out*1.45, z+back*1.45-.25, w*.6, w*.6),
                           (low+.44, x+out*1.4, z+back*1.4-.22, w, w), (HEM+.2+.05*i, x+out*.8, z+back*.8, w, w)], tone


def cut(h):
    """Lay the pieces into the parts the base model has for them; the scalp hair behind the root comes in bed()."""
    small, sparse = h.form in SEATS, h.form == 'reimu_sparse'
    h.pieces = defaultdict(list)
    shared = {}
    for i, (part, rows, tone) in enumerate(thin_hair() if sparse else strands(h.form)):
        if part == 'forehead_root':
            continue
        # On a small atlas a swatch is four pixels wide: one for each tone will do.
        at = shared.get(tone) if small else None
        if at is None:
            at = shared[tone] = h.swatch(tile(rows, tone, i, palette(h)))
        hang(h, part, list(sweep(rows if small else dense(rows), at)), part != 'side_hair')
    fabric = dict(red=h.swatch(cloth()), cream=h.swatch(frill()))
    for part, colour, faces in sleeve(small, COLLAR+.15 if sparse else SLEEVE[-1][0]):
        hang(h, part, list(faces(fabric[colour])))
    laid = defaultdict(list)
    for (part, s), faces in h.pieces.items():
        laid[tuple(slot.format(s) for slot in SLOTS.get(h.form, {}).get(part, [part+'_{}']))] += faces
    for slots, faces in laid.items():
        h.parts['lock'] = faces
        h.split('lock', h.slots(*slots))


def bed(h):
    """The scalp hair behind the root, added to what the head has there."""
    i, (_, rows, tone) = next((i, piece) for i, piece in enumerate(strands(h.form)) if piece[0] == 'forehead_root')
    h.pieces = defaultdict(list)
    hang(h, 'forehead_root', list(sweep(dense(rows), h.swatch(tile(rows, tone, i, palette(h))))), False)
    for (_, s), faces in h.pieces.items():
        h.parts['forehead_root_'+('left' if s < 0 else 'right')] += faces
