"""Pre-modern 16x16 vanilla-density block models, textures, and blockstates for the redesigned Yukkuri Processing Plant.

Generates 4 machine block families under `factory_studies/assets/mcyukkuri/`:
1. `mcyukkuri:factory_conveyor`  (facing=north|east|south|west, running=false|true, mode=straight|station)
2. `mcyukkuri:brood_restraint`   (facing=north|east|south|west, occupied=false|true)
3. `mcyukkuri:stasis_chiller`    (facing=north|east|south|west, active=false|true)
4. `mcyukkuri:press_vat`         (part=nw|ne|sw|se, stage=0|1|2)

All color ramps match `standards/yukkuri-library/drafts/operation-tools/icons.py` and
`standards/yukkuri-library/drafts/care-props/supplies.py`.
"""
from __future__ import annotations

from itertools import combinations
from pathlib import Path
import json
import zlib

import numpy as np
from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ASSETS = HERE / 'assets/mcyukkuri'

HEADINGS = (('north', 0), ('east', 90), ('south', 180), ('west', 270))
SIDE_FACES = ('north', 'south', 'east', 'west')
ALL_FACES = ('north', 'south', 'east', 'west', 'up', 'down')
FACE_AXIS = {'west': (0, 0), 'east': (0, 1), 'down': (1, 0), 'up': (1, 1), 'north': (2, 0), 'south': (2, 1)}
FACE_SIGN = {'west': -1, 'east': 1, 'down': -1, 'up': 1, 'north': -1, 'south': 1}
FACE_DIMS = {'north': (0, 1), 'south': (0, 1), 'east': (2, 1), 'west': (2, 1), 'up': (0, 2), 'down': (0, 2)}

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
FROST = ['#4c7ca8', '#78a9d1', '#a7d2f0', '#d6eefb', '#f0f9ff']
RAMUNE = ['#2e6e68', '#4f9c92', '#7ac8bc', '#ade5db']
EMERALD = ['#265c34', '#429452', '#78d47c', '#bdf5b5']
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


def auto_faces(a: tuple[float, float, float], b: tuple[float, float, float],
               tex_map: dict[str, str], uv_overrides: dict[str, list[float]] | None = None) -> dict[str, dict]:
    """Build faces using 1:1 local box sizing clamped to [0, 16] unless an explicit UV is provided."""
    uv_overrides = uv_overrides or {}
    out = {}
    for d, tex in tex_map.items():
        if d in uv_overrides:
            out[d] = face(tex, uv_overrides[d])
        else:
            i, j = FACE_DIMS[d]
            w = max(0.5, min(16.0, b[i] - a[i]))
            h = max(0.5, min(16.0, b[j] - a[j]))
            out[d] = face(tex, [0.0, 0.0, w, h])
    return out


# ====================================================================================================
# 1. mcyukkuri:factory_conveyor
# ====================================================================================================

def conveyor_textures() -> dict[str, Image.Image]:
    """Dark riveted slate/rubber belt with north-pointing brass-tanned V-chevrons + oak/iron trestle."""
    R = ramp(DRUM)
    B = ramp(BRASS)
    W = ramp(WOOD)
    I = ramp(IRON)
    E = ramp(EMERALD)

    # Belt top (16x16 static + 16x128 8-frame running north)
    belt = new_tex(16, 16, DRUM[1])
    bp = belt.load()
    for y in range(16):
        for x in range(16):
            r = noise(x, y, 'belt_rubber')
            if r < 0.16:
                bp[x, y] = R[0]
            elif r > 0.86:
                bp[x, y] = R[2]
        bp[1, y] = R[0]
        bp[14, y] = R[0]
        bp[0, y] = R[0]
        bp[15, y] = R[0]

    # Raised brass-tanned V-chevrons pointing north (smaller v), period 8 px for seamless 8-frame scroll
    for r0 in (1, 9):
        for x in range(3, 13):
            vy = int(abs(x - 7.5))
            y_cleat = (r0 + vy) % 16
            y_shadow = (y_cleat + 1) % 16
            y_hi = (y_cleat - 1) % 16
            bp[x, y_shadow] = R[0]
            if x in (7, 8):
                bp[x, y_cleat] = B[3]
            elif x in (3, 12):
                bp[x, y_cleat] = B[0]
            else:
                bp[x, y_cleat] = B[2] if noise(x, r0, 'chevron') > 0.35 else B[1]
            # Rivet dots near cleat ends
            if x in (3, 12):
                bp[x, y_hi] = B[1]

    belt_running = Image.new('RGBA', (16, 16 * 8))
    arr = np.array(belt)
    for k in range(8):
        belt_running.paste(Image.fromarray(np.roll(arr, -k, axis=0)), (0, 16 * k))

    # Oak-and-wrought-iron trestle texture (16x16 packed regions)
    oak_iron = new_tex(16, 16)
    op = oak_iron.load()
    for y in range(16):
        for x in range(16):
            if y <= 5:
                # Side rail region (v=0..5): top iron lip (v=0..1), oak plank (v=2..4), lower iron flange (v=5)
                if y == 0:
                    op[x, y] = I[2] if x % 4 != 3 else I[3]
                elif y == 1:
                    op[x, y] = B[2] if x in (2, 7, 13) else I[1]
                elif y in (2, 3, 4):
                    streak = noise(0, y, 'rail_wood')
                    n = noise(x, y, 'rail_grain')
                    if y == 4 and x in (3, 12):
                        op[x, y] = B[1]
                    elif n < 0.14:
                        op[x, y] = W[0]
                    elif streak > 0.55 or y == 2:
                        op[x, y] = W[2] if n < 0.8 else W[3]
                    else:
                        op[x, y] = W[1]
                else:
                    op[x, y] = I[0] if x % 3 == 0 else I[1]
            elif y <= 9:
                # End roller drum (v=6..9): shaded iron cylinder with brass end bearings
                if x in (0, 1, 14, 15):
                    op[x, y] = B[2] if y in (7, 8) else B[0]
                elif y == 6:
                    op[x, y] = I[3] if x % 3 != 0 else I[2]
                elif y == 7:
                    op[x, y] = I[2] if noise(x, y, 'roller') > 0.2 else I[1]
                elif y == 8:
                    op[x, y] = I[1]
                else:
                    op[x, y] = I[0]
            else:
                # Legs (u=0..5, v=10..15) and iron cross-brace / under-deck (u=6..15, v=10..15)
                if x <= 5:
                    if y >= 14:
                        op[x, y] = I[1] if x % 2 == 0 else I[0]
                    elif x in (0, 5):
                        op[x, y] = W[0]
                    else:
                        op[x, y] = W[2] if (x == 1 and y % 2 == 0) else W[1]
                elif y <= 12:
                    if y == 11 and x in (7, 14):
                        op[x, y] = B[2]
                    elif y == 10:
                        op[x, y] = I[2]
                    elif y == 12:
                        op[x, y] = I[0]
                    else:
                        op[x, y] = I[1]
                else:
                    op[x, y] = W[0] if (x + y) % 5 == 0 else W[1]

    # Detail texture (16x16): lanterns (dull/lit), brass station stop-bar, under-deck plates
    detail = new_tex(16, 16)
    dp = detail.load()
    for y in range(16):
        for x in range(16):
            if x < 4 and y < 4:
                # Dull iron indicator (0..3, 0..3)
                border = x in (0, 3) or y in (0, 3)
                dp[x, y] = I[0] if border else R[1]
            elif 4 <= x < 8 and y < 4:
                # Lit emerald-brass indicator (4..7, 0..3)
                border = x in (4, 7) or y in (0, 3)
                if border:
                    dp[x, y] = B[1] if (x + y) % 2 else B[2]
                elif x == 5 and y == 1:
                    dp[x, y] = E[3]
                else:
                    dp[x, y] = E[2] if (x + y) % 2 else E[1]
            elif y in range(4, 8):
                # Brass station stop-bar & sensor tab (0..15, 4..7)
                if x in (0, 15) or y in (4, 7):
                    dp[x, y] = B[0]
                elif x in (2, 13):
                    dp[x, y] = I[2]
                elif y == 5:
                    dp[x, y] = B[3] if x % 4 != 0 else B[2]
                else:
                    dp[x, y] = B[2] if x % 3 != 0 else B[1]
            else:
                # Riveted iron plate (0..15, 8..15)
                if x % 4 == 1 and y % 4 == 9:
                    dp[x, y] = B[2]
                elif x in (0, 15) or y in (8, 15):
                    dp[x, y] = I[0]
                else:
                    dp[x, y] = I[1] if noise(x, y, 'plate') > 0.35 else I[2]

    return {
        'factory_conveyor_belt': belt,
        'factory_conveyor_belt_running': belt_running,
        'factory_conveyor_oak_iron': oak_iron,
        'factory_conveyor_detail': detail,
    }


