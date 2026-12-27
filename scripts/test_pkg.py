"""pkg.py local package registry and landing guards. Local repositories only: every test builds its own bare remote and
clones under the worktree's `.local/tmp`, never touching the real main checkout or origin."""
import argparse
import contextlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import pkg

IGNORE = '/.local/\n/.worktrees/\n'
TMP = Path(__file__).resolve().parents[1]/'.local/tmp'
# One fake exporter family for the land stamp tests: --check reports the mode's status, --verify refreshes the stamp.
FAKE_EXPORT = r'''"""Fake exporter family for the land stamp tests."""
import json
import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
STAMP = ROOT/'art/registry/stamps/fake-family.json'
INPUT = ROOT/'in.txt'
MODE = os.environ['FAKE_EXPORT_MODE']


def marker(name):
    path = os.environ.get('FAKE_EXPORT_MARKER')
    if path:
        Path(path).write_text(name + '\n', encoding='utf-8')


def recorded():
    try:
        return json.loads(STAMP.read_text(encoding='utf-8')).get('source')
    except (OSError, ValueError):
        return None


def recorded_flag():
    try:
        return json.loads(STAMP.read_text(encoding='utf-8')).get('refreshed')
    except (OSError, ValueError):
        return None


if '--check' in sys.argv:
    if MODE == 'split':  # the stamp records in.txt; a rebase that moved it makes the stamp STALE with unchanged output
        status = 'PASS' if recorded() == INPUT.read_text(encoding='utf-8') else 'STALE'
    elif MODE == 'stale':  # STALE with unchanged output (deferred to daily refresh)
        status = 'PASS' if recorded_flag() else 'STALE'
    else:
        status = {'clean': 'PASS', 'nostamp': 'STALE', 'drift': 'STALE', 'modified': 'MODIFIED'}[MODE]
    detail = 'output unchanged; changed: in.txt' if MODE in ('split', 'stale') and status == 'STALE' else 'test'
    print(f'fake-family: {status} 0.01s {detail}')
    if status == 'STALE' and '--allow-stale' in sys.argv and 'output unchanged;' in detail:
        sys.exit(0)
    sys.exit(0 if status == 'PASS' else 1)
if '--verify' in sys.argv:
    marker('verify')
    if MODE in ('drift', 'modified'):
        print('fake-family: FAIL 0.01s drift')
        sys.exit(1)
    if MODE == 'nostamp':  # a PASS that writes no stamp (no read trace)
        print('fake-family: PASS 0.01s test')
        sys.exit(0)
    STAMP.parent.mkdir(parents=True, exist_ok=True)
    if MODE == 'split':
        STAMP.write_text(json.dumps({'format': 2, 'id': 'fake-family', 'source': INPUT.read_text(encoding='utf-8')}) + '\n',
                         encoding='utf-8')
    else:
        STAMP.write_text(json.dumps({'format': 2, 'id': 'fake-family', 'refreshed': True}) + '\n', encoding='utf-8')
    print('fake-family: PASS 0.01s test')
    sys.exit(0)
sys.exit(2)
'''


def scratch():
    """The worktree's scratch directory; `.local/` is not in git, so a fresh clone does not have it."""
    TMP.mkdir(parents=True, exist_ok=True)
    return TMP


def run(cwd, *args):
    return subprocess.run(['git', *args], cwd=cwd, check=True, text=True, encoding='utf-8', capture_output=True).stdout.strip()


def write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding='utf-8', newline='\n')


def commit(path, message, name, text):
    write(Path(path)/name, text)
    run(path, 'add', name)
    run(path, 'commit', '-q', '-m', message)


class RepoTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.remote = self.root/'remote.git'
        run(self.root, 'init', '--bare', '-b', 'main', 'remote.git')
        self.main = self.clone('main')
        commit(self.main, 'base', '.gitignore', IGNORE)
        # doc-refs runs on every land, so even a fake tree whose changes select no document gate must have its script.
        write(self.main/'scripts/check_doc_refs.py', '"""Fake doc-refs check: the fixture repos have no docs."""\n')
        run(self.main, 'add', 'scripts/check_doc_refs.py')
        commit(self.main, 'base docs', 'docs/TODO.md', '# 待办\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')

    def clone(self, name):
        path = self.root/name
        run(self.root, 'clone', '-q', str(self.remote), str(path))
        run(path, 'config', 'user.name', 'pkg test')
        run(path, 'config', 'user.email', 'pkg@example.invalid')
        return path

    def start(self, name, files, **flags):
        namespace = argparse.Namespace(name=name, title=f'{name} title', files=files,
                                       art=flags.get('art', False), code=flags.get('code', False),
                                       docs=flags.get('docs', False), overlap_ok=flags.get('overlap_ok', False))
        with patch.object(pkg, 'MAIN', self.main), contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.cmd_start(namespace)
        return out.getvalue()


