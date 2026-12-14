#!/usr/bin/env python3
"""Negative-control unit tests for scripts/check_face_parts.py and face_palette.py."""
import contextlib
import io
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / 'scripts'), str(ROOT / 'standards/yukkuri-library/tools')]
import check_face_parts as cfp  # noqa: E402
import face_palette as fp  # noqa: E402
import presentation_fit as pf  # noqa: E402


def make_clean_fixture(base: Path):
    """Build a minimal valid repository tree with 2 standard presets (a clean pair) and 1 species atlas."""
    lib = base / 'standards/yukkuri-library'
    parts_dir = lib / 'expressions/parts'
    presets_dir = lib / 'expressions/presets'
    parts_dir.mkdir(parents=True)
    presets_dir.mkdir(parents=True)

    parts_index = {}

    def save_part(im):
        rel, data = fp.encode_part(im)
        path = lib / rel
        path.write_bytes(data)
        parts_index[Path(rel).stem] = {'path': rel, 'size': list(im.size), 'sha256': '0' * 64}
        return rel

    brow_l = fp.draw_grid([
        '.................',
        '.................',
        '.................',
        '.......QQQ.......',
        '.....QQ...QQ.....',
        '.................',
    ])
    brow_r = fp.mirror_lr(brow_l)
    eye = fp.draw_grid([
        '...............',
        '...............',
        '......AAA......',
        '.....BBCCA.....',
        '....BBBBCCA....',
        '...ABBBBCCCA...',
        '...ACBBCCCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCCCA...',
        '....ACCCCDA....',
        '.....EEEEA.....',
        '......AAA......',
    ])
    blush_l = fp.draw_grid([
        '..........',
        '...AAAAA..',
        '..AAAAAAA.',
        '...AAAAA..',
        '..........',
        '..........',
    ], {'A': fp.BLUSH_NORMAL})
    blush_r = fp.mirror_lr(blush_l)
    mouth = fp.draw_grid([
        '..............',
        '..............',
        '....W....W....',
        '.....SSSSW....',
        '.....WWWW.....',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
        '..............',
    ])
    tear_empty = Image.new('RGBA', (15, 16), (0, 0, 0, 0))
    tear_b = fp.draw_grid([
        '...............',
        '...............',
        '...............',
        '...............',
        '....OBBBBO.....',
        '...OUUUUUUO....',
        '....OOOOOO.....',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
        '...............',
    ])
    tear_b_r = fp.mirror_lr(tear_b)
    eff_empty = Image.new('RGBA', (14, 11), (0, 0, 0, 0))

    p_brow_l = save_part(brow_l)
    p_brow_r = save_part(brow_r)
    p_eye = save_part(eye)
    p_blush_l = save_part(blush_l)
    p_blush_r = save_part(blush_r)
    p_mouth = save_part(mouth)
    p_tear0 = save_part(tear_empty)
    p_tear_b_l = save_part(tear_b)
    p_tear_b_r = save_part(tear_b_r)
    p_eff0 = save_part(eff_empty)

    base_parts = {
        'face_brow_left': p_brow_l,
        'face_brow_right': p_brow_r,
        'face_eye_left': p_eye,
        'face_eye_right': p_eye,
        'face_blush_left': p_blush_l,
        'face_blush_right': p_blush_r,
        'face_mouth': p_mouth,
        'face_tear_left': p_tear0,
        'face_tear_right': p_tear0,
        'face_effect_mouth': p_eff0,
    }
    b_parts = dict(base_parts, face_tear_left=p_tear_b_l, face_tear_right=p_tear_b_r)

    (presets_dir / 'neutral.json').write_text(json.dumps({'id': 'neutral', 'parts': base_parts}), encoding='utf-8')
    (presets_dir / 'neutral_b.json').write_text(json.dumps({'id': 'neutral_b', 'parts': b_parts}), encoding='utf-8')
    (lib / 'expressions/index.json').write_text(json.dumps({
        'presets': {'neutral': 'expressions/presets/neutral.json', 'neutral_b': 'expressions/presets/neutral_b.json'}
    }), encoding='utf-8')
    (lib / 'expressions/registry.json').write_text(json.dumps({
        'faces': {
            'neutral': {'kind': 'standard', 'family': 'neutral', 'tags': ['plain'], 'intensity': 0, 'frame_ticks': [20, 10]},
            'neutral_b': {'kind': 'standard', 'frame_of': 'neutral'},
        }
    }), encoding='utf-8')
    (parts_dir / 'index.json').write_text(json.dumps(parts_index), encoding='utf-8')
    (parts_dir / 'catalog.json').write_text(json.dumps({
        'format': 1,
        'note': 'fixture catalog',
        'parts': {
            'blush.normal': {'slot': 'blush', 'files': [Path(p_blush_l).stem, Path(p_blush_r).stem], 'fits': '*', 'intensity': [0, 4], 'desc': 'peach blush'},
            'brow.calm': {'slot': 'brow', 'files': [Path(p_brow_l).stem, Path(p_brow_r).stem], 'fits': ['plain'], 'intensity': [0, 0], 'desc': 'calm brow'},
            'effect.none': {'slot': 'effect', 'files': [Path(p_eff0).stem], 'fits': '*', 'intensity': [0, 4], 'desc': 'empty effect'},
            'eye.open': {'slot': 'eye', 'files': [Path(p_eye).stem, Path(p_eye).stem], 'fits': '*', 'intensity': [0, 4], 'desc': 'open eye'},
            'mouth.neutral': {'slot': 'mouth', 'files': [Path(p_mouth).stem], 'fits': ['plain'], 'intensity': [0, 0], 'desc': 'neutral mouth'},
            'tear.none': {'slot': 'tear', 'files': [Path(p_tear0).stem, Path(p_tear0).stem], 'fits': '*', 'intensity': [0, 4], 'desc': 'empty tear'},
            'tear.none_flow_b': {'slot': 'tear', 'files': [Path(p_tear_b_l).stem, Path(p_tear_b_r).stem], 'frame_of': 'tear.none'},
        },
    }), encoding='utf-8')

    # Add clean reimu neutral atlas matching Option A calm brow
    tex_dir = base / 'src/main/resources/assets/mcyukkuri/textures/entity/reimu'
    tex_dir.mkdir(parents=True)
    atlas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    atlas.paste(brow_l, (102, 0))
    atlas.paste(brow_r, (102, 6))
    atlas = fp.recolor_brows(atlas, 'reimu')
    atlas.save(tex_dir / 'neutral.png')
    return lib, parts_index


