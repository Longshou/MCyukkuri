"""The flake ledger: reason normalization, ledger lines, the MAIN-FLAKY rule and the report; no game."""
import json
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
from pathlib import Path
from threading import Barrier

import smoke_flakes as flakes
import smoke_tiers as tiers

NOW = datetime(2026, 12, 15, 12, 0, 0)
MAIN = frozenset({'m1', 'm2', 'm3', 'm4'})
SEEN = 'missing /\\[pair\\] x/'


def row(passed, scene='toy_contest', commit='m1', days_ago=1, reasons=(), dirty=False, run=1, results='r.json'):
    return dict(time=(NOW - timedelta(days=days_ago)).strftime(flakes.STAMP), scene=scene, commit=commit, source='s',
                dirty=dirty, where='local', seed=1, passed=passed, tier='' if passed else 'PATH',
                reasons=[] if passed else list(reasons or [SEEN]), results=results, run=run)


def main_rows(passes, fails, **kwargs):
    return [row(True, **kwargs) for _ in range(passes)] + [row(False, **kwargs) for _ in range(fails)]


class Normalize(unittest.TestCase):
    def test_uuids_positions_and_numbers_are_replaced(self):
        reason = ('fate loop: yukkuri_reimu [stroll] 1f2e3d4c-0000-1111-2222-333344445555 at BlockPos{x=1, y=2, z=3} '
                  'hop refused 4821 times (12.5)')
        self.assertEqual(flakes.normalize(reason), flakes.normalize(
            'fate loop: yukkuri_reimu [stroll] aaaaaaaa-0000-1111-2222-333344445555 at BlockPos{x=9, y=8, z=7} '
            'hop refused 17 times (3.25)'))
        self.assertNotIn('4821', flakes.normalize(reason))
        self.assertNotIn('1f2e3d4c', flakes.normalize(reason))

    def test_a_ledger_line_holds_the_normalized_reasons_the_tier_and_the_results_path(self):
        failing = dict(scene='s', index=2, passed=False, seed=77, reasons=['missing /a 12/', 'fate death: x cause=starve'],
                       problems=['t', 'u'], failures=[['missing /a 12/', 't', 'PATH'], ['fate death: x cause=starve', 'u', 'FLOOR']])
        passing = dict(scene='s', index=1, passed=True, seed=5, reasons=[], problems=[], failures=[])
        lines = flakes.rows_from_runs([passing, failing], 'abc', 'F:/w', 'F:\\x\\results.json', False, 'colab', NOW)
        self.assertEqual([(line['passed'], line['tier']) for line in lines], [(True, ''), (False, 'FLOOR')])
        self.assertEqual(lines[1]['reasons'], ['missing /a N/', 'fate death: x cause=starve'])
        self.assertEqual((lines[1]['results'], lines[1]['seed'], lines[1]['run'], lines[1]['where']),
                         ('F:/x/results.json', 77, 2, 'colab'))
        self.assertEqual(lines[0]['time'], '2026-12-15T12:00:00')


