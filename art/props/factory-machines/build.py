"""Self-contained exporter for the 8 unique factory effect blocks (`brood_restraint`, `stasis_chiller`, `press_vat`, `dry_brush_cleaner`, `auto_shaver`, `trauma_chamber`, `loading_arm`, `loading_arm_rail`) and the entity-drawn `loading_arm_trolley` / `arm_claw_open` / `arm_claw_closed` models.

Run from repository root:
    <py> art/props/factory-machines/build.py [--check]

Exports:
- Snapshot textures (+ `stasis_chiller_mist.png.mcmeta`) to `art/props/factory-machines/textures/`
- Runtime textures, `.mcmeta`, block models (including `press_vat_item`), item models, and blockstates
  to `src/main/resources/assets/mcyukkuri/`
- Empty survival loot tables (`{"type": "minecraft:block", "pools": []}`) to
  `src/main/resources/data/mcyukkuri/loot_table/blocks/`
- Source & output SHA-256 fingerprints to `art/props/factory-machines/manifest.json`

`factory_conveyor` is intentionally excluded (vanilla rails/minecarts handle transport).
Exposes `export()` and `check_meshes()` for `scripts/export_factory_art.py`.
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import sys
import zlib
from itertools import combinations
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SNAPSHOT_TEXTURES = HERE / 'textures'
MANIFEST_PATH = HERE / 'manifest.json'
RUNTIME_ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
RUNTIME_DATA = ROOT / 'src/main/resources/data/mcyukkuri'

TEXT_SUFFIXES = {'.json', '.mcmeta', '.py'}

sys.path.insert(0, str(ROOT / 'scripts'))
from asset_export_checks import check_output, fingerprints, preserve_equivalent_png, provenance  # noqa: E402
from runtime_model_fingerprint import matches_model_fingerprint  # noqa: E402

BLOCK_IDS = (
    'brood_restraint',
    'stasis_chiller',
    'press_vat',
    'dry_brush_cleaner',
    'auto_shaver',
    'trauma_chamber',
    'loading_arm',
    'loading_arm_rail',
)
EXPECTED_BLOCK_MODELS = (
    'brood_restraint',
    'brood_restraint_occupied',
    'stasis_chiller',
    'stasis_chiller_active',
    *(f'press_vat_{part}_stage{stage}' for part in ('nw', 'ne', 'sw', 'se') for stage in (0, 1, 2)),
    'press_vat_item',
    'dry_brush_cleaner',
    'dry_brush_cleaner_active',
    'auto_shaver',
    'auto_shaver_active',
    *(f'trauma_chamber_stage{stage}' for stage in (0, 1, 2)),
    'loading_arm',
    'loading_arm_working',
    'loading_arm_rail',
    'loading_arm_rail_end',
    'loading_arm_rail_corner',
    'loading_arm_rail_tee',
    'loading_arm_rail_cross',
    'loading_arm_rail_turntable',
    'loading_arm_trolley',
    'arm_claw_open',
    'arm_claw_closed',
)

HEADINGS = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
SIDE_FACES = ('north', 'south', 'east', 'west')
ALL_FACES = ('north', 'south', 'east', 'west', 'up', 'down')
FACE_AXIS = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
FACE_SIGN = {'west': -1, 'east': 1, 'down': -1, 'up': 1, 'north': -1, 'south': 1}

# ---- Hue-shifted pre-modern color ramps (dark -> light) matching icons.py & supplies.py ------------------------------
IRON = ['#3a3f4b', '#5f6878', '#8b95a5', '#b8c1cd', '#e6ecf2']
DRUM = ['#1f222b', '#30343f', '#444a58', '#5d6475', '#848ca0']
WOOD = ['#3f2913', '#664423', '#8c6232', '#b3854a', '#d3a96c']
PLANK = ['#4d3720', '#7d5c36', '#ad8650', '#caa56c', '#e3c68f']
BRASS = ['#6a4710', '#a3781f', '#d4ac3a', '#f5dd7a']
STRAP = ['#4a1a10', '#7c3020', '#a54a2e', '#c86c45']
LEATHER = ['#2e170c', '#4f2b18', '#714126', '#93603a']
GLASS = ['#557fae', '#8bb0d4', '#b4cfe9', '#dbeaf7']
JUICE = ['#a5400f', '#d0601a', '#f2861f', '#ffaa36', '#ffd36a']
CORK = ['#7f3a1d', '#a65231', '#cf7752', '#e5a07c']
RIM = '#cdb2a6'

# Complementary pre-modern machine ramps using the same hue-shift discipline
STONE = ['#2b2e35', '#424752', '#5d6370', '#7b8291']
COPPER = ['#5c2817', '#8c4427', '#b8653c', '#de8d60']
MIST = ['#7c9794', '#a6bebb', '#cfdedc', '#edf4f3']
WARM_GLOW = ['#a85814', '#d98a26', '#f7be4a', '#fff0a8']
RAMUNE = ['#2e6e68', '#4f9c92', '#7ac8bc', '#ade5db']
PULP = ['#3d1712', '#69271b', '#943c24', '#bd5e34']
DIAL = '#ede6cf'


def rgba(hex_color: str, alpha: int = 255) -> tuple[int, int, int, int]:
    h = hex_color.lstrip('#')
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), alpha)


def ramp(hexes: list[str] | tuple[str, ...]) -> list[tuple[int, int, int, int]]:
    return [rgba(h) for h in hexes]


def noise(x: int, y: int, salt: str = '') -> float:
    return zlib.crc32(f'{salt}:{x}:{y}'.encode()) / 0xFFFFFFFF


def new_tex(w: int = 16, h: int = 16, fill: str | None = None) -> Image.Image:
    bg = rgba(fill) if fill else (0, 0, 0, 0)
    return Image.new('RGBA', (w, h), bg)


def paint_grid(fn, w: int = 16, h: int = 16) -> Image.Image:
    im = new_tex(w, h)
    px = im.load()
    for y in range(h):
        for x in range(w):
            px[x, y] = fn(x, y)
    return im


def face(tex: str, uv: list[float] | tuple[float, ...], rot: int = 0) -> dict:
    out = {'texture': '#' + tex, 'uv': [round(float(v), 4) for v in uv]}
    if rot:
        out['rotation'] = rot
    return out


def box(a: list[float] | tuple[float, ...], b: list[float] | tuple[float, ...],
        faces: dict[str, dict], shade: bool = True) -> dict:
    el = {
        'from': [round(float(v), 4) for v in a],
        'to': [round(float(v), 4) for v in b],
        'faces': faces,
    }
    if not shade:
        el['shade'] = False
    return el


def sides_uv(tex: str, uv: list[float], which: tuple[str, ...] = SIDE_FACES) -> dict[str, dict]:
    return {f: face(tex, uv) for f in which}


# ====================================================================================================
# 1. mcyukkuri:brood_restraint
# ====================================================================================================

def brood_restraint_textures() -> dict[str, Image.Image]:
    """Oak-and-iron stand, contoured plank cradle, and padded leather bolsters."""
    W = ramp(WOOD)
    P = ramp(PLANK)
    I = ramp(IRON)
    B = ramp(BRASS)
    S = ramp(STRAP)
    L = ramp(LEATHER)

    # Wood & wrought-iron atlas (16x16)
    wood_iron = new_tex(16, 16)
    wp = wood_iron.load()
    for y in range(16):
        for x in range(16):
            if y <= 5:
                if x <= 1 or x >= 14 or y == 5:
                    wp[x, y] = B[2] if (x in (1, 14) and y in (1, 4)) else (I[0] if y == 5 else I[1])
                elif y == 0:
                    wp[x, y] = W[3] if x % 4 != 3 else W[2]
                else:
                    wp[x, y] = W[0] if (x % 4 == 3 or noise(x, y, 'br_stand') < 0.12) else (W[2] if y == 2 else W[1])
            elif y <= 11:
                if x % 3 == 2:
                    wp[x, y] = P[0]
                elif y == 6:
                    wp[x, y] = P[3]
                elif y == 11:
                    wp[x, y] = P[1]
                else:
                    wp[x, y] = P[2] if noise(x, y, 'br_slat') > 0.35 else P[1]
            else:
                if x < 8:
                    if x in (0, 7):
                        wp[x, y] = I[0]
                    elif x in (1, 2):
                        wp[x, y] = I[3] if y % 2 == 0 else I[2]
                    else:
                        wp[x, y] = I[1] if y < 14 else I[0]
                else:
                    if y in (12, 15):
                        wp[x, y] = B[0]
                    elif y == 13:
                        wp[x, y] = B[3] if x % 3 != 0 else B[2]
                    else:
                        wp[x, y] = B[2] if x % 2 == 0 else B[1]

    # Leather bolsters, straps, and seat cushion (16x16)
    leather = new_tex(16, 16)
    lp = leather.load()
    for y in range(16):
        for x in range(16):
            if y <= 7:
                if x in (0, 15) or y in (0, 7):
                    lp[x, y] = S[0]
                elif x in (4, 11) and y in (2, 5):
                    lp[x, y] = B[2]
                elif y <= 2:
                    lp[x, y] = S[3] if noise(x, y, 'bolster') > 0.4 else S[2]
                else:
                    lp[x, y] = S[2] if noise(x, y, 'bolster2') > 0.5 else S[1]
            elif y <= 11:
                if x >= 12:
                    lp[x, y] = B[0] if (x in (12, 15) or y in (8, 11)) else (B[3] if y == 9 else B[2])
                elif y in (8, 11):
                    lp[x, y] = S[0]
                elif y == 9 and x in (3, 6, 9):
                    lp[x, y] = S[0]
                else:
                    lp[x, y] = S[2] if y == 9 else S[1]
            else:
                if x in (0, 15) or y in (12, 15):
                    lp[x, y] = L[0]
                elif (x in (4, 11)) and y == 13:
                    lp[x, y] = L[0]
                else:
                    lp[x, y] = L[2] if noise(x, y, 'seat') > 0.45 else L[1]

    return {
        'brood_restraint_wood_iron': wood_iron,
        'brood_restraint_leather': leather,
    }


def brood_restraint_model(occupied: bool) -> dict:
    """Wide-cradle 1-block brood restraint facing north (-z) with symmetrical full-width backrest."""
    els = []

    # 4 corner legs (y=0..3.0, NO down face at y=0, NO up face under platform)
    for lx in (0.5, 13.5):
        for lz in (0.5, 13.5):
            els.append(box(
                [lx, 0.0, lz], [lx + 2.0, 3.0, lz + 2.0],
                sides_uv('wood_iron', [0.0, 12.0, 4.0, 16.0]),
            ))

    # Lower iron stretcher bars (y=1.0..1.8, inset 0.05 from legs)
    for sx in (1.1, 14.1):
        els.append(box(
            [sx, 1.0, 2.55], [sx + 0.8, 1.8, 13.45],
            {**sides_uv('wood_iron', [0.0, 12.0, 7.0, 15.0], ('east', 'west')),
             'up': face('wood_iron', [1.0, 12.0, 6.0, 13.0]),
             'down': face('wood_iron', [1.0, 14.0, 6.0, 15.0])},
        ))
    els.append(box(
        [2.55, 1.0, 14.1], [13.45, 1.8, 14.9],
        {**sides_uv('wood_iron', [0.0, 12.0, 7.0, 15.0], ('north', 'south')),
         'up': face('wood_iron', [1.0, 12.0, 6.0, 13.0]),
         'down': face('wood_iron', [1.0, 14.0, 6.0, 15.0])},
    ))

    # Oak-and-iron base platform under-deck (y=3.0..3.5) + perimeter rims (y=3.5..4.0)
    els.append(box(
        [0.1, 3.0, 0.1], [15.9, 3.5, 15.9],
        {
            **sides_uv('wood_iron', [0.0, 0.0, 16.0, 3.0]),
            'up': face('wood_iron', [2.0, 1.0, 14.0, 4.5]),
            'down': face('wood_iron', [2.0, 1.0, 14.0, 4.5]),
        },
    ))
    # Front and back platform rims (y=3.5..4.0, omit down at y=3.5)
    els.append(box(
        [0.1, 3.5, 0.1], [15.9, 4.0, 1.35],
        {**sides_uv('wood_iron', [0.0, 2.5, 16.0, 5.0]), 'up': face('wood_iron', [2.0, 1.0, 14.0, 4.5])},
    ))
    els.append(box(
        [0.1, 3.5, 13.55], [15.9, 4.0, 15.9],
        {**sides_uv('wood_iron', [0.0, 2.5, 16.0, 5.0]), 'up': face('wood_iron', [2.0, 1.0, 14.0, 4.5])},
    ))
    # Left and right platform rims under side walls (y=3.5..4.0, omit down & up)
    for rx0, rx1 in ((0.1, 1.25), (14.75, 15.9)):
        els.append(box(
            [rx0, 3.5, 1.4], [rx1, 4.0, 13.5],
            sides_uv('wood_iron', [0.0, 2.5, 16.0, 5.0]),
        ))

    # Seat cushion pad (cradle interior x=1.3..14.7, z=1.4..13.5, cushion top at y=4.0)
    els.append(box(
        [1.3, 3.55, 1.4], [14.7, 4.0, 13.5],
        {f: face('leather', [1.0, 12.0, 15.0, 15.5]) for f in ALL_FACES},
    ))

    # Thin contoured side walls (x=0.1..1.25 and 14.75..15.9, y=4.0..8.2, clear below hats/ribbons)
    for wx0, wx1 in ((0.1, 1.25), (14.75, 15.9)):
        els.append(box(
            [wx0, 4.0, 1.4], [wx1, 7.0, 13.5],
            {**sides_uv('wood_iron', [0.0, 6.0, 15.0, 11.5]), 'up': face('wood_iron', [0.0, 6.0, 15.0, 11.5])},
        ))
        els.append(box(
            [wx0, 7.0, 3.2], [wx1, 8.2, 13.5],
            {**sides_uv('wood_iron', [0.0, 6.0, 15.0, 9.0]), 'up': face('wood_iron', [0.0, 6.0, 15.0, 9.0])},
        ))

    # Thin inner leather cheek pads (y=4.1..7.8, inside 1.3..14.7 clearing adult 12.8px body)
    for cx0, cx1 in ((1.3, 1.6), (14.4, 14.7)):
        els.append(box(
            [cx0, 4.1, 3.2], [cx1, 7.8, 12.8],
            {f: face('leather', [1.0, 0.0, 15.0, 7.5]) for f in ALL_FACES},
        ))

    # Symmetrical full-width backrest (x=1.3..14.7, z=13.6..15.2, y=4.0..9.2)
    els.append(box(
        [1.3, 4.0, 14.0], [14.7, 9.2, 15.2],
        {**sides_uv('wood_iron', [0.0, 6.0, 15.0, 11.5]), 'up': face('wood_iron', [0.0, 6.0, 15.0, 11.5])},
    ))
    els.append(box(
        [1.6, 4.1, 13.6], [14.4, 8.8, 13.95],
        {f: face('leather', [1.0, 0.0, 15.0, 7.5]) for f in ALL_FACES},
    ))

    # Low front belly retaining strap (y=4.5..5.7, z=1.1..1.65) + side brass clamps when occupied=true
    if occupied:
        for bx0, bx1 in ((1.3, 1.9), (14.1, 14.7)):
            els.append(box(
                [bx0, 4.3, 1.1], [bx1, 5.9, 1.65],
                {f: face('leather', [12.0, 8.0, 16.0, 12.0]) for f in ALL_FACES},
            ))
        els.append(box(
            [1.95, 4.5, 1.1], [14.05, 5.7, 1.65],
            {f: face('leather', [0.0, 8.0, 12.0, 12.0]) for f in ALL_FACES},
        ))
        els.append(box(
            [7.0, 4.5, 0.95], [9.0, 5.7, 1.05],
            {f: face('leather', [12.0, 8.0, 16.0, 12.0]) for f in ALL_FACES},
        ))

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/brood_restraint_wood_iron',
            'wood_iron': 'mcyukkuri:block/brood_restraint_wood_iron',
            'leather': 'mcyukkuri:block/brood_restraint_leather',
        },
        'elements': els,
    }


# ====================================================================================================
# 2. mcyukkuri:stasis_chiller
# ====================================================================================================

def chiller_textures() -> dict[str, Image.Image]:
    """Riveted dark cast-iron housing, brushed steel deck, brass/copper piping, ramune tank, and vapor mist."""
    I = ramp(IRON)
    D = ramp(DRUM)
    B = ramp(BRASS)
    C = ramp(COPPER)
    R = ramp(RAMUNE)
    G = ramp(GLASS)
    M = ramp(MIST)
    W = ramp(WARM_GLOW)
    dial_c = rgba(DIAL)

    # Riveted dark cast-iron body plates (16x16)
    body = paint_grid(lambda x, y: (
        D[0] if (x in (0, 15) or y in (0, 15) or y == 7)
        else I[2] if (x in (2, 13) and y in (2, 5, 10, 13))
        else D[3] if (x == 1 or y == 1 or y == 8)
        else D[0] if (x == 14 or y == 14)
        else D[2] if noise(x, y, 'sc_iron') > 0.55
        else D[1]
    ))

    # Cast-iron vent louvres (idle vs warm amber-brass internal pilot glow when active)
    louvres = {}
    for active in (False, True):
        im = new_tex(16, 16)
        lp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15) or y in (0, 15):
                    lp[x, y] = D[0]
                elif x in (1, 14) or y in (1, 14):
                    lp[x, y] = I[1] if (x == 1 or y == 1) else D[2]
                elif y % 3 == 0:
                    lp[x, y] = W[1] if (active and 4 <= x <= 11 and y in (6, 9)) else I[2]
                elif y % 3 == 1:
                    if active and 3 <= x <= 12:
                        lp[x, y] = W[2] if (5 <= x <= 10 and 5 <= y <= 10) else W[0]
                    else:
                        lp[x, y] = D[0]
                else:
                    lp[x, y] = D[2]
        louvres[active] = im

    # Brushed steel processing deck (idle vs subtle damp vapor condensation when active)
    plates = {}
    for active in (False, True):
        im = new_tex(16, 16)
        pp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15) or y in (0, 15):
                    pp[x, y] = D[1]
                elif x in (1, 14) or y in (1, 14):
                    pp[x, y] = I[3] if (x == 1 or y == 1) else I[1]
                elif x in (4, 11) and 2 <= y <= 13:
                    pp[x, y] = M[1] if (active and y % 2 == 0) else D[2]
                else:
                    streak = noise(x // 2, y, 'brushed_steel')
                    if active and noise(x, y, 'damp_mist') > 0.68 and 3 <= x <= 12 and 3 <= y <= 12:
                        pp[x, y] = M[2] if streak > 0.5 else M[1]
                    else:
                        pp[x, y] = I[3] if streak > 0.72 else (I[2] if streak > 0.30 else I[1])
        plates[active] = im

    # Atlas (16x16): ramune tank [0..8, 0..16], dial gauge [8..16, 0..8],
    # copper pipe [8..12, 8..16], idle brass [12..16, 8..12], active warm-brass glow [12..16, 12..16]
    canister = new_tex(16, 16)
    cp = canister.load()
    for y in range(16):
        for x in range(16):
            if x < 8:
                if x in (0, 7):
                    cp[x, y] = R[0]
                elif y in (0, 1, 14, 15) or y in (6, 9):
                    cp[x, y] = B[0] if y in (0, 15) else (B[2] if x in (2, 3) else B[1])
                elif x in (2, 3) and 3 <= y <= 12:
                    cp[x, y] = G[2] if y < 6 else R[3]
                elif x == 1:
                    cp[x, y] = R[2]
                elif x in (4, 5):
                    cp[x, y] = R[2] if y % 2 == 0 else R[1]
                else:
                    cp[x, y] = R[0]
            elif y < 8:
                dx, dy = x - 11.5, y - 3.5
                dist2 = dx * dx + dy * dy
                if dist2 > 13.0:
                    cp[x, y] = B[0]
                elif dist2 > 7.5:
                    cp[x, y] = B[3] if (dx + dy < 0) else B[1]
                elif x == 11 and y in (2, 3):
                    cp[x, y] = D[0]
                elif x >= 12 and y == 2:
                    cp[x, y] = W[1]
                else:
                    cp[x, y] = dial_c
            elif x < 12:
                if x in (8, 11):
                    cp[x, y] = C[0]
                elif y in (8, 15):
                    cp[x, y] = B[1]
                elif x == 9:
                    cp[x, y] = C[3] if y % 3 != 0 else C[2]
                else:
                    cp[x, y] = C[2] if y % 2 == 0 else C[1]
            elif y < 12:
                if x in (12, 15) or y in (8, 11):
                    cp[x, y] = B[0]
                else:
                    cp[x, y] = B[3] if (x == 13 and y == 9) else B[2]
            else:
                if x in (12, 15) or y in (12, 15):
                    cp[x, y] = W[0]
                else:
                    cp[x, y] = W[3] if (x == 13 and y == 13) else W[2]

    # Subtle desaturated pale-white/teal atomizer vapor mist (8 animated frames)
    bayer = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0
    puffs = [(5, 3, 2.4), (10, 6, 2.2), (7, 10, 2.4), (11, 13, 2.0), (4, 14, 1.9), (8, 1, 1.8)]
    ys, xs = np.mgrid[0:16, 0:16]
    density = np.zeros((16, 16))
    for cx, cy, rad in puffs:
        dy = np.minimum(np.abs(ys - cy), 16 - np.abs(ys - cy))
        density += np.exp(-((xs - cx) ** 2 + dy ** 2) / (2.0 * rad * rad))
    density /= density.max()
    fade = 0.25 + 0.75 * (ys / 15.0) ** 1.2

    mist = Image.new('RGBA', (16, 16 * 8))
    for k in range(8):
        rolled = np.roll(density, 2 * k, axis=0) * fade
        frame = np.zeros((16, 16, 4), dtype='uint8')
        on = rolled > (0.40 + 0.44 * bayer[ys % 4, xs % 4])
        frame[on] = M[1]
        frame[on & (rolled > 0.58)] = M[2]
        frame[on & (rolled > 0.74)] = M[3]
        mist.paste(Image.fromarray(frame, 'RGBA'), (0, 16 * k))

    return {
        'stasis_chiller_body': body,
        'stasis_chiller_louvre': louvres[False],
        'stasis_chiller_louvre_active': louvres[True],
        'stasis_chiller_plate': plates[False],
        'stasis_chiller_plate_active': plates[True],
        'stasis_chiller_canister': canister,
        'stasis_chiller_mist': mist,
    }


def chiller_model(active: bool) -> dict:
    """Pre-modern industrial sedation-stasis chamber facing north (-z) with open gantry & atomizer hood."""
    els = []
    brass_uv = [12.0, 12.0, 16.0, 16.0] if active else [12.0, 8.0, 16.0, 12.0]

    # 4 corner cast-iron feet (y=0..2.0, NO down face at y=0)
    for fx in (0.5, 13.0):
        for fz in (0.5, 13.0):
            els.append(box(
                [fx, 0.0, fz], [fx + 2.5, 2.0, fz + 2.5],
                {**sides_uv('body', [0.0, 10.0, 6.0, 16.0]), 'up': face('body', [0.0, 0.0, 4.0, 4.0])},
            ))

    # Recessed underside discharge chute skirt walls (y=0..2.0, open 11x11 cavity above hopper, NO y=0 down)
    for sx0, sz0, sx1, sz1 in (
        (3.05, 0.8, 12.95, 2.5),
        (3.05, 13.5, 12.95, 15.2),
        (0.8, 3.05, 2.5, 12.95),
        (13.5, 3.05, 15.2, 12.95),
    ):
        els.append(box(
            [sx0, 0.0, sz0], [sx1, 2.0, sz1],
            {**sides_uv('body', [0.0, 10.0, 16.0, 16.0]), 'up': face('body', [0.0, 0.0, 16.0, 4.0])},
        ))

    # Riveted cast-iron lower housing core (y=2.05..5.75, down face forms underside chute ceiling)
    els.append(box(
        [0.7, 2.05, 0.7], [15.3, 5.75, 15.3],
        {
            **sides_uv('body', [0.0, 0.0, 16.0, 16.0]),
            'up': face('body', [0.5, 0.5, 15.5, 15.5]),
            'down': face('body', [0.5, 0.5, 15.5, 15.5]),
        },
    ))

    # Non-overlapping proud corner pilasters around lower housing (y=2.05..5.75)
    for pz in (0.3, 15.35):
        for px in (0.3, 13.2):
            face_n = 'north' if pz == 0.3 else 'south'
            els.append(box(
                [px, 2.05, pz], [px + 2.5, 5.75, pz + 0.35],
                {face_n: face('body', [0.0, 0.0, 3.0, 16.0]),
                 'west': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'east': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'up': face('body', [0.0, 0.0, 3.0, 1.0]),
                 'down': face('body', [0.0, 0.0, 3.0, 1.0])},
            ))
    for px in (0.3, 15.35):
        for pz in (0.7, 13.2):
            face_w = 'west' if px == 0.3 else 'east'
            els.append(box(
                [px, 2.05, pz], [px + 0.35, 5.75, pz + 2.1],
                {face_w: face('body', [0.0, 0.0, 3.0, 16.0]),
                 'north': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'south': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'up': face('body', [0.0, 0.0, 1.0, 3.0]),
                 'down': face('body', [0.0, 0.0, 1.0, 3.0])},
            ))

    # Cast-iron vent louvres on front (north) and left/right sides (y=2.4..5.4)
    els.append(box(
        [2.85, 2.4, 0.35], [13.15, 5.4, 0.65],
        {'north': face('louvre', [0.0, 0.0, 16.0, 16.0]),
         'west': face('louvre', [0.0, 0.0, 1.0, 16.0]),
         'east': face('louvre', [0.0, 0.0, 1.0, 16.0]),
         'up': face('louvre', [0.0, 0.0, 16.0, 1.0]),
         'down': face('louvre', [0.0, 15.0, 16.0, 16.0])},
    ))
    for lx0, lx1, fdir in ((0.35, 0.65, 'west'), (15.35, 15.65, 'east')):
        els.append(box(
            [lx0, 2.4, 2.85], [lx1, 5.4, 13.15],
            {fdir: face('louvre', [0.0, 0.0, 16.0, 16.0]),
             'north': face('louvre', [0.0, 0.0, 1.0, 16.0]),
             'south': face('louvre', [0.0, 0.0, 1.0, 16.0]),
             'up': face('louvre', [0.0, 0.0, 16.0, 1.0]),
             'down': face('louvre', [0.0, 15.0, 16.0, 16.0])},
        ))

    # Cast-iron deck surround & rear manifold shelf (y=5.8..6.5)
    for rx0, rx1 in ((0.2, 1.8), (14.2, 15.8)):
        els.append(box(
            [rx0, 5.8, 0.2], [rx1, 6.5, 15.8],
            {f: face('body', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
        ))
    els.append(box(
        [1.85, 5.8, 12.2], [14.15, 6.5, 15.8],
        {f: face('body', [0.0, 0.0, 13.0, 4.0]) for f in ALL_FACES},
    ))

    # Brushed steel processing deck (y=5.8..6.5, front intake open at -z)
    els.append(box(
        [1.85, 5.8, 0.2], [14.15, 6.5, 12.15],
        {
            'up': face('plate', [0.0, 0.0, 16.0, 16.0]),
            'down': face('body', [0.0, 0.0, 13.0, 10.0]),
            'north': face('plate', [0.0, 0.0, 16.0, 2.0]),
            'south': face('plate', [0.0, 0.0, 16.0, 2.0]),
            'east': face('plate', [0.0, 0.0, 16.0, 2.0]),
            'west': face('plate', [0.0, 0.0, 16.0, 2.0]),
        },
    ))

    # Low side guide curbs framing the open -z intake (y=6.55..7.0)
    for cx0, cx1 in ((1.4, 1.8), (14.2, 14.6)):
        els.append(box(
            [cx0, 6.55, 0.4], [cx1, 7.0, 11.8],
            {f: face('body', [0.0, 0.0, 16.0, 2.0]) for f in ALL_FACES},
        ))

    # Open-view overhead iron gantry arch & atomizer hood (y=6.55..15.8)
    for px0, px1 in ((0.3, 1.35), (14.65, 15.7)):
        els.append(box(
            [px0, 6.55, 5.3], [px1, 14.8, 7.5],
            {f: face('body', [0.0, 0.0, 4.0, 16.0]) for f in ALL_FACES},
        ))
    els.append(box(
        [0.3, 14.85, 5.3], [15.7, 15.8, 7.5],
        {f: face('body', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [3.6, 13.8, 3.8], [12.4, 14.8, 9.0],
        {f: face('body', [0.0, 0.0, 16.0, 8.0]) for f in ALL_FACES},
    ))

    # 4 brass downward atomizer mist nozzles under hood (y=13.0..13.75)
    for nx in (4.8, 10.4):
        for nz in (4.6, 7.4):
            els.append(box(
                [nx, 13.0, nz], [nx + 0.8, 13.75, nz + 0.8],
                {f: face('canister', brass_uv) for f in ALL_FACES},
                shade=not active,
            ))

    # Rear pressurized ramune-sedation cylinder (y=6.55..15.2)
    els.append(box(
        [9.6, 6.55, 12.5], [13.6, 14.4, 15.5],
        {
            **sides_uv('canister', [0.0, 0.0, 8.0, 16.0]),
            'up': face('canister', [12.0, 8.0, 16.0, 12.0]),
        },
    ))
    els.append(box(
        [10.4, 14.45, 13.1], [12.8, 15.2, 14.9],
        {f: face('canister', [12.0, 8.0, 16.0, 12.0]) for f in ('north', 'south', 'east', 'west', 'up')},
    ))

    # Rear brass dial gauge + top pilot indicator lamp
    els.append(box(
        [4.3, 6.55, 13.4], [5.3, 7.5, 14.4],
        {f: face('canister', [12.0, 8.0, 16.0, 12.0]) for f in SIDE_FACES},
    ))
    els.append(box(
        [3.1, 7.55, 13.1], [6.5, 11.0, 14.7],
        {
            'north': face('canister', [8.0, 0.0, 16.0, 8.0]),
            'south': face('canister', [8.0, 0.0, 16.0, 8.0]),
            'east': face('canister', [12.0, 8.0, 16.0, 12.0]),
            'west': face('canister', [12.0, 8.0, 16.0, 12.0]),
            'up': face('canister', [12.0, 8.0, 16.0, 12.0]),
            'down': face('canister', [12.0, 8.0, 16.0, 12.0]),
        },
    ))
    els.append(box(
        [4.3, 11.05, 13.5], [5.3, 11.55, 14.3],
        {f: face('canister', brass_uv) for f in ALL_FACES},
        shade=not active,
    ))

    # Copper manifold pipes feeding from tank/gauge up and forward into overhead atomizer hood
    els.append(box(
        [6.55, 8.9, 13.5], [9.55, 9.7, 14.3],
        {f: face('canister', [8.0, 8.0, 12.0, 16.0]) for f in ('north', 'south', 'up', 'down')},
    ))
    els.append(box(
        [7.6, 8.9, 12.6], [8.4, 9.7, 13.45],
        {f: face('canister', [8.0, 8.0, 12.0, 16.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [7.6, 9.75, 12.6], [8.4, 14.6, 13.4],
        {f: face('canister', [8.0, 8.0, 12.0, 16.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [7.6, 13.9, 9.05], [8.4, 14.6, 12.55],
        {f: face('canister', [8.0, 8.0, 12.0, 16.0]) for f in ALL_FACES},
    ))

    # Active state: subtle overhead atomizer vapor mist curtains under hood (y=7.2..12.95)
    if active:
        els.append(box(
            [8.0, 7.2, 4.2], [8.0, 12.95, 8.6],
            sides_uv('mist', [2.0, 2.0, 14.0, 16.0], ('east', 'west')),
            shade=False,
        ))
        els.append(box(
            [4.8, 7.25, 6.4], [11.2, 12.95, 6.4],
            sides_uv('mist', [2.0, 2.0, 14.0, 16.0], ('north', 'south')),
            shade=False,
        ))

    suffix = '_active' if active else ''
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/stasis_chiller_body',
            'body': 'mcyukkuri:block/stasis_chiller_body',
            'louvre': 'mcyukkuri:block/stasis_chiller_louvre' + suffix,
            'plate': 'mcyukkuri:block/stasis_chiller_plate' + suffix,
            'canister': 'mcyukkuri:block/stasis_chiller_canister',
            'mist': 'mcyukkuri:block/stasis_chiller_mist',
        },
        'elements': els,
    }


# ====================================================================================================
# 3. mcyukkuri:press_vat
# ====================================================================================================

def press_vat_textures() -> dict[str, Image.Image]:
    """Riveted dark iron floor & frame, clear framed glass pane, iron-shod timber platen, screw, and pulp."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    G = ramp(GLASS)
    W = ramp(WOOD)
    P = ramp(PULP)

    iron = paint_grid(lambda x, y: (
        B[2] if (x in (1, 14) and y in (1, 14)) or (x in (2, 13) and y in (4, 11))
        else I[0] if (x in (0, 15) or y in (0, 15))
        else D[2] if (x in (1, 14) or y in (1, 14) or x == 8 or y == 8)
        else I[1] if noise(x, y, 'vat_iron') > 0.65
        else D[1]
    ))

    glass = new_tex(16, 16)
    gp = glass.load()
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                gp[x, y] = I[1] if (x + y) % 2 else I[0]
            elif x in (1, 14) or y in (1, 14):
                gp[x, y] = G[1] if (x in (1, 14) and y in (1, 14)) else G[0]
            elif (x, y) in ((3, 4), (4, 3), (4, 4), (5, 3), (11, 12), (12, 11)):
                gp[x, y] = G[3]
            elif (x, y) in ((5, 4), (10, 12)):
                gp[x, y] = G[2]

    platen = paint_grid(lambda x, y: (
        I[0] if (x in (0, 15) or y in (0, 15))
        else B[2] if (x in (2, 13) and y in (2, 13))
        else I[2] if (x == 1 or y == 1 or x == 14 or y == 14)
        else W[0] if (x % 4 == 3 or noise(x, y, 'platen') < 0.1)
        else W[2] if y % 3 == 1
        else W[1]
    ))

    screw = paint_grid(lambda x, y: (
        I[0] if x in (0, 15)
        else I[3] if (x + y) % 3 == 0
        else I[1] if (x + y) % 3 == 1
        else D[2]
    ))

    pulp = paint_grid(lambda x, y: (
        P[3] if noise(x, y, 'pulp_hi') > 0.84
        else P[2] if noise(x, y, 'pulp_mid') > 0.48
        else P[0] if noise(x, y, 'pulp_lo') < 0.18
        else P[1]
    ))

    # Dark iron slotted drain grate with transparent cutout gaps between steel bars
    grate = new_tex(16, 16)
    grp = grate.load()
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                grp[x, y] = D[2] if (x + y) % 2 == 0 else I[0]
            elif y in (7, 8):
                grp[x, y] = I[1] if y == 7 else D[1]
            elif x in (3, 7, 11):
                grp[x, y] = I[2]
            elif x in (4, 8, 12):
                grp[x, y] = D[1]

    return {
        'press_vat_iron': iron,
        'press_vat_glass': glass,
        'press_vat_platen': platen,
        'press_vat_screw': screw,
        'press_vat_pulp': pulp,
        'press_vat_grate': grate,
    }


