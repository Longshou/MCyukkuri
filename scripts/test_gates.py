"""gates.py: trigger matching, land/ci selection, the full form of a gate, and the first failure stopping the run.
No real gate command runs: every test hands the runner a fake."""
import contextlib
import io
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import gates

TREE = Path(__file__).resolve().parents[1]


def gate(name, triggers, where='land', cmd=None, **extra):
    return gates.Gate(name, tuple(triggers), tuple(cmd or ('{py}', f'scripts/{name}.py')), where, 'why', **extra)


class MatchTests(unittest.TestCase):
    def test_prefix_glob_and_exact_file_triggers(self):
        self.assertTrue(gates.matches('scripts/museum_scenarios.py', 'scripts/museum_*'))
        self.assertFalse(gates.matches('scripts/other.py', 'scripts/museum_*'))
        self.assertTrue(gates.matches('src/main/java/a/B.java', '**/*.java'))
        self.assertTrue(gates.matches('B.java', '**/*.java'))
        self.assertTrue(gates.matches('src/main/java/a/B.java', 'src/main/java/'))
        self.assertFalse(gates.matches('src/main/js/a.java', 'src/main/java/'))
        self.assertTrue(gates.matches('scripts/pkg.py', 'scripts/pkg.py'))
        self.assertFalse(gates.matches('scripts/pkg2.py', 'scripts/pkg.py'))


class SelectionTests(unittest.TestCase):
    def setUp(self):
        self.table = (gate('land-only', ['scripts/land.py'], where='land'),
                      gate('both', ['scripts/both.py'], where='both'),
                      gate('unrelated', ['scripts/other.py'], where='both'))

    def test_a_place_runs_its_own_gates_and_both(self):
        self.assertEqual([g.name for g in gates.select(['scripts/land.py', 'scripts/both.py'], 'land', self.table)],
                         ['land-only', 'both'])
        self.assertEqual([g.name for g in gates.select(['scripts/land.py', 'scripts/both.py'], 'ci', self.table)], ['both'])

    def test_no_changed_path_selects_every_gate_of_the_place(self):
        self.assertEqual([g.name for g in gates.select(None, 'ci', self.table)], ['both', 'unrelated'])
        self.assertEqual(len(gates.select(None, None, self.table)), 3)

    def test_an_unrelated_change_selects_nothing(self):
        self.assertEqual(gates.select(['docs/TODO.md'], 'land', self.table), [])

    def test_a_none_gate_is_listed_but_never_runs(self):
        table = (gate('off', ['scripts/off.py'], where='none'),)
        self.assertEqual(gates.select(['scripts/off.py'], 'land', table), [])
        self.assertEqual(gates.select(['scripts/off.py'], 'ci', table), [])
        self.assertEqual(gates.select(['scripts/off.py'], None, table), [])
        printed = io.StringIO()
        with contextlib.redirect_stdout(printed):
            gates.list_gates(table)
        self.assertIn('off [none]', printed.getvalue())

    def test_the_real_table_keeps_todays_land_checks(self):
        names = {g.name for g in gates.GATES}
        self.assertLessEqual({'javac', 'museum-import', 'museum-pack', 'dialogue-live', 'doc-refs', 'prop-mesh',
                              'presentation', 'face-layers', 'face-parts',
                              'asset-index', 'library-validation', 'stem-growth'}, names)
        self.assertIn('py-test-pkg', names)

    def test_every_python_test_gate_names_a_subject_in_git(self):
        listed = set()
        for args in (['ls-files'], ['ls-files', '--others', '--exclude-standard']):
            listed.update(subprocess.run(['git', *args], cwd=TREE, capture_output=True, text=True,
                                         encoding='utf-8', check=True).stdout.splitlines())
        for test_gate in gates.python_test_gates():
            self.assertTrue(test_gate.triggers[0] in listed, f'{test_gate.name}: subject {test_gate.triggers[0]} is gone')


