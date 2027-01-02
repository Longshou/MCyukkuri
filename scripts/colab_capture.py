#!/usr/bin/env python
"""Run hidden-client museum captures and demos on the shared warm Colab pool.

Usage:
    <py> scripts/colab_capture.py capture [--worktree PATH] [--machine auto|l4|t4|highmem] [capture_museum args...] [SCENE...]
    <py> scripts/colab_capture.py demo [--worktree PATH] [--machine auto|l4|t4|highmem] [--workers N]
                                       [--from-demo-needed [--until COMMIT]] [demo_record args...] [SCENE...]

Uses `scripts/colab_pool.py` (capture default `l4`, demo default `auto` which prefers warm `l4`/`t4` and falls back
`l4 -> t4 -> highmem` if Colab refuses an accelerator; uploads `.local/experimental-map/museum-seed/level.dat` once
per VM; runs up to 2 concurrent demos per L4 VM on separate Xvfb displays `:99`/`:100` with isolated capture/preview
dirs, and 1 capture per VM checking remote `capture.lock`). `capture` downloads contact sheets, `frames.json`,
`selected-frames.json`, `geometry.json` and view PNGs into main `.local/captures/<run>/`; `demo` shards multi-scene
runs automatically across pool workers, skips unused readout, stops early only on authored `demo_stop` or the existing
predator kill/cap rule (every other scene records its full demo window), burns subtitles and pipes directly to ffmpeg,
publishes each completed scene incrementally into main `.local/previews/demo-<scene>/` with `colab_meta.json`, local
`digest.json`/`digest.md` and inbox entry (unless `--no-inbox`), and retries any failed or crashed scene once before
reporting remaining failures by name. Results are comparable in framing/visibility/no-black-frames, not frame-for-frame
identical to local.
"""
import argparse
import collections
from concurrent.futures import ThreadPoolExecutor
import json
import math
import os
import secrets
import shutil
import subprocess
import sys
import threading
import time
from pathlib import Path

sys.dont_write_bytecode = True
import colab_pool as pool
import demo_digest
import demo_record
import film_stages
import headless_server as server
import preview

DEFAULT_MACHINE = 'l4'
DEFAULT_DEMO_MACHINE = 'auto'
MACHINE_CHOICES = ('auto', *sorted(pool.MACHINES))
DEFAULT_DEMO_WORKERS = 4
CAPTURE_SCREENS = (
    'care', 'care_busy', 'window_status', 'window_inspect', 'window_skills', 'window_rules', 'window_family', 'window_give_up', 'cutter',
    'human', 'shop', 'exam', 'keeper', 'magnifier',
)


# Outer safety cap only: a healthy lockstep demo may be slow (a busy scene took over 1s per tick), so what fails a job is
# colab_pool.DEMO_STALL_S without any new file on the VM. The cap starts at the first recording; the base covers first
# boot and the encode drain.
DEMO_BASE_S = 600
DEMO_SCENE_S = 240
DEMO_TICK_S = 4.0


def demo_timeout(ticks, *, machine=None):
    """Seconds one demo job may spend recording on the VM, from each scene's tick window."""
    total = DEMO_BASE_S + sum(DEMO_SCENE_S + DEMO_TICK_S * t for t in ticks)
    if machine == 'highmem':
        total *= 1.8
    return total


