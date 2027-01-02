#!/usr/bin/env python
"""Capture museum scenes in a hidden client; visual self-check, never acceptance.

Usage:
    <py> scripts/capture_museum.py [--worktree PATH] [--smoke-commands] [--vantage]
        [--follow-at TICK SELECTOR ...] [--follow-offset L U F] [--view VIEW_ID ...]
        [--sample-window FIRST LAST STEP] [--hide-names]
        [--screen SCENE KIND SELECTOR ...] [--magnifier-distances D ...] [--gui-scale 2|3|4]
        [--size W H] [--lang zh_cn|en_us|ja_jp] [--no-wait] [--slots N] [SCENE ...]

Windows locally (Linux runs via `scripts/colab_capture.py`). Reuses the installed CI runtime (`--worktree` compiles
Java only) in main `.local/captures/<run>/`, holding `.local/captures/capture.lock` and one machine-wide smoke slot.
Writes per-view PNGs, tick-labelled contact sheets, `frames.json` (`gameTime`, `poseFrame`; read in recorded order
since client clocks can step back), `pose.jsonl` + `.json.gz` mesh evidence, and `capture_readout` summaries.
Screen kinds include `care`, `window_status`, `window_skills`, `window_inspect`, `magnifier` (run `--help` for full list);
the pet window kinds (`window_*`) are captured as the scene's scripted owner.
Scene `vantage=(dx,dz,yaw[,pitch])` or 5-tuple `(dx,dz,dy,yaw,pitch)` (default pitch 20°); `capture.views` supports
`follow`, `offset`, `look_at`, `position` and `criteria`. In-client `/museumcapture shot|sequence` works when enabled.
"""
import argparse
from contextlib import contextmanager
import importlib
import json
import math
import os
import secrets
import shlex
import subprocess
import sys
import time
from pathlib import Path

if os.name == 'nt':
    import msvcrt
else:
    import fcntl

sys.dont_write_bytecode = True
import smoke_museum as smoke
import smoke_slots as slots
from capture_readout import postprocess, select_frames, geometry_report
from PIL import Image, ImageDraw

server = smoke.server
SCREENS = ('care', 'care_busy', 'window_status', 'window_inspect', 'window_skills', 'window_rules', 'window_family', 'window_give_up', 'cutter',
           'human', 'shop', 'exam', 'keeper', 'magnifier')
# A lockstep capture is as slow as its scene is busy, so wall time alone never fails it: it fails when no file under the
# capture output has changed for STALL_S (a hung client), or, as a safety net only, past a generous cap of CAP_TICK_S per tick.
STALL_S = 600.0
CAP_TICK_S = 4.0


class Watchdog:
    """Raises TimeoutError once the capture output stops changing for STALL_S, or the outer cap passes."""

    def __init__(self, output, cap_s, stall_s=STALL_S, clock=time.monotonic):
        self.output, self.cap_s, self.stall_s, self.clock = Path(output), cap_s, stall_s, clock
        self.started = self.last_change = clock()
        self.seen = None
        self.checked = None

    def newest(self):
        """Newest mtime of the output's files, of each view's files and of the client log."""
        newest = 0.0
        for top in (self.output, self.output / 'instance' / 'logs'):
            if not top.is_dir():
                continue
            with os.scandir(top) as entries:
                for entry in entries:
                    try:
                        newest = max(newest, entry.stat().st_mtime)
                        if top is self.output and entry.is_dir() and entry.name != 'instance':
                            with os.scandir(entry.path) as views:
                                newest = max(newest, max((v.stat().st_mtime for v in views), default=0.0))
                    except OSError:
                        continue
        return newest

    def check(self):
        now = self.clock()
        if self.checked is not None and now - self.checked < 5.0:
            return
        self.checked = now
        newest = self.newest()
        if newest != self.seen:
            self.seen, self.last_change = newest, now
        if now - self.last_change > self.stall_s:
            raise TimeoutError(f'Capture stalled: no new file for {now - self.last_change:.0f}s in {self.output}')
        if now - self.started > self.cap_s:
            raise TimeoutError(f'Capture passed its safety cap of {self.cap_s:.0f}s in {self.output}')


