"""Delete old smoke instances and capture runs that no document still points to.

    <py> scripts/smoke_prune.py [--keep-hours 24] [--apply]

Candidates are `.local/smoke/{instance,pack,colab}-*` and `.local/captures/<run>/` directories whose own modification time is older than
--keep-hours. A candidate is kept when its directory name appears in docs/, AGENTS.md, scripts/README.md or `.local/HANDOFF.md`, or in
the briefs / reports of a package that still has a worktree (`.local/refactor/reports|briefs/<package>*`, `.local/reports/<package>*`).
Evidence to keep after a package lands must be named in the TODO or the handoff. Result and baseline indexes under `.local/smoke/`
are not references: they name every run. `.local/smoke/mod-cache/` (compiled classes; trees unused for two hours are removed) is bounded by smoke_museum itself and not touched here.
Without --apply only the plan is printed.
"""
import argparse
import re
import shutil
import sys
import time
import headless_server as server

# Smoke instances and captures of every worktree live in the main checkout.
ROOT = server.COMMON
LOCAL = ROOT / '.local'
TEXT = {'.md', '.json', '.txt', '.html', '.jsonl'}
# Curated places always count. Working files count only while their package is live (it still has a worktree): worker session
# logs and the reports of landed packages name every run they ever made, which kept nearly everything forever.
CURATED = [ROOT / 'docs', ROOT / 'AGENTS.md', ROOT / 'scripts/README.md', LOCAL / 'HANDOFF.md']
WORKING = [LOCAL / 'refactor/reports', LOCAL / 'refactor/briefs', LOCAL / 'reports']
# Raw copied logs inside reports are evidence themselves, not citations; reading them would only slow the scan.
REFERENCE_LIMIT = 4 << 20
# Smoke instances/packs are cited as instance-<12 hex>, Colab smoke dirs as colab-<date>-<time>-<hex>;
# capture runs as <date>-<time>-<6 hex>.
CITED = re.compile(r'(?:instance|pack)-([0-9a-f]{12})|(colab-\d{8}-\d{6}-[0-9a-f]{4,})|(\d{8}-\d{6}-[0-9a-f]{6})')


def candidates():
    smoke = LOCAL / 'smoke'
    for prefix in ('instance-*', 'pack-*', 'colab-*'):
        if smoke.is_dir():
            yield from sorted(p for p in smoke.glob(prefix) if p.is_dir())
    captures = LOCAL / 'captures'
    if captures.is_dir():
        yield from sorted(p for p in captures.iterdir() if p.is_dir())


def references():
    cited = set()
    live = [p.name for p in (ROOT / '.worktrees').iterdir() if p.is_dir()] if (ROOT / '.worktrees').is_dir() else []
    working = [entry for root in WORKING if root.is_dir() for entry in root.iterdir() if entry.name.startswith(tuple(live))]
    for root in CURATED + working:
        files = [root] if root.is_file() else root.rglob('*') if root.is_dir() else []
        for f in files:
            if f.is_file() and f.suffix in TEXT and f.stat().st_size <= REFERENCE_LIMIT:
                for instance, colab, capture in CITED.findall(f.read_text(encoding='utf-8', errors='replace')):
                    cited.add(instance or colab or capture)
    return cited


def newest(path):
    # A run creates a new file per window, which updates the directory's own time on NTFS; walking the tree is far too slow.
    return path.stat().st_mtime


def stale(keep_hours=24):
    """Old candidates no document cites."""
    cited = references()
    cutoff = time.time() - keep_hours * 3600
    return [path for path in candidates()
            if path.name.removeprefix('pack-').removeprefix('instance-') not in cited and newest(path) < cutoff]


def shed(path):
    """Delete a run's large parts: its top-level files (window logs, JFR, gzipped stdout) and the copied mod/run trees.
    The many small timeline files left behind hold little space and are slow to delete."""
    for entry in path.iterdir():
        if entry.is_file():
            entry.unlink()
        elif entry.name in ('mod', 'run'):
            shutil.rmtree(entry)


def prune(keep_hours=24, quick=False):
    """Delete the stale candidates (quick: only their large parts, and skip when another prune is already running);
    returns how many were touched. One machine-wide lock keeps concurrent prunes off the same directories."""
    with server.instance_lock('MCyukkuriSmokePrune', blocking=not quick) as held:
        if not held:
            return 0
        paths = stale(keep_hours)
        for path in paths:
            shed(path)
            if not quick:
                shutil.rmtree(path)
    return len(paths)


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--keep-hours', type=float, default=24)
    ap.add_argument('--apply', action='store_true')
    args = ap.parse_args()
    if args.apply:
        print(f'{prune(args.keep_hours)} removed')
        return
    paths = stale(args.keep_hours)
    for path in paths:
        print('would remove ' + str(path.relative_to(ROOT)))
    print(f'{len(paths)} to remove (dry run: add --apply to delete)')


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8', errors='replace')
    main()
