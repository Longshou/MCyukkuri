"""2x2 canopy aerie (large predator twig nest) and its 4 progressive build stages.

Draft art source for wp-pred-nest-family (NOT wired into live game resources yet).
Uses the exact same vanilla-texture prop style as care-props/wild.py `predator_nest`:
interwoven oak and spruce twigs, slanted eagle-nest overhang sticks, tapered underside so
a 2x2 nest wedged into a tree fork looks grounded even when outer corners overhang,
and a broad circular cushioned interior (floor y = 3.0 u, inner clear radius >= 16.0 u)
lined with podzol, moss, natural straw (hay_block_top, no red bale strap), dry/birch
leaves, fresh green eagle sprigs and pale feathers.

Coordinate convention matches LargeNestBlock / CareRenderer:
  - 16 units = 1 block; footprint = 2x2 blocks ([-16, +16] in X and Z), origin at the
    shared corner of the four cells, ground Y = 0.
  - Strictly additive stages: tris(Stage 1) < tris(Stage 2) < tris(Stage 3) < tris(Stage 4) < tris(Finished),
    with ZERO dropped or shifted triangles between consecutive stages.
  - Zero faces coplanar with y = 0 or axis-aligned block boundaries (+/-8, +/-16).

Outputs under this directory's `assembled/`:
  - predator_nest_large/{predator_nest_large.mesh.json, .bbmodel, texture.png, item_model.draft.json}
  - frames/predator_nest_large_stage_{1..4}.{mesh.json, bbmodel}
  - manifest.json (bounds, tri counts, SHA-256)

Usage:
  <py> standards/yukkuri-library/drafts/pred-nest-family/build.py [--check]
"""
from pathlib import Path
import argparse
import hashlib
import json
import math
import sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = HERE.parents[3]
sys.path[:0] = [str(LIB / 'drafts/care-props'), str(ROOT / 'scripts')]

from asset_export_checks import check_output  # noqa: E402
from kit import Prop, deterministic, dumps  # noqa: E402
import wild  # noqa: E402

ASSEMBLED = HERE / 'assembled'
FLOOR = 3.0  # standing height of the cushioned floor in model units (0.1875 blocks)

# Vanilla material references (same palette & conventions as care-props/wild.py, never copied)
LOG = wild.LOG
LOG_DARK = wild.LOG_DARK
HAY = wild.HAY  # hay_block_top (natural straw with NO red hay-bale tie strap)
MOSS = wild.MOSS
PODZOL = wild.PODZOL
LEAF_FRESH = wild.LEAF
LEAF_DRY = wild.LEAF_DRY
LEAF_BIRCH = wild.LEAF_BIRCH
FEATHER = wild.FEATHER
DEAD_BUSH = wild.DEAD_BUSH


def _emit_box(b, section_seed, slot_idx, *args, **kwargs):
    """Emit a box with a slot-isolated UV RNG so skipping other slots never shifts UVs."""
    b.rng = deterministic(section_seed * 10007 + slot_idx * 97 + 13)
    b.box(*args, **kwargs)


def _emit_tuft(b, section_seed, slot_idx, *args, **kwargs):
    b.rng = deterministic(section_seed * 10007 + slot_idx * 97 + 29)
    b.tuft(*args, **kwargs)


def _add_foundation(b, full=True):
    """Heavy interlaced foundation boughs forming a 2x2 cross-braced crib.

    Stage 1 (full=False) lays the first 3 crossed base sticks (twigs 1..3);
    Stage 2+ (full=True) completes the full 8-bough cross-braced crib.
    Lowest bottom >= 0.18 u (strictly above y = 0).
    """
    boughs = [
        # First 3 crossed sticks (Stage 1: twigs 1..3)
        (LOG_DARK, (0.0, 0.96, 2.2), (14.0, 0.56, 0.62), 0.10, 0.014),
        (LOG, (2.2, 1.56, -0.4), (13.8, 0.54, 0.58), math.pi / 2 + 0.11, 0.012),
        (LOG, (-0.4, 1.98, 0.2), (14.4, 0.52, 0.56), -math.pi / 4 - 0.07, -0.015),
        # Remaining 5 foundation boughs (Stage 2+)
        (LOG_DARK, (0.6, 1.24, -0.5), (14.6, 0.52, 0.56), math.pi / 4 + 0.05, 0.015),
        (LOG, (-0.8, 1.02, -3.2), (13.6, 0.56, 0.60), -0.11, -0.014),
        (LOG_DARK, (-3.4, 1.62, 0.9), (13.4, 0.54, 0.58), math.pi / 2 - 0.12, -0.013),
        (LOG, (0.2, 0.92, 8.0), (10.4, 0.48, 0.52), 0.14, 0.010),
        (LOG_DARK, (-0.4, 0.94, -8.2), (10.2, 0.48, 0.52), -0.15, -0.010),
    ]
    limit = len(boughs) if full else 3
    for i, (mat, centre, half, yaw, pitch) in enumerate(boughs):
        if i < limit:
            _emit_box(b, 101, i, mat, 0, centre, half, yaw=yaw, pitch=pitch, grain=True, bottom=True)


