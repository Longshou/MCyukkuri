"""One-command capture geometry report plus AI readability review. No desktop automation.

Usage:
    <py> scripts/capture_review.py [--worktree PATH] <scene> [--criteria TEXT_OR_FILE]
        [--beats FILE] [--beat-clip CLIP] [--reuse CAPTURE_DIR] [--view VIEW_ID ...]
        [--sample-window FIRST LAST STEP] [--tick-rate RATE] [--compare-old SCRIPT] [--out DIR]

Relays capture queue/startup output live, selects frames via `capture_readout` (with `--beat-clip`, aligns beats to
each actor's actual `ct` seconds per clip occurrence and marks missing clips `no-evidence`), runs AI readability review
per view (geometry verdicts come only from shared `PoseChecks`), and writes to main
`.local/reports/capture-review/<scene>-<time>-<worktree>/` without adding to the user inbox. Exits 2 on any
`no-evidence` view or review service error. Offline tests: `<py> scripts/test_capture_review.py`.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import importlib.util
import itertools
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
from capture_readout import beat_at, beat_clocks, beat_frames, read_pose, select_frames

ROOT = Path(subprocess.check_output(['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], text=True).strip()).parent
sys.path.insert(0, str(ROOT / '.local/tools'))
import storyboard


def capture_output(command):
    """Relay the queue/startup output while retaining the capture directory line."""
    lines = []
    with subprocess.Popen(command, text=True, encoding='utf-8', errors='replace',
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                          env={**os.environ, 'PYTHONUTF8': '1'}) as process:
        for line in process.stdout:
            print(line, end='', flush=True)
            lines.append(line)
        return process.wait(), ''.join(lines)


def frame_beat(beats, frame, poses, clip=None):
    clocks = beat_clocks([frame], poses, clip)
    return '\n'.join((f'{actor} {clip} at {tick/20:g}s: ' if clip else '') + beat_at(beats, tick)
                     for (actor, _), samples in clocks.items() for _, tick in samples)


def review_frames(directory, beats, clip, geometry):
    """Retain coverage gaps, but never offer an unready camera to the reviewer."""
    frames = json.loads((directory/('frames.json' if beats else 'selected-frames.json')).read_text())
    if beats:
        prior = {f['poseFrame']: f for f in json.loads((directory/'selected-frames.json').read_text())}
        for frame in frames:
            if 'milestones' in prior.get(frame['poseFrame'], {}):
                frame['milestones'] = prior[frame['poseFrame']]['milestones']
    ready = [f for f in frames if f.get('cameraReady') is not False]
    gaps = geometry.setdefault('no_evidence', [])
    for frame in frames:
        if frame.get('cameraReady') is False and not any(
                gap['metric'] == 'camera' and gap['f'] == frame['poseFrame'] for gap in gaps):
            gaps.append(dict(metric='camera', verdict='no-evidence', u=None, f=frame['poseFrame'],
                             reason='requested camera has no recorded target pose at screenshot frame'))
    poses = read_pose(directory) if beats else []
    if beats:
        required, missing = beat_frames(beats, ready, poses, clip)
        gaps.extend(missing)
        # Preserve postprocessed metric priorities when reselecting existing captures.
        analysis = directory/'pose-analysis.jsonl'
        ranked = [json.loads(line) for line in analysis.read_text(encoding='utf-8').splitlines() if line.strip()] if analysis.exists() else poses
        ready = select_frames(ready, ranked, required=required) if ready else []
    return ready, poses


def unique_out(scene, worktree):
    """Default report directory; two reviews of one scene in the same second never share a directory."""
    base = ROOT/'.local/reports/capture-review'
    base.mkdir(parents=True, exist_ok=True)
    stem = f'{scene}-{time.strftime("%Y%m%d-%H%M%S")}-{worktree.name}'
    for suffix in itertools.count(1):
        candidate = base/(stem if suffix == 1 else f'{stem}-{suffix}')
        try:
            candidate.mkdir()
        except FileExistsError:
            continue
        return candidate


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('scene')
    parser.add_argument('--worktree', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--criteria', help='User words or UTF-8 file; scene criteria are always included')
    parser.add_argument('--beats', type=Path)
    parser.add_argument('--beat-clip', help='Align beats to this clip\'s captured ct seconds, not scene time')
    parser.add_argument('--ref', nargs='*', default=[])
    parser.add_argument('--reuse', type=Path)
    parser.add_argument('--view', action='append', help='Review only this declared full view ID; repeatable')
    parser.add_argument('--sample-window', type=int, nargs=3, metavar=('FIRST', 'LAST', 'STEP'))
    parser.add_argument('--tick-rate', type=float, default=20)
    parser.add_argument('--out', type=Path)
    parser.add_argument('--compare-old', type=Path, help='Preserved old capture_review.py: same images, original prompt')
    args = parser.parse_args()
    if args.beat_clip and not args.beats:
        parser.error('--beat-clip requires --beats')
    out = args.out or unique_out(args.scene, args.worktree)
    out.mkdir(parents=True, exist_ok=True)
    cap = args.reuse
    if cap is None:
        view_args=[arg for view in args.view or [] for arg in ('--view',view)]
        window_args=[] if args.sample_window is None else ['--sample-window', *map(str, args.sample_window)]
        code, output = capture_output([sys.executable, str(args.worktree/'scripts/capture_museum.py'), '--worktree', str(args.worktree), args.scene,
                                       *view_args, *window_args, '--tick-rate', str(args.tick_rate)])
        match = re.search(r'Capture output: (.+)', output)
        if code or not match:
            raise RuntimeError(f'capture failed with exit {code}')
        cap = Path(match[1].strip())
    criteria = '' if not args.criteria else Path(args.criteria).read_text(encoding='utf-8') if os.path.isfile(args.criteria) else args.criteria
    beats = args.beats.read_text(encoding='utf-8') if args.beats else ''
    legacy = None
    if args.compare_old:
        spec = importlib.util.spec_from_file_location('legacy_capture_review', args.compare_old)
        legacy = importlib.util.module_from_spec(spec); spec.loader.exec_module(legacy)
    plans = {p['id']: p for p in json.loads((cap/'plan.json').read_text())}
    if args.view and set(args.view)-plans.keys():
        raise ValueError('requested view absent from capture plan')
    jobs, geometry = [], {}
    for manifest in sorted(cap.glob(f'{args.scene}*/selected-frames.json')):
        view = manifest.parent.name
        if args.view and view not in args.view:
            continue
        geometry[view] = json.loads((manifest.parent/'geometry.json').read_text())
        frames, poses = review_frames(manifest.parent, beats, args.beat_clip, geometry[view])
        selected = out/view
        selected.mkdir(parents=True, exist_ok=True)
        (selected/'selected-frames.json').write_text(json.dumps(frames, ensure_ascii=False, indent=2), encoding='utf-8')
        for i, frame in enumerate(frames):
            jobs.append(dict(view=view, panel=i+1, count=len(frames), frame=frame,
                             file=str(manifest.parent/frame['file']), first=str(manifest.parent/frames[0]['file']),
                             criteria=plans[view]['settings'].get('criteria', ''),
                             beat=frame_beat(beats, frame, poses, args.beat_clip)))
    if not geometry:
        raise ValueError('no selected frame manifests; postprocess the capture first')

    def ask(job):
        images = [job['file'], job['first'], *args.ref]
        prompt = (f'Image 1 is the current frame at scene tick {job["frame"]["tick"]}, view {job["view"]}. '
                  f'Image 2 is this view at its start. User criteria: {criteria}\nView criteria: {job["criteria"]}\n'
                  f'Time-aligned intended beat: {job["beat"] or "No intended beat applies to this frame."}\n'
                  'Judge ONLY readability: can a viewer see and understand the intended action, expression, contact and participants? '
                  'Note camera distance, occlusion or missing visible action. Do not estimate angles, penetration, contact gaps, '
                  'teleportation, physical correctness or item conservation: those are independently measured. '
                  'Answer JSON: {"readability":"clear|unclear","issues":["concrete readability issue, empty if clear"],"seen":"one sentence"}.')
        try:
            result = storyboard.vision(images, prompt)
            if result.get('readability') not in ('clear', 'unclear') or not isinstance(result.get('issues'), list) or not result.get('seen'):
                raise ValueError(f'invalid readability response: {result}')
            if (result['readability']=='clear') == bool(result['issues']):
                raise ValueError('contradictory readability/issue list')
            result = {k: result[k] for k in ('readability','issues','seen')}
            if legacy:
                old_prompt = (f'Image 1 is panel {job["panel"]} of {job["count"]}, view {job["view"]}, actual tick {job["frame"]["tick"]}. '
                              f'Image 2 is panel 1 (start state). User criteria: {criteria}\n{job["criteria"]}\n'
                              f'{storyboard.BODY_RULES}\n{legacy.FIXED}\nJudge Image 1 only. Answer JSON: '
                              '{"body_verdict":"ok|problem","framing_verdict":"ok|problem","tilt_deg":0,"body_issues":[],"framing_issues":[],"seen":"one sentence"}.')
                old = storyboard.vision(images, old_prompt)
                if old.get('body_verdict') not in ('ok','problem'):
                    raise ValueError(f'invalid legacy response: {old}')
                result['old'] = old
        except Exception as error:  # external model/process boundary: failure never becomes an OK review
            result = dict(readability='error', error=str(error))
        result.update(view=job['view'], panel=job['panel'], file=job['file'], tick=job['frame']['tick'],
                      poseFrame=job['frame']['poseFrame'], beat=job['beat'])
        # Persist individual calls so a later provider failure loses no completed evidence.
        (out/f'{job["view"]}-{job["panel"]}.json').write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
        print(job['view'], job['panel'], result['readability'], result.get('old',{}).get('body_verdict',''), flush=True)
        return result

    with ThreadPoolExecutor(3) as executor:
        results = list(executor.map(ask, jobs))
    errors = sum(r['readability']=='error' for r in results)
    incomplete = [view for view, report in geometry.items() if not report['complete']]
    missing = [view for view, report in geometry.items() if report.get('no_evidence')]
    # Checks remain report-only until calibrated; no AI opinion can erase a measured finding.
    summary = dict(frames=len(results), readability_errors=errors,
                   unclear=sum(r['readability']=='unclear' for r in results), incomplete_geometry=incomplete,
                   old_body_flags=sum(r.get('old',{}).get('body_verdict')=='problem' for r in results),
                   geometry_fail_samples=sum(m['verdict']=='fail' for report in geometry.values() for m in report['findings']),
                   geometry_no_evidence_samples=sum(len(report.get('no_evidence', [])) for report in geometry.values()),
                   no_evidence_views=missing,
                   exit_code=2 if errors or incomplete or missing else 0, report_only=True)
    payload = dict(scene=args.scene, capture=str(cap), criteria=criteria, beat_clip=args.beat_clip,
                   summary=summary, geometry=geometry, frames=results)
    (out/'review.json').write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding='utf-8')
    lines = [f'# Capture review: {args.scene}', f'Capture: `{cap}`', '', json.dumps(summary,ensure_ascii=False), '',
             'Geometry comes from PoseChecks; AI judges readability only. Old flags are not automatically false positives.', '']
    for r in results:
        lines.append(f'- {r["view"]} tick {r["tick"]}: {r["readability"]}; {r.get("seen",r.get("error",""))}; {r.get("issues",[])}')
    for view, report in geometry.items():
        for gap in report.get('no_evidence', []):
            lines.append(f'- {view} frame {gap["f"]} actor {gap["u"]} {gap["metric"]}: no-evidence; {gap["reason"]}')
    (out/'review.md').write_text('\n'.join(lines)+'\n', encoding='utf-8')
    print('report:', out, json.dumps(summary), flush=True)
    return summary['exit_code']


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f'capture review failed: {error}', file=sys.stderr)
        raise SystemExit(2)
