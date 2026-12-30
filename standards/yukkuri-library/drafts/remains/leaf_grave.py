"""Builds the leaf heap yukkuri lay over a dead one of their own, load by load, and the stick that stands at it.

Project design (user 2026-12-30: cover the body with leaves or grass and push a stick upright for a grave). Cubes of leaves, two units
wide and one high, sampling the vanilla oak and birch leaves in place at one texel per unit; a dark moss lining a quarter unit under every
face shows through the holes of the leaves, never the body. A few flat blades of vanilla short grass stand out of it.

`leaf_grave`: units 1 to 4 are the loads as they are laid (client render(name, units) draws the first `units` of them): 1 against its right
side, 2 round it with the face still free (half), 3 over the face, 4 the top (whole). Sized for a standard adult's body lying in the
natural remains form (recipe.json: 0.62 high); the hat or ribbon still looks out at the top. Same frame as the body: origin on the ground
under its middle, face toward -Z; draw it at the body's own scale.
`leaf_grave_stick`: the vanilla stick, its icon a pixel deep as `item/generated` builds it, stood on its lower end: origin where it enters
the ground, +Y up, 13 units long. The held stack is the same picture at the same size (client/HeldItemPresentation.held).
Outputs: yukkuri_props/leaf_grave.json, yukkuri_props/leaf_grave_stick.json and their entries in yukkuri_props/index.json (owner leaf_grave).
Usage: python leaf_grave.py [--check]
"""
import json
import math
import os
import sys
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
PROPS = ROOT / 'src/main/resources/assets/mcyukkuri/yukkuri_props'
MAIN = ROOT.parents[1] if ROOT.parent.name == '.worktrees' else ROOT
VANILLA = Path(os.environ.get('MCYUKKURI_VANILLA', MAIN / '.local/vanilla-ref/tex/assets/minecraft'))
V = 'minecraft:textures/'
LEAF = ('leaf', V + 'block/oak_leaves.png', (138, 190, 62))        # plains foliage
DARK = ('dark_leaf', V + 'block/oak_leaves.png', (104, 154, 50))
DRY = ('dry_leaf', V + 'block/oak_leaves.png', (196, 158, 78))
BIRCH = ('birch_leaf', V + 'block/birch_leaves.png', (148, 186, 98))
LINING = ('lining', V + 'block/moss_block.png', (178, 196, 118))
GRASS = ('grass', V + 'block/short_grass.png', (145, 189, 89))
STICK = V + 'item/stick.png'
WIDE = 2                                    # units across one cube
HALF = (12, 9)                              # the heap in units from its middle, across and lengthwise
MIDDLE = .6                                 # the body reaches further back than forward
HEIGHT = 9.2
UNDER = .25                                 # the lining lies this far inside
LIFT = .02                                  # the heap's foot stays out of the ground plane


def noise(*key):
    n = sum(v * p for v, p in zip(key, (374761393, 668265263, 2147483647))) & 0xffffffff
    n = (n ^ (n >> 13)) * 1274126177 & 0xffffffff
    return ((n ^ (n >> 16)) & 0xffff) / 65535


def smooth(a, b, x):
    q = min(1, max(0, (x - a) / (b - a)))
    return q * q * (3 - 2 * q)


def heights(i, k):
    """The height of the column of cubes (i, k) after each load."""
    x, z = (i + .5) * WIDE, (k + .5) * WIDE - MIDDLE
    r = (abs(x / HALF[0]) ** 3 + abs(z / HALF[1]) ** 3) ** (1 / 3)              # rounder than a box, fuller than an ellipse: the hair reaches the corners
    if r >= 1.02: return [0] * 4
    whole = HEIGHT * (1 - min(1, r) ** 3.6) ** .6 + 1.6 * (noise(i, k, 1) - .5)
    ragged = 1.4 * (noise(i, k, 2) - .5)
    right = smooth(.15, .8, -x / math.hypot(x, z))                       # its right side: the first load
    face = smooth(.35, .85, -z / math.hypot(x, z))
    loads = [4.6 * right, max(5 * right, 4.2 - 2.4 * face), 6.2, 99]
    return [max(0, round(min(whole, top + ragged * (top < 99)))) for top in loads]


def material(i, y, k):
    n = noise(i, y, k)
    return DRY if n < .13 else BIRCH if n < .3 else DARK if n < .55 else LEAF


