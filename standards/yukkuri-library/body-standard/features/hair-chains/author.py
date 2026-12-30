"""Joints of Reimu's side locks, Patchouli's long cheek locks and Chen's tails.

Patchouli's hair and Chen's tails keep every rest-pose vertex and silhouette and are skinned to their chains here. Reimu's locks only get
their bones here: their hair and sleeve, and how these hang on the joints, are drawn by presentation/placement-fit/styles/side_locks.py.
"""
import math


# The free hair below Patchouli's last joint (the resting tuft under the tie) bends along its length on an extra bone under hand_{side}_tip:
# `joints` are pivot heights, `blends` the Y intervals (top, bottom) over which each bone's parent hands over to it (rigid on the child
# below), `parts` the part-name prefixes that ride the tuft bones and locate pivots. A tuft segment is never shorter than the lock is thick:
# the runtime hair chain turns a segment by an angle that grows with 1 / its length, so a shorter one twitches at every step of the body.
PATCHOULI_TUFT = {'joints': [('tip_2', 0.39)], 'blends': [(0.80, 0.80), (0.55, 0.25)], 'parts': ('patchouli_resting_tuft',)}

# Reimu's lock below the hand bone, on the side x > 0. HANDLES are the bones that clips, the belly and the struggle turn; they carry nothing.
# STRANDS carry the sleeve and the brush: one joint under the hair, five along the sleeve, three in the brush. pose/LockJoints.java divides
# the turns of the handles over them.
HANDLES = {'lock_1': (6.9333333, 7.8, -3.1057031), 'lock_2': (6.9333333, 6.55, -3.2890373), 'lock_3': (6.9333333, 5.25, -3.3131602),
           'lock_4': (6.9333333, 4.0, -3.3823545), 'tip': (6.9333333, 1.75, -3.5291567), 'tip_2': (6.9333333, 1.13, -3.5206172)}
STRANDS = ((6.62, 7.70, -3.12), (6.76, 6.85, -3.20), (6.90, 6.05, -3.32), (7.00, 5.25, -3.47), (7.07, 4.45, -3.64), (7.12, 3.70, -3.82),
           (7.15, 2.95, -4.00), (7.16, 1.95, -4.21), (7.11, 1.10, -4.38))
SIDE_LOCKS = 'reimu', 'reimu_face', 'reimu_deibu'

CHAIN_SPECS = {
    'patchouli': {
        'joints': [('lock_1', 7.45), ('lock_2', 5.50), ('lock_3', 3.55), ('lock_4', 1.90), ('tip', 0.80)],
        'blend_radius': 0.78,
        'tuft': PATCHOULI_TUFT,
    },
    'chen': {
        'tail_chain': ['seg_1', 'seg_2', 'seg_3', 'seg_4', 'seg_5', 'tip'],
    },
}


# A tail bends smoothly over this much (model units) to each side of a joint; its bars are cut into pieces of TAIL_CELL for it.
TAIL_BLEND, TAIL_CELL = .5, .62


def _tail_binding(root_name, point, names, bones):
    """By the way along the tail: the joints hand over to one another where the point nearest on the line through them lies."""
    chain = [bones[names[root_name]]]
    while True:
        below = next((b for b in bones if b['name'].startswith(root_name + '_') and b['parent'] in (chain[-1]['name'], names[chain[-1]['name']])), None)
        if below is None:
            break
        chain.append(below)
    if len(chain) == 1:
        return [names[root_name], names[root_name], 0.0]
    at = [b['pivot'] for b in chain]
    at.append([2 * at[-1][k] - at[-2][k] for k in range(3)])
    best, way, starts = None, 0.0, []
    for a, b in zip(at, at[1:]):
        d = [b[k] - a[k] for k in range(3)]
        length = math.sqrt(sum(v * v for v in d))
        t = sum((point[k] - a[k]) * d[k] for k in range(3)) / length ** 2
        t = min(max(t, 0.0), 1.0)
        gap = sum((a[k] + d[k] * t - point[k]) ** 2 for k in range(3))
        if best is None or gap < best[0]:
            best = (gap, way + t * length)
        starts.append(way)
        way += length
    ids = [names[b['name']] for b in chain]
    for k, joint in enumerate(starts[1:]):
        if best[1] < joint + TAIL_BLEND:
            q = _smoothstep((best[1] - joint + TAIL_BLEND) / (2 * TAIL_BLEND))
            return [ids[k], ids[k + 1], round(q, 7)] if q > 0 else [ids[k], ids[k], 0.0]
    return [ids[-1], ids[-1], 0.0]


