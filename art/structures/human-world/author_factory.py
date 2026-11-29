"""Showa-era Red-Brick Industrial Yukkuri Processing Plant (`factory_plant`, 68 x 19 x 48).

Promotes Style Study B (Red-Brick & Timber Industrial Hall) with a process-first
zero-backtrack counter-clockwise layout exported to
`src/main/resources/data/mcyukkuri/structure/factory_plant.nbt`.

Coordinate convention (68 x 19 x 48, x east, y up, z south):
- North loading forecourt & double cart gates: z = 0..5 (ENTRANCE_X = 12, center of gate x = 12..13)
- Main red-brick & dark-timber hall: x = 6..65 (interior 7..64), z = 6..43 (interior 7..42)
- West & South fenced grassy adoption yard: x = 0..5, z = 24..47 and x = 0..20, z = 44..47
- Foundation y = 0..2, Floor y = 3, Walking surface y = 4, Main eaves y = 10, Monitor ridge y = 17
- Zone A (NW reception & quarantine): x = 7..18, z = 7..24
- Zone B (North reproduction line, flows EAST -> WEST): x = 19..64, z = 7..17
- Grand Central Operating Floor (6-block open aisle): x = 19..64, z = 19..24
- Zone C (SW young pre-sweetening buffer): x = 7..17, z = 26..42
- Zone D (South-Left manju line, 2A->2B->2C->2D->2E, Reimu & Marisa ONLY): x = 19..34, z = 26..42
- Zone F (South-Center elevated gravity-fed pressing bay): x = 36..51, z = 26..42
- Zone E (South-Right adult sorting buffer pen): x = 53..64, z = 26..42
"""
from collections import deque
import json
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import build
from build import (
    Building, barrel, byte, compound, integer, light_up, marker,
    name_at, sequence, slab, stairs, string,
)
from palette import link, pick

sys.path.insert(0, str(build.ROOT / 'scripts'))
from furniture_placement import joined

NAME = 'factory_plant'
SIZE = [68, 19, 48]
ENTRANCE_X = 12
FLOOR_Y = 3
WALK_Y = 4
EAVES_Y = 10
RIDGE_Y = 17

WOOD = 'dark_oak'
TRIM_WOOD = 'spruce'
PANE = {'north': 'false', 'south': 'false', 'east': 'false', 'west': 'false', 'waterlogged': 'false'}
DIRS = {'north': (0, -1), 'south': (0, 1), 'east': (1, 0), 'west': (-1, 0)}

ZONES = {
    'A': (7, 7, 18, 24),
    'B': (19, 7, 64, 17),
    'C': (7, 26, 17, 42),
    'D': (19, 26, 34, 42),
    'F': (36, 26, 51, 42),
    'E': (53, 26, 64, 42),
}

RAIL_BLOCKS = {
    'minecraft:rail',
    'minecraft:powered_rail',
    'minecraft:detector_rail',
    'minecraft:activator_rail',
}


def relative(origin, target):
    """Integer [dx, dy, dz] offset from `origin` cell to `target` cell."""
    return sequence(3, [int(b - a) for a, b in zip(origin, target)])


def site_marker(b, cell, tag, data=None, yaw=180.0):
    """Place a TownMarkers-compatible marker entity at `cell`."""
    x, y, z = cell
    y_pos = y + 0.5 if tag.endswith('corner') else y
    marker(b, x + 0.5, y_pos, z + 0.5, tag, data, yaw)


def brick_at(x, y, z, salt=13):
    """Weathered Showa-era red-brick masonry mix (bricks + mud_bricks, never >6x6 plain patch)."""
    return pick((('bricks', 74), ('mud_bricks', 26)), x + y * 3, z + y * 5, salt)


def plinth_at(x, z):
    return pick((('deepslate_bricks', 70), ('stone_bricks', 30)), x, z, 19)


def cobble_at(x, z):
    return pick((('cobblestone', 62), ('mossy_cobblestone', 14), ('stone_bricks', 14), ('gravel', 10)), x, z, 23)


def gate_props(facing, open_gate='false'):
    return {'facing': facing, 'open': open_gate, 'powered': 'false', 'in_wall': 'false'}


def rail_block(b, x, z, shape='east_west', y=WALK_Y, kind='rail', powered=None):
    """Place a vanilla rail block with explicit waterlogged='false' and powered state when applicable."""
    props = {'shape': shape, 'waterlogged': 'false'}
    if kind != 'rail':
        props['powered'] = 'true' if powered else 'false'
    b.block(x, y, z, kind, props, over=True)


def lever_block(b, x, y, z, facing='south', face='floor', powered=False):
    b.block(x, y, z, 'lever', {
        'face': face,
        'facing': facing,
        'powered': 'true' if powered else 'false',
    }, over=True)


def door_pair(b, x, z, facing, kind='waxed_copper', y=WALK_Y):
    """A 2-wide double door hinged on outer sides; north/south runs along +x, east/west along +z."""
    along = (1, 0) if facing in ('north', 'south') else (0, 1)
    first = 'left' if facing in ('north', 'east') else 'right'
    second = 'right' if first == 'left' else 'left'
    b.door(x, y, z, facing, kind, first)
    b.door(x + along[0], y, z + along[1], facing, kind, second)


def chest(b, x, z, facing, y=WALK_Y, chest_type='single'):
    b.block(x, y, z, 'chest', {'facing': facing, 'type': chest_type, 'waterlogged': 'false'},
            {'id': string('minecraft:chest')})


def double_chest_x(b, x_west, z, facing, y=WALK_Y):
    """Place a horizontal (x, x+1) vanilla double chest with matching left/right types."""
    # In vanilla ChestBlock, ChestType.LEFT connects to facing.getClockWise():
    # facing='north' -> clockwise is east (+x) so west cell is 'left', east cell is 'right';
    # facing='south' -> clockwise is west (-x) so west cell is 'right', east cell is 'left'.
    west_type = 'left' if facing == 'north' else 'right'
    east_type = 'right' if west_type == 'left' else 'left'
    chest(b, x_west, z, facing, y=y, chest_type=west_type)
    chest(b, x_west + 1, z, facing, y=y, chest_type=east_type)


def wall_sign(b, x, y, z, facing, lines, wood=TRIM_WOOD):
    b.wall_sign(x, y, z, lines, facing, wood)