def _add_floor_lattice(b):
    """Mid-layer cross-sticks bridging the hollow floor (Stage 2+)."""
    rng = deterministic(20201)
    for i in range(10):
        a = math.tau * (i + rng.uniform(-0.12, 0.12)) / 10 + 0.17
        offset = rng.uniform(-7.0, 7.0)
        cx = -math.sin(a) * offset
        cz = math.cos(a) * offset
        half_len = math.sqrt(max(18.0, 13.4 ** 2 - offset ** 2))
        cy = 2.04 + (i % 3) * 0.22 + rng.uniform(-0.04, 0.04)
        pitch = rng.uniform(-0.025, 0.025)
        mat = LOG if i % 2 == 0 else LOG_DARK
        _emit_box(b, 202, i, mat, 0, (cx, cy, cz), (half_len, 0.40, 0.44), yaw=a, pitch=pitch, grain=True, bottom=True)


def _course_specs():
    """Five stacked woven twig rings flaring outward like a real eagle aerie.

    Interior clear radius is >= 16.0 u at floor height (y = 3.55) and >= 17.2 u at the upper
    rim (y = 5.75), matching the circular NestResting Bed (R = 15.5 u) so Mother + Father
    with folded wings plus two young sleep with zero rim clipping.
    Each tuple: (course_idx, radius, base_y, count, half_thick, half_height, length_mult, droop_pitch).
    """
    return [
        (0, 13.5, 1.48, 18, 0.58, 0.56, 1.48, 0.04),
        (1, 15.2, 2.48, 20, 0.56, 0.55, 1.48, 0.05),
        (2, 16.8, 3.55, 22, 0.55, 0.55, 1.50, 0.05),
        (3, 17.6, 4.68, 22, 0.52, 0.54, 1.48, 0.06),
        (4, 18.1, 5.75, 18, 0.46, 0.46, 1.42, 0.07),
    ]


def _add_course(b, spec, fraction=1.0):
    course, R, base_y, count, thick, hy, lmult, pitch_span = spec
    rng = deterministic(30300 + course * 997)
    limit = max(1, int(round(count * fraction)))
    for k in range(count):
        a = math.tau * (k + 0.5 * (course % 2)) / count + rng.uniform(-0.04, 0.04)
        dip = -0.32 * max(0.0, math.cos(2 * a - 0.5)) if course >= 3 else 0.0
        r_var = R + rng.uniform(-0.18, 0.22)
        x, z = math.cos(a) * r_var, math.sin(a) * r_var
        length = math.tau * R / count * lmult / 2.0
        cy = base_y + dip + rng.uniform(-0.12, 0.12)
        yaw = -a + math.pi / 2 + rng.uniform(-0.10, 0.10)
        pitch = rng.uniform(-pitch_span, pitch_span)
        mat = LOG_DARK if (k + course) % 3 == 0 else LOG
        # Strict subset ordering: increasing `fraction` only adds slots, never drops or alters earlier ones.
        if (k * 7 + course * 3) % count < limit:
            _emit_box(b, 300 + course, k, mat, 0, (x, cy, z), (length, hy, thick),
                      yaw=yaw, pitch=pitch, grain=True, bottom=(course <= 1))