def _segment_tails(elements, mesh, vertices, atlas_size):
    grid = [round(i * TAIL_CELL, 4) for i in range(80)]
    return [_subdivide_element(e, (), mesh, vertices, atlas_size, depths=grid)
            if e['name'].startswith(e['bone']) and e['bone'] in ('chen_tail_left', 'chen_tail_right') and not e.get('chain_subdivided') else e for e in elements]


def _clip(poly, y, above, axis=1):
    result = []
    for a, b in zip(poly, poly[1:] + poly[:1]):
        inside_a = a[axis] >= y if above else a[axis] <= y
        inside_b = b[axis] >= y if above else b[axis] <= y
        if inside_a:
            result.append(a)
        if inside_a != inside_b:
            q = (y - a[axis]) / (b[axis] - a[axis])
            result.append([a[k] + (b[k] - a[k]) * q for k in range(5)])
    return result


def _bands(points, axis, cuts):
    """The intervals between the cuts that these points span along an axis."""
    lo, hi = min(p[axis] for p in points), max(p[axis] for p in points)
    if hi - lo <= 1e-6:
        return [(lo, hi)]
    edges = [lo] + [c for c in cuts if lo + 1e-6 < c < hi - 1e-6] + [hi]
    return list(zip(edges, edges[1:]))


def _subdivide_element(e, rows, mesh, vertices, atlas_size, columns=(), depths=()):
    """Cut an element's triangles along horizontal Y rows (and X columns, Z depths), preserving exact geometry and UVs."""
    source = vertices(e, atlas_size)
    points, triangles, uvs = [], [], []
    for offset in range(0, len(source), 24):
        tri = [source[offset + j * 8:offset + j * 8 + 5] for j in range(3)]
        a = [tri[1][k] - tri[0][k] for k in range(3)]
        b = [tri[2][k] - tri[0][k] for k in range(3)]
        n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
        if sum(n[k] * source[offset + 5 + k] for k in range(3)) < 0:
            tri.reverse()
        cells = [tri]
        for axis, cuts in ((1, rows), (0, columns), (2, depths)):
            if axis == 1 or cuts:
                cells = [_clip(_clip(cell, low, True, axis), high, False, axis) for cell in cells if len(cell) > 2 for low, high in _bands(cell, axis, cuts)]
        for poly in cells:
            for j in range(1, len(poly) - 1):
                face = [poly[0], poly[j], poly[j + 1]]
                xyz = [p[:3] for p in face]
                u = [xyz[1][k] - xyz[0][k] for k in range(3)]
                v = [xyz[2][k] - xyz[0][k] for k in range(3)]
                if math.hypot(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]) < 1e-9:
                    continue
                start = len(points)
                points.extend(xyz)
                triangles.append((start, start + 1, start + 2))
                uvs.append([[p[3] * atlas_size, p[4] * atlas_size] for p in face])
    item = mesh(e['name'], points, triangles, uvs)
    item['bone'] = e['bone']
    item['chain_subdivided'] = True
    if 'uuid' in e:
        item['uuid'] = e['uuid']
    return item


def _band_center(pts, y_target, half_band, fallback):
    sel = [p for p in pts if abs(p[1] - y_target) <= half_band]
    if not sel:
        sel = [p for p in pts if abs(p[1] - y_target) <= half_band * 3.0]
    if not sel:
        return [fallback[0], y_target, fallback[2]]
    cx = sum(p[0] for p in sel) / len(sel)
    cz = sum(p[2] for p in sel) / len(sel)
    return [round(cx, 7), round(y_target, 7), round(cz, 7)]


