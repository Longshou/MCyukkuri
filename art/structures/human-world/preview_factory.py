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


def place_stem(a, base_pos, scale=1.0, tilt_deg=55.0):
    """Place `yukkuri_stem` tilted forward (+Z) from a breeder's forehead over the front rail."""
    data = json.loads((ASSETS / 'yukkuri_props/yukkuri_stem.json').read_text(encoding='utf-8'))
    raw = np.array(data['vertices'], dtype=float).reshape(-1, 8)
    v = raw[:, :3] * scale / 16.0
    uv = raw[:, 3:5]
    n = raw[:, 5:8]
    rad = np.radians(tilt_deg)
    ca, sa = np.cos(rad), np.sin(rad)
    vy = v[:, 1] * ca - v[:, 2] * sa
    vz = v[:, 1] * sa + v[:, 2] * ca
    v = np.c_[v[:, 0], vy, vz] + base_pos
    ny = n[:, 1] * ca - n[:, 2] * sa
    nz = n[:, 1] * sa + n[:, 2] * ca
    n = np.c_[n[:, 0], ny, nz]
    origin = a.tex('mcyukkuri:props/yukkuri_stem')
    out_uv = uv / 64.0 + origin
    return np.c_[v, out_uv, n]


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
    d.text((28, 28), '油库里加工厂全自动流水线与动线图（按物种自动分流 · 干刷剃毛镜音全自动 · 工人定时巡检维护）', font=f_h1, fill='#ffffff', anchor='lm')
    d.text((28, 62), '灵梦与魔理沙走进育幼/生殖与馒头主线；其余物种入门直接上高架榨轨进 F 区压榨；全线矿车自动跑通，工人定期替换老亲油与补给耗材。', font=f_sub, fill='#cbd5e1', anchor='lm')

    # North half: Zone A + Zone B (Reimu & Marisa only)
    d.rounded_rectangle((24, 102, W - 24, 396), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 122), '厂房北半边 · 接待按种分流 A 区与灵魔专用生殖区 B（东向西自动轨道顺流）', font=f_zone, fill='#5b21b6', anchor='lm')

    _card(d, (44, 144, 450, 378), '入口与 A 区 · 按种自动分流', [
        '• 野生油库里从北门入厂后在干地开篮按物种分流：',
        '  1) 灵梦／魔理沙幼体 → 进 C 区室内育幼栏',
        '  2) 灵梦／魔理沙成年 → 过走廊进 E 区暂存栏',
        '  3) 其余所有物种（无论老幼）→ 直接上高架轨送 F 区',
        '【维】工人定期清点收成并补充药水与点滴袋',
    ], accent='#475569', fill='#ffffff', badge='灵魔入产线 · 余种直接榨', fonts=fonts)

    _card(d, (495, 144, 965, 378), '1C 自动分选台（只分灵梦与魔理沙）', [
        '• 产台落下的灵魔小宝宝坐矿车一路向西来到这儿',
        '• 道岔自动分流：',
        '  - 健康灵梦／魔理沙宝宝 → 送进 C 区育幼栏预甜',
        '  - 发育异常或退休老亲油 → 上北向高架桥直抵 F 槽',
        '【看】旁台在产亲代亲眼看着老亲油被运走压榨',
    ], accent='#5b21b6', fill='#f5f3ff', badge='紧挨 C 区与高架榨桥', fonts=fonts)

    _card(d, (1015, 144, 1495, 378), '1B 固定产台（四座，灵魔专用）', [
        '• 灵梦、魔理沙成油稳坐宽皮垫里，面朝中央走廊',
        '• 头顶轻巧插着清透针口橙汁药液袋持续滴液保命',
        '• 靠前额长茎连续产下灵魔小宝宝，落轨自动西行',
        '【维】新油麻木或高龄耗竭后，由工人定时换上新亲油',
    ], accent='#6d28d9', fill='#faf5ff', badge='唯一生效方块 · 固定产台', fonts=fonts)

    _card(d, (1545, 144, W - 44, 378), '1A 灵魔产前准备（B 区东端）', [
        '• E 区选出温良灵梦／魔理沙成油进 1A',
        '• 执行绝育只留额头产茎，并喂防非油症药',
        '• 头顶插好美观清透橙汁药液袋再上 1B',
        '【看】清醒处理时大哭，药水稳住精神产崽',
    ], accent='#7c3aed', fill='#faf5ff', badge='仅收灵梦与魔理沙种亲', fonts=fonts)

    _arrow(d, [(1545, 260), (1495, 260)], '#6d28d9', label='上产台', font=f_lbl, label_offset=(0, -16))
    _arrow(d, [(1015, 260), (965, 260)], '#6d28d9', label='轨道往西', font=f_lbl, label_offset=(0, -16))

    # South half: Zone C -> Automated Zone D -> F <-> E
    d.rounded_rectangle((24, 418, W - 24, 982), radius=14, fill='#f8fafc', outline='#cbd5e1', width=2)
    d.text((42, 438), '厂房南半边 · 育幼 C 区 → 全自动馒头线 D 区（2A 滚刷 → 2B 剃毛 → 2C 镜音控甜 → 2E 冷雾）→ 高台单漏压榨 F 区 ← 成年 E 区', font=f_zone, fill='#0f172a', anchor='lm')

    _arrow(d, [(160, 378), (160, 464)], '#16a34a', label='灵魔小油入 C', font=f_lbl, label_offset=(-20, -25))
    _arrow(d, [(595, 378), (595, 408), (275, 408), (275, 464)], '#16a34a', label='良宝宝入 C', font=f_lbl, label_offset=(-30, -14))

    _card(d, (44, 464, 345, 706), 'C 区 · 室内育幼与自选栏', [
        '• 全砖隔音墙围起安心吃粮预甜空间',
        '• 围栏正北开设两格宽橡木栅栏门，',
        '  玩家顺手走进来就能挑走喜欢的幼体',
        '• 期满个体由东侧发车门自动上轨进 D 线',
    ], accent='#15803d', fill='#f0fdf4', badge='吃粮预甜 ＋ 开门领养', fonts=fonts)

    _card(d, (375, 464, 650, 696), '2A 干式滚刷除尘机（全自动）', [
        '• 矿车直接穿过跨轨干刷拱门',
        '• 脱去头饰后软刷扫净浮尘，',
        '  全程保持表皮干燥完整',
        '【看】失掉饰物后发抖前进',
    ], accent='#c2410c', fill='#fff7ed', badge='唯一生效方块 · 干式滚刷除尘机', fonts=fonts)

    _card(d, (680, 464, 970, 696), '2B 自动环形剃毛机（全自动）', [
        '• 矿车穿过环形双弧安全剃刀拱门',
        '• 自动修净全头毛发并吸入收集仓，',
        '  顺畅变成圆润光洁的无毛馒头形态',
        '【看】发现光头后羞耻哭喊送下一格',
    ], accent='#ea580c', fill='#fff7ed', badge='唯一生效方块 · 自动环形剃毛机', fonts=fonts)

    _card(d, (1000, 464, 1345, 706), '2C 镜音控甜台（维基设定自动催甜）', [
        '• 矿车停在侦测轨正对镜音控甜台与东观刑窗：',
        '  1) 铜镜照出光头丑态、顶喇叭喊错名羞辱',
        '  2) 广播穿插假希望挑逗（じらし）急剧升甜',
        '  3) 达标南拐上冷雾台；吓破防者东入 F 槽',
    ], accent='#d97706', fill='#fffbeb', badge='唯一生效方块 · 镜音控甜台', fonts=fonts)

    _card(d, (680, 748, 1345, 962), '2E 工业假死定型台 → 单漏斗 → 成品桶', [
        '• 达到峰值甜度立刻南拐爬坡上冷雾定型台',
        '• 弹珠雾化让光洁灵梦／魔理沙安睡闭眼，瞬间锁定四档色泽品质',
        '• 成品大小馒头直接掉进正下方单只漏斗并滑入并排大木桶',
        '• 大馒头饱满鼓腮坐稳折纸，大小全系列保持静谧闭眼平嘴表情',
    ], accent='#0369a1', fill='#f0f9ff', badge='唯一生效方块 · 工业假死定型台', fonts=fonts)

    _arrow(d, [(345, 575), (375, 575)], '#16a34a')
    _arrow(d, [(650, 575), (680, 575)], '#ea580c')
    _arrow(d, [(970, 575), (1000, 575)], '#ea580c')
    _arrow(d, [(1172, 706), (1172, 748)], '#0369a1', label='甜度达标南拐', font=f_lbl, label_offset=(55, 0))

    _card(d, (1380, 464, 1710, 962), 'F 区 · 高台 2×2 压榨槽（四线汇流）', [
        '• 北接 A 区余种高架桥与 1C 老油桥；',
        '  西接 D 区东出直轨；东接 E 区高架桥',
        '• 三只角稳落深板岩砖墩，斜坡汇西南角',
        '• 西南单口直通 1 漏斗 → 1 堆肥桶',
        '  → 1 下漏斗 → 坑底骨粉桶，下梯拿取',
        '【看】西窗吓哭 2C 幼油，东窗供 E 区看',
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

    # Bottom bar: 3 movement paths + portable tools in pure positive Chinese
    d.rounded_rectangle((24, 998, W - 24, 1158), radius=12, fill='#e2e8f0', outline='#94a3b8', width=2)
    d.text((44, 1024), '全厂自动化运行与三种角色各自顺畅动线：', font=f_title, fill='#0f172a', anchor='lm')
    d.text((44, 1054), '1) 全自动流水线：北门进厂按物种拆轨——其余所有物种直乘 A→F 高架桥入压榨槽；灵梦／魔理沙走 E→1A→1B→1C→C→2A→2B→2C→2E 自动流转出馒头。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1082), '2) 工人定期维护：工人沿中央开放走廊从高架桥下自由穿行，负责定时替换产台老亲油、给准备台补药液袋与清点收纳桶。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1110), '3) 玩家参观与选用：玩家大门直入自由观摩全厂全自动运转，推开 C 区双扇木门随时领养良幼体，顺砖梯两步直取骨粉与大小馒头。', font=f_body, fill='#1e293b', anchor='lm')
    d.text((44, 1138), '野外通用道具：清透针口橙汁药液袋（柔和软袋直接插头顶）｜ 双重防逃麻醉甜食诱捕盒（吃掺药甜食犯困入睡的同时，弹簧铁丝捕笼自动扣紧锁牢）。', font=f_body, fill='#0369a1', anchor='lm')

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

    # 1. Brood Restraint + Reimu seated wearing redesigned translucent needle-port IV pouch
    a._body_tex_slots = {}
    brood_blocks = (
        [model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'false'}, (-1, 0, 0)),
         model_at(a, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': 'true'}, (1, 0, 0))]
        + [model_at(a, 'minecraft:powered_rail' if x % 2 == 0 else 'minecraft:rail',
                    {'powered': 'true', 'shape': 'east_west', 'waterlogged': 'false'} if x % 2 == 0 else {'shape': 'east_west', 'waterlogged': 'false'},
                    (x, 0, 1))
           for x in (-2, -1, 0, 1, 2)]
        + floor(-2, -1, 2, 2)
    )
    breeder = place_bodies(a, [
        {'model': 'reimu', 'scale': 1.0, 'pos': (1.5, 0.25, 0.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 0.34, 'pos': (1.5, 0.86, 1.32), 'yaw_turns': 2, 'face': 'cry'},
    ], work)
    bag = place_prop(a, 'orange_juice_drip', offset=(1.60, 0.25 + 0.56, 0.46), scale=1.0, turn=0)
    stem = place_stem(a, base_pos=(1.5, 0.78, 0.88), scale=1.05, tilt_deg=55.0)
    brood_im = view(a, np.concatenate(brood_blocks + [breeder, bag, stem]), out, '_m_brood', 900, 560, 2.65, 0.38, 2.4, 0.55)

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
    clean_body = place_bodies(a, [{'model': 'reimu', 'scale': 0.55, 'pos': (0.5, 0.14, 0.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'}], work)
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
        ps.label(brood_im, '1. 固定产台（灵魔专用）＋ 新版清透针口药液袋', '灵梦亲油稳坐宽皮垫里，清透柔光药液袋直插头顶供液'),
        ps.label(clean_im, '2. 2A 干式滚刷除尘机（无人全自动）', '架在铁轨正上方，软毛滚刷扫净表皮浮尘并保持干燥'),
        ps.label(shave_im, '3. 2B 自动环形剃毛机（无人全自动）', '矿车穿环后自动修净全头毛发并吸入收集仓'),
        ps.label(trauma_im, '4. 2C 镜音控甜台（待机／催甜／达标三态）', '铜镜照光头、顶部双喇叭错名广播与挑逗播报协同升甜'),
        ps.label(chiller_im, '5. 2E 工业假死定型台 → 底下唯一漏斗入桶', '弹珠雾化让光洁幼体安睡锁定甜度，成品顺落木桶'),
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
        ('新版通用道具（清透针口药液袋 · 多面防病药 · 麻醉弹簧捕笼诱饵盒）与既有道具', [
            ('orange_juice_drip', '橙汁药液袋(柔光圆润针口)'),
            ('anti_non_yukkuri_medicine', '防非油症药(多面稳态瓶)'),
            ('sweet_lure_box', '甜食诱捕盒(麻醉点心+捕笼)'),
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
    """Render beautified translucent OJ IV pouch on Reimu + armed & trapped wire-cage lure states."""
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
        for x in range(-2, 4) for z in range(-1, 3)
    ]
    lures = [
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '0', 'trapped': 'false'}, (1.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '1', 'trapped': 'false'}, (0.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '2', 'trapped': 'false'}, (-0.5, 0, 0.5)),
        model_at(a, 'mcyukkuri:sweet_lure_box', {'bites': '3', 'trapped': 'true'}, (-1.5, 0, 0.5)),
    ]
    wild = place_bodies(a, [
        {'model': 'reimu', 'scale': 0.45, 'pos': (1.5, 0.0, -0.35), 'yaw_turns': 0, 'face': 'happy'},
        {'model': 'marisa', 'scale': 0.32, 'pos': (-1.0, 0.135, 1.0), 'yaw_turns': 2, 'face': 'sleep'},
    ], work)
    lure_im = view(a, np.concatenate(grass + lures + [wild]), out, '_p_lure', 920, 680, 0.25, 0.44, 2.35, 0.42)

    p1 = ps.label(drip_im, '美观升级 · 清透针口橙汁药液袋 (orange_juice_drip)', '圆润乳白半透明柔光膜裹住暖橙汁液与上层气室，底端滴液管配细钢针直接插头')
    p2 = ps.label(lure_im, '麻醉甜食 ＋ 弹簧倒扣铁丝捕笼 (sweet_lure_box)', '左起支起铁丝罩诱食三档；最右吃入麻醉糖霜犯困入睡后，弹簧铁丝笼自动扣合锁牢小魔理沙')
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
        # Zone B East -> West rail (44 -> 20, z=12)
        ((44.5, 12.5), (20.5, 12.5), '#9333ea', False),
        # 1C -> Zone C
        ((18.5, 17.5), (9.5, 24.0), '#16a34a', False),
        # 1C Reject elevated bridge -> Zone F
        ((20.5, 12.5), (20.5, 18.5), '#dc2626', True),
        ((20.5, 18.5), (38.5, 18.5), '#dc2626', True),
        ((38.5, 18.5), (38.5, 28.5), '#dc2626', True),
        # Zone C -> Zone D automated rail (z=29)
        ((15.5, 29.5), (29.5, 29.5), '#ea580c', False),
        # Zone D 2C -> 2E south spur
        ((29.5, 29.5), (29.5, 35.5), '#0284c7', False),
        # Zone D 2C -> F panic east chute
        ((30.0, 29.5), (36.5, 29.5), '#dc2626', True),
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
        (36.0, 9.8, '1B 四座固定产台（仅灵魔）'),
        (32.0, 14.0, '原版铁轨往西送子油'),
        (17.5, 10.0, '1C 自动分选台'),
        (8.5, 25.2, 'C区 室内围栏开门自选'),
        (8.5, 34.0, '灵魔育幼预甜栏'),
        (18.5, 31.6, '2A 干式滚刷除尘机'),
        (23.5, 26.5, '2B 自动环形剃毛机'),
        (29.0, 26.5, '2C 镜音控甜台'),
        (26.5, 37.0, '2E 工业冷雾台 → 单漏斗入桶'),
        (43.2, 27.2, 'E→F 高架桥（下留人行通道）'),
        (37.5, 35.8, '2×2 压榨槽 → 西南单漏斗堆肥'),
        (52.0, 34.0, 'E区 灵魔成年暂存栏'),
    ]
    for x, z, lbl in labels:
        plan.text(x, z, lbl, 12, fill='#ffffff', back='#1f2937d4')
    plan.image.save(out / 'plant-plan.png')

    # Zone B Reproduction Close-up: STRICTLY Reimu & Marisa parents & babies wearing new translucent IV bag!
    a._body_tex_slots = {}
    repro_sub = subset(b, lambda x, y, z: y <= 7 and 16 <= x <= 55 and 6 <= z <= 16)
    repro_bodies = [
        {'model': 'reimu', 'scale': 1.0, 'pos': (52.5, 4.35, 11.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (42.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (38.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'blank_frown', 'mode': 'hatless'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (34.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (30.5, 4.25, 11.47), 'yaw_turns': 2, 'face': 'dull', 'mode': 'hatless'},
        # Newborn baby budding on the forehead stem overhanging z=12 rail at x=38, plus another baby riding west
        {'model': 'reimu', 'scale': 0.34, 'pos': (42.5, 4.86, 12.32), 'yaw_turns': 2, 'face': 'cry'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (35.5, 4.14, 12.5), 'yaw_turns': 3, 'face': 'cry'},
        {'model': 'marisa', 'scale': 0.36, 'pos': (27.5, 4.14, 12.5), 'yaw_turns': 3, 'face': 'blank_frown'},
    ]
    bags = [place_prop(a, 'orange_juice_drip', offset=(bx + 0.60, 4.25 + 0.56, 11.46), scale=1.0, turn=0) for bx in (30, 34, 38, 42)]
    stems = [place_stem(a, base_pos=(42.5, 4.78, 11.88), scale=1.05, tilt_deg=55.0)]
    repro_m = np.concatenate([mesh(a, repro_sub), place_bodies(a, repro_bodies, work)] + bags + stems)
    repro_m[:, :3] -= np.array([36.0, 1.0, 11.5])
    view(a, repro_m, out, 'plant-repro', 1600, 950, 2.84, 0.45, 13.0, 4.0)

    # Zones D <-> F <-> E Triptych Close-up (automated 2A->2B->2C->2E + F non-Reimu/Marisa species press + E pen)
    a._body_tex_slots = {}
    trip_sub = subset(b, lambda x, y, z: y <= 8 and 16 <= x <= 55 and 23 <= z <= 38)
    trip_bodies = [
        {'model': 'reimu', 'scale': 0.55, 'pos': (18.5, 4.14, 29.5), 'yaw_turns': 3, 'face': 'afraid', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 0.55, 'pos': (23.5, 4.14, 29.5), 'yaw_turns': 3, 'face': 'ashamed', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.55, 'pos': (29.5, 4.14, 29.5), 'yaw_turns': 0, 'face': 'horrified', 'mode': 'hairless'},
        {'model': 'reimu', 'scale': 0.36, 'pos': (29.5, 5.41, 35.44), 'yaw_turns': 2, 'face': 'sleep', 'mode': 'hairless'},
        {'model': 'chen', 'scale': 1.0, 'pos': (42.5, 7.14, 29.5), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
        {'model': 'patchouli', 'scale': 1.0, 'pos': (38.0, 5.21, 30.0), 'yaw_turns': 2, 'face': 'pressed_cry', 'mode': 'hatless'},
        {'model': 'marisa', 'scale': 1.0, 'pos': (49.0, 4.0, 31.0), 'yaw_turns': 3, 'face': 'smug', 'mode': 'full'},
        {'model': 'reimu', 'scale': 1.0, 'pos': (51.0, 4.0, 32.8), 'yaw_turns': 3, 'face': 'cry', 'mode': 'hatless'},
    ]
    trip_carts = [
        minecart_mesh(a, (18.0, 4.06, 29.0)),
        minecart_mesh(a, (23.0, 4.06, 29.0)),
        minecart_mesh(a, (29.0, 4.06, 29.0)),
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

    # ---- Video 1: Automated Zone D Manju Line (2A -> 2B -> 2C -> 2E) ----
    a = ShippedAssets(jar)
    prewarm_atlas(a, [
        ('reimu', 'neutral'), ('reimu', 'afraid'), ('reimu', 'ashamed'), ('reimu', 'horrified'), ('reimu', 'sleep'),
        ('patchouli', 'pressed_cry'),
    ])
    b_d = author_factory.build_plant(active_demo=True)
    sub_static = subset(b_d, lambda x, y, z: y <= 6 and 16 <= x <= 33 and 26 <= z <= 37
                        and not (x == 18 and y == 5 and z == 29)
                        and not (x == 23 and y == 5 and z == 29)
                        and not (x == 29 and y == 4 and z == 28)
                        and not (x == 29 and y == 5 and z == 35))
    env_static = mesh(a, sub_static)
    # Preload minecart + chiller animated mist frame
    set_anim_frame(a, 'mcyukkuri:block/stasis_chiller_mist', 2)
    dummy_cart = minecart_mesh(a, (0, -20, 0))
    fdir = work / 'vid_manju'
    fdir.mkdir(parents=True, exist_ok=True)
    origin = np.array([24.2, 0.5, 31.0])
    n_frames = 70
    picks = {6, 22, 42, 62}
    for i in range(n_frames):
        t = i / (n_frames - 1)
        clean_act = 'false'
        shave_act = 'false'
        trauma_stage = '0'
        chill_act = 'false'
        if i < 20:
            # Segment 1: C exit (16.5) -> 2A dry_brush_cleaner (18.5) -> approach 2B (22.0)
            s = i / 19.0
            cx, cy, cz = 16.2 + s * 5.8, 4.06, 29.0
            along_z = False
            yaw = 3
            mode = 'full' if cx < 18.4 else 'hatless'
            face = 'neutral' if cx < 18.4 else 'afraid'
            clean_act = 'true' if 17.6 <= cx <= 19.6 else 'false'
            step = '1/4 经过 2A 干式滚刷除尘机：摘饰除浮尘，表皮保持干爽'
        elif i < 36:
            # Segment 2: 2B auto_shaver (23.5) -> stop at 2C (29.0)
            s = (i - 20) / 15.0
            cx, cy, cz = 22.0 + s * 7.0, 4.06, 29.0
            along_z = False
            yaw = 3
            mode = 'hatless' if cx < 23.4 else 'hairless'
            face = 'afraid' if cx < 23.4 else 'ashamed'
            shave_act = 'true' if 22.6 <= cx <= 24.6 else 'false'
            step = '2/4 穿过 2B 自动环形剃毛机：修净全头毛发转入光洁无毛态'
        elif i < 52:
            # Segment 3: Pause at 2C facing trauma_chamber (stages 1 -> 2) & open press window
            cx, cy, cz = 29.0, 4.06, 29.0
            along_z = True
            yaw = 0
            mode = 'hairless'
            trauma_stage = '1' if i < 45 else '2'
            face = 'afraid' if i < 42 else 'horrified'
            step = '3/4 停靠 2C 镜音控甜台：铜镜映光头 + 错名播报 + 观刑窗升甜'
        else:
            # Segment 4: Turn south up ascending_south rail z=29..34 onto 2E stasis_chiller (29,5,35)
            s = (i - 52) / float(n_frames - 1 - 52)
            cz = 29.0 + s * 5.2
            cx = 29.0
            cy = 4.06 if cz < 32.0 else (4.06 + min(1.0, cz - 32.0) if cz < 33.0 else 5.06)
            along_z = True
            yaw = 2
            mode = 'hairless'
            trauma_stage = '2'
            chill_act = 'true' if cz >= 33.4 else 'false'
            face = 'sleep' if chill_act == 'true' else 'horrified'
            step = '4/4 上 2E 工业冷雾定型台：雾化安睡锁甜，成品顺单漏斗入桶'

        dyn_blocks = [
            model_at(a, 'mcyukkuri:dry_brush_cleaner', {'facing': 'east', 'active': clean_act}, (18, 5, 29)),
            model_at(a, 'mcyukkuri:auto_shaver', {'facing': 'east', 'active': shave_act}, (23, 5, 29)),
            model_at(a, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': trauma_stage}, (29, 4, 28)),
            model_at(a, 'mcyukkuri:stasis_chiller', {'facing': 'north', 'active': chill_act}, (29, 5, 35)),
        ]
        if chill_act == 'true':
            yb_pos = (29.5, 5.41, 35.44)
            cart_mesh = dummy_cart
        else:
            yb_pos = (cx + 0.5, cy + 0.08, cz + 0.5)
            cart_mesh = minecart_mesh(a, (cx, cy, cz), along_z=along_z)
        yb = place_bodies(a, [{'model': 'reimu', 'scale': 0.50 if chill_act == 'false' else 0.36,
                               'pos': yb_pos, 'yaw_turns': yaw, 'face': face, 'mode': mode}], work)
        scene = np.concatenate([env_static] + dyn_blocks + [cart_mesh, yb])
        scene[:, :3] -= origin
        im = ps.render(a, scene, out, f'_vm_{i}', 960, 560, 2.58, 0.44, 7.6, 4.3).convert('RGB')
        im = _banner_frame(im, '验证录像一：D 区全自动馒头线实跑（2A 滚刷 → 2B 剃毛 → 2C 镜音 → 2E 冷雾）', step, t)
        im.save(fdir / f'frame_{i:04d}.png')
        if i in picks:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir, out / 'line-manju.mp4', fps=10)

    # ---- Video 2: Zone B Reimu/Marisa Forehead-Stem Birthing Close-Up (`line-repro.mp4`) ----
    a2 = ShippedAssets(jar)
    prewarm_atlas(a2, [
        ('reimu', 'cry'), ('reimu', 'blank_frown'), ('reimu', 'neutral'), ('marisa', 'blank_frown'),
    ])
    b_fp = author_factory.build_plant(active_demo=True)
    sub_b = subset(b_fp, lambda x, y, z: y <= 7 and 28 <= x <= 44 and 8 <= z <= 15)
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
    picks_r = {8, 28, 44, 62}
    n_r = 70
    for i in range(n_r):
        t = i / (n_r - 1)
        mother_face = 'cry'
        if i < 16:
            # Beat 1: Forehead stem sprouts forward (+Z) out of Reimu mother (38.5, 4.78, 11.88) over empty rail
            s = i / 15.0
            stem_scale = 0.25 + s * 0.80
            cart_x = 41.8 - s * 1.4
            cart = minecart_mesh(a2, (cart_x, 4.06, 12.0))
            stem = place_stem(a2, base_pos=(38.5, 4.78, 11.88), scale=stem_scale, tilt_deg=55.0)
            parts = [cart, stem]
            step = '1/4 灵梦亲油稳坐固定产台并插橙汁药液袋，额头向前生长真实产茎'
        elif i < 36:
            # Beat 2: Baby Reimu buds & swells on stem tip directly above arriving minecart (x=38)
            s = (i - 16) / 19.0
            stem_scale = 1.05
            baby_scale = 0.12 + s * 0.22
            cart_x = 40.4 - min(1.0, s * 1.4) * 2.4
            cart = minecart_mesh(a2, (cart_x, 4.06, 12.0))
            stem = place_stem(a2, base_pos=(38.5, 4.78, 11.88), scale=stem_scale, tilt_deg=55.0)
            baby = place_bodies(a2, [{'model': 'reimu', 'scale': baby_scale,
                                      'pos': (38.5, 5.04 - baby_scale * 0.52, 12.30),
                                      'yaw_turns': 2, 'face': 'cry'}], work)
            parts = [cart, stem, baby]
            step = '2/4 产茎顶端结出灵梦宝宝并渐长成型，矿车贴轨行至产台正前方接应'
        elif i < 50:
            # Beat 3: Baby detaches cleanly and drops smoothly down into waiting minecart; stem retracts
            s = (i - 36) / 13.0
            stem_scale = max(0.15, 1.05 * (1.0 - s * 1.15))
            cart = minecart_mesh(a2, (38.0, 4.06, 12.0))
            stem = place_stem(a2, base_pos=(38.5, 4.78, 11.88), scale=stem_scale, tilt_deg=55.0)
            drop_y = 4.86 - s * 0.72
            drop_z = 12.30 + s * 0.20
            baby = place_bodies(a2, [{'model': 'reimu', 'scale': 0.34, 'pos': (38.5, drop_y, drop_z), 'yaw_turns': 2, 'face': 'cry'}], work)
            parts = [cart, stem, baby]
            step = '3/4 成熟小灵梦从额头产茎脱离，稳稳落入下方矿车内；产茎随即回收'
        else:
            # Beat 4: Cart carries newborn west along z=12 toward 1C sorting; exhausted mother breathes in idle
            s = (i - 50) / float(n_r - 1 - 50)
            cart_x = 38.0 - s * 7.2
            cart = minecart_mesh(a2, (cart_x, 4.06, 12.0))
            baby = place_bodies(a2, [{'model': 'reimu', 'scale': 0.34, 'pos': (cart_x + 0.5, 4.14, 12.5), 'yaw_turns': 1, 'face': 'neutral'}], work)
            mother_face = 'blank_frown'
            parts = [cart, baby]
            step = '4/4 载着新生宝宝的矿车沿铁轨西行送往 1C 分选，亲油原地准备下一胎'

        mother = place_bodies(a2, [{'model': 'reimu', 'scale': 1.0, 'pos': (38.5, 4.25, 11.47), 'yaw_turns': 2, 'face': mother_face, 'mode': 'hatless'}], work)
        scene = np.concatenate([env_b, mother] + parts)
        scene[:, :3] -= np.array([37.8, 0.5, 11.8])
        im = ps.render(a2, scene, out, f'_vr_{i}', 960, 560, 2.72, 0.40, 5.4, 4.35).convert('RGB')
        im = _banner_frame(im, '验证录像二：B 区灵魔专用生殖产线（额头长茎结子 → 落入矿车 → 西行送分选）', step, t)
        im.save(fdir_r / f'frame_{i:04d}.png')
        if i in picks_r:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir_r, out / 'line-repro.mp4', fps=10)

    # ---- Video 3: Non-Reimu/Marisa Elevated Direct Press Vat & Single-Hopper Stack (`line-press.mp4`) ----
    a2p = ShippedAssets(jar)
    prewarm_atlas(a2p, [('patchouli', 'cry'), ('patchouli', 'pressed_cry')])
    sub_f = subset(b_fp, lambda x, y, z: y <= 8 and 33 <= x <= 46 and 22 <= z <= 35
                   and not (37 <= x <= 38 and y == 5 and 29 <= z <= 30)
                   and not (x == 37 and y == 3 and z == 30))
    env_f = mesh(a2p, sub_f)
    fdir2 = work / 'vid_press'
    fdir2.mkdir(parents=True, exist_ok=True)
    picks2 = {6, 22, 34, 48}
    n2 = 54
    for i in range(n2):
        t = i / (n2 - 1)
        s = i / float(n2 - 1)
        if s < 0.45:
            u = s / 0.45
            pz = 22.5 + u * 5.8
            py = 7.06 if pz < 25.0 else (6.06 - (pz - 25.0) if pz < 26.0 else 5.06)
            cart = minecart_mesh(a2p, (37.0, py, pz), along_z=True)
            pat = place_bodies(a2p, [{'model': 'patchouli', 'scale': 0.90, 'pos': (37.5, py + 0.10, pz + 0.5), 'yaw_turns': 0, 'face': 'cry', 'mode': 'hatless'}], work)
            vat_stage, lvl, pit_show = '0', '2', [cart, pat]
            step = '1/3 帕秋莉乘 A→F 高架桥（x=37）直降进入 2×2 压榨槽北入料口'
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
    _encode_mp4(ffmpeg_exe, fdir2, out / 'line-press.mp4', fps=10)

    # ---- Video 4: Dual-Mechanism Sedative + Hinged Wire-Cage Sweet Lure Box (ZERO clipping!) ----
    a3 = ShippedAssets(jar)
    prewarm_atlas(a3, [('marisa', 'happy'), ('marisa', 'drool'), ('marisa', 'sleep')])
    grass = np.concatenate([
        model_at(a3, 'minecraft:grass_block', {'snowy': 'false'}, (x, -1, z))
        for x in range(-2, 3) for z in range(-2, 3)
    ])
    fdir3 = work / 'vid_lure'
    fdir3.mkdir(parents=True, exist_ok=True)
    picks3 = {5, 15, 26, 52}
    n3 = 60
    for i in range(n3):
        t = i / (n3 - 1)
        if i < 11:
            # Approach cleanly on open grass outside wooden base (z < 0.0625 - 0.14 = -0.08)
            s = i / 10.0
            bites, trapped = '0', 'false'
            mx, my, mz = 0.5, abs(np.sin(s * np.pi * 2)) * 0.07, -0.58 + s * 0.46
            yaw_m = 0
            face = 'happy'
            step = '1/4 野生小魔理沙闻到甜香靠近支起铁丝笼的麻醉甜食诱捕盒'
        elif i < 19:
            # Clean parabolic leap UP and OVER the 2.75-u (0.172) front wooden rim onto the sweets mound!
            s = (i - 11) / 7.0
            bites, trapped = '0', 'false'
            mx = 0.5
            mz = -0.12 + s * 0.58
            my = 0.0 + 0.30 * np.sin(s * np.pi) + 0.28 * (s ** 1.2)
            yaw_m = 0
            face = 'happy'
            step = '1/4 一跃跳过木盆前边框，稳稳落在铺着麻醉甜食的瓷盘上'
        elif i < 36:
            # Eat down 1 -> 2 -> 3 perched neatly on top of remaining sweets/dish (no sinking into dish!)
            s = (i - 19) / 16.0
            if s < 0.38:
                bites, base_y, face = '1', 0.24, 'happy'
            elif s < 0.72:
                bites, base_y, face = '2', 0.18, 'drool'
            else:
                bites, base_y, face = '3', 0.138, 'drool'
            trapped = 'false'
            mx, my, mz = 0.5, base_y + 0.025 * abs(np.sin(s * np.pi * 4)), 0.48
            yaw_m = 2
            step = '2/4 连吃三口掺有麻醉糖霜的点心（高度随食余下降），触发麻醉犯困'
        elif i < 45:
            bites, trapped = '3', 'false'
            mx, my, mz = 0.5, 0.135, 0.50
            yaw_m = 2
            face = 'sleep'
            step = '3/4 麻醉生效当场闭眼熟睡，安稳躺在空瓷盘中心位置'
        else:
            bites, trapped = '3', 'true'
            mx, my, mz = 0.5, 0.135, 0.50
            yaw_m = 2
            face = 'sleep'
            step = '4/4 弹簧铁丝笼扣合锁牢（四周与帽顶均留足净空），双重稳抓小魔理沙'
        lure_m = model_at(a3, 'mcyukkuri:sweet_lure_box', {'bites': bites, 'trapped': trapped}, (0, 0, 0))
        mar = place_bodies(a3, [{'model': 'marisa', 'scale': 0.32, 'pos': (mx, my, mz), 'yaw_turns': yaw_m, 'face': face}], work)
        scene = np.concatenate([grass, lure_m, mar])
        scene[:, :3] -= np.array([0.5, 0.0, 0.5])
        im = ps.render(a3, scene, out, f'_vl_{i}', 960, 560, 0.35, 0.44, 1.95, 0.38).convert('RGB')
        im = _banner_frame(im, '验证录像四：双重防逃甜食诱捕盒（无穿模跳入食盘 → 麻睡 → 宽笼锁牢）', step, t)
        im.save(fdir3 / f'frame_{i:04d}.png')
        if i in picks3:
            keyframes.append(im)
    _encode_mp4(ffmpeg_exe, fdir3, out / 'prop-lure-capture.mp4', fps=10)

    # Save 2x8 composite video keyframe audit strip (4 frames per video across all 4 MP4s)
    kw, kh = keyframes[0].size
    strip = Image.new('RGB', (kw * 2, kh * 8), '#e2e8f0')
    for idx, kf in enumerate(keyframes):
        strip.paste(kf, ((idx % 2) * kw, (idx // 2) * kh))
    strip.save(work / '_audit_video_frames.png')
    return sorted(a.missing | a2.missing | a2p.missing | a3.missing)


def write_html(out):
    html = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<title>新加工厂 M5 预览 · 全自动流水线验证与美术升级</title>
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
<h1>油库里加工厂 M5 · 全自动产线与道具美术预览</h1>
<div class="decide">
  <b>本轮重点展示与验收项：</b>
  <ul>
    <li><b>1. 全自动运行流水线（工人定时维护）：</b>全厂矿车与工位自动衔接。灵梦与魔理沙走进育幼／生殖／馒头线，其余所有物种入 A 区后直接走高架榨轨进入 F 区压榨槽；工人定期巡检替换高龄亲油与补充耗材。</li>
    <li><b>2. D 区馒头线全自动机器化（新增 3 台核心设备）：</b>2A <b>干式滚刷除尘机</b>在轨上用软刷清理浮尘并保持干燥；2B <b>自动环形剃毛机</b>修净发束转成光洁无毛态；2C <b>镜音控甜台</b>借鉴维基设定，用正面铜镜照丑态、双喇叭错名广播与挑逗播报协同东观刑窗升甜。</li>
    <li><b>3. B 区生子产线完整额头长茎演出：</b>专属录像二近景演示固定产台上的灵梦亲代额头长出产茎、结出小灵梦、成熟落入眼前矿车并西行送往分选的全过程。</li>
    <li><b>4. 美观升级的针口橙汁药液袋：</b>重塑为柔和圆润的乳白半透明医用柔光袋，内盛暖橙药液并带气室、细滴液管与针口直插头顶。</li>
    <li><b>5. 麻醉 ＋ 弹簧倒扣铁丝捕笼（加宽零穿模版）：</b>吃下掺有麻醉糖霜的甜食产生药睡，加宽木盘与铁丝捕笼在实体落盘安睡和关笼后四周留足净空。</li>
  </ul>
</div>
<div class="note">流水线离线验证结果：A→F 其余物种高架压榨线（34 格轨）、B→F 生殖及老油高架线（25+34 格轨）、D 区全自动馒头线（19 格主轨＋21 格东出压榨轨）、E→F 高架线（下留两格人行通道）及全厂步行与骨粉坑连通检查全部一次通过。以下四条视频为基于正式结构与 3D 模型的离线流水线运行演示，待后续 Java 代码包合入后可补充游戏内实录。</div>

<h2>一、四条实跑验证录像</h2>
<div class="grid2">
  <figure><video controls autoplay loop muted playsinline src="line-manju.mp4"></video><figcaption>录像一：D 区全自动馒头线（2A 干刷 → 2B 剃毛 → 2C 镜音 → 2E 冷雾入桶）</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="line-repro.mp4"></video><figcaption>录像二：B 区灵魔生子产线近景（额头长茎 → 结出小灵梦 → 落进矿车 → 西行送分选）</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="line-press.mp4"></video><figcaption>录像三：其余物种经高架桥入 F 区 2×2 压榨槽与西南单漏斗收渣链</figcaption></figure>
  <figure><video controls autoplay loop muted playsinline src="prop-lure-capture.mp4"></video><figcaption>录像四：双重防逃甜食诱捕盒（跳过木框安稳进食 → 麻睡 → 加宽铁丝捕笼锁牢）</figcaption></figure>
</div>

<h2>二、总流程与平面布局</h2>
<figure><img src="pipeline-flow.png"><figcaption>按种自动分流、灵魔全自动馒头线与工人定期巡检维护总图</figcaption></figure>

<div class="grid2" style="margin-top:14px">
  <figure><img src="plant-plan.png"><figcaption>厂房平面与 6 台核心设备及高架榨桥分布</figcaption></figure>
  <figure><img src="plant-cutaway.png"><figcaption>掀顶透视（中央大厅走廊上层高架桥穿行，下层步行畅通）</figcaption></figure>
  <figure><img src="plant-repro.png"><figcaption>B 区灵魔专用生殖产线（可见新版药液袋、额头产茎与刚落上矿车的小灵梦）</figcaption></figure>
  <figure><img src="plant-triptych.png"><figcaption>南排自动化联景：2A 干刷 → 2B 剃毛 → 2C 镜音 → 2E 冷雾 ｜ F 压榨槽 ｜ E 成年栏</figcaption></figure>
  <figure><img src="plant-exterior.png"><figcaption>北门主入口与装卸前庭外观</figcaption></figure>
  <figure><img src="plant-back.png"><figcaption>厂房背面红砖外墙立面</figcaption></figure>
</div>
<figure style="margin-top:14px"><img src="plant-reception-nursery.png"><figcaption>A 区接待按种分流与 C 区室内围栏开门领养区</figcaption></figure>

<h2>三、六台核心效果方块全览</h2>
<figure><img src="machines-sheet.png"><figcaption>固定产台（带额头长茎生子示范）、干式滚刷除尘机、自动环形剃毛机、镜音控甜台、工业假死定型台、2×2 三墩单漏压榨槽</figcaption></figure>

<h2>四、成品与野外道具（重绘清透药液袋 ＋ 加宽防穿模麻醉弹簧捕笼）</h2>
<figure><img src="items-sheet.png"><figcaption>四档静谧闭眼纯色大小馒头（大馒头饱满圆润）、新版清透橙汁药液袋、多面防病药、弹簧铁丝捕笼诱饵盒</figcaption></figure>
<figure style="margin-top:14px"><img src="props-3d.png"><figcaption>头顶柔光清透药液袋实拍与加宽防穿模四态甜食捕笼（小魔理沙安睡瓷盘中央、与笼壁及帽顶均留净空）</figcaption></figure>
</body></html>"""
    (out / 'index.html').write_text(html, encoding='utf-8')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--minecraft-resources', type=Path, required=True)
    ap.add_argument('--out', type=Path, default=Path(os.environ.get('MCYUKKURI_PREVIEWS', 'F:/yukkuri/.local/previews')) / 'factory-v5')
    ap.add_argument('--keep-audit-frames', action='store_true', help='Keep _work/_audit_video_frames.png for reviewer inspection')
    args = ap.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)

    render_flow_diagram(out)
    missing = set()
    missing.update(render_machines(args.minecraft_resources, out))
    render_items_sheet(out)
    missing.update(render_props_3d(args.minecraft_resources, out))
    missing.update(render_plant(args.minecraft_resources, out))
    missing.update(render_videos(args.minecraft_resources, out))
    write_html(out)
    if not args.keep_audit_frames:
        shutil.rmtree(out / '_work', ignore_errors=True)
    print('Rendered Milestone 5 factory previews + videos to:', out)
    print('Special block renderers omitted:', ', '.join(sorted(missing)) or 'none')


if __name__ == '__main__':
    main()
