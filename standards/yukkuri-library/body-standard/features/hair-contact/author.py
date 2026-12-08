"""Fit the selected hair to the rounded body, preserving texture and fringe tips.

Cut existing textured triangles at common horizontal rows before bending them.
The same coordinate mapping applies to overlapping locks and their backing hair,
so the clearance does not detach the ornamented outer strands from the cap.
"""
import math


def fit(elements, ident, config, profile, profile_at, mesh, vertices, atlas_size, rig=None):
    rows = sorted(set([p[0] for p in profile] +
                      [i * config['max_strip_height'] for i in range(42)] +
                      [config['deibu_root_start_y'], config['deibu_root_full_y']]))

    def clip(poly, y, above):
        result = []
        for a, b in zip(poly, poly[1:] + poly[:1]):
            inside_a = a[1] >= y if above else a[1] <= y
            inside_b = b[1] >= y if above else b[1] <= y
            if inside_a:
                result.append(a)
            if inside_a != inside_b:
                q = (y - a[1]) / (b[1] - a[1])
                result.append([a[k] + (b[k] - a[k]) * q for k in range(5)])
        return result

    result = []
    for e in elements:
        if e['bone'] == 'rear_hair':
            # Marisa's lower back hem and locks lie on the body-following back
            # hair. No clip poses rear_hair, so they take the same continuous
            # body binding unchanged; held rigid, the walk's rear sway slid the
            # back hair through them.
            e['body_follow'] = True
        if e['bone'] not in ('hair', 'bangs'):
            result.append(e)
            continue
        # No independent hair/bang tracks exist in these frozen rigs. These
        # surfaces now follow the same continuous body binding as their roots.
        source = vertices(e, atlas_size)
        rear_z = max(source[2::8])

        def warp(p):
            x, y, z = p[:3]
            if e['bone'] == 'hair':
                blend = max(0, min(1, (z - config['rear_blend_start']) /
                                      (config['rear_blend_end'] - config['rear_blend_start'])))
                z += blend * max(0, profile_at(y)[1] + config['body_clearance'] -
                                 config['rear_surface_reference'])
            elif ident == 'reimu_deibu' and e['name'].startswith('bang_'):
                height = max(0, min(1, (y - config['deibu_root_start_y']) /
                                       (config['deibu_root_full_y'] - config['deibu_root_start_y'])))
                # Only the rear of the root grows inward; front texture and
                # the lower pointed fringe remain at the selected coordinates.
                front_z = min(source[2::8])
                depth = max(0, min(1, (z - front_z) / max(1e-8, rear_z - front_z)))
                z += height * depth * max(0, config['deibu_root_back_z'] - rear_z)
            return [x, y, z]

        points, triangles, uvs = [], [], []
        for offset in range(0, len(source), 24):
            tri = [source[offset + j * 8:offset + j * 8 + 5] for j in range(3)]
            a = [tri[1][k] - tri[0][k] for k in range(3)]
            b = [tri[2][k] - tri[0][k] for k in range(3)]
            n = [a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0]]
            if sum(n[k] * source[offset + 5 + k] for k in range(3)) < 0:
                tri.reverse()
            lo, hi = min(p[1] for p in tri), max(p[1] for p in tri)
            cuts = [lo] + [y for y in rows if lo + 1e-8 < y < hi - 1e-8] + [hi]
            bands = list(zip(cuts, cuts[1:])) if hi - lo > 1e-8 else [(lo, hi)]
            for low, high in bands:
                poly = clip(clip(tri, low, True), high, False)
                for j in range(1, len(poly) - 1):
                    face = [poly[0], poly[j], poly[j + 1]]
                    xyz = [warp(p) for p in face]
                    u = [xyz[1][k]-xyz[0][k] for k in range(3)]
                    v = [xyz[2][k]-xyz[0][k] for k in range(3)]
                    if math.hypot(u[1]*v[2]-u[2]*v[1], u[2]*v[0]-u[0]*v[2], u[0]*v[1]-u[1]*v[0]) < 1e-9:
                        continue
                    start = len(points)
                    points.extend(xyz)
                    triangles.append((start, start + 1, start + 2))
                    uvs.append([[p[3]*atlas_size, p[4]*atlas_size] for p in face])
        item = mesh(e['name'], points, triangles, uvs)
        item['bone'] = e['bone']
        item['body_follow'] = True
        result.append(item)
    result.extend(forehead_root_caps(ident, config, profile, mesh))
    return braid_plait_root(result, ident, config, mesh, vertices, atlas_size, rig)


