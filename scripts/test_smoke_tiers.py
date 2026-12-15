"""The two tiers of a smoke run: the FLOOR/PATH split, the two-of-three rerun decision, the FLAKY / MAIN-FLAKY / KNOWN / NEW
verdict and the scene table the runner prints; no game."""
import unittest

import smoke_flakes as flakes
import smoke_known
import smoke_museum
import smoke_tiers as tiers

FATE = 'fate death: yukkuri_reimu cause=starve'
class Scene:
    def __init__(self, id):
        self.id = id


MISSING = 'missing /\\[family\\][^\\n]* glass farewell /'
LEDGER = [dict(id='7', scene='toy_contest', signature='glass farewell', todo='x')]


def run(scene='toy_contest', *failures, index=1):
    """A finished run whose failures are (reason, tier) pairs; none means it passed."""
    return dict(scene=scene, index=index, passed=not failures, reasons=[reason for reason, _ in failures],
                problems=[reason for reason, _ in failures], failures=[[reason, reason, tier] for reason, tier in failures])


PASS, PATH_FAIL, FLOOR_FAIL = run(), run('toy_contest', (MISSING, tiers.PATH)), run('toy_contest', (FATE, tiers.FLOOR))


class TierSplit(unittest.TestCase):
    def test_a_passing_run_has_no_tier(self):
        self.assertEqual(tiers.run_tier(PASS), '')

    def test_a_scene_expectation_failure_is_path(self):
        self.assertEqual(tiers.run_tier(PATH_FAIL), tiers.PATH)

    def test_an_undeclared_fate_is_floor(self):
        self.assertEqual(tiers.run_tier(FLOOR_FAIL), tiers.FLOOR)

    def test_one_floor_failure_makes_a_mixed_run_floor(self):
        self.assertEqual(tiers.run_tier(run('s', (MISSING, tiers.PATH), (FATE, tiers.FLOOR))), tiers.FLOOR)

    def test_runs_recorded_without_failure_tiers_are_classified_by_reason(self):
        old = lambda *reasons: dict(scene='s', passed=False, reasons=list(reasons), problems=list(reasons))
        for reason in (FATE, 'fate loop: x', 'empty log', 'ORPHAN', 'SPAWN', 'LEDGER', 'FATE', 'PROGRESS'):
            self.assertEqual(tiers.run_tier(old(reason)), tiers.FLOOR, reason)
        for reason in (MISSING, 'forbidden /x/', 'END', 'verify said no'):
            self.assertEqual(tiers.run_tier(old(reason)), tiers.PATH, reason)

    def test_the_runner_files_each_failure_under_its_tier(self):
        smoke = dict(expect=['never seen'], forbid=[], ticks=1)
        self.assertEqual([reason for reason, _ in smoke_museum.failure(smoke, 'some window\n')], ['missing /never seen/'])
        finding = lambda check: dict(check=check, verdict='fail', detail='d', actor='a', t=1)
        report = dict(findings=[finding(check) for check in ('ORPHAN', 'END', 'SPAWN', 'LEDGER', 'FATE', 'PROGRESS',
                                                              'LAG', 'VANTAGE', 'PRESENTATION', 'LOOP')])
        self.assertEqual([reason for reason, _, _ in smoke_museum.gated_problems([report])], ['ORPHAN', 'SPAWN'])
        got = smoke_museum.gated_problems([report], smoke_museum.GATING_CHECKS | {'END', 'LEDGER', 'FATE', 'PROGRESS'})
        self.assertEqual([(reason, tier) for reason, _, tier in got], [
            ('ORPHAN', tiers.FLOOR), ('END', tiers.PATH), ('SPAWN', tiers.FLOOR), ('LEDGER', tiers.FLOOR),
            ('FATE', tiers.FLOOR), ('PROGRESS', tiers.FLOOR),
        ])


class RerunDecision(unittest.TestCase):
    def test_a_clean_first_run_is_never_rerun(self):
        self.assertFalse(tiers.needs_rerun(['']))

    def test_a_path_failure_is_rerun(self):
        self.assertTrue(tiers.needs_rerun([tiers.PATH]))

    def test_a_floor_failure_is_never_rerun(self):
        self.assertFalse(tiers.needs_rerun([tiers.FLOOR]))
        self.assertFalse(tiers.needs_rerun([tiers.PATH, tiers.FLOOR]))

    def test_fail_then_pass_takes_a_third_run(self):
        self.assertTrue(tiers.needs_rerun([tiers.PATH, '']))

    def test_two_failures_stop(self):
        self.assertFalse(tiers.needs_rerun([tiers.PATH, tiers.PATH]))

    def test_two_passes_stop(self):
        self.assertFalse(tiers.needs_rerun([tiers.PATH, '', '']))

    def test_at_most_three_runs(self):
        self.assertFalse(tiers.needs_rerun([tiers.PATH, '', tiers.PATH]))

    def test_the_real_decision_drives_every_sequence_to_two_passes_or_two_failures(self):
        scene = Scene('toy_contest')
        for script, runs_made, label in (([PATH_FAIL, PASS, PASS], 3, 'FLAKY'), ([PATH_FAIL, PATH_FAIL], 2, 'PATH'),
                                         ([PATH_FAIL, PASS, PATH_FAIL], 3, 'PATH'), ([PASS], 1, 'PASS'),
                                         ([FLOOR_FAIL], 1, 'FLOOR')):
            results = [script[0]]
            while tiers.pending_reruns(results, [scene]):
                results.append(script[len(results)])
            self.assertEqual((len(results), tiers.judge('toy_contest', results, LEDGER)['tier']), (runs_made, label), script)


