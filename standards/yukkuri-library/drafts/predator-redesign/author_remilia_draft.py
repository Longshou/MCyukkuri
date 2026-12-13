"""Build the two editable adult predator studies in output/ from the shared Marisa rig."""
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
sys.path[:0] = [
    str(LIB / 'subspecies/predator'),
    str(LIB / 'ecology/house-yukkuri'),
    str(LIB),
    str(LIB / 'tools'),
]
import face_palette as fp  # noqa: E402
from mesh_geometry import mesh, vertices  # noqa: E402
from species_geometry import body as build_body, tube  # noqa: E402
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
    return [(u0 + u1) * 0.5 + .5, (v0 + v1) * 0.5 + .5]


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
                px[x0 + cx, y0 + cy] = outline if is_edge else (mid if cy >= h*.63 else iris)


ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'


def remap_patches(model, face_library, corrections):
    """Use only patches for the *same* curved face meshes, matched by name."""
    src = read(ASSETS / 'yukkuri/marisa.json')
    src_library = face_library['models']['marisa']
    slots = {part['name']: i for i, part in enumerate(model['parts'])}
    mapping = {}
    for i, part in enumerate(src['parts']):
        if not part['name'].startswith('face_'):
            continue
        index = slots[part['name']]
        dst = model['parts'][index]
        def values(m, p):
            return m['vertices'][p['start']*8:(p['start']+p['count'])*8]
        if values(src, part) != values(model, dst):
            raise ValueError('Unexpected face topology: ' + part['name'])
        mapping[i] = index
    patches = src.get('expression_patches', {}) | src_library['expression_patches'] | corrections['marisa']['expression_patches']
    return {key: [dict(e, index=mapping[e['index']]) for e in edits]
            for key, edits in patches.items()}


def fang_tile(tile):
    """Work at face-pixel density (14x12). Open lips contain ivory canines clipped inside the
    upper cavity; closed lips tuck two symmetric canines below the main horizontal lip stroke
    (anchoring cleanly on cheek-crease mouths such as cheek_skew and mouth_full)."""
    tile = tile.copy()
    px = tile.load()
    box = tile.getbbox()
    if not box:
        return tile
    left, top, right, bottom = box
    fill = {fp.MOUTH_CAVITY, fp.MOUTH_TONGUE, fp.MOUTH_SOFT_FILL, fp.MOUTH_TONGUE_HI, fp.MOUTH_DRY_MID}
    center = (left + right) // 2

    if any(px[x, y] in fill for y in range(top, bottom) for x in range(left, right)):
        best = None
        for y in range(top, bottom):
            l_in = [x for x in range(left, center) if px[x, y] in fill]
            r_in = [x for x in range(right - 1, center - 1, -1) if px[x, y] in fill]
            if not (l_in and r_in):
                continue
            lx, rx = l_in[0], r_in[0]
            if best is None:
                best = (y, lx, rx, l_in, r_in)
            if rx - lx >= 2:
                best = (y, lx, rx, l_in, r_in)
                break
        if best is not None:
            y, lx, rx, l_in, r_in = best
            px[lx, y] = fp.MOUTH_TEETH
            px[rx, y] = fp.MOUTH_TEETH
            l_big = len(l_in) >= 3 and y + 1 < bottom and px[lx, y + 1] in fill
            r_big = len(r_in) >= 3 and y + 1 < bottom and px[rx, y + 1] in fill
            if l_big and r_big and (rx - lx) >= 4:
                px[lx + 1, y] = px[lx, y + 1] = fp.MOUTH_TEETH
                px[rx - 1, y] = px[rx, y + 1] = fp.MOUTH_TEETH
            return tile
        for sign in (-1, 1):
            half = range(left, center) if sign < 0 else range(right - 1, center - 1, -1)
            for y in range(top, bottom):
                inside = [x for x in half if px[x, y] in fill]
                if inside:
                    px[inside[0], y] = fp.MOUTH_TEETH
                    break
        return tile

    row_counts = {y: sum(1 for x in range(left, right) if px[x, y][3]) for y in range(top, bottom)}
    lip_row = max(row_counts, key=lambda y: (row_counts[y], -y))
    col_span = {}
    for x in range(left, right):
        ys = [y for y in range(top, bottom) if px[x, y][3]]
        if ys:
            col_span[x] = (ys[0], ys[-1])
    crease_xs = {x for x, (y0, y1) in col_span.items()
                 if y1 - y0 >= 3 and (y0 <= lip_row - 2 or y1 >= lip_row + 2)}
    lip_xs = sorted(x for x in col_span if x not in crease_xs)
    if len(lip_xs) < 4:
        lip_xs = sorted(col_span)
    l_left, l_right = lip_xs[0], lip_xs[-1] + 1
    l_width = l_right - l_left

    if l_width <= 4:
        tooth_cols = [(-1, l_left), (1, l_right - 1)]
    elif crease_xs:
        tooth_cols = [(-1, l_left + 1), (1, l_right - 1)]
    else:
        tooth_cols = [(-1, l_left + 1), (1, l_right - 2)]

    for sign, x in tooth_cols:
        stroke = [y for y in range(top, bottom) if px[x, y][3] and (not crease_xs or abs(y - lip_row) <= 1)]
        if not stroke:
            stroke = [y for y in range(top, bottom) if px[x, y][3]]
        if not stroke:
            continue
        y = min(stroke[-1] + 1, tile.height - 2)
        ink = px[x, stroke[-1]]
        if ink == fp.MOUTH_TEETH:
            ink = fp.MOUTH_OPEN_INK
        px[x, y] = fp.MOUTH_TEETH
        px[x, y + 1] = ink
        if 0 <= x + sign < tile.width and not px[x + sign, y][3]:
            px[x + sign, y] = ink
    return tile


