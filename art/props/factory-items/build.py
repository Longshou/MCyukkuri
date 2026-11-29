"""Author and export the §9 Yukkuri Processing Plant items, 3D head-mounted drip prop, and placed sweet lure block.

Run from the repository root:
  <py> art/props/factory-items/build.py [--check]

Writes snapshots under art/props/factory-items/snapshots/, deterministic SHA-256 fingerprints to manifest.json,
and runtime textures, item/block/prop models, blockstate, and loot table under src/main/resources/.
"""
import argparse
import hashlib
import importlib.util
import io
import json
import math
import sys
import zlib
from itertools import combinations
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
RUN = ROOT / 'src/main/resources'
ASSETS = RUN / 'assets/mcyukkuri'
SNAPSHOTS = HERE / 'snapshots'
SCRIPTS = ROOT / 'scripts'


def _load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


T = _load('operation_tool_icons', ROOT / 'standards/yukkuri-library/drafts/operation-tools/icons.py')
S = _load('care_supply_icons', ROOT / 'standards/yukkuri-library/drafts/care-props/supplies.py')
D = _load('item_icon_draw', ROOT / 'standards/yukkuri-library/drafts/item-icons/draw.py')

sys.path.insert(0, str(SCRIPTS))
from asset_export_checks import preserve_equivalent_png, preserve_negative_zero_mesh_json  # noqa: E402

Icon, legend = T.Icon, T.legend
IRON, DRUM, WOOD, PLANK, BRASS, GLASS, STRING = T.IRON, T.DRUM, T.WOOD, T.PLANK, T.BRASS, T.GLASS, T.STRING
PINK, RED = T.PINK, T.RED
JUICE, CORK, GOLD = S.JUICE, S.CORK, S.GOLD
TALL, SKY, MARBLE, SKIN, PAPER, INK = D.TALL, D.SKY, D.MARBLE, D.SKIN, D.PAPER, D.INK
BERRY, TEAL, AMBER, MINTC = D.BERRY, D.TEAL, D.AMBER, D.MINTC
RAMUNE = ['#2e6e68', '#4f9c92', '#7ac8bc', '#ade5db']
SEDATIVE = ['#235954', '#4f9c92', '#6ec4b9', '#ade5db', '#dcfaf4']

# ---- Manju sweetness tier ramps (darkest outline -> highlight) ------------------------------------------------------
MANJU_TIERS = {
    '': {
        'ramp': SKIN,                                                           # pale matte ivory dough
        'glint': False,
        'cream_highlight': False,
        'extra_glaze': False,
    },
    '_sweetened': {
        'ramp': ['#784f26', '#b37a40', '#dbab66', '#f2d18e', '#ffefc2'],        # warm baked cream
        'glint': False,
        'cream_highlight': False,
        'extra_glaze': False,
    },
    '_rich': {
        'ramp': ['#5f2707', '#994312', '#cb6c1c', '#eb9c36', '#ffd996'],        # rich honey-amber caramelized glaze
        'glint': True,
        'cream_highlight': True,
        'extra_glaze': False,
    },
    '_supreme': {
        'ramp': ['#804a06', '#c47c10', '#f2b31d', '#ffe258', '#fffbe0'],        # luminous golden glaze
        'glint': True,
        'cream_highlight': True,
        'extra_glaze': True,
    },
}

MANJU_TIERS_PREDICATE = [
    (0.25, '_sweetened'),
    (0.5, '_rich'),
    (0.75, '_supreme'),
]


def _rgba(hex_colour, alpha=255):
    return tuple(int(hex_colour[i:i + 2], 16) for i in (1, 3, 5)) + (alpha,)


def _noise(seed, x, y):
    s = zlib.crc32(seed.encode())
    n = (x * 73856093) ^ (y * 19349663) ^ (s * 83492791)
    n = ((n ^ (n >> 13)) * 1274126177) & 0xffffffff
    return ((n >> 8) & 0xffff) / 0xffff


def _png_bytes(img):
    out = io.BytesIO()
    img.save(out, 'PNG', optimize=True)
    return out.getvalue()


def _paint_icon_rgba(icon):
    """Render an Icon whose px entries hold either (ramp, step, part) or raw RGBA tuple."""
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    for xy, val in icon.px.items():
        if isinstance(val, tuple):
            img.putpixel(xy, val)
        else:
            ramp, step, _ = val
            img.putpixel(xy, _rgba(ramp[step]))
    return img


# ---- 1 & 2. small_yukkuri_manju & large_yukkuri_manju ---------------------------------------------------------------
SMALL_PAPER = [
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "...oo......oo...",
    "..oWppqppqpQPo..",
    "...oooooooooo...",
    "................",
]

LARGE_PAPER = [
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "................",
    "..oo........oo..",
    "..oWppqppqpQPo..",
    "...oooooooooo...",
    "................",
]


def _draw_manju(name, large, tier_suffix):
    spec = MANJU_TIERS[tier_suffix]
    ramp = spec['ramp']
    i = Icon(name)
    # Draw folded confection paper base underneath first so the bun rests cleanly on top.
    paper_rows = LARGE_PAPER if large else SMALL_PAPER
    i.rows(legend(o=(PAPER, 0), Q=(PAPER, 1), q=(PAPER, 2), p=(PAPER, 3), W=(PAPER, 4)), paper_rows)

    eye_c = _rgba(INK[1])
    mouth_c = _rgba(INK[1])

    if large:
        # Plump, gravity-settled mochi-Yukkuri bun (x=1..14, y=1..12): narrower domed crown (y=1..5)
        # swelling into wide plush cheeks (y=7..11) settling broadly onto the folded paper base.
        LARGE_BUN = [
            "................",
            ".....oooooo.....",
            "....oHHLLmmo....",
            "...oHHLLLmmmo...",
            "..oHHLLmmmmddo..",
            "..oHLLmmmmmmdo..",
            ".ooLmmmmmmmmdoo.",
            ".oLLmmmmmmmmddo.",
            ".oLLmmmmmmmdddo.",
            ".ommmmmmmmddddo.",
            ".ommmmddddddddo.",
            ".ooddddddddddoo.",
            "...oooooooooo...",
        ]
        i.rows(legend(o=(ramp, 0), d=(ramp, 1), m=(ramp, 2), L=(ramp, 3), H=(ramp, 4 if spec['glint'] else 3)), LARGE_BUN)
        if spec['cream_highlight']:
            i.px[(6, 3)] = _rgba(ramp[4])
            if spec['extra_glaze']:
                for xy in ((7, 2), (5, 4)):
                    i.px[xy] = _rgba(ramp[4])
        # Plain neutral closed-eye stasis expression (-  - / —): zero U-smile curve, zero blush, zero sparkles
        for xy in ((4, 7), (5, 7), (10, 7), (11, 7)):
            i.px[xy] = eye_c
        for xy in ((7, 9), (8, 9)):
            i.px[xy] = mouth_c
    else:
        # Dainty baby-sized bun (~10x9 px centered slightly lower: x=3..12, y=4..12)
        SMALL_BUN = [
            "................",
            "................",
            "................",
            "................",
            "......oooo......",
            "....ooHLLmoo....",
            "...oHHLLmmddo...",
            "...oHLmmmmmmo...",
            "...oLmmmmdddo...",
            "...ommmmmdddo...",
            "...ommmmddddo...",
            "....oddddddo....",
            ".....oooooo.....",
        ]
        i.rows(legend(o=(ramp, 0), d=(ramp, 1), m=(ramp, 2), L=(ramp, 3), H=(ramp, 4 if spec['glint'] else 3)), SMALL_BUN)
        if spec['cream_highlight']:
            i.px[(7, 5)] = _rgba(ramp[4])
            if spec['extra_glaze']:
                i.px[(6, 6)] = _rgba(ramp[4])
        for xy in ((5, 8), (6, 8), (9, 8), (10, 8)):
            i.px[xy] = eye_c
        for xy in ((7, 10), (8, 10)):
            i.px[xy] = mouth_c

    return _paint_icon_rgba(i)


