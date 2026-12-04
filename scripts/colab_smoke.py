#!/usr/bin/env python
"""Run the headless museum smoke on Google Colab (no local server or Gradle load).

Ships the committed revision of a worktree via a small git bundle (refusing dirty worktrees),
provisions a Colab VM through D:\\uv\\colab-yk.cmd (override with MCY_COLAB_CLI), builds a Linux
museum-runtime on the VM, runs scripts/smoke_museum.py there, downloads the summary and failing
scene logs into the main checkout's .local/smoke/colab-<timestamp>/, prints the pass/fail table,
and always stops the VM in a finally path.
"""
import argparse
import json
import os
import re
import secrets
import shutil
import signal
import subprocess
import sys
import tarfile
import time
from pathlib import Path

sys.dont_write_bytecode = True
import headless_server as server

REPO_URL = 'https://github.com/Longshou/MCyukkuri.git'
DEFAULT_CLI = r'D:\uv\colab-yk.cmd'
CLI_ENV = 'MCY_COLAB_CLI'
MACHINES = {
    'highmem': ['--high-mem'],
    'l4': ['--gpu', 'L4'],
}
DEFAULT_MACHINE = 'highmem'

REMOTE_COMMON = r'''
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import time
from pathlib import Path

JOB_PATH = Path('/content/job.json')
BUNDLE_PATH = Path('/content/changes.bundle')
REPO = Path('/content/repo')
OUT_TAR = Path('/content/download.tar.gz')
STAGE = Path('/content/out_stage')


def run(cmd, cwd=None, check=True, env=None):
    print(f'[colab-driver] $ {" ".join(map(str, cmd))}', flush=True)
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
    if shutil.which('nvidia-smi'):
        gpu = subprocess.run(['nvidia-smi', '--query-gpu=name,memory.total', '--format=csv,noheader'],
                             capture_output=True, text=True)
        if gpu.returncode == 0 and gpu.stdout.strip():
            info['gpu'] = gpu.stdout.strip()
    java_v = subprocess.run(['java', '-version'], capture_output=True, text=True)
    info['java_version'] = (java_v.stderr or java_v.stdout).splitlines()[0] if (java_v.stderr or java_v.stdout) else ''
    return info


def clone_and_checkout(job, sparse_dirs=('src', 'gradle', 'scripts'), prefetch_main=True):
    t0 = time.monotonic()
    if REPO.exists():
        shutil.rmtree(REPO)
    repo_str = str(REPO)
    run(['git', 'clone', '--filter=blob:none', '--no-checkout', '--progress', job['repo_url'], repo_str])
    run(['git', '-C', repo_str, 'sparse-checkout', 'set', '--cone', *sparse_dirs])
    if job['has_bundle']:
        run(['git', '-C', repo_str, 'fetch', str(BUNDLE_PATH), 'HEAD'])
        run(['git', '-C', repo_str, 'checkout', '--detach', '--progress', 'FETCH_HEAD'])
    else:
        run(['git', '-C', repo_str, 'checkout', '--detach', '--progress', job['commit']])
    actual = subprocess.check_output(['git', '-C', repo_str, 'rev-parse', 'HEAD'], text=True).strip()
    if actual != job['commit']:
        raise RuntimeError(f'Checked out {actual}, expected {job["commit"]}')
    if prefetch_main:
        # Batch-fetch only the origin/main blobs that differ from HEAD (read by smoke_museum's warn_smoke_drift)
        # so git archive does not trigger slow one-by-one promisor fetches on a partial clone.
        diff = subprocess.run(
            ['git', '-C', repo_str, 'diff', '--raw', '--no-abbrev', 'HEAD', 'origin/main', '--',
             'scripts', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/care_collision.json',
             'src/main/resources/data/minecraft/worldgen/structure'],
            capture_output=True, text=True)
        if diff.returncode == 0:
            oids = []
            for line in diff.stdout.splitlines():
                parts = line.split()
                if len(parts) >= 4 and parts[3] != '0' * 40:
                    oids.append(parts[3])
            if oids:
                print(f'[colab-driver] Prefetching {len(oids)} origin/main blob(s)', flush=True)
                subprocess.run(['git', '-C', repo_str, 'fetch', '--no-tags', '--no-write-fetch-head', 'origin', *oids],
                               check=False, capture_output=True)
    return actual, round(time.monotonic() - t0, 2)


def ensure_nbtlib():
    if importlib.util.find_spec('nbtlib') is None:
        if shutil.which('uv'):
            run(['uv', 'pip', 'install', '--system', '--quiet', 'nbtlib'])
        else:
            run([sys.executable, '-m', 'pip', 'install', '-q', 'nbtlib'])


def assemble_linux_runtime(repo, commit, mode='server'):
    moddev = repo / 'build/moddev'
    runtime = repo / '.local/setup/runtime-colab'
    if runtime.exists():
        shutil.rmtree(runtime)
    runtime.mkdir(parents=True)

    prefix = 'client' if mode == 'client' else 'server'
    # Copy the NeoForge launch files into the client* layout expected by headless_server.installed_runtime().
    shutil.copy2(moddev / f'{prefix}Log4j2.xml', runtime / 'clientLog4j2.xml')
    shutil.copy2(moddev / f'{prefix}LegacyClasspath.txt', runtime / 'clientLegacyClasspath.txt')

    vm_text = (moddev / f'{prefix}RunVmArgs.txt').read_text(encoding='utf-8')
    vm_text = vm_text.replace(str(moddev / f'{prefix}Log4j2.xml'), str(runtime / 'clientLog4j2.xml'))
    vm_text = vm_text.replace(str(moddev / f'{prefix}LegacyClasspath.txt'), str(runtime / 'clientLegacyClasspath.txt'))
    # Strip any surrounding quotes on single-line path values (e.g. -p module path).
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

    if mode == 'client':
        # Link gson/joml jars into a real .local/gradle-home dir so pose_check.py's rglob() finds them without traversing symlinks.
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
        'runtime': runtime.relative_to(repo).as_posix(),
        'java': str(java_path),
    }, indent=2) + '\n', encoding='utf-8')
    return runtime, java_path


def pack_stage(stage=STAGE, out_tar=OUT_TAR):
    if out_tar.exists():
        out_tar.unlink()
    with tarfile.open(out_tar, 'w:gz', compresslevel=1) as tar:
        for path in sorted(stage.rglob('*')):
            if path.is_file():
                tar.add(path, arcname=path.relative_to(stage).as_posix())
    return out_tar.stat().st_size
'''