class LandRowTests(unittest.TestCase):
    def names(self, paths, where='land'):
        return {g.name for g in gates.select(paths, where)}

    def test_export_check_follows_export_inputs_and_not_documents(self):
        self.assertIn('export-check', self.names(['standards/yukkuri-library/presentation/moments.json']))
        self.assertIn('export-check', self.names(['src/main/java/io/github/longshou/mcyukkuri/body/BodyLife.java']))
        self.assertNotIn('export-check', self.names(['standards/yukkuri-library/FACE-MOTION.md', 'docs/TODO.md']))
        self.assertNotIn('export-check', self.names(['src/main/java/io/github/longshou/mcyukkuri/entity/Encounter.java']))
        skin = 'src/main/java/io/github/longshou/mcyukkuri/pose/Skin.java'
        self.assertIn('face-layers', self.names([skin]))
        self.assertNotIn('export-check', self.names(['standards/yukkuri-library/presentation/moments.json'], 'ci'))

    def test_export_sources_cover_every_export_input(self):
        import export
        try:
            sources = {source for row in export.table().values() for source in row['sources']}
        except OSError:
            self.skipTest('the export table needs the art trees, absent from this checkout')
        gate_row = next(g for g in gates.GATES if g.name == 'export-check')
        # The broad `src/main/java/` directory is left out on purpose (see EXPORT_SOURCES).
        uncovered = sorted(s for s in sources if s != 'src/main/java/'
                           and not any(gates.matches(s, t) for t in gate_row.triggers)
                           and not any(gates.matches(s + 'x', t) for t in gate_row.triggers))
        self.assertEqual(uncovered, [])

    def test_a_gate_with_missing_needs_fails_with_the_sparse_hint(self):
        table = (gate('needy', ['a.py'], needs=('no/such/dir',)),)
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py'], 'land', tree=TREE, gates=table, runner=lambda argv, cwd: (0, ''))
        self.assertEqual(code, 1)
        self.assertIn('git sparse-checkout disable', out.getvalue())

    def test_doc_refs_checks_the_whole_tree_on_every_land(self):
        # A Java rename must re-check the documents that name it, so no changed path is outside the gate's triggers.
        self.assertIn('doc-refs', self.names(['src/main/java/io/github/longshou/mcyukkuri/entity/Encounter.java']))
        self.assertIn('doc-refs', self.names(['scripts/playtest_watch.json'], 'land'))
        self.assertNotIn('doc-refs', self.names(['scripts/playtest_watch.json'], 'ci'))

    def test_doc_refs_command_has_no_incremental_file_list(self):
        gate_row = next(g for g in gates.GATES if g.name == 'doc-refs')
        argv, _ = gates.command_for(gate_row, ['docs/TODO.md'], TREE, 'origin/main', 'land')
        self.assertEqual(argv, [sys.executable, 'scripts/check_doc_refs.py', '--check'])

    def test_face_part_sources_include_the_emotion_vocabulary(self):
        self.assertIn('face-parts', self.names(['standards/yukkuri-library/expressions/registry.json']))
        self.assertNotIn('face-parts', self.names(['src/main/java/io/github/longshou/mcyukkuri/entity/Encounter.java']))

    def test_python_test_gates_for_the_helper_tests(self):
        by_name = {g.name: g for g in gates.GATES}
        self.assertEqual(by_name['py-test-face_part_impact'].where, 'land')
        self.assertEqual(by_name['py-test-motion_diff'].where, 'both')
        self.assertIn('py-test-motion_diff', self.names(['scripts/motion_gate.py']))
        self.assertIn('py-test-smoke_known', self.names(['scripts/smoke_known.py']))

    def test_ci_python_tests_are_the_verified_allowlist(self):
        ci = {g.name for g in gates.GATES if g.name.startswith('py-test-') and g.where == 'both'}
        self.assertEqual(ci, {'py-test-' + name.removeprefix('test_').removesuffix('.py') for name in gates.PY_TEST_CI})
        for name in gates.PY_TEST_CI:
            self.assertTrue((TREE / 'scripts' / name).is_file(), name)

    def test_script_index_gate_triggers_on_scripts_for_land_and_ci(self):
        self.assertIn('script-index', self.names(['scripts/foo.py'], 'land'))
        self.assertIn('script-index', self.names(['scripts/README.md'], 'ci'))
        self.assertNotIn('script-index', self.names(['docs/TODO.md'], 'both'))

    def test_braid_sweep_gate_follows_its_inputs_and_generated_file(self):
        for path in ('src/main/resources/assets/mcyukkuri/yukkuri/marisa.json',
                     'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
                     'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json',
                     'src/main/resources/data/mcyukkuri/braid_sweep.json',
                     'scripts/motion_braid_sweep.py'):
            self.assertIn('braid-sweep', self.names([path]))
            self.assertIn('braid-sweep', self.names([path], 'ci'))
        self.assertNotIn('braid-sweep', self.names(['docs/TODO.md']))
        row = next(g for g in gates.GATES if g.name == 'braid-sweep')
        argv, _ = gates.command_for(row, ['src/main/resources/data/mcyukkuri/braid_sweep.json'], TREE, 'origin/main', 'land')
        self.assertEqual(argv[1:], ['scripts/motion_braid_sweep.py', '--check'])