# ---- 3. orange_juice_drip (16x16 item sprite + stand-free 3D needle-port fluid bag prop) ---------------------------
MILKY_VINYL = ['#557fae', '#8bb0d4', '#b4cfe9', '#dbeaf7', '#eef7ff']  # clean milky ice-blue vinyl bag ramp
PEARL_HUB = ['#8c7a5c', '#c7b89c', '#e8dfd0', '#fffaf0']                 # pearlescent / soft-ivory port hub

DRIP_SPRITE = [
    "................",
    ".....oooooo.....",
    "....oWM..MWo....",
    "....oMMggbbo....",
    "....oMMggggo....",
    "....ogLppLjo....",
    "....oMLJJKDo....",
    "....oMLJJJDo....",
    "....ogJJJKDo....",
    ".....ogjJDo.....",
    "......oDjo......",
    "......kPck......",
    "......oWbo......",
    ".......Wg.......",
    ".......I........",
    ".......n........",
]


def _draw_orange_juice_drip_sprite():
    i = Icon('orange_juice_drip')
    i.rows(legend(
        o=(MILKY_VINYL, 0), b=(MILKY_VINYL, 1), g=(MILKY_VINYL, 2), W=(MILKY_VINYL, 3), M=(MILKY_VINYL, 4),
        p=(JUICE, 4), L=(JUICE, 3), J=(JUICE, 2), j=(JUICE, 1), D=(JUICE, 0),
        K=(CORK, 0),
        k=(BRASS, 0), c=(BRASS, 2), P=(PEARL_HUB, 3),
        i=(IRON, 0), s=(IRON, 1), n=(IRON, 2), I=(IRON, 4),
    ), DRIP_SPRITE)
    return _paint_icon_rgba(i)


# 32x32 RGBA atlas for orange_juice_drip 3D prop:
# Organized into 4x4 uniform solid color blocks so every texel-center UV (k + 0.5) / 32.0
# sits inside a solid 4x4 block with identical neighbours -> zero uv_boundary defects.
PROP_SWATCHES = {
    # (col_block, row_block, hex_color, alpha)
    'iron_glint':   (0, 0, IRON[4], 255),
    'iron_light':   (1, 0, IRON[3], 255),
    'iron_mid':     (2, 0, IRON[2], 255),
    'iron_dark':    (3, 0, IRON[0], 255),
    'brass_light':  (4, 0, BRASS[3], 255),
    'brass_mid':    (5, 0, BRASS[2], 255),
    'brass_dark':   (6, 0, BRASS[1], 255),

    'juice_glint':  (0, 1, JUICE[4], 255),
    'juice_bright': (1, 1, JUICE[3], 255),
    'juice_mid':    (2, 1, JUICE[2], 255),
    'juice_dark':   (3, 1, JUICE[1], 255),
    'juice_deep':   (4, 1, JUICE[0], 255),

    'ivory_light':  (0, 2, PEARL_HUB[3], 255),
    'ivory_mid':    (1, 2, PEARL_HUB[2], 255),
    'ivory_dark':   (2, 2, PEARL_HUB[1], 255),
    'tick_dark':    (3, 2, CORK[0], 255),

    'crimp_light':  (0, 3, MILKY_VINYL[4], 255),
    'crimp_mid':    (1, 3, MILKY_VINYL[2], 255),
    'crimp_edge':   (2, 3, MILKY_VINYL[1], 255),

    'vinyl_sheen':  (0, 4, MILKY_VINYL[4], 145),
    'vinyl_light':  (1, 4, MILKY_VINYL[3], 138),
    'vinyl_body':   (2, 4, MILKY_VINYL[2], 132),
    'vinyl_edge':   (3, 4, MILKY_VINYL[1], 142),

    'glass_glint':  (0, 5, MILKY_VINYL[4], 140),
    'glass_body':   (1, 5, MILKY_VINYL[3], 118),
    'glass_edge':   (2, 5, MILKY_VINYL[1], 135),
}


def _build_drip_prop_atlas():
    img = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    for bx, by, hex_c, alpha in PROP_SWATCHES.values():
        col = _rgba(hex_c, alpha)
        for dy in range(4):
            for dx in range(4):
                img.putpixel((bx * 4 + dx, by * 4 + dy), col)
    return img


def _swatch_uv(swatch_name):
    """Return a texel-center UV strictly inside the 4x4 uniform block."""
    bx, by, _, _ = PROP_SWATCHES[swatch_name]
    return ((bx * 4 + 1.5) / 32.0, (by * 4 + 1.5) / 32.0)


CORNERS = {
    'north': [(1, 1, 0), (0, 1, 0), (0, 0, 0), (1, 0, 0)],
    'south': [(0, 1, 1), (1, 1, 1), (1, 0, 1), (0, 0, 1)],
    'east':  [(1, 1, 1), (1, 1, 0), (1, 0, 0), (1, 0, 1)],
    'west':  [(0, 1, 0), (0, 1, 1), (0, 0, 1), (0, 0, 0)],
    'up':    [(0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)],
    'down':  [(0, 0, 1), (1, 0, 1), (1, 0, 0), (0, 0, 0)],
}


_PROP_LIGHT = (-0.50, 0.72, -0.48)


def _lit_value(n):
    return n[0] * _PROP_LIGHT[0] + n[1] * _PROP_LIGHT[1] + n[2] * _PROP_LIGHT[2]


def _pick_swatch(n, tiers):
    lit = _lit_value(n)
    for threshold, swatch in tiers[:-1]:
        if lit >= threshold:
            return swatch
    return tiers[-1][1]


def _tri_normal(p0, p1, p2):
    e1 = [p1[k] - p0[k] for k in range(3)]
    e2 = [p2[k] - p0[k] for k in range(3)]
    n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
    ln = math.sqrt(sum(v * v for v in n)) or 1.0
    return [v / ln for v in n]


def _emit_tri(rows, p0, p1, p2, tiers):
    n = _tri_normal(p0, p1, p2)
    u, v = _swatch_uv(_pick_swatch(n, tiers))
    for p in (p0, p1, p2):
        rows.append([*p, u, v, *n])


def _emit_loft(rows, rings, tiers, cap_bottom=True, cap_top=True):
    """Emit watertight outward-wound triangles across a list of closed (x, y, z) rings."""
    n_seg = len(rings[0])
    for r0, r1 in zip(rings, rings[1:]):
        for i in range(n_seg):
            j = (i + 1) % n_seg
            a, b, c, d = r0[i], r0[j], r1[j], r1[i]
            _emit_tri(rows, a, d, c, tiers)
            _emit_tri(rows, a, c, b, tiers)
    if cap_bottom:
        ring = rings[0]
        center = (sum(p[0] for p in ring) / n_seg, sum(p[1] for p in ring) / n_seg, sum(p[2] for p in ring) / n_seg)
        for i in range(n_seg):
            j = (i + 1) % n_seg
            _emit_tri(rows, center, ring[i], ring[j], tiers)
    if cap_top:
        ring = rings[-1]
        center = (sum(p[0] for p in ring) / n_seg, sum(p[1] for p in ring) / n_seg, sum(p[2] for p in ring) / n_seg)
        for i in range(n_seg):
            j = (i + 1) % n_seg
            _emit_tri(rows, center, ring[j], ring[i], tiers)


