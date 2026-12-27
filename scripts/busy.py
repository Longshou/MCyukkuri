#!/usr/bin/env python
"""One place to ask whether the user is playing, pick compile slots, and route heavy jobs to Colab or low-priority local.

Matches `.local/tools/limit_watch.ps1`:
- `.local/tools/game.flag` exists
- a running Java process whose command line contains `LabPlayer` (the user's playground client)
- a running `League of Legends` or `LeagueClient` process

When playing on Windows, heavy commands (compile + tests, gates, scenes, exports, films) route to Colab; if Colab
is unavailable or the worktree is dirty, they fall back locally on 4 threads, lowest priority, 1 slot at a time.
When not playing, they run locally (up to 3 concurrent compiles when free memory allows).
Env overrides: `MCY_BUSY=0|1`, `MCY_NO_COLAB=1`, `MCY_FORCE_COLAB=1`.
"""
import ctypes
import json
import os
from pathlib import Path
import subprocess
import sys

sys.dont_write_bytecode = True
import headless_server as server

FLAG_PATH = server.COMMON / '.local/tools/game.flag'
GAME_PROCS = ('league of legends', 'leagueclient')
COMPILE_3_MIN_GB = 9.0
COMPILE_2_MIN_GB = 4.5
IDLE_PRIORITY_CLASS = 0x00000040
BELOW_NORMAL_PRIORITY_CLASS = 0x00004000


def match_playing_processes(rows):
    """Pure matcher over `[{"Name": ..., "CommandLine": ...}]` rows; returns human-readable reasons."""
    reasons = []
    for row in rows or ():
        name = (row.get('Name') or '').lower()
        cmd = row.get('CommandLine') or ''
        stem = name.removesuffix('.exe')
        if stem in GAME_PROCS:
            reasons.append(f'{row.get("Name")} PID={row.get("ProcessId")}')
        elif 'labplayer' in cmd.lower() and stem in ('java', 'javaw'):
            reasons.append(f'LabPlayer PID={row.get("ProcessId")}')
    return reasons


def query_relevant_processes():
    """Return Name/ProcessId/CommandLine rows for Java and League processes (empty on non-Windows)."""
    if os.name != 'nt':
        return []
    script = (
        '$ErrorActionPreference = "Stop"; '
        '[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false); '
        '$rows = @(Get-CimInstance Win32_Process -Filter '
        '"Name = \'java.exe\' OR Name = \'javaw.exe\' OR Name = \'League of Legends.exe\' OR Name = \'LeagueClient.exe\'" '
        '| Select-Object Name,ProcessId,CommandLine); '
        'ConvertTo-Json -Compress -InputObject $rows'
    )
    try:
        out = subprocess.check_output(['powershell.exe', '-NoProfile', '-Command', script],
                                      text=True, encoding='utf-8', stderr=subprocess.DEVNULL, timeout=15)
        data = json.loads(out) if out.strip() else []
        return data if isinstance(data, list) else [data]
    except (OSError, ValueError, subprocess.SubprocessError):
        return []


def playing_reasons(*, flag_path=None, processes=None):
    """List every active signal indicating the user is playing (empty list means idle)."""
    override = os.environ.get('MCY_BUSY', '').strip().lower()
    if override in ('1', 'true', 'yes'):
        return ['MCY_BUSY=1']
    if override in ('0', 'false', 'no'):
        return []
    reasons = []
    flag = Path(flag_path) if flag_path is not None else FLAG_PATH
    if flag.exists():
        reasons.append(f'flag:{flag.name}')
        return reasons
    rows = query_relevant_processes() if processes is None else processes
    reasons.extend(match_playing_processes(rows))
    return reasons


def is_playing(*, flag_path=None, processes=None):
    """True while the user's playground (`LabPlayer`), League of Legends, or `game.flag` is active."""
    return bool(playing_reasons(flag_path=flag_path, processes=processes))


def free_memory_gb():
    """Available physical memory in GiB (None if unavailable)."""
    if os.name == 'nt':
        class MemoryStatusEx(ctypes.Structure):
            _fields_ = [
                ('dwLength', ctypes.c_ulong),
                ('dwMemoryLoad', ctypes.c_ulong),
                ('ullTotalPhys', ctypes.c_ulonglong),
                ('ullAvailPhys', ctypes.c_ulonglong),
                ('ullTotalPageFile', ctypes.c_ulonglong),
                ('ullAvailPageFile', ctypes.c_ulonglong),
                ('ullTotalVirtual', ctypes.c_ulonglong),
                ('ullAvailVirtual', ctypes.c_ulonglong),
                ('ullAvailExtendedVirtual', ctypes.c_ulonglong),
            ]
        status = MemoryStatusEx()
        status.dwLength = ctypes.sizeof(MemoryStatusEx)
        if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)):
            return status.ullAvailPhys / (1024 ** 3)
        return None
    meminfo = Path('/proc/meminfo')
    if meminfo.is_file():
        for line in meminfo.read_text(encoding='utf-8').splitlines():
            if line.startswith('MemAvailable:'):
                return int(line.split()[1]) / (1024 ** 2)
    return None


