"""Style Study B: Red-Brick & Timber Industrial Hall (红砖工业大厂) for the Yukkuri Processing Plant.

Coordinate convention (64 x 18 x 48, x east, y up, z south):
- North loading forecourt & double cart gates: z = 0..5 (NW gatehouse & covered brick archway x = 10..15)
- Main red-brick & dark-timber hall: x = 6..61 (interior 7..60), z = 6..43 (interior 7..42)
- West & South fenced grassy adoption yard: x = 0..5, z = 24..47 and x = 0..20, z = 44..47
- Floor y = 2, walking surface y = 3, main eaves y = 9, stepped monitor skylight roof y = 11..16
- Zone A (NW reception & quarantine): x = 7..18, z = 7..24
- Zone B (North full-span reproduction line): x = 19..60, z = 7..17
- Grand Central Operating Floor (6-block open aisle): x = 19..60, z = 19..24
- Zone C (SW young pre-sweetening buffer): x = 7..17, z = 26..42
- Zone D (South-Left manju line, 2A->2B->2C->2D): x = 19..34, z = 26..42
- Zone F (South-Center pressing line, 6-block conveyor -> 2x2 press_vat): x = 36..49, z = 26..42
- Zone E (South-Right adult sorting buffer pen): x = 51..60, z = 26..42
"""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
import common
from build import barrel, carpet, slab, stairs
from palette import pick

SIZE = [64, 18, 48]
FLOOR_Y = 2
WALK_Y = 3
EAVES_Y = 9
RIDGE_Y = 16

WOOD = 'dark_oak'
TRIM_WOOD = 'spruce'
PANE = dict(common.PANE)


def brick_at(x, y, z, salt=13):
    """Weathered Showa-era red-brick masonry mix (bricks + mud_bricks, never >6x6 plain patch)."""
    return pick((('bricks', 74), ('mud_bricks', 26)), x + y * 3, z + y * 5, salt)


def plinth_at(x, z):
    return pick((('deepslate_bricks', 70), ('stone_bricks', 30)), x, z, 19)


def cobble_at(x, z):
    return pick((('cobblestone', 62), ('mossy_cobblestone', 14), ('stone_bricks', 14), ('gravel', 10)), x, z, 23)


def gate_props(facing, open_gate='false'):
    return {'facing': facing, 'open': open_gate, 'powered': 'false', 'in_wall': 'false'}


def build_foundation_and_grounds(b):
    """Foundation slab, exterior cobblestone forecourt, adoption yard, and zone floors."""
    B = b.box
    B((0, 0, 0), (63, 1, 47), 'stone_bricks')

    # Exterior aprons & yards at y = 2
    for x in range(64):
        for z in range(48):
            if 6 <= x <= 61 and 6 <= z <= 43:
                continue
            if z <= 5 and 4 <= x <= 61:
                b.block(x, FLOOR_Y, z, cobble_at(x, z))
            elif (0 <= x <= 5 and 24 <= z <= 47) or (0 <= x <= 20 and 44 <= z <= 47):
                b.block(x, FLOOR_Y, z, 'grass_block', {'snowy': 'false'})
            else:
                b.block(x, FLOOR_Y, z, pick((('cobblestone', 45), ('andesite', 30), ('gravel', 25)), x, z, 31))

    # Base hall floor slab at y = 2 so all outer walls, partitions, and door thresholds sit on solid stone_bricks
    B((6, FLOOR_Y, 6), (61, FLOOR_Y, 43), 'stone_bricks')

    # Cobblestone path from Zone C side door (x=6, z=34..35) into the adoption yard
    for x in range(2, 6):
        for z in (34, 35):
            b.block(x, FLOOR_Y, z, cobble_at(x, z), over=True)

    # Interior floors at y = 2
    # Zone A: stone_bricks border + 7x8 open dry polished_andesite quarantine floor (x=11..17, z=10..17)
    B((7, FLOOR_Y, 7), (18, FLOOR_Y, 24), 'stone_bricks')
    B((11, FLOOR_Y, 10), (17, FLOOR_Y, 17), 'polished_andesite')

    # Zone B: smooth_stone / stone_bricks work floor, oak_planks under preprocessing, brick curb at z=10
    B((19, FLOOR_Y, 7), (60, FLOOR_Y, 17), 'smooth_stone')
    B((19, FLOOR_Y, 7), (26, FLOOR_Y, 17), 'oak_planks')
    B((28, FLOOR_Y, 10), (45, FLOOR_Y, 10), 'bricks')

    # Grand Central Operating Floor (x=19..60, z=19..24, 6 blocks wide N-S running W-E)
    for x in range(19, 61):
        for z in range(19, 25):
            if z in (19, 24):
                b.block(x, FLOOR_Y, z, 'stone_bricks')
            elif 48 <= x <= 51:
                b.block(x, FLOOR_Y, z, 'cracked_stone_bricks' if x in (49, 50) else 'stone_bricks')
            else:
                b.block(x, FLOOR_Y, z, 'polished_andesite')

    # Zone C: calm warm timber floor
    B((7, FLOOR_Y, 26), (17, FLOOR_Y, 42), 'spruce_planks')
    B((8, FLOOR_Y, 29), (16, FLOOR_Y, 39), 'oak_planks')

    # Zone D: sanitary polished_andesite + stone_bricks trim
    B((19, FLOOR_Y, 26), (34, FLOOR_Y, 42), 'polished_andesite')
    B((19, FLOOR_Y, 26), (34, FLOOR_Y, 26), 'stone_bricks')
    B((19, FLOOR_Y, 42), (34, FLOOR_Y, 42), 'stone_bricks')

    # Zone F: wet industrial deepslate_bricks + stone_bricks drain border around press vat
    B((36, FLOOR_Y, 26), (49, FLOOR_Y, 42), 'stone_bricks')
    B((39, FLOOR_Y, 29), (46, FLOOR_Y, 37), 'deepslate_bricks')

    # Zone E: flat smooth_stone + oak_planks pen floor
    B((51, FLOOR_Y, 26), (60, FLOOR_Y, 42), 'smooth_stone')
    B((51, FLOOR_Y, 31), (60, FLOOR_Y, 41), 'oak_planks')


