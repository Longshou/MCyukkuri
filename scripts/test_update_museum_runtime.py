"""Unit tests for update_museum_runtime.py local assembly, retry, and client-wait switching."""
import contextlib
import hashlib
import io
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import update_museum_runtime as umr

TMP = Path(__file__).resolve().parents[1] / '.local/tmp'


def scratch():
    TMP.mkdir(parents=True, exist_ok=True)
    return TMP


def git(cwd, *args):
    return subprocess.run(['git', *args], cwd=cwd, check=True, text=True, encoding='utf-8', capture_output=True).stdout.strip()


class UpdateRuntimeTests(unittest.TestCase):
    def make_repo(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        repo = Path(td.name) / 'repo'
        repo.mkdir()
        git(repo, 'init', '-q', '-b', 'main')
        git(repo, 'config', 'user.name', 'umr test')
        git(repo, 'config', 'user.email', 'umr@example.invalid')
        (repo / 'gradle.properties').write_text('mod_id=mcyukkuri\nmod_version=1.0.0\n', encoding='utf-8')
        tpl = repo / 'src/main/templates/META-INF/neoforge.mods.toml'
        tpl.parent.mkdir(parents=True)
        tpl.write_text('modId="${mod_id}"\nversion="${mod_version}"\n', encoding='utf-8')
        java = repo / 'src/main/java/pkg/Main.java'
        java.parent.mkdir(parents=True)
        java_bytes = b'class Main {}\n'
        java.write_bytes(java_bytes)
        res = repo / 'src/main/resources/assets/mcyukkuri/a.json'
        res.parent.mkdir(parents=True)
        res.write_text('{"ok": true}\n', encoding='utf-8')
        bb = repo / 'src/main/resources/assets/mcyukkuri/skip.bbmodel'
        bb.write_text('{}\n', encoding='utf-8')
        git(repo, 'add', '.')
        git(repo, 'commit', '-q', '-m', 'init')
        return repo, git(repo, 'rev-parse', 'HEAD'), hashlib.sha256(java_bytes).hexdigest()

    def test_manifest_matches_commit_exact(self):
        repo, commit, digest = self.make_repo()
        manifest = repo.parent / 'manifest'
        manifest.write_text(f'{digest} pkg/Main.java\n', encoding='utf-8')
        self.assertTrue(umr.manifest_matches_commit(manifest, commit, repo))
        manifest.write_text(f'{"0" * 64} pkg/Main.java\n', encoding='utf-8')
        self.assertFalse(umr.manifest_matches_commit(manifest, commit, repo))
        manifest.write_text(f'{digest} pkg/Main.java\n{digest} pkg/Extra.java\n', encoding='utf-8')
        self.assertFalse(umr.manifest_matches_commit(manifest, commit, repo))

    def test_unpack_resources_and_expand_mods_toml(self):
        repo, commit, _ = self.make_repo()
        mod = repo.parent / 'mod'
        mod.mkdir()
        count = umr.unpack_resources_from_git(commit, repo, mod)
        umr.expand_mods_toml(commit, repo, mod)
        self.assertEqual(count, 1)
        self.assertTrue((mod / 'assets/mcyukkuri/a.json').is_file())
        self.assertFalse((mod / 'assets/mcyukkuri/skip.bbmodel').exists())
        toml = (mod / 'META-INF/neoforge.mods.toml').read_text(encoding='utf-8')
        self.assertEqual(toml, 'modId="mcyukkuri"\nversion="1.0.0"\n')

    def test_switch_runtime_waits_when_client_open_and_switches_on_close(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        main = Path(td.name)
        setup = main / '.local/setup'
        old_rt = setup / 'runtime-old'
        new_rt = setup / 'runtime-new'
        old_rt.mkdir(parents=True)
        new_rt.mkdir(parents=True)
        cfg_path = main / '.local/experimental-map/museum-runtime.json'
        cfg_path.parent.mkdir(parents=True)
        cfg = {'runtime': '.local/setup/runtime-old', 'commit': 'a' * 40, 'run': 1}
        orig = (json.dumps(cfg) + '\n').encode('utf-8')
        cfg_path.write_bytes(orig)
        update = main / '.local/experimental-map/updates/u1'
        update.mkdir(parents=True)

        waited = []
        with patch.object(umr, 'MAIN', main), \
                patch.object(umr, 'CONFIG', cfg_path), \
                patch.object(umr.server, 'museum_clients', return_value=['java.exe PID=42']), \
                patch.object(umr.server, 'wait_closed', side_effect=lambda wait, poll: waited.append((wait, poll))), \
                patch.object(umr, 'runtime_dirs_in_use', return_value={old_rt: []}), \
                contextlib.redirect_stdout(io.StringIO()) as out:
            umr.switch_runtime(dict(cfg), orig, new_rt, [old_rt], 'b' * 40, 'local', update,
                               wait_open=True, poll=5, extra={'source': 'local'})

        self.assertEqual(waited, [(True, 5)])
        self.assertIn('Waiting to switch the moment it closes', out.getvalue())
        saved = json.loads(cfg_path.read_text(encoding='utf-8'))
        self.assertEqual(saved['commit'], 'b' * 40)
        self.assertEqual(saved['run'], 'local')
        self.assertEqual(saved['source'], 'local')
        self.assertFalse(old_rt.exists())

    def test_run_retry_retries_transient_network_drop_and_cleans_dir(self):
        td = tempfile.TemporaryDirectory(dir=scratch())
        self.addCleanup(td.cleanup)
        art = Path(td.name) / 'artifact'
        art.mkdir()
        (art / 'partial.bin').write_bytes(b'half')
        calls = []

        def fake_run(cmd, cwd, text, encoding, capture_output):
            calls.append(1)
            if len(calls) == 1:
                return subprocess.CompletedProcess(cmd, 1, '', 'error connecting: connection reset by peer')
            return subprocess.CompletedProcess(cmd, 0, 'ok', '')

        with patch.object(umr.subprocess, 'run', side_effect=fake_run), \
                patch.object(umr.time, 'sleep'), \
                contextlib.redirect_stdout(io.StringIO()):
            out = umr.run_retry(['gh', 'run', 'download'], clean_dir=art)
        self.assertEqual((len(calls), out), (2, 'ok'))
        self.assertFalse((art / 'partial.bin').exists())


if __name__ == '__main__':
    unittest.main(verbosity=2)