class RegistryTests(RepoTest):
    def test_start_refuses_files_another_active_package_owns(self):
        write(self.main/'.local/pkg/active.json', '{"wp-other": {"title": "other", "files": "scripts/pkg.py, docs/TODO.md",'
                                                 ' "started": "2026-12-10T09:00", "kind": "code"}}\n')
        with self.assertRaises(SystemExit) as caught:
            self.start('wp-new', 'scripts/pkg.py, scripts/new.py')
        self.assertIn('overlap', str(caught.exception))
        self.assertIn('scripts/pkg.py', str(caught.exception))
        self.assertIn('wp-other', str(caught.exception))
        self.assertFalse((self.main/'.worktrees/wp-new').exists())
        self.assertNotIn('wp-new', (self.main/'.local/pkg/active.json').read_text(encoding='utf-8'))

    def test_overlap_ok_registers_the_package_despite_the_clash(self):
        write(self.main/'.local/pkg/active.json', '{"wp-other": {"title": "other", "files": "scripts/pkg.py",'
                                                 ' "started": "2026-12-10T09:00", "kind": "code"}}\n')
        output = self.start('wp-new', 'scripts/pkg.py', overlap_ok=True)
        self.assertIn('registered wp-new', output)
        with patch.object(pkg, 'MAIN', self.main):
            entries = pkg.load_registry()
        self.assertEqual(entries['wp-new']['files'], 'scripts/pkg.py')
        self.assertEqual(entries['wp-new']['kind'], 'full')
        self.assertIn('wp-other', entries)
        self.assertTrue((self.main/'.worktrees/wp-new').is_dir())
        self.assertIn('wp-new', run(self.main, 'worktree', 'list'))

    def test_the_brief_lists_the_setting_cards_of_the_owner_files(self):
        index = (Path(pkg.__file__).parents[1]/'wiki/setting/README.md').read_text(encoding='utf-8')
        java = 'src/main/java/io/github/longshou/mcyukkuri'
        named = lambda files: [card for card, _ in pkg.setting_cards(files, index)]
        self.assertEqual(named(f'{java}/predator/Hunt.java, scripts/pkg.py'), ['predator.md'])
        self.assertEqual(named(f'{java}/family/'), ['family.md', 'birth.md'])
        self.assertEqual(named('art/dialogue/speech-tiers.json'), ['speech.md'])
        self.assertEqual(named('scripts/pkg.py'), [])
        for card, _ in pkg.setting_cards(','.join(re.findall(r'`([^`/]+(?:/[^`]+)?/)`', index)), index):
            self.assertTrue((Path(pkg.__file__).parents[1]/'wiki/setting'/card).is_file(), card)

        commit(self.main, 'cards', 'wiki/setting/README.md', index)
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        self.start('wp-cards', f'{java}/predator/Hunt.java')
        brief = (self.main/'.local/refactor/briefs/wp-cards.md').read_text(encoding='utf-8')
        self.assertIn('`wiki/setting/predator.md`', brief)

    def test_owner_path_overlap(self):
        self.assertTrue(pkg.path_overlap('scripts/pkg.py', 'scripts/pkg.py'))
        self.assertTrue(pkg.path_overlap('scripts', 'scripts/pkg.py'))
        self.assertTrue(pkg.path_overlap('scripts/', 'scripts/sub/new.py'))
        self.assertTrue(pkg.path_overlap('standards/yukkuri-library/**', 'standards/yukkuri-library/motions/tiers.json'))
        self.assertTrue(pkg.path_overlap('*.md', 'docs/TODO.md'))
        self.assertFalse(pkg.path_overlap('scripts/pkg.py', 'scripts/export.py'))
        self.assertFalse(pkg.path_overlap('docs/*.md', 'docs/roles/lead.md'))


class StatusTests(RepoTest):
    def test_status_reports_a_worktree_without_an_entry(self):
        run(self.main, 'worktree', 'add', '-q', '-b', 'wp-legacy', str(self.main/'.worktrees/wp-legacy'), 'origin/main')
        write(self.main/'.local/pkg/active.json', '{"wp-gone": {"title": "gone", "files": "a.py",'
                                                 ' "started": "2026-12-09T10:00", "kind": "full"}}\n')
        with patch.object(pkg, 'MAIN', self.main), contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.cmd_status(argparse.Namespace())
        text = out.getvalue()
        self.assertIn('wp-legacy: worktree=yes branch=wp-legacy', text)
        self.assertIn('no registry entry', text)
        self.assertIn('wp-gone: worktree=no', text)
        self.assertIn('wp-gone: registry entry without worktree', text)
        self.assertIn('wp-legacy: worktree without registry entry', text)


