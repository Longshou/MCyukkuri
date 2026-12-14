"""Author the whole-body puff, paired cheeks and selected whole-head motions.

The source rigs remain frozen inputs. Every clip written here is one root
transform (scale, rotation, lift) sampled over time, landed on the floor by
`ground()` so the base never leaves the ground; hair, hat, wings and braid ride
the root. The puff (ぷくー) is a squash and stretch clip: a small inhale squash,
a swell with overshoot, a hold with breathing and a fast tremor, a quick
ぷしゅー deflate squash and a settle. Its phases are fractions of the clip
duration, so `exercise_all` re-uses the same curve for its puff segment. The face comes
from the expression timeline: the angry pouting `puff` face where a model has
that texture, the open-eyed `puff_open` face otherwise. Faces the server sets for
injury (`expression_yield`) win over the timeline.

The puff surface keeps the original body triangles and adds two beveled caps.
The same pressure drives their travel and the blush throughout the swell.
"""
import json, math, runpy, sys
from pathlib import Path
import numpy as np
sys.path.insert(0, str(Path(__file__).resolve().parent))
import braid_chain

LIBRARY = Path(__file__).resolve().parents[3]
TEXTURES = LIBRARY.parents[1]/'src/main/resources/assets/mcyukkuri/textures/entity'


def smooth(x):
    x = max(0, min(1, x))
    return x*x*(3-2*x)


def puff_shape(ident):
    """Body class that sets the swell amplitude: tall beans stay slender, fat deibu stays small."""
    return 'bean' if 'bean' in ident else 'deibu' if 'deibu' in ident else 'standard'


def puff_curve(t, duration, p, shape):
    """Root (scale, rotation) of one puff at time t; every phase is a fraction of the duration."""
    a = p['peak'][shape]; u = t/duration
    scale, pitch, roll = [1., 1., 1.], 0., 0.
    inhale, swell, hold, release = p['inhale_end'], p['swell_end'], p['hold_end'], p['release_end']
    mix = lambda k, w: [1+k[i]*w for i in range(3)]
    if u < inhale:
        q = smooth(u/inhale)
        scale = mix(p['inhale'], q); pitch = -p['pitch_degrees']*q
    elif u < swell:
        q = smooth((u-inhale)/(swell-inhale)); grow = q+p['overshoot']*math.sin(math.pi*q)
        scale = [1+a[i]*grow+p['inhale'][i]*(1-q) for i in range(3)]; pitch = -p['pitch_degrees']*(1-q)
    elif u < hold:
        h = (u-swell)/(hold-swell); ramp = smooth(h/.12)*smooth((1-h)/.12); env = math.sin(math.pi*h)
        breath = p['breath']*math.sin(2*math.pi*p['breath_hz']*t)*ramp
        tremor = p['tremor']*math.sin(2*math.pi*p['tremor_hz']*t)*env
        scale = [1+a[0]*(1+breath)+tremor, 1+a[1]*(1+breath)-tremor*p['tremor_height'], 1+a[2]*(1+breath)+tremor]
        roll = p['roll_degrees']*math.sin(2*math.pi*p['roll_hz']*t)*env
    elif u < release:
        q = smooth((u-hold)/(release-hold))
        scale = [1+a[i]*(1-q)+p['release'][i]*q for i in range(3)]
    else:
        q = smooth((u-release)/(1-release))
        scale = [1+p['release'][i]*(1-q) for i in range(3)]
    return scale, [pitch, 0., roll]


def puff_faces(cfg, ident, start, duration):
    """Face timeline of one puff, in clip time; the server's own face shows before the swell."""
    p = cfg['puff']
    swell = 'puff' if (TEXTURES/ident/'puff.png').exists() else 'puff_open'
    return [[round(start+duration*p['face_swell'], 6), round(start+duration*p['face_deflate'], 6), swell],
            [round(start+duration*p['face_deflate'], 6), round(start+duration, 6), 'puff_open']]


# ------------------------------------------------------------- cheek caps
PREDATORS = ('remilia', 'flandre')
# Exact model ids for the r2 hemisphere pilot; non-pilot forms stay byte-identical
# until user approval of the representative forms.
CHEEK_R2_PILOT = ('reimu', 'marisa')
CHEEK_REF_WIDTH = 12.80


def _cheek_fit_legacy(ident, side):
    """Legacy hand-fitted centre/size retained for non-pilot forms during r2 review."""
    if ident.startswith('house_'):
        return (1.28, 1.69, -1.48), (.265, .27, .32)
    if ident.endswith('_bean'):
        return (2.06, 9.44, -3.772), (.5, .43, .5)
    if ident == 'reimu_deibu':
        return (3.78, 3.33, -4.83), (.94, .85, .90)
    if ident.endswith('_face') and side > 0:
        return (4.16, 3.14, -4.83), (.80, .80, .85)
    return (4.05, 2.65, -4.83), (1, 1, 1)


def cheek_fit(model, side):
    """Derive cheek anchor (blush centre on front skin) and isotropic scale from head width."""
    if isinstance(model, str):
        return _cheek_fit_legacy(model, side)
    verts = np.array(model['vertices']).reshape(-1, 8)
    body = model['parts'][0]
    bpts = verts[body['start']:body['start']+body['count'], :3]
    slot = 'left' if side > 0 else 'right'
    blush = next(p for p in model['parts'] if p['name'] == 'face_blush_'+slot)
    b_raw = verts[blush['start']:blush['start']+blush['count']]
    b_front = b_raw[b_raw[:, 7] < -.15, :3]
    b_pts = b_front if len(b_front) else b_raw[:, :3]
    blush_cx = float(np.abs(b_pts[:, 0]).mean())
    blush_cy = float(b_pts[:, 1].mean())
    body_h = float(bpts[:, 1].max() - bpts[:, 1].min())
    band = bpts[np.abs(bpts[:, 1] - blush_cy) <= max(1.0, .18*body_h)]
    w_band = float(band[:, 0].max() - band[:, 0].min()) if len(band) else float(bpts[:, 0].max() - bpts[:, 0].min())
    scale = w_band / CHEEK_REF_WIDTH
    z_front = float(bpts[:, 2].min())
    y_floor = float(bpts[:, 1].min())
    return (blush_cx, blush_cy, z_front), scale, y_floor


def _ray_front_z(tris, x, y, z_start=-12.0):
    """Nearest +Z ray hit against triangles at (x, y); None if the ray misses."""
    v0, v1, v2 = tris[:, 0], tris[:, 1], tris[:, 2]
    e1, e2 = v1 - v0, v2 - v0
    d = np.array([0.0, 0.0, 1.0])
    h = np.cross(d, e2)
    a = (e1 * h).sum(1)
    m = np.abs(a) > 1e-7
    f = np.zeros_like(a)
    f[m] = 1.0 / a[m]
    s = np.array([x, y, z_start]) - v0
    u = f * (s * h).sum(1)
    q = np.cross(s, e1)
    v = f * (d * q).sum(1)
    t = f * (e2 * q).sum(1)
    hit = m & (u >= -1e-4) & (v >= -1e-4) & (u + v <= 1.0 + 1e-4) & (t > 0.0)
    return None if not hit.any() else float(z_start + t[hit].min())