REMOTE_DRIVER = REMOTE_COMMON + r'''
def parse_log_timestamps(latest_log):
    """Extract millisecond timestamps for server start, museum build complete, and end from latest.log."""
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


def strip_trace(src, dst):
    dst.parent.mkdir(parents=True, exist_ok=True)
    with src.open('r', encoding='utf-8', errors='replace') as fin, dst.open('w', encoding='utf-8') as fout:
        for line in fin:
            if '[trace]' not in line:
                fout.write(line)


def main():
    job = json.loads(JOB_PATH.read_text(encoding='utf-8'))
    timing = {}
    info = hw_info()
    print(f'[colab-driver] VM: {json.dumps(info)}', flush=True)

    # 1. Clone and check out exact commit
    actual, timing['clone_s'] = clone_and_checkout(job, sparse_dirs=('src', 'gradle', 'scripts'), prefetch_main=True)

    # 2. Python deps + Gradle build + Linux museum-runtime assembly
    t1 = time.monotonic()
    ensure_nbtlib()
    gradlew = REPO / 'gradlew'
    os.chmod(gradlew, 0o755)
    run([str(gradlew), 'prepareServerRun', 'createServerLaunchScript', 'classes', '--no-daemon', '--console=plain'], cwd=REPO)
    assemble_linux_runtime(REPO, actual, mode='server')
    timing['gradle_and_runtime_s'] = round(time.monotonic() - t1, 2)
    timing['setup_build_s'] = round(timing['clone_s'] + timing['gradle_and_runtime_s'], 2)

    # 3. Run smoke_museum.py (same code path as local Windows)
    cmd = [sys.executable, '-u', str(REPO / 'scripts/smoke_museum.py')]
    if job.get('layout'):
        cmd.append('--layout')
    elif job.get('repeat', 1) > 1:
        cmd += ['--repeat', str(job['repeat'])]
    if job.get('seed') is not None:
        cmd += ['--seed', str(job['seed'])]
    if job.get('jfr'):
        cmd.append('--jfr')
    cmd += job.get('scenes', [])

    t2 = time.monotonic()
    print(f'[colab-driver] $ {" ".join(cmd)}', flush=True)
    env = dict(os.environ, PYTHONUNBUFFERED='1')
    proc = subprocess.Popen(cmd, cwd=REPO, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace', env=env)
    stdout_lines = []
    t_instance = None
    t_first_verdict = None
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
        if t_first_verdict is None and (line.startswith('PASS ') or line.startswith('FAIL ')):
            t_first_verdict = time.monotonic()
        if line.startswith('Results written to '):
            results_path = Path(line.removeprefix('Results written to ').strip())
    smoke_rc = proc.wait()
    t_smoke_end = time.monotonic()
    timing['smoke_total_s'] = round(t_smoke_end - t2, 2)
    if t_instance is not None:
        timing['pack_build_s'] = round(t_instance - t2, 2)

    if instance_dir is None:
        candidates = sorted((REPO / '.local/smoke').glob('instance-*'), key=lambda p: p.stat().st_mtime)
        if candidates:
            instance_dir = candidates[-1]

    if instance_dir is not None:
        log_times = parse_log_timestamps(instance_dir / 'run/logs/latest.log')
        timing.update(log_times)

    # 4. Stage summary + failing logs ONLY (no full traces)
    if STAGE.exists():
        shutil.rmtree(STAGE)
    STAGE.mkdir(parents=True)
    (STAGE / 'smoke_stdout.txt').write_text(''.join(stdout_lines), encoding='utf-8')

    results_data = None
    failed_files = []
    if results_path is not None and results_path.is_file():
        results_data = json.loads(results_path.read_text(encoding='utf-8'))
        shutil.copy2(results_path, STAGE / 'results.json')
        for run_entry in results_data.get('runs', []):
            obs = Path(run_entry['observations'])
            if obs.is_file():
                dst_obs = STAGE / 'checks' / f'{run_entry["scene"]}-{run_entry["index"]}.checks.json'
                dst_obs.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(obs, dst_obs)
            if not run_entry['passed']:
                log_path = Path(run_entry['log'])
                if log_path.is_file():
                    dst_log = STAGE / 'failed' / f'{run_entry["scene"]}-{run_entry["index"]}.notrace.log'
                    strip_trace(log_path, dst_log)
                    failed_files.append(dst_log.relative_to(STAGE).as_posix())
                readout = log_path.with_suffix('.readout.txt')
                if readout.is_file() and readout.stat().st_size > 0:
                    dst_r = STAGE / 'failed' / readout.name
                    dst_r.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(readout, dst_r)
                    failed_files.append(dst_r.relative_to(STAGE).as_posix())
                reload_txt = log_path.parent / f'{run_entry["scene"]}.reload.txt'
                if reload_txt.is_file():
                    dst_rl = STAGE / 'failed' / reload_txt.name
                    dst_rl.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copy2(reload_txt, dst_rl)
                    failed_files.append(dst_rl.relative_to(STAGE).as_posix())
    elif job.get('layout') and instance_dir is not None:
        for layout_file in sorted(instance_dir.glob('*.layout.json')):
            payload = json.loads(layout_file.read_text(encoding='utf-8'))
            if payload.get('problems'):
                dst = STAGE / 'failed' / layout_file.name
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(layout_file, dst)
                failed_files.append(dst.relative_to(STAGE).as_posix())

    if smoke_rc != 0 and results_data is None and instance_dir is not None:
        srv_out = instance_dir / 'stdout.log'
        if srv_out.is_file():
            dst = STAGE / 'failed/server_stdout.log'
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(srv_out, dst)
            failed_files.append('failed/server_stdout.log')
        latest = instance_dir / 'run/logs/latest.log'
        if latest.is_file():
            lines = [line for line in latest.read_text(encoding='utf-8', errors='replace').splitlines(keepends=True)
                     if '[trace]' not in line][-500:]
            dst = STAGE / 'failed/latest_tail.notrace.log'
            dst.parent.mkdir(parents=True, exist_ok=True)
            dst.write_text(''.join(lines), encoding='utf-8')
            failed_files.append('failed/latest_tail.notrace.log')

    summary = {
        'commit': actual,
        'vm': info,
        'timing': timing,
        'smoke_exit_code': smoke_rc,
        'layout': bool(job.get('layout')),
        'repeat': job.get('repeat', 1),
        'scenes_requested': job.get('scenes', []),
        'failed_files': failed_files,
        'results_scenes': results_data.get('scenes') if results_data else None,
        'checker': results_data.get('checker') if results_data else None,
    }
    (STAGE / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')

    size = pack_stage()
    print(f'[colab-driver] Staged {OUT_TAR} ({size} bytes), smoke_exit_code={smoke_rc}', flush=True)


if __name__ == '__main__':
    main()
'''


