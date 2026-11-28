"""Style Study A: 乡间木石工坊 (Village Timber & Stone Millhouse) for the redesigned Yukkuri Processing Plant."""
from pathlib import Path
import math
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))

import common
from common import (
    StudyBuilding, barrel, bench, campfire_station, chest, connect_all,
    conveyor_run, door_pair, glass_wall, hang_lantern, light_up, place_brood_restraint,
    place_conveyor, place_press_vat, place_stasis_chiller, shutter_window,
    slab, stairs, wall_sign,
)
from palette import PALETTES, leaves

SIZE = [56, 16, 44]  # X: 0..55, Y: 0..15, Z: 0..43
FLOOR_Y = 2
WALK_Y = 3
EAVES_Y = 8

# Main building outer wall box: x in 4..54, z in 4..39
BX0, BX1 = 4, 54
BZ0, BZ1 = 4, 39


def _frame_wall_x(b, p, z, x0, x1, post_xs, window_spans=(), y0=WALK_Y, y1=EAVES_Y):
    """Build an exterior timber-and-stone wall along constant z."""
    post_set = set(post_xs)
    win_set = {x for a, c in window_spans for x in range(a, c + 1)}
    for x in range(x0, x1 + 1):
        if x in post_set:
            b.box((x, y0, z), (x, y1, z), *p.state(p.post, 'y'))
            continue
        b.block(x, y0, z, p.plinth_at(x, z, 1))
        b.block(x, y0 + 1, z, p.wall)
        for y in range(y0 + 2, y1):
            if x in win_set and y in (y0 + 2, y0 + 3):
                b.block(x, y, z, 'glass_pane', dict(common.PANE))
            else:
                b.block(x, y, z, p.wall_light)
        b.block(x, y1, z, *p.state(p.band, 'x'))


def _frame_wall_z(b, p, x, z0, z1, post_zs, window_spans=(), y0=WALK_Y, y1=EAVES_Y):
    """Build an exterior timber-and-stone wall along constant x."""
    post_set = set(post_zs)
    win_set = {z for a, c in window_spans for z in range(a, c + 1)}
    for z in range(z0, z1 + 1):
        if z in post_set:
            b.box((x, y0, z), (x, y1, z), *p.state(p.post, 'y'))
            continue
        b.block(x, y0, z, p.plinth_at(x, z, 2))
        b.block(x, y0 + 1, z, p.wall)
        for y in range(y0 + 2, y1):
            if x == BX0 and z in range(21, 39):
                # Keep Zone C west wall cozy with smaller high windows above eye level
                if z in win_set and y == y0 + 3:
                    b.block(x, y, z, 'glass_pane', dict(common.PANE))
                else:
                    b.block(x, y, z, p.wall_light)
            elif z in win_set and y in (y0 + 2, y0 + 3):
                b.block(x, y, z, 'glass_pane', dict(common.PANE))
            else:
                b.block(x, y, z, p.wall_light)
        b.block(x, y1, z, *p.state(p.band, 'z'))


def _gable_roof(b, p, x0, x1, z0, z1, base_y, overhang_x=1, overhang_z=1, fill_ends=True):
    """Pitched gable roof along X (ridge running W-E) using slab/stair pairs (1 rise per 2 rows)."""
    half_z = (z1 - z0) // 2
    for z in range(z0 - overhang_z, z1 + overhang_z + 1):
        if z < z0:
            d = 0
            face = 'south'
        elif z > z1:
            d = 0
            face = 'north'
        else:
            d = min(z - z0, z1 - z)
            face = 'south' if (z - z0) <= (z1 - z) else 'north'
        y = base_y + d // 2
        is_ridge = (z0 <= z <= z1) and (d == half_z)
        is_eave = (z <= z0) or (z >= z1)
        for x in range(x0 - overhang_x, x1 + overhang_x + 1):
            is_verge = x in (x0 - overhang_x, x1 + overhang_x)
            stair_row = (d % 2 == 1) and not is_eave and not is_ridge
            mat = p.roof_trim if (is_eave or is_ridge or is_verge) and (not stair_row or p.trim_stairs) else p.roof
            if p.snow and is_ridge:
                b.block(x, y, z, p.planks(p.roof), over=True)
                b.block(x, y + 1, z, 'snow', {'layers': '2'}, over=True)
            elif stair_row:
                stairs(b, x, y, z, mat, face)
            else:
                slab(b, x, y, z, mat)
        if fill_ends and z0 <= z <= z1:
            for x in (x0, x1):
                for yy in range(base_y, y):
                    if yy == base_y and d % 2 == 0 and x in (x0, x1):
                        b.block(x, yy, z, p.wall_light)
                    else:
                        b.block(x, yy, z, p.wall_light)


