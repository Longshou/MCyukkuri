"""Receipts added to the smoke verifiers (LAG, PROGRESS, JUMP, LEDGER) and the bad inputs each must still catch.

Source: the factory_back_half and carrion smoke runs of wp-manju-tier (instance-b620d674ea72, instance-245415191115):
the cold tick that releases the scene hold, a stationary grief course, a body riding a minecart, and the corpse meal handover.
"""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
import smoke_checks as checks
import timeline
from cases import record, state, HOST

CART = '00000000-0000-0000-0000-0000000000c1'
RELEASE = 40


def lag_verdicts(slow_tick, ms=570.0, window='fixture'):
    rows = [record('win', 0, None, scene='fixture', field='land'), state(0), state(RELEASE + 100),
            record('ev', RELEASE, None, cat='scenario', msg='hold off mobs=2'),
            record('lag', slow_tick, None, ms=ms, rec_ms=.6) | {'win': window}]
    report = checks.observations(rows)
    return [f['verdict'] for f in report['findings'] if f['check'] == 'LAG'], \
        next(f['verdict'] for f in report['summary'] if f['check'] == 'LAG')


class Lag(unittest.TestCase):
    def test_the_hold_release_tick_is_harness_warm_up(self):
        findings, summary = lag_verdicts(RELEASE)
        self.assertEqual(findings, ['pass'])
        self.assertEqual(summary, 'pass')

    def test_a_slow_tick_after_or_before_the_release_still_fails(self):
        for tick in (RELEASE + 1, RELEASE + 79, RELEASE - 1, 0):
            findings, summary = lag_verdicts(tick)
            self.assertEqual((findings, summary), (['fail'], 'fail'), tick)

    def test_a_server_stall_on_the_release_tick_still_fails(self):
        rows = [record('win', 0, None, scene='fixture', field='land'), state(0), state(100),
                record('ev', RELEASE, None, cat='scenario', msg='hold off mobs=2'),
                record('lag', RELEASE, None, stall_ms=6000, stack=['fixture.Block.wait'])]
        report = checks.observations(rows)
        self.assertEqual(next(f['verdict'] for f in report['summary'] if f['check'] == 'LAG'), 'fail')

    def test_another_windows_release_does_not_excuse_the_tick(self):
        self.assertEqual(lag_verdicts(RELEASE, window='other')[1], 'fail')

    def test_a_scene_staged_release_later_in_the_window_is_scene_work(self):
        rows = [record('win', 0, None, scene='fixture', field='land'), state(0), state(RELEASE + 300),
                record('ev', RELEASE, None, cat='scenario', msg='hold off mobs=2'),
                record('ev', RELEASE + 200, None, cat='scenario', msg='hold off mobs=1'),
                record('lag', RELEASE + 200, None, ms=570.0, rec_ms=.6)]
        report = checks.observations(rows)
        self.assertEqual(next(f['verdict'] for f in report['summary'] if f['check'] == 'LAG'), 'fail')


def grief(count, step=20, total=3583, kind='grief'):
    return [record('ch', t, key='mood.feeling', a=f'{kind} stage=peak strength=0.18 elapsed={t - step}/{total} about=x' if t else 'none',
                   b=f'{kind} stage=peak strength=0.18 elapsed={t}/{total} about=x') for t in range(0, count, step)]


