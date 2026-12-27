"""Install a local or CI runtime for this checkout, then remove older unused runtime dirs.

Run `<py> scripts/update_museum_runtime.py --local [--commit SHA] [--poll SEC] [--dry-run]`
or (with the playground closed) `<py> scripts/update_museum_runtime.py --run <GitHub run ID>`.
Requires git (plus gh for `--run`) and an existing museum-runtime.json with a prepared NeoForge runtime; never runs Gradle.
With `--local`, reuses `.local/javac-cache` when its manifest matches `<commit>` (else compiles via `javac_serial.py`),
unpacks resources from git, and if the playground client is open it prepares the runtime, prints a notice, and switches
the moment the client closes. Older runtimes still referenced by running Java processes are kept until unused.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
import tarfile
import time
import uuid
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
import headless_server as server


NET_ATTEMPTS = 4
NET_BACKOFF_S = (2, 5, 10)
TRANSIENT_NET_MARKERS = (
    'failed to connect', 'could not resolve host', 'connection reset', 'connection refused',
    'connection timed out', 'timed out', 'timeout', 'eof', 'tls', 'ssl', 'http 500',
    'http 502', 'http 503', 'http 504', 'network is unreachable', 'i/o timeout', 'error connecting',
)


def is_transient_net_error(text):
    low = (text or '').lower()
    return any(marker in low for marker in TRANSIENT_NET_MARKERS)


def run_retry(args, *, root=None, attempts=NET_ATTEMPTS, backoff=NET_BACKOFF_S, clean_dir=None):
    """Run a network CLI command, retrying transient network drops with backoff."""
    cwd = ROOT if root is None else root
    for attempt in range(1, attempts + 1):
        done = subprocess.run(args, cwd=cwd, text=True, encoding='utf-8', capture_output=True)
        if done.returncode == 0:
            return done.stdout.strip()
        msg = (done.stderr or done.stdout).strip()
        if attempt < attempts and is_transient_net_error(msg):
            if clean_dir is not None and Path(clean_dir).is_dir():
                shutil.rmtree(clean_dir, ignore_errors=True)
                Path(clean_dir).mkdir(parents=True, exist_ok=True)
            wait = backoff[min(attempt - 1, len(backoff) - 1)]
            print(f'network drop during {" ".join(args[:3])} ({attempt}/{attempts}); retrying in {wait}s: '
                  f'{msg.splitlines()[-1] if msg else "unknown"}', flush=True)
            time.sleep(wait)
            continue
        raise subprocess.CalledProcessError(done.returncode, args, output=done.stdout, stderr=done.stderr)


ROOT = Path(__file__).resolve().parent.parent
MAIN = server.COMMON
CONFIG = MAIN / '.local/experimental-map/museum-runtime.json'
BOOTSTRAP = ('clientRunClasspath.txt', 'clientRunVmArgs.txt', 'clientRunProgramArgs.txt')


def command(*args, root=ROOT):
    return subprocess.check_output(args, cwd=root, text=True, encoding='utf-8').strip()


BUILD_WORKFLOW = '.github/workflows/build.yml'
BUILD_RUNS = 20


def build_paths(root, ref):
    """Paths whose change makes GitHub run Build (on.push.paths of build.yml at ref)."""
    lines = command('git', 'show', f'{ref}:{BUILD_WORKFLOW}', root=root).splitlines()
    start = next(i for i, line in enumerate(lines) if line == '  push:') + 1
    paths, listed = [], False
    for line in lines[start:]:
        if not line.startswith('    '):
            break
        item = line.strip()
        if item == 'paths:':
            listed = True
        elif item.endswith(':'):
            listed = False
        elif listed and item.startswith('- '):
            paths.append(item[2:].strip().strip('\'"'))
    if not paths:
        raise ValueError(f'{BUILD_WORKFLOW} has no on.push.paths list')
    return paths


def run_matches(root, run, target, paths):
    """A Build run covers target when its commit is behind target and no Build path differs between the two."""
    if subprocess.run(['git', 'merge-base', '--is-ancestor', run['headSha'], target], cwd=root).returncode:
        return False
    return not command('git', 'diff', '--name-only', run['headSha'], target, '--', *paths, root=root)


def build_run(root, target):
    """The newest Build run whose commit matches target on every Build path. GitHub runs Build for the tip of a push
    whose range touches a Build path, so that tip can be a docs-only commit; a later docs-only push inherits it."""
    paths = build_paths(root, target)
    runs = json.loads(run_retry(['gh', 'run', 'list', '--workflow', 'build.yml', '--branch', 'main',
                                 '--json', 'databaseId,status,conclusion,headSha', '-L', str(BUILD_RUNS)], root=root))
    return next((run for run in runs if run_matches(root, run, target, paths)), None)


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8-sig'))


def inside(root, name):
    relative = PurePosixPath(name)
    if relative.is_absolute() or '..' in relative.parts or '\\' in name or ':' in name:
        raise ValueError(f'Unsafe archive path: {name}')
    target = root.joinpath(*relative.parts)
    if not target.resolve().is_relative_to(root.resolve()):
        raise ValueError(f'Archive path leaves its destination: {name}')
    return target


def require_closed():
    running = server.museum_clients()
    if running:
        raise ValueError('Close the running playground before updating its runtime: ' + ', '.join(running))


def runtime_dirs_in_use(dirs):
    """Running java PIDs whose command line names each runtime directory."""
    query = ('$ErrorActionPreference = "Stop"; [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false); '
             'ConvertTo-Json -Compress -InputObject @(Get-CimInstance Win32_Process '
             '-Filter "Name = \'java.exe\' OR Name = \'javaw.exe\'" | Select-Object ProcessId,CommandLine)')
    rows = json.loads(command('powershell.exe', '-NoProfile', '-Command', query))
    used = {path: [] for path in dirs}
    for row in rows:
        line = (row['CommandLine'] or '').lower()
        for path in dirs:
            if str(path).lower() in line or path.as_posix().lower() in line:
                used[path].append(row['ProcessId'])
    return used


def unpack_code(archive, mod):
    with zipfile.ZipFile(archive) as source:
        for entry in source.infolist():
            target = inside(mod, entry.filename)
            if entry.is_dir():
                target.mkdir(parents=True, exist_ok=True)
                continue
            if entry.filename.startswith(('assets/', 'data/')):
                raise ValueError('Compiled archive unexpectedly contains source resources.')
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(source.read(entry))


def unpack_resources(commit, hashes, mod):
    missing = set(hashes)
    for name, digest in hashes.items():
        inside(mod, name)
        if not name.startswith(('assets/', 'data/')) or len(digest) != 64:
            raise ValueError(f'Invalid resource manifest entry: {name}')
    # Archiving a subtree leaves the root .gitattributes (eol=lf) behind, so core.autocrlf=true would turn text into CRLF
    # and every hash would miss; keep the stored bytes.
    process = subprocess.Popen(['git', '-c', 'core.autocrlf=false', 'archive', f'{commit}:src/main/resources'], cwd=ROOT, stdout=subprocess.PIPE)
    try:
        with tarfile.open(fileobj=process.stdout, mode='r|') as source:
            for entry in source:
                if entry.name not in missing:
                    continue
                if not entry.isfile():
                    raise ValueError(f'Resource is not a regular file: {entry.name}')
                data = source.extractfile(entry).read()
                if hashlib.sha256(data).hexdigest() != hashes[entry.name]:
                    raise ValueError(f'CI resource hash mismatch: {entry.name}')
                target = inside(mod, entry.name)
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
                missing.remove(entry.name)
        # tarfile stops at the end-of-archive marker; drain git's trailing record padding so it can exit.
        process.stdout.read()
        if process.wait() != 0:
            raise ValueError('Could not read the matching resource tree from git.')
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate()
            process.wait()
    if missing:
        raise ValueError(f'{len(missing)} CI resources are absent from the matching commit.')


def prepare_runtime_skeleton(old_runtime, new_runtime, old_rel):
    """Copy launcher/dependency files from `old_runtime` to `new_runtime` (without `mod/`) and rewrite paths."""
    if new_runtime.resolve().is_relative_to(old_runtime):
        raise ValueError('The new runtime cannot be created inside the previous runtime.')
    shutil.copytree(old_runtime, new_runtime, ignore=lambda path, names: ['mod'] if Path(path) == old_runtime else [])
    for name in BOOTSTRAP:
        path = new_runtime / name
        content = path.read_text(encoding='utf-8-sig')
        for old, new in ((str(old_runtime).replace('\\', '\\\\'), str(new_runtime).replace('\\', '\\\\')),
                         (str(old_runtime), str(new_runtime)), (old_runtime.as_posix(), new_runtime.as_posix()),
                         (str(old_rel), new_runtime.relative_to(MAIN).as_posix())):
            content = content.replace(old, new)
        path.write_text(content, encoding='utf-8')


def parse_properties(text):
    props = {}
    for line in re.split(r'\r\n?|\n', text):
        line = line.lstrip(' \t\f')
        if not line or line.startswith(('#', '!')):
            continue
        match = re.fullmatch(r'([^=:\s\\]+)[ \t\f]*(?:[=:][ \t\f]*)?(.*)', line)
        if match:
            props[match.group(1)] = match.group(2).strip()
    return props


def expand_mods_toml(commit, root, mod):
    props = parse_properties(command('git', 'show', f'{commit}:gradle.properties', root=root))
    template = command('git', 'show', f'{commit}:src/main/templates/META-INF/neoforge.mods.toml', root=root)
    target = mod / 'META-INF/neoforge.mods.toml'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(re.sub(r'\$\{(\w+)\}', lambda match: props[match[1]], template) + '\n', encoding='utf-8', newline='\n')


def _extract_git_subdir(commit, subdir, root, mod, *, skip_bbmodel=False):
    process = subprocess.Popen(['git', '-c', 'core.autocrlf=false', 'archive', f'{commit}:{subdir}'],
                               cwd=root, stdout=subprocess.PIPE)
    count = 0
    try:
        with tarfile.open(fileobj=process.stdout, mode='r|') as source:
            for entry in source:
                if not entry.isfile():
                    continue
                if skip_bbmodel and (entry.name.startswith('.cache/') or entry.name.endswith('.bbmodel')):
                    continue
                target = inside(mod, entry.name)
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(source.extractfile(entry).read())
                count += 1
        process.stdout.read()
        if process.wait() != 0:
            raise ValueError(f'Could not read {subdir} from git commit {commit}.')
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate()
            process.wait()
    return count


def unpack_resources_from_git(commit, root, mod):
    count = _extract_git_subdir(commit, 'src/main/resources', root, mod, skip_bbmodel=True)
    has_gen = subprocess.run(['git', 'cat-file', '-e', f'{commit}:src/generated/resources'],
                             cwd=root, capture_output=True).returncode == 0
    if has_gen:
        count += _extract_git_subdir(commit, 'src/generated/resources', root, mod, skip_bbmodel=True)
    return count


def manifest_matches_commit(manifest_path, commit, root):
    """True when a javac-cache manifest's SHA-256 table matches every `.java` file in `<commit>:src/main/java`."""
    if not manifest_path.is_file():
        return False
    recorded = {}
    for line in manifest_path.read_text(encoding='utf-8', errors='replace').splitlines():
        parts = line.strip().split(' ', 1)
        if len(parts) == 2:
            recorded[parts[1]] = parts[0]
    if not recorded:
        return False
    process = subprocess.Popen(['git', '-c', 'core.autocrlf=false', 'archive', f'{commit}:src/main/java'],
                               cwd=root, stdout=subprocess.PIPE)
    seen = set()
    try:
        with tarfile.open(fileobj=process.stdout, mode='r|') as source:
            for entry in source:
                if not entry.isfile() or not entry.name.endswith('.java'):
                    continue
                digest = hashlib.sha256(source.extractfile(entry).read()).hexdigest()
                if recorded.get(entry.name) != digest:
                    return False
                seen.add(entry.name)
        process.stdout.read()
        if process.wait() != 0:
            return False
    finally:
        process.stdout.close()
        if process.poll() is None:
            process.terminate()
            process.wait()
    return seen == set(recorded)


