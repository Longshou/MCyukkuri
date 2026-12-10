#!/usr/bin/env python
"""Run hidden-client museum captures and demos on the shared warm Colab pool.

Usage:
    <py> scripts/colab_capture.py capture [--worktree PATH] [--machine l4|highmem] [capture_museum args...] [SCENE...]
    <py> scripts/colab_capture.py demo [--worktree PATH] [--machine l4|highmem] [demo_record args...] <SCENE...>

Uses `scripts/colab_pool.py` (default `l4` ~2.73 CU/hr, Xvfb + VirtualGL NVIDIA EGL; refuses silent `llvmpipe` fallback
when a GPU is present, uploads `.local/experimental-map/museum-seed/level.dat` once per VM, max 1 capture/demo per VM
taking 2 pool slots and checking remote `capture.lock`). `capture` downloads contact sheets, `frames.json`,
`selected-frames.json`, `geometry.json` and view PNGs into main `.local/captures/<run>/`; `demo` burns subtitles and
encodes MP4 on the VM, streams completed scenes back as each finishes (collecting finished scenes before stop on timeout
or error) into main `.local/previews/demo-<scene>/`, refreshes `digest.json`/`digest.md` locally, and registers inbox
entries unless `--no-inbox`. Timeout counts from capture-lock acquisition (`600s + 600s/scene + 1.2s/tick`, plus 1800s
for setup/compile). Results are comparable in framing/visibility/no-black-frames, not frame-for-frame identical to local.
"""
import argparse
import json
import math
import os
import secrets
import shutil
import subprocess
import sys
import time
from pathlib import Path

sys.dont_write_bytecode = True
import colab_pool as pool
import demo_digest
import demo_record
import headless_server as server
import preview

DEFAULT_MACHINE = 'l4'
CAPTURE_SCREENS = (
    'care', 'care_busy', 'care_inspect', 'care_observe', 'care_lineage', 'cutter',
    'human', 'shop', 'exam', 'badge', 'keeper', 'magnifier',
)


# Calibrated on real Colab demos: the 12-10 shard logs (one scene wall 8851 s for 7200 ticks, then 1019/1251/756 s
# for 2500/2400/1900 ticks) and the 66 demo colab_meta.json files in the main checkout (worst clean run 3263 s for
# 2402 ticks = 1.36 s/tick; recording alone is 0.2 s/tick at --tick-rate 5). The job clock starts at the first
# recording (after the capture lock), so the base is a margin, not setup time.
DEMO_BASE_S = 600
DEMO_SCENE_S = 600   # client start, museum build and readout per scene
DEMO_TICK_S = 1.2    # recording + subtitle burn-in + encode + readout, per recorded tick


def demo_timeout(ticks):
    """Seconds one demo job may spend recording on the VM, from the recorded window of each scene (they run one after another)."""
    return DEMO_BASE_S + sum(DEMO_SCENE_S + DEMO_TICK_S * t for t in ticks)


def validate_scenes_locally(source, scene_ids, require_smoke_demo=False):
    """Validate scene IDs (and optionally demo smoke metadata) locally before touching any billable VM.
    Returns {scene: {"has_smoke", "ticks"}} where ticks is the demo window length (smoke ticks, else last command + 120)."""
    if not scene_ids:
        return {}
    probe = (
        'import json, sys; sys.dont_write_bytecode = True; sys.path.insert(0, sys.argv[1]); '
        'import museum_scenarios; '
        'w = lambda m, cap: min(m["ticks"], cap or m["ticks"]) if "ticks" in m else max(int(t) for t, _ in m["commands"]) + 120 if m.get("commands") else None; '
        'out = {s.id: {"has_smoke": bool(s.smoke and ("ticks" in s.smoke or s.smoke.get("commands"))), "ticks": w(s.smoke or {}, s.demo_ticks)} '
        'for s in museum_scenarios.S}; print(json.dumps(out))'
    )
    out = subprocess.check_output([sys.executable, '-c', probe, str(source / 'scripts')],
                                  text=True, encoding='utf-8')
    scenes = json.loads(out)
    unknown = [sid for sid in scene_ids if sid not in scenes]
    if unknown:
        raise ValueError('Unknown scenes: ' + ', '.join(sorted(set(unknown))))
    if require_smoke_demo:
        missing = [sid for sid in scene_ids if not scenes[sid]['has_smoke']]
        if missing:
            raise ValueError('Scene(s) have no smoke ticks or smoke commands; specify --window FIRST LAST: ' + ', '.join(missing))
    return scenes