def _mirror_element(el: dict, flip_x: bool, flip_z: bool) -> dict:
    """Reflect a north-west quadrant element cleanly into ne / sw / se."""
    x0, y0, z0 = el['from']
    x1, y1, z1 = el['to']
    if flip_x:
        x0, x1 = 16.0 - x1, 16.0 - x0
    if flip_z:
        z0, z1 = 16.0 - z1, 16.0 - z0
    swap_x = {'west': 'east', 'east': 'west'}
    swap_z = {'north': 'south', 'south': 'north'}
    faces = {}
    for d, fdata in el['faces'].items():
        nd = swap_x.get(d, d) if flip_x else d
        nd = swap_z.get(nd, nd) if flip_z else nd
        faces[nd] = dict(fdata)
    return box([x0, y0, z0], [x1, y1, z1], faces, shade=el.get('shade', True))


def _transpose_element(el: dict) -> dict:
    """Reflect a quadrant element across the x=z diagonal."""
    x0, y0, z0 = el['from']
    x1, y1, z1 = el['to']
    swap_xz = {'north': 'west', 'west': 'north', 'south': 'east', 'east': 'south'}
    faces = {swap_xz.get(d, d): dict(fdata) for d, fdata in el['faces'].items()}
    return box([z0, y0, x0], [z1, y1, x1], faces, shade=el.get('shade', True))


