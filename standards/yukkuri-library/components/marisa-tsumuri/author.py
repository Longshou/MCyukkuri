"""Author the shell of the shell Marisa: low and fat, two whorls and a blunt tip, thick ribbed horns.

One big ring sits round the head like a beanie, its edge rolled in to the forehead and running down behind the braid to the
cheeks; a second, smaller ring lies on top of it and behind, ending in a round tip. Form after wiki/art-references/images/M09
(キリライターあき); colours are the light greens the shell always had.

Units and axes are those of the rounded standard body (front -Z, braid +X), so body-standard/build.py takes these meshes over
as they are, in place of the cube shell frozen in inputs/marisa_tsumuri. `repaint` lays the shell's own pixels on every face
atlas of the character (character_appearance.py). Run this file to write shell.json, then build.py --character marisa_tsumuri.
"""
from functools import lru_cache
from pathlib import Path
import json
import math
import uuid

HERE = Path(__file__).resolve().parent
ATLAS = 512
TURN = math.tau

# ---- form ----------------------------------------------------------------------------------------------------------------
# A lump is centre, half sizes (x, up, down, front, back) and how square it is (2 round, higher fuller).
CENTRE = (0., 6.4, .6)                     # all round lines of the big ring run from here
RING = (CENTRE, (9.75, 7.3, 8.6, 8.3, 8.6), 2.75)
INSIDE = (CENTRE, (8.85, 5.45, 8.2, 6.95, 7.5), 4.2)   # room for hair and braid root; also the withdrawn body
SECOND = ((-.8, 11.2, 4.8), (6.8, 4.9, 5.4, 5.6, 5.9), 2.3)
TIP = ((.1, 13.9, 7.4), (3.4, 2.9, 3.2, 3.2, 3.1), 2.1)
# Height of the front edge round the head: degrees from the face to the back of the head, then the height.
EDGE = ((0, 8.15), (28, 8.2), (52, 8.4), (75, 8.0), (90, 5.6), (104, 3.9), (120, 3.2), (145, 3.1), (165, 3.3), (180, 3.4))
ROLL = 1.5                                 # the edge turns in over this distance
POLE = (0., .80, .60)                      # the lines meet here, under the second ring
AROUND, UP = 60, 22                        # faces round the big ring and from edge to pole
AROUND_2, UP_2 = 44, 16
AROUND_3, UP_3 = 28, 8
# Horns: which lump, direction from its centre (degrees round from the face toward +X, degrees up), length.
HORNS = (('ring', 11, 36, 2.6), ('ring', -58, 30, 2.5), ('ring', 72, 33, 2.4), ('ring', 116, -6, 2.6), ('ring', -110, -8, 2.6),
         ('second', -24, 54, 2.5), ('second', 84, 36, 2.4), ('second', -104, 30, 2.4), ('second', 158, 0, 2.4))
# Along a horn from inside the shell to its blunt end: share of the length, radius.
HORN_LINE = ((-.25, 1.38), (.0, 1.38), (.12, 1.26), (.17, 1.17), (.26, 1.2), (.36, 1.06), (.41, .98), (.49, 1.), (.60, .86),
             (.84, .66), (.96, .47), (1., .22))
HORN_SIDES = 12

# ---- colour: x, y, width, height of each painted sheet, below the shared cells ----------------------------------------------
RING_SHEET = (0, 128, 248, 72)
SECOND_SHEET = (256, 128, 168, 56)
TIP_SHEET = (432, 128, 64, 20)
HORN_SHEET = (432, 152, 48, 24)
INSIDE_SHEET = (432, 180, 16, 16)
TONES = ((112, 125, 94), (142, 154, 116), (174, 183, 138), (206, 212, 168), (223, 226, 190), (243, 246, 222))


def add(a, b, k=1.): return [x+k*y for x, y in zip(a, b)]
def dot(a, b): return sum(x*y for x, y in zip(a, b))
def cross(a, b): return [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]]
def unit(a):
    n = math.sqrt(dot(a, a))
    return [x/n for x in a]


def reach(lump, d):
    """How far the lump goes from its centre in direction d."""
    _, (x, up, down, front, back), p = lump
    size = (x, up if d[1] > 0 else down, back if d[2] > 0 else front)
    return sum((abs(c)/s)**p for c, s in zip(d, size))**(-1/p)


def depth(lump, point):
    """Below 1 inside the lump."""
    d = add(point, lump[0], -1)
    n = math.sqrt(dot(d, d))
    return n/reach(lump, unit(d)) if n > 1e-6 else 0.