def build_capture_args(args, parser):
    if min(args.size) <= 0:
        parser.error('--size requires positive dimensions')
    if args.follow_offset and any(not math.isfinite(v) for v in args.follow_offset):
        parser.error('--follow-offset requires finite numbers')
    if args.follow_at:
        for tick_str, selector in args.follow_at:
            try:
                tick_val = int(tick_str)
            except ValueError:
                parser.error(f'--follow-at tick must be an integer, got {tick_str!r}')
            if tick_val < 0 or not selector.strip():
                parser.error('--follow-at requires TICK >= 0 and a non-empty SELECTOR')
    if args.magnifier_distances:
        if not any(kind == 'magnifier' for _, kind, _ in args.screen or ()):
            parser.error('--magnifier-distances requires a magnifier screen')
        if any(not math.isfinite(d) or d <= 0 for d in args.magnifier_distances):
            parser.error('--magnifier-distances requires finite positive distances')
    if args.screen:
        if args.scenes or args.view or args.vantage or args.sample_window or args.follow_at or args.follow_offset:
            parser.error('--screen selects its own scene, view and timing')
        for _, kind, _ in args.screen:
            if kind not in CAPTURE_SCREENS:
                parser.error('Unknown screen kind: ' + kind)
    elif not args.scenes:
        parser.error('Specify at least one scene or --screen')
    if args.vantage and (args.follow_at or args.follow_offset):
        parser.error('--vantage cannot be combined with --follow-at or --follow-offset')
    if not math.isfinite(args.tick_rate) or not 1 <= args.tick_rate <= 20:
        parser.error('--tick-rate must be finite and between 1 and 20')
    if args.sample_window and (args.sample_window[0] < 0 or args.sample_window[1] < args.sample_window[0] or args.sample_window[2] <= 0):
        parser.error('--sample-window requires 0 <= FIRST <= LAST and STEP > 0')

    cmd = []
    if args.smoke_commands:
        cmd.append('--smoke-commands')
    if args.vantage:
        cmd.append('--vantage')
    for view in args.view or ():
        cmd += ['--view', view]
    if args.sample_window:
        cmd += ['--sample-window', *(str(v) for v in args.sample_window)]
    if args.tick_rate != 20:
        cmd += ['--tick-rate', str(args.tick_rate)]
    for screen in args.screen or ():
        cmd += ['--screen', *screen]
    if args.gui_scale != 2:
        cmd += ['--gui-scale', str(args.gui_scale)]
    if args.lang != 'zh_cn':
        cmd += ['--lang', args.lang]
    if tuple(args.size) != (1280, 720):
        cmd += ['--size', str(args.size[0]), str(args.size[1])]
    if args.magnifier_distances:
        cmd += ['--magnifier-distances', *(str(v) for v in args.magnifier_distances)]
    for tick_str, selector in args.follow_at or ():
        cmd += ['--follow-at', tick_str, selector]
    if args.follow_offset:
        cmd += ['--follow-offset', *(str(v) for v in args.follow_offset)]
    cmd += args.scenes
    scene_ids = [scene for scene, _, _ in args.screen] if args.screen else args.scenes
    return cmd, scene_ids


