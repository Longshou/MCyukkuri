"""Style Study C: 村缘连体院落 (Multi-Wing Village Courtyard Compound).

Breaks the processing plant into 3 human-scale village buildings (North Wing A+B,
West-South Wing C+D, East-South Linked Pavilion F+E) arranged around a central
paved working courtyard with wide overhanging timber eaves.
"""
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
HUMAN_WORLD = HERE.parent
ROOT = HUMAN_WORLD.parents[2]
sys.path.insert(0, str(HUMAN_WORLD))
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(ROOT / 'scripts'))

from build import stairs, slab, light_up, barrel, carpet, name_at
from palette import PALETTES, pick, leaves
import common

SIZE = [64, 15, 50]
FLOOR_Y = 2
WALK_Y = 3
P = PALETTES['plains']


def _gable_roof(b, x0, x1, z0, z1, eave_y=7, along='x', overhang_x=(0, 0), overhang_z=(0, 0),
                steep=False, roof_mat='spruce', trim_mat='cobblestone', gable_mat='white_terracotta'):
    """Build a pitched village gable roof with cobblestone eaves/ridge/verge trim and terracotta gables."""
    ox0, ox1 = overhang_x
    oz0, oz1 = overhang_z
    u0, u1 = (x0, x1) if along == 'x' else (z0, z1)
    v0, v1 = (z0, z1) if along == 'x' else (x0, x1)
    ou0, ou1 = (ox0, ox1) if along == 'x' else (oz0, oz1)
    near, far = ('south', 'north') if along == 'x' else ('east', 'west')
    dmax = (v1 - v0) // 2

    def at(u, v):
        return (u, v) if along == 'x' else (v, u)

    for v in range(v0, v1 + 1):
        d = min(v - v0, v1 - v)
        h = eave_y + (d if steep else d // 2)
        face = near if v - v0 <= v1 - v else far
        for u in range(u0 - ou0, u1 + ou1 + 1):
            x, z = at(u, v)
            is_edge = d in (0, dmax) or u in (u0 - ou0, u1 + ou1)
            is_stair = steep or (d % 2 == 1)
            mat = trim_mat if is_edge else roof_mat
            if steep and d == dmax and (v1 - v0) % 2 == 0:
                slab(b, x, h, z, mat)
            elif is_stair:
                stairs(b, x, h, z, mat, face)
            else:
                slab(b, x, h, z, mat)
        # Fill solid gable end walls up to roof height
        for u in (u0, u1):
            x, z = at(u, v)
            for yy in range(eave_y, h):
                b.block(x, yy, z, gable_mat)


def _wall_col(b, x, z, y0=3, y1=6, post=False, window=False, sill='cobblestone',
              wall='white_terracotta', post_mat='spruce_log', pane=True):
    """Build one vertical column of a village timber-and-plaster wall."""
    if post:
        b.box((x, y0, z), (x, y1, z), post_mat, {'axis': 'y'})
        return
    b.block(x, y0, z, sill)
    if window:
        b.box((x, y0 + 1, z), (x, y0 + 2, z), 'glass_pane' if pane else 'glass',
              dict(common.PANE) if pane else None)
        if y1 > y0 + 2:
            b.box((x, y0 + 3, z), (x, y1, z), wall)
    else:
        b.box((x, y0 + 1, z), (x, y1, z), wall)


def _tree(b, x, z, trunk_h=4):
    """Small rural village oak tree outside sightlines."""
    b.box((x, WALK_Y, z), (x, WALK_Y + trunk_h - 1, z), 'oak_log', {'axis': 'y'})
    top = WALK_Y + trunk_h
    for dy, rad in ((-1, 2), (0, 2), (1, 1)):
        for dx in range(-rad, rad + 1):
            for dz in range(-rad, rad + 1):
                if abs(dx) == rad and abs(dz) == rad and dy >= 0:
                    continue
                tx, ty, tz = x + dx, top + dy, z + dz
                if name_at(b, tx, ty, tz) == 'minecraft:air':
                    b.block(tx, ty, tz, 'oak_leaves', leaves('oak_leaves'))


def _crate(b, x, z, y=WALK_Y, kind='oak_planks'):
    b.block(x, y, z, kind)
    b.block(x, y + 1, z, 'spruce_trapdoor', {
        'facing': 'north', 'half': 'bottom', 'open': 'false', 'powered': 'false', 'waterlogged': 'false',
    })


def build_compound():
    b = common.StudyBuilding('study_c_courtyard', SIZE, palette=P, floor=WALK_Y)

    # 1. Foundation & ground plane (y=0..2)
    b.box((0, 0, 0), (SIZE[0] - 1, 0, SIZE[2] - 1), 'cobblestone')
    for x in range(SIZE[0]):
        for z in range(SIZE[2]):
            b.block(x, 1, z, P.plinth_at(x, z))
            if z <= 2:
                b.block(x, FLOOR_Y, z, P.lane_at(x, z))
            else:
                b.block(x, FLOOR_Y, z, 'grass_block', {'snowy': 'false'})

    # Courtyard paved flagstone floor (central spine + side aprons)
    courtyard_mix = (('stone_bricks', 45), ('andesite', 30), ('cobblestone', 15), ('smooth_stone', 10))
    for x in range(2, 61):
        for z in range(16, 28):
            b.block(x, FLOOR_Y, z, pick(courtyard_mix, x, z, 19))

    # Wing floors (y=2)
    # Zone A: west open cart bay stone, east foreman office oak planks
    for x in range(2, 13):
        for z in range(4, 16):
            b.block(x, FLOOR_Y, z, pick((('cobblestone', 40), ('andesite', 40), ('stone_bricks', 20)), x, z, 5))
    b.box((13, FLOOR_Y, 4), (19, FLOOR_Y, 15), 'oak_planks')
    # Road-entry stone ramps at z=3 into Zone A
    for x in range(4, 10):
        b.block(x, FLOOR_Y, 3, 'cobblestone')
    for x in range(14, 18):
        b.block(x, FLOOR_Y, 3, 'stone_bricks')

    # Zone B: smooth washable work floor + timber inspection strip
    for x in range(21, 60):
        for z in range(5, 16):
            b.block(x, FLOOR_Y, z, 'oak_planks' if z >= 13 else ('smooth_stone' if (x + z) % 2 == 0 else 'andesite'))

    # Zone C: cozy nursery oak cottage + grassy courtyard garden (garden stays grass_block)
    b.box((3, FLOOR_Y, 28), (14, FLOOR_Y, 35), 'oak_planks')
    # Stepping path out of Zone C south & west meadow gates
    for z in range(45, 50):
        for x in (8, 9):
            b.block(x, FLOOR_Y, z, P.lane_at(x, z))
    for x in (0, 1, 2):
        b.block(x, FLOOR_Y, 40, P.lane_at(x, 40))

    # Zone D: manju workshop clean stone floor
    for x in range(16, 34):
        for z in range(28, 45):
            b.block(x, FLOOR_Y, z, 'smooth_stone' if (x + z) % 2 == 0 else 'andesite')

    # Zone F: pressing shed wet-work stone floor
    for x in range(35, 47):
        for z in range(28, 45):
            b.block(x, FLOOR_Y, z, pick((('cobblestone', 40), ('stone_bricks', 40), ('andesite', 20)), x, z, 23))

    # Zone E: adult sorting pen coarse dirt / stone mix (waste barrels moved to courtyard walkway z=26)
    for x in range(48, 60):
        for z in range(28, 44):
            b.block(x, FLOOR_Y, z, pick((('coarse_dirt', 55), ('cobblestone', 25), ('andesite', 20)), x, z, 31))

    # ------------------------------------------------------------------
    # 2. Building 1: North Wing (Zone A + Zone B)
    # ------------------------------------------------------------------
    # Zone A west cart pavilion (x=2..12, z=4..16): open timber posts + low stone curbs
    for x in (2, 7, 12):
        for z in (4, 10, 16):
            b.box((x, 3, z), (x, 7, z), 'spruce_log', {'axis': 'y'})
    for x in range(2, 13):
        b.block(x, 7, 4, 'spruce_log', {'axis': 'x'})
        b.block(x, 7, 16, 'spruce_log', {'axis': 'x'})
    for z in range(4, 17):
        b.block(2, 7, z, 'spruce_log', {'axis': 'z'})
    for z in (5, 6, 7, 13, 14, 15):
        b.block(2, 3, z, 'cobblestone')
        b.block(2, 4, z, 'spruce_fence')

    # Zone A east foreman reception & quarantine office (x=12..20, z=4..16)
    for x in range(13, 20):
        if x in (15, 16):
            # Street entrance arch
            b.box((x, 5, 4), (x, 7, 4), 'stripped_spruce_log', {'axis': 'x'})
            b.box((x, 5, 16), (x, 7, 16), 'stripped_spruce_log', {'axis': 'x'})
        else:
            win = x in (13, 14, 18, 19)
            _wall_col(b, x, 4, post=(x == 17), window=win, sill='cobblestone', wall='white_terracotta')
            _wall_col(b, x, 16, post=(x == 17), window=win, sill='cobblestone', wall='white_terracotta')
            b.block(x, 7, 4, 'spruce_log', {'axis': 'x'})
            b.block(x, 7, 16, 'spruce_log', {'axis': 'x'})
    # West wall of Zone A office (x=12) has wide open archway into cart bay (z=7..9)
    for z in range(5, 16):
        if z in (7, 8, 9):
            b.box((12, 6, z), (12, 7, z), 'stripped_spruce_log', {'axis': 'z'})
        else:
            _wall_col(b, 12, z, post=(z == 10), window=(z in (12, 13)), wall='oak_planks')
            b.block(12, 7, z, 'spruce_log', {'axis': 'z'})

    # Shared wall between Zone A & Zone B (x=20, z=4..16) with double door at z=11..12
    for z in range(4, 17):
        if z in (11, 12):
            b.box((20, 5, z), (20, 7, z), 'stripped_spruce_log', {'axis': 'z'})
        else:
            _wall_col(b, 20, z, post=(z in (4, 10, 16)), wall='white_terracotta')
            b.block(20, 7, z, 'spruce_log', {'axis': 'z'})

    # Zone B walls (x=21..60, z=4..16)
    posts_b = {21, 26, 31, 37, 43, 49, 55, 60}
    win_b_n = {23, 24, 28, 29, 34, 35, 40, 41, 46, 47, 52, 53, 57, 58}
    for x in range(21, 61):
        _wall_col(b, x, 4, post=(x in posts_b), window=(x in win_b_n), wall='white_terracotta')
        b.block(x, 7, 4, 'spruce_log', {'axis': 'x'})
    for z in range(5, 16):
        _wall_col(b, 60, z, post=(z == 10), window=(z in (7, 8, 12, 13)), wall='white_terracotta')
        b.block(60, 7, z, 'spruce_log', {'axis': 'z'})

    # Zone B south courtyard sightline wall (z=16): low timber rail y=3 + single-layer clear glass y=4..6!
    for x in range(21, 61):
        if x in posts_b:
            b.box((x, 3, 16), (x, 7, 16), 'spruce_log', {'axis': 'y'})
        elif x in (23, 24):
            b.box((x, 5, 16), (x, 7, 16), 'stripped_spruce_log', {'axis': 'x'})
        elif 27 <= x <= 54:
            b.block(x, 3, 16, 'stripped_spruce_log', {'axis': 'x'})
            b.box((x, 4, 16), (x, 6, 16), 'glass')
            b.block(x, 7, 16, 'spruce_log', {'axis': 'x'})
        else:
            _wall_col(b, x, 16, post=False, window=False, wall='white_terracotta')
            b.block(x, 7, 16, 'spruce_log', {'axis': 'x'})

    # North Wing Roofs (Zone A N-S front gable y=7..11, Zone B E-W barn gable y=7..13)
    _gable_roof(b, 2, 19, 4, 16, eave_y=7, along='z', overhang_x=(1, 0), overhang_z=(1, 1),
                steep=False, roof_mat='spruce', trim_mat='cobblestone', gable_mat='white_terracotta')
    _gable_roof(b, 20, 60, 4, 16, eave_y=7, along='x', overhang_x=(0, 1), overhang_z=(1, 1),
                steep=True, roof_mat='spruce', trim_mat='cobblestone', gable_mat='white_terracotta')
    # Skylight breaks on Zone B roof slopes to keep roof textured
    for x in (29, 30, 41, 42, 52, 53):
        b.block(x, 10, 7, 'glass', over=True)
        b.block(x, 10, 13, 'glass', over=True)

    # North Wing courtyard sheltered eave (z=17..18, y=6)
    for x in range(3, 60):
        for z in (17, 18):
            if name_at(b, x, 6, z) == 'minecraft:air':
                slab(b, x, 6, z, 'spruce', 'top' if z == 17 else 'bottom')
    for x in (12, 21, 31, 43, 55):
        b.box((x, 3, 18), (x, 5, 18), 'spruce_fence')

    # Zone A porch canopy over main road door (x=13..18, z=2..3)
    for x in range(13, 19):
        slab(b, x, 6, 3, 'spruce', 'top')
        slab(b, x, 6, 2, 'spruce', 'bottom')
    for x in (13, 18):
        b.box((x, 3, 2), (x, 5, 2), 'spruce_fence')

    # ------------------------------------------------------------------
    # 3. Building 2: West-South Wing (Zone C + Zone D)
    # ------------------------------------------------------------------
    # Zone C cottage (x=2..15, z=27..36)
    for x in range(2, 15):
        if x == 6:
            b.box((x, 5, 27), (x, 7, 27), 'stripped_spruce_log', {'axis': 'x'})
        else:
            _wall_col(b, x, 27, post=(x in (2, 8, 12)), window=(x in (4, 10, 11)), wall='oak_planks')
            b.block(x, 7, 27, 'spruce_log', {'axis': 'x'})
        if x in (7, 8):
            b.box((x, 5, 36), (x, 7, 36), 'stripped_spruce_log', {'axis': 'x'})
        else:
            _wall_col(b, x, 36, post=(x in (2, 5, 10, 14)), window=(x in (3, 4, 12, 13)), wall='oak_planks')
            b.block(x, 7, 36, 'spruce_log', {'axis': 'x'})
    for z in range(28, 36):
        _wall_col(b, 2, z, post=(z == 32), window=(z in (29, 30, 33, 34)), wall='oak_planks')
        b.block(2, 7, z, 'spruce_log', {'axis': 'z'})

    # Solid acoustic wall separating Zone C from Zone D/F (x=15, z=27..45), with gated entry at z=31
    for z in range(27, 46):
        if z <= 36:
            if z == 31:
                b.box((15, 5, z), (15, 7, z), 'stripped_spruce_log', {'axis': 'z'})
            else:
                _wall_col(b, 15, z, post=(z in (27, 30, 32, 36)), wall='white_terracotta')
                b.block(15, 7, z, 'spruce_log', {'axis': 'z'})
        else:
            b.block(15, 3, z, 'cobblestone')
            b.box((15, 4, z), (15, 5, z), 'oak_planks')

    # Zone C south grassy courtyard garden fence (x=2..14, z=37..45)
    for z in range(37, 46):
        if z == 40:
            # West meadow gate
            b.block(2, 5, z, 'stripped_spruce_log', {'axis': 'z'})
        else:
            b.block(2, 3, z, 'cobblestone')
            b.block(2, 4, z, 'spruce_fence')
    for x in range(2, 15):
        if x in (8, 9):
            b.box((x, 5, 45), (x, 6, 45), 'stripped_spruce_log', {'axis': 'x'})
        else:
            b.block(x, 3, 45, 'cobblestone')
            b.block(x, 4, 45, 'spruce_fence')
    for x, z in ((2, 45), (7, 45), (10, 45), (15, 45), (2, 39), (2, 41)):
        b.box((x, 3, z), (x, 5, z), 'spruce_log', {'axis': 'y'})

    # Zone C cottage gable roof (y=7..11) + garden pergola edge (z=37)
    _gable_roof(b, 2, 14, 27, 36, eave_y=7, along='x', overhang_x=(1, 0), overhang_z=(1, 1),
                steep=True, roof_mat='spruce', trim_mat='cobblestone', gable_mat='oak_planks')

    # Zone D Manju Workshop (x=16..34, z=27..45)
    posts_d = {16, 21, 27, 34}
    for x in range(16, 35):
        # North courtyard frontage (z=27): open timber-framed archway + single-layer clear glass!
        if x in posts_d:
            b.box((x, 3, 27), (x, 7, 27), 'spruce_log', {'axis': 'y'})
        elif x in (18, 19):
            b.box((x, 5, 27), (x, 7, 27), 'stripped_spruce_log', {'axis': 'x'})
        elif 22 <= x <= 33 and x != 27:
            b.block(x, 3, 27, 'stripped_spruce_log', {'axis': 'x'})
            b.box((x, 4, 27), (x, 6, 27), 'glass')
            b.block(x, 7, 27, 'spruce_log', {'axis': 'x'})
        else:
            b.box((x, 3, 27), (x, 6, 27), 'glass')
            b.block(x, 7, 27, 'spruce_log', {'axis': 'x'})
        # South exterior wall (z=45)
        _wall_col(b, x, 45, post=(x in (16, 22, 28, 34)),
                  window=(x in (18, 19, 20, 24, 25, 26, 30, 31, 32)), wall='white_terracotta')
        b.block(x, 7, 45, 'spruce_log', {'axis': 'x'})

    # Shared D <-> F east wall (x=34, z=28..44) with shuttered glass at z=34..36 and reject hatch at z=31
    for z in range(28, 45):
        if z in (34, 35, 36):
            b.block(34, 3, z, 'glass')
            b.box((34, 4, z), (34, 6, z), 'glass')
            b.block(34, 7, z, 'spruce_log', {'axis': 'z'})
        elif z == 31:
            # Non-yukkuri reject pass-through port into Zone F
            b.block(34, 3, z, 'spruce_trapdoor', {
                'facing': 'east', 'half': 'bottom', 'open': 'true', 'powered': 'false', 'waterlogged': 'false',
            })
            b.box((34, 4, z), (34, 6, z), 'white_terracotta')
            b.block(34, 7, z, 'spruce_log', {'axis': 'z'})
        else:
            _wall_col(b, 34, z, post=(z in (33, 37, 41)), wall='white_terracotta')
            b.block(34, 7, z, 'spruce_log', {'axis': 'z'})

    # Zone D workshop roof (E-W ridge, y=8..12, flush at x=16 & x=34)
    _gable_roof(b, 16, 34, 27, 45, eave_y=8, along='x', overhang_x=(0, 0), overhang_z=(1, 1),
                steep=False, roof_mat='spruce', trim_mat='cobblestone', gable_mat='white_terracotta')

    # ------------------------------------------------------------------
    # 4. Building 3: East-South Linked Pavilion (Zone F + Zone E)
    # ------------------------------------------------------------------
    # Zone F north courtyard frontage (z=27, x=35..47): wide open archway + glass
    for x in range(35, 48):
        if x in (35, 41, 47):
            b.box((x, 3, 27), (x, 7, 27), 'spruce_log', {'axis': 'y'})
        elif 37 <= x <= 39:
            # Open worker archway from central courtyard
            b.box((x, 6, 27), (x, 7, 27), 'stripped_spruce_log', {'axis': 'x'})
        else:
            b.block(x, 3, 27, 'cobblestone')
            b.box((x, 4, 27), (x, 6, 27), 'glass')
            b.block(x, 7, 27, 'spruce_log', {'axis': 'x'})

    # Zone F south exterior wall (z=45, x=35..47)
    for x in range(35, 48):
        if x == 41:
            b.box((x, 5, 45), (x, 7, 45), 'stripped_spruce_log', {'axis': 'x'})
        else:
            _wall_col(b, x, 45, post=(x in (35, 40, 42, 47)),
                      window=(x in (37, 38, 44, 45)), wall='oak_planks')
            b.block(x, 7, 45, 'spruce_log', {'axis': 'x'})

    # Shared F <-> E permanent single-layer glass wall (x=47, z=28..44, y=3..6)
    for z in range(28, 45):
        if z in (33, 39):
            b.box((47, 3, z), (47, 7, z), 'spruce_log', {'axis': 'y'})
        elif z == 34:
            # Belt pass-through cell: conveyor at y=3, gate at y=4, glass above
            b.box((47, 5, z), (47, 6, z), 'glass')
            b.block(47, 7, z, 'spruce_log', {'axis': 'z'})
        else:
            b.box((47, 3, z), (47, 6, z), 'glass')
            b.block(47, 7, z, 'spruce_log', {'axis': 'z'})

    # Zone F N-S gable roof (y=7..13, distinctly perpendicular to Zone D)
    _gable_roof(b, 35, 47, 27, 45, eave_y=7, along='z', overhang_x=(0, 0), overhang_z=(1, 1),
                steep=True, roof_mat='spruce', trim_mat='cobblestone', gable_mat='white_terracotta')

    # Zone E Adult Pen Courtyard (x=48..60, z=27..45)
    # North frontage onto courtyard (z=27)
    for x in range(48, 61):
        if x in (48, 53, 56, 60):
            b.box((x, 3, 27), (x, 7, 27), 'spruce_log', {'axis': 'y'})
        elif x in (54, 55):
            b.box((x, 5, 27), (x, 7, 27), 'stripped_spruce_log', {'axis': 'x'})
        else:
            b.block(x, 3, 27, 'cobblestone')
            b.box((x, 4, 27), (x, 6, 27), 'glass')
            b.block(x, 7, 27, 'spruce_log', {'axis': 'x'})
    # East & South pen fence (x=60, z=28..44 and z=44, x=48..60)
    for z in range(28, 45):
        if z in (33, 39, 44):
            b.box((60, 3, z), (60, 7, z), 'spruce_log', {'axis': 'y'})
        else:
            b.block(60, 3, z, 'cobblestone')
            b.block(60, 4, z, 'spruce_fence')
    for x in range(48, 60):
        if x in (51, 56):
            b.box((x, 3, 44), (x, 7, 44), 'spruce_log', {'axis': 'y'})
        else:
            b.block(x, 3, 44, 'cobblestone')
            b.block(x, 4, 44, 'spruce_fence')

    # Zone E perimeter sheltered timber eaves (leaving center x=50..57, z=30..41 open daylight!)
    for x in range(48, 61):
        for z in range(27, 45):
            if 50 <= x <= 57 and 30 <= z <= 41:
                continue
            if name_at(b, x, 7, z) == 'minecraft:air':
                slab(b, x, 7, z, 'cobblestone' if x == 60 or z in (27, 44) else 'spruce', 'bottom')

    # South Wing courtyard sheltered eaves (z=25..26, y=6)
    for x in range(3, 60):
        for z in (25, 26):
            if name_at(b, x, 6, z) == 'minecraft:air':
                slab(b, x, 6, z, 'spruce', 'top' if z == 26 else 'bottom')
    for x in (4, 12, 21, 31, 41, 51, 59):
        b.box((x, 3, 25), (x, 5, 25), 'spruce_fence')

    # ------------------------------------------------------------------
    # 5. Landscaping, Courtyard Accents & Exterior Trees (before strict=True)
    # ------------------------------------------------------------------
    _tree(b, 62, 4, trunk_h=4)
    _tree(b, 1, 47, trunk_h=4)
    # Low courtyard planter box on west edge (x=10..12, z=21) well clear of B <-> D/F/E sightlines
    b.box((10, 3, 21), (12, 3, 21), 'oak_planks')
    b.block(10, 4, 21, 'potted_dandelion')
    b.block(11, 4, 21, 'oak_leaves', leaves('oak_leaves'))
    b.block(12, 4, 21, 'potted_poppy')
    # Village road flowers/bushes & timber stack
    for x in (4, 8, 24, 36, 48, 56):
        b.block(x, 3, 3, 'oak_leaves', leaves('oak_leaves'))
    for x, z in ((3, 47), (5, 48), (12, 47), (25, 47), (50, 47), (58, 47)):
        b.block(x, 3, z, 'dandelion' if (x + z) % 2 == 0 else 'poppy')
    for x, z in ((4, 39), (6, 42), (11, 41), (13, 39)):
        b.block(x, 3, z, 'short_grass')

    # ------------------------------------------------------------------
    # 6. Strict Furnishing, Doors, Machines, Signs & Props
    # ------------------------------------------------------------------
    b.strict = True

    # Doors & Gates
    common.door_pair(b, 15, 4, 'south', kind='waxed_copper')     # Zone A street main entrance
    common.door_pair(b, 15, 16, 'north', kind='waxed_copper')    # Zone A -> central courtyard
    common.door_pair(b, 20, 11, 'east', kind='waxed_copper')     # Zone A -> Zone B prep
    common.door_pair(b, 23, 16, 'north', kind='waxed_copper')    # Zone B -> central courtyard
    b.door(6, 3, 27, 'south', kind='waxed_copper')               # Courtyard -> Zone C cottage
    b.door(15, 3, 31, 'east', kind='waxed_copper')               # Zone C -> Zone D intake
    common.door_pair(b, 7, 36, 'south', kind='waxed_copper')     # Zone C cottage -> garden
    common.door_pair(b, 8, 45, 'south', kind='waxed_copper')     # Zone C garden -> south meadow
    b.block(2, 3, 40, 'spruce_fence_gate', {'facing': 'west', 'open': 'false', 'powered': 'false', 'in_wall': 'false'})
    common.door_pair(b, 18, 27, 'south', kind='waxed_copper')    # Courtyard -> Zone D
    b.door(41, 3, 45, 'north', kind='waxed_copper')              # Zone F rear service door
    common.door_pair(b, 54, 27, 'south', kind='waxed_copper')    # Courtyard -> Zone E pen
    b.block(47, 4, 34, 'spruce_fence_gate', {'facing': 'west', 'open': 'false', 'powered': 'false', 'in_wall': 'false'})

    # Zone A furnishings (cart, crates, foreman desk, quarantine boxes)
    # Parked wooden cart in west bay (x=4..7, z=7..9)
    b.box((5, 3, 7), (7, 3, 8), 'oak_planks')
    b.block(5, 4, 7, 'hay_block', {'axis': 'y'})
    barrel(b, 6, 4, 7, 'up')
    _crate(b, 7, 8, y=4)
    b.block(4, 3, 7, 'spruce_fence')
    b.block(4, 3, 8, 'spruce_fence')
    # Quarantine crates & barrels
    _crate(b, 3, 12)
    _crate(b, 4, 13)
    barrel(b, 3, 3, 14, 'up')
    barrel(b, 9, 3, 6, 'up')
    common.chest(b, 10, 6, 'south')
    # Foreman desk inside office (x=14..16, z=8..9)
    b.box((14, 3, 8), (16, 3, 8), 'oak_planks')
    b.block(15, 3, 8, 'lectern', {'facing': 'north', 'has_book': 'false', 'powered': 'false'}, over=True)
    common.bench(b, [(15, 9)], 'x', wood='spruce')
    barrel(b, 18, 3, 6, 'west')
    common.chest(b, 18, 7, 'west')
    _crate(b, 13, 13)
    common.wall_sign(b, 17, 4, 5, 'south', ['区A 接待检疫', '外勤捕收交接', '工头派活处', ''])

    # Zone B furnishings (west prep corner + 4x brood_restraint + eastbound conveyor + east sorting)
    b.box((23, 3, 6), (26, 3, 6), 'oak_planks')
    b.block(24, 3, 6, 'crafting_table', over=True)
    barrel(b, 27, 3, 6, 'up')
    barrel(b, 28, 3, 6, 'up')
    common.chest(b, 23, 8, 'east')
    common.bench(b, [(25, 8), (26, 8)], 'x', wood='spruce')
    common.wall_sign(b, 25, 4, 5, 'south', ['区B 预处理位', '去势·防非油症药', '头顶橙汁点滴', ''])

    for bx in (34, 38, 42, 46):
        common.place_brood_restraint(b, bx, 9, 'south', y=3, occupied=True)
        common.chest(b, bx, 6, 'south')
        barrel(b, bx + 1, 3, 6, 'up')

    common.conveyor_run(b, [(x, 10) for x in range(33, 53)], 'east', y=3, running=True, stations=[(52, 10)])
    # East sorting table & reject/carrier crates inside Zone B (z <= 14)
    b.box((54, 3, 10), (57, 3, 10), 'oak_planks')
    _crate(b, 52, 12)
    common.chest(b, 57, 9, 'west')
    barrel(b, 58, 3, 9, 'up')
    _crate(b, 58, 12)
    common.wall_sign(b, 55, 4, 5, 'south', ['初筛分选台', '健康赤油→区C', '淘汰品→区F槽', ''])

    # Zone C furnishings (2x straw_nest, food_bowl, waterer, hay, barrel, sign)
    b.block(5, 3, 30, 'mcyukkuri:straw_nest', {'facing': 'south'})
    b.block(8, 3, 30, 'mcyukkuri:straw_nest', {'facing': 'south'})
    b.bowl(6, 32, y=3, grain=4)
    b.waterer(9, 32, y=3, water=8)
    b.block(4, 3, 29, 'hay_block', {'axis': 'y'})
    barrel(b, 13, 3, 29, 'up')
    carpet(b, 5, 31, 9, 31, 'yellow')
    common.wall_sign(b, 12, 4, 28, 'south', ['区C 幼体预甜院', '离亲自然预甜', '可随时领走收养', ''])
    common.wall_sign(b, 10, 4, 44, 'north', ['区C 侧门放归', '领走／放归出口', '', ''])

    # Zone D furnishings (4-station conveyor, cauldron, shears bench, campfire_station, shutter_window, stasis_chiller, chests)
    common.conveyor_run(b, [(x, 32) for x in range(18, 32)], 'east', y=3, running=True, stations=[(20, 32), (25, 32)])
    common.conveyor_run(b, [(31, 33), (31, 34), (31, 36)], 'south', y=3, running=True, stations=[(31, 34)])

    # 2A Wash
    b.block(20, 3, 34, 'water_cauldron', {'level': '3'})
    barrel(b, 19, 3, 34, 'up')
    b.box((20, 3, 35), (20, 4, 35), 'spruce_log', {'axis': 'y'})
    common.wall_sign(b, 20, 4, 34, 'north', ['2A 去饰清洗', '温水去污', '不安 45-55', ''])

    # 2B Full-shave
    b.box((25, 3, 34), (26, 3, 34), 'oak_planks')
    common.chest(b, 26, 35, 'north')
    b.box((25, 3, 35), (25, 4, 35), 'spruce_log', {'axis': 'y'})
    common.wall_sign(b, 25, 4, 34, 'north', ['2B 全剃定形', '无毛馒头形态', '不安 60-72', ''])

    # 2C Fine-sweetening (campfire_station + east wall shutter_window looking into Zone F!)
    common.campfire_station(b, 31, 35, wood='spruce', floor_y=FLOOR_Y, open_damper=True)
    for sz in (34, 35, 36):
        common.shutter_window(b, 34, 4, sz, 'west', wood='spruce', open_shutter=True)
    common.wall_sign(b, 33, 4, 33, 'west', ['2C 精细控甜', '开窗威慑+底热', '稳控 72-92', ''])

    # 2D Stasis chiller + blue ice + output chests
    common.place_stasis_chiller(b, 31, 37, 'west', y=3, active=True)
    b.block(32, 3, 37, 'blue_ice')
    common.chest(b, 31, 39, 'west')
    common.chest(b, 31, 40, 'west')
    b.box((32, 3, 39), (32, 3, 40), 'oak_planks')
    barrel(b, 32, 3, 41, 'up')
    common.wall_sign(b, 33, 4, 38, 'west', ['2D 假死定型台', '小／大馒头入箱', '', ''])

    # Zone F furnishings (westbound conveyor, 2x2 press_vat stage=1, OJ barrels, 2x composters)
    common.conveyor_run(b, [(x, 34) for x in range(39, 52)], 'west', y=3, running=True, stations=[(40, 34)])
    common.place_press_vat(b, 37, 34, y=3, stage=1)
    barrel(b, 36, 3, 37, 'up')
    barrel(b, 36, 3, 38, 'up')
    b.block(37, 3, 37, 'composter', {'level': '6'})
    b.block(38, 3, 37, 'composter', {'level': '6'})
    common.chest(b, 39, 37, 'north')
    barrel(b, 40, 3, 37, 'up')
    common.wall_sign(b, 35, 4, 37, 'east', ['区F 中心压榨槽', '1档缓压+橙汁', '2档粉碎→堆肥', ''])

    # Zone E furnishings (pen bench + waste barrels on courtyard walkway just outside Zone E north wall!)
    common.bench(b, [(56, 42), (57, 42)], 'x', wood='spruce')
    b.block(58, 3, 42, 'hay_block', {'axis': 'y'})
    _crate(b, 50, 26)
    barrel(b, 51, 3, 26, 'up')
    barrel(b, 52, 3, 26, 'up')
    common.wall_sign(b, 53, 4, 26, 'north', ['栏外废料桶', '弃置真饰物', '', ''])

    # ------------------------------------------------------------------
    # 7. Visible lanterns & structural connections + full lighting pass
    # ------------------------------------------------------------------
    lantern_spots = [
        (5, 6, 7), (15, 6, 10), (15, 5, 3),
        (25, 6, 10), (36, 6, 12), (48, 6, 12), (56, 6, 10),
        (23, 5, 18), (37, 5, 18), (51, 5, 18),
        (10, 5, 25), (24, 5, 25), (39, 5, 25), (53, 5, 25),
        (8, 6, 31), (22, 6, 31), (29, 6, 38), (39, 6, 32), (40, 6, 40), (50, 6, 29), (58, 6, 42),
    ]
    for lx, ly, lz in lantern_spots:
        common.hang_lantern(b, lx, lz, ly, 7)

    common.connect_all(b)
    light_up(b, limit=600)
    return b


def study():
    b = build_compound()
    return {
        'id': 'study_c',
        'title': '方案 C · 村缘连体院落',
        'subtitle': '三座村缘木石工坊围合中央操作庭院，屋脊错落融入村道',
        'summary_zh': (
            '把大型车间拆成 3 座尺度亲切的乡村木石建筑（北翼接待检疫亭＋生殖工房、西南翼幼体育雏院＋馒头工坊、'
            '东南连廊压榨亭＋成油围栏院），以白陶瓦、深色云杉梁柱与圆石台基围出居中开放庭院与大挑檐操作道；'
            '取消巨型厂房压迫感，同时保留区 B 整排玻璃直视与区 D<->F<->E 三区紧邻目击链。'
        ),
        'pros_zh': [
            '村道北侧呈现三段式人字屋脊与前挑檐亭，最贴近原版乡村工坊／粮仓群落风貌。',
            '中央露天操作庭院兼顾采光与动线枢纽：北看区 B 产台落带，南看区 D／F／E 三区联动。',
            '区 C 育雏院与区 D／F 彻底实墙隔音，独享南／西两向草坪放归侧门与花草庭院。',
            '区 F 居中紧夹在区 D 威慑窗与区 E 常开玻璃之间，栏外废料桶紧贴庭院走道顺手弃置饰物。',
        ],
        'cons_zh': [
            '占地（64×15×50）在三套方案中偏大，需要村道末端较宽阔的平坦林缘场地。',
            '北翼生殖线与南翼加工区隔庭院相望，淘汰品需由工人经庭院转送至区 F 压榨带。',
        ],
        'building': b,
        'cut_y': 6,
        'plan_cut_y': 5,
        'zones': {
            'A': {'name': '区 A · 接待检疫亭', 'bounds': (2, 4, 19, 16)},
            'B': {'name': '区 B · 生殖工房', 'bounds': (20, 4, 60, 16)},
            'C': {'name': '区 C · 幼体预甜育雏院', 'bounds': (2, 27, 15, 45)},
            'D': {'name': '区 D · 馒头工坊', 'bounds': (16, 27, 34, 45)},
            'E': {'name': '区 E · 成油分选围栏院', 'bounds': (47, 27, 60, 45)},
            'F': {'name': '区 F · 中心压榨亭', 'bounds': (35, 27, 46, 45)},
        },
        'plan_labels': [
            (7.5, 10.0, '区 A 卸货亭'),
            (16.0, 10.5, '区 A 接待检疫'),
            (26.0, 10.5, '区 B 预处理'),
            (40.0, 7.6, '区 B 固定产台×4'),
            (56.0, 11.5, '区 B 初筛台'),
            (31.0, 21.8, '中央开放工作庭院（日光通道）'),
            (8.5, 32.0, '区 C 育雏小屋'),
            (8.5, 41.0, '区 C 草坪放归院'),
            (23.5, 29.5, '区 D 馒头线 2A->2B'),
            (27.5, 40.5, '2C 控甜 · 2D 假死'),
            (41.5, 30.5, '区 F 压榨入槽'),
            (39.5, 42.5, '2×2 压榨槽 · 堆肥桶'),
            (54.5, 37.5, '区 E 成油围栏院'),
            (51.5, 24.8, '栏外废料桶'),
        ],
        'conveyor_arrows': [
            ((33, 10), (52, 10), '#9333ea'),     # Zone B reproduction belt east
            ((52, 12), (43, 34), '#dc2626'),     # Zone B -> Zone F reject transfer (dashed)
            ((18, 32), (31, 32), '#ea580c'),     # Zone D 2A -> 2B -> 2C east
            ((31, 32), (31, 37), '#ea580c'),     # Zone D 2C -> 2D south
            ((51, 34), (39, 34), '#b91c1c'),     # Zone E -> Zone F westbound press belt
        ],
        'sightlines': [
            ((34, 16), (34, 20), '庭院平视区 B 生殖线'),
            ((31.5, 36.2), (36.5, 36.2), '可开合威慑窗 D<->F'),
            ((44.5, 39.5), (49.5, 39.5), '常开单层玻璃 F<->E'),
        ],
        'repro_cam': {
            'clip': (24, 5, 57, 14),
            'y_max': 6,
            'center': (41.0, 0.0, 10.0),
            'az': 2.80,
            'el': 0.52,
            'span': 10.5,
            'focus_y': 3.8,
        },
        'triptych_cam': {
            'clip': (17, 27, 59, 43),
            'y_max': 5,
            'center': (38.5, 0.0, 34.5),
            'az': 2.88,
            'el': 0.56,
            'span': 15.5,
            'focus_y': 3.8,
        },
        'staged_bodies': [
            # Group 'repro': 4 breeders on brood_restraint + 4 newborn赤油 on conveyor (<= 8 distinct textures)
            {'group': 'repro', 'model': 'reimu', 'scale': 1.0, 'pos': (34.5, 3.625, 9.45), 'yaw_turns': 2, 'face': 'angry'},
            {'group': 'repro', 'model': 'marisa', 'scale': 1.0, 'pos': (38.5, 3.625, 9.45), 'yaw_turns': 2, 'face': 'cry'},
            {'group': 'repro', 'model': 'alice', 'scale': 1.0, 'pos': (42.5, 3.625, 9.45), 'yaw_turns': 2, 'face': 'dull'},
            {'group': 'repro', 'model': 'patchouli', 'scale': 1.0, 'pos': (46.5, 3.625, 9.45), 'yaw_turns': 2, 'face': 'blank_frown'},
            {'group': 'repro', 'model': 'reimu', 'scale': 0.38, 'pos': (35.5, 3.375, 10.5), 'yaw_turns': 3, 'face': 'cry'},
            {'group': 'repro', 'model': 'marisa', 'scale': 0.38, 'pos': (40.2, 3.375, 10.5), 'yaw_turns': 1, 'face': 'neutral'},
            {'group': 'repro', 'model': 'alice', 'scale': 0.38, 'pos': (45.2, 3.375, 10.5), 'yaw_turns': 3, 'face': 'open_cry'},
            {'group': 'repro', 'model': 'reimu', 'scale': 0.38, 'pos': (50.0, 3.375, 10.5), 'yaw_turns': 1, 'face': 'dull'},
            # Group 'triptych': Zone D (2A..2D) <-> Zone F (vat + intake belt) <-> Zone E (witnesses) (<= 8 distinct textures)
            {'group': 'triptych', 'model': 'reimu', 'scale': 0.45, 'pos': (20.5, 3.375, 32.5), 'yaw_turns': 3, 'face': 'cry'},
            {'group': 'triptych', 'model': 'marisa_sparse', 'scale': 0.55, 'pos': (25.5, 3.375, 32.5), 'yaw_turns': 3, 'face': 'ashamed'},
            {'group': 'triptych', 'model': 'reimu', 'scale': 0.55, 'pos': (31.5, 3.06, 35.5), 'yaw_turns': 1, 'face': 'horrified'},
            {'group': 'triptych', 'model': 'alice', 'scale': 0.45, 'pos': (31.5, 3.42, 37.5), 'yaw_turns': 3, 'face': 'cold'},
            {'group': 'triptych', 'model': 'marisa', 'scale': 1.0, 'pos': (38.0, 3.1875, 35.0), 'yaw_turns': 2, 'face': 'pressed_cry'},
            {'group': 'triptych', 'model': 'chen', 'scale': 0.95, 'pos': (43.5, 3.375, 34.5), 'yaw_turns': 1, 'face': 'open_cry'},
            {'group': 'triptych', 'model': 'marisa', 'scale': 1.0, 'pos': (48.8, 3.0, 36.2), 'yaw_turns': 3, 'face': 'smug'},
            {'group': 'triptych', 'model': 'reimu', 'scale': 0.95, 'pos': (48.8, 3.0, 38.2), 'yaw_turns': 3, 'face': 'cry'},
        ],
    }


if __name__ == '__main__':
    common.verify_study(study())