def heading(around, up=0.):
    a, b = math.radians(around), math.radians(up)
    return [math.sin(a)*math.cos(b), math.sin(b), -math.cos(a)*math.cos(b)]


def slerp(a, b, q):
    angle = math.acos(max(-1, min(1, dot(a, b))))
    s = math.sin(angle)
    return unit([math.sin((1-q)*angle)/s*x+math.sin(q*angle)/s*y for x, y in zip(a, b)])


def edge_height(around):
    a = abs((around+180) % 360-180)
    for (x0, y0), (x1, y1) in zip(EDGE, EDGE[1:]):
        if a <= x1:
            q = (a-x0)/(x1-x0)
            return y0+(y1-y0)*(.5-.5*math.cos(math.pi*q) if x0 in (0, 145) else q)
    return EDGE[-1][1]


def edge_soft(around):
    """The edge heights without corners."""
    return sum(edge_height(around+k*4)*w for k, w in ((-2, .1), (-1, .22), (0, .36), (1, .22), (2, .1)))


def edge_direction(around, lump):
    lo, hi = -88., 60.
    height = edge_soft(around)
    for _ in range(44):
        mid = (lo+hi)/2
        d = heading(around, mid)
        if lump[0][1]+d[1]*reach(lump, d) < height: lo = mid
        else: hi = mid
    return heading(around, lo)


@lru_cache(None)
def ring_line(column, columns, rows):
    """One line of the big ring from its inner edge over the roll and the outside to the pole."""
    around = 360*column/columns
    pole = unit(POLE)
    start = edge_direction(around, RING)
    inner = add(CENTRE, edge_direction(around, INSIDE), reach(INSIDE, edge_direction(around, INSIDE)))
    fine = [add(CENTRE, d, reach(RING, d)) for d in (slerp(start, pole, i/240) for i in range(240))]+[add(CENTRE, pole, reach(RING, pole))]
    walked = [0.]
    for a, b in zip(fine, fine[1:]): walked.append(walked[-1]+math.dist(a, b))
    def at(s):
        i = next(k for k in range(1, len(walked)) if walked[k] >= s-1e-9)
        q = (s-walked[i-1])/(walked[i]-walked[i-1])
        return add(fine[i-1], add(fine[i], fine[i-1], -1), q)
    # A quarter ellipse from the inner edge round to the outside, then even steps.
    shoulder = at(ROLL)
    out = add(shoulder, inner, -1)
    down = add(fine[0], shoulder, -1)
    roll = []
    turns = 5
    for i in range(turns):
        a = math.pi/2*i/turns
        roll.append(add(add(inner, out, math.sin(a)), down, .5*math.sin(2*a)))
    rest = rows-turns
    return roll+[at(ROLL+(walked[-1]-ROLL)*i/rest) for i in range(rest+1)]


def lump_grid(lump, axis, columns, rows, low):
    """Rings round `axis` from `low` degrees below its waist to its end."""
    axis = unit(axis)
    side = unit(cross([0, 0, 1], axis)); front = cross(side, axis)
    grid = []
    for j in range(rows+1):
        b = math.radians(low+(90-low)*j/rows)
        row = []
        for i in range(columns+1):
            a = TURN*i/columns
            d = unit(add([math.cos(b)*(math.sin(a)*s+math.cos(a)*f) for s, f in zip(side, front)], axis, math.sin(b)))
            row.append(add(lump[0], d, reach(lump, d)))
        grid.append(row)
    return grid


def grids():
    ring = [[ring_line(i % AROUND, AROUND, UP)[j] for i in range(AROUND+1)] for j in range(UP+1)]
    second = lump_grid(SECOND, (.10, .78, .62), AROUND_2, UP_2, -58)
    tip = lump_grid(TIP, (.12, .80, .60), AROUND_3, UP_3, -40)
    return ring, second, tip


# ---- meshes ---------------------------------------------------------------------------------------------------------------
def texel(sheet, column, columns, row, rows):
    x, y, w, h = sheet
    return [x+.5+(w-1)*column/columns, y+h-.5-(h-1)*row/rows]


def mesh(name, points, faces, uvs):
    return {'name': name, 'type': 'mesh', 'origin': [0, 0, 0], 'rotation': [0, 0, 0],
            'uuid': str(uuid.uuid5(uuid.NAMESPACE_URL, 'yukkuri-library/marisa_tsumuri/'+name)), 'bone': 'shell',
            'vertices': {str(i): [round(v, 5) for v in p] for i, p in enumerate(points)},
            'faces': {str(i): {'vertices': [str(k) for k in f], 'uv': {str(k): [round(v, 4) for v in t] for k, t in zip(f, uv)},
                               'texture': 0} for i, (f, uv) in enumerate(zip(faces, uvs))}}


