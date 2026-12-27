"""Chen's ears: one hollow shell each, grown out of her hair, with the joints that bend it.

A shell is a tube of rings from the root to the tip. Each ring has a rounded back and a front that sinks in between the two rims, so skin, hollow
and rim are one surface. The two lowest rings belong to the head: ring 0 ends inside it, ring 1 lies on the hair (found by a ray onto the hair that
is there), and the rings above hand over to the joints. The right ear is described, the left one is its mirror.
`build` makes the parts (points, texture places and joint weights in one), `paint` their pixels in a free corner of the atlas.
"""
import math

FOOT = (6.62, 9.30, -3.72)          # middle of the foot on the surface of the hair
UP = (.50, .864, -.06)              # from the foot to the tip
FACING = 24                         # degrees the hollow is turned outward from straight ahead
LENGTH = 3.55
HEART = (5.75, 9.15, -3.1)          # inside the head: where the root ends, and what the root joint turns about
# Ring by ring from the neck up: way along the ear, half width, depth of the back behind the rims, depth of the hollow (minus: it stands out).
RINGS = [(.30, 1.34, .92, -.42), (.72, 1.42, .98, .16), (1.18, 1.38, .92, .56), (1.66, 1.22, .78, .52), (2.12, .99, .60, .37),
         (2.56, .72, .43, .22), (2.94, .46, .29, .10), (3.28, .22, .16, .02)]
BACK = (-90, -58, -28, 0, 28, 58, 90)   # columns round the back, inner rim to outer rim
FRONT = (.94, .5, 0, -.5, -.94)         # columns across the front, outer rim to inner rim, as shares of its half width
RIM = .25                               # thickness seen at the rim
JOINTS = [('seg_1', 1.22), ('seg_2', 1.98), ('tip', 2.70)]
BLEND, SLANT = .44, 22                  # half width of a hand-over; the joints lie aslant, so that tip and outer rim roll in together
CORNER, TEXEL = (144, 8), .27           # place of the painted ear in the atlas, model units a texel
BACK_SIZE, FRONT_SIZE = (26, 20), (16, 20)
RING_AT = (1.02, 1.0)                   # where the ring hangs: way along the ear, share of the half width


def _add(a, b, k=1.0): return [a[i] + b[i] * k for i in range(3)]
def _sub(a, b): return [a[i] - b[i] for i in range(3)]
def _dot(a, b): return sum(x * y for x, y in zip(a, b))
def _cross(a, b): return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
def _unit(a):
    n = math.sqrt(_dot(a, a))
    return [x / n for x in a]
def _smooth(q):
    q = min(1.0, max(0.0, q))
    return q * q * (3 - 2 * q)


def frame():
    """Axes of the right ear: up (root to tip), out (inner rim to outer rim), front (out of the hollow)."""
    up = _unit(UP)
    ahead = [math.sin(math.radians(FACING)), 0, -math.cos(math.radians(FACING))]
    front = _unit(_add(ahead, up, -_dot(ahead, up)))
    out = _cross(up, front)
    return up, out if out[0] > 0 else [-v for v in out], front


def axes():
    """What the joints turn about, right ear: forward (rolls the ear in from the tip and the outer rim), and the outer rim inward."""
    up, out, front = frame()
    s, c = math.sin(math.radians(SLANT)), math.cos(math.radians(SLANT))
    way = _unit([up[i] * c + out[i] * s for i in range(3)])
    return _cross(way, front), _cross(out, front)


def _place(s, across, ahead):
    up, out, front = frame()
    lean = -.16 * (s / LENGTH) ** 2      # the ear curves back a little toward its tip
    return [FOOT[i] + up[i] * s + out[i] * across + front[i] * (ahead + lean) for i in range(3)]


def _ring(s, w, back, hollow):
    points = [(w * math.sin(math.radians(a)), -back * math.cos(math.radians(a))) for a in BACK]
    rim = min(RIM, .4 * w)
    for share in FRONT:
        x = share * (w - rim)
        dip = 1 - abs(share) ** 2.2
        points.append((x, .10 - (hollow + .10) * dip if hollow > 0 else .10 * abs(share) - hollow * dip))
    return points