def find_cached_classes(commit, root):
    """Return (classes_dir, cache_tag) if a preferred `.local/javac-cache/*` manifest matches `commit`, else (None, None)."""
    cache_root = MAIN / '.local/javac-cache'
    if not cache_root.is_dir():
        return None, None
    preferred = [MAIN.name]
    if root.name not in preferred:
        preferred.append(root.name)
    for tag in preferred:
        cache_dir = cache_root / tag
        classes = cache_dir / 'classes'
        if (classes / 'io/github/longshou/mcyukkuri/MCYukkuri.class').is_file() and manifest_matches_commit(
                cache_dir / 'manifest', commit, root):
            return classes, tag
    return None, None


def ensure_local_classes(commit, root, *, dry_run=False):
    classes, tag = find_cached_classes(commit, root)
    if classes is not None:
        return classes, f'javac-cache:{tag}'
    if dry_run:
        return None, 'would-compile'
    head = command('git', 'rev-parse', 'HEAD', root=root)
    if head != commit:
        raise ValueError(f'No cached classes for {commit[:12]} and {root} is at {head[:12]}; checkout/ff it first.')
    if command('git', 'diff', '--name-only', 'HEAD', '--', 'src/main/java', 'gradle.properties', root=root):
        raise ValueError('Uncommitted Java/gradle.properties changes present; commit them before building a local runtime.')
    print(f'Compiling {commit[:12]} via javac_serial.py (incremental, no Gradle)...', flush=True)
    subprocess.run([sys.executable, str(root / 'scripts/javac_serial.py'), str(root)], cwd=root, check=True)
    classes, tag = find_cached_classes(commit, root)
    if classes is None:
        raise ValueError(f'Local compile succeeded but no matching javac-cache classes were found for {commit[:12]}.')
    return classes, f'compiled:{tag}'