class Progress(unittest.TestCase):
    rows = [state(t, goals=['CourseGoal@3'], behavior='mourn') for t in range(1300)]

    def verdicts(self, records, rows=None):
        return {f['verdict'] for f in checks.progress(timeline.states(rows or self.rows), records)}

    def test_stationary_course_with_advancing_elapsed_is_progress(self):
        self.assertFalse(self.verdicts(grief(1300)))
        labelled = [state(t, goals=['EmotionCourse.CourseGoal(peak)@3'], behavior='mourn') for t in range(1300)]
        self.assertFalse(self.verdicts(grief(1300), labelled))

    def test_course_whose_elapsed_does_not_advance_still_fails(self):
        frozen = [record('ch', 20, key='mood.feeling', a='none', b='grief stage=peak strength=0.18 elapsed=20/3583 about=x')]
        self.assertIn('fail', self.verdicts(frozen))
        self.assertIn('fail', self.verdicts([]))
        reset = [r | {'b': r['b'].replace(f"elapsed={r['t']}/", 'elapsed=20/')} for r in grief(1300)]
        self.assertIn('fail', self.verdicts(reset))
        backwards = [r | {'b': r['b'].replace(f"elapsed={r['t']}/", f"elapsed={4000 - r['t']}/")} for r in grief(1300)]
        self.assertIn('fail', self.verdicts(backwards))

    def test_course_clock_needs_its_course_goal_and_a_fixed_length(self):
        other = [state(t, goals=['WaitGoal@3'], behavior='mourn') for t in range(1300)]
        self.assertIn('fail', self.verdicts(grief(1300), other))
        stretching = [r | {'b': r['b'].replace('/3583', f"/{3583 + r['t']}")} for r in grief(1300)]
        self.assertIn('fail', self.verdicts(stretching))

    def test_another_actors_course_does_not_count(self):
        self.assertIn('fail', self.verdicts([r | {'u': HOST} for r in grief(1300)]))

    def test_a_course_restarting_in_a_loop_is_not_progress(self):
        # A terror course re-triggered every 100 ticks: elapsed rises inside each cycle, then starts over (same total).
        def loop(cycle):
            out = []
            for start in range(0, 1300, cycle):
                for t in range(start, min(start + cycle, 1300), 20):
                    out.append(record('ch', t, key='mood.feeling', a='x',
                                      b=f'terror stage=onset strength=0.40 elapsed={t - start + 14}/1200 about=x'))
            return out
        self.assertIn('fail', self.verdicts(loop(100)))
        # Each cycle a little longer, so a later cycle passes the elapsed it had reached before: still a loop.
        growing, start, cycle = [], 0, 100
        while start < 1300:
            growing += [record('ch', t, key='mood.feeling', a='x', b=f'terror stage=onset strength=0.40 elapsed={t - start + 14}/1200 about=x')
                        for t in range(start, min(start + cycle, 1300), 20)]
            start, cycle = start + cycle, cycle + 40
        self.assertIn('fail', self.verdicts(growing))

    def test_ended_course_stops_counting(self):
        ended = grief(100) + [record('ch', 100, key='mood.feeling', a='grief stage=peak strength=0.18 elapsed=80/3583 about=x', b='none')]
        self.assertIn('fail', self.verdicts(ended))

    def test_chunk_paused_entity_with_frozen_tick_count_does_not_trigger_progress(self):
        # Entity crosses a force-loaded chunk border: world tick advances 3431t, entity tickCount stays frozen.
        paused = [state(t, tc=120, v=[-0.12, 0, 0], int={'id': 'flee'}) for t in range(3432)]
        self.assertFalse(self.verdicts([], paused))

    def test_ticking_stuck_entity_with_advancing_tick_count_still_fails(self):
        stuck = [state(t, tc=100 + t, int={'id': 'travel'}) for t in range(1202)]
        self.assertIn('fail', self.verdicts([], stuck))
        suspect = [state(t, tc=100 + t, int={'id': 'travel'}) for t in range(601)]
        self.assertEqual(self.verdicts([], suspect), {'suspect'})

    def test_pause_mid_interval_counts_only_simulated_entity_ticks(self):
        # 200 simulated ticks, 2000 paused ticks, 200 simulated ticks -> 400 simulated ticks (< 600): pass.
        rows = ([state(t, tc=100 + t, int={'id': 'travel'}) for t in range(200)]
                + [state(200 + i, tc=300, int={'id': 'travel'}) for i in range(2000)]
                + [state(2200 + i, tc=300 + i, int={'id': 'travel'}) for i in range(200)])
        self.assertFalse(self.verdicts([], rows))
        # Resuming past 600 simulated ticks still flags suspect, and past 1200 flags fail.
        rows += [state(2400 + i, tc=500 + i, int={'id': 'travel'}) for i in range(250)]
        self.assertEqual(self.verdicts([], rows), {'suspect'})
        rows += [state(2650 + i, tc=750 + i, int={'id': 'travel'}) for i in range(600)]
        self.assertIn('fail', self.verdicts([], rows))

    def test_pause_after_suspect_does_not_spam_or_escalate_to_fail(self):
        rows = ([state(t, tc=t, int={'id': 'travel'}) for t in range(601)]
                + [state(601 + i, tc=600, int={'id': 'travel'}) for i in range(1000)])
        findings = checks.progress(timeline.states(rows), [])
        self.assertEqual([f['verdict'] for f in findings], ['suspect'])
        self.assertEqual(findings[0]['t'], 600)

    def test_tc_validated_by_timeline_schema(self):
        bad = state(0, tc='not-a-number')
        with self.assertRaises(ValueError):
            timeline.validate(bad)
        bad_bool = state(0, tc=True)
        with self.assertRaises(ValueError):
            timeline.validate(bad_bool)
        timeline.validate(state(0, tc=42))


