"""Deterministic end-to-end pipeline simulator & verifier for shipped `factory_plant.nbt`.

Parses `src/main/resources/data/mcyukkuri/structure/factory_plant.nbt` directly from disk
and traces all five automated material, Yukkuri, and worker/visitor paths:
1. Zone A non-Reimu/Marisa species direct press line (A -> y=7 trestle -> Zone F press_vat nw)
2. Zone B Reimu/Marisa breeding line + 1C direct cull bridge (B -> y=7 trestle -> press_vat ne)
3. Zone D automated Manju line (C -> 2A dry_brush_cleaner -> 2B auto_shaver -> 2C trauma_chamber -> 2E stasis_chiller / F reject)
4. Zone E -> F elevated underpass line + 2x2 press_vat single-hopper gravity chain
5. Maintenance worker & player walkable reachability across all zones and bone-meal pit
"""
from __future__ import annotations

from collections import deque
import gzip
from pathlib import Path
import struct
import sys

ROOT = Path(__file__).resolve().parents[3]
NBT_PATH = ROOT / 'src/main/resources/data/mcyukkuri/structure/factory_plant.nbt'

RAIL_BLOCKS = {
    'minecraft:rail',
    'minecraft:powered_rail',
    'minecraft:detector_rail',
    'minecraft:activator_rail',
}
OVERHEAD_PASS_MACHINES = {
    'mcyukkuri:dry_brush_cleaner',
    'mcyukkuri:auto_shaver',
}


def _read_nbt(raw: bytes):
    pos = 0

    def u8():
        nonlocal pos
        v = raw[pos]
        pos += 1
        return v

    def i8():
        nonlocal pos
        v = struct.unpack_from('>b', raw, pos)[0]
        pos += 1
        return v

    def i16():
        nonlocal pos
        v = struct.unpack_from('>h', raw, pos)[0]
        pos += 2
        return v

    def i32():
        nonlocal pos
        v = struct.unpack_from('>i', raw, pos)[0]
        pos += 4
        return v

    def i64():
        nonlocal pos
        v = struct.unpack_from('>q', raw, pos)[0]
        pos += 8
        return v

    def f32():
        nonlocal pos
        v = struct.unpack_from('>f', raw, pos)[0]
        pos += 4
        return v

    def f64():
        nonlocal pos
        v = struct.unpack_from('>d', raw, pos)[0]
        pos += 8
        return v

    def s():
        nonlocal pos
        n = struct.unpack_from('>H', raw, pos)[0]
        pos += 2
        v = raw[pos:pos + n].decode('utf-8')
        pos += n
        return v

    def tag_val(t):
        if t == 1:
            return i8()
        if t == 2:
            return i16()
        if t == 3:
            return i32()
        if t == 4:
            return i64()
        if t == 5:
            return f32()
        if t == 6:
            return f64()
        if t == 7:
            n = i32()
            val = raw[pos:pos + n]
            globals_hack = None  # unused
            return val
        if t == 8:
            return s()
        if t == 9:
            sub = u8()
            n = i32()
            return [tag_val(sub) for _ in range(n)]
        if t == 10:
            d = {}
            while True:
                sub = u8()
                if sub == 0:
                    return d
                k = s()
                d[k] = tag_val(sub)
        if t == 11:
            n = i32()
            return [i32() for _ in range(n)]
        if t == 12:
            n = i32()
            return [i64() for _ in range(n)]
        raise ValueError(f'Unsupported NBT tag {t}')

    root_type = u8()
    assert root_type == 10
    _ = s()
    return tag_val(10)


def load_structure(nbt_path: Path = NBT_PATH):
    with gzip.open(nbt_path, 'rb') as fh:
        data = _read_nbt(fh.read())
    palette = [
        (entry['Name'], entry.get('Properties', {}))
        for entry in data['palette']
    ]
    blocks = {}
    for b in data['blocks']:
        px, py, pz = b['pos']
        name, props = palette[b['state']]
        blocks[(px, py, pz)] = (name, dict(props))
    size = tuple(data['size'])
    return size, blocks


