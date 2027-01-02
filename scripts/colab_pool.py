#!/usr/bin/env python
"""Warm shared Google Colab VM pool for MCyukkuri smoke, capture, and demo runs.

Keeps up to a per-kind maximum of warm sessions (``highmem`` CPU, ``t4`` GPU, and ``l4`` GPU) across all
worktrees on this PC, coordinated by file locks under ``<main>/.local/colab-pool/``:

- A job claims a free slot on any warm VM of its kind from state.json alone (a VM verified within its
  idle limit needs no CLI probe); with none free and a real shortage it starts another VM
  (one-time setup: sparse clone, Gradle cold artifacts, Linux runtime assembly, and for GPUs:
  Xvfb + VirtualGL NVIDIA EGL + fonts) until the per-kind maximum, then queues FIFO. Allocation
  refusals fail fast with exponential backoff and a single summary line, and ``auto`` demo jobs fall
  back across ``l4 -> t4 -> highmem`` when an accelerator is refused.
- Parallel jobs on one VM run as detached processes in isolated git worktrees, capture/preview dirs,
  and per-slot Xvfb displays (``:99``, ``:100``, ...), capped per VM by measured CPU/RAM/VRAM budget
  (smoke 1 slot, capture/demo 2 slots; L4 allows 2 concurrent demos or 1 capture + 1 demo; captures
  still check ``capture.lock``).
- Machine choice: smoke defaults to ``highmem`` and never takes a GPU slot (an explicit ``--machine
  l4|t4`` still works); demos default to ``auto`` (``l4`` -> ``t4`` -> ``highmem``), captures default
  to ``l4``.
- Transport failures count as "Colab unavailable": a Colab CLI failure before the remote job has started
  (VM ensure or setup, uploads, launch) and a result download that still fails after its chunk retries
  raise ``ColabUnavailableError``, so callers can fall back to a local run. A remote job that ran and
  failed is never reported that way.
- A detached local watchdog stops each session once it has been idle for N minutes, even after
  all callers exit.
- ``MCY_COLAB_POOL_DIR`` points the whole pool at another state directory and switches session
  names to the ``mcy-tpool-`` prefix, so tests never see or disturb the live pool.

CLI:
  python scripts/colab_pool.py status
  python scripts/colab_pool.py stop [--all | highmem | t4 | l4]
  python scripts/colab_pool.py ensure {highmem,t4,l4}
"""
import argparse
import base64
from contextlib import contextmanager
import hashlib
import json
import os
import re
import secrets
import shutil
import signal
import ssl
import subprocess
import sys
import tarfile
import threading
import time
from pathlib import Path

if os.name == 'nt':
    import msvcrt
else:
    import fcntl

sys.dont_write_bytecode = True
import headless_server as server

REPO_URL = 'https://github.com/Longshou/MCyukkuri.git'
DEFAULT_CLI = r'D:\uv\colab-yk.cmd'
CLI_ENV = 'MCY_COLAB_CLI'
POOL_VERSION = 3  # 3: on-VM /content/pool + /content/repo layout (unchanged so warm VMs stay valid)
RUNNER_VERSION = 5  # 5: generic `run` jobs, per-worktree sparse/full checkout, origin/* bundle bases
STATE_VERSION = 2

MACHINES = {
    'highmem': ['--high-mem'],
    't4': ['--gpu', 'T4', '--high-mem'],
    'l4': ['--gpu', 'L4'],
}
DEMO_FALLBACK_ORDER = ('l4', 't4')
# Capacity in slot units per VM: smoke uses 1 slot, capture/demo uses 2 slots.
# Measured: highmem = 8 vCPU / 51 GB; t4 highmem = ~51 GB + 15 GB T4; l4 = 12 vCPU / 53 GB + 23 GB L4.
DEFAULT_CAPS = {
    'highmem': 3,
    't4': 3,
    'l4': 4,
}
JOB_WEIGHTS = {
    'smoke': 1,
    'matrix': 1,
    'run': 2,
    'capture': 2,
    'demo': 2,
}
# Warm VMs kept alive per machine kind; a job with no free slot starts one until this maximum.
# The account allows 5 concurrent Colab sessions (measured 2026-12-06), so the kinds together can ask for more than
# fit: a refused start backs off, and `auto` demos fall back l4 -> t4 -> highmem. Colab Pro+ typically caps concurrent
# L4s at 2. Smoke is CPU-only, so highmem gets 4 when ~8 packages smoke in parallel (12-20: one queue waited hours at 2).
DEFAULT_MAX_VMS = {
    'highmem': 4,
    't4': 2,
    'l4': 3,
}
# Concurrent `capture` jobs (capture_museum.py takes capture.lock -> 1 per VM).
DEFAULT_CAPTURE_CAP = {
    'highmem': 1,
    't4': 1,
    'l4': 1,
}
# Concurrent `demo` jobs (demo_record.py --no-capture-lock uses isolated Xvfb displays & job dirs;
# L4 has 12 vCPU / 53 GB RAM / 23 GB VRAM, comfortably running 2 demo clients in parallel).
DEFAULT_DEMO_CAP = {
    'highmem': 1,
    't4': 1,
    'l4': 2,
}
# Idle auto-stop window (minutes). highmem bills about 0.26 CU/h, so an idle hour costs about 0.26 CU, while a
# cold start costs a waiting agent about 6.5 min (median wall 616 s cold against 226 s warm); a long window pays.
# GPUs bill about 2.7 CU/h, so they stay near the cold-setup CU break-even (~7 min L4).
DEFAULT_IDLE_MINUTES = {
    'highmem': 60.0,
    't4': 12.0,
    'l4': 12.0,
}

POOL_DIR_ENV = 'MCY_COLAB_POOL_DIR'
DEFAULT_POOL_DIR = server.COMMON / '.local/colab-pool'


def configure_pool_dir(raw):
    """Point the pool at ``raw`` (None = the main checkout); an overridden directory also isolates session names."""
    global POOL_DIR, SESSION_PREFIX, STATE_PATH, POOL_LOCK_PATH, WATCHDOG_LOCK_PATH, WATCHDOG_LOG_PATH, SESSION_NAME_RE
    POOL_DIR = Path(raw) if raw else DEFAULT_POOL_DIR
    isolated = POOL_DIR.resolve() != DEFAULT_POOL_DIR.resolve()
    SESSION_PREFIX = 'mcy-tpool' if isolated else 'mcy-pool'
    STATE_PATH = POOL_DIR / 'state.json'
    POOL_LOCK_PATH = POOL_DIR / 'pool.lock'
    WATCHDOG_LOCK_PATH = POOL_DIR / 'watchdog.lock'
    WATCHDOG_LOG_PATH = POOL_DIR / 'watchdog.log'
    SESSION_NAME_RE = re.compile(rf'\b{SESSION_PREFIX}-(highmem|l4|t4)-\d{{4}}-\d{{6}}-[0-9a-f]{{4}}\b')


configure_pool_dir(os.environ.get(POOL_DIR_ENV))

ALLOC_ATTEMPTS = 3
ALLOC_BACKOFF_S = (10, 20)
ALLOC_FAIL_COOLDOWN_S = 120.0  # pause after an ambiguous allocation failure
# Exponential backoff on explicit Colab capacity/session-limit refusals (precondition failed).
ALLOC_REFUSAL_BACKOFF_S = (120.0, 300.0, 600.0, 1200.0, 1800.0)
JSON_SENTINEL = 'MCY_POOL_JSON:'
CONNECTION_LOST_RC = 75  # streamed exec lost its websocket to the VM (the remote cell may keep running)
# `colab exec --timeout` counts seconds without output: a VM recording Minecraft at 5 ticks/s can take tens of
# seconds to service a cell, so 20 s produced hundreds of rc=124 hiccups on 12-10. A hiccup is not job time.
POLL_TIMEOUT_S = 60.0
POLL_SLEEP_IDLE_S = 10.0
POLL_SLEEP_ACTIVE_S = 3.0
POLL_MAX_FAILURES = 8
POLL_FAIL_BACKOFF_S = (5, 10, 20, 30, 30, 60, 60, 60)
RESCUE_DOWNLOAD_ATTEMPTS = 3
# `colab download` runs one stream through the local proxy (measured on 12-12: under 0.77 MB/s), so a fixed 300 s
# timeout always lost a 230 MB capture archive. Download in resumable chunks instead: a stalled or slow chunk costs
# one retry, and each attempt's timeout is sized from the throughput this job has actually measured.
DOWNLOAD_CHUNK_BYTES = 8 * 1024 * 1024
DOWNLOAD_START_BPS = 512 * 1024  # conservative first-chunk estimate until one chunk has been measured
DOWNLOAD_MIN_TIMEOUT_S = 180.0
DOWNLOAD_SLOWDOWN = 4.0  # a chunk may take this many times the measured average before the attempt counts as stuck
DOWNLOAD_ATTEMPTS = 3
DOWNLOAD_RETRY_BACKOFF_S = (5, 15)
# `colab upload` sends one HTTP PUT with a ~30 s socket write timeout; measured proxy upload throughput can dip
# to ~65-125 KB/s, so motion/model branches (15-20 MB git bundles) time out on larger chunks. Split into 768 KB
# parts with per-part retries and verify SHA-256 on reassembly.
UPLOAD_CHUNK_BYTES = 768 * 1024
UPLOAD_ATTEMPTS = 3
UPLOAD_RETRY_BACKOFF_S = (3, 10)
# `colab download` transfers through the file API without running a cell, and Colab culled a session 23 min after
# the last cell execution while its transfer was still going (12-12). A trivial exec during a long transfer keeps
# the runtime active; its result does not matter to the transfer.
DOWNLOAD_HEARTBEAT_S = 240.0
# A demo job fails when nothing under its captures has changed this long (a hung client); its timeout is only the outer cap.
DEMO_STALL_S = 600.0
HICCUP_CREDIT_S = 1800.0  # most time failed polls may add back to one job's deadline; beyond it they count as job time
# A demo must reach its first capture (Recording started) within this; its own clock starts there.
RECORDING_WAIT_S = 1800.0
SETUP_ATTEMPTS = 3
# A CLI process that dies at start (NT status such as 0xC0000142) never reached Colab: retry it with this backoff.
LOCAL_LAUNCH_ATTEMPTS = 4
LOCAL_LAUNCH_BACKOFF_S = (2, 5, 10)
# Every local caller shares these intervals through state.json, so N waiters cost one list/probe per interval.
CLI_REFRESH_S = 60.0
# After an allocation whose CLI never started: wait this long (by consecutive failure count) before the next try.
LOCAL_ALLOC_BACKOFF_S = (30, 60, 120, 240, 300)
LOCAL_ALLOC_GIVE_UP = 6  # consecutive local failures with no ready VM to wait for end the wait with an error

_UPDATE_NOTICE_PATTERNS = (
    'a new version of colab',
    "run 'colab update'",
    'enable_update_check',
)
_REFUSAL_MARKERS = (
    'allocation refused',
    'precondition failed',
    'too many active sessions',
    'cannot connect to gpu backend',
)
_LOCAL_LOCKS = {}
_LOCAL_LOCKS_GUARD = threading.Lock()


class ColabUnavailableError(RuntimeError):
    """Raised when Colab CLI is missing or VM allocation fails after retries (eligible for local fallback)."""


class AllocationRefusedError(ColabUnavailableError):
    """Colab explicitly refused a new session due to active-session or accelerator capacity limits."""


class AllocationNotCreated(AllocationRefusedError):
    """Refusal confirmed before any session was created, so no ``colab stop`` cleanup is needed."""


class LocalCliError(ColabUnavailableError):
    """The local Colab CLI process could not start (OS-level failure); Colab itself was never reached."""


class AllocationNotStarted(LocalCliError):
    """``colab new`` never started, so no VM exists for the reserved name."""


def transport_error(exc, what):
    """Return the ``ColabUnavailableError`` for a broken Colab transport, or None for any other exception.

    A non-zero CLI exit, a CLI timeout and an SSL or connection error all mean Colab could not be reached; a
    bug in our own code is none of them and must keep its own type.
    """
    if isinstance(exc, ColabUnavailableError):
        return exc
    if isinstance(exc, subprocess.CalledProcessError):
        tail = _short_error_line((exc.stderr or '') + '\n' + (exc.output or ''), f'exit {exc.returncode}')
        return ColabUnavailableError(f'Colab CLI failed while {what} (rc={exc.returncode}): {tail}')
    if isinstance(exc, subprocess.TimeoutExpired):
        return ColabUnavailableError(f'Colab CLI timed out after {exc.timeout}s while {what}')
    if isinstance(exc, (ssl.SSLError, ConnectionError)):
        return ColabUnavailableError(f'Colab connection failed while {what}: {exc!r}')
    return None


@contextmanager
def _transport_phase(what):
    """Raise ``ColabUnavailableError`` for a transport failure (see ``transport_error``) inside this block."""
    try:
        yield
    except Exception as exc:
        converted = transport_error(exc, what)
        if converted is None or converted is exc:
            raise
        raise converted from exc


def is_local_launch_failure(rc):
    """True for a Windows NT status exit code (0xC0000142 and the like): the process died before it ran."""
    return os.name == 'nt' and rc is not None and (rc & 0xFFFFFFFF) >= 0xC0000000


def is_allocation_refusal(text):
    """True when Colab returned an explicit capacity or session-limit refusal (retrying immediately is futile)."""
    low = (text or '').lower()
    return any(marker in low for marker in _REFUSAL_MARKERS)


def is_colab_update_line(line):
    low = line.lower()
    return any(pat in low for pat in _UPDATE_NOTICE_PATTERNS)


def strip_colab_update_notice(text):
    """Remove the repetitive 3-line Colab CLI update notice banner from captured output."""
    if not text:
        return ''
    out = []
    skip_blank = False
    for line in text.splitlines(keepends=True):
        if is_colab_update_line(line):
            skip_blank = True
            continue
        if skip_blank and not line.strip():
            skip_blank = False
            continue
        skip_blank = False
        out.append(line)
    return ''.join(out)


@contextmanager
def _ignore_sigint():
    """Ignore SIGINT during critical cleanup only on the main thread (worker threads cannot call signal.signal)."""
    if threading.current_thread() is not threading.main_thread():
        yield
        return
    prev = signal.signal(signal.SIGINT, signal.SIG_IGN)
    try:
        yield
    finally:
        signal.signal(signal.SIGINT, prev)


# ---------------------------------------------------------------------------
# Remote VM scripts (uploaded once per VM under /content/pool/)
# ---------------------------------------------------------------------------

