"""Kotatsu Marisa: the hat becomes a broad table board on a heater frame, over a padded quilt draped to the ground.

The quilt is authored as the sheet it is: s runs along half the table's edge from the middle of the front to the middle of the
back, y is the height. The hem is a line on that sheet, and everything that follows the hem (its cream roll, the woven flower
band) is laid at a distance from it, so it is as broad where the cloth slants up beside the braid as where it lies on the ground.
"""
import math

import kit
import marisa

PALETTE, TONE, FRINGE_TONES = marisa.PALETTE, marisa.TONE, marisa.FRINGE_TONES
fringe, side_hair, back_hair = marisa.fringe, marisa.side_hair, marisa.back_hair
BOARD, FRAME, SEAT, LINING = 'hat_taper_1', 'hat_taper_2', 'hat_base', 'hat_tip_end'  # YukkuriModel lights FRAME and LINING
KEPT = BOARD, FRAME, SEAT, LINING, 'brim_center', 'brim_front'  # brim_front is the patch behind the badge

# The table's edge that the cloth hangs from: half width, front, back, corner radius.
WIDE, FRONT, BACK, ROUND = 9.2, -7.27, 8.3, 1.0
TOP = 10.95
SIDE = math.pi/2*ROUND
HALF = 2*(WIDE-ROUND)+2*SIDE+BACK-FRONT-2*ROUND
# The hem on the sheet (s, y, radius of the turn): over her face, along the raised braid, down behind it and round the back.
HEM = (0, 7.66, 0), (5.2, 7.46, 4), (8.7, 7.14, 2), (10.4, 7.5, 1.5), (14.05, 7.5, 1.15), (15.75, .3, 2.6), (HALF, .3, 0)
BAND, ROLL = 2.1, .5      # how far the flower band and the cream roll reach in from the hem
TILE = 3.6                # length of cloth one 16 px tile of the band covers
FIELD = 1.6               # lowest height the texture of the red field reaches


def smooth(a, b, x):
    t = max(0, min(1, (x-a)/(b-a)))
    return t*t*(3-2*t)


def edge(s):
    """Point and outward direction of the table's edge at s."""
    side = 1 if s >= 0 else -1
    s = abs(s)
    straight, deep = WIDE-ROUND, BACK-FRONT-2*ROUND
    if s <= straight:
        x, z, nx, nz = s, FRONT, 0, -1
    elif s <= straight+SIDE:
        a = (s-straight)/ROUND
        nx, nz = math.sin(a), -math.cos(a)
        x, z = straight+ROUND*nx, FRONT+ROUND+ROUND*nz
    elif s <= straight+SIDE+deep:
        x, z, nx, nz = WIDE, FRONT+ROUND+s-straight-SIDE, 1, 0
    elif s <= straight+2*SIDE+deep:
        a = (s-straight-SIDE-deep)/ROUND
        nx, nz = math.cos(a), math.sin(a)
        x, z = straight+ROUND*nx, BACK-ROUND+ROUND*nz
    else:
        x, z, nx, nz = HALF-s, BACK, 0, 1
    return side*x, z, side*nx, nz


def fold(s, y):
    """-1 in the valley of a fold, 1 on its ridge; the folds run out under the table and lie flat over her face."""
    s = abs(s)
    return math.cos(2*math.pi*(HALF-s)/TILE)*(max(0, TOP-y)/TOP)**.8*smooth(8, 16, s)


def cloth(s, y, depth=0):
    """A point of the hanging quilt, depth units below its face: it falls outwards, most at the corners behind her."""
    x, z, nx, nz = edge(s)
    a = abs(s)
    down = max(0, (TOP-y)/TOP)
    front = 1-smooth(7.5, 10, a)  # there it hangs straight behind the badge and only the lip comes forward
    out = front*5*down**2.2+(1-front)*(.6+.3*math.exp(-((a-(HALF-WIDE+.4))/2.2)**2))*down**1.15+.15*fold(s, y)-depth
    return x+nx*out, y, z+nz*out