def conveyor_model(running: bool, mode: str) -> dict:
    """North-facing conveyor with deck top at y=6.0, oak/iron trestle, rollers, lanterns, and optional station stop-bar."""
    els = []

    # 4 oak-and-iron trestle legs (y=0..4.5, NO y=0 down face, NO y=4.5 up face under bedplate/rails)
    for lx in (1.5, 12.5):
        for lz in (1.5, 12.5):
            els.append(box(
                [lx, 0.0, lz], [lx + 2.0, 4.5, lz + 2.0],
                sides_uv('frame', [0.0, 10.0, 2.0, 16.0]),
            ))

    # Lower wrought-iron cross-braces (y=1.2..2.4, inset 0.05 from legs)
    for bx in (2.0, 13.0):
        els.append(box(
            [bx, 1.2, 3.55], [bx + 1.0, 2.4, 12.45],
            {**sides_uv('frame', [6.0, 10.0, 15.0, 13.0], ('east', 'west')),
             'up': face('frame', [6.0, 10.0, 15.0, 11.0]),
             'down': face('frame', [6.0, 12.0, 15.0, 13.0])},
        ))
    for bz in (2.0, 13.0):
        els.append(box(
            [3.55, 1.2, bz], [12.45, 2.4, bz + 1.0],
            {**sides_uv('frame', [6.0, 10.0, 15.0, 13.0], ('north', 'south')),
             'up': face('frame', [6.0, 10.0, 15.0, 11.0]),
             'down': face('frame', [6.0, 12.0, 15.0, 13.0])},
        ))

    # Oak & iron bedplate under belt (y=4.5..5.2, inset 0.05 from rails and rollers)
    els.append(box(
        [1.45, 4.5, 1.55], [14.55, 5.2, 14.45],
        {
            'down': face('frame', [6.0, 13.0, 15.0, 16.0]),
            'north': face('frame', [6.0, 13.0, 15.0, 14.0]),
            'south': face('frame', [6.0, 13.0, 15.0, 14.0]),
        },
    ))

    # Top conveyor belt (deck surface y=6.0, gap 0.05 above bedplate y=5.2)
    els.append(box(
        [1.45, 5.25, 1.5], [14.55, 6.0, 14.5],
        {
            'up': face('belt', [1.45, 1.5, 14.55, 14.5]),
            'down': face('detail', [1.0, 9.0, 14.0, 15.0]),
            'north': face('belt', [1.45, 0.2, 14.55, 0.9]),
            'south': face('belt', [1.45, 0.2, 14.55, 0.9]),
        },
    ))

    # End roller drums (z=0..1.45 and z=14.55..16.0, y=4.4..5.95)
    for rz0, rz1 in ((0.0, 1.45), (14.55, 16.0)):
        els.append(box(
            [1.45, 4.4, rz0], [14.55, 5.95, rz1],
            {
                'north': face('frame', [0.0, 6.0, 16.0, 10.0]),
                'south': face('frame', [0.0, 6.0, 16.0, 10.0]),
                'up': face('frame', [0.0, 6.0, 16.0, 7.5]),
                'down': face('frame', [0.0, 8.5, 16.0, 10.0]),
            },
        ))

    # Left & right oak-and-iron side rails (x=0..1.4 and x=14.6..16.0, y=4.2..6.4)
    for rx0, rx1 in ((0.0, 1.4), (14.6, 16.0)):
        els.append(box(
            [rx0, 4.2, 0.0], [rx1, 6.4, 16.0],
            {
                'west': face('frame', [0.0, 0.0, 16.0, 6.0]),
                'east': face('frame', [0.0, 0.0, 16.0, 6.0]),
                'north': face('frame', [0.0, 0.0, 1.4, 6.0]),
                'south': face('frame', [0.0, 0.0, 1.4, 6.0]),
                'up': face('frame', [0.0, 0.0, 16.0, 1.4]),
                'down': face('frame', [0.0, 5.1, 16.0, 5.9]),
            },
        ))

    # Low rounded guide lips on top of rails (y=6.45..7.2, inset 0.15 in X, 0.1 in Z)
    for lx0, lx1 in ((0.15, 1.25), (14.75, 15.85)):
        els.append(box(
            [lx0, 6.45, 0.1], [lx1, 7.2, 15.9],
            {
                'west': face('frame', [0.0, 0.0, 16.0, 1.8]),
                'east': face('frame', [0.0, 0.0, 16.0, 1.8]),
                'north': face('frame', [0.0, 0.0, 1.1, 1.8]),
                'south': face('frame', [0.0, 0.0, 1.1, 1.8]),
                'up': face('frame', [0.0, 0.0, 16.0, 1.1]),
            },
        ))

    # Side indicator lantern dots (mounted outside rails at z=7.0..9.0, y=4.7..5.9, omitting inner rail-touching face)
    lamp_uv = [4.0, 0.0, 8.0, 4.0] if running else [0.0, 0.0, 4.0, 4.0]
    els.append(box(
        [-0.3, 4.7, 7.0], [-0.05, 5.9, 9.0],
        {f: face('detail', lamp_uv) for f in ('west', 'north', 'south', 'up', 'down')},
    ))
    els.append(box(
        [16.05, 4.7, 7.0], [16.3, 5.9, 9.0],
        {f: face('detail', lamp_uv) for f in ('east', 'north', 'south', 'up', 'down')},
    ))

    # Station mode: brass sensor tabs on rails + brass stop-bar lever on left rail + inner guide tabs
    if mode == 'station':
        for tx0, tx1 in ((0.2, 1.2), (14.8, 15.8)):
            els.append(box(
                [tx0, 7.25, 6.2], [tx1, 8.1, 9.8],
                {f: face('detail', [0.0, 4.0, 16.0, 8.0]) for f in ('west', 'east', 'north', 'south', 'up')},
            ))
        # Inner low brass station alignment tabs (y=6.05..6.85, keeping center x=2.2..13.8 clear at y=6.0)
        for gx0, gx1 in ((1.45, 2.2), (13.8, 14.55)):
            els.append(box(
                [gx0, 6.05, 2.2], [gx1, 6.85, 5.2],
                {f: face('detail', [0.0, 4.0, 16.0, 8.0]) for f in ('west', 'east', 'north', 'south', 'up')},
            ))
        # Brass stop-bar tab projecting along left rail
        els.append(box(
            [-0.35, 5.0, 3.2], [-0.05, 5.8, 6.4],
            {f: face('detail', [0.0, 4.0, 16.0, 8.0]) for f in ('west', 'north', 'south', 'up', 'down')},
        ))

    belt_tex = 'mcyukkuri:block/factory_conveyor_belt' + ('_running' if running else '')
    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/factory_conveyor_oak_iron',
            'belt': belt_tex,
            'frame': 'mcyukkuri:block/factory_conveyor_oak_iron',
            'detail': 'mcyukkuri:block/factory_conveyor_detail',
        },
        'elements': els,
    }