REMOTE_COMMON_LIB = r'''
import fcntl
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import time
from contextlib import contextmanager
from pathlib import Path

POOL_ROOT = Path('/content/pool')
REPO = Path('/content/repo')
JOBS_ROOT = Path('/content/jobs')
READY_FILE = POOL_ROOT / 'ready.json'
GIT_LOCK = POOL_ROOT / 'git.lock'
GL_LOCK = POOL_ROOT / 'gl.lock'
SETUP_LOCK = POOL_ROOT / 'setup.lock'
GL_INFO_FILE = POOL_ROOT / 'gl_info.json'
VGL_DEB_URL = 'https://github.com/VirtualGL/virtualgl/releases/download/3.1.1/virtualgl_3.1.1_amd64.deb'
VGLRUN = '/opt/VirtualGL/bin/vglrun'
SPARSE_DIRS = ('src', 'gradle', 'scripts', 'preview/review')
# The library files a film or a capture reads besides those directories: the set `pkg.py start --code` gives a code worktree.
FILM_LIBRARY = tuple('standards/yukkuri-library/' + part for part in (
    'presentation', 'expressions', 'motions', 'provenance', 'interactions/toilet-contact/recipe.json', 'components/common/face.json',
    'body-standard/recipe.json', 'emotes/emotes.py', 'subspecies/predator/assembled/remilia/animation-rig.json'))
DRIFT_PATHS = (
    'scripts',
    'src/main/resources/assets/mcyukkuri/yukkuri_presentation/care_collision.json',
    'src/main/resources/data/minecraft/worldgen/structure',
)


@contextmanager
def vm_lock(path):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open('a+b') as fh:
        fcntl.flock(fh.fileno(), fcntl.LOCK_EX)
        try:
            yield
        finally:
            fcntl.flock(fh.fileno(), fcntl.LOCK_UN)


def run(cmd, cwd=None, check=True, env=None):
    print(f'[colab-pool] $ {" ".join(map(str, cmd))}', flush=True)
    proc = subprocess.Popen(cmd, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    for line in proc.stdout:
        sys.stdout.write(line)
        sys.stdout.flush()
    rc = proc.wait()
    if check and rc != 0:
        raise subprocess.CalledProcessError(rc, cmd)
    return rc


def link_or_copy(src, dst):
    dst.parent.mkdir(parents=True, exist_ok=True)
    if dst.exists() or dst.is_symlink():
        dst.unlink()
    try:
        os.link(src, dst)
    except OSError:
        shutil.copy2(src, dst)


def link_tree(src, dst):
    if not src.is_dir():
        return
    for root, _, files in os.walk(src):
        rel = Path(root).relative_to(src)
        target_dir = dst / rel
        target_dir.mkdir(parents=True, exist_ok=True)
        for name in files:
            link_or_copy(Path(root) / name, target_dir / name)


def strip_quotes(text):
    text = text.strip()
    if len(text) >= 2 and text[0] == text[-1] and text[0] in ('"', "'"):
        return text[1:-1]
    return text


def hw_info():
    info = {'cpus': os.cpu_count()}
    mem = Path('/proc/meminfo')
    if mem.is_file():
        for line in mem.read_text(encoding='utf-8').splitlines():
            if line.startswith('MemTotal:'):
                info['mem_gb'] = round(int(line.split()[1]) / (1024 * 1024), 1)
                break
    info['disk_free_gb'] = round(shutil.disk_usage('/content').free / (1024 ** 3), 1)
    if shutil.which('nvidia-smi'):
        gpu = subprocess.run(['nvidia-smi', '--query-gpu=name,memory.total', '--format=csv,noheader'],
                             capture_output=True, text=True)
        if gpu.returncode == 0 and gpu.stdout.strip():
            info['gpu'] = gpu.stdout.strip()
    java_v = subprocess.run(['java', '-version'], capture_output=True, text=True)
    info['java_version'] = (java_v.stderr or java_v.stdout).splitlines()[0] if (java_v.stderr or java_v.stdout) else ''
    return info


def ensure_py_pkg(module_name, pkg_name=None):
    if importlib.util.find_spec(module_name) is None:
        pkg = pkg_name or module_name
        if shutil.which('uv'):
            run(['uv', 'pip', 'install', '--system', '--quiet', pkg])
        else:
            run([sys.executable, '-m', 'pip', 'install', '-q', pkg])


def prefetch_main_drift_blobs(repo_str):
    """Fetch origin/main blobs needed by smoke_museum's warn_smoke_drift in one batch."""
    diff = subprocess.run(
        ['git', '-C', repo_str, 'ls-tree', '-r', 'origin/main', '--', *DRIFT_PATHS],
        capture_output=True, text=True,
    )
    if diff.returncode != 0:
        return
    oids = []
    for line in diff.stdout.splitlines():
        parts = line.split()
        if len(parts) >= 3 and parts[1] == 'blob':
            oids.append(parts[2])
    # Filter to blobs not already in the local object store.
    if not oids:
        return
    chk = subprocess.run(
        ['git', '-C', repo_str, 'cat-file', '--batch-check=%(objectname) %(objecttype)'],
        input='\n'.join(oids) + '\n', capture_output=True, text=True,
    )
    missing = [line.split()[0] for line in chk.stdout.splitlines() if line.endswith(' missing')]
    if missing:
        print(f'[colab-pool] Prefetching {len(missing)} origin/main drift blob(s)', flush=True)
        for i in range(0, len(missing), 200):
            subprocess.run(
                ['git', '-C', repo_str, 'fetch', '--no-tags', '--no-write-fetch-head', 'origin', *missing[i:i + 200]],
                check=False, capture_output=True,
            )


def assemble_linux_runtime(repo, commit, mode='server'):
    moddev = repo / 'build/moddev'
    runtime = repo / '.local/setup/runtime-colab'
    if runtime.exists():
        shutil.rmtree(runtime)
    runtime.mkdir(parents=True)

    prefix = 'client' if mode == 'client' else 'server'
    shutil.copy2(moddev / f'{prefix}Log4j2.xml', runtime / 'clientLog4j2.xml')
    shutil.copy2(moddev / f'{prefix}LegacyClasspath.txt', runtime / 'clientLegacyClasspath.txt')

    vm_text = (moddev / f'{prefix}RunVmArgs.txt').read_text(encoding='utf-8')
    vm_text = vm_text.replace(str(moddev / f'{prefix}Log4j2.xml'), str(runtime / 'clientLog4j2.xml'))
    vm_text = vm_text.replace(str(moddev / f'{prefix}LegacyClasspath.txt'), str(runtime / 'clientLegacyClasspath.txt'))
    vm_lines = [strip_quotes(line) if os.pathsep in line else line for line in vm_text.splitlines()]
    (runtime / 'clientRunVmArgs.txt').write_text('\n'.join(vm_lines) + '\n', encoding='utf-8')

    prog_lines = (moddev / f'{prefix}RunProgramArgs.txt').read_text(encoding='utf-8').splitlines()
    if mode == 'server':
        prog_lines = [line for line in prog_lines if line.strip() != '--nogui']
    (runtime / 'clientRunProgramArgs.txt').write_text('\n'.join(prog_lines) + '\n', encoding='utf-8')

    mod = runtime / 'mod'
    mod.mkdir(parents=True)
    link_tree(repo / 'build/resources/main', mod)
    link_tree(repo / 'build/classes/java/main', mod)

    classes_dir = (repo / 'build/classes/java/main').resolve()
    resources_dir = (repo / 'build/resources/main').resolve()
    cp_lines = [line.strip() for line in (moddev / f'{prefix}RunClasspath.txt').read_text(encoding='utf-8').splitlines()
                if line.strip() and not line.startswith('#')]
    if len(cp_lines) < 2 or cp_lines[0] != '-classpath':
        raise RuntimeError(f'Unexpected {prefix}RunClasspath.txt format: {cp_lines[:2]}')
    raw_entries = strip_quotes(cp_lines[1]).split(os.pathsep)
    mapped = []
    seen_mod = False
    for entry in raw_entries:
        resolved = Path(entry).resolve()
        if resolved in (classes_dir, resources_dir):
            if not seen_mod:
                mapped.append(str(mod))
                seen_mod = True
        else:
            mapped.append(entry)
    if not seen_mod:
        mapped.insert(0, str(mod))
    (runtime / 'clientRunClasspath.txt').write_text('-classpath\n' + os.pathsep.join(mapped) + '\n', encoding='utf-8')
    (runtime / 'mcyukkuri-runtime.json').write_text(json.dumps({'commit': commit}, indent=2) + '\n', encoding='utf-8')

    # Always link gson/joml jars into .local/gradle-home/pose-deps for pose_check.py if present.
    gradle_home = Path.home() / '.gradle'
    deps_dir = repo / '.local/gradle-home/pose-deps'
    deps_dir.mkdir(parents=True, exist_ok=True)
    for jar_name in ('gson-2.10.1.jar', 'joml-1.10.5.jar'):
        matches = sorted(gradle_home.rglob(jar_name)) if gradle_home.is_dir() else []
        if matches:
            link_or_copy(matches[0], deps_dir / jar_name)

    java_path = Path(shutil.which('java')).resolve()
    cfg_path = repo / '.local/experimental-map/museum-runtime.json'
    cfg_path.parent.mkdir(parents=True, exist_ok=True)
    cfg_path.write_text(json.dumps({
        'commit': commit,
        'mode': mode,
        'runtime': runtime.relative_to(repo).as_posix(),
        'java': str(java_path),
    }, indent=2) + '\n', encoding='utf-8')
    return runtime, java_path


def parse_glxinfo(text):
    out = {}
    for key, prefix in (
        ('vendor', 'OpenGL vendor string:'),
        ('renderer', 'OpenGL renderer string:'),
        ('version', 'OpenGL version string:'),
        ('core_version', 'OpenGL core profile version string:'),
        ('direct_rendering', 'direct rendering:'),
    ):
        for line in text.splitlines():
            s = line.strip()
            if s.startswith(prefix):
                out[key] = s.removeprefix(prefix).strip()
                break
    return out


def pid_alive(pid):
    try:
        os.kill(int(pid), 0)
        stat = Path(f'/proc/{int(pid)}/stat').read_text(encoding='utf-8')
        _, _, rest = stat.rpartition(')')
        return bool(rest) and rest.split()[0] != 'Z'
    except OSError:
        return False


def ensure_xvfb(index, min_size=(1920, 1080)):
    """Ensure a persistent detached Xvfb display :{99+index} is running with at least min_size."""
    display = f':{99 + index}'
    pid_file = POOL_ROOT / f'xvfb-{index}.pid'
    w = max(1920, int(min_size[0]))
    h = max(1080, int(min_size[1]))
    if pid_file.is_file():
        try:
            meta = json.loads(pid_file.read_text(encoding='utf-8'))
            if pid_alive(meta['pid']) and meta.get('w', 0) >= w and meta.get('h', 0) >= h:
                return display
            if pid_alive(meta['pid']):
                os.kill(meta['pid'], 15)
                time.sleep(0.5)
        except Exception:
            pass
    Path(f'/tmp/.X{99 + index}-lock').unlink(missing_ok=True)
    proc = subprocess.Popen(
        ['Xvfb', display, '-screen', '0', f'{w}x{h}x24', '-nolisten', 'tcp', '+extension', 'GLX', '+render', '-noreset'],
        stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        start_new_session=True,
    )
    time.sleep(1.0)
    if proc.poll() is not None:
        raise RuntimeError(f'Xvfb failed to start (exit {proc.returncode})')
    pid_file.write_text(json.dumps({'pid': proc.pid, 'w': w, 'h': h, 'display': display}), encoding='utf-8')
    return display


def ensure_node(min_major=18):
    """Ensure node >= min_major is available; returns bin directory to prepend to PATH (or None)."""
    node = shutil.which('node')
    if node:
        ver = subprocess.run([node, '-v'], capture_output=True, text=True)
        m = re.match(r'v?(\d+)', (ver.stdout or '').strip())
        if ver.returncode == 0 and m and int(m.group(1)) >= min_major:
            return None
    local_bin = POOL_ROOT / 'node/bin'
    local_node = local_bin / 'node'
    if local_node.is_file():
        return str(local_bin)
    with vm_lock(POOL_ROOT / 'deps.lock'):
        if local_node.is_file():
            return str(local_bin)
        ver_str = 'v22.14.0'
        url = f'https://nodejs.org/dist/{ver_str}/node-{ver_str}-linux-x64.tar.xz'
        tmp_tar = Path('/tmp/mcy-node.tar.xz')
        run(['curl', '-fsSL', '-o', str(tmp_tar), url])
        node_dir = POOL_ROOT / 'node'
        if node_dir.exists():
            shutil.rmtree(node_dir)
        node_dir.mkdir(parents=True, exist_ok=True)
        run(['tar', '-xJf', str(tmp_tar), '--strip-components=1', '-C', str(node_dir)])
        tmp_tar.unlink(missing_ok=True)
    return str(local_bin)


def ensure_junit():
    """Ensure junit-platform-console-standalone-1.10.3.jar exists with verified SHA-256."""
    import hashlib
    expected = '1455afad75d4eb4f44b493febc4a1bc32bc5f02eb25679361abd55e0f6421050'
    jar = REPO / '.local/tools/junit/junit-platform-console-standalone-1.10.3.jar'
    if jar.is_file() and hashlib.sha256(jar.read_bytes()).hexdigest() == expected:
        return jar
    with vm_lock(POOL_ROOT / 'deps.lock'):
        if jar.is_file() and hashlib.sha256(jar.read_bytes()).hexdigest() == expected:
            return jar
        jar.parent.mkdir(parents=True, exist_ok=True)
        tmp = jar.with_suffix('.jar.tmp')
        url = ('https://repo1.maven.org/maven2/org/junit/platform/'
               'junit-platform-console-standalone/1.10.3/junit-platform-console-standalone-1.10.3.jar')
        run(['curl', '-fsSL', '-o', str(tmp), url])
        got = hashlib.sha256(tmp.read_bytes()).hexdigest()
        if got != expected:
            tmp.unlink(missing_ok=True)
            raise RuntimeError(f'JUnit jar SHA-256 mismatch: got {got}, expected {expected}')
        os.replace(tmp, jar)
    return jar


def ensure_ffmpeg_link():
    """Ensure ffmpeg is installed and symlinked where scripts/preview.py expects it."""
    if shutil.which('ffmpeg') is None:
        apt_env = dict(os.environ, DEBIAN_FRONTEND='noninteractive')
        for attempt in (1, 2):
            try:
                run(['apt-get', 'update', '-qq'], env=apt_env)
                break
            except subprocess.CalledProcessError:
                if attempt == 2:
                    raise
                time.sleep(5)
        run(['apt-get', 'install', '-y', '-qq', '--no-install-recommends', 'ffmpeg'], env=apt_env)
    ffmpeg_bin = shutil.which('ffmpeg')
    if ffmpeg_bin:
        dst_ffmpeg = REPO / '.local/tools/video-decode/imageio_ffmpeg/binaries/ffmpeg'
        dst_ffmpeg.parent.mkdir(parents=True, exist_ok=True)
        if dst_ffmpeg.exists() or dst_ffmpeg.is_symlink():
            dst_ffmpeg.unlink()
        dst_ffmpeg.symlink_to(Path(ffmpeg_bin).resolve())


def _find_linux_chrome():
    for cand in ('/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser'):
        p = Path(cand)
        if p.is_file() and os.access(p, os.X_OK):
            # Skip Ubuntu snap stub wrappers that fail inside containers.
            if p.stat().st_size < 4096:
                try:
                    if 'snap' in p.read_text(encoding='utf-8', errors='ignore').lower():
                        continue
                except OSError:
                    pass
            return str(p)
    return None


def ensure_player_render():
    """One-time setup for scripts/player_video.mjs: Node, puppeteer-core, Chrome, ffmpeg, CJK fonts, GL probe."""
    info_file = POOL_ROOT / 'player_chrome.json'
    node_bin = ensure_node()
    ensure_gl_deps(need_fonts=True)
    ensure_ffmpeg_link()
    base_env = dict(os.environ)
    if node_bin:
        base_env['PATH'] = f'{node_bin}:{base_env.get("PATH", "")}'
    tools_dir = REPO / '.local/tools/player-render'
    with vm_lock(POOL_ROOT / 'deps.lock'):
        if not (tools_dir / 'node_modules/puppeteer-core/package.json').is_file():
            tools_dir.mkdir(parents=True, exist_ok=True)
            pkg_json = tools_dir / 'package.json'
            if not pkg_json.is_file():
                pkg_json.write_text('{"private":true,"type":"module","dependencies":{"puppeteer-core":"^26.2.0"}}\n', encoding='utf-8')
            run(['npm', 'install', '--no-audit', '--no-fund', '--loglevel=error'], cwd=tools_dir, env=base_env)
        chrome = _find_linux_chrome()
        if not chrome:
            deb = Path('/tmp/google-chrome-stable.deb')
            apt_env = dict(os.environ, DEBIAN_FRONTEND='noninteractive')
            run(['curl', '-fsSL', '-o', str(deb), 'https://dl.google.com/linux/direct/google-chrome-stable_current_amd64.deb'])
            for attempt in (1, 2):
                try:
                    run(['apt-get', 'update', '-qq'], env=apt_env)
                    break
                except subprocess.CalledProcessError:
                    if attempt == 2:
                        raise
                    time.sleep(5)
            run(['apt-get', 'install', '-y', '-qq', '--no-install-recommends', str(deb)], env=apt_env)
            deb.unlink(missing_ok=True)
            chrome = _find_linux_chrome()
            if not chrome:
                raise RuntimeError('Google Chrome installation finished but binary was not found')
        cached = None
        if info_file.is_file():
            try:
                cached = json.loads(info_file.read_text(encoding='utf-8'))
            except Exception:
                cached = None
        if cached and cached.get('chrome') == chrome and cached.get('chrome_args'):
            cached['node_bin'] = node_bin
            return cached
        candidates = []
        if Path('/usr/lib64-nvidia/libEGL_nvidia.so.0').is_file():
            candidates.append(('nvidia-egl', [
                '--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu-sandbox',
                '--use-gl=angle', '--use-angle=egl', '--enable-gpu', '--ignore-gpu-blocklist',
            ]))
        candidates.append(('swiftshader', [
            '--no-sandbox', '--disable-dev-shm-usage',
            '--use-gl=angle', '--use-angle=swiftshader-webgl', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
        ]))
        probe_js = (
            "const {createRequire}=require('node:module');"
            "const pup=createRequire(process.argv[1])('puppeteer-core');"
            "(async()=>{"
            "const b=await pup.launch({executablePath:process.argv[2],headless:true,args:JSON.parse(process.argv[3])});"
            "try{const p=await b.newPage();"
            "const info=await p.evaluate(()=>{const c=document.createElement('canvas');const gl=c.getContext('webgl2')||c.getContext('webgl');"
            "if(!gl)return{ok:false,err:'no webgl'};"
            "const ext=gl.getExtension('WEBGL_debug_renderer_info');"
            "return{ok:true,renderer:ext?gl.getParameter(ext.UNMASKED_RENDERER_WEBGL):gl.getParameter(gl.RENDERER),vendor:gl.getParameter(gl.VENDOR)};});"
            "console.log(JSON.stringify(info));"
            "if(!info.ok)process.exit(1);"
            "}finally{await b.close();}"
            "})().catch(e=>{console.error(e);process.exit(1);});"
        )
        chosen = None
        for label, flags in candidates:
            env = dict(base_env)
            if label == 'nvidia-egl':
                env['__EGL_VENDOR_LIBRARY_FILENAMES'] = '/tmp/10_nvidia.json'
                env['LD_LIBRARY_PATH'] = f'/usr/lib64-nvidia:{env.get("LD_LIBRARY_PATH", "")}'.rstrip(':')
            res = subprocess.run(['node', '-e', probe_js, str(tools_dir / 'package.json'), chrome, json.dumps(flags)],
                                 env=env, capture_output=True, text=True, timeout=60)
            print(f'[colab-pool] Chrome WebGL probe ({label}, rc={res.returncode}): {(res.stdout or res.stderr).strip()[:300]}', flush=True)
            if res.returncode == 0:
                chosen = {'chrome': chrome, 'backend': label, 'chrome_args': ' '.join(flags),
                          'probe': (res.stdout or '').strip()}
                break
        if chosen is None:
            raise RuntimeError('No working headless Chrome WebGL backend found on this VM')
        info_file.write_text(json.dumps(chosen, indent=2) + '\n', encoding='utf-8')
        chosen['node_bin'] = node_bin
        return chosen


def ensure_gl_deps(need_fonts=True):
    """One-time (idempotent) X11 + VirtualGL NVIDIA EGL + ffmpeg + CJK font setup on the VM."""
    with vm_lock(GL_LOCK):
        t0 = time.monotonic()
        ensure_py_pkg('nbtlib')
        ensure_py_pkg('PIL', 'Pillow')
        has_nvidia_egl = Path('/usr/lib64-nvidia/libEGL_nvidia.so.0').is_file()

        already = None
        if GL_INFO_FILE.is_file():
            try:
                already = json.loads(GL_INFO_FILE.read_text(encoding='utf-8'))
            except Exception:
                already = None

        need_install = already is None or (need_fonts and not already.get('has_fonts'))
        if need_install:
            apt_pkgs = [
                'xvfb', 'mesa-utils',
                'libxrandr2', 'libxinerama1', 'libxcursor1', 'libxi6', 'libxxf86vm1', 'libopenal1',
            ]
            if has_nvidia_egl:
                apt_pkgs += ['libxtst6', 'libglu1-mesa']
            if need_fonts:
                apt_pkgs.append('fonts-noto-cjk')
            if shutil.which('ffmpeg') is None:
                apt_pkgs.append('ffmpeg')
            apt_env = dict(os.environ, DEBIAN_FRONTEND='noninteractive')
            for attempt in (1, 2):
                try:
                    run(['apt-get', 'update', '-qq'], env=apt_env)
                    break
                except subprocess.CalledProcessError:
                    # exit 100 on a mirror hiccup says nothing about the VM; retry once before giving up.
                    if attempt == 2:
                        raise
                    print('[colab-pool] apt-get update failed; retrying in 5s (mirror hiccup)', flush=True)
                    time.sleep(5)
            run(['apt-get', 'install', '-y', '-qq', '--no-install-recommends', *apt_pkgs], env=apt_env)

        gl_info = dict(already or {})
        gl_info['has_nvidia_egl'] = has_nvidia_egl
        if has_nvidia_egl:
            Path('/tmp/10_nvidia.json').write_text(
                '{"file_format_version":"1.0.0","ICD":{"library_path":"libEGL_nvidia.so.0"}}\n', encoding='utf-8')
            if not Path(VGLRUN).is_file():
                run(['curl', '-fsSL', '-o', '/tmp/virtualgl.deb', VGL_DEB_URL])
                run(['dpkg', '-i', '/tmp/virtualgl.deb'])
        elif shutil.which('nvidia-smi'):
            raise RuntimeError('NVIDIA GPU present but /usr/lib64-nvidia/libEGL_nvidia.so.0 missing; refusing llvmpipe fallback')

        ffmpeg_bin = shutil.which('ffmpeg')
        if ffmpeg_bin:
            dst_ffmpeg = REPO / '.local/tools/video-decode/imageio_ffmpeg/binaries/ffmpeg'
            dst_ffmpeg.parent.mkdir(parents=True, exist_ok=True)
            if dst_ffmpeg.exists() or dst_ffmpeg.is_symlink():
                dst_ffmpeg.unlink()
            dst_ffmpeg.symlink_to(Path(ffmpeg_bin).resolve())
        if need_fonts:
            cjk_font = Path('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc')
            if not cjk_font.is_file():
                candidates = sorted(Path('/usr/share/fonts').rglob('*Noto*CJK*.ttc')) + sorted(Path('/usr/share/fonts').rglob('*Noto*CJK*.otf'))
                if candidates:
                    cjk_font.parent.mkdir(parents=True, exist_ok=True)
                    cjk_font.symlink_to(candidates[0])
            gl_info['has_fonts'] = True

        GL_INFO_FILE.write_text(json.dumps(gl_info, indent=2) + '\n', encoding='utf-8')
        return gl_info, round(time.monotonic() - t0, 2)


def render_env(display, gl_info):
    """Environment for one hidden Minecraft client on ``display`` (VirtualGL EGL when the VM has the NVIDIA driver)."""
    env = dict(os.environ)
    env['DISPLAY'] = display
    env['PYTHONUNBUFFERED'] = '1'
    env['PYTHONUTF8'] = '1'
    javac_bin = shutil.which('javac')
    if javac_bin:
        env['JAVA_HOME'] = str(Path(javac_bin).resolve().parent.parent)
    existing_jdk_opts = env.get('JDK_JAVA_OPTIONS', '').strip()
    if '-Xlog:os+container=off' not in existing_jdk_opts:
        env['JDK_JAVA_OPTIONS'] = f'{existing_jdk_opts} -Xlog:os+container=off'.strip()
    if gl_info.get('has_nvidia_egl'):
        env['__EGL_VENDOR_LIBRARY_FILENAMES'] = '/tmp/10_nvidia.json'
        existing_ld = env.get('LD_LIBRARY_PATH', '')
        if '/usr/lib64-nvidia' not in existing_ld.split(':'):
            env['LD_LIBRARY_PATH'] = f'/usr/lib64-nvidia:{existing_ld}' if existing_ld else '/usr/lib64-nvidia'
        env['MCY_CLIENT_WRAPPER'] = f'{VGLRUN} -d egl'
    return env


def probe_gl_backend(display, run_env, gl_info):
    """Probe the GL backend once per VM (glxinfo needs a live display) and cache it in gl_info.json."""
    if gl_info.get('backend'):
        return gl_info
    with vm_lock(GL_LOCK):
        stored = {}
        if GL_INFO_FILE.is_file():
            try:
                stored = json.loads(GL_INFO_FILE.read_text(encoding='utf-8'))
            except Exception:
                stored = {}
        if stored.get('backend'):
            gl_info.update(stored)
            return gl_info
        if gl_info.get('has_nvidia_egl'):
            probe = subprocess.run([VGLRUN, '-d', 'egl', 'glxinfo', '-B'], env=run_env, capture_output=True, text=True)
            parsed = parse_glxinfo(probe.stdout)
            print(f'[colab-pool] VirtualGL EGL glxinfo on {display} (rc={probe.returncode}): {json.dumps(parsed)}', flush=True)
            renderer = parsed.get('renderer', '')
            vendor = parsed.get('vendor', '')
            version = parsed.get('version', '')
            is_nvidia = (any('nvidia' in s.lower() for s in (vendor, renderer, version))
                         and 'llvmpipe' not in renderer.lower())
            if probe.returncode != 0 or not is_nvidia:
                raise RuntimeError(f'NVIDIA GPU present but VirtualGL EGL probe failed:\n{probe.stdout}\n{probe.stderr}')
            gl_info.update(parsed)
            gl_info['backend'] = 'virtualgl-egl'
            gl_info['glxinfo_raw'] = probe.stdout.strip()
        else:
            probe = subprocess.run(['glxinfo', '-B'], env=run_env, capture_output=True, text=True)
            parsed = parse_glxinfo(probe.stdout)
            print(f'[colab-pool] Mesa glxinfo on {display} (rc={probe.returncode}): {json.dumps(parsed)}', flush=True)
            gl_info.update(parsed)
            gl_info['backend'] = 'llvmpipe'
            gl_info['glxinfo_raw'] = probe.stdout.strip()
        GL_INFO_FILE.write_text(json.dumps(gl_info, indent=2) + '\n', encoding='utf-8')
        return gl_info


def stage_pose_evidence(src, dst):
    """Copy a view's pose.jsonl without the heavy mesh fields (what capture_readout.read_pose keeps)."""
    if not Path(src).is_file():
        return
    drop = ('meshes', 'skin', 'skin_points', 'pairs')
    with open(src, encoding='utf-8') as source, open(dst, 'w', encoding='utf-8') as out:
        for line in source:
            if not line.strip():
                continue
            row = json.loads(line)
            for key in drop:
                row.pop(key, None)
            if 'sup' in row:
                row['sup'].pop('mesh', None)
            out.write(json.dumps(row, separators=(',', ':')) + '\n')


def stage_trace_log(src, dst):
    """Copy only the structured [trace] lines of a capture's stdout.log (what capture_readout.postprocess reads)."""
    if not Path(src).is_file():
        return
    with open(src, encoding='utf-8', errors='replace') as source, open(dst, 'w', encoding='utf-8') as out:
        for line in source:
            if '[trace] ' in line:
                out.write(line)


def pack_dir(stage, out_tar):
    out_tar = Path(out_tar)
    if out_tar.exists():
        out_tar.unlink()
    with tarfile.open(out_tar, 'w:gz', compresslevel=1) as tar:
        for path in sorted(Path(stage).rglob('*')):
            if path.is_file():
                tar.add(path, arcname=path.relative_to(stage).as_posix())
    return out_tar.stat().st_size
'''


REMOTE_SETUP_SCRIPT = REMOTE_COMMON_LIB + r'''
def main():
    if READY_FILE.is_file():  # a re-sent cell after a dropped connection: the first run already finished
        print('MCY_POOL_JSON:' + READY_FILE.read_text(encoding='utf-8').replace('\n', ' '), flush=True)
        return
    cfg = json.loads(Path('/content/pool/setup_cfg.json').read_text(encoding='utf-8'))
    kind = cfg['kind']
    repo_url = cfg['repo_url']
    pool_version = cfg['pool_version']
    t_all = time.monotonic()
    timing = {}

    POOL_ROOT.mkdir(parents=True, exist_ok=True)
    JOBS_ROOT.mkdir(parents=True, exist_ok=True)
    info = hw_info()
    print(f'[colab-pool] Setup start: kind={kind} vm={json.dumps(info)}', flush=True)

    # 1. Sparse partial clone of origin/main
    t0 = time.monotonic()
    if REPO.exists():
        shutil.rmtree(REPO)
    run(['git', 'clone', '--filter=blob:none', '--no-checkout', '--progress', repo_url, str(REPO)])
    run(['git', '-C', str(REPO), 'sparse-checkout', 'set', '--cone', *SPARSE_DIRS])
    run(['git', '-C', str(REPO), 'checkout', '--detach', '--progress', 'origin/main'])
    base_commit = subprocess.check_output(['git', '-C', str(REPO), 'rev-parse', 'HEAD'], text=True).strip()
    prefetch_main_drift_blobs(str(REPO))
    timing['clone_s'] = round(time.monotonic() - t0, 2)

    # 2. Python deps (+ GL/Xvfb/VirtualGL/fonts on GPU machines)
    gl_info = None
    is_gpu = kind in ('l4', 't4')
    if is_gpu:
        gl_info, timing['gl_deps_s'] = ensure_gl_deps(need_fonts=True)
    else:
        ensure_py_pkg('nbtlib')

    # 3. One-time Gradle cold build + Linux museum-runtime assembly
    t1 = time.monotonic()
    gradlew = REPO / 'gradlew'
    os.chmod(gradlew, 0o755)
    mode = 'client' if is_gpu else 'server'
    if mode == 'client':
        tasks = ['prepareClientRun', 'createClientLaunchScript', 'classes']
    else:
        tasks = ['prepareServerRun', 'createServerLaunchScript', 'classes']
    run([str(gradlew), *tasks, '--no-daemon', '--console=plain'], cwd=REPO)
    assemble_linux_runtime(REPO, base_commit, mode=mode)
    timing['gradle_and_runtime_s'] = round(time.monotonic() - t1, 2)
    timing['setup_total_s'] = round(time.monotonic() - t_all, 2)

    # Place seed level.dat if uploaded during setup.
    seed_upload = Path('/content/_pool_seed_level.dat')
    if seed_upload.is_file():
        seed_dst = REPO / '.local/experimental-map/museum-seed/level.dat'
        seed_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(seed_upload), str(seed_dst))

    info['disk_free_gb_after_setup'] = round(shutil.disk_usage('/content').free / (1024 ** 3), 1)
    ready = {
        'pool_version': pool_version,
        'kind': kind,
        'mode': mode,
        'base_commit': base_commit,
        'vm': info,
        'gl': gl_info,
        'timing': timing,
        'ready_at': time.time(),
    }
    tmp = READY_FILE.with_suffix('.tmp')
    tmp.write_text(json.dumps(ready, indent=2) + '\n', encoding='utf-8')
    os.replace(tmp, READY_FILE)
    print(f'[colab-pool] Setup ready in {timing["setup_total_s"]:.1f}s', flush=True)
    print('MCY_POOL_JSON:' + json.dumps(ready), flush=True)


if __name__ == '__main__':
    main()
'''


