"""Meshes and pixel materials shared by the playground equipment.

A surface is painted at about one texel per unit (1/16 block, vanilla density). A `Paint` keeps every texel as a step on a ramp of
item-icons/draw.py, so grain, shade and wear move a texel along its own ramp by half steps and the colours stay a small set.
Materials (steel, wood, clay ...) are painted patches; `Model` lays them on boxes, strips, sweeps and flat polygons.
"""
import base64, importlib.util, io, json, math, random, sys, uuid, zlib
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
KIT = HERE.parent / 'block-props/kit.py'
TAU = math.tau
PAD = 1


def load(name, path):
    if name not in sys.modules:
        spec = importlib.util.spec_from_file_location(name, path)
        sys.modules[name] = module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
    return sys.modules[name]


kit = load('block_props_kit', KIT)          # loaded under its own name: care-props also has a `kit`


# ---- vectors ----------------------------------------------------------------------------------------------------------
def sub(a, b): return (a[0] - b[0], a[1] - b[1], a[2] - b[2])
def add(a, b): return (a[0] + b[0], a[1] + b[1], a[2] + b[2])
def mul(a, k): return (a[0] * k, a[1] * k, a[2] * k)
def dot(a, b): return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
def cross(a, b): return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
def norm(a): return math.sqrt(dot(a, a))
def lerp(a, b, t): return a + (b - a) * t


def unit(a):
    n = norm(a)
    return (a[0] / n, a[1] / n, a[2] / n) if n > 1e-12 else (0.0, 1.0, 0.0)


def polar(r, angle, y):
    return (r * math.cos(angle), y, r * math.sin(angle))


# ---- painting ---------------------------------------------------------------------------------------------------------
def rng(key):
    return random.Random(zlib.crc32(key.encode()))


class Paint:
    """A w x h patch of (ramp, step) texels; `wrap` joins its left and right edge."""

    def __init__(self, w, h, ramp, step=2.0, wrap=False):
        self.w, self.h, self.wrap = max(1, int(w)), max(1, int(h)), wrap
        self.px = [[(ramp, float(step)) for _ in range(self.w)] for _ in range(self.h)]

    @property
    def size(self):
        return self.w, self.h

    def at(self, x, y):
        if self.wrap:
            x %= self.w
        return (x, y) if 0 <= x < self.w and 0 <= y < self.h else None

    def set(self, x, y, ramp, step):
        p = self.at(x, y)
        if p:
            self.px[p[1]][p[0]] = (ramp, float(step))

    def add(self, x, y, d):
        p = self.at(x, y)
        if p:
            ramp, step = self.px[p[1]][p[0]]
            self.px[p[1]][p[0]] = (ramp, step + d)

    def fill(self, x0, y0, x1, y1, ramp, step):
        for y in range(y0, y1):
            for x in range(x0, x1):
                self.set(x, y, ramp, step)

    def shade(self, x0, y0, x1, y1, d):
        for y in range(y0, y1):
            for x in range(x0, x1):
                self.add(x, y, d)

    def row(self, y, d): self.shade(0, y, self.w, y + 1, d)
    def col(self, x, d): self.shade(x, 0, x + 1, self.h, d)

    def grain(self, key, amount, run=(1, 3), along='x', d=.5, up=.5, box=None):
        """Short streaks one half step lighter or darker: `amount` of the texels start one."""
        r = rng(key)
        x0, y0, x1, y1 = box or (0, 0, self.w, self.h)
        for y in range(y0, y1):
            for x in range(x0, x1):
                if r.random() >= amount:
                    continue
                n, k = r.randint(*run), d if r.random() < up else -d
                for i in range(n):
                    a, b = (x + i, y) if along == 'x' else (x, y + i)
                    if x0 <= a < x1 and y0 <= b < y1:
                        self.add(a, b, k)
        return self

    def bevel(self, light=.5, dark=.5):
        """Light from the top left: the first row and column one step up, the last ones down."""
        self.row(0, light)
        self.col(0, light)
        self.row(self.h - 1, -dark)
        self.col(self.w - 1, -dark)
        return self

    def image(self):
        out = Image.new('RGBA', (self.w, self.h))
        for y, line in enumerate(self.px):
            for x, (ramp, step) in enumerate(line):
                s = max(0.0, min(len(ramp) - 1.0, round(step * 2) / 2))
                a, b = ramp[int(s)], ramp[min(len(ramp) - 1, int(s) + 1)]
                out.putpixel((x, y), tuple(round(lerp(p, q, s - int(s))) for p, q in zip(a, b)) + (255,))
        return out