def build_demo_args(args, parser):
    if args.step < 1 or args.fps < 1 or not math.isfinite(args.max_seconds) or args.max_seconds <= 0:
        parser.error('--step, --fps and --max-seconds must be positive')
    if args.follow_offset is not None and any(not math.isfinite(v) for v in args.follow_offset):
        parser.error('--follow-offset requires finite numbers')
    if args.topic and len(args.scenes) != 1:
        parser.error('--topic accepts exactly one scene')
    if args.topic:
        preview.valid_topic(args.topic)
    if min(args.size) <= 0:
        parser.error('--size requires positive dimensions')
    if not math.isfinite(args.tick_rate) or not 1 <= args.tick_rate <= 20:
        parser.error('--tick-rate must be finite and between 1 and 20')

    cmd = [
        '--camera', args.camera,
        *(('--follow-offset', *(str(v) for v in args.follow_offset)) if args.follow_offset is not None else ()),
        '--step', str(args.step),
        '--fps', str(args.fps),
        '--max-seconds', str(args.max_seconds),
        '--tick-rate', str(args.tick_rate),
        '--size', str(args.size[0]), str(args.size[1]),
    ]
    if args.window:
        cmd += ['--window', str(args.window[0]), str(args.window[1])]
    if args.topic:
        cmd += ['--topic', args.topic]
    if args.decision:
        cmd += ['--decision', args.decision]
    for view in args.view or ():
        cmd += ['--view', view]
    cmd += args.scenes
    topics = [args.topic] if args.topic else [f'demo-{sid}' for sid in dict.fromkeys(args.scenes)]
    return cmd, args.scenes, topics


def copy_tree_files(src, dst):
    dst.mkdir(parents=True, exist_ok=True)
    for root, _, files in os.walk(src):
        rel = Path(root).relative_to(src)
        target_dir = dst / rel
        target_dir.mkdir(parents=True, exist_ok=True)
        for name in files:
            s = Path(root) / name
            tmp = target_dir / (name + '.tmp')
            shutil.copy2(s, tmp)
            os.replace(tmp, target_dir / name)


