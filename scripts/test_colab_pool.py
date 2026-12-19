"""colab_pool.py queueing: waiting jobs claim ready VMs from state.json, a local CLI that cannot start is
retried with backoff and never read as a dead VM or a Colab refusal, up to 2 isolated demos share one L4 VM
on separate Xvfb displays while captures still check capture.lock, allocation refusals fail fast with exponential
backoff and fall back l4 -> t4 -> highmem, update notices are stripped, and timed-out/hiccupping demos keep and
stream finished scenes. Uses a fake CLI and an isolated pool dir."""
import base64
import contextlib
import hashlib
import io
import os
import re
import ssl
import subprocess
import sys
import tarfile
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import colab_pool as pool

FAKE_CLI = '''
import os, sys, pathlib
d = pathlib.Path(os.environ["FAKE_COLAB_DIR"])
args = sys.argv[1:]
with (d / "calls.log").open("a") as f:
    f.write(" ".join(args) + "\\n")
n = len((d / "calls.log").read_text().splitlines())
mode = (d / "mode").read_text().strip()
if mode == "local_fail" or (mode.startswith("fail_first:") and n <= int(mode.split(":")[1])):
    import ctypes
    ctypes.windll.kernel32.ExitProcess(0xC0000142)  # the real exit status: sys.exit would truncate it
if mode == "refuse_new" and "new" in args:
    print("[colab] precondition failed: too many sessions")
    sys.exit(1)
sys.exit(0)
'''

NT_ONLY = unittest.skipUnless(os.name == 'nt', 'NT status exit codes only exist on Windows')


class PoolCase(unittest.TestCase):
    def setUp(self):
        scratch = Path(__file__).resolve().parents[1] / '.local/tmp'
        scratch.mkdir(parents=True, exist_ok=True)
        directory = tempfile.TemporaryDirectory(dir=scratch)
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        (self.root / 'fake_colab.py').write_text(FAKE_CLI, encoding='utf-8')
        (self.root / 'fake').mkdir()
        self.set_mode('ok')
        pool.configure_pool_dir(self.root / 'pool')
        self.addCleanup(pool.configure_pool_dir, None)
        self.stack = contextlib.ExitStack()
        self.addCleanup(self.stack.close)
        self.stack.enter_context(patch.dict(os.environ, {'FAKE_COLAB_DIR': str(self.root / 'fake')}))
        self.stack.enter_context(patch.object(pool, 'colab_cmd', lambda *a: [sys.executable, str(self.root / 'fake_colab.py'), *a]))
        self.stack.enter_context(patch.object(pool, 'ensure_watchdog', lambda: None))
        self.stack.enter_context(patch.object(pool.time, 'sleep', lambda s: None))
        self.stack.enter_context(patch.object(pool, 'LOCAL_LAUNCH_BACKOFF_S', (0, 0, 0)))

    def set_mode(self, mode):
        (self.root / 'fake' / 'mode').write_text(mode, encoding='utf-8')

    def calls(self):
        log = self.root / 'fake' / 'calls.log'
        return log.read_text(encoding='utf-8').splitlines() if log.is_file() else []

    def seed(self, sessions=(), jobs=(), waiters=()):
        state = pool.empty_state()
        for sess in sessions:
            state['sessions'][sess['name']] = sess
        for job in jobs:
            state['active_jobs'][job['job_id']] = job
        for wid, since, extra in waiters:
            state['waiters'][wid] = {'kind': 'l4', 'job_kind': 'demo', 'pid': os.getpid(),
                                     'started': pool.server.process_started(os.getpid()), 'label': wid, 'since': since, **extra}
        pool.save_state(state)

    def state(self):
        return pool.load_state()


def ready_vm(name, verified_ago=400):
    now = time.time()
    return {'name': name, 'kind': 'l4', 'ready': True, 'runner_version': pool.RUNNER_VERSION,
            'runner_hash': pool.RUNNER_HASH, 'created_at': now - 3000, 'idle_since': now - 400,
            'idle_limit_s': 720, 'last_verified_at': now - verified_ago}


def remote_tars(root, served):
    """Write the archives a fake VM serves, so fake downloads carry the bytes the manifest hashed."""
    remote_dir = Path(root) / 'remote'
    remote_dir.mkdir(exist_ok=True)
    files = {}
    for name, members in served.items():
        path = remote_dir / name
        with tarfile.open(path, 'w:gz') as tar:
            for rel, data in members.items():
                info = tarfile.TarInfo(rel)
                info.size = len(data)
                tar.addfile(info, io.BytesIO(data))
        files[name] = path
    return files


def serve_manifest(code, remote_files):
    """Answer the chunked-download manifest snippet for the remote path it names."""
    src = re.search(r"split_for_download\('([^']+)'", code).group(1)
    ns = {}
    exec(pool.DOWNLOAD_SPLIT_SOURCE, ns)
    return 0, '', ns['split_for_download'](str(remote_files[Path(src).name]), pool.DOWNLOAD_CHUNK_BYTES)


def demo_job(job_id, session, finishing=False, display_index=0, job_kind='demo'):
    pid = os.getpid()
    return {'job_id': job_id, 'kind': 'l4', 'job_kind': job_kind, 'weight': 2, 'session': session, 'pid': pid,
            'started': pool.server.process_started(pid), 'remote_pid': 1, 'label': job_id, 'since': time.time(),
            'finishing': finishing, 'display_index': display_index}


class LocalCliTests(PoolCase):
    def test_classifies_nt_status_exits_only(self):
        if os.name != 'nt':
            self.skipTest('Windows only')
        self.assertTrue(pool.is_local_launch_failure(3221225794))
        for rc in (0, 1, 3, 75, 124, 127, None):
            self.assertFalse(pool.is_local_launch_failure(rc), rc)

    @NT_ONLY
    def test_launch_failure_is_retried_then_reported_as_local(self):
        self.set_mode('local_fail')
        with self.assertRaises(pool.LocalCliError) as ctx:
            pool.run_colab('sessions', capture=True, check=False)
        self.assertEqual(len(self.calls()), pool.LOCAL_LAUNCH_ATTEMPTS)
        self.assertIn('not a Colab refusal', str(ctx.exception))

    @NT_ONLY
    def test_launch_failure_that_clears_is_not_an_error(self):
        self.set_mode('fail_first:2')
        res = pool.run_colab('sessions', capture=True, check=False)
        self.assertEqual((res.returncode, len(self.calls())), (0, 3))

    def test_colab_refusal_is_returned_not_retried(self):
        self.set_mode('refuse_new')
        res = pool.run_colab('new', '-s', 'x', capture=True, check=False)
        self.assertEqual((res.returncode, len(self.calls())), (1, 1))
        self.assertIn('precondition failed', res.stdout)

    def test_strip_colab_update_notice(self):
        raw = (
            "[colab] A new version of colab-cli is available (0.3.2 -> 0.4.0)\n"
            "[colab] Run 'colab update' to install it.\n"
            "mcy-tpool-l4-a\tRUNNING\n"
        )
        self.assertEqual(pool.strip_colab_update_notice(raw), "mcy-tpool-l4-a\tRUNNING\n")

    def test_remote_gl_probe_accepts_tesla_t4_and_rejects_llvmpipe(self):
        # Execute REMOTE_COMMON_LIB in an isolated namespace to verify Tesla T4 vendor/renderer acceptance.
        import types
        fake_fcntl = types.SimpleNamespace(LOCK_EX=1, LOCK_UN=2, flock=lambda *a: None)
        ns = {}
        with patch.dict(sys.modules, {'fcntl': fake_fcntl}):
            exec(pool.REMOTE_COMMON_LIB, ns)
        ns['GL_INFO_FILE'] = self.root / 'gl_info.json'
        ns['GL_LOCK'] = self.root / 'gl.lock'
        t4_out = (
            "OpenGL vendor string: NVIDIA Corporation\n"
            "OpenGL renderer string: Tesla T4/PCIe/SSE2\n"
            "OpenGL version string: 4.6.0 NVIDIA 580.82.07\n"
        )
        with patch.object(ns['subprocess'], 'run',
                          lambda *a, **k: subprocess.CompletedProcess(a[0], 0, t4_out, '')):
            info = ns['probe_gl_backend'](':99', {}, {'has_nvidia_egl': True})
        self.assertEqual(info['backend'], 'virtualgl-egl')
        self.assertEqual(info['renderer'], 'Tesla T4/PCIe/SSE2')

        # Must still reject silent llvmpipe fallback when an NVIDIA GPU is present.
        ns['GL_INFO_FILE'].unlink(missing_ok=True)
        sw_out = "OpenGL vendor string: Mesa\nOpenGL renderer string: llvmpipe (LLVM 15)\n"
        with patch.object(ns['subprocess'], 'run',
                          lambda *a, **k: subprocess.CompletedProcess(a[0], 0, sw_out, '')):
            with self.assertRaises(RuntimeError):
                ns['probe_gl_backend'](':99', {}, {'has_nvidia_egl': True})