def compile_slots(*, playing=None, free_gb=None):
    """Max concurrent local javac runs: 1 while playing, up to 3 when idle and free memory allows."""
    if playing is None:
        playing = is_playing()
    if playing:
        return 1
    avail = free_memory_gb() if free_gb is None else free_gb
    if avail is None or avail >= COMPILE_3_MIN_GB:
        return 3
    if avail >= COMPILE_2_MIN_GB:
        return 2
    return 1


def affinity_mask_for_4_threads(cpu_count=None):
    """Top 4 logical processors (0xF000 on 16-thread CPUs, matching limit_watch.ps1)."""
    cpus = max(1, int(cpu_count or os.cpu_count() or 4))
    width = min(4, cpus)
    return ((1 << width) - 1) << max(0, cpus - width)


def apply_low_limits(*, playing=None):
    """Apply process priority (and 4-thread affinity while playing); children inherit both."""
    if playing is None:
        playing = is_playing()
    if os.name == 'nt':
        k = ctypes.windll.kernel32
        k.GetCurrentProcess.restype = ctypes.c_void_p
        proc = k.GetCurrentProcess()
        k.SetPriorityClass.argtypes = (ctypes.c_void_p, ctypes.c_uint32)
        k.SetPriorityClass(proc, IDLE_PRIORITY_CLASS if playing else BELOW_NORMAL_PRIORITY_CLASS)
        if playing:
            k.SetProcessAffinityMask.argtypes = (ctypes.c_void_p, ctypes.c_size_t)
            k.SetProcessAffinityMask(proc, affinity_mask_for_4_threads())
    else:
        try:
            os.nice(15 if playing else 5)
        except OSError:
            pass


def should_route_colab(*, playing=None, allow_local_env=True):
    """True when a Windows caller should route heavy work to Colab (playing, not already disabled)."""
    if os.name != 'nt':
        return False
    if allow_local_env and os.environ.get('MCY_NO_COLAB') == '1':
        return False
    if os.environ.get('MCY_FORCE_COLAB') == '1':
        return True
    return is_playing() if playing is None else bool(playing)


def worktree_is_clean(tree):
    done = subprocess.run(['git', 'status', '--porcelain'], cwd=tree, text=True, capture_output=True)
    return done.returncode == 0 and not done.stdout.strip()


def run_colab_command(tree, remote_cmd, *, machine='highmem', label='command', timeout=3600):
    """Invoke `scripts/colab_run.py`; returns `(ran_on_colab, exit_code)` where False means Colab was unavailable."""
    colab_run = Path(__file__).resolve().parent / 'colab_run.py'
    if not colab_run.is_file():
        print(f'busy: {colab_run} missing; falling back to local {label}', file=sys.stderr, flush=True)
        return False, 1
    if not worktree_is_clean(tree):
        print(f'busy: worktree {tree} has uncommitted changes (Colab needs a clean commit); falling back to local {label}',
              file=sys.stderr, flush=True)
        return False, 1
    argv = [sys.executable, '-u', str(colab_run), '--worktree', str(tree), '--machine', machine,
            '--timeout', str(timeout), '--', *remote_cmd]
    proc = subprocess.Popen(argv, cwd=tree, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    unavailable = False
    with proc.stdout:
        for line in proc.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
            if line.startswith('COLAB_UNAVAILABLE:'):
                unavailable = True
    rc = proc.wait()
    if unavailable:
        print(f'busy: Colab unavailable; falling back to local {label} (4 threads, idle priority, 1 at a time)',
              file=sys.stderr, flush=True)
        return False, rc
    return True, rc


def main(argv=None):
    reasons = playing_reasons()
    mem = free_memory_gb()
    slots = compile_slots(playing=bool(reasons), free_gb=mem)
    mem_str = f'{mem:.1f}GB' if mem is not None else 'unknown'
    state = f'playing ({", ".join(reasons)})' if reasons else 'idle'
    print(f'playing={bool(reasons)} state={state} free_mem={mem_str} compile_slots={slots}')
    if '--exit-code' in (argv if argv is not None else sys.argv[1:]):
        return 1 if reasons else 0
    return 0


if __name__ == '__main__':
    sys.exit(main())
