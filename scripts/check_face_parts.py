#!/usr/bin/env python3
"""Read-only lint: enforce the unified face-part standard from standards/yukkuri-library/tools/face_palette.py.

Checks every standard preset in standards/yukkuri-library/expressions/presets/ (plus orphan part PNGs and
non-standard runtime faces for binary cutout alpha):
  1. partial-alpha   — every pixel in every face part and non-standard runtime face slot has alpha in {0, 255}
                       (Minecraft RenderType.entityCutoutNoCull discards < 26 and draws >= 26 at 100% solid).
  2. palette         — opaque pixels in each slot belong to face_palette.ALLOWED_SLOT_COLORS[slot].
  3. brow-weight     — brow stroke is 1 px (zero 2x2 opaque blocks).
  4. brow-band       — brow pixels sit in the bangs-clear lower band y in [2, 5] on 17x6 tiles.
  5. brow-mirror     — face_brow_right is the horizontal mirror of face_brow_left.
  6. brow-offset     — no geometry_offsets on brow slots.
  7. brow-tier-mix   — left and right brows share a single canonical tier colour (calm or strong).
  8. blush-shape     — blush is empty (0 px) or the exact 7x3 (17 px) oval (L=[2,1,9,4], R=[1,1,8,4]).
  9. blush-mirror    — face_blush_right is the horizontal mirror of face_blush_left.
 10. blush-offset    — no geometry_offsets on blush slots.
 11. mouth-grid      — face_mouth source tile is 14x12 (forbids 28x24 half-weight parts).
 12. mouth-weight    — single-colour closed mouth lines are 1 px (zero 2x2 opaque blocks).
 13. mouth-offset    — no geometry_offsets scale != [1, 1, 1] on face_mouth.
 14. eye-colors      — eye parts use at most 6 unique opaque colours (blocks multi-step gradients).
 15. eye-mirror      — single-colour closed/squeezed eye pairs are either identical (symmetric arc) or L/R mirrored.
 16. eye-offset      — no geometry_offsets scale != [1, 1, 1] on eyes.
 16b. eye-large-tier — sparkle / pin_cry / tongue_cry / dry_dead eyes are 11x11 with a full 1 px #48352e outline.
 17. ab-parity       — A / _b animation pairs match on non-animated slots (brow, blush, eyes; plus mouth except yawn).
 18. orphan-part     — no unreferenced PNGs in expressions/parts/ and parts/index.json stays in sync.
 19. species-brow    — runtime neutral/angry atlases for the 8 hair-palette species match SPECIES_BROWS Option A.

Usage:
  python scripts/check_face_parts.py --check             # findings above scripts/face_parts_allow.json exit 1
  python scripts/check_face_parts.py --list              # print every finding
  python scripts/check_face_parts.py --write-baseline    # create or tighten baseline (only-down; refuses additions)
"""
import argparse
import json
import sys
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / 'standards/yukkuri-library'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
ALLOW_PATH = Path(__file__).resolve().parent / 'face_parts_allow.json'

sys.path.insert(0, str(LIB / 'tools'))
import face_palette as fp  # noqa: E402

# Animation pairs whose mouth legitimately animates between A and _b.
MOUTH_ANIMATED_PAIRS = frozenset({'yawn'})


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def count_2x2_blocks(im):
    w, h = im.size
    px = im.load()
    blocks = 0
    for y in range(h - 1):
        for x in range(w - 1):
            if px[x, y][3] and px[x + 1, y][3] and px[x, y + 1][3] and px[x + 1, y + 1][3]:
                blocks += 1
    return blocks


def count_l_corners(im):
    w, h = im.size
    px = im.load()
    corners = 0
    for y in range(h - 1):
        for x in range(w - 1):
            n = sum(1 for dx, dy in ((0, 0), (1, 0), (0, 1), (1, 1)) if px[x + dx, y + dy][3])
            if n == 3:
                corners += 1
    return corners


def opaque_pixels(im):
    w, h = im.size
    px = im.load()
    pts = []
    cols = set()
    partial = 0
    for y in range(h):
        for x in range(w):
            c = px[x, y]
            if c[3] == 0:
                continue
            if c[3] != 255:
                partial += 1
            pts.append((x, y))
            cols.add(c)
    return pts, cols, partial


def bbox_of(pts):
    if not pts:
        return None
    xs = [p[0] for p in pts]
    ys = [p[1] for p in pts]
    return (min(xs), min(ys), max(xs) + 1, max(ys) + 1)


