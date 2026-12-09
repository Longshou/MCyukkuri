"""Exact motion diff and loop-seam negative controls; all fixtures live in .local/tmp."""
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

import motion_gate

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT/'scripts/motion_diff.py'
MOTION = Path('src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json')


def track(bone, channel, keys):
    return {'bone': bone, 'channel': channel, 'keys': keys}


def clip(tracks, duration=1.0, loop=False):
    return {'duration': duration, 'loop': loop, 'tracks': tracks,
            'expression_spans': [], 'expression_yield': {}}


def payload(clips):
    return {'format': 1, 'revision': 1,
            'models': {'reimu': {'bone_names': ['root', 'body_motion'], 'clips': clips}}}


class MotionDiffTests(unittest.TestCase):
    def setUp(self):
        temporary = ROOT/'.local/tmp'
        temporary.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=temporary, prefix='motion-diff-test-')
        self.addCleanup(self.temp.cleanup)
        self.repo = Path(self.temp.name)
        self.git('init', '-q')

    def git(self, *args):
        return subprocess.run(['git', '-c', 'user.name=test', '-c', 'user.email=test@test', *args],
                              cwd=self.repo, check=True, capture_output=True, text=True)

    def write(self, clips):
        path = self.repo/MOTION
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(payload(clips)), encoding='utf-8')

    def commit(self):
        self.git('add', '-A')
        self.git('commit', '-qm', 'fixture')

    def diff(self, *args):
        return subprocess.run([sys.executable, str(SCRIPT), *args], cwd=self.repo,
                              capture_output=True, text=True, encoding='utf-8')

    def test_identical_is_unchanged(self):
        self.write({'shove': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])])})
        self.commit()
        result = self.diff('HEAD', '--to', 'worktree')
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('unchanged', result.stdout)

    def test_moved_channel_names_form_clip_bone_and_channel(self):
        self.write({'shove': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])])})
        self.commit()
        self.write({'shove': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0.5, 0]])])})
        result = self.diff('HEAD', '--to', 'worktree')
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn('reimu/shove', result.stdout)
        self.assertIn('root/rotation', result.stdout)
        self.assertIn('0.5', result.stdout)
        clips = self.diff('HEAD', '--to', 'worktree', '--changed-clips')
        self.assertEqual(clips.stdout.strip(), 'shove')
        self.assertNotIn('CHANGED', clips.stdout)

    def test_added_and_removed_clips(self):
        self.write({'old': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])])})
        self.commit()
        self.write({'new': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])])})
        result = self.diff('HEAD', '--to', 'worktree')
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn('ADDED reimu/new', result.stdout)
        self.assertIn('REMOVED reimu/old', result.stdout)

    def test_eps_tolerance(self):
        self.write({'shove': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])])})
        self.commit()
        self.write({'shove': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 5e-8, 0]])])})
        self.assertEqual(self.diff('HEAD', '--to', 'worktree').returncode, 0)
        self.assertEqual(self.diff('HEAD', '--to', 'worktree', '--eps', '1e-9').returncode, 1)

    def changed_after(self, before, after):
        self.write({'shove': before})
        self.commit()
        self.write({'shove': after})
        return self.diff('HEAD', '--to', 'worktree')

    def test_dropped_key_track_nan_and_field_count_as_changes(self):
        base = [track(0, 'rotation', [[0, 0, 0, 0], [0.5, 0, 0, 0], [1, 0, 0, 0]])]
        cases = {
            'dropped key': clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])]),
            'dropped track': clip([]),
            'moved key time': clip([track(0, 'rotation', [[0, 0, 0, 0], [0.6, 0, 0, 0], [1, 0, 0, 0]])]),
            'nan value': clip([track(0, 'rotation', [[0, 0, 0, 0], [0.5, float('nan'), 0, 0], [1, 0, 0, 0]])]),
            'nan time': clip([track(0, 'rotation', [[0, 0, 0, 0], [float('nan'), 0, 0, 0], [1, 0, 0, 0]])]),
        }
        field = clip(base)
        field['markers'] = [{'t': 0.5}]
        cases['added field'] = field
        for name, after in cases.items():
            self.git('init', '-q')
            with self.subTest(name):
                result = self.changed_after(clip(base), after)
                self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
                self.commit()

    def test_loop_seam_catches_broken_loop(self):
        broken = clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 5, 0, 0]])], loop=True)
        offenders = motion_gate.loop_seam(broken, ['root', 'body_motion'])
        self.assertEqual(len(offenders), 1)
        self.assertIn('root/rotation', offenders[0])
        good = clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 0, 0, 0]])], loop=True)
        self.assertEqual(motion_gate.loop_seam(good, ['root', 'body_motion']), [])
        still = clip([track(0, 'rotation', [[0, 0, 0, 0], [1, 5, 0, 0]])], loop=False)
        self.assertEqual(motion_gate.loop_seam(still, ['root', 'body_motion']), [])


if __name__ == '__main__':
    unittest.main()
