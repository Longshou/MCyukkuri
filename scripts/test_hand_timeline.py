#!/usr/bin/env python
"""Unit tests for scripts/hand_timeline.py and the recorded original it guards."""
import copy
import json
import sys
import unittest

sys.dont_write_bytecode = True
import hand_timeline as hand

UID = '9ce50d50-2342-3690-1932-c0c7a8480016'


def state(tick, **what):
    return 'x [trace] ' + json.dumps(dict(v=1, t=tick, u=UID, k='st', st=what), separators=(',', ':'))


def event(tick, text, kind='interaction'):
    return f'[Server thread/INFO] [x/]: [{kind}] reimu #7 uuid={UID} t={tick} dim=minecraft:overworld pos=1, 64, -3 {text}'


LOG = [
    'x [trace] ' + json.dumps(dict(v=1, t=90, u=UID, k='pr', species='reimu', stage='adult'), separators=(',', ':')),
    state(90, face='neutral', animation='idle'),
    event(100, 'operation started; actor=a pose=LIFT duration=-1'),
    state(101, face='surprise'),
    event(120, 'squeeze started; actor=a held=20 sites=2'),
    state(120, face='squeezed_frown', animation='struggle'),
    event(130, 'line event=kin_grip_cry line=l key=k until=150 shown=x', 'speech'),
    state(160, face='mouth_full_worried'),
    event(190, 'squeeze vomit; actor=a lost=1'),
    state(190, face='squeezed_sob'),
    event(220, 'squeeze eased; actor=a ticks=100'),
    state(220, face='teary_frown'),
    event(260, 'operation ended; actor=a pose=LIFT elapsed=160 remaining=1 reason=released'),
    state(261, face='afraid'),
]


def with_face(run, was, now, phases=('squeeze 1',)):
    out = copy.deepcopy(run)
    for hold in out.values():
        for phase in hold['phases']:
            for row in phase['face']:
                if phase['phase'] in phases and row[2] == was:
                    row[2] = now
    return out


class HandTimelineTest(unittest.TestCase):
    def setUp(self):
        self.run_ = hand.timeline(LOG)

    def test_a_hold_is_cut_into_phases_with_all_that_shows(self):
        (hold,) = self.run_.values()
        self.assertEqual('reimu/adult', hold['name'])
        self.assertEqual(['held', 'squeeze 1', 'eased 1', 'down'], [p['phase'] for p in hold['phases']])
        squeeze = hold['phases'][1]
        self.assertEqual([[0, 40, 'squeezed_frown'], [40, 30, 'mouth_full_worried'], [70, 30, 'squeezed_sob']], [row[:3] for row in squeeze['face']])
        self.assertEqual([[10, 0, 'line: kin_grip_cry'], [70, 0, 'comes out: squeeze vomit']], squeeze['event'])

    def test_a_lost_face_is_a_fault(self):
        gone = hand.lost([self.run_], [with_face(self.run_, 'mouth_full_worried', 'squeezed_frown')])
        self.assertEqual([('reimu/adult', 'squeeze 1', 'face', 'mouth_full_worried', 30, 0)], gone)
        self.assertEqual([], hand.lost([self.run_], [self.run_]))

    def test_only_the_users_exceptions_are_allowed(self):
        self.assertEqual([], hand.lost([self.run_], [with_face(self.run_, 'squeezed_frown', 'squeezed_sob')]), 'd')
        leaked = with_face(self.run_, 'squeezed_frown', 'leak_flow')
        self.assertEqual([], hand.lost([leaked], [self.run_]), 'a')
        cross = with_face(self.run_, 'squeezed_frown', 'angry')
        self.assertEqual([], hand.lost([cross], [self.run_]), 'c')
        self.assertEqual([('reimu/adult', 'squeeze 1', 'angry', 0, 40)], hand.angered([cross]))
        self.assertEqual('', hand.allowed('held', 'squeezed_frown', 'reaction:', 'squeezed_sob'), 'the mouth opens in a crushing hand only')
        self.assertFalse(hand.angry('impact'), 'eyes shut by a blow are no anger')

    def test_no_meal_in_a_hand_that_squeezes(self):
        self.assertEqual([], hand.fed([self.run_]))
        eats = copy.deepcopy(self.run_)
        next(iter(eats.values()))['phases'][2]['clip'] = [[5, 20, 'eat', '']]
        self.assertEqual([('reimu/adult', 'eased 1', 'eat', 5, 20)], hand.fed([eats]))

    def test_a_beat_that_moved_a_little_is_the_same_beat(self):
        later = copy.deepcopy(self.run_)
        rows = next(iter(later.values()))['phases'][1]['face']
        rows[0][1], rows[1][0], rows[1][1] = 48, 48, 22
        self.assertEqual({}, dict(hand.compare_phase(next(iter(self.run_.values()))['phases'][1], next(iter(later.values()))['phases'][1])))


class RecordedOriginalTest(unittest.TestCase):
    """The original itself: what the user knows by heart is in it, and taking any of it away is noticed."""

    @classmethod
    def setUpClass(cls):
        cls.original = hand.recorded()

    def test_the_original_shows_the_whole_course_of_every_body(self):
        # The later runs of `squeeze_pain` are without the kotatsu: in them she still ate in the hand.
        for scene, bodies in (('squeeze_pain', 3), ('squeeze_leak', 2)):
            for run in self.original[scene][:3]:
                squeezed = [hold for hold in run.values() if hold['phases'][-1]['phase'] == 'down']
                self.assertEqual(bodies, len(squeezed), scene)
                for hold in squeezed:
                    seen = {row[2] for phase in hold['phases'] for row in phase['face']}
                    self.assertIn('mouth_full_worried', seen, f"{scene} {hold['name']}: the white face that holds the filling back")

    def test_the_original_against_itself_has_nothing_lost(self):
        for scene, runs in self.original.items():
            for run in runs:
                self.assertEqual([], hand.lost(runs, [run]), scene)
            self.assertEqual([], hand.fed(runs), scene)

    def test_the_four_faces_the_last_round_took_away_are_missed(self):
        runs = self.original['squeeze_pain']
        phases = {phase['phase'] for hold in runs[0].values() for phase in hold['phases']}
        without = [with_face(run, 'mouth_full_worried', 'squeezed_frown', phases) for run in runs]
        self.assertGreaterEqual(len(hand.lost(runs, without)), 3)


if __name__ == '__main__':
    unittest.main()
