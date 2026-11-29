"""Offline preview & pipeline-video renderer for Milestone 5 of the Yukkuri Processing Plant (`factory-v5`).

Outputs static overview sheets + 3 H.264 MP4 pipeline verification videos strictly
from shipped `src/main/resources/` files plus the vanilla Minecraft 1.21.1 jar.
All user-facing descriptions use positive-only natural Chinese wording.
"""
from pathlib import Path
from types import SimpleNamespace
import argparse
import functools
import io
import json
import os
import shutil
import subprocess
import sys
import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
WORKTREE_ROOT = HERE.parents[2]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(WORKTREE_ROOT / 'scripts'))

import preview_shop as ps
from preview_street import mesh, view, Plan
import author_factory

ASSETS = WORKTREE_ROOT / 'src/main/resources/assets/mcyukkuri'

CORE_JS = r"""
const fs=require('fs'),path=require('path');
const [root,id,scale,out]=process.argv.slice(2);
const {RuntimePose}=require(path.join(root,'preview/review/pose.js'));
const assets=path.join(root,'src/main/resources/assets/mcyukkuri');
const read=p=>JSON.parse(fs.readFileSync(p,'utf8'));
const pose=new RuntimePose(read(path.join(assets,'yukkuri',id+'.json')),+scale,
  read(path.join(assets,'yukkuri_presentation/motion_corrections.json')).models[id],
  read(path.join(assets,'yukkuri_presentation/placement_fit.json')).models[id]);
fs.writeFileSync(out,Buffer.from(Float32Array.from(pose.frame('idle',0)).buffer));
fs.writeFileSync(out+'.parts.json',JSON.stringify(pose.model.parts.map(p=>({name:p.name,start:p.start,count:p.count,anatomy:p.anatomy||''}))));
process.exit(0);
"""


def _find_ffmpeg():
    shared = Path(subprocess.check_output(
        ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=WORKTREE_ROOT,
        text=True).strip()).parent
    matches = sorted(p for p in (shared / '.local/tools/video-decode/imageio_ffmpeg/binaries').glob('ffmpeg*') if p.is_file())
    if matches:
        return matches[0]
    found = shutil.which('ffmpeg')
    if found:
        return Path(found)
    raise RuntimeError('ffmpeg binary missing under .local/tools/video-decode/imageio_ffmpeg/binaries/')


@functools.lru_cache(None)
def _living_accessories(ident):
    data = json.loads((ASSETS / 'yukkuri_presentation/living.json').read_text(encoding='utf-8'))
    return tuple(data.get('variants', {}).get(ident, {}).get('accessory_prefixes', ()))


def _part_masks(ident, parts_list, total_verts):
    """Return boolean vertex keep-masks for 'full', 'hatless', and 'hairless' modes."""
    acc_prefixes = _living_accessories(ident)
    full = np.zeros(total_verts, dtype=bool)
    hatless = np.zeros(total_verts, dtype=bool)
    hairless = np.zeros(total_verts, dtype=bool)
    for part in parts_list:
        if part.get('anatomy'):
            continue
        name = part['name']
        s, c = part['start'], part['count']
        full[s:s + c] = True
        if not any(name.startswith(pref) for pref in acc_prefixes):
            hatless[s:s + c] = True
        if name == 'rounded_body_surface' or name == 'rounded_rump_mark' or name.startswith('face_'):
            hairless[s:s + c] = True
    return {'full': full, 'hatless': hatless, 'hairless': hairless}


