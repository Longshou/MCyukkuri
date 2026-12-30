#!/usr/bin/env python
"""Package lifecycle for the lead (docs/roles/lead.md): start, land, runtime, status.

Run with PYTHONUTF8=1: <py> scripts/pkg.py <start|land|runtime|status> ...
Active packages live locally in `.local/pkg/active.json` (not committed). Every step fails loudly.

Subcommands:
    start <name> --title TEXT --files PATHS [--art] [--code] [--docs] [--overlap-ok]
        Requires a clean main checkout (`pull --ff-only`); unless `--overlap-ok`, refuses any hot shared layer
        (`scripts/hot_layers.json`) already declared by another active package or changed on another active package's
        branch (`origin/main...<branch>`) and any other overlapping `--files`,
        creates `.worktrees/<name>` from `origin/main` (`--code` sparse checkout omitting large `art/source/` &
        `standards/yukkuri-library/`; `--docs` sparse checkout of docs/wiki/scripts/Java, no brief skeleton), and
        writes `.local/refactor/briefs/<name>.md` when absent.
    land <name> [--scene ID ...] [--local-smoke] [--dry-run]
        Run from the main checkout (refused inside a worktree). Integrates `origin/main` (merge if branch has merges,
        else rebase), auto-re-exporting generated-output conflicts listed in `export.OUTPUTS` (aborting on hand-edited
        conflicts or dropped top-level JSON keys), runs `gates.py` (`where='land'`, including `javac_check.sh --full`,
        `check_doc_refs.py`, `export.py --check`), runs listed scenes via `colab_smoke.py --worktree` (falling back to
        local `smoke_museum.py` on Colab failure or `--local-smoke`), pushes `HEAD:main` (rebasing + re-running javac
        on push race), archives `.local/refactor/` briefs/reports + worktree `.local` notes to `.local/archive/refactor/`,
        fast-forwards main, removes the worktree/branch/javac-cache, and prunes old smoke runs when disk is low.
        `--dry-run` runs all checks on a temporary detached copy in `.local/tmp/pkg-dry-<name>` without pushing.
    runtime [--commit SHA] [--poll SEC] [--appear-timeout SEC] [--dry-run]
        Waits for the GitHub Build covering SHA (default `origin/main`, tracking newer pushes), waits for the user's
        playground client to close, fast-forwards main and installs via `update_museum_runtime.py --run <id>`.
    status
        Prints the active package registry (worktree, branch, ahead/dirty counts, report STATUS, kind/title/files), the
        non-generated files each package with a worktree changed, an `overlap:` line for every such file two or more
        packages changed, the changes outside a package's `--files`, a `hot layers:` section listing undeclared hot-file
        changes per active package and any hot file changed by two or more active branches, plus inconsistencies
        (missing worktree, unregistered worktree, DONE-not-landed). `land` prints the same `overlap:` warning for the
        landing package before rebasing (a warning only).
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import export  # noqa: E402  (generated-output map and re-run, next to the exporter table)
import gates  # noqa: E402  (the landing gate table)
import headless_server as server  # noqa: E402  (git common root, user-client detection)
import smoke_prune  # noqa: E402
import update_museum_runtime as installer  # noqa: E402  (Build run matching shared with the installer)

MAIN = server.COMMON
HOT_LAYERS = HERE / 'hot_layers.json'
PUSH_ATTEMPTS = 5
NET_ATTEMPTS = 4
NET_BACKOFF_S = (2, 5, 10)
TRANSIENT_NET_MARKERS = (
    'failed to connect', 'could not resolve host', 'connection reset', 'connection refused',
    'connection timed out', 'timed out', 'timeout', 'recv failure', 'send failure',
    'rpc failed', 'tls', 'ssl', 'schannel', 'gnutls', 'http 500', 'http 502', 'http 503',
    'http 504', 'http/2', 'unexpected disconnect', 'early eof', 'unable to access',
    'network is unreachable', 'remote end hung up',
)
# A rebase can leave export stamps STALE while every output is still correct (the inputs' or an exporter's code hash
# moved); land re-verifies those families and commits the refreshed stamps with this message.
REFRESH_MESSAGE = 'Exports: refresh stamps after rebase (verify PASS)'
EXPORT_FAIL = ('FAIL', 'MISSING', 'BLOCKED', 'STALE', 'MODIFIED')
STATUS_LINE = re.compile(r'^(\S+): (PASS|STALE|MODIFIED|FAIL|MISSING|BLOCKED|NO CHECK) ')
# `start --code` leaves the multi-GB art sources out of the checkout; `git sparse-checkout disable` brings them back.
# What the presentation gate (check_presentation.py) reads stays in: it runs on every Java change. The presentation data, face
# registry and motion tiers, and the few files the face timing and registry rules measure with; together about 10 MB.
SPARSE = ('/*', '!/standards/yukkuri-library/*', '/standards/yukkuri-library/*.md', '/standards/yukkuri-library/presentation/**', '/standards/yukkuri-library/expressions/**',
          '/standards/yukkuri-library/motions/**', '/standards/yukkuri-library/provenance/**',
          '/standards/yukkuri-library/interactions/toilet-contact/recipe.json', '/standards/yukkuri-library/components/common/face.json',
          '/standards/yukkuri-library/body-standard/recipe.json', '/standards/yukkuri-library/emotes/emotes.py',
          '/standards/yukkuri-library/subspecies/predator/assembled/remilia/animation-rig.json', '!/art/source/')
# `start --docs` is the lead's TODO and doc lane: the docs, the markdown they link to, and the inputs the doc checker reads
# (scripts/check_doc_refs.py itself, the scene registries, and the Java sources whose identifiers the docs name), plus what
# check_todo.py's scene list loads (all of scripts/, the village structures museum_fields reads, the presentation data);
# all of scripts/ also keeps the script-index gate honest (it lists .sh and .cjs scripts too).
DOCS_SPARSE = ('*.md', 'docs/', 'wiki/', 'scripts/', 'src/main/resources/data/minecraft/worldgen/structure/',
               'src/main/resources/assets/mcyukkuri/yukkuri_presentation/', 'src/main/java/', 'src/test/java/')


class Fail(SystemExit):
    def __init__(self, message):
        super().__init__(f'pkg: {message}')


def is_transient_net_error(text):
    low = (text or '').lower()
    return any(marker in low for marker in TRANSIENT_NET_MARKERS)


def git(cwd, *args, check=True, retry_net=False):
    attempts = NET_ATTEMPTS if retry_net else 1
    for attempt in range(1, attempts + 1):
        done = subprocess.run(['git', *args], cwd=cwd, text=True, encoding='utf-8', capture_output=True)
        if not done.returncode:
            return done.stdout.strip()
        msg = (done.stderr or done.stdout).strip()
        if retry_net and attempt < attempts and is_transient_net_error(msg):
            wait = NET_BACKOFF_S[min(attempt - 1, len(NET_BACKOFF_S) - 1)]
            print(f'pkg: git {args[0]} hit a transient network error ({attempt}/{attempts}); retrying in {wait}s: '
                  f'{msg.splitlines()[-1] if msg else "unknown"}', flush=True)
            time.sleep(wait)
            continue
        if check:
            raise Fail(f'git {" ".join(args)} (in {cwd}) failed: {msg}')
        return done.stdout.strip()


def worktree_path(name):
    return MAIN / '.worktrees' / name


def sparse_patterns(path):
    """This worktree's sparse-checkout patterns, or [] when it checks out everything."""
    done = subprocess.run(['git', 'sparse-checkout', 'list'], cwd=path, text=True, encoding='utf-8', capture_output=True)
    return done.stdout.splitlines() if done.returncode == 0 else []


