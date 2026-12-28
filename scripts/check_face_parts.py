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
  8. blush-shape     — blush is empty (0 px), the exact 7x3 (17 px) oval (L=[2,1,9,4], R=[1,1,8,4]) or the pallor strokes.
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
 20. catalog-schema  — expressions/parts/catalog.json obeys schema invariants (id, slot, files, fits, intensity, forbid, desc, open, frame_of).
 21. uncataloged-part — every preset slot pair/hash and every expressions/parts/*.png resolves to catalog.json.
 22. stale-catalog   — every stem in catalog.json exists on disk and in parts/index.json.
 23. part-fit        — every standard A-face's tags are covered by each used part's fits contract.
 24. part-intensity  — every standard A-face's intensity lies inside each used part's intensity range.
 25. part-forbidden  — no standard A-face tag hits a used part's forbid list.

Usage:
  python scripts/check_face_parts.py --check             # findings above scripts/face_parts_allow.json exit 1
  python scripts/check_face_parts.py --list              # print every finding
  python scripts/check_face_parts.py --write-baseline    # create or tighten baseline (only-down; refuses additions)
"""
import argparse
import json
import re
import sys
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / 'standards/yukkuri-library'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
ALLOW_PATH = Path(__file__).resolve().parent / 'face_parts_allow.json'

for _p in (Path(__file__).resolve().parent, LIB / 'tools'):
    if str(_p) not in sys.path:
        sys.path.insert(0, str(_p))
import face_palette as fp  # noqa: E402

# Animation pairs whose mouth legitimately animates between A and _b.
MOUTH_ANIMATED_PAIRS = frozenset({'yawn', 'winded_open', 'winded_heavy', 'winded_squeeze', 'broken_howl', 'broken_swim'})
# Pairs whose light swims in the eye.
EYE_ANIMATED_PAIRS = frozenset({'broken_swim'})

CATALOG_SLOTS = (
    ('eye', ('face_eye_left', 'face_eye_right')),
    ('brow', ('face_brow_left', 'face_brow_right')),
    ('blush', ('face_blush_left', 'face_blush_right')),
    ('tear', ('face_tear_left', 'face_tear_right')),
    ('mouth', ('face_mouth',)),
    ('effect', ('face_effect_mouth',)),
)
SLOT_ARITY = {slot: len(keys) for slot, keys in CATALOG_SLOTS}
PART_ID_RE = re.compile(r'^(eye|brow|mouth|blush|tear|effect)\.[a-z][a-z0-9_]*$')
NEVER_BASELINE = frozenset({
    'catalog-schema',
    'uncataloged-part',
    'stale-catalog',
    'part-fit',
    'part-intensity',
    'part-forbidden',
})
A_PART_KEYS = frozenset({'slot', 'files', 'fits', 'intensity', 'forbid', 'desc', 'open'})
B_PART_KEYS = frozenset({'slot', 'files', 'frame_of'})


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def load_catalog(lib):
    return read(Path(lib) / 'expressions/parts/catalog.json')


def catalog_bindings(catalog):
    """Map (slot, tuple(files)) -> part_id for valid catalog entries."""
    out = {}
    for pid, entry in catalog.get('parts', {}).items():
        if isinstance(entry, dict) and isinstance(entry.get('slot'), str) and isinstance(entry.get('files'), list):
            out.setdefault((entry['slot'], tuple(entry['files'])), pid)
    return out


def preset_slot_stems(preset):
    """Return {slot: tuple(stem, ...)} for a standard preset."""
    parts = preset['parts']
    return {slot: tuple(Path(parts[k]).stem for k in keys) for slot, keys in CATALOG_SLOTS}


def face_parts(root=ROOT):
    """Return {a_face_id: {slot: part_id}} for every standard A-face (B frames folded into A)."""
    lib = Path(root) / 'standards/yukkuri-library'
    index = read(lib / 'expressions/index.json')
    registry = read(lib / 'expressions/registry.json')['faces']
    bindings = catalog_bindings(load_catalog(lib))
    out = {}
    for fid, ref in sorted(index['presets'].items()):
        row = registry.get(fid, {})
        if row.get('kind') != 'standard' or 'frame_of' in row:
            continue
        preset = read(lib / ref)
        out[fid] = {slot: bindings.get((slot, stems)) for slot, stems in preset_slot_stems(preset).items()}
    return out


def _valid_tags(lib):
    """The meaning tags of the registry `families` (the vocabulary a part's `fits` names)."""
    return {tag for family in read(Path(lib) / 'expressions/registry.json')['families'].values() for tag in family['tags']}


def _check_catalog_and_meaning(lib, presets, registry, on_disk_stems, indexed_stems, add):
    cat_path = lib / 'expressions/parts/catalog.json'
    if not cat_path.is_file():
        add('catalog-schema', 'catalog.json', 'missing expressions/parts/catalog.json')
        return
    try:
        catalog = read(cat_path)
    except Exception as exc:
        add('catalog-schema', 'catalog.json', f'unreadable JSON: {exc}')
        return
    if not isinstance(catalog, dict) or catalog.get('format') != 1 or not isinstance(catalog.get('parts'), dict):
        add('catalog-schema', 'catalog.json', 'must be an object with format=1 and parts mapping')
        return

    parts = catalog['parts']
    valid_tags = _valid_tags(lib)
    bindings = {}
    schema_bad = set()
    catalog_stems = set()

    for pid, entry in sorted(parts.items()):
        errs = []
        if not isinstance(entry, dict):
            add('catalog-schema', pid, 'entry must be an object')
            schema_bad.add(pid)
            continue
        m = PART_ID_RE.match(pid)
        slot = entry.get('slot')
        if not m:
            errs.append(f'invalid part id {pid!r}')
        elif slot != m.group(1):
            errs.append(f'slot {slot!r} does not match id prefix {m.group(1)!r}')
        arity = SLOT_ARITY.get(slot)
        files = entry.get('files')
        if arity is None:
            errs.append(f'unknown slot {slot!r}')
        elif not isinstance(files, list) or len(files) != arity or not all(isinstance(s, str) and s for s in files):
            errs.append(f'files must be a list of {arity} non-empty stem(s)')
        else:
            bkey = (slot, tuple(files))
            if bkey in bindings:
                errs.append(f'duplicate (slot, files) binding already claimed by {bindings[bkey]}')
            else:
                bindings[bkey] = pid
            for stem in files:
                catalog_stems.add(stem)
                miss = [w for w, s in (('disk', on_disk_stems), ('parts/index.json', indexed_stems)) if stem not in s]
                if miss:
                    add('stale-catalog', pid, f'stem missing from {" and ".join(miss)}', part=stem)

        if 'frame_of' in entry:
            extra = sorted(set(entry) - B_PART_KEYS)
            if extra:
                errs.append(f'frame_of part must not carry {", ".join(extra)}')
            target_id = entry.get('frame_of')
            target = parts.get(target_id) if isinstance(target_id, str) else None
            if not isinstance(target, dict) or 'frame_of' in target:
                errs.append(f'frame_of {target_id!r} must reference an existing A-part')
            elif target.get('slot') != slot:
                errs.append(f'frame_of {target_id!r} has slot {target.get("slot")!r}, expected {slot!r}')
        else:
            extra = sorted(set(entry) - A_PART_KEYS)
            if extra:
                errs.append(f'unknown field(s): {", ".join(extra)}')
            if 'open' in entry and (slot != 'mouth' or not isinstance(entry['open'], bool)):
                errs.append('open must be a boolean on a mouth part')
            fits = entry.get('fits')
            if fits == '*':
                fits_set = None
            elif isinstance(fits, list) and fits and all(isinstance(t, str) for t in fits) and len(set(fits)) == len(fits):
                unknown = [t for t in fits if t not in valid_tags]
                if unknown:
                    errs.append(f'unknown fits tag(s): {", ".join(unknown)}')
                fits_set = set(fits)
            else:
                errs.append('fits must be "*" or a non-empty list of distinct tag ids')
                fits_set = set()
            intens = entry.get('intensity')
            if (not isinstance(intens, list) or len(intens) != 2
                    or any(isinstance(v, bool) or not isinstance(v, int) for v in intens)
                    or not (0 <= intens[0] <= intens[1] <= 4)):
                errs.append(f'intensity {intens!r} must be [lo, hi] ints in 0..4 with lo <= hi')
            if 'forbid' in entry:
                forbid = entry['forbid']
                if not isinstance(forbid, list) or not all(isinstance(t, str) for t in forbid) or len(set(forbid)) != len(forbid):
                    errs.append('forbid must be a list of distinct tag ids')
                else:
                    unknown = [t for t in forbid if t not in valid_tags]
                    if unknown:
                        errs.append(f'unknown forbid tag(s): {", ".join(unknown)}')
                    if fits_set is not None:
                        overlap = sorted(set(forbid) & fits_set)
                        if overlap:
                            errs.append(f'forbid overlaps fits: {", ".join(overlap)}')
            desc = entry.get('desc')
            if not isinstance(desc, str) or not desc.strip():
                errs.append('desc must be a non-empty string')

        if errs:
            add('catalog-schema', pid, '; '.join(errs))
            schema_bad.add(pid)

    # Every on-disk PNG stem must appear in catalog.json
    for stem in sorted(on_disk_stems - catalog_stems):
        add('uncataloged-part', f'disk:{stem}', 'PNG in expressions/parts/ not listed in catalog.json', part=stem)

    # Check every standard preset slot binding (A and B frames) and meaning contracts (A frames)
    for fid, preset in sorted(presets.items()):
        row = registry.get(fid, {})
        is_a = row.get('kind') == 'standard' and 'frame_of' not in row
        face_tags = row.get('tags') if is_a else None
        face_intensity = row.get('intensity') if is_a else None

        for slot, stems in preset_slot_stems(preset).items():
            pid = bindings.get((slot, stems))
            if pid is None:
                stub = json.dumps({
                    f'{slot}.<name>': {'slot': slot, 'files': list(stems), 'fits': [], 'intensity': [0, 4], 'desc': ''}
                }, ensure_ascii=False)
                add('uncataloged-part', f'{fid}:{slot}', 'not in expressions/parts/catalog.json',
                    part='/'.join(stems), hint=f'  add to expressions/parts/catalog.json: {stub}')
                continue
            if not is_a or face_tags is None or face_intensity is None or pid in schema_bad:
                continue

            entry = parts[pid]
            if 'frame_of' in entry:
                ref_id = entry['frame_of']
                if ref_id in schema_bad or ref_id not in parts:
                    continue
                entry = parts[ref_id]

            hint = (f'  to reuse {pid} on {fid}, extend its fits/intensity in expressions/parts/catalog.json, '
                    f'run scripts/face_part_impact.py {fid} and attach the before/after page')
            fits = entry['fits']
            if fits != '*':
                missing = [t for t in face_tags if t not in fits]
                if missing:
                    add('part-fit', f'{fid}:{slot}',
                        f"face tags [{', '.join(face_tags)}] not in part fits [{', '.join(fits)}] (missing: {', '.join(missing)})",
                        part=pid, hint=hint)
            forbid = entry.get('forbid') or []
            if forbid:
                hit = [t for t in face_tags if t in forbid]
                if hit:
                    tag_word = f'tag {hit[0]} is' if len(hit) == 1 else f"tags [{', '.join(hit)}] are"
                    add('part-forbidden', f'{fid}:{slot}',
                        f"face {tag_word} forbidden by the part (forbid [{', '.join(forbid)}])",
                        part=pid, hint=hint)
            lo, hi = entry['intensity']
            if not (lo <= face_intensity <= hi):
                add('part-intensity', f'{fid}:{slot}',
                    f'face intensity {face_intensity} outside part range [{lo}, {hi}]',
                    part=pid, hint=hint)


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
    root = Path(root)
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

    def add(rule, subject, detail, *, part=None, hint=None):
        f = dict(rule=rule, subject=subject, detail=detail)
        if part is not None:
            f['part'] = part
        if hint is not None:
            f['hint'] = hint
        findings.append(f)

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
        for side, pts, expected_box, pallor_box in (('left', cl_pts, fp.BLUSH_LEFT_BBOX, fp.PALLOR_LEFT_BBOX),
                                                    ('right', cr_pts, fp.BLUSH_RIGHT_BBOX, fp.PALLOR_RIGHT_BBOX)):
            if pts:
                bb = bbox_of(pts)
                if (len(pts), bb) not in ((fp.BLUSH_PIXEL_COUNT, expected_box), (fp.PALLOR_PIXEL_COUNT, pallor_box)):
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
        fixed_slots = ['face_brow_left', 'face_brow_right', 'face_blush_left', 'face_blush_right']
        if base_id not in EYE_ANIMATED_PAIRS:
            fixed_slots += ['face_eye_left', 'face_eye_right']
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

    # Catalog integrity and face-part meaning gate (never baselineable)
    _check_catalog_and_meaning(
        lib, presets, registry,
        {Path(rel).stem for rel in on_disk},
        {Path(rel).stem for rel in indexed},
        add,
    )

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
    if f.get('part'):
        return f"{f['rule']}|{f['subject']}|{f['part']}"
    return f"{f['rule']}|{f['subject']}"


def format_finding(f):
    if f.get('part'):
        return f"{f['rule']} {f['subject']} [{f['part']}]: {f['detail']}"
    return f"{f['rule']} {f['subject']}: {f['detail']}"


def is_allowed(f, allowed):
    return f['rule'] not in NEVER_BASELINE and finding_key(f) in allowed


def problems(root=ROOT):
    """Return list of human-readable failure strings for findings above scripts/face_parts_allow.json."""
    root = Path(root)
    findings = run(root)
    allow_path = root / 'scripts/face_parts_allow.json'
    allowed = set(read(allow_path)['allow']) if allow_path.is_file() else set()
    return [format_finding(f) for f in findings if not is_allowed(f, allowed)]


def main(argv=None, root=ROOT):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    mode = ap.add_mutually_exclusive_group(required=True)
    mode.add_argument('--check', action='store_true')
    mode.add_argument('--list', action='store_true')
    mode.add_argument('--write-baseline', action='store_true')
    args = ap.parse_args(argv)

    root = Path(root)
    allow_path = ALLOW_PATH if root == ROOT else root / 'scripts/face_parts_allow.json'
    findings = run(root)
    allowed = set(read(allow_path)['allow']) if allow_path.is_file() else set()

    if args.list:
        for f in sorted(findings, key=lambda x: (x['rule'], x['subject'], x.get('part', ''))):
            subj = f"{f['subject']} [{f['part']}]" if f.get('part') else f['subject']
            print(f"{f['rule']:22} {subj:46} {f['detail']}")
        print(f'{len(findings)} finding(s)')
        return 0

    keys = sorted({finding_key(f) for f in findings})
    if args.write_baseline:
        blocked = [finding_key(f) for f in findings if f['rule'] in NEVER_BASELINE]
        if blocked:
            print('refusing to baseline catalog/meaning findings (never baselineable):')
            for key in sorted(set(blocked)):
                print('  ' + key)
            return 1
        added = [k for k in keys if k not in allowed]
        if allow_path.is_file() and added:
            print('refusing to add new findings to the baseline (only-down); fix them instead:')
            for key in added:
                print('  ' + key)
            return 1
        allow_path.parent.mkdir(parents=True, exist_ok=True)
        allow_path.write_text(json.dumps(dict(
            note='Existing face-part deviations recorded when scripts/check_face_parts.py landed; only ever shrinks (only-down).',
            allow=keys), indent=1, ensure_ascii=False) + '\n', encoding='utf-8', newline='\n')
        print(f'baseline: {len(keys)} entr(ies), {len(allowed - set(keys))} removed')
        return 0

    new = [f for f in findings if not is_allowed(f, allowed)]
    ordered = sorted(new, key=lambda x: (x['subject'].split(':', 1)[0], x['subject'], x['rule'], x.get('part', '')))
    cur_face = None
    face_hints = []
    for f in ordered:
        face = f['subject'].split(':', 1)[0]
        if cur_face is not None and face != cur_face:
            for h in face_hints:
                print(h)
            face_hints = []
        cur_face = face
        print(f'FAIL {format_finding(f)}')
        if f.get('hint') and f['hint'] not in face_hints:
            face_hints.append(f['hint'])
    for h in face_hints:
        print(h)
    stale = {k for k in allowed if k.split('|', 1)[0] not in NEVER_BASELINE} - set(keys)
    if stale:
        print(f'{len(stale)} baseline entr(ies) fixed; tighten with --write-baseline')
    print(f'face parts: {len(findings)} finding(s), {len(new)} above baseline')
    return 1 if new else 0


if __name__ == '__main__':
    sys.exit(main())