def hem():
    """Dense points of the hem on the sheet with the direction into the cloth, its corners rounded."""
    pts = []
    for i, (s, y, r) in enumerate(HEM):
        if not r:
            pts.append((s, y))
            continue
        (a, b), (c, d) = HEM[i-1][:2], HEM[i+1][:2]
        u, v = (a-s, b-y), (c-s, d-y)
        lu, lv = math.hypot(*u), math.hypot(*v)
        u, v = [k/lu for k in u], [k/lv for k in v]
        half = math.acos(max(-1, min(1, u[0]*v[0]+u[1]*v[1])))/2
        cut = r/math.tan(half)
        assert cut < min(lu, lv), (s, y, cut)
        mid = [u[k]+v[k] for k in (0, 1)]
        long = math.hypot(*mid)
        centre = [q+k/long*r/math.sin(half) for q, k in zip((s, y), mid)]
        first, last = [(q[0]*cut+s, q[1]*cut+y) for q in (u, v)]
        a0, a1 = [math.atan2(p[1]-centre[1], p[0]-centre[0]) for p in (first, last)]
        turn = (a1-a0+math.pi)%(2*math.pi)-math.pi
        n = max(2, int(abs(turn)*24))
        pts += [(centre[0]+r*math.cos(a0+turn*k/n), centre[1]+r*math.sin(a0+turn*k/n)) for k in range(n+1)]
    dense = []
    for p, q in zip(pts, pts[1:]):
        n = max(1, int(math.dist(p, q)/.04))
        dense += [(p[0]+(q[0]-p[0])*k/n, p[1]+(q[1]-p[1])*k/n) for k in range(n)]
    dense.append(pts[-1])
    out = []
    for i, p in enumerate(dense):
        a, b = dense[max(0, i-1)], dense[min(len(dense)-1, i+1)]
        length = math.dist(a, b)
        out.append((p, (0, 1) if i in (0, len(dense)-1) else (-(b[1]-a[1])/length, (b[0]-a[0])/length)))
    return out


def columns():
    """The hem cut into equal steps along the middle of the band: (hem point, direction into the cloth, s at the table's edge)."""
    line = hem()
    middle = [(p[0]+n[0]*(BAND+ROLL)/2, p[1]+n[1]*(BAND+ROLL)/2) for p, n in line]
    run = [0]
    for a, b in zip(middle, middle[1:]):
        run.append(run[-1]+math.dist(a, b))
    count = 4*round(run[-1]/TILE)
    out, i = [], 0
    for k in range(count+1):
        want = run[-1]*k/count
        while i < len(run)-2 and run[i+1] < want:
            i += 1
        t = (want-run[i])/(run[i+1]-run[i])
        (p, n), (q, m) = line[i], line[i+1]
        d = [n[j]+(m[j]-n[j])*t for j in (0, 1)]
        long = math.hypot(*d)
        out.append((tuple(p[j]+(q[j]-p[j])*t for j in (0, 1)), tuple(c/long for c in d)))
    # Where the hem climbs, many columns stand over a short piece of the table's edge: give each a little of it.
    inner = [p[0]+n[0]*BAND for p, n in out]
    steps = [max(.42, b-a) for a, b in zip(inner, inner[1:])]
    spare = (sum(steps)-HALF)/sum(w-.42 for w in steps)
    top = [0]
    for w in steps:
        top.append(top[-1]+w-(w-.42)*spare)
    return [(p, n, s) for (p, n), s in zip(out, top)]


def band_paint(x, y):
    """Four-petal flowers between two gold lines, two to a tile; the band is eight square texels broad."""
    flower = '........', '...oo...', 'd.o**o.d', 'd.o**o.d', '...oo...', '........'
    y //= 2
    if y in (0, 7):
        return 226, 156, 76
    return {'.': (118, 30, 34), 'd': (176, 74, 48), 'o': (255, 233, 190), '*': (247, 176, 74)}[flower[y-1][x%8]]