def copy_repo_expressions(base: Path):
    """Copy the real expressions/ tree, emotions.json, and face_parts_allow.json into a temp root."""
    src_lib = ROOT / 'standards/yukkuri-library'
    dst_lib = base / 'standards/yukkuri-library'
    shutil.copytree(src_lib / 'expressions', dst_lib / 'expressions')
    (dst_lib / 'presentation').mkdir(parents=True)
    shutil.copy2(src_lib / 'presentation/emotions.json', dst_lib / 'presentation/emotions.json')
    (base / 'scripts').mkdir(parents=True)
    shutil.copy2(ROOT / 'scripts/face_parts_allow.json', base / 'scripts/face_parts_allow.json')
    return dst_lib


class FacePartsCheckTests(unittest.TestCase):
    def test_clean_fixture_passes(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            make_clean_fixture(base)
            self.assertEqual(cfp.run(base), [])

    def test_detects_partial_alpha_and_off_palette(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib, _ = make_clean_fixture(base)
            p = json.loads((lib / 'expressions/presets/neutral.json').read_text(encoding='utf-8'))
            tear_path = lib / p['parts']['face_tear_left']
            im = Image.open(tear_path).convert('RGBA')
            im.putpixel((5, 5), (151, 186, 199, 170))
            im.save(tear_path)
            rules = {f['rule'] for f in cfp.run(base)}
            self.assertIn('partial-alpha', rules)
            self.assertIn('palette', rules)

    def test_detects_unmirrored_blush_and_thick_brow_and_high_brow(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib, _ = make_clean_fixture(base)
            p_path = lib / 'expressions/presets/neutral.json'
            p = json.loads(p_path.read_text(encoding='utf-8'))
            # Paste left blush into right blush (unmirrored)
            p['parts']['face_blush_right'] = p['parts']['face_blush_left']
            # Make brow thick + in row 0 (behind bangs)
            brow_path = lib / p['parts']['face_brow_left']
            im = Image.open(brow_path).convert('RGBA')
            for y in (0, 1):
                for x in (5, 6):
                    im.putpixel((x, y), fp.BROW_CALM_SOURCE)
            im.save(brow_path)
            p_path.write_text(json.dumps(p), encoding='utf-8')
            rules = {f['rule'] for f in cfp.run(base)}
            self.assertIn('blush-mirror', rules)
            self.assertIn('blush-shape', rules)
            self.assertIn('brow-weight', rules)
            self.assertIn('brow-band', rules)
            self.assertIn('brow-mirror', rules)

    def test_detects_28x24_mouth_and_ab_mismatch_and_orphan(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib, _ = make_clean_fixture(base)
            p_path = lib / 'expressions/presets/neutral_b.json'
            p = json.loads(p_path.read_text(encoding='utf-8'))
            big_mouth = Image.new('RGBA', (28, 24), (0, 0, 0, 0))
            big_mouth.putpixel((10, 10), fp.MOUTH_SOFT_INK)
            rel, data = fp.encode_part(big_mouth)
            (lib / rel).write_bytes(data)
            p['parts']['face_mouth'] = rel
            p_path.write_text(json.dumps(p), encoding='utf-8')
            # Add an orphan PNG
            Image.new('RGBA', (10, 6), (0, 0, 0, 0)).save(lib / 'expressions/parts/deadbeef001122334455.png')
            rules = {f['rule'] for f in cfp.run(base)}
            self.assertIn('mouth-grid', rules)
            self.assertIn('ab-parity', rules)
            self.assertIn('orphan-part', rules)

    def test_detects_species_brow_mismatch(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            make_clean_fixture(base)
            # Overwrite reimu neutral brow with wrong colour (Marisa's gold)
            atlas_p = base / 'src/main/resources/assets/mcyukkuri/textures/entity/reimu/neutral.png'
            im = Image.open(atlas_p).convert('RGBA')
            im = fp.recolor_brows(im, 'marisa')
            im.save(atlas_p)
            rules = {f['rule'] for f in cfp.run(base)}
            self.assertIn('species-brow', rules)

    def test_repo_baseline_check_is_green(self):
        self.assertEqual(cfp.problems(ROOT), [])
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = cfp.main(['--check'], root=ROOT)
        self.assertEqual(rc, 0, buf.getvalue())
        self.assertIn('0 above baseline', buf.getvalue())

    def test_catalog_vocabulary_std_parts_and_index(self):
        lib = ROOT / 'standards/yukkuri-library'
        catalog = cfp.load_catalog(lib)
        parts = catalog['parts']
        parts_index = cfp.read(lib / 'expressions/parts/index.json')
        valid_tags = set(pf.tag_table(pf.vocabulary()))

        all_catalog_stems = set()
        for pid, entry in parts.items():
            for stem in entry['files']:
                self.assertIn(stem, parts_index, f'{pid} stem {stem} missing from parts/index.json')
                all_catalog_stems.add(stem)
            if 'frame_of' in entry:
                continue
            if entry['fits'] != '*':
                for tag in entry['fits']:
                    self.assertIn(tag, valid_tags, f'{pid} unknown fits tag {tag}')
            for tag in entry.get('forbid', []):
                self.assertIn(tag, valid_tags, f'{pid} unknown forbid tag {tag}')

        for name, prefix in fp.STD_PARTS.items():
            matches = [s for s in all_catalog_stems if s.startswith(prefix)]
            self.assertTrue(matches, f'STD_PARTS[{name!r}] ({prefix}) does not resolve to any catalog entry')

        fp_map = cfp.face_parts(ROOT)
        self.assertEqual(len(fp_map), 89)
        for fid, slots in fp_map.items():
            self.assertEqual(set(slots), {'eye', 'brow', 'blush', 'tear', 'mouth', 'effect'})
            for slot, pid in slots.items():
                self.assertIsNotNone(pid, f'{fid}:{slot} unresolved in catalog')

    def test_open_flag_requires_a_mouth_and_boolean(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            lib, _ = make_clean_fixture(root)
            path = lib / 'expressions/parts/catalog.json'
            catalog = cfp.load_catalog(lib)
            catalog['parts']['eye.open']['open'] = True
            catalog['parts']['mouth.neutral']['open'] = 'yes'
            path.write_text(json.dumps(catalog), encoding='utf-8')
            errors = [f['subject'] for f in cfp.run(root) if f['rule'] == 'catalog-schema']
            self.assertCountEqual(errors, ['eye.open', 'mouth.neutral'])

    def test_round5_case_a_endure_clenched_mouth(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib = copy_repo_expressions(base)
            catalog = cfp.load_catalog(lib)['parts']
            clenched_stem = catalog['mouth.clenched_wince']['files'][0]

            endure_path = lib / 'expressions/presets/endure.json'
            endure = cfp.read(endure_path)
            endure['parts']['face_mouth'] = f'expressions/parts/{clenched_stem}.png'
            endure_path.write_text(json.dumps(endure), encoding='utf-8')

            findings = cfp.run(base)
            endure_mouth = [f for f in findings if f['subject'] == 'endure:mouth']
            self.assertEqual({f['rule'] for f in endure_mouth}, {'part-fit', 'part-forbidden', 'part-intensity'})
            self.assertTrue(all(f['part'] == 'mouth.clenched_wince' for f in endure_mouth))

            # impact and impact_teary stay clean on the same clenched mouth
            impact_findings = [f for f in findings if f['subject'].startswith(('impact:', 'impact_teary:'))]
            self.assertEqual(impact_findings, [])

            buf = io.StringIO()
            with contextlib.redirect_stdout(buf):
                rc = cfp.main(['--check'], root=base)
            out = buf.getvalue()
            self.assertEqual(rc, 1)
            self.assertIn('FAIL part-fit endure:mouth [mouth.clenched_wince]:', out)
            self.assertIn('FAIL part-forbidden endure:mouth [mouth.clenched_wince]:', out)
            self.assertIn('FAIL part-intensity endure:mouth [mouth.clenched_wince]:', out)
            self.assertIn('to reuse mouth.clenched_wince on endure', out)

    def test_round5_case_b_and_never_baselineable(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib = copy_repo_expressions(base)
            parts_dir = lib / 'expressions/parts'

            # Synthetic ecstatic mouth PNG on 14x12 (distinct hash, valid palette)
            synth_im = fp.draw_grid([
                '..............',
                '..............',
                '...AAAAAAAA...',
                '..AMMMMMMMMA..',
                '..AMTTTTTTMA..',
                '..AMTTLLTTMA..',
                '...ATTTTTTA...',
                '....AAAAAA....',
                '..............',
                '..............',
                '..............',
                '..............',
            ])
            rel, data = fp.encode_part(synth_im)
            stem = Path(rel).stem
            (lib / rel).write_bytes(data)
            pidx = cfp.read(parts_dir / 'index.json')
            pidx[stem] = {'path': rel, 'size': [14, 12], 'sha256': '0' * 64}
            (parts_dir / 'index.json').write_text(json.dumps(pidx), encoding='utf-8')

            surp_path = lib / 'expressions/presets/surprise.json'
            surp = cfp.read(surp_path)
            surp['parts']['face_mouth'] = rel
            surp_path.write_text(json.dumps(surp), encoding='utf-8')

            # (1) Uncatalogued mouth hash on surprise fails uncataloged-part with paste-ready stub
            findings = cfp.run(base)
            uncat = [f for f in findings if f['rule'] == 'uncataloged-part' and f['subject'] == 'surprise:mouth']
            self.assertEqual(len(uncat), 1)
            self.assertEqual(uncat[0]['part'], stem)
            self.assertIn(stem, uncat[0].get('hint', ''))

            # (2) Catalogued honestly with fits [rapture, delight] on surprise fails part-fit and part-intensity
            cat_path = parts_dir / 'catalog.json'
            cat = cfp.read(cat_path)
            cat['parts']['mouth.ecstatic_shout_test'] = {
                'slot': 'mouth',
                'files': [stem],
                'fits': ['rapture', 'delight'],
                'intensity': [4, 4],
                'forbid': ['startle'],
                'desc': 'synthetic ecstatic shout mouth',
            }
            # Also inject one catalog-schema error and one stale-catalog error to test all 6 NEVER_BASELINE rules
            cat['parts']['mouth.bad_schema'] = {
                'slot': 'mouth',
                'files': ['deadbeef001122334455'],
                'fits': ['not_a_real_tag'],
                'intensity': [0, 4],
                'desc': 'broken schema + missing stem',
            }
            cat_path.write_text(json.dumps(cat), encoding='utf-8')
            # Add an extra uncataloged PNG on disk so uncataloged-part is also live simultaneously
            extra_im = Image.new('RGBA', (14, 12), (0, 0, 0, 0))
            extra_im.putpixel((2, 2), fp.MOUTH_SOFT_INK)
            extra_rel, extra_data = fp.encode_part(extra_im)
            (lib / extra_rel).write_bytes(extra_data)

            findings = cfp.run(base)
            present_never = {f['rule'] for f in findings if f['rule'] in cfp.NEVER_BASELINE}
            self.assertEqual(present_never, set(cfp.NEVER_BASELINE))

            surp_rules = {f['rule'] for f in findings if f['subject'] == 'surprise:mouth'}
            self.assertEqual(surp_rules, {'part-fit', 'part-forbidden', 'part-intensity'})

            # (3) Stuffing every NEVER_BASELINE finding key into face_parts_allow.json still cannot suppress them
            allow_path = base / 'scripts/face_parts_allow.json'
            allow_doc = cfp.read(allow_path)
            never_keys = sorted({cfp.finding_key(f) for f in findings if f['rule'] in cfp.NEVER_BASELINE})
            allow_doc['allow'] = sorted(set(allow_doc['allow']) | set(never_keys))
            allow_path.write_text(json.dumps(allow_doc), encoding='utf-8')

            probs = cfp.problems(base)
            for rule in cfp.NEVER_BASELINE:
                self.assertTrue(any(p.startswith(rule + ' ') for p in probs), f'{rule} was suppressed by allow file')

            buf = io.StringIO()
            with contextlib.redirect_stdout(buf):
                rc_check = cfp.main(['--check'], root=base)
            self.assertEqual(rc_check, 1)

            # (4) --write-baseline refuses to write any NEVER_BASELINE rule
            before_text = allow_path.read_text(encoding='utf-8')
            buf = io.StringIO()
            with contextlib.redirect_stdout(buf):
                rc_wb = cfp.main(['--write-baseline'], root=base)
            self.assertEqual(rc_wb, 1)
            self.assertIn('never baselineable', buf.getvalue())
            self.assertEqual(allow_path.read_text(encoding='utf-8'), before_text)

    def test_orientation_swapped_brow_pairs(self):
        fp_map = cfp.face_parts(ROOT)
        catalog = cfp.load_catalog(ROOT / 'standards/yukkuri-library')['parts']
        for fid in ('blank_cry', 'pin_cry', 'tongue_cry'):
            self.assertEqual(fp_map[fid]['brow'], 'brow.worry_tall_strong')
        for fid in ('pressed_cry', 'puff', 'puff_teary'):
            self.assertEqual(fp_map[fid]['brow'], 'brow.angry_tall_strong')
        worry_files = catalog['brow.worry_tall_strong']['files']
        angry_files = catalog['brow.angry_tall_strong']['files']
        self.assertEqual(worry_files, list(reversed(angry_files)))
        self.assertNotEqual(worry_files[0], worry_files[1])

    def test_wildcard_parts_carry_forbid_contracts(self):
        lib = ROOT / 'standards/yukkuri-library'
        catalog = cfp.load_catalog(lib)['parts']
        expected = {
            'brow.angry_strong': {'affection', 'content', 'delight', 'eager', 'glad', 'playful', 'rapture', 'relief'},
            'blush.flush': {'asleep', 'dead', 'dying', 'sleepy'},
            'eye.squeeze': {'affection', 'attentive', 'composed', 'content', 'delight', 'eager', 'glad', 'plain',
                            'playful', 'pondering', 'rapture', 'relief', 'settled'},
            'mouth.waver': {'affection', 'content', 'delight', 'eager', 'glad', 'playful', 'rapture', 'relief'},
        }
        for pid, forbid in expected.items():
            self.assertEqual(catalog[pid]['fits'], '*')
            self.assertEqual(set(catalog[pid]['forbid']), forbid)
        # The schema now accepts forbid on a wildcard part, and no current A face trips one.
        findings = cfp.run(ROOT)
        self.assertEqual([f for f in findings if f['rule'] == 'catalog-schema' and f.get('part') in expected], [])
        self.assertEqual([f for f in findings if f['rule'] == 'part-forbidden'], [])

        # A charged wildcard part can now reject an opposite face: an angry brow on the delighted happy face.
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib = copy_repo_expressions(base)
            happy_path = lib / 'expressions/presets/happy.json'
            preset = cfp.read(happy_path)
            left, right = catalog['brow.angry_strong']['files']
            preset['parts']['face_brow_left'] = f'expressions/parts/{left}.png'
            preset['parts']['face_brow_right'] = f'expressions/parts/{right}.png'
            happy_path.write_text(json.dumps(preset), encoding='utf-8')

            hits = [f for f in cfp.run(base) if f['rule'] == 'part-forbidden' and f['subject'] == 'happy:brow']
            self.assertEqual(len(hits), 1)
            self.assertEqual(hits[0]['part'], 'brow.angry_strong')
            self.assertIn('delight', hits[0]['detail'])

    def test_editing_registry_intensity_refires_part_intensity(self):
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            lib = copy_repo_expressions(base)
            reg_path = lib / 'expressions/registry.json'
            reg = cfp.read(reg_path)
            self.assertEqual(reg['faces']['impact']['intensity'], 3)
            reg['faces']['impact']['intensity'] = 1
            reg_path.write_text(json.dumps(reg), encoding='utf-8')

            findings = cfp.run(base)
            hits = [f for f in findings if f['rule'] == 'part-intensity' and f['subject'] == 'impact:mouth']
            self.assertEqual(len(hits), 1)
            self.assertEqual(hits[0]['part'], 'mouth.clenched_wince')
            self.assertIn('face intensity 1 outside part range [3, 3]', hits[0]['detail'])


if __name__ == '__main__':
    unittest.main()
