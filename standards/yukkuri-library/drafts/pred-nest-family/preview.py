"""Offline true-scale preview generator for the 2x2 large predator nest draft art.

Renders crisp PNG review sheets and an images-first HTML decision page into
`F:/yukkuri/.local/previews/pred-nest-family/` (or `--out DIR`):
  1. nest_alone.png            — 2x2 finished aerie (3/4, top-down, 1x1 scale comparison)
  2. family_sleep_babies.png   — true-scale family night: parents on two sides in a 135-degree V opening to the front, two 0.40-wide
                                 red young between, drawn at the real NestResting/NestLayout seats (iso + top-down)
  3. family_sleep_juveniles.png — newborns (0.18x) at the centre with both parents on the sides, and full-term
                                 pregnant mother (1.17 blk wide) centered with father on a side branch
  4. build_stages.png          — 4 progressive frame stages + finished aerie (3/4 & top-down)
  5. canopy_context.png        — Aerie nestled in an oak fork/canopy pocket + low-angle underside

Usage:
  <py> standards/yukkuri-library/drafts/pred-nest-family/preview.py [--out DIR]
"""
import argparse
import html
import json
import math
import os
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
SHARED = Path(subprocess.check_output(
    ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'],
    cwd=ROOT, text=True).strip()).parent
os.environ.setdefault('MCYUKKURI_VANILLA', str(SHARED / '.local/vanilla-ref/tex/assets/minecraft'))

sys.path[:0] = [
    str(ROOT / 'standards/yukkuri-library/drafts/care-props'),
    str(ROOT / 'scripts'),
]
import render_preview as R  # noqa: E402
from preview_block_model import mesh as block_mesh  # noqa: E402

ASSEMBLED = HERE / 'assembled'
YUK_DIR = ROOT / 'src/main/resources/assets/mcyukkuri'
BG_PANEL = (214, 226, 232, 255)
BG_HEADER = (36, 42, 48, 255)
FOLIAGE = [89, 174, 48]


def _font(size):
    for p in (os.environ.get('MCYUKKURI_FONT', ''), 'C:/Windows/Fonts/msyh.ttc',
              'C:/Windows/Fonts/msyhbd.ttc', 'C:/Windows/Fonts/simhei.ttf'):
        if p and Path(p).is_file():
            return ImageFont.truetype(p, size)
    return ImageFont.load_default()


def _cube(side, top=None):
    faces = {d: {'texture': '#s'} for d in ('north', 'south', 'east', 'west')}
    faces['up'] = faces['down'] = {'texture': '#t'}
    return {
        'elements': [{'from': [0, -16, 0], 'to': [16, 0, 16], 'faces': faces}],
        'textures': {'s': 'minecraft:block/' + side, 't': 'minecraft:block/' + (top or side)},
    }


def _mat_translate(tx, ty, tz):
    m = np.eye(4, dtype=np.float64)
    m[0, 3], m[1, 3], m[2, 3] = tx, ty, tz
    return m


def _mat_scale(sx, sy, sz):
    return np.diag([sx, sy, sz, 1.0]).astype(np.float64)


def _mat_rx(rad):
    c, s = math.cos(rad), math.sin(rad)
    return np.array([[1, 0, 0, 0], [0, c, -s, 0], [0, s, c, 0], [0, 0, 0, 1]], dtype=np.float64)


def _mat_ry(rad):
    c, s = math.cos(rad), math.sin(rad)
    return np.array([[c, 0, s, 0], [0, 1, 0, 0], [-s, 0, c, 0], [0, 0, 0, 1]], dtype=np.float64)


def _mat_rz(rad):
    c, s = math.cos(rad), math.sin(rad)
    return np.array([[c, -s, 0, 0], [s, c, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]], dtype=np.float64)