class Ledger(unittest.TestCase):
    def test_append_writes_one_json_line_per_run_and_dedupes_by_results_scene_and_run(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'sub' / 'ledger.jsonl'
            rows = [row(True, run=1), row(False, run=2)]
            self.assertEqual(flakes.append(rows, path, dedupe=True), 2)
            self.assertEqual(flakes.append(rows + [row(True, run=3)], path, dedupe=True), 1)
            self.assertEqual(flakes.append([row(True, run=3)], path), 1)
            self.assertEqual(len(path.read_text(encoding='utf-8').splitlines()), 4)
            self.assertEqual(flakes.read(path)[1]['passed'], False)
            self.assertEqual(json.loads(path.read_text(encoding='utf-8').splitlines()[0])['scene'], 'toy_contest')

    def test_parallel_ingests_preserve_complete_rows_and_deduplicate(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'ledger.jsonl'
            ready = Barrier(2)

            def ingest(source):
                own = row(False, results=source, reasons=['单独的结果\u2028' * 1000])
                shared = row(True)
                ready.wait()
                return flakes.append([own, shared], path, dedupe=True)

            with ThreadPoolExecutor(2) as pool:
                self.assertEqual(sorted(pool.map(ingest, ('first.json', 'second.json'))), [1, 2])
            self.assertEqual({entry['results'] for entry in flakes.read(path)}, {'r.json', 'first.json', 'second.json'})


class MainFlaky(unittest.TestCase):
    def ask(self, rows, reasons=(SEEN,), scene='toy_contest'):
        return flakes.main_flaky(rows, scene, list(reasons), NOW, MAIN)

    def test_main_failing_the_same_reason_below_ninety_percent_over_three_runs_excuses_it(self):
        self.assertEqual(self.ask(main_rows(2, 1)), (2, 3))

    def test_main_passing_at_ninety_percent_or_better_does_not(self):
        self.assertIsNone(self.ask(main_rows(9, 1)))
        self.assertEqual(self.ask(main_rows(8, 1)), (8, 9))

    def test_fewer_than_three_main_runs_do_not(self):
        self.assertIsNone(self.ask(main_rows(0, 2)))

    def test_a_reason_main_never_failed_with_does_not(self):
        self.assertIsNone(self.ask(main_rows(1, 4), reasons=('missing /\\[pair\\] other/',)))

    def test_every_current_reason_must_have_failed_on_main(self):
        self.assertIsNone(self.ask(main_rows(1, 4), reasons=(SEEN, 'missing /other/')))

    def test_runs_older_than_seven_days_are_ignored(self):
        self.assertIsNone(self.ask(main_rows(1, 4, days_ago=8)))

    def test_branch_and_dirty_runs_are_not_main(self):
        self.assertIsNone(self.ask(main_rows(1, 4, commit='b9')))
        self.assertIsNone(self.ask(main_rows(1, 4, dirty=True)))

    def test_another_scene_does_not_count(self):
        self.assertIsNone(self.ask(main_rows(1, 4, scene='rain_huddle')))

    def test_the_failure_reason_is_compared_after_normalization(self):
        rows = main_rows(1, 3, reasons=[flakes.normalize('missing /row 17/')])
        self.assertEqual(self.ask(rows, reasons=('missing /row 4/',)), (1, 4))

    def test_the_lookup_drives_the_judge_to_main_flaky(self):
        failing = dict(scene='toy_contest', index=1, passed=False, reasons=[SEEN], problems=[SEEN],
                       failures=[[SEEN, SEEN, 'PATH']])
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / 'ledger.jsonl'
            flakes.append(main_rows(1, 3), path)
            lookup = flakes.MainLookup(path, NOW)
            lookup._commits = MAIN
            verdict = tiers.judge('toy_contest', [failing, dict(failing, index=2)], [], True, lookup)
        self.assertEqual(verdict['label'], 'MAIN-FLAKY(1/4)')

    def test_a_branch_regression_on_a_passing_main_stays_new(self):
        failing = dict(scene='toy_contest', index=1, passed=False, reasons=[SEEN], problems=[SEEN],
                       failures=[[SEEN, SEEN, 'PATH']])
        main = main_rows(4, 0) + [row(False, commit='branch', reasons=[SEEN])]
        lookup = lambda scene, reasons: flakes.main_flaky(main, scene, reasons, NOW, MAIN)
        verdict = tiers.judge('toy_contest', [failing, dict(failing, index=2)], [], True, lookup)
        self.assertEqual(verdict['label'], 'NEW')

    def test_distinct_reasons_with_a_long_common_prefix_do_not_match(self):
        prefix = 'missing /' + 'x' * 210
        self.assertIsNone(self.ask(main_rows(1, 3, reasons=[prefix + 'old/']), reasons=[prefix + 'new/']))


class Report(unittest.TestCase):
    def test_scenes_print_worst_first_with_main_and_branch_rates_and_top_reasons(self):
        rows = (main_rows(1, 3, scene='toy_contest') + main_rows(4, 0, scene='rain_huddle') +
                [row(False, scene='rain_huddle', commit='b9', reasons=['missing /z/'])] +
                [row(True, scene='park_wait_switch', commit='b9')])
        lines = flakes.report_lines(rows, MAIN)
        self.assertEqual([line.split()[0] for line in lines], ['toy_contest', 'rain_huddle', 'park_wait_switch'])
        self.assertIn('main 1/4 25%', lines[0])
        self.assertIn('branch -', lines[0])
        self.assertIn(f'{SEEN} (3)', lines[0])
        self.assertIn('main 4/4 100%', lines[1])
        self.assertIn('branch 0/1 0%', lines[1])
        self.assertIn('main -', lines[2])

    def test_the_scene_filter_keeps_only_the_named_scenes(self):
        rows = main_rows(1, 1, scene='a') + main_rows(1, 1, scene='b')
        self.assertEqual(len(flakes.report_lines(rows, MAIN, {'b'})), 1)


class Backfill(unittest.TestCase):
    def test_results_files_inside_the_window_are_ingested_once(self):
        with tempfile.TemporaryDirectory() as folder:
            smoke = Path(folder)
            run = dict(scene='toy_contest', index=1, passed=False, seed=3, reasons=['fate death: x cause=starve'],
                       problems=['t'])
            recent = datetime.now().strftime('%Y%m%d-%H%M%S')
            old = (datetime.now() - timedelta(days=30)).strftime('%Y%m%d-%H%M%S')
            for name in (f'colab-{recent}-ab12', f'colab-{old}-cd34'):
                (smoke / name).mkdir()
                (smoke / name / 'results.json').write_text(
                    json.dumps(dict(commit='m1', dirty=False, source='/content/x', runs=[run])), encoding='utf-8')
            (smoke / f'colab-{recent}-ab12' / 'colab_meta.json').write_text(json.dumps(dict(source='F:/w')), encoding='utf-8')
            ledger = smoke / 'ledger.jsonl'
            self.assertEqual(flakes.backfill(14, ledger, smoke), (1, 1))
            self.assertEqual(flakes.backfill(14, ledger, smoke), (1, 0))
            line = flakes.read(ledger)[0]
            self.assertEqual((line['tier'], line['source'], line['where']), ('FLOOR', 'F:/w', 'colab'))
            tail = smoke / 'results' / 'a1b2c3d412345678-20261118-002352-fef3fc.json'  # digits at the end of the commit
            self.assertEqual(flakes.stamp_of(tail), datetime(2026, 11, 18, 0, 23, 52))
            self.assertEqual(flakes.stamp_of(smoke / 'colab-20261214-101010-ab12' / 'results.json'),
                             datetime(2026, 12, 14, 10, 10, 10))


if __name__ == '__main__':
    unittest.main()
