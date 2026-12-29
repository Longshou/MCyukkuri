#!/usr/bin/env python
"""Run museum scene smoke expectations and fate checks on a headless server.

Usage:
    <py> scripts/smoke_museum.py [--worktree PATH] [--as-played] [--repeat N] [--compare] [--layout] [--seed N] [--jfr] [--strict] [--no-wait] [--slots N] [SCENE...]

Self-check only, never playtest acceptance. Reuses the installed CI runtime (no Gradle); `--worktree` compiles Java
into an isolated mod with hardlinked resources and a 2-hour class cache (`.local/smoke/mod-cache/`). Queues behind
the user's museum client and machine-wide slot limit (`.local/smoke/slots/`, default 4 or `MCY_SMOKE_SLOTS`), pruning
unreferenced >24h runs when F: free space drops below 50 GB. Uses `build_museum_full.FLAT_LAYERS`, `tick sprint`,
and `scripts/smoke-log4j2.xml`. Compares each scene's `expect`/`forbid`/`verify`/ticks against `origin/main` (prints
WARNING on drift), checks fate (`smoke_fate.py`) plus `GATING_CHECKS` (`ORPHAN`, `SPAWN`) as the FLOOR tier and the scene's
own expectations as the PATH tier (`smoke_tiers.py`), reruns a scene that failed PATH only with a new seed until two passes
(FLAKY) or two failures (at most 3 runs; not with `--repeat`), labels what still fails `MAIN-FLAKY(p/n)` (the flake ledger
shows main failing the same way), `KNOWN(<id>)` or `NEW` from `scripts/smoke_known.json` (only NEW fails the exit code
unless `--strict`), appends every run to `.local/smoke/flake-ledger.jsonl` (`smoke_flakes.py`), and writes `--repeat` /
`--baseline` / `--compare` summaries under main `.local/smoke/{results,baseline}/`. `--as-played` runs a scene the way a
visitor gets it from the menu: one creative player stands at the scene's view point the whole time and the scene's own
``smoke['commands']`` stay out; it prints when and where in its look every expected beat came, never reruns and stays out of the flake ledger. `--layout` checks spawn support,
collision and field bounds on the generated world (`*.layout.json`).
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
import hashlib
import importlib
import inspect
import copy
import json
import math
import os
if os.name == 'nt':
    import msvcrt
else:
    import fcntl
import re
import secrets
import shutil
import subprocess
import sys
import tarfile
import time
from pathlib import Path
from zipfile import ZipFile

sys.dont_write_bytecode = True
import busy
import headless_server as server
import life_census
import life_record
import scene_script
import smoke_fate as fate
import smoke_slots as slots
import smoke_checks
import smoke_expect
import smoke_flakes
import smoke_known
import smoke_tiers as tiers

RESULTS = server.COMMON / '.local/smoke/results'
BASELINE = server.COMMON / '.local/smoke/baseline'


def read_properties(path):
    def unescape(value):
        def replacement(match):
            escape = match[1]
            if escape.startswith('u'):
                if len(escape) != 5:
                    raise ValueError(f'Incomplete Unicode escape in {path}: {escape}')
                return chr(int(escape[1:], 16))
            return {'t': '\t', 'n': '\n', 'r': '\r', 'f': '\f'}.get(escape, escape)
        return re.sub(r'\\(u.{0,4}|.)', replacement, value)

    properties = {}
    lines = iter(re.split(r'\r\n?|\n', path.read_text(encoding='utf-8')))
    for line in lines:
        line = line.lstrip(' \t\f')
        if not line or line.startswith(('#', '!')):
            continue
        # Comments do not continue; an odd trailing backslash joins the next physical line.
        while (len(line) - len(line.rstrip('\\'))) % 2:
            line = line[:-1] + next(lines, '').lstrip(' \t\f')
        key, value = re.fullmatch(r'((?:\\.|[^=:\s\\])*)[ \t\f]*(?:[=:][ \t\f]*)?(.*)', line).groups()
        properties[unescape(key)] = unescape(value.strip())
    return properties


MOD_CACHE = server.COMMON / '.local/smoke/mod-cache'
MOD_CACHE_IDLE = 2 * 3600


def link_or_copy(src, dst):
    """Hardlink instead of copying (same drive), copy when linking fails (other drive, link limit). The destination is
    replaced, never written through; nothing writes into a mod tree afterwards (javac only adds files, the server only reads)."""
    try:
        if os.path.lexists(dst):
            os.unlink(dst)
        os.link(src, dst)
    except OSError:
        shutil.copy2(src, dst)


def link_tree(src, dst, ignore=None):
    """Link (or copy) src into dst (existing files replaced). A file link costs about 5 ms here and is bound by the file
    system, not the CPU, so the ~15k resource files go through a small thread pool (about 2.5 times faster than in sequence)."""
    pairs = []

    def walk(source, target):
        target.mkdir(parents=True, exist_ok=True)
        entries = list(os.scandir(source))
        skipped = ignore(str(source), [entry.name for entry in entries]) if ignore else ()
        for entry in entries:
            if entry.name in skipped:
                continue
            if entry.is_dir():
                walk(Path(entry.path), target / entry.name)
            else:
                pairs.append((entry.path, target / entry.name))

    walk(Path(src), Path(dst))
    with ThreadPoolExecutor(max_workers=8) as pool:
        list(pool.map(lambda pair: link_or_copy(*pair), pairs))


def classes_key(worktree, java, classpath):
    """What the compiled classes depend on: the java files themselves (not HEAD, so uncommitted edits count),
    gradle.properties, the merged Minecraft/NeoForge jar (size and time) and the compiler and library paths."""
    digest = hashlib.sha256()
    for path in classpath:
        digest.update(f'{path}\n'.encode('utf-8'))
    merged = classpath[0].stat()
    digest.update(f'{java} {merged.st_size} {merged.st_mtime_ns}\n'.encode('utf-8'))
    digest.update((worktree / 'gradle.properties').read_bytes())
    sources = worktree / 'src/main/java'
    for path in sorted(sources.rglob('*.java')):
        digest.update(b'\0' + path.relative_to(sources).as_posix().encode('utf-8') + b'\0' + path.read_bytes())
    return digest.hexdigest()[:24]


def prune_mod_cache():
    """Remove compiled trees nobody has used for two hours; every hit touches its tree before linking, so a tree another
    session may be using stays. Half-built trees of crashed runs age out the same way."""
    cutoff = time.time() - MOD_CACHE_IDLE
    for path in MOD_CACHE.iterdir():
        try:
            stale = path.is_dir() and path.stat().st_mtime < cutoff
        except FileNotFoundError:  # another session pruned it first
            continue
        if stale:
            shutil.rmtree(path, ignore_errors=True)


def compile_classes(cached, worktree, java, classpath, instance):
    """javac into a uniquely named tree, then rename it onto the key; if another session cached the same key first, that
    tree is kept and this one dropped. The unique suffix keeps a crashed run's tree from colliding with a reused PID."""
    classpath = list(classpath)
    # The launcher discovers bundled libraries such as MixinExtras at runtime. javac needs them as separate jars.
    with ZipFile(classpath[0]) as archive:
        for member in archive.namelist():
            if member.startswith('META-INF/jarjar/') and member.endswith('.jar'):
                library = instance / 'compile-libs' / Path(member).name
                library.parent.mkdir(parents=True, exist_ok=True)
                library.write_bytes(archive.read(member))
                classpath.append(library)
    args = instance / 'javac.args'
    cp = os.pathsep.join(path.as_posix() for path in classpath)
    args.write_text(f'-cp "{cp}"\n' + '\n'.join(f'"{path.as_posix()}"' for path in
                    sorted((worktree / 'src/main/java').rglob('*.java'))), encoding='utf-8')
    print(f'Compiling worktree {worktree} -> {cached.name}', flush=True)
    building = cached.with_name(f'{cached.name}.tmp-{os.getpid()}-{secrets.token_hex(4)}')
    building.mkdir()
    try:
        subprocess.run([server.jdk_tool(java, 'javac'), '-proc:none', '-nowarn', '-encoding', 'UTF-8',
                        '-Xmaxerrs', '300', '-d', str(building), '@' + str(args)], cwd=instance, check=True)
        try:
            building.rename(cached)
        except OSError:  # another session cached the same key first
            shutil.rmtree(building, ignore_errors=True)
    except BaseException:
        shutil.rmtree(building, ignore_errors=True)
        raise


