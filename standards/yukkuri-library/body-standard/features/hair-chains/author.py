"""Segment Reimu's sideburn locks and Patchouli's long cheek locks into multi-bone chains.

Keeps every rest-pose vertex and silhouette identical while allowing natural gravity drape,
progressive curvature along the lock, and tip-driven motion instead of rigid single-bone swings.
"""
import math


# The free hair below the lock's last joint (Reimu: the black tuft under the paper cuff; Patchouli: the resting tuft under the
# tie) bends along its length on extra bones under hand_{side}_tip: `joints` are their pivot heights, `blends` the Y intervals
# (top, bottom) over which each bone's parent hands over to it (rigid on the child below), `rows` the extra horizontal cuts so
# the subdivided tuft has vertices inside every blend, `parts` the part-name prefixes that ride the tuft bones and locate pivots.
# A tuft segment is never shorter than the lock is thick (Reimu: two segments of about 0.6 on a lock 1.1 wide): the runtime
# hair chain turns a segment by an angle that grows with 1 / its length, so a shorter one twitches at every step of the body.
# `end` names the tuft's end piece, which continues the lock at the lock's own width (_continue_lock).
TUFTS = {
    'reimu': {'joints': [('tip_2', 1.13)], 'blends': [(1.75, 1.45), (1.28, 0.98)],
              'rows': [1.60, 1.45, 1.28, 0.98], 'parts': ('lock_tip_', 'tied_lock_'), 'end': 'lock_tip_'},
    'patchouli': {'joints': [('tip_2', 0.39)], 'blends': [(0.80, 0.80), (0.55, 0.25)], 'rows': [],
                  'parts': ('patchouli_resting_tuft',)},
}


CHAIN_SPECS = {
    'reimu': {
        'joints': [('lock_1', 7.80), ('lock_2', 6.55), ('lock_3', 5.25), ('lock_4', 4.00), ('tip', 1.75)],
        'subdivide_prefixes': ('side_hair_', 'tied_lock_', 'lock_tip_'),
        'subdivide_step': 0.45,
        'blend_radius': 0.62,
        'cuff_blend': 0.75,
        'cuff_bone': 'lock_4',
        'tuft': TUFTS['reimu'],
    },
    'reimu_face': {
        'joints': [('lock_1', 7.80), ('lock_2', 6.55), ('lock_3', 5.25), ('lock_4', 4.00), ('tip', 1.75)],
        'subdivide_prefixes': ('side_hair_', 'tied_lock_', 'lock_tip_'),
        'subdivide_step': 0.45,
        'blend_radius': 0.62,
        'cuff_blend': 0.75,
        'cuff_bone': 'lock_4',
        'tuft': TUFTS['reimu'],
    },
    'reimu_deibu': {
        'joints': [('lock_1', 7.80), ('lock_2', 6.55), ('lock_3', 5.25), ('lock_4', 4.00), ('tip', 1.75)],
        'subdivide_prefixes': ('lock_tip_',),  # the rest is already tapered into 14 horizontal layers
        'subdivide_step': 0.45,
        'blend_radius': 0.62,
        'cuff_blend': 0.75,
        'cuff_bone': 'lock_4',
        'tuft': TUFTS['reimu'],
    },
    'patchouli': {
        'joints': [('lock_1', 7.45), ('lock_2', 5.50), ('lock_3', 3.55), ('lock_4', 1.90), ('tip', 0.80)],
        'subdivide_prefixes': (),  # already 36 fine horizontal layers
        'subdivide_step': 0.55,
        'blend_radius': 0.78,
        'tuft': TUFTS['patchouli'],
    },
    'chen': {
        'tail_chain': ['seg_1', 'seg_2', 'seg_3', 'seg_4', 'seg_5', 'tip'],
    },
}


# Chen's ear is a sheet that bends along its length: `joints` are the distances from the middle of its foot (`foot`: the right ear's x and
# y; the left one is its mirror) over which the parts of the ear hand over to the next bone, `blend` the half width of each hand-over.
# The distance runs along `length` (toward the tip) turned outward by `slant` degrees: the joints then lie oblique to the ear, so
# that bending them rolls its outer rim in together with its tip, as a cat's ear rolls up. `cell` is the grid the blocks are cut into.
# The weight of a vertex depends on its place alone, so blocks that touch keep touching.
EAR = {'foot': (6.53, 8.25), 'length': (.436, .9), 'slant': 24, 'joints': [('seg_1', .62), ('seg_2', 1.5), ('tip', 2.4)], 'blend': .44, 'cell': .275}