def forehead_root_caps(ident, config, profile, mesh):
    """Build closed, horizontally-sliced temple hair caps filling the forehead left/right root hollow.

    Sits behind the outer bangs and inside the hair cap / rear side hair so the swinging sideburn
    root stays seated inside dark hair across all HairSim swing angles without altering the silhouette.
    """
    spec = config.get('forehead_root_caps', {}).get(ident)
    if not spec:
        return []
    y_bot, y_top = spec['y_bottom'], spec['y_top']
    z_front, z_bevel, z_back = spec['z_front'], spec['z_bevel'], spec['z_back']
    x_in_f, x_in_b = spec['x_in_front'], spec['x_in_back']
    x_f_out = spec['x_front_out']
    x_s_bot, x_s_top = spec['x_side_out_bottom'], spec['x_side_out_top']
    u0, v0, u1, v1 = spec['uv']
    step = config['max_strip_height']
    rows = sorted(set([y_bot, y_top] +
                      [p[0] for p in profile if y_bot + 1e-4 < p[0] < y_top - 1e-4] +
                      [i * step for i in range(42) if y_bot + 1e-4 < i * step < y_top - 1e-4]))

    caps = []
    for side_name, sgn in (('left', -1.0), ('right', 1.0)):
        points = []
        ring_vs = []
        for y in rows:
            q = (y - y_bot) / max(1e-8, y_top - y_bot)
            x_s = x_s_bot + (x_s_top - x_s_bot) * q
            # Five-corner convex prism cross-section in X-Z (ordered CCW viewed from +Y for right side).
            ring = [
                [sgn * x_in_f, y, z_front],
                [sgn * x_f_out, y, z_front],
                [sgn * x_s, y, z_bevel],
                [sgn * x_s, y, z_back],
                [sgn * x_in_b, y, z_back],
            ]
            if sgn < 0:
                ring.reverse()
            points.extend(ring)
            # Map v from v0 (top) to v1 (bottom), matching the vertical hair grain of bangs and side hair.
            ring_vs.append(v1 + (v0 - v1) * q)

        n = 5
        center = [sum(p[k] for p in points) / len(points) for k in range(3)]
        triangles = []
        uvs = []

        def add_tri(i0, i1, i2, uv_tri, desired=None):
            a, b, c = points[i0], points[i1], points[i2]
            e1 = [b[k] - a[k] for k in range(3)]
            e2 = [c[k] - a[k] for k in range(3)]
            norm = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
            if math.hypot(*norm) < 1e-9:
                return
            if desired is None:
                out = [(a[k] + b[k] + c[k]) / 3.0 - center[k] for k in range(3)]
            else:
                out = desired
            if sum(norm[k] * out[k] for k in range(3)) < 0:
                triangles.append((i0, i2, i1))
                uvs.append([uv_tri[0], uv_tri[2], uv_tri[1]])
            else:
                triangles.append((i0, i1, i2))
                uvs.append(uv_tri)

        # Side walls between consecutive horizontal rings.
        for j in range(len(rows) - 1):
            base0 = j * n
            base1 = (j + 1) * n
            vb, vt = ring_vs[j], ring_vs[j + 1]
            for i in range(n):
                i_next = (i + 1) % n
                a, b, c, d = base0 + i, base0 + i_next, base1 + i_next, base1 + i
                ua = u0 + (u1 - u0) * (i / n)
                ub = u0 + (u1 - u0) * ((i + 1) / n)
                add_tri(a, b, c, [[ua, vb], [ub, vb], [ub, vt]])
                add_tri(a, c, d, [[ua, vb], [ub, vt], [ua, vt]])

        # Bottom (-Y) and top (+Y) caps (convex 5-gon fan from vertex 0).
        last = (len(rows) - 1) * n
        for k in range(1, n - 1):
            add_tri(0, k, k + 1, [[u0, v1], [u1, v1], [u1, v0]], desired=[0.0, -1.0, 0.0])
            add_tri(last, last + k, last + k + 1, [[u0, v0], [u1, v0], [u1, v1]], desired=[0.0, 1.0, 0.0])

        item = mesh(f'forehead_root_{side_name}', points, triangles, uvs)
        item['bone'] = 'hair'
        item['body_follow'] = True
        caps.append(item)
    return caps


