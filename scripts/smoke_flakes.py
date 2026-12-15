#!/usr/bin/env python
"""The flake ledger: one line per scene run in ``.local/smoke/flake-ledger.jsonl`` of the main checkout, written by every
smoke (``smoke_museum.py`` locally, ``colab_smoke.py`` when it ingests the returned results), and the report that tells a
package whether a failing scene is main's own flake floor.

Usage:
    <py> scripts/smoke_flakes.py --backfill [--days 14]     # ingest .local/smoke/{colab-*,instance-*}/results.json and results/*.json
    <py> scripts/smoke_flakes.py --report [--days 7] [--scene ID ...]

A line holds the time, scene, commit, source tree, seed, whether the run passed, the tier that failed (FLOOR/PATH, see
``smoke_tiers``), the normalized failure reasons (identities, positions and numbers replaced like the baseline code does)
and the results file. ``--report`` prints per scene the pass rate on commits that are ancestors of origin/main, the pass
rate on every other commit, and the most frequent reasons, worst first. ``MainLookup`` is the MAIN-FLAKY rule: main failed
this scene's reasons at least once in the last 7 days and passes it below 90% over at least 3 runs.
"""
import argparse
import json
import re
import subprocess
import sys
from datetime import datetime, timedelta
from pathlib import Path

sys.dont_write_bytecode = True
import headless_server as server
import smoke_checks
import smoke_tiers

LEDGER = server.COMMON / '.local/smoke/flake-ledger.jsonl'
SMOKE = server.COMMON / '.local/smoke'
STAMP = '%Y-%m-%dT%H:%M:%S'
MAIN_DAYS, MAIN_MIN_RUNS, MAIN_MAX_RATE = 7, 3, 0.9


def normalize(reason):
    """A failure reason as the ledger stores and compares it."""
    return smoke_checks.signature(reason)


def rows_from_runs(runs, commit, source, results, dirty=False, where='local', when=None):
    """Ledger rows of finished runs (the ``runs`` list of a smoke results file)."""
    stamp = (when or datetime.now()).strftime(STAMP)
    return [dict(time=stamp, scene=run['scene'], commit=commit, source=str(source), dirty=bool(dirty), where=where,
                 seed=run.get('seed'), passed=bool(run['passed']), tier=smoke_tiers.run_tier(run),
                 reasons=list(dict.fromkeys(normalize(reason) for reason in run['reasons'])),
                 results=str(results).replace('\\', '/'), run=run.get('index'))
            for run in runs]


def _read(path):
    if not path.is_file():
        return []
    with path.open(encoding='utf-8') as source:
        return [json.loads(line) for line in source if line.strip()]


@server.instance_lock('MCyukkuriFlakeLedger')
def read(path=LEDGER):
    return _read(Path(path))


def key(row):
    return (row['results'], row['scene'], row['run'])


@server.instance_lock('MCyukkuriFlakeLedger')
def append(rows, path=LEDGER, dedupe=False):
    """Append rows in one write; with ``dedupe`` skip rows whose (results file, scene, run) the ledger already has.
    Returns the number written."""
    path = Path(path)
    if dedupe:
        have = {key(row) for row in _read(path)}
        rows = [row for row in rows if key(row) not in have]
    if rows:
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open('ab') as output:
            output.write(''.join(json.dumps(row, ensure_ascii=False) + '\n' for row in rows).encode('utf-8'))
    return len(rows)


def main_commits():
    """Every commit that is an ancestor of origin/main (one git call), empty when the ref is missing."""
    try:
        out = subprocess.check_output(['git', '-C', str(server.COMMON), 'rev-list', 'origin/main'], text=True,
                                      stderr=subprocess.DEVNULL)
    except (subprocess.CalledProcessError, OSError):
        return frozenset()
    return frozenset(out.split())


def is_main_row(row, commits):
    return not row.get('dirty') and row['commit'] in commits


def main_flaky(rows, scene, reasons, now, commits, days=MAIN_DAYS, min_runs=MAIN_MIN_RUNS, max_rate=MAIN_MAX_RATE):
    """(passed, runs) of main's last ``days`` days on this scene when they excuse a PATH failure with these ``reasons``:
    at least ``min_runs`` runs on main commits, a pass rate below ``max_rate``, and every reason seen failing on main in
    that window. None otherwise (a scene main passes, a reason main never showed, too little data)."""
    cutoff = now - timedelta(days=days)
    main = [row for row in rows if row['scene'] == scene and datetime.strptime(row['time'], STAMP) >= cutoff
            and is_main_row(row, commits)]
    if len(main) < min_runs:
        return None
    passed = sum(row['passed'] for row in main)
    if passed / len(main) >= max_rate:
        return None
    seen = {reason for row in main if not row['passed'] for reason in row['reasons']}
    wanted = {normalize(reason) for reason in reasons}
    return (passed, len(main)) if wanted and wanted <= seen else None


