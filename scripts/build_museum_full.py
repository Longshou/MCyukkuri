"""Build the MCyukkuri playground (试玩场), the single in-game test world (Minecraft 1.21.1, NeoForge, Python 3.11+).

Open fields of real ground (meadow, town, pond, house, hill with caves, woods, snow, settlement meadow)
are reached through the M menu. Every scenario
creates real individuals with ordinary AI and only sets their real starting state; "clear this field" removes every non-player
entity recorded in its UUID history, including departed and unloaded copies, makes the world records forget what
the field left behind and rebuilds its terrain. Minecraft builds the map from the generated data pack on first entry; this script writes the pack,
a seed-derived level.dat (metadata only) and options.

Normal use is through the root launcher ``启动动作博物馆.cmd``, which runs

    python scripts/build_museum_full.py --install        # fresh world in .local/experimental-map/museum
    python scripts/build_museum_full.py --stale          # exit status 1 when the installed world is out of date

``--install`` replaces ``.local/experimental-map/museum`` completely (the map is generated, never repaired in
place) and takes its level.dat from ``.local/experimental-map/museum-seed/level.dat`` (copied once from any
earlier museum world). Other modes:

    python scripts/build_museum_full.py --pack-only --output .local/experimental-map/<new-dir>   # data pack only
    python scripts/build_museum_full.py --seed-level <level.dat> --output .local/experimental-map/<new-dir>

No Java compilation and no UI automation. An explicit output directory must be a new directory below
``.local/experimental-map`` (or ``.local/smoke`` for ``--pack-only``). Fields are in museum_fields.py, scenarios in
museum_scenarios.py, and spawn vocabulary in museum_dsl.py.
"""
from pathlib import Path
import argparse
import gzip
import hashlib
import json
import math
import re
import shutil
import sys
import time
import zipfile

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
sys.path.insert(0, str(HERE))
# The bundled nbtlib lives in the main checkout's .local/setup/python; worktrees (.worktrees/<name>) and the smoke baseline trees
# (.local/smoke/baseline/<tree>) sit below it, so take the nearest ancestor that has it.
for _base in (ROOT, *ROOT.parents):
    if (_base / '.local/setup/python').is_dir():
        sys.path.insert(0, str(_base / '.local/setup/python'))
        break
from museum_actions import ACTION_IDS  # noqa: E402
from museum_dsl import _text, _q, OBJ, HOLD_TICKS  # noqa: E402
COUNTDOWN_STEP = 20                      # ticks per digit of the start countdown 3-2-1
COUNTDOWN_TICKS = 3 * COUNTDOWN_STEP     # the digits end with the release; the lead-in before '3' is the rest of HOLD_TICKS (teleport and chunk load)
assert HOLD_TICKS > COUNTDOWN_TICKS
from museum_fields import FIELDS, BY_ID, GROUPS, GROUND, FEET, big_fill  # noqa: E402
import museum_scenarios  # noqa: E402

NS = 'mcylab'
JUMP_OBJ = 'mcylab_jump'
STEPS_OBJ = 'mcylab_steps'   # per player: which group of the current scene's steps is said next
WORLD = 'MCyukkuri-Museum'
SPAWN = (0, FEET, 36, 180)
LOBBY = (-42, -36, 42, 42)            # x1, z1, x2, z2 of the lobby plaza
WILD_SEED = 2026                      # fixed seed for mcylab:wild and mcylab:wild_source
HUMAN_SCENES = ROOT / 'src/main/java/io/github/longshou/mcyukkuri/human/HumanScenes.java'
STAGING = (ROOT / '.local/experimental-map')
ENV_TIME = {'noon': 'noon', 'morning': '1000', 'dawn': '100', 'dusk': '12500', 'night': 'midnight'}
SPEEDS = (('1x', 20), ('3x', 60), ('5x', 100), ('10x', 200), ('20x', 400))
SPRINTS = (1200, 6000, 24000)

# Scene late lines may schedule a global time or weather change (night_sleep schedules util/time_dawn). Every scene
# start cancels these, so a change a previous scene scheduled cannot fire inside the next scene's window.
TIME_UTILITIES = (('dawn', 'time set 100', '清晨'), ('noon', 'time set noon', '正午'),
                  ('dusk', 'time set 12500', '黄昏'), ('night', 'time set midnight', '夜晚'))
WEATHER_UTILITIES = (('clear', 'weather clear', '晴'), ('rain', 'weather rain 1000000', '雨（寒冷群系下雪）'),
                     ('thunder', 'weather thunder 1000000', '雷暴'))
UTIL_TIMERS = tuple(f'util/time_{tag}' for tag, _, _ in TIME_UTILITIES) + tuple(f'util/weather_{tag}' for tag, _, _ in WEATHER_UTILITIES)


def js(value):
    return json.dumps(value, ensure_ascii=False, separators=(',', ':'))