@NT_ONLY
class ClaimTests(PoolCase):
    def test_trusted_idle_vm_capture_checks_only_its_capture_lock(self):
        # a trusted record needs no listing or probe; a capture still checks the VM's capture lock, and a check the
        # local CLI cannot answer counts as free (it proves nothing about the VM)
        self.set_mode('local_fail')
        self.seed([ready_vm('mcy-tpool-l4-a')])
        sess = pool.acquire_job_slot('l4', 'capture', 'job-1', 'one')
        self.assertEqual(sess['name'], 'mcy-tpool-l4-a')
        self.assertTrue(self.calls())
        self.assertTrue(all(call.startswith('exec ') for call in self.calls()), self.calls())
        self.assertIn('job-1', self.state()['active_jobs'])
        self.assertEqual(self.state()['waiters'], {})

    def test_trusted_idle_l4_takes_two_isolated_demos_without_cli_calls(self):
        # Demos use isolated Xvfb displays (:99 / :100) and job-private capture/preview dirs (no capture.lock RPC).
        self.set_mode('local_fail')
        self.seed([ready_vm('mcy-tpool-l4-a')])
        s1 = pool.acquire_job_slot('l4', 'demo', 'job-1', 'one')
        s2 = pool.acquire_job_slot('l4', 'demo', 'job-2', 'two')
        self.assertEqual(s1['name'], 'mcy-tpool-l4-a')
        self.assertEqual(s2['name'], 'mcy-tpool-l4-a')
        self.assertEqual(sorted([s1['display_index'], s2['display_index']]), [0, 1])
        self.assertEqual(self.calls(), [])
        # A 3rd demo does not fit on the full 2-demo L4.
        st = self.state()
        self.assertFalse(pool.can_take(st, st['sessions']['mcy-tpool-l4-a'], 'demo'))

    def test_busy_capture_lock_keeps_a_capture_off_that_vm(self):
        self.seed([ready_vm('mcy-tpool-l4-a')])
        stops = []

        def stop_after_few(seconds):
            stops.append(seconds)
            if len(stops) >= 5:
                raise KeyboardInterrupt

        with patch.object(pool, 'capture_lock_held', lambda *a, **k: True), \
                patch.dict(os.environ, {'MCY_COLAB_MAX_VMS_L4': '1'}), \
                patch.object(pool.time, 'sleep', stop_after_few):
            with self.assertRaises(KeyboardInterrupt):
                pool.acquire_job_slot('l4', 'capture', 'job-1', 'one')
        self.assertEqual(self.state()['active_jobs'], {})
        self.assertGreater(self.state()['sessions']['mcy-tpool-l4-a']['capture_busy_until'], time.time())

    def test_stale_vm_is_kept_when_the_probe_cannot_launch_and_probed_once_per_interval(self):
        self.set_mode('local_fail')
        self.seed([ready_vm('mcy-tpool-l4-a', verified_ago=3600)])
        self.assertIsNone(pool.select_session('l4', 'demo'))
        first = len(self.calls())
        self.assertGreater(first, 0)
        self.assertIn('mcy-tpool-l4-a', self.state()['sessions'])
        for _ in range(5):
            self.assertIsNone(pool.select_session('l4', 'demo'))
        self.assertEqual(len(self.calls()), first)

    def test_stale_vm_missing_from_the_listing_is_dropped(self):
        # the control for trusting state: a stale record still goes through the real probe, and a working CLI that
        # neither answers it nor lists the session proves the VM dead
        self.seed([ready_vm('mcy-tpool-l4-a', verified_ago=3600)])
        self.assertIsNone(pool.select_session('l4', 'demo'))
        self.assertNotIn('mcy-tpool-l4-a', self.state()['sessions'])

    def test_unverified_release_makes_the_next_claim_probe(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-1', 'mcy-tpool-l4-a')])
        pool.release_job_slot('job-1', verified=False)
        self.assertFalse(pool.trusted(self.state()['sessions']['mcy-tpool-l4-a']))
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-2', 'mcy-tpool-l4-a')])
        pool.release_job_slot('job-2', verified=True)
        self.assertTrue(pool.trusted(self.state()['sessions']['mcy-tpool-l4-a']))

    def test_waiter_loop_launches_one_listing_per_interval(self):
        # both L4 VMs are full (2 demos each) and the maximum is reached: the waiter polls state.json and nothing else
        self.seed([ready_vm('mcy-tpool-l4-a'), ready_vm('mcy-tpool-l4-b')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', display_index=1),
                        demo_job('job-b1', 'mcy-tpool-l4-b', display_index=0),
                        demo_job('job-b2', 'mcy-tpool-l4-b', display_index=1)])
        sleeps = []

        def stop_after_many(seconds):
            sleeps.append(seconds)
            if len(sleeps) >= 40:
                raise KeyboardInterrupt

        with patch.dict(os.environ, {'MCY_COLAB_MAX_VMS_L4': '2'}), patch.object(pool.time, 'sleep', stop_after_many):
            with self.assertRaises(KeyboardInterrupt):
                pool.acquire_job_slot('l4', 'demo', 'job-5', 'five')
        self.assertEqual(len(sleeps), 40)
        self.assertEqual(self.calls(), ['sessions'])
        self.assertEqual(self.state()['waiters'], {})


class DemoRecoveryTests(PoolCase):
    def test_scenes_finished_before_a_timeout_are_downloaded(self):
        extract = self.root / 'extract'
        served = {
            'demo-one.tar.gz': {'previews/demo-one/index.html': b'one',
                                'previews/demo-one/demo-01.mp4': b'v1'},
            'demo-two.tar.gz': {'previews/demo-two/index.html': b'two',
                                'previews/demo-two/demo-01.mp4': b'v2'},
        }
        remote_files = remote_tars(self.root, served)
        polls = {'n': 0}

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'split_for_download' in code:
                return serve_manifest(code, remote_files)
            if 'pid_file' in code:
                return 0, '', {'pid': 4242}
            if 'b64' in code:  # poll: recording starts, then two scenes finish, then no progress until the clock runs out
                polls['n'] += 1
                chunk = b'[colab-pool] Recording started\n' if polls['n'] == 1 else b''
                partial = ['demo-one.tar.gz'] if polls['n'] >= 2 else []
                if polls['n'] >= 3:
                    partial = ['demo-one.tar.gz', 'demo-two.tar.gz']
                return 0, '', {'offset': 0, 'b64': base64.b64encode(chunk).decode(), 'done': None,
                               'alive': True, 'partial': partial}
            if 'partial' in code:  # the rescue listing before the kill
                return 0, '', {'partial': ['demo-one.tar.gz', 'demo-two.tar.gz']}
            return 0, '', None

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            if args[0] == 'download':
                Path(args[4]).write_bytes(remote_files[Path(args[3]).name].read_bytes())
            return subprocess.CompletedProcess(args, 0, '', '')

        released, killed, live_topics = [], [], []
        with self.assertRaises(TimeoutError):
            self.run_demo_to_timeout(fake_exec, fake_run_colab, extract, timeout=0.4, released=released, killed=killed,
                                     live_topics=live_topics)
        self.assertEqual((extract / 'previews/demo-one/index.html').read_bytes(), b'one')
        self.assertEqual((extract / 'previews/demo-two/demo-01.mp4').read_bytes(), b'v2')
        self.assertEqual(live_topics, ['demo-one', 'demo-two'])
        self.assertFalse((extract / 'previews/demo-three').exists())
        self.assertEqual(released, [False])  # the slot is released unverified so the next claim probes the VM
        self.assertTrue(killed)

    def test_a_demo_with_no_new_file_for_the_stall_window_fails_but_a_slow_one_does_not(self):
        def poll_with(idle_s):
            def fake_exec(session_name, code, timeout=60, env=None, stream=False):
                if 'pid_file' in code:
                    return 0, '', {'pid': 4242}
                if 'b64' in code:
                    chunk = b'[colab-pool] Recording started\n'
                    return 0, '', {'offset': 0, 'b64': base64.b64encode(chunk).decode(), 'done': None,
                                   'alive': True, 'partial': [], 'idle_s': idle_s}
                if 'partial' in code:
                    return 0, '', {'partial': []}
                return 0, '', None
            return fake_exec

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            return subprocess.CompletedProcess(args, 0, '', '')

        killed = []
        with self.assertRaisesRegex(TimeoutError, 'stalled'):
            self.run_demo_to_timeout(poll_with(pool.DEMO_STALL_S + 1), fake_run_colab, self.root / 'extract-stalled',
                                     timeout=3600, released=[], killed=killed, live_topics=[])
        self.assertTrue(killed)
        # Recording slowly (a new file every few seconds) only meets the outer cap.
        with self.assertRaisesRegex(TimeoutError, 'recorded for over'):
            self.run_demo_to_timeout(poll_with(3.0), fake_run_colab, self.root / 'extract-slow',
                                     timeout=0.4, released=[], killed=[], live_topics=[])

    def run_demo_to_timeout(self, fake_exec, fake_run_colab, extract, timeout, released, killed, live_topics):
        def fake_git(tree, *command):
            return '0' if command[:1] == ('rev-list',) else 'a' * 40

        real_sleep = time.sleep
        with patch.object(pool, 'git', fake_git), \
                patch.object(pool, 'choose_machine', lambda kind, machine: 'l4'), \
                patch.object(pool, 'acquire_job_slot', lambda *a, **k: {'name': 'mcy-tpool-l4-a', 'ready': True, 'runner_version': pool.RUNNER_VERSION, 'runner_hash': pool.RUNNER_HASH}), \
                patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                patch.object(pool, 'update_job', lambda *a, **k: None), \
                patch.object(pool, 'mark_verified', lambda *a, **k: None), \
                patch.object(pool, 'release_job_slot', lambda job_id, verified: released.append(verified)), \
                patch.object(pool, 'kill_remote_job', lambda *a, **k: killed.append(True)), \
                patch.object(pool, 'exec_snippet', fake_exec), \
                patch.object(pool, 'run_colab', fake_run_colab), \
                patch.object(pool.time, 'sleep', lambda s: real_sleep(0.01)):
            pool.run_pooled_job(self.root / 'source', 'demo', 'l4',
                                {'mode': 'demo', 'tool_args': [], 'topics': [], 'size': [1280, 720]},
                                self.root / 'stage', extract_to=extract, timeout=timeout, label='test',
                                on_demo_downloaded=lambda topic, target: live_topics.append(topic))

    def test_poll_hiccups_recover_when_session_is_alive_and_fail_fast_when_gone(self):
        extract = self.root / 'extract2'
        served = {'demo-one.tar.gz': {'previews/demo-one/index.html': b'one'},
                  'download.tar.gz': {'colab_result.json': b'{"exit_code": 0}'}}
        remote_files = remote_tars(self.root, served)
        polls = {'n': 0}

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'split_for_download' in code:
                return serve_manifest(code, remote_files)
            if 'pid_file' in code:
                return 0, '', {'pid': 5151}
            if 'b64' in code:
                polls['n'] += 1
                if polls['n'] in (2, 3, 4, 5):  # 4 transient poll hiccups (triggers live check on #4)
                    return 124, 'timeout', None
                if polls['n'] == 1:
                    return 0, '', {'offset': 0, 'b64': base64.b64encode(b'[colab-pool] Recording started\n').decode(),
                                   'done': None, 'alive': True, 'partial': ['demo-one.tar.gz']}
                return 0, '', {'offset': 0, 'b64': '', 'done': {'exit_code': 0}, 'alive': False, 'partial': ['demo-one.tar.gz']}
            return 0, '', None

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            if args[0] == 'download':
                Path(args[4]).write_bytes(remote_files[Path(args[3]).name].read_bytes())
            return subprocess.CompletedProcess(args, 0, '', '')

        def fake_git(tree, *command):
            return '0' if command[:1] == ('rev-list',) else 'b' * 40

        live_topics = []
        with patch.object(pool, 'git', fake_git), \
                patch.object(pool, 'choose_machine', lambda kind, machine: 'l4'), \
                patch.object(pool, 'acquire_job_slot', lambda *a, **k: {'name': 'mcy-tpool-l4-a', 'ready': True, 'runner_version': pool.RUNNER_VERSION, 'runner_hash': pool.RUNNER_HASH}), \
                patch.object(pool, 'list_sessions', lambda env=None: (True, 'mcy-tpool-l4-a\tRUNNING', {'l4': ['mcy-tpool-l4-a']})), \
                patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                patch.object(pool, 'update_job', lambda *a, **k: None), \
                patch.object(pool, 'mark_verified', lambda *a, **k: None), \
                patch.object(pool, 'release_job_slot', lambda *a, **k: None), \
                patch.object(pool, 'exec_snippet', fake_exec), \
                patch.object(pool, 'run_colab', fake_run_colab), \
                patch.object(pool, 'POLL_FAIL_BACKOFF_S', (0, 0, 0, 0, 0, 0, 0, 0)):
            info = pool.run_pooled_job(
                self.root / 'source', 'demo', 'l4',
                {'mode': 'demo', 'tool_args': [], 'topics': ['demo-one'], 'size': [1280, 720]},
                self.root / 'stage2', extract_to=extract, timeout=30.0, label='hiccup',
                on_demo_downloaded=lambda topic, target: live_topics.append(topic),
            )
        self.assertEqual(info['exec_rc'], 0)
        self.assertEqual(live_topics, ['demo-one'])
        self.assertGreaterEqual(polls['n'], 6)

        # If the session disappears from `colab sessions` during poll failures, fail fast on failure #4.
        gone_polls = {'n': 0}

        def fake_exec_gone(session_name, code, timeout=60, env=None, stream=False):
            if 'pid_file' in code:
                return 0, '', {'pid': 5152}
            if 'b64' in code:
                gone_polls['n'] += 1
                return 124, 'timeout', None
            return 0, '', None

        with patch.object(pool, 'git', fake_git), \
                patch.object(pool, 'choose_machine', lambda kind, machine: 'l4'), \
                patch.object(pool, 'acquire_job_slot', lambda *a, **k: {'name': 'mcy-tpool-l4-gone', 'ready': True, 'runner_version': pool.RUNNER_VERSION, 'runner_hash': pool.RUNNER_HASH}), \
                patch.object(pool, 'list_sessions', lambda env=None: (True, '', {})), \
                patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                patch.object(pool, 'update_job', lambda *a, **k: None), \
                patch.object(pool, 'mark_verified', lambda *a, **k: None), \
                patch.object(pool, 'release_job_slot', lambda *a, **k: None), \
                patch.object(pool, 'kill_remote_job', lambda *a, **k: None), \
                patch.object(pool, 'exec_snippet', fake_exec_gone), \
                patch.object(pool, 'run_colab', fake_run_colab), \
                patch.object(pool, 'POLL_FAIL_BACKOFF_S', (0, 0, 0, 0, 0, 0, 0, 0)):
            with self.assertRaises(RuntimeError) as ctx:
                pool.run_pooled_job(
                    self.root / 'source', 'demo', 'l4',
                    {'mode': 'demo', 'tool_args': [], 'topics': ['demo-one'], 'size': [1280, 720]},
                    self.root / 'stage3', extract_to=self.root / 'extract3', timeout=30.0, label='gone',
                )
        self.assertIn('disappeared', str(ctx.exception))
        self.assertEqual(gone_polls['n'], 4)


class ChunkedDownloadTests(PoolCase):
    """Large archives come back in resumable chunks: a corrupt or stalled chunk is retried, and the per-chunk
    timeout follows the chunk size and the throughput this job has measured (12-12 lost a 230 MB archive to a
    fixed 300 s cap)."""

    def setUp(self):
        super().setUp()
        self.remote_dir = self.root / 'remote'
        self.remote_dir.mkdir()
        self.payload = bytes(range(251)) * 13  # 3263 bytes: not a multiple of the 16-byte chunk used here
        self.tar = self.remote_dir / 'download.tar.gz'
        self.tar.write_bytes(self.payload)

    def fake_exec(self, cleanup_calls, chunk_bytes):
        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'split_for_download' in code:
                ns = {}
                exec(pool.DOWNLOAD_SPLIT_SOURCE, ns)
                return 0, '', ns['split_for_download'](str(self.tar), chunk_bytes)
            if 'os.remove' in code:
                cleanup_calls.append(code)
                return 0, '', {'cleaned': True}
            raise AssertionError(code)
        return fake_exec

    def test_timeout_scales_with_chunk_size_and_measured_throughput(self):
        chunk = 8 * 1024 * 1024
        self.assertEqual(pool.download_chunk_timeout(chunk, 2 * 1024 * 1024), pool.DOWNLOAD_MIN_TIMEOUT_S)
        slow = pool.download_chunk_timeout(chunk, 100 * 1024)
        self.assertGreater(slow, pool.DOWNLOAD_MIN_TIMEOUT_S)
        self.assertGreater(pool.download_chunk_timeout(chunk * 2, 100 * 1024), slow)
        self.assertEqual(pool.download_chunk_timeout(chunk, None), pool.DOWNLOAD_MIN_TIMEOUT_S)

    def test_corrupt_chunk_is_retried_and_the_join_verifies(self):
        cleanup_calls, downloads = [], []
        state = {'corrupt_first': True}

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            remote, local = Path(args[3]), Path(args[4])
            downloads.append((remote, timeout))
            data = remote.read_bytes()
            if state['corrupt_first']:
                state['corrupt_first'] = False
                local.write_bytes(data[:-1])  # the CLI "succeeded" but the chunk is short
            else:
                local.write_bytes(data)
            return subprocess.CompletedProcess(args, 0, '', '')

        target = self.root / 'local/download.tar.gz'
        with patch.object(pool, 'DOWNLOAD_CHUNK_BYTES', 16), \
                patch.object(pool, 'exec_snippet', self.fake_exec(cleanup_calls, 16)), \
                patch.object(pool, 'run_colab', fake_run_colab):
            stats = pool.download_remote_file('mcy-tpool-l4-a', str(self.tar), target)

        self.assertIsNotNone(stats)
        self.assertEqual(target.read_bytes(), self.payload)
        self.assertEqual(stats['parts'], (len(self.payload) + 15) // 16)
        self.assertEqual(stats['bytes'], len(self.payload))
        self.assertEqual(len(downloads), stats['parts'] + 1)  # the corrupt first chunk was fetched twice
        self.assertEqual([p.name for p in target.parent.glob('*.part*')], [])
        self.assertEqual(len(cleanup_calls), 1)
        self.assertIn('download.tar.gz.part000', cleanup_calls[0])

    def test_a_chunk_that_keeps_failing_gives_up_without_a_partial_file(self):
        downloads = []

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            downloads.append(args[3])
            Path(args[4]).write_bytes(b'corrupt')
            return subprocess.CompletedProcess(args, 0, '', '')

        target = self.root / 'local/download.tar.gz'
        with patch.object(pool, 'DOWNLOAD_CHUNK_BYTES', 1024), \
                patch.object(pool, 'exec_snippet', self.fake_exec([], 1024)), \
                patch.object(pool, 'run_colab', fake_run_colab):
            stats = pool.download_remote_file('mcy-tpool-l4-a', str(self.tar), target)

        self.assertIsNone(stats)
        self.assertEqual(len(downloads), pool.DOWNLOAD_ATTEMPTS)
        self.assertFalse(target.exists())
        self.assertEqual([p.name for p in target.parent.glob('*.part*')], [])

    def test_a_long_transfer_heartbeats_the_vm(self):
        # Colab culled a session 23 min after its last cell while a file-only transfer was still running (12-12).
        beats, cleanup_calls = [], []

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'split_for_download' in code:
                ns = {}
                exec(pool.DOWNLOAD_SPLIT_SOURCE, ns)
                return 0, '', ns['split_for_download'](str(self.tar), 1024)
            if 'alive' in code:
                beats.append(code)
                return 124, 'timeout', None  # an unanswered heartbeat must not end a working transfer
            if 'os.remove' in code:
                cleanup_calls.append(code)
                return 0, '', {'cleaned': True}
            raise AssertionError(code)

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            Path(args[4]).write_bytes(Path(args[3]).read_bytes())
            return subprocess.CompletedProcess(args, 0, '', '')

        target = self.root / 'local/download.tar.gz'
        with patch.object(pool, 'DOWNLOAD_CHUNK_BYTES', 1024), \
                patch.object(pool, 'DOWNLOAD_HEARTBEAT_S', 0.0), \
                patch.object(pool, 'exec_snippet', fake_exec), \
                patch.object(pool, 'run_colab', fake_run_colab):
            stats = pool.download_remote_file('mcy-tpool-l4-a', str(self.tar), target)
        self.assertIsNotNone(stats)
        self.assertEqual(target.read_bytes(), self.payload)
        self.assertEqual(len(beats), stats['parts'])  # one beat after every chunk when the interval has passed
        self.assertEqual(len(cleanup_calls), 1)

    def test_a_small_file_downloads_whole_without_split_parts(self):
        cleanup_calls, downloads = [], []

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            downloads.append(Path(args[3]))
            Path(args[4]).write_bytes(Path(args[3]).read_bytes())
            return subprocess.CompletedProcess(args, 0, '', '')

        target = self.root / 'local/download.tar.gz'
        with patch.object(pool, 'DOWNLOAD_CHUNK_BYTES', 10 * 1024), \
                patch.object(pool, 'exec_snippet', self.fake_exec(cleanup_calls, 10 * 1024)), \
                patch.object(pool, 'run_colab', fake_run_colab):
            stats = pool.download_remote_file('mcy-tpool-l4-a', str(self.tar), target)

        self.assertIsNotNone(stats)
        self.assertEqual(target.read_bytes(), self.payload)
        self.assertEqual(downloads, [Path(str(self.tar))])
        self.assertEqual(cleanup_calls, [])


class DownloadKeepsVmTests(PoolCase):
    def test_final_download_runs_while_the_job_still_holds_the_vm(self):
        # The watchdog only idle-stops sessions with no active job, so a long download must still be one.
        self.seed([dict(ready_vm('mcy-tpool-l4-a'), runner_version=pool.RUNNER_VERSION)])
        archive = io.BytesIO()
        with tarfile.open(fileobj=archive, mode='w:gz') as tar:
            data = b'{"exit_code": 0}'
            info = tarfile.TarInfo('colab_result.json')
            info.size = len(data)
            tar.addfile(info, io.BytesIO(data))
        tar_bytes = archive.getvalue()
        digest = hashlib.sha256(tar_bytes).hexdigest()
        busy_during_download = []

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'capture.lock' in code:
                return 0, '', {'held': False}
            if 'pid_file' in code:
                return 0, '', {'pid': 4242}
            if 'b64' in code:
                return 0, '', {'offset': 0, 'b64': '', 'done': {'exit_code': 0}, 'alive': False, 'partial': []}
            if 'split_for_download' in code:
                return 0, '', {'path': '/content/jobs/j/download.tar.gz', 'size': len(tar_bytes),
                               'sha256': digest, 'parts': [{'name': 'download.tar.gz', 'size': len(tar_bytes),
                                                            'sha256': digest}]}
            return 0, '', {'ok': True}

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            if args[0] == 'download':
                busy_during_download.append(set(pool.load_state()['active_jobs']))
                Path(args[4]).write_bytes(tar_bytes)
            return subprocess.CompletedProcess(args, 0, '', '')

        def fake_git(tree, *command):
            return '0' if command[:1] == ('rev-list',) else 'c' * 40

        extract = self.root / 'extract'
        with patch.object(pool, 'git', fake_git), \
                patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                patch.object(pool, 'exec_snippet', fake_exec), \
                patch.object(pool, 'run_colab', fake_run_colab):
            info = pool.run_pooled_job(
                self.root / 'source', 'capture', 'l4',
                {'mode': 'capture', 'tool_args': [], 'topics': [], 'size': [1280, 720]},
                self.root / 'stage', extract_to=extract, timeout=30.0, label='busy',
            )
        self.assertTrue(info['download_ok'])
        self.assertEqual(len(busy_during_download), 1)
        self.assertTrue(busy_during_download[0], 'the job must still hold the VM while downloading')
        self.assertEqual(pool.load_state()['active_jobs'], {})  # released only after the download
        self.assertTrue((extract / 'colab_result.json').is_file())


def fake_git_for_smoke(tree, *command):
    return '0' if command[:1] == ('rev-list',) else 'd' * 40


class SmokeRoutingTests(PoolCase):
    def test_smoke_auto_is_highmem_even_with_a_warm_gpu_that_has_free_slots(self):
        self.seed([dict(ready_vm('mcy-tpool-l4-a'), runner_version=pool.RUNNER_VERSION)])
        self.assertEqual(pool.choose_machine('smoke', 'auto'), 'highmem')
        self.assertEqual(pool.choose_machine('smoke', None), 'highmem')
        self.assertEqual(pool.choose_machine('capture', 'auto'), 'l4')
        self.assertEqual(pool.choose_machine('demo', None), 'l4')

    def test_explicit_gpu_smoke_is_honoured(self):
        self.assertEqual(pool.choose_machine('smoke', 'l4'), 'l4')
        self.assertEqual(pool.choose_machine('smoke', 't4'), 't4')
        with self.assertRaises(ValueError):
            pool.choose_machine('smoke', 'a100')

    def test_pooled_smoke_asks_for_a_highmem_slot_and_never_the_warm_gpu(self):
        self.seed([dict(ready_vm('mcy-tpool-l4-a'), runner_version=pool.RUNNER_VERSION)])
        asked = []

        def fake_acquire(kind, job_kind, job_id, label, **kwargs):
            asked.append(kind)
            raise pool.ColabUnavailableError('stop here')

        for machine, expected in (('auto', 'highmem'), (None, 'highmem'), ('l4', 'l4')):
            with patch.object(pool, 'git', fake_git_for_smoke), \
                    patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                    patch.object(pool, 'acquire_job_slot', fake_acquire):
                with self.assertRaises(pool.ColabUnavailableError):
                    pool.run_pooled_job(self.root / 'source', 'smoke', machine, {'scenes': []},
                                        self.root / 'stage', label='route')
            self.assertEqual(asked[-1], expected)
        self.assertEqual(pool.load_state()['active_jobs'], {})  # no GPU claim was made on the way

    def test_highmem_stays_warm_for_an_hour_and_gpus_for_twelve_minutes(self):
        self.assertEqual(pool.idle_seconds('highmem'), 3600)
        self.assertEqual(pool.idle_seconds('l4'), 720)
        self.assertEqual(pool.idle_seconds('t4'), 720)


class TransportFallbackTests(PoolCase):
    """A Colab transport failure before the remote job starts, or a result that cannot be fetched, raises
    ColabUnavailableError (callers fall back to a local run); a remote job that ran and failed does not."""

    def run_smoke(self, fake_exec, fake_run_colab, *, download=None):
        patches = [
            patch.object(pool, 'git', fake_git_for_smoke),
            patch.object(pool, 'acquire_job_slot',
                         lambda *a, **k: {'name': 'mcy-tpool-highmem-a', 'ready': True, 'runner_version': pool.RUNNER_VERSION, 'runner_hash': pool.RUNNER_HASH}),
            patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}),
            patch.object(pool, 'update_job', lambda *a, **k: None),
            patch.object(pool, 'mark_verified', lambda *a, **k: None),
            patch.object(pool, 'release_job_slot', lambda *a, **k: None),
            patch.object(pool, 'kill_remote_job', lambda *a, **k: None),
            patch.object(pool, 'exec_snippet', fake_exec),
            patch.object(pool, 'run_colab', fake_run_colab),
        ]
        if download is not None:
            patches.append(patch.object(pool, 'download_remote_file', download))
        with contextlib.ExitStack() as stack:
            for p in patches:
                stack.enter_context(p)
            return pool.run_pooled_job(self.root / 'source', 'smoke', 'auto', {'scenes': ['x']},
                                       self.root / 'stage', extract_to=self.root / 'extract', timeout=30.0, label='fb')

    @staticmethod
    def finished_exec(exit_code=0, error=None):
        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'pid_file' in code:
                return 0, '', {'pid': 4242}
            if 'b64' in code:
                return 0, '', {'offset': 0, 'b64': '', 'done': {'exit_code': exit_code, 'error': error},
                               'alive': False, 'partial': []}
            return 0, '', {'ok': True}
        return fake_exec

    @staticmethod
    def uploading(error):
        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            if args[0] == 'upload' and error is not None:
                raise error
            return subprocess.CompletedProcess(args, 0, '', '')
        return fake_run_colab

    def write_result(self, tar_path):
        with tarfile.open(tar_path, 'w:gz') as tar:
            data = b'{"smoke_exit_code": 3}'
            info = tarfile.TarInfo('colab_result.json')
            info.size = len(data)
            tar.addfile(info, io.BytesIO(data))
        return {'bytes': 1, 'parts': 1, 'seconds': 0.1, 'bps': 10.0}

    def test_upload_cli_failure_before_launch_is_colab_unavailable_with_its_reason(self):
        failure = subprocess.CalledProcessError(1, ['colab', 'upload'], output='', stderr='SSL: UNEXPECTED_EOF_WHILE_READING')
        with self.assertRaises(pool.ColabUnavailableError) as ctx:
            self.run_smoke(self.finished_exec(), self.uploading(failure))
        self.assertIn('UNEXPECTED_EOF_WHILE_READING', str(ctx.exception))
        self.assertIsInstance(ctx.exception.__cause__, subprocess.CalledProcessError)

    def test_upload_timeout_and_connection_errors_before_launch_are_colab_unavailable(self):
        for failure in (subprocess.TimeoutExpired(['colab', 'upload'], 120), ConnectionResetError('reset'), ssl.SSLError('EOF')):
            with self.subTest(failure=type(failure).__name__), self.assertRaises(pool.ColabUnavailableError):
                self.run_smoke(self.finished_exec(), self.uploading(failure))

    def test_a_launch_that_never_answers_is_colab_unavailable(self):
        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            return 124, 'launch timed out', None
        with self.assertRaises(pool.ColabUnavailableError):
            self.run_smoke(fake_exec, self.uploading(None))

    def test_a_bug_in_our_own_code_before_launch_keeps_its_type(self):
        with self.assertRaises(ValueError):
            self.run_smoke(self.finished_exec(), self.uploading(ValueError('our own bug')))

    def test_a_remote_smoke_that_exited_non_zero_is_a_normal_result(self):
        info = self.run_smoke(self.finished_exec(exit_code=3), self.uploading(None),
                              download=lambda *a, **k: self.write_result(a[2]))
        self.assertEqual(info['exec_rc'], 3)
        self.assertTrue(info['download_ok'])

    def test_a_remote_job_that_raised_stays_a_plain_failure(self):
        with self.assertRaises(RuntimeError) as ctx:
            self.run_smoke(self.finished_exec(error='Traceback: boom'), self.uploading(None))
        self.assertNotIsInstance(ctx.exception, pool.ColabUnavailableError)

    def test_a_result_that_cannot_be_downloaded_is_colab_unavailable(self):
        with self.assertRaises(pool.ColabUnavailableError):
            self.run_smoke(self.finished_exec(), self.uploading(None), download=lambda *a, **k: None)

    def test_a_download_cli_that_breaks_is_colab_unavailable(self):
        def broken_download(*a, **k):
            raise subprocess.TimeoutExpired(['colab', 'exec'], 300)
        with self.assertRaises(pool.ColabUnavailableError):
            self.run_smoke(self.finished_exec(), self.uploading(None), download=broken_download)