@contextmanager
def capture_lock():
    """One capture across all worktrees; OS releases the file lock if its runner exits."""
    path = server.COMMON / '.local/captures/capture.lock'
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open('a+b') as lock:
        lock.seek(0)
        print(f'Acquiring capture lock (waiting if busy): {path}', flush=True)
        if os.name == 'nt':
            while True:
                try:
                    msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                    break
                except PermissionError:
                    time.sleep(1)
            try:
                yield
            finally:
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            while True:
                try:
                    fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
                    break
                except BlockingIOError:
                    time.sleep(1)
            try:
                yield
            finally:
                fcntl.flock(lock.fileno(), fcntl.LOCK_UN)


def capture_ticks(capture):
    """Scene-owned single ticks and (first, last, step) sequences; endpoints included."""
    ticks = set(capture['shots'])
    for first, last, step in capture['sequences']:
        ticks.update(range(first, last + 1, step))
    return sorted(ticks)


# The scripted owner of every scene (ScenarioCommands.TOOL_OPERATOR): in a first-person recording the player at the screen is this one.
OPERATOR = ('MuseumOperator', '2d4c71922a6d4da49f94c82721b9de87')


def client_command(runtime, java, instance, mod, output, size, first_person=False, as_owner=False):
    width, height = size
    vm = [arg for arg in server.read_args_file(runtime / 'clientRunVmArgs.txt')
          if not arg.startswith('-Dneoforge.enableGameTest')]
    cp = server.read_args_file(runtime / 'clientRunClasspath.txt')[:2]
    cp[1] = os.pathsep.join(str(mod) if Path(entry) == runtime / 'mod' else entry for entry in cp[1].split(os.pathsep))
    prog = server.read_args_file(runtime / 'clientRunProgramArgs.txt')
    prog[prog.index('--gameDir') + 1] = str(instance)
    return ([str(java), '-Xmx6G'] + vm + cp + [f'-Dfml.modFolders=mcyukkuri%%{mod}',
            '-Dmcyukkuri.capture=true', f'-Dmcyukkuri.capture.output={output}',
            *(['-Dmcyukkuri.capture.first=true'] if first_person else []),
            'net.neoforged.devlaunch.Main'] + prog + ['--mixin', 'mcyukkuri.capture.mixins.json',
            *(['--username', OPERATOR[0], '--uuid', OPERATOR[1]] if first_person or as_owner else ['--username', 'CapturePlayer']), '--width', str(width), '--height', str(height),
            '--quickPlaySingleplayer', 'MCyukkuri-Museum'])