REMOTE_JOB_RUNNER = REMOTE_COMMON_LIB + r'''
import threading
import traceback


def parse_smoke_log_timestamps(latest_log):
    ts_re = re.compile(r'^\[[^\]]*\s(\d{2}):(\d{2}):(\d{2})\.(\d{3})\]')
    first_ts = done_ts = built_ts = last_ts = None
    if not latest_log.is_file():
        return {}
    with latest_log.open('r', encoding='utf-8', errors='replace') as fh:
        for line in fh:
            m = ts_re.match(line)
            if not m:
                continue
            h, mn, s, ms = map(int, m.groups())
            ts = h * 3600 + mn * 60 + s + ms / 1000.0
            if first_ts is None:
                first_ts = ts
            elif ts + 43200 < first_ts:
                ts += 86400
            last_ts = ts
            if done_ts is None and re.search(r'Done \([\d.,]+s\)!', line):
                done_ts = ts
            if built_ts is None and 'MCYMUSEUM_BUILD_COMPLETE' in line:
                built_ts = ts
    out = {}
    if first_ts is not None and done_ts is not None:
        out['server_boot_log_s'] = round(done_ts - first_ts, 2)
    if done_ts is not None and built_ts is not None:
        out['museum_build_log_s'] = round(built_ts - done_ts, 2)
    if first_ts is not None and built_ts is not None:
        out['server_and_museum_log_s'] = round(built_ts - first_ts, 2)
    if built_ts is not None and last_ts is not None:
        out['scenes_log_s'] = round(last_ts - built_ts, 2)
    return out


def strip_trace(src, dst, rows=('[trace]',)):
    dst.parent.mkdir(parents=True, exist_ok=True)
    with src.open('r', encoding='utf-8', errors='replace') as fin, dst.open('w', encoding='utf-8') as fout:
        for line in fin:
            if not any(row in line for row in rows):
                fout.write(line)


def split_trace_and_gz(src, notrace_dst, trace_gz_dst, rows=('[trace]',)):
    """Split a long-run log in one pass: plain events without `[trace]`, plus gzipped `[trace]` rows beside it."""
    import gzip
    notrace_dst.parent.mkdir(parents=True, exist_ok=True)
    with src.open('r', encoding='utf-8', errors='replace') as fin, \
            notrace_dst.open('w', encoding='utf-8') as f_plain, \
            gzip.open(trace_gz_dst, 'wt', encoding='utf-8', compresslevel=6) as f_gz:
        for line in fin:
            if any(row in line for row in rows):
                f_gz.write(line)
            else:
                f_plain.write(line)


def extract_client_gl_lines(cap_dir):
    found = []
    pat = re.compile(r'(Backend library|\bGL version\b|\bOpenGL\b|\bNVIDIA\b|\bllvmpipe\b|\bGLX\b|\bEGL\b|\bVirtualGL\b|Created: \d+x\d+|\bGL_RENDERER\b|\bRenderSystem\b)', re.I)
    for rel in ('stdout.log', 'instance/logs/latest.log'):
        p = cap_dir / rel
        if not p.is_file():
            continue
        with p.open('r', encoding='utf-8', errors='replace') as fh:
            for line in fh:
                if '[trace]' in line or '[capture-read]' in line:
                    continue
                if pat.search(line):
                    cleaned = line.strip()
                    if cleaned and cleaned not in found:
                        found.append(cleaned)
                        if len(found) >= 40:
                            return found
    return found


def parse_capture_log_timings(cap_dir):
    log_path = cap_dir / 'instance/logs/latest.log'
    if not log_path.is_file():
        log_path = cap_dir / 'stdout.log'
    if not log_path.is_file():
        return {}
    ts_re = re.compile(r'^\[(?:[^\]]*\s)?(\d{2}):(\d{2}):(\d{2})(?:\.(\d{3}))?\]')
    first_ts = login_ts = built_ts = last_ts = None
    with log_path.open('r', encoding='utf-8', errors='replace') as fh:
        for line in fh:
            m = ts_re.match(line)
            if not m:
                continue
            h, mn, s = int(m.group(1)), int(m.group(2)), int(m.group(3))
            ms = int(m.group(4)) if m.group(4) else 0
            ts = h * 3600 + mn * 60 + s + ms / 1000.0
            if first_ts is None:
                first_ts = ts
            elif ts + 43200 < first_ts:
                ts += 86400
            last_ts = ts
            if login_ts is None and ('CapturePlayer[' in line and 'logged in' in line):
                login_ts = ts
            if built_ts is None and 'MCYMUSEUM_BUILD_COMPLETE' in line:
                built_ts = ts
    out = {}
    if first_ts is not None and login_ts is not None:
        out['client_start_log_s'] = round(login_ts - first_ts, 2)
    if login_ts is not None and built_ts is not None:
        out['museum_build_log_s'] = round(built_ts - login_ts, 2)
    if first_ts is not None and built_ts is not None:
        out['client_and_museum_log_s'] = round(built_ts - first_ts, 2)
    if built_ts is not None and last_ts is not None:
        out['capture_log_s'] = round(last_ts - built_ts, 2)
    elif first_ts is not None and last_ts is not None:
        out['client_total_log_s'] = round(last_ts - first_ts, 2)
    return out


def watch_nvidia_java(stop_event, result_holder):
    if not shutil.which('nvidia-smi'):
        return
    while not stop_event.wait(5.0):
        r = subprocess.run(
            ['nvidia-smi', '--query-compute-apps=pid,process_name,used_memory', '--format=csv,noheader'],
            capture_output=True, text=True,
        )
        txt = (r.stdout or '').strip()
        if 'java' in txt.lower():
            result_holder['nvidia_smi_java'] = txt
            return
        r2 = subprocess.run(['nvidia-smi'], capture_output=True, text=True)
        for line in (r2.stdout or '').splitlines():
            if 'java' in line.lower():
                result_holder['nvidia_smi_java'] = line.strip()
                return


def pack_completed_demos(job_dir, complete_dir, packed, previews_root=None):
    """Pack each topic demo_record marked complete into job_dir/partial/ for an incremental download.

    demo_record writes <topic>.json only after its whole preview directory is written, and the tar is renamed
    into place atomically, so the local side never downloads a half-written scene.
    """
    if not complete_dir.is_dir():
        return
    base = Path(previews_root) if previews_root is not None else (REPO / '.local/previews')
    for marker in sorted(complete_dir.glob('*.json')):
        topic = marker.stem
        if topic == 'summary' or topic in packed:
            continue
        src = base / topic
        if not src.is_dir():
            continue
        partial = job_dir / 'partial'
        partial.mkdir(parents=True, exist_ok=True)
        tmp = partial / f'{topic}.tar.gz.tmp'
        with tarfile.open(tmp, 'w:gz', compresslevel=1) as tar:
            for path in sorted(src.rglob('*')):
                if path.is_file():
                    tar.add(path, arcname=f'previews/{topic}/{path.relative_to(src).as_posix()}')
        os.replace(tmp, partial / f'{topic}.tar.gz')
        packed.add(topic)
        print(f'[colab-pool] Staged completed demo {topic}', flush=True)


def stage_failure_logs(stdout_log, latest_log, crash_dir, stage, failed_files, *, stdout_name, since=None):
    """Copy a headless run's trace-stripped log tails and crash reports into stage/failed/. With ``since``
    (wall-clock seconds), only crash reports written at or after it are copied."""
    for src, dst_name in ((stdout_log, stdout_name), (latest_log, 'latest_tail.notrace.log')):
        if src.is_file():
            lines = [ln for ln in src.read_text(encoding='utf-8', errors='replace').splitlines(keepends=True)
                     if '[trace]' not in ln][-500:]
            dst = stage / 'failed' / dst_name
            dst.parent.mkdir(parents=True, exist_ok=True)
            dst.write_text(''.join(lines), encoding='utf-8')
            failed_files.append(dst.relative_to(stage).as_posix())
    if crash_dir.is_dir():
        for crash in sorted(crash_dir.glob('*.txt')):
            if since is not None and crash.stat().st_mtime < since:
                continue
            dst = stage / 'failed' / crash.name
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(crash, dst)
            failed_files.append(dst.relative_to(stage).as_posix())


def stage_capture_failure_logs(cap_dir, stage, failed_files):
    if cap_dir is None or not cap_dir.is_dir():
        return
    stage_failure_logs(cap_dir / 'stdout.log', cap_dir / 'instance/logs/latest.log',
                       cap_dir / 'instance/crash-reports', stage, failed_files,
                       stdout_name='client_stdout_tail.notrace.log')


def git_has_commit(repo_str, sha):
    return subprocess.run(['git', '-C', repo_str, 'cat-file', '-e', f'{sha}^{{commit}}'],
                          capture_output=True).returncode == 0


def checkout_job_tree(job, job_dir):
    t0 = time.monotonic()
    tree = job_dir / 'tree'
    repo_str = str(REPO)
    commit = job['commit']
    origin_main = job.get('origin_main')
    merge_base = job.get('merge_base')
    base_refs = job.get('base_refs') or []
    checkout_mode = job.get('checkout_mode', 'sparse')
    bundle = job_dir / 'changes.bundle'

    with vm_lock(GIT_LOCK):
        run(['git', '-C', repo_str, 'config', 'extensions.worktreeConfig', 'true'])
        cur_main = subprocess.check_output(['git', '-C', repo_str, 'rev-parse', 'origin/main'], text=True).strip()
        need_fetch_main = (
            (origin_main and cur_main != origin_main)
            or (merge_base and not base_refs and not git_has_commit(repo_str, merge_base))
            or (not job.get('has_bundle') and not base_refs and not git_has_commit(repo_str, commit))
        )
        if need_fetch_main:
            run(['git', '-C', repo_str, 'fetch', '--filter=blob:none', 'origin', 'main'])
            if job['job_kind'] == 'smoke':
                prefetch_main_drift_blobs(repo_str)
        fetched_refs = set()
        for entry in base_refs:
            base_sha = entry['base']
            ref = entry['ref']
            if git_has_commit(repo_str, base_sha):
                continue
            if ref not in fetched_refs:
                branch = ref.removeprefix('refs/heads/')
                refspec = f'{ref}:refs/remotes/origin/{branch}'
                rc = run(['git', '-C', repo_str, 'fetch', '--filter=blob:none', 'origin', refspec], check=False)
                fetched_refs.add(ref)
                if rc != 0:
                    raise RuntimeError(
                        f'Failed to fetch base ref {ref} for commit {base_sha} from origin '
                        f'(branch moved or deleted on GitHub? run `git fetch origin --prune` and retry).'
                    )
            if not git_has_commit(repo_str, base_sha):
                raise RuntimeError(
                    f'Base commit {base_sha} expected in origin ref {ref} was not found after fetch '
                    f'(branch moved or force-pushed on GitHub? run `git fetch origin --prune` and retry).'
                )
        if job.get('has_bundle') and not git_has_commit(repo_str, commit):
            if not bundle.is_file():
                raise RuntimeError(f'Missing uploaded bundle: {bundle}')
            run(['git', '-C', repo_str, 'fetch', str(bundle), 'HEAD'])
        if not git_has_commit(repo_str, commit):
            raise RuntimeError(f'Commit {commit} not found in /content/repo after fetch')
        if tree.exists():
            subprocess.run(['git', '-C', repo_str, 'worktree', 'remove', '--force', str(tree)], capture_output=True)
            shutil.rmtree(tree, ignore_errors=True)
        run(['git', '-C', repo_str, 'worktree', 'add', '--no-checkout', '--detach', str(tree), commit])
        if checkout_mode == 'full':
            run(['git', '-C', str(tree), 'config', '--worktree', 'core.sparseCheckout', 'false'])
            run(['git', '-C', str(tree), 'config', '--worktree', 'core.sparseCheckoutCone', 'false'])
        else:
            run(['git', '-C', str(tree), 'sparse-checkout', 'set', '--cone', *SPARSE_DIRS])
        run(['git', '-C', str(tree), 'checkout', '--force', '--detach', commit])
        if checkout_mode != 'full' and job['job_kind'] in ('capture', 'demo'):
            run(['git', '-C', str(tree), 'checkout', '--ignore-skip-worktree-bits', commit, '--', *FILM_LIBRARY])
        actual = subprocess.check_output(['git', '-C', str(tree), 'rev-parse', 'HEAD'], text=True).strip()
        if actual != commit:
            raise RuntimeError(f'Checked out {actual}, expected {commit}')
    return tree, actual, round(time.monotonic() - t0, 2)


def cleanup_job_tree(tree):
    with vm_lock(GIT_LOCK):
        subprocess.run(['git', '-C', str(REPO), 'worktree', 'remove', '--force', str(tree)], capture_output=True)
        shutil.rmtree(tree, ignore_errors=True)
        subprocess.run(['git', '-C', str(REPO), 'worktree', 'prune'], capture_output=True)


def ensure_client_runtime(commit):
    """If a capture/demo runs on a VM that only built server runtime (e.g. explicit --machine highmem), build client runtime once."""
    cfg_path = REPO / '.local/experimental-map/museum-runtime.json'
    if cfg_path.is_file():
        cfg = json.loads(cfg_path.read_text(encoding='utf-8'))
        if cfg.get('mode') == 'client':
            return 0.0
    with vm_lock(SETUP_LOCK):
        if cfg_path.is_file():
            cfg = json.loads(cfg_path.read_text(encoding='utf-8'))
            if cfg.get('mode') == 'client':
                return 0.0
        t0 = time.monotonic()
        gradlew = REPO / 'gradlew'
        os.chmod(gradlew, 0o755)
        run([str(gradlew), 'prepareClientRun', 'createClientLaunchScript', 'classes', '--no-daemon', '--console=plain'], cwd=REPO)
        assemble_linux_runtime(REPO, commit, mode='client')
        return round(time.monotonic() - t0, 2)


def run_smoke_job(job, job_dir, tree, actual, timing):
    stage = job_dir / 'stage'
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)

    cmd = [sys.executable, '-u', str(tree / 'scripts/smoke_museum.py'),
           '--worktree', str(tree), '--slots', str(job.get('vm_cap', 3))]
    if job.get('layout'):
        cmd.append('--layout')
    elif job.get('repeat') is not None:
        cmd += ['--repeat', str(job['repeat'])]
    if job.get('seed') is not None:
        cmd += ['--seed', str(job['seed'])]
    if job.get('jfr'):
        cmd.append('--jfr')
    cmd += job.get('scenes', [])

    t0 = time.monotonic()
    job_started = time.time()
    print(f'[colab-pool] $ {" ".join(cmd)}', flush=True)
    env = dict(os.environ, PYTHONUNBUFFERED='1', PYTHONUTF8='1')
    proc = subprocess.Popen(cmd, cwd=tree, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    stdout_lines = []
    t_instance = None
    results_path = None
    instance_dir = None
    for line in proc.stdout:
        sys.stdout.write(line)
        sys.stdout.flush()
        stdout_lines.append(line)
        if t_instance is None and line.startswith('Instance instance-'):
            t_instance = time.monotonic()
            m = re.search(r'run=(\S+)', line)
            if m:
                instance_dir = Path(m.group(1)).parent
        if line.startswith('Results written to '):
            results_path = Path(line.removeprefix('Results written to ').strip())
    smoke_rc = proc.wait()
    timing['smoke_total_s'] = round(time.monotonic() - t0, 2)
    if t_instance is not None:
        timing['pack_and_compile_s'] = round(t_instance - t0, 2)

    if instance_dir is not None:
        timing.update(parse_smoke_log_timestamps(instance_dir / 'run/logs/latest.log'))

    (stage / 'smoke_stdout.txt').write_text(''.join(stdout_lines), encoding='utf-8')
    results_data = None
    failed_files = []
    if results_path is not None and results_path.is_file():
        results_data = json.loads(results_path.read_text(encoding='utf-8'))
        shutil.copy2(results_path, stage / 'results.json')
        for run_entry in results_data.get('runs', []):
            obs = Path(run_entry['observations'])
            as_played = 'beats' in run_entry  # its log is read whether it passed or not; its timeline is not
            long_run = run_entry.get('days') is not None  # a census run: no checks.json (hundreds of MB), but census and the event log
            if obs.is_file() and not as_played:
                dst_obs = stage / 'checks' / f'{run_entry["scene"]}-{run_entry["index"]}.checks.json'
                dst_obs.parent.mkdir(parents=True, exist_ok=True)
                if not long_run:
                    shutil.copy2(obs, dst_obs)
                for extra_name in ('behaviour.json', 'fingerprint.json', 'census.json', 'record.json', 'record.md'):
                    extra = obs.with_name(extra_name)
                    if extra.is_file():
                        shutil.copy2(extra, stage / 'checks' / f'{run_entry["scene"]}-{run_entry["index"]}.{extra_name}')
            if (as_played or long_run or not run_entry['passed']) and run_entry.get('log'):  # a session-abort entry has an empty log
                log_path = Path(run_entry['log'])
                if log_path.is_file():
                    dst_log = stage / 'failed' / f'{run_entry["scene"]}-{run_entry["index"]}.notrace.log'
                    if long_run:
                        dst_gz = stage / 'failed' / f'{run_entry["scene"]}-{run_entry["index"]}.trace.log.gz'
                        split_trace_and_gz(log_path, dst_log, dst_gz, ('[trace]',))
                        failed_files.append(dst_log.relative_to(stage).as_posix())
                        failed_files.append(dst_gz.relative_to(stage).as_posix())
                    else:
                        strip_trace(log_path, dst_log, ('[trace]', '[move]', '[layout]', ' travel at=') if as_played else ('[trace]',))
                        failed_files.append(dst_log.relative_to(stage).as_posix())
                readout = log_path.with_suffix('.readout.txt')
                if readout.is_file() and readout.stat().st_size > 0:
                    dst_r = stage / 'failed' / readout.name
                    dst_r.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(readout, dst_r)
                    failed_files.append(dst_r.relative_to(stage).as_posix())
                reload_txt = log_path.parent / f'{run_entry["scene"]}.reload.txt'
                if reload_txt.is_file():
                    dst_rl = stage / 'failed' / reload_txt.name
                    dst_rl.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(reload_txt, dst_rl)
                    failed_files.append(dst_rl.relative_to(stage).as_posix())
    elif job.get('layout') and instance_dir is not None:
        for layout_file in sorted(instance_dir.glob('*.layout.json')):
            payload = json.loads(layout_file.read_text(encoding='utf-8'))
            if payload.get('problems'):
                dst = stage / 'failed' / layout_file.name
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(layout_file, dst)
                failed_files.append(dst.relative_to(stage).as_posix())

    any_run_failed = bool(results_data and any(not run_entry['passed'] for run_entry in results_data.get('runs', [])))
    if instance_dir is not None and (smoke_rc != 0 or any_run_failed):
        stage_failure_logs(instance_dir / 'stdout.log', instance_dir / 'run/logs/latest.log',
                           instance_dir / 'run/crash-reports', stage, failed_files,
                           stdout_name='server_stdout_tail.notrace.log', since=job_started)

    summary = {
        'commit': actual,
        'job_id': job['job_id'],
        'vm': hw_info(),
        'timing': timing,
        'smoke_exit_code': smoke_rc,
        'layout': bool(job.get('layout')),
        'repeat': job.get('repeat') or 1,
        'scenes_requested': job.get('scenes', []),
        'failed_files': failed_files,
        'results_scenes': results_data.get('scenes') if results_data else None,
        'checker': results_data.get('checker') if results_data else None,
    }
    (stage / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    out_tar = job_dir / 'download.tar.gz'
    tar_size = pack_dir(stage, out_tar)

    # Clean up this job's own instance, pack, and results JSON so VM disk stays clean.
    if instance_dir is not None:
        if instance_dir.is_dir():
            shutil.rmtree(instance_dir, ignore_errors=True)
        pack_dir_path = instance_dir.with_name(instance_dir.name.replace('instance-', 'pack-', 1))
        if pack_dir_path.is_dir():
            shutil.rmtree(pack_dir_path, ignore_errors=True)
    if results_path is not None and results_path.is_file():
        results_path.unlink(missing_ok=True)
    shutil.rmtree(stage, ignore_errors=True)
    return smoke_rc, tar_size


def run_matrix_job(job, job_dir, tree, actual, timing):
    stage = job_dir / 'stage'
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)

    cmd = [sys.executable, '-u', str(tree / 'scripts/event_matrix.py'),
           '--worktree', str(tree),
           '--seed', str(job.get('seed', 20261226)),
           '--out', str(stage)]
    if job.get('moment') and job.get('event') and job.get('body'):
        cmd += ['--moment', str(job['moment']),
                '--event', str(job['event']),
                '--body', str(job['body']),
                '--cell', str(job.get('cell', 'single'))]
    else:
        cmd += ['--preset', str(job.get('preset', 'full'))]
        if job.get('shard'):
            cmd += ['--shard', str(job['shard'])]

    t0 = time.monotonic()
    print(f'[colab-pool] $ {" ".join(cmd)}', flush=True)
    env = dict(os.environ, PYTHONUNBUFFERED='1', PYTHONUTF8='1')
    proc = subprocess.Popen(cmd, cwd=tree, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    stdout_lines = []
    for line in proc.stdout:
        sys.stdout.write(line)
        sys.stdout.flush()
        stdout_lines.append(line)
    rc = proc.wait()
    timing['matrix_total_s'] = round(time.monotonic() - t0, 2)
    (stage / 'matrix_stdout.txt').write_text(''.join(stdout_lines), encoding='utf-8')
    summary = {
        'commit': actual,
        'job_id': job['job_id'],
        'vm': hw_info(),
        'timing': timing,
        'matrix_exit_code': rc,
        'shard': job.get('shard'),
    }
    (stage / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    out_tar = job_dir / 'download.tar.gz'
    tar_size = pack_dir(stage, out_tar)
    shutil.rmtree(stage, ignore_errors=True)
    return rc, tar_size


def run_capture_or_demo_job(job, job_dir, tree, actual, timing):
    mode = job['mode']
    stage = job_dir / 'stage'
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)

    # Ensure museum-seed level.dat is in place on /content/repo.
    seed_dst = REPO / '.local/experimental-map/museum-seed/level.dat'
    seed_upload = job_dir / 'level.dat'
    if seed_upload.is_file():
        seed_dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(seed_upload, seed_dst)
    if not seed_dst.is_file():
        raise RuntimeError(f'Missing museum-seed level.dat at {seed_dst}')

    extra_rt_s = ensure_client_runtime(actual)
    if extra_rt_s:
        timing['client_runtime_upgrade_s'] = extra_rt_s

    gl_info, gl_s = ensure_gl_deps(need_fonts=(mode == 'demo'))
    timing['gl_check_s'] = gl_s
    gl_info = dict(gl_info)

    vm_cap = str(job.get('vm_cap', 4))
    complete_dir = job_dir / 'complete'
    previews_root = (job_dir / 'previews') if mode == 'demo' else (REPO / '.local/previews')
    captures_root = job_dir / 'captures'
    if mode == 'capture':
        cmd = [sys.executable, '-u', str(tree / 'scripts/capture_museum.py'),
               '--worktree', str(tree), '--slots', vm_cap, *job['tool_args']]
    else:
        # Each concurrent demo job on a VM uses its own Xvfb display, capture dir and previews dir (no capture.lock).
        complete_dir.mkdir(parents=True, exist_ok=True)
        previews_root.mkdir(parents=True, exist_ok=True)
        captures_root.mkdir(parents=True, exist_ok=True)
        cmd = [sys.executable, '-u', str(tree / 'scripts/demo_record.py'),
               '--worktree', str(tree), '--slots', vm_cap, '--no-inbox',
               '--no-capture-lock', '--capture-dir', str(captures_root),
               '--complete-dir', str(complete_dir), *job['tool_args']]

    display_index = int(job.get('display_index', 0))
    display = ensure_xvfb(display_index, min_size=job.get('size', [1280, 720]))
    run_env = render_env(display, gl_info)
    if mode == 'demo':
        run_env['MCYUKKURI_PREVIEWS'] = str(previews_root)
    gl_info = probe_gl_backend(display, run_env, gl_info)
    timing['display'] = display

    t0 = time.monotonic()
    print(f'[colab-pool] $ {" ".join(cmd)}', flush=True)
    stop_watch = threading.Event()
    watch_thread = threading.Thread(target=watch_nvidia_java, args=(stop_watch, gl_info), daemon=True)
    watch_thread.start()

    proc = subprocess.Popen(cmd, cwd=tree, env=run_env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    stdout_lines = []
    cap_dirs = []
    t_capture_done = None
    packed = set()
    for line in proc.stdout:
        sys.stdout.write(line)
        sys.stdout.flush()
        stdout_lines.append(line)
        m = re.match(r'^Capture output:\s*(.+)$', line.strip())
        if m:
            cap_dirs.append(Path(m.group(1).strip()))
            if mode == 'demo' and 'recording_started' not in timing:
                timing['recording_started'] = True
                print('[colab-pool] Recording started', flush=True)
        if mode == 'demo' and line.startswith('Wall time: ') and t_capture_done is None:
            t_capture_done = time.monotonic()
        if mode == 'demo':
            pack_completed_demos(job_dir, complete_dir, packed, previews_root=previews_root)
    tool_rc = proc.wait()
    if mode == 'demo':
        pack_completed_demos(job_dir, complete_dir, packed, previews_root=previews_root)
    stop_watch.set()
    watch_thread.join(timeout=2.0)
    t_end = time.monotonic()

    timing['tool_total_s'] = round(t_end - t0, 2)
    if mode == 'demo' and t_capture_done is not None:
        timing['capture_wall_s'] = round(t_capture_done - t0, 2)
        timing['encode_wall_s'] = round(t_end - t_capture_done, 2)

    if cap_dirs:
        gl_info['client_log_lines'] = extract_client_gl_lines(cap_dirs[-1])
        timing.update(parse_capture_log_timings(cap_dirs[-1]))

    stdout_name = 'capture_stdout.txt' if mode == 'capture' else 'demo_stdout.txt'
    (stage / stdout_name).write_text(''.join(stdout_lines), encoding='utf-8')

    failed_files = []
    summary = {
        'commit': actual,
        'job_id': job['job_id'],
        'mode': mode,
        'vm': hw_info(),
        'gl': gl_info,
        'timing': timing,
        'exit_code': tool_rc,
        'failed_files': failed_files,
    }

    if mode == 'capture':
        cap_dir = cap_dirs[-1] if cap_dirs else None
        views_staged = []
        if cap_dir is not None and cap_dir.is_dir():
            run_id = cap_dir.name
            summary['run_id'] = run_id
            dst_run = stage / 'run' / run_id
            dst_run.mkdir(parents=True, exist_ok=True)
            stage_trace_log(cap_dir / 'stdout.log', dst_run / 'stdout.log')
            for meta_name in ('complete.json', 'plan.json', 'run.json'):
                src = cap_dir / meta_name
                if src.is_file():
                    shutil.copy2(src, dst_run / meta_name)
            for sub in sorted(cap_dir.iterdir()):
                if not sub.is_dir() or sub.name == 'instance':
                    continue
                dst_view = dst_run / sub.name
                dst_view.mkdir(parents=True, exist_ok=True)
                png_count = 0
                for f in sorted(sub.iterdir()):
                    if not f.is_file():
                        continue
                    if f.name in ('contact-sheet.jpg', 'frames.json', 'selected-frames.json', 'geometry.json') or f.suffix.lower() == '.png':
                        shutil.copy2(f, dst_view / f.name)
                        if f.suffix.lower() == '.png':
                            png_count += 1
                stage_pose_evidence(sub / 'pose.jsonl', dst_view / 'pose.jsonl')
                views_staged.append({'view': sub.name, 'pngs': png_count,
                                     'has_sheet': (dst_view / 'contact-sheet.jpg').is_file(),
                                     'has_frames': (dst_view / 'frames.json').is_file()})
            summary['views'] = views_staged
        if tool_rc != 0 or cap_dir is None or not (cap_dir / 'complete.json').is_file():
            stage_capture_failure_logs(cap_dir, stage, failed_files)
    else:
        demos_staged = []
        summary_file = complete_dir / 'summary.json'
        if summary_file.is_file():
            try:
                summary['demo_summary'] = json.loads(summary_file.read_text(encoding='utf-8'))
            except ValueError:
                pass
        for topic in job.get('topics', []):
            src_dir = previews_root / topic
            if not src_dir.is_dir():
                continue
            dst_dir = stage / 'previews' / topic
            dst_dir.mkdir(parents=True, exist_ok=True)
            mp4s = []
            for f in sorted(src_dir.iterdir()):
                if f.is_file():
                    shutil.copy2(f, dst_dir / f.name)
                    if f.suffix.lower() == '.mp4':
                        mp4s.append(f.name)
            topic_meta = json.loads((src_dir / 'topic.json').read_text(encoding='utf-8')) if (src_dir / 'topic.json').is_file() else {}
            sub_meta = json.loads((src_dir / 'subtitles.json').read_text(encoding='utf-8')) if (src_dir / 'subtitles.json').is_file() else {}
            demos_staged.append({
                'topic': topic,
                'scene': topic_meta.get('inputs', {}).get('scene') or sub_meta.get('scene', {}).get('id'),
                'title': topic_meta.get('title', topic),
                'scene_label': sub_meta.get('scene', {}).get('label', topic),
                'videos': mp4s,
                'has_subtitles': (dst_dir / 'subtitles.json').is_file(),
                'counts': {
                    'actions': len(sub_meta.get('player_actions', ())),
                    'speeches': len(sub_meta.get('speeches', ())),
                    'beats': len(sub_meta.get('beats', ())),
                    'videos': len(mp4s),
                },
            })
        summary['demos'] = demos_staged
        if tool_rc != 0 or not demos_staged:
            stage_capture_failure_logs(cap_dirs[-1] if cap_dirs else None, stage, failed_files)

    (stage / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    out_tar = job_dir / 'download.tar.gz'
    tar_size = pack_dir(stage, out_tar)

    for cap_dir in cap_dirs:
        if cap_dir.is_dir():
            shutil.rmtree(cap_dir, ignore_errors=True)
    if mode == 'demo':
        shutil.rmtree(captures_root, ignore_errors=True)
        shutil.rmtree(previews_root, ignore_errors=True)
    shutil.rmtree(stage, ignore_errors=True)
    return tool_rc, tar_size


def _pack_paths_tar(items, out_tar):
    """Write ``(arcname, Path)`` pairs into an uncompressed tar so the outer download.tar.gz compresses once."""
    with tarfile.open(out_tar, 'w') as tar:
        for arcname, src in items:
            tar.add(src, arcname=arcname, recursive=False)


def _safe_extract_tar(tar_path, dest_root):
    dest_root = Path(dest_root).resolve()
    dest_root.mkdir(parents=True, exist_ok=True)
    with tarfile.open(tar_path, 'r:*') as tar:
        for member in tar.getmembers():
            if member.islnk() or member.issym():
                raise RuntimeError(f'Refusing link member in uploaded tar: {member.name}')
            target = (dest_root / member.name).resolve()
            target.relative_to(dest_root)
        tar.extractall(dest_root, filter='data')


def _pick_free_port(preferred=8767):
    import socket
    for port in (preferred, 0):
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
            try:
                sock.bind(('127.0.0.1', port))
                return sock.getsockname()[1]
            except OSError:
                continue
    raise RuntimeError('Could not allocate localhost port for serve_review.py')


def _start_review_server(tree, env):
    import urllib.request
    previews_dir = tree / '.local/previews'
    if not (previews_dir / 'entries.json').is_file():
        previews_dir.mkdir(parents=True, exist_ok=True)
        run([
            sys.executable, '-c',
            (
                'import sys; sys.path.insert(0, "scripts"); '
                'import build_review_catalog, build_preview_library; '
                'from build_player_entries import write_entries; '
                'from pathlib import Path; '
                'out = Path(sys.argv[1]); '
                'cat = build_review_catalog.catalog(); '
                'build_review_catalog.write(cat, out / "models"); '
                'lib = build_preview_library.build(cat, out); '
                'write_entries(cat, (e for e in lib["entries"] if e["kind"] == "item"), out)'
            ),
            str(previews_dir),
        ], cwd=tree, env=env)
    port = _pick_free_port(8767)
    log_fh = (tree / '.local/tmp/serve_review.log')
    log_fh.parent.mkdir(parents=True, exist_ok=True)
    fh = log_fh.open('wb')
    proc = subprocess.Popen(
        [sys.executable, '-u', str(tree / 'scripts/serve_review.py'), '--port', str(port)],
        cwd=tree, env=env, stdin=subprocess.DEVNULL, stdout=fh, stderr=subprocess.STDOUT,
        start_new_session=True,
    )
    fh.close()
    base_url = f'http://127.0.0.1:{port}'
    deadline = time.monotonic() + 30.0
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f'serve_review.py exited early (rc={proc.returncode}): {log_fh.read_text(encoding="utf-8", errors="replace")[-1000:]}')
        try:
            with urllib.request.urlopen(f'{base_url}/review-health', timeout=2) as resp:
                if resp.status == 200:
                    return proc, port, base_url
        except Exception:
            time.sleep(0.3)
    proc.terminate()
    raise RuntimeError(f'serve_review.py did not become ready on {base_url} within 30s')


def run_generic_job(job, job_dir, tree, actual, timing):
    stage = job_dir / 'stage'
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)
    previews_root = job_dir / 'previews'
    if previews_root.exists():
        shutil.rmtree(previews_root)
    previews_root.mkdir(parents=True)

    # 1. Extract any --put inputs uploaded alongside the job.
    puts_tar = job_dir / 'puts.tar'
    if puts_tar.is_file():
        t_put = time.monotonic()
        put_stage = job_dir / '_puts'
        if put_stage.exists():
            shutil.rmtree(put_stage)
        _safe_extract_tar(puts_tar, put_stage)
        for spec in job.get('puts', ()):
            rel = spec['rel']
            src = put_stage / spec['arc']
            if not src.exists():
                continue
            dst_base = REPO if spec.get('target') == 'common' else tree
            dst = dst_base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            if src.is_dir():
                shutil.copytree(src, dst, dirs_exist_ok=True)
            else:
                shutil.copy2(src, dst)
        shutil.rmtree(put_stage, ignore_errors=True)
        puts_tar.unlink(missing_ok=True)
        timing['put_extract_s'] = round(time.monotonic() - t_put, 2)

    # 2. On-demand setup strictly for what this command needs.
    t_setup = time.monotonic()
    needs = job.get('needs') or {}
    for mod_name, pkg_name in needs.get('py_pkgs', ()):
        ensure_py_pkg(mod_name, pkg_name)
    node_bin = None
    if needs.get('node') or needs.get('player_render'):
        node_bin = ensure_node()
    if needs.get('junit'):
        ensure_junit()
    gl_info = None
    if needs.get('gl_deps'):
        gl_info, _ = ensure_gl_deps(need_fonts=True)
        ensure_ffmpeg_link()
    chrome_info = None
    if needs.get('player_render'):
        chrome_info = ensure_player_render()
        if chrome_info.get('node_bin'):
            node_bin = chrome_info['node_bin']
    timing['setup_extra_s'] = round(time.monotonic() - t_setup, 2)

    # 3. Build execution environment and normalize python executable token.
    env = dict(os.environ)
    env['PYTHONUNBUFFERED'] = '1'
    env['PYTHONUTF8'] = '1'
    env['PYTHONDONTWRITEBYTECODE'] = '1'
    env['MCY_PYTHON'] = sys.executable
    env['REVIEW_PYTHON'] = sys.executable
    env['POSE_PYTHON'] = sys.executable
    env['MCYUKKURI_PREVIEWS'] = str(previews_root)
    if node_bin:
        env['PATH'] = f'{node_bin}:{env.get("PATH", "")}'
    javac_bin = shutil.which('javac')
    if javac_bin:
        env['JAVA_HOME'] = str(Path(javac_bin).resolve().parent.parent)
    if chrome_info:
        env['MCYUKKURI_CHROME'] = chrome_info['chrome']
        env['MCYUKKURI_CHROME_ARGS'] = chrome_info['chrome_args']
        if chrome_info.get('backend') == 'nvidia-egl':
            env['__EGL_VENDOR_LIBRARY_FILENAMES'] = '/tmp/10_nvidia.json'
            existing_ld = env.get('LD_LIBRARY_PATH', '')
            if '/usr/lib64-nvidia' not in existing_ld.split(':'):
                env['LD_LIBRARY_PATH'] = f'/usr/lib64-nvidia:{existing_ld}' if existing_ld else '/usr/lib64-nvidia'

    raw_cmd = list(job['cmd'])
    if not raw_cmd:
        raise RuntimeError('Empty command in run job')
    first_base = Path(raw_cmd[0].replace('\\', '/')).name.lower()
    if first_base in ('python', 'python3', 'py', 'python.exe', 'python3.exe'):
        raw_cmd[0] = sys.executable

    review_proc = None
    cmd_rc = 1
    try:
        if needs.get('review_server'):
            review_proc, review_port, base_url = _start_review_server(tree, env)
            env['MCYUKKURI_PLAYER_BASE'] = base_url
            for idx in range(len(raw_cmd) - 1):
                if raw_cmd[idx] == '--base' and raw_cmd[idx + 1] in ('auto', 'http://127.0.0.1:8767', 'http://localhost:8767'):
                    raw_cmd[idx + 1] = base_url

        t_cmd = time.monotonic()
        print(f'[colab-pool] $ {" ".join(raw_cmd)}', flush=True)
        proc = subprocess.Popen(raw_cmd, cwd=tree, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding='utf-8', errors='replace')
        for line in proc.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
        cmd_rc = proc.wait()
        timing['cmd_s'] = round(time.monotonic() - t_cmd, 2)
    finally:
        if review_proc is not None and review_proc.poll() is None:
            review_proc.terminate()
            try:
                review_proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                review_proc.kill()

    # 4. Stage changed tracked files (+ new non-ignored files), --get paths, and preview outputs.
    t_pack = time.monotonic()
    diff_out = subprocess.check_output(
        ['git', '-C', str(tree), 'diff', '--name-status', '--no-renames', '-z', actual],
    ).decode('utf-8')
    modified, deleted = [], []
    tokens = diff_out.split('\0')
    i = 0
    while i < len(tokens):
        status = tokens[i]
        i += 1
        if not status:
            continue
        rel = tokens[i]
        i += 1
        if status.startswith('D'):
            deleted.append(rel)
        elif (tree / rel).is_file():
            modified.append(rel)
    untracked_out = subprocess.check_output(
        ['git', '-C', str(tree), 'ls-files', '--others', '--exclude-standard', '-z'],
    ).decode('utf-8')
    added = [rel for rel in untracked_out.split('\0') if rel and (tree / rel).is_file()]
    change_items = [(rel, tree / rel) for rel in sorted(set(modified) | set(added))]
    if change_items:
        _pack_paths_tar(change_items, stage / 'changes.tar')
    changes_manifest = {
        'commit': actual,
        'modified': sorted(set(modified)),
        'added': sorted(set(added)),
        'deleted': sorted(set(deleted)),
    }
    (stage / 'changes_manifest.json').write_text(json.dumps(changes_manifest, indent=2) + '\n', encoding='utf-8')

    gets_found, gets_missing, get_items = [], [], []
    for rel in job.get('gets', ()):
        rel = rel.replace('\\', '/').strip('/')
        candidates = [tree / rel]
        if rel.startswith('.local/previews/'):
            candidates.insert(0, previews_root / rel.removeprefix('.local/previews/'))
        elif rel.startswith('.local/cache/'):
            candidates.append(REPO / rel)
        src = next((c for c in candidates if c.exists()), None)
        if src is None:
            gets_missing.append(rel)
            continue
        gets_found.append(rel)
        if src.is_file():
            get_items.append((rel, src))
        else:
            for p in sorted(src.rglob('*')):
                if p.is_file():
                    get_items.append((f'{rel}/{p.relative_to(src).as_posix()}', p))
    if get_items:
        _pack_paths_tar(get_items, stage / 'gets.tar')

    skip_previews = {
        'inbox', 'models', '_work', 'entries.json', 'library.json', 'index.html',
        'player.html', 'app.js', 'router.js', 'scene-player.js', 'style.css', 'recent.json', '.publish.lock',
    }
    preview_items, preview_topics = [], []
    if previews_root.is_dir():
        for entry in sorted(previews_root.iterdir()):
            if entry.name in skip_previews:
                continue
            preview_topics.append(entry.name)
            if entry.is_file():
                preview_items.append((entry.name, entry))
            else:
                for p in sorted(entry.rglob('*')):
                    if p.is_file():
                        preview_items.append((f'{entry.name}/{p.relative_to(entry).as_posix()}', p))
    if preview_items:
        _pack_paths_tar(preview_items, stage / 'previews.tar')

    summary = {
        'commit': actual,
        'job_id': job['job_id'],
        'vm': hw_info(),
        'timing': timing,
        'exit_code': cmd_rc,
        'changes_counts': {k: len(changes_manifest[k]) for k in ('modified', 'added', 'deleted')},
        'gets_found': gets_found,
        'gets_missing': gets_missing,
        'previews_collected': preview_topics,
        'chrome': chrome_info,
        'gl': gl_info,
    }
    (stage / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    timing['pack_s'] = round(time.monotonic() - t_pack, 2)
    out_tar = job_dir / 'download.tar.gz'
    tar_size = pack_dir(stage, out_tar)
    shutil.rmtree(previews_root, ignore_errors=True)
    shutil.rmtree(stage, ignore_errors=True)
    return cmd_rc, tar_size


def main():
    job_dir = Path(sys.argv[1])
    done_path = job_dir / 'done.json'
    job = json.loads((job_dir / 'job.json').read_text(encoding='utf-8'))
    timing = {}
    tree = None
    rc = 1
    tar_size = 0
    err_text = None
    try:
        tree, actual, timing['checkout_s'] = checkout_job_tree(job, job_dir)
        if job['job_kind'] == 'smoke':
            rc, tar_size = run_smoke_job(job, job_dir, tree, actual, timing)
        elif job['job_kind'] == 'matrix':
            rc, tar_size = run_matrix_job(job, job_dir, tree, actual, timing)
        elif job['job_kind'] == 'run':
            rc, tar_size = run_generic_job(job, job_dir, tree, actual, timing)
        else:
            rc, tar_size = run_capture_or_demo_job(job, job_dir, tree, actual, timing)
    except BaseException:
        err_text = traceback.format_exc()
        sys.stderr.write(err_text)
        sys.stderr.flush()
    finally:
        if tree is not None:
            cleanup_job_tree(tree)
        tmp = done_path.with_suffix('.tmp')
        tmp.write_text(json.dumps({
            'exit_code': rc,
            'tar_size': tar_size,
            'error': err_text,
            'finished_at': time.time(),
        }) + '\n', encoding='utf-8')
        os.replace(tmp, done_path)


if __name__ == '__main__':
    main()
'''

