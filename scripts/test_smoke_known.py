"""Deliberate fixtures for the known-issue ledger: KNOWN vs NEW labels, the exit gate, FIXED? hints and the
cached-baseline lookup; no game."""
import json
import re
import tempfile
import unittest
from pathlib import Path

import smoke_checks
import smoke_known

BEAT = "normal: a beat showed another face than the declared one: ['give_way_notice shown=pursed declared=surprise']"
LEDGER = [
    dict(id='4', scene='hat_sever_tearful', signature='a beat showed another face than the declared one', todo='face'),
    dict(id='1', scene='factory_line', signature=r'\bLAG=fail\b', check='LAG', todo='stall'),
    dict(id='16', scene=None, signature=None, todo='unit test reads the wrong moments.json'),
]


class Label(unittest.TestCase):
    def test_a_known_signature_labels_the_scene_known(self):
        self.assertEqual(smoke_known.label(LEDGER, 'hat_sever_tearful', [('normal: face', BEAT)]), ('KNOWN', ['4'], []))

    def test_an_extra_unknown_line_makes_the_scene_new(self):
        failures = [('normal: face', BEAT), ('missing /foo/', 'missing /foo/')]
        self.assertEqual(smoke_known.label(LEDGER, 'hat_sever_tearful', failures),
                         ('NEW', ['4'], [('missing /foo/', 'missing /foo/')]))

    def test_a_signature_of_another_scene_does_not_make_a_failure_known(self):
        self.assertEqual(smoke_known.label(LEDGER, 'hat_sever_tearful', [('missing /foo/', 'missing /foo/')])[0], 'NEW')

    def test_report_only_entries_do_not_label_failure_lines(self):
        self.assertEqual(smoke_known.label(LEDGER, 'factory_line', [('reason', 'LAG=fail')]), ('NEW', [], [('reason', 'LAG=fail')]))

    def test_a_scene_without_entries_is_new(self):
        self.assertEqual(smoke_known.label(LEDGER, 'night_sleep', [('r', 'anything')])[0], 'NEW')


class ExitGate(unittest.TestCase):
    known = dict(label='KNOWN(4)')
    new = dict(label='NEW')
    passed = dict(label='')
    flaky = dict(label='FLAKY')
    main_flaky = dict(label='MAIN-FLAKY(2/9)')

    def test_flaky_scenes_only_close_the_gate_under_strict(self):
        self.assertEqual(smoke_known.exit_code([self.flaky, self.passed]), 0)
        self.assertEqual(smoke_known.exit_code([self.flaky, self.passed], strict=True), 1)

    def test_main_flaky_keeps_the_gate_open_but_strict_counts_it(self):
        self.assertEqual(smoke_known.exit_code([self.main_flaky]), 0)
        self.assertEqual(smoke_known.exit_code([self.main_flaky], strict=True), 1)

    def test_known_failures_keep_the_gate_open(self):
        self.assertEqual(smoke_known.exit_code([self.known, self.passed]), 0)

    def test_a_new_failure_closes_the_gate(self):
        self.assertEqual(smoke_known.exit_code([self.known, self.new]), 1)

    def test_strict_closes_the_gate_on_known_failures(self):
        self.assertEqual(smoke_known.exit_code([self.known], strict=True), 1)

    def test_a_clean_run_is_zero_even_under_strict(self):
        self.assertEqual(smoke_known.exit_code([self.passed], strict=True), 0)


class Fixed(unittest.TestCase):
    def test_a_passing_scene_reports_its_line_judged_entries_fixed(self):
        self.assertEqual(smoke_known.fixed(LEDGER, 'hat_sever_tearful', True, {}), ['4'])

    def test_a_failing_scene_reports_nothing_fixed(self):
        self.assertEqual(smoke_known.fixed(LEDGER, 'hat_sever_tearful', False, {}), [])

    def test_a_report_check_that_passed_reports_its_entry_fixed(self):
        self.assertEqual(smoke_known.fixed(LEDGER, 'factory_line', True, dict(LAG='pass')), ['1'])

    def test_a_report_check_that_still_fails_keeps_its_entry(self):
        self.assertEqual(smoke_known.fixed(LEDGER, 'factory_line', True, dict(LAG='fail')), [])

    def test_a_report_check_without_evidence_is_not_called_fixed(self):
        self.assertEqual(smoke_known.fixed(LEDGER, 'factory_line', True, dict(LAG='no-evidence')), [])


class Baseline(unittest.TestCase):
    row = dict(checker='abc123', updated='2026-12-07 23:55:00', runs=2, passed=1,
               reasons={'missing /foo/': 2, 'ORPHAN': 1})

    def test_the_new_label_names_main_pass_count_and_matching_signature(self):
        self.assertEqual(smoke_known.baseline_note(self.row, ['missing /foo/']),
                         'main baseline: 1/2, same signature: yes')
        self.assertEqual(smoke_known.baseline_note(self.row, ['missing /bar/']),
                         'main baseline: 1/2, same signature: no')

    def test_a_baseline_of_another_checker_is_not_compared(self):
        self.assertEqual(smoke_known.baseline_note(self.row, ['missing /foo/'], checker='other'),
                         'main baseline: 1/2, same signature: unknown')

    def test_a_baseline_of_this_checker_is_compared(self):
        self.assertEqual(smoke_known.baseline_note(self.row, ['missing /foo/'], checker=self.row['checker']),
                         'main baseline: 1/2, same signature: yes')

    def test_no_baseline_adds_no_note(self):
        self.assertIsNone(smoke_known.baseline_note(None, ['missing /foo/']))

    def test_the_lookup_lists_the_cached_pass_count_and_failure_signatures(self):
        lines = smoke_known.baseline_report(self.row, 'night_sleep', 'abcdef0123456789')
        self.assertIn('night_sleep on main abcdef012: 1/2 passed', lines[0])
        self.assertIn('  missing /foo/ (2)', lines)
        self.assertIn('  ORPHAN (1)', lines)

    def test_the_lookup_says_so_when_the_scene_has_no_cached_row(self):
        self.assertEqual(smoke_known.baseline_report(None, 'night_sleep', 'abcdef0123456789'),
                         ['No cached main baseline for night_sleep at abcdef012'])


