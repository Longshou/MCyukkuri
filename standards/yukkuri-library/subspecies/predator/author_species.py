"""Author both predator species from the local expression/rig library.

The old predator_remilia draft stays available as a historical design source.
This entry owns remilia/flandre geometry, palette, numeric clips and BBModel.
"""
from pathlib import Path
import base64
import copy
import hashlib
import io
import json
import math
import sys
import uuid
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
sys.path[:0] = [str(HERE), str(LIB / 'ecology/house-yukkuri'), str(LIB), str(LIB / 'tools')]
import face_palette as fp
from mesh_geometry import vertices
from species_geometry import body, ring_surface, uv_ring_surface, ellipse, tube, prism, crystal


def read(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def save(path, data, pretty=False):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2 if pretty else None,
                               separators=None if pretty else (',', ':'), allow_nan=False), encoding='utf-8',
                    newline='\n')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


# The rump mark and scalp hair follow the bending body like Marisa's (hair-contact body_follow); no clip poses these bones.
BODY_FOLLOW_BONES=('hair','bangs','rear_hair')


def weights_for(element, group, names, geometry):
    result=[]
    for i in range(0,len(geometry),8):
        if element['name'] in ('predator_body_surface','rounded_rump_mark','face_mouth') or group in BODY_FOLLOW_BONES:
            q=min(31,max(0,geometry[i+1]/9.328*32-.5));lo=int(q);hi=min(31,lo+1)
            result.append([names[f'soft_head_slice_{lo}_bend'],names[f'soft_head_slice_{hi}_bend'],round(q-lo,7)])
        else:result.append([names[group],names[group],0])
    return result


SIDE_HAIR_UV = (0, 160, 64, 224)


def paint_side_hair(atlas, spec):
    """Paint a continuous 64x64 cel-shaded strand tile in the species' hair palette.

    Horizontal axis u runs front-edge (left) to rear-edge (right); vertical axis v runs
    crown root (top) to curled tip (bottom). A narrow left margin holds hair_shadow for
    the inner underside of the curtain. Quantized to crisp tonal steps to match the flat
    cel-shaded style of the bangs, crown and rear locks.
    """
    u0, v0, u1, v1 = SIDE_HAIR_UV
    w, h = u1 - u0, v1 - v0
    base = spec['hair']
    light = spec['hair_light']
    shadow = spec['hair_shadow']

    def mix(c0, c1, t):
        return tuple(round(a + (b - a) * t) for a, b in zip(c0, c1)) + (255,)

    c_deep = mix(shadow, base, 0.12)
    c_shad = mix(shadow, base, 0.56)
    c_line = mix(shadow, base, 0.76)
    c_base = (*base, 255)
    c_mid_hi = mix(base, light, 0.44)
    c_hi = (*light, 255)

    tile = Image.new('RGBA', (w, h), c_base)
    px = tile.load()

    # Inner underside swatch strip on columns 0..3.
    for y in range(h):
        for x in range(4):
            px[x, y] = c_deep if y < h * 2 // 3 else c_shad

    # Outer curtain surface on columns 4..63: one continuous silky sheet with gentle cel-shaded sheen.
    for y in range(h):
        v = y / max(1, h - 1)
        for x in range(4, w):
            u = (x - 4) / max(1, w - 5)
            # Gentle fine-strand modulation (subtle sheen streaks, never heavy vertical bars).
            strand = math.sin(u * math.tau * 4.0 + 0.4)
            # Continuous anime hair-halo band curving gently across the upper-mid cheek.
            halo_center = 0.28 + 0.03 * math.sin(u * math.tau * 1.5 + 0.2)
            in_halo = abs(v - halo_center) < (0.068 if u < 0.72 else 0.048)

            if v < 0.08 or (u > 0.85 and v < 0.78):
                col = c_shad
            elif in_halo and strand > -0.55:
                col = c_hi
            elif u < 0.18 and 0.10 <= v <= 0.84:
                col = c_hi if in_halo else c_mid_hi
            elif 0.14 <= v <= 0.86 and strand > 0.68 and u < 0.76:
                col = c_mid_hi
            elif 0.20 <= v <= 0.84 and strand < -0.88:
                col = c_line
            elif v > 0.88:
                col = c_shad if u > 0.50 else c_line
            else:
                col = c_base
            px[x, y] = col
    atlas.paste(tile, (u0, v0))