def colab_cli():
    return os.environ.get(CLI_ENV, DEFAULT_CLI)


def colab_cmd(*args):
    cli = colab_cli()
    if os.name == 'nt' and cli.lower().endswith(('.cmd', '.bat')):
        return ['cmd.exe', '/c', cli, *args]
    return [cli, *args]


def run_colab(*args, capture=False, check=True, env=None):
    cmd = colab_cmd(*args)
    if capture:
        return subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', errors='replace', check=check, env=env)
    return subprocess.run(cmd, check=check, env=env)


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
    res = run_colab('usage', capture=True, check=False, env=env)
    return parse_usage(res.stdout + '\n' + res.stderr)


def git(tree, *command):
    return subprocess.check_output(['git', '-C', str(tree), *command], text=True, encoding='utf-8').strip()


def validate_scenes_locally(source, scene_ids, layout):
    """Fail fast locally on unknown scene IDs before provisioning a billable VM."""
    if not scene_ids:
        return
    probe = (
        'import json, sys; sys.dont_write_bytecode = True; sys.path.insert(0, sys.argv[1]); '
        'import museum_scenarios; layout = sys.argv[2] == "1"; '
        'print(json.dumps([s.id for s in museum_scenarios.S if layout or s.smoke is not None]))'
    )
    out = subprocess.check_output([sys.executable, '-c', probe, str(source / 'scripts'), '1' if layout else '0'],
                                  text=True, encoding='utf-8')
    valid = set(json.loads(out))
    unknown = set(scene_ids) - valid
    if unknown:
        raise ValueError('No smoke expectations for: ' + ', '.join(sorted(unknown)))