def cells():
    """{(i, y, k): the load that brings this cube}."""
    out = {}
    for i in range(-HALF[0] // WIDE, HALF[0] // WIDE):
        for k in range(-HALF[1] // WIDE - 1, HALF[1] // WIDE + 1):
            for load, top in enumerate(heights(i, k), 1):
                for y in range(top): out.setdefault((i, y, k), load)
    return out


SIDES = {'west': (-1, 0, 0), 'east': (1, 0, 0), 'north': (0, 0, -1), 'south': (0, 0, 1), 'up': (0, 1, 0)}


def face(cell, side, inset=0.):
    """Corners (counter-clockwise from outside), normal and texel coordinates of one cube face."""
    n = SIDES[side]
    x0, y0, z0 = cell[0] * WIDE, cell[1], cell[2] * WIDE
    x1, y1, z1 = x0 + WIDE, y0 + 1, z0 + WIDE
    corners = {'west': [(x0, y0, z0), (x0, y0, z1), (x0, y1, z1), (x0, y1, z0)], 'east': [(x1, y0, z1), (x1, y0, z0), (x1, y1, z0), (x1, y1, z1)],
               'north': [(x1, y0, z0), (x0, y0, z0), (x0, y1, z0), (x1, y1, z0)], 'south': [(x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1)],
               'up': [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)]}[side]
    u = {'west': 2, 'east': 2, 'north': 0, 'south': 0, 'up': 0}[side]; v = 2 if side == 'up' else 1
    low = [min(c[a] for c in corners) for a in (u, v)]                 # one tile holds the whole face: 16 is a multiple of its size
    uv = [((low[0] % 16 + c[u] - low[0]) / 16, (low[1] % 16 + c[v] - low[1]) / 16) for c in corners]
    return [tuple(c[a] - n[a] * inset + (LIFT if a == 1 else 0) for a in range(3)) for c in corners], n, uv


class Mesh:
    def __init__(self, name): self.name, self.parts = name, {}

    def quad(self, stuff, unit, corners, normal, uv):
        rows = self.parts.setdefault((unit, *stuff), [])
        for q in (0, 1, 2, 0, 2, 3): rows.append([*corners[q], *uv[q], *normal])

    def export(self):
        vertices, parts = [], []
        for (unit, name, texture, tint), rows in sorted(self.parts.items(), key=lambda e: str(e[0])):
            parts.append(dict(name=f'{name}_{unit}', start=len(vertices) // 8, count=len(rows), unit=unit, texture=texture, **({'tint': list(tint)} if tint else {})))
            vertices += [round(float(v), 5) + 0. for row in rows for v in row]
        bounds = [[min(vertices[a::8]), max(vertices[a::8])] for a in range(3)]
        return dict(format=1, units_per_block=16, id=self.name, vertices=vertices, parts=parts, bounds=bounds)


def heap():
    mesh, solid = Mesh('leaf_grave'), cells()
    for cell, load in solid.items():
        for side, n in SIDES.items():
            beside = solid.get(tuple(a + b for a, b in zip(cell, n)))
            if beside is not None and beside <= load: continue        # laid with it or before it; a later load may not be there yet
            mesh.quad(material(*cell), load, *face(cell, side)); mesh.quad(LINING, load, *face(cell, side, UNDER))
    # Blades of grass that hang out of the leaves: one flat piece each, its foot inside a cube.
    for load, x, y, z, yaw, lean, texel in ((1, -10.6, 1.6, -1.5, 80, 24, 3), (1, -8.6, 3.0, 3.4, 100, 20, 8), (2, 2.4, 1.6, -7.4, 6, 24, 5), (2, 9.4, 1.8, 2.6, -80, 24, 9),
                                             (3, -4.2, 4.4, -6.4, 24, 22, 7), (3, 6.0, 4.6, 6.2, 165, 20, 2), (4, -5.2, 7.4, 2.4, 60, 16, 8), (4, 6.6, 6.6, -2.8, -30, 18, 4)):
        a, b = math.radians(yaw), math.radians(lean)
        across = (math.cos(a) * 2, 0, -math.sin(a) * 2); up = (-math.sin(a) * math.sin(b) * 4.5, math.cos(b) * 4.5, -math.cos(a) * math.sin(b) * 4.5)
        foot = (x, y, z); put = lambda s, h: tuple(foot[q] + across[q] * s + up[q] * h for q in range(3))
        corners = [put(-.5, 0), put(.5, 0), put(.5, 1), put(-.5, 1)]
        normal = (across[1] * up[2] - across[2] * up[1], across[2] * up[0] - across[0] * up[2], across[0] * up[1] - across[1] * up[0])
        size = math.hypot(*normal); normal = tuple(v / size for v in normal)
        uv = [(texel / 16, 1), ((texel + 4) / 16, 1), ((texel + 4) / 16, 7 / 16), (texel / 16, 7 / 16)]
        mesh.quad(GRASS, load, corners, normal, uv)
        mesh.quad(GRASS, load, [tuple(c[q] - normal[q] * .06 for q in range(3)) for c in reversed(corners)], tuple(-v for v in normal), uv[::-1])
    return mesh.export()


def stick():
    """The icon's pixels as cubes, turned so that the stick's own line is +Y (HeldItemPresentation.held: 45 degrees, sqrt(1/2))."""
    mesh, icon = Mesh('leaf_grave_stick'), Image.open(VANILLA / 'textures/item/stick.png').convert('RGBA')
    on = {(x, 15 - y) for x in range(16) for y in range(16) if icon.getpixel((x, y))[3] > 127}
    k = .5                                                            # sqrt(1/2) for the size, sqrt(1/2) for the turn
    turn = lambda x, y, z: ((x - y) * k, (x + y) * k, z * math.sqrt(.5))
    low = min(turn(x + a, y + b, 0)[1] for x, y in on for a in (0, 1) for b in (0, 1))
    middle = sum(turn(x + .5, y + .5, 0)[0] for x, y in on) / len(on)
    for x, y in sorted(on):
        for n in ((-1, 0, 0), (1, 0, 0), (0, -1, 0), (0, 1, 0), (0, 0, -1), (0, 0, 1)):
            if n[2] == 0 and (x + n[0], y + n[1]) in on: continue
            axis = next(a for a in range(3) if n[a]); at = [(x, x + 1), (y, y + 1), (-.5, .5)]
            p, q = [a for a in range(3) if a != axis]; fixed = at[axis][n[axis] > 0]
            loop = [(at[p][0], at[q][0]), (at[p][1], at[q][0]), (at[p][1], at[q][1]), (at[p][0], at[q][1])]
            corners = []
            for a, b in loop:
                c = [0, 0, 0]; c[axis], c[p], c[q] = fixed, a, b; c = turn(*c); corners.append((c[0] - middle, c[1] - low, c[2]))
            normal = turn(*n); size = math.hypot(*normal); normal = tuple(v / size for v in normal)
            e, f = [[corners[j][a] - corners[0][a] for a in range(3)] for j in (1, 2)]
            if sum(v * w for v, w in zip((e[1] * f[2] - e[2] * f[1], e[2] * f[0] - e[0] * f[2], e[0] * f[1] - e[1] * f[0]), normal)) < 0: corners.reverse()
            u, v = (x + .5) / 16, (15.5 - y) / 16; d = .3 / 16           # inside its own texel
            mesh.quad(('stick', STICK, None), 0, corners, normal, [(u - d, v + d), (u + d, v + d), (u + d, v - d), (u - d, v - d)])
    return mesh.export()


def outputs():
    index_path = PROPS / 'index.json'
    index = json.loads(index_path.read_text(encoding='utf-8'))
    dump = lambda data: (json.dumps(data, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8')
    out = {}
    for mesh in (heap(), stick()):
        index[mesh['id']] = {'bounds': mesh['bounds'], 'triangles': len(mesh['vertices']) // 24, 'owner': 'leaf_grave'}
        out[PROPS / f'{mesh["id"]}.json'] = dump(mesh)
    return {**out, index_path: dump(index)}


def main():
    stale = {p: d for p, d in outputs().items() if not p.is_file() or p.read_bytes().replace(b'\r\n', b'\n') != d}
    if '--check' in sys.argv:
        print('\n'.join(p.relative_to(ROOT).as_posix() for p in stale) if stale else 'leaf grave outputs are current')
        sys.exit(1 if stale else 0)
    for path, data in stale.items():
        path.write_bytes(data); print('wrote', path.relative_to(ROOT).as_posix())


if __name__ == '__main__':
    main()