def contact_sheet(directory):
    frames = json.loads((directory / 'frames.json').read_text(encoding='utf-8'))
    # Keep a readable overview; all full-resolution frames remain alongside it.
    poses = postprocess(directory, frames)
    chosen = select_frames(frames, poses)
    (directory / 'selected-frames.json').write_text(json.dumps(chosen, indent=2), encoding='utf-8')
    (directory / 'geometry.json').write_text(json.dumps(geometry_report(poses, frames), indent=2), encoding='utf-8')
    sheet = Image.new('RGB', (4 * 320, ((len(chosen) + 3) // 4) * 204), '#20252b')
    draw = ImageDraw.Draw(sheet)
    for i, frame in enumerate(chosen):
        x, y = i % 4 * 320, i // 4 * 204
        with Image.open(directory / frame['file']) as image:
            image.thumbnail((320, 180))
            sheet.paste(image.convert('RGB'), (x, y))
        draw.text((x + 5, y + 183), f"tick {frame['tick']} (asked {frame['requested']}) / {frame['seconds']:.2f}s", fill='white')
    path = directory / 'contact-sheet.jpg'
    sheet.save(path, quality=92)
    return frames, path


@capture_lock()
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, help='Assemble this tree with javac against installed CI dependencies')
    parser.add_argument('--smoke-commands', action='store_true', help='Run each scene\'s timed smoke interactions during capture')
    parser.add_argument('--vantage', action='store_true', help='Use the fixed visitor view checked by the server, without follow/observe cameras')
    parser.add_argument('--no-wait', action='store_true', help="Refuse instead of waiting while the user's museum client runs")
    parser.add_argument('--view', action='append', help='Capture only this declared full view ID; repeatable')
    parser.add_argument('--slots', type=int, help=f'Machine-wide limit of smoke/capture servers (default {slots.SLOTS})')
    parser.add_argument('--sample-window', type=int, nargs=3, metavar=('FIRST', 'LAST', 'STEP'),
                        help='Capture only this tick interval; does not change scene preparation or behaviour')
    parser.add_argument('--screen', action='append', nargs=3, metavar=('SCENE', 'KIND', 'SELECTOR'),
                        help='Capture a real menu or magnifier HUD; repeatable. Kinds: ' + ', '.join(SCREENS))
    parser.add_argument('--gui-scale', type=int, default=2, choices=(2, 3, 4), help='Minecraft GUI scale')
    parser.add_argument('--lang', default='zh_cn', choices=('zh_cn', 'en_us', 'ja_jp'), help='Minecraft language')
    parser.add_argument('--size', type=int, nargs=2, default=(1280, 720), metavar=('WIDTH', 'HEIGHT'),
                        help='Capture window size in physical pixels')
    parser.add_argument('--magnifier-distances', type=float, nargs='+', metavar='BLOCKS',
                        help='For each magnifier view, capture press, hold and release at these horizontal distances')
    parser.add_argument('--follow-at', action='append', nargs=2, metavar=('TICK', 'SELECTOR'),
                        help='Override follow camera target starting at scene TICK; repeatable (incompatible with --vantage/--screen)')
    parser.add_argument('--follow-offset', type=float, nargs=3, metavar=('LEFT', 'UP', 'FRONT'),
                        help='Override entity-local follow camera offset in blocks (left, up, front)')
    parser.add_argument('--hide-names', action='store_true',
                        help='Switch every custom name tag off while recording (a tag drawn over a face hides what the shot is for)')
    parser.add_argument('--follow-extra', metavar='SELECTOR',
                        help='Also film this second individual at the same time: each sampled tick is saved once per camera '
                             '(the second one into <view>/b/); needs --follow-at')
    parser.add_argument('scenes', nargs='*', help='Museum scene IDs for ordinary scene capture')
    args = parser.parse_args()
    if min(args.size) <= 0:
        parser.error('--size requires positive dimensions')
    if args.follow_offset and any(not math.isfinite(v) for v in args.follow_offset):
        parser.error('--follow-offset requires finite numbers')
    if args.follow_at:
        parsed_follow = {}
        for tick_str, selector in args.follow_at:
            try:
                tick_val = int(tick_str)
            except ValueError:
                parser.error(f'--follow-at tick must be an integer, got {tick_str!r}')
            if tick_val < 0 or not selector.strip():
                parser.error('--follow-at requires TICK >= 0 and a non-empty SELECTOR')
            parsed_follow[tick_val] = selector.strip()
        args.follow_schedule = sorted(parsed_follow.items())
    else:
        args.follow_schedule = None
    if args.magnifier_distances:
        if not any(kind == 'magnifier' for _, kind, _ in args.screen or ()):
            parser.error('--magnifier-distances requires a magnifier screen')
        if any(not math.isfinite(distance) or distance <= 0 for distance in args.magnifier_distances):
            parser.error('--magnifier-distances requires finite positive distances')
    if args.screen:
        if args.scenes or args.view or args.vantage or args.sample_window or args.follow_schedule or args.follow_offset:
            parser.error('--screen selects its own scene, view and timing')
        for _, kind, _ in args.screen:
            if kind not in SCREENS:
                parser.error('Unknown screen kind: ' + kind)
    elif not args.scenes:
        parser.error('Specify at least one scene or --screen')
    if args.follow_extra and not args.follow_schedule:
        parser.error('--follow-extra requires --follow-at')
    if args.vantage and (args.follow_schedule or args.follow_offset):
        parser.error('--vantage cannot be combined with --follow-at or --follow-offset')
    if args.sample_window and (args.sample_window[0] < 0 or args.sample_window[1] < args.sample_window[0] or args.sample_window[2] <= 0):
        parser.error('--sample-window requires 0 <= FIRST <= LAST and STEP > 0')
    scene_ids = [scene for scene, _, _ in args.screen] if args.screen else args.scenes
    with slots.slot('capture', ' '.join(scene_ids), args.slots):
        return capture(parser, args)


def prepare_capture_run(builder, output, entries, *, lang='zh_cn', gui_scale=2,
                        hide_names=False, smoke_commands=False, vantage=False, is_screen=False):
    """Build the museum datapack, client options, per-view capture mcfunctions and plan.json under ``output``.

    Each item in ``entries`` is ``(scene, view_id, settings, ticks)`` with camera/timing settings already resolved.
    Returns ``(instance, plan)``.
    """
    instance = output / 'instance'
    pack = smoke.build_pack(builder, instance)
    # Read only the saved metadata seed, never the user's live world or its options.
    seed = server.COMMON / '.local/experimental-map/museum-seed/level.dat'
    builder.level_metadata(seed).save(pack.parent.parent / 'level.dat')
    (instance / 'options.txt').write_text(
        f'lang:{lang}\nguiScale:{gui_scale}\nfov:0.0\nrenderDistance:10\nsimulationDistance:8\nmaxFps:60\nenableVsync:false\n'
        'onboardAccessibility:false\nautoJump:false\npauseOnLostFocus:false\ntutorialStep:none\n'
        'narrator:0\nsoundCategory_master:0.0\nchatVisibility:2\n', encoding='utf-8')
    (instance / 'config').mkdir()
    (instance / 'config/fml.toml').write_text('earlyWindowControl=false\n', encoding='utf-8')
    plan = []
    functions = pack / 'data/mcylab/function'
    (functions / 'capture').mkdir()
    for scene, view_id, raw_settings, ticks in entries:
        settings = {key: value for key, value in raw_settings.items() if value is not None}
        field = builder.BY_ID[scene.field]
        for point in ('look_at', 'position'):
            if point in settings:
                x, y, z = settings[point]
                settings = dict(settings, **{point: (scene.anchor[0] + x, field.base_y + y, scene.anchor[1] + z)})
        view = f'function mcylab:view/{scene.id}'
        names = ''
        # In the first person the client leaves every label out (MuseumCapture): writing to a body's data loads it anew and drops what it is doing.
        if hide_names and not settings.get('first_person'):
            (functions / f'capture/{view_id}_names.mcfunction').write_text(
                'execute as @e[type=!minecraft:player,nbt={CustomNameVisible:1b}] run data modify entity @s CustomNameVisible set value 0b\n'
                f'schedule function mcylab:capture/{view_id}_names 10t replace\n', encoding='utf-8')
            with (functions / f'field/{scene.field}/clear.mcfunction').open('a', encoding='utf-8') as output_file:
                output_file.write(f'\nschedule clear mcylab:capture/{view_id}_names\n')
            names = f'function mcylab:capture/{view_id}_names\n'
        interactions = (f'function mcylab:smoke/{scene.id}/start\n'
                        if smoke_commands and scene.smoke and scene.smoke.get('commands') else '')
        if 'prepare' in settings:
            tick, commands = settings.pop('prepare')
            x, z = scene.anchor
            (functions / f'capture/{view_id}_prepare.mcfunction').write_text(
                ''.join(f'execute in {field.dimension} positioned {x}.0 {field.base_y} {z}.0 run {command}\n' for command in commands),
                encoding='utf-8')
            interactions += f'schedule function mcylab:capture/{view_id}_prepare {tick}t\n'
        camera = ''
        geometry = ''
        if vantage:
            geometry = f'tag @a add mcyv\nfunction mcylab:capture/{view_id}_geometry\n'
            (functions / f'capture/{view_id}_geometry.mcfunction').write_text(
                f'yukkuri scenario geometry record\nschedule function mcylab:capture/{view_id}_geometry 20t replace\n', encoding='utf-8')
            with (functions / f'field/{scene.field}/clear.mcfunction').open('a', encoding='utf-8') as output_file:
                output_file.write(f'\nschedule clear mcylab:capture/{view_id}_geometry\n')
        seed_cmd = f'yukkuri status seed {int(settings["seed"])}\n' if 'seed' in settings else ''
        follow = settings.get('follow')
        if settings.get('tripods'):
            # Fixed tripod stages override camera pose inside MuseumCapture and teleport only CapturePlayer once per cut.
            camera = 'execute as @a[name=CapturePlayer] run yukkuri observe off\ngamemode spectator @a[name=CapturePlayer]\n'
        elif follow:
            settings = dict(settings, offset=settings.get('offset', (-1.4, .65, .8)))
            cam = settings.get('camera', (4, 2, 4))   # where the camera hangs relative to the followed individual (blocks)
            ax, az = scene.anchor
            anchor_pos = f'in {field.dimension} positioned {ax}.0 {field.base_y} {az}.0 '
            clear = functions / f'field/{scene.field}/clear.mcfunction'
            schedule = settings.get('follow_schedule')
            if schedule and len(schedule) > 1:
                camera_lines = ['execute as @a run yukkuri observe off',
                                f'function mcylab:capture/{view_id}_camera_0']
                clear_lines = []
                for idx, sched_item in enumerate(schedule):
                    sched_tick, target_sel = sched_item[0], sched_item[1]
                    (functions / f'capture/{view_id}_camera_{idx}.mcfunction').write_text(
                        'gamemode spectator @a\n'
                        f'execute {anchor_pos}at {target_sel} run tp @a ~{cam[0]} ~{cam[1]} ~{cam[2]} facing entity {target_sel} eyes\n'
                        f'schedule function mcylab:capture/{view_id}_camera_{idx} 1t replace\n', encoding='utf-8')
                    clear_lines.append(f'schedule clear mcylab:capture/{view_id}_camera_{idx}')
                    if idx > 0:
                        (functions / f'capture/{view_id}_camera_{idx}_switch.mcfunction').write_text(
                            f'schedule clear mcylab:capture/{view_id}_camera_{idx - 1}\n'
                            f'function mcylab:capture/{view_id}_camera_{idx}\n', encoding='utf-8')
                        camera_lines.append(f'schedule function mcylab:capture/{view_id}_camera_{idx}_switch {sched_tick}t replace')
                        clear_lines.append(f'schedule clear mcylab:capture/{view_id}_camera_{idx}_switch')
                camera = '\n'.join(camera_lines) + '\n'
                with clear.open('a', encoding='utf-8') as output_file:
                    output_file.write('\n' + '\n'.join(clear_lines) + '\n')
            else:
                camera = f'execute as @a run yukkuri observe off\nfunction mcylab:capture/{view_id}_camera\n'
                (functions / f'capture/{view_id}_camera.mcfunction').write_text(
                    'gamemode spectator @a\n'
                    + ''.join(f'execute {anchor_pos}at {one} run tp @a ~{cam[0]} ~{cam[1]} ~{cam[2]} facing entity {one} eyes\n'
                              for one in [*settings.get('follow_first', ()), follow])   # the followed selector wins over the 'follow_first' ones
                    + f'schedule function mcylab:capture/{view_id}_camera 1t replace\n', encoding='utf-8')
                with clear.open('a', encoding='utf-8') as output_file:
                    output_file.write(f'\nschedule clear mcylab:capture/{view_id}_camera\n')
        (functions / f'capture/{view_id}.mcfunction').write_text(
            f'yukkuri status trace dense\n{seed_cmd}execute as @a at @s run function mcylab:start/{scene.id}\n{camera}' + names + interactions
            + ('execute as @a run yukkuri observe off\n' if is_screen or vantage or settings.get('first_person') or scene.capture.get('observe') is False else '')
            + geometry, encoding='utf-8')
        plan.append(dict(id=view_id, field=scene.field, dimension=field.dimension, ticks=ticks, settings=settings,
                         milestones=scene.smoke.get('milestones', []) if scene.smoke else [],
                         chunks=sorted(field.chunks()), view=view,
                         reads=[f'execute in {field.dimension} positioned {scene.anchor[0]}.0 {field.base_y} {scene.anchor[1]}.0 run {command}'
                                for _, command in scene.reads]))
    (output / 'plan.json').write_text(json.dumps(plan), encoding='utf-8')
    return instance, plan


def capture(parser, args):
    server.wait_closed(not args.no_wait)
    runtime, java = server.installed_runtime()
    source = server.ROOT if args.worktree is None else args.worktree.resolve(strict=True)
    if args.worktree is None:
        smoke.require_runtime_commit(runtime)
    sys.path[0] = str(source / 'scripts')
    builder = importlib.import_module('build_museum_full')
    scenes = {scene.id: scene for scene in builder.museum_scenarios.S}
    scene_ids = [scene for scene, _, _ in args.screen] if args.screen else args.scenes
    unknown = set(scene_ids) - scenes.keys()
    if unknown:
        parser.error('Unknown scenes: ' + ', '.join(sorted(unknown)))
    selected = [scenes[sid] for sid in dict.fromkeys(scene_ids)]
    views = [(scene, f'{scene.id}_{name}' if name else scene.id, view)
             for scene in selected
             for name, view in ({'': {}} if args.vantage or (args.follow_schedule and not args.view)
                                else scene.capture.get('views', {'': dict(follow=scene.capture.get('follow'))})).items()]
    if args.screen:
        screens = [(scene, kind, selector, distance)
                   for scene, kind, selector in args.screen
                   for distance in ((args.magnifier_distances or (None,)) if kind == 'magnifier' else (None,))]
        views = [(scenes[scene], f'{scene}_{kind}_{i}', dict(screen=kind, target=selector, magnifier_distance=distance))
                 for i, (scene, kind, selector, distance) in enumerate(screens)]
    if args.view:
        unknown_views=set(args.view)-{view_id for _,view_id,_ in views}
        if unknown_views:
            parser.error('Unknown views: '+', '.join(sorted(unknown_views)))
        views=[entry for entry in views if entry[1] in args.view]
    output = server.COMMON / '.local/captures' / (time.strftime('%Y%m%d-%H%M%S') + '-' + secrets.token_hex(3))
    entries = []
    for scene, view_id, raw_settings in views:
        settings = {key: value for key, value in raw_settings.items() if value is not None}
        if args.follow_schedule:
            settings.pop('look_at', None)
            settings.pop('position', None)
            settings['follow'] = args.follow_schedule[0][1]
            settings['follow_schedule'] = [[tick, selector] for tick, selector in args.follow_schedule]
            if args.follow_extra:
                settings['follow_extra'] = args.follow_extra
        if args.follow_offset is not None:
            if not settings.get('follow'):
                parser.error(f'--follow-offset requires a follow camera on view {view_id}')
            settings['offset'] = list(args.follow_offset)
        if args.sample_window is not None:
            settings['sample_window'] = True
        ticks = capture_ticks(scene.capture) if args.sample_window is None else list(range(
            args.sample_window[0], args.sample_window[1] + 1, args.sample_window[2]))
        if args.screen:
            ticks = [64, 86] if settings['screen'] == 'care' else [76]
            if settings['screen'] == 'window_inspect':
                ticks = [76, 102, 128]
            if 'magnifier_distance' in settings:
                # Press at tick 70, release at 92. Sample both ends of the zoom transition.
                ticks = [64, 71, 74, 78, 85, 91, 95, 99, 105]
        entries.append((scene, view_id, settings, ticks))
    instance, plan = prepare_capture_run(
        builder, output, entries, lang=args.lang, gui_scale=args.gui_scale,
        hide_names=args.hide_names, smoke_commands=args.smoke_commands,
        vantage=args.vantage, is_screen=bool(args.screen),
    )
    mod = runtime / 'mod' if args.worktree is None else smoke.assemble_mod(source, runtime, java, instance)
    revision = subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip()
    (output / 'run.json').write_text(json.dumps(dict(source=str(source), commit=revision, runtime=str(runtime),
        dirty=bool(subprocess.check_output(['git', '-C', str(source), 'status', '--porcelain'])),
        scenes=scene_ids, screens=args.screen, gui_scale=args.gui_scale, lang=args.lang, size=args.size, smoke_commands=args.smoke_commands,
        magnifier_distances=args.magnifier_distances, vantage=args.vantage, self_check=True), indent=2), encoding='utf-8')
    command = client_command(runtime, java, instance, mod, output, args.size,
                             as_owner=any(kind.startswith('window_') for _, kind, _ in args.screen or ()))
    if os.name != 'nt' and os.environ.get('MCY_CLIENT_WRAPPER'):
        command = shlex.split(os.environ['MCY_CLIENT_WRAPPER']) + command
    server.wait_closed(not args.no_wait)
    spawn = {}
    if os.name == 'nt':
        startup = subprocess.STARTUPINFO()
        startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
        startup.wShowWindow = 0
        spawn = dict(startupinfo=startup, creationflags=subprocess.CREATE_NO_WINDOW)
    print(f'Capture output: {output}', flush=True)
    with (output / 'stdout.log').open('wb') as log:
        proc = subprocess.Popen(command, cwd=instance, stdin=subprocess.DEVNULL, stdout=log,
                                stderr=subprocess.STDOUT, **spawn)
        try:
            # No tick sprint during visual capture: a stalled client fails it, a slow one does not.
            watchdog = Watchdog(output, 600 + sum(entry['ticks'][-1] * CAP_TICK_S for entry in plan))
            while proc.poll() is None:
                if list((instance / 'crash-reports').glob('*.txt')):
                    raise RuntimeError(f'Client crash report: {instance / "crash-reports"}')
                watchdog.check()
                time.sleep(1)
        finally:
            if proc.poll() is None:
                proc.kill()
                proc.wait()
    if proc.returncode or not (output / 'complete.json').is_file():
        # VirtualGL + NVIDIA EGL on headless Linux can SIGSEGV/SIGABRT in libEGL_nvidia during JVM shutdown
        # after Minecraft has saved all dimensions and written complete.json; never accept a real crash or missing output.
        crashes = list((instance / 'crash-reports').glob('*.txt'))
        all_views_ready = all((output / view_id / 'frames.json').is_file() for _, view_id, _ in views)
        if os.name != 'nt' and proc.returncode in (-6, -11) and (output / 'complete.json').is_file() and not crashes and all_views_ready:
            print(f'Note: client exited with signal {proc.returncode} during shutdown after completing all views; continuing readout.', flush=True)
        else:
            raise RuntimeError(f'Capture failed (exit {proc.returncode}); see {output / "stdout.log"}')
    for scene, view_id, follow in views:
        frames, sheet = contact_sheet(output / view_id)
        if any(frame['visible'] or frame['focused'] for frame in frames):
            raise RuntimeError(f'{view_id}: capture window was visible or focused')
        print(f'{view_id}: {len(frames)} frames, {frames[-1]["seconds"]:.2f}s; hidden/unfocused; {sheet}', flush=True)
    return 0


if __name__ == '__main__':
    server.below_normal_priority()
    started = time.monotonic()
    try:
        raise SystemExit(main())
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
    finally:
        print(f'Wall time: {time.monotonic() - started:.1f}s', flush=True)
