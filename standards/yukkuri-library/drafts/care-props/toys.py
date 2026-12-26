"""The shop toys as round props after their inventory icons: yarn ball, glass marble (two styles, MARBLE_STYLE ships), Reimu and Marisa dolls.

Round things are modelled round: smooth ellipsoids, rings and strands (shapes.py) whose painted regions are laid out by
where a mark sits on the ball (sphere_paint), at about two to three texels per unit so faces and strands read at play
distance. Colours are the icons' own ramps (item-icons/draw.py). A dropped toy is drawn at its real size standing on its
bottom (client/HouseScrapRenderer); the round ones (yarn ball, glass marble) spin about their centre by the ground distance
they travel, the dolls stay upright on a small flat base and face -z. Each is centred on x = z = 0 and reads from every side. Their atlases are square.

Units are 1/16 block, +y up. Nothing here copies Minecraft pixels.
"""
import importlib.util, math, sys
from pathlib import Path
from shapes import Build, ellipsoid, tube, sphere_paint, turn, canvas, put, stamp, rgb

DRAW = Path(__file__).resolve().parent.parent / 'item-icons/draw.py'
if 'item_icon_ramps' not in sys.modules:
    _spec = importlib.util.spec_from_file_location('item_icon_ramps', DRAW)
    sys.modules['item_icon_ramps'] = _module = importlib.util.module_from_spec(_spec)
    _spec.loader.exec_module(_module)
draw = sys.modules['item_icon_ramps']
ROSE, MARBLE, AMBER, PAPER = draw.ROSE, draw.MARBLE, draw.AMBER, draw.PAPER
SKIN, HAIR, BLOND, INK, BERRY, RED = draw.SKIN, draw.HAIR, draw.BLOND, draw.INK, draw.BERRY, draw.RED
LIGHT = (.45, .7, -.55)          # the icons' light, from the top left of the front (+x is the viewer's left)


def _unit(v):
    n = math.sqrt(sum(c * c for c in v))
    return tuple(c / n for c in v)


def _dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def lit(d):
    """-1 .. 1: how far a direction faces the icons' light."""
    return _dot(d, _unit(LIGHT))


def strip(w, h, painter):
    """A tube region: painter(u, v) -> colour per texel (u round the strand, v along it)."""
    img = canvas(w, h)
    for v in range(h):
        for u in range(w):
            put(img, u, v, painter(u, v), False)
    return img


def ring(centre, radius, axis_turn, offset, lift=0.0, segs=20):
    """Points of a circle on a ball: the latitude `offset` along the axis turned by axis_turn, `lift` above the surface."""
    axis = [axis_turn[i][1] for i in range(3)]
    e1 = [axis_turn[i][0] for i in range(3)]
    e2 = [axis_turn[i][2] for i in range(3)]
    r = math.sqrt(radius ** 2 - offset ** 2) + lift
    c = [centre[i] + axis[i] * offset for i in range(3)]
    return [[c[i] + r * (math.cos(t) * e1[i] + math.sin(t) * e2[i]) for i in range(3)]
            for t in (2 * math.pi * k / segs for k in range(segs))]


# ---- balls that roll --------------------------------------------------------------------------------------------------
# Both turn about their centre as they roll, so neither has a flat side, and their bounds stay centred on the ball.
YARN_R = 3.33                        # over the topmost strands
YARN_WINDS = (                       # turns of yarn in the order they were wound: axis, how far off the middle, tone
    (turn(80, 0, 50), -.4, 1.5), (turn(-20, 0, 85), .8, 1.5), (turn(-60, 0, 40), .5, 2.0), (turn(30, 0, 100), -.9, 2.0),
    (turn(120, 0, 62), .7, 2.5), (turn(10, 0, 68), -.7, 2.5), (turn(-30, 0, 14), .5, 3.0))
STRANDS, STRAND_W, LAYER, RIDGE = 4, .8, .12, .13


def step(ramp, value):
    """A ramp colour, half way to the next one where value ends in .5."""
    value = max(0.0, min(len(ramp) - 1.0, round(value * 2) / 2))
    a, b = rgb(ramp[int(value)]), rgb(ramp[min(len(ramp) - 1, int(value) + 1)])
    return tuple(round(p + (q - p) * (value - int(value))) for p, q in zip(a, b))


def _quad(b, part, pts, normals, uvs):
    for tri in ((0, 1, 2), (0, 2, 3)):
        b.p.tri(part, [pts[k] for k in tri], [normals[k] for k in tri], None, uvs=[uvs[k] for k in tri])