def rgb_ramp(name):
    return [c if not isinstance(c, str) else tuple(int(c[i:i + 2], 16) for i in (1, 3, 5)) for c in kit.ramp(name)]


IRON, DRUM, INK, GOLD, TERRA, TEAL = (rgb_ramp(n) for n in ('IRON', 'DRUM', 'INK', 'GOLDC', 'TERRA', 'TEAL'))
WOOD, PLANK, ROPE, CREAM, WHITE, SKY = (rgb_ramp(n) for n in ('WOOD', 'PLANK', 'ROPE', 'CREAM', 'WHITE', 'SKY'))
LEAF, AMBER, JUICE, ANKO, PAPER, SAND = (rgb_ramp(n) for n in ('LEAF', 'AMBER', 'JUICE', 'ANKO', 'PAPER', 'SAND'))
RED = rgb_ramp('RED')
RUST = [TERRA[0], TERRA[1], AMBER[2]]


# ---- materials --------------------------------------------------------------------------------------------------------
def steel(w, h, key, step=2.5, along='x', wrap=False):
    """Galvanised steel: long faint streaks along the drawn direction and a few spangles."""
    p = Paint(w, h, IRON, step, wrap)
    p.grain(key, .10, (2, 5), along, .5, .5)
    return p.grain(key + '+', .03, (1, 1), along, .5, .8)


def wood(w, h, key, ramp=PLANK, step=2.0, along='x', wrap=False):
    """Sawn wood: every line along the grain has its own tone, with darker streaks in it."""
    p, r = Paint(w, h, ramp, step, wrap), rng(key)
    lines, length = (p.h, p.w) if along == 'x' else (p.w, p.h)
    for i in range(lines):
        tone = r.choice((-.5, 0, 0, 0, .5))
        for k in range(length):
            p.add(*((k, i) if along == 'x' else (i, k)), tone)
    return p.grain(key + '~', .07, (2, 5), along, .5, .25)


def end_grain(w, h, key, ramp=PLANK, step=2.5):
    """The sawn end of a beam: a light face with a ring or two round the heart."""
    p = Paint(w, h, ramp, step)
    cx, cy = (p.w - 1) / 2, (p.h - 1) / 2
    for y in range(p.h):
        for x in range(p.w):
            if int(max(abs(x - cx), abs(y - cy)) + .5) % 2 == 1:
                p.add(x, y, -.5)
    return p


def rust(p, x, y, key, n=3):
    """A rust spot with a short run below it."""
    r = rng(key)
    p.set(x, y, RUST, r.choice((0, 1)))
    for i in range(1, n):
        p.set(x + r.choice((0, 0, 1)), y + i, RUST, 1.5 if i < n - 1 else 2)


# ---- atlas ------------------------------------------------------------------------------------------------------------
def _pack(sizes):
    order = sorted(range(len(sizes)), key=lambda i: (-sizes[i][1], -sizes[i][0], i))
    size = 16
    while True:
        slots, x, y, row = [None] * len(sizes), 0, 0, 0
        for i in order:
            w, h = sizes[i]
            if x + w > size:
                x, y, row = 0, y + row, 0
            if w > size or y + h > size:
                break
            slots[i] = (x, y)
            x += w
            row = max(row, h)
        else:
            return size, slots
        size *= 2


