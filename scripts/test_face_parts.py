#!/usr/bin/env python3
"""Negative-control unit tests for scripts/check_face_parts.py and face_palette.py."""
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
            'neutral': {'kind': 'standard', 'frame_ticks': [20, 10]},
            'neutral_b': {'kind': 'standard', 'frame_of': 'neutral'},
        }
    }), encoding='utf-8')
    (parts_dir / 'index.json').write_text(json.dumps(parts_index), encoding='utf-8')

    # Add clean reimu neutral atlas matching Option A calm brow
    tex_dir = base / 'src/main/resources/assets/mcyukkuri/textures/entity/reimu'
    tex_dir.mkdir(parents=True)
    atlas = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
    atlas.paste(brow_l, (102, 0))
    atlas.paste(brow_r, (102, 6))
    atlas = fp.recolor_brows(atlas, 'reimu')
    atlas.save(tex_dir / 'neutral.png')
    return lib, parts_index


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


if __name__ == '__main__':
    unittest.main()