def cute_fangs(atlas, mouth, config, expression):
    """Author clear ivory canines on every predator mouth expression (open cavities, clenched teeth, and closed lines)."""
    u, v, U, V = map(int, mouth['faces']['north']['uv'])
    a, b, A, B = config['uv']
    patch = atlas.crop((u, v, U, V)).resize((A - a, B - b), Image.Resampling.NEAREST)
    pw, ph = patch.size
    px = patch.load()
    opaque_colors = {px[x, y][:3] for y in range(ph) for x in range(pw) if px[x, y][3] > 128}
    if not opaque_colors:
        atlas.paste(patch, (a, b))
        return

    outline_col = tuple(config['outline'])
    fill_col = tuple(config['color'])
    shadow_col = tuple(config['shadow'])

    def draw_canine(fdraw, cx, y0, half, h):
        tip = (cx, y0 + h)
        fdraw.polygon([(cx - half, y0), (cx + half, y0), tip],
                      fill=fill_col, outline=outline_col, width=1)
        if half >= 3 and h >= 7:
            fdraw.polygon([(cx - half + 1, y0 + 1), (cx - half + 2, y0 + 1), (cx, y0 + h - 2)],
                          fill=shadow_col)
        fdraw.point(tip, fill=fill_col)

    has_white_teeth = any(c[0] > 215 and c[1] > 215 and c[2] > 215 for c in opaque_colors)
    custom_open = expression == 'biting'

    # 1. Open mouth with dark/pink interior cavity: clip canines cleanly inside the cavity when deep enough.
    if custom_open or (len(opaque_colors) >= 2 and not has_white_teeth):
        interior = [[False] * pw for _ in range(ph)]
        if custom_open:
            for y in range(ph):
                for x in range(pw):
                    if px[x, y][3] > 128:
                        interior[y][x] = True
            inset = [[False] * pw for _ in range(ph)]
            for y in range(1, ph - 1):
                for x in range(1, pw - 1):
                    if interior[y][x] and interior[y - 1][x] and interior[y + 1][x] and interior[y][x - 1] and interior[y][x + 1]:
                        inset[y][x] = True
            interior = inset
        else:
            outline_rgb = min(opaque_colors, key=lambda c: c[0] + c[1] + c[2])
            for y in range(ph):
                for x in range(pw):
                    if px[x, y][3] > 128 and px[x, y][:3] != outline_rgb:
                        interior[y][x] = True

        row_spans = {}
        for y in range(ph):
            xs = [x for x in range(pw) if interior[y][x]]
            if xs:
                row_spans[y] = (xs[0], xs[-1])
        if row_spans:
            iy0, iy1 = min(row_spans), max(row_spans)
            ih = iy1 - iy0 + 1
            col_depth = [sum(1 for y in range(iy0, iy1 + 1) if interior[y][x]) for x in range(pw)]
            min_depth = max(10, ih // 2)
            deep_xs = [x for x in range(pw) if col_depth[x] >= min_depth]
            if len(deep_xs) >= 12 and ih >= 12:
                span_x0, span_x1 = deep_xs[0], deep_xs[-1]
                span_w = span_x1 - span_x0 + 1
                if span_w >= 14:
                    w = max(6, min(config['width'], round(span_w * 0.26)))
                    if w % 2 == 1:
                        w -= 1
                    half = w // 2
                    target_h = max(8, min(config['length'], round(ih * 0.44)))
                    fang_layer = Image.new('RGBA', (pw, ph), (0, 0, 0, 0))
                    fdraw = ImageDraw.Draw(fang_layer)
                    drew_any = False
                    for q in config['positions']:
                        cx = round(span_x0 + (span_x1 - span_x0) * q)
                        cx = max(span_x0 + half, min(span_x1 - half, cx))
                        valid_top = [y for y in range(iy0, iy1 + 1)
                                     if all(0 <= xx < pw and interior[y][xx] for xx in range(cx - half, cx + half + 1))]
                        if not valid_top:
                            continue
                        y0 = valid_top[0]
                        col_bot = max((y for y in range(y0, iy1 + 1) if interior[y][cx]), default=y0)
                        avail_h = col_bot - y0 - 1
                        if avail_h < 7:
                            continue
                        draw_canine(fdraw, cx, y0, half, min(target_h, avail_h))
                        drew_any = True
                    if drew_any:
                        fpx = fang_layer.load()
                        for y in range(ph):
                            for x in range(pw):
                                if fpx[x, y][3] > 0 and interior[y][x]:
                                    px[x, y] = fpx[x, y]
                        atlas.paste(patch, (a, b))
                        return

    # 2. Closed-line mouths, shallow open mouths (e.g. neutral, side_teary), and clenched white teeth:
    #    author a crisp outlined pair of cute peeking vampire canines anchored to the lip stroke.
    col_tops = {}
    col_bots = {}
    row_counts = {}
    for y in range(ph):
        cnt = 0
        for x in range(pw):
            if px[x, y][3] > 128:
                cnt += 1
                if x not in col_tops:
                    col_tops[x] = y
                col_bots[x] = y
        if cnt:
            row_counts[y] = cnt
    if not col_tops:
        atlas.paste(patch, (a, b))
        return
    # Horizontal lip row: the densest opaque row anchors single-color mouths with tall cheek folds (cheek_skew, puff).
    lip_row = max(row_counts, key=lambda y: (row_counts[y], -y))
    # Restrict horizontal span to columns that actually belong to the lip (exclude distant tall cheek creases >28px tall).
    lip_xs = [x for x in sorted(col_tops) if (col_bots[x] - col_tops[x] <= 28 or abs(col_tops[x] - lip_row) <= 12)]
    if len(lip_xs) < 16:
        lip_xs = sorted(col_tops)
    sx0, sx1 = lip_xs[0], lip_xs[-1]
    span_w = sx1 - sx0 + 1
    w = 8 if span_w < 44 else 10
    half = w // 2
    h = 10 if span_w < 44 else 12
    positions = (0.25, 0.75) if span_w >= 44 else (0.24, 0.76)
    fdraw = ImageDraw.Draw(patch)
    for q in positions:
        cx = round(sx0 + (sx1 - sx0) * q)
        cx = max(sx0 + half, min(sx1 - half, cx))
        near = [x for x in range(max(sx0, cx - half), min(sx1, cx + half) + 1) if x in col_tops]
        if not near:
            continue
        if has_white_teeth:
            # Anchor at the upper rim of clenched white teeth so canines overlap and peek slightly past the lower lip.
            y0 = min(col_tops[x] for x in near) + 3
            fh = min(ph - 2 - y0, max(h, (max(col_bots[x] for x in near) - y0) + 2))
        elif len(opaque_colors) >= 2:
            # Shallow open mouth (e.g. neutral, side_teary): start just below the upper lip stroke.
            y0 = min(col_tops[x] for x in near) + 4
            fh = min(ph - 2 - y0, h)
        else:
            # Closed single-color line: use the local lip stroke near lip_row (ignoring tall vertical cheek lines).
            local_ys = [y for x in near for y in range(max(0, lip_row - 12), min(ph, lip_row + 14)) if px[x, y][3] > 128]
            if local_ys:
                y0 = max(local_ys) - 3
            else:
                y0 = round(sum(col_bots[x] for x in near) / len(near)) - 3
            fh = min(ph - 2 - y0, h)
        if y0 < 0 or fh < 6:
            continue
        draw_canine(fdraw, cx, y0, half, fh)
    atlas.paste(patch, (a, b))


def apply_fangs(atlas, ident):
    """Apply predator cute_fangs directly onto a rendered mouth box (used by derived/faces.py)."""
    config = read(HERE / 'species.json')
    if ident not in config['variants']:
        return atlas
    styled = atlas.copy().convert('RGBA')
    mouth_slot = {'faces': {'north': {'uv': list(config['fangs']['uv'])}}}
    cute_fangs(styled, mouth_slot, config['fangs'], '')
    return styled


def recolor_eyes(atlas, eye_boxes, eye_rgb):
    """Retain approved eye shapes/highlights; only recolor the species' iris pixels."""
    for a, b, c, d in eye_boxes:
        for y in range(b, d):
            for x in range(a, c):
                r, g, bl, alpha = atlas.getpixel((x, y))
                if alpha and r > 65 and r < 210 and r > g * 1.1 and g > bl * 1.1:
                    ratio = r / 150
                    atlas.putpixel((x, y), tuple(min(255, round(v * ratio)) for v in eye_rgb) + (alpha,))


def style_for(ident):
    """Return a repaint(atlas) hook for character_appearance.apply_style so composed standard faces
    (open_smile, sparkle, open_drool, etc.) receive the predator's crimson iris and cute_fangs."""
    config = read(HERE / 'species.json')
    spec = config['variants'][ident]
    bb = read(LIB / 'body-standard/inputs/marisa/marisa.bbmodel')
    eye_boxes = [tuple(map(int, e['faces']['north']['uv'])) for e in bb['elements']
                 if e['name'] in ('face_eye_left', 'face_eye_right')]
    mouth_slot = {'faces': {'north': {'uv': list(config['fangs']['uv'])}}}

    def repaint(atlas):
        styled = atlas.copy().convert('RGBA')
        recolor_eyes(styled, eye_boxes, spec['eye'])
        cute_fangs(styled, mouth_slot, config['fangs'], '')
        return fp.recolor_brows(styled, ident)

    return repaint


def fitted_mouth(shared, source_uv, fang_uv):
    # The rounded standard already follows this chin between the shared body rows.
    mouth=copy.deepcopy(next(e for e in shared['elements'] if e['name']=='face_mouth'))
    u0,v0,u1,v1=source_uv
    a,b,A,B=fang_uv
    for face in mouth['faces'].values():
        for uv in face['uv'].values():
            u,v=uv
            uv[:]=[a+(u-u0)*(A-a)/(u1-u0),b+(v-v0)*(B-b)/(v1-v0)]
    return mouth


def palette(spec):
    colors = {'skin': [244,219,174], 'hair': spec['hair'], 'hair_light': spec['hair_light'],
              'hair_shadow': spec['hair_shadow'], 'cap': spec['cap'], 'cap_light': spec['cap_light'],
              'ribbon': spec['ribbon'], 'ribbon_light': [218,74,98], 'wing': [63,42,71],
              'wing_light': [93,61,101], 'wing_bone': [121,86,121], 'wing_frame': [72,37,67],
              'crystal_red': [233,102,117], 'crystal_gold': [250,211,102],
              'crystal_green': [127,205,159], 'crystal_blue': [116,183,229]}
    coords={k:[132+(i%8)*8,132+(i//8)*8] for i,k in enumerate(colors)}
    return colors, coords


def cap(config, uv, ident):
    c=config['cap']; rx=c['radius_x'];rz=c['radius_z'];z=c['center_z'];y=c['base_y'];n=48
    out=[]
    out.append(ring_surface('predator_cap_ruffle',[
        ellipse(rx-.12,rz-.12,y-.12,n,cz=z,wave=.23),
        ellipse(rx+.38,rz+.38,y+.08,n,cz=z,wave=.32),
        ellipse(rx,rz,y+.35,n,cz=z,wave=.23)],n,uv['cap_light'],'hat'))
    rings=[ellipse(rx*s,rz*s,y+h,n,cz=z) for h,s in [(0.1,.91),(.55,.94),(1.45,.83),(2.1,.59),(2.35,.18)]]
    out.append(ring_surface('predator_cap_crown',rings,n,uv['cap'],'hat'))
    out.append(ring_surface('predator_cap_band',[ellipse(rx*.925,rz*.925,y+.37,n,cz=z),
        ellipse(rx*.913,rz*.913,y+.77,n,cz=z)],n,uv['ribbon'],'hat'))
    # Back bow on Remilia. Flandre's offset side bow follows the seen cover reference.
    bx,bz=(-4.1,-5.25) if ident=='flandre' else (0,5.75)
    for side in (-1,1):
        poly=[[bx,y+.95,bz],[bx+side*2.4,y+2.0,bz+.18],
              [bx+side*2.65,y+.25,bz+.18],[bx+side*.75,y+.4,bz]]
        out.append(prism(f'predator_cap_bow_{side}',poly,.5,uv['ribbon'],'hat'))
        out.append(prism(f'predator_cap_tail_{side}',[[bx+side*.3,y+.55,bz+.12],
            [bx+side*1.25,y+.5,bz+.12],[bx+side*1.75,y-1.05,bz+.35],
            [bx+side*.75,y-.7,bz+.35]],.24,uv['ribbon'],'hat'))
    out.append(tube('predator_cap_knot',[bx,y+.45,bz+.20],[bx,y+1.2,bz+.20],.52,uv['ribbon_light'],'hat'))
    return out


def hair(config, uv, ident):
    out=[]
    out.append(ring_surface('predator_hair_crown',[
        ellipse(6.45,5.28,7.7,32,cz=.30),ellipse(6.05,4.95,8.9,32,cz=.30),
        ellipse(4.4,3.7,9.65,32,cz=.30),ellipse(1.2,1.1,9.85,32,cz=.30)],32,uv['hair'],'hair'))
    profile = config['body_profile']

    def body_radii(y):
        if y <= profile[0][0]:
            return profile[0][1], profile[0][2], profile[0][3]
        for a, b in zip(profile, profile[1:]):
            if a[0] <= y <= b[0]:
                t = (y - a[0]) / max(1e-6, b[0] - a[0])
                return (a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t, a[3] + (b[3] - a[3]) * t)
        return profile[-1][1], profile[-1][2], profile[-1][3]

    def surface_ray_radius(y, phi):
        """Exact radial distance from (0, 0) along direction (sin(phi), -cos(phi)) to the outer head/crown surface."""
        rx, rzb, rzf = body_radii(y)
        dx, dz = math.sin(phi), -math.cos(phi)
        # Positive/negative 12-station body ring (exact vertices from species_geometry.body()).
        pts = [
            (rx, 0.0), (0.94 * rx, 0.60 * rzb), (0.70 * rx, 0.91 * rzb), (0.35 * rx, rzb),
            (-0.35 * rx, rzb), (-0.70 * rx, 0.91 * rzb), (-0.94 * rx, 0.60 * rzb), (-rx, 0.0),
            (-0.95 * rx, -0.68 * rzf), (-0.85 * rx, -rzf), (0.85 * rx, -rzf), (0.95 * rx, -0.68 * rzf),
        ]
        r_body = 0.0
        for (ax, az), (bx, bz) in zip(pts, pts[1:] + pts[:1]):
            ex, ez = bx - ax, bz - az
            det = dx * (-ez) - dz * (-ex)
            if abs(det) < 1e-9:
                continue
            t = (ax * (-ez) - az * (-ex)) / det
            u = (dx * az - dz * ax) / det
            if t > 0.0 and -1e-6 <= u <= 1.0 + 1e-6:
                r_body = max(r_body, t)
        r_crown = 0.0
        if 7.65 <= y <= 9.65:
            if y <= 8.9:
                f = (y - 7.7) / 1.2
                rx_c = 6.45 + (6.05 - 6.45) * f
                rz_c = 5.28 + (4.95 - 5.28) * f
            else:
                f = (y - 8.9) / 0.75
                rx_c = 6.05 + (4.40 - 6.05) * f
                rz_c = 4.95 + (3.70 - 4.95) * f
            # Solve (t*dx / rx_c)^2 + ((t*dz - 0.30) / rz_c)^2 = 1 for positive t.
            a_q = (dx / rx_c) ** 2 + (dz / rz_c) ** 2
            b_q = -2.0 * 0.30 * dz / (rz_c ** 2)
            c_q = (0.30 / rz_c) ** 2 - 1.0
            disc = b_q * b_q - 4.0 * a_q * c_q
            if disc >= 0.0:
                r_crown = (-b_q + math.sqrt(disc)) / (2.0 * a_q)
        return max(r_body, r_crown)

    def bang_point(phi, y, radial_offset):
        r = surface_ray_radius(y, phi) + radial_offset
        return [round(r * math.sin(phi), 4), round(y, 4), round(-r * math.cos(phi), 4)]

    # Sculpted curved bangs wrapped smoothly onto the forehead and temple contour (4 vertical rings, 6 verts/ring)
    # so outer bangs hug the rounded temples right into predator_side_lock with zero overhang and zero skin clipping.
    # (center_phi_deg, width_deg, tip_y)
    bang_specs = [
        (-54.0, 18.0, 5.80), (-36.0, 19.0, 6.95), (-18.0, 20.0, 6.45),
        (1.0, 21.0, 5.95), (20.0, 19.0, 6.70), (37.5, 19.0, 7.05), (54.0, 18.0, 5.85),
    ]
    for i, (ang_deg, wid_deg, tip_y) in enumerate(bang_specs):
        mid_y = max(tip_y + 0.65, (8.00 + tip_y) * 0.5)
        rows_cfg = [
            (8.95, 0.50, 0.00, 0.38, 0.04),
            (8.00, 0.47, 0.00, 0.44, 0.08),
            (mid_y, 0.38, -0.3, 0.44, 0.08),
            (tip_y, 0.06, -0.8, 0.34, 0.14),
        ]
        rings = []
        for vy, w_mul, drift_deg, r_out, r_in in rows_cfg:
            hw = math.radians(wid_deg * w_mul)
            cphi = math.radians(ang_deg + drift_deg)
            # 3 outer stations left->right + 3 inner stations right->left form one clean closed lofted lock.
            ring = [
                bang_point(cphi - hw, vy, r_out - 0.06),
                bang_point(cphi, vy, r_out),
                bang_point(cphi + hw, vy, r_out - 0.06),
                bang_point(cphi + hw * 0.85, vy, r_in),
                bang_point(cphi, vy, r_in),
                bang_point(cphi - hw * 0.85, vy, r_in),
            ]
            rings.append(ring)
        out.append(ring_surface(f'predator_bang_{i}', rings, 6, uv['hair_light' if i % 3 == 1 else 'hair'], 'bangs'))
    # One continuous sculpted side-hair curtain per side (bound to hair so it deforms smoothly with soft_head_slice_*
    # body_follow instead of being kicked outward like wings on hand_left / hand_right during locomotion).

    def body_surface_x(y, z):
        """Exact positive-X cheek surface from species_geometry.body() so side hair never clips the temple."""
        rx, rzb, rzf = body_radii(y)
        # Positive-X half of the 12-station body ring (front -> side -> rear):
        stations = [(-rzf, 0.85 * rx), (-0.68 * rzf, 0.95 * rx), (0.0, rx),
                    (0.60 * rzb, 0.94 * rx), (0.91 * rzb, 0.70 * rx), (rzb, 0.35 * rx)]
        if z <= stations[0][0]:
            return stations[0][1]
        for (za, xa), (zb, xb) in zip(stations, stations[1:]):
            if za <= z <= zb:
                t = (z - za) / max(1e-6, zb - za)
                return xa + (xb - xa) * t
        return stations[-1][1]

    u0, v0, u1, v1 = SIDE_HAIR_UV
    # Outer surface uses columns [u0+5.5 .. u1-1.5]; inner underside uses the shadowed strip [u0+1.5 .. u0+2.5].
    outer_u0, outer_u1 = u0 + 5.5, u1 - 1.5
    inner_u = u0 + 2.0
    uv_top, uv_bot = v0 + 1.5, v1 - 1.5
    # (base_y, z_front, z_back, out_clear, thick, rear_lift, curl_in)
    # Front edge tucks cleanly behind the outer bang (z ~ -4.55) at the temple with positive clearance
    # outside the real cheek polygon, then tapers and curls softly inward at the lower tip.
    rows = [
        (8.45, -4.55, 4.10, 0.45, 0.82, 0.00, 0.00),
        (7.00, -4.55, 4.25, 0.56, 0.82, 0.00, 0.00),
        (5.30, -4.25, 4.25, 0.66, 0.78, 0.06, 0.00),
        (3.60, -3.80, 4.00, 0.38, 0.58, 0.28, 0.08),
        (2.45, -3.20, 3.45, 0.22, 0.34, 0.56, 0.22),
        (1.85, -2.55, 2.75, 0.08, 0.15, 0.78, 0.34),
    ]
    outer_n = 9   # 9 stations front -> back along the outer cheek curve
    inner_n = 7   # 7 stations back -> front along the inner cheek surface
    seg_count = outer_n + inner_n
    for side in (-1, 1):
        rings, ring_uvs = [], []
        for row_idx, (by, zf, zb, clear, thick, rear_lift, curl_in) in enumerate(rows):
            v_frac = row_idx / (len(rows) - 1)
            vt = uv_top + (uv_bot - uv_top) * v_frac
            ring, ruv = [], []
            for k in range(outer_n):
                s = k / (outer_n - 1)
                z = zf + (zb - zf) * s
                # Gently raise the hemline toward the back so it flows smoothly into the rear hair.
                yy = by + rear_lift * (s ** 1.4)
                cheek_x = body_surface_x(yy, z)
                edge_taper = math.sin(math.pi * s) ** 0.5
                x_out = cheek_x + clear * (0.55 + 0.45 * edge_taper) - curl_in * (0.25 + 0.55 * (1.0 - s) * 0.5)
                x_out = max(cheek_x + 0.08, x_out)
                ring.append([side * x_out, yy, z])
                ruv.append([outer_u0 + (outer_u1 - outer_u0) * s, vt])
            for k in range(inner_n):
                # Return back -> front along the inner surface tucked close to the cheek.
                s = (inner_n - k) / (inner_n + 1)
                z = zf + (zb - zf) * s
                yy = by + rear_lift * (s ** 1.4)
                cheek_x = body_surface_x(yy, z)
                edge_taper = math.sin(math.pi * s) ** 0.5
                x_out = cheek_x + clear * (0.55 + 0.45 * edge_taper) - curl_in * (0.25 + 0.55 * (1.0 - s) * 0.5)
                x_out = max(cheek_x + 0.08, x_out)
                x_in = x_out - thick * (0.55 + 0.45 * edge_taper)
                ring.append([side * x_in, yy, z])
                ruv.append([inner_u, vt])
            rings.append(ring)
            ring_uvs.append(ruv)
        out.append(uv_ring_surface(f'predator_side_lock_{side}', rings, ring_uvs, seg_count, 'hair'))
    # Continuous rear underlayer closes the gaps between individually animated locks.
    rear=[]
    for yy,rx,rz in [(8.4,6.3,5.4),(5.7,6.45,6.05),(3.0,5.65,5.75)]:
        rear.append([[x*rx,yy,.2+z*rz] for x,z in [(1,0),(.94,.60),(.70,.91),(.35,1),(-.35,1),(-.70,.91),(-.94,.60),(-1,0)]])
    out.append(ring_surface('predator_rear_underlayer',rear,8,uv['hair'],'rear_hair'))
    for i in range(7):
        x=(i-3)*1.75;z=5.5-.04*x*x
        rings=[ellipse(1.12,.64,8.2,8,cx=x,cz=z-.55),ellipse(1.1,.64,5.7,8,cx=x,cz=z),
               ellipse(.8,.45,3.5+(i%2)*.25,8,cx=x,cz=z+.18),ellipse(.25,.17,2.55+(i%2)*.5,8,cx=x+.18,cz=z-.05)]
        out.append(ring_surface(f'predator_rear_lock_{i}',rings,8,uv['hair_light' if i%3==1 else 'hair'],'rear_hair'))
    if ident=='flandre':
        rings=[ellipse(.85,.95,7.8,10,cx=-6.6,cz=1.5),ellipse(1.1,1.0,6.0,10,cx=-7.2,cz=1.8),
               ellipse(1.15,.85,3.8,10,cx=-7.55,cz=1.6),ellipse(.65,.55,1.7,10,cx=-7.6,cz=1.2),
               ellipse(.18,.2,.9,10,cx=-6.9,cz=.8)]
        out.append(ring_surface('predator_ponytail',rings,10,uv['hair_light'],'hair'))
        out.append(tube('predator_ponytail_tie',[-6.78,7.5,.80],[-6.78,7.5,2.20],.4,uv['ribbon'],'hair'))
    return out


def wings(config, spec, uv):
    root=config['wing']['root'];out=[];bones=[]
    for side,sign in [('left',-1),('right',1)]:
        bone='predator_wing_'+side
        pivot=[sign*root[0],root[1],root[2]]
        bones.append(dict(name=bone,parent='features_squash',pivot=pivot))
        def point(x,y,z=0):return [sign*(root[0]+x),root[1]+y,root[2]+z+x*.14]
        if spec['wing_type']=='bat':
            outline=[(0,0),(.9,1.25),(2.25,2.0),(4,1.5),(5.7,.65),(7,-1.25),
                     (5.8,-.75),(5.15,-1.12),(4.6,-2.5),(3.7,-1.65),(2.95,-1.65),
                     (2.25,-2.5),(1.45,-1.6),(.2,-1.1)]
            out.append(prism('predator_membrane_'+side,[point(x,y) for x,y in outline],.14,uv['wing'],bone))
            ridge=[(0,0),(.9,1.25),(2.25,2.0),(4,1.5),(5.7,.65),(7,-1.25)]
            for i,(a,b) in enumerate(zip(ridge,ridge[1:])):
                out.append(tube(f'predator_wing_ridge_{side}_{i}',point(*a,-.02),point(*b,-.02),.17,uv['wing_bone'],bone,taper=.10))
            for i,end in enumerate([(7,-1.25),(4.6,-2.5),(2.25,-2.5),(.2,-1.1)]):
                out.append(tube(f'predator_wing_finger_{side}_{i}',point(1.2,.9,-.10),point(*end,-.08),.13,uv['wing_light'],bone,taper=.055))
        else:
            ridge=[(0,0),(2.0,1.45),(4.7,.6),(7.15,-.25)]
            for i,(a,b) in enumerate(zip(ridge,ridge[1:])):
                out.append(tube(f'predator_wing_frame_{side}_{i}',point(*a),point(*b),.19,uv['wing_frame'],bone,taper=.10))
            for i,(x,y,color) in enumerate([(1.75,.65,'red'),(3.5,.55,'gold'),(5.15,-.08,'green'),(6.8,-.58,'blue')]):
                attach=point(x,y)
                crystal_bone=f'predator_crystal_{side}_{i}'
                bones.append(dict(name=crystal_bone,parent=bone,pivot=attach))
                out.append(tube(f'predator_crystal_link_{side}_{i}',attach,[attach[0],attach[1]-.5,attach[2]],.055,uv['wing_frame'],crystal_bone))
                out.append(crystal(f'predator_crystal_{side}_{i}',attach[0],attach[1]-1.3,attach[2],uv['crystal_'+color],crystal_bone))
    return out,bones


def skin_shift(tracks, slice_bones, point):
    """Per key, how far the head slices around this height carry a skin point (bone pose: translate by
    pivot+position, rotate Z·Y·X, translate back), blended between the two nearest slices."""
    heights=[b['pivot'][1] for b in slice_bones]
    k=max(0,min(len(heights)-2,sum(1 for h in heights if h<=point[1])-1))
    share=max(0,min(1,(point[1]-heights[k])/(heights[k+1]-heights[k])))
    def moved(bone,t):
        channels=tracks[bone['name']];p=bone['pivot']
        rx,ry,rz=(math.radians(a) for a in channels.get('rotation',{}).get(t,[0,0,0]))
        offset=channels.get('position',{}).get(t,[0,0,0])
        v=[point[i]-p[i] for i in range(3)]
        v=[v[0],v[1]*math.cos(rx)-v[2]*math.sin(rx),v[1]*math.sin(rx)+v[2]*math.cos(rx)]
        v=[v[0]*math.cos(ry)+v[2]*math.sin(ry),v[1],-v[0]*math.sin(ry)+v[2]*math.cos(ry)]
        v=[v[0]*math.cos(rz)-v[1]*math.sin(rz),v[0]*math.sin(rz)+v[1]*math.cos(rz),v[2]]
        return [v[i]+p[i]+offset[i]-point[i] for i in range(3)]
    low,high=slice_bones[k],slice_bones[k+1]
    times=sorted({t for b in (low,high) for c in tracks[b['name']].values() for t in c},key=float)
    return {t:[round(a+(b-a)*share,7) for a,b in zip(moved(low,t),moved(high,t))] for t in times}


def rig_for(original, config, added_bones):
    rig=copy.deepcopy(original)
    # Marisa's single-braid chain is hers alone; inherited, the braid pose and compilers would bend predator side locks.
    removed={b['name']:b['parent'] for b in rig['bones'] if b['name'].startswith('hand_right_braid_')}
    rig['bones']=[b for b in rig['bones'] if b['name'] not in removed]
    for b in rig['bones']:
        while b['parent'] in removed:b['parent']=removed[b['parent']]
    for clip in rig['clips'].values():
        for name in removed:clip['tracks'].pop(name,None)
    # The predator and current rounded standard use the same body profile.
    # Reuse its complete locomotion/anatomy rig without the old cuboid rescaling.
    for clip in rig['clips'].values():
        for name,channels in clip['tracks'].items():
            for key,v in channels.get('position',{}).items():
                if name=='world_motion': channels['position'][key]=[0,v[1],0]
            if name=='world_motion':channels.pop('rotation',None)
    # The face rides its skin anchors (Marisa's face is skinned to the slices instead). Each anchor shares a head
    # slice's pivot, so a clip that bends the slices without posing the anchors (the walk) moves it identically;
    # held still, the swaying skin covered one eye.
    slices={tuple(b['pivot']):b['name'] for b in rig['bones'] if b['name'].startswith('soft_head_slice_')}
    anchors={b['name']:slices[tuple(b['pivot'])] for b in rig['bones']
             if b['name'].endswith('_skin_anchor') and tuple(b['pivot']) in slices}
    for clip in rig['clips'].values():
        for anchor,slice_bone in anchors.items():
            if anchor not in clip['tracks'] and slice_bone in clip['tracks']:
                clip['tracks'][anchor]=copy.deepcopy(clip['tracks'][slice_bone])
    rig['bones'].extend(added_bones)
    # Resting wings stay tucked. One hinge carries each complete membrane, so it cannot tear between fingers.
    for clip in rig['clips'].values():
        for side,sign in [('left',-1),('right',1)]:
            clip['tracks']['predator_wing_'+side]={'rotation':{'0':[0,sign*config['wing']['fold_yaw'],-sign*config['wing']['fold_roll']]}}
    # The walk sways the head slices without the features frame; each wing root rides the back skin at its height.
    slice_bones=sorted((b for b in rig['bones'] if b['name'].startswith('soft_head_slice_')),key=lambda b:b['pivot'][1])
    for clip in rig['clips'].values():
        if 'features_lift' in clip['tracks'] or slice_bones[0]['name'] not in clip['tracks']:continue
        for b in added_bones:
            if b['parent']=='features_squash':
                clip['tracks'][b['name']]['position']=skin_shift(clip['tracks'],slice_bones,b['pivot'])
    # A lean past the 12 degree body budget is declared with the clip: the gate and PoseChecks read both keys.
    tilt_budgets={'predator_dive':(20,'The airborne dive pitches the whole body nose-down at the prey below the perch.'),
                  'predator_bite':(16,'The lunge drives the whole body forward into the bite at the prey.')}
    for name,duration,amp,tilt,loop in [('predator_fly',.6,28,-6,True),('predator_dive',.6,13,-18,True),
                                         ('predator_land',.8,36,10,False),('predator_bite',.8,9,-14,False)]:
        tracks={'body_motion':{'rotation':{'0':[tilt,0,0]}},'world_motion':{'position':{'0':[0,0,0]}}}
        for side,sign in [('left',-1),('right',1)]:
            keys={str(round(i*duration/8,5)):[0,sign*(12 if name!='predator_bite' else 30),
                 sign*amp*math.sin(i*math.tau/8)] for i in range(9)}
            if name=='predator_land':keys[str(duration)]=[0,sign*config['wing']['fold_yaw'],-sign*config['wing']['fold_roll']]
            tracks['predator_wing_'+side]={'rotation':keys}
        if name=='predator_bite':
            tracks['face_mouth']={'scale':{'0':[1,1,1],'.2':[1.15,1.25,1],'.4':[1,.9,1],'.8':[1,1,1]}}
        for b in added_bones:
            if 'crystal' in b['name']:
                tracks[b['name']]={'rotation':{'0':[0,0,-8],str(duration/2):[0,0,8],str(duration):[0,0,-8]}}
        rig['clips'][name]=dict(duration=duration,loop=loop,tracks=tracks)
        if name in tilt_budgets:
            budget,why=tilt_budgets[name];rig['clips'][name]['parameters']={'tilt_max':budget,'tilt_why':why}
    rig['clips'].update(perch_flap(config,added_bones))
    rig['clips'].update(tease_moves(config,added_bones))
    root_pivot=next(b['pivot'] for b in rig['bones'] if b['name']=='root')
    rig['clips'].update(mantle_moves(config,added_bones,root_pivot))
    return rig


def perch_flap(config, added_bones):
    """The two grounded wing clips (looping; the sole never leaves its support, no neck or limbs):
    predator_perch (3.2 s): perched on a branch watching below - leaning 4 degrees forward onto the front of the sole with
    a slow breath, wings folded tighter than at rest, one ruffle of the right wing at about 2/3 (a lift, a shake, a fold).
    predator_flap (0.8 s): wings at full span beating twice in place (fledgling practice, the first half of a screech
    display); the body stretches a little as each downstroke pushes and settles on the upstroke, no lift."""
    keys=lambda pairs:{str(round(t,5)):[round(c,5)+0.0 for c in v] for t,v in pairs}
    crystals=[b['name'] for b in added_bones if 'crystal' in b['name']]
    fold=lambda sign,yaw,roll:[0,sign*yaw,-sign*roll]
    tight=(config['wing']['fold_yaw']+4,config['wing']['fold_roll']+4)
    # Perch: (time, yaw, roll) of the right wing's ruffle, folded tight before and after.
    ruffle=[(0,*tight),(1.95,*tight),(2.07,30,2),(2.15,42,16),(2.23,30,1),(2.31,42,17),(2.39,34,6),(2.65,*tight),(3.2,*tight)]
    perch={'body_motion':{'rotation':keys([(0,[-4,0,0]),(.8,[-4.4,0,0]),(1.6,[-4.8,0,0]),(2.05,[-4.4,0,1.2]),(2.25,[-4.2,0,-.6]),
                                           (2.6,[-4.2,0,0]),(3.2,[-4,0,0])])},
           'body_stretch':{'scale':keys([(0,[1,1,1]),(1.6,[.996,1.012,.996]),(3.2,[1,1,1])])},
           'world_motion':{'position':keys([(0,[0,0,0])])},
           'predator_wing_left':{'rotation':keys([(0,fold(-1,*tight))])},
           'predator_wing_right':{'rotation':keys([(t,fold(1,y,r)) for t,y,r in ruffle])}}
    for name in crystals:   # hanging still, swinging only on the shaken wing
        swing=[(0,-2),(1.6,2),(3.2,-2)] if '_left_' in name else [(0,-2),(1.6,2),(2.05,-9),(2.2,8),(2.35,-5),(2.6,1),(3.2,-2)]
        perch[name]={'rotation':keys([(t,[0,0,a]) for t,a in swing])}
    # Flap: two beats in 0.8 s; the right wing's roll is 36 sin(phase) (up first), the left mirrors it.
    beat,steps=.4,16
    times=[i*2*beat/steps for i in range(steps+1)]
    phase=lambda t:t/beat*math.tau
    # Leaning 1-3 degrees forward rocks on the front of the sole (body_motion's pivot); a backward lean would sink the rear.
    flap={'body_motion':{'rotation':keys([(t,[-2-math.sin(phase(t)-math.pi/2),0,0]) for t in times])},
          'body_stretch':{'scale':keys([(t,[1-.006*s,1+.005+.015*s,1-.006*s]) for t in times for s in [math.sin(phase(t)-math.pi*1.15)]])},
          'world_motion':{'position':keys([(0,[0,0,0])])}}
    for side,sign in [('left',-1),('right',1)]:
        flap['predator_wing_'+side]={'rotation':keys([(t,[0,sign*6,sign*36*math.sin(phase(t))]) for t in times])}
    for name in crystals:   # trailing the beat
        flap[name]={'rotation':keys([(t,[0,0,12*math.sin(phase(t)-1.2)]) for t in times])}
    return {'predator_perch':dict(duration=3.2,loop=True,tracks=perch),'predator_flap':dict(duration=2*beat,loop=True,tracks=flap)}


def tease_moves(config, added_bones):
    """Four predator teasing clips (both remilia and flandre; combined body pitch+roll stays strictly <= 12 deg):
    - predator_tease_drop (0.8 s, once): hover shake-and-release with beating spread wings and widened mouth at release=0.30.
    - predator_tease_swat (1.2 s, once): side-pass right-wing slap at a prey on the right flank (windup=0.35,
      impact=0.45, follow=0.58, then beating out of the pass); right wing stays clear of cheek hair on both species and
      completely clear of Flandre's left ponytail.
    - predator_tease_pin (1.6 s, loop): grounded forward wing-mantle press (press_a=0.40, press_b=1.20) with sole planted
      at world_motion [0,0,0], gentle physical press-squash, and wings/crystals cleanly above y=0.
    - predator_tease_nip (1.6 s, once): airborne light nip with readable wind-back (0..0.18), darting dab (nip=0.30),
      springy upward recoil (0.30..0.50), and a playful head-tilt sway each way while hovering, wings beating throughout."""
    keys=lambda pairs:{str(round(t,5)):[round(c,5)+0.0 for c in v] for t,v in pairs}
    crystals=[b['name'] for b in added_bones if 'crystal' in b['name']]
    # Right-handed rotateZYX wing helper: yaw_fwd > 0 sweeps forward (-Z), lift_up > 0 lifts up (+Y), rx < 0 pitches leading edge down.
    wing=lambda sign,rx,yaw_fwd,lift_up:[rx,sign*yaw_fwd,sign*lift_up]

    # 1. Lift-and-drop release shake (airborne hover)
    drop_stretch=keys([(0,[1,1,1]),(.15,[.99,1.02,.99]),(.30,[.98,1.03,.98]),(.45,[1,1.01,1]),(.62,[1,1,1]),(.80,[1,1,1])])
    drop={
        'body_motion':{'rotation':keys([(0,[-6,0,0]),(.15,[-2,-14,2]),(.30,[4,14,-2]),(.45,[2,-10,1.5]),(.62,[-4,0,0]),(.80,[-6,0,0])])},
        'body_stretch':{'scale':drop_stretch},
        'features_squash':{'scale':drop_stretch},
        'world_motion':{'position':keys([(0,[0,0,0]),(.30,[0,.45,0]),(.62,[0,.10,0]),(.80,[0,0,0])])},
        'face_mouth':{'scale':keys([(0,[1,1,1]),(.15,[1.08,1.12,1]),(.30,[1.24,1.34,1]),(.45,[1.18,1.24,1]),(.62,[1.04,1.04,1]),(.80,[1,1,1])])},
    }
    drop_wings=[(0,0,12,10),(.15,0,12,28),(.30,-4,14,-18),(.45,0,12,24),(.62,-2,12,-14),(.80,0,12,10)]
    for side,sign in [('left',-1),('right',1)]:
        drop['predator_wing_'+side]={'rotation':keys([(t,wing(sign,rx,yf,lu)) for t,rx,yf,lu in drop_wings])}
    for name in crystals:
        s=1 if '_right_' in name else -1
        drop[name]={'rotation':keys([(0,[0,0,-6*s]),(.15,[0,0,12*s]),(.30,[0,0,-14*s]),(.45,[0,0,10*s]),(.62,[0,0,-8*s]),(.80,[0,0,-6*s])])}

    # 2. Wing swat, flown as a side pass with the prey on the right flank (user 12-08: it must not read as the hunting
    #    attack): both wings flare and the right one cocks high and back while the body turns away, held cocked from 0.22
    #    so the windup reads at real speed (windup, 0..0.35), the
    #    right wing slashes forward and down across the flank as the body follows through to the right (impact 0.45, the
    #    sweep ends at follow 0.58), then the body rights itself and beats on out of the pass (to 1.2, ending on the fly
    #    loop's own start pose). The sweep's forward reach stays at the earlier swat's tested maximum, clear of the cheek
    #    hair on both species and of Flandre's left ponytail; only the windup grew.
    swat_stretch=keys([(0,[1,1,1]),(.35,[.98,1.04,.98]),(.45,[1.02,.98,1.02]),(.58,[1.01,.99,1.01]),(.80,[1,1,1]),(1.2,[1,1,1])])
    swat={
        'body_motion':{'rotation':keys([(0,[-6,0,0]),(.10,[-5,-10,2.5]),(.22,[-4,-19,3.5]),(.35,[-4,-21,3.5]),(.45,[-8,10,-3]),
                                         (.58,[-8,22,-3.5]),(.80,[-6,12,-1.5]),(1.0,[-6,4,0]),(1.2,[-6,0,0])])},
        'body_stretch':{'scale':swat_stretch},
        'features_squash':{'scale':swat_stretch},
        'world_motion':{'position':keys([(0,[0,0,0]),(.10,[0,.16,0]),(.22,[0,.3,0]),(.35,[0,.34,0]),(.45,[0,.05,0]),(.58,[0,-.15,0]),
                                          (.80,[0,-.05,0]),(1.0,[0,.02,0]),(1.2,[0,0,0])])},
        'predator_wing_right':{'rotation':keys([
            (0,wing(1,0,12,0)),(.10,wing(1,8,-10,38)),(.22,wing(1,14,-22,56)),(.35,wing(1,15,-24,58)),(.45,wing(1,-30,28,-12)),
            (.58,wing(1,-34,36,-28)),(.80,wing(1,-10,18,6)),(1.0,wing(1,0,12,24)),(1.2,wing(1,0,12,0))])},
        'predator_wing_left':{'rotation':keys([
            (0,wing(-1,0,12,0)),(.10,wing(-1,0,10,20)),(.22,wing(-1,0,8,26)),(.35,wing(-1,0,8,24)),(.45,wing(-1,0,-2,8)),
            (.58,wing(-1,0,-6,10)),(.80,wing(-1,0,6,16)),(1.0,wing(-1,0,12,24)),(1.2,wing(-1,0,12,0))])},
    }
    for name in crystals:
        swing=([(0,-6),(.10,-14),(.22,-22),(.35,-24),(.45,18),(.58,26),(.80,-2),(1.0,-8),(1.2,-6)] if '_right_' in name
               else [(0,6),(.10,2),(.22,-3),(.35,-4),(.45,8),(.58,10),(.80,2),(1.0,8),(1.2,6)])
        swat[name]={'rotation':keys([(t,[0,0,a]) for t,a in swing])}

    # 4. Light nip (airborne, once): a clear teasing wind-back (0..0.18 s: lifts and draws back, wings flared high,
    #    mouth opening), a quick darting forward-down dab (0.18..0.30 s, nip=0.30: pitched -11.5 deg and darting forward
    #    1.45 units as the mouth snaps shut), a springy hop up and back on one brisk wingbeat (0.30..0.50 s), then a
    #    cheeky head-tilt sway to each side while hovering face-on watching the prey run, ending on the fly loop's start
    #    pose (1.6). Lighter than predator_bite throughout: stays inside the 12 deg pitch+roll budget, wings keep beating.
    nip_stretch=keys([(0,[1,1,1]),(.18,[1,1,1]),(.30,[.94,1.09,.94]),(.36,[.97,1.04,.97]),(.50,[1,1,1]),
                      (.64,[1,1,1]),(1.6,[1,1,1])])
    nip={
        'body_motion':{'rotation':keys([(0,[-6,0,0]),(.18,[2,0,0]),(.30,[-11.5,0,0]),(.36,[-10,0,0]),(.50,[0,0,0]),
                                         (.64,[-4,4,1.5]),(.86,[-4,22,6.5]),(1.04,[-4,2,.5]),(1.24,[-4,-22,-6.5]),
                                         (1.42,[-5,-4,-1]),(1.6,[-6,0,0])])},
        'body_stretch':{'scale':nip_stretch},
        'features_squash':{'scale':nip_stretch},
        'world_motion':{'position':keys([(0,[0,0,0]),(.18,[0,.40,.65]),(.30,[0,-.38,-1.45]),(.36,[0,-.28,-1.15]),
                                          (.50,[0,.65,.55]),(.64,[0,.30,.14]),(.86,[0,.36,.04]),(1.04,[0,.14,0]),
                                          (1.24,[0,.34,0]),(1.42,[0,.12,0]),(1.6,[0,0,0])])},
        'face_mouth':{'scale':keys([(0,[1,1,1]),(.18,[1.26,1.36,1]),(.28,[1.18,1.24,1]),(.33,[.84,.74,1]),
                                    (.50,[1.04,1.06,1]),(.64,[1,1,1]),(1.6,[1,1,1])])},
    }
    nip_wings=[(0,0,12,0),(.18,6,4,42),(.30,-8,26,-26),(.36,-6,22,-18),(.50,4,8,42),(.64,0,12,-10),
               (.86,0,12,24),(1.04,0,12,-12),(1.24,0,12,24),(1.42,0,12,-12),(1.6,0,12,0)]
    for side,sign in [('left',-1),('right',1)]:
        nip['predator_wing_'+side]={'rotation':keys([(t,wing(sign,rx,yf,lu)) for t,rx,yf,lu in nip_wings])}
    for name in crystals:
        s=1 if '_right_' in name else -1
        nip[name]={'rotation':keys([(0,[0,0,-6*s]),(.18,[0,0,-14*s]),(.30,[0,0,14*s]),(.50,[0,0,-14*s]),
                                    (.64,[0,0,4*s]),(.86,[0,0,-12*s]),(1.04,[0,0,6*s]),(1.24,[0,0,12*s]),
                                    (1.42,[0,0,-6*s]),(1.6,[0,0,-6*s])])}

    # 3. Ground pin / wing-mantle (grounded delighted press loop, cute innocent cruelty; features_squash tracks
    #    body_stretch so hat, side hair, ponytail and wing roots deform identically with the body and never clip)
    pin_stretch=keys([(0,[.99,1.02,.99]),(.40,[1.05,.92,1.05]),(.80,[.985,1.025,.985]),(1.20,[1.05,.92,1.05]),(1.60,[.99,1.02,.99])])
    pin={
        'body_motion':{'rotation':keys([(0,[-2.5,0,0]),(.40,[-6,4,-2.5]),(.80,[-2.5,-2.5,1.5]),(1.20,[-6,-4,2.5]),(1.60,[-2.5,0,0])])},
        'body_stretch':{'scale':pin_stretch},
        'features_squash':{'scale':pin_stretch},
        'world_motion':{'position':keys([(0,[0,0,0])])},
    }
    pin_wings=[(0,-4,14,6),(.40,-22,28,-26),(.80,-4,14,8),(1.20,-22,28,-26),(1.60,-4,14,6)]
    for side,sign in [('left',-1),('right',1)]:
        pin['predator_wing_'+side]={'rotation':keys([(t,wing(sign,rx,yf,lu)) for t,rx,yf,lu in pin_wings])}
    for name in crystals:
        s=1 if '_right_' in name else -1
        pin[name]={'rotation':keys([(0,[0,0,6*s]),(.40,[0,0,-10*s]),(.80,[0,0,8*s]),(1.20,[0,0,-10*s]),(1.60,[0,0,6*s])])}

    return {
        'predator_tease_drop':dict(duration=.8,loop=False,tracks=drop,markers={'release':.30},
                                   expression_spans=[[0.0,.8,'open_smile']],expression_yield=['cry']),
        'predator_tease_swat':dict(duration=1.2,loop=False,tracks=swat,markers={'windup':.35,'impact':.45,'follow':.58},
                                   expression_spans=[[0.0,1.2,'open_smile']],expression_yield=['cry']),
        'predator_tease_pin':dict(duration=1.6,loop=True,tracks=pin,markers={'press_a':.40,'press_b':1.20},
                                  expression_spans=[[0.0,1.6,'open_smile']],expression_yield=['cry']),
        'predator_tease_nip':dict(duration=1.6,loop=False,tracks=nip,markers={'nip':.30},
                                  expression_spans=[[0.0,1.6,'open_smile']],expression_yield=['cry']),
    }


def mantle_moves(config, added_bones, root_pivot):
    """Raptor-style mantling over pinned prey (both remilia and flandre; whole-body tilt stays strictly <= 12 deg).

    All body pitch, guarding yaw, squash and grounded Y-compensation drive `root` (pivot [0, 0, 1.24]) so the body,
    face, bangs, crown, side hair, cap, ponytail and wing roots deform identically with zero differential clipping,
    and guarding glances pivot cleanly over the prey rather than swinging off-center.
    - predator_mantle_pounce (0.70 s, once): stoop/drop onto the prey and snap wings forward into the mantle hood.
    - predator_mantle (2.40 s, loop): hunched weight press with forward-draped wings, two sharp re-press beats
      (press_a=0.36, press_b=1.48) synchronized with pinned_struggle, and crisp avian guarding glances left/right.
    - predator_mantle_lift (0.70 s, once): gather from the mantle hood and lift off into hover/flight.
    """
    crystals=[b['name'] for b in added_bones if 'crystal' in b['name']]
    is_flandre=bool(crystals)
    wing=lambda sign,rx,yf,lu:[rx,sign*yf,sign*lu]
    # Exact 12-station body surface vertices from species_geometry.body() for exact root-pivot floor grounding.
    body_pts=[]
    for y,x,z,f in config['body_profile']:
        body_pts.extend([[x,y,0],[.94*x,y,.60*z],[.70*x,y,.91*z],[.35*x,y,z],
                         [-.35*x,y,z],[-.70*x,y,.91*z],[-.94*x,y,.60*z],[-x,y,0],
                         [-.95*x,y,-.68*f],[-.85*x,y,-f],[.85*x,y,-f],[.95*x,y,-.68*f]])

    def ground_y(rot, scale):
        rx,ry,rz=(math.radians(a) for a in rot)
        cx,sx=math.cos(rx),math.sin(rx); cy,sy=math.cos(ry),math.sin(ry); cz,sz=math.cos(rz),math.sin(rz)
        row=[sz*cy*scale[0], (sz*sy*sx+cz*cx)*scale[1], (sz*sy*cx-cz*sx)*scale[2]]
        lowest=min(sum(row[k]*(v[k]-root_pivot[k]) for k in range(3))+root_pivot[1] for v in body_pts)
        return -lowest

    def smooth(u):
        u=min(1.0,max(0.0,u)); return u*u*(3.0-2.0*u)

    def sample_vec(t, table):
        if t<=table[0][0]: return list(table[0][1])
        for (t0,v0),(t1,v1) in zip(table,table[1:]):
            if t<=t1:
                q=smooth((t-t0)/max(1e-9,t1-t0))
                return [a+(b-a)*q for a,b in zip(v0,v1)]
        return list(table[-1][1])

    def build_clip(duration, loop, step, body_table, wing_l_table, wing_r_table, wing_pos_table, crys_sway_table, markers):
        n=round(duration/step)
        times=[round(duration*i/n,5) for i in range(n+1)]
        pos_k,rot_k,scl_k={},{},{}
        wl_k,wr_k={},{}
        wlp_k,wrp_k={},{}
        crys_k={name:{} for name in crystals}
        for i,t in enumerate(times):
            kt=str(t)
            b=sample_vec(t,body_table)
            rot=b[0:3]; scl=b[3:6]; extra_y=b[6]
            gy=ground_y(rot,scl)
            pos_k[kt]=[0.0,round(gy+extra_y,5)+0.0,0.0]
            rot_k[kt]=[round(v,5)+0.0 for v in rot]
            scl_k[kt]=[round(v,5)+0.0 for v in scl]
            wl=sample_vec(t,wing_l_table); wr=sample_vec(t,wing_r_table)
            wl_k[kt]=[round(v,5)+0.0 for v in wing(-1,*wl)]
            wr_k[kt]=[round(v,5)+0.0 for v in wing(1,*wr)]
            wp=sample_vec(t,wing_pos_table)
            wlp_k[kt]=[round(wp[0],5)+0.0,round(wp[1],5)+0.0,round(wp[2],5)+0.0]
            wrp_k[kt]=[round(-wp[0],5)+0.0,round(wp[1],5)+0.0,round(wp[2],5)+0.0]
            sw=sample_vec(t,crys_sway_table)[0]
            for name in crystals:
                s=1 if '_right_' in name else -1
                idx=int(name.rsplit('_',1)[-1])
                lu=wr[2] if s>0 else wl[2]
                # Counter-rotate hanging crystals toward vertical gravity when wings droop, graded along the span.
                hang=max(-16.0,min(30.0,-lu*0.56+sw*(0.75+0.12*idx)))
                crys_k[name][kt]=[0.0,0.0,round(s*hang,5)+0.0]
        if loop:
            t0,t1=str(times[0]),str(times[-1])
            for d in (pos_k,rot_k,scl_k,wl_k,wr_k,wlp_k,wrp_k,*crys_k.values()):
                d[t1]=list(d[t0])
        tracks={
            'world_motion':{'position':{'0':[0,0,0]}},
            'root':{'position':pos_k,'rotation':rot_k,'scale':scl_k},
            'predator_wing_left':{'position':wlp_k,'rotation':wl_k},
            'predator_wing_right':{'position':wrp_k,'rotation':wr_k},
        }
        for name in crystals:
            tracks[name]={'rotation':crys_k[name]}
        return dict(duration=duration,loop=loop,tracks=tracks,markers=markers,
                    expression_spans=[[0.0,duration,'open_smile']],expression_yield=['cry'])

    # Species-tuned raptor mantle wing angles & root seating:
    # Base wing pivots sit at [+/-5.8, 6.8, 5.4], ~1.0 unit outside the curved rear-underlayer corner ([+/-4.47, 6.8, 5.46]).
    # Tucking strictly inward along X (and keeping Z on the back surface: w_tuck=(1.30, 0.0, 0.05) -> [+/-4.50, 6.8, 5.45])
    # seats the wing root flush onto the outer back-hair corner (sd ~ 0, zero floating gap from all azimuths) without
    # pushing the wing or Flandre's crystals/frame forward into the hair or left ponytail; moderate yaw keeps all 4
    # crystals and the full bat-wing span clear behind the hair while presenting a broad silhouette at 0/32/84 deg.
    w_tuck=(1.30,0.00,0.05)
    if is_flandre:
        w_base=(-18,-2,-32); w_gather=(-12,-4,-22); w_press=(-22,0,-36)
        w_gl_in=(-16,-4,-28); w_gl_out=(-20,0,-34)
    else:
        w_base=(-18,4,-32); w_gather=(-12,2,-22); w_press=(-24,6,-38)
        w_gl_in=(-16,2,-28); w_gl_out=(-20,6,-34)

    # Shared hand-off pose (predator_mantle t=0.00 == pounce end == lift start).
    # Vertical lift tracks pinned_struggle's slight upward heave during guarding glances (0.00 press -> 0.44..0.46 glance,
    # 0.24 at t=0.00) so the predator rides flush atop the struggling prey with zero gap and zero interpenetration.
    m0=[-8.8, 0.0, 0.0, 1.035, 0.935, 1.035, 0.24]

    # 1. Main raptor mantle loop (2.40 s)
    mantle_body=[
        (0.00, m0),
        (0.16, [-8.0,  2.0, -0.5, 1.025, 0.95,  1.025, 0.34]),
        (0.36, [-10.8, 0.0, -0.8, 1.075, 0.885, 1.075, 0.00]),
        (0.52, [-10.2, 2.0, -0.4, 1.065, 0.90,  1.065, 0.06]),
        (0.76, [-8.0, 24.0,  1.8, 1.03,  0.94,  1.03,  0.44]),
        (1.08, [-8.2, 26.0,  2.0, 1.035, 0.935, 1.035, 0.46]),
        (1.24, [-8.4,  4.0,  0.0, 1.025, 0.95,  1.025, 0.36]),
        (1.48, [-11.0,-3.0,  0.8, 1.08,  0.88,  1.08,  0.00]),
        (1.64, [-10.4,-4.0,  0.5, 1.065, 0.895, 1.065, 0.06]),
        (1.88, [-8.0,-22.0, -1.6, 1.03,  0.94,  1.03,  0.44]),
        (2.16, [-8.2,-24.0, -1.8, 1.035, 0.935, 1.035, 0.45]),
        (2.40, m0),
    ]
    mantle_wl=[
        (0.00,w_base),(0.16,w_gather),(0.36,w_press),(0.52,w_press),
        (0.76,w_gl_in),(1.08,w_gl_in),(1.24,w_gather),(1.48,w_press),
        (1.64,w_press),(1.88,w_gl_out),(2.16,w_gl_out),(2.40,w_base),
    ]
    mantle_wr=[
        (0.00,w_base),(0.16,w_gather),(0.36,w_press),(0.52,w_press),
        (0.76,w_gl_out),(1.08,w_gl_out),(1.24,w_gather),(1.48,w_press),
        (1.64,w_press),(1.88,w_gl_in),(2.16,w_gl_in),(2.40,w_base),
    ]
    mantle_wpos=[(0.00,w_tuck),(2.40,w_tuck)]
    mantle_crys=[
        (0.00,[0.0]),(0.16,[-4.0]),(0.36,[5.0]),(0.52,[2.0]),
        (0.76,[-3.0]),(1.08,[0.0]),(1.24,[-4.5]),(1.48,[5.5]),
        (1.64,[2.0]),(1.88,[-3.0]),(2.16,[0.0]),(2.40,[0.0]),
    ]

    # 2. Entry pounce onto prey -> mantle hood (0.70 s, once)
    pounce_body=[
        (0.00, [-10.5, 0.0, 0.0, 0.98, 1.03, 0.98, 3.40]),
        (0.14, [-11.2, 0.0, 0.0, 0.96, 1.05, 0.96, 2.20]),
        (0.36, [-11.0, 0.0, 0.0, 1.08, 0.87, 1.08, 0.00]),
        (0.56, [ -9.4, 0.0, 0.0, 1.05, 0.915,1.05, 0.14]),
        (0.70, m0),
    ]
    pounce_w=[
        (0.00,(6,8,32)),(0.14,(4,4,26)),(0.36,w_press),(0.56,w_press),(0.70,w_base),
    ]
    pounce_wpos=[(0.00,(0.0,0.0,0.0)),(0.14,(0.50,0.0,0.02)),(0.36,w_tuck),(0.70,w_tuck)]
    pounce_crys=[(0.00,[-6.0]),(0.14,[-8.0]),(0.36,[6.0]),(0.56,[3.0]),(0.70,[0.0])]

    # 3. Exit lift-off from mantle hood -> hover/flight (0.70 s, once)
    lift_body=[
        (0.00, m0),
        (0.18, [-6.0, 0.0, 0.0, 1.05, 0.91, 1.05, 0.00]),
        (0.38, [-4.0, 0.0, 0.0, 0.96, 1.05, 0.96, 1.60]),
        (0.56, [-5.5, 0.0, 0.0, 0.99, 1.02, 0.99, 3.00]),
        (0.70, [-6.0, 0.0, 0.0, 1.00, 1.00, 1.00, 3.40]),
    ]
    lift_w=[
        (0.00,w_base),(0.18,(8,10,34)),(0.38,(-6,14,-24)),(0.56,(2,12,16)),(0.70,(0,12,12)),
    ]
    lift_wpos=[(0.00,w_tuck),(0.18,(0.85,0.0,0.03)),(0.38,(0.30,0.0,0.01)),(0.70,(0.0,0.0,0.0))]
    lift_crys=[(0.00,[0.0]),(0.18,[-10.0]),(0.38,[10.0]),(0.56,[-4.0]),(0.70,[-2.0])]

    return {
        'predator_mantle_pounce':build_clip(0.70,False,0.05,pounce_body,pounce_w,pounce_w,pounce_wpos,pounce_crys,
                                            {'drop':0.14,'land':0.36,'mantle':0.56}),
        'predator_mantle':build_clip(2.40,True,0.04,mantle_body,mantle_wl,mantle_wr,mantle_wpos,mantle_crys,
                                     {'press_a':0.36,'glance_left':0.96,'press_b':1.48,'glance_right':2.04}),
        'predator_mantle_lift':build_clip(0.70,False,0.05,lift_body,lift_w,lift_w,lift_wpos,lift_crys,
                                          {'push':0.18,'takeoff':0.38}),
    }


def export(ident, config):
    spec=config['variants'][ident];base=LIB/'body-standard/inputs/marisa'
    bb=read(base/'marisa.bbmodel');face_rig=read(base/'animation-rig.json')
    shared=LIB/'assembled/marisa'
    shared_bb=read(shared/'marisa.bbmodel');original=read(shared/'animation-rig.json')
    colors,uv=palette(spec)
    elements=[body(config['body_profile'],uv['skin'])]
    mouth=next(e for e in bb['elements'] if e['name']=='face_mouth')
    mouth_uv=mouth['faces']['north']['uv']
    for element,group in zip(bb['elements'],face_rig['groups']):
        name=element['name']
        if not name.startswith('face_'):continue
        if name=='face_mouth':
            elements.append(fitted_mouth(shared_bb,mouth_uv,config['fangs']['uv']))
            continue
        e=copy.deepcopy(element);e['bone']=group
        if name.startswith('face_'):
            for key in ['from','to','origin']:
                if key in e:e[key]=[e[key][0]*1.02,e[key][1]*1.08,-4.865-(.001 if key=='from' else 0)]
            e['rotation']=[0,0,0]
        else:
            for key in ['from','to','origin']:
                if key in e:e[key]=[e[key][0],e[key][1],e[key][2]*.70]
        elements.append(e)
    for element,group in zip(shared_bb['elements'],original['groups']):
        if element['name']!='rounded_rump_mark' and not group.startswith('anatomy_'):continue
        e=copy.deepcopy(element);e['bone']=group
        if e['name']=='rounded_rump_mark':
            # Dedicated atlas tile avoids the predator's cap/wing palette.
            for face in e['faces'].values():
                face['uv']={key:[v[0]+48,v[1]+48] for key,v in face['uv'].items()}
        elements.append(e)
    elements.extend(hair(config,uv,ident));elements.extend(cap(config,uv,ident))
    wing_elements,wing_bones=wings(config,spec,uv);elements.extend(wing_elements)
    rig=rig_for(original,config,wing_bones)
    rig['groups']=[e['bone'] for e in elements]
    rig['element_vertex_counts']=[len(vertices(e,256))//8 for e in elements]
    names={b['name']:i for i,b in enumerate(rig['bones'])}
    rig['vertex_weights']=[w for e in elements for w in weights_for(e,e['bone'],names,vertices(e,256))]
    out=HERE/'assembled'/ident;out.mkdir(parents=True,exist_ok=True)
    texture_records={}
    for source in sorted((base/'textures').glob('*.png')):
        atlas=Image.new('RGBA',(256,256));atlas.paste(Image.open(source).convert('RGBA'),(0,0))
        shared_atlas=Image.open(shared/'textures/neutral.png').convert('RGBA')
        atlas.paste(shared_atlas.crop((144,144,176,176)),(192,192))
        for rect in [(1,49,2,50),(111,111,112,112)]:atlas.paste(shared_atlas.crop(rect),rect[:2])
        draw=ImageDraw.Draw(atlas)
        for key,color in colors.items():
            x,y=uv[key];draw.rectangle((x-2,y-2,x+2,y+2),fill=tuple(color)+(255,))
        paint_side_hair(atlas,spec)
        eye_boxes=[tuple(map(int,e['faces']['north']['uv'])) for e in elements if e['name'] in ('face_eye_left','face_eye_right')]
        recolor_eyes(atlas,eye_boxes,spec['eye'])
        cute_fangs(atlas,mouth,config['fangs'],source.stem)
        atlas=fp.recolor_brows(atlas,ident)
        target=out/'textures'/source.name;target.parent.mkdir(exist_ok=True);atlas.save(target)
        texture_records[source.stem]=sha(target)
    # Bite is an authored expression over the existing angry eye/brow components.
    atlas=Image.open(out/'textures/angry.png').convert('RGBA');draw=ImageDraw.Draw(atlas)
    u,v,U,V=map(int,mouth_uv)
    draw.rectangle((u,v,U-1,V-1),fill=(0,0,0,0))
    draw.ellipse((u+2,v+1,U-3,V-2),fill=(77,35,43,255))
    draw.ellipse((u+5,V-6,U-6,V-3),fill=(226,113,126,255))
    cute_fangs(atlas,mouth,config['fangs'],'biting')
    atlas.save(out/'textures/biting.png');texture_records['biting']=sha(out/'textures/biting.png')
    png=(out/'textures/neutral.png').read_bytes()
    uid=lambda key:str(uuid.uuid5(uuid.NAMESPACE_URL,'mcyukkuri/predators/'+ident+'/'+key))
    nodes={b['name']:dict(name=b['name'],uuid=uid('bone/'+b['name']),origin=b['pivot'],children=[]) for b in rig['bones']}
    for e in elements:e['uuid']=uid(e['name']);nodes[e['bone']]['children'].append(e['uuid'])
    for b in rig['bones']:
        if b['parent']:nodes[b['parent']]['children'].append(nodes[b['name']])
    model=copy.deepcopy(bb);model.update(name=spec['label'],elements=elements,animations=[],
        resolution={'width':256,'height':256},outliner=[nodes[b['name']] for b in rig['bones'] if not b['parent']])
    model['meta']['model_format']='free'
    model['textures']=[{**bb['textures'][0],'name':ident+'.png','path':ident+'.png','source':'data:image/png;base64,'+base64.b64encode(png).decode(),
                        'width':256,'height':256,'uv_width':256,'uv_height':256}]
    for name,clip in rig['clips'].items():
        animators={}
        for bone,tracks in clip['tracks'].items():
            frames=[]
            for channel,keys in tracks.items():
                for t,value in keys.items():
                    translated=[-value[0],-value[1],value[2]] if channel=='rotation' else [-value[0],value[1],value[2]] if channel=='position' else value
                    frames.append(dict(channel=channel,data_points=[dict(zip(['x','y','z'],map(str,translated)))],uuid=uid(name+bone+channel+t),time=float(t),interpolation='linear'))
            animators[uid('bone/'+bone)]=dict(name=bone,type='bone',keyframes=frames)
        model['animations'].append(dict(uuid=uid('clip/'+name),name='animation.'+ident+'.'+name,loop='loop' if clip['loop'] else 'once',length=clip['duration'],animators=animators))
    save(out/(ident+'.bbmodel'),model)
    save(out/'animation-rig.json',rig)
    return dict(status='pending_confirmation',source='species.json + species_geometry.py + author_species.py',
        base_model_sha256=sha(base/'marisa.bbmodel'),base_rig_sha256=sha(base/'animation-rig.json'),
        shared_model='standards/yukkuri-library/assembled/marisa/marisa.bbmodel',shared_model_sha256=sha(shared/'marisa.bbmodel'),
        shared_rig='standards/yukkuri-library/assembled/marisa/animation-rig.json',shared_rig_sha256=sha(shared/'animation-rig.json'),
        geometry_identifier='geometry.'+ident,model_sha256=sha(out/(ident+'.bbmodel')),rig_sha256=sha(out/'animation-rig.json'),
        elements=len(elements),triangles=sum(rig['element_vertex_counts'])//3,bones=len(rig['bones']),textures=texture_records,
        body_width_blocks=.8,units_per_block=16)


def main():
    config=read(HERE/'species.json')
    config['body_profile']=read(LIB/'body-standard/profile.json')['body_profile']
    records={ident:export(ident,config) for ident in config['variants']}
    save(HERE/'species-manifest.json',dict(status='pending_confirmation',models=records,
        inputs={p.name:sha(p) for p in [HERE/'species.json',HERE/'species_geometry.py',Path(__file__)]}),True)
    for ident,record in records.items():print(ident,record['elements'],'elements',record['triangles'],'triangles')


if __name__=='__main__':main()