def hex_rgba(c):
    return f'#{c[0]:02x}{c[1]:02x}{c[2]:02x}' + (f'@{c[3]}' if c[3] < 255 else '')


def model_face_boxes(model, size):
    verts = model['vertices']
    out = {}
    for p in model.get('parts', []):
        if not p['name'].startswith('face_'):
            continue
        v = verts[p['start'] * 8:(p['start'] + p['count']) * 8]
        front = [v[k:k + 8] for k in range(0, len(v), 8) if v[k + 7] < -0.5]
        if not front:
            continue
        out[p['name']] = tuple(round(fn([pt[c] for pt in front]) * size)
                               for c, fn in ((3, min), (4, min), (3, max), (4, max)))
    return out


def run(root=ROOT):
    lib = root / 'standards/yukkuri-library'
    assets = root / 'src/main/resources/assets/mcyukkuri'
    index = read(lib / 'expressions/index.json')
    registry = read(lib / 'expressions/registry.json')['faces']
    presets = {fid: read(lib / ref) for fid, ref in sorted(index['presets'].items())}

    img_cache = {}

    def load(rel):
        if rel not in img_cache:
            img_cache[rel] = Image.open(lib / rel).convert('RGBA')
        return img_cache[rel]

    findings = []

    def add(rule, subject, detail):
        findings.append(dict(rule=rule, subject=subject, detail=detail))

    referenced_parts = set()

    for fid, preset in presets.items():
        parts = preset['parts']
        offsets = preset.get('geometry_offsets', {})
        referenced_parts.update(parts.values())

        # Per-slot pixel checks
        slot_data = {}
        for slot, rel in sorted(parts.items()):
            im = load(rel)
            pts, cols, partial = opaque_pixels(im)
            slot_data[slot] = (im, pts, cols, partial)
            if partial:
                add('partial-alpha', f'{fid}:{slot}', f'{partial} partial-alpha pixel(s) in {Path(rel).stem[:10]}')
            allowed = fp.ALLOWED_SLOT_COLORS.get(slot)
            if allowed is not None:
                bad = sorted(c for c in cols if c not in allowed)
                if bad:
                    add('palette', f'{fid}:{slot}', f'off-palette {", ".join(hex_rgba(c) for c in bad[:4])}')

        # Brows
        bl_im, bl_pts, bl_cols, _ = slot_data['face_brow_left']
        br_im, br_pts, br_cols, _ = slot_data['face_brow_right']
        if bl_im.size != fp.SLOT_SIZES['face_brow_left'] or br_im.size != fp.SLOT_SIZES['face_brow_right']:
            add('brow-size', fid, f'unexpected brow tile size {bl_im.size}/{br_im.size}')
        if count_2x2_blocks(bl_im) > 0 or count_2x2_blocks(br_im) > 0:
            add('brow-weight', fid, f'brow has 2x2 blocks ({count_2x2_blocks(bl_im)}/{count_2x2_blocks(br_im)})')
        for side, pts in (('left', bl_pts), ('right', br_pts)):
            if pts:
                ys = [y for _, y in pts]
                if min(ys) < fp.BROW_CLEAR_Y_MIN or max(ys) > fp.BROW_CLEAR_Y_MAX:
                    add('brow-band', f'{fid}:face_brow_{side}', f'y range [{min(ys)}, {max(ys)}] outside [{fp.BROW_CLEAR_Y_MIN}, {fp.BROW_CLEAR_Y_MAX}]')
        if bl_im.tobytes() != fp.mirror_lr(br_im).tobytes():
            add('brow-mirror', fid, 'face_brow_right is not horizontal mirror of face_brow_left')
        if len(bl_cols | br_cols) > 1:
            add('brow-tier-mix', fid, f'multiple brow inks {", ".join(hex_rgba(c) for c in sorted(bl_cols | br_cols))}')
        for slot in ('face_brow_left', 'face_brow_right'):
            if slot in offsets and offsets[slot]:
                add('brow-offset', f'{fid}:{slot}', f'unexpected brow geometry_offsets {offsets[slot]}')

        # Blush
        cl_im, cl_pts, _, _ = slot_data['face_blush_left']
        cr_im, cr_pts, _, _ = slot_data['face_blush_right']
        for side, pts, expected_box in (('left', cl_pts, fp.BLUSH_LEFT_BBOX), ('right', cr_pts, fp.BLUSH_RIGHT_BBOX)):
            if pts:
                bb = bbox_of(pts)
                if len(pts) != fp.BLUSH_PIXEL_COUNT or bb != expected_box:
                    add('blush-shape', f'{fid}:face_blush_{side}', f'{len(pts)} px bbox={bb}, expected {fp.BLUSH_PIXEL_COUNT} px {expected_box}')
        if cl_im.tobytes() != fp.mirror_lr(cr_im).tobytes():
            add('blush-mirror', fid, 'face_blush_right is not horizontal mirror of face_blush_left')
        for slot in ('face_blush_left', 'face_blush_right'):
            if slot in offsets and offsets[slot]:
                add('blush-offset', f'{fid}:{slot}', f'unexpected blush geometry_offsets {offsets[slot]}')

        # Mouth
        m_im, m_pts, m_cols, _ = slot_data['face_mouth']
        if m_im.size != fp.SLOT_SIZES['face_mouth']:
            add('mouth-grid', fid, f'mouth size {m_im.size}, expected {fp.SLOT_SIZES["face_mouth"]}')
        if len(m_cols) == 1 and (count_2x2_blocks(m_im) > 0 or count_l_corners(m_im) > 4):
            add('mouth-weight', fid,
                f'single-colour closed mouth is thickened ({count_2x2_blocks(m_im)} 2x2, {count_l_corners(m_im)} L-corners)')
        m_scale = offsets.get('face_mouth', {}).get('scale')
        if m_scale is not None and list(m_scale) != [1, 1, 1]:
            add('mouth-offset', fid, f'mouth geometry_offsets scale={m_scale}')

        # Eyes
        el_im, _, el_cols, _ = slot_data['face_eye_left']
        er_im, _, er_cols, _ = slot_data['face_eye_right']
        for side, cols in (('left', el_cols), ('right', er_cols)):
            if len(cols) > fp.MAX_OPEN_EYE_COLORS:
                add('eye-colors', f'{fid}:face_eye_{side}', f'{len(cols)} unique colours > {fp.MAX_OPEN_EYE_COLORS}')
        if len(el_cols) == 1 and len(er_cols) == 1:
            if el_im.tobytes() != er_im.tobytes() and el_im.tobytes() != fp.mirror_lr(er_im).tobytes():
                add('eye-mirror', fid, 'closed/squeezed eye pair is neither identical nor L/R mirrored')
        if fid in fp.LARGE_EYE_FACES:
            for side, im, pts in (('left', el_im, slot_data['face_eye_left'][1]), ('right', er_im, slot_data['face_eye_right'][1])):
                bb = bbox_of(pts)
                if bb is None or (bb[2] - bb[0], bb[3] - bb[1]) != fp.LARGE_EYE_SIZE:
                    add('eye-large-tier', f'{fid}:face_eye_{side}', f'large eye bbox {bb}, expected {fp.LARGE_EYE_SIZE[0]}x{fp.LARGE_EYE_SIZE[1]}')
                    continue
                opaque = set(pts)
                loose = sum(1 for x, y in pts if im.getpixel((x, y)) != fp.INK
                            and any((x + dx, y + dy) not in opaque for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))))
                if loose:
                    add('eye-large-tier', f'{fid}:face_eye_{side}', f'{loose} outline px are not #48352e')
        for slot in ('face_eye_left', 'face_eye_right'):
            e_scale = offsets.get(slot, {}).get('scale')
            if e_scale is not None and list(e_scale) != [1, 1, 1]:
                add('eye-offset', f'{fid}:{slot}', f'eye geometry_offsets scale={e_scale}')

    # A / _b animation parity
    for fid, row in sorted(registry.items()):
        if 'frame_of' not in row:
            continue
        base_id = row['frame_of']
        if base_id not in presets or fid not in presets:
            continue
        pa, pb = presets[base_id], presets[fid]
        oa, ob = pa.get('geometry_offsets', {}), pb.get('geometry_offsets', {})
        fixed_slots = ['face_brow_left', 'face_brow_right', 'face_blush_left', 'face_blush_right',
                       'face_eye_left', 'face_eye_right']
        if base_id not in MOUTH_ANIMATED_PAIRS:
            fixed_slots.append('face_mouth')
        for slot in fixed_slots:
            if pa['parts'][slot] != pb['parts'][slot] or oa.get(slot) != ob.get(slot):
                add('ab-parity', f'{fid}:{slot}', f'differs from A frame {base_id}')

    # Orphan part files in expressions/parts/
    parts_dir = lib / 'expressions/parts'
    on_disk = {'expressions/parts/' + p.name for p in sorted(parts_dir.glob('*.png'))}
    for rel in sorted(on_disk - referenced_parts):
        add('orphan-part', Path(rel).stem, f'unreferenced PNG {rel}')
    parts_index = read(parts_dir / 'index.json')
    indexed = {v['path'] for v in parts_index.values()}
    for rel in sorted(on_disk ^ indexed):
        add('orphan-part', Path(rel).stem, f'parts/index.json mismatch for {rel}')

    # Non-standard runtime faces: binary alpha on all 10 face slots
    model_cache = {}
    for fid, row in sorted(registry.items()):
        if row['kind'] == 'standard':
            continue
        models = row.get('models', ['reimu'])
        target_model = 'reimu' if 'reimu' in models else models[0]
        tex_path = assets / 'textures/entity' / target_model / f'{fid}.png'
        if not tex_path.is_file():
            continue
        if target_model not in model_cache:
            m = read(assets / 'yukkuri' / f'{target_model}.json')
            model_cache[target_model] = (m, model_face_boxes(m, m.get('texture_size', 256)))
        _, boxes = model_cache[target_model]
        with Image.open(tex_path) as atlas:
            rgba = atlas.convert('RGBA')
            for slot, box in sorted(boxes.items()):
                crop = rgba.crop(box)
                _, _, partial = opaque_pixels(crop)
                if partial:
                    add('runtime-partial-alpha', f'{target_model}/{fid}:{slot}', f'{partial} partial-alpha pixel(s)')

    # Per-species Option A brow colour check on the 8 base hair-palette species
    for species, expected in sorted(fp.SPECIES_BROWS.items()):
        for fid, tier in (('neutral', 'calm'), ('angry', 'strong')):
            tex_path = assets / 'textures/entity' / species / f'{fid}.png'
            if not tex_path.is_file():
                continue
            with Image.open(tex_path) as atlas:
                rgba = atlas.convert('RGBA')
                cols = set()
                for box in fp.BROW_BOXES:
                    _, cset, _ = opaque_pixels(rgba.crop(box))
                    cols |= cset
            want = expected[tier]
            if cols != {want}:
                got = ', '.join(hex_rgba(c) for c in sorted(cols)) or 'empty'
                add('species-brow', f'{species}/{fid}', f'got {got}, expected {hex_rgba(want)} ({tier})')

    return findings