@NT_ONLY
class AllocationTests(PoolCase):
    def wait(self, wid, since, **extra):
        return (wid, since, extra)

    def test_no_new_vm_while_a_ready_vm_has_room(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w1'))

    def test_no_new_vm_while_a_job_is_finishing(self):
        self.seed([ready_vm('mcy-tpool-l4-a')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', finishing=True, display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', finishing=False, display_index=1)],
                  waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w1'))

    def test_shortage_reserves_once_per_waiter_beyond_the_builds(self):
        # 1 full L4 (2 demo jobs) and 4 waiters: w1's building L4 covers w1+w2 (2 demo slots/L4), so w2 waits and w3 reserves!
        self.seed([ready_vm('mcy-tpool-l4-a')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', display_index=1)],
                  waiters=[self.wait('w1', 1), self.wait('w2', 2), self.wait('w3', 3), self.wait('w4', 4)])
        first = pool.reserve_session('l4', 'demo', 'w1')
        self.assertTrue(first)
        self.assertTrue(self.state()['waiters']['w1']['allocating'])
        # w1 now builds an L4 that will take w1 and w2, so w2 waits for it and w3 is the next real shortage
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w2'))
        self.assertTrue(pool.reserve_session('l4', 'demo', 'w3'))
        self.assertEqual(pool.waiter_rank(self.state(), 'l4', 'w2'), 0)

    def test_allocation_pause_blocks_reserving(self):
        self.seed([ready_vm('mcy-tpool-l4-a')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', display_index=1)],
                  waiters=[self.wait('w1', 1)])
        pool.block_allocation('l4', local=False)
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w1'))

    def test_local_failure_is_no_refusal_and_does_not_loop(self):
        self.set_mode('local_fail')
        self.seed(waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))
        state = self.state()
        self.assertEqual(state['sessions'], {})  # `colab new` never ran: the reserved record is dropped
        self.assertEqual(state['alloc']['l4']['fails'], 1)
        self.assertTrue(0 < state['alloc']['l4']['until'] - time.time() <= pool.LOCAL_ALLOC_BACKOFF_S[0])
        self.assertNotIn('allocating', state['waiters']['w1'])
        launched = len(self.calls())
        for _ in range(5):  # the pause (and the shared listing stamp) keep every further pass off the CLI
            self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))
        self.assertEqual(len(self.calls()), launched)

    def test_local_failures_end_the_wait_when_no_vm_exists_to_wait_for(self):
        self.set_mode('local_fail')
        self.seed(waiters=[self.wait('w1', 1)])
        state = self.state()
        state['alloc']['l4'] = {'until': 0, 'fails': pool.LOCAL_ALLOC_GIVE_UP - 1}
        pool.save_state(state)
        with self.assertRaises(pool.LocalCliError):
            pool.create_vm_if_needed('l4', 'demo', 'w1')

    def test_local_failures_never_end_a_wait_that_has_ready_vms(self):
        self.set_mode('local_fail')
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-a', 'mcy-tpool-l4-a')], waiters=[self.wait('w1', 1)])
        state = self.state()
        state['alloc']['l4'] = {'until': 0, 'fails': pool.LOCAL_ALLOC_GIVE_UP + 3}
        pool.save_state(state)
        self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))

    def test_refusal_queues_when_another_callers_vm_came_up_meanwhile(self):
        self.seed(waiters=[self.wait('w1', 1)])

        def refused(kind, name, **_):
            state = self.state()
            state['sessions'][name] = ready_vm('mcy-tpool-l4-other')
            pool.save_state(state)
            raise pool.ColabUnavailableError('Allocation refused (precondition failed)')

        with patch.object(pool, 'create_session', refused):
            self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))

    def test_refusal_with_no_vm_anywhere_still_fails_the_job(self):
        self.seed(waiters=[self.wait('w1', 1)])
        with patch.object(pool, 'create_session', side_effect=pool.ColabUnavailableError('refused')):
            with self.assertRaises(pool.ColabUnavailableError):
                pool.create_vm_if_needed('l4', 'demo', 'w1')

    def test_colab_refusal_fails_fast_with_exponential_backoff_and_no_bogus_stop(self):
        self.set_mode('refuse_new')
        self.seed([ready_vm('mcy-tpool-l4-a')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', display_index=1)],
                  waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))
        block = self.state()['alloc']['l4']
        self.assertEqual(block['fails'], 0)
        self.assertEqual(block['refusals'], 1)
        self.assertGreater(block['until'] - time.time(), pool.ALLOC_REFUSAL_BACKOFF_S[0] - 5)
        # Fails fast after 1 `colab new` attempt (not 3), and never calls `colab stop` when no session was created.
        self.assertEqual(len([c for c in self.calls() if c.startswith('new')]), 1)
        self.assertEqual([c for c in self.calls() if c.startswith('stop')], [])

        # Second refusal advances exponentially to ALLOC_REFUSAL_BACKOFF_S[1] (300s).
        st = self.state()
        st['alloc']['l4']['until'] = 0
        pool.save_state(st)
        self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))
        block2 = self.state()['alloc']['l4']
        self.assertEqual(block2['refusals'], 2)
        self.assertGreater(block2['until'] - time.time(), pool.ALLOC_REFUSAL_BACKOFF_S[1] - 5)

    def test_auto_fallback_l4_to_t4_and_highmem_only_when_zero_gpu_vms(self):
        # 1. When L4 is refused and T4 succeeds, acquire_job_slot_auto picks T4.
        t4_vm = dict(ready_vm('mcy-tpool-t4-a'), kind='t4')
        tried = []

        def fake_create(kind, job_kind, wait_id, **kw):
            tried.append(kind)
            if kind == 'l4':
                pool.block_allocation('l4', local=False)
                return None
            if kind == 't4':
                st = self.state()
                st['sessions'][t4_vm['name']] = t4_vm
                pool.save_state(st)
                return t4_vm['name']
            return None

        with patch.object(pool, 'create_vm_if_needed', fake_create):
            sess = pool.acquire_job_slot_auto('demo', 'job-auto-1', 'auto-t4')
        self.assertEqual(sess['kind'], 't4')
        self.assertEqual(tried, ['l4', 't4'])

        # 2. When BOTH L4 and T4 are refused and zero GPU VMs exist, falls back to highmem.
        pool.save_state(pool.empty_state())
        highmem_calls = []

        def refuse_all_gpus(kind, job_kind, wait_id, **kw):
            pool.block_allocation(kind, local=False)
            return None

        def fake_highmem(kind, job_kind, job_id, label, **kw):
            highmem_calls.append(kind)
            return {'name': 'mcy-tpool-highmem-a', 'kind': 'highmem', 'ready': True, 'display_index': 0}

        with patch.object(pool, 'create_vm_if_needed', refuse_all_gpus), \
                patch.object(pool, 'acquire_job_slot', fake_highmem):
            sess2 = pool.acquire_job_slot_auto('demo', 'job-auto-2', 'auto-hm')
        self.assertEqual(sess2['kind'], 'highmem')
        self.assertEqual(highmem_calls, ['highmem'])

        # 3. When an L4 VM IS active (busy) and both L4+T4 are refused, it queues on GPU (does NOT drop to highmem).
        self.seed([ready_vm('mcy-tpool-l4-a')],
                  jobs=[demo_job('job-a1', 'mcy-tpool-l4-a', display_index=0),
                        demo_job('job-a2', 'mcy-tpool-l4-a', display_index=1)])
        sleeps = []

        def stop_soon(s):
            sleeps.append(s)
            if len(sleeps) >= 2:
                raise KeyboardInterrupt

        with patch.object(pool, 'create_vm_if_needed', refuse_all_gpus), \
                patch.object(pool, 'acquire_job_slot', side_effect=AssertionError('must not fall back to highmem')), \
                patch.object(pool.time, 'sleep', stop_soon):
            with self.assertRaises(KeyboardInterrupt):
                pool.acquire_job_slot_auto('demo', 'job-auto-3', 'auto-queue')
        self.assertGreaterEqual(len(sleeps), 2)