def build_outer_walls(b):
    """Red-brick exterior walls (x=6..61, z=6..43), deepslate plinth, brick pilasters, tall arched windows."""
    B = b.box
    north_piers = {6, 10, 15, 20, 26, 32, 38, 44, 50, 56, 61}
    south_piers = {6, 12, 18, 24, 30, 35, 41, 46, 50, 56, 61}
    side_piers = {6, 12, 18, 25, 31, 37, 43}

    # North wall (z = 6) and South wall (z = 43)
    for z, piers in ((6, north_piers), (43, south_piers)):
        for x in range(6, 62):
            b.block(x, 3, z, plinth_at(x, z))
            if x in piers:
                B((x, 3, z), (x, 8, z), 'deepslate_bricks' if z == 6 and x in (10, 15) else 'stone_bricks')
            else:
                for y in range(4, 9):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, 9, z, f'{WOOD}_log', {'axis': 'x'})

    # West wall (x = 6) and East wall (x = 61)
    for x in (6, 61):
        for z in range(7, 43):
            b.block(x, 3, z, plinth_at(x, z))
            if z in side_piers:
                B((x, 3, z), (x, 8, z), 'stone_bricks')
            else:
                for y in range(4, 9):
                    b.block(x, y, z, brick_at(x, y, z))
            b.block(x, 9, z, f'{WOOD}_log', {'axis': 'z'})

    # Tall multi-pane industrial windows (y=4..7, brick_stairs arch corners at y=7)
    # North facade windows over Zone B
    for x0 in (22, 28, 34, 40, 46, 52, 57):
        B((x0, 4, 6), (x0 + 2, 7, 6), 'glass', over=True)
        stairs(b, x0, 7, 6, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 7, 6, 'brick', 'west', 'top')

    # South facade windows (solid behind Zone C acoustic buffer except small high clerestory? Keep Zone C quiet: windows on D, F, E)
    for x0 in (20, 26, 37, 42, 52, 57):
        B((x0, 4, 43), (x0 + 2, 7, 43), 'glass', over=True)
        stairs(b, x0, 7, 43, 'brick', 'east', 'top')
        stairs(b, x0 + 2, 7, 43, 'brick', 'west', 'top')
    # Small high viewing/light window on Zone C south wall (y=6..7 only, keeps pen calm)
    for x0 in (8, 14):
        B((x0, 6, 43), (x0 + 2, 6, 43), 'glass', over=True)

    # West wall windows (Zone A & Zone C high windows)
    for z0 in (8, 14, 20):
        B((6, 4, z0), (6, 7, z0 + 2), 'glass', over=True)
        stairs(b, 6, 7, z0, 'brick', 'south', 'top')
        stairs(b, 6, 7, z0 + 2, 'brick', 'north', 'top')
    for z0 in (27, 39):
        B((6, 5, z0), (6, 6, z0 + 1), 'glass', over=True)

    # East wall windows (Zone B & Zone E)
    for z0 in (8, 14, 20, 27, 33, 39):
        B((61, 4, z0), (61, 7, z0 + 2), 'glass', over=True)
        stairs(b, 61, 7, z0, 'brick', 'south', 'top')
        stairs(b, 61, 7, z0 + 2, 'brick', 'north', 'top')

    # North facade main entrance archway opening (x=12..13 double door, x=11 & 14 brick+glass sidelights)
    B((11, 3, 6), (14, 6, 6), 'air', over=True)
    b.block(11, 3, 6, 'deepslate_bricks', over=True)
    b.block(14, 3, 6, 'deepslate_bricks', over=True)
    B((11, 4, 6), (11, 5, 6), 'glass', over=True)
    B((14, 4, 6), (14, 5, 6), 'glass', over=True)
    stairs(b, 11, 6, 6, 'brick', 'east', 'top')
    stairs(b, 14, 6, 6, 'brick', 'west', 'top')

    # Zone C dedicated exterior side door opening (x=6, z=34..35)
    B((6, 3, 34), (6, 5, 35), 'air', over=True)
    B((6, 5, 34), (6, 5, 35), f'{WOOD}_planks', over=True)