def require_clean(path, what):
    dirty = git(path, 'status', '--porcelain')
    if dirty:
        raise Fail(f'{what} is dirty ({path}):\n{dirty}')


def require_main_branch():
    branch = git(MAIN, 'branch', '--show-current')
    if branch != 'main':
        raise Fail(f'main checkout is on {branch!r}, expected main')


def registry_path():
    return MAIN / '.local/pkg/active.json'


def load_registry():
    path = registry_path()
    return json.loads(path.read_text(encoding='utf-8')) if path.is_file() else {}


def save_registry(entries):
    path = registry_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + '.tmp')
    tmp.write_text(json.dumps(entries, indent=2, sort_keys=True, ensure_ascii=False) + '\n', encoding='utf-8', newline='\n')
    tmp.replace(path)


def owner_files(files):
    out = []
    for part in files.split(','):
        cleaned = part.strip().strip('`').replace('\\', '/').removeprefix('./')
        if cleaned:
            out.append(cleaned)
    return out


def load_hot_layers(path=HOT_LAYERS):
    """Repo-relative paths of the serialized hot shared layers (rule in docs/roles/lead.md)."""
    data = json.loads(Path(path).read_text(encoding='utf-8'))
    files = data.get('files')
    if not isinstance(files, list) or not all(isinstance(item, str) and item for item in files):
        raise Fail(f'{path}: expected a list of non-empty paths under "files"')
    return tuple(dict.fromkeys(files))


def declared_hot_files(files, hot_files):
    """Hot files covered by a package's declared `--files` (exact path, directory prefix or glob)."""
    owners = owner_files(files)
    return [hot for hot in hot_files if any(path_overlap(hot, owner) for owner in owners)]


def branch_diff_files(branch):
    """Paths committed on `branch` since its merge base with `origin/main`, or empty when the branch does not exist."""
    if subprocess.run(['git', 'rev-parse', '--verify', '--quiet', f'refs/heads/{branch}'],
                      cwd=MAIN, capture_output=True).returncode != 0:
        return set()
    return {path for path in git(MAIN, 'diff', '--name-only', f'origin/main...{branch}').splitlines() if path}


def active_changed_files(name, trees):
    """Files changed by an active package: its branch diff from origin/main, plus dirty/untracked edits if checked out."""
    wt = worktree_path(name)
    if name in trees and wt.is_dir():
        return changed_files(wt)
    return branch_diff_files(trees.get(name, name))


def path_overlap(a, b):
    """True when two owner paths can touch one file: equal, one a directory prefix of the other, or a glob matching the other
    (a glob without a slash matches the file name at any depth, like .gitignore)."""
    a, b = a.rstrip('/'), b.rstrip('/')
    if a == b:
        return True
    for pattern, path in ((a, b), (b, a)):
        if any(ch in pattern for ch in '*?['):
            if re.fullmatch(gates.glob_regex(pattern), path):
                return True
            if '/' not in pattern and re.fullmatch(gates.glob_regex(pattern), path.rsplit('/', 1)[-1]):
                return True
        elif path.startswith(pattern + '/'):
            return True
    return False


def check_hot_layers(name, files, entries, trees=None, hot_files=None):
    """Refuse a package whose `--files` covers a hot shared layer already declared or changed by another active package.
    `--overlap-ok` skips this check like the ordinary overlap check (no execution limits, docs/roles/lead.md)."""
    hot_files = load_hot_layers() if hot_files is None else hot_files
    wanted = declared_hot_files(files, hot_files)
    if not wanted:
        return
    trees = worktrees() if trees is None else trees
    others = [other for other in sorted(set(entries) | set(trees)) if other != name]
    declared_by_other = {
        other: set(declared_hot_files(entries[other].get('files', ''), wanted))
        for other in others if other in entries
    }
    changed_by_other = {other: active_changed_files(other, trees) for other in others}
    clashes = []
    for hot in wanted:
        holders = []
        for other in others:
            declared = hot in declared_by_other.get(other, ())
            changed = hot in changed_by_other[other]
            if declared and changed:
                holders.append(f'{other} (declared, changed on branch)')
            elif declared:
                holders.append(f'{other} (declared)')
            elif changed:
                holders.append(f'{other} (changed on branch)')
        if holders:
            clashes.append(f'{hot} -> {", ".join(holders)}')
    if clashes:
        raise Fail(f'{name}: hot shared layer(s) already held by active package(s): ' + '; '.join(clashes)
                   + '; pass --overlap-ok to run them in parallel')


def check_overlap(name, files, entries):
    """Refuse a package whose owner files another active package claims; the files must be coordinated first."""
    clashes = [f'{mine} / {theirs} ({other})'
               for other, entry in sorted(entries.items()) if other != name
               for mine in owner_files(files) for theirs in owner_files(entry.get('files', ''))
               if path_overlap(mine, theirs)]
    if clashes:
        raise Fail(f'{name}: owner files overlap active package(s): ' + '; '.join(clashes)
                   + '; coordinate with the other owner, or rerun with --overlap-ok')


def setting_cards(files, text):
    """The setting cards (`wiki/setting/README.md` rows) whose code or source folders the owner files touch."""
    paths = [f'/{part.strip().replace(chr(92), "/").strip("/")}/' for part in files.split(',') if part.strip()]
    cards = []
    for name, when, folders in re.findall(r'^\| \[[^\]]+\]\(([\w-]+\.md)\) \| ([^|]+) \| ([^|]+) \|$', text, re.M):
        if any(f'/{folder.strip("/")}/' in path for folder in re.findall(r'`([^`]+)`', folders) for path in paths):
            cards.append((name, when.strip()))
    return cards


