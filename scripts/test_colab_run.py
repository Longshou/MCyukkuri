"""Unit tests for colab_run.py and the shared pool additions (origin/* bundle bases, run routing, per-worktree checkout)."""
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import colab_pool as pool
import colab_run as run


def make_tar(path, members):
    with tarfile.open(path, 'w') as tar:
        for arc, data in members.items():
            info = tarfile.TarInfo(arc)
            info.size = len(data)
            tar.addfile(info, io.BytesIO(data))


def git_run(cwd, *args):
    subprocess.run(['git', '-C', str(cwd), *args], check=True, capture_output=True, text=True)


def git_out(cwd, *args):
    return subprocess.check_output(['git', '-C', str(cwd), *args], text=True).strip()


def commit_file(repo, rel, content, message):
    path = repo / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding='utf-8', newline='\n')
    git_run(repo, 'add', rel)
    git_run(repo, 'commit', '-m', message)
    return git_out(repo, 'rev-parse', 'HEAD')


class NeedsAndPathsTests(unittest.TestCase):
    def test_detect_needs_for_each_workload(self):
        exp = run.detect_needs(['python', 'scripts/export.py', '--family', 'badges', '--write'])
        self.assertEqual(exp['checkout_mode'], 'full')
        self.assertTrue(exp['node'])
        self.assertFalse(exp['junit'])
        self.assertFalse(exp['player_render'])

        gates = run.detect_needs(['python', 'scripts/gates.py', '--changed', 'origin/main'])
        self.assertEqual(gates['checkout_mode'], 'full')
        self.assertTrue(gates['junit'])
        self.assertTrue(gates['node'])
        self.assertIn(['nbtlib', 'nbtlib'], gates['py_pkgs'])

        javac = run.detect_needs(['bash', 'scripts/javac_check.sh'])
        self.assertEqual(javac['checkout_mode'], 'sparse')
        self.assertTrue(javac['junit'])

        vid = run.detect_needs(['python', 'scripts/preview.py', 'video', 'demo-topic'])
        self.assertEqual(vid['checkout_mode'], 'full')
        self.assertTrue(vid['gl_deps'])
        self.assertFalse(vid['player_render'])

        pv = run.detect_needs(['node', 'scripts/player_video.mjs', '--entry', 'leak'])
        self.assertTrue(pv['player_render'])
        self.assertTrue(pv['review_server'])
        self.assertTrue(pv['gl_deps'])

        inbox_vid = run.detect_needs(['python', 'scripts/preview.py', 'inbox', 'video', 'leak'])
        self.assertTrue(inbox_vid['player_render'])
        self.assertTrue(inbox_vid['review_server'])

    def test_normalize_rel_path_rejects_escapes_and_absolute(self):
        self.assertEqual(run.normalize_rel_path('./art/registry/stamps/badges.json'), 'art/registry/stamps/badges.json')
        self.assertEqual(run.normalize_rel_path(r'scripts\export.py'), 'scripts/export.py')
        for bad in ('', '/', '/etc/passwd', 'C:/Windows/win.ini', '../secret', 'a/../../b'):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                run.normalize_rel_path(bad)

    def test_parse_args_splits_after_double_dash(self):
        args = run.parse_args(['--machine', 'l4', '--get', '.local/reports/export/results.json', '--put', 'art/a.png',
                               '--', 'python', 'scripts/export.py', '--family', 'badges', '--write'])
        self.assertEqual(args.machine, 'l4')
        self.assertEqual(args.gets, ['.local/reports/export/results.json'])
        self.assertEqual(args.puts, ['art/a.png'])
        self.assertEqual(args.command, ['python', 'scripts/export.py', '--family', 'badges', '--write'])


