"""Author the direction-first adult Remilia redesign draft strictly inside drafts/predator-redesign/.

Builds unified pixel-voxel bob hair & hugging bangs (matching the land standard), a plush
volumetric ruffled pink mob cap with grand crimson back bow, sculpted 3D cambered bat wings
seated flush on the upper-rear back, ruby-crimson eyes, and native 14x12 integrated vampire
fang mouth parts obeying face_palette.py and Rule E10.

Writes ONLY under standards/yukkuri-library/drafts/predator-redesign/output/ (never touches
subspecies/predator/assembled/ or src/main/resources/).
"""
from pathlib import Path
import base64
import copy
import hashlib
import json
import math
import sys
import uuid
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
sys.path[:0] = [
    str(LIB / 'subspecies/predator'),
    str(LIB / 'ecology/house-yukkuri'),
    str(LIB),
    str(LIB / 'tools'),
]
import face_palette as fp  # noqa: E402
from mesh_geometry import mesh, vertices  # noqa: E402
from species_geometry import body as build_body, ring_surface, tube  # noqa: E402
from author_species import skin_shift, tease_moves, mantle_moves  # noqa: E402


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8-sig'))


def save_json(path, data, pretty=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(
        data, ensure_ascii=False,
        indent=2 if pretty else None,
        separators=None if pretty else (',', ':'),
        allow_nan=False,
    ) + ('\n' if pretty else '')
    path.write_text(text, encoding='utf-8', newline='\n')


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def clamp(v, lo, hi):
    return max(lo, min(hi, v))


# ---------------------------------------------------------------------------
# Atlas layout (256x256, zero overlap with standard 0..128 face quadrant)
# ---------------------------------------------------------------------------
SWATCH_BOXES = {
    'skin':               (128, 0, 144, 16),
    'hair':               (144, 0, 160, 16),
    'hair_light':         (160, 0, 176, 16),
    'hair_dark':          (176, 0, 192, 16),
    'hair_deep':          (192, 0, 208, 16),
    'cap':                (128, 16, 144, 32),
    'cap_light':          (144, 16, 160, 32),
    'cap_shade':          (160, 16, 176, 32),
    'cap_deep':           (176, 16, 192, 32),
    'ribbon':             (192, 16, 208, 32),
    'ribbon_light':       (208, 16, 224, 32),
    'ribbon_dark':        (224, 16, 240, 32),
    'wing_bone':          (128, 32, 144, 48),
    'wing_bone_light':    (144, 32, 160, 48),
    'wing_bone_dark':     (160, 32, 176, 48),
}
WING_MEMBRANE_UV = (128, 64, 192, 128)
CAP_DOME_UV = (192, 64, 256, 128)


def swatch_uv(key, inset=0.5):
    u0, v0, u1, v1 = SWATCH_BOXES[key]
    return [u0 + inset, v0 + inset, u1 - inset, v1 - inset]


def swatch_center(key):
    u0, v0, u1, v1 = SWATCH_BOXES[key]
    return [(u0 + u1) * 0.5, (v0 + v1) * 0.5]


def _mix(c0, c1, t):
    return tuple(round(a + (b - a) * t) for a, b in zip(c0, c1)) + (255,)


def paint_pixel_swatches(atlas, pal):
    """Paint crisp Minecraft/Hakkei-style 16x16 pixel-art material swatches and 64x64 tiles."""
    px = atlas.load()

    def fill_box(key, rgb):
        u0, v0, u1, v1 = SWATCH_BOXES[key]
        col = (*rgb, 255)
        for y in range(v0, v1):
            for x in range(u0, u1):
                px[x, y] = col

    def paint_hair_tile(key, base_rgb, hi_rgb, sh_rgb):
        """16x16 vertical-strand hair swatch matching Reimu/Alice/Marisa's exact pixel-art idiom."""
        u0, v0, u1, v1 = SWATCH_BOXES[key]
        c_base = (*base_rgb, 255)
        c_hi = _mix(base_rgb, hi_rgb, 0.52)
        c_sh = _mix(base_rgb, sh_rgb, 0.42)
        for dy in range(16):
            for dx in range(16):
                col = c_base
                # Subtle staggered vertical strand highlights & shadows (matches alice.png / reimu.png).
                if (dx in (2, 3) and 2 <= dy <= 6) or (dx in (9, 10) and 8 <= dy <= 13) or (dx == 14 and 3 <= dy <= 7):
                    col = c_hi
                elif (dx == 6 and 4 <= dy <= 11) or (dx == 12 and 1 <= dy <= 8) or (dx == 0 and 9 <= dy <= 14):
                    col = c_sh
                px[u0 + dx, v0 + dy] = col

    def paint_cloth_tile(key, base_rgb, hi_rgb, sh_rgb):
        """16x16 soft cotton/satin swatch with subtle woven vertical folds."""
        u0, v0, u1, v1 = SWATCH_BOXES[key]
        c_base = (*base_rgb, 255)
        c_hi = _mix(base_rgb, hi_rgb, 0.45)
        c_sh = _mix(base_rgb, sh_rgb, 0.35)
        for dy in range(16):
            for dx in range(16):
                if dx in (3, 4, 11, 12) and 1 <= dy <= 14:
                    col = c_hi
                elif dx in (7, 15) and 2 <= dy <= 13:
                    col = c_sh
                else:
                    col = c_base
                px[u0 + dx, v0 + dy] = col

    fill_box('skin', pal['skin'])
    paint_hair_tile('hair', pal['hair'], pal['hair_light'], pal['hair_dark'])
    paint_hair_tile('hair_light', pal['hair_light'], [232, 240, 252], pal['hair'])
    paint_hair_tile('hair_dark', pal['hair_dark'], pal['hair'], pal['hair_deep'])
    paint_hair_tile('hair_deep', pal['hair_deep'], pal['hair_dark'], [72, 92, 138])

    paint_cloth_tile('cap', pal['cap'], pal['cap_light'], pal['cap_shade'])
    paint_cloth_tile('cap_light', pal['cap_light'], [255, 242, 247], pal['cap'])
    paint_cloth_tile('cap_shade', pal['cap_shade'], pal['cap'], pal['cap_deep'])
    paint_cloth_tile('cap_deep', pal['cap_deep'], pal['cap_shade'], [164, 96, 126])

    paint_cloth_tile('ribbon', pal['ribbon'], pal['ribbon_light'], pal['ribbon_dark'])
    paint_cloth_tile('ribbon_light', pal['ribbon_light'], [246, 118, 138], pal['ribbon'])
    paint_cloth_tile('ribbon_dark', pal['ribbon_dark'], pal['ribbon'], [96, 14, 30])

    paint_cloth_tile('wing_bone', pal['wing_bone'], pal['wing_bone_light'], pal['wing_bone_dark'])
    paint_cloth_tile('wing_bone_light', pal['wing_bone_light'], [188, 152, 208], pal['wing_bone'])
    paint_cloth_tile('wing_bone_dark', pal['wing_bone_dark'], pal['wing_bone'], [48, 28, 62])

    # 64x64 pixel-art bat-wing membrane tile (u: bone->mid->bone across bay, v: upper wrist -> scalloped edge).
    # Drawn at 16x16 pixel-art density (4x4 texel blocks) so it harmonizes with Minecraft/Yukkuri texel scale.
    u0, v0, u1, v1 = WING_MEMBRANE_UV
    c_dk = (*pal['wing_membrane_dark'], 255)
    c_mid = (*pal['wing_membrane'], 255)
    c_hi = (*pal['wing_membrane_light'], 255)
    c_edge = _mix(pal['wing_membrane_light'], pal['wing_bone_light'], 0.30)
    for by in range(16):
        for bx in range(16):
            # Subtle vaulted membrane shadow near the upper wrist (by < 3) and along side bone seams (bx in 0, 15),
            # lighter taut purple sheen in the bay belly, and a crisp darker-outlined trailing rim.
            if by <= 2 or bx in (0, 15):
                col = c_dk
            elif by == 15:
                col = c_dk
            elif by == 14 and 2 <= bx <= 13:
                col = c_edge
            elif 4 <= by <= 11 and 4 <= bx <= 11 and (bx + by) % 5 != 0:
                col = c_hi if (5 <= by <= 9 and 5 <= bx <= 10) else c_mid
            else:
                col = c_mid
            for yy in range(4):
                for xx in range(4):
                    px[u0 + bx * 4 + xx, v0 + by * 4 + yy] = col

    # 64x64 pixel-art gathered mob-cap dome tile: soft velvety pastel-pink gathers (gentle low-contrast pleats).
    u0, v0, u1, v1 = CAP_DOME_UV
    c_cap_hi = _mix(pal['cap'], pal['cap_light'], 0.55)
    c_cap = (*pal['cap'], 255)
    c_cap_sh = _mix(pal['cap'], pal['cap_shade'], 0.42)
    c_cap_dp = _mix(pal['cap'], pal['cap_shade'], 0.72)
    for by in range(16):
        for bx in range(16):
            pleat = bx % 4
            if by <= 4:
                col = c_cap_hi if by <= 2 else c_cap
            elif by >= 14:
                col = c_cap_dp if pleat == 0 else c_cap_sh
            elif pleat == 0 and by >= 6:
                col = c_cap_sh
            elif pleat == 2 and 4 <= by <= 10:
                col = c_cap_hi
            else:
                col = c_cap
            for yy in range(4):
                for xx in range(4):
                    px[u0 + bx * 4 + xx, v0 + by * 4 + yy] = col


# ---------------------------------------------------------------------------
# Face styling: ruby-crimson eyes (Alice-style enclosed iris) + 14x12 fangs
# ---------------------------------------------------------------------------
IRIS_DARK = {
    (0x32, 0x29, 0x23), (0x48, 0x35, 0x2e), (0x49, 0x36, 0x2d),
    (0x52, 0x3a, 0x2a), (0x3f, 0x33, 0x2e),
}
IRIS_HIGHLIGHTS = {
    (0xff, 0xf8, 0xe9), (0xea, 0xd4, 0xad), (0xf7, 0xf0, 0xe0),
    (0xef, 0xe7, 0xd0), (0xff, 0xfa, 0xe6),
}
IRIS_GLOW_SET = {(0x76, 0x52, 0x39), (0x8b, 0x64, 0x3f)}
IRIS_MID_SET = {(0x96, 0x70, 0x54), (0xc4, 0x9e, 0x7a)}


def recolor_ruby_eyes(atlas, eye_boxes, pal):
    """Recolor standard open brown irises to Remilia's vivid ruby-crimson (same enclosed-iris rule as Alice).

    Leaves closed-eye lines, blank eyes, highlights, and matte-grey dull/dead eyes untouched.
    """
    outline = (*pal['eye_outline'], 255)
    iris = (*pal['eye_iris'], 255)
    glow = (*pal['eye_glow'], 255)
    mid = (*pal['eye_mid'], 255)
    px = atlas.load()
    for x0, y0, x1, y1 in eye_boxes:
        w, h = x1 - x0, y1 - y0
        # Collect opaque pixels inside this eye tile.
        opaque = {(x - x0, y - y0) for y in range(y0, y1) for x in range(x0, x1) if px[x, y][3] > 128}
        if not opaque:
            continue
        colors = {px[x0 + cx, y0 + cy][:3] for cx, cy in opaque}
        # Only recolor genuine brown open eyes (having both iris dark and highlight or warm glow; skip matte grey/closed).
        has_warm_iris = bool(colors & IRIS_GLOW_SET) or (bool(colors & IRIS_DARK) and bool(colors & IRIS_HIGHLIGHTS) and len(opaque) >= 24)
        if not has_warm_iris:
            continue
        # Copy original colors before mutating so neighbor checks see original state.
        orig = {(cx, cy): px[x0 + cx, y0 + cy][:3] for cx, cy in opaque}
        for cx, cy in opaque:
            c = orig[(cx, cy)]
            if c in IRIS_HIGHLIGHTS:
                continue
            if c in IRIS_GLOW_SET:
                px[x0 + cx, y0 + cy] = glow
            elif c in IRIS_MID_SET:
                px[x0 + cx, y0 + cy] = mid
            elif c in IRIS_DARK:
                # 4-connected neighbors: if any neighbor is transparent, this pixel is on the outer rim -> outline.
                is_edge = any((cx + dx, cy + dy) not in opaque for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                px[x0 + cx, y0 + cy] = outline if is_edge else iris


def compose_face_atlas(base_atlas, preset_id, recipe, shared_face_boxes):
    """Compose one expression atlas from canonical expressions/parts/ plus native 14x12 fanged mouth."""
    atlas = base_atlas.copy()
    # Clear face slots before pasting preset parts.
    px = atlas.load()
    for x0, y0, x1, y1 in shared_face_boxes.values():
        for y in range(y0, y1):
            for x in range(x0, x1):
                px[x, y] = (0, 0, 0, 0)

    preset_key = 'angry' if preset_id == 'biting' else preset_id
    preset = read(LIB / f'expressions/presets/{preset_key}.json')
    for slot_name, box in shared_face_boxes.items():
        x0, y0, x1, y1 = box
        bw, bh = x1 - x0, y1 - y0
        if slot_name == 'face_mouth' and preset_id in recipe['fang_mouths']:
            tile = fp.draw_grid(recipe['fang_mouths'][preset_id])
            assert tile.size == fp.SLOT_SIZES['face_mouth'], f'Bad mouth tile size for {preset_id}: {tile.size}'
            # Verify strict face_palette compliance.
            for ty in range(tile.height):
                for tx in range(tile.width):
                    c = tile.getpixel((tx, ty))
                    assert c[3] in (0, 255), f'Partial alpha in {preset_id} mouth'
                    if c[3] == 255:
                        assert c in fp.ALLOWED_MOUTH_COLORS, f'Disallowed mouth color {c} in {preset_id}'
            im = tile.resize((bw, bh), Image.Resampling.NEAREST)
        else:
            src_im = Image.open(LIB / preset['parts'][slot_name]).convert('RGBA')
            im = src_im.resize((bw, bh), Image.Resampling.NEAREST)
        atlas.paste(im, (x0, y0))

    recolor_ruby_eyes(atlas, [shared_face_boxes['face_eye_left'], shared_face_boxes['face_eye_right']], recipe['palette'])
    atlas = fp.recolor_brows(atlas, 'remilia')
    return atlas


# ---------------------------------------------------------------------------
# Geometry builders (unified voxel-beveled hair + placement-fit dome + plush cap + 3D bat wings)
# ---------------------------------------------------------------------------
def cube_element(name, lo, hi, swatch_key, bone, rotation=(0.0, 0.0, 0.0), origin=None):
    uv = swatch_uv(swatch_key)
    if origin is None:
        origin = [round((a + b) * 0.5, 6) for a, b in zip(lo, hi)] if any(rotation) else [0.0, 0.0, 0.0]
    return {
        'name': name,
        'type': 'cube',
        'from': [round(v, 6) for v in lo],
        'to': [round(v, 6) for v in hi],
        'origin': [round(v, 6) for v in origin],
        'rotation': list(rotation),
        'box_uv': False,
        'rescale': False,
        'autouv': 0,
        'faces': {f: {'uv': list(uv), 'texture': 0} for f in ('north', 'east', 'south', 'west', 'up', 'down')},
        'bone': bone,
    }


def mirrored_cube(name, x0, x1, y0, y1, z0, z1, swatch_key, bone):
    out = []
    for side, s in (('left', -1.0), ('right', 1.0)):
        a, b = sorted((s * x0, s * x1))
        out.append(cube_element(f'{name}_{side}', [a, y0, z0], [b, y1, z1], swatch_key, bone))
    return out


def profile_at(profile, y):
    if y <= profile[0][0]:
        return profile[0][1], profile[0][2], profile[0][3]
    for a, b in zip(profile, profile[1:]):
        if a[0] <= y <= b[0]:
            t = (y - a[0]) / max(1e-6, b[0] - a[0])
            return (
                a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t,
                a[3] + (b[3] - a[3]) * t,
            )
    return profile[-1][1], profile[-1][2], profile[-1][3]


def slice_hair_element(e, profile, hcfg, atlas_size=256):
    """Exact hair-contact horizontal slicing + rear body clearance warp (mirrors body-standard/features/hair-contact)."""
    rows = sorted(set(
        [p[0] for p in profile]
        + [round(i * hcfg['max_strip_height'], 6) for i in range(44)]
    ))

    def clip_poly(poly, y, above):
        result = []
        for a, b in zip(poly, poly[1:] + poly[:1]):
            in_a = a[1] >= y if above else a[1] <= y
            in_b = b[1] >= y if above else b[1] <= y
            if in_a:
                result.append(a)
            if in_a != in_b:
                q = (y - a[1]) / (b[1] - a[1])
                result.append([a[k] + (b[k] - a[k]) * q for k in range(5)])
        return result

    source = vertices(e, atlas_size)
    points, triangles, uvs = [], [], []

    def warp(p):
        x, y, z = p[:3]
        if e['bone'] in ('hair', 'rear_hair'):
            blend = clamp(
                (z - hcfg['rear_blend_start']) / (hcfg['rear_blend_end'] - hcfg['rear_blend_start']),
                0.0, 1.0,
            )
            z += blend * max(0.0, profile_at(profile, y)[1] + hcfg['body_clearance'] - hcfg['rear_surface_reference'])
        return [x, y, z]

    for off in range(0, len(source), 24):
        tri = [source[off + j * 8:off + j * 8 + 5] for j in range(3)]
        a = [tri[1][k] - tri[0][k] for k in range(3)]
        b = [tri[2][k] - tri[0][k] for k in range(3)]
        n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
        if sum(n[k] * source[off + 5 + k] for k in range(3)) < 0:
            tri.reverse()
        lo, hi = min(p[1] for p in tri), max(p[1] for p in tri)
        cuts = [lo] + [y for y in rows if lo + 1e-8 < y < hi - 1e-8] + [hi]
        bands = list(zip(cuts, cuts[1:])) if hi - lo > 1e-8 else [(lo, hi)]
        for low, high in bands:
            poly = clip_poly(clip_poly(tri, low, True), high, False)
            for j in range(1, len(poly) - 1):
                face = [poly[0], poly[j], poly[j + 1]]
                xyz = [warp(p) for p in face]
                u = [xyz[1][k] - xyz[0][k] for k in range(3)]
                v = [xyz[2][k] - xyz[0][k] for k in range(3)]
                if math.hypot(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]) < 1e-9:
                    continue
                start = len(points)
                points.extend(xyz)
                triangles.append((start, start + 1, start + 2))
                uvs.append([[p[3] * atlas_size, p[4] * atlas_size] for p in face])
    out = mesh(e['name'], points, triangles, uvs)
    out['bone'] = e['bone']
    out['body_follow'] = True
    return out


def _refine_and_deform(elem, fn, tol=0.03):
    """Crack-free adaptive edge refinement + rest-space deformation (mirrors placement-fit/author.cjs)."""
    pts_map = elem['vertices']
    tris = []
    for f in elem['faces'].values():
        vs = [pts_map[k] for k in f['vertices']]
        uvs = [f['uv'][k] for k in f['vertices']]
        tris.append([[*vs[j], uvs[j][0], uvs[j][1]] for j in range(3)])

    def mid(a, b):
        return [(a[k] + b[k]) * 0.5 for k in range(5)]

    def dist3(a, b):
        return math.hypot(a[0] - b[0], a[1] - b[1], a[2] - b[2])

    def bent(a, b):
        if dist3(a, b) < 0.05:
            return False
        m = fn(mid(a, b))
        fa, fb = fn(a), fn(b)
        chord = [(fa[k] + fb[k]) * 0.5 for k in range(3)]
        return dist3(m, chord) > tol

    for _ in range(8):
        changed = False
        nxt = []
        for t in tris:
            long_e = [bent(t[e], t[(e + 1) % 3]) for e in range(3)]
            n = sum(long_e)
            if not n:
                nxt.append(t)
                continue
            changed = True
            m = [mid(t[e], t[(e + 1) % 3]) if long_e[e] else None for e in range(3)]
            if n == 3:
                nxt.extend([[t[0], m[0], m[2]], [m[0], t[1], m[1]], [m[2], m[1], t[2]], [m[0], m[1], m[2]]])
            elif n == 1:
                e = long_e.index(True)
                nxt.extend([[t[e], m[e], t[(e + 2) % 3]], [m[e], t[(e + 1) % 3], t[(e + 2) % 3]]])
            else:
                e = long_e.index(False)
                P, Q, S = t[e], t[(e + 1) % 3], t[(e + 2) % 3]
                mq, ms = m[(e + 1) % 3], m[(e + 2) % 3]
                nxt.extend([[P, Q, mq], [P, mq, ms], [mq, S, ms]])
        tris = nxt
        if not changed:
            break

    points, faces, uvs = [], [], []
    for t in tris:
        q = [fn(v) for v in t]
        a = [q[1][k] - q[0][k] for k in range(3)]
        b = [q[2][k] - q[0][k] for k in range(3)]
        if math.hypot(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]) < 1e-9:
            continue
        s = len(points)
        points.extend(q)
        faces.append((s, s + 1, s + 2))
        uvs.append([[t[j][3], t[j][4]] for j in range(3)])
    out = mesh(elem['name'], points, faces, uvs)
    out['bone'] = elem['bone']
    out['body_follow'] = elem.get('body_follow', False)
    return out