def _tilt_pt(p, pivot=(0.0, 4.0, 0.0), angle_deg=8.0):
    """Rotate point slightly backward (+z) around X at pivot for natural IV pouch drape."""
    rad = math.radians(angle_deg)
    ca, sa = math.cos(rad), math.sin(rad)
    dy = p[1] - pivot[1]
    dz = p[2] - pivot[2]
    return (p[0], pivot[1] + dy * ca - dz * sa, pivot[2] + dy * sa + dz * ca)


def _tilt_box_rot(rows, lo, hi, tiers, skip_faces=(), tilt_deg=8.0):
    for face, corners in CORNERS.items():
        if face in skip_faces:
            continue
        pts = [_tilt_pt([hi[k] if c[k] else lo[k] for k in range(3)], angle_deg=tilt_deg) for c in corners]
        _emit_tri(rows, pts[0], pts[3], pts[2], tiers)
        _emit_tri(rows, pts[0], pts[2], pts[1], tiers)


def _circle_ring(y, rx, rz=None, n_seg=8, squircle=1.0):
    rz = rx if rz is None else rz
    pts = []
    for k in range(n_seg):
        phi = 2.0 * math.pi * k / n_seg
        cx, cz = math.cos(phi), math.sin(phi)
        sx = math.copysign(abs(cx) ** squircle, cx)
        sz = math.copysign(abs(cz) ** squircle, cz)
        pts.append((rx * sx, y, rz * sz))
    return pts


def _build_orange_juice_drip_mesh():
    """Sculptural, translucent milky-ice IV drip pouch anchored at needle tip (0, 0, 0).

    Units: 1 block = 16 units (total height ~0.73 blocks = ~11.64 units).
    All nested/adjacent surfaces maintain >= 0.14 units (> 0.008 blocks) separation with zero coplanar faces.
    """
    opaque_rows = []
    glass_rows = []

    NEEDLE_TIERS = [(0.15, 'iron_glint'), (-0.25, 'iron_light'), (-9.0, 'iron_mid')]
    BRASS_TIERS = [(0.25, 'brass_light'), (-0.20, 'brass_mid'), (-9.0, 'brass_dark')]
    IVORY_TIERS = [(0.25, 'ivory_light'), (-0.20, 'ivory_mid'), (-9.0, 'ivory_dark')]
    JUICE_TIERS = [(0.35, 'juice_glint'), (0.02, 'juice_bright'), (-0.32, 'juice_mid'), (-9.0, 'juice_dark')]
    CRIMP_TIERS = [(0.25, 'crimp_light'), (-0.25, 'crimp_mid'), (-9.0, 'crimp_edge')]
    VINYL_TIERS = [(0.38, 'vinyl_sheen'), (0.05, 'vinyl_light'), (-0.32, 'vinyl_body'), (-9.0, 'vinyl_edge')]
    GLASS_TIERS = [(0.25, 'glass_glint'), (-0.25, 'glass_body'), (-9.0, 'glass_edge')]
    TICK_TIERS = [(-9.0, 'tick_dark')]

    # 1. Fine tapered 2-tier bright steel needle (y = 0 .. 0.11 blocks = 0.0 .. 1.76 units)
    needle_rings = [
        _circle_ring(0.00, 0.08, n_seg=8),
        _circle_ring(0.96, 0.15, n_seg=8),
        _circle_ring(1.12, 0.23, n_seg=8),
        _circle_ring(1.76, 0.23, n_seg=8),
    ]
    _emit_loft(opaque_rows, needle_rings, NEEDLE_TIERS, cap_bottom=True, cap_top=False)

    # 2. Slender clear drip chamber (y = 0.11 .. 0.20 blocks = 1.76 .. 3.20 units)
    chamber_rings = [
        _circle_ring(1.76, 0.29, n_seg=10),
        _circle_ring(2.00, 0.42, n_seg=10),
        _circle_ring(2.96, 0.42, n_seg=10),
        _circle_ring(3.20, 0.34, n_seg=10),
    ]
    _emit_loft(glass_rows, chamber_rings, GLASS_TIERS, cap_bottom=True, cap_top=False)

    # Tiny orange juice pool & suspended drop inside drip chamber (>= 0.14 u clearance everywhere)
    _emit_loft(opaque_rows, [
        _circle_ring(1.94, 0.24, n_seg=8),
        _circle_ring(2.26, 0.24, n_seg=8),
        _circle_ring(2.38, 0.18, n_seg=8),
    ], JUICE_TIERS, cap_bottom=True, cap_top=True)
    _emit_loft(opaque_rows, [
        _circle_ring(2.58, 0.08, n_seg=8),
        _circle_ring(2.70, 0.13, n_seg=8),
        _circle_ring(2.84, 0.06, n_seg=8),
    ], JUICE_TIERS, cap_bottom=True, cap_top=True)

    # 3. Neat warm brass & soft-ivory port hub (y = 0.20 .. 0.25 blocks = 3.20 .. 4.00 units)
    _emit_loft(opaque_rows, [
        _circle_ring(3.20, 0.43, n_seg=10),
        _circle_ring(3.30, 0.50, n_seg=10),
        _circle_ring(3.56, 0.50, n_seg=10),
    ], BRASS_TIERS, cap_bottom=True, cap_top=False)
    _emit_loft(opaque_rows, [
        _circle_ring(3.56, 0.57, n_seg=10),
        _circle_ring(3.66, 0.61, n_seg=10),
        _circle_ring(3.90, 0.58, n_seg=10),
        _circle_ring(4.00, 0.52, n_seg=10),
    ], IVORY_TIERS, cap_bottom=True, cap_top=False)

    # 4. Sculpted multi-layer IV pouch (y = 0.25 .. 0.68 blocks = 4.00 .. 10.88 units, tilted 8 deg)
    # Lower ~62% directly shows luminous glowing amber orange juice through clear film;
    # upper dome displays the milky ice-blue air cushion with >= 0.14 u separation from meniscus.
    TILT_DEG = 8.0
    N_POUCH = 14
    LOWER_JUICE_PROFILE = [
        (4.00,  0.56, 0.52, 0.95),  # meets ivory port hub
        (4.48,  0.96, 0.74, 0.90),  # tapered neck
        (5.12,  1.58, 1.06, 0.86),
        (5.76,  2.06, 1.30, 0.84),
        (6.56,  2.26, 1.42, 0.82),
        (7.44,  2.28, 1.42, 0.82),  # widest plush belly
        (8.30,  2.14, 1.34, 0.83),  # glowing orange meniscus
    ]
    juice_pouch_rings = [
        [_tilt_pt(p, angle_deg=TILT_DEG) for p in _circle_ring(y, rx, rz, n_seg=N_POUCH, squircle=sq)]
        for y, rx, rz, sq in LOWER_JUICE_PROFILE
    ]
    _emit_loft(opaque_rows, juice_pouch_rings, JUICE_TIERS, cap_bottom=True, cap_top=True)

    UPPER_AIR_PROFILE = [
        (8.46,  2.10, 1.31, 0.83),  # clear ice-blue air pocket cleanly above meniscus (0.16 u gap)
        (9.08,  1.90, 1.18, 0.84),
        (9.84,  1.50, 0.88, 0.86),
        (10.48, 1.12, 0.54, 0.88),
        (10.88, 0.88, 0.30, 0.92),  # meets crimped top seam
    ]
    air_dome_rings = [
        [_tilt_pt(p, angle_deg=TILT_DEG) for p in _circle_ring(y, rx, rz, n_seg=N_POUCH, squircle=sq)]
        for y, rx, rz, sq in UPPER_AIR_PROFILE
    ]
    _emit_loft(glass_rows, air_dome_rings, VINYL_TIERS, cap_bottom=True, cap_top=True)

    # Milky ice-blue welded pouch side ribs & bottom collar framing the luminous orange belly (>=0.14 u proud)
    for x_sign in (-1.0, 1.0):
        _tilt_box_rot(opaque_rows,
                      (x_sign * 2.18 - 0.14, 5.45, -0.22),
                      (x_sign * 2.18 + 0.14, 8.20, 0.22),
                      CRIMP_TIERS, tilt_deg=TILT_DEG)
    _emit_loft(opaque_rows, [
        [_tilt_pt(p, angle_deg=TILT_DEG) for p in _circle_ring(4.02, 0.64, 0.58, n_seg=10)],
        [_tilt_pt(p, angle_deg=TILT_DEG) for p in _circle_ring(4.42, 0.98, 0.78, n_seg=10)],
    ], CRIMP_TIERS, cap_bottom=True, cap_top=True)

    # Two delicate micro scale tick marks proud on front/back of the juice belly
    for y_tick, rz_wall in ((5.85, 1.32), (7.15, 1.44)):
        z_front = -(rz_wall + 0.02)
        for z_mid in (z_front, -z_front):
            _tilt_box_rot(opaque_rows, (0.36, y_tick - 0.06, z_mid - 0.04), (1.02, y_tick + 0.06, z_mid + 0.04),
                          TICK_TIERS, tilt_deg=TILT_DEG)

    # 6. Compact thin crimped top seam with small central eyelet ring (y = 0.68 .. 0.73 blocks = 10.88 .. 11.68 u)
    _tilt_box_rot(opaque_rows, (-0.94, 10.84, -0.18), (0.94, 11.12, 0.18), CRIMP_TIERS, tilt_deg=TILT_DEG)
    _tilt_box_rot(opaque_rows, (-0.82, 11.12, -0.15), (-0.24, 11.42, 0.15), CRIMP_TIERS,
                  skip_faces=('up', 'down'), tilt_deg=TILT_DEG)
    _tilt_box_rot(opaque_rows, (0.24, 11.12, -0.15), (0.82, 11.42, 0.15), CRIMP_TIERS,
                  skip_faces=('up', 'down'), tilt_deg=TILT_DEG)
    _tilt_box_rot(opaque_rows, (-0.94, 11.42, -0.18), (0.94, 11.68, 0.18), CRIMP_TIERS, tilt_deg=TILT_DEG)

    all_rows = opaque_rows + glass_rows
    vertices = [round(v, 6) for row in all_rows for v in row]
    bounds = [[round(min(vertices[i::8]), 6), round(max(vertices[i::8]), 6)] for i in range(3)]
    tex_ref = 'mcyukkuri:textures/props/orange_juice_drip.png'
    return {
        'format': 1,
        'units_per_block': 16,
        'vertices': vertices,
        'parts': [
            {'name': 'drip_assembly', 'start': 0, 'count': len(opaque_rows), 'texture': tex_ref},
            {'name': 'vinyl_pouch', 'start': len(opaque_rows), 'count': len(glass_rows), 'texture': tex_ref, 'translucent': True},
        ],
        'bounds': bounds,
    }


