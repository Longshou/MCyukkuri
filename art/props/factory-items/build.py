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
IRON, WOOD, PLANK, BRASS, GLASS, STRING = T.IRON, T.WOOD, T.PLANK, T.BRASS, T.GLASS, T.STRING
PINK, RED = T.PINK, T.RED
JUICE, CORK, GOLD = S.JUICE, S.CORK, S.GOLD
TALL, SKY, MARBLE, SKIN, PAPER, INK = D.TALL, D.SKY, D.MARBLE, D.SKIN, D.PAPER, D.INK
BERRY, TEAL, AMBER, MINTC = D.BERRY, D.TEAL, D.AMBER, D.MINTC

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
        # Plump child-sized bun (~14x12 px: x=1..14, y=1..12)
        i.disc((7.5, 6.8), 6.8, ramp, ry=5.6, glint=spec['glint'])
        i.finish()
        if spec['cream_highlight']:
            for xy in ((4, 3), (5, 3), (4, 4)):
                i.px[xy] = _rgba(ramp[4])
            if spec['extra_glaze']:
                for xy in ((6, 3), (3, 4)):
                    i.px[xy] = _rgba(ramp[4])
        # Plain neutral closed-eye stasis expression (-  - / —): zero U-smile curve, zero blush, zero sparkles
        for xy in ((4, 6), (5, 6), (10, 6), (11, 6)):
            i.px[xy] = eye_c
        for xy in ((7, 8), (8, 8)):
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


# ---- 3. orange_juice_drip (16x16 item sprite + 3D head-mounted prop) -------------------------------------------------
DRIP_SPRITE = [
    "......oooo......",
    ".....oHbbco.....",
    ".....o.MM.o.....",
    "....ogggggo.....",
    "...ogWJJJJJo....",
    "...ogWJJJJjo....",
    "...ogpJJJjjo....",
    "...ogJJjjjDo....",
    "....ogjKKDo.....",
    ".....oKcKo......",
    "......oao.......",
    ".....oao........",
    "....oa.o........",
    "....oao.ii......",
    ".....oaiIci.....",
    ".......is.......",
]


def _draw_orange_juice_drip_sprite():
    i = Icon('orange_juice_drip')
    i.rows(legend(
        o=(IRON, 0), b=(IRON, 2), H=(IRON, 4), c=(IRON, 3), M=(BRASS, 2),
        g=(GLASS, 2), W=(GLASS, 3),
        p=(JUICE, 4), J=(JUICE, 2), j=(JUICE, 1), D=(JUICE, 0),
        K=(CORK, 0),
        a=(JUICE, 2),
        i=(IRON, 0), I=(IRON, 4), s=(IRON, 1),
    ), DRIP_SPRITE)
    # Give glass bottle its own darkest glass outline where it meets transparency (never black)
    glass_o = _rgba(GLASS[0])
    for y in range(3, 10):
        for x in range(2, 13):
            if (x, y) in i.px and DRIP_SPRITE[y][x] == 'o':
                i.px[(x, y)] = glass_o
    # Amber tube darkest outline
    tube_o = _rgba(JUICE[0])
    for y in range(10, 15):
        for x in range(3, 9):
            if (x, y) in i.px and DRIP_SPRITE[y][x] == 'o':
                i.px[(x, y)] = tube_o
    return _paint_icon_rgba(i)