def _add_protruding_sticks(b, count_emit):
    """Organic slanted overhanging eagle-nest twigs woven out of the outer rim.

    Angled obliquely off-tangent (NOT radial clock-spokes) and bounded within R <= 19.2 u
    so overhanging twigs never impale an entity perched on an adjacent block (x = +/-24).
    """
    rng = deterministic(40409)
    # Irregular organic azimuths (avoiding rigid 12/3/6/9 o'clock symmetry & east guard perch at a ~ -0.32)
    base_angles = [0.28, 0.94, 1.68, 2.34, 2.98, 3.74, 4.38, 5.08]
    for i, base_a in enumerate(base_angles):
        a = base_a + rng.uniform(-0.10, 0.10)
        y = FLOOR + 0.65 + (i % 4) * 0.58 + rng.uniform(-0.10, 0.10)
        r_anchor = rng.uniform(16.4, 17.2)
        half_len = rng.uniform(2.3, 3.2)
        # Oblique woven angle: tilted 35..55 deg off tangent so tips jut naturally ~1.0..1.7 u past rim
        sgn = 1.0 if i % 2 == 0 else -1.0
        slant = sgn * rng.uniform(0.62, 0.95)
        yaw = -a + slant
        pitch = rng.uniform(0.08, 0.19)
        thick = rng.uniform(0.38, 0.46)
        # Center slightly outside the rim weave so one end anchors into the basket and the tip juts out
        cx = math.cos(a) * r_anchor + math.cos(a - slant) * 0.65
        cz = math.sin(a) * r_anchor + math.sin(a - slant) * 0.65
        mat = LOG if i % 2 == 0 else LOG_DARK
        if i < count_emit:
            _emit_box(b, 404, i, mat, 0, (cx, y, cz), (half_len, thick, thick),
                      yaw=yaw, pitch=pitch, grain=True, bottom=True)


def _add_floor_bedding(b, full=True):
    """Dished straw/moss/podzol mattress inside the 2x2 hollow (Stage 4 ~75%, Finished 100%).

    Pads tilt gently inward along their radial direction with distinct vertical offsets so
    they form a continuous shallow bowl with zero coplanar overlap.
    """
    rng = deterministic(50503)
    rings = [
        (0.0, 1, 3.8),
        (5.2, 6, 3.5),
        (10.0, 12, 3.2),
        (13.8, 16, 2.6),
    ]
    idx = 0
    for rad, cnt, half_w in rings:
        for k in range(cnt):
            a = (math.tau * k / cnt + rad * 0.13 + rng.uniform(-0.12, 0.12)) if cnt > 1 else 0.37
            cx = math.cos(a) * rad + (rng.uniform(-0.22, 0.22) if cnt > 1 else 0.0)
            cz = math.sin(a) * rad + (rng.uniform(-0.22, 0.22) if cnt > 1 else 0.0)
            r_norm = math.hypot(cx, cz) / 15.8
            top = FLOOR - 0.12 + 0.34 * (r_norm ** 2) + idx * 0.0085
            hy = 0.52
            mat = rng.choice((HAY, MOSS, PODZOL, PODZOL))
            yaw = -a + rng.uniform(-0.28, 0.28)
            pitch = (0.032 + 0.025 * r_norm + rng.uniform(0.0, 0.018)) if cnt > 1 else 0.018
            hx = half_w * rng.uniform(0.94, 1.08)
            hz = half_w * rng.uniform(0.90, 1.06)
            # Stage 4 lays ~75% of pads (strict subset of Finished; same mat & geometry!)
            emit = full or (rad <= 10.2) or (k % 2 == 0)
            if emit:
                _emit_box(b, 505, idx, mat, 0, (cx, top - hy, cz), (hx, hy, hz), yaw=yaw, pitch=pitch)
            idx += 1