def _solid_deck_grid(
    xs: list[float],
    zs: list[float],
    heights: list[list[float | None]],
    emit_outer: tuple[str, ...],
    y0: float = 0.0,
    omit_down_at: set[tuple[int, int]] | None = None,
    omit_up_at: set[tuple[int, int]] | None = None,
    tex: str = 'iron',
) -> list[dict]:
    """Emit non-overlapping solid deck boxes from a rectilinear height grid without interior seam faces."""
    out: list[dict] = []
    nx = len(xs) - 1
    nz = len(zs) - 1
    for iz in range(nz):
        for ix in range(nx):
            y1 = heights[iz][ix]
            if y1 is None:
                continue
            x0, x1 = xs[ix], xs[ix + 1]
            z0, z1 = zs[iz], zs[iz + 1]
            faces: dict[str, dict] = {}
            if omit_up_at is None or (ix, iz) not in omit_up_at:
                faces['up'] = face(tex, [x0, z0, x1, z1])
            if y0 > 0.0 and (omit_down_at is None or (ix, iz) not in omit_down_at):
                faces['down'] = face(tex, [x0, z0, x1, z1])

            if (ix == 0 and 'west' in emit_outer) or (
                ix > 0 and (heights[iz][ix - 1] is None or y1 > heights[iz][ix - 1])
            ):
                faces['west'] = face(tex, [z0, 16.0 - y1, z1, 16.0 - y0])
            if (ix == nx - 1 and 'east' in emit_outer) or (
                ix < nx - 1 and (heights[iz][ix + 1] is None or y1 > heights[iz][ix + 1])
            ):
                faces['east'] = face(tex, [z0, 16.0 - y1, z1, 16.0 - y0])
            if (iz == 0 and 'north' in emit_outer) or (
                iz > 0 and (heights[iz - 1][ix] is None or y1 > heights[iz - 1][ix])
            ):
                faces['north'] = face(tex, [x0, 16.0 - y1, x1, 16.0 - y0])
            if (iz == nz - 1 and 'south' in emit_outer) or (
                iz < nz - 1 and (heights[iz + 1][ix] is None or y1 > heights[iz + 1][ix])
            ):
                faces['south'] = face(tex, [x0, 16.0 - y1, x1, 16.0 - y0])

            out.append(box([x0, y0, z0], [x1, y1, z1], faces))
    return out


def press_vat_model(part: str, stage: int) -> dict:
    """2x2 open-top iron-and-glass crushing vat quadrant (`nw`, `ne`, `sw`, `se`) at `stage` 0, 1, or 2."""
    flip_x = part in ('ne', 'se')
    flip_z = part in ('sw', 'se')

    # Upper frame, glass walls, guide rod, platen, and screw crossbeams are 4-way symmetrical from `nw`.
    upper_nw: list[dict] = []

    # Heavy iron corner post at exterior corner [0, 3, 0]..[2.5, 16, 2.5] (omit down at y=3)
    upper_nw.append(box(
        [0.0, 3.0, 0.0], [2.5, 16.0, 2.5],
        {
            'north': face('iron', [0.0, 0.0, 2.5, 13.0]),
            'south': face('iron', [0.0, 0.0, 2.5, 13.0]),
            'east': face('iron', [0.0, 0.0, 2.5, 13.0]),
            'west': face('iron', [0.0, 0.0, 2.5, 13.0]),
            'up': face('iron', [0.0, 0.0, 2.5, 2.5]),
        },
    ))

    # Top iron rim beams along north and west exterior edges (y=14..16, inset 0.05 from corner post)
    upper_nw.append(box(
        [2.55, 14.0, 0.0], [16.0, 16.0, 2.0],
        {
            'north': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'south': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'west': face('iron', [0.0, 0.0, 2.0, 2.0]),
            'up': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'down': face('iron', [2.55, 14.0, 16.0, 16.0]),
        },
    ))
    upper_nw.append(box(
        [0.0, 14.0, 2.55], [2.0, 16.0, 16.0],
        {
            'west': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'east': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'north': face('iron', [0.0, 0.0, 2.0, 2.0]),
            'up': face('iron', [0.0, 2.55, 2.0, 16.0]),
            'down': face('iron', [0.0, 2.55, 2.0, 16.0]),
        },
    ))

    # Clear framed glass outer walls (y=3.05..13.95, 0.05 clear of floor & rim, omit interior east/south seam)
    upper_nw.append(box(
        [2.55, 3.05, 0.5], [16.0, 13.95, 1.5],
        {
            'north': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'south': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'west': face('glass', [0.0, 1.0, 1.0, 15.0]),
            'up': face('glass', [1.0, 0.0, 15.0, 1.0]),
            'down': face('glass', [1.0, 15.0, 15.0, 16.0]),
        },
    ))
    upper_nw.append(box(
        [0.5, 3.05, 2.55], [1.5, 13.95, 16.0],
        {
            'west': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'east': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'north': face('glass', [0.0, 1.0, 1.0, 15.0]),
            'up': face('glass', [0.0, 1.0, 1.0, 15.0]),
            'down': face('glass', [15.0, 1.0, 16.0, 15.0]),
        },
    ))

    # Exterior corner vertical iron guide rod (y=16.05..24.0)
    upper_nw.append(box(
        [0.5, 16.05, 0.5], [2.0, 24.0, 2.0],
        {
            **sides_uv('screw', [0.0, 0.0, 4.0, 16.0]),
            'up': face('iron', [0.0, 0.0, 2.0, 2.0]),
        },
    ))

    # Platen height by stage: 0 -> y=21..24, 1 -> y=12..15, 2 -> y=4..7
    platen_y0 = {0: 21.0, 1: 12.0, 2: 4.0}[stage]
    platen_y1 = platen_y0 + 3.0

    # Heavy iron-shod timber press platen quadrant (omit interior east/south seam faces)
    upper_nw.append(box(
        [2.55, platen_y0, 2.55], [16.0, platen_y1, 16.0],
        {
            'north': face('platen', [2.55, 0.0, 16.0, 3.0]),
            'west': face('platen', [2.55, 0.0, 16.0, 3.0]),
            'up': face('platen', [2.55, 2.55, 16.0, 16.0]),
            'down': face('platen', [2.55, 2.55, 16.0, 16.0]),
        },
    ))

    if stage == 0:
        upper_nw.append(box(
            [2.05, 21.8, 1.0], [2.5, 23.2, 2.5],
            {f: face('iron', [0.0, 0.0, 2.0, 2.0]) for f in ('north', 'south', 'up', 'down')},
        ))
    else:
        upper_nw.append(box(
            [0.5, 22.5, 2.05], [2.0, 24.0, 16.0],
            {
                'north': face('iron', [0.0, 0.0, 1.5, 1.5]),
                'east': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'west': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'up': face('iron', [0.0, 2.0, 1.5, 16.0]),
                'down': face('iron', [0.0, 2.0, 1.5, 16.0]),
            },
        ))
        upper_nw.append(box(
            [2.05, 22.5, 14.5], [16.0, 24.0, 16.0],
            {
                'north': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'west': face('iron', [0.0, 0.0, 1.5, 1.5]),
                'up': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'down': face('iron', [2.0, 0.0, 16.0, 1.5]),
            },
        ))
        upper_nw.append(box(
            [14.5, platen_y1 + 0.05, 14.5], [16.0, 22.45, 16.0],
            {
                'north': face('screw', [0.0, 0.0, 4.0, 16.0]),
                'west': face('screw', [0.0, 0.0, 4.0, 16.0]),
            },
        ))

    els = [_mirror_element(e, flip_x, flip_z) for e in upper_nw] if (flip_x or flip_z) else list(upper_nw)

    # Bottom pan & stage=2 pulp:
    # - `nw`, `ne`, `se` have solid y=0..3.0 dark iron bases resting on 3 deepslate_bricks piers with stepped
    #   inner shoulders guiding pulp cleanly toward `sw`.
    # - ONLY `sw` has the perforated iron drain grate (y=1.6..3.0) + tapered underside funnel (y=0.0..1.6)
    #   centered on `sw` over a single minecraft:hopper, plus stage=2 draining drips.
    nw_xs = [0.0, 1.55, 2.55, 4.0, 12.0, 16.0]
    nw_zs = [0.0, 1.55, 2.55, 8.0, 16.0]
    nw_heights: list[list[float | None]] = [
        [3.0,  3.0,  3.0,  3.0,  3.0],
        [3.0,  3.0,  3.25, 3.25, 3.25],
        [3.0,  3.25, 3.25, 3.25, 3.25],
        [3.0,  3.25, 3.25, 3.0,  3.25],
    ]

    if part in ('nw', 'se'):
        deck_nw = _solid_deck_grid(nw_xs, nw_zs, nw_heights, emit_outer=('north', 'west', 'south'), y0=0.0)
        if stage == 2:
            # Clean pulp flowing down the y=3.0 channel toward `sw` + shoulder mounds (no drips)
            deck_nw.append(box(
                [4.05, 3.05, 8.05], [11.95, 3.70, 16.0],
                {
                    'north': face('pulp', [4.05, 0.0, 11.95, 1.0]),
                    'west': face('pulp', [8.05, 0.0, 16.0, 1.0]),
                    'east': face('pulp', [8.05, 0.0, 16.0, 1.0]),
                    'up': face('pulp', [4.05, 8.05, 11.95, 16.0]),
                },
            ))
            for px0, pz0, px1, pz1 in (
                (2.8, 2.6, 15.2, 7.6),
                (2.0, 8.4, 3.8, 14.8),
                (12.2, 8.4, 15.2, 15.2),
            ):
                deck_nw.append(box(
                    [px0, 3.30, pz0], [px1, 3.85, pz1],
                    {**sides_uv('pulp', [0.0, 0.0, 12.0, 1.0]), 'up': face('pulp', [px0, pz0, px1, pz1])},
                ))
        if part == 'nw':
            els.extend(deck_nw)
        else:
            els.extend(_mirror_element(_transpose_element(e), True, True) for e in deck_nw)

    elif part == 'ne':
        ne_xs = [0.0, 1.55, 2.55, 10.0, 16.0]
        ne_zs = [0.0, 1.55, 2.55, 10.0, 16.0]
        ne_heights: list[list[float | None]] = [
            [3.0, 3.0,  3.0,  3.0],
            [3.0, 3.0,  3.45, 3.25],
            [3.0, 3.45, 3.45, 3.25],
            [3.0, 3.25, 3.25, 3.25],
        ]
        deck_ne = _solid_deck_grid(ne_xs, ne_zs, ne_heights, emit_outer=('north', 'west'), y0=0.0)
        if stage == 2:
            deck_ne.append(box(
                [3.2, 3.50, 3.2], [9.5, 3.85, 9.5],
                {**sides_uv('pulp', [3.0, 0.0, 9.5, 1.0]), 'up': face('pulp', [3.2, 3.2, 9.5, 9.5])},
            ))
            for px0, pz0, px1, pz1 in (
                (10.3, 2.2, 15.2, 14.8),
                (2.2, 10.3, 9.8, 15.2),
            ):
                deck_ne.append(box(
                    [px0, 3.30, pz0], [px1, 3.80, pz1],
                    {**sides_uv('pulp', [0.0, 0.0, 12.0, 1.0]), 'up': face('pulp', [px0, pz0, px1, pz1])},
                ))
        els.extend(_mirror_element(e, True, False) for e in deck_ne)

    else:
        # `sw` quadrant: corner pier leg + surrounding y=1.6..3.0 floor apron + centered grate & tapered funnel
        els.append(box(
            [0.0, 0.0, 13.5], [2.5, 1.6, 16.0],
            {
                'west': face('iron', [13.5, 14.4, 16.0, 16.0]),
                'south': face('iron', [0.0, 14.4, 2.5, 16.0]),
                'north': face('iron', [0.0, 14.4, 2.5, 16.0]),
                'east': face('iron', [13.5, 14.4, 16.0, 16.0]),
            },
        ))
        sw_xs = [0.0, 2.5, 4.0, 12.0, 16.0]
        sw_zs = [0.0, 4.0, 12.0, 13.5, 16.0]
        sw_heights: list[list[float | None]] = [
            [3.0, 3.0, 3.0,  3.0],
            [3.0, 3.0, None, 3.0],
            [3.0, 3.0, 3.0,  3.0],
            [3.0, 3.0, 3.0,  3.0],
        ]
        els.extend(_solid_deck_grid(
            sw_xs, sw_zs, sw_heights,
            emit_outer=('west', 'south'),
            y0=1.6,
            omit_down_at={(0, 3)},
            omit_up_at={(0, 3)},
        ))

        # Perforated iron drain grate centered on `sw` (x=4..12, z=4..12, y=1.6..3.0)
        els.append(box(
            [4.0, 1.6, 4.0], [12.0, 3.0, 12.0],
            {
                'up': face('grate', [0.0, 0.0, 16.0, 16.0]),
                'down': face('grate', [0.0, 0.0, 16.0, 16.0]),
            },
        ))

        # Tapered underside funnel discharge spout (y=0.0..1.6, centered on `sw` over single hopper)
        for fx0, fz0, fx1, fz1, ffaces in (
            (4.0, 4.0, 12.0, 5.0, ('north', 'south', 'west', 'east', 'down')),
            (4.0, 11.0, 12.0, 12.0, ('north', 'south', 'west', 'east', 'down')),
            (4.0, 5.0, 5.0, 11.0, ('west', 'east', 'down')),
            (11.0, 5.0, 12.0, 11.0, ('west', 'east', 'down')),
        ):
            els.append(box(
                [fx0, 0.8, fz0], [fx1, 1.6, fz1],
                {d: face('iron', [0.0, 13.0, 8.0, 15.0]) for d in ffaces},
            ))
        for fx0, fz0, fx1, fz1, ffaces in (
            (5.0, 5.0, 11.0, 6.0, ('north', 'south', 'west', 'east', 'up')),
            (5.0, 10.0, 11.0, 11.0, ('north', 'south', 'west', 'east', 'up')),
            (5.0, 6.0, 6.0, 10.0, ('west', 'east', 'up')),
            (10.0, 6.0, 11.0, 10.0, ('west', 'east', 'up')),
        ):
            els.append(box(
                [fx0, 0.0, fz0], [fx1, 0.8, fz1],
                {d: face('iron', [2.0, 14.0, 8.0, 16.0]) for d in ffaces},
            ))

        if stage == 2:
            # Incoming pulp streams from `nw` and `se` pooling over the grate + drips into hopper
            els.append(box(
                [4.05, 3.05, 0.0], [11.95, 3.70, 4.05],
                {
                    'west': face('pulp', [0.0, 0.0, 4.05, 1.0]),
                    'east': face('pulp', [0.0, 0.0, 4.05, 1.0]),
                    'up': face('pulp', [4.05, 0.0, 11.95, 4.05]),
                },
            ))
            els.append(box(
                [11.95, 3.05, 4.05], [16.0, 3.70, 11.95],
                {
                    'north': face('pulp', [11.95, 0.0, 16.0, 1.0]),
                    'south': face('pulp', [11.95, 0.0, 16.0, 1.0]),
                    'up': face('pulp', [11.95, 4.05, 16.0, 11.95]),
                },
            ))
            els.append(box(
                [4.05, 3.05, 4.05], [11.95, 3.70, 11.95],
                {
                    'west': face('pulp', [4.05, 0.0, 11.95, 1.0]),
                    'south': face('pulp', [4.05, 0.0, 11.95, 1.0]),
                    'up': face('pulp', [4.05, 4.05, 11.95, 11.95]),
                    'down': face('pulp', [4.05, 4.05, 11.95, 11.95]),
                },
            ))
            els.append(box(
                [1.8, 3.05, 10.5], [3.7, 3.55, 13.4],
                {**sides_uv('pulp', [0.0, 0.0, 4.0, 1.0]), 'up': face('pulp', [1.8, 10.5, 3.7, 13.4])},
            ))
            for dx0, dy0, dz0, dx1, dz1 in (
                (6.3, 0.25, 6.4, 7.1, 7.2),
                (8.6, 0.15, 7.6, 9.4, 8.4),
                (7.0, 0.35, 8.8, 7.8, 9.6),
            ):
                els.append(box(
                    [dx0, dy0, dz0], [dx1, 1.55, dz1],
                    {f: face('pulp', [0.0, 0.0, 4.0, 6.0]) for f in ALL_FACES},
                ))

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/press_vat_iron',
            'iron': 'mcyukkuri:block/press_vat_iron',
            'glass': 'mcyukkuri:block/press_vat_glass',
            'platen': 'mcyukkuri:block/press_vat_platen',
            'screw': 'mcyukkuri:block/press_vat_screw',
            'pulp': 'mcyukkuri:block/press_vat_pulp',
            'grate': 'mcyukkuri:block/press_vat_grate',
        },
        'elements': els,
    }