# ---- 4. anti_non_yukkuri_medicine (16x16 faceted apothecary stabilizer flask) ----------------------------------------
COBALT = ['#141a3d', '#212d61', '#33488a', '#5473b8', '#8baee3']         # dark cobalt-indigo glass body
ELIXIR = ['#16595b', '#228783', '#3bc4b4', '#72ebd3', '#c8fff0']         # luminous calming turquoise/mint elixir
IVORY = ['#756854', '#b0a288', '#dbd0b6', '#f4ece0', '#fffaf0']          # crisp ivory restraint crest

STABILIZER_FLASK = [
    "......kkkk......",
    "....kkHccdkk....",
    ".....kHccdk.....",
    "....kkddddkk....",
    ".....oWsQrx.....",
    "...ooWssRrxoo...",
    "..oWWssssssSSo..",
    "..oWMEEEEEEmSo..",
    "..oWMEmmTTTtSo..",
    "..kBPPPPPPPPdk..",
    "..kBppccddppdk..",
    "..owmTTTTTTtSo..",
    "..osTTTtttttSo..",
    "...ooSSSSSSoo...",
    ".....oooooo.....",
    "................",
]


def _draw_anti_non_yukkuri_medicine():
    """Faceted cobalt-indigo apothecary stabilizer flask with glowing mint elixir, brass clamp-stopper, crimson seal & calm-bar."""
    i = Icon('anti_non_yukkuri_medicine')
    i.rows(legend(
        k=(BRASS, 0), d=(BRASS, 1), c=(BRASS, 2), B=(BRASS, 3), H=(BRASS, 3),
        x=(RED, 0), r=(RED, 1), R=(RED, 2), Q=(RED, 3),
        o=(COBALT, 0), S=(COBALT, 1), s=(COBALT, 2), w=(COBALT, 3), W=(COBALT, 4),
        t=(ELIXIR, 1), T=(ELIXIR, 2), m=(ELIXIR, 3), M=(ELIXIR, 3), E=(ELIXIR, 4),
        p=(IVORY, 2), P=(IVORY, 4),
    ), STABILIZER_FLASK)
    return _paint_icon_rgba(i)


# ---- 5. sweet_lure_box (Sedative Sweets + Spring-Loaded Wire-Mesh Trap Cage: 16x16 icon + 5 block models) --------
CREAM = ['#8c7a5c', '#b6a481', '#d7c8a6', '#ece2c7', '#f9f4e4']

LURE_ITEM = [
    "................",
    "......iiiiii....",
    ".....iI.n..Ini..",
    "....iI..n.n..Ii.",
    "....i.n..n..n.i.",
    "....ii.n...n.ii.",
    ".....iii..iii.i.",
    "...PJT....ikMki.",
    "..pJMYpq..ikcki.",
    ".odCCCCCdoobbbo.",
    ".oBbbbbbbbbbbbo.",
    ".obmmmkMckmmbbo.",
    ".oBbbbbbbbbbbbo.",
    "..oooooooooooo..",
    "................",
    "................",
]


def _draw_sweet_lure_box_sprite():
    i = Icon('sweet_lure_box')
    i.rows(legend(
        o=(WOOD, 0), B=(WOOD, 1), b=(WOOD, 2), m=(WOOD, 3),
        i=(IRON, 0), n=(IRON, 2), I=(IRON, 3),
        k=(BRASS, 0), c=(BRASS, 2), M=(BRASS, 3),
        d=(CREAM, 0), C=(CREAM, 3),
        q=(SEDATIVE, 2), p=(SEDATIVE, 4),
        P=(PINK, 3), J=(JUICE, 3), Y=(GOLD, 2), T=(SEDATIVE, 3),
    ), LURE_ITEM)
    # Outline exposed sweets/sugar mound edge with soft PAPER[0] against sky
    sugar_o = _rgba(PAPER[0])
    to_outline = set()
    for y in range(6, 10):
        for x in range(1, 10):
            if (x, y) not in i.px and any(
                (x + dx, y + dy) in i.px and 7 <= (y + dy) <= 8 and 2 <= (x + dx) <= 8
                and LURE_ITEM[y + dy][x + dx] in ('P', 'J', 'T', 'M', 'Y', 'p', 'q')
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))
            ):
                to_outline.add((x, y))
    for xy in to_outline:
        i.px[xy] = sugar_o
    return _paint_icon_rgba(i)


def _block_wood_tex():
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            r = _noise('lure_wood', x, y)
            streak = _noise('lure_grain', 0, y)
            if y in (0, 15) or x in (0, 15):
                step = 1 if (x + y) % 5 else 0
            elif y % 4 == 3:
                step = 0 if r < 0.7 else 1
            else:
                step = 3 if streak > 0.65 and r > 0.35 else (1 if streak < 0.25 else 2)
            img.putpixel((x, y), _rgba(WOOD[step]))
    return img