def compose_face_atlas(base_atlas, preset_id, recipe, boxes):
    """Keep the source eyes, expressions, tears and effects in their native slots."""
    atlas = base_atlas.copy()
    source = 'angry' if preset_id == 'biting' else preset_id
    with Image.open(ASSETS / 'textures/entity/marisa' / (source+'.png')) as image:
        shared = image.convert('RGBA')
    for box in boxes.values():
        atlas.paste(shared.crop(box), box[:2])
    mouth = boxes['face_mouth']
    if preset_id in recipe['fang_mouths']:
        tile = fp.draw_grid(recipe['fang_mouths'][preset_id])
        if tile.size != fp.SLOT_SIZES['face_mouth'] or any(
                c[3] and c not in fp.ALLOWED_MOUTH_COLORS for _, c in tile.getcolors()):
            raise ValueError('Invalid mouth tile for ' + preset_id)
    else:
        tile = fang_tile(atlas.crop(mouth).resize(fp.SLOT_SIZES['face_mouth'], Image.Resampling.NEAREST))
    if tile.getbbox() and not any(c == fp.MOUTH_TEETH for _,c in tile.getcolors()):
        raise ValueError('Missing fang: ' + preset_id)
    atlas.paste(tile.resize((mouth[2]-mouth[0],mouth[3]-mouth[1]), Image.Resampling.NEAREST), mouth[:2])
    if not source.startswith('remains_'):
        recolor_ruby_eyes(atlas, [boxes['face_eye_left'], boxes['face_eye_right']], recipe['palette'])
    atlas = fp.recolor_brows(atlas, recipe['id'])
    # Compare the complete shared slots, including transparency and puff glints.
    for side in ('left', 'right'):
        box = boxes['face_blush_' + side]
        if atlas.crop(box).tobytes() != shared.crop(box).tobytes():
            raise ValueError(f"{recipe['id']}/{preset_id}: altered shared blush on {side}")
    return atlas


def variant_recipe(shared, ident):
    variant = shared['variants'][ident]
    mouths = {}
    for names, start, rows in shared['mouth_tiles']:
        blank = ['.'*14]*12
        blank[start:start+len(rows)] = rows
        for name in names.split():
            if name in mouths:
                raise ValueError('Duplicate mouth: ' + name)
            mouths[name] = blank
    return dict(shared, id=ident, label=variant['label'], fang_mouths=mouths,
                palette=shared['palette'] | variant['palette'],
                wing=shared['wing'] | variant['wing'])


# ---------------------------------------------------------------------------
# Geometry builders (unified voxel-beveled hair + placement-fit dome + plush cap + 3D bat wings)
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
            triangle([a, a+n, b+n], [uv[0], uv[3], uv[2]])
            triangle([a, b+n, b], [uv[0], uv[2], uv[1]])

    for row in (0, len(rings)-1):
        center = len(points)
        points.append([sum(p[k] for p in rings[row]) / n for k in range(3)])
        for i in range(n):
            a = row * n + i
            b = row * n + (i + 1) % n
            paint = colors(max(0, row-1), i) if callable(colors) else colors
            uv = swatch_center(paint) if isinstance(paint, str) else paint[:2]
            triangle([center, b, a] if row else [center, a, b], [uv]*3)
    e = mesh(name, points, faces, uvs)
    e['bone'] = bone
    return e