def press_vat_item_model() -> dict:
    """Miniature full 2x2 open-top vat (0.5x scale, y=1.1..14) with single `sw` grate & discharge funnel."""
    els: list[dict] = []

    # 1. Stepped solid riveted iron floor across nw/ne/se + single `sw` grate (x=1.5..8.0, z=8.0..14.5) & funnel
    item_xs = [0.0, 1.5, 3.0, 6.5, 8.0, 10.5, 11.5, 14.5, 16.0]
    item_zs = [0.0, 1.5, 4.5, 5.5, 8.0, 9.5, 13.0, 14.5, 16.0]
    item_heights: list[list[float | None]] = [
        [3.5, 3.5, 3.5, 3.5, 3.5,  3.5,  3.5,  3.5],  # z=0.0..1.5
        [3.5, 3.7, 3.7, 3.7, 3.7,  3.85, 3.85, 3.5],  # z=1.5..4.5
        [3.5, 3.7, 3.5, 3.7, 3.7,  3.85, 3.85, 3.5],  # z=4.5..5.5
        [3.5, 3.7, 3.5, 3.7, 3.7,  3.7,  3.7,  3.5],  # z=5.5..8.0
        [3.5, None, None, None, 3.7, 3.7, 3.7, 3.5],  # z=8.0..9.5  (`sw` grate x=1.5..8.0)
        [3.5, None, None, None, 3.5, 3.5, 3.7, 3.5],  # z=9.5..13.0 (`se` channel -> `sw` grate)
        [3.5, None, None, None, 3.7, 3.7, 3.7, 3.5],  # z=13.0..14.5
        [3.5, 3.5, 3.5, 3.5, 3.5,  3.5,  3.5,  3.5],  # z=14.5..16.0
    ]
    els.extend(_solid_deck_grid(
        item_xs, item_zs, item_heights,
        emit_outer=('north', 'south', 'east', 'west'),
        y0=2.0,
        omit_down_at={(0, 0), (7, 0), (7, 7), (0, 7)},
    ))

    # 4 corner feet (y=1.1..2.0, omit `up` touching floor deck at y=2.0)
    for fx, fz in ((0.0, 0.0), (14.5, 0.0), (14.5, 14.5), (0.0, 14.5)):
        els.append(box(
            [fx, 1.1, fz], [fx + 1.5, 2.0, fz + 1.5],
            {**sides_uv('iron', [0.0, 13.0, 4.0, 16.0]), 'down': face('iron', [0.0, 0.0, 4.0, 4.0])},
        ))

    # Single `sw` corner drain grate (x=1.5..8.0, z=8.0..14.5, y=2.8..3.5)
    els.append(box(
        [1.5, 2.8, 8.0], [8.0, 3.5, 14.5],
        {
            'up': face('grate', [0.0, 0.0, 16.0, 16.0]),
            'down': face('grate', [0.0, 0.0, 16.0, 16.0]),
        },
    ))

    # Tapered underside funnel discharge spout centered beneath `sw` grate (y=1.1..2.8)
    for fx0, fz0, fx1, fz1, ffaces in (
        (2.0, 8.5, 7.5, 9.25, ('north', 'south', 'west', 'east', 'down')),
        (2.0, 13.25, 7.5, 14.0, ('north', 'south', 'west', 'east', 'down')),
        (2.0, 9.25, 2.75, 13.25, ('west', 'east', 'down')),
        (6.75, 9.25, 7.5, 13.25, ('west', 'east', 'down')),
    ):
        els.append(box(
            [fx0, 1.9, fz0], [fx1, 2.8, fz1],
            {d: face('iron', [0.0, 13.0, 8.0, 15.0]) for d in ffaces},
        ))
    for fx0, fz0, fx1, fz1, ffaces in (
        (3.0, 9.5, 6.5, 10.25, ALL_FACES),
        (3.0, 12.25, 6.5, 13.0, ALL_FACES),
        (3.0, 10.25, 3.75, 12.25, ('west', 'east', 'up', 'down')),
        (5.75, 10.25, 6.5, 12.25, ('west', 'east', 'up', 'down')),
    ):
        els.append(box(
            [fx0, 1.1, fz0], [fx1, 1.9, fz1],
            {d: face('iron', [2.0, 14.0, 8.0, 16.0]) for d in ffaces},
        ))

    # 2. Four corner iron posts (y=3.5..10.0, omit down face touching floor pan)
    for px in (0.0, 14.75):
        for pz in (0.0, 14.75):
            els.append(box(
                [px, 3.5, pz], [px + 1.25, 10.0, pz + 1.25],
                {
                    'north': face('iron', [0.0, 0.0, 2.5, 13.0]),
                    'south': face('iron', [0.0, 0.0, 2.5, 13.0]),
                    'east': face('iron', [0.0, 0.0, 2.5, 13.0]),
                    'west': face('iron', [0.0, 0.0, 2.5, 13.0]),
                    'up': face('iron', [0.0, 0.0, 2.5, 2.5]),
                },
            ))

    # 3. Four top iron rim beams (y=9.0..10.0, inset 0.05 from corner posts)
    for rz0, rz1 in ((0.0, 1.0), (15.0, 16.0)):
        els.append(box(
            [1.3, 9.0, rz0], [14.7, 10.0, rz1],
            {
                'north': face('iron', [0.0, 0.0, 16.0, 2.0]),
                'south': face('iron', [0.0, 0.0, 16.0, 2.0]),
                'east': face('iron', [0.0, 0.0, 2.0, 2.0]),
                'west': face('iron', [0.0, 0.0, 2.0, 2.0]),
                'up': face('iron', [0.0, 0.0, 16.0, 2.0]),
                'down': face('iron', [0.0, 14.0, 16.0, 16.0]),
            },
        ))
    for rx0, rx1 in ((0.0, 1.0), (15.0, 16.0)):
        els.append(box(
            [rx0, 9.0, 1.3], [rx1, 10.0, 14.7],
            {
                'east': face('iron', [0.0, 0.0, 16.0, 2.0]),
                'west': face('iron', [0.0, 0.0, 16.0, 2.0]),
                'north': face('iron', [0.0, 0.0, 2.0, 2.0]),
                'south': face('iron', [0.0, 0.0, 2.0, 2.0]),
                'up': face('iron', [0.0, 0.0, 2.0, 16.0]),
                'down': face('iron', [0.0, 0.0, 2.0, 16.0]),
            },
        ))

    # 4. Four clear framed glass walls (y=3.55..8.95, inset 0.05 from floor, rim, and posts)
    for gz0, gz1 in ((0.25, 0.75), (15.25, 15.75)):
        els.append(box(
            [1.3, 3.55, gz0], [14.7, 8.95, gz1],
            {
                'north': face('glass', [1.0, 1.0, 15.0, 15.0]),
                'south': face('glass', [1.0, 1.0, 15.0, 15.0]),
                'east': face('glass', [0.0, 1.0, 1.0, 15.0]),
                'west': face('glass', [0.0, 1.0, 1.0, 15.0]),
                'up': face('glass', [1.0, 0.0, 15.0, 1.0]),
                'down': face('glass', [1.0, 15.0, 15.0, 16.0]),
            },
        ))
    for gx0, gx1 in ((0.25, 0.75), (15.25, 15.75)):
        els.append(box(
            [gx0, 3.55, 1.3], [gx1, 8.95, 14.7],
            {
                'east': face('glass', [1.0, 1.0, 15.0, 15.0]),
                'west': face('glass', [1.0, 1.0, 15.0, 15.0]),
                'north': face('glass', [0.0, 1.0, 1.0, 15.0]),
                'south': face('glass', [0.0, 1.0, 1.0, 15.0]),
                'up': face('glass', [0.0, 1.0, 1.0, 15.0]),
                'down': face('glass', [15.0, 1.0, 16.0, 15.0]),
            },
        ))

    # 5. Four exterior corner vertical iron guide rods (y=10.05..14.0)
    for rx in (0.25, 15.0):
        for rz in (0.25, 15.0):
            els.append(box(
                [rx, 10.05, rz], [rx + 0.75, 14.0, rz + 0.75],
                {
                    **sides_uv('screw', [0.0, 0.0, 4.0, 16.0]),
                    'up': face('iron', [0.0, 0.0, 2.0, 2.0]),
                    'down': face('iron', [0.0, 0.0, 2.0, 2.0]),
                },
            ))

    # 6. Raised iron-shod timber press platen (stage 0 equivalent: y=12.5..14.0)
    els.append(box(
        [1.3, 12.5, 1.3], [14.7, 14.0, 14.7],
        {
            **sides_uv('platen', [0.0, 0.0, 16.0, 3.0]),
            'up': face('platen', [0.0, 0.0, 16.0, 16.0]),
            'down': face('platen', [0.0, 0.0, 16.0, 16.0]),
        },
    ))

    # 7. Four corner guide brackets connecting raised platen to corner rods (0.05 clear on all sides)
    for bx0, bx1 in ((1.05, 1.25), (14.75, 14.95)):
        for bz0, bz1 in ((0.5, 1.25), (14.75, 15.5)):
            els.append(box(
                [bx0, 12.9, bz0], [bx1, 13.6, bz1],
                {f: face('iron', [0.0, 0.0, 2.0, 2.0]) for f in ALL_FACES},
            ))

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/press_vat_iron',
            'iron': 'mcyukkuri:block/press_vat_iron',
            'glass': 'mcyukkuri:block/press_vat_glass',
            'platen': 'mcyukkuri:block/press_vat_platen',
            'screw': 'mcyukkuri:block/press_vat_screw',
            'grate': 'mcyukkuri:block/press_vat_grate',
        },
        'elements': els,
    }


# ====================================================================================================
# 4. mcyukkuri:dry_brush_cleaner
# ====================================================================================================

