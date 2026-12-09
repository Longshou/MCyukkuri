"""gates.py: trigger matching, land/ci selection, the full form of a gate, and the first failure stopping the run.
No real gate command runs: every test hands the runner a fake."""
import contextlib
import io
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
                              'face-fit', 'presentation', 'presentation-literal', 'face-layers', 'face-parts'}, names)
        self.assertIn('py-test-pkg', names)

    def test_every_python_test_gate_names_a_subject_in_git(self):
        listed = set()
        for args in (['ls-files'], ['ls-files', '--others', '--exclude-standard']):
            listed.update(subprocess.run(['git', *args], cwd=TREE, capture_output=True, text=True,
                                         encoding='utf-8', check=True).stdout.splitlines())
        for test_gate in gates.python_test_gates():
            self.assertTrue(test_gate.triggers[0] in listed, f'{test_gate.name}: subject {test_gate.triggers[0]} is gone')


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
        self.assertTrue(any(line.startswith('py-test-pkg [both]') for line in lines))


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


if __name__ == '__main__':
    unittest.main(verbosity=2)
