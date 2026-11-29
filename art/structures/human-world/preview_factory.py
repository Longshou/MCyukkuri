"""Offline preview renderer for Milestone 3 of the Yukkuri Processing Plant (`factory-v3`).

Order matches the user's method:
1. Updated process & pipeline flow diagram (`pipeline-flow.png`)
2. Process-first adapted Study B structure (`factory_plant.nbt`, 68x19x48, WALK_Y=4, zero blue_ice)
3. Three redesigned unique effect blocks (`machines-sheet.png`, realistic seated/hairless/hopper states)
4. Updated §9 items & spring-snare hoist trap (`items-sheet.png`, `props-3d.png`)

Reads exclusively from shipped `src/main/resources/` files (zero draft overrides).
Writes PNGs and `index.html` to `F:/yukkuri/.local/previews/factory-v3/`
(or `$MCYUKKURI_PREVIEWS/factory-v3`).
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


def subset(b, keep):
    return SimpleNamespace(blocks={p: v for p, v in b.blocks.items() if keep(*p)})


def model_at(a, block_name, props_dict, pos):
    v = a.block(block_name, tuple(sorted(props_dict.items()))).copy()
    if len(v):
        v[:, :3] += pos
    return v


# ====================================================================================================
# 1. Process-First Industrial Pipeline Flow Diagram (`pipeline-flow.png`)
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
    # Arrowhead at last segment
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
        col = '#b91c1c' if line.startswith('[!]') else ('#0369a1' if line.startswith('[演]') else '#1f2937')
        draw.text((x0 + 12, ty), line, font=f_body, fill=col)
        ty += 22


def render_flow_diagram(out):
    """Draw clean Chinese industrial process-flow diagram (`pipeline-flow.png`)."""
    W, H = 1860, 1140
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

    # Title banner
    d.rectangle((0, 0, W, 86), fill='#1e293b')
    d.text((28, 28), '油库里加工所重构总工艺与反推产线流向图（先定流程与竖向重力收口，后适配红砖大厂）', font=f_h1, fill='#ffffff', anchor='lm')
    d.text((28, 62), '唯一效果方块锚定工厂专有效果（复用 restraint_frame + 固定产台 + 工业假死定型台 + 敞口压榨槽），水平运送一律用原版铁轨/矿车，竖向排料用正下方漏斗', font=f_sub, fill='#cbd5e1', anchor='lm')

    # Zone background strips matching physical counter-clockwise plant logic
    d.rounded_rectangle((24, 104, W - 24, 400), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 124), '北区 · 生殖线区 B（东 -> 西顺流：区 E 良油直进 1A，1C 出口紧贴区 C 幼体栏，彻底消除回折）', font=f_zone, fill='#5b21b6', anchor='lm')

    d.rounded_rectangle((24, 420, W - 24, 1040), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 440), '南区 · 三段接力与竖向收口：区 C 缓冲 -> 区 D 馒头线（只收灵/魔 · 西->东直行后南转）-> 区 F 居中高架压榨槽 <-> 区 E 成油分选栏', font=f_zone, fill='#0f172a', anchor='lm')

    # Top row (Zone A + Zone B East -> West)
    _card(d, (44, 148, 370, 382), '入口：外勤 + 区A 接待检疫', [
        '• 捕收员外勤喷雾+运输篮（2-3只/趟）',
        '• 进门在 A 区干地开篮分流：',
        '  1) 灵/魔赤子油 -> 南门入区 C 幼体栏',
        '  2) 亚成/成油 -> 沿中央大厅东行入区 E',
        '[!] 中枢馅彻底移除；仅灵梦/魔理沙进馒头线',
    ], accent='#475569', fill='#ffffff', badge='区 A 入口检疫', fonts=fonts)

    _card(d, (430, 148, 860, 382), '1C 初筛分选台（区B 西端）', [
        '• 道岔拉杆分流（出口紧邻 C/F，无折返）：',
        '  - 健康灵/魔赤油 -> 南下进区 C 幼体预甜栏',
        '  - 先天不足油/虚弱体/耗竭旧亲 -> 西岔南下进区 F',
        '[演] 同伴亲眼目击耗竭亲代被撤下入榨',
    ], accent='#5b21b6', fill='#f5f3ff', badge='原版道岔 / 铁轨', fonts=fonts)

    _card(d, (925, 148, 1365, 382), '1B 固定产台×4 + 原版铁轨（东->西）', [
        '• 4座加深加宽产台面朝中央大厅玻璃窗',
        '• 亲代真正坐入皮垫槽位，腹部低绑带露出正脸',
        '• 新生赤油前落入东->西原版动力铁轨矿车',
        '[演] 新亲哭闹 -> 数胎麻木（0.1x积甜）-> 拔管撤换',
    ], accent='#6d28d9', fill='#faf5ff', badge='唯一方块 mcyukkuri:brood_restraint', fonts=fonts)

    _card(d, (1430, 148, W - 44, 382), '1A 预处理（区B 东端）', [
        '• 输入：E区检疫筛出体健成油（直跨北门）',
        '• 工序：三部位去势留茎生 + 服防非油症药',
        '  （锁积甜<=50）+ 头插橙汁点滴维持',
        '[演] 清醒受术惊恐哭骂，药效抑制狂乱',
    ], accent='#7c3aed', fill='#faf5ff', badge='复用 mcyukkuri:restraint_frame', fonts=fonts)

    # Arrows in Zone B (East -> West)
    _arrow(d, [(1430, 265), (1365, 265)], '#6d28d9', label='坐入', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(925, 265), (860, 265)], '#6d28d9', label='东->西', font=f_lbl, label_offset=(0, -16))
    # Zone A -> Zone C (place label in the y=382..420 gap well above Zone C border text)
    _arrow(d, [(150, 382), (150, 466)], '#16a34a', label='灵/魔幼体进 C', font=f_lbl, label_offset=(0, -25))
    # 1C -> Zone C
    _arrow(d, [(540, 382), (540, 412), (270, 412), (270, 466)], '#16a34a', label='健康赤油进 C', font=f_lbl, label_offset=(-30, -14))

    # South Left: Zone C
    _card(d, (44, 466, 330, 710), '区C · 幼体预甜缓冲栏（SW）', [
        '• 实心砖木墙与榨区彻底隔音',
        '• 离亲独处预甜 3-5 分（积甜10-15）',
        '• 保留少量灵/魔吃粮长大供给大馒头',
        '• 西侧门通草坪院供玩家领养/放归',
    ], accent='#15803d', fill='#f0fdf4', badge='双来源留种 / 隔音', fonts=fonts)

    # Zone D: 2A -> 2B -> 2C -> 2E (Straight West->East, then 90° South)
    _card(d, (370, 466, 610, 690), '2A 去饰温水洗', [
        '• 摘真饰直接销毁（留毛）',
        '• 温水去污，不安预热 45-55',
        '[演] 有毛但已摘帽、恐水发抖',
    ], accent='#c2410c', fill='#fff7ed', badge='制动铁轨', fonts=fonts)

    _card(d, (640, 466, 880, 690), '2B 全剃无毛位', [
        '• 剪刀剃净全部发束与刘海',
        '• 化为光洁「无毛馒头形态」',
        '[演] 裸身光头羞耻哭喊（60-72）',
    ], accent='#ea580c', fill='#fff7ed', badge='全剃无毛', fonts=fonts)

    _card(d, (910, 466, 1220, 710), '2C 精细控甜台（+3层热工）', [
        '• 脚下三层原版热工：铁活板格栅',
        '  + 可控杉木风门 + 营火（72-92）',
        '• 东墙可开合威慑窗直视压榨槽',
        '[!] 严禁服预防药；轻揉刹车防爆雷',
    ], accent='#d97706', fill='#fffbeb', badge='铁活板+杉木风门+营火', fonts=fonts)

    _card(d, (640, 765, 1220, 1018), '2E 工业假死定型台 -> 正下方漏斗 -> 成品箱（去蓝冰）', [
        '• 从 2C 直角南下爬坡上钢台（零 U 弯；无毛灵/魔赤子油）',
        '• 钢壳雾化顶罩 + 弹珠汽水加压罐（无蓝冰块），6-8 秒闭眼假死锁甜',
        '• 成品落入正下方 y=4 原版漏斗 -> 并排成品双大箱',
        '• 输出：四档同静谧闭眼平嘴表情、纯色区分的小/大馒头',
    ], accent='#0369a1', fill='#f0f9ff', badge='唯一方块 stasis_chiller + 正下方漏斗', fonts=fonts)

    # Arrows Zone C -> 2A -> 2B -> 2C -> 2E
    _arrow(d, [(330, 575), (370, 575)], '#16a34a')
    _arrow(d, [(610, 575), (640, 575)], '#ea580c')
    _arrow(d, [(880, 575), (910, 575)], '#ea580c')
    _arrow(d, [(1065, 710), (1065, 765)], '#0369a1', label='90°南转爬坡', font=f_lbl, label_offset=(62, 0))

    # South Center: Zone F (Elevated Press Vat + Vertical Hopper->Composter->Hopper->Chest)
    _card(d, (1280, 466, 1605, 1018), '区F · 高架压榨槽（竖向重力收口）', [
        '• 东西双路原版坡道铁轨+激活轨：',
        '  - 西入：1C/2D 淘汰废品与非油症',
        '  - 东入：E 区摘帽恶油（逆带爬挣扎）',
        '• 高架 2×2 敞口槽 y=5（底开孔格栅）',
        '  - 1档：橙汁吊命缓压制裁',
        '  - 2档：终压粉碎向下排渣',
        '• 竖向重力管线（完全原版接驳）：',
        '  [y=5] press_vat（底部透孔格栅）',
        '    ↓',
        '  [y=4] 4× 原版漏斗（正下方承接）',
        '    ↓',
        '  [y=3] 2× 原版堆肥桶（顶部进料）',
        '    ↓',
        '  [y=2] 2× 漏斗 -> 地坑骨粉双大箱',
        '[演] 西窗吓幼体；东窗仇家冷笑/亲属哀悼',
    ], accent='#b91c1c', fill='#fef2f2', badge='唯一方块 press_vat (y=5)', fonts=fonts)

    # South Right: Zone E
    _card(d, (1640, 466, W - 44, 1018), '区E · 成油分选栏', [
        '• 干净栏位（按 §13 Q4',
        '  废除栏外废料桶，',
        '  摘下饰物直接销毁）',
        '• 体健无缺陷良油：',
        '  北门跨大厅直进',
        '  区B 东端 1A 预处理',
        '• 恶油/异种：摘帽后',
        '  出西闸口上榨轨',
        '[演] 戴帽嘲弄光头',
        '  推同伴挡灾后',
        '  反被摘帽送榨',
        '• 西墙常开玻璃直视',
    ], accent='#9f1239', fill='#fff1f2', badge='直跨 1A / 西入 F', fonts=fonts)

    # Arrows connecting Zone E <-> Zone B (East), Zone E -> Zone F, 1C/2D -> Zone F
    _arrow(d, [(1725, 466), (1725, 382)], '#7c3aed', label='良油北跨 1A', font=f_lbl, label_offset=(54, 0))
    _arrow(d, [(1640, 575), (1605, 575)], '#b91c1c')
    _arrow(d, [(700, 382), (700, 412), (1440, 412), (1440, 466)], '#dc2626', dashed=True, label='1C淘汰/旧亲 -> F区', font=f_lbl, label_offset=(-25, -14))
    _arrow(d, [(1220, 520), (1280, 520)], '#dc2626', dashed=True, label='过压', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1220, 610), (1280, 610)], '#0ea5e9', label='开窗目击', font=f_lbl, label_offset=(0, 18))

    # Footer legend
    d.rectangle((24, 1056, W - 24, 1122), fill='#e2e8f0', outline='#94a3b8', width=2)
    d.text((44, 1076), '图例与设计守则：', font=f_title, fill='#0f172a', anchor='lm')
    d.text((195, 1076), '■ 实线箭头 = 主生产流向（原版铁轨 / 矿车 / 步行通道）   ■ 虚线箭头 = 淘汰品与非油症分流至区 F   ■ 蓝色 = D<->F 双向威慑玻璃视线', font=f_body, fill='#1e293b', anchor='lm')
    d.text((195, 1104), '■ 全模组新增通用道具：`orange_juice_drip`（头顶3D点滴）、`anti_non_yukkuri_medicine`（多面稳态药瓶）、`sweet_lure_box`（机械弹力吊捕盒 `sprung=false|true`）', font=f_body, fill='#334155', anchor='lm')

    im.save(out / 'pipeline-flow.png')


# ====================================================================================================
# 2. Three Core Effect Block Showcase (`machines-sheet.png`)
# ====================================================================================================

def render_machines(jar, out):
    """Render the 3 redesigned core effect blocks + press_vat_item using realistic models & gravity stacks."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor = lambda x0, z0, x1, z1, y=-1: [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, y, z))
        for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)
    ]

    # 1. Brood Restraint (empty vs occupied: Marisa visibly seated INSIDE cradle at y=0.25)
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
    breeder = place_bodies(a, [{
        'model': 'marisa', 'scale': 1.0, 'pos': (2.5, 0.25, 0.47), 'yaw_turns': 2, 'face': 'blank_frown',
    }], work)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder]), out, '_m_brood', 960, 620, 2.65, 0.40, 2.7, 0.65)

    # 2. Industrial Stasis Chiller (ZERO blue_ice! Chiller at y=1 over hopper (y=0) -> barrel; hairless Reimu baby)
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
    chiller_im = view(a, np.concatenate(chiller_blocks + [baby_chilled]), out, '_m_chiller', 960, 620, 2.55, 0.42, 2.7, 0.85)

    # 3. 2x2 Press Vat (elevated at y=2 over 4x hoppers (y=1) -> 2x composters (y=0); hatless Alice inside stage 1)
    vat_blocks = []
    for (dx, dz), part in {(-3, 0): 'nw', (-2, 0): 'ne', (-3, 1): 'sw', (-2, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '1'}, (dx, 2, dz)))
        vat_blocks.append(model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'south' if dz == 0 else 'down'}, (dx, 1, dz)))
    vat_blocks.append(model_at(a, 'minecraft:composter', {'level': '4'}, (-3, 0, 1)))
    vat_blocks.append(model_at(a, 'minecraft:composter', {'level': '6'}, (-2, 0, 1)))

    for (dx, dz), part in {(1, 0): 'nw', (2, 0): 'ne', (1, 1): 'sw', (2, 1): 'se'}.items():
        vat_blocks.append(model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '2'}, (dx, 2, dz)))
        vat_blocks.append(model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'south' if dz == 0 else 'down'}, (dx, 1, dz)))
    vat_blocks.append(model_at(a, 'minecraft:composter', {'level': '8'}, (1, 0, 1)))
    vat_blocks.append(model_at(a, 'minecraft:composter', {'level': '8'}, (2, 0, 1)))
    vat_blocks.append(model_at(a, 'minecraft:barrel', {'facing': 'south', 'open': 'false'}, (1, 0, 2)))
    vat_blocks += floor(-3, -1, 3, 2, y=-1)

    victim = place_bodies(a, [{
        'model': 'alice', 'scale': 1.0, 'pos': (-2.0, 2.19, 1.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless',
    }], work)
    vat_im = view(a, np.concatenate(vat_blocks + [victim]), out, '_m_vat', 960, 620, 2.55, 0.34, 3.6, 1.05)

    # 4. press_vat_item miniature + resting stage 0 vat showing slotted central floor drain grate
    item_v = a.faces('mcyukkuri:block/press_vat_item').copy()
    item_v[:, :3] += (-0.5, 0, -0.5)
    stage0_blocks = [
        model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '0'}, (1 + dx, 0, dz - 0.5))
        for (dx, dz), part in {(0, 0): 'nw', (1, 0): 'ne', (0, 1): 'sw', (1, 1): 'se'}.items()
    ] + floor(-2, -1, 3, 2)
    item_im = view(a, np.concatenate([item_v] + stage0_blocks), out, '_m_item', 960, 620, 2.55, 0.48, 2.6, 0.65)

    panels = [
        ps.label(brood_im, '1. 固定产台 (brood_restraint) ＋ 复用仰卧台', '成油真正坐入加宽托架内（低绑带留出面部），前方接原版东->西铁轨'),
        ps.label(chiller_im, '2. 工业假死定型台 (stasis_chiller · 无蓝冰)', '铸铁外壳+雾化顶罩+弹珠汽水罐，无毛灵梦赤油闭眼定型，正下方漏斗入箱'),
        ps.label(vat_im, '3. 2×2 压榨槽 (press_vat) 底部格栅与下置漏斗', '高架 y=5 压榨槽（无饰爱丽丝1档缓压 / 2档终压）-> 正下方4漏斗 -> 堆肥桶 -> 骨粉箱'),
        ps.label(item_im, '4. 压榨槽物品缩微模型 ＋ 0 档底部漏渣格栅', '展示中央透孔漏渣格栅与底部排渣围裙结构'),
    ]
    pw, ph = panels[0].size
    sheet = Image.new('RGB', (pw * 2, ph * 2), '#edf1eb')
    for idx, im in enumerate(panels):
        sheet.paste(im, ((idx % 2) * pw, (idx // 2) * ph))
    sheet.save(out / 'machines-sheet.png')
    for tmp in ('_m_brood', '_m_chiller', '_m_vat', '_m_item'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


# ====================================================================================================
# 3. Section 9 Items Sheet & 3D Props (`items-sheet.png`, `props-3d.png`)
# ====================================================================================================

def render_items_sheet(out):
    """Render 1x and 8x pixel comparison of §9 items (plain-expression manju color tiers, medicine flask, snare trap)."""
    groups = [
        ('小油库里馒头（全档统一平静闭眼无笑脸 · 纯色分档 · 16 tick 速食）', [
            ('small_yukkuri_manju', '普通档(乳白)'),
            ('small_yukkuri_manju_sweetened', '甜化档(暖烘)'),
            ('small_yukkuri_manju_rich', '浓甜档(焦糖)'),
            ('small_yukkuri_manju_supreme', '极甜档(蜜金)'),
        ]),
        ('大油库里馒头（全档统一平静闭眼无笑脸 · 纯色分档 · 主力食粮）', [
            ('large_yukkuri_manju', '普通档(乳白)'),
            ('large_yukkuri_manju_sweetened', '甜化档(暖烘)'),
            ('large_yukkuri_manju_rich', '浓甜档(焦糖)'),
            ('large_yukkuri_manju_supreme', '极甜档(蜜金)'),
        ]),
        ('新版防非油症药 ＋ 弹力吊捕式甜食诱捕盒 vs 既有道具', [
            ('orange_juice_drip', '橙汁点滴'),
            ('anti_non_yukkuri_medicine', '防非油症药(多面稳态瓶)'),
            ('sweet_lure_box', '甜食诱捕盒(带吊索夹)'),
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
    """Render 3D head-mounted orange_juice_drip + armed & sprung-hoist sweet_lure_box capture trap."""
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
    # Left to right (screen left = +x when az=0.25): bites 0 (armed), bites 1 (armed), bites 2 (armed), bites 1 (SPRUNG hoisted!)
    lures = [
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '0', 'sprung': 'false'}, (1.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '1', 'sprung': 'false'}, (0.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '2', 'sprung': 'false'}, (-0.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '1', 'sprung': 'true'}, (-1.5, 0, 0.5)),
    ]
    captive = place_bodies(a, [{
        'model': 'marisa', 'scale': 0.36, 'pos': (-1.0, 0.788, 0.50), 'yaw_turns': 0, 'face': 'cry',
    }], work)
    approacher = place_bodies(a, [{
        'model': 'reimu', 'scale': 0.55, 'pos': (1.9, 0.0, -0.45), 'yaw_turns': 2, 'face': 'drool',
    }], work)
    lure_im = view(a, np.concatenate(grass + lures + [captive, approacher]), out, '_p_lure', 920, 680, 0.25, 0.38, 2.4, 0.55)

    p1 = ps.label(drip_im, '橙汁点滴 3D 头部挂件 (orange_juice_drip)', '插入成年灵梦头顶偏侧，带熟铁挂钩、倒置玻璃瓶与滴液管')
    p2 = ps.label(lure_im, '甜食诱捕盒：待发 0/1/2 口态 ＋ 触发悬空吊捕态 (sprung=true)', '左三：张弓待发态（带熟铁锚桩、铜触发扣与绕圈套索）｜ 最右：弹起悬吊抓获赤油魔理沙')
    pw, ph = p1.size
    sheet = Image.new('RGB', (pw * 2, ph), '#edf1eb')
    sheet.paste(p1, (0, 0))
    sheet.paste(p2, (pw, 0))
    sheet.save(out / 'props-3d.png')
    for tmp in ('_p_drip', '_p_lure'):
        (out / f'{tmp}.png').unlink(missing_ok=True)
    return sorted(a.missing)


# ====================================================================================================
# 4. Adapted Study B Plant Views (`plant-*.png`)
# ====================================================================================================

def render_plant(jar, out):
    b = author_factory.build_plant(active_demo=True)
    author_factory.check_factory(b)
    w, h, d = b.size
    a = ShippedAssets(jar)
    work = out / '_work'
    centre = (-w / 2.0, 0, -d / 2.0)

    view(a, mesh(a, b, centre), out, 'plant-exterior', 1600, 1000, -0.52, 0.42, 36.0, 5.0)
    view(a, mesh(a, b, centre), out, 'plant-back', 1500, 950, 2.55, 0.44, 36.0, 5.0)
    view(a, mesh(a, b, centre, cut=8), out, 'plant-cutaway', 1700, 1150, -0.42, 0.85, 34.0, 3.8)

    # Floorplan matching the 68x19x48 zero-backtrack counter-clockwise flow
    plan = Plan(a, out, 'plant-plan', [(b, (0, 0, 0))], cut=6, px=24, margin=2)
    for (x, y, z), (name, props, _) in b.blocks.items():
        if name.endswith('_door') and props.get('half') == 'lower':
            plan.cell(x, z, outline='#ffffff', width=3, inset=0.12)
        elif name == 'mcyukkuri:brood_restraint':
            plan.cell(x, z, fill='#a855f755', outline='#6b21a8', width=2, inset=0.06)
        elif name == 'mcyukkuri:restraint_frame':
            plan.cell(x, z, fill='#f59e0b55', outline='#b45309', width=2, inset=0.06)
        elif name == 'mcyukkuri:stasis_chiller':
            plan.cell(x, z, fill='#0284c766', outline='#075985', width=2, inset=0.06)
        elif name == 'mcyukkuri:press_vat':
            plan.cell(x, z, fill='#ef444466', outline='#991b1b', width=2, inset=0.05)
        elif name == 'minecraft:composter':
            plan.cell(x, z, fill='#78350f66', outline='#451a03', width=2, inset=0.10)

    rail_arrows = [
        # Zone E -> Zone B 1A (straight across east hall!)
        ((57.5, 25.5), (57.5, 17.5), '#7c3aed', False),
        # Zone B East -> West rail (x=50 -> 24, z=12)
        ((50.5, 12.5), (24.5, 12.5), '#9333ea', False),
        # 1C Healthy south to Zone C
        ((22.5, 18.0), (14.0, 26.0), '#16a34a', False),
        # 1C Reject south -> Zone F west chute
        ((24.5, 13.0), (39.5, 30.8), '#dc2626', True),
        # Zone C -> Zone D (2A -> 2B -> 2C) straight west -> east
        ((18.0, 31.5), (32.5, 31.5), '#ea580c', False),
        # Zone D 90-degree south spur 2C -> 2E chiller
        ((32.5, 32.0), (32.5, 37.5), '#0284c7', False),
        # Zone D over-stress reject -> Zone F west chute
        ((34.5, 30.5), (40.5, 31.2), '#dc2626', True),
        # Zone E adult bully -> Zone F east intake rail (east -> west climb)
        ((52.5, 31.5), (43.5, 31.5), '#b91c1c', False),
        # Zone F vertical composter sump -> chest stair access
        ((41.5, 32.5), (41.5, 36.0), '#78350f', False),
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
        ((42.0, 21.5), (42.0, 11.5), '平视区B生殖线'),
        ((27.5, 21.5), (27.5, 31.5), '平视区D馒头线'),
        ((42.0, 21.5), (42.0, 31.5), '平视区F高架压榨槽'),
        ((33.5, 32.2), (40.5, 32.2), 'D<->F 可开合威慑窗(y=5)'),
        ((53.5, 32.2), (43.5, 32.2), 'F<->E 常开玻璃'),
    ]
    for (x0, z0), (x1, z1), lbl in sightlines:
        p0, p1 = plan.at(x0, z0), plan.at(x1, z1)
        plan.draw.line((p0, p1), fill='#0ea5e9', width=4)
        plan.text((x0 + x1) / 2, (z0 + z1) / 2, lbl, 12, fill='#ffffff', back='#0369a1dd')

    labels = [
        (12.5, 2.8, '北面装卸前庭·双车门'),
        (13.5, 13.5, '区A 接待检疫 (7×8干地)'),
        (9.0, 12.0, '工头柜台'),
        (41.0, 21.5, '中央大操作大厅 (6格宽直视全线)'),
        (60.5, 10.5, '1A 预处理·仰卧台(东)'),
        (42.0, 10.0, '1B 固定产台×4 (成油坐入)'),
        (37.5, 14.2, '原版铁轨 东->西 27格'),
        (21.5, 10.2, '1C 初筛分选(紧贴C/F)'),
        (12.0, 34.0, '区C 幼体缓冲栏 (隔音)'),
        (2.8, 35.0, '领养放归草坪院'),
        (21.5, 29.2, '2A 去饰洗(无饰留毛)'),
        (26.5, 29.2, '2B 全剃无毛(仅灵/魔)'),
        (32.0, 28.5, '2C 控甜(铁板/木风门/营火)'),
        (30.0, 39.2, '2E 工业假死台(y=5)->下置漏斗箱(去蓝冰)'),
        (48.0, 29.5, '区F 东坡道+激活轨'),
        (41.5, 35.2, '高架2×2压榨槽(y=5)->4漏斗(y=4)->2堆肥桶(y=3)->骨粉坑(y=2)'),
        (58.5, 35.5, '区E 成油分选缓冲栏 (无废料桶)'),
    ]
    for x, z, lbl in labels:
        plan.text(x, z, lbl, 12, fill='#ffffff', back='#1f2937d4')
    plan.image.save(out / 'plant-plan.png')

    # Zone B Reproduction Close-up (East -> West: 1A on east (x=60), 4x brood_restraint (x=48,44,40,36) seated inside at y=4.25, 1C on west (x=21))
    repro_sub = subset(b, lambda x, y, z: y <= 7 and 20 <= x <= 63 and 6 <= z <= 17)
    repro_bodies = [
        {'model': 'chen', 'scale': 1.0, 'pos': (60.5, 4.35, 11.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (48.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (44.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'blank_frown'},
        {'model': 'alice', 'scale': 1.0, 'pos': (40.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'patchouli', 'scale': 1.0, 'pos': (36.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (39.5, 4.12, 12.5), 'yaw_turns': 3, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (31.5, 4.12, 12.5), 'yaw_turns': 3, 'face': 'blank_frown'},
    ]
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, repro_bodies, work)])
    repro_m[:, :3] -= np.array([43.0, 1.0, 11.5])
    view(a, repro_m, out, 'plant-repro', 1600, 950, 2.84, 0.45, 13.5, 4.0)

    # Reset 12-slot body texture atlas between independent close-ups
    a._body_tex_slots = {}

    # Zones D <-> F <-> E Triptych Close-up (with REAL hairless/hatless stage states!)
    trip_sub = subset(b, lambda x, y, z: y <= 7 and 19 <= x <= 62 and 25 <= z <= 40)
    trip_bodies = [
        # Zone D 2A: hatless (de-accessorized, still has hair) on wash brake rail
        {'model': 'reimu', 'scale': 0.55, 'pos': (21.5, 4.12, 31.5), 'yaw_turns': 1, 'face': 'afraid', 'mode': 'hatless'},
        # Zone D 2B: HAIRLESS shaved Marisa child (ashamed)
        {'model': 'marisa', 'scale': 0.55, 'pos': (26.5, 4.12, 31.5), 'yaw_turns': 1, 'face': 'ashamed', 'mode': 'hairless'},
        # Zone D 2C: HAIRLESS Reimu child on perforated iron thermal grate (horrified) looking through D<->F shutter
        {'model': 'reimu', 'scale': 0.55, 'pos': (32.5, 4.00, 31.5), 'yaw_turns': 1, 'face': 'horrified', 'mode': 'hairless'},
        # Zone D 2E: HAIRLESS Reimu baby inside elevated industrial stasis_chiller (y=5.41, sleeping!) over hopper->barrel
        {'model': 'reimu', 'scale': 0.36, 'pos': (32.5, 5.41, 37.44), 'yaw_turns': 2, 'face': 'sleep', 'mode': 'hairless'},
        # Zone F: hatless Chen climbing east intake rail, hatless adult Alice inside elevated 2x2 press_vat (y=5.19) over hoppers->composters
        {'model': 'chen', 'scale': 1.0, 'pos': (48.0, 4.12, 31.5), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'alice', 'scale': 1.0, 'pos': (42.0, 5.19, 32.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'},
        # Zone E: hatted Marisa bully smugly mocking hatless crying Reimu behind F<->E glass
        {'model': 'marisa', 'scale': 1.0, 'pos': (54.0, 4.0, 32.0), 'yaw_turns': 3, 'face': 'smug', 'mode': 'full'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (54.0, 4.0, 34.4), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
    ]
    trip_m = np.concatenate([mesh(a, trip_sub), place_bodies(a, trip_bodies, work)])
    trip_m[:, :3] -= np.array([39.0, 0.5, 33.0])
    view(a, trip_m, out, 'plant-triptych', 1750, 1020, 2.92, 0.52, 16.5, 4.2)

    a._body_tex_slots = {}

    # Zones A + C + West Adoption Yard close-up
    ac_sub = subset(b, lambda x, y, z: y <= 7 and 0 <= x <= 18 and 3 <= z <= 43)
    ac_bodies = [
        {'model': 'reimu', 'scale': 0.36, 'pos': (10.5, 4.0, 30.5), 'yaw_turns': 2, 'face': 'neutral'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (12.0, 4.0, 31.5), 'yaw_turns': 0, 'face': 'neutral'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (11.5, 4.0, 36.5), 'yaw_turns': 3, 'face': 'cry'},
    ]
    ac_m = np.concatenate([mesh(a, ac_sub), place_bodies(a, ac_bodies, work)])
    ac_m[:, :3] -= np.array([9.5, 0.5, 24.0])
    view(a, ac_m, out, 'plant-reception-nursery', 1500, 950, -0.55, 0.62, 16.0, 3.8)

    return sorted(a.missing)


def write_html(out):
    html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工所返修终稿（M3）：工艺总流程 + 红砖大厂适配 + 设备与道具美术</title>
<style>
body{font-family:"Microsoft YaHei",sans-serif;background:#eef2ec;color:#1f2937;margin:0 auto;max-width:1580px;padding:24px;line-height:1.6}
h1{margin:0 0 8px}h2{margin:32px 0 8px;border-bottom:2px solid #cbd5e1;padding-bottom:4px}
.decide{background:#fffdf7;border-left:6px solid #d8432c;padding:14px 18px;margin:14px 0;border-radius:6px}
.note{background:#f8fafc;border-left:4px solid #0284c7;padding:10px 16px;margin:12px 0;border-radius:4px}
img{max-width:100%;border-radius:8px;display:block;border:1px solid #cbd5e1;background:#fff}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:14px}
figure{margin:0}figcaption{font-size:13px;color:#475569;margin-top:4px}
ul{margin:6px 0;padding-left:20px}
</style></head><body>
<h1>油库里加工所 M3 返修终稿（先定工艺流程，再适配厂房与设备道具）</h1>
<div class="decide">
  <b>要你决定：</b>按你的意见完成全流程重构与美术返修，请按以下四项验收（确认无误后进入后续代码包）：
  <ul>
    <li><b>一、先更新工艺流程与厂房适配（`factory_plant.nbt`，68×19×48）：</b>区B生殖线改为<b>东→西顺流</b>（1A东端直承接E区良油，1C西端紧邻C/F消除折返）；区D馒头线<b>西→东直行不绕U弯</b>，2C控甜用<b>铁活板格栅＋杉木风门＋营火</b>，南转上<b>无蓝冰工业假死定型台（正下方漏斗入成品箱）</b>；区F<b>高架2×2压榨槽(y=5)</b>正下方接<b>4×原版漏斗(y=4)→2×堆肥桶(y=3)→2×漏斗(y=2)→地坑骨粉双箱(y=2)</b>。</li>
    <li><b>二、三大核心设备真实演出与结构修正：</b>固定产台加宽降低让成油真正坐入（低腹带露脸）；假死定型台改为铸铁雾化＋弹珠汽水罐工业造型并演示<b>已全剃光头无饰的灵梦赤油</b>；压榨槽新增底部透孔漏渣格栅直通下方漏斗。</li>
    <li><b>三、馒头与预防药贴图：</b>小／大馒头全四档统一<b>普通档静谧闭眼平嘴表情（取消笑脸／腮红／星芒），纯粹以颜色区分品质</b>；防非油症药重绘为多面钴蓝玻璃＋青碧稳态药液＋黄铜钳盖红蜡封。</li>
    <li><b>四、甜食诱捕盒：</b>在食碗上增加<b>熟铁锚桩＋弯曲蓄力弹弓臂＋黄铜触发扣＋套索</b>（16×16图标同步体现捕具）；待发态 <code>sprung=false</code> 4 档食用量 ＋ 触发吊捕态 <code>sprung=true</code> 弹起竖杆悬空吊住赤油魔理沙。</li>
  </ul>
</div>
<div class="note">所有预览均直接读取正式入库资源（<code>src/main/resources/</code>），示范模特均按对应真实工序状态（区D2A摘饰留毛 / 2B·2C·2E全剃光头无毛 / 区F与1A无饰）。</div>

<h2>一、先定工艺总流程与竖向重力收口示意图</h2>
<figure><img src="pipeline-flow.png"><figcaption>总工艺流向（零折返逆时针 + 原版铁轨水平传输 + 效果方块正下方漏斗重力排料 + 各工序真实体表状态）</figcaption></figure>

<h2>二、红砖工业大厂适配后平面、外观与三条产线真实演示</h2>
<div class="grid2">
  <figure><img src="plant-plan.png"><figcaption>适配后平面流向（区B东->西、区D西->东后90°南转、区F居中高架压榨槽正下方漏斗接堆肥桶）</figcaption></figure>
  <figure><img src="plant-cutaway.png"><figcaption>去顶全厂透视（68×19×48，中央开放大厅直视全线与压榨坑梯）</figcaption></figure>
  <figure><img src="plant-repro.png"><figcaption>区B生殖线实拍（1A东端预处理 -> 4座固定产台成油真正坐入 -> 东向西原版铁轨 -> 1C西端分选）</figcaption></figure>
  <figure><img src="plant-triptych.png"><figcaption>区D（2A摘饰->2B全剃无毛->2C控甜格栅->2E无蓝冰工业台+无毛赤油）↔ 区F（高架压榨槽下接4漏斗2堆肥桶）↔ 区E</figcaption></figure>
  <figure><img src="plant-exterior.png"><figcaption>村道北侧正面外观（红砖大厂、装卸前庭与天窗屋顶）</figcaption></figure>
  <figure><img src="plant-back.png"><figcaption>西南背面视角（区C放归草坪侧院与屋面体量）</figcaption></figure>
</div>
<figure style="margin-top:14px"><img src="plant-reception-nursery.png"><figcaption>区A接待检疫干地与区C隔音幼体预甜栏＋西侧领养放归草坪院</figcaption></figure>

<h2>三、三大唯一效果方块返修对照（含下方原版漏斗与堆肥桶接驳）</h2>
<figure><img src="machines-sheet.png"><figcaption>1.固定产台成油坐入｜2.去蓝冰工业假死台+下置漏斗+无毛赤油｜3.压榨槽1/2档下接4漏斗+2堆肥桶｜4.底部透孔格栅与缩微物品</figcaption></figure>

<h2>四、§9 成品与道具美术（同表情纯色分档馒头、新版防非油症药、机械吊捕甜食诱捕盒）</h2>
<figure><img src="items-sheet.png"><figcaption>小／大馒头统一静谧闭眼平嘴纯色分档、多面稳态防非油症药瓶、带弹力吊索的甜食诱捕盒</figcaption></figure>
<figure style="margin-top:14px"><img src="props-3d.png"><figcaption>橙汁点滴3D头部挂件 与 甜食诱捕盒（待发态 0/1/2 口 vs 触发弹起悬空吊捕赤油魔理沙）</figcaption></figure>
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-v3')
    args = ap.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    render_flow_diagram(out)
    missing = set()
    missing.update(render_machines(args.minecraft_resources, out))
    render_items_sheet(out)
    missing.update(render_props_3d(args.minecraft_resources, out))
    missing.update(render_plant(args.minecraft_resources, out))
    write_html(out)
    shutil.rmtree(out / '_work', ignore_errors=True)
    print('Rendered Milestone 3 factory previews to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()