def ear_way():
    """Unit x and y of the direction along which the right ear bends."""
    a = math.atan2(*EAR['length']) + math.radians(EAR['slant'])
    return math.sin(a), math.cos(a)


def _ear_binding(root_name, x, y, names):
    out, up = ear_way()
    u = (abs(x) - EAR['foot'][0]) * out + (y - EAR['foot'][1]) * up
    bones = [names[root_name]] + [names[f'{root_name}_{suffix}'] for suffix, _ in EAR['joints']]
    for k, (_, at) in enumerate(EAR['joints']):
        if u < at + EAR['blend']:
            q = _smoothstep((u - at + EAR['blend']) / (2 * EAR['blend']))
            return [bones[k], bones[k + 1], round(q, 7)] if q > 0 else [bones[k], bones[k], 0.0]
    return [bones[-1], bones[-1], 0.0]


# A tail bends smoothly over this much (model units) to each side of a joint; its bars are cut into pieces of TAIL_CELL for it.
TAIL_BLEND, TAIL_CELL = .5, .36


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
    return [_subdivide_element(e, grid, mesh, vertices, atlas_size, depths=grid)
            if e['name'].startswith(e['bone']) and e['bone'] in ('chen_tail_left', 'chen_tail_right') and not e.get('chain_subdivided') else e for e in elements]


def _segment_ears(elements, rig, mesh, vertices, atlas_size):
    by_name = {b['name']: b for b in rig['bones']}
    grid = [round(i * EAR['cell'], 4) for i in range(60)]
    result = []
    for e in elements:
        if e['bone'].startswith('chen_ear_') and not e['name'].startswith('chen_earring') and not e.get('chain_subdivided'):
            e = _subdivide_element(e, grid, mesh, vertices, atlas_size, columns=[-x for x in reversed(grid)] + grid)
        result.append(e)
    for side, sign in (('left', -1), ('right', 1)):
        root = f'chen_ear_{side}'
        if root not in by_name or f'{root}_tip' in by_name:
            continue
        points = [vertices(e, atlas_size) for e in result if e['name'].startswith(f'chen_ear_block_{side}')]
        zs = [v[i + 2] for v in points for i in range(0, len(v), 8)]
        parent = root
        for suffix, at in EAR['joints']:
            # On the middle line of the ear, where the hand-over is half done.
            reach = at / math.cos(math.radians(EAR['slant']))
            pivot = [round(sign * (EAR['foot'][0] + reach * EAR['length'][0]), 7), round(EAR['foot'][1] + reach * EAR['length'][1], 7),
                     round((min(zs) + max(zs)) / 2, 7)]
            rig['bones'] = list(rig['bones']) + [{'name': f'{root}_{suffix}', 'parent': parent, 'pivot': pivot}]
            parent = f'{root}_{suffix}'
    return result


def has_chain(ident):
    return ident in CHAIN_SPECS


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


def _continue_lock(elements, tuft):
    """Make the tuft's end piece one blunt lock end: it takes the cross-section of the lock piece that reaches lowest on its
    side and starts where that piece ends, keeping its texel density. A narrower stub nested in the lock stepped the silhouette
    into a spike and showed every bend of the tuft as a flicker."""
    for bone in ('hand_left', 'hand_right'):
        # An end piece that is already a mesh was cut from a reshaped cube (a donor model built through here)
        ends = [e for e in elements if e['bone'] == bone and e['name'].startswith(tuft['end']) and e.get('type', 'cube') != 'mesh']
        lock = [e for e in elements if e['bone'] == bone and e['name'].startswith(tuft['parts'])
                and not e['name'].startswith(tuft['end'])]
        if not ends:
            continue
        end, = ends
        above = min(lock, key=lambda e: e['from'][1])
        height = end['to'][1] - end['from'][1]
        for axis in (0, 2):
            end['from'][axis], end['to'][axis] = above['from'][axis], above['to'][axis]
        end['to'][1] = above['from'][1]
        kept = (end['to'][1] - end['from'][1]) / height
        for side in ('north', 'east', 'south', 'west'):
            uv = end['faces'][side]['uv']
            uv[1] = uv[3] - (uv[3] - uv[1]) * kept