class RoutingAndBundleTests(unittest.TestCase):
    def test_run_defaults_to_highmem_and_honours_gpu(self):
        self.assertEqual(pool.choose_machine('run', 'auto'), 'highmem')
        self.assertEqual(pool.choose_machine('run', None), 'highmem')
        self.assertEqual(pool.choose_machine('run', 'l4'), 'l4')
        self.assertEqual(pool.choose_machine('run', 't4'), 't4')
        self.assertEqual(pool.JOB_WEIGHTS['run'], 2)

    def test_select_bundle_bases_uses_newest_origin_branch_instead_of_main(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=scratch) as tmp:
            root = Path(tmp)
            origin = root / 'origin.git'
            origin.mkdir()
            git_run(origin, 'init', '--bare')
            repo = root / 'repo'
            repo.mkdir()
            git_run(repo, 'init', '-b', 'main')
            git_run(repo, 'config', 'user.email', 'test@example.com')
            git_run(repo, 'config', 'user.name', 'Test')
            git_run(repo, 'remote', 'add', 'origin', str(origin))

            main_sha = commit_file(repo, 'base.txt', 'base\n', 'base')
            git_run(repo, 'push', '-u', 'origin', 'main')
            git_run(repo, 'fetch', 'origin')

            # Branch pushed to GitHub with 3 commits ahead of origin/main.
            git_run(repo, 'checkout', '-b', 'wp-feat')
            commit_file(repo, 'f1.txt', '1\n', 'feat 1')
            commit_file(repo, 'f2.txt', '2\n', 'feat 2')
            feat_sha = commit_file(repo, 'f3.txt', '3\n', 'feat 3')
            git_run(repo, 'push', '-u', 'origin', 'wp-feat')
            git_run(repo, 'fetch', 'origin')

            # HEAD is exactly origin/wp-feat: zero commits to bundle, ref is wp-feat.
            origin_main, merge_base, ahead, bases, refs = pool.select_bundle_bases(repo, feat_sha)
            self.assertEqual(origin_main, main_sha)
            self.assertEqual(merge_base, main_sha)
            self.assertEqual(ahead, 0)
            self.assertEqual(bases, [feat_sha])
            self.assertEqual(refs, [{'ref': 'refs/heads/wp-feat', 'sha': feat_sha, 'base': feat_sha}])

            # One local commit on top of origin/wp-feat: bundle only that 1 commit, not all 4.
            local_sha = commit_file(repo, 'f4.txt', '4\n', 'local 4')
            origin_main, merge_base, ahead, bases, refs = pool.select_bundle_bases(repo, local_sha)
            self.assertEqual(ahead, 1)
            self.assertEqual(bases, [feat_sha])
            self.assertEqual(refs, [{'ref': 'refs/heads/wp-feat', 'sha': feat_sha, 'base': feat_sha}])
            bundle = root / 'delta.bundle'
            subprocess.run(['git', '-C', str(repo), 'bundle', 'create', str(bundle), 'HEAD', '--not', *bases],
                           check=True, capture_output=True)
            verify = subprocess.run(['git', '-C', str(origin), 'bundle', 'list-heads', str(bundle)],
                                    check=True, capture_output=True, text=True)
            self.assertIn(local_sha, verify.stdout)
            bundle_log = subprocess.run(['git', '-C', str(repo), 'rev-list', 'HEAD', '--not', *bases],
                                        check=True, capture_output=True, text=True).stdout.splitlines()
            self.assertEqual(bundle_log, [local_sha])

            # Merge of origin/wp-feat and a second origin branch plus one local commit.
            git_run(repo, 'checkout', '-b', 'wp-other', main_sha)
            other_sha = commit_file(repo, 'o1.txt', 'o\n', 'other 1')
            git_run(repo, 'push', '-u', 'origin', 'wp-other')
            git_run(repo, 'fetch', 'origin')
            git_run(repo, 'checkout', '-b', 'wp-join', feat_sha)
            git_run(repo, 'merge', '--no-edit', 'wp-other')
            join_sha = git_out(repo, 'rev-parse', 'HEAD')
            _, _, ahead, bases, refs = pool.select_bundle_bases(repo, join_sha)
            self.assertEqual(ahead, 1)
            self.assertEqual(set(bases), {feat_sha, other_sha})
            self.assertEqual({r['ref'] for r in refs}, {'refs/heads/wp-feat', 'refs/heads/wp-other'})

    def test_checkout_supports_full_and_sparse_worktrees_independently(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=scratch) as tmp:
            root = Path(tmp)
            repo = root / 'repo'
            repo.mkdir()
            git_run(repo, 'init', '-b', 'main')
            git_run(repo, 'config', 'user.email', 'test@example.com')
            git_run(repo, 'config', 'user.name', 'Test')
            commit_file(repo, 'src/a.txt', 'src\n', 'init')
            commit_file(repo, 'scripts/b.py', 'x = 1\n', 'scripts')
            sha = commit_file(repo, 'standards/c.json', '{}\n', 'standards')
            git_run(repo, 'config', 'extensions.worktreeConfig', 'true')

            wt_sparse = root / 'wt_sparse'
            git_run(repo, 'worktree', 'add', '--no-checkout', '--detach', str(wt_sparse), sha)
            git_run(wt_sparse, 'sparse-checkout', 'set', '--cone', 'src', 'scripts')
            git_run(wt_sparse, 'checkout', '--force', '--detach', sha)

            wt_full = root / 'wt_full'
            git_run(repo, 'worktree', 'add', '--no-checkout', '--detach', str(wt_full), sha)
            git_run(wt_full, 'config', '--worktree', 'core.sparseCheckout', 'false')
            git_run(wt_full, 'config', '--worktree', 'core.sparseCheckoutCone', 'false')
            git_run(wt_full, 'checkout', '--force', '--detach', sha)

            self.assertTrue((wt_sparse / 'src/a.txt').is_file())
            self.assertFalse((wt_sparse / 'standards/c.json').exists())
            self.assertTrue((wt_full / 'src/a.txt').is_file())
            self.assertTrue((wt_full / 'standards/c.json').is_file())