def copy_classes(src, dst):
    """Copy compiled classes (never hardlink: incremental javac writes into its cache directory)."""
    count = 0
    for path in sorted(src.rglob('*')):
        if not path.is_file():
            continue
        target = dst / path.relative_to(src)
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, target)
        count += 1
    return count


def validate_runtime_base(config):
    old_runtime = (MAIN / config['runtime']).resolve()
    if old_runtime.parent != (MAIN / '.local/setup').resolve() or not old_runtime.name.startswith('runtime-'):
        raise ValueError('The existing prepared runtime must be a runtime-* directory directly inside .local/setup.')
    if not all((old_runtime / name).is_file() for name in BOOTSTRAP):
        raise ValueError('The existing NeoForge runtime is incomplete; prepare its dependencies first.')
    return old_runtime


def switch_runtime(config, original_config, new_runtime, runtimes, commit, run_value, update, *,
                   wait_open=False, poll=5, extra=None):
    running = server.museum_clients()
    if running:
        if not wait_open:
            raise ValueError('Close the running playground before updating its runtime: ' + ', '.join(running))
        print(f'Prepared runtime {new_runtime.name} for {commit[:12]}; playground client is open '
              f'({", ".join(running)}). Waiting to switch the moment it closes (polling every {poll}s)...', flush=True)
        server.wait_closed(wait=True, poll=poll)
    if CONFIG.read_bytes() != original_config:
        raise ValueError('Playground configuration changed during preparation; the new runtime is preserved but not selected.')
    options = MAIN / '.local/experimental-map/museum/options.txt'
    options.parent.mkdir(parents=True, exist_ok=True)
    lines = options.read_text(encoding='utf-8-sig').splitlines() if options.exists() else []
    lines = [line for line in lines if not line.startswith('soundCategory_music:')]
    lines.append('soundCategory_music:0.0')
    options.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    config.update(runtime=new_runtime.relative_to(MAIN).as_posix(), commit=commit, run=run_value)
    if extra:
        config.update(extra)
    pending = update / 'museum-runtime.json'
    pending.write_text(json.dumps(config, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    os.replace(pending, CONFIG)
    readback = read_json(CONFIG)
    if readback['commit'] != commit or (MAIN / readback['runtime']).resolve() != new_runtime.resolve():
        raise ValueError('Runtime configuration readback did not match the installed runtime.')
    in_use = runtime_dirs_in_use(runtimes)
    for path in runtimes:
        if in_use[path]:
            print(f'kept {path}: in use by PID {", ".join(str(pid) for pid in in_use[path])}')
        else:
            shutil.rmtree(path)
            print(f'Previous runtime removed: {path}')
    shutil.rmtree(update, ignore_errors=True)


def install_local(args):
    t0 = time.monotonic()
    commit = command('git', 'rev-parse', args.commit or 'HEAD', root=ROOT)
    original_config = CONFIG.read_bytes()
    config = json.loads(original_config.decode('utf-8-sig'))
    old_runtime = validate_runtime_base(config)
    classes, classes_source = ensure_local_classes(commit, ROOT, dry_run=args.dry_run)
    running = server.museum_clients()
    if args.dry_run:
        state = f'open ({", ".join(running)}) -> would prepare and wait to switch' if running else 'closed -> would switch immediately'
        print(f'dry run: local runtime for {commit[:12]} from {old_runtime.name}; classes={classes_source}; '
              f'client {state} ({time.monotonic() - t0:.1f}s)')
        return
    runtimes = sorted(path for path in (MAIN / '.local/setup').glob('runtime-*') if path.is_dir())
    suffix = f'{commit[:12]}-{uuid.uuid4().hex[:8]}'
    update = MAIN / '.local/experimental-map/updates' / suffix
    update.mkdir(parents=True)
    new_runtime = MAIN / '.local/setup' / f'runtime-{suffix}'
    prepare_runtime_skeleton(old_runtime, new_runtime, config['runtime'])
    mod = new_runtime / 'mod'
    mod.mkdir()
    class_count = copy_classes(classes, mod)
    resource_count = unpack_resources_from_git(commit, ROOT, mod)
    expand_mods_toml(commit, ROOT, mod)
    if not (mod / 'META-INF/neoforge.mods.toml').is_file() or not (mod / 'io/github/longshou/mcyukkuri/MCYukkuri.class').is_file():
        raise ValueError('Local runtime has no NeoForge mod metadata or compiled MCYukkuri.class.')
    receipt = {'commit': commit, 'source': 'local', 'classes_source': classes_source,
               'classes_copied': class_count, 'resources_copied': resource_count}
    (new_runtime / 'mcyukkuri-runtime.json').write_text(json.dumps(receipt, indent=2) + '\n', encoding='utf-8')
    switch_runtime(config, original_config, new_runtime, runtimes, commit, 'local', update,
                   wait_open=True, poll=args.poll, extra={'source': 'local'})
    print(f'Installed local runtime {commit[:12]} ({classes_source}; {class_count} classes, '
          f'{resource_count} resources) in {time.monotonic() - t0:.1f}s.')
    print('Background music muted; other sound categories preserved.')
    print('Launch with 启动动作博物馆.cmd. In-game behavior still needs your playthrough.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--run', type=int, help='Successful GitHub Build run whose commit matches this main checkout')
    mode.add_argument('--local', action='store_true', help='Assemble runtime from locally compiled classes and git resources (no Gradle)')
    parser.add_argument('--commit', help='Target commit for --local (default: HEAD)')
    parser.add_argument('--poll', type=int, default=5, help='Seconds between playground-close polls when switching after preparation')
    parser.add_argument('--dry-run', action='store_true', help='Report what --local would do without modifying runtimes or config')
    args = parser.parse_args()
    if not CONFIG.is_file():
        parser.error('Existing .local/experimental-map/museum-runtime.json is required on the gameplay machine.')
    if args.local:
        install_local(args)
        return
    require_closed()
    if command('git', 'diff', '--name-only', 'HEAD', '--', 'scripts', 'src'):
        parser.error('Commit or preserve script/source changes before selecting a matching CI runtime.')
    checkout = command('git', 'rev-parse', 'HEAD')
    run = json.loads(run_retry(['gh', 'run', 'view', str(args.run), '--json', 'status,conclusion,headSha,headBranch,name,url']))
    if run['status'] != 'completed' or run['conclusion'] != 'success' or run['headBranch'] != 'main' or run['name'] != 'Build':
        parser.error('The selected run must be a completed successful main Build.')
    if not run_matches(ROOT, run, checkout, build_paths(ROOT, checkout)):
        parser.error('The selected run differs from this checkout in code, resources, scenes or build config.')
    # The Build of a docs-only head ran for an earlier push tip; its commit is the one the runtime and launcher record.
    commit = run['headSha']
    original_config = CONFIG.read_bytes()
    config = json.loads(original_config.decode('utf-8-sig'))
    old_runtime = validate_runtime_base(config)
    # Collected before the new runtime exists, so this lists exactly the directories the update may clean up.
    runtimes = sorted(path for path in (MAIN / '.local/setup').glob('runtime-*') if path.is_dir())
    suffix = f'{commit[:12]}-{uuid.uuid4().hex[:8]}'
    update = MAIN / '.local/experimental-map/updates' / suffix
    artifact = update / 'artifact'
    artifact.mkdir(parents=True)
    run_retry(['gh', 'run', 'download', str(args.run), '--name', f'mcyukkuri-runtime-{commit}', '--dir', str(artifact)],
              root=ROOT, clean_dir=artifact)
    manifest = read_json(artifact / 'runtime-manifest.json')
    if manifest.get('commit') != commit or not manifest.get('resources'):
        parser.error('The downloaded runtime manifest does not match the selected commit.')
    new_runtime = MAIN / '.local/setup' / f'runtime-{suffix}'
    prepare_runtime_skeleton(old_runtime, new_runtime, config['runtime'])
    mod = new_runtime / 'mod'
    mod.mkdir()
    unpack_code(artifact / 'compiled-runtime.zip', mod)
    unpack_resources(commit, manifest['resources'], mod)
    if not (mod / 'META-INF/neoforge.mods.toml').is_file() or not any(mod.rglob('*.class')):
        raise ValueError('CI runtime has no NeoForge mod metadata or compiled classes.')
    receipt = {'commit': commit, 'run': args.run, 'url': run['url'], 'resources_verified': len(manifest['resources']),
               'compiled_archive_sha256': hashlib.sha256((artifact / 'compiled-runtime.zip').read_bytes()).hexdigest()}
    (new_runtime / 'mcyukkuri-runtime.json').write_text(json.dumps(receipt, indent=2) + '\n', encoding='utf-8')
    switch_runtime(config, original_config, new_runtime, runtimes, commit, args.run, update,
                   wait_open=False, poll=args.poll, extra={'source': 'ci'})
    print(f'Installed CI runtime {commit}; verified {len(manifest["resources"])} resources.')
    print('Background music muted; other sound categories preserved.')
    print('Launch with 启动动作博物馆.cmd. In-game behavior still needs your playthrough.')


if __name__ == '__main__':
    try:
        main()
    except (ValueError, OSError, subprocess.CalledProcessError, KeyError, zipfile.BadZipFile, tarfile.TarError) as error:
        raise SystemExit(str(error)) from error
