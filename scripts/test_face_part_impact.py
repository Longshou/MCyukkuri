#!/usr/bin/env python3
"""Tests for scripts/face_part_impact.py: the usage map, the CLI targets, --changed and the preview wrapper."""
import contextlib
import io
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / 'scripts')]
import face_part_impact as F  # noqa: E402


def run_tool(*argv):
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        rc = F.main(list(argv), root=ROOT)
    return rc, out.getvalue()


def git(repo, *args):
    subprocess.run(['git', '-c', 'user.name=test', '-c', 'user.email=test@example.com', *args],
                   cwd=repo, check=True, capture_output=True, text=True)


class UsageMapTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.usage = F.build_usage_map()

    def test_derived_map_covers_every_derived_face(self):
        registry = F.D.registry()
        derived = {fid for fid, row in registry.items() if row.get('kind') == 'derived'}
        self.assertEqual(derived, set(F.DERIVED_SLOTS))
        for name, sources in F.DERIVED_SLOTS.items():
            for source, slots in sources.items():
                self.assertIn(source, registry, f'{name} names an unknown source face {source}')
                self.assertTrue(slots)
                self.assertLessEqual(set(slots), set(F.SLOTS), f'{name} names an unknown slot')

    def test_surprise_blast_radius_is_high_and_slot_aware(self):
        face = self.usage['faces']['surprise']
        self.assertTrue(face['high'])
        self.assertEqual(face['counts']['rows'], 32)
        self.assertEqual(face['counts']['entries'], 73)
        self.assertEqual(face['counts']['clips'], 19)
        self.assertEqual(face['counts']['states'], 5)
        self.assertGreaterEqual(face['counts']['java_sites'], 46)
        self.assertEqual([tuple(x) for x in face['derived_dependents']], [('afraid', 'eye'), ('leak_startle', 'brow')])
        mouth = face['parts']['mouth']
        self.assertEqual(self.usage['parts'][mouth]['derived_faces'], [])

        rc, out = run_tool('surprise')
        self.assertEqual(rc, 0)
        self.assertIn('BLAST RADIUS [HIGH]: 1 face | 32 rows | 73 entries | 19 clips | 5 states', out)
        self.assertIn('WARNING: HIGH BLAST RADIUS', out)
        self.assertIn('derived dependents  afraid:eye, leak_startle:brow', out)
        self.assertIn(f'  mouth: {mouth}', out)

    def test_endure_lists_its_activity_ladder_and_entries(self):
        rc, out = run_tool('endure')
        self.assertEqual(rc, 0)
        for expected in ('activity:toilet.urge', 'ladder:scold.brace',
                         'sad.heat_unmet', 'sad.pickup_under_load', 'sad.wound_ache'):
            self.assertIn(expected, out)

    def test_shared_brow_tile_reports_both_parts(self):
        rc, out = run_tool('76defdc561')
        self.assertEqual(rc, 0)
        self.assertIn('== brow.angry_tall_strong', out)
        self.assertIn('== brow.worry_tall_strong', out)
        self.assertIn('shared tile 76defdc561158725ec85 is bound by brow.angry_tall_strong, brow.worry_tall_strong', out)

    def test_unknown_target_exits_non_zero(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(F.main(['not_a_part_or_face'], root=ROOT), 2)


class PreviewTests(unittest.TestCase):
    def test_preview_command_is_the_preview_faces_call(self):
        captured = {}

        def fake_run(cmd, cwd=None):
            captured['cmd'], captured['cwd'] = cmd, cwd
            return mock.Mock(returncode=0)

        with mock.patch.object(F.subprocess, 'run', fake_run), contextlib.redirect_stdout(io.StringIO()):
            rc = F.main(['surprise', '--preview', 'face-impact-selfcheck', '--before-rev', 'origin/main',
                         '--decision', 'Q?', '--no-inbox'], root=ROOT)
        self.assertEqual(rc, 0)
        cmd = captured['cmd']
        self.assertEqual(cmd[:9], [sys.executable, str(ROOT / 'scripts/preview.py'), 'faces', 'face-impact-selfcheck',
                                   '--before-rev', 'origin/main', '--decision', 'Q?', '--no-inbox'])
        self.assertEqual(cmd[9], '--pair')
        pairs = cmd[10::2]
        self.assertEqual([cmd[i] for i in range(9, len(cmd), 2)], ['--pair'] * len(pairs))
        fields = [pair.split('|') for pair in pairs]
        self.assertEqual(fields[0][2], 'surprise')
        self.assertIn('afraid', [f[2] for f in fields])
        self.assertIn('leak_startle', [f[2] for f in fields])
        for label, clip, before, after in fields:
            self.assertEqual(clip, 'idle')
            self.assertEqual(before, after)
            self.assertTrue(label.endswith(f'({after})'))

    def test_preview_command_passes_by_through(self):
        captured = {}

        def fake_run(cmd, cwd=None):
            captured['cmd'] = cmd
            return mock.Mock(returncode=0)

        with mock.patch.object(F.subprocess, 'run', fake_run), contextlib.redirect_stdout(io.StringIO()):
            rc = F.main(['surprise', '--preview', 'face-impact-selfcheck', '--before-rev', 'origin/main',
                         '--decision', 'Q?', '--by', 'Test Model · high'], root=ROOT)
        self.assertEqual(rc, 0)
        cmd = captured['cmd']
        self.assertIn('--by', cmd)
        self.assertEqual(cmd[cmd.index('--by') + 1], 'Test Model · high')
        self.assertNotIn('--no-inbox', cmd)

    def test_real_selfcheck_preview_page(self):
        """One real --preview run into .local/previews/face-impact-selfcheck/ with --no-inbox (the tool's own page)."""
        import preview
        with contextlib.redirect_stdout(io.StringIO()) as out:
            rc = F.main(['surprise', '--preview', 'face-impact-selfcheck', '--before-rev', 'origin/main',
                         '--decision', '工具自检：改前与改后两列是否都正确渲染？', '--no-inbox'], root=ROOT)
        self.assertEqual(rc, 0, out.getvalue()[-2000:])
        self.assertTrue((preview.OUT / 'face-impact-selfcheck' / 'index.html').is_file())


class ChangedTests(unittest.TestCase):
    def make_repo(self, repo):
        presets = repo / 'standards/yukkuri-library/expressions/presets'
        parts = repo / 'standards/yukkuri-library/expressions/parts'
        presets.mkdir(parents=True)
        parts.mkdir(parents=True)
        catalog = {'format': 1, 'note': 'fixture', 'parts': {
            'mouth.old': {'slot': 'mouth', 'files': ['aaaaaaaaaaaaaaaaaaaa'], 'fits': '*', 'intensity': [0, 4], 'desc': 'old'},
            'mouth.new': {'slot': 'mouth', 'files': ['bbbbbbbbbbbbbbbbbbbb'], 'fits': '*', 'intensity': [0, 4], 'desc': 'new'},
        }}
        (parts / 'catalog.json').write_text(json.dumps(catalog), encoding='utf-8')
        preset = {'id': 'neutral', 'parts': {'face_mouth': 'expressions/parts/aaaaaaaaaaaaaaaaaaaa.png'}}
        (presets / 'neutral.json').write_text(json.dumps(preset), encoding='utf-8')
        git(repo, 'init', '-q')
        git(repo, 'add', '-A')
        git(repo, 'commit', '-q', '-m', 'fixture')
        preset['parts']['face_mouth'] = 'expressions/parts/bbbbbbbbbbbbbbbbbbbb.png'
        (presets / 'neutral.json').write_text(json.dumps(preset), encoding='utf-8')

    def test_changed_finds_a_synthetic_preset_diff(self):
        with tempfile.TemporaryDirectory() as td:
            repo = Path(td)
            self.make_repo(repo)
            parts, faces = F.changed_targets(repo, 'HEAD')
            self.assertEqual(parts, ['mouth.new', 'mouth.old'])
            self.assertEqual(faces, ['neutral'])

    def test_land_row_fires_on_expressions_only(self):
        gates_path = ROOT / 'scripts/gates.py'
        if not gates_path.is_file():
            self.skipTest('scripts/gates.py is not on main; the land row is in the worker report')
        import gates
        names = {gate.name for gate in gates.select(['standards/yukkuri-library/expressions/presets/happy.json'], 'land')}
        self.assertIn('face-parts', names)
        names = {gate.name for gate in gates.select(['src/main/java/io/github/longshou/mcyukkuri/entity/Encounter.java'], 'land')}
        self.assertNotIn('face-parts', names)


if __name__ == '__main__':
    unittest.main()
