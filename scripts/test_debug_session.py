"""Unit tests for debug_session.py session creation, metadata, latest lookup, and bounded pruning."""
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import debug_session as ds

TMP = Path(__file__).resolve().parents[1] / '.local/tmp'


def scratch():
    TMP.mkdir(parents=True, exist_ok=True)
    return TMP


class DebugSessionTests(unittest.TestCase):
    def test_prepare_writes_session_txt_and_handles_same_second_collision(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        root = Path(td.name)

        first, _, _, _ = ds.prepare(root, commit='a' * 40, run='local', world='MCyukkuri-Museum', stamp='20261230-200000')
        second, _, _, _ = ds.prepare(root, commit='b' * 40, run='42', world='MCyukkuri-Museum', stamp='20261230-200000')

        self.assertEqual(first.name, '20261230-200000')
        self.assertEqual(second.name, '20261230-200000-001')
        text = (first / 'session.txt').read_text(encoding='utf-8')
        self.assertIn(f'commit={"a" * 40}\n', text)
        self.assertIn('run=local\n', text)
        self.assertIn('world=MCyukkuri-Museum\n', text)
        self.assertIn('areas:\n', text)
        self.assertEqual(ds.latest(root), second.resolve())

    def test_prune_removes_oldest_only_and_leaves_foreign_entries_alone(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        root = Path(td.name)
        base = ds.sessions_dir(root)
        base.mkdir(parents=True)

        old_dir = base / '20261201-010000'
        mid_dir = base / '20261202-010000'
        foreign_dir = base / 'keep-me'
        foreign_file = base / 'notes.txt'
        for d in (old_dir, mid_dir, foreign_dir):
            d.mkdir()
        (old_dir / 'stdout.log').write_bytes(b'x' * 600)
        (mid_dir / 'stdout.log').write_bytes(b'y' * 600)
        (foreign_dir / 'data.bin').write_bytes(b'z' * 5000)
        foreign_file.write_text('do not delete', encoding='utf-8')

        new_dir, removed, freed, _ = ds.prepare(
            root, commit='c' * 40, run='local', world='MCyukkuri-Museum',
            stamp='20261230-200000', max_bytes=1000,
        )

        self.assertEqual(removed, ['20261201-010000'])
        self.assertEqual(freed, 600)
        self.assertFalse(old_dir.exists())
        self.assertTrue(mid_dir.exists())
        self.assertTrue(new_dir.exists())
        self.assertTrue(foreign_dir.exists())
        self.assertTrue(foreign_file.exists())

        # With a tighter cap, the next oldest session is removed too while the newest stays.
        removed2, freed2, _ = ds.prune(base, max_bytes=400, keep=(new_dir,))
        self.assertEqual(removed2, ['20261202-010000'])
        self.assertEqual(freed2, 600)
        self.assertFalse(mid_dir.exists())
        self.assertTrue(new_dir.exists())
        self.assertTrue(foreign_dir.exists())
        self.assertTrue(foreign_file.exists())

    def test_prune_never_deletes_explicitly_kept_session(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        base = ds.sessions_dir(Path(td.name))
        base.mkdir(parents=True)
        d1 = base / '20261201-010000'
        d2 = base / '20261202-010000'
        d1.mkdir()
        d2.mkdir()
        (d1 / 'a.log').write_bytes(b'a' * 500)
        (d2 / 'b.log').write_bytes(b'b' * 500)

        removed, freed, remaining = ds.prune(base, max_bytes=200, keep=(d1,))
        self.assertEqual(removed, ['20261202-010000'])
        self.assertEqual(freed, 500)
        self.assertEqual(remaining, 500)
        self.assertTrue(d1.exists())
        self.assertFalse(d2.exists())


if __name__ == '__main__':
    unittest.main(verbosity=2)