def rounded_box(x, y, z, w, d):
    """Bevel the four vertical edges; keep the broad, flat pixel faces."""
    return [[x + w*a, y, z + d*b] for a, b in (
        (-.79,-1),(.79,-1),(1,-.67),(1,.67),(.79,1),(-.79,1),(-1,.67),(-1,-.67))]


def build_hair(recipe):
    h = recipe['hair']
    flat = h['fringe_depth']
    out = []
    # One continuous scalp, still closed if the cap is removed.
    scalp = [rounded_box(0, y, z, w, d) for y, z, w, d in (
        (7.60,.23,5.95,5.24), (7.91,.28,6.21,5.27), (8.46,.28,6.17,4.92), (9.12,.30,5.76,4.54),
        (9.65,.32,4.98,3.92), (9.97,.35,3.77,3.11), (10.09,.35,2.26,2.02))]
    out.append(loft('predator_hair_crown', scalp, 'hair', 'hair'))

    def lock(name, bone, rows, color='hair'):
        # Slightly staggered bands at the ends keep a stepped silhouette. Map a
        # single strand tile from root to tip instead of repeating it per step.
        def paint(j, i):
            if j == 0 and len(rows) >= 5:
                return 'hair_dark'
            u, v, r, t = swatch_uv(color)
            scale = (t-v) / (rows[-1][0] - rows[0][0])
            return (u, v + scale*(rows[-1][0]-rows[j+1][0]), r, v + scale*(rows[-1][0]-rows[j][0]))
        out.append(loft('predator_'+name, [rounded_box(x,y,z,w,d) for y,x,z,w,d in rows], bone, paint))

    # Keep the original seven lock lengths. Stagger their roots so the
    # narrow tips fall between and outside the brows, not across them.
    # root x, half width, tip x, half width, tip height, depth inset
    if recipe['id'] == 'remilia':
        fringe = [
            (-4.96,1.16,-5.34,.53,5.96,.24),
            (-3.27,1.19,-3.53,.62,7.04,.11),
            (-1.65,1.03,-1.47,.40,6.54,.17),
            (  .28,1.31, -.12,.36,6.02,0),
            ( 1.94,1.05, 1.59,.46,6.71,.09),
            ( 3.48,1.10, 3.66,.59,7.12,.16),
            ( 5.01,1.09, 5.42,.51,6.04,.26)]
    else:
        fringe = [
            (-4.93,1.14,-5.17,.47,6.11,.25),
            (-3.44,1.18,-3.78,.57,7.11,.16),
            (-1.96,1.12,-1.58,.43,6.69,.07),
            ( -.38,1.32,  .16,.37,6.08,0),
            ( 1.52,1.08, 1.46,.42,6.51,.16),
            ( 3.18,1.19, 3.55,.63,7.01,.10),
            ( 4.98,1.14, 5.37,.52,5.93,.23)]
    for i, (root, width, tip, end, y, inset) in enumerate(fringe):
        rows = []
        for height, sweep, spread, depth in (
                (y, 0, 0, .14), (y+.30,.05,.04,.10),
                (y+.36,.13,.36,.07), (y+.70,.20,.45,.04),
                (y+.77,.32,.75,.02), (8.23,.59,1,0),
                (8.78,.79,1,.21), (9.53,1,.95,.75)):
            x = tip + (root-tip)*sweep
            w = end + (width-end)*spread
            rows.append((height, x, -flat+inset+depth+.55, w, .55))
        lock('bang_'+str(i), 'bangs', rows)

    # Tuck two cheek curls under the outer fringe. The adjacent panels flare
    # towards the nape, leaving the cheeks and the rear marking unobstructed.
    for side, s in (('left',-1),('right',1)):
        width = h['cheek_width']
        lock('hair_cheek_'+side, 'hair', [
            (1.64,s*5.69,-4.02,.38,.55), (1.99,s*5.82,-4.04,.53,.62),
            (2.09,s*6.03,-4.04,.75,.72), (2.62,s*6.23,-4.01,.86,.81),
            (3.48,s*6.37,-3.92,.87,.97), (5.34,s*6.32,-3.90,.90,1.02),
            (6.53,s*6.13,-3.87,.97,1.08), (7.84,s*5.87,-3.58,.96,1.24),
            (9.36,s*5.04,-2.95,.85,1.28)])
        for i, (z,d,bottom) in enumerate(((-2.13,1.19,1.18),(.09,1.27,1.55),(2.41,1.34,1.20),(4.09,1.07,1.84))):
            x = width - .91 - (.68 if i==3 else 0)
            lock(f'hair_side_{side}_{i}', 'hair', [
                (bottom,s*(x+.53),z,.45,d*.57), (bottom+.40,s*(x+.55),z,.58,d*.64),
                (bottom+.48,s*(x+.26),z,.91,d*.90), (bottom+1.18,s*(x+.09),z,.98,d),
                (4.26,s*x,z,.95,d), (6.56,s*(x-.18),z,.91,d),
                (7.98,s*(x-.54),z*.94,.90,d), (9.34,s*(x-1.36),z*.85,.84,d*.90)])
    for i in range(-3,4):
        x = i*1.69
        z = h['back_depth'] - .032*x*x
        bottom = [3.05,2.72,2.23,1.92][abs(i)]
        lock(f'hair_back_{i+3}', 'rear_hair', [
            (bottom,x*1.09,z-.61,.49,.51), (bottom+.38,x*1.08,z-.61,.68,.61),
            (bottom+.43,x*1.04,z-.65,.87,.77), (4.26,x,z-.81,1.00,.95),
            (6.55,x,z-.89,.99,.87), (7.76,x*.98,z-1.14,1.05,.84),
            (9.39,x*.85,z-1.70,.94,.82)])
    # Fit every upper section to the same curved envelope as the bonnet.
    # Leave the forehead flat below the brows to keep the tips in contact.
    cap = recipe['cap']
    for piece in out:
        for p in piece['vertices'].values():
            x, y, z = p
            if y <= 6.4:
                continue
            z -= cap['center_z']
            r = math.hypot(abs(x/cap['band_rx'])**(1/.89), abs(z/cap['band_rz'])**(1/.89))**.89
            limit = max(.915, 1.41 - .165*(y-6.4))
            if r > limit:
                p[0] = x*limit/r
                p[2] = z*limit/r + cap['center_z']
    if recipe['id'] == 'flandre':
        # Cinch the outer temple lock into the bob. The loose tip follows
        # the cheek line instead of adding a second full fringe beside it.
        lock('ponytail','hair',[
            (1.94,-6.55,-3.96,.18,.38), (2.20,-6.80,-4.08,.36,.63),
            (2.50,-7.01,-4.12,.45,.79), (2.65,-7.07,-4.14,.54,.91),
            (3.34,-7.12,-4.10,.65,1.02), (4.02,-7.03,-4.06,.73,1.15),
            (4.79,-6.82,-4.01,.69,1.10), (5.39,-6.67,-3.97,.56,.97),
            (5.99,-6.47,-3.88,.51,.86), (6.81,-6.18,-3.52,.61,.88),
            (7.75,-5.87,-3.04,.67,.91)])
        out.append(loft('predator_ponytail_tie',
                        [rounded_box(-x,y,-4.10,w,d) for x,y,w,d in
                         ((6.72,5.22,.71,1.06),(6.68,5.38,.78,1.16),
                          (6.53,5.73,.77,1.15),(6.48,5.86,.75,1.14),
                          (6.44,6.02,.70,1.06))],
                        'hair',lambda j,i: ('ribbon_dark','ribbon','cap_light','ribbon')[j]))
    return out