def ride(snap=0.0, vp=True, veh=CART, steps=8):
    rows = []
    for t in range(steps):
        height = 64.0 - (snap if t >= 4 else 0)
        rows.append(state(t, p=[0.3 * t, height, 0], v=[0, 0, 0], veh=veh, **({'vp': [0.3 * t, 64.0, 0]} if vp else {})))
    return rows


class Jump(unittest.TestCase):
    def verdicts(self, rows):
        return {f['verdict'] for f in checks.jumps(timeline.states(rows)) if f['verdict'] != 'no-evidence'}

    def test_rider_moves_with_its_vehicle(self):
        self.assertFalse(self.verdicts(ride()))

    def test_without_vehicle_position_the_cart_motion_is_still_unexplained(self):
        self.assertTrue(self.verdicts(ride(vp=False)))

    def test_snap_on_the_seat_is_still_found(self):
        self.assertEqual(self.verdicts(ride(snap=.5)), {'suspect'})
        self.assertEqual(self.verdicts(ride(snap=1.5)), {'fail'})

    def test_the_small_settle_stays_below_the_report_line(self):
        self.assertFalse(self.verdicts(ride(snap=.05)))

    def test_a_snapping_vehicle_is_not_excused(self):
        rows = ride()
        for row in rows[4:]:
            row['st']['p'][0] += 3
            row['st']['vp'][0] += 3
        self.assertEqual(self.verdicts(rows), {'fail'})

    def test_vehicle_change_between_ticks_is_not_excused(self):
        rows = ride()
        rows[4]['st']['veh'] = HOST
        self.assertTrue(self.verdicts(rows))


BODY = '00000000-0000-0000-0000-0000000000b1'


def meal(item='body_food:fresh', receipt=None, swallow=True):
    mouth = {'mouth': [{'item': item, 'n': 1.0}]}
    rows = [state(0), state(10, hold=mouth), state(70)]
    if receipt:
        rows.append(record('ev', 10, cat='cannibal', msg=receipt))
    if swallow:
        rows.append(record('ev', 70, cat='meal', msg='swallowed bodyFood portions=1.0 odor=30 nutrition=2.0 -> 52.0'))
    return rows


class Ledger(unittest.TestCase):
    def verdicts(self, rows):
        return {f['verdict'] for f in checks.ledger(rows, timeline.states(rows))}

    body = f'body meal handed off body={BODY} offered=false rot=fresh bite=1 portions=1.0 nutrition=2.0'
    hunt = f'hunt meal handed off prey={BODY} health=10.0 -> 9.0 bite=1 portions=1.0'

    def test_handover_receipts_explain_the_corpse_portion_in_the_mouth(self):
        for receipt in (self.body, self.hunt):
            self.assertFalse(self.verdicts(meal(receipt=receipt)), receipt)
            self.assertFalse(self.verdicts(meal(item='body_food:rotten', receipt=receipt)), receipt)

    def test_without_the_receipt_the_portion_is_still_unexplained(self):
        self.assertIn('fail', self.verdicts(meal()))

    def test_receipt_explains_only_corpse_food(self):
        self.assertIn('fail', self.verdicts(meal(item='minecraft:apple', receipt=self.body)))

    def test_receipt_explains_only_its_own_tick(self):
        late = meal(receipt=self.body)
        late[-2]['t'] = 30
        self.assertIn('fail', self.verdicts(late))


    def returned(self, flag='true', at=70, item='body_food:fresh', why='interrupted'):
        rows = meal(item=item, receipt=self.body, swallow=False)
        rows.append(record('ev', at, cat='meal',
                           msg=f'{why} bodyFood portions=1.0 phaseTick=12 source={BODY} returned={flag}'))
        return rows

    def test_a_mouthful_returned_to_its_remains_is_explained(self):
        for why in ('interrupted', 'snatched'):
            self.assertFalse(self.verdicts(self.returned(why=why)), why)

    def test_a_mouthful_spat_out_and_lost_is_still_unexplained(self):
        self.assertIn('fail', self.verdicts(self.returned(flag='false')))

    def test_a_mouthful_that_vanishes_without_a_return_receipt_is_still_unexplained(self):
        self.assertIn('fail', self.verdicts(meal(receipt=self.body, swallow=False)))

    def test_the_return_explains_only_its_own_tick(self):
        self.assertIn('fail', self.verdicts(self.returned(at=30)))

    def test_the_return_explains_only_corpse_food(self):
        self.assertIn('fail', self.verdicts(self.returned(item='minecraft:apple')))


if __name__ == '__main__':
    unittest.main(verbosity=2)