def _smooth(q):
    q = max(0.0, min(1.0, q))
    return q * q * (3 - 2 * q)


def _skin_x(elements, vertices, atlas_size):
    """|x| of the rounded body skin met by a ray from the +x (sign 1) or -x (sign -1) side at height y, depth z."""
    skin = next(e for e in elements if e['name'] == 'rounded_body_surface')
    vv = vertices(skin, atlas_size)
    tris = [[vv[i + 8 * j:i + 8 * j + 3] for j in range(3)] for i in range(0, len(vv), 24)]

    def at(y, z, sign):
        best = None
        for a, b, c in tris:
            if max(sign * a[0], sign * b[0], sign * c[0]) <= 0:
                continue
            e1 = (b[1] - a[1], b[2] - a[2]); e2 = (c[1] - a[1], c[2] - a[2]); d = (y - a[1], z - a[2])
            det = e1[0] * e2[1] - e1[1] * e2[0]
            if abs(det) < 1e-12:
                continue
            u = (d[0] * e2[1] - d[1] * e2[0]) / det; v = (e1[0] * d[1] - e1[1] * d[0]) / det
            if u < -1e-7 or v < -1e-7 or u + v > 1 + 1e-7:
                continue
            x = sign * (a[0] + u * (b[0] - a[0]) + v * (c[0] - a[0]))
            if best is None or x > best:
                best = x
        return best

    def near(y, z, sign):
        for k in range(40):
            x = at(y, z + .1 * k, sign)
            if x is not None:
                return x
        raise ValueError(f'no skin at y={y} z={z}')
    return near


def _loft(mesh, name, rings, uv, sides):
    """Closed loft through horizontal rings of 2*sides points (inner side front-to-back, outer side back-to-front)."""
    m = len(rings[0]); points = [list(p) for r in rings for p in r]
    u0, v0, u1, v1 = uv
    tris, uvs = [], []
    rows = len(rings)
    centers = [[sum(p[k] for p in r) / m for k in range(3)] for r in rings]

    def loop_normal(r):
        return [sum((r[i][(k + 1) % 3] - r[(i + 1) % m][(k + 1) % 3]) * (r[i][(k + 2) % 3] + r[(i + 1) % m][(k + 2) % 3])
                    for i in range(m)) for k in range(3)]

    def add(tri, tuv, flip):
        a, b, c = (points[i] for i in tri)
        e1 = [b[k] - a[k] for k in range(3)]; e2 = [c[k] - a[k] for k in range(3)]
        if math.hypot(e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]) < 1e-9:
            return
        if flip:
            tri = (tri[0], tri[2], tri[1]); tuv = [tuv[0], tuv[2], tuv[1]]
        tris.append(tri); uvs.append(tuv)

    def advance(j):
        d = [centers[j + 1][k] - centers[j][k] for k in range(3)]
        return sum(a * b for a, b in zip(loop_normal(rings[j]), d)) > 0

    for j in range(rows - 1):
        flip = not advance(j)
        va = v0 + (v1 - v0) * j / (rows - 1); vb = v0 + (v1 - v0) * (j + 1) / (rows - 1)
        for i in range(m):
            if i % sides == sides - 1:
                ua = ub = (u0 + u1) / 2
            else:
                ua = u0 + (u1 - u0) * (i % sides) / (sides - 1); ub = u0 + (u1 - u0) * (i % sides + 1) / (sides - 1)
            a, b, c, d = j * m + i, j * m + (i + 1) % m, (j + 1) * m + (i + 1) % m, (j + 1) * m + i
            add((a, b, c), [[ua, va], [ub, va], [ub, vb]], flip)
            add((a, c, d), [[ua, va], [ub, vb], [ua, vb]], flip)
    uc, vc = (u0 + u1) / 2, (v0 + v1) / 2
    for j, flip in ((0, advance(0)), (rows - 1, not advance(rows - 2))):
        c = len(points); points.append(centers[j])
        for i in range(m):
            add((c, j * m + i, j * m + (i + 1) % m), [[uc, vc], [u0, v0], [u1, v0]], flip)
    return mesh(name, points, tris, uvs)