def dry_brush_cleaner_textures() -> dict[str, Image.Image]:
    """Cast-iron gantry frame, twin soft cream/wool dry-brush drums, brass air-dust hood, and dust canister."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    C = ramp(COPPER)
    G = ramp(GLASS)
    M = ramp(MIST)
    P = ramp(PLANK)
    W = ramp(WOOD)
    WG = ramp(WARM_GLOW)
    dial_c = rgba(DIAL)

    iron = paint_grid(lambda x, y: (
        D[0] if (x in (0, 15) or y in (0, 15) or y == 8)
        else B[2] if (x in (2, 13) and y in (2, 6, 10, 13))
        else D[3] if (x == 1 or y == 1 or y == 9)
        else I[1] if noise(x, y, 'dbc_iron') > 0.62
        else D[1]
    ))

    brushes = {}
    for active in (False, True):
        im = new_tex(16, 16)
        bp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15):
                    bp[x, y] = W[0] if y in (0, 15) else W[2]
                elif x in (1, 14):
                    bp[x, y] = P[1] if y % 2 == 0 else P[2]
                elif y in (0, 15):
                    bp[x, y] = P[2]
                else:
                    tuft = noise(x, y, 'dbc_wool')
                    if active and (x + y) % 4 == 0:
                        bp[x, y] = M[3]
                    elif active and (x + y) % 4 == 1:
                        bp[x, y] = dial_c
                    elif tuft > 0.72:
                        bp[x, y] = M[3]
                    elif tuft > 0.42:
                        bp[x, y] = dial_c
                    elif tuft > 0.18:
                        bp[x, y] = P[4]
                    else:
                        bp[x, y] = P[3]
        brushes[active] = im

    # Atlas (16x16): brass air-dust intake hood [0..8, 0..16], dust canister [8..16, 0..10], indicator [8..16, 10..16]
    brasses = {}
    for active in (False, True):
        im = new_tex(16, 16)
        cp = im.load()
        for y in range(16):
            for x in range(16):
                if x < 8:
                    if x in (0, 7) or y in (0, 15):
                        cp[x, y] = B[0]
                    elif y in (5, 8, 11) and 2 <= x <= 5:
                        cp[x, y] = D[0]
                    elif y in (4, 7, 10) and 2 <= x <= 5:
                        cp[x, y] = B[3]
                    elif x == 1 or y == 1:
                        cp[x, y] = B[2]
                    elif y in (2, 13):
                        cp[x, y] = C[2]
                    else:
                        cp[x, y] = B[1] if (x + y) % 3 == 0 else B[2]
                elif y < 10:
                    if x in (8, 15) or y in (0, 9):
                        cp[x, y] = I[0]
                    elif y in (1, 8):
                        cp[x, y] = C[2] if x in (10, 11) else C[1]
                    elif 10 <= x <= 13 and 3 <= y <= 6:
                        if x == 10 and y == 3:
                            cp[x, y] = G[3]
                        elif y >= 5:
                            cp[x, y] = dial_c if (x + y) % 2 == 0 else M[2]
                        else:
                            cp[x, y] = G[1]
                    else:
                        cp[x, y] = I[2] if x in (9, 10) else I[1]
                else:
                    if x in (8, 15) or y in (10, 15):
                        cp[x, y] = B[0]
                    elif active and 10 <= x <= 13 and 12 <= y <= 13:
                        cp[x, y] = WG[3] if (x in (11, 12) and y == 12) else WG[2]
                    elif active:
                        cp[x, y] = WG[1]
                    else:
                        cp[x, y] = D[2] if (10 <= x <= 13 and 12 <= y <= 13) else B[1]
        brasses[active] = im

    return {
        'dry_brush_cleaner_iron': iron,
        'dry_brush_cleaner_brush': brushes[False],
        'dry_brush_cleaner_brush_active': brushes[True],
        'dry_brush_cleaner_brass': brasses[False],
        'dry_brush_cleaner_brass_active': brasses[True],
    }


def dry_brush_cleaner_model(active: bool) -> dict:
    """Overhead cast-iron dry-cleaning gantry (`facing=north` tunnel runs N<->S; `y=90` runs E<->W over rail)."""
    els: list[dict] = []

    # 4 cast-iron base feet (y=0.0..1.2, NO down face at y=0)
    for fx0, fx1 in ((0.0, 2.2), (13.8, 16.0)):
        for fz0, fz1 in ((1.2, 4.6), (11.4, 14.8)):
            els.append(box(
                [fx0, 0.0, fz0], [fx1, 1.2, fz1],
                {**sides_uv('iron', [0.0, 12.0, 6.0, 16.0]), 'up': face('iron', [0.0, 0.0, 4.0, 4.0])},
            ))

    # 4 vertical cast-iron gantry pier columns (y=1.25..11.0, leaving x=2.2..13.8 open)
    for px0, px1 in ((0.3, 2.0), (14.0, 15.7)):
        for pz0, pz1 in ((1.5, 4.4), (11.6, 14.5)):
            els.append(box(
                [px0, 1.25, pz0], [px1, 11.0, pz1],
                {f: face('iron', [0.0, 0.0, 4.0, 16.0]) for f in ALL_FACES},
            ))

    # Side mid-rail tie bars above y=6.0 headroom (y=6.2..11.0)
    els.append(box(
        [0.4, 6.2, 4.45], [1.9, 11.0, 11.55],
        {f: face('iron', [0.0, 2.0, 16.0, 14.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [13.9, 6.2, 4.45], [14.6, 11.0, 11.55],
        {f: face('iron', [0.0, 2.0, 16.0, 14.0]) for f in ALL_FACES},
    ))

    # Upper gantry side headers (y=11.05..12.2)
    for hx0, hx1 in ((0.2, 2.1), (13.9, 15.8)):
        els.append(box(
            [hx0, 11.05, 1.2], [hx1, 12.2, 14.8],
            {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
        ))

    # Front & rear arch lintels + inner arch mounting ceiling
    for lz0, lz1 in ((1.5, 3.2), (12.8, 14.5)):
        els.append(box(
            [2.15, 11.05, lz0], [13.85, 12.2, lz1],
            {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
        ))
    els.append(box(
        [2.15, 10.6, 3.25], [13.85, 11.4, 12.75],
        {f: face('iron', [0.0, 0.0, 16.0, 8.0]) for f in ALL_FACES},
    ))

    # Twin rotating soft cream/wool dry-brush drums: retracted overhead at rest (y=6.4..9.8),
    # lowered directly into y=4 minecart body headroom (y=-10.6..-7.2 = world y 4.34..4.55) when active!
    brush_y0, brush_y1 = (-10.6, -7.2) if active else (6.4, 9.8)
    axle_y0, axle_y1 = (-9.4, -8.4) if active else (7.6, 8.6)
    for bz0, bz1 in ((3.8, 7.2), (8.8, 12.2)):
        els.append(box(
            [2.6, brush_y0, bz0], [13.4, brush_y1, bz1],
            {
                'north': face('brush', [0.0, 0.0, 16.0, 16.0]),
                'south': face('brush', [0.0, 0.0, 16.0, 16.0]),
                'up': face('brush', [0.0, 0.0, 16.0, 16.0]),
                'down': face('brush', [0.0, 0.0, 16.0, 16.0]),
                'west': face('brush', [0.0, 0.0, 2.0, 16.0]),
                'east': face('brush', [14.0, 0.0, 16.0, 16.0]),
            },
        ))
    # Brass axle shafts connecting drums to side tie bars (plus vertical telescopic piston rods when lowered)
    for az0, az1 in ((5.0, 6.0), (10.0, 11.0)):
        for ax0, ax1 in ((1.95, 2.55), (13.45, 13.85)):
            els.append(box(
                [ax0, axle_y0, az0], [ax1, axle_y1, az1],
                {f: face('brass', [0.0, 0.0, 4.0, 4.0]) for f in ALL_FACES},
            ))
        if active:
            for rx0, rx1 in ((2.05, 2.45), (13.48, 13.82)):
                els.append(box(
                    [rx0, -8.35, az0 + 0.1], [rx1, 10.55, az1 - 0.1],
                    {f: face('brass', [0.0, 0.0, 4.0, 12.0]) for f in ALL_FACES},
                ))

    # Upper brass air-dust intake hood (y=12.25..16.0)
    els.append(box(
        [2.4, 12.25, 3.0], [13.6, 14.0, 13.0],
        {
            **sides_uv('brass', [0.0, 0.0, 8.0, 16.0]),
            'up': face('brass', [0.0, 0.0, 8.0, 8.0]),
            'down': face('brass', [0.0, 8.0, 8.0, 16.0]),
        },
    ))
    els.append(box(
        [3.6, 14.05, 4.2], [12.4, 15.3, 11.8],
        {
            **sides_uv('brass', [0.0, 2.0, 8.0, 12.0]),
            'up': face('brass', [0.0, 0.0, 8.0, 8.0]),
            'down': face('brass', [0.0, 0.0, 8.0, 8.0]),
        },
    ))
    els.append(box(
        [5.2, 15.35, 5.6], [10.8, 16.0, 10.4],
        {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))

    # Side dust collection canister (east outer side x=14.65..16.0) + brass suction duct into hood
    els.append(box(
        [14.65, 6.3, 5.8], [16.0, 11.0, 10.2],
        {
            **sides_uv('brass', [8.0, 0.0, 16.0, 10.0]),
            'up': face('brass', [0.0, 0.0, 8.0, 6.0]),
            'down': face('brass', [0.0, 0.0, 8.0, 6.0]),
        },
    ))
    els.append(box(
        [14.7, 12.25, 7.2], [15.8, 13.6, 8.8],
        {f: face('brass', [0.0, 0.0, 8.0, 6.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [13.65, 12.6, 7.3], [14.65, 13.5, 8.7],
        {f: face('brass', [0.0, 0.0, 8.0, 6.0]) for f in ALL_FACES},
    ))

    # Front & rear warm status indicator lamps on hood (y=12.5..13.6)
    for iz0, iz1 in ((2.3, 2.95), (13.05, 13.7)):
        els.append(box(
            [6.8, 12.5, iz0], [9.2, 13.6, iz1],
            {f: face('brass', [8.0, 10.0, 16.0, 16.0]) for f in ALL_FACES},
            shade=not active,
        ))

    suffix = '_active' if active else ''
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/dry_brush_cleaner_iron',
            'iron': 'mcyukkuri:block/dry_brush_cleaner_iron',
            'brush': 'mcyukkuri:block/dry_brush_cleaner_brush' + suffix,
            'brass': 'mcyukkuri:block/dry_brush_cleaner_brass' + suffix,
        },
        'elements': els,
    }


# ====================================================================================================
# 5. mcyukkuri:auto_shaver
# ====================================================================================================

def auto_shaver_textures() -> dict[str, Image.Image]:
    """Cast-iron ring trimming arch, twin curved safety blades, brass tension gear, and hair collector."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    C = ramp(COPPER)
    G = ramp(GLASS)
    M = ramp(MIST)
    P = ramp(PLANK)
    CK = ramp(CORK)
    WG = ramp(WARM_GLOW)
    dial_c = rgba(DIAL)

    iron = paint_grid(lambda x, y: (
        D[0] if (x in (0, 15) or y in (0, 15) or y == 7)
        else B[2] if (x in (2, 13) and y in (2, 5, 10, 13))
        else D[3] if (x == 1 or y == 1 or y == 8)
        else I[1] if noise(x, y, 'as_iron') > 0.60
        else D[1]
    ))

    blades = {}
    for active in (False, True):
        im = new_tex(16, 16)
        bp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15) or y in (0, 15):
                    bp[x, y] = D[0]
                elif y in (1, 2):
                    bp[x, y] = C[2] if x % 2 == 0 else C[1]
                elif y >= 12:
                    if x % 2 == 0:
                        bp[x, y] = WG[2] if (active and x in (4, 8, 12)) else I[4]
                    else:
                        bp[x, y] = D[0]
                elif active and (x + y) % 3 == 0:
                    bp[x, y] = M[3]
                else:
                    bp[x, y] = I[3] if (x + y) % 4 < 2 else I[2]
        blades[active] = im

    # Atlas (16x16): brass gear [0..8, 0..8], hair collector window [8..16, 0..8],
    # copper duct [0..8, 8..16], pilot indicator [8..16, 8..16]
    trims = {}
    for active in (False, True):
        im = new_tex(16, 16)
        tp = im.load()
        for y in range(16):
            for x in range(16):
                if x < 8 and y < 8:
                    dx, dy = x - 3.5, y - 3.5
                    dist2 = dx * dx + dy * dy
                    if dist2 <= 2.2:
                        tp[x, y] = C[2] if (x == 3 and y == 3) else C[1]
                    elif dist2 <= 8.5:
                        tp[x, y] = B[3] if (dx + dy < 0) else B[2]
                    elif dist2 <= 13.5 and (x + y) % 2 == 0:
                        tp[x, y] = B[1]
                    else:
                        tp[x, y] = D[0]
                elif x >= 8 and y < 8:
                    if x in (8, 15) or y in (0, 7):
                        tp[x, y] = I[0]
                    elif x in (9, 14) or y in (1, 6):
                        tp[x, y] = B[1]
                    elif y >= 4:
                        tp[x, y] = dial_c if (x + y) % 2 == 0 else (P[3] if x % 2 == 0 else CK[2])
                    elif x == 10 and y == 2:
                        tp[x, y] = G[3]
                    else:
                        tp[x, y] = G[1]
                elif x < 8 and y >= 8:
                    if y in (8, 15):
                        tp[x, y] = C[0]
                    elif x in (0, 7):
                        tp[x, y] = B[1]
                    elif y in (10, 11):
                        tp[x, y] = C[3] if x % 2 == 0 else C[2]
                    else:
                        tp[x, y] = C[2] if y % 2 == 0 else C[1]
                else:
                    if x in (8, 15) or y in (8, 15):
                        tp[x, y] = B[0]
                    elif active and 10 <= x <= 13 and 10 <= y <= 13:
                        tp[x, y] = WG[3] if (x in (11, 12) and y in (11, 12)) else WG[2]
                    elif active:
                        tp[x, y] = WG[1]
                    else:
                        tp[x, y] = D[2] if (10 <= x <= 13 and 10 <= y <= 13) else B[1]
        trims[active] = im

    return {
        'auto_shaver_iron': iron,
        'auto_shaver_blade': blades[False],
        'auto_shaver_blade_active': blades[True],
        'auto_shaver_trim': trims[False],
        'auto_shaver_trim_active': trims[True],
    }