def build_hair(recipe, profile):
    """Build Remilia's unified pixel-voxel bob hair & hugging bangs (Alice/Reimu construction)."""
    hcfg = recipe['hair']
    raw = []

    # 1. Split hair cap + raised scalp crown (sits cleanly inside the mob cap brim/band so zero hair ever peeks out).
    raw.append(cube_element('predator_hair_cap_left', [-6.65, 8.65, -4.82], [0.0, 9.86, 5.45], 'hair', 'hair'))
    raw.append(cube_element('predator_hair_cap_right', [0.0, 8.65, -4.82], [6.65, 9.86, 5.45], 'hair', 'hair'))
    raw.append(cube_element('predator_hair_crown', [-5.35, 9.55, -3.60], [5.35, 9.98, 4.65], 'hair', 'hair'))

    # 2. Forehead bangs: 7 contiguous 3-tier voxel locks (body -> tip -> point) hugging the forehead.
    #    Inner Z=-4.80 sits 0.03 inside forehead skin (-4.83) so ZERO floating gap ever appears;
    #    outer Z=-5.28 clears face decals (-4.865) cleanly. Brows (y in [6.30, 7.44]) stay legible.
    bang_specs = [
        # (x0, x1, body_bot, tip_bot, point_bot, shift, mat)
        (-6.40, -4.56, 6.45, 5.95, 5.52, -0.32, 'hair'),
        (-4.60, -2.72, 7.78, 7.42, 7.16, -0.18, 'hair_light'),
        (-2.76, -0.88, 7.52, 7.16, 6.88,  0.10, 'hair'),
        (-0.92,  0.92, 6.95, 6.45, 5.98, -0.06, 'hair_light'),
        ( 0.88,  2.76, 7.66, 7.30, 7.02,  0.16, 'hair'),
        ( 2.72,  4.60, 7.74, 7.38, 7.12,  0.22, 'hair_light'),
        ( 4.56,  6.40, 6.45, 5.95, 5.52,  0.32, 'hair'),
    ]
    z0, z1 = -5.28, -4.78
    for i, (x0, x1, b_bot, t_bot, p_bot, shift, mat) in enumerate(bang_specs):
        raw.append(cube_element(f'predator_bang_{i}', [x0, b_bot, z0], [x1, 9.65, z1], mat, 'bangs'))
        raw.append(cube_element(
            f'predator_bang_tip_{i}',
            [x0 + 0.24, t_bot, z0 + 0.02], [x1 - 0.24, b_bot + 0.06, z1 - 0.02],
            mat, 'bangs',
        ))
        cx = (x0 + x1) * 0.5 + shift
        raw.append(cube_element(
            f'predator_bang_point_{i}',
            [cx - 0.34, p_bot, z0 + 0.04], [cx + 0.34, t_bot + 0.05, z1 - 0.03],
            'hair', 'bangs',
        ))
    # Cute central slender point dipping lightly between the eyes (like Reimu/Alice).
    raw.append(cube_element('predator_bang_centre_point', [-0.30, 5.60, -5.24], [0.24, 6.04, -4.82], 'hair', 'bangs'))

    # 3. Flush temple bridges (closes forehead corner seamlessly between bang_0/6 and cheek locks).
    raw += mirrored_cube('predator_hair_temple', 5.25, 6.75, 6.30, 9.35, -4.88, -2.25, 'hair', 'hair')

    # 4. Face-framing cheek locks (hug the rounded outer cheek & curl gently inward below blush level).
    raw += mirrored_cube('predator_hair_cheek', 5.88, 7.18, 3.60, 9.15, -4.35, -2.25, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_cheek_strand', 6.35, 7.02, 4.10, 8.75, -4.48, -4.25, 'hair_light', 'hair')
    raw += mirrored_cube('predator_hair_cheek_curl0', 5.85, 7.10, 2.80, 3.72, -4.30, -2.35, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_cheek_curl1', 5.62, 6.76, 2.10, 2.92, -4.22, -2.45, 'hair_light', 'hair')
    raw += mirrored_cube('predator_hair_cheek_curl2', 5.42, 6.26, 1.55, 2.22, -4.08, -2.62, 'hair_dark', 'hair')

    # 5. Main side bob curtains (smooth layered bob shell with gentle cheek fullness & inward-curling lower hem).
    raw += mirrored_cube('predator_hair_side', 5.95, 7.22, 3.35, 9.25, -2.55, 4.95, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_side_swell0', 7.14, 7.34, 4.05, 8.20, -2.05, 0.45, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_side_swell1', 7.14, 7.34, 3.85, 8.05, 0.35, 3.25, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_side_curl0', 5.90, 7.16, 2.55, 3.50, -2.45, 4.85, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_side_curl1', 5.66, 6.80, 1.85, 2.68, -2.40, 4.62, 'hair', 'hair')
    raw += mirrored_cube('predator_hair_side_curl2', 5.45, 6.28, 1.35, 1.98, -2.32, 4.30, 'hair_dark', 'hair')

    # 6. Smooth curved back bob shell + 7 softly overlapping curved back locks (no corrugated ribs; curves
    #    naturally inward at the rear corners so the bat wings emerge cleanly with zero hair collision).
    raw.append(cube_element('predator_hair_back_left', [-5.85, 3.45, 4.55], [0.0, 9.25, 5.78], 'hair', 'rear_hair'))
    raw.append(cube_element('predator_hair_back_right', [0.0, 3.45, 4.55], [5.85, 9.25, 5.78], 'hair', 'rear_hair'))
    # Rounded rear-side corner bridges connecting side bob (|x|~7.15, z~4.95) smoothly into back shell (|x|~5.6, z~5.75).
    raw += mirrored_cube('predator_hair_rear_corner', 4.65, 6.65, 3.35, 9.15, 4.15, 5.28, 'hair', 'rear_hair')
    raw += mirrored_cube('predator_hair_rear_corner_curl', 4.60, 6.35, 2.45, 3.48, 4.10, 5.10, 'hair_dark', 'rear_hair')

    back_xs = [-5.85, -4.18, -2.51, -0.84, 0.83, 2.50, 4.17]
    back_bots = [3.25, 2.85, 2.95, 2.65, 2.95, 2.85, 3.25]
    back_w = 1.76  # slight overlap -> smooth continuous shell instead of deep corrugated slots
    for i, (bx, bbot) in enumerate(zip(back_xs, back_bots)):
        x_mid = bx + back_w * 0.5
        # Curve lock Z smoothly along the rounded rear contour (outer locks tuck cleanly forward!)
        z_curve = 5.90 - 0.026 * (x_mid * x_mid)
        mat = 'hair_light' if i in (1, 3, 5) else 'hair'
        raw.append(cube_element(
            f'predator_hair_back_lock_{i}',
            [bx, bbot, z_curve - 0.42], [bx + back_w, 9.05, z_curve],
            mat, 'rear_hair',
        ))
        raw.append(cube_element(
            f'predator_hair_back_hem_{i}',
            [bx + 0.10, bbot - 0.38, z_curve - 0.58], [bx + back_w - 0.10, bbot + 0.08, z_curve - 0.14],
            'hair_dark', 'rear_hair',
        ))
        cx = x_mid + (0.08 if i % 2 else -0.08)
        raw.append(cube_element(
            f'predator_hair_back_tip_{i}',
            [cx - 0.46, bbot - 0.70, z_curve - 0.68], [cx + 0.46, bbot - 0.32, z_curve - 0.28],
            mat, 'rear_hair',
        ))

    # Slice all hair/bang cubes horizontally & apply rear clearance (exact hair-contact method).
    sliced = [slice_hair_element(e, profile, hcfg, 256) for e in raw]

    # Step A: Taper upper side/cheek/temple walls smoothly inward under the crown (exact placement-fit taper).
    tcfg = hcfg['taper']
    tcx, tcz = tcfg['center']
    tknots = tcfg['knots']

    def taper_fn(p):
        y = p[1]
        i = 0
        while i < len(tknots) - 2 and y > tknots[i + 1][0]:
            i += 1
        a, b = tknots[i], tknots[i + 1]
        q = clamp((y - a[0]) / max(1e-9, b[0] - a[0]), 0.0, 1.0)
        dy = a[1] + (b[1] - a[1]) * q
        sx = a[2] + (b[2] - a[2]) * q
        sz = a[3] + (b[3] - a[3]) * q
        return [tcx + (p[0] - tcx) * sx, y + dy, tcz + (p[2] - tcz) * sz]

    taper_prefixes = ('predator_hair_side', 'predator_hair_cheek', 'predator_hair_temple')
    tapered = [
        _refine_and_deform(e, taper_fn, tol=0.06) if e['name'].startswith(taper_prefixes) else e
        for e in sliced
    ]

    # Step B: Dome the entire hair + bangs envelope onto the rounded standard head (exact placement-fit dome).
    all_pts = [p for e in tapered for p in e['vertices'].values()]
    z_lo = min(p[2] for p in all_pts)
    z_hi = max(p[2] for p in all_pts)
    y_hi = max(p[1] for p in all_pts)
    dcfg = hcfg['dome']
    x_lo, x_hi = dcfg['box_x']
    rx, ry, rf, rb = dcfg['radii']['x'], dcfg['radii']['y'], dcfg['radii']['front'], dcfg['radii']['back']
    base_y = y_hi - ry

    def dome_fn(p):
        dy = (p[1] - base_y) / ry
        if dy <= 0.0:
            return [p[0], p[1], p[2]]
        cx = clamp(p[0], x_lo + rx, x_hi - rx)
        dx = abs(p[0] - cx) / rx
        cz, dz = p[2], 0.0
        if p[2] < z_lo + rf:
            cz = z_lo + rf
            dz = (cz - p[2]) / rf
        elif p[2] > z_hi - rb:
            cz = z_hi - rb
            dz = (p[2] - cz) / rb
        h = max(dx, dz)
        if h <= 0.0:
            return [p[0], p[1], p[2]]
        f = max(h, dy) / math.hypot(h, dy)
        return [cx + (p[0] - cx) * f, base_y + (p[1] - base_y) * f, cz + (p[2] - cz) * f]

    domed = [_refine_and_deform(e, dome_fn, tol=0.06) for e in tapered]
    return domed


def _loft_uv_rings(name, rings, ring_uvs, bone, closed_top=True, closed_bot=True):
    """Build a closed textured mesh lofted through matching rings (per-vertex UVs, outward normals)."""
    seg = len(rings[0])
    points = [p for r in rings for p in r]
    pt_uvs = [u for row in ring_uvs for u in row]
    faces = []
    for j in range(len(rings) - 1):
        for i in range(seg):
            a = j * seg + i
            b = j * seg + (i + 1) % seg
            c = b + seg
            d = a + seg
            faces.extend([(a, c, d), (a, b, c)])
    if closed_bot:
        c_idx = len(points)
        points.append([sum(p[k] for p in rings[0]) / seg for k in range(3)])
        pt_uvs.append([sum(u[k] for u in ring_uvs[0]) / seg for k in range(2)])
        for i in range(seg):
            faces.append((c_idx, (i + 1) % seg, i))
    if closed_top:
        start = (len(rings) - 1) * seg
        c_idx = len(points)
        points.append([sum(p[k] for p in rings[-1]) / seg for k in range(3)])
        pt_uvs.append([sum(u[k] for u in ring_uvs[-1]) / seg for k in range(2)])
        for i in range(seg):
            faces.append((c_idx, start + i, start + (i + 1) % seg))

    center = [sum(p[k] for p in points) / len(points) for k in range(3)]
    fixed, fixed_uvs = [], []
    for tri in faces:
        a, b, c = [points[i] for i in tri]
        u = [b[k] - a[k] for k in range(3)]
        v = [c[k] - a[k] for k in range(3)]
        n = [u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]]
        if sum(val * val for val in n) <= 1e-10:
            continue
        out = [(a[k] + b[k] + c[k]) / 3.0 - center[k] for k in range(3)]
        if sum(n[k] * out[k] for k in range(3)) < 0:
            tri = (tri[0], tri[2], tri[1])
        fixed.append(tri)
        fixed_uvs.append([pt_uvs[i] for i in tri])
    e = mesh(name, points, fixed, fixed_uvs)
    e['bone'] = bone
    return e


def build_cap(recipe):
    """Build Remilia's plush volumetric pink mob cap, scalloped voxel ruffle brim, crimson band, and grand back bow."""
    ccfg = recipe['cap']
    cz = ccfg['center_z']
    by = ccfg['base_y']
    out = []

    # Helper for squircle/rounded-ellipse cross-section (exponent p=2.35 harmonizes with MCyukkuri's rounded-box head).
    def squircle_ring(rx, rz, y, n=32, power=2.35, wave=0.0):
        pts = []
        for i in range(n):
            a = i * math.tau / n
            ca, sa = math.cos(a), math.sin(a)
            w = wave * math.cos(a * 12.0)
            sx = math.copysign(abs(ca) ** (2.0 / power), ca)
            sz = math.copysign(abs(sa) ** (2.0 / power), sa)
            pts.append([round((rx + w) * sx, 4), round(y, 4), round(cz + (rz + w) * sz, 4)])
        return pts

    # 1. Underside brim collar & scalloped ruffle base (closed bottom seats over hair dome with zero peeking).
    brim_rings = [
        squircle_ring(5.20, 4.20, by + 0.00, 32, wave=0.0),
        squircle_ring(7.25, 5.92, by + 0.14, 32, wave=0.14),
        squircle_ring(7.32, 5.98, by + 0.62, 32, wave=0.16),
        squircle_ring(6.50, 5.42, by + 0.78, 32, wave=0.0),
    ]
    brim_uv = swatch_center('cap_shade')
    out.append(ring_surface('predator_cap_brim_base', brim_rings, 32, brim_uv, 'hat'))

    # 24 chunky stepped voxel-scallop frill pleats hugging the mob-cap brim (Patchouli/Alice charm, no razor spikes).
    n_tabs = 24
    rx_r, rz_r = ccfg['ruffle_rx'], ccfg['ruffle_rz']
    for i in range(n_tabs):
        a = (i + 0.5) * math.tau / n_tabs
        ca, sa = math.cos(a), math.sin(a)
        sx = math.copysign(abs(ca) ** (2.0 / 2.35), ca)
        sz = math.copysign(abs(sa) ** (2.0 / 2.35), sa)
        alt = 1 if i % 2 == 0 else -1
        # Place each plush pleat block rotated tangentially around the cap rim.
        px = (rx_r + 0.14 * alt) * sx
        pz = cz + (rz_r + 0.12 * alt) * sz
        y_lo = by + (0.04 if alt > 0 else 0.16)
        y_hi = by + (0.64 if alt > 0 else 0.74)
        # Tangent angle in XZ so each pleat aligns smoothly with the rim.
        yaw_deg = math.degrees(math.atan2(ca * rz_r, -sa * rx_r))
        mat = 'cap_light' if alt > 0 else 'cap'
        w_tab, d_tab = 0.88, 0.76
        out.append(cube_element(
            f'predator_cap_ruffle_{i}',
            [px - w_tab * 0.5, y_lo, pz - d_tab * 0.5],
            [px + w_tab * 0.5, y_hi, pz + d_tab * 0.5],
            mat, 'hat',
            rotation=[0.0, round(yaw_deg, 2), 0.0],
            origin=[px, (y_lo + y_hi) * 0.5, pz],
        ))

    # 2. Cinched crimson satin ribbon band sitting solidly above the ruffle (y = 9.75..10.45).
    band_rx, band_rz = ccfg['band_rx'], ccfg['band_rz']
    band_rings = [
        squircle_ring(band_rx + 0.10, band_rz + 0.08, by + 0.62, 32),
        squircle_ring(band_rx, band_rz, by + 0.92, 32),
        squircle_ring(band_rx + 0.04, band_rz + 0.03, by + 1.32, 32),
    ]
    out.append(ring_surface('predator_cap_band', band_rings, 32, swatch_center('ribbon'), 'hat'))

    # 3. Plush gathered pillowy dome (swells gently OUT above the cinched ribbon, then rounds into a soft crown!).
    #    Total height reaches y = by + 3.60 = 12.75 (proper mob cap puff, zero flat-saucer look!).
    dome_rx, dome_rz = ccfg['dome_rx'], ccfg['dome_rz']
    dome_profile = [
        # (dh, sx, sz, v_frac, wave)
        (1.24, 0.92, 0.92, 0.98, 0.04),  # tucked cleanly into top of crimson band
        (1.62, 1.01, 1.01, 0.80, 0.10),  # plush lower puff swelling over band!
        (2.24, 1.02, 1.02, 0.58, 0.11),  # full gathered belly
        (2.85, 0.88, 0.88, 0.36, 0.08),  # soft upper shoulder
        (3.32, 0.62, 0.62, 0.16, 0.04),  # crown curve
        (3.58, 0.28, 0.28, 0.03, 0.00),  # pillowy peak
    ]
    u0, v0, u1, v1 = CAP_DOME_UV
    dome_rings, dome_uvs = [], []
    n_seg = 32
    for dh, sx, sz, vf, wave in dome_profile:
        dome_rings.append(squircle_ring(dome_rx * sx, dome_rz * sz, by + dh, n_seg, power=2.35, wave=wave))
        vt = v0 + 1.0 + (v1 - v0 - 2.0) * vf
        # Wrap U twice around circumference so the 16-block pleated cloth tile repeats naturally.
        dome_uvs.append([[u0 + 1.0 + (u1 - u0 - 2.0) * ((i % 16) / 16.0), vt] for i in range(n_seg)])
    out.append(_loft_uv_rings('predator_cap_dome', dome_rings, dome_uvs, 'hat', closed_top=True, closed_bot=True))

    # 4. Grand ruffled crimson back bow (Reimu-inspired stepped voxel bow mounted on rear of ribbon band).
    #    Upper outer bow corners reach y = 12.65 so they frame the pink dome charmingly from the front view!
    bz = cz + band_rz + 0.10  # ~5.75
    out.append(cube_element('predator_cap_knot', [-0.88, by + 0.82, bz - 0.10], [0.88, by + 2.08, bz + 0.92], 'ribbon_light', 'hat'))
    out.append(cube_element('predator_cap_knot_fold', [-0.60, by + 1.25, bz + 0.85], [0.60, by + 1.62, bz + 1.02], 'ribbon_dark', 'hat'))
    for side, s in (('left', -1.0), ('right', 1.0)):
        def bpair(a, b):
            return sorted((s * a, s * b))
        # Inner, middle, outer flaring bow wing tiers
        x0, x1 = bpair(0.76, 2.15)
        out.append(cube_element(f'predator_cap_bow_inner_{side}', [x0, by + 0.68, bz + 0.02], [x1, by + 2.38, bz + 0.84], 'ribbon', 'hat'))
        x0, x1 = bpair(2.10, 3.55)
        out.append(cube_element(f'predator_cap_bow_mid_{side}', [x0, by + 0.48, bz + 0.06], [x1, by + 2.95, bz + 0.82], 'ribbon', 'hat'))
        x0, x1 = bpair(3.50, 4.75)
        out.append(cube_element(f'predator_cap_bow_outer_{side}', [x0, by + 0.25, bz + 0.10], [x1, by + 3.45, bz + 0.80], 'ribbon', 'hat'))
        # Inner crease shadow fold along each bow wing
        x0, x1 = bpair(1.15, 4.25)
        out.append(cube_element(f'predator_cap_bow_fold_{side}', [x0, by + 1.38, bz + 0.78], [x1, by + 1.78, bz + 0.94], 'ribbon_dark', 'hat'))
        # Ruffled outer bow hem + stepped lace-pink/crimson frill edge (matches REFERENCES.md R1 "红色荷叶边大结")
        x0, x1 = bpair(4.70, 5.12)
        out.append(cube_element(f'predator_cap_bow_hem_{side}', [x0, by + 0.18, bz + 0.05], [x1, by + 3.52, bz + 0.86], 'ribbon_light', 'hat'))
        for fi in range(4):
            fy0 = by + 0.30 + fi * 0.82
            fx0, fx1 = bpair(5.06, 5.38 if fi % 2 == 0 else 5.26)
            out.append(cube_element(f'predator_cap_bow_frill_{side}_{fi}', [fx0, fy0, bz + 0.16], [fx1, fy0 + 0.56, bz + 0.74], 'cap_light', 'hat'))
        # Draped crimson ribbon tails clearing the back hair cleanly (staying inside |x| <= 2.3, well clear of wing roots at 4.45)
        x0, x1 = bpair(0.45, 1.55)
        out.append(cube_element(f'predator_cap_tail_top_{side}', [x0, by - 0.15, bz + 0.42], [x1, by + 0.92, bz + 0.82], 'ribbon', 'hat'))
        x0, x1 = bpair(0.82, 2.00)
        out.append(cube_element(f'predator_cap_tail_mid_{side}', [x0, by - 1.15, bz + 0.62], [x1, by - 0.05, bz + 0.98], 'ribbon', 'hat'))
        x0, x1 = bpair(1.12, 2.32)
        out.append(cube_element(f'predator_cap_tail_end_{side}', [x0, by - 1.92, bz + 0.72], [x1, by - 1.05, bz + 1.04], 'ribbon_dark', 'hat'))
    return out


def _cambered_bay_shell(name, top_chain, bot_chain, camber_z, thickness, bone, sign):
    """Build a sculpted double-sided 3D cambered membrane panel between top and scalloped bottom chains.

    Both chains have identical length M >= 3. Grid has 4 rows from top (v=0) to bottom scallop (v=1),
    with quadratic Z camber bulging smoothly backward/outward in the panel belly so the wing reads as
    a taut aerodynamic bat membrane rather than a flat slab.
    """
    m = len(top_chain)
    rows_n = 4
    u0, v0, u1, v1 = WING_MEMBRANE_UV
    # Evaluate front and back surface grids
    front_grid, back_grid, uv_grid = [], [], []
    for r in range(rows_n):
        v = r / (rows_n - 1)
        f_row, b_row, u_row = [], [], []
        # Taper membrane slightly thinner toward trailing scallop edge
        half_t = thickness * (0.55 - 0.20 * v)
        for c in range(m):
            u = c / (m - 1)
            tp, bp = top_chain[c], bot_chain[c]
            # Smooth camber peaks in the interior of the bay (u=0.5, v=0.5), zero at bones/edges
            bulge = camber_z * (4.0 * u * (1.0 - u)) * (4.0 * v * (1.0 - v))
            px = tp[0] + (bp[0] - tp[0]) * v
            py = tp[1] + (bp[1] - tp[1]) * v
            pz = tp[2] + (bp[2] - tp[2]) * v + bulge
            f_row.append([px, py, pz - half_t])
            b_row.append([px, py, pz + half_t])
            u_row.append([u0 + 2.0 + (u1 - u0 - 4.0) * u, v0 + 2.0 + (v1 - v0 - 4.0) * v])
        front_grid.append(f_row)
        back_grid.append(b_row)
        uv_grid.append(u_row)

    points, pt_uvs = [], []
    for grid in (front_grid, back_grid):
        for r in range(rows_n):
            for c in range(m):
                points.append([round(x, 4) for x in grid[r][c]])
                pt_uvs.append(uv_grid[r][c])
    back_off = rows_n * m
    idx_f = lambda r, c: r * m + c
    idx_b = lambda r, c: back_off + r * m + c

    tris, tri_uvs = [], []

    def add_quad(i0, i1, i2, i3, want_dir):
        for tri in ((i0, i1, i2), (i0, i2, i3)):
            a, b, c = [points[k] for k in tri]
            e1 = [b[k] - a[k] for k in range(3)]
            e2 = [c[k] - a[k] for k in range(3)]
            n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
            if sum(val * val for val in n) <= 1e-10:
                continue
            if sum(n[k] * want_dir[k] for k in range(3)) < 0:
                tri = (tri[0], tri[2], tri[1])
            tris.append(tri)
            tri_uvs.append([pt_uvs[k] for k in tri])

    # Front (-Z) and Back (+Z) faces
    for r in range(rows_n - 1):
        for c in range(m - 1):
            add_quad(idx_f(r, c), idx_f(r, c + 1), idx_f(r + 1, c + 1), idx_f(r + 1, c), [0, 0, -1])
            add_quad(idx_b(r, c), idx_b(r, c + 1), idx_b(r + 1, c + 1), idx_b(r + 1, c), [0, 0, 1])

    # Stitch outer rim (trailing bottom edge, leading top edge, and side bone edges) so shell is watertight.
    for c in range(m - 1):
        add_quad(idx_f(rows_n - 1, c), idx_f(rows_n - 1, c + 1), idx_b(rows_n - 1, c + 1), idx_b(rows_n - 1, c), [0, -1, 0])
        add_quad(idx_f(0, c), idx_b(0, c), idx_b(0, c + 1), idx_f(0, c + 1), [0, 1, 0])
    for r in range(rows_n - 1):
        add_quad(idx_f(r, 0), idx_f(r + 1, 0), idx_b(r + 1, 0), idx_b(r, 0), [-sign, 0, 0])
        add_quad(idx_f(r, m - 1), idx_b(r, m - 1), idx_b(r + 1, m - 1), idx_f(r + 1, m - 1), [sign, 0, 0])

    e = mesh(name, points, tris, tri_uvs)
    e['bone'] = bone
    return e


def _quad_bezier(p0, p1, p2, n=5):
    pts = []
    for i in range(n):
        t = i / (n - 1)
        mt = 1.0 - t
        pts.append([mt * mt * p0[k] + 2.0 * mt * t * p1[k] + t * t * p2[k] for k in range(3)])
    return pts


def _lerp_chain(p0, p1, n=5):
    return [[p0[k] + (p1[k] - p0[k]) * (i / (n - 1)) for k in range(3)] for i in range(n)]


def build_wings(recipe):
    """Build sculpted 3D cambered bat wings seated flush onto the upper-rear back hair."""
    root = recipe['wing']['root']
    bone_uv = swatch_center('wing_bone')
    bone_hi_uv = swatch_center('wing_bone_light')
    bone_dk_uv = swatch_center('wing_bone_dark')
    out, bones = [], []

    for side, sign in (('left', -1.0), ('right', 1.0)):
        bname = f'predator_wing_{side}'
        pivot = [sign * root[0], root[1], root[2]]
        bones.append({'name': bname, 'parent': 'features_squash', 'pivot': pivot})

        def wp(u, v, w=0.0):
            return [sign * (root[0] + u), root[1] + v, root[2] + w]

        # Key anatomical wing landmarks (local out, up, back)
        p_sh   = wp(-0.12,  0.00, -0.20)  # compact shoulder socket anchored flush on curved rear bob corner
        p_root = wp( 0.00,  0.00,  0.00)
        p_elb  = wp( 1.45,  1.28,  0.42)
        p_wri  = wp( 3.45,  2.32,  0.78)  # high graceful wrist crest
        p_claw = wp( 3.26,  3.05,  0.54)  # crisp bat thumb spur
        p_knk  = wp( 6.05,  1.45,  1.22)
        t1     = wp( 8.25, -0.52,  1.86)  # graceful outer wingtip
        t2     = wp( 5.95, -2.48,  1.48)  # mid-outer finger tip
        t3     = wp( 3.30, -2.54,  0.98)  # inner-mid finger tip
        t4     = wp( 0.88, -1.32,  0.58)  # inner body membrane anchor (swept cleanly behind curved rear bob!)

        # Concave quadratic Bezier control points for the 3 iconic bat-wing scallops
        sc1_ctrl = wp(6.20, -0.55, 1.32)
        sc2_ctrl = wp(4.15, -1.20, 0.96)
        sc3_ctrl = wp(1.95, -0.82, 0.54)

        # Sculpted cambered 3D membrane panels across the 3 bays (watertight double-sided shells)
        # Bay 1 (outermost): leading arch (p_wri -> p_knk -> t1) down to scallop 1 (t2 -> t1)
        bay1_top = _quad_bezier(p_wri, p_knk, t1, 5)
        bay1_bot = _quad_bezier(t2, sc1_ctrl, t1, 5)
        out.append(_cambered_bay_shell(f'predator_membrane_{side}_outer', bay1_top, bay1_bot, 0.34, 0.16, bname, sign))

        # Bay 2 (middle): wrist->t2 outer finger to inner finger (wrist->t3), bottom is scallop 2 (t3 -> t2)
        bay2_top = _lerp_chain(wp(2.75, 1.92, 0.66), wp(3.92, 2.04, 0.88), 5)
        bay2_bot = _quad_bezier(t3, sc2_ctrl, t2, 5)
        out.append(_cambered_bay_shell(f'predator_membrane_{side}_mid', bay2_top, bay2_bot, 0.30, 0.16, bname, sign))

        # Bay 3 (innermost): shoulder->elbow->wrist leading arm down to scallop 3 (t4 -> t3)
        bay3_top = _quad_bezier(p_root, p_elb, p_wri, 5)
        bay3_bot = _quad_bezier(t4, sc3_ctrl, t3, 5)
        out.append(_cambered_bay_shell(f'predator_membrane_{side}_inner', bay3_top, bay3_bot, 0.24, 0.17, bname, sign))

        # Sculpted tapered wing skeleton (leading arm + shoulder socket + thumb claw + radiating finger spars)
        arm_chain = [p_sh, p_root, p_elb, p_wri, p_knk, t1]
        arm_radii = [0.28, 0.24, 0.21, 0.22, 0.16, 0.08]
        for i, (a, b, r0, r1) in enumerate(zip(arm_chain, arm_chain[1:], arm_radii, arm_radii[1:])):
            uv_c = bone_hi_uv if i in (2, 3) else bone_uv
            out.append(tube(f'predator_wing_ridge_{side}_{i}', a, b, r0, uv_c, bname, taper=r1, sides=6))

        # Thumb claw spur at wrist crest
        out.append(tube(f'predator_wing_claw_{side}', p_wri, p_claw, 0.14, bone_hi_uv, bname, taper=0.04, sides=6))

        # Radiating finger spars (slightly proud on both sides of the membrane so bones read crisply)
        for i, (start_p, end_p, r0, r1) in enumerate([
            (p_wri, t2, 0.15, 0.065),
            (p_wri, t3, 0.14, 0.060),
            (p_root, t4, 0.13, 0.055),
        ]):
            out.append(tube(f'predator_wing_finger_{side}_{i}', start_p, end_p, r0, bone_dk_uv if i == 2 else bone_uv, bname, taper=r1, sides=6))

    return out, bones


# ---------------------------------------------------------------------------
# Rig & dynamic figure-8 flight / wingbeat clips
# ---------------------------------------------------------------------------
BODY_FOLLOW_BONES = ('hair', 'bangs', 'rear_hair')


def weights_for(element, group, names, geometry):
    result = []
    is_face = element['name'].startswith('face_')
    for i in range(0, len(geometry), 8):
        if element['name'] in ('predator_body_surface', 'rounded_rump_mark') or is_face or group in BODY_FOLLOW_BONES:
            q = min(31.0, max(0.0, geometry[i + 1] / 9.328 * 32.0 - 0.5))
            lo = int(q)
            hi = min(31, lo + 1)
            result.append([names[f'soft_head_slice_{lo}_bend'], names[f'soft_head_slice_{hi}_bend'], round(q - lo, 7)])
        else:
            result.append([names[group], names[group], 0])
    return result


def build_rig(original, recipe, profile, wing_bones):
    rig = copy.deepcopy(original)
    # Remove Marisa's single-braid bones (same contract as subspecies/predator/author_species.py).
    removed = {b['name']: b['parent'] for b in rig['bones'] if b['name'].startswith('hand_right_braid_')}
    rig['bones'] = [b for b in rig['bones'] if b['name'] not in removed]
    for b in rig['bones']:
        while b['parent'] in removed:
            b['parent'] = removed[b['parent']]
    for clip in rig['clips'].values():
        for name in removed:
            clip['tracks'].pop(name, None)
        for name, channels in clip['tracks'].items():
            if name == 'world_motion':
                for k, v in channels.get('position', {}).items():
                    channels['position'][k] = [0, v[1], 0]
                channels.pop('rotation', None)

    rig['bones'].extend(wing_bones)

    # Resting folded wing pose across all base locomotion clips (idle, waddle, hop, etc.)
    wcfg = recipe['wing']
    fp_deg, fy_deg, fr_deg = wcfg['fold_pitch'], wcfg['fold_yaw'], wcfg['fold_roll']
    for clip in rig['clips'].values():
        for side, sign in (('left', -1.0), ('right', 1.0)):
            clip['tracks'][f'predator_wing_{side}'] = {
                'rotation': {'0': [fp_deg, sign * fy_deg, sign * fr_deg]}
            }

    # Walk sways head slices without moving features_lift: track back skin at the seated wing root!
    slice_bones = sorted(
        (b for b in rig['bones'] if b['name'].startswith('soft_head_slice_')),
        key=lambda b: b['pivot'][1],
    )
    for clip in rig['clips'].values():
        if 'features_lift' in clip['tracks'] or slice_bones[0]['name'] not in clip['tracks']:
            continue
        for b in wing_bones:
            if b['parent'] == 'features_squash':
                clip['tracks'][b['name']]['position'] = skin_shift(clip['tracks'], slice_bones, b['pivot'])

    # Dynamic aerodynamic figure-8 flight, dive, land, bite, perch, flap clips.
    def keys(pairs):
        return {str(round(t, 5)): [round(c, 5) + 0.0 for c in v] for t, v in pairs}

    # 1. predator_fly (0.60 s loop): figure-8 aerodynamic wingbeat (roll + leading-edge pitch + sweep yaw) + subtle buoyant bob
    fly_dur, steps = 0.60, 12
    fly_times = [i * fly_dur / steps for i in range(steps + 1)]
    fly_tracks = {
        'body_motion': {
            'rotation': keys([(t, [-5.5 - 1.5 * math.sin(t / fly_dur * math.tau - 0.5), 0.0, 0.0]) for t in fly_times]),
        },
        'body_stretch': {
            'scale': keys([(t, [1.0 - 0.012 * s, 1.0 + 0.022 * s, 1.0 - 0.012 * s])
                           for t in fly_times for s in [math.sin(t / fly_dur * math.tau - 1.2)]]),
        },
        'features_squash': {
            'scale': keys([(t, [1.0 - 0.012 * s, 1.0 + 0.022 * s, 1.0 - 0.012 * s])
                           for t in fly_times for s in [math.sin(t / fly_dur * math.tau - 1.2)]]),
        },
        'world_motion': {
            'position': keys([(t, [0.0, 0.35 * math.sin(t / fly_dur * math.tau - 1.3), 0.0]) for t in fly_times]),
        },
    }
    for side, sign in (('left', -1.0), ('right', 1.0)):
        fly_tracks[f'predator_wing_{side}'] = {
            'rotation': keys([
                (t, [
                    -2.0 + 11.0 * math.cos(ph),           # pitch: leading edge dips on downstroke, lifts on upstroke
                    sign * (-16.0 + 10.0 * math.cos(ph)), # yaw: negative sweeps back (+Z); -6 deg downstroke, -26 deg recovery (100% clear of bob hair!)
                    sign * (6.0 + 28.0 * math.sin(ph)),   # roll: -22 deg downstroke to +34 deg upstroke
                ])
                for t in fly_times for ph in [t / fly_dur * math.tau]
            ])
        }
    rig['clips']['predator_fly'] = {'duration': fly_dur, 'loop': True, 'tracks': fly_tracks}

    # 2. predator_flap (0.80 s two-beat grounded wing flap, sole stays on y=0, synchronized features_squash = zero cap clip!)
    beat, fsteps = 0.40, 16
    ftimes = [i * 2.0 * beat / fsteps for i in range(fsteps + 1)]
    flap_scale = keys([
        (t, [1.0 - 0.008 * s, 1.0 + 0.006 + 0.016 * s, 1.0 - 0.008 * s])
        for t in ftimes for s in [math.sin(t / beat * math.tau - math.pi * 1.15)]
    ])
    flap_tracks = {
        'body_motion': {
            'rotation': keys([(t, [-2.2 - 1.1 * math.sin(t / beat * math.tau - math.pi / 2.0), 0.0, 0.0]) for t in ftimes]),
        },
        'body_stretch': {'scale': flap_scale},
        'features_squash': {'scale': flap_scale},
        'world_motion': {'position': keys([(0.0, [0.0, 0.0, 0.0])])},
    }
    for side, sign in (('left', -1.0), ('right', 1.0)):
        flap_tracks[f'predator_wing_{side}'] = {
            'rotation': keys([
                (t, [
                    -2.0 + 10.0 * math.cos(ph),
                    sign * (-15.0 + 9.0 * math.cos(ph)),
                    sign * (5.0 + 30.0 * math.sin(ph)),
                ])
                for t in ftimes for ph in [t / beat * math.tau]
            ])
        }
    rig['clips']['predator_flap'] = {'duration': 2.0 * beat, 'loop': True, 'tracks': flap_tracks}

    # 3. Preserve dive / land / bite / perch / tease / mantle clips cleanly on the same rig.
    compat_cfg = {
        'body_profile': profile,
        'wing': {'root': wcfg['root'], 'fold_yaw': fy_deg, 'fold_roll': -fr_deg},
    }
    for name, dur, amp, tilt, loop in [
        ('predator_dive', 0.6, 13, -18, True),
        ('predator_land', 0.8, 34, 10, False),
        ('predator_bite', 0.8, 9, -14, False),
    ]:
        tracks = {'body_motion': {'rotation': {'0': [tilt, 0, 0]}}, 'world_motion': {'position': {'0': [0, 0, 0]}}}
        for side, sign in (('left', -1.0), ('right', 1.0)):
            wkeys = {
                str(round(i * dur / 8, 5)): [0, sign * (10 if name != 'predator_bite' else 26), sign * amp * math.sin(i * math.tau / 8)]
                for i in range(9)
            }
            if name == 'predator_land':
                wkeys[str(dur)] = [fp_deg, sign * fy_deg, sign * fr_deg]
            tracks[f'predator_wing_{side}'] = {'rotation': wkeys}
        if name == 'predator_bite':
            tracks['face_mouth'] = {'scale': {'0': [1, 1, 1], '.2': [1.15, 1.25, 1], '.4': [1, 0.9, 1], '.8': [1, 1, 1]}}
        entry = {'duration': dur, 'loop': loop, 'tracks': tracks}
        if name == 'predator_dive':
            entry['parameters'] = {'tilt_max': 20, 'tilt_why': 'The airborne dive pitches the whole body nose-down at the prey below the perch.'}
        elif name == 'predator_bite':
            entry['parameters'] = {'tilt_max': 16, 'tilt_why': 'The lunge drives the whole body forward into the bite at the prey.'}
        rig['clips'][name] = entry

    # Perch clip
    tight = (fy_deg + 4.0, fr_deg - 4.0)
    ruffle = [
        (0, *tight), (1.95, *tight), (2.07, 22, 6), (2.15, 34, -10),
        (2.23, 22, 6), (2.31, 34, -10), (2.39, 28, -2), (2.65, *tight), (3.2, *tight),
    ]
    perch_scale = keys([(0, [1, 1, 1]), (1.6, [0.996, 1.012, 0.996]), (3.2, [1, 1, 1])])
    rig['clips']['predator_perch'] = {
        'duration': 3.2, 'loop': True,
        'tracks': {
            'body_motion': {'rotation': keys([(0, [-4, 0, 0]), (0.8, [-4.4, 0, 0]), (1.6, [-4.8, 0, 0]),
                                              (2.05, [-4.4, 0, 1.2]), (2.25, [-4.2, 0, -0.6]), (2.6, [-4.2, 0, 0]), (3.2, [-4, 0, 0])])},
            'body_stretch': {'scale': perch_scale},
            'features_squash': {'scale': perch_scale},
            'world_motion': {'position': keys([(0, [0, 0, 0])])},
            'predator_wing_left': {'rotation': keys([(0, [fp_deg, -tight[0], -tight[1]])])},
            'predator_wing_right': {'rotation': keys([(t, [fp_deg, y, r]) for t, y, r in ruffle])},
        },
    }
    rig['clips'].update(tease_moves(compat_cfg, wing_bones))
    root_pivot = next(b['pivot'] for b in rig['bones'] if b['name'] == 'root')
    mantles = mantle_moves(compat_cfg, wing_bones, root_pivot)
    # Wing root is now natively seated on the back hair; remove the legacy 1.30 X tuck offset.
    for mclip in mantles.values():
        for wname in ('predator_wing_left', 'predator_wing_right'):
            if wname in mclip['tracks']:
                mclip['tracks'][wname].pop('position', None)
    rig['clips'].update(mantles)
    return rig


# ---------------------------------------------------------------------------
# Self-check geometry audit (clearance, seating, hair/cap separation)
# ---------------------------------------------------------------------------
def audit_geometry(model, recipe):
    """Run quantitative rest-pose checks on hair-cap clearance, bang-skin hug, and wing seating."""
    parts = {p['name']: p for p in model['parts']}
    verts = model['vertices']

    def p_pts(name):
        p = parts[name]
        return [(verts[(p['start'] + i) * 8], verts[(p['start'] + i) * 8 + 1], verts[(p['start'] + i) * 8 + 2])
                for i in range(p['count'])]

    hair_pts = [pt for name in parts if 'hair' in name or 'bang' in name for pt in p_pts(name)]
    cap_dome_pts = p_pts('predator_cap_dome')
    cap_band_pts = p_pts('predator_cap_band')
    bang_pts = [pt for name in parts if 'bang' in name for pt in p_pts(name)]
    body_pts = p_pts('predator_body_surface')

    hair_top_y = max(pt[1] for pt in hair_pts)
    cap_top_y = max(pt[1] for pt in cap_dome_pts)
    cap_bot_y = min(pt[1] for pt in p_pts('predator_cap_brim_base'))
    bang_min_z = min(pt[2] for pt in bang_pts)
    bang_max_z_low = max(pt[2] for pt in bang_pts if pt[1] < 8.0)
    body_front_z = min(pt[2] for pt in body_pts)

    # Check whether any hair point above cap_band bottom protrudes radially outside the cap dome/band envelope.
    cz = recipe['cap']['center_z']
    band_rx, band_rz = recipe['cap']['band_rx'], recipe['cap']['band_rz']
    hair_above_band = [pt for pt in hair_pts if pt[1] > recipe['cap']['base_y'] + 0.72]
    max_norm_r = max(
        (abs(pt[0] / band_rx) ** 2.35 + abs((pt[2] - cz) / band_rz) ** 2.35) ** (1.0 / 2.35)
        for pt in hair_above_band
    ) if hair_above_band else 0.0

    # Check wing root seating distance to back hair outer surface near y=6.75, |x|~4.45.
    wx, wy, wz = recipe['wing']['root']
    back_near = [pt for name in parts if 'hair_back' in name for pt in p_pts(name)
                 if abs(abs(pt[0]) - wx) < 0.9 and abs(pt[1] - wy) < 0.9]
    back_z_at_root = max(pt[2] for pt in back_near) if back_near else 0.0

    return {
        'part_count': len(model['parts']),
        'triangle_count': len(verts) // 24,
        'bone_count': len(model['bones']),
        'hair_top_y': round(hair_top_y, 3),
        'cap_height_span': [round(cap_bot_y, 3), round(cap_top_y, 3)],
        'cap_volume_height': round(cap_top_y - cap_bot_y, 3),
        'bang_z_range_below_y8': [round(bang_min_z, 3), round(bang_max_z_low, 3)],
        'body_front_z': round(body_front_z, 3),
        'hair_above_band_max_norm_r': round(max_norm_r, 3),
        'back_hair_z_at_wing_root': round(back_z_at_root, 3),
        'wing_root_z': wz,
        'wing_root_embed': round(back_z_at_root - wz, 3),
    }


def export_draft():
    recipe = read(HERE / 'recipe.json')
    profile = read((HERE / recipe['body_standard']).resolve())['body_profile']
    shared_dir = LIB / 'assembled/marisa'
    shared_bb = read(shared_dir / 'marisa.bbmodel')
    original_rig = read(shared_dir / 'animation-rig.json')
    shared_neutral = Image.open(shared_dir / 'textures/neutral.png').convert('RGBA')

    # 1. Assemble elements in canonical index order (0: body, 1..10: curved face_*, then rump/anatomy, hair, cap, wings).
    elements = [build_body(profile, swatch_center('skin'))]
    face_boxes = {}
    for elem, group in zip(shared_bb['elements'], original_rig['groups']):
        if not elem['name'].startswith('face_'):
            continue
        e = copy.deepcopy(elem)
        e['bone'] = group
        elements.append(e)
        # Compute exact pixel UV box of the front face for texture composition.
        us = [uv[0] for f in e['faces'].values() for uv in f['uv'].values()]
        vs = [uv[1] for f in e['faces'].values() for uv in f['uv'].values()]
        face_boxes[e['name']] = (round(min(us)), round(min(vs)), round(max(us)), round(max(vs)))

    for elem, group in zip(shared_bb['elements'], original_rig['groups']):
        if elem['name'] != 'rounded_rump_mark' and not group.startswith('anatomy_'):
            continue
        e = copy.deepcopy(elem)
        e['bone'] = group
        if e['name'] == 'rounded_rump_mark':
            for face in e['faces'].values():
                face['uv'] = {k: [v[0] + 48, v[1] + 48] for k, v in face['uv'].items()}
        elements.append(e)

    elements.extend(build_hair(recipe, profile))
    elements.extend(build_cap(recipe))
    wing_elems, wing_bones = build_wings(recipe)
    elements.extend(wing_elems)

    # 2. Build rig + weights + runtime model JSON strictly in drafts/predator-redesign/output/.
    rig = build_rig(original_rig, recipe, profile, wing_bones)
    rig['groups'] = [e['bone'] for e in elements]
    rig['element_vertex_counts'] = [len(vertices(e, 256)) // 8 for e in elements]
    names = {b['name']: i for i, b in enumerate(rig['bones'])}

    flat, weights, parts = [], [], []
    for e in elements:
        vv = vertices(e, 256)
        start = len(weights)
        for i in range(0, len(vv), 24):
            a = [vv[i + 8 + k] - vv[i + k] for k in range(3)]
            b = [vv[i + 16 + k] - vv[i + k] for k in range(3)]
            n = [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]
            if sum(n[k] * vv[i + 5 + k] for k in range(3)) < 0:
                vv[i + 8:i + 24] = vv[i + 16:i + 24] + vv[i + 8:i + 16]
        weights.extend(weights_for(e, e['bone'], names, vv))
        flat.extend(round(v, 7) for v in vv)
        part = {
            'name': e['name'],
            'start': start,
            'count': len(vv) // 8,
            'anatomy': e['bone'].removeprefix('anatomy_') if e['bone'].startswith('anatomy_') else '',
        }
        if e['name'].startswith('face_'):
            part['feature_bone'] = names[e['bone']]
        parts.append(part)

    rig['vertex_weights'] = weights
    rig['binding_mode'] = 'two_bone_linear_skinning'

    clips = {}
    for cname, clip in rig['clips'].items():
        entry = {
            'duration': clip['duration'],
            'loop': clip['loop'],
            'tracks': [
                {
                    'bone': names[bone],
                    'channel': ch,
                    'keys': [[float(t), *val] for t, val in sorted(kmap.items(), key=lambda pair: float(pair[0]))],
                }
                for bone, chs in clip['tracks'].items()
                for ch, kmap in chs.items()
            ],
        }
        for opt in ('parameters', 'markers', 'expression_spans', 'expression_yield'):
            if opt in clip:
                entry[opt] = clip[opt]
        clips[cname] = entry

    behavior = {k: clips.pop(k) for k in list(clips) if k.startswith('predator_')}
    runtime_model = {
        'format': 1,
        'id': 'remilia',
        'units_per_block': 16,
        'house': False,
        'texture_size': 256,
        'vertices': flat,
        'weights': weights,
        'parts': parts,
        'bones': [
            {'name': b['name'], 'parent': -1 if b['parent'] is None else names[b['parent']], 'pivot': b['pivot']}
            for b in rig['bones']
        ],
        'clips': clips,
        'behavior_clips': behavior,
    }

    # 3. Paint base atlas + compose required draft expressions (neutral, open_smile, angry, biting).
    out_dir = HERE / 'output'
    tex_dir = out_dir / 'textures'
    tex_dir.mkdir(parents=True, exist_ok=True)

    base_atlas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    base_atlas.paste(shared_neutral.crop((144, 144, 176, 176)), (192, 192))
    for rect in [(1, 49, 2, 50), (111, 111, 112, 112)]:
        base_atlas.paste(shared_neutral.crop(rect), rect[:2])
    paint_pixel_swatches(base_atlas, recipe['palette'])

    tex_hashes = {}
    for expr in ('neutral', 'open_smile', 'angry', 'biting'):
        atlas = compose_face_atlas(base_atlas, expr, recipe, face_boxes)
        tpath = tex_dir / f'{expr}.png'
        atlas.save(tpath)
        tex_hashes[expr] = sha(tpath)

    # 4. Save BBModel, animation-rig.json, and draft runtime remilia.json strictly inside drafts/predator-redesign/output/.
    uid = lambda key: str(uuid.uuid5(uuid.NAMESPACE_URL, 'mcyukkuri/drafts/predator-redesign/remilia/' + key))
    nodes = {b['name']: {'name': b['name'], 'uuid': uid('bone/' + b['name']), 'origin': b['pivot'], 'children': []}
             for b in rig['bones']}
    for e in elements:
        e['uuid'] = uid(e['name'])
        nodes[e['bone']]['children'].append(e['uuid'])
    for b in rig['bones']:
        if b['parent']:
            nodes[b['parent']]['children'].append(nodes[b['name']])

    png_bytes = (tex_dir / 'neutral.png').read_bytes()
    bb = copy.deepcopy(shared_bb)
    bb.update(
        name=recipe['label'],
        elements=elements,
        animations=[],
        resolution={'width': 256, 'height': 256},
        outliner=[nodes[b['name']] for b in rig['bones'] if not b['parent']],
    )
    bb['meta']['model_format'] = 'free'
    bb['textures'] = [{
        **shared_bb['textures'][0],
        'name': 'remilia.png',
        'path': 'remilia.png',
        'source': 'data:image/png;base64,' + base64.b64encode(png_bytes).decode('ascii'),
        'width': 256, 'height': 256, 'uv_width': 256, 'uv_height': 256,
    }]
    save_json(out_dir / 'remilia.bbmodel', bb)
    save_json(out_dir / 'animation-rig.json', rig)
    save_json(out_dir / 'remilia.json', runtime_model)

    audit = audit_geometry(runtime_model, recipe)
    manifest = {
        'status': recipe['status'],
        'scope': 'adult remilia representative draft only (no assembled or runtime changes)',
        'audit': audit,
        'textures': tex_hashes,
        'face_boxes': face_boxes,
    }
    save_json(out_dir / 'manifest.json', manifest, pretty=True)
    print(json.dumps(audit, indent=2))


if __name__ == '__main__':
    export_draft()