def assemble_mod(worktree, runtime, java, instance):
    properties = read_properties(worktree / 'gradle.properties')
    merged = server.COMMON / f'build/moddev/artifacts/neoforge-{properties["neo_version"]}-merged.jar'
    if not merged.is_file():
        raise FileNotFoundError(f'Missing javac dependency: {merged}; this tool never runs Gradle.')
    # Match javac_check.sh's merged Minecraft/NeoForge classes, using the installed runtime's dependencies.
    classpath = [merged] + [Path(entry) for entry in server.read_args_file(runtime / 'clientRunClasspath.txt')[1].split(os.pathsep)
                            if Path(entry) != runtime / 'mod']
    mod = instance / 'mod'
    ignore = shutil.ignore_patterns('.cache', '*.bbmodel')
    link_tree(worktree / 'src/main/resources', mod, ignore)
    generated = worktree / 'src/generated/resources'
    if generated.is_dir():
        link_tree(generated, mod, ignore)
    metadata = mod / 'META-INF/neoforge.mods.toml'
    metadata.parent.mkdir(parents=True, exist_ok=True)
    metadata.unlink(missing_ok=True)
    template = (worktree / 'src/main/templates/META-INF/neoforge.mods.toml').read_text(encoding='utf-8')
    metadata.write_text(re.sub(r'\$\{(\w+)\}', lambda match: properties[match[1]], template), encoding='utf-8')
    MOD_CACHE.mkdir(parents=True, exist_ok=True)
    cached = MOD_CACHE / classes_key(worktree, java, classpath)
    for attempt in (0, 1):
        if cached.is_dir():
            print(f'Reusing compiled classes {cached.name} for worktree {worktree}', flush=True)
        else:
            compile_classes(cached, worktree, java, classpath, instance)
        try:
            os.utime(cached)
            link_tree(cached, mod)
            break
        except FileNotFoundError:
            # Another session's prune removed the tree between the check and the link: retry as a cache miss.
            if attempt:
                raise
            print(f'Compiled classes {cached.name} vanished while linking; rebuilding', flush=True)
    prune_mod_cache()
    return mod


def build_pack(builder, pack_root, layout=False):
    # Use the selected tree's generator API: older trees restrict CLI outputs to their own checkout.
    builder.validate()
    world = pack_root / 'saves' / builder.WORLD
    world.mkdir(parents=True, exist_ok=False)
    checks = builder.build_pack(world)[0]
    pack = world / 'datapacks' / builder.NS
    if not layout:
        observation = pack / 'data' / builder.NS / 'function/observe'
        observation.mkdir()
        dims = sorted({builder.BY_ID[s.field].dimension for s in builder.museum_scenarios.S})
        for dim in dims:
            suffix = '' if dim == 'minecraft:overworld' else '_' + dim.replace(':', '_')
            prefix = '' if dim == 'minecraft:overworld' else f'execute in {dim} run '
            (observation / f'first{suffix}.mcfunction').write_text(f'{prefix}yukkuri scenario geometry record\n', encoding='utf-8')
            (observation / f'loop{suffix}.mcfunction').write_text(
                f'{prefix}yukkuri scenario geometry record\nschedule function mcylab:observe/loop{suffix} 20t replace\n', encoding='utf-8')
        by_id = {s.id: s for s in builder.museum_scenarios.S}
        for path in (pack / 'data' / builder.NS / 'function/scn').glob('*.mcfunction'):
            if path.stem not in by_id:
                continue
            dim = builder.BY_ID[by_id[path.stem].field].dimension
            suffix = '' if dim == 'minecraft:overworld' else '_' + dim.replace(':', '_')
            with path.open('a', encoding='utf-8') as output:
                output.write(f'\nschedule function mcylab:observe/first{suffix} 1t replace\n'
                             f'schedule function mcylab:observe/loop{suffix} 20t replace\n')
    if layout:
        (pack / 'data' / builder.NS / 'function/layout_ready.mcfunction').write_text('say MCYLAYOUT_READY\n', encoding='utf-8')
        # Observe creation results at the point they occur, before death/consumption can remove an actor.
        for path in (pack / 'data' / builder.NS / 'function/scn').glob('*.mcfunction'):
            lines = []
            for number, line in enumerate(path.read_text(encoding='utf-8').splitlines(), 1):
                if re.search(r'(?:^|run )(?:summon |place template |yukkuri settlement spawn |yukkuri scenario (?:spawn|summon|afloat) |yukkuri human build |yukkuri human walker )', line):
                    # A guarded retry writes its own success score and returns it; replacing that line would leave the
                    # score unset and the retry would summon again every attempt, so only observe the score it writes.
                    if line.startswith('execute store success score '):
                        score = ' '.join(line.split()[4:6])
                        lines += [line,
                                  f'execute if score {score} matches 0 run say MCYLAYOUT_MISSING {path.stem}:{number}',
                                  f'execute if score {score} matches 1.. run yukkuri scenario geometry record']
                        continue
                    command = line.removeprefix('return run ')
                    lines += [f'execute store result score #layout_created museum run {command}',
                              f'execute if score #layout_created museum matches 0 run say MCYLAYOUT_MISSING {path.stem}:{number}',
                              'execute if score #layout_created museum matches 1.. run yukkuri scenario geometry record']
                    if line.startswith('return run '):
                        lines.append('return run scoreboard players get #layout_created museum')
                else:
                    lines.append(line)
            path.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    for scene in builder.museum_scenarios.S:
        commands = scene.smoke.get('commands', ()) if scene.smoke is not None else ()
        if not commands:
            continue
        directory = pack / 'data' / builder.NS / 'function' / 'smoke' / scene.id
        directory.mkdir(parents=True)
        x, z = scene.anchor
        for i, (tick, command) in enumerate(commands):
            field = builder.BY_ID[scene.field]
            (directory / f'{i}.mcfunction').write_text(
                f'execute in {field.dimension} positioned {x}.0 {field.base_y} {z}.0 run {command}\n', encoding='utf-8')
        (directory / 'start.mcfunction').write_text(''.join(
            f'schedule function {builder.NS}:smoke/{scene.id}/{i} {tick + hold_ticks(builder)}t\n'
            for i, (tick, _) in enumerate(commands)), encoding='utf-8')
    print(json.dumps({'output': str(pack_root), 'fields': len(builder.FIELDS),
                      'scenarios': len(builder.museum_scenarios.S), **checks}, ensure_ascii=False), flush=True)
    return pack


def hold_ticks(builder):
    """The start hold of the scene functions this builder generates; a baseline tree from before the hold has none."""
    return getattr(builder, 'HOLD_TICKS', 0)


def pause(st, fast):
    """The wait between two polls of a tick-paced setup: 20 game ticks, sprinted when ``fast`` (the same ticks, no idle time)."""
    if fast:
        server.sprint(st, 20)
    else:
        time.sleep(0.2)


def wait_command(st, command, marker, timeout=120, fast=False):
    offset = server.log_offset(st)
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        server.run_cmd(st, command)
        if marker in server.log_text(st, offset):
            return
        pause(st, fast)
    raise TimeoutError(f'Timed out waiting for {marker}; see {st["rundir"]}/logs/latest.log')


def clear_all(st, fields):
    offset = server.log_offset(st)
    server.run_cmd(st, 'function mcylab:util/clear_all', timeout=180)
    server.sprint(st, 60)  # the reset runs 3 s (60 ticks) after it loads the fields; later retries are 20 ticks each
    # The generated reset removes every field's forced chunks only after all field clears return.
    # Its tellraw @a completion is invisible without players; observe the last removal instead.
    last_field = fields[-1]
    x, z = sorted(last_field.source_chunks() if last_field.source_dimension else last_field.chunks())[-1]
    dim = last_field.source_dimension or last_field.dimension
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        server.run_cmd(st, f'execute in {dim} store success score #smoke_reset museum run forceload query {x} {z}', timeout=120)
        server.run_cmd(st, 'execute if score #smoke_reset museum matches 0 run say MCYSMOKE_RESET_COMPLETE')
        if 'MCYSMOKE_RESET_COMPLETE' in server.log_text(st, offset):
            return
        server.sprint(st, 20)
    raise TimeoutError('Museum clear_all did not finish; see ' + st['rundir'] + '/logs/latest.log')


def load_field(st, field, feet=None, fast=False):
    y = field.base_y if feet is None else feet
    pairs = [(field.dimension, sorted(field.chunks()))]
    if field.source_dimension:
        pairs.append((field.source_dimension, sorted(field.source_chunks())))
    for dim, chunks in pairs:
        for x, z in chunks:
            server.run_cmd(st, f'execute in {dim} run forceload add {x} {z}')
    # Vanilla RCON reads at most 1460 bytes per packet and drops the connection on a longer command,
    # so the readiness questions go out in bounded batches, one marker each.
    batch = 40
    for dim, chunks in pairs:
        tag = dim.replace(':', '_')
        for start in range(0, len(chunks), batch):
            group = chunks[start:start + batch]
            marker = f'MCYSMOKE_FIELD_READY_{tag}_{start // batch}'
            loaded = ' '.join(f'if loaded {x} {y} {z}' for x, z in group)
            wait_command(st, f'execute in {dim} {loaded} run say {marker}', marker, fast=fast)


def failure(smoke, window, trace=(), readout=''):
    """The scene's own check: one (stable reason, printed text) per failed check -- every forbidden pattern that hit and
    every expected pattern that is missing, so one fix round sees the whole list."""
    found = []
    lines = window.splitlines()
    for pattern in smoke['forbid']:
        hits = [line for line in lines if re.search(pattern, line)]
        if hits:
            count = f' ({len(hits)} lines)' if len(hits) > 1 else ''
            found.append((f'forbidden /{pattern}/', f'forbidden line{count}: ' + hits[0]))
    for pattern in smoke['expect']:
        problem = smoke_expect.missing(pattern, window)
        if problem is not None:
            found.append(problem)
    if 'verify' in smoke:
        problem = smoke['verify'](window, trace) if smoke.get('verify_trace') else smoke['verify'](window)
        if problem is not None:
            found.append((fate.signature(problem)[:200], problem))
    if 'verify_readout' in smoke:
        problem = smoke['verify_readout'](readout)
        if problem is not None:
            found.append((fate.signature(problem)[:200], problem))
    return found