def cmd_start(args):
    name = args.name
    if args.docs and (args.code or args.art):
        raise Fail('--docs makes a docs-only sparse worktree and no brief skeleton; drop --code/--art')
    require_main_branch()
    require_clean(MAIN, 'main checkout')
    git(MAIN, 'pull', '--ff-only')
    wt = worktree_path(name)
    if wt.exists() or git(MAIN, 'branch', '--list', name):
        raise Fail(f'worktree or branch {name} already exists')
    entries = load_registry()
    if name in entries:
        raise Fail(f'{registry_path()} already registers {name}')
    if not args.overlap_ok:
        check_hot_layers(name, args.files, entries)
        check_overlap(name, args.files, entries)
    patterns = DOCS_SPARSE if args.docs else SPARSE if args.code else ()
    if patterns:
        git(MAIN, 'worktree', 'add', '--no-checkout', '-b', name, str(wt), 'origin/main')
        git(wt, 'sparse-checkout', 'set', '--no-cone', *patterns)
        git(wt, 'checkout')
    else:
        git(MAIN, 'worktree', 'add', '-b', name, str(wt), 'origin/main')
    brief = MAIN / '.local/refactor/briefs' / f'{name}.md'
    if not args.docs and not brief.exists():
        art = ('Art / motion: role file `docs/roles/art.md` (self-check offline, then register previews via '
               '`preview.py faces|video|viewer` under `.local/previews/`).\n') if args.art else ''
        index = wt / 'wiki/setting/README.md'
        cards = setting_cards(args.files, index.read_text(encoding='utf-8')) if index.is_file() else []
        setting = ''.join(f'- `wiki/setting/{card}`: {when}\n' for card, when in cards) or '- (TODO: pick from `wiki/setting/README.md`)\n'
        brief.parent.mkdir(parents=True, exist_ok=True)
        brief.write_text(
            f'# {name} — {args.title}\n\n'
            f'Worktree `F:/yukkuri/.worktrees/{name}`. Role: (TODO: coder / art). Read `F:/yukkuri/AGENTS.md`, `docs/roles/<role>.md` and `.local/refactor/model-notes/`.\n'
            f'Owner files: {args.files}\n'
            f'{art}\n'
            '## Goal\n\n(TODO)\n\n'
            '## User words\n\n(TODO: verbatim acceptance wording)\n\n'
            f'## Setting\n\nRead before you design; keep the ones that fit, add what is missing.\n{setting}\n'
            '## Hard gates\n\n- (TODO: FLOOR / deaths / loops / conservation)\n\n'
            '## Scenes\n\n- (TODO: scene IDs)\n', encoding='utf-8', newline='\n')
        print(f'brief skeleton: {brief}')
    entries = load_registry()  # the checkout takes a minute, and a landing may have taken its package off meanwhile
    entries[name] = {'title': args.title, 'files': args.files, 'started': time.strftime('%Y-%m-%dT%H:%M'),
                     'kind': 'docs' if args.docs else 'code' if args.code else 'art' if args.art else 'full'}
    save_registry(entries)
    print(f'registered {name}: worktree {wt} on branch {name} from origin/main '
          f'{git(MAIN, "rev-parse", "--short", "origin/main")}; local registry {registry_path()}')


def dry_copy(name, wt):
    """Temporary detached copy for land --dry-run; rebasing it cannot move the package branch. A sparse package's copy
    keeps the same sparse patterns, so the dry run costs no more disk than the worktree."""
    tmp = MAIN / '.local/tmp' / f'pkg-dry-{name}'
    if tmp.exists():
        raise Fail(f'temp copy already exists: {tmp}')
    tmp.parent.mkdir(parents=True, exist_ok=True)
    commit = git(wt, 'rev-parse', 'HEAD')
    patterns = sparse_patterns(wt)
    if patterns:
        git(MAIN, 'worktree', 'add', '--no-checkout', '--detach', str(tmp), commit)
        git(tmp, 'sparse-checkout', 'set', '--no-cone', *patterns)
        git(tmp, 'checkout')
    else:
        git(MAIN, 'worktree', 'add', '--detach', str(tmp), commit)
    return tmp


def drop_worktree(path):
    """Remove a worktree that holds no uncommitted state; never leave it silently."""
    done = subprocess.run(['git', 'worktree', 'remove', '--force', str(path)], cwd=MAIN, text=True, capture_output=True)
    if done.returncode:
        git(MAIN, 'worktree', 'prune')
        if path.exists():
            raise Fail(f'cannot remove {path}: {(done.stderr or done.stdout).strip()}')
    if not path.exists():
        shutil.rmtree(MAIN / '.local/javac-cache' / path.name, ignore_errors=True)


def run_land_smoke(tree, scenes, local_smoke=False):
    """Run smoke for `pkg.py land`: Colab warm pool by default, with `--local-smoke` or loud fallback on Colab allocation failure."""
    if not local_smoke:
        colab_script = tree / 'scripts/colab_smoke.py'
        if not colab_script.is_file():
            print(f'pkg: WARNING: {colab_script} not present on this tree; falling back to local smoke_museum.py',
                  file=sys.stderr, flush=True)
        else:
            print(f'smoke (Colab): {" ".join(scenes)}', flush=True)
            proc = subprocess.Popen(
                [sys.executable, '-u', str(colab_script), '--worktree', str(tree), *scenes],
                cwd=tree, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                text=True, encoding='utf-8', errors='replace',
            )
            unavailable_reason = None
            for line in proc.stdout:
                sys.stdout.write(line)
                sys.stdout.flush()
                if line.startswith('COLAB_UNAVAILABLE:'):
                    unavailable_reason = line.removeprefix('COLAB_UNAVAILABLE:').strip()
            code = proc.wait()
            if code == 0:
                return
            if unavailable_reason is None:
                print(f'pkg: colab_smoke.py exited {code}; not landing', file=sys.stderr)
                raise SystemExit(code)
            print(f'pkg: WARNING: Colab smoke unavailable ({unavailable_reason}); falling back to local smoke_museum.py!',
                  file=sys.stderr, flush=True)

    print(f'smoke (local): {" ".join(scenes)}', flush=True)
    code = subprocess.run([sys.executable, str(tree / 'scripts/smoke_museum.py'), '--worktree', str(tree), *scenes], cwd=tree).returncode
    if code:
        print(f'pkg: smoke_museum.py exited {code}; not landing', file=sys.stderr)
        raise SystemExit(code)


def is_stamp(path):
    """True for one family's export stamp (`art/registry/stamps/**.json`), which only the export pipeline writes."""
    return path.startswith(export.STAMP_DIR + '/') and path.endswith('.json')


def is_generated(path):
    """True for an export stamp or an output the export ledger owns: every package that re-exports rewrites these, so
    two packages touching one is expected churn, not an edit to the same source."""
    return is_stamp(path) or export.declared(path, export.OUTPUTS)