class RunnerHashAndPoolHygieneTests(PoolCase):
    def test_runner_hash_change_triggers_warm_vm_reupload(self):
        vm = ready_vm('mcy-tpool-highmem-a')
        vm['kind'] = 'highmem'
        vm['runner_hash'] = '0000000000000000'
        self.seed([vm])
        uploads = []

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
            if 'pid_file' in code:
                return 0, '', {'pid': 6161}
            if 'b64' in code:
                return 0, '', {'offset': 0, 'b64': '', 'done': {'exit_code': 0}, 'alive': False, 'partial': []}
            if 'split_for_download' in code:
                return serve_manifest(code, remote_tars(self.root, {'download.tar.gz': {'colab_result.json': b'{"smoke_exit_code": 0}'}}))
            return 0, '', {'ok': True}

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            if args[0] == 'download':
                tar_path = remote_tars(self.root, {'download.tar.gz': {'colab_result.json': b'{"smoke_exit_code": 0}'}})['download.tar.gz']
                Path(args[4]).write_bytes(tar_path.read_bytes())
            return subprocess.CompletedProcess(args, 0, '', '')

        def fake_git(tree, *command):
            return '0' if command[:1] == ('rev-list',) else 'e' * 40

        common_patches = [
            patch.object(pool, 'git', fake_git),
            patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}),
            patch.object(pool, 'exec_snippet', fake_exec),
            patch.object(pool, 'run_colab', fake_run_colab),
            patch.object(pool, 'upload_pool_scripts', lambda s, env=None: uploads.append(s)),
        ]
        with contextlib.ExitStack() as stack:
            for p in common_patches:
                stack.enter_context(p)
            pool.run_pooled_job(self.root / 'source', 'smoke', 'highmem', {'scenes': ['x']},
                                self.root / 'stage', extract_to=self.root / 'extract1', timeout=30.0, label='hash-1')
        self.assertEqual(uploads, ['mcy-tpool-highmem-a'])
        saved = self.state()['sessions']['mcy-tpool-highmem-a']
        self.assertEqual(saved['runner_hash'], pool.RUNNER_HASH)

        # Second run sees matching runner_hash and skips re-upload.
        uploads.clear()
        with contextlib.ExitStack() as stack:
            for p in common_patches:
                stack.enter_context(p)
            pool.run_pooled_job(self.root / 'source', 'smoke', 'highmem', {'scenes': ['x']},
                                self.root / 'stage2', extract_to=self.root / 'extract2', timeout=30.0, label='hash-2')
        self.assertEqual(uploads, [])

    def test_prune_stale_pool_files_removes_dead_locks_and_temps_keeps_live(self):
        pdir = pool.POOL_DIR
        pdir.mkdir(parents=True, exist_ok=True)
        for keep in ('state.json', 'pool.lock', 'watchdog.lock', 'watchdog.log',
                     'rpc-live-vm.lock', 'setup-live-vm.lock'):
            (pdir / keep).write_text('keep\n', encoding='utf-8')
        dead_rpc = pdir / 'rpc-dead-vm.lock'
        dead_setup = pdir / 'setup-dead-vm.lock'
        dead_tmp = pdir / '_rpc_999999_deadbeef.py'
        dead_run = pdir / '_run_job_999999_cafebabe.py'
        live_tmp = pdir / f'_rpc_{os.getpid()}_12345678.py'
        for f in (dead_rpc, dead_setup, dead_tmp, dead_run, live_tmp):
            f.write_text('x\n', encoding='utf-8')

        with patch.object(pool.server, 'process_started', lambda pid: 12345 if pid == os.getpid() else None):
            removed = pool.prune_stale_pool_files({'live-vm'})

        self.assertEqual(removed, 4)
        for gone in (dead_rpc, dead_setup, dead_tmp, dead_run):
            self.assertFalse(gone.exists(), gone.name)
        for kept in ('state.json', 'pool.lock', 'watchdog.lock', 'watchdog.log',
                     'rpc-live-vm.lock', 'setup-live-vm.lock', live_tmp.name):
            self.assertTrue((pdir / kept).exists(), kept)

    def test_upload_file_retries_small_and_chunks_large(self):
        small = self.root / 'small.bin'
        small.write_bytes(b'hello-world')
        attempts = {'n': 0}
        uploaded = {}

        def fake_run_colab(*args, capture=False, check=True, env=None, timeout=None):
            self.assertEqual(args[0], 'upload')
            attempts['n'] += 1
            if attempts['n'] == 1:
                raise subprocess.CalledProcessError(1, args)
            uploaded[args[4]] = Path(args[3]).read_bytes()
            return subprocess.CompletedProcess(args, 0, '', '')

        with patch.object(pool, 'run_colab', fake_run_colab), patch.object(pool, 'UPLOAD_CHUNK_BYTES', 16), \
                patch.object(pool, 'UPLOAD_RETRY_BACKOFF_S', (0, 0)):
            parts, digest = pool.upload_file('mcy-tpool-highmem-a', small, '/content/small.bin')
            self.assertEqual(parts, [])
            self.assertEqual(digest, hashlib.sha256(b'hello-world').hexdigest())
            self.assertEqual(uploaded['/content/small.bin'], b'hello-world')
            self.assertEqual(attempts['n'], 2)

            large_data = bytes(range(256))[:40]
            large = self.root / 'changes.bundle'
            large.write_bytes(large_data)
            parts, digest = pool.upload_file('mcy-tpool-highmem-a', large, '/content/changes.bundle')
            self.assertEqual(parts, ['/content/changes.bundle.part000',
                                     '/content/changes.bundle.part001',
                                     '/content/changes.bundle.part002'])
            self.assertEqual(digest, hashlib.sha256(large_data).hexdigest())
            self.assertEqual(b''.join(uploaded[p] for p in parts), large_data)
            self.assertEqual(list(self.root.glob('changes.bundle.part*')), [])