RUNNER_HASH = hashlib.sha256(REMOTE_JOB_RUNNER.encode('utf-8')).hexdigest()[:16]
PID_TEMP_RE = re.compile(r'^_(?:rpc|run_job|setup_cfg)_(\d+)_[^.]+\.(?:py|json)$')


def runner_needs_update(sess):
    return sess.get('runner_hash') != RUNNER_HASH or sess.get('runner_version', 0) < RUNNER_VERSION


def cleanup_session_files(session_name):
    """Best-effort removal of per-session lock files after a session stops or is dropped."""
    for prefix in ('rpc-', 'setup-'):
        try:
            (POOL_DIR / f'{prefix}{session_name}.lock').unlink(missing_ok=True)
        except OSError:
            pass


def prune_stale_pool_files(live_sessions, *, max_temp_age_s=3600):
    """Remove leftover per-session lock files and dead-PID temp files in POOL_DIR."""
    if not POOL_DIR.is_dir():
        return 0
    removed = 0
    now = time.time()
    for entry in POOL_DIR.iterdir():
        if not entry.is_file():
            continue
        name = entry.name
        if name.endswith('.lock') and (name.startswith('rpc-') or name.startswith('setup-')):
            sess_name = name.removeprefix('rpc-').removeprefix('setup-').removesuffix('.lock')
            if sess_name not in live_sessions:
                try:
                    entry.unlink(missing_ok=True)
                    removed += 1
                except OSError:
                    pass
            continue
        match = PID_TEMP_RE.match(name)
        if match:
            pid = int(match.group(1))
            try:
                stale = server.process_started(pid) is None or (now - entry.stat().st_mtime > max_temp_age_s)
            except OSError:
                stale = False
            if stale:
                try:
                    entry.unlink(missing_ok=True)
                    removed += 1
                except OSError:
                    pass
    return removed


# ---------------------------------------------------------------------------
# Colab CLI helpers
# ---------------------------------------------------------------------------

def colab_cli():
    return os.environ.get(CLI_ENV, DEFAULT_CLI)


def colab_cmd(*args):
    cli = colab_cli()
    if os.name == 'nt' and cli.lower().endswith(('.cmd', '.bat')):
        return ['cmd.exe', '/c', cli, *args]
    return [cli, *args]


def _kill_proc_tree(proc):
    """Kill proc and all descendants so a cmd.exe -> colab.exe grandchild never leaves stdout pipes open."""
    if proc.poll() is None:
        if os.name == 'nt':
            subprocess.run(['taskkill', '/PID', str(proc.pid), '/T', '/F'],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
        else:
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
        try:
            proc.kill()
        except OSError:
            pass
    try:
        proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        pass


def cli_attempts(what, run_once):
    """Call ``run_once() -> (rc, result)`` and return ``result``, retrying a CLI that failed to start.

    A launch failure (the process died at start, or could not be created) says nothing about Colab or the
    VM, so it is retried with backoff and finally raised as LocalCliError, never reported as a refusal.
    """
    failure = ''
    for attempt in range(LOCAL_LAUNCH_ATTEMPTS):
        try:
            rc, result = run_once()
            failure = f'exit {rc}' if is_local_launch_failure(rc) else ''
        except OSError as exc:
            failure = repr(exc)
        if not failure:
            return result
        if attempt + 1 < LOCAL_LAUNCH_ATTEMPTS:
            wait_s = LOCAL_LAUNCH_BACKOFF_S[min(attempt, len(LOCAL_LAUNCH_BACKOFF_S) - 1)]
            print(f'[colab-pool] Local Colab CLI failed to start for `{what}` ({failure}); retrying in {wait_s}s',
                  file=sys.stderr, flush=True)
            time.sleep(wait_s)
    raise LocalCliError(f'the local Colab CLI cannot start for `{what}` ({failure}); this is the local process, '
                        f'not a Colab refusal')


def run_colab(*args, capture=False, check=True, env=None, timeout=None):
    cmd = colab_cmd(*args)
    spawn = {} if os.name == 'nt' else {'start_new_session': True}

    def run_once():
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                text=True, encoding='utf-8', errors='replace', env=env, **spawn)
        try:
            out, err = proc.communicate(timeout=timeout)
        except subprocess.TimeoutExpired:
            _kill_proc_tree(proc)
            raise
        out = strip_colab_update_notice(out)
        err = strip_colab_update_notice(err)
        if not capture:
            if out.strip():
                sys.stdout.write(out if out.endswith('\n') else out + '\n')
                sys.stdout.flush()
            if err.strip():
                sys.stderr.write(err if err.endswith('\n') else err + '\n')
                sys.stderr.flush()
            return proc.returncode, subprocess.CompletedProcess(cmd, proc.returncode)
        return proc.returncode, subprocess.CompletedProcess(cmd, proc.returncode, out, err)

    res = cli_attempts(args[0] if args else 'colab', run_once)
    if check and res.returncode != 0:
        raise subprocess.CalledProcessError(res.returncode, cmd, output=res.stdout, stderr=res.stderr)
    return res


def parse_usage(text):
    balance = rate = None
    m_bal = re.search(r'Current balance:\s*([0-9.]+)\s*compute units', text)
    if m_bal:
        balance = float(m_bal.group(1))
    m_rate = re.search(r'Usage rate:\s*([0-9.]+)/hr', text)
    if m_rate:
        rate = float(m_rate.group(1))
    return {'balance': balance, 'rate_per_hr': rate, 'raw': text.strip()}


def get_usage(env=None):
    try:
        res = run_colab('usage', capture=True, check=False, env=env, timeout=60)
        return parse_usage(res.stdout + '\n' + res.stderr)
    except (OSError, subprocess.SubprocessError, LocalCliError) as exc:
        return {'balance': None, 'rate_per_hr': None, 'raw': str(exc)}


def list_sessions(env=None):
    """Query `colab sessions` (with --no-public-api fallback). Returns (ok, raw_text, pool_sessions_by_kind)."""
    check = run_colab('sessions', capture=True, check=False, env=env, timeout=60)
    if check.returncode != 0:
        tunnel_env = {k: v for k, v in (env or os.environ).items() if k != 'COLAB_CLI_PUBLIC_API'}
        check = run_colab('--no-public-api', 'sessions', capture=True, check=False, env=tunnel_env, timeout=60)
    raw = (check.stdout + '\n' + check.stderr).strip()
    found = {}
    for m in SESSION_NAME_RE.finditer(raw):
        found.setdefault(m.group(1), []).append(m.group(0))
    return check.returncode == 0, raw, found


def stop_session(session_name, env=None):
    """Best-effort stop of one session (retries once), verified via `colab sessions`.

    A CLI that cannot start verifies nothing: the result is (False, reason) and callers keep tracking the session.
    """
    res = None
    try:
        for attempt in range(2):
            res = run_colab('stop', '-s', session_name, capture=True, check=False, env=env, timeout=60)
            if res.returncode == 0:
                break
            if attempt == 0:
                time.sleep(2)
        else:
            print(f'WARNING: colab stop -s {session_name} returned {res.returncode}: {(res.stderr or res.stdout).strip()}',
                  file=sys.stderr, flush=True)
        ok, raw, _ = list_sessions(env=env)
    except LocalCliError as exc:
        print(f'WARNING: {exc}; session {session_name} not verified stopped', file=sys.stderr, flush=True)
        return False, str(exc)
    if not ok or session_name in raw:
        print(f'WARNING: session {session_name} could not be verified stopped:\n{raw}', file=sys.stderr, flush=True)
        return False, raw
    return True, raw


