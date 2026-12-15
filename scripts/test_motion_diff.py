"""Exact motion diff and splice tests; all fixtures live in .local/tmp."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT/'standards/yukkuri-library'))
from motion_library import align, splice
from motion_diff import MOTION


def rotation(t=.5, y=0):
    keys = [[0, 0, 0, 0], [t, 0, y, 0], [1, 0, 0, 0]]
    return dict(duration=1., loop=False, tracks=[dict(bone=0, channel='rotation', keys=keys)])


class MotionDiffTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = ROOT/'.local/tmp'
        tmp.mkdir(parents=True, exist_ok=True)
        repo = tempfile.TemporaryDirectory(dir=tmp, prefix='motion-diff-test-')
        cls.addClassCleanup(repo.cleanup)
        cls.repo = Path(repo.name)
        cls.path = cls.repo/MOTION
        cls.path.parent.mkdir(parents=True)
        cls.write(rotation())
        for args in [('init', '-q'), ('add', MOTION), ('commit', '-qm', 'fixture')]:
            subprocess.run(['git', '-c', 'user.name=test', '-c', 'user.email=test@test', *args], cwd=cls.repo, check=True)

    @classmethod
    def write(cls, clip, name='shove'):
        model = dict(bone_names=['root'], clips={name: clip})
        cls.path.write_text(json.dumps(dict(models={'reimu': model})), encoding='utf-8')

    def diff(self, clip, *args, name='shove', code=1):
        self.write(clip, name)
        result = subprocess.run([sys.executable, str(ROOT/'scripts/motion_diff.py'), 'HEAD', '--to', 'worktree', *args],
                                cwd=self.repo, capture_output=True, text=True, encoding='utf-8')
        self.assertEqual(result.returncode, code, result.stdout + result.stderr)
        return result.stdout

    def test_identical_is_unchanged(self):
        self.assertIn('unchanged', self.diff(rotation(), code=0))

    def test_moved_channel_names_form_clip_bone_and_channel(self):
        moved = rotation(y=.5)
        output = self.diff(moved)
        for field in ('reimu/shove', 'root/rotation', '0.5'):
            self.assertIn(field, output)
        self.assertEqual(self.diff(moved, '--changed-clips').strip(), 'shove')

    def test_added_and_removed_clips(self):
        output = self.diff(rotation(), name='new')
        self.assertIn('ADDED reimu/new', output)
        self.assertIn('REMOVED reimu/shove', output)

    def test_eps_tolerance(self):
        self.diff(rotation(y=5e-8), code=0)
        self.diff(rotation(y=5e-8), '--eps', '1e-9')

    def test_dropped_key_track_nan_and_field_count_as_changes(self):
        dropped = rotation()
        dropped['tracks'][0]['keys'].pop(1)
        cases = {'dropped key': dropped, 'dropped track': dict(rotation(), tracks=[]),
                 'moved key time': rotation(.6), 'nan time': rotation(float('nan')),
                 'nan value': rotation(y=float('nan')), 'added field': dict(rotation(), markers=[dict(t=.5)])}
        for name, clip in cases.items():
            with self.subTest(name):
                self.diff(clip)


class SpliceTests(unittest.TestCase):
    def test_sparse_loop(self):
        keys = [[0, 0, 0, 0], [.5, 5, 0, 0]]
        closed = align(keys, keys[0][1:], 1)
        self.assertEqual(closed[:2], keys)
        self.assertEqual(closed[-1], [1, 0, 0, 0])
        self.assertTrue(0 < closed[-2][1] < closed[-3][1] < 5)
        self.assertIs(align(closed, closed[0][1:], 1), closed)

    def test_splice(self):
        key = (1, 'scale')
        parts = [(1, 0, {key: [[0, 2, 2, 2]]}), (.2, 0, {})]
        joined = splice(parts, True, {key: [.5]*3})[key]
        self.assertEqual([k for k in joined if k[0] == 1], [[1, .5, .5, .5]])
        self.assertEqual(joined[-1], [1.2, 2, 2, 2])
        self.assertEqual(splice(parts, False, {})[key][-1], [1.2, 1, 1, 1])


if __name__ == '__main__':
    unittest.main()