def _side_locks(rig):
    """Append the bones of Reimu's two locks: the handles of both sides, then the joints that carry the hair."""
    names = {b['name'] for b in rig['bones']}
    for chain in (HANDLES, {f'strand_{k}': at for k, at in enumerate(STRANDS, 1)}):
        for sign, hand in ((-1, 'hand_left'), (1, 'hand_right')):
            parent = hand
            for suffix, (x, y, z) in chain.items():
                name = f'{hand}_{suffix}'
                assert name not in names, name
                rig['bones'].append({'name': name, 'parent': parent, 'pivot': [sign * x, y, z]})
                parent = name


def segment(ident, elements, rig, mesh, vertices, atlas_size):
    """Insert multi-bone chains under hand_left / hand_right or chen_tail_*."""
    if ident in SIDE_LOCKS:
        _side_locks(rig)
        return elements
    spec = CHAIN_SPECS.get(ident)
    if spec is None:
        return elements
    existing = {b['name'] for b in rig['bones']}
    by_name = {b['name']: b for b in rig['bones']}
    if 'tail_chain' in spec:
        # Chen's twin tails already consist of 7 overlapping discrete segments (chen_tail_{side}0..6);
        # insert a 7-bone chain at the overlap midpoints without changing vertex count or part order.
        suffixes = spec['tail_chain']
        appended = []
        for side in ('left', 'right'):
            root_name = f'chen_tail_{side}'
            if root_name not in by_name:
                continue
            centres = {}
            for e in elements:
                if e['bone'] == root_name and e['name'].startswith(root_name):
                    tail_idx_str = e['name'][len(root_name):]
                    if tail_idx_str.isdigit():
                        vv = vertices(e, atlas_size)
                        n_pts = len(vv) // 8
                        if n_pts:
                            centres[int(tail_idx_str)] = [
                                sum(vv[i] for i in range(0, len(vv), 8)) / n_pts,
                                sum(vv[i + 1] for i in range(0, len(vv), 8)) / n_pts,
                                sum(vv[i + 2] for i in range(0, len(vv), 8)) / n_pts,
                            ]
            parent = root_name
            for k, suf in enumerate(suffixes, start=1):
                name = f'{root_name}_{suf}'
                if name in existing:
                    parent = name
                    continue
                c_prev = centres.get(k - 1, by_name[root_name]['pivot'])
                c_curr = centres.get(k, c_prev)
                pivot = [round(0.5 * (c_prev[a] + c_curr[a]), 7) for a in range(3)]
                appended.append({'name': name, 'parent': parent, 'pivot': pivot})
                parent = name
        rig['bones'] = list(rig['bones']) + appended
        return _segment_tails(elements, mesh, vertices, atlas_size)

    joints = spec['joints']
    tuft = spec['tuft']
    side_pts = {'left': [], 'right': []}
    tuft_pts = {'left': [], 'right': []}
    for e in elements:
        bone = e['bone']
        if bone in ('hand_left', 'hand_right'):
            vv = vertices(e, atlas_size)
            side = 'left' if bone == 'hand_left' else 'right'
            for i in range(0, len(vv), 8):
                side_pts[side].append((vv[i], vv[i + 1], vv[i + 2]))
                if e['name'].startswith(tuft['parts']):
                    tuft_pts[side].append((vv[i], vv[i + 1], vv[i + 2]))

    # Append child chain bones at the end of rig['bones'] (topological parent-before-child order,
    # keeping all existing bone indices unchanged for donor-copied weights and downstream references).
    appended = []
    tips = {}
    for side in ('left', 'right'):
        root_name = f'hand_{side}'
        if root_name not in by_name:
            continue
        parent = root_name
        prev_pivot = by_name[root_name]['pivot']
        pts = side_pts[side]
        for suffix, y_target in joints:
            name = f'hand_{side}_{suffix}'
            if name in existing:
                parent = name
                continue
            pivot = _band_center(pts, y_target, 0.35, prev_pivot)
            appended.append({'name': name, 'parent': parent, 'pivot': pivot})
            parent = name
            prev_pivot = pivot
        tips[side] = (parent, prev_pivot)
    # The tuft bones go after both chains, so the chain bones keep their indices.
    for side, (parent, prev_pivot) in tips.items():
        for suffix, y_target in tuft['joints']:
            name = f'hand_{side}_{suffix}'
            if name in existing:
                parent = name
                continue
            pivot = _band_center(tuft_pts[side], y_target, 0.12, prev_pivot)
            appended.append({'name': name, 'parent': parent, 'pivot': pivot})
            parent = name
            prev_pivot = pivot
    rig['bones'] = list(rig['bones']) + appended
    return elements