class OverlapStatusTests(RepoTest):
    def branch(self, name):
        path = self.main/'.worktrees'/name
        run(self.main, 'worktree', 'add', '-q', '-b', name, str(path), 'origin/main')
        return path

    def register(self, packages):
        write(self.main/'.local/pkg/active.json', json.dumps({
            name: {'title': name, 'files': files, 'started': '2026-12-14T10:00', 'kind': 'code'}
            for name, files in packages.items()}) + '\n')

    def status(self):
        with patch.object(pkg, 'MAIN', self.main), contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.cmd_status(argparse.Namespace())
        return out.getvalue()

    def test_status_flags_a_file_two_packages_changed_outside_their_owner_files(self):
        self.register({'wp-a': 'scripts/shared.py, docs/a.md', 'wp-b': 'scripts/b.py'})
        a = self.branch('wp-a')
        commit(a, 'a work', 'scripts/shared.py', 'a\n')
        commit(a, 'a doc', 'docs/a.md', 'doc\n')
        b = self.branch('wp-b')
        commit(b, 'b work', 'scripts/shared.py', 'b\n')
        write(b/'scripts/uncommitted.py', 'new\n')  # uncommitted and untracked
        text = self.status()
        self.assertIn('  changed: docs/a.md, scripts/shared.py', text)
        self.assertIn('  changed: scripts/shared.py, scripts/uncommitted.py', text)
        self.assertIn('overlap: scripts/shared.py (wp-a, wp-b)', text)
        self.assertNotIn('overlap: docs/a.md', text)
        self.assertIn('  outside --files: scripts/shared.py, scripts/uncommitted.py', text)

    def test_generated_exports_and_stamps_are_not_counted_as_edits(self):
        stamp = 'art/registry/stamps/dialogue.json'
        runtime = 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/moments.json'
        texture = 'src/main/resources/assets/mcyukkuri/textures/item/coin.png'
        self.register({'wp-a': 'scripts/a.py', 'wp-b': 'scripts/b.py'})
        for name in ('wp-a', 'wp-b'):
            tree = self.branch(name)
            for serial, path in enumerate((stamp, runtime, texture)):
                commit(tree, f'{name} export {serial}', path, f'{name}\n')
        text = self.status()
        self.assertNotIn('overlap:', text)
        self.assertNotIn('changed:', text)
        self.assertNotIn('outside --files:', text)


class HotLayerTests(RepoTest):
    EMOTION = 'src/main/java/io/github/longshou/mcyukkuri/mind/EmotionCourse.java'
    FAMILY_DIR = 'src/main/java/io/github/longshou/mcyukkuri/family/'
    FAMILY_LIFE = 'src/main/java/io/github/longshou/mcyukkuri/family/FamilyLife.java'
    HEADCOUNT = 'src/main/java/io/github/longshou/mcyukkuri/family/Headcount.java'
    GOALS = 'src/main/java/io/github/longshou/mcyukkuri/entity/YukkuriGoals.java'
    LIFE = 'src/main/java/io/github/longshou/mcyukkuri/life/YukkuriLife.java'
    PREDATOR = 'src/main/java/io/github/longshou/mcyukkuri/predator/PredatorLife.java'
    SPEECH_TURN = 'src/main/java/io/github/longshou/mcyukkuri/dialogue/SpeechTurn.java'
    SPEECH_TIMING = 'src/main/java/io/github/longshou/mcyukkuri/dialogue/SpeechTiming.java'

    def branch(self, name):
        path = self.main/'.worktrees'/name
        run(self.main, 'worktree', 'add', '-q', '-b', name, str(path), 'origin/main')
        return path

    def register(self, packages):
        write(self.main/'.local/pkg/active.json', json.dumps({
            name: {'title': name, 'files': files, 'started': '2026-12-15T12:00', 'kind': 'code'}
            for name, files in packages.items()}) + '\n')

    def status(self):
        with patch.object(pkg, 'MAIN', self.main), contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.cmd_status(argparse.Namespace())
        return out.getvalue()

    def test_hot_layers_config_lists_existing_repo_files(self):
        raw = json.loads(pkg.HOT_LAYERS.read_text(encoding='utf-8'))
        self.assertIn('lead.md', raw.get('comment', ''))
        hot = pkg.load_hot_layers()
        self.assertEqual(len(hot), 10)
        repo_root = Path(__file__).resolve().parents[1]
        for rel in hot:
            self.assertTrue((repo_root / rel).is_file(), f'missing hot file: {rel}')
        for expected in (self.EMOTION, self.FAMILY_LIFE, self.GOALS, self.LIFE,
                         self.PREDATOR, self.SPEECH_TURN, self.SPEECH_TIMING):
            self.assertIn(expected, hot)

    def test_start_refuses_declared_hot_file_overlap_unless_overlap_ok(self):
        self.register({'wp-holder': f'{self.EMOTION}, scripts/other.py', 'wp-family': self.FAMILY_DIR})
        with self.assertRaises(pkg.Fail) as caught:
            self.start('wp-new', self.EMOTION)
        msg = str(caught.exception)
        self.assertIn(self.EMOTION, msg)
        self.assertIn('wp-holder', msg)
        self.assertIn('--overlap-ok', msg)
        self.assertFalse((self.main/'.worktrees/wp-new').exists())
        self.assertEqual(run(self.main, 'branch', '--list', 'wp-new'), '')
        self.assertNotIn('wp-new', (self.main/'.local/pkg/active.json').read_text(encoding='utf-8'))
        # A directory declaration covering a hot file blocks that hot file too; --overlap-ok runs both in parallel.
        with self.assertRaises(pkg.Fail) as caught:
            self.start('wp-fam-hot', self.FAMILY_LIFE)
        self.assertIn(self.FAMILY_LIFE, str(caught.exception))
        self.assertIn('wp-family', str(caught.exception))
        output = self.start('wp-fam-hot', self.FAMILY_LIFE, overlap_ok=True)
        self.assertIn('registered wp-fam-hot', output)

    def test_start_refuses_hot_file_changed_on_another_active_branch(self):
        self.register({'wp-holder': 'scripts/other.py'})
        holder = self.branch('wp-holder')
        commit(holder, 'touch hot file undeclared', self.PREDATOR, 'changed\n')
        with self.assertRaises(pkg.Fail) as caught:
            self.start('wp-new', self.PREDATOR)
        msg = str(caught.exception)
        self.assertIn(self.PREDATOR, msg)
        self.assertIn('wp-holder', msg)
        self.assertIn('changed on branch', msg)
        self.assertFalse((self.main/'.worktrees/wp-new').exists())
        self.assertEqual(run(self.main, 'branch', '--list', 'wp-new'), '')
        # A different, unheld hot file can still start.
        output = self.start('wp-other-hot', self.SPEECH_TURN)
        self.assertIn('registered wp-other-hot', output)

    def test_start_refuses_hot_file_changed_on_branch_without_worktree(self):
        self.register({'wp-branch-only': 'scripts/other.py'})
        wt = self.branch('wp-branch-only')
        commit(wt, 'touch speech timing', self.SPEECH_TIMING, 'changed\n')
        run(self.main, 'worktree', 'remove', '--force', str(wt))
        with self.assertRaises(pkg.Fail) as caught:
            self.start('wp-new', self.SPEECH_TIMING)
        msg = str(caught.exception)
        self.assertIn(self.SPEECH_TIMING, msg)
        self.assertIn('wp-branch-only', msg)
        self.assertIn('changed on branch', msg)
        hot_section = self.status().split('hot layers:\n', 1)[1].split('inconsistencies:', 1)[0]
        self.assertIn(f'  wp-branch-only: undeclared: {self.SPEECH_TIMING}\n', hot_section)

    def test_status_lists_undeclared_hot_changes_and_multi_branch_conflicts(self):
        self.register({
            'wp-a': self.EMOTION,
            'wp-b': 'scripts/b.py',
            'wp-c': 'scripts/c.py',
        })
        a = self.branch('wp-a')
        commit(a, 'declared emotion', self.EMOTION, 'a\n')
        commit(a, 'undeclared life', self.LIFE, 'a\n')
        b = self.branch('wp-b')
        commit(b, 'undeclared emotion', self.EMOTION, 'b\n')
        c = self.branch('wp-c')
        commit(c, 'non-hot c', 'scripts/c.py', 'c\n')
        text = self.status()
        hot_section = text.split('hot layers:\n', 1)[1].split('inconsistencies:', 1)[0]
        self.assertIn(f'  wp-a: undeclared: {self.LIFE}\n', hot_section)
        self.assertNotIn(f'wp-a: undeclared: {self.EMOTION}', hot_section)
        self.assertIn(f'  wp-b: undeclared: {self.EMOTION}\n', hot_section)
        self.assertIn(f'  conflict: {self.EMOTION} (wp-a, wp-b)\n', hot_section)
        self.assertNotIn(f'conflict: {self.LIFE}', hot_section)
        self.assertNotIn('wp-c', hot_section)

    def test_status_reports_hot_layers_none_when_declared_single_branch_even_after_main_moves(self):
        self.register({'wp-a': self.GOALS})
        a = self.branch('wp-a')
        commit(a, 'declared goals', self.GOALS, 'a\n')
        # Move origin/main on a different hot file after wp-a forked; three-dot diff must not blame wp-a.
        other = self.clone('other')
        commit(other, 'main predator edit', self.PREDATOR, 'main\n')
        run(other, 'push', '-q', 'origin', 'HEAD:main')
        text = self.status()
        self.assertIn('hot layers: none\n', text)
        self.assertNotIn(self.PREDATOR, text)