def publish_finished_demos(extract_dir, source, error):
    """Publish the scenes an interrupted/timed-out job already downloaded: a finished recording is never lost."""
    previews = Path(extract_dir) / 'previews'
    if not previews.is_dir():
        return
    for src_topic in sorted(p for p in previews.iterdir() if p.is_dir()):
        dst_topic = preview.OUT / src_topic.name
        copy_tree_files(src_topic, dst_topic)
        meta = {'mode': 'demo', 'partial': True, 'source': str(source), 'error': str(error)}
        (dst_topic / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
        videos = sum(1 for p in dst_topic.iterdir() if p.suffix.lower() == '.mp4')
        print(f'Demo output (finished before the job failed): {dst_topic} '
              f'(url=http://127.0.0.1:8766/.local/previews/{src_topic.name}/index.html, videos={videos})', flush=True)


def add_common_flags(subparser):
    subparser.add_argument('--worktree', type=Path, default=argparse.SUPPRESS,
                           help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    subparser.add_argument('--machine', choices=sorted(pool.MACHINES), default=argparse.SUPPRESS,
                           help=f'Colab machine shape (default: {DEFAULT_MACHINE})')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, default=None,
                        help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--machine', choices=sorted(pool.MACHINES), default=DEFAULT_MACHINE,
                        help=f'Colab machine shape (default: {DEFAULT_MACHINE})')
    sub = parser.add_subparsers(dest='mode', required=True)

    p_cap = sub.add_parser('capture', help='Run scripts/capture_museum.py on Colab and download to .local/captures/<run>/')
    add_common_flags(p_cap)
    p_cap.add_argument('--smoke-commands', action='store_true')
    p_cap.add_argument('--vantage', action='store_true')
    p_cap.add_argument('--view', action='append')
    p_cap.add_argument('--follow-at', action='append', nargs=2, metavar=('TICK', 'SELECTOR'))
    p_cap.add_argument('--follow-offset', type=float, nargs=3, metavar=('LEFT', 'UP', 'FRONT'))
    p_cap.add_argument('--screen', action='append', nargs=3, metavar=('SCENE', 'KIND', 'SELECTOR'))
    p_cap.add_argument('--magnifier-distances', type=float, nargs='+', metavar='BLOCKS')
    p_cap.add_argument('--gui-scale', type=int, default=2, choices=(2, 3, 4))
    p_cap.add_argument('--size', type=int, nargs=2, default=[1280, 720], metavar=('WIDTH', 'HEIGHT'))
    p_cap.add_argument('--lang', default='zh_cn', choices=('zh_cn', 'en_us', 'ja_jp'))
    p_cap.add_argument('--sample-window', type=int, nargs=3, metavar=('FIRST', 'LAST', 'STEP'))
    p_cap.add_argument('--tick-rate', type=float, default=20)
    p_cap.add_argument('scenes', nargs='*')

    p_demo = sub.add_parser('demo', help='Run scripts/demo_record.py on Colab and download to .local/previews/demo-<scene>/')
    add_common_flags(p_demo)
    p_demo.add_argument('--camera', choices=('auto', 'vantage'), default='auto')
    p_demo.add_argument('--follow-offset', type=float, nargs=3, default=None,
                        metavar=('LEFT', 'UP', 'FRONT'))
    p_demo.add_argument('--step', type=int, default=demo_record.CAPTURE_STEP)
    p_demo.add_argument('--fps', type=int, default=20)
    p_demo.add_argument('--window', type=int, nargs=2, metavar=('FIRST', 'LAST'))
    p_demo.add_argument('--max-seconds', type=float, default=40.0)
    p_demo.add_argument('--topic')
    p_demo.add_argument('--decision')
    p_demo.add_argument('--size', type=int, nargs=2, default=[1280, 720], metavar=('WIDTH', 'HEIGHT'))
    p_demo.add_argument('--tick-rate', type=float, default=demo_record.CAPTURE_TICK_RATE)
    p_demo.add_argument('--view', action='append')
    p_demo.add_argument('--no-inbox', action='store_true')
    p_demo.add_argument('scenes', nargs='+')

    args = parser.parse_args()
    if args.mode == 'capture':
        tool_args, scene_ids = build_capture_args(args, p_cap)
        topics = []
    else:
        tool_args, scene_ids, topics = build_demo_args(args, p_demo)

    source = pool.require_clean_worktree(args.worktree, purpose=f'Colab {args.mode}')
    scenes = validate_scenes_locally(source, scene_ids, require_smoke_demo=(args.mode == 'demo' and not args.window))

    seed_path = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
    if not seed_path.is_file():
        raise FileNotFoundError(f'Missing museum seed level.dat: {seed_path}')

    tmp_stage = server.COMMON / '.local/tmp' / f'colab-{args.mode}-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
    extract_dir = tmp_stage / 'extracted'
    tmp_stage.mkdir(parents=True, exist_ok=False)

    try:
        label = f'Colab {args.mode} ({" ".join(scene_ids[:4])})'
        try:
            run_info = pool.run_pooled_job(
                source=source,
                job_kind=args.mode,
                requested_machine=args.machine,
                job_payload={
                    'mode': args.mode,
                    'tool_args': tool_args,
                    'size': list(args.size),
                    'topics': topics,
                },
                stage_dir=tmp_stage,
                extract_to=extract_dir,
                seed_path=seed_path,
                # Demos record every tick and burn subtitles in, one scene after another on the VM: the recording clock
                # covers their windows together; captures stay quick.
                timeout=demo_timeout(args.window[1] - args.window[0] if args.window else scenes[sid]['ticks']
                                     for sid in dict.fromkeys(scene_ids)) if args.mode == 'demo' else 1800,
                label=label,
            )
        except BaseException as error:
            # A timeout, failure or interrupt still downloads every scene finished before it; publish them.
            if args.mode == 'demo':
                publish_finished_demos(extract_dir, source, error)
            raise

        result_file = extract_dir / 'colab_result.json'
        result_summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else None
        tool_rc = int(result_summary['exit_code']) if result_summary else 1
        timings = run_info['local_timings']
        usage_during = run_info['usage_during']
        gl_info = result_summary.get('gl') if result_summary else None

        meta = {
            'mode': args.mode,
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
            'gl': gl_info,
            'usage_before': run_info['usage_before'],
            'usage_during': usage_during,
            'usage_after': run_info['usage_after'],
            'cu_spent_delta': run_info['cu_spent_delta'],
            'cu_spent_est': run_info['cu_spent_est'],
            'exit_code': tool_rc,
        }

        if args.mode == 'capture':
            run_id = (result_summary or {}).get('run_id') or f'colab-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(3)}'
            dst_run = server.COMMON / '.local/captures' / run_id
            src_run = extract_dir / 'run' / run_id
            if src_run.is_dir():
                copy_tree_files(src_run, dst_run)
            else:
                dst_run.mkdir(parents=True, exist_ok=True)
            if (extract_dir / 'failed').is_dir():
                copy_tree_files(extract_dir / 'failed', dst_run / 'failed')
            if (extract_dir / 'capture_stdout.txt').is_file():
                shutil.copy2(extract_dir / 'capture_stdout.txt', dst_run / 'capture_stdout.txt')
            (dst_run / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
            print(f'Capture output: {dst_run}', flush=True)
            for v in (result_summary or {}).get('views', ()):
                print(f'  view={v["view"]} pngs={v["pngs"]} sheet={dst_run / v["view"] / "contact-sheet.jpg"}', flush=True)
        else:
            demos = (result_summary or {}).get('demos', ())
            if demos:
                for demo in demos:
                    topic = demo['topic']
                    src_topic = extract_dir / 'previews' / topic
                    dst_topic = preview.OUT / topic
                    if src_topic.is_dir():
                        copy_tree_files(src_topic, dst_topic)
                    else:
                        dst_topic.mkdir(parents=True, exist_ok=True)
                    if (extract_dir / 'demo_stdout.txt').is_file():
                        shutil.copy2(extract_dir / 'demo_stdout.txt', dst_topic / 'demo_stdout.txt')
                    (dst_topic / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
                    if (dst_topic / 'subtitles.json').is_file() and demo_digest.available():
                        # The digest (the job tree has no presentation library) with the recorded commit, the user's verdict and
                        # this checkout's line numbers.
                        demo_digest.write(dst_topic, demo_digest.digest_of(dst_topic))
                    elif (dst_topic / 'subtitles.json').is_file():
                        print(f'{topic}: no digest here (sparse checkout); run scripts/demo_digest.py refresh {topic} in a full checkout',
                              flush=True)

                    # Register in the local review inbox ONLY after download (never on the VM).
                    if tool_rc == 0 and not args.no_inbox:
                        final_decision = (args.decision or
                                          f'看 {demo["scene_label"]} 的自动交互录像（玩家操作、台词与表情动作字幕），确认表现是否满意')
                        preview.inbox(argparse.Namespace(
                            action='add', id=topic, title=demo['title'],
                            url=f'../{topic}/index.html', decision=final_decision,
                            entry=None, look_only=False, kind='motion', scene=None, questions_json=None,
                        ))
                    print(f'Demo output: {dst_topic} (url=http://127.0.0.1:8766/.local/previews/{topic}/index.html, '
                          f'videos={demo["videos"]}, inbox={"skipped" if args.no_inbox or tool_rc != 0 else topic})', flush=True)
            else:
                fail_dir = server.COMMON / '.local/captures' / f'colab-demo-failed-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
                fail_dir.mkdir(parents=True, exist_ok=True)
                if (extract_dir / 'failed').is_dir():
                    copy_tree_files(extract_dir / 'failed', fail_dir / 'failed')
                if (extract_dir / 'demo_stdout.txt').is_file():
                    shutil.copy2(extract_dir / 'demo_stdout.txt', fail_dir / 'demo_stdout.txt')
                (fail_dir / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
                print(f'Demo failed; diagnostics saved to {fail_dir}', flush=True)

        if gl_info:
            print(f'Colab GL: backend={gl_info.get("backend")} renderer={gl_info.get("renderer")} '
                  f'version={gl_info.get("version")} nvidia_java={bool(gl_info.get("nvidia_smi_java"))}', flush=True)
        print(f'Colab wall={timings["total_wall_s"]:.1f}s ({("cold" if run_info["was_cold"] else "warm")}) '
              f'ensure={timings.get("ensure_s", 0):.1f}s exec={timings.get("exec_s", 0):.1f}s '
              f'dl={timings.get("download_s", 0):.1f}s cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
              f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}', flush=True)
        return tool_rc
    finally:
        shutil.rmtree(tmp_stage, ignore_errors=True)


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
