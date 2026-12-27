# ====================================================================================================== life areas
# Four open-ended living worlds for free exploration and night_watch.py (user 12-26). No staged events, no NoAI,
# no checks of a specific act: only general behaviour rules, survival (hunger/drowning/cold) and adult variety.

from museum_dsl import MATURITY, LIFESPAN, _q, ticks

LIFE_AREAS = ('life_woodland', 'life_pond', 'life_park', 'life_riverbank')
_ELDER_FAM = (f'Version:2,Initialized:1b,Stage:"ADULT",Age:960000L,Nourishment:960000L,'
              f'Maturity:{MATURITY}L,Lifespan:{LIFESPAN}L,AdultScale:1f,Scale:1f')
_LIFE_TICKS = ticks(600)   # 10 minutes game time
_LIFE_FORBID = [
    r'\[body\][^\n]* death settled [^\n]*cause=(?:starve|drown|freeze|soaking)\b',
    r'\[body\][^\n]* death settled [^\n]*internal=(?:starve|stem_nutrition_depletion|drown|freeze|soaking)\b',
]


def _pack_pos(x, y, z):
    value = ((x & 0x3ffffff) << 38) | ((z & 0x3ffffff) << 12) | (y & 0xfff)
    return value - (1 << 64) if value >= (1 << 63) else value


def _sign_text(line):
    return json.dumps({'text': line}, ensure_ascii=False, separators=(',', ':'))


def _wall_sign(dx, dy, dz, facing, lines):
    padded = (list(lines) + ['', '', '', ''])[:4]
    msgs = ','.join(_q(_sign_text(line)) for line in padded)
    return f'setblock ~{dx} ~{dy} ~{dz} minecraft:oak_wall_sign[facing={facing}]{{front_text:{{messages:[{msgs}]}},is_waxed:1b}}'


def _life_board(sid, dx, dz, sign_lines, facing='south'):
    """One-sentence sign beside a "start afresh" button backed by a command block."""
    # South-facing board sits along the north side of the player's vantage; button attaches on its south face.
    step = {'south': (0, 1), 'north': (0, -1), 'east': (1, 0), 'west': (-1, 0)}[facing]
    fx, fz = step
    back = {'south': 'north', 'north': 'south', 'east': 'west', 'west': 'east'}[facing]
    sx, sz = (1, 0) if fz else (0, 1)
    bx, bz = dx + 2 * sx, dz + 2 * sz
    return [
        block(dx, 0, dz, 'minecraft:oak_log[axis=y]'),
        block(dx, 1, dz, 'minecraft:oak_planks'),
        _wall_sign(dx + fx, 1, dz + fz, facing, sign_lines),
        block(bx, 0, bz, 'minecraft:oak_log[axis=y]'),
        f'setblock ~{bx} ~1 ~{bz} minecraft:command_block[facing={back}]'
        f'{{Command:"execute as @p[distance=..16] run function mcylab:jump/{sid}"}}',
        block(bx + fx, 1, bz + fz, f'minecraft:oak_button[face=wall,facing={facing}]'),
        block(bx, 2, bz, 'minecraft:oak_planks'),
        _wall_sign(bx + fx, 2, bz + fz, facing, ['重新开始', '点击下方按钮', '', '按 M 回大厅']),
    ]


def _nest_shed(dx, dz, half=3, height=3, large=True):
    """Open four-post shelter with a 2x2 large nest (or single nest) under its roof."""
    out = []
    for px in (dx - half, dx + half):
        for pz in (dz - half, dz + half):
            out.append(box(px, 0, pz, px, height - 1, pz, 'minecraft:oak_log[axis=y]'))
    out.append(box(dx - half, height, dz - half, dx + half, height, dz + half, 'minecraft:oak_planks'))
    if large:
        out += large_nest(dx - 1, dz - 1, 'mcyukkuri:large_yukkuri_nest')
    else:
        out.append(block(dx, 0, dz, 'mcyukkuri:yukkuri_nest'))
    return out