def _smoothstep(q):
    q = min(1.0, max(0.0, q))
    return q * q * (3.0 - 2.0 * q)


def _joint_intervals(joints, chain_ids, radius):
    """Non-overlapping Y blend intervals centered on each joint pivot (prevents root counter-swing and LBS pinch)."""
    intervals = []
    for j, (_, yj) in enumerate(joints):
        lo, hi = yj - radius, yj + radius
        if intervals and hi > intervals[-1][1]:
            mid = 0.5 * (intervals[-1][1] + hi)
            intervals[-1] = (intervals[-1][0], mid, intervals[-1][2], intervals[-1][3])
            hi = mid
        intervals.append((hi, lo, chain_ids[j], chain_ids[j + 1]))
    return intervals


def _tuft_binding(tuft, bones, y):
    """[parent, child, share] down the tuft bones (bones[0] is the bone above the tuft): within blend k bones[k] hands over to
    bones[k+1]; between blends the vertex is rigid on the bone below the last blend above it."""
    for k, (top, bottom) in enumerate(tuft['blends']):
        if y >= top:
            return [bones[k], bones[k], 0.0]
        if y >= bottom:
            q = _smoothstep((top - y) / max(1e-6, top - bottom))
            return [bones[k], bones[k + 1], round(q, 7)]
    return [bones[-1], bones[-1], 0.0]


def binding(ident, part_name, hand_bone, y, names, point=None, bones=None):
    """Continuous two-bone skinning with joint-centered smoothstep falloff along a segmented hair/tail chain."""
    if ident in SIDE_LOCKS and hand_bone in ('hand_left', 'hand_right'):
        # These cubes only hold the places of the drawn lock. The fit leaves them in the vertex table: on the bones of the lock they would
        # count as its hair wherever that is measured, so they stay with the head.
        head = next(b['parent'] for b in bones if b['name'] == hand_bone)
        return [names[head], names[head], 0.0]
    spec = CHAIN_SPECS.get(ident)
    if spec is None:
        return None
    if 'tail_chain' in spec:
        if hand_bone not in ('chen_tail_left', 'chen_tail_right'):
            return None
        if not part_name.startswith(hand_bone):
            return None
        tail_idx_str = part_name[len(hand_bone):]
        if not tail_idx_str.isdigit():
            return None
        return _tail_binding(hand_bone, point, names, bones)
    if hand_bone not in ('hand_left', 'hand_right'):
        return None
    side = 'left' if hand_bone == 'hand_left' else 'right'
    joints = spec['joints']
    chain_ids = [names[hand_bone]] + [names[f'hand_{side}_{suf}'] for suf, _ in joints]
    tip = names[f'hand_{side}_tip']
    if ident == 'patchouli':
        if part_name.startswith('patchouli_terminal_'):
            return [tip, tip, 0.0]
        if part_name.startswith('patchouli_resting_tuft'):
            tuft = spec['tuft']
            return _tuft_binding(tuft, [tip, tip] + [names[f'hand_{side}_{suf}'] for suf, _ in tuft['joints']], y)
        intervals = _joint_intervals(joints, chain_ids, spec['blend_radius'])
        for hi, lo, bp, bc in intervals:
            if y >= hi:
                return [bp, bp, 0.0]
            if y >= lo:
                q = _smoothstep((hi - y) / max(1e-6, hi - lo))
                return [bp, bc, round(q, 7)]
        return [tip, tip, 0.0]
    return None
