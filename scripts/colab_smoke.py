#!/usr/bin/env python
"""Run headless museum smoke on the shared warm Google Colab pool.

Usage:
    <py> scripts/colab_smoke.py [--worktree PATH] [--machine auto|highmem|t4|l4] [--as-played] [--script] [--repeat N] [--layout] [--seed N] [--jfr] [SCENE...]

Ships the committed revision of a worktree via a small git bundle (refusing dirty worktrees), reuses a warm Colab VM
via `scripts/colab_pool.py` (`auto` is `highmem` ~0.26 CU/hr and never takes a GPU slot; `--machine l4|t4` still works), runs `scripts/smoke_museum.py` in an isolated git worktree on the VM (reusing VM-side
javac cache, no credentials uploaded), downloads `results.json`, `colab_meta.json`, `checks/*.checks.json`,
`smoke_stdout.txt`, stripped failing scene logs and, when a run fails or the server exits, the smoke server's
crash reports (`failed/crash-*.txt`) into main `.local/smoke/colab-<timestamp>-<rand>/`, prints the
same pass/fail table, and forwards the exit code. The returned runs are judged here, where the flake ledger lives (a PATH
failure the VM called NEW may be MAIN-FLAKY), and appended to `.local/smoke/flake-ledger.jsonl` (see `smoke_flakes.py`);
labels are FLAKY and MAIN-FLAKY (non-blocking), KNOWN and NEW (only NEW exits non-zero). Inspect/stop VMs with `colab_pool.py status|stop`.
"""
import argparse
import json
import os
import secrets
import subprocess
import sys
import time
from pathlib import Path

sys.dont_write_bytecode = True
import busy
import colab_pool as pool
import headless_server as server
import smoke_flakes
import smoke_known
import smoke_museum
import smoke_tiers

MACHINE_CHOICES = ('auto', *sorted(pool.MACHINES))
DEFAULT_MACHINE = 'auto'


def validate_scenes_locally(source, scene_ids, layout):
    """Fail fast locally on unknown scene IDs before touching any billable VM."""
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


