"""Offline preview renderer for Milestone 4 of the Yukkuri Processing Plant (`factory-v4`).

Order matches the user's method (plain natural Chinese descriptions):
1. Plain-Chinese pipeline flow & movement paths (`pipeline-flow.png`)
2. Adapted Study B plant (`60x19x42`, indoor Zone C fence gate, dry 2A, fireless 2C, single-hopper Zone F)
3. Three core effect blocks (`machines-sheet.png`: stand-free brood_restraint, non-ice chiller, sw-hopper press_vat)
4. Updated §9 items & props (`items-sheet.png`, `props-3d.png`: plump large manju, needle-port drip bag, sedative lure box)

Reads strictly from shipped `src/main/resources/` files (zero draft overrides).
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
# 1. Plain-Chinese Pipeline Flow & Movement Paths (`pipeline-flow.png`)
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
        col = '#b91c1c' if line.startswith('【禁】') or line.startswith('【稳】') else ('#0369a1' if line.startswith('【看】') else '#1f2937')
        draw.text((x0 + 12, ty), line, font=f_body, fill=col)
        ty += 22


def render_flow_diagram(out):
    """Draw a plain, natural Chinese workflow & movement diagram (`pipeline-flow.png`)."""
    W, H = 1860, 1180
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
    d.text((28, 28), '油库里加工厂总流程与厂内动线图（逆时针顺路流转 · 干擦不浸水 · 恐吓不火烤 · 单漏斗收渣）', font=f_h1, fill='#ffffff', anchor='lm')
    d.text((28, 62), '油库里走整圈逆时针不回头；工人站中央走廊兼顾南北两排工位；玩家从大门直入，想领幼体推门进栏挑，看清全过程又能顺手收成品。', font=f_sub, fill='#cbd5e1', anchor='lm')

    # North half: Zone A + Zone B
    d.rounded_rectangle((24, 102, W - 24, 396), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 122), '厂房北半边 · 生殖区 B（从东向西顺流，正好接上西边育幼栏 C 与南面加工区）', font=f_zone, fill='#5b21b6', anchor='lm')

    _card(d, (44, 144, 385, 378), '入口与 A 区 · 接待分流', [
        '• 外勤捕收员从北大门带回野外捕获的油库里',
        '• 门口工头柜台接活，干地上开篮按大小分开：',
        '  1) 灵梦和魔理沙的小宝宝、小油 → 南门进 C 区',
        '  2) 成年或半大油库里 → 走中间走廊去 E 区',
        '【禁】不取中枢馅；馒头线只收灵梦和魔理沙',
    ], accent='#475569', fill='#ffffff', badge='大门进来先分两路', fonts=fonts)

    _card(d, (435, 144, 865, 378), '1C 分选台（B 区西端）', [
        '• 产台掉下的小宝宝坐矿车一路向西来到这儿',
        '• 拉杆道岔直接分两条路，不用回头绕路：',
        '  - 健康灵梦／魔理沙宝宝 → 南进 C 区育幼栏',
        '  - 发育不全、老迈麻木的成油 → 西岔去 F 区压榨',
        '【看】旁边的亲代能看到老家伙被推走销毁',
    ], accent='#5b21b6', fill='#f5f3ff', badge='出口紧挨着 C 区与 F 区', fonts=fonts)

    _card(d, (925, 144, 1365, 378), '1B 固定产台（四座，向南坐进）', [
        '• 成油真正坐进加宽皮垫托架里，面朝中间走廊',
        '• 不用挂杆！头上直接插带针口的橙汁药液袋保命',
        '• 靠前额长茎生出小宝宝，掉上眼前的铁轨向西走',
        '【看】新来时又哭又闹，生几胎后变得麻木呆滞',
    ], accent='#6d28d9', fill='#faf5ff', badge='唯一生效方块 · 固定产台', fonts=fonts)

    _card(d, (1425, 144, W - 44, 378), '1A 产前准备（B 区东端）', [
        '• E 区选出来的健康成油直接过北门来到这儿',
        '• 在手术台上做绝育处理（只留额头产茎），',
        '  灌一瓶防非油症药水防发疯，头顶插上橙汁袋',
        '【看】清醒被处理时吓得大哭，但药压住发疯',
    ], accent='#7c3aed', fill='#faf5ff', badge='复用手术固定台', fonts=fonts)

    _arrow(d, [(1425, 260), (1365, 260)], '#6d28d9', label='上产台', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(925, 260), (865, 260)], '#6d28d9', label='轨道往西', font=f_lbl, label_offset=(0, -16))

    # South half: Zone C -> D -> F <-> E
    d.rounded_rectangle((24, 418, W - 24, 982), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 438), '厂房南半边 · 育幼 C 区 → 馒头线 D 区（西向东直走再拐南）→ 居中高台压榨 F 区 ← 成年暂存 E 区', font=f_zone, fill='#0f172a', anchor='lm')

    _arrow(d, [(150, 378), (150, 464)], '#16a34a', label='小油直进 C 区', font=f_lbl, label_offset=(-20, -25))
    _arrow(d, [(545, 378), (545, 408), (275, 408), (275, 464)], '#16a34a', label='好宝宝入 C 区', font=f_lbl, label_offset=(-30, -14))

    _card(d, (44, 464, 345, 706), 'C 区 · 室内育幼与自选领养栏', [
        '• 全砖隔音墙隔开榨区吵闹，小油安心吃粮长大',
        '• 去掉专门的领养外院！围栏就地开了扇木门，',
        '  玩家直接走进栏里挑选喜欢的幼体抱走领养',
        '• 留下部分长大变子油，大小馒头双料齐备',
    ], accent='#15803d', fill='#f0fdf4', badge='围栏开门就能进去选，不单占外院', fonts=fonts)

    _card(d, (385, 464, 625, 696), '2A 干布擦拭（绝不浸水）', [
        '• 先剥掉真头饰直接销毁',
        '• 水槽藏在工人操作台背后拧湿布，',
        '  只用湿布轻轻擦拭表皮，绝不泡水',
        '【看】留着头发但摘了帽，委屈发抖',
    ], accent='#c2410c', fill='#fff7ed', badge='干地擦净，防止融化', fonts=fonts)

    _card(d, (655, 464, 895, 696), '2B 全剃光头', [
        '• 用剪刀剃光全部发束与刘海，',
        '  变成圆滚滚、光溜溜的素胎形态',
        '【看】发现自己光秃秃后羞耻痛哭，',
        '  吓出基础不安方便后面稳控甜度',
    ], accent='#ea580c', fill='#fff7ed', badge='彻底剃成无毛光头', fonts=fonts)

    _card(d, (925, 464, 1235, 706), '2C 心理恐吓控甜（绝不火烤）', [
        '• 彻底删掉烤火和热板，不留一点烫伤烤焦',
        '• 拉开东墙木窗直看隔壁正在压榨，配合',
        '  空手假威吓与冷言羞辱把焦虑攒成浓甜；',
        '  轻抚安抚就是刹车，吓坏疯了旁门送榨',
    ], accent='#d97706', fill='#fffbeb', badge='纯精神施压，表皮完好不烤焦', fonts=fonts)

    _card(d, (655, 748, 1235, 962), '2E 工业假死定型台 → 底下 1 个漏斗 → 成品桶', [
        '• 甜度一够立刻向南拐爬坡上钢台（不用蓝色冰块，走工业雾化镇定路线）',
        '• 无毛小灵梦／小魔理沙在柔雾中安安静静闭眼定型成可久放的馒头',
        '• 成品直接掉进正下方唯一一只漏斗，顺路推进并排的成品大木桶',
        '• 大馒头做出饱满沉甸甸的油库里脸颊，大小馒头各分四档甜度颜色（不笑脸）',
    ], accent='#0369a1', fill='#f0f9ff', badge='唯一生效方块 · 工业假死定型台', fonts=fonts)

    _arrow(d, [(345, 575), (385, 575)], '#16a34a')
    _arrow(d, [(625, 575), (655, 575)], '#ea580c')
    _arrow(d, [(895, 575), (925, 575)], '#ea580c')
    _arrow(d, [(1080, 706), (1080, 748)], '#0369a1', label='南拐进冷雾台', font=f_lbl, label_offset=(60, 0))

    _card(d, (1270, 464, 1595, 962), 'F 区 · 高台 2×2 压榨槽（单口单漏斗）', [
        '• 西来接淘汰小油与发疯废品；',
        '  东来接 E 区恶油（在带上拼命往回爬）',
        '• 2×2 大压榨槽架在高台：',
        '  - 三只角压在实心深板岩砖墩上撑稳',
        '  - 槽底做成斜坡，全汇向西南角唯一漏口',
        '  - 一档留活口橙汁吊命制裁；二档彻底榨碎',
        '• 唯一西南角正下方：',
        '  槽底西南唯一漏斗 → 正下方 1 个堆肥桶',
        '  → 再下方 1 个漏斗 → 砖梯底坑骨粉桶',
        '【看】西窗吓坏幼油；东玻璃供仇家笑、亲属哭',
    ], accent='#b91c1c', fill='#fef2f2', badge='唯一生效方块 · 2×2 压榨槽', fonts=fonts)

    _card(d, (1620, 464, W - 44, 962), 'E 区 · 成年分选栏', [
        '• 栏前干干净净，不放废料桶',
        '  （摘掉的饰物直接销毁）',
        '• 老实健康的灵／魔成油：',
        '  北门直接进 1A 预处理',
        '• 坏心眼、欺负人或其他种：',
        '  摘帽后从西闸门送上榨轨',
        '【看】隔着西边单层玻璃，',
        '  嘲笑压榨槽里的仇家，或',
        '  对着受苦亲人急得直哭',
    ], accent='#9f1239', fill='#fff1f2', badge='去 1A 产崽 / 去 F 区压榨', fonts=fonts)

    _arrow(d, [(1720, 464), (1720, 378)], '#7c3aed', label='良油北进 1A', font=f_lbl, label_offset=(54, 0))
    _arrow(d, [(1620, 575), (1595, 575)], '#b91c1c')
    _arrow(d, [(705, 378), (705, 408), (1435, 408), (1435, 464)], '#dc2626', dashed=True, label='次品／老油送压榨', font=f_lbl, label_offset=(-20, -14))
    _arrow(d, [(1235, 515), (1270, 515)], '#dc2626', dashed=True, label='吓疯', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1235, 605), (1270, 605)], '#0ea5e9', label='开窗', font=f_lbl, label_offset=(0, 18))

    # Bottom bar: 3-role movement paths & new props in plain Chinese
    d.rounded_rectangle((24, 998, W - 24, 1158), radius=12, fill='#e2e8f0', outline='#94a3b8', width=2)
    d.text((44, 1024), '三种角色各自的动线（谁都不绕远、不互相挡路）：', font=f_title, fill='#0f172a', anchor='lm')
    d.text((44, 1054), '1) 油库里动线：北门进来按大小分开（幼入 C、成去 E），E → B(东到西) → C → D(西到东再拐南出馒头)，途中淘汰品顺手归入居中 F 区，整圈零回头。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1082), '2) 工人动线：平时就在中央六格宽开放走廊来回走动，隔着玻璃盯紧生殖线、馒头线和压榨槽，擦拭、剃毛、开窗全在靠廊一侧就近伸手完成。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1110), '3) 玩家动线：大门直进中央大厅免费看全厂演出，推开 C 区木门进栏就能抱走良幼体；向南走下两级砖梯直接收取骨粉，伸手就够到馒头成品桶。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1138), '补充道具（野外通用）：直插式橙汁药液袋（无架子，自带针口直插头顶）｜ 麻醉甜食诱捕盒（吃光并把边上青绿麻醉液喝下后当场困倒睡着，装篮即捉）。', font=f_body, fill='#0369a1', anchor='lm')

    im.save(out / 'pipeline-flow.png')


# ====================================================================================================
# 2. Three Core Effect Block Showcase (`machines-sheet.png`)
# ====================================================================================================

def render_machines(jar, out):
    """Render the 3 revised machine blocks: stand-free brood_restraint + drip bag, non-ice chiller, single-hopper press_vat."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor = lambda x0, z0, x1, z1, y=-1: [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, y, z))
        for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)
    ]

    # 1. Stand-free Brood Restraint + Marisa seated inside wearing needle-port OJ drip bag directly on her head!
    a._body_tex_slots = {}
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
        'model': 'marisa', 'scale': 1.0, 'pos': (2.5, 0.25, 0.47), 'yaw_turns': 2, 'face': 'blank_frown', 'mode': 'hatless',
    }], work)
    bag = place_prop(a, 'orange_juice_drip', offset=(2.62, 0.25 + 0.56, 0.46), scale=1.0, turn=0)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder, bag]), out, '_m_brood', 960, 620, 2.65, 0.40, 2.7, 0.65)

    # 2. Industrial Stasis Chiller over 1 hopper -> barrel (ZERO blue_ice; hairless Reimu baby)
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
    chiller_im = view(a, np.concatenate(chiller_blocks + [baby_chilled]), out, '_m_chiller', 960, 620, 2.55, 0.42, 2.7, 0.85)

    # 3. 2x2 Press Vat on 3 deepslate_bricks piers (nw, ne, se) + SINGLE hopper under sw -> 1 composter -> barrel
    a._body_tex_slots = {}
    vat_blocks = []
    for ox, stage, lvl in ((-3, '1', '4'), (1, '2', '8')):
        vat_blocks += [
            model_at(a, 'mcyukkuri:press_vat', {'part': 'nw', 'stage': stage}, (ox, 2, 0)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'ne', 'stage': stage}, (ox + 1, 2, 0)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'sw', 'stage': stage}, (ox, 2, 1)),
            model_at(a, 'mcyukkuri:press_vat', {'part': 'se', 'stage': stage}, (ox + 1, 2, 1)),
            # 3 solid piers under nw, ne, se
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox, 1, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 1, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 1, 1)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox, 0, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 0, 0)),
            model_at(a, 'minecraft:deepslate_bricks', {}, (ox + 1, 0, 1)),
            # SINGLE hopper directly beneath sw -> SINGLE composter
            model_at(a, 'minecraft:hopper', {'enabled': 'true', 'facing': 'down'}, (ox, 1, 1)),
            model_at(a, 'minecraft:composter', {'level': lvl}, (ox, 0, 1)),
        ]
    vat_blocks.append(model_at(a, 'minecraft:barrel', {'facing': 'south', 'open': 'false'}, (1, 0, 2)))
    vat_blocks += floor(-3, -1, 3, 2, y=-1)

    victim = place_bodies(a, [{
        'model': 'alice', 'scale': 1.0, 'pos': (-2.0, 2.21, 1.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless',
    }], work)
    vat_im = view(a, np.concatenate(vat_blocks + [victim]), out, '_m_vat', 960, 620, 2.55, 0.34, 3.6, 1.05)

    # 4. press_vat_item miniature + resting stage 0 showing sloped solid floors channeling to single sw grate
    item_v = a.faces('mcyukkuri:block/press_vat_item').copy()
    item_v[:, :3] += (-0.5, 0, -0.5)
    stage0_blocks = [
        model_at(a, 'mcyukkuri:press_vat', {'part': part, 'stage': '0'}, (1 + dx, 0, dz - 0.5))
        for (dx, dz), part in {(0, 0): 'nw', (1, 0): 'ne', (0, 1): 'sw', (1, 1): 'se'}.items()
    ] + floor(-2, -1, 3, 2)
    item_im = view(a, np.concatenate([item_v] + stage0_blocks), out, '_m_item', 960, 620, 2.55, 0.48, 2.6, 0.65)

    panels = [
        ps.label(brood_im, '1. 固定产台（去掉铁架，改成坐姿配头顶针口药液袋）', '摘饰成油正坐在加宽皮垫上，无架橙汁药液袋直接插在头上'),
        ps.label(chiller_im, '2. 工业假死定型台（无冰块 · 下接单漏斗）', '全剃光头小灵梦安睡定型，成品直落正下方唯一的漏斗和木桶'),
        ps.label(vat_im, '3. 2×2 压榨槽（三墩撑稳 ＋ 西南角单口接单漏斗）', '西北／东北／东南三脚落砖墩，西南角唯一漏斗直通一只堆肥桶'),
        ps.label(item_im, '4. 压榨槽物品缩微模型 ＋ 槽底斜坡导流结构', '清楚看到三块实体垫高、单角泄渣格栅与底嘴'),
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
    """Render 1x and 8x comparison of §9 items (plump large manju, needle-port drip bag, sedative lure)."""
    groups = [
        ('小油库里馒头（四档全用普通平静闭眼表情 · 纯色区分品质）', [
            ('small_yukkuri_manju', '普通档'),
            ('small_yukkuri_manju_sweetened', '甜化档'),
            ('small_yukkuri_manju_rich', '浓甜档'),
            ('small_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('大油库里馒头（重绘饱满大脸腮形状 · 四档纯色区分品质）', [
            ('large_yukkuri_manju', '普通档'),
            ('large_yukkuri_manju_sweetened', '甜化档'),
            ('large_yukkuri_manju_rich', '浓甜档'),
            ('large_yukkuri_manju_supreme', '极甜档'),
        ]),
        ('新版通用道具（无支架药液袋 · 多面防病药 · 麻醉诱捕盒）与既有道具对比', [
            ('orange_juice_drip', '橙汁点滴袋(无支架针口)'),
            ('anti_non_yukkuri_medicine', '防非油症药(多面稳态瓶)'),
            ('sweet_lure_box', '甜食诱捕盒(侧挂麻醉小瓶)'),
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
    """Render stand-free needle-port OJ fluid bag on Reimu + 4-stage sedative sweet_lure_box with sleeping captive."""
    a = ShippedAssets(jar)
    work = out / '_work'
    work.mkdir(parents=True, exist_ok=True)
    floor_a = [
        model_at(a, 'minecraft:polished_andesite' if (x + z) % 2 == 0 else 'minecraft:stone_bricks', {}, (x, -1, z))
        for x in (-1, 0, 1) for z in (-1, 0, 1)
    ]
    reimu = place_bodies(a, [{'model': 'reimu', 'scale': 1.0, 'pos': (0.5, 0.0, 0.5), 'yaw_turns': 0, 'face': 'cry'}], work)
    drip = place_prop(a, 'orange_juice_drip', offset=(0.66, 0.56, 0.50), scale=1.0, turn=0)
    drip_im = view(a, np.concatenate(floor_a + [reimu, drip]), out, '_p_drip', 920, 680, 0.45, 0.35, 1.45, 0.52)

    a._body_tex_slots = {}
    grass = [
        model_at(a, 'minecraft:grass_block', {'snowy': 'false'}, (x, -1, z))
        for x in range(-2, 4) for z in range(-1, 3)
    ]
    # Left to right (screen left = +x when az=0.25): bites 0, 1, 2, 3
    lures = [
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': str(b_idx)}, (1.5 - b_idx, 0, 0.5))
        for b_idx in range(4)
    ]
    wild = place_bodies(a, [
        {'model': 'reimu', 'scale': 0.55, 'pos': (1.85, 0.0, -0.45), 'yaw_turns': 2, 'face': 'drool'},
        {'model': 'marisa', 'scale': 0.55, 'pos': (-0.50, 0.0, -0.55), 'yaw_turns': 2, 'face': 'sleep'},
    ], work)
    lure_im = view(a, np.concatenate(grass + lures + [wild]), out, '_p_lure', 920, 680, 0.25, 0.44, 2.3, 0.40)

    p1 = ps.label(drip_im, '无支架橙汁点滴药液袋 (orange_juice_drip)', '自带下端金属针口与软胶套，直接插在灵梦头顶偏侧，不需要铁架')
    p2 = ps.label(lure_im, '麻醉甜食诱捕盒四档消耗态（物理与动画均可直接落地）', '左到右 0→3 口，盒边麻醉玻璃瓶随食量同步变空；右前小魔理沙吃完当场困睡')
    pw, ph = p1.size
    sheet = Image.new('RGB', (pw * 2, ph), '#edf1eb')
    sheet.paste(p1, (0, 0))
    sheet.paste(p2, (pw, 0))
    sheet.save(out / 'props-3d.png')
    for tmp in ('_p_drip', '_p_lure'):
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
    view(a, mesh(a, b, centre, cut=7), out, 'plant-cutaway', 1700, 1150, -0.42, 0.94, 30.0, 3.8)

    # Plain-Chinese Floorplan (`plant-plan.png`, cut=6, px=26)
    plan = Plan(a, out, 'plant-plan', [(b, (0, 0, 0))], cut=6, px=26, margin=2)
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
        # E -> B 1A across east hall
        ((50.5, 23.5), (50.5, 17.5), '#7c3aed', False),
        # Zone B East -> West rail (44 -> 20, z=12)
        ((44.5, 12.5), (20.5, 12.5), '#9333ea', False),
        # 1C -> Zone C
        ((18.5, 17.5), (9.5, 24.0), '#16a34a', False),
        # 1C Reject -> Zone F west rail
        ((20.5, 13.0), (35.5, 29.0), '#dc2626', True),
        # Zone C -> Zone D straight eastbound (z=29)
        ((15.0, 29.5), (28.5, 29.5), '#ea580c', False),
        # Zone D 90-degree south spur to 2E chiller
        ((29.5, 30.0), (29.5, 35.5), '#0284c7', False),
        # Zone D over-stress -> Zone F
        ((31.5, 28.5), (36.5, 29.2), '#dc2626', True),
        # Zone E -> Zone F east rail
        ((47.5, 29.5), (39.5, 29.5), '#b91c1c', False),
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
        ((36.0, 20.5), (36.0, 11.5), '走廊直视生殖区'),
        ((23.5, 20.5), (23.5, 29.5), '走廊直视馒头线'),
        ((38.0, 20.5), (38.0, 29.5), '走廊直视压榨槽'),
        ((30.5, 30.2), (36.5, 30.2), '拉开木窗看压榨'),
        ((48.5, 30.2), (38.5, 30.2), '西玻璃看压榨槽'),
    ]
    for (x0, z0), (x1, z1), lbl in sightlines:
        p0, p1 = plan.at(x0, z0), plan.at(x1, z1)
        plan.draw.line((p0, p1), fill='#0ea5e9', width=4)
        plan.text((x0 + x1) / 2, (z0 + z1) / 2, lbl, 12, fill='#ffffff', back='#0369a1dd')

    labels = [
        (9.5, 2.5, '北门前庭与装卸区'),
        (9.0, 13.5, 'A区 接待与检疫'),
        (4.5, 11.5, '工头柜台'),
        (34.0, 20.5, '中央六格开放大厅（一条走廊看全厂）'),
        (52.5, 10.5, '1A 产前准备（东）'),
        (36.0, 9.8, '1B 四座固定产台（成油坐进）'),
        (32.0, 14.0, '原版铁轨往西送子油'),
        (17.5, 10.0, '1C 分选台（紧挨C/F）'),
        (8.5, 25.2, 'C区 开门自选领养（无外院）'),
        (8.5, 34.0, '育幼隔音缓冲栏'),
        (18.5, 31.2, '2A 干布擦拭（台后拧布）'),
        (23.5, 26.5, '2B 全剃无毛（只收灵/魔）'),
        (28.8, 26.6, '2C 心理恐吓（不烤火）'),
        (26.5, 37.0, '2E 工业冷雾台 → 单漏斗 → 成品桶'),
        (43.5, 27.5, 'F区 东入轨道'),
        (37.5, 35.8, '高台压榨槽 → 西南单漏斗 → 单堆肥桶 → 砖梯收骨粉'),
        (52.0, 34.0, 'E区 成年分选栏（干干净净无废料桶）'),
    ]
    for x, z, lbl in labels:
        plan.text(x, z, lbl, 12, fill='#ffffff', back='#1f2937d4')
    plan.image.save(out / 'plant-plan.png')

    # Zone B Reproduction Close-up: 1A hatless Chen, 4x seated hatless breeders WITH needle-port OJ fluid bags directly on heads!
    a._body_tex_slots = {}
    repro_sub = subset(b, lambda x, y, z: y <= 7 and 16 <= x <= 55 and 6 <= z <= 16)
    repro_bodies = [
        {'model': 'chen', 'scale': 1.0, 'pos': (52.5, 4.35, 11.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (42.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (38.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'blank_frown', 'mode': 'hatless'},
        {'model': 'alice', 'scale': 1.0, 'pos': (34.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'patchouli', 'scale': 1.0, 'pos': (30.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (35.5, 4.12, 12.5), 'yaw_turns': 3, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (27.5, 4.12, 12.5), 'yaw_turns': 3, 'face': 'blank_frown'},
    ]
    bags = [place_prop(a, 'orange_juice_drip', offset=(bx + 0.62, 4.25 + 0.56, 11.46), scale=1.0, turn=0) for bx in (30, 34, 38, 42)]
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, repro_bodies, work)] + bags)
    repro_m[:, :3] -= np.array([36.0, 1.0, 11.5])
    view(a, repro_m, out, 'plant-repro', 1600, 950, 2.84, 0.45, 13.0, 4.0)

    # Zones D <-> F <-> E Triptych Close-up: dry 2A wipe, hairless 2B, fireless trauma 2C, industrial 2E, single-hopper F
    a._body_tex_slots = {}
    trip_sub = subset(b, lambda x, y, z: y <= 7 and 16 <= x <= 55 and 23 <= z <= 38)
    trip_bodies = [
        {'model': 'reimu', 'scale': 0.55, 'pos': (18.5, 4.12, 29.5), 'yaw_turns': 1, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 0.55, 'pos': (23.5, 4.12, 29.5), 'yaw_turns': 1, 'face': 'ashamed', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (29.5, 4.00, 29.5), 'yaw_turns': 1, 'face': 'horrified', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (29.5, 5.41, 35.44), 'yaw_turns': 2, 'face': 'sleep', 'mode': 'hairless'},
        {'model': 'chen', 'scale': 1.0, 'pos': (43.0, 4.12, 29.5), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'alice', 'scale': 1.0, 'pos': (38.0, 5.21, 30.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (49.0, 4.0, 30.0), 'yaw_turns': 3, 'face': 'smug', 'mode': 'full'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (49.0, 4.0, 32.4), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
    ]
    trip_m = np.concatenate([mesh(a, trip_sub), place_bodies(a, trip_bodies, work)])
    trip_m[:, :3] -= np.array([35.0, 0.5, 31.0])
    view(a, trip_m, out, 'plant-triptych', 1750, 1020, 2.92, 0.52, 15.5, 4.2)

    # Zones A + Indoor C close-up (NO exterior adoption yard; y<=5 cutaway shows z=27 interior fence & gates!)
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


def write_html(out):
    html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工厂 M4 返修稿（说人话版 · 工艺与动线全理顺）</title>
<style>
body{font-family:"Microsoft YaHei",sans-serif;background:#eef2ec;color:#1f2937;margin:0 auto;max-width:1580px;padding:24px;line-height:1.7}
h1{margin:0 0 8px}h2{margin:32px 0 8px;border-bottom:2px solid #cbd5e1;padding-bottom:4px}
.decide{background:#fffdf7;border-left:6px solid #d8432c;padding:14px 18px;margin:14px 0;border-radius:6px}
.note{background:#f8fafc;border-left:4px solid #0284c7;padding:10px 16px;margin:12px 0;border-radius:4px}
img{max-width:100%;border-radius:8px;display:block;border:1px solid #cbd5e1;background:#fff}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:14px}
figure{margin:0}figcaption{font-size:13px;color:#475569;margin-top:4px}
ul{margin:6px 0;padding-left:20px}
</style></head><body>
<h1>油库里加工厂 M4 返修预览（先把人话、动线与合理性全部讲顺）</h1>
<div class="decide">
  <b>这次请你看这八件事（每条都按你的意见改实了，看过没问题就能进后续写代码）：</b>
  <ul>
    <li><b>1. 先看懂总流程和三条动线：</b>全厂改回紧实红砖大厂，油库里整圈逆时针走不走回头路；工人贴着六格宽的中央走廊同时看南北两边；玩家正门进来能免费绕一圈看演出、顺手推门领走幼体或下砖梯收骨粉。</li>
    <li><b>2. 去掉 C 区外面的领养院：</b>把领养侧门和外头整片草坪全删掉了。现在 C 区就在室内围栏上留一扇木门，玩家走进去直接挑喜欢的幼体带走就行，不白占一块地。</li>
    <li><b>3. 2A 清洗绝不泡水：</b>考虑到油库里遇水会化掉，清洗位只用干布和稍微蘸湿的抹布轻轻擦拭表皮；拧布用的水槽藏在工人桌子后面，离活体轨道远远的。</li>
    <li><b>4. 2C 控甜去掉烤火、改走心理压迫：</b>彻底删掉烤火和排烟囱，不再让任何活体受物理烤伤或出焦馒头。控甜靠拉开东墙木窗直视旁边压榨槽、配合空手虚吓和冷言羞辱攒甜度，轻抚安抚随时刹车。</li>
    <li><b>5. 橙汁点滴去掉铁架子：</b>重画成直接带针口的橙汁药液袋，底部短针头往头上轻轻一插就能缓慢滴液，在产台上再也不用拖着笨重铁架。</li>
    <li><b>6. 甜食诱捕盒改成好落地的「麻醉款」：</b>之前弹弓吊抓在方块小空间里硬扯绳子不真实，现在改在食盒侧边夹一瓶青绿色的弹珠汽水麻醉小瓶、顺着铜嘴浸到甜食里。野生油库里闻味过来吃几口就会打哈欠困睡在盒子边，玩家拿篮子一装就捉住——动画和身体尺寸全现成、绝不穿模卡死。</li>
    <li><b>7. 大馒头画出油库里软乎乎的饱满感：</b>不再是圆片馒头，改成头顶微收、两侧胖乎乎鼓着腮帮、稳稳坐压在甜点折纸上的大油库里团子。</li>
    <li><b>8. 2×2 压榨槽改成「三脚垫实 ＋ 单口接单个漏斗」：</b>槽底不再悬空或用四个漏斗；现在三个角稳稳压在深色砖墩上、槽底做成向西南角倾斜汇聚的斜坡，全部碎渣都汇向西南角唯一一只铁格栅出口，正下方只接 1 个漏斗、1 个堆肥桶和 1 个骨粉桶。</li>
  </ul>
</div>
<div class="note">所有图都由仓库里正式入库的模型与贴图直接渲染出来，各个工序也按真实状态摆放（比如产台去饰插药液袋、剃毛后真光头、压榨去帽）。</div>

<h2>一、先看总流程与三条动线</h2>
<figure><img src="pipeline-flow.png"><figcaption>从大门分流、东向西生殖、室内C区推门挑油、无火不沾水馒头线到高台单漏斗压榨的全套通俗流程图</figcaption></figure>

<h2>二、紧实红砖大厂平面与三路实拍</h2>
<div class="grid2">
  <figure><img src="plant-plan.png"><figcaption>总平面与动线（外侧领养草坪已撤销，C区直接留室内围栏门）</figcaption></figure>
  <figure><img src="plant-cutaway.png"><figcaption>掀顶全厂透视（中央走廊贯通全厂，再无烤火和烟囱）</figcaption></figure>
  <figure><img src="plant-repro.png"><figcaption>生殖线实拍（成油去掉头饰坐在托架里，头上直接插着无支架橙汁药液袋）</figcaption></figure>
  <figure><img src="plant-triptych.png"><figcaption>南排联景：2A擦净 -> 2B光头 -> 2C无火恐吓 -> 2E冷雾出桶 ｜ F区三砖墩＋西南单漏斗堆肥桶 ｜ E区看窗</figcaption></figure>
  <figure><img src="plant-exterior.png"><figcaption>北面村口外观（去掉西边外院后的完整红砖厂房立面）</figcaption></figure>
  <figure><img src="plant-back.png"><figcaption>背面外墙（干净利落，没有额外占地的围栏院）</figcaption></figure>
</div>
<figure style="margin-top:14px"><img src="plant-reception-nursery.png"><figcaption>A区进门与C区室内育幼栏（围栏开着一扇门，玩家直接走进来挑幼体带走）</figcaption></figure>

<h2>三、三台核心设备改造前后看点</h2>
<figure><img src="machines-sheet.png"><figcaption>1.去架产台加头顶药液袋｜2.无蓝冰工业定型台接单漏斗｜3.压榨槽三脚压砖墩＋西南单漏斗通单堆肥桶｜4.槽底斜坡汇聚结构</figcaption></figure>

<h2>四、成品与野外道具（饱满大馒头、针口药液袋、麻醉诱捕盒）</h2>
<figure><img src="items-sheet.png"><figcaption>全四档同表情纯色大小馒头（大馒头已改饱满脸颊）、无支架橙汁药液袋、多面防病药、麻醉甜食诱捕盒</figcaption></figure>
<figure style="margin-top:14px"><img src="props-3d.png"><figcaption>无支架药液袋插头上效果 与 麻醉诱捕盒（吃掉甜食、侧瓶液面同步减少，魔理沙吃完当场睡着被捉）</figcaption></figure>
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-v4')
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
    print('Rendered Milestone 4 factory previews to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()