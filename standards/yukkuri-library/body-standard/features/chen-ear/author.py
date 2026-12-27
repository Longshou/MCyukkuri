"""Chen's ears: one hollow shell each, grown out of her hair, with the joints that bend it.

A shell is a tube of rings from the root to the tip. Each ring has a rounded back and a front that sinks in between the two rims, so skin, hollow
and rim are one surface. The two lowest rings belong to the head: ring 0 ends inside it, ring 1 lies on the hair (found by a ray onto the hair that
is there), and the rings above hand over to the joints. The right ear is described, the left one is its mirror.
`fit` puts both ears and the ring into the elements and the rig of the body builder, `binding` tells it the joints of a point of them, `paint`
draws their pixels in a free corner of the atlas.
"""
import math

FOOT = (6.62, 9.30, -3.72)          # middle of the foot on the surface of the hair
UP = (.50, .864, -.06)              # from the foot to the tip
FACING = 24                         # degrees the hollow is turned outward from straight ahead
LENGTH = 3.42
HEART = (5.75, 9.15, -3.1)          # inside the head: where the root ends, and what the root joint turns about
# Ring by ring from the neck up: way along the ear, half width, depth of the back behind the rims, depth of the hollow (minus: it stands out).
RINGS = [(.30, 1.34, .92, -.42), (.72, 1.42, .98, .16), (1.18, 1.38, .92, .56), (1.66, 1.22, .78, .52), (2.12, .99, .60, .37),
         (2.56, .72, .43, .22), (2.94, .48, .29, .10), (3.26, .29, .18, .02)]
BACK = (-90, -58, -28, 0, 28, 58, 90)   # columns round the back, inner rim to outer rim
FRONT = (.94, .5, 0, -.5, -.94)         # columns across the front, outer rim to inner rim, as shares of its half width
REACH = 1.15                            # how far the root runs out over the hair
RIM = .25                               # thickness seen at the rim
JOINTS = [('seg_1', 1.22), ('seg_2', 1.98), ('tip', 2.70)]
# Hair in front of the root: two corners of a lock (its top counts) and where each of its strands ends.
LOCKS = [((6.42, 0, -5.06), (7.00, 9.90, -4.78), (8.72, 9.05)), ((6.70, 0, -4.78), (6.96, 9.90, -3.98), (8.45, 8.85))]
BLEND, SLANT = .44, 22                  # half width of a hand-over; the joints lie aslant, so that tip and outer rim roll in together
CORNER, TEXEL = (144, 8), .27           # place of the painted ear in the atlas, model units a texel
BACK_SIZE, FRONT_SIZE = (26, 20), (16, 20)
RING_AT = (1.66, .98)                   # where the ring hangs: way along the ear, share of the half width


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
            far = _hit(point, way, hair, REACH)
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


def _block(a, b, w, shade):
    """An upright block of hair between two corners, in the pixels of her fringe."""
    faces = []
    for axis in range(3):
        for end in (0, 1):
            i, j = [k for k in range(3) if k != axis]
            corner = lambda u, v: [((a, b)[end][axis] if k == axis else (a, b)[u if k == i else v][k]) for k in range(3)]
            quad = [corner(0, 0), corner(1, 0), corner(1, 1), corner(0, 1)]
            n = _cross(_sub(quad[1], quad[0]), _sub(quad[2], quad[0]))
            if (n[axis] > 0) != (end == 1):
                quad.reverse()
            # one strand of the hair a block, the grain upright
            put = [(p, [1.5 + 3 * shade + min(.9, .3 * abs(p[0] - a[0]) + .3 * abs(p[2] - a[2])), 64.5 + min(6.9, (b[1] - p[1]) / .27)], w) for p in quad]
            faces += [[put[0], put[1], put[2]], [put[0], put[2], put[3]]]
    return faces