class LandOverlapTests(RepoTest):
    def test_land_prints_the_overlap_warning_for_itself_before_rebasing(self):
        packages = {'wp-a': 'scripts/shared.py', 'wp-b': 'scripts/b.py', 'wp-c': 'docs/c.md'}
        write(self.main/'.local/pkg/active.json', json.dumps({
            name: {'title': name, 'files': files, 'started': '2026-12-14T10:00', 'kind': 'code'}
            for name, files in packages.items()}) + '\n')
        trees = {}
        for name in packages:
            trees[name] = self.main/'.worktrees'/name
            run(self.main, 'worktree', 'add', '-q', '-b', name, str(trees[name]), 'origin/main')
        commit(trees['wp-a'], 'a work', 'scripts/shared.py', 'a\n')
        commit(trees['wp-b'], 'b work', 'scripts/shared.py', 'b\n')
        # An overlap between two packages that are not landing must not be reported by this landing.
        commit(trees['wp-b'], 'b doc', 'docs/c.md', 'b\n')
        commit(trees['wp-c'], 'c doc', 'docs/c.md', 'c\n')
        with patch.object(pkg, 'MAIN', self.main), patch.object(pkg, 'sync_main', side_effect=StopIteration('rebase')):
            with self.assertRaises(StopIteration):
                with contextlib.redirect_stdout(io.StringIO()) as out:
                    pkg.cmd_land(argparse.Namespace(name='wp-a', scene=[], local_smoke=False, dry_run=False))
        text = out.getvalue()
        self.assertIn('overlap: scripts/shared.py (wp-a, wp-b)', text)
        self.assertNotIn('docs/c.md', text)


