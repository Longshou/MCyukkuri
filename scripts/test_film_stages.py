#!/usr/bin/env python
"""Unit tests for scripts/film_stages.py."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import film_stages


def _sample_subtitles():
    rows1 = [{'video': 'demo-01.mp4', 'tick': 80 + i, 'seconds': round(i * 0.05, 3)} for i in range(40)]
    # Real subtitles.json uses cumulative seconds across segments.
    rows2 = [{'video': 'demo-02.mp4', 'tick': 120 + i, 'seconds': round(2.0 + i * 0.05, 3)} for i in range(40)]
    return {
        'scene': {'id': 'sample', 'label': 'MD-99 示例'},
        'videos': [
            {'file': 'demo-01.mp4', 'first_tick': 80, 'last_tick': 119, 'frames': 40, 'duration_seconds': 2.0},
            {'file': 'demo-02.mp4', 'first_tick': 120, 'last_tick': 159, 'frames': 40, 'duration_seconds': 2.0},
        ],
        'frame_subtitles': rows1 + rows2,
    }


class FilmStagesTest(unittest.TestCase):
    def test_resolve_slices_single_and_cross_segment(self):
        spans = film_stages._segment_spans(_sample_subtitles())
        single = film_stages.resolve_stage_slices(spans, 90, 109)
        self.assertEqual(single, [('demo-01.mp4', 0.5, 1.5)])
        cross = film_stages.resolve_stage_slices(spans, 110, 129)
        self.assertEqual(cross, [('demo-01.mp4', 1.5, 2.0), ('demo-02.mp4', 0.0, 0.5)])

    def test_no_sketch_column_when_absent_and_pair_when_present(self):
        plain = {
            'scene': 'sample',
            'title': '示例',
            'stages': [{'title': '第一段', 'from_tick': 80, 'to_tick': 100, 'what': '走过去', 'question': '顺不顺？'}],
        }
        html_plain = film_stages.render_stages_block(plain, ['stage-01.mp4'])
        self.assertNotIn('class="pair"', html_plain)
        self.assertNotIn('示意里没有这一段', html_plain)
        self.assertIn('src="stage-01.mp4"', html_plain)
        self.assertIn('看这里：', html_plain)

        with_sketch = {
            'scene': 'sample',
            'title': '示例',
            'stages': [
                {'title': '有示意', 'from_tick': 80, 'to_tick': 100, 'what': '走过去', 'question': '像吗？', 'sketch': 's1.mp4'},
                {'title': '没示意', 'from_tick': 101, 'to_tick': 120, 'what': '回头', 'question': '对吗？'},
            ],
        }
        html_pair = film_stages.render_stages_block(with_sketch, ['stage-01.mp4', 'stage-02.mp4'])
        self.assertIn('class="pair"', html_pair)
        self.assertIn('src="s1.mp4"', html_pair)
        self.assertIn('示意里没有这一段', html_pair)

    def test_inject_idempotent_preserves_full_videos_and_timeline(self):
        existing = (
            '<!doctype html><html><title>old</title><body><h1>old</h1>\n'
            '<figure><video src="demo.mp4"></video></figure>\n'
            '<details><summary>timeline</summary></details></body></html>\n'
        )
        block1 = film_stages.render_stages_block(
            {'scene': 'sample', 'stages': [{'title': 'A', 'from_tick': 80, 'to_tick': 90, 'what': 'x', 'question': 'y?'}]},
            ['stage-01.mp4'],
        )
        once = film_stages.inject_stages_html(existing, '新标题', block1)
        twice = film_stages.inject_stages_html(once, '新标题2', block1)
        self.assertEqual(once.count('<!--stages-->'), 1)
        self.assertEqual(twice.count('<!--stages-->'), 1)
        self.assertLess(once.index('<!--stages-->'), once.index('src="demo.mp4"'))
        self.assertIn('<h1>新标题2</h1>', twice)
        self.assertIn('<details><summary>timeline</summary></details>', twice)
        self.assertIn('src="demo.mp4"', twice)

    def test_dry_run_validates_table(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            topic = root / 'demo-sample'
            topic.mkdir()
            (topic / 'subtitles.json').write_text(json.dumps(_sample_subtitles()), encoding='utf-8')
            table = {
                'scene': 'sample',
                'title': '示例',
                'stages': [{'title': 'S1', 'from_tick': 110, 'to_tick': 129, 'what': '跨段', 'question': '自然吗？'}],
            }
            _, report = film_stages.build_stage_page(table, root, dry_run=True)
            self.assertEqual(len(report), 1)
            self.assertAlmostEqual(report[0][4], 1.0, places=2)
            self.assertFalse((topic / 'index.html').exists())


if __name__ == '__main__':
    unittest.main()