class Counts(unittest.TestCase):
    def test_the_summary_counts_known_and_new_scenes(self):
        table = dict(a=dict(label='KNOWN(4)'), b=dict(label='NEW'), c=dict(label=''))
        self.assertEqual(smoke_known.counts(table), (1, 1))


class Ledger(unittest.TestCase):
    def test_a_broken_signature_is_refused_when_the_ledger_loads(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'smoke_known.json'
            path.write_text(json.dumps({'issues': [dict(id='1', scene='x', signature='[', todo='t')]}), encoding='utf-8')
            with self.assertRaises(re.error):
                smoke_known.issues(path)

    def test_a_scene_entry_without_a_signature_or_check_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'smoke_known.json'
            path.write_text(json.dumps({'issues': [dict(id='1', scene='x', todo='t')]}), encoding='utf-8')
            with self.assertRaises(ValueError):
                smoke_known.issues(path)

    def test_the_shipped_ledger_entries_are_complete(self):
        # The ledger grows when a known failure is found and shrinks when one is fixed: check ids are unique, not a fixed count.
        entries = smoke_known.issues()
        ids = [entry['id'] for entry in entries]
        self.assertEqual(len(ids), len(set(ids)))
        for entry in entries:
            self.assertTrue(entry['todo'])
            if entry['scene'] is None:
                self.assertIsNone(entry['signature'])
                continue
            self.assertTrue(entry['signature'])
            if entry.get('check'):
                self.assertIn(entry['check'], smoke_checks.CHECKS)


class ShippedSignatures(unittest.TestCase):
    """The shipped ledger absorbs the documented failure and nothing wider (lines as the verifiers print them)."""
    ledger = smoke_known.issues()

    def kind(self, scene, text):
        return smoke_known.label(self.ledger, scene, [('r', text)])[0]

    def test_the_documented_failures_are_known(self):
        for scene, text in (
                ('toy_contest', r'missing /uuid=9ccd45c5-d4fb-b5ab-db95-192e0c9c8c7b [^\n]*facility session started/'),
                ('toy_contest', 'the trampoline loser did not take its own turn after the winner'),
                ('toy_contest', 'the slide contest winner did not start playing after the verdict'),
                ('park_wait_switch', r'missing /uuid=3b4f4afd-d8d8-6bbe-7e35-1e7e10fa1f8a [^\n]*facility session ended kind=(?:SLIDE|CERAMIC)[^\n]*completed=true\b/'),
                ('park_wait_switch', 'wait_impatient did not switch to and complete another free facility after wait_give_up'),
                ('lead_walk', "the owner's pet never spoke lead_hurry"),
                ('rule_song_sneak', 'Bystander beat bystander_gulp was never spoken')):
            self.assertEqual(self.kind(scene, text), 'KNOWN', text)

    def test_the_fixed_face_signatures_are_now_new(self):
        # These were ledger entries removed when the shared face-rule fix landed; a recurrence is a regression, not known.
        for scene, text in (
                ("hat_sever_tearful", "normal: a beat showed another face than the declared one: ['give_way_notice shown=pursed declared=surprise']"),
                ("hat_sever_tearful", "x: a beat showed another face than the declared one: ['rebuff_turn_back shown=teary_tongue declared=cry']"),
                ('toy_contest', 'toy beat=contest_won showed pursed, declared smug'),
                ('hatless_scorn', 'beat face mismatch actor=ab-12 beat=scorn_jeer shown=closed_smile declared=smug'),
                ('park_wait_switch', 'wait_impatient beat wait_watch showed face=happy instead of declared=sparkle with no holder')):
            self.assertEqual(self.kind(scene, text), 'NEW', text)

    def test_a_different_failure_of_the_same_scene_is_new(self):
        for scene, text in (
                ('hat_sever_tearful', "x: a beat showed another face than the declared one: ['walk_out shown=a declared=b']"),
                ('hat_sever_tearful', "x: a beat showed another face than the declared one: ['give_way_notice shown=a declared=b', 'walk_out shown=a declared=b']"),
                ('toy_contest', 'toy beat=contest_won showed angry, declared smug'),
                ('toy_contest', 'toy beat=contest_lost showed pursed, declared smug'),
                ('hatless_scorn', 'beat face mismatch actor=ab-12 beat=scorn_stare shown=a declared=b'),
                ('park_wait_switch', 'wait_impatient beat wait_watch showed face=sad instead of declared=sparkle'),
                # Only the missing facility session is known; a missing beat of the same pet is a face-path regression.
                ('park_wait_switch', r'missing /uuid=3b4f4afd-d8d8-6bbe-7e35-1e7e10fa1f8a [^\n]*play beat=wait_give_up\b/'),
                ('lead_walk', "the owner's pet never showed lead_alarm"),
                ('rule_song_sneak', 'Missing bystander reaction beat=bystander_gulp for abc')):
            self.assertEqual(self.kind(scene, text), 'NEW', text)


if __name__ == '__main__':
    unittest.main()