def _meadow_food(x1, z1, x2, z2, bushes=(), seed=101):
    """Sustainable plants: Grazing regrows short/tall grass and ferns; vanilla random ticks regrow sweet berries."""
    out = [
        f'fill ~{x1} ~0 ~{z1} ~{x2} ~0 ~{z2} minecraft:short_grass keep',
    ]
    rng = __import__('random').Random(seed)
    for _ in range(max(4, (x2 - x1) * (z2 - z1) // 180)):
        px, pz = rng.randint(x1, x2), rng.randint(z1, z2)
        plant = rng.choice(('minecraft:fern', 'minecraft:short_grass', 'minecraft:tall_grass[half=lower]'))
        if plant.startswith('minecraft:tall_grass'):
            out.append(f'execute if block ~{px} ~0 ~{pz} minecraft:short_grass if block ~{px} ~1 ~{pz} minecraft:air '
                       f'run setblock ~{px} ~0 ~{pz} minecraft:tall_grass[half=lower] replace')
            out.append(f'execute if block ~{px} ~0 ~{pz} minecraft:tall_grass[half=lower] '
                       f'run setblock ~{px} ~1 ~{pz} minecraft:tall_grass[half=upper] replace')
        else:
            out.append(f'setblock ~{px} ~0 ~{pz} {plant} keep')
    for bx, bz in bushes:
        out.append(block(bx, 0, bz, 'minecraft:sweet_berry_bush[age=3]'))
    return out


def _couples(*pairs):
    """A declared couple already knows and likes each other; the closeness courtship needs is part of the setup."""
    return [f'yukkuri scenario bond {sel(a)} {sel(b)}' for a, b in pairs]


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


# ---------------------------------------------------------------------------------------------------- 1. 林地 (woodland, mcylab:wild)
def _at(x, y, z, cmd):
    return f'execute positioned {x}.0 {y}.0 {z}.0 run {cmd}'


def _abs_large_nest(x, y, z, nest_block):
    return [f'setblock {x + (p & 1)} {y} {z + (p >> 1)} {nest_block}[part={p}]' for p in range(4)]


def _abs_home(name, x, y, z):
    return f'yukkuri scenario home {sel(name, radius=80)} {x} {y} {z}'


def _abs_sign(x, y, z, facing, lines):
    padded = (list(lines) + ['', '', '', ''])[:4]
    msgs = ','.join(_q(_sign_text(line)) for line in padded)
    return f'setblock {x} {y} {z} minecraft:oak_wall_sign[facing={facing}]{{front_text:{{messages:[{msgs}]}},is_waxed:1b}}'


def _woodland_terrain():
    cmds = []
    # Smooth aprons in front of H1 (south-dug at mouth -20,83,-67) and H2 (west-dug at mouth -25,73,-79),
    # with worn coarse/rooted dirt strongest right outside each doorway.
    for x, y, z, top in (
        (-20, 81, -68, 'minecraft:coarse_dirt'),
        (-21, 81, -68, 'minecraft:rooted_dirt'),
        (-20, 80, -69, 'minecraft:coarse_dirt'),
        (-19, 80, -69, 'minecraft:grass_block'),
        (-24, 72, -79, 'minecraft:coarse_dirt'),
        (-24, 72, -80, 'minecraft:rooted_dirt'),
    ):
        cmds += [f'setblock {x} {y - 1} {z} minecraft:dirt',
                 f'setblock {x} {y} {z} {top}',
                 f'setblock {x} {y + 1} {z} minecraft:air']
    # Dig H1 and H2 through the mod's own Burrowing.plan and register them with Homes.recognise.
    cmds += [
        'yukkuri scenario burrow -20 83 -67 south 12',
        'yukkuri scenario burrow -25 73 -79 west 10',
    ]
    # H3 windfall shelter on flat forest terrace (-16..-12, y=71..72, -87..-84) with a wild 2x2 nest.
    for x in range(-15, -11):
        for z in (-86, -85):
            cmds.append(f'setblock {x} 74 {z} minecraft:oak_log[axis=x]')
    cmds += [
        'setblock -16 73 -86 minecraft:oak_log[axis=x]',
        'setblock -16 73 -85 minecraft:oak_log[axis=x]',
        'setblock -12 72 -86 minecraft:oak_log[axis=x]',
        'setblock -12 73 -86 minecraft:oak_log[axis=x]',
        'setblock -12 72 -85 minecraft:oak_log[axis=x]',
        'setblock -12 73 -85 minecraft:oak_log[axis=x]',
        'setblock -16 74 -86 minecraft:moss_carpet',
        'setblock -16 74 -85 minecraft:oak_leaves[persistent=true]',
    ]
    for x in range(-15, -11):
        for z in (-87, -84):
            if (x + z) % 2 == 0:
                cmds.append(f'setblock {x} 74 {z} minecraft:oak_leaves[persistent=true]')
        for z in (-86, -85):
            top = 'minecraft:moss_carpet' if (x + z) % 2 == 0 else 'minecraft:oak_leaves[persistent=true]'
            cmds.append(f'setblock {x} 75 {z} {top}')
    cmds.append('fill -15 72 -86 -13 73 -85 minecraft:air')
    cmds += _abs_large_nest(-15, 72, -86, 'mcyukkuri:large_wild_nest')
    cmds += [
        'setblock -16 72 -84 minecraft:brown_mushroom',
        'setblock -12 72 -87 minecraft:brown_mushroom',
    ]
    # Predator canopy aerie on east fancy oak (28,66,-88).
    cmds.append('fill 25 73 -93 28 74 -90 minecraft:air replace minecraft:oak_leaves')
    cmds += _abs_large_nest(26, 73, -92, 'mcyukkuri:predator_nest')
    # Faint, broken trodden traces (coarse/rooted dirt and cut grass; no dirt_path road), strongest before dens.
    for x, y, z, blk in (
        (-6, 69, -96, 'minecraft:rooted_dirt'), (-8, 70, -94, 'minecraft:rooted_dirt'),
        (-9, 70, -93, 'cut'), (-10, 71, -92, 'cut'),
        (-11, 71, -90, 'minecraft:rooted_dirt'), (-12, 71, -88, 'minecraft:rooted_dirt'),
        (-13, 71, -87, 'minecraft:coarse_dirt'), (-15, 71, -87, 'minecraft:rooted_dirt'),
        (-14, 71, -84, 'minecraft:rooted_dirt'), (-15, 71, -84, 'minecraft:coarse_dirt'),
        (-13, 71, -84, 'minecraft:coarse_dirt'), (-16, 71, -84, 'minecraft:rooted_dirt'),
        (-17, 72, -83, 'minecraft:coarse_dirt'), (-18, 73, -83, 'minecraft:coarse_dirt'),
        (-22, 76, -82, 'minecraft:coarse_dirt'), (-23, 72, -81, 'minecraft:coarse_dirt'),
        (-15, 71, -83, 'minecraft:rooted_dirt'), (-15, 71, -82, 'minecraft:coarse_dirt'),
        (-16, 71, -81, 'minecraft:coarse_dirt'), (-16, 71, -80, 'minecraft:coarse_dirt'),
        (-16, 71, -79, 'cut'), (-16, 71, -78, 'minecraft:coarse_dirt'),
        (-18, 74, -76, 'cut'), (-18, 75, -74, 'minecraft:coarse_dirt'),
        (-19, 78, -70, 'minecraft:rooted_dirt'), (-20, 82, -67, 'minecraft:coarse_dirt'),
    ):
        if blk != 'cut':
            cmds.append(f'setblock {x} {y} {z} {blk}')
        cmds.append(f'setblock {x} {y + 1} {z} minecraft:air')
    # Sparse natural ferns (incl. ravine lip warning) and 4 scattered sweet berry bushes.
    for x, y, z, kind in (
        (-17, 76, -70, 'large_fern'), (-28, 74, -85, 'fern'), (-23, 76, -75, 'large_fern'),
        (-9, 70, -85, 'fern'), (-12, 71, -77, 'fern'), (-27, 79, -70, 'fern'),
        (-22, 77, -96, 'large_fern'), (-13, 71, -78, 'large_fern'), (-7, 70, -89, 'fern'),
        (-9, 70, -82, 'fern'), (-13, 72, -72, 'large_fern'), (-4, 68, -76, 'large_fern'),
        (-1, 66, -83, 'fern'), (-1, 66, -74, 'fern'),
    ):
        if kind == 'large_fern':
            cmds += [f'setblock {x} {y + 1} {z} minecraft:large_fern[half=lower]',
                     f'setblock {x} {y + 2} {z} minecraft:large_fern[half=upper]']
        else:
            cmds.append(f'setblock {x} {y + 1} {z} minecraft:fern')
    for bx, by, bz, age in ((-16, 72, -92, 3), (-22, 76, -87, 2), (-15, 72, -74, 2), (-9, 70, -76, 3)):
        cmds.append(f'setblock {bx} {by + 1} {bz} minecraft:sweet_berry_bush[age={age}]')
    # Low arrival sign + "start afresh" button behind (-4, 68, -100), naming M for the menu.
    cmds += [
        'setblock -2 68 -102 minecraft:oak_log[axis=y]',
        'setblock -2 69 -102 minecraft:oak_planks',
        _abs_sign(-2, 69, -101, 'south', ['林地生活区', '三家野生油库里', '与东侧捕食种', '按 M 打开菜单']),
        'setblock -1 68 -102 minecraft:command_block[facing=north]'
        '{Command:"execute as @p[distance=..16] run function mcylab:jump/life_woodland"}',
        'setblock -1 68 -101 minecraft:oak_button[face=wall,facing=south]',
        'setblock -1 69 -102 minecraft:oak_planks',
        _abs_sign(-1, 69, -101, 'south', ['重新开始', '点击下方按钮', '', '按 M 打开菜单']),
    ]
    return cmds


_wl_f1m, _wl_f1d, _wl_f1b, _wl_f1c = (uid('life_woodland', k) for k in ('f1m', 'f1d', 'f1b', 'f1c'))
_wl_f2m, _wl_f2d, _wl_f2t, _wl_f2c = (uid('life_woodland', k) for k in ('f2m', 'f2d', 'f2t', 'f2c'))
_wl_f3e, _wl_f3m, _wl_f3c, _wl_f3b = (uid('life_woodland', k) for k in ('f3e', 'f3m', 'f3c', 'f3b'))
_wl_pred = uid('life_woodland', 'pred')

add('life_woodland', 'woodland', '林地', '林地生活区',
    '真实森林坡地上三户野生油库里各守坡洞与倒木窝，东侧大橡树枝杈栖着一只捕食种，草果自行再生',
    '自由逛看（无脚本）', [
        *_woodland_terrain(),
        # Family 1: bold warm Reimu + timid Marisa (with stick) + baby + child (H1 burrow dug by Burrowing.plan).
        _at(-20, 83, -64, yk('reimu', 0, 0, 'wl_f1m', uuid=_wl_f1m, lead=True, boldness=82, friendliness=92, attachment=90,
           intelligence=65, self_control=70, kin=kin_of(Partner=_wl_f1d), nutrition=92, energy=95)),
        _at(-20, 83, -65, yk('marisa', 0, 0, 'wl_f1d', uuid=_wl_f1d, boldness=20, friendliness=78, attachment=82,
           intelligence=72, self_control=80, kit='minecraft:stick', kin=kin_of(Partner=_wl_f1m), nutrition=92, energy=95)),
        _at(-21, 83, -63, yk('reimu', 0, 0, 'wl_f1b', uuid=_wl_f1b, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=40, friendliness=85, attachment=90, kin=kin_of(Mother=_wl_f1m, Father=_wl_f1d), nutrition=90)),
        _at(-19, 83, -63, yk('marisa', 0, 0, 'wl_f1c', uuid=_wl_f1c, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=70, friendliness=60, attachment=55, kin=kin_of(Mother=_wl_f1m, Father=_wl_f1d), nutrition=90)),
        # Family 2: prickly Alice + careless Chen + teen + shy child (H2 burrow dug by Burrowing.plan).
        _at(-28, 73, -79, yk('alice', 0, 0, 'wl_f2m', uuid=_wl_f2m, boldness=60, friendliness=16, attachment=32,
           intelligence=78, self_control=45, kin=kin_of(Partner=_wl_f2d), nutrition=92, energy=95)),
        _at(-27, 73, -79, yk('chen', 0, 0, 'wl_f2d', uuid=_wl_f2d, boldness=90, friendliness=48, attachment=18,
           intelligence=42, self_control=28, kin=kin_of(Partner=_wl_f2m), nutrition=92, energy=95)),
        _at(-29, 73, -79, yk('chen', 0, 0, 'wl_f2t', uuid=_wl_f2t, stage='teen', boldness=76, friendliness=40, attachment=24,
           kin=kin_of(Mother=_wl_f2m, Father=_wl_f2d), nutrition=90, energy=92)),
        _at(-28, 73, -78, yk('alice', 0, 0, 'wl_f2c', uuid=_wl_f2c, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=14, friendliness=65, attachment=78, kin=kin_of(Mother=_wl_f2m, Father=_wl_f2d), nutrition=90)),
        # Family 3: elder Patchouli + calm brave Myon + child + baby (H3 windfall log shelter + wild nest).
        _at(-15, 72, -86, yk('patchouli', 0.5, 0.5, 'wl_f3e', dy=0.17, uuid=_wl_f3e, fam=_ELDER_FAM, boldness=12, friendliness=86, attachment=88,
           intelligence=88, self_control=85, kin=kin_of(Partner=_wl_f3m), nutrition=92, energy=90)),
        _at(-13, 72, -85, yk('myon', 0, 0, 'wl_f3m', uuid=_wl_f3m, boldness=88, friendliness=68, attachment=62,
           intelligence=55, self_control=82, kin=kin_of(Partner=_wl_f3e), nutrition=92, energy=95)),
        _at(-14, 72, -84, yk('myon', 0, 0, 'wl_f3c', uuid=_wl_f3c, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=45, friendliness=50, attachment=50, kin=kin_of(Mother=_wl_f3e, Father=_wl_f3m), nutrition=90)),
        _at(-15, 72, -84, yk('patchouli', 0, 0, 'wl_f3b', uuid=_wl_f3b, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=18, friendliness=75, attachment=82, kin=kin_of(Mother=_wl_f3e, Father=_wl_f3m), nutrition=90)),
        # Predator on the east fancy oak aerie (well-fed so it perches/roams at first rather than rushing).
        _at(26, 73, -92, yk_on_nest('remilia', 0, 0, 'wl_pred', aerie=True, uuid=_wl_pred,
           boldness=58, friendliness=16, attachment=20, nutrition=100, energy=100)),
    ],
    at_spawn=[
        *(_abs_home(n, -20, 83, -66) for n in ('wl_f1m', 'wl_f1d')),
        *(_abs_home(n, -26, 73, -79) for n in ('wl_f2m', 'wl_f2d')),
        *(_abs_home(n, -15, 72, -86) for n in ('wl_f3e', 'wl_f3m', 'wl_f3b')),
        _abs_home('wl_pred', 26, 73, -92),
        *_couples(('wl_f1m', 'wl_f1d'), ('wl_f2m', 'wl_f2d'), ('wl_f3e', 'wl_f3m')),
    ],
    env={'time': 'morning'}, spot=None, vantage=(0, 0, 30, 2, 0), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 2. 池塘 (pond)
def _pond_kelp(every=5):
    pond_ = BY_ID['pond']
    out = []
    for x in range(pond_.px - pond_.RX, pond_.px + pond_.RX + 1):
        for z in range(pond_.pz - pond_.RZ, pond_.pz + pond_.RZ + 1):
            d = pond_.depth(x, z)
            if d >= 2 and (x * 7 + z * 13) % every == 0:
                dx, dz = x - pond_.bank[0], z - pond_.bank[2]
                for y in range(-d, -1):
                    out.append(block(dx, y, dz, 'minecraft:kelp_plant'))
                out.append(block(dx, -1, dz, 'minecraft:kelp[age=20]'))
    return out


_lp_am, _lp_ad, _lp_ab, _lp_ac, _lp_at = (uid('life_pond', k) for k in ('am', 'ad', 'ab', 'ac', 'at'))
_lp_be, _lp_bc, _lp_bb = (uid('life_pond', k) for k in ('be', 'bc', 'bb'))
_lp_cm, _lp_cd, _lp_cc, _lp_ct, _lp_cb = (uid('life_pond', k) for k in ('cm', 'cd', 'cc', 'ct', 'cb'))

add('life_pond', 'pond', '池塘', '池塘生活区',
    '两家水生魔理沙带着帽船浮在池上，西岸住着一户陆地家庭，水草海带与浆果草丛自行维持',
    '自由逛看（无脚本）', [
        *BY_ID['pond'].biome_commands(),
        *pond_rim_seagrass(every=1),
        *_pond_kelp(every=5),
        *_nest_shed(-10, 0, half=3, height=3, large=True),
        *_meadow_food(-20, -14, -3, 14, bushes=[(-16, -6), (-14, 7), (-6, -10), (-6, 10)], seed=317),
        box(-18, 0, 5, -12, 2, 10, 'minecraft:air'),
        *_life_board('life_pond', -13, 6, ['池塘生活区', '两家水生魔理沙', '西岸住着陆生家庭', '水草与浆果自生'], facing='west'),
        # Aquatic Family A: bold warm mother + steady father (two hat boats) + baby + child + teen.
        yk('marisa', bank_dx(-2), -2, 'lp_am', uuid=_lp_am, aquatic=True, lead=True, yaw=-90,
           boldness=84, friendliness=84, attachment=90, intelligence=68, self_control=72,
           kin=kin_of(Partner=_lp_ad), nutrition=95, energy=95),
        yk('marisa', bank_dx(-4), -4, 'lp_ad', uuid=_lp_ad, aquatic=True, yaw=-90,
           boldness=68, friendliness=62, attachment=70, intelligence=60, self_control=65,
           kin=kin_of(Partner=_lp_am), nutrition=95, energy=95),
        yk('marisa', bank_dx(-2) - 1, -2, 'lp_ab', uuid=_lp_ab, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=35, friendliness=80, attachment=88, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92),
        yk('marisa', bank_dx(-4) - 1, -4, 'lp_ac', uuid=_lp_ac, aquatic=True, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=72, friendliness=60, attachment=58, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92),
        yk('marisa', bank_dx(0) - 2, 0, 'lp_at', uuid=_lp_at, aquatic=True, stage='teen', kit='minecraft:stick',
           boldness=78, friendliness=45, attachment=26, kin=kin_of(Mother=_lp_am, Father=_lp_ad), nutrition=92, energy=94),
        # Aquatic Family B: timid prickly elder Marisa + child + baby.
        yk('marisa', bank_dx(3), 3, 'lp_be', uuid=_lp_be, aquatic=True, fam=_ELDER_FAM, yaw=-90,
           boldness=14, friendliness=18, attachment=22, intelligence=75, self_control=38,
           nutrition=95, energy=90),
        yk('marisa', bank_dx(3) - 1, 3, 'lp_bb', uuid=_lp_bb, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=18, friendliness=60, attachment=75, kin=kin_of(Mother=_lp_be), nutrition=92),
        yk('marisa', bank_dx(4) - 2, 4, 'lp_bc', uuid=_lp_bc, aquatic=True, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=24, friendliness=74, attachment=80, kin=kin_of(Mother=_lp_be), nutrition=92),
        # Launch the three hat boats straight into open calm water (depth >= 2).
        afloat_now('lp_am', water_at(-2, 5), True, sel('lp_ab'), food=6, stick=True),
        afloat_now('lp_ad', water_at(-5, 11), True, sel('lp_ac'), food=6, stick=True),
        afloat_now('lp_be', water_at(3, 8), True, sel('lp_bb'), food=6, stick=True),
        # Land Family C on the west bank.
        yk_on_nest('reimu', -11, -1, 'lp_cm', large=True, uuid=_lp_cm, boldness=86, friendliness=95, attachment=86,
                   kin=kin_of(Partner=_lp_cd), nutrition=92, energy=95),
        yk('alice', -8, 1, 'lp_cd', uuid=_lp_cd, boldness=16, friendliness=16, attachment=38,
           kin=kin_of(Partner=_lp_cm), nutrition=92, energy=95),
        yk('reimu', -10, 2, 'lp_cc', uuid=_lp_cc, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=50, friendliness=82, attachment=68, kin=kin_of(Mother=_lp_cm, Father=_lp_cd), nutrition=90),
        yk('alice', -12, 2, 'lp_ct', uuid=_lp_ct, stage='teen', boldness=92, friendliness=28, attachment=16,
           kin=kin_of(Mother=_lp_cm, Father=_lp_cd), nutrition=90, energy=92),
        yk('reimu', -9, -2, 'lp_cb', uuid=_lp_cb, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=30, friendliness=75, attachment=80, kin=kin_of(Mother=_lp_cm, Father=_lp_cd), nutrition=90),
    ],
    at_spawn=[
        *(home(n, -11, -1) for n in ('lp_cm', 'lp_cd', 'lp_cb')),
        *_couples(('lp_am', 'lp_ad'), ('lp_cm', 'lp_cd')),
    ],
    env=DAY, vantage=(-16, 9, -108, 12), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 3. 街区公园 (park)
_pk_x, _pk_z = BY_ID['park'].anchor
_pk_ids = {k: uid('life_park', k) for k in (
    'marisa_bold', 'reimu_mom', 'reimu_baby', 'reimu_child',
    'chen_bully', 'patch_elder', 'myon_teen', 'alice_cool',
    'kid_shy', 'kid_bold', 'baby_stray',
)}
_pk_bin_stock = [('minecraft:apple', 4), ('minecraft:carrot', 6), ('mcyukkuri:oil_grain_budget', 6), ('minecraft:bread', 3)]
_pk_bin_lines = []
for _bx, _bz, _tipped, _stock in ((-4, -1, False, _pk_bin_stock), (6, 1, False, _pk_bin_stock), (-10, 5, True, _pk_bin_stock)):
    _items = ','.join(f'{{Slot:{i}b,id:"{item_id}",count:{cnt}}}' for i, (item_id, cnt) in enumerate(_stock))
    _pk_bin_lines.append(block(_bx, 0, _bz, f'mcyukkuri:garbage_bin[facing=south,tipped={str(_tipped).lower()}]'))
    _pk_bin_lines.append(f'data merge block ~{_bx} ~ ~{_bz} {{Items:[{_items}]}}')

add('life_park', 'park', '街区公园', '街区公园生活区',
    '流浪油群聚在游具、草坪与街道边，居民往来路过并留下垃圾桶余粮，浆果与草丛自行长回',
    '自由逛看（无脚本）', [
        *_pk_bin_lines,
        # Shelters for strays (west hedge & south lot) plus nests under the roofed pavilion (-22, -19).
        *[block(x, 0, z, f'mcyukkuri:cardboard_shelter[facing=south,part={dx + 12 + 25 * dy}]')
          for x0, z0 in ((-14, 10), (-26, -6))
          for dy in range(2) for dx in range(-1, 2)
          for x, z in ((x0 + dx, z0),)],
        *large_nest(-23, -19, 'mcyukkuri:large_yukkuri_nest'),
        rolling_toy('mcyukkuri:yarn_ball', 3, -11, 'pk_yarn'),
        rolling_toy('mcyukkuri:glass_marble', 10, -11, 'pk_marble'),
        # Landmarks so the strolling residents roam through the park and along the street.
        'summon minecraft:marker ~9.5 ~ ~-2.5 {Tags:["mcy_park_walk"]}',
        'summon minecraft:marker ~-5.5 ~ ~3.5 {Tags:["mcy_yard_street"]}',
        *_meadow_food(-28, -26, 28, -3, bushes=[(-28, -14), (-16, -12), (2, -14), (26, -14)], seed=409),
        *_meadow_food(-28, 7, 28, 17, bushes=[(-20, 12), (16, 12)], seed=419),
        box(-4, 0, 9, 4, 2, 16, 'minecraft:air'),
        *_life_board('life_park', -2, 10, ['街区公园生活区', '流浪油与游具乐园', '路过居民会投余粮', '草果自行生长']),
        # Passing humans (ordinary AI, varied attitudes).
        human('caretaker_sister', -2, 3, 'pk_h_caring', 0, attitude=1, grain=4, yaw=-90),
        f'data merge entity {sel("pk_h_caring")} {{HumanHome:{_pack_pos(_pk_x - 2, FEET, _pk_z + 5)}L,StreetHomePause:-600}}',
        human('caretaker_brother', 8, 3, 'pk_h_neutral', 0, attitude=2, grain=2, yaw=90),
        f'data merge entity {sel("pk_h_neutral")} {{HumanHome:{_pack_pos(_pk_x + 8, FEET, _pk_z + 5)}L,StreetHomePause:-600}}',
        human('oniisan', -14, 3, 'pk_h_gruff', 0, attitude=0, grain=0, yaw=-90),
        f'data merge entity {sel("pk_h_gruff")} {{HumanHome:{_pack_pos(_pk_x - 14, FEET, _pk_z + 5)}L,StreetHomePause:-600}}',
        # Strays & families (11 yukkuri, all ages, wide personalities).
        yk('marisa', -2, -3, 'pk_marisa_bold', uuid=_pk_ids['marisa_bold'], lead=True,
           boldness=92, friendliness=20, attachment=16, intelligence=62, self_control=35,
           nutrition=68, energy=95, extra='YukkuriPet:{TownRoots:1b}'),
        yk('marisa', -3, -3, 'pk_baby_stray', uuid=_pk_ids['baby_stray'], stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=55, friendliness=65, attachment=70, kin=kin_of(Mother=_pk_ids['marisa_bold']),
           nutrition=85, extra='YukkuriPet:{TownRoots:1b}'),
        yk_on_nest('reimu', -23, -19, 'pk_reimu_mom', large=True, uuid=_pk_ids['reimu_mom'],
                   boldness=12, friendliness=92, attachment=92, intelligence=60, self_control=80,
                   nutrition=90, energy=92, extra='YukkuriPet:{TownRoots:1b}'),
        yk('reimu', -21, -16, 'pk_reimu_baby', uuid=_pk_ids['reimu_baby'], stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=20, friendliness=85, attachment=90, kin=kin_of(Mother=_pk_ids['reimu_mom']),
           nutrition=88, extra='YukkuriPet:{TownRoots:1b}'),
        yk('reimu', -23, -16, 'pk_reimu_child', uuid=_pk_ids['reimu_child'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=24, friendliness=85, attachment=88, kin=kin_of(Mother=_pk_ids['reimu_mom']),
           nutrition=88, extra='YukkuriPet:{TownRoots:1b}'),
        yk('chen', 12, -12, 'pk_chen_bully', uuid=_pk_ids['chen_bully'],
           boldness=84, friendliness=12, attachment=14, intelligence=48, self_control=25,
           nutrition=78, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:80,Affection:10}'),
        yk('patchouli', -4, -14, 'pk_patch_elder', uuid=_pk_ids['patch_elder'], fam=_ELDER_FAM,
           boldness=18, friendliness=76, attachment=58, intelligence=85, self_control=82,
           nutrition=88, energy=85, extra='YukkuriPet:{TownRoots:1b}'),
        yk('myon', 18, -11, 'pk_myon_teen', uuid=_pk_ids['myon_teen'], stage='teen',
           boldness=68, friendliness=62, attachment=32,
           nutrition=88, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:75,Affection:10}'),
        yk('alice', -9, -6, 'pk_alice_cool', uuid=_pk_ids['alice_cool'],
           boldness=46, friendliness=34, attachment=14, intelligence=74, self_control=55,
           nutrition=82, energy=92, extra='YukkuriPet:{TownRoots:1b}'),
        yk('alice', -8, -6, 'pk_kid_shy', uuid=_pk_ids['kid_shy'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=14, friendliness=86, attachment=82, kin=kin_of(Mother=_pk_ids['alice_cool']),
           nutrition=86, extra='YukkuriPet:{TownRoots:1b}'),
        yk('marisa', 5, -10, 'pk_kid_bold', uuid=_pk_ids['kid_bold'], stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=90, friendliness=88, attachment=42,
           nutrition=88, energy=95, extra='YukkuriPet:{TownRoots:1b},YukkuriDailyLife:{Boredom:80,Affection:10}'),
    ],
    at_spawn=[
        *(home(n, -23, -19) for n in ('pk_reimu_mom', 'pk_reimu_baby')),
    ],
    env=DAY, spot='gate', vantage=(0, 14, 180, 12), life_area=True, smoke=_life_smoke())


# ---------------------------------------------------------------------------------------------------- 4. 河岸混居 (riverbank)
_rb_pm, _rb_pd, _rb_pt = (uid('life_riverbank', k) for k in ('pm', 'pd', 'pt'))
_rb_bm, _rb_bd, _rb_nb1, _rb_nb2, _rb_nb3 = (uid('life_riverbank', k) for k in ('bm', 'bd', 'nb1', 'nb2', 'nb3'))
_rb_or, _rb_el = (uid('life_riverbank', k) for k in ('or', 'el'))
_rb_am, _rb_ad, _rb_ab = (uid('life_riverbank', k) for k in ('am', 'ad', 'ab'))
_rb_px, _rb_pz = BY_ID['pond'].bank[0], BY_ID['pond'].bank[2]
_rb_den_cmds, _rb_den_door = den(_rb_px - 11, _rb_pz + 13, half=2, length=4)
_rb_den_rel = (_rb_den_door[0] - _rb_px, _rb_den_door[2] - _rb_pz)

add('life_riverbank', 'pond', '河岸混居', '河岸混居生活区',
    '陆生与水生邻里共居河岸：有怀孕的母油、刚出生的幼崽群、孤儿与老人',
    '自由逛看（无脚本）', [
        *BY_ID['pond'].biome_commands(),
        *pond_rim_seagrass(every=1),
        *_pond_kelp(every=4),
        *_nest_shed(-10, -1, half=3, height=3, large=True),
        *_nest_shed(-9, -13, half=3, height=3, large=True),
        *_nest_shed(-19, 13, half=3, height=3, large=True),
        *_rb_den_cmds,
        *_meadow_food(-22, -20, -2, 18,
                      bushes=[(-15, -4), (-14, 4), (-5, -10), (-15, -16), (-6, 15), (-18, 10)], seed=523),
        box(-20, 0, 2, -13, 2, 8, 'minecraft:air'),
        *_life_board('life_riverbank', -16, 3, ['河岸混居生活区', '陆水邻里与孕妇', '新生幼崽 孤儿 老人', '草果水草自行维持'], facing='west'),
        # Land Family 1: pregnant mother + bold caring father + teen (13 living + 2 unborn <= localPopulationCap 16).
        yk_on_nest('reimu', -11, -2, 'rb_pm', large=True, uuid=_rb_pm, lead=True,
                   boldness=42, friendliness=90, attachment=90, intelligence=66, self_control=74,
                   kin=kin_of(Partner=_rb_pd), nutrition=100, energy=100),
        yk('marisa', -8, -1, 'rb_pd', uuid=_rb_pd,
           boldness=84, friendliness=70, attachment=82, intelligence=62, self_control=68,
           kin=kin_of(Partner=_rb_pm), nutrition=100, energy=100),
        yk('reimu', -9, 1, 'rb_pt', uuid=_rb_pt, stage='teen',
           boldness=62, friendliness=50, attachment=42, kin=kin_of(Mother=_rb_pm, Father=_rb_pd), nutrition=92, energy=92),
        f'yukkuri scenario birth {sel("rb_pm")} {sel("rb_pd")} pregnant "0.14,0.16"',
        # Land Family 2: Alice + Chen + newborn brood (3 babies).
        yk_on_nest('alice', -10, -14, 'rb_bm', large=True, uuid=_rb_bm,
                   boldness=48, friendliness=86, attachment=94, intelligence=70, self_control=76,
                   kin=kin_of(Partner=_rb_bd), nutrition=95, energy=95),
        yk('chen', -7, -13, 'rb_bd', uuid=_rb_bd,
           boldness=88, friendliness=24, attachment=20, intelligence=45, self_control=32,
           kin=kin_of(Partner=_rb_bm), nutrition=95, energy=95),
        yk('alice', -10, -11, 'rb_nb1', uuid=_rb_nb1, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=20, friendliness=80, attachment=90, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90),
        yk('chen', -9, -11, 'rb_nb2', uuid=_rb_nb2, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=75, friendliness=55, attachment=60, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90),
        yk('alice', -8, -11, 'rb_nb3', uuid=_rb_nb3, stage='baby', share=0.0, childhood=CHILDHOOD_CRAWLING_READY,
           boldness=45, friendliness=70, attachment=82, kin=kin_of(Mother=_rb_bm, Father=_rb_bd), nutrition=90),
        # Orphan child in the south-west earth den; old Patchouli in her own shelter beside it.
        yk('reimu', -11, 14, 'rb_or', uuid=_rb_or, stage='child', childhood=CHILDHOOD_HOPPING,
           boldness=16, friendliness=80, attachment=92, nutrition=85, energy=90),
        yk_on_nest('patchouli', -20, 12, 'rb_el', large=True, uuid=_rb_el, fam=_ELDER_FAM,
                   boldness=26, friendliness=84, attachment=66, intelligence=86, self_control=88, nutrition=90, energy=88),
        # Water neighbours: aquatic Marisa family on hat boats (father solo so his hat stays well below its load limit).
        yk('marisa', bank_dx(0), 0, 'rb_am', uuid=_rb_am, aquatic=True, yaw=-90,
           boldness=76, friendliness=74, attachment=84,
           kin=kin_of(Partner=_rb_ad), nutrition=95, energy=95),
        yk('marisa', bank_dx(-4), -4, 'rb_ad', uuid=_rb_ad, aquatic=True, yaw=-90,
           boldness=28, friendliness=16, attachment=18,
           kin=kin_of(Partner=_rb_am), nutrition=95, energy=95),
        yk('marisa', bank_dx(0) - 1, 0, 'rb_ab', uuid=_rb_ab, aquatic=True, stage='baby', childhood=CHILDHOOD_CRAWLING_READY,
           boldness=30, friendliness=72, attachment=80, kin=kin_of(Mother=_rb_am, Father=_rb_ad), nutrition=92),
        afloat_now('rb_am', water_at(0, 5), True, sel('rb_ab'), food=6, stick=True),
        afloat_now('rb_ad', water_at(-4, 11), True, sel('rb_ad'), food=6, stick=True),
    ],
    at_spawn=[
        *(home(n, -11, -2) for n in ('rb_pm', 'rb_pd')),
        *(home(n, -10, -14) for n in ('rb_bm', 'rb_bd', 'rb_nb1', 'rb_nb2', 'rb_nb3')),
        home('rb_or', *_rb_den_rel),
        home('rb_el', -20, 12),
        *_couples(('rb_pm', 'rb_pd'), ('rb_bm', 'rb_bd'), ('rb_am', 'rb_ad')),
    ],
    env=DAY, vantage=(-19, 6, -98, 12), life_area=True, smoke=_life_smoke())

_number_scenes()