def _hit(origin, way, triangles, reach):
    best = None
    for a, b, c in triangles:
        e1, e2 = _sub(b, a), _sub(c, a)
        p = _cross(way, e2)
        det = _dot(e1, p)
        if abs(det) < 1e-9:
            continue
        t = _sub(origin, a)
        u = _dot(t, p) / det
        q = _cross(t, e1)
        v = _dot(way, q) / det
        far = _dot(e2, q) / det
        if u >= -1e-6 and v >= -1e-6 and u + v <= 1 + 1e-6 and 1e-3 < far < reach and (best is None or far < best):
            best = far
    return best


def _shell(hair):
    """Rings of (point, way along the ear, place across it); hair: triangles of the hair the right ear stands on."""
    up, out, front = frame()
    rings = []
    for s, w, back, hollow in RINGS:
        rings.append([(_place(s, x, z), s, x) for x, z in _ring(s, w, back, hollow)])
    neck, middle = rings[0], _place(RINGS[0][0], 0, -.35)
    collar, root = [], []
    for point, s, x in neck:
        away = _sub(point, middle)
        away = _unit(_add(away, up, -_dot(away, up)))
        for spread in (1.0, .75, .5, .25, 0, -.3, -.7, -1.2):   # as wide as there is hair to lie on
            way = _unit([-up[i] + away[i] * spread for i in range(3)])
            far = _hit(point, way, hair, 1.9)
            if far is not None:
                break
        else:
            way = _unit(_sub(HEART, point))
            far = .8
        at = _add(point, way, far)
        collar.append((_add(at, way, .02), s - max(.35, far), x))
        root.append((_add(HEART, _sub(at, HEART), .45), s - max(.35, far) - .6, x))
    return [root, collar] + rings


def _weights(ring, s, x, names, head):
    """Two joints of a point of the right ear and the share of the second."""
    bone = lambda suffix='': names['chen_ear_{side}' + suffix]
    if ring < 2:
        return head
    if ring == 2:
        return ['head', '', .45]
    if ring == 3:
        return ['head', '', .9]
    half = next(w for at, w, _, _ in RINGS if at == s) if any(at == s for at, *_ in RINGS) else .1
    if ring in (4, 5, 6) and x / half > .35:
        share = _smooth((x / half - .35) / .6) * (.8 if ring == 6 else 1)
        return ['' if ring == 4 else '_seg_1', '_rim', share if ring != 4 else .75 * share]
    u = s + math.tan(math.radians(SLANT)) * x * .9
    chain = [''] + ['_' + j for j, _ in JOINTS]
    for k, (_, at) in enumerate(JOINTS):
        if u < at + BLEND:
            return [chain[k], chain[k + 1], _smooth((u - at + BLEND) / (2 * BLEND))]
    return [chain[-1], chain[-1], 0.0]


def _texture(front, s, along):
    """Atlas pixels of a point of the back or of the hollow, `along` its ring from the middle."""
    x0 = CORNER[0] + (BACK_SIZE[0] + 2 if front else 0)
    size = FRONT_SIZE if front else BACK_SIZE
    u = min(max(size[0] / 2 + along / TEXEL, .02), size[0] - .02)
    v = min(max(size[1] - 4.5 - s / TEXEL, .02), size[1] - .02)
    return [x0 + u, CORNER[1] + v]


def _arc(ring, columns, middle):
    """Way along the ring of these columns, counted from the middle one."""
    at = {middle: 0.0}
    for step in (1, -1):
        way, k = 0.0, columns.index(middle)
        while 0 <= k + step < len(columns):
            way += step * math.dist(ring[columns[k]][0], ring[columns[k + step]][0])
            k += step
            at[columns[k]] = way
    return at