def exec_snippet(session_name, code, *, timeout=60, env=None, stream=False):
    """Execute a small Python snippet on a session via `colab exec -f <tmp>` and return (rc, stdout, parsed_json)."""
    POOL_DIR.mkdir(parents=True, exist_ok=True)
    tmp = POOL_DIR / f'_rpc_{os.getpid()}_{secrets.token_hex(4)}.py'
    tmp.write_text(code, encoding='utf-8')
    try:
        if stream:
            cmd = colab_cmd('exec', '-s', session_name, '--timeout', str(timeout), '-f', str(tmp))

            def stream_once():
                proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                        text=True, encoding='utf-8', errors='replace', env=env)
                lines = []
                parsed = None
                skip_blank = False
                for line in proc.stdout:
                    if is_colab_update_line(line):
                        skip_blank = True
                        continue
                    if skip_blank and not line.strip():
                        skip_blank = False
                        continue
                    skip_blank = False
                    if line.startswith(JSON_SENTINEL):
                        try:
                            parsed = json.loads(line[len(JSON_SENTINEL):])
                        except ValueError:
                            pass
                    else:
                        sys.stdout.write(line)
                        sys.stdout.flush()
                    lines.append(line)
                    if line.startswith('RuntimeError: Connection was lost'):
                        # The CLI may linger after this traceback (idle limit up to 30 min of billed VM): stop waiting.
                        _kill_proc_tree(proc)
                        proc.wait()
                        return CONNECTION_LOST_RC, (CONNECTION_LOST_RC, ''.join(lines), parsed)
                rc = proc.wait()
                return rc, (rc, ''.join(lines), parsed)

            return cli_attempts('exec', stream_once)
        res = run_colab('exec', '-s', session_name, '--timeout', str(timeout), '-f', str(tmp),
                        capture=True, check=False, env=env, timeout=timeout + 10)
        out = (res.stdout or '') + (('\n' + res.stderr) if res.stderr else '')
        parsed = None
        for line in out.splitlines():
            if line.startswith(JSON_SENTINEL):
                try:
                    parsed = json.loads(line[len(JSON_SENTINEL):])
                except ValueError:
                    pass
        return res.returncode, out, parsed
    finally:
        tmp.unlink(missing_ok=True)


# ---------------------------------------------------------------------------
# Local locks, state, caps, idle timeout
# ---------------------------------------------------------------------------

def git(tree, *command):
    return subprocess.check_output(['git', '-C', str(tree), *command], text=True, encoding='utf-8').strip()


def require_clean_worktree(worktree_arg, purpose='Colab job'):
    cli = Path(colab_cli())
    if not cli.is_file():
        raise ColabUnavailableError(f'Colab CLI wrapper not found: {cli} (override with {CLI_ENV})')
    source = server.ROOT if worktree_arg is None else worktree_arg.resolve(strict=True)
    if git(source, 'status', '--porcelain'):
        raise RuntimeError(f'Worktree {source} has uncommitted changes; commit them before running {purpose}.')
    return source


def vm_cap(kind):
    env_key = f'MCY_COLAB_CAP_{kind.upper()}'
    raw = os.environ.get(env_key)
    val = int(raw) if raw is not None else DEFAULT_CAPS[kind]
    if val < 1:
        raise ValueError(f'{env_key} must be >= 1')
    return val


def max_vms(kind):
    env_key = f'MCY_COLAB_MAX_VMS_{kind.upper()}'
    raw = os.environ.get(env_key)
    val = int(raw) if raw is not None else DEFAULT_MAX_VMS[kind]
    if val < 1:
        raise ValueError(f'{env_key} must be >= 1')
    return val


def capture_cap(kind):
    env_key = f'MCY_COLAB_CAPTURE_CAP_{kind.upper()}'
    raw = os.environ.get(env_key)
    val = int(raw) if raw is not None else DEFAULT_CAPTURE_CAP[kind]
    if val < 1:
        raise ValueError(f'{env_key} must be >= 1')
    return val


def demo_cap(kind):
    env_key = f'MCY_COLAB_DEMO_CAP_{kind.upper()}'
    raw = os.environ.get(env_key)
    val = int(raw) if raw is not None else DEFAULT_DEMO_CAP[kind]
    if val < 1:
        raise ValueError(f'{env_key} must be >= 1')
    return val


def slots_per_vm(kind, job_kind):
    """Maximum concurrent jobs of ``job_kind`` one VM of ``kind`` can run."""
    weight = min(JOB_WEIGHTS[job_kind], vm_cap(kind))
    by_weight = vm_cap(kind) // weight
    if job_kind == 'capture':
        return max(1, min(by_weight, capture_cap(kind)))
    if job_kind == 'demo':
        return max(1, min(by_weight, demo_cap(kind)))
    return max(1, by_weight)


def idle_seconds(kind):
    specific = os.environ.get(f'MCY_COLAB_IDLE_{kind.upper()}_MIN')
    generic = os.environ.get('MCY_COLAB_IDLE_MINUTES')
    raw = specific if specific is not None else generic
    mins = float(raw) if raw is not None else DEFAULT_IDLE_MINUTES[kind]
    if mins <= 0:
        raise ValueError('Idle timeout minutes must be > 0')
    return mins * 60.0


def _thread_lock_for(path):
    key = str(Path(path).resolve())
    with _LOCAL_LOCKS_GUARD:
        lock = _LOCAL_LOCKS.get(key)
        if lock is None:
            lock = threading.RLock()
            _LOCAL_LOCKS[key] = lock
        return lock


