"""Shared building helpers, machine placement helpers, and study verification for factory style studies."""
from pathlib import Path
import sys

HUMAN_WORLD = Path(__file__).resolve().parents[1]
ROOT = HUMAN_WORLD.parents[2]
sys.path.insert(0, str(HUMAN_WORLD))
sys.path.insert(0, str(ROOT / 'scripts'))

import build
from build import (
    Building, stairs, slab, marker, name_at, byte, compound,
    integer, string, sequence, light_up, barrel, carpet,
)
from palette import PALETTES, Palette, link, pick, leaves, mc
from furniture_placement import joined

PANE = {'north': 'false', 'south': 'false', 'east': 'false', 'west': 'false', 'waterlogged': 'false'}
DIRS = {'north': (0, -1), 'south': (0, 1), 'east': (1, 0), 'west': (-1, 0)}


class StudyBuilding(Building):
    """Building plan for factory layout/style studies."""

    def __init__(self, name, size, palette=None, floor=3):
        super().__init__(name, size)
        self.palette = palette or PALETTES['plains']
        self.wood = self.palette.wood
        self.floor = floor
        self.gaps = []


def relative(origin, target):
    return sequence(3, [int(b - a) for a, b in zip(origin, target)])


def site_marker(b, cell, tag, data=None, yaw=180.0):
    x, y, z = cell
    marker(b, x + 0.5, y, z + 0.5, tag, data, yaw)


def door_pair(b, x, z, facing, kind='waxed_copper', y=3):
    """A 2-wide double door hinged on outer sides; north/south runs along +x, east/west along +z."""
    along = (1, 0) if facing in ('north', 'south') else (0, 1)
    first = 'left' if facing in ('north', 'east') else 'right'
    second = 'right' if first == 'left' else 'left'
    b.door(x, y, z, facing, kind, first)
    b.door(x + along[0], y, z + along[1], facing, kind, second)


def chest(b, x, z, facing, y=3):
    b.block(x, y, z, 'chest', {'facing': facing, 'type': 'single', 'waterlogged': 'false'},
            {'id': string('minecraft:chest')})


def wall_sign(b, x, y, z, facing, lines, wood='spruce'):
    b.wall_sign(x, y, z, lines, facing, wood)


def bench(b, cells, axis, wood=None, y=3):
    w = wood or getattr(b, 'wood', 'oak')
    for (x, z), props in joined('wooden_bench', cells, axis, w).items():
        b.block(x, y, z, 'mcyukkuri:wooden_bench', props, over=True)


def hang_lantern(b, x, z, y, ceiling_y):
    """Hang a lantern on a chain down from ceiling_y to y."""
    for cy in range(y + 1, ceiling_y):
        if name_at(b, x, cy, z) == 'minecraft:air':
            b.block(x, cy, z, 'chain', {'axis': 'y', 'waterlogged': 'false'})
    if name_at(b, x, y, z) == 'minecraft:air':
        b.block(x, y, z, 'lantern', {'hanging': 'true', 'waterlogged': 'false'})


def glass_wall(b, x0, z0, x1, z1, y0=3, y1=6):
    """Single-layer full-block clear glass partition."""
    b.box((x0, y0, z0), (x1, y1, z1), 'glass')


def shutter_window(b, x, y, z, trapdoor_facing, wood='spruce', open_shutter=True,
                   pane_cell=None):
    """Single-layer intimidation glass at (x,y,z) plus a hinged trapdoor shutter on the D-side face.

    If pane_cell=(sx,sy,sz) is provided, places the open/closed trapdoor there; otherwise places
    it one step in `trapdoor_facing` from (x,y,z).
    """
    b.block(x, y, z, 'glass', over=True)
    dx, dz = DIRS[trapdoor_facing]
    sx, sy, sz = pane_cell or (x + dx, y, z + dz)
    b.block(sx, sy, sz, f'{wood}_trapdoor', {
        'facing': trapdoor_facing,
        'half': 'top',
        'open': 'true' if open_shutter else 'false',
        'powered': 'false',
        'waterlogged': 'false',
    }, over=True)