def changed_files(tree):
    """Every file this package changed: committed since origin/main, plus uncommitted and untracked files."""
    paths = set(git(tree, 'diff', '--name-only', 'origin/main...HEAD').splitlines())
    paths |= set(git(tree, 'diff', '--name-only', 'HEAD').splitlines())
    # `git status`, not `ls-files --others`: the latter walks a sparse worktree's 95000 voice files for minutes.
    paths |= {line[3:] for line in git(tree, '--no-optional-locks', 'status', '--porcelain', '--untracked-files=all',
                                       '--no-renames').splitlines() if line.startswith('?? ')}
    return {path for path in paths if path}


def package_files(tree):
    """The non-generated files a package changed, sorted."""
    return sorted(path for path in changed_files(tree) if not is_generated(path))


def overlap_lines(files_by_name, focus=None):
    """`overlap: PATH (a, b)` for every non-generated file two or more packages changed, sorted by path; `focus` keeps
    only the lines naming one package."""
    holders = {}
    for name, files in files_by_name.items():
        for path in files:
            holders.setdefault(path, []).append(name)
    return [f'overlap: {path} ({", ".join(sorted(names))})'
            for path, names in sorted(holders.items())
            if len(names) > 1 and (focus is None or focus in names)]


def outside_files(files, declared):
    """Changed paths the package's declared `--files` do not cover."""
    owners = owner_files(declared)
    return [path for path in files if not any(path_overlap(path, owner) for owner in owners)]


def hot_layer_lines(entries, raw_by_name, hot_files=None):
    """Lines for `status`'s `hot layers:` section: per active package, hot files its branch changes without declaring
    them, plus any hot file changed by two or more active branches."""
    hot_files = load_hot_layers() if hot_files is None else hot_files
    hot_set = set(hot_files)
    lines = []
    holders = {}
    for name in sorted(raw_by_name):
        changed_hot = sorted(path for path in raw_by_name[name] if path in hot_set)
        if not changed_hot:
            continue
        for path in changed_hot:
            holders.setdefault(path, []).append(name)
        entry = entries.get(name)
        declared = set(declared_hot_files(entry.get('files', ''), changed_hot)) if entry else set()
        undeclared = [path for path in changed_hot if path not in declared]
        if undeclared:
            lines.append(f'{name}: undeclared: {", ".join(undeclared)}')
    for path, names in sorted(holders.items()):
        if len(names) > 1:
            lines.append(f'conflict: {path} ({", ".join(sorted(names))})')
    return lines


def warn_overlaps(name, tree, entries):
    """Print status's `overlap:` lines for the package about to land. A warning only: two packages may legitimately
    share a generated output, and the landing still decides on its own gates."""
    files_by_name = {name: package_files(tree)}
    for other in sorted(entries):
        other_tree = worktree_path(other)
        if other != name and other_tree.is_dir():
            files_by_name[other] = package_files(other_tree)
    for line in overlap_lines(files_by_name, focus=name):
        print(line, flush=True)


def status_path(line):
    """Path of one `git status --porcelain` line; git() strips the leading space of the first line."""
    return line[3:] if len(line) > 2 and line[2] == ' ' else line[2:]


def export_status(lines):
    """{family: (status, line)} from export.py's one result line per family."""
    found = {}
    for line in lines:
        hit = STATUS_LINE.match(line)
        if hit:
            found[hit.group(1)] = (hit.group(2), line)
    return found


def run_export(tree, args):
    """Run export.py against `tree`, showing its output as it arrives; returns (exit code, output lines)."""
    print(f'export: {" ".join(args)}', flush=True)
    proc = subprocess.Popen([sys.executable, '-u', str(tree/'scripts/export.py'), *args], cwd=tree,
                            env={**os.environ, 'PYTHONUTF8': '1'},
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding='utf-8', errors='replace')
    lines = []
    with proc.stdout:
        for line in proc.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
            lines.append(line)
    return proc.wait(), lines


def refresh_stamps(tree, gate):
    """Check exported outputs against stamps without blocking landings on STALE stamps whose output is unchanged.
    Daily refresh (`export.py --verify --stale --jobs 3`) restamps them in one batch. MODIFIED outputs, broken families,
    or STALE stamps without verified unchanged output stop the landing."""
    start = time.monotonic()
    absent = [need for need in gate.needs if not (tree/need).exists()]
    if absent:
        if sparse_patterns(tree):
            print('export check: disabling the sparse checkout so the exporters can read standards/ and art/source/', flush=True)
            git(tree, 'sparse-checkout', 'disable')
        absent = [need for need in gate.needs if not (tree/need).exists()]
        if absent:
            raise Fail(f'export-check: {", ".join(absent)} missing from this checkout')
    code, lines = run_export(tree, ['--check', '--allow-stale'])
    found = export_status(lines)
    if code and not found:
        raise Fail(f'export.py --check exited {code} without a family status')
    modified = sorted(name for name, (status, _) in found.items() if status == 'MODIFIED')
    broken = sorted(name for name, (status, _) in found.items() if status in ('FAIL', 'MISSING', 'BLOCKED'))
    if modified:
        raise Fail('hand-edited export output: ' + ', '.join(modified) + '; re-export or revert it, then rerun land')
    if broken:
        raise Fail('export check failed: ' + ', '.join(broken) + '; re-export with `export.py --changed origin/main --write`')
    stale_unchanged = sorted(name for name, (status, line) in found.items() if status == 'STALE' and 'output unchanged;' in line)
    stale_other = sorted(name for name, (status, line) in found.items() if status == 'STALE' and 'output unchanged;' not in line)
    if stale_other:
        raise Fail(f'export check stale without verified unchanged output: {", ".join(stale_other)}; '
                   'run `export.py --verify --stale --jobs 3` or `--changed origin/main --write`')
    if code:
        raise Fail(f'export.py --check exited {code}; see the lines above')
    elapsed = time.monotonic() - start
    if stale_unchanged:
        print(f'export check: {len(stale_unchanged)} STALE family(ies) with unchanged output (deferred to daily refresh): '
              f'{", ".join(stale_unchanged)} ({elapsed:.1f}s)', flush=True)
    else:
        print(f'export check: PASS in {elapsed:.1f}s', flush=True)