def _smoothstep(x):
    t = np.clip(x, 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def _deform_pregnancy(pts, belly):
    """Exact port of pose/Skin.java deformPregnancy (SWELL=0.26, LOW_WIDE=0.16, LOW_DEEP=0.06, LOW_FRONT=0.28)."""
    s = 1.0 + 0.26 * belly
    y = pts[:, 1]
    z = pts[:, 2]
    low = _smoothstep(y / 1.5) * (1.0 - _smoothstep((y - 1.5) / 4.5))
    front = np.where(z < 0.0, _smoothstep(-z / 4.0), 0.0)
    out = pts.copy()
    out[:, 0] = pts[:, 0] * s * (1.0 + 0.16 * belly * low)
    out[:, 1] = pts[:, 1] * s
    out[:, 2] = pts[:, 2] * s * (1.0 + (0.06 + 0.28 * front) * belly * low)
    return out


def _compose_world(bones, clip_tracks):
    """Exact port of pose/Compose.java local() and world() at t=0."""
    n = len(bones)
    pose = [[0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0] for _ in range(n)]
    for tr in clip_tracks:
        bi = tr.get('bone')
        if not isinstance(bi, int) or bi < 0 or bi >= n:
            continue
        keys = tr.get('keys')
        if not keys:
            continue
        vals = keys[0][1:]
        ch = tr.get('channel')
        if ch == 'position' and len(vals) >= 3:
            pose[bi][0:3] = vals[:3]
        elif ch == 'rotation' and len(vals) >= 3:
            pose[bi][3:6] = vals[:3]
        elif ch == 'scale' and len(vals) >= 3:
            pose[bi][6:9] = vals[:3]
    world = [None] * n
    for i, b in enumerate(bones):
        px, py, pz = b['pivot']
        v = pose[i]
        rx, ry, rz = math.radians(v[3]), math.radians(v[4]), math.radians(v[5])
        loc = (
            _mat_translate(px + v[0], py + v[1], pz + v[2])
            @ _mat_rz(rz) @ _mat_ry(ry) @ _mat_rx(rx)
            @ _mat_scale(v[6], v[7], v[8])
            @ _mat_translate(-px, -py, -pz)
        )
        par = b.get('parent', -1)
        world[i] = loc if par < 0 else (world[par] @ loc)
    return world


class AerieScene(R.Source):
    """Extends render_preview.Source with draft nest meshes, oak blocks, and posed predators."""

    def __init__(self, root):
        super().__init__(root)
        self._cache = {}

    def load(self, name):
        if name in self._cache:
            return self._cache[name]
        kind, sep, rest = name.partition(':')
        if kind == 'draft':
            path = (ASSEMBLED / 'predator_nest_large' / f'{rest}.mesh.json'
                    if rest == 'predator_nest_large'
                    else ASSEMBLED / 'frames' / f'{rest}.mesh.json')
            d = json.loads(path.read_text(encoding='utf-8'))
            res = (d, np.array(d['vertices'], dtype=np.float32).reshape(-1, 8))
        elif kind in ('log', 'leaves', 'spruce_log'):
            if kind == 'log':
                m = _cube('oak_log', 'oak_log_top')
            elif kind == 'spruce_log':
                m = _cube('spruce_log', 'spruce_log_top')
            else:
                m = _cube('oak_leaves')
            data, v = block_mesh(m, m['textures'])
            if kind == 'leaves':
                for part in data['parts']:
                    part['tint'] = FOLIAGE
            res = (data, v)
        elif kind == 'yukpose':
            # yukpose:<species>:<expr>[:<clip>[:<belly>]]
            bits = rest.split(':')
            species = bits[0]
            expr = bits[1] if len(bits) > 1 else 'sleep'
            clip = bits[2] if len(bits) > 2 else 'idle'
            belly = float(bits[3]) if len(bits) > 3 else 0.0
            res = self._load_posed_yukkuri(species, expr, clip, belly)
        else:
            res = super().load(name)
        self._cache[name] = res
        return res

    def tex_of(self, name, part):
        t = part.get('texture')
        if t:
            return R.vanilla(t) if t.startswith('minecraft:') else self.assets / t.split(':', 1)[1]
        if name.startswith('yukpose:'):
            bits = name.split(':')
            return YUK_DIR / 'textures/entity' / bits[1] / f'{bits[2] if len(bits) > 2 else "sleep"}.png'
        return super().tex_of(name, part)

    def _load_posed_yukkuri(self, species, expression, clip_name, belly):
        d = json.loads((YUK_DIR / 'yukkuri' / f'{species}.json').read_text(encoding='utf-8'))
        v_raw = np.array(d['vertices'], dtype=np.float64).reshape(-1, 8)
        weights = d.get('weights', [])
        bones = d.get('bones', [])
        tracks = d.get('clips', {}).get(clip_name, {}).get('tracks', [])
        world = _compose_world(bones, tracks) if bones else None

        # Precompute rigid crown lift for cap parts when pregnant
        crown_lift = np.zeros(3, dtype=np.float64)
        if belly > 0.0:
            crown_rest = np.array([[0.0, 9.328, 1.2427]], dtype=np.float64)
            crown_lift = _deform_pregnancy(crown_rest, belly)[0] - crown_rest[0]

        rows, parts, n = [], [], 0
        for p in d['parts']:
            pname = p['name']
            if pname.startswith(R.SKIP) or p.get('anatomy'):
                continue
            s, c = p['start'], p['count']
            sub = v_raw[s:s + c].copy()
            pts = sub[:, :3]
            nrm = sub[:, 5:8]

            if world is not None and weights:
                out_p = np.zeros_like(pts)
                out_n = np.zeros_like(nrm)
                # Group vertices by (b0, b1) for fast vectorized skinning
                w_sub = weights[s:s + c]
                for i in range(c):
                    b0, b1, wt = w_sub[i]
                    m0 = world[b0]
                    p0 = m0[:3, :3] @ pts[i] + m0[:3, 3]
                    n0 = m0[:3, :3] @ nrm[i]
                    if wt > 0.0:
                        m1 = world[b1]
                        p1 = m1[:3, :3] @ pts[i] + m1[:3, 3]
                        n1 = m1[:3, :3] @ nrm[i]
                        out_p[i] = p0 * (1.0 - wt) + p1 * wt
                        out_n[i] = n0 * (1.0 - wt) + n1 * wt
                    else:
                        out_p[i] = p0
                        out_n[i] = n0
                lens = np.maximum(np.linalg.norm(out_n, axis=1, keepdims=True), 1e-6)
                pts, nrm = out_p, out_n / lens

            if belly > 0.0:
                if pname.startswith('predator_cap_'):
                    pts = pts + crown_lift
                else:
                    pts = _deform_pregnancy(pts, belly)

            # Slight forward lift for face cards matching Skin.FACE_CARD_LIFT so eyes/mouth stay crisp
            if pname.startswith('face_'):
                pts = pts.copy()
                pts[:, 2] -= 0.05

            sub[:, :3] = pts
            sub[:, 5:8] = nrm
            parts.append({'name': pname, 'start': n, 'count': c})
            rows.append(sub.astype(np.float32))
            n += c

        arr = np.concatenate(rows)
        bounds = [[float(arr[:, i].min()), float(arr[:, i].max())] for i in range(3)]
        return {'parts': parts, 'bounds': bounds}, arr


def _panel(src, items, title, size, ppu, az=35, el=30, lock=None, bg=BG_PANEL):
    im = Image.new('RGBA', size, bg)
    draw = ImageDraw.Draw(im)
    header_h = 34
    draw.rectangle([0, 0, size[0], header_h], fill=BG_HEADER)
    draw.text((12, 7), title, font=_font(16), fill=(242, 245, 248, 255))
    rendered, box = R.render(src, items, az=az, el=el, ppu=ppu, lock=lock)
    avail_w, avail_h = size[0] - 16, size[1] - header_h - 14
    k = min(avail_w / rendered.width, avail_h / rendered.height)
    if k < 1.0:
        rendered = rendered.resize(
            (max(1, int(rendered.width * k)), max(1, int(rendered.height * k))), Image.LANCZOS)
    ox = (size[0] - rendered.width) // 2
    oy = header_h + 7 + (avail_h - rendered.height) // 2
    im.paste(rendered, (ox, oy), rendered)
    # Subtle 1px frame divider
    draw.rectangle([0, 0, size[0] - 1, size[1] - 1], outline=(168, 182, 190, 255), width=1)
    return im, box


def _hstack(panels, gap=10, bg=(26, 30, 34, 255)):
    W = sum(p.width for p in panels) + gap * (len(panels) - 1)
    H = max(p.height for p in panels)
    out = Image.new('RGBA', (W, H), bg)
    x = 0
    for p in panels:
        out.paste(p, (x, 0))
        x += p.width + gap
    return out


def _vstack(rows, gap=10, bg=(26, 30, 34, 255)):
    W = max(r.width for r in rows)
    H = sum(r.height for r in rows) + gap * (len(rows) - 1)
    out = Image.new('RGBA', (W, H), bg)
    y = 0
    for r in rows:
        out.paste(r, ((W - r.width) // 2, y))
        y += r.height + gap
    return out


def _support_2x2():
    """Realistic oak fork under the 2x2 aerie: two log blocks + two leaves blocks."""
    return [
        ('log', 8, -8, 0, -8, 1),
        ('log', 8, 8, 0, -8, 1),
        ('leaves', 8, -8, 0, 8, 1),
        ('leaves', 8, 8, 0, 8, 1),
    ]


# Real seating math (life/NestLayout.choose on NestResting.PREDATOR_AERIE with CareBlockEntity.aerieReservedSeats; same numbers as
# NestLayoutTest.motherFatherAndTwoRedYoungFitInEveryArrivalOrder). Units: 1/16 block from the shared corner. Adults (.80 wide) sit on
# the two opposite sides (+-0.58 blocks), dependent young (.40 wide) in the middle band (+-0.66 blocks on the other axis); every
# sleeper faces the nest centre turned toward the nest's open front by 22.5 degrees (FamilyNest.tick's one shared write point,
# NestLayout.sleepFacing), so the two parents lie at a 135-degree V opening toward the front with the young between them (user 12-08).
ADULT_SIDE_U = 0.58 * 16
YOUNG_BAND_U = 0.66 * 16
# Production-logged seats of two share=0 newborns (scale .18, pred_family_night smoke): (+-0.06, +-0.18) blocks.
NEWBORN_SEATS_U = [(1.0, -2.9), (1.0, 2.9)]
# NestLayout.SLEEP_TURN, and the bed's open front in preview coordinates (+z: the side these views look from; in game the side the
# aerie was placed facing, CareBlockEntity.entrance).
SLEEP_TURN = math.radians(22.5)
FRONT = (0.0, 1.0)


def _sleep_yaw(x, z, front=FRONT):
    """NestLayout.sleepFacing for a body at (x, z) (nest centre at the origin), as a preview yaw: fwd = (-sin yaw, -cos yaw)."""
    tx, tz = -x, -z
    length = math.hypot(tx, tz)
    if length < 1e-6:
        fx, fz = front
    else:
        tx, tz = tx / length, tz / length
        cross = tx * front[1] - tz * front[0]
        between = math.atan2(abs(cross), tx * front[0] + tz * front[1])
        turn = math.copysign(min(SLEEP_TURN, between), cross) if cross else 0.0
        fx, fz = tx * math.cos(turn) - tz * math.sin(turn), tx * math.sin(turn) + tz * math.cos(turn)
    return math.degrees(math.atan2(-fx, -fz))


def _family(young_scale, young_seats):
    items = []
    for who, x in (('remilia', -ADULT_SIDE_U), ('flandre', ADULT_SIDE_U)):
        items.append((f'yukpose:{who}:sleep:idle', 8, x, 3.0, 0.0, 1.0, _sleep_yaw(x, 0.0)))
    for who, (x, z) in zip(('remilia', 'flandre'), young_seats):
        items.append((f'yukpose:{who}:sleep:idle', 8, x, 3.0, z, young_scale, _sleep_yaw(x, z)))
    return items


def render_all(out_dir: Path):
    out_dir.mkdir(parents=True, exist_ok=True)
    src = AerieScene(ROOT)
    sup = _support_2x2()
    aerie = ('draft:predator_nest_large', 8, 0, 0, 0, 1)

    # ------------------------------------------------------------------
    # 1. nest_alone.png: 3/4 view + top-down + 1x1 comparison
    # ------------------------------------------------------------------
    p1_iso, _ = _panel(src, [*sup, aerie], '2×2 捕食种树冠大巢（斜 3/4 视角）', (440, 440), ppu=9.5, az=35, el=28)
    p1_top, _ = _panel(src, [*sup, aerie], '俯视（圆碗内径 32u · 绿叶嫩枝与羽垫）', (400, 440), ppu=8.2, az=15, el=82)
    # Scale comparison: 1x1 predator_nest on 1 log at x=-26 vs 2x2 aerie on 2x2 support at x=+14
    cmp_items = [
        ('log', 8, -26, 0, 0, 1),
        ('predator_nest', 8, -26, 0, 0, 1),
        ('log', 8, 6, 0, -8, 1),
        ('log', 8, 22, 0, -8, 1),
        ('leaves', 8, 6, 0, 8, 1),
        ('leaves', 8, 22, 0, 8, 1),
        ('draft:predator_nest_large', 8, 14, 0, 0, 1),
    ]
    p1_cmp, _ = _panel(src, cmp_items, '同比例对比：旧 1×1 单枝巢（左）vs 新 2×2 大巢（右）', (460, 440), ppu=6.4, az=22, el=30)
    _hstack([p1_iso, p1_top, p1_cmp]).save(out_dir / 'nest_alone.png')

    # ------------------------------------------------------------------
    # 2. family_sleep_babies.png: Mother + Father + 2 red young (.40 wide) at the real seats (see ADULT_SIDE_U / YOUNG_BAND_U);
    #    every sleeper faces by _sleep_yaw (NestLayout.sleepFacing): the parents at a 135-degree V opening toward FRONT.
    # ------------------------------------------------------------------
    fam_babies = [
        *sup,
        aerie,
        *_family(0.5, [(0.0, -YOUNG_BAND_U), (0.0, YOUNG_BAND_U)]),
    ]
    p2_iso, _ = _panel(src, fam_babies, '真比例全家同睡（双亲在两侧、脸成 135° 钝角朝巢口一侧，2 只 0.40 宽赤油睡在中间，收翅；从巢口一侧看）', (640, 500), ppu=11.0, az=12, el=24)
    p2_top, _ = _panel(src, fam_babies, '俯视睡位验证（真实睡位数学：双亲 ±0.58、赤油 ±0.66）', (520, 500), ppu=9.8, az=8, el=84)
    _hstack([p2_iso, p2_top]).save(out_dir / 'family_sleep_babies.png')

    # ------------------------------------------------------------------
    # 3. family_sleep_juveniles.png:
    #   Left: Parents + 2 growing juveniles (0.42x) 3/4 view
    #   Mid:  Parents + 2 growing juveniles (0.42x) top-down clearance check
    #   Right: Full-term pregnant Mother (belly=1.0, 1.17 blk wide) centered + Father on side branch (+24,0,-8)
    # ------------------------------------------------------------------
    fam_juvs = [
        *sup,
        aerie,
        *_family(0.18, NEWBORN_SEATS_U),
    ]
    preg_guard = [
        *sup,
        ('log', 8, 24, 0, -8, 1),
        ('log', 8, 40, 0, -8, 1),
        ('leaves', 8, 24, 0, 8, 1),
        ('leaves', 8, 40, -16, -8, 1),
        aerie,
        ('yukpose:remilia:sleep:idle:1.0', 8, 0.0, 3.0, 0.0, 1.0, _sleep_yaw(0.0, 0.0)),
        ('yukpose:flandre:neutral:idle', 8, 36.0, 0.0, -8.0, 1.0, -135),
    ]
    p3_juv, _ = _panel(src, fam_juvs, '刚出生的小赤油（0.18×）与双亲同睡（3/4）', (440, 440), ppu=8.2, az=48, el=34)
    p3_jtop, _ = _panel(src, fam_juvs, '0.18× 俯视：小赤油挤在巢心，双亲仍在两侧', (380, 440), ppu=7.4, az=8, el=84)
    p3_preg, _ = _panel(src, preg_guard, '足月孕母（1.17 格宽）居中待产＋父油守旁枝', (500, 440), ppu=6.4, az=22, el=28)
    _hstack([p3_juv, p3_jtop, p3_preg]).save(out_dir / 'family_sleep_juveniles.png')

    # ------------------------------------------------------------------
    # 4. build_stages.png: 4 progressive frame stages + finished (locked camera!)
    # ------------------------------------------------------------------
    stage_defs = [
        ('draft:predator_nest_large_stage_1', '阶段 1（1–3 枝）三枝交叉'),
        ('draft:predator_nest_large_stage_2', '阶段 2（4–6 枝）底圈横撑'),
        ('draft:predator_nest_large_stage_3', '阶段 3（7–9 枝）垒高枝壁'),
        ('draft:predator_nest_large_stage_4', '阶段 4（10–11 枝）收沿初垫'),
        ('draft:predator_nest_large',         '完工（第 12 枝）绿枝羽垫'),
    ]
    # Lock framing to the finished aerie so every stage shares identical scale & alignment
    _, iso_lock = R.render(src, [*sup, aerie], az=35, el=30, ppu=6.0)
    _, top_lock = R.render(src, [*sup, aerie], az=15, el=82, ppu=5.8)
    row_iso, row_top = [], []
    for mid, label in stage_defs:
        it = [*sup, (mid, 8, 0, 0, 0, 1)]
        im_i, _ = _panel(src, it, label, (260, 275), ppu=5.5, az=35, el=30, lock=iso_lock)
        im_t, _ = _panel(src, it, '俯视 · ' + label.split('）')[0] + '）', (260, 265), ppu=5.4, az=15, el=82, lock=top_lock)
        row_iso.append(im_i)
        row_top.append(im_t)
    _vstack([_hstack(row_iso, gap=6), _hstack(row_top, gap=6)], gap=6).save(out_dir / 'build_stages.png')

    # ------------------------------------------------------------------
    # 5. canopy_context.png: Canopy pocket (overhanging fork + shade leaves) + low underside view
    # ------------------------------------------------------------------
    # Realistic oak fork: 2 logs under (-8,-8) and (8,-8) + trunk below (-8,-16,-8);
    # outer front-right corner (+8,+8) overhangs open air! Leaves behind & overhead.
    fork_logs = [
        ('log', 8, -8, 0, -8, 1),
        ('log', 8, 8, 0, -8, 1),
        ('log', 8, -8, -16, -8, 1),
        ('leaves', 8, -8, 0, 8, 1),
    ]
    canopy_leaves = [
        # Continuous back & side oak crown walls wrapping up into the rainproof roof (no floating slabs)
        ('leaves', 8, -24, 0, -8, 1), ('leaves', 8, -24, 16, -8, 1), ('leaves', 8, -24, 32, -8, 1),
        ('leaves', 8, -24, 16, 8, 1), ('leaves', 8, -24, 32, 8, 1),
        ('leaves', 8, -8, 0, -24, 1), ('leaves', 8, 8, 0, -24, 1),
        ('leaves', 8, -8, 16, -24, 1), ('leaves', 8, 8, 16, -24, 1),
        ('leaves', 8, -8, 32, -24, 1), ('leaves', 8, 8, 32, -24, 1),
        ('leaves', 8, -24, 16, -24, 1), ('leaves', 8, -24, 32, -24, 1),
        ('leaves', 8, 24, 0, -8, 1), ('leaves', 8, 24, 16, -8, 1), ('leaves', 8, 24, 32, -8, 1),
        ('leaves', 8, 24, 16, -24, 1), ('leaves', 8, 24, 32, -24, 1),
        # Continuous 2x2 rainproof canopy roof (y=48 spans world y=32..48, leaving 2 full blocks of clear airspace)
        ('leaves', 8, -8, 48, -8, 1), ('leaves', 8, 8, 48, -8, 1),
        ('leaves', 8, -8, 48, 8, 1), ('leaves', 8, 8, 48, 8, 1),
        ('leaves', 8, -24, 48, -8, 1), ('leaves', 8, 24, 48, -8, 1),
        ('leaves', 8, -8, 48, -24, 1), ('leaves', 8, 8, 48, -24, 1),
    ]
    canopy_items = [
        *fork_logs,
        *canopy_leaves,
        aerie,
        *_family(0.5, [(0.0, -YOUNG_BAND_U), (0.0, YOUNG_BAND_U)]),
    ]
    underside_items = [
        *fork_logs,
        aerie,
    ]
    p5_env, _ = _panel(src, canopy_items, '林冠实景：树杈承托＋四格叶顶遮雨＋正面开阔起降口', (620, 480), ppu=6.0, az=32, el=15)
    p5_low, _ = _panel(src, underside_items, '仰视悬挑角：右前角悬空时的倒锥粗枝底依然贴合稳固', (540, 480), ppu=8.8, az=42, el=-18)
    _hstack([p5_env, p5_low]).save(out_dir / 'canopy_context.png')

    # ------------------------------------------------------------------
    # Write images-first HTML page (one concise Chinese sentence per item)
    # ------------------------------------------------------------------
    cards = [
        ('nest_alone.png', '1. 2×2 树冠大巢成品与尺寸对比',
         '沿用原版橡木／云杉枝条与自然稻草绿叶贴图（无绳结与打包带），内径扩至 32u 以上以承托全家。'),
        ('family_sleep_babies.png', '2. 真比例全家同睡（双亲＋2 只赤油）',
         '按真实睡位数学绘制：双亲睡在两侧、脸朝巢心夹角相对，两只 0.40 宽赤油睡在中间；任何入巢顺序都放得下，第 5 只才溢出。'),
        ('family_sleep_juveniles.png', '3. 刚出生的小赤油同睡与足月孕母待产',
         '刚出生的 0.18× 小赤油睡在巢心、双亲仍在两侧；足月孕母（宽 1.17 格）居中待产时父油放不下，改睡巢旁枝，不被逐出。'),
        ('build_stages.png', '4. 四阶段递增共筑外观（1–11 枝巢架 → 第 12 枝完工）',
         '各阶段严格增量叠加，从三枝交叉、底圈横撑、垒高枝壁到收沿初垫，第 12 枝封顶成巢。'),
        ('canopy_context.png', '5. 林冠枝叉实景与悬挑底面',
         '倒锥粗枝底在 2×2 仅承托 2–3 格树杈时仍显得稳固贴合，上方四格叶顶防雨且一侧敞开起降。'),
    ]
    body_cards = '\n'.join(
        f'  <figure class="card">\n'
        f'    <img src="{html.escape(fn)}" alt="{html.escape(title)}">\n'
        f'    <figcaption><strong>{html.escape(title)}</strong> — {html.escape(desc)}</figcaption>\n'
        f'  </figure>'
        for fn, title, desc in cards
    )
    html_text = f"""<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<title>捕食种 2×2 树冠大巢：设计与美术预览</title>
<style>
  body {{ font: 15px/1.6 "Microsoft YaHei", sans-serif; margin: 0; padding: 20px 28px 40px; background: #1c1f24; color: #e8edf2; }}
  .top {{ display: flex; gap: 16px; align-items: baseline; flex-wrap: wrap; margin-bottom: 14px; }}
  .top a {{ color: #8cc4ff; text-decoration: none; }}
  .top a:hover {{ text-decoration: underline; }}
  h1 {{ margin: 0 0 6px; font-size: 22px; }}
  .lead {{ margin: 0 0 18px; color: #c4ced8; }}
  .card {{ margin: 0 0 22px; padding: 12px; background: #262a31; border: 1px solid #383e48; border-radius: 8px; }}
  .card img {{ display: block; max-width: 100%; height: auto; border-radius: 4px; background: #d6e2e8; }}
  .card figcaption {{ margin-top: 10px; font-size: 14px; color: #d5dde5; }}
  .card figcaption strong {{ color: #ffffff; }}
</style>
</head>
<body>
  <div class="top">
    <a href="../inbox/index.html">← 返回待你查看</a>
    <a href="../index.html">预览总入口</a>
  </div>
  <h1>捕食种 2×2 树冠大巢：配对筑巢与亲子同睡（设计与美术预览）</h1>
  <p class="lead">请查看下方 5 组真比例草稿图，并在「待你查看」卡片中拍板三项选择：① 配对后共筑还是怀孕后才筑巢；② 本套 2×2 大巢与四阶段外观是否采用；③ 自然生成与空旧巢复用规则（本页尚未接入游戏代码）。</p>
{body_cards}
</body>
</html>
"""
    (out_dir / 'index.html').write_text(html_text, encoding='utf-8', newline='\n')
    print(f'Preview written to {out_dir / "index.html"}')


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--out', type=Path, default=SHARED / '.local/previews/pred-nest-family')
    args = ap.parse_args()
    render_all(args.out)


if __name__ == '__main__':
    main()