def surface(name, grid, sheet, keep=lambda points: True, inward=False, origin=None):
    """Two triangles a face, seen from outside (or from inside), without the faces `keep` leaves out. The game bites holes face by
    face (HatDamageGeometry), so both triangles of a face stand together and single ones, at the ends, come last."""
    rows, columns = len(grid)-1, len(grid[0])-1
    points = [p for row in grid for p in row]
    whole, single = [], []
    n = columns+1
    for j in range(rows):
        for i in range(columns):
            corners = [(j, i), (j, i+1), (j+1, i+1), (j+1, i)]
            if not any(keep([grid[a][b]]) for a, b in corners): continue
            pair = []
            for pick in ((0, 1, 2), (0, 2, 3)):
                f = [corners[k] for k in pick]
                p = [grid[a][b] for a, b in f]
                area = cross(add(p[1], p[0], -1), add(p[2], p[0], -1))
                if dot(area, area) < 1e-9: continue
                middle = [sum(q[k] for q in p)/3 for k in range(3)]
                if (dot(area, add(middle, origin, -1)) < 0) != inward: f = f[::-1]
                pair.append(f)
            (whole if len(pair) == 2 else single).extend(pair)
    order = whole+single
    faces = [[a*n+b for a, b in f] for f in order]
    uvs = [[texel(sheet, b, columns, a, rows) for a, b in f] for f in order]
    used = sorted({k for f in faces for k in f}); new = {k: i for i, k in enumerate(used)}
    return mesh(name, [points[k] for k in used], [[new[k] for k in f] for f in faces], uvs)


def horn(index, spec):
    owner, around, up, length = spec
    lump = {'ring': RING, 'second': SECOND}[owner]
    d = heading(around, up)
    foot = add(lump[0], d, reach(lump, d))
    # Straight off the surface, turned a little upward as the drawn ones are.
    e = 1e-3
    grow = [(depth(lump, add(foot, [e*(k == i) for k in range(3)]))-depth(lump, add(foot, [-e*(k == i) for k in range(3)])))/(2*e) for i in range(3)]
    axis = unit(add(unit(grow), [0, .22, 0]))
    side = unit(cross(axis, [0, 1, 0] if abs(axis[1]) < .9 else [0, 0, 1])); other = cross(axis, side)
    grid = [[add(add(add(foot, axis, along*length), side, r*math.cos(TURN*i/HORN_SIDES)), other, r*math.sin(TURN*i/HORN_SIDES))
             for i in range(HORN_SIDES+1)] for along, r in HORN_LINE]
    end = add(foot, axis, length*1.02)
    grid.append([end]*(HORN_SIDES+1))
    return surface(f'shell_horn_{index}', grid, HORN_SHEET, origin=add(foot, axis, length*.35))


def elements():
    ring, second, tip = grids()
    hidden = lambda lump, by=.965: (lambda p: any(depth(lump, q) > by for q in p))
    out = [surface('shell_ring', ring, RING_SHEET, keep=hidden(SECOND, .93), origin=CENTRE)]
    out.append(surface('shell_second', second, SECOND_SHEET, keep=lambda p: hidden(RING, .95)(p) and hidden(TIP, .92)(p), origin=SECOND[0]))
    out.append(surface('shell_tip', tip, TIP_SHEET, keep=hidden(SECOND, .93), origin=TIP[0]))
    # The inside begins on the same points as the rolled edge.
    pole = unit(POLE)
    rows, columns = 9, AROUND
    starts = [edge_direction(360*i/columns, INSIDE) for i in range(columns)]
    grid = [[add(CENTRE, d, reach(INSIDE, d)) for d in (slerp(starts[i % columns], pole, j/rows) for i in range(columns+1))] for j in range(rows+1)]
    out.append(surface('shell_inside', grid, INSIDE_SHEET, inward=True, origin=CENTRE))
    out += [horn(i, spec) for i, spec in enumerate(HORNS)]
    return out


# ---- pixels ---------------------------------------------------------------------------------------------------------------
def noise(*k):
    v = math.sin(sum(a*b for a, b in zip(k, (12.9898, 78.233, 37.719))))*43758.5453
    return v-math.floor(v)