def _block_sugar_tex():
    """Granulated sugar with faint pale-mint sedative sugar glaze flecks."""
    img = Image.new('RGBA', (16, 16))
    shades = (_rgba(PAPER[4]), _rgba(PAPER[3]), _rgba(PAPER[2]), _rgba('#f6f3e6'))
    mint_glaze = (_rgba(SEDATIVE[3]), _rgba(SEDATIVE[4]))
    for y in range(16):
        for x in range(16):
            r = _noise('lure_sugar', x, y)
            m = _noise('lure_mint_glaze', x, y)
            if m > 0.82:
                c = mint_glaze[0] if m < 0.91 else mint_glaze[1]
            elif r > 0.72:
                c = shades[0]
            elif r > 0.30:
                c = shades[3]
            elif r > 0.08:
                c = shades[1]
            else:
                c = shades[2]
            img.putpixel((x, y), c)
    return img


def _block_sweets_tex():
    """Four 8x8 pastel/amber candy swatches dusted with faint pale-mint sedative glaze."""
    img = Image.new('RGBA', (16, 16))
    quads = {
        (0, 0): (PINK[1], PINK[2], PINK[3], PINK[4]),
        (1, 0): (JUICE[0], JUICE[2], JUICE[3], JUICE[4]),
        (0, 1): (TEAL[1], TEAL[2], TEAL[3], TEAL[4]),
        (1, 1): (GOLD[0], GOLD[1], GOLD[2], GOLD[3]),
    }
    for y in range(16):
        for x in range(16):
            qx, lx = divmod(x, 8)
            qy, ly = divmod(y, 8)
            ramp = quads[(qx, qy)]
            if lx in (0, 7) or ly in (0, 7):
                c = ramp[0]
            elif lx <= 2 and ly <= 2:
                c = ramp[3]
            elif _noise('lure_sweet_mint', x, y) > 0.84:
                c = SEDATIVE[4]
            elif _noise('lure_sweet', x, y) > 0.55:
                c = ramp[2]
            else:
                c = ramp[1]
            img.putpixel((x, y), _rgba(c))
    return img


def _block_cage_tex():
    """16x16 atlas: (0..13, 0..13) wrought-iron wire-mesh cutout, right strip solid iron/brass/cream, bottom coiled brass spring."""
    img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    for y in range(16):
        for x in range(16):
            if x < 13 and y < 13:
                # 13x13 wrought-iron crisscrossed wire mesh with clean 2x2 alpha=0 windows
                on_frame = x in (0, 12) or y in (0, 12)
                on_vx = x in (3, 6, 9)
                on_hy = y in (3, 6, 9)
                if on_frame:
                    c = IRON[2] if (x <= 1 and y <= 1) else (IRON[1] if (x == 0 or y == 0) else IRON[0])
                    img.putpixel((x, y), _rgba(c))
                elif on_vx and on_hy:
                    img.putpixel((x, y), _rgba(IRON[2]))
                elif on_vx:
                    img.putpixel((x, y), _rgba(IRON[0] if x == 9 else IRON[1]))
                elif on_hy:
                    img.putpixel((x, y), _rgba(IRON[1] if y < 9 else IRON[0]))
            elif x >= 13 and y < 5:
                # Solid wrought-iron frame/post swatch
                c = IRON[2] if (x == 13 and y == 0) else (IRON[1] if _noise('cage_iron', x, y) > 0.45 else IRON[0])
                img.putpixel((x, y), _rgba(c))
            elif x >= 13 and y < 10:
                # Solid warm brass hinge/latch/handle swatch
                c = BRASS[3] if (x == 13 and y == 5) else (BRASS[2] if _noise('cage_brass', x, y) > 0.35 else BRASS[1])
                img.putpixel((x, y), _rgba(c))
            elif x >= 13:
                # Glazed cream ceramic dish swatch
                c = CREAM[4] if (x == 13 and y == 10) else (CREAM[3] if _noise('cage_cream', x, y) > 0.3 else CREAM[2])
                img.putpixel((x, y), _rgba(c))
            elif y >= 13 and x < 8:
                # Coiled brass torsion spring ribs
                c = BRASS[0] if x % 2 == 0 else (BRASS[3] if y == 13 else BRASS[2])
                img.putpixel((x, y), _rgba(c))
            elif y >= 13:
                # Pale-mint sedative glaze accent swatch
                c = SEDATIVE[4] if y == 13 else SEDATIVE[3]
                img.putpixel((x, y), _rgba(c))
    return img


def _bf(tex_key, uv, cull=None):
    face = {'texture': '#' + tex_key, 'uv': [round(v, 4) for v in uv]}
    if cull:
        face['cullface'] = cull
    return face


def _bbox(lo, hi, faces, rot=None):
    el = {'from': [round(v, 4) for v in lo], 'to': [round(v, 4) for v in hi], 'faces': faces}
    if rot:
        el['rotation'] = rot
    return el


def _all_faces(tex_key, uv):
    return {d: _bf(tex_key, uv) for d in ('up', 'down', 'north', 'south', 'east', 'west')}


def _tray_and_dish_elements():
    """Warm wooden trap base (x=1.5..14.5, z=1.5..14.5, y=0..3.0) + glazed cream dish (y=1.64..2.75).

    ZERO y=0 down faces, ZERO coplanar overlaps.
    """
    CREAM_UV = (13.5, 10.5, 15.5, 15.5)
    elements = [
        # Wooden floor slab (no y=0 down face!)
        _bbox((1.5, 0.0, 1.5), (14.5, 1.6, 14.5), {
            'up': _bf('wood', (1.5, 1.5, 14.5, 14.5)),
            'north': _bf('wood', (1.5, 14.0, 14.5, 15.6)),
            'south': _bf('wood', (1.5, 14.0, 14.5, 15.6)),
            'east': _bf('wood', (1.5, 14.0, 14.5, 15.6)),
            'west': _bf('wood', (1.5, 14.0, 14.5, 15.6)),
        }),
        # Wooden rim walls (y=1.6..3.0, no down face at y=1.6)
        _bbox((1.5, 1.6, 1.5), (14.5, 3.0, 3.2), {
            'up': _bf('wood', (1.5, 1.5, 14.5, 3.2)),
            'north': _bf('wood', (1.5, 12.6, 14.5, 14.0)),
            'south': _bf('wood', (1.5, 12.6, 14.5, 14.0)),
            'east': _bf('wood', (1.5, 12.6, 3.2, 14.0)),
            'west': _bf('wood', (1.5, 12.6, 3.2, 14.0)),
        }),
        _bbox((1.5, 1.6, 12.8), (14.5, 3.0, 14.5), {
            'up': _bf('wood', (1.5, 12.8, 14.5, 14.5)),
            'north': _bf('wood', (1.5, 12.6, 14.5, 14.0)),
            'south': _bf('wood', (1.5, 12.6, 14.5, 14.0)),
            'east': _bf('wood', (12.8, 12.6, 14.5, 14.0)),
            'west': _bf('wood', (12.8, 12.6, 14.5, 14.0)),
        }),
        _bbox((1.5, 1.6, 3.2), (3.2, 3.0, 12.8), {
            'up': _bf('wood', (1.5, 3.2, 3.2, 12.8)),
            'east': _bf('wood', (3.2, 12.6, 12.8, 14.0)),
            'west': _bf('wood', (3.2, 12.6, 12.8, 14.0)),
        }),
        _bbox((12.8, 1.6, 3.2), (14.5, 3.0, 12.8), {
            'up': _bf('wood', (12.8, 3.2, 14.5, 12.8)),
            'east': _bf('wood', (3.2, 12.6, 12.8, 14.0)),
            'west': _bf('wood', (3.2, 12.6, 12.8, 14.0)),
        }),
        # Glazed cream ceramic dish (y=1.64..2.75)
        _bbox((4.4, 1.64, 4.4), (11.6, 2.04, 11.6), {
            d: _bf('cage', CREAM_UV) for d in ('up', 'north', 'south', 'east', 'west')
        }),
        _bbox((4.2, 2.04, 4.2), (11.8, 2.75, 5.0), {
            d: _bf('cage', CREAM_UV) for d in ('up', 'north', 'south', 'east', 'west')
        }),
        _bbox((4.2, 2.04, 11.0), (11.8, 2.75, 11.8), {
            d: _bf('cage', CREAM_UV) for d in ('up', 'north', 'south', 'east', 'west')
        }),
        _bbox((4.2, 2.04, 5.0), (5.0, 2.75, 11.0), {
            d: _bf('cage', CREAM_UV) for d in ('up', 'east', 'west')
        }),
        _bbox((11.0, 2.04, 5.0), (11.8, 2.75, 11.0), {
            d: _bf('cage', CREAM_UV) for d in ('up', 'east', 'west')
        }),
    ]
    return elements