class FailureLogStagingTests(PoolCase):
    def staging(self):
        # The VM-side runner is shipped as one source string; run its staging functions in a fresh namespace.
        source = pool.REMOTE_JOB_RUNNER
        block = source[source.index('def stage_failure_logs'):source.index('def git_has_commit')]
        ns = {'shutil': pool.shutil, 'Path': Path}
        exec(block, ns)
        return ns['stage_failure_logs'], ns['stage_capture_failure_logs']

    def test_smoke_failure_staging_copies_only_crash_reports_from_this_job(self):
        stage_failure_logs, _ = self.staging()
        instance = self.root / 'instance-abc'
        (instance / 'run/logs').mkdir(parents=True)
        (instance / 'run/crash-reports').mkdir(parents=True)
        (instance / 'stdout.log').write_text('server says [trace] drop\nkept\n', encoding='utf-8')
        (instance / 'run/logs/latest.log').write_text('latest [trace] drop\nkept too\n', encoding='utf-8')
        crash_dir = instance / 'run/crash-reports'
        old = crash_dir / 'crash-old.txt'
        old.write_text('old crash\n', encoding='utf-8')
        old_t = time.time() - 60
        os.utime(old, (old_t, old_t))
        fresh = crash_dir / 'crash-now-server.txt'
        fresh.write_text('new crash\n', encoding='utf-8')
        stage = self.root / 'stage'
        stage.mkdir()
        failed = []
        stage_failure_logs(instance / 'stdout.log', instance / 'run/logs/latest.log', crash_dir, stage, failed,
                           stdout_name='server_stdout_tail.notrace.log', since=time.time() - 5)
        self.assertEqual((stage / 'failed/server_stdout_tail.notrace.log').read_text(encoding='utf-8'), 'kept\n')
        self.assertEqual((stage / 'failed/latest_tail.notrace.log').read_text(encoding='utf-8'), 'kept too\n')
        self.assertEqual((stage / 'failed/crash-now-server.txt').read_text(encoding='utf-8'), 'new crash\n')
        self.assertFalse((stage / 'failed/crash-old.txt').exists())
        self.assertEqual(sorted(failed), ['failed/crash-now-server.txt', 'failed/latest_tail.notrace.log',
                                          'failed/server_stdout_tail.notrace.log'])

    def test_capture_staging_reuses_the_shared_staging_with_its_layout(self):
        _, stage_capture_failure_logs = self.staging()
        cap = self.root / 'capture-run'
        (cap / 'instance/logs').mkdir(parents=True)
        (cap / 'instance/crash-reports').mkdir(parents=True)
        (cap / 'stdout.log').write_text('client out\n', encoding='utf-8')
        (cap / 'instance/logs/latest.log').write_text('client log\n', encoding='utf-8')
        (cap / 'instance/crash-reports/crash-1-client.txt').write_text('boom\n', encoding='utf-8')
        stage = self.root / 'stage-cap'
        stage.mkdir()
        failed = []
        stage_capture_failure_logs(cap, stage, failed)
        self.assertEqual((stage / 'failed/client_stdout_tail.notrace.log').read_text(encoding='utf-8'), 'client out\n')
        self.assertEqual((stage / 'failed/latest_tail.notrace.log').read_text(encoding='utf-8'), 'client log\n')
        self.assertEqual((stage / 'failed/crash-1-client.txt').read_text(encoding='utf-8'), 'boom\n')
        self.assertEqual(sorted(failed), ['failed/client_stdout_tail.notrace.log', 'failed/crash-1-client.txt',
                                          'failed/latest_tail.notrace.log'])


if __name__ == '__main__':
    unittest.main()