def _strand(b, part, axes, offset, r, width, height, key, img, arc=(0, 2 * math.pi), segs=20, tuck=(0, 0)):
    """One strand of yarn along a circle on the ball, a ridge `height` high; the twist of its two plies is painted.
    `tuck` sinks its two edges, where no other strand lies beside it."""
    ox, oy = b.region(key, img, wrap=True)
    w, h = img.size
    e1, axis, e2 = ([axes[i][k] for i in range(3)] for k in range(3))

    def ring_at(s, rad):
        line = []
        for k in range(segs + 1):
            t = arc[0] + (arc[1] - arc[0]) * k / segs
            out = [math.cos(t) * e1[i] + math.sin(t) * e2[i] for i in range(3)]
            q = math.sqrt(max(.01, rad * rad - s * s))
            line.append((out, [axis[i] * s + out[i] * q + (0, YARN_R, 0)[i] for i in range(3)]))
        return line
    low, crest, high = ring_at(offset - width / 2, r - tuck[0]), ring_at(offset, r + height), ring_at(offset + width / 2, r - tuck[1])
    for k in range(segs):
        u0, u1 = ox + w * k / segs, ox + w * (k + 1) / segs
        for side, sign, v0, v1 in ((low, -1, 0, h / 2), (high, 1, h, h / 2)):
            n = [_unit([row[k + d][0][i] * lean + axis[i] * sign * (1.05 - lean) for i in range(3)])
                 for row, d, lean in ((side, 0, .55), (side, 1, .55), (crest, 1, .95), (crest, 0, .95))]
            _quad(b, part, [side[k][1], side[k + 1][1], crest[k + 1][1], crest[k][1]], n,
                  [(u0, oy + v0), (u1, oy + v0), (u1, oy + v1), (u0, oy + v1)])


def yarn_ball():
    """A ball of rose yarn (6.6 across): seven turns of four strands wound over one another, every strand a ridge with its plies
    twisted, and the loose end laid over the last turn, thinning out at its tip."""
    b = Build('yarn_ball', square=True)
    core = sphere_paint(24, 12, lambda d: step(ROSE, 1 if int((d[1] + 1) * 7) % 2 else .5))
    ellipsoid(b, b.part('wound_core'), (0, YARN_R, 0), (2.48, 2.48, 2.48), 'core', core, segs=14, rows=7)
    winds = b.part('wrap_bands')

    def plies(tone, length=40):
        return strip(length, 4, lambda u, v: step(ROSE, tone + (.5, .5, 0, 0)[(u + v) % 4] - (1 if v in (0, 3) else 0)))
    top = YARN_R - RIDGE
    for i, (axes, off, tone) in enumerate(YARN_WINDS):
        r = top - LAYER * (len(YARN_WINDS) - 1 - i)
        for k in range(STRANDS):
            _strand(b, winds, axes, off + (k - (STRANDS - 1) / 2) * STRAND_W, r, STRAND_W, RIDGE, f'ply{tone}', plies(tone),
                    tuck=(.3 if k == 0 else 0, .3 if k == STRANDS - 1 else 0))
    end, axes = b.part('loose_thread'), turn(64, 0, -38)
    for width, height, arc, segs in ((.8, RIDGE, (3.4, 5.9), 11), (.5, .1, (5.9, 6.1), 1), (.26, .06, (6.1, 6.3), 1)):   # it thins out at its tip
        _strand(b, end, axes, 1.0, top, width, height, 'loose', plies(3.5, 20), arc=arc, segs=segs, tuck=(.3, .3))
    return b.finish()


MARBLE_R = 2.15
GLINTS = [_unit(v) for v in ((.46, .68, -.56), (-.55, .50, .67))]    # one to the front, one to the back


def _glint(d):
    """The light on the glass: a window of white and its thin echo."""
    g = max(_dot(d, v) for v in GLINTS)
    if g > .96:
        return (255, 255, 255, 255)
    if .87 < g < .905:
        return (236, 248, 255, 170)
    return None