def _sugar_box(lo, hi):
    """Granulated pale-mint sedative sugar mound/crumb. Omits down face when resting on dish floor."""
    dx = min(14.0, hi[0] - lo[0])
    dy = min(14.0, hi[1] - lo[1])
    dz = min(14.0, hi[2] - lo[2])
    faces = {
        'up': _bf('sugar', (1, 1, 1 + dx, 1 + dz)),
        'north': _bf('sugar', (1, 1, 1 + dx, 1 + dy)),
        'south': _bf('sugar', (1, 1, 1 + dx, 1 + dy)),
        'east': _bf('sugar', (1, 1, 1 + dz, 1 + dy)),
        'west': _bf('sugar', (1, 1, 1 + dz, 1 + dy)),
    }
    if lo[1] > 2.2:
        faces['down'] = _bf('sugar', (1, 1, 1 + dx, 1 + dz))
    return _bbox(lo, hi, faces)


def _sweet_box(lo, hi, quad):
    """Bright pastel/amber candy mapped strictly inside its 8x8 quadrant (inset by 1 texel)."""
    u0, v0 = quad[0] * 8 + 1, quad[1] * 8 + 1
    u1, v1 = u0 + 6, v0 + 6
    return _bbox(lo, hi, _all_faces('sweets', (u0, v0, u1, v1)))


def _sweets_elements(bites):
    if bites == 0:
        return [
            _sugar_box((5.05, 2.07, 5.05), (10.95, 3.45, 10.95)),
            _sugar_box((5.65, 3.30, 5.65), (10.35, 4.35, 10.35)),
            _sugar_box((6.55, 4.18, 6.55), (9.45, 4.95, 9.45)),
            _sweet_box((5.45, 4.26, 5.55), (6.95, 5.20, 7.05), (0, 0)),   # Pink (NW)
            _sweet_box((7.35, 4.82, 6.65), (8.95, 5.65, 8.25), (1, 0)),   # Amber (Peak)
            _sweet_box((5.70, 4.10, 8.50), (7.20, 5.15, 10.00), (0, 1)),  # Mint (SW)
            _sweet_box((8.55, 4.12, 8.45), (10.05, 5.20, 9.95), (1, 1)),  # Lemon (SE)
        ]
    if bites == 1:
        return [
            _sugar_box((5.10, 2.07, 5.10), (10.90, 3.10, 10.90)),
            _sugar_box((6.60, 2.95, 5.30), (10.70, 3.95, 9.35)),
            _sweet_box((7.10, 3.80, 5.65), (8.65, 4.75, 7.20), (0, 0)),   # Pink
            _sweet_box((8.90, 3.80, 7.20), (10.45, 4.85, 8.75), (1, 0)),  # Amber
        ]
    if bites == 2:
        return [
            _sugar_box((6.30, 2.07, 5.35), (10.70, 2.72, 10.00)),
            _sugar_box((5.30, 2.07, 8.40), (6.20, 2.55, 9.95)),
            _sweet_box((8.05, 2.58, 6.95), (9.55, 3.55, 8.45), (1, 0)),   # Amber
        ]
    return [
        _sugar_box((5.45, 2.07, 5.60), (6.75, 2.52, 6.80)),
        _sugar_box((8.65, 2.07, 5.45), (10.10, 2.56, 6.75)),
        _sugar_box((7.15, 2.07, 8.15), (8.60, 2.48, 9.55)),
        _sugar_box((5.40, 2.07, 9.00), (6.55, 2.46, 10.15)),
    ]