def _rail_seams(pos, shape):
    """Return exact 3D boundary seam coordinates + step offsets for a Minecraft rail block."""
    x, y, z = pos
    # Each entry: (seam_point_3d, outward_xz_step)
    table = {
        'east_west': [((x, y, z + 0.5), (-1, 0)), ((x + 1, y, z + 0.5), (1, 0))],
        'north_south': [((x + 0.5, y, z), (0, -1)), ((x + 0.5, y, z + 1), (0, 1))],
        'ascending_east': [((x, y, z + 0.5), (-1, 0)), ((x + 1, y + 1, z + 0.5), (1, 0))],
        'ascending_west': [((x, y + 1, z + 0.5), (-1, 0)), ((x + 1, y, z + 0.5), (1, 0))],
        'ascending_north': [((x + 0.5, y + 1, z), (0, -1)), ((x + 0.5, y, z + 1), (0, 1))],
        'ascending_south': [((x + 0.5, y, z), (0, -1)), ((x + 0.5, y + 1, z + 1), (0, 1))],
        'south_east': [((x + 1, y, z + 0.5), (1, 0)), ((x + 0.5, y, z + 1), (0, 1))],
        'south_west': [((x, y, z + 0.5), (-1, 0)), ((x + 0.5, y, z + 1), (0, 1))],
        'north_east': [((x + 1, y, z + 0.5), (1, 0)), ((x + 0.5, y, z), (0, -1))],
        'north_west': [((x, y, z + 0.5), (-1, 0)), ((x + 0.5, y, z), (0, -1))],
    }
    return table[shape]


def trace_rail(blocks, start, goal, label, switch_override=None):
    """Trace a connected rail chain from `start` to `goal`, checking support, clearance, and exact 3D seams."""
    switch_override = switch_override or {}

    def shape_of(p):
        if p in switch_override:
            return switch_override[p]
        name, props = blocks.get(p, ('minecraft:air', {}))
        if name not in RAIL_BLOCKS:
            return None
        return props.get('shape')

    def check_cell(p):
        name, props = blocks.get(p, ('minecraft:air', {}))
        assert name in RAIL_BLOCKS, f'{label}: missing rail at {p}, found {name}'
        x, y, z = p
        below = blocks.get((x, y - 1, z), ('minecraft:air', {}))[0]
        assert below != 'minecraft:air', f'{label}: rail {p} lacks support below'
        above_name, _ = blocks.get((x, y + 1, z), ('minecraft:air', {}))
        allowed_above = above_name == 'minecraft:air' or above_name in OVERHEAD_PASS_MACHINES
        assert allowed_above, f'{label}: rail {p} obstructed overhead by {above_name}'
        if props.get('shape', '').startswith('ascending_'):
            above2 = blocks.get((x, y + 2, z), ('minecraft:air', {}))[0]
            assert above_name == 'minecraft:air' and above2 == 'minecraft:air', (
                f'{label}: ascending rail {p} needs 2-block open headroom, got {above_name}, {above2}'
            )

    visited = [start]
    seen = {start}
    cur = start
    check_cell(cur)
    while cur != goal:
        cur_shape = shape_of(cur)
        assert cur_shape is not None, f'{label}: non-rail at {cur}'
        cands = []
        for seam_pt, (dx, dz) in _rail_seams(cur, cur_shape):
            nx, nz = cur[0] + dx, cur[2] + dz
            for ny in (cur[1] - 1, cur[1], cur[1] + 1):
                nb = (nx, ny, nz)
                if nb in seen:
                    continue
                nb_shape = shape_of(nb)
                if nb_shape is None:
                    continue
                nb_seams = [pt for pt, _ in _rail_seams(nb, nb_shape)]
                if seam_pt in nb_seams:
                    cands.append(nb)
        assert cands, f'{label}: dead end at {cur} ({cur_shape}) before reaching {goal}; path={visited[-5:]}'
        # Deterministic walk along the unvisited connected track toward goal
        cands.sort(key=lambda c: abs(c[0] - goal[0]) + abs(c[1] - goal[1]) + abs(c[2] - goal[2]))
        nxt = cands[0]
        check_cell(nxt)
        visited.append(nxt)
        seen.add(nxt)
        cur = nxt
    return visited