def _wedge(root, tip, wide, thick):
    """A lock of fur or hair: four edges running to a point; root and tip are points, wide and thick vectors at the root."""
    base = [_add(_add(root, wide, a), thick, b) for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    middle = [_add(_add(_add(root, _sub(tip, root), .55), wide, a * .72), thick, b * .8) for a, b in ((-1, -1), (1, -1), (1, 1), (-1, 1))]
    faces = []
    for low, high in ((base, middle),):
        for k in range(4):
            n = (k + 1) % 4
            faces += [(low[k], low[n], high[n]), (low[k], high[n], high[k])]
    for k in range(4):
        faces.append((middle[k], middle[(k + 1) % 4], tip))
    return faces


def _oriented(faces, inside):
    """The faces with their fronts away from a point inside them."""
    result = []
    for face in faces:
        n = _cross(_sub(face[1], face[0]), _sub(face[2], face[0]))
        result.append(face if _dot(n, _sub(face[0], inside)) >= 0 else (face[0], face[2], face[1]))
    return result


def build(side, hair, head_binding, names):
    """Parts of one ear: [name, [(point, (u, v), [first, second, share]) x 3 for every triangle]]. hair: triangles of the hair there, right side."""
    sign = -1 if side == 'left' else 1
    up, out, front = frame()
    bones = {'': names[f'chen_ear_{side}'], **{'_' + j: names[f'chen_ear_{side}_{j}'] for j in ('seg_1', 'seg_2', 'tip', 'rim')}}
    top = names['soft_head_slice_31_bend']

    def bind(w, point):
        if w is None:
            return head_binding(point[1])
        if w[0] == 'head':
            return [top, bones[w[1]], round(w[2], 7)]
        return [bones[w[0]], bones[w[1]], round(w[2], 7)] if w[2] > 0 else [bones[w[0]], bones[w[0]], 0.0]

    def mirrored(triangle):
        triangle = [([sign * p[0], p[1], p[2]], uv, w) for p, uv, w in triangle]
        return triangle if sign > 0 else [triangle[0], triangle[2], triangle[1]]

    rings = _shell(hair)
    n, half = len(BACK) + len(FRONT), len(BACK)
    backs, fronts = list(range(half)), [half - 1] + list(range(half, n)) + [0]
    skin = []
    corner = []
    for r, ring in enumerate(rings):
        back_at, front_at = _arc(ring, backs, half // 2), _arc(ring + [ring[0]], [half - 1] + list(range(half, n)) + [n], half + len(FRONT) // 2)
        # The front runs from the outer rim to the inner one; across the ear outer is positive on both sheets.
        corner.append([(p, s, x, bind(_weights(r, s, x, {f'chen_ear_{{side}}{k}': k for k in bones}, None), p), back_at.get(k, 0), -front_at.get(k if k else n, 0))
                       for k, (p, s, x) in enumerate(ring)])
    tip = _place(LENGTH, 0, 0)
    for r in range(len(corner) - 1):
        for k in range(n):
            j, is_front = (k + 1) % n, k >= half - 1
            quad = [corner[r][k], corner[r][j], corner[r + 1][j], corner[r + 1][k]]
            put = [(c[0], _texture(is_front, c[1], c[5] if is_front else c[4]), c[3]) for c in quad]
            skin += [[put[0], put[1], put[2]], [put[0], put[2], put[3]]]
    for k in range(n):
        j, is_front = (k + 1) % n, k >= half - 1
        a, b = corner[-1][k], corner[-1][j]
        skin.append([(c[0], _texture(is_front, c[1], c[5] if is_front else c[4]), c[3]) for c in (a, b)]
                    + [(tip, _texture(is_front, LENGTH, 0), [bones['_tip'], bones['_tip'], 0.0])])
    # Fronts outward: the first back quad decides for the whole surface.
    a, b, c = (skin[2 * n * 3 + 6][k][0] for k in range(3))
    if _dot(_cross(_sub(b, a), _sub(c, a)), front) > 0:
        skin = [[t[0], t[2], t[1]] for t in skin]
    parts = [[f'chen_ear_block_{side}0', [mirrored(t) for t in skin]]]

    def locks(name, wedges):
        triangles = []
        for root, end, wide, thick, uv, w_root, w_end in wedges:
            inside = _add(root, _sub(end, root), .4)
            for face in _oriented(_wedge(root, end, wide, thick), inside):
                cells = []
                for p in face:
                    share = min(1.0, max(0.0, _dot(_sub(p, root), _sub(end, root)) / _dot(_sub(end, root), _sub(end, root))))
                    across = _dot(_sub(p, root), _unit(wide))
                    cells.append((p, [uv[0] + min(max(4 + across / .3, .1), 7.9), uv[1] + .3 + 7.2 * share], w_end if share > .5 else w_root))
                triangles.append(mirrored(cells))
        parts.append([name, triangles])

    top_w, give = [top, top, 0.0], [top, bones[''], .22]
    fur = lambda s, x, ahead: _place(s, x, ahead)
    # Fur at the inner edge of the hollow, bending with it.
    locks(f'chen_ear_root_fur_{side}0', [
        (fur(.55, -.62, .02), fur(1.75, -.28, .20), _add([0, 0, 0], out, .24), _add([0, 0, 0], front, .07), (48, 64), [bones[''], bones[''], 0.0], [bones[''], bones['_seg_1'], .6]),
        (fur(.45, -.12, .02), fur(1.35, .18, .16), _add([0, 0, 0], out, .24), _add([0, 0, 0], front, .07), (48, 64), [bones[''], bones[''], 0.0], [bones[''], bones['_seg_1'], .25])])
    # Broad locks of her own hair over the crease in front of the root.
    locks(f'chen_ear_root_hair_{side}', [
        (place, end, wide, thick, uv, top_w, give) for place, end, wide, thick, uv in (
            ([6.30, 10.42, -4.35], [6.62, 9.02, -5.02], [.46, .10, .02], [.03, .07, .17], (0, 64)),
            ([6.72, 10.12, -4.25], [7.22, 8.72, -4.86], [.44, .16, .06], [.05, .07, .17], (8, 64)),
            ([6.98, 9.72, -3.95], [7.58, 8.42, -4.42], [.36, .18, .22], [.10, .06, .15], (0, 64)))])
    return parts


def joints(side):
    """Bones of one ear, parents first."""
    sign = -1 if side == 'left' else 1
    root = f'chen_ear_{side}'
    at = lambda p: [round(sign * p[0], 7), round(p[1], 7), round(p[2], 7)]
    result, parent = [{'name': root, 'parent': 'soft_head_slice_31_bend', 'pivot': at(_add(HEART, _sub(FOOT, HEART), .55))}], root
    for suffix, s in JOINTS:
        result.append({'name': f'{root}_{suffix}', 'parent': parent, 'pivot': at(_place(s, 0, -.15))})
        parent = f'{root}_{suffix}'
    result.append({'name': f'{root}_rim', 'parent': f'{root}_seg_1', 'pivot': at(_place(1.4, .55, -.35))})
    return result


def ring_place():
    """Where her ring goes through the outer rim of the right ear."""
    s, share = RING_AT
    w = next(w for at, w, _, _ in RINGS if at >= s)
    return _place(s, share * w - .12, 0)


def paint(image):
    """The pixels of the ear: her hair's brown at the root, breaking up into the dark tip in strands; rim, fur and skin in the hollow."""
    hair, strand, dark, dark_strand = (132, 83, 68), (141, 92, 77), (101, 61, 52), (110, 70, 61)
    cream, cream_deep, pink, pink_deep = (246, 231, 200), (228, 206, 172), (226, 153, 148), (194, 122, 119)
    noise = lambda a, b: ((a * 73856093 ^ b * 19349663 ^ 0x5bd1e995) >> 3) % 97 / 97
    w_at = lambda s: next((a[1] + (b[1] - a[1]) * (s - a[0]) / (b[0] - a[0]) for a, b in zip(RINGS, RINGS[1:]) if a[0] <= s <= b[0]), RINGS[0][1] if s < 1 else .1)
    for px in range(BACK_SIZE[0]):
        for py in range(BACK_SIZE[1]):
            s = (BACK_SIZE[1] - 4.5 - (py + .5)) * TEXEL
            edge = 1.15 + 1.1 * noise(px, 1) + (.35 if px % 3 == 0 else 0)      # each strand turns dark at its own height
            is_strand = noise(px, 7 + (py + 3 * (px % 5)) // 4) > .74
            colour = (dark_strand if is_strand else dark) if s > edge else (strand if is_strand else hair)
            if edge - TEXEL < s <= edge:
                colour = (117, 72, 60)
            image.putpixel((CORNER[0] + px, CORNER[1] + py), colour + (255,))
    x0 = CORNER[0] + BACK_SIZE[0] + 2
    for px in range(FRONT_SIZE[0]):
        for py in range(FRONT_SIZE[1]):
            s, a = (FRONT_SIZE[1] - 4.5 - (py + .5)) * TEXEL, (px + .5 - FRONT_SIZE[0] / 2) * TEXEL
            inside = w_at(s) * 1.08 - abs(a)
            if s < .28 + .25 * noise(px, 3):
                colour = strand if noise(px, 5) > .7 else hair
            elif inside < .30 or s > 2.95:
                colour = dark_strand if noise(px, 11 + py // 3) > .74 else dark
                if s < .8:
                    colour = hair
            elif a > .12 + .22 * noise(3, py):
                colour = pink_deep if a < .42 and s < 1.6 or inside < .5 and s < 1.2 else pink
            else:
                colour = cream_deep if noise(px, 9 + py // 2) > .72 or s < .8 and noise(px, 4) > .5 else cream
            image.putpixel((x0 + px, CORNER[1] + py), colour + (255,))