class Verdict(unittest.TestCase):
    def judge(self, runs, rerun=True, main=None):
        return tiers.judge('toy_contest', runs, LEDGER, rerun, main)

    def test_a_clean_scene_has_no_label(self):
        self.assertEqual(self.judge([PASS])['label'], '')

    def test_fail_then_two_passes_is_flaky_and_keeps_the_failing_reason(self):
        verdict = self.judge([PATH_FAIL, PASS, PASS])
        self.assertEqual((verdict['tier'], verdict['label']), ('FLAKY', 'FLAKY'))
        self.assertEqual(verdict['flaky'], [(MISSING, MISSING)])

    def test_without_reruns_one_failure_in_a_series_still_fails(self):
        self.assertEqual(self.judge([PASS, PASS, PATH_FAIL], rerun=False)['tier'], tiers.PATH)

    def test_two_failures_matching_the_ledger_are_known(self):
        verdict = self.judge([PATH_FAIL, PATH_FAIL])
        self.assertEqual((verdict['label'], verdict['known']), ('KNOWN', ['7']))

    def test_two_failures_no_entry_covers_are_new(self):
        other = run('toy_contest', ('missing /other/', tiers.PATH))
        self.assertEqual(self.judge([other, other])['label'], 'NEW')

    def test_main_flaky_when_main_fails_the_same_way(self):
        asked = []

        def main(scene, reasons):
            asked.append((scene, reasons))
            return 3, 10
        other = run('toy_contest', ('missing /other/', tiers.PATH))
        verdict = self.judge([other, other], main=main)
        self.assertEqual((verdict['label'], verdict['unmatched']), ('MAIN-FLAKY(3/10)', []))
        self.assertEqual(asked, [('toy_contest', ['missing /other/'])])

    def test_not_main_flaky_when_main_does_not_fail_that_way(self):
        other = run('toy_contest', ('missing /other/', tiers.PATH))
        self.assertEqual(self.judge([other, other], main=lambda scene, reasons: None)['label'], 'NEW')

    def test_main_flaky_requires_two_path_failures_from_automatic_reruns(self):
        def main(scene, reasons):
            self.fail('MAIN-FLAKY lookup before two automatic-run failures')

        self.assertEqual(self.judge([PATH_FAIL], main=main)['label'], 'KNOWN')
        self.assertEqual(self.judge([PATH_FAIL, PATH_FAIL], rerun=False, main=main)['label'], 'KNOWN')

    def test_main_never_excuses_a_floor_failure(self):
        def main(scene, reasons):
            raise AssertionError('a FLOOR failure must not ask the ledger')
        verdict = self.judge([FLOOR_FAIL], main=main)
        self.assertEqual((verdict['tier'], verdict['label']), ('FLOOR', 'NEW'))

    def test_a_known_floor_failure_does_not_hide_an_earlier_new_path_failure(self):
        known_fate = dict(id='12', scene='toy_contest', signature='cause=starve', todo='x')
        verdict = tiers.judge('toy_contest', [PATH_FAIL, FLOOR_FAIL], [known_fate])
        self.assertEqual(verdict['tier'], 'FLOOR')
        self.assertEqual(verdict['label'], 'NEW')
        self.assertEqual(verdict['unmatched'], [(MISSING, MISSING)])