def check_tree(tree, scenes, local_smoke=False, sync_info=None):
    """The landing gates of scripts/gates.py for this tree's changes, then the requested smoke scenes (never the whole
    battery). Passing gates are cached by git tree hash. When origin/main moved only on disjoint files, slow gates that
    already passed on the author's branch tree are skipped (CI Build verifies the merged result); touching files run
    incremental javac + unit tests (no --full). A selected export-check gate runs here to refresh STALE stamps."""
    t0 = time.monotonic()
    changed = gates.changed_paths(tree, 'origin/main')
    selected = gates.select(changed, 'land', tree=tree)
    skip = []
    if sync_info and sync_info.get('main_moved') and sync_info.get('files_apart'):
        prev_cached = gates.load_gate_cache(sync_info.get('branch_tree'))
        # Skip slow gates the author already passed on the pre-sync branch tree; never skip one that was never run.
        for gate in selected:
            if not gate.quick and gate.name in prev_cached:
                skip.append(gate.name)
        if skip:
            print(f'main moved on disjoint files; running quick gates only (skipping pre-checked: {", ".join(skip)}); '
                  'CI Build verifies the merged tree', flush=True)
    export_gate = next((gate for gate in selected if gate.name == 'export-check' and gate.name not in skip), None)
    if export_gate is not None:
        tree_hash = gates.clean_tree_hash(tree)
        if tree_hash and 'export-check' in gates.load_gate_cache(tree_hash):
            print(f'CACHED export-check (tree {tree_hash[:9]})', flush=True)
            skip.append('export-check')
        else:
            refresh_stamps(tree, export_gate)
            post_hash = gates.clean_tree_hash(tree)
            if post_hash:
                gates.record_gate_pass(tree, 'export-check', tree_hash=post_hash)
            skip.append('export-check')
    if gates.run_gates(changed, 'land', tree=tree, rev='origin/main', skip=tuple(skip)):
        raise Fail('gates.py failed')
    print(f'check_tree gates finished in {time.monotonic() - t0:.1f}s', flush=True)
    if scenes:
        run_land_smoke(tree, scenes, local_smoke=local_smoke)


def rescue(name, wt):
    """Copy the worktree-local notes and reports into the main checkout's monthly archive. Workers write them relative to
    the worktree, and land deletes the worktree; never overwrite an archived copy."""
    root = MAIN / '.local/archive/refactor' / time.strftime('%Y-%m') / f'{name}-worktree-local'
    copied = []
    for source, folder in ((wt / '.local/refactor', 'refactor'), (wt / '.local/reports', 'reports')):
        if not source.is_dir():
            continue
        paths = source.rglob('*') if folder == 'refactor' else source.glob('*.md')
        for path in sorted(paths):
            if not path.is_file():
                continue
            dest, serial = root / folder / path.relative_to(source), 2
            while dest.exists():
                dest = dest.with_name(f'{dest.stem}-{serial}{dest.suffix}')
                serial += 1
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, dest)
            copied.append(dest)
    if copied:
        print(f'rescued {len(copied)} worktree-local file(s) to {root.relative_to(MAIN).as_posix()}:', flush=True)
        for dest in copied:
            print(f'  {dest.relative_to(root).as_posix()}', flush=True)
    return copied


def archive_notes(name):
    """Move this package's brief and report (with their -review files) into the monthly archive, never overwriting."""
    if name.startswith('_'):
        return []
    month = time.strftime('%Y-%m')
    moved = []
    for folder in ('briefs', 'reports'):
        for suffix in ('', '-review'):
            path = MAIN / '.local/refactor' / folder / f'{name}{suffix}.md'
            if not path.is_file():
                continue
            target = MAIN / '.local/archive/refactor' / month / folder
            target.mkdir(parents=True, exist_ok=True)
            dest, serial = target / path.name, 2
            while dest.exists():
                dest = target / f'{path.stem}-{serial}{path.suffix}'
                serial += 1
            path.rename(dest)
            moved.append(dest)
    return moved


GIT_ENV = {**os.environ, 'GIT_EDITOR': 'true'}


def unmerged(tree):
    return git(tree, 'diff', '--name-only', '--diff-filter=U').splitlines()


def json_keys(tree, stage, path):
    """Top-level keys of a JSON object: an index stage of a conflicted file ('1' base, '2' ours, '3' theirs), or the
    working-tree file when stage is None. A missing side or a non-object file has none."""
    if stage is None:
        raw = (tree/path).read_bytes() if (tree/path).exists() else b''
    else:
        shown = subprocess.run(['git', 'show', f':{stage}:{path}'], cwd=tree, capture_output=True)
        raw = shown.stdout if shown.returncode == 0 else b''
    try:
        data = json.loads(raw.decode('utf-8-sig'))
    except ValueError:
        return set()
    return set(data) if isinstance(data, dict) else set()


def resolve_generated(tree, conflict, main_side):
    """Resolve a conflict whose files are all exporter-written: keep main's version, re-run the exporters that write
    them and stage the fresh output. A file the re-run does not rewrite, or one no exporter declares, stops instead.
    A stamp is never merged or re-run here: take either side, and the export check after the rebase re-verifies it."""
    stamps = [path for path in conflict if is_stamp(path)]
    if stamps:
        # A stamp main's side deleted (its family is gone) is resolved as a deletion; any other keeps main's bytes.
        stage = '2' if main_side == '--ours' else '3'
        deleted = [path for path in stamps if not any(
            line.split('\t', 1)[0].split()[2] == stage for line in git(tree, 'ls-files', '-u', '--', path).splitlines())]
        kept = [path for path in stamps if path not in deleted]
        if kept:
            git(tree, 'checkout', main_side, '--', *kept)
            git(tree, 'add', '--', *kept)
        if deleted:
            git(tree, 'rm', '-q', '-f', '--', *deleted)
        print(f'stamp conflict: {len(stamps)} stamp file(s); kept {main_side.lstrip("-")} side, '
              'the export check after the rebase re-verifies them', flush=True)
        conflict = [path for path in conflict if path not in stamps]
        if not conflict:
            return
    if sparse_patterns(tree):
        # The exporters read the standards sources a `start --code` checkout leaves out; nothing else in land needs them.
        print('generated conflict: disabling the sparse checkout so the exporters can read standards/ and art/source/', flush=True)
        git(tree, 'sparse-checkout', 'disable')
    try:
        owners = export.output_owners(conflict)
    except ValueError as error:
        raise Fail(f'{error}; a person resolves these files, then rerun land')
    print(f'generated conflict: {len(conflict)} file(s); keeping main\'s version and re-running '
          f'{", ".join(sorted(owners))}', flush=True)
    # Shared JSON maps (lang files, sounds.json) are partly hand-edited and exporters merge into them, so a key the branch
    # added by hand would vanish silently: remember the keys the branch added over the merge base and check them after.
    branch_stage = '3' if main_side == '--ours' else '2'
    added = {path: keys for path in conflict if path.endswith('.json')
             if (keys := json_keys(tree, branch_stage, path) - json_keys(tree, '1', path))}
    for path in conflict:
        git(tree, 'checkout', main_side, '--', path)
    main_bytes = {path: (tree/path).read_bytes() for path in conflict}
    # A family run always rebuilds the registry aggregates, so their paths are staged too.
    idents = list(dict.fromkeys([*owners, 'registries']))
    code = export.rerun(tree, idents)
    if code:
        raise Fail(f'export.py exited {code} while re-exporting {", ".join(sorted(owners))}')
    kept = [path for path in conflict if (tree/path).read_bytes() == main_bytes[path]]
    if kept:
        raise Fail('the re-export left main\'s version of ' + ', '.join(kept) + '; resolve by hand')
    lost = {path: sorted(keys - json_keys(tree, None, path)) for path, keys in added.items()}
    lost = {path: keys for path, keys in lost.items() if keys}
    if lost:
        raise Fail('the re-export dropped keys the branch added by hand: ' +
                   '; '.join(f'{path}: {", ".join(keys[:5])}' for path, keys in lost.items()) + '; resolve by hand')
    # Unstaged and untracked files are what the re-run wrote plus the conflicted files; stage them all, but stop on a
    # path the selected exporters do not declare (a hand-edited conflict or a missing OUTPUTS entry). The raw call
    # keeps the status columns of the first line, which git()'s strip would eat.
    status = subprocess.run(['git', 'status', '--porcelain=v1', '-z'], cwd=tree, text=True, encoding='utf-8',
                            capture_output=True, check=True).stdout.split('\0')
    written = [line[3:] for line in status if line and (line[0] == '?' or line[1] != ' ')]
    # A re-run restamps the families it pulled in as dependencies too; the export check after the rebase owns stamps.
    undeclared = [path for path in written if not is_stamp(path) and not export.declared(path, idents)]
    if undeclared:
        raise Fail('the re-export wrote files OUTPUTS does not declare: ' + ', '.join(undeclared) + '; resolve by hand')
    git(tree, 'add', '-A', '--', *conflict, *written)


