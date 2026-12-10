#!/usr/bin/env python
"""Run headless museum smoke on the shared warm Google Colab pool.

Usage:
    <py> scripts/colab_smoke.py [--worktree PATH] [--machine auto|highmem|t4|l4] [--repeat N] [--layout] [--seed N] [--jfr] [SCENE...]

Ships the committed revision of a worktree via a small git bundle (refusing dirty worktrees), reuses a warm Colab VM
via `scripts/colab_pool.py` (`auto` reuses an already-warm GPU VM with a free slot, otherwise `highmem` ~0.26 CU/hr; never
starts a GPU VM just for smoke), runs `scripts/smoke_museum.py` in an isolated git worktree on the VM (reusing VM-side
javac cache, no credentials uploaded), downloads `results.json`, `colab_meta.json`, `checks/*.checks.json`,
`smoke_stdout.txt` and stripped failing scene logs into main `.local/smoke/colab-<timestamp>-<rand>/`, prints the
same pass/fail table with KNOWN/NEW labels, and forwards the exit code. Inspect/stop VMs with `colab_pool.py status|stop`.
"""
import argparse
import json
import secrets
import subprocess
import sys
import time
from pathlib import Path

sys.dont_write_bytecode = True
import colab_pool as pool
import headless_server as server
import smoke_known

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


def reasons_text(reasons):
    return '; '.join(f'{reason if len(reason) <= 160 else reason[:157] + "..."} ({count})'
                     for reason, count in sorted(reasons.items(), key=lambda item: -item[1]))


def print_table(table, title):
    print(title, flush=True)
    width = max([len(sid) for sid in table] + [5])
    for sid, row in table.items():
        print(f'  {sid:<{width}}  {row["passed"]}/{row["runs"]} passed  {row.get("label", ""):<11}  {reasons_text(row["reasons"])}'.rstrip(),
              flush=True)
    if any('label' in row for row in table.values()):
        known, new = smoke_known.counts(table)
        print(f'  Known failures: {known} scene(s); NEW failures: {new} scene(s)', flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--layout', action='store_true', help='Check the generated world of every scene instead of smoke expectations')
    parser.add_argument('--repeat', type=int, default=1, help='Run every scene N times in one server session')
    parser.add_argument('--seed', type=int, help='Session seed forwarded to smoke_museum.py')
    parser.add_argument('--jfr', action='store_true', help='Record a JFR profile per scene')
    parser.add_argument('--machine', choices=MACHINE_CHOICES, default=DEFAULT_MACHINE,
                        help=f'Colab machine shape (default: {DEFAULT_MACHINE} = reuse warm GPU if free, else highmem)')
    parser.add_argument('scenes', nargs='*', help='Scene IDs (default: all scenes with smoke metadata)')
    args = parser.parse_args()

    if args.repeat < 1 or (args.layout and args.repeat > 1):
        parser.error('--repeat must be >= 1; --layout takes no --repeat > 1')

    source = pool.require_clean_worktree(args.worktree, purpose='Colab smoke')
    validate_scenes_locally(source, args.scenes, args.layout)

    timestamp = time.strftime('%Y%m%d-%H%M%S')
    out_dir = server.COMMON / '.local/smoke' / f'colab-{timestamp}-{secrets.token_hex(2)}'
    out_dir.mkdir(parents=True, exist_ok=False)

    label = 'Colab smoke' + (f' ({" ".join(args.scenes[:4])})' if args.scenes else '')
    run_info = pool.run_pooled_job(
        source=source,
        job_kind='smoke',
        requested_machine=args.machine,
        job_payload={
            'scenes': args.scenes,
            'repeat': args.repeat,
            'layout': args.layout,
            'seed': args.seed,
            'jfr': args.jfr,
        },
        stage_dir=out_dir,
        extract_to=out_dir,
        timeout=1800,
        label=label,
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

    if result_summary and result_summary.get('results_scenes'):
        print_table(result_summary['results_scenes'],
                    f'Colab Results {run_info["commit"][:9]} ({run_info["machine"]}, {"cold" if run_info["was_cold"] else "warm"}, '
                    f'fate checker {result_summary.get("checker")}):')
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