def _add_lining_details(b, full=True):
    """Dry leaves (Stage 4 partial -> Finished full), fresh green sprigs, pale feathers, outer tufts."""
    rng_dry = deterministic(60601)
    n_dry = 40 if full else 24
    for i in range(40):
        a = rng_dry.uniform(0, math.tau)
        r = math.sqrt(rng_dry.uniform(0, 1)) * 14.4
        cx, cz = math.cos(a) * r, math.sin(a) * r
        r_norm = r / 15.8
        y = FLOOR + 0.14 + 0.28 * (r_norm ** 2) + i * 0.016
        mat = LEAF_DRY if i % 3 else LEAF_BIRCH
        hx, hz = rng_dry.uniform(1.1, 1.85), rng_dry.uniform(0.95, 1.45)
        yaw = rng_dry.uniform(0, math.pi)
        pitch = rng_dry.choice((-1.0, 1.0)) * rng_dry.uniform(0.025, 0.055)
        if i < n_dry:
            _emit_box(b, 606, i, mat, 0, (cx, y, cz), (hx, 0.10, hz), yaw=yaw, pitch=pitch)

    if not full:
        return

    # Fresh green oak sprigs tucked closely along the inner rim (signature eagle greenery lining)
    rng_green = deterministic(60707)
    for i in range(12):
        a = math.tau * (i + rng_green.uniform(-0.20, 0.20)) / 12 + 0.42
        r = rng_green.uniform(15.3, 16.7)
        y = FLOOR + 1.25 + rng_green.uniform(0.0, 1.10) + i * 0.022
        hx, hz = rng_green.uniform(1.2, 1.7), rng_green.uniform(0.9, 1.25)
        yaw = -a + rng_green.uniform(-0.40, 0.40)
        pitch = rng_green.uniform(-0.26, -0.09)
        _emit_box(b, 607, i, LEAF_FRESH, 0, (math.cos(a) * r, y, math.sin(a) * r),
                  (hx, 0.14, hz), yaw=yaw, pitch=pitch)

    # Pale feathers scattered naturally across all 4 quadrants (golden-angle spacing avoids linear clumps)
    rng_fea = deterministic(60811)
    golden = 2.399963229728653
    for i in range(9):
        a = i * golden + 0.65 + rng_fea.uniform(-0.28, 0.28)
        r = 2.2 + 8.8 * math.sqrt((i + 0.5) / 9.0) + rng_fea.uniform(-0.8, 0.8)
        y = FLOOR + 0.56 + i * 0.036
        sz = rng_fea.uniform(2.5, 3.6)
        yaw = rng_fea.uniform(0, math.tau)
        tilt = rng_fea.uniform(-0.16, 0.16)
        b.sprite(FEATHER, 0, (math.cos(a) * r, y, math.sin(a) * r), sz, yaw, tilt=tilt)

    # Sparse dry dead-bush tufts tucked into the outer rim weave (clear of +Z front view)
    rng_tuft = deterministic(60917)
    for i, base_a in enumerate((0.22, 0.78, 2.38, 3.02, 4.08, 5.22)):
        a = base_a + rng_tuft.uniform(-0.10, 0.10)
        r = rng_tuft.uniform(17.7, 18.1)
        _emit_tuft(b, 609, i, 0, math.cos(a) * r, math.sin(a) * r, FLOOR + 1.55 + (i % 2) * 0.30, 3.2, mat=DEAD_BUSH)


def build_stage(stage_id):
    """Build one stage prop: stage_id in (1, 2, 3, 4, 'finished').

    Every stage is a strict geometric subset of the next stage (0 dropped or shifted triangles).
    """
    name = 'predator_nest_large' if stage_id == 'finished' else f'predator_nest_large_stage_{stage_id}'
    p = Prop(name)
    b = wild.Builder(p, 9147)
    courses = _course_specs()

    # 1. Foundation heavy boughs (Stage 1: 3 crossed sticks; Stage 2+: all 8)
    _add_foundation(b, full=(stage_id != 1))

    # 2. Inner floor twig lattice (Stage 2+)
    if stage_id in (2, 3, 4, 'finished'):
        _add_floor_lattice(b)

    # 3. Stacked woven courses & slanted overhang sticks (monotonically increasing fractions)
    if stage_id == 2:
        _add_course(b, courses[0], 1.0)
        _add_course(b, courses[1], 0.65)
    elif stage_id == 3:
        _add_course(b, courses[0], 1.0)
        _add_course(b, courses[1], 1.0)
        _add_course(b, courses[2], 1.0)
        _add_course(b, courses[3], 0.55)
        _add_protruding_sticks(b, 4)
    elif stage_id == 4:
        _add_course(b, courses[0], 1.0)
        _add_course(b, courses[1], 1.0)
        _add_course(b, courses[2], 1.0)
        _add_course(b, courses[3], 1.0)
        _add_course(b, courses[4], 0.55)
        _add_protruding_sticks(b, 8)
        _add_floor_bedding(b, full=False)
        _add_lining_details(b, full=False)
    elif stage_id == 'finished':
        for spec in courses:
            _add_course(b, spec, 1.0)
        _add_protruding_sticks(b, 8)
        _add_floor_bedding(b, full=True)
        _add_lining_details(b, full=True)

    return p