class MainLookup:
    """``smoke_tiers.judge``'s ``main_lookup`` over this ledger, read before the invocation's own runs are appended."""

    def __init__(self, path=LEDGER, now=None):
        self.rows, self.now, self._commits = read(path), now or datetime.now(), None

    def __call__(self, scene, reasons):
        if self._commits is None:
            self._commits = main_commits()
        return main_flaky(self.rows, scene, reasons, self.now, self._commits)


def ingest(results_path, where, source=None, when=None, ledger=LEDGER):
    """Append the runs of one results.json to the ledger (once per results file); returns the number written."""
    data = json.loads(Path(results_path).read_text(encoding='utf-8'))
    rows = rows_from_runs(data['runs'], data['commit'], source or data.get('source', ''), results_path, data.get('dirty'),
                          where, when)
    return append(rows, ledger, dedupe=True)


def stamp_of(path):
    """The time a results file records: the colab-YYYYMMDD-HHMMSS directory name, the commit-DATE-TIME file name of a
    local record, else its modification time."""
    match = re.search(r'(?:^|-)(\d{8})-(\d{6})(?=-|\.|$)', path.parent.name if path.name == 'results.json' else path.name)
    if match:
        return datetime.strptime(match[1] + match[2], '%Y%m%d%H%M%S')
    return datetime.fromtimestamp(path.stat().st_mtime)


def backfill(days, ledger=LEDGER, smoke=SMOKE):
    """Ingest the results files of the last ``days`` days: colab-*/results.json (source from colab_meta.json),
    instance-*/results.json and the local records results/*.json. Globs the named files only, no recursive search."""
    cutoff = datetime.now() - timedelta(days=days)
    written = files = 0
    for pattern, where in (('colab-*/results.json', 'colab'), ('instance-*/results.json', 'local'),
                           ('results/*.json', 'local')):
        for path in sorted(smoke.glob(pattern)):
            when = stamp_of(path)
            if when < cutoff:
                continue
            source = None
            meta = path.with_name('colab_meta.json')
            if where == 'colab' and meta.is_file():
                source = json.loads(meta.read_text(encoding='utf-8')).get('source')
            try:
                written += ingest(path, where, source, when, ledger)
            except (KeyError, ValueError, TypeError) as error:
                print(f'skipped {path}: {error!r}', file=sys.stderr)
                continue
            files += 1
    return files, written


def summarize(rows, commits):
    """Per scene {main: [passed, runs], branch: [passed, runs], reasons: {reason: failing runs}} of the rows."""
    table = {}
    for row in rows:
        entry = table.setdefault(row['scene'], dict(main=[0, 0], branch=[0, 0], reasons={}))
        side = entry['main' if is_main_row(row, commits) else 'branch']
        side[0] += row['passed']
        side[1] += 1
        for reason in row['reasons']:
            entry['reasons'][reason] = entry['reasons'].get(reason, 0) + 1
    return table


def worst_key(item):
    """Worst first: the main pass rate (the branch rate when main has no run of the scene), more runs first on a tie."""
    entry = item[1]
    side = entry['main'] if entry['main'][1] else entry['branch']
    return side[0] / side[1], -side[1]


def format_rate(side):
    return f'{side[0]}/{side[1]} {100 * side[0] // side[1]}%' if side[1] else '-'


def report_lines(rows, commits, scenes=()):
    table = summarize([row for row in rows if not scenes or row['scene'] in scenes], commits)
    lines = []
    for scene, entry in sorted(table.items(), key=worst_key):
        top = sorted(entry['reasons'].items(), key=lambda item: -item[1])[:2]
        reasons = '; '.join(f'{reason[:90]} ({count})' for reason, count in top)
        lines.append(f'{scene:<34} main {format_rate(entry["main"]):<10} branch {format_rate(entry["branch"]):<10} '
                     f'{reasons}'.rstrip())
    return lines


def report(days, scenes):
    cutoff = datetime.now() - timedelta(days=days)
    rows = [row for row in read() if datetime.strptime(row['time'], STAMP) >= cutoff]
    commits = main_commits()
    print(f'Flake report, last {days} days: {len(rows)} runs, {len({row["scene"] for row in rows})} scenes '
          f'({len(commits)} commits on origin/main); pass rates are per run, worst first', flush=True)
    for line in report_lines(rows, commits, set(scenes)):
        print(line, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--backfill', action='store_true', help='Ingest existing results files into the ledger')
    parser.add_argument('--report', action='store_true', help='Print the per-scene flake report')
    parser.add_argument('--days', type=int, help='Window in days (default 14 for --backfill, 7 for --report)')
    parser.add_argument('--scene', action='append', default=[], help='Only this scene (repeatable)')
    args = parser.parse_args()
    if not (args.backfill or args.report):
        parser.error('give --backfill and/or --report')
    if args.backfill:
        files, written = backfill(args.days or 14)
        print(f'Backfill: {files} results files read, {written} new ledger lines in {LEDGER}', flush=True)
    if args.report:
        report(args.days or 7, args.scene)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