class PixelAtlas:
    """Shelf-packed square power-of-two sheet; a one-texel gutter repeats wrapped patches and extends the edge of the others."""

    def __init__(self):
        self.entries, self.slots, self.size = {}, None, None

    def add(self, key, patch):
        if key not in self.entries:
            self.entries[key] = (patch.image(), patch.wrap)
        return key

    def layout(self):
        keys = list(self.entries)
        self.size, slots = _pack([(self.entries[k][0].size[0] + 2 * PAD, self.entries[k][0].size[1] + 2 * PAD) for k in keys])
        self.slots = {k: (x + PAD, y + PAD) for k, (x, y) in zip(keys, slots)}
        out = Image.new('RGBA', (self.size, self.size), (0, 0, 0, 0))
        for k, (ox, oy) in self.slots.items():
            img, wrap = self.entries[k]
            w, h = img.size
            for gy in range(-PAD, h + PAD):
                for gx in range(-PAD, w + PAD):
                    sx = gx % w if wrap else min(max(gx, 0), w - 1)
                    out.putpixel((ox + gx, oy + gy), img.getpixel((sx, min(max(gy, 0), h - 1))))
        return out


# ---- mesh -------------------------------------------------------------------------------------------------------------
FACE_AXES = {'up': (0, 2), 'down': (0, 2), 'north': (0, 1), 'south': (0, 1), 'east': (2, 1), 'west': (2, 1)}