def _cheek_surface_legacy(model, names):
    """Legacy paired caps A retained byte-identically for non-pilot forms."""
    rings = np.array([
        [(2.18, 3.04, -4.74), (4.7, 3.12, -4.74), (5.3, 2.88, -4.49), (5.1, 1.6, -4.22),
         (3.78, .38, -4), (1.6, .38, -4), (1.4, 1.45, -4.62), (1.4, 2.73, -4.74)],
        [(2.65, 2.91, -5.15), (5.04, 2.98, -5.15), (6.02, 2.68, -5.07), (6.02, 1.74, -5.07),
         (4.85, .94, -4.94), (2.23, .94, -4.94), (1.88, 1.64, -5.16), (1.88, 2.5, -5.16)],
        [(3.25, 2.76, -5.6), (4.92, 2.76, -5.6), (5.38, 2.52, -5.6), (5.38, 1.82, -5.6),
         (4.92, 1.56, -5.6), (3.25, 1.56, -5.6), (2.75, 1.82, -5.6), (2.75, 2.52, -5.6)],
    ])
    triangles = []
    for back, front in zip(rings, rings[1:]):
        for i in range(8):
            triangles.extend([(back[i-1], back[i], front[i-1]), (back[i], front[i], front[i-1])])
    triangles.extend((rings[-1, 0], rings[-1, i], rings[-1, i+1]) for i in range(1, 7))
    parts = {p['name']: i for i, p in enumerate(model['parts'])}
    body = model['parts'][0]
    skin = np.array(model['vertices']).reshape(-1, 8)[body['start']:body['start']+body['count']]
    surfaces = [skin]
    offsets = [np.zeros_like(skin[:, :3])]
    cards = []
    # The rounded skin swatch moves on the larger shell atlas. Sample a texel centre.
    uv = (8.5/128, 56.5/128) if model['house'] or model['id'].endswith('_bean') else skin[0, 3:5]+.5/model['texture_size']
    # The rig names sides in model space, the cards from the front.
    for side, bone, slot in [(-1, 'puff_left', 'right'), (1, 'puff_right', 'left')]:
        center, size = _cheek_fit_legacy(model['id'], side)
        full = (center + (np.array(triangles)[:, ::side] - [4.05, 2.65, -4.83])*size)*[side, 1, 1]
        pivot = model['bones'][names[bone]]['pivot']
        rest = pivot + (full-pivot)*[.57, .55, .1] + [0, 0, .15*size[2]]
        normal = np.cross(rest[:, 1]-rest[:, 0], rest[:, 2]-rest[:, 0])
        normal /= np.linalg.norm(normal, axis=1)[:, None]
        surfaces.append(np.column_stack((rest.reshape(-1, 3), np.tile(uv, (rest.size//3, 1)), normal.repeat(3, axis=0))))
        offsets.append((full-rest).reshape(-1, 3))
        i = parts['face_blush_'+slot]
        cards.append(dict(part_index=i, offsets=[.15*side*size[0], -.54*size[1], -.77*size[2]]*model['parts'][i]['count']))
        # Carry the lower tear edges up and forward over the bevel through
        # the half-pressure dip, leaving the eye end still.
        i = parts['face_tear_'+slot]
        tear = model['parts'][i]
        y = np.array(model['vertices'][tear['start']*8+1:(tear['start']+tear['count'])*8:8])
        lift = np.zeros((len(y), 3))
        lift[:, 1] = np.clip((center[1]+1.35*size[1]-y)*.5, 0, .94*size[1])
        lift[:, 2] = -.65*lift[:, 1]
        cards.append(dict(part_index=i, offsets=lift.round(7).ravel().tolist()))
    corners, indices = np.unique(np.column_stack((np.vstack(surfaces), np.vstack(offsets))), axis=0, return_inverse=True)
    surface = dict(part_index=0, bone=names['root'], vertices=corners[:, :8].round(7).ravel().tolist(),
                   indices=indices.ravel().tolist(), offsets=corners[:, 8:].round(7).ravel().tolist())
    return dict(puff_surface=surface, puff_offsets=cards)


def _r2_dome_facets(body_tris, center, s, y_floor):
    """Build 3-ring x 8-gon broad plump hemisphere in positive-X (+1) coordinates.

    Matches Study A's broad chin-to-eye round cushion and cube-yukkuri bevel
    scale while widening the lower-cheek outline cleanly to x=6.32 (past the
    tapered cheek/chin wall, flush with Reimu's cuffs and Marisa's side locks
    without biting across them at 0 deg) and keeping open-eyed puff_open clear.
    Every Ring 1 -> Ring 2 bevel sits in a uniform 31-38 deg soft spherical
    slope around all 360 deg (level horizontal top arch, gentle inner blend,
    continuous chin transition, +0.80 forward plush cheek pillow).
    """
    bx, by, zf = center
    # Reference standard offsets relative to Reimu/Marisa blush centre (4.08, 2.58, -4.83).
    # Order: clockwise from top-inner, 8 corners per ring (top pair, outer pair, bottom pair, inner pair).
    r0_xy = [
        (-1.88,  0.58), ( 0.77,  0.96), ( 1.27,  0.52), ( 1.12, -1.18),
        ( 0.07, -2.16), (-2.08, -2.16), (-2.63, -1.23), (-2.53,  0.14),
    ]
    r1_xy = [
        (-1.38,  0.48), ( 1.17,  0.70), ( 2.24,  0.17), ( 2.24, -1.06),
        ( 1.07, -1.76), (-1.53, -1.76), (-2.13, -1.06), (-2.03,  0.08),
    ]
    r2_xy = [
        (-0.88,  0.22), ( 0.87,  0.26), ( 1.40,  0.00), ( 1.40, -0.76),
        ( 0.87, -1.10), (-0.88, -1.10), (-1.30, -0.76), (-1.30,  0.00),
    ]
    z1 = zf - 0.29 * s    # -5.12 at s=1
    z2 = zf - 0.80 * s    # -5.63 at s=1 (+0.80 forward of -4.83)

    r0, r1, r2 = [], [], []
    for dx, dy in r0_xy:
        x0 = bx + dx * s
        y0 = max(y_floor + 0.40 * s, by + dy * s)
        zb = _ray_front_z(body_tris, x0, y0)
        assert zb is not None, f'Cheek back rim ({x0:.3f}, {y0:.3f}) missed body surface'
        r0.append((x0, y0, zb + 0.16 * s))
    for dx, dy in r1_xy:
        r1.append((bx + dx * s, max(y_floor + 0.78 * s, by + dy * s), z1))
    for dx, dy in r2_xy:
        r2.append((bx + dx * s, max(y_floor + 1.40 * s, by + dy * s), z2))

    rings = np.array([r0, r1, r2])
    n = len(r0)
    facets_full = []
    for back, front in zip(rings, rings[1:]):
        for i in range(n):
            q = [back[i-1], back[i], front[i], front[i-1]]
            facets_full.append(np.array([(q[0], q[1], q[3]), (q[1], q[2], q[3])]))
    facets_full.append(np.array([(rings[-1, 0], rings[-1, i], rings[-1, i+1]) for i in range(1, n-1)]))

    # Keep buried rest copies inside the flat front interior (z >= zf + 0.13*s).
    # Flat-facet contract: YukkuriModel.HouseNormals, YukkuriModel.AngleNormals
    # and RenderPose.key() group vertices for normal smoothing by round(rest * 1e5).
    # Displacing each facet's buried rest copy by >= 2e-4 toward its facet centroid
    # (plus a deterministic per-facet inward Z step) splits every facet into its own
    # normal group so the cheek dome keeps crisp flat-faceted volume in both the game
    # and offline preview, while full = rest + offset remains exact and watertight.
    anchor = np.array([bx - 0.30 * s, by - 0.22 * s, zf + 0.22 * s])
    ref_ctr = np.array([bx, by - 0.30 * s, zf])
    facets_rest = []
    for f_idx, f_arr in enumerate(facets_full):
        r_arr = anchor + (f_arr - ref_ctr) * [0.42, 0.44, 0.06]
        centroid = r_arr.reshape(-1, 3).mean(0)
        dirs = centroid - r_arr
        norms = np.linalg.norm(dirs, axis=-1, keepdims=True)
        z_bias = np.array([0.0, 0.0, (f_idx + 1) * 4.0e-5 * s])
        r_split = r_arr + (dirs / np.maximum(norms, 1e-6)) * (3.0e-4 * s) + z_bias
        facets_rest.append(r_split)

    # Author-side assertion of the flat-split contract (1e-5 quantization in
    # YukkuriModel.HouseNormals and RenderPose.key) and watertight full mesh.
    by_full = {}
    for f_idx, (f_arr, r_arr) in enumerate(zip(facets_full, facets_rest)):
        r_rounded = np.round(r_arr, 7)
        o_rounded = np.round(f_arr - r_arr, 7)
        rebuilt_full = r_rounded + o_rounded
        for pt in r_rounded.reshape(-1, 3):
            zb = _ray_front_z(body_tris, float(pt[0]), float(pt[1]))
            assert zb is not None and float(pt[2]) > zb + 0.05 * s, f'Rest cheek vertex not buried: {pt} vs body z={zb}'
        for t_i in range(len(f_arr)):
            for c_i in range(3):
                fk = tuple(np.round(f_arr[t_i, c_i], 5))
                rk = tuple(np.round(r_rounded[t_i, c_i] * 1e5).astype(int))
                by_full.setdefault(fk, []).append((f_idx, rk, r_rounded[t_i, c_i], rebuilt_full[t_i, c_i]))
    for fk, entries in by_full.items():
        for i in range(len(entries)):
            fi, rki, ri, fulli = entries[i]
            for j in range(i + 1, len(entries)):
                fj, rkj, rj, fullj = entries[j]
                assert np.linalg.norm(fulli - fullj) < 1e-6, f'Watertight full mismatch at {fk}'
                if fi != fj:
                    assert rki != rkj, f'Rest quantization collision between facets {fi} and {fj} at {fk}'
                    assert np.linalg.norm(ri - rj) > 1e-5, f'Rest facet split <= 1e-5 between {fi} and {fj}'
    return facets_full, facets_rest


def _r2_tear_offsets(tear_raw, side, rest_tris, full_tris, center, s):
    """Carry lower tear rows smoothly over the cheek dome across all puff levels,
    keeping eye-end rows anchored so there is no step at the eyelid."""
    pts = tear_raw[:, :3].copy()
    pts_pos = pts.copy()
    pts_pos[:, 0] *= side
    x_in = float(pts_pos[:, 0].min())
    x_out = float(pts_pos[:, 0].max())
    span_x = max(x_out - x_in, 1e-4)
    # Anchor eye-end strictly at zero above the cheek top (y >= blush_cy + 1.45*s = 4.03 at s=1).
    eye_anchor_y = center[1] + 1.45 * s
    ys = sorted(set(np.round(pts_pos[:, 1], 4)))
    # Rest Z on each row at x_in and x_out (from front-facing vertices).
    front_m = tear_raw[:, 7] < -.15
    row_z = {}
    for y in ys:
        sel = front_m & (np.abs(pts_pos[:, 1] - y) < 1e-3)
        sub = pts_pos[sel] if sel.any() else pts_pos[np.abs(pts_pos[:, 1] - y) < 1e-3]
        row_z[y] = float(sub[:, 2].max())  # conservative (deepest) rest Z on this row
    row_dz_in = {y: 0.0 for y in ys}
    row_dz_out = {y: 0.0 for y in ys}
    clearance = 0.08 * s
    # Compute minimum linear (dz_in, dz_out) per row so every cheek-overlapping sample
    # clears the dome across p in (0.25, 0.5, 0.75, 1.0).
    for y in ys:
        if y >= eye_anchor_y:
            continue
        z0 = row_z[y]
        dz_out = 0.0
        dz_in = 0.0
        for p in (0.25, 0.5, 0.75, 1.0):
            ctris = rest_tris + p * (full_tris - rest_tris)
            zd_out = _ray_front_z(ctris, x_out, y)
            if zd_out is not None:
                dz_out = min(dz_out, (zd_out - clearance - z0) / p)
        for p in (0.25, 0.5, 0.75, 1.0):
            ctris = rest_tris + p * (full_tris - rest_tris)
            for x in np.linspace(max(x_in, center[0] - 2.6 * s), x_out, 16):
                zd = _ray_front_z(ctris, float(x), y)
                if zd is None:
                    continue
                u = (x - x_in) / span_x
                need = (zd - clearance - z0) / p
                cur = (1.0 - u) * dz_in + u * dz_out
                if cur > need:
                    if u < 0.85:
                        dz_in = min(dz_in, (need - u * dz_out) / max(1.0 - u, 1e-4))
                    else:
                        dz_out = min(dz_out, (need - (1.0 - u) * dz_in) / max(u, 1e-4))
        row_dz_in[y] = dz_in
        row_dz_out[y] = dz_out
    # Enforce actual triangle-interior clearance (independent of quad diagonal orientation)
    # across p in (0.5, 0.75, 1.0) while keeping eye-anchor rows strictly at 0.
    front_tris = []
    for ti in range(0, len(pts_pos), 3):
        if front_m[ti]:
            t3 = pts_pos[ti:ti+3]
            if float(t3[:, 1].min()) < eye_anchor_y:
                front_tris.append((t3, [round(float(y), 4) for y in t3[:, 1]],
                                   [float(np.clip((x - x_in) / span_x, 0.0, 1.0)) for x in t3[:, 0]]))
    bary = [(a, b, 1.0 - a - b) for a in (0.0, 0.25, 0.5, 0.75, 1.0)
            for b in (0.0, 0.25, 0.5, 0.75, 1.0) if a + b <= 1.001]
    for _ in range(3):
        for t3, ty_keys, tu in front_tris:
            for a, b, c in bary:
                w = (a, b, c)
                px = a*t3[0, 0] + b*t3[1, 0] + c*t3[2, 0]
                py = a*t3[0, 1] + b*t3[1, 1] + c*t3[2, 1]
                pz = a*t3[0, 2] + b*t3[1, 2] + c*t3[2, 2]
                if px < max(x_in, center[0] - 2.6 * s) or py >= eye_anchor_y:
                    continue
                for p in (0.5, 0.75, 1.0):
                    ctris = rest_tris + p * (full_tris - rest_tris)
                    zd = _ray_front_z(ctris, float(px), float(py))
                    if zd is None:
                        continue
                    cur = sum(w[k] * ((1.0 - tu[k]) * row_dz_in[ty_keys[k]] + tu[k] * row_dz_out[ty_keys[k]]) for k in range(3))
                    need = (zd - clearance - pz) / p
                    if cur > need:
                        free = [k for k in range(3) if ty_keys[k] < eye_anchor_y and w[k] > 1e-4]
                        if not free:
                            continue
                        wsum = sum(w[k] for k in free)
                        delta = (need - cur) / wsum
                        for k in free:
                            yk, uk = ty_keys[k], tu[k]
                            if uk > 0.5:
                                row_dz_out[yk] += delta / uk
                            else:
                                row_dz_in[yk] += delta / max(1.0 - uk, 1e-4)
    off = np.zeros_like(pts)
    for idx, (tx, ty, _) in enumerate(pts_pos):
        yr = round(float(ty), 4)
        u = float(np.clip((tx - x_in) / span_x, 0.0, 1.0))
        off[idx, 2] = (1.0 - u) * row_dz_in[yr] + u * row_dz_out[yr]
    return off


def cheek_surface(model, names):
    """Paired cheek domes on puff clips. Pilot forms (reimu, marisa) build the r2
    4-ring x 12-gon flat-faceted hemisphere; non-pilot forms stay on the legacy cap."""
    if model['id'] not in CHEEK_R2_PILOT:
        return _cheek_surface_legacy(model, names)
    parts = {p['name']: i for i, p in enumerate(model['parts'])}
    body = model['parts'][0]
    skin = np.array(model['vertices']).reshape(-1, 8)[body['start']:body['start']+body['count']]
    body_tris = skin[:, :3].reshape(-1, 3, 3)
    surfaces = [skin]
    offsets = [np.zeros_like(skin[:, :3])]
    cards = []
    # The rounded skin swatch moves on the larger shell atlas. Sample a texel centre.
    uv = (8.5/128, 56.5/128) if model['house'] or model['id'].endswith('_bean') else skin[0, 3:5]+.5/model['texture_size']
    # The rig names sides in model space, the cards from the front.
    for side, bone, slot in [(-1, 'puff_left', 'right'), (1, 'puff_right', 'left')]:
        center, s, y_floor = cheek_fit(model, side)
        # Mirror body_tris into positive-X space for symmetric Ring 0 burial lookup.
        b_pos = body_tris.copy()
        if side < 0:
            b_pos = b_pos[:, ::-1] * [-1.0, 1.0, 1.0]
        facets_full, facets_rest = _r2_dome_facets(b_pos, center, s, y_floor)
        full_pos = np.vstack(facets_full)
        rest_pos = np.vstack(facets_rest)
        full = full_pos[:, ::side] * [side, 1.0, 1.0]
        rest = rest_pos[:, ::side] * [side, 1.0, 1.0]
        normal = np.cross(full[:, 1]-full[:, 0], full[:, 2]-full[:, 0])
        n_len = np.linalg.norm(normal, axis=1)
        assert np.all(n_len > 1e-5), f'Degenerate cheek triangle on {model["id"]} side={side}'
        normal /= n_len[:, None]
        surfaces.append(np.column_stack((rest.reshape(-1, 3), np.tile(uv, (rest.size//3, 1)), normal.repeat(3, axis=0))))
        offsets.append((full-rest).reshape(-1, 3))
        i = parts['face_blush_'+slot]
        cards.append(dict(part_index=i, offsets=[.18*side*s, -.24*s, -.87*s]*model['parts'][i]['count']))
        i = parts['face_tear_'+slot]
        tear = model['parts'][i]
        tear_raw = np.array(model['vertices']).reshape(-1, 8)[tear['start']:tear['start']+tear['count']]
        lift = _r2_tear_offsets(tear_raw, side, rest_pos, full_pos, center, s)
        cards.append(dict(part_index=i, offsets=lift.round(7).ravel().tolist()))
    corners, indices = np.unique(np.column_stack((np.vstack(surfaces), np.vstack(offsets))), axis=0, return_inverse=True)
    surface = dict(part_index=0, bone=names['root'], vertices=corners[:, :8].round(7).ravel().tolist(),
                   indices=indices.ravel().tolist(), offsets=corners[:, 8:].round(7).ravel().tolist())
    return dict(puff_surface=surface, puff_offsets=cards)


# ------------------------------------------------------------- root clips
def state(action, t, duration, cfg, height, angle, shape='standard'):
    scale, rotation, lift = [1., 1., 1.], [0., 0., 0.], 0.
    if action == 'puff':
        scale, rotation = puff_curve(t, duration, cfg['puff'], shape)
    elif action == 'side_bend':
        # Ease through the centre without elongating the top of the head.
        rotation[2] = angle*math.sin(2*math.pi*t/duration)**3
    elif action in ('stretch', 'stretch_shape', 'exercise_vertical'):
        q = math.sin(math.pi*t/duration)**2
        scale = [1-.045*q, 1+cfg['stretch_height']*q, 1-.025*q]
    elif action == 'hop':
        q = t/duration
        if q < .2:
            s = math.sin(math.pi*q/.2)**2
            scale = [1+.075*s, 1-.12*s, 1+.045*s]
        elif q < .8:
            air = (q-.2)/.6
            lift = height*cfg['hop_height_body_ratio']*4*air*(1-air)
            s = math.sin(math.pi*air)
            scale = [1-.025*s, 1+.055*s, 1-.02*s]
        else:
            s = math.sin(math.pi*(q-.8)/.2)**2
            scale = [1+.06*s, 1-.09*s, 1+.035*s]
    elif action == 'exercise_all':
        if t < 2.4:
            return state('exercise_vertical', t, 2.4, cfg, height, angle)
        if t < 4.8:
            return state('side_bend', t-2.4, 2.4, cfg, height, angle)
        if t < 7.2:
            rotation[1] = 18*math.sin(2*math.pi*(t-4.8)/2.4)**3
        elif t < 10.4:
            return state('hop', (t-7.2) % cfg['hop_seconds'], cfg['hop_seconds'], cfg, height, angle)
        elif t < 13.6:
            return state('puff', t-10.4, cfg['exercise_all_puff_seconds'], cfg, height, angle, shape)
    return scale, rotation, lift


def support_part(part):
    """A part that can carry the body on the floor (the clip grounding here, the lore exporter's and motion_gate's contact
    check): not anatomy, not the puff cheeks and not a decal. Face slots and the rump or rear mark are flat texture cards laid
    on the curved skin; their rectangles reach past it with transparent corners, so they would hold the body off the floor."""
    name = part['name']
    return not part.get('anatomy') and not name.startswith(('puff_', 'face_')) and not name.endswith(('_rump_mark', '_rear_mark'))


def painted_points(model, part, alpha_min=1):
    """Corners of the painted (alpha >= alpha_min of 255) texels of a decal card, laid on the card's own triangles: the ink
    that must not cross the floor. A card's transparent rectangle is left out."""
    from PIL import Image
    alpha = np.array(Image.open(TEXTURES/model['id']/'neutral.png').convert('RGBA'))[:, :, 3]
    size = np.array([alpha.shape[1], alpha.shape[0]])
    raw = np.array(model['vertices'][part['start']*8:(part['start']+part['count'])*8], dtype=float).reshape(-1, 8)
    out = []
    for tri in raw.reshape(-1, 3, 8):
        uv = tri[:, 3:5]*size
        lo, hi = np.floor(uv.min(0)).astype(int), np.ceil(uv.max(0)).astype(int)
        (ax, ay), (bx, by), (cx, cy) = uv
        det = (by-cy)*(ax-cx)+(cx-bx)*(ay-cy)
        if abs(det) < 1e-9:
            continue
        for py in range(lo[1], hi[1]):
            for px in range(lo[0], hi[0]):
                if alpha[py, px] < alpha_min:
                    continue
                for qx, qy in ((px, py), (px+1, py), (px, py+1), (px+1, py+1)):
                    w0 = ((by-cy)*(qx-cx)+(cx-bx)*(qy-cy))/det
                    w1 = ((cy-ay)*(qx-cx)+(ax-cx)*(qy-cy))/det
                    w2 = 1-w0-w1
                    if min(w0, w1, w2) >= -1e-6:
                        out.append(w0*tri[0, :3]+w1*tri[1, :3]+w2*tri[2, :3])
    return out


def support_points(model, folded=()):
    """The rest points that carry the body: the vertices of the support parts plus the painted texels of the rump and rear
    marks, so ink never goes below the floor while a card's transparent corners never lift the body."""
    # Tails and wings pinned under a supine body stay folded until it lands on its base.
    if folded:
        from pose_client import compose
        M = np.array(compose(model['bones'], folded, model['clips']['idle']['tracks']))
        raw = np.array(model['vertices']).reshape(-1, 8)
        v = np.c_[raw[:, :3], np.ones(len(raw))]
        a, b, w = np.array(model['weights']).T
        raw[:, :3] = (np.einsum('nij,nj->ni', M[a.astype(int)], v)*(1-w[:, None])
                      + np.einsum('nij,nj->ni', M[b.astype(int)], v)*w[:, None])
        model = dict(model, vertices=raw.ravel())
    points = []
    for part in model['parts']:
        if support_part(part):
            raw = np.array(model['vertices'][part['start']*8:(part['start']+part['count'])*8], dtype=float).reshape(-1, 8)
            points.extend(raw[:, :3])
        elif part['name'].endswith(('_rump_mark', '_rear_mark')):
            points.extend(painted_points(model, part))
    return np.unique(np.array(points), axis=0)


def compile_revision(model, cfg, cache=None):
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    root = names['root']; pivot = model['bones'][root]['pivot']
    assert model['bones'][root]['parent'] == names['world_motion']
    body = []
    for part in model['parts']:
        if 'body_surface' in part['name'] and support_part(part):
            vertices = model['vertices'][part['start']*8:(part['start']+part['count'])*8]
            body.extend(vertices[i:i+3] for i in range(0, len(vertices), 8))
    assert body, model['id']
    height = max(v[1] for v in body)-min(v[1] for v in body)
    points = [tuple(float(x) for x in v) for v in support_points(model)]
    floor = min(v[1] for v in points)
    angle = cfg['shell_side_degrees'] if model['id'] == 'marisa_tsumuri' else cfg['side_degrees']
    shape = puff_shape(model['id'])

    def ground(scale, rot):
        """Root y offset that puts the lowest visible point back on the floor."""
        ry, rz = math.radians(rot[1]), math.radians(rot[2])
        if rot[0] == 0:  # Rz*Ry*S, the form every clip up to v8 used
            row = [math.sin(rz)*math.cos(ry)*scale[0], math.cos(rz)*scale[1], math.sin(rz)*math.sin(ry)*scale[2]]
        else:  # y row of Rz*Ry*Rx*S
            rx = math.radians(rot[0]); sx, cx = math.sin(rx), math.cos(rx)
            row = [math.sin(rz)*math.cos(ry)*scale[0], (math.sin(rz)*math.sin(ry)*sx+math.cos(rz)*cx)*scale[1],
                   (math.sin(rz)*math.sin(ry)*cx-math.cos(rz)*sx)*scale[2]]
        lowest = min(sum(row[k]*(v[k]-pivot[k]) for k in range(3))+pivot[1] for v in points)
        return floor-lowest

    lore_cfg = lore = None
    if cfg.get('lore'):
        lore_cfg = json.loads((LIBRARY/cfg['lore']).read_text(encoding='utf-8'))
        lore = runpy.run_path(str((LIBRARY/cfg['lore']).parent/'author.py'))
    result = {}
    for action in cfg['actions']:
        if cache:
            # The puff stage also adds the lore hair-chain/display tracks and gates below; key it on the
            # lore compiler sections those helpers live in, kept out of the shared cache scope per clip.
            key = cache.key('contact', action, [cfg, lore['shared_fingerprint']() if lore and action == 'puff' else None])
            saved = cache.get(key)
            if saved is not None:
                result[action] = saved
                continue
        duration = {'hop': cfg['hop_seconds'], 'puff': cfg['puff_seconds']}.get(action) or model['clips'][action]['duration']
        step = cfg['puff']['sample_seconds'] if action == 'puff' else cfg['sample_seconds']
        count = math.ceil(duration/step)
        keys = {c: [] for c in ['position', 'rotation', 'scale']}
        times = [duration*i/count for i in range(count+1)]
        for t in times:
            scale, rot, lift = state(action, t, duration, cfg, height, angle, shape)
            pos_ = [0, ground(scale, rot)+lift, 0]
            for c, value in [('position', pos_), ('rotation', rot), ('scale', scale)]:
                keys[c].append([round(t, 8), *[round(x, 7) for x in value]])
        clip = {'duration': duration, 'loop': model['clips'][action]['loop'],
                'tracks': [{'bone': root, 'channel': c, 'keys': k} for c, k in keys.items()]}
        if action == 'puff' and lore and cfg['puff'].get('hair_chain_keys'):
            hc = cfg['puff']['hair_chain_keys']
            if model['id'] not in hc.get('exclude', ()) and lore['appendage_group'](model, 'hand_right')[1] == 'braid_chain':
                spec = dict(hc['hand_right'])
                mscale = hc.get('model_scale', {}).get(model['id'])
                if mscale is not None:
                    for field in ('root_keys', 'drive_keys'):
                        spec[field] = [[t, [v * mscale for v in vec]] for t, vec in spec.get(field, [])]
                c_hc = {'duration': duration, 'loop': clip['loop'], 'settle': 0.22, 'hair_chain_keys': {'hand_right': spec}}
                clip['tracks'] += lore['hair_chain_tracks'](model, times, c_hc, lore_cfg)
                lore['BRAID_KEYS']['continuity'](model, 'puff', clip['tracks'])
                lore['appendage_gate'](model, 'puff', times, clip['tracks'], c_hc, height, lore['TOOLS']['palette'])
        elif action == 'puff' and lore and cfg['puff'].get('display'):
            clip['tracks'] += lore['flourish_tracks'](model, 'puff', times, lore_cfg, {'display': cfg['puff']['display']})
        if action in ('puff', 'exercise_all'):
            start, span = (0, duration) if action == 'puff' else (10.4, cfg['exercise_all_puff_seconds'])
            clip['expression_spans'] = puff_faces(cfg, model['id'], start, span)
            clip['expression_yield'] = cfg['puff']['expression_yield']
        result[action] = clip
        if cache:
            cache.put(key, clip)
    # World-setting motions (v9): new clip names the game selects from everyday behaviors.
    owned = set()
    if lore:
        result.update(lore['compile_clips'](model, lore_cfg, root, ground, height, cache=cache))
        owned = set(lore['TOOLS']['EXPORT_CLIPS'])  # aquatic_tools lays the braid itself in these clips
        # A lore clip whose braid this model lays by key poses (braid_keys.py) keeps them: the follow replaces the chain root.
        keyed = lambda a: a in lore_cfg['clips'] and (
            lore['BRAID_KEYS']['authored'](lore['variant'](lore['resolve'](lore_cfg['clips'], a), model['id']))
            or 'hair_chain_keys' in lore['variant'](lore['resolve'](lore_cfg['clips'], a), model['id']))
        cfg = dict(cfg, braid_follow=dict(cfg['braid_follow'], actions=[a for a in cfg['braid_follow']['actions']+lore_cfg['braid_follow'] if a not in owned and not keyed(a)]))
    if cache:
        # Each follow consumes exactly one clip; preserve the original list order
        # (including repeated actions) and the single final update of result.
        followed = {}
        for action in cfg['braid_follow']['actions']:
            spec = dict(cfg, braid_follow=dict(cfg['braid_follow'], actions=[action]))
            followed.update(cache.memo('follow', action, [spec, result.get(action)],
                                      lambda: braid_follow(model, spec, result)))
        result.update(followed)
        result = {name: cache.memo('chain', name, [cfg['braid_chain'], cfg.get('hair_chain_profiles'), name in owned, clip],
                                  lambda: finish_chain(model, cfg, {name: clip}, owned))[name]
                  for name, clip in result.items()}
    else:
        result.update(braid_follow(model, cfg, result))
        result = finish_chain(model, cfg, result, owned)
    cheeks = {} if model['id'] in PREDATORS else cheek_surface(model, names)
    return {'bone_names': [b['name'] for b in model['bones']], 'clips': result, **cheeks,
            'body_height': height, 'hop_height': height*cfg['hop_height_body_ratio']}


def finish_chain(model, cfg, clips, owned):
    """Shared cheek timing and chain propagation for full and selected-family exports.

    Propagates Marisa's braid chain identically via `cfg['braid_chain']` (skipping `owned` aquatic clips),
    and propagates every other multi-bone hair/tail chain via `cfg['hair_chain_profiles']` whenever the clip
    drives the chain root without already authoring its inner joints.
    """
    # Local travel stays within the fitted caps. Contest intensity scales the
    # whole pair via root, without multiplying the almost-zero idle bone scales.
    if model['id'] not in PREDATORS:
        for action in ('puff', 'exercise_all', 'boat_puff'):
            if action in clips:
                clip = clips[action]
                start, end, _ = clip['expression_spans'][0]
                # Eight ticks on land; the seated puff reaches full size at 0.28 s.
                rise = .28 if action == 'boat_puff' else .4
                clip['puff_envelope'] = [start, end, rise/(end-start)]
        if 'puff_teary' in clips:
            # Match the two swells and the half-pressure dip in the teary puff's swell_keys.
            clips['puff_teary']['puff_envelope'] = [.25, 3.05, .30/2.8, .5, 1/2.8]
    chains = braid_chain.all_chains(model)
    if not chains:
        return clips
    profiles = cfg.get('hair_chain_profiles', {})
    out = {}
    for k, clip in clips.items():
        cur = clip
        for root_name, kind, bones in chains:
            if kind == 'braid':
                if k in owned:
                    continue
                cur = braid_chain.follow(bones, cur, cfg['braid_chain'])
            else:
                prof = profiles.get(kind)
                if prof is not None:
                    cur = braid_chain.follow(bones, cur, prof)
        out[k] = cur
    return out


# ---------------------------------------------------- single braid follow (v8)
def braid_follow(model, cfg, corrected=None):
    """Base clips plus rotation tracks for Marisa's single braid (hand_right).

    The braid is rigid on the head. In the waddle the lower body twists under it, and
    in brace/press the head sinks until the tuft would enter the floor. Each frame the
    braid takes the body twist at its own height (rotation about Y), then the smallest
    outward splay about Z that keeps it no deeper in the skin than at rest and its tip
    above the floor. Clips already corrected here (side bends) are extended, not
    replaced. Peaks are held (also while the chain's lag passes the twist down the
    braid), then blurred, wrapping for looping clips."""
    spec = cfg.get('braid_follow')
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    braid = [i for p in model['parts'] if p['name'].startswith('braid_lock_') for i in range(p['start'], p['start']+p['count'])]
    skin = next((p for p in model['parts'] if 'body_surface' in p['name']), None)
    if not spec or skin is None:
        return {}
    if not braid or 'hand_right' not in names:
        return _hair_follow(model, cfg, corrected)
    hand = names['hand_right']; parent = model['bones'][hand]['parent']; pivot = np.array(model['bones'][hand]['pivot'])
    V = np.array(model['vertices']).reshape(-1, 8)[:, :3]; W = np.array(model['weights'])
    # Only a braid carried by the hand bone swings; skin-following braids (sparse, bean) move with the body.
    carried = {hand}
    for i, b in enumerate(model['bones']):  # the whole braid chain under the hand bone
        if b['parent'] in carried: carried.add(i)
    braid = [i for i in braid if int(W[i][0]) in carried]
    if not braid:
        return _hair_follow(model, cfg, corrected)
    tri = np.arange(skin['start'], skin['start']+skin['count']).reshape(-1, 3)
    points = np.unique(np.round(V[braid], 4), axis=0)

    def euler(r):
        x, y, z = np.radians(r)
        cx, sx, cy, sy, cz, sz = np.cos(x), np.sin(x), np.cos(y), np.sin(y), np.cos(z), np.sin(z)
        return np.array([[cz*cy, cz*sy*sx-sz*cx, cz*sy*cx+sz*sx], [sz*cy, sz*sy*sx+cz*cx, sz*sy*cx-cz*sx], [-sy, cy*sx, cy*cx]])

    def value(keys, t):
        if t <= keys[0][0]: return keys[0][1:]
        for a, b in zip(keys, keys[1:]):
            if t <= b[0]:
                q = (t-a[0])/(b[0]-a[0]) if b[0] > a[0] else 0
                return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]
        return keys[-1][1:]

    def frame(clip, t):
        pose = {}
        for tr in clip['tracks']:
            pose.setdefault(tr['bone'], {})[tr['channel']] = value(tr['keys'], t)
        mats = []
        for i, b in enumerate(model['bones']):
            p = pose.get(i, {}); m = np.eye(4); s = np.array(p.get('scale', [1, 1, 1]))
            m[:3, :3] = euler(p.get('rotation', [0, 0, 0]))*s; pv = np.array(b['pivot'])
            m[:3, 3] = pv+np.array(p.get('position', [0, 0, 0]))-m[:3, :3]@pv
            mats.append(mats[b['parent']]@m if b['parent'] >= 0 else m)
        return pose, np.array(mats)

    def skin_at(mats):
        hv = np.c_[V, np.ones(len(V))]; a, b, q = W[:, 0].astype(int), W[:, 1].astype(int), W[:, 2:3]
        pa = np.einsum('nij,nj->ni', mats[a], hv)[:, :3]; pb = np.einsum('nij,nj->ni', mats[b], hv)[:, :3]
        return (pa*(1-q)+pb*q)[tri]

    def depth(P, T):
        """Deepest penetration of points into the (outward-wound) skin, by nearest face."""
        A, B, C = T[:, 0], T[:, 1], T[:, 2]; n = np.cross(B-A, C-A); n /= np.linalg.norm(n, axis=1, keepdims=True)+1e-12
        centre = (A+B+C)/3; d = np.linalg.norm(P[:, None]-centre[None], axis=-1); j = d.argmin(1)
        return float(np.max(-((P-centre[j])*n[j]).sum(-1)*(d[np.arange(len(P)), j] < spec['near'])))

    def braid_at(mats, y, z):
        R = euler([0, y, z]); local = (points-pivot)@R.T+pivot
        return (mats[parent]@np.c_[local, np.ones(len(local))].T).T[:, :3]

    rest_pose, rest_mats = frame(model['clips']['idle'], 0)
    rest_skin = skin_at(rest_mats); probe = (rest_skin[:, 1]-rest_skin[:, 0]).sum(0)
    # Orient faces outward once, from the rest pose.
    nn = np.cross(rest_skin[:, 1]-rest_skin[:, 0], rest_skin[:, 2]-rest_skin[:, 0]); cc = rest_skin.mean(1)
    if (nn*(cc-np.c_[np.zeros(len(cc)), cc[:, 1], np.zeros(len(cc))])).sum(-1).mean() < 0:
        tri = tri[:, ::-1]; rest_skin = rest_skin[:, ::-1]
    baseline = depth(braid_at(rest_mats, 0, 0), rest_skin)
    slices = [(i, b['pivot'][1]) for i, b in enumerate(model['bones']) if b['name'].startswith('soft_head_slice_')]
    span = (points[:, 1].min(), points[:, 1].max())
    out = {}
    for action in spec['actions']:
        clip = (corrected or {}).get(action) or model['clips'].get(action)
        if not clip or any(tr['bone'] == hand and tr['channel'] == 'rotation' for tr in clip['tracks']): continue
        count = math.ceil(clip['duration']/spec['sample_seconds']); times = [clip['duration']*i/count for i in range(count+1)]
        ys, zs = [], []
        for t in times:
            pose, mats = frame(clip, t)
            twist = [pose.get(i, {}).get('rotation', [0, 0, 0])[1] for i, y in slices if span[0] <= y <= span[1]]
            y = float(np.mean(twist)) if twist else 0.0
            T = skin_at(mats); z = 0.0
            while z < spec['max_splay_degrees']:
                P = braid_at(mats, y, z)
                if depth(P, T) <= baseline+spec['skin_tolerance'] and P[:, 1].min() >= spec['floor_clearance']: break
                z += spec['step_degrees']
            ys.append(y); zs.append(z)
        if max(zs) < 1 and max(abs(v) for v in ys) < 1:
            continue
        # The splay is held while the lagging braid chain (braid_chain.follow) passes the same twist.
        chain = braid_chain.chain(names); lag = braid_chain.phase(cfg['braid_chain'], len(chain)-1) if chain else 0
        k = max(1, round((spec['smooth_seconds']+lag)/spec['sample_seconds']))
        def held(values):
            v = np.array(values); m = len(v)
            idx = lambda j: j % (m-1) if clip['loop'] else min(max(j, 0), m-1)
            peak = np.array([max(v[idx(j+o)] for o in range(-k, k+1)) for j in range(m)])
            return [float(np.mean([peak[idx(j+o)] for o in range(-k, k+1)])) for j in range(m)]
        zs = held(zs)
        keys = [[round(t, 8), 0, round(y, 5), round(z, 5)] for t, y, z in zip(times, ys, zs)]
        if clip['loop']: keys[-1][2:] = keys[0][2:]
        out[action] = dict(clip, tracks=[tr for tr in clip['tracks'] if tr['bone'] != hand]+[{'bone': hand, 'channel': 'rotation', 'keys': keys}])
    return out


_HAIR_FOLLOW_CACHE = {}


def _hair_follow(model, cfg, corrected=None):
    """Non-Marisa hanging hair follow: body-twist tracking + minimal outward splay to clear skin & floor.

    When a model's hair root sits close to headwear (Patchouli's bonnet) and the tips reach the floor,
    root splay is capped at `max_root_splay` and remaining floor contact is resolved by smoothly draping
    the lower chain joints outward instead of lifting the root into the hat."""
    hf = cfg.get('hair_follow')
    actions = cfg.get('braid_follow', {}).get('actions', [])
    if not hf or not actions or model.get('house'):
        return {}

    def euler(r):
        x, y, z = np.radians(r)
        cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
        return np.array([[cz*cy, cz*sy*sx-sz*cx, cz*sy*cx+sz*sx], [sz*cy, sz*sy*sx+cz*cx, sz*sy*cx-cz*sx], [-sy, cy*sx, cy*cx]])

    def value(keys, t):
        if t <= keys[0][0]: return keys[0][1:]
        for a, b in zip(keys, keys[1:]):
            if t <= b[0]:
                q = (t-a[0])/(b[0]-a[0]) if b[0] > a[0] else 0
                return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]
        return keys[-1][1:]

    def skin_meta(T):
        A, B, C = T[:, 0], T[:, 1], T[:, 2]
        n = np.cross(B-A, C-A); n /= np.linalg.norm(n, axis=1, keepdims=True)+1e-12
        return (A+B+C)/3, n

    near_sq = float(hf['near']) ** 2
    pad = float(hf['near']) + 2.5

    def depth(P, ctr, normals):
        if len(ctr) == 0:
            return 0.0
        diff = P[:, None, :] - ctr[None, :, :]
        d2 = (diff * diff).sum(-1)
        j = d2.argmin(1)
        idx = np.arange(len(P))
        return float(np.max(-((P-ctr[j])*normals[j]).sum(-1)*(d2[idx, j] < near_sq)))

    cache_key = (id(model), model['id'])
    prep = _HAIR_FOLLOW_CACHE.get(cache_key)
    if prep is None:
        names = {b['name']: i for i, b in enumerate(model['bones'])}
        skin = next((p for p in model['parts'] if 'body_surface' in p['name']), None)
        if skin is None:
            _HAIR_FOLLOW_CACHE[cache_key] = False
            return {}
        V = np.array(model['vertices']).reshape(-1, 8)[:, :3]
        W = np.array(model['weights'])
        tri = np.arange(skin['start'], skin['start']+skin['count']).reshape(-1, 3)
        cap = hf.get('model_caps', {}).get(model['id'], {})
        max_root = float(cap.get('max_root_splay', hf['max_splay_degrees']))
        drape_axis = cap.get('floor_drape_axis', 'z')
        drape_suffixes = cap.get('floor_drape_bones', [])
        drape_weights = cap.get('floor_drape_weights', [])
        max_drape = float(cap.get('max_floor_drape', 0.0))
        chain_by_root = {r: (kind, bones) for r, kind, bones in braid_chain.all_chains(model)}
        profiles = cfg.get('hair_chain_profiles', {})
        sides = []
        for bone_name, side in (('hand_right', 1), ('hand_left', -1)):
            if bone_name not in names:
                continue
            hand = names[bone_name]
            carried = {hand}
            for i, b in enumerate(model['bones']):
                if b['parent'] in carried:
                    carried.add(i)
            verts = [i for p in model['parts']
                     if 'body_surface' not in p['name'] and not p.get('anatomy') and not p['name'].startswith('face_')
                     for i in range(p['start'], p['start']+p['count'])
                     if int(W[i][0]) in carried]
            if not verts:
                continue
            _, uniq_idx = np.unique(np.round(V[verts], 3), axis=0, return_index=True)
            uverts = [verts[i] for i in sorted(uniq_idx)]
            if len(uverts) > 72:
                pts_u = V[uverts]
                keep = set(np.argsort(pts_u[:, 1])[:16].tolist())
                keep.update(np.argsort(np.abs(pts_u[:, 0]))[:16].tolist())
                step = max(1, len(uverts) // 48)
                keep.update(range(0, len(uverts), step))
                uverts = [uverts[i] for i in sorted(keep)]
            pts_u = V[uverts]
            low_verts = [uverts[i] for i in np.argsort(pts_u[:, 1])[:16]]
            ch_info = chain_by_root.get(bone_name)
            ch_bones = ch_info[1] if ch_info else None
            ch_prof = profiles.get(ch_info[0]) if ch_info else None
            drape_ids = [names[f'{bone_name}_{s}'] for s in drape_suffixes if f'{bone_name}_{s}' in names] if drape_suffixes else []
            sides.append({
                'name': bone_name, 'side': side, 'hand': hand,
                'parent': model['bones'][hand]['parent'], 'pivot': np.array(model['bones'][hand]['pivot'], float),
                'verts': uverts, 'low_verts': low_verts, 'points': V[uverts],
                'chain': ch_bones, 'lag': braid_chain.phase(ch_prof, len(ch_bones)-1) if (ch_bones and ch_prof) else 0.0,
                'drape_ids': drape_ids,
            })
        if not sides:
            _HAIR_FOLLOW_CACHE[cache_key] = False
            return {}
        skin_verts = np.unique(tri)
        skin_map = np.empty(len(V), dtype=int); skin_map[skin_verts] = np.arange(len(skin_verts))
        tri_local = skin_map[tri]
        hv_skin = np.c_[V[skin_verts], np.ones(len(skin_verts))]
        wa_skin, wb_skin, wq_skin = W[skin_verts, 0].astype(int), W[skin_verts, 1].astype(int), W[skin_verts, 2:3]
        rest_skin = V[skin_verts][tri_local]
        nn = np.cross(rest_skin[:, 1]-rest_skin[:, 0], rest_skin[:, 2]-rest_skin[:, 0]); cc = rest_skin.mean(1)
        if (nn*(cc-np.c_[np.zeros(len(cc)), cc[:, 1], np.zeros(len(cc))])).sum(-1).mean() < 0:
            tri_local = tri_local[:, ::-1]; rest_skin = rest_skin[:, ::-1]
        rest_ctr, rest_n = skin_meta(rest_skin)
        for sinfo in sides:
            P0 = sinfo['points']
            lo_b, hi_b = P0.min(0) - pad, P0.max(0) + pad
            mask0 = ((rest_ctr >= lo_b) & (rest_ctr <= hi_b)).all(1)
            sinfo['baseline'] = depth(P0, rest_ctr[mask0], rest_n[mask0])
            sinfo['rest_min_y'] = float(P0[:, 1].min())
            sinfo['floor_target'] = min(hf['floor_clearance'], max(0.0, sinfo['rest_min_y']))
            sinfo['span'] = (sinfo['points'][:, 1].min(), sinfo['points'][:, 1].max())
            sinfo['rest_mask'] = mask0
        prep = {
            'V': V, 'W': W, 'sides': sides, 'max_root': max_root, 'drape_axis': drape_axis, 'drape_weights': drape_weights, 'max_drape': max_drape,
            'tri_local': tri_local, 'hv_skin': hv_skin, 'wa_skin': wa_skin, 'wb_skin': wb_skin, 'wq_skin': wq_skin,
            'rest_ctr': rest_ctr, 'rest_n': rest_n,
            'root': names.get('root', -1), 'root_pivot': np.array(model['bones'][names['root']]['pivot'], float) if 'root' in names else np.zeros(3),
            'slices': [(i, b['pivot'][1]) for i, b in enumerate(model['bones']) if b['name'].startswith('soft_head_slice_')],
        }
        _HAIR_FOLLOW_CACHE[cache_key] = prep
    if prep is False:
        return {}

    V, W, sides = prep['V'], prep['W'], prep['sides']
    max_root, drape_axis, drape_weights, max_drape = prep['max_root'], prep['drape_axis'], prep['drape_weights'], prep['max_drape']
    tri_local, hv_skin = prep['tri_local'], prep['hv_skin']
    wa_skin, wb_skin, wq_skin = prep['wa_skin'], prep['wb_skin'], prep['wq_skin']
    rest_ctr, rest_n, root_idx, root_pivot, slices = prep['rest_ctr'], prep['rest_n'], prep['root'], prep['root_pivot'], prep['slices']

    def frame_full(clip, t):
        pose = {}
        for tr in clip['tracks']:
            pose.setdefault(tr['bone'], {})[tr['channel']] = value(tr['keys'], t)
        mats = []
        for i, b in enumerate(model['bones']):
            p = pose.get(i, {}); m = np.eye(4); s = np.array(p.get('scale', [1, 1, 1]))
            m[:3, :3] = euler(p.get('rotation', [0, 0, 0]))*s; pv = np.array(b['pivot'])
            m[:3, 3] = pv+np.array(p.get('position', [0, 0, 0]))-m[:3, :3]@pv
            mats.append(mats[b['parent']]@m if b['parent'] >= 0 else m)
        return pose, np.array(mats)

    def frame_root_only(clip, t):
        p = {}
        for tr in clip['tracks']:
            if tr['bone'] == root_idx:
                p[tr['channel']] = value(tr['keys'], t)
        m = np.eye(4); s = np.array(p.get('scale', [1, 1, 1]))
        m[:3, :3] = euler(p.get('rotation', [0, 0, 0]))*s
        m[:3, 3] = root_pivot + np.array(p.get('position', [0, 0, 0])) - m[:3, :3]@root_pivot
        return m

    def skin_at(mats):
        pa = np.einsum('nij,nj->ni', mats[wa_skin], hv_skin)[:, :3]
        pb = np.einsum('nij,nj->ni', mats[wb_skin], hv_skin)[:, :3]
        return (pa*(1-wq_skin)+pb*wq_skin)[tri_local]

    def lock_at_mat(parent_m, sinfo, y, z_signed):
        R = euler([0, y, z_signed]); local = (sinfo['points']-sinfo['pivot'])@R.T+sinfo['pivot']
        return local @ parent_m[:3, :3].T + parent_m[:3, 3]

    def chain_posed_min_y(parent_m, sinfo, y, z_signed, drape_ang):
        """Evaluate world min-Y of the lowest lock vertices with root [0, y, z_signed] and lower drape joints."""
        overrides = {sinfo['hand']: [0., y, z_signed]}
        for bid, w in zip(sinfo['drape_ids'], drape_weights):
            if drape_axis == 'x':
                overrides[bid] = [drape_ang * w, 0., 0.]
            else:
                overrides[bid] = [0., 0., sinfo['side'] * drape_ang * w]
        c_mats = {}
        for idx_in, bi in enumerate(sinfo['chain']):
            b = model['bones'][bi]
            m = np.eye(4)
            rot = overrides.get(bi, [0., 0., 0.])
            m[:3, :3] = euler(rot); pv = np.array(b['pivot'])
            m[:3, 3] = pv - m[:3, :3]@pv
            pm = parent_m if idx_in == 0 else c_mats[b['parent']]
            c_mats[bi] = pm @ m
        # Bones hung under the chain (the lock's tuft bones) carry their vertices with it.
        for i, b in enumerate(model['bones']):
            if i not in c_mats and b['parent'] in c_mats:
                c_mats[i] = c_mats[b['parent']]
        u = sinfo['verts'] if drape_axis == 'x' else sinfo['low_verts']
        pts = V[u]
        out_y = np.empty(len(u), float)
        for k, vi in enumerate(u):
            a, b_idx, q = int(W[vi, 0]), int(W[vi, 1]), float(W[vi, 2])
            ma = c_mats.get(a, parent_m); mb = c_mats.get(b_idx, parent_m)
            ya = float(ma[1, :3] @ pts[k] + ma[1, 3])
            yb = float(mb[1, :3] @ pts[k] + mb[1, 3])
            out_y[k] = ya*(1-q) + yb*q
        return float(out_y.min())

    out = {}
    for action in actions:
        clip = (corrected or {}).get(action) or model['clips'].get(action)
        if not clip:
            continue
        authored_rot = {tr['bone'] for tr in clip['tracks'] if tr['channel'] == 'rotation'}
        active_sides = [s for s in sides if s['hand'] not in authored_rot]
        if not active_sides:
            continue
        track_bones = {tr['bone'] for tr in clip['tracks']}
        root_only = root_idx >= 0 and track_bones.issubset({root_idx})
        count = math.ceil(clip['duration']/hf['sample_seconds'])
        times = [clip['duration']*i/count for i in range(count+1)]
        if root_only:
            root_mats = [frame_root_only(clip, t) for t in times]
        else:
            frames = [frame_full(clip, t) for t in times]
            skins = [skin_meta(skin_at(mats)) for _, mats in frames]
        new_tracks = []
        replaced_bones = set()
        for sinfo in active_sides:
            side = sinfo['side']
            use_drape = bool(sinfo['drape_ids'] and max_drape > 0)
            ys, zs, drapes = [], [], []
            if root_only:
                rc = rest_ctr[sinfo['rest_mask']]; rn = rest_n[sinfo['rest_mask']]
                for M in root_mats:
                    A = M[:3, :3]; tvec = M[:3, 3]
                    sub_c = rc @ A.T + tvec
                    inv_AT = np.linalg.inv(A).T
                    sub_n = rn @ inv_AT.T
                    sub_n /= np.linalg.norm(sub_n, axis=1, keepdims=True) + 1e-12
                    P0 = lock_at_mat(M, sinfo, 0.0, 0.0)
                    def root_ok(z_try, P_pre=None):
                        P = P_pre if P_pre is not None else lock_at_mat(M, sinfo, 0.0, side*z_try)
                        if not use_drape and P[:, 1].min() < sinfo['floor_target']:
                            return False
                        return depth(P, sub_c, sub_n) <= sinfo['baseline'] + hf['skin_tolerance']
                    if root_ok(0.0, P0):
                        z = 0.0
                    else:
                        step = hf['step_degrees']; hi_s = int(math.ceil(max_root / step)); lo_s = 1
                        while lo_s < hi_s:
                            mid = (lo_s + hi_s) // 2
                            if root_ok(mid * step): hi_s = mid
                            else: lo_s = mid + 1
                        z = min(max_root, hi_s * step)
                    d_ang = 0.0
                    if use_drape and chain_posed_min_y(M, sinfo, 0.0, side*z, 0.0) < sinfo['floor_target']:
                        lo_d, hi_d = 1, int(math.ceil(max_drape / 2.0))
                        while lo_d < hi_d:
                            mid = (lo_d + hi_d) // 2
                            if chain_posed_min_y(M, sinfo, 0.0, side*z, mid*2.0) >= sinfo['floor_target']: hi_d = mid
                            else: lo_d = mid + 1
                        d_ang = min(max_drape, hi_d * 2.0)
                    ys.append(0.0); zs.append(z); drapes.append(d_ang)
            else:
                for (pose, mats), (ctr, normals) in zip(frames, skins):
                    twist = [pose.get(i, {}).get('rotation', [0, 0, 0])[1] for i, yy in slices if sinfo['span'][0] <= yy <= sinfo['span'][1]]
                    y = float(np.mean(twist)) if twist else 0.0
                    pm = mats[sinfo['parent']]
                    P0 = lock_at_mat(pm, sinfo, y, 0.0)
                    lo_b, hi_b = P0.min(0) - pad, P0.max(0) + pad
                    mask = ((ctr >= lo_b) & (ctr <= hi_b)).all(1)
                    sub_c, sub_n = ctr[mask], normals[mask]
                    def root_ok(z_try, P_pre=None):
                        P = P_pre if P_pre is not None else lock_at_mat(pm, sinfo, y, side*z_try)
                        if not use_drape and P[:, 1].min() < sinfo['floor_target']:
                            return False
                        return depth(P, sub_c, sub_n) <= sinfo['baseline'] + hf['skin_tolerance']
                    if root_ok(0.0, P0):
                        z = 0.0
                    else:
                        step = hf['step_degrees']; hi_s = int(math.ceil(max_root / step)); lo_s = 1
                        while lo_s < hi_s:
                            mid = (lo_s + hi_s) // 2
                            if root_ok(mid * step): hi_s = mid
                            else: lo_s = mid + 1
                        z = min(max_root, hi_s * step)
                    d_ang = 0.0
                    if use_drape and chain_posed_min_y(pm, sinfo, y, side*z, 0.0) < sinfo['floor_target']:
                        lo_d, hi_d = 1, int(math.ceil(max_drape / 2.0))
                        while lo_d < hi_d:
                            mid = (lo_d + hi_d) // 2
                            if chain_posed_min_y(pm, sinfo, y, side*z, mid*2.0) >= sinfo['floor_target']: hi_d = mid
                            else: lo_d = mid + 1
                        d_ang = min(max_drape, hi_d * 2.0)
                    ys.append(y); zs.append(z); drapes.append(d_ang)
            if max(zs) < 1 and max(abs(v) for v in ys) < 1 and max(drapes) < 1:
                continue
            k = max(1, round((hf['smooth_seconds']+sinfo['lag'])/hf['sample_seconds']))
            def held(values):
                v = np.array(values); m = len(v)
                idx = lambda j: j % (m-1) if clip['loop'] else min(max(j, 0), m-1)
                peak = np.array([max(v[idx(j+o)] for o in range(-k, k+1)) for j in range(m)])
                return [float(np.mean([peak[idx(j+o)] for o in range(-k, k+1)])) for j in range(m)]
            zs = held(zs)
            keys = [[round(t, 8), 0, round(y, 5), round(side*z, 5)] for t, y, z in zip(times, ys, zs)]
            if clip['loop']: keys[-1][2:] = keys[0][2:]
            replaced_bones.add(sinfo['hand'])
            new_tracks.append({'bone': sinfo['hand'], 'channel': 'rotation', 'keys': keys})
            if max(drapes) >= 1.0:
                drapes = held(drapes)
                for bid, w in zip(sinfo['drape_ids'], drape_weights):
                    if drape_axis == 'x':
                        dkeys = [[round(t, 8), round(d*w, 5), 0, 0] for t, d in zip(times, drapes)]
                    else:
                        dkeys = [[round(t, 8), 0, 0, round(side*d*w, 5)] for t, d in zip(times, drapes)]
                    if clip['loop']: dkeys[-1][1:] = dkeys[0][1:]
                    replaced_bones.add(bid)
                    new_tracks.append({'bone': bid, 'channel': 'rotation', 'keys': dkeys})
        if new_tracks:
            out[action] = dict(clip, tracks=[tr for tr in clip['tracks'] if tr['bone'] not in replaced_bones] + new_tracks)
    return out