def cats_eye():
    """A clear marble: three twisted vanes of coloured glass (amber, red, milk white) hang inside a pale blue ball."""
    b = Build('glass_marble', square=True)
    centre = (0.0, MARBLE_R, 0.0)
    eye = b.part('cat_eye')
    tilt = turn(20, 18, -25)
    e1, ax, e2 = ([tilt[i][k] for i in range(3)] for k in range(3))
    rows, cols = 9, 3
    for vi, (ramp, lo, hi) in enumerate(((AMBER, 2, 4), (RED, 1.5, 3.5), (PAPER, 2.5, 4))):
        img = canvas(6, 9)
        for y in range(9):
            for x in range(6):                                       # threads of paler glass run along a vane
                put(img, x, y, step(ramp, hi if x in (1, 4) else lo + .5 if x % 2 else lo), False)
        ox, oy = b.region(f'vane{vi}', img)
        grid = []
        for s in range(rows + 1):
            t = -1 + 2 * s / rows
            line = []
            for c in range(cols + 1):
                f = c / cols
                a = 2 * math.pi * vi / 3 + 1.5 * t + .5 * f * f
                rad = [math.cos(a) * e1[i] + math.sin(a) * e2[i] for i in range(3)]
                nrm = [-math.sin(a) * e1[i] + math.cos(a) * e2[i] for i in range(3)]
                q = f * 1.55 * math.sqrt(max(0.0, 1 - t * t)) + .06
                line.append(([centre[i] + ax[i] * 1.72 * t + rad[i] * q for i in range(3)], nrm, (ox + 6 * f, oy + 9 * s / rows)))
            grid.append(line)
        for s in range(rows):
            for c in range(cols):
                q = [grid[s][c], grid[s][c + 1], grid[s + 1][c + 1], grid[s + 1][c]]
                _quad(b, eye, [p[0] for p in q], [[abs(v) if i == 1 else v for i, v in enumerate(p[1])] for p in q], [p[2] for p in q])

    def glass(d):
        spot = _glint(d)
        if spot:
            return spot
        return (120, 186, 240, 96) if abs(d[1]) > .8 else (150, 208, 250, 76) if abs(d[1]) > .45 else (176, 224, 255, 60)
    ellipsoid(b, b.part('glass_shell', translucent=True), centre, (MARBLE_R,) * 3, 'glass', sphere_paint(32, 16, glass), segs=16, rows=8)
    return b.finish()


def swirl():
    """An opaque marble: blue glass with milk-white and amber bands drawn out from pole to pole, under a clear skin."""
    b = Build('glass_marble', square=True)
    centre = (0.0, MARBLE_R, 0.0)
    axes = turn(30, 20, -35)

    def bands(d):
        x, y, z = (sum(axes[i][k] * d[i] for i in range(3)) for k in range(3))
        turns = (math.atan2(z, x) / (2 * math.pi) + .32 * y + .05 * math.sin(y * 5)) * 3 % 1
        shade = .5 if lit(d) > .5 else -.5 if lit(d) < -.5 else 0
        if turns < .20:
            return step(PAPER, 4 + shade)
        if turns < .27:
            return step(AMBER, 3 + shade)
        if turns < .42:
            return step(AMBER, 2 + shade)
        if turns < .48:
            return step(PAPER, 3 + shade)
        return step(MARBLE, (1 if turns > .93 or turns < .55 else .5) + shade)
    ellipsoid(b, b.part('cat_eye'), centre, (MARBLE_R - .22,) * 3, 'bands', sphere_paint(32, 16, bands), segs=16, rows=8, rot=None)

    def skin(d):
        return _glint(d) or (190, 226, 252, 46)
    ellipsoid(b, b.part('glass_shell', translucent=True), centre, (MARBLE_R,) * 3, 'glass', sphere_paint(32, 16, skin), segs=16, rows=8)
    return b.finish()


MARBLES = {'cats_eye': cats_eye, 'swirl': swirl}
MARBLE_STYLE = 'cats_eye'            # the one that ships


def glass_marble():
    return MARBLES[MARBLE_STYLE]()


# =====================================================================================================================
BUN = (3.6, 3.1, 3.3)                # the plush bun's radii; it stands on a flat bottom 2.6 below its centre
BUN_Y = 2.6
BUN_TOP = BUN_Y + BUN[1]


def face_painter(hair, fringe):
    """The bun's skin and hair (sx to the viewer's right, sy up, both in radii): the hair over the top, the back and down
    the sides of the face, `fringe(sx)` being how far it comes down the forehead; the skin is shaded by height only, so
    the face has no shading edge."""
    def paint(d):
        sx, sy = -d[0], d[1]
        front = d[2] < 0
        shade = 3 if lit(d) > .2 else 2 if lit(d) > -.45 else 1
        strand = (math.atan2(d[0], d[2]) * 18 / math.pi) % 1 < .18
        is_hair = (sy > .45 or (front and sy > fringe(sx)) or (not front or abs(sx) > .8) and sy > -.3
                   or front and abs(sx) > .72 and sy > -.5)
        if is_hair:
            return hair[max(0, min(len(hair) - 1, shade - (1 if strand else 0)))]
        return SKIN[3] if front and sy > -.7 else SKIN[2] if sy > -.9 else SKIN[1]
    return paint


