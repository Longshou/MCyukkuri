"""Unit tests for scripts/behaviour_diff.py."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import behaviour_diff as bd


def _fp(scene, seed, face_share, perfs, said=None, intents=None, fates=(), dist=2.0, ticks=None):
    return dict(
        schema=1, scene=scene, seed=seed, win_start=100, duration_ticks=1000,
        roles={
            'actor': dict(
                perf_order=list(perfs),
                perf_counts={p: 1 for p in perfs},
                face_share=face_share,
                act_share={'waddle': 0.5, 'idle': 0.5},
                events_said=said or {},
                intent_ends=intents or {},
                distances=dict(total_move=dist, net_move=dist, max_from_start=dist),
                fates=list(fates),
                survived=not fates,
                final_hp=10.0 if not fates else 0.0,
                first_ticks=ticks or {},
            )
        },
    )


class BehaviourDiffTest(unittest.TestCase):
    def test_seed_noise_is_filtered_out(self):
        base = [
            _fp('s1', 1, {'neutral': 0.6, 'happy': 0.4}, ['a', 'b'], dist=2.0),
            _fp('s1', 2, {'neutral': 0.4, 'happy': 0.6}, ['a', 'b'], dist=4.0),
        ]
        new = [
            _fp('s1', 3, {'neutral': 0.5, 'happy': 0.5}, ['a', 'b'], dist=3.0),
        ]
        self.assertIsNone(bd.compare_scene('s1', base, new))

    def test_real_change_is_ranked_with_tick_and_sentence(self):
        base = {
            'unchanged': [_fp('unchanged', 1, {'neutral': 0.8}, ['a']), _fp('unchanged', 2, {'neutral': 0.7}, ['a'])],
            'minor_face': [_fp('minor_face', 1, {'neutral': 0.9}, ['a']), _fp('minor_face', 2, {'neutral': 0.85}, ['a'])],
            'fatal': [_fp('fatal', 1, {'neutral': 0.9}, ['a']), _fp('fatal', 2, {'neutral': 0.9}, ['a'])],
        }
        new = {
            'unchanged': [_fp('unchanged', 3, {'neutral': 0.75}, ['a'])],
            'minor_face': [_fp('minor_face', 3, {'neutral': 0.3, 'afraid': 0.7}, ['a'], ticks={'face:afraid': 120})],
            'fatal': [_fp('fatal', 3, {'neutral': 0.9}, ['a'], fates=('fate death',), ticks={'fate:fate death': 240})],
        }
        diffs = bd.compare_stores(base, new)
        self.assertEqual([d['scene'] for d in diffs], ['fatal', 'minor_face'])
        self.assertEqual(diffs[0]['tick'], 240)
        self.assertIn('fate death', diffs[0]['sentence'])
        self.assertEqual(diffs[1]['tick'], 120)
        self.assertIn('afraid', diffs[1]['sentence'])

    def test_store_record_and_cli_compare(self):
        with tempfile.TemporaryDirectory() as tmp:
            store = Path(tmp) / 'fp'
            bd.record_fingerprints('base111', [_fp('s1', 1, {'neutral': 0.9}, ['a'])], store=store)
            bd.record_fingerprints('new222', [_fp('s1', 2, {'neutral': 0.2, 'cry': 0.8}, ['a', 'b'], ticks={'perf:b': 55})], store=store)
            out = Path(tmp) / 'diff.json'
            rc = bd.main(['compare', 'base111', 'new222', '--store', str(store), '--output', str(out)])
            self.assertEqual(rc, 0)
            payload = json.loads(out.read_text(encoding='utf-8'))
            self.assertEqual(len(payload['changed']), 1)
            self.assertEqual(payload['changed'][0]['scene'], 's1')


if __name__ == '__main__':
    unittest.main()
