"""Offline preview renderer for Milestone 1 factory style/layout studies and 4 new machine block concepts.

Renders to F:/yukkuri/.local/previews/factory-style-studies/ (or MCYUKKURI_PREVIEWS):
  - machines-sheet.png & conveyor-running.gif
  - study_{a,b,c}-{exterior,back,cutaway,plan,repro,triptych}.png
  - comparison-exterior.png & comparison-cutaway.png
  - index.html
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
HUMAN_WORLD = HERE.parent
WORKTREE_ROOT = HUMAN_WORLD.parents[2]
sys.path.insert(0, str(HUMAN_WORLD))
sys.path.insert(0, str(HERE))

import preview_shop as ps
from preview_street import mesh, view, Plan
import common
import machines

ASSETS = WORKTREE_ROOT / 'src/main/resources/assets/mcyukkuri'
STUDY_ASSETS = HERE / 'assets'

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


class StudyAssets(ps.Assets):
    """Assets loader checking factory_studies/assets/ before worktree assets and vanilla jar."""

    def read(self, name, category, suffix):
        ns, key = name.split(':', 1) if ':' in name else ('minecraft', name)
        rel = f'{ns}/{category}/{key}.{suffix}'
        local_study = STUDY_ASSETS / rel
        if local_study.is_file():
            return local_study.read_bytes()
        return super().read(name, category, suffix)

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
    """Build mesh array for staged runtime Yukkuris, using atlas slots y=1024..2048 (up to 8 distinct textures)."""
    out = []
    tex_slots = {}
    for entry in bodies_spec:
        ident = entry['model']
        scale = float(entry['scale'])
        x, y, z = entry['pos']
        if 'yaw_turns' in entry:
            turn = int(entry['yaw_turns']) % 4
        else:
            turn = (2 + round(float(entry.get('yaw', 180.0)) / 90.0)) % 4
        face = entry.get('face') or entry.get('expression') or 'neutral'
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


def subset(b, keep):
    return SimpleNamespace(blocks={p: v for p, v in b.blocks.items() if keep(*p)})


def model_at(a, block_name, props_dict, pos):
    v = a.block(block_name, tuple(sorted(props_dict.items()))).copy()
    if len(v):
        v[:, :3] += pos
    return v


def render_machines(jar, out):
    """Render 4-panel concept sheet + animated conveyor GIF for the 4 new machines."""
    a = StudyAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor = lambda x0, z0, x1, z1: [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)
    ]

    # 1. Conveyor: stopped, running, station
    conv_blocks = (
        [model_at(a, 'mcyukkuri:factory_conveyor', {'facing': 'east', 'running': 'false', 'mode': 'straight'}, (x, 0, -1)) for x in (-2, -1)]
        + [model_at(a, 'mcyukkuri:factory_conveyor', {'facing': 'east', 'running': 'true', 'mode': 'straight'}, (x, 0, 1)) for x in (-2, -1, 0)]
        + [model_at(a, 'mcyukkuri:factory_conveyor', {'facing': 'east', 'running': 'true', 'mode': 'station'}, (1, 0, 1))]
        + floor(-3, -2, 2, 2)
    )
    baby_on_belt = place_bodies(a, [{'model': 'reimu', 'scale': 0.45, 'pos': (0.5, 6 / 16, 1.5), 'yaw_turns': 3, 'face': 'cry'}], work)
    conv_im = view(a, np.concatenate(conv_blocks + [baby_on_belt]), out, '_m_conv', 900, 620, 2.55, 0.48, 2.5, 0.4)

    # Animated conveyor GIF
    gif_frames = []
    for k in range(8):
        set_anim_frame(a, 'mcyukkuri:block/factory_conveyor_belt_running', k)
        gif_v = np.concatenate(
            [model_at(a, 'mcyukkuri:factory_conveyor', {'facing': 'east', 'running': 'true', 'mode': 'station' if x == 1 else 'straight'}, (x, 0, 0))
             for x in range(-2, 2)]
            + floor(-3, -1, 2, 1)
            + [baby_on_belt - [0, 0, 1, 0, 0, 0, 0, 0]]
        )
        gif_frames.append(view(a, gif_v, out, f'_conv_f{k}', 800, 460, 2.6, 0.50, 2.2, 0.4))
        (out / f'_conv_f{k}.png').unlink(missing_ok=True)
    gif_frames[0].save(out / 'conveyor-running.gif', save_all=True, append_images=gif_frames[1:], duration=100, loop=0)

    # 2. Brood Restraint: empty vs occupied with adult breeder + conveyor in front
    brood_blocks = (
        [model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'false'}, (-1, 0, 0)),
         model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'true'}, (1, 0, 0))]
        + [model_at(a, 'mcyukkuri:factory_conveyor', {'facing': 'east', 'running': 'true', 'mode': 'straight'}, (x, 0, 1)) for x in (-1, 0, 1, 2)]
        + floor(-2, -1, 2, 2)
    )
    breeder = place_bodies(a, [{'model': 'marisa', 'scale': 1.0, 'pos': (1.5, 0.625, 0.45), 'yaw_turns': 2, 'face': 'blank_frown'}], work)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder]), out, '_m_brood', 900, 620, 2.65, 0.40, 2.4, 0.8)

    # 3. Stasis Chiller: idle vs active + shaved/crying child on active plate
    set_anim_frame(a, 'mcyukkuri:block/stasis_chiller_mist', 2)
    chiller_blocks = (
        [model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'south', 'active': 'false'}, (-1, 0, 0)),
         model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'south', 'active': 'true'}, (1, 0, 0)),
         model_at(a, 'minecraft:blue_ice', {}, (1, 0, -1))]
        + floor(-2, -2, 2, 1)
    )
    child_chilled = place_bodies(a, [{'model': 'reimu', 'scale': 0.55, 'pos': (1.5, 0.42, 0.45), 'yaw_turns': 2, 'face': 'cold'}], work)
    chiller_im = view(a, np.concatenate(chiller_blocks + [child_chilled]), out, '_m_chiller', 900, 620, 2.65, 0.42, 2.3, 0.65)

    # 4. 2x2 Press Vat: stage 1 (slow sanction with live adult inside) + stage 2 beside it
    vat_blocks = []
    for (dx, dz), part in {(-2, 0): 'nw', (-1, 0): 'ne', (-2, 1): 'sw', (-1, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '1'}, (dx, 0, dz)))
    for (dx, dz), part in {(1, 0): 'nw', (2, 0): 'ne', (1, 1): 'sw', (2, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '2'}, (dx, 0, dz)))
    vat_blocks += floor(-3, -1, 3, 2)
    victim = place_bodies(a, [{'model': 'alice', 'scale': 1.0, 'pos': (-1.0, 3 / 16, 1.0), 'yaw_turns': 2, 'face': 'cry'}], work)
    vat_im = view(a, np.concatenate(vat_blocks + [victim]), out, '_m_vat', 900, 620, 2.55, 0.48, 3.1, 0.85)

    # Composite 2x2 labelled sheet
    panels = [
        ps.label(conv_im, '1. 工业运输带 (factory_conveyor)', '橡木铁架＋暗灰防滑带（8帧滚动），含停驻感应工位模式'),
        ps.label(brood_im, '2. 固定产台 (brood_restraint)', '木铁护托＋右后集成橙汁点滴架（左空／右在产，前接运输带）'),
        ps.label(chiller_im, '3. 假死定型台 (stasis_chiller)', '蓝冰冷源底座＋弹珠汽水罐＋冷雾凝固面（左待机／右定型中）'),
        ps.label(vat_im, '4. 2×2 敞口压榨槽 (press_vat)', '低壁透明玻璃＋铆铁框：左 1档缓压吊命制裁 / 右 2档终压粉碎'),
    ]
    pw, ph = panels[0].size
    sheet = Image.new('RGB', (pw * 2, ph * 2), '#edf1eb')
    for idx, im in enumerate(panels):
        sheet.paste(im, ((idx % 2) * pw, (idx // 2) * ph))
    sheet.save(out / 'machines-sheet.png')
    for tmp in ('_m_conv', '_m_brood', '_m_chiller', '_m_vat'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


def draw_plan_overlays(plan, spec):
    """Draw readable zone boxes, conveyor arrows, sightlines, and doors on the top-down floorplan."""
    b = spec['building']
    for (x, y, z), (name, props, _) in b.blocks.items():
        if name.endswith('_door') and props.get('half') == 'lower':
            plan.cell(x, z, outline='#ffffff', width=3, inset=0.12)
        elif name == 'mcyukkuri:brood_restraint':
            plan.cell(x, z, fill='#a855f755', outline='#6b21a8', width=2, inset=0.06)
        elif name == 'mcyukkuri:stasis_chiller':
            plan.cell(x, z, fill='#38bdf866', outline='#0369a1', width=2, inset=0.06)
        elif name == 'mcyukkuri:press_vat':
            plan.cell(x, z, fill='#ef444466', outline='#991b1b', width=2, inset=0.05)

    for arrow in spec.get('conveyor_arrows', []):
        if isinstance(arrow, dict):
            x0, z0 = arrow['from']
            x1, z1 = arrow['to']
            kind = arrow.get('kind', 'conveyor')
            color = arrow.get('color') or {'conveyor': '#ea580c', 'reject': '#dc2626', 'transfer': '#16a34a'}.get(kind, '#f59e0b')
            dashed = (kind == 'reject')
        else:
            (x0, z0), (x1, z1), color = arrow
            dashed = (color in ('#dc2626', '#b91c1c'))
        ax0 = x0 if isinstance(x0, float) and x0 % 1 else x0 + 0.5
        az0 = z0 if isinstance(z0, float) and z0 % 1 else z0 + 0.5
        ax1 = x1 if isinstance(x1, float) and x1 % 1 else x1 + 0.5
        az1 = z1 if isinstance(z1, float) and z1 % 1 else z1 + 0.5
        p0 = plan.at(ax0, az0)
        p1 = plan.at(ax1, az1)
        if dashed:
            steps = max(2, int(np.hypot(p1[0] - p0[0], p1[1] - p0[1]) / 18))
            for k in range(0, steps, 2):
                t0, t1 = k / steps, min(1.0, (k + 1) / steps)
                q0 = (p0[0] + (p1[0] - p0[0]) * t0, p0[1] + (p1[1] - p0[1]) * t0)
                q1 = (p0[0] + (p1[0] - p0[0]) * t1, p0[1] + (p1[1] - p0[1]) * t1)
                plan.draw.line((q0, q1), fill=color, width=4)
        else:
            plan.draw.line((p0, p1), fill=color, width=5)
        plan.draw.ellipse((p1[0] - 6, p1[1] - 6, p1[0] + 6, p1[1] + 6), fill=color, outline='#111111', width=2)

    for sl in spec.get('sightlines', []):
        if isinstance(sl, dict):
            x0, z0 = sl['from']
            x1, z1 = sl['to']
            label = sl.get('label', '')
        else:
            (x0, z0), (x1, z1), label = sl
        sx0 = x0 if isinstance(x0, float) and x0 % 1 else x0 + 0.5
        sz0 = z0 if isinstance(z0, float) and z0 % 1 else z0 + 0.5
        sx1 = x1 if isinstance(x1, float) and x1 % 1 else x1 + 0.5
        sz1 = z1 if isinstance(z1, float) and z1 % 1 else z1 + 0.5
        p0 = plan.at(sx0, sz0)
        p1 = plan.at(sx1, sz1)
        plan.draw.line((p0, p1), fill='#0ea5e9', width=4)
        mx, mz = (sx0 + sx1) / 2, (sz0 + sz1) / 2
        if label:
            plan.text(mx, mz, label.replace('↔', '<->'), 12, fill='#ffffff', back='#0369a1dd')

    for lbl in spec.get('plan_labels', []):
        x, z, label = lbl
        plan.text(x, z, label.replace('↔', '<->'), 13, fill='#ffffff', back='#1f2937d4')


def _cam_params(cam, spec, default_zones):
    """Normalize camera dict across study_a / study_b / study_c conventions."""
    center = cam.get('center') or cam.get('focus')
    focus_y = cam.get('focus_y', cam.get('center_y', 4.0))
    if 'clip' in cam:
        x0, z0, x1, z1 = cam['clip']
        y_max = cam.get('y_max', spec['cut_y'])
    elif 'crop' in cam:
        x0, _y0, z0, x1, y_max, z1 = cam['crop']
    else:
        zs = [spec['zones'][z] for z in default_zones]
        x0 = min(r[0] for r in zs) - 1
        z0 = min(r[1] for r in zs) - 1
        x1 = max(r[2] for r in zs) + 1
        z1 = max(r[3] for r in zs) + 1
        y_max = cam.get('y_max', spec['cut_y'])
    return (x0, z0, x1, z1, y_max), (center[0], 0.0, center[2]), cam['az'], cam['el'], cam['span'], focus_y


def _bodies_for(spec, group):
    sb = spec['staged_bodies']
    if isinstance(sb, dict):
        return sb.get(group, [])
    return [e for e in sb if e['group'] == group]


def render_study(jar, spec, out):
    common.verify_study(spec)
    sid = spec['id']
    b = spec['building']
    w, h, d = b.size
    a = StudyAssets(jar)
    work = out / '_work'
    centre = (-w / 2.0, 0, -d / 2.0)

    ext = view(a, mesh(a, b, centre), out, f'{sid}-exterior', 1600, 1000, -0.52, 0.42, max(w, d) * 0.56, 4.5)
    back = view(a, mesh(a, b, centre), out, f'{sid}-back', 1500, 950, 2.55, 0.44, max(w, d) * 0.56, 4.5)
    cut = view(a, mesh(a, b, centre, cut=spec['cut_y']), out, f'{sid}-cutaway', 1700, 1150, -0.42, 0.85, max(w, d) * 0.52, 3.0)

    # Floorplan
    plan = Plan(a, out, f'{sid}-plan', [(b, (0, 0, 0))], cut=spec['plan_cut_y'], px=24, margin=2)
    draw_plan_overlays(plan, spec)
    plan.image.save(out / f'{sid}-plan.png')

    # Zone B close-up (reproduction line + staged bodies)
    (x0, z0, x1, z1, ym), c_off, az, el, span, fy = _cam_params(spec['repro_cam'], spec, ('B',))
    repro_sub = subset(b, lambda x, y, z: y <= ym and x0 <= x <= x1 and z0 <= z <= z1)
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, _bodies_for(spec, 'repro'), work)])
    repro_m[:, :3] -= np.array(c_off)
    view(a, repro_m, out, f'{sid}-repro', 1500, 950, az, el, span, fy)

    # Zones D <-> F <-> E triptych close-up
    (x0, z0, x1, z1, ym), c_off, az, el, span, fy = _cam_params(spec['triptych_cam'], spec, ('D', 'F', 'E'))
    trip_sub = subset(b, lambda x, y, z: y <= ym and x0 <= x <= x1 and z0 <= z <= z1)
    trip_m = np.concatenate([mesh(a, trip_sub), place_bodies(a, _bodies_for(spec, 'triptych'), work)])
    trip_m[:, :3] -= np.array(c_off)
    view(a, trip_m, out, f'{sid}-triptych', 1700, 1000, az, el, span, fy)

    return sorted(a.missing), ext, cut


def stitch_row(images, titles, out_path):
    cell_w, cell_h = 760, 500
    pad_top = 48
    canvas = Image.new('RGB', (cell_w * len(images), cell_h + pad_top), '#eef2ec')
    draw = ImageDraw.Draw(canvas)
    f = ps.font(22)
    for i, (im, title) in enumerate(zip(images, titles)):
        thumb = ImageOps.contain(im, (cell_w - 16, cell_h - 12))
        x = i * cell_w
        draw.text((x + 16, 12), title, font=f, fill='#1f2937')
        canvas.paste(thumb, (x + (cell_w - thumb.width) // 2, pad_top + (cell_h - thumb.height) // 2))
    canvas.save(out_path)


def build_html(studies, out):
    rows = ''.join(
        f"<tr><td><b>{s['title']}</b><br><small>{s['subtitle']}</small></td>"
        f"<td>{s['building'].size[0]} × {s['building'].size[1]} × {s['building'].size[2]}</td>"
        f"<td><ul>{''.join(f'<li>{p}</li>' for p in s['pros_zh'])}</ul></td>"
        f"<td><ul>{''.join(f'<li>{c}</li>' for c in s['cons_zh'])}</ul></td></tr>"
        for s in studies
    )
    sections = []
    for s in studies:
        sid = s['id']
        sections.append(f"""