def run_seed(session_seed, run_index):
    """The seed of one run: the session seed itself for a session's first run, so a single run reproduces with
    ``--seed <that run's seed>``, and a hash of both for every later run (fixed-UUID scene actors would otherwise replay
    one random stream across repeats and overstate the pass count)."""
    if run_index == 1:
        return session_seed
    digest = hashlib.sha256(f'{session_seed}:{run_index}'.encode('utf-8')).digest()
    return int.from_bytes(digest[:8], 'big') & ((1 << 63) - 1)


# Checks that decide the run. Calibration on main 0c830e89b (31 scenes x 20) left no false positive for these two, so a fail
# verdict here is a scene problem. FATE stays with fate.fates above (the same death must not be counted twice), LAG measures
# the machine load of this instrumented run and VANTAGE the scene's fixed framing: both stay report-only.
GATING_CHECKS = frozenset({'ORPHAN', 'SPAWN'})


def gated_problems(reports, checks=GATING_CHECKS):
    """One (check, printed text, tier) per gating-check finding that failed, with the report's own actor and tick; the
    reason key is the check name. Ordered END expectations are PATH; gated fate, conservation and progress remain FLOOR."""
    return [(finding['check'],
             f'{finding["check"]} {finding["detail"]} (actor={finding["actor"]} t={finding["t"]})',
             tiers.classify_reason(finding['check']))
            for report in reports for finding in report['findings']
            if finding['check'] in checks and finding['verdict'] == 'fail']


LOST_LINE = re.compile(r'\[arbiter\] [^\n]* speech lost event=(\S+) class=(?:ADDRESSED|BEAT) by=\S+ reason=(\S+)(?: \(suppressed=(\d+)\))?')


def lost_lines(window):
    """How often each line a performance or a person was waiting for ended unsaid, by event and reason (report-only)."""
    lost = {}
    for event, reason, suppressed in LOST_LINE.findall(window):
        key = f'{event}/{reason}'
        lost[key] = lost.get(key, 0) + 1 + int(suppressed or 0)
    return lost


# The visitor is the mock player of the hand scenes, whom the scenes' own selectors know by this name.
VISITOR = 'MuseumOperator'
VISITOR_UUID = '2d4c7192-2a6d-4da4-9f94-c82721b9de87'


def enter_visitor(st, scene, builder):
    """Put the visitor where the menu puts whoever picks the scene: at its view point, looking along it, in creative mode.
    Returns that view: x, y, z, yaw, pitch."""
    server.run_cmd(st, 'yukkuri scenario tool_operator leave')
    server.run_cmd(st, f'execute as @e[tag=mcyv,limit=1] run function {builder.NS}:view/{scene.id}')
    server.run_cmd(st, 'execute at @e[tag=mcyv,limit=1] run yukkuri scenario tool_operator enter')
    server.run_cmd(st, 'execute at @e[tag=mcyv,limit=1] positioned ~ ~1.62 ~ run summon minecraft:marker ^ ^ ^8 {Tags:["mcyv_aim"]}')
    server.run_cmd(st, 'yukkuri scenario tool_operator look @e[tag=mcyv_aim,limit=1]')
    server.run_cmd(st, 'kill @e[tag=mcyv_aim]')
    server.run_cmd(st, f'gamemode creative @a[name={VISITOR},distance=0..]')
    return [float(number) for path in ('Pos', 'Rotation') for number in
            re.findall(r'(-?\d[\d.E-]*)[df]\b', server.run_cmd(st, f'data get entity @e[tag=mcyv,limit=1] {path}'))]


def beats(smoke, window, released, view):
    """One (seconds after the release or None, where, expectation) per expected pattern of an as-played run: when it first came, and
    how far from the visitor and how far from the middle of its look (a 16:9 screen shows 51 degrees to each side; walls between are not read)."""
    found = []
    for expectation in smoke['expect']:
        hit = smoke_expect.match(expectation, window)
        at, where = None, ''
        if hit is not None:
            line_end = window.find('\n', hit.end())
            ticks = re.findall(r'(?<=[ \]])t=(\d+)\b', window[max(0, hit.start() - 4000):line_end])
            at = round((int(ticks[-1]) - released) / 20, 1) if ticks else -1
            if place := re.search(r' pos=(-?\d+), -?\d+, (-?\d+) ', window[window.rfind('\n', 0, hit.end()) + 1:line_end]):
                dx, dz = int(place[1]) + .5 - view[0], int(place[2]) + .5 - view[2]
                aside = abs((math.degrees(math.atan2(-dx, dz)) - view[3] + 180) % 360 - 180)
                where = f'{math.hypot(dx, dz):.0f} blocks {aside:.0f} deg' + (' OUT OF VIEW' if aside > 51 else '')
        found.append((at, where, str(expectation)))
    return found


def sprint_chunked(st, ticks, chunk=4000):
    """``server.sprint`` in pieces of at most ``chunk`` ticks: it waits for the end of each sprint for ten minutes at most, and a
    busy day of ``life_pond`` can exceed ten minutes on a single 12000-tick chunk."""
    while ticks > 0:
        server.sprint(st, min(chunk, ticks))
        ticks -= chunk