def build_cap(recipe):
    cfg = recipe['cap']
    y0, z0 = cfg['base_y'], cfg['center_z']
    n = cfg['pleats'] * 4

    def ring(rx, rz, height, gather=0, drape=0, lobes=16):
        result = []
        for i in range(n):
            a = math.tau*i/n
            fold = math.cos(lobes*a)
            # Rounded-square brim over the standard head. Lift the centre of
            # the front edge slightly, letting both sides fall over the bob.
            x = math.copysign(abs(math.sin(a))**.89, math.sin(a))
            z = -math.copysign(abs(math.cos(a))**.89, math.cos(a))
            lift = (.23*z*z - .12) * min(1, rx/5)
            result.append([(rx+gather*fold)*x, y0+height+lift-drape*fold, z0+(rz+gather*fold)*z])
        return result

    # Bias-cut cloth flares out from a gathered waist. Underfold, piped
    # hem and upper surface share vertices, including at each valley.
    rx, rz = cfg['ruffle_rx'], cfg['ruffle_rz']
    bx, bz = cfg['band_rx'], cfg['band_rz']
    pleats = cfg['pleats']
    brim = [ring(5.52,4.36,.43), ring(bx,bz,.46,.04,.04,pleats),
            ring(rx-.20,rz-.18,-.15,.30,.32,pleats),
            ring(rx,rz,-.12,.30,.32,pleats),
            ring(rx,rz,.12,.30,.32,pleats),
            ring(rx-.20,rz-.17,.24,.28,.27,pleats),
            ring(bx+.62,bz+.53,.62,.17,.12,pleats),
            ring(bx,bz,.97,.03,.03,pleats)]
    def trim(j, i):
        valley = i%4 in (1,2)
        return (['cap_deep','cap_shade','cap_shade','cap_light','cap','cap_shade','cap'][j]
                if valley else ['cap_shade','cap','cap','cap_light','cap_light','cap','cap_light'][j])
    out = [loft('predator_cap_brim_base', brim, 'hat', trim)]
    ribbon = [ring(bx+.16,bz+.14,.81),ring(bx+.15,bz+.13,1.01),
              ring(bx+.08,bz+.08,1.47),ring(bx+.11,bz+.10,1.67)]
    out.append(loft('predator_cap_band', ribbon, 'hat',
                    lambda j,i: ['ribbon_dark','ribbon','ribbon_light'][j]))

    # Eight gathered lobes lose their creases towards the top. Tile each
    # half separately so that a UV seam never cuts across a pleat.
    dx, dz = cfg['dome_rx'], cfg['dome_rz']
    profiles = [(1.56,.87,.03,0,61.5), (1.86,.96,.19,.06,53), (2.53,1,.28,.10,41),
                (3.32,.98,.26,.01,30), (4.05,.89,.21,-.10,20),
                (4.58,.70,.14,-.08,11),(4.91,.45,.08,-.03,5),(5.02,.20,0,0,1)]
    crown = [ring(dx*scale,dz*scale,y,g,d,8) for y,scale,g,d,v in profiles]
    def cotton(j, i):
        u, v = CAP_DOME_UV[:2]
        step = 62.2/(n//2)
        left = u + .55 + ((i+4) % (n//2)) * step
        return left, v+profiles[j+1][-1]+.25, left+step, v+profiles[j][-1]+.25
    out.append(loft('predator_cap_crown', crown, 'hat', cotton))

    # The knot hugs the red band. Shape the two loops in cross-section,
    # pinch them at the knot and fold their outer edges back.
    def bow_part(name, rings, paint):
        e = loft('predator_cap_'+name, rings, 'hat', paint)
        for k,(x,y,z) in e['vertices'].items():
            if recipe['id'] == 'flandre':
                a = -.80
                x *= .76
                # Ribbon ends pass over the pleated hem at its widest point.
                z += 1.11 + (.98*min(1, max(0, (1.3-y)/2)) if name.startswith('tail_') else 0)
                x, z = x*math.cos(a)-z*math.sin(a), -x*math.sin(a)-z*math.cos(a)
                e['vertices'][k] = [x, y0+y*.84+.95, z0+z]
            else:
                e['vertices'][k] = [x, y0+y*.89, z0+z]
        if recipe['id'] == 'flandre':
            for face in e['faces'].values():
                face['vertices'].reverse()
        out.append(e)
    bow_part('knot', [rounded_box(0,h,6.02,w,d) for h,w,d in (
        (.43,.70,.51),(.66,.92,.79),(1.94,.88,.77),(2.24,.67,.52))],
        lambda j,i: ['ribbon_dark','ribbon_light','ribbon'][j])
    for side,s in (('left',-1),('right',1)):
        # Sweep along X instead of Y. Preserve handedness on the mirror.
        loops = []
        for x,h,w,d,z in ((.61,1.31,.55,.33,6.10),(1.62,1.51,1.15,.51,6.21),
                         (3.70,1.76,1.83,.73,6.02),(4.35,1.76,1.94,.71,5.77),
                         (4.60,1.76,1.97,.65,5.72),(4.98,1.76,1.92,.52,5.59)):
            loops.append([[s*x,h-s*a,z+b] for a,b in ((-.89*w,-d),(.89*w,-d),
                          (w,-.62*d),(w,.59*d),(.83*w,d),(.29*w,.87*d),(0,.32*d),
                          (-.29*w,.87*d),(-.83*w,d),(-w,.59*d),(-w,-.62*d))])
        def satin(j,i):
            if j==3:
                return 'cap_light'
            if i in (5,6):
                return 'ribbon_dark'
            return 'ribbon_light' if i in (3,8) or j==4 else 'ribbon'
        bow_part('bow_'+side,loops,satin)
        tail = [rounded_box(s*x,y,z,w,.22) for y,x,z,w in (
            (-1.88,1.98,6.24,.84),(-1.53,1.88,6.30,.87),(-1.32,1.81,6.32,.86),
            (-.51,1.39,6.44,.77),(.56,.84,6.35,.62),(1.19,.58,6.08,.49))]
        bow_part('tail_'+side,tail,lambda j,i: ['ribbon','cap_light','ribbon','ribbon_dark','ribbon'][j])
    return out


def bat_sail(name, bone, sign, wrist, edge):
    """One continuous membrane. The seams between bays are the finger rays."""
    # A single root and three radial rows follow each scallop. A shared
    # edge at each finger prevents gaps when looking into the arched wing.
    points = [wrist]
    n = len(edge)
    for row in range(1, 4):
        v = row/3
        for i, tip in enumerate(edge):
            p = [a+(b-a)*v for a,b in zip(wrist,tip)]
            p[2] += .25*math.sin(math.pi*v)*math.sin(math.pi*((i-2)%4)/4)
            points.append(p)

    faces, uvs = [], []
    def add(indices, coords):
        # From the left shoulder to the distal tip around the lower arc.
        if sign > 0:
            indices, coords = indices[::-1], coords[::-1]
        faces.append(indices)
        uvs.append(coords)
    u0,v0,u1,v1 = WING_MEMBRANE_UV
    for i in range(n-1):
        left = u0+1.5 + ((i-2)%4)*15.25
        right = left+15.25
        for j in range(3):
            top = v0+1.5+j*20.3
            bottom = top+20.3
            b = 1+j*n+i
            a = b-n if j else 0
            add([a,b,b+1], [[left,top],[left,bottom],[right,bottom]])
            if j:
                add([a,b+1,a+1], [[left,top],[right,bottom],[right,top]])

    # The offline renderer culls back faces. Give the membrane a narrow
    # physical rim, stitched to the same outline on both sides.
    offset = len(points)
    middle = points
    points = [[x,y,z+dz] for dz in (-.055,.055) for x,y,z in middle]
    boundary = set()
    for tri, tex in zip(faces.copy(), uvs.copy()):
        faces.append([offset+i for i in reversed(tri)])
        uvs.append(tex[::-1])
        for a,b in zip(tri, tri[1:]+tri[:1]):
            if (b,a) in boundary:
                boundary.remove((b,a))
            else:
                boundary.add((a,b))
    for a,b in sorted(boundary):
        faces.extend(([b,a,a+offset],[b,a+offset,b+offset]))
        uvs.extend([[[u0+.5,v0+.5]]*3]*2)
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
    """The pendant hinge is placed directly on a joint of the dark spar."""
    frame = swatch_center('wing_bone_dark')
    rim = swatch_center('wing_bone')
    # Extend the first spar into the lock even at the maximum dance yaw.
    path = [wp(-.04,0,-.68), wp(1.48,1.49,.31), wp(3.28,2.10,.66),
            wp(5.01,1.94,.85), wp(6.76,1.38,1.02), wp(8.55,.75,1.16), wp(9.33,.15,1.26)]
    out, bones = [], []
    for i,(p,q) in enumerate(zip(path,path[1:])):
        out.append(tube(f'predator_wing_frame_{side}_{i}', p,q,.25-.022*i,frame,bone,taper=.23-.022*i))
    out.append(tube(f'predator_wing_spur_{side}',path[2],wp(2.94,2.71,.61),.14,rim,bone,taper=.045))
    for i,p in enumerate(path[2:-1]):
        name = f'predator_crystal_{side}_{i}'
        bones.append({'name':name,'parent':bone,'pivot':p})
        x,y,z = p
        length = (2.36,2.60,2.36,2.04)[i]
        tip = y-.43
        out.append(tube(f'predator_crystal_link_{side}_{i}',p,[x,tip-.15,z],.088,frame,name))
        # Two offset ridges, a light-facing facet and a long shaded point.
        rings = [[[x+math.cos(a)*w, tip-t*length, z+math.sin(a)*w*.81]
                  for a in [math.pi*j/3+.18*sign for j in range(6)]]
                 for t,w in ((1,.042),(.38,.63),(.29,.59),(0,.10))]
        def facet(j,k):
            tone = ((0,1,0,1,2,0),(1,2,1,2,3,2),(1,2,1,2,2,1))[j][k]
            u,v = 129.5+i*16+tone*4, 54.5
            return u,v,u,v
        out.append(loft(name,rings,name,facet))
    return out,bones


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

        if recipe['id'] == 'flandre':
            elements, hinges = crystal_branch(wp, bname, side, sign)
            out.extend(elements)
            bones.extend(hinges)
            continue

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

        # The entire fan uses one set of vertices, with the three
        # concave arcs meeting exactly under the finger bones.
        edge = [p_elb, p_root, t4]
        for a,ctrl,b in ((t4,sc3_ctrl,t3),(t3,sc2_ctrl,t2),(t2,sc1_ctrl,t1)):
            edge.extend(_quad_bezier(a, ctrl, b, 5)[1:])
        edge.append(p_knk)
        out.append(bat_sail(f'predator_membrane_{side}', bname, sign, p_wri, edge))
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
        ('predator_land', 0.8, 25, 10, False),
        ('predator_bite', 0.8, 9, -14, False),
    ]:
        tracks = {'body_motion': {'rotation': {'0': [tilt, 0, 0]}}, 'world_motion': {'position': {'0': [0, 0, 0]}}}
        for side, sign in (('left', -1.0), ('right', 1.0)):
            wkeys = {
                str(round(i * dur / 8, 5)): [0, sign * (10 if name != 'predator_bite' else 26), sign * amp * math.sin(i * math.tau / 8)]
                for i in range(9)
            }
            if name == 'predator_land':
                # Brake with a raised leading edge, then ease back into
                # the normal fold before the tips can reach the ground.
                wkeys = keys([(0, [0, -sign*10, 0]), (.19, [0, -sign*12, sign*32]),
                              (.4, [0, -sign*14, 0]), (.57, [0, -sign*16, -sign*amp]),
                              (dur, [fp_deg, sign*fy_deg, sign*fr_deg])])
            tracks[f'predator_wing_{side}'] = {'rotation': wkeys}
        if name == 'predator_land':
            # Body pitch pivots around the front. Lift by the actual rear
            # sole drop and let both edges meet the ground before folding.
            pivot = next(b['pivot'] for b in rig['bones'] if b['name']=='body_motion')
            reach = profile[0][2] - pivot[2]
            poses = [(0,tilt),(.16,8),(.32,4),(.48,0),(dur,0)]
            tracks['body_motion']['rotation'] = keys([(t,[a,0,0]) for t,a in poses])
            tracks['world_motion']['position'] = keys([(t,[0,reach*math.sin(math.radians(a)),0]) for t,a in poses])
        if name == 'predator_bite':
            # Part the lips on approach, then close on contact. The
            # widest frame uses the authored face pixels at native size.
            tracks['face_mouth'] = {'scale': {'0': [1, .83, 1], '.2': [1, 1, 1],
                                             '.4': [1, .72, 1], '.8': [1, .9, 1]}}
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
    # Compensate the branch angle at each pendant so gravity wins over
    # the wing roll; let the outer crystals trail the beat slightly.
    for hinge in wing_bones:
        if not hinge['name'].startswith('predator_crystal_'):
            continue
        index = int(hinge['name'][-1])
        for clip in rig['clips'].values():
            parent = clip['tracks'][hinge['parent']]['rotation']
            swing = {}
            for t,(_,_,roll) in parent.items():
                phase = math.tau*float(t)/clip['duration']
                drift = (3+index)*math.sin(phase-.33*index) if len(parent)>1 else 0
                swing[t] = [0,0,round(-roll*.92+drift,4)]
            clip['tracks'][hinge['name']] = {'rotation':swing}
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


def anchor_dance(model, revision, fold_yaw):
    """Turn the resting wing with the back and preserve its flutter (skip if motion_corrections already anchors wings)."""
    dance = copy.deepcopy(revision['clips']['rump_dance'])
    if any(revision['bone_names'][tr['bone']].startswith('predator_wing_') and tr['channel'] == 'position'
           for tr in dance['tracks']):
        return
    slices = [bone for bone in model['bones'] if bone['name'].startswith('soft_head_slice_')]
    slices.sort(key=lambda bone: bone['pivot'][1])
    tracks = {}
    for track in dance['tracks']:
        name = revision['bone_names'][track['bone']]
        tracks.setdefault(name, {})[track['channel']] = {t: v for t,*v in track['keys']}
    for i, bone in enumerate(model['bones']):
        if bone['name'].startswith('predator_wing_'):
            shift = skin_shift(tracks, slices, bone['pivot'])
            dance['tracks'].append(dict(bone=i, channel='position', keys=[[t,*p] for t,p in shift.items()]))
            # The old wing points into the new bob at full sway. Rebase
            # its yaw oscillation on this species' tucked rest angle.
            near = min(slices, key=lambda b: abs(b['pivot'][1] - bone['pivot'][1]))
            turn = tracks[near['name']]['rotation']
            keys = next(tr['keys'] for tr in dance['tracks']
                        if tr['bone'] == i and tr['channel'] == 'rotation')
            yaw = [key[2] for key in keys]
            neutral = (min(yaw) + max(yaw)) / 2
            rest = fold_yaw if bone['pivot'][0] > 0 else -fold_yaw
            for key in keys:
                key[2] = round(rest + turn[key[0]][1] + key[2] - neutral, 6)
    model['behavior_clips']['rump_dance'] = dance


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
    cap_dome_pts = p_pts('predator_cap_crown')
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


def export_draft(ident, shared):
    recipe = variant_recipe(shared, ident)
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

    elements.extend(build_hair(recipe))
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
        'id': ident,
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

    library = read(ASSETS / 'yukkuri_presentation/face_library.json')
    corrections = read(ASSETS / 'yukkuri_presentation/motion_corrections.json')['models']
    anchor_dance(runtime_model, corrections[ident], recipe['wing']['fold_yaw'])
    live_model = read(ASSETS / 'yukkuri' / f'{ident}.json')
    runtime_model['expression_patches'] = remap_patches(runtime_model, library, corrections)
    required = live_model.get('expression_patches', {}) | library['models'][ident]['expression_patches'] | corrections[ident]['expression_patches']
    if runtime_model['expression_patches'].keys() != required.keys():
        raise ValueError('Expression coverage differs from the selected predator')
    # Store four representative textures. The review overlay builds the complete set.
    out_dir = HERE / 'output'
    prefix = '' if ident == 'remilia' else ident+'-'
    tex_dir = out_dir / 'textures' / ('' if ident == 'remilia' else ident)
    tex_dir.mkdir(parents=True, exist_ok=True)

    base_atlas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    base_atlas.paste(shared_neutral.crop((144, 144, 176, 176)), (192, 192))
    for rect in [(1, 49, 2, 50), (111, 111, 112, 112)]:
        base_atlas.paste(shared_neutral.crop(rect), rect[:2])
    paint_pixel_swatches(base_atlas, recipe['palette'])
    for i,rgb in enumerate(recipe['wing'].get('crystals', [])):
        for tone, shade in enumerate((.66,.89,1,1.36)):
            color = tuple(min(255,round(c*shade + (55 if tone==3 else 0))) for c in rgb)
            u = 128 + 16*i + 4*tone
            base_atlas.paste(color+(255,), (u,48,u+4,64))

    tex_hashes = {}
    for expr in ('neutral', 'open_smile', 'angry', 'biting'):
        atlas = compose_face_atlas(base_atlas, expr, recipe, face_boxes)
        tpath = tex_dir / f'{expr}.png'
        atlas.save(tpath)
        tex_hashes[expr] = sha(tpath)

    uid = lambda key: str(uuid.uuid5(uuid.NAMESPACE_URL, f'mcyukkuri/drafts/predator-redesign/{ident}/' + key))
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
        'name': ident+'.png',
        'path': (tex_dir / 'neutral.png').relative_to(out_dir).as_posix(),
        'source': 'data:image/png;base64,' + base64.b64encode(png_bytes).decode('ascii'),
        'width': 256, 'height': 256, 'uv_width': 256, 'uv_height': 256,
    }]
    save_json(out_dir / f'{ident}.bbmodel', bb)
    save_json(out_dir / (prefix+'animation-rig.json'), rig)
    save_json(out_dir / f'{ident}.json', runtime_model)

    audit = audit_geometry(runtime_model, recipe)
    manifest = {
        'status': recipe['status'],
        'scope': f'adult {ident} draft only (no assembled or runtime changes)',
        'audit': audit,
        'textures': tex_hashes,
        'expression_patches': len(runtime_model['expression_patches']),
        'face_boxes': face_boxes,
    }
    save_json(out_dir / (prefix+'manifest.json'), manifest, pretty=True)
    print(ident, json.dumps(audit, indent=2))


if __name__ == '__main__':
    config = read(HERE / 'recipe.json')
    for species in config['variants']:
        export_draft(species, config)