# ====================================================================================================
# 2. mcyukkuri:brood_restraint
# ====================================================================================================

def brood_restraint_textures() -> dict[str, Image.Image]:
    """Oak-and-iron stand, contoured plank cradle, padded leather bolsters, and corked glass OJ IV bottle."""
    W = ramp(WOOD)
    P = ramp(PLANK)
    I = ramp(IRON)
    B = ramp(BRASS)
    S = ramp(STRAP)
    L = ramp(LEATHER)
    G = ramp(GLASS)
    J = ramp(JUICE)
    C = ramp(CORK)
    rim_c = rgba(RIM)

    # Wood & wrought-iron atlas (16x16)
    wood_iron = new_tex(16, 16)
    wp = wood_iron.load()
    for y in range(16):
        for x in range(16):
            if y <= 5:
                # Heavy oak-and-iron stand frame (0..15, 0..5)
                if x <= 1 or x >= 14 or y == 5:
                    wp[x, y] = B[2] if (x in (1, 14) and y in (1, 4)) else (I[0] if y == 5 else I[1])
                elif y == 0:
                    wp[x, y] = W[3] if x % 4 != 3 else W[2]
                else:
                    wp[x, y] = W[0] if (x % 4 == 3 or noise(x, y, 'br_stand') < 0.12) else (W[2] if y == 2 else W[1])
            elif y <= 11:
                # Contoured pale oak cradle slats (0..15, 6..11)
                if x % 3 == 2:
                    wp[x, y] = P[0]
                elif y == 6:
                    wp[x, y] = P[3]
                elif y == 11:
                    wp[x, y] = P[1]
                else:
                    wp[x, y] = P[2] if noise(x, y, 'br_slat') > 0.35 else P[1]
            else:
                # Wrought-iron IV pole & legs (0..7, 12..15) + brass fittings (8..15, 12..15)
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
                # Tufted reddish-tan leather bolster (STRAP ramp)
                if x in (0, 15) or y in (0, 7):
                    lp[x, y] = S[0]
                elif x in (4, 11) and y in (2, 5):
                    lp[x, y] = B[2]
                elif y <= 2:
                    lp[x, y] = S[3] if noise(x, y, 'bolster') > 0.4 else S[2]
                else:
                    lp[x, y] = S[2] if noise(x, y, 'bolster2') > 0.5 else S[1]
            elif y <= 11:
                # Retaining leather strap with brass buckle at u=12..15
                if x >= 12:
                    lp[x, y] = B[0] if (x in (12, 15) or y in (8, 11)) else (B[3] if y == 9 else B[2])
                elif y in (8, 11):
                    lp[x, y] = S[0]
                elif y == 9 and x in (3, 6, 9):
                    lp[x, y] = S[0]
                else:
                    lp[x, y] = S[2] if y == 9 else S[1]
            else:
                # Dark tufted leather cushion seat (LEATHER ramp)
                if x in (0, 15) or y in (12, 15):
                    lp[x, y] = L[0]
                elif (x in (4, 11)) and y == 13:
                    lp[x, y] = L[0]
                else:
                    lp[x, y] = L[2] if noise(x, y, 'seat') > 0.45 else L[1]

    # Corked glass orange-juice drip bottle + drip tube + drop (16x16)
    bottle = new_tex(16, 16)
    bp = bottle.load()
    for y in range(16):
        for x in range(16):
            if x < 4 and y < 4:
                # Cork stopper (0..3, 0..3)
                bp[x, y] = C[0] if (x in (0, 3) or y == 0) else (C[2] if x == 1 else C[1])
            elif 4 <= x < 8 and y < 4:
                # Glass neck & rim (4..7, 0..3)
                if y == 0:
                    bp[x, y] = rim_c
                elif x in (4, 7):
                    bp[x, y] = G[0]
                elif x == 5:
                    bp[x, y] = G[3]
                else:
                    bp[x, y] = G[2]
            elif 8 <= x < 12 and y < 4:
                # Amber drip tube (8..11, 0..3)
                bp[x, y] = G[1] if x in (8, 11) else (J[3] if x == 9 else J[2])
            elif x >= 12 and y < 4:
                # Brass drip nozzle (12..15, 0..3)
                if y == 3 and x in (13, 14):
                    bp[x, y] = J[3]
                elif x in (12, 15) or y == 0:
                    bp[x, y] = B[0]
                else:
                    bp[x, y] = B[2] if x == 13 else B[1]
            elif x < 6 and 4 <= y < 12:
                # Glass bottle body with glowing orange juice (0..5, 4..11)
                if x in (0, 5) or y in (4, 11):
                    bp[x, y] = G[0]
                elif y == 5:
                    bp[x, y] = G[3] if x == 1 else G[2]
                elif y == 6:
                    bp[x, y] = G[2] if x == 1 else J[4]
                elif x == 1:
                    bp[x, y] = G[3] if y in (7, 8) else J[3]
                elif x == 4:
                    bp[x, y] = J[1]
                else:
                    bp[x, y] = J[3] if (x == 2 and y in (7, 8)) else J[2]
            elif 6 <= x < 12 and 4 <= y < 10:
                # Bottle cap / base (6..11, 4..9)
                border = x in (6, 11) or y in (4, 9)
                bp[x, y] = G[0] if border else (J[3] if x == 8 else J[2])
            elif x >= 12 and 4 <= y < 8:
                # Glowing amber drip drop (12..15, 4..7)
                if x in (12, 15) or y in (4, 7):
                    bp[x, y] = J[0]
                elif x == 13 and y == 5:
                    bp[x, y] = J[4]
                else:
                    bp[x, y] = J[2]
            else:
                bp[x, y] = J[1]

    return {
        'brood_restraint_wood_iron': wood_iron,
        'brood_restraint_leather': leather,
        'brood_restraint_bottle': bottle,
    }