def run_scene(st, scene, builder, run_index, seed, pool, jfr=False, as_played=False, script=False, dry=False):
    """Run one scene on the server and return a future of its result: the checks of the finished window read only the copied
    log, so they run on ``pool`` (one worker, so output stays in scene order) while the next scene's setup uses the server."""
    for dim in {builder.BY_ID[s.field].dimension for s in builder.museum_scenarios.S}:
        suffix = '' if dim == 'minecraft:overworld' else '_' + dim.replace(':', '_')
        server.run_cmd(st, f'schedule clear mcylab:observe/loop{suffix}')
        server.run_cmd(st, f'schedule clear mcylab:observe/first{suffix}')
    clear_all(st, builder.FIELDS)
    field = builder.BY_ID[scene.field]
    load_field(st, field, field.base_y, fast=True)
    long_run = scene.smoke.get('days') is not None
    # A long run writes the light trace (a position every 40 ticks): five days of the dense one are several GB of log.
    server.run_cmd(st, f'yukkuri status trace {"light" if long_run else "dense"}')
    server.run_cmd(st, 'kill @e[tag=mcyv]')
    server.run_cmd(st, 'summon minecraft:marker 0 100 0 {Tags:["mcyv"]}')
    if jfr:
        server.jfr_start(st, f'{scene.id}-{run_index}')
    offset = server.log_offset(st)
    # The run's seed before the scene's own actors exist, inside this run's window so its log names its seed.
    server.run_cmd(st, f'yukkuri status seed {seed}')
    if as_played:
        view = enter_visitor(st, scene, builder)
        server.run_cmd(st, f'execute as @a[name={VISITOR},distance=0..,limit=1] run function mcylab:start/{scene.id}')
        released = int(re.search(r'\d+', server.run_cmd(st, 'time query gametime'))[0]) + hold_ticks(builder)
    else:
        # Execute as the virtual observer so the scene's own view sets its exact position/yaw/pitch in the same tick.
        server.run_cmd(st, f'execute as @e[tag=mcyv,limit=1] run function mcylab:start/{scene.id}')
        if 'commands' in scene.smoke:
            server.run_cmd(st, f'function mcylab:smoke/{scene.id}/start')
    weather_stops = {}
    if scene.life_area:
        # Smoke governs life-area weather strictly by --seed (or keeps it clear with --dry), replacing the datapack WILD_SEED loop.
        server.run_cmd(st, f'schedule clear {builder.NS}:weather/{scene.id}_0')
        if dry:
            server.run_cmd(st, 'weather clear 1000000')
            print(f'WEATHER {scene.id}: dry', flush=True)
        else:
            schedule = builder.museum_scenarios.weather_schedule(seed, scene.smoke['ticks'], scene.id)
            print(f'WEATHER {scene.id}: seed={seed} events={schedule}', flush=True)
            for wt, wcmd in schedule:
                weather_stops.setdefault(wt + hold_ticks(builder), []).append(wcmd)
    x, z = scene.anchor
    elapsed = 0
    reload_problems = []
    if 'reload' in scene.smoke and not as_played:
        elapsed, selector = scene.smoke['reload']
        elapsed += hold_ticks(builder)  # smoke times count from the scene start, which holds its mobs first
        server.sprint(st, elapsed)
        command = f'execute in {field.dimension} positioned {x}.0 {field.base_y} {z}.0 run data get entity {selector}'
        paths = scene.smoke.get('reload_paths', ('Riders', 'Passengers[0].UUID', 'Passengers[1].UUID'))
        before = [server.run_cmd(st, f'{command} {path}') for path in paths]
        server.run_cmd(st, 'save-all flush')
        for cx, cz in sorted(field.chunks()):
            server.run_cmd(st, f'execute in {field.dimension} run forceload remove {cx} {cz}')
        server.sprint(st, 400)
        unloaded = 'No entity was found' in server.run_cmd(st, f'{command} UUID')
        load_field(st, field, field.base_y)
        server.sprint(st, 1)
        after = [server.run_cmd(st, f'{command} {path}') for path in paths]
        normalize = lambda rows: re.sub(r'Yaw: [-+.\deE]+f', 'Yaw: observed', '\n'.join(rows))
        (Path(st['rundir']).parent / f'{scene.id}.reload.txt').write_text('\n'.join(before + after), encoding='utf-8')
        # A failed reload check fails this run only, with the differing rows as the reason; the invocation goes on.
        if not unloaded:
            reload_problems.append(('reload fixture did not unload', f'{scene.id}: reload fixture did not unload'))
        elif normalize(before) != normalize(after) or ('reload_paths' in scene.smoke and any('has the following entity data' not in row for row in before)):
            diff = '; '.join(f'{path}: {old.strip()} -> {new.strip()}' for path, old, new in zip(paths, before, after)
                             if normalize([old]) != normalize([new]))
            reload_problems.append(('saved entity data changed on reload',
                                    f'{scene.id}: required saved entity data changed or was missing on reload ({", ".join(paths)}): {diff}'))
        else:
            print(f'PASS {scene.id}: saved entity data survived chunk reload ({", ".join(paths)})', flush=True)
    readings = []
    readout_stops = {t + hold_ticks(builder) for t in scene.smoke.get('readout_at', ())}
    end_stop = scene.smoke['ticks'] + hold_ticks(builder)
    all_stops = sorted(readout_stops | set(weather_stops) | {end_stop})
    for stop in all_stops:
        if stop > end_stop:
            break
        sprint_chunked(st, stop - elapsed)
        elapsed = stop
        for wcmd in weather_stops.get(stop, ()):
            server.run_cmd(st, wcmd)
            server.run_cmd(st, f'say MCY_WEATHER {scene.id} t={stop - hold_ticks(builder)} {wcmd}')
        if stop in readout_stops or (stop == end_stop and 'readout' in scene.smoke):
            if 'readout_at' in scene.smoke:
                tick = re.search(r'\d+', server.run_cmd(st, 'time query gametime'))[0]
                readings.append(f'MCYSMOKE_READOUT {stop} {tick}')
            readings.extend(server.run_cmd(st, f'execute in {field.dimension} positioned {x}.0 {field.base_y} {z}.0 run {command}')
                            for command in scene.smoke.get('readout', ()))
    readout = '\n'.join(readings)
    (Path(st['rundir']).parent / f'{scene.id}-{run_index}.readout.txt').write_text(readout, encoding='utf-8')
    end_tick = re.search(r'\d+', server.run_cmd(st, 'time query gametime'))[0]
    log = Path(st['rundir']).parent / f'{scene.id}-{run_index}.log'
    end_offset = server.log_offset(st)

    def finish():
        legacy = []
        trace, whole = [], []
        nonempty = False
        with log.open('w', encoding='utf-8') as output:
            for line in server.log_lines(st, offset, end_offset):
                nonempty |= bool(line.strip())
                output.write(line)
                if script:
                    whole.append(line)
                if '[trace]' not in line:
                    legacy.append(line)
                elif scene.smoke.get('verify_trace'):
                    trace.append(line)
            output.write(f'\nMCYSMOKE_END_TICK {end_tick}\n')
        window = ''.join(legacy) + f'\nMCYSMOKE_END_TICK {end_tick}\n'
        # (reason, text, tier): FLOOR is what gates every run (empty log, fates, the calibrated checks), PATH the scene's own.
        problems = [] if nonempty else [('empty log', 'empty server log window', tiers.FLOOR)]
        problems += [(*problem, tiers.PATH) for problem in reload_problems]
        problems += [(*problem, tiers.PATH) for problem in failure(scene.smoke, window, trace, readout)]
        problems += [(*problem, tiers.FLOOR) for problem in fate.fates(window, scene.smoke.get('allow_fate', ()))]
        rerun = subprocess.list2cmdline([sys.executable, str(Path(__file__).resolve()), '--worktree',
                        str(builder.ROOT), '--seed', str(seed), scene.id])
        observations_dir = log.with_suffix('')
        reports = smoke_checks.report_log(log, observations_dir, {scene.id: scene.smoke}, seed, rerun, dense=not long_run,
                                          only=scene.id)
        if long_run:
            rec = life_record.Recorder()
            raw = life_census.read(log, observer=rec)
            census = life_census.build(raw)
            record = rec.build(raw, scene_id=scene.id, run_index=run_index, source_log=log)
            (observations_dir / 'census.json').write_text(json.dumps(census, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
            (observations_dir / 'record.json').write_text(json.dumps(record, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
            (observations_dir / 'record.md').write_text(life_record.render_md(record), encoding='utf-8')
            for row in life_census.table(census).splitlines():
                print(f'CENSUS {scene.id}: {row}', flush=True)
            print(f'RECORD {scene.id}: {life_record.summary_line(record)}', flush=True)
        gating_checks = GATING_CHECKS.union(scene.smoke.get('gating_checks', ()))
        # The visitor is moved onto a pedestal that the scene builds under him: no creature that spawned badly.
        problems += [problem for problem in gated_problems(reports, gating_checks)
                     if not (as_played and f'actor={VISITOR_UUID}' in problem[1])]
        checks = {item['check']: item['verdict'] for report in reports if report.get('scene') == scene.id
                  for item in report['summary']}
        for row in scene_script.table(whole):
            print(f'SCRIPT {scene.id}: {row}', flush=True)
        came = beats(scene.smoke, window, released, view) if as_played else []
        for at, where, expectation in came:
            print(f'BEAT {scene.id}: {"never" if at is None else f"{at:.1f} s"} {f"({where}) " if where else ""}{expectation}', flush=True)
        if as_played:
            met = {}
            for category in re.findall(rf'\]: \[(?!layout\])([\w-]+)\][^\n]*{VISITOR_UUID}', window):
                met[category] = met.get(category, 0) + 1
            print(f'VISITOR {scene.id}: ' + (' '.join(f'{key}={count}' for key, count in met.items()) or 'nobody took notice'), flush=True)
        tick_stats = next((r.get('tick_stats') for r in reports if r.get('scene') == scene.id and r.get('tick_stats')), None)
        behaviour_summary = None
        beh_path = observations_dir / 'behaviour.json'
        if beh_path.is_file():
            beh_doc = json.loads(beh_path.read_text(encoding='utf-8'))
            non_hint = [h for h in beh_doc.get('hits', ()) if h.get('tier') != 'hint']
            beh_counts = {}
            for h in non_hint:
                beh_counts[h['rule']] = beh_counts.get(h['rule'], 0) + 1
            behaviour_summary = dict(total=len(non_hint), all_total=beh_doc.get('summary', {}).get('total', len(non_hint)),
                                     by_rule=beh_counts)
        lost = lost_lines(window)
        for _, text, tier in problems:
            print(f'FAIL {scene.id}: [{tier} run {run_index}] {text}', flush=True)
        if not problems:
            print(f'PASS {scene.id}: {len(scene.smoke["expect"])} expected patterns; no forbidden lines; no undeclared actor fate; '
                  f'no gating check failure ({", ".join(sorted(gating_checks))})', flush=True)
        for report in (r for r in reports if r.get('scene') == scene.id):
            ts = report.get('tick_stats')
            extra = (f' tick_ms={ts["mean_ms"]}/{ts["p95_ms"]}/{ts["max_ms"]} rec_ms={ts["rec_mean_ms"]} n={ts["ticks"]}'
                     if ts and ts.get('mean_ms') is not None else '')
            rules_txt = f' RULES={behaviour_summary["total"]}' if behaviour_summary is not None else ''
            print(f'REPORT {scene.id}: seed={seed} ' + ' '.join(f'{r["check"]}={r["verdict"]}' for r in report['summary'])
                  + f' LOST={sum(lost.values())}' + rules_txt + extra, flush=True)
        return dict(scene=scene.id, index=run_index, log=str(log), passed=not problems,
                    seed=seed, rerun=rerun, observations=str(observations_dir / 'checks.json'), checks=checks, lost_lines=lost,
                    **({'behaviour': behaviour_summary} if behaviour_summary is not None else {}),
                    **({'beats': came, 'visitor': met} if as_played else {}),
                    **({'days': scene.smoke['days']} if long_run else {}),
                    **({'tick_stats': tick_stats} if tick_stats is not None else {}),
                    reasons=list(dict.fromkeys(reason for reason, _, _ in problems)), problems=[text for _, text, _ in problems],
                    failures=[list(problem) for problem in problems])

    future = pool.submit(finish)
    if jfr:
        # --jfr: the recording stops before the next scene starts its own, so the checks do not overlap it.
        result = future.result()
        profile = server.jfr_summary(st, f'{scene.id}-{run_index}')
        observations_dir = Path(result['observations']).parent
        (observations_dir / 'jfr.json').write_text(json.dumps(profile, indent=2), encoding='utf-8')
        print(f'JFR {scene.id}: {profile["verdict"]}; {profile.get("top_methods", [])[:3]}; {observations_dir}', flush=True)
        result['jfr'] = profile
    return future


def geometry_rows(reply):
    return [json.loads(row) for row in re.findall(r'MCYGEOMETRY (\{[^\n]*?\})(?=MCY|\r?\n|$)', reply)]


def geometry(st, dimension='minecraft:overworld', require_player=True):
    reply = server.run_cmd(st, f'execute in {dimension} run yukkuri scenario geometry')
    if 'MCYGEOMETRY_END' not in reply:
        raise RuntimeError('Incomplete geometry response: ' + reply)
    rows = geometry_rows(reply)
    if require_player and sum(row['player'] for row in rows) != 1:
        raise RuntimeError('Missing player geometry: ' + reply)
    return rows


def check_layout(st, builder, scene):
    """Inspect actual actors, command-created props, and the player's body after initialization."""
    problems = []
    field = builder.BY_ID[scene.field]
    rect = scene.plot
    server.run_cmd(st, 'tick freeze')
    offset = server.log_offset(st)
    server.run_cmd(st, 'execute in minecraft:overworld run summon minecraft:marker 0 100 0 {Tags:["mcyv"]}')
    existing = {row['uuid'] for row in geometry(st, field.dimension, require_player=False)}
    server.run_cmd(st, f'function {builder.NS}:start/{scene.id}', timeout=180)
    server.run_cmd(st, f'execute as @e[tag=mcyv,limit=1] run function {builder.NS}:view/{scene.id}')
    snapshots = []
    inspected = set()
    unsupported = {}
    previous_tick = 0
    geometry_offset = offset
    for tick in sorted({0, 40, scene.layout_ticks + hold_ticks(builder)}):
        # Step in short runs: a scene waiting for a guarded summon steps a few hundred ticks, and one long step stops
        # emitting the end-of-step marker.
        while previous_tick < tick:
            step = min(40, tick - previous_tick)
            ready_offset = server.log_offset(st)
            server.run_cmd(st, f'schedule function {builder.NS}:layout_ready {step}t replace')
            server.run_cmd(st, f'tick step {step}')
            server.wait_log(st, 'MCYLAYOUT_READY', ready_offset, timeout=120)
            previous_tick += step
        # Creation records run synchronously before the actor's first physics tick (including delayed flying predators).
        created = [row for row in geometry_rows(server.log_text(st, geometry_offset)) if not row['player']]
        geometry_offset = server.log_offset(st)
        rows = [row for row in created + geometry(st, field.dimension)
                if (row['player'] or row['uuid'] not in existing
                    or (field.x1 <= row['box'][0] <= field.x2 and field.z1 <= row['box'][2] <= field.z2))]
        snapshots.append(dict(tick=tick, entities=rows))
        for row in rows:
            box = row['box']
            who = 'player' if row['player'] else f'{row["type"]} {row["tags"]} {row["uuid"]}'
            if not row['clear']:
                problems.append(f't={tick} {who} intersects blocks box={box}')
            # Allow ordinary settling during initialization; a supported actor's later jump is not a bad spawn.
            # A loading claw hangs on its rope from the rail: it stands on nothing by design.
            if row['supported'] or row['type'] == 'mcyukkuri:arm_claw':
                unsupported.pop(row['uuid'], None)
            elif row['uuid'] not in inspected:
                unsupported[row['uuid']] = f'{who} has no support through initialization; first box={box}'
            inspected.add(row['uuid'])
            area = (field.x1, field.z1, field.x2, field.z2) if row['player'] else rect
            if not (area[0] <= box[0] and box[3] <= area[2] + 1 and area[1] <= box[2] and box[5] <= area[3] + 1):
                problems.append(f't={tick} {who} outside assigned plot {area} box={box}')
        # Fields can run concurrently. Their actual footprints must never enter another scene's field.
        for row in rows:
            b = row['box']
            for other in builder.FIELDS:
                if other.id != scene.field and other.dimension == field.dimension and b[0] < other.x2 + 1 and b[3] > other.x1 and b[2] < other.z2 + 1 and b[5] > other.z1:
                    problems.append(f't={tick} {row["uuid"]} overlaps field {other.id}')
    problems += unsupported.values()
    for setup in scene.late:
        if isinstance(setup, builder.museum_scenarios.Retry) and setup.command.startswith('summon '):
            expected = re.search(r'Tags:\["scn","([^"]+)"', setup.command)[1]
            if not any(expected in row['tags'] for sample in snapshots for row in sample['entities']):
                problems.append('missing expected delayed actor ' + expected)
    problems += re.findall(r'MCYLAYOUT_MISSING[^\n]*', server.log_text(st, offset))
    problems = list(dict.fromkeys(problems))
    report = Path(st['rundir']).parent / f'{scene.id}.layout.json'
    report.write_text(json.dumps(dict(scene=scene.id, plot=rect, snapshots=snapshots, problems=problems), indent=2), encoding='utf-8')
    server.run_cmd(st, 'kill @e[tag=mcyv]')
    server.run_cmd(st, f'function {builder.NS}:field/{scene.field}/clear', timeout=180)
    server.run_cmd(st, 'tick unfreeze')
    for problem in problems:
        print(f'FAIL {scene.id}: {problem}', flush=True)
    if not problems:
        print(f'PASS {scene.id}: {len(inspected) - 1} actors/props and player; initialized t={scene.layout_ticks + hold_ticks(builder)}', flush=True)
    return not problems


def require_runtime_commit(runtime):
    """Without --worktree the mod is the installed runtime, so it must be this checkout: an older package would run
    this tree's scenes against code that lacks their intents, and that reads as a scene failure."""
    installed = json.loads((runtime / 'mcyukkuri-runtime.json').read_text(encoding='utf-8-sig'))['commit']
    current = subprocess.check_output(['git', '-C', str(server.ROOT), 'rev-parse', 'HEAD'], text=True).strip()
    if installed != current:
        raise RuntimeError(f'Installed runtime is {installed[:9]} but this checkout is {current[:9]}: update it with '
                           f'scripts/update_museum_runtime.py --run <build run id>, or pass --worktree to compile this tree')


def git(tree, *command):
    return subprocess.check_output(['git', '-C', str(tree), *command], text=True).strip()


def load_builder(source):
    """The scene definitions of ``source``; a process loads one tree (its modules are cached by name)."""
    sys.path[0] = str(source / 'scripts')
    return importlib.import_module('build_museum_full')


def smoke_spec(smoke):
    """A scene's own checks as comparable values: what must appear, what must not, the verify body and the timing."""
    if smoke is None:
        return None
    verify = smoke.get('verify')
    return dict(expect=[list(pattern) if isinstance(pattern, smoke_expect.AnyOf) else pattern for pattern in smoke['expect']],
                forbid=list(smoke['forbid']),
                verify=None if verify is None else ' '.join(inspect.getsource(verify).split()),
                ticks=smoke.get('ticks'), reload=list(smoke['reload']) if 'reload' in smoke else None,
                reload_paths=list(smoke['reload_paths']) if 'reload_paths' in smoke else None)


# The child's own copy of smoke_spec: it reads origin/main's scenes, so it cannot borrow this tree's extractor without
# importing this tree's museum_scenarios too.
SPEC_DUMP = '''
import inspect, json, sys

sys.dont_write_bytecode = True
sys.path.insert(0, sys.argv[1])
import museum_scenarios


def spec(smoke):
    if smoke is None:
        return None
    verify = smoke.get('verify')
    return dict(expect=list(smoke['expect']), forbid=list(smoke['forbid']),
                verify=None if verify is None else ' '.join(inspect.getsource(verify).split()),
                ticks=smoke.get('ticks'), reload=list(smoke['reload']) if 'reload' in smoke else None,
                reload_paths=list(smoke['reload_paths']) if 'reload_paths' in smoke else None)


print(json.dumps({scene.id: spec(scene.smoke) for scene in museum_scenarios.S}))
'''

# The archived field and scene modules read the nest collision and village footprints during import.
MAIN_SCENE_INPUTS = ('scripts', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/care_collision.json',
                     'src/main/resources/data/minecraft/worldgen/structure')


def smoke_specs_on_main(source):
    """origin/main's scene checks, read in a child process from that commit's own scripts tree: loading a second
    museum_scenarios beside this one would register its scenes into this tree's fields a second time (and trip its own
    pond-tour assertion), so that commit is exported and imported on its own."""
    commit = git(source, 'rev-parse', 'origin/main')
    tree = server.COMMON / '.local/tmp' / f'museum-scripts-{commit[:12]}-{os.getpid()}'
    tree.mkdir(parents=True)
    try:
        archive = subprocess.Popen(['git', '-C', str(source), 'archive', 'origin/main', *MAIN_SCENE_INPUTS],
                                   stdout=subprocess.PIPE)
        with tarfile.open(fileobj=archive.stdout, mode='r|') as tar:
            tar.extractall(tree, filter='data')
        # Git pads tar output beyond its end marker; drain the pipe before waiting for Git to exit.
        archive.stdout.read()
        if archive.wait():
            raise subprocess.CalledProcessError(archive.returncode,
                                                'git archive origin/main ' + ' '.join(MAIN_SCENE_INPUTS))
        reply = subprocess.run([sys.executable, '-c', SPEC_DUMP, str(tree / 'scripts')], capture_output=True,
                               text=True, encoding='utf-8')
        if reply.returncode:
            reason = reply.stderr.strip().splitlines()[-1] if reply.stderr.strip() else reply.returncode
            raise RuntimeError(f'origin/main scenes did not load: {reason}')
        return json.loads(reply.stdout)
    finally:
        shutil.rmtree(tree, ignore_errors=True)


def shorten(text, limit=80):
    return text if len(text) <= limit else text[:limit - 3] + '...'


def smoke_differences(here, main):
    """Every way this tree's scene checks differ from origin/main's, in words (empty when they agree)."""
    if main is None:
        return ['no smoke checks on origin/main']
    differences = []
    for key in ('expect', 'forbid'):
        differences += [f'{key} only on origin/main /{shorten(str(pattern))}/'
                        for pattern in main[key] if pattern not in here[key]]
        differences += [f'{key} only here /{shorten(str(pattern))}/' for pattern in here[key] if pattern not in main[key]]
    if here['verify'] != main['verify']:
        differences.append('verify body differs')
    if here['ticks'] != main['ticks']:
        differences.append(f'ticks {main["ticks"]} -> {here["ticks"]}')
    if here['reload'] != main['reload']:
        differences.append(f'reload {main["reload"]} -> {here["reload"]}')
    if here['reload_paths'] != main['reload_paths']:
        differences.append('reloaded data paths differ')
    return differences


def warn_smoke_drift(source, scenes):
    """WARNING lines naming every scene whose smoke checks (expect / forbid / verify / timing) differ from origin/main's:
    a worker once relaxed an expectation in its own tree, and its self-check then proved less than the scene asks. This
    only warns; the scene still runs and reports as its own tree defines it."""
    try:
        main = smoke_specs_on_main(source)
    except (subprocess.CalledProcessError, OSError, RuntimeError, ValueError, SyntaxError, ImportError,
            AttributeError, TypeError, KeyError) as error:
        print(f'WARNING scene checks: cannot read origin/main\'s scenes ({error}); they were not compared', flush=True)
        return
    here = {scene.id: smoke_spec(scene.smoke) for scene in scenes}
    for sid, spec in here.items():
        differences = smoke_differences(spec, main.get(sid))
        if differences:
            print(f'WARNING scene {sid}: smoke checks differ from origin/main: ' + '; '.join(differences), flush=True)


def sprint_build(st, step=200, limit=30):
    """Sprint the museum build instead of waiting it out at 20 ticks/s: its ``schedule ... 1s/3s`` chain is paced by game ticks,
    not work. Stops at the marker (the caller still waits for it and checks the log), or after ``limit`` steps when the
    build never completes, which the caller then reports as before."""
    for _ in range(limit):
        if 'MCYMUSEUM_BUILD_COMPLETE' in server.log_text(st):
            return
        server.sprint(st, step)


class SessionAborted(RuntimeError):
    """A setup or RCON error that stopped a session after some scenes had finished: ``runs`` are the completed runs plus
    one FLOOR failure for the scene that was being attempted, so the caller can still judge, record and ledger them."""

    def __init__(self, runs, error):
        super().__init__(str(error))
        self.runs, self.error = runs, error


def aborted_run(scene, index, seed, error):
    """The FLOOR failure of a scene whose run the server error cut short."""
    reason = f'session aborted: {type(error).__name__}'
    text = f'{reason}: {error}'
    return dict(scene=scene.id, index=index, log='', passed=False, seed=seed, rerun='', observations='', checks={},
                reasons=[reason], problems=[text], failures=[[reason, text, tiers.FLOOR]], aborted=str(error))


def run_scenes(scenes, session_seed, rerun, stop, start):
    """The runs of one session: every scene in order (repeats included), then, with ``rerun``, more runs of each scene that
    failed PATH only (``smoke_tiers.pending_reruns``) until it has two passes or two failures. ``start(scene, index, seed)``
    begins one run and returns its future; a rerun takes the next run index, so its seed (``run_seed``) and log are new.
    A server error raises ``SessionAborted`` carrying every run completed so far and a FLOOR run for the attempted scene."""
    results = []

    def collect(futures):
        """Finish ``futures`` (scene, index, seed, future) into ``results``; on an error keep what finished and abort."""
        for position, (scene, index, seed, future) in enumerate(futures):
            try:
                results.append(future.result())
            except Exception as error:
                for _, _, _, later in futures[position + 1:]:
                    try:
                        results.append(later.result())
                    except Exception:
                        pass
                results.append(aborted_run(scene, index, seed, error))
                raise SessionAborted(results, error) from error

    def launch(batch):
        futures = []
        for scene, index in batch:
            seed = run_seed(session_seed, index)
            try:
                futures.append((scene, index, seed, start(scene, index, seed)))
            except Exception as error:
                collect(futures)  # an earlier scene's own failure is reported first
                results.append(aborted_run(scene, index, seed, error))
                raise SessionAborted(results, error) from error
        collect(futures)

    batch = []
    for index, scene in enumerate(scenes, 1):
        reason = stop() if stop else None
        if reason:
            print(f'Stopping before {scene.id}: {reason}', flush=True)
            break
        batch.append((scene, index))
    launch(batch)
    while rerun:
        pending = tiers.pending_reruns(results, dict.fromkeys(scenes))
        if not pending:
            break
        for scene in pending:
            print(f'RERUN {scene.id}: failed its own expectations only; run {sum(run["scene"] == scene.id for run in results) + 1} '
                  f'with a new seed (automatic, at most {tiers.MAX_RUNS} runs)', flush=True)
        launch([(scene, len(results) + position + 1) for position, scene in enumerate(pending)])
    return results


def session(source, compile_tree, builder, scenes, args, label, stop=None, rerun=False):
    """One server for ``scenes`` in order (repeats included), holding a machine-wide slot; one result per run. With
    ``rerun`` a scene that failed PATH only gets more runs on the same server and compiled tree, each with a new seed,
    until it has two passes or two failures (``smoke_tiers.needs_rerun``); a FLOOR failure is never rerun."""
    instances = server.COMMON / '.local/smoke' if compile_tree else server.INSTANCES
    server.stop_stale(instances)
    run_id = secrets.token_hex(6)
    name = f'instance-{run_id}'
    with slots.slot('smoke', label, args.slots):
        server.wait_closed(not args.no_wait)
        # Read inside the slot: a runtime update while this session queued removes the runtime it would have read earlier.
        runtime, java = server.installed_runtime()
        if not compile_tree:
            require_runtime_commit(runtime)
        print(f'Self-check only; runtime={runtime.name}; scripts={source / "scripts"}; scenes={", ".join(s.id for s in scenes)}', flush=True)
        datapack = build_pack(builder, instances / f'pack-{run_id}', args.layout)
        mod = assemble_mod(source, runtime, java, instances / name) if compile_tree else runtime / 'mod'
        server.wait_closed(not args.no_wait)
        st = server.start(runtime, java, datapack, name, mod, instances)
        try:
            sprint_build(st)
            server.wait_log(st, r'MCYMUSEUM_BUILD_COMPLETE')
            if 'Failed to load function' in server.log_text(st):
                raise RuntimeError('Generated functions failed to load; see ' + st['rundir'] + '/logs/latest.log')
            if args.layout:
                for field in {builder.BY_ID[scene.field] for scene in scenes}:
                    load_field(st, field, field.base_y)
                return [check_layout(st, builder, scene) for scene in scenes]
            with ThreadPoolExecutor(max_workers=1) as pool:
                results = run_scenes(scenes, args.seed, rerun, stop,
                                     lambda scene, index, seed: run_scene(st, scene, builder, index, seed, pool, args.jfr, args.as_played, args.script, args.dry))
            return results
        finally:
            server.stop(st)


def tally(results, ledger=None, rerun=False, main_lookup=None):
    """Per scene: runs, passes, the scene's verdict (``smoke_tiers.judge``: tier PASS/FLAKY/PATH/FLOOR and label ''/FLAKY/
    MAIN-FLAKY(p/n)/KNOWN(ids)/NEW), the worst verdict of each check and, for each stable failure reason, the number of
    runs it occurred in. ``rerun`` says the runs came with automatic PATH reruns (so two passes clear a scene)."""
    table = {}
    for run in results:
        row = table.setdefault(run['scene'], dict(runs=0, passed=0, reasons={}, known=[], label='', checks={}))
        row['runs'] += 1
        row['passed'] += run['passed']
        for check, verdict in run['checks'].items():
            if smoke_checks.RANK[verdict] > smoke_checks.RANK[row['checks'].get(check, 'pass')]:
                row['checks'][check] = verdict
        for reason in run['reasons']:
            row['reasons'][reason] = row['reasons'].get(reason, 0) + 1
        if 'behaviour' in run:
            beh = row.setdefault('behaviour', dict(total=0, by_rule={}))
            beh['total'] += run['behaviour'].get('total', 0)
            for rk, rv in run['behaviour'].get('by_rule', {}).items():
                beh['by_rule'][rk] = beh['by_rule'].get(rk, 0) + rv
    for sid, row in table.items():
        verdict = tiers.judge(sid, [run for run in results if run['scene'] == sid], ledger, rerun, main_lookup)
        row.update(tier=verdict['tier'], label=verdict['label'], known=verdict['known'], unmatched=verdict['unmatched'],
                   flaky=verdict['flaky'], failures=verdict['failures'])
        if row['label'] == 'KNOWN':
            row['label'] += '(' + ', '.join(row['known']) + ')'
    return table


def reasons_text(reasons):
    """Failure reasons with the number of runs each occurred in (long patterns shortened; the JSON keeps them whole)."""
    return '; '.join(f'{reason if len(reason) <= 160 else reason[:157] + "..."} ({count})'
                     for reason, count in sorted(reasons.items(), key=lambda item: -item[1]))


def print_table(table, title):
    print(title, flush=True)
    width = max([len(sid) for sid in table] + [5])
    for sid, row in table.items():
        beh = row.get('behaviour')
        beh_txt = ''
        if beh is not None:
            top = ','.join(f'{k}={v}' for k, v in sorted(beh.get('by_rule', {}).items(), key=lambda x: -x[1])[:3])
            beh_txt = f'  rules={beh["total"]}' + (f'({top})' if top else '')
        print(f'  {sid:<{width}}  {row["passed"]}/{row["runs"]} passed  {row.get("label", ""):<11}{beh_txt}  {reasons_text(row["reasons"])}'.rstrip(),
              flush=True)
    if any('label' in row for row in table.values()):
        known, new = smoke_known.counts(table)
        flaky, main_flaky = smoke_known.counts_flaky(table)
        print(f'  FLAKY: {flaky}; MAIN-FLAKY: {main_flaky}; Known failures: {known} scene(s); NEW failures: {new} scene(s)', flush=True)


def record_runs(source, commit, dirty, repeat, table, results, aborted=None, ledger=True, fingerprints=True):
    RESULTS.mkdir(parents=True, exist_ok=True)
    record = RESULTS / f'{commit}-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(3)}.json'
    record.write_text(json.dumps(dict(commit=commit, dirty=dirty, source=str(source), checker=fate.CHECKER, repeat=repeat,
                                      scenes=table, runs=results, aborted=None if aborted is None else str(aborted)), indent=2, ensure_ascii=False), encoding='utf-8')
    print(f'Results written to {record}', flush=True)
    if ledger:
        smoke_flakes.append(smoke_flakes.rows_from_runs(results, commit, source, record, dirty), dedupe=True)
    if not dirty and fingerprints:
        try:
            import behaviour_diff
            fps = []
            for run in results:
                obs = run.get('observations')
                if not obs:
                    continue
                fp_path = Path(obs).with_name('fingerprint.json')
                if not fp_path.is_file():
                    continue
                fp_doc = json.loads(fp_path.read_text(encoding='utf-8'))
                if 'scenes' in fp_doc:
                    for sc_runs in fp_doc['scenes'].values():
                        fps.extend(sc_runs)
                else:
                    fps.append(fp_doc)
            if fps:
                behaviour_diff.record_fingerprints(commit, fps)
        except Exception as error:
            print(f'WARNING fingerprint recording failed: {error}', flush=True)


@contextmanager
def baseline_lock(commit):
    """One baseline run per commit across worktrees; a later one waits, then runs only what is still missing."""
    BASELINE.mkdir(parents=True, exist_ok=True)
    with (BASELINE / f'{commit}.lock').open('a+b') as lock:
        lock.seek(0)
        announced = False
        while True:
            try:
                if os.name == 'nt':
                    msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
                else:
                    fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
                break
            except (PermissionError, BlockingIOError):
                if not announced:
                    print(f'Another baseline run of {commit[:9]} is in progress; waiting for it', flush=True)
                    announced = True
                time.sleep(5)
        try:
            yield
        finally:
            if os.name == 'nt':
                lock.seek(0)
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(lock.fileno(), fcntl.LOCK_UN)


def export_tree(commit):
    """The commit's sources that the smoke compiles and builds from (the 4 GB of art in a full checkout are not read)."""
    tree = BASELINE / f'tree-{commit[:12]}'
    if tree.exists():
        shutil.rmtree(tree)  # left by an interrupted baseline run of this commit, whose lock we now hold
    tree.mkdir(parents=True)
    archive = subprocess.Popen(['git', '-C', str(server.COMMON), 'archive', commit, 'gradle.properties', 'scripts', 'src'],
                               stdout=subprocess.PIPE)
    with tarfile.open(fileobj=archive.stdout, mode='r|') as tar:
        tar.extractall(tree, filter='data')
    archive.stdout.read()
    if archive.wait():
        raise subprocess.CalledProcessError(archive.returncode, 'git archive ' + commit)
    return tree


def baseline(commit, ids, args, stop=None):
    """Top the cached main baseline of ``commit`` up to ``args.repeat`` runs per scene (counted for this fate checker)
    on an exported tree of that commit; ``ids`` None means every smoke scene of the commit. Returns its scene table."""
    path = BASELINE / f'{commit}.json'
    with baseline_lock(commit):
        data = json.loads(path.read_text(encoding='utf-8')) if path.is_file() else dict(commit=commit, absent=[], scenes={})

        def have(sid):
            row = data['scenes'].get(sid)
            return row['runs'] if row is not None and row['checker'] == fate.CHECKER else 0

        if ids and all(sid in data['absent'] or have(sid) >= args.repeat for sid in ids):
            return data['scenes']
        tree = export_tree(commit)
        try:
            builder = load_builder(tree)
            available = {scene.id: scene for scene in builder.museum_scenarios.S if scene.smoke is not None}
            wanted = ids or [sid for sid, scene in available.items() if not scene.smoke.get('opt_in')]
            absent = [sid for sid in wanted if sid not in available]
            if absent:
                print(f'No smoke expectations on {commit[:9]}, so no baseline: {", ".join(absent)}', flush=True)
                data['absent'] = sorted(set(data['absent']) | set(absent))
            need = {sid: args.repeat - have(sid) for sid in wanted if sid in available and have(sid) < args.repeat}
            scenes = [available[sid] for turn in range(max(need.values(), default=0)) for sid in need if need[sid] > turn]
            for scene in scenes:
                fate.check_allowances(scene.smoke.get('allow_fate', ()))
            aborted = None
            try:
                results = session(tree, True, builder, scenes, args, f'baseline {commit[:9]}', stop) if scenes else []
            except SessionAborted as abort:
                results, aborted = abort.runs, abort.error
        finally:
            shutil.rmtree(tree)
        table = tally(results, smoke_known.issues())
        if results:
            record_runs(tree, commit, False, args.repeat, table, results, aborted)
        if aborted is not None:
            raise aborted  # the cached baseline keeps only its earlier counts
        for sid, row in table.items():
            if have(sid):
                old = data['scenes'][sid]
                row = dict(runs=old['runs'] + row['runs'], passed=old['passed'] + row['passed'],
                           reasons={key: old['reasons'].get(key, 0) + row['reasons'].get(key, 0)
                                    for key in old['reasons'] | row['reasons']})
            data['scenes'][sid] = dict(checker=fate.CHECKER, updated=time.strftime('%Y-%m-%d %H:%M:%S'),
                                       runs=row['runs'], passed=row['passed'], reasons=row['reasons'])
        pending = path.with_suffix('.tmp')
        pending.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding='utf-8')
        pending.replace(path)
    return data['scenes']


def baseline_rows(commit):
    """The cached main baseline row of every scene recorded for ``commit``; a lookup, no run."""
    path = BASELINE / f'{commit}.json'
    if commit is None or not path.is_file():
        return {}
    return json.loads(path.read_text(encoding='utf-8'))['scenes']


def compare(source, args, table):
    """Top up the main baseline of the merge-base (only missing runs, in its own session) and print branch vs main."""
    commit = git(source, 'merge-base', 'HEAD', 'origin/main')
    command = [sys.executable, str(Path(__file__).resolve()), '--baseline', '--base-commit', commit, '--repeat', str(args.repeat),
               *(['--no-wait'] if args.no_wait else []), *(['--slots', str(args.slots)] if args.slots else []), *table]
    baseline_ok = True
    if subprocess.run(command).returncode:
        print('The baseline run did not finish; comparing with what is cached, and failing this comparison', flush=True)
        baseline_ok = False
    path = BASELINE / f'{commit}.json'
    cached = json.loads(path.read_text(encoding='utf-8'))['scenes'] if path.is_file() else {}
    print(f'Branch vs main {commit[:9]} (fate checker {fate.CHECKER}):', flush=True)
    width = max([len(sid) for sid in table] + [5])
    for sid, row in table.items():
        base = cached.get(sid)
        if base is None or base['checker'] != fate.CHECKER:
            main_text, only = 'no baseline', row['reasons']
        else:
            main_text = f'{base["passed"]}/{base["runs"]}'
            only = {reason: count for reason, count in row['reasons'].items() if reason not in base['reasons']}
        extra = f'  only on the branch: {reasons_text(only)}' if only else ''
        print(f'  {sid:<{width}}  branch {row["passed"]}/{row["runs"]}  main {main_text}{extra}', flush=True)
    return baseline_ok


def with_days(scene, days):
    """The scene for a long run: a life area whose window is ``days`` game days, with its trace-fed verifier left out (the census
    reads the idle stretches) and every other check as it is. Other scenes come back unchanged, so the caller can refuse them."""
    if not scene.life_area:
        return scene
    long_scene = copy.copy(scene)
    long_scene.smoke = {key: value for key, value in scene.smoke.items() if key not in ('verify', 'verify_trace')}
    long_scene.smoke.update(ticks=round(days * 24000), days=days)
    return long_scene


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, help='Compile this worktree into an isolated mod (no Gradle)')
    parser.add_argument('--layout', action='store_true', help='Check the generated world of every scene (default: all scenes) instead of the smoke expectations')
    parser.add_argument('--as-played', action='store_true',
                        help="Start each scene as the menu does, with a visitor at its view point and without the smoke's own commands")
    parser.add_argument('--script', action='store_true',
                        help='Print each scene as a script: when, who, face, clip, turn, distance, words (scene_script.py)')
    parser.add_argument('--jfr', action='store_true', help='Record a JFR profile per scene (adds ~2-3 s per scene; reports server hot methods)')
    parser.add_argument('--repeat', type=int, help='Run every scene N times in one server session without automatic reruns')
    parser.add_argument('--days', type=float,
                        help='Run each life area for N game days (24000 ticks each; default is its ten minutes) with the light trace and write a '
                             'census.json (life_census.py) of the living, births, deaths and idle stretches; no automatic reruns')
    parser.add_argument('--dry', action='store_true',
                        help='Keep life areas dry (no scheduled rain/thunder) for comparisons with older runs')
    parser.add_argument('--baseline', action='store_true',
                        help='Run the merge-base of this tree with origin/main instead, topping its cached counts up to --repeat runs')
    parser.add_argument('--base-commit', help='With --baseline: this commit instead of the merge-base')
    parser.add_argument('--compare', action='store_true', help='Then top up the main baseline (only missing runs) and print branch vs main')
    parser.add_argument('--strict', action='store_true', help='Exit non-zero on any failed run')
    parser.add_argument('--seed', type=int, default=secrets.randbits(63), help='Session seed; each run derives its own seed from it and its run index (see the trace seed log)')
    parser.add_argument('--no-wait', action='store_true', help="Refuse instead of waiting while the user's museum client runs")
    parser.add_argument('--slots', type=int, help=f'Machine-wide limit of smoke/capture servers (default {slots.SLOTS}, overridable with {slots.ENVIRONMENT})')
    parser.add_argument('scenes', nargs='*', help='Scene IDs (default: all scenes with smoke metadata)')
    args = parser.parse_args()
    rerun = args.repeat is None and not args.as_played
    if args.repeat is None:
        args.repeat = 1
    if args.days is not None:
        rerun = False
        if args.days <= 0 or args.layout or args.as_played or args.baseline or args.compare:
            parser.error('--days is above 0 and takes no --layout, --as-played, --baseline or --compare')
    if (args.repeat < 1 or args.slots is not None and args.slots < 1
            or args.layout and (args.repeat > 1 or args.baseline or args.compare) or args.baseline and args.compare
            or args.as_played and (args.layout or args.baseline or args.compare)):
        parser.error('--repeat and --slots are at least 1; --layout takes no --repeat, --baseline or --compare; '
                     '--baseline excludes --compare; --as-played takes none of the three')
    source = server.ROOT if args.worktree is None else args.worktree.resolve(strict=True)
    playing = busy.is_playing()
    if (not args.baseline and not args.compare and not args.no_wait
            and busy.should_route_colab(playing=playing) and busy.worktree_is_clean(source)):
        reasons = ', '.join(busy.playing_reasons()) or 'forced'
        print(f'busy: user is playing ({reasons}); routing smoke to Colab', flush=True)
        cmd = [sys.executable, '-u', str(Path(__file__).resolve().parent / 'colab_smoke.py'),
               '--worktree', str(source)]
        if args.layout:
            cmd.append('--layout')
        if args.as_played:
            cmd.append('--as-played')
        if args.script:
            cmd.append('--script')
        if args.jfr:
            cmd.append('--jfr')
        if args.repeat and args.repeat != 1:
            cmd += ['--repeat', str(args.repeat)]
        if args.days is not None:
            cmd += ['--days', str(args.days)]
        if args.dry:
            cmd.append('--dry')
        if args.seed:
            cmd += ['--seed', str(args.seed)]
        cmd.extend(args.scenes)
        env = {**os.environ, 'MCY_FORCE_COLAB': '1'}
        proc = subprocess.Popen(cmd, cwd=source, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, encoding='utf-8', errors='replace')
        unavailable = False
        with proc.stdout:
            for line in proc.stdout:
                sys.stdout.write(line)
                sys.stdout.flush()
                if line.startswith('COLAB_UNAVAILABLE:'):
                    unavailable = True
        rc = proc.wait()
        if not unavailable:
            return rc
        print('busy: Colab smoke unavailable; falling back to local (4 threads, idle priority, 1 slot)',
              file=sys.stderr, flush=True)
    if playing:
        busy.apply_low_limits(playing=True)
        args.slots = 1
    if args.baseline:
        commit = args.base_commit or git(source, 'merge-base', 'HEAD', 'origin/main')
        table = baseline(commit, args.scenes or None, args)
        print_table({sid: table[sid] for sid in dict.fromkeys(args.scenes or table) if sid in table},
                    f'Main baseline {commit[:9]} (fate checker {fate.CHECKER}):')
        return 0
    builder = load_builder(source)
    scenes = {scene.id: scene for scene in builder.museum_scenarios.S if args.layout or scene.smoke is not None}
    unknown = set(args.scenes) - scenes.keys()
    if unknown:
        parser.error('No smoke expectations for: ' + ', '.join(sorted(unknown)))
    selected = [scenes[sid] for sid in args.scenes] if args.scenes else [
        scene for scene in scenes.values() if args.layout or not scene.smoke.get('opt_in')
    ]
    if args.days is not None:
        selected = [with_days(scene, args.days) for scene in selected if scene.life_area or args.scenes]
        if not all(scene.smoke.get('days') for scene in selected):
            parser.error('--days runs life areas only: ' + ', '.join(scene.id for scene in selected if not scene.smoke.get('days')))
    label = f'{source.name}: ' + ' '.join(dict.fromkeys(scene.id for scene in selected))
    if args.layout:
        return 0 if all(session(source, args.worktree is not None, builder, selected, args, label)) else 1
    for scene in selected:
        fate.check_allowances(scene.smoke.get('allow_fate', ()))
    if args.days is None:
        warn_smoke_drift(source, selected)
    commit, dirty = git(source, 'rev-parse', 'HEAD'), bool(git(source, 'status', '--porcelain'))
    ledger = smoke_known.issues()
    try:
        baselines = baseline_rows(git(source, 'rev-parse', '--verify', '--quiet', 'origin/main'))
    except subprocess.CalledProcessError:  # a Colab job's tree can carry no main ref
        baselines = {}
    aborted = None
    try:
        results = session(source, args.worktree is not None, builder, [scene for _ in range(args.repeat) for scene in selected],
                          args, label, rerun=rerun)
    except SessionAborted as abort:  # keep what finished and the attempted scene's FLOOR failure, then still fail fatally
        results, aborted = abort.runs, abort.error
        print(f'SESSION ABORTED: {aborted}; judging the {len(results)} run(s) recorded so far', flush=True)
    # The ledger is read before this invocation's own runs are appended, so a run never excuses itself as main's flake.
    table = tally(results, ledger, rerun, smoke_flakes.MainLookup())
    print_table(table, f'Results {commit[:9]}{" with uncommitted changes" if dirty else ""} (fate checker {fate.CHECKER}):')
    for line in tiers.verdict_lines(table, baselines, fate.CHECKER):
        print(line, flush=True)
    for sid, row in table.items():
        for entry_id in smoke_known.fixed(ledger, sid, row['passed'] == row['runs'], row['checks']):
            print(f'FIXED?({entry_id}) {sid}: passed without this known failure; delete the entry if it stays fixed',
                  flush=True)
    long_runs = args.days is not None  # ten minutes of a life area are the ledger's and the fingerprints' unit, not five days
    record_runs(source, commit, dirty, args.repeat, table, results, aborted, ledger=not (args.as_played or long_runs),
                fingerprints=not long_runs)
    if aborted is not None:
        raise aborted
    comparison_ok = compare(source, args, table) if args.compare else True
    return smoke_known.exit_code(table.values(), args.strict) if comparison_ok else 1


if __name__ == '__main__':
    busy.apply_low_limits()
    started = time.monotonic()
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print('Interrupted; server cleanup completed.', file=sys.stderr)
        raise SystemExit(130)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(f'ERROR: {error}', file=sys.stderr)
        raise SystemExit(1)
    finally:
        print(f'Wall time: {time.monotonic() - started:.1f}s', flush=True)