def campfire_station(b, x, z, wood='spruce', floor_y=2, open_damper=True):
    """Recessed campfire thermal-sweetening bay under/at floor_y with a pushable heat-damper trapdoor."""
    b.block(x, floor_y - 1, z, 'stone_bricks', over=True)
    b.block(x, floor_y, z, 'campfire', {
        'facing': 'north', 'lit': 'true', 'signal_fire': 'false', 'waterlogged': 'false',
    }, over=True)
    # Heat damper hinged beside the campfire cell (open in active micro-roast demo, closable over it)
    b.block(x, floor_y + 1, z, 'iron_bars', dict(PANE), over=True)
    b.block(x - 1, floor_y + 1, z, f'{wood}_trapdoor', {
        'facing': 'east', 'half': 'bottom',
        'open': 'true' if open_damper else 'false',
        'powered': 'false', 'waterlogged': 'false',
    }, over=True)


def place_conveyor(b, x, z, facing, y=3, running=True, station=False):
    b.block(x, y, z, 'mcyukkuri:factory_conveyor', {
        'facing': facing,
        'running': 'true' if running else 'false',
        'mode': 'station' if station else 'straight',
    }, over=True)


def conveyor_run(b, cells, facing, y=3, running=True, stations=()):
    station_set = set(stations)
    for x, z in cells:
        place_conveyor(b, x, z, facing, y=y, running=running, station=(x, z) in station_set)


def place_brood_restraint(b, x, z, facing, y=3, occupied=True):
    b.block(x, y, z, 'mcyukkuri:brood_restraint', {
        'facing': facing,
        'occupied': 'true' if occupied else 'false',
    }, over=True)


def place_stasis_chiller(b, x, z, facing, y=3, active=True):
    b.block(x, y, z, 'mcyukkuri:stasis_chiller', {
        'facing': facing,
        'active': 'true' if active else 'false',
    }, over=True)


def place_press_vat(b, x0, z0, y=3, stage=1):
    """Place a 2x2 mcyukkuri:press_vat spanning (x0..x0+1, z0..z0+1) at height y."""
    parts = {
        (x0, z0): 'nw',
        (x0 + 1, z0): 'ne',
        (x0, z0 + 1): 'sw',
        (x0 + 1, z0 + 1): 'se',
    }
    for (x, z), part in parts.items():
        b.block(x, y, z, 'mcyukkuri:press_vat', {'part': part, 'stage': str(stage)}, over=True)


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


def verify_study(spec):
    """Validate structural invariants and v7 report zone/machine requirements for a study."""
    b = spec['building']
    errors = []
    if b.conflicts:
        errors.append(f"{spec['id']}: {len(b.conflicts)} block overwrite conflicts, first {b.conflicts[:4]}")

    counts = {}
    vat_cells = []
    for pos, (name, props, _) in b.blocks.items():
        counts[name] = counts.get(name, 0) + 1
        if name == 'mcyukkuri:press_vat':
            vat_cells.append((pos, props))
        if name == 'minecraft:white_concrete':
            errors.append(f"{spec['id']}: forbidden white_concrete at {pos}")

    required = [
        ('mcyukkuri:factory_conveyor', 10),
        ('mcyukkuri:brood_restraint', 3),
        ('mcyukkuri:stasis_chiller', 1),
        ('mcyukkuri:press_vat', 4),
        ('minecraft:composter', 1),
        ('minecraft:campfire', 1),
        ('mcyukkuri:straw_nest', 1),
        ('mcyukkuri:food_bowl', 1),
        ('mcyukkuri:waterer', 1),
        ('minecraft:barrel', 2),
    ]
    for blk, minimum in required:
        got = counts.get(blk, 0)
        if got < minimum:
            errors.append(f"{spec['id']}: expected >= {minimum} of {blk}, got {got}")

    if len(vat_cells) != 4:
        errors.append(f"{spec['id']}: expected exactly 4 press_vat blocks (2x2), got {len(vat_cells)}")
    else:
        xs = sorted({p[0] for p, _ in vat_cells})
        ys = sorted({p[1] for p, _ in vat_cells})
        zs = sorted({p[2] for p, _ in vat_cells})
        if len(xs) != 2 or len(zs) != 2 or len(ys) != 1 or xs[1] - xs[0] != 1 or zs[1] - zs[0] != 1:
            errors.append(f"{spec['id']}: press_vat blocks do not form a 2x2 footprint: {[p for p, _ in vat_cells]}")

    zones = set(spec.get('zones', {}).keys())
    if zones != {'A', 'B', 'C', 'D', 'E', 'F'}:
        errors.append(f"{spec['id']}: missing zones {sorted({'A','B','C','D','E','F'} - zones)}")

    if errors:
        raise AssertionError('\n'.join(errors))
    print(f"Verified {spec['id']}: {len(b.blocks)} blocks, {len(b.entities)} entities, 0 conflicts.")