def auto_shaver_model(active: bool) -> dict:
    """Overhead cast-iron ring trimming arch (`facing=north` tunnel N<->S; `y=90` E<->W, open y=0..8)."""
    els: list[dict] = []

    # Left & right cast-iron pier feet (y=0.0..1.5, NO down face at y=0)
    for fx0, fx1 in ((0.0, 2.2), (13.8, 15.5)):
        els.append(box(
            [fx0, 0.0, 4.0], [fx1, 1.5, 12.0],
            {**sides_uv('iron', [0.0, 10.0, 8.0, 16.0]), 'up': face('iron', [0.0, 0.0, 6.0, 8.0])},
        ))

    # Left & right cast-iron ring-arch columns (y=1.55..11.4)
    for px0, px1 in ((0.3, 2.1), (13.9, 15.2)):
        els.append(box(
            [px0, 1.55, 4.5], [px1, 11.4, 11.5],
            {f: face('iron', [0.0, 0.0, 6.0, 16.0]) for f in ALL_FACES},
        ))

    # Twin curved safety trimming blades: overhead at rest (y=5.0..10.6), lowered directly around
    # the yukkuri's hairline inside y=4 minecart (y=-10.8..-5.2 = world y 4.325..4.68) when active!
    blade_dy = -15.8 if active else 0.0
    for bx0, by0, bx1, by1 in (
        (2.15, 5.0, 2.95, 7.6),
        (13.05, 5.0, 13.85, 7.6),
        (2.8, 7.65, 3.9, 9.1),
        (12.1, 7.65, 13.2, 9.1),
        (3.95, 9.15, 5.8, 10.3),
        (10.2, 9.15, 12.05, 10.3),
        (5.85, 9.6, 10.15, 10.6),
    ):
        els.append(box(
            [bx0, by0 + blade_dy, 6.2], [bx1, by1 + blade_dy, 9.8],
            {f: face('blade', [0.0, 0.0, 16.0, 16.0]) for f in ALL_FACES},
            shade=not active,
        ))
    if active:
        for gx0, gx1 in ((2.25, 2.75), (13.25, 13.75)):
            els.append(box(
                [gx0, -8.15, 7.4], [gx1, 10.60, 8.6],
                {f: face('trim', [0.0, 8.0, 8.0, 16.0]) for f in ALL_FACES},
            ))

    # Cast-iron ring arch outer shoulder braces (y=10.35..11.4)
    for rz0, rz1 in ((5.0, 6.15), (9.85, 11.0)):
        els.append(box(
            [2.15, 10.35, rz0], [13.85, 11.4, rz1],
            {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
        ))
    els.append(box(
        [2.15, 10.65, 6.2], [13.85, 11.4, 9.8],
        {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))

    # Brass tension gear wheel, companion pinion, and tensioner rod on east side (x=15.25..16.0)
    els.append(box(
        [15.25, 7.2, 6.0], [16.0, 11.2, 10.0],
        {
            **sides_uv('trim', [0.0, 0.0, 8.0, 8.0]),
            'up': face('trim', [0.0, 8.0, 8.0, 16.0]),
            'down': face('trim', [0.0, 8.0, 8.0, 16.0]),
        },
    ))
    els.append(box(
        [15.25, 11.25, 6.8], [16.0, 13.2, 9.2],
        {
            **sides_uv('trim', [0.0, 0.0, 8.0, 8.0]),
            'up': face('trim', [0.0, 8.0, 8.0, 16.0]),
            'down': face('trim', [0.0, 8.0, 8.0, 16.0]),
        },
    ))
    els.append(box(
        [15.25, 4.0, 7.6], [15.85, 7.15, 8.4],
        {f: face('trim', [0.0, 8.0, 8.0, 16.0]) for f in ALL_FACES},
    ))

    # Top hair-suction collector chamber (y=11.45..16.0) + copper duct + status lamps
    els.append(box(
        [3.2, 11.45, 4.6], [12.8, 14.8, 11.4],
        {
            'north': face('trim', [8.0, 0.0, 16.0, 8.0]),
            'south': face('trim', [8.0, 0.0, 16.0, 8.0]),
            'east': face('iron', [0.0, 0.0, 16.0, 12.0]),
            'west': face('iron', [0.0, 0.0, 16.0, 12.0]),
            'up': face('iron', [0.0, 0.0, 16.0, 16.0]),
            'down': face('iron', [0.0, 0.0, 16.0, 16.0]),
        },
    ))
    els.append(box(
        [5.0, 14.85, 5.8], [11.0, 16.0, 10.2],
        {f: face('iron', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [12.85, 11.8, 7.4], [15.2, 12.7, 8.6],
        {f: face('trim', [0.0, 8.0, 8.0, 16.0]) for f in ALL_FACES},
    ))
    for iz0, iz1 in ((4.05, 4.55), (11.45, 11.95)):
        els.append(box(
            [7.2, 12.2, iz0], [8.8, 13.4, iz1],
            {f: face('trim', [8.0, 8.0, 16.0, 16.0]) for f in ALL_FACES},
            shade=not active,
        ))

    suffix = '_active' if active else ''
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/auto_shaver_iron',
            'iron': 'mcyukkuri:block/auto_shaver_iron',
            'blade': 'mcyukkuri:block/auto_shaver_blade' + suffix,
            'trim': 'mcyukkuri:block/auto_shaver_trim' + suffix,
        },
        'elements': els,
    }


# ====================================================================================================
# 6. mcyukkuri:trauma_chamber
# ====================================================================================================

def trauma_chamber_textures() -> dict[str, Image.Image]:
    """Riveted iron booth, silvered mirror, wrong-name placard tablet, brass horns, and 3-zone dial."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    C = ramp(COPPER)
    G = ramp(GLASS)
    J = ramp(JUICE)
    M = ramp(MIST)
    R = ramp(RAMUNE)
    WG = ramp(WARM_GLOW)
    dial_c = rgba(DIAL)

    body = paint_grid(lambda x, y: (
        D[0] if (x in (0, 15) or y in (0, 15) or y == 8)
        else B[2] if (x in (2, 13) and y in (2, 5, 10, 13))
        else D[3] if (x == 1 or y == 1 or y == 9)
        else I[1] if noise(x, y, 'tc_iron') > 0.62
        else D[1]
    ))

    # High-sheen silvered mirror reflection with diagonal specular glint
    mirror = new_tex(16, 16)
    mp = mirror.load()
    for y in range(16):
        for x in range(16):
            if x in (0, 15) or y in (0, 15):
                mp[x, y] = I[2]
            elif x in (1, 14) or y in (1, 14):
                mp[x, y] = G[0]
            elif (x + y) in (6, 7, 19):
                mp[x, y] = I[4] if (x + y) == 6 else M[3]
            elif (x + y) in (8, 20):
                mp[x, y] = G[3]
            elif (x + y) % 5 == 0:
                mp[x, y] = G[2]
            else:
                mp[x, y] = G[1] if noise(x, y, 'tc_mirror') > 0.35 else G[0]

    # Wrong-name placard tablet for stage 0 (calm/off), stage 1 (alternating mismatch), stage 2 (amber-gold sweet)
    placards = {}
    for stage in (0, 1, 2):
        im = new_tex(16, 16)
        pp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15) or y in (0, 15):
                    pp[x, y] = B[0]
                elif x in (1, 14) or y in (1, 14):
                    pp[x, y] = B[2] if stage == 2 else B[1]
                elif stage == 0:
                    if y in (7, 8) and 4 <= x <= 11:
                        pp[x, y] = I[1]
                    else:
                        pp[x, y] = D[0] if (x in (2, 13) or y in (2, 13)) else D[1]
                elif stage == 1:
                    if x in (7, 8):
                        pp[x, y] = B[2]
                    elif x < 7:
                        # Left half: mismatched orange-coral X glyph
                        is_x = (abs(x - 4) == abs(y - 7) and 4 <= y <= 10)
                        pp[x, y] = J[3] if is_x else D[0]
                    else:
                        # Right half: mismatched ramune-teal ring/bar glyph
                        is_mark = (x in (10, 13) and 5 <= y <= 10) or (y in (5, 10) and 10 <= x <= 13)
                        pp[x, y] = R[3] if is_mark else D[0]
                else:
                    # Target sweetness reached: amber-gold dial readout + sweet check/crown mark
                    is_mark = (
                        (x == 4 and y in (8, 9))
                        or (x == 5 and y in (9, 10))
                        or (x == 6 and y in (10, 11))
                        or (7 <= x <= 11 and y == 17 - x)
                    )
                    if is_mark:
                        pp[x, y] = WG[3]
                    elif y in (3, 4) and 4 <= x <= 11:
                        pp[x, y] = J[3] if x % 2 == 0 else WG[2]
                    else:
                        pp[x, y] = WG[0] if (x in (2, 13) or y in (2, 13)) else D[0]
        placards[stage] = im

    # Atlas (16x16): 3-zone sweetness/stress dial [0..10, 0..10], copper/brass bezel [10..16, 0..10],
    # horn throat & stage indicator [0..16, 10..16]
    dials = {}
    for stage in (0, 1, 2):
        im = new_tex(16, 16)
        dp = im.load()
        for y in range(16):
            for x in range(16):
                if x < 10 and y < 10:
                    dx, dy = x - 4.5, y - 4.5
                    dist2 = dx * dx + dy * dy
                    if dist2 > 20.5:
                        dp[x, y] = B[0]
                    elif dist2 > 13.5:
                        dp[x, y] = B[3] if (dx + dy < 0) else B[1]
                    elif stage == 0 and ((x == 2 and y == 5) or (x == 3 and y == 5) or (x == 4 and y == 5)):
                        dp[x, y] = D[0]
                    elif stage == 1 and (x == 4 and y in (2, 3, 4, 5)):
                        dp[x, y] = D[0]
                    elif stage == 2 and ((x == 7 and y == 5) or (x == 6 and y == 5) or (x == 5 and y == 5)):
                        dp[x, y] = D[0]
                    elif y <= 3 and dist2 >= 6.0:
                        if x <= 3:
                            dp[x, y] = R[2]
                        elif x <= 5:
                            dp[x, y] = J[2]
                        else:
                            dp[x, y] = WG[2]
                    else:
                        dp[x, y] = dial_c
                elif x >= 10 and y < 10:
                    if x in (10, 15) or y in (0, 9):
                        dp[x, y] = C[0]
                    elif x in (11, 12):
                        dp[x, y] = B[2] if y % 2 == 0 else C[2]
                    else:
                        dp[x, y] = C[2] if y % 3 == 0 else C[1]
                elif x < 8:
                    # Gramophone horn dark acoustic throat + brass lip
                    if x in (0, 7) or y in (10, 15):
                        dp[x, y] = B[2]
                    elif stage == 2 and x in (3, 4) and y in (12, 13):
                        dp[x, y] = WG[2]
                    else:
                        dp[x, y] = D[0]
                else:
                    # Stage indicator beacon
                    if x in (8, 15) or y in (10, 15):
                        dp[x, y] = B[0]
                    elif stage == 2:
                        dp[x, y] = WG[3] if (10 <= x <= 13 and 12 <= y <= 13) else WG[2]
                    elif stage == 1:
                        dp[x, y] = J[3] if (10 <= x <= 13 and 12 <= y <= 13) else J[1]
                    else:
                        dp[x, y] = D[2] if (10 <= x <= 13 and 12 <= y <= 13) else B[1]
        dials[stage] = im

    return {
        'trauma_chamber_body': body,
        'trauma_chamber_mirror': mirror,
        'trauma_chamber_placard_stage0': placards[0],
        'trauma_chamber_placard_stage1': placards[1],
        'trauma_chamber_placard_stage2': placards[2],
        'trauma_chamber_dial_stage0': dials[0],
        'trauma_chamber_dial_stage1': dials[1],
        'trauma_chamber_dial_stage2': dials[2],
    }


def trauma_chamber_model(stage: int) -> dict:
    """Floor-standing psychological sweetening booth (`facing=north` front at `-Z`; `facing=south` faces `+Z`)."""
    els: list[dict] = []

    # Lower riveted iron plinth (y=0.0..1.8, NO down face at y=0) + stepped collar (y=1.85..2.3)
    els.append(box(
        [0.5, 0.0, 1.0], [15.5, 1.8, 15.0],
        {**sides_uv('body', [0.0, 10.0, 16.0, 16.0]), 'up': face('body', [0.0, 0.0, 16.0, 16.0])},
    ))
    els.append(box(
        [1.0, 1.85, 1.5], [15.0, 2.3, 14.5],
        {f: face('body', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))

    # Main booth cabinet core (y=2.35..12.4, z=3.2..14.2)
    els.append(box(
        [1.4, 2.35, 3.2], [14.6, 12.4, 14.2],
        {f: face('body', [0.0, 0.0, 16.0, 16.0]) for f in ALL_FACES},
    ))

    # Front silvered mirror pane at Yukkuri eye level (y=3.0..8.6, facing -Z)
    els.append(box(
        [3.2, 3.0, 2.5], [12.8, 8.6, 3.15],
        {
            'north': face('mirror', [0.0, 0.0, 16.0, 16.0]),
            'south': face('body', [0.0, 0.0, 12.0, 12.0]),
            'east': face('mirror', [0.0, 0.0, 2.0, 16.0]),
            'west': face('mirror', [0.0, 0.0, 2.0, 16.0]),
            'up': face('mirror', [0.0, 0.0, 16.0, 2.0]),
            'down': face('mirror', [0.0, 14.0, 16.0, 16.0]),
        },
        shade=False,
    ))

    # Copper/brass bezel framing the mirror (y=2.35..9.25, z=1.9..3.15)
    for bx0, by0, bx1, by1 in (
        (2.4, 2.35, 13.6, 2.95),
        (2.4, 8.65, 13.6, 9.25),
        (2.4, 3.0, 3.15, 8.6),
        (12.85, 3.0, 13.6, 8.6),
    ):
        els.append(box(
            [bx0, by0, 1.9], [bx1, by1, 3.15],
            {f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
        ))

    # Upper front rotating wrong-name placard housing & display plate (y=9.35..12.1)
    els.append(box(
        [2.6, 9.35, 2.2], [13.4, 12.1, 3.15],
        {f: face('body', [0.0, 0.0, 12.0, 6.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [3.1, 9.6, 1.9], [12.9, 11.85, 2.15],
        {f: face('placard', [0.0, 0.0, 16.0, 16.0]) for f in ALL_FACES},
        shade=(stage == 0),
    ))

    # Booth roof cornice (y=12.45..13.4)
    els.append(box(
        [1.0, 12.45, 2.2], [15.0, 13.4, 14.4],
        {f: face('body', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))

    # Twin top brass gramophone horns angled toward the front (-Z) track (y=13.45..16.0)
    for ox in (0.0, 7.0):
        els.append(box(
            [3.6 + ox, 13.45, 8.6], [5.4 + ox, 14.8, 12.2],
            {f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
        ))
        els.append(box(
            [3.1 + ox, 13.6, 4.6], [5.9 + ox, 15.3, 8.55],
            {f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
        ))
        els.append(box(
            [2.8 + ox, 13.85, 1.6], [6.2 + ox, 15.6, 4.55],
            {
                'north': face('dial', [0.0, 10.0, 8.0, 16.0]),
                **{f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ('south', 'east', 'west', 'up', 'down')},
            },
        ))
        for rx0, ry0, rx1, ry1 in (
            (2.2 + ox, 15.65, 6.8 + ox, 16.0),
            (2.2 + ox, 13.45, 6.8 + ox, 13.8),
            (2.2 + ox, 13.85, 2.75 + ox, 15.6),
            (6.25 + ox, 13.85, 6.8 + ox, 15.6),
        ):
            els.append(box(
                [rx0, ry0, 1.0], [rx1, ry1, 2.2],
                {f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
            ))

    # Center top stage indicator beacon between the two horns (y=13.45..14.8)
    els.append(box(
        [7.1, 13.45, 2.6], [8.9, 14.8, 4.4],
        {f: face('dial', [8.0, 10.0, 16.0, 16.0]) for f in ALL_FACES},
        shade=(stage == 0),
    ))

    # Left & right side 3-zone sweetness/stress dial housings + copper conduit pipes
    for dx0, dx1, cx0, cx1, df in (
        (0.7, 1.35, 0.85, 1.35, 'west'),
        (14.65, 15.3, 14.65, 15.15, 'east'),
    ):
        els.append(box(
            [dx0, 5.0, 6.2], [dx1, 9.4, 10.6],
            {
                df: face('dial', [0.0, 0.0, 10.0, 10.0]),
                **{f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES if f != df},
            },
        ))
        els.append(box(
            [cx0, 9.45, 7.9], [cx1, 12.4, 8.9],
            {f: face('dial', [10.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
        ))

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/trauma_chamber_body',
            'body': 'mcyukkuri:block/trauma_chamber_body',
            'mirror': 'mcyukkuri:block/trauma_chamber_mirror',
            'placard': f'mcyukkuri:block/trauma_chamber_placard_stage{stage}',
            'dial': f'mcyukkuri:block/trauma_chamber_dial_stage{stage}',
        },
        'elements': els,
    }


# ====================================================================================================
# 7. mcyukkuri:loading_arm (end drive housing), loading_arm_rail (overhead I-beam), the entity-drawn
#    loading_arm_trolley, the arm_claw open/closed models + rope strip
# ====================================================================================================

# Rail I-beam profile in the rail block (model px; beam runs along x for axis=x, blockstate y=90 for axis=z).
LOADING_ARM_RAIL_TOP_Y = 15.9
LOADING_ARM_RAIL_TREAD_Y = 12.4      # top of the bottom flange: the trolley wheels ride here
LOADING_ARM_RAIL_BOTTOM_Y = 11.4     # underside of the bottom flange
# Rope origin under the trolley sheave (trolley model space = rail block space, x/z centre 8), and the claw rope eye.
LOADING_ARM_TROLLEY_ROPE_Y = 3.0
ARM_CLAW_ROPE_EYE_Y = 16.0
# Rope strip columns inside loading_arm_rope.png (the renderer samples u 6..10 and tiles v once per block).
LOADING_ARM_ROPE_U = (6, 10)


def loading_arm_textures() -> dict[str, Image.Image]:
    """Cast-iron cheeks and plate, rope-wound winch drum (idle / turning), brass gear-motor atlas, steel rope strip."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    C = ramp(COPPER)
    WG = ramp(WARM_GLOW)

    iron = paint_grid(lambda x, y: (
        D[0] if (x in (0, 15) or y in (0, 15))
        else B[2] if (x in (2, 13) and y in (2, 13))
        else D[3] if (x == 1 or y == 1)
        else I[1] if noise(x, y, 'la_iron') > 0.64
        else D[1]
    ))

    # Drum: rope coils wound round an x-axis drum read as vertical cable bands; turning shifts the lay one texel
    # and adds a running glint.
    drums = {}
    for working in (False, True):
        shift = 1 if working else 0
        def drum_px(x, y, shift=shift, working=working):
            if x in (0, 15):
                return D[0]
            if x % 2 == 0:
                return D[1]
            twist = (y + x // 2 + 2 * shift) % 4
            if working and twist == 0 and (x // 2) % 2 == 0:
                return I[4]
            return (I[1], I[2], I[3], I[2])[twist]
        drums[working] = paint_grid(drum_px)

    # Brass atlas: gear-motor housing [0..8, 0..16], gear teeth [8..16, 0..10], warning lamp [8..16, 10..16]
    brasses = {}
    for working in (False, True):
        im = new_tex(16, 16)
        cp = im.load()
        for y in range(16):
            for x in range(16):
                if x < 8:
                    if x in (0, 7) or y in (0, 15):
                        cp[x, y] = B[0]
                    elif y in (4, 11):
                        cp[x, y] = C[2]
                    elif y in (6, 8) and 2 <= x <= 5:
                        cp[x, y] = D[1]
                    elif x == 1 or y == 1:
                        cp[x, y] = B[3]
                    else:
                        cp[x, y] = B[1] if (x + y) % 3 == 0 else B[2]
                elif y < 10:
                    tooth = (y + x // 2 + (1 if working else 0)) % 2 == 0
                    if x in (8, 15) or y in (0, 9):
                        cp[x, y] = B[0]
                    elif 11 <= x <= 12 and 4 <= y <= 5:
                        cp[x, y] = D[0]
                    else:
                        cp[x, y] = B[3] if tooth else B[1]
                else:
                    if x in (8, 15) or y in (10, 15):
                        cp[x, y] = B[0]
                    elif working and 10 <= x <= 13 and 12 <= y <= 13:
                        cp[x, y] = WG[3] if (x in (11, 12) and y == 12) else WG[2]
                    elif working:
                        cp[x, y] = WG[1]
                    else:
                        cp[x, y] = D[2] if (10 <= x <= 13 and 12 <= y <= 13) else B[1]
        brasses[working] = im

    # Steel rope strip: a 4-texel twisted cable in columns 6..9, transparent elsewhere; tiles vertically.
    rope = new_tex(16, 16)
    rp = rope.load()
    u0, u1 = LOADING_ARM_ROPE_U
    for y in range(16):
        for x in range(u0, u1):
            strand = (x - u0 + y) % 4
            rp[x, y] = (D[1], I[1], I[3], I[2])[strand] if x not in (u0, u1 - 1) else (D[2] if strand < 2 else I[1])

    # Rail steel: rows 0..4 flange edge (bright lip, brass rivets at x 3 / 11), rows 4..12 rolled web with grain,
    # rows 12..16 shadowed flange underside.
    def rail_px(x, y):
        if y == 0:
            return I[3]
        if y < 4:
            if y == 2 and x in (3, 11):
                return B[2]
            return I[2] if y == 1 else D[3]
        if y < 12:
            if y in (4, 11):
                return D[2]
            return I[1] if noise(x // 3, y, 'la_rail') > 0.7 else D[3]
        return D[1] if y < 15 else D[0]
    rail = paint_grid(rail_px)

    return {
        'loading_arm_iron': iron,
        'loading_arm_rail': rail,
        'loading_arm_drum': drums[False],
        'loading_arm_drum_working': drums[True],
        'loading_arm_brass': brasses[False],
        'loading_arm_brass_working': brasses[True],
        'loading_arm_rope': rope,
    }


def loading_arm_model(working: bool) -> dict:
    """Ceiling-hung end drive housing at one end of the rail: bolt plate, twin iron cheeks, flanged traverse drum,
    east gear, west motor, terminal box, warning lamps."""
    els: list[dict] = []
    iron_all = lambda uv: {f: face('iron', uv) for f in ALL_FACES}

    # Ceiling bolt plate (top kept off the neighbour plane y=16)
    els.append(box([0.6, 14.6, 0.6], [15.4, 15.9, 15.4], iron_all([1.0, 1.0, 15.0, 3.0])))
    # Rail socket plate on every side: a rail run ending here butts its capped beam 0.15 from the plate
    socket = iron_all([1.0, 1.0, 15.0, 15.0])
    for x0, z0, x1, z1 in ((0.1, 3.8, 0.55, 12.2), (15.45, 3.8, 15.9, 12.2), (3.8, 0.1, 12.2, 0.55), (3.8, 15.45, 12.2, 15.9)):
        els.append(box([x0, LOADING_ARM_RAIL_BOTTOM_Y - 0.2, z0], [x1, LOADING_ARM_RAIL_TOP_Y, z1], socket))
    # Twin hanger cheeks
    for cx0, cx1 in ((2.0, 3.4), (12.6, 14.0)):
        els.append(box([cx0, 6.0, 3.0], [cx1, 14.55, 13.0], iron_all([1.0, 1.0, 3.0, 15.0])))
    # Flanged rope drum (x axis): iron flanges + rope-wound core
    for fx0, fx1 in ((3.45, 4.45), (11.55, 12.55)):
        els.append(box([fx0, 8.0, 4.0], [fx1, 14.0, 12.0], iron_all([2.0, 2.0, 14.0, 14.0])))
    els.append(box(
        [4.5, 8.6, 4.6], [11.5, 13.4, 11.4],
        {
            **{f: face('drum', [1.0, 0.0, 15.0, 16.0]) for f in ('north', 'south', 'up', 'down')},
            'west': face('drum', [0.0, 0.0, 1.0, 16.0]),
            'east': face('drum', [15.0, 0.0, 16.0, 16.0]),
        },
    ))
    # East spur gear (outside the east cheek) and west gear-motor housing
    els.append(box(
        [14.05, 8.0, 4.5], [15.4, 14.0, 11.5],
        {f: face('brass', [8.0, 0.0, 16.0, 10.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [0.6, 8.4, 5.0], [1.95, 13.6, 11.0],
        {f: face('brass', [0.0, 0.0, 8.0, 16.0]) for f in ALL_FACES},
    ))
    # Lower crosshead tying the cheeks, with a brass terminal box under it (no rope leaves the housing: it hangs
    # from the trolley)
    els.append(box([3.45, 6.0, 5.0], [12.55, 7.4, 11.0], iron_all([1.0, 1.0, 15.0, 4.0])))
    els.append(box(
        [5.6, 4.4, 6.2], [10.4, 5.95, 9.8],
        {f: face('brass', [0.0, 0.0, 8.0, 6.0]) for f in ALL_FACES},
    ))
    # Warning lamps on the north and south edges under the plate (lit while working)
    for lz0, lz1 in ((2.0, 2.9), (13.1, 14.0)):
        els.append(box(
            [5.8, 12.4, lz0], [10.2, 14.5, lz1],
            {f: face('brass', [8.0, 10.0, 16.0, 16.0]) for f in ALL_FACES},
            shade=not working,
        ))

    suffix = '_working' if working else ''
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/loading_arm_iron',
            'iron': 'mcyukkuri:block/loading_arm_iron',
            'drum': 'mcyukkuri:block/loading_arm_drum' + suffix,
            'brass': 'mcyukkuri:block/loading_arm_brass' + suffix,
        },
        'elements': els,
    }


LOADING_ARM_RAIL_SHAPES = {
    # shape: (model, blockstate y); each base model is built for the first shape of its group, y turns clockwise.
    'east_west': ('loading_arm_rail', 0), 'north_south': ('loading_arm_rail', 90),
    'end_north': ('loading_arm_rail_end', 0), 'end_east': ('loading_arm_rail_end', 90),
    'end_south': ('loading_arm_rail_end', 180), 'end_west': ('loading_arm_rail_end', 270),
    'north_east': ('loading_arm_rail_corner', 0), 'south_east': ('loading_arm_rail_corner', 90),
    'south_west': ('loading_arm_rail_corner', 180), 'north_west': ('loading_arm_rail_corner', 270),
    'tee_north': ('loading_arm_rail_tee', 0), 'tee_east': ('loading_arm_rail_tee', 90),
    'tee_south': ('loading_arm_rail_tee', 180), 'tee_west': ('loading_arm_rail_tee', 270),
    'cross': ('loading_arm_rail_cross', 0),
}
# Turntable section half length (px): its corner sweeps sqrt(6.8^2 + 4^2) = 7.89 < 8.05 (neighbour beam end).
LOADING_ARM_TURNTABLE_HALF = 6.8
# Ceiling bearing of junction shapes; the turntable section's top flange stops 0.05 under it.
LOADING_ARM_BEARING_Y = 15.25


def _turn_xz(el: dict) -> dict:
    """Swap x and z of an element (up / down textures turned 90 so the grain follows the new axis)."""
    out = _transpose_element(el)
    for f in ('up', 'down'):
        if f in out['faces']:
            out['faces'][f]['rotation'] = 90
    return out


def _rail_beam(a: float, b: float, top: float = LOADING_ARM_RAIL_TOP_Y, along_z: bool = False) -> list[dict]:
    """I-beam between a and b along x (or z): top flange, web, bottom flange, both ends capped."""
    tread, bottom = LOADING_ARM_RAIL_TREAD_Y, LOADING_ARM_RAIL_BOTTOM_Y
    web_hi = LOADING_ARM_RAIL_TOP_Y - 1.5

    def flange(y0, y1):
        return box([a, y0, 4.0], [b, y1, 12.0], {
            'north': face('rail', [a, 0.0, b, y1 - y0]), 'south': face('rail', [a, 0.0, b, y1 - y0]),
            'up': face('rail', [a, 4.0, b, 12.0]), 'down': face('rail', [a, 12.0, b, 16.0]),
            'west': face('rail', [4.0, 4.0, 12.0, 4.0 + (y1 - y0)]), 'east': face('rail', [4.0, 4.0, 12.0, 4.0 + (y1 - y0)]),
        })
    els = [
        flange(web_hi, top),
        box([a, tread, 7.2], [b, web_hi, 8.8], {
            'north': face('rail', [a, 4.0, b, 12.0]), 'south': face('rail', [a, 4.0, b, 12.0]),
            'west': face('rail', [7.0, 4.0, 9.0, 6.0]), 'east': face('rail', [7.0, 4.0, 9.0, 6.0]),
        }),
        flange(bottom, tread),
    ]
    return [_turn_xz(e) for e in els] if along_z else els


def _rail_model(texture_keys: tuple[str, ...], els: list[dict]) -> dict:
    textures = {'particle': 'mcyukkuri:block/loading_arm_rail', 'rail': 'mcyukkuri:block/loading_arm_rail'}
    if 'iron' in texture_keys:
        textures['iron'] = 'mcyukkuri:block/loading_arm_iron'
    if 'brass' in texture_keys:
        textures['brass'] = 'mcyukkuri:block/loading_arm_brass'
    return {'parent': 'minecraft:block/block', 'render_type': 'minecraft:cutout', 'textures': textures, 'elements': els}


def loading_arm_rail_model() -> dict:
    """Straight overhead I-beam along x (east_west), inset 0.05 from the block ends: neighbours meet at a seam."""
    return _rail_model((), _rail_beam(0.05, 15.95))


def loading_arm_rail_end_model() -> dict:
    """End stop connected to the north: beam from the north edge to z 14.5, iron stop plate, two brass buffers on the
    wheel lines (a trolley centred on the block clears them by 0.5)."""
    els = _rail_beam(0.05, 14.5, along_z=True)
    els.append(box([4.0, 11.0, 14.55], [12.0, LOADING_ARM_RAIL_TOP_Y, 15.5],
                   {f: face('iron', [1.0, 1.0, 15.0, 15.0]) for f in ALL_FACES}))
    for bx0, bx1 in ((5.2, 6.8), (9.2, 10.8)):
        els.append(box([bx0, 12.6, 13.5], [bx1, 14.0, 14.45], {f: face('brass', [8.0, 10.0, 16.0, 16.0]) for f in ALL_FACES}))
    return _rail_model(('iron', 'brass'), els)


def _junction_model(sides: tuple[str, ...]) -> dict:
    """Junction cell: ceiling bearing the turntable section hangs from (drawn by the renderer) and an iron ceiling strap
    toward each connected side. Everything sits at y >= LOADING_ARM_BEARING_Y, above the swept turntable and trolley."""
    lo, hi = 3.5, 12.5
    els = [box([lo, LOADING_ARM_BEARING_Y, lo], [hi, LOADING_ARM_RAIL_TOP_Y, hi], {
        **{f: face('brass', [0.0, 0.0, 8.0, 0.65]) for f in SIDE_FACES},
        'up': face('iron', [2.0, 2.0, 14.0, 14.0]), 'down': face('iron', [2.0, 2.0, 14.0, 14.0]),
    })]
    strap = {f: face('iron', [1.0, 1.0, 15.0, 3.0]) for f in ALL_FACES}
    spans = {'north': ([6.5, 0.05], [9.5, lo - 0.05]), 'south': ([6.5, hi + 0.05], [9.5, 15.95]),
             'west': ([0.05, 6.5], [lo - 0.05, 9.5]), 'east': ([hi + 0.05, 6.5], [15.95, 9.5])}
    for side in sides:
        (x0, z0), (x1, z1) = spans[side]
        els.append(box([x0, LOADING_ARM_BEARING_Y + 0.05, z0], [x1, LOADING_ARM_RAIL_TOP_Y, z1], strap))
    return _rail_model(('iron', 'brass'), els)


def loading_arm_rail_turntable_model() -> dict:
    """Entity-drawn rotating I-beam section for junction cells (rest along x, pivot (8, 8)); same tread as the rail,
    top flange thinned to stop 0.05 under the ceiling bearing."""
    h = LOADING_ARM_TURNTABLE_HALF
    return _rail_model((), _rail_beam(8.0 - h, 8.0 + h, top=LOADING_ARM_BEARING_Y - 0.05))


def loading_arm_trolley_model() -> dict:
    """Entity-drawn carriage in rail block space (rail along x): four wheels on the bottom flange either side of the
    web, side plates outside the flange, hoist drum (z axis) between them, south gear, north motor, rope sheave."""
    iron_all = lambda uv: {f: face('iron', uv) for f in ALL_FACES}
    els: list[dict] = []
    tread = LOADING_ARM_RAIL_TREAD_Y
    # Wheels on the bottom flange (0.05 above the tread, 0.1 clear of the web), axle stubs to the side plates
    for wx0, wx1 in ((3.0, 5.6), (10.4, 13.0)):
        for wz0, wz1, az0, az1 in ((5.0, 7.1, 3.9, 5.0), (8.9, 11.0, 11.0, 12.1)):
            els.append(box([wx0, tread + 0.05, wz0], [wx1, tread + 1.9, wz1], {
                **{f: face('drum', [0.0, 4.0, 16.0, 8.0]) for f in ('up', 'down', 'west', 'east')},
                **{f: face('brass', [8.0, 0.0, 16.0, 6.0]) for f in ('north', 'south')},
            }))
            ax = 0.5 * (wx0 + wx1)
            els.append(box([ax - 0.45, tread + 0.6, az0], [ax + 0.45, tread + 1.3, az1],
                           {f: face('iron', [1.0, 1.0, 3.0, 3.0]) for f in ('up', 'down', 'west', 'east')}))
    # Side plates outside the flange, reaching from above the wheels down to the crosshead
    for pz0, pz1 in ((3.0, 3.9), (12.1, 13.0)):
        els.append(box([2.0, 4.4, pz0], [14.0, tread + 1.9, pz1], iron_all([1.0, 1.0, 15.0, 15.0])))
    # Hoist drum (z axis) under the flange: iron flanges + rope-wound core
    for fz0, fz1 in ((3.95, 4.95), (11.05, 12.05)):
        els.append(box([4.0, 5.8, fz0], [12.0, LOADING_ARM_RAIL_BOTTOM_Y - 0.1, fz1], iron_all([2.0, 2.0, 14.0, 14.0])))
    els.append(box([4.6, 6.4, 5.0], [11.4, 10.6, 11.0], {
        **{f: face('drum', [1.0, 0.0, 15.0, 16.0]) for f in ('west', 'east')},
        **{f: face('drum', [1.0, 0.0, 15.0, 16.0], 90) for f in ('up', 'down')},
    }))
    # South spur gear and north gear-motor outside the side plates
    els.append(box([5.0, 6.0, 13.05], [11.0, 11.0, 14.4], {f: face('brass', [8.0, 0.0, 16.0, 10.0]) for f in ALL_FACES}))
    els.append(box([5.0, 6.4, 1.6], [11.0, 10.6, 2.95], {f: face('brass', [0.0, 0.0, 8.0, 16.0]) for f in ALL_FACES}))
    # Crosshead tying the plates, rope run from the drum through it, brass sheave (rope leaves at TROLLEY_ROPE_Y)
    els.append(box([5.0, 4.4, 3.95], [11.0, 5.75, 12.05], iron_all([1.0, 1.0, 15.0, 4.0])))
    els.append(box([7.5, 5.8, 7.5], [8.5, 6.35, 8.5], {f: face('rope', [6.0, 0.0, 10.0, 2.0]) for f in SIDE_FACES}))
    els.append(box([6.8, LOADING_ARM_TROLLEY_ROPE_Y, 6.8], [9.2, 4.35, 9.2],
                   {f: face('brass', [8.0, 0.0, 16.0, 6.0]) for f in ALL_FACES}))
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/loading_arm_iron',
            'iron': 'mcyukkuri:block/loading_arm_iron',
            'drum': 'mcyukkuri:block/loading_arm_drum',
            'brass': 'mcyukkuri:block/loading_arm_brass',
            'rope': 'mcyukkuri:block/loading_arm_rope',
        },
        'elements': els,
    }


def _claw_prong(side: str, open_: bool) -> list[dict]:
    """One of four prongs. Local frame: r = outward offset from centre, t = tangential offset, y = up.

    Open: arm tilts 45 deg outward, finger hangs straight with a brass pad and inward tooth (tips about 0.9 apart).
    Closed: arm hangs straight, finger tilts 22.5 deg inward (claw about 0.5 wide).
    """
    axis = 'z' if side in ('east', 'west') else 'x'
    out_sign = 1 if side in ('east', 'south') else -1
    # + angle about z moves an element's bottom toward +x; + angle about x moves it toward -z.
    outward = out_sign if axis == 'z' else -out_sign

    def el(r0, r1, y0, y1, tex, uv, rot=None, skip=()):
        lo, hi = (8 + r0, 8 + r1) if out_sign > 0 else (8 - r1, 8 - r0)
        t0, t1 = 7.3, 8.7
        a, b = ([lo, y0, t0], [hi, y1, t1]) if axis == 'z' else ([t0, y0, lo], [t1, y1, hi])
        e = box(a, b, {f: face(tex, uv) for f in ALL_FACES if f not in skip})
        if rot:
            (pr, py), angle = rot
            p = 8 + out_sign * pr
            origin = [p, py, 8.0] if axis == 'z' else [8.0, py, p]
            e['rotation'] = {'origin': [round(v, 4) for v in origin], 'axis': axis, 'angle': angle * outward}
        return e

    iron_uv = [1.0, 1.0, 3.0, 15.0]
    pivot_r, pivot_y = 3.3, 9.9
    els = []
    if open_:
        arm_len = 5.0
        els.append(el(2.6, 4.0, pivot_y - arm_len, pivot_y, 'iron', iron_uv, ((pivot_r, pivot_y), 45)))
        end_r = pivot_r + arm_len * 0.7071
        end_y = pivot_y - arm_len * 0.7071
        els.append(el(end_r - 0.85, end_r + 0.85, end_y - 0.6, end_y + 0.65, 'brass', [8.0, 0.0, 16.0, 6.0]))
        els.append(el(end_r - 0.7, end_r + 0.7, 1.0, end_y - 0.65, 'iron', iron_uv))
        els.append(el(end_r - 0.7, end_r + 0.7, 0.3, 0.95, 'brass', [8.0, 0.0, 16.0, 6.0]))
        els.append(el(end_r - 1.65, end_r - 0.75, 0.3, 1.3, 'brass', [8.0, 0.0, 16.0, 6.0]))
    else:
        els.append(el(2.6, 4.0, 5.3, pivot_y, 'iron', iron_uv))
        els.append(el(2.45, 4.15, 4.05, 5.25, 'brass', [8.0, 0.0, 16.0, 6.0]))
        els.append(el(2.6, 4.0, 1.35, 4.0, 'iron', iron_uv, ((pivot_r, 4.0), -22.5)))
        els.append(el(2.6, 4.0, 0.4, 1.3, 'brass', [8.0, 0.0, 16.0, 6.0], ((pivot_r, 4.0), -22.5)))
    return els


def arm_claw_model(open_: bool) -> dict:
    """Entity-drawn claw: brass rope eye on top (y = ARM_CLAW_ROPE_EYE_Y), iron hub, brass collar, four prongs."""
    els: list[dict] = [
        box([7.0, 14.6, 7.0], [9.0, 15.95, 9.0], {f: face('brass', [8.0, 0.0, 16.0, 6.0]) for f in ALL_FACES}),
        box([5.0, 11.0, 5.0], [11.0, 14.55, 11.0], {f: face('iron', [2.0, 2.0, 14.0, 14.0]) for f in ALL_FACES}),
        box([4.4, 10.0, 4.4], [11.6, 10.95, 11.6], {f: face('brass', [0.0, 0.0, 8.0, 16.0]) for f in ALL_FACES}),
    ]
    for side in ('north', 'east', 'south', 'west'):
        els.extend(_claw_prong(side, open_))
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/loading_arm_iron',
            'iron': 'mcyukkuri:block/loading_arm_iron',
            'brass': 'mcyukkuri:block/loading_arm_brass',
        },
        'elements': els,
    }


# ====================================================================================================
# Export, Manifest & Validation
# ====================================================================================================

def _encode_json(data: dict) -> bytes:
    return (json.dumps(data, ensure_ascii=False, indent=2) + '\n').encode('utf-8')


def _encode_png(im: Image.Image) -> bytes:
    buf = io.BytesIO()
    im.save(buf, format='PNG', optimize=True)
    return buf.getvalue()


def collect_outputs() -> dict[Path, bytes]:
    """Build deterministic byte payloads for all snapshot and runtime outputs of the factory machines."""
    files: dict[Path, bytes] = {}

    # 1. Textures + .mcmeta (snapshot + runtime, preserving equivalent PNG encodings)
    textures = {
        **brood_restraint_textures(),
        **chiller_textures(),
        **press_vat_textures(),
        **dry_brush_cleaner_textures(),
        **auto_shaver_textures(),
        **trauma_chamber_textures(),
        **loading_arm_textures(),
    }
    for name, im in textures.items():
        raw_png = _encode_png(im)
        snap_path = SNAPSHOT_TEXTURES / f'{name}.png'
        run_path = RUNTIME_ASSETS / 'textures/block' / f'{name}.png'
        files[snap_path] = preserve_equivalent_png(snap_path, raw_png)
        files[run_path] = preserve_equivalent_png(run_path, raw_png)
        if im.height > 16:
            mcmeta = _encode_json({'animation': {'frametime': 2}})
            files[SNAPSHOT_TEXTURES / f'{name}.png.mcmeta'] = mcmeta
            files[RUNTIME_ASSETS / 'textures/block' / f'{name}.png.mcmeta'] = mcmeta

    # 2. brood_restraint models, blockstate, item model
    restraint_variants = {}
    for occupied in (False, True):
        model_name = 'brood_restraint' + ('_occupied' if occupied else '')
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(
            brood_restraint_model(occupied)
        )
        for facing, angle in HEADINGS:
            key = f'facing={facing},occupied={str(occupied).lower()}'
            restraint_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    files[RUNTIME_ASSETS / 'blockstates/brood_restraint.json'] = _encode_json({'variants': restraint_variants})
    files[RUNTIME_ASSETS / 'models/item/brood_restraint.json'] = _encode_json(
        {'parent': 'mcyukkuri:block/brood_restraint'}
    )

    # 3. stasis_chiller models, blockstate, item model
    chiller_variants = {}
    for active in (False, True):
        model_name = 'stasis_chiller' + ('_active' if active else '')
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(
            chiller_model(active)
        )
        for facing, angle in HEADINGS:
            key = f'active={str(active).lower()},facing={facing}'
            chiller_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    files[RUNTIME_ASSETS / 'blockstates/stasis_chiller.json'] = _encode_json({'variants': chiller_variants})
    files[RUNTIME_ASSETS / 'models/item/stasis_chiller.json'] = _encode_json(
        {'parent': 'mcyukkuri:block/stasis_chiller'}
    )

    # 4. press_vat world models, blockstate, miniature item model, item dispatch
    vat_variants = {}
    for part in ('nw', 'ne', 'sw', 'se'):
        for stage in (0, 1, 2):
            model_name = f'press_vat_{part}_stage{stage}'
            files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(
                press_vat_model(part, stage)
            )
            vat_variants[f'part={part},stage={stage}'] = {'model': f'mcyukkuri:block/{model_name}'}
    files[RUNTIME_ASSETS / 'models/block/press_vat_item.json'] = _encode_json(press_vat_item_model())
    files[RUNTIME_ASSETS / 'blockstates/press_vat.json'] = _encode_json({'variants': vat_variants})
    files[RUNTIME_ASSETS / 'models/item/press_vat.json'] = _encode_json(
        {'parent': 'mcyukkuri:block/press_vat_item'}
    )

    # 5. dry_brush_cleaner & auto_shaver models, blockstates, item models
    for block_id, model_fn in (
        ('dry_brush_cleaner', dry_brush_cleaner_model),
        ('auto_shaver', auto_shaver_model),
    ):
        variants = {}
        for active in (False, True):
            model_name = block_id + ('_active' if active else '')
            files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(model_fn(active))
            for facing, angle in HEADINGS:
                key = f'active={str(active).lower()},facing={facing}'
                variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
        files[RUNTIME_ASSETS / 'blockstates' / f'{block_id}.json'] = _encode_json({'variants': variants})
        files[RUNTIME_ASSETS / 'models/item' / f'{block_id}.json'] = _encode_json(
            {'parent': f'mcyukkuri:block/{block_id}'}
        )

    # 6. trauma_chamber models, blockstate, item model
    trauma_variants = {}
    for stage in (0, 1, 2):
        model_name = f'trauma_chamber_stage{stage}'
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(
            trauma_chamber_model(stage)
        )
        for facing, angle in HEADINGS:
            key = f'facing={facing},stage={stage}'
            trauma_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    files[RUNTIME_ASSETS / 'blockstates/trauma_chamber.json'] = _encode_json({'variants': trauma_variants})
    files[RUNTIME_ASSETS / 'models/item/trauma_chamber.json'] = _encode_json(
        {'parent': 'mcyukkuri:block/trauma_chamber_stage0'}
    )

    # 7. loading_arm and loading_arm_rail models, blockstates, item models; loading_arm_trolley and arm_claw
    #    open/closed models (entity-drawn, no blockstate)
    arm_variants = {}
    for working in (False, True):
        model_name = 'loading_arm' + ('_working' if working else '')
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(loading_arm_model(working))
        arm_variants[f'working={str(working).lower()}'] = {'model': f'mcyukkuri:block/{model_name}'}
    files[RUNTIME_ASSETS / 'blockstates/loading_arm.json'] = _encode_json({'variants': arm_variants})
    files[RUNTIME_ASSETS / 'models/item/loading_arm.json'] = _encode_json({'parent': 'mcyukkuri:block/loading_arm'})
    rail_models = {
        'loading_arm_rail': loading_arm_rail_model(),
        'loading_arm_rail_end': loading_arm_rail_end_model(),
        'loading_arm_rail_corner': _junction_model(('north', 'east')),
        'loading_arm_rail_tee': _junction_model(('north', 'east', 'west')),
        'loading_arm_rail_cross': _junction_model(('north', 'east', 'south', 'west')),
        'loading_arm_rail_turntable': loading_arm_rail_turntable_model(),
    }
    for model_name, model in rail_models.items():
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(model)
    rail_variants = {}
    for shape, (model_name, turn) in LOADING_ARM_RAIL_SHAPES.items():
        rail_variants[f'shape={shape}'] = {'model': f'mcyukkuri:block/{model_name}', **({'y': turn} if turn else {})}
    files[RUNTIME_ASSETS / 'blockstates/loading_arm_rail.json'] = _encode_json({'variants': rail_variants})
    files[RUNTIME_ASSETS / 'models/item/loading_arm_rail.json'] = _encode_json({'parent': 'mcyukkuri:block/loading_arm_rail'})
    files[RUNTIME_ASSETS / 'models/block/loading_arm_trolley.json'] = _encode_json(loading_arm_trolley_model())
    for open_ in (True, False):
        model_name = 'arm_claw_open' if open_ else 'arm_claw_closed'
        files[RUNTIME_ASSETS / 'models/block' / f'{model_name}.json'] = _encode_json(arm_claw_model(open_))

    # 8. Empty survival loot tables (plant-only non-harvestable blocks)
    empty_loot = _encode_json({'type': 'minecraft:block', 'pools': []})
    for block_id in BLOCK_IDS:
        files[RUNTIME_DATA / f'loot_table/blocks/{block_id}.json'] = empty_loot

    return files


def _input_paths() -> list[Path]:
    return [Path(__file__).resolve()]


def build_manifest(asset_files: dict[Path, bytes], previous: dict | None = None) -> bytes:
    prev = previous or {}
    inputs = {p: p.read_bytes() for p in _input_paths()}
    manifest = {
        'status': 'promoted_from_milestone_1',
        'source': 'art/props/factory-machines/build.py',
        'blocks': [f'mcyukkuri:{bid}' for bid in BLOCK_IDS],
        'inputs': fingerprints(ROOT, dict(sorted(inputs.items())), prev.get('inputs', {})),
        'outputs': fingerprints(ROOT, dict(sorted(asset_files.items())), prev.get('outputs', {})),
    }
    return _encode_json(manifest)


def check_meshes() -> list[str]:
    """Validate all factory-machine block models (including `press_vat_item`) and item parents."""
    issues: list[str] = []
    eps = 1e-4

    model_paths = [RUNTIME_ASSETS / 'models/block' / f'{name}.json' for name in EXPECTED_BLOCK_MODELS]
    for path in model_paths:
        if not path.is_file():
            issues.append(f'Missing block model: {path.relative_to(ROOT).as_posix()}')
            continue
        data = json.loads(path.read_text(encoding='utf-8'))
        elements = data.get('elements', [])
        textures = data.get('textures', {})
        face_records = []
        is_vat_world = path.stem.startswith('press_vat_') and path.stem != 'press_vat_item'

        if 'particle' not in textures:
            issues.append(f'{path.name}: missing particle texture')

        for idx, el in enumerate(elements):
            a = el['from']
            b = el['to']
            is_flat_mist = any(abs(b[k] - a[k]) < eps for k in range(3))

            for axis, label in enumerate(('x', 'y', 'z')):
                lo_bound = -12.0 if (path.stem in ('dry_brush_cleaner_active', 'auto_shaver_active') and axis == 1) else 0.0
                hi_bound = 24.0 if (is_vat_world and axis == 1) else 16.0
                if a[axis] < lo_bound - eps or b[axis] > hi_bound + eps or a[axis] > b[axis] + eps:
                    issues.append(f'{path.name} #{idx}: {label} out of [{lo_bound:g},{hi_bound:g}]: {a[axis]}..{b[axis]}')

            # Rule 1: Zero y=0 down faces
            if abs(a[1]) < eps and 'down' in el['faces']:
                issues.append(f'{path.name} #{idx}: forbidden y=0 down face')

            for fname, fdata in el['faces'].items():
                # Rule 4: UV within [0, 16] and non-degenerate
                uv = fdata.get('uv')
                if uv is None or len(uv) != 4:
                    issues.append(f'{path.name} #{idx}/{fname}: missing UV')
                else:
                    u0, v0, u1, v1 = uv
                    if not (0.0 - eps <= u0 <= 16.0 + eps and 0.0 - eps <= u1 <= 16.0 + eps
                            and 0.0 - eps <= v0 <= 16.0 + eps and 0.0 - eps <= v1 <= 16.0 + eps):
                        issues.append(f'{path.name} #{idx}/{fname}: UV out of [0,16]: {uv}')
                    if not is_flat_mist and (abs(u1 - u0) < eps or abs(v1 - v0) < eps):
                        issues.append(f'{path.name} #{idx}/{fname}: degenerate UV {uv}')

                tex_ref = fdata.get('texture', '')
                if not tex_ref.startswith('#') or tex_ref[1:] not in textures:
                    issues.append(f'{path.name} #{idx}/{fname}: unresolved texture {tex_ref}')
                else:
                    tex_id = textures[tex_ref[1:]].split(':', 1)[-1]
                    if not (RUNTIME_ASSETS / 'textures' / f'{tex_id}.png').is_file():
                        issues.append(f'{path.name} #{idx}/{fname}: missing texture PNG {tex_id}.png')

                axis, high = FACE_AXIS[fname]
                plane = (b if high else a)[axis]
                rect = [(a[k], b[k]) for k in range(3) if k != axis]
                face_records.append((idx, fname, axis, FACE_SIGN[fname], plane, rect))

        # Rule 2 & 3: No coplanar overlapping faces and adjacent touching separation >= 0.05
        for (i1, fn1, ax1, sg1, p1, r1), (i2, fn2, ax2, sg2, p2, r2) in combinations(face_records, 2):
            if i1 == i2 or ax1 != ax2:
                continue
            ov_u = max(r1[0][0], r2[0][0]) < min(r1[0][1], r2[0][1]) - eps
            ov_v = max(r1[1][0], r2[1][0]) < min(r1[1][1], r2[1][1]) - eps
            if not (ov_u and ov_v):
                continue
            dist = abs(p1 - p2)
            if dist < eps:
                issues.append(f'{path.name} #{i1}/{fn1} vs #{i2}/{fn2}: coplanar overlapping faces at axis {ax1}={p1}')
            elif sg1 == sg2 and dist < 0.05 - 1e-6:
                issues.append(f'{path.name} #{i1}/{fn1} vs #{i2}/{fn2}: z-fight inset < 0.05 (dist={dist:.4f})')

        # 3D element intersection check
        for (i1, e1), (i2, e2) in combinations(enumerate(elements), 2):
            if all(max(e1['from'][k], e2['from'][k]) < min(e1['to'][k], e2['to'][k]) - eps for k in range(3)):
                issues.append(f'{path.name} #{i1} vs #{i2}: intersecting element volumes')

    for block_id in BLOCK_IDS:
        item_path = RUNTIME_ASSETS / 'models/item' / f'{block_id}.json'
        if not item_path.is_file():
            issues.append(f'Missing item model: {item_path.relative_to(ROOT).as_posix()}')
            continue
        item_data = json.loads(item_path.read_text(encoding='utf-8'))
        parent = item_data.get('parent', '')
        if not parent.startswith('mcyukkuri:block/'):
            issues.append(f'{item_path.name}: unexpected parent {parent!r}')
        else:
            parent_stem = parent.split('/', 1)[1]
            if parent_stem not in EXPECTED_BLOCK_MODELS:
                issues.append(f'{item_path.name}: parent {parent!r} not in EXPECTED_BLOCK_MODELS')

    if issues:
        raise AssertionError('\n'.join(issues))
    return issues


def _matches_output_bytes(path: Path, expected: bytes) -> bool:
    if path.suffix in TEXT_SUFFIXES:
        return path.is_file() and path.read_bytes().replace(b'\r\n', b'\n') == expected.replace(b'\r\n', b'\n')
    return check_output(path, expected)


def _matches_recorded_digest(path: Path, recorded: str) -> bool:
    if not path.is_file():
        return False
    data = path.read_bytes()
    if path.suffix in TEXT_SUFFIXES:
        return matches_model_fingerprint(data, recorded)
    return hashlib.sha256(data).hexdigest() == recorded


def export() -> dict[str, list[str] | str]:
    """Write all snapshot textures, runtime resources, loot tables, and manifest.json, then run check_meshes()."""
    previous = provenance(MANIFEST_PATH)
    asset_files = collect_outputs()
    for path, data in asset_files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)

    manifest_bytes = build_manifest(asset_files, previous)
    MANIFEST_PATH.parent.mkdir(parents=True, exist_ok=True)
    MANIFEST_PATH.write_bytes(manifest_bytes)

    check_meshes()

    summary: dict[str, list[str] | str] = {
        'snapshot_textures': [],
        'snapshot_mcmeta': [],
        'textures': [],
        'mcmeta': [],
        'models': [],
        'item_models': [],
        'blockstates': [],
        'loot_tables': [],
        'manifest': str(MANIFEST_PATH),
    }
    for path in sorted(asset_files):
        rel = path.relative_to(ROOT).as_posix()
        if path.is_relative_to(SNAPSHOT_TEXTURES):
            key = 'snapshot_mcmeta' if path.suffix == '.mcmeta' else 'snapshot_textures'
        elif '/textures/block/' in rel:
            key = 'mcmeta' if path.suffix == '.mcmeta' else 'textures'
        elif '/models/block/' in rel:
            key = 'models'
        elif '/models/item/' in rel:
            key = 'item_models'
        elif '/blockstates/' in rel:
            key = 'blockstates'
        elif '/loot_table/blocks/' in rel:
            key = 'loot_tables'
        else:
            continue
        summary[key].append(str(path))
    return summary


def check() -> tuple[int, int]:
    """Read-only verification of all outputs, manifest.json fingerprints, and block meshes."""
    errors: list[str] = []
    asset_files = collect_outputs()

    # 1. Verify no factory_conveyor artifacts are shipped under runtime resources
    conveyor_paths = [
        *RUNTIME_ASSETS.glob('**/*factory_conveyor*'),
        *RUNTIME_DATA.glob('**/*factory_conveyor*'),
        *SNAPSHOT_TEXTURES.glob('*factory_conveyor*'),
    ]
    for p in sorted(conveyor_paths):
        errors.append(f'Forbidden conveyor artifact present: {p.relative_to(ROOT).as_posix()}')

    # 2. Verify all generated outputs match disk (LF/CRLF-tolerant for JSON/text)
    for path, expected in sorted(asset_files.items()):
        if not _matches_output_bytes(path, expected):
            errors.append(f'Output mismatch: {path.relative_to(ROOT).as_posix()}')

    # 3. Verify manifest.json inputs & outputs SHA-256 fingerprints
    if not MANIFEST_PATH.is_file():
        errors.append(f'Missing manifest: {MANIFEST_PATH.relative_to(ROOT).as_posix()}')
    else:
        manifest = json.loads(MANIFEST_PATH.read_text(encoding='utf-8'))
        expected_inputs = {p.relative_to(ROOT).as_posix() for p in _input_paths()}
        recorded_inputs = manifest.get('inputs', {})
        if set(recorded_inputs) != expected_inputs:
            errors.append(f'Manifest inputs key mismatch: {sorted(recorded_inputs)} vs {sorted(expected_inputs)}')
        for rel, digest in sorted(recorded_inputs.items()):
            if not _matches_recorded_digest(ROOT / rel, digest):
                errors.append(f'Input fingerprint mismatch: {rel}')

        expected_outputs = {p.relative_to(ROOT).as_posix() for p in asset_files}
        recorded_outputs = manifest.get('outputs', {})
        if set(recorded_outputs) != expected_outputs:
            errors.append('Manifest outputs key mismatch')
        for rel, digest in sorted(recorded_outputs.items()):
            if not _matches_recorded_digest(ROOT / rel, digest):
                errors.append(f'Output fingerprint mismatch: {rel}')

    # 4. Run mesh validation on all block models (including press_vat_item) and item models
    try:
        check_meshes()
    except AssertionError as exc:
        errors.append(f'Mesh validation failed: {exc}')

    if errors:
        raise SystemExit('\n'.join(errors))
    return len(asset_files), len(EXPECTED_BLOCK_MODELS)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true', help='Read-only verification against manifest and mesh rules')
    args = parser.parse_args()
    if args.check:
        n_files, n_models = check()
        print(f'OK (--check): {n_files} outputs match manifest.json, {n_models} block models pass mesh checks')
        return 0
    summary = export()
    total = sum(len(v) for v in summary.values() if isinstance(v, list))
    print(
        f"OK: exported {total} files "
        f"(snapshots={len(summary['snapshot_textures'])}+{len(summary['snapshot_mcmeta'])}, "
        f"textures={len(summary['textures'])}+{len(summary['mcmeta'])}, "
        f"block_models={len(summary['models'])}, "
        f"item_models={len(summary['item_models'])}, "
        f"blockstates={len(summary['blockstates'])}, "
        f"loot_tables={len(summary['loot_tables'])}); 0 mesh issues"
    )
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