def verify_all():
    size, blocks = load_structure()
    assert size == (60, 19, 42), f'Unexpected structure size: {size}'

    # 1. Zone A non-Reimu/Marisa direct press line (A -> y=7 trestle -> Zone F press_vat nw activator)
    p1 = trace_rail(blocks, (10, 4, 22), (37, 5, 28), 'P1 A->F Non-Reimu/Marisa Direct Press')
    assert blocks[(37, 5, 28)][0] == 'minecraft:activator_rail'
    assert blocks[(37, 5, 29)][0] == 'mcyukkuri:press_vat'

    # 2. Zone B Reimu/Marisa escape-proof sweep-rail trench (z=12) + south retaining curb (z=13) + 1C elevated cull line
    for bx in (30, 34, 38, 42):
        assert blocks[(bx, 4, 11)][0] == 'mcyukkuri:brood_restraint'
        assert blocks[(bx, 3, 12)][0] == 'minecraft:yellow_wool'
        assert blocks[(bx, 4, 12)][0] in RAIL_BLOCKS
    assert blocks[(46, 4, 12)][0] == 'minecraft:dispenser'
    for tx in range(21, 46):
        assert blocks[(tx, 4, 12)][0] in RAIL_BLOCKS, f'B trench sweep rail gap at ({tx},4,12)'
        nw = blocks.get((tx, 4, 11), ('minecraft:air',))[0]
        assert nw in ('mcyukkuri:brood_restraint', 'minecraft:oak_planks', 'minecraft:stone_bricks'), f'B trench north curb gap at ({tx},4,11): {nw}'
        sw = blocks.get((tx, 4, 13), ('minecraft:air',))[0]
        assert sw in ('minecraft:glass', 'minecraft:stone_bricks'), f'B trench south curb gap at ({tx},4,13): {sw}'
    assert blocks[(52, 4, 11)][0] == 'mcyukkuri:restraint_frame'
    p2_repro = trace_rail(blocks, (45, 4, 12), (20, 4, 12), 'P2 B 1B->1C Sweep-Rail Trench')
    p2_reject = trace_rail(blocks, (20, 4, 13), (38, 5, 28), 'P2 1C->F Reject Bridge')
    assert any(pt for pt, _ in _rail_seams((20, 4, 12), blocks[(20, 4, 12)][1]['shape'])
               if pt in {s for s, _ in _rail_seams((20, 4, 13), blocks[(20, 4, 13)][1]['shape'])})
    assert blocks[(38, 5, 28)][0] == 'minecraft:activator_rail'
    assert blocks[(38, 5, 29)][0] == 'mcyukkuri:press_vat'

    # 3. Zone D automated Manju line:
    # 3a) Pre-treatment rail: 2A dry_brush_cleaner -> 2B auto_shaver -> activator unload into enclosed 2C gate (25,4,29)
    p3_pre = trace_rail(blocks, (16, 4, 29), (24, 4, 29), 'P3a D Pre-Treatment 2A->2B->2C')
    assert (18, 4, 29) in p3_pre and blocks[(18, 5, 29)][0] == 'mcyukkuri:dry_brush_cleaner'
    assert (22, 4, 29) in p3_pre and blocks[(22, 5, 29)][0] == 'mcyukkuri:auto_shaver'
    assert blocks[(24, 4, 29)][0] == 'minecraft:activator_rail'
    assert blocks[(25, 4, 29)][0] == 'minecraft:oak_fence_gate'
    assert blocks[(28, 4, 27)] == ('mcyukkuri:trauma_chamber', {'facing': 'south', 'stage': '0'})

    # 3b) Exit rail from enclosed 2C south gate (28,4,33) -> elevated 2E stasis_chiller (23,5,34) -> hopper -> barrels
    assert blocks[(28, 4, 33)][0] == 'minecraft:oak_fence_gate'
    p3_chill = trace_rail(blocks, (28, 4, 34), (24, 5, 34), 'P3b D 2C Exit->2E Chiller')
    assert blocks[(23, 5, 34)][0] == 'mcyukkuri:stasis_chiller'
    assert blocks[(23, 4, 34)] == ('minecraft:hopper', {'enabled': 'true', 'facing': 'west'})
    assert blocks[(22, 4, 34)][0] == 'minecraft:barrel' and blocks[(21, 4, 34)][0] == 'minecraft:barrel'

    # 3c) Panic/reject spur from enclosed 2C east rail (31,4,29) through (32,4,29) -> F press_vat nw activator (36,5,29)
    p3_reject = trace_rail(blocks, (31, 4, 29), (36, 5, 29), 'P3c D 2C->F Panic Reject')
    assert (32, 4, 29) in p3_reject
    assert blocks[(36, 5, 29)][0] == 'minecraft:activator_rail'
    assert blocks[(37, 5, 29)][0] == 'mcyukkuri:press_vat'

    # 4. Zone E -> F elevated bridge with open walking underpass (42..43, 4..5, 29) + single-hopper press chain
    p4_e_press = trace_rail(blocks, (49, 4, 29), (39, 5, 29), 'P4 E->F Adult Press Bridge')
    for ux in (42, 43):
        assert blocks.get((ux, 4, 29), ('minecraft:air',))[0] == 'minecraft:air'
        assert blocks.get((ux, 5, 29), ('minecraft:air',))[0] == 'minecraft:air'
    assert blocks[(39, 5, 29)][0] == 'minecraft:activator_rail'
    for px, pz, part in ((37, 29, 'nw'), (38, 29, 'ne'), (38, 30, 'se')):
        assert blocks[(px, 5, pz)][0] == 'mcyukkuri:press_vat' and blocks[(px, 5, pz)][1]['part'] == part
        assert blocks[(px, 4, pz)][0] == 'minecraft:deepslate_bricks'
    assert blocks[(37, 5, 30)][0] == 'mcyukkuri:press_vat' and blocks[(37, 5, 30)][1]['part'] == 'sw'
    assert blocks[(37, 4, 30)] == ('minecraft:hopper', {'enabled': 'true', 'facing': 'down'})
    assert blocks[(37, 3, 30)][0] == 'minecraft:composter'
    assert blocks[(37, 2, 30)] == ('minecraft:hopper', {'enabled': 'true', 'facing': 'south'})
    assert blocks[(37, 2, 31)][0] == 'minecraft:barrel'

    # 5. Walkability + Zone B Baby Containment + Enclosed 2C Group Room Containment & Sightline Verification
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    import author_factory as af
    af.check_factory(af.build_plant(active_demo=False))

    # Verify enclosed 2C group room perimeter (x=25..32, z=26..33) has zero unintended gaps at y=4..5 & clear sightline to F press_vat
    valid_2c_y4 = {'minecraft:bricks', 'minecraft:mud_bricks', 'minecraft:stone_bricks', 'minecraft:oak_fence_gate', *RAIL_BLOCKS}
    valid_2c_y5 = {'minecraft:bricks', 'minecraft:mud_bricks', 'minecraft:stone_bricks', 'minecraft:glass', 'minecraft:light_blue_stained_glass', 'minecraft:air', 'minecraft:light'}
    for px in range(25, 33):
        for pz in (26, 33):
            assert blocks[(px, 4, pz)][0] in valid_2c_y4, f'2C N/S wall gap at ({px},4,{pz}): {blocks.get((px,4,pz))}'
            assert blocks.get((px, 5, pz), ('minecraft:air',))[0] in valid_2c_y5, f'2C N/S wall y=5 gap at ({px},5,{pz}): {blocks.get((px,5,pz))}'
    for pz in range(26, 34):
        for px in (25, 32):
            assert blocks[(px, 4, pz)][0] in valid_2c_y4, f'2C W/E wall gap at ({px},4,{pz}): {blocks.get((px,4,pz))}'
            assert blocks.get((px, 5, pz), ('minecraft:air',))[0] in valid_2c_y5, f'2C W/E wall y=5 gap at ({px},5,{pz}): {blocks.get((px,5,pz))}'
    for sz in (30, 31, 32):
        assert blocks[(32, 5, sz)][0] == 'minecraft:glass', f'Missing D<->F observation glass at (32,5,{sz})'
        for sx in range(33, 37):
            assert blocks.get((sx, 5, sz), ('minecraft:air',))[0] in ('minecraft:air', 'minecraft:light'), f'Sightline obstructed at ({sx},5,{sz})'

    summary = [
        f'Pipeline 1 (A->F Non-Reimu/Marisa Direct Press): PASS ({len(p1)} rail blocks)',
        f'Pipeline 2 (B Escape-Proof z=12 Sweep-Rail Trench + 1C->F Bridge): PASS ({len(p2_repro)} + {len(p2_reject)} rail blocks)',
        f'Pipeline 3a (D Automated Pre-Treatment 2A->2B->2C Unload): PASS ({len(p3_pre)} rail blocks)',
        f'Pipeline 3b (D Enclosed 2C Room -> 2E Chiller): PASS ({len(p3_chill)} rail blocks)',
        f'Pipeline 3c (D 2C->F Panic Reject Spur): PASS ({len(p3_reject)} rail blocks)',
        f'Pipeline 4 (E->F Elevated Underpass + 3-Pier Single-Hopper Stack): PASS ({len(p4_e_press)} rail blocks)',
        'Pipeline 5 (Hall Bridges & Zone F Underpass Walkability): PASS (all zones, 2C & pit floor reachable)',
        'Containment & Sightline Audit (Zone B z=12 Sweep Trench + 2C Group Room -> F Vat Sightline): PASS',
    ]
    print('\n'.join(summary))
    return 0


if __name__ == '__main__':
    raise SystemExit(verify_all())
