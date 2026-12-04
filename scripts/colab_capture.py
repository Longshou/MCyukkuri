#!/usr/bin/env python
"""Run hidden-client museum captures and auto-recorded interaction demos on Google Colab (default L4 GPU).

Ships the committed revision of a worktree via a small git bundle (refusing dirty worktrees) plus
the untracked museum seed level.dat, provisions a Colab VM through D:\\uv\\colab-yk.cmd (override
with MCY_COLAB_CLI), sets up headless X11 + NVIDIA L4 OpenGL (Xvfb + VirtualGL EGL, falling back to
Mesa llvmpipe when no GPU is attached), builds the Linux client runtime with Gradle, runs
scripts/capture_museum.py or scripts/demo_record.py on the VM, downloads results directly into the
main checkout (.local/captures/<run>/ or .local/previews/demo-<scene>/), registers review inbox
entries locally (unless --no-inbox), and always stops the VM in a finally path.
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
import colab_smoke as cs
import demo_record
import headless_server as server
import preview

DEFAULT_MACHINE = 'l4'
CAPTURE_SCREENS = (
    'care', 'care_busy', 'care_inspect', 'care_observe', 'care_lineage', 'cutter',
    'human', 'shop', 'exam', 'badge', 'keeper', 'magnifier',
)

REMOTE_CAPTURE_DRIVER = cs.REMOTE_COMMON + r'''
import threading

SEED_UPLOAD = Path('/content/level.dat')
VGL_DEB_URL = 'https://github.com/VirtualGL/virtualgl/releases/download/3.1.1/virtualgl_3.1.1_amd64.deb'
VGLRUN = '/opt/VirtualGL/bin/vglrun'


def parse_glxinfo(text):
    out = {}
    for key, prefix in (
        ('vendor', 'OpenGL vendor string:'),
        ('renderer', 'OpenGL renderer string:'),
        ('version', 'OpenGL version string:'),
        ('core_version', 'OpenGL core profile version string:'),
        ('direct_rendering', 'direct rendering:'),
    ):
        for line in text.splitlines():
            s = line.strip()
            if s.startswith(prefix):
                out[key] = s.removeprefix(prefix).strip()
                break
    return out


def setup_gl_and_deps(mode, size):
    """Install lightweight X11/GL/font packages, configure NVIDIA L4 via VirtualGL EGL (or llvmpipe fallback),
    start a persistent Xvfb display, and return (env, gl_info, xvfb_proc)."""
    t0 = time.monotonic()
    ensure_nbtlib()
    if importlib.util.find_spec('PIL') is None:
        if shutil.which('uv'):
            run(['uv', 'pip', 'install', '--system', '--quiet', 'Pillow'])
        else:
            run([sys.executable, '-m', 'pip', 'install', '-q', 'Pillow'])

    has_nvidia_egl = Path('/usr/lib64-nvidia/libEGL_nvidia.so.0').is_file()
    apt_pkgs = [
        'mesa-utils',
        'libxrandr2', 'libxinerama1', 'libxcursor1', 'libxi6', 'libxxf86vm1', 'libopenal1',
    ]
    if has_nvidia_egl:
        apt_pkgs += ['libxtst6', 'libglu1-mesa']
    if mode == 'demo':
        apt_pkgs.append('fonts-noto-cjk')

    apt_env = dict(os.environ, DEBIAN_FRONTEND='noninteractive')
    run(['apt-get', 'update', '-qq'], env=apt_env)
    run(['apt-get', 'install', '-y', '-qq', '--no-install-recommends', *apt_pkgs], env=apt_env)

    # Start persistent Xvfb for the entire capture/demo session.
    w = max(1280, int(size[0]))
    h = max(720, int(size[1]))
    display = ':99'
    lock_file = Path('/tmp/.X99-lock')
    if lock_file.exists():
        lock_file.unlink(missing_ok=True)
    xvfb = subprocess.Popen(
        ['Xvfb', display, '-screen', '0', f'{w}x{h}x24', '-nolisten', 'tcp', '+extension', 'GLX', '+render', '-noreset'],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    time.sleep(1.0)
    if xvfb.poll() is not None:
        raise RuntimeError(f'Xvfb failed to start (exit {xvfb.returncode})')

    run_env = dict(os.environ)
    run_env['DISPLAY'] = display
    run_env['PYTHONUNBUFFERED'] = '1'
    run_env['PYTHONUTF8'] = '1'
    javac_bin = shutil.which('javac')
    if javac_bin:
        run_env['JAVA_HOME'] = str(Path(javac_bin).resolve().parent.parent)
    # Silence OpenJDK 21 cgroup warnings on stdout inside Colab's container so pose_client.py's JSON-lines reader parses cleanly.
    existing_jdk_opts = run_env.get('JDK_JAVA_OPTIONS', '').strip()
    run_env['JDK_JAVA_OPTIONS'] = f'{existing_jdk_opts} -Xlog:os+container=off'.strip()

    gl_info = {'has_nvidia_egl': has_nvidia_egl, 'backend': 'llvmpipe'}
    if has_nvidia_egl:
        egl_json = Path('/tmp/10_nvidia.json')
        egl_json.write_text('{"file_format_version":"1.0.0","ICD":{"library_path":"libEGL_nvidia.so.0"}}\n', encoding='utf-8')
        if not Path(VGLRUN).is_file():
            run(['curl', '-fsSL', '-o', '/tmp/virtualgl.deb', VGL_DEB_URL])
            run(['dpkg', '-i', '/tmp/virtualgl.deb'])
        nvidia_env = dict(run_env)
        nvidia_env['__EGL_VENDOR_LIBRARY_FILENAMES'] = str(egl_json)
        existing_ld = nvidia_env.get('LD_LIBRARY_PATH', '')
        nvidia_env['LD_LIBRARY_PATH'] = f'/usr/lib64-nvidia:{existing_ld}' if existing_ld else '/usr/lib64-nvidia'
        probe = subprocess.run([VGLRUN, '-d', 'egl', 'glxinfo', '-B'], env=nvidia_env, capture_output=True, text=True)
        parsed = parse_glxinfo(probe.stdout)
        print(f'[colab-driver] VirtualGL EGL glxinfo (rc={probe.returncode}): {json.dumps(parsed)}', flush=True)
        if probe.returncode == 0 and 'NVIDIA' in parsed.get('renderer', ''):
            run_env = nvidia_env
            run_env['MCY_CLIENT_WRAPPER'] = f'{VGLRUN} -d egl'
            gl_info.update(parsed)
            gl_info['backend'] = 'virtualgl-egl'
            gl_info['glxinfo_raw'] = probe.stdout.strip()
        else:
            print(f'[colab-driver] WARNING: VirtualGL NVIDIA probe failed, falling back to Mesa llvmpipe:\n{probe.stdout}\n{probe.stderr}',
                  flush=True)

    if gl_info['backend'] == 'llvmpipe':
        if shutil.which('nvidia-smi'):
            # A GPU is attached: never silently render on the CPU and bill an L4 for it.
            raise RuntimeError('NVIDIA GPU present but VirtualGL EGL did not select it; refusing the llvmpipe fallback')
        probe =subprocess.run(['glxinfo', '-B'], env=run_env, capture_output=True, text=True)
        parsed = parse_glxinfo(probe.stdout)
        print(f'[colab-driver] Mesa glxinfo (rc={probe.returncode}): {json.dumps(parsed)}', flush=True)
        gl_info.update(parsed)
        gl_info['glxinfo_raw'] = probe.stdout.strip()

    if mode == 'demo':
        ffmpeg_bin = shutil.which('ffmpeg')
        if not ffmpeg_bin:
            raise RuntimeError('ffmpeg not found on Colab VM')
        dst_ffmpeg = REPO / '.local/tools/video-decode/imageio_ffmpeg/binaries/ffmpeg'
        dst_ffmpeg.parent.mkdir(parents=True, exist_ok=True)
        if dst_ffmpeg.exists() or dst_ffmpeg.is_symlink():
            dst_ffmpeg.unlink()
        dst_ffmpeg.symlink_to(Path(ffmpeg_bin).resolve())
        cjk_font = Path('/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc')
        if not cjk_font.is_file():
            # Fallback: symlink any installed Noto CJK font if Debian packaged it under another path.
            candidates = sorted(Path('/usr/share/fonts').rglob('*Noto*CJK*.ttc')) + sorted(Path('/usr/share/fonts').rglob('*Noto*CJK*.otf'))
            if candidates:
                cjk_font.parent.mkdir(parents=True, exist_ok=True)
                cjk_font.symlink_to(candidates[0])

    return run_env, gl_info, xvfb, round(time.monotonic() - t0, 2)


def extract_client_gl_lines(cap_dir):
    """Collect GL/LWJGL/renderer lines from capture stdout.log and instance/logs/latest.log."""
    found = []
    pat = re.compile(r'(Backend library|\bGL version\b|\bOpenGL\b|\bNVIDIA\b|\bllvmpipe\b|\bGLX\b|\bEGL\b|\bVirtualGL\b|Created: \d+x\d+|\bGL_RENDERER\b|\bRenderSystem\b)', re.I)
    for rel in ('stdout.log', 'instance/logs/latest.log'):
        p = cap_dir / rel
        if not p.is_file():
            continue
        with p.open('r', encoding='utf-8', errors='replace') as fh:
            for line in fh:
                if '[trace]' in line or '[capture-read]' in line:
                    continue
                if pat.search(line):
                    cleaned = line.strip()
                    if cleaned and cleaned not in found:
                        found.append(cleaned)
                        if len(found) >= 40:
                            return found
    return found


def parse_capture_log_timings(cap_dir):
    """Parse client boot, museum build, and capture duration from instance/logs/latest.log or stdout.log."""
    log_path = cap_dir / 'instance/logs/latest.log'
    if not log_path.is_file():
        log_path = cap_dir / 'stdout.log'
    if not log_path.is_file():
        return {}
    ts_re = re.compile(r'^\[(?:[^\]]*\s)?(\d{2}):(\d{2}):(\d{2})(?:\.(\d{3}))?\]')
    first_ts = login_ts = built_ts = last_ts = None
    with log_path.open('r', encoding='utf-8', errors='replace') as fh:
        for line in fh:
            m = ts_re.match(line)
            if not m:
                continue
            h, mn, s = int(m.group(1)), int(m.group(2)), int(m.group(3))
            ms = int(m.group(4)) if m.group(4) else 0
            ts = h * 3600 + mn * 60 + s + ms / 1000.0
            if first_ts is None:
                first_ts = ts
            elif ts + 43200 < first_ts:
                ts += 86400
            last_ts = ts
            if login_ts is None and ('CapturePlayer[' in line and 'logged in' in line):
                login_ts = ts
            if built_ts is None and 'MCYMUSEUM_BUILD_COMPLETE' in line:
                built_ts = ts
    out = {}
    if first_ts is not None and login_ts is not None:
        out['client_start_log_s'] = round(login_ts - first_ts, 2)
    if login_ts is not None and built_ts is not None:
        out['museum_build_log_s'] = round(built_ts - login_ts, 2)
    if first_ts is not None and built_ts is not None:
        out['client_and_museum_log_s'] = round(built_ts - first_ts, 2)
    if built_ts is not None and last_ts is not None:
        out['capture_log_s'] = round(last_ts - built_ts, 2)
    elif first_ts is not None and last_ts is not None:
        out['client_total_log_s'] = round(last_ts - first_ts, 2)
    return out


def watch_nvidia_java(stop_event, result_holder):
    """Poll nvidia-smi while the client runs to confirm the Minecraft JVM itself uses the NVIDIA GPU."""
    if not shutil.which('nvidia-smi'):
        return
    while not stop_event.wait(5.0):
        r = subprocess.run(
            ['nvidia-smi', '--query-compute-apps=pid,process_name,used_memory', '--format=csv,noheader'],
            capture_output=True, text=True,
        )
        txt = (r.stdout or '').strip()
        if 'java' in txt.lower():
            result_holder['nvidia_smi_java'] = txt
            return
        # VirtualGL EGL creates graphics contexts too; check `nvidia-smi` full table for java.
        r2 = subprocess.run(['nvidia-smi'], capture_output=True, text=True)
        for line in (r2.stdout or '').splitlines():
            if 'java' in line.lower():
                result_holder['nvidia_smi_java'] = line.strip()
                return


def stage_failure_logs(cap_dir, failed_files):
    if cap_dir is None or not cap_dir.is_dir():
        return
    for rel, dst_name in (('stdout.log', 'client_stdout_tail.notrace.log'),
                          ('instance/logs/latest.log', 'latest_tail.notrace.log')):
        src = cap_dir / rel
        if src.is_file():
            lines = [ln for ln in src.read_text(encoding='utf-8', errors='replace').splitlines(keepends=True)
                     if '[trace]' not in ln][-500:]
            dst = STAGE / 'failed' / dst_name
            dst.parent.mkdir(parents=True, exist_ok=True)
            dst.write_text(''.join(lines), encoding='utf-8')
            failed_files.append(dst.relative_to(STAGE).as_posix())
    crash_dir = cap_dir / 'instance/crash-reports'
    if crash_dir.is_dir():
        for crash in sorted(crash_dir.glob('*.txt')):
            dst = STAGE / 'failed' / crash.name
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(crash, dst)
            failed_files.append(dst.relative_to(STAGE).as_posix())


def main():
    job = json.loads(JOB_PATH.read_text(encoding='utf-8'))
    mode = job['mode']
    timing = {}
    info = hw_info()
    print(f'[colab-driver] VM: {json.dumps(info)} mode={mode}', flush=True)

    # 1. Clone and check out exact commit
    sparse_dirs = ('src', 'gradle', 'scripts', 'preview/review') if mode == 'demo' else ('src', 'gradle', 'scripts')
    actual, timing['clone_s'] = clone_and_checkout(job, sparse_dirs=sparse_dirs, prefetch_main=False)

    # Place uploaded museum-seed level.dat where capture_museum.py reads it.
    if not SEED_UPLOAD.is_file():
        raise RuntimeError(f'Missing uploaded seed level.dat at {SEED_UPLOAD}')
    seed_dst = REPO / '.local/experimental-map/museum-seed/level.dat'
    seed_dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(SEED_UPLOAD, seed_dst)

    # 2. GL + system deps + Gradle client build + Linux runtime assembly
    xvfb = None
    try:
        run_env, gl_info, xvfb, timing['gl_deps_s'] = setup_gl_and_deps(mode, job.get('size', [1280, 720]))

        t1 = time.monotonic()
        gradlew = REPO / 'gradlew'
        os.chmod(gradlew, 0o755)
        run([str(gradlew), 'prepareClientRun', 'createClientLaunchScript', 'classes', '--no-daemon', '--console=plain'], cwd=REPO)
        assemble_linux_runtime(REPO, actual, mode='client')
        timing['gradle_and_runtime_s'] = round(time.monotonic() - t1, 2)
        timing['setup_build_s'] = round(timing['clone_s'] + timing['gl_deps_s'] + timing['gradle_and_runtime_s'], 2)

        # 3. Execute capture_museum.py or demo_record.py
        if mode == 'capture':
            cmd = [sys.executable, '-u', str(REPO / 'scripts/capture_museum.py'), *job['tool_args']]
        else:
            cmd = [sys.executable, '-u', str(REPO / 'scripts/demo_record.py'), '--no-inbox', *job['tool_args']]

        t2 = time.monotonic()
        print(f'[colab-driver] $ {" ".join(cmd)}', flush=True)
        stop_watch = threading.Event()
        watch_thread = threading.Thread(target=watch_nvidia_java, args=(stop_watch, gl_info), daemon=True)
        watch_thread.start()

        proc = subprocess.Popen(cmd, cwd=REPO, env=run_env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding='utf-8', errors='replace')
        stdout_lines = []
        cap_dirs = []
        t_capture_done = None
        for line in proc.stdout:
            sys.stdout.write(line)
            sys.stdout.flush()
            stdout_lines.append(line)
            m = re.match(r'^Capture output:\s*(.+)$', line.strip())
            if m:
                cap_dirs.append(Path(m.group(1).strip()))
            if mode == 'demo' and line.startswith('Wall time: ') and t_capture_done is None:
                # First "Wall time:" inside demo_record comes from the capture_museum.py child process.
                t_capture_done = time.monotonic()
        tool_rc = proc.wait()
        stop_watch.set()
        watch_thread.join(timeout=2.0)
        t_end = time.monotonic()

        timing['tool_total_s'] = round(t_end - t2, 2)
        if mode == 'demo' and t_capture_done is not None:
            timing['capture_wall_s'] = round(t_capture_done - t2, 2)
            timing['encode_wall_s'] = round(t_end - t_capture_done, 2)

        if not cap_dirs:
            candidates = sorted((REPO / '.local/captures').glob('*'), key=lambda p: p.stat().st_mtime) if (REPO / '.local/captures').is_dir() else []
            candidates = [p for p in candidates if p.is_dir()]
            if candidates:
                cap_dirs.append(candidates[-1])

        if cap_dirs:
            gl_info['client_log_lines'] = extract_client_gl_lines(cap_dirs[-1])
            timing.update(parse_capture_log_timings(cap_dirs[-1]))

        # 4. Stage artifacts to download
        if STAGE.exists():
            shutil.rmtree(STAGE)
        STAGE.mkdir(parents=True)
        stdout_name = 'capture_stdout.txt' if mode == 'capture' else 'demo_stdout.txt'
        (STAGE / stdout_name).write_text(''.join(stdout_lines), encoding='utf-8')

        failed_files = []
        summary = {
            'commit': actual,
            'mode': mode,
            'vm': info,
            'gl': gl_info,
            'timing': timing,
            'exit_code': tool_rc,
            'failed_files': failed_files,
        }

        if mode == 'capture':
            cap_dir = cap_dirs[-1] if cap_dirs else None
            views_staged = []
            if cap_dir is not None and cap_dir.is_dir():
                run_id = cap_dir.name
                summary['run_id'] = run_id
                dst_run = STAGE / 'run' / run_id
                dst_run.mkdir(parents=True, exist_ok=True)
                for meta_name in ('complete.json', 'plan.json', 'run.json'):
                    src = cap_dir / meta_name
                    if src.is_file():
                        shutil.copy2(src, dst_run / meta_name)
                for sub in sorted(cap_dir.iterdir()):
                    if not sub.is_dir() or sub.name == 'instance':
                        continue
                    dst_view = dst_run / sub.name
                    dst_view.mkdir(parents=True, exist_ok=True)
                    png_count = 0
                    for f in sorted(sub.iterdir()):
                        if not f.is_file():
                            continue
                        if f.name in ('contact-sheet.jpg', 'frames.json', 'selected-frames.json', 'geometry.json') or f.suffix.lower() == '.png':
                            shutil.copy2(f, dst_view / f.name)
                            if f.suffix.lower() == '.png':
                                png_count += 1
                    views_staged.append({'view': sub.name, 'pngs': png_count,
                                         'has_sheet': (dst_view / 'contact-sheet.jpg').is_file(),
                                         'has_frames': (dst_view / 'frames.json').is_file()})
                summary['views'] = views_staged
            if tool_rc != 0 or cap_dir is None or not (cap_dir / 'complete.json').is_file():
                stage_failure_logs(cap_dir, failed_files)
        else:
            # Demo mode: stage ONLY .local/previews/<topic>/* (encoded MP4s, subtitles.json, index.html, thumb.jpg, topic.json).
            previews_root = REPO / '.local/previews'
            demos_staged = []
            topics = job.get('topics', [])
            for topic in topics:
                src_dir = previews_root / topic
                if not src_dir.is_dir():
                    continue
                dst_dir = STAGE / 'previews' / topic
                dst_dir.mkdir(parents=True, exist_ok=True)
                mp4s = []
                for f in sorted(src_dir.iterdir()):
                    if f.is_file():
                        shutil.copy2(f, dst_dir / f.name)
                        if f.suffix.lower() == '.mp4':
                            mp4s.append(f.name)
                topic_meta = json.loads((src_dir / 'topic.json').read_text(encoding='utf-8')) if (src_dir / 'topic.json').is_file() else {}
                sub_meta = json.loads((src_dir / 'subtitles.json').read_text(encoding='utf-8')) if (src_dir / 'subtitles.json').is_file() else {}
                demos_staged.append({
                    'topic': topic,
                    'scene': topic_meta.get('inputs', {}).get('scene') or sub_meta.get('scene', {}).get('id'),
                    'title': topic_meta.get('title', topic),
                    'scene_label': sub_meta.get('scene', {}).get('label', topic),
                    'videos': mp4s,
                    'has_subtitles': (dst_dir / 'subtitles.json').is_file(),
                    'counts': {
                        'actions': len(sub_meta.get('player_actions', ())),
                        'speeches': len(sub_meta.get('speeches', ())),
                        'beats': len(sub_meta.get('beats', ())),
                        'videos': len(mp4s),
                    },
                })
            summary['demos'] = demos_staged
            if tool_rc != 0 or not demos_staged:
                stage_failure_logs(cap_dirs[-1] if cap_dirs else None, failed_files)

        (STAGE / 'colab_result.json').write_text(json.dumps(summary, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
        size = pack_stage()
        print(f'[colab-driver] Staged {OUT_TAR} ({size} bytes), exit_code={tool_rc}', flush=True)
    finally:
        if xvfb is not None and xvfb.poll() is None:
            xvfb.terminate()
            try:
                xvfb.wait(timeout=5)
            except subprocess.TimeoutExpired:
                xvfb.kill()


if __name__ == '__main__':
    main()
'''


def validate_scenes_locally(source, scene_ids, require_smoke_demo=False):
    """Validate scene IDs (and optionally demo smoke metadata) locally before provisioning a billable VM."""
    if not scene_ids:
        return
    probe = (
        'import json, sys; sys.dont_write_bytecode = True; sys.path.insert(0, sys.argv[1]); '
        'import museum_scenarios; '
        'out = {s.id: {"has_smoke": bool(s.smoke and ("ticks" in s.smoke or s.smoke.get("commands")))} '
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
    if any(not math.isfinite(v) for v in args.follow_offset):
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
        '--follow-offset', *(str(v) for v in args.follow_offset),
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


def add_common_flags(subparser):
    subparser.add_argument('--worktree', type=Path, default=argparse.SUPPRESS,
                           help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    subparser.add_argument('--machine', choices=sorted(cs.MACHINES), default=argparse.SUPPRESS,
                           help=f'Colab machine shape (default: {DEFAULT_MACHINE})')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, default=None,
                        help='Run this worktree HEAD on Colab (must have no uncommitted changes)')
    parser.add_argument('--machine', choices=sorted(cs.MACHINES), default=DEFAULT_MACHINE,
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
    p_demo.add_argument('--follow-offset', type=float, nargs=3, default=list(demo_record.DEFAULT_FOLLOW_OFFSET),
                        metavar=('LEFT', 'UP', 'FRONT'))
    p_demo.add_argument('--step', type=int, default=2)
    p_demo.add_argument('--fps', type=int, default=20)
    p_demo.add_argument('--window', type=int, nargs=2, metavar=('FIRST', 'LAST'))
    p_demo.add_argument('--max-seconds', type=float, default=40.0)
    p_demo.add_argument('--topic')
    p_demo.add_argument('--decision')
    p_demo.add_argument('--size', type=int, nargs=2, default=[1280, 720], metavar=('WIDTH', 'HEIGHT'))
    p_demo.add_argument('--tick-rate', type=float, default=20)
    p_demo.add_argument('--view', action='append')
    p_demo.add_argument('--no-inbox', action='store_true')
    p_demo.add_argument('scenes', nargs='+')

    args = parser.parse_args()
    if args.mode == 'capture':
        tool_args, scene_ids = build_capture_args(args, p_cap)
        topics = []
    else:
        tool_args, scene_ids, topics = build_demo_args(args, p_demo)

    source = cs.require_clean_worktree(args.worktree, purpose=f'Colab {args.mode}')
    validate_scenes_locally(source, scene_ids, require_smoke_demo=(args.mode == 'demo' and not args.window))

    seed_path = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
    if not seed_path.is_file():
        raise FileNotFoundError(f'Missing museum seed level.dat: {seed_path}')

    tmp_stage = server.COMMON / '.local/tmp' / f'colab-{args.mode}-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}'
    extract_dir = tmp_stage / 'extracted'
    tmp_stage.mkdir(parents=True, exist_ok=False)

    try:
        run_info = cs.run_colab_job(
            source=source,
            machine=args.machine,
            session_prefix=f'mcy-{args.mode}',
            job_payload={
                'mode': args.mode,
                'tool_args': tool_args,
                'size': list(args.size),
                'topics': topics,
            },
            driver_script=REMOTE_CAPTURE_DRIVER,
            stage_dir=tmp_stage,
            extract_to=extract_dir,
            extra_uploads=[(seed_path, '/content/level.dat')],
            timeout=1800,
            label=f'Colab {args.mode}',
        )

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
            'stopped_clean': run_info['stopped_clean'],
            'sessions_after': run_info['sessions_after'],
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

        landed_paths = []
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
            landed_paths.append(dst_run)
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
                    landed_paths.append(dst_topic)

                    # Register in the local review inbox ONLY after download (never on the VM).
                    if tool_rc == 0 and not args.no_inbox:
                        final_decision = (args.decision or
                                          f'看 {demo["scene_label"]} 的自动交互录像（玩家操作、台词与表情动作字幕），确认表现是否满意')
                        preview.inbox(argparse.Namespace(
                            action='add', id=topic, title=demo['title'],
                            url=f'../{topic}/index.html', decision=final_decision,
                            entry=None, look_only=False, kind='motion',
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
                landed_paths.append(fail_dir)
                print(f'Demo failed; diagnostics saved to {fail_dir}', flush=True)

        if gl_info:
            print(f'Colab GL: backend={gl_info.get("backend")} renderer={gl_info.get("renderer")} '
                  f'version={gl_info.get("version")} nvidia_java={bool(gl_info.get("nvidia_smi_java"))}', flush=True)
        print(f'Colab wall={timings["total_wall_s"]:.1f}s vm_up={timings.get("vm_up_s", 0):.1f}s '
              f'dl={timings.get("download_s", 0):.1f}s cu_rate={usage_during["rate_per_hr"] if usage_during else None}/hr '
              f'cu_delta={run_info["cu_spent_delta"]} cu_est={run_info["cu_spent_est"]}', flush=True)
        return tool_rc if run_info['stopped_clean'] else 1
    finally:
        shutil.rmtree(tmp_stage, ignore_errors=True)


if __name__ == '__main__':
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print('Interrupted; Colab session cleanup completed.', file=sys.stderr)
        raise SystemExit(130)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