class Model:
    def __init__(self, name):
        self.name, self.atlas, self.parts, self._auto = name, PixelAtlas(), [], 0

    def part(self, name, unit=0):
        for p in self.parts:
            if p['name'] == name:
                return p
        self.parts.append({'name': name, 'unit': unit, 'tris': []})
        return self.parts[-1]

    def reg(self, patch, key=None):
        if key is None:
            self._auto += 1
            key = f'_r{self._auto}'
        return self.atlas.add(key, patch)

    def tri(self, part, pts, normals, key, uvs):
        """One triangle; its winding follows the normals (one, or one per corner)."""
        if not isinstance(normals[0], (tuple, list)):
            normals = (normals,) * 3
        a, b, c = pts
        g = cross(sub(b, a), sub(c, a))
        if norm(g) < 1e-9:
            return
        if dot(g, add(add(normals[0], normals[1]), normals[2])) < 0:
            pts, uvs, normals = (a, c, b), (uvs[0], uvs[2], uvs[1]), (normals[0], normals[2], normals[1])
        part['tris'].append((tuple(tuple(float(v) for v in p) for p in pts), tuple(unit(n) for n in normals), key, tuple(uvs)))

    def quad(self, part, pts, facing, key, uvs):
        """Flat quad lit on the side of `facing`."""
        g = cross(sub(pts[2], pts[0]), sub(pts[3], pts[1]))
        if norm(g) < 1e-9:
            return
        n = unit(g)
        if dot(n, facing) < 0:
            n = mul(n, -1)
        self.tri(part, pts[:3], n, key, uvs[:3])
        self.tri(part, (pts[0], pts[2], pts[3]), n, key, (uvs[0], uvs[2], uvs[3]))

    def box(self, part, lo, hi, faces):
        """Axis-aligned box: `faces` maps a direction to a patch or (key, patch) stretched over it."""
        x0, y0, z0 = lo
        x1, y1, z1 = hi
        spec = {
            'up':    ([(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)], (0, 1, 0)),
            'down':  ([(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)], (0, -1, 0)),
            'north': ([(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)], (0, 0, -1)),
            'south': ([(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)], (0, 0, 1)),
            'east':  ([(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)], (1, 0, 0)),
            'west':  ([(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)], (-1, 0, 0)),
        }
        for side, entry in faces.items():
            key, patch = entry if isinstance(entry, tuple) else (None, entry)
            key = self.reg(patch, key)
            w, h = patch.size
            pts, n = spec[side]
            self.quad(part, pts, n, key, [(0, 0), (w, 0), (w, h), (0, h)])

    def block(self, part, lo, hi, material, key, skip=('down',)):
        """A box whose every face gets its own patch of a material: material(w, h, key, face) at one texel per unit."""
        size = [b - a for a, b in zip(lo, hi)]
        faces = {}
        for face, (u, v) in FACE_AXES.items():
            if face not in skip:
                faces[face] = (f'{key}/{face}', material(max(1, round(size[u])), max(1, round(size[v])), f'{key}/{face}', face))
        self.box(part, lo, hi, faces)

    def grid(self, part, rows, patch, us, vs, facing, key=None, closed=False, smooth=True, smooth_rows=()):
        """Surface between rows of points. facing(i, j, centre) says which side is lit; `smooth` rounds the light along a row and
        `smooth_rows` across the rows with those numbers; everything else keeps a crisp edge."""
        key = self.reg(patch, key)
        n = len(rows[0])
        segs = n if closed else n - 1
        flat = {}
        for i in range(len(rows) - 1):
            for j in range(segs):
                p, q = (j + 1) % n, rows[i + 1]
                g = cross(sub(q[p], rows[i][j]), sub(q[j], rows[i][p]))
                if norm(g) < 1e-9:
                    continue
                g = unit(g)
                centre = mul(add(add(rows[i][j], rows[i][p]), add(q[j], q[p])), .25)
                flat[i, j] = g if dot(g, facing(i, j, centre)) >= 0 else mul(g, -1)

        def corner(i, j, row, col):
            """Normal of quad (i, j) at the grid point (row, col)."""
            total = (0.0, 0.0, 0.0)
            for r in ((row - 1, row) if row in smooth_rows else (i,)):
                for c in ((col - 1, col) if smooth else (j,)):
                    total = add(total, flat.get((r, c % n if closed else c), (0.0, 0.0, 0.0)))
            return unit(total) if norm(total) > 1e-6 else flat[i, j]
        for (i, j) in flat:
            at = [(i, j), (i, j + 1), (i + 1, j + 1), (i + 1, j)]
            pts = [rows[r][c % n] for r, c in at]
            nrm = [corner(i, j, r, c) for r, c in at]
            uvs = [(us[c], vs[r]) for r, c in at]
            for a, b, c in ((0, 1, 2), (0, 2, 3)):
                self.tri(part, (pts[a], pts[b], pts[c]), (nrm[a], nrm[b], nrm[c]), key, (uvs[a], uvs[b], uvs[c]))

    def revolve(self, part, profile, patch, vs, segs, key=None, smooth=True, smooth_rows=(), arc=(0, TAU), shape=None):
        """A profile [(radius, y)] turned round the y axis; shape(angle fraction, radius, y, row) may move a point."""
        closed = arc[1] - arc[0] >= TAU - 1e-9
        count = segs if closed else segs + 1
        rows = []
        for i, (r, y) in enumerate(profile):
            line = []
            for j in range(count):
                rr, yy = shape(j / segs, r, y, i) if shape else (r, y)
                line.append(polar(rr, arc[0] + (arc[1] - arc[0]) * j / segs, yy))
            rows.append(line)

        def facing(i, j, c):
            (r0, y0), (r1, y1) = profile[i], profile[i + 1]
            return add(mul(unit((c[0], 0.0, c[2])), -(y1 - y0)), (0.0, r1 - r0, 0.0))
        self.grid(part, rows, patch, [patch.w * j / segs for j in range(segs + 1)], vs, facing, key, closed, smooth, smooth_rows)

    def sweep(self, part, section, path, patch, key=None, smooth=False, closed=False, up=(0.0, 1.0, 0.0), cap=None, size=None):
        """A section [(across, up)] carried along a path: u goes round the section by length, v along the path. `cap` closes both
        ends of an open path with a patch laid flat on them; size(i) scales the section at a path point."""
        m, n = len(path), len(section)
        frames = []
        for i in range(m):
            a = path[(i - 1) % m] if closed or i else path[0]
            b = path[(i + 1) % m] if closed or i < m - 1 else path[-1]
            t = unit(sub(b, a))
            side = unit(cross(up, t))
            frames.append((side, cross(t, side), t))
        rings = []
        for i in range(m + (1 if closed else 0)):
            (s, u, _), k = frames[i % m], size(i % m) if size else 1.0
            rings.append([add(path[i % m], add(mul(s, a * k), mul(u, b * k))) for a, b in section])
        around = [0.0]
        for j in range(n):
            (a0, b0), (a1, b1) = section[j], section[(j + 1) % n]
            around.append(around[-1] + math.hypot(a1 - a0, b1 - b0))
        along = [0.0]
        for i in range(1, len(rings)):
            along.append(along[-1] + norm(sub(path[i % m], path[i - 1])))
        centres = [path[i % m] for i in range(len(rings))]
        area = sum(section[j - 1][0] * section[j][1] - section[j][0] * section[j - 1][1] for j in range(n))

        def facing(i, j, c):
            (a0, b0), (a1, b1) = section[j], section[(j + 1) % n]
            k = 1 if area > 0 else -1
            s, u, _ = frames[i % m]
            return add(mul(s, (b1 - b0) * k), mul(u, -(a1 - a0) * k))
        patch.wrap = True
        self.grid(part, rings, patch, [patch.w * a / around[-1] for a in around], [patch.h * a / along[-1] for a in along], facing,
                  key, True, smooth)
        if cap is not None and not closed:
            for i, sign in ((0, -1), (m - 1, 1)):
                s, u, t = frames[i]
                p = path[i]
                self.polygon(part, rings[i], mul(t, sign), cap,
                             lambda q, p=p, s=s, u=u: (cap.w / 2 + dot(sub(q, p), s), cap.h / 2 - dot(sub(q, p), u)), (key or 'sweep') + '/cap')

    def polygon(self, part, points, normal, patch, uv_fn, key=None):
        """Flat ear-clipped polygon; uv_fn(point) -> texel coordinates."""
        key = self.reg(patch, key)
        normal = unit(normal)
        ref = (1.0, 0.0, 0.0) if abs(normal[0]) < .9 else (0.0, 0.0, 1.0)
        u = unit(cross(normal, ref))
        v = cross(normal, u)
        flat = [(dot(p, u), dot(p, v)) for p in points]
        area = sum(flat[k - 1][0] * flat[k][1] - flat[k][0] * flat[k - 1][1] for k in range(len(flat)))
        index = list(range(len(points)))
        if area < 0:
            index.reverse()

        def emit(a, b, c):
            self.tri(part, (points[a], points[b], points[c]), normal, key, (uv_fn(points[a]), uv_fn(points[b]), uv_fn(points[c])))
        while len(index) > 3:
            for k in range(len(index)):
                a, b, c = index[k - 1], index[k], index[(k + 1) % len(index)]
                pa, pb, pc = flat[a], flat[b], flat[c]
                turn = (pb[0] - pa[0]) * (pc[1] - pa[1]) - (pb[1] - pa[1]) * (pc[0] - pa[0])
                if turn <= 1e-9 or any(_inside(flat[m], pa, pb, pc) for m in index if m not in (a, b, c)):
                    continue
                emit(a, b, c)
                del index[k]
                break
            else:
                break
        if len(index) == 3:
            emit(*index)

    def export(self, origins=None):
        image = self.atlas.layout()
        size = self.atlas.size
        vertices, parts, elements = [], [], []
        for part in self.parts:
            start = len(vertices) // 8
            bb_vertices, bb_faces, ids = {}, {}, {}
            for pts, nrms, key, uvs in part['tris']:
                ox, oy = self.atlas.slots[key]
                w, h = self.atlas.entries[key][0].size
                names = []
                for pos, nrm, (u, v) in zip(pts, nrms, uvs):
                    tu = ox + max(0.0, min(float(w), float(u)))
                    tv = oy + max(0.0, min(float(h), float(v)))
                    p = [round(c, 3) + 0.0 for c in pos]
                    vertices.extend([*p, round(tu / size, 5) + 0.0, round(tv / size, 5) + 0.0, *[round(c, 3) + 0.0 for c in nrm]])
                    vkey = tuple(p)
                    if vkey not in ids:
                        ids[vkey] = str(len(ids))
                        bb_vertices[ids[vkey]] = p
                    names.append((ids[vkey], (round(tu, 3), round(tv, 3))))
                bb_faces[str(len(bb_faces))] = {'vertices': [k for k, _ in names], 'texture': 0, 'uv': {k: list(uv) for k, uv in names}}
            parts.append({'name': part['name'], 'start': start, 'count': len(vertices) // 8 - start, 'unit': part['unit']})
            elements.append({'name': part['name'], 'type': 'mesh', 'origin': (origins or {}).get(part['name'], [0, 0, 0]),
                             'rotation': [0, 0, 0],
                             'uuid': str(uuid.uuid5(uuid.NAMESPACE_URL, f'mcyukkuri/playgrounds/{self.name}/{part["name"]}')),
                             'vertices': bb_vertices, 'faces': bb_faces})
        bounds = [[min(vertices[k::8]), max(vertices[k::8])] for k in range(3)]
        mesh = {'format': 1, 'units_per_block': 16, 'id': self.name, 'texture_size': [size, size],
                'vertices': vertices, 'parts': parts, 'bounds': bounds}
        stream = io.BytesIO()
        image.save(stream, format='PNG', optimize=True)
        png = stream.getvalue()
        bb = {'meta': {'format_version': '4.10', 'model_format': 'free'}, 'name': self.name,
              'resolution': {'width': size, 'height': size}, 'elements': elements,
              'outliner': [e['uuid'] for e in elements],
              'textures': [{'name': 'texture', 'source': 'data:image/png;base64,' + base64.b64encode(png).decode(),
                            'width': size, 'height': size, 'uv_width': size, 'uv_height': size, 'id': '0'}]}
        return mesh, bb, png


def _inside(p, a, b, c):
    def side(p1, p2, p3):
        return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])
    d1, d2, d3 = side(p, a, b), side(p, b, c), side(p, c, a)
    return not ((d1 < -1e-9 or d2 < -1e-9 or d3 < -1e-9) and (d1 > 1e-9 or d2 > 1e-9 or d3 > 1e-9))