def front_stamp(img, sx, sy, rows, legend):
    """Stamp pixel rows on a sphere_paint region centred on the front point (sx, sy), whole texels so a face stays crisp."""
    w, h = img.size
    phi = math.atan2(-sx, -math.sqrt(max(0.0, 1 - sx * sx - sy * sy))) % (2 * math.pi)
    u = phi / (2 * math.pi) * w - len(rows[0]) / 2
    v = (math.pi / 2 - math.asin(sy)) / math.pi * h - len(rows) / 2
    stamp(img, round(u), round(v), rows, legend, wrap=False)


def _bun(name, hair, fringe):
    """The plush bun with the icon's face: two dark eyes just under the middle, a blush under each and a small smile."""
    b = Build(name, square=True)
    head = b.part('bun')
    skin = sphere_paint(64, 32, face_painter(hair, fringe))
    for sx in (-.34, .34):
        front_stamp(skin, sx, -.15, ['ee', 'ee', 'ee'], {'e': INK[1]})
        front_stamp(skin, sx * 1.6, -.4, ['bb'], {'b': BERRY[3]})
    front_stamp(skin, 0.0, -.56, ['mmm'], {'m': BERRY[1]})
    ellipsoid(b, head, (0.0, BUN_Y, 0.0), BUN, 'bun', skin, segs=24, rows=12, floor=-BUN_Y)
    return b, head


def reimu_doll():
    """Reimu plush: a round bun with dark brown hair and its fringe, the big red bow standing on top in two puffy lobes
    over a white knot, and a red-and-white tube on each side lock, as on the icon."""
    b, head = _bun('reimu_doll', HAIR, lambda sx: .42 - .12 * max(0.0, math.cos(sx * 11)))

    def ribbon(d):
        if abs(d[2]) < .22 and d[1] < .55:
            return RED[1]                                         # the fold between the bow's two faces
        return RED[3] if lit(d) > .3 else RED[2] if lit(d) > -.4 else RED[1]
    bow = b.part('bow')
    for side in (1, -1):
        ellipsoid(b, bow, (side * 1.95, BUN_TOP + .55, .55), (1.75, 1.2, .7), 'lobe', sphere_paint(24, 12, ribbon), segs=14,
                  rows=7, rot=turn(0, 0, side * 22))
    ellipsoid(b, bow, (0.0, BUN_TOP + .35, .5), (.6, .62, .55), 'knot',
              sphere_paint(12, 6, lambda d: PAPER[4] if lit(d) > -.2 else PAPER[3]), segs=10, rows=5)
    cuff = strip(6, 12, lambda u, v: PAPER[4 if u < 3 else 3] if 4 <= v < 8 else RED[2 if u < 3 else 1])
    for side in (1, -1):
        x = side * 3.42
        tube(b, b.part('side_tubes'), [((x, 2.55, -.85), .45), ((x * 1.01, 1.75, -.9), .45), ((x * .99, .95, -.85), .4)],
             'cuff', cuff, segs=8)
    return b.finish()


def marisa_doll():
    """Marisa plush: a round bun with blond hair and a full fringe under the black witch hat: a wide round brim and a
    crown that tapers to a tip bent to the viewer's right, with the white band round its foot, as on the icon."""
    b, head = _bun('marisa_doll', BLOND, lambda sx: .36 - .08 * max(0.0, math.cos(sx * 13)))
    hat = b.part('hat')
    ellipsoid(b, hat, (0.0, 4.55, .15), (4.5, .3, 4.1), 'brim',
              sphere_paint(32, 8, lambda d: INK[0] if d[1] < 0 else INK[2] if lit(d) > .55 else INK[1]), segs=24, rows=4)
    crown = [((0.0, 4.5, .15), 2.75), ((0.0, 5.3, .15), 2.45), ((-.05, 6.1, .2), 2.0), ((-.25, 6.9, .25), 1.45),
             ((-.6, 7.6, .3), .95), ((-1.2, 8.2, .35), .55), ((-1.95, 8.5, .4), .2)]
    # Round the crown u = 0 faces -z and runs toward -x, so columns 10-11 face the light at the front left.
    felt = strip(12, 24, lambda u, v: (PAPER[4] if u in (9, 10, 11, 0) else PAPER[3]) if 2 <= v < 5 else
                 INK[2] if u in (10, 11) else INK[1] if u in (0, 1, 8, 9) else INK[0])
    tube(b, hat, crown, 'crown', felt, segs=16)
    return b.finish()


PROPS = {'yarn_ball': yarn_ball, 'glass_marble': glass_marble,
         'reimu_doll': reimu_doll, 'marisa_doll': marisa_doll}