def _hardware_and_cage_elements(trapped):
    """Front brass trip plate, rear brass torsion springs & hinge, and wrought-iron wire-mesh cage dome."""
    IRON_UV = (13.5, 0.5, 15.5, 4.5)
    BRASS_UV = (13.5, 5.5, 15.5, 9.5)
    SPRING_UV = (0.5, 13.5, 7.5, 15.5)
    MESH_UV = (0.0, 0.0, 13.0, 13.0)

    elements = [
        # Rear coiled brass torsion springs & central hinge mounted behind cage rim (z=14.04..14.48)
        _bbox((3.4, 3.03, 14.04), (5.4, 3.92, 14.48), _all_faces('cage', SPRING_UV)),
        _bbox((10.6, 3.03, 14.04), (12.6, 3.92, 14.48), _all_faces('cage', SPRING_UV)),
        _bbox((6.8, 3.03, 14.04), (9.2, 3.76, 14.48), _all_faces('cage', BRASS_UV)),
    ]

    if trapped:
        # Snapped-down front brass trip plate + clamped latch hook over front cage rail
        elements += [
            _bbox((5.6, 3.03, 2.75), (10.4, 3.26, 3.95), _all_faces('cage', BRASS_UV)),
            _bbox((7.1, 2.70, 1.55), (8.9, 3.88, 1.96), _all_faces('cage', BRASS_UV)),
        ]
        y_base = 3.06
        rot = None
    else:
        # Armed front brass trip treadle + upright trigger catch + angled spring tension arms
        elements += [
            _bbox((5.6, 3.03, 2.75), (10.4, 3.38, 3.95), _all_faces('cage', BRASS_UV)),
            _bbox((7.6, 3.41, 2.85), (8.4, 3.92, 3.35), _all_faces('cage', BRASS_UV)),
            _bbox((4.1, 3.30, 13.55), (4.6, 5.40, 13.95), _all_faces('cage', BRASS_UV),
                  rot={'origin': [4.35, 3.3, 13.75], 'axis': 'x', 'angle': 22.5}),
            _bbox((11.4, 3.30, 13.55), (11.9, 5.40, 13.95), _all_faces('cage', BRASS_UV),
                  rot={'origin': [11.65, 3.3, 13.75], 'axis': 'x', 'angle': 22.5}),
        ]
        y_base = 3.20
        # Minecraft 1.21.1 JSON element rotation supports 45 deg (closest valid angle to ~52 deg hinge lift)
        rot = {'origin': [8.0, 3.2, 13.6], 'axis': 'x', 'angle': 45.0}

    y0 = y_base
    y1 = y0 + 0.60       # bottom iron rail top (3.66 closed / 3.80 open)
    y2 = y0 + 8.85       # upper iron rim bottom (11.91 closed)
    y3 = y2 + 0.60       # upper iron rim top (12.51 closed)
    y4 = y3 + 0.03       # dome shoulder mesh bottom (12.54)
    y5 = y4 + 0.10       # dome shoulder mesh top (12.64)
    y6 = y5 + 0.04       # crown frame bottom (12.68)
    y7 = y6 + 0.60       # crown frame top (13.28)
    y_roof0 = y6 + 0.28  # recessed top roof mesh (12.96..13.06)
    y_roof1 = y_roof0 + 0.10
    y_bar0 = y7 + 0.03   # top brass latch bar (13.31..13.61)
    y_bar1 = y_bar0 + 0.30
    y_knob0 = y_bar1 + 0.03  # top brass knob (13.64..13.86 closed, 13.78..14.00 open)
    y_knob1 = y_knob0 + 0.22

    ns_rail = lambda x0, x1, ya, yb, z0, z1: _bbox((x0, ya, z0), (x1, yb, z1), _all_faces('cage', IRON_UV), rot=rot)
    ew_rail = lambda x0, x1, ya, yb, z0, z1: _bbox(
        (x0, ya, z0), (x1, yb, z1),
        {d: _bf('cage', IRON_UV) for d in ('up', 'down', 'east', 'west')},
        rot=rot,
    )
    post = lambda x0, x1, z0, z1: _bbox(
        (x0, y1, z0), (x1, y2, z1),
        {d: _bf('cage', IRON_UV) for d in ('north', 'south', 'east', 'west')},
        rot=rot,
    )

    elements += [
        # Bottom wrought-iron frame (x=2..14, z=2..14)
        ns_rail(2.0, 14.0, y0, y1, 2.0, 2.6),
        ns_rail(2.0, 14.0, y0, y1, 13.4, 14.0),
        ew_rail(2.0, 2.6, y0, y1, 2.6, 13.4),
        ew_rail(13.4, 14.0, y0, y1, 2.6, 13.4),
        # Four wrought-iron corner posts
        post(2.0, 2.6, 2.0, 2.6),
        post(13.4, 14.0, 2.0, 2.6),
        post(2.0, 2.6, 13.4, 14.0),
        post(13.4, 14.0, 13.4, 14.0),
        # Cutout wire-mesh side walls (0.10 thick so front/back faces are never coplanar)
        _bbox((2.6, y1, 2.25), (13.4, y2, 2.35), {d: _bf('cage', MESH_UV) for d in ('north', 'south')}, rot=rot),
        _bbox((2.6, y1, 13.65), (13.4, y2, 13.75), {d: _bf('cage', MESH_UV) for d in ('north', 'south')}, rot=rot),
        _bbox((2.25, y1, 2.6), (2.35, y2, 13.4), {d: _bf('cage', MESH_UV) for d in ('east', 'west')}, rot=rot),
        _bbox((13.65, y1, 2.6), (13.75, y2, 13.4), {d: _bf('cage', MESH_UV) for d in ('east', 'west')}, rot=rot),
        # Upper wrought-iron frame
        ns_rail(2.0, 14.0, y2, y3, 2.0, 2.6),
        ns_rail(2.0, 14.0, y2, y3, 13.4, 14.0),
        ew_rail(2.0, 2.6, y2, y3, 2.6, 13.4),
        ew_rail(13.4, 14.0, y2, y3, 2.6, 13.4),
        # Stepped dome shoulder mesh panels bridging outer rim to upper crown
        _bbox((2.6, y4, 2.6), (13.4, y5, 3.5), {d: _bf('cage', MESH_UV) for d in ('up', 'down')}, rot=rot),
        _bbox((2.6, y4, 12.5), (13.4, y5, 13.4), {d: _bf('cage', MESH_UV) for d in ('up', 'down')}, rot=rot),
        _bbox((2.6, y4, 3.5), (3.5, y5, 12.5), {d: _bf('cage', MESH_UV) for d in ('up', 'down')}, rot=rot),
        _bbox((12.5, y4, 3.5), (13.4, y5, 12.5), {d: _bf('cage', MESH_UV) for d in ('up', 'down')}, rot=rot),
        # Upper dome crown iron frame
        ns_rail(3.5, 12.5, y6, y7, 3.5, 4.1),
        ns_rail(3.5, 12.5, y6, y7, 11.9, 12.5),
        ew_rail(3.5, 4.1, y6, y7, 4.1, 11.9),
        ew_rail(11.9, 12.5, y6, y7, 4.1, 11.9),
        # Recessed cutout wire-mesh dome roof + top brass handle
        _bbox((4.1, y_roof0, 4.1), (11.9, y_roof1, 11.9), {d: _bf('cage', MESH_UV) for d in ('up', 'down')}, rot=rot),
        _bbox((4.1, y_bar0, 7.6), (11.9, y_bar1, 8.4), _all_faces('cage', BRASS_UV), rot=rot),
        _bbox((7.2, y_knob0, 7.3), (8.8, y_knob1, 8.7), _all_faces('cage', BRASS_UV), rot=rot),
    ]
    return elements


def _sweet_lure_block_model(bites, trapped=False):
    elements = _tray_and_dish_elements()
    elements += _sweets_elements(bites)
    elements += _hardware_and_cage_elements(trapped=trapped)

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/sweet_lure_box_wood',
            'wood': 'mcyukkuri:block/sweet_lure_box_wood',
            'sugar': 'mcyukkuri:block/sweet_lure_box_sugar',
            'sweets': 'mcyukkuri:block/sweet_lure_box_sweets',
            'cage': 'mcyukkuri:block/sweet_lure_box_cage',
        },
        'elements': elements,
    }


# ---- Mesh & Sprite Verification -------------------------------------------------------------------------------------
FACE_AXIS = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}


def check_block_model_mesh(name, model):
    """Fail on y=0 down faces, exterior neighbour-block faces, out-of-range UVs, or coplanar overlapping faces."""
    elements = model['elements']
    errors = []
    faces = []
    for i, e in enumerate(elements):
        lo, hi = e['from'], e['to']
        for fname, fobj in e['faces'].items():
            uv = fobj.get('uv', [])
            if len(uv) != 4 or any(v < -1e-4 or v > 16.0 + 1e-4 for v in uv):
                errors.append(f'{name} #{i}/{fname}: uv out of [0, 16]: {uv}')
            axis, high = FACE_AXIS[fname]
            plane = (hi if high else lo)[axis]
            if axis == 1 and not high and abs(plane) < 1e-4:
                errors.append(f'{name} #{i}/{fname}: forbidden y=0 down face')
            if axis in (0, 2) and (abs(plane) < 1e-4 or abs(plane - 16.0) < 1e-4):
                errors.append(f'{name} #{i}/{fname}: exterior block boundary face at {plane}')
            rect = [(lo[k], hi[k]) for k in range(3) if k != axis]
            faces.append((axis, plane, rect, f'#{i}/{fname}'))
    for (ax1, pl1, r1, a), (ax2, pl2, r2, b) in combinations(faces, 2):
        if ax1 == ax2 and abs(pl1 - pl2) < 0.02 and all(
            max(lo, lo2) < min(hi, hi2) - 1e-6 for (lo, hi), (lo2, hi2) in zip(r1, r2)
        ):
            errors.append(f'{name}: coplanar overlap {a} & {b} on plane {pl1}')
    if errors:
        raise ValueError('\n'.join(errors))


def check_sprite_image(name, img):
    """Enforce pure vanilla 16x16 rules: RGBA, no partial alpha, no pure black."""
    if img.size != (16, 16):
        raise ValueError(f'{name}: expected 16x16 sprite, got {img.size}')
    px = img.convert('RGBA')
    for y in range(16):
        for x in range(16):
            r, g, b, a = px.getpixel((x, y))
            if a not in (0, 255):
                raise ValueError(f'{name}: partial alpha {a} at ({x}, {y})')
            if a == 255 and (r, g, b) == (0, 0, 0):
                raise ValueError(f'{name}: forbidden pure black pixel at ({x}, {y})')