class StampTraceTests(unittest.TestCase):
    """export-check is selected by the input paths its stamps record, not only by the hand-kept EXPORT_SOURCES."""
    RIG = 'src/main/java/io/github/longshou/mcyukkuri/pose/Rig.java'
    UNTRACED = 'src/main/java/io/github/longshou/mcyukkuri/entity/Encounter.java'

    def setUp(self):
        scratch = TREE/'.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        stamp = {
            'format': 2, 'id': 'fake',
            'code': {self.RIG: 'blob'},
            'inputs': {'files': {'preview/hub/app.js': 'blob'}},
            'reads': {'files': {'scripts/pose_client.py': 'blob'}, 'buckets': {'src/': 'digest'}},
            'read_patterns': ['src/', 'scripts/pose_client.py'],
        }
        path = self.root/'art/registry/stamps/fake.json'
        path.parent.mkdir(parents=True)
        path.write_text(json.dumps(stamp), encoding='utf-8')

    def selected(self, *paths):
        return {gate.name for gate in gates.select(list(paths), 'land', tree=self.root)}

    def test_a_stamp_traced_java_file_selects_the_gate(self):
        self.assertIn('export-check', self.selected(self.RIG))

    def test_an_untraced_java_file_does_not(self):
        self.assertNotIn('export-check', self.selected(self.UNTRACED))

    def test_a_traced_script_or_recorded_file_selects_the_gate(self):
        self.assertIn('export-check', self.selected('scripts/pose_client.py'))
        self.assertIn('export-check', self.selected('preview/hub/app.js'))
        # A collapsed directory in read_patterns is not a file path the stamps record.
        self.assertNotIn('export-check', self.selected('src/main/resources/assets/mcyukkuri/blockstates/x.json'))


class CommandTests(unittest.TestCase):
    def test_a_full_trigger_switches_to_the_wide_command(self):
        g = gate('prop-mesh', ['art/props/'], cmd=('{py}', 'check.py', '--changed', '{rev}'),
                 full_triggers=('scripts/check.py',), full_cmd=('{py}', 'check.py', '--all'))
        argv, _ = gates.command_for(g, ['art/props/x.png'], TREE, 'origin/main')
        self.assertEqual(argv[1:], ['check.py', '--changed', 'origin/main'])
        argv, _ = gates.command_for(g, ['scripts/check.py'], TREE, 'origin/main')
        self.assertEqual(argv[1:], ['check.py', '--all'])
        argv, _ = gates.command_for(g, None, TREE, None)
        self.assertEqual(argv[1:], ['check.py', '--all'])

    def test_files_expand_to_the_changed_documents_only(self):
        g = gate('doc-refs', ['**/*.md', 'scripts/watch.json'], cmd=('{py}', 'scripts/check_doc_refs.py', '--check', '{files}'))
        argv, cwd = gates.command_for(g, ['docs/a.md', 'scripts/x.py', 'scripts/watch.json'], TREE, 'origin/main')
        self.assertEqual(argv[-2:], ['docs/a.md', 'scripts/watch.json'])
        self.assertEqual(cwd, TREE)

    def test_placeholders_compose_into_one_path(self):
        g = gate('javac', ['**/*.java'], cmd=('{py}', '{here}/javac_serial.py', '{tree}', '{rev}'))
        argv, _ = gates.command_for(g, ['A.java'], TREE, 'origin/main')
        self.assertEqual(Path(argv[1]), Path(gates.__file__).resolve().parent / 'javac_serial.py')
        self.assertEqual(argv[2:], [str(TREE), 'origin/main'])

    def test_full_is_passed_only_when_landing(self):
        g = gate('javac', ['**/*.java'], cmd=('{py}', 'javac_serial.py', '{tree}', '{full}'))
        self.assertEqual(gates.command_for(g, ['A.java'], TREE, 'origin/main', 'land')[0][-1], '--full')
        self.assertEqual(gates.command_for(g, ['A.java'], TREE, 'origin/main', None)[0][-1], str(TREE))

    def test_a_gate_cwd_is_relative_to_the_tree(self):
        g = gate('museum-import', ['scripts/museum_*'], cmd=('{py}', '-c', 'import museum_scenarios'), cwd='scripts')
        _, cwd = gates.command_for(g, ['scripts/museum_scenarios.py'], TREE, 'origin/main')
        self.assertEqual(cwd, TREE / 'scripts')


