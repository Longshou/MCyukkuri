"""Author both predator species (Remilia and Flandre) from the approved predator-redesign recipe.

Owns remilia/flandre geometry, pixel-art swatches, ruby eyes, E10/E13 fanged mouths, numeric clips and BBModels.
Only mouth parts with visible interiors take canines. The bite has its own authored mouth tile.
"""
from pathlib import Path
import base64
import copy
import hashlib
import json
import math
import sys
import uuid
from PIL import Image

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
sys.path[:0] = [str(HERE), str(LIB / 'ecology/house-yukkuri'), str(LIB), str(LIB / 'tools')]
import face_palette as fp  # noqa: E402
from mesh_geometry import mesh, vertices  # noqa: E402
from species_geometry import body as build_body, tube  # noqa: E402


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8-sig'))


def save(path, data, pretty=False):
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


# ---------------------------------------------------------------------------
# Atlas layout (256x256, zero overlap with standard 0..128 face quadrant)
# ---------------------------------------------------------------------------
SWATCH_BOXES = {
    'skin':            (128, 0, 144, 16),
    'hair':            (144, 0, 160, 16),
    'hair_light':      (160, 0, 176, 16),
    'hair_dark':       (176, 0, 192, 16),
    'hair_deep':       (192, 0, 208, 16),
    'cap':             (128, 16, 144, 32),
    'cap_light':       (144, 16, 160, 32),
    'cap_shade':       (160, 16, 176, 32),
    'cap_deep':        (176, 16, 192, 32),
    'ribbon':          (192, 16, 208, 32),
    'ribbon_light':    (208, 16, 224, 32),
    'ribbon_dark':     (224, 16, 240, 32),
    'wing_bone':       (128, 32, 144, 48),
    'wing_bone_light': (144, 32, 160, 48),
    'wing_bone_dark':  (160, 32, 176, 48),
}
WING_MEMBRANE_UV = (128, 64, 192, 128)
CAP_DOME_UV = (192, 64, 256, 128)

BODY_FOLLOW_BONES = ('hair', 'bangs', 'rear_hair')


def weights_for(element, group, names, geometry):
    """Continuous two-bone slice skinning for body, rump mark, all curved face cards and scalp hair."""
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


def swatch_uv(key, inset=0.5):
    u0, v0, u1, v1 = SWATCH_BOXES[key]
    return [u0 + inset, v0 + inset, u1 - inset, v1 - inset]