def reasons_text(reasons):
    return '; '.join(f'{reason if len(reason) <= 160 else reason[:157] + "..."} ({count})'
                     for reason, count in sorted(reasons.items(), key=lambda item: -item[1]))


def print_table(table, title):
    print(title, flush=True)
    width = max([len(sid) for sid in table] + [5])
    for sid, row in table.items():
        print(f'  {sid:<{width}}  {row["passed"]}/{row["runs"]} passed  {reasons_text(row["reasons"])}'.rstrip(), flush=True)


def stop_session(session_name, env=None):
    """Best-effort stop of our session (retries once on transient failure), then verify via `colab sessions`."""
    for attempt in range(2):
        res = run_colab('stop', '-s', session_name, capture=True, check=False, env=env)
        if res.returncode == 0:
            break
        if attempt == 0:
            time.sleep(2)
    else:
        print(f'WARNING: colab stop -s {session_name} returned {res.returncode}: {(res.stderr or res.stdout).strip()}',
              file=sys.stderr, flush=True)

    check = run_colab('sessions', capture=True, check=False, env=env)
    if check.returncode != 0:
        # Public-API OAuth tokens can lack GET /v1beta/runtimes; fall back to tunnel API for session listing.
        tunnel_env = {k: v for k, v in (env or os.environ).items() if k != 'COLAB_CLI_PUBLIC_API'}
        check = run_colab('--no-public-api', 'sessions', capture=True, check=False, env=tunnel_env)
    sessions_out = (check.stdout + '\n' + check.stderr).strip()
    if check.returncode != 0 or session_name in sessions_out:
        print(f'WARNING: session {session_name} could not be verified stopped (`colab sessions` rc={check.returncode}):\n{sessions_out}',
              file=sys.stderr, flush=True)
        return False, sessions_out
    return True, sessions_out