def rect_chunks(rect):
    x1, z1, x2, z2 = rect
    return {(x, z) for x in range(x1 // 16 * 16, x2 // 16 * 16 + 1, 16) for z in range(z1 // 16 * 16, z2 // 16 * 16 + 1, 16)}


def human_build_kinds(source):
    """``yukkuri human build`` kind -> (template size, entrance x inside the template), taken from the command's own Java enum
    (``HumanScenes.Kind``) and from the shipped template, so the museum and the game cannot disagree about a footprint."""
    body = source[source.index('enum Kind {'):]
    body = body[:body.index(';')]
    import nbtlib
    kinds = {}
    for name, template, entrance in re.findall(r'(\w+)\("(\w+)", (\d+)\)', body):
        with gzip.open(ROOT / f'src/main/resources/data/mcyukkuri/structure/{template}.nbt') as handle:
            size = [int(value) for value in nbtlib.File.parse(handle)['size']]
        kinds[name.lower()] = (tuple(size), int(entrance))
    return kinds


def human_build_rect(template, entrance, front):
    """World (x1, z1, x2, z2) that one build fills: the template turned so its door on the low-z street side faces ``front``, with
    ``entrance`` the street cell in front of that door (the rotation and the placement of ``HumanScenes.place``)."""
    (width, _, depth), entrance_x = template
    step = ('north', 'east', 'south', 'west').index(front)
    turn = lambda x, z: ((x, z), (-z, x), (-x, -z), (z, -x))[step]
    door_x, door_z = turn(entrance_x, 0)
    corners = [turn(x, z) for x in (0, width - 1) for z in (0, depth - 1)]
    x, z = entrance[0] - door_x, entrance[2] - door_z
    return (x + min(c[0] for c in corners), z + min(c[1] for c in corners),
            x + max(c[0] for c in corners), z + max(c[1] for c in corners))


def field_mark(f):
    """Stable name of the field's UUID history (registered by util/tag_fields)."""
    return f'fld_{f.id}'


def near_field(f, radius=110):
    return f'@a[x={f.cx},y={FEET},z={f.cz},distance=..{radius}]'


def env_commands(env):
    weather = {'rain': 'weather rain 1000000', 'thunder': 'weather thunder 1000000'}.get(env.get('weather'), 'weather clear')
    return [f'time set {ENV_TIME[env.get("time", "noon")]}', weather]


# ============================================================================== layout
def validate():
    ids = set()
    for scenario in museum_scenarios.S:
        assert scenario.id not in ids, scenario.id
        ids.add(scenario.id)
        assert scenario.field in BY_ID, scenario.id
    validate_builds()


def validate_builds():
    """Keep buildings and their leveling inside the field clear box."""
    source = HUMAN_SCENES.read_text(encoding='utf-8')
    kinds = human_build_kinds(source)
    level_margin = int(re.search(r'\bLEVEL_MARGIN = (\d+);', source)[1])
    level_depth = int(re.search(r'\bLEVEL_DEPTH = (\d+);', source)[1])
    for scenario in museum_scenarios.S:
        field = BY_ID[scenario.field]
        x1, y1, z1, x2, y2, z2 = field.clear_box()
        for line in [*scenario.lines, *(item if isinstance(item, str) else item.command for item in scenario.late)]:
            found = re.fullmatch(r'yukkuri human build (\w+) (\S+) (\S+) (\S+)(?: (north|east|south|west)(?: (true|false))?)?', line)
            if not found:
                continue
            kind, x, y, z, front, clear = found.groups()
            ax, az = scenario.anchor
            entrance = tuple(math.floor(base + float(coord[1:] or 0)) if coord.startswith('~') else int(coord)
                             for coord, base in zip((x, y, z), (ax, FEET, az)))
            rect = human_build_rect(kinds[kind], entrance, front or 'north')
            margin = 0 if clear == 'false' else level_margin
            leveled = (rect[0] - margin, rect[1] - margin, rect[2] + margin, rect[3] + margin)
            ground = entrance[1] - 1
            height = kinds[kind][0][1]
            low = ground if clear == 'false' else ground - level_depth
            high = ground + height - 1
            what = f'scenario {scenario.id}: the {kind} at x{rect[0]}..{rect[2]} y{ground}..{high} z{rect[1]}..{rect[3]}'
            assert (x1 <= leveled[0] and leveled[2] <= x2 and y1 <= low and high <= y2
                    and z1 <= leveled[1] and leveled[3] <= z2), f'{what} or its leveling leaves the {field.id} clear box'


# ============================================================================== guide book
def _book_page(heading, body):
    return _q(js({'text': '', 'extra': [
        {'text': heading + '\n\n', 'bold': True, 'color': 'dark_blue'},
        {'text': body, 'color': 'black'},
    ]}))


def book_command():
    pages = [
        _book_page('菜单', '按 M 打开菜单：\n\n去各个地方、\n回大厅、重开、\n调时间都在这里。'),
        _book_page('记下问题', '按 J：\n\n看到不对的\n就记一句，\n会自动截图。'),
        _book_page('互动', '空手右键：\n打招呼（远了喊）\n\n拿食物右键：喂\n\n对准它按 R：\n摸摸和更多动作'),
    ]
    items = ','.join(pages)
    return 'give @s minecraft:written_book[minecraft:written_book_content={title:"油库里试玩场导览",author:"MCyukkuri",pages:[' + items + ']}]'


# ============================================================================== datapack
def probe_lines(all_lines):
    """Commands, blocks and entities that the running mod must know. Each group is its own function: when the running mod
    is older than this pack, a function that mentions an unknown command or block fails to load, and the load function
    reports exactly that instead of letting parts of the map silently go missing."""
    shapes, blocks, items, entities = set(), set(), set(), set()
    for line in all_lines:
        for m in re.finditer(r'(?<![\w:"/.#])yukkuri ([a-z_]+)(?: ([a-z_]+))?', line):
            head, second = m.group(1), m.group(2)
            if head in ('scenario', 'settlement', 'museum'):
                shapes.add(f'{head} {second}')
            elif head in ('clear', 'observe', 'action', 'speed', 'relay', 'body'):
                shapes.add(head)
        for m in re.finditer(r'(?:setblock|fill) [^\n]*? (mcyukkuri:[a-z_]+)', line):
            blocks.add(m.group(1))
        for m in re.finditer(r'give @s (mcyukkuri:[a-z_]+)', line):
            items.add(m.group(1))
        for m in re.finditer(r'summon (mcyukkuri:[a-z_]+)', line):
            entities.add(m.group(1))
    return shapes, sorted(blocks), sorted(items), sorted(entities)


PROBE_COMMANDS = {
    'museum menu_seed': 'yukkuri museum menu_seed probe meadow',
    'scenario summon': 'yukkuri scenario summon "reimu,marisa" ~ ~ ~ {UUID:[I;0,0,0,1]}',
    'scenario vary': 'yukkuri scenario vary @s {boldness:[40,60]}',
    'scenario wound': 'yukkuri scenario wound @s', 'scenario bond': 'yukkuri scenario bond @s @s', 'scenario relate': 'yukkuri scenario relate @s @s -40', 'scenario tidy_box': 'yukkuri scenario tidy_box @s ~ ~ ~', 'scenario mate': 'yukkuri scenario mate @s @s', 'scenario kin': 'yukkuri scenario kin @s @s false',
    'scenario push': 'yukkuri scenario push @s 0.5 0', 'scenario tool_click': 'yukkuri scenario tool_click @s pin',
    'scenario tool_operator': 'yukkuri scenario tool_operator leave',
    'scenario grow': 'yukkuri scenario grow @s 0', 'scenario lefts': 'yukkuri scenario lefts @s @s 0', 'scenario hold': 'yukkuri scenario hold @s on',
    'scenario aftermath': 'yukkuri scenario aftermath @s @s', 'scenario look_around': 'yukkuri scenario look_around @s',
    'scenario sumo': 'yukkuri scenario sumo @s @s', 'scenario badge': 'yukkuri scenario badge @s silver true', 'scenario stud': 'yukkuri scenario stud @s @s',
    'scenario home': 'yukkuri scenario home @s 0 0 0', 'scenario burrow': 'yukkuri scenario burrow 0 64 0 south 5', 'scenario twigs': 'yukkuri scenario twigs @s 2', 'scenario collapse': 'yukkuri scenario collapse @s', 'scenario birth': 'yukkuri scenario birth @s @s natural',
    'scenario pending': 'yukkuri scenario pending @s @s', 'scenario date': 'yukkuri scenario date @s @s',
    'scenario forage_out': 'yukkuri scenario forage_out @s',
    'scenario community': 'yukkuri scenario community @s @e',
    'scenario eggs': 'yukkuri scenario eggs @s @s',
    'scenario afloat': 'yukkuri scenario afloat @s 0 0 0 true', 'scenario spawn': 'yukkuri scenario spawn 0 0 0 1',
    'scenario independence': 'yukkuri scenario independence @s @s 0 0 0', 'clear': 'yukkuri clear 0 0 0 0 0 0 fld_probe',
    'observe': 'yukkuri observe on', 'action': 'yukkuri action @s idle',
    'settlement spawn': 'yukkuri settlement spawn band 0 0 0',
    'settlement site': 'yukkuri settlement site vacant village 0 0 0',
    'settlement migrate': 'yukkuri settlement migrate', 'settlement slave': 'yukkuri settlement slave @s', 'settlement rules': 'yukkuri settlement rules', 'body': 'yukkuri body rot @s 0',
    'speed': 'yukkuri speed rate 20', 'relay': 'yukkuri relay yukkuri status @s'}


def village_controls(fn, guarded, f):
    x1, z1, x2, z2 = f.rect()
    rows_per_range = 256 // (x2 // 16 - x1 // 16 + 1)  # Vanilla's per-command chunk limit.
    last_row = z2 // 16
    ranges = [f'{x1} {16 * row} {x2} {16 * min(row + rows_per_range - 1, last_row)}'
              for row in range(z1 // 16, last_row + 1, rows_per_range)]
    finish = 'village/finish'
    fn('village/load', [*(f'execute in minecraft:overworld run forceload add {area}' for area in ranges),
                        f'schedule function {NS}:{finish} 1t replace'])
    fn('village/cancel', [f'schedule clear {NS}:{finish}', f'scoreboard players reset #village_job {OBJ}'])
    # A museum-wide clear already owns these tickets and will reset this plot too.
    fn('field/village/clear', [f'execute unless score #clearing {OBJ} matches 1 run function {NS}:village/request_clear'])
    fn('village/request_clear', [f'scoreboard players set #village_job {OBJ} 0', f'function {NS}:village/load'])
    notice_radius = math.ceil(math.hypot(f.cx - x1, f.cz - z1))
    fn('village/clear_loaded', [f'function {NS}:field/village/reset', f'function {NS}:village/biome_plains',
                                f'tellraw {near_field(f, notice_radius)} ' + _text('村庄城镇：已恢复为平地。', 'green')])

    available = [
        f'execute if score #clearing {OBJ} matches 1 run return run tellraw @s ' + _text('全部清场正在进行。', 'yellow'),
        f'execute unless score #ready {OBJ} matches 1 run return run tellraw @s ' + _text('试玩场尚未就绪。', 'yellow'),
        f'execute if score #village_job {OBJ} matches 0..1 run return run tellraw @s ' + _text('正在布置村庄场地。', 'yellow'),
    ]
    # Scheduled functions lose the initiating player. Only this request's player gets the view teleport.
    fn('village/request_place', [f'scoreboard players add #village_request {OBJ} 1',
                                 f'scoreboard players operation @s {OBJ} = #village_request {OBJ}',
                                 f'scoreboard players set #village_job {OBJ} 1',
                                 'tellraw @s ' + _text('正在生成村庄……', 'aqua'), f'function {NS}:village/load'])
    place = [f'function {NS}:field/village/reset', f'scoreboard players set #village_placed {OBJ} 0']
    for i, (style, biome, _) in enumerate(f.styles):
        select = f'village/select_{style}'
        fn(select, available + [f'scoreboard players set #village_style {OBJ} {i}', f'scoreboard players set #village_layout {OBJ} 0',
                                f'function {NS}:village/request_place'])
        fn(f'village/biome_{style}', f.biome_commands(biome))
        condition = f'execute if score #village_style {OBJ} matches {i}'
        place.append(f'{condition} run function {NS}:village/biome_{style}')
        for layout, (x, z) in enumerate(f.origins):
            place.append(f'{condition} if score #village_layout {OBJ} matches {layout} store success score #village_placed {OBJ}'
                         f' run place structure minecraft:village_{style} {x} {FEET} {z}')
    fn('village/next', available + [
        f'execute unless score #village_style {OBJ} matches 0..{len(f.styles) - 1} run return run tellraw @s '
        + _text('请先选择村庄类型。', 'yellow'),
        f'scoreboard players add #village_layout {OBJ} 1',
        f'execute if score #village_layout {OBJ} matches {len(f.origins)} run scoreboard players set #village_layout {OBJ} 0',
        f'function {NS}:village/request_place',
    ])
    fn('village/place', place)
    fn('village/arrival', [f'execute positioned {f.cx + .5} {FEET} {f.cz + 45.5} positioned over motion_blocking_no_leaves run tp @s ~ ~ ~ 180 12',
                           f'execute if score #village_placed {OBJ} matches 1 run tellraw @s ' + _text('村庄已生成。', 'green'),
                           f'execute if score #village_placed {OBJ} matches 0 run tellraw @s ' + _text('村庄生成失败。', 'red')])
    fn(finish, guarded(finish, rect_chunks(f.rect()), [
        f'execute if score #village_job {OBJ} matches 0 run function {NS}:village/clear_loaded',
        f'execute if score #village_job {OBJ} matches 1 run function {NS}:village/place',
        f'execute if score #village_job {OBJ} matches 1 as @a if score @s {OBJ} = #village_request {OBJ} run function {NS}:village/arrival',
        *(f'forceload remove {area}' for area in ranges),
        f'scoreboard players reset #village_job {OBJ}',
    ]))


def _find_client_extra_jar():
    props = (ROOT / 'gradle.properties').read_text(encoding='utf-8')
    neo = re.search(r'^neo_version=(\S+)', props, re.M).group(1)
    name = f'neoforge-{neo}-client-extra-aka-minecraft-resources.jar'
    from headless_server import git_common_root
    checked = []
    for base in (ROOT, *ROOT.parents, git_common_root(ROOT)):
        if base in checked:
            continue
        checked.append(base)
        candidate = base / 'build/moddev/artifacts' / name
        if candidate.is_file():
            return candidate
    common = git_common_root(ROOT)
    config_path = common / '.local/experimental-map/museum-runtime.json'
    if config_path.is_file():
        runtime = common / json.loads(config_path.read_text(encoding='utf-8-sig'))['runtime']
        for list_name in ('clientRunClasspath.txt', 'clientLegacyClasspath.txt'):
            list_path = runtime / list_name
            if not list_path.is_file():
                continue
            for entry in re.split(r'[;\n:]' if sys.platform != 'win32' else r'[;\n]', list_path.read_text(encoding='utf-8')):
                path = Path(entry.strip())
                if path.name == name and path.is_file():
                    return path
    raise FileNotFoundError(f'Missing {name} under build/moddev/artifacts (checked {[str(b) for b in checked]})')


def write_wild_dimensions(pack_root):
    """Write the paired vanilla-noise dimensions (mob generation off): live mcylab:wild and read-only mcylab:wild_source."""
    with zipfile.ZipFile(_find_client_extra_jar()) as jar:
        noise = json.loads(jar.read('data/minecraft/worldgen/noise_settings/overworld.json'))
    noise['disable_mob_generation'] = True
    stem = {'type': 'minecraft:overworld',
            'generator': {'type': 'minecraft:noise', 'settings': f'{NS}:wild',
                          'biome_source': {'type': 'minecraft:multi_noise', 'preset': 'minecraft:overworld'}}}
    files = {
        f'data/{NS}/worldgen/noise_settings/wild.json': noise,
        f'data/{NS}/dimension/wild.json': stem,
        f'data/{NS}/dimension/wild_source.json': stem,
    }
    for rel, value in files.items():
        path = pack_root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(js(value), encoding='utf-8')


def build_pack(world):
    root = world / 'datapacks' / 'mcylab'
    functions = root / 'data' / NS / 'function'
    names, texts = [], {}

    def fn(name, lines):
        assert name not in names, name
        assert len(lines) <= 20000, (name, len(lines))
        names.append(name)
        texts[name] = list(lines)
        path = functions / (name + '.mcfunction')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('\n'.join(lines) + '\n', encoding='utf-8')

    def guarded(name, chunks, lines, checks=()):
        """A build step runs only when every chunk it touches is loaded; otherwise it asks to be run again in a second."""
        if not checks:
            checks = (('minecraft:overworld', chunks, FEET),)
        return [f'execute in {dim} unless loaded {x + 8} {y} {z + 8} run return run schedule function {NS}:{name} 1s replace'
                for dim, group, y in checks for x, z in sorted(group)] + lines

    root.mkdir(parents=True, exist_ok=True)
    (root / 'pack.mcmeta').write_text(js({'pack': {'pack_format': 48, 'description': '油库里试玩场'}}), encoding='utf-8')
    write_wild_dimensions(root)
    for kind in ('load', 'tick'):
        p = root / 'data/minecraft/tags/function' / f'{kind}.json'
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(js({'values': [f'{NS}:{kind}']}), encoding='utf-8')
    types = root / 'data' / NS / 'tags/entity_type/yukkuri.json'
    types.parent.mkdir(parents=True, exist_ok=True)
    types.write_text(js({'values': [f'mcyukkuri:{k}' for k in ('reimu', 'marisa', 'chen', 'alice', 'patchouli', 'remilia', 'flandre', 'myon', 'house_reimu', 'house_marisa')]}),
                     encoding='utf-8')

    # ---------------------------------------------------------------- field and scenario functions (collected first, probed below)
    fn('menu/ready', ['return 1'])
    # Random tick speed is a world rule, so switching any field cancels pending changes as well as resetting its value.
    random_tick_windows = {s.id: s.env['random_tick_window'] for s in museum_scenarios.S if 'random_tick_window' in s.env}
    cancel_random_ticks = [f'schedule clear {NS}:scn/{sid}_random_ticks_{phase}'
                           for sid in random_tick_windows for phase in ('start', 'end')]
    spawn_windows = {s.id: s.env['spawn_window'] for s in museum_scenarios.S if 'spawn_window' in s.env}
    reset_spawning = ['gamerule doMobSpawning false', *(f'schedule clear {NS}:scn/{sid}_spawning_{phase}'
                      for sid in spawn_windows for phase in ('start', 'end'))]
    # Pending late commands and retries of every scene end on any scene start (its field's clear), not only those of the field being
    # cleared: a retry chain left running in another field can fire inside the next scene (e.g. a pond strike scheduling a weather
    # clear for a different scene). Holds, go and smoke commands stay with the field they were started in; the global weather and
    # time timers are cancelled with them.
    cancel_late = []
    for scenario in museum_scenarios.S:
        if scenario.late:
            cancel_late.append(f'schedule clear {NS}:scn/{scenario.id}_late')
            for ri, retry in enumerate(r for r in scenario.late if not isinstance(r, str)):
                cancel_late += [f'schedule clear {NS}:scn/{scenario.id}_retry{ri}_{k}' for k in range(retry.tries)]
    # Life-area ambient weather loops (deterministic from WILD_SEED; smoke runs clear weather/<id>_0 to use --seed or --dry).
    life_weather = {s.id: museum_scenarios.weather_schedule(WILD_SEED, 48000, s.id)
                    for s in museum_scenarios.S if s.life_area}
    cancel_weather = [f'schedule clear {NS}:weather/{sid}_{k}'
                      for sid, events in life_weather.items() for k in range(len(events))]
    for sid, events in life_weather.items():
        for k, (tick, cmd) in enumerate(events):
            nxt_k = (k + 1) % len(events)
            nxt_tick = events[nxt_k][0]
            delay = nxt_tick - tick if nxt_k > k else (48000 - tick + nxt_tick)
            fn(f'weather/{sid}_{k}', [cmd, f'schedule function {NS}:weather/{sid}_{nxt_k} {max(1, delay)}t replace'])
    for f in FIELDS:
        fn(f'field/{f.id}/terrain', f.terrain())
        bx1, by1, bz1, bx2, by2, bz2 = f.clear_box()
        cancel = []
        for scenario in f.scenarios:
            cancel += [f'schedule clear {NS}:smoke/{scenario.id}/{i}'
                       for i, _ in enumerate((scenario.smoke or {}).get('commands', ()))]
            if not scenario.life_area:
                cancel += [f'schedule clear {NS}:scn/{scenario.id}_{step}' for step in ('hold3', 'hold2', 'hold1', 'go')]
        # Java retains every UUID that visited the field, even after capture, death or unloading.
        clear_entities = f'execute in {f.dimension} run yukkuri clear {bx1} {by1} {bz1} {bx2} {by2} {bz2} {field_mark(f)}'
        cancel_timers = [f'schedule clear {NS}:{name}' for name in UTIL_TIMERS] + cancel_weather
        sweep = [f'function {NS}:util/speed_1x', 'gamerule randomTickSpeed 3', 'gamerule doDaylightCycle false', 'gamerule doWeatherCycle false'] + cancel_random_ticks + reset_spawning + cancel + cancel_late + cancel_timers + [clear_entities,
                 f'execute in {f.dimension} run function {NS}:field/{f.id}/terrain',
                 f'execute in {f.dimension} run yukkuri clear {bx1} {by1} {bz1} {bx2} {by2} {bz2}']  # Remove drops from rebuilt containers without resetting twice.
        if f.id == 'village':
            fn('field/village/reset', sweep)
            village_controls(fn, guarded, f)
            fn('menu/field/village/clear', [f'function {NS}:field/village/clear'])
            continue
        fn(f'field/{f.id}/clear', sweep + [f'execute in {f.dimension} run tellraw {near_field(f)} ' + _text(f'{f.title}：已清空（本场地所有油库里、遗骸、放下的帽子、掉落物和走出场地的个体，家族与认知等记录，地形已恢复）。', 'green')])
        fn(f'read/{f.id}/lead', [f'execute in {f.dimension} positioned {f.cx} {f.base_y} {f.cz} run yukkuri readout yukkuri status @e[tag=scn_lead,limit=1,sort=nearest,distance=..140] raw'])
    start_guards = [
        f'execute if score #clearing {OBJ} matches 1 run return run tellraw @s ' + _text('全部清场正在进行，结束后可启动场景。', 'yellow'),
        f'execute unless score #ready {OBJ} matches 1 run return run tellraw @s ' + _text('试玩场尚未就绪，布置完成后可启动场景。', 'yellow'),
    ]
    for s in museum_scenarios.S:
        f = BY_ID[s.field]
        ax, az = s.anchor
        body = s.body()
        bx1, by1, bz1, bx2, by2, bz2 = f.clear_box()
        bounds = ','.join(str(value) for value in (bx1, by1, bz1, bx2, by2, bz2))
        body.insert(0, f'yukkuri status trace window {s.id} {f.id} {bounds}')
        if s.id in museum_scenarios.SHOP_ACCESS:
            dx, dz = museum_scenarios.SHOP_ACCESS[s.id]
            body.append(f'summon minecraft:marker ~{dx} ~2 ~{dz} {{Tags:["mcylab_shop_access"]}}')
        if s.late:
            late_lines = [f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 run {line}' for line in s.late if isinstance(line, str)]
            for ri, retry in enumerate(r for r in s.late if not isinstance(r, str)):
                # a command the game may refuse for a while: attempt it every few ticks, only once its guard matches, a bounded number of times
                base = f'scn/{s.id}_retry{ri}'
                late_lines.append(f'schedule function {NS}:{base}_0 {retry.first}t replace')
                # store-success instead of `return run`: a forking command (`execute as @e[...] run ...`) must run every branch
                # Reset first because an execute whose conditions match nothing can leave the score unwritten.
                fn(f'{base}_try', [f'scoreboard players set #retry {OBJ} 0',
                                   f'execute store success score #retry {OBJ} run {retry.command}',
                                   f'return run scoreboard players get #retry {OBJ}'])
                for k in range(retry.tries):
                    nxt = f'schedule function {NS}:{base}_{k + 1} %dt replace' if k + 1 < retry.tries else ''
                    fn(f'{base}_{k}', ([f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 unless entity {retry.guard} run ' + nxt % 20,
                                        f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 if entity {retry.guard} unless function {NS}:{base}_try run ' + nxt % retry.every]
                                       if nxt else [f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 if entity {retry.guard} run function {NS}:{base}_try']))
            fn(f'scn/{s.id}_late', late_lines)
        fn(f'scn/{s.id}', body)
        said = s.intro()
        if len(said) > 1:
            for i, lines in enumerate(said):
                fn(f'steps/{s.id}_{i}', [f'scoreboard players set @s {STEPS_OBJ} {(i + 1) % len(said)}', *lines])
            said = [[f'execute if score @s {STEPS_OBJ} matches {i} run return run function {NS}:steps/{s.id}_{i}' for i in range(1, len(said))]
                    + [f'function {NS}:steps/{s.id}_0']]
        fn(f'steps/{s.id}', said[0])
        clear_fn = f'field/{f.id}/clear_{s.sub}' if s.sub else f'field/{f.id}/clear'
        start = start_guards + [
            'tellraw @s ' + _text(f'正在准备场景：{s.label}', 'aqua'),
            f'function {NS}:{clear_fn}',
            f'function {NS}:view/{s.id}',  # Bring the player first: what the scene says goes to whoever is near it.
        ] + env_commands(s.env)
        start.append(f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 run function {NS}:scn/{s.id}')
        # Start hold: the mobs just summoned wait (NoAI, still falling and landing) while the player arrives and reads 3-2-1; the release
        # then starts the scene's late lines, retries and timed rules, so all of them count from the moment the player is in position.
        # A mob the scene made NoAI on purpose is skipped by the command and stays as authored.
        # Every mob of the field, whoever created it (scene summons, shop staff and stock, template residents); the command skips non-mobs and NoAI ones.
        # A scene that must open on a start already under way (a body sitting, resting) tags that body scn_free, so it keeps its AI through the countdown.
        # The release selects by tag, not by box: a held body that physics pushed out of the box is still released.
        held = f'@e[type=!player,tag=!scn_free,x={bx1},y={by1},z={bz1},dx={bx2 - bx1},dy={by2 - by1},dz={bz2 - bz1}]'
        release = [f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 run {line}' for line in s.release_lines]
        if s.late:
            release.append(f'schedule function {NS}:scn/{s.id}_late 40t replace')
        for windows, base, phase in ((random_tick_windows, 'random_ticks', 'start'), (spawn_windows, 'spawning', 'start')):
            if s.id in windows:
                release.append(f'schedule function {NS}:scn/{s.id}_{base}_{phase} {windows[s.id][0]}t replace')
        if s.life_area:
            wx_start = [f'schedule function {NS}:weather/{s.id}_0 {life_weather[s.id][0][0]}t replace'] if life_weather.get(s.id) else []
            start += ['gamerule doDaylightCycle true', 'gamerule doWeatherCycle true'] + wx_start + release
        else:
            near = f'execute positioned {ax}.0 {FEET} {az}.0 run title @a[distance=..80] actionbar '
            fn(f'scn/{s.id}_go', [f'yukkuri scenario hold @e[tag=scn_hold] off', near + _text('')] + release)
            for count in (3, 2, 1):  # one digit per COUNTDOWN_STEP ticks; the last digit is followed by the release
                nxt = f'scn/{s.id}_hold{count - 1}' if count > 1 else f'scn/{s.id}_go'
                fn(f'scn/{s.id}_hold{count}', [near + _text(f'{count}', 'yellow'), f'schedule function {NS}:{nxt} {COUNTDOWN_STEP}t replace'])
            start += [f'execute in {f.dimension} run yukkuri scenario hold {held} on', f'schedule function {NS}:scn/{s.id}_hold3 {HOLD_TICKS - COUNTDOWN_TICKS}t replace']
        if s.id in random_tick_windows:
            first, duration, speed = random_tick_windows[s.id]
            base = f'scn/{s.id}_random_ticks'
            fn(f'{base}_start', [f'gamerule randomTickSpeed {speed}', f'schedule function {NS}:{base}_end {duration}t replace'])
            fn(f'{base}_end', ['gamerule randomTickSpeed 3'])
        if s.id in spawn_windows:
            first, duration = spawn_windows[s.id]
            base = f'scn/{s.id}_spawning'
            fn(f'{base}_start', ['gamerule mobGriefing true', 'gamerule doMobSpawning true',
                                 f'schedule function {NS}:{base}_end {duration}t replace'])
            fn(f'{base}_end', ['gamerule doMobSpawning false'])
        vdx, vdz = s.vantage[:2]
        # Two-value views stand north of the anchor and look south. Explicit views keep their signed offset.
        yaw = s.vantage[2] if len(s.vantage) > 2 else 0
        if len(s.vantage) == 2:
            vdz = -abs(vdz)
        pitch = s.vantage[3] if len(s.vantage) > 3 else 20
        place = f'{ax + vdx + .5} {f.base_y} {az + vdz + .5} positioned over motion_blocking_no_leaves'
        if len(s.vantage) > 4:  # An authored indoor floor lies below the naturally highest surface.
            place = f'{ax + vdx + .5} {f.base_y + s.vantage[4]} {az + vdz + .5}'
        fn(f'view/{s.id}', [f'execute in {f.dimension} positioned {place} run tp @s ~ ~ ~ {yaw} {pitch}'])
        start += [f'scoreboard players reset @s {STEPS_OBJ}', f'function {NS}:steps/{s.id}', f'function {NS}:view/{s.id}']
        fn(f'start/{s.id}', start)
        for i, (caption, command) in enumerate(s.reads):
            # Manual /function diagnostics keep the original anchor and executing player.
            fn(f'read/{s.id}_{i}', [f'execute in {f.dimension} positioned {ax}.0 {f.base_y} {az}.0 run yukkuri readout {command}'])

    # A field's jump and remote clear share one load and release. Each visitor's score keeps their latest scene choice.
    jump_numbers = {s.id: n for n, s in enumerate(museum_scenarios.S, 1)}
    field_jobs = []
    for f in FIELDS:
        if f.id == 'village':
            continue
        rect = f.rect()
        chunks = rect_chunks(rect)
        assert len(chunks) <= 256, (f.id, len(chunks))
        area = ' '.join(map(str, rect))
        dispatcher = f'jump/field_{f.id}'
        clear_flag = f'#clear_{f.id}'
        field_jobs.append((dispatcher, clear_flag))
        load = [f'execute in {f.dimension} run forceload add {area}']
        checks = [(f.dimension, chunks, f.base_y)]
        releases = [f'execute in {f.dimension} run forceload remove {area}']
        if f.source_dimension:
            src_area = ' '.join(map(str, f.source_rect()))
            load.append(f'execute in {f.source_dimension} run forceload add {src_area}')
            checks.append((f.source_dimension, f.source_chunks(), f.base_y))
            releases.append(f'execute in {f.source_dimension} run forceload remove {src_area}')
        load.append(f'schedule function {NS}:{dispatcher} 1t replace')
        fn(f'menu/field/{f.id}/clear', start_guards + [
            f'scoreboard players set {clear_flag} {OBJ} 1',
            'tellraw @s ' + _text(f'{f.title}：正在清场……', 'yellow'),
        ] + load)
        choices = [f'execute if score {clear_flag} {OBJ} matches 1 run function {NS}:field/{f.id}/clear',
                   f'scoreboard players reset {clear_flag} {OBJ}']
        for s in f.scenarios:
            n = jump_numbers[s.id]
            fn(f'jump/{s.id}', start_guards + [
                f'scoreboard players set @s {JUMP_OBJ} {n}',
            ] + load)
            fn(f'jump/{s.id}_go', [f'scoreboard players reset @s {JUMP_OBJ}',
                                  f'yukkuri museum menu_seed {s.id} {f.id}', f'function {NS}:start/{s.id}'])
            choices.append(f'execute as @a[scores={{{JUMP_OBJ}={n}}}] at @s in {f.dimension} run function {NS}:jump/{s.id}_go')
            fn(f'num/{s.number.lower().replace("-", "")}', [f'function {NS}:jump/{s.id}'])
        fn(dispatcher, guarded(dispatcher, chunks, choices + releases, checks=checks))

    # Run the same two-click comparison with the player standing on the front ledge.
    sanction = next(s for s in museum_scenarios.S if s.id == 'punishment')
    sx, sz = sanction.anchor
    fn('extra/punishment_hit', [
        f'execute positioned {sx + .5} {FEET + 2.5} {sz - .5} unless entity @s[type=minecraft:player,gamemode=!spectator,distance=..1] run return 0',
        *museum_scenarios._punishment_press,
        'tellraw @s ' + museum_scenarios._punishment_click,
    ])

    # Field utilities.
    house = BY_ID['house']
    hx, hz = house.anchor
    for name, sleeps in (('house_activity', 'false'), ('house_sleepover', 'true')):
        # a house yukkuri only moves in while mob spawning is on (HouseholdEcology.enabled); the museum keeps it off, so open it for this one call
        fn(f'extra/{name}', [
            f'execute positioned {hx} {FEET} {hz} unless loaded ~ ~ ~ run return run tellraw @s ' + _text('请先启动家油场景。', 'yellow'),
            'gamerule doMobSpawning true',
            f'execute positioned {hx} {FEET} {hz} run yukkuri household activity 24000 {sleeps} true',
            'gamerule doMobSpawning false',
            'tellraw @s ' + _text('已模拟一段人类活动：看屋里落下的絮尘和食屑，随后家油搬入。', 'gold'),
        ])
    for tier in ('visitor', 'member', 'patron'):
        fn(f'extra/shop_{tier}', [
            f'execute at @e[tag=mcylab_shop_access,limit=1] run yukkuri human shop test_membership ~ ~ ~ {tier}',
            'execute unless entity @e[tag=mcylab_shop_access,limit=1] run title @s actionbar ' + _text('请先启动 SP-01、SP-02、SP-03、SP-05、SP-09、SP-10 或 SP-11。', 'yellow'),
        ])

    # ---------------------------------------------------------------- utilities
    for tag_, command, text in TIME_UTILITIES:
        fn(f'util/time_{tag_}', [command, 'tellraw @a ' + _text(f'时间：{text}。', 'gray')])
    for tag_, command, text in WEATHER_UTILITIES:
        fn(f'util/weather_{tag_}', [command, 'tellraw @a ' + _text(f'天气：{text}。', 'gray')])
    # Vanilla /tick needs permission level 3 and functions run at level 2.
    for label, rate in SPEEDS:
        fn(f'util/speed_{label}', [f'yukkuri speed rate {rate}'])
    for ticks_ in SPRINTS:
        fn(f'util/sprint_{ticks_}', [f'yukkuri speed sprint {ticks_}'])
    fn('util/spectator', ['gamemode spectator @s', 'tellraw @s ' + _text('旁观模式：可穿过实体和方块飞行。按 M，在「实用」页切回创造。', 'gray')])
    fn('util/creative', ['gamemode creative @s'])
    fn('util/observe_on', ['yukkuri observe on'])
    fn('util/observe_off', ['yukkuri observe off'])
    # Register every field before scenes run. Java records joins and movement, including objects later unloaded or captured.
    marks = []
    for f in FIELDS:
        bx1, by1, bz1, bx2, by2, bz2 = f.clear_box()
        marks.append(f'execute in {f.dimension} run yukkuri field {bx1} {by1} {bz1} {bx2} {by2} {bz2} {field_mark(f)}')
    fn('util/tag_fields', marks)
    fn('util/lead', ['execute at @s unless entity @e[tag=scn_lead,distance=..250] run return run tellraw @s ' + _text('这个场景没有主角（先生成一个场景）。', 'yellow'),
                     'execute at @s run tp @s @e[tag=scn_lead,distance=..250,limit=1,sort=nearest]'])
    all_checks = [(f.dimension, f.chunks(), f.base_y) for f in FIELDS] + [
        (f.source_dimension, f.source_chunks(), f.base_y) for f in FIELDS if f.source_dimension]
    fn('util/clear_all_do', guarded('util/clear_all_do', rect_chunks(BY_ID['village'].rect()),
       [f'function {NS}:' + ('village/clear_loaded' if f.id == 'village' else f'field/{f.id}/clear') for f in FIELDS] +
       [f'execute in {f.dimension} run forceload remove {x} {z}' for f in FIELDS for x, z in sorted(f.chunks())] +
       [f'execute in {f.source_dimension} run forceload remove {x} {z}' for f in FIELDS if f.source_dimension for x, z in sorted(f.source_chunks())] +
       [f'scoreboard players reset #clearing {OBJ}', 'tellraw @a ' + _text('全部清场完成。', 'green')], checks=all_checks))
    loads = ([f'execute in {f.dimension} run forceload add {x} {z}' for f in FIELDS for x, z in sorted(f.chunks())]
             + [f'execute in {f.source_dimension} run forceload add {x} {z}' for f in FIELDS if f.source_dimension for x, z in sorted(f.source_chunks())])
    fn('util/clear_all', [
        f'execute if score #clearing {OBJ} matches 1 run return run tellraw @a ' + _text('全部清场正在进行。', 'yellow'),
        *reset_spawning,
        f'scoreboard players set #clearing {OBJ} 1',
        f'execute if score #village_job {OBJ} matches 0..1 run function {NS}:village/cancel',
        # Clear-all takes over the force-loaded fields and releases them when it finishes.
        f'scoreboard players reset * {JUMP_OBJ}',
        *(line for dispatcher, flag in field_jobs for line in
          (f'schedule clear {NS}:{dispatcher}', f'scoreboard players reset {flag} {OBJ}')),
        'tellraw @a ' + _text('全部清场：正在加载各场地（约 3 秒）……', 'yellow'),
    ] + loads + [f'schedule function {NS}:util/clear_all_do 3s replace'])
    fn('home', [f'function {NS}:go/lobby'])
    fn('guide', [book_command()])

    # ---------------------------------------------------------------- teleports
    fn('go/lobby', [*reset_spawning, f'execute in minecraft:overworld run tp @s {SPAWN[0] + .5} {SPAWN[1]} {SPAWN[2] + .5} {SPAWN[3]} 0',
                    'tellraw @s ' + _text('大厅：按 M 打开菜单（今天要看的、生活区），或直接点木牌进入生活区；其余场景可用 /yukkuri go <编号>。', 'aqua')])

    # ---------------------------------------------------------------- welcome / waiting / alerts
    fn('waiting', ['tag @s add museum_waiting', 'tellraw @s ' + _text('正在布置试玩场（约 1 分钟），请稍候……完成后自动传送到大厅。', 'yellow')])
    fn('welcome', ['tag @s add museum_visitor', 'gamemode creative @s', f'tp @s {SPAWN[0] + .5} {SPAWN[1]} {SPAWN[2] + .5} {SPAWN[3]} 0', f'function {NS}:guide',
                   'tellraw @s ' + _text('欢迎来到试玩场！按 M 打开菜单：今天要看的、生活区、实用、动作、表情；其余场景输入 /yukkuri go <编号> 直达。', 'aqua'),
                   'tellraw @s ' + js({'translate': 'mark.mcyukkuri.welcome_hint', 'color': 'yellow', 'with': [{'keybind': 'key.mcyukkuri.mark'}]})])
    shapes, blocks, items, entities = probe_lines([line for lines in texts.values() for line in lines])
    probes = {'commands': ['yukkuri clear air 0 64 0 0 64 0'] + [PROBE_COMMANDS[s] for s in sorted(shapes) if s in PROBE_COMMANDS],
              'blocks': [f'setblock 0 -64 0 {b}' for b in blocks], 'items': [f'give @s {i}' for i in items],
              'entities': [f'summon {e} 0 -64 0' for e in entities]}
    missing = shapes - set(PROBE_COMMANDS)
    assert not missing, missing
    labels = {'commands': '命令（scenario、clear、observe、settlement 子命令）', 'blocks': '方块', 'items': '物品', 'entities': '实体'}
    for kind, lines in probes.items():
        # never executed: the condition cannot hold. The point is that the function exists only if every line parses.
        fn(f'probe/{kind}', [f'execute if score #never {OBJ} matches 1 run {line}' for line in lines] + [f'scoreboard players set #probe_{kind} {OBJ} 1'])
    fn('probe', [f'scoreboard players set #probe_{k} {OBJ} 0' for k in probes] + [f'function {NS}:probe/{k}' for k in probes] +
       [f'scoreboard players set #probe {OBJ} 1'] + [f'execute unless score #probe_{k} {OBJ} matches 1 run scoreboard players set #probe {OBJ} 0' for k in probes])
    fn('outdated', ['tag @s add museum_alert', 'title @s times 10 400 30', 'title @s subtitle ' + _text('请更新运行产物（含最新 CI 构建的模组）后重新启动动作博物馆.cmd', 'yellow'),
                    'title @s title ' + _text('运行模组过旧', 'red'),
                    'tellraw @s ' + _text('试玩场没有布置：运行用的模组版本比这个数据包旧，缺少下面列出的命令／方块／物品／实体之一。', 'red')] +
       [f'execute unless score #probe_{k} {OBJ} matches 1 run tellraw @s ' + _text(f'缺失：{labels[k]}。', 'red') for k in probes] +
       ['tellraw @s ' + _text('更新 .local/experimental-map/museum-runtime.json 指向的运行产物（用含 command/Scenario*.java 的 CI 构建）。', 'yellow')])

    # ---------------------------------------------------------------- load / tick / prepare / build
    no_hostile = ('gamerule doInsomnia false', 'gamerule doPatrolSpawning false',
                  'gamerule doWardenSpawning false', 'gamerule doTraderSpawning false', 'difficulty easy')
    fn('load', [*reset_spawning, *no_hostile, 'yukkuri status trace light', f'scoreboard objectives add {OBJ} dummy', f'scoreboard objectives add {JUMP_OBJ} dummy',
                f'scoreboard objectives add {STEPS_OBJ} dummy',
                f'scoreboard players set #probe {OBJ} 0', f'function {NS}:probe',
                f'execute unless score #probe {OBJ} matches 1 run scoreboard players set #ready {OBJ} 0',
                f'execute if score #probe {OBJ} matches 1 unless score #built {OBJ} matches 1 run function {NS}:prepare',
                f'execute if score #probe {OBJ} matches 1 if score #built {OBJ} matches 1 run scoreboard players set #ready {OBJ} 1',
                f'execute if score #probe {OBJ} matches 1 if score #built {OBJ} matches 1 run function {NS}:util/tag_fields'])
    fn('tick', [f'execute unless score #probe {OBJ} matches 1 as @a[tag=!museum_alert] run function {NS}:outdated',
                f'execute if score #probe {OBJ} matches 1 if score #ready {OBJ} matches 1 as @a[tag=!museum_visitor] run function {NS}:welcome',
                f'execute if score #probe {OBJ} matches 1 if score #ready {OBJ} matches 0 as @a[tag=!museum_waiting] run function {NS}:waiting'])
    initial = rect_chunks((LOBBY[0] - 2, LOBBY[1] - 2, LOBBY[2] + 2, LOBBY[3] + 2))
    prepare = [f'scoreboard players set #ready {OBJ} 0'] + [f'forceload add {x} {z}' for x, z in sorted(initial)] + [
        'gamerule doMobSpawning false', *no_hostile, 'gamerule doDaylightCycle false', 'gamerule doWeatherCycle false', 'gamerule keepInventory true',
        'gamerule commandBlockOutput false', 'gamerule sendCommandFeedback false', 'gamerule doFireTick false', 'gamerule spawnRadius 0',
        'gamerule maxCommandChainLength 200000', 'gamerule mobGriefing true', 'time set noon', 'weather clear',
        f'setworldspawn {SPAWN[0]} {SPAWN[1]} {SPAWN[2]} {SPAWN[3]}',
        f'fill {LOBBY[0]} {GROUND} 20 {LOBBY[2]} {GROUND} {LOBBY[3]} minecraft:smooth_quartz',   # the floor around the spawn first, so nobody falls
        f'schedule function {NS}:build/lobby 3s replace']
    fn('prepare', prepare)

    lobby = build_lobby()
    fn('build/lobby', guarded('build/lobby', initial, lobby + [f'schedule function {NS}:build/field_{FIELDS[0].id} 1s replace']))
    built_fields = [f for f in FIELDS if not f.reserved]
    for i, f in enumerate(built_fields):
        chunks = sorted(f.chunks())
        following = f'build/field_{built_fields[i + 1].id}' if i + 1 < len(built_fields) else 'complete'
        load_lines = [f'execute in {f.dimension} run forceload add {x} {z}' for x, z in chunks]
        checks = [(f.dimension, chunks, f.base_y)]
        lines = [] if f.id == 'village' else [f'execute in {f.dimension} run function {NS}:field/{f.id}/terrain'] + f.biome_commands()
        lines += [f'execute in {f.dimension} run forceload remove {x} {z}' for x, z in chunks]
        if f.source_dimension:
            src_chunks = sorted(f.source_chunks())
            load_lines += [f'execute in {f.source_dimension} run forceload add {x} {z}' for x, z in src_chunks]
            checks.append((f.source_dimension, src_chunks, f.base_y))
            lines += [f'execute in {f.source_dimension} run forceload remove {x} {z}' for x, z in src_chunks]
        fn(f'build/field_{f.id}', load_lines + [f'schedule function {NS}:build/field_{f.id}_do 3s replace'])
        fn(f'build/field_{f.id}_do', guarded(f'build/field_{f.id}_do', set(chunks), lines + [f'schedule function {NS}:{following} 1s replace'], checks=checks))
    fn('complete', [f'scoreboard players set #built {OBJ} 1', f'scoreboard players set #ready {OBJ} 1', f'function {NS}:util/tag_fields', 'say MCYMUSEUM_BUILD_COMPLETE',
                    f'schedule function {NS}:release_load 60s replace'])
    fn('release_load', [f'forceload remove {x} {z}' for x, z in sorted(initial)])

    return dict(fields=len(FIELDS), scenarios=len(museum_scenarios.S), functions=len(names)), texts


def _lobby_sign(x, y, z, lines):
    padded = (list(lines) + ['', '', '', ''])[:4]
    msgs = ','.join(_q(js({'text': line})) for line in padded)
    return f'setblock {x} {y} {z} minecraft:oak_wall_sign[facing=south]{{front_text:{{messages:[{msgs}]}},is_waxed:1b}}'


def build_lobby():
    x1, z1, x2, z2 = LOBBY
    by_id = {s.id: s for s in museum_scenarios.S}
    cmds = (big_fill(x1, GROUND + 1, z1, x2, GROUND + 8, z2, 'minecraft:air')
            + big_fill(x1, GROUND, z1, x2, GROUND, z2, 'minecraft:smooth_quartz')
            + [f'setblock {x} {GROUND} {z} minecraft:sea_lantern'
               for x in range(x1 + 4, x2, 8) for z in range(z1 + 4, z2, 8)])
    # West board: 「生活区」 with one sign + direct-jump button per life area.
    cmds += [f'fill -18 {FEET} 29 -1 {FEET + 3} 29 minecraft:oak_planks',
             f'fill -18 {FEET} 29 -1 {FEET} 29 minecraft:chiseled_quartz_block',
             _lobby_sign(-9, FEET + 3, 30, ['生活区', '点击下方按钮', '直接进入'])]
    spots = ((-17, '聚落与独户'), (-14, '林湖水陆邻'), (-11, '村镇公园'), (-8, '河湾孕幼老'), (-5, '族长村庄'), (-2, '雪原越冬'))
    for sid, (bx, note) in zip(museum_scenarios.LIFE_AREAS, spots):
        scene = by_id[sid]
        cmds += [f'setblock {bx} {FEET + 1} 29 minecraft:command_block[facing=north]'
                 f'{{Command:"execute as @p[distance=..16] run function {NS}:jump/{sid}"}}',
                 f'setblock {bx} {FEET + 1} 30 minecraft:oak_button[face=wall,facing=south]',
                 _lobby_sign(bx, FEET + 2, 30, [scene.title, note, scene.number])]
    # East board: 「今天要看的」 pointer to the live M menu and /yukkuri go <number>.
    cmds += [f'fill 3 {FEET} 29 7 {FEET + 3} 29 minecraft:oak_planks',
             f'fill 3 {FEET} 29 7 {FEET} 29 minecraft:chiseled_quartz_block',
             _lobby_sign(5, FEET + 3, 30, ['今天要看的']),
             _lobby_sign(5, FEET + 2, 30, ['按 M 打开菜单', '查看今日待看卡片', '或 /yukkuri go', '输入编号直达场景'])]
    return cmds


def inputs_sha256():
    """Hash of everything that decides what the generated world looks like."""
    h = hashlib.sha256()
    assets = ROOT / 'src/main/resources/assets/mcyukkuri'
    files = (sorted([*HERE.glob('museum_*.py'), *HERE.glob('museum_scenarios_parts/*.py')])
             + [Path(__file__).resolve(), HERE / 'museum_scene_numbers.json', HERE / 'museum_steps.json', ROOT / 'src/main/java/io/github/longshou/mcyukkuri/entity/YukkuriAction.java',
                                                  ROOT / 'src/main/resources/assets/mcyukkuri/dialogue/catalog.json']
             + sorted((assets / 'yukkuri').glob('*.json')) + sorted((assets / 'yukkuri_presentation').glob('*.json'))
             + list(BY_ID['village'].structure_files))
    for path in files:
        h.update(path.name.encode())
        h.update(path.read_bytes().replace(b'\r\n', b'\n'))
    return h.hexdigest()


def find_seed(target):
    """The seed level.dat only supplies world metadata. Copy it once from any earlier museum world."""
    if target.exists():
        return target
    candidates = []
    runtime = STAGING / 'museum-runtime.json'
    if runtime.exists():
        config = json.loads(runtime.read_text(encoding='utf-8'))
        candidates.append(ROOT / config['game'] / 'saves' / config['world'] / 'level.dat')
    candidates += sorted(STAGING.glob('*/saves/*/level.dat'), key=lambda p: p.stat().st_mtime, reverse=True)
    for candidate in candidates:
        if candidate.exists():
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(candidate, target)
            return target
    raise SystemExit(f'No seed level.dat: put any Minecraft 1.21.1 level.dat at {target}')


# The flat generator of the play world and of the headless smoke server (``headless_server.write_props``): one ground in both,
# so every field is flush with the plain wherever it is seen. Bottom layer first, (block, height).
FLAT_LAYERS = (('minecraft:bedrock', 1), ('minecraft:stone', 124), ('minecraft:dirt', 2), ('minecraft:grass_block', 1))


def level_metadata(seed):
    """level.dat metadata of the playground world, derived from any 1.21.1 level.dat (no chunks, entities or players)."""
    import nbtlib as n
    metadata = n.load(seed)
    d = metadata['Data']
    if 'fml' in metadata:  # drop dev-only mods that an older seed world may still list
        metadata['fml']['LoadingModList'] = n.List[n.Compound]([m for m in metadata['fml']['LoadingModList'] if str(m['ModId']) != 'mcyukkuri_p0'])
    for key in ('Player', 'CustomBossEvents'):
        d.pop(key, None)
    d['ScheduledEvents'] = n.List[n.Compound]([])
    d['DragonFight'] = n.Compound({'NeedsStateScanning': n.Byte(1), 'DragonKilled': n.Byte(0), 'PreviouslyKilled': n.Byte(0)})
    for key, value in (('SpawnX', SPAWN[0]), ('SpawnY', SPAWN[1]), ('SpawnZ', SPAWN[2]), ('GameType', 1)):
        d[key] = n.Int(value)
    d['SpawnAngle'] = n.Float(SPAWN[3])
    d['Difficulty'] = n.Byte(1)
    d['allowCommands'] = n.Byte(1)
    d['LevelName'] = n.String('油库里试玩场')
    d['Time'] = n.Long(0)
    d['DayTime'] = n.Long(6000)
    d['LastPlayed'] = n.Long(int(time.time() * 1000))
    d['DataPacks']['Enabled'] = n.List[n.String](['vanilla', 'mod_data', 'file/mcylab'])
    d['DataPacks']['Disabled'] = n.List[n.String]([])
    d['enabled_features'] = n.List[n.String](['minecraft:vanilla'])
    for key in ('wasModded', 'confirmedExperimentalSettings'):
        d[key] = n.Byte(1)
    # a flat overworld whatever the seed was (the generator is replaced as a whole); fixed seed for mcylab:wild / wild_source
    d['WorldGenSettings']['seed'] = n.Long(WILD_SEED)
    d['WorldGenSettings']['generate_features'] = n.Byte(1)
    generator = d['WorldGenSettings']['dimensions']['minecraft:overworld']['generator']
    generator['type'] = n.String('minecraft:flat')
    generator['settings'] = n.Compound({
        'biome': n.String('minecraft:plains'), 'features': n.Byte(0), 'lakes': n.Byte(0),
        'structure_overrides': n.List[n.String]([]),
        'layers': n.List[n.Compound]([n.Compound({'block': n.String(b), 'height': n.Int(h)}) for b, h in FLAT_LAYERS])})
    for k, v in {'doMobSpawning': 'false', 'doInsomnia': 'false', 'doPatrolSpawning': 'false',
                 'doWardenSpawning': 'false', 'doTraderSpawning': 'false',
                 'doDaylightCycle': 'false', 'doWeatherCycle': 'false', 'keepInventory': 'true', 'spawnRadius': '0',
                 'commandBlockOutput': 'false', 'sendCommandFeedback': 'false', 'doFireTick': 'false'}.items():
        d['GameRules'][k] = n.String(v)
    return metadata


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--seed-level', type=Path)
    parser.add_argument('--pack-only', action='store_true', help='Generate a staged data pack only, without level.dat or options.txt')
    parser.add_argument('--output', type=Path)
    parser.add_argument('--install', action='store_true', help='Replace .local/experimental-map/museum with a freshly generated world')
    parser.add_argument('--stale', action='store_true', help='Exit with status 1 when the installed world does not match the generator inputs')
    args = parser.parse_args()
    installed = STAGING / 'museum'
    if args.stale:
        manifest = installed / 'map-manifest.json'
        current = json.loads(manifest.read_text(encoding='utf-8')).get('inputs_sha256') if manifest.exists() else None
        print('current' if current == inputs_sha256() else 'stale')
        raise SystemExit(0 if current == inputs_sha256() else 1)
    if args.install:
        out = installed.resolve()
        assert out.parent == STAGING.resolve() and out.name == 'museum', out
        args.seed_level = args.seed_level or find_seed(STAGING / 'museum-seed' / 'level.dat')
    else:
        if not args.output:
            parser.error('--output is required unless --install is selected')
        if not args.pack_only and not args.seed_level:
            parser.error('--seed-level is required unless --pack-only or --install is selected')
        out = args.output.resolve()
        staging_roots = [STAGING.resolve()]
        if args.pack_only:
            from headless_server import git_common_root
            staging_roots.append((ROOT / '.local/smoke').resolve())
            staging_roots.append((git_common_root(ROOT) / '.local/smoke').resolve())
        if not any(out != root and out.is_relative_to(root) for root in staging_roots):
            raise ValueError('Output must be below .local/experimental-map (or .local/smoke for --pack-only)')
    # Everything that can fail is done before the old world is touched: validation and the level metadata.
    validate()
    metadata = level_metadata(args.seed_level) if not args.pack_only else None
    final = out
    if args.install:
        # built beside the old world and swapped in only when everything succeeded
        out = final.with_name('museum-building')
        if out.exists():
            shutil.rmtree(out)
    out.mkdir(parents=True, exist_ok=False)
    world = out / 'saves' / WORLD
    world.mkdir(parents=True)
    if metadata is not None:
        metadata.save(world / 'level.dat')
        # SERVER config belongs to the newly generated world; pack-only and Resume do not write it.
        serverconfig = world / 'serverconfig'
        serverconfig.mkdir(parents=True, exist_ok=True)
        (serverconfig / 'mcyukkuri-server.toml').write_text('[debug]\nentitySaveViews = true\n', encoding='utf-8')
    checks, _ = build_pack(world)
    manifest = {'world': str(final / 'saves' / WORLD), 'minecraft': '1.21.1', 'inputs_sha256': inputs_sha256(),
                'fields': [{'id': f.id, 'title': f.title, 'centre': [f.cx, f.cz], 'half': [f.hx, f.hz], 'biome': f.biome, 'anchor': list(f.anchor),
                            'scenarios': [s.id for s in f.scenarios]} for f in FIELDS],
                'registered_actions': len(ACTION_IDS), 'checks': checks}
    (out / 'map-manifest.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding='utf-8')
    if not args.pack_only:
        (out / 'options.txt').write_text('lang:zh_cn\nguiScale:0\nrenderDistance:10\nsimulationDistance:8\nmaxFps:120\nonboardAccessibility:false\nautoJump:false\n'
                                         'pauseOnLostFocus:false\ntutorialStep:none\nnarrator:0\nsoundCategory_music:0.0\n', encoding='utf-8')
    if args.install:
        if final.exists():
            shutil.rmtree(final)
        out.rename(final)
        out = final
    print(json.dumps({'output': str(out), 'fields': len(FIELDS), 'scenarios': len(museum_scenarios.S), 'registered_actions': len(ACTION_IDS),
                      **checks}, ensure_ascii=False))


if __name__ == '__main__':
    main()