<section class="study" id="{sid}">
  <h2>{s['title']} <small>({s['building'].size[0]}×{s['building'].size[1]}×{s['building'].size[2]})</small></h2>
  <p>{s['summary_zh']}</p>
  <div class="grid2">
    <figure><img src="{sid}-exterior.png"><figcaption>正面外观（村道北侧视角）</figcaption></figure>
    <figure><img src="{sid}-back.png"><figcaption>背面外观（区 C 侧门放归院与屋面体量）</figcaption></figure>
    <figure><img src="{sid}-cutaway.png"><figcaption>去顶透视（全厂分区与中央开放操作走道）</figcaption></figure>
    <figure><img src="{sid}-plan.png"><figcaption>带分区／运输带／目击视线标注的平面图</figcaption></figure>
    <figure><img src="{sid}-repro.png"><figcaption>区 B 生殖线近景（固定产台＋橙汁点滴＋新生赤油落带）</figcaption></figure>
    <figure><img src="{sid}-triptych.png"><figcaption>区 D（馒头线）↔ 区 F（居中 2×2 压榨槽）↔ 区 E（成油缓冲栏）联动近景</figcaption></figure>
  </div>
</section>""")

    html = f"""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工所地编方案对比与 4 台新产线设备概念</title>
<style>
body{{font-family:"Microsoft YaHei",sans-serif;background:#eef2ec;color:#1f2937;margin:0 auto;max-width:1540px;padding:24px;line-height:1.6}}
h1{{margin:0 0 8px}}h2{{margin:32px 0 8px;border-bottom:2px solid #cbd5e1;padding-bottom:4px}}
.decide{{background:#fffdf7;border-left:6px solid #d8432c;padding:14px 18px;margin:14px 0;border-radius:6px}}
.nav{{margin:14px 0}}.nav a{{margin-right:16px;font-weight:700;color:#0f4c81;text-decoration:none}}
img{{max-width:100%;border-radius:8px;display:block;border:1px solid #cbd5e1;background:#fff}}
.grid2{{display:grid;grid-template-columns:1fr 1fr;gap:14px}}
figure{{margin:0}}figcaption{{font-size:13px;color:#475569;margin-top:4px}}
table{{width:100%;border-collapse:collapse;background:#fff;margin:14px 0}}
th,td{{border:1px solid #cbd5e1;padding:10px 12px;vertical-align:top;text-align:left}}
th{{background:#f8fafc}}ul{{margin:0;padding-left:18px}}
</style></head><body>
<h1>油库里加工所 · 三套地编样式方案与四台新产线设备概念</h1>
<div class="decide">
  <b>要你决定：</b>
  <ol>
    <li>从下面三套建筑样式与布局（<b>方案 A 乡间木石工坊</b> / <b>方案 B 红砖工业大厂</b> / <b>方案 C 村缘连体院落</b>）中选定一套继续细化、接入五种村庄材质并正式导出。</li>
    <li>确认四台新产线专用设备（<b>工业运输带</b>、<b>固定产台</b>、<b>假死定型台</b>、<b>2×2 敞口压榨槽</b>）的外观方向是否符合你想要的风格（均已彻底弃用旧版白板车间外壳与旧蒸台）。</li>
  </ol>
</div>
<nav class="nav">
  <a href="#compare">横向总览</a>
  <a href="#machines">四台新产线设备</a>
  {''.join(f'<a href="#{s["id"]}">{s["title"]}</a>' for s in studies)}
</nav>

<h2 id="compare">三套地编方案横向对比</h2>
<figure><img src="comparison-exterior.png"><figcaption>村道正面外观对比</figcaption></figure>
<figure style="margin-top:12px"><img src="comparison-cutaway.png"><figcaption>去顶全厂分区对比</figcaption></figure>
<table>
  <tr><th>方案</th><th>占地（宽×高×深）</th><th>布局与视觉优势</th><th>取舍／注意点</th></tr>
  {rows}
</table>

<h2 id="machines">四台新产线设备概念（均按真实游戏模型比例与油库里同框）</h2>
<div class="grid2">
  <figure><img src="machines-sheet.png"><figcaption>四台设备静态与工作态总览</figcaption></figure>
  <figure><img src="conveyor-running.gif"><figcaption>工业运输带 8 帧运行动画示意</figcaption></figure>
</div>

{''.join(sections)}
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-style-studies')
    args = ap.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    machines.export()
    machines.check_meshes()

    import study_a_millhouse
    import study_b_brick_hall
    import study_c_courtyard

    studies = [
        study_a_millhouse.study(),
        study_b_brick_hall.study(),
        study_c_courtyard.study(),
    ]

    missing = set(render_machines(args.minecraft_resources, out))
    exts, cuts = [], []
    for spec in studies:
        m, ext, cut = render_study(args.minecraft_resources, spec, out)
        missing.update(m)
        exts.append(ext)
        cuts.append(cut)

    stitch_row(exts, [s['title'] for s in studies], out / 'comparison-exterior.png')
    stitch_row(cuts, [s['title'] for s in studies], out / 'comparison-cutaway.png')
    build_html(studies, out)
    shutil.rmtree(out / '_work', ignore_errors=True)
    print('Rendered factory style studies to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()