def judge_returned(out_dir, run_info, rerun, as_played=False):
    """Judge the returned results here, where the flake ledger lives, then append their runs to it. The VM labelled them
    without the ledger, so a PATH failure it called NEW may be MAIN-FLAKY here. Returns (scene table, exit code) or
    (None, None) when there is no results file or an older VM tree did not record the failure tiers."""
    path = out_dir / 'results.json'
    if not path.is_file():
        return None, None
    data = json.loads(path.read_text(encoding='utf-8'))
    runs = data.get('runs') or []
    lookup = smoke_flakes.MainLookup()  # read before this invocation's own runs are appended
    table = rc = None
    if runs and all('failures' in run for run in runs if not run['passed']):
        issues = smoke_known.issues(Path(run_info['source']) / 'scripts/smoke_known.json')
        table = smoke_museum.tally(runs, issues, rerun, lookup)
        rc = smoke_known.exit_code(table.values())
        if data.get('aborted'):  # a server error stopped the session: the table is judged, the exit stays fatal
            reports = sorted((out_dir / 'failed').glob('crash-*.txt'))
            shown = ''.join(f' (crash report: {path})' for path in reports)
            print(f'SESSION ABORTED on the VM: {data["aborted"]}{shown}', flush=True)
            rc = rc or 1
    if runs and not as_played:
        smoke_flakes.ingest(path, 'colab', run_info['source'])
        fp_files = sorted((out_dir / 'checks').glob('*.fingerprint.json')) if (out_dir / 'checks').is_dir() else []
        if fp_files:
            try:
                import behaviour_diff
                fps = []
                for fp_path in fp_files:
                    fp_doc = json.loads(fp_path.read_text(encoding='utf-8'))
                    if 'scenes' in fp_doc:
                        for sc_runs in fp_doc['scenes'].values():
                            fps.extend(sc_runs)
                    else:
                        fps.append(fp_doc)
                if fps:
                    behaviour_diff.record_fingerprints(run_info['commit'], fps)
            except Exception as error:
                print(f'WARNING fingerprint recording failed: {error}', flush=True)
    return table, rc


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--layout', action='store_true', help='Check the generated world of every scene instead of smoke expectations')
    parser.add_argument('--as-played', action='store_true', help='Forwarded to smoke_museum.py: a visitor at the view point, no smoke commands')
    parser.add_argument('--script', action='store_true', help='Forwarded to smoke_museum.py: print each scene as a script (who, face, clip, words by tick)')
    parser.add_argument('--repeat', type=int, help='Run every scene N times in one server session without automatic reruns')
    parser.add_argument('--seed', type=int, help='Session seed forwarded to smoke_museum.py')
    parser.add_argument('--days', type=float, help='Forwarded to smoke_museum.py: run each life area N game days with the light trace and a census (the job may take hours)')
    parser.add_argument('--dry', action='store_true', help='Forwarded to smoke_museum.py: keep life areas dry (no scheduled rain/thunder)')
    parser.add_argument('--jfr', action='store_true', help='Record a JFR profile per scene')
    parser.add_argument('--machine', choices=MACHINE_CHOICES, default=DEFAULT_MACHINE,
                        help=f'Colab machine shape (default: {DEFAULT_MACHINE} = highmem, never a GPU slot; l4/t4 only when named)')
    parser.add_argument('scenes', nargs='*', help='Scene IDs (default: all scenes with smoke metadata)')
    args = parser.parse_args()

    if args.repeat is not None and (args.repeat < 1 or args.layout and args.repeat > 1) or args.layout and args.as_played:
        parser.error('--repeat must be >= 1; --layout takes no --repeat > 1 and no --as-played')

    if args.days is not None and (args.days <= 0 or args.layout or args.as_played):
        parser.error('--days is above 0 and takes no --layout or --as-played')

    source = pool.require_clean_worktree(args.worktree, purpose='Colab smoke')
    validate_scenes_locally(source, args.scenes, args.layout)

    local_runtime = (server.COMMON / '.local/experimental-map/museum-runtime.json').is_file()
    if (args.machine == 'auto' and local_runtime and os.name == 'nt'
            and os.environ.get('MCY_FORCE_COLAB') != '1' and not busy.is_playing()):
        print('busy: user is not playing; running smoke locally via smoke_museum.py '
              '(pass --machine highmem or MCY_FORCE_COLAB=1 for Colab)', flush=True)
        cmd = [sys.executable, str(Path(__file__).resolve().parent / 'smoke_museum.py'),
               '--worktree', str(source)]
        if args.layout:
            cmd.append('--layout')
        if args.as_played:
            cmd.append('--as-played')
        if args.script:
            cmd.append('--script')
        if args.jfr:
            cmd.append('--jfr')
        if args.repeat is not None:
            cmd += ['--repeat', str(args.repeat)]
        if args.days is not None:
            cmd += ['--days', str(args.days)]
        if args.dry:
            cmd.append('--dry')
        if args.seed is not None:
            cmd += ['--seed', str(args.seed)]
        cmd.extend(args.scenes)
        return subprocess.call(cmd, cwd=source, env={**os.environ, 'MCY_NO_COLAB': '1'})

    timestamp = time.strftime('%Y%m%d-%H%M%S')
    out_dir = server.COMMON / '.local/smoke' / f'colab-{timestamp}-{secrets.token_hex(2)}'
    out_dir.mkdir(parents=True, exist_ok=False)

    label = 'Colab smoke' + (f' ({" ".join(args.scenes[:4])})' if args.scenes else '')
    run_info = pool.run_pooled_job(
        source=source,
        job_kind='smoke',
        requested_machine=args.machine,
        # No 'repeat' key when unset: a warm pool runner uploaded before the smoke tiers reads job.get('repeat', 1).
        job_payload={
            # The VM's job runner appends these to the smoke command as they are, so an older warm runner takes the flag too.
            'scenes': [*(['--as-played'] if args.as_played else []), *(['--script'] if args.script else []),
                       *(['--days', str(args.days)] if args.days is not None else []),
                       *(['--dry'] if args.dry else []), *args.scenes],
            'layout': args.layout,
            'seed': args.seed,
            'jfr': args.jfr,
            **({'repeat': args.repeat} if args.repeat is not None else {}),
        },
        stage_dir=out_dir,
        extract_to=out_dir,
        timeout=1800 if args.days is None else round(1800 + 1800 * args.days * max(1, len(args.scenes))),
        label=label,
    )

    result_file = out_dir / 'colab_result.json'
    result_summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else None
    smoke_rc = int(result_summary['smoke_exit_code']) if result_summary else 1
    timings = run_info['local_timings']
    usage_during = run_info['usage_during']
    long_runs = args.days is not None  # five days of a life area are not the ledger's ten minutes
    table, local_rc = judge_returned(out_dir, run_info, args.repeat is None and not args.as_played and not long_runs,
                                     args.as_played or long_runs)
    if local_rc is not None:
        smoke_rc = local_rc

    meta = {
        'commit': run_info['commit'],
        'source': run_info['source'],
        'machine': run_info['machine'],
        'session': run_info['session'],
        'job_id': run_info['job_id'],
        'was_cold': run_info['was_cold'],
        'kept_warm': run_info['kept_warm'],
        'idle_stop_min': run_info['idle_stop_min'],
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

    if table is None and result_summary and result_summary.get('results_scenes'):
        table = result_summary['results_scenes']
    if table:
        smoke_museum.print_table(table,
                                 f'Colab Results {run_info["commit"][:9]} ({run_info["machine"]}, {"cold" if run_info["was_cold"] else "warm"}, '
                                 f'fate checker {result_summary.get("checker") if result_summary else None}):')
        if all('tier' in row for row in table.values()):
            for line in smoke_tiers.verdict_lines(table):
                print(line, flush=True)
    print(f'Colab output saved to {out_dir}', flush=True)
    print(f'Colab wall={timings["total_wall_s"]:.1f}s ({("cold" if run_info["was_cold"] else "warm")}) '
          f'ensure={timings.get("ensure_s", 0):.1f}s exec={timings.get("exec_s", 0):.1f}s '
          f'dl={timings.get("download_s", 0):.1f}s cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
          f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}', flush=True)
    return smoke_rc


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print('Interrupted; remote job stopped (warm pool session kept for idle auto-stop).', file=sys.stderr)
        raise SystemExit(130)
    except pool.ColabUnavailableError as error:
        print(f'COLAB_UNAVAILABLE: {error}', file=sys.stderr)
        raise SystemExit(1)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
