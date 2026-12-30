"""Unit tests for scripts/apply_scene_lines.py (uses isolated temp fixtures)."""
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import apply_scene_lines as asl


def write_fixture(root: Path):
    tiers = {
        'origin': 'project-original',
        'lines': [
            {
                'id': 'reimu.adult.old_ev_1',
                'species': 'reimu',
                'age': 'adult',
                'events': ['ev_a'],
                'japanese': 'おーい',
                'chinese': '喂',
                'english': 'Hey',
                'origin': 'project-original',
                'basis': 'old',
            }
        ],
    }
    runtime = {'lines': []}
    situation_text = (
        '{\n'
        '  "axis": "situation",\n'
        '  "events": [\n'
        '    {"id":"ev_a","event":"ev_a","zh":"A","ja":"A","en":"A","basis":["P"],"status":"ready"}\n'
        '  ],\n'
        '  "lines": [\n'
        '    {"id":"ev_a.shared","event":"ev_a","zh":"在哪呀","ja":"どこ","en":"Where?","basis":["P"],"status":"ready","shared_runtime":true}\n'
        '  ],\n'
        '  "planned": []\n'
        '}\n'
    )
    glossary = {
        'canonical_terms': [
            {'id': 'banned_touhou_lore', 'category': 'banned_drift', 'raw_forms': ['幻想乡']},
        ]
    }
    tp, rp, sp, gp = root / 'tiers.json', root / 'runtime.json', root / 'situation.json', root / 'glossary.json'
    tp.write_text(json.dumps(tiers, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    rp.write_text(json.dumps(runtime, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    sp.write_text(situation_text, encoding='utf-8')
    gp.write_text(json.dumps(glossary, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    return tp, rp, sp, gp


class ApplySceneLinesTest(unittest.TestCase):
    def test_valid_apply_and_check_mode(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tp, rp, sp, gp = write_fixture(root)
            chapter = {
                'chapter': 'demo',
                'title_zh': '示例',
                'lines': [
                    {
                        'event': 'ev_a', 'species': '*', 'age': '*',
                        'zh': '小贝比在哪？', 'ja': 'おちび どこ？', 'en': 'Where little one?',
                        'source_id': 'nzh_N57#lost', 'source_zh': 'MUST NOT APPEAR',
                        'moment': 'LOCAL MOMENT',
                    },
                    {
                        'event': 'ev_a', 'species': 'reimu', 'age': 'adult', 'variant': 'warm',
                        'zh': '乖，快回来。', 'ja': 'いいこ、もどって。', 'en': 'Come back.',
                        'source_id': 'eh19_p003_b02 + nzh_N57#lost', 'source_zh': 'SECRET',
                    },
                ],
                'old': [
                    {'id': 'reimu.adult.old_ev_1', 'verdict': 'replace', 'reason': 'old'},
                    {'id': 'ev_a.shared', 'verdict': 'drop', 'reason': 'old'},
                ],
            }
            cp = root / 'ch.json'
            cp.write_text(json.dumps(chapter, ensure_ascii=False), encoding='utf-8')

            before_tiers = tp.read_text(encoding='utf-8')
            rc = asl.main(['--check', '--tiers', str(tp), '--runtime', str(rp),
                           '--situation', str(sp), '--glossary', str(gp), str(cp)])
            self.assertEqual(rc, 0)
            self.assertEqual(tp.read_text(encoding='utf-8'), before_tiers)

            rc = asl.main(['--tiers', str(tp), '--runtime', str(rp),
                           '--situation', str(sp), '--glossary', str(gp), str(cp)])
            self.assertEqual(rc, 0)
            t_out = json.loads(tp.read_text(encoding='utf-8'))['lines']
            self.assertEqual(len(t_out), 1)
            self.assertEqual(t_out[0]['id'], 'reimu.adult.sc_ev_a_warm_1')
            self.assertEqual(t_out[0]['basis'], 'eh19_p003_b02 + nzh_N57#lost')
            self.assertNotIn('source_zh', t_out[0])
            self.assertNotIn('SECRET', tp.read_text(encoding='utf-8'))

            s_raw = sp.read_text(encoding='utf-8')
            self.assertNotIn('MUST NOT APPEAR', s_raw)
            self.assertNotIn('ev_a.shared', s_raw)
            s_out = json.loads(s_raw)
            self.assertEqual(len(s_out['lines']), 1)
            self.assertEqual(s_out['lines'][0]['id'], 'sc_ev_a_1')
            self.assertTrue(s_out['lines'][0]['shared_runtime'])
            self.assertEqual(s_out['lines'][0]['basis'], ['nzh_N57#lost'])

    def test_refuses_unjudged_old_id(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tp, rp, sp, gp = write_fixture(root)
            chapter = {'chapter': 'demo', 'lines': [], 'old': [{'id': 'ev_a.shared', 'verdict': 'keep'}]}
            cp = root / 'ch.json'
            cp.write_text(json.dumps(chapter, ensure_ascii=False), encoding='utf-8')
            rc = asl.main(['--tiers', str(tp), '--runtime', str(rp),
                           '--situation', str(sp), '--glossary', str(gp), str(cp)])
            self.assertEqual(rc, 1)

    def test_refuses_banned_word_and_unknown_variant_and_local_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tp, rp, sp, gp = write_fixture(root)
            for bad_line in (
                {'event': 'ev_a', 'species': '*', 'age': '*', 'zh': '幻想乡好远', 'ja': 'とおい', 'en': 'Far', 'source_id': 's1'},
                {'event': 'ev_a', 'species': '*', 'age': '*', 'variant': 'bogus_var', 'zh': '在哪', 'ja': 'どこ', 'en': 'Where', 'source_id': 's1'},
                {'event': 'ev_a', 'species': '*', 'age': '*', 'zh': '在哪', 'ja': 'どこ', 'en': 'Where', 'source_id': 'F:/yukkuri/.local/a.jsonl'},
                {'event': 'ev_a', 'species': '*', 'age': '*', 'zh': '为了平安', 'ja': 'ぶじ', 'en': 'Safe', 'source_id': 's1'},
            ):
                chapter = {
                    'chapter': 'demo',
                    'lines': [bad_line],
                    'old': [
                        {'id': 'reimu.adult.old_ev_1', 'verdict': 'keep'},
                        {'id': 'ev_a.shared', 'verdict': 'keep'},
                    ],
                }
                cp = root / 'ch.json'
                cp.write_text(json.dumps(chapter, ensure_ascii=False), encoding='utf-8')
                rc = asl.main(['--tiers', str(tp), '--runtime', str(rp),
                               '--situation', str(sp), '--glossary', str(gp), str(cp)])
                self.assertEqual(rc, 1, f'Should have refused {bad_line}')

    def test_refuses_coverage_gap(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tp, rp, sp, gp = write_fixture(root)
            chapter = {
                'chapter': 'demo',
                'lines': [],
                'old': [
                    {'id': 'reimu.adult.old_ev_1', 'verdict': 'keep'},
                    {'id': 'ev_a.shared', 'verdict': 'drop'},
                ],
            }
            cp = root / 'ch.json'
            cp.write_text(json.dumps(chapter, ensure_ascii=False), encoding='utf-8')
            rc = asl.main(['--tiers', str(tp), '--runtime', str(rp),
                           '--situation', str(sp), '--glossary', str(gp), str(cp)])
            self.assertEqual(rc, 1)

    def test_add_only_skips_exact_duplicates_and_unjudged(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            tp, rp, sp, gp = write_fixture(root)
            chapter = {
                'chapter': 'more_demo',
                'title_zh': '补充',
                'lines': [
                    {'event': 'ev_a', 'species': 'reimu', 'age': 'adult',
                     'zh': '喂', 'ja': 'おーい', 'en': 'Hey', 'source_id': 'P'},
                    {'event': 'ev_a', 'species': 'reimu', 'age': 'adult',
                     'zh': '新句子哟', 'ja': 'あたらしい よ', 'en': 'New line', 'source_id': 'P'},
                    {'event': 'ev_a', 'species': '*', 'age': '*',
                     'zh': '在哪呀', 'ja': 'どこ', 'en': 'Where?', 'source_id': 'P'},
                ],
                'old': [],
            }
            cp = root / 'more.json'
            cp.write_text(json.dumps(chapter, ensure_ascii=False), encoding='utf-8')
            rc = asl.main(['--add-only', '--tiers', str(tp), '--runtime', str(rp),
                           '--situation', str(sp), '--glossary', str(gp), str(cp)])
            self.assertEqual(rc, 0)
            t_out = json.loads(tp.read_text(encoding='utf-8'))['lines']
            self.assertEqual(len(t_out), 2)
            self.assertEqual({r['chinese'] for r in t_out}, {'喂', '新句子哟'})
            s_out = json.loads(sp.read_text(encoding='utf-8'))['lines']
            self.assertEqual(len(s_out), 1)


if __name__ == '__main__':
    unittest.main()