class LandTests(RepoTest):
    def branch(self, name='wp-test'):
        run(self.main, 'worktree', 'add', '-q', '-b', name, str(self.main/'.worktrees'/name), 'origin/main')
        return self.main/'.worktrees'/name

    def test_land_refuses_when_run_from_inside_the_worktree(self):
        wt = self.branch('wp-inside')
        previous = Path.cwd()
        self.addCleanup(os.chdir, previous)
        os.chdir(wt)
        with patch.object(pkg, 'MAIN', self.main), self.assertRaises(SystemExit) as caught:
            pkg.cmd_land(argparse.Namespace(name='wp-inside', scene=[], local_smoke=False, dry_run=True))
        self.assertIn('run land from', str(caught.exception))
        self.assertIn(str(self.main), str(caught.exception))
        self.assertIn('not from inside the package worktree', str(caught.exception))

    def test_land_rescues_worktree_local_notes_before_removing_it(self):
        wt = self.branch('wp-rescue')
        write(wt/'.local/refactor/notes.md', 'note\n')
        write(wt/'.local/refactor/designs/plan.md', 'plan\n')
        write(wt/'.local/reports/wp-rescue.md', 'report\n')
        write(wt/'.local/reports/scratch.txt', 'not a report\n')
        with patch.object(pkg, 'MAIN', self.main), contextlib.redirect_stdout(io.StringIO()) as out:
            copied = pkg.rescue('wp-rescue', wt)
        root = self.main/'.local/archive/refactor'/time.strftime('%Y-%m')/'wp-rescue-worktree-local'
        self.assertEqual([p.relative_to(root).as_posix() for p in copied],
                         ['refactor/designs/plan.md', 'refactor/notes.md', 'reports/wp-rescue.md'])
        self.assertEqual((root/'refactor/notes.md').read_text(encoding='utf-8'), 'note\n')
        self.assertEqual((root/'refactor/designs/plan.md').read_text(encoding='utf-8'), 'plan\n')
        self.assertEqual((root/'reports/wp-rescue.md').read_text(encoding='utf-8'), 'report\n')
        self.assertFalse((root/'reports/scratch.txt').exists())
        self.assertIn('rescued 3 worktree-local file(s)', out.getvalue())
        self.assertIn('refactor/designs/plan.md', out.getvalue())


class SyncTests(RepoTest):
    def test_lost_push_race_rebases_the_landing_commits_and_retries(self):
        tree = self.clone('wt')
        commit(tree, 'package work', 'work.txt', 'work')
        other = self.clone('other')
        commit(other, 'other package landed', 'other.txt', 'other')
        run(other, 'push', '-q', 'origin', 'HEAD:main')  # lands while our push is in flight
        pushed = pkg.push_landing(tree, 'wp-test')
        self.assertEqual(pushed, run(tree, 'rev-parse', 'HEAD'))
        self.assertEqual(run(self.remote, 'rev-parse', 'main'), pushed)
        self.assertEqual(run(self.remote, 'log', '--format=%s', 'main').splitlines(),
                         ['package work', 'other package landed', 'base docs', 'base'])
        self.assertEqual(run(self.remote, 'show', 'main:other.txt'), 'other')
        self.assertEqual(run(self.remote, 'show', 'main:work.txt'), 'work')

    def test_rebase_refused_by_a_stale_skip_worktree_bit_is_cleared_and_retried(self):
        commit(self.main, 'base file', 'f.txt', 'base')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        tree = self.clone('wt')
        commit(tree, 'package work', 'g.txt', 'branch')
        run(tree, 'update-index', '--skip-worktree', 'f.txt')
        write(tree/'f.txt', 'base')  # content matches the index; only the stat info goes stale
        later = time.time() + 10**7
        os.utime(tree/'f.txt', (later, later))
        other = self.clone('other')
        commit(other, 'main moved', 'f.txt', 'moved')
        run(other, 'push', '-q', 'origin', 'HEAD:main')
        run(tree, 'fetch', '-q', 'origin')
        self.assertEqual(run(tree, 'status', '--porcelain'), '')
        self.assertIn('S f.txt', run(tree, 'ls-files', '-v'))
        with contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.sync_rebase(tree)
        self.assertIn('stale skip-worktree', out.getvalue())
        self.assertEqual(run(tree, 'log', '--format=%s', 'origin/main..HEAD').splitlines(), ['package work'])
        self.assertEqual((tree/'f.txt').read_text(encoding='utf-8'), 'moved')
        self.assertNotIn('S f.txt', run(tree, 'ls-files', '-v'))
        self.assertEqual(run(tree, 'status', '--porcelain'), '')


class CheckTreeTests(unittest.TestCase):
    """check_tree is the gate table plus smoke: a failing gate stops the landing before any smoke scene."""
    def test_a_failing_gate_stops_the_landing_before_smoke(self):
        with patch.object(pkg.gates, 'changed_paths', return_value=['a.py']),                 patch.object(pkg.gates, 'run_gates', return_value=1) as run_gates,                 patch.object(pkg, 'run_land_smoke') as smoke:
            with self.assertRaises(pkg.Fail):
                pkg.check_tree(Path('tree'), ['scene'])
        self.assertEqual(run_gates.call_args.args[:2], (['a.py'], 'land'))
        smoke.assert_not_called()

    def test_passing_gates_go_on_to_the_requested_smoke(self):
        with patch.object(pkg.gates, 'changed_paths', return_value=[]),                 patch.object(pkg.gates, 'run_gates', return_value=0),                 patch.object(pkg, 'run_land_smoke') as smoke:
            pkg.check_tree(Path('tree'), ['scene'])
            pkg.check_tree(Path('tree'), [])
        smoke.assert_called_once()