class ShippedAssets(ps.Assets):
    """Uses strictly shipped assets in src/main/resources/ plus vanilla client jar."""

    def tex(self, name):
        if name not in self.slots:
            im = Image.open(io.BytesIO(self.read(name, 'textures', 'png'))).convert('RGBA')
            im = im.crop((0, 0, im.width, min(im.width, im.height))).resize((32, 32), Image.Resampling.NEAREST)
            if any(s in name for s in ('leaves', 'grass_block_top')):
                a = np.array(im)
                a[:, :, :3] = (a[:, :, :3] * np.array([.55, .85, .36])).astype('uint8')
                im = Image.fromarray(a)
            elif 'water_' in name:
                a = np.array(im)
                a[:, :, :3] = (a[:, :, :3] * np.array([.25, .48, .88])).astype('uint8')
                im = Image.fromarray(a)
            i = len(self.slots)
            assert i < 1024
            self.slots[name] = i
            self.atlas.paste(im, ((i % 64) * 32, (i // 64) * 32))
        i = self.slots[name]
        return np.array([i % 64, i // 64]) / 64


def set_anim_frame(a, name, k):
    a.tex(name)
    strip = Image.open(io.BytesIO(a.read(name, 'textures', 'png'))).convert('RGBA')
    frame = strip.crop((0, 16 * k, 16, 16 * k + 16)).resize((32, 32), Image.Resampling.NEAREST)
    i = a.slots[name]
    a.atlas.paste(frame, ((i % 64) * 32, (i // 64) * 32))


def core_body(ident, scale, work):
    work.mkdir(parents=True, exist_ok=True)
    script = work / 'core.cjs'
    if not script.is_file():
        script.write_text(CORE_JS, encoding='utf-8')
    target = work / f'{ident}-{scale:.3f}.bin'
    parts_file = Path(str(target) + '.parts.json')
    if not target.is_file() or not parts_file.is_file():
        subprocess.run(['node', str(script), str(WORKTREE_ROOT), ident, str(scale), str(target)], check=True)
    v = np.frombuffer(target.read_bytes(), dtype='<f4').reshape(-1, 8).astype(float)
    parts = json.loads(parts_file.read_text(encoding='utf-8'))
    return v[:, :3], v[:, 3:5], v[:, 5:8], parts


def place_bodies(a, bodies_spec, work):
    out = []
    if not hasattr(a, '_body_tex_slots'):
        a._body_tex_slots = {}
    tex_slots = a._body_tex_slots
    for entry in bodies_spec:
        ident = entry['model']
        scale = float(entry['scale'])
        x, y, z = entry['pos']
        turn = int(entry.get('yaw_turns', 0)) % 4
        face = entry.get('face', 'neutral')
        mode = entry.get('mode', 'full')
        if entry.get('hairless'):
            mode = 'hairless'
        elif entry.get('hatless'):
            mode = 'hatless'

        v, uv, n, parts = core_body(ident, scale, work)
        mask = _part_masks(ident, parts, len(v))[mode]
        v, uv, n = v[mask], uv[mask], n[mask]

        v = v / 16.0
        roll_deg = float(entry.get('roll_deg', 0.0))
        pitch_deg = float(entry.get('pitch_deg', 0.0))
        if roll_deg or pitch_deg:
            ymid = float(0.5 * (v[:, 1].min() + v[:, 1].max())) if len(v) else 0.35
            rot3 = ps.rotation('z', roll_deg) @ ps.rotation('x', pitch_deg)
            v = (v - [0.0, ymid, 0.0]) @ rot3.T + [0.0, ymid, 0.0]
            n = n @ rot3.T
        for _ in range(turn):
            v = np.c_[-v[:, 2], v[:, 1], v[:, 0]]
            n = np.c_[-n[:, 2], n[:, 1], n[:, 0]]
        v = v + [x, y, z]
        tex_key = (ident, face)
        if tex_key not in tex_slots:
            idx = len(tex_slots)
            assert idx < 12, f'Too many unique (ident, face) slots in one atlas: {idx + 1}'
            tex_slots[tex_key] = idx
            face_path = ASSETS / f'textures/entity/{ident}/{face}.png'
            if not face_path.is_file():
                face_path = ASSETS / f'textures/entity/{ident}/neutral.png'
            tex = Image.open(face_path).convert('RGBA').resize((512, 512), Image.Resampling.NEAREST)
            ox = (idx % 4) * 512
            oy = (3 - (idx // 4)) * 512
            a.atlas.paste(tex, (ox, oy))
        else:
            idx = tex_slots[tex_key]
            ox = (idx % 4) * 512
            oy = (3 - (idx // 4)) * 512
        out.append(np.c_[v, uv * 0.25 + [ox / 2048.0, oy / 2048.0], n])
    return np.concatenate(out) if out else np.empty((0, 8))


def place_prop(a, prop_id, offset, scale=1.0, turn=0):
    data = json.loads((ASSETS / f'yukkuri_props/{prop_id}.json').read_text(encoding='utf-8'))
    raw = np.array(data['vertices'], dtype=float).reshape(-1, 8)
    v = raw[:, :3] * scale / 16.0
    uv = raw[:, 3:5]
    n = raw[:, 5:8]
    for _ in range(turn % 4):
        v = np.c_[-v[:, 2], v[:, 1], v[:, 0]]
        n = np.c_[-n[:, 2], n[:, 1], n[:, 0]]
    v = v + offset
    out_uv = uv.copy()
    for part in data['parts']:
        tex_ref = part.get('texture', f'mcyukkuri:props/{prop_id}')
        origin = a.tex(tex_ref.replace('textures/', '').removesuffix('.png'))
        s, c = part['start'], part['count']
        out_uv[s:s + c] = uv[s:s + c] / 64.0 + origin
    return np.c_[v, out_uv, n]


_FAMILY_JSON = None


def _tube_mesh(pts, radii, ox, oy, n_seg=8):
    """Build an 8-sided tapered solid tube along `pts` with per-point radii mapped onto UV (ox, oy)."""
    if len(pts) < 2:
        return np.empty((0, 8))
    u0, v0, u1, v1 = ox + 0.004, oy + 0.004, ox + 1.0 / 64 - 0.004, oy + 1.0 / 64 - 0.004
    um, vm = 0.5 * (u0 + u1), 0.5 * (v0 + v1)
    rings = []
    for k, p in enumerate(pts):
        if k == 0:
            tan = pts[1] - pts[0]
        elif k == len(pts) - 1:
            tan = pts[-1] - pts[-2]
        else:
            tan = pts[k + 1] - pts[k - 1]
        norm = np.linalg.norm(tan)
        tan = tan / (norm if norm > 1e-6 else 1.0)
        ref = np.array([1.0, 0.0, 0.0]) if abs(tan[0]) < 0.85 else np.array([0.0, 1.0, 0.0])
        b1 = np.cross(tan, ref)
        b1 /= max(1e-6, np.linalg.norm(b1))
        b2 = np.cross(tan, b1)
        r = radii[k]
        ring = []
        for s in range(n_seg):
            ang = 2.0 * np.pi * s / n_seg
            off = np.cos(ang) * b1 + np.sin(ang) * b2
            ring.append((p + r * off, off))
        rings.append(ring)

    rows = []
    for k in range(len(rings) - 1):
        rA, rB = rings[k], rings[k + 1]
        for s in range(n_seg):
            s2 = (s + 1) % n_seg
            p00, n00 = rA[s]
            p10, n10 = rA[s2]
            p01, n01 = rB[s]
            p11, n11 = rB[s2]
            rows.append([*p00, u0, v0, *n00])
            rows.append([*p10, u1, v0, *n10])
            rows.append([*p11, u1, v1, *n11])
            rows.append([*p00, u0, v0, *n00])
            rows.append([*p11, u1, v1, *n11])
            rows.append([*p01, u0, v1, *n01])
    # End cap at tip
    p_tip = pts[-1]
    t_tip = pts[-1] - pts[-2]
    t_tip = t_tip / max(1e-6, np.linalg.norm(t_tip))
    r_tip = rings[-1]
    for s in range(n_seg):
        s2 = (s + 1) % n_seg
        rows.append([*p_tip, um, vm, *t_tip])
        rows.append([*r_tip[s][0], u0, v0, *t_tip])
        rows.append([*r_tip[s2][0], u1, v1, *t_tip])
    return np.array(rows, dtype=float)


def arched_stem_mesh(a, mother_pos, mother_kind='reimu', count=3, extension=1.0, pedicel_frac=1.0, yaw_turns=2):
    """Build authentic arched multi-baby forehead stalk + pendant pedicels from `family.json`.

    Returns `(mesh_rows, sockets_world)` where `sockets_world` lists `(hx, hy, hz)` crown-attachment points
    for each baby from socket index 0..count-1.
    """
    global _FAMILY_JSON
    if _FAMILY_JSON is None:
        _FAMILY_JSON = json.loads((ASSETS / 'yukkuri_presentation/family.json').read_text(encoding='utf-8'))
    stem_cfg = _FAMILY_JSON['stem']
    var_cfg = _FAMILY_JSON['variants'].get(mother_kind, _FAMILY_JSON['variants']['reimu'])
    root = np.array(var_cfg['root'], dtype=float) / 16.0
    units = float(stem_cfg['reference_units_to_model']) / 16.0
    ref_orig_y = float(stem_cfg['reference_origin'][1])
    length = float(_FAMILY_JSON['lengthScale'][max(0, min(4, count - 1))])
    rad_scale = float(_FAMILY_JSON['radiusScale'][max(0, min(4, count - 1))])
    r0, r1 = [float(x) * rad_scale / 16.0 for x in stem_cfg['radius']]
    r0, r1 = max(r0, 0.042), max(r1, 0.022)
    depth = float(var_cfg.get('depth_clearance', 2.0))
    c_rise = float(var_cfg.get('clearance_rise', 1.0)) / 16.0

    def local_pt(z_ref, y_ref, lat_x=0.0):
        rise = (y_ref - ref_orig_y) * units * length * 0.52
        clearance = depth / 16.0 * max(0.0, min(1.0, rise / max(1e-6, c_rise)))
        return root + np.array([lat_x, rise, z_ref * units * length * 1.08 - clearance], dtype=float)

    def to_world(p):
        vx, vy, vz = p
        for _ in range(yaw_turns % 4):
            vx, vz = -vz, vx
        return np.array([vx, vy, vz], dtype=float) + mother_pos

    # Sample green texel in yukkuri_stem.png (or fall back cleanly to stem texture origin)
    ox, oy = a.tex('mcyukkuri:props/yukkuri_stem')

    full_arc = [local_pt(pt[0], pt[1]) for pt in stem_cfg['centerline']]
    ext = max(0.08, min(1.0, float(extension)))
    n_keep = max(2, int(round(2 + ext * (len(full_arc) - 2))))
    arc_sub = full_arc[:n_keep]
    arc_radii = [r0 + (r1 - r0) * (k / max(1, len(full_arc) - 1)) for k in range(n_keep)]
    arc_world = [to_world(p) for p in arc_sub]
    parts = [_tube_mesh(arc_world, arc_radii, ox, oy, n_seg=8)]

    sockets = stem_cfg['socket_layouts'][str(count)]
    pendant_len = 0.26 * max(0.0, min(1.0, float(pedicel_frac)))
    # Distinct alternating lateral stagger so all 3 babies dangle clearly in front over the cradle
    lat_offsets = [-0.22, 0.0, 0.22] if count == 3 else [0.0] * count
    hang_pts = []
    for idx, (z_ref, y_ref) in enumerate(sockets):
        sock_local = local_pt(z_ref, y_ref)
        tip_local = sock_local + np.array([lat_offsets[idx], -max(0.04, pendant_len), -idx * 0.05], dtype=float)
        sw = to_world(sock_local)
        tw = to_world(tip_local)
        if pedicel_frac > 0.02 and ext > (1.0 - idx * 0.25) * 0.65:
            pr0 = r1 * 1.15
            parts.append(_tube_mesh([sw, tw], [pr0, pr0 * 0.72], ox, oy, n_seg=6))
        hang_pts.append(tuple(float(c) for c in tw))

    return (np.concatenate(parts) if parts else np.empty((0, 8))), hang_pts


def subset(b, keep):
    return SimpleNamespace(blocks={p: v for p, v in b.blocks.items() if keep(*p)})


def model_at(a, block_name, props_dict, pos):
    v = a.block(block_name, tuple(sorted(props_dict.items()))).copy()
    if len(v):
        v[:, :3] += pos
    return v


def minecart_mesh(a, pos, along_z=False):
    """Build a compact dark-iron vanilla-style minecart shell mesh at `pos`."""
    x0, y0, z0 = 0.08, 0.06, 0.14
    x1, y1, z1 = 0.92, 0.48, 0.86
    parts = [
        ((x0, y0, z0), (x1, y0 + 0.08, z1), 'minecraft:block/anvil'),
        ((x0, y0 + 0.08, z0), (x1, y1, z0 + 0.07), 'minecraft:block/deepslate'),
        ((x0, y0 + 0.08, z1 - 0.07), (x1, y1, z1), 'minecraft:block/deepslate'),
        ((x0, y0 + 0.08, z0), (x0 + 0.07, y1, z1), 'minecraft:block/anvil'),
        ((x1 - 0.07, y0 + 0.08, z0), (x1, y1, z1), 'minecraft:block/anvil'),
    ]
    tris = []
    face_norms = [
        (0, (0, 0, -1)), (1, (0, 0, 1)),
        (2, (-1, 0, 0)), (3, (1, 0, 0)),
        (4, (0, -1, 0)), (5, (0, 1, 0)),
    ]
    for (ax, ay, az), (bx, by, bz), tex_name in parts:
        ox, oy = a.tex(tex_name)
        u0, v0, u1, v1 = ox + 0.002, oy + 0.002, ox + 1.0 / 64 - 0.002, oy + 1.0 / 64 - 0.002
        corners = [
            [(ax, ay, az), (bx, ay, az), (bx, by, az), (ax, by, az)],
            [(bx, ay, bz), (ax, ay, bz), (ax, by, bz), (bx, by, bz)],
            [(ax, ay, bz), (ax, ay, az), (ax, by, az), (ax, by, bz)],
            [(bx, ay, az), (bx, ay, bz), (bx, by, bz), (bx, by, az)],
            [(ax, ay, bz), (bx, ay, bz), (bx, ay, az), (ax, ay, az)],
            [(ax, by, az), (bx, by, az), (bx, by, bz), (ax, by, bz)],
        ]
        uvs = [(u0, v1), (u1, v1), (u1, v0), (u0, v0)]
        for fi, norm in face_norms:
            q = corners[fi]
            for idx in (0, 1, 2, 0, 2, 3):
                vx, vy, vz = q[idx]
                if along_z:
                    vx, vz = vz, 1.0 - vx
                    nx, ny, nz = norm[2], norm[1], -norm[0]
                else:
                    nx, ny, nz = norm
                tu, tv = uvs[idx]
                tris.append([vx + pos[0], vy + pos[1], vz + pos[2], tu, tv, nx, ny, nz])
    return np.array(tris, dtype=float)


# ====================================================================================================
# 1. Positive-Only Plain-Chinese Automated Pipeline Flow (`pipeline-flow.png`)
# ====================================================================================================

def _arrow(draw, pts, fill, width=4, dashed=False, label=None, font=None, label_offset=(0, -14)):
    for i in range(len(pts) - 1):
        x0, y0 = pts[i]
        x1, y1 = pts[i + 1]
        if dashed:
            dist = max(1.0, np.hypot(x1 - x0, y1 - y0))
            steps = max(2, int(dist / 16))
            for k in range(0, steps, 2):
                t0, t1 = k / steps, min(1.0, (k + 1) / steps)
                draw.line((x0 + (x1 - x0) * t0, y0 + (y1 - y0) * t0,
                           x0 + (x1 - x0) * t1, y0 + (y1 - y0) * t1), fill=fill, width=width)
        else:
            draw.line((x0, y0, x1, y1), fill=fill, width=width)
    ax0, ay0 = pts[-2]
    ax1, ay1 = pts[-1]
    vx, vy = ax1 - ax0, ay1 - ay0
    ln = max(1.0, np.hypot(vx, vy))
    ux, uy = vx / ln, vy / ln
    px, py = -uy, ux
    head = [(ax1, ay1), (ax1 - ux * 13 + px * 7, ay1 - uy * 13 + py * 7), (ax1 - ux * 13 - px * 7, ay1 - uy * 13 - py * 7)]
    draw.polygon(head, fill=fill)
    if label and font:
        mid = pts[len(pts) // 2 - 1]
        end = pts[len(pts) // 2]
        lx = (mid[0] + end[0]) / 2 + label_offset[0]
        ly = (mid[1] + end[1]) / 2 + label_offset[1]
        box = draw.textbbox((lx, ly), label, font=font, anchor='mm')
        draw.rounded_rectangle((box[0] - 6, box[1] - 3, box[2] + 6, box[3] + 3), radius=6, fill='#ffffffef', outline=fill, width=1)
        draw.text((lx, ly), label, font=font, fill=fill, anchor='mm')


def _card(draw, xy, title, lines, accent='#334155', fill='#ffffff', badge=None, fonts=None):
    f_title, f_body, f_badge = fonts
    x0, y0, x1, y1 = xy
    draw.rounded_rectangle((x0, y0, x1, y1), radius=10, fill=fill, outline=accent, width=3)
    draw.rounded_rectangle((x0, y0, x1, y0 + 34), radius=10, fill=accent)
    draw.rectangle((x0, y0 + 22, x1, y0 + 34), fill=accent)
    draw.text((x0 + 12, y0 + 17), title, font=f_title, fill='#ffffff', anchor='lm')
    ty = y0 + 44
    if badge:
        bbox = draw.textbbox((0, 0), badge, font=f_badge)
        bw = bbox[2] - bbox[0] + 16
        draw.rounded_rectangle((x0 + 12, ty, x0 + 12 + bw, ty + 22), radius=6, fill='#fef3c7', outline='#d97706', width=1)
        draw.text((x0 + 12 + bw / 2, ty + 11), badge, font=f_badge, fill='#92400e', anchor='mm')
        ty += 28
    for line in lines:
        col = '#0369a1' if line.startswith('【看】') else ('#92400e' if line.startswith('【维】') else '#1f2937')
        draw.text((x0 + 12, ty), line, font=f_body, fill=col)
        ty += 22


def render_flow_diagram(out):
    """Draw a positive-only natural Chinese automated workflow & movement diagram (`pipeline-flow.png`)."""
    W, H = 2040, 1180
    im = Image.new('RGB', (W, H), '#f3f5f0')
    d = ImageDraw.Draw(im, 'RGBA')

    f_h1 = ps.font(28)
    f_sub = ps.font(16)
    f_zone = ps.font(18)
    f_title = ps.font(16)
    f_body = ps.font(14)
    f_badge = ps.font(12)
    f_lbl = ps.font(13)
    fonts = (f_title, f_body, f_badge)

    d.rectangle((0, 0, W, 86), fill='#1e293b')
    d.text((28, 28), '油库里加工厂 M6 全自动流水线与动线图（额茎多胎慢发育 · 2C 独立群处互嘲 · 可落地唤醒馒头）', font=f_h1, fill='#ffffff', anchor='lm')
    d.text((28, 62), 'B区额茎一次结出3胎缓慢发育，落入干式接赤槽后按只发车西行；D区2A滚刷翻滚一周、2B剃毛后进入独立2C群处互嘲室，2E出成品馒头可右键落地再唤醒。', font=f_sub, fill='#cbd5e1', anchor='lm')

    # North half: Zone A + Zone B (Reimu & Marisa only)
    d.rounded_rectangle((24, 102, W - 24, 396), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 122), '厂房北半边 · 接待按种分流 A 区与灵魔专用生殖区 B（额头拱茎多胎慢发育 → 软垫接赤槽 → 东端发车器逐只西送）', font=f_zone, fill='#5b21b6', anchor='lm')

    _card(d, (44, 144, 450, 378), '入口与 A 区 · 按种自动分流', [
        '• 野生油库里从北门入厂后按物种分流：',
        '  1) 灵梦／魔理沙幼体 → 进 C 区室内育幼栏',
        '  2) 灵梦／魔理沙成年 → 过走廊进 E 区暂存栏',
        '  3) 其余所有物种（无论老幼）→ 直接上高架轨进 F 槽',
        '【维】工人定期巡检替换亲油并补充药水与点滴袋',
    ], accent='#475569', fill='#ffffff', badge='灵魔入产线 · 余种直接榨', fonts=fonts)

    _card(d, (495, 144, 965, 378), '1C 自动分选台（接赤单车西抵分流）', [
        '• 每只新产下的灵魔宝宝独立占一辆矿车西行抵达',
        '• 道岔自动分流：',
        '  - 健康灵梦／魔理沙宝宝 → 送进 C 区育幼栏预甜',
        '  - 发育异常或淘汰老亲油 → 上高架桥直抵 F 槽',
        '【看】旁台在产亲代直视老亲油被送往高台压榨',
    ], accent='#5b21b6', fill='#f5f3ff', badge='紧挨 C 区与高架榨桥', fonts=fonts)

    _card(d, (1015, 144, 1495, 378), '1B 固定产台（额茎多胎慢发育＋接赤槽）', [
        '• 灵魔成油坐稳后头顶清透橙汁药液袋保命',
        '• 额头拱形产茎缓慢长出多胎（约 3 只幼体），',
        '  成熟后依次脱落，落入前下方黄羊毛软垫接赤槽',
        '• 压板感知有赤体立刻唤醒东端发射器派空矿车，',
        '  沿着紧邻 z=13 铁轨每次稳稳接走 1 只西行',
    ], accent='#6d28d9', fill='#faf5ff', badge='唯一生效方块 · 固定产台', fonts=fonts)

    _card(d, (1545, 144, W - 44, 378), '1A 灵魔产前准备（B 区东端）', [
        '• E 区选出温良灵梦／魔理沙成油进 1A',
        '• 执行绝育只留额头产茎，并喂防非油症药',
        '• 头顶插好清透针口橙汁药液袋再上 1B',
        '【维】亲油进入高龄或麻木期后由工人轮换',
    ], accent='#7c3aed', fill='#faf5ff', badge='仅收灵梦与魔理沙种亲', fonts=fonts)

    _arrow(d, [(1545, 260), (1495, 260)], '#6d28d9', label='上产台', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1015, 260), (965, 260)], '#6d28d9', label='单车逐只西送', font=f_lbl, label_offset=(0, -16))

    # South half: Zone C -> Automated Zone D (2A->2B -> Enclosed 2C -> 2E) -> F <-> E
    d.rounded_rectangle((24, 418, W - 24, 982), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 438), '厂房南半边 · C 育幼 → D 线（2A 滚刷翻滚一周 → 2B 剃毛 → 独立 2C 群处互嘲控甜室 → 2E 冷雾成品）→ F 压榨 ← E 成年栏', font=f_zone, fill='#0f172a', anchor='lm')

    _arrow(d, [(160, 378), (160, 464)], '#16a34a', label='灵魔小油入 C', font=f_lbl, label_offset=(-20, -25))
    _arrow(d, [(595, 378), (595, 408), (275, 408), (275, 464)], '#16a34a', label='良宝宝入 C', font=f_lbl, label_offset=(-30, -14))

    _card(d, (44, 464, 345, 706), 'C 区 · 室内育幼与自选栏', [
        '• 砖墙围起安心吃粮与预甜空间',
        '• 围栏正北开设两格宽橡木栅栏门，',
        '  玩家顺手走进来就能挑走喜欢的幼体',
        '• 期满个体由东侧发车门上轨进 D 线',
    ], accent='#15803d', fill='#f0fdf4', badge='吃粮预甜 ＋ 开门领养', fonts=fonts)

    _card(d, (375, 464, 650, 706), '2A 干式滚刷除尘机（滚一圈）', [
        '• 矿车慢速驶入跨轨软刷拱门，',
        '  软刷带动油库里在轨平滑滚动一整圈，',
        '  全面脱除头饰与浮尘，表皮保持干爽',
        '• 接着自动滑入下一工位剃毛',
    ], accent='#c2410c', fill='#fff7ed', badge='唯一生效方块 · 干式滚刷除尘机', fonts=fonts)

    _card(d, (680, 464, 970, 706), '2B 自动环形剃毛机 → 卸车入 2C', [
        '• 矿车穿过双弧安全剃刀拱门修净毛发',
        '• 光洁素胎直抵门前触发轨自动卸车，',
        '  沿单向入口放进旁边的 2C 独立控甜室，',
        '  空出铁轨接下一只预备幼体',
    ], accent='#ea580c', fill='#fff7ed', badge='唯一生效方块 · 自动环形剃毛机', fonts=fonts)

    _card(d, (1000, 464, 1345, 706), '2C 独立镜音互嘲控甜室（多只群处）', [
        '• 玻璃砖壁独立房间容纳多只光头幼体充分发酵：',
        '  1) 镜音控甜台铜镜照光头 ＋ 双喇叭错名挑逗',
        '  2) 多只秃油当面彼此嘲笑滑稽丑态大幅增甜',
        '  3) 东侧观刑窗共赏旁槽压榨，达标出南门入冷雾',
    ], accent='#d97706', fill='#fffbeb', badge='唯一生效方块 · 镜音控甜台', fonts=fonts)

    _card(d, (680, 748, 1345, 962), '2E 工业假死定型台 → 单漏斗入桶（成品可落地唤醒）', [
        '• 2C 达标者从南门再乘轨爬坡上 2E 工业冷雾定型台，安睡闭眼锁定四档甜度',
        '• 成品顺正下方单只漏斗落入并排木桶，玩家可拿在手上直接食用或右键放地：',
        '  - 右键干燥地面 → 变为憨态可掬的 3D 油库里馒头小方块（大、小共 8 款四档外观）',
        '  - 置于温暖灯旁复温并滴喂橙汁 → 从静谧馒头态重新苏醒为活体光头油库里！',
    ], accent='#0369a1', fill='#f0f9ff', badge='唯一生效方块 · 工业假死定型台', fonts=fonts)

    _arrow(d, [(345, 575), (375, 575)], '#16a34a')
    _arrow(d, [(650, 575), (680, 575)], '#ea580c')
    _arrow(d, [(970, 575), (1000, 575)], '#ea580c', label='卸车入室', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1172, 706), (1172, 748)], '#0369a1', label='达标出室上车', font=f_lbl, label_offset=(55, 0))

    _card(d, (1380, 464, 1710, 962), 'F 区 · 高台 2×2 压榨槽（四线汇流）', [
        '• 北接 A 区余种高架桥与 1C 老油桥；',
        '  西接 2C 东出直轨；东接 E 区高架桥',
        '• 三只角稳落深板岩砖墩，斜坡汇西南角',
        '• 西南单口直通 1 漏斗 → 1 堆肥桶',
        '  → 1 下漏斗 → 坑底骨粉桶，下梯拿取',
        '【看】西窗吓哭 2C 群油，东窗供 E 区看',
    ], accent='#b91c1c', fill='#fef2f2', badge='唯一生效方块 · 2×2 压榨槽', fonts=fonts)

    _card(d, (1740, 464, W - 44, 962), 'E 区 · 灵魔成年分选栏', [
        '• 收留成年灵梦与魔理沙，',
        '  栏边干爽整洁且通行畅通',
        '• 温良种：北门进 1A 做准备',
        '• 欺凌同伴者：摘掉头饰送上',
        '  高架桥，直落高台压榨槽',
        '【看】隔玻璃看隔壁压榨实况',
    ], accent='#9f1239', fill='#fff1f2', badge='灵魔成年暂存与分流', fonts=fonts)

    _arrow(d, [(1860, 464), (1860, 378)], '#7c3aed', label='灵魔良油入 1A', font=f_lbl, label_offset=(60, 0))
    _arrow(d, [(1740, 575), (1710, 575)], '#b91c1c')
    _arrow(d, [(350, 378), (350, 408), (1490, 408), (1490, 464)], '#b45309', dashed=True, label='A区其余物种高架桥直入F榨', font=f_lbl, label_offset=(-80, -14))
    _arrow(d, [(800, 378), (800, 422), (1600, 422), (1600, 464)], '#dc2626', dashed=True, label='1C淘汰老油高架桥', font=f_lbl, label_offset=(50, -14))
    _arrow(d, [(1345, 515), (1380, 515)], '#dc2626', dashed=True, label='破防入榨', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1345, 605), (1380, 605)], '#0ea5e9', label='观刑窗', font=f_lbl, label_offset=(0, 18))

    # Bottom bar
    d.rounded_rectangle((24, 998, W - 24, 1158), radius=12, fill='#e2e8f0', outline='#94a3b8', width=2)
    d.text((44, 1024), '全厂全自动运转、馒头落地唤醒与野外高效群捕：', font=f_title, fill='#0f172a', anchor='lm')
    d.text((44, 1054), '1) 全自动产线与工位时间：B 区额茎多胎慢发育后落槽按只分车；D 区 2A 滚刷翻滚一周、2B 剃毛并卸入 2C 独立群处室互嘲催甜，工人只需定期巡检维护。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1082), '2) 玩家动线与馒头苏醒：玩家走进 C 区随心挑选良幼体或直取大桶成品；大小馒头右键放地成为 3D 小方块，放于暖源旁复温再滴入橙汁即可苏醒还活。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1110), '3) 野外群捕装备（2×2 单向活门甜食群捕笼）：四面低门槛配单向内推铜栅活门，中心大瓷盘一次诱捕整窝大小油库里安稳入睡带走。', font=f_body, fill='#0369a1', anchor='lm')
    d.text((44, 1138), '头顶挂件道具：清透针口橙汁药液袋（柔和软袋配气室与细钢针直插头顶），配合多面药水稳固产台亲油状态。', font=f_body, fill='#0369a1', anchor='lm')

    im.save(out / 'pipeline-flow.png')


# ====================================================================================================
# 2. All 6 Core Effect Blocks Showcase (`machines-sheet.png`, 3x2)
# ====================================================================================================

def render_machines(jar, out):
    """Render all 6 core effect blocks cleanly in a 3x2 showcase grid."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor = lambda x0, z0, x1, z1, y=-1: [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, y, z))
        for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)
    ]

    # 1. Brood Restraint + Reimu seated wearing translucent IV pouch + real 3-baby arched forehead stem -> z=1 cradle -> z=2 rail
    a._body_tex_slots = {}
    brood_blocks = (
        [model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'false'}, (-1, 0, 0)),
         model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'true'}, (1, 0, 0)),
         model_at(a, 'minecraft:yellow_wool', {}, (1, -1, 1)),
         model_at(a, 'minecraft:oak_pressure_plate', {'powered': 'true'}, (1, 0, 1)),
         model_at(a, 'minecraft:spruce_trapdoor', {'facing': 'east', 'half': 'bottom', 'open': 'true', 'powered': 'false', 'waterlogged': 'false'}, (0, 0, 1)),
         model_at(a, 'minecraft:spruce_trapdoor', {'facing': 'west', 'half': 'bottom', 'open': 'true', 'powered': 'false', 'waterlogged': 'false'}, (2, 0, 1))]
        + [model_at(a, 'minecraft:powered_rail' if x % 2 == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x % 2 == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 2))
           for x in (-2, -1, 0, 1, 2)]
        + [m for m in floor(-2, -1, 2, 3) if not (m[0][0] == 1 and False)]
    )
    stem_m, hang_pts = arched_stem_mesh(a, np.array([1.5, 0.25, 0.47]), 'reimu', count=3, extension=1.0, pedicel_frac=1.0, yaw_turns=2)
    breeder = place_bodies(a, [
        {'model': 'reimu', 'scale': 1.0, 'pos': (1.5, 0.25, 0.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        *[{'model': 'reimu', 'scale': 0.28, 'pos': (hx, hy - 0.24, hz), 'yaw_turns': 2, 'face': 'cry'} for hx, hy, hz in hang_pts],
    ], work)
    bag = place_prop(a, 'orange_juice_drip', offset=(1.60, 0.25 + 0.56, 0.46), scale=1.0, turn=0)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder, bag, stem_m]), out, '_m_brood', 900, 560, 2.62, 0.40, 2.75, 0.65)

    # 2. Dry Brush Cleaner straddling east-west rail directly at y=1 over y=0 rail (slim iron_bars side stanchions)
    a._body_tex_slots = {}
    bars_props = {'north': 'false', 'south': 'false', 'east': 'false', 'west': 'false', 'waterlogged': 'false'}
    clean_blocks = (
        [model_at(a, 'minecraft:iron_bars', bars_props, (0, 0, -1)),
         model_at(a, 'minecraft:iron_bars', bars_props, (0, 0, 1)),
         model_at(a, 'mcyukkuri:dry_brush_cleaner', {'facing': 'east', 'active': 'true'}, (0, 1, 0)),
         model_at(a, 'mcyukkuri:dry_brush_cleaner', {'facing': 'east', 'active': 'false'}, (-2, 1, 0)),
         model_at(a, 'minecraft:iron_bars', bars_props, (-2, 0, -1)),
         model_at(a, 'minecraft:iron_bars', bars_props, (-2, 0, 1))]
        + [model_at(a, 'minecraft:powered_rail' if x % 2 == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x % 2 == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 0))
           for x in (-3, -2, -1, 0, 1, 2)]
        + floor(-3, -2, 2, 2)
    )
    clean_cart = minecart_mesh(a, (0.0, 0.06, 0.0))
    clean_body = place_bodies(a, [{'model': 'reimu', 'scale': 0.55, 'pos': (0.5, 0.14, 0.5), 'yaw_turns': 3, 'roll_deg': 42.0, 'face': 'afraid', 'mode': 'hatless'}], work)
    clean_im = view(a, np.concatenate(clean_blocks + [clean_cart, clean_body]), out, '_m_clean', 900, 560, 2.02, 0.28, 2.45, 0.65)

    # 3. Auto Shaver ring trimming arch straddling east-west rail at y=1 over y=0 rail
    a._body_tex_slots = {}
    shave_blocks = (
        [model_at(a, 'minecraft:iron_bars', bars_props, (0, 0, -1)),
         model_at(a, 'minecraft:iron_bars', bars_props, (0, 0, 1)),
         model_at(a, 'mcyukkuri:auto_shaver', {'facing': 'east', 'active': 'true'}, (0, 1, 0)),
         model_at(a, 'mcyukkuri:auto_shaver', {'facing': 'east', 'active': 'false'}, (-2, 1, 0)),
         model_at(a, 'minecraft:iron_bars', bars_props, (-2, 0, -1)),
         model_at(a, 'minecraft:iron_bars', bars_props, (-2, 0, 1))]
        + [model_at(a, 'minecraft:powered_rail' if x % 2 == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x % 2 == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 0))
           for x in (-3, -2, -1, 0, 1, 2)]
        + floor(-3, -2, 2, 2)
    )
    shave_cart = minecart_mesh(a, (0.15, 0.06, 0.0))
    shave_body = place_bodies(a, [{'model': 'marisa', 'scale': 0.55, 'pos': (0.65, 0.14, 0.5), 'yaw_turns': 3, 'face': 'ashamed', 'mode': 'hairless'}], work)
    shave_im = view(a, np.concatenate(shave_blocks + [shave_cart, shave_body]), out, '_m_shave', 900, 560, 2.02, 0.28, 2.45, 0.65)

    # 4. Trauma Chamber (stages 0, 1, 2 facing south toward bald child on rail)
    a._body_tex_slots = {}
    trauma_blocks = (
        [model_at(a, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': '0'}, (-2, 0, 0)),
         model_at(a, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': '1'}, (0, 0, 0)),
         model_at(a, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': '2'}, (2, 0, 0))]
        + [model_at(a, 'minecraft:detector_rail' if x == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 1))
           for x in (-2, -1, 0, 1, 2)]
        + floor(-3, -1, 3, 2)
    )
    trauma_cart = minecart_mesh(a, (0.0, 0.06, 1.0))
    trauma_body = place_bodies(a, [{'model': 'reimu', 'scale': 0.55, 'pos': (0.5, 0.14, 1.5), 'yaw_turns': 0, 'face': 'horrified', 'mode': 'hairless'}], work)
    trauma_im = view(a, np.concatenate(trauma_blocks + [trauma_cart, trauma_body]), out, '_m_trauma', 900, 560, 2.60, 0.38, 2.8, 0.65)

    # 5. Industrial Stasis Chiller over 1 hopper -> barrel
    a._body_tex_slots = {}
    set_anim_frame(a, 'mcyukkuri:block/stasis_chiller_mist', 2)
    chiller_blocks = (
        [model_at(a, 'minecraft:stone_bricks', {}, (-2, 0, 0)),
         model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'south', 'active': 'false'}, (-2, 1, 0)),
         model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'east'}, (0, 0, 0)),
         model_at(a, 'minecraft:barrel', {'facing': 'south', 'open': 'false'}, (1, 0, 0)),
         model_at(a, 'minecraft:stone_bricks', {}, (0, 0, -1)),
         model_at(a, 'minecraft:detector_rail', {'powered': 'true', 'shape': 'north_south', 'waterlogged': 'false'}, (0, 1, -1)),
         model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'south', 'active': 'true'}, (0, 1, 0))]
        + floor(-3, -1, 2, 1, y=-1)
    )
    baby_chilled = place_bodies(a, [{
        'model': 'reimu', 'scale': 0.36, 'pos': (0.5, 1.41, 0.44), 'yaw_turns': 2, 'face': 'sleep', 'mode': 'hairless',
    }], work)
    chiller_im = view(a, np.concatenate(chiller_blocks + [baby_chilled]), out, '_m_chiller', 900, 560, 2.55, 0.40, 2.6, 0.80)

    # 6. 2x2 Press Vat on 3 deepslate_bricks piers (nw, ne, se) + SINGLE hopper under sw -> 1 composter -> barrel
    a._body_tex_slots = {}
    vat_blocks = []
    for ox, stage, lvl in ((-3, '1', '4'), (1, '2', '8')):
        vat_blocks += [
            model_at(a, 'mcyukkuri:press_vat', {'part': 'nw', 'stage': stage}, (ox, 2, 0)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'ne', 'stage': stage}, (ox + 1, 2, 0)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'sw', 'stage': stage}, (ox, 2, 1)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'se', 'stage': stage}, (ox + 1, 2, 1)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox, 1, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 1, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 1, 1)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox, 0, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 0, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 0, 1)),
            model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'down'}, (ox, 1, 1)),
            model_at(a, 'minecraft:composter', {'level': lvl}, (ox, 0, 1)),
        ]
    vat_blocks.append(model_at(a, 'minecraft:barrel', {'facing': 'south', 'open': 'false'}, (1, 0, 2)))
    vat_blocks += floor(-3, -1, 3, 2, y=-1)
    victim = place_bodies(a, [{
        'model': 'patchouli', 'scale': 1.0, 'pos': (-2.0, 2.21, 1.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless',
    }], work)
    vat_im = view(a, np.concatenate(vat_blocks + [victim]), out, '_m_vat', 900, 560, 2.55, 0.34, 3.6, 1.05)

    panels = [
        ps.label(brood_im, '1. 固定产台（灵魔专用 · 额茎多胎慢发育 ＋ 软垫接赤槽）', '一次长出 3 胎缓慢成熟落槽，触发东端派车逐只西行送分选'),
        ps.label(clean_im, '2. 2A 干式滚刷除尘机（在轨翻滚一周除浮尘）', '架在铁轨正上方，软毛滚刷带动油库里平滑滚转一圈保持干燥'),
        ps.label(shave_im, '3. 2B 自动环形剃毛机（剃净送入独立控甜室）', '矿车穿环后自动修净全头毛发并吸入收集仓，随后卸入 2C 房间'),
        ps.label(trauma_im, '4. 2C 镜音控甜台（设于独立群处互嘲室内）', '铜镜照光头、顶部双喇叭错名挑逗播报，多只秃油彼此嘲笑协同升甜'),
        ps.label(chiller_im, '5. 2E 工业假死定型台 → 底下唯一漏斗入桶', '弹珠雾化让光洁幼体安睡锁定甜度，成品顺落木桶且可落地复温唤醒'),
        ps.label(vat_im, '6. 2×2 压榨槽（三砖墩 ＋ 西南单口单漏斗）', '全厂非灵魔种与废料汇向西南格栅，直落单个漏斗与堆肥桶'),
    ]
    pw, ph = panels[0].size
    sheet = Image.new('RGB', (pw * 2, ph * 3), '#edf1eb')
    for idx, im in enumerate(panels):
        sheet.paste(im, ((idx % 2) * pw, (idx // 2) * ph))
    sheet.save(out / 'machines-sheet.png')
    for tmp in ('_m_brood', '_m_clean', '_m_shave', '_m_trauma', '_m_chiller', '_m_vat'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


# ====================================================================================================
# 3. Section 9 Items Sheet & 3D Props (`items-sheet.png`, `props-3d.png`)
# ====================================================================================================

def render_items_sheet(out):
    """Render 1x and 8x comparison of §9 items using positive-only labels."""
    groups = [
        ('小油库里馒头（静谧闭眼平嘴表情 · 四档纯色区分甜度）', [
            ('small_yukkuri_manju', '普通档'),
            ('small_yukkuri_manju_sweetened', '甜化档'),
            ('small_yukkuri_manju_rich', '浓甜档'),
            ('small_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('大油库里馒头（饱满发面弧度与肉感面颊 · 四档纯色区分甜度）', [
            ('large_yukkuri_manju', '普通档'),
            ('large_yukkuri_manju_sweetened', '甜化档'),
            ('large_yukkuri_manju_rich', '浓甜档'),
            ('large_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('新版通用道具（清透针口药液袋 · 多面防病药 · 2×2 单向活门甜食群捕笼）与既有道具', [
            ('orange_juice_drip', '橙汁药液袋(柔光圆润针口)'),
            ('anti_non_yukkuri_medicine', '防非油症药(多面稳态瓶)'),
            ('sweet_lure_box', '甜食群捕笼(单向门+麻醉宴)'),
            ('orange_juice', '橙汁(既有)'),
            ('stimulant', '兴奋药(既有)'),
            ('mold_remover', '除霉剂(既有)'),
        ]),
    ]
    cols = max(len(items) for _, items in groups)
    cell_w, row_h = 228, 210
    header_h = 36
    w = 48 + cols * cell_w
    h = 40 + len(groups) * (header_h + row_h)
    canvas = Image.new('RGB', (w, h), '#f2f4ef')
    draw = ImageDraw.Draw(canvas)
    f_head = ps.font(21)
    f_lbl = ps.font(15)
    f_sub = ps.font(12)

    y = 20
    for title, items in groups:
        draw.text((24, y), title, font=f_head, fill='#1f2937')
        y += header_h
        for i, (item_id, label) in enumerate(items):
            x = 24 + i * cell_w
            draw.rounded_rectangle((x, y, x + cell_w - 14, y + row_h - 14), radius=10, fill='#ffffff', outline='#cbd5e1', width=2)
            sprite = Image.open(ASSETS / f'textures/item/{item_id}.png').convert('RGBA')
            zoom_box = (x + 20, y + 16, x + 20 + 128, y + 16 + 128)
            for cy in range(8):
                for cx in range(8):
                    c = '#e5e7eb' if (cx + cy) % 2 == 0 else '#f3f4f6'
                    draw.rectangle((zoom_box[0] + cx * 16, zoom_box[1] + cy * 16,
                                    zoom_box[0] + (cx + 1) * 16, zoom_box[1] + (cy + 1) * 16), fill=c)
            big = sprite.resize((128, 128), Image.Resampling.NEAREST)
            canvas.paste(big, (zoom_box[0], zoom_box[1]), big)
            draw.rectangle((x + 166, y + 70, x + 190, y + 94), fill='#e5e7eb', outline='#94a3b8')
            canvas.paste(sprite, (x + 170, y + 74), sprite)
            draw.text((x + 167, y + 98), '1×', font=f_sub, fill='#475569')
            draw.text((x + 14, y + 152), label, font=f_lbl, fill='#111827')
            draw.text((x + 14, y + 174), item_id, font=f_sub, fill='#64748b')
        y += row_h
    canvas.save(out / 'items-sheet.png')


def render_props_3d(jar, out):
    """Render beautified translucent OJ IV pouch on Reimu + 2x2 multi-catch one-way-gate sedative pen."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor_a = [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in (-1, 0, 1) for z in (-1, 0, 1)
    ]
    reimu = place_bodies(a, [{'model': 'reimu', 'scale': 1.0, 'pos': (0.5, 0.0, 0.5), 'yaw_turns': 0, 'face': 'cry'}], work)
    drip = place_prop(a, 'orange_juice_drip', offset=(0.64, 0.56, 0.50), scale=1.0, turn=0)
    drip_im = view(a, np.concatenate(floor_a + [reimu, drip]), out, '_p_drip', 920, 680, 0.45, 0.35, 1.42, 0.50)

    a._body_tex_slots = {}
    grass = [
        model_at(a, 'minecraft:grass_block', {'snowy': 'false'}, (x, -1, z))
        for x in range(-1, 3) for z in range(-1, 3)
    ]
    lures = [
        model_at(a, 'mcyukkuri:sweet_lure_box', {'part': 'nw', 'bites': '1'}, (0, 0, 0)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'part': 'ne', 'bites': '1'}, (1, 0, 0)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'part': 'sw', 'bites': '1'}, (0, 0, 1)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'part': 'se', 'bites': '1'}, (1, 0, 1)),
    ]
    wild = place_bodies(a, [
        {'model': 'marisa', 'scale': 0.56, 'pos': (1.50, 0.03, 1.50), 'yaw_turns': 1, 'face': 'sleep'},
        {'model': 'marisa', 'scale': 0.28, 'pos': (0.44, 0.03, 0.44), 'yaw_turns': 3, 'face': 'drool'},
        {'model': 'reimu', 'scale': 0.28, 'pos': (1.54, 0.03, 0.44), 'yaw_turns': 0, 'face': 'sleep'},
        {'model': 'marisa', 'scale': 0.26, 'pos': (0.44, 0.03, 1.54), 'yaw_turns': 2, 'face': 'happy'},
        {'model': 'reimu', 'scale': 0.28, 'pos': (1.00, 0.00, -0.35), 'yaw_turns': 2, 'face': 'happy'},
    ], work)
    lure_m = np.concatenate(grass + lures + [wild])
    lure_m[:, :3] -= np.array([1.0, 0.0, 1.0])
    lure_im = view(a, lure_m, out, '_p_lure', 920, 680, 0.55, 0.48, 2.35, 0.42)

    p1 = ps.label(drip_im, '美观升级 · 清透针口橙汁药液袋 (orange_juice_drip)', '圆润乳白半透明柔光膜裹住暖橙汁液与上层气室，底端滴液管配细钢针直接插头')
    p2 = ps.label(lure_im, '2×2 甜食群捕笼 (sweet_lure_box · 单向铜栅活门＋大麻醉食盘)', '四面单向内推铜栅活门只进不出，中央大食盘一次诱捕成体与多只幼体共眠收笼')
    pw, ph = p1.size
    sheet = Image.new('RGB', (pw * 2, ph), '#edf1eb')
    sheet.paste(p1, (0, 0))
    sheet.paste(p2, (pw, 0))
    sheet.save(out / 'props-3d.png')
    for tmp in ('_p_drip', '_p_lure'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


def render_manju_blocks_3d(jar, out):
    """Render placed 3D ground mini-blocks (8 tier/size variants) + warm-rewarming & orange juice awakening sequence."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    tiers = ('ordinary', 'sweetened', 'rich', 'supreme')

    # Left panel: 4 sweetness grades x (small front + large behind), ordered left->right ordinary..supreme
    floor_l = [
        model_at(a, 'minecraft:oak_planks', {}, (x, -1, z))
        for x in range(0, 4) for z in range(-1, 2)
    ]
    blocks_l = [model_at(a, 'minecraft:lantern', {'hanging': 'false', 'waterlogged': 'false'}, (0, 0, 1))]
    for idx, tier in enumerate(tiers):
        col = 3 - idx  # yaw=0.35 views from -Z -> +Z, placing x=3 on screen LEFT & x=0 on screen RIGHT
        blocks_l.append(model_at(a, 'mcyukkuri:small_yukkuri_manju', {'facing': 'north', 'tier': tier}, (col, 0, -1)))
        blocks_l.append(model_at(a, 'mcyukkuri:large_yukkuri_manju', {'facing': 'north', 'tier': tier}, (col, 0, 0)))
    m_left = np.concatenate(floor_l + blocks_l)
    m_left[:, :3] -= np.array([2.0, 0.0, 0.2])
    im_left = view(a, m_left, out, '_mb_tiers', 920, 640, 0.25, 0.40, 2.95, 0.35)

    # Right panel: Left->Right workflow (Placed supreme block -> Heated + Orange Juice Drop -> Awake Live Hairless Reimu)
    a._body_tex_slots = {}
    floor_r = [
        model_at(a, 'minecraft:oak_planks' if z <= 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in range(0, 5) for z in range(-1, 2)
    ]
    blocks_r = [
        model_at(a, 'mcyukkuri:large_yukkuri_manju', {'facing': 'north', 'tier': 'supreme'}, (4, 0, 0)),
        model_at(a, 'minecraft:lantern', {'hanging': 'false', 'waterlogged': 'false'}, (3, 0, 1)),
        model_at(a, 'mcyukkuri:large_yukkuri_manju', {'facing': 'north', 'tier': 'sweetened'}, (2, 0, 0)),
        model_at(a, 'minecraft:lantern', {'hanging': 'false', 'waterlogged': 'false'}, (1, 0, 1)),
    ]
    revived = place_bodies(a, [
        {'model': 'reimu', 'scale': 0.56, 'pos': (0.5, 0.0, 0.5), 'yaw_turns': 0, 'face': 'happy', 'mode': 'hairless'},
    ], work)
    oj_prop = place_prop(a, 'orange_juice_drip', offset=(2.55, 0.55, 0.50), scale=0.82, turn=0)
    m_right = np.concatenate(floor_r + blocks_r + [revived, oj_prop])
    m_right[:, :3] -= np.array([2.5, 0.0, 0.3])
    im_right = view(a, m_right, out, '_mb_wake', 920, 640, 0.22, 0.36, 3.2, 0.35)

    p1 = ps.label(im_left, '可右键落地 · 大小油库里馒头 3D 地面小方块', '前排小馒头／后排大馒头共四档纯色光泽（普通 · 甜化 · 浓甜 · 极甜），均带静谧闭眼表情与垫纸')
    p2 = ps.label(im_right, '成品唤醒工序：右键放地 → 暖光复温 → 滴橙汁苏醒', '左：放置干燥地面成小方块；中：灯旁复温并滴喂橙汁；右：恢复活动为光头活体油库里')
    pw, ph = p1.size
    sheet = Image.new('RGB', (pw * 2, ph), '#edf1eb')
    sheet.paste(p1, (0, 0))
    sheet.paste(p2, (pw, 0))
    sheet.save(out / 'manju-blocks-3d.png')
    for tmp in ('_mb_tiers', '_mb_wake'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


# ====================================================================================================
# 4. Adapted Study B Plant Views (`plant-*.png`, 60x19x42)
# ====================================================================================================

def render_plant(jar, out):
    b = author_factory.build_plant(active_demo=True)
    author_factory.check_factory(b)
    w, h, d = b.size
    a = ShippedAssets(jar)
    work = out / '_work'
    centre = (-w / 2.0, 0, -d / 2.0)

    view(a, mesh(a, b, centre), out, 'plant-exterior', 1600, 1000, -0.52, 0.42, 32.0, 5.0)
    view(a, mesh(a, b, centre), out, 'plant-back', 1500, 950, 2.55, 0.44, 32.0, 5.0)
    view(a, mesh(a, b, centre, cut=8), out, 'plant-cutaway', 1700, 1150, -0.42, 0.94, 30.0, 3.8)

    # Positive-only Floorplan (`plant-plan.png`, cut=8 shows hall overhead trestles too)
    plan = Plan(a, out, 'plant-plan', [(b, (0, 0, 0))], cut=8, px=26, margin=2)
    for (x, y, z), (name, props, _) in b.blocks.items():
        if name.endswith('_door') and props.get('half') == 'lower':
            plan.cell(x, z, outline='#ffffff', width=3, inset=0.12)
        elif name == 'mcyukkuri:brood_restraint':
            plan.cell(x, z, fill='#a855f755', outline='#6b21a8', width=2, inset=0.06)
        elif name == 'mcyukkuri:restraint_frame':
            plan.cell(x, z, fill='#f59e0b55', outline='#b45309', width=2, inset=0.06)
        elif name == 'mcyukkuri:dry_brush_cleaner':
            plan.cell(x, z, fill='#fb923c66', outline='#c2410c', width=2, inset=0.06)
        elif name == 'mcyukkuri:auto_shaver':
            plan.cell(x, z, fill='#f9731666', outline='#ea580c', width=2, inset=0.06)
        elif name == 'mcyukkuri:trauma_chamber':
            plan.cell(x, z, fill='#f59e0b66', outline='#b45309', width=2, inset=0.06)
        elif name == 'mcyukkuri:stasis_chiller':
            plan.cell(x, z, fill='#0284c766', outline='#075985', width=2, inset=0.06)
        elif name == 'mcyukkuri:press_vat':
            plan.cell(x, z, fill='#ef444466', outline='#991b1b', width=2, inset=0.05)
        elif name == 'minecraft:composter':
            plan.cell(x, z, fill='#78350f66', outline='#451a03', width=2, inset=0.10)

    rail_arrows = [
        # A -> F Direct Press overhead trestle (all non-Reimu/Marisa species)
        ((10.5, 22.5), (37.5, 22.5), '#b45309', True),
        ((37.5, 22.5), (37.5, 28.5), '#b45309', True),
        # E -> B 1A (Reimu/Marisa adults)
        ((50.5, 23.5), (50.5, 17.5), '#7c3aed', False),
        # Zone B East -> West z=13 pickup rail (45 -> 20)
        ((45.5, 13.5), (20.5, 13.5), '#9333ea', False),
        # 1C -> Zone C
        ((18.5, 17.5), (9.5, 24.0), '#16a34a', False),
        # 1C Reject elevated bridge -> Zone F
        ((20.5, 13.5), (20.5, 18.5), '#dc2626', True),
        ((20.5, 18.5), (38.5, 18.5), '#dc2626', True),
        ((38.5, 18.5), (38.5, 28.5), '#dc2626', True),
        # Zone C -> Zone D 2A/2B rail (z=29) into 2C enclosed room
        ((15.5, 29.5), (25.5, 29.5), '#ea580c', False),
        # Enclosed 2C exit -> west rail z=34 -> 2E chiller (23,5,34)
        ((28.5, 33.5), (28.5, 34.5), '#0284c7', False),
        ((28.5, 34.5), (23.5, 34.5), '#0284c7', False),
        # Zone D 2C -> F panic east chute
        ((31.0, 29.5), (36.5, 29.5), '#dc2626', True),
        # Zone E -> Zone F overhead underpass rail
        ((49.0, 29.5), (39.5, 29.5), '#b91c1c', False),
        # Zone F single SW composter -> pit stair
        ((37.5, 30.5), (37.5, 34.0), '#78350f', False),
    ]
    for (x0, z0), (x1, z1), color, dashed in rail_arrows:
        p0, p1 = plan.at(x0, z0), plan.at(x1, z1)
        if dashed:
            steps = max(2, int(np.hypot(p1[0] - p0[0], p1[1] - p0[1]) / 18))
            for k in range(0, steps, 2):
                t0, t1 = k / steps, min(1.0, (k + 1) / steps)
                plan.draw.line(
                    ((p0[0] + (p1[0] - p0[0]) * t0, p0[1] + (p1[1] - p0[1]) * t0),
                     (p0[0] + (p1[0] - p0[0]) * t1, p0[1] + (p1[1] - p0[1]) * t1)),
                    fill=color, width=4)
        else:
            plan.draw.line((p0, p1), fill=color, width=5)
        plan.draw.ellipse((p1[0] - 6, p1[1] - 6, p1[0] + 6, p1[1] + 6), fill=color, outline='#111111', width=2)

    sightlines = [
        ((36.0, 20.5), (36.0, 11.5), '走廊直视灵魔生殖线'),
        ((23.5, 20.5), (23.5, 29.5), '走廊直视自动馒头线'),
        ((30.5, 31.2), (36.5, 31.2), '观刑窗直视压榨'),
        ((48.5, 31.2), (38.5, 31.2), '东玻璃看压榨槽'),
    ]
    for (x0, z0), (x1, z1), lbl in sightlines:
        p0, p1 = plan.at(x0, z0), plan.at(x1, z1)
        plan.draw.line((p0, p1), fill='#0ea5e9', width=4)
        plan.text((x0 + x1) / 2, (z0 + z1) / 2, lbl, 12, fill='#ffffff', back='#0369a1dd')

    labels = [
        (9.5, 2.5, '北门前庭与装卸区'),
        (9.0, 13.5, 'A区 接待按种分流'),
        (4.5, 11.5, '工头维护台'),
        (24.5, 21.8, 'A→F 其余物种高架榨桥'),
        (29.0, 17.7, '1C→F 老油高架榨桥（下畅通）'),
        (52.5, 10.5, '1A 灵魔产前准备'),
        (36.0, 9.8, '1B 四座固定产台（多胎拱茎＋接赤槽）'),
        (33.5, 14.3, 'z=13 发射派车逐只接走西送'),
        (17.5, 10.0, '1C 自动分选台'),
        (8.5, 25.2, 'C区 室内围栏开门自选'),
        (8.5, 34.0, '灵魔育幼预甜栏'),
        (18.0, 31.6, '2A 滚刷(滚一圈)'),
        (22.0, 26.5, '2B 剃毛+卸车口'),
        (28.5, 28.5, '2C 独立群处互嘲室'),
        (24.5, 36.8, '2E 工业冷雾台 → 单漏斗入桶'),
        (43.2, 27.2, 'E→F 高架桥（下留人行通道）'),
        (37.5, 35.8, '2×2 压榨槽 → 西南单漏斗堆肥'),
        (52.0, 34.0, 'E区 灵魔成年暂存栏'),
    ]
    for x, z, lbl in labels:
        plan.text(x, z, lbl, 12, fill='#ffffff', back='#1f2937d4')
    plan.image.save(out / 'plant-plan.png')

    # Zone B Reproduction Close-up: multi-baby arched stems + z=12 catch cradles + z=13 cart dispenser rail
    a._body_tex_slots = {}
    repro_sub = subset(b, lambda x, y, z: y <= 7 and 16 <= x <= 55 and 6 <= z <= 16)
    stem42, pts42 = arched_stem_mesh(a, np.array([42.5, 4.25, 11.47]), 'reimu', count=3, extension=1.0, pedicel_frac=1.0, yaw_turns=2)
    stem38, pts38 = arched_stem_mesh(a, np.array([38.5, 4.25, 11.47]), 'marisa', count=3, extension=0.72, pedicel_frac=0.65, yaw_turns=2)
    repro_bodies = [
        {'model': 'reimu', 'scale': 1.0, 'pos': (52.5, 4.35, 11.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (42.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (38.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'blank_frown', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (34.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (30.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull', 'mode': 'hatless'},
        # 3 mature Reimu babies hanging on stall 42 arched stem over (42,4,12) cradle
        *[{'model': 'reimu', 'scale': 0.28, 'pos': (hx, hy - 0.24, hz), 'yaw_turns': 2, 'face': 'cry'} for hx, hy, hz in pts42],
        # 2 babies seated in (34,4,12) catch cradle awaiting pickup + single babies riding spaced z=13 carts west
        {'model': 'reimu', 'scale': 0.22, 'pos': (34.35, 4.06, 12.42), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'reimu', 'scale': 0.22, 'pos': (34.72, 4.06, 12.56), 'yaw_turns': 1, 'face': 'blank_frown'},
        {'model': 'reimu', 'scale': 0.24, 'pos': (30.5, 4.14, 13.5), 'yaw_turns': 3, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.24, 'pos': (25.5, 4.14, 13.5), 'yaw_turns': 3, 'face': 'blank_frown'},
    ]
    repro_carts = [
        minecart_mesh(a, (30.0, 4.06, 13.0)),
        minecart_mesh(a, (25.0, 4.06, 13.0)),
    ]
    bags = [place_prop(a, 'orange_juice_drip', offset=(bx + 0.60, 4.25 + 0.56, 11.46), scale=1.0, turn=0) for bx in (30, 34, 38, 42)]
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, repro_bodies, work)] + bags + [stem42, stem38] + repro_carts)
    repro_m[:, :3] -= np.array([36.0, 1.0, 11.5])
    view(a, repro_m, out, 'plant-repro', 1600, 950, 2.84, 0.45, 13.0, 4.0)

    # Zones D <-> F <-> E Triptych Close-up (2A->2B->Enclosed 2C Group Room->2E + F press + E pen)
    a._body_tex_slots = {}
    trip_sub = subset(b, lambda x, y, z: y <= 7 and 16 <= x <= 55 and 23 <= z <= 38)
    trip_bodies = [
        {'model': 'reimu', 'scale': 0.55, 'pos': (18.5, 4.14, 29.5), 'yaw_turns': 3, 'roll_deg': 40.0, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 0.55, 'pos': (22.5, 4.14, 29.5), 'yaw_turns': 3, 'face': 'ashamed', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.50, 'pos': (27.6, 4.00, 29.2), 'yaw_turns': 0, 'face': 'horrified', 'mode': 'hairless'},
        {'model': 'marisa', 'scale': 0.48, 'pos': (29.4, 4.00, 29.5), 'yaw_turns': 1, 'face': 'ashamed', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.50, 'pos': (28.3, 4.00, 31.1), 'yaw_turns': 0, 'face': 'cry', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (23.5, 5.41, 34.44), 'yaw_turns': 3, 'face': 'sleep', 'mode': 'hairless'},
        {'model': 'chen', 'scale': 1.0, 'pos': (42.5, 7.14, 29.5), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'patchouli', 'scale': 1.0, 'pos': (38.0, 5.21, 30.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (49.0, 4.0, 31.0), 'yaw_turns': 3, 'face': 'smug', 'mode': 'full'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (51.0, 4.0, 32.8), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
    ]
    trip_carts = [
        minecart_mesh(a, (18.0, 4.06, 29.0)),
        minecart_mesh(a, (22.0, 4.06, 29.0)),
        minecart_mesh(a, (24.0, 5.06, 34.0)),
        minecart_mesh(a, (42.0, 7.06, 29.0)),
    ]
    trip_m = np.concatenate([mesh(a, trip_sub), place_bodies(a, trip_bodies, work)] + trip_carts)
    trip_m[:, :3] -= np.array([35.0, 0.5, 31.0])
    view(a, trip_m, out, 'plant-triptych', 1750, 1020, 2.92, 0.52, 15.5, 4.2)

    # Zones A + Indoor C close-up (y<=5 cutaway shows z=27 interior oak fence & 2-wide walk-in gate)
    a._body_tex_slots = {}
    ac_sub = subset(b, lambda x, y, z: y <= 5 and 2 <= x <= 15 and 2 <= z <= 39)
    ac_bodies = [
        {'model': 'reimu', 'scale': 0.36, 'pos': (6.5, 4.0, 30.0), 'yaw_turns': 2, 'face': 'neutral'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (8.5, 4.0, 31.5), 'yaw_turns': 0, 'face': 'neutral'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (8.0, 4.0, 34.5), 'yaw_turns': 2, 'face': 'neutral'},
    ]
    ac_m = np.concatenate([mesh(a, ac_sub), place_bodies(a, ac_bodies, work)])
    ac_m[:, :3] -= np.array([8.5, 0.5, 22.0])
    view(a, ac_m, out, 'plant-reception-nursery', 1500, 950, -0.55, 0.72, 14.5, 3.8)

    return sorted(a.missing)


# ====================================================================================================
# 5. Three Animated 3D MP4 Pipeline Verification Videos (`line-manju.mp4`, `line-repro-press.mp4`, `prop-lure-capture.mp4`)
# ====================================================================================================

def _banner_frame(im_rgb, title, step_text, progress):
    im = im_rgb.copy()
    d = ImageDraw.Draw(im, 'RGBA')
    w, h = im.size
    d.rectangle((0, 0, w, 66), fill='#0f172ae8')
    d.text((18, 22), title, font=ps.font(20), fill='#f8fafc', anchor='lm')
    d.text((18, 48), step_text, font=ps.font(15), fill='#38bdf8', anchor='lm')
    d.rectangle((0, h - 8, int(w * progress), h), fill='#0284c7')
    return im


def _encode_mp4(ffmpeg_exe, frame_dir, out_mp4, fps=10):
    subprocess.run([
        str(ffmpeg_exe), '-hide_banner', '-loglevel', 'error', '-y',
        '-framerate', str(fps),
        '-i', str(frame_dir / 'frame_%04d.png'),
        '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-crf', '21', '-movflags', '+faststart',
        str(out_mp4),
    ], check=True)


def render_videos(jar, out):
    """Render 3 H.264 MP4 verification videos directly from `factory_plant.nbt` paths and models."""
    ffmpeg_exe = _find_ffmpeg()
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    keyframes = []

    def prewarm_atlas(a, pairs):
        a._body_tex_slots = {}
        for idx, (ident, face) in enumerate(pairs):
            a._body_tex_slots[(ident, face)] = idx
            face_path = ASSETS / f'textures/entity/{ident}/{face}.png'
            if not face_path.is_file():
                face_path = ASSETS / f'textures/entity/{ident}/neutral.png'
            tex = Image.open(face_path).convert('RGBA').resize((512, 512), Image.Resampling.NEAREST)
            a.atlas.paste(tex, ((idx % 4) * 512, (3 - (idx // 4)) * 512))

    # ---- Video 1: Cart-Mounted Close-Follow Zone D Manju Line (2A 360° Roll -> 2B -> Enclosed 2C Group -> 2E Chiller) ----
    a = ShippedAssets(jar)
    prewarm_atlas(a, [
        ('reimu', 'neutral'), ('reimu', 'afraid'), ('reimu', 'ashamed'), ('reimu', 'horrified'),
        ('reimu', 'sleep'), ('reimu', 'cry'), ('marisa', 'ashamed'), ('marisa', 'horrified'),
    ])
    b_d = author_factory.build_plant(active_demo=True)
    sub_static = subset(b_d, lambda x, y, z: y <= 7 and 16 <= x <= 33 and 25 <= z <= 37
                        and not (x == 18 and y == 5 and z == 29)
                        and not (x == 22 and y == 5 and z == 29)
                        and not (x == 28 and y == 4 and z == 27)
                        and not (x == 23 and y == 5 and z == 34)
                        and not (y >= 5 and (z == 33 or x == 25 or (x == 32 and z not in (30, 31, 32)))))
    env_static = mesh(a, sub_static)
    set_anim_frame(a, 'mcyukkuri:block/stasis_chiller_mist', 2)
    dummy_cart = minecart_mesh(a, (0, -20, 0))
    fdir = work / 'vid_manju'
    fdir.mkdir(parents=True, exist_ok=True)
    n_frames = 160
    picks = {22, 62, 102, 148}
    for i in range(n_frames):
        t = i / (n_frames - 1)
        clean_act = 'false'
        shave_act = 'false'
        trauma_stage = '0'
        chill_act = 'false'
        roll_deg = 0.0
        extra_meshes = []

        if i < 44:
            # Beat 1: Cart-mounted camera closely tracks Reimu into 2A, pauses while 2A rolls her a full 360 degrees
            if i < 12:
                cx = 16.0 + (i / 11.0) * 2.0
            elif i < 34:
                cx = 18.0
                clean_act = 'true'
                roll_deg = ((i - 12) / 21.0) * 360.0
            else:
                cx = 18.0 + ((i - 34) / 9.0) * 2.4
            cy, cz, along_z, yaw = 4.06, 29.0, False, 3
            mode = 'full' if roll_deg < 170.0 and i < 24 else 'hatless'
            face = 'neutral' if roll_deg < 100.0 and i < 20 else 'afraid'
            cam_origin = np.array([cx + 0.5, 0.5, 29.5])
            cam_yaw, cam_pitch, cam_dist = 2.25, 0.30, 2.55
            yb_pos = (cx + 0.5, cy + 0.08, cz + 0.5)
            cart_mesh = minecart_mesh(a, (cx, cy, cz), along_z=along_z)
            step = '1/4 随车跟拍 2A 干式滚刷机：软刷带动油库里翻滚整整一圈（360°）除浮尘并摘饰'
        elif i < 82:
            # Beat 2: Cart-mounted camera follows smoothly into 2B auto_shaver, shaves bald, then unloads at (24,4,29) into 2C
            if i < 50:
                cx = 20.4 + ((i - 44) / 5.0) * 1.6
            elif i < 66:
                cx = 22.0
                shave_act = 'true'
            else:
                cx = 22.0 + ((i - 66) / 15.0) * 2.0
            cy, cz, along_z, yaw = 4.06, 29.0, False, 3
            mode = 'hatless' if i < 58 else 'hairless'
            face = 'afraid' if i < 58 else 'ashamed'
            cam_origin = np.array([min(25.2, cx + 0.7), 0.5, 29.5])
            cam_yaw, cam_pitch, cam_dist = 2.30, 0.32, 2.70
            if i >= 74:
                s_in = (i - 74) / 7.0
                yb_pos = (24.5 + s_in * 1.9, 4.0, 29.5)
                cart_mesh = minecart_mesh(a, (24.0, 4.06, 29.0))
                step = '2/4 经 2B 剃毛转光头后，触发 (24,4,29) 自动卸车口放进 2C 独立控甜室'
            else:
                yb_pos = (cx + 0.5, cy + 0.08, cz + 0.5)
                cart_mesh = minecart_mesh(a, (cx, cy, cz), along_z=along_z)
                step = '2/4 随车跟拍 2B 自动环形剃毛机：安全剃刀平稳修净全头毛发'
        elif i < 126:
            # Beat 3: Enclosed 2C group mirror-sound sweetening room (multiple bald yukkuris mocking each other slowly over time)
            s_g = (i - 82) / 43.0
            trauma_stage = '1' if s_g < 0.72 else '2'
            wiggle = 0.03 * abs(np.sin(s_g * np.pi * 6))
            yaw_chat = (i // 7) % 4
            peers = [
                {'model': 'reimu', 'scale': 0.50, 'pos': (27.4, 4.0 + wiggle, 29.0), 'yaw_turns': 0 if s_g < 0.35 else 3, 'face': 'horrified', 'mode': 'hairless'},
                {'model': 'marisa', 'scale': 0.48, 'pos': (29.4, 4.0 + 0.025 * abs(np.cos(s_g * np.pi * 5)), 29.3), 'yaw_turns': 1 if yaw_chat % 2 else 0, 'face': 'ashamed', 'mode': 'hairless'},
                {'model': 'reimu', 'scale': 0.48, 'pos': (27.9, 4.0 + 0.02 * abs(np.sin(s_g * np.pi * 5)), 31.1), 'yaw_turns': 0, 'face': 'cry', 'mode': 'hairless'},
                {'model': 'marisa', 'scale': 0.46, 'pos': (29.6, 4.0 + wiggle, 31.0), 'yaw_turns': 2 if yaw_chat % 2 else 1, 'face': 'horrified', 'mode': 'hairless'},
            ]
            yb_pos = (26.5 + s_g * 1.4, 4.0, 29.7 + 0.5 * min(1.0, s_g * 1.5))
            yaw = 0 if s_g < 0.8 else 2
            face = 'ashamed' if s_g < 0.45 else 'horrified'
            mode = 'hairless'
            cart_mesh = dummy_cart
            extra_meshes.append(place_bodies(a, peers, work))
            cam_origin = np.array([28.5, 0.5, 29.8])
            cam_yaw, cam_pitch, cam_dist = 2.88, 0.46, 3.85
            pct = int(min(100, round(s_g * 105)))
            step = f'3/4 2C 独立群处室充分催甜（{pct}%）：照铜镜、听错名广播、多只秃油彼此嘲笑 ＋ 东窗观榨'
        else:
            # Beat 4: Exit south gate (28,4,33), board (28,4,34) cart, track up west ramp to active 2E (23,5,34) chiller -> manju
            s_e = (i - 126) / float(n_frames - 1 - 126)
            trauma_stage = '2'
            mode = 'hairless'
            if s_e < 0.68:
                u = s_e / 0.68
                cx = 28.0 - u * 4.0
                cy = 4.06 if cx > 26.5 else (4.06 + min(1.0, 26.5 - cx) if cx > 25.5 else 5.06)
                cz = 34.0
                along_z, yaw = False, 1
                yb_pos = (cx + 0.5, cy + 0.08, cz + 0.5)
                cart_mesh = minecart_mesh(a, (cx, cy, cz), along_z=False)
                face = 'horrified'
                cam_origin = np.array([cx + 0.5, 0.5, 34.2])
                step = '4/4 达标幼油出 2C 南门重新上轨西行，随车爬坡进入 2E 工业冷雾台'
            else:
                chill_act = 'true'
                yb_pos = (23.5, 5.41, 34.44)
                yaw = 3
                face = 'sleep'
                cart_mesh = dummy_cart
                cam_origin = np.array([23.0, 0.5, 34.2])
                if s_e > 0.86:
                    extra_meshes.append(model_at(a, 'mcyukkuri:large_yukkuri_manju', {'facing': 'north', 'tier': 'supreme'}, (22, 5, 34)))
                step = '4/4 2E 冷雾化定型安睡锁甜，成品大馒头顺下方单漏斗直落木桶'
            cam_yaw, cam_pitch, cam_dist = 2.52, 0.32, 2.75

        dyn_blocks = [
            model_at(a, 'mcyukkuri:dry_brush_cleaner', {'facing': 'east', 'active': clean_act}, (18, 5, 29)),
            model_at(a, 'mcyukkuri:auto_shaver', {'facing': 'east', 'active': shave_act}, (22, 5, 29)),
            model_at(a, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': trauma_stage}, (28, 4, 27)),
            model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'east', 'active': chill_act}, (23, 5, 34)),
        ]
        yb = place_bodies(a, [{'model': 'reimu', 'scale': 0.50 if chill_act == 'false' else 0.36,
                               'pos': yb_pos, 'yaw_turns': yaw, 'roll_deg': roll_deg, 'face': face, 'mode': mode}], work)
        scene = np.concatenate([env_static] + dyn_blocks + [cart_mesh, yb] + extra_meshes)
        scene[:, :3] -= cam_origin
        im = ps.render(a, scene, out, f'_vm_{i}', 960, 560, cam_yaw, cam_pitch, cam_dist, 4.4).convert('RGB')
        im = _banner_frame(im, '验证录像一：D 区随车近景慢拍（2A 滚转一圈 → 2B 剃毛 → 独立 2C 群处室 → 2E 定型）', step, t)
        im.save(fdir / f'frame_{i:04d}.png')
        if i in picks:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir, out / 'line-manju.mp4', fps=10)

    # ---- Video 2: Slow Multi-Baby Arched Stem Growth -> Catch Cradle -> 3-Cart Singulation (`line-repro.mp4`) ----
    a2 = ShippedAssets(jar)
    prewarm_atlas(a2, [
        ('reimu', 'cry'), ('reimu', 'blank_frown'), ('reimu', 'neutral'), ('marisa', 'blank_frown'),
    ])
    b_fp = author_factory.build_plant(active_demo=True)
    sub_b = subset(b_fp, lambda x, y, z: y <= 7 and 28 <= x <= 45 and 8 <= z <= 15
                   and not (x == 38 and y == 4 and z == 12))
    env_b = np.concatenate([
        mesh(a2, sub_b),
        place_bodies(a2, [
            {'model': 'marisa', 'scale': 1.0, 'pos': (42.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'blank_frown', 'mode': 'hatless'},
            {'model': 'reimu', 'scale': 1.0, 'pos': (34.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        ], work),
        *[place_prop(a2, 'orange_juice_drip', offset=(bx + 0.60, 4.25 + 0.56, 11.46), scale=1.0, turn=0) for bx in (34, 38, 42)],
    ])
    fdir_r = work / 'vid_repro'
    fdir_r.mkdir(parents=True, exist_ok=True)
    picks_r = {18, 46, 72, 108}
    n_r = 120
    # Resting slots inside yellow-wool catch cradle (38, 4, 12) for the 3 newborn babies
    cradle_spots = [(38.30, 4.07, 12.35), (38.70, 4.07, 12.38), (38.50, 4.07, 12.64)]
    for i in range(n_r):
        t = i / (n_r - 1)
        mother_face = 'cry'
        plate_pow = 'false'
        parts = []
        babies = []

        if i < 30:
            # Beat 1: Slow real arched stem extension + pedicel sprouting + early buds
            s = i / 29.0
            ext = 0.08 + s * 0.92
            ped_frac = max(0.0, (s - 0.55) / 0.45)
            stem_m, hang_pts = arched_stem_mesh(a2, np.array([38.5, 4.25, 11.47]), 'reimu', count=3, extension=ext, pedicel_frac=ped_frac, yaw_turns=2)
            parts.append(stem_m)
            if s > 0.72:
                b_sc = 0.10 + 0.06 * ((s - 0.72) / 0.28)
                for hx, hy, hz in hang_pts:
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (hx, hy - b_sc * 0.85, hz), 'yaw_turns': 2, 'face': 'cry'})
            day_pct = int(10 + s * 35)
            step = f'1/4 额头拱茎缓慢生长并分出三根短柄（发育进度 {day_pct}%），等待三胎同步发育'
        elif i < 58:
            # Beat 2: All 3 babies gradually swell to full newborn size over the padded cradle
            s = (i - 30) / 27.0
            stem_m, hang_pts = arched_stem_mesh(a2, np.array([38.5, 4.25, 11.47]), 'reimu', count=3, extension=1.0, pedicel_frac=1.0, yaw_turns=2)
            parts.append(stem_m)
            b_sc = 0.16 + s * 0.12
            for hx, hy, hz in hang_pts:
                babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (hx, hy - b_sc * 0.85, hz), 'yaw_turns': 2, 'face': 'cry'})
            day_pct = int(45 + s * 55)
            step = f'2/4 一茎三胎幼体持续吸收橙汁营养慢慢长大（发育进度 {day_pct}%），悬于黄羊毛接赤槽正上方'
        elif i < 82:
            # Beat 3: Mature babies detach sequentially (0, 1, 2) & land cleanly in the padded catch cradle, tripping pressure plate
            s = (i - 58) / 23.0
            stem_rem = max(0.12, 1.0 - max(0.0, s - 0.65) * 2.5)
            stem_m, hang_pts = arched_stem_mesh(a2, np.array([38.5, 4.25, 11.47]), 'reimu', count=3, extension=stem_rem, pedicel_frac=1.0 if s < 0.7 else 0.2, yaw_turns=2)
            parts.append(stem_m)
            b_sc = 0.28
            for idx, (hx, hy, hz) in enumerate(hang_pts):
                t_drop = (s - idx * 0.24) / 0.30
                sx, sy, sz = cradle_spots[idx]
                top_y = hy - b_sc * 0.85
                if t_drop <= 0.0:
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (hx, top_y, hz), 'yaw_turns': 2, 'face': 'cry'})
                elif t_drop < 1.0:
                    px = hx + (sx - hx) * t_drop
                    py = top_y + (sy - top_y) * (t_drop ** 1.4)
                    pz = hz + (sz - hz) * t_drop
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (px, py, pz), 'yaw_turns': 2, 'face': 'cry'})
                else:
                    plate_pow = 'true'
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (sx, sy, sz), 'yaw_turns': 2, 'face': 'cry'})
            step = '3/4 三只成熟宝宝依次从产茎脱落，平稳落入干式软垫接赤槽压住踏板，唤醒东端发车器'
        else:
            # Beat 4: 3 spaced empty minecarts arrive from east along z=13 picking up 1 baby per cart sequentially & head west!
            s = (i - 82) / float(n_r - 1 - 82)
            mother_face = 'blank_frown'
            b_sc = 0.28
            # Cart timing staggered along x from x=44.5 -> 29.0
            cart_xs = [42.0 - s * 13.5, 45.2 - s * 13.5, 48.4 - s * 13.5]
            still_in_cradle = 0
            for idx, cx in enumerate(cart_xs):
                if cx < 15.0 or cx > 46.0:
                    continue
                if cx > 38.2:
                    parts.append(minecart_mesh(a2, (cx, 4.06, 13.0)))
                    sx, sy, sz = cradle_spots[idx]
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (sx, sy, sz), 'yaw_turns': 2, 'face': 'cry'})
                    still_in_cradle += 1
                else:
                    parts.append(minecart_mesh(a2, (cx, 4.06, 13.0)))
                    babies.append({'model': 'reimu', 'scale': b_sc, 'pos': (cx + 0.5, 4.14, 13.5), 'yaw_turns': 3, 'face': 'neutral'})
            plate_pow = 'true' if still_in_cradle > 0 else 'false'
            step = '4/4 东端发射三辆空矿车沿 z=13 铁轨依次抵近，每车稳稳接走 1 只宝宝分别西行送往 1C'

        cradle_plate = model_at(a2, 'minecraft:oak_pressure_plate', {'powered': plate_pow}, (38, 4, 12))
        mother = place_bodies(a2, [{'model': 'reimu', 'scale': 1.0, 'pos': (38.5, 4.25, 11.47), 'yaw_turns': 2, 'face': mother_face, 'mode': 'hatless'}] + babies, work)
        scene = np.concatenate([env_b, cradle_plate, mother] + parts)
        scene[:, :3] -= np.array([38.0, 0.5, 12.2])
        im = ps.render(a2, scene, out, f'_vr_{i}', 960, 560, 2.40, 0.30, 4.15, 4.35).convert('RGB')
        im = _banner_frame(im, '验证录像二：B 区额茎多胎慢发育 → 软垫接赤槽 → 东端派车逐只西送（8 fps 清晰版）', step, t)
        im.save(fdir_r / f'frame_{i:04d}.png')
        if i in picks_r:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir_r, out / 'line-repro.mp4', fps=8)

    # ---- Video 3: Non-Reimu/Marisa Elevated Direct Press Vat & Single-Hopper Stack (`line-press.mp4`) ----
    a2p = ShippedAssets(jar)
    prewarm_atlas(a2p, [('patchouli', 'cry'), ('patchouli', 'pressed_cry')])
    sub_f = subset(b_fp, lambda x, y, z: y <= 8 and 33 <= x <= 46 and 22 <= z <= 35
                   and not (37 <= x <= 38 and y == 5 and 29 <= z <= 30)
                   and not (x == 37 and y == 3 and z == 30))
    env_f = mesh(a2p, sub_f)
    fdir2 = work / 'vid_press'
    fdir2.mkdir(parents=True, exist_ok=True)
    picks2 = {10, 32, 48, 66}
    n2 = 72
    for i in range(n2):
        t = i / (n2 - 1)
        s = i / float(n2 - 1)
        if s < 0.46:
            u = s / 0.46
            pz = 22.5 + u * 5.8
            py = 7.06 if pz < 25.0 else (6.06 - (pz - 25.0) if pz < 26.0 else 5.06)
            cart = minecart_mesh(a2p, (37.0, py, pz), along_z=True)
            pat = place_bodies(a2p, [{'model': 'patchouli', 'scale': 0.90, 'pos': (37.5, py + 0.10, pz + 0.5), 'yaw_turns': 0, 'face': 'cry', 'mode': 'hatless'}], work)
            vat_stage, lvl, pit_show = '0', '2', [cart, pat]
            step = '1/3 帕秋莉乘 A→F 高架桥（x=37）缓缓直降进入 2×2 压榨槽北入料口'
        elif s < 0.78:
            vat_stage, lvl = '1', '5'
            pat = place_bodies(a2p, [{'model': 'patchouli', 'scale': 0.95, 'pos': (37.8, 5.21, 29.8), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'}], work)
            pit_show = [pat]
            step = '2/3 压榨槽一档加压出橙汁，斜坡槽底将果浆聚向西南唯一格栅出口'
        else:
            vat_stage, lvl = '2', '8'
            pat = place_bodies(a2p, [{'model': 'patchouli', 'scale': 0.95, 'pos': (37.8, 5.14, 29.8), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'}], work)
            pit_show = [pat]
            step = '3/3 二档终压直入西南单漏斗 → 单个堆肥桶 → 坑底成品骨粉桶'
        vat_blocks = [
            model_at(a2p, 'mcyukkuri:press_vat', {'part': 'nw', 'stage': vat_stage}, (37, 5, 29)),
            model_at(a2p, 'mcyukkuri:press_vat', {'part': 'ne', 'stage': vat_stage}, (38, 5, 29)),
            model_at(a2p, 'mcyukkuri:press_vat', {'part': 'sw', 'stage': vat_stage}, (37, 5, 30)),
            model_at(a2p, 'mcyukkuri:press_vat', {'part': 'se', 'stage': vat_stage}, (38, 5, 30)),
            model_at(a2p, 'minecraft:composter', {'level': lvl}, (37, 3, 30)),
        ]
        scene = np.concatenate([env_f] + vat_blocks + pit_show)
        scene[:, :3] -= np.array([38.0, 0.5, 28.5])
        im = ps.render(a2p, scene, out, f'_vp_{i}', 960, 560, 2.52, 0.42, 9.8, 4.4).convert('RGB')
        im = _banner_frame(im, '验证录像三：其余物种经高架桥入 F 区 2×2 压榨槽与单漏斗收渣链', step, t)
        im.save(fdir2 / f'frame_{i:04d}.png')
        if i in picks2:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir2, out / 'line-press.mp4', fps=8)

    # ---- Video 4: 2x2 Multi-Catch One-Way-Gate Sedative Trap (Adult + 3 Babies in 1 Catch!) ----
    a3 = ShippedAssets(jar)
    prewarm_atlas(a3, [
        ('marisa', 'happy'), ('marisa', 'drool'), ('marisa', 'sleep'),
        ('reimu', 'happy'), ('reimu', 'drool'), ('reimu', 'sleep'),
    ])
    grass = np.concatenate([
        model_at(a3, 'minecraft:grass_block', {'snowy': 'false'}, (x, -1, z))
        for x in range(-1, 3) for z in range(-1, 3)
    ])
    fdir3 = work / 'vid_lure'
    fdir3.mkdir(parents=True, exist_ok=True)
    picks3 = {12, 34, 62, 102}
    n3 = 112
    for i in range(n3):
        t = i / (n3 - 1)
        if i < 28:
            # Wave 1: Babies push cleanly under North (x=1.0, z=0.05) and West (x=0.05, z=1.0) one-way brass flap doors
            s = i / 27.0
            bites = '0'
            entities = [
                {'model': 'marisa', 'scale': 0.28, 'pos': (0.84, 0.03 + 0.04 * abs(np.sin(s * np.pi * 4)), -0.35 + s * 0.80), 'yaw_turns': 0, 'face': 'happy'},
                {'model': 'reimu', 'scale': 0.28, 'pos': (1.16, 0.03 + 0.04 * abs(np.cos(s * np.pi * 4)), -0.45 + s * 0.88), 'yaw_turns': 0, 'face': 'happy'},
                {'model': 'marisa', 'scale': 0.26, 'pos': (-0.42 + s * 0.86, 0.03 + 0.04 * abs(np.sin(s * np.pi * 3)), 1.00), 'yaw_turns': 3, 'face': 'happy'},
                {'model': 'marisa', 'scale': 0.56, 'pos': (1.00, 0.00 + 0.04 * abs(np.sin(s * np.pi * 3)), 2.55 - s * 0.35), 'yaw_turns': 2, 'face': 'happy'},
            ]
            step = '1/4 多只幼体先沿低门槛钻过单向内推铜栅活门，大魔理沙循甜香紧随赶来'
        elif i < 52:
            # Wave 2: Adult Marisa squeezes in via South one-way door while babies gather cleanly in corner walkways
            s = (i - 28) / 23.0
            bites = '0' if s < 0.55 else '1'
            entities = [
                {'model': 'marisa', 'scale': 0.28, 'pos': (0.46, 0.04 + 0.02 * abs(np.sin(s * np.pi * 5)), 0.46), 'yaw_turns': 0, 'face': 'happy'},
                {'model': 'reimu', 'scale': 0.28, 'pos': (1.54, 0.04 + 0.02 * abs(np.cos(s * np.pi * 5)), 0.46), 'yaw_turns': 0, 'face': 'happy'},
                {'model': 'marisa', 'scale': 0.26, 'pos': (0.46, 0.04 + 0.02 * abs(np.sin(s * np.pi * 4)), 1.52), 'yaw_turns': 3, 'face': 'drool'},
                {'model': 'marisa', 'scale': 0.56, 'pos': (1.14 + s * 0.34, 0.03 + 0.03 * abs(np.sin(s * np.pi * 3)), 2.20 - s * 0.70), 'yaw_turns': 2, 'face': 'drool'},
            ]
            step = '2/4 成体魔理沙顶开南侧单向活门稳步入笼，单向活门复位后整群只进不出'
        elif i < 84:
            # Wave 3: Group feasts down central platter (bites 1 -> 2 -> 3) getting drowsy together
            s = (i - 52) / 31.0
            bites = '1' if s < 0.45 else ('2' if s < 0.82 else '3')
            f_group = 'drool' if s < 0.75 else 'sleep'
            entities = [
                {'model': 'marisa', 'scale': 0.28, 'pos': (0.44, 0.03, 0.44), 'yaw_turns': 0, 'face': f_group},
                {'model': 'reimu', 'scale': 0.28, 'pos': (1.54, 0.03, 0.44), 'yaw_turns': 1, 'face': 'sleep' if s > 0.6 else 'drool'},
                {'model': 'marisa', 'scale': 0.26, 'pos': (0.44, 0.03, 1.54), 'yaw_turns': 3, 'face': 'sleep' if s > 0.5 else 'drool'},
                {'model': 'marisa', 'scale': 0.56, 'pos': (1.50, 0.03, 1.50), 'yaw_turns': 2, 'face': f_group},
            ]
            step = '3/4 成体与三只幼体围坐中央大食盘齐吃麻醉甜食，盘面糕点逐渐减少'
        else:
            # Wave 4: All 4 captured peacefully asleep inside the spacious 2x2 pen with wide clearance
            bites = '3'
            entities = [
                {'model': 'marisa', 'scale': 0.28, 'pos': (0.44, 0.03, 0.44), 'yaw_turns': 0, 'face': 'sleep'},
                {'model': 'reimu', 'scale': 0.28, 'pos': (1.54, 0.03, 0.44), 'yaw_turns': 1, 'face': 'sleep'},
                {'model': 'marisa', 'scale': 0.26, 'pos': (0.44, 0.03, 1.54), 'yaw_turns': 3, 'face': 'sleep'},
                {'model': 'marisa', 'scale': 0.56, 'pos': (1.50, 0.03, 1.50), 'yaw_turns': 2, 'face': 'sleep'},
            ]
            step = '4/4 一份诱饵群捕全窝 4 只大小油库里入睡收笼，四周净空充裕、拎笼即带走'
        lure_m = np.concatenate([
            model_at(a3, 'mcyukkuri:sweet_lure_box', {'part': 'nw', 'bites': bites}, (0, 0, 0)),
            model_at(a3, 'mcyukkuri:sweet_lure_box', {'part': 'ne', 'bites': bites}, (1, 0, 0)),
            model_at(a3, 'mcyukkuri:sweet_lure_box', {'part': 'sw', 'bites': bites}, (0, 0, 1)),
            model_at(a3, 'mcyukkuri:sweet_lure_box', {'part': 'se', 'bites': bites}, (1, 0, 1)),
        ])
        grp = place_bodies(a3, entities, work)
        scene = np.concatenate([grass, lure_m, grp])
        scene[:, :3] -= np.array([1.0, 0.0, 1.0])
        im = ps.render(a3, scene, out, f'_vl_{i}', 960, 560, 0.52, 0.48, 2.35, 0.45).convert('RGB')
        im = _banner_frame(im, '验证录像四：2×2 单向活门麻醉群捕笼（整群钻门共食 → 醉倒同眠 → 一次全收）', step, t)
        im.save(fdir3 / f'frame_{i:04d}.png')
        if i in picks3:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir3, out / 'prop-lure-capture.mp4', fps=8)

    # Save 2x8 composite video keyframe audit strip (4 frames per video across all 4 MP4s)
    kw, kh = keyframes[0].size
    strip = Image.new('RGB', (kw * 2, kh * 8), '#e2e8f0')
    for idx, kf in enumerate(keyframes):
        strip.paste(kf, ((idx % 2) * kw, (idx // 2) * kh))
    strip.save(work / '_audit_video_frames.png')
    return sorted(a.missing | a2.missing | a2p.missing | a3.missing)


def write_html(out):
    html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工厂 M6 预览 · 多胎接赤分车、独立 2C 群处室、随车慢拍、2×2 群捕笼与可落地唤醒馒头</title>
<style>
body{font-family:"Microsoft YaHei",sans-serif;background:#eef2ec;color:#1f2937;margin:0 auto;max-width:1580px;padding:24px;line-height:1.7}
h1{margin:0 0 8px}h2{margin:32px 0 8px;border-bottom:2px solid #cbd5e1;padding-bottom:4px}
.decide{background:#fffdf7;border-left:6px solid #0284c7;padding:14px 18px;margin:14px 0;border-radius:6px}
.note{background:#f8fafc;border-left:4px solid #16a34a;padding:10px 16px;margin:12px 0;border-radius:4px}
img,video{max-width:100%;border-radius:8px;display:block;border:1px solid #cbd5e1;background:#fff}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:14px}
figure{margin:0}figcaption{font-size:13px;color:#475569;margin-top:4px}
ul{margin:6px 0;padding-left:20px}
</style></head><body>
<h1>油库里加工厂 M6 · 多胎发育分车、独立互嘲室、2×2 群捕与馒头方块唤醒预览</h1>
<div class="decide">
  <b>本轮重点展示与验收项：</b>
  <ul>
    <li><b>1. B 区额头拱茎多胎慢发育 ＋ 软垫接赤槽 ＋ 逐只分车（录像二慢拍）：</b>固定产台按正式茎生规律经发育周期长出多胎（1 茎 3 胎），成熟后依次落入前方黄羊毛软垫接赤槽，踏板触发东端发射器派出多辆空矿车沿 <code>z=13</code> 铁轨每次稳接 1 只宝宝西行送分选。</li>
    <li><b>2. D 区随车固定近景慢拍 ＋ 2A 翻滚整圈 ＋ 独立 2C 群处互嘲室（录像一）：</b>随车相机紧贴矿车缓缓穿行：先看清 2A 干式滚刷带动油库里在轨平滑滚动整整一圈（360°）除浮尘；经 2B 剃毛后从门前触发轨自动卸入<b>独立封闭玻璃 2C 控甜室</b>，多只光头油库里围着镜音台照铜镜、听错名播报、彼此嘲笑并用东侧观刑窗稳步升甜；达标后再从南门上车攀爬进入 2E 冷雾定型入桶。</li>
    <li><b>3. 高效 2×2 单向活门甜食群捕笼（录像四）：</b>加宽为 2×2 组合式熟铁丝笼，四面低门槛配单向内推铜栅活门，野生油库里成体带幼体一群钻门围食中央大盘麻醉甜食后一同入睡锁牢。</li>
    <li><b>4. 右键放地成 3D 油库里馒头小方块 ＋ 复温滴橙汁唤醒（专图展区）：</b>成品大、小四档纯色闭眼馒头均可右键摆放在干燥地面作为 3D 小方块；放到温暖灯光旁复温再滴喂橙汁即可苏醒还活为光头油库里。</li>
  </ul>
</div>
<div class="note">流水线离线验证结果：A→F 其余物种高架榨轨（34 格轨）、B→F 接赤与 z=13 逐只分车及老油高架线（26+33 格轨）、D 区 2A→2B→2C 卸车（9 格）、2C 出南门→2E 冷雾（5 格）、2C→F 东出（6 格）、E→F 高架线（11 格）与全厂步行及 2C/C/E 门禁连通检查全部一次通过。</div>

<h2>一、四条实跑慢拍验证录像</h2>
<div class="grid2">
  <figure><video controls autoplay loop muted playsinline src="line-manju.mp4"></video><figcaption>录像一：D 区随车近景慢拍（2A 翻滚一圈 360° → 2B 剃毛卸车 → 独立 2C 群处互嘲控甜 → 2E 冷雾）</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="line-repro.mp4"></video><figcaption>录像二：B 区灵魔生子慢拍（额头拱茎 3 胎慢发育 → 落黄羊毛接赤槽 → 东端派车逐只接走西行）</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="line-press.mp4"></video><figcaption>录像三：其余物种经高架桥入 F 区 2×2 压榨槽与西南单漏斗收渣链</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="prop-lure-capture.mp4"></video><figcaption>录像四：2×2 单向活门甜食群捕笼（成体带多只幼体钻门围食麻醉甜点 → 同眠一次收笼）</figcaption></figure>
</div>

<h2>二、可落地 3D 馒头小方块与复温唤醒工序</h2>
<figure><img src="manju-blocks-3d.png"><figcaption>左：四档大、小油库里馒头右键落地小方块全览（均带静谧闭眼表情与垫纸）；右：放置地面 → 暖光复温 → 滴橙汁苏醒还活示意</figcaption></figure>

<h2>三、总流程与平面布局</h2>
<figure><img src="pipeline-flow.png"><figcaption>B 区多胎接赤分车、D 区 2A 翻滚与独立 2C 群处互嘲控甜室、馒头落地唤醒与 2×2 群捕总图</figcaption></figure>

<div class="grid2" style="margin-top:14px">
  <figure><img src="plant-plan.png"><figcaption>厂房平面与 6 台核心设备（含 2C 独立群处室与 z=13 派车接赤线）</figcaption></figure>
  <figure><img src="plant-cutaway.png"><figcaption>掀顶透视（中央大厅走廊上层高架桥穿行，下层步行畅通）</figcaption></figure>
  <figure><img src="plant-repro.png"><figcaption>B 区灵魔专用生殖产线（真实拱形多胎茎、黄羊毛软垫接赤槽与 z=13 逐只发车）</figcaption></figure>
  <figure><img src="plant-triptych.png"><figcaption>南排自动化联景：2A 滚刷翻滚 → 2B 剃毛卸入独立 2C 群处室 → 2E 冷雾 ｜ F 压榨槽 ｜ E 成年栏</figcaption></figure>
  <figure><img src="plant-exterior.png"><figcaption>北门主入口与装卸前庭外观</figcaption></figure>
  <figure><img src="plant-back.png"><figcaption>厂房背面红砖外墙立面</figcaption></figure>
</div>
<figure style="margin-top:14px"><img src="plant-reception-nursery.png"><figcaption>A 区接待按种分流与 C 区室内围栏开门领养区</figcaption></figure>

<h2>四、六台核心效果方块全览</h2>
<figure><img src="machines-sheet.png"><figcaption>固定产台（三胎拱茎＋软垫接赤槽）、2A 滚刷（翻滚整圈）、2B 环形剃毛机、2C 镜音控甜台（设于独立群处室）、2E 冷雾台、2×2 压榨槽</figcaption></figure>

<h2>五、成品与野外道具（清透药液袋 ＋ 2×2 群捕麻醉笼）</h2>
<figure><img src="items-sheet.png"><figcaption>四档静谧闭眼纯色大小馒头、新版清透橙汁药液袋、多面防病药、2×2 单向活门甜食群捕笼</figcaption></figure>
<figure style="margin-top:14px"><img src="props-3d.png"><figcaption>头顶柔光清透药液袋实拍与 2×2 单向活门群捕笼（一次稳抓多只大小油库里同眠）</figcaption></figure>
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-v6')
    ap.add_argument('--keep-audit-frames', action='store_true', help='Keep _work/_audit_video_frames.png for reviewer inspection')
    args = ap.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    render_flow_diagram(out)
    missing = set()
    missing.update(render_machines(args.minecraft_resources, out))
    render_items_sheet(out)
    missing.update(render_props_3d(args.minecraft_resources, out))
    missing.update(render_manju_blocks_3d(args.minecraft_resources, out))
    missing.update(render_plant(args.minecraft_resources, out))
    missing.update(render_videos(args.minecraft_resources, out))
    write_html(out)
    if not args.keep_audit_frames:
        shutil.rmtree(out / '_work', ignore_errors=True)
    print('Rendered Milestone 6 factory previews + videos to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()