class RunTests(unittest.TestCase):
    def setUp(self):
        scratch = TREE / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        td = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(td.cleanup)
        # Keep fake gate passes out of the real repo's `.local/cache/gates/`.
        import os
        old = os.environ.get('MCY_GATE_CACHE_DIR')
        os.environ['MCY_GATE_CACHE_DIR'] = td.name
        def restore():
            if old is None:
                os.environ.pop('MCY_GATE_CACHE_DIR', None)
            else:
                os.environ['MCY_GATE_CACHE_DIR'] = old
        self.addCleanup(restore)

    def test_the_first_failure_stops_the_run(self):
        calls = []

        def runner(argv, cwd):
            calls.append(argv[-1])
            return (1, 'boom\n') if len(calls) == 1 else (0, '')

        table = (gate('one', ['a.py']), gate('two', ['b.py']))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py', 'b.py'], 'land', tree=TREE, gates=table, runner=runner)
        self.assertEqual(code, 1)
        self.assertEqual(calls, ['scripts/one.py'])
        self.assertIn('FAIL one', out.getvalue())
        self.assertNotIn('FAIL two', out.getvalue())
        self.assertNotIn('PASS two', out.getvalue())

    def test_keep_going_runs_past_a_failure_and_still_exits_nonzero(self):
        calls = []

        def runner(argv, cwd):
            calls.append(argv[-1])
            return (1, 'boom\n') if len(calls) == 1 else (0, '')

        table = (gate('one', ['a.py']), gate('two', ['b.py']))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py', 'b.py'], 'land', tree=TREE, gates=table, runner=runner, keep_going=True)
        self.assertEqual(code, 1)
        self.assertEqual(calls, ['scripts/one.py', 'scripts/two.py'])
        text = out.getvalue()
        self.assertIn('FAIL one', text)
        self.assertIn('PASS two', text)
        self.assertIn('1 of 2 failed: one', text)

    def test_a_clean_run_prints_one_pass_line_per_gate(self):
        table = (gate('one', ['a.py']), gate('two', ['b.py']))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py', 'b.py'], 'land', tree=TREE, gates=table, runner=lambda argv, cwd: (0, ''))
        self.assertEqual(code, 0)
        lines = [line for line in out.getvalue().splitlines() if line.startswith(('PASS', 'FAIL'))]
        self.assertEqual([line.split()[0] + ' ' + line.split()[1] for line in lines], ['PASS one', 'PASS two'])

    def test_dry_run_prints_the_commands_and_runs_none(self):
        def runner(argv, cwd):
            raise AssertionError('dry run must not execute a gate')

        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py'], 'land', tree=TREE, gates=(gate('one', ['a.py']),),
                                   runner=runner, dry_run=True)
        self.assertEqual(code, 0)
        self.assertIn('DRY-RUN one [land]', out.getvalue())
        self.assertIn('scripts/one.py', out.getvalue())

    def test_a_skipped_gate_never_runs_but_the_rest_do(self):
        calls = []
        table = (gate('one', ['a.py']), gate('two', ['a.py']))
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.run_gates(['a.py'], 'land', tree=TREE, gates=table, skip=('one',),
                                   runner=lambda argv, cwd: calls.append(argv[-1]) or (0, ''))
        self.assertEqual(code, 0)
        self.assertEqual(calls, ['scripts/two.py'])
        self.assertNotIn('one', [line.split()[1] for line in out.getvalue().splitlines() if line.startswith('PASS')])

    def test_stale_class_cache_retry_runs_the_gate_twice(self):
        calls = []

        def runner(argv, cwd):
            calls.append(1)
            return (1, 'java.lang.NoClassDefFoundError: x\n') if len(calls) == 1 else (0, '')

        table = (gate('javac', ['a.java'], retry_missing_class=True),)
        with contextlib.redirect_stdout(io.StringIO()):
            code = gates.run_gates(['a.java'], 'land', tree=TREE, gates=table, runner=runner)
        self.assertEqual((code, len(calls)), (0, 2))


