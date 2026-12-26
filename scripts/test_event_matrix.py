#!/usr/bin/env python
"""Unit tests for event_matrix.py and event_matrix_judge.py (no server needed)."""
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import event_matrix as matrix
import event_matrix_judge as judge


def _trace_line(t, u, k, payload):
    env = {'v': 1, 'run': 'r1', 'seq': t, 't': t, 'dim': 'minecraft:overworld', 'win': 'w1', 'u': u, 'k': k, 'src': 'server'}
    if k == 'st':
        env['st'] = payload
    else:
        env.update(payload)
    return '[trace] ' + json.dumps(env)


class EventMatrixTests(unittest.TestCase):
    def test_plan_and_sharding_partition_controls(self):
        cells, controls = matrix.generate_plan('full', 20261226)
        self.assertGreater(len(cells), 300)
        seen_events = set()
        seen_ctrl = set()
        for k in range(4):
            part = matrix._shard_slice(cells, controls, f'{k}/4')
            ev = [c['id'] for c in part if c['event'] != 'control']
            ct = [c['id'] for c in part if c['event'] == 'control']
            self.assertFalse(seen_events & set(ev))
            self.assertFalse(seen_ctrl & set(ct))
            seen_events.update(ev)
            seen_ctrl.update(ct)
        self.assertEqual(seen_events, {c['id'] for c in cells})
        self.assertEqual(seen_ctrl, {c['id'] for c in controls})

    def test_pack_batches_no_uuid_collision(self):
        cells, _ = matrix.generate_plan('full', 20261226)
        for batch in matrix.pack_batches(cells):
            mbs = [(c['moment'], c['body']) for c in batch['cells']]
            self.assertEqual(len(mbs), len(set(mbs)))
            kinds = {matrix.batch_kind(c) for c in batch['cells']}
            self.assertEqual(len(kinds), 1)

    def test_setup_commands_have_no_duplicate_family_key(self):
        cells, _ = matrix.generate_plan('full', 20261226)
        for idx, c in enumerate(cells):
            if c['moment'] == 'carry_head' or idx < 40:
                _, setup, _, _, _ = matrix._build_cell_setup(c, 0, 0, 0, game_time=100)
                for cmd in setup:
                    self.assertLessEqual(cmd.count('YukkuriFamily:'), 1, cmd)

    def test_judge_detects_no_response_vs_control(self):
        u = '11111111-1111-1111-1111-111111111111'
        lines = [
            _trace_line(10, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 20, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
            _trace_line(100, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 20, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
            _trace_line(150, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 17, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
            _trace_line(600, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 17, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
        ]
        per_cell, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c1', 'main')})
        ctrl_cell = {'id': 'ctrl', 'moment': 'awake_ease', 'event': 'control', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        ctrl_rec = judge.judge_cell(ctrl_cell, per_cell['c1'], None, errs)
        ev_cell = {'id': 'c1', 'moment': 'awake_ease', 'event': 'strike_once', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        ev_rec = judge.judge_cell(ev_cell, per_cell['c1'], ctrl_rec, errs)
        self.assertEqual(ev_rec['verdict'], 'wrong')
        self.assertTrue(any(code == 'damage_only_no_reaction' for _, code, _ in ev_rec['reasons']))
        flat_lines = [
            _trace_line(10, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 20, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
            _trace_line(100, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 20, 'sleeping': False, 'behavior': 'idle', 'face': 'normal', 'att': {'kind': 'free'}}),
        ]
        p2, e2 = judge.parse_batch_log('\n'.join(flat_lines), {u: ('c1b', 'main')})
        ev_rec2 = judge.judge_cell(ev_cell, p2['c1b'], ctrl_rec, e2)
        self.assertTrue(any(code == 'no_response_vs_control' for _, code, _ in ev_rec2['reasons']))

    def test_judge_sleep_through_blow_flagged(self):
        u = '22222222-2222-2222-2222-222222222222'
        lines = [_trace_line(t, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 18 if t >= 100 else 20, 'sleeping': True, 'behavior': 'sleep', 'face': 'sleep', 'att': {'kind': 'free'}})
                 for t in range(60, 160, 2)]
        per_cell, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c2', 'main')})
        ev_cell = {'id': 'c2', 'moment': 'asleep_nest', 'event': 'strike_once', 'body': 'timid_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rec = judge.judge_cell(ev_cell, per_cell['c2'], None, errs)
        self.assertEqual(rec['verdict'], 'wrong')
        self.assertTrue(any(code == 'sleep_through_event' for _, code, _ in rec['reasons']))

    def test_cohort_bold_timid_same_and_compare_reports(self):
        mk = lambda m, e, b, v, faces: {
            'id': f'{m}_{e}_{b}', 'moment': m, 'event': e, 'body': b, 'seed': 1, 'verdict': v,
            'changed_vs_control': True,
            'sig_dur': {'faces': faces, 'behaviors': ['threat_retreat'], 'words': ['afraid'], 'pfs': [], 'max_disp': 3.0},
        }
        recs = [
            mk('awake_ease', 'strike_once', 'bold_kind', 'ok', ['afraid']),
            mk('awake_ease', 'strike_once', 'timid_kind', 'ok', ['afraid']),
        ]
        cohorts = judge.compare_cohorts(recs)
        self.assertTrue(any(c['kind'] == 'bold_timid_same' for c in cohorts))
        with tempfile.TemporaryDirectory() as tmp:
            p1, p2 = Path(tmp) / 'a.json', Path(tmp) / 'b.json'
            p1.write_text(json.dumps({'commit': 'aaa', 'cells': [mk('awake_ease', 'strike_once', 'bold_kind', 'wrong', ['normal'])]}), encoding='utf-8')
            p2.write_text(json.dumps({'commit': 'bbb', 'cells': [mk('awake_ease', 'strike_once', 'bold_kind', 'ok', ['puff'])]}), encoding='utf-8')
            diff = judge.compare_reports(p1, p2)
            self.assertEqual(len(diff['improved']), 1)
            self.assertEqual(len(diff['regressed']), 0)

    def test_preswing_smile_ignored_and_bold_flee_flagged(self):
        u = '33333333-3333-3333-3333-333333333333'
        lines = []
        for t in range(60, 140):
            face = 'closed_smile' if t < 92 else 'afraid'
            beh = 'idle' if t < 88 else 'threat_retreat'
            lines.append(_trace_line(t, u, 'st', {'p': [0.5 + (max(0, t - 88) * 0.1), 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 20, 'sleeping': False, 'behavior': beh, 'face': face, 'att': {'kind': 'free'}}))
        per_cell, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c3', 'main')})
        ev_cell = {'id': 'c3', 'moment': 'awake_ease', 'event': 'strike_mate', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rec = judge.judge_cell(ev_cell, per_cell['c3'], None, errs)
        self.assertFalse(any(code == 'smile_during_harm' for _, code, _ in rec['reasons']))
        cohort = judge.compare_cohorts([{
            'id': 'c4', 'moment': 'awake_ease', 'event': 'strike_pregnant', 'body': 'bold_kind', 'seed': 1, 'verdict': 'ok',
            'changed_vs_control': True,
            'sig_dur': {'faces': ['afraid'], 'behaviors': ['threat_retreat'], 'words': ['afraid'], 'pfs': [], 'max_disp': 12.0},
        }])
        self.assertTrue(any(c['kind'] == 'pregnant_underweighted' for c in cohort))

    def test_tuned_judge_eliminates_known_false_positives(self):
        u = '44444444-4444-4444-4444-444444444444'
        # 1. Pre-wake sleep should NOT trigger resleep_after_danger; drifted strike_once HP drop at t=110 wakes at t=111.
        lines = []
        for t in range(60, 200):
            sl = t < 111
            hp = 10 if t < 110 else 9
            beh = 'sleep' if sl else 'flee'
            face = 'sleep' if sl else 'impact_teary'
            lines.append(_trace_line(t, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': hp, 'sleeping': sl, 'behavior': beh, 'face': face, 'att': {'kind': 'free'}}))
        per, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c_sl', 'main')})
        ev_cell = {'id': 'c_sl', 'moment': 'asleep_nest', 'event': 'strike_once', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rec = judge.judge_cell(ev_cell, per['c_sl'], None, errs)
        codes = {code for _, code, _ in rec['reasons']}
        self.assertNotIn('sleep_through_event', codes)
        self.assertNotIn('resleep_after_danger', codes)

        # 2. Sumo before fleeing should NOT trigger afraid_face_over_fight or smile_during_harm for pre-hit smug.
        lines2 = []
        for t in range(60, 140):
            beh = 'sumo_push' if t < 95 else 'threat_retreat'
            face = 'smug' if t < 95 else 'horrified'
            lines2.append(_trace_line(t, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': beh, 'face': face, 'att': {'kind': 'free'}}))
        per2, errs2 = judge.parse_batch_log('\n'.join(lines2), {u: ('c_bm', 'main')})
        ev2 = {'id': 'c_bm', 'moment': 'in_bout', 'event': 'strike_mate', 'body': 'tall', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rec2 = judge.judge_cell(ev2, per2['c_bm'], None, errs2)
        codes2 = {code for _, code, _ in rec2['reasons']}
        self.assertNotIn('afraid_face_over_fight', codes2)
        self.assertNotIn('smile_during_harm', codes2)

        # 3. Hovering predator should NOT trigger floor_air_hang.
        lines3 = [_trace_line(t, u, 'st', {'p': [0.5, 69, 0.5], 'v': [0, 0, 0], 'g': False, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': 'predator_fly', 'face': 'neutral', 'att': {'kind': 'free'}}) for t in range(60, 130)]
        per3, errs3 = judge.parse_batch_log('\n'.join(lines3), {u: ('c_pr', 'main')})
        ev3 = {'id': 'c_pr', 'moment': 'eating', 'event': 'person_go_away', 'body': 'predator', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rec3 = judge.judge_cell(ev3, per3['c_pr'], None, errs3)
        self.assertFalse(any(code == 'floor_air_hang' for _, code, _ in rec3['reasons']))

    def test_behaviour_rules_dedup_and_night_watch_json(self):
        u = '55555555-5555-5555-5555-555555555555'
        lines = [_trace_line(t, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': True, 'behavior': 'sleep', 'face': 'sleep', 'att': {'kind': 'free'}}) for t in range(60, 160, 2)]
        per, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c_dup', 'main')})
        ev_cell = {'id': 'c_dup', 'moment': 'asleep_light', 'event': 'thunder', 'body': 'timid_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 700}
        rules_hits = [
            {'rule': 'sleep_danger_anomaly', 'tier': 'rule', 'severity': 'high', 'tick': 100, 'evidence': ['dup sleep']},
            {'rule': 'false_speech_claim', 'tier': 'rule', 'severity': 'high', 'tick': 105, 'evidence': ['wrong claim']},
            {'rule': 'silent_strong_scene', 'tier': 'hint', 'severity': 'low', 'tick': 120, 'evidence': ['hint only']},
        ]
        rec = judge.judge_cell(ev_cell, per['c_dup'], None, errs, rules_hits)
        self.assertEqual(rec['cell'], 'c_dup')
        self.assertEqual(rec['rule_deduped'], 1)
        self.assertEqual(rec['rule_hints'], 1)
        self.assertEqual(len(rec['rule_hits']), 1)
        self.assertEqual(rec['rule_hits'][0]['rule'], 'false_speech_claim')
        self.assertIn('sleep_danger', rec['gap_kinds'])
        self.assertIn('speech_logic', rec['gap_kinds'])

        total, by_kind = judge.summarize_by_kind([rec])
        self.assertEqual(total, 1)
        self.assertEqual(by_kind, {'sleep_danger': 1, 'speech_logic': 1, 'unreacted_event': 1})
        with tempfile.TemporaryDirectory() as tmp:
            p1, p2 = Path(tmp) / 'old.json', Path(tmp) / 'new.json'
            ok_rec = {**rec, 'verdict': 'ok', 'reasons': [], 'gap_kinds': []}
            p1.write_text(json.dumps({'commit': 'aaa', 'cells': [rec]}), encoding='utf-8')
            p2.write_text(json.dumps({'commit': 'bbb', 'cells': [ok_rec]}), encoding='utf-8')
            diff = judge.compare_reports(p1, p2)
            self.assertEqual(diff['old_total_gaps'], 1)
            self.assertEqual(diff['new_total_gaps'], 0)
            self.assertEqual(diff['delta_total_gaps'], -1)
            self.assertEqual(len(diff['turned_ok']), 1)
            self.assertEqual(diff['by_kind']['sleep_danger'], {'old': 1, 'new': 0, 'delta': -1})

    def test_r2_setups_and_incremental_parser(self):
        # Verify juvenile age is genuinely < ADULT_START (336_000).
        juv = matrix._yk_cmd('juvenile', 0, 64, 0, '66666666-6666-6666-6666-666666666666', 'c_j', 'main')
        self.assertIn('Age:144000L', juv)
        # The five traits stand where the game reads them, in its order.
        bold = matrix._yk_cmd('bold_mean', 0, 64, 0, '66666666-6666-6666-6666-666666666666', 'c_b', 'main')
        self.assertIn('Personality:{Version:1,Innate:[I;50,15,85,30,35]', bold)
        # Verify carry_mouth / carry_braid species restrictions and cruel_then_kind dual operators.
        self.assertTrue(matrix.compatible('carry_mouth', 'strike_once', 'bold_kind'))
        self.assertFalse(matrix.compatible('carry_mouth', 'strike_once', 'bold_mean'))
        self.assertTrue(matrix.compatible('carry_braid', 'strike_once', 'bold_mean'))
        self.assertFalse(matrix.compatible('carry_braid', 'strike_once', 'bold_kind'))
        c_ck = {'id': 'c_ck', 'moment': 'awake_ease', 'event': 'cruel_then_kind', 'body': 'bold_kind', 'seed': 1}
        _, _, _, _, meta_ck = matrix._build_cell_setup(c_ck, 0, 0, 0)
        sched_ck = matrix._build_event_schedule(c_ck, meta_ck)
        flat_ck = '\n'.join(cmd for cmds in sched_ck.values() for cmd in cmds)
        self.assertIn('MatOp00', flat_ck)
        self.assertIn('MatKb00', flat_ck)
        self.assertIn('give "minecraft:apple" 1', flat_ck)
        c_ds = {'id': 'c_ds', 'moment': 'drugged_sleep', 'event': 'spray_wears_off', 'body': 'bold_kind', 'seed': 1}
        _, _, late_ds, _, _ = matrix._build_cell_setup(c_ds, 0, 0, 0)
        self.assertTrue(any('give "mcyukkuri:sleep_spray" 1' in ln for ln in late_ds))
        c_sh = {'id': 'c_sh', 'moment': 'awake_ease', 'event': 'strike_hide_return', 'body': 'bold_kind', 'seed': 1}
        _, _, _, _, meta_sh = matrix._build_cell_setup(c_sh, 0, 0, 0)
        flat_sh = '\n'.join(cmd for cmds in matrix._build_event_schedule(c_sh, meta_sh).values() for cmd in cmds)
        self.assertIn('execute positioned 12.50 64.0 0.50 run yukkuri scenario tool_operator', flat_sh)
        # Verify t_blow triggers sleep_through_event even without HP drop field.
        u = '77777777-7777-7777-7777-777777777777'
        text = '\n'.join(_trace_line(t, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': True, 'behavior': 'sleep', 'face': 'sleep', 'att': {'kind': 'free'}}) for t in range(60, 140)) + '\n'
        p_full, e_full = judge.parse_batch_log(text, {u: ('c_b', 'main')})
        p_inc, e_inc = judge.new_per_cell(), []
        mid = len(text) // 2
        nl = text.find('\n', mid) + 1
        judge.feed_log_chunk(p_inc, e_inc, text[:nl], {u: ('c_b', 'main')})
        judge.feed_log_chunk(p_inc, e_inc, text[nl:], {u: ('c_b', 'main')})
        self.assertEqual(len(p_full['c_b']['st']['main']), len(p_inc['c_b']['st']['main']))
        ev_b = {'id': 'c_b', 'moment': 'asleep_deep', 'event': 'strike_once', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 't_blow': 90, 'event_ticks': 200, 't_end': 700}
        rec_b = judge.judge_cell(ev_b, p_inc['c_b'], None, e_inc)
        self.assertTrue(any(code == 'sleep_through_event' for _, code, _ in rec_b['reasons']))

    def test_r3_hints_control_gate_bank_spawns_and_rescore(self):
        # 1. floor_doubled ignores pre-event ticks and relocate ticks; flags post-event duplication.
        u = '88888888-8888-8888-8888-888888888888'
        lines = [
            _trace_line(20, u, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': 'idle', 'face': 'neutral', 'att': {'kind': 'free'}}),
            _trace_line(20, u, 'st', {'p': [5.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': 'idle', 'face': 'neutral', 'att': {'kind': 'free'}}),
            _trace_line(90, u, 'st', {'p': [5.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': 'idle', 'face': 'neutral', 'att': {'kind': 'free'}}),
            _trace_line(90, u, 'st', {'p': [9.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': False, 'behavior': 'idle', 'face': 'neutral', 'att': {'kind': 'free'}}),
            _trace_line(90, u, 'ev', {'cat': 'body', 'msg': 'relocate cause=test'}),
        ]
        # Note distinct seq values so feed_log_chunk keeps both same-tick positions.
        lines = [ln.replace('"seq": 20', f'"seq": {20 + i}').replace('"seq": 90', f'"seq": {90 + i}') for i, ln in enumerate(lines)]
        per, errs = judge.parse_batch_log('\n'.join(lines), {u: ('c_fd', 'main')})
        ev_fd = {'id': 'c_fd', 'moment': 'awake_ease', 'event': 'person_walk_slow', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 500}
        rec_fd = judge.judge_cell(ev_fd, per['c_fd'], None, errs)
        self.assertFalse(any(c == 'floor_doubled' for _, c, _ in rec_fd['reasons']))

        # 2. carry_head accepts on_host attachment.
        self.assertTrue(judge.MOMENT_DETECT['carry_head']({'st': [{'att': {'kind': 'on_host'}}], 'ev': []}))

        # 3. drugged_sleep exempts no_response_vs_control on non-spray events.
        u2 = '99999999-9999-9999-9999-999999999999'
        sl_lines = [_trace_line(t, u2, 'st', {'p': [0.5, 64, 0.5], 'v': [0, 0, 0], 'g': True, 'w': False, 'iw': False, 'hp': 10, 'sleeping': True, 'behavior': 'sleep', 'face': 'sleep', 'att': {'kind': 'free'}}) for t in range(60, 140, 2)]
        per2, e2 = judge.parse_batch_log('\n'.join(sl_lines), {u2: ('c_ds', 'main')})
        ctrl_ds = judge.judge_cell({'id': 'ctrl_ds', 'moment': 'drugged_sleep', 'event': 'control', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 500}, per2['c_ds'], None, e2)
        ev_ds = judge.judge_cell({'id': 'c_ds', 'moment': 'drugged_sleep', 'event': 'person_run_up', 'body': 'bold_kind', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 500}, per2['c_ds'], ctrl_ds, e2)
        self.assertEqual(ev_ds['verdict'], 'ok')

        # 4. Control-gated face_clip_churn & stutter_rub, plus <80% precision & borderline happy/look_around go to hints, NEVER verdicts; harmless drown fate_fail skipped.
        hits = [
            {'rule': 'face_clip_churn', 'severity': 'med', 'tick': 100, 'evidence': 'smoke_checks PRESENTATION (suspect): animation churn'},
            {'rule': 'stutter_rub', 'severity': 'med', 'tick': 105, 'evidence': 'smoke_checks PROGRESS (suspect): no observed progress'},
            {'rule': 'fate_fail', 'severity': 'high', 'tick': 110, 'evidence': 'smoke_checks FATE (fail): fate drown (1x): [water] marisa #1 damage cause=drown health=10.0 -> 9.0'},
            {'rule': 'face_clip_mismatch', 'severity': 'high', 'tick': 115, 'evidence': 'face=happy (joy, i=3) over clip=look_around (fit=look)'},
            {'rule': 'supine_drift', 'severity': 'med', 'tick': 120, 'evidence': 'drifted 0.4m'},
        ]
        ctrl_churn = {**ctrl_ds, 'rule_hits': [{'rule': 'face_clip_churn', 'severity': 'hint'}]}
        rec_h = judge.judge_cell({'id': 'c_h', 'moment': 'swimming', 'event': 'food_appears', 'body': 'aquatic_timid', 'seed': 1, 't_start': 0, 't_event': 80, 'event_ticks': 200, 't_end': 500, 'roles': {'main': u2}}, per2['c_ds'], ctrl_churn, e2, hits)
        self.assertEqual(rec_h['verdict'], 'ok')
        self.assertEqual(rec_h['reasons'], [])
        hint_codes = {c for _, c, _ in rec_h['hints']}
        self.assertNotIn('rule_face_clip_churn', hint_codes)  # gated by control count
        self.assertIn('rule_stutter_rub', hint_codes)
        self.assertIn('rule_face_clip_mismatch', hint_codes)
        self.assertIn('rule_supine_drift', hint_codes)
        self.assertNotIn('rule_fate_fail', hint_codes)

        # 5. Pond bank spawns & searching_child wall clearance.
        c_pond = {'id': 'c_p', 'moment': 'mother_young_afloat', 'event': 'strike_mate', 'body': 'aquatic_bold', 'seed': 1}
        _, sp, _, _, _ = matrix._build_cell_setup(c_pond, 96, 0, 0)
        kin_line = next(ln for ln in sp if 'role_kin' in ln or 'mcyukkuri:' in ln and 'kin' in ln) if any('kin' in ln for ln in sp) else sp[-1]
        self.assertIn('90.00 64.00', kin_line)
        c_sc = {'id': 'c_sc', 'moment': 'searching_child', 'event': 'night_falls', 'body': 'tall', 'seed': 1}
        _, sp_sc, _, _, _ = matrix._build_cell_setup(c_sc, 96, 0, 0)
        self.assertTrue(any('95.00 64.00' in ln for ln in sp_sc))

        # 6. rescore_matrix produces identical verdict cleanup and populates setup_changed_classes in compare_reports.
        stored = {'commit': 'old', 'cells': [{
            'id': 'c_old', 'cell': 'c_old', 'moment': 'afloat_alone', 'event': 'strike_mate', 'body': 'aquatic_timid',
            'seed': 1, 't_start': 100, 't_event': 140, 'verdict': 'wrong',
            'reasons': [['wrong', 'floor_doubled', 'main emitted at two positions at t=120'],
                        ['suspicious', 'rule_stuck_loop', 'repeats=5']],
            'rule_hits': [{'rule': 'stuck_loop', 'severity': 'med', 'tick': 150, 'evidence': 'repeats=5'}],
        }]}
        rescored = judge.rescore_matrix(stored)
        self.assertEqual(rescored[0]['verdict'], 'ok')
        self.assertEqual(rescored[0]['reasons'], [])
        self.assertEqual(rescored[0]['hints'][0][1], 'rule_stuck_loop')
        with tempfile.TemporaryDirectory() as tmp:
            p1, p2 = Path(tmp) / 'o.json', Path(tmp) / 'n.json'
            p1.write_text(json.dumps({'commit': 'aaa', 'cells': rescored}), encoding='utf-8')
            p2.write_text(json.dumps({'commit': 'bbb', 'judge_version': 3, 'cells': [{**rescored[0], 'verdict': 'ok'}]}), encoding='utf-8')
            diff = judge.compare_reports(p1, p2)
            self.assertIn('afloat_alone', diff['setup_changed_classes'])


if __name__ == '__main__':
    unittest.main()
