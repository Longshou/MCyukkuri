"""Fit the selected hair to the rounded body, preserving texture and fringe tips.

Cut existing textured triangles at common horizontal rows before bending them.
The same coordinate mapping applies to overlapping locks and their backing hair,
so the clearance does not detach the ornamented outer strands from the cap.
"""
import math


def fit(elements, ident, config, profile, profile_at, mesh, vertices, atlas_size):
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
    return result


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