def brood_restraint_model(occupied: bool) -> dict:
    """Upright 1-block brood cradle facing north (-z) with back-right IV pole & OJ drip bottle."""
    els = []

    # 4 corner legs (y=0..3.5, NO down face at y=0, NO up face under platform)
    for lx in (1.0, 12.5):
        for lz in (1.0, 12.5):
            els.append(box(
                [lx, 0.0, lz], [lx + 2.5, 3.5, lz + 2.5],
                sides_uv('wood_iron', [0.0, 12.0, 4.0, 16.0]),
            ))

    # Lower iron stretcher bars (y=1.1..2.1, inset 0.05 from legs)
    for sx in (1.7, 13.3):
        els.append(box(
            [sx, 1.1, 3.55], [sx + 1.0, 2.1, 12.45],
            {**sides_uv('wood_iron', [0.0, 12.0, 7.0, 15.0], ('east', 'west')),
             'up': face('wood_iron', [1.0, 12.0, 6.0, 13.0]),
             'down': face('wood_iron', [1.0, 14.0, 6.0, 15.0])},
        ))
    els.append(box(
        [3.55, 1.1, 13.3], [12.45, 2.1, 14.3],
        {**sides_uv('wood_iron', [0.0, 12.0, 7.0, 15.0], ('north', 'south')),
         'up': face('wood_iron', [1.0, 12.0, 6.0, 13.0]),
         'down': face('wood_iron', [1.0, 14.0, 6.0, 15.0])},
    ))

    # Heavy oak-and-iron stand platform (y=3.5..5.0)
    els.append(box(
        [0.5, 3.5, 0.5], [15.5, 5.0, 15.5],
        {
            **sides_uv('wood_iron', [0.0, 0.0, 16.0, 5.0]),
            'up': face('wood_iron', [2.0, 1.0, 14.0, 4.5]),
            'down': face('wood_iron', [2.0, 1.0, 14.0, 4.5]),
        },
    ))

    # Front brass clamp bar on stand (z=0.15..0.45, y=3.8..4.7, 0.05 gap from platform)
    els.append(box(
        [4.0, 3.8, 0.15], [12.0, 4.7, 0.45],
        {f: face('wood_iron', [8.0, 12.0, 16.0, 16.0]) for f in ('north', 'west', 'east', 'up', 'down')},
    ))

    # Seat cushion pad (y=5.05..6.2)
    els.append(box(
        [2.55, 5.05, 1.8], [11.95, 6.2, 13.45],
        {f: face('leather', [1.0, 12.0, 15.0, 15.5]) for f in ALL_FACES},
    ))

    # Back wooden cradle wall (south, z=13.5..15.0, y=5.05..10.6)
    els.append(box(
        [2.55, 5.05, 13.5], [13.45, 10.6, 15.0],
        {f: face('wood_iron', [0.0, 6.0, 15.0, 11.5]) for f in ALL_FACES},
    ))

    # Back leather bolster (z=12.0..13.45, y=6.25..10.2, stopping at x=11.95 clear of IV pole)
    els.append(box(
        [3.1, 6.25, 12.0], [11.95, 10.2, 13.45],
        {f: face('leather', [1.0, 0.0, 15.0, 7.5]) for f in ALL_FACES},
    ))

    # Left & right wooden cradle cheek walls (open at the north front)
    for wx0, wx1 in ((1.0, 2.5), (13.5, 15.0)):
        els.append(box(
            [wx0, 5.05, 3.5], [wx1, 10.0, 14.8],
            {f: face('wood_iron', [0.0, 6.0, 15.0, 11.5]) for f in ALL_FACES},
        ))

    # Side leather bolsters (cinch closer inward when occupied=true, keeping z<=11.9 clear of IV pole)
    inset = 0.55 if occupied else 0.0
    els.append(box(
        [2.55 + inset, 6.25, 4.2], [3.8 + inset, 9.6, 11.9],
        {f: face('leather', [1.0, 0.0, 15.0, 7.5]) for f in ALL_FACES},
    ))
    els.append(box(
        [12.2 - inset, 6.25, 4.2], [13.45 - inset, 9.6, 11.9],
        {f: face('leather', [1.0, 0.0, 15.0, 7.5]) for f in ALL_FACES},
    ))

    # Retaining leather straps & brass buckles (front-side cheek straps when occupied=true)
    if occupied:
        for sx0, sx1 in ((2.55, 5.4), (10.6, 13.45)):
            els.append(box(
                [sx0, 7.5, 3.6], [sx1, 8.7, 4.15],
                {f: face('leather', [0.0, 8.0, 16.0, 12.0]) for f in ALL_FACES},
            ))

    # Integrated wrought-iron IV pole at back-right (x=12.0..13.4, z=12.0..13.4)
    # Brass mounting collar at base (y=5.05..6.2)
    els.append(box(
        [12.0, 5.05, 12.0], [13.4, 6.2, 13.4],
        {f: face('wood_iron', [8.0, 12.0, 16.0, 16.0]) for f in ALL_FACES},
    ))
    # Slender wrought-iron vertical pole (y=6.25..23.0)
    els.append(box(
        [12.2, 6.25, 12.2], [13.2, 23.0, 13.2],
        {f: face('wood_iron', [0.0, 12.0, 7.0, 16.0]) for f in ALL_FACES},
    ))
    # Top curved hook arm (y=23.05..24.0, extending north to z=9.0)
    els.append(box(
        [12.2, 23.05, 9.0], [13.2, 24.0, 13.2],
        {f: face('wood_iron', [0.0, 12.0, 7.0, 16.0]) for f in ALL_FACES},
    ))
    # Bent hook tip at front (y=22.1..23.5, z=8.3..8.95)
    els.append(box(
        [12.2, 22.1, 8.3], [13.2, 23.5, 8.95],
        {f: face('wood_iron', [0.0, 12.0, 7.0, 16.0]) for f in ALL_FACES},
    ))

    # Hanging corked glass orange-juice drip bottle (y=17.0..22.0)
    # Hanging wire collar (y=22.05..23.0)
    els.append(box(
        [12.5, 22.05, 9.3], [12.9, 23.0, 9.7],
        {f: face('wood_iron', [8.0, 12.0, 16.0, 16.0]) for f in SIDE_FACES},
    ))
    # Bottle cork (y=21.2..22.0)
    els.append(box(
        [12.1, 21.2, 8.9], [13.3, 22.0, 10.1],
        {f: face('bottle', [0.5, 0.5, 3.5, 3.5]) for f in ALL_FACES},
    ))
    # Glass neck (y=20.4..21.15)
    els.append(box(
        [11.9, 20.4, 8.7], [13.5, 21.15, 10.3],
        {f: face('bottle', [4.0, 0.0, 8.0, 4.0]) for f in ALL_FACES},
    ))
    # Glass bottle body filled with orange juice (y=17.0..20.35)
    els.append(box(
        [11.4, 17.0, 8.2], [14.0, 20.35, 10.8],
        {
            **sides_uv('bottle', [0.0, 4.0, 6.0, 12.0]),
            'up': face('bottle', [6.0, 4.0, 12.0, 10.0]),
            'down': face('bottle', [6.0, 4.0, 12.0, 10.0]),
        },
    ))
    # Thin amber drip tube down toward y=13 (y=13.4..16.95)
    els.append(box(
        [12.45, 13.4, 9.25], [12.95, 16.95, 9.75],
        {f: face('bottle', [8.0, 0.0, 12.0, 4.0]) for f in SIDE_FACES},
    ))
    # Brass drip nozzle at y=12.9..13.35
    els.append(box(
        [12.35, 12.9, 9.15], [13.05, 13.35, 9.85],
        {f: face('bottle', [12.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
    ))
    # Glowing amber fluid drop below nozzle when occupied=true
    if occupied:
        els.append(box(
            [12.45, 12.15, 9.25], [12.95, 12.85, 9.75],
            {f: face('bottle', [12.0, 4.0, 16.0, 8.0]) for f in ALL_FACES},
            shade=False,
        ))

    return {
        'parent': 'minecraft:block/block',
        'render_type': 'minecraft:cutout',
        'textures': {
            'particle': 'mcyukkuri:block/brood_restraint_wood_iron',
            'wood_iron': 'mcyukkuri:block/brood_restraint_wood_iron',
            'leather': 'mcyukkuri:block/brood_restraint_leather',
            'bottle': 'mcyukkuri:block/brood_restraint_bottle',
        },
        'elements': els,
    }


# ====================================================================================================
# 3. mcyukkuri:stasis_chiller
# ====================================================================================================

def chiller_textures() -> dict[str, Image.Image]:
    """Dark stone-brick & wrought-iron cryo pedestal, frost louvres, chilling deck, ramune canister, and mist."""
    S = ramp(STONE)
    I = ramp(IRON)
    F = ramp(FROST)
    R = ramp(RAMUNE)
    B = ramp(BRASS)
    G = ramp(GLASS)
    D = ramp(DRUM)
    dial_c = rgba(DIAL)

    # Dark stone-brick & iron pedestal (16x16)
    body = paint_grid(lambda x, y: (
        I[0] if (x in (0, 15) or y in (0, 15))
        else I[2] if (y == 1 or x in (1, 14))
        else S[0] if (y in (4, 8, 12) or (x + 4 * (y // 4)) % 8 == 0)
        else S[2] if (y in (5, 9, 13) and noise(x, y, 'sc_stone') > 0.35)
        else S[1]
    ))

    # Blue-ice frost louvre vents (inactive & active)
    louvres = {}
    for active in (False, True):
        im = new_tex(16, 16)
        lp = im.load()
        for y in range(16):
            for x in range(16):
                if x in (0, 15) or y in (0, 15):
                    lp[x, y] = I[0]
                elif x in (1, 14) or y in (1, 14):
                    lp[x, y] = F[2] if (active and (x + y) % 3 == 0) else I[2]
                elif y % 3 == 0:
                    # Louvre slat
                    lp[x, y] = F[3] if (active and x % 4 == 1) else I[2]
                elif y % 3 == 1:
                    # Deep vent recess glowing icy blue
                    if active:
                        lp[x, y] = F[3] if (x + y) % 3 == 0 else F[2]
                    else:
                        lp[x, y] = F[0] if noise(x, y, 'vent') > 0.35 else D[0]
                else:
                    lp[x, y] = I[1]
        louvres[active] = im

    # Frosted steel chilling plate (inactive & active)
    plates = {}
    for active in (False, True):
        im = new_tex(16, 16)
        pp = im.load()
        for y in range(16):
            for x in range(16):
                border = x in (0, 15) or y in (0, 15)
                inner_rim = x in (1, 14) or y in (1, 14)
                if border:
                    pp[x, y] = F[2] if active else I[0]
                elif inner_rim:
                    pp[x, y] = F[3] if active else I[1]
                else:
                    r = noise(x, y, 'plate_frost')
                    if active:
                        if r > 0.82 or (x + y) % 5 == 0:
                            pp[x, y] = F[4]
                        elif r > 0.45:
                            pp[x, y] = F[3]
                        else:
                            pp[x, y] = F[2]
                    else:
                        pp[x, y] = I[3] if r > 0.72 else (I[2] if r > 0.25 else I[1])
        plates[active] = im

    # Pale-teal ramune sedation canister + rear brass gauge + brass feed pipe (16x16)
    canister = new_tex(16, 16)
    cp = canister.load()
    for y in range(16):
        for x in range(16):
            if x < 8:
                # Ramune canister (u=0..7, v=0..15)
                if x in (0, 7):
                    cp[x, y] = R[0]
                elif y in (0, 1, 14, 15):
                    cp[x, y] = B[0] if y in (0, 15) else (B[2] if x in (2, 3) else B[1])
                elif x in (2, 3) and 3 <= y <= 12:
                    # Pale glass sight strip showing sedation liquid level
                    cp[x, y] = G[3] if y < 6 else R[3]
                elif x == 1:
                    cp[x, y] = R[2]
                elif x in (4, 5):
                    cp[x, y] = R[2] if y % 2 == 0 else R[1]
                else:
                    cp[x, y] = R[0]
            elif y < 8:
                # Brass pressure gauge face (u=8..15, v=0..7)
                dx, dy = x - 11.5, y - 3.5
                dist2 = dx * dx + dy * dy
                if dist2 > 13.0:
                    cp[x, y] = B[0]
                elif dist2 > 7.5:
                    cp[x, y] = B[3] if (dx + dy < 0) else B[1]
                elif x == 11 and y in (2, 3):
                    cp[x, y] = D[0]
                elif x >= 12 and y == 2:
                    cp[x, y] = F[2]
                else:
                    cp[x, y] = dial_c
            else:
                # Brass feed pipe & cap (u=8..15, v=8..15)
                if y in (8, 15) or x in (8, 15):
                    cp[x, y] = B[0]
                elif x in (10, 11) or y in (10, 11):
                    cp[x, y] = B[3] if (x == 10 or y == 10) else B[2]
                else:
                    cp[x, y] = B[1]

    # Animated cold-mist plume (16x128, 8 frames scrolling upward)
    bayer = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0
    puffs = [(5, 3, 2.5), (10, 6, 2.3), (7, 10, 2.6), (11, 13, 2.1), (4, 14, 2.0), (8, 1, 1.9)]
    ys, xs = np.mgrid[0:16, 0:16]
    density = np.zeros((16, 16))
    for cx, cy, rad in puffs:
        dy = np.minimum(np.abs(ys - cy), 16 - np.abs(ys - cy))
        density += np.exp(-((xs - cx) ** 2 + dy ** 2) / (2.0 * rad * rad))
    density /= density.max()
    fade = 0.25 + 0.75 * (ys / 15.0) ** 1.35

    mist = Image.new('RGBA', (16, 16 * 8))
    for k in range(8):
        rolled = np.roll(density, -2 * k, axis=0) * fade
        frame = np.zeros((16, 16, 4), dtype='uint8')
        on = rolled > (0.34 + 0.44 * bayer[ys % 4, xs % 4])
        frame[on] = F[2]
        frame[on & (rolled > 0.56)] = F[3]
        frame[on & (rolled > 0.72)] = F[4]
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
    """North-facing 2D cryo-stasis chiller with y=6 intake lip, frosted plate, ramune canister, and mist."""
    els = []

    # Recessed bottom plinth (y=0..1.5, NO down face at y=0)
    els.append(box(
        [0.5, 0.0, 0.5], [15.5, 1.5, 15.5],
        sides_uv('body', [0.5, 13.0, 15.5, 15.0]),
    ))

    # Recessed stone-brick pedestal core (y=1.55..5.45, inset 0.35 so louvres sit proud inside frame)
    els.append(box(
        [0.35, 1.55, 0.35], [15.65, 5.45, 15.65],
        {
            **sides_uv('body', [0.0, 0.0, 16.0, 16.0]),
            'down': face('body', [0.5, 0.5, 15.5, 15.5]),
        },
    ))

    # 4 corner wrought-iron pilasters (y=1.55..5.45, flush at outer corners [0,16])
    for px in (0.0, 13.8):
        for pz in (0.0, 13.8):
            x0, x1 = (px, px + 2.2)
            z0, z1 = (pz, pz + 2.2)
            # Only emit outer corner faces & inner side trims cleanly (no overlap with core at 0.35..15.65)
            # Place pilasters strictly outside core or replace corner notches: use corner blocks at 0..0.3
            # Wait: let's keep pilasters at [0, 1.55, 0]..[2.2, 5.45, 0.3] or cleanly non-overlapping!
            pass
    # Clean non-overlapping front/side corner pilasters outside 0.35..15.65:
    for pz in (0.0, 15.7):
        for px in (0.0, 13.8):
            face_n = 'north' if pz == 0.0 else 'south'
            face_s = 'south' if pz == 0.0 else 'north'
            els.append(box(
                [px, 1.55, pz], [px + 2.2, 5.45, pz + 0.3],
                {face_n: face('body', [0.0, 0.0, 2.2, 16.0]),
                 'west': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'east': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'down': face('body', [0.0, 0.0, 2.2, 1.0])},
            ))
    for px in (0.0, 15.7):
        for pz in (0.35, 13.8):
            face_w = 'west' if px == 0.0 else 'east'
            els.append(box(
                [px, 1.55, pz], [px + 0.3, 5.45, pz + 1.85],
                {face_w: face('body', [0.0, 0.0, 2.0, 16.0]),
                 'north': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'south': face('body', [0.0, 0.0, 1.0, 16.0]),
                 'down': face('body', [0.0, 0.0, 1.0, 2.0])},
            ))

    # Blue-ice frost louvre vents on front (north) and left/right sides (y=2.0..5.0, inside 0.05..0.3)
    els.append(box(
        [2.3, 2.0, 0.05], [13.7, 5.0, 0.3],
        {'north': face('louvre', [0.0, 0.0, 16.0, 16.0]),
         'west': face('louvre', [0.0, 0.0, 1.0, 16.0]),
         'east': face('louvre', [0.0, 0.0, 1.0, 16.0]),
         'up': face('louvre', [0.0, 0.0, 16.0, 1.0]),
         'down': face('louvre', [0.0, 15.0, 16.0, 16.0])},
    ))
    for lx0, lx1, fdir in ((0.05, 0.3, 'west'), (15.7, 15.95, 'east')):
        els.append(box(
            [lx0, 2.0, 2.3], [lx1, 5.0, 13.7],
            {fdir: face('louvre', [0.0, 0.0, 16.0, 16.0]),
             'north': face('louvre', [0.0, 0.0, 1.0, 16.0]),
             'south': face('louvre', [0.0, 0.0, 1.0, 16.0]),
             'up': face('louvre', [0.0, 0.0, 16.0, 1.0]),
             'down': face('louvre', [0.0, 15.0, 16.0, 16.0])},
        ))

    # Left & right iron top guide rails (y=5.5..6.8) matching conveyor side rail footprint
    for rx0, rx1 in ((0.0, 1.45), (14.55, 16.0)):
        els.append(box(
            [rx0, 5.5, 0.0], [rx1, 6.8, 16.0],
            {f: face('body', [0.0, 0.0, 16.0, 4.0]) for f in ALL_FACES},
        ))

    # Front & back intake lips at y=6.0 (matching conveyor deck height y=6.0!)
    els.append(box(
        [1.5, 5.5, 0.0], [14.5, 6.0, 1.8],
        {f: face('body', [0.0, 0.0, 13.0, 2.0]) for f in ('north', 'south', 'up', 'down')},
    ))
    # Rear manifold shelf (z=12.25..16.0, y=5.5..6.45)
    els.append(box(
        [1.5, 5.5, 12.25], [14.5, 6.45, 16.0],
        {f: face('body', [0.0, 0.0, 13.0, 4.0]) for f in ('north', 'south', 'up', 'down')},
    ))

    # Recessed frosted steel chilling plate (y=5.5..5.85 recessed below y=6.0 lip, z=1.85..12.2)
    els.append(box(
        [1.5, 5.5, 1.85], [14.5, 5.85, 12.2],
        {
            'up': face('plate', [0.0, 0.0, 16.0, 16.0]),
            'down': face('body', [0.0, 0.0, 13.0, 10.0]),
            'north': face('plate', [0.0, 0.0, 16.0, 1.0]),
            'south': face('plate', [0.0, 0.0, 16.0, 1.0]),
        },
    ))

    # Rear brass gauge + pale-teal ramune sedation canister (y=6.5..15.5) + brass pipe
    # Ramune canister body (x=9.5..13.5, z=12.4..15.6, y=6.5..14.8)
    els.append(box(
        [9.5, 6.5, 12.4], [13.5, 14.8, 15.6],
        {
            **sides_uv('canister', [0.0, 0.0, 8.0, 16.0]),
            'up': face('canister', [8.0, 8.0, 16.0, 16.0]),
        },
    ))
    # Brass dome cap on canister (y=14.85..15.5)
    els.append(box(
        [10.2, 14.85, 13.0], [12.8, 15.5, 15.0],
        {f: face('canister', [8.0, 8.0, 16.0, 16.0]) for f in ('north', 'south', 'east', 'west', 'up')},
    ))

    # Brass pressure gauge post & dial (x=3.0..6.5, y=6.5..11.0)
    els.append(box(
        [4.25, 6.5, 13.3], [5.25, 7.45, 14.3],
        {f: face('canister', [8.0, 8.0, 16.0, 16.0]) for f in SIDE_FACES},
    ))
    els.append(box(
        [3.0, 7.5, 13.0], [6.5, 11.0, 14.6],
        {
            'north': face('canister', [8.0, 0.0, 16.0, 8.0]),
            'south': face('canister', [8.0, 8.0, 16.0, 16.0]),
            'east': face('canister', [8.0, 8.0, 12.0, 16.0]),
            'west': face('canister', [8.0, 8.0, 12.0, 16.0]),
            'up': face('canister', [8.0, 8.0, 16.0, 12.0]),
            'down': face('canister', [8.0, 8.0, 16.0, 12.0]),
        },
    ))

    # Brass feed pipe from canister -> gauge -> chilling deck
    els.append(box(
        [6.55, 8.8, 13.4], [9.45, 9.6, 14.2],
        {f: face('canister', [8.0, 8.0, 16.0, 16.0]) for f in ('north', 'south', 'up', 'down')},
    ))
    els.append(box(
        [7.4, 6.5, 11.2], [8.2, 8.75, 12.2],
        {f: face('canister', [8.0, 8.0, 16.0, 16.0]) for f in ALL_FACES},
    ))
    els.append(box(
        [7.4, 7.8, 12.25], [8.2, 8.75, 13.35],
        {f: face('canister', [8.0, 8.0, 16.0, 16.0]) for f in ('east', 'west', 'up', 'down')},
    ))

    # Active cryo state: frosted-ice rim + two perpendicular cold-mist planes (y=7..15)
    if active:
        for fx0, fx1 in ((1.55, 2.25), (13.75, 14.45)):
            els.append(box(
                [fx0, 5.9, 1.9], [fx1, 6.5, 12.1],
                {f: face('plate', [0.0, 0.0, 16.0, 2.0]) for f in ('north', 'south', 'east', 'west', 'up')},
            ))
        # Intersecting X and Z cutout mist planes (shade=false, slight y offset so bounds never share planes)
        els.append(box(
            [8.0, 7.0, 3.0], [8.0, 15.0, 11.0],
            sides_uv('mist', [2.0, 2.0, 14.0, 16.0], ('east', 'west')),
            shade=False,
        ))
        els.append(box(
            [4.0, 7.1, 7.0], [12.0, 15.1, 7.0],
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
# 4. mcyukkuri:press_vat
# ====================================================================================================

def press_vat_textures() -> dict[str, Image.Image]:
    """Riveted dark iron floor & frame, clear framed glass pane, iron-shod timber platen, screw, and pulp."""
    D = ramp(DRUM)
    I = ramp(IRON)
    B = ramp(BRASS)
    G = ramp(GLASS)
    W = ramp(WOOD)
    P = ramp(PULP)

    # Dark riveted iron pan & posts (16x16)
    iron = paint_grid(lambda x, y: (
        B[2] if (x in (1, 14) and y in (1, 14)) or (x in (2, 13) and y in (4, 11))
        else I[0] if (x in (0, 15) or y in (0, 15))
        else D[2] if (x in (1, 14) or y in (1, 14) or x == 8 or y == 8)
        else I[1] if noise(x, y, 'vat_iron') > 0.65
        else D[1]
    ))

    # Clear framed glass wall pane (16x16, transparent center with diagonal glints and iron/glass frame)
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

    # Heavy iron-shod timber press platen (16x16)
    platen = paint_grid(lambda x, y: (
        I[0] if (x in (0, 15) or y in (0, 15))
        else B[2] if (x in (2, 13) and y in (2, 13))
        else I[2] if (x == 1 or y == 1 or x == 14 or y == 14)
        else W[0] if (x % 4 == 3 or noise(x, y, 'platen') < 0.1)
        else W[2] if y % 3 == 1
        else W[1]
    ))

    # Threaded iron screw & guide rod (16x16)
    screw = paint_grid(lambda x, y: (
        I[0] if x in (0, 15)
        else I[3] if (x + y) % 3 == 0
        else I[1] if (x + y) % 3 == 1
        else D[2]
    ))

    # Crushed dark amber/red-brown organic pulp (16x16)
    pulp = paint_grid(lambda x, y: (
        P[3] if noise(x, y, 'pulp_hi') > 0.84
        else P[2] if noise(x, y, 'pulp_mid') > 0.48
        else P[0] if noise(x, y, 'pulp_lo') < 0.18
        else P[1]
    ))

    return {
        'press_vat_iron': iron,
        'press_vat_glass': glass,
        'press_vat_platen': platen,
        'press_vat_screw': screw,
        'press_vat_pulp': pulp,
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


def press_vat_model(part: str, stage: int) -> dict:
    """2x2 open-top iron-and-glass crushing vat quadrant (`nw`, `ne`, `sw`, `se`) at `stage` 0, 1, or 2."""
    flip_x = part in ('ne', 'se')
    flip_z = part in ('sw', 'se')

    # Author in canonical 'nw' quadrant (exterior: north=-z, west=-x; open interior: east=+x, south=+z)
    nw = []

    # Dark riveted iron floor pan (y=0..3, NO y=0 down face, omit interior east/south seam faces)
    nw.append(box(
        [0.0, 0.0, 0.0], [16.0, 3.0, 16.0],
        {
            'up': face('iron', [0.0, 0.0, 16.0, 16.0]),
            'north': face('iron', [0.0, 13.0, 16.0, 16.0]),
            'west': face('iron', [0.0, 13.0, 16.0, 16.0]),
        },
    ))

    # Heavy iron corner post at exterior corner [0, 3, 0]..[2.5, 16, 2.5] (omit down at y=3)
    nw.append(box(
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
    nw.append(box(
        [2.55, 14.0, 0.0], [16.0, 16.0, 2.0],
        {
            'north': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'south': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'west': face('iron', [0.0, 0.0, 2.0, 2.0]),
            'up': face('iron', [2.55, 0.0, 16.0, 2.0]),
            'down': face('iron', [2.55, 14.0, 16.0, 16.0]),
        },
    ))
    nw.append(box(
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
    nw.append(box(
        [2.55, 3.05, 0.5], [16.0, 13.95, 1.5],
        {
            'north': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'south': face('glass', [1.0, 1.0, 15.0, 15.0]),
            'west': face('glass', [0.0, 1.0, 1.0, 15.0]),
            'up': face('glass', [1.0, 0.0, 15.0, 1.0]),
            'down': face('glass', [1.0, 15.0, 15.0, 16.0]),
        },
    ))
    nw.append(box(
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
    nw.append(box(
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
    nw.append(box(
        [2.55, platen_y0, 2.55], [16.0, platen_y1, 16.0],
        {
            'north': face('platen', [2.55, 0.0, 16.0, 3.0]),
            'west': face('platen', [2.55, 0.0, 16.0, 3.0]),
            'up': face('platen', [2.55, 2.55, 16.0, 16.0]),
            'down': face('platen', [2.55, 2.55, 16.0, 16.0]),
        },
    ))

    if stage == 0:
        # Raised platen corner guide bracket connecting to exterior corner rod
        nw.append(box(
            [2.05, 21.8, 1.0], [2.5, 23.2, 2.5],
            {f: face('iron', [0.0, 0.0, 2.0, 2.0]) for f in ('north', 'south', 'up', 'down')},
        ))
    else:
        # Overhead gantry yoke beam from corner rod + central threaded press screw
        nw.append(box(
            [0.5, 22.5, 2.05], [2.0, 24.0, 16.0],
            {
                'north': face('iron', [0.0, 0.0, 1.5, 1.5]),
                'east': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'west': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'up': face('iron', [0.0, 2.0, 1.5, 16.0]),
                'down': face('iron', [0.0, 2.0, 1.5, 16.0]),
            },
        ))
        nw.append(box(
            [2.05, 22.5, 14.5], [16.0, 24.0, 16.0],
            {
                'north': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'west': face('iron', [0.0, 0.0, 1.5, 1.5]),
                'up': face('iron', [2.0, 0.0, 16.0, 1.5]),
                'down': face('iron', [2.0, 0.0, 16.0, 1.5]),
            },
        ))
        # Central-corner threaded screw shaft descending to platen top
        nw.append(box(
            [14.5, platen_y1 + 0.05, 14.5], [16.0, 22.45, 16.0],
            {
                'north': face('screw', [0.0, 0.0, 4.0, 16.0]),
                'west': face('screw', [0.0, 0.0, 4.0, 16.0]),
            },
        ))

    if stage == 2:
        # Crushed organic pulp layer squeezed under platen (y=3.05..3.9, visible around platen inside glass walls)
        nw.append(box(
            [2.55, 3.05, 1.55], [16.0, 3.9, 16.0],
            {
                'north': face('pulp', [2.55, 0.0, 16.0, 1.0]),
                'west': face('pulp', [1.55, 0.0, 16.0, 1.0]),
                'up': face('pulp', [2.55, 1.55, 16.0, 16.0]),
            },
        ))
        nw.append(box(
            [1.55, 3.05, 2.55], [2.5, 3.9, 16.0],
            {
                'north': face('pulp', [1.55, 0.0, 2.5, 1.0]),
                'west': face('pulp', [2.55, 0.0, 16.0, 1.0]),
                'east': face('pulp', [2.55, 0.0, 16.0, 1.0]),
                'up': face('pulp', [1.55, 2.55, 2.5, 16.0]),
            },
        ))

    els = [_mirror_element(e, flip_x, flip_z) for e in nw] if (flip_x or flip_z) else nw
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
        },
        'elements': els,
    }


# ====================================================================================================
# Export & Mesh Validation
# ====================================================================================================

def _write_json(path: Path, data: dict) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + '\n', encoding='utf-8')
    return path


def _write_png(path: Path, im: Image.Image) -> Path:
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path, 'PNG', optimize=True)
    return path


def export() -> dict[str, list[str]]:
    """Write all textures, .mcmeta files, block models, item models, and blockstates under factory_studies/assets/mcyukkuri/."""
    written = {'textures': [], 'mcmeta': [], 'models': [], 'item_models': [], 'blockstates': []}

    # 1. Textures + .mcmeta
    all_textures = {
        **conveyor_textures(),
        **brood_restraint_textures(),
        **chiller_textures(),
        **press_vat_textures(),
    }
    for name, im in all_textures.items():
        tex_path = ASSETS / 'textures/block' / f'{name}.png'
        _write_png(tex_path, im)
        written['textures'].append(str(tex_path))
        if im.height > 16:
            mcmeta_path = ASSETS / 'textures/block' / f'{name}.png.mcmeta'
            _write_json(mcmeta_path, {'animation': {'frametime': 2}})
            written['mcmeta'].append(str(mcmeta_path))

    # 2. Block models + blockstates + item models
    # 2a. factory_conveyor
    conveyor_variants = {}
    for running in (False, True):
        for mode in ('straight', 'station'):
            model_name = 'factory_conveyor' + ('_station' if mode == 'station' else '') + ('_running' if running else '')
            mpath = ASSETS / 'models/block' / f'{model_name}.json'
            _write_json(mpath, conveyor_model(running, mode))
            written['models'].append(str(mpath))
            for facing, angle in HEADINGS:
                key = f'facing={facing},mode={mode},running={str(running).lower()}'
                conveyor_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    written['blockstates'].append(str(_write_json(ASSETS / 'blockstates/factory_conveyor.json', {'variants': conveyor_variants})))
    written['item_models'].append(str(_write_json(ASSETS / 'models/item/factory_conveyor.json', {'parent': 'mcyukkuri:block/factory_conveyor'})))

    # 2b. brood_restraint
    restraint_variants = {}
    for occupied in (False, True):
        model_name = 'brood_restraint' + ('_occupied' if occupied else '')
        mpath = ASSETS / 'models/block' / f'{model_name}.json'
        _write_json(mpath, brood_restraint_model(occupied))
        written['models'].append(str(mpath))
        for facing, angle in HEADINGS:
            key = f'facing={facing},occupied={str(occupied).lower()}'
            restraint_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    written['blockstates'].append(str(_write_json(ASSETS / 'blockstates/brood_restraint.json', {'variants': restraint_variants})))
    written['item_models'].append(str(_write_json(ASSETS / 'models/item/brood_restraint.json', {'parent': 'mcyukkuri:block/brood_restraint'})))

    # 2c. stasis_chiller
    chiller_variants = {}
    for active in (False, True):
        model_name = 'stasis_chiller' + ('_active' if active else '')
        mpath = ASSETS / 'models/block' / f'{model_name}.json'
        _write_json(mpath, chiller_model(active))
        written['models'].append(str(mpath))
        for facing, angle in HEADINGS:
            key = f'active={str(active).lower()},facing={facing}'
            chiller_variants[key] = {'model': f'mcyukkuri:block/{model_name}', 'y': angle}
    written['blockstates'].append(str(_write_json(ASSETS / 'blockstates/stasis_chiller.json', {'variants': chiller_variants})))
    written['item_models'].append(str(_write_json(ASSETS / 'models/item/stasis_chiller.json', {'parent': 'mcyukkuri:block/stasis_chiller'})))

    # 2d. press_vat
    vat_variants = {}
    for part in ('nw', 'ne', 'sw', 'se'):
        for stage in (0, 1, 2):
            model_name = f'press_vat_{part}_stage{stage}'
            mpath = ASSETS / 'models/block' / f'{model_name}.json'
            _write_json(mpath, press_vat_model(part, stage))
            written['models'].append(str(mpath))
            vat_variants[f'part={part},stage={stage}'] = {'model': f'mcyukkuri:block/{model_name}'}
    written['blockstates'].append(str(_write_json(ASSETS / 'blockstates/press_vat.json', {'variants': vat_variants})))
    written['item_models'].append(str(_write_json(ASSETS / 'models/item/press_vat.json', {'parent': 'mcyukkuri:block/press_vat_nw_stage0'})))

    return written


def check_meshes() -> list[str]:
    """Validate every generated block model JSON against hard mesh & UV rules. Raises AssertionError on issues."""
    issues: list[str] = []
    eps = 1e-4

    model_paths = sorted((ASSETS / 'models/block').glob('*.json'))
    if not model_paths:
        raise AssertionError(f'No block models found under {ASSETS / "models/block"}')

    for path in model_paths:
        data = json.loads(path.read_text(encoding='utf-8'))
        elements = data.get('elements', [])
        textures = data.get('textures', {})
        face_records = []

        for idx, el in enumerate(elements):
            a = el['from']
            b = el['to']
            is_flat_mist = any(abs(b[k] - a[k]) < eps for k in range(3))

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

                # Texture key validation
                tex_ref = fdata.get('texture', '')
                if not tex_ref.startswith('#') or tex_ref[1:] not in textures:
                    issues.append(f'{path.name} #{idx}/{fname}: unresolved texture {tex_ref}')
                else:
                    tex_id = textures[tex_ref[1:]].split(':', 1)[-1]
                    if not (ASSETS / 'textures' / f'{tex_id}.png').exists():
                        issues.append(f'{path.name} #{idx}/{fname}: missing texture PNG {tex_id}.png')

                axis, high = FACE_AXIS[fname]
                plane = (b if high else a)[axis]
                rect = [(a[k], b[k]) for k in range(3) if k != axis]
                face_records.append((idx, fname, axis, FACE_SIGN[fname], plane, rect))

        # Rule 2 & 3: No coplanar overlapping faces (same or opposite normal) and adjacent touching separation >= 0.05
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

    if issues:
        raise AssertionError('\n'.join(issues))
    return issues


if __name__ == '__main__':
    export()
    check_meshes()
    print('OK: 4 machine block families, 0 mesh issues')