def stale_skip_worktree(tree, message):
    """Clear the skip-worktree bit of files the refused checkout named. A stale bit hides a worktree file that differs from
    the index, so `git status` calls the tree clean while checkout will not overwrite it. Returns the cleared paths."""
    named = [line.strip() for line in message.splitlines() if line.startswith('\t') and line.strip()]
    if not named:
        return []
    flagged = [line[2:] for line in git(tree, 'ls-files', '-v', '--', *named).splitlines()
               if line.startswith('S')]
    if flagged:
        git(tree, 'update-index', '--no-skip-worktree', '--', *flagged)
    return flagged


def sync_rebase(tree):
    """Rebase onto origin/main, resolving exporter-written conflicts commit by commit; `--ours` is main's side. A
    conflict that needs a person aborts the rebase, so the branch is left as it was and a rerun starts clean. A rebase that
    refuses to overwrite files `git status` calls clean hit a stale skip-worktree bit: clear it and retry once.
    Returns True if any conflict had to be resolved."""
    done = subprocess.run(['git', 'rebase', '--empty=drop', 'origin/main'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
    retried = False
    had_conflict = False
    while done.returncode:
        message = done.stderr or done.stdout
        if not retried and 'would be overwritten' in message and not git(tree, 'status', '--porcelain'):
            cleared = stale_skip_worktree(tree, message)
            if cleared:
                print('rebase refused to overwrite files git status calls clean (stale skip-worktree bits on '
                      + ', '.join(cleared) + '); cleared them and retry once', flush=True)
                retried = True
                done = subprocess.run(['git', 'rebase', '--empty=drop', 'origin/main'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
                continue
        conflict = unmerged(tree)
        if not conflict:
            subprocess.run(['git', 'rebase', '--abort'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
            raise Fail(f'git rebase origin/main failed: {message.strip()}')
        if any(not is_stamp(path) for path in conflict):
            had_conflict = True
        try:
            resolve_generated(tree, conflict, '--ours')
        except Fail:
            subprocess.run(['git', 'rebase', '--abort'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
            raise
        done = subprocess.run(['git', 'rebase', '--continue'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
    return had_conflict


def sync_merge(tree):
    """Merge origin/main into a branch built from merges, resolving exporter-written conflicts; `--theirs` is main's side.
    A conflict that needs a person aborts the merge, so a rerun starts clean. Returns True if any conflict was resolved."""
    done = subprocess.run(['git', 'merge', '--no-edit', 'origin/main'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
    had_conflict = False
    while done.returncode:
        conflict = unmerged(tree)
        if not conflict:
            subprocess.run(['git', 'merge', '--abort'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
            raise Fail(f'git merge origin/main failed: {(done.stderr or done.stdout).strip()}')
        if any(not is_stamp(path) for path in conflict):
            had_conflict = True
        try:
            resolve_generated(tree, conflict, '--theirs')
        except Fail:
            subprocess.run(['git', 'merge', '--abort'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
            raise
        done = subprocess.run(['git', 'merge', '--continue'], cwd=tree, env=GIT_ENV, text=True, encoding='utf-8', capture_output=True)
    return had_conflict


def sync_main(tree):
    """Bring the landing onto origin/main. A branch that already contains it is left alone; a branch built from merges
    merges origin/main instead of rebasing; any other branch rebases. Returns a summary dict describing whether
    origin/main moved and whether both sides touched disjoint non-stamp files."""
    branch_tree = git(tree, 'rev-parse', 'HEAD^{tree}')
    if not subprocess.run(['git', 'merge-base', '--is-ancestor', 'origin/main', 'HEAD'], cwd=tree).returncode:
        return {'main_moved': False, 'files_apart': True, 'branch_tree': branch_tree}
    base = git(tree, 'merge-base', 'origin/main', 'HEAD')
    branch_files = {p for p in git(tree, 'diff', '--name-only', '--no-renames', base, 'HEAD').splitlines() if p and not is_stamp(p)}
    main_files = {p for p in git(tree, 'diff', '--name-only', '--no-renames', base, 'origin/main').splitlines() if p and not is_stamp(p)}
    t0 = time.monotonic()
    if git(tree, 'rev-list', '--merges', 'origin/main..HEAD'):
        had_conflict = sync_merge(tree)
    else:
        had_conflict = sync_rebase(tree)
    overlap = branch_files & main_files
    files_apart = (not had_conflict) and not overlap
    print(f'sync origin/main finished in {time.monotonic() - t0:.1f}s (files_apart={files_apart})', flush=True)
    return {'main_moved': True, 'files_apart': files_apart, 'branch_tree': branch_tree}


def push_landing(tree, name, pre_checked_tree=None):
    """Push HEAD:main, retrying transient network drops; on lost push race, sync onto origin/main and check again."""
    for attempt in range(1, PUSH_ATTEMPTS + 1):
        net_tries = 0
        while True:
            done = subprocess.run(['git', 'push', 'origin', 'HEAD:main'], cwd=tree, text=True, encoding='utf-8', capture_output=True)
            if not done.returncode:
                return git(tree, 'rev-parse', 'HEAD')
            raw_err = (done.stderr or done.stdout).strip()
            net_tries += 1
            if net_tries < NET_ATTEMPTS and is_transient_net_error(raw_err) and 'non-fast-forward' not in raw_err.lower() and 'rejected' not in raw_err.lower():
                wait = NET_BACKOFF_S[min(net_tries - 1, len(NET_BACKOFF_S) - 1)]
                print(f'{name}: push hit a transient network error ({net_tries}/{NET_ATTEMPTS}); retrying in {wait}s', flush=True)
                time.sleep(wait)
                continue
            break
        git(tree, 'fetch', '-q', 'origin', retry_net=True)
        # Worktrees share remote refs, so another landing may already have fetched the new tip: compare with HEAD, not the old ref.
        if not subprocess.run(['git', 'merge-base', '--is-ancestor', 'origin/main', 'HEAD'], cwd=tree).returncode:
            raise Fail(f'git push origin HEAD:main failed: {raw_err}')
        message = next((line.strip() for line in raw_err.splitlines()
                        if 'rejected' in line or line.startswith(('error:', 'fatal:'))), 'unknown')
        print(f'{name}: push rejected ({attempt}/{PUSH_ATTEMPTS}): {message}; origin/main moved to '
              f'{git(tree, "rev-parse", "--short", "origin/main")}, syncing the landing commits', flush=True)
        sync_info = sync_main(tree)
        if pre_checked_tree and sync_info.get('files_apart'):
            prev = gates.load_gate_cache(sync_info['branch_tree'])
            orig = gates.load_gate_cache(pre_checked_tree)
            if not prev and orig:
                sync_info['branch_tree'] = pre_checked_tree
        # The scene content already ran its smoke; only check according to whether files touched.
        check_tree(tree, [], sync_info=sync_info)
    raise Fail(f'{name}: push still rejected after {PUSH_ATTEMPTS} attempts')


def cmd_land(args):
    land_started = time.monotonic()
    name = args.name
    wt = worktree_path(name)
    if not wt.is_dir():
        raise Fail(f'no worktree {wt}')
    if Path.cwd().resolve().is_relative_to(wt.resolve()):
        # Windows keeps the directory busy when the shell that runs land sits inside it, and the worktree is left behind.
        raise Fail(f'run land from {MAIN} (the main checkout), not from inside the package worktree {wt}')
    require_clean(wt, 'worktree')
    require_main_branch()
    git(wt, 'fetch', '-q', 'origin', retry_net=True)
    warn_overlaps(name, wt, load_registry())
    tree = dry_copy(name, wt) if args.dry_run else wt
    head = None
    try:
        sync_info = sync_main(tree)
        check_tree(tree, args.scene, local_smoke=args.local_smoke, sync_info=sync_info)
        head = git(tree, 'rev-parse', 'HEAD')
    finally:
        if tree is not wt:
            drop_worktree(tree)
    if args.dry_run:
        print(f'dry run: {name} would land at {head} (checks passed in {time.monotonic() - land_started:.1f}s); no push/worktree/registry changes')
        return
    pushed = push_landing(tree, name, pre_checked_tree=sync_info.get('branch_tree') if sync_info else None)
    entries = load_registry()
    if entries.pop(name, None) is not None:
        save_registry(entries)
    git(MAIN, 'pull', '--ff-only', retry_net=True)
    rescue(name, wt)
    removed = False
    for attempt in range(2):
        done = subprocess.run(['git', 'worktree', 'remove', '--force', str(wt)], cwd=MAIN, text=True, capture_output=True)
        if done.returncode == 0:
            removed = True
            break
        git(MAIN, 'worktree', 'prune')
        if not wt.exists():
            removed = True
            break
        time.sleep(2)
    if not removed:
        print(f'pkg: worktree directory left over (locked?): {wt}', file=sys.stderr)
    git(MAIN, 'branch', '-d', name)
    shutil.rmtree(MAIN / '.local/javac-cache' / name, ignore_errors=True)
    notes = archive_notes(name)
    if notes:
        print(f'archived {len(notes)} package note(s) to {notes[0].parent.parent.relative_to(MAIN)}')
    print(f'landed {name}: pushed {pushed} ({time.monotonic() - land_started:.1f}s)')
    print(f'shed the large files of {smoke_prune.prune(quick=True)} old uncited smoke/capture runs')


def find_run(sha):
    out = installer.run_retry(['gh', 'run', 'list', '--workflow', 'build.yml', '--commit', sha,
                               '--json', 'databaseId,status,conclusion,headSha', '-L', '5'], root=MAIN)
    runs = json.loads(out)
    return runs[0] if runs else None


def finish_run(run):
    if run['conclusion'] not in ('success', 'cancelled'):
        log = subprocess.run(['gh', 'run', 'view', str(run['databaseId']), '--log-failed'], cwd=MAIN, text=True,
                             encoding='utf-8', capture_output=True).stdout.splitlines()
        print('\n'.join(log[-60:]))
        raise Fail(f'Build run {run["databaseId"]} for {run["headSha"]} ended {run["conclusion"]}')
    return run


def wait_build(sha, args, poll=60):
    """Wait for a Build run of sha itself: the target is the tip of a push that changed a Build path."""
    print(f'waiting for Build run of {sha[:9]}', flush=True)
    appear_deadline = time.monotonic() + args.appear_timeout
    while True:
        run = find_run(sha)
        if run is None and time.monotonic() > appear_deadline:
            raise Fail(f'no Build run for {sha} appeared within {args.appear_timeout}s')
        if run and run['status'] == 'completed':
            return finish_run(run)
        time.sleep(poll)


def wait_run(run, args, poll=60):
    """Wait for a Build run found for an earlier push tip, whose commit covers the target on every Build path."""
    print(f'waiting for Build run {run["databaseId"]} of {run["headSha"][:9]}', flush=True)
    while run['status'] != 'completed':
        time.sleep(poll)
        run = json.loads(installer.run_retry(
            ['gh', 'run', 'view', str(run['databaseId']), '--json', 'databaseId,status,conclusion,headSha'],
            root=MAIN))
    return finish_run(run)


def cmd_runtime(args):
    git(MAIN, 'fetch', '-q', 'origin', retry_net=True)
    if args.local:
        sha = git(MAIN, 'rev-parse', args.commit or 'origin/main')
        poll = args.poll if args.poll is not None else 5
        if args.dry_run:
            code = subprocess.run([sys.executable, str(HERE / 'update_museum_runtime.py'),
                                   '--local', '--commit', sha, '--dry-run'], cwd=MAIN).returncode
            if code:
                raise SystemExit(code)
            return
        require_main_branch()
        require_clean(MAIN, 'main checkout')
        if not args.commit:
            git(MAIN, 'merge', '--ff-only', sha)
        code = subprocess.run([sys.executable, str(MAIN / 'scripts/update_museum_runtime.py'),
                               '--local', '--commit', sha, '--poll', str(poll)], cwd=MAIN).returncode
        if code:
            raise SystemExit(code)
        return
    poll = args.poll if args.poll is not None else 60
    while True:
        sha = git(MAIN, 'rev-parse', args.commit or 'origin/main')
        covering = installer.build_run(MAIN, sha)
        if covering is None:
            run = wait_build(sha, args, poll=poll)
        else:
            if covering['headSha'] != sha:
                print(f'{sha[:9]} changes no Build path; its Build is run {covering["databaseId"]} of '
                      f'{covering["headSha"][:9]}', flush=True)
            run = wait_run(covering, args, poll=poll)
        if run['conclusion'] == 'cancelled':
            # A newer push cancels the older Build of the same branch; following main means following that push.
            git(MAIN, 'fetch', '-q', 'origin', retry_net=True)
            moved = git(MAIN, 'rev-parse', 'origin/main')
            if args.commit or moved == sha:
                raise Fail(f'Build run {run["databaseId"]} for {run["headSha"]} ended cancelled')
            print(f'Build run {run["databaseId"]} for {run["headSha"][:9]} was cancelled; following origin/main '
                  f'{moved[:9]}', flush=True)
            continue
        print(f'Build run {run["databaseId"]} succeeded; waiting for the museum client to close', flush=True)
        # Running smoke/capture servers keep the runtime dir they started with; the next update removes it once unused.
        server.wait_closed(poll=poll)
        if args.commit:
            break
        git(MAIN, 'fetch', '-q', 'origin', retry_net=True)
        moved = git(MAIN, 'rev-parse', 'origin/main')
        if moved == sha:
            break
        print(f'origin/main moved to {moved[:9]} while waiting; following it', flush=True)
    require_main_branch()
    require_clean(MAIN, 'main checkout')
    if args.dry_run:
        print(f'dry run: would ff main to {sha} and run update_museum_runtime.py --run {run["databaseId"]} '
              f'of {run["headSha"][:9]}')
        return
    git(MAIN, 'merge', '--ff-only', sha)
    code = subprocess.run([sys.executable, str(MAIN / 'scripts/update_museum_runtime.py'), '--run', str(run['databaseId'])], cwd=MAIN).returncode
    if code:
        raise SystemExit(code)


def report_status(name):
    path = MAIN / '.local/refactor/reports' / f'{name}.md'
    if not path.is_file():
        return None
    lines = [l for l in path.read_text(encoding='utf-8').splitlines() if l.startswith('STATUS:')]
    return lines[-1] if lines else '(report without STATUS line)'


def worktrees():
    found = {}
    block = {}
    for line in git(MAIN, 'worktree', 'list', '--porcelain').splitlines() + ['']:
        if not line:
            path = Path(block.get('worktree', ''))
            if block.get('branch') and path.parent == MAIN / '.worktrees':
                found[path.name] = block['branch'].removeprefix('refs/heads/')
            block = {}
        else:
            key, _, value = line.partition(' ')
            block[key] = value
    return found


def cmd_status(args):
    git(MAIN, 'fetch', '-q', 'origin')
    entries = load_registry()
    trees = worktrees()
    problems = []
    files_by_name = {}
    raw_by_name = {}
    for name in sorted(set(entries) | set(trees)):
        info = []
        entry = entries.get(name)
        if name in trees:
            wt = worktree_path(name)
            ahead = git(wt, 'rev-list', '--count', 'origin/main..HEAD')
            dirty = len(git(wt, 'status', '--porcelain').splitlines())
            info.append(f'worktree=yes branch={trees[name]} ahead={ahead} dirty={dirty}')
            raw_by_name[name] = changed_files(wt)
            files_by_name[name] = sorted(path for path in raw_by_name[name] if not is_generated(path))
        else:
            info.append('worktree=no')
            ahead = '0'
            raw_by_name[name] = branch_diff_files(name)
        report = report_status(name)
        info.append(f'report={report or "none"}')
        if entry:
            info.append(f'kind={entry["kind"]} started={entry["started"]} title={entry["title"]!r} files={entry["files"]}')
        else:
            info.append('no registry entry')
        print(f'{name}: ' + ' '.join(info))
        if name in trees and files_by_name[name]:
            print('  changed: ' + ', '.join(files_by_name[name]))
            outside = outside_files(files_by_name[name], entry['files']) if entry else []
            if outside:
                print('  outside --files: ' + ', '.join(outside))
        if entry and name not in trees:
            problems.append(f'{name}: registry entry without worktree')
        if name in trees and not entry:
            problems.append(f'{name}: worktree without registry entry (a package registered before the local registry)')
        if report == 'STATUS: DONE' and (name in trees or entry):
            problems.append(f'{name}: report DONE but not landed (ahead={ahead})')
    for line in overlap_lines(files_by_name):
        print(line)
    hot_lines = hot_layer_lines(entries, raw_by_name)
    print('hot layers:' if hot_lines else 'hot layers: none')
    for line in hot_lines:
        print(f'  {line}')
    print('inconsistencies:' if problems else 'inconsistencies: none')
    for problem in problems:
        print(f'  {problem}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    p = sub.add_parser('start', help='register the package locally, create the worktree and a brief skeleton')
    p.add_argument('name')
    p.add_argument('--title', required=True)
    p.add_argument('--files', required=True)
    p.add_argument('--art', action='store_true', help='art/motion package: brief points at docs/roles/art.md')
    p.add_argument('--code', action='store_true', help='sparse worktree without standards/yukkuri-library/ and art/source/')
    p.add_argument('--docs', action='store_true', help='sparse docs-only worktree (docs, wiki, markdown, the doc checker and its inputs); no brief')
    p.add_argument('--overlap-ok', action='store_true',
                   help='register even though non-hot owner files overlap another active package (hot shared layers in scripts/hot_layers.json are never overlap-ok)')
    p.set_defaults(run=cmd_start)
    p = sub.add_parser('land', help='rebase, check, smoke, push, fast-forward main, remove worktree, drop the local entry')
    p.add_argument('name')
    p.add_argument('--scene', action='append', default=[], metavar='ID', nargs='+')
    p.add_argument('--local-smoke', action='store_true', help='run smoke locally via smoke_museum.py instead of Colab')
    p.add_argument('--dry-run', action='store_true', help='run every check on a temporary detached copy; no push/worktree/registry changes')
    p.set_defaults(run=cmd_land)
    p = sub.add_parser('runtime', help='install a local or CI runtime for main into the playground')
    p.add_argument('--commit')
    p.add_argument('--local', action='store_true', help='assemble from locally compiled main classes and git resources (no Gradle)')
    p.add_argument('--poll', type=int, default=None, help='poll seconds (default: 5 for --local, 60 for CI)')
    p.add_argument('--appear-timeout', type=int, default=600)
    p.add_argument('--dry-run', action='store_true', help='stop before fast-forwarding and installing')
    p.set_defaults(run=cmd_runtime)
    p = sub.add_parser('status', help='one line per package, overlaps, hot layers and inconsistencies')
    p.set_defaults(run=cmd_status)
    args = parser.parse_args()
    if args.command == 'land':
        args.scene = [s for group in args.scene for s in group]
    args.run(args)


if __name__ == '__main__':
    server.below_normal_priority()
    main()