def build(side, hair, head_binding, names):
    """Parts of one ear: [name, [(point, (u, v), [first, second, share]) x 3 for every triangle]]. hair: triangles of the hair there, right side."""
    sign = -1 if side == 'left' else 1
    up, out, front = frame()
    index = (lambda name: name) if names is None else names.__getitem__   # joints by name, or by their number in a finished model
    bones = {'': index(f'chen_ear_{side}'), **{'_' + j: index(f'chen_ear_{side}_{j}') for j in ('seg_1', 'seg_2', 'tip', 'rim')}}
    top = index('soft_head_slice_31_bend')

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

    # Two locks of her own hair, cut like her fringe, over the crease in front of the root; they stay with the head.
    cells = []
    for low, high, columns in LOCKS:
        for k, bottom in enumerate(columns):
            wide = [(high[0] - low[0]) / len(columns), (high[2] - low[2]) / len(columns)]
            along_x = high[0] - low[0] > high[2] - low[2]
            a = [low[0] + wide[0] * k, bottom, low[2]] if along_x else [low[0], bottom, low[2] + wide[1] * k]
            b = [a[0] + wide[0], high[1], high[2]] if along_x else [high[0], high[1], a[2] + wide[1]]
            cells += [mirrored(t) for t in _block(a, b, [top, top, 0.0], k)]
    if cells:
        parts.append([f'chen_ear_root_hair_{side}', cells])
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


# The hair an ear stands on, right side.
STANDS_ON = ('chen_cap', 'chen_crown', 'chen_bang_5', 'chen_bang_6', 'chen_side_right', 'chen_ragged_side_right', 'chen_side_lock_right', 'rounded_body_surface')


def fit(elements, rig, mesh, vertices, atlas_size, head_binding):
    """The elements with these ears in place of the blocks of the frozen input, and the binding of their points: {(name, point): joints}."""
    by_name = {b['name']: b for b in rig['bones']}
    for side in ('left', 'right'):
        for joint in joints(side):
            if joint['name'] in by_name:
                by_name[joint['name']].update(joint)
            else:
                rig['bones'].append(joint)
    hang = ring_place()
    rig['bones'].append({'name': 'chen_earring', 'parent': 'chen_ear_right_rim', 'pivot': [round(v, 7) for v in hang]})
    triangles = []
    for e in elements:
        if e['name'].startswith(STANDS_ON):
            raw = vertices(e, atlas_size)
            triangles += [[raw[i + 8 * j:i + 8 * j + 3] for j in range(3)] for i in range(0, len(raw), 24)]
    ring = [e for e in elements if e['name'].startswith('chen_earring')]
    points = [raw[i:i + 3] for e in ring for raw in [vertices(e, atlas_size)] for i in range(0, len(raw), 8)]
    middle = [(min(p[k] for p in points) + max(p[k] for p in points)) / 2 for k in range(3)]
    way = [hang[0] - middle[0], hang[1] - (max(p[1] for p in points) - .07), hang[2] - middle[2]]
    result, bound, done = [], {}, set()
    for e in elements:
        side = {'chen_ear_left': 'left', 'chen_ear_right': 'right'}.get(e['bone'])
        if e in ring:
            for key in ('from', 'to', 'origin'):
                e[key] = _add(e[key], way)
            e['bone'] = 'chen_earring'
            result.append(e)
        elif side is None:
            result.append(e)
        elif side not in done:
            done.add(side)
            for name, faces in build(side, triangles, head_binding, None):
                item = mesh(name, [p for face in faces for p, _, _ in face], [(i, i + 1, i + 2) for i in range(0, 3 * len(faces), 3)],
                            [[list(uv) for _, uv, _ in face] for face in faces])
                item['bone'] = e['bone']
                result.append(item)
                bound.update({(name, _key(p)): w for face in faces for p, _, w in face})
    return result, bound


def _key(point): return tuple(round(v, 5) for v in point)


def binding(bound, name, point): return bound.get((name, _key(point)))


def paint(image):
    """The pixels of the ear: her hair's brown at the root, breaking up into the dark tip in strands; rim, fur and skin in the hollow."""
    hair, strand, dark, dark_strand = (132, 83, 68), (141, 92, 77), (101, 61, 52), (110, 70, 61)
    cream, cream_deep, pink, pink_deep = (246, 231, 200), (235, 216, 183), (226, 153, 148), (194, 122, 119)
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
                colour = cream_deep if noise(px, 9 + (py + 2 * (px % 3)) // 6) > .70 else cream
            image.putpixel((x0 + px, CORNER[1] + py), colour + (255,))
