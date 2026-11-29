"""Showa-era Red-Brick Industrial Yukkuri Processing Plant (`factory_plant`, 60 x 19 x 42).

Promotes Style Study B (Red-Brick & Timber Industrial Hall) with an automated
counter-clockwise layout exported to `src/main/resources/data/mcyukkuri/structure/factory_plant.nbt`.

Coordinate convention (60 x 19 x 42, x east, y up, z south):
- North loading forecourt & double cart gates: z = 0..5 (ENTRANCE_X = 9, doors at x = 9..10)
- Main red-brick & dark-timber hall: x = 2..57 (interior 3..56), z = 6..39 (interior 7..38)
- Foundation y = 0..2, Floor y = 3, Walking surface y = 4, Main eaves y = 10, Monitor ridge y = 17
- Zone A (North reception, quarantine, and species-based routing): x = 3..14, z = 7..22
  * Non-Reimu / non-Marisa species board the direct press rail straight to Zone F.
- Zone B (North reproduction line, Reimu & Marisa only, EAST -> WEST): x = 15..56, z = 7..16
- Central Operating Hall (worker maintenance aisle + sightlines + perimeter press rails): x = 15..56, z = 18..23
- Zone C (SW indoor nursery buffer with walk-in double fence gate): x = 3..14, z = 24..38
- Zone D (South-Left automated manju line, 2A dry_brush_cleaner -> 2B auto_shaver -> 2C trauma_chamber -> 2E stasis_chiller, Reimu & Marisa): x = 16..31, z = 24..38
- Zone F (South-Center single-hopper elevated pressing bay): x = 33..46, z = 24..38
- Zone E (South-Right Reimu & Marisa adult sorting pen): x = 48..56, z = 24..38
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
SIZE = [60, 19, 42]
ENTRANCE_X = 9
FLOOR_Y = 3
WALK_Y = 4
EAVES_Y = 10
RIDGE_Y = 17

WOOD = 'dark_oak'
TRIM_WOOD = 'spruce'
PANE = {'north': 'false', 'south': 'false', 'east': 'false', 'west': 'false', 'waterlogged': 'false'}
DIRS = {'north': (0, -1), 'south': (0, 1), 'east': (1, 0), 'west': (-1, 0)}

ZONES = {
    'A': (3, 7, 14, 22),
    'B': (15, 7, 56, 16),
    'C': (3, 24, 14, 38),
    'D': (16, 24, 31, 38),
    'F': (33, 24, 46, 38),
    'E': (48, 24, 56, 38),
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
    """Foundation slab (y=0..2), north forecourt, perimeter grounds, zone floors (y=3), and Zone F sump pit."""
    B = b.box
    B((0, 0, 0), (SIZE[0] - 1, 2, SIZE[2] - 1), 'stone_bricks')

    for x in range(SIZE[0]):
        for z in range(SIZE[2]):
            if 2 <= x <= 57 and 6 <= z <= 39:
                continue
            if z <= 5 and 2 <= x <= 57:
                b.block(x, FLOOR_Y, z, cobble_at(x, z))
            else:
                b.block(x, FLOOR_Y, z, pick((('cobblestone', 45), ('andesite', 30), ('gravel', 25)), x, z, 31))

    B((2, FLOOR_Y, 6), (57, FLOOR_Y, 39), 'stone_bricks')

    # Zone A: stone_bricks border + 7x7 open dry polished_andesite quarantine floor (7,4,10)..(13,4,16)
    B((3, FLOOR_Y, 7), (14, FLOOR_Y, 22), 'stone_bricks')
    B((7, FLOOR_Y, 10), (13, FLOOR_Y, 16), 'polished_andesite')

    # Zone B: smooth_stone work floor, oak_planks under East preprocessing, brick curb behind maternity row,
    # and dry yellow_wool soft-padded catch cradles under each brood stem at (30/34/38/42, 3, 12)
    B((15, FLOOR_Y, 7), (56, FLOOR_Y, 16), 'smooth_stone')
    B((49, FLOOR_Y, 7), (56, FLOOR_Y, 16), 'oak_planks')
    B((28, FLOOR_Y, 10), (45, FLOOR_Y, 10), 'bricks')
    for bx in (30, 34, 38, 42):
        b.block(bx, FLOOR_Y, 12, 'yellow_wool')

    # Central Operating Hall (x=15..56, z=18..22 open corridor, z=23 partition wall line)
    for x in range(15, 57):
        for z in range(18, 24):
            if z in (18, 22, 23):
                b.block(x, FLOOR_Y, z, 'stone_bricks')
            elif 42 <= x <= 45:
                b.block(x, FLOOR_Y, z, 'cracked_stone_bricks' if x in (43, 44) else 'stone_bricks')
            else:
                b.block(x, FLOOR_Y, z, 'polished_andesite')

    # Zone C: warm indoor timber floor (no exterior yard)
    B((3, FLOOR_Y, 24), (14, FLOOR_Y, 38), 'spruce_planks')
    B((4, FLOOR_Y, 28), (13, FLOOR_Y, 37), 'oak_planks')

    # Zone D: sanitary polished_andesite + stone_bricks trim
    B((16, FLOOR_Y, 24), (31, FLOOR_Y, 38), 'polished_andesite')
    B((16, FLOOR_Y, 24), (31, FLOOR_Y, 24), 'stone_bricks')
    B((16, FLOOR_Y, 38), (31, FLOOR_Y, 38), 'stone_bricks')

    # Zone F: wet industrial deepslate_bricks + stone_bricks drain border + single-column sump pit & 2-step stair
    B((33, FLOOR_Y, 24), (46, FLOOR_Y, 38), 'stone_bricks')
    B((35, FLOOR_Y, 28), (43, FLOOR_Y, 35), 'deepslate_bricks')
    # Sump pit walls & floors at x=37, z=30..33:
    # z=30: composter at y=3 (over hopper y=2 -> barrel at y=2, z=31)
    # z=31: barrel at y=2, open clearance y=3..5
    # z=32: deepslate_bricks at y=1, standing pit floor y=2 (open y=2..5)
    # z=33: bricks step top at y=2 (standing y=3, open y=3..5)
    B((37, 1, 30), (37, 1, 32), 'deepslate_bricks', over=True)
    B((37, 2, 30), (37, 3, 31), 'air', over=True)
    B((37, 2, 32), (37, 3, 32), 'air', over=True)
    b.block(37, 2, 33, 'bricks', over=True)
    b.block(37, 3, 33, 'air', over=True)

    # Zone E: smooth_stone + oak_planks pen floor
    B((48, FLOOR_Y, 24), (56, FLOOR_Y, 38), 'smooth_stone')
    B((48, FLOOR_Y, 29), (56, FLOOR_Y, 37), 'oak_planks')


def build_outer_walls(b):
    """Red-brick exterior walls (x=2..57, z=6..39), deepslate plinth, pilasters, arched & shuttered windows."""
    B = b.box
    north_piers = {2, 7, 12, 17, 23, 29, 35, 41, 47, 52, 57}
    south_piers = {2, 8, 15, 20, 26, 32, 38, 43, 47, 52, 57}
    side_piers = {6, 12, 17, 23, 28, 34, 39}

    for z, piers in ((6, north_piers), (39, south_piers)):
        for x in range(2, 58):
            b.block(x, 4, z, plinth_at(x, z))
            if x in piers:
                B((x, 4, z), (x, 9, z), 'deepslate_bricks' if z == 6 and x in (7, 12) else 'stone_bricks')
            else:
                for y in range(5, 10):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, EAVES_Y, z, f'{WOOD}_log', {'axis': 'x'})

    for x in (2, 57):
        for z in range(7, 39):
            b.block(x, 4, z, plinth_at(x, z))
            if z in side_piers:
                B((x, 4, z), (x, 9, z), 'stone_bricks')
            else:
                for y in range(5, 10):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, EAVES_Y, z, f'{WOOD}_log', {'axis': 'z'})

    # North wall arched windows (leaving bricks at x=30,34,38,42 and x=52 pier for solid sign backing)
    for x0 in (19, 25, 31, 43, 48):
        B((x0, 5, 6), (x0 + 2, 8, 6), 'glass', over=True)
        stairs(b, x0, 8, 6, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 8, 6, 'brick', 'west', 'top')
    for x0 in (36, 54):
        B((x0, 5, 6), (x0 + 1, 8, 6), 'glass', over=True)
        stairs(b, x0, 8, 6, 'brick', 'east', 'top')
        stairs(b, x0 + 1, 8, 6, 'brick', 'west', 'top')

    # South wall arched windows (Zone D, Zone F, Zone E) + Zone C clerestory
    for x0 in (16, 22, 28, 34, 39, 48, 53):
        B((x0, 5, 39), (x0 + 2, 8, 39), 'glass', over=True)
        stairs(b, x0, 8, 39, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 8, 39, 'brick', 'west', 'top')
    for x0 in (4, 10):
        B((x0, 7, 39), (x0 + 2, 7, 39), 'glass', over=True)

    # West wall: Zone A & Hall windows (z=8..10, 14..15, 19..21) + Zone C solid brick with shuttered windows (ZERO west door!)
    for z0 in (8, 19):
        B((2, 5, z0), (2, 8, z0 + 2), 'glass', over=True)
        stairs(b, 2, 8, z0, 'brick', 'south', 'top')
        stairs(b, 2, 8, z0 + 2, 'brick', 'north', 'top')
    B((2, 5, 14), (2, 8, 15), 'glass', over=True)
    stairs(b, 2, 8, 14, 'brick', 'south', 'top')
    stairs(b, 2, 8, 15, 'brick', 'north', 'top')
    for z0 in (25, 35):
        B((2, 6, z0), (2, 7, z0 + 1), 'glass', over=True)
        for sz in (z0 - 1, z0 + 2):
            for sy in (6, 7):
                b.block(1, sy, sz, f'{TRIM_WOOD}_trapdoor', {
                    'facing': 'west',
                    'half': 'top',
                    'open': 'true',
                    'powered': 'false',
                    'waterlogged': 'false',
                })

    # East wall arched windows (Zone B 1A, Central Hall, Zone E; z=24..27 kept solid brick for Zone E signage)
    for z0 in (8, 13, 19, 29, 35):
        B((57, 5, z0), (57, 8, z0 + 2), 'glass', over=True)
        stairs(b, 57, 8, z0, 'brick', 'south', 'top')
        stairs(b, 57, 8, z0 + 2, 'brick', 'north', 'top')

    # North facade main entrance archway opening (x=9..10 double door, x=8 & 11 sidelights)
    B((8, 4, 6), (11, 7, 6), 'air', over=True)
    b.block(8, 4, 6, 'deepslate_bricks', over=True)
    b.block(11, 4, 6, 'deepslate_bricks', over=True)
    B((8, 5, 6), (8, 6, 6), 'glass', over=True)
    B((11, 5, 6), (11, 6, 6), 'glass', over=True)
    stairs(b, 8, 7, 6, 'brick', 'east', 'top')
    stairs(b, 11, 7, 6, 'brick', 'west', 'top')


def build_forecourt(b):
    """Cobblestone loading forecourt with double cart gates at z=0 and covered brick archway around ENTRANCE_X=9."""
    B = b.box
    for x in range(2, 19):
        if 7 <= x <= 12:
            continue
        b.block(x, 4, 0, plinth_at(x, 0))
        b.block(x, 5, 0, brick_at(x, 5, 0))
        b.block(x, 6, 0, 'stone_brick_wall')

    for px in (6, 13):
        B((px, 4, 0), (px, 7, 0), 'deepslate_bricks')
        b.block(px, 8, 0, 'stone_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
        b.block(px, 7, 1, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    B((7, 7, 0), (12, 7, 0), f'{WOOD}_log', {'axis': 'x'})
    B((7, 8, 0), (12, 8, 0), f'{TRIM_WOOD}_slab', {'type': 'bottom', 'waterlogged': 'false'})
    for gx in (7, 8, 11, 12):
        b.block(gx, 4, 0, f'{WOOD}_fence_gate', gate_props('south', 'true'))

    for px in (7, 12):
        B((px, 4, 3), (px, 7, 3), 'bricks')
        b.block(px, 4, 3, 'deepslate_bricks', over=True)
    B((7, 8, 3), (12, 8, 5), f'{WOOD}_planks')
    for x in range(7, 13):
        if x in (8, 11):
            stairs(b, x, 7, 3, 'brick', 'south', 'top')
        slab(b, x, 9, 4, TRIM_WOOD)
        stairs(b, x, 8, 2, TRIM_WOOD, 'north')
        b.block(x, 9, 5, f'{TRIM_WOOD}_stairs', {'facing': 'south', 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'})
    B((8, 4, 3), (11, 6, 5), 'air', over=True)
    B((8, 7, 4), (11, 7, 5), 'air', over=True)

    for x in range(19, 58):
        if x % 6 == 0:
            b.block(x, 4, 0, 'stone_bricks')
            b.block(x, 5, 0, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
        elif x % 2 == 0:
            b.block(x, 4, 0, 'cobblestone_wall')


def build_interior_partitions(b, active_demo=False):
    """Zone partitions: clear glass sightlines, acoustic C/D barrier, raised D/F shutter wall, F/E glass wall."""
    B = b.box

    # 1. Zone A east wall (x = 14, z = 7..17); z = 18..22 stays open into Central Hall
    for z in range(7, 18):
        b.block(14, 4, z, 'bricks')
        for y in range(5, 10):
            b.block(14, y, z, brick_at(14, y, z))
    B((14, 4, 9), (14, 5, 10), 'air', over=True)
    B((14, 5, 12), (14, 7, 15), 'glass', over=True)
    B((14, 8, 18), (14, 8, 21), f'{WOOD}_log', {'axis': 'z'})
    B((14, 9, 18), (14, 9, 22), f'{WOOD}_log', {'axis': 'z'})  # Keep (14,8,22) clear above elevated A->F rail

    # 2. Zone A / Zone C partition (z = 23, x = 3..14)
    for x in range(3, 15):
        b.block(x, 4, 23, 'bricks')
        for y in range(5, 10):
            b.block(x, y, 23, brick_at(x, y, 23))
    B((8, 4, 23), (9, 5, 23), 'air', over=True)
    B((11, 5, 23), (13, 7, 23), 'glass', over=True)

    # 3. Zone B / Central Operating Hall partition (z = 17, x = 15..56)
    for x in range(15, 57):
        b.block(x, 4, 17, 'bricks')
        B((x, 5, 17), (x, 7, 17), 'glass')
        b.block(x, 8, 17, brick_at(x, 8, 17))
        b.block(x, 9, 17, f'{WOOD}_log', {'axis': 'x'})
    for x in (16, 22, 23, 46, 47, 54, 55):
        B((x, 5, 17), (x, 7, 17), 'iron_bars', dict(PANE), over=True)
    B((18, 4, 17), (19, 5, 17), 'air', over=True)
    b.block(20, 6, 17, brick_at(20, 6, 17), over=True)
    B((20, 7, 17), (20, 8, 17), 'air', over=True)  # Elevated 1C->F press rail portal at y=7
    B((50, 4, 17), (51, 5, 17), 'air', over=True)

    # 4. Central Operating Hall south wall facing Zones D/F/E (z = 23, x = 15..56)
    for x in range(15, 57):
        if x in (15, 32, 47):
            for y in range(4, 10):
                b.block(x, y, 23, 'stone_bricks' if y == 4 else brick_at(x, y, z=23))
            continue
        b.block(x, 4, 23, 'bricks')
        B((x, 5, 23), (x, 7, 23), 'glass')
        b.block(x, 8, 23, brick_at(x, 8, 23))
        b.block(x, 9, 23, f'{WOOD}_log', {'axis': 'x'})
    for dx in (20, 34, 50):
        B((dx, 4, 23), (dx + 1, 5, 23), 'air', over=True)
    # Dedicated elevated press rail portals at y=7 (x=37 A->F, x=38 1C->F); lower wall (y=4..6) stays solid
    B((37, 6, 23), (38, 6, 23), 'bricks', over=True)
    B((37, 7, 23), (38, 8, 23), 'air', over=True)

    # 5. Zone C / Zone D solid brick-and-oak acoustic partition (x = 15, z = 24..38)
    for z in range(24, 39):
        b.block(15, 4, z, 'deepslate_bricks')
        for y in range(5, 10):
            b.block(15, y, z, f'{WOOD}_planks' if y in (5, 8) and z % 2 == 0 else brick_at(15, y, z))
    B((15, 4, 25), (15, 5, 26), 'air', over=True)
    b.block(15, 4, 29, 'oak_fence_gate', gate_props('east', 'false'), over=True)
    b.block(15, 5, 29, 'air', over=True)

    # 6. Zone D / Zone F shared wall (x = 32, z = 24..38) with shutter window (y=5, z=30..32), 2-high rail portal (32,4..5,29), & D<->F south door (32,4..5,36..37)
    for z in range(24, 39):
        b.block(32, 4, z, 'bricks')
        for y in range(5, 10):
            b.block(32, y, z, brick_at(32, y, z))
    for z in (30, 31, 32):
        shutter_window(b, 32, 5, z, 'west', TRIM_WOOD, open_shutter=active_demo)
    B((32, 4, 29), (32, 5, 29), 'air', over=True)  # 2-high continuous z=29 reject rail portal
    B((32, 4, 36), (32, 5, 37), 'air', over=True)  # Worker/line D<->F pit-access doorway

    # 6b. Dedicated enclosed 2C Group Mirror-Sound Sweetening Room inside Zone D (x=25..31, z=26..33; open top above y=8)
    for x in range(25, 32):
        b.block(x, 4, 26, 'bricks')
        b.block(x, 4, 33, 'bricks')
        for y in (5, 6, 7):
            if 27 <= x <= 30 and y == 5:
                b.block(x, y, 26, 'bricks')
            elif 27 <= x <= 29 and y == 6:
                b.block(x, y, 26, 'light_blue_stained_glass')
            else:
                b.block(x, y, 26, 'glass')
            b.block(x, y, 33, 'glass')
        b.block(x, 8, 26, brick_at(x, 8, 26))
        b.block(x, 8, 33, brick_at(x, 8, 33))
    for z in range(27, 33):
        b.block(25, 4, z, 'bricks')
        B((25, 5, z), (25, 7, z), 'glass')
        b.block(25, 8, z, brick_at(25, 8, z))
    # Corner pilasters framing the 2C glass room
    for cx, cz in ((25, 26), (31, 26), (25, 33), (31, 33)):
        B((cx, 4, cz), (cx, 8, cz), 'stone_bricks', over=True)
    # West unloading gate from 2B (25,4,29), south yukkuri exit gate toward 2E (28,4,33), and worker gate (30,4,33)
    b.block(25, 4, 29, 'oak_fence_gate', gate_props('east', 'true' if active_demo else 'false'), over=True)
    b.block(25, 5, 29, 'air', over=True)
    b.block(28, 4, 33, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    b.block(28, 5, 33, 'air', over=True)
    b.block(30, 4, 33, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    b.block(30, 5, 33, 'air', over=True)

    # 7. Zone F / Zone E permanent single-layer clear glass wall (x = 47, z = 24..38, y=4..7)
    glass_wall(b, 47, 24, 47, 38, y0=4, y1=7)
    for z in range(24, 39):
        b.block(47, 8, z, brick_at(47, 8, z))
        b.block(47, 9, z, f'{WOOD}_log', {'axis': 'z'})
    b.block(47, 4, 29, 'stone_bricks', over=True)  # Solid pier supporting (47,5,29) elevated rail bridge
    B((47, 5, 29), (47, 7, 29), 'air', over=True)


def build_trusses_and_roof(b):
    """Heavy dark-oak/spruce trusses (y=10..16), stepped monitor skylight roof (y=10..17), ZERO chimney."""
    B = b.box

    truss_xs = (8, 14, 20, 26, 32, 38, 44, 50)
    for tx in truss_xs:
        for z in range(7, 39):
            b.block(tx, 10, z, f'{WOOD}_log', {'axis': 'z'})
        for pz in (13, 22, 23, 32):
            top = 16 if pz in (22, 23) else 14
            B((tx, 11, pz), (tx, top, pz), f'{WOOD}_log', {'axis': 'y'})
        b.block(tx, 11, 10, f'stripped_{WOOD}_log', {'axis': 'y'})
        b.block(tx, 11, 35, f'stripped_{WOOD}_log', {'axis': 'y'})
        B((tx, 14, 14), (tx, 14, 31), f'{WOOD}_log', {'axis': 'z'})

    for x in range(1, 59):
        is_trim = x in (1, 2, 8, 14, 20, 26, 32, 38, 44, 50, 57, 58)
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        # North lower slope (z=5..12)
        slab(b, x, 10, 5, mat)
        stairs(b, x, 10, 6, mat, 'south')
        slab(b, x, 11, 7, mat)
        slab(b, x, 11, 8, mat)
        stairs(b, x, 11, 9, mat, 'south')
        slab(b, x, 12, 10, mat)
        slab(b, x, 12, 11, mat)
        stairs(b, x, 12, 12, mat, 'south')

        # South lower slope (z=33..40)
        slab(b, x, 10, 40, mat)
        stairs(b, x, 10, 39, mat, 'north')
        slab(b, x, 11, 38, mat)
        slab(b, x, 11, 37, mat)
        stairs(b, x, 11, 36, mat, 'north')
        slab(b, x, 12, 35, mat)
        slab(b, x, 12, 34, mat)
        stairs(b, x, 12, 33, mat, 'north')

    for x in (2, 57):
        for z in range(7, 13):
            top_y = 11 if z <= 9 else 12
            for y in range(10, top_y):
                b.block(x, y, z, brick_at(x, y, z))
        for z in range(33, 39):
            top_y = 11 if z >= 36 else 12
            for y in range(10, top_y):
                b.block(x, y, z, brick_at(x, y, z))

    for z in (13, 32):
        for x in range(2, 58):
            b.block(x, 12, z, f'{WOOD}_planks')
            if x in (2, 57, *truss_xs):
                b.block(x, 13, z, f'{WOOD}_log', {'axis': 'y'})
            else:
                b.block(x, 13, z, 'glass')
            b.block(x, 14, z, f'{WOOD}_log', {'axis': 'x'})

    for x in range(1, 59):
        is_trim = x in (1, 2, 8, 14, 20, 26, 32, 38, 44, 50, 57, 58)
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        skylight = (not is_trim) and ((x - 2) % 6 in (2, 3, 4))
        for z in range(13, 33):
            front = z <= 22
            d = min(z - 13, 32 - z)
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
                elif d >= 8:
                    slab(b, x, 17, z, 'deepslate_brick')
                else:
                    slab(b, x, 17, z, mat)

    for x in (2, 57):
        for z in range(14, 32):
            d = min(z - 13, 32 - z)
            top_y = 15 if d <= 1 else (16 if d <= 5 else 17)
            for y in range(11, top_y):
                if 19 <= z <= 26 and 13 <= y <= 15:
                    b.block(x, y, z, 'glass')
                else:
                    b.block(x, y, z, brick_at(x, y, z))


def furnish_zones(b, active_demo=False):
    """Place doors, machines, vanilla rail tracks, single gravity stack, signs, furniture, barrels, and lanterns."""
    b.strict = True
    occ = 'true' if active_demo else 'false'

    # ---- Doors ----
    door_pair(b, 9, 6, 'north', kind=WOOD, y=WALK_Y)            # Forecourt -> Zone A
    door_pair(b, 14, 9, 'west', kind='waxed_copper', y=WALK_Y)   # Zone A -> Zone B
    door_pair(b, 8, 23, 'north', kind='waxed_copper', y=WALK_Y)  # Zone A -> Zone C
    door_pair(b, 15, 25, 'west', kind='waxed_copper', y=WALK_Y)  # Zone C -> Zone D
    door_pair(b, 18, 17, 'south', kind='waxed_copper', y=WALK_Y) # Zone B 1C <-> Central Hall
    door_pair(b, 50, 17, 'south', kind='waxed_copper', y=WALK_Y) # Zone B 1A <-> Central Hall
    door_pair(b, 20, 23, 'north', kind='waxed_copper', y=WALK_Y) # Central Hall <-> Zone D
    door_pair(b, 32, 36, 'west', kind='waxed_copper', y=WALK_Y)  # Zone D <-> Zone F Pit Access
    door_pair(b, 34, 23, 'north', kind='waxed_copper', y=WALK_Y) # Central Hall <-> Zone F
    door_pair(b, 50, 23, 'north', kind='waxed_copper', y=WALK_Y) # Central Hall <-> Zone E

    # ---- Forecourt Signs & Crates (all solid-backed, positive-only plain Chinese <= 15 chars/line) ----
    wall_sign(b, 9, 7, 1, 'south', ['红砖油库里加工厂', 'A区按种自动分流', '全线轨道自动流转', ''])
    wall_sign(b, 7, 6, 2, 'north', ['正门入厂参观', '访客自由走大门', '走廊贯通全厂线', ''])
    for x, z, facing in ((3, 2, 'east'), (4, 2, 'east'), (15, 2, 'west'), (16, 2, 'west')):
        b.block(x, WALK_Y, z, 'mcyukkuri:produce_crate', {'facing': facing, 'wood': TRIM_WOOD},
                {'id': string('mcyukkuri:produce_crate')})
    barrel(b, 3, WALK_Y, 4, 'up')
    barrel(b, 16, WALK_Y, 4, 'up')
    b.block(17, WALK_Y, 2, 'hay_block', {'axis': 'y'})
    b.block(18, WALK_Y, 2, 'hay_block', {'axis': 'y'})

    # ---- Zone A: North Reception, Quarantine & Species Auto-Split (x=3..14, z=7..22) ----
    for z in range(10, 14):
        b.block(5, WALK_Y, z, 'oak_planks')
        slab(b, 5, WALK_Y + 1, z, 'oak')
    bench(b, [(3, 10), (3, 11), (3, 12)], 'z', wood='oak', y=WALK_Y)
    wall_sign(b, 3, 6, 11, 'east', ['工头维护站', '定期轮换老亲油', '灵魔育幼余直榨', ''])
    wall_sign(b, 3, 6, 13, 'east', ['自动产线工艺', '滚刷除尘环剃毛', '镜音控甜冷雾锁', ''])
    chest(b, 4, 7, 'south', y=WALK_Y)
    for x, z in ((11, 7), (12, 7), (13, 7), (13, 8)):
        b.block(x, WALK_Y, z, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': 'oak'},
                {'id': string('mcyukkuri:produce_crate')})
    barrel(b, 10, WALK_Y, 7, 'up')
    barrel(b, 10, WALK_Y, 8, 'up')
    chest(b, 12, 8, 'south', y=WALK_Y)

    # Zone A Direct Press Rail (all non-Reimu / non-Marisa species, all ages -> elevated y=7 trestle over hall -> Zone F press_vat nw)
    b.block(9, WALK_Y, 22, 'stone_bricks')
    wall_sign(b, 9, WALK_Y, 21, 'north', ['非灵魔上车口', '自动送往F压榨槽', '其他种全入榨线', ''])
    rail_block(b, 10, 22, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 10, WALK_Y, 21, facing='north', face='floor', powered=active_demo)
    rail_block(b, 11, 22, 'ascending_east', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(12, WALK_Y, 22, 'stone_bricks')
    rail_block(b, 12, 22, 'ascending_east', y=WALK_Y + 1, kind='rail')
    b.block(13, WALK_Y, 22, 'deepslate_bricks')
    b.block(13, WALK_Y + 1, 22, 'deepslate_bricks')
    rail_block(b, 13, 22, 'ascending_east', y=WALK_Y + 2, kind='powered_rail', powered=active_demo)
    for x in range(14, 37):
        b.block(x, WALK_Y + 2, 22, 'spruce_planks')  # Overhead rail beam at y=6, clear y=4..5 walkway underneath
        kind = 'powered_rail' if x in (16, 24, 32) else 'rail'
        rail_block(b, x, 22, 'east_west', y=WALK_Y + 3, kind=kind, powered=active_demo if kind == 'powered_rail' else None)
    b.block(37, WALK_Y + 2, 22, 'spruce_planks')
    rail_block(b, 37, 22, 'south_west', y=WALK_Y + 3, kind='rail')
    rail_block(b, 37, 23, 'north_south', y=WALK_Y + 3, kind='rail')
    b.block(37, WALK_Y + 2, 24, 'spruce_planks')  # Overhead y=6 bridge beam: leaves (37,4..5,24) open walkway!
    rail_block(b, 37, 24, 'north_south', y=WALK_Y + 3, kind='rail')
    b.block(37, WALK_Y + 1, 25, 'deepslate_bricks')
    rail_block(b, 37, 25, 'ascending_north', y=WALK_Y + 2, kind='powered_rail', powered=active_demo)
    b.block(37, WALK_Y, 26, 'deepslate_bricks')
    rail_block(b, 37, 26, 'ascending_north', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    b.block(37, WALK_Y, 27, 'deepslate_bricks')
    b.block(37, WALK_Y, 28, 'deepslate_bricks')
    rail_block(b, 37, 27, 'north_south', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    rail_block(b, 37, 28, 'north_south', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    # ---- Zone B: North Reproduction Line (Reimu & Marisa ONLY, x=15..56, z=7..16, EAST -> WEST) ----
    # 1A Preprocessing (East, x=49..56)
    for x in range(50, 55):
        b.block(x, WALK_Y, 9, 'oak_planks')
    bench(b, [(51, 10), (52, 10)], 'x', wood='oak', y=WALK_Y)
    chest(b, 50, 7, 'south', y=WALK_Y)
    chest(b, 51, 7, 'south', y=WALK_Y)
    b.block(54, WALK_Y, 7, 'water_cauldron', {'level': '3'})
    barrel(b, 55, WALK_Y, 7, 'up')
    barrel(b, 55, WALK_Y, 8, 'up')
    wall_sign(b, 52, 6, 7, 'south', ['1A 灵魔产前准备', '留额茎生服防药', '头顶插橙汁药液袋', ''])
    b.block(52, WALK_Y, 11, 'mcyukkuri:restraint_frame', {'occupied': occ})

    # 1B Maternity Row (x=28..45): 4x brood_restraint at x=30, 34, 38, 42, z=11
    # 4-sided escape-proof baby sweep-rail trench at z=12 (north wall z=11, east dispenser (46,4,12), south glass+brick curb z=13)
    for x in range(28, 46):
        b.block(x, WALK_Y, 10, 'oak_slab', {'type': 'bottom', 'waterlogged': 'false'})
    for x in range(21, 46):
        if x not in (30, 34, 38, 42):
            b.block(x, WALK_Y, 11, 'oak_planks')
    for bx in (30, 34, 38, 42):
        b.block(bx, WALK_Y, 11, 'mcyukkuri:brood_restraint', {'facing': 'south', 'occupied': occ}, over=True)
        barrel(b, bx, WALK_Y, 8, 'up')
        wall_sign(b, bx, 5, 7, 'south', ['固定产台(灵魔)', '多胎落封闭扫轨槽', '空车逐只扫轨西送', ''])

    # Escape-proof East -> West sweep-rail trench along z=12 (x=45 -> x=20) & east dispenser at (46,4,12)
    b.block(46, WALK_Y, 12, 'dispenser', {'facing': 'west', 'triggered': 'false'})
    chest(b, 47, 12, 'west', y=WALK_Y)
    for x in (45, 44, 41, 40, 39, 37, 36, 35, 33, 32, 31, 27, 26, 25, 23, 22, 21):
        rail_block(b, x, 12, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    for x in (43, 42, 38, 34, 30, 29, 28):
        rail_block(b, x, 12, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 24, 12, 'east_west', y=WALK_Y, kind='detector_rail', powered=False)

    # Continuous solid 1-block-high south retaining curb at z=13 (x=21..46): stone_bricks lever piers + clear glass
    lever_piers = {21, 22, 26, 32, 36, 40, 44}
    for x in range(21, 47):
        if x in lever_piers or x == 46:
            b.block(x, WALK_Y, 13, 'stone_bricks')
            if x in lever_piers:
                lever_block(b, x, WALK_Y + 1, 13, facing='north', face='floor', powered=active_demo)
        else:
            b.block(x, WALK_Y, 13, 'glass')

    # 1C West Sorting & Elevated Reject Bridge (20,4,12 -> z=18 y=7 trestle -> x=38 -> press_vat ne)
    rail_block(b, 20, 12, 'south_east', y=WALK_Y, kind='rail')
    rail_block(b, 20, 13, 'ascending_south', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(20, WALK_Y, 14, 'stone_bricks')
    rail_block(b, 20, 14, 'ascending_south', y=WALK_Y + 1, kind='rail')
    b.block(20, WALK_Y, 15, 'deepslate_bricks')
    b.block(20, WALK_Y + 1, 15, 'deepslate_bricks')
    rail_block(b, 20, 15, 'ascending_south', y=WALK_Y + 2, kind='rail')
    b.block(20, WALK_Y + 2, 16, 'spruce_planks')
    rail_block(b, 20, 16, 'north_south', y=WALK_Y + 3, kind='rail')
    rail_block(b, 20, 17, 'north_south', y=WALK_Y + 3, kind='rail')
    b.block(20, WALK_Y + 2, 18, 'spruce_planks')
    rail_block(b, 20, 18, 'north_east', y=WALK_Y + 3, kind='rail')
    for x in range(21, 38):
        b.block(x, WALK_Y + 2, 18, 'spruce_planks')  # Overhead y=6 support beam, clear y=4..5 below
        kind = 'powered_rail' if x in (22, 30, 36) else 'rail'
        rail_block(b, x, 18, 'east_west', y=WALK_Y + 3, kind=kind, powered=active_demo if kind == 'powered_rail' else None)
    b.block(38, WALK_Y + 2, 18, 'spruce_planks')
    rail_block(b, 38, 18, 'south_west', y=WALK_Y + 3, kind='rail')
    for z in range(19, 23):
        b.block(38, WALK_Y + 2, z, 'spruce_planks')  # Overhead hall bridge y=6, open y=4..5 below
        kind = 'powered_rail' if z == 21 else 'rail'
        rail_block(b, 38, z, 'north_south', y=WALK_Y + 3, kind=kind, powered=active_demo if kind == 'powered_rail' else None)
    rail_block(b, 38, 23, 'north_south', y=WALK_Y + 3, kind='rail')
    b.block(38, WALK_Y + 2, 24, 'spruce_planks')  # Overhead y=6 bridge beam: leaves (38,4..5,24) open walkway!
    rail_block(b, 38, 24, 'north_south', y=WALK_Y + 3, kind='rail')
    b.block(38, WALK_Y + 1, 25, 'deepslate_bricks')
    rail_block(b, 38, 25, 'ascending_north', y=WALK_Y + 2, kind='powered_rail', powered=active_demo)
    b.block(38, WALK_Y, 26, 'deepslate_bricks')
    rail_block(b, 38, 26, 'ascending_north', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    b.block(38, WALK_Y, 27, 'deepslate_bricks')
    b.block(38, WALK_Y, 28, 'deepslate_bricks')
    rail_block(b, 38, 27, 'north_south', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    rail_block(b, 38, 28, 'north_south', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    for z in (11, 12):
        b.block(16, WALK_Y, z, 'oak_planks')
        b.block(17, WALK_Y, z, 'oak_planks')
    b.block(17, WALK_Y, 9, f'stripped_{TRIM_WOOD}_log', {'axis': 'y'})
    b.block(17, WALK_Y + 1, 9, f'stripped_{TRIM_WOOD}_log', {'axis': 'y'})
    wall_sign(b, 17, WALK_Y + 1, 10, 'south', ['1C 自动分选台', '健康灵魔进C育幼', '淘汰老油直入F榨', ''])
    for cx in (16, 17, 18):
        chest(b, cx, 7, 'south', y=WALK_Y)
    barrel(b, 19, WALK_Y, 7, 'up')

    # ---- Zone C: Indoor Nursery Buffer (x=3..14, z=24..38) ----
    # Interior oak fence at z=27 with 2-wide walk-in oak_fence_gate aligned with north double door (x=8..9)
    for x in range(3, 15):
        if x in (8, 9):
            b.block(x, WALK_Y, 27, 'oak_fence_gate', gate_props('north', 'false'))
        else:
            b.block(x, WALK_Y, 27, 'oak_fence')
    b.block(6, WALK_Y, 30, 'mcyukkuri:straw_nest', {'facing': 'south', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.block(11, WALK_Y, 34, 'mcyukkuri:straw_nest', {'facing': 'north', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.bowl(5, 33, y=WALK_Y, grain=6)
    b.bowl(10, 37, y=WALK_Y, grain=6)
    b.waterer(5, 35, y=WALK_Y, water=6)
    b.waterer(12, 37, y=WALK_Y, water=6)
    barrel(b, 4, WALK_Y, 37, 'up')
    b.block(13, WALK_Y, 37, 'hay_block', {'axis': 'y'})
    bench(b, [(4, 25), (5, 25)], 'x', wood='oak', y=WALK_Y)
    wall_sign(b, 14, 6, 25, 'west', ['C区 室内育幼栏', '灵魔宝宝安心预甜', '开门抱走东出上轨', ''])
    wall_sign(b, 14, 6, 29, 'west', ['上线发车闸口', '灵梦魔理沙小大油', '自动推上D线轨道', ''])
    place_carpet(b, 5, 29, 12, 31, 'light_blue', y=WALK_Y)
    place_carpet(b, 7, 33, 13, 36, 'yellow', y=WALK_Y)

    # ---- Zone D: Automated Pre-Treatment (2A->2B) -> Enclosed 2C Group Sweetening Room -> 2E Chiller (x=16..31, z=24..38) ----
    # Pre-treatment rail along z=29 from FeedGate (x=16..24, y=4) terminating at (24,4,29) activator unloader into 2C
    rail_block(b, 16, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 17, 29, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 18, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)  # Under 2A dry_brush_cleaner
    rail_block(b, 19, 29, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 20, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 21, 29, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 22, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)  # Under 2B auto_shaver
    rail_block(b, 23, 29, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 24, 29, 'east_west', y=WALK_Y, kind='activator_rail', powered=active_demo)  # Unloads directly into 2C gate (25,4,29)

    # 2A Overhead Automated Dry Brush Cleaner (18,5,29) over z=29 rail, framed by slim iron_bars stanchions
    b.block(17, WALK_Y, 28, 'oak_planks')
    chest(b, 17, 27, 'north', y=WALK_Y)
    b.block(18, WALK_Y, 28, 'iron_bars', dict(PANE))
    b.block(18, WALK_Y, 30, 'iron_bars', dict(PANE))
    b.block(18, WALK_Y + 1, 29, 'mcyukkuri:dry_brush_cleaner', {'facing': 'east', 'active': occ}, over=True)
    lever_block(b, 17, WALK_Y + 1, 28, facing='south', face='floor', powered=active_demo)
    wall_sign(b, 16, 5, 28, 'east', ['2A 干式滚刷除尘', '在轨翻滚一周除浮尘', '全程保持表皮干爽', ''])

    # Booster lever for x=20 & solid backing for 2B wall sign at (20,4,27)
    b.block(20, WALK_Y, 28, 'stone_bricks')
    lever_block(b, 20, WALK_Y + 1, 28, facing='south', face='floor', powered=active_demo)
    wall_sign(b, 20, WALK_Y, 27, 'north', ['2B 自动环形剃毛', '修成圆润光头素胎', '送入独立2C控甜室', ''])

    # 2B Overhead Automated Ring Shaver (22,5,29) over z=29 rail, plus unloader booster at (23,4,28)
    b.block(22, WALK_Y, 28, 'iron_bars', dict(PANE))
    b.block(22, WALK_Y, 30, 'iron_bars', dict(PANE))
    b.block(22, WALK_Y + 1, 29, 'mcyukkuri:auto_shaver', {'facing': 'east', 'active': occ}, over=True)
    b.block(23, WALK_Y, 28, 'stone_bricks')
    lever_block(b, 23, WALK_Y + 1, 28, facing='south', face='floor', powered=active_demo)
    chest(b, 23, 27, 'north', y=WALK_Y)

    # 2C Enclosed Group Mirror-Sound Sweetening Room interior (x=26..31, z=27..32)
    trauma_stage = '1' if active_demo else '0'
    b.block(28, WALK_Y, 27, 'mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': trauma_stage}, over=True)
    place_carpet(b, 27, 29, 29, 31, 'light_gray', y=WALK_Y)
    wall_sign(b, 28, 5, 25, 'north', ['2C 独立控甜室', '群处互嘲照铜镜', '东窗观榨稳升甜', ''])
    wall_sign(b, 31, 6, 30, 'west', ['D<->F 威慑观察窗', '群观旁槽压榨场', '崩溃废品东出榨', ''])

    # Continuous east reject spur inside 2C (31,4,29) through portal (32,4,29) -> (33,4,29) -> F ramp
    rail_block(b, 31, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 31, WALK_Y, 28, facing='south', face='floor', powered=active_demo)
    rail_block(b, 32, 29, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 33, 29, 'east_west', y=WALK_Y, kind='rail')

    # 2C South Gate Exit (28,4,33) -> Westbound Rail along z=34 (x=28..24) -> Elevated 2E Stasis Chiller (23,5,34) -> Hopper -> Barrels
    rail_block(b, 28, 34, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 29, WALK_Y, 34, facing='east', face='floor', powered=active_demo)
    rail_block(b, 27, 34, 'east_west', y=WALK_Y, kind='rail')
    rail_block(b, 26, 34, 'ascending_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 26, WALK_Y, 35, facing='north', face='floor', powered=active_demo)
    b.block(25, WALK_Y, 34, 'stone_bricks')
    rail_block(b, 25, 34, 'east_west', y=WALK_Y + 1, kind='rail')
    b.block(24, WALK_Y, 34, 'stone_bricks')
    rail_block(b, 24, 34, 'east_west', y=WALK_Y + 1, kind='detector_rail', powered=False)
    b.block(24, WALK_Y, 35, 'deepslate_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
    b.block(25, WALK_Y, 35, 'deepslate_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})

    b.block(23, WALK_Y + 1, 34, 'mcyukkuri:stasis_chiller', {'facing': 'east', 'active': occ}, over=True)
    b.block(23, WALK_Y, 34, 'hopper', {'enabled': 'true', 'facing': 'west'})
    barrel(b, 22, WALK_Y, 34, 'north')
    barrel(b, 21, WALK_Y, 34, 'north')
    wall_sign(b, 26, 5, 38, 'north', ['2E 工业冷雾台', '雾化锁甜出大小馒头', '暖处滴橙汁可唤醒', ''])

    # ---- Zone F: Single-Hopper Elevated Pressing Bay (x=33..46, z=24..38) ----
    # West Reject Chute (from Zone D 2C via (32..33,4,29)): powered_rail (34,4,29) -> ascending_east (35,4,29) -> activator (36,5,29)
    rail_block(b, 34, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 35, 29, 'ascending_east', y=WALK_Y, kind='powered_rail', powered=active_demo)
    b.block(35, WALK_Y, 28, 'stone_bricks')
    lever_block(b, 35, WALK_Y + 1, 28, facing='south', face='floor', powered=active_demo)
    b.block(36, WALK_Y, 29, 'deepslate_bricks')
    rail_block(b, 36, 29, 'east_west', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    # East Intake Rail from Zone E (49..39, z=29) with open 2-wide underpass beneath x=42..43, y=6..7 bridge!
    rail_block(b, 49, 29, 'east_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    lever_block(b, 49, WALK_Y, 30, facing='south', face='floor', powered=active_demo)
    rail_block(b, 48, 29, 'ascending_west', y=WALK_Y, kind='powered_rail', powered=active_demo)
    rail_block(b, 47, 29, 'east_west', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    b.block(46, WALK_Y, 29, 'stone_bricks')
    rail_block(b, 46, 29, 'ascending_west', y=WALK_Y + 1, kind='rail')
    b.block(45, WALK_Y, 29, 'deepslate_bricks')
    b.block(45, WALK_Y + 1, 29, 'deepslate_bricks')
    rail_block(b, 45, 29, 'east_west', y=WALK_Y + 2, kind='powered_rail', powered=active_demo)
    b.block(44, WALK_Y + 1, 29, 'spruce_planks')
    rail_block(b, 44, 29, 'ascending_west', y=WALK_Y + 2, kind='rail')
    b.block(43, WALK_Y + 2, 29, 'spruce_planks')
    b.block(42, WALK_Y + 2, 29, 'spruce_planks')
    rail_block(b, 43, 29, 'east_west', y=WALK_Y + 3, kind='rail')
    rail_block(b, 42, 29, 'east_west', y=WALK_Y + 3, kind='powered_rail', powered=active_demo)
    b.block(41, WALK_Y + 1, 29, 'deepslate_bricks')
    rail_block(b, 41, 29, 'ascending_east', y=WALK_Y + 2, kind='rail')
    b.block(40, WALK_Y, 29, 'deepslate_bricks')
    rail_block(b, 40, 29, 'ascending_east', y=WALK_Y + 1, kind='powered_rail', powered=active_demo)
    b.block(39, WALK_Y, 29, 'deepslate_bricks')
    rail_block(b, 39, 29, 'east_west', y=WALK_Y + 1, kind='activator_rail', powered=active_demo)

    # 3 masonry piers under nw/ne/se + west flanking pier + iron_bars safety rails flanking sump pit
    b.block(37, WALK_Y, 29, 'deepslate_bricks')  # pier under nw
    b.block(38, WALK_Y, 29, 'deepslate_bricks')  # pier under ne
    b.block(38, WALK_Y, 30, 'deepslate_bricks')  # pier under se
    b.block(36, WALK_Y, 30, 'deepslate_bricks')
    for z_rail in (31, 32, 33):
        b.block(36, WALK_Y, z_rail, 'iron_bars', dict(PANE))
        b.block(38, WALK_Y, z_rail, 'iron_bars', dict(PANE))

    # Elevated 2x2 press_vat at x=37..38, z=29..30, y=5
    vat_stage = '1' if active_demo else '0'
    for (vx, vz), part in {
        (37, 29): 'nw',
        (38, 29): 'ne',
        (37, 30): 'sw',
        (38, 30): 'se',
    }.items():
        b.block(vx, WALK_Y + 1, vz, 'mcyukkuri:press_vat', {'part': part, 'stage': vat_stage}, over=True)

    # Single gravity discharge stack under sw (37,5,30):
    # (37,4,30) down hopper -> (37,3,30) composter -> (37,2,30) south hopper -> (37,2,31) bone-meal barrel
    b.block(37, WALK_Y, 30, 'hopper', {'enabled': 'true', 'facing': 'down'})
    b.block(37, FLOOR_Y, 30, 'composter', {'level': '7' if active_demo else '0'}, over=True)
    b.block(37, FLOOR_Y - 1, 30, 'hopper', {'enabled': 'true', 'facing': 'south'}, over=True)
    barrel(b, 37, FLOOR_Y - 1, 31, 'south')

    # OJ barrels & plain Chinese sign (clear of x=42..43 underpass & backed by 39,4,28 stone_bricks)
    barrel(b, 36, WALK_Y, 28, 'up')
    b.block(39, WALK_Y, 28, 'stone_bricks')
    barrel(b, 40, WALK_Y, 28, 'up')
    barrel(b, 40, WALK_Y, 27, 'up')
    wall_sign(b, 39, WALK_Y, 27, 'north', ['F区 三墩单漏压榨', '一档出橙汁二档碎', '西南单口通单堆肥桶', ''])

    # ---- Zone E: Adult Sorting Pen (x=48..56, z=24..38) ----
    for x in range(48, 57):
        b.block(x, WALK_Y, 28, 'oak_fence')
    b.block(51, WALK_Y, 28, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    b.block(52, WALK_Y, 28, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    wall_sign(b, 56, 5, 27, 'west', ['E区 灵魔成年暂存', '温良种北送1A产台', '恶劣油东入F压榨槽', ''])

    b.bowl(54, 36, y=WALK_Y, grain=6)
    b.waterer(55, 36, y=WALK_Y, water=6)
    b.block(55, WALK_Y, 37, 'hay_block', {'axis': 'y'})

    # ---- Hanging Industrial Lanterns ----
    lantern_spots = [
        (6, 12), (11, 14), (10, 20),
        (19, 12), (26, 14), (34, 14), (42, 14), (50, 14), (54, 14),
        (18, 20), (26, 20), (34, 20), (42, 20), (50, 20), (54, 20),
        (6, 26), (10, 32), (8, 36),
        (19, 26), (21, 33), (28, 30), (26, 36),
        (35, 26), (42, 33), (39, 36),
        (51, 26), (52, 32), (51, 36),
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
    foreman_anchor = (4, WALK_Y, 12)
    site_marker(b, foreman_anchor, 'mcy_factory_foreman', {
        'ApronLow': relative(foreman_anchor, (7, WALK_Y, 10)),
        'ApronHigh': relative(foreman_anchor, (13, WALK_Y, 16)),
    })

    # 4. Zone B reproduction line anchor (East -> West)
    repro_anchor = (18, WALK_Y, 11)
    site_marker(b, repro_anchor, 'mcy_factory_repro', {
        'Prep': relative(repro_anchor, (52, WALK_Y, 11)),
        'Brood0': relative(repro_anchor, (30, WALK_Y, 11)),
        'Brood1': relative(repro_anchor, (34, WALK_Y, 11)),
        'Brood2': relative(repro_anchor, (38, WALK_Y, 11)),
        'Brood3': relative(repro_anchor, (42, WALK_Y, 11)),
        'Catch0': relative(repro_anchor, (30, WALK_Y, 12)),
        'Catch1': relative(repro_anchor, (34, WALK_Y, 12)),
        'Catch2': relative(repro_anchor, (38, WALK_Y, 12)),
        'Catch3': relative(repro_anchor, (42, WALK_Y, 12)),
        'CartDispenser': relative(repro_anchor, (46, WALK_Y, 12)),
        'RailStart': relative(repro_anchor, (45, WALK_Y, 12)),
        'RailEnd': relative(repro_anchor, (20, WALK_Y, 12)),
        'Sort': relative(repro_anchor, (17, WALK_Y, 11)),
        'RejectEnd': relative(repro_anchor, (20, 7, 16)),
    })

    # 5. Zone C indoor nursery buffer anchor
    nursery_anchor = (8, WALK_Y, 32)
    site_marker(b, nursery_anchor, 'mcy_factory_nursery', {
        'Low': relative(nursery_anchor, (3, WALK_Y, 24)),
        'High': relative(nursery_anchor, (14, WALK_Y, 38)),
        'PenGate': relative(nursery_anchor, (8, WALK_Y, 27)),
        'FeedGate': relative(nursery_anchor, (15, WALK_Y, 29)),
    })

    # 6. Zone D automated manju line anchor (2A DryBrushCleaner -> 2B AutoShaver -> Enclosed 2C TraumaRoom -> 2E StasisChiller)
    manju_anchor = (23, WALK_Y, 31)
    site_marker(b, manju_anchor, 'mcy_factory_manju', {
        'Wash': relative(manju_anchor, (18, 5, 29)),
        'DryCleaner': relative(manju_anchor, (18, 5, 29)),
        'Shave': relative(manju_anchor, (22, 5, 29)),
        'AutoShaver': relative(manju_anchor, (22, 5, 29)),
        'TraumaEntry': relative(manju_anchor, (24, WALK_Y, 29)),
        'Sweeten': relative(manju_anchor, (28, WALK_Y, 27)),
        'TraumaChamber': relative(manju_anchor, (28, WALK_Y, 27)),
        'TraumaRoomLow': relative(manju_anchor, (26, WALK_Y, 27)),
        'TraumaRoomHigh': relative(manju_anchor, (31, WALK_Y, 32)),
        'TraumaExit': relative(manju_anchor, (28, WALK_Y, 33)),
        'Shutter': relative(manju_anchor, (32, 5, 30)),
        'RejectHatch': relative(manju_anchor, (32, WALK_Y, 29)),
        'Chiller': relative(manju_anchor, (23, 5, 34)),
        'Hopper': relative(manju_anchor, (23, WALK_Y, 34)),
        'Output': relative(manju_anchor, (21, WALK_Y, 34)),
        'RejectGate': relative(manju_anchor, (32, WALK_Y, 29)),
    })

    # 7. Zone F single-hopper pressing line anchor
    press_anchor = (35, WALK_Y, 33)
    site_marker(b, press_anchor, 'mcy_factory_press', {
        'RailStart': relative(press_anchor, (46, WALK_Y, 29)),
        'IntakePressStart': relative(press_anchor, (10, WALK_Y, 22)),
        'RejectPortal': relative(press_anchor, (20, 7, 17)),
        'Activator': relative(press_anchor, (39, 5, 29)),
        'RejectActivator': relative(press_anchor, (36, 5, 29)),
        'NorthWestActivator': relative(press_anchor, (37, 5, 28)),
        'NorthEastActivator': relative(press_anchor, (38, 5, 28)),
        'VatLow': relative(press_anchor, (37, 5, 29)),
        'VatHigh': relative(press_anchor, (38, 5, 30)),
        'VatHopper': relative(press_anchor, (37, WALK_Y, 30)),
        'Composter': relative(press_anchor, (37, FLOOR_Y, 30)),
        'BoneMealBarrel': relative(press_anchor, (37, 2, 31)),
        'PitFloor': relative(press_anchor, (37, 2, 32)),
        'JuiceBarrel': relative(press_anchor, (36, WALK_Y, 28)),
    })

    # 8. Zone E adult pen anchor
    pen_anchor = (52, WALK_Y, 33)
    site_marker(b, pen_anchor, 'mcy_factory_adult_pen', {
        'Low': relative(pen_anchor, (48, WALK_Y, 29)),
        'High': relative(pen_anchor, (56, WALK_Y, 37)),
        'FeedGate': relative(pen_anchor, (47, WALK_Y, 29)),
    })

    # 9. Three initial staff spawn anchors
    for role, pos in (
        ('foreman', (4, WALK_Y, 12)),
        ('catcher', (11, WALK_Y, 13)),
        ('line_worker', (30, WALK_Y, 20)),
    ):
        site_marker(b, pos, 'mcy_factory_staff', {'Role': string(role)})


def build_plant(active_demo=False):
    """Build the complete red-brick industrial yukkuri processing plant."""
    b = Building(NAME, SIZE)
    b.floor = WALK_Y
    build_foundation_and_grounds(b)
    build_outer_walls(b)
    build_forecourt(b)
    build_interior_partitions(b, active_demo=active_demo)
    build_trusses_and_roof(b)
    furnish_zones(b, active_demo=active_demo)
    place_markers(b)
    connect_all(b)
    light_up(b)
    return b


def _reach_with_gates(b, start, y=WALK_Y):
    """Flood-fill reachability allowing doors and fence gates (staff/players open gates into pens)."""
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


def _reach_stair(b, start):
    """3D flood-fill reachability allowing 1-block vertical steps (dy in -1, 0, +1) and doors."""
    from check_structure import free, full_block, state_at
    def passable(x, yy, z):
        n, _ = state_at(b, x, yy, z)
        return free(n) or n.endswith('_door')
    def ok(x, y, z):
        if not (0 <= x < b.size[0] and 1 <= y < b.size[1] - 1 and 0 <= z < b.size[2]):
            return False
        if not full_block(name_at(b, x, y - 1, z)):
            return False
        return passable(x, y, z) and passable(x, y + 1, z)
    seen = {start} if ok(*start) else set()
    queue = deque(seen)
    while queue:
        x, y, z = queue.popleft()
        for nx, nz in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
            for dy in (0, -1, 1):
                ny = y + dy
                if (nx, ny, nz) in seen or not ok(nx, ny, nz):
                    continue
                if dy == 1 and not passable(x, y + 2, z):
                    continue
                if dy == -1 and not passable(nx, y + 1, nz):
                    continue
                seen.add((nx, ny, nz))
                queue.append((nx, ny, nz))
    return seen


def check_factory(b=None):
    """Run all deterministic structural, machine, rail, gravity stack, reachability, marker, and patch checks."""
    from check_structure import (
        WORKSTATIONS, door_errors, free, full_block, light_errors, plane_patches, reach_from, roof_patches, state_at,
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
    for pos, (name, props, nbt) in b.blocks.items():
        counts[name] = counts.get(name, 0) + 1
        if name in ('minecraft:campfire', 'minecraft:blue_ice', 'minecraft:white_concrete', 'mcyukkuri:factory_conveyor'):
            errors.append(f'{b.name}: forbidden {name} at {pos}')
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
        if name.endswith('_wall_sign') and nbt:
            msgs = nbt['front_text'][1]['messages'][1][1]
            for raw in msgs:
                txt = json.loads(raw)['text']
                if len(txt) > 15:
                    errors.append(f'{b.name}: wall_sign at {pos} line > 15 chars: {txt!r}')

    allowed_ws = {'minecraft:composter', 'minecraft:barrel', 'minecraft:water_cauldron', 'minecraft:cauldron'}
    disallowed_ws = sorted((set(counts) & WORKSTATIONS) - allowed_ws)
    if disallowed_ws:
        errors.append(f'{b.name}: disallowed villager workstations {disallowed_ws}')

    for forbidden in ('minecraft:campfire', 'minecraft:blue_ice', 'minecraft:white_concrete', 'mcyukkuri:factory_conveyor'):
        if counts.get(forbidden, 0) != 0:
            errors.append(f'{b.name}: expected {forbidden} == 0, got {counts.get(forbidden, 0)}')

    if counts.get('mcyukkuri:brood_restraint', 0) != 4:
        errors.append(f'{b.name}: expected brood_restraint == 4, got {counts.get("mcyukkuri:brood_restraint", 0)}')
    if counts.get('mcyukkuri:restraint_frame', 0) < 1:
        errors.append(f'{b.name}: expected restraint_frame >= 1, got {counts.get("mcyukkuri:restraint_frame", 0)}')

    # Elevated 2x2 press_vat at (37..38, 5, 29..30) over 3 deepslate_bricks piers (nw/ne/se) + single hopper stack under sw
    if counts.get('mcyukkuri:press_vat', 0) != 4:
        errors.append(f'{b.name}: expected press_vat == 4, got {counts.get("mcyukkuri:press_vat", 0)}')
    else:
        xs = sorted({p[0] for p, _ in vat_cells})
        ys = sorted({p[1] for p, _ in vat_cells})
        zs = sorted({p[2] for p, _ in vat_cells})
        if xs != [37, 38] or ys != [5] or zs != [29, 30]:
            errors.append(f'{b.name}: press_vat must be 2x2 at x=37..38, y=5, z=29..30, got {[p for p, _ in vat_cells]}')
    for px, pz in ((37, 29), (38, 29), (38, 30)):
        if name_at(b, px, 4, pz) != 'minecraft:deepslate_bricks':
            errors.append(f'{b.name}: expected masonry pier deepslate_bricks at ({px}, 4, {pz}), got {name_at(b, px, 4, pz)}')
    if state_at(b, 37, 4, 30) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'down'}):
        errors.append(f'{b.name}: expected down hopper at (37, 4, 30), got {state_at(b, 37, 4, 30)}')
    if name_at(b, 37, 3, 30) != 'minecraft:composter':
        errors.append(f'{b.name}: expected composter at (37, 3, 30), got {name_at(b, 37, 3, 30)}')
    if state_at(b, 37, 2, 30) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'south'}):
        errors.append(f'{b.name}: expected south hopper at (37, 2, 30), got {state_at(b, 37, 2, 30)}')
    if name_at(b, 37, 2, 31) != 'minecraft:barrel':
        errors.append(f'{b.name}: expected bone-meal barrel at (37, 2, 31), got {name_at(b, 37, 2, 31)}')

    # Stasis chiller == 1 at (23, 5, 34) directly over west hopper at (23, 4, 34) into barrels (21..22, 4, 34)
    if counts.get('mcyukkuri:stasis_chiller', 0) != 1 or chiller_cells[0][0] != (23, 5, 34):
        errors.append(f'{b.name}: expected stasis_chiller == 1 at (23, 5, 34), got {chiller_cells}')
    if state_at(b, 23, 4, 34) != ('minecraft:hopper', {'enabled': 'true', 'facing': 'west'}):
        errors.append(f'{b.name}: expected west hopper at (23, 4, 34), got {state_at(b, 23, 4, 34)}')
    for cx in (21, 22):
        if name_at(b, cx, 4, 34) != 'minecraft:barrel':
            errors.append(f'{b.name}: expected finished Manju barrel at ({cx}, 4, 34), got {name_at(b, cx, 4, 34)}')

    # Zone B escape-proof z=12 sweep-rail trench (yellow_wool pads, north wall z=11, south glass+brick curb z=13, dispenser (46,4,12))
    for bx in (30, 34, 38, 42):
        if name_at(b, bx, FLOOR_Y, 12) != 'minecraft:yellow_wool' or name_at(b, bx, WALK_Y, 12) not in RAIL_BLOCKS:
            errors.append(f'{b.name}: expected padded sweep-rail cell (yellow_wool + rail) at ({bx}, 4, 12)')
    if name_at(b, 46, WALK_Y, 12) != 'minecraft:dispenser':
        errors.append(f'{b.name}: expected cart dispenser at (46, 4, 12), got {name_at(b, 46, WALK_Y, 12)}')
    for tx in range(21, 46):
        if name_at(b, tx, WALK_Y, 12) not in RAIL_BLOCKS:
            errors.append(f'{b.name}: expected sweep rail at ({tx}, 4, 12)')
        n_wall = name_at(b, tx, WALK_Y, 11)
        if n_wall != 'mcyukkuri:brood_restraint' and not full_block(n_wall):
            errors.append(f'{b.name}: expected north trench curb at ({tx}, 4, 11), got {n_wall}')
        if not full_block(name_at(b, tx, WALK_Y, 13)):
            errors.append(f'{b.name}: expected solid south retaining curb at ({tx}, 4, 13)')

    # Zone D automated stations: dry_brush_cleaner (18,5,29), auto_shaver (22,5,29), enclosed 2C room trauma_chamber (28,4,27),
    # facing open group floor behind shutter window (32,5,30..32) and z=29 reject rail hatch (32,4,29)
    if counts.get('mcyukkuri:dry_brush_cleaner', 0) != 1 or name_at(b, 18, 5, 29) != 'mcyukkuri:dry_brush_cleaner':
        errors.append(f'{b.name}: expected 1 dry_brush_cleaner at (18, 5, 29)')
    if name_at(b, 18, 4, 29) not in RAIL_BLOCKS:
        errors.append(f'{b.name}: expected rail beneath dry_brush_cleaner at (18, 4, 29)')
    if counts.get('mcyukkuri:auto_shaver', 0) != 1 or name_at(b, 22, 5, 29) != 'mcyukkuri:auto_shaver':
        errors.append(f'{b.name}: expected 1 auto_shaver at (22, 5, 29)')
    if name_at(b, 22, 4, 29) not in RAIL_BLOCKS:
        errors.append(f'{b.name}: expected rail beneath auto_shaver at (22, 4, 29)')
    if name_at(b, 24, 4, 29) != 'minecraft:activator_rail':
        errors.append(f'{b.name}: expected 2C unloader activator_rail at (24, 4, 29), got {name_at(b, 24, 4, 29)}')
    if counts.get('mcyukkuri:trauma_chamber', 0) != 1 or name_at(b, 28, 4, 27) != 'mcyukkuri:trauma_chamber':
        errors.append(f'{b.name}: expected 1 trauma_chamber at (28, 4, 27)')
    if name_at(b, 31, 4, 29) not in RAIL_BLOCKS or name_at(b, 32, 4, 29) not in RAIL_BLOCKS:
        errors.append(f'{b.name}: expected continuous z=29 reject rail across (31..32, 4, 29)')
    for sz in (30, 31, 32):
        if name_at(b, 32, 5, sz) != 'minecraft:glass' or name_at(b, 31, 5, sz) != f'minecraft:{TRIM_WOOD}_trapdoor':
            errors.append(f'{b.name}: expected D<->F shutter window at z={sz}')
    if not free(name_at(b, 32, 5, 29)):
        errors.append(f'{b.name}: expected 2-high headroom at reject rail portal (32, 5, 29)')
    for (mx, my, mz), (mname, _, _) in b.blocks.items():
        if mname == 'minecraft:water_cauldron' and 16 <= mx <= 31 and 24 <= mz <= 38:
            errors.append(f'{b.name}: Zone D must stay dry (unexpected cauldron at {(mx, my, mz)})')

    # Exact hopper / composter / rail totals
    if counts.get('minecraft:hopper', 0) != 3:
        errors.append(f'{b.name}: expected hopper == 3 total, got {counts.get("minecraft:hopper", 0)}')
    if counts.get('minecraft:composter', 0) != 1:
        errors.append(f'{b.name}: expected composter == 1, got {counts.get("minecraft:composter", 0)}')
    rail_total = sum(counts.get(r, 0) for r in RAIL_BLOCKS)
    if rail_total < 80:
        errors.append(f'{b.name}: expected vanilla rails >= 80, got {rail_total}')

    # Clean Zone C perimeter (NO west exterior door, NO exterior oak_fence yard)
    for z in range(24, 40):
        for y in range(4, 10):
            if name_at(b, 2, y, z).endswith('_door') or name_at(b, 2, y, z) == 'minecraft:air':
                errors.append(f'{b.name}: Zone C west outer wall (2, {y}, {z}) not solid: {name_at(b, 2, y, z)}')
    for (x, y, z), (name, _, _) in b.blocks.items():
        if name == 'minecraft:oak_fence' and (x < 2 or z > 39):
            errors.append(f'{b.name}: forbidden exterior oak_fence at {(x, y, z)}')

    # Zone E clean north apron (z=26..27)
    for x in range(48, 57):
        for z in (26, 27):
            n = name_at(b, x, WALK_Y, z)
            if n not in ('minecraft:air', 'minecraft:light'):
                errors.append(f'{b.name}: Zone E north strip ({x}, {WALK_Y}, {z}) not clean: {n}')

    # Reachability from (ENTRANCE_X, 0) at y=WALK_Y=4 and 3D stair reachability to pit floor (37, 2, 32)
    seen = reach_from(b, (ENTRANCE_X, 0), WALK_Y)
    seen_gates = _reach_with_gates(b, (ENTRANCE_X, 0), WALK_Y)
    stair_seen = _reach_stair(b, (ENTRANCE_X, WALK_Y, 0))
    reach_targets = {
        'Zone A': (10, 13),
        'Zone B West': (18, 15),
        'Zone B East': (52, 15),
        'Central Floor': (30, 20),
        'Zone C Vestibule': (8, 25),
        'Zone D': (20, 36),
        'Zone F North': (36, 26),
        'Zone F': (35, 34),
        'Zone F Pit Stair Top': (37, 34),
        'Zone E Walkway': (52, 26),
    }
    for label, cell in reach_targets.items():
        if cell not in seen:
            errors.append(f'{b.name}: {label} {cell} unreachable on foot from ({ENTRANCE_X}, 0)')
    if (8, 32) not in seen_gates:
        errors.append(f'{b.name}: Zone C pen interior (8, 32) unreachable through fence gate')
    if (28, 30) not in seen_gates:
        errors.append(f'{b.name}: Zone D enclosed 2C room (28, 30) unreachable through exit gate')
    if (52, 33) not in seen_gates:
        errors.append(f'{b.name}: Zone E pen interior (52, 33) unreachable through pen gate')

    if (37, 2, 32) not in stair_seen:
        errors.append(f'{b.name}: bone-meal pit floor (37, 2, 32) unreachable via _reach_stair from ({ENTRANCE_X}, {WALK_Y}, 0)')
    if not free(name_at(b, 37, 4, 32)) or not free(name_at(b, 37, 5, 32)):
        errors.append(f'{b.name}: bone-meal pit floor (37, 2, 32) lacks upper clearance')
    if name_at(b, 37, 2, 33) == 'minecraft:air' or not all(free(name_at(b, 37, yy, 33)) for yy in (3, 4, 5)):
        errors.append(f'{b.name}: bone-meal pit step (37, 33) invalid')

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
        for k in ('ApronLow', 'ApronHigh'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_repro', []):
        for k in ('Prep', 'Brood0', 'Brood1', 'Brood2', 'Brood3', 'RailStart', 'RailEnd', 'Sort', 'RejectEnd'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_nursery', []):
        for k in ('Low', 'High', 'PenGate', 'FeedGate'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_manju', []):
        for k in ('Wash', 'Shave', 'Sweeten', 'Shutter', 'Chiller', 'Hopper', 'Output', 'RejectGate'):
            resolve(bpos, data, k)
    for bpos, data in markers.get('mcy_factory_press', []):
        for k in ('RailStart', 'Activator', 'RejectActivator', 'VatLow', 'VatHigh', 'VatHopper', 'Composter', 'BoneMealBarrel', 'PitFloor', 'JuiceBarrel'):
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
        ('z=6', [(x, y, 6) for x in range(2, 58) for y in range(4, 10)]),
        ('z=39', [(x, y, 39) for x in range(2, 58) for y in range(4, 10)]),
        ('x=2', [(2, y, z) for z in range(6, 40) for y in range(4, 10)]),
        ('x=57', [(57, y, z) for z in range(6, 40) for y in range(4, 10)]),
    )
    errors.extend(f'{b.name}: {e}' for e in plane_patches(b, planes))
    errors.extend(f'{b.name}: {e}' for e in roof_patches(b, skip=f'minecraft:{WOOD}_planks'))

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
