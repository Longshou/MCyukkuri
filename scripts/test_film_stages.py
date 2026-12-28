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

    def test_street_contact_log_selects_acting_actors_not_bystander_marisa(self):
        # Verbatim UUIDs/ticks/events from demo-street_contact (2026-12-28): Marisa (scn_lead) only had
        # ambient fear.give_way_notice (peer_stranger) and zero stray_ask/speech, while the others acted.
        marisa = 'e58b79c3-e3cf-c7e8-1a49-5b7bb126573d'
        reimu = 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17'
        chen = 'f4bc26b2-744c-84cb-8e1b-0194aaefa3e0'
        myon = 'f4d70c9b-54f2-fd59-e6cb-94a8185d1eb9'
        patchouli = '030ba4e1-61c8-d920-47da-f98ae8407c01'
        alice = '3c2ed614-f027-7cc6-8bf5-1ecdfd0e3d93'
        sub = {
            'scene': {'id': 'street_contact', 'label': 'MD-51 街头流浪油主动找人'},
            'start_game_time': 3629,
            'actors': {
                marisa: {'name': '魔理沙', 'species': 'marisa'},
                reimu: {'name': '灵梦', 'species': 'reimu'},
                chen: {'name': '橙', 'species': 'chen'},
                myon: {'name': '妖梦', 'species': 'myon'},
                patchouli: {'name': '帕秋莉', 'species': 'patchouli'},
                alice: {'name': '爱丽丝', 'species': 'alice'},
            },
            'videos': [{'file': 'demo-01.mp4', 'first_tick': 80, 'last_tick': 880, 'frames': 801, 'duration_seconds': 40.05}],
            'performances': [
                {'scene_tick': 0, 'actor': reimu, 'sem': 'joy.skill_shine', 'facts': {'line': ''}},
                {'scene_tick': 92, 'actor': myon, 'sem': 'fear.human_watch', 'facts': {'line': '', 'reason': 'stranger_near'}},
                {'scene_tick': 134, 'actor': marisa, 'sem': 'fear.give_way_notice', 'facts': {'line': '', 'reason': 'peer_stranger'}},
                {'scene_tick': 161, 'actor': reimu, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_timid'}},
                {'scene_tick': 251, 'actor': chen, 'sem': 'joy.human_greeting', 'facts': {'line': 'take_it_easy_angry'}},
                {'scene_tick': 358, 'actor': patchouli, 'sem': 'fear.no_cover_look', 'facts': {'line': 'mood_bad'}},
                {'scene_tick': 390, 'actor': myon, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_hesitate'}},
                {'scene_tick': 543, 'actor': patchouli, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_hesitate'}},
                {'scene_tick': 616, 'actor': alice, 'sem': 'fear.human_retreat', 'facts': {'line': 'person_slip_cry'}},
            ],
            'speeches': [
                {'scene_tick': 161, 'end_tick': 3918, 'actor': reimu, 'event': 'stray_ask_timid'},
                {'scene_tick': 299, 'end_tick': 4015, 'actor': chen, 'event': 'take_it_easy_angry'},
                {'scene_tick': 358, 'end_tick': 4047, 'actor': patchouli, 'event': 'mood_bad'},
                {'scene_tick': 396, 'end_tick': 4137, 'actor': myon, 'event': 'stray_ask_hesitate'},
                {'scene_tick': 543, 'end_tick': 4275, 'actor': patchouli, 'event': 'stray_ask_hesitate'},
                {'scene_tick': 616, 'end_tick': 4290, 'actor': alice, 'event': 'person_slip_cry'},
            ],
        }
        table = film_stages.plan_stages('street_contact', subtitles=sub)
        actors = [st['actor'] for st in table['stages']]
        self.assertNotIn(marisa, actors, 'bystander Marisa with only give_way_notice must never be filmed')
        self.assertEqual(actors, [reimu, chen, myon, patchouli, alice])
        # ~2s lead-in before cause (161 - 40 = 121) and speech answer covered (3918 - 3629 = 289, +40 tail = 329).
        self.assertEqual(table['stages'][0]['from_tick'], 121)
        self.assertEqual(table['stages'][0]['to_tick'], 329)
        self.assertEqual(table['stages'][0]['counterpart'], film_stages.PLAYER_SELECTOR)

        # Raw log lines with expect + passer-by contact: selects the one bumped/touched (and counterpart), never bystander Marisa.
        logs = [
            f'[social] marisa #1 uuid={marisa} t=3763 dim=minecraft:overworld pos=0, 64, -2 give_way_notice peer_stranger',
            f'[social] reimu #2 uuid={reimu} t=3790 dim=minecraft:overworld pos=2, 64, -2 stray ask start style=TIMID target={chen}',
            f'[social] alice #4 uuid={alice} t=3850 dim=minecraft:overworld pos=5, 64, -2 bumped target={patchouli}',
        ]
        log_table = film_stages.plan_stages(
            'street_contact',
            log_lines=logs,
            expect=[r'\[social\][^\n]* stray ask start ', r'\[social\][^\n]* bumped '],
            start_gt=3629, first_tick=80, last_tick=1000,
        )
        self.assertEqual([(s['actor'], s['counterpart']) for s in log_table['stages']], [
            (reimu, chen),
            (alice, patchouli),
        ])
        sched = film_stages.schedule_from_stages(log_table['stages'])
        self.assertEqual(sched[0]['selector'], reimu)
        self.assertEqual(sched[0]['partner'], chen)
        self.assertEqual(sched[1]['selector'], alice)
        self.assertEqual(sched[1]['partner'], patchouli)
        self.assertLess(sched[0]['tick'], sched[1]['tick'])

    def test_build_stage_page_rejects_mismatched_camera_actor(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            topic = root / 'demo-street_contact'
            topic.mkdir()
            (topic / 'subtitles.json').write_text(json.dumps(_sample_subtitles()), encoding='utf-8')
            (topic / 'topic.json').write_text(json.dumps({
                'inputs': {'camera': {'mode': 'follow', 'selector': '@e[tag=scn_lead,distance=..48,limit=1]'}}
            }), encoding='utf-8')
            table = {
                'scene': 'street_contact',
                'stages': [{
                    'title': '灵梦怯问', 'from_tick': 80, 'to_tick': 110,
                    'actor': 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17', 'what': 'ask', 'question': 'ok?',
                }],
            }
            with self.assertRaisesRegex(ValueError, 'camera mismatch'):
                film_stages.build_stage_page(table, root, dry_run=True)
            _, report = film_stages.build_stage_page(table, root, dry_run=True, allow_mismatch=True)
            self.assertEqual(len(report), 1)


if __name__ == '__main__':
    unittest.main()
