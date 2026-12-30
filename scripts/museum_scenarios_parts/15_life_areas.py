# ====================================================================================================== life areas
# Four open-ended living worlds in real vanilla terrain (mcylab:wild, seed 2026) for free exploration and
# night_watch.py (user 12-26 / 12-27). No staged events, no NoAI, no hand-built sheds or flat lawns: homes come
# from the mod's own generators/burrowing or natural canopy/street shelters. Only general behaviour rules,
# survival (hunger/drowning/cold) and adult variety are checked.

from museum_dsl import MATURITY, LIFESPAN, _q, ticks
import random

LIFE_AREAS = ('life_woodland', 'life_pond', 'life_park', 'life_riverbank', 'life_village', 'life_snow')
_LIFE_DAY = 24000


def weather_schedule(seed, total_ticks, scene_id=''):
    """Deterministic rain/thunder schedule from ``(seed, scene_id)`` at varied times of day.

    Returns ``[(tick, command), ...]`` covering ``[0, total_ticks)``: starts clear, schedules one shower per game day
    in a shuffled time-of-day band (morning/noon/dusk/night) so consecutive days differ, and guarantees thunder at least
    once in every two-day window.
    """
    if total_ticks <= 0:
        return []
    rng = random.Random(f'{seed}:{scene_id}:life_weather')
    bands = ((2000, 6200), (7000, 11200), (12000, 16200), (17500, 21200))
    num_days = max(1, (total_ticks + _LIFE_DAY - 1) // _LIFE_DAY)
    thunder_days = set()
    for start_d in range(0, num_days, 2):
        span = min(2, num_days - start_d)
        thunder_days.add(start_d + rng.randrange(span))
    order = []
    events = []
    for day in range(num_days):
        if day % len(bands) == 0:
            order = list(bands)
            rng.shuffle(order)
        lo, hi = order[day % len(bands)]
        start_t = day * _LIFE_DAY + rng.randint(lo, hi)
        if start_t >= total_ticks:
            continue
        is_thunder = day in thunder_days
        dur_t = rng.randint(1400, 2800) if is_thunder else rng.randint(2000, 4200)
        kind = 'thunder' if is_thunder else 'rain'
        events.append((start_t, f'weather {kind} {max(1, dur_t // 20)}'))
        end_t = start_t + dur_t
        if end_t < total_ticks:
            events.append((end_t, 'weather clear'))
    events.sort(key=lambda pair: pair[0])
    return events
_ELDER_FAM = (f'Version:2,Initialized:1b,Stage:"ADULT",Age:960000L,Nourishment:960000L,'
              f'Maturity:{MATURITY}L,Lifespan:{LIFESPAN}L,AdultScale:1f,Scale:1f')
_LIFE_TICKS = ticks(600)   # 10 minutes game time
_LIFE_FORBID = [
    r'\[body\][^\n]* death settled [^\n]*cause=(?:starve|drown|freeze|soaking|inWall)\b',
    r'\[body\][^\n]* death settled [^\n]*internal=(?:starve|stem_nutrition_depletion|drown|freeze|soaking)\b',
]


def _pack_pos(x, y, z):
    value = ((x & 0x3ffffff) << 38) | ((z & 0x3ffffff) << 12) | (y & 0xfff)
    return value - (1 << 64) if value >= (1 << 63) else value


def _sign_text(line):
    return json.dumps({'text': line}, ensure_ascii=False, separators=(',', ':'))


def _couples(*pairs):
    """A declared couple already knows and likes each other; the closeness courtship needs is part of the setup."""
    return [f'yukkuri scenario bond {sel(a, radius=100)} {sel(b, radius=100)}' for a, b in pairs]



def _verify_life_area(window, trace):
    """Survival (no hunger/drowning/cold deaths) is enforced by forbid; check adult variety and no multi-minute idle stall."""
    profiles, states = {}, {}
    for line in trace:
        if '[trace] ' not in line:
            continue
        try:
            row = json.loads(line.split('[trace] ', 1)[1])
        except ValueError:
            continue
        kind = row.get('k')
        who = row.get('u')
        if not who:
            continue
        if kind == 'p':
            profiles[who] = row.get('p') or {}
        elif kind == 'st':
            states.setdefault(who, []).append((row.get('t', 0), row.get('st') or {}))

    if not states:
        return 'no yukkuri trace rows recorded'

    adults = [u for u, rows in states.items()
              if any((st.get('stage') == 'adult') for _, st in rows)
              or (profiles.get(u, {}).get('stage') == 'adult')]
    if not adults:
        return 'no adult yukkuri observed in trace'

    # Check adults present for at least 3 minutes (3600 ticks) of the 10-minute window.
    problems = []
    for u in sorted(adults):
        rows = sorted(states[u], key=lambda pair: pair[0])
        span = rows[-1][0] - rows[0][0]
        if span < 3600:
            continue
        behaviors = set()
        idle_start = None
        idle_anchor = None
        max_idle = 0
        for t, st in rows:
            beh = st.get('behavior') or ''
            drive = (st.get('drive') or {}).get('current') or ''
            if beh and beh != 'idle':
                behaviors.add(beh)
            if drive and drive != 'idle':
                behaviors.add(f'drive:{drive}')
            sleeping = bool(st.get('sleeping'))
            pos = st.get('p')
            if beh == 'idle' and not sleeping and pos:
                if idle_start is None:
                    idle_start, idle_anchor = t, pos
                elif math.hypot(pos[0] - idle_anchor[0], pos[2] - idle_anchor[2]) >= 0.5:
                    idle_start, idle_anchor = t, pos
                else:
                    max_idle = max(max_idle, t - idle_start)
            else:
                idle_start = idle_anchor = None
        if len(behaviors) < 3:
            problems.append(f'{u[:8]} showed only {len(behaviors)} behaviours ({sorted(behaviors)})')
        if max_idle >= 2400:
            problems.append(f'{u[:8]} stood idle without moving for {max_idle}t')
    return '; '.join(problems) if problems else None


def _life_smoke():
    return dict(ticks=_LIFE_TICKS, expect=[], forbid=list(_LIFE_FORBID),
                verify=_verify_life_area, verify_trace=True)


def _at(x, y, z, cmd):
    return f'execute positioned {x}.0 {y}.0 {z}.0 run {cmd}'


def _abs_large_nest(x, y, z, nest_block):
    return [f'setblock {x + (p & 1)} {y} {z + (p >> 1)} {nest_block}[part={p}]' for p in range(4)]


def _abs_home(name, x, y, z, radius=100):
    return f'yukkuri scenario home {sel(name, radius=radius)} {x} {y} {z}'


def _abs_sign(x, y, z, facing, lines):
    padded = (list(lines) + ['', '', '', ''])[:4]
    msgs = ','.join(_q(_sign_text(line)) for line in padded)
    return f'setblock {x} {y} {z} minecraft:oak_wall_sign[facing={facing}]{{front_text:{{messages:[{msgs}]}},is_waxed:1b}}'


def _abs_life_board(sid, x, y, z, facing, sign_lines):
    """Arrival sign + "start afresh" button in real terrain, tucked behind the vantage clear of walking ground."""
    step = {'south': (0, 1), 'north': (0, -1), 'east': (1, 0), 'west': (-1, 0)}[facing]
    fx, fz = step
    back = {'south': 'north', 'north': 'south', 'east': 'west', 'west': 'east'}[facing]
    sx, sz = (1, 0) if fz else (0, 1)
    bx, bz = x + sx, z + sz
    return [
        f'setblock {x} {y} {z} minecraft:oak_log[axis=y]',
        f'setblock {x} {y + 1} {z} minecraft:oak_planks',
        _abs_sign(x + fx, y + 1, z + fz, facing, sign_lines),
        f'setblock {bx} {y} {bz} minecraft:command_block[facing={back}]'
        f'{{Command:"execute as @p[distance=..16] run function mcylab:jump/{sid}"}}',
        f'setblock {bx + fx} {y} {bz + fz} minecraft:oak_button[face=wall,facing={facing}]',
        f'setblock {bx} {y + 1} {bz} minecraft:oak_planks',
        _abs_sign(bx + fx, y + 1, bz + fz, facing, ['重新开始', '点击下方按钮', '', '按 M 打开菜单']),
    ]


def _abs_afloat_now(owner, wx, wy, wz, aboard=True, crew=None, food=0, stick=False, facing=0, radius=100):
    """Launch a real hat boat at world water cell (wx, wy, wz) in the same tick as summons."""
    tail = f' {food}' + (' stick' if stick else '') if food or stick else ''
    if facing:
        tail += f' {facing}'
    crew_arg = f' {sel(crew, radius=radius)}' if crew else ''
    owner_sel = sel(owner, radius=radius)
    return (f'execute as {owner_sel} run yukkuri scenario afloat {owner_sel} {wx}.5 {wy}.0 {wz}.5 '
            f'{"true" if aboard else "false"}{crew_arg}{tail}')


def _abs_toy(kind, rx, ry, rz, depth=1, facing='south', juice=False):
    """Place a multi-block PlayBlock facility directly on verified clear village ground (PlayItem.place states)."""
    out = []
    for dx in (-1, 0, 1):
        for dz in range(-depth, depth + 1):
            for dy in (0, 1):
                part = dx + 2 + 5 * (dz + 2) + 25 * dy
                nbt = '{Juice:4}' if juice and part == 12 else ''
                out.append(f'setblock {rx + dx} {ry + dy} {rz + dz} mcyukkuri:{kind}[facing={facing},part={part}]{nbt}')
    return out


# ---------------------------------------------------------------------------------------------------- 1. 林地 (WL-01, mcylab:wild)
# What such a wood bears, sparse and where it falls, not laid out for anybody: a few sweet berry bushes, a handful of flowers, brown
# mushrooms on patches of podzol, one bee nest low enough for a mouth (a natural one on a trunk hangs out of its reach).
_WOOD_PLANTS = [
    *[(x, z, 'minecraft:sweet_berry_bush[age=3]') for x, z in (
        (-20, -70), (-19, -70), (-20, -69), (-40, -96), (-41, -96), (34, -74), (35, -74), (12, -56), (13, -57))],
    *[(x, z, 'minecraft:poppy') for x, z in ((-36, -72), (-16, -92), (10, -74), (38, -58), (-2, -90), (-46, -80))],
    *[(x, z, 'minecraft:dandelion') for x, z in ((-34, -71), (-14, -94), (12, -76), (40, -57), (0, -92), (22, -90))],
    *[(x, z, 'minecraft:brown_mushroom') for x, z in ((-30, -72), (-31, -73), (-8, -88), (16, -68), (30, -84), (31, -84), (-24, -100))],
    (-14, -80, 'minecraft:bee_nest[facing=south,honey_level=5]{bees:[{entity_data:{id:"minecraft:bee"},min_ticks_in_hive:600,ticks_in_hive:0},{entity_data:{id:"minecraft:bee"},min_ticks_in_hive:600,ticks_in_hive:0}]}'),
]


def _wood_plant(x, z, block):
    here = f'execute positioned {x} 0 {z} positioned over motion_blocking_no_leaves if block ~ ~-1 ~ minecraft:grass_block if block ~ ~ ~ #minecraft:replaceable run '
    soil = [here.replace('run ', 'run setblock ~ ~-1 ~ minecraft:podzol')] if 'mushroom' in block else []
    if soil:
        here = here.replace('minecraft:grass_block', 'minecraft:podzol')
    return [*soil, f'{here}setblock ~ ~ ~ {block}']


def _woodland_terrain():
    # Generated settlement (band) and separate family use the mod's own generator commands;
    # only the predator's canopy aerie and the arrival board remain scene setup.
    return [
        *[command for plant in _WOOD_PLANTS for command in _wood_plant(*plant)],
        # Predator canopy aerie on east fancy oak (28,66,-88).
        'fill 25 73 -93 28 74 -90 minecraft:air replace minecraft:oak_leaves',
        *_abs_large_nest(26, 73, -92, 'mcyukkuri:predator_nest'),
        *_abs_life_board('life_woodland', -2, 68, -102, 'south', ['林地生活区', '自然聚落与独户', '与东侧捕食种', '按 M 打开菜单']),
    ]


_wl_pred = uid('life_woodland', 'pred')
_wl_fm, _wl_fd, _wl_fb1, _wl_fb2 = (uid('life_woodland', k) for k in ('fm', 'fd', 'fb1', 'fb2'))

add('life_woodland', 'woodland', '林地', '林地生活区',
    '真实森林坡地上由同一套生成器造出一处聚落，东南坡大草窝住着一户独住家庭，东侧大橡树枝杈栖着一只捕食种',
    '自由逛看（无脚本）', [
        *_woodland_terrain(),
        # Shifted west from (-19,74,-84) so the east-edge burrow stays well away from the steep stream (-12..-4, -73..-62).
        'yukkuri settlement spawn band -27 75 -84',
        # Separate household on a real covered wild nest at (25..26,69,-62..-61): yk_on_nest(large=True) centers at +0.5,+0.5 -> (26,-61).
        *_abs_large_nest(25, 69, -62, 'mcyukkuri:large_wild_nest'),
        _at(25, 69, -62, yk_on_nest('reimu', -0.35, -0.35, 'wl_fm', large=True, uuid=_wl_fm,
           boldness=46, friendliness=84, attachment=88, intelligence=62, self_control=72,
           kin=kin_of(Partner=_wl_fd), nutrition=95, energy=95)),
        _at(25, 69, -62, yk_on_nest('marisa', 0.35, -0.35, 'wl_fd', large=True, uuid=_wl_fd,
           boldness=78, friendliness=66, attachment=76, intelligence=58, self_control=64,
           kin=kin_of(Partner=_wl_fm), nutrition=95, energy=95)),
        _at(25, 69, -62, yk_on_nest('reimu', -0.35, 0.35, 'wl_fb1', large=True, uuid=_wl_fb1, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=34, friendliness=78, attachment=84, kin=kin_of(Mother=_wl_fm, Father=_wl_fd), nutrition=92)),
        _at(25, 69, -62, yk_on_nest('marisa', 0.35, 0.35, 'wl_fb2', large=True, uuid=_wl_fb2, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=68, friendliness=62, attachment=70, kin=kin_of(Mother=_wl_fm, Father=_wl_fd), nutrition=92)),
        # Predator on the east fancy oak aerie (well-fed so it perches/roams at first rather than rushing).
        _at(26, 73, -92, yk_on_nest('remilia', 0, 0, 'wl_pred', aerie=True, uuid=_wl_pred,
           boldness=58, friendliness=16, attachment=20, nutrition=100, energy=100)),
    ],
    at_spawn=[
        *(_abs_home(n, 25, 69, -62) for n in ('wl_fm', 'wl_fd', 'wl_fb1', 'wl_fb2')),
        *_couples(('wl_fm', 'wl_fd')),
        _abs_home('wl_pred', 26, 73, -92),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(0, 0, 48, 2, 0), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 2. 池塘 (WL-02, mcylab:wild lake_NE)
_lp_am, _lp_ad, _lp_ab, _lp_ac, _lp_at = (uid('life_pond', k) for k in ('am', 'ad', 'ab', 'ac', 'at'))
_lp_be, _lp_bc, _lp_bb = (uid('life_pond', k) for k in ('be', 'bc', 'bb'))
_lp_sm, _lp_sd = (uid('life_pond', k) for k in ('sm', 'sd'))

_POND_PLANTS = [
    'setblock 105 62 -109 minecraft:seagrass',
    'setblock 106 62 -107 minecraft:seagrass',
    'setblock 107 62 -109 minecraft:seagrass',
    'setblock 107 62 -108 minecraft:seagrass',
    'setblock 108 61 -106 minecraft:tall_seagrass[half=lower]',
    'setblock 108 62 -106 minecraft:tall_seagrass[half=upper]',
    'setblock 106 63 -109 minecraft:lily_pad',
    'setblock 102 63 -108 minecraft:sweet_berry_bush[age=3]',
]

add('life_pond', 'pond_wild', '池塘', '池塘生活区',
    '林间天然湖湾浮着两家水生魔理沙的帽船，北岸浅滩住着一对螺壳魔理沙，西岸树下由生成器落下一户陆生家庭',
    '自由逛看（无脚本）', [
        *_POND_PLANTS,
        *_abs_life_board('life_pond', 96, 66, -98, 'east', ['池塘生活区', '水生与螺壳魔理沙', '西岸一户陆生家', '按 M 打开菜单']),
        # Land family on the gentle west bank (under real oak canopy; built by the mod's own spawner).
        'yukkuri settlement spawn family 92 64 -96',
        # Aquatic Family A: bold warm mother + steady father (two hat boats) + baby + child + teen on the shore.
        _at(100, 63, -92, yk('marisa', 0, 0, 'lp_am', uuid=_lp_am, aquatic=True, lead=True, yaw=-90,
           boldness=84, friendliness=84, attachment=90, intelligence=68, self_control=72,
           kin=kin_of(Partner=_lp_ad), nutrition=95, energy=95)),
        _at(100, 64, -94, yk('marisa', 0, 0, 'lp_ad', uuid=_lp_ad, aquatic=True, yaw=-90,
           boldness=68, friendliness=62, attachment=70, intelligence=60, self_control=65,
           kin=kin_of(Partner=_lp_am), nutrition=95, energy=95)),
        _at(99, 64, -92, yk('marisa', 0, 0, 'lp_ab', uuid=_lp_ab, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=35, friendliness=80, attachment=88, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92)),
        _at(99, 64, -94, yk('marisa', 0, 0, 'lp_ac', uuid=_lp_ac, aquatic=True, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=72, friendliness=60, attachment=58, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92)),
        _at(101, 63, -92, yk('marisa', 0, 0, 'lp_at', uuid=_lp_at, aquatic=True, stage='teen', kit='minecraft:stick',
           boldness=78, friendliness=45, attachment=26, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92, energy=94)),
        # Aquatic Family B: timid prickly elder Marisa + baby (afloat) + child (shore).
        _at(102, 63, -88, yk('marisa', 0, 0, 'lp_be', uuid=_lp_be, aquatic=True, fam=_ELDER_FAM, yaw=-90,
           boldness=14, friendliness=18, attachment=22, intelligence=75, self_control=38,
           nutrition=95, energy=90)),
        _at(101, 63, -88, yk('marisa', 0, 0, 'lp_bb', uuid=_lp_bb, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=18, friendliness=60, attachment=75, kin=kin_of(Mother=_lp_be), nutrition=92)),
        _at(102, 63, -87, yk('marisa', 0, 0, 'lp_bc', uuid=_lp_bc, aquatic=True, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=24, friendliness=74, attachment=80, kin=kin_of(Mother=_lp_be), nutrition=92)),
        # Launch the three hat boats into calm deep water (y=62, depth 3-4).
        _abs_afloat_now('lp_am', 110, 62, -94, True, 'lp_ab', food=6, stick=True),
        _abs_afloat_now('lp_ad', 116, 62, -90, True, 'lp_ac', food=6, stick=True),
        _abs_afloat_now('lp_be', 112, 62, -84, True, 'lp_bb', food=6, stick=True),
        # Shell Marisa pair on the sunny north sandy beach (y=63) beside 1-2 deep seagrass shallows and birch canopy shade.
        _at(104, 63, -108, yk('marisa', 0, 0, 'lp_sm', uuid=_lp_sm, form='SHELL_MARISA', yaw=-90,
           boldness=64, friendliness=78, attachment=82, intelligence=62, self_control=70,
           kin=kin_of(Partner=_lp_sd), nutrition=92, energy=95)),
        _at(104, 63, -106, yk('marisa', 0, 0, 'lp_sd', uuid=_lp_sd, form='SHELL_MARISA', yaw=-90,
           boldness=50, friendliness=72, attachment=76, intelligence=58, self_control=66,
           kin=kin_of(Partner=_lp_sm), nutrition=92, energy=95)),
    ],
    at_spawn=[
        *_couples(('lp_am', 'lp_ad'), ('lp_sm', 'lp_sd')),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(2, -2, -70, 9, 2), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 3. 街区公园 (WL-03, mcylab:wild village_plains)
_pk_ids = {k: uid('life_park', k) for k in (
    'marisa_bold', 'reimu_mom', 'reimu_baby', 'reimu_child',
    'chen_bully', 'patch_elder', 'myon_teen', 'alice_cool',
    'kid_shy', 'kid_bold', 'baby_stray',
)}
_pk_bin_stock = [('minecraft:apple', 4), ('minecraft:carrot', 6), ('mcyukkuri:oil_grain_budget', 6), ('minecraft:bread', 3)]
_pk_bin_items = ','.join(f'{{Slot:{i}b,id:"{item_id}",count:{cnt}}}' for i, (item_id, cnt) in enumerate(_pk_bin_stock))
_pk_real_bins = ((-940, 69, -1060), (-919, 71, -1043))

add('life_park', 'village_park', '街区公园', '街区公园生活区',
    '真实平原村庄边缘：路边公园配齐四座新游具，流浪油守着村庄垃圾桶、双纸箱屋与人留的余粮，居民沿着街道往来',
    '自由逛看（无脚本）', [
        # Stock the mod's own village-generated tipped garbage bins (and modest leavings beside them).
        *(f'data merge block {x} {y} {z} {{Items:[{_pk_bin_items}]}}' for x, y, z in _pk_real_bins),
        _at(-939, 69, -1060, item('minecraft:apple', 2, 0, 0, 'pk_drop_a')),
        _at(-938, 69, -1060, item('minecraft:bread', 2, 0, 0, 'pk_drop_b')),
        _at(-919, 71, -1044, item('minecraft:carrot', 2, 0, 0, 'pk_drop_c')),
        # The four new playground toys placed cleanly on flat clear grass (y=69) just south-west of carton 1 (-936,69,-1060).
        *_abs_toy('ceramic_tunnel', -948, 69, -1051, depth=1, facing='north'),
        *_abs_toy('yukkuri_trampoline', -944, 69, -1051, depth=1, facing='north'),
        *_abs_toy('yukkuri_slide', -948, 69, -1046, depth=2, facing='north'),
        *_abs_toy('yukkuri_pool', -944, 69, -1047, depth=1, facing='north', juice=True),
        _at(-946, 69, -1049, rolling_toy('mcyukkuri:yarn_ball', 0, 0, 'pk_yarn')),
        _at(-942, 69, -1049, rolling_toy('mcyukkuri:glass_marble', 0, 0, 'pk_marble')),
        # Landmarks so passers-by walk along the real plains street and past the playground.
        'summon minecraft:marker -946.5 69.0 -1052.5 {Tags:["mcy_park_walk"]}',
        'summon minecraft:marker -938.5 69.0 -1060.5 {Tags:["mcy_yard_street"]}',
        *_abs_life_board('life_park', -952, 72, -1062, 'east', ['街区公园生活区', '平原街面与新游具', '流浪油与路过居民', '按 M 打开菜单']),
        # Passing humans along the real plains street (z=-1064..-1060).
        _at(-949, 71, -1064, human('caretaker_sister', 0, 0, 'pk_h_caring', 0, attitude=1, grain=4, yaw=-90)),
        f'data merge entity {sel("pk_h_caring", radius=100)} {{HumanHome:{_pack_pos(-954, 71, -1064)}L,StreetHomePause:-600}}',
        _at(-938, 69, -1061, human('caretaker_brother', 0, 0, 'pk_h_neutral', 0, attitude=2, grain=2, yaw=90)),
        f'data merge entity {sel("pk_h_neutral", radius=100)} {{HumanHome:{_pack_pos(-944, 69, -1060)}L,StreetHomePause:-600}}',
        _at(-928, 70, -1064, human('oniisan', 0, 0, 'pk_h_gruff', 0, attitude=0, grain=0, yaw=-90)),
        f'data merge entity {sel("pk_h_gruff", radius=100)} {{HumanHome:{_pack_pos(-920, 70, -1064)}L,StreetHomePause:-600}}',
        # Strays & families (11 yukkuri, all ages, wide personalities) by the two clear cartons, bins, pond and toys.
        _at(-939, 69, -1059, yk('marisa', 0, 0, 'pk_marisa_bold', uuid=_pk_ids['marisa_bold'], lead=True,
           boldness=92, friendliness=20, attachment=16, intelligence=62, self_control=35,
           nutrition=68, energy=95, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-940, 69, -1059, yk('marisa', 0, 0, 'pk_baby_stray', uuid=_pk_ids['baby_stray'], stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=55, friendliness=65, attachment=70, kin=kin_of(Mother=_pk_ids['marisa_bold']),
           nutrition=85, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-937, 69, -1060, yk('reimu', 0, 0, 'pk_reimu_mom', uuid=_pk_ids['reimu_mom'],
           boldness=12, friendliness=92, attachment=92, intelligence=60, self_control=80,
           nutrition=90, energy=92, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-937, 69, -1059, yk('reimu', 0, 0, 'pk_reimu_baby', uuid=_pk_ids['reimu_baby'], stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=20, friendliness=85, attachment=90, kin=kin_of(Mother=_pk_ids['reimu_mom']),
           nutrition=88, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-937, 69, -1061, yk('reimu', 0, 0, 'pk_reimu_child', uuid=_pk_ids['reimu_child'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=24, friendliness=85, attachment=88, kin=kin_of(Mother=_pk_ids['reimu_mom']),
           nutrition=88, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-946, 69, -1054, yk('chen', 0, 0, 'pk_chen_bully', uuid=_pk_ids['chen_bully'],
           boldness=84, friendliness=12, attachment=14, intelligence=48, self_control=25,
           nutrition=78, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:80,Affection:10}')),
        _at(-938, 69, -1059, yk('patchouli', 0, 0, 'pk_patch_elder', uuid=_pk_ids['patch_elder'], fam=_ELDER_FAM,
           boldness=18, friendliness=76, attachment=58, intelligence=85, self_control=82,
           nutrition=88, energy=85, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-946, 69, -1050, yk('myon', 0, 0, 'pk_myon_teen', uuid=_pk_ids['myon_teen'], stage='teen',
           boldness=68, friendliness=62, attachment=32,
           nutrition=88, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:75,Affection:10}')),
        _at(-943, 69, -1055, yk('alice', 0, 0, 'pk_alice_cool', uuid=_pk_ids['alice_cool'],
           boldness=46, friendliness=34, attachment=14, intelligence=74, self_control=55,
           nutrition=82, energy=92, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-942, 69, -1055, yk('alice', 0, 0, 'pk_kid_shy', uuid=_pk_ids['kid_shy'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=14, friendliness=86, attachment=82, kin=kin_of(Mother=_pk_ids['alice_cool']),
           nutrition=86, extra='YukkuriPet:{TownRoots:1b}')),
        _at(-949, 69, -1055, yk('marisa', 0, 0, 'pk_kid_bold', uuid=_pk_ids['kid_bold'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=90, friendliness=88, attachment=42,
           nutrition=88, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:80,Affection:10}')),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(-4, -1, -40, 9, 0), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 4. 河岸混居 (WL-04, mcylab:wild river_bay_SE)
_rb_pm, _rb_pd, _rb_pt = (uid('life_riverbank', k) for k in ('pm', 'pd', 'pt'))
_rb_bm, _rb_bd, _rb_nb1, _rb_nb2, _rb_nb3 = (uid('life_riverbank', k) for k in ('bm', 'bd', 'nb1', 'nb2', 'nb3'))
_rb_el = uid('life_riverbank', 'el')
_rb_am, _rb_ad, _rb_ab = (uid('life_riverbank', k) for k in ('am', 'ad', 'ab'))

add('life_riverbank', 'riverbank', '河岸混居', '河岸混居生活区',
    '真实河湾两岸混居：坡洞里住着怀孕母油一家与带小幼崽的一家，白桦树荫草窝住着老人，对湾浮着帽船邻里',
    '自由逛看（无脚本）', [
        # Homes dug through Burrowing.plan + Homes.recognise, plus one covered wild nest under real birch canopy.
        'yukkuri scenario burrow 80 63 51 north 12',
        'yukkuri scenario burrow 75 64 57 west 12',
        *_abs_large_nest(83, 64, 63, 'mcyukkuri:large_wild_nest'),
        *_abs_life_board('life_riverbank', 111, 66, 60, 'south', ['河岸混居生活区', '孕妇与幼崽之家', '老人与对湾帽船', '按 M 打开菜单']),
        # Land Family 1: pregnant mother + bold caring father + teen (north bluff burrow, doorway 80,63,50).
        _at(80, 63, 51, yk('reimu', 0, 0, 'rb_pm', uuid=_rb_pm, lead=True,
           boldness=42, friendliness=90, attachment=90, intelligence=66, self_control=74,
           kin=kin_of(Partner=_rb_pd), nutrition=100, energy=100)),
        _at(81, 63, 51, yk('marisa', 0, 0, 'rb_pd', uuid=_rb_pd,
           boldness=84, friendliness=70, attachment=82, intelligence=62, self_control=68,
           kin=kin_of(Partner=_rb_pm), nutrition=100, energy=100)),
        _at(79, 63, 51, yk('reimu', 0, 0, 'rb_pt', uuid=_rb_pt, stage='teen',
           boldness=62, friendliness=50, attachment=42, kin=kin_of(Mother=_rb_pm, Father=_rb_pd), nutrition=92, energy=92)),
        f'yukkuri scenario birth {sel("rb_pm", radius=100)} {sel("rb_pd", radius=100)} pregnant "0.14,0.16"',
        # Land Family 2: Alice + Chen + three small babies (west bank burrow, doorway 74,64,57).
        _at(75, 64, 57, yk('alice', 0, 0, 'rb_bm', uuid=_rb_bm,
           boldness=48, friendliness=86, attachment=94, intelligence=70, self_control=76,
           kin=kin_of(Partner=_rb_bd), nutrition=95, energy=95)),
        _at(76, 64, 57, yk('chen', 0, 0, 'rb_bd', uuid=_rb_bd,
           boldness=88, friendliness=24, attachment=20, intelligence=45, self_control=32,
           kin=kin_of(Partner=_rb_bm), nutrition=95, energy=95)),
        _at(75, 64, 56, yk('alice', 0, 0, 'rb_nb1', uuid=_rb_nb1, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=20, friendliness=80, attachment=90, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90)),
        _at(76, 64, 56, yk('chen', 0, 0, 'rb_nb2', uuid=_rb_nb2, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=75, friendliness=55, attachment=60, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90)),
        _at(76, 64, 57, yk('alice', 0, 0, 'rb_nb3', uuid=_rb_nb3, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=45, friendliness=70, attachment=82, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90)),
        # Elder Patchouli on her covered wild nest under the birch canopy by the shore.
        _at(83, 64, 63, yk_on_nest('patchouli', 0, 0, 'rb_el', large=True, uuid=_rb_el, fam=_ELDER_FAM,
           boldness=26, friendliness=84, attachment=66, intelligence=86, self_control=88, nutrition=90, energy=88)),
        # Water neighbours across the calm river bay (depth 4-10 at y=62).
        _at(92, 63, 66, yk('marisa', 0, 0, 'rb_am', uuid=_rb_am, aquatic=True, yaw=-90,
           boldness=76, friendliness=74, attachment=84,
           kin=kin_of(Partner=_rb_ad), nutrition=95, energy=95)),
        _at(92, 63, 64, yk('marisa', 0, 0, 'rb_ad', uuid=_rb_ad, aquatic=True, yaw=-90,
           boldness=28, friendliness=16, attachment=18,
           kin=kin_of(Partner=_rb_am), nutrition=95, energy=95)),
        _at(91, 63, 66, yk('marisa', 0, 0, 'rb_ab', uuid=_rb_ab, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=30, friendliness=72, attachment=80, kin=kin_of(Mother=_rb_am, Father=_rb_ad), nutrition=92)),
        _abs_afloat_now('rb_am', 104, 62, 70, True, 'rb_ab', food=6, stick=True),
        # Brigadier requires a non-empty crew selector before food/stick; ScenarioCommands.afloat filters out owner.
        _abs_afloat_now('rb_ad', 108, 62, 62, True, 'rb_ad', food=6, stick=True),
    ],
    at_spawn=[
        *(_abs_home(n, 80, 63, 50) for n in ('rb_pm', 'rb_pd', 'rb_pt')),
        *(_abs_home(n, 74, 64, 57) for n in ('rb_bm', 'rb_bd', 'rb_nb1', 'rb_nb2', 'rb_nb3')),
        _abs_home('rb_el', 83, 64, 63),
        *_couples(('rb_pm', 'rb_pd'), ('rb_bm', 'rb_bd'), ('rb_am', 'rb_ad')),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(14, 5, 76, 8, 1), life_area=True, smoke=_life_smoke())

# ---------------------------------------------------------------------------------------------------- 5. 族长村庄 (WL-05, mcylab:wild birch_-176_208)
_lv_pred = uid('life_village', 'pred')

add('life_village', 'village_wild', '族长村庄', '族长村庄生活区',
    '真实白桦林地里由生成器建起有族长、族规、公仓、嗯嗯坑与多户家庭（含赤油）的完整村庄，东侧树梢栖着一只捕食种',
    '自由逛看（无脚本）', [
        # Canopy aerie on the east birch edge (-146,85,208), ~30 blocks from the village plaza.
        'fill -147 85 207 -144 86 210 minecraft:air replace minecraft:birch_leaves',
        'fill -147 85 207 -144 86 210 minecraft:air replace minecraft:oak_leaves',
        *_abs_large_nest(-146, 85, 208, 'mcyukkuri:predator_nest'),
        *_abs_life_board('life_village', -194, 83, 188, 'south', ['族长村庄生活区', '族规公仓与狩猎队', '东侧树梢捕食种', '按 M 打开菜单']),
        'yukkuri settlement spawn village_led_babies -176 78 208',
        _at(-146, 85, 208, yk_on_nest('remilia', 0, 0, 'lv_pred', aerie=True, uuid=_lv_pred,
           boldness=58, friendliness=16, attachment=20, nutrition=100, energy=100)),
    ],
    at_spawn=[
        _abs_home('lv_pred', -146, 85, 208),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(-18, -22, -40, 14, 6), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 6. 雪原越冬 (WL-06, mcylab:wild snowy_plains_624_-176)
_ls_km, _ls_kp = (uid('life_snow', k) for k in ('km', 'kp'))

# Sparse wild mushrooms (on podzol so daylight allows them) and sweet berry bushes in the open snowy_plains east of the band.
_SNOW_PLANTS = [
    *[f'setblock {x} {y - 1} {z} minecraft:podzol' for x, y, z in (
        (636, 73, -179), (637, 73, -178), (644, 73, -175), (645, 73, -176), (633, 72, -174), (642, 73, -171),
        (643, 73, -179), (635, 72, -173))],
    *[f'setblock {x} {y} {z} minecraft:brown_mushroom' for x, y, z in (
        (636, 73, -179), (637, 73, -178), (644, 73, -175), (645, 73, -176), (633, 72, -174), (642, 73, -171))],
    *[f'setblock {x} {y} {z} minecraft:red_mushroom' for x, y, z in (
        (643, 73, -179), (635, 72, -173))],
    *[f'setblock {x} {y} {z} minecraft:sweet_berry_bush[age=3]' for x, y, z in (
        (638, 73, -180), (639, 73, -180), (646, 73, -177), (647, 73, -177), (641, 73, -172), (642, 73, -172))],
]

add('life_snow', 'snow_wild', '雪原越冬', '雪原越冬生活区',
    '真实雪原冬季群系里由生成器造出带保暖洞穴与越冬存粮的小群聚落，东侧开阔雪地住着一对被炉魔理沙伴侣，降水自然化雪',
    '自由逛看（无脚本）', [
        *_SNOW_PLANTS,
        *_abs_life_board('life_snow', 612, 77, -190, 'south', ['雪原越冬生活区', '冬季群系与被炉伴侣', '降水自动化雪', '按 M 打开菜单']),
        'yukkuri settlement spawn band 624 73 -176',
        # Kotatsu Marisa + ordinary Marisa partner in true snowy_plains (y=73) east of the forest edge so winter applies.
        _at(640, 73, -176, yk('marisa', 0, 0, 'ls_km', uuid=_ls_km, form='KOTATSU_MARISA', yaw=90,
           boldness=66, friendliness=78, attachment=80, intelligence=62, self_control=70,
           kin=kin_of(Partner=_ls_kp), nutrition=95, energy=95)),
        _at(641, 73, -176, yk('marisa', 0, 0, 'ls_kp', uuid=_ls_kp, yaw=90,
           boldness=54, friendliness=76, attachment=82, intelligence=58, self_control=68,
           kin=kin_of(Partner=_ls_km), nutrition=95, energy=95)),
    ],
    at_spawn=[
        *_couples(('ls_km', 'ls_kp')),
    ],
    env={'time': 'morning'}, give=('mcyukkuri:yukkuri_compass',), spot=None, vantage=(-12, -18, -32, 12, 5), life_area=True, smoke=_life_smoke())

_number_scenes()