def build_forecourt_and_yard(b):
    """Cobblestone loading forecourt with double cart gates at z=0, covered brick archway, and SW adoption yard."""
    B = b.box
    # North perimeter wall along z=0 (x=6..21) with 6-wide double cart gate at x=10..15
    for x in range(6, 22):
        if 10 <= x <= 15:
            continue
        b.block(x, 3, 0, plinth_at(x, 0))
        b.block(x, 4, 0, brick_at(x, 4, 0))
        b.block(x, 5, 0, 'stone_brick_wall')

    # Cart gate brick piers at x=9 and x=16, z=0, with timber sign gantry across z=0
    for px in (9, 16):
        B((px, 3, 0), (px, 6, 0), 'deepslate_bricks')
        b.block(px, 7, 0, 'stone_brick_slab', {'type': 'bottom', 'waterlogged': 'false'})
        b.block(px, 6, 1, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    B((10, 6, 0), (15, 6, 0), f'{WOOD}_log', {'axis': 'x'})
    B((10, 7, 0), (15, 7, 0), f'{TRIM_WOOD}_slab', {'type': 'bottom', 'waterlogged': 'false'})
    # Double cart gate leaves at x=10..11 & 14..15 (open inward/ajar look with oak_fence_gate)
    for gx in (10, 11, 14, 15):
        b.block(gx, 3, 0, f'{WOOD}_fence_gate', gate_props('south', 'true'))

    # Covered brick archway porch (x=10..15, z=3..5) leading into Zone A (z=6)
    for px in (10, 15):
        B((px, 3, 3), (px, 6, 3), 'bricks')
        b.block(px, 3, 3, 'deepslate_bricks', over=True)
    B((10, 7, 3), (15, 7, 5), f'{WOOD}_planks')
    for x in range(10, 16):
        stairs(b, x, 6, 3, 'brick', 'south', 'top') if x in (11, 14) else None
        slab(b, x, 8, 4, TRIM_WOOD)
        stairs(b, x, 7, 2, TRIM_WOOD, 'north')
        b.block(x, 8, 5, f'{TRIM_WOOD}_stairs', {'facing': 'south', 'half': 'bottom', 'shape': 'straight', 'waterlogged': 'false'})
    # Clear air inside the archway
    B((11, 3, 3), (14, 5, 5), 'air', over=True)
    B((11, 6, 4), (14, 6, 5), 'air', over=True)

    # East forecourt low bollard/fence along z=0 (x=22..61)
    for x in range(22, 62):
        if x % 6 == 0:
            b.block(x, 3, 0, 'stone_bricks')
            b.block(x, 4, 0, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
        elif x % 2 == 0:
            b.block(x, 3, 0, 'cobblestone_wall')

    # Fenced West & South grassy adoption yard (x=0..5, z=24..47 and x=0..20, z=44..47)
    for z in range(24, 48):
        b.block(0, 3, z, 'oak_fence')
    for x in range(1, 6):
        b.block(x, 3, 24, 'oak_fence')
    for x in range(1, 21):
        b.block(x, 3, 47, 'oak_fence')
    for z in range(44, 47):
        b.block(20, 3, z, 'oak_fence')
    b.block(0, 3, 34, 'oak_fence_gate', gate_props('west', 'false'), over=True)
    b.block(0, 3, 35, 'oak_fence_gate', gate_props('west', 'false'), over=True)
    # Yard foliage & seating
    for x, z, plant in ((2, 28, 'dandelion'), (3, 31, 'poppy'), (2, 39, 'short_grass'), (4, 42, 'dandelion'), (10, 45, 'poppy'), (15, 45, 'short_grass')):
        b.block(x, 3, z, plant)
    b.block(4, 3, 26, 'hay_block', {'axis': 'y'})
    b.block(1, 3, 45, 'oak_bench' if False else 'oak_planks')  # yard rest post / lantern
    b.block(5, 3, 24, 'oak_fence')
    b.block(5, 4, 24, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    b.block(0, 4, 33, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})
    b.block(0, 4, 47, 'lantern', {'hanging': 'false', 'waterlogged': 'false'})


def build_interior_partitions(b):
    """Zone partitions: clear glass sightlines, acoustic C/D barrier, D/F shutter wall, F/E glass wall."""
    B = b.box

    # 1. Zone A east wall (x = 18, z = 7..18): door & viewing window to Zone B; z = 19..24 open to Central Hall!
    for z in range(7, 19):
        b.block(18, 3, z, 'bricks')
        for y in range(4, 9):
            b.block(18, y, z, brick_at(18, y, z))
    # Staff double doorway A -> B preprocessing (z = 9..10)
    B((18, 3, 9), (18, 4, 10), 'air', over=True)
    # Viewing glass A -> B (z = 13..16, y = 4..6)
    B((18, 4, 13), (18, 6, 16), 'glass', over=True)
    # Archway frame between Zone A and Grand Central Operating Floor at (18, 19..24)
    B((18, 7, 19), (18, 8, 24), f'{WOOD}_log', {'axis': 'z'})

    # 2. Zone A / Zone C partition (z = 25, x = 7..17): double door + viewing glass into C
    for x in range(7, 18):
        b.block(x, 3, 25, 'bricks')
        for y in range(4, 9):
            b.block(x, y, 25, brick_at(x, y, 25))
    B((11, 3, 25), (12, 4, 25), 'air', over=True)
    B((14, 4, 25), (16, 6, 25), 'glass', over=True)

    # 3. Zone B / Central Operating Floor partition (z = 18, x = 19..60):
    # Low brick curb y=3, single-layer clear glass y=4..6 (iron_bars accents at ends), timber header y=7..8
    for x in range(19, 61):
        b.block(x, 3, 18, 'bricks')
        B((x, 4, 18), (x, 6, 18), 'glass')
        b.block(x, 7, 18, brick_at(x, 7, 18))
        b.block(x, 8, 18, f'{WOOD}_log', {'axis': 'x'})
    # Iron bars accent bays near prep & east sorting (keeping breeders x=28..45 100% clear glass!)
    for x in (20, 21, 25, 26, 48, 49):
        B((x, 4, 18), (x, 6, 18), 'iron_bars', dict(PANE), over=True)
    # Zone B reject chute gate opening: keep z=18 wall uniform glass+brick sill (rejects transfer via staff gate at x=56..57 or overhead/cart)
    # Staff double doors at x=22..23 (prep) and x=56..57 (sorting)
    B((22, 3, 18), (23, 4, 18), 'air', over=True)
    B((56, 3, 18), (57, 4, 18), 'air', over=True)

    # 4. South Hall north wall facing Central Operating Floor (z = 25, x = 18..60)
    for x in range(18, 61):
        if x in (18, 35, 50):
            for y in range(3, 9):
                b.block(x, y, 25, 'stone_bricks' if y == 3 else brick_at(x, y, 25))
            continue
        b.block(x, 3, 25, 'bricks')
        B((x, 4, 25), (x, 6, 25), 'glass')
        b.block(x, 7, 25, brick_at(x, 7, 25))
        b.block(x, 8, 25, f'{WOOD}_log', {'axis': 'x'})
    # Staff doors along z = 25 into Zone D (x=22..23), Zone F (x=37..38), Zone E (x=55..56)
    for dx in (22, 37, 55):
        B((dx, 3, 25), (dx + 1, 4, 25), 'air', over=True)

    # 5. Zone C / Zone D solid brick-and-oak acoustic partition (x = 18, z = 26..42, NO glass!)
    for z in range(26, 43):
        b.block(18, 3, z, 'deepslate_bricks')
        for y in range(4, 9):
            b.block(18, y, z, f'{WOOD}_planks' if y in (4, 7) and z % 2 == 0 else brick_at(18, y, z))
    # Staff acoustic door at z=27..28 & gated feed chute from C to D at z=31
    B((18, 3, 27), (18, 4, 28), 'air', over=True)
    b.block(18, 3, 31, 'oak_fence_gate', gate_props('east', 'false'), over=True)

    # 6. Zone D / Zone F shared wall (x = 35, z = 26..42) with shutter_window at z=31..33
    for z in range(26, 43):
        b.block(35, 3, z, 'bricks')
        for y in range(4, 9):
            b.block(35, y, z, brick_at(35, y, z))
    # Permanent lower glass + upper shutter_window at z=31..33 so 2C child sees 2x2 press_vat
    for z in (31, 32, 33):
        b.block(35, 3, z, 'glass', over=True)
        common.shutter_window(b, 35, 4, z, 'west', TRIM_WOOD, open_shutter=True)
    # Overpressure reject chute gate from 2C to Zone F at (35, 3, 30), north of shutter_window
    b.block(35, 3, 30, 'oak_fence_gate', gate_props('east', 'false'), over=True)

    # 7. Zone F / Zone E permanent single-layer clear glass wall (x = 50, z = 26..42, y=3..6)
    common.glass_wall(b, 50, 26, 50, 42, y0=3, y1=6)
    for z in range(26, 43):
        b.block(50, 7, z, brick_at(50, 7, z))
        b.block(50, 8, z, f'{WOOD}_log', {'axis': 'z'})
    # Gated chute feeding Zone F's long westbound intake conveyor at (50, 3, 31)
    b.block(50, 3, 31, 'oak_fence_gate', gate_props('west', 'false'), over=True)


def build_trusses_and_roof(b):
    """Heavy dark-oak/spruce trusses (y=9..15), stepped monitor skylight roof (y=9..16), brick chimney stack."""
    B = b.box

    # Heavy dark-oak roof trusses every 6 blocks along x (x = 12, 18, 24, 30, 36, 42, 48, 54)
    for tx in (12, 18, 24, 30, 36, 42, 48, 54):
        for z in range(7, 43):
            b.block(tx, 9, z, f'{WOOD}_log', {'axis': 'z'})
        # King/queen posts rising to the monitor clerestory & upper roof
        for pz in (14, 24, 25, 35):
            top = 15 if pz in (24, 25) else 13
            B((tx, 10, pz), (tx, top, pz), f'{WOOD}_log', {'axis': 'y'})
        # Diagonal timber struts in truss plane
        b.block(tx, 10, 10, f'stripped_{WOOD}_log', {'axis': 'y'})
        b.block(tx, 10, 39, f'stripped_{WOOD}_log', {'axis': 'y'})
        B((tx, 13, 15), (tx, 13, 34), f'{WOOD}_log', {'axis': 'z'})

    # Lower side pitched roofs (North z=5..13, South z=36..44, x=5..62, rising y=9 -> y=11)
    for x in range(5, 63):
        is_trim = x in (5, 6, 61, 62) or x % 12 == 0
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        # North slope
        slab(b, x, 9, 5, mat)
        stairs(b, x, 9, 6, mat, 'south')
        slab(b, x, 10, 7, mat)
        slab(b, x, 10, 8, mat)
        stairs(b, x, 10, 9, mat, 'south')
        slab(b, x, 11, 10, mat)
        slab(b, x, 11, 11, mat)
        slab(b, x, 11, 12, mat)
        stairs(b, x, 11, 13, mat, 'south')
        # South slope (mirrored)
        slab(b, x, 9, 44, mat)
        stairs(b, x, 9, 43, mat, 'north')
        slab(b, x, 10, 42, mat)
        slab(b, x, 10, 41, mat)
        stairs(b, x, 10, 40, mat, 'north')
        slab(b, x, 11, 39, mat)
        slab(b, x, 11, 38, mat)
        slab(b, x, 11, 37, mat)
        stairs(b, x, 11, 36, mat, 'north')

    # Gable end masonry filling below lower slopes (x=6 and x=61)
    for x in (6, 61):
        for z in range(7, 14):
            top_y = 9 if z <= 6 else (10 if z <= 9 else 11)
            for y in range(9, top_y):
                b.block(x, y, z, brick_at(x, y, z))
        for z in range(36, 43):
            top_y = 9 if z >= 43 else (10 if z >= 40 else 11)
            for y in range(9, top_y):
                b.block(x, y, z, brick_at(x, y, z))

    # Monitor clerestory walls at z=14 and z=35 (y=11..13, continuous glass skylight ribbon at y=12)
    for z in (14, 35):
        for x in range(6, 62):
            b.block(x, 11, z, f'{WOOD}_planks')
            if x in (6, 12, 18, 24, 30, 36, 42, 48, 54, 61):
                b.block(x, 12, z, f'{WOOD}_log', {'axis': 'y'})
            else:
                b.block(x, 12, z, 'glass')
            b.block(x, 13, z, f'{WOOD}_log', {'axis': 'x'})

    # Stepped monitor upper roof (z=14..35, x=5..62, rising y=14..16 over central operating floor)
    for x in range(5, 63):
        is_trim = x in (5, 6, 61, 62) or x % 12 == 0
        mat = 'deepslate_brick' if is_trim else TRIM_WOOD
        skylight = (not is_trim) and (x % 6 in (2, 3, 4))
        for z in range(14, 36):
            front = z <= 24
            d = min(z - 14, 35 - z)  # 0..10
            if d in (0, 1):
                if d == 0:
                    slab(b, x, 14, z, mat)
                else:
                    stairs(b, x, 14, z, mat, 'south' if front else 'north')
            elif d in (2, 3, 4, 5):
                if skylight and d in (3, 4):
                    b.block(x, 15, z, 'glass')
                elif d in (2, 3):
                    slab(b, x, 15, z, mat)
                elif d == 4:
                    stairs(b, x, 15, z, mat, 'south' if front else 'north')
                else:
                    slab(b, x, 15, z, mat, 'top')
            else:
                if skylight and d in (7, 8):
                    b.block(x, 16, z, 'glass')
                elif d >= 9:
                    slab(b, x, 16, z, 'deepslate_brick')
                else:
                    slab(b, x, 16, z, mat)

    # Monitor gable ends (x=6 and x=61, z=15..34) with circular/tall clerestory windows
    for x in (6, 61):
        for z in range(15, 35):
            d = min(z - 14, 35 - z)
            top_y = 14 if d <= 1 else (15 if d <= 5 else 16)
            for y in range(10, top_y):
                if 21 <= z <= 28 and 12 <= y <= 14:
                    b.block(x, y, z, 'glass')
                else:
                    b.block(x, y, z, brick_at(x, y, z))

    # Brick chimney stack rising over Zone D's campfire bay from roof plate y=8..16 (clean of cut_y=7)
    for x in (31, 32):
        for z in (29, 30):
            b.block(x, 8, z, 'deepslate_bricks', over=True)
            for y in range(9, 16):
                b.block(x, y, z, brick_at(x, y, z, salt=41), over=True)
            b.block(x, 16, z, 'brick_wall', over=True)


def furnish_zones(b):
    """Place doors, machines, conveyors, signs, furniture, crates, barrels, and lanterns."""
    b.strict = True

    # ---- Doors ----
    # North main cart entrance (x=12..13, z=6, facing north)
    common.door_pair(b, 12, 6, 'north', kind=WOOD)
    # Zone A <-> Zone B prep (x=18, z=9..10, facing west)
    common.door_pair(b, 18, 9, 'west', kind='waxed_copper')
    # Zone A <-> Zone C (x=11..12, z=25, facing north)
    common.door_pair(b, 11, 25, 'north', kind='waxed_copper')
    # Zone C dedicated exterior side door to adoption yard (x=6, z=34..35, facing west)
    common.door_pair(b, 6, 34, 'west', kind=WOOD)
    # Zone C <-> Zone D acoustic staff door (x=18, z=27..28, facing west)
    common.door_pair(b, 18, 27, 'west', kind='waxed_copper')
    # Central Operating Floor <-> Zone B (x=22..23, x=56..57, z=18, facing south)
    common.door_pair(b, 22, 18, 'south', kind='waxed_copper')
    common.door_pair(b, 56, 18, 'south', kind='waxed_copper')
    # Central Operating Floor <-> D, F, E (z=25, facing north)
    common.door_pair(b, 22, 25, 'north', kind='waxed_copper')
    common.door_pair(b, 37, 25, 'north', kind='waxed_copper')
    common.door_pair(b, 55, 25, 'north', kind='waxed_copper')

    # ---- Forecourt Signs & Crates ----
    common.wall_sign(b, 12, 5, 0, 'south', ['红砖油库里加工厂', 'SHOWA YUKKURI', 'PROCESSING HALL', ''])
    common.wall_sign(b, 11, 5, 2, 'north', ['接待 · 入厂检疫', 'A区 · 前庭入口', '', ''])
    for x, z, facing in ((7, 2, 'east'), (8, 2, 'east'), (17, 2, 'west'), (18, 2, 'west')):
        b.block(x, 3, z, 'mcyukkuri:produce_crate', {'facing': facing, 'wood': TRIM_WOOD},
                {'id': common.string('mcyukkuri:produce_crate')})
    barrel(b, 7, 3, 4, 'up')
    barrel(b, 18, 3, 4, 'up')
    b.block(19, 3, 2, 'hay_block', {'axis': 'y'})
    b.block(20, 3, 2, 'hay_block', {'axis': 'y'})

    # ---- Zone A: Reception & Quarantine (x=7..18, z=7..24) ----
    # Foreman's oak reception counter (x=9, z=10..14) + bench + notice board
    for z in range(10, 15):
        b.block(9, 3, z, 'oak_planks')
        slab(b, 9, 4, z, 'oak')
    common.bench(b, [(7, 11), (7, 12), (7, 13)], 'z', wood='oak')
    common.wall_sign(b, 7, 5, 11, 'east', ['厂务告示板', '先去饰清洗全剃', '再精细控甜定型', '禁对馒头原料用防药'])
    common.wall_sign(b, 7, 5, 13, 'east', ['工头接待处', '对话领活 · 领养良油', '外勤入厂开篮分流', ''])
    common.chest(b, 8, 8, 'south')
    # Unloading crates & barrels beside the 7x8 open dry quarantine floor (x=11..17, z=10..17)
    for x, z in ((15, 7), (16, 7), (17, 7), (17, 8)):
        b.block(x, 3, z, 'mcyukkuri:produce_crate', {'facing': 'south', 'wood': 'oak'},
                {'id': common.string('mcyukkuri:produce_crate')})
    barrel(b, 14, 3, 7, 'up')
    barrel(b, 14, 3, 8, 'up')
    common.chest(b, 16, 8, 'south')

    # ---- Zone B: Reproduction Line (x=19..60, z=7..17) ----
    # Preprocessing station on west (x=19..26)
    for x in range(21, 25):
        b.block(x, 3, 9, 'oak_planks')
    common.bench(b, [(21, 10), (22, 10)], 'x', wood='oak')
    common.chest(b, 20, 7, 'south')   # medicine chest
    common.chest(b, 21, 7, 'south')   # tool chest
    b.block(23, 3, 7, 'water_cauldron', {'level': '3'})
    barrel(b, 24, 3, 7, 'up')
    common.wall_sign(b, 22, 5, 7, 'south', ['1A 预处理工位', '三部位去势留茎生', '喂预防药 + 橙汁点滴', ''])

    # Low brick-and-oak curb (z=10) + 4x brood_restraint (occupied=True, facing south)
    for x in range(29, 44):
        b.block(x, 3, 10, 'oak_slab', {'type': 'bottom', 'waterlogged': 'false'})
    for bx in (30, 34, 38, 42):
        common.place_brood_restraint(b, bx, 11, 'south', y=3, occupied=True)
        barrel(b, bx, 3, 8, 'up')
        common.wall_sign(b, bx, 4, 7, 'south', ['固定产台', '纯茎生 · 橙汁吊命', '', ''])

    # Long eastbound conveyor running right in front of breeders (x=28..50, z=12)
    belt_b = [(x, 12) for x in range(28, 51)]
    common.conveyor_run(b, belt_b, 'east', y=3, running=True, stations=[(50, 12)])

    # East sorting bench, chest cluster & south reject chute lane (x=51..60)
    for z in (11, 12):
        b.block(52, 3, z, 'oak_planks')
        b.block(53, 3, z, 'oak_planks')
    common.wall_sign(b, 53, 4, 10, 'south', ['1C 初筛分选台', '健康赤油 -> C区', '不足/旧亲 -> F压榨', ''])
    for z in (8, 9, 10, 12, 13):
        common.chest(b, 60, z, 'west')
    barrel(b, 59, 3, 8, 'up')
    # Reject chute branch ending cleanly inside Zone B (z=13..16 <= 16)
    common.conveyor_run(b, [(51, z) for z in range(13, 17)], 'south', y=3, running=True, stations=[(51, 16)])

    # ---- Zone C: Young Pre-sweetening Buffer (x=7..17, z=26..42) ----
    # 2x straw_nest (free-standing), 2x food_bowl, 2x waterer, soft carpet mats, bench
    b.block(10, 3, 30, 'mcyukkuri:straw_nest', {'facing': 'south', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.block(14, 3, 36, 'mcyukkuri:straw_nest', {'facing': 'north', 'north': 'false', 'east': 'false', 'south': 'false', 'west': 'false'})
    b.bowl(9, 34, grain=6)
    b.bowl(13, 39, grain=6)
    b.waterer(9, 36, water=6)
    b.waterer(15, 39, water=6)
    barrel(b, 8, 3, 41, 'up')
    b.block(16, 3, 41, 'hay_block', {'axis': 'y'})
    common.bench(b, [(8, 27), (9, 27)], 'x', wood='oak')
    common.wall_sign(b, 17, 5, 31, 'west', ['幼体上线闸口', '预甜达标入D区2A', '', ''])
    carpet(b, 9, 29, 15, 32, 'light_blue')
    carpet(b, 11, 35, 16, 38, 'yellow')

    # ---- Zone D: Manju Line (x=19..34, z=26..42) ----
    # Conveyor west->east along z=31 (x=20..33), looping south+west to 2D stasis_chiller at (30, 3, 35)
    d_east = [(x, 31) for x in range(20, 34)]
    common.conveyor_run(b, d_east, 'east', y=3, running=True, stations=[(21, 31), (26, 31), (33, 31)])
    common.conveyor_run(b, [(33, 32), (33, 33)], 'south', y=3, running=True)
    common.conveyor_run(b, [(32, 33), (31, 33), (30, 33)], 'west', y=3, running=True)
    common.conveyor_run(b, [(30, 34)], 'south', y=3, running=True)

    # 2A 去饰清洗位 (x=21, z=31)
    b.block(21, 3, 32, 'water_cauldron', {'level': '3'})
    barrel(b, 20, 3, 32, 'up')
    common.chest(b, 20, 29, 'south')
    common.wall_sign(b, 21, 4, 29, 'south', ['2A 去饰清洗位', '摘饰+温水去污', '不安预热 45-55', ''])

    # 2B 全剃无毛位 (x=26, z=31) — table on north side (z=30) so south camera sees child cleanly
    b.block(25, 3, 30, 'oak_planks')
    b.block(26, 3, 30, 'oak_planks')
    common.chest(b, 27, 30, 'south')  # shears & cloth chest
    common.wall_sign(b, 26, 3, 29, 'north', ['2B 全剃无毛位', '剪刀剃净成无毛态', '不安落入 60-72', ''])

    # 2C 精细控甜工位 (x=33, z=31) + campfire_station at (32, 30) + shutter_window on x=35
    common.campfire_station(b, 32, 30, wood=TRIM_WOOD, floor_y=FLOOR_Y, open_damper=True)
    common.wall_sign(b, 33, 4, 28, 'south', ['2C 精细控甜工位', '开窗威慑+底温微炙', '72-92 禁防非油症药', ''])
    common.wall_sign(b, 34, 5, 30, 'west', ['威慑玻璃窗', '拉开挡板目击压榨', '', ''])
    # Overpressure non-yukkuri reject chute from 2C north of shutter_window toward x=35, z=30
    common.conveyor_run(b, [(34, 30)], 'east', y=3, running=True)

    # 2D 假死定型台 (stasis_chiller at 30, 3, 35, open to triptych_cam) + blue ice niche + output chests
    common.place_stasis_chiller(b, 30, 35, 'north', y=3, active=True)
    b.block(29, 3, 35, 'blue_ice')
    b.block(29, 3, 36, 'blue_ice')
    common.chest(b, 30, 36, 'north')   # small_yukkuri_manju output
    common.chest(b, 31, 36, 'north')   # large_yukkuri_manju output
    common.wall_sign(b, 28, 4, 35, 'east', ['2D 假死定型台', '蓝冰冷雾 6-8秒定型', '小/大馒头入成品箱', ''])

    # ---- Zone F: Pressing Line (x=36..49, z=26..42) ----
    # Intake reject spur cleanly inside Zone F (z=27..30) + extra-long 6-block westbound intake conveyor (x=44..49, z=31)
    common.conveyor_run(b, [(48, z) for z in range(27, 31)], 'south', y=3, running=True)
    common.conveyor_run(b, [(x, 31) for x in range(44, 50)], 'west', y=3, running=True)

    # 2x2 press_vat (stage=1) at x=42..43, z=31..32
    common.place_press_vat(b, 42, 31, y=3, stage=1)

    # Adjacent orange-juice barrels (north & far-west, keeping x=36..41 z=31..33 sightline clear!)
    barrel(b, 42, 3, 29, 'up')
    barrel(b, 43, 3, 29, 'up')
    barrel(b, 39, 3, 29, 'up')

    # 2x composters + bone-meal chests on vat's south discharge side
    b.block(42, 3, 34, 'composter', {'level': '6'})
    b.block(43, 3, 34, 'composter', {'level': '8'})
    common.chest(b, 41, 34, 'north')
    common.chest(b, 44, 34, 'north')
    common.wall_sign(b, 42, 4, 28, 'south', ['压榨线 · 2×2压榨槽', '1档橙汁吊命制裁', '2档粉碎入堆肥出骨粉', ''])

    # ---- Zone E: Adult Sorting Buffer Pen (x=51..60, z=26..42) ----
    # North pen fence at z=30 (x=51..60) leaving z=26..29 as exterior service strip for waste barrels
    for x in range(51, 61):
        b.block(x, 3, 30, 'oak_fence')
    b.block(56, 3, 30, 'oak_fence_gate', gate_props('south', 'false'), over=True)
    b.block(57, 3, 30, 'oak_fence_gate', gate_props('south', 'false'), over=True)

    # Exterior waste barrels outside the pen fence (z=29) for discarded accessories
    barrel(b, 53, 3, 29, 'up')
    barrel(b, 54, 3, 29, 'up')
    common.wall_sign(b, 52, 4, 28, 'south', ['栏外废料桶', '当众弃置真饰物', '触发欺凌与推伴挡灾', ''])
    common.wall_sign(b, 51, 5, 31, 'east', ['西墙常开单层玻璃', '直视F区压榨槽与长带', '', ''])

    # Pen care items tucked in SE corner so west glass (x=50) stays wide open for adult staging
    b.bowl(58, 39, grain=6)
    b.waterer(59, 39, water=6)
    b.block(59, 3, 40, 'hay_block', {'axis': 'y'})

    # ---- Hanging Industrial Lanterns (chain down from y=9 ceiling / truss level) ----
    lantern_spots = [
        (10, 12), (15, 14), (13, 21),                  # Zone A
        (23, 12), (32, 14), (40, 14), (48, 14), (56, 14),  # Zone B
        (22, 22), (30, 22), (38, 22), (46, 22), (54, 22),  # Central Operating Floor
        (10, 29), (14, 34), (12, 39),                  # Zone C
        (22, 30), (27, 35), (32, 35),                  # Zone D
        (40, 30), (46, 34), (42, 39),                  # Zone F
        (54, 34), (58, 37), (55, 27),                  # Zone E
    ]
    for lx, lz in lantern_spots:
        common.hang_lantern(b, lx, lz, y=7, ceiling_y=9)


def build_plant():
    b = common.StudyBuilding('study_b_brick_hall', SIZE, floor=WALK_Y)
    build_foundation_and_grounds(b)
    build_outer_walls(b)
    build_forecourt_and_yard(b)
    build_interior_partitions(b)
    build_trusses_and_roof(b)
    furnish_zones(b)
    common.connect_all(b)
    common.light_up(b)
    return b


def study():
    b = build_plant()
    return {
        'id': 'study_b',
        'title': '方案 B · 红砖工业大厂',
        'subtitle': '64×18×48 早中期红砖木桁架工业大厂 · 中央高窗采光通厅 + 23格生殖长带 + 6格压榨逆爬带',
        'summary_zh': (
            '以昭和漫画经典红砖食品工厂为蓝本，全厂采用红砖/泥砖混砌、深板岩砖台基、深色橡木重型桁架与'
            '跨中抬升式天窗高侧窗屋面（檐口 y=9、天窗脊 y=16）。北侧 z=0 设鹅卵石装卸前庭与双扇马车大门、'
            '砖拱门廊直通西北区 A（含 7×8 检疫空地与工头柜台）；中间贯穿 6 格宽中央操作大厅，零遮挡平视'
            '北侧区 B 4 座固定产台与 23 格东行带，以及南侧左中右 D|F|E 三联剧场（D 区四工位带+营火+可开关'
            '威慑窗、F 区 6 格逆爬长带+2×2 压榨槽+堆肥桶、E 区宽敞成油栏+栏外废料桶）。'
        ),
        'pros_zh': [
            '尺度充裕（64×18×48），中央 6 格宽操作大厅可同时平视生殖线、馒头线、压榨线与成油栏，无柱遮挡。',
            '生殖线 23 格东行带与压榨线 6 格逆爬长带极具工业流水线张力，演出点②③⑥⑦充分展开。',
            '区 C 幼体缓冲栏被实心红砖木隔墙彻底静音隔离，并带独立西侧领养门与围栏草坪。',
            '纯早期工业材质（红砖/泥砖/深板岩砖/深色橡木），完全符合时代氛围与零白色混凝土约束。',
        ],
        'cons_zh': [
            '占地 64×48 较宽大，村外选址需要较平坦的村边地块整平。',
            '区 B 到区 F 跨过中央大厅的淘汰流需靠两端闸口配合地面导轨提示，以保持中央大厅步行零障碍。',
        ],
        'building': b,
        'cut_y': 7,
        'plan_cut_y': 5,
        'zones': {
            'A': (7, 7, 18, 24),
            'B': (19, 7, 60, 17),
            'C': (7, 26, 17, 42),
            'D': (19, 26, 34, 42),
            'F': (36, 26, 49, 42),
            'E': (51, 26, 60, 42),
        },
        'plan_labels': [
            (12.5, 2.8, '北面装卸前庭·双车门'),
            (13.5, 13.5, '区A 接待与检疫 (7×8干地)'),
            (9.0, 12.0, '工头柜台'),
            (38.0, 21.5, '中央大操作大厅 (6格宽直视全线)'),
            (22.5, 11.5, '区B-1A 预处理'),
            (36.5, 10.0, '4×固定产台 (朝南)'),
            (39.0, 14.2, '生殖线 23格东行带'),
            (55.5, 12.0, '初筛台·分流'),
            (12.0, 34.0, '区C 幼体预甜缓冲栏'),
            (2.8, 35.0, '领养草坪侧院'),
            (21.0, 28.0, '2A 去饰洗'),
            (26.0, 28.0, '2B 全剃'),
            (32.5, 27.5, '2C 控甜·营火'),
            (29.5, 39.2, '2D 假死台·蓝冰 (出成品)'),
            (46.5, 28.0, '区F 6格逆爬压榨带'),
            (42.5, 34.5, '2×2 压榨槽'),
            (42.5, 38.5, '堆肥桶·橙汁桶'),
            (56.5, 35.5, '区E 成油分选缓冲栏'),
            (54.5, 28.0, '栏外废料桶'),
        ],
        'conveyor_arrows': [
            {'from': (28.5, 12.5), 'to': (50.5, 12.5), 'kind': 'conveyor', 'label': '生殖线东行带'},
            {'from': (51.5, 16.0), 'to': (48.5, 27.5), 'kind': 'reject', 'label': '淘汰回流压榨线'},
            {'from': (17.5, 31.5), 'to': (20.5, 31.5), 'kind': 'transfer', 'label': '幼体上线闸口'},
            {'from': (20.5, 31.5), 'to': (33.5, 31.5), 'kind': 'conveyor', 'label': '馒头线 2A→2B→2C'},
            {'from': (33.5, 31.5), 'to': (30.5, 35.5), 'kind': 'conveyor', 'label': '2C→2D 假死定型'},
            {'from': (33.5, 30.5), 'to': (41.5, 30.8), 'kind': 'reject', 'label': '2C过压非油症淘汰'},
            {'from': (50.5, 31.5), 'to': (43.8, 31.5), 'kind': 'conveyor', 'label': '压榨线 6格逆爬长带'},
        ],
        'sightlines': [
            {'from': (36.5, 21.5), 'to': (36.5, 11.5), 'through': 'z=18 单层玻璃', 'kind': 'walkway', 'label': '平视生殖线'},
            {'from': (26.5, 21.5), 'to': (26.5, 30.5), 'through': 'z=25 单层玻璃', 'kind': 'walkway', 'label': '平视馒头线'},
            {'from': (41.5, 21.0), 'to': (41.5, 29.0), 'through': 'z=25 单层玻璃', 'kind': 'walkway', 'label': '平视压榨槽'},
            {'from': (33.5, 31.5), 'to': (41.5, 31.5), 'through': 'x=35 可开合威慑玻璃窗', 'kind': 'shutter', 'label': '2C目击威慑'},
            {'from': (52.5, 38.0), 'to': (44.5, 34.0), 'through': 'x=50 常开单层玻璃', 'kind': 'permanent', 'label': 'E/F双向目击'},
            {'from': (15.5, 21.5), 'to': (15.5, 27.5), 'through': 'z=25 观察窗', 'kind': 'window', 'label': '检疫望C栏'},
        ],
        'repro_cam': {
            'focus': (38.0, 0.0, 11.5),
            'az': 2.82,
            'el': 0.50,
            'span': 11.5,
            'center_y': 4.0,
            'crop': (22, 2, 6, 56, 6, 16),
        },
        'triptych_cam': {
            'focus': (40.0, 0.0, 32.5),
            'az': 2.95,
            'el': 0.56,
            'span': 16.5,
            'center_y': 4.2,
            'crop': (19, 2, 25, 60, 6, 40),
        },
        'staged_bodies': {
            'repro': [
                {'model': 'reimu', 'scale': 1.0, 'pos': (30.5, 3.625, 11.45), 'yaw': 0.0, 'action': 'idle', 'expression': 'cry', 'role': 'breeder_1'},
                {'model': 'marisa', 'scale': 1.0, 'pos': (34.5, 3.625, 11.45), 'yaw': 0.0, 'action': 'idle', 'expression': 'blank_frown', 'role': 'breeder_2'},
                {'model': 'alice', 'scale': 1.0, 'pos': (38.5, 3.625, 11.45), 'yaw': 0.0, 'action': 'idle', 'expression': 'cry', 'role': 'breeder_3'},
                {'model': 'reimu_wasa', 'scale': 1.0, 'pos': (42.5, 3.625, 11.45), 'yaw': 0.0, 'action': 'idle', 'expression': 'neutral', 'role': 'breeder_4'},
                {'model': 'reimu', 'scale': 0.36, 'pos': (35.5, 3.375, 12.5), 'yaw': 270.0, 'action': 'idle', 'expression': 'cry', 'role': 'baby_on_belt_1'},
                {'model': 'marisa', 'scale': 0.36, 'pos': (44.5, 3.375, 12.5), 'yaw': 270.0, 'action': 'idle', 'expression': 'cry', 'role': 'baby_on_belt_2'},
            ],
            'triptych': [
                {'model': 'reimu_sparse', 'scale': 0.50, 'pos': (26.5, 3.375, 31.5), 'yaw': 270.0, 'action': 'idle', 'expression': 'cry', 'role': 'child_2b_shaved'},
                {'model': 'reimu_sparse', 'scale': 0.56, 'pos': (33.5, 3.375, 31.5), 'yaw': 270.0, 'action': 'idle', 'expression': 'cry', 'role': 'child_2c_sweetening'},
                {'model': 'reimu', 'scale': 0.55, 'pos': (30.5, 3.42, 35.45), 'yaw': 0.0, 'action': 'idle', 'expression': 'cold', 'role': 'child_2d_chiller'},
                {'model': 'marisa', 'scale': 1.0, 'pos': (48.2, 3.375, 31.5), 'yaw': 270.0, 'action': 'hop', 'expression': 'cry', 'role': 'press_struggle_1'},
                {'model': 'reimu', 'scale': 1.0, 'pos': (45.5, 3.375, 31.5), 'yaw': 270.0, 'action': 'hop', 'expression': 'cry', 'role': 'press_struggle_2'},
                {'model': 'reimu_deibu', 'scale': 1.1, 'pos': (43.0, 3.1875, 32.0), 'yaw': 180.0, 'action': 'idle', 'expression': 'cry', 'role': 'vat_victim'},
                {'model': 'marisa', 'scale': 1.0, 'pos': (51.5, 3.0, 32.0), 'yaw': 90.0, 'action': 'puff', 'expression': 'neutral', 'role': 'zone_e_bully_hatted'},
                {'model': 'reimu_sparse', 'scale': 0.95, 'pos': (51.8, 3.0, 34.5), 'yaw': 90.0, 'action': 'idle', 'expression': 'cry', 'role': 'zone_e_hatless_mourner'},
                {'model': 'alice', 'scale': 1.0, 'pos': (52.8, 3.0, 33.2), 'yaw': 90.0, 'action': 'idle', 'expression': 'neutral', 'role': 'zone_e_onlooker'},
            ],
        },
    }


if __name__ == '__main__':
    common.verify_study(study())