def require_clean_worktree(worktree_arg, purpose='Colab job'):
    cli = Path(colab_cli())
    if not cli.is_file():
        raise FileNotFoundError(f'Colab CLI wrapper not found: {cli} (override with {CLI_ENV})')
    source = server.ROOT if worktree_arg is None else worktree_arg.resolve(strict=True)
    if git(source, 'status', '--porcelain'):
        raise RuntimeError(f'Worktree {source} has uncommitted changes; commit them before running {purpose}.')
    return source


def run_colab_job(source, machine, session_prefix, job_payload, driver_script, stage_dir, *,
                  extract_to=None, extra_uploads=(), timeout=1800, label='Colab job'):
    """Provision a Colab VM, ship the committed revision via git bundle, execute driver_script, download results, and always stop the VM."""
    commit = git(source, 'rev-parse', 'HEAD')
    merge_base = git(source, 'merge-base', 'origin/main', 'HEAD')
    ahead_count = int(git(source, 'rev-list', '--count', f'{merge_base}..HEAD'))

    stage_dir = Path(stage_dir)
    stage_dir.mkdir(parents=True, exist_ok=True)
    bundle_path = stage_dir / '_changes.bundle'
    driver_path = stage_dir / '_remote_driver.py'
    job_path = stage_dir / '_job.json'
    tar_path = stage_dir / '_download.tar.gz'

    has_bundle = ahead_count > 0
    if has_bundle:
        subprocess.run(['git', '-C', str(source), 'bundle', 'create', str(bundle_path), f'{merge_base}..HEAD'],
                       check=True, capture_output=True, text=True)

    full_job = {
        'repo_url': REPO_URL,
        'commit': commit,
        'has_bundle': has_bundle,
        **job_payload,
    }
    job_path.write_text(json.dumps(full_job, indent=2) + '\n', encoding='utf-8')
    driver_path.write_text(driver_script, encoding='utf-8')

    session_name = f'{session_prefix}-{time.strftime("%m%d-%H%M%S")}-{secrets.token_hex(2)}'
    t_total_start = time.monotonic()
    session_env = dict(os.environ)
    usage_before = get_usage(env=session_env)
    usage_during = None
    usage_after = None
    timings = {}
    session_created = False
    stopped_clean = True
    sessions_after = ''
    exec_rc = 1
    download_ok = False

    def handle_sigterm(signum, frame):
        raise KeyboardInterrupt('Terminated')

    prev_sigterm = signal.signal(signal.SIGTERM, handle_sigterm)
    try:
        print(f'{label}: commit={commit[:9]} (ahead={ahead_count}) machine={machine} session={session_name}', flush=True)
        t_vm = time.monotonic()
        new_res = run_colab('new', '-s', session_name, *MACHINES[machine], check=False, env=session_env)
        if new_res.returncode != 0 and machine == 'l4' and not session_env.get('COLAB_CLI_PUBLIC_API'):
            print('Legacy tunnel L4 allocation failed; retrying once with COLAB_CLI_PUBLIC_API=1...', flush=True)
            session_env['COLAB_CLI_PUBLIC_API'] = '1'
            run_colab('new', '-s', session_name, *MACHINES[machine], check=True, env=session_env)
        elif new_res.returncode != 0:
            raise subprocess.CalledProcessError(new_res.returncode, new_res.args)
        session_created = True
        timings['vm_up_s'] = round(time.monotonic() - t_vm, 2)
        t_vm_live = time.monotonic()

        usage_during = get_usage(env=session_env)
        print(f'VM up in {timings["vm_up_s"]:.1f}s (usage rate: {usage_during["rate_per_hr"]}/hr, '
              f'balance: {usage_during["balance"]} CU)', flush=True)

        t_up = time.monotonic()
        run_colab('upload', '-s', session_name, str(job_path), '/content/job.json', env=session_env)
        if has_bundle:
            run_colab('upload', '-s', session_name, str(bundle_path), '/content/changes.bundle', env=session_env)
        for local_file, remote_path in extra_uploads:
            run_colab('upload', '-s', session_name, str(local_file), remote_path, env=session_env)
        timings['upload_s'] = round(time.monotonic() - t_up, 2)

        t_exec = time.monotonic()
        exec_res = run_colab('exec', '-s', session_name, '--timeout', str(timeout), '-f', str(driver_path), check=False, env=session_env)
        exec_rc = exec_res.returncode
        timings['exec_s'] = round(time.monotonic() - t_exec, 2)

        t_dl = time.monotonic()
        dl_res = run_colab('download', '-s', session_name, '/content/download.tar.gz', str(tar_path), check=False, env=session_env)
        timings['download_s'] = round(time.monotonic() - t_dl, 2)

        if dl_res.returncode == 0 and tar_path.is_file():
            download_ok = True
            target = Path(extract_to) if extract_to is not None else stage_dir
            target.mkdir(parents=True, exist_ok=True)
            with tarfile.open(tar_path, 'r:gz') as tar:
                tar.extractall(target, filter='data')
        elif exec_rc != 0:
            raise RuntimeError(f'Remote driver exited {exec_rc} and produced no download archive.')
        else:
            raise RuntimeError(f'Download failed with exit code {dl_res.returncode}.')

        # Refresh live usage rate right before stopping in case Colab reported 0 right after `new`.
        usage_pre_stop = get_usage(env=session_env)
        if usage_pre_stop['rate_per_hr']:
            usage_during = usage_pre_stop
        timings['vm_active_s'] = round(time.monotonic() - t_vm_live, 2)
    finally:
        signal.signal(signal.SIGTERM, prev_sigterm)
        if session_created:
            # Protect cleanup against a second Ctrl+C while stopping the VM.
            prev_sigint = signal.signal(signal.SIGINT, signal.SIG_IGN)
            try:
                t_stop = time.monotonic()
                stopped_clean, sessions_after = stop_session(session_name, env=session_env)
                timings['stop_s'] = round(time.monotonic() - t_stop, 2)
            finally:
                signal.signal(signal.SIGINT, prev_sigint)
            usage_after = get_usage(env=session_env)
        for temp in (bundle_path, driver_path, job_path, tar_path):
            temp.unlink(missing_ok=True)

    timings['total_wall_s'] = round(time.monotonic() - t_total_start, 2)
    cu_delta = (round(usage_before['balance'] - usage_after['balance'], 4)
                if usage_before['balance'] is not None and usage_after and usage_after['balance'] is not None else None)
    cu_est = (round(usage_during['rate_per_hr'] * (timings.get('vm_active_s', 0) / 3600.0), 4)
              if usage_during and usage_during['rate_per_hr'] is not None else None)

    return {
        'commit': commit,
        'ahead_count': ahead_count,
        'source': str(source),
        'machine': machine,
        'session': session_name,
        'stopped_clean': stopped_clean,
        'sessions_after': sessions_after,
        'local_timings': timings,
        'usage_before': usage_before,
        'usage_during': usage_during,
        'usage_after': usage_after,
        'cu_spent_delta': cu_delta,
        'cu_spent_est': cu_est,
        'exec_rc': exec_rc,
        'download_ok': download_ok,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--layout', action='store_true', help='Check the generated world of every scene instead of smoke expectations')
    parser.add_argument('--repeat', type=int, default=1, help='Run every scene N times in one server session')
    parser.add_argument('--seed', type=int, help='Session seed forwarded to smoke_museum.py')
    parser.add_argument('--jfr', action='store_true', help='Record a JFR profile per scene')
    parser.add_argument('--machine', choices=sorted(MACHINES), default=DEFAULT_MACHINE,
                        help=f'Colab machine shape (default: {DEFAULT_MACHINE})')
    parser.add_argument('scenes', nargs='*', help='Scene IDs (default: all scenes with smoke metadata)')
    args = parser.parse_args()

    if args.repeat < 1 or (args.layout and args.repeat > 1):
        parser.error('--repeat must be >= 1; --layout takes no --repeat > 1')

    source = require_clean_worktree(args.worktree, purpose='Colab smoke')
    validate_scenes_locally(source, args.scenes, args.layout)

    timestamp = time.strftime('%Y%m%d-%H%M%S')
    out_dir = server.COMMON / '.local/smoke' / f'colab-{timestamp}-{secrets.token_hex(2)}'
    out_dir.mkdir(parents=True, exist_ok=False)

    run_info = run_colab_job(
        source=source,
        machine=args.machine,
        session_prefix='mcy-smoke',
        job_payload={
            'scenes': args.scenes,
            'repeat': args.repeat,
            'layout': args.layout,
            'seed': args.seed,
            'jfr': args.jfr,
        },
        driver_script=REMOTE_DRIVER,
        stage_dir=out_dir,
        extract_to=out_dir,
        timeout=1800,
        label='Colab smoke',
    )

    result_file = out_dir / 'colab_result.json'
    result_summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else None
    smoke_rc = int(result_summary['smoke_exit_code']) if result_summary else 1
    timings = run_info['local_timings']
    usage_during = run_info['usage_during']

    meta = {
        'commit': run_info['commit'],
        'source': run_info['source'],
        'machine': run_info['machine'],
        'session': run_info['session'],
        'stopped_clean': run_info['stopped_clean'],
        'sessions_after': run_info['sessions_after'],
        'local_timings': timings,
        'remote_timings': result_summary.get('timing') if result_summary else None,
        'vm': result_summary.get('vm') if result_summary else None,
        'usage_before': run_info['usage_before'],
        'usage_during': usage_during,
        'usage_after': run_info['usage_after'],
        'cu_spent_delta': run_info['cu_spent_delta'],
        'cu_spent_est': run_info['cu_spent_est'],
        'smoke_exit_code': smoke_rc,
    }
    (out_dir / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')

    if result_summary and result_summary.get('results_scenes'):
        print_table(result_summary['results_scenes'],
                    f'Colab Results {run_info["commit"][:9]} ({args.machine}, fate checker {result_summary.get("checker")}):')
    print(f'Colab output saved to {out_dir}', flush=True)
    print(f'Colab wall={timings["total_wall_s"]:.1f}s vm_up={timings.get("vm_up_s", 0):.1f}s '
          f'dl={timings.get("download_s", 0):.1f}s cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
          f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}', flush=True)
    return smoke_rc if run_info['stopped_clean'] else 1


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print('Interrupted; Colab session cleanup completed.', file=sys.stderr)
        raise SystemExit(130)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
