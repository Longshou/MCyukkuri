"""colab_capture.py publishing: scenes a demo finished before a timeout/failure still land in the previews dir."""
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import colab_capture


class PublishFinishedDemosTests(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.extract = self.root / 'extracted'
        self.out = self.root / 'previews'
        self.stack = patch.object(colab_capture.preview, 'OUT', self.out)
        self.stack.start()
        self.addCleanup(self.stack.stop)

    def make_scene(self, topic, video):
        scene = self.extract / 'previews' / topic
        scene.mkdir(parents=True)
        (scene / 'index.html').write_text('<html></html>', encoding='utf-8')
        (scene / 'demo-01.mp4').write_bytes(video)

    def test_finished_scenes_are_published_after_a_failure(self):
        self.make_scene('demo-one', b'one')
        colab_capture.publish_finished_demos(self.extract, Path('F:/yukkuri/.worktrees/x'), TimeoutError('timed out'))
        self.assertEqual((self.out / 'demo-one/demo-01.mp4').read_bytes(), b'one')
        meta = json.loads((self.out / 'demo-one/colab_meta.json').read_text(encoding='utf-8'))
        self.assertEqual(meta['mode'], 'demo')
        self.assertTrue(meta['partial'])
        self.assertIn('timed out', meta['error'])

    def test_nothing_downloaded_is_not_an_error(self):
        colab_capture.publish_finished_demos(self.extract, Path('F:/yukkuri/.worktrees/x'), RuntimeError('lost'))
        self.assertFalse(self.out.exists())


if __name__ == '__main__':
    unittest.main()