def segment(ident, elements, rig, mesh, vertices, atlas_size):
    """Subdivide long cube locks where needed and insert multi-bone chains under hand_left / hand_right or chen_tail_*."""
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
        return _segment_ears(_segment_tails(elements, mesh, vertices, atlas_size), rig, mesh, vertices, atlas_size)

    joints = spec['joints']
    sub_prefixes = spec['subdivide_prefixes']
    step = spec['subdivide_step']
    joint_ys = [y for _, y in joints]
    grid = [round(i * step, 4) for i in range(1, int(10.5 / step) + 1)
            if all(abs(round(i * step, 4) - jy) >= 0.10 for jy in joint_ys)]
    tuft = spec.get('tuft')
    if tuft and 'end' in tuft:
        _continue_lock(elements, tuft)
    tuft_rows = tuft['rows'] + [y for _, y in tuft['joints']] if tuft else []
    rows = sorted(set(joint_ys + grid + tuft_rows))

    out_elements = []
    side_pts = {'left': [], 'right': []}
    tuft_pts = {'left': [], 'right': []}
    for e in elements:
        bone = e['bone']
        if bone in ('hand_left', 'hand_right'):
            if sub_prefixes and e['name'].startswith(sub_prefixes) and e.get('type', 'cube') != 'mesh':
                e = _subdivide_element(e, rows, mesh, vertices, atlas_size)
            vv = vertices(e, atlas_size)
            side = 'left' if bone == 'hand_left' else 'right'
            for i in range(0, len(vv), 8):
                side_pts[side].append((vv[i], vv[i + 1], vv[i + 2]))
                if tuft and e['name'].startswith(tuft['parts']):
                    tuft_pts[side].append((vv[i], vv[i + 1], vv[i + 2]))
        out_elements.append(e)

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
    for side, (parent, prev_pivot) in tips.items() if tuft else ():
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
    return out_elements


def _smoothstep(q):
    q = min(1.0, max(0.0, q))
    return q * q * (3.0 - 2.0 * q)


def _joint_intervals(joints, chain_ids, radius, cuff_y=None, cuff_blend=None):
    """Non-overlapping Y blend intervals centered on each joint pivot (prevents root counter-swing and LBS pinch)."""
    intervals = []
    for j, (_, yj) in enumerate(joints):
        if cuff_y is not None and abs(yj - cuff_y) < 1e-4:
            # Keep hair inside/below the cuff top rigid on the cuff bone so hair never pokes through the cuff.
            lo = cuff_y
            hi = cuff_y + (cuff_blend if cuff_blend is not None else radius)
        else:
            lo = yj - radius
            hi = yj + radius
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
    """Continuous two-bone skinning with joint-centered smoothstep falloff along a segmented hair/tail/ear chain."""
    spec = CHAIN_SPECS.get(ident)
    if spec is None:
        return None
    if 'tail_chain' in spec:
        if hand_bone in ('chen_ear_left', 'chen_ear_right'):
            if part_name.startswith('chen_earring'):   # stiff, it hangs from the foot of the ear
                return [names[hand_bone], names[hand_bone], 0.0]
            return _ear_binding(hand_bone, point[0], y, names)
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
    if ident in ('reimu', 'reimu_face', 'reimu_deibu'):
        cuff_bone = names[f'hand_{side}_{spec["cuff_bone"]}']
        # Paper cuff stays completely rigid on the cuff bone; hair passing through the cuff matches it.
        if part_name.startswith('cuff_'):
            return [cuff_bone, cuff_bone, 0.0]
        if part_name.startswith('lock_tip_') or y < 1.75:
            tuft = spec['tuft']
            return _tuft_binding(tuft, [cuff_bone, tip] + [names[f'hand_{side}_{suf}'] for suf, _ in tuft['joints']], y)
        intervals = _joint_intervals(joints[:-1], chain_ids[:-1], spec['blend_radius'],
                                     cuff_y=4.00, cuff_blend=spec['cuff_blend'])
        for hi, lo, bp, bc in intervals:
            if y >= hi:
                return [bp, bp, 0.0]
            if y >= lo:
                q = _smoothstep((hi - y) / max(1e-6, hi - lo))
                return [bp, bc, round(q, 7)]
        return [cuff_bone, cuff_bone, 0.0]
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