class ListTests(unittest.TestCase):
    def test_list_prints_the_table_and_runs_nothing(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = gates.main(['--list'])
        self.assertEqual(code, 0)
        lines = out.getvalue().splitlines()
        self.assertEqual(len(lines), len(gates.GATES))
        self.assertTrue(any(line.startswith('javac [land]') for line in lines))
        self.assertTrue(any(line.startswith('py-test-gates [both]') for line in lines))


class ChangedPathsTests(unittest.TestCase):
    def test_changed_paths_sees_committed_since_base_working_tree_and_untracked(self):
        scratch = TREE / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=scratch) as directory:
            repo = Path(directory)
            git = lambda *args: subprocess.run(['git', *args], cwd=repo, check=True, capture_output=True, text=True)
            git('init', '-q', '-b', 'main')
            git('config', 'user.name', 'gates test')
            git('config', 'user.email', 'gates@example.invalid')
            (repo / 'committed.txt').write_text('one\n', encoding='utf-8')
            (repo / 'untouched.txt').write_text('same\n', encoding='utf-8')
            git('add', '.')
            git('commit', '-q', '-m', 'base')
            (repo / 'committed.txt').write_text('two\n', encoding='utf-8')
            git('add', '.')
            git('commit', '-q', '-m', 'branch work')
            (repo / 'untouched.txt').write_text('same\n', encoding='utf-8')
            (repo / 'working.txt').write_text('new\n', encoding='utf-8')
            (repo / 'untracked.txt').write_text('new\n', encoding='utf-8')
            self.assertEqual(gates.changed_paths(repo, 'HEAD~1'), ['committed.txt', 'untracked.txt', 'working.txt'])


class GateCacheTests(unittest.TestCase):
    def make_repo(self):
        scratch = TREE / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        repo = Path(directory.name) / 'repo'
        repo.mkdir()
        git = lambda *args: subprocess.run(['git', *args], cwd=repo, check=True, capture_output=True, text=True)
        git('init', '-q', '-b', 'main')
        git('config', 'user.name', 'gates test')
        git('config', 'user.email', 'gates@example.invalid')
        (repo / 'a.py').write_text('one\n', encoding='utf-8')
        git('add', '.')
        git('commit', '-q', '-m', 'base')
        return repo, Path(directory.name) / 'cache'

    def test_clean_tree_caches_pass_and_skips_rerun(self):
        repo, cache_dir = self.make_repo()
        calls = []
        table = (gate('one', ['a.py']),)
        with contextlib.redirect_stdout(io.StringIO()):
            rc1 = gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                                  runner=lambda argv, cwd: calls.append(1) or (0, ''), cache_dir=cache_dir)
        out2 = io.StringIO()
        with contextlib.redirect_stdout(out2):
            rc2 = gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                                  runner=lambda argv, cwd: calls.append(2) or (0, ''), cache_dir=cache_dir)
        self.assertEqual((rc1, rc2, len(calls)), (0, 0, 1))
        self.assertIn('CACHED one', out2.getvalue())

    def test_dirty_tree_bypasses_cache(self):
        repo, cache_dir = self.make_repo()
        calls = []
        table = (gate('one', ['a.py']),)
        (repo / 'a.py').write_text('dirty\n', encoding='utf-8')
        with contextlib.redirect_stdout(io.StringIO()):
            gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                            runner=lambda argv, cwd: calls.append(1) or (0, ''), cache_dir=cache_dir)
            gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                            runner=lambda argv, cwd: calls.append(2) or (0, ''), cache_dir=cache_dir)
        self.assertEqual(len(calls), 2)

    def test_javac_gate_has_no_full_flag_on_land(self):
        row = next(g for g in gates.GATES if g.name == 'javac')
        argv, _ = gates.command_for(row, ['A.java'], TREE, 'origin/main', 'land')
        self.assertNotIn('--full', argv)
        self.assertFalse(row.quick)

    def test_no_cache_forces_rerun(self):
        repo, cache_dir = self.make_repo()
        calls = []
        table = (gate('one', ['a.py']),)
        with contextlib.redirect_stdout(io.StringIO()):
            gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                            runner=lambda argv, cwd: calls.append(1) or (0, ''), cache_dir=cache_dir)
            gates.run_gates(['a.py'], 'land', tree=repo, gates=table,
                            runner=lambda argv, cwd: calls.append(2) or (0, ''), cache_dir=cache_dir, use_cache=False)
        self.assertEqual(len(calls), 2)


if __name__ == '__main__':
    unittest.main(verbosity=2)