def finding_key(f):
    return f"{f['rule']}|{f['subject']}"


def problems(root=ROOT):
    """Return list of human-readable failure strings for findings above scripts/face_parts_allow.json."""
    findings = run(root)
    allow_path = root / 'scripts/face_parts_allow.json'
    allowed = set(read(allow_path)['allow']) if allow_path.is_file() else set()
    return [f"{f['rule']} {f['subject']}: {f['detail']}" for f in findings if finding_key(f) not in allowed]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = ap.add_mutually_exclusive_group(required=True)
    mode.add_argument('--check', action='store_true')
    mode.add_argument('--list', action='store_true')
    mode.add_argument('--write-baseline', action='store_true')
    args = ap.parse_args(argv)

    findings = run()
    allowed = set(read(ALLOW_PATH)['allow']) if ALLOW_PATH.is_file() else set()

    if args.list:
        for f in sorted(findings, key=lambda x: (x['rule'], x['subject'])):
            print(f"{f['rule']:22} {f['subject']:38} {f['detail']}")
        print(f'{len(findings)} finding(s)')
        return 0

    keys = sorted({finding_key(f) for f in findings})
    if args.write_baseline:
        added = [k for k in keys if k not in allowed]
        if ALLOW_PATH.is_file() and added:
            print('refusing to add new findings to the baseline (only-down); fix them instead:')
            for key in added:
                print('  ' + key)
            return 1
        ALLOW_PATH.write_text(json.dumps(dict(
            note='Existing face-part deviations recorded when scripts/check_face_parts.py landed; only ever shrinks (only-down).',
            allow=keys), indent=1, ensure_ascii=False) + '\n', encoding='utf-8', newline='\n')
        print(f'baseline: {len(keys)} entr(ies), {len(allowed - set(keys))} removed')
        return 0

    new = [f for f in findings if finding_key(f) not in allowed]
    for f in sorted(new, key=lambda x: (x['rule'], x['subject'])):
        print(f"FAIL {f['rule']} {f['subject']}: {f['detail']}")
    stale = allowed - set(keys)
    if stale:
        print(f'{len(stale)} baseline entr(ies) fixed; tighten with --write-baseline')
    print(f'face parts: {len(findings)} finding(s), {len(new)} above baseline')
    return 1 if new else 0


if __name__ == '__main__':
    sys.exit(main())