# ---- Outputs & Export -----------------------------------------------------------------------------------------------
def _json_bytes(obj, compact=False):
    if compact:
        return (json.dumps(obj, ensure_ascii=False, separators=(',', ':')) + '\n').encode('utf-8')
    return (json.dumps(obj, ensure_ascii=False, indent=2) + '\n').encode('utf-8')


def _item_generated(item_id, overrides=None):
    model = {
        'parent': 'minecraft:item/generated',
        'textures': {'layer0': f'mcyukkuri:item/{item_id}'},
    }
    if overrides:
        model['overrides'] = overrides
    return model


def outputs():
    files = {}

    def add_png(rel_asset_path, snap_name, img):
        raw = _png_bytes(img)
        target = ASSETS / rel_asset_path
        snap = SNAPSHOTS / snap_name
        files[target] = preserve_equivalent_png(target, raw)
        files[snap] = preserve_equivalent_png(snap, raw)

    # 1 & 2. small_yukkuri_manju & large_yukkuri_manju (4 sweetness tiers each)
    for base, large in (('small_yukkuri_manju', False), ('large_yukkuri_manju', True)):
        for suffix in MANJU_TIERS:
            item_id = f'{base}{suffix}'
            img = _draw_manju(item_id, large=large, tier_suffix=suffix)
            check_sprite_image(item_id, img)
            add_png(f'textures/item/{item_id}.png', f'{item_id}.png', img)
            overrides = None
            if suffix == '':
                overrides = [
                    {'predicate': {'mcyukkuri:sweetness_tier': pred}, 'model': f'mcyukkuri:item/{base}{tier_suf}'}
                    for pred, tier_suf in MANJU_TIERS_PREDICATE
                ]
            files[ASSETS / f'models/item/{item_id}.json'] = _json_bytes(_item_generated(item_id, overrides))

    # 3. orange_juice_drip (sprite + 3D prop)
    drip_sprite = _draw_orange_juice_drip_sprite()
    check_sprite_image('orange_juice_drip', drip_sprite)
    add_png('textures/item/orange_juice_drip.png', 'orange_juice_drip.png', drip_sprite)
    files[ASSETS / 'models/item/orange_juice_drip.json'] = _json_bytes(_item_generated('orange_juice_drip'))

    prop_atlas = _build_drip_prop_atlas()
    add_png('textures/props/orange_juice_drip.png', 'orange_juice_drip_prop.png', prop_atlas)
    drip_mesh_path = ASSETS / 'yukkuri_props/orange_juice_drip.json'
    drip_mesh = _json_bytes(_build_orange_juice_drip_mesh(), compact=True)
    files[drip_mesh_path] = preserve_negative_zero_mesh_json(drip_mesh_path, drip_mesh)

    # 4. anti_non_yukkuri_medicine
    med_sprite = _draw_anti_non_yukkuri_medicine()
    check_sprite_image('anti_non_yukkuri_medicine', med_sprite)
    add_png('textures/item/anti_non_yukkuri_medicine.png', 'anti_non_yukkuri_medicine.png', med_sprite)
    files[ASSETS / 'models/item/anti_non_yukkuri_medicine.json'] = _json_bytes(_item_generated('anti_non_yukkuri_medicine'))

    # 5. sweet_lure_box (sprite + 5 block models + blockstate + loot table)
    lure_sprite = _draw_sweet_lure_box_sprite()
    check_sprite_image('sweet_lure_box', lure_sprite)
    add_png('textures/item/sweet_lure_box.png', 'sweet_lure_box.png', lure_sprite)
    files[ASSETS / 'models/item/sweet_lure_box.json'] = _json_bytes(_item_generated('sweet_lure_box'))

    add_png('textures/block/sweet_lure_box_wood.png', 'sweet_lure_box_wood.png', _block_wood_tex())
    add_png('textures/block/sweet_lure_box_sugar.png', 'sweet_lure_box_sugar.png', _block_sugar_tex())
    add_png('textures/block/sweet_lure_box_sweets.png', 'sweet_lure_box_sweets.png', _block_sweets_tex())
    add_png('textures/block/sweet_lure_box_cage.png', 'sweet_lure_box_cage.png', _block_cage_tex())

    def _register_block_model(bname, bmodel):
        check_block_model_mesh(bname, bmodel)
        for idx, e in enumerate(bmodel['elements']):
            for ax in (0, 2):
                if e['from'][ax] < 1.5 - 1e-4 or e['to'][ax] > 14.5 + 1e-4:
                    raise ValueError(f'{bname} #{idx}: x/z out of [1.5, 14.5]: {e["from"]}..{e["to"]}')
        files[ASSETS / f'models/block/{bname}.json'] = _json_bytes(bmodel)

    variants = {}
    for bites in range(4):
        bname = f'sweet_lure_box_bites{bites}'
        _register_block_model(bname, _sweet_lure_block_model(bites, trapped=False))
        variants[f'bites={bites},trapped=false'] = {'model': f'mcyukkuri:block/{bname}'}

    _register_block_model('sweet_lure_box_trapped', _sweet_lure_block_model(3, trapped=True))
    for bites in range(4):
        variants[f'bites={bites},trapped=true'] = {'model': 'mcyukkuri:block/sweet_lure_box_trapped'}

    files[ASSETS / 'blockstates/sweet_lure_box.json'] = _json_bytes({'variants': variants})
    files[RUN / 'data/mcyukkuri/loot_table/blocks/sweet_lure_box.json'] = _json_bytes({
        'type': 'minecraft:block',
        'pools': [
            {
                'rolls': 1,
                'entries': [{'type': 'minecraft:item', 'name': 'minecraft:bowl'}],
                'conditions': [{'condition': 'minecraft:survives_explosion'}],
            }
        ],
    })

    return files


def _manifest_bytes(files):
    manifest = {
        'authoring': 'art/props/factory-items/build.py',
        'status': 'pending_user_confirmation',
        'exports': {
            p.relative_to(ROOT).as_posix(): hashlib.sha256(data).hexdigest()
            for p, data in sorted(files.items(), key=lambda kv: kv[0].relative_to(ROOT).as_posix())
        },
    }
    return _json_bytes(manifest)


def export(check=False):
    """Build (or verify when check=True) all §9 factory items, 3D drip prop, placed block, snapshots, and manifest."""
    files = outputs()
    manifest_path = HERE / 'manifest.json'
    all_files = {**files, manifest_path: _manifest_bytes(files)}

    stale = []
    for path, expected in sorted(all_files.items(), key=lambda kv: kv[0].relative_to(ROOT).as_posix()):
        if not path.is_file():
            stale.append(path)
            continue
        actual = path.read_bytes()
        if path.suffix == '.json':
            if actual.replace(b'\r\n', b'\n') != expected.replace(b'\r\n', b'\n'):
                stale.append(path)
        elif actual != expected:
            stale.append(path)

    if check:
        if stale:
            for p in stale:
                print('STALE', p.relative_to(ROOT).as_posix())
            raise SystemExit(f'Factory items check failed: {len(stale)} stale file(s).')
        print(f'Factory items: {len(all_files)} files match (meshes & sprites verified).')
        return {p.relative_to(ROOT).as_posix(): hashlib.sha256(d).hexdigest() for p, d in sorted(files.items())}

    for path in stale:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(all_files[path])

    print(f'Factory items: wrote {len(stale)} of {len(all_files)} files.')
    return {p.relative_to(ROOT).as_posix(): hashlib.sha256(d).hexdigest() for p, d in sorted(files.items())}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='Read-only verification of all exports, meshes, and manifest.')
    args = parser.parse_args()
    export(check=args.check)
    return 0


if __name__ == '__main__':
    sys.exit(main())
