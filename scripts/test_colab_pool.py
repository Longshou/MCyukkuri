"""colab_pool.py queueing: waiting jobs claim ready VMs from state.json, a local CLI that cannot start is
retried with backoff and never read as a dead VM or a Colab refusal, a demo never starts behind a held capture
lock, and a timed-out demo keeps the scenes it already finished. Uses a fake CLI and an isolated pool dir."""
import base64
import contextlib
import io
import os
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
    return {'name': name, 'kind': 'l4', 'ready': True, 'created_at': now - 3000, 'idle_since': now - 400,
            'idle_limit_s': 720, 'last_verified_at': now - verified_ago}


def demo_job(job_id, session, finishing=False):
    pid = os.getpid()
    return {'job_id': job_id, 'kind': 'l4', 'job_kind': 'demo', 'weight': 2, 'session': session, 'pid': pid,
            'started': pool.server.process_started(pid), 'remote_pid': 1, 'label': job_id, 'since': time.time(),
            'finishing': finishing}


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


@NT_ONLY
class ClaimTests(PoolCase):
    def test_trusted_idle_vm_is_claimed_with_only_its_capture_lock_check(self):
        # a trusted record needs no listing or probe; a demo still checks the VM's capture lock, and a check the
        # local CLI cannot answer counts as free (it proves nothing about the VM)
        self.set_mode('local_fail')
        self.seed([ready_vm('mcy-tpool-l4-a')])
        sess = pool.acquire_job_slot('l4', 'demo', 'job-1', 'one')
        self.assertEqual(sess['name'], 'mcy-tpool-l4-a')
        self.assertTrue(self.calls())
        self.assertTrue(all(call.startswith('exec ') for call in self.calls()), self.calls())
        self.assertIn('job-1', self.state()['active_jobs'])
        self.assertEqual(self.state()['waiters'], {})

    def test_busy_capture_lock_keeps_a_demo_off_that_vm(self):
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
                pool.acquire_job_slot('l4', 'demo', 'job-1', 'one')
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
        # both VMs are full and the maximum is reached: the waiter polls state.json and nothing else
        self.seed([ready_vm('mcy-tpool-l4-a'), ready_vm('mcy-tpool-l4-b')],
                  jobs=[demo_job('job-a', 'mcy-tpool-l4-a'), demo_job('job-b', 'mcy-tpool-l4-b')])
        sleeps = []

        def stop_after_many(seconds):
            sleeps.append(seconds)
            if len(sleeps) >= 40:
                raise KeyboardInterrupt

        with patch.dict(os.environ, {'MCY_COLAB_MAX_VMS_L4': '2'}), patch.object(pool.time, 'sleep', stop_after_many):
            with self.assertRaises(KeyboardInterrupt):
                pool.acquire_job_slot('l4', 'demo', 'job-3', 'three')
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
        polls = {'n': 0}

        def fake_exec(session_name, code, timeout=60, env=None, stream=False):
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
                remote, local = Path(args[3]), Path(args[4])
                with tarfile.open(local, 'w:gz') as tar:
                    for rel, data in served[remote.name].items():
                        info = tarfile.TarInfo(rel)
                        info.size = len(data)
                        tar.addfile(info, io.BytesIO(data))
            return subprocess.CompletedProcess(args, 0, '', '')

        def fake_git(tree, *command):
            return '0' if command[:1] == ('rev-list',) else 'a' * 40

        released, killed = [], []
        real_sleep = time.sleep
        with patch.object(pool, 'git', fake_git), \
                patch.object(pool, 'choose_machine', lambda kind, machine: 'l4'), \
                patch.object(pool, 'acquire_job_slot', lambda *a, **k: {'name': 'mcy-tpool-l4-a', 'ready': True}), \
                patch.object(pool, 'get_usage', lambda env=None: {'balance': None, 'rate_per_hr': None, 'raw': ''}), \
                patch.object(pool, 'update_job', lambda *a, **k: None), \
                patch.object(pool, 'mark_verified', lambda *a, **k: None), \
                patch.object(pool, 'release_job_slot', lambda job_id, verified: released.append(verified)), \
                patch.object(pool, 'kill_remote_job', lambda *a, **k: killed.append(True)), \
                patch.object(pool, 'exec_snippet', fake_exec), \
                patch.object(pool, 'run_colab', fake_run_colab), \
                patch.object(pool.time, 'sleep', lambda s: real_sleep(0.01)):
            with self.assertRaises(TimeoutError):
                pool.run_pooled_job(self.root / 'source', 'demo', 'l4',
                                    {'mode': 'demo', 'tool_args': [], 'topics': [], 'size': [1280, 720]},
                                    self.root / 'stage', extract_to=extract, timeout=0.4, label='test')
        self.assertEqual((extract / 'previews/demo-one/index.html').read_bytes(), b'one')
        self.assertEqual((extract / 'previews/demo-two/demo-01.mp4').read_bytes(), b'v2')
        self.assertFalse((extract / 'previews/demo-three').exists())
        self.assertEqual(released, [False])  # the slot is released unverified so the next claim probes the VM
        self.assertTrue(killed)


@NT_ONLY
class AllocationTests(PoolCase):
    def wait(self, wid, since, **extra):
        return (wid, since, extra)

    def test_no_new_vm_while_a_ready_vm_has_room(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w1'))

    def test_no_new_vm_while_a_job_is_finishing(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-a', 'mcy-tpool-l4-a', finishing=True)],
                  waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w1'))

    def test_shortage_reserves_once_per_waiter_beyond_the_builds(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-a', 'mcy-tpool-l4-a')],
                  waiters=[self.wait('w1', 1), self.wait('w2', 2), self.wait('w3', 3)])
        first = pool.reserve_session('l4', 'demo', 'w1')
        self.assertTrue(first)
        self.assertTrue(self.state()['waiters']['w1']['allocating'])
        # w1 now builds a VM that will take w2, so w2 waits for it and w3 is the next real shortage
        self.assertIsNone(pool.reserve_session('l4', 'demo', 'w2'))
        self.assertTrue(pool.reserve_session('l4', 'demo', 'w3'))
        self.assertEqual(pool.waiter_rank(self.state(), 'l4', 'w2'), 0)

    def test_allocation_pause_blocks_reserving(self):
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-a', 'mcy-tpool-l4-a')], waiters=[self.wait('w1', 1)])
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

    def test_colab_refusal_pauses_allocation_and_queues_on_the_ready_vms(self):
        self.set_mode('refuse_new')
        self.seed([ready_vm('mcy-tpool-l4-a')], jobs=[demo_job('job-a', 'mcy-tpool-l4-a')], waiters=[self.wait('w1', 1)])
        self.assertIsNone(pool.create_vm_if_needed('l4', 'demo', 'w1'))
        block = self.state()['alloc']['l4']
        self.assertEqual(block['fails'], 0)
        self.assertGreater(block['until'] - time.time(), pool.ALLOC_FAIL_COOLDOWN_S - 5)
        self.assertEqual(len([c for c in self.calls() if c.startswith('new')]), pool.ALLOC_ATTEMPTS)


if __name__ == '__main__':
    unittest.main()
