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
    if name == 'preg_abandoned_true':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], preg=True, partner='f1'),
            _st(2, 100, 'f1', p=[2.0, 64.0, 0.0], partner='m1'),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            _st(4, 260, 'm1', p=[0.0, 64.0, 0.0], preg=True, partner='f1'),
            _st(5, 260, 'f1', p=[15.0, 64.0, 0.0], partner='m1'),
        ]
    if name == 'preg_abandoned_false':
        return [
            _st(1, 100, 'm1', p=[0.0, 64.0, 0.0], preg=True, partner='f1'),
            _st(2, 100, 'f1', p=[2.0, 64.0, 0.0], partner='m1'),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'm1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 115, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'f1', 'k': 'ev', 'src': 'server', 'cat': 'family', 'msg': 'kin_stand target=m1', 'pos': [2, 64, 0], 'at': []},
            _st(5, 260, 'm1', p=[0.0, 64.0, 0.0], preg=True, partner='f1'),
            _st(6, 260, 'f1', p=[2.0, 64.0, 0.0], partner='m1'),
        ]
    if name == 'no_react_person_true':
        return [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
            _st(3, 180, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
        ]
    if name == 'no_react_person_false':
        return [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 120, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'person', 'msg': 'attitude EASY -> WARY person=p1', 'pos': [0, 64, 0], 'at': []},
            _st(4, 180, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
        ]
    if name == 'sleep_person_true':
        return [
            _st(1, 100, 'a1', p=[0.0, 64.0, 0.0], sleeping=True),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0], 'swing': True},
            _st(3, 160, 'a1', p=[0.0, 64.0, 0.0], sleeping=True),
        ]
    if name == 'sleep_person_false':
        return [
            _st(1, 100, 'a1', p=[0.0, 64.0, 0.0], sleeping=True),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0], 'swing': True},
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 118, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'sleep', 'msg': 'woken by danger reason=person energy=80', 'pos': [0, 64, 0], 'at': []},
            _st(4, 160, 'a1', p=[0.0, 64.0, 0.0], sleeping=False),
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
        reused_or_placeholder = set(br.REUSED_MAP.values())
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

    def test_reused_fate_skips_nonfatal_damage(self):
        for cause in ('player', 'generic', 'mob'):
            report = br.analyze_records(
                [{'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'body', 'msg': f'accepted damage cause={cause} health=10.0 -> 9.0 loss=1.0', 'pos': [0, 64, 0], 'at': []}],
                smoke_reports=[{'scene': 'fx', 'findings': [{'check': 'FATE', 'verdict': 'suspect', 'detail': f'accepted damage cause={cause} health=10.0 -> 9.0 loss=1.0', 'actor': 'a1', 't': 100}]}],
            )
            self.assertFalse(any(h['rule'] == 'fate_fail' for h in report['hits']), cause)

    def test_tuned_false_positives_stay_quiet(self):
        # Exhaustion sleep (energy < 30) deep into grief.easing (>1200t).
        grief_sleep = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course begun kind=grief strength=0.5 length=5000 about=null', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 200, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course stage kind=grief stage=easing', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 2500, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'sleep', 'msg': 'begin source=life energy=18.5 reason=energy', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'sleep_danger_anomaly' for h in br.analyze_records(grief_sleep)['hits']))
        # Internal motor actions `face <-> await` are not visual clip bounces.
        motor_bounce = [
            {'v': 1, 'run': 'fx', 'seq': i + 1, 't': 100 + i * 10, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'action', 'msg': f'start id={"face" if i % 2 == 0 else "await"} owner=x', 'pos': [0, 64, 0], 'at': []}
            for i in range(6)
        ]
        self.assertFalse(any(h['rule'] == 'clip_bounce' for h in br.analyze_records(motor_bounce)['hits']))
        # Dead corpse `state:death` face and calm `clip:hat_cradle` are not frozen faces.
        corpse_cradle = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'fs', 'src': 'server', 'from': 'state', 'id': 'death', 'face': 'blank_cry'},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a2', 'k': 'fs', 'src': 'server', 'from': 'clip', 'id': 'hat_cradle', 'face': 'closed_smile'},
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 2000, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'roam', 'msg': 'end', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'frozen_face' for h in br.analyze_records(corpse_cradle)['hits']))

    def test_seen_and_person_trace_upgrade_waiting_rules(self):
        # shaken_check while st.seen still holds the person (no prior ev row needed).
        rows = [
            _st(1, 200, 'a1', seen=['p1']),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 205, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=shaken_check class=BEAT by=none reason=turn', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertTrue(any(h['rule'] == 'false_speech_claim' for h in br.analyze_records(rows)['hits']))
        # Future st.person.perceived also suppresses strong_reaction_no_cause.
        with_person = [
            _st(1, 300, 'a1', seen=[], person={'id': 'p1', 'perceived': True, 'att': 'wary'}),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 400, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course begun kind=terror strength=0.6 length=900 about=null at=null', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'strong_reaction_no_cause' for h in br.analyze_records(with_person)['hits']))
        # Without any seen/person/event, presence of `seen` field promotes strong_reaction_no_cause from hint to rule.
        no_person = [
            _st(1, 100, 'a1', seen=[]),
            _st(2, 300, 'a1', seen=[]),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 400, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course begun kind=terror strength=0.6 length=900 about=null at=null', 'pos': [0, 64, 0], 'at': []},
        ]
        hits = [h for h in br.analyze_records(no_person)['hits'] if h['rule'] == 'strong_reaction_no_cause']
        self.assertEqual(len(hits), 1)
        self.assertEqual(hits[0]['tier'], 'rule')

    def test_person_awareness_rules_for_keep_off_and_shaken_check(self):
        # shaken_check while st.person reports perceived=True (even if st.seen is empty, e.g. heard footsteps).
        shaken = [
            _st(1, 200, 'a1', seen=[], person={'id': 'p1', 'perceived': True, 'att': 'KEEP_OFF', 'wary': 0.8, 'alert': 0.7}),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 205, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=shaken_check class=BEAT by=none reason=turn', 'pos': [0, 64, 0], 'at': []},
        ]
        sh_hits = [h for h in br.analyze_records(shaken)['hits'] if h['rule'] == 'false_speech_claim']
        self.assertEqual(len(sh_hits), 1)
        self.assertIn('person.att=KEEP_OFF', sh_hits[0]['evidence'][1])
        # Falling asleep while actively shunning a perceived person (alert >= 0.5).
        bad_sleep = [
            _st(1, 200, 'a1', person={'id': 'p1', 'perceived': True, 'att': 'KEEP_OFF', 'wary': 0.9, 'alert': 0.7}),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 205, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'sleep', 'msg': 'begin source=life energy=40 reason=energy', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertTrue(any(h['rule'] == 'sleep_danger_anomaly' for h in br.analyze_records(bad_sleep)['hits']))
        # Low-alert or EASY attitude is allowed to sleep.
        ok_sleep = [
            _st(1, 200, 'a1', person={'id': 'p1', 'perceived': True, 'att': 'EASY', 'wary': 0.1, 'alert': 0.1}),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 205, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'sleep', 'msg': 'begin source=life energy=40 reason=energy', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'sleep_danger_anomaly' for h in br.analyze_records(ok_sleep)['hits']))
        # Starting leisure/SUMO while actively shunning a perceived person (KEEP_OFF, alert >= 0.4).
        bad_leisure = [
            _st(1, 200, 'a1', person={'id': 'p1', 'perceived': True, 'att': 'KEEP_OFF', 'wary': 0.8, 'alert': 0.6}),
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 205, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'daily', 'msg': 'session reserved kind=SUNBATHE', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertTrue(any(h['rule'] == 'bad_context_bout_or_leisure' for h in br.analyze_records(bad_leisure)['hits']))
        # no_reaction_to_person works from st.person alone (empty st.seen).
        person_only = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], seen=[], person={'id': 'p1', 'perceived': True, 'att': 'EASY'}),
            _st(3, 180, 'a1', p=[0.0, 64.0, 0.0], seen=[], person={'id': 'p1', 'perceived': True, 'att': 'EASY'}),
        ]
        self.assertTrue(any(h['rule'] == 'no_reaction_to_person' for h in br.analyze_records(person_only)['hits']))
        # A pet resting quietly beside its own owner (st.owner or ev[command] owner=) is NOT a false alarm.
        with_owner = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], seen=['p1'], owner='p1'),
            _st(3, 180, 'a1', p=[0.0, 64.0, 0.0], seen=['p1'], owner='p1'),
        ]
        self.assertFalse(any(h['rule'] == 'no_reaction_to_person' for h in br.analyze_records(with_owner)['hits']))
        with_owner_ev = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 90, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'command', 'msg': 'given kind=STAY owner=p1 distance=2.0', 'pos': [0, 64, 0], 'at': []},
            _st(3, 100, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
            _st(4, 180, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
        ]
        self.assertFalse(any(h['rule'] == 'no_reaction_to_person' for h in br.analyze_records(with_owner_ev)['hits']))
        # A body pinned on the ground (`act=pinned`) is not a floating_body false alarm.
        pinned = [_st(i + 1, 100 + i, 'a1', g=False, p=[0.0, 64.0, 0.0], v=[0.0, 0.0, 0.0], animation='struggle', act={'id': 'pinned'}) for i in range(30)]
        self.assertFalse(any(h['rule'] == 'floating_body' for h in br.analyze_records(pinned, dense=True)['hits']))
        # shaken_check's own `by=#166:pile_plead_human` must not self-match as a perceived person.
        self_shaken = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 200, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=shaken_check class=BEAT by=#166:pile_plead_human reason=turn', 'pos': [0, 64, 0], 'at': ['social/PersonGoal.java:267']},
        ]
        self.assertFalse(any(h['rule'] == 'false_speech_claim' for h in br.analyze_records(self_shaken)['hits']))
        # c013 regression: fresh st.seen=[] and st.person.perceived=False supersede an older strike 129t earlier.
        c013_ok = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 5461, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 5461, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course begun kind=terror strength=0.6 length=1600 about=p1 at=null', 'pos': [0, 64, 0], 'at': []},
            _st(3, 5585, 'a1', seen=[], person={'id': 'p1', 'perceived': False, 'att': 'KEEP_OFF', 'wary': 0.8, 'alert': 0.7}),
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 5590, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=shaken_check class=BEAT by=none reason=turn', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'false_speech_claim' for h in br.analyze_records(c013_ok)['hits']))
        # Legacy log without st.seen/st.person still flags shaken_check right after a strike.
        c013_legacy = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 5461, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'threat', 'msg': 'struck stance=FLEE attacker=p1 loss=2.0 exit=true', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 5461, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'emotion', 'msg': 'course begun kind=terror strength=0.6 length=1600 about=p1 at=null', 'pos': [0, 64, 0], 'at': []},
            _st(3, 5585, 'a1'),
            {'v': 1, 'run': 'fx', 'seq': 4, 't': 5590, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'arbiter', 'msg': 'speech queued event=shaken_check class=BEAT by=none reason=turn', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertTrue(any(h['rule'] == 'false_speech_claim' for h in br.analyze_records(c013_legacy)['hits']))
        # Owner walking beside their sleeping pet (`rush`, non-swing) is not a stranger waking alarm.
        owner_walk_sleep = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [0.5, 64.0, 0.0]},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], sleeping=True, owner='p1'),
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 110, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.5, 64.0, 0.0]},
            _st(4, 160, 'a1', p=[0.0, 64.0, 0.0], sleeping=True, owner='p1'),
        ]
        self.assertFalse(any(h['rule'] == 'sleeping_through_person' for h in br.analyze_records(owner_walk_sleep)['hits']))

    def test_reused_precision_downranks_minor_churn_and_stutter(self):
        base_ev = [{'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'action', 'msg': 'end id=face outcome=INTERRUPTED why=replaced', 'pos': [0, 64, 0], 'at': []}]
        findings = [
            {'check': 'PRESENTATION', 'verdict': 'suspect', 'detail': 'animation churn', 'actor': 'a1', 't': 100, 'count': 1},
            {'check': 'PRESENTATION', 'verdict': 'suspect', 'detail': 'animation churn', 'actor': 'a2', 't': 100, 'count': 4},
            {'check': 'PROGRESS', 'verdict': 'suspect', 'detail': 'dense stutter cycles', 'actor': 'a1', 't': 100, 'cycles': 3},
            {'check': 'PROGRESS', 'verdict': 'fail', 'detail': 'dense stutter cycles', 'actor': 'a2', 't': 100, 'cycles': 6},
            {'check': 'LOOP', 'verdict': 'suspect', 'detail': 'repeated event without observed progress', 'actor': 'a1', 't': 100, 'repeats': 5},
            {'check': 'LOOP', 'verdict': 'fail', 'detail': 'repeated event without observed progress', 'actor': 'a2', 't': 100, 'repeats': 21},
        ]
        rep = br.analyze_records(base_ev, smoke_reports=[{'scene': 'fx', 'findings': findings}])
        by_key = {(h['rule'], h['actor']): h['tier'] for h in rep['hits']}
        self.assertEqual(by_key[('face_clip_churn', 'a1')], 'hint')
        self.assertEqual(by_key[('face_clip_churn', 'a2')], 'rule')
        self.assertEqual(by_key[('stutter_rub', 'a1')], 'hint')
        self.assertEqual(by_key[('stutter_rub', 'a2')], 'rule')
        self.assertEqual(by_key[('stuck_loop', 'a1')], 'hint')
        self.assertEqual(by_key[('stuck_loop', 'a2')], 'rule')

    def test_clip_owned_face_is_not_face_clip_mismatch(self):
        real_pres = br.presentation_data()
        self.assertIn('smug', real_pres['clip_own_faces'].get('sumo_ready', set()))
        self.assertIn('pursed', real_pres['clip_own_faces'].get('sumo_shove', set()))
        self.assertIn('blank_confused', real_pres['clip_own_faces'].get('stagger_sit', set()))
        pres = dict(real_pres, clip_own_faces=dict(real_pres['clip_own_faces'], sumo_shove={'landing', 'pursed'}))
        owned_ev = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev',
             'src': 'server', 'cat': 'presentation',
             'msg': 'fit reason=clip rule=M1 face=landing clip=sumo_shove fit=confront family=sad intensity=2',
             'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'face_clip_mismatch' for h in br.analyze_records(owned_ev, pres=pres)['hits']))
        bad_ev = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev',
             'src': 'server', 'cat': 'presentation',
             'msg': 'fit reason=clip rule=M1 face=afraid clip=sumo_shove fit=confront family=fear intensity=2',
             'pos': [0, 64, 0], 'at': []},
        ]
        self.assertTrue(any(h['rule'] == 'face_clip_mismatch' for h in br.analyze_records(bad_ev, pres=pres)['hits']))

    def test_check_moments_catches_broken_rows(self):
        real_issues = br.check_moments()
        self.assertEqual(real_issues, [])
        fake_pres = dict(
            br.presentation_data(),
            moments={
                'bad_pair': {'steps': [{'clip': 'lunge_ram', 'faces': [[0, 'afraid']]}]},
                'bad_face': {'steps': [{'clip': 'idle', 'faces': [[0, 'no_such_face']]}]},
            },
            behaviors={'b1': 'missing_row'},
            reactions={},
            performances={'p1': {'rows': [{'row': 'missing_perf_row'}]}},
        )
        found = br.check_moments(fake_pres)
        rows = {it['row'] for it in found}
        self.assertEqual(rows, {'bad_pair', 'bad_face', 'behaviors.b1', 'performances.p1'})

    def test_wp_rules_1226_precision_fixes(self):
        # frozen_face caps each fs run at life out=scope_exit instead of stretching to win_end.
        exited = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'fs', 'src': 'server', 'from': 'reaction', 'id': 'need_tell', 'face': 'look_down'},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 105, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'life', 'src': 'server', 'out': 'scope_exit'},
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 2000, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a2', 'k': 'ev', 'src': 'server', 'cat': 'roam', 'msg': 'end', 'pos': [0, 64, 0], 'at': []},
        ]
        self.assertFalse(any(h['rule'] == 'frozen_face' for h in br.analyze_records(exited)['hits']))
        # Background mind:unease teary after fear.give_way_notice (which showed pursed) is not blamed on give_way_notice.
        bg_tears = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'pf', 'src': 'server', 'sem': 'fear.give_way_notice', 'row': 'fear_idle_pursed_short_t12_amb', 'shown': True, 'facts': {'line': ''}, 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 101, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'fs', 'src': 'server', 'from': 'row', 'id': 'fear_idle_pursed_short_t12_amb', 'face': 'pursed'},
            {'v': 1, 'run': 'fx', 'seq': 3, 't': 115, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'fs', 'src': 'server', 'from': 'mind', 'id': 'unease', 'face': 'teary'},
        ]
        self.assertFalse(any(h['rule'] == 'disproportionate_feeling' for h in br.analyze_records(bg_tears)['hits']))
        # Tears directly authored by the minor performance row still hit.
        row_tears = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'pf', 'src': 'server', 'sem': 'fear.give_way_notice', 'row': 'fear_idle_teary_short', 'shown': True, 'facts': {'line': ''}, 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 101, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'fs', 'src': 'server', 'from': 'row', 'id': 'fear_idle_teary_short', 'face': 'teary'},
        ]
        self.assertTrue(any(h['rule'] == 'disproportionate_feeling' for h in br.analyze_records(row_tears)['hits']))
        # Owner swinging beside sleeping pet without striking it (e.g. petting) is not a stranger waking alarm.
        owner_swing = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0], 'swing': True},
            _st(2, 100, 'a1', p=[0.0, 64.0, 0.0], sleeping=True, owner='p1'),
            _st(3, 160, 'a1', p=[0.0, 64.0, 0.0], sleeping=True, owner='p1'),
        ]
        self.assertFalse(any(h['rule'] == 'sleeping_through_person' for h in br.analyze_records(owner_swing)['hits']))
        # Actor that already reacted to this person within 600t (e.g. WARY / human watch before lead struggle) is not flagged.
        prior_person = [
            {'v': 1, 'run': 'fx', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'a1', 'k': 'ev', 'src': 'server', 'cat': 'person', 'msg': 'attitude EASY -> WARY person=p1', 'pos': [0, 64, 0], 'at': []},
            {'v': 1, 'run': 'fx', 'seq': 2, 't': 200, 'dim': 'minecraft:overworld', 'win': 'fx', 'u': 'p1', 'k': 'pl', 'src': 'server', 'p': [2.0, 64.0, 0.0]},
            _st(3, 200, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
            _st(4, 280, 'a1', p=[0.0, 64.0, 0.0], seen=['p1']),
        ]
        self.assertFalse(any(h['rule'] == 'no_reaction_to_person' for h in br.analyze_records(prior_person)['hits']))


if __name__ == '__main__':
    unittest.main()