def swatch_center(key):
    u0, v0, u1, v1 = SWATCH_BOXES[key]
    return [(u0 + u1) * 0.5 + 0.5, (v0 + v1) * 0.5 + 0.5]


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
        u0, v0, u1, v1 = SWATCH_BOXES[key]
        c_base = (*base_rgb, 255)
        c_hi = _mix(base_rgb, hi_rgb, 0.52)
        c_sh = _mix(base_rgb, sh_rgb, 0.42)
        for dy in range(16):
            for dx in range(16):
                col = c_base
                if (dx in (2, 3) and 2 <= dy <= 6) or (dx in (9, 10) and 8 <= dy <= 13) or (dx == 14 and 3 <= dy <= 7):
                    col = c_hi
                elif (dx == 6 and 4 <= dy <= 11) or (dx == 12 and 1 <= dy <= 8) or (dx == 0 and 9 <= dy <= 14):
                    col = c_sh
                px[u0 + dx, v0 + dy] = col

    def paint_cloth_tile(key, base_rgb, hi_rgb, sh_rgb):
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

    # 64x64 bat-wing membrane tile (4x4 texel blocks matching Hakkei pixel density).
    u0, v0, u1, v1 = WING_MEMBRANE_UV
    c_dk = (*pal['wing_membrane_dark'], 255)
    c_mid = (*pal['wing_membrane'], 255)
    c_hi = (*pal['wing_membrane_light'], 255)
    c_edge = _mix(pal['wing_membrane_light'], pal['wing_bone_light'], 0.30)
    for by in range(16):
        for bx in range(16):
            if by <= 2 or bx in (0, 15) or by == 15:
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

    # 64x64 gathered mob-cap dome tile.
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
# Face styling: ruby-crimson eyes (enclosed-iris rule) + E10/E13 14x12 fangs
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
    """Recolor standard open brown irises to vivid ruby-crimson; leave closed, blank and grey dead eyes intact."""
    outline = (*pal['eye_outline'], 255)
    iris = (*pal['eye_iris'], 255)
    glow = (*pal['eye_glow'], 255)
    mid = (*pal['eye_mid'], 255)
    px = atlas.load()
    for x0, y0, x1, y1 in eye_boxes:
        w, h = x1 - x0, y1 - y0
        opaque = {(x - x0, y - y0) for y in range(y0, y1) for x in range(x0, x1) if px[x, y][3] > 128}
        if not opaque:
            continue
        colors = {px[x0 + cx, y0 + cy][:3] for cx, cy in opaque}
        has_warm_iris = bool(colors & IRIS_GLOW_SET) or (
            bool(colors & IRIS_DARK) and bool(colors & IRIS_HIGHLIGHTS) and len(opaque) >= 24
        )
        if not has_warm_iris:
            continue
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
                is_edge = any((cx + dx, cy + dy) not in opaque for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                px[x0 + cx, y0 + cy] = outline if is_edge else (mid if cy >= h * 0.63 else iris)


def open_mouths():
    """Atlas composition preserves the pixels, including those of legacy files named by a different hash."""
    folder = LIB / 'expressions/parts'
    parts = read(folder / 'catalog.json')['parts']
    return {Image.open(folder / (stem + '.png')).convert('RGBA').tobytes()
            for name, part in parts.items() if parts[part.get('frame_of', name)].get('open')
            for stem in part['files']}


def corner_drool(names):
    folder = LIB / 'expressions/parts'
    parts = read(folder / 'catalog.json')['parts']
    return {Image.open(folder / (stem + '.png')).convert('RGBA').tobytes() for name in names for stem in parts[name]['files']}


def fang_tile(tile):
    """Clip ivory canines, two pixels tall where the mouth has the room, to the upper corners of the visible cavity."""
    px = tile.load()
    left, top, right, bottom = tile.getbbox()
    fill = {fp.MOUTH_CAVITY, fp.MOUTH_TONGUE, fp.MOUTH_SOFT_FILL, fp.MOUTH_TONGUE_HI, fp.MOUTH_DRY_MID}
    center = (left + right) // 2
    rows = []
    for y in range(top, bottom):
        half = [[x for x in span if px[x, y] in fill] for span in (range(left, center), range(center, right))]
        if all(half):
            rows.append((y, half[0][0], half[1][-1], min(map(len, half))))
    if not rows:
        return tile
    # The highest row that leaves cavity between the fangs; a slit narrower than that takes its widest row.
    apart = min(3, max(rx - lx for _, lx, rx, _ in rows))
    y, lx, rx, half = next(row for row in rows if row[2] - row[1] >= apart)
    fangs = [(lx, y), (rx, y)]
    for low in ((lx, rx), (lx - 1, rx + 1)):  # straight down, or along the slope of a downturned mouth
        if apart > 1 and y + 1 < bottom and all(px[x, y + 1] in fill for x in low):
            fangs += [(x, y + 1) for x in low]
            if low[0] == lx and half >= 3 and apart >= 3 and rx - lx >= 4:
                fangs += [(lx + 1, y), (rx - 1, y)]
            break
    for spot in fangs:
        px[spot] = fp.MOUTH_TEETH
    return tile


def variant_recipe(shared, ident):
    variant = shared['variants'][ident]
    mouths = {}
    for names, start, rows in shared['mouth_tiles']:
        blank = ['.' * 14] * 12
        blank[start:start + len(rows)] = rows
        for name in names.split():
            if name in mouths:
                raise ValueError('Duplicate mouth: ' + name)
            mouths[name] = blank
    return dict(
        shared,
        id=ident,
        label=variant['label'],
        wing_type=variant['wing_type'],
        fang_mouths=mouths,
        open_parts=open_mouths(),
        corner_parts=corner_drool(shared['corner_drool']['parts']),
        palette=shared['palette'] | variant['palette'],
        wing=shared['wing'] | variant['wing'],
    )


def style_mouth_box(atlas, mouth_box, recipe, preset_id=None):
    """Only a shared open mouth can be replaced with a curated tile or receive inset fangs."""
    raw = atlas.crop(mouth_box).resize(fp.SLOT_SIZES['face_mouth'], Image.Resampling.NEAREST)
    if raw.tobytes() not in recipe['open_parts']:
        return atlas
    raw_sha = hashlib.sha256(raw.tobytes()).hexdigest()[:16]
    mouths = recipe['fang_mouths']
    name = preset_id if preset_id in mouths else recipe['open_mouth_part_map'].get(raw_sha)
    tile = fp.draw_grid(mouths[name]) if name else fang_tile(raw)
    if tile.size != fp.SLOT_SIZES['face_mouth'] or any(
        c[3] and c not in fp.ALLOWED_MOUTH_COLORS for _, c in (tile.getcolors(4096) or [])
    ):
        raise ValueError(f'Invalid mouth tile for {recipe["id"]}/{preset_id or "composed"}')
    if tile.getbbox() and not any(c == fp.MOUTH_TEETH for _, c in (tile.getcolors(4096) or [])):
        raise ValueError(f'Missing fang on {recipe["id"]}/{preset_id or "composed"}')
    atlas.paste(tile.resize((mouth_box[2] - mouth_box[0], mouth_box[3] - mouth_box[1]), Image.Resampling.NEAREST), mouth_box[:2])
    return atlas


def style_drool(atlas, box, recipe):
    """The corner of a fanged chewing mouth lies further in than the shared one; its drool goes with it."""
    size = fp.SLOT_SIZES['face_effect_mouth']
    raw = atlas.crop(box).resize(size, Image.Resampling.NEAREST)
    if raw.tobytes() in recipe['corner_parts']:
        moved = Image.new('RGBA', size)
        moved.paste(raw, tuple(recipe['corner_drool']['shift']))
        atlas.paste(moved.resize((box[2] - box[0], box[3] - box[1]), Image.Resampling.NEAREST), box[:2])
    return atlas


def apply_fangs(atlas, ident):
    """Style the shared mouth on a remains atlas."""
    shared = read(HERE / 'species.json')
    if ident not in shared['variants']:
        return atlas
    recipe = variant_recipe(shared, ident)
    styled = atlas.copy().convert('RGBA')
    mouth_box = tuple(shared['fangs']['uv'])
    return style_mouth_box(styled, mouth_box, recipe, preset_id=None)


def style_for(ident):
    """Return a repaint(atlas) hook for character_appearance.apply_style so every composed standard face
    receives ruby-crimson eyes, E10/E13 fanged mouth, species brows, and untouched shared blush."""
    shared = read(HERE / 'species.json')
    recipe = variant_recipe(shared, ident)
    shared_bb = read(LIB / 'assembled/marisa/marisa.bbmodel')
    boxes = {}
    for e in shared_bb['elements']:
        if e['name'].startswith('face_'):
            us = [uv[0] for f in e['faces'].values() for uv in f['uv'].values()]
            vs = [uv[1] for f in e['faces'].values() for uv in f['uv'].values()]
            boxes[e['name']] = (round(min(us)), round(min(vs)), round(max(us)), round(max(vs)))
    eye_boxes = [boxes['face_eye_left'], boxes['face_eye_right']]
    mouth_box = tuple(shared['fangs']['uv'])

    def repaint(atlas):
        styled = atlas.copy().convert('RGBA')
        recolor_ruby_eyes(styled, eye_boxes, recipe['palette'])
        style_mouth_box(styled, mouth_box, recipe, preset_id=None)
        style_drool(styled, boxes['face_effect_mouth'], recipe)
        return fp.recolor_brows(styled, ident)

    return repaint


# ---------------------------------------------------------------------------
# Geometry builders (approved predator-redesign voxel-beveled hair, plush cap, 3D wings)
# ---------------------------------------------------------------------------
def loft(name, rings, bone, colors):
    """Closed sections in XZ order, with an independent UV seam on every strip."""
    n = len(rings[0])
    points = [p for row in rings for p in row]
    faces, uvs = [], []

    def triangle(indices, coords):
        faces.append(indices)
        uvs.append(coords)

    for j in range(len(rings) - 1):
        for i in range(n):
            a = j * n + i
            b = j * n + (i + 1) % n
            paint = colors(j, i) if callable(colors) else colors
            if isinstance(paint, str):
                uv = [swatch_center(paint)] * 4
            else:
                u, v, r, t = paint
                uv = [[u, t], [r, t], [r, v], [u, v]]
            triangle([a, a + n, b + n], [uv[0], uv[3], uv[2]])
            triangle([a, b + n, b], [uv[0], uv[2], uv[1]])

    for row in (0, len(rings) - 1):
        center = len(points)
        points.append([sum(p[k] for p in rings[row]) / n for k in range(3)])
        for i in range(n):
            a = row * n + i
            b = row * n + (i + 1) % n
            paint = colors(max(0, row - 1), i) if callable(colors) else colors
            uv = swatch_center(paint) if isinstance(paint, str) else paint[:2]
            triangle([center, b, a] if row else [center, a, b], [uv] * 3)
    e = mesh(name, points, faces, uvs)
    e['bone'] = bone
    return e


def rounded_box(x, y, z, w, d):
    """Bevel the four vertical edges; keep broad, flat pixel faces."""
    return [[x + w * a, y, z + d * b] for a, b in (
        (-0.79, -1), (0.79, -1), (1, -0.67), (1, 0.67),
        (0.79, 1), (-0.79, 1), (-1, 0.67), (-1, -0.67))]


def build_hair(recipe):
    h = recipe['hair']
    flat = h['fringe_depth']
    out = []
    scalp = [rounded_box(0, y, z, w, d) for y, z, w, d in (
        (7.60, 0.23, 5.95, 5.24), (7.91, 0.28, 6.21, 5.27), (8.46, 0.28, 6.17, 4.92), (9.12, 0.30, 5.76, 4.54),
        (9.65, 0.32, 4.98, 3.92), (9.97, 0.35, 3.77, 3.11), (10.09, 0.35, 2.26, 2.02))]
    out.append(loft('predator_hair_crown', scalp, 'hair', 'hair'))

    def lock(name, bone, rows, color='hair'):
        def paint(j, i):
            if j == 0 and len(rows) >= 5:
                return 'hair_dark'
            u, v, r, t = swatch_uv(color)
            scale = (t - v) / (rows[-1][0] - rows[0][0])
            return (u, v + scale * (rows[-1][0] - rows[j + 1][0]), r, v + scale * (rows[-1][0] - rows[j][0]))
        out.append(loft('predator_' + name, [rounded_box(x, y, z, w, d) for y, x, z, w, d in rows], bone, paint))

    if recipe['id'] == 'remilia':
        fringe = [
            (-4.96, 1.16, -5.34, 0.53, 5.96, 0.24),
            (-3.27, 1.19, -3.53, 0.62, 7.04, 0.11),
            (-1.65, 1.03, -1.47, 0.40, 6.54, 0.17),
            ( 0.28, 1.31, -0.12, 0.36, 6.02, 0.00),
            ( 1.94, 1.05,  1.59, 0.46, 6.71, 0.09),
            ( 3.48, 1.10,  3.66, 0.59, 7.12, 0.16),
            ( 5.01, 1.09,  5.42, 0.51, 6.04, 0.26)]
    else:
        fringe = [
            (-4.93, 1.14, -5.17, 0.47, 6.11, 0.25),
            (-3.44, 1.18, -3.78, 0.57, 7.11, 0.16),
            (-1.96, 1.12, -1.58, 0.43, 6.69, 0.07),
            (-0.38, 1.32,  0.16, 0.37, 6.08, 0.00),
            ( 1.52, 1.08,  1.46, 0.42, 6.51, 0.16),
            ( 3.18, 1.19,  3.55, 0.63, 7.01, 0.10),
            ( 4.98, 1.14,  5.37, 0.52, 5.93, 0.23)]
    for i, (root, width, tip, end, y, inset) in enumerate(fringe):
        rows = []
        for height, sweep, spread, depth in (
                (y, 0, 0, 0.14), (y + 0.30, 0.05, 0.04, 0.10),
                (y + 0.36, 0.13, 0.36, 0.07), (y + 0.70, 0.20, 0.45, 0.04),
                (y + 0.77, 0.32, 0.75, 0.02), (8.23, 0.59, 1, 0),
                (8.78, 0.79, 1, 0.21), (9.53, 1, 0.95, 0.75)):
            x = tip + (root - tip) * sweep
            w = end + (width - end) * spread
            rows.append((height, x, -flat + inset + depth + 0.55, w, 0.55))
        lock('bang_' + str(i), 'bangs', rows)

    for side, s in (('left', -1), ('right', 1)):
        width = h['cheek_width']
        lock('hair_cheek_' + side, 'hair', [
            (1.64, s * 5.69, -4.02, 0.38, 0.55), (1.99, s * 5.82, -4.04, 0.53, 0.62),
            (2.09, s * 6.03, -4.04, 0.75, 0.72), (2.62, s * 6.23, -4.01, 0.86, 0.81),
            (3.48, s * 6.37, -3.92, 0.87, 0.97), (5.34, s * 6.32, -3.90, 0.90, 1.02),
            (6.53, s * 6.13, -3.87, 0.97, 1.08), (7.84, s * 5.87, -3.58, 0.96, 1.24),
            (9.36, s * 5.04, -2.95, 0.85, 1.28)])
        for i, (z, d, bottom) in enumerate(((-2.13, 1.19, 1.18), (0.09, 1.27, 1.55), (2.41, 1.34, 1.20), (4.09, 1.07, 1.84))):
            x = width - 0.91 - (0.68 if i == 3 else 0)
            lock(f'hair_side_{side}_{i}', 'hair', [
                (bottom, s * (x + 0.53), z, 0.45, d * 0.57), (bottom + 0.40, s * (x + 0.55), z, 0.58, d * 0.64),
                (bottom + 0.48, s * (x + 0.26), z, 0.91, d * 0.90), (bottom + 1.18, s * (x + 0.09), z, 0.98, d),
                (4.26, s * x, z, 0.95, d), (6.56, s * (x - 0.18), z, 0.91, d),
                (7.98, s * (x - 0.54), z * 0.94, 0.90, d), (9.34, s * (x - 1.36), z * 0.85, 0.84, d * 0.90)])
    for i in range(-3, 4):
        x = i * 1.69
        z = h['back_depth'] - 0.032 * x * x
        bottom = [3.05, 2.72, 2.23, 1.92][abs(i)]
        lock(f'hair_back_{i + 3}', 'rear_hair', [
            (bottom, x * 1.09, z - 0.61, 0.49, 0.51), (bottom + 0.38, x * 1.08, z - 0.61, 0.68, 0.61),
            (bottom + 0.43, x * 1.04, z - 0.65, 0.87, 0.77), (4.26, x, z - 0.81, 1.00, 0.95),
            (6.55, x, z - 0.89, 0.99, 0.87), (7.76, x * 0.98, z - 1.14, 1.05, 0.84),
            (9.39, x * 0.85, z - 1.70, 0.94, 0.82)])

    cap = recipe['cap']
    for piece in out:
        for p in piece['vertices'].values():
            x, y, z = p
            if y <= 6.4:
                continue
            z -= cap['center_z']
            r = math.hypot(abs(x / cap['band_rx']) ** (1 / 0.89), abs(z / cap['band_rz']) ** (1 / 0.89)) ** 0.89
            limit = max(0.915, 1.41 - 0.165 * (y - 6.4))
            if r > limit:
                p[0] = x * limit / r
                p[2] = z * limit / r + cap['center_z']

    if recipe['id'] == 'flandre':
        lock('ponytail', 'hair', [
            (1.94, -6.55, -3.96, 0.18, 0.38), (2.20, -6.80, -4.08, 0.36, 0.63),
            (2.50, -7.01, -4.12, 0.45, 0.79), (2.65, -7.07, -4.14, 0.54, 0.91),
            (3.34, -7.12, -4.10, 0.65, 1.02), (4.02, -7.03, -4.06, 0.73, 1.15),
            (4.79, -6.82, -4.01, 0.69, 1.10), (5.39, -6.67, -3.97, 0.56, 0.97),
            (5.99, -6.47, -3.88, 0.51, 0.86), (6.81, -6.18, -3.52, 0.61, 0.88),
            (7.75, -5.87, -3.04, 0.67, 0.91)])
        out.append(loft(
            'predator_ponytail_tie',
            [rounded_box(-x, y, -4.10, w, d) for x, y, w, d in (
                (6.72, 5.22, 0.71, 1.06), (6.68, 5.38, 0.78, 1.16),
                (6.53, 5.73, 0.77, 1.15), (6.48, 5.86, 0.75, 1.14),
                (6.44, 6.02, 0.70, 1.06))],
            'hair', lambda j, i: ('ribbon_dark', 'ribbon', 'cap_light', 'ribbon')[j]))
    return out


def build_cap(recipe):
    cfg = recipe['cap']
    y0, z0 = cfg['base_y'], cfg['center_z']
    n = cfg['pleats'] * 4

    def ring(rx, rz, height, gather=0, drape=0, lobes=16):
        result = []
        for i in range(n):
            a = math.tau * i / n
            fold = math.cos(lobes * a)
            x = math.copysign(abs(math.sin(a)) ** 0.89, math.sin(a))
            z = -math.copysign(abs(math.cos(a)) ** 0.89, math.cos(a))
            lift = (0.23 * z * z - 0.12) * min(1, rx / 5)
            result.append([(rx + gather * fold) * x, y0 + height + lift - drape * fold, z0 + (rz + gather * fold) * z])
        return result

    rx, rz = cfg['ruffle_rx'], cfg['ruffle_rz']
    bx, bz = cfg['band_rx'], cfg['band_rz']
    pleats = cfg['pleats']
    brim = [ring(5.52, 4.36, 0.43), ring(bx, bz, 0.46, 0.04, 0.04, pleats),
            ring(rx - 0.20, rz - 0.18, -0.15, 0.30, 0.32, pleats),
            ring(rx, rz, -0.12, 0.30, 0.32, pleats),
            ring(rx, rz, 0.12, 0.30, 0.32, pleats),
            ring(rx - 0.20, rz - 0.17, 0.24, 0.28, 0.27, pleats),
            ring(bx + 0.62, bz + 0.53, 0.62, 0.17, 0.12, pleats),
            ring(bx, bz, 0.97, 0.03, 0.03, pleats)]

    def trim(j, i):
        valley = i % 4 in (1, 2)
        return (['cap_deep', 'cap_shade', 'cap_shade', 'cap_light', 'cap', 'cap_shade', 'cap'][j]
                if valley else ['cap_shade', 'cap', 'cap', 'cap_light', 'cap_light', 'cap', 'cap_light'][j])

    out = [loft('predator_cap_brim_base', brim, 'hat', trim)]
    ribbon = [ring(bx + 0.16, bz + 0.14, 0.81), ring(bx + 0.15, bz + 0.13, 1.01),
              ring(bx + 0.08, bz + 0.08, 1.47), ring(bx + 0.11, bz + 0.10, 1.67)]
    out.append(loft('predator_cap_band', ribbon, 'hat',
                    lambda j, i: ['ribbon_dark', 'ribbon', 'ribbon_light'][j]))

    dx, dz = cfg['dome_rx'], cfg['dome_rz']
    profiles = [(1.56, 0.87, 0.03, 0, 61.5), (1.86, 0.96, 0.19, 0.06, 53), (2.53, 1, 0.28, 0.10, 41),
                (3.32, 0.98, 0.26, 0.01, 30), (4.05, 0.89, 0.21, -0.10, 20),
                (4.58, 0.70, 0.14, -0.08, 11), (4.91, 0.45, 0.08, -0.03, 5), (5.02, 0.20, 0, 0, 1)]
    crown = [ring(dx * scale, dz * scale, y, g, d, 8) for y, scale, g, d, v in profiles]

    def cotton(j, i):
        u, v = CAP_DOME_UV[:2]
        step = 62.2 / (n // 2)
        left = u + 0.55 + ((i + 4) % (n // 2)) * step
        return left, v + profiles[j + 1][-1] + 0.25, left + step, v + profiles[j][-1] + 0.25

    out.append(loft('predator_cap_crown', crown, 'hat', cotton))

    def bow_part(name, rings, paint):
        e = loft('predator_cap_' + name, rings, 'hat', paint)
        for k, (x, y, z) in e['vertices'].items():
            if recipe['id'] == 'flandre':
                a = -0.80
                x *= 0.76
                z += 1.11 + (0.98 * min(1, max(0, (1.3 - y) / 2)) if name.startswith('tail_') else 0)
                x, z = x * math.cos(a) - z * math.sin(a), -x * math.sin(a) - z * math.cos(a)
                e['vertices'][k] = [x, y0 + y * 0.84 + 0.95, z0 + z]
            else:
                e['vertices'][k] = [x, y0 + y * 0.89, z0 + z]
        if recipe['id'] == 'flandre':
            for face in e['faces'].values():
                face['vertices'].reverse()
        out.append(e)

    bow_part('knot', [rounded_box(0, h, 6.02, w, d) for h, w, d in (
        (0.43, 0.70, 0.51), (0.66, 0.92, 0.79), (1.94, 0.88, 0.77), (2.24, 0.67, 0.52))],
        lambda j, i: ['ribbon_dark', 'ribbon_light', 'ribbon'][j])
    for side, s in (('left', -1), ('right', 1)):
        loops = []
        for x, h, w, d, z in ((0.61, 1.31, 0.55, 0.33, 6.10), (1.62, 1.51, 1.15, 0.51, 6.21),
                              (3.70, 1.76, 1.83, 0.73, 6.02), (4.35, 1.76, 1.94, 0.71, 5.77),
                              (4.60, 1.76, 1.97, 0.65, 5.72), (4.98, 1.76, 1.92, 0.52, 5.59)):
            loops.append([[s * x, h - s * a, z + b] for a, b in (
                (-0.89 * w, -d), (0.89 * w, -d), (w, -0.62 * d), (w, 0.59 * d), (0.83 * w, d),
                (0.29 * w, 0.87 * d), (0, 0.32 * d), (-0.29 * w, 0.87 * d), (-0.83 * w, d),
                (-w, 0.59 * d), (-w, -0.62 * d))])

        def satin(j, i):
            if j == 3:
                return 'cap_light'
            if i in (5, 6):
                return 'ribbon_dark'
            return 'ribbon_light' if i in (3, 8) or j == 4 else 'ribbon'

        bow_part('bow_' + side, loops, satin)
        tail = [rounded_box(s * x, y, z, w, 0.22) for y, x, z, w in (
            (-1.88, 1.98, 6.24, 0.84), (-1.53, 1.88, 6.30, 0.87), (-1.32, 1.81, 6.32, 0.86),
            (-0.51, 1.39, 6.44, 0.77), (0.56, 0.84, 6.35, 0.62), (1.19, 0.58, 6.08, 0.49))]
        bow_part('tail_' + side, tail, lambda j, i: ['ribbon', 'cap_light', 'ribbon', 'ribbon_dark', 'ribbon'][j])
    return out


def bat_sail(name, bone, sign, wrist, edge):
    """One continuous bat-wing membrane with narrow stitched physical rim."""
    points = [wrist]
    n = len(edge)
    for row in range(1, 4):
        v = row / 3
        for i, tip in enumerate(edge):
            p = [a + (b - a) * v for a, b in zip(wrist, tip)]
            p[2] += 0.25 * math.sin(math.pi * v) * math.sin(math.pi * ((i - 2) % 4) / 4)
            points.append(p)

    faces, uvs = [], []

    def add(indices, coords):
        if sign > 0:
            indices, coords = indices[::-1], coords[::-1]
        faces.append(indices)
        uvs.append(coords)

    u0, v0, u1, v1 = WING_MEMBRANE_UV
    for i in range(n - 1):
        left = u0 + 1.5 + ((i - 2) % 4) * 15.25
        right = left + 15.25
        for j in range(3):
            top = v0 + 1.5 + j * 20.3
            bottom = top + 20.3
            b = 1 + j * n + i
            a = b - n if j else 0
            add([a, b, b + 1], [[left, top], [left, bottom], [right, bottom]])
            if j:
                add([a, b + 1, a + 1], [[left, top], [right, bottom], [right, top]])

    offset = len(points)
    middle = points
    points = [[x, y, z + dz] for dz in (-0.055, 0.055) for x, y, z in middle]
    boundary = set()
    for tri, tex in zip(faces.copy(), uvs.copy()):
        faces.append([offset + i for i in reversed(tri)])
        uvs.append(tex[::-1])
        for a, b in zip(tri, tri[1:] + tri[:1]):
            if (b, a) in boundary:
                boundary.remove((b, a))
            else:
                boundary.add((a, b))
    for a, b in sorted(boundary):
        faces.extend(([b, a, a + offset], [b, a + offset, b + offset]))
        uvs.extend([[[u0 + 0.5, v0 + 0.5]] * 3] * 2)
    e = mesh(name, points, faces, uvs)
    e['bone'] = bone
    return e


def _quad_bezier(p0, p1, p2, n=5):
    pts = []
    for i in range(n):
        t = i / (n - 1)
        mt = 1.0 - t
        pts.append([mt * mt * p0[k] + 2.0 * mt * t * p1[k] + t * t * p2[k] for k in range(3)])
    return pts


def crystal_branch(wp, bone, side, sign):
    """Flandre's branched dark spar with four hanging crystal pendants on individual hinges."""
    frame = swatch_center('wing_bone_dark')
    rim = swatch_center('wing_bone')
    path = [wp(-0.04, 0, -0.68), wp(1.48, 1.49, 0.31), wp(3.28, 2.10, 0.66),
            wp(5.01, 1.94, 0.85), wp(6.76, 1.38, 1.02), wp(8.55, 0.75, 1.16), wp(9.33, 0.15, 1.26)]
    out, bones = [], []
    for i, (p, q) in enumerate(zip(path, path[1:])):
        out.append(tube(f'predator_wing_frame_{side}_{i}', p, q, 0.25 - 0.022 * i, frame, bone, taper=0.23 - 0.022 * i))
    out.append(tube(f'predator_wing_spur_{side}', path[2], wp(2.94, 2.71, 0.61), 0.14, rim, bone, taper=0.045))
    for i, p in enumerate(path[2:-1]):
        name = f'predator_crystal_{side}_{i}'
        bones.append({'name': name, 'parent': bone, 'pivot': p})
        x, y, z = p
        length = (2.36, 2.60, 2.36, 2.04)[i]
        tip = y - 0.43
        out.append(tube(f'predator_crystal_link_{side}_{i}', p, [x, tip - 0.15, z], 0.088, frame, name))
        rings = [[[x + math.cos(a) * w, tip - t * length, z + math.sin(a) * w * 0.81]
                  for a in [math.pi * j / 3 + 0.18 * sign for j in range(6)]]
                 for t, w in ((1, 0.042), (0.38, 0.63), (0.29, 0.59), (0, 0.10))]

        def facet(j, k, idx=i):
            tone = ((0, 1, 0, 1, 2, 0), (1, 2, 1, 2, 3, 2), (1, 2, 1, 2, 2, 1))[j][k]
            u, v = 129.5 + idx * 16 + tone * 4, 54.5
            return u, v, u, v

        out.append(loft(name, rings, name, facet))
    return out, bones


def build_wings(recipe):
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

        if recipe['wing_type'] == 'crystal':
            elements, hinges = crystal_branch(wp, bname, side, sign)
            out.extend(elements)
            bones.extend(hinges)
            continue

        p_sh = wp(-0.12, 0.00, -0.20)
        p_root = wp(0.00, 0.00, 0.00)
        p_elb = wp(1.45, 1.28, 0.42)
        p_wri = wp(3.45, 2.32, 0.78)
        p_claw = wp(3.26, 3.05, 0.54)
        p_knk = wp(6.05, 1.45, 1.22)
        t1 = wp(8.25, -0.52, 1.86)
        t2 = wp(5.95, -2.48, 1.48)
        t3 = wp(3.30, -2.54, 0.98)
        t4 = wp(0.88, -1.32, 0.58)

        sc1_ctrl = wp(6.20, -0.55, 1.32)
        sc2_ctrl = wp(4.15, -1.20, 0.96)
        sc3_ctrl = wp(1.95, -0.82, 0.54)

        edge = [p_elb, p_root, t4]
        for a, ctrl, b in ((t4, sc3_ctrl, t3), (t3, sc2_ctrl, t2), (t2, sc1_ctrl, t1)):
            edge.extend(_quad_bezier(a, ctrl, b, 5)[1:])
        edge.append(p_knk)
        out.append(bat_sail(f'predator_membrane_{side}', bname, sign, p_wri, edge))

        arm_chain = [p_sh, p_root, p_elb, p_wri, p_knk, t1]
        arm_radii = [0.28, 0.24, 0.21, 0.22, 0.16, 0.08]
        for i, (a, b, r0, r1) in enumerate(zip(arm_chain, arm_chain[1:], arm_radii, arm_radii[1:])):
            uv_c = bone_hi_uv if i in (2, 3) else bone_uv
            out.append(tube(f'predator_wing_ridge_{side}_{i}', a, b, r0, uv_c, bname, taper=r1, sides=6))

        out.append(tube(f'predator_wing_claw_{side}', p_wri, p_claw, 0.14, bone_hi_uv, bname, taper=0.04, sides=6))

        for i, (start_p, end_p, r0, r1) in enumerate([
            (p_wri, t2, 0.15, 0.065),
            (p_wri, t3, 0.14, 0.060),
            (p_root, t4, 0.13, 0.055),
        ]):
            out.append(tube(f'predator_wing_finger_{side}_{i}', start_p, end_p, r0,
                            bone_dk_uv if i == 2 else bone_uv, bname, taper=r1, sides=6))

    return out, bones


# ---------------------------------------------------------------------------
# Kinematics & predator-specific clips
# ---------------------------------------------------------------------------
def skin_shift(tracks, slice_bones, point):
    """Per key, how far the head slices around this height carry a skin point (translate by pivot+pos, rotate Z*Y*X, translate back)."""
    heights = [b['pivot'][1] for b in slice_bones]
    k = max(0, min(len(heights) - 2, sum(1 for h in heights if h <= point[1]) - 1))
    share = max(0, min(1, (point[1] - heights[k]) / (heights[k + 1] - heights[k])))

    def moved(bone, t):
        channels = tracks[bone['name']]
        p = bone['pivot']
        rx, ry, rz = (math.radians(a) for a in channels.get('rotation', {}).get(t, [0, 0, 0]))
        offset = channels.get('position', {}).get(t, [0, 0, 0])
        v = [point[i] - p[i] for i in range(3)]
        v = [v[0], v[1] * math.cos(rx) - v[2] * math.sin(rx), v[1] * math.sin(rx) + v[2] * math.cos(rx)]
        v = [v[0] * math.cos(ry) + v[2] * math.sin(ry), v[1], -v[0] * math.sin(ry) + v[2] * math.cos(ry)]
        v = [v[0] * math.cos(rz) - v[1] * math.sin(rz), v[0] * math.sin(rz) + v[1] * math.cos(rz), v[2]]
        return [v[i] + p[i] + offset[i] - point[i] for i in range(3)]

    low, high = slice_bones[k], slice_bones[k + 1]
    times = sorted({t for b in (low, high) for c in tracks[b['name']].values() for t in c}, key=float)
    return {t: [round(a + (b - a) * share, 7) for a, b in zip(moved(low, t), moved(high, t))] for t in times}


def tease_moves(config, added_bones):
    """Four predator teasing clips (both remilia and flandre; combined body pitch+roll stays strictly <= 12 deg)."""
    keys = lambda pairs: {str(round(t, 5)): [round(c, 5) + 0.0 for c in v] for t, v in pairs}
    crystals = [b['name'] for b in added_bones if 'crystal' in b['name']]
    wing = lambda sign, rx, yaw_fwd, lift_up: [rx, sign * yaw_fwd, sign * lift_up]

    drop_stretch = keys([(0, [1, 1, 1]), (0.15, [0.99, 1.02, 0.99]), (0.30, [0.98, 1.03, 0.98]),
                         (0.45, [1, 1.01, 1]), (0.62, [1, 1, 1]), (0.80, [1, 1, 1])])
    drop = {
        'body_motion': {'rotation': keys([(0, [-6, 0, 0]), (0.15, [-2, -14, 2]), (0.30, [4, 14, -2]),
                                          (0.45, [2, -10, 1.5]), (0.62, [-4, 0, 0]), (0.80, [-6, 0, 0])])},
        'body_stretch': {'scale': drop_stretch},
        'features_squash': {'scale': drop_stretch},
        'world_motion': {'position': keys([(0, [0, 0, 0]), (0.30, [0, 0.45, 0]), (0.62, [0, 0.10, 0]), (0.80, [0, 0, 0])])},
        'face_mouth': {'scale': keys([(0, [1, 1, 1]), (0.15, [1.08, 1.12, 1]), (0.30, [1.24, 1.34, 1]),
                                      (0.45, [1.18, 1.24, 1]), (0.62, [1.04, 1.04, 1]), (0.80, [1, 1, 1])])},
    }
    drop_wings = [(0, 0, -14, 10), (0.15, 0, -12, 28), (0.30, -4, -10, -18),
                  (0.45, 0, -12, 24), (0.62, -2, -14, -14), (0.80, 0, -14, 10)]
    for side, sign in [('left', -1), ('right', 1)]:
        drop['predator_wing_' + side] = {'rotation': keys([(t, wing(sign, rx, yf, lu)) for t, rx, yf, lu in drop_wings])}
    for name in crystals:
        s = 1 if '_right_' in name else -1
        drop[name] = {'rotation': keys([(0, [0, 0, -6 * s]), (0.15, [0, 0, 12 * s]), (0.30, [0, 0, -14 * s]),
                                        (0.45, [0, 0, 10 * s]), (0.62, [0, 0, -8 * s]), (0.80, [0, 0, -6 * s])])}

    swat_stretch = keys([(0, [1, 1, 1]), (0.35, [0.98, 1.04, 0.98]), (0.45, [1.02, 0.98, 1.02]),
                         (0.58, [1.01, 0.99, 1.01]), (0.80, [1, 1, 1]), (1.2, [1, 1, 1])])
    swat = {
        'body_motion': {'rotation': keys([(0, [-6, 0, 0]), (0.10, [-5, -10, 2.5]), (0.22, [-4, -19, 3.5]),
                                          (0.35, [-4, -21, 3.5]), (0.45, [-8, 10, -3]), (0.58, [-8, 22, -3.5]),
                                          (0.80, [-6, 12, -1.5]), (1.0, [-6, 4, 0]), (1.2, [-6, 0, 0])])},
        'body_stretch': {'scale': swat_stretch},
        'features_squash': {'scale': swat_stretch},
        'world_motion': {'position': keys([(0, [0, 0, 0]), (0.10, [0, 0.16, 0]), (0.22, [0, 0.3, 0]),
                                           (0.35, [0, 0.34, 0]), (0.45, [0, 0.05, 0]), (0.58, [0, -0.15, 0]),
                                           (0.80, [0, -0.05, 0]), (1.0, [0, 0.02, 0]), (1.2, [0, 0, 0])])},
        'predator_wing_right': {'rotation': keys([
            (0, wing(1, 0, -12, 0)), (0.10, wing(1, 4, -12, 20)), (0.22, wing(1, 6, -10, 30)),
            (0.35, wing(1, 6, -10, 32)), (0.45, wing(1, -16, 4, -14)), (0.58, wing(1, -18, 6, -20)),
            (0.80, wing(1, -8, -4, 6)), (1.0, wing(1, 0, -10, 18)), (1.2, wing(1, 0, -12, 0))])},
        'predator_wing_left': {'rotation': keys([
            (0, wing(-1, 0, -12, 0)), (0.10, wing(-1, 0, -12, 16)), (0.22, wing(-1, 0, -14, 22)),
            (0.35, wing(-1, 0, -14, 20)), (0.45, wing(-1, 0, -10, 6)), (0.58, wing(-1, 0, -12, 8)),
            (0.80, wing(-1, 0, -12, 12)), (1.0, wing(-1, 0, -12, 18)), (1.2, wing(-1, 0, -12, 0))])},
    }
    for name in crystals:
        swing = ([(0, -6), (0.10, -14), (0.22, -22), (0.35, -24), (0.45, 18), (0.58, 26), (0.80, -2), (1.0, -8), (1.2, -6)]
                 if '_right_' in name
                 else [(0, 6), (0.10, 2), (0.22, -3), (0.35, -4), (0.45, 8), (0.58, 10), (0.80, 2), (1.0, 8), (1.2, 6)])
        swat[name] = {'rotation': keys([(t, [0, 0, a]) for t, a in swing])}

    nip_stretch = keys([(0, [1, 1, 1]), (0.18, [1, 1, 1]), (0.30, [0.94, 1.09, 0.94]),
                        (0.36, [0.97, 1.04, 0.97]), (0.50, [1, 1, 1]), (0.64, [1, 1, 1]), (1.6, [1, 1, 1])])
    nip = {
        'body_motion': {'rotation': keys([(0, [-6, 0, 0]), (0.18, [2, 0, 0]), (0.30, [-11.5, 0, 0]), (0.36, [-10, 0, 0]),
                                          (0.50, [0, 0, 0]), (0.64, [-4, 4, 1.5]), (0.86, [-4, 22, 6.5]),
                                          (1.04, [-4, 2, 0.5]), (1.24, [-4, -22, -6.5]), (1.42, [-5, -4, -1]), (1.6, [-6, 0, 0])])},
        'body_stretch': {'scale': nip_stretch},
        'features_squash': {'scale': nip_stretch},
        'world_motion': {'position': keys([(0, [0, 0, 0]), (0.18, [0, 0.40, 0.65]), (0.30, [0, -0.38, -1.45]),
                                           (0.36, [0, -0.28, -1.15]), (0.50, [0, 0.65, 0.55]), (0.64, [0, 0.30, 0.14]),
                                           (0.86, [0, 0.36, 0.04]), (1.04, [0, 0.14, 0]), (1.24, [0, 0.34, 0]),
                                           (1.42, [0, 0.12, 0]), (1.6, [0, 0, 0])])},
        'face_mouth': {'scale': keys([(0, [1, 1, 1]), (0.18, [1.26, 1.36, 1]), (0.28, [1.18, 1.24, 1]),
                                      (0.33, [0.84, 0.74, 1]), (0.50, [1.04, 1.06, 1]), (0.64, [1, 1, 1]), (1.6, [1, 1, 1])])},
    }
    nip_wings = [(0, 0, -14, 0), (0.18, 4, -18, 28), (0.30, -8, -8, -22), (0.36, -6, -10, -16),
                 (0.50, 4, -16, 28), (0.64, 0, -14, -10), (0.86, 0, -14, 20), (1.04, 0, -14, -12),
                 (1.24, 0, -14, 20), (1.42, 0, -14, -12), (1.6, 0, -14, 0)]
    for side, sign in [('left', -1), ('right', 1)]:
        nip['predator_wing_' + side] = {'rotation': keys([(t, wing(sign, rx, yf, lu)) for t, rx, yf, lu in nip_wings])}
    for name in crystals:
        s = 1 if '_right_' in name else -1
        nip[name] = {'rotation': keys([(0, [0, 0, -6 * s]), (0.18, [0, 0, -14 * s]), (0.30, [0, 0, 14 * s]),
                                       (0.50, [0, 0, -14 * s]), (0.64, [0, 0, 4 * s]), (0.86, [0, 0, -12 * s]),
                                       (1.04, [0, 0, 6 * s]), (1.24, [0, 0, 12 * s]), (1.42, [0, 0, -6 * s]), (1.6, [0, 0, -6 * s])])}

    pin_stretch = keys([(0, [0.99, 1.02, 0.99]), (0.40, [1.05, 0.92, 1.05]), (0.80, [0.985, 1.025, 0.985]),
                        (1.20, [1.05, 0.92, 1.05]), (1.60, [0.99, 1.02, 0.99])])
    pin = {
        'body_motion': {'rotation': keys([(0, [-2.5, 0, 0]), (0.40, [-6, 4, -2.5]), (0.80, [-2.5, -2.5, 1.5]),
                                          (1.20, [-6, -4, 2.5]), (1.60, [-2.5, 0, 0])])},
        'body_stretch': {'scale': pin_stretch},
        'features_squash': {'scale': pin_stretch},
        'world_motion': {'position': keys([(0, [0, 0, 0])])},
    }
    pin_wings = [(0, -4, -12, 6), (0.40, -18, -6, -22), (0.80, -4, -12, 8), (1.20, -18, -6, -22), (1.60, -4, -12, 6)]
    for side, sign in [('left', -1), ('right', 1)]:
        pin['predator_wing_' + side] = {'rotation': keys([(t, wing(sign, rx, yf, lu)) for t, rx, yf, lu in pin_wings])}
    for name in crystals:
        s = 1 if '_right_' in name else -1
        pin[name] = {'rotation': keys([(0, [0, 0, 6 * s]), (0.40, [0, 0, -10 * s]), (0.80, [0, 0, 8 * s]),
                                       (1.20, [0, 0, -10 * s]), (1.60, [0, 0, 6 * s])])}

    return {
        'predator_tease_drop': dict(duration=0.8, loop=False, tracks=drop, markers={'release': 0.30},
                                    expression_spans=[[0.0, 0.8, 'open_smile']], expression_yield=['cry']),
        'predator_tease_swat': dict(duration=1.2, loop=False, tracks=swat, markers={'windup': 0.35, 'impact': 0.45, 'follow': 0.58},
                                    expression_spans=[[0.0, 1.2, 'open_smile']], expression_yield=['cry']),
        'predator_tease_pin': dict(duration=1.6, loop=True, tracks=pin, markers={'press_a': 0.40, 'press_b': 1.20},
                                   expression_spans=[[0.0, 1.6, 'open_smile']], expression_yield=['cry']),
        'predator_tease_nip': dict(duration=1.6, loop=False, tracks=nip, markers={'nip': 0.30},
                                   expression_spans=[[0.0, 1.6, 'open_smile']], expression_yield=['cry']),
    }


def mantle_moves(config, added_bones, root_pivot):
    """Raptor-style mantling over pinned prey (both remilia and flandre; whole-body tilt stays strictly <= 12 deg)."""
    crystals = [b['name'] for b in added_bones if 'crystal' in b['name']]
    is_flandre = bool(crystals)
    wing = lambda sign, rx, yf, lu: [rx, sign * yf, sign * lu]
    body_pts = []
    for y, x, z, f in config['body_profile']:
        body_pts.extend([[x, y, 0], [0.94 * x, y, 0.60 * z], [0.70 * x, y, 0.91 * z], [0.35 * x, y, z],
                         [-0.35 * x, y, z], [-0.70 * x, y, 0.91 * z], [-0.94 * x, y, 0.60 * z], [-x, y, 0],
                         [-0.95 * x, y, -0.68 * f], [-0.85 * x, y, -f], [0.85 * x, y, -f], [0.95 * x, y, -0.68 * f]])

    def ground_y(rot, scale):
        rx, ry, rz = (math.radians(a) for a in rot)
        cx, sx = math.cos(rx), math.sin(rx)
        cy, sy = math.cos(ry), math.sin(ry)
        cz, sz = math.cos(rz), math.sin(rz)
        row = [sz * cy * scale[0], (sz * sy * sx + cz * cx) * scale[1], (sz * sy * cx - cz * sx) * scale[2]]
        lowest = min(sum(row[k] * (v[k] - root_pivot[k]) for k in range(3)) + root_pivot[1] for v in body_pts)
        return -lowest

    def smooth(u):
        u = min(1.0, max(0.0, u))
        return u * u * (3.0 - 2.0 * u)

    def sample_vec(t, table):
        if t <= table[0][0]:
            return list(table[0][1])
        for (t0, v0), (t1, v1) in zip(table, table[1:]):
            if t <= t1:
                q = smooth((t - t0) / max(1e-9, t1 - t0))
                return [a + (b - a) * q for a, b in zip(v0, v1)]
        return list(table[-1][1])

    def build_clip(duration, loop, step, body_table, wing_l_table, wing_r_table, crys_sway_table, markers):
        n = round(duration / step)
        times = [round(duration * i / n, 5) for i in range(n + 1)]
        pos_k, rot_k, scl_k = {}, {}, {}
        wl_k, wr_k = {}, {}
        crys_k = {name: {} for name in crystals}
        for t in times:
            kt = str(t)
            b = sample_vec(t, body_table)
            rot, scl, extra_y = b[0:3], b[3:6], b[6]
            gy = ground_y(rot, scl)
            pos_k[kt] = [0.0, round(gy + extra_y, 5) + 0.0, 0.0]
            rot_k[kt] = [round(v, 5) + 0.0 for v in rot]
            scl_k[kt] = [round(v, 5) + 0.0 for v in scl]
            wl = sample_vec(t, wing_l_table)
            wr = sample_vec(t, wing_r_table)
            wl_k[kt] = [round(v, 5) + 0.0 for v in wing(-1, *wl)]
            wr_k[kt] = [round(v, 5) + 0.0 for v in wing(1, *wr)]
            sw = sample_vec(t, crys_sway_table)[0]
            for name in crystals:
                s = 1 if '_right_' in name else -1
                idx = int(name.rsplit('_', 1)[-1])
                lu = wr[2] if s > 0 else wl[2]
                hang = max(-16.0, min(30.0, -lu * 0.56 + sw * (0.75 + 0.12 * idx)))
                crys_k[name][kt] = [0.0, 0.0, round(s * hang, 5) + 0.0]
        if loop:
            t0, t1 = str(times[0]), str(times[-1])
            for d in (pos_k, rot_k, scl_k, wl_k, wr_k, *crys_k.values()):
                d[t1] = list(d[t0])
        tracks = {
            'world_motion': {'position': {'0': [0, 0, 0]}},
            'root': {'position': pos_k, 'rotation': rot_k, 'scale': scl_k},
            'predator_wing_left': {'rotation': wl_k},
            'predator_wing_right': {'rotation': wr_k},
        }
        for name in crystals:
            tracks[name] = {'rotation': crys_k[name]}
        return dict(duration=duration, loop=loop, tracks=tracks, markers=markers,
                    expression_spans=[[0.0, duration, 'open_smile']], expression_yield=['cry'])

    if is_flandre:
        w_base = (-16, -12, -28); w_gather = (-10, -14, -20); w_press = (-20, -8, -32)
        w_gl_in = (-14, -14, -24); w_gl_out = (-18, -10, -30)
    else:
        w_base = (-16, -14, -28); w_gather = (-10, -16, -20); w_press = (-20, -10, -34)
        w_gl_in = (-14, -16, -24); w_gl_out = (-18, -12, -30)

    m0 = [-8.8, 0.0, 0.0, 1.035, 0.935, 1.035, 0.24]
    mantle_body = [
        (0.00, m0), (0.16, [-8.0, 2.0, -0.5, 1.025, 0.95, 1.025, 0.34]),
        (0.36, [-10.8, 0.0, -0.8, 1.075, 0.885, 1.075, 0.00]), (0.52, [-10.2, 2.0, -0.4, 1.065, 0.90, 1.065, 0.06]),
        (0.76, [-8.0, 24.0, 1.8, 1.03, 0.94, 1.03, 0.44]), (1.08, [-8.2, 26.0, 2.0, 1.035, 0.935, 1.035, 0.46]),
        (1.24, [-8.4, 4.0, 0.0, 1.025, 0.95, 1.025, 0.36]), (1.48, [-11.0, -3.0, 0.8, 1.08, 0.88, 1.08, 0.00]),
        (1.64, [-10.4, -4.0, 0.5, 1.065, 0.895, 1.065, 0.06]), (1.88, [-8.0, -22.0, -1.6, 1.03, 0.94, 1.03, 0.44]),
        (2.16, [-8.2, -24.0, -1.8, 1.035, 0.935, 1.035, 0.45]), (2.40, m0),
    ]
    mantle_wl = [(0.00, w_base), (0.16, w_gather), (0.36, w_press), (0.52, w_press), (0.76, w_gl_in), (1.08, w_gl_in),
                 (1.24, w_gather), (1.48, w_press), (1.64, w_press), (1.88, w_gl_out), (2.16, w_gl_out), (2.40, w_base)]
    mantle_wr = [(0.00, w_base), (0.16, w_gather), (0.36, w_press), (0.52, w_press), (0.76, w_gl_out), (1.08, w_gl_out),
                 (1.24, w_gather), (1.48, w_press), (1.64, w_press), (1.88, w_gl_in), (2.16, w_gl_in), (2.40, w_base)]
    mantle_crys = [(0.00, [0.0]), (0.16, [-4.0]), (0.36, [5.0]), (0.52, [2.0]), (0.76, [-3.0]), (1.08, [0.0]),
                   (1.24, [-4.5]), (1.48, [5.5]), (1.64, [2.0]), (1.88, [-3.0]), (2.16, [0.0]), (2.40, [0.0])]

    pounce_body = [(0.00, [-10.5, 0.0, 0.0, 0.98, 1.03, 0.98, 3.40]), (0.14, [-11.2, 0.0, 0.0, 0.96, 1.05, 0.96, 2.20]),
                   (0.36, [-11.0, 0.0, 0.0, 1.08, 0.87, 1.08, 0.00]), (0.56, [-9.4, 0.0, 0.0, 1.05, 0.915, 1.05, 0.14]),
                   (0.70, m0)]
    pounce_w = [(0.00, (4, -14, 26)), (0.14, (2, -14, 22)), (0.36, w_press), (0.56, w_press), (0.70, w_base)]
    pounce_crys = [(0.00, [-6.0]), (0.14, [-8.0]), (0.36, [6.0]), (0.56, [3.0]), (0.70, [0.0])]

    lift_body = [(0.00, m0), (0.18, [-6.0, 0.0, 0.0, 1.05, 0.91, 1.05, 0.00]),
                 (0.38, [-4.0, 0.0, 0.0, 0.96, 1.05, 0.96, 1.60]), (0.56, [-5.5, 0.0, 0.0, 0.99, 1.02, 0.99, 3.00]),
                 (0.70, [-6.0, 0.0, 0.0, 1.00, 1.00, 1.00, 3.40])]
    lift_w = [(0.00, w_base), (0.18, (6, -14, 28)), (0.38, (-6, -12, -22)), (0.56, (2, -14, 16)), (0.70, (0, -14, 12))]
    lift_crys = [(0.00, [0.0]), (0.18, [-10.0]), (0.38, [10.0]), (0.56, [-4.0]), (0.70, [-2.0])]

    return {
        'predator_mantle_pounce': build_clip(0.70, False, 0.05, pounce_body, pounce_w, pounce_w, pounce_crys,
                                             {'drop': 0.14, 'land': 0.36, 'mantle': 0.56}),
        'predator_mantle': build_clip(2.40, True, 0.04, mantle_body, mantle_wl, mantle_wr, mantle_crys,
                                      {'press_a': 0.36, 'glance_left': 0.96, 'press_b': 1.48, 'glance_right': 2.04}),
        'predator_mantle_lift': build_clip(0.70, False, 0.05, lift_body, lift_w, lift_w, lift_crys,
                                           {'push': 0.18, 'takeoff': 0.38}),
    }


def build_rig(original, recipe, profile, wing_bones):
    rig = copy.deepcopy(original)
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

    wcfg = recipe['wing']
    fp_deg, fy_deg, fr_deg = wcfg['fold_pitch'], wcfg['fold_yaw'], wcfg['fold_roll']
    for clip in rig['clips'].values():
        for side, sign in (('left', -1.0), ('right', 1.0)):
            clip['tracks'][f'predator_wing_{side}'] = {
                'rotation': {'0': [fp_deg, sign * fy_deg, sign * fr_deg]}
            }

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

    def keys(pairs):
        return {str(round(t, 5)): [round(c, 5) + 0.0 for c in v] for t, v in pairs}

    # 1. predator_fly (0.60 s loop): figure-8 aerodynamic wingbeat + subtle buoyant bob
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
                    -2.0 + 11.0 * math.cos(ph),
                    sign * (-16.0 + 10.0 * math.cos(ph)),
                    sign * (6.0 + 28.0 * math.sin(ph)),
                ])
                for t in fly_times for ph in [t / fly_dur * math.tau]
            ])
        }
    rig['clips']['predator_fly'] = {'duration': fly_dur, 'loop': True, 'tracks': fly_tracks}

    # 1b. predator_search (2.40 s loop): circling aerial scan peering nose-down into cover, sweeping yaw left-right
    srch_dur, srch_beat, srch_steps = 2.40, 0.60, 48
    srch_times = [i * srch_dur / srch_steps for i in range(srch_steps + 1)]
    srch_scan_tbl = [(0.00, 0.0, 0.0), (0.45, -24.0, 3.8), (0.90, -20.0, 3.0),
                     (1.45, 24.0, -3.8), (1.90, 20.0, -3.0), (2.40, 0.0, 0.0)]

    def _srch_scan(t):
        for (t0, y0, r0), (t1, y1, r1) in zip(srch_scan_tbl, srch_scan_tbl[1:]):
            if t <= t1:
                u = min(1.0, max(0.0, (t - t0) / max(1e-9, t1 - t0)))
                q = u * u * (3.0 - 2.0 * u)
                return y0 + (y1 - y0) * q, r0 + (r1 - r0) * q
        return 0.0, 0.0

    srch_scale = keys([
        (t, [1.0 - 0.014 * s, 1.0 + 0.024 * s, 1.0 - 0.014 * s])
        for t in srch_times for s in [math.sin(t / srch_beat * math.tau - 1.2)]
    ])
    srch_tracks = {
        'body_motion': {
            'rotation': keys([
                (t, [-9.5 - 1.2 * math.sin(t / srch_beat * math.tau - 0.5), yaw, bank])
                for t in srch_times for yaw, bank in [_srch_scan(t)]
            ]),
        },
        'body_stretch': {'scale': srch_scale},
        'features_squash': {'scale': srch_scale},
        'world_motion': {
            'position': keys([(t, [0.0, 0.32 * math.sin(t / srch_beat * math.tau - 1.3), 0.0]) for t in srch_times]),
        },
    }
    for side, sign in (('left', -1.0), ('right', 1.0)):
        srch_tracks[f'predator_wing_{side}'] = {
            'rotation': keys([
                (t, [
                    -3.0 + 11.0 * math.cos(ph),
                    sign * (-15.0 + 11.0 * math.cos(ph)),
                    sign * (7.0 + 30.0 * math.sin(ph)) + 0.7 * bank,
                ])
                for t in srch_times for ph in [t / srch_beat * math.tau] for _, bank in [_srch_scan(t)]
            ])
        }
    t_first, t_last = str(round(srch_times[0], 5)), str(round(srch_times[-1], 5))
    for ch_map in srch_tracks.values():
        for kmap in ch_map.values():
            kmap[t_last] = list(kmap[t_first])
    rig['clips']['predator_search'] = {'duration': srch_dur, 'loop': True, 'tracks': srch_tracks}

    # 2. predator_flap (0.80 s two-beat grounded wing flap, sole stays on y=0)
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

    # 3. dive / land / bite / perch
    compat_cfg = {
        'body_profile': profile,
        'wing': {'root': wcfg['root'], 'fold_yaw': fy_deg, 'fold_roll': -fr_deg},
    }
    for name, dur, amp, tilt, loop in [
        ('predator_dive', 0.6, 13, -18, True),
        ('predator_land', 0.8, 25, 10, False),
        ('predator_bite', 0.8, 9, -14, False),
    ]:
        tracks = {'body_motion': {'rotation': {'0': [tilt, 0, 0]}}, 'world_motion': {'position': {'0': [0, 0, 0]}}}
        for side, sign in (('left', -1.0), ('right', 1.0)):
            wkeys = {
                str(round(i * dur / 8, 5)): [0, sign * (-20 if name != 'predator_bite' else -14), sign * amp * math.sin(i * math.tau / 8)]
                for i in range(9)
            }
            if name == 'predator_land':
                wkeys = keys([(0, [0, -sign * 10, 0]), (0.19, [0, -sign * 12, sign * 32]),
                              (0.4, [0, -sign * 14, 0]), (0.57, [0, -sign * 16, -sign * amp]),
                              (dur, [fp_deg, sign * fy_deg, sign * fr_deg])])
            tracks[f'predator_wing_{side}'] = {'rotation': wkeys}
        if name == 'predator_land':
            pivot = next(b['pivot'] for b in rig['bones'] if b['name'] == 'body_motion')
            reach = profile[0][2] - pivot[2]
            poses = [(0, tilt), (0.16, 8), (0.32, 4), (0.48, 0), (dur, 0)]
            tracks['body_motion']['rotation'] = keys([(t, [a, 0, 0]) for t, a in poses])
            tracks['world_motion']['position'] = keys([(t, [0, reach * math.sin(math.radians(a)), 0]) for t, a in poses])
        if name == 'predator_bite':
            tracks['face_mouth'] = {'scale': {'0': [1, 0.83, 1], '.2': [1, 1, 1],
                                              '.4': [1, 0.72, 1], '.8': [1, 0.9, 1]}}
        entry = {'duration': dur, 'loop': loop, 'tracks': tracks}
        if name == 'predator_dive':
            entry['parameters'] = {'tilt_max': 20, 'tilt_why': 'The airborne dive pitches the whole body nose-down at the prey below the perch.'}
        elif name == 'predator_bite':
            entry['parameters'] = {'tilt_max': 16, 'tilt_why': 'The lunge drives the whole body forward into the bite at the prey.'}
        rig['clips'][name] = entry

    tight = (fy_deg - 2.0, fr_deg - 3.0)
    ruffle_out = (min(0.0, fy_deg + 14.0), fr_deg + 18.0)
    ruffle_in = (fy_deg + 2.0, fr_deg + 4.0)
    ruffle_mid = (min(0.0, fy_deg + 8.0), fr_deg + 10.0)
    ruffle = [
        (0, *tight), (1.95, *tight), (2.07, *ruffle_out), (2.15, *ruffle_in),
        (2.23, *ruffle_out), (2.31, *ruffle_in), (2.39, *ruffle_mid), (2.65, *tight), (3.2, *tight),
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
    rig['clips'].update(mantle_moves(compat_cfg, wing_bones, root_pivot))

    def _rot_zyx(rx_d, ry_d, rz_d):
        rx, ry, rz = math.radians(rx_d), math.radians(ry_d), math.radians(rz_d)
        cx, sx = math.cos(rx), math.sin(rx)
        cy, sy = math.cos(ry), math.sin(ry)
        cz, sz = math.cos(rz), math.sin(rz)
        return (
            (cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx),
            (sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx),
            (-sy,     cy * sx,                cy * cx),
        )

    def _mat_mul(a, b):
        return tuple(
            tuple(sum(a[r][k] * b[k][c] for k in range(3)) for c in range(3))
            for r in range(3)
        )

    def _sample_rot(rot_map, t):
        if not rot_map:
            return [0.0, 0.0, 0.0]
        pts = sorted((float(k), v) for k, v in rot_map.items())
        if t <= pts[0][0]:
            return list(pts[0][1])
        for (t0, v0), (t1, v1) in zip(pts, pts[1:]):
            if t <= t1:
                q = (t - t0) / max(1e-9, t1 - t0)
                return [a + (b - a) * q for a, b in zip(v0, v1)]
        return list(pts[-1][1])

    # Unified exact 3D gravity compensation on every Flandre crystal across all clips (including tease/mantle).
    for hinge in wing_bones:
        if not hinge['name'].startswith('predator_crystal_'):
            continue
        index = int(hinge['name'][-1])
        for clip in rig['clips'].values():
            parent_rot = clip['tracks'].get(hinge['parent'], {}).get('rotation')
            if not parent_rot:
                continue
            root_rot = clip['tracks'].get('root', {}).get('rotation')
            body_rot = clip['tracks'].get('body_motion', {}).get('rotation')
            time_set = {float(k) for k in parent_rot}
            if root_rot:
                time_set.update(float(k) for k in root_rot)
            if body_rot:
                time_set.update(float(k) for k in body_rot)
            times = sorted(time_set)
            swing = {}
            for tf in times:
                tk = str(round(tf, 5)) if str(tf) not in parent_rot else str(tf)
                if len(times) == 1 and '0' in parent_rot:
                    tk = '0'
                m = _rot_zyx(*_sample_rot(root_rot, tf))
                m = _mat_mul(m, _rot_zyx(*_sample_rot(body_rot, tf)))
                m = _mat_mul(m, _rot_zyx(*_sample_rot(parent_rot, tf)))
                ux, uy, uz = m[1][0], m[1][1], m[1][2]
                phase = math.tau * tf / max(1e-6, clip['duration'])
                drift = (2.5 + 0.8 * index) * math.sin(phase - 0.33 * index) if len(times) > 1 else 0.0
                cx = math.degrees(math.asin(max(-1.0, min(1.0, uz)))) * 0.92
                cz = math.degrees(math.atan2(-ux, uy)) * 0.92 + drift
                swing[tk] = [round(cx, 4) + 0.0, 0.0, round(cz, 4) + 0.0]
            if clip.get('loop') and len(times) > 1:
                k_first = next(iter(swing))
                k_last = list(swing)[-1]
                swing[k_last] = list(swing[k_first])
            clip['tracks'][hinge['name']] = {'rotation': swing}
    return rig


def compose_assembled_atlas(base_atlas, preset_id, recipe, face_boxes, preset_index, marisa_tex_dir):
    """Compose one predator atlas from canonical shared face parts (with legacy fallback for non-preset inputs)."""
    atlas = base_atlas.copy()
    source_id = 'angry' if preset_id == 'biting' else preset_id
    blush_expected = {}
    if source_id in preset_index:
        preset = read(LIB / preset_index[source_id])
        for slot, box in face_boxes.items():
            part_im = Image.open(LIB / preset['parts'][slot]).convert('RGBA')
            resized = part_im.resize((box[2] - box[0], box[3] - box[1]), Image.Resampling.NEAREST)
            atlas.paste(resized, box[:2])
            if slot.startswith('face_blush_'):
                blush_expected[slot] = resized.tobytes()
    else:
        with Image.open(marisa_tex_dir / f'{source_id}.png') as shared_img:
            shared = shared_img.convert('RGBA')
        for slot, box in face_boxes.items():
            crop = shared.crop(box)
            atlas.paste(crop, box[:2])
            if slot.startswith('face_blush_'):
                blush_expected[slot] = crop.tobytes()

    box = face_boxes['face_mouth']
    if preset_id == 'biting':
        bite = fp.draw_grid(recipe['fang_mouths'][preset_id])
        atlas.paste(bite.resize((box[2]-box[0], box[3]-box[1]), Image.Resampling.NEAREST), box[:2])
    else:
        style_mouth_box(atlas, box, recipe, preset_id=preset_id)
        style_drool(atlas, face_boxes['face_effect_mouth'], recipe)
    recolor_ruby_eyes(atlas, [face_boxes['face_eye_left'], face_boxes['face_eye_right']], recipe['palette'])
    atlas = fp.recolor_brows(atlas, recipe['id'])

    for slot, expected in blush_expected.items():
        if atlas.crop(face_boxes[slot]).tobytes() != expected:
            raise ValueError(f'{recipe["id"]}/{preset_id}: altered shared blush on {slot}')
    if any(c not in (0, 255) for _, c in atlas.getchannel('A').getcolors()):
        raise ValueError(f'{recipe["id"]}/{preset_id}: non-binary alpha pixel')
    return atlas


def export(ident, shared):
    recipe = variant_recipe(shared, ident)
    profile = read((HERE / recipe['body_standard']).resolve())['body_profile']
    base = LIB / 'body-standard/inputs/marisa'
    shared_dir = LIB / 'assembled/marisa'
    shared_bb = read(shared_dir / 'marisa.bbmodel')
    original_rig = read(shared_dir / 'animation-rig.json')
    shared_neutral = Image.open(shared_dir / 'textures/neutral.png').convert('RGBA')
    preset_index = read(LIB / 'expressions/index.json')['presets']

    elements = [build_body(profile, swatch_center('skin'))]
    face_boxes = {}
    for elem, group in zip(shared_bb['elements'], original_rig['groups']):
        if not elem['name'].startswith('face_'):
            continue
        e = copy.deepcopy(elem)
        e['bone'] = group
        elements.append(e)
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

    elements.extend(build_hair(recipe))
    elements.extend(build_cap(recipe))
    wing_elems, wing_bones = build_wings(recipe)
    elements.extend(wing_elems)

    rig = build_rig(original_rig, recipe, profile, wing_bones)
    rig['groups'] = [e['bone'] for e in elements]
    rig['element_vertex_counts'] = [len(vertices(e, 256)) // 8 for e in elements]
    names = {b['name']: i for i, b in enumerate(rig['bones'])}
    rig['vertex_weights'] = [w for e in elements for w in weights_for(e, e['bone'], names, vertices(e, 256))]

    out = HERE / 'assembled' / ident
    tex_out = out / 'textures'
    tex_out.mkdir(parents=True, exist_ok=True)

    base_atlas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    base_atlas.paste(shared_neutral.crop((144, 144, 176, 176)), (192, 192))
    for rect in [(1, 49, 2, 50), (111, 111, 112, 112)]:
        base_atlas.paste(shared_neutral.crop(rect), rect[:2])
    paint_pixel_swatches(base_atlas, recipe['palette'])
    for i, rgb in enumerate(recipe['wing'].get('crystals', [])):
        for tone, shade in enumerate((0.66, 0.89, 1.0, 1.36)):
            color = tuple(min(255, round(c * shade + (55 if tone == 3 else 0))) for c in rgb)
            u = 128 + 16 * i + 4 * tone
            base_atlas.paste(color + (255,), (u, 48, u + 4, 64))

    texture_records = {}
    stems = sorted({p.stem for p in (base / 'textures').glob('*.png')}) + ['biting']
    for stem in stems:
        atlas = compose_assembled_atlas(base_atlas, stem, recipe, face_boxes, preset_index, base / 'textures')
        target = tex_out / f'{stem}.png'
        atlas.save(target)
        texture_records[stem] = sha(target)

    png = (tex_out / 'neutral.png').read_bytes()
    uid = lambda key: str(uuid.uuid5(uuid.NAMESPACE_URL, f'mcyukkuri/predators/{ident}/{key}'))
    nodes = {b['name']: dict(name=b['name'], uuid=uid('bone/' + b['name']), origin=b['pivot'], children=[])
             for b in rig['bones']}
    for e in elements:
        e['uuid'] = uid(e['name'])
        nodes[e['bone']]['children'].append(e['uuid'])
    for b in rig['bones']:
        if b['parent']:
            nodes[b['parent']]['children'].append(nodes[b['name']])

    model = copy.deepcopy(shared_bb)
    model.update(
        name=recipe['label'],
        elements=elements,
        animations=[],
        resolution={'width': 256, 'height': 256},
        outliner=[nodes[b['name']] for b in rig['bones'] if not b['parent']],
    )
    model['meta']['model_format'] = 'free'
    model['textures'] = [{
        **shared_bb['textures'][0],
        'name': ident + '.png',
        'path': ident + '.png',
        'source': 'data:image/png;base64,' + base64.b64encode(png).decode('ascii'),
        'width': 256, 'height': 256, 'uv_width': 256, 'uv_height': 256,
    }]
    for cname, clip in rig['clips'].items():
        animators = {}
        for bone, tracks in clip['tracks'].items():
            frames = []
            for channel, kmap in tracks.items():
                for t, value in kmap.items():
                    translated = ([-value[0], -value[1], value[2]] if channel == 'rotation'
                                  else [-value[0], value[1], value[2]] if channel == 'position' else value)
                    frames.append(dict(channel=channel, data_points=[dict(zip(['x', 'y', 'z'], map(str, translated)))],
                                       uuid=uid(cname + bone + channel + t), time=float(t), interpolation='linear'))
            animators[uid('bone/' + bone)] = dict(name=bone, type='bone', keyframes=frames)
        model['animations'].append(dict(uuid=uid('clip/' + cname), name='animation.' + ident + '.' + cname,
                                        loop='loop' if clip['loop'] else 'once', length=clip['duration'], animators=animators))
    save(out / (ident + '.bbmodel'), model)
    save(out / 'animation-rig.json', rig)
    return dict(
        status=shared['status'],
        source='species.json + species_geometry.py + author_species.py',
        base_model_sha256=sha(base / 'marisa.bbmodel'),
        base_rig_sha256=sha(base / 'animation-rig.json'),
        shared_model='standards/yukkuri-library/assembled/marisa/marisa.bbmodel',
        shared_model_sha256=sha(shared_dir / 'marisa.bbmodel'),
        shared_rig='standards/yukkuri-library/assembled/marisa/animation-rig.json',
        shared_rig_sha256=sha(shared_dir / 'animation-rig.json'),
        geometry_identifier='geometry.' + ident,
        model_sha256=sha(out / (ident + '.bbmodel')),
        rig_sha256=sha(out / 'animation-rig.json'),
        elements=len(elements),
        triangles=sum(rig['element_vertex_counts']) // 3,
        bones=len(rig['bones']),
        textures=texture_records,
        body_width_blocks=0.8,
        units_per_block=16,
    )


def main():
    config = read(HERE / 'species.json')
    records = {ident: export(ident, config) for ident in config['variants']}
    save(HERE / 'species-manifest.json', dict(
        status=config['status'],
        models=records,
        inputs={p.name: sha(p) for p in [HERE / 'species.json', HERE / 'species_geometry.py', Path(__file__)]},
    ), pretty=True)
    for ident, record in records.items():
        print(ident, record['elements'], 'elements', record['triangles'], 'triangles')


if __name__ == '__main__':
    main()