class StampRefreshTests(RepoTest):
    """land re-verifies STALE export stamps after the rebase: PASS commits them, drift and MODIFIED stop."""
    def tree(self):
        commit(self.main, 'fake exporter', 'scripts/export.py', FAKE_EXPORT)
        commit(self.main, 'fake stamp', 'art/registry/stamps/fake-family.json',
               '{"format": 2, "id": "fake-family", "refreshed": false}\n')
        return self.main

    def gate(self):
        return pkg.gates.Gate('export-check', (), (), 'land', 'why', needs=())

    def refresh(self, tree, mode, marker):
        with patch.dict(os.environ, {'FAKE_EXPORT_MODE': mode, 'FAKE_EXPORT_MARKER': str(marker)}):
            with contextlib.redirect_stdout(io.StringIO()) as out:
                pkg.refresh_stamps(tree, self.gate())
        return out.getvalue()

    def test_a_clean_check_commits_nothing_and_continues(self):
        tree = self.tree()
        marker = self.root/'verify-marker'
        output = self.refresh(tree, 'clean', marker)
        self.assertIn('export check: PASS', output)
        self.assertFalse(marker.exists())
        self.assertEqual(run(tree, 'log', '-1', '--format=%s'), 'fake stamp')

    def test_a_sparse_checkout_is_disabled_before_the_export_check(self):
        tree = self.tree()
        commit(tree, 'fake art tree', 'art/source/.keep', '')
        commit(tree, 'fake standards tree', 'standards/yukkuri-library/body-standard/.keep', '')
        run(tree, 'sparse-checkout', 'set', '--no-cone', '/*', '!art/source/',
            '!standards/yukkuri-library/body-standard/')
        self.assertFalse((tree/'art/source').exists())
        gate = pkg.gates.Gate('export-check', (), (), 'land', 'why',
                              needs=('art/source', 'standards/yukkuri-library/body-standard'))
        marker = self.root/'verify-marker'
        with patch.dict(os.environ, {'FAKE_EXPORT_MODE': 'clean', 'FAKE_EXPORT_MARKER': str(marker)}):
            with contextlib.redirect_stdout(io.StringIO()) as out:
                pkg.refresh_stamps(tree, gate)
        self.assertIn('disabling the sparse checkout', out.getvalue())
        self.assertTrue((tree/'art/source/.keep').is_file())
        self.assertTrue((tree/'standards/yukkuri-library/body-standard/.keep').is_file())
        self.assertIn('export check: PASS', out.getvalue())

    def test_stale_stamps_with_unchanged_output_do_not_block_or_verify(self):
        tree = self.tree()
        marker = self.root/'verify-marker'
        output = self.refresh(tree, 'stale', marker)
        self.assertFalse(marker.exists())
        self.assertIn('deferred to daily refresh', output)
        self.assertIn('fake-family', output)
        self.assertEqual(run(tree, 'log', '-1', '--format=%s'), 'fake stamp')

    def test_stale_without_unchanged_output_stops_landing(self):
        tree = self.tree()
        marker = self.root/'verify-marker'
        with patch.dict(os.environ, {'FAKE_EXPORT_MODE': 'nostamp', 'FAKE_EXPORT_MARKER': str(marker)}):
            with contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaises(pkg.Fail) as caught:
                    pkg.refresh_stamps(tree, self.gate())
        self.assertIn('without verified unchanged output', str(caught.exception))
        self.assertFalse(marker.exists())

    def test_a_hand_edited_output_stops_before_any_verify(self):
        tree = self.tree()
        marker = self.root/'verify-marker'
        with patch.dict(os.environ, {'FAKE_EXPORT_MODE': 'modified', 'FAKE_EXPORT_MARKER': str(marker)}):
            with contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaises(pkg.Fail) as caught:
                    pkg.refresh_stamps(tree, self.gate())
        self.assertIn('hand-edited export output', str(caught.exception))
        self.assertIn('fake-family', str(caught.exception))
        self.assertFalse(marker.exists())
        self.assertEqual(run(tree, 'log', '-1', '--format=%s'), 'fake stamp')