class RunScenes(unittest.TestCase):
    """smoke_museum.run_scenes, the session's real run-and-rerun loop, with scripted runs instead of a server."""

    def drive(self, scripts, rerun=True, scenes=None):
        scenes = scenes or [Scene(name) for name in scripts]
        started = []

        class Done:
            def __init__(self, value):
                self.value = value

            def result(self):
                return self.value

        def start(scene, index, seed):
            made = sum(item[0] == scene.id for item in started)
            started.append((scene.id, index, seed))
            return Done({**scripts[scene.id][made], 'scene': scene.id, 'index': index, 'seed': seed, 'checks': {}})
        return smoke_museum.run_scenes(scenes, 99, rerun, None, start), started

    def test_each_scene_runs_until_two_passes_or_two_failures_and_a_floor_failure_never_reruns(self):
        scripts = dict(
            clean=[PASS], flaky=[PATH_FAIL, PASS, PASS], broken=[PATH_FAIL, PATH_FAIL], mixed=[PATH_FAIL, PASS, PATH_FAIL],
            floor=[FLOOR_FAIL])
        results, started = self.drive(scripts)
        counts = {name: sum(item[0] == name for item in started) for name in scripts}
        self.assertEqual(counts, dict(clean=1, flaky=3, broken=2, mixed=3, floor=1))
        self.assertEqual(len({seed for _, _, seed in started}), len(started), 'every run, rerun included, has its own seed')
        self.assertEqual([index for _, index, _ in started], list(range(1, len(started) + 1)))
        table = smoke_museum.tally(results, [], True, None)
        self.assertEqual({name: row['label'] for name, row in table.items()},
                         dict(clean='', flaky='FLAKY', broken='NEW', mixed='NEW', floor='NEW'))
        self.assertEqual(smoke_known.exit_code(table.values()), 1)

    def test_a_server_error_on_the_second_scene_keeps_the_first_and_records_the_second_as_floor(self):
        class Done:
            def __init__(self, value):
                self.value = value

            def result(self):
                return self.value

        first, second = Scene('first'), Scene('second')

        def start(scene, index, seed):
            if scene is second:
                raise TimeoutError('Timed out waiting for MCYSMOKE_FIELD_READY_0')
            return Done({**PASS, 'scene': scene.id, 'index': index, 'seed': seed, 'checks': {}})
        with self.assertRaises(smoke_museum.SessionAborted) as caught:
            smoke_museum.run_scenes([first, second], 99, True, None, start)
        runs = caught.exception.runs
        self.assertIsInstance(caught.exception.error, TimeoutError)
        self.assertEqual([(run['scene'], run['passed'], tiers.run_tier(run)) for run in runs],
                         [('first', True, ''), ('second', False, tiers.FLOOR)])
        rows = flakes.rows_from_runs(runs, 'c', 's', 'r.json')
        self.assertEqual([(row['scene'], row['passed'], row['tier']) for row in rows],
                         [('first', True, ''), ('second', False, 'FLOOR')])
        self.assertTrue(rows[1]['reasons'][0].startswith('session aborted'))
        table = smoke_museum.tally(runs, [], True, lambda scene, reasons: self.fail('FLOOR must not ask main'))
        self.assertEqual((table['first']['label'], table['second']['label']), ('', 'NEW'))
        self.assertEqual(smoke_known.exit_code(table.values()), 1)

    def test_a_repeat_series_is_not_rerun(self):
        scripts = dict(s=[PATH_FAIL, PASS, PASS])
        scene = Scene('s')
        results, started = self.drive(scripts, rerun=False, scenes=[scene, scene, scene])
        self.assertEqual(len(started), 3)
        self.assertEqual(smoke_museum.tally(results, [], False, None)['s']['label'], 'NEW')

    def test_main_flaky_scene_does_not_close_the_gate(self):
        results, _ = self.drive(dict(s=[PATH_FAIL, PATH_FAIL]))
        table = smoke_museum.tally(results, [], True, lambda scene, reasons: (1, 5))
        self.assertEqual(table['s']['label'], 'MAIN-FLAKY(1/5)')
        self.assertEqual(smoke_known.exit_code(table.values()), 0)


class Table(unittest.TestCase):
    def table(self, *runs, rerun=True, main=None):
        checks = dict(checks={})
        return smoke_museum.tally([{**item, **checks} for item in runs], LEDGER, rerun, main)

    def test_the_flaky_scene_counts_its_passes_and_blocks_nothing(self):
        table = self.table(PATH_FAIL, PASS, PASS)
        self.assertEqual((table['toy_contest']['passed'], table['toy_contest']['runs'], table['toy_contest']['label']),
                         (2, 3, 'FLAKY'))
        self.assertEqual(smoke_known.exit_code(table.values()), 0)
        self.assertEqual(smoke_known.exit_code(table.values(), strict=True), 1)
        self.assertEqual(smoke_known.counts_flaky(table), (1, 0))

    def test_a_new_scene_closes_the_gate_and_reads_loudly(self):
        other = run('toy_contest', ('missing /other/', tiers.PATH))
        table = self.table(other, other)
        self.assertEqual(smoke_known.exit_code(table.values()), 1)
        self.assertTrue(tiers.verdict_lines(table)[0].startswith('NEW toy_contest: PATH failed'))

    def test_main_flaky_prints_that_it_does_not_block(self):
        other = run('toy_contest', ('missing /other/', tiers.PATH))
        table = self.table(other, other, main=lambda scene, reasons: (2, 9))
        self.assertEqual(smoke_known.exit_code(table.values()), 0)
        self.assertIn('MAIN-FLAKY(2/9) toy_contest', tiers.verdict_lines(table)[0])
        self.assertIn('does not block', tiers.verdict_lines(table)[0])


if __name__ == '__main__':
    unittest.main()