def item_model_draft():
    """Draft item model matching large_wild_nest / predator_nest builtin/entity style."""
    return {
        'parent': 'minecraft:builtin/entity',
        'gui_light': 'front',
        'textures': {'particle': 'mcyukkuri:props/predator_nest'},
        'display': {
            'gui': {'rotation': [25, 225, 0], 'translation': [0, 0, 0], 'scale': [0.85, 0.85, 0.85]},
            'ground': {'translation': [0, 3, 0], 'scale': [0.25, 0.25, 0.25]},
            'fixed': {'scale': [0.4, 0.4, 0.4]},
            'thirdperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 3, 0], 'scale': [0.25, 0.25, 0.25]},
            'firstperson_righthand': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [0.3, 0.3, 0.3]},
        },
    }


def outputs():
    out = {}
    summary = {}
    for stage_id in (1, 2, 3, 4, 'finished'):
        prop = build_stage(stage_id)
        mesh = prop.mesh()
        mesh_bytes = dumps(mesh)
        bb_bytes = dumps(prop.bbmodel())
        if stage_id == 'finished':
            folder = ASSEMBLED / 'predator_nest_large'
            out[folder / 'predator_nest_large.mesh.json'] = mesh_bytes
            out[folder / 'predator_nest_large.bbmodel'] = bb_bytes
            out[folder / 'texture.png'] = prop.png()
            out[folder / 'item_model.draft.json'] = dumps(item_model_draft())
            key = 'predator_nest_large'
        else:
            folder = ASSEMBLED / 'frames'
            key = f'predator_nest_large_stage_{stage_id}'
            out[folder / f'{key}.mesh.json'] = mesh_bytes
            out[folder / f'{key}.bbmodel'] = bb_bytes
        summary[key] = {
            'triangles': prop.tri_count(),
            'bounds': [[round(a, 3), round(c, 3)] for a, c in mesh['bounds']],
            'sha256': hashlib.sha256(mesh_bytes).hexdigest(),
        }
    manifest = {
        'status': 'draft_pending_user_decision',
        'generator': 'standards/yukkuri-library/drafts/pred-nest-family/build.py',
        'footprint': '2x2 blocks (32 x 32 units), origin at shared corner, ground Y = 0',
        'floor_height_units': FLOOR,
        'stage_twig_mapping': {
            'stage_1': 'twigs 1..3 (3 crossed foundation boughs)',
            'stage_2': 'twigs 4..6 (lower twig ring & cross-braced hollow)',
            'stage_3': 'twigs 7..9 (raised woven bowl walls & slanted overhang sticks)',
            'stage_4': 'twigs 10..11 (nearly complete rim & initial bedding pad)',
            'finished': 'twig 12 (complete lined eagle aerie with green sprigs & feathers)',
        },
        'models': summary,
    }
    out[HERE / 'manifest.json'] = (json.dumps(manifest, ensure_ascii=False, indent=2) + '\n').encode('utf-8')
    return out, summary


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--check', action='store_true')
    args = ap.parse_args()
    out, summary = outputs()
    changed = [p for p, v in out.items() if not check_output(p, v)]
    if args.check:
        if changed:
            raise SystemExit('Large predator nest drafts differ: ' + ', '.join(p.relative_to(ROOT).as_posix() for p in changed))
        print('Large predator nest draft art matches.')
        return
    for p in changed:
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(out[p])
    print(f'Large predator nest draft art exported ({len(changed)} files written):')
    for k, info in summary.items():
        print(f'  {k}: {info["triangles"]} tris, bounds {info["bounds"]}')


if __name__ == '__main__':
    main()
