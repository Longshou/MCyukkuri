"""Shared construction of the fine hair and headwear: closed locks, bevelled blocks and 16 px swatches.

Coordinates are model units in the seated rest pose (after recipe.json). Every shape of a kind lives in that kind's own
module; this file only holds what several kinds build with.
"""
from collections import Counter, defaultdict
import math
from PIL import Image

STRIP = 256, 64  # swatches are drawn on this sheet, 16 columns of 16 px tiles


class Hair:
    """The new surfaces of one form: triangles per part name and the swatches they sample."""

    def __init__(self, form, kind, model, fits):
        self.form, self.kind, self.model, self.fits = form, kind, model, fits
        self.names = [p['name'] for p in model['parts']]
        self.parts = defaultdict(list)
        self.strip = Image.new('RGBA', STRIP)
        self.tiles = 0
        self.reserved = 0     # columns at the right end of the lower rows given to large swatches
        self.cells = {}       # flat colours already on the sheet
        self.rigid = set()    # new surfaces that keep the single bone their part already hangs on
        self.stock_uv = {}    # new surfaces that keep sampling the plain atlas
        self.shaped = {}      # parts with a new block under their old weave

    def swatch(self, tile=None):
        """Reserve the next tile; returns its corner."""
        i = self.tiles
        self.tiles += 1
        assert i < 32 or i%16 < 16-self.reserved, self.form+': swatch sheet is full'
        at = 16*(i%16), 16*(i//16)
        if tile is not None:
            self.strip.paste(tile, at)
        return at

    def area(self, cols, rows, paint):
        """A swatch of cols by rows tiles from paint(x, y) -> colour, at the lower right of the sheet; returns its corner."""
        self.reserved += cols
        left, top = 16*(16-self.reserved), 16*(4-rows)
        for x in range(16*cols):
            for y in range(16*rows):
                self.strip.putpixel((left+x, top+y), tuple(max(0, min(255, round(c))) for c in paint(x, y))+(255,))
        return left, top

    def cell(self, rgb):
        """Middle of a flat 4 px patch in this colour; sixteen colours share one tile."""
        if rgb not in self.cells:
            k = len(self.cells)
            if k%16 == 0:
                self.sheet = self.swatch()
            x, y = self.sheet[0]+k%4*4, self.sheet[1]+k//4%4*4
            self.strip.paste((*bytes.fromhex(rgb), 255), (x, y, x+4, y+4))
            self.cells[rgb] = x+2, y+2
        return self.cells[rgb]

    def slots(self, *prefixes):
        return [n for n in self.names if n.startswith(prefixes)]

    def rows(self, name):
        if name in self.shaped:
            return self.shaped[name]
        raw = next(p for p in self.model['parts'] if p['name'] == name)
        return stock(raw, self.fits.get(name), self.model)

    def shape(self, name, points):
        """Give a part another block and leave its colour and weave to the headwear step."""
        colour = [(min(a)+max(a))/2 for a in list(zip(*self.rows(name)))[3:5]]
        self.shaped[name] = [(*p, *colour) for p in points]

    def cover(self, name, rows, at, across=None):
        """Lay the swatch at a corner over a part, once from edge to edge on each side."""
        extent = [(min(a), max(a)-min(a)) for a in axes(rows)]
        extent[1] = across or extent[1]

        def along(p, k):
            low, length = extent[k]
            return max(0, min(1, (p[k]-low)/length)) if length else .5
        u, v = at
        for j in range(0, len(rows), 3):
            a, b, c = tri = rows[j:j+3]
            ab, ac = [[p[k]-a[k] for k in range(3)] for p in (b, c)]
            normal = [abs(ab[k-2]*ac[k-1]-ab[k-1]*ac[k-2]) for k in range(3)]
            s, t = ((2, 1), (0, 2), (0, 1))[normal.index(max(normal))]
            self.parts[name].append([(*p[:3], (u+.5+15*along(p, s))/256, (192+v+.5+15*(1-along(p, t)))/256, *p[5:]) for p in tri])

    def lock(self, name, rows, tip=None, point=None, end_cap=None, texture=None, corner=None):
        """One closed lock, lofted through rows (y, x, z, half width, half depth) from its tip up to its root: broad square
        facets, small corner cuts and one continuous swatch per side. tip, point and end_cap name the parts of the lowest
        steps, so a lock keeps the part names its base model already has."""
        u, v = self.swatch(strand_tile(self.kind, self.tiles) if texture is None else texture)
        u, v = u+.5, v+192.5
        wide, deep = corner or (.86, .78)

        def ring(y, x, z, w, d):
            return [(x+w*a, y, z+d*b) for a, b in ((-wide, -1), (wide, -1), (1, -deep), (1, deep),
                                                   (wide, 1), (-wide, 1), (-1, deep), (-1, -deep))]

        def tri(part, *corners):
            self.parts[part].append([(*p, px/256, py/256) for p, px, py in corners])

        rings = [ring(*r) for r in rows]
        # A point and a tip each span the straight end and its shoulder.
        layers = ([end_cap] if end_cap else [])+([point]*2 if point else [])+([tip]*2 if tip else [])
        base, top = rows[0][0], rows[-1][0]
        heights = [v+(top-r[0])*15/(top-base) for r in rows]
        for k, (a, b) in enumerate(zip(rings, rings[1:])):
            label = layers[k] if k < len(layers) else name
            y0, y1 = heights[k], heights[k+1]
            assert y0 > y1
            for j in range(8):
                f = (j+1)%8
                left, right = (u, u+15) if j%2 == 0 or corner else (u+1, u+3)
                p, q, r, s = (a[j], left, y0), (a[f], right, y0), (b[j], left, y1), (b[f], right, y1)
                tri(label, p, r, s)
                tri(label, p, s, q)
        for row, part, shade, turn in ((rings[0], end_cap or point or tip or name, v+15, 1), (rings[-1], name, v+1, -1)):
            centre = tuple(sum(c)/len(c) for c in zip(*row))
            for j in range(8):
                tri(part, *((p, u+7, shade) for p in (centre, *(row[j], row[(j+1)%8])[::turn])))

    def split(self, name, slots):
        """Share the faces of one shell out to the part names that already exist, in order."""
        faces = self.parts.pop(name)
        assert len(faces) >= len(slots)
        for j, slot in enumerate(slots):
            self.parts[slot] = faces[j*len(faces)//len(slots):(j+1)*len(faces)//len(slots)]

    def sweep(self, slots, rows, tile, corner=(.65, .63), warp=None, rigid=False):
        """A lock whose faces fill several existing part names, optionally bent by warp(x, y, z)."""
        self.lock('panel', rows, texture=tile, corner=corner)
        if warp:
            self.parts['panel'] = [[(*warp(*p[:3]), *p[3:]) for p in tri] for tri in self.parts['panel']]
        if rigid:
            self.rigid.update(slots)
        self.split('panel', slots)

    @staticmethod
    def loft(rings, paint):
        """A closed shell through rings of points, two triangles a face, looking outwards. paint(j, i) names the texel of face i
        between the rings j and j+1, or a pair of texels: the one at its lower and the one at its upper edge."""
        n, faces = len(rings[0]), []

        def texels(j, i):
            p = paint(j, i)
            return [(x/256, (192+y)/256) for x, y in (p if isinstance(p[0], tuple) else (p, p))]
        for j, (a, b) in enumerate(zip(rings, rings[1:])):
            for i in range(n):
                k, (low, high) = (i+1)%n, texels(j, i)
                faces += [((*a[i], *low), (*b[i], *high), (*b[k], *high)), ((*a[i], *low), (*b[k], *high), (*a[k], *low))]
        for end, ring, j in ((0, rings[0], 0), (1, rings[-1][::-1], len(rings)-2)):
            centre = [sum(c)/n for c in zip(*ring)]
            for i in range(n):
                uv = texels(j, i if j == 0 else n-1-i)[end]
                faces.append(((*centre, *uv), (*ring[i], *uv), (*ring[(i+1)%n], *uv)))
        volume = sum(a[0]*(b[1]*c[2]-b[2]*c[1])+a[1]*(b[2]*c[0]-b[0]*c[2])+a[2]*(b[0]*c[1]-b[1]*c[0]) for a, b, c in faces)
        return faces if volume > 0 else [(a, c, b) for a, b, c in faces]

    def fill(self, slots, faces, hang):
        """Share shells hanging on one bone binding out to part names that already exist, in whole faces: the bites of a damaged
        hat are cut from triangle pairs (HatDamageGeometry.layout)."""
        pairs = [faces[k:k+2] for k in range(0, len(faces), 2)]
        assert len(pairs) >= len(slots), slots
        for j, slot in enumerate(slots):
            self.parts[slot] = [[(*p, *hang) for p in tri] for pair in pairs[j*len(pairs)//len(slots):(j+1)*len(pairs)//len(slots)]
                                for tri in pair]

    def check_closed(self):
        edges = Counter()
        for name, faces in self.parts.items():
            for tri in faces:
                a, b, c = [tuple(round(x, 6) for x in row[:3]) for row in tri]
                ab, bc = [x-y for x, y in zip(a, b)], [x-y for x, y in zip(b, c)]
                normal = [ab[i-2]*bc[i-1]-ab[i-1]*bc[i-2] for i in range(3)]
                assert sum(x*x for x in normal) > 1e-12, name
                edges.update([(a, b), (b, c), (c, a)])
        assert all(edges[b, a] == 1 for a, b in edges), self.form+': open surface'


def stock(raw, fit, model):
    """Vertex rows (x, y, z, u, v, bone a, bone b, blend) of a part as the coarse fit leaves it."""
    if fit:
        v, w = fit['vertices'], fit['weights']
        return [(*v[5*i:5*i+5], *w[3*i:3*i+3]) for i in fit['indices']]
    return [(*model['vertices'][8*i:8*i+5], *model['weights'][i]) for i in range(raw['start'], raw['start']+raw['count'])]


def axes(rows):
    return list(zip(*rows))[:3]


def is_box(rows):
    """An axis-aligned block on one bone: only these take a new cross section without changing a hinge."""
    return len(rows) == 36 and len({r[5:] for r in rows}) == 1 and all(len(set(a)) == 2 for a in axes(rows))


def bevel(rows, cut, crown, lip):
    """Bevel the four upright edges of a block and turn its hem: cut is the corner, crown the taper towards the top and lip
    how far the top edge folds in. Each face is a clean quad, which the bites of a damaged hat are cut from."""
    x, y, z = [(min(a)+max(a))/2 for a in axes(rows)]
    w, h, d = [(max(a)-min(a))/2 for a in axes(rows)]
    border = min(.16, h*.34, min(w, d)*.35)

    def ring(height, inset, taper):
        W, D = w*taper-inset, d*taper-inset
        a, b = W-min(cut, W*.35), D-min(cut, D*.35)
        return [(x+i, height, z+j) for i, j in ((-a, -D), (a, -D), (W, -b), (W, b), (a, D), (-a, D), (-W, b), (-W, -b))]
    rings = [ring(y-h, border*.5, 1), ring(y-h+border, 0, 1), ring(y+h-border, 0, crown), ring(y+h, border*lip, crown)]
    quads = [(low[i], high[i], high[(i+1)%8], low[(i+1)%8]) for low, high in zip(rings, rings[1:]) for i in range(8)]
    for cap in (rings[0], rings[-1][::-1]):
        quads += [tuple(cap[i] for i in face) for face in ((0, 1, 4, 5), (1, 2, 3, 4), (5, 6, 7, 0))]
    return [(*p, *rows[0][3:]) for a, b, c, e in quads for p in (a, b, c, a, c, e)]


def block(x, y, z, w, h, d):
    """The corners of a plain block about its middle, two triangles a side: half width, half height, half depth."""
    def quad(axis, end):
        i, j = [k for k in range(3) if k != axis]
        turn = [(-1, -1), (1, -1), (1, 1), (-1, 1)][::end if axis != 1 else -end]
        corners = []
        for a, b in turn:
            p = [0, 0, 0]
            p[axis], p[i], p[j] = end, a, b
            corners.append((x+w*p[0], y+h*p[1], z+d*p[2]))
        return [corners[k] for k in (0, 1, 2, 0, 2, 3)]
    return [p for axis in range(3) for end in (-1, 1) for p in quad(axis, end)]


def turn(rows, degrees):
    """A block leaning sideways about its own middle."""
    c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))
    x, y = [(min(a)+max(a))/2 for a in axes(rows)[:2]]
    return [(x+(p[0]-x)*c-(p[1]-y)*s, y+(p[0]-x)*s+(p[1]-y)*c, *p[2:]) for p in rows]


def seated(rows):
    """Let a block reach a little into the one it stands on, so that no two faces lie on one plane."""
    foot = min(axes(rows)[1])
    return [(x, y-.04 if y == foot else y, z, *etc) for x, y, z, *etc in rows]


def pinch(rows, knot):
    """Gather a loop at its knot, leaving both sides of the hinge seated."""
    xmid, ymid = [(min(a)+max(a))/2 for a in axes(rows)[:2]]
    return [(x, y+(ymid-y)*(.25 if abs(x-knot) < abs(xmid-knot) else -.04), z, *etc) for x, y, z, *etc in rows]


def taper_end(rows):
    """Narrow the lower half of a hanging lock."""
    ax = axes(rows)
    mid, level = (min(ax[0])+max(ax[0]))/2, sum(ax[1])/len(rows)
    return [(x+(mid-x)*.12 if y < level else x, y, z, *etc) for x, y, z, *etc in rows]


# ------------------------------------------------------------ swatches
def strand_tile(kind, i):
    """Hair: interrupted, stepped glints and a deeper lip at the cut end. The first tiles belong to the fringe."""
    ramp = [tuple(bytes.fromhex(rgb))+(255,) for rgb in kind.PALETTE]
    fringe = i < len(kind.FRINGE_TONES)
    mid = kind.FRINGE_TONES[i] if fringe else kind.TONE+(i%5 == 2)
    tile = Image.new('RGBA', (16, 16))
    # Each strand has a single broken highlight across its width, broad enough to read at game distance.
    for x in range(8):
        for y in range(8):
            u = 7-x if i%3 == 1 else x
            h = 2+(i%3 == 2)
            value = mid
            if u == 0 or (y == 7 and not fringe):
                value -= 1
            if u in (2, 3) and 1 <= y <= 4:
                value += 1
            if (u in (1, 2, 3, 5) and y == h) or (u == 4 and y == h-1):
                value += 1
            if u == 6 and y >= 5 and i%3 == 1:
                value -= 1
            tile.paste(ramp[value], (x*2, y*2, x*2+2, y*2+2))
    if fringe:
        # Short flecks: a dark band across the tips would visually join the locks.
        for x in (3+i%3, 10+i%2):
            tile.paste(ramp[mid-1], (x, 14, x+2, 15))
    return tile


def weave(paint):
    """A 16 px tile from paint(x, y) -> colour."""
    image = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            image.putpixel((x, y), tuple(max(0, min(255, round(c))) for c in paint(x, y))+(255,))
    return image


# Fabric borders run along the weave; the interior stays quiet so the eye reads the silhouette before the stitching.
def _bordered(base, x, y, stitch, level):
    edge = min(y, 15-y)
    thread = stitch(x, y, edge)
    if thread:
        return thread
    return [c+(-21 if edge == 0 else 12 if edge == 1 else 5 if y < 6 else -5)+level(x, y, edge) for c in base]


def _flat(x, y, edge):
    return 0


def _none(x, y, edge):
    return None


def _strand(base, x, y):
    level = 12 if x in (3, 4, 11) else -11 if x in (0, 8, 14) else 0
    if y in (4, 5) and x in (2, 3, 4, 6, 10, 11, 12):
        level += 13
    return [c+level-(6 if y == 15 else 0) for c in base]


def _fold(base, x, y):
    pleat = 7-abs(x-7)//3
    level = -19 if y in (pleat, 15-pleat) else 12 if y == pleat-1 else 0
    if y in (1, 2, 13) and 2 <= x <= 12:
        level += 10
    if x in (0, 15) or y in (0, 15):
        level -= 12
    return [c+level for c in base]


def _cloth(base, x, y):
    level = -15 if y >= 14 else 10 if y <= 1 else 0
    if (x == 1 and y >= 6) or (x == 14 and y >= 10):
        level -= 9
    if 2 <= x <= 5 and y in (3, 4) or x == 6 and y == 3:
        level += 10
    return [c+level for c in base]


def _star(base, x, y):
    a, b = abs(x-7.5), abs(y-7.5)
    star = min(a, b)*2.6+max(a, b)
    return (255, 249, 202) if star <= 3 else (244, 186, 68) if star <= 6 else (177, 107, 43) if star <= 8 else base


def _velvet(base, x, y):
    edge = min(y, 15-y)
    level = 9 if y == 3 else -10 if edge == 0 else 3 if y < 8 else -3
    return [c+level+(18 if y == 13 and x%4 != 0 else 0) for c in base]


def _plait(base, x, y, cross):
    lane = (15-x if cross else x)+y//2
    shift = (12 if lane%8 < 3 else -9)+(16 if 4 <= y <= 6 else -18 if y >= 13 else 0)
    return [c+shift+(18 if y in (5, 6) and lane%8 < 3 else 0) for c in base]


def _bordered_style(stitch=_none, level=_flat):
    return lambda base, x, y: _bordered(base, x, y, stitch, level)


SWATCHES = {
    'strand': _strand, 'fold': _fold, 'cloth': _cloth, 'star': _star, 'velvet': _velvet,
    'plait': lambda base, x, y: _plait(base, x, y, False), 'cross': lambda base, x, y: _plait(base, x, y, True),
    'trim': lambda base, x, y: [c+(-16 if x < 2 or y >= 13 else 14 if y <= 3 or x in (4, 5) else 0) for c in base],
    'shrine': _bordered_style(lambda x, y, e: (255, 182, 150) if e == 2 and x%5 < 3 else None,
                              lambda x, y, e: -16 if abs(y-7) in (3, 4) else 7 if abs(y-7) <= 1 else 0),
    'cuff': _bordered_style(lambda x, y, e: (255, 210, 155) if e == 2 else None,
                            lambda x, y, e: 10 if x in (3, 4, 10) else -11 if x in (1, 12) else 0),
    'alice': _bordered_style(lambda x, y, e: (255, 210, 163) if e == 2 else (255, 145, 125) if e == 4 and x%4 < 2 else None),
    'silk': _bordered_style(level=lambda x, y, e: (18 if 7 <= x+y <= 10 else -8 if 16 <= x+y <= 18 else 0)
                            + (40 if e == 2 and x%4 != 0 else 0)),
    'satin': _bordered_style(lambda x, y, e: (199, 147, 80) if e == 1 else None,
                             lambda x, y, e: 8 if x in (2, 3, 11) else -7 if x in (1, 9, 14) else 0),
    'silvery': _bordered_style(level=lambda x, y, e: 18 if (x+y)%9 < 3 else -7),
}


def swatch(base, style):
    return weave(lambda x, y: SWATCHES[style](base, x, y))


def fabric(kind, name, base):
    """The weave of an existing part no kind names itself."""
    if 'bow' in name and ('outer' in name or 'inner' in name or 'middle' in name or 'loop' in name):
        return base, 'fold'
    if any(k in name for k in ('frill', 'lace', 'hem', 'knot', 'cuff', 'scallop', 'ribbon', 'tie', 'bow_fold')):
        return base, 'trim'
    if name.startswith(('brim_', 'bow_', 'hat_', 'chen_hat_', 'alice_band_', 'braid_lock_bow')):
        return base, 'cloth'
    if 'sheen' in name:
        return base, 'strand'
    ramp = [tuple(bytes.fromhex(c)) for c in kind.PALETTE]
    return ramp[min(range(1, 6), key=lambda i: sum((a-b)**2 for a, b in zip(ramp[i], base)))], 'strand'


# ------------------------------------------------------------ cuts shared by several kinds
def stepped_fringe(h, locks):
    """Seven flat locks with two cuts each: a narrow tip and a wide shoulder. A row of locks is
    (bottom, tip left, tip right, shoulder left, shoulder right, front surface)."""
    for i, (y, lo, hi, left, right, z) in enumerate(locks):
        # A single broad step at each end. Only the roots bend, under the hat.
        tip, tw = (lo+hi)/2, (hi-lo)/2
        x, w = (left+right)/2, (right-left)/2
        d = .68 if i in (0, 6) else .52
        h.lock(f'bang_{i}', [
            (y, tip, z+.09+d*.72, tw, d*.72), (y+.49, tip, z+.06+d*.79, tw, d*.79), (y+.525, x, z+d, w, d),
            (7.93, x, z+.04+d, w+.035, d), (8.48, x*.958, z+.17+d, w+.06, d),
            (8.97, x*.905, z+.44+d, w+.04, d), (9.38, x*.85, z+.78+d, w*.93, d)], f'bang_tip_{i}')
    # Close the sides behind the outer locks. Nothing crosses the short locks at the brows.
    for s, i in ((-1, 0), (1, 6)):
        h.lock(f'bang_{i}', [(6.82, s*5.96, -3.88, .42, .76), (7.71, s*5.93, -3.79, .53, .88),
                             (8.46, s*5.64, -3.62, .61, .92), (9.24, s*5.05, -3.27, .73, .78)])


def pointed_fringe(h, prefix, points, bottoms, steps, tip, flare, centre_point=False):
    """Seven locks ending in a flat point above two shoulders: points and bottoms are the x and y of the tips, steps the
    heights of the two shoulders above them, tip the half width of the point, flare how far the roots fan out."""
    a, b = steps
    for i, (x, px, y) in enumerate(zip((-5.55, -3.68, -1.83, .015, 1.865, 3.705, 5.555), points, bottoms)):
        w = .965 if i in (0, 6) else .94
        z = (-5.32, -5.23, -5.40, -5.56, -5.29, -5.38, -5.32)[i]
        d = .70 if i in (0, 6) else .54
        fan = (i-3)*flare
        rows = [(y, px, z+.45, tip, .34), (y+a-.04, px, z+.43, tip, .35), (y+a, x, z+.47, .655, .43),
                (y+b-.04, x, z+.46, .655, .44), (y+b, x, z+d, w, d), (8.10, x+fan*.3, z+d+.05, w+.02, d),
                (8.75, x*.94+fan, z+d+.35, w+.07, d), (9.46, x*.86+fan, z+d+.79, w, d)]
        cap = None
        if i == 3 and centre_point:
            rows.insert(0, (5.55, px-.045, z+.475, tip*.76, .31))
            cap = prefix+'centre_point'
        h.lock(f'{prefix}{i}', rows, f'{prefix}tip_{i}', f'{prefix}point_{i}', cap)
    for s, i in ((-1, 0), (1, 6)):
        h.lock(f'{prefix}{i}', [(6.95, s*5.99, -3.86, .47, .75), (7.85, s*5.83, -3.79, .64, .81),
                                (8.44, s*5.56, -3.62, .75, .90), (9.22, s*5.02, -3.36, .84, .79)])


def falling_back(h, bottoms, spread, widths, labels):
    """Seven back locks falling from the crown: bottoms are the tip heights, spread how far the tips fan out per lock, widths
    the half widths of the tip and its two shoulders, labels(i) the part names of a lock (body, tip step, point step)."""
    end, low, high = widths
    for i, y in enumerate(bottoms):
        x, dx = (i-3)*1.89-.04, (i-3)*spread
        z = 6.45+(.16 if i%2 else 0)-abs(dx)*.24
        h.lock(labels(i)[0], [
            (y, x+dx, z-.63, end, .39), (y+.39, x+dx, z-.56, end, .42), (y+.44, x+.72*dx, z-.57, low, .54),
            (y+.86, x+.55*dx, z-.59, high, .58), (y+.91, x+.25*dx, z-.62, 1.01, .66), (5.32, x, z-.76, 1.04, .84),
            (7.36, x*.98, z-.99, 1.06, .93), (8.34, x*.94, z-1.43, 1.04, .94), (9.15, x*.85, z-2.05, .98, .95)], *labels(i)[1:])


def side_panels(h, left, right):
    """Four panels per side stepping down from the live sideburns to the nape: (z, half depth, bottom, reach)."""
    for s, name, panels in ((-1, 'left', left), (1, 'right', right)):
        for z, d, b, w in panels:
            h.lock('rear_side_hair_'+name, [
                (b, s*(w-.46), z+.28, .59, d*.44), (b+.42, s*(w-.39), z+.20, .61, d*.47),
                (b+.47, s*(w-.65), z+.11, .94, d*.85), (b+1.07, s*(w-.74), z, .98, d*.91),
                (4.64, s*(w-.97), z, 1.14, d), (6.24, s*(w-1.21), z-.05, 1.24, d), (7.89, s*(w-1.51), z*.94, 1.29, d),
                (8.74, s*(w-2.13), z*.84, 1.04, d*.94), (9.13, s*(w-2.75), z*.77, .88, d*.87)])


def back_panels(h, locks):
    """Five broad back locks: (x, half width, bottom, sideways drift of the tip, rear surface)."""
    for i, (x, w, b, dx, surface) in enumerate(locks):
        h.lock(f'back_lock_{i}', [
            (b, x+dx, surface-.74, w*.52, .52), (b+.43, x+dx, surface-.69, w*.56, .57),
            (b+.48, x+dx*.75, surface-.71, w*.84, .67), (b+1.02, x+dx*.55, surface-.77, w*.92, .78),
            (5.73, x, surface-.88, w, .88), (7.17, x*.99, surface-1.07, w, .94),
            (8.41, x*.95, surface-1.52, w, .99), (9.35, x*.83, surface-2.26, w*.94, .93)])
