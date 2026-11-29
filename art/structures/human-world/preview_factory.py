"""Final offline preview renderer for the redesigned Yukkuri Processing Plant (Study B, 3 effect blocks, §9 items & 3D props).

Reads exclusively from shipped `src/main/resources/` files (zero draft overrides).
Writes PNGs, animated GIF, and `index.html` to `F:/yukkuri/.local/previews/factory-final/`
(or `$MCYUKKURI_PREVIEWS/factory-final`).
"""
from pathlib import Path
from types import SimpleNamespace
import argparse
import io
import json
import os
import shutil
import subprocess
import sys
import numpy as np
from PIL import Image, ImageDraw, ImageOps

HERE = Path(__file__).resolve().parent
WORKTREE_ROOT = HERE.parents[2]
sys.path.insert(0, str(HERE))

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
process.exit(0);
"""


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
    if not target.is_file():
        subprocess.run(['node', str(script), str(WORKTREE_ROOT), ident, str(scale), str(target)], check=True)
    v = np.frombuffer(target.read_bytes(), dtype='<f4').reshape(-1, 8).astype(float)
    return v[:, :3], v[:, 3:5], v[:, 5:8]


def place_bodies(a, bodies_spec, work):
    out = []
    tex_slots = {}
    for entry in bodies_spec:
        ident = entry['model']
        scale = float(entry['scale'])
        x, y, z = entry['pos']
        turn = int(entry.get('yaw_turns', 0)) % 4
        face = entry.get('face', 'neutral')
        v, uv, n = core_body(ident, scale, work)
        v = v / 16.0
        for _ in range(turn):
            v = np.c_[-v[:, 2], v[:, 1], v[:, 0]]
            n = np.c_[-n[:, 2], n[:, 1], n[:, 0]]
        v = v + [x, y, z]
        tex_key = (ident, face)
        if tex_key not in tex_slots:
            idx = len(tex_slots) % 8
            tex_slots[tex_key] = idx
            face_path = ASSETS / f'textures/entity/{ident}/{face}.png'
            if not face_path.is_file():
                face_path = ASSETS / f'textures/entity/{ident}/neutral.png'
            tex = Image.open(face_path).convert('RGBA').resize((512, 512), Image.Resampling.NEAREST)
            ox = (idx % 4) * 512
            oy = 1536 if idx < 4 else 1024
            a.atlas.paste(tex, (ox, oy))
        else:
            idx = tex_slots[tex_key]
            ox = (idx % 4) * 512
            oy = 1536 if idx < 4 else 1024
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


def subset(b, keep):
    return SimpleNamespace(blocks={p: v for p, v in b.blocks.items() if keep(*p)})


def model_at(a, block_name, props_dict, pos):
    v = a.block(block_name, tuple(sorted(props_dict.items()))).copy()
    if len(v):
        v[:, :3] += pos
    return v


def render_machines(jar, out):
    """Render the 3 shipped core effect blocks + press_vat_item + existing restraint_frame."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor = lambda x0, z0, x1, z1: [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)
    ]

    # 1. Brood Restraint (empty vs occupied) + vanilla rail track in front + restraint_frame ref
    brood_blocks = (
        [model_at(a, 'mcyukkuri:restraint_frame', {'occupied': 'false'}, (-2, 0, 0)),
         model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'false'}, (0, 0, 0)),
         model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'true'}, (2, 0, 0))]
        + [model_at(a, 'minecraft:powered_rail' if x % 2 == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x % 2 == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 1))
           for x in (-1, 0, 1, 2, 3)]
        + floor(-3, -1, 3, 2)
    )
    breeder = place_bodies(a, [{'model': 'marisa', 'scale': 1.0, 'pos': (2.5, 0.625, 0.45), 'yaw_turns': 2, 'face': 'blank_frown'}], work)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder]), out, '_m_brood', 960, 620, 2.65, 0.42, 2.7, 0.75)

    # 2. Stasis Chiller (idle vs active) + vanilla blue_ice + hopper + chest + Reimu child
    set_anim_frame(a, 'mcyukkuri:block/stasis_chiller_mist', 2)
    chiller_blocks = (
        [model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'north', 'active': 'false'}, (-2, 0, 0)),
         model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'north', 'active': 'true'}, (0, 0, 0)),
         model_at(a, 'minecraft:blue_ice', {}, (0, 0, 1)),
         model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'east'}, (1, 0, 1)),
         model_at(a, 'minecraft:chest', {'facing': 'north', 'type': 'single', 'waterlogged': 'false'}, (2, 0, 1)),
         model_at(a, 'minecraft:detector_rail', {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'}, (1, 0, 0))]
        + floor(-3, -1, 3, 2)
    )
    child_chilled = place_bodies(a, [{'model': 'reimu', 'scale': 0.55, 'pos': (0.5, 0.42, 0.5), 'yaw_turns': 0, 'face': 'cold'}], work)
    chiller_im = view(a, np.concatenate(chiller_blocks + [child_chilled]), out, '_m_chiller', 960, 620, 0.45, 0.45, 2.6, 0.65)

    # 3. 2x2 Press Vat (stage 1 slow sanction + stage 2 crush) + composter
    vat_blocks = []
    for (dx, dz), part in {(-2, 0): 'nw', (-1, 0): 'ne', (-2, 1): 'sw', (-1, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '1'}, (dx, 0, dz)))
    for (dx, dz), part in {(1, 0): 'nw', (2, 0): 'ne', (1, 1): 'sw', (2, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '2'}, (dx, 0, dz)))
    vat_blocks.append(model_at(a, 'minecraft:composter', {'level': '8'}, (1, 0, 2)))
    vat_blocks += floor(-3, -1, 3, 2)
    victim = place_bodies(a, [{'model': 'alice', 'scale': 1.0, 'pos': (-1.0, 3 / 16, 1.0), 'yaw_turns': 2, 'face': 'cry'}], work)
    vat_im = view(a, np.concatenate(vat_blocks + [victim]), out, '_m_vat', 960, 620, 2.55, 0.48, 3.1, 0.85)

    # 4. press_vat_item miniature + resting stage 0 vat
    item_v = a.faces('mcyukkuri:block/press_vat_item').copy()
    item_v[:, :3] += (-0.5, 0, -0.5)
    stage0_blocks = [
        model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '0'}, (1 + dx, 0, dz - 0.5))
        for (dx, dz), part in {(0, 0): 'nw', (1, 0): 'ne', (0, 1): 'sw', (1, 1): 'se'}.items()
    ] + floor(-2, -1, 3, 2)
    item_im = view(a, np.concatenate([item_v] + stage0_blocks), out, '_m_item', 960, 620, 2.55, 0.48, 2.6, 0.65)

    panels = [
        ps.label(brood_im, '1. 固定产台 (brood_restraint) ＋ 复用仰卧固定台', '左：既有仰卧固定台(1A) ｜ 中/右：空台与在产固定台(1B)＋原版铁轨'),
        ps.label(chiller_im, '2. 假死定型台 (stasis_chiller) ＋ 原版蓝冰/漏斗', '左：待机 ｜ 中：冷雾定型中(灵梦子油) ＋ 蓝冰/原版漏斗入成品箱'),
        ps.label(vat_im, '3. 2×2 敞口压榨槽 (press_vat) 1档/2档', '左：1档缓压吊命制裁 ｜ 右：2档终压粉碎出渣入原版堆肥桶'),
        ps.label(item_im, '4. 压榨槽物品缩微模型 (press_vat_item) ＋ 0档停机', '左：物品栏缩微模型 ｜ 右：0档抬起停机态'),
    ]
    pw, ph = panels[0].size
    sheet = Image.new('RGB', (pw * 2, ph * 2), '#edf1eb')
    for idx, im in enumerate(panels):
        sheet.paste(im, ((idx % 2) * pw, (idx // 2) * ph))
    sheet.save(out / 'machines-sheet.png')
    for tmp in ('_m_brood', '_m_chiller', '_m_vat', '_m_item'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


def render_items_sheet(out):
    """Render 1x and 8x pixel art comparison of all 11 new item sprites + 3 existing reference items."""
    groups = [
        ('小油库里馒头（四档甜度 · 16 tick 速食）', [
            ('small_yukkuri_manju', '普通档'),
            ('small_yukkuri_manju_sweetened', '甜化档'),
            ('small_yukkuri_manju_rich', '浓甜档'),
            ('small_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('大油库里馒头（四档甜度 · 主力食粮）', [
            ('large_yukkuri_manju', '普通档'),
            ('large_yukkuri_manju_sweetened', '甜化档'),
            ('large_yukkuri_manju_rich', '浓甜档'),
            ('large_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('新增标准通用道具 vs 既有道具风格对照', [
            ('orange_juice_drip', '橙汁点滴(新)'),
            ('anti_non_yukkuri_medicine', '防非油症药(新)'),
            ('sweet_lure_box', '甜食诱饵盒(新)'),
            ('orange_juice', '橙汁(既有)'),
            ('stimulant', '兴奋药(既有)'),
            ('mold_remover', '除霉剂(既有)'),
        ]),
    ]
    cols = max(len(items) for _, items in groups)
    cell_w, row_h = 220, 210
    header_h = 36
    w = 48 + cols * cell_w
    h = 40 + len(groups) * (header_h + row_h)
    canvas = Image.new('RGB', (w, h), '#f2f4ef')
    draw = ImageDraw.Draw(canvas)
    f_head = ps.font(22)
    f_lbl = ps.font(16)
    f_sub = ps.font(13)

    y = 20
    for title, items in groups:
        draw.text((24, y), title, font=f_head, fill='#1f2937')
        y += header_h
        for i, (item_id, label) in enumerate(items):
            x = 24 + i * cell_w
            draw.rounded_rectangle((x, y, x + cell_w - 14, y + row_h - 14), radius=10, fill='#ffffff', outline='#cbd5e1', width=2)
            sprite = Image.open(ASSETS / f'textures/item/{item_id}.png').convert('RGBA')
            # Checkerboard backdrop for 8x zoom
            zoom_box = (x + 20, y + 16, x + 20 + 128, y + 16 + 128)
            for cy in range(8):
                for cx in range(8):
                    c = '#e5e7eb' if (cx + cy) % 2 == 0 else '#f3f4f6'
                    draw.rectangle((zoom_box[0] + cx * 16, zoom_box[1] + cy * 16,
                                    zoom_box[0] + (cx + 1) * 16, zoom_box[1] + (cy + 1) * 16), fill=c)
            big = sprite.resize((128, 128), Image.Resampling.NEAREST)
            canvas.paste(big, (zoom_box[0], zoom_box[1]), big)
            # 1x actual size preview next to it
            draw.rectangle((x + 162, y + 70, x + 186, y + 94), fill='#e5e7eb', outline='#94a3b8')
            canvas.paste(sprite, (x + 166, y + 74), sprite)
            draw.text((x + 163, y + 98), '1×', font=f_sub, fill='#475569')
            draw.text((x + 16, y + 152), label, font=f_lbl, fill='#111827')
            draw.text((x + 16, y + 174), item_id, font=f_sub, fill='#64748b')
        y += row_h
    canvas.save(out / 'items-sheet.png')


def render_props_3d(jar, out):
    """Render 3D head-mounted orange_juice_drip on Reimu + 4-stage placed sweet_lure_box."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor_a = [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in (-1, 0, 1) for z in (-1, 0, 1)
    ]
    reimu = place_bodies(a, [{'model': 'reimu', 'scale': 1.0, 'pos': (0.5, 0.0, 0.5), 'yaw_turns': 0, 'face': 'cry'}], work)
    drip = place_prop(a, 'orange_juice_drip', offset=(0.66, 0.52, 0.52), scale=1.0, turn=0)
    drip_im = view(a, np.concatenate(floor_a + [reimu, drip]), out, '_p_drip', 920, 680, 0.45, 0.35, 1.45, 0.55)

    grass = [
        model_at(a, 'minecraft:grass_block', {'snowy': 'false'}, (x, -1, z))
        for x in range(-2, 4) for z in range(-1, 3)
    ]
    lures = [
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': str(b_idx)}, (1.5 - b_idx, 0, 0.5))
        for b_idx in range(4)
    ]
    approacher = place_bodies(a, [{'model': 'marisa', 'scale': 0.55, 'pos': (2.0, 0.0, -0.40), 'yaw_turns': 2, 'face': 'drool'}], work)
    lure_im = view(a, np.concatenate(grass + lures + [approacher]), out, '_p_lure', 920, 680, 0.25, 0.48, 2.3, 0.35)

    p1 = ps.label(drip_im, '橙汁点滴 3D 头部挂件 (orange_juice_drip)', '插入成年灵梦头顶偏侧，带熟铁挂钩、倒置玻璃瓶与滴液管')
    p2 = ps.label(lure_im, '甜食诱饵盒地上 4 档食用态 (sweet_lure_box bites=0..3)', '左起满盒(0口)→吃1口→吃2口→空盒底(3口)，子油魔理沙被吸引靠近')
    pw, ph = p1.size
    sheet = Image.new('RGB', (pw * 2, ph), '#edf1eb')
    sheet.paste(p1, (0, 0))
    sheet.paste(p2, (pw, 0))
    sheet.save(out / 'props-3d.png')
    for tmp in ('_p_drip', '_p_lure'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


def render_plant(jar, out):
    b = author_factory.build_plant(active_demo=True)
    author_factory.check_factory(b)
    w, h, d = b.size
    a = ShippedAssets(jar)
    work = out / '_work'
    centre = (-w / 2.0, 0, -d / 2.0)

    view(a, mesh(a, b, centre), out, 'plant-exterior', 1600, 1000, -0.52, 0.42, 35.0, 4.5)
    view(a, mesh(a, b, centre), out, 'plant-back', 1500, 950, 2.55, 0.44, 35.0, 4.5)
    view(a, mesh(a, b, centre, cut=7), out, 'plant-cutaway', 1700, 1150, -0.42, 0.85, 33.0, 3.0)

    # Floorplan with zones, rail tracks, sightlines, and doors
    plan = Plan(a, out, 'plant-plan', [(b, (0, 0, 0))], cut=5, px=24, margin=2)
    for (x, y, z), (name, props, _) in b.blocks.items():
        if name.endswith('_door') and props.get('half') == 'lower':
            plan.cell(x, z, outline='#ffffff', width=3, inset=0.12)
        elif name == 'mcyukkuri:brood_restraint':
            plan.cell(x, z, fill='#a855f755', outline='#6b21a8', width=2, inset=0.06)
        elif name == 'mcyukkuri:restraint_frame':
            plan.cell(x, z, fill='#f59e0b55', outline='#b45309', width=2, inset=0.06)
        elif name == 'mcyukkuri:stasis_chiller':
            plan.cell(x, z, fill='#38bdf866', outline='#0369a1', width=2, inset=0.06)
        elif name == 'mcyukkuri:press_vat':
            plan.cell(x, z, fill='#ef444466', outline='#991b1b', width=2, inset=0.05)

    rail_arrows = [
        ((28.5, 12.5), (50.5, 12.5), '#9333ea', False),
        ((51.5, 13.0), (48.5, 29.0), '#dc2626', True),
        ((17.5, 31.5), (20.5, 31.5), '#16a34a', False),
        ((20.5, 31.5), (33.5, 31.5), '#ea580c', False),
        ((33.5, 31.5), (33.5, 35.5), '#ea580c', False),
        ((33.5, 35.5), (30.5, 35.5), '#ea580c', False),
        ((34.5, 30.5), (41.5, 30.8), '#dc2626', True),
        ((50.5, 31.5), (44.0, 31.5), '#dc2626', False),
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
        ((36.5, 21.5), (36.5, 11.5), '平视区B生殖线'),
        ((27.5, 21.5), (27.5, 31.5), '平视区D馒头线'),
        ((43.0, 21.5), (43.0, 32.0), '平视区F压榨槽'),
        ((33.5, 32.0), (41.0, 32.0), 'D<->F 可开合威慑窗'),
        ((51.5, 32.5), (44.0, 32.5), 'F<->E 常开玻璃'),
    ]
    for (x0, z0), (x1, z1), lbl in sightlines:
        p0, p1 = plan.at(x0, z0), plan.at(x1, z1)
        plan.draw.line((p0, p1), fill='#0ea5e9', width=4)
        plan.text((x0 + x1) / 2, (z0 + z1) / 2, lbl, 12, fill='#ffffff', back='#0369a1dd')

    labels = [
        (12.5, 2.8, '北面装卸前庭·双车门'),
        (13.5, 13.5, '区A 接待与检疫 (7×8干地)'),
        (9.0, 12.0, '工头柜台'),
        (39.0, 21.5, '中央大操作大厅 (6格宽直视全线)'),
        (22.5, 10.5, '1A 预处理·仰卧台'),
        (36.5, 10.2, '1B 固定产台×4'),
        (39.0, 13.8, '原版铁轨 23格东行'),
        (55.5, 12.0, '初筛分流道岔'),
        (12.0, 34.0, '区C 幼体缓冲栏 (隔音)'),
        (2.8, 35.0, '领养放归草坪院'),
        (21.5, 29.2, '2A 去饰洗'),
        (26.5, 29.2, '2B 全剃(仅灵/魔)'),
        (32.5, 28.5, '2C 控甜·营火'),
        (29.8, 38.0, '2D 假死台·蓝冰·漏斗'),
        (47.0, 29.5, '区F 原版铁轨+激活轨'),
        (42.5, 34.5, '2×2压榨槽 · 堆肥桶'),
        (55.5, 35.5, '区E 成油分选缓冲栏 (无废料桶)'),
    ]
    for x, z, lbl in labels:
        plan.text(x, z, lbl, 13, fill='#ffffff', back='#1f2937d4')
    plan.image.save(out / 'plant-plan.png')

    # Zone B Reproduction Close-up (1A restraint_frame + 1B 4x brood_restraint + vanilla rail + babies)
    repro_sub = subset(b, lambda x, y, z: y <= 6 and 19 <= x <= 55 and 6 <= z <= 16)
    repro_bodies = [
        {'model': 'chen', 'scale': 1.0, 'pos': (21.5, 0.35, 11.5), 'yaw_turns': 1, 'face': 'afraid'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (30.5, 0.625 + 3.0, 11.45), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (34.5, 0.625 + 3.0, 11.45), 'yaw_turns': 2, 'face': 'blank_frown'},
        {'model': 'alice', 'scale': 1.0, 'pos': (38.5, 0.625 + 3.0, 11.45), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'patchouli', 'scale': 1.0, 'pos': (42.5, 0.625 + 3.0, 11.45), 'yaw_turns': 2, 'face': 'blank_frown'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (35.5, 3.12, 12.5), 'yaw_turns': 1, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (44.5, 3.12, 12.5), 'yaw_turns': 1, 'face': 'blank_frown'},
    ]
    repro_bodies[0]['pos'] = (21.5, 3.35, 11.5)
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, repro_bodies, work)])
    repro_m[:, :3] -= np.array([35.0, 0.0, 11.5])
    view(a, repro_m, out, 'plant-repro', 1600, 950, 2.84, 0.48, 12.5, 4.0)

    # Zones D <-> F <-> E Triptych Close-up (Reimu & Marisa ONLY in Zone D!)
    trip_sub = subset(b, lambda x, y, z: y <= 6 and 19 <= x <= 60 and 25 <= z <= 40)
    trip_bodies = [
        {'model': 'marisa_sparse', 'scale': 0.55, 'pos': (26.5, 3.12, 31.5), 'yaw_turns': 1, 'face': 'ashamed'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (32.5, 3.12, 31.5), 'yaw_turns': 1, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.55, 'pos': (30.5, 3.42, 35.5), 'yaw_turns': 2, 'face': 'cold'},
        {'model': 'chen', 'scale': 1.0, 'pos': (48.0, 3.12, 31.5), 'yaw_turns': 1, 'face': 'cry'},
        {'model': 'reimu_deibu', 'scale': 1.0, 'pos': (43.0, 3.25, 32.0), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (51.8, 3.0, 32.2), 'yaw_turns': 3, 'face': 'smug'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (51.8, 3.0, 34.6), 'yaw_turns': 3, 'face': 'cry'},
    ]
    trip_m = np.concatenate([mesh(a, trip_sub), place_bodies(a, trip_bodies, work)])
    trip_m[:, :3] -= np.array([40.0, 0.0, 32.5])
    view(a, trip_m, out, 'plant-triptych', 1700, 1000, 2.95, 0.56, 16.5, 4.0)

    # Zones A + C + West Adoption Yard close-up
    ac_sub = subset(b, lambda x, y, z: y <= 6 and 0 <= x <= 18 and 3 <= z <= 43)
    ac_bodies = [
        {'model': 'reimu', 'scale': 0.36, 'pos': (10.5, 3.0, 30.5), 'yaw_turns': 2, 'face': 'neutral'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (12.0, 3.0, 31.5), 'yaw_turns': 0, 'face': 'neutral'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (11.5, 3.0, 36.5), 'yaw_turns': 3, 'face': 'cry'},
    ]
    ac_m = np.concatenate([mesh(a, ac_sub), place_bodies(a, ac_bodies, work)])
    ac_m[:, :3] -= np.array([9.5, 0.0, 24.0])
    view(a, ac_m, out, 'plant-reception-nursery', 1500, 950, -0.55, 0.62, 16.0, 3.8)

    return sorted(a.missing)


def write_html(out):
    html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工所终稿：红砖工业大厂 + 3 台唯一核心设备 + §9 成品与道具</title>
<style>
body{font-family:"Microsoft YaHei",sans-serif;background:#eef2ec;color:#1f2937;margin:0 auto;max-width:1540px;padding:24px;line-height:1.6}
h1{margin:0 0 8px}h2{margin:32px 0 8px;border-bottom:2px solid #cbd5e1;padding-bottom:4px}
.decide{background:#fffdf7;border-left:6px solid #d8432c;padding:14px 18px;margin:14px 0;border-radius:6px}
.note{background:#f8fafc;border-left:4px solid #0284c7;padding:10px 16px;margin:12px 0;border-radius:4px}
img{max-width:100%;border-radius:8px;display:block;border:1px solid #cbd5e1;background:#fff}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:14px}
figure{margin:0}figcaption{font-size:13px;color:#475569;margin-top:4px}
ul{margin:6px 0;padding-left:20px}
</style></head><body>
<h1>油库里加工所终稿（红砖工业大厂 · 方案 B）</h1>
<div class="decide">
  <b>要你决定：</b>确认以下全套终稿美术与地编是否符合要求并可转入后续代码包：
  <ul>
    <li><b>地编（`factory_plant.nbt`）</b>：按选定的方案 B（64×18×48 红砖木桁架工业大厂）落地，全部通道与运送已改为<b>原版铁轨／动力铁轨／探测铁轨／激活铁轨＋拉杆道岔</b>，1A 预处理复用既有<b>仰卧固定台（`restraint_frame`）</b>，区 E 按第 13 节决定移除栏外废料桶，区 D 仅收灵梦与魔理沙种。</li>
    <li><b>唯一效果核心方块（仅保留 3 个厂内专属方块）</b>：<b>固定产台（`brood_restraint`）</b>、<b>假死定型台（`stasis_chiller`）</b>、<b>2×2 敞口压榨槽（`press_vat`）</b>，其余均用原版方块（蓝冰、漏斗、营火、活板门、堆肥桶、木桶、炼药锅）。</li>
    <li><b>§9 成品与道具美术</b>：小／大馒头（四档甜度外观）、橙汁点滴（16×16 图标＋3D 头顶挂件）、非油症预防药、甜食诱饵盒（16×16 图标＋地上 4 档食用态）。</li>
  </ul>
</div>
<div class="note">所有预览均直接读取正式入库资源（<code>src/main/resources/</code>），未混入草稿覆盖。</div>

<h2>一、三大唯一效果方块（含压榨槽物品缩微模型）</h2>
<figure><img src="machines-sheet.png"><figcaption>固定产台、假死定型台、2×2 敞口压榨槽（0/1/2 档）与压榨槽物品模型</figcaption></figure>

<h2>二、§9 成品与道具 16×16 贴图（1× 原大 ＋ 8× 放大）＋ 3D 挂件与地上放置态</h2>
<figure><img src="items-sheet.png"><figcaption>小／大馒头四档甜度、橙汁点滴、非油症预防药、甜食诱饵盒与既有道具风格对照</figcaption></figure>
<figure style="margin-top:14px"><img src="props-3d.png"><figcaption>橙汁点滴 3D 头部挂件（成年灵梦）与甜食诱饵盒地上 4 档食用态</figcaption></figure>

<h2>三、红砖工业大厂地编终稿（64×18×48 · 原版铁轨贯通）</h2>
<div class="grid2">
  <figure><img src="plant-exterior.png"><figcaption>村道北侧正面外观（装卸前庭、双车门与高侧窗天窗屋顶）</figcaption></figure>
  <figure><img src="plant-back.png"><figcaption>西南背面视角（区 C 放归草坪侧院与屋面体量）</figcaption></figure>
  <figure><img src="plant-cutaway.png"><figcaption>去顶全厂透视（A–F 六区与中央 6 格开放操作大厅）</figcaption></figure>
  <figure><img src="plant-plan.png"><figcaption>平面图（分区、原版铁轨流向与双向目击视线）</figcaption></figure>
  <figure><img src="plant-repro.png"><figcaption>区 B 生殖线（1A 仰卧固定台＋1B 固定产台×4＋原版铁轨）</figcaption></figure>
  <figure><img src="plant-triptych.png"><figcaption>区 D（仅灵／魔＋假死台＋蓝冰漏斗）↔ 区 F（激活轨＋2×2 压榨槽＋堆肥桶）↔ 区 E</figcaption></figure>
</div>
<figure style="margin-top:14px"><img src="plant-reception-nursery.png"><figcaption>区 A 接待检疫干地与区 C 幼体预甜缓冲栏＋西侧领养放归草坪院</figcaption></figure>
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-final')
    args = ap.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    missing = set()
    missing.update(render_machines(args.minecraft_resources, out))
    render_items_sheet(out)
    missing.update(render_props_3d(args.minecraft_resources, out))
    missing.update(render_plant(args.minecraft_resources, out))
    write_html(out)
    shutil.rmtree(out / '_work', ignore_errors=True)
    print('Rendered final factory previews to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()
