"""Unit tests for scripts/smoke_prune.py covering colab-*, instance-*, pack-*, and capture directories."""
from contextlib import contextmanager
import os
from pathlib import Path
import sys
import tempfile
import time
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import smoke_prune


class SmokePruneTests(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        self.temp = tempfile.TemporaryDirectory(dir=scratch, prefix='smoke-prune-test-')
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.local = self.root / '.local'
        self.smoke = self.local / 'smoke'
        self.captures = self.local / 'captures'
        (self.root / 'docs').mkdir(parents=True)
        (self.root / '.worktrees/wp-active').mkdir(parents=True)
        (self.local / 'refactor/reports').mkdir(parents=True)
        self.smoke.mkdir(parents=True)
        self.captures.mkdir(parents=True)

        @contextmanager
        def fake_lock(*_a, **_kw):
            yield True

        self.patches = [
            patch.object(smoke_prune, 'ROOT', self.root),
            patch.object(smoke_prune, 'LOCAL', self.local),
            patch.object(smoke_prune, 'CURATED', [
                self.root / 'docs',
                self.root / 'AGENTS.md',
                self.root / 'scripts/README.md',
                self.local / 'HANDOFF.md',
            ]),
            patch.object(smoke_prune, 'WORKING', [
                self.local / 'refactor/reports',
                self.local / 'refactor/briefs',
                self.local / 'reports',
            ]),
            patch.object(smoke_prune.server, 'instance_lock', fake_lock),
        ]
        for p in self.patches:
            p.start()
            self.addCleanup(p.stop)

    def _make_dir(self, path, age_hours):
        path.mkdir(parents=True, exist_ok=True)
        (path / 'marker.txt').write_text('x\n', encoding='utf-8')
        ts = time.time() - age_hours * 3600
        os.utime(path, (ts, ts))
        return path

    def test_stale_detects_uncited_colab_instance_pack_and_captures(self):
        old_colab = self._make_dir(self.smoke / 'colab-20261215-010203-ab12', 48)
        fresh_colab = self._make_dir(self.smoke / 'colab-20261215-230000-cd34', 1)
        cited_colab_doc = self._make_dir(self.smoke / 'colab-20261215-150936-23fe', 48)
        cited_colab_wt = self._make_dir(self.smoke / 'colab-20261215-160000-ef56', 48)
        old_inst = self._make_dir(self.smoke / 'instance-111122223333', 48)
        cited_pack = self._make_dir(self.smoke / 'pack-aaaa1111bbbb', 48)
        old_cap = self._make_dir(self.captures / '20261210-010203-112233', 48)
        cited_cap = self._make_dir(self.captures / '20261211-010203-445566', 48)

        (self.root / 'docs/TODO.md').write_text(
            f'Evidence: {cited_colab_doc.name} and {cited_cap.name}\n', encoding='utf-8')
        (self.local / 'HANDOFF.md').write_text(f'Keep pack-{cited_pack.name[5:]}\n', encoding='utf-8')
        (self.local / 'refactor/reports/wp-active.md').write_text(
            f'Saw {cited_colab_wt.name}\n', encoding='utf-8')

        found = smoke_prune.stale(keep_hours=24)
        self.assertEqual(found, [old_inst, old_colab, old_cap])

        removed = smoke_prune.prune(keep_hours=24, quick=False)
        self.assertEqual(removed, 3)
        self.assertFalse(old_colab.exists())
        self.assertFalse(old_inst.exists())
        self.assertFalse(old_cap.exists())
        self.assertTrue(fresh_colab.exists())
        self.assertTrue(cited_colab_doc.exists())
        self.assertTrue(cited_colab_wt.exists())
        self.assertTrue(cited_pack.exists())
        self.assertTrue(cited_cap.exists())


if __name__ == '__main__':
    unittest.main()