class ApplyReturnedTests(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.repo = self.root / 'repo'
        self.common = self.root / 'common'
        self.repo.mkdir()
        self.common.mkdir()
        git_run(self.repo, 'init', '-b', 'main')
        git_run(self.repo, 'config', 'user.email', 'test@example.com')
        git_run(self.repo, 'config', 'user.name', 'Test')
        self.c1 = commit_file(self.repo, 'a.txt', 'old\n', 'first')
        commit_file(self.repo, 'del.txt', 'bye\n', 'del')
        self.c2 = git_out(self.repo, 'rev-parse', 'HEAD')

    def test_apply_changes_updates_worktree_only_when_head_matches_and_clean(self):
        manifest = self.root / 'changes_manifest.json'
        tar_path = self.root / 'changes.tar'
        manifest.write_text(json.dumps({
            'commit': self.c2,
            'modified': ['a.txt'],
            'added': ['new.txt'],
            'deleted': ['del.txt'],
        }), encoding='utf-8')
        make_tar(tar_path, {'a.txt': b'new\n', 'new.txt': b'hi\n'})

        # Refuses when HEAD moved.
        with self.assertRaisesRegex(RuntimeError, 'HEAD changed'):
            run.apply_changes_to_worktree(self.repo, self.c1, manifest, tar_path)
        self.assertEqual((self.repo / 'a.txt').read_text(encoding='utf-8'), 'old\n')

        # Refuses when worktree is dirty.
        (self.repo / 'dirty.txt').write_text('x', encoding='utf-8')
        with self.assertRaisesRegex(RuntimeError, 'uncommitted'):
            run.apply_changes_to_worktree(self.repo, self.c2, manifest, tar_path)
        (self.repo / 'dirty.txt').unlink()

        # Applies cleanly when HEAD matches and worktree is clean.
        res = run.apply_changes_to_worktree(self.repo, self.c2, manifest, tar_path)
        self.assertTrue(res['applied'])
        self.assertEqual((self.repo / 'a.txt').read_bytes(), b'new\n')
        self.assertEqual((self.repo / 'new.txt').read_bytes(), b'hi\n')
        self.assertFalse((self.repo / 'del.txt').exists())

    def test_apply_changes_rejects_traversal_members(self):
        manifest = self.root / 'changes_manifest.json'
        tar_path = self.root / 'changes.tar'
        manifest.write_text(json.dumps({'commit': self.c2, 'modified': ['../escape.txt'], 'added': [], 'deleted': []}),
                            encoding='utf-8')
        make_tar(tar_path, {'../escape.txt': b'bad'})
        with self.assertRaises(ValueError):
            run.apply_changes_to_worktree(self.repo, self.c2, manifest, tar_path)

    def test_apply_gets_and_previews_route_local_previews_to_common(self):
        gets_tar = self.root / 'gets.tar'
        make_tar(gets_tar, {
            '.local/reports/export/results.json': b'[]',
            '.local/previews/player-video/leak.mp4': b'mp4bytes',
        })
        previews_tar = self.root / 'previews.tar'
        make_tar(previews_tar, {'my-topic/index.html': b'<h1>ok</h1>'})
        with patch.object(run.server, 'COMMON', self.common):
            run.apply_gets(self.repo, gets_tar)
            run.apply_previews(previews_tar)
        self.assertEqual((self.repo / '.local/reports/export/results.json').read_bytes(), b'[]')
        self.assertEqual((self.common / '.local/previews/player-video/leak.mp4').read_bytes(), b'mp4bytes')
        self.assertEqual((self.common / '.local/previews/my-topic/index.html').read_bytes(), b'<h1>ok</h1>')

    def test_pack_puts_routes_cache_to_common_and_files_to_tree(self):
        cache_file = self.common / '.local/cache/motion-compile/aa/entry.json'
        cache_file.parent.mkdir(parents=True, exist_ok=True)
        cache_file.write_text('{}', encoding='utf-8')
        src_file = self.repo / '.local/tmp/input.bin'
        src_file.parent.mkdir(parents=True, exist_ok=True)
        src_file.write_bytes(b'123')
        out_tar = self.root / 'puts.tar'
        with patch.object(run.server, 'COMMON', self.common):
            manifest = run.pack_puts(self.repo, ['.local/cache/motion-compile', '.local/tmp/input.bin'], out_tar)
        self.assertEqual(manifest[0]['target'], 'common')
        self.assertEqual(manifest[1]['target'], 'tree')
        with tarfile.open(out_tar, 'r') as tar:
            names = tar.getnames()
        self.assertIn(manifest[0]['arc'] + '/aa/entry.json', names)
        self.assertIn(manifest[1]['arc'], names)


if __name__ == '__main__':
    unittest.main(verbosity=2)