@contextmanager
def file_lock(path, blocking=True, poll=0.2):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    tlock = _thread_lock_for(path)
    if not tlock.acquire(blocking=blocking):
        yield False
        return
    try:
        with path.open('a+b') as fh:
            while True:
                try:
                    if os.name == 'nt':
                        fh.seek(0)
                        msvcrt.locking(fh.fileno(), msvcrt.LK_NBLCK, 1)
                    else:
                        fcntl.flock(fh.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
                    break
                except (PermissionError, BlockingIOError, OSError):
                    if not blocking:
                        yield False
                        return
                    time.sleep(poll)
            try:
                yield True
            finally:
                if os.name == 'nt':
                    fh.seek(0)
                    try:
                        msvcrt.locking(fh.fileno(), msvcrt.LK_UNLCK, 1)
                    except OSError:
                        pass
                else:
                    fcntl.flock(fh.fileno(), fcntl.LOCK_UN)
    finally:
        tlock.release()


def empty_state():
    return {'version': STATE_VERSION, 'sessions': {}, 'active_jobs': {}, 'waiters': {}, 'watchdog': None,
            'stamps': {}, 'alloc': {}}


def load_state():
    if not STATE_PATH.is_file():
        return empty_state()
    try:
        data = json.loads(STATE_PATH.read_text(encoding='utf-8'))
    except (OSError, ValueError):
        return empty_state()
    if data.get('version') != STATE_VERSION:
        # An older pool's records are not ours to reinterpret; the live sessions are re-adopted or stopped via probes.
        return empty_state()
    for key, default in empty_state().items():
        data.setdefault(key, default)
    return data


def save_state(state):
    POOL_DIR.mkdir(parents=True, exist_ok=True)
    state['version'] = STATE_VERSION
    tmp = STATE_PATH.with_name(f'state.{os.getpid()}.{secrets.token_hex(4)}.tmp')
    tmp.write_text(json.dumps(state, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    for attempt in range(6):
        try:
            os.replace(tmp, STATE_PATH)
            return
        except PermissionError:
            if attempt == 5:
                raise
            time.sleep(0.02 * (attempt + 1))


def reap_dead_entries(state):
    """Drop active_jobs and waiters whose local caller PID has exited. Returns orphaned remote jobs."""
    now = time.time()
    orphans = []
    changed = False
    for job_id, row in list(state['active_jobs'].items()):
        if server.process_started(row['pid']) != row['started']:
            orphans.append((row['session'], row['kind'], row.get('remote_pid'), job_id))
            del state['active_jobs'][job_id]
            changed = True
    for wid, row in list(state['waiters'].items()):
        if server.process_started(row['pid']) != row['started']:
            del state['waiters'][wid]
            changed = True
    # Update idle_since for every ready session with zero active jobs.
    for name, sess in state['sessions'].items():
        if not sess.get('ready'):
            continue
        busy = any(j['session'] == name for j in state['active_jobs'].values())
        if not busy:
            if sess.get('idle_since') is None:
                sess['idle_since'] = now
                changed = True
        elif sess.get('idle_since') is not None:
            sess['idle_since'] = None
            changed = True
    return orphans, changed


def stamp_due(key, interval):
    """True, and the stamp is taken, when no local caller did ``key`` within ``interval`` seconds.

    The stamps live in state.json, so every waiter and watchdog on this PC shares one CLI rate per key.
    """
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        now = time.time()
        if now - state['stamps'].get(key, 0) < interval:
            return False
        state['stamps'] = {k: t for k, t in state['stamps'].items() if now - t < 3600}
        state['stamps'][key] = now
        save_state(state)
        return True


def trusted(sess):
    """True when the pool verified ``sess`` within its idle limit: it is claimed from state without a CLI probe.

    Verification is a probe, a finished job or a successful job poll. The watchdog stops an idle VM at the
    same age, so a record older than this is the only kind that needs a probe.
    """
    limit_s = float(sess.get('idle_limit_s') or idle_seconds(sess['kind']))
    return time.time() - sess.get('last_verified_at', 0) < limit_s


def sessions_of(state, kind):
    return {name: sess for name, sess in state['sessions'].items() if sess.get('kind') == kind}


def session_weight(state, name):
    return sum(JOB_WEIGHTS.get(j['job_kind'], 1) for j in state['active_jobs'].values() if j.get('session') == name)


def session_captures(state, name):
    return sum(1 for j in state['active_jobs'].values()
               if j.get('session') == name and j['job_kind'] == 'capture')


def session_demos(state, name):
    return sum(1 for j in state['active_jobs'].values()
               if j.get('session') == name and j['job_kind'] == 'demo')


def next_display_index(state, name):
    """Lowest unused Xvfb display index (0 -> :99, 1 -> :100, ...) among active visual jobs on ``name``."""
    used = {
        int(j.get('display_index', 0))
        for j in state['active_jobs'].values()
        if j.get('session') == name and j['job_kind'] in ('capture', 'demo')
    }
    idx = 0
    while idx in used:
        idx += 1
    return idx


def vm_free_slots(state, sess, job_kind):
    """How many more jobs of ``job_kind`` ``sess`` can accept right now."""
    if not sess.get('ready'):
        return 0
    kind = sess['kind']
    weight = min(JOB_WEIGHTS[job_kind], vm_cap(kind))
    rem_weight = vm_cap(kind) - session_weight(state, sess['name'])
    if rem_weight < weight:
        return 0
    by_weight = rem_weight // weight
    if job_kind == 'capture':
        if sess.get('capture_busy_until', 0) > time.time():
            return 0
        return max(0, min(by_weight, capture_cap(kind) - session_captures(state, sess['name'])))
    if job_kind == 'demo':
        return max(0, min(by_weight, demo_cap(kind) - session_demos(state, sess['name'])))
    return max(0, by_weight)


def can_take(state, sess, job_kind):
    """True if ``sess`` has room for one more job of ``job_kind``."""
    return vm_free_slots(state, sess, job_kind) > 0


def free_slots(state, kind, job_kind):
    """Total free ``job_kind`` slots across all ready VMs of ``kind`` right now."""
    return sum(vm_free_slots(state, sess, job_kind) for sess in sessions_of(state, kind).values())


def waiter_rank(state, kind, wait_id):
    """How many earlier waiters of ``kind`` are still queued for a slot (one that is building a VM is not)."""
    key = (state['waiters'][wait_id]['since'], wait_id)
    return sum(1 for wid, w in state['waiters'].items()
               if w['kind'] == kind and not w.get('allocating') and (w['since'], wid) < key)


def kill_remote_job(session_name, kind, remote_pid, job_id, env=None, keep_job_dir=False):
    """Best-effort kill of an orphaned/interrupted job on the VM and cleanup of its job dir.

    ``keep_job_dir`` leaves a finished job's archive on the VM after a failed download so it can still be fetched
    by hand while that VM stays warm.
    """
    cleanup = '' if keep_job_dir else 'shutil.rmtree(job_dir, ignore_errors=True)\n'
    code = (
        'import json, os, shutil, signal, subprocess\n'
        f'pid = {remote_pid!r}\n'
        f'job_dir = "/content/jobs/{job_id}"\n'
        'if pid:\n'
        '    try:\n'
        '        os.killpg(int(pid), signal.SIGKILL)\n'
        '    except OSError:\n'
        '        try:\n'
        '            os.kill(int(pid), signal.SIGKILL)\n'
        '        except OSError:\n'
        '            pass\n'
        'tree = job_dir + "/tree"\n'
        'if os.path.exists(tree):\n'
        '    subprocess.run(["git", "-C", "/content/repo", "worktree", "remove", "--force", tree], capture_output=True)\n'
        + cleanup +
        f'print({JSON_SENTINEL!r} + json.dumps({{"killed": pid, "job_id": {job_id!r}}}))\n'
    )
    for attempt in (1, 2):
        try:
            with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                rc, _, _ = exec_snippet(session_name, code, timeout=45, env=env)
            if rc == 0:
                return
        except Exception:
            pass
        if attempt == 1:
            time.sleep(3)
    print(f'[colab-pool] Could not confirm remote job {job_id} was killed; its capture lock keeps this VM busy '
          f'until the lock is released', file=sys.stderr, flush=True)


def cleanup_orphans(orphans, env=None):
    for session_name, kind, remote_pid, job_id in orphans:
        if session_name:
            kill_remote_job(session_name, kind, remote_pid, job_id, env=env)


# ---------------------------------------------------------------------------
# Detached local idle watchdog
# ---------------------------------------------------------------------------

def watchdog_alive(state):
    wd = state.get('watchdog')
    if not wd:
        return False
    return server.process_started(wd['pid']) == wd['started']


def ensure_watchdog():
    """Start the detached idle-stop watchdog if not running, and warn loudly if it does not come up."""
    with file_lock(POOL_LOCK_PATH):
        if watchdog_alive(load_state()):
            return
    _spawn_watchdog()
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        time.sleep(0.5)
        with file_lock(POOL_LOCK_PATH):
            if watchdog_alive(load_state()):
                return
    print('WARNING: the idle watchdog did not start; run `colab_pool.py status` and `colab_pool.py stop` '
          'yourself or the warm VM keeps billing.', file=sys.stderr, flush=True)


def _spawn_watchdog():
    """Launch the watchdog process detached from the caller.

    On Windows, spawns via WMI Win32_Process.Create (hidden window) so the watchdog lives
    outside any caller's KILL_ON_JOB_CLOSE Job Object (common in agent/CI tool runners),
    falling back to DETACHED_PROCESS + CREATE_BREAKAWAY_FROM_JOB if WMI is unavailable.
    """
    POOL_DIR.mkdir(parents=True, exist_ok=True)
    script = str(Path(__file__).resolve())
    # The state directory travels on the command line: a WMI-created process inherits the provider's
    # environment, so an isolated test pool must not rely on MCY_COLAB_POOL_DIR being passed through.
    cmd = [sys.executable, '-u', script, '_watchdog', '--pool-dir', str(POOL_DIR)]
    if os.name == 'nt':
        cmdline = subprocess.list2cmdline(cmd)
        ps_quote = lambda s: "'" + s.replace("'", "''") + "'"
        ps_cmd = (
            f'$si = New-CimInstance -ClassName Win32_ProcessStartup -Property @{{ ShowWindow = [uint16]0 }} -ClientOnly; '
            f'$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{{ '
            f'CommandLine = {ps_quote(cmdline)}; CurrentDirectory = {ps_quote(str(server.COMMON))}; '
            f'ProcessStartupInformation = $si }}; '
            'if ($r.ReturnValue -ne 0) { exit $r.ReturnValue }'
        )
        res = subprocess.run(['powershell.exe', '-NoProfile', '-Command', ps_cmd],
                             stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                             check=False, timeout=20)
        if res.returncode == 0:
            return
        env = dict(os.environ, PYTHONUTF8='1', PYTHONUNBUFFERED='1')
        base_flags = (
            subprocess.DETACHED_PROCESS
            | subprocess.CREATE_NEW_PROCESS_GROUP
            | subprocess.CREATE_NO_WINDOW
        )
        CREATE_BREAKAWAY_FROM_JOB = 0x01000000
        with WATCHDOG_LOG_PATH.open('ab') as log:
            try:
                subprocess.Popen(cmd, cwd=server.COMMON, stdin=subprocess.DEVNULL,
                                 stdout=log, stderr=subprocess.STDOUT, close_fds=True,
                                 env=env, creationflags=base_flags | CREATE_BREAKAWAY_FROM_JOB)
            except OSError:
                subprocess.Popen(cmd, cwd=server.COMMON, stdin=subprocess.DEVNULL,
                                 stdout=log, stderr=subprocess.STDOUT, close_fds=True,
                                 env=env, creationflags=base_flags)
    else:
        env = dict(os.environ, PYTHONUTF8='1', PYTHONUNBUFFERED='1')
        with WATCHDOG_LOG_PATH.open('ab') as log:
            subprocess.Popen(cmd, cwd=server.COMMON, stdin=subprocess.DEVNULL,
                             stdout=log, stderr=subprocess.STDOUT, close_fds=True,
                             env=env, start_new_session=True)


def watchdog_log(msg):
    ts = time.strftime('%Y-%m-%d %H:%M:%S')
    line = f'[{ts}] [watchdog] {msg}\n'
    try:
        POOL_DIR.mkdir(parents=True, exist_ok=True)
        with WATCHDOG_LOG_PATH.open('a', encoding='utf-8') as fh:
            fh.write(line)
    except OSError:
        pass


def stop_reason(state, kind, sess):
    """Why a tracked session must be stopped now (caller holds the setup lock), else None."""
    now = time.time()
    if not sess.get('ready'):
        return 'abandoned setup' if now - sess.get('created_at', now) > 60 else None
    if any(j['session'] == sess['name'] for j in state['active_jobs'].values()) or any(w['kind'] == kind for w in state['waiters'].values()):
        return None
    if sess.get('idle_since') is None:
        return None
    idle_for = now - sess['idle_since']
    limit_s = float(sess.get('idle_limit_s') or idle_seconds(kind))
    return f'idle {idle_for:.0f}s >= {limit_s:.0f}s' if idle_for >= limit_s else None


def stop_if_due(kind, name):
    """Stop session ``name`` if it is still idle/abandoned, skipping VMs that are being set up right now."""
    cleanup = False
    with file_lock(POOL_DIR / f'setup-{name}.lock', blocking=False) as got:
        if not got:  # this VM is in the middle of its one-time setup; look again next tick
            return
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            sess = state['sessions'].get(name)
            reason = stop_reason(state, kind, sess) if sess and sess.get('kind') == kind else None
            if reason is None:
                return
            del state['sessions'][name]
            save_state(state)
        watchdog_log(f'stopping {kind} session {name} ({reason})')
        try:
            ok, raw = stop_session(name)
        except Exception as exc:  # e.g. the CLI call timed out
            ok, raw = False, repr(exc)
        watchdog_log(f'stopped {name}: verified={ok}; sessions={raw.splitlines()[0] if raw else "empty"}')
        if not ok:  # keep tracking it as an abandoned VM so the next tick retries the stop
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                state['sessions'].setdefault(name, {'name': name, 'kind': kind, 'ready': False,
                                                    'created_at': 0, 'idle_since': None})
                save_state(state)
        cleanup = ok
    if cleanup:
        cleanup_session_files(name)


def watchdog_tick():
    """One pass: reap dead callers, stop due sessions. Returns (pool still has work, shortest idle limit in s)."""
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        orphans, changed = reap_dead_entries(state)
        if changed:
            save_state(state)
    if orphans:
        watchdog_log(f'reaping {len(orphans)} orphaned remote job(s)')
        cleanup_orphans(orphans)
    for name, sess in list(state['sessions'].items()):
        stop_if_due(sess['kind'], name)
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
    prune_stale_pool_files(set(state['sessions']))
    busy = bool(state['sessions'] or state['active_jobs'] or state['waiters'])
    limits = [float(s.get('idle_limit_s') or idle_seconds(s['kind'])) for s in state['sessions'].values()]
    return busy, min(limits or [idle_seconds('highmem'), idle_seconds('l4')])


def run_watchdog():
    """Detached background loop: reaps dead callers, stops idle sessions after N min, exits when the pool is empty."""
    with file_lock(WATCHDOG_LOCK_PATH, blocking=False) as acquired:
        if not acquired:
            return 0
        pid = os.getpid()
        started = server.process_started(pid)
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            state['watchdog'] = {'pid': pid, 'started': started, 'since': time.time()}
            save_state(state)
        watchdog_log(f'started pid={pid} (idle timeouts: highmem={idle_seconds("highmem"):.0f}s, l4={idle_seconds("l4"):.0f}s)')
        empty_ticks = 0
        try:
            while True:
                limit_s = 60.0
                try:
                    busy, limit_s = watchdog_tick()
                except Exception as exc:  # a hung or failing Colab CLI call must never end the watchdog while a VM may bill
                    watchdog_log(f'tick failed, will retry: {exc!r}')
                    busy = True
                empty_ticks = 0 if busy else empty_ticks + 1
                if empty_ticks >= 2:
                    watchdog_log('no active sessions or waiters; exiting cleanly')
                    return 0
                # Sleep shorter when an idle timeout is small (e.g. during tests).
                time.sleep(min(10.0, max(2.0, limit_s / 6.0)))
        finally:
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                if state.get('watchdog') and state['watchdog'].get('pid') == pid:
                    state['watchdog'] = None
                    save_state(state)


def cmd_watchdog(args):
    if args.pool_dir:
        configure_pool_dir(args.pool_dir)
    return run_watchdog()


# ---------------------------------------------------------------------------
# Session probing, allocation, and ensure(kind)
# ---------------------------------------------------------------------------

def probe_session(session_name, kind, env=None):
    """Probe a session for readiness.

    Returns ``('ready', ready.json dict)`` when it answers with a matching POOL_VERSION,
    ``('unready', None)`` when it answers but has no usable ready.json, and
    ``('unreachable', None)`` when no answer arrived (slow CLI, dropped websocket).
    Raises LocalCliError when the local CLI cannot start: that is no answer about the VM at all.
    """
    code = (
        'import json\n'
        'from pathlib import Path\n'
        'p = Path("/content/pool/ready.json")\n'
        'data = json.loads(p.read_text(encoding="utf-8")) if p.is_file() else None\n'
        'seed_ok = Path("/content/repo/.local/experimental-map/museum-seed/level.dat").is_file()\n'
        f'print({JSON_SENTINEL!r} + json.dumps({{"ready": data, "seed_ok": seed_ok}}))\n'
    )
    answered = False
    for attempt in range(2):
        try:
            with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                rc, _, parsed = exec_snippet(session_name, code, timeout=30, env=env)
            if rc == 0 and isinstance(parsed, dict):
                answered = True
                if isinstance(parsed.get('ready'), dict) and parsed['ready'].get('pool_version') == POOL_VERSION:
                    parsed['ready']['seed_ok'] = bool(parsed.get('seed_ok'))
                    return 'ready', parsed['ready']
                break
        except LocalCliError:
            raise
        except Exception:
            pass
        if attempt == 0:
            time.sleep(3)
    return ('unready' if answered else 'unreachable'), None


def _short_error_line(text, fallback=''):
    lines = [ln.strip() for ln in (text or '').splitlines() if ln.strip()]
    return lines[-1] if lines else fallback


def allocate_vm(kind, session_name, env=None):
    """Call `colab new` for the reserved ``session_name``; fail fast on explicit capacity/session refusals."""
    last_err = ''
    for attempt in range(1, ALLOC_ATTEMPTS + 1):
        print(f'[colab-pool] Allocating {kind} VM ({session_name}, attempt {attempt}/{ALLOC_ATTEMPTS})...', flush=True)
        try:
            res = run_colab('new', '-s', session_name, *MACHINES[kind], capture=True, check=False, env=env, timeout=300)
            combined = ((res.stdout or '') + '\n' + (res.stderr or '')).strip()
            rc = res.returncode
        except LocalCliError as exc:
            raise AllocationNotStarted(str(exc)) from exc
        except subprocess.TimeoutExpired:
            combined = 'colab new timed out after 300s'
            rc = 124
        if rc == 0:
            if combined:
                for line in combined.splitlines()[-5:]:
                    print(f'  {line}', flush=True)
            return session_name
        last_err = combined or f'exit {rc}'
        short = _short_error_line(last_err, f'exit {rc}')
        refused = is_allocation_refusal(last_err)
        # Clean up any partial assignment only if Colab actually listed it (skip noisy stop on clean refusals).
        ok_s, raw_s, _ = list_sessions(env=env)
        existed = (not ok_s) or (session_name in raw_s)
        if existed:
            stop_session(session_name, env=env)
        if refused:
            # Explicit capacity / active-session refusal: retrying immediately in 10s/20s only spams Colab.
            if not existed:
                raise AllocationNotCreated(short)
            raise AllocationRefusedError(short)
        print(f'[colab-pool] Allocation attempt {attempt}/{ALLOC_ATTEMPTS} failed: {short}',
              file=sys.stderr, flush=True)
        if attempt < ALLOC_ATTEMPTS:
            wait_s = ALLOC_BACKOFF_S[min(attempt - 1, len(ALLOC_BACKOFF_S) - 1)]
            print(f'[colab-pool] Retrying {kind} allocation in {wait_s}s...', flush=True)
            time.sleep(wait_s)
    raise ColabUnavailableError(f'Failed to allocate Colab {kind} VM after {ALLOC_ATTEMPTS} attempts: {_short_error_line(last_err)}')


def _upload_with_retry(session_name, local_path, remote_path, env=None, timeout=120):
    for attempt in range(1, UPLOAD_ATTEMPTS + 1):
        try:
            run_colab('upload', '-s', session_name, str(local_path), remote_path, env=env, timeout=timeout)
            return
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            if attempt >= UPLOAD_ATTEMPTS:
                raise
            wait_s = UPLOAD_RETRY_BACKOFF_S[min(attempt - 1, len(UPLOAD_RETRY_BACKOFF_S) - 1)]
            print(f'[colab-pool] Upload of {Path(local_path).name} failed (try {attempt}/{UPLOAD_ATTEMPTS}); retrying in {wait_s}s...',
                  file=sys.stderr, flush=True)
            time.sleep(wait_s)


def upload_file(session_name, local_path, remote_path, env=None, timeout=120):
    """Upload a local file, splitting files above UPLOAD_CHUNK_BYTES into 4 MB parts with retries.

    Returns (remote_parts, sha256_hex): remote_parts is empty when uploaded directly to remote_path.
    """
    local_path = Path(local_path)
    h = hashlib.sha256()
    with local_path.open('rb') as fh:
        while True:
            buf = fh.read(1048576)
            if not buf:
                break
            h.update(buf)
    digest = h.hexdigest()
    size = local_path.stat().st_size
    if size <= UPLOAD_CHUNK_BYTES:
        _upload_with_retry(session_name, local_path, remote_path, env=env, timeout=timeout)
        return [], digest

    part_count = (size + UPLOAD_CHUNK_BYTES - 1) // UPLOAD_CHUNK_BYTES
    print(f'[colab-pool] Uploading {local_path.name} ({size / (1024 * 1024):.1f} MB) in {part_count} chunks...',
          file=sys.stderr, flush=True)
    remote_parts = []
    with local_path.open('rb') as src:
        for idx in range(part_count):
            chunk = src.read(UPLOAD_CHUNK_BYTES)
            part_local = local_path.with_name(f'{local_path.name}.part{idx:03d}')
            part_remote = f'{remote_path}.part{idx:03d}'
            try:
                part_local.write_bytes(chunk)
                _upload_with_retry(session_name, part_local, part_remote, env=env, timeout=timeout)
            finally:
                if part_local.exists():
                    part_local.unlink()
            remote_parts.append(part_remote)
    return remote_parts, digest


def upload_pool_scripts(session_name, env=None):
    """Upload run_job.py to /content/pool/run_job.py on the VM."""
    POOL_DIR.mkdir(parents=True, exist_ok=True)
    tmp_runner = POOL_DIR / f'_run_job_{os.getpid()}_{secrets.token_hex(4)}.py'
    tmp_runner.write_text(REMOTE_JOB_RUNNER, encoding='utf-8')
    try:
        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
            run_colab('upload', '-s', session_name, str(tmp_runner), '/content/_pool_run_job.py', env=env, timeout=120)
            rc, out, _ = exec_snippet(
                session_name,
                'import os, shutil; os.makedirs("/content/pool", exist_ok=True); '
                'shutil.move("/content/_pool_run_job.py", "/content/pool/run_job.py"); '
                f'print({JSON_SENTINEL!r} + "{{\\"ok\\": true}}")\n',
                timeout=60, env=env,
            )
            if rc != 0:
                raise ColabUnavailableError(f'Failed to install remote runner: {out}')
    finally:
        tmp_runner.unlink(missing_ok=True)


def select_session(kind, job_kind, env=None, force_probe=False):
    """Return a ready session of ``kind`` with room for a job of ``job_kind``, or None.

    A recently verified record is returned from state.json alone. A stale one is probed through the CLI at
    most once per ``CLI_REFRESH_S`` across all local callers (``force_probe`` skips that limit), and a CLI
    that cannot start proves nothing: None is returned and the record is kept.
    """
    while True:
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            orphans, changed = reap_dead_entries(state)
            if changed:
                save_state(state)
            candidates = sorted(
                (s for s in sessions_of(state, kind).values() if can_take(state, s, job_kind)),
                key=lambda s: (not trusted(s), session_weight(state, s['name']), s.get('created_at', 0)),
            )
        if orphans:
            cleanup_orphans(orphans, env=env)
        if not candidates:
            return None
        sess = dict(candidates[0])
        if trusted(sess):
            return sess
        if not force_probe and not stamp_due(f'probe-{sess["name"]}', CLI_REFRESH_S):
            return None
        try:
            probe, ready_info = probe_session(sess['name'], kind, env=env)
            if probe == 'unreachable':
                # `exec` times out while a capture client saturates the VM; a missing listing is the only proof of death.
                ok, raw, _ = list_sessions(env=env)
                if not ok:
                    return None
                if sess['name'] in raw:
                    print(f'[colab-pool] {kind} session {sess["name"]} did not answer a probe but is still listed; '
                          f'keeping it', flush=True)
                    ready_info = {}
                else:
                    probe = 'unready'
        except LocalCliError as exc:
            print(f'[colab-pool] Cannot probe {kind} session {sess["name"]}: {exc}; keeping it', file=sys.stderr, flush=True)
            return None
        if probe != 'ready':
            print(f'[colab-pool] {kind} session {sess["name"]} is gone or unusable; removing stale record', flush=True)
            stop_session(sess['name'], env=env)
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                state['sessions'].pop(sess['name'], None)
                save_state(state)
            cleanup_session_files(sess['name'])
            continue
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            record = state['sessions'].get(sess['name'])
            if record is None:
                continue
            record['last_verified_at'] = time.time()
            record['seed_ok'] = ready_info.get('seed_ok', record.get('seed_ok', False))
            record['idle_limit_s'] = idle_seconds(kind)
            if record.get('idle_since') is not None:
                record['idle_since'] = time.time()
            save_state(state)
        return sess


def least_loaded_session(kind, env=None):
    """Return the ready session of ``kind`` with the fewest active slots, ignoring capacity; None if none."""
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        sessions = sorted((s for s in sessions_of(state, kind).values() if s.get('ready')),
                          key=lambda s: (session_weight(state, s['name']), s.get('created_at', 0)))
    return dict(sessions[0]) if sessions else None


def adopt_live_sessions(kind, env=None, force=False):
    """Track ready live sessions of this pool's prefix; stop pool-prefixed ones that are stale or surplus.

    Returns how many sessions were adopted. Unless ``force``, at most one listing per ``CLI_REFRESH_S`` per
    kind runs across all local callers, so a waiting job loop does not launch the CLI on every pass.
    """
    if not force and not stamp_due(f'adopt-{kind}', CLI_REFRESH_S):
        return 0
    try:
        return _adopt_live_sessions(kind, env)
    except LocalCliError as exc:
        print(f'[colab-pool] Cannot list live {kind} sessions: {exc}', file=sys.stderr, flush=True)
        return 0


def _adopt_live_sessions(kind, env):
    adopted_count = 0
    ok, _, live_by_kind = list_sessions(env=env)
    if not ok:
        return 0
    for stray in live_by_kind.get(kind, []):
        with file_lock(POOL_LOCK_PATH):
            if stray in load_state()['sessions']:
                continue
        probe, ready_info = probe_session(stray, kind, env=env)
        if probe == 'unreachable':
            print(f'[colab-pool] {kind} session {stray} did not answer a probe; leaving it alone', flush=True)
            continue
        if probe == 'unready':
            print(f'[colab-pool] Stopping stale/unready {kind} session {stray}', flush=True)
            stop_session(stray, env=env)
            continue
        adopted = {
            'name': stray,
            'kind': kind,
            'ready': True,
            'created_at': ready_info.get('ready_at', time.time()),
            'setup_s': ready_info.get('timing', {}).get('setup_total_s'),
            'vm_up_s': 0.0,
            'vm': ready_info.get('vm'),
            'gl': ready_info.get('gl'),
            'base_commit': ready_info.get('base_commit'),
            'seed_ok': ready_info.get('seed_ok', False),
            'idle_since': time.time(),
            'idle_limit_s': idle_seconds(kind),
            'last_verified_at': time.time(),
        }
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            adopt = len(sessions_of(state, kind)) < max_vms(kind)
            if adopt:
                state['sessions'][stray] = adopted
                save_state(state)
        if adopt:
            adopted_count += 1
            print(f'[colab-pool] Adopted existing ready {kind} session {stray}', flush=True)
        else:
            print(f'[colab-pool] Stopping surplus live {kind} session {stray} (max {max_vms(kind)} VMs)', flush=True)
            stop_session(stray, env=env)
    return adopted_count


def reserve_session(kind, job_kind=None, wait_id=None):
    """Claim one warm-VM slot of ``kind`` with an unready state record; None at the per-kind maximum.

    With ``wait_id`` (a queued job) it is also the shortage gate: None while an allocation backoff runs,
    while a ready VM has room or a job finishing on it, or while VMs already being built cover every
    queued waiter up to this one. The waiter is then marked as allocating, so those behind it do not wait
    on it for the free slots that appear meanwhile.
    """
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        sessions = sessions_of(state, kind)
        if len(sessions) >= max_vms(kind):
            return None
        if wait_id is not None:
            if state['alloc'].get(kind, {}).get('until', 0) > time.time():
                return None
            building = sum(1 for s in sessions.values() if not s.get('ready') and s.get('builder')
                           and server.process_started(s['builder']['pid']) == s['builder']['started'])
            finishing = any(j.get('finishing') for j in state['active_jobs'].values() if j['kind'] == kind)
            per_vm = slots_per_vm(kind, job_kind) if job_kind else 1
            # Each building VM covers its builder (excluded from waiter_rank) plus max(1, per_vm - 1) queued waiters.
            building_cover = building * max(1, per_vm - 1)
            if finishing or waiter_rank(state, kind, wait_id) < free_slots(state, kind, job_kind) + building_cover:
                return None
            state['waiters'][wait_id]['allocating'] = True
        name = f'{SESSION_PREFIX}-{kind}-{time.strftime("%m%d-%H%M%S")}-{secrets.token_hex(2)}'
        state['sessions'][name] = {
            'name': name,
            'kind': kind,
            'ready': False,
            'created_at': time.time(),
            'idle_since': None,
            'builder': {'pid': os.getpid(), 'started': server.process_started(os.getpid())},
        }
        save_state(state)
    return name

def create_session(kind, session_name, *, seed_path=None, env=None):
    """Allocate the reserved ``session_name`` and run its one-time setup; returns (session record, timings)."""
    t_vm = time.monotonic()
    tmp_cfg = POOL_DIR / f'_setup_cfg_{os.getpid()}_{secrets.token_hex(4)}.json'
    # Start the watchdog before any VM exists: if this caller is killed without cleanup, the unready
    # state record lets the watchdog stop the half-built VM. While this call runs, the per-session
    # setup lock keeps the watchdog from mistaking the half-built VM for an abandoned one.
    ensure_watchdog()
    try:
        with file_lock(POOL_DIR / f'setup-{session_name}.lock'):
            return _build_session(kind, session_name, t_vm, tmp_cfg, seed_path=seed_path, env=env)
    except BaseException:
        with file_lock(POOL_LOCK_PATH):
            stopped = session_name not in load_state()['sessions']
        if stopped:
            cleanup_session_files(session_name)
        raise


def _build_session(kind, session_name, t_vm, tmp_cfg, *, seed_path=None, env=None):
    try:
        allocate_vm(kind, session_name, env=env)
        vm_up_s = round(time.monotonic() - t_vm, 2)
        usage_now = get_usage(env=env)
        print(f'[colab-pool] {kind} VM up in {vm_up_s:.1f}s (session={session_name}, '
              f'rate={usage_now["rate_per_hr"]}/hr, balance={usage_now["balance"]} CU)', flush=True)

        t_setup = time.monotonic()
        tmp_cfg.write_text(json.dumps({
            'kind': kind,
            'repo_url': REPO_URL,
            'pool_version': POOL_VERSION,
        }) + '\n', encoding='utf-8')

        run_colab('upload', '-s', session_name, str(tmp_cfg), '/content/_pool_setup_cfg.json', env=env, timeout=120)
        if seed_path is not None and Path(seed_path).is_file():
            run_colab('upload', '-s', session_name, str(seed_path), '/content/_pool_seed_level.dat', env=env, timeout=120)
        stage_code = (
            'import os, shutil; os.makedirs("/content/pool", exist_ok=True); '
            'src = "/content/_pool_setup_cfg.json"; '
            'shutil.move(src, "/content/pool/setup_cfg.json") if os.path.isfile(src) else None; '
            f'print({JSON_SENTINEL!r} + "{{\\"ok\\": true}}")\n'
        )
        # The first exec on a freshly allocated VM can time out while the runtime is still coming up;
        # the snippet is idempotent, so retry the websocket call before giving up on the VM.
        for stage_try in range(1, SETUP_ATTEMPTS + 1):
            try:
                rc, out, _ = exec_snippet(session_name, stage_code, timeout=120, env=env)
            except subprocess.TimeoutExpired:
                rc, out = 124, 'staging exec timed out'
            if rc == 0:
                break
            if stage_try < SETUP_ATTEMPTS:
                print(f'[colab-pool] Staging the setup config on {session_name} failed (try {stage_try}/{SETUP_ATTEMPTS}, rc={rc}); retrying...',
                      file=sys.stderr, flush=True)
                time.sleep(5)
        if rc != 0:
            raise ColabUnavailableError(f'Failed to stage setup config on {session_name}: {out}')

        # The websocket to the VM sometimes drops during the minutes-long setup. A re-sent cell queues behind
        # a still-running one in the kernel, and the setup script returns at once when ready.json exists.
        for attempt in range(1, SETUP_ATTEMPTS + 1):
            rc, _, ready_info = exec_snippet(session_name, REMOTE_SETUP_SCRIPT, timeout=1800, env=env, stream=True)
            if rc != CONNECTION_LOST_RC:
                break
            print(f'[colab-pool] Setup connection lost (attempt {attempt}/{SETUP_ATTEMPTS})', file=sys.stderr, flush=True)
        if rc != 0 or not isinstance(ready_info, dict):
            raise ColabUnavailableError(f'One-time VM setup failed on {session_name} (rc={rc})')

        for upload_try in range(1, SETUP_ATTEMPTS + 1):  # the first RPC after a long setup can time out on a busy VM
            try:
                upload_pool_scripts(session_name, env=env)
                break
            except subprocess.TimeoutExpired:
                if upload_try == SETUP_ATTEMPTS:
                    raise
                print(f'[colab-pool] Installing the job runner on {session_name} timed out (try {upload_try}/{SETUP_ATTEMPTS}); retrying...',
                      file=sys.stderr, flush=True)
                time.sleep(5)
        setup_s = round(time.monotonic() - t_setup, 2)
        now = time.time()
        sess = {
            'name': session_name,
            'kind': kind,
            'ready': True,
            'runner_version': RUNNER_VERSION,
            'runner_hash': RUNNER_HASH,
            'created_at': now,
            'setup_s': setup_s,
            'vm_up_s': vm_up_s,
            'vm': ready_info.get('vm'),
            'gl': ready_info.get('gl'),
            'base_commit': ready_info.get('base_commit'),
            'setup_timing': ready_info.get('timing'),
            'seed_ok': bool(seed_path is not None and Path(seed_path).is_file()),
            'idle_since': now,
            'idle_limit_s': idle_seconds(kind),
            'last_verified_at': now,
        }
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            state['sessions'][session_name] = sess
            save_state(state)
        ensure_watchdog()
        return sess, {'vm_up_s': vm_up_s, 'setup_s': setup_s, 'setup_timing': ready_info.get('timing')}
    except BaseException as error:
        # Never leave a broken half-set-up VM running.
        with _ignore_sigint():
            # `colab new` never started or was cleanly refused before creation: drop only the reserved record.
            no_vm = isinstance(error, (AllocationNotStarted, AllocationNotCreated))
            stopped = True if no_vm else stop_session(session_name, env=env)[0]
            if stopped:  # else keep the unready record so the watchdog retries the stop
                with file_lock(POOL_LOCK_PATH):
                    state = load_state()
                    state['sessions'].pop(session_name, None)
                    save_state(state)
        raise
    finally:
        tmp_cfg.unlink(missing_ok=True)


def block_allocation(kind, *, local, refused=False):
    """Pause new allocations of ``kind`` for every local caller; returns the consecutive count for this failure class.

    Explicit Colab refusals back off exponentially (``ALLOC_REFUSAL_BACKOFF_S``) instead of retrying every 2 min.
    A CLI that could not start is no refusal: it pauses by ``LOCAL_ALLOC_BACKOFF_S`` toward ``LOCAL_ALLOC_GIVE_UP``.
    """
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        block = state['alloc'].setdefault(kind, {'until': 0, 'fails': 0, 'refusals': 0})
        if local:
            block['fails'] = block.get('fails', 0) + 1
            pause = LOCAL_ALLOC_BACKOFF_S[min(block['fails'] - 1, len(LOCAL_ALLOC_BACKOFF_S) - 1)]
            count = block['fails']
        elif refused:
            block['fails'] = 0
            block['refusals'] = block.get('refusals', 0) + 1
            pause = ALLOC_REFUSAL_BACKOFF_S[min(block['refusals'] - 1, len(ALLOC_REFUSAL_BACKOFF_S) - 1)]
            count = block['refusals']
        else:
            block['fails'] = 0
            block['refusals'] = block.get('refusals', 0)
            pause = ALLOC_FAIL_COOLDOWN_S
            count = 0
        block['until'] = time.time() + pause
        block['pause_s'] = pause
        save_state(state)
        return count


def ready_vm_exists(kind):
    with file_lock(POOL_LOCK_PATH):
        return any(s.get('ready') for s in sessions_of(load_state(), kind).values())


def any_vm_active(kinds):
    """True when at least one session in ``kinds`` is ready or actively being built."""
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        for kind in kinds:
            for s in sessions_of(state, kind).values():
                if s.get('ready'):
                    return True
                b = s.get('builder')
                if b and server.process_started(b['pid']) == b['started']:
                    return True
    return False


def create_vm_if_needed(kind, job_kind, wait_id, *, seed_path=None, env=None, allow_no_ready_refusal=False):
    """Create one more warm VM of ``kind`` for a real shortage (see ``reserve_session``); returns its name or None.

    When Colab refuses a new session while a ready VM of this kind exists (or ``allow_no_ready_refusal`` is set
    for multi-accelerator fallback), the pool records exponential backoff with ONE summary line and returns None.
    A local CLI failure is reported as such and retried after a backoff, never as a refusal.
    """
    adopt_live_sessions(kind, env=env)
    name = reserve_session(kind, job_kind, wait_id)
    if name is None:
        return None
    try:
        create_session(kind, name, seed_path=seed_path, env=env)
    except LocalCliError as error:
        have_ready = ready_vm_exists(kind)
        fails = block_allocation(kind, local=True)
        print(f'[colab-pool] Could not start another {kind} VM: {error} (local failure {fails}/{LOCAL_ALLOC_GIVE_UP}; '
              f'retrying after a pause)', file=sys.stderr, flush=True)
        if not have_ready and fails >= LOCAL_ALLOC_GIVE_UP:
            raise
        return None
    except AllocationRefusedError as error:
        refusals = block_allocation(kind, local=False, refused=True)
        pause = ALLOC_REFUSAL_BACKOFF_S[min(refusals - 1, len(ALLOC_REFUSAL_BACKOFF_S) - 1)]
        have_ready = ready_vm_exists(kind)
        short = _short_error_line(str(error), 'precondition failed')
        if not have_ready and not allow_no_ready_refusal:
            raise
        tail = 'queueing on existing VMs' if have_ready else 'trying fallback accelerator'
        print(f'[colab-pool] {kind} allocation refused (refusal #{refusals}, backoff {pause:.0f}s): {short}; {tail}',
              file=sys.stderr, flush=True)
        return None
    except ColabUnavailableError as error:
        block_allocation(kind, local=False, refused=False)
        if not ready_vm_exists(kind):  # judged now: another caller's VM may have come up during the attempts
            raise
        print(f'[colab-pool] Could not start another {kind} VM ({_short_error_line(str(error))}); '
              f'queueing on existing VMs', file=sys.stderr, flush=True)
        return None
    finally:
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            if wait_id in state['waiters']:
                state['waiters'][wait_id].pop('allocating', None)
                save_state(state)
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        state['alloc'][kind] = {'until': 0, 'fails': 0, 'refusals': 0}
        save_state(state)
    return name


def ensure(kind, *, seed_path=None, env=None, create=True):
    """Ensure a warm ready session of ``kind`` ('highmem' or 'l4') exists and return it.

    When ``create=False``, only reuses an existing live ready session (returns ``(None, False, {})``
    if none is alive, never allocating a new VM). Safe under concurrent callers across worktrees.
    """
    if kind not in MACHINES:
        raise ValueError(f'Unknown machine kind: {kind}')
    env = dict(env or os.environ)
    t_wait = time.monotonic()
    sess = select_session(kind, 'smoke', env=env, force_probe=True)
    if sess is not None:
        ensure_watchdog()
        return sess, False, {'setup_wait_s': round(time.monotonic() - t_wait, 2)}
    adopt_live_sessions(kind, env=env, force=True)
    sess = select_session(kind, 'smoke', env=env, force_probe=True)
    if sess is not None:
        ensure_watchdog()
        return sess, False, {'setup_wait_s': round(time.monotonic() - t_wait, 2)}
    if not create:
        return None, False, {'setup_wait_s': round(time.monotonic() - t_wait, 2)}
    name = reserve_session(kind)
    if name is not None:
        sess, timings = create_session(kind, name, seed_path=seed_path, env=env)
        return sess, True, {'setup_wait_s': round(time.monotonic() - t_wait, 2), **timings}
    sess = select_session(kind, 'smoke', env=env, force_probe=True) or least_loaded_session(kind, env=env)
    if sess is None:
        raise RuntimeError(f'No ready {kind} VM yet and all {max_vms(kind)} are being set up')
    ensure_watchdog()
    return sess, False, {'setup_wait_s': round(time.monotonic() - t_wait, 2)}

# ---------------------------------------------------------------------------
# Machine selection & FIFO job slot queue
# ---------------------------------------------------------------------------

def choose_machine(job_kind, requested_machine):
    """Apply the machine rule: smoke goes to highmem and never takes a GPU slot; capture/demo prefer L4.

    An explicit machine is honoured for every job kind.
    """
    if requested_machine and requested_machine != 'auto':
        if requested_machine not in MACHINES:
            raise ValueError(f'Unknown machine kind: {requested_machine}')
        return requested_machine
    if job_kind in ('capture', 'demo'):
        return 'l4'
    return 'highmem'


def capture_lock_held(session_name, env=None):
    """True when the VM's shared capture lock is held: a capture_museum job is recording there right now.

    The pool's own job records enforce one capture per VM, but a job that outlived its record (a failed kill
    after a timeout) still holds the lock. An unanswerable probe proves nothing and keeps the claim.
    """
    code = (
        'import fcntl, json\n'
        'from pathlib import Path\n'
        'held = False\n'
        'p = Path("/content/repo/.local/captures/capture.lock")\n'
        'if p.is_file():\n'
        '    with p.open("a+b") as fh:\n'
        '        try:\n'
        '            fcntl.flock(fh.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)\n'
        '            fcntl.flock(fh.fileno(), fcntl.LOCK_UN)\n'
        '        except BlockingIOError:\n'
        '            held = True\n'
        f'print({JSON_SENTINEL!r} + json.dumps({{"held": held}}))\n'
    )
    try:
        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
            rc, _, parsed = exec_snippet(session_name, code, timeout=30, env=env)
    except (subprocess.SubprocessError, LocalCliError):
        return False
    return rc == 0 and isinstance(parsed, dict) and bool(parsed.get('held'))


def claim_session(kind, job_kind, job_id, label, env=None):
    """Claim ``job_id`` on a ready VM of ``kind`` that has a free slot; returns the session record or None."""
    sess = select_session(kind, job_kind, env)
    if sess is None:
        return None
    if job_kind == 'capture' and capture_lock_held(sess['name'], env=env):
        # Never start capture_museum behind another capture holding capture.lock.
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            record = state['sessions'].get(sess['name'])
            if record is not None:
                record['capture_busy_until'] = time.time() + CLI_REFRESH_S
                save_state(state)
        print(f'[colab-pool] {kind} session {sess["name"]} is already recording (capture lock held); '
              f'{job_kind} job {job_id} waits for a free VM', flush=True)
        return None
    pid = os.getpid()
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        record = state['sessions'].get(sess['name'])
        if record is None or not can_take(state, record, job_kind):
            return None
        display_index = next_display_index(state, record['name']) if job_kind in ('capture', 'demo') else 0
        state['active_jobs'][job_id] = {
            'job_id': job_id,
            'kind': kind,
            'job_kind': job_kind,
            'weight': min(JOB_WEIGHTS[job_kind], vm_cap(kind)),
            'display_index': display_index,
            'session': record['name'],
            'pid': pid,
            'started': server.process_started(pid),
            'remote_pid': None,
            'label': label,
            'since': time.time(),
        }
        record['idle_since'] = None
        save_state(state)
    claimed = dict(record)
    claimed['display_index'] = display_index
    return claimed


def acquire_job_slot(kind, job_kind, job_id, label, *, seed_path=None, env=None):
    """Wait until a VM of ``kind`` has room for this job, then claim it in state.json.

    The wait loop reads state.json only: a waiter whose turn has come (as many earlier waiters as free ready
    slots) claims a ready VM at once, and the CLI runs only on the rate-limited paths (adopt, probe of a stale
    record, allocation). A new warm VM is started only for a real shortage and while fewer than
    ``max_vms(kind)`` are tracked; with the maximum reached the job waits FIFO for a slot.
    """
    pid = os.getpid()
    wait_id = f'wait-{pid}-{secrets.token_hex(4)}'
    since = time.time()
    announced = False
    new_sessions = set()
    try:
        while True:
            orphans = []
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                orphans, changed = reap_dead_entries(state)
                if wait_id not in state['waiters']:
                    state['waiters'][wait_id] = {
                        'kind': kind,
                        'job_kind': job_kind,
                        'pid': pid,
                        'started': server.process_started(pid),
                        'label': label,
                        'since': since,
                    }
                    changed = True
                if changed:
                    save_state(state)
                rank = waiter_rank(state, kind, wait_id)
                free = free_slots(state, kind, job_kind)
                busy = ', '.join(
                    f'{name}:{session_weight(state, name)}/{vm_cap(kind)}'
                    for name in sessions_of(state, kind)
                ) or 'none'
            if orphans:
                cleanup_orphans(orphans)
            if rank < free:
                sess = claim_session(kind, job_kind, job_id, label, env=env)
                if sess is not None:
                    with file_lock(POOL_LOCK_PATH):
                        state = load_state()
                        if state['waiters'].pop(wait_id, None) is not None:
                            save_state(state)
                    sess['was_cold'] = sess['name'] in new_sessions
                    return sess
            else:
                new_name = create_vm_if_needed(kind, job_kind, wait_id, seed_path=seed_path, env=env)
                if new_name:
                    new_sessions.add(new_name)
                    continue
            if not announced:
                print(f'[colab-pool] Waiting for a {kind} slot (VMs {busy}, max {max_vms(kind)}; '
                      f'{rank} waiter(s) ahead)...', flush=True)
                announced = True
            time.sleep(3)
    except BaseException:
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            state['waiters'].pop(wait_id, None)
            save_state(state)
        raise


def acquire_job_slot_auto(job_kind, job_id, label, *, seed_path=None, env=None):
    """Acquire a visual job slot with automatic accelerator fallback: ``l4 -> t4``, queueing on any warm GPU
    when both are capped/refused, and falling back to ``highmem`` (CPU llvmpipe) only if zero GPU VMs exist."""
    pid = os.getpid()
    wait_id = f'wait-{pid}-{secrets.token_hex(4)}'
    since = time.time()
    announced = False
    new_sessions = set()
    try:
        while True:
            orphans = []
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                orphans, changed = reap_dead_entries(state)
                if wait_id not in state['waiters']:
                    state['waiters'][wait_id] = {
                        'kind': DEMO_FALLBACK_ORDER[0],
                        'job_kind': job_kind,
                        'pid': pid,
                        'started': server.process_started(pid),
                        'label': label,
                        'since': since,
                    }
                    changed = True
                if changed:
                    save_state(state)
                free_by_kind = {k: free_slots(state, k, job_kind) for k in DEMO_FALLBACK_ORDER}
                now = time.time()
                alloc_paused = {k: state['alloc'].get(k, {}).get('until', 0) > now for k in DEMO_FALLBACK_ORDER}
                counts = {k: len(sessions_of(state, k)) for k in DEMO_FALLBACK_ORDER}
                busy = ', '.join(
                    f'{name}:{session_weight(state, name)}/{vm_cap(k)}'
                    for k in DEMO_FALLBACK_ORDER for name in sessions_of(state, k)
                ) or 'none'
            if orphans:
                cleanup_orphans(orphans)

            # 1. Prefer any ready GPU with a free slot right now (l4 before t4).
            for cand in DEMO_FALLBACK_ORDER:
                if free_by_kind[cand] > 0:
                    sess = claim_session(cand, job_kind, job_id, label, env=env)
                    if sess is not None:
                        with file_lock(POOL_LOCK_PATH):
                            state = load_state()
                            if state['waiters'].pop(wait_id, None) is not None:
                                save_state(state)
                        sess['was_cold'] = sess['name'] in new_sessions
                        return sess

            # 2. Try allocating a new GPU VM across fallback order (l4 -> t4).
            created = None
            for cand in DEMO_FALLBACK_ORDER:
                with file_lock(POOL_LOCK_PATH):
                    state = load_state()
                    if wait_id in state['waiters']:
                        state['waiters'][wait_id]['kind'] = cand
                        save_state(state)
                new_name = create_vm_if_needed(
                    cand, job_kind, wait_id, seed_path=seed_path, env=env, allow_no_ready_refusal=True,
                )
                if new_name:
                    new_sessions.add(new_name)
                    created = new_name
                    break
            if created:
                continue

            # 3. If zero GPU VMs are ready/building AND every GPU accelerator is in refusal backoff, fall back to highmem.
            with file_lock(POOL_LOCK_PATH):
                state = load_state()
                now = time.time()
                all_refused = all(state['alloc'].get(k, {}).get('until', 0) > now for k in DEMO_FALLBACK_ORDER)
            if all_refused and not any_vm_active(DEMO_FALLBACK_ORDER):
                print(f'[colab-pool] All GPU accelerators ({", ".join(DEMO_FALLBACK_ORDER)}) refused with no active '
                      f'GPU VM; falling back to highmem (CPU llvmpipe)', file=sys.stderr, flush=True)
                with file_lock(POOL_LOCK_PATH):
                    state = load_state()
                    state['waiters'].pop(wait_id, None)
                    save_state(state)
                return acquire_job_slot('highmem', job_kind, job_id, label, seed_path=seed_path, env=env)

            if not announced:
                print(f'[colab-pool] Waiting for a GPU slot (VMs {busy}; '
                      f'counts={counts}, paused={alloc_paused})...', flush=True)
                announced = True
            time.sleep(3)
    except BaseException:
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            state['waiters'].pop(wait_id, None)
            save_state(state)
        raise


def update_job(job_id, **fields):
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        if job_id in state['active_jobs']:
            state['active_jobs'][job_id].update(fields)
            save_state(state)


def mark_verified(session_name):
    """Record that ``session_name`` just answered a job's RPC, so the next waiter claims it without a probe."""
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        sess = state['sessions'].get(session_name)
        if sess is not None:
            sess['last_verified_at'] = time.time()
            save_state(state)


def release_job_slot(job_id, verified):
    """Free the job's slot. ``verified`` is true when the job ran to done.json on the VM; a job that failed
    first leaves the VM unverified, so the next claim probes it instead of trusting the record."""
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        row = state['active_jobs'].pop(job_id, None)
        if row is not None:
            sess = state['sessions'].get(row['session'])
            if sess is not None:
                sess['last_verified_at'] = time.time() if verified else 0
                if sess.get('ready') and not any(j['session'] == row['session'] for j in state['active_jobs'].values()):
                    sess['idle_since'] = time.time()
        save_state(state)
    ensure_watchdog()

# ---------------------------------------------------------------------------
# Main pooled job execution
# ---------------------------------------------------------------------------

# Remote side of the chunked download: hash the file and split everything above one chunk into parts beside it.
# Tests execute the same source against a local file.
DOWNLOAD_SPLIT_SOURCE = r'''
import glob, hashlib, json, os


def split_for_download(src, chunk_bytes):
    base = os.path.basename(src)
    for stale in glob.glob(glob.escape(src) + '.part*'):
        os.remove(stale)
    whole = hashlib.sha256()
    parts = []
    size = 0
    with open(src, 'rb') as fh:
        while True:
            data = fh.read(chunk_bytes)
            if not data:
                break
            whole.update(data)
            size += len(data)
            name = '%s.part%03d' % (base, len(parts))
            with open(os.path.join(os.path.dirname(src), name), 'wb') as out:
                out.write(data)
            parts.append({'name': name, 'size': len(data), 'sha256': hashlib.sha256(data).hexdigest()})
    if len(parts) == 1:
        os.remove(os.path.join(os.path.dirname(src), parts[0]['name']))
        parts[0]['name'] = base
    return {'path': src, 'size': size, 'sha256': whole.hexdigest(), 'parts': parts}
'''

_READ_BLOCK = 1 << 20


def _sha256_file(path):
    digest = hashlib.sha256()
    with Path(path).open('rb') as fh:
        for block in iter(lambda: fh.read(_READ_BLOCK), b''):
            digest.update(block)
    return digest.hexdigest()


def download_chunk_timeout(part_bytes, measured_bps):
    """Per-chunk ``colab download`` timeout from the chunk size and this job's measured throughput."""
    rate = measured_bps or DOWNLOAD_START_BPS
    return max(DOWNLOAD_MIN_TIMEOUT_S, DOWNLOAD_SLOWDOWN * part_bytes / rate)


def download_heartbeat(session_name, env=None):
    """Run one trivial cell so a long file-only transfer does not look idle to Colab."""
    try:
        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
            exec_snippet(session_name, f'print({JSON_SENTINEL!r} + "{{\\"alive\\": true}}")\n',
                         timeout=POLL_TIMEOUT_S, env=env)
    except (subprocess.SubprocessError, LocalCliError):
        pass  # the next chunk still proves the VM; a failed heartbeat must not end a working transfer


def _remove_remote_parts(session_name, remote_path, names, env=None):
    if not names:
        return
    code = (
        'import json, os\n'
        f'for name in {names!r}:\n'
        f'    try:\n'
        f'        os.remove(os.path.join(os.path.dirname({str(remote_path)!r}), name))\n'
        '    except OSError:\n'
        '        pass\n'
        f'print({JSON_SENTINEL!r} + "{{\\"cleaned\\": true}}")\n'
    )
    try:
        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
            exec_snippet(session_name, code, timeout=30, env=env)
    except (subprocess.SubprocessError, LocalCliError):
        pass  # the job dir is removed after a successful download anyway


def download_remote_file(session_name, remote_path, local_path, env=None):
    """Download ``remote_path`` chunk by chunk, verifying each chunk and the joined file.

    Returns transfer stats ``{'bytes', 'parts', 'seconds', 'bps'}``, or None after DOWNLOAD_ATTEMPTS per chunk.
    The remote is left untouched apart from the temporary parts, which are removed after the join verifies.
    """
    with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
        rc, out, manifest = exec_snippet(
            session_name,
            DOWNLOAD_SPLIT_SOURCE
            + f'\nprint({JSON_SENTINEL!r} + json.dumps(split_for_download({str(remote_path)!r}, {DOWNLOAD_CHUNK_BYTES})))\n',
            timeout=300, env=env)
    if rc != 0 or not isinstance(manifest, dict):
        print(f'[colab-pool] Could not prepare {remote_path} for download (rc={rc}): {out.strip()[-300:]}',
              file=sys.stderr, flush=True)
        return None
    local_path = Path(local_path)
    local_path.parent.mkdir(parents=True, exist_ok=True)
    parts = manifest['parts']
    remote_dir = Path(remote_path).parent.as_posix()
    started = time.monotonic()
    last_exec = started
    transferred = 0
    measured_bps = None
    held = []
    for index, part in enumerate(parts):
        part_path = local_path.with_name(f'{local_path.name}.part{index:03d}')
        timeout = download_chunk_timeout(part['size'], measured_bps)
        for attempt in range(1, DOWNLOAD_ATTEMPTS + 1):
            part_path.unlink(missing_ok=True)
            try:
                with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                    res = run_colab('download', '-s', session_name, f'{remote_dir}/{part["name"]}',
                                    str(part_path), capture=True, check=False, env=env, timeout=timeout)
                rc, cli_out = res.returncode, (res.stdout or '') + (res.stderr or '')
            except subprocess.TimeoutExpired:
                rc, cli_out = 124, 'timed out'
            if rc == 0 and part_path.is_file() and _sha256_file(part_path) == part['sha256']:
                transferred += part['size']
                measured_bps = max(transferred / max(time.monotonic() - started, 1e-6), 1.0)
                held.append(part_path)
                if time.monotonic() - last_exec >= DOWNLOAD_HEARTBEAT_S:
                    download_heartbeat(session_name, env=env)
                    last_exec = time.monotonic()
                break
            part_path.unlink(missing_ok=True)
            if attempt < DOWNLOAD_ATTEMPTS:
                wait_s = DOWNLOAD_RETRY_BACKOFF_S[min(attempt - 1, len(DOWNLOAD_RETRY_BACKOFF_S) - 1)]
                print(f'[colab-pool] Chunk {index + 1}/{len(parts)} of {Path(remote_path).name} failed '
                      f'(rc={rc}); retrying in {wait_s}s (timeout was {timeout:.0f}s): {cli_out.strip()[-200:]}',
                      file=sys.stderr, flush=True)
                time.sleep(wait_s)
        else:
            print(f'[colab-pool] Could not download chunk {index + 1}/{len(parts)} of {remote_path} '
                  f'after {DOWNLOAD_ATTEMPTS} attempts: {cli_out.strip()[-300:]}', file=sys.stderr, flush=True)
            for held_path in held:
                held_path.unlink(missing_ok=True)
            return None
    digest = hashlib.sha256()
    with local_path.open('wb') as out:
        for held_path in held:
            with held_path.open('rb') as fh:
                for block in iter(lambda: fh.read(_READ_BLOCK), b''):
                    digest.update(block)
                    out.write(block)
    for held_path in held:
        held_path.unlink(missing_ok=True)
    if local_path.stat().st_size != manifest['size'] or digest.hexdigest() != manifest['sha256']:
        local_path.unlink(missing_ok=True)
        print(f'[colab-pool] Downloaded {remote_path} failed its size/sha256 check', file=sys.stderr, flush=True)
        return None
    _remove_remote_parts(session_name, remote_path, [p['name'] for p in parts if p['name'] != Path(remote_path).name],
                         env=env)
    seconds = max(round(time.monotonic() - started, 2), 0.01)
    stats = {'bytes': manifest['size'], 'parts': len(parts), 'seconds': seconds,
             'bps': round(manifest['size'] / seconds)}
    print(f'[colab-pool] Downloaded {manifest["size"] / 1e6:.1f} MB in {seconds:.1f}s '
          f'({stats["bps"] / 1e6:.2f} MB/s, {len(parts)} chunk(s))', flush=True)
    return stats


def download_finished_demos(session_name, job_id, names, scratch_dir, extract_to, downloaded,
                            env=None, on_downloaded=None):
    """Download every topic the VM packed as finished; each tar extracts to ``previews/<topic>/``.
    Invokes ``on_downloaded(topic, target_dir)`` immediately after each scene lands."""
    target = Path(extract_to) if extract_to is not None else Path(scratch_dir)
    for name in names:
        if name in downloaded:
            continue
        local_tar = Path(scratch_dir) / f'_{name}'
        try:
            stats = download_remote_file(session_name, f'/content/jobs/{job_id}/partial/{name}', local_tar, env=env)
        except (subprocess.SubprocessError, LocalCliError):
            continue
        if stats is None:
            continue
        target.mkdir(parents=True, exist_ok=True)
        with tarfile.open(local_tar, 'r:gz') as tar:
            tar.extractall(target, filter='data')
        local_tar.unlink(missing_ok=True)
        downloaded.add(name)
        print(f'[colab-pool] Downloaded finished demo {name} -> {target}', flush=True)
        if on_downloaded is not None:
            topic = name[:-7] if name.endswith('.tar.gz') else Path(name).stem
            try:
                on_downloaded(topic, target)
            except Exception as exc:
                print(f'[colab-pool] Incremental demo callback failed for {topic}: {exc!r}',
                      file=sys.stderr, flush=True)


def select_bundle_bases(source, commit):
    """Choose the newest ancestor commit(s) already on GitHub (``origin/*``) to base the bundle on.

    Returns ``(origin_main, merge_base_main, ahead_count, base_commits, base_refs)`` where ``base_refs``
    entries are ``{'ref': 'refs/heads/...', 'sha': '<tip>', 'base': '<base>'}``.
    """
    origin_main = git(source, 'rev-parse', 'origin/main')
    merge_base = git(source, 'merge-base', 'origin/main', commit)
    ahead_count = int(git(
        source, 'rev-list', '--count', commit,
        '--not', '--exclude=refs/remotes/origin/HEAD', '--remotes=origin',
    ))

    def _ref_for(sha):
        raw = git(source, 'for-each-ref', f'--contains={sha}', '--format=%(objectname) %(refname)', 'refs/remotes/origin')
        cands = []
        for line in raw.splitlines():
            parts = line.split()
            if len(parts) == 2 and parts[1].startswith('refs/remotes/origin/') and parts[1] != 'refs/remotes/origin/HEAD':
                cands.append((parts[0], parts[1]))
        if not cands:
            return None
        cands.sort(key=lambda item: (item[1] != 'refs/remotes/origin/main', item[0] != sha, item[1]))
        tip, remote_ref = cands[0]
        branch = remote_ref.removeprefix('refs/remotes/origin/')
        return {'ref': f'refs/heads/{branch}', 'sha': tip, 'base': sha}

    base_commits = []
    base_refs = []
    if ahead_count == 0:
        if commit != merge_base:
            chosen = _ref_for(commit)
            if chosen:
                base_commits.append(commit)
                base_refs.append(chosen)
    else:
        boundary = git(
            source, 'rev-list', '--boundary', '--topo-order', commit,
            '--not', '--exclude=refs/remotes/origin/HEAD', '--remotes=origin',
        )
        seen = set()
        for line in boundary.splitlines():
            if not line.startswith('-'):
                continue
            sha = line[1:].strip()
            if not sha or sha in seen:
                continue
            seen.add(sha)
            chosen = _ref_for(sha)
            if chosen:
                base_commits.append(sha)
                base_refs.append(chosen)
    return origin_main, merge_base, ahead_count, base_commits, base_refs


def run_pooled_job(source, job_kind, requested_machine, job_payload, stage_dir, *,
                   extract_to=None, seed_path=None, timeout=1800, label='Colab job',
                   on_demo_downloaded=None, extra_uploads=None):
    """Run a smoke, matrix, run, capture, or demo job on the warm Colab pool.

    Handles machine selection (with GPU fallback when requested_machine == 'auto'), one-time VM setup
    (or warm reuse), FIFO slot queueing, minimal origin-based git bundle upload, detached parallel execution
    with live log streaming, incremental demo download + callback, artifact download, remote cleanup, and watchdog handoff.
    """
    commit = git(source, 'rev-parse', 'HEAD')
    origin_main, merge_base, ahead_count, base_commits, base_refs = select_bundle_bases(source, commit)

    stage_dir = Path(stage_dir)
    stage_dir.mkdir(parents=True, exist_ok=True)
    job_id = f'job-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(3)}'
    bundle_path = stage_dir / '_changes.bundle'
    job_path = stage_dir / '_job.json'
    tar_path = stage_dir / '_download.tar.gz'

    has_bundle = ahead_count > 0
    if has_bundle:
        bundle_cmd = ['git', '-C', str(source), 'bundle', 'create', str(bundle_path), 'HEAD']
        if base_commits:
            bundle_cmd += ['--not', *base_commits]
        subprocess.run(bundle_cmd, check=True, capture_output=True, text=True)

    t_total_start = time.monotonic()
    env = dict(os.environ)
    usage_before = get_usage(env=env)
    usage_during = None
    usage_after = None
    timings = {}

    visual_auto = job_kind in ('capture', 'demo') and (not requested_machine or requested_machine == 'auto')
    t_ensure = time.monotonic()
    with _transport_phase(f'ensuring a Colab VM for {label}'):
        if visual_auto:
            sess = acquire_job_slot_auto(job_kind, job_id, label, seed_path=seed_path, env=env)
            kind = sess['kind']
        else:
            kind = choose_machine(job_kind, requested_machine)
            sess = acquire_job_slot(kind, job_kind, job_id, label, seed_path=seed_path, env=env)
    timings['ensure_s'] = round(time.monotonic() - t_ensure, 2)
    session_name = sess['name']
    display_index = int(sess.pop('display_index', 0))
    was_cold = bool(sess.pop('was_cold', False))
    if was_cold:
        timings.update({key: sess.get(key) for key in ('vm_up_s', 'setup_s', 'setup_timing') if sess.get(key) is not None})

    full_job = {
        'job_id': job_id,
        'job_kind': job_kind,
        'repo_url': REPO_URL,
        'commit': commit,
        'origin_main': origin_main,
        'merge_base': merge_base,
        'base_commits': base_commits,
        'base_refs': base_refs,
        'has_bundle': has_bundle,
        'vm_cap': vm_cap(kind),
        'display_index': display_index,
        **job_payload,
    }
    job_path.write_text(json.dumps(full_job, indent=2) + '\n', encoding='utf-8')

    print(f'{label}: commit={commit[:9]} (ahead={ahead_count}) machine={kind} '
          f'session={session_name} ({("COLD" if was_cold else "WARM")}, disp=:{99 + display_index}) job={job_id}',
          flush=True)
    timings['queue_wait_s'] = round(timings['ensure_s'], 2)

    remote_pid = None
    job_finished = False
    keep_remote_job = False
    exec_rc = 1
    download_ok = False
    t_job_start = time.monotonic()

    try:
        # 0. Upgrade /content/pool/run_job.py in place on warm VMs created with an older runner script.
        if runner_needs_update(sess) and not was_cold:
            upload_pool_scripts(session_name, env=env)
            with file_lock(POOL_LOCK_PATH):
                st = load_state()
                if session_name in st['sessions']:
                    st['sessions'][session_name]['runner_version'] = RUNNER_VERSION
                    st['sessions'][session_name]['runner_hash'] = RUNNER_HASH
                    save_state(st)

        # 1. Upload job files + launch detached remote runner under brief per-session RPC lock
        t_up = time.monotonic()
        need_seed = bool(seed_path and Path(seed_path).is_file() and not sess.get('seed_ok'))
        remote_tmp_job = f'/content/_pool_{job_id}_job.json'
        remote_tmp_bundle = f'/content/_pool_{job_id}_changes.bundle'
        remote_tmp_seed = f'/content/_pool_{job_id}_level.dat'

        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
            upload_file(session_name, job_path, remote_tmp_job, env=env, timeout=120)
            bundle_parts, bundle_sha = ([], '')
            if has_bundle:
                bundle_parts, bundle_sha = upload_file(session_name, bundle_path, remote_tmp_bundle, env=env, timeout=120)
            if need_seed:
                upload_file(session_name, seed_path, remote_tmp_seed, env=env, timeout=120)
            extra_manifest = []
            for local_extra, remote_name in (extra_uploads or {}).items():
                remote_tmp_extra = f'/content/_pool_{job_id}_{remote_name}'
                parts, sha = upload_file(session_name, local_extra, remote_tmp_extra, env=env, timeout=120)
                extra_manifest.append({'tmp': remote_tmp_extra, 'dst': remote_name, 'parts': parts, 'sha': sha})

            launch_code = (
                'import hashlib, json, os, shutil, subprocess, sys\n'
                f'job_dir = "/content/jobs/{job_id}"\n'
                'os.makedirs(job_dir, exist_ok=True)\n'
                'pid_file = job_dir + "/pid.txt"\n'
                'def place_file(tmp_path, dst_path, parts, expected_sha):\n'
                '    if parts and not os.path.isfile(dst_path):\n'
                '        h = hashlib.sha256()\n'
                '        with open(dst_path, "wb") as out_f:\n'
                '            for part in parts:\n'
                '                with open(part, "rb") as in_f:\n'
                '                    while True:\n'
                '                        buf = in_f.read(1048576)\n'
                '                        if not buf: break\n'
                '                        h.update(buf)\n'
                '                        out_f.write(buf)\n'
                '        if h.hexdigest() != expected_sha:\n'
                '            os.remove(dst_path)\n'
                '            raise RuntimeError(f"Uploaded {dst_path} sha256 mismatch: got {h.hexdigest()}, expected {expected_sha}")\n'
                '        for part in parts:\n'
                '            os.remove(part)\n'
                '    elif os.path.isfile(tmp_path):\n'
                '        shutil.move(tmp_path, dst_path)\n'
                'if os.path.isfile(pid_file):\n'
                '    pid = int(open(pid_file).read().strip())\n'
                'else:\n'
                f'    if os.path.isfile({remote_tmp_job!r}): shutil.move({remote_tmp_job!r}, job_dir + "/job.json")\n'
                f'    place_file({remote_tmp_bundle!r}, job_dir + "/changes.bundle", {bundle_parts!r}, {bundle_sha!r})\n'
                f'    for item in {extra_manifest!r}:\n'
                '        place_file(item["tmp"], job_dir + "/" + item["dst"], item["parts"], item["sha"])\n'
                f'    if os.path.isfile({remote_tmp_seed!r}): shutil.move({remote_tmp_seed!r}, job_dir + "/level.dat")\n'
                '    log_fh = open(job_dir + "/driver.log", "wb")\n'
                '    proc = subprocess.Popen([sys.executable, "-u", "/content/pool/run_job.py", job_dir], '
                'stdin=subprocess.DEVNULL, stdout=log_fh, stderr=subprocess.STDOUT, start_new_session=True, close_fds=True)\n'
                '    log_fh.close()\n'
                '    pid = proc.pid\n'
                '    open(pid_file, "w").write(str(pid))\n'
                f'print({JSON_SENTINEL!r} + json.dumps({{"pid": pid}}))\n'
            )
            rc, out, parsed = 1, '', None
            for launch_try in range(1, 4):
                try:
                    rc, out, parsed = exec_snippet(session_name, launch_code, timeout=15, env=env)
                except subprocess.TimeoutExpired:
                    rc, out, parsed = 124, 'launch timed out after 25s', None
                if rc == 0 and isinstance(parsed, dict) and parsed.get('pid'):
                    break
                if launch_try < 3:
                    print(f'[colab-pool] Launch RPC hiccup ({launch_try}/3, rc={rc}); retrying...', file=sys.stderr, flush=True)
                    time.sleep(3)
            if rc != 0 or not isinstance(parsed, dict) or not parsed.get('pid'):
                raise ColabUnavailableError(f'Failed to launch remote job {job_id} on {session_name} (rc={rc}): {out}')
            remote_pid = int(parsed['pid'])
        timings['upload_and_launch_s'] = round(time.monotonic() - t_up, 2)
        update_job(job_id, remote_pid=remote_pid)
        if need_seed:
            with file_lock(POOL_LOCK_PATH):
                st = load_state()
                if session_name in st['sessions']:
                    st['sessions'][session_name]['seed_ok'] = True
                    save_state(st)

        usage_during = get_usage(env=env)

        # 2. Poll detached remote job: stream driver.log incrementally until done.json appears. A demo's clock
        # starts at its first recording, not at launch: checkout, runtime upgrade, GL setup and compile must not
        # eat its budget. Finished scenes are downloaded and published incrementally as they appear.
        t_exec = time.monotonic()
        offset = 0
        recording_started = None
        recording_probe = ''  # the chunk tail, so a marker split across two polls is still found
        deadline = t_exec + (RECORDING_WAIT_S if job_kind == 'demo' else timeout)
        downloaded_partials = set()
        hiccup_credit = 0.0
        done_info = None
        poll_failures = 0
        verified_at = t_exec
        while True:
            if time.monotonic() > deadline:
                if job_kind == 'demo' and recording_started is None:
                    raise TimeoutError(f'Remote demo {job_id} did not start recording within {RECORDING_WAIT_S:.0f}s on {session_name}')
                if job_kind == 'run':
                    raise TimeoutError(f'Remote run {job_id} exceeded {timeout:.0f}s on {session_name}')
                raise TimeoutError(f'Remote job {job_id} recorded for over {timeout:.0f}s on {session_name}; '
                                   f'finished scenes were downloaded')
            attempt_started = time.monotonic()
            poll_code = (
                'import base64, json, os\n'
                'from pathlib import Path\n'
                f'job_dir = Path("/content/jobs/{job_id}")\n'
                f'offset = {offset}\n'
                'log_path = job_dir / "driver.log"\n'
                'chunk = b""\n'
                'if log_path.is_file():\n'
                '    with log_path.open("rb") as fh:\n'
                '        fh.seek(offset)\n'
                '        chunk = fh.read(131072)\n'
                '        offset += len(chunk)\n'
                'done_path = job_dir / "done.json"\n'
                'done = json.loads(done_path.read_text(encoding="utf-8")) if done_path.is_file() else None\n'
                'partial_dir = job_dir / "partial"\n'
                'partial = sorted(p.name for p in partial_dir.glob("*.tar.gz")) if partial_dir.is_dir() else []\n'
                'newest = 0.0\n'
                'for root, dirs, files in os.walk(job_dir / "captures"):\n'
                '    dirs[:] = [d for d in dirs if d != "instance"]\n'
                '    for name in files:\n'
                '        try:\n'
                '            newest = max(newest, os.stat(os.path.join(root, name)).st_mtime)\n'
                '        except OSError:\n'
                '            pass\n'
                'for log in (job_dir / "captures").glob("*/instance/logs/latest.log"):\n'
                '    newest = max(newest, log.stat().st_mtime)\n'
                'import time\n'
                'idle = time.time() - newest if newest else None\n'
                'alive = False\n'
                'try:\n'
                f'    os.kill({remote_pid}, 0)\n'
                f'    _, _, rest = Path("/proc/{remote_pid}/stat").read_text(encoding="utf-8").rpartition(")")\n'
                '    alive = bool(rest) and rest.split()[0] != "Z"\n'
                'except OSError:\n'
                '    alive = False\n'
                f'print({JSON_SENTINEL!r} + json.dumps({{"offset": offset, "b64": base64.b64encode(chunk).decode("ascii"), "done": done, "alive": alive, "partial": partial, "idle_s": idle}}))\n'
            )
            try:
                with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                    rc, out, parsed = exec_snippet(session_name, poll_code, timeout=POLL_TIMEOUT_S, env=env)
            except subprocess.TimeoutExpired:
                rc, out, parsed = 124, f'poll timed out after {POLL_TIMEOUT_S:.0f}s', None
            except LocalCliError as exc:
                rc, out, parsed = 125, str(exc), None
            if rc != 0 or not isinstance(parsed, dict):
                poll_failures += 1
                # On persistent hiccups (4+), verify the VM is still listed before continuing or failing fast.
                if poll_failures >= 4:
                    try:
                        ok_s, raw_s, _ = list_sessions(env=env)
                    except LocalCliError:
                        ok_s, raw_s = False, ''
                    if ok_s and session_name not in raw_s:
                        raise RuntimeError(f'Session {session_name} disappeared while running {job_id} (poll {poll_failures}, rc={rc})')
                if poll_failures >= POLL_MAX_FAILURES:
                    raise RuntimeError(f'Lost connection polling {job_id} on {session_name} after {poll_failures} tries (rc={rc}): {out[:400]}')
                backoff_s = POLL_FAIL_BACKOFF_S[min(poll_failures - 1, len(POLL_FAIL_BACKOFF_S) - 1)]
                print(f'[colab-pool] Poll hiccup ({poll_failures}/{POLL_MAX_FAILURES}, rc={rc}); retrying in {backoff_s}s (not counted as job time)...',
                      file=sys.stderr, flush=True)
                # Credit the hiccup back, but only up to HICCUP_CREDIT_S in total: a VM whose polls keep failing
                # must still run into the job's hard upper bound instead of billing for ever.
                credit = min(time.monotonic() - attempt_started + backoff_s, HICCUP_CREDIT_S - hiccup_credit)
                hiccup_credit += credit
                deadline += max(credit, 0.0)
                time.sleep(backoff_s)
                continue
            poll_failures = 0
            if time.monotonic() - verified_at > CLI_REFRESH_S:
                mark_verified(session_name)
                verified_at = time.monotonic()
            raw_chunk = base64.b64decode(parsed.get('b64', ''))
            if raw_chunk:
                text = raw_chunk.decode('utf-8', errors='replace')
                sys.stdout.write(text)
                sys.stdout.flush()
                if job_kind == 'demo' and recording_started is None:
                    probe = recording_probe + text
                    if 'Recording started' in probe or 'Capture output: ' in probe:
                        recording_started = time.monotonic()
                        deadline = recording_started + timeout
                        timings['recording_wait_s'] = round(recording_started - t_exec, 2)
                    recording_probe = probe[-64:]
            offset = int(parsed.get('offset', offset))
            idle_s = parsed.get('idle_s')
            if (job_kind == 'demo' and recording_started is not None and parsed.get('done') is None
                    and idle_s is not None and idle_s > DEMO_STALL_S):
                raise TimeoutError(f'Remote job {job_id} stalled: nothing recorded for {idle_s:.0f}s on {session_name}; '
                                   f'finished scenes were downloaded')
            got_partial = False
            if job_kind == 'demo' and parsed.get('partial'):
                before_n = len(downloaded_partials)
                download_finished_demos(session_name, job_id, parsed['partial'], stage_dir, extract_to,
                                        downloaded_partials, env=env, on_downloaded=on_demo_downloaded)
                got_partial = len(downloaded_partials) > before_n
            if parsed.get('done') is not None:
                # Drain any trailing bytes written right before done.json.
                if len(raw_chunk) == 131072:
                    continue
                done_info = parsed['done']
                job_finished = True
                update_job(job_id, finishing=True)  # its slot frees within moments: no new VM for a waiter
                break
            if not parsed.get('alive'):
                raise RuntimeError(f'Remote job {job_id} (pid={remote_pid}) exited unexpectedly without writing done.json')
            time.sleep(POLL_SLEEP_ACTIVE_S if (raw_chunk or got_partial) else POLL_SLEEP_IDLE_S)

        timings['exec_s'] = round(time.monotonic() - t_exec, 2)
        exec_rc = int(done_info.get('exit_code', 1))
        if done_info.get('error'):
            raise RuntimeError(f'Remote job {job_id} raised an exception:\n{done_info["error"]}')

        # 3. Download result tarball, then remove /content/jobs/<job_id> on VM. The job dir is kept until the
        # download succeeded, so a failed final download can still recover its finished scenes in the finally.
        # The job stays in active_jobs while this runs, so the watchdog never idle-stops its VM mid-transfer.
        t_dl = time.monotonic()
        try:
            dl_stats = download_remote_file(session_name, f'/content/jobs/{job_id}/download.tar.gz', tar_path, env=env)
        except Exception as exc:  # the CLI itself broke while preparing or fetching the archive
            converted = transport_error(exc, 'downloading the result')
            if converted is None or converted is exc:
                raise
            job_finished = False  # the finally fetches the packed scenes and keeps the VM-side job dir
            keep_remote_job = True
            raise converted from exc
        timings['download_s'] = round(time.monotonic() - t_dl, 2)
        if dl_stats:
            timings['download_bytes'] = dl_stats['bytes']

        if dl_stats is not None and tar_path.is_file():
            download_ok = True
            target = Path(extract_to) if extract_to is not None else stage_dir
            target.mkdir(parents=True, exist_ok=True)
            with tarfile.open(tar_path, 'r:gz') as tar:
                tar.extractall(target, filter='data')
            with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                try:
                    exec_snippet(
                        session_name,
                        f'import json, shutil; shutil.rmtree("/content/jobs/{job_id}", ignore_errors=True); '
                        f'print({JSON_SENTINEL!r} + "{{\\"cleaned\\": true}}")\n',
                        timeout=15, env=env,
                    )
                except subprocess.TimeoutExpired:
                    pass
        else:
            job_finished = False  # the finally fetches the packed scenes and keeps the VM-side job dir
            keep_remote_job = True
            raise ColabUnavailableError(f'Download failed for {job_id} after chunked retries; its archive is kept on '
                                        f'{session_name} until that VM idle-stops')

        usage_after = get_usage(env=env)
        if usage_after.get('rate_per_hr'):
            usage_during = usage_after
        timings['job_active_s'] = round(time.monotonic() - t_job_start, 2)
    except Exception as exc:
        # Before the launch recorded a pid, no remote job exists: a broken Colab transport there is "Colab
        # unavailable", so the caller may fall back to a local run. After it, the failure stays what it is.
        converted = transport_error(exc, 'uploading and launching the job') if remote_pid is None else None
        if converted is None or converted is exc:
            raise
        raise converted from exc
    finally:
        if not job_finished and remote_pid is not None:
            if job_kind == 'demo':
                # Timeout/failure/poll-loss/interrupt: rescue every scene packed on the VM (and check if done.json landed).
                try:
                    rescue_code = (
                        'import json\n'
                        'from pathlib import Path\n'
                        f'j = Path("/content/jobs/{job_id}")\n'
                        'p = j / "partial"\n'
                        'partial = sorted(x.name for x in p.glob("*.tar.gz")) if p.is_dir() else []\n'
                        f'print({JSON_SENTINEL!r} + json.dumps({{"partial": partial}}))\n'
                    )
                    rescued = None
                    for probe_try in range(1, RESCUE_DOWNLOAD_ATTEMPTS + 1):
                        with file_lock(POOL_DIR / f'rpc-{session_name}.lock'):
                            rc, _, rescued = exec_snippet(session_name, rescue_code, timeout=POLL_TIMEOUT_S, env=env)
                        if rc == 0 and isinstance(rescued, dict):
                            break
                        if probe_try < RESCUE_DOWNLOAD_ATTEMPTS:
                            time.sleep(5)
                    if isinstance(rescued, dict):
                        names = rescued.get('partial') or ()
                        for attempt in range(1, RESCUE_DOWNLOAD_ATTEMPTS + 1):
                            download_finished_demos(session_name, job_id, names, stage_dir, extract_to,
                                                    downloaded_partials, env=env, on_downloaded=on_demo_downloaded)
                            if all(name in downloaded_partials for name in names):
                                break
                            if attempt < RESCUE_DOWNLOAD_ATTEMPTS:
                                time.sleep(5)
                        missing = [name for name in names if name not in downloaded_partials]
                        if missing:
                            keep_remote_job = True
                            print(f'[colab-pool] Finished scenes {missing} could not be downloaded from {job_id}; '
                                  f'the job dir is kept on {session_name} until that VM idle-stops',
                                  file=sys.stderr, flush=True)
                except Exception as exc:  # the VM may be unreachable; the incremental downloads already landed
                    print(f'[colab-pool] Could not fetch finished scenes from {job_id} before stopping it: {exc!r}',
                          file=sys.stderr, flush=True)
            with _ignore_sigint():
                kill_remote_job(session_name, kind, remote_pid, job_id, env=env, keep_job_dir=keep_remote_job)
        release_job_slot(job_id, job_finished)
        for temp in (bundle_path, job_path, tar_path):
            temp.unlink(missing_ok=True)

    timings['total_wall_s'] = round(time.monotonic() - t_total_start, 2)
    cu_delta = (round(usage_before['balance'] - usage_after['balance'], 4)
                if usage_before['balance'] is not None and usage_after and usage_after['balance'] is not None else None)
    active_for_est = timings['total_wall_s'] if was_cold else timings.get('job_active_s', timings['total_wall_s'])
    cu_est = (round(usage_during['rate_per_hr'] * (active_for_est / 3600.0), 4)
              if usage_during and usage_during['rate_per_hr'] is not None else None)

    return {
        'commit': commit,
        'ahead_count': ahead_count,
        'source': str(source),
        'machine': kind,
        'session': session_name,
        'job_id': job_id,
        'was_cold': was_cold,
        'kept_warm': True,
        'idle_stop_min': round(idle_seconds(kind) / 60.0, 2),
        'local_timings': timings,
        'usage_before': usage_before,
        'usage_during': usage_during,
        'usage_after': usage_after,
        'cu_spent_delta': cu_delta,
        'cu_spent_est': cu_est,
        'exec_rc': exec_rc,
        'download_ok': download_ok,
    }


# ---------------------------------------------------------------------------
# Pool CLI: status, stop, ensure, _watchdog
# ---------------------------------------------------------------------------

def cmd_status(_args):
    with file_lock(POOL_LOCK_PATH):
        state = load_state()
        orphans, changed = reap_dead_entries(state)
        if changed:
            save_state(state)
    if orphans:
        cleanup_orphans(orphans)

    now = time.time()
    print(f'Colab pool state ({STATE_PATH}):')
    print('  slots per VM: ' + ' '.join(f'{k}={vm_cap(k)}' for k in sorted(MACHINES))
          + ' (weights: smoke=1, capture/demo=2)')
    print('  max warm VMs: ' + ' '.join(f'{k}={max_vms(k)}' for k in sorted(MACHINES))
          + '; demo per VM: ' + ' '.join(f'{k}={demo_cap(k)}' for k in sorted(MACHINES))
          + '; capture per VM: ' + ' '.join(f'{k}={capture_cap(k)}' for k in sorted(MACHINES)))
    print('  idle auto-stop: ' + ', '.join(f'{k}={idle_seconds(k) / 60:.1f} min' for k in sorted(MACHINES)))
    wd = state.get('watchdog')
    wd_str = f'running pid={wd["pid"]}' if watchdog_alive(state) else 'not running'
    print(f'  watchdog: {wd_str}')

    if not state['sessions']:
        print('  tracked sessions: none')
    else:
        print('  tracked sessions:')
        for kind in sorted(MACHINES):
            for name, sess in sorted(sessions_of(state, kind).items()):
                limit_s = float(sess.get('idle_limit_s') or idle_seconds(kind))
                idle = (f'idle {now - sess["idle_since"]:.0f}s / {limit_s:.0f}s'
                        if sess.get('idle_since') is not None else 'busy')
                print(f'    {kind:<8} {name}  ready={sess.get("ready")}  '
                      f'slots={session_weight(state, name)}/{vm_cap(kind)}  '
                      f'demo={session_demos(state, name)}/{demo_cap(kind)}  '
                      f'capture={session_captures(state, name)}/{capture_cap(kind)}  {idle}'
                      + (f'  verified {now - sess["last_verified_at"]:.0f}s ago' if sess.get('ready') else ''))
                for j in (j for j in state['active_jobs'].values() if j['session'] == name):
                    disp = f' disp=:{99 + int(j["display_index"])}' if 'display_index' in j and j['job_kind'] in ('capture', 'demo') else ''
                    print(f'      {j["job_id"]}  {j["job_kind"]}{disp}  local_pid={j["pid"]} remote_pid={j.get("remote_pid")}  '
                          f'age={now - j["since"]:.0f}s  {j["label"]}')
    if state['waiters']:
        print('  waiting queue:')
        for wid, w in sorted(state['waiters'].items(), key=lambda item: item[1]['since']):
            print(f'    {wid}  {w["kind"]}/{w["job_kind"]}  pid={w["pid"]}  waited={now - w["since"]:.0f}s  '
                  f'{"allocating  " if w.get("allocating") else ""}{w["label"]}')
    for kind, block in sorted(state['alloc'].items()):
        if block['until'] > now:
            print(f'  allocation of {kind} paused for {block["until"] - now:.0f}s more '
                  f'(refusals={block.get("refusals", 0)}, local_fails={block.get("fails", 0)})')

    try:
        ok, raw, _ = list_sessions()
    except LocalCliError as exc:
        ok, raw = False, str(exc)
    print(f'Live `colab sessions` (ok={ok}):')
    for line in raw.splitlines():
        print(f'  {line}')
    usage = get_usage()
    print(f'Usage: balance={usage["balance"]} CU, rate={usage["rate_per_hr"]}/hr')
    return 0


def cmd_stop(args):
    targets = list(MACHINES) if args.all or not args.kinds else args.kinds
    stopped_any = False
    for kind in targets:
        with file_lock(POOL_LOCK_PATH):
            state = load_state()
            names = list(sessions_of(state, kind))
            for name in names:
                state['sessions'].pop(name, None)
            for jid in [k for k, v in state['active_jobs'].items() if v['kind'] == kind]:
                del state['active_jobs'][jid]
            save_state(state)
        for name in names:
            print(f'[colab-pool] Stopping tracked {kind} session {name}...', flush=True)
            ok, _ = stop_session(name)
            if ok:
                cleanup_session_files(name)
            stopped_any = True
    if args.all:
        res = run_colab('stop', '--all', capture=True, check=False, timeout=60)
        if res.stdout.strip():
            print(res.stdout.strip(), flush=True)
        if res.stderr.strip():
            print(res.stderr.strip(), file=sys.stderr, flush=True)
        stopped_any = True
    else:
        ok, _, live = list_sessions()
        if ok:
            for kind in targets:
                for name in live.get(kind, []):
                    print(f'[colab-pool] Stopping live {kind} session {name}...', flush=True)
                    stopped_ok, _ = stop_session(name)
                    if stopped_ok:
                        cleanup_session_files(name)
                    stopped_any = True
    with file_lock(POOL_LOCK_PATH):
        live_names = set(load_state()['sessions'])
    prune_stale_pool_files(live_names)
    ok, raw, _ = list_sessions()
    print(f'Final `colab sessions` (ok={ok}):\n{raw}', flush=True)
    if not stopped_any:
        print('No pool sessions were running.', flush=True)
    return 0 if ok else 1


def cmd_ensure(args):
    seed_path = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
    sess, was_cold, timings = ensure(args.kind, seed_path=seed_path if seed_path.is_file() else None)
    print(json.dumps({'session': sess, 'was_cold': was_cold, 'timings': timings}, indent=2, ensure_ascii=False))
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)

    p_status = sub.add_parser('status', help='Show warm pool sessions, active jobs, queue, watchdog, and Colab usage')
    p_status.set_defaults(run=cmd_status)

    p_stop = sub.add_parser('stop', help='Stop warm pool session(s)')
    p_stop.add_argument('--all', action='store_true', help='Stop all active Colab sessions (including non-pool ones)')
    p_stop.add_argument('kinds', nargs='*', choices=sorted(MACHINES), help='Machine kinds to stop (default: all pool kinds)')
    p_stop.set_defaults(run=cmd_stop)

    p_ensure = sub.add_parser('ensure', help='Pre-warm or reuse a pool session of the given kind')
    p_ensure.add_argument('kind', choices=sorted(MACHINES))
    p_ensure.set_defaults(run=cmd_ensure)

    p_wd = sub.add_parser('_watchdog', help=argparse.SUPPRESS)
    p_wd.add_argument('--pool-dir', help=argparse.SUPPRESS)
    p_wd.set_defaults(run=cmd_watchdog)

    args = parser.parse_args()
    return args.run(args)


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        raise SystemExit(130)
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