# ---- sections for sweeps ----------------------------------------------------------------------------------------------
def pipe(r, sides=8):
    return [(r * math.cos(TAU * (k + .5) / sides), r * math.sin(TAU * (k + .5) / sides)) for k in range(sides)]


def bar(w, h, chamfer=.3):
    """A w x h bar with its long edges taken off."""
    x, y, c = w / 2, h / 2, chamfer
    return [(x, -y + c), (x, y - c), (x - c, y), (-x + c, y), (-x, y - c), (-x, -y + c), (-x + c, -y), (x - c, -y)]


# ---- collision --------------------------------------------------------------------------------------------------------
def boxes(cells):
    """Greedy merge of unit cells into [x0, y0, z0, x1, y1, z1] boxes (x runs, then z rows, then y slabs)."""
    left, result = set(cells), []
    for x, y, z in sorted(cells, key=lambda c: (c[1], c[2], c[0])):
        if (x, y, z) not in left:
            continue
        x1 = x
        while (x1 + 1, y, z) in left:
            x1 += 1
        z1 = z
        while all((i, y, z1 + 1) in left for i in range(x, x1 + 1)):
            z1 += 1
        y1 = y
        while all((i, y1 + 1, k) in left for i in range(x, x1 + 1) for k in range(z, z1 + 1)):
            y1 += 1
        for i in range(x, x1 + 1):
            for j in range(y, y1 + 1):
                for k in range(z, z1 + 1):
                    left.discard((i, j, k))
        result.append([x, y, z, x1 + 1, y1 + 1, z1 + 1])
    return result


def columns(heights):
    """Greedy merge of unit plan cells {(x, z): (y0, y1)} with equal spans into [x0, y0, z0, x1, y1, z1] boxes."""
    left, result = dict(heights), []
    for x, z in sorted(heights, key=lambda c: (c[1], c[0])):
        if (x, z) not in left:
            continue
        span = left[(x, z)]
        x1 = x
        while left.get((x1 + 1, z)) == span:
            x1 += 1
        z1 = z
        while all(left.get((i, z1 + 1)) == span for i in range(x, x1 + 1)):
            z1 += 1
        for i in range(x, x1 + 1):
            for k in range(z, z1 + 1):
                del left[(i, k)]
        result.append([x, round(span[0], 4), z, x1 + 1, round(span[1], 4), z1 + 1])
    return result