def _clerestory_lantern(b, p, x0, x1, z0=15, z1=19):
    """Raised central clerestory ridge lantern inset over the central operating walkway (x0..x1)."""
    # Bridge the west & east end bays (BX0..x0-1 and x1+1..BX1) smoothly at eaves height (y=9)
    for x in list(range(BX0, x0)) + list(range(x1 + 1, BX1 + 1)):
        for z in range(z0, z1 + 1):
            b.block(x, 9, z, f'{p.roof}_slab', {'type': 'bottom', 'waterlogged': 'false'}, over=True)

    # Clerestory side walls at z0 and z1 rising from y=9 to y=11 with continuous glass windows
    for x in range(x0, x1 + 1):
        is_post = (x - x0) % 6 == 0 or x == x1
        for z in (z0, z1):
            if is_post:
                b.box((x, 9, z), (x, 11, z), *p.state(p.post, 'y'), over=True)
            else:
                b.block(x, 9, z, p.wall, over=True)
                b.block(x, 10, z, 'glass_pane', dict(common.PANE), over=True)
                b.block(x, 11, z, *p.state(p.band, 'x'), over=True)
        # Clear interior air column up to the lantern ceiling
        b.box((x, 9, z0 + 1), (x, 12, z1 - 1), 'air', over=True)

    # Tight pitched lantern cap spanning z0..z1 (no floating overhang over z0-1 / z1+1)
    for z in range(z0, z1 + 1):
        d = min(z - z0, z1 - z)
        face = 'south' if (z - z0) <= (z1 - z) else 'north'
        y = 12 + (d + 1) // 2
        is_ridge = (d == 2)
        is_eave = (d == 0)
        for x in range(x0, x1 + 1):
            is_verge = x in (x0, x1)
            stair_row = (d == 1)
            mat = p.roof_trim if (is_eave or is_ridge or is_verge) and (not stair_row or p.trim_stairs) else p.roof
            if p.snow and is_ridge:
                b.block(x, y, z, p.planks(p.roof), over=True)
                b.block(x, y + 1, z, 'snow', {'layers': '2'}, over=True)
            elif stair_row:
                b.block(x, y, z, f'{mat}_stairs', {'facing': face, 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'}, over=True)
            else:
                b.block(x, y, z, f'{mat}_slab', {'type': 'bottom', 'waterlogged': 'false'}, over=True)
        for x in (x0, x1):
            for yy in range(9, y):
                if yy == 10 and d >= 1:
                    b.block(x, yy, z, 'glass_pane', dict(common.PANE), over=True)
                else:
                    b.block(x, yy, z, p.wall_light, over=True)


def _north_portico(b, p):
    """Timber entrance portico on the North facade (x=8..13, z=0..4) facing the village road."""
    # Stone apron and step up to main entrance floor y=2
    for x in range(8, 14):
        b.block(x, 1, 1, p.plinth_at(x, 1, 5), over=True)
        b.block(x, 2, 1, p.sidewalk_at(x, 1), over=True)
        for z in (2, 3):
            b.block(x, 2, z, p.sidewalk_at(x, z), over=True)
    for x in (9, 10, 11, 12):
        b.block(x, 2, 1, f'{p.step}_stairs', {'facing': 'south', 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'}, over=True)

    # Timber posts at porch corners
    for px in (8, 13):
        b.box((px, 3, 2), (px, 6, 2), *p.state(p.post, 'y'))
    # Low porch rails and flower pots
    b.block(9, 3, 2, p.fence)
    b.block(12, 3, 2, p.fence)
    b.block(8, 3, 3, p.pot(0))
    b.block(13, 3, 3, p.pot(1))
    # Cross beams and pitched portico gable (ridge along Z)
    for x in range(8, 14):
        b.block(x, 6, 2, *p.state(p.band, 'x'))
    for z in range(1, 5):
        for px in (8, 13):
            b.block(px, 6, z, *p.state(p.band, 'z'))
    # Portico roof rising along X from x=7..14
    for x in range(7, 15):
        d = min(x - 7, 14 - x)
        y = 7 + d // 2
        face = 'east' if x <= 10 else 'west'
        is_ridge = x in (10, 11)
        is_eave = x in (7, 14)
        for z in range(1, 5):
            stair_row = (d % 2 == 1) and not is_eave and not is_ridge
            mat = p.roof_trim if (is_eave or is_ridge or z == 1) and (not stair_row or p.trim_stairs) else p.roof
            if stair_row:
                b.block(x, y, z, f'{mat}_stairs', {'facing': face, 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'}, over=True)
            else:
                b.block(x, y, z, f'{mat}_slab', {'type': 'bottom', 'waterlogged': 'false'}, over=True)
        if 8 <= x <= 13:
            for yy in range(7, y):
                b.block(x, yy, 2, p.wall_light, over=True)

    # Main waxed copper double door + welcome sign + lantern
    door_pair(b, 10, 4, 'north', 'waxed_copper', y=WALK_Y)
    b.box((10, 5, 4), (11, 5, 4), *p.state(p.band, 'x'), over=True)
    b.block(10, 5, 2, 'lantern', {'hanging': 'true', 'waterlogged': 'false'}, over=True)
    wall_sign(b, 9, 4, 3, 'north', ['油库里加工所', '乡间木石工坊', '请向工头领活', ''], p.wood)


def _build_shell_and_floors(b, p):
    """Lay foundation, village road, exterior release yard, interior floors, outer walls, and roofs."""
    # 1. Foundation fill & ground plane
    b.box((0, 0, 0), (SIZE[0] - 1, 1, SIZE[2] - 1), p.fill)
    for x in range(SIZE[0]):
        b.block(x, 0, 0, p.plinth)
        b.block(x, 0, SIZE[2] - 1, p.plinth)
        for z in range(2):
            b.block(x, 2, z, p.lane_at(x, z))
        for z in range(2, 4):
            b.block(x, 2, z, p.sidewalk_at(x, z))
        for z in range(BZ1 + 1, SIZE[2]):
            b.block(x, 2, z, p.sidewalk_at(x, z) if z == BZ1 + 1 else p.ground_at(x, z),
                    {'snowy': 'false'} if (z > BZ1 + 1 and p.ground == 'grass_block') else None)

    # Side aprons east and west
    for z in range(4, SIZE[2]):
        b.block(55, 2, z, p.sidewalk_at(55, z))
    for x in range(0, BX0):
        for z in range(4, 21):
            b.block(x, 2, z, p.sidewalk_at(x, z) if x == BX0 - 1 else p.ground_at(x, z),
                    {'snowy': 'false'} if (x < BX0 - 1 and p.ground == 'grass_block') else None)

    # West dry grassy release yard outside Zone C (x=0..3, z=21..39)
    for x in range(0, BX0):
        for z in range(21, BZ1 + 1):
            if p.ground == 'grass_block':
                b.block(x, 2, z, 'grass_block', {'snowy': 'false'})
            else:
                b.block(x, 2, z, p.ground_at(x, z))
    for x in (2, 3):
        b.block(x, 2, 31, p.lane_at(x, 31))
    b.block(1, 2, 31, p.lane_at(1, 31))

    # 2. Interior floors at y=FLOOR_Y (2)
    # Zone A: smooth stone + wood trim
    b.box((5, FLOOR_Y, 5), (15, FLOOR_Y, 19), p.aisle)
    b.box((6, FLOOR_Y, 8), (9, FLOOR_Y, 12), p.floor)
    # Zone B: warm planks with stone-brick curb under brood restraints & conveyor
    b.box((17, FLOOR_Y, 5), (53, FLOOR_Y, 13), p.floor)
    b.box((26, FLOOR_Y, 7), (37, FLOOR_Y, 7), 'stone_bricks')
    b.box((26, FLOOR_Y, 8), (43, FLOOR_Y, 8), p.aisle)
    # Zone B south boundary strip
    b.box((17, FLOOR_Y, 14), (53, FLOOR_Y, 14), p.aisle)
    # Central Open Operating Walkway (z=15..19, 5 wide)
    b.box((17, FLOOR_Y, 15), (53, FLOOR_Y, 19), p.aisle)
    for x in range(17, 54):
        b.block(x, FLOOR_Y, 15, p.floor)
        b.block(x, FLOOR_Y, 19, p.floor)
    # Walkway south boundary strip
    b.box((17, FLOOR_Y, 20), (53, FLOOR_Y, 20), p.aisle)
    # Zone C: warm plank floor + small grass patch
    b.box((5, FLOOR_Y, 21), (15, FLOOR_Y, 38), p.floor)
    if p.ground == 'grass_block':
        b.box((6, FLOOR_Y, 31), (8, FLOOR_Y, 34), 'grass_block', {'snowy': 'false'})
    # Zone D: smooth stone work floor + blue ice pad under chiller
    b.box((17, FLOOR_Y, 21), (32, FLOOR_Y, 38), p.aisle)
    b.box((30, FLOOR_Y, 28), (31, FLOOR_Y, 29), 'blue_ice')
    # Zone F: cobblestone/smooth_stone wet pressing hub
    for x in range(34, 43):
        for z in range(21, 39):
            b.block(x, FLOOR_Y, z, p.plinth_at(x, z, 4) if (36 <= x <= 39 and 24 <= z <= 28) else p.aisle)
    # Zone E: plank & coarse_dirt adult holding pen
    b.box((44, FLOOR_Y, 21), (53, FLOOR_Y, 38), p.floor)
    b.box((46, FLOOR_Y, 26), (52, FLOOR_Y, 35), 'coarse_dirt')
    # Partition footprints at y=FLOOR_Y
    b.box((16, FLOOR_Y, 5), (16, FLOOR_Y, 38), p.aisle)
    b.box((33, FLOOR_Y, 21), (33, FLOOR_Y, 38), p.aisle)
    b.box((43, FLOOR_Y, 21), (43, FLOOR_Y, 38), p.aisle)
    b.box((5, FLOOR_Y, 20), (15, FLOOR_Y, 20), p.aisle)

    # Clear interior volume
    b.box((BX0, WALK_Y, BZ0), (BX1, SIZE[1] - 1, BZ1), 'air')

    # 3. Outer timber-and-stone walls (y=3..8)
    _frame_wall_x(
        b, p, BZ0, BX0, BX1,
        post_xs=(4, 9, 12, 16, 22, 28, 34, 40, 46, 54),
        window_spans=((6, 7), (18, 20), (24, 26), (30, 32), (36, 38), (42, 44), (48, 52)),
    )
    _frame_wall_x(
        b, p, BZ1, BX0, BX1,
        post_xs=(4, 10, 16, 22, 28, 33, 38, 43, 48, 54),
        window_spans=((6, 8), (12, 14), (18, 20), (24, 26), (30, 31), (35, 36), (40, 41), (45, 46), (50, 52)),
    )
    _frame_wall_z(
        b, p, BX0, BZ0, BZ1,
        post_zs=(4, 10, 15, 20, 26, 33, 39),
        window_spans=((6, 8), (12, 13), (17, 18), (22, 24), (35, 37)),
    )
    _frame_wall_z(
        b, p, BX1, BZ0, BZ1,
        post_zs=(4, 9, 14, 20, 26, 32, 39),
        window_spans=((6, 7), (11, 12), (16, 18), (22, 24), (28, 30), (34, 37)),
    )

    # 4. Interior zone partitions
    # Wall x=16 between Zone A and Zone B / Walkway / Zone C-D
    for z in range(5, 39):
        if z in (16, 17, 18):
            # Wide 3-block open archway from Zone A onto Central Walkway
            b.box((16, 6, z), (16, 8, z), *p.state(p.band, 'z'))
        elif z in (15, 19, 20):
            b.box((16, 3, z), (16, 8, z), *p.state(p.post, 'y'))
        elif z >= 21:
            # Solid timber-and-stone acoustic wall isolating Zone C from Zone D/F noise
            if z in (27, 33):
                b.box((16, 3, z), (16, 8, z), *p.state(p.post, 'y'))
            else:
                b.block(16, 3, z, p.plinth_at(16, z, 3))
                b.box((16, 4, z), (16, 7, z), p.wall)
                b.block(16, 8, z, *p.state(p.band, 'z'))
        else:
            # Wall between Zone A and Zone B
            b.block(16, 3, z, p.plinth_at(16, z, 3))
            b.box((16, 4, z), (16, 7, z), p.wall_light)
            b.block(16, 8, z, *p.state(p.band, 'z'))
    # NE copper double door Zone A -> Zone B
    door_pair(b, 16, 7, 'east', 'waxed_copper', y=WALK_Y)
    b.box((16, 5, 7), (16, 8, 8), *p.state(p.band, 'z'), over=True)

    # Wall z=20 between Zone A and Zone C (x=5..15)
    for x in range(5, 16):
        if x in (5, 9, 12, 15):
            b.box((x, 3, 20), (x, 8, 20), *p.state(p.post, 'y'))
        else:
            b.block(x, 3, 20, p.plinth_at(x, 20, 4))
            b.block(x, 4, 20, p.wall)
            b.box((x, 5, 20), (x, 7, 20), p.wall_light)
            b.block(x, 8, 20, *p.state(p.band, 'x'))
    # Low viewing window A -> C
    b.box((6, 4, 20), (8, 5, 20), 'glass', over=True)
    # South double door A -> C
    door_pair(b, 10, 20, 'south', 'waxed_copper', y=WALK_Y)
    b.box((10, 5, 20), (11, 8, 20), *p.state(p.band, 'x'), over=True)

    # Shared wall x=33 between Zone D (2C) and Zone F (Press Hub)
    for z in range(21, 39):
        if z in (21, 24, 28, 33, 38):
            b.box((33, 3, z), (33, 8, z), *p.state(p.post, 'y'))
        else:
            b.block(33, 3, z, p.plinth_at(33, z, 5))
            b.block(33, 4, z, p.wall)
            b.box((33, 5, z), (33, 7, z), p.wall_light)
            b.block(33, 8, z, *p.state(p.band, 'z'))

    # Shared wall x=43 between Zone F and Zone E (permanent clear glass)
    for z in range(21, 39):
        if z in (21, 24, 30, 36, 38):
            b.box((43, 3, z), (43, 8, z), *p.state(p.post, 'y'))
        else:
            b.box((43, 3, z), (43, 6, z), 'glass')
            b.block(43, 7, z, p.wall_light)
            b.block(43, 8, z, *p.state(p.band, 'z'))

    # 5. Roofs: North Wing (z=4..14), South Wing (z=20..39), Inset Central Clerestory (x=17..51, z=15..19)
    _gable_roof(b, p, BX0, BX1, 4, 14, base_y=9, overhang_x=1, overhang_z=1, fill_ends=True)
    _gable_roof(b, p, BX0, BX1, 20, 39, base_y=9, overhang_x=1, overhang_z=1, fill_ends=True)
    _clerestory_lantern(b, p, 17, 51, z0=15, z1=19)

    # North entrance timber portico (z=0..4)
    _north_portico(b, p)


def _furnish_zone_a(b, p):
    """Zone A: Reception & Quarantine (NW, x=5..15, z=5..19)."""
    # Foreman reception counter
    bench(b, [(6, 9), (7, 9), (8, 9)], 'x', p.wood, y=WALK_Y)
    b.block(6, WALK_Y, 10, p.planks())
    b.block(6, WALK_Y, 11, p.planks())
    b.block(6, WALK_Y + 1, 10, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    chest(b, 6, 7, 'south', y=WALK_Y)
    chest(b, 7, 7, 'south', y=WALK_Y)
    b.sign(9, WALK_Y, 10, ['工头接待台', '领活 / 领养', '检疫分流', ''], '12', p.wood)

    # Field-collector unloading crates & barrels in NE corner (clear of door z=7..8)
    b.block(13, WALK_Y, 5, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': p.wood})
    b.block(14, WALK_Y, 5, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': p.wood})
    barrel(b, 15, WALK_Y, 5, 'up')
    b.block(12, WALK_Y, 5, 'crafting_table')
    b.block(5, WALK_Y, 5, 'bookshelf')
    b.block(5, WALK_Y + 1, 5, p.pot(2))
    wall_sign(b, 15, 4, 6, 'west', ['区A 检疫卸货', '幼体→区C', '成油→区E/B', ''], p.wood)


def _furnish_zone_b(b, p):
    """Zone B: Reproduction Line (North, x=17..53, z=5..13) & Walkway Boundary (z=14)."""
    # Walkway boundary at z=14: low fence/gate at alcoves, single-layer glass y=3..6 before brood restraints
    for x in range(17, 54):
        if x in (25, 32, 38, 43):
            b.box((x, 3, 14), (x, 8, 14), *p.state(p.post, 'y'))
        elif 26 <= x <= 42 and x not in (40, 41):
            b.box((x, 3, 14), (x, 6, 14), 'glass')
            b.block(x, 7, 14, p.wall_light)
            b.block(x, 8, 14, *p.state(p.band, 'x'))
        elif x in (21, 40, 41, 48):
            b.block(x, 3, 14, f'{p.wood}_fence_gate', {'facing': 'north', 'in_wall': 'false', 'open': 'false', 'powered': 'false'})
            b.block(x, 8, 14, *p.state(p.band, 'x'))
        else:
            b.block(x, 3, 14, p.fence)
            b.block(x, 8, 14, *p.state(p.band, 'x'))

    # West: Preprocessing alcove (x=17..24)
    b.box((18, WALK_Y, 5), (20, WALK_Y, 5), p.planks())
    b.block(19, WALK_Y + 1, 5, 'brewing_stand')
    b.block(21, WALK_Y, 5, 'water_cauldron', {'level': '3'})
    chest(b, 22, 5, 'south', y=WALK_Y)
    chest(b, 23, 5, 'south', y=WALK_Y)
    bench(b, [(18, 7), (19, 7)], 'x', p.wood, y=WALK_Y)
    b.sign(21, WALK_Y, 7, ['1A 预处理位', '去势/防非油药', '插橙汁点滴', ''], '8', p.wood)

    # Center: 4x brood_restraint (facing south) + continuous eastbound conveyor
    restraint_xs = (27, 30, 33, 36)
    for rx in restraint_xs:
        place_brood_restraint(b, rx, 7, 'south', y=WALK_Y, occupied=True)
    # Supply crates & OJ barrels along north service wall
    barrel(b, 27, WALK_Y, 5, 'up')
    chest(b, 30, 5, 'south', y=WALK_Y)
    barrel(b, 33, WALK_Y, 5, 'up')
    b.block(36, WALK_Y, 5, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': p.wood})

    # Eastbound repro conveyor (z=8, x=26..43) ending cleanly at sorting station inside Zone B
    conveyor_run(b, [(x, 8) for x in range(26, 44)], 'east', y=WALK_Y, running=True, stations=((43, 8),))

    # East: Primary sorting station (x=44..53)
    b.box((45, WALK_Y, 8), (47, WALK_Y, 8), p.planks())
    chest(b, 45, 5, 'south', y=WALK_Y)
    chest(b, 47, 5, 'south', y=WALK_Y)
    b.block(49, WALK_Y, 5, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': p.wood})
    b.block(51, WALK_Y, 5, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': p.wood})
    barrel(b, 52, WALK_Y, 6, 'up')
    b.sign(45, WALK_Y, 9, ['1C 初筛分选台', '健康赤油→区C', '淘汰/旧亲→区F', ''], '8', p.wood)


def _furnish_zone_c(b, p):
    """Zone C: Young Pre-sweetening Buffer Pen (SW, x=5..15, z=21..38)."""
    # Dedicated exterior side door on west wall leading out to grassy release yard (x=0..3)
    b.door(4, WALK_Y, 31, 'west', p.wood, 'left')
    b.block(4, 5, 31, *p.state(p.band, 'z'), over=True)
    # Fence around west grassy release yard (x=0..3, z=21..39)
    for z in range(21, 40):
        b.block(0, WALK_Y, z, p.fence)
    for x in range(1, 4):
        b.block(x, WALK_Y, 21, p.fence)
        b.block(x, WALK_Y, 39, p.fence)
    b.block(0, WALK_Y, 31, f'{p.wood}_fence_gate', {'facing': 'west', 'in_wall': 'false', 'open': 'false', 'powered': 'false'}, over=True)
    b.block(1, WALK_Y, 22, p.pot(0))
    b.block(1, WALK_Y, 38, yard_flower(p))

    # Gated baby chute east into Zone D (x=16, z=25)
    b.block(16, WALK_Y, 25, f'{p.wood}_fence_gate', {'facing': 'east', 'in_wall': 'false', 'open': 'false', 'powered': 'false'}, over=True)
    b.block(16, WALK_Y + 1, 25, 'air', over=True)

    # Warm straw nests, bowls, waterers, soft carpet mats
    for nx, nz in ((7, 25), (9, 29), (7, 35)):
        b.block(nx, WALK_Y, nz, 'mcyukkuri:straw_nest', {
            'facing': 'east', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false',
        })
    b.bowl(10, 26, y=WALK_Y, grain=3)
    b.bowl(10, 35, y=WALK_Y, grain=3)
    b.waterer(12, 26, y=WALK_Y, water=8)
    b.waterer(12, 35, y=WALK_Y, water=8)
    for x0, z0, x1, z1, col in ((6, 23, 8, 24, 'yellow'), (8, 27, 10, 28, 'orange'), (9, 32, 11, 33, 'green')):
        for cx in range(x0, x1 + 1):
            for cz in range(z0, z1 + 1):
                if common.name_at(b, cx, WALK_Y, cz) == 'minecraft:air':
                    b.block(cx, WALK_Y, cz, f'{col}_carpet')

    bench(b, [(14, 29), (14, 30), (14, 31)], 'z', p.wood, y=WALK_Y)
    chest(b, 14, 35, 'west', y=WALK_Y)
    b.sign(13, WALK_Y, 23, ['区C 幼体缓冲栏', '自然预甜 10-15', '侧门可领走放归', ''], '4', p.wood)


def yard_flower(p):
    for blk, _ in p.plants:
        if blk:
            return blk
    return 'dandelion'


def _furnish_zone_d(b, p):
    """Zone D: Manju Line (South-Left, x=17..32, z=21..38) with 5-step conveyor + 2C shutter + 2D chiller."""
    # North boundary to walkway (z=20): staff gate + low rail + viewing glass
    for x in range(17, 33):
        if x in (17, 24, 32):
            b.box((x, 3, 20), (x, 8, 20), *p.state(p.post, 'y'))
        elif x in (19, 20):
            b.block(x, 3, 20, f'{p.wood}_fence_gate', {'facing': 'south', 'in_wall': 'false', 'open': 'false', 'powered': 'false'})
            b.block(x, 8, 20, *p.state(p.band, 'x'))
        elif 21 <= x <= 23:
            b.block(x, 3, 20, p.fence)
            b.block(x, 8, 20, *p.state(p.band, 'x'))
        else:
            b.box((x, 3, 20), (x, 5, 20), 'glass')
            b.block(x, 8, 20, *p.state(p.band, 'x'))

    # Continuous conveyor W->E along z=25 (x=17..32), turning south & west into stasis_chiller (31, 28)
    conveyor_run(
        b,
        [(x, 25) for x in range(17, 33)],
        'east',
        y=WALK_Y,
        running=True,
        stations=((20, 25), (25, 25), (32, 25)),
    )
    conveyor_run(b, [(32, 26), (32, 27)], 'south', y=WALK_Y, running=True, stations=((32, 26),))
    place_conveyor(b, 31, 27, 'west', y=WALK_Y, running=True, station=False)

    # 2A: De-accessory & wash station (x=20, z=25)
    b.block(20, WALK_Y, 24, 'water_cauldron', {'level': '3'})
    barrel(b, 19, WALK_Y, 24, 'up')
    b.block(20, WALK_Y, 26, 'mcyukkuri:produce_crate', {'facing': 'north', 'wood': p.wood})
    b.sign(21, WALK_Y, 23, ['2A 去饰清洗', '温水净身', '不安 45-55', ''], '0', p.wood)

    # 2B: Full shave to bald manju form (x=25, z=25)
    b.box((24, WALK_Y, 24), (25, WALK_Y, 24), p.planks())
    chest(b, 26, 24, 'south', y=WALK_Y)
    bench(b, [(24, 26), (25, 26)], 'x', p.wood, y=WALK_Y)
    b.sign(26, WALK_Y, 23, ['2B 全剃无毛', '剪刀剃发定形', '不安 60-72', ''], '0', p.wood)

    # 2C: Fine sweetening station against east wall x=33 shared with Zone F
    campfire_station(b, 30, 26, wood=p.wood, floor_y=FLOOR_Y, open_damper=True)
    # Chimney shaft above campfire (starts at y=7 so cut_y=7 reveals 2C cleanly)
    for cy in range(7, 16):
        b.block(30, cy, 26, 'stone_bricks' if cy < 14 else 'cobblestone_wall', over=True)

    # Controllable shutter window in shared wall x=33 looking straight east into Zone F's 2x2 press_vat
    for sz in (25, 26):
        b.block(33, 3, sz, 'glass', over=True)
        shutter_window(b, 33, 4, sz, 'west', wood='spruce', open_shutter=True)
        b.block(33, 5, sz, 'glass', over=True)
    b.box((33, 3, 27), (33, 5, 27), 'glass', over=True)
    b.sign(29, WALK_Y, 24, ['2C 精细控甜', '开窗威慑+底热', '轻揉刹车禁防药', ''], '0', p.wood)

    # 2D: Stasis chiller + packed blue ice + output chests
    place_stasis_chiller(b, 31, 28, 'north', y=WALK_Y, active=True)
    b.block(31, WALK_Y, 29, 'blue_ice')
    chest(b, 30, 28, 'west', y=WALK_Y)
    chest(b, 30, 29, 'west', y=WALK_Y)
    b.sign(29, WALK_Y, 28, ['2D 假死定型', '冷雾锁甜出箱', '', ''], '12', p.wood)


def _furnish_zone_f(b, p):
    """Zone F: Pressing Line Hub (South-Center, x=34..42, z=21..38) between Zone D and Zone E."""
    # North boundary to walkway (z=20): glass viewing + reject/staff gate at x=40..41
    for x in range(34, 43):
        if x in (34, 39, 42):
            b.box((x, 3, 20), (x, 8, 20), *p.state(p.post, 'y'))
        elif x in (40, 41):
            b.block(x, 3, 20, f'{p.wood}_fence_gate', {'facing': 'south', 'in_wall': 'false', 'open': 'false', 'powered': 'false'})
            b.block(x, 8, 20, *p.state(p.band, 'x'))
        else:
            b.box((x, 3, 20), (x, 6, 20), 'glass')
            b.block(x, 8, 20, *p.state(p.band, 'x'))

    # 4-block westbound intake conveyor from Zone E's gate (43, 25) straight into 2x2 press_vat (37..38, 25..26)
    conveyor_run(b, [(x, 25) for x in range(39, 43)], 'west', y=WALK_Y, running=True)
    place_press_vat(b, 37, 25, y=WALK_Y, stage=1)

    # Orange juice reserve barrels north of vat (clear of D<->F<->E z=25..26 sightline)
    barrel(b, 37, WALK_Y, 24, 'up')
    barrel(b, 38, WALK_Y, 24, 'up')
    barrel(b, 35, WALK_Y, 23, 'up')

    # 2x composters + bone-meal output chests at vat's south discharge lip
    b.block(37, WALK_Y, 27, 'composter', {'level': '6'})
    b.block(38, WALK_Y, 27, 'composter', {'level': '5'})
    chest(b, 36, 27, 'south', y=WALK_Y)
    chest(b, 39, 27, 'south', y=WALK_Y)
    b.sign(37, WALK_Y, 29, ['区F 压榨线', '1档缓压/2档终压', '排渣入堆肥出骨粉', ''], '8', p.wood)


def _furnish_zone_e(b, p):
    """Zone E: Adult Sorting Buffer Pen (South-Right, x=44..53, z=21..38)."""
    # North pen boundary with recessed exterior waste barrel bay at (51, 3, 20)
    for x in range(44, 54):
        if x in (44, 49, 53):
            b.box((x, 3, 20), (x, 8, 20), *p.state(p.post, 'y'))
        elif x in (47, 48):
            b.block(x, 3, 20, f'{p.wood}_fence_gate', {'facing': 'south', 'in_wall': 'false', 'open': 'false', 'powered': 'false'})
            b.block(x, 8, 20, *p.state(p.band, 'x'))
        elif 50 <= x <= 52:
            # Recess rail 1 block south to z=21 so exterior waste barrel sits cleanly outside pen rail at z=20
            b.block(x, 3, 21, p.fence)
            b.block(x, 8, 20, *p.state(p.band, 'x'))
        else:
            b.box((x, 3, 20), (x, 6, 20), 'glass')
            b.block(x, 8, 20, *p.state(p.band, 'x'))
    barrel(b, 51, WALK_Y, 20, 'up')  # Exterior waste barrel for discarded accessories

    # Gated transfer chute at x=43, z=25 feeding onto Zone F's westbound press conveyor
    b.block(43, WALK_Y, 25, f'{p.wood}_fence_gate', {'facing': 'west', 'in_wall': 'false', 'open': 'false', 'powered': 'false'}, over=True)
    b.box((43, 4, 25), (43, 6, 25), 'glass', over=True)

    # Interior pen furnishings: hay, benches, bowl, waterer
    b.block(51, WALK_Y, 34, 'hay_block', {'axis': 'y'})
    b.block(52, WALK_Y, 34, 'hay_block', {'axis': 'y'})
    b.block(52, WALK_Y, 35, 'hay_block', {'axis': 'y'})
    b.block(51, WALK_Y + 1, 34, 'hay_block', {'axis': 'x'})
    bench(b, [(46, 37), (47, 37), (48, 37)], 'x', p.wood, y=WALK_Y)
    b.bowl(49, 32, y=WALK_Y, grain=4)
    b.waterer(50, 32, y=WALK_Y, water=8)
    b.sign(48, WALK_Y, 23, ['区E 成油缓冲栏', '摘饰丢栏外废料桶', '西窗直视压榨槽', ''], '8', p.wood)


def _decorate_and_light(b, p):
    """Hanging lanterns, exterior village hedges/flowers/timber pile, and hidden lighting."""
    # Hanging lanterns inside each zone & down the central walkway
    lantern_spots = [
        (10, 11), (10, 16),                      # Zone A
        (21, 9), (30, 11), (37, 11), (48, 9),    # Zone B
        (20, 17), (28, 17), (36, 17), (44, 17), (51, 17),  # Central Open Walkway
        (10, 28), (10, 34),                      # Zone C
        (21, 28), (28, 28), (24, 34),            # Zone D
        (38, 31), (38, 22),                      # Zone F
        (48, 28), (48, 35),                      # Zone E
    ]
    for lx, lz in lantern_spots:
        hang_lantern(b, lx, lz, 6, EAVES_Y)

    # Exterior village details along North road & South/East aprons
    for x in (5, 6, 7, 14, 15, 16, 18, 20, 24, 26, 30, 32, 36, 38, 42, 44, 48, 50, 52):
        if p.hedge and x % 2 == 0:
            b.block(x, WALK_Y, 3, p.hedge, leaves(p.hedge))
        elif x % 2 == 1:
            b.block(x, WALK_Y, 3, p.pot(x))

    # Stacked timber logs outside East wall (village millhouse craft touch)
    for z in (12, 13, 14):
        b.block(55, WALK_Y, z, p.tree_log, {'axis': 'z'} if p.tree_log.endswith('_log') else None)
    b.block(55, WALK_Y + 1, 13, p.tree_log, {'axis': 'z'} if p.tree_log.endswith('_log') else None)

    connect_all(b)
    light_up(b)


def study(palette=None):
    """Build Style Study A (Village Timber & Stone Millhouse) and return the study spec dict."""
    p = palette or PALETTES['plains']
    b = StudyBuilding('study_a_millhouse', SIZE, palette=p, floor=WALK_Y)

    _build_shell_and_floors(b, p)
    b.strict = True

    _furnish_zone_a(b, p)
    _furnish_zone_b(b, p)
    _furnish_zone_c(b, p)
    _furnish_zone_d(b, p)
    _furnish_zone_f(b, p)
    _furnish_zone_e(b, p)
    _decorate_and_light(b, p)

    staged_bodies = [
        # Repro line: 4 breeders on brood_restraint (facing south) + 3 babies on repro conveyor (moving east)
        {'group': 'repro', 'model': 'reimu', 'scale': 1.0, 'pos': (27.5, 3.625, 7.5), 'yaw_turns': 2, 'face': 'cry'},
        {'group': 'repro', 'model': 'marisa', 'scale': 1.0, 'pos': (30.5, 3.625, 7.5), 'yaw_turns': 2, 'face': 'teary'},
        {'group': 'repro', 'model': 'alice', 'scale': 1.0, 'pos': (33.5, 3.625, 7.5), 'yaw_turns': 2, 'face': 'squeezed_cry'},
        {'group': 'repro', 'model': 'patchouli', 'scale': 1.0, 'pos': (36.5, 3.625, 7.5), 'yaw_turns': 2, 'face': 'blank'},
        {'group': 'repro', 'model': 'reimu', 'scale': 0.35, 'pos': (29.5, 3.375, 8.5), 'yaw_turns': 1, 'face': 'cry'},
        {'group': 'repro', 'model': 'marisa', 'scale': 0.35, 'pos': (34.5, 3.375, 8.5), 'yaw_turns': 1, 'face': 'teary'},
        {'group': 'repro', 'model': 'chen', 'scale': 0.35, 'pos': (39.5, 3.375, 8.5), 'yaw_turns': 1, 'face': 'squeezed_cry'},

        # Dramatic D | F | E triptych:
        # 1 child at Zone D 2B grooming station
        {'group': 'triptych', 'model': 'marisa', 'scale': 0.55, 'pos': (25.5, 3.375, 25.5), 'yaw_turns': 1, 'face': 'teary'},
        # 1 shaved/bald child on Zone D 2C conveyor facing the open shutter window (east)
        {'group': 'triptych', 'model': 'reimu', 'scale': 0.55, 'pos': (32.5, 3.375, 25.5), 'yaw_turns': 1, 'face': 'cry'},
        # 1 child in Zone D 2D stasis_chiller
        {'group': 'triptych', 'model': 'reimu', 'scale': 0.55, 'pos': (31.5, 3.42, 28.5), 'yaw_turns': 2, 'face': 'cold'},
        # 1 adult struggling backward (facing east) on Zone F's westbound press conveyor
        {'group': 'triptych', 'model': 'marisa', 'scale': 1.0, 'pos': (40.5, 3.375, 25.5), 'yaw_turns': 1, 'face': 'squeezed_cry'},
        # 1 adult inside the 2x2 press_vat
        {'group': 'triptych', 'model': 'alice', 'scale': 1.0, 'pos': (38.0, 3.25, 26.0), 'yaw_turns': 3, 'face': 'squeezed_cry'},
        # 2 adults watching in Zone E by the permanent clear glass wall (x=43)
        {'group': 'triptych', 'model': 'chen', 'scale': 1.0, 'pos': (44.5, 3.0, 27.5), 'yaw_turns': 3, 'face': 'smug'},
        {'group': 'triptych', 'model': 'reimu', 'scale': 1.0, 'pos': (44.5, 3.0, 29.5), 'yaw_turns': 3, 'face': 'cry'},
    ]

    return {
        'id': 'study_a',
        'title': '方案 A · 乡间木石工坊',
        'subtitle': '与原版平原村庄同源的木石坡顶工坊，轴线紧凑、一眼贯通',
        'summary_zh': (
            '采用原版平原村庄的圆石基座、去皮橡木构架、白陶土填墙与橡木坡顶，'
            '中央走道上方抬起采光天窗脊顶，北向门廊迎村道，西侧设草坪放归小院。'
            '北翼生殖线与南翼「馒头线 D｜居中压榨线 F｜成油缓冲 E」沿 5 格宽开放操作走道直通互望。'
        ),
        'pros_zh': [
            '建筑语言与原版村庄零违和，木石基座和坡顶天窗辨识度高',
            '中央 5 格宽开放走道北望产台、南望三联区，视线极短无死角',
            '区 B 淘汰通道直对区 F 北门，区 D 2C 与区 F 压榨槽贴墙对视仅隔 4 格',
        ],
        'cons_zh': [
            '东西跨度达 56 格，对村外平地连续纵深要求略高',
            '两翼坡顶加高脊天窗结构较讲究，跨群系导出需保留坡顶/平顶分支',
        ],
        'building': b,
        'cut_y': 7,
        'plan_cut_y': 5,
        'zones': {
            'A': (5, 5, 15, 19, '区 A · 接待检疫'),
            'B': (17, 5, 53, 13, '区 B · 生殖线区'),
            'C': (5, 21, 15, 38, '区 C · 幼体缓冲栏'),
            'D': (17, 21, 32, 38, '区 D · 馒头线区'),
            'F': (34, 21, 42, 38, '区 F · 压榨线区'),
            'E': (44, 21, 53, 38, '区 E · 成油缓冲栏'),
        },
        'plan_labels': [
            (10.0, 2.0, '北向门廊主入口'),
            (10.0, 12.5, '区 A 接待检疫'),
            (20.5, 9.5, '1A 预处理'),
            (31.5, 6.2, '1B 固定产台×4'),
            (48.0, 9.5, '1C 初筛分选'),
            (32.0, 17.0, '中央开放操作走道（5格宽）'),
            (2.0, 30.5, '放归草坪小院'),
            (10.0, 29.5, '区 C 幼体缓冲'),
            (20.0, 22.2, '2A 去饰清洗'),
            (25.0, 27.6, '2B 全剃无毛'),
            (30.5, 22.2, '2C 精细控甜'),
            (29.5, 31.2, '2D 假死定型'),
            (38.0, 22.0, '2×2 压榨槽'),
            (38.0, 31.5, '堆肥->骨粉'),
            (49.0, 33.8, '区 E 成油缓冲'),
            (51.2, 19.3, '栏外废料桶'),
        ],
        'conveyor_arrows': [
            ((26.5, 8.5), (43.5, 8.5), '#9333ea'),
            ((43.5, 9.5), (41.0, 25.0), '#dc2626'),
            ((15.5, 25.5), (17.5, 25.5), '#ea580c'),
            ((17.5, 25.5), (32.5, 25.5), '#ea580c'),
            ((32.5, 25.5), (32.5, 27.5), '#ea580c'),
            ((32.5, 27.5), (31.5, 28.5), '#ea580c'),
            ((43.0, 25.5), (38.5, 25.5), '#dc2626'),
        ],
        'sightlines': [
            ((32.5, 26.2), (36.8, 26.2), 'D<->F 可开合威慑窗'),
            ((38.8, 28.0), (44.5, 28.0), 'F<->E 常开单层玻璃'),
            ((32.0, 14.5), (32.0, 10.5), '走道<->区B 平视产台'),
        ],
        'repro_cam': dict(
            center=(34.5, 0.0, 8.5),
            az=math.pi - 0.35,
            el=0.50,
            span=10.5,
            focus_y=4.0,
            clip=(17, 4, 53, 13),
            y_max=6,
        ),
        'triptych_cam': dict(
            center=(35.5, 0.0, 27.5),
            az=math.pi - 0.25,
            el=0.55,
            span=13.0,
            focus_y=3.8,
            clip=(17, 20, 53, 37),
            y_max=6,
        ),
        'staged_bodies': staged_bodies,
    }


if __name__ == '__main__':
    common.verify_study(study())