def _plait_cube(spec):
    """Authored cuboid lobe/core continuing the lower braid's exact voxel plait structure and UV cells."""
    cx, cy, cz = spec['center']
    w, h, d = spec['size']
    u0, v0, u1, v1 = spec['uv']
    rot = list(spec.get('rotation', [0, 0, 0]))
    lo = [round(cx - w / 2, 6), round(cy - h / 2, 6), round(cz - d / 2, 6)]
    hi = [round(cx + w / 2, 6), round(cy + h / 2, 6), round(cz + d / 2, 6)]
    origin = [round(cx, 6), round(cy, 6), round(cz, 6)] if any(rot) else [0.0, 0.0, 0.0]
    return {
        'name': spec['name'],
        'type': 'cube',
        'from': lo,
        'to': hi,
        'origin': origin,
        'rotation': rot,
        'box_uv': False,
        'rescale': False,
        'autouv': 0,
        'faces': {f: {'uv': [float(u0), float(v0), float(u1), float(v1)], 'texture': 0}
                  for f in ('north', 'east', 'south', 'west', 'up', 'down')},
        'bone': spec['bone'],
    }


def braid_plait_root(elements, ident, config, mesh, vertices, atlas_size, rig=None):
    """Continue Marisa's plaited voxel braid directly into the side of the head hair under the brim.

    - Flush temple hair shells (`hair_temple_left/right`, bone `hair`, body_follow) fill the bald gap between
      outer bangs and rear side hair without creating any bulge or bun (same idea as Reimu's forehead_root_caps).
    - Upper root parts (`braid_lock_lobe_0`, `braid_lock_root_outer`, `braid_lock_root`, `braid_lock_core`)
      are authored as the same alternating-tilt voxel cuboid lobes and dark inner core as the braid below,
      keeping full braid width and texture into the head hair across every pose with zero hat clip.
    """
    spec = config.get('braid_plait_root', {}).get(ident)
    if isinstance(spec, str):
        spec = config['braid_plait_root'].get(spec)
    if not spec:
        return elements
    if rig is not None and 'pivots' in spec:
        for b in rig['bones']:
            if b['name'] in spec['pivots']:
                b['pivot'] = list(spec['pivots'][b['name']])

    replacements = {p['name']: _plait_cube(p) for p in spec['parts']}
    out = []
    seen = set()
    for e in elements:
        if e['name'] in replacements:
            out.append(replacements[e['name']])
            seen.add(e['name'])
        else:
            out.append(e)
    for name, item in replacements.items():
        if name not in seen:
            out.append(item)

    skin = _skin_x(elements, vertices, atlas_size)
    t = spec['temple']
    sides = t['sides']
    zs = lambda front, back: [front + (back - front) * k / (sides - 1) for k in range(sides)]
    cap_x = t.get('cap_outer_x', 0.0)
    cap_y0, cap_y1 = t.get('cap_blend_y', [8.0, 8.9])
    for side_name, sgn in (('left', -1.0), ('right', 1.0)):
        rings = []
        for y in t['rows']:
            tuck = t['corner'] * _smooth((t['corner_from'] - y) / (t['corner_from'] - t['rows'][-1]))
            z = zs(t['z_front'] + tuck, t['z_back'] - tuck)
            cap_w = _smooth((y - cap_y0) / max(1e-6, cap_y1 - cap_y0)) if cap_x > 0 else 0.0
            def outer_x(q):
                sx = skin(y, q, sgn) + t['thickness']
                if cap_w <= 0:
                    return sx
                # Smoothly meet hair_cap / bang_6 / rear_side_hair at the upper temple (flush, no bulge outside hair_cap).
                # Gently taper slightly wider toward the rear side hair (-1.03) and flush with bang_6 (-4.36).
                z_w = _smooth((q - t['z_front']) / max(1e-6, t['z_back'] - t['z_front']))
                target = cap_x + t.get('cap_rear_extra', 0.0) * z_w
                return max(sx, sx + (target - sx) * cap_w)
            rings.append([[sgn * (skin(y, q, sgn) + t['inset']), y, q] for q in z] +
                         [[sgn * outer_x(q), y, q] for q in reversed(z)])
        item = _loft(mesh, f'hair_temple_{side_name}', rings, t['uv'], sides)
        item['bone'] = 'hair'
        item['body_follow'] = True
        out.append(item)
    return out