# 32x32 RGBA atlas for orange_juice_drip 3D prop:
# Organized into 4x4 uniform solid color blocks so every texel-center UV (k + 0.5) / 32.0
# sits inside a solid 4x4 block with identical neighbours -> zero uv_boundary defects.
PROP_SWATCHES = {
    # (col_block, row_block): (hex_color, alpha)
    'iron_dark':   (0, 0, IRON[0], 255),
    'iron_mid':    (1, 0, IRON[1], 255),
    'iron_light':  (2, 0, IRON[2], 255),
    'iron_glint':  (3, 0, IRON[4], 255),
    'brass_mid':   (4, 0, BRASS[2], 255),
    'brass_dark':  (5, 0, BRASS[1], 255),

    'juice_bright': (0, 1, JUICE[3], 255),
    'juice_mid':    (1, 1, JUICE[2], 255),
    'juice_dark':   (2, 1, JUICE[1], 255),
    'juice_deep':   (3, 1, JUICE[0], 255),

    'cork_light':  (0, 2, CORK[2], 255),
    'cork_mid':    (1, 2, CORK[1], 255),
    'cork_dark':   (2, 2, CORK[0], 255),

    'tube_light':  (0, 3, JUICE[3], 230),
    'tube_mid':    (1, 3, JUICE[2], 230),
    'tube_dark':   (2, 3, JUICE[1], 230),

    'glass_glint': (0, 4, GLASS[3], 125),
    'glass_body':  (1, 4, GLASS[2], 105),
    'glass_edge':  (2, 4, GLASS[1], 130),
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


def _emit_box(rows, lo, hi, swatches_by_face):
    for face, corners in CORNERS.items():
        if face not in swatches_by_face:
            continue
        pts = [[hi[k] if c[k] else lo[k] for k in range(3)] for c in corners]
        e1 = [pts[3][k] - pts[0][k] for k in range(3)]
        e2 = [pts[2][k] - pts[0][k] for k in range(3)]
        n = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
        ln = math.sqrt(sum(v * v for v in n)) or 1.0
        n = [v / ln for v in n]
        u, v = _swatch_uv(swatches_by_face[face])
        for tri in ((0, 3, 2), (0, 2, 1)):
            for idx in tri:
                rows.append([*pts[idx], u, v, *n])


def _shade_faces(top, light, dark, bottom):
    return {'up': top, 'north': light, 'west': light, 'south': dark, 'east': dark, 'down': bottom}


def _build_orange_juice_drip_mesh():
    """Baked prop mesh matching pin_tool.json format.

    Origin (0, 0, 0) = scalp insertion tip of needle.
    Every sub-part is stepped/inset by >= 0.10 px so ZERO coplanar faces exist.
    """
    opaque_rows = []
    glass_rows = []

    # 1. Steel needle & hub (y = 0 .. 1.55, centered at x=0, z=0)
    _emit_box(opaque_rows, (-0.14, 0.0, -0.14), (0.14, 0.95, 0.14),
              _shade_faces('iron_glint', 'iron_glint', 'iron_light', 'iron_mid'))
    _emit_box(opaque_rows, (-0.42, 0.80, -0.42), (0.42, 1.55, 0.42),
              _shade_faces('iron_light', 'iron_light', 'iron_mid', 'iron_dark'))
    _emit_box(opaque_rows, (-0.30, 1.44, -0.30), (0.30, 1.80, 0.30),
              _shade_faces('brass_mid', 'brass_mid', 'brass_dark', 'brass_dark'))

    # 2. Wrought-iron IV hook pole rising (+x offset), bracket, cross-arm at y~10.5, hanger
    _emit_box(opaque_rows, (0.25, 1.00, -0.16), (2.00, 1.38, 0.16),
              _shade_faces('iron_mid', 'iron_mid', 'iron_dark', 'iron_dark'))
    _emit_box(opaque_rows, (1.80, 1.20, -0.28), (2.36, 10.65, 0.28),
              _shade_faces('iron_mid', 'iron_mid', 'iron_dark', 'iron_dark'))
    _emit_box(opaque_rows, (-0.45, 10.30, -0.18), (2.55, 10.82, 0.18),
              _shade_faces('iron_light', 'iron_mid', 'iron_dark', 'iron_dark'))
    # Hanger stem & bottle harness cap at top of inverted bottle
    _emit_box(opaque_rows, (-0.14, 9.75, -0.10), (0.14, 10.48, 0.10),
              _shade_faces('iron_mid', 'iron_mid', 'iron_dark', 'iron_dark'))
    _emit_box(opaque_rows, (-0.78, 9.65, -0.78), (0.78, 9.96, 0.78),
              _shade_faces('brass_mid', 'brass_mid', 'brass_dark', 'brass_dark'))
    _emit_box(opaque_rows, (-1.42, 8.92, -1.42), (1.42, 9.22, 1.42),
              _shade_faces('iron_mid', 'iron_mid', 'iron_dark', 'iron_dark'))

    # 3. Vivid amber JUICE fill & cork inside the inverted bottle (y = 5.65 .. 9.45)
    _emit_box(opaque_rows, (-1.10, 7.35, -1.10), (1.10, 9.46, 1.10),
              _shade_faces('juice_bright', 'juice_bright', 'juice_mid', 'juice_dark'))
    _emit_box(opaque_rows, (-0.80, 6.85, -0.80), (0.80, 7.50, 0.80),
              _shade_faces('juice_bright', 'juice_mid', 'juice_dark', 'juice_deep'))
    _emit_box(opaque_rows, (-0.40, 6.32, -0.40), (0.40, 6.98, 0.40),
              _shade_faces('juice_mid', 'juice_mid', 'juice_dark', 'juice_deep'))
    _emit_box(opaque_rows, (-0.48, 5.64, -0.48), (0.48, 6.46, 0.48),
              _shade_faces('cork_light', 'cork_light', 'cork_mid', 'cork_dark'))

    # 4. Thin amber drip chamber & gently curved drip tube down to needle hub (y = 1.65 .. 5.78)
    _emit_box(opaque_rows, (-0.25, 4.76, -0.25), (0.25, 5.78, 0.25),
              _shade_faces('tube_light', 'tube_light', 'tube_mid', 'tube_dark'))
    _emit_box(opaque_rows, (-0.20, 3.60, -0.10), (0.06, 4.90, 0.16),
              _shade_faces('tube_light', 'tube_light', 'tube_mid', 'tube_dark'))
    _emit_box(opaque_rows, (-0.34, 2.55, -0.04), (-0.08, 3.74, 0.22),
              _shade_faces('tube_light', 'tube_mid', 'tube_dark', 'tube_dark'))
    _emit_box(opaque_rows, (-0.20, 1.65, -0.14), (0.06, 2.69, 0.12),
              _shade_faces('tube_light', 'tube_mid', 'tube_dark', 'tube_dark'))

    # 5. Translucent outer inverted glass bottle (y = 5.90 .. 9.80)
    _emit_box(glass_rows, (-1.28, 7.15, -1.28), (1.28, 9.80, 1.28),
              _shade_faces('glass_glint', 'glass_glint', 'glass_body', 'glass_edge'))
    _emit_box(glass_rows, (-0.96, 6.65, -0.96), (0.96, 7.28, 0.96),
              _shade_faces('glass_glint', 'glass_body', 'glass_edge', 'glass_edge'))
    _emit_box(glass_rows, (-0.64, 6.12, -0.64), (0.64, 6.78, 0.64),
              _shade_faces('glass_body', 'glass_body', 'glass_edge', 'glass_edge'))
    _emit_box(glass_rows, (-0.76, 5.90, -0.76), (0.76, 6.24, 0.76),
              _shade_faces('glass_glint', 'glass_body', 'glass_edge', 'glass_edge'))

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
            {'name': 'glass_bottle', 'start': len(opaque_rows), 'count': len(glass_rows), 'texture': tex_ref, 'translucent': True},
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


# ---- 5. sweet_lure_box (Mechanical Spring-Snare Hoist Trap: 16x16 item sprite + 8 block states) ----------------------
HEMP = ['#4f3319', '#7d562d', '#a87b44', '#cfa467', '#e8c488']           # braided hemp snare & hoist rope

LURE_ITEM = [
    "................",
    "....ggggggii....",
    "...gwwddwwISi...",
    "..gwddg.hRRKck..",
    ".gwddg.hR..r.Kk.",
    ".iii...hR..rKk..",
    ".iIi...hRRrk....",
    ".isi............",
    ".isi...WPPJJ....",
    ".iSi..WWMqYYp...",
    ".iSioWWWWWWpppo.",
    ".iSioBbbbbbbbBo.",
    ".iSiobmmmmmmmbo.",
    ".iii.oBbbbbbBo..",
    "......ooooooo...",
    "................",
]


def _draw_sweet_lure_box_sprite():
    i = Icon('sweet_lure_box')
    i.rows(legend(
        o=(WOOD, 0), B=(WOOD, 1), b=(WOOD, 2), m=(WOOD, 3),
        g=(WOOD, 0), d=(WOOD, 2), w=(WOOD, 3),
        i=(IRON, 0), S=(IRON, 1), s=(IRON, 2), I=(IRON, 3), H=(IRON, 4),
        k=(BRASS, 0), c=(BRASS, 2), K=(BRASS, 3),
        h=(HEMP, 0), r=(HEMP, 2), R=(HEMP, 3),
        W=(PAPER, 4), q=(PAPER, 3), p=(PAPER, 2),
        P=(PINK, 3), J=(JUICE, 3), M=(TEAL, 3), Y=(GOLD, 2),
    ), LURE_ITEM)
    # Outline the sugar mound & candies in PAPER[0] where adjacent to transparent sky
    sugar_o = _rgba(PAPER[0])
    to_outline = set()
    for y in range(7, 11):
        for x in range(4, 15):
            if (x, y) not in i.px and any(
                (x + dx, y + dy) in i.px and 8 <= (y + dy) <= 10 and (x + dx) >= 5
                and LURE_ITEM[y + dy][x + dx] in ('W', 'q', 'p', 'P', 'J', 'M', 'Y')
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
    img = Image.new('RGBA', (16, 16))
    shades = (_rgba(PAPER[4]), _rgba(PAPER[3]), _rgba(PAPER[2]), _rgba('#f6f3e6'))
    for y in range(16):
        for x in range(16):
            r = _noise('lure_sugar', x, y)
            if r > 0.72:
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
    """Four 8x8 pastel/amber candy swatches: NW pink, NE honey-amber, SW mint-teal, SE lemon-gold."""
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
            elif _noise('lure_sweet', x, y) > 0.55:
                c = ramp[2]
            else:
                c = ramp[1]
            img.putpixel((x, y), _rgba(c))
    return img


def _block_snare_tex():
    """Four 8x8 trap hardware swatches: NW wrought iron, NE brass trip-latch, SW vertical braided hemp, SE coiled hemp."""
    img = Image.new('RGBA', (16, 16))
    for y in range(16):
        for x in range(16):
            qx, lx = divmod(x, 8)
            qy, ly = divmod(y, 8)
            if (qx, qy) == (0, 0):  # Wrought iron
                if lx in (0, 7) or ly in (0, 7):
                    c = IRON[0]
                elif lx <= 2 and ly <= 2:
                    c = IRON[3]
                elif (lx, ly) in ((1, 5), (5, 1), (5, 5)):
                    c = IRON[3]
                elif _noise('lure_iron', x, y) > 0.55:
                    c = IRON[2]
                else:
                    c = IRON[1]
            elif (qx, qy) == (1, 0):  # Brass trip-latch
                if lx in (0, 7) or ly in (0, 7):
                    c = BRASS[0]
                elif lx <= 2 and ly <= 2:
                    c = BRASS[3]
                elif ly in (3, 4) and 1 <= lx <= 6:
                    c = BRASS[3] if _noise('lure_brass', x, y) > 0.4 else BRASS[2]
                else:
                    c = BRASS[2] if _noise('lure_brass', x, y) > 0.5 else BRASS[1]
            elif (qx, qy) == (0, 1):  # Vertical braided hemp rope
                if lx in (0, 7) or ly in (0, 7):
                    c = HEMP[0]
                else:
                    twist = (lx + ly) % 3
                    c = HEMP[3] if twist == 0 else (HEMP[2] if twist == 1 else HEMP[1])
            else:  # Coiled / horizontal braided hemp rope
                if lx in (0, 7) or ly in (0, 7):
                    c = HEMP[0]
                else:
                    twist = (lx + 2 * ly) % 3
                    c = HEMP[4] if (twist == 0 and ly <= 2) else (HEMP[3] if twist == 0 else (HEMP[2] if twist == 1 else HEMP[1]))
            img.putpixel((x, y), _rgba(c))
    return img


def _bf(tex_key, uv, cull=None):
    face = {'texture': '#' + tex_key, 'uv': [round(v, 4) for v in uv]}
    if cull:
        face['cullface'] = cull
    return face


def _bbox(lo, hi, faces):
    return {'from': [round(v, 4) for v in lo], 'to': [round(v, 4) for v in hi], 'faces': faces}


def _all_faces(tex_key, uv):
    return {d: _bf(tex_key, uv) for d in ('up', 'down', 'north', 'south', 'east', 'west')}


def _ground_faces(tex_key, uv):
    """All faces except y=0 down face (forbidden by check_block_model_mesh)."""
    return {d: _bf(tex_key, uv) for d in ('up', 'north', 'south', 'east', 'west')}


def _snare_uv(quad):
    u0, v0 = quad[0] * 8 + 1, quad[1] * 8 + 1
    return (u0, v0, u0 + 6, v0 + 6)


def _wood_box(lo, hi):
    dx = min(14.0, max(1.0, hi[0] - lo[0]))
    dy = min(14.0, max(1.0, hi[1] - lo[1]))
    dz = min(14.0, max(1.0, hi[2] - lo[2]))
    return _bbox(lo, hi, {
        'up': _bf('wood', (1, 1, 1 + dx, 1 + dz)),
        'down': _bf('wood', (1, 1, 1 + dx, 1 + dz)),
        'north': _bf('wood', (1, 1, 1 + dx, 1 + dy)),
        'south': _bf('wood', (1, 1, 1 + dx, 1 + dy)),
        'east': _bf('wood', (1, 1, 1 + dz, 1 + dy)),
        'west': _bf('wood', (1, 1, 1 + dz, 1 + dy)),
    })


def _snare_box(lo, hi, quad, grounded=False):
    faces = _ground_faces('snare', _snare_uv(quad)) if grounded else _all_faces('snare', _snare_uv(quad))
    return _bbox(lo, hi, faces)


def _bowl_elements():
    """Shallow wooden bowl (x=3..13, z=3..13, y=0..4). ZERO y=0 down face, ZERO coplanar overlaps."""
    floor = _bbox((3, 0, 3), (13, 1.5, 13), {
        'up': _bf('wood', (3, 3, 13, 13)),
        'north': _bf('wood', (3, 14, 13, 15.5)),
        'south': _bf('wood', (3, 14, 13, 15.5)),
        'east': _bf('wood', (3, 14, 13, 15.5)),
        'west': _bf('wood', (3, 14, 13, 15.5)),
    })
    north = _bbox((3, 1.5, 3), (13, 4, 4.5), {
        'up': _bf('wood', (3, 3, 13, 4.5)),
        'north': _bf('wood', (3, 11.5, 13, 14)),
        'south': _bf('wood', (3, 11.5, 13, 14)),
        'east': _bf('wood', (3, 11.5, 4.5, 14)),
        'west': _bf('wood', (3, 11.5, 4.5, 14)),
    })
    south = _bbox((3, 1.5, 11.5), (13, 4, 13), {
        'up': _bf('wood', (3, 11.5, 13, 13)),
        'north': _bf('wood', (3, 11.5, 13, 14)),
        'south': _bf('wood', (3, 11.5, 13, 14)),
        'east': _bf('wood', (11.5, 11.5, 13, 14)),
        'west': _bf('wood', (11.5, 11.5, 13, 14)),
    })
    west = _bbox((3, 1.5, 4.5), (4.5, 4, 11.5), {
        'up': _bf('wood', (3, 4.5, 4.5, 11.5)),
        'east': _bf('wood', (4.5, 11.5, 11.5, 14)),
        'west': _bf('wood', (4.5, 11.5, 11.5, 14)),
    })
    east = _bbox((11.5, 1.5, 4.5), (13, 4, 11.5), {
        'up': _bf('wood', (11.5, 4.5, 13, 11.5)),
        'east': _bf('wood', (4.5, 11.5, 11.5, 14)),
        'west': _bf('wood', (4.5, 11.5, 11.5, 14)),
    })
    return [floor, north, south, west, east]


def _sugar_box(lo, hi):
    """Granulated sugar mound/crumb. No down face when embedded into bowl floor at y=1.35."""
    dx = min(15.0, hi[0] - lo[0])
    dy = min(15.0, hi[1] - lo[1])
    dz = min(15.0, hi[2] - lo[2])
    faces = {
        'up': _bf('sugar', (1, 1, 1 + dx, 1 + dz)),
        'north': _bf('sugar', (1, 1, 1 + dx, 1 + dy)),
        'south': _bf('sugar', (1, 1, 1 + dx, 1 + dy)),
        'east': _bf('sugar', (1, 1, 1 + dz, 1 + dy)),
        'west': _bf('sugar', (1, 1, 1 + dz, 1 + dy)),
    }
    if lo[1] > 1.5:
        faces['down'] = _bf('sugar', (1, 1, 1 + dx, 1 + dz))
    return _bbox(lo, hi, faces)


def _sweet_box(lo, hi, quad):
    """Bright pastel/amber candy mapped strictly inside its 8x8 quadrant (inset by 1 texel)."""
    u0, v0 = quad[0] * 8 + 1, quad[1] * 8 + 1
    u1, v1 = u0 + 6, v0 + 6
    return _bbox(lo, hi, _all_faces('sweets', (u0, v0, u1, v1)))


def _trap_frame_elements():
    """Shared heavy iron anchor stake (west) & trigger post (east), strictly inside x/z in [1.5, 14.5]."""
    IRON_Q, BRASS_Q = (0, 0), (1, 0)
    return [
        # Heavy wrought-iron anchor stake + base flange + tray bracket (west flank)
        _snare_box((1.54, 0.0, 6.80), (2.94, 1.05, 9.20), IRON_Q, grounded=True),
        _snare_box((1.64, 0.0, 7.12), (2.86, 5.45, 8.88), IRON_Q, grounded=True),
        _snare_box((2.72, 2.75, 7.36), (3.48, 3.60, 8.64), IRON_Q),
        # Bow socket brass collar atop west stake
        _snare_box((1.76, 5.15, 7.34), (2.80, 5.85, 8.66), BRASS_Q),
        # East iron trigger post + base flange + tray bracket + brass latch housing
        _snare_box((13.06, 0.0, 7.06), (14.36, 0.90, 8.94), IRON_Q, grounded=True),
        _snare_box((13.16, 0.0, 7.32), (14.24, 4.30, 8.68), IRON_Q, grounded=True),
        _snare_box((12.52, 2.75, 7.50), (13.30, 3.55, 8.50), IRON_Q),
        _snare_box((13.02, 4.10, 7.40), (14.28, 4.95, 8.60), BRASS_Q),
    ]


def _trap_armed_elements():
    """Tensioned arched spring-bow arm (y=0..11), brass hair-trigger catch, & open coiled hemp snare loop."""
    IRON_Q, BRASS_Q, ROPE_V, ROPE_H = (0, 0), (1, 0), (0, 1), (1, 1)
    return [
        # Tensioned arched bent-wood spring-bow arm curving over the dish (peak y=10.90)
        _wood_box((1.90, 5.60, 7.50), (2.72, 7.75, 8.50)),
        _wood_box((2.35, 7.35, 7.56), (3.75, 9.25, 8.44)),
        _wood_box((3.35, 8.80, 7.50), (5.30, 10.30, 8.50)),
        _wood_box((4.90, 9.85, 7.56), (7.30, 10.90, 8.44)),
        _wood_box((6.85, 9.55, 7.50), (8.65, 10.55, 8.50)),
        # Wrought-iron bow tip ferrule
        _snare_box((8.15, 9.40, 7.42), (8.95, 10.40, 8.58), IRON_Q),
        # Brass hair-trigger catch lever & trip-pin extending over east rim
        _snare_box((11.15, 4.68, 7.72), (13.18, 5.14, 8.28), BRASS_Q),
        _snare_box((11.46, 3.95, 7.82), (11.86, 4.82, 8.18), BRASS_Q),
        # Taut hemp tension line from bow tip down to east brass trigger catch (sleek stepped cord)
        _snare_box((8.56, 8.65, 7.80), (9.00, 9.64, 8.20), ROPE_V),
        _snare_box((8.82, 7.85, 7.76), (9.52, 8.75, 8.24), ROPE_V),
        _snare_box((9.34, 7.05, 7.80), (10.14, 7.95, 8.20), ROPE_V),
        _snare_box((9.96, 6.15, 7.76), (10.86, 7.15, 8.24), ROPE_V),
        _snare_box((10.68, 5.04, 7.80), (11.78, 6.25, 8.20), ROPE_V),
        # Open coiled hemp snare loop resting cleanly around the tray rim (y=4.06..4.62)
        _snare_box((4.00, 4.06, 3.55), (12.00, 4.50, 4.15), ROPE_H),
        _snare_box((4.00, 4.06, 11.85), (12.00, 4.50, 12.45), ROPE_H),
        _snare_box((3.55, 4.14, 3.80), (4.18, 4.58, 12.20), ROPE_H),
        _snare_box((11.82, 4.14, 3.80), (12.45, 4.58, 12.20), ROPE_H),
        # Extra coiled loop wrap + east snare knot linked to trigger
        _snare_box((4.35, 4.22, 3.85), (8.20, 4.60, 4.35), ROPE_H),
        _snare_box((11.60, 4.22, 7.35), (12.55, 4.62, 8.65), ROPE_H),
    ]


def _trap_sprung_elements():
    """Snapped-upright spring-arm (y=0..22), taut vertical hoist rope, & cinched hemp sling cradle at y=12..18."""
    IRON_Q, BRASS_Q, ROPE_V, ROPE_H = (0, 0), (1, 0), (0, 1), (1, 1)
    return [
        # Tripped brass hair-trigger lever hanging open on east post
        _snare_box((12.60, 3.60, 7.72), (13.25, 4.40, 8.28), BRASS_Q),
        # Upright snapped spring-pole rising straight to y=22 + top overhang to center above tray
        _wood_box((1.88, 5.55, 7.50), (2.76, 14.50, 8.50)),
        _wood_box((1.94, 14.20, 7.56), (2.82, 21.40, 8.44)),
        _snare_box((1.80, 20.65, 7.42), (2.96, 21.65, 8.58), IRON_Q),
        _wood_box((2.55, 21.15, 7.62), (5.90, 21.85, 8.38)),
        _wood_box((5.50, 21.28, 7.56), (8.45, 22.00, 8.44)),
        _snare_box((7.55, 20.65, 7.46), (8.55, 21.45, 8.54), IRON_Q),
        # Taut vertical hoist rope dropping straight from top eye to sling swivel
        _snare_box((7.74, 17.85, 7.74), (8.26, 20.80, 8.26), ROPE_V),
        # Cinched hemp sling cradle suspended high at y=12..18 above the tray
        _snare_box((7.55, 17.45, 7.55), (8.45, 18.00, 8.45), BRASS_Q),  # swivel ring (top y=18)
        _snare_box((7.35, 16.85, 7.35), (8.65, 17.55, 8.65), ROPE_H),   # cinch knot
        # Upper flared suspension straps (slim two-step diagonal hemp cords)
        _snare_box((7.68, 16.05, 6.70), (8.32, 16.95, 7.55), ROPE_V),
        _snare_box((7.62, 15.15, 5.85), (8.38, 16.15, 6.85), ROPE_V),
        _snare_box((7.68, 16.05, 8.45), (8.32, 16.95, 9.30), ROPE_V),
        _snare_box((7.62, 15.15, 9.15), (8.38, 16.15, 10.15), ROPE_V),
        _snare_box((6.70, 16.12, 7.68), (7.55, 17.02, 8.32), ROPE_V),
        _snare_box((5.85, 15.22, 7.62), (6.85, 16.22, 8.38), ROPE_V),
        _snare_box((8.45, 16.12, 7.68), (9.30, 17.02, 8.32), ROPE_V),
        _snare_box((9.15, 15.22, 7.62), (10.15, 16.22, 8.38), ROPE_V),
        # Vertical cradle side straps
        _snare_box((7.50, 12.45, 5.55), (8.50, 15.35, 6.35), ROPE_V),
        _snare_box((7.50, 12.45, 9.65), (8.50, 15.35, 10.45), ROPE_V),
        _snare_box((5.55, 12.52, 7.56), (6.35, 15.42, 8.44), ROPE_V),
        _snare_box((9.65, 12.52, 7.56), (10.45, 15.42, 8.44), ROPE_V),
        # Cinched horizontal belly-hoop wrapping around the outside of the side straps
        _snare_box((5.25, 13.55, 5.25), (10.75, 14.10, 5.85), ROPE_H),
        _snare_box((5.25, 13.55, 10.15), (10.75, 14.10, 10.75), ROPE_H),
        _snare_box((5.32, 13.62, 5.75), (5.92, 14.17, 10.25), ROPE_H),
        _snare_box((10.08, 13.62, 5.75), (10.68, 14.17, 10.25), ROPE_H),
        # Cradle bottom seat cross-straps (bottom y=12)
        _snare_box((7.42, 12.00, 5.75), (8.58, 12.55, 10.25), ROPE_H),
        _snare_box((5.75, 12.06, 7.42), (10.25, 12.62, 8.58), ROPE_H),
    ]


def _sweet_lure_block_model(bites, sprung=False):
    elements = _bowl_elements()
    if bites == 0:
        # Brimming mound of sugar + 4 bright sweet candies on top (y=3..6.5)
        elements += [
            _sugar_box((4.35, 1.35, 4.35), (11.65, 3.80, 11.65)),
            _sugar_box((5.15, 3.65, 5.15), (10.85, 5.15, 10.85)),
            _sugar_box((6.25, 4.85, 6.25), (9.75, 5.85, 9.75)),
            _sweet_box((5.35, 5.00, 5.45), (7.00, 6.15, 7.10), (0, 0)),   # Pink (NW)
            _sweet_box((7.55, 5.65, 6.45), (9.20, 6.50, 8.10), (1, 0)),   # Amber (Peak/NE)
            _sweet_box((5.55, 4.70, 8.60), (7.20, 6.05, 10.25), (0, 1)),  # Mint (SW)
            _sweet_box((8.65, 4.75, 8.50), (10.30, 6.10, 10.15), (1, 1)), # Lemon (SE)
        ]
    elif bites == 1:
        # Partially eaten sugar + 2 sweets
        elements += [
            _sugar_box((4.35, 1.35, 4.35), (11.65, 3.10, 11.65)),
            _sugar_box((6.55, 2.95, 4.65), (11.40, 4.45, 9.55)),
            _sweet_box((7.15, 4.30, 5.15), (8.80, 5.40, 6.80), (0, 0)),   # Pink
            _sweet_box((9.15, 4.30, 7.10), (10.80, 5.50, 8.75), (1, 0)),  # Amber
        ]
    elif bites == 2:
        # Low sugar crumbs + 1 sweet
        elements += [
            _sugar_box((6.25, 1.35, 4.70), (11.35, 2.35, 10.45)),
            _sugar_box((4.80, 1.35, 8.60), (6.00, 2.05, 10.40)),
            _sweet_box((8.20, 2.20, 6.80), (9.85, 3.30, 8.45), (1, 0)),   # Amber
        ]
    else:
        # Nearly empty bowl with sparse sugar crumbs inside (y=1.5..2.0)
        elements += [
            _sugar_box((5.20, 1.35, 5.40), (6.70, 1.95, 6.80)),
            _sugar_box((8.80, 1.35, 5.10), (10.40, 2.00, 6.50)),
            _sugar_box((7.10, 1.35, 8.20), (8.70, 1.90, 9.70)),
            _sugar_box((5.00, 1.35, 9.30), (6.30, 1.85, 10.60)),
        ]

    elements += _trap_frame_elements()
    elements += _trap_sprung_elements() if sprung else _trap_armed_elements()

    return {
        'parent': 'minecraft:block/block',
        'textures': {
            'particle': 'mcyukkuri:block/sweet_lure_box_wood',
            'wood': 'mcyukkuri:block/sweet_lure_box_wood',
            'sugar': 'mcyukkuri:block/sweet_lure_box_sugar',
            'sweets': 'mcyukkuri:block/sweet_lure_box_sweets',
            'snare': 'mcyukkuri:block/sweet_lure_box_snare',
        },
        'elements': elements,
    }


# ---- Mesh & Sprite Verification -------------------------------------------------------------------------------------
FACE_AXIS = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}


def check_block_model_mesh(name, model):
    """Fail on y=0 down faces, exterior neighbour-block faces, or coplanar overlapping faces."""
    elements = model['elements']
    errors = []
    faces = []
    for i, e in enumerate(elements):
        lo, hi = e['from'], e['to']
        for fname in e['faces']:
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

    # 5. sweet_lure_box (sprite + 8 trap block models + loot table)
    lure_sprite = _draw_sweet_lure_box_sprite()
    check_sprite_image('sweet_lure_box', lure_sprite)
    add_png('textures/item/sweet_lure_box.png', 'sweet_lure_box.png', lure_sprite)
    files[ASSETS / 'models/item/sweet_lure_box.json'] = _json_bytes(_item_generated('sweet_lure_box'))

    add_png('textures/block/sweet_lure_box_wood.png', 'sweet_lure_box_wood.png', _block_wood_tex())
    add_png('textures/block/sweet_lure_box_sugar.png', 'sweet_lure_box_sugar.png', _block_sugar_tex())
    add_png('textures/block/sweet_lure_box_sweets.png', 'sweet_lure_box_sweets.png', _block_sweets_tex())
    add_png('textures/block/sweet_lure_box_snare.png', 'sweet_lure_box_snare.png', _block_snare_tex())

    variants = {}
    for bites in range(4):
        for sprung in (False, True):
            bname = f'sweet_lure_box_sprung_bites{bites}' if sprung else f'sweet_lure_box_bites{bites}'
            bmodel = _sweet_lure_block_model(bites, sprung=sprung)
            check_block_model_mesh(bname, bmodel)
            for idx, e in enumerate(bmodel['elements']):
                for ax in (0, 2):
                    if e['from'][ax] < 1.5 - 1e-4 or e['to'][ax] > 14.5 + 1e-4:
                        raise ValueError(f'{bname} #{idx}: x/z out of [1.5, 14.5]: {e["from"]}..{e["to"]}')
            files[ASSETS / f'models/block/{bname}.json'] = _json_bytes(bmodel)
            sprung_str = 'true' if sprung else 'false'
            variants[f'bites={bites},sprung={sprung_str}'] = {'model': f'mcyukkuri:block/{bname}'}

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