def field_paint(x, y):
    """The red field: a broad woven check, light on the ridges of the folds, dark in the valleys and under the board."""
    s, up = (x+.5)/128*HALF, TOP-(y+.5)/32*(TOP-FIELD)
    a, b = int((HALF-s)//.52)%8, int((TOP-up)//.52)%8
    level = (16 if a < 2 else 0)+(16 if b in (4, 5) else 0)-(13 if a == 5 or b == 1 else 0)
    light = 1+.13*fold(s, up)-.20*max(0, 1-(TOP-up)/.9)
    return [c*light+level*k for c, k in zip((190, 52, 46), (1, .8, .7))]


def wood_paint(x, y):
    """The table top: a lighter frame round long planks with broken grain."""
    rim = min(x, y, 47-x, 31-y)
    if rim < 3:
        return [c+(14, -4, -22)[rim] for c in (139, 82, 46)]
    plank, across = divmod(y-3, 5)
    if across == 4 and y < 28:
        return 88, 48, 29
    # Long broken streaks along the planks, every plank with its own.
    run = (x+plank*19)//(7+(across*3+plank)%4)
    level = (9, -3, 4, -10, 0, 6, -6)[(run*3+across*2+plank*5)%7]
    return [c+level+plank%2*6 for c in (120, 67, 38)]


def rail_paint(x, y):
    return [c+(26 if y < 3 else -10 if y > 11 else 6 if (x*3+y)%7 == 0 else 0) for c in (124, 72, 41)]


def warm_paint(x, y):
    """Four tiles, each lit one right of the one it is laid over: the lining as cloth and aglow, the heater cold and burning."""
    lumps = 'aabbcaab', 'abbbcabb', 'cbccbbac', 'aacbbbca', 'bacabbab', 'bbcaacbb', 'cabbbcca', 'abbacbab'
    tile, x = divmod(x, 16)
    tone = 'abc'.index(lumps[y//2][(x//2+x//8*3)%8])
    if tile == 0:
        return [c+(6 if (x+y)%4 < 2 else -4) for c in (150, 92, 66)]
    if tile > 1 and x%8 == 7:
        return ((43, 32, 29), (40, 22, 12))[tile-2]
    return (((255, 226, 150), (255, 188, 92), (226, 132, 48)), ((104, 84, 74), (88, 69, 61), (66, 50, 45)),
            ((255, 246, 190), (255, 206, 104), (222, 132, 44)))[tile-1][tone]


def texel(at, x, y):
    """UV of a point x, y texels from the corner of a swatch."""
    return (at[0]+x)/256, (192+at[1]+y)/256


def flat(cell):
    return texel(cell, 0, 0)


def quad(points, uv):
    a, b, c, d = [(*p, *t) for p, t in zip(points, uv)]
    return [a, b, c], [a, c, d]


def quilt(h, warm):
    """The closed shell of the quilt: its outside, and the lining with the turned-in top."""
    field, band = h.area(8, 2, field_paint), h.swatch(kit.weave(band_paint))

    def dyed(s, y):
        return texel(field, max(.5, min(127.5, s/HALF*128)), max(.5, min(31.5, (TOP-y)/(TOP-FIELD)*32)))
    # The patch behind the badge keeps its triangles and takes the cloth it lies on.
    patch = [(*p[:3], *dyed(abs(p[0]), p[1])) for p in h.rows('brim_front')]
    h.parts['brim_front'] = [patch[i:i+3] for i in range(0, len(patch), 3)]
    cream, shade = flat(h.cell('f6ecd6')), flat(h.cell('d8c6a6'))
    half = columns()
    count = len(half)-1
    around = [(k, 1) for k in range(count)]+[(count-k, -1) for k in range(count)]  # the left half mirrors the right one
    rows = []
    for k, side in around:
        (s, y), (ds, dy), top = half[k]
        thick = .30+.12*smooth(15, 17, s)
        inner = s+ds*BAND, y+dy*BAND
        rise = [(inner[0]+(top-inner[0])*t, inner[1]+(TOP-inner[1])*t) for t in (0, .34, .67, 1)]

        def at(point, depth):
            return cloth(side*point[0], point[1], depth)

        def sheet(d):
            return s+ds*d, y+dy*d
        rows.append(([at(sheet(.16), thick), at(sheet(0), thick*.45), at(sheet(.06), -.12), at(sheet(ROLL-.06), -.14), at(sheet(ROLL), .02)]
                     + [at(p, 0) for p in rise]
                     + [at((top, TOP+.1), thick), at(((inner[0]+top)/2, (inner[1]+TOP)/2), thick), at(inner, thick)], rise))
    outside, lining = [], []
    for i, (k, side) in enumerate(around):
        (a, up), (b, along) = rows[i], rows[(i+1)%len(rows)]
        step = k%4 if side > 0 else (k-1)%4
        ends = [.5+15*c/4 for c in ((step, step+1) if side > 0 else (step+1, step))]

        def tiled(swatch):
            return [texel(swatch, x, y) for x, y in ((ends[0], 15.5), (ends[0], .5), (ends[1], .5), (ends[1], 15.5))]

        def printed(j):
            return [dyed(*p) for p in (up[j], up[j+1], along[j+1], along[j])]
        for j in range(12):
            uv = [shade]*4 if j == 0 else [cream]*4 if j < 4 else tiled(band) if j == 4 else printed(j-5) if j < 8 else tiled(warm)
            m = (j+1)%12
            (outside if j < 8 else lining).extend(quad((a[j], a[m], b[m], b[j]), uv))
    return outside, lining


def slab(size, heights, cells, side_uv, top_uv, under_uv, cut):
    """A flat block with cut corners: size is (half width, front, back), heights the (y, inset) of its rings from the bottom up."""
    wide, front, back = size
    xs = [-wide, *[-wide+cut+2*(wide-cut)*k/cells[0] for k in range(cells[0]+1)], wide]
    zs = [front, *[front+cut+(back-front-2*cut)*k/cells[1] for k in range(cells[1]+1)], back]
    X, Z, mid = len(xs)-1, len(zs)-1, (front+back)/2
    rim = [(i, 0) for i in range(1, X)]+[(X, j) for j in range(1, Z)]+[(i, Z) for i in range(X-1, 0, -1)]+[(0, j) for j in range(Z-1, 0, -1)]

    def at(i, j, ring):
        y, inset = ring
        return xs[i]*(1-inset/wide), y, mid+(zs[j]-mid)*(1-inset/(back-mid))
    faces, corners = [], []
    for r, (low, high) in enumerate(zip(heights, heights[1:])):
        for k, a in enumerate(rim):
            b = rim[(k+1)%len(rim)]
            faces += quad((at(*a, low), at(*a, high), at(*b, high), at(*b, low)), side_uv(r, k))
    for ring, uv, turn in ((heights[-1], top_uv, 1), (heights[0], under_uv, -1)):
        for i in range(X):
            for j in range(Z):
                p = [c for c in ((i, j), (i, j+1), (i+1, j+1), (i+1, j)) if c[0] not in (0, X) or c[1] not in (0, Z)][::turn]
                spots, uvs = [at(*c, ring) for c in p], [uv(xs[c[0]]/wide, (zs[c[1]]-mid)/(back-mid)) for c in p]
                if len(p) == 4:
                    faces += quad(spots, uvs)
                else:
                    corners.append([(*q, *t) for q, t in zip(spots, uvs)])
    return faces+corners


def table(h, lamp):
    top, rail = h.area(3, 2, wood_paint), h.swatch(kit.weave(rail_paint))

    def plain(cell):
        return lambda *_: flat(cell)

    def strip(at, levels):
        return lambda r, k: [texel(at, 8*(k%2)+x, levels[r+up]) for x, up in ((.5, 0), (.5, 1), (7.5, 1), (7.5, 0))]
    dark, red = plain(h.cell('4a2a1b')), plain(h.cell('8e2622'))
    h.parts[BOARD] = slab((9.62, -7.62, 8.66), ((11.70, .16), (11.84, 0), (12.30, 0), (12.42, .16)), (10, 8), strip(rail, (15.5, 12, 2.5, .5)),
                          lambda x, z: texel(top, 24+23.4*x, 16+15.4*z), dark, .55)
    h.parts[FRAME] = slab((9.22, -7.24, 8.28), ((10.94, 0), (11.76, 0)), (10, 8), strip(lamp, (13.5, .5)), dark, dark, .75)
    h.parts[SEAT] = slab((9.0, -7.02, 8.08), ((10.62, .5), (10.98, 0)), (4, 4), lambda r, k: [red()]*4, red, red, .8)


def cut(h):
    marisa.cut(h)
    left, top = h.area(4, 1, warm_paint)
    slots = [n for n in h.slots('brim_', 'bow_', 'hat_') if n not in KEPT]
    h.rigid.update((*slots, BOARD, FRAME, SEAT, LINING, 'brim_front'))
    table(h, (left+32, top))
    h.parts['quilt'], h.parts[LINING] = quilt(h, (left, top))
    h.split('quilt', slots)


def headwear(h, name, rows):
    return rows if name in KEPT else marisa.headwear(h, name, rows)


def fabric(h, name, base):
    return ((190, 52, 46), 'plain') if name in KEPT else marisa.fabric(h, name, base)


kit.SWATCHES['plain'] = lambda base, x, y: base