def between(grid, u, v):
    """Point and outward normal of a surface at shares u around and v up."""
    rows, columns = len(grid)-1, len(grid[0])-1
    def at(u, v):
        x, y = (u % 1.)*columns, max(0., min(1., v))*rows
        i, j = min(int(x), columns-1), min(int(y), rows-1)
        x -= i; y -= j
        return [(a*(1-x)+b*x)*(1-y)+(c*(1-x)+d*x)*y for a, b, c, d in zip(grid[j][i], grid[j][i+1], grid[j+1][i], grid[j+1][i+1])]
    p = at(u, v)
    n = cross(add(at(u+.012, v), at(u-.012, v), -1), add(at(u, min(1, v+.02)), at(u, max(0, v-.02)), -1))
    return p, unit(n) if dot(n, n) > 1e-12 else [0, 1, 0]


LIGHT = unit([-.15, .93, -.33])


@lru_cache(None)
def sheet():
    """The shell's pixels over the whole atlas: broad soft bands of one green, light on the crest, dark in the seams."""
    from PIL import Image
    image = Image.new('RGBA', (ATLAS, ATLAS))
    pixels = image.load()
    ring, second, tip = grids()

    def put(x, y, tone, seed):
        low = max(0, min(len(TONES)-1, int(math.floor(tone)))); high = min(len(TONES)-1, low+1)
        q = tone-low
        q = 0. if q < .34 else 1. if q > .66 else .5    # few flat steps, no gradient
        grain = int(noise(x, y, seed)*4)-1
        pixels[x, y] = (*[max(0, min(255, round(a+(b-a)*q)+grain)) for a, b in zip(TONES[low], TONES[high])], 255)

    def paint(grid, box, origin, neighbours, dashes, seed):
        x0, y0, w, h = box
        for y in range(h):
            v = 1-y/(h-1)
            for x in range(w):
                u = x/(w-1)
                p, n = between(grid, u, v)
                if dot(n, add(p, origin, -1)) < 0: n = [-c for c in n]
                tone = 2.95+.8*dot(n, LIGHT)
                if n[1] < -.2: tone -= .5*min(1, -n[1])
                # Dark where the next ring presses in.
                for lump in neighbours:
                    near = depth(lump, p)-1
                    if near < .02: tone = min(tone, 1.)
                    elif near < .07: tone = min(tone, 2.)
                    elif near < .13: tone = min(tone, 2.5)
                if dashes:
                    # The light band of the drawings: a broken row of soft white dabs along the crest.
                    row = (v-dashes[0])*h
                    cell = u*dashes[1]; k = math.floor(cell); f = cell-k
                    if abs(row) < 4.2 and dot(n, LIGHT) > .1: tone = max(tone, 4.)
                    half = (.16+.30*noise(k, seed, 1))*w/dashes[1]; lift = (noise(k, seed, 2)-.5)*2.
                    across = abs((f-.5)*w/dashes[1])
                    if noise(k, seed, 3) > .22 and dot(n, LIGHT) > .2 and abs(row-lift) < 1.5 and across+.9*max(0, abs(row-lift)-.5) < half:
                        tone = 5
                put(x0+x, y0+y, tone, seed)

    def lit(v):
        p, n = between(ring, 0, v)
        return abs(dot(n, LIGHT))
    crest = max((k/80 for k in range(20, 60)), key=lit)-.03
    paint(ring, RING_SHEET, CENTRE, (SECOND,), (crest, 40), 1)
    paint(second, SECOND_SHEET, SECOND[0], (RING, TIP), (.62, 26), 2)
    paint(tip, TIP_SHEET, TIP[0], (SECOND,), (.7, 9), 3)
    x0, y0, w, h = HORN_SHEET
    shades = [2., 2., 2.5, 2., 3., 3., 2.5, 3., 3.5, 3.5, 4., 4., 4.]
    for y in range(h):
        line = (1-y/(h-1))*len(HORN_LINE)
        tone = shades[min(len(shades)-1, int(round(line)))]
        for x in range(w): put(x0+x, y0+y, tone, 4)
    x0, y0, w, h = INSIDE_SHEET
    for y in range(h):
        for x in range(w): put(x0+x, y0+y, .35, 5)
    return image


def repaint(atlas):
    if atlas.size != (ATLAS, ATLAS): return atlas
    result = atlas.copy()
    result.alpha_composite(sheet())
    return result


def main():
    parts = elements()
    (HERE/'shell.json').write_text(json.dumps({'id': 'marisa_tsumuri.shell', 'status': 'pending_confirmation', 'elements': parts},
                                              ensure_ascii=False, separators=(',', ':')), encoding='utf-8', newline='\n')
    points = [p for e in parts for p in e['vertices'].values()]
    print(len(parts), 'parts', sum(len(e['faces']) for e in parts), 'triangles',
          'low', [round(min(p[k] for p in points), 2) for k in range(3)], 'high', [round(max(p[k] for p in points), 2) for k in range(3)])


if __name__ == '__main__':
    main()