class StampConflictTests(RepoTest):
    def test_a_stamp_conflict_takes_main_side_without_running_an_exporter(self):
        commit(self.main, 'base stamp', 'art/registry/stamps/fake-family.json', '{"base": true}\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        tree = self.clone('branch')
        commit(tree, 'branch stamp', 'art/registry/stamps/fake-family.json', '{"from": "branch"}\n')
        commit(self.main, 'main stamp', 'art/registry/stamps/fake-family.json', '{"from": "main"}\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        run(tree, 'fetch', '-q', 'origin')
        subprocess.run(['git', 'merge', '--no-edit', 'origin/main'], cwd=tree, capture_output=True)
        conflict = ['art/registry/stamps/fake-family.json']
        self.assertEqual(run(tree, 'diff', '--name-only', '--diff-filter=U'), conflict[0])
        with contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.resolve_generated(tree, conflict, '--theirs')
        self.assertIn('stamp conflict', out.getvalue())
        self.assertEqual((tree/conflict[0]).read_text(encoding='utf-8'), '{"from": "main"}\n')
        self.assertEqual(run(tree, 'diff', '--name-only', '--diff-filter=U'), '')
        self.assertEqual(run(tree, 'diff', '--cached', '--name-only'), conflict[0])
        self.assertFalse((tree/'scripts/export.py').exists())

    def test_a_stamp_main_deleted_is_resolved_as_a_deletion(self):
        path = 'art/registry/stamps/fake-family.json'
        commit(self.main, 'base stamp', path, '{"base": true}\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        tree = self.clone('branch')
        commit(tree, 'branch stamp', path, '{"from": "branch"}\n')
        subprocess.run(['git', 'rm', '-q', path], cwd=self.main, check=True)
        run(self.main, 'commit', '-q', '-m', 'main drops stamp')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        run(tree, 'fetch', '-q', 'origin')
        subprocess.run(['git', 'merge', '--no-edit', 'origin/main'], cwd=tree, capture_output=True)
        self.assertEqual(run(tree, 'diff', '--name-only', '--diff-filter=U'), path)
        with contextlib.redirect_stdout(io.StringIO()):
            pkg.resolve_generated(tree, [path], '--theirs')
        self.assertFalse((tree/path).exists())
        self.assertEqual(run(tree, 'diff', '--name-only', '--diff-filter=U'), '')
        self.assertEqual(run(tree, 'diff', '--cached', '--name-only', '--diff-filter=D'), path)


class LandStampEndToEndTests(RepoTest):
    def setup_land(self):
        """A package whose rebase onto a moved main leaves the fake family's stamp STALE."""
        commit(self.main, 'fake exporter', 'scripts/export.py', FAKE_EXPORT)
        commit(self.main, 'fake input', 'in.txt', 'one\n')
        commit(self.main, 'fake stamp', 'art/registry/stamps/fake-family.json',
               json.dumps({'format': 2, 'id': 'fake-family', 'source': 'one\n'}) + '\n')
        # The export-check gate's `needs` guard: a full checkout has both trees.
        commit(self.main, 'fake art tree', 'art/source/.keep', '')
        commit(self.main, 'fake standards tree', 'standards/yukkuri-library/body-standard/.keep', '')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        wt = self.main/'.worktrees'/'wp-e2e'
        run(self.main, 'worktree', 'add', '-q', '-b', 'wp-e2e', str(wt), 'origin/main')
        # An export input that selects export-check and no other gate of the real table.
        commit(wt, 'package work', 'art/registry/package-note.txt', 'note\n')
        commit(self.main, 'main input moved', 'in.txt', 'two\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        return wt

    def land(self, mode):
        args = argparse.Namespace(name='wp-e2e', scene=[], local_smoke=False, dry_run=False)
        with patch.object(pkg, 'MAIN', self.main), patch.dict(os.environ, {'FAKE_EXPORT_MODE': mode}), \
                patch.object(pkg.smoke_prune, 'prune', return_value=0), contextlib.redirect_stdout(io.StringIO()) as out:
            pkg.cmd_land(args)
        return out.getvalue()

    def test_a_rebase_stale_stamp_with_unchanged_output_lands_without_verify(self):
        wt = self.setup_land()
        output = self.land('split')
        self.assertIn('landed wp-e2e', output)
        self.assertIn('deferred to daily refresh', output)
        subjects = run(self.remote, 'log', '--format=%s', 'main').splitlines()
        self.assertNotIn(pkg.REFRESH_MESSAGE, subjects)
        self.assertIn('package work', subjects)
        self.assertFalse(wt.exists())

    def test_a_stale_stamp_without_unchanged_output_stops_the_landing(self):
        wt = self.setup_land()
        before = run(self.remote, 'rev-parse', 'main')
        with self.assertRaises(pkg.Fail) as caught:
            self.land('drift')
        self.assertIn('fake-family', str(caught.exception))
        self.assertIn('without verified unchanged output', str(caught.exception))
        self.assertEqual(run(self.remote, 'rev-parse', 'main'), before)
        self.assertTrue(wt.exists())

    def test_a_hand_edited_output_stops_the_landing(self):
        wt = self.setup_land()
        before = run(self.remote, 'rev-parse', 'main')
        with self.assertRaises(pkg.Fail) as caught:
            self.land('modified')
        self.assertIn('hand-edited export output', str(caught.exception))
        self.assertIn('fake-family', str(caught.exception))
        self.assertEqual(run(self.remote, 'rev-parse', 'main'), before)
        self.assertTrue(wt.exists())


class CheckTreeStampTests(unittest.TestCase):
    def test_an_export_change_refreshes_stamps_before_the_gates_and_skips_the_gate(self):
        order = []
        with patch.object(pkg.gates, 'changed_paths', return_value=['scripts/export.py']), \
                patch.object(pkg, 'refresh_stamps', side_effect=lambda tree, gate: order.append(('refresh', gate.name))), \
                patch.object(pkg.gates, 'run_gates',
                             side_effect=lambda *a, **k: order.append(('gates', k.get('skip'))) or 0):
            pkg.check_tree(Path('tree'), [])
        self.assertEqual(order, [('refresh', 'export-check'), ('gates', ('export-check',))])

    def test_an_unrelated_change_does_not_run_the_refresh(self):
        with patch.object(pkg.gates, 'changed_paths', return_value=['docs/a.md']), \
                patch.object(pkg, 'refresh_stamps') as refresh, \
                patch.object(pkg.gates, 'run_gates', return_value=0) as run_gates:
            pkg.check_tree(Path('tree'), [])
        refresh.assert_not_called()
        self.assertEqual(run_gates.call_args.kwargs['skip'], ())


class JavacLockTests(unittest.TestCase):
    def test_lock_of_a_killed_owner_is_taken_over_but_a_live_owner_keeps_it(self):
        import javac_serial
        with tempfile.TemporaryDirectory(dir=scratch()) as directory:
            lock = os.path.join(directory, 'javac-wt-x.lock')
            with patch.object(sys, 'argv', ['javac_serial.py', 'x']):
                self.assertTrue(javac_serial.take(lock))
                self.assertFalse(javac_serial.take(lock))  # owner is this live process
                Path(lock, 'owner').write_text('2147483000 x\n', encoding='utf-8')  # no such process
                self.assertFalse(javac_serial.take(lock))  # clears the dead owner's lock ...
                self.assertTrue(javac_serial.take(lock))  # ... and the next try gets it


class FlowSpeedupTests(RepoTest):
    def test_sync_main_detects_disjoint_vs_touching_and_ignores_stamps(self):
        commit(self.main, 'base stamp', 'art/registry/stamps/a.json', '{"v": 1}\n')
        run(self.main, 'push', '-q', 'origin', 'HEAD:main')
        wt = self.clone('wt')
        commit(wt, 'wt work', 'a.txt', 'a\n')
        commit(wt, 'wt stamp', 'art/registry/stamps/a.json', '{"v": 2}\n')
        other = self.clone('other')
        commit(other, 'other work', 'b.txt', 'b\n')
        commit(other, 'other stamp', 'art/registry/stamps/a.json', '{"v": 3}\n')
        run(other, 'push', '-q', 'origin', 'HEAD:main')
        run(wt, 'fetch', '-q', 'origin')
        with contextlib.redirect_stdout(io.StringIO()):
            info = pkg.sync_main(wt)
        self.assertTrue(info['main_moved'])
        self.assertTrue(info['files_apart'])

    def test_disjoint_main_move_skips_prechecked_slow_gates_only(self):
        slow = pkg.gates.Gate('javac', ('**/*.java',), ('{py}', '-c', 'pass'), 'land', 'why', quick=False)
        quick = pkg.gates.Gate('doc-refs', ('**',), ('{py}', '-c', 'pass'), 'land', 'why', quick=True)
        with patch.object(pkg.gates, 'changed_paths', return_value=['A.java']), \
                patch.object(pkg.gates, 'select', return_value=[slow, quick]), \
                patch.object(pkg.gates, 'load_gate_cache', return_value={'javac': {'ts': 1}}), \
                patch.object(pkg.gates, 'run_gates', return_value=0) as run_gates:
            with contextlib.redirect_stdout(io.StringIO()):
                pkg.check_tree(Path('tree'), [], sync_info={'main_moved': True, 'files_apart': True, 'branch_tree': 'abc'})
        self.assertEqual(run_gates.call_args.kwargs['skip'], ('javac',))

    def test_disjoint_main_move_does_not_skip_unchecked_slow_gate(self):
        slow = pkg.gates.Gate('javac', ('**/*.java',), ('{py}', '-c', 'pass'), 'land', 'why', quick=False)
        with patch.object(pkg.gates, 'changed_paths', return_value=['A.java']), \
                patch.object(pkg.gates, 'select', return_value=[slow]), \
                patch.object(pkg.gates, 'load_gate_cache', return_value={}), \
                patch.object(pkg.gates, 'run_gates', return_value=0) as run_gates:
            with contextlib.redirect_stdout(io.StringIO()):
                pkg.check_tree(Path('tree'), [], sync_info={'main_moved': True, 'files_apart': True, 'branch_tree': 'abc'})
        self.assertEqual(run_gates.call_args.kwargs['skip'], ())

    def test_push_landing_retries_transient_network_error_without_rebasing(self):
        tree = self.clone('wt')
        commit(tree, 'work', 'w.txt', 'ok\n')
        real_run = subprocess.run
        attempts = {'push': 0}

        def fake_run(cmd, *args, **kwargs):
            if cmd[:2] == ['git', 'push']:
                attempts['push'] += 1
                if attempts['push'] == 1:
                    return subprocess.CompletedProcess(cmd, 128, '', 'fatal: unable to access: Recv failure: Connection reset')
            return real_run(cmd, *args, **kwargs)

        with patch.object(pkg.subprocess, 'run', side_effect=fake_run), \
                patch.object(pkg.time, 'sleep'), \
                patch.object(pkg, 'sync_main') as sync_main, \
                contextlib.redirect_stdout(io.StringIO()):
            pushed = pkg.push_landing(tree, 'wp-net')
        self.assertEqual(attempts['push'], 2)
        self.assertEqual(pushed, run(tree, 'rev-parse', 'HEAD'))
        sync_main.assert_not_called()


if __name__ == '__main__':
    unittest.main(verbosity=2)