def validate_scenes_locally(source, scene_ids, require_smoke_demo=False):
    """Validate scene IDs (and optionally demo smoke metadata) locally before touching any billable VM.
    Delegates window, dual-camera and demo_stop detection to `demo_record.scene_demo_metadata`."""
    if not scene_ids:
        return {}
    probe = (
        'import json, sys\n'
        'sys.dont_write_bytecode = True\n'
        'sys.path.insert(0, sys.argv[1])\n'
        'import build_museum_full as bmf, demo_record as dr\n'
        'hold = getattr(bmf, "HOLD_TICKS", 80)\n'
        'out = {s.id: dr.scene_demo_metadata(s, hold) for s in bmf.museum_scenarios.S}\n'
        'print(json.dumps(out))\n'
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


def plan_demo_chunks(scene_ids, scenes_meta, *, window=None,
                     max_chunk_cost=demo_record.BATCH_MAX_COST, max_chunk_scenes=demo_record.BATCH_MAX_SCENES):
    """Split scenes into balanced Colab demo jobs (LPT order) using `demo_record.pack_demo_batches`."""
    unique = list(dict.fromkeys(scene_ids))
    items = []
    for sid in unique:
        info = scenes_meta.get(sid) or {}
        ticks = (window[1] - window[0]) if window else int(info.get('ticks') or 1200)
        dual = bool(info.get('dual', False))
        has_stop = bool(info.get('has_demo_stop', False)) and window is None
        items.append((sid, ticks, dual, has_stop))
    return demo_record.pack_demo_batches(
        items, max_batch_cost=max_chunk_cost, max_batch_scenes=max_chunk_scenes, sort_lpt=True,
    )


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


def build_demo_args(args, parser, scenes_override=None):
    scene_list = list(args.scenes if scenes_override is None else scenes_override)
    if args.step < 1 or args.fps < 1 or not math.isfinite(args.max_seconds) or args.max_seconds <= 0:
        parser.error('--step, --fps and --max-seconds must be positive')
    if args.follow_offset is not None and any(not math.isfinite(v) for v in args.follow_offset):
        parser.error('--follow-offset requires finite numbers')
    if args.topic and len(scene_list) != 1:
        parser.error('--topic accepts exactly one scene')
    if args.topic:
        preview.valid_topic(args.topic)
    if (getattr(args, 'stages', None) or getattr(args, 'from_log', None)) and len(scene_list) != 1:
        parser.error('--stages and --from-log accept exactly one scene')
    if getattr(args, 'stages', None) and getattr(args, 'from_log', None):
        parser.error('Specify at most one of --stages or --from-log')
    if min(args.size) <= 0:
        parser.error('--size requires positive dimensions')

    cmd = [
        '--camera', args.camera,
        *(('--follow-offset', *(str(v) for v in args.follow_offset)) if args.follow_offset is not None else ()),
        '--step', str(args.step),
        '--fps', str(args.fps),
        '--max-seconds', str(args.max_seconds),
        '--size', str(args.size[0]), str(args.size[1]),
    ]
    if getattr(args, 'no_scout', False):
        cmd.append('--no-scout')
    if getattr(args, 'stages', None):
        table = film_stages.load_shot_sheet(args.stages, expected_scene=scene_list[0])
        cmd += ['--stages-json', json.dumps(table, ensure_ascii=False, separators=(',', ':'))]
    elif getattr(args, 'from_log', None):
        log_path = Path(args.from_log)
        sid = scene_list[0]
        expect = None
        try:
            import build_museum_full as bmf
            sc = next((s for s in bmf.museum_scenarios.S if s.id == sid), None)
            if sc and sc.smoke:
                expect = sc.smoke.get('expect')
        except Exception:
            pass
        if log_path.suffix.lower() == '.json':
            table = film_stages.plan_stages(sid, subtitles=json.loads(log_path.read_text(encoding='utf-8')), expect=expect)
        else:
            table = film_stages.plan_stages(sid, log_lines=log_path.read_text(encoding='utf-8', errors='replace').splitlines(), expect=expect)
        cmd += ['--stages-json', json.dumps(table, ensure_ascii=False, separators=(',', ':'))]
    if args.window:
        cmd += ['--window', str(args.window[0]), str(args.window[1])]
    if args.topic:
        cmd += ['--topic', args.topic]
    if args.decision:
        cmd += ['--decision', args.decision]
    if getattr(args, 'no_early_stop', False):
        cmd.append('--no-early-stop')
    for view in args.view or ():
        cmd += ['--view', view]
    cmd += scene_list
    topics = [args.topic] if args.topic else [f'demo-{sid}' for sid in dict.fromkeys(scene_list)]
    return cmd, scene_list, topics


def copy_tree_files(src, dst):
    dst.mkdir(parents=True, exist_ok=True)
    for root, _, files in os.walk(src):
        rel = Path(root).relative_to(src)
        target_dir = dst / rel
        target_dir.mkdir(parents=True, exist_ok=True)
        for name in files:
            s = Path(root) / name
            tmp = target_dir / f'{name}.{secrets.token_hex(3)}.tmp'
            shutil.copy2(s, tmp)
            os.replace(tmp, target_dir / name)


_TOPIC_LOCAL_META_FILES = frozenset({'colab_meta.json', 'demo_stdout.txt', 'digest.json', 'digest.md'})


def sync_topic_files(src, dst):
    """Atomically copy every file from ``src`` into ``dst`` and remove stale artifacts from older recordings."""
    src = Path(src)
    dst = Path(dst)
    copy_tree_files(src, dst)
    keep = {p.relative_to(src).as_posix() for p in src.rglob('*') if p.is_file()}
    for existing in list(dst.rglob('*')):
        if not existing.is_file():
            continue
        rel = existing.relative_to(dst).as_posix()
        if rel not in keep and rel not in _TOPIC_LOCAL_META_FILES:
            existing.unlink(missing_ok=True)


def _topic_display_meta(topic_dir, topic):
    topic_meta = json.loads((topic_dir / 'topic.json').read_text(encoding='utf-8')) if (topic_dir / 'topic.json').is_file() else {}
    sub_meta = json.loads((topic_dir / 'subtitles.json').read_text(encoding='utf-8')) if (topic_dir / 'subtitles.json').is_file() else {}
    title = topic_meta.get('title', topic)
    scene_label = sub_meta.get('scene', {}).get('label', topic)
    videos = sorted(p.name for p in topic_dir.iterdir() if p.is_file() and p.suffix.lower() == '.mp4')
    return title, scene_label, videos


def _shot_check_ok(topic_dir, topic):
    """Return True only when `shot_check.json` exists in `topic_dir` and reports `ok: true`."""
    check_path = Path(topic_dir) / 'shot_check.json'
    if not check_path.is_file():
        print(f'SHOT_CHECK_FAILED {topic}: missing shot_check.json (shot sheet required to register card)',
              file=sys.stderr, flush=True)
        return False
    try:
        check = json.loads(check_path.read_text(encoding='utf-8'))
    except (OSError, ValueError) as exc:
        print(f'SHOT_CHECK_FAILED {topic}: unreadable shot_check.json ({exc})', file=sys.stderr, flush=True)
        return False
    if not check.get('ok'):
        detail = '; '.join(str(e) for e in (check.get('errors') or ())) or 'check failed'
        print(f'SHOT_CHECK_FAILED {topic}: {detail}', file=sys.stderr, flush=True)
        return False
    return True


def publish_demo_topic(src_topic, topic, meta, *, no_inbox=False, decision=None, stdout_file=None,
                       published_topics=None, pub_lock=None, announce_incremental=False):
    """Atomically publish one completed demo topic to preview.OUT, refresh digest, and register inbox."""
    src_topic = Path(src_topic)
    if not src_topic.is_dir():
        return None
    dst_topic = preview.OUT / topic
    with pool.file_lock(preview.OUT / '.publish.lock'):
        sync_topic_files(src_topic, dst_topic)
        if stdout_file is not None and Path(stdout_file).is_file():
            shutil.copy2(stdout_file, dst_topic / 'demo_stdout.txt')
        (dst_topic / 'colab_meta.json').write_text(
            json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
        if (dst_topic / 'subtitles.json').is_file() and demo_digest.available():
            demo_digest.write(dst_topic, demo_digest.digest_of(dst_topic))
        elif (dst_topic / 'subtitles.json').is_file():
            print(f'{topic}: no digest here (sparse checkout); run scripts/demo_digest.py refresh {topic} in a full checkout',
                  flush=True)
        title, scene_label, videos = _topic_display_meta(dst_topic, topic)
        inbox_added = False
        if videos and not no_inbox and _shot_check_ok(dst_topic, topic):
            sheet_q = None
            sheet_path = dst_topic / 'stage_plan.json'
            if sheet_path.is_file():
                try:
                    sheet_q = json.loads(sheet_path.read_text(encoding='utf-8')).get('question')
                except (OSError, ValueError):
                    sheet_q = None
            final_decision = (decision or sheet_q or
                              f'看 {scene_label} 的自动交互录像（玩家操作、台词与表情动作字幕），确认表现是否满意')
            preview.inbox(argparse.Namespace(
                action='add', id=topic, title=title,
                url=f'../{topic}/index.html', decision=final_decision,
                entry=None, look_only=False, kind='motion', scene=None, questions_json=None,
            ))
            inbox_added = True
        if published_topics is not None:
            if pub_lock is not None:
                with pub_lock:
                    published_topics.add(topic)
            else:
                published_topics.add(topic)
    if announce_incremental:
        print(f'Demo published live: {dst_topic} (videos={len(videos)}, inbox={topic if inbox_added else "skipped"})',
              flush=True)
    return dict(topic=topic, dst_topic=dst_topic, title=title, scene_label=scene_label,
                videos=videos, inbox_added=inbox_added)


def publish_finished_demos(extract_dir, source, error, *, commit=None, no_inbox=True,
                           decision=None, already_published=None):
    """Publish the scenes an interrupted/timed-out job already downloaded: a finished recording is never lost."""
    previews = Path(extract_dir) / 'previews'
    if not previews.is_dir():
        return
    published = set(already_published or ())
    for src_topic in sorted(p for p in previews.iterdir() if p.is_dir()):
        if src_topic.name in published:
            continue
        dst_topic = preview.OUT / src_topic.name
        with pool.file_lock(preview.OUT / '.publish.lock'):
            sync_topic_files(src_topic, dst_topic)
            meta = {'mode': 'demo', 'partial': True, 'source': str(source), 'error': str(error)}
            if commit:
                meta['commit'] = commit
            (dst_topic / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
            if (dst_topic / 'subtitles.json').is_file() and demo_digest.available():
                demo_digest.write(dst_topic, demo_digest.digest_of(dst_topic))
            title, scene_label, mp4s = _topic_display_meta(dst_topic, src_topic.name)
            if mp4s and not no_inbox and _shot_check_ok(dst_topic, src_topic.name):
                final_decision = (decision or
                                  f'看 {scene_label} 的自动交互录像（玩家操作、台词与表情动作字幕），确认表现是否满意')
                preview.inbox(argparse.Namespace(
                    action='add', id=src_topic.name, title=title,
                    url=f'../{src_topic.name}/index.html', decision=final_decision,
                    entry=None, look_only=False, kind='motion', scene=None, questions_json=None,
                ))
            if already_published is not None:
                already_published.add(src_topic.name)
        videos = len(mp4s)
        print(f'Demo output (finished before the job failed): {dst_topic} '
              f'(url={preview.REVIEW_BASE}/.local/previews/{src_topic.name}/index.html, videos={videos})', flush=True)


def add_common_flags(subparser):
    subparser.add_argument('--worktree', type=Path, default=argparse.SUPPRESS,
                           help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    subparser.add_argument('--machine', choices=MACHINE_CHOICES, default=argparse.SUPPRESS,
                           help='Colab machine shape (capture default: l4; demo default: auto = l4 -> t4 -> highmem)')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, default=None,
                        help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--machine', choices=MACHINE_CHOICES, default=None,
                        help='Colab machine shape (capture default: l4; demo default: auto = l4 -> t4 -> highmem)')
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
    p_cap.add_argument('scenes', nargs='*')

    p_demo = sub.add_parser('demo', help='Run scripts/demo_record.py on Colab and download to .local/previews/demo-<scene>/')
    add_common_flags(p_demo)
    p_demo.add_argument('--from-demo-needed', action='store_true',
                        help='Record all watch-only scenes missing a current demo (from playtest_list.py --demo-needed)')
    p_demo.add_argument('--until', help='Override installed runtime commit for --from-demo-needed')
    p_demo.add_argument('--workers', type=int, default=None,
                        help=f'Max parallel pool jobs for multi-scene demos (default: auto, up to {DEFAULT_DEMO_WORKERS})')
    p_demo.add_argument('--no-early-stop', action='store_true',
                        help='Disable live early stop on authored demo_stop / predator rules and record full windows')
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
    p_demo.add_argument('--view', action='append', help='declared view ID; `first`: through the eyes of the scripted owner')
    p_demo.add_argument('--stages', type=Path, help='Stage table JSON driving camera actors/counterparts (single scene)')
    p_demo.add_argument('--from-log', type=Path, help='Plan stage camera actors/counterparts from a local log or subtitles.json (single scene)')
    p_demo.add_argument('--no-scout', action='store_true', help='Disable automatic headless scout pass for autonomous scenes')
    p_demo.add_argument('--no-inbox', action='store_true')
    p_demo.add_argument('scenes', nargs='*')

    args = parser.parse_args()
    if args.machine is None:
        args.machine = DEFAULT_DEMO_MACHINE if args.mode == 'demo' else DEFAULT_MACHINE

    if args.mode == 'demo':
        if args.workers is not None and args.workers < 1:
            p_demo.error('--workers must be >= 1')
        if args.from_demo_needed:
            if args.topic:
                p_demo.error('--from-demo-needed cannot be combined with --topic')
            import playtest_list
            needed = playtest_list.demo_needed(args.until)
            if not needed and not args.scenes:
                print('All watch-only scenes already have a current demo.', flush=True)
                return 0
            args.scenes = list(dict.fromkeys([*needed, *args.scenes]))
        if not args.scenes:
            p_demo.error('Specify at least one scene or pass --from-demo-needed')
        if not args.no_inbox and not args.stages:
            p_demo.error('Refusing to register a demo card without a shot sheet (--stages <sheet.json>)')
        _, scene_ids, _ = build_demo_args(args, p_demo)
        source = pool.require_clean_worktree(args.worktree, purpose='Colab demo')
        scenes = validate_scenes_locally(source, scene_ids, require_smoke_demo=(not args.window))
        seed_path = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
        if not seed_path.is_file():
            raise FileNotFoundError(f'Missing museum seed level.dat: {seed_path}')
        return run_demo_orchestrator(scene_ids, source, args, p_demo, scenes, seed_path)

    tool_args, scene_ids = build_capture_args(args, p_cap)
    source = pool.require_clean_worktree(args.worktree, purpose='Colab capture')
    validate_scenes_locally(source, scene_ids, require_smoke_demo=False)

    seed_path = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
    if not seed_path.is_file():
        raise FileNotFoundError(f'Missing museum seed level.dat: {seed_path}')

    tmp_stage = server.COMMON / '.local/tmp' / f'colab-capture-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
    extract_dir = tmp_stage / 'extracted'
    tmp_stage.mkdir(parents=True, exist_ok=False)

    try:
        label = f'Colab capture ({" ".join(scene_ids[:4])})'
        run_info = pool.run_pooled_job(
            source=source,
            job_kind='capture',
            requested_machine=args.machine,
            job_payload={
                'mode': 'capture',
                'tool_args': tool_args,
                'size': list(args.size),
                'topics': [],
            },
            stage_dir=tmp_stage,
            extract_to=extract_dir,
            seed_path=seed_path,
            timeout=1800,
            label=label,
        )

        result_file = extract_dir / 'colab_result.json'
        result_summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else None
        tool_rc = int(result_summary['exit_code']) if result_summary else 1
        timings = run_info['local_timings']
        usage_during = run_info['usage_during']
        gl_info = result_summary.get('gl') if result_summary else None

        meta = {
            'mode': 'capture',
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


def run_demo_orchestrator(scene_ids, source, args, parser, scenes_meta, seed_path):
    """Shard scenes into balanced pool jobs, run in parallel, retry crashed scenes once, report failures by name."""
    commit = pool.git(source, 'rev-parse', 'HEAD')
    chunks = plan_demo_chunks(scene_ids, scenes_meta, window=args.window)
    workers = args.workers if args.workers is not None else min(DEFAULT_DEMO_WORKERS, max(1, len(chunks)))
    workers = max(1, min(workers, len(chunks)))

    if len(chunks) > 1 or workers > 1:
        print(f'Demo plan: {len(scene_ids)} scene(s) -> {len(chunks)} chunk(s) across up to {workers} worker(s) '
              f'(machine={args.machine})', flush=True)
        for idx, ch in enumerate(chunks, 1):
            t_sum = sum(args.window[1] - args.window[0] if args.window else (scenes_meta[s]['ticks'] or 0) for s in ch)
            print(f'  chunk {idx}/{len(chunks)}: {", ".join(ch)} ({t_sum}t)', flush=True)

    work_queue = collections.deque((ch, 1) for ch in chunks)
    queue_lock = threading.Lock()
    pub_lock = threading.Lock()
    published_topics = set()
    failed_final = {}
    retried_scenes = set()
    abort_event = threading.Event()
    t0 = time.monotonic()

    def _run_demo_chunk(chunk_scenes, chunk_label):
        tool_args, chunk_ids, topics = build_demo_args(args, parser, scenes_override=chunk_scenes)
        topic_for = dict(zip(chunk_ids, topics))
        tmp_stage = server.COMMON / '.local/tmp' / f'colab-demo-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(3)}'
        extract_dir = tmp_stage / 'extracted'
        tmp_stage.mkdir(parents=True, exist_ok=False)

        live_meta_base = {
            'mode': 'demo',
            'commit': commit,
            'source': str(source),
            'requested_machine': args.machine,
            'incremental': True,
        }

        def _on_downloaded(topic, target_dir):
            publish_demo_topic(
                Path(target_dir) / 'previews' / topic, topic, dict(live_meta_base),
                no_inbox=args.no_inbox, decision=args.decision,
                published_topics=published_topics, pub_lock=pub_lock, announce_incremental=True,
            )

        ticks = [args.window[1] - args.window[0] if args.window else scenes_meta[sid]['ticks']
                 for sid in dict.fromkeys(chunk_ids)]
        timeout_s = demo_timeout(ticks, machine=args.machine)

        try:
            try:
                run_info = pool.run_pooled_job(
                    source=source,
                    job_kind='demo',
                    requested_machine=args.machine,
                    job_payload={
                        'mode': 'demo',
                        'tool_args': tool_args,
                        'size': list(args.size),
                        'topics': topics,
                    },
                    stage_dir=tmp_stage,
                    extract_to=extract_dir,
                    seed_path=seed_path,
                    timeout=timeout_s,
                    label=chunk_label,
                    on_demo_downloaded=_on_downloaded,
                )
            except BaseException as error:
                publish_finished_demos(
                    extract_dir, source, error, commit=commit,
                    no_inbox=args.no_inbox, decision=args.decision, already_published=published_topics,
                )
                with pub_lock:
                    missing = [sid for sid in chunk_ids if topic_for[sid] not in published_topics]
                if isinstance(error, KeyboardInterrupt):
                    raise
                return dict(
                    rc=1, published=[sid for sid in chunk_ids if sid not in missing],
                    failed_terminal={}, retryable={sid: str(error) for sid in missing},
                    run_info=None, error=str(error),
                )

            result_file = extract_dir / 'colab_result.json'
            result_summary = json.loads(result_file.read_text(encoding='utf-8')) if result_file.is_file() else None
            tool_rc = int(result_summary['exit_code']) if result_summary else 1
            timings = run_info['local_timings']
            usage_during = run_info['usage_during']
            gl_info = result_summary.get('gl') if result_summary else None

            meta = {
                'mode': 'demo',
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

            demos = (result_summary or {}).get('demos', ())
            demo_summary = (result_summary or {}).get('demo_summary') or {}
            vm_failed = dict(demo_summary.get('failed') or {})
            stdout_file = extract_dir / 'demo_stdout.txt'
            if demos:
                for demo in demos:
                    topic = demo['topic']
                    src_topic = extract_dir / 'previews' / topic
                    dst_topic = preview.OUT / topic
                    try:
                        if src_topic.is_dir():
                            publish_demo_topic(
                                src_topic, topic, meta,
                                no_inbox=args.no_inbox, decision=args.decision,
                                stdout_file=stdout_file if stdout_file.is_file() else None,
                                published_topics=published_topics, pub_lock=pub_lock, announce_incremental=False,
                            )
                        else:
                            with pool.file_lock(preview.OUT / '.publish.lock'):
                                dst_topic.mkdir(parents=True, exist_ok=True)
                                if stdout_file.is_file():
                                    shutil.copy2(stdout_file, dst_topic / 'demo_stdout.txt')
                                (dst_topic / 'colab_meta.json').write_text(
                                    json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
                    except OSError as exc:
                        print(f'Failed to finalize published demo {topic}: {exc}', file=sys.stderr, flush=True)
                        continue
                    print(f'Demo output: {dst_topic} (url={preview.REVIEW_BASE}/.local/previews/{topic}/index.html, '
                          f'videos={demo["videos"]}, inbox={"skipped" if args.no_inbox or not demo["videos"] else topic})', flush=True)
            else:
                fail_dir = server.COMMON / '.local/captures' / f'colab-demo-failed-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
                fail_dir.mkdir(parents=True, exist_ok=True)
                if (extract_dir / 'failed').is_dir():
                    copy_tree_files(extract_dir / 'failed', fail_dir / 'failed')
                if stdout_file.is_file():
                    shutil.copy2(stdout_file, fail_dir / 'demo_stdout.txt')
                (fail_dir / 'colab_meta.json').write_text(json.dumps(meta, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
                print(f'Demo failed ({chunk_label}); diagnostics saved to {fail_dir}', flush=True)

            if gl_info:
                print(f'Colab GL: backend={gl_info.get("backend")} renderer={gl_info.get("renderer")} '
                      f'version={gl_info.get("version")} nvidia_java={bool(gl_info.get("nvidia_smi_java"))}', flush=True)
            print(f'Colab wall={timings["total_wall_s"]:.1f}s ({("cold" if run_info["was_cold"] else "warm")}) '
                  f'ensure={timings.get("ensure_s", 0):.1f}s exec={timings.get("exec_s", 0):.1f}s '
                  f'dl={timings.get("download_s", 0):.1f}s cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
                  f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}', flush=True)

            with pub_lock:
                done_ids = [sid for sid in chunk_ids if topic_for[sid] in published_topics]
                missing = [sid for sid in chunk_ids if topic_for[sid] not in published_topics]
            failed_terminal = {sid: vm_failed[sid] for sid in missing if sid in vm_failed}
            retryable = {sid: f'missing from chunk output (rc={tool_rc})' for sid in missing if sid not in vm_failed}
            return dict(
                rc=tool_rc if (failed_terminal or retryable) else 0,
                published=done_ids, failed_terminal=failed_terminal, retryable=retryable,
                run_info=run_info, error=None,
            )
        finally:
            shutil.rmtree(tmp_stage, ignore_errors=True)

    def _worker_loop(worker_id):
        while not abort_event.is_set():
            with queue_lock:
                if not work_queue:
                    return
                chunk, attempt = work_queue.popleft()
            tag = f'Colab demo w{worker_id}' + (' retry' if attempt > 1 else '') + f' ({" ".join(chunk[:4])})'
            try:
                res = _run_demo_chunk(chunk, tag)
            except KeyboardInterrupt:
                abort_event.set()
                raise
            with queue_lock:
                for sid, reason in res['failed_terminal'].items():
                    failed_final[sid] = reason
                for sid, reason in res['retryable'].items():
                    if attempt < 2 and sid not in retried_scenes:
                        retried_scenes.add(sid)
                        print(f'Re-queuing failed scene {sid} for coordinator retry 2/2 ({reason})',
                              file=sys.stderr, flush=True)
                        work_queue.append(([sid], attempt + 1))
                    else:
                        failed_final[sid] = reason

    if workers == 1:
        _worker_loop(1)
    else:
        with ThreadPoolExecutor(max_workers=workers) as ex:
            futs = [ex.submit(_worker_loop, wid) for wid in range(1, workers + 1)]
            for fut in futs:
                fut.result()

    wall_s = round(time.monotonic() - t0, 1)
    ordered = list(dict.fromkeys(scene_ids))
    topic_for = lambda sid: args.topic if args.topic else f'demo-{sid}'
    succeeded = [sid for sid in ordered if topic_for(sid) in published_topics]
    for sid in ordered:
        if topic_for(sid) not in published_topics and sid not in failed_final:
            failed_final[sid] = 'not produced'
    if len(chunks) > 1 or failed_final:
        print(f'Demo run summary: {len(succeeded)}/{len(ordered)} succeeded in {wall_s:.1f}s'
              + (f', retried={len(retried_scenes)}' if retried_scenes else '')
              + (f', FAILED={len(failed_final)}' if failed_final else ''), flush=True)
        for sid, reason in sorted(failed_final.items()):
            print(f'  FAILED {sid}: {reason}', file=sys.stderr, flush=True)
    return 1 if failed_final else 0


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