def place_carpet(b, x0, z0, x1, z1, color, y=WALK_Y):
    """Place carpet on free floor cells at walking height y (avoiding build.carpet's y=3 hardcode)."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if name_at(b, x, y, z) == 'minecraft:air':
                b.block(x, y, z, f'{color}_carpet')


def bench(b, cells, axis, wood='oak', y=WALK_Y):
    for (x, z), props in joined('wooden_bench', cells, axis, wood).items():
        b.block(x, y, z, 'mcyukkuri:wooden_bench', props, over=True)


def hang_lantern(b, x, z, y, ceiling_y):
    """Hang a lantern on a chain down from ceiling_y to y."""
    for cy in range(y + 1, ceiling_y):
        if name_at(b, x, cy, z) == 'minecraft:air':
            b.block(x, cy, z, 'chain', {'axis': 'y', 'waterlogged': 'false'})
    if name_at(b, x, y, z) == 'minecraft:air':
        b.block(x, y, z, 'lantern', {'hanging': 'true', 'waterlogged': 'false'})


def glass_wall(b, x0, z0, x1, z1, y0=WALK_Y, y1=7):
    """Single-layer full-block clear glass partition."""
    b.box((x0, y0, z0), (x1, y1, z1), 'glass')


def shutter_window(b, x, y, z, trapdoor_facing, wood=TRIM_WOOD, open_shutter=False):
    """Single-layer intimidation glass at (x,y,z) plus a hinged trapdoor shutter on the D-side face."""
    b.block(x, y, z, 'glass', over=True)
    dx, dz = DIRS[trapdoor_facing]
    b.block(x + dx, y, z + dz, f'{wood}_trapdoor', {
        'facing': trapdoor_facing,
        'half': 'top',
        'open': 'true' if open_shutter else 'false',
        'powered': 'false',
        'waterlogged': 'false',
    }, over=True)


def sweeten_pad_stack(b, x, z, wood=TRIM_WOOD, lit=False, open_damper=False):
    """3-layer thermal sweetening stack under open pad (x, 4, z):
    y=1 campfire (over y=0 hearth), y=2 spruce_trapdoor damper, y=3 iron_trapdoor grate."""
    b.block(x, 0, z, 'stone_bricks', over=True)
    b.block(x, 1, z, 'campfire', {
        'facing': 'north',
        'lit': 'true' if lit else 'false',
        'signal_fire': 'false',
        'waterlogged': 'false',
    }, over=True)
    b.block(x, 2, z, f'{wood}_trapdoor', {
        'facing': 'north',
        'half': 'top',
        'open': 'true' if open_damper else 'false',
        'powered': 'false',
        'waterlogged': 'false',
    }, over=True)
    b.block(x, FLOOR_Y, z, 'iron_trapdoor', {
        'facing': 'north',
        'half': 'top',
        'open': 'false',
        'powered': 'false',
        'waterlogged': 'false',
    }, over=True)


def connect_all(b):
    """Update connection flags on glass_pane, iron_bars, fences, and stone/brick walls."""
    from check_structure import full_block, transparent
    for (x, y, z), (n, p, nbt) in list(b.blocks.items()):
        if n == 'minecraft:glass_pane':
            props = dict(p)
            for d, (dx, dz) in DIRS.items():
                m = name_at(b, x + dx, y, z + dz)
                props[d] = 'true' if m in ('minecraft:glass_pane', 'minecraft:glass') or (
                    m != 'minecraft:air' and not transparent(m)) else 'false'
            b.blocks[x, y, z] = (n, props, nbt)
        elif n == 'minecraft:iron_bars':
            props = dict(p)
            for d, (dx, dz) in DIRS.items():
                m = name_at(b, x + dx, y, z + dz)
                props[d] = 'true' if m in ('minecraft:iron_bars', 'minecraft:glass', 'minecraft:glass_pane') or full_block(m) else 'false'
            b.blocks[x, y, z] = (n, props, nbt)
        elif n.endswith('_fence') or n.endswith('_wall'):
            sides = []
            for d, (dx, dz) in DIRS.items():
                m = name_at(b, x + dx, y, z + dz)
                if m == n or m.endswith('_fence_gate') or full_block(m):
                    sides.append(d)
            b.blocks[x, y, z] = (n, link(n, sides), nbt)


def build_foundation_and_grounds(b):
    """Foundation slab (y=0..2), exterior forecourt, adoption yard, zone floors (y=3), and Zone F sump pit."""
    B = b.box
    B((0, 0, 0), (67, 2, 47), 'stone_bricks')

    for x in range(68):
        for z in range(48):
            if 6 <= x <= 65 and 6 <= z <= 43:
                continue
            if z <= 5 and 4 <= x <= 65:
                b.block(x, FLOOR_Y, z, cobble_at(x, z))
            elif (0 <= x <= 5 and 24 <= z <= 47) or (0 <= x <= 20 and 44 <= z <= 47):
                b.block(x, FLOOR_Y, z, 'grass_block', {'snowy': 'false'})
            else:
                b.block(x, FLOOR_Y, z, pick((('cobblestone', 45), ('andesite', 30), ('gravel', 25)), x, z, 31))

    B((6, FLOOR_Y, 6), (65, FLOOR_Y, 43), 'stone_bricks')

    for x in range(2, 6):
        for z in (34, 35):
            b.block(x, FLOOR_Y, z, cobble_at(x, z), over=True)

    # Zone A: stone_bricks border + 7x8 open dry polished_andesite quarantine floor
    B((7, FLOOR_Y, 7), (18, FLOOR_Y, 24), 'stone_bricks')
    B((11, FLOOR_Y, 10), (17, FLOOR_Y, 17), 'polished_andesite')

    # Zone B: smooth_stone work floor, oak_planks under East preprocessing, brick curb behind maternity row
    B((19, FLOOR_Y, 7), (64, FLOOR_Y, 17), 'smooth_stone')
    B((57, FLOOR_Y, 7), (64, FLOOR_Y, 17), 'oak_planks')
    B((34, FLOOR_Y, 10), (50, FLOOR_Y, 10), 'bricks')

    # Grand Central Operating Floor (x=19..64, z=19..24, 6 blocks wide)
    for x in range(19, 65):
        for z in range(19, 25):
            if z in (19, 24):
                b.block(x, FLOOR_Y, z, 'stone_bricks')
            elif 48 <= x <= 51:
                b.block(x, FLOOR_Y, z, 'cracked_stone_bricks' if x in (49, 50) else 'stone_bricks')
            else:
                b.block(x, FLOOR_Y, z, 'polished_andesite')

    # Zone C: warm timber floor
    B((7, FLOOR_Y, 26), (17, FLOOR_Y, 42), 'spruce_planks')
    B((8, FLOOR_Y, 29), (16, FLOOR_Y, 39), 'oak_planks')

    # Zone D: sanitary polished_andesite + stone_bricks trim
    B((19, FLOOR_Y, 26), (34, FLOOR_Y, 42), 'polished_andesite')
    B((19, FLOOR_Y, 26), (34, FLOOR_Y, 26), 'stone_bricks')
    B((19, FLOOR_Y, 42), (34, FLOOR_Y, 42), 'stone_bricks')

    # Zone F: wet industrial deepslate_bricks + stone_bricks drain border + carved sump pit & 2-step stair
    B((36, FLOOR_Y, 26), (51, FLOOR_Y, 42), 'stone_bricks')
    B((39, FLOOR_Y, 29), (47, FLOOR_Y, 37), 'deepslate_bricks')
    # Sump pit walls & floors: x=41..42, z=32..35
    B((41, 1, 33), (42, 1, 34), 'deepslate_bricks', over=True)
    B((41, 2, 34), (42, 3, 34), 'air', over=True)   # standing pit floor at y=2 (open y=2..5)
    B((41, 2, 35), (42, 2, 35), 'bricks', over=True)  # brick step top at y=2 (standing y=3)
    B((41, 3, 35), (42, 3, 35), 'air', over=True)     # open y=3..5 above step
    B((41, 2, 33), (42, 3, 33), 'air', over=True)     # recess & open clearance for bone-meal double chest

    # Zone E: smooth_stone + oak_planks pen floor
    B((53, FLOOR_Y, 26), (64, FLOOR_Y, 42), 'smooth_stone')
    B((53, FLOOR_Y, 31), (64, FLOOR_Y, 41), 'oak_planks')


def build_outer_walls(b):
    """Red-brick exterior walls (x=6..65, z=6..43), deepslate plinth, brick pilasters, tall arched windows."""
    B = b.box
    north_piers = {6, 10, 15, 20, 26, 32, 38, 44, 50, 56, 61, 65}
    south_piers = {6, 12, 18, 24, 30, 35, 41, 46, 52, 58, 65}
    side_piers = {6, 12, 18, 25, 31, 37, 43}

    for z, piers in ((6, north_piers), (43, south_piers)):
        for x in range(6, 66):
            b.block(x, 4, z, plinth_at(x, z))
            if x in piers:
                B((x, 4, z), (x, 9, z), 'deepslate_bricks' if z == 6 and x in (10, 15) else 'stone_bricks')
            else:
                for y in range(5, 10):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, EAVES_Y, z, f'{WOOD}_log', {'axis': 'x'})

    for x in (6, 65):
        for z in range(7, 43):
            b.block(x, 4, z, plinth_at(x, z))
            if z in side_piers:
                B((x, 4, z), (x, 9, z), 'stone_bricks')
            else:
                for y in range(5, 10):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, EAVES_Y, z, f'{WOOD}_log', {'axis': 'z'})

    for x0 in (22, 28, 34, 40, 46, 52, 57, 62):
        B((x0, 5, 6), (x0 + 2, 8, 6), 'glass', over=True)
        stairs(b, x0, 8, 6, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 8, 6, 'brick', 'west', 'top')

    for x0 in (20, 26, 37, 42, 48, 54, 60):
        B((x0, 5, 43), (x0 + 2, 8, 43), 'glass', over=True)
        stairs(b, x0, 8, 43, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 8, 43, 'brick', 'west', 'top')
    for x0 in (8, 14):
        B((x0, 7, 43), (x0 + 2, 7, 43), 'glass', over=True)

    for z0 in (8, 14, 20):
        B((6, 5, z0), (6, 8, z0 + 2), 'glass', over=True)
        stairs(b, 6, 8, z0, 'brick', 'south', 'top')
        stairs(b, 6, 8, z0 + 2, 'brick', 'north', 'top')
    for z0 in (27, 39):
        B((6, 6, z0), (6, 7, z0 + 1), 'glass', over=True)

    for z0 in (8, 14, 20, 27, 33, 39):
        B((65, 5, z0), (65, 8, z0 + 2), 'glass', over=True)
        stairs(b, 65, 8, z0, 'brick', 'south', 'top')
        stairs(b, 65, 8, z0 + 2, 'brick', 'north', 'top')

    # North facade main entrance archway opening (x=12..13 double door, x=11 & 14 sidelights)
    B((11, 4, 6), (14, 7, 6), 'air', over=True)
    b.block(11, 4, 6, 'deepslate_bricks', over=True)
    b.block(14, 4, 6, 'deepslate_bricks', over=True)
    B((11, 5, 6), (11, 6, 6), 'glass', over=True)
    B((14, 5, 6), (14, 6, 6), 'glass', over=True)
    stairs(b, 11, 7, 6, 'brick', 'east', 'top')
    stairs(b, 14, 7, 6, 'brick', 'west', 'top')

    # Zone C dedicated exterior side door opening (x=6, z=34..35)
    B((6, 4, 34), (6, 6, 35), 'air', over=True)
    B((6, 6, 34), (6, 6, 35), f'{WOOD}_planks', over=True)


def build_forecourt_and_yard(b):
    """Cobblestone loading forecourt with double cart gates at z=0, covered brick archway, and SW adoption yard."""
    B = b.box
    for x in range(6, 22):
        if 10 <= x <= 15:
            continue
        b.block(x, 4, 0, plinth_at(x, 0))
        b.block(x, 5, 0, brick_at(x, 5, 0))
        b.block(x, 6, 0, 'stone_brick_wall')

    for px in (9, 16):
        B((px, 4, 0), (px, 7, 0), 'deepslate_bricks')
        b.block(px, 8, 0, 'stone_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
        b.block(px, 7, 1, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    B((10, 7, 0), (15, 7, 0), f'{WOOD}_log', {'axis': 'x'})
    B((10, 8, 0), (15, 8, 0), f'{TRIM_WOOD}_slab', {'type': 'bottom', 'waterlogged': 'false'})
    for gx in (10, 11, 14, 15):
        b.block(gx, 4, 0, f'{WOOD}_fence_gate', gate_props('south', 'true'))

    for px in (10, 15):
        B((px, 4, 3), (px, 7, 3), 'bricks')
        b.block(px, 4, 3, 'deepslate_bricks', over=True)
    B((10, 8, 3), (15, 8, 5), f'{WOOD}_planks')
    for x in range(10, 16):
        if x in (11, 14):
            stairs(b, x, 7, 3, 'brick', 'south', 'top')
        slab(b, x, 9, 4, TRIM_WOOD)
        stairs(b, x, 8, 2, TRIM_WOOD, 'north')
        b.block(x, 9, 5, f'{TRIM_WOOD}_stairs', {'facing': 'south', 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'})
    B((11, 4, 3), (14, 6, 5), 'air', over=True)
    B((11, 7, 4), (14, 7, 5), 'air', over=True)

    for x in range(22, 66):
        if x % 6 == 0:
            b.block(x, 4, 0, 'stone_bricks')
            b.block(x, 5, 0, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
        elif x % 2 == 0:
            b.block(x, 4, 0, 'cobblestone_wall')

    for z in range(24, 48):
        b.block(0, 4, z, 'oak_fence')
    for x in range(1, 6):
        b.block(x, 4, 24, 'oak_fence')
    for x in range(1, 21):
        b.block(x, 4, 47, 'oak_fence')
    for z in range(44, 47):
        b.block(20, 4, z, 'oak_fence')
    b.block(0, 4, 34, 'oak_fence_gate', gate_props('west', 'false'), over=True)
    b.block(0, 4, 35, 'oak_fence_gate', gate_props('west', 'false'), over=True)
    for x, z, plant in ((2, 28, 'dandelion'), (3, 31, 'poppy'), (2, 39, 'short_grass'), (4, 42, 'dandelion'), (10, 45, 'poppy'), (15, 45, 'short_grass')):
        b.block(x, 4, z, plant)
    b.block(4, 4, 26, 'hay_block', {'axis': 'y'})
    b.block(1, 4, 45, 'oak_planks')
    b.block(5, 4, 24, 'oak_fence')
    b.block(5, 5, 24, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    b.block(0, 5, 33, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    b.block(0, 5, 47, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})


def build_interior_partitions(b, active_demo=False):
    """Zone partitions: clear glass sightlines, acoustic C/D barrier, raised D/F shutter wall, F/E glass wall."""
    B = b.box

    # 1. Zone A east wall (x = 18, z = 7..18)
    for z in range(7, 19):
        b.block(18, 4, z, 'bricks')
        for y in range(5, 10):
            b.block(18, y, z, brick_at(18, y, z))
    B((18, 4, 9), (18, 5, 10), 'air', over=True)
    B((18, 5, 13), (18, 7, 16), 'glass', over=True)
    B((18, 8, 19), (18, 9, 24), f'{WOOD}_log', {'axis': 'z'})

    # 2. Zone A / Zone C partition (z = 25, x = 7..17)
    for x in range(7, 18):
        b.block(x, 4, 25, 'bricks')
        for y in range(5, 10):
            b.block(x, y, 25, brick_at(x, y, 25))
    B((11, 4, 25), (12, 5, 25), 'air', over=True)
    B((14, 5, 25), (16, 7, 25), 'glass', over=True)

    # 3. Zone B / Central Operating Floor partition (z = 18, x = 19..64)
    for x in range(19, 65):
        b.block(x, 4, 18, 'bricks')
        B((x, 5, 18), (x, 7, 18), 'glass')
        b.block(x, 8, 18, brick_at(x, 8, 18))
        b.block(x, 9, 18, f'{WOOD}_log', {'axis': 'x'})
    for x in (20, 21, 25, 26, 48, 49, 60, 61):
        B((x, 5, 18), (x, 7, 18), 'iron_bars', dict(PANE), over=True)
    B((22, 4, 18), (23, 5, 18), 'air', over=True)
    B((56, 4, 18), (57, 5, 18), 'air', over=True)

    # 4. South Hall north wall facing Central Operating Floor (z = 25, x = 18..64)
    for x in range(18, 65):
        if x in (18, 35, 52):
            for y in range(4, 10):
                b.block(x, y, 25, 'stone_bricks' if y == 4 else brick_at(x, y, 25))
            continue
        b.block(x, 4, 25, 'bricks')
        B((x, 5, 25), (x, 7, 25), 'glass')
        b.block(x, 8, 25, brick_at(x, 8, 25))
        b.block(x, 9, 25, f'{WOOD}_log', {'axis': 'x'})
    for dx in (22, 37, 57):
        B((dx, 4, 25), (dx + 1, 5, 25), 'air', over=True)

    # 5. Zone C / Zone D solid brick-and-oak acoustic partition (x = 18, z = 26..42, NO glass!)
    for z in range(26, 43):
        b.block(18, 4, z, 'deepslate_bricks')
        for y in range(5, 10):
            b.block(18, y, z, f'{WOOD}_planks' if y in (5, 8) and z % 2 == 0 else brick_at(18, y, z))
    B((18, 4, 27), (18, 5, 28), 'air', over=True)
    b.block(18, 4, 31, 'oak_fence_gate', gate_props('east', 'false'), over=True)
    b.block(18, 5, 31, 'air', over=True)

    # 6. Zone D / Zone F shared wall (x = 35, z = 26..42) with raised shutter_window at y=5, z=31..33
    for z in range(26, 43):
        b.block(35, 4, z, 'bricks')
        for y in range(5, 10):
            b.block(35, y, z, brick_at(35, y, z))
    for z in (31, 32, 33):
        shutter_window(b, 35, 5, z, 'west', TRIM_WOOD, open_shutter=active_demo)
    b.block(35, 4, 30, 'oak_fence_gate', gate_props('east', 'false'), over=True)
    b.block(35, 5, 30, 'air', over=True)

    # 7. Zone F / Zone E permanent single-layer clear glass wall (x = 52, z = 26..42, y=4..7)
    glass_wall(b, 52, 26, 52, 42, y0=4, y1=7)
    for z in range(26, 43):
        b.block(52, 8, z, brick_at(52, 8, z))
        b.block(52, 9, z, f'{WOOD}_log', {'axis': 'z'})
    b.block(52, 4, 31, 'oak_fence_gate', gate_props('west', 'false'), over=True)
    b.block(52, 5, 31, 'air', over=True)


def build_trusses_and_roof(b):
    """Heavy dark-oak/spruce trusses (y=10..16), stepped monitor skylight roof (y=10..17), brick chimney stack."""
    B = b.box

    for tx in (12, 18, 24, 30, 36, 42, 48, 54, 60):
        for z in range(7, 43):
            b.block(tx, 10, z, f'{WOOD}_log', {'axis': 'z'})
        for pz in (14, 24, 25, 35):
            top = 16 if pz in (24, 25) else 14
            B((tx, 11, pz), (tx, top, pz), f'{WOOD}_log', {'axis': 'y'})
        b.block(tx, 11, 10, f'stripped_{WOOD}_log', {'axis': 'y'})
        b.block(tx, 11, 39, f'stripped_{WOOD}_log', {'axis': 'y'})
        B((tx, 14, 15), (tx, 14, 34), f'{WOOD}_log', {'axis': 'z'})

    for x in range(5, 67):
        is_trim = x in (5, 6, 65, 66) or x % 12 == 0
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        slab(b, x, 10, 5, mat)
        stairs(b, x, 10, 6, mat, 'south')
        slab(b, x, 11, 7, mat)
        slab(b, x, 11, 8, mat)
        stairs(b, x, 11, 9, mat, 'south')
        slab(b, x, 12, 10, mat)
        slab(b, x, 12, 11, mat)
        slab(b, x, 12, 12, mat)
        stairs(b, x, 12, 13, mat, 'south')

        slab(b, x, 10, 44, mat)
        stairs(b, x, 10, 43, mat, 'north')
        slab(b, x, 11, 42, mat)
        slab(b, x, 11, 41, mat)
        stairs(b, x, 11, 40, mat, 'north')
        slab(b, x, 12, 39, mat)
        slab(b, x, 12, 38, mat)
        slab(b, x, 12, 37, mat)
        stairs(b, x, 12, 36, mat, 'north')

    for x in (6, 65):
        for z in range(7, 14):
            top_y = 11 if z <= 9 else 12
            for y in range(10, top_y):
                b.block(x, y, z, brick_at(x, y, z))
        for z in range(36, 43):
            top_y = 11 if z >= 40 else 12
            for y in range(10, top_y):
                b.block(x, y, z, brick_at(x, y, z))

    for z in (14, 35):
        for x in range(6, 66):
            b.block(x, 12, z, f'{WOOD}_planks')
            if x in (6, 12, 18, 24, 30, 36, 42, 48, 54, 60, 65):
                b.block(x, 13, z, f'{WOOD}_log', {'axis': 'y'})
            else:
                b.block(x, 13, z, 'glass')
            b.block(x, 14, z, f'{WOOD}_log', {'axis': 'x'})

    for x in range(5, 67):
        is_trim = x in (5, 6, 65, 66) or x % 12 == 0
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        skylight = (not is_trim) and (x % 6 in (2, 3, 4))
        for z in range(14, 36):
            front = z <= 24
            d = min(z - 14, 35 - z)
            if d in (0, 1):
                if d == 0:
                    slab(b, x, 15, z, mat)
                else:
                    stairs(b, x, 15, z, mat, 'south' if front else 'north')
            elif d in (2, 3, 4, 5):
                if skylight and d in (3, 4):
                    b.block(x, 16, z, 'glass')
                elif d in (2, 3):
                    slab(b, x, 16, z, mat)
                elif d == 4:
                    stairs(b, x, 16, z, mat, 'south' if front else 'north')
                else:
                    slab(b, x, 16, z, mat, 'top')
            else:
                if skylight and d in (7, 8):
                    b.block(x, 17, z, 'glass')
                elif d >= 9:
                    slab(b, x, 17, z, 'deepslate_brick')
                else:
                    slab(b, x, 17, z, mat)

    for x in (6, 65):
        for z in range(15, 35):
            d = min(z - 14, 35 - z)
            top_y = 15 if d <= 1 else (16 if d <= 5 else 17)
            for y in range(11, top_y):
                if 21 <= z <= 28 and 13 <= y <= 15:
                    b.block(x, y, z, 'glass')
                else:
                    b.block(x, y, z, brick_at(x, y, z))

    for x in (31, 32):
        for z in (30, 31):
            b.block(x, 9, z, 'deepslate_bricks', over=True)
            for y in range(10, 17):
                b.block(x, y, z, brick_at(x, y, z, salt=41), over=True)
            b.block(x, 17, z, 'brick_wall', over=True)


def furnish_zones(b, active_demo=False):
    """Place doors, machines, vanilla rail tracks, gravity pits, signs, furniture, barrels, and lanterns."""
    b.strict = True
    occ = 'true' if active_demo else 'false'

    # ---- Doors ----
    door_pair(b, 12, 6, 'north', kind=WOOD, y=WALK_Y)
    door_pair(b, 18, 9, 'west', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 11, 25, 'north', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 6, 34, 'west', kind=WOOD, y=WALK_Y)
    door_pair(b, 18, 27, 'west', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 22, 18, 'south', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 56, 18, 'south', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 22, 25, 'north', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 37, 25, 'north', kind='waxed_copper', y=WALK_Y)
    door_pair(b, 57, 25, 'north', kind='waxed_copper', y=WALK_Y)

    # ---- Forecourt Signs & Crates (all solid-backed) ----
    wall_sign(b, 12, 7, 1, 'south', ['红砖油库里加工厂', 'SHOWA YUKKURI', 'PROCESSING HALL', ''])
    wall_sign(b, 10, 6, 2, 'north', ['接待 · 入厂检疫', 'A区 · 前庭入口', '', ''])
    for x, z, facing in ((7, 2, 'east'), (8, 2, 'east'), (17, 2, 'west'), (18, 2, 'west')):
        b.block(x, WALK_Y, z, 'mcyukkuri:produce_crate', {'facing': facing, 'wood': TRIM_WOOD},
                {'id': string('mcyukkuri:produce_crate')})
    barrel(b, 7, WALK_Y, 4, 'up')
    barrel(b, 18, WALK_Y, 4, 'up')
    b.block(19, WALK_Y, 2, 'hay_block', {'axis': 'y'})
    b.block(20, WALK_Y, 2, 'hay_block', {'axis': 'y'})

    # ---- Zone A: Reception & Quarantine (x=7..18, z=7..24) ----
    for z in range(10, 15):
        b.block(9, WALK_Y, z, 'oak_planks')
        slab(b, 9, WALK_Y + 1, z, 'oak')
    bench(b, [(7, 11), (7, 12), (7, 13)], 'z', wood='oak', y=WALK_Y)
    wall_sign(b, 7, 6, 11, 'east', ['厂务告示板', '先去饰清洗全剃', '再精细控甜定型', '禁对馒头原料用防药'])
    wall_sign(b, 7, 6, 13, 'east', ['工头接待处', '对话领活 · 领养良油', '外勤入厂开篮分流', ''])
    chest(b, 8, 8, 'south', y=WALK_Y)
    for x, z in ((15, 7), (16, 7), (17, 7), (17, 8)):
        b.block(x, WALK_Y, z, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': 'oak'},
                {'id': string('mcyukkuri:produce_crate')})
    barrel(b, 14, WALK_Y, 7, 'up')
    barrel(b, 14, WALK_Y, 8, 'up')
    chest(b, 16, 8, 'south', y=WALK_Y)

    # ---- Zone B: Reproduction Line (x=19..64, z=7..17, EAST -> WEST) ----
    # 1A Preprocessing (East, x=57..63)
    for x in range(58, 63):
        b.block(x, WALK_Y, 9, 'oak_planks')
    bench(b, [(59, 10), (60, 10)], 'x', wood='oak', y=WALK_Y)
    chest(b, 58, 7, 'south', y=WALK_Y)
    chest(b, 59, 7, 'south', y=WALK_Y)
    b.block(62, WALK_Y, 7, 'water_cauldron', {'level': '3'})
    barrel(b, 63, WALK_Y, 7, 'up')
    barrel(b, 63, WALK_Y, 8, 'up')
    wall_sign(b, 61, 6, 7, 'south', ['1A 预处理工位', '三部位去势留茎生', '喂预防药 + 橙汁点滴', ''])
    b.block(60, WALK_Y, 11, 'mcyukkuri:restraint_frame', {'occupied': occ})

    # 1B Maternity Row (Center, x=34..52): 4x brood_restraint at x=36, 40, 44, 48, z=11
    for x in range(34, 51):
        b.block(x, WALK_Y, 10, 'oak_slab', {'type': 'bottom', 'waterlogged': 'false'})
    for bx in (36, 40, 44, 48):
        b.block(bx, WALK_Y, 11, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': occ}, over=True)
        barrel(b, bx, WALK_Y, 8, 'up')
        wall_sign(b, bx, 5, 7, 'south', ['固定产台', '纯茎生 · 橙汁吊命', '', ''])

    # Continuous EAST -> WEST vanilla rail at z=12 (x=50 west to x=24) + south reject spur at x=24
    for x in (50, 49, 44, 43, 42, 38, 37, 36, 30, 29):
        rail_block(b, x, 12, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    for lx in (29, 37, 43, 49):
        lever_block(b, lx, WALK_Y, 11, facing='south', face='floor', powered=active_demo)
    for x in (48, 47, 46, 45, 41, 40, 39, 35, 34, 33, 32, 31):
        rail_block(b, x, 12, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 28, 12, 'east_west', y=WALK_Y, kind='detector_rail', powered=False)
    for x in (27, 26, 25):
        rail_block(b, x, 12, 'east_west', y=WALK_Y, kind='powered_rail', powered=False)
    lever_block(b, 26, WALK_Y, 11, facing='south', face='floor', powered=False)

    # Junction at (24, 4, 12): coming from east (+x) turning south (+z) -> 'south_east'
    rail_block(b, 24, 12, 'south_east', y=WALK_Y, kind='rail')
    lever_block(b, 24, WALK_Y, 11, facing='south', face='floor', powered=False)
    for z in range(13, 17):
        rail_block(b, 24, z, 'north_south', y=WALK_Y, kind='rail')
    b.block(24, WALK_Y, 17, 'oak_fence_gate', gate_props('south', 'false'), over=True)

    # 1C Sorting Junction (West, x=20..24)
    for z in (11, 12):
        b.block(20, WALK_Y, z, 'oak_planks')
        b.block(21, WALK_Y, z, 'oak_planks')
    b.block(21, WALK_Y, 9, f'stripped_{TRIM_WOOD}_log', {'axis': 'y'})
    b.block(21, WALK_Y + 1, 9, f'stripped_{TRIM_WOOD}_log', {'axis': 'y'})
    wall_sign(b, 21, WALK_Y + 1, 10, 'south', ['1C 初筛分选台', '健康赤油 -> C区', '不足/旧亲 -> F压榨', ''])
    chest(b, 19, 7, 'east', y=WALK_Y)
    for cx in (20, 21, 22):
        chest(b, cx, 7, 'south', y=WALK_Y)
    barrel(b, 23, WALK_Y, 7, 'up')

    # ---- Zone C: Young Pre-sweetening Buffer (x=7..17, z=26..42) ----
    b.block(10, WALK_Y, 30, 'mcyukkuri:straw_nest', {'facing': 'south', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.block(14, WALK_Y, 36, 'mcyukkuri:straw_nest', {'facing': 'north', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.bowl(9, 34, y=WALK_Y, grain=6)
    b.bowl(13, 39, y=WALK_Y, grain=6)
    b.waterer(9, 36, y=WALK_Y, water=6)
    b.waterer(15, 39, y=WALK_Y, water=6)
    barrel(b, 8, WALK_Y, 41, 'up')
    b.block(16, WALK_Y, 41, 'hay_block', {'axis': 'y'})
    bench(b, [(8, 27), (9, 27)], 'x', wood='oak', y=WALK_Y)
    wall_sign(b, 17, 6, 31, 'west', ['幼体上线闸口', '预甜达标入D区2A', '', ''])
    place_carpet(b, 9, 29, 15, 32, 'light_blue', y=WALK_Y)
    place_carpet(b, 11, 35, 16, 38, 'yellow', y=WALK_Y)

    # ---- Zone D: Manju Line (x=19..34, z=26..42, Reimu & Marisa ONLY) ----
    # Straight eastbound rail along z=31 (x=20..31) -> open thermal sweetening pad at (32, 4, 31)
    for x in (20, 22, 25, 27, 31):
        rail_block(b, x, 31, 'east_west', y=WALK_Y, kind='rail')
    # 2A wash brake (x=21), 2B shave brake (x=26)
    rail_block(b, 21, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=False)
    b.block(21, WALK_Y, 30, 'stone_bricks')
    lever_block(b, 21, WALK_Y + 1, 30, facing='south', face='floor', powered=False)

    for x in (23, 24):
        rail_block(b, x, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(23, WALK_Y, 30, 'stone_bricks')
    lever_block(b, 23, WALK_Y + 1, 30, facing='south', face='floor', powered=active_demo)

    rail_block(b, 26, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=False)

    for x in (28, 29, 30):
        rail_block(b, x, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(29, WALK_Y, 30, 'stone_bricks')
    lever_block(b, 29, WALK_Y + 1, 30, facing='south', face='floor', powered=active_demo)

    # 2A 去饰清洗位 (north side of rail so south camera/walkway stays unobstructed)
    b.block(22, WALK_Y, 30, 'water_cauldron', {'level': '3'})
    barrel(b, 20, WALK_Y, 30, 'up')
    chest(b, 20, 29, 'south', y=WALK_Y)
    wall_sign(b, 19, 5, 30, 'east', ['2A 去饰清洗位', '摘饰+温水去污', '不安预热 45-55', ''])

    # 2B 全剃无毛位
    b.block(25, WALK_Y, 30, 'oak_planks')
    b.block(26, WALK_Y, 30, 'oak_planks')
    lever_block(b, 26, WALK_Y + 1, 30, facing='south', face='floor', powered=False)
    chest(b, 27, 30, 'south', y=WALK_Y)
    wall_sign(b, 26, WALK_Y, 29, 'north', ['2B 全剃无毛位', '剪刀剃净成无毛态', '不安落入 60-72', ''])

    # 2C 精细控甜台 at (32, 4, 31): open pad over campfire(y=1) + spruce_trapdoor(y=2) + iron_trapdoor(y=3)
    sweeten_pad_stack(b, 32, 31, wood=TRIM_WOOD, lit=active_demo, open_damper=active_demo)
    lever_block(b, 31, WALK_Y, 30, facing='south', face='floor', powered=active_demo)
    wall_sign(b, 34, 5, 28, 'west', ['2C 精细控甜工位', '开窗威慑+底温微炙', '72-92 禁防非油症药', ''])
    wall_sign(b, 34, 6, 30, 'west', ['威慑玻璃窗', '拉开挡板目击压榨', '', ''])

    # 2E Industrial Stasis Setting Chamber: 90° south rail spur (32,4,32..33) -> ascending_south (32,4,34)
    # -> level deck (32,5,35..36) -> stasis_chiller (32,5,37) -> exposed hopper (32,4,37) -> double chest (30..31,4,37)
    for pz in (35, 36):
        b.block(32, WALK_Y, pz, 'stone_bricks')
    b.block(33, WALK_Y, 36, 'deepslate_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
    b.block(33, WALK_Y, 37, 'deepslate_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
    b.block(32, WALK_Y, 38, 'deepslate_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})

    rail_block(b, 32, 32, 'north_south', y=WALK_Y, kind='rail')
    rail_block(b, 32, 33, 'north_south', y=WALK_Y, kind='rail')
    rail_block(b, 32, 34, 'ascending_south', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 31, WALK_Y, 34, facing='east', face='floor', powered=active_demo)
    rail_block(b, 32, 35, 'north_south', y=WALK_Y + 1, kind='rail')
    rail_block(b, 32, 36, 'north_south', y=WALK_Y + 1, kind='detector_rail', powered=False)

    b.block(32, WALK_Y + 1, 37, 'mcyukkuri:stasis_chiller', {'facing': 'north', 'active': occ}, over=True)
    b.block(32, WALK_Y, 37, 'hopper', {'enabled': 'true', 'facing': 'west'})
    barrel(b, 31, WALK_Y, 37, 'north')
    barrel(b, 30, WALK_Y, 37, 'north')
    wall_sign(b, 34, 5, 37, 'west', ['2E 假死定型台', '漏斗直入成品馒头桶', '冷雾定型无冰阻流', ''])

    # ---- Zone F: Elevated Gravity-Fed Pressing Bay (x=36..51, z=26..42) ----
    # West Reject Chute: open walkway at x=36, rail x=37..38 (y=4) -> ascending_east x=39 (y=4) -> activator_rail (40,5,31)
    for x in (37, 38):
        rail_block(b, x, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 39, 31, 'ascending_east', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(38, WALK_Y, 30, 'stone_bricks')
    lever_block(b, 38, WALK_Y + 1, 30, facing='south', face='floor', powered=active_demo)
    b.block(40, WALK_Y, 31, 'deepslate_bricks')
    rail_block(b, 40, 31, 'east_west', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    # East Intake Rail: x=51..46 (y=4) -> ascending_west x=45 (y=4) -> level x=44 (y=5) -> activator_rail (43,5,31)
    for x in range(46, 52):
        rail_block(b, x, 31, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 45, 31, 'ascending_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(46, WALK_Y, 30, 'stone_bricks')
    lever_block(b, 46, WALK_Y + 1, 30, facing='south', face='floor', powered=active_demo)
    b.block(44, WALK_Y, 31, 'deepslate_bricks')
    rail_block(b, 44, 31, 'east_west', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    b.block(43, WALK_Y, 31, 'deepslate_bricks')
    rail_block(b, 43, 31, 'east_west', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    # Gantry piers flanking vat hoppers + iron_bars safety railing flanking sump pit
    b.block(40, WALK_Y, 32, 'deepslate_bricks')
    b.block(43, WALK_Y, 32, 'deepslate_bricks')
    for z_rail in (33, 34, 35):
        b.block(40, WALK_Y, z_rail, 'iron_bars', dict(PANE))
        b.block(43, WALK_Y, z_rail, 'iron_bars', dict(PANE))

    # Elevated 2x2 press_vat at x=41..42, z=31..32, y=5
    vat_stage = '1' if active_demo else '0'
    for (vx, vz), part in {
        (41, 31): 'nw',
        (42, 31): 'ne',
        (41, 32): 'sw',
        (42, 32): 'se',
    }.items():
        b.block(vx, WALK_Y + 1, vz, 'mcyukkuri:press_vat', {'part': part, 'stage': vat_stage}, over=True)

    # Gravity discharge stack under press_vat:
    # y=4: 4x hopper -> y=3: 2x composter -> y=2: 2x hopper -> y=2: double bone-meal chest
    for hx in (41, 42):
        b.block(hx, WALK_Y, 31, 'hopper', {'enabled': 'true', 'facing': 'south'})
        b.block(hx, WALK_Y, 32, 'hopper', {'enabled': 'true', 'facing': 'down'})
        b.block(hx, FLOOR_Y, 32, 'composter', {'level': ('6' if hx == 41 else '8') if active_demo else '0'}, over=True)
        b.block(hx, FLOOR_Y - 1, 32, 'hopper', {'enabled': 'true', 'facing': 'south'}, over=True)
        barrel(b, hx, FLOOR_Y - 1, 33, 'south')

    # OJ barrels & pressing signage on north bench (z=28..29)
    barrel(b, 41, WALK_Y, 29, 'up')
    barrel(b, 42, WALK_Y, 29, 'up')
    barrel(b, 45, WALK_Y, 29, 'up')
    wall_sign(b, 41, WALK_Y, 28, 'north', ['压榨线 · 2×2压榨槽', '1档橙汁吊命制裁', '2档粉碎入堆肥出骨粉', ''])

    # ---- Zone E: Adult Sorting Buffer Pen (x=53..64, z=26..42) ----
    # Clean north frontage (z=28..29): zero exterior waste barrels
    for x in range(53, 65):
        b.block(x, WALK_Y, 30, 'oak_fence')
    b.block(57, WALK_Y, 30, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    b.block(58, WALK_Y, 30, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    wall_sign(b, 53, 6, 31, 'east', ['西墙常开单层玻璃', '直视F区压榨槽与铁轨', '', ''])

    b.bowl(62, 39, y=WALK_Y, grain=6)
    b.waterer(63, 39, y=WALK_Y, water=6)
    b.block(63, WALK_Y, 40, 'hay_block', {'axis': 'y'})

    # ---- Hanging Industrial Lanterns ----
    lantern_spots = [
        (10, 12), (15, 14), (13, 21),
        (23, 12), (32, 14), (40, 14), (48, 14), (56, 14), (62, 14),
        (22, 22), (30, 22), (38, 22), (46, 22), (54, 22), (61, 22),
        (10, 29), (14, 34), (12, 39),
        (22, 30), (27, 35), (32, 35),
        (40, 30), (48, 34), (42, 39),
        (55, 34), (61, 34), (58, 38), (57, 27),
    ]
    for lx, lz in lantern_spots:
        hang_lantern(b, lx, lz, y=8, ceiling_y=EAVES_Y)


def place_markers(b):
    """Embed structured TownMarkers-compatible marker entities with relative offsets."""
    # 1. Bounding corners
    for cell in ((0, 0, 0), (SIZE[0] - 1, SIZE[1] - 1, SIZE[2] - 1)):
        site_marker(b, cell, 'mcy_factory_corner')

    # 2. Six zones A..F
    for zone_id, (x0, z0, x1, z1) in ZONES.items():
        anchor = (x0, WALK_Y, z0)
        site_marker(b, anchor, 'mcy_factory_zone', {
            'Zone': string(zone_id),
            'Low': relative(anchor, (x0, WALK_Y, z0)),
            'High': relative(anchor, (x1, WALK_Y, z1)),
        })

    # 3. Zone A foreman counter stand & quarantine apron
    foreman_anchor = (8, WALK_Y, 12)
    site_marker(b, foreman_anchor, 'mcy_factory_foreman', {
        'ApronLow': relative(foreman_anchor, (11, WALK_Y, 10)),
        'ApronHigh': relative(foreman_anchor, (17, WALK_Y, 17)),
    })

    # 4. Zone B reproduction line anchor (East -> West)
    repro_anchor = (22, WALK_Y, 11)
    site_marker(b, repro_anchor, 'mcy_factory_repro', {
        'Prep': relative(repro_anchor, (60, WALK_Y, 11)),
        'Brood0': relative(repro_anchor, (36, WALK_Y, 11)),
        'Brood1': relative(repro_anchor, (40, WALK_Y, 11)),
        'Brood2': relative(repro_anchor, (44, WALK_Y, 11)),
        'Brood3': relative(repro_anchor, (48, WALK_Y, 11)),
        'RailStart': relative(repro_anchor, (50, WALK_Y, 12)),
        'RailEnd': relative(repro_anchor, (24, WALK_Y, 12)),
        'Sort': relative(repro_anchor, (20, WALK_Y, 11)),
        'RejectEnd': relative(repro_anchor, (24, WALK_Y, 16)),
    })

    # 5. Zone C nursery buffer anchor
    nursery_anchor = (12, WALK_Y, 34)
    site_marker(b, nursery_anchor, 'mcy_factory_nursery', {
        'Low': relative(nursery_anchor, (7, WALK_Y, 26)),
        'High': relative(nursery_anchor, (17, WALK_Y, 42)),
        'SideDoor': relative(nursery_anchor, (6, WALK_Y, 34)),
        'FeedGate': relative(nursery_anchor, (18, WALK_Y, 31)),
    })

    # 6. Zone D manju line anchor
    manju_anchor = (26, WALK_Y, 32)
    site_marker(b, manju_anchor, 'mcy_factory_manju', {
        'Wash': relative(manju_anchor, (21, WALK_Y, 31)),
        'Shave': relative(manju_anchor, (26, WALK_Y, 31)),
        'Sweeten': relative(manju_anchor, (32, WALK_Y, 31)),
        'Campfire': relative(manju_anchor, (32, 1, 31)),
        'Damper': relative(manju_anchor, (32, 2, 31)),
        'DamperLever': relative(manju_anchor, (31, WALK_Y, 30)),
        'Shutter': relative(manju_anchor, (35, 5, 32)),
        'Chiller': relative(manju_anchor, (32, 5, 37)),
        'Hopper': relative(manju_anchor, (32, WALK_Y, 37)),
        'Output': relative(manju_anchor, (30, WALK_Y, 37)),
        'RejectGate': relative(manju_anchor, (35, WALK_Y, 30)),
    })

    # 7. Zone F pressing line anchor
    press_anchor = (38, WALK_Y, 33)
    site_marker(b, press_anchor, 'mcy_factory_press', {
        'RailStart': relative(press_anchor, (51, WALK_Y, 31)),
        'Activator': relative(press_anchor, (43, 5, 31)),
        'RejectActivator': relative(press_anchor, (40, 5, 31)),
        'VatLow': relative(press_anchor, (41, 5, 31)),
        'VatHigh': relative(press_anchor, (42, 5, 32)),
        'VatHopperLow': relative(press_anchor, (41, WALK_Y, 31)),
        'VatHopperHigh': relative(press_anchor, (42, WALK_Y, 32)),
        'Composter0': relative(press_anchor, (41, FLOOR_Y, 32)),
        'Composter1': relative(press_anchor, (42, FLOOR_Y, 32)),
        'BoneMealChest': relative(press_anchor, (41, 2, 33)),
        'PitFloor': relative(press_anchor, (41, 2, 34)),
        'JuiceBarrel': relative(press_anchor, (41, WALK_Y, 29)),
    })

    # 8. Zone E adult pen anchor
    pen_anchor = (58, WALK_Y, 34)
    site_marker(b, pen_anchor, 'mcy_factory_adult_pen', {
        'Low': relative(pen_anchor, (53, WALK_Y, 31)),
        'High': relative(pen_anchor, (64, WALK_Y, 41)),
        'FeedGate': relative(pen_anchor, (52, WALK_Y, 31)),
    })

    # 9. Three initial staff spawn anchors
    for role, pos in (
        ('foreman', (8, WALK_Y, 12)),
        ('catcher', (15, WALK_Y, 14)),
        ('line_worker', (36, WALK_Y, 21)),
    ):
        site_marker(b, pos, 'mcy_factory_staff', {'Role': string(role)})


def build_plant(active_demo=False):
    """Build the complete red-brick industrial yukkuri processing plant."""
    b = Building(NAME, SIZE)
    b.floor = WALK_Y
    build_foundation_and_grounds(b)
    build_outer_walls(b)
    build_forecourt_and_yard(b)
    build_interior_partitions(b, active_demo=active_demo)
    build_trusses_and_roof(b)
    furnish_zones(b, active_demo=active_demo)
    place_markers(b)
    connect_all(b)
    light_up(b)
    return b


def _reach_with_gates(b, start, y=WALK_Y):
    """Flood-fill reachability allowing doors and fence gates (staff can open gates into pens)."""
    from check_structure import free, state_at
    def passable(x, yy, z):
        n, _ = state_at(b, x, yy, z)
        return free(n) or n.endswith(('_door', '_fence_gate'))
    def ok(x, z):
        return (0 <= x < b.size[0] and 0 <= z < b.size[2]
                and name_at(b, x, y - 1, z) != 'minecraft:air'
                and passable(x, y, z) and passable(x, y + 1, z))
    seen = {start} if ok(*start) else set()
    queue = deque(seen)
    while queue:
        x, z = queue.popleft()
        for nx, nz in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
            if (nx, nz) not in seen and ok(nx, nz):
                seen.add((nx, nz))
                queue.append((nx, nz))
    return seen


def check_factory(b=None):
    """Run all deterministic structural, machine, rail, gravity stack, reachability, marker, and patch checks."""
    from check_structure import (
        WORKSTATIONS, door_errors, free, full_block, light_errors, plane_patches, reach_from, state_at,
    )

    if b is None:
        b = build_plant(active_demo=False)

    errors = []
    if b.conflicts:
        errors.append(f'{b.name}: {len(b.conflicts)} block overwrite conflicts, first {b.conflicts[:4]}')
    errors.extend(light_errors(b))
    errors.extend(door_errors(b))

    counts = {}
    vat_cells = []
    chiller_cells = []
    for pos, (name, props, _) in b.blocks.items():
        counts[name] = counts.get(name, 0) + 1
        if name == 'minecraft:blue_ice':
            errors.append(f'{b.name}: forbidden minecraft:blue_ice at {pos}')
        if name == 'minecraft:white_concrete':
            errors.append(f'{b.name}: forbidden minecraft:white_concrete at {pos}')
        if name == 'mcyukkuri:factory_conveyor':
            errors.append(f'{b.name}: forbidden mcyukkuri:factory_conveyor at {pos}')
        if name == 'mcyukkuri:press_vat':
            vat_cells.append((pos, props))
        if name == 'mcyukkuri:stasis_chiller':
            chiller_cells.append((pos, props))
        if name in RAIL_BLOCKS:
            if props.get('waterlogged') != 'false':
                errors.append(f'{b.name}: rail {name} at {pos} missing waterlogged=false')
            if name != 'minecraft:rail' and 'powered' not in props:
                errors.append(f'{b.name}: rail {name} at {pos} missing powered property')
            if props.get('shape', '').startswith('ascending_'):
                rx, ry, rz = pos
                if not full_block(name_at(b, rx, ry - 1, rz)):
                    errors.append(f'{b.name}: ascending rail at {pos} lacks solid support below')
                if not free(name_at(b, rx, ry + 1, rz)) or not free(name_at(b, rx, ry + 2, rz)):
                    errors.append(f'{b.name}: ascending rail at {pos} lacks 2-block air headroom')

    allowed_ws = {'minecraft:composter', 'minecraft:barrel', 'minecraft:water_cauldron', 'minecraft:cauldron'}
    disallowed_ws = sorted((set(counts) & WORKSTATIONS) - allowed_ws)
    if disallowed_ws:
        errors.append(f'{b.name}: disallowed villager workstations {disallowed_ws}')

    if counts.get('minecraft:blue_ice', 0) != 0:
        errors.append(f'{b.name}: expected blue_ice == 0, got {counts.get("minecraft:blue_ice", 0)}')
    if counts.get('mcyukkuri:factory_conveyor', 0) != 0:
        errors.append(f'{b.name}: expected factory_conveyor == 0, got {counts.get("mcyukkuri:factory_conveyor", 0)}')
    if counts.get('mcyukkuri:brood_restraint', 0) != 4:
        errors.append(f'{b.name}: expected brood_restraint == 4, got {counts.get("mcyukkuri:brood_restraint", 0)}')
    if counts.get('mcyukkuri:restraint_frame', 0) < 1:
        errors.append(f'{b.name}: expected restraint_frame >= 1, got {counts.get("mcyukkuri:restraint_frame", 0)}')

    # Elevated press_vat == 4 at y=5 directly over 4 hoppers at y=4 -> 2 composters at y=3 -> 2 hoppers at y=2 -> chests at y=2
    if counts.get('mcyukkuri:press_vat', 0) != 4:
        errors.append(f'{b.name}: expected press_vat == 4, got {counts.get("mcyukkuri:press_vat", 0)}')
    else:
        xs = sorted({p[0] for p, _ in vat_cells})
        ys = sorted({p[1] for p, _ in vat_cells})
        zs = sorted({p[2] for p, _ in vat_cells})
        if xs != [41, 42] or ys != [5] or zs != [31, 32]:
            errors.append(f'{b.name}: press_vat must be 2x2 at x=41..42, y=5, z=31..32, got {[p for p, _ in vat_cells]}')
    for hx in (41, 42):
        if state_at(b, hx, 4, 31) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'south'}):
            errors.append(f'{b.name}: expected south hopper at ({hx}, 4, 31), got {state_at(b, hx, 4, 31)}')
        if state_at(b, hx, 4, 32) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'down'}):
            errors.append(f'{b.name}: expected down hopper at ({hx}, 4, 32), got {state_at(b, hx, 4, 32)}')
        if name_at(b, hx, 3, 32) != 'minecraft:composter':
            errors.append(f'{b.name}: expected composter at ({hx}, 3, 32), got {name_at(b, hx, 3, 32)}')
        if state_at(b, hx, 2, 32) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'south'}):
            errors.append(f'{b.name}: expected south hopper at ({hx}, 2, 32), got {state_at(b, hx, 2, 32)}')
        if name_at(b, hx, 2, 33) != 'minecraft:barrel':
            errors.append(f'{b.name}: expected bone-meal barrel at ({hx}, 2, 33), got {name_at(b, hx, 2, 33)}')

    # Stasis chiller == 1 at y=5 directly over hopper at y=4 into output barrel
    if counts.get('mcyukkuri:stasis_chiller', 0) != 1 or chiller_cells[0][0] != (32, 5, 37):
        errors.append(f'{b.name}: expected stasis_chiller == 1 at (32, 5, 37), got {chiller_cells}')
    if state_at(b, 32, 4, 37) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'west'}):
        errors.append(f'{b.name}: expected west hopper at (32, 4, 37), got {state_at(b, 32, 4, 37)}')
    for cx in (30, 31):
        if name_at(b, cx, 4, 37) != 'minecraft:barrel':
            errors.append(f'{b.name}: expected finished Manju barrel at ({cx}, 4, 37), got {name_at(b, cx, 4, 37)}')

    # Zone D 2C campfire + damper + iron_trapdoor stack at (32, 1..3, 31)
    if counts.get('minecraft:campfire', 0) != 1 or name_at(b, 32, 1, 31) != 'minecraft:campfire':
        errors.append(f'{b.name}: expected campfire == 1 at (32, 1, 31), got count={counts.get("minecraft:campfire", 0)} name={name_at(b, 32, 1, 31)}')
    damper_name, damper_props = state_at(b, 32, 2, 31)
    if damper_name != 'minecraft:spruce_trapdoor' or damper_props.get('half') != 'top':
        errors.append(f'{b.name}: expected spruce_trapdoor(half=top) at (32, 2, 31), got {(damper_name, damper_props)}')
    grate_name, grate_props = state_at(b, 32, 3, 31)
    if grate_name != 'minecraft:iron_trapdoor' or grate_props.get('half') != 'top' or grate_props.get('open') != 'false':
        errors.append(f'{b.name}: expected closed iron_trapdoor(half=top) at (32, 3, 31), got {(grate_name, grate_props)}')
    if not free(name_at(b, 32, 4, 31)):
        errors.append(f'{b.name}: expected open thermal pad at (32, 4, 31), got {name_at(b, 32, 4, 31)}')

    rail_total = sum(counts.get(r, 0) for r in RAIL_BLOCKS)
    if rail_total < 35:
        errors.append(f'{b.name}: expected vanilla rails >= 35, got {rail_total}')
    if counts.get('minecraft:composter', 0) < 2:
        errors.append(f'{b.name}: expected composter >= 2, got {counts.get("minecraft:composter", 0)}')
    if counts.get('minecraft:hopper', 0) < 5:
        errors.append(f'{b.name}: expected hopper >= 5, got {counts.get("minecraft:hopper", 0)}')

    # Zone E clean frontage (no exterior waste barrels)
    for x in range(53, 65):
        for z in (28, 29):
            n = name_at(b, x, WALK_Y, z)
            if n not in ('minecraft:air', 'minecraft:light'):
                errors.append(f'{b.name}: Zone E north strip ({x}, {WALK_Y}, {z}) not clean: {n}')

    # Reachability from (ENTRANCE_X, 0) at y=WALK_Y=4 to all 6 zones + adoption yard + bone-meal pit
    seen = reach_from(b, (ENTRANCE_X, 0), WALK_Y)
    seen_gates = _reach_with_gates(b, (ENTRANCE_X, 0), WALK_Y)
    reach_targets = {
        'Zone A': (14, 14),
        'Zone B West': (23, 15),
        'Zone B East': (60, 15),
        'Central Floor': (36, 21),
        'Zone C': (12, 34),
        'Adoption Yard': (3, 34),
        'Zone D': (26, 35),
        'Zone F North': (40, 27),
        'Zone F': (39, 35),
        'Zone F Pit Stair Top': (41, 36),
        'Zone E Walkway': (58, 27),
    }
    for label, cell in reach_targets.items():
        if cell not in seen:
            errors.append(f'{b.name}: {label} {cell} unreachable on foot from ({ENTRANCE_X}, 0)')
    if (58, 34) not in seen_gates:
        errors.append(f'{b.name}: Zone E pen interior (58, 34) unreachable through pen gate')

    pit_seen = reach_from(b, (41, 34), 2)
    for px in (41, 42):
        if (px, 34) not in pit_seen or not free(name_at(b, px, 4, 34)) or not free(name_at(b, px, 5, 34)):
            errors.append(f'{b.name}: bone-meal pit floor ({px}, 2, 34) blocked')
        if name_at(b, px, 2, 35) == 'minecraft:air' or not all(free(name_at(b, px, yy, 35)) for yy in (3, 4, 5)):
            errors.append(f'{b.name}: bone-meal pit step ({px}, 35) invalid')

    # Solid-backed wall signs
    for (x, y, z), (name, props, _) in b.blocks.items():
        if name.endswith('_wall_sign'):
            dx, dz = DIRS[props['facing']]
            bx, bz = x - dx, z - dz
            if not (0 <= bx < SIZE[0] and 0 <= bz < SIZE[2]):
                errors.append(f'{b.name}: wall sign at {(x, y, z)} has out-of-bounds backing {(bx, y, bz)}')
                continue
            backing = name_at(b, bx, y, bz)
            if not full_block(backing):
                errors.append(f'{b.name}: wall sign at {(x, y, z)} lacks solid backing at {(bx, y, bz)} ({backing})')

    # Marker checks
    markers = {}
    for ent in b.entities:
        nbt = ent['nbt'][1]
        if nbt['id'][1] != 'minecraft:marker':
            continue
        tag = nbt['Tags'][1][1][0]
        bpos = tuple(ent['blockPos'][1][1])
        data = nbt.get('data', (10, {}))[1]
        markers.setdefault(tag, []).append((bpos, data))

    expected_counts = {
        'mcy_factory_corner': 2,
        'mcy_factory_zone': 6,
        'mcy_factory_foreman': 1,
        'mcy_factory_repro': 1,
        'mcy_factory_nursery': 1,
        'mcy_factory_manju': 1,
        'mcy_factory_press': 1,
        'mcy_factory_adult_pen': 1,
        'mcy_factory_staff': 3,
    }
    for tag, want in expected_counts.items():
        got = len(markers.get(tag, []))
        if got != want:
            errors.append(f'{b.name}: marker {tag} count {got} != {want}')

    if len(markers.get('mcy_factory_corner', [])) == 2:
        corners = {pos for pos, _ in markers['mcy_factory_corner']}
        if corners != {(0, 0, 0), (SIZE[0] - 1, SIZE[1] - 1, SIZE[2] - 1)}:
            errors.append(f'{b.name}: unexpected mcy_factory_corner positions {corners}')

    def resolve(bpos, data, key):
        entry = data.get(key)
        if not entry or entry[0] != 9 or entry[1][0] != 3 or len(entry[1][1]) != 3:
            errors.append(f'{b.name}: marker at {bpos} missing int[3] offset {key}')
            return None
        dx, dy, dz = entry[1][1]
        return (bpos[0] + dx, bpos[1] + dy, bpos[2] + dz)

    zone_seen = set()
    for bpos, data in markers.get('mcy_factory_zone', []):
        zname = data.get('Zone', (8, ''))[1]
        zone_seen.add(zname)
        lo = resolve(bpos, data, 'Low')
        hi = resolve(bpos, data, 'High')
        if zname in ZONES and lo and hi:
            x0, z0, x1, z1 = ZONES[zname]
            if lo != (x0, WALK_Y, z0) or hi != (x1, WALK_Y, z1):
                errors.append(f'{b.name}: zone {zname} bounds {lo}..{hi} != {(x0, WALK_Y, z0)}..{(x1, WALK_Y, z1)}')
    if zone_seen != {'A', 'B', 'C', 'D', 'E', 'F'}:
        errors.append(f'{b.name}: zone marker ids {sorted(zone_seen)} != A..F')

    for bpos, data in markers.get('mcy_factory_foreman', []):
        resolve(bpos, data, 'ApronLow')
        resolve(bpos, data, 'ApronHigh')
    for bpos, data in markers.get('mcy_factory_repro', []):
        for k in ('Prep', 'Brood0', 'Brood1', 'Brood2', 'Brood3', 'RailStart', 'RailEnd', 'Sort', 'RejectEnd'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_nursery', []):
        for k in ('Low', 'High', 'SideDoor', 'FeedGate'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_manju', []):
        for k in ('Wash', 'Shave', 'Sweeten', 'Campfire', 'Damper', 'DamperLever', 'Shutter', 'Chiller', 'Hopper', 'Output', 'RejectGate'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_press', []):
        for k in ('RailStart', 'Activator', 'RejectActivator', 'VatLow', 'VatHigh', 'VatHopperLow', 'VatHopperHigh', 'Composter0', 'Composter1', 'BoneMealChest', 'PitFloor', 'JuiceBarrel'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_adult_pen', []):
        for k in ('Low', 'High', 'FeedGate'):
            resolve(bpos, data, k)

    roles = {data.get('Role', (8, ''))[1] for _, data in markers.get('mcy_factory_staff', [])}
    if roles != {'foreman', 'catcher', 'line_worker'}:
        errors.append(f'{b.name}: staff marker roles {sorted(roles)}')
    for bpos, _ in markers.get('mcy_factory_staff', []):
        if (bpos[0], bpos[2]) not in seen:
            errors.append(f'{b.name}: staff marker at {bpos} unreachable')

    # Wall plane patch check (no single-block patch > 6x6 on outer walls)
    planes = (
        ('z=6', [(x, y, 6) for x in range(6, 66) for y in range(4, 10)]),
        ('z=43', [(x, y, 43) for x in range(6, 66) for y in range(4, 10)]),
        ('x=6', [(6, y, z) for z in range(6, 44) for y in range(4, 10)]),
        ('x=65', [(65, y, z) for z in range(6, 44) for y in range(4, 10)]),
    )
    errors.extend(f'{b.name}: {e}' for e in plane_patches(b, planes))

    if errors:
        raise AssertionError('\n'.join(errors))
    return b


def export():
    """Validate and export `factory_plant.nbt` (resting active_demo=False state)."""
    b = check_factory(build_plant(active_demo=False))
    summary = b.save()
    summary['source'] = 'art/structures/human-world/author_factory.py'
    return [summary]


if __name__ == '__main__':
    print(json.dumps(export(), ensure_ascii=False))
