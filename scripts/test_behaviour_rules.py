"""Unit tests for scripts/behaviour_rules.py using fixtures under scripts/fixtures/behaviour/."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import behaviour_rules as br

FIXTURES = SCRIPTS / 'fixtures/behaviour/cases.json'


def _st(seq, t, u, **fields):
    base = {
        'tc': t, 'p': [0.0, 64.0, 0.0], 'v': [0.0, 0.0, 0.0], 'yaw': 0.0, 'by': 0.0, 'hy': 0.0,
        'g': True, 'hc': False, 'vc': False, 'step': 0.6, 'w': False, 'wr': False, 'iw': False, 'iwr': False,
        'hp': 10.0, 'att': {'kind': 'free', 'host': None, 'spot': None, 'place': 'ground'}, 'veh': None, 'vp': None,
        'act': None, 'int': None, 'goals': [], 'behavior': 'idle', 'phase': '', 'hold': {'mouth': [], 'mouthAuthority': 'components', 'carry': []},
        'dep': False, 'distress': False, 'waterPhase': 'IDLE', 'stage': 'adult', 'parents': {'mother': None, 'father': None},
        'need': {'nut': 80.0, 'en': 80.0, 'wet': 0.0}, 'scale': 1.0,
    }
    base.update(fields)
    return {'v': 1, 'run': 'fx', 'seq': seq, 't': t, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': u, 'k': 'st', 'src': 'server', 'st': base}


def _generate(name):
    if name == 'floating_true':
        return [_st(i + 1, 100 + i, 'a1', g=False, p=[0.0, 66.0, 0.0], v=[0.0, 0.0, 0.0], animation='idle') for i in range(30)]
    if name == 'floating_false':
        return [_st(i + 1, 100 + i, 'a1', g=False, p=[0.0, 66.0, 0.0], v=[0.0, 0.0, 0.0], animation='predator_hover') for i in range(30)]
    if name == 'supine_true':
        return [_st(i + 1, 100 + i, 'a1', p=[i * 0.03, 64.0, 0.0], animation='supine') for i in range(30)]
    if name == 'supine_false':
        return [_st(i + 1, 100 + i, 'a1', p=[0.0, 64.0, 0.0], animation='supine') for i in range(30)]
    if name == 'young_left_true':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(2, 100, 'c1', p=[2.0, 64.0, 0.0], stage='baby', dep=True, parents={'mother': 'm1', 'father': None}),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 105, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'flight away stand=BlockPos{x=15, y=64, z=0}', 'pos': [0, 64, 0], 'at': []},
            _st(4, 250, 'm1', p=[16.0, 64.0, 0.0], stage='adult'),
            _st(5, 250, 'c1', p=[2.0, 64.0, 0.0], stage='baby', dep=True, parents={'mother': 'm1', 'father': None}),
        ]
    if name == 'young_left_false':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(2, 100, 'c1', p=[2.0, 64.0, 0.0], stage='baby', dep=True, parents={'mother': 'm1', 'father': None}),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 105, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'flight away stand=BlockPos{x=15, y=64, z=0}', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 106, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'family', 'msg': 'carry pickup hold=mouth child=c1', 'pos': [0, 64, 0], 'at': []},
            _st(5, 250, 'm1', p=[16.0, 64.0, 0.0], stage='adult'),
            _st(6, 250, 'c1', p=[16.0, 64.5, 0.0], stage='baby', dep=True, veh='m1', att={'kind': 'held', 'host': 'm1', 'spot': None, 'place': 'ground'}, parents={'mother': 'm1', 'father': None}),
        ]
    if name == 'newborn_far_true':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(2, 100, 'c1', p=[12.0, 64.0, 0.0], stage='newborn', dep=True, parents={'mother': 'm1', 'father': None}),
            _st(3, 160, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(4, 160, 'c1', p=[12.0, 64.0, 0.0], stage='newborn', dep=True, parents={'mother': 'm1', 'father': None}),
        ]
    if name == 'newborn_far_false':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(2, 100, 'c1', p=[2.0, 64.0, 0.0], stage='newborn', dep=True, parents={'mother': 'm1', 'father': None}),
            _st(3, 160, 'm1', p=[0.0, 64.0, 0.0], stage='adult'),
            _st(4, 160, 'c1', p=[3.0, 64.0, 0.0], stage='newborn', dep=True, parents={'mother': 'm1', 'father': None}),
        ]
    if name == 'no_return_true':
        return [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'family', 'msg': 'partnership formed partner=f1 allowWidow=true', 'pos': [0, 64, 0], 'at': []},
            _st(2, 100, 'm1', p=[0.0, 64.0, 0.0]),
            _st(3, 100, 'f1', p=[2.0, 64.0, 0.0]),
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            _st(5, 500, 'm1', p=[0.0, 64.0, 0.0]),
            _st(6, 500, 'f1', p=[14.0, 64.0, 0.0]),
            _st(7, 900, 'm1', p=[0.0, 64.0, 0.0]),
            _st(8, 900, 'f1', p=[14.0, 64.0, 0.0]),
        ]
    if name == 'no_return_false':
        return [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'family', 'msg': 'partnership formed partner=f1 allowWidow=true', 'pos': [0, 64, 0], 'at': []},
            _st(2, 100, 'm1', p=[0.0, 64.0, 0.0]),
            _st(3, 100, 'f1', p=[2.0, 64.0, 0.0]),
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            _st(5, 450, 'm1', p=[0.0, 64.0, 0.0]),
            _st(6, 450, 'f1', p=[1.5, 64.0, 0.0]),
            _st(7, 900, 'm1', p=[0.0, 64.0, 0.0]),
            _st(8, 900, 'f1', p=[1.5, 64.0, 0.0]),
        ]
    raise AssertionError(f'Unknown generator {name}')


class BehaviourRulesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.doc = json.loads(FIXTURES.read_text(encoding='utf-8'))

    def test_fixtures_true_and_false(self):
        for case in self.doc['cases']:
            with self.subTest(case=case['id']):
                records = _generate(case['generator']) if 'generator' in case else case['records']
                report = br.analyze_records(records, dense=case.get('dense', False))
                matched = [h for h in report['hits'] if h['rule'] == case['rule']]
                if case['expect_hit']:
                    self.assertTrue(matched, f"Expected hit for {case['rule']} in {case['id']}, got {[h['rule'] for h in report['hits']]}")
                    self.assertEqual(len(matched[0]['evidence']), 2)
                else:
                    self.assertFalse(matched, f"Unexpected hit for {case['rule']} in {case['id']}: {matched}")

    def test_every_active_rule_has_true_and_false_fixture(self):
        reused_or_placeholder = set(br.REUSED_MAP.values()) | {'pregnant_kin_abandoned'}
        covered_true = {c['rule'] for c in self.doc['cases'] if c['expect_hit']}
        covered_false = {c['rule'] for c in self.doc['cases'] if not c['expect_hit']}
        for rule in br.RULES:
            if rule in reused_or_placeholder:
                continue
            self.assertIn(rule, covered_true, f'Missing true fixture for {rule}')
            self.assertIn(rule, covered_false, f'Missing false fixture for {rule}')

    def test_explain_and_cli_json_output(self):
        text = br.explain('face_clip_mismatch')
        self.assertIn('Severity: high', text)
        self.assertIn('MD38', text)
        with self.assertRaises(ValueError):
            br.explain('no_such_rule')
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / 'test.log'
            out = Path(tmp) / 'report.json'
            rows = [
                {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'cannibal', 'msg': 'started mode=CARRION body=x', 'pos': [0, 64, 0], 'at': ['social/Cannibalism.java:932']},
                {'v': 1, 'run': 'fx', 'seq': 2, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=stench class=BEAT by=none reason=turn', 'pos': [0, 64, 0], 'at': []},
            ]
            log.write_text('\n'.join(f'[00:00:00] [Server thread/INFO]: [trace] {json.dumps(r)}' for r in rows) + '\n', encoding='utf-8')
            rc = br.main([str(log), '--output', str(out)])
            self.assertEqual(rc, 0)
            payload = json.loads(out.read_text(encoding='utf-8'))
            self.assertEqual(payload['schema'], 1)
            self.assertTrue(any(h['rule'] == 'wrong_occasion_line' and h['call_site'] == 'social/Cannibalism.java:932' for h in payload['hits']))

    def test_reused_fate_skips_nonfatal_player_damage(self):
        report = br.analyze_records(
            [{'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'body', 'msg': 'accepted damage cause=player health=10.0 -> 9.0 loss=1.0', 'pos': [0, 64, 0], 'at': []}],
            smoke_reports=[{'scene': 'fx', 'findings': [{'check': 'FATE', 'verdict': 'suspect', 'detail': 'accepted damage cause=player health=10.0 -> 9.0 loss=1.0', 'actor': 'a1', 't': 100}]}],
        )
        self.assertFalse(any(h['rule'] == 'fate_fail' for h in report['hits']))


if __name__ == '__main__':
    unittest.main()
