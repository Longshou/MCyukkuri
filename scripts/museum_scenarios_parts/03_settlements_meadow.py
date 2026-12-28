# ====================================================================================================== biome settlements
def settlement(plot, kind, seen):
    from museum_fields import BIOME_PLOTS
    entry = next(p for p in BIOME_PLOTS if p[0] == plot)
    title = entry[5]
    where = ('家家的洞挖进后面的山坡，洞口朝着你面前的空地' if entry[6]
             else '这样的地方平时不会有聚落，这里摆一处，只为看寒冷／炎热时的生活；洞口两侧用土堆补起'
             if plot in ('snow', 'desert') else '平地上没有山坡，洞口两侧和洞顶用土堆补起')
    add(f'settle_{plot}', 'biomes', seen, seen,
        f'{title}的{"村落" if kind == "village" else "小群"}：{where}；近处低一点的地方是浅浅的嗯嗯坑。看它们进出洞口、采草存粮、串门；季节、成员和住所随地方不同',
        '数分钟（可倍速）', [f'yukkuri settlement spawn {kind} ~ ~ ~', LEAD_ANY], env=DAY, spot=plot,
        vantage=(0, 24, 180, 12) if kind == 'village' else (0, 16, 180, 12), retry='先“清空本场地”再按一次',
        reads=[('读聚落场地与嗯嗯坑', 'yukkuri settlement site info'), ('读场地勘测', 'yukkuri settlement site check')],
        smoke=dict(ticks=3000, expect=[r'\[habitat\][^\n]* home chosen'], forbid=[r'\[body\][^\n]* invariant\b']))


for _plot, _kind, _seen in (('forest', 'village', '秋·森林村落，洞挖进山坡'), ('plains', 'village', '春·平原村落，平地补土做洞'),
                            ('taiga', 'band', '秋·针叶林：深洞小群，存粮更多'), ('cherry', 'band', '春·樱花林：落花瓣的软土洞岸'),
                            ('hills', 'band', '秋·风袭丘陵：岩石洞穴小群'), ('savanna', 'band', '夏·热带草原：干土洞岸小群'),
                            ('snow', 'band', '冬·雪原小群的寒冷生活'), ('desert', 'band', '夏·沙漠小群的炎热生活')):
    settlement(_plot, _kind, _seen)

_mixed_x, _mixed_z = BY_ID['biomes'].spots['plains']
add('settle_mixed_dens', 'biomes', '同一聚落的山洞与平地土丘洞', '山洞与平地土丘洞',
    '同一个聚落里，左边人家的洞挖进坡面，右边人家的洞在平地的圆土丘里。看两户从空地进出各自的洞口，在洞里休息和存粮',
    '数分钟（可倍速）', [
        # Keep the clearing and the east side level. The north bank backs the hall; the west bank backs one household.
        *[box(-3, y, -12, 3, y, -6 - y, 'minecraft:grass_block') for y in range(3)],
        *[box(-12, y, -2, -5 - y, y, 2, 'minecraft:grass_block') for y in range(3)],
        'yukkuri settlement spawn demo ~ ~ ~', LEAD_ANY], env=DAY, spot='plains', vantage=(0, 14, 180, 12),
    retry='先“清空本场地”再按一次', reads=[('读两种住所的场地勘测', 'yukkuri settlement site check')],
    smoke=dict(ticks=3000, expect=[r'\[habitat\][^\n]* home chosen',
               *[rf'\[habitat\][^\n]* home chosen [^\n]*home=BlockPos\{{x={_mixed_x + dx}, y={FEET}, z={_mixed_z}\}} bed='
                 for dx in (-4, 4)], r'MCYSMOKE_MIXED_DEN_ROOFS', r'MCYSMOKE_MIXED_DEN_SITE_OK'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               commands=[(1, 'execute if block ~-5 ~2 ~ minecraft:grass_block if block ~-5 ~3 ~ minecraft:air '
                             'if block ~5 ~4 ~ minecraft:grass_block run say MCYSMOKE_MIXED_DEN_ROOFS'),
                         (2, 'execute store success score #mixed_den_site museum run yukkuri settlement site check'),
                         (3, 'execute if score #mixed_den_site museum matches 1 '
                             'if entity @e[tag=scn_lead,distance=..12] run say MCYSMOKE_MIXED_DEN_SITE_OK')],
               readout=['yukkuri settlement site check']))

# Three demonstrations on separate ground south of a vacant demo site, each with its own target: the size comparison, the
# merge/spill pair, and a stall that holds only the toilet and its user, so no actor can reach another's target.
add('waste_demo', 'biomes', '粪便管理：排量、合并、溢出、衰减与马桶', '粪便管理',
    '①多少：左边空地上，一只成油自己排一份，身旁的新生赤油排的只有极小的一粒，走近才看得见。②堆起来：右边那格已有一大堆，两只成油各排一份，第一份把格子填满，第二份溢到旁边一格。'
    '③马桶：最右边玻璃小间里的橙自己走进去坐下，马桶随后满了。④变小：约 30 秒后露天的屎堆陆续缩小消失，嗯嗯坑里的不动。⑤收取：走到坑边，潜行＋空手右键坑里那堆，只收走整份，剩下半份。',
    '约 2 分钟', [
        'yukkuri settlement site vacant demo ~ ~ ~',
        block(3, 0, 18, 'mcyukkuri:yukkuri_poop'), 'data merge block ~3 ~ ~18 {Volume:7.0d}',
        block(-7, 0, 14, 'mcyukkuri:yukkuri_poop'), 'data merge block ~-7 ~ ~14 {Volume:1.0d}',
        block(6, -1, 6, 'mcyukkuri:yukkuri_poop'), 'data merge block ~6 ~-1 ~6 {Volume:1.5d}',
        block(8, 0, 16, 'mcyukkuri:yukkuri_toilet'), 'data merge block ~8 ~ ~16 {Waste:7.0d}',
        # A three-high glass stall closes the toilet to every other actor and still lets the player watch in.
        box(7, 0, 15, 9, 2, 15, 'minecraft:glass_pane'),
        box(7, 0, 19, 9, 2, 19, 'minecraft:glass_pane'),
        box(7, 0, 16, 7, 2, 18, 'minecraft:glass_pane'),
        box(9, 0, 16, 9, 2, 18, 'minecraft:glass_pane'),
        # The adult stands nearer the viewpoint than the infant, so the shot's own measure is taken on a full-size body.
        yk('reimu', -2, 18, 'waste_demo_adult', bladder=95, yaw=180),
        yk('reimu', -4, 18, 'baby', stage='baby', bladder=95, yaw=180),
        # Each merge actor stands in its own cell just short of the shared edge, facing away: its rear outlet hangs over the heap cell.
        yk('reimu', 3.0, 17.2, 'merge_n', bladder=95, yaw=180),
        yk('chen', 8.0, 18.0, 'user', bladder=95, yaw=180)],
    env={**DAY, 'random_tick_window': (580, 1220, 200)}, spot='plains', vantage=(1, 25, 180, 8),
    retry='先“清空本场地”再按一次',
    note='约 30 秒至 90 秒提高随机刻速度演示露天衰减，随后恢复默认速度；随机刻只在你站在场边时才走。',
    late=[yk('reimu', 3.6, 18.0, 'merge_w', bladder=95, yaw=270)],
    reads=[('读合并那格（7→8 满格）', 'data get block ~3 ~ ~18 Volume'),
           ('读溢出的西邻格（1 份）', 'data get block ~2 ~ ~18 Volume'),
           ('读成油裸地那份（1.0）', 'data get block ~-2 ~ ~18 Volume'),
           ('读新生赤油那份（约 0.006）', 'data get block ~-4 ~ ~18 Volume'),
           ('读露天野堆（会衰减消失）', 'data get block ~-7 ~ ~14 Volume'),
           ('读嗯嗯坑存量（收取前 1.5，收取后 0.5）', 'yukkuri settlement site info'),
           ('读马桶存量（7→8 满）', 'data get block ~8 ~ ~16 Waste')],
    capture=dict(shots=(1, 40, 200, 600, 1400, 2000), sequences=((20, 200, 4),)),
    smoke=dict(ticks=900,
               expect=[r'\[needs\][^\n]*poop placed [^\n]*overflow=false', r'\[needs\][^\n]*poop placed [^\n]*overflow=true',
                       r'\[needs\] chen [^\n]*relieved source=facility',
                       r'MCYSMOKE_MERGE_GROWN', r'MCYSMOKE_SPILL_PLACED', r'MCYSMOKE_ADULT_UNIT', r'MCYSMOKE_BABY_SPEC',
                       r'MCYSMOKE_TOILET_FULL'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* in wall', r'\[body\][^\n]* death settled',
                       r'\[needs\] reimu [^\n]*relieved source=facility'],
               commands=[(500, 'execute store result score #waste_m museum run data get block ~3 ~ ~18 Volume 1000'),
                         (501, 'execute if score #waste_m museum matches 8000 run say MCYSMOKE_MERGE_GROWN'),
                         (502, 'execute store result score #waste_w museum run data get block ~2 ~ ~18 Volume 1000'),
                         (503, 'execute if score #waste_w museum matches 1000 run say MCYSMOKE_SPILL_PLACED'),
                         (504, 'execute store result score #waste_a museum run data get block ~-2 ~ ~18 Volume 1000'),
                         (505, 'execute if score #waste_a museum matches 900..1000 run say MCYSMOKE_ADULT_UNIT'),
                         (506, 'execute store result score #waste_b museum run data get block ~-4 ~ ~18 Volume 1000000'),
                         (507, 'execute if score #waste_b museum matches 1000..40000 run say MCYSMOKE_BABY_SPEC'),
                         (508, 'execute store result score #waste_t museum run data get block ~8 ~ ~16 Waste 10'),
                         (509, 'execute if score #waste_t museum matches 80 run say MCYSMOKE_TOILET_FULL')],
               readout=['data get block ~-7 ~ ~14 Volume', 'yukkuri settlement site info', 'gamerule randomTickSpeed']))

# The waste pit in use: a hill-foot band whose adults all need to go soon after they have moved in.
_PIT_ADULTS = '@e[type=#mcylab:yukkuri,distance=..30]'
_PIT_READS = [('读聚落场地、嗯嗯坑存量与奴隶', 'yukkuri settlement site info'), ('读群体成员与奴隶数', 'yukkuri settlement info')]
_TRIP = re.compile(r'(?:toilet pit trip start|pit slave return start) pit=BlockPos\{x=-?\d+, y=(-?\d+), z=-?\d+\}')


def pit_level(window):
    """The pit must sit at the field's standing level: 634e32879 dropped the scene's plot anchor, which planned the pit on a
    neighbouring plot's hill crest eight blocks up (y=72), so every trip and every slave walk ended in 'reason=no_path'."""
    for line in window.splitlines():
        match = _TRIP.search(line)
        if match and not FEET - 2 <= int(match[1]) <= FEET:
            return 'pit off the field level: ' + line.strip()
    return None


def pit_trip(window):
    problem = pit_level(window)
    if problem: return problem
    if re.search(r'toilet pit refused reason=no_path', window): return 'a member could not walk from its burrow or the slope to the pit'
    return None if re.search(r'toilet pit edge reached\b', window) else 'no member reached the pit edge'


def slave_token(window):
    found = re.search(r'\[settlement\] (\w+) #(\d+)[^\n]*pit slave ', window)
    return None if found is None else f'{found[1]} #{found[2]} '


def colony_death(window):
    found = re.search(r'\[body\][^\n]* death settled[^\n]*', window)
    return None if found is None else 'a colony member died: ' + found.group(0).strip()


def slave_survives(window):
    """Three real days with a supplied pit: the slave itself must not reach distress, break, starve or die, and no colony member dies."""
    problem = pit_level(window)
    if problem: return problem
    if not re.search(r'pit slave (?:eats droppings [^\n]*nutrition=|hungry reason=no_droppings)', window):
        return 'the slave neither took a portion nor reported an empty pit'
    token = slave_token(window)
    if token is None: return 'no slave line to identify the slave'
    ticks = [int(tick) for tick in re.findall(r' t=(\d+) ', window)]
    start, end = min(ticks), max(ticks)
    meals = [int(tick) for tick in re.findall(token.replace('#', r'\#') + r'uuid=\S+ t=(\d+)[^\n]*pit slave eats droppings', window)]
    for line in window.splitlines():
        if token in line and re.search(r'non-yukkuri onset|died of non-yukkuri|stage \w+ -> (?:distress|non_yukkuri_\w+)|starvation damage|death settled', line):
            return 'the slave fell: ' + line.strip()
    # The scene makes it a slave without a word; long after that a member at the pit still gives it a real order. Whether there is
    # anything to clean near that member's home is the colony's own affair: with a slave in the pit they mostly walk there.
    if not re.search(token.replace('#', r'\#') + r'uuid=\S+ t=\d+[^\n]* cleanup ordered\b', window): return 'nobody ordered the slave to clean'
    if not meals: return 'the slave never took a portion'
    if meals[-1] < start + (end - start) * 2 // 3: return f'the slave stopped eating at t={meals[-1]} of {start}..{end}'
    return colony_death(window)


add('settle_pit', 'biomes', '成员走到嗯嗯坑沿排泄', '成员走到嗯嗯坑沿排泄',
    '森林山脚的小群住下约 10 秒后，大家先后有了便意：看它们各自从洞里走到前方低处的嗯嗯坑，只站在坑沿、背对坑口排泄，不跳进凹地。每次都真的在坑里落下一堆，堆随份数变大，满了就落到旁边一格。'
    '洞口和空地上不会有。约 80 秒时再来一轮。',
    '约 1–3 分钟', ['yukkuri settlement spawn band ~ ~ ~', LEAD_ANY],
    env=DAY, spot='forest', vantage=(0, 16, 180), retry='先“清空本场地”再按一次', note='待验证：新场景，尚未在游戏里实测。',
    # A full bladder far from the pit is let go on the spot by a member without the self-control to hold it (designed), so the
    # ones that are to be seen walking start with a lot of it.
    late=[Retry(f'execute as {_PIT_ADULTS} run yukkuri status set @s personality.self_control 80', _PIT_ADULTS, tries=1, first=190),
          Retry(f'execute as {_PIT_ADULTS} run yukkuri status set @s needs.bladder 90', _PIT_ADULTS, tries=1, first=200),
          Retry(f'execute as {_PIT_ADULTS} run yukkuri status set @s needs.bladder 90', _PIT_ADULTS, tries=1, first=1600)],
    reads=[*_PIT_READS, ('读一只成员的便意', 'yukkuri status @e[tag=scn_lead,limit=1,distance=..40] raw')],
    capture=dict(shots=(1, 40, 200, 600, 1600, 2000), sequences=((240, 440, 2), (1640, 1740, 2))),
    smoke=dict(ticks=2600, expect=[r'\[needs\][^\n]* toilet pit trip start\b'],
               forbid=[r'\[body\][^\n]* invariant\b'], verify=pit_trip))

# The same pit with one grown member already its slave (record set the way five rejections leave it, hat gone for good):
# nothing is scripted after that: the goal, the walk back, the meals and the others' reactions are the ordinary ones.
_DEMO_SUBJECT = '@e[type=#mcylab:yukkuri,tag=mcyukkuri.demo_subject,distance=..30,limit=1,sort=nearest]'
_SLAVE = '@e[tag=scn_slave,distance=..70,limit=1]'
_HARSH = '@e[type=#mcylab:yukkuri,tag=!scn_slave,distance=..70]'
# Only grown members are prompted: a juvenile's drop is a fraction of a portion and cannot stock the pit.
_COLONY_ADULT_FILTER = 'type=#mcylab:yukkuri,tag=!scn_slave,distance=..30,nbt={YukkuriFamily:{Stage:"ADULT"}}'
_COLONY_ADULTS = f'@e[{_COLONY_ADULT_FILTER}]'
_COLONY_RELIEVES = f'execute as @e[{_COLONY_ADULT_FILTER},limit=1,sort=random] run yukkuri status set @s needs.bladder 90'
# Food for a whole multi-day window cannot be dropped items (they despawn after five minutes): it is the real meadow of the
# plot's bare ground outside the settlement's own little grazing ring. One tuft gives one 20-point meal and grows back in
# half a day, so about two thousand tufts carry five or six adults (one meal each ~500 ticks) through the run; nothing is
# refilled by a command. The burrow hill stays bare, so a member that walks up it still has to come down to eat.
_PIT_MEADOW = ['fill ~-30 64 ~12 ~30 64 ~30 minecraft:short_grass keep',
               'fill ~-30 64 ~-11 ~-12 64 ~11 minecraft:short_grass keep',
               'fill ~12 64 ~-11 ~30 64 ~11 minecraft:short_grass keep']
add('settle_pit_slave', 'biomes', '嗯嗯奴隶在坑里吃排泄物', '嗯嗯奴隶在坑里吃排泄物',
    '同一处山脚小群，约 6 秒后第一户的一位成体失去头饰，成了嗯嗯奴隶。看它被留在嗯嗯坑里，被带出去清扫后也自己走回；它的孩子由其他成员照看。它饿了才从坑里取一份吃，坑里没有就去坑边捡，哪里都没有才真的挨饿。'
    '其他成员来排泄时，严厉的会露出嫌恶，它含泪、弄脏。它一直是不安、含泪、脏脏的，但不会发疯。',
    '约 2–5 分钟（可倍速）', ['fillbiome ~-22 56 ~-22 ~22 100 ~22 minecraft:forest', 'yukkuri settlement spawn demo ~ ~ ~',
                       f'tag {_DEMO_SUBJECT} add scn_slave', *_PIT_MEADOW, LEAD_ANY],
    env=DAY, spot='forest', vantage=(0, 16, 180), retry='先“清空本场地”再按一次', note='待验证：新场景，尚未在游戏里实测。',
    late=[Retry(f'yukkuri status set {_SLAVE} accessory.state burn', _SLAVE, tries=1, first=140),
          Retry(f'yukkuri settlement slave {_SLAVE}', _SLAVE, tries=1, first=180),
          # The colony that keeps a slave is the harsh, dim-witted one that cannot see past the missing hat.
          Retry(f'execute as {_HARSH} run yukkuri status set @s personality.friendliness 20', _PIT_ADULTS, tries=1, first=200),
          Retry(f'execute as {_HARSH} run yukkuri status set @s personality.intelligence 30', _PIT_ADULTS, tries=1, first=210),
          # The pit is the slave's only food: the generated colony's own self-control decides whether it walks to the pit
          # edge or soils the burrow ground. It only starts mid-cycle rather than twenty thousand ticks from its first
          # natural pit trip.
          Retry(f'execute as {_COLONY_ADULTS} run yukkuri status set @s needs.bladder 50', _PIT_ADULTS, tries=1, first=230)],
    reads=[*_PIT_READS, ('读奴隶（营养、便意、卫生、不安）', f'yukkuri status {_SLAVE} raw')],
    # The meal only follows a real heap: the slave starts mid-cycle at the members' usual fed level (60) and reaches the
    # hungry line (50) about a thousand ticks in, as the colony makes its first pit trips; nothing is conjured. Three in-game days
    # of real days follow, with the colony relieving at the pit as it does by itself; the slave must still be alive and sane.
    smoke=dict(ticks=72000,
               commands=[(300, f'execute as {_SLAVE} run yukkuri status set @s needs.nutrition 60')],
               expect=[r'\[settlement\][^\n]* pit slave back in pit\b', r'\[mind\][^\n]* stage calm -> uneasy \(unease 3'],
               forbid=[r'pit slave meal refused', r'\[body\][^\n]* invariant\b', r'hatless outcome role=MEMBER'],
               verify=slave_survives))

# The origin loop with no scene special case: one grown member loses its accessory for good and the colony's own harsh
# members reject it, the fifth rejection makes it the colony's 嗯嗯奴隶. Nothing is scripted after the hat is gone.
_TARGET = '@e[tag=scn_target,distance=..70,limit=1]'
_OTHERS = '@e[type=#mcylab:yukkuri,tag=!scn_target,distance=..70]'
add('settle_pit_drive', 'biomes', '失饰成员被拒五次成奴隶', '失饰成员被拒五次成奴隶',
    '同一处山脚小群：约 6 秒后第一户的一位成体永久失去头饰，其余成年成员都严厉、认不出没有头饰的它。看它被同群成员一次次拒斥，第五次后成为嗯嗯奴隶，自己走进嗯嗯坑，身上越来越脏。'
    '一群最多一只奴隶：已经有了的话，再失去头饰的只会被赶走。',
    '约 2–4 分钟（可倍速）', ['fillbiome ~-22 56 ~-22 ~22 100 ~22 minecraft:forest', 'yukkuri settlement spawn demo_adults ~ ~ ~',
                       f'tag {_DEMO_SUBJECT} add scn_target', *_PIT_MEADOW, LEAD_ANY],
    env=DAY, spot='forest', vantage=(0, 16, 180), retry='先“清空本场地”再按一次', note='待验证：新场景，尚未在游戏里实测。',
    late=[Retry(f'yukkuri status set {_TARGET} personality.friendliness 70', _TARGET, tries=1, first=130),
          Retry(f'yukkuri status set {_TARGET} personality.self_control 60', _TARGET, tries=1, first=135),
          Retry(f'yukkuri status set {_TARGET} personality.attachment 60', _TARGET, tries=1, first=140),
          Retry(f'execute as {_OTHERS} run yukkuri status set @s personality.friendliness 20', _PIT_ADULTS, tries=1, first=145),
          Retry(f'execute as {_OTHERS} run yukkuri status set @s personality.self_control 100', _PIT_ADULTS, tries=1, first=146),
          Retry(f'execute as {_OTHERS} run yukkuri status set @s personality.intelligence 30', _PIT_ADULTS, tries=1, first=150),
          Retry(f'yukkuri status set {_TARGET} accessory.state burn', _TARGET, tries=1, first=160),
          Retry(_COLONY_RELIEVES, _PIT_ADULTS, tries=1, first=400),
          Retry(_COLONY_RELIEVES, _PIT_ADULTS, tries=1, first=1400),
          Retry(_COLONY_RELIEVES, _PIT_ADULTS, tries=1, first=2400),
          Retry(_COLONY_RELIEVES, _PIT_ADULTS, tries=1, first=3400)],
    reads=[*_PIT_READS, ('读目标的角色、脏污与身份', f'yukkuri status {_TARGET} raw')],
    smoke=dict(ticks=20000,
               commands=[(tick, _COLONY_RELIEVES) for tick in range(400, 20000, 600)],
               readout=[f'yukkuri status {_TARGET} raw'],
               expect=[r'\[settlement\][^\n]* hatless outcome role=UNUN_SLAVE\b', r'\[settlement\][^\n]* pit slave (?:return start|back in pit)\b'],
               forbid=[r'hatless outcome role=OUTCAST', r'\[body\][^\n]* invariant\b'],
               # The drive's own subject is the role and the walk into the pit; a colony death is reported last.
               verify=lambda window: pit_level(window) or colony_death(window)))

# ====================================================================================================== daily life meadow
# Peers snub visible dirt on a value- and cadence-driven chance: Contempt looks every IDLE_WAIT ticks at peers inside RANGE.
DIRT_SNUB = r'\[contempt\][^\n]* dirt snub target=\S+ dirt=[23]'
DIRT_SNUB_RANGE, DIRT_SNUB_LOOK = 6, 60


def _dirt_snub_verify(window, trace):
    """The peer snub is only demanded when a real look could see the dirt: the dirty individual stayed inside the look
    range of a peer for longer than one look interval (trace positions, one sample per tick)."""
    if re.search(DIRT_SNUB, window):
        return None
    washed = re.findall(r'\[interaction\] [^\n]*? uuid=([0-9a-f-]{36}) [^\n]*\bwash ', window)
    if not washed:
        return None  # the wash expectation already reports the missing wash, and the dirty actor is unknown
    dirty = washed[0]
    samples = {}
    for line in trace:
        if '[trace] ' not in line:
            continue
        try:
            row = json.loads(line.split('[trace] ', 1)[1])
        except ValueError:
            continue
        state = row.get('st') or {}
        if 'p' in state:
            samples.setdefault(row['t'], {})[row['u']] = state['p']
    longest = run = 0
    for tick in sorted(samples):
        here = samples[tick].get(dirty)
        run = run + 1 if here is not None and any(math.dist(here, p) <= DIRT_SNUB_RANGE
                                                 for uuid, p in samples[tick].items() if uuid != dirty) else 0
        longest = max(longest, run)
    if longest >= DIRT_SNUB_LOOK:
        return (f'dirt snub missing though the dirty individual stayed within {DIRT_SNUB_RANGE} blocks of a peer '
                f'for {longest} ticks')
    return None


add('care_attitude', 'meadow', '照料时的态度：洗涤与油粮', '照料时的态度：洗涤与油粮',
    '拿湿清洗布右键右边脏兮兮的灵梦，看它绷着身子防着你；旁边的橙走近时会嫌它脏，撇开脸。给正中舌肥、不太饿的强硬魔理沙递廉价油粮，它含一下就吐掉，再试高级油粮，它咽下去。左边那只一样舌肥，但是饿了，廉价油粮也吃。',
    '右键后看表情，约 2 秒吞咽', [
        yk('reimu', -7, 0, 'wash_shy', boldness=0, friendliness=75, hygiene=5, lead=True, also=('care_subject',)),
        set_status('wash_shy', 'marks.dirt', 3),
        yk('marisa', 0, 0, 'grain_proud', nutrition=50, boldness=100, friendliness=0, self_control=0, picky=95, also=('care_subject',)),
        yk('marisa', 7, 0, 'grain_hungry', nutrition=29, boldness=100, friendliness=0, self_control=0, picky=95, also=('care_subject',)),
        yk('chen', -5, 0, 'dirt_observer', friendliness=0, yaw=90, also=('care_subject',)),
    ], give=['minecraft:spyglass', 'mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]',
             'mcyukkuri:oil_grain_budget 4', 'mcyukkuri:oil_grain_premium 2'], env=DAY, vantage=(0, 11),
    reads=[('读脏污、卫生和态度', 'yukkuri status @e[tag=scn_care_subject,distance=..20] raw')],
    smoke=dict(ticks=280, forbid=[], commands=[
        (60, f'yukkuri scenario care_click {sel("grain_proud")} budget_grain'),
        (61, f'yukkuri scenario care_click {sel("grain_hungry")} budget_grain'),
        (160, f'yukkuri scenario care_click {sel("wash_shy")} wet_cloth'),
        (170, f'yukkuri scenario care_click {sel("grain_proud")} premium_grain'),
    ], expect=[r'\[interaction\][^\n]* wash player=\S+ response=guarded [^\n]*dirt=(?:3->2|2->1)',  # self-groom (42) beats mild DIRT answer (20) and may clean 3->2 before t=160
               r'\[meal\][^\n]* declined serving item=mcyukkuri:oil_grain_budget [^\n]*reason=taste',
               r'\[meal\][^\n]* spat item=mcyukkuri:oil_grain_budget ',
               r'\[meal\][^\n]* swallowed item=mcyukkuri:oil_grain_budget ',
               r'\[meal\][^\n]* swallowed item=mcyukkuri:oil_grain_premium '],
               verify=_dirt_snub_verify, verify_trace=True))

add('food_table', 'meadow', '食物表与多种喂食方式', '食物表与多种喂食方式',
    '面前三只性格不同的成体（左起：胆怯挑嘴的爱丽丝、温柔亲油的灵梦与她身旁的饿宝宝、大胆贪吃的魔理沙），前方摆着六种食物（嫩草、苹果、甜浆果、棕蘑菇、布丁、超辣油粮）和一个空食盆。',
    '约 1–3 分钟', [
        yk('alice', -6.5, 0, 'food_shy', uuid=uid('food_table', 'shy'), nutrition=57, boldness=15, friendliness=45, self_control=55, picky=72, yaw=0, lead=True, label='胆小谨慎·爱丽丝'),
        yk('reimu', 0, 0, 'food_polite', uuid=uid('food_table', 'polite'), nutrition=56, boldness=50, friendliness=88, attachment=80, self_control=78, picky=45, yaw=0, label='温柔亲油·灵梦'),
        yk('reimu', 0.9, 0.9, 'food_child', uuid=uid('food_table', 'child'), stage='baby', nutrition=24, yaw=180, label='饿宝宝'),
        f'yukkuri scenario kin {sel("food_polite")} {sel("food_child")} false',
        yk('marisa', 6.5, 0, 'food_bold', uuid=uid('food_table', 'bold'), nutrition=48, boldness=88, friendliness=20, self_control=20, picky=40, yaw=0, label='大胆贪吃·魔理沙'),
        item('minecraft:short_grass', 1, -4.5, 5.5, name='ft_grass'),
        item('minecraft:apple', 1, -2.7, 5.5, name='ft_apple'),
        item('minecraft:sweet_berries', 1, -0.9, 5.5, name='ft_berry'),
        item('minecraft:brown_mushroom', 1, 0.9, 5.5, name='ft_mush'),
        item('mcyukkuri:custard_pudding', 1, 2.7, 5.5, name='ft_pudding'),
        item('mcyukkuri:spicy_grain', 1, 4.5, 5.5, name='ft_spicy'),
        block(0, 0, 6.2, 'mcyukkuri:food_bowl'),
    ], give=[
        'minecraft:spyglass', 'mcyukkuri:custard_pudding 4', 'mcyukkuri:sweet_candy 4',
        'minecraft:apple 8', 'mcyukkuri:oil_grain_regular 8', 'minecraft:short_grass 4', 'mcyukkuri:spicy_grain 2',
    ], env=DAY, vantage=(0, 11),
    protagonists=('food_polite',),
    demo_track=[(1, 'food_polite'), (320, 'food_shy'), (470, 'food_bold'), (640, 'food_polite')],
    demo_ticks=780,
    demo_offset=(-0.35, 0.72, 2.50),
    reads=[(label, f'yukkuri status {sel(n)} raw') for n, label in [
        ('food_shy', '读胆小爱丽丝'), ('food_polite', '读亲油灵梦'), ('food_child', '读幼体'), ('food_bold', '读贪吃魔理沙')]],
    smoke=dict(ticks=780, forbid=[], commands=[
        (1, f'yukkuri scenario hold {sel("food_shy")} on'),
        (1, f'yukkuri scenario hold {sel("food_bold")} on'),
        (20, f'yukkuri scenario care_click {sel("food_polite")} apple'),
        (320, f'yukkuri scenario hold {sel("food_shy")} off'),
        (330, f'yukkuri scenario care_click {sel("food_shy")} budget_grain'),
        (465, f'yukkuri scenario hold {sel("food_shy")} on'),
        (470, f'yukkuri scenario hold {sel("food_bold")} off'),
        (480, f'yukkuri scenario care_click {sel("food_bold")} custard_pudding'),
        (570, f'yukkuri scenario care_click {sel("food_bold")} brown_mushroom'),
        (635, f'yukkuri scenario hold {sel("food_bold")} on'),
        (655, f'yukkuri scenario care_click {sel("food_polite")} spicy_grain'),
    ], expect=[
        r'\[meal\][^\n]* feed_response answer=TAKE_HOME ',
        r'\[family\][^\n]* feed handed to meal ',
        r'\[meal\][^\n]* swallowed item=mcyukkuri:oil_grain_budget [^\n]*verdict=GRUMBLE ',
        r'\[meal\][^\n]* swallowed item=mcyukkuri:custard_pudding ',
        r'\[meal\][^\n]* swallowed item=minecraft:brown_mushroom ',
        r'\[meal\][^\n]* swallowed item=mcyukkuri:spicy_grain ',
    ]))


_mal_sick, _mal_well = (_uuid_text('malnutrition_care', n) for n in ('sick', 'well'))


def _malnutrition_care_verify(window):
    if not re.search(rf'\[body\][^\n]*uuid={_mal_sick}[^\n]* condition malnutrition false->true\b', window):
        return 'mal_sick must enter malnutrition at setup'
    if not re.search(rf'\[body\][^\n]*uuid={_mal_sick}[^\n]* condition malnutrition true->false\b', window):
        return 'mal_sick must recover from malnutrition after sustained premium feeding'
    if re.search(rf'\[body\][^\n]*uuid={_mal_well}[^\n]* condition malnutrition false->true\b', window):
        return 'mal_well must stay healthy throughout'
    return None


add('malnutrition_care', 'meadow', '营养不良对比与调理恢复', '营养不良对比与恢复',
    '左边的灵梦营养不良（干皱脸、肤色发灰略窄、卡片显示「营养不良」，无档位），右边的灵梦健康饱满，方便并排对比。'
    '给左边的灵梦喂高级油粮或苹果保持营养≥75并让它在丝绒窝休息，可看到她逐步恢复；用 /tick rate 60 加快观察。',
    '约 5 分钟（可加速）', [
        *shed(-3, -4), block(-3, 0, -4, 'mcyukkuri:velvet_nest[facing=south]'),
        *shed(3, -4), block(3, 0, -4, 'mcyukkuri:velvet_nest[facing=south]'),
        yk('reimu', -3, 0, 'mal_sick', uuid=uid('malnutrition_care', 'sick'), yaw=0,
           nutrition=70, energy=85, boldness=50, friendliness=75, attachment=75, label='营养不良·灵梦'),
        yk('reimu', 3, 0, 'mal_well', uuid=uid('malnutrition_care', 'well'), yaw=0,
           nutrition=85, energy=85, boldness=50, friendliness=75, attachment=75, label='健康·灵梦'),
        *own('mal_sick'), *own('mal_well'),
        home('mal_sick', -3, -4), home('mal_well', 3, -4),
        item('mcyukkuri:oil_grain_premium', 1, -3, 1.8, name='mal_grain_a'),
        item('minecraft:apple', 1, -2.4, 2.1, name='mal_apple_a'),
    ], give=['minecraft:spyglass', 'mcyukkuri:oil_grain_premium 16', 'minecraft:apple 16'],
    env=DAY, vantage=(0, 8),
    late=[f'yukkuri status set {sel("mal_sick")} health.malnutrition 20.5'],
    reads=[('读营养不良灵梦', f'yukkuri status {sel("mal_sick")} raw'),
           ('读健康灵梦', f'yukkuri status {sel("mal_well")} raw')],
    smoke=dict(ticks=5800, forbid=[r'\[body\][^\n]* death settled\b'], commands=[
        (40, f'yukkuri scenario care_click {sel("mal_sick")} premium_grain'),
        (2800, f'yukkuri scenario care_click {sel("mal_sick")} premium_grain'),
    ], expect=[
        r'\[body\][^\n]* condition malnutrition false->true\b',
        r'\[meal\][^\n]* swallowed item=mcyukkuri:oil_grain_premium ',
        r'\[body\][^\n]* condition malnutrition true->false\b',
    ], verify=_malnutrition_care_verify))


_wash_t, _wash_b = (_uuid_text('pet_wetcloth', n) for n in ('timid', 'bold'))


def _pet_wetcloth_verify(window):
    for role, pet in (('timid', _wash_t), ('bold', _wash_b)):
        rows = re.findall(rf'\[wash\][^\n]*uuid={pet}[^\n]* stage=(\w+) streak=(\d+) [^\n]*accessory_sway=(true|false) big_cheer=(true|false) clean=(true|false) hygiene=(\d+) dirt=(\d+)', window)
        if len(rows) < 4:
            return f'{role} pet expected 4 wipes, saw {len(rows)}: {rows}'
        stages = [r[0] for r in rows]
        if role == 'timid':
            if stages[:2] != ['flinch', 'flinch'] or 'ease' not in stages or stages[-1] != 'fresh_cheer':
                return f'timid pet expected flinch x2 -> ease -> fresh_cheer, got {stages}'
        else:
            if 'flinch' in stages or stages[0] != 'ease' or stages[-1] != 'fresh_cheer':
                return f'bold pet expected ease -> fresh_cheer without flinch, got {stages}'
            if rows[-1][3] != 'true':
                return f'bold vain marisa must show big_cheer=true when clean, got {rows[-1]}'
        if rows[-1][2] != 'true' or rows[-1][4] != 'true' or rows[-1][6] != '0':
            return f'{role} pet final wipe must end clean with accessory_sway=true and dirt=0, got {rows[-1]}'
    return None


add('pet_wetcloth', 'meadow', '湿布擦洗：从躲闪到清爽撒娇', '湿布擦洗：从躲闪到清爽撒娇',
    '两只沾满污垢的自家宠物（右边胆小灵梦、左边大胆爱美魔理沙）。拿快捷栏里的湿清洗布各轻擦 4 次：胆小的起初怕凉缩头躲闪两次、接着逐渐眯眼放松；大胆的直接眯眼享受；擦干净后两者都欢呼清爽并晃动饰物炫耀，污垢清零。',
    '每只擦 4 次，每次隔两三秒，约 30 秒', [
        yk('reimu', -3, 0, 'wc_timid', uuid=uid('pet_wetcloth', 'timid'), lead=True,
           boldness=15, attachment=35, friendliness=50, hygiene=5, energy=95, nutrition=85),
        set_status('wc_timid', 'marks.dirt', 3),
        yk('marisa', 3, 0, 'wc_bold', uuid=uid('pet_wetcloth', 'bold'),
           boldness=85, attachment=80, friendliness=80, hygiene=5, energy=95, nutrition=85),
        set_status('wc_bold', 'marks.dirt', 3),
        *own('wc_timid'), *own('wc_bold'),
    ], give=['mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]'], env=DAY, vantage=(0, 8),
    smoke=dict(ticks=360, forbid=[r'\[body\][^\n]* invariant\b'], commands=[
        (1, 'yukkuri scenario tool_operator enter'),
        (10, f'yukkuri scenario owner_at {sel("wc_timid")} away'),
        (11, f'yukkuri scenario owner_at {sel("wc_bold")} away'),
        *[cmd for i, tick in enumerate((40, 90, 140, 190)) for cmd in (
            (tick, f'yukkuri scenario care_click {sel("wc_timid")} owner_wet_cloth'),
            (tick + 10, f'yukkuri scenario care_click {sel("wc_bold")} owner_wet_cloth'),
        )],
        (320, 'yukkuri scenario tool_operator leave'),
    ], expect=[
        r'\[wash\][^\n]*stage=flinch ',
        r'\[wash\][^\n]*stage=ease ',
        r'\[wash\][^\n]*stage=fresh_cheer [^\n]*accessory_sway=true [^\n]*dirt=0',
    ], verify=_pet_wetcloth_verify))


_af_ids = {slot: _uuid_text('pet_aftermath', slot) for slot in ('cleanup', 'scold', 'shameless', 'picky')}
_af_op = '@p[name=MuseumOperator,distance=..48]'


def _pet_aftermath_verify(window):
    c, s, sh, pk = (_af_ids[k] for k in ('cleanup', 'scold', 'shameless', 'picky'))
    if not re.search(rf'\[aftermath\][^\n]*uuid={c}[^\n]* kind=toilet course=GRIEF withdrawn=true shameless=false', window):
        return 'af_cleanup must enter withdrawn GRIEF aftermath after toilet accident'
    if not re.search(rf'\[aftermath\][^\n]*uuid={c}[^\n]* withdrew kind=toilet ', window):
        return 'af_cleanup must walk away from mess (withdrew kind=toilet)'
    if not re.search(rf'\[aftermath\][^\n]*uuid={c}[^\n]* relieved kind=toilet by=cleanup was_withdrawn=true withdrawn=false', window):
        return 'af_cleanup must be relieved by owner wet-cloth cleanup'
    if not re.search(rf'\[aftermath\][^\n]*uuid={c}[^\n]* leg_hug owner=', window):
        return 'af_cleanup must return to owner for leg_hug after cleanup relief'
    if not re.search(rf'\[aftermath\][^\n]*uuid={s}[^\n]* kind=toilet course=GRIEF withdrawn=true shameless=false', window):
        return 'af_scold must enter withdrawn GRIEF aftermath after toilet accident'
    if not re.search(rf'\[meal\][^\n]*uuid={s}[^\n]* eat tearful=true ceiling_raised=false ', window):
        return 'af_scold must eat ordinary food tearfully after owner scold'
    if not re.search(rf'\[aftermath\][^\n]*uuid={sh}[^\n]* kind=toilet course=GRIEF withdrawn=false shameless=true', window):
        return 'af_shameless low-control pet must shrug off toilet accident without withdrawing'
    if re.search(rf'\[aftermath\][^\n]*uuid={sh}[^\n]* withdrew ', window):
        return 'af_shameless must not withdraw after toilet accident'
    if not re.search(rf'\[aftermath\][^\n]*uuid={pk}[^\n]* kind=picky course=GRIEF withdrawn=true shameless=false sulk=true', window):
        return 'af_picky must enter sulking withdrawn aftermath after refusing coarse food'
    if not re.search(rf'\[aftermath\][^\n]*uuid={pk}[^\n]* relieved kind=picky by=rub was_withdrawn=true withdrawn=false', window):
        return 'af_picky must be relieved by owner rub'
    if not re.search(rf'\[aftermath\][^\n]*uuid={pk}[^\n]* leg_hug owner=', window):
        return 'af_picky must return to owner for leg_hug after rub relief'
    return None


add('pet_aftermath', 'meadow', '如厕失误与挑食余波：清理贴腿与挨骂泪嚼', '如厕失误与挑食余波',
    '四只自家宠物。右边爱干净的灵梦在没有厕所的空地失误排便后羞愧躲开，你拿湿清洗布把地擦干净，它慢慢挪回你脚边贴腿蹭脸；'
    '正中的灵梦失误后挨训，再吃廉价油粮时含泪慢嚼；左边低自制、不依恋你的魔理沙失误后浑不在意，很快翻篇；'
    '离你最近的挑食魔理沙拒绝廉价油粮后赌气转身躲开，你摸摸它，它消了气回来贴腿。',
    '约 35 秒', [
        yk('reimu', -6, 0, 'af_cleanup', uuid=uid('pet_aftermath', 'cleanup'), lead=True, yaw=0,
           boldness=30, attachment=80, friendliness=70, self_control=75, bladder=96, energy=95, nutrition=85),
        yk('reimu', 0, 0, 'af_scold', uuid=uid('pet_aftermath', 'scold'), yaw=0,
           boldness=30, attachment=75, friendliness=65, self_control=75, bladder=96, energy=95, nutrition=35, picky=0),
        yk('marisa', 6, 0, 'af_shameless', uuid=uid('pet_aftermath', 'shameless'), yaw=0,
           boldness=85, attachment=15, friendliness=35, self_control=10, bladder=96, energy=95, nutrition=85),
        yk('marisa', 0, -6, 'af_picky', uuid=uid('pet_aftermath', 'picky'), yaw=0,
           boldness=75, attachment=55, friendliness=15, self_control=20, energy=95, nutrition=60, picky=95),
        *own('af_cleanup'), *own('af_scold'), *own('af_shameless'), *own('af_picky'),
    ], give=['mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]', 'mcyukkuri:oil_grain_budget 8'], env=DAY, vantage=(0, 10),
    reads=[('读清理贴腿灵梦', f'yukkuri status {sel("af_cleanup")} raw'),
           ('读挨骂泪嚼灵梦', f'yukkuri status {sel("af_scold")} raw'),
           ('读无所谓魔理沙', f'yukkuri status {sel("af_shameless")} raw'),
           ('读挑食别扭魔理沙', f'yukkuri status {sel("af_picky")} raw')],
    smoke=dict(ticks=620, forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b'], commands=[
        (1, 'yukkuri scenario tool_operator enter'),
        (10, f'yukkuri scenario owner_at {sel("af_cleanup")} away'),
        (11, f'yukkuri scenario owner_at {sel("af_scold")} away'),
        (12, f'yukkuri scenario owner_at {sel("af_shameless")} away'),
        (13, f'yukkuri scenario owner_at {sel("af_picky")} away'),
        # Picky refusal triggers sulk aftermath and withdrawal.
        (60, f'yukkuri scenario care_click {sel("af_picky")} owner_budget_grain'),
        # Scold af_scold after its toilet accident, wait for scold reaction to finish, then offer ordinary grain -> tearful slow chew.
        (150, f'yukkuri scenario owner_at {sel("af_scold")} watch'),
        (151, f'yukkuri scenario care_click {sel("af_scold")} cold'),
        (201, f'yukkuri scenario care_click {sel("af_scold")} owner_budget_grain'),
        # Clean af_cleanup's dropped poop with wet cloth in its hearing/sight -> relieves withdrawal -> leg_hug.
        (240, 'execute positioned ~-6 ~ ~1 run yukkuri scenario tool_operator move'),
        (241, f'item replace entity {_af_op} hotbar.0 with mcyukkuri:wash_cloth[minecraft:custom_data={{Water:8}}]'),
        (242, 'yukkuri scenario tool_operator select 0'),
        (243, 'yukkuri scenario shop_block_click ~-6 ~ ~0'),
        (244, 'yukkuri scenario shop_block_click ~-6 ~ ~-1'),
        (245, 'yukkuri scenario shop_block_click ~-6 ~ ~1'),
        (246, 'yukkuri scenario shop_block_click ~-5 ~ ~0'),
        (247, 'yukkuri scenario shop_block_click ~-7 ~ ~0'),
        # After af_cleanup returns to leg_hug, clear cloth and rub af_picky to relieve sulk -> leg_hug.
        (420, f'item replace entity {_af_op} hotbar.0 with minecraft:air'),
        (425, f'yukkuri scenario owner_at {sel("af_picky")} watch'),
        (426, f'yukkuri scenario care_click {sel("af_picky")} rub'),
        (560, 'yukkuri scenario tool_operator leave'),
    ], expect=[
        r'\[aftermath\][^\n]*kind=toilet course=GRIEF withdrawn=true',
        r'\[aftermath\][^\n]*kind=toilet course=GRIEF withdrawn=false shameless=true',
        r'\[aftermath\][^\n]*kind=picky course=GRIEF withdrawn=true shameless=false sulk=true',
        r'\[aftermath\][^\n]*relieved kind=toilet by=cleanup',
        r'\[aftermath\][^\n]*leg_hug owner=',
        r'\[meal\][^\n]*eat tearful=true',
    ], verify=_pet_aftermath_verify))


_tf_ids = {slot: _uuid_text('pet_tease_feed', slot) for slot in ('lunge', 'wait')}
_tf_op = '@p[name=MuseumOperator,distance=..48]'


def _pet_tease_feed_verify(window):
    lu, wt = _tf_ids['lunge'], _tf_ids['wait']
    if not re.search(rf'\[tease\][^\n]*uuid={lu}[^\n]* mode=lunge ', window):
        return 'tf_lunge must enter mode=lunge when owner holds sweet'
    if not re.search(rf'\[tease\][^\n]*uuid={wt}[^\n]* mode=wait ', window):
        return 'tf_wait must enter mode=wait when owner holds sweet'
    if not re.search(rf'\[tease\][^\n]*uuid={lu}[^\n]* hop owner=', window):
        return 'tf_lunge must hop at the held sweet before the miss'
    if not re.search(rf'\[tease\][^\n]*uuid={lu}[^\n]* miss course=GRIEF ', window):
        return 'tf_lunge must trigger tease miss GRIEF when sweet is withdrawn'
    if re.search(rf'\[tease\][^\n]*uuid={wt}[^\n]* miss ', window):
        return 'tf_wait must NOT trigger tease miss when sweet is withdrawn'
    if not re.search(rf'\[meal\][^\n]*uuid={lu}[^\n]* eat tearful=true ceiling_raised=true smile_after_swallow=true ', window):
        return 'tf_lunge must chew tearfully then smile after swallowing the real sweet'
    if re.search(rf'\[meal\][^\n]*uuid={wt}[^\n]* eat tearful=true', window):
        return 'tf_wait must eat the sweet gladly without tearful chew'
    if not re.search(rf'\[meal\][^\n]*uuid={wt}[^\n]* swallowed item=mcyukkuri:sweet_candy ', window):
        return 'tf_wait must actually swallow the offered sweet'
    return None


add('pet_tease_feed', 'meadow', '手持甜食逗喂：等待流口水、扑空落泪与真喂含泪笑', '手持甜食逗喂与扑空含泪',
    '两只自家宠物面对主人。右边嘴馋低自制的灵梦看见主人手里拿着糖粒会急切扑近脚边蹦跳，主人收走糖粒扑空后委屈落泪；'
    '随后主人重新拿出糖粒真正喂它时，它先含泪咀嚼，咽下甜味后才慢慢露出小微笑。'
    '左边学会「等待」且高自制的魔理沙只会乖乖停在面前流口水等待，主人收走糖粒也不委屈，真正喂食后开开心心吃掉。',
    '约 25 秒', [
        yk('reimu', -2, 0, 'tf_lunge', uuid=uid('pet_tease_feed', 'lunge'), lead=True, yaw=0,
           boldness=75, attachment=80, friendliness=65, self_control=15, picky=85, nutrition=65, energy=95),
        yk('marisa', 2, 0, 'tf_wait', uuid=uid('pet_tease_feed', 'wait'), yaw=0,
           boldness=45, attachment=75, friendliness=75, self_control=90, picky=20, nutrition=65, energy=95,
           skills={'wait': 9}, extra='YukkuriPet:{Obedience:85}'),
        *own('tf_lunge'), *own('tf_wait'),
    ], give=['mcyukkuri:sweet_candy 8'], env=DAY, vantage=(0, 8),
    reads=[('读嘴馋扑空灵梦', f'yukkuri status {sel("tf_lunge")} raw'),
           ('读乖乖等待魔理沙', f'yukkuri status {sel("tf_wait")} raw')],
    smoke=dict(ticks=440, forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b'], commands=[
        (1, 'yukkuri scenario tool_operator enter'),
        (10, f'yukkuri scenario owner_at {sel("tf_lunge")} away'),
        (11, f'yukkuri scenario owner_at {sel("tf_wait")} away'),
        (16, 'execute positioned ~0 ~ ~2.5 run yukkuri scenario tool_operator move'),
        (18, f'item replace entity {_tf_op} hotbar.0 with mcyukkuri:sweet_candy 4'),
        (19, 'yukkuri scenario tool_operator select 0'),
        # Let both pets watch the held sweet for ~80 ticks (lunge hops eagerly; wait drools politely).
        (100, f'item replace entity {_tf_op} hotbar.0 with minecraft:air'),
        # After tease-miss droop recoil finishes, pull sweet back out and feed tf_lunge -> tearful chew -> smile after swallow.
        (160, f'item replace entity {_tf_op} hotbar.0 with mcyukkuri:sweet_candy 4'),
        (161, 'yukkuri scenario tool_operator select 0'),
        (162, f'execute at {sel("tf_lunge")} positioned ~ ~ ~1.4 run yukkuri scenario tool_operator move'),
        (165, f'yukkuri scenario shop_stock_click {sel("tf_lunge")}'),
        # Then feed tf_wait -> normal glad sweet swallow.
        (250, f'execute at {sel("tf_wait")} positioned ~ ~ ~1.4 run yukkuri scenario tool_operator move'),
        (253, f'yukkuri scenario shop_stock_click {sel("tf_wait")}'),
        (390, 'yukkuri scenario tool_operator leave'),
    ], expect=[
        r'\[tease\][^\n]*mode=lunge ',
        r'\[tease\][^\n]* hop owner=',
        r'\[tease\][^\n]*mode=wait ',
        r'\[tease\][^\n]*miss course=GRIEF ',
        r'\[meal\][^\n]*eat tearful=true ceiling_raised=true smile_after_swallow=true ',
    ], verify=_pet_tease_feed_verify))


_es_ids = {slot: _uuid_text('pet_evening_sleep', slot) for slot in ('melt', 'ease')}


def _pet_evening_sleep_verify(window):
    mt, ea = _es_ids['melt'], _es_ids['ease']
    if not re.search(rf'\[interaction\][^\n]*uuid={mt}[^\n]* rub beat [^\n]*melted=true ', window):
        return 'es_melt must reach melted=true during repeated strokes'
    if not re.search(rf'\[interaction\][^\n]*uuid={mt}[^\n]* care result; [^\n]*action=LIFT success=true ', window):
        return 'es_melt must be lifted gently after warm strokes'
    if not re.search(rf'\[petting\][^\n]*uuid={mt}[^\n]* yawn ', window):
        return 'es_melt must yawn when settling into nest at evening'
    if not re.search(rf'\[petting\][^\n]*uuid={mt}[^\n]* sleep ', window):
        return 'es_melt must enter Task.SLEEP after evening yawn'
    if not re.search(rf'\[aftermath\][^\n]*uuid={ea}[^\n]* kind=toilet course=GRIEF ', window):
        return 'es_ease must carry a lingering GRIEF aftermath before bedtime'
    if not re.search(rf'\[petting\][^\n]*uuid={ea}[^\n]* yawn ', window):
        return 'es_ease must yawn at evening bedtime despite lingering aftermath'
    if not re.search(rf'\[petting\][^\n]*uuid={ea}[^\n]* sleep ', window):
        return 'es_ease must enter real sleep after yawning'
    if not re.search(rf'\[petting\][^\n]*uuid={ea}[^\n]* course eased kind=grief ', window):
        return 'es_ease must substantially ease its lingering GRIEF course upon waking rested'
    return None


add('pet_evening_sleep', 'meadow', '连摸融化顺毛抱起与傍晚回窝打哈欠安睡', '连续顺毛融化与傍晚抱睡',
    '两只疲惫的自家宠物，各有一个带棚小窝；先在「实用」页切到黄昏。右边灵梦经连续轻抚顺毛融化后温顺被主人抱起放下，'
    '听到「回窝去」后乖乖回窝眯眼打哈欠安睡；左边灵梦早先因失误残留一段委屈余波，被喊「回窝去」后同样打哈欠进窝安睡，'
    '睡上大半分钟后切到清晨，它睡醒，残留的委屈大幅消散。',
    '约 1 分钟', [
        *shed(-5, -5), block(-5, 0, -5, 'mcyukkuri:yukkuri_nest[facing=south]'),
        *shed(5, -5), block(5, 0, -5, 'mcyukkuri:yukkuri_nest[facing=south]'),
        yk('reimu', -5, 0, 'es_melt', uuid=uid('pet_evening_sleep', 'melt'), lead=True, yaw=0,
           boldness=45, attachment=85, friendliness=80, self_control=60, energy=45, nutrition=85),
        yk('reimu', 5, 0, 'es_ease', uuid=uid('pet_evening_sleep', 'ease'), yaw=0,
           boldness=25, attachment=85, friendliness=75, self_control=85, bladder=96, energy=45, nutrition=85),
        *own('es_melt'), *own('es_ease'),
        home('es_melt', -5, -5), home('es_ease', 5, -5),
    ], env=DAY, vantage=(0, 10),
    reads=[('读顺毛安睡灵梦', f'yukkuri status {sel("es_melt")} raw'),
           ('读醒后消散灵梦', f'yukkuri status {sel("es_ease")} raw')],
    smoke=dict(ticks=1140, forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b'], commands=[
        (1, 'yukkuri scenario tool_operator enter'),
        (2, 'time set 12200'),
        (10, f'yukkuri scenario owner_at {sel("es_melt")} away'),
        (11, f'yukkuri scenario owner_at {sel("es_ease")} away'),
        # Rub es_melt four times to escalate warmth into melted=true.
        (30, f'yukkuri scenario care_click {sel("es_melt")} rub'),
        (75, f'yukkuri scenario care_click {sel("es_melt")} rub'),
        # Send es_ease (now carrying lingering toilet GRIEF aftermath) to its nest for evening bedtime sleep.
        (118, f'yukkuri scenario owner_at {sel("es_ease")} watch'),
        (120, f'yukkuri scenario care_click {sel("es_ease")} cmd_nest'),
        # Continue stroking es_melt into melt, lift calmly while warmed, release, then send to nest.
        (130, f'yukkuri scenario care_click {sel("es_melt")} rub'),
        (175, f'yukkuri scenario care_click {sel("es_melt")} rub'),
        (220, f'yukkuri scenario care_click {sel("es_melt")} lift'),
        (280, f'yukkuri scenario care_click {sel("es_melt")} release'),
        (293, f'yukkuri scenario care_click {sel("es_melt")} cmd_nest'),
        # Dawn arrives after es_ease has slept > 620 ticks -> wakes rested and eases lingering GRIEF course.
        (950, 'time set day'),
        (1100, 'yukkuri scenario tool_operator leave'),
    ], expect=[
        r'\[interaction\][^\n]*rub beat [^\n]*melted=true ',
        r'\[petting\][^\n]*yawn ',
        r'\[petting\][^\n]*sleep ',
        r'\[petting\][^\n]*course eased kind=grief ',
    ], verify=_pet_evening_sleep_verify))

def _bed_walk_verify(log, crossing_limit=4, crossing_window=None):
    crossings = {}
    for actor, tick in re.findall(r'\[home\] \w+ #\d+ uuid=(\S+) t=(\d+)[^\n]*bed crossing[^\n]*source=walk', log):
        recent = crossings.setdefault(actor, [])
        recent[:] = [at for at in recent if crossing_window is None or int(tick) - at <= crossing_window]
        recent.append(int(tick))
        if len(recent) > crossing_limit:
            return f'walker {actor} exceeded {crossing_limit} pad crossings' + (f' within {crossing_window} ticks' if crossing_window is not None else '')
    stalls = {}
    for actor, tick, point in re.findall(r'\[move\] \w+ #\d+ uuid=(\S+) t=(\d+)[^\n]*ground path stopped reason=no_progress[^\n]* at=\(([^)]+)\)', log):
        at = tuple(float(value.strip()) for value in point.split(','))
        previous = stalls.get(actor)
        if previous and sum((a-b)**2 for a, b in zip(at, previous[1])) < .03**2:
            if int(tick) - previous[0] >= 600:
                return f'walker {actor} repeatedly stalled at {at} for at least 600 ticks'
        else:
            stalls[actor] = (int(tick), at)
    return None


def _sleep_doorway_verify(log):
    stalled = _bed_walk_verify(log, 2)
    if stalled:
        return stalled
    sleepers = re.findall(r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*begin source=life occupancy=INSIDE_SUPPORTED', log)
    for actor in sleepers:
        directions = set(re.findall(rf'\[home\] \w+ #\d+ uuid={re.escape(actor)}[^\n]*bed crossing[^\n]*direction=(in|out) side=north opening=true source=walk', log))
        if directions != {'in', 'out'}:
            return f'sleeper {actor} lacks its own observed north doorway entry/exit: {directions}'
    return None if sleepers else 'no sleeper inside its bed'


add('sleep', 'meadow', '困了走回有顶的窝睡觉', '困了走回有顶的窝睡觉',
    '油库里困了，自己走回有顶的窝里睡觉；睡足醒来先在窝里伸一个长懒腰、打哈欠，再抖抖身子起来（饿醒的直接起身）', '约 1 分钟', [
    *shed(7, 0), yk(('reimu', 'marisa'), 0, 0, 'a', uuid=uid('sleep', 'a'), energy=95,
                   identity=('wild_family', 'stray'), rest_wait=0, yaw=-90, lead=True),
    home('a', 7, 0)], vantage=(7, -7, 0, 35), env=DAY,
    # The home is set two seconds after the summon, so the tiredness comes only once the nest is hers (energy below the rest
    # threshold, above the in-place nap's 25).
    late=[Retry(f'execute as {sel("a")} run yukkuri status set @s needs.energy 30', sel('a'), tries=1, first=160)],
    # The bed's own doorway is its north side: the body walks round to it, steps in, sleeps, then steps out through it again.
    # Second view: in front of her face, for the waking stretch and yawn.
    capture=dict(shots=(1, 40, 2600), sequences=((200, 1500, 5),), observe=False,
                 views={'': dict(), 'face': dict(follow=f'@e[tag={tag("a")},limit=1]', offset=(0, .7, 1.3))}),
    smoke=dict(ticks=2600, forbid=[r'\[home\][^\n]*nest_not_inside\b', r'\[home\][^\n]*reason=doorway_unreachable\b',
                                  r'\[home\][^\n]*bed crossing[^\n]*opening=false source=walk'],
               expect=[r'\[sleep\] [^\n]*begin source=life occupancy=INSIDE_SUPPORTED',
                       r'\[sleep\] [^\n]*end source=life[^\n]*stretched=true',
                       r'\[home\][^\n]*bed crossing[^\n]*direction=in side=north opening=true',
                       r'\[home\][^\n]*bed crossing[^\n]*direction=out side=north opening=true'],
               readout=[f'yukkuri status {sel("a")} raw'], verify=_sleep_doorway_verify))

add('fatigue', 'weather', '困极原地睡着，打盹与惊醒', '困极原地睡着，打盹与惊醒',
    '前排两只已经累坏，原地睡着，胆小的约 12 秒、胆大的约 28 秒后醒；后排的很困，走得慢，隔一会儿打个 1～3 秒的盹。在「实用」页下雨，或轻击正在睡的那只：它立即醒来。'
    '睡着时捕食种靠近不会被发现，真的挨打才醒',
    '先看两只各睡多久；再看后排约 1–2 分钟', [
        yk('reimu', -5, 0, 'timid', label='胆小·困值100', energy=0, boldness=10, lead=True),
        yk('reimu', 5, 0, 'bold', label='胆大·困值100', energy=0, boldness=90),
        yk('chen', 0, 5, 'drowsy', label='困值80·短打盹', energy=20)],
    env=DAY, vantage=(0, 14), reads=[(label, f'yukkuri status {sel(name)} raw') for label,name in
        (('读胆小睡眠','timid'),('读胆大睡眠','bold'),('读短打盹','drowsy'))])

add('fatigue_predator', 'weather', '睡着时捕食种靠近，咬了才醒', '睡着时捕食种靠近，咬了才醒',
    '走到前面打瞌睡的那只附近，看它自己睡着；12 秒后 20 格外出现一只饥饿的蕾米莉亚，自己选猎物、飞过来。睡着的不会因为她靠近就醒，被真的咬到才立刻惊醒。',
    '约 12 秒后蕾米莉亚出现；她没去咬时可重开', [
        yk('reimu', 0, 0, 'sleeper', label='困值100·睡者', energy=0, boldness=90, lead=True)],
    env=DAY, vantage=(8, 14),
    late=[Retry(yk('remilia',0,20,'hunter',label='饥饿捕食种',nutrition=10,energy=95),sel('sleeper'),tries=1,first=240)],
    reads=[('读睡者',f'yukkuri status {sel("sleeper")} raw'),('读捕食者',f'yukkuri status {sel("hunter")} raw')])

add('nutrition_age', 'body', '各年龄饿得快慢，饿到0变虚弱', '各年龄饿得快慢，饿到0变虚弱',
    '前排从右到左是赤油、子油、亚成、成体，都没有食物：越大饿得越快，用望远镜可以比较营养。后排两只同样大小的灵梦：右边饿到零，又虚弱又慢，每 60 秒掉一点血；'
    '左边吃饱了。给右边喂食后它会慢慢恢复。',
    '12 秒看谁饿得快；看饥饿掉血至少 60 秒', [
        *[yk('reimu', -9+6*i, 0, 'age_'+stage, label=label, stage=stage, nutrition=50, energy=95, lead=i==0)
          for i,(stage,label) in enumerate((('baby','赤油'),('child','子油'),('teen','亚成体'),('adult','成体')))],
        yk('reimu', -5, 7, 'starving', label='营养0·虚弱缓慢', nutrition=0, energy=95, uuid=uid('nutrition_age', 'starving')),
        yk('reimu', 5, 7, 'fed', label='营养100·同种对照', nutrition=100, energy=95),
        yk('reimu', -12, 14, 'tired', label='精力18·虚弱', nutrition=40, energy=18, uuid=uid('nutrition_age', 'tired')),
        item('minecraft:apple', 1, -12, 12, 'tired_food'),
        yk('reimu', 12, 14, 'tired_ctl', label='精力95·健康对照', nutrition=40, energy=95, uuid=uid('nutrition_age', 'tired_ctl')),
        item('minecraft:apple', 1, 12, 12, 'tired_ctl_food')],
    env=DAY, give=['minecraft:apple 4', 'minecraft:spyglass'], vantage=(0, 10),
    reads=[(f'读{stage}',f'yukkuri status {sel("age_"+stage)} raw') for stage in ('baby','child','teen','adult')]
        + [('读饥饿者',f'yukkuri status {sel("starving")} raw'),('读同种对照',f'yukkuri status {sel("fed")} raw'),('读原版效果',f'data get entity {sel("starving")} active_effects')])

add('meet', 'meadow', '熟的走近蹭蹭，生的先问候', '熟的走近蹭蹭，生的先问候',
    '近处一对橙和爱丽丝互相认识、想亲近，会自己走近、问候、蹭蹭；远处一对橙和爱丽丝素不相识：一只走过去时另一只停下看着它，碰面时先问候、对方回礼，从此记住彼此。'
    '你也可以靠近那对陌生的，看它们会不会主动向你问候。', '持续观察约 2 分钟（暂停不计时）', [
    yk('chen', -2, -3, 'a', uuid=uid('meet', 'a'), intelligence=(45, 65),
       yaw=-90, affection=95, attachment=100, social_wait=0, lead=True),
    yk('alice', 2, -3, 'b', yaw=90, affection=95, attachment=100, social_wait=0),
    f'yukkuri scenario bond {sel("a")} {sel("b")}',
    yk('chen', -2, 3, 'stranger_a', label='陌生橙', yaw=-90, attachment=95, affection=0, social_wait=0),
    yk('alice', 2, 3, 'stranger_b', label='陌生爱丽丝', yaw=90, attachment=95, affection=0, social_wait=0)],
    env=DAY, vantage=(0, 14), give=['mcyukkuri:field_notebook'],
    capture=dict(shots=(1, 40, 600), sequences=((20, 400, 4),), observe=False,
                 views={'bonded': dict(follow=f'@e[tag={tag("a")},limit=1]', offset=(3, 1.6, 3),
                                      criteria='熟识的一对连续走近、轮流问候，侧贴蹭蹭时身体接触而不重叠。'),
                        'strangers': dict(follow=f'@e[tag={tag("stranger_a")},limit=1]', offset=(3, 1.6, 3),
                                         criteria='陌生的一对接触时发起者问候，对方问候回礼；正在休闲时点头后继续。')}),
    reads=[('读熟识一对', f'execute as {sel("a")} run yukkuri status @s raw'),
           ('读陌生橙的首次接触', f'yukkuri status {sel("stranger_a")} raw'), ('读陌生爱丽丝的首次接触', f'yukkuri status {sel("stranger_b")} raw')])

_CLOSE_GREETERS = {name: uid('greet_close', name) for name in ('wide', 'bean')}

add('greet_close', 'meadow', '贴近的豆形子油与成油打招呼', '异体型近距问候',
    '帕秋莉成油和豆形灵梦子油站得太近。看成油先腾出一点位置，再前倾问候，子油原地回礼。它们没见过你，靠近了会先怕你，请站在原地看',
    '约半分钟', [
        yk('patchouli', 0, 0, 'greet_wide', yaw=-90, affection=0, attachment=95, social_wait=0,
           lead=True, uuid=_CLOSE_GREETERS['wide']),
        yk('reimu', .64, 0, 'greet_bean', yaw=90, stage='teen', congenital='BEAN_BODY', affection=0,
           uuid=_CLOSE_GREETERS['bean'])],
    env=DAY, vantage=(0, 12, 180, 10),
    reads=[('读两只的站位和动作', 'yukkuri status @e[tag=scn,distance=..12] raw')])

# Two ordinary friend pairs side by side, one geometry question each. West: an adult and a child of clearly different body
# size on flat grass. East: two adults of one size across a real one-block grass terrace (no slab), the upper one standing
# .375 inside the west edge -- as near that edge as its support rule allows while the lower body stays clear of the step.
# Each pair is bonded. The west adult and both east adults start lonely, with strongly attached partners who are more
# likely to accept. The lower east peer stands beside the riser, where ordinary solo leisure has less room.
_SHAPES = {name: uid('nuzzle_shapes', name) for name in ('wide', 'small', 'high', 'low')}

add('nuzzle_shapes', 'meadow', '大小不同的并排蹭，隔台阶的一对也凑近', '大小与台阶的贴身蹭',
    '右边一大一小是熟识的一对：大的走到小的身边，两只转过来脸颊贴着脸颊慢慢蹭，大的略低头，小的略抬头。左边两只都是成体，都想亲近，却分别站在一格高的草地台阶上下。看哪只自己换到同一层，站稳后再贴脸蹭。',
    '约 30–60 秒（暂停不计时）', [
        box(2, 0, -4, 6, 0, 0, 'minecraft:grass_block'),
        yk('reimu', -6, 3, 'wide', uuid=_SHAPES['wide'], yaw=-90, affection=95, attachment=80, label='成体·宽身', lead=True),
        yk('reimu', -2.5, 3, 'small', uuid=_SHAPES['small'], yaw=90, stage='child', affection=0, attachment=100, label='子油·小身'),
        f'yukkuri scenario bond {sel("wide")} {sel("small")}',
        yk('reimu', 1.875, -2, 'high', uuid=_SHAPES['high'], yaw=90, dy=1, affection=95, attachment=100, label='台阶上'),
        yk('reimu', .5, -2, 'low', uuid=_SHAPES['low'], yaw=-90, affection=95, attachment=100, label='台阶下'),
        f'yukkuri scenario bond {sel("high")} {sel("low")}',
    ], env=DAY, vantage=(-2, -8, 0, 15),
    reads=[('读四只的状态', 'yukkuri status @e[tag=scn,distance=..12] raw')])

# A tired Reimu (energy 38: below the 40 warn line, above the 35 drowsy line, so it neither dozes nor leaves for a bed) stands in a low fence pen.
# No nest in the scene: a bed draws every homeless body in sight toward it, the friend included. West: a bonded, friendly, bold Marisa. East: an unknown, timid, unfriendly Chen who must not come.
_COMPANY = {name: uid('company_visit', name) for name in ('weak', 'friend', 'stranger')}
add('company_visit', 'meadow', '累了的朋友招来陪伴，陌生的不来', '累了的朋友招来陪伴',
    '中间的灵梦累了，待在一圈留着缺口的矮围栏里。右边熟识、友善、胆大的魔理沙看见朋友累了，走到它面前面对面站着闭嘴微笑，灵梦没那么不安了；灵梦恢复、走开或睡着，或满约 30 秒，它就离开，之后 2 分钟内没有谁再来陪它。'
    '左边素不相识、胆小、不友善的橙不会过来。',
    '约 10–40 秒；没看到可按 M 重开', [
        # A low fence pen (3x3 inside, one gap facing the friend) keeps the tired guest from wandering off before contact.
        box(-2, 0, -2, 2, 0, 2, 'minecraft:oak_fence'), box(-1, 0, -1, 1, 0, 1, 'minecraft:air'), block(-2, 0, 0, 'minecraft:air'),
        yk('reimu', 0, 0, 'weak', uuid=_COMPANY['weak'], label='累了·精力38', energy=38, yaw=-90, lead=True),
        yk('marisa', -5, 0, 'friend', uuid=_COMPANY['friend'], label='熟识·友善·胆大', energy=90, friendliness=100,
           attachment=80, boldness=90, yaw=-90),
        f'yukkuri scenario bond {sel("weak")} {sel("friend")}',
        yk('chen', 6, 0, 'stranger', uuid=_COMPANY['stranger'], label='陌生·胆小·不友善', energy=90, friendliness=20,
           attachment=30, boldness=10, yaw=90),
    ], env=DAY, vantage=(0, 14),
    reads=[('读累了的灵梦', f'yukkuri status {sel("weak")} raw'), ('读魔理沙', f'yukkuri status {sel("friend")} raw'),
           ('读陌生的橙', f'yukkuri status {sel("stranger")} raw')])

# North: a hungry, patient-less Reimu claims the apple at once beside a sated friend, a real food claim that leaves both a quarrel record;
# both are warm, so one walks up to make up and the other answers. South: the same claim between two who hold each other in hostility
# (affinity -60 both ways): the record exists but neither is above the hostile line, so neither approaches.
# The north claimer starts at 38, not 30: the one apple goes to the winner, and a loser below 30 turns urgent within ~90 ticks and leaves
# the pen to forage, so the pair never stood together again (the makeup needs the peer near, in sight and without an urgent need).
_QUARREL = {name: uid('quarrel_makeup', name) for name in ('claimer', 'rival', 'foe_claimer', 'foe_rival')}
add('quarrel_makeup', 'meadow', '抢食吵架后，温和的走去和好；敌对的不来', '抢食吵架后和好',
    '近处两只贪吃但友善的灵梦抢同一个苹果，先到嘴的护食，另一只被抢，两只就此吵架。吃完后它们闲下来，温和的一方走过去问候，另一方回应，又好了起来；'
    '对方不领情时只转头看着、保持距离。远处同样的抢食发生在互相讨厌的两只之间：谁也不会走近。',
    '约 1–2 分钟；没看到可按 M 重开', [
        # North pen (6x3 inside, one gap on the far north side): the pair cannot wander out of sight of each other before one makes up.
        box(-5, 0, -10, 2, 0, -6, 'minecraft:oak_fence'), box(-4, 0, -9, 1, 0, -7, 'minecraft:air'), block(-1, 0, -10, 'minecraft:air'),
        yk('reimu', -3, -8, 'claimer', uuid=_QUARREL['claimer'], label='饿·自制极低·友善', nutrition=38, self_control=5, friendliness=85,
           attachment=70, social_wait=0, yaw=-90, lead=True),
        item('minecraft:apple', 1, -1, -8, name='apple_north'),
        yk('reimu', 0, -8, 'rival', uuid=_QUARREL['rival'], label='不太饿·自制极低·友善', nutrition=55, self_control=5, friendliness=85, attachment=70,
           social_wait=0, yaw=90),
        f'yukkuri scenario bond {sel("claimer")} {sel("rival")}',
        yk('reimu', -3, 8, 'foe_claimer', uuid=_QUARREL['foe_claimer'], label='敌对·饿', nutrition=30, self_control=5, friendliness=85,
           attachment=70, social_wait=0, yaw=-90),
        item('minecraft:apple', 1, -1, 8, name='apple_south'),
        yk('reimu', 0, 8, 'foe_rival', uuid=_QUARREL['foe_rival'], label='敌对·不太饿', nutrition=55, self_control=5, friendliness=85, attachment=70,
           social_wait=0, yaw=90),
        f'yukkuri status relate {sel("foe_claimer")} {sel("foe_rival")} -60',
        f'yukkuri status relate {sel("foe_rival")} {sel("foe_claimer")} -60',
    ], env=DAY, vantage=(0, 16), note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读北边饿的', f'yukkuri status {sel("claimer")} raw'), ('读北边吃饱的', f'yukkuri status {sel("rival")} raw'),
           ('读南边饿的', f'yukkuri status {sel("foe_claimer")} raw'), ('读南边吃饱的', f'yukkuri status {sel("foe_rival")} raw')])

# Two walled pens, each with one food pile that its keeper built (the pile's Keeper is the yukkuri written in its block data).
# West: a bold keeper (boldness 100, enough nerve to bump a person) and a stranger walker. The smoke operator (a real player body) stands beside the pile and the
# walker is put beside it again and again for 600 ticks: nobody has taken anything, so the keeper does nothing at all. Then the
# operator sneaks and takes a portion with an empty hand (the real sneak-right-click path): the keeper starts, turns, shouts, comes
# nearer, puffs, stamps, bumps the person, and once the person has gone scolds after it and looks its pile over. East: the same take at
# a pile whose keeper is timid (boldness 10): it wavers, pleads, gives ground when the person comes close, and mourns the food at last.
_PILE_OPERATOR = '2d4c7192-2a6d-4da4-9f94-c82721b9de87'
_PILE = {name: uid('pile_guard', name) for name in ('bold', 'timid', 'walker')}
_PILE_TXT = {name: _uuid_text('pile_guard', name) for name in _PILE}


def _pile_cell(dx, keeper):
    items = ','.join(f'{{Slot:{slot}b,id:"minecraft:short_grass",count:16}}' for slot in range(2))
    return block(dx, 0, 0, f'mcyukkuri:forage_pile{{Keeper:{uuid_nbt(_PILE[keeper])},Items:[{items}]}}')


_PILE_BEATS = dict(bold=('START', 'TURN', 'SHOUT', 'PUFF', 'PRESS', 'SCOLD', 'LOOK', 'OVER'),
                   timid=('START', 'TURN', 'WAVER', 'PLEAD', 'GIVE_WAY', 'RETURN', 'LOOK', 'OVER'))


def _pile_guard_verify(log):
    """Nothing happens while only walking past and standing beside the piles; after the take each keeper goes through its own stand."""
    take = log.find('MCYPILE_TAKE_WEST')
    if take < 0:
        return 'missing the take marker'
    for name in ('bold', 'timid', 'walker'):
        if re.search(rf'\[home-claim\][^\n]* uuid={_PILE_TXT[name]} [^\n]*territory ', log[:take]):
            return f'the {name} one answered a territory offence before any food was taken'
    east = log.find('MCYPILE_TAKE_EAST')
    if east < take:
        return 'missing the east take marker after the west one'
    tail = log[east:]
    if re.search(rf'\[home-claim\][^\n]* uuid={_PILE_TXT["bold"]} [^\n]*territory offended [^\n]*pile=true', tail):
        return 'the bold keeper answered the theft at the other keeper\'s pile'
    for name, wanted in _PILE_BEATS.items():
        shown = re.findall(rf'\[home-claim\][^\n]* uuid={_PILE_TXT[name]} [^\n]*pile stand beat=(\w+) ', log)
        rest = iter(shown)
        if missing := next((beat for beat in wanted if beat not in rest), None):
            return f'the {name} keeper never came to {missing} in order: {" ".join(shown)}'
    return None


add('pile_guard', 'meadow', '粮堆被人取走一份：胆大的喝止赶人，胆小的求情，人走后各自回去看粮堆', '守护自己的粮堆',
    '两个围栏圈里各有一堆草粮，堆主是各自圈里的灵梦：右圈的胆大，左圈的胆小；右圈还有一只不相干的路过者。没人取粮时堆主什么也不做。潜行、空手右键取走右圈的一份：胆大的堆主先一愣，转过来喝止你，一段一段逼近，噗咕、跺脚，你还不走就轻撞你一下；'
    '你走开后它冲着你的背影数落，再回去清点粮堆。它对你的好感下降。再去左圈同样取一份：胆小的堆主一愣，发着抖看看粮堆又看看你，仰头求你留一点；你靠近它就一步步往后让，脸仍朝着你；你走远后它才回到粮堆前难过。取走的一份真的到了你的背包里。',
    '取走后立刻有反应，整段约 20 秒', [
        box(-10, 0, -4, -2, 0, 4, 'minecraft:oak_fence'), box(-9, 0, -3, -3, 0, 3, 'minecraft:air'),
        # Leave room to retreat north while keeping the far corners within earshot of the visitor on the south side.
        box(2, 0, -9, 10, 0, 4, 'minecraft:oak_fence'), box(3, 0, -8, 9, 0, 3, 'minecraft:air'),
        _pile_cell(-6, 'bold'), _pile_cell(6, 'timid'),
        yk('reimu', -4, 0, 'bold', uuid=_PILE['bold'], label='堆主·胆大', nutrition=100, energy=95, boldness=100, friendliness=40,
           social_wait=0, yaw=90, lead=True),
        yk('reimu', 4, 0, 'timid', uuid=_PILE['timid'], label='堆主·胆小', nutrition=100, energy=95, boldness=10, friendliness=40,
           social_wait=0, yaw=-90),
        yk('marisa', -8, 2, 'walker', uuid=_PILE['walker'], label='路过者', nutrition=100, energy=95, boldness=55, social_wait=0, yaw=-90),
    ], env=DAY, vantage=(0, 14),
    reads=[('读西边粮堆', 'data get block ~-6 ~ ~0'), ('读东边粮堆', 'data get block ~6 ~ ~0'),
           ('读西边堆主', f'yukkuri status {sel("bold")} raw'), ('读东边堆主', f'yukkuri status {sel("timid")} raw')],
    note='待验证：新场景，尚未在游戏里实测。空手潜行右键粮堆，或直接拆有粮的堆，同样算取粮。',
    smoke=dict(ticks=1800, verify=_pile_guard_verify,
               commands=[
                   (45, 'execute positioned ~-6 ~ ~2 run yukkuri scenario tool_operator enter'),
                   (60, f'tp {sel("walker")} ~-7 ~ ~1'), (260, f'tp {sel("walker")} ~-7 ~ ~1'), (460, f'tp {sel("walker")} ~-5 ~ ~1'),
                   (698, 'yukkuri scenario tool_operator sneak true'),
                   (699, 'say MCYPILE_TAKE_WEST'),
                   (700, 'yukkuri scenario shop_block_click ~-6 ~ ~0'),
                   (1000, 'say MCYPILE_TAKE_EAST'),
                   (999, 'yukkuri scenario tool_operator drop'),
                   (1000, 'execute positioned ~6 ~ ~2 run yukkuri scenario tool_operator move'),
                   (1001, 'yukkuri scenario shop_block_click ~6 ~ ~0'),
                   (1200, f'execute at {sel("timid")} positioned ~ ~ ~1.6 run yukkuri scenario tool_operator move'),
                   (1350, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[rf'\[home-claim\][^\n]* uuid={_PILE_TXT["bold"]} [^\n]*territory offended target={_PILE_OPERATOR} [^\n]*pile=true',
                       rf'\[speech\][^\n]* uuid={_PILE_TXT["bold"]} [^\n]*line event=pile_shout_human ',
                       rf'\[home-claim\][^\n]* uuid={_PILE_TXT["timid"]} [^\n]*territory offended target={_PILE_OPERATOR} [^\n]*pile=true',
                       rf'\[speech\][^\n]* uuid={_PILE_TXT["timid"]} [^\n]*line event=pile_plead_human '],
               forbid=[rf'\[home-claim\][^\n]* uuid={_PILE_TXT["timid"]} [^\n]*pile stand (?:beat=(?:SHOUT|PUFF|PRESS|DRIVE_OUT)|pressed) ',
                       rf'\[home-claim\][^\n]* uuid={_PILE_TXT["walker"]} [^\n]*territory ']))

# Two piles on the street, far enough apart that nobody at one sees the other's food. The starving stray (nutrition 5, below the
# 30 line: it never inspects, and a second apple at 25 is still below it) has two apples of its own and eats both: it must not
# stand at an apple at 30 or more, where its first look would be a forbidden pause, and the pair's single apple is gone before
# it has finished. The other pile is one apple between two strays: a stack no larger than the eaters is contested, and the two
# (both fed enough to stand at it) stage a food contest over it. West: a timid, dull stray (long inspect pause) and the hungrier
# of the two, close enough to the apple to begin its look at once. East: a bold, clever one (short pause) two blocks farther; 27 above the timid one (a body at 75 or more is too fed to go for loose
# food at all), but far bolder, so it wins and the timid one gives way. A hedge row stands
# between the piles: a hungry stray (12-49, and the starving one after its first apple) that sees a peer chewing starts a
# BEG_BITE arc instead of taking its own turn, so neither group sees the other eat.
_STRANGE = {name: uid('stray_strange_food', name) for name in ('timid', 'bold', 'starving')}
add('stray_strange_food', 'forage', '流浪：陌生的食物，胆小的先看再吃，饿极的直接吃', '流浪：陌生食物前的迟疑',
    '街中间地上一个苹果，胆小的灵梦和胆大的魔理沙各站一侧：灵梦先盯着看一会儿（约 3 秒），魔理沙只看一眼就动身。一个苹果两只抢，在苹果旁对峙：灵梦很快让开，魔理沙吃掉苹果。'
    '远处另一小堆两个苹果旁是饿极的灵梦，它看都不看就吃，一只接一只吃完。',
    '约 10–40 秒；没看到可按 M 重开', [
        item('minecraft:apple', 1, 0, 0, name='strange_apple'),
        # The timid one stands on the apple's west contact stand (mouth in reach, facing east), so its look starts without a walk
        # that would cross the bold one's path (a pedestrian encounter would break it); the bold one starts far enough east that
        # its walk leaves the look on screen for about three seconds before the contest takes over the apple.
        street_stray('stray_strange_food', 'reimu', -.326, 0, 'timid', nutrition=45, boldness=10, intelligence=10, label='胆小·迟钝', yaw=-90, lead=True),
        street_stray('stray_strange_food', 'marisa', 4.4, 0, 'bold', nutrition=72, boldness=95, intelligence=95, label='胆大·聪明', yaw=90),
        box(-9, 0, 5, 9, 0, 5, 'minecraft:oak_leaves[persistent=true]'),
        item('minecraft:apple', 2, 0, 9, name='strange_apple_far'),
        # It starts on its own pile's north contact stand: only one body stands at that pile.
        street_stray('stray_strange_food', 'reimu', 0, 8.674, 'starving', nutrition=5, boldness=50, intelligence=50, label='饿极·营养5', yaw=0),
    ], env=DAY, spot='street', vantage=(0, 16),
    reads=[('读胆小的', f'yukkuri status {sel("timid")} raw'), ('读胆大的', f'yukkuri status {sel("bold")} raw'),
           ('读饿极的', f'yukkuri status {sel("starving")} raw')],
    note='待验证：新场景，尚未冒烟、尚未在游戏里实测。')

# Three hungry-ish bodies, each with an apple at its feet: the bite takes each past full (nutrition 60 + 20 > 75). The adult and the
# child melt in contentment; the composed adult (self-control 95) keeps to the ordinary after-meal face.
_content_ids = {name: uid('meal_content', name) for name in ('adult', 'child', 'composed')}


def _meal_content_verify(log):
    """The adult and the child melt after the filling bite; the composed adult goes full without melting."""
    ids = {k: _uuid_of(v) for k, v in _content_ids.items()}
    for name in ('adult', 'child'):
        if not re.search(rf'\[meal\][^\n]*uuid={ids[name]}[^\n]*full nutrition=[^\n]*content=true', log):
            return f'{name} never melted after a filling bite'
    if not re.search(rf'\[meal\][^\n]*uuid={ids["composed"]}[^\n]*full nutrition=[^\n]*content=false reason=composed', log):
        return 'the composed adult did not go full with composure'
    return None


add('meal_content', 'meadow', '吃饱了原地瘫软一会儿', '吃饱了原地瘫软一会儿',
    '三只脚边各有一个苹果。右边的成年灵梦和中间的子油吃饱后，原地慢慢压扁、眯着眼满足一会儿，再起身；左边那只性子稳重，吃饱后只露出普通的饭后表情，不瘫软',
    '约 10–30 秒', [
        yk('reimu', -3, 0, 'adult', uuid=_content_ids['adult'], label='成年·自制70', nutrition=60, lead=True),
        item('minecraft:apple', 1, -3, -1, name='apple_adult'),
        yk('reimu', 0, 0, 'child', uuid=_content_ids['child'], stage='child', label='子油', nutrition=60),
        item('minecraft:apple', 1, 0, -1, name='apple_child'),
        yk('reimu', 3, 0, 'composed', uuid=_content_ids['composed'], label='成年·自制95', nutrition=60, self_control=95),
        item('minecraft:apple', 1, 3, -1, name='apple_composed')],
    env=DAY, vantage=(0, 4), note='待验证：新场景，尚未在游戏里实测。',
    capture=dict(shots=(1, 40, 300), sequences=((50, 190, 3),), observe=False,
                 views={'': dict(), 'adult': dict(follow=f'@e[tag={tag("adult")},limit=1]', offset=(0, .9, 2.4)),
                        'composed': dict(follow=f'@e[tag={tag("composed")},limit=1]', offset=(0, .9, 2.4))}),
    reads=[('读成年灵梦', f'yukkuri status {sel("adult")} raw'), ('读稳重灵梦', f'yukkuri status {sel("composed")} raw')])

# Two wounded young or mates, each beside the one who knows it: a mate (north, each with a nest of her own: homeless adults are
# busy looking for a den and would not come to lick) and a mother with her child (south).
_hurt_victims = {'a': uid('hurt', 'a'), 'kid': uid('hurt', 'kid')}


def _two_lickers(window):
    # Helping is the helper's own roll (`help declined` is a real refusal): each wounded one gets that decision or a lick.
    decided = set(re.findall(r'\[comfort\][^\n]* (?:mouth contact started|help declined); victim=([0-9a-f-]{36})', window))
    wanted = {_uuid_text('hurt', slot) for slot in _hurt_victims}
    return None if wanted <= decided else f'no lick or refusal for: {sorted(wanted - decided)}'


add('hurt', 'meadow', '受伤后伴侣和亲油来舔伤', '受伤后伴侣和亲油来舔伤',
    '远处的橙身上有一处磕伤，旁边是认得它的伴侣爱丽丝；近处小橙磕伤了，旁边是它的亲油灵梦。惊慌过去后，伴侣和亲油都会走近舔舐：轻伤好一些、恢复一点血，重伤只能安抚。'
    '你也可以用橙汁治伤，留了疤再用面粉糊',
    '约 5 秒后开始舔；橙汁治伤和面粉糊随你试', [
        *shed(0, -4, half=1), *shed(4, -4, half=1),
        yk('chen', 0, 0, 'a', uuid=_hurt_victims['a'], lead=True),
        yk('alice', 4, 0, 'mate', yaw=90, **pair_ready()),
        f'yukkuri scenario bond {sel("a")} {sel("mate")}',
        f'yukkuri scenario mate {sel("a")} {sel("mate")}',
        f'yukkuri scenario wound {sel("a")}',
        yk('reimu', 0, 7, 'mom', yaw=-90, **pair_ready()),
        yk('chen', 4, 7, 'kid', stage='child', uuid=_hurt_victims['kid'], yaw=90, nutrition=90, energy=95),
        f'yukkuri scenario kin {sel("mom")} {sel("kid")} false',
        f'yukkuri scenario wound {sel("kid")}'], at_spawn=[home('a', 0, -4), home('mate', 4, -4)], give=['mcyukkuri:orange_juice 2', 'mcyukkuri:flour_paste 2'], vantage=(2, 16, 180, 20),
    capture=dict(shots=(1, 40, 200, 600, 1800), sequences=((60, 1800, 12),), observe=False,
                 views=dict(wound=dict(follow='@e[tag=scn_a,limit=1]', offset=(.8, .65, 2.3),
                                       criteria='看清橙正面的磕伤与伴侣靠近舔舐的接触，保留双方身体和伤口。'))),
    reads=[('读受伤的橙（伴侣）', f'yukkuri status {sel("a")} raw'), ('读受伤的小橙（亲子）', f'yukkuri status {sel("kid")} raw')])

add('toilet', 'meadow', '便意急了走去厕所', '便意急了走去厕所', '橙便意急了：看它自己走向右边的厕所，坐上去排便', '约 10 秒', [
    block(6, 0, 0, 'mcyukkuri:yukkuri_toilet'), yk('chen', 0, 0, 'a', bladder=95, yaw=-90, lead=True)], vantage=(3, 10, 180, 18),
    reads=[('读厕所内排泄物体积', 'data get block ~6 ~ ~ Waste')],
    smoke=dict(ticks=1200,expect=[r'relieved source=facility',r'toilet stored [^\n]*volume='],forbid=[]))

# ---- everyday choices: one opportunity per scene, a pushy and a considerate individual side by side
_ugly = 'everyday_choices'      # the UUID namespace the five scenes share
_pushy = dict(boldness=95, friendliness=8, self_control=20)
_considerate = dict(boldness=56, friendliness=86, self_control=85)
_apple_in_mouth = 'YukkuriMouth:{Purpose:"MEAL",Items:[{id:"minecraft:apple",count:1}]}'


def _choice_actor(name, x, z, **stats):
    return yk('marisa', x, z, name, uuid=uid(_ugly, name), picky=0, **stats)


def _choice_scene(sid, title, hint, lines, vantage, checks, expect=(), late=()):
    """``checks`` are (actor, log pattern) pairs: each choice is logged exactly once by its own actor."""
    def once(window):
        for name, pattern in checks:
            count = len(re.findall(rf'uuid={_uuid_text(_ugly, name)}[^\n]* {pattern}', window))
            if count != 1:
                return f'{name} expected once ({pattern}), got {count}'
        return None

    add(sid, 'meadow', title, title, hint, '约 1 分钟', lines, env=DAY, vantage=vantage, late=late,
        reads=[('读各只的性格与需要', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..40] raw')],
        smoke=dict(ticks=1200, expect=[*expect, *(rf'uuid={_uuid_text(_ugly, name)}[^\n]* {pattern}' for name, pattern in checks)],
                   forbid=[], verify=once))


_choice_scene(
    'choice_nest', '同伴走近草窝：鼓腮宣言或让开',
    '两个棚子各有一只魔理沙守着自己的草窝，开场两秒后各来一只灵梦走近。左边胆大不友善的鼓腮宣告这是自己的窝，右边友善的挪开让出位置。',
    [*(line for x, name, traits in ((-7, 'nest_declare', _pushy), (7, 'nest_yield', _considerate))
       for line in (box(x - 2, 3, -18, x + 2, 3, -12, 'minecraft:oak_planks'),
                    *(block(nx, 0, nz, 'minecraft:oak_fence') for nx in range(x - 2, x + 3)
                      for nz in range(-18, -11) if abs(nx - x) == 2 or nz in (-18, -12)),
                    block(x, 0, -15, 'mcyukkuri:straw_nest[facing=south]'),
                    _choice_actor(name, x - .85, -13.8, yaw=0, energy=55, lead=x < 0, **traits)))],
    (0, -4, 180, 12),
    [('nest_declare', r'nest dispute [^\n]*response=declare'), ('nest_yield', r'nest dispute [^\n]*response=yield')],
    expect=[rf'uuid={_uuid_text(_ugly, "nest_declare")}[^\n]* declared site=.*spoken=true',
            rf'uuid={_uuid_text(_ugly, "nest_yield")}[^\n]* nest gave space '],
    late=[home('nest_declare', -7, -15), home('nest_yield', 7, -15),
          yk('reimu', -7, -13.2, 'nest_peer_west', energy=55, yaw=180),
          yk('reimu', 7, -13.2, 'nest_peer_east', energy=55, yaw=180)])

_choice_scene(
    'choice_food', '向拿苹果的人讨食：骂人索要或软声讨',
    '中间的人手里拿着一个苹果，两边各有一只同样饿的魔理沙。左边胆大不友善的流浪油骂着要吃的；右边友善的是你的宠物，含泪软声讨食，多半走过来向你讨。'
    '也可站到左边等流浪油向你开口，打一下，观察它逃跑或噗咕还击时的声音。',
    # Residents put away or eat a main-hand apple as picnic food. An offhand apple stays visible to both visitors.
    [human('caretaker_sister', 0, 0, 'apple_holder', 0, label='拿苹果的人', attitude=2)[:-1]
     + ',HandItems:[{},{id:"minecraft:apple",count:1}]}',
     _choice_actor('food_demand', -1.4, 0, yaw=-90, nutrition=38, social_wait=0, lead=True,
                   extra='YukkuriPet:{TownRoots:1b}', **_pushy),
     _choice_actor('food_ask', 1.4, 0, yaw=90, nutrition=38, social_wait=0, **_considerate),
     *own('food_ask')],
    (0, 6, 180, 12),
    [('food_demand', r'human food request [^\n]*line=human_food_demand'),
     ('food_ask', r'human food request [^\n]*line=human_food_ask')])

_choice_scene(
    'choice_tool', '见人拿锥：装可爱求饶或退开',
    '围栏中间的人手里拿着锥，两边各有一只魔理沙看得见。左边胆大不友善的装可爱求饶，右边胆小友善的先畏缩，有空地就退开。',
    [human('caretaker_brother', 0, 0, 'tool_holder', 0, label='拿锥的人', attitude=2)[:-1]
     + ',HandItems:[{id:"mcyukkuri:care_awl",count:1},{}]}',
     _choice_actor('tool_plead', -1.5, 0, yaw=-90, social_wait=0, lead=True, **_pushy),
     _choice_actor('tool_withdraw', 1.5, 0, yaw=90, social_wait=0, boldness=25, friendliness=76, self_control=80),
     # Even from opposite corners the holder and yukkuri stay within the 8-block recognition distance.
     *(block(nx, 0, nz, 'minecraft:oak_fence') for nx in range(-4, 5) for nz in range(-2, 3)
       if abs(nx) == 4 or abs(nz) == 2),
     block(0, 0, 4, 'minecraft:hay_block'), box(0, 0, 3, 0, 1, 3, 'minecraft:hay_block')],
    (0, 3, 180, 42),
    [('tool_plead', r'tool response [^\n]*choice=plead'), ('tool_withdraw', r'tool response [^\n]*choice=withdraw')])

_choice_scene(
    'choice_snatch', '同伴嘴里有苹果：抢走或讨不到就离开',
    '左右两头各有一只叼着苹果的灵梦和一只很饿的魔理沙。左边胆大不友善的凑上去讨，被拒绝后把苹果抢走；右边友善的讨不到便走开。'
    '站在八格以外看，人在近旁时魔理沙不敢抢。',
    # The two pairs stay 30 blocks apart: nearer, only one of the two beggars approaches.
    [*(line for x, name, step, traits in ((-19, 'food_snatch', 4, _pushy), (19, 'food_polite', -4, _considerate))
       for line in (_choice_actor(name, x, 0, yaw=-90 if step > 0 else 90, nutrition=18, lead=step > 0, **traits),
                    yk('reimu', x + step, 0, 'serving_' + name, uuid=uid(_ugly, 'serving_' + name),
                       yaw=90 if step > 0 else -90, nutrition=52, boldness=70, friendliness=10, picky=0,
                       extra=_apple_in_mouth),
                    f'data merge entity {sel("serving_" + name)} {{YukkuriLife:{{MealTicks:1}}}}'))],
    (0, 20, 180, 12),
    [('food_snatch', r'beg transfer [^\n]*result=snatched received=minecraft:apple retained=minecraft:air'),
     ('food_polite', r'beg refusal [^\n]*response=LEAVE')])

_choice_scene(
    'choice_toilet', '面前有沙厕：就地乱拉或走去沙厕',
    '两只魔理沙便意一样急，面前四格各有一个沙厕。左边自制低的就地拉在草地上，右边自制高的走到沙厕里解决。',
    [block(-5, 0, 2, 'mcyukkuri:yukkuri_toilet'), block(5, 0, 2, 'mcyukkuri:yukkuri_toilet'),
     _choice_actor('floor_dirty', -5, -2, bladder=76, yaw=0, lead=True, **_pushy),
     _choice_actor('toilet_use', 5, -2, bladder=76, yaw=0, **_considerate)],
    (0, 10, 180, 15),
    [('floor_dirty', r'relieved source=ground [^\n]*accident=true'), ('toilet_use', r'relieved source=facility')])

# The toilet has room for one more portion: the nearer remilia fills it, so the flandre arriving after her uses the ground.
add('pred_toilet', 'meadow', '捕食种上厕所与地面排便', '捕食种上厕所与地面排便',
    '蕾米莉亚和芙兰都急着上厕所，右边的厕所只剩一份空位：近处的蕾米莉亚先坐上去，厕所满了，后到的芙兰改在旁边的干地上解决。',
    '约 1 分钟', [
        block(6, 0, 0, 'mcyukkuri:yukkuri_toilet'), 'data merge block ~6 ~ ~ {Waste:7.0d}',
        yk('remilia', 0, 0, 'rem', bladder=95, nutrition=100, energy=100, yaw=-90, lead=True),
        yk('flandre', -6, 6, 'fla', bladder=95, nutrition=100, energy=100, yaw=-90)],
    env=DAY, vantage=(0, 14),
    reads=[('读厕所内排泄物体积（7→8 满）', 'data get block ~6 ~ ~ Waste'), ('读芙兰', f'yukkuri status {sel("fla")} raw')],
    capture=dict(shots=(1, 40), sequences=((60, 260, 6),), observe=False,
                 views=dict(rem=dict(follow=f'@e[tag={tag("rem")},limit=1]', offset=(.6, .7, 2.4),
                                     criteria='看清蕾米莉亚坐在厕所上排便，翅膀、帽子和身体不穿进厕所或地面。'),
                            fla=dict(follow=f'@e[tag={tag("fla")},limit=1]', offset=(.6, .7, 2.4),
                                     criteria='看清芙兰在地面排便，翅膀、帽子和身体不穿进地面、不悬空。'))),
    smoke=dict(ticks=1200, expect=[r'\[needs\] remilia [^\n]*relieved source=facility', r'\[needs\] flandre [^\n]*relieved source=ground'],
               forbid=[r'\[body\][^\n]* in wall', r'\[body\][^\n]* death settled']))


_PA_NAMES = ('wild_mom', 'wild_dad', 'wild_baby', 'wild_shy', 'wild_insolent', 'wild_starving', 'stray', 'owned')
_PA_IDS = {name: uid('person_attitudes', name) for name in _PA_NAMES}
_PA_TXT = {name: _uuid_text('person_attitudes', name) for name in _PA_NAMES}


def _pa_steps(start_tick, x0, z0, x1, z1, speed_bps):
    dist = math.hypot(x1 - x0, z1 - z0)
    per_tick = speed_bps / 20.0
    n = max(1, math.ceil(dist / per_tick))
    return [(start_tick + i, f'execute positioned ~{x0 + (x1 - x0) * i / n:.3f} ~ ~{z0 + (z1 - z0) * i / n:.3f} run yukkuri scenario tool_operator step')
            for i in range(1, n + 1)]


def _person_attitudes_verify(log):
    food_at = log.find('MCYATT_FOOD_BEGIN')
    strike_at = log.find('MCYATT_STRIKE_BEGIN')
    if food_at < 0 or strike_at < 0:
        return 'missing MCYATT_FOOD_BEGIN or MCYATT_STRIKE_BEGIN marker'
    walk_window = log[:food_at]
    if re.search(r'\[person\][^\n]* person stirs why=rush ', walk_window):
        return 'normal walk (4.3 b/s) triggered a rush stir'
    # Wild avoidance is the normal case: ordinary wild members avoid, while the insolent one insults and the owned one greets.
    answers = {}
    for who, answer in re.findall(r'\[social\][^\n]*uuid=(\S+) [^\n]*human meet target=\S+ answer=(\w+)', walk_window):
        answers.setdefault(who, answer)
    wild_ordinary = ('wild_mom', 'wild_dad', 'wild_baby', 'wild_shy')
    avoided = sum(answers.get(_PA_TXT[n]) == 'AVOID' for n in wild_ordinary)
    if avoided < 2:
        return f'expected ordinary wild family members to avoid, got { {k: answers.get(_PA_TXT[k]) for k in _PA_NAMES} }'
    if answers.get(_PA_TXT['wild_insolent']) != 'INSULT':
        return f'expected wild_insolent to insult, got {answers.get(_PA_TXT["wild_insolent"])}'
    if answers.get(_PA_TXT['owned']) != 'GREET':
        return f'expected owned to greet, got {answers.get(_PA_TXT["owned"])}'
    # After food is held out, the starving one should pluck up courage to beg.
    if not re.search(rf'\[forage\][^\n]*uuid={_PA_TXT["wild_starving"]}[^\n]*hungry beg started', log[food_at:]):
        return 'wild_starving never began begging after food was held out'
    # After the blow on the insolent one, its courage collapses into crying/begging or flight with person_insolent_struck.
    if not re.search(rf'\[threat\][^\n]*uuid={_PA_TXT["wild_insolent"]}[^\n]*struck stance=(?:PLEAD|FLEE)', log[strike_at:]):
        return 'wild_insolent did not collapse into PLEAD or FLEE when struck'
    return None


# Step 1: normal walk up toward the wild family in the grass; Step 2: stand still; Step 3: hold food; Step 4: strike the insolent one.
_pa_walk = _pa_steps(60, 0, 12, 0, 2.2, 4.3)
_pa_kin = f'Mother:{uuid_nbt(_PA_IDS["wild_mom"])},Father:{uuid_nbt(_PA_IDS["wild_dad"])}'
add('person_attitudes', 'meadow', '野生一家、嚣张油、饿急油与流浪/有主对照', '遇人态度：野生躲避为主',
    '草坡窝前住着一家野生油库里（父母与孩子、一只胆小帕秋莉，数值按野生常态抽取），旁有嚣张的野生魔理沙和饿极的野生橙；右侧略远是流浪爱丽丝与有主妖梦。'
    '正常走近时多数野生油会避开、回窝或躲到亲油身后；嚣张的会骂「粪人类／粪奴隶」，饿极的在没找到食物时才鼓起勇气分段讨食；有主的礼貌问候，流浪的会按性格犹豫观望或主动靠近。',
    '约 45 秒，按步骤操作', [
        *shed(0, -6, half=2),
        block(0, 0, -6, 'mcyukkuri:straw_nest[facing=south]'),
        block(-3, 0, -3, 'minecraft:poppy'), block(2, 0, -4, 'minecraft:dandelion'), block(-2, 0, -1, 'minecraft:dandelion'),
        yk('reimu', -1.2, -2.6, 'pa_wild_mom', uuid=_PA_IDS['wild_mom'], label='野生母油', social_wait=0,
           boldness=48, friendliness=54, intelligence=52, self_control=55, attachment=72, yaw=0, lead=True,
           kin=f'Partner:{uuid_nbt(_PA_IDS["wild_dad"])}', **pair_ready()),
        yk('reimu', 1.2, -2.4, 'pa_wild_dad', uuid=_PA_IDS['wild_dad'], label='野生父油', social_wait=0,
           boldness=64, friendliness=46, intelligence=56, self_control=49, attachment=64, yaw=0,
           kin=f'Partner:{uuid_nbt(_PA_IDS["wild_mom"])}', **pair_ready()),
        yk('reimu', -0.2, -3.2, 'pa_wild_baby', uuid=_PA_IDS['wild_baby'], stage='child', label='野生小油', nutrition=85, energy=95, social_wait=0,
           boldness=34, friendliness=58, intelligence=42, self_control=48, attachment=78, yaw=0, kin=_pa_kin),
        yk('patchouli', -3.2, -1.2, 'pa_wild_shy', uuid=_PA_IDS['wild_shy'], label='胆小·野生', nutrition=82, energy=95, social_wait=0,
           boldness=24, friendliness=50, intelligence=62, self_control=60, attachment=55, yaw=0),
        yk('marisa', 2.8, -0.8, 'pa_wild_insolent', uuid=_PA_IDS['wild_insolent'], label='嚣张·野生', nutrition=85, energy=95, social_wait=0,
           boldness=90, friendliness=16, intelligence=45, self_control=18, attachment=22, yaw=0),
        yk('chen', 0.2, -0.2, 'pa_wild_starving', uuid=_PA_IDS['wild_starving'], label='饿极·野生', nutrition=12, energy=90, social_wait=0,
           boldness=50, friendliness=52, intelligence=46, self_control=42, attachment=55, yaw=0),
        yk('alice', 7.0, 0.2, 'pa_stray', uuid=_PA_IDS['stray'], label='流浪', nutrition=82, energy=95, social_wait=0,
           boldness=52, friendliness=55, intelligence=62, self_control=60, attachment=55, yaw=-30,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('myon', 4.6, 2.2, 'pa_owned', uuid=_PA_IDS['owned'], label='有主礼貌', nutrition=85, energy=95, social_wait=0,
           boldness=55, friendliness=75, intelligence=65, self_control=85, attachment=75, yaw=-45),
        f'data modify entity {sel("pa_owned")} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{uuid_nbt(uid("person_attitudes", "keeper"))}}}',
    ], env=DAY, vantage=(1, 13, 180, 12),
    at_spawn=[home('pa_wild_mom', 0, -6), home('pa_wild_dad', 0, -6), home('pa_wild_baby', 0, -6)],
    give=['minecraft:apple 16'],
    reads=[('读八只态度', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..24]')],
    smoke=dict(ticks=900, verify=_person_attitudes_verify,
               commands=[
                   (10, 'execute positioned ~0 ~ ~12 run yukkuri scenario tool_operator enter'),
                   *_pa_walk,
                   (_pa_walk[-1][0] + 1, 'execute positioned ~0 ~ ~2.2 run yukkuri scenario tool_operator move'),
                   (320, 'say MCYATT_FOOD_BEGIN'),
                   (321, 'yukkuri scenario tool_operator give "minecraft:apple" 16'),
                   (322, 'execute if items entity 2d4c7192-2a6d-4da4-9f94-c82721b9de87 weapon.mainhand minecraft:apple run say MCYATT_HAS_APPLE'),
                   (360, f'execute at {sel("pa_wild_starving")} positioned ^ ^ ^4.5 run yukkuri scenario tool_operator move'),
                   (640, 'say MCYATT_STRIKE_BEGIN'),
                   (641, f'execute at {sel("pa_wild_insolent")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (643, f'damage {sel("pa_wild_insolent")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (860, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[person\][^\n]* attitude \w+ -> \w+ person=',
                       r'\[social\][^\n]* human insult target=',
                       r'\[forage\][^\n]* hungry beg started'],
               forbid=[r'\[body\][^\n]* death settled']))


_SC_NAMES = ('pester', 'timid', 'hesitate', 'cold', 'crowd', 'comfort')
_SC_IDS = {name: uid('street_contact', name) for name in _SC_NAMES}
_SC_TXT = {name: _uuid_text('street_contact', name) for name in _SC_NAMES}


def _street_contact_verify(log):
    walk_at = log.find('MCYSC_WALK_OFF')
    fight_at = log.find('MCYSC_FIGHT_BEGIN')
    if walk_at < 0 or fight_at < 0:
        return 'missing MCYSC_FIGHT_BEGIN or MCYSC_WALK_OFF marker'
    before_walk = log[:walk_at]
    if not re.search(rf'\[social\][^\n]*uuid={_SC_TXT["pester"]}[^\n]*stray ask start[^\n]*style=PESTER', before_walk):
        return 'sc_pester did not start a PESTER stray ask'
    if not re.search(rf'\[social\][^\n]*uuid={_SC_TXT["timid"]}[^\n]*stray ask start[^\n]*style=TIMID', before_walk):
        return 'sc_timid did not start a TIMID stray ask'
    hesitated = re.search(rf'\[social\][^\n]*uuid={_SC_TXT["hesitate"]}[^\n]*(?:human hesitate|stray ask start[^\n]*style=HESITATE)', before_walk)
    if not hesitated:
        return 'sc_hesitate (kind & timid) did not hesitate/peek'
    if re.search(rf'\[social\][^\n]*uuid={_SC_TXT["cold"]}[^\n]*stray ask start', before_walk):
        return 'sc_cold (cold & timid) should not ask a stranger'
    if not re.search(rf'\[social\][^\n]*uuid={_SC_TXT["comfort"]}[^\n]*comfort take_it_easy[^\n]*reason=player_angry', log[fight_at:]):
        return 'sc_comfort did not offer 「慢慢来」 after witnessing the player fight'
    if not re.search(r'\[social\][^\n]*stray ask refused[^\n]*reason=walked_away', log):
        return 'no stray reacted to being walked away from / ignored'
    return None


_sc_walk_off = _pa_steps(680, 0, 1.0, 0, 13.0, 4.3)
add('street_contact', 'meadow', '街头流浪油主动找人、犹豫偷看与慢慢来安慰', '主动找人：缠人、怯问、想又不敢与慢慢来',
    '街边站着几只吃饱且身边没有徽章宠物的流浪油：大胆嚣张的魔理沙主动缠着喊要被收养，温厚略怯的灵梦怯怯开口求收留，'
    '又善良又胆小的帕秋莉走近一半停下看、退回角落再偷看，冷淡胆小的爱丽丝直接躲开，后面的妖梦看到有人在求会斟酌是否挤上去；'
    '身旁天真善良的小宠物橙在你当面打斗后，会上前轻声说「慢慢来」。走开或冷落久了，被拒的流浪油按性格骂人、缩回或垂头离开，一天内不再缠同一个人。',
    '约 45 秒，站着观察后再打一下怪或走开', [
        box(-6, -1, -7, 6, -1, 5, 'minecraft:cobblestone'),
        box(-3, 0, -2, -3, 1, 0, 'minecraft:oak_planks'),
        block(-5, 0, -5, 'mcyukkuri:cardboard_shelter[facing=south]'),
        block(5, 0, -5, 'minecraft:lantern'),
        yk('marisa', 0.0, -2.4, 'sc_pester', uuid=_SC_IDS['pester'], label='缠人·流浪', nutrition=85, energy=95, affection=95,
           boldness=86, friendliness=22, intelligence=45, self_control=22, attachment=54, yaw=0, lead=True,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('reimu', 2.4, -2.2, 'sc_timid', uuid=_SC_IDS['timid'], label='怯问·流浪', nutrition=85, energy=95,
           boldness=46, friendliness=78, intelligence=52, self_control=60, attachment=80, yaw=-35,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('patchouli', -4.8, -1.6, 'sc_hesitate', uuid=_SC_IDS['hesitate'], label='想又不敢', nutrition=85, energy=95,
           boldness=18, friendliness=88, intelligence=50, self_control=65, attachment=78, yaw=65,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('alice', 5.2, -1.6, 'sc_cold', uuid=_SC_IDS['cold'], label='冷淡胆小', nutrition=85, energy=95,
           boldness=18, friendliness=18, intelligence=55, self_control=55, attachment=20, yaw=-65,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('myon', 0.5, -4.8, 'sc_crowd', uuid=_SC_IDS['crowd'], label='观望不挤', nutrition=85, energy=95,
           boldness=30, friendliness=78, intelligence=50, self_control=60, attachment=72, yaw=0,
           extra='YukkuriPet:{TownRoots:1b}'),
        yk('chen', 1.6, 2.2, 'sc_comfort', uuid=_SC_IDS['comfort'], label='天真善良', nutrition=88, energy=95,
           boldness=68, friendliness=88, intelligence=28, self_control=68, attachment=78, yaw=150),
        *own('sc_comfort'),
    ], env=DAY, vantage=(0, 11, 180, 16),
    reads=[('读六只状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..24]')],
    smoke=dict(ticks=920, verify=_street_contact_verify,
               commands=[
                   (10, 'execute positioned ~0 ~ ~1 run yukkuri scenario tool_operator enter'),
                   (11, f'data modify entity {sel("sc_comfort")} {OWNED}.Owner set from entity {OPERATOR} UUID'),
                   (140, 'say MCYSC_FIGHT_BEGIN'),
                   (142, 'summon minecraft:zombie ~0.8 ~ ~1.8 {Tags:["scn","sc_foe"],Health:20f}'),
                   (146, 'yukkuri scenario tool_operator attack @e[tag=sc_foe,limit=1]'),
                   (152, 'kill @e[tag=sc_foe]'),
                   (679, 'say MCYSC_WALK_OFF'),
                   *_sc_walk_off,
                   (_sc_walk_off[-1][0] + 1, 'execute positioned ~0 ~ ~13.0 run yukkuri scenario tool_operator move'),
                   (890, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[social\][^\n]* stray ask start ',
                       r'\[social\][^\n]* comfort take_it_easy '],
               forbid=[r'\[body\][^\n]* death settled']))


_HA_NAMES = ('mom', 'dad', 'child', 'baby')
_HA_IDS = {name: uid('home_attacked', name) for name in _HA_NAMES}


def _home_attacked_verify(window):
    if not re.search(r'\[person\][^\n]*stranger in home ground', window):
        return 'family never noticed the stranger entering home ground'
    if not re.search(r'\[threat\][^\n]*threat hide begun', window):
        return 'no family member entered lasting hide after being attacked'
    if not re.search(r'\[threat\][^\n]*home evacuated blows=', window):
        return 'repeated blows at home did not trigger home evacuation'
    return None


_ha_kin = f'Mother:{uuid_nbt(_HA_IDS["mom"])},Father:{uuid_nbt(_HA_IDS["dad"])}'
add('home_attacked', 'meadow', '家里进了陌生人并连打两次：全家警醒、带娃躲藏并避开旧窝', '家里遇袭：逃离、躲藏与疏散',
    '草坡窝前住着一家四口（父母、子油和赤油），东西两旁与北边远端各有蕨丛遮蔽。'
    '陌生人走进窝前 8 格时全家警醒停下玩耍；第一下后父母带或呼唤孩子逃进遮蔽并躲一阵（不 4 秒冒头），'
    '连打第二下后全家暂时避开旧窝，人走远 1 到 5 分钟后胆大的成体会先回来查看。',
    '约 5 分钟（可加速）', [
        *shed(0, 6, half=2),
        block(0, 0, 6, 'mcyukkuri:straw_nest[facing=south]'),
        box(-12, 0, 2, -6, 0, 8, 'minecraft:fern'),
        box(6, 0, 2, 12, 0, 8, 'minecraft:fern'),
        box(-10, 0, -24, 10, 0, -18, 'minecraft:fern'),
        yk('reimu', -0.9, 8.8, 'ha_mom', uuid=_HA_IDS['mom'], label='母油', social_wait=0,
           boldness=56, friendliness=52, intelligence=58, self_control=55, attachment=78, yaw=0, lead=True,
           kin=f'Partner:{uuid_nbt(_HA_IDS["dad"])}', **pair_ready()),
        yk('reimu', 0.9, 8.8, 'ha_dad', uuid=_HA_IDS['dad'], label='父油', social_wait=0,
           boldness=66, friendliness=48, intelligence=56, self_control=52, attachment=72, yaw=0,
           kin=f'Partner:{uuid_nbt(_HA_IDS["mom"])}', **pair_ready()),
        yk('reimu', 0.1, 7.6, 'ha_child', uuid=_HA_IDS['child'], stage='child', label='子油', nutrition=85, energy=95, social_wait=0,
           boldness=38, friendliness=56, intelligence=44, self_control=50, attachment=78, yaw=0, kin=_ha_kin),
        yk('reimu', -0.4, 7.8, 'ha_baby', uuid=_HA_IDS['baby'], stage='baby', label='赤油', nutrition=85, energy=95, social_wait=0,
           boldness=30, friendliness=56, intelligence=40, self_control=45, attachment=82, yaw=0, kin=_ha_kin),
    ], env=DAY, vantage=(0, 18, 180, 14),
    at_spawn=[home('ha_mom', 0, 6), home('ha_dad', 0, 6), home('ha_child', 0, 6), home('ha_baby', 0, 6)],
    reads=[('读四口状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..48]')],
    smoke=dict(ticks=6200, verify=_home_attacked_verify,
               commands=[
                   (10, 'execute positioned ~0 ~ ~18 run yukkuri scenario tool_operator enter'),
                   (40, 'execute positioned ~0 ~ ~14 run yukkuri scenario tool_operator move'),
                   (70, 'execute positioned ~0 ~ ~11.5 run yukkuri scenario tool_operator move'),
                   (95, 'execute positioned ~0 ~ ~9.8 run yukkuri scenario tool_operator move'),
                   (120, 'say MCYHA_STRIKE1'),
                   (121, f'execute at {sel("ha_mom")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (123, f'damage {sel("ha_mom")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (320, 'say MCYHA_10S'),
                   (420, 'say MCYHA_STRIKE2'),
                   (421, f'execute at {sel("ha_mom")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (423, f'damage {sel("ha_mom")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (460, 'yukkuri scenario tool_operator leave'),
                   (1320, 'say MCYHA_1M'),
                   (6120, 'say MCYHA_5M'),
               ],
               expect=[r'\[person\][^\n]*stranger in home ground',
                       r'\[threat\][^\n]*threat hide begun',
                       r'\[threat\][^\n]*home evacuated blows='],
               forbid=[r'\[body\][^\n]* death settled']))


_GF_NAMES = ('gentle', 'timid', 'insolent')
_GF_IDS = {name: uid('greet_forced', name) for name in _GF_NAMES}
_GF_TXT = {name: _uuid_text('greet_forced', name) for name in _GF_NAMES}


def _gf_cycle(start_tick, stop_tick, name, offset=0, step=30):
    cmds = []
    for t in range(start_tick + offset, stop_tick, step):
        cmds.append((t, f'execute at {sel("gf_" + name)} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'))
        cmds.append((t + 2, f'yukkuri scenario tool_operator use_on {sel("gf_" + name)}'))
    return cmds


def _greet_forced_verify(log):
    for marker in ('MCYGF_ONCE', 'MCYGF_TEN', 'MCYGF_AFTER_WAIT', 'MCYGF_STRIKE'):
        if marker not in log:
            return f'missing marker {marker}'
    once_at = log.find('MCYGF_ONCE')
    ten_at = log.find('MCYGF_TEN')
    wait_at = log.find('MCYGF_AFTER_WAIT')
    strike_at = log.find('MCYGF_STRIKE')

    def events_in(window, name):
        return re.findall(
            rf'\[social\][^\n]*uuid={_GF_TXT[name]}[^\n]*greet reflex [^\n]*state=(\w+) stage=(\w+) strain=([\d.]+)',
            window,
        )

    once_g = events_in(log[once_at:ten_at], 'gentle')
    once_t = events_in(log[once_at:ten_at], 'timid')
    if not once_g or once_g[0][0] != 'GLAD':
        return f'expected gentle first greet to be GLAD, got {once_g}'
    if len(once_g) != 1:
        return f'mid-answer click must be ignored during gentle first answer, got {once_g}'
    if 'greet reflex ignored reason=answering' not in log[once_at:ten_at]:
        return 'expected mid-answer click to log reason=answering'
    if not once_t or once_t[0][0] not in ('SHY', 'AFRAID'):
        return f'expected timid first greet to be SHY/AFRAID, got {once_t}'

    ten_g = events_in(log[ten_at:wait_at], 'gentle')
    ten_t = events_in(log[ten_at:wait_at], 'timid')
    ten_i = events_in(log[ten_at:wait_at], 'insolent')
    if len(ten_g) < 8 or not any(s == 'TORMENT_BROKEN' for s, _, _ in ten_g):
        return f'gentle did not escalate to TORMENT_BROKEN over full answers: {ten_g}'
    if not any(s == 'TORMENT_PLEAD' for s, _, _ in ten_t):
        return f'timid never pleaded during repeated full-answer greets: {ten_t}'
    if not any(s == 'ANGRY' for s, _, _ in ten_i):
        return f'insolent never turned ANGRY during repeated full-answer greets: {ten_i}'

    wait_g = events_in(log[wait_at:strike_at], 'gentle')
    if not wait_g or wait_g[0][1] != 'FRESH':
        return f'expected gentle stage to cool back to FRESH after waiting, got {wait_g}'

    strike_t = events_in(log[strike_at:], 'timid')
    strike_i = events_in(log[strike_at:], 'insolent')
    if not strike_t or strike_t[0][0] == 'GLAD':
        return f'timid answered GLAD after being struck: {strike_t}'
    if not strike_i or strike_i[0][0] not in ('ANGRY', 'BEATEN'):
        return f'expected insolent after strike to be ANGRY or BEATEN, got {strike_i}'
    return None


add('greet_forced', 'meadow', '温厚灵梦、胆小帕秋莉与嚣张魔理沙', '强迫回礼：挨打与连点折磨',
    '草地上排着三只性格迥异的油库里：温厚耐心的灵梦、胆小怕生的帕秋莉、嚣张暴躁的魔理沙。'
    '挨打、害怕、生气、含食或刚睡醒时右键招呼，它们都会先不由自主回礼再露出真情；'
    '回礼演完前再打招呼不算数；每次演完接着连招呼会从开心／胆怯递进到困惑、烦躁、哀求（嚣张的辱骂），最后哭着嘶哑回礼，歇够再慢慢恢复。',
    '约 2 分钟，按步骤操作', [
        block(-3, 0, -3, 'minecraft:poppy'), block(3, 0, -3, 'minecraft:dandelion'),
        yk('reimu', -2.4, 0.0, 'gf_gentle', uuid=_GF_IDS['gentle'], label='温厚耐心', nutrition=85, energy=95, social_wait=0,
           boldness=50, friendliness=82, intelligence=58, self_control=80, attachment=75, yaw=0),
        f'data modify entity {sel("gf_gentle")} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{uuid_nbt(uid("greet_forced", "keeper"))}}}',
        yk('patchouli', 0.0, 0.0, 'gf_timid', uuid=_GF_IDS['timid'], label='胆小怕生', nutrition=85, energy=95, social_wait=0,
           boldness=22, friendliness=50, intelligence=60, self_control=32, attachment=65, yaw=0),
        yk('marisa', 2.4, 0.0, 'gf_insolent', uuid=_GF_IDS['insolent'], label='嚣张暴躁', nutrition=85, energy=95, social_wait=0,
           boldness=90, friendliness=16, intelligence=45, self_control=18, attachment=22, yaw=0),
    ], env=DAY, vantage=(0, 8.5, 180, 14),
    reads=[('读三只状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..16]')],
    smoke=dict(ticks=3420, verify=_greet_forced_verify,
               commands=[
                   (10, 'execute positioned ~0 ~ ~3 run yukkuri scenario tool_operator enter'),
                   (20, 'say MCYGF_ONCE'),
                   (22, f'execute at {sel("gf_gentle")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (24, f'yukkuri scenario tool_operator use_on {sel("gf_gentle")}'),
                   (30, f'yukkuri scenario tool_operator use_on {sel("gf_gentle")}'),
                   (36, f'execute at {sel("gf_timid")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (38, f'yukkuri scenario tool_operator use_on {sel("gf_timid")}'),
                   (46, f'execute at {sel("gf_insolent")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (48, f'yukkuri scenario tool_operator use_on {sel("gf_insolent")}'),
                   (115, 'say MCYGF_TEN'),
                   *_gf_cycle(120, 1650, 'gentle', offset=0, step=30),
                   *_gf_cycle(120, 1300, 'timid', offset=10, step=30),
                   *_gf_cycle(120, 1100, 'insolent', offset=20, step=30),
                   (3280, 'say MCYGF_AFTER_WAIT'),
                   (3282, f'execute at {sel("gf_gentle")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (3284, f'yukkuri scenario tool_operator use_on {sel("gf_gentle")}'),
                   (3310, 'say MCYGF_STRIKE'),
                   (3312, f'execute at {sel("gf_timid")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (3314, f'damage {sel("gf_timid")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (3326, f'execute at {sel("gf_timid")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (3328, f'yukkuri scenario tool_operator use_on {sel("gf_timid")}'),
                   (3344, f'execute at {sel("gf_insolent")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (3346, f'damage {sel("gf_insolent")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (3358, f'execute at {sel("gf_insolent")} positioned ~ ~ ~1.3 run yukkuri scenario tool_operator move'),
                   (3360, f'yukkuri scenario tool_operator use_on {sel("gf_insolent")}'),
                   (3400, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[social\][^\n]* greet reflex ',
                       r'\[social\][^\n]* greet reflex ignored reason=answering',
                       r'\[punishment\][^\n]* incident=forced_greet '],
               forbid=[r'\[body\][^\n]* death settled']))


# ====================================================================================================== wild food and the field
_WF_NAMES = ('kind', 'plain', 'greedy')
_WF_TXT = {name: _uuid_text('wild_food_day', name) for name in _WF_NAMES}
add('wild_food_day', 'meadow', '田、浆果丛和蜂巢旁的野生三只', '野外吃什么与偷菜',
    '草地上有一块围了栅栏的田（胡萝卜和一个西瓜），田外是几丛结果的甜浆果、一个装满蜜的蜂巢和几朵花。温厚、普通、嚣张的三只饿了自己找吃的：'
    '先挑浆果、蜂蜜、花，找不到才啃草；温厚的绕开田，看见你在会开口讨；普通的趁看不见人才进田；嚣张的直接宣布田是自己的。你走过去时看它们跑、道歉还是顶嘴。',
    '约 2 分钟（可倍速一天）', [
        box(-6, -1, -6, 6, -1, -3, 'minecraft:farmland[moisture=7]'),
        *[block(x, 0, z, 'minecraft:carrots[age=7]') for x in (-5, -3, -1, 1) for z in (-5, -4)],
        block(4, 0, -5, 'minecraft:melon'),
        box(-7, 0, -7, 7, 0, -7, 'minecraft:oak_fence[east=true,west=true]'),
        *[block(x, 0, 3, 'minecraft:sweet_berry_bush[age=3]') for x in (-6, -5, 4, 5)],
        block(7, 0, 0, 'minecraft:bee_nest[facing=west,honey_level=5]'),
        block(-7, 0, 0, 'minecraft:poppy'), block(-7, 0, 1, 'minecraft:dandelion'),
        box(-3, 0, 5, 3, 0, 6, 'minecraft:short_grass', 'keep'),
        yk('reimu', -4, 0, 'kind', uuid=uid('wild_food_day', 'kind'), label='温厚', nutrition=35, energy=95, yaw=180,
           boldness=45, friendliness=85, self_control=80, attachment=70),
        yk('marisa', -1, -2, 'plain', uuid=uid('wild_food_day', 'plain'), label='普通', nutrition=35, energy=95, yaw=180,
           boldness=45, friendliness=40, self_control=40, attachment=40),
        yk('reimu', 4, 0, 'greedy', uuid=uid('wild_food_day', 'greedy'), label='嚣张', nutrition=35, energy=95, yaw=180, lead=True,
           boldness=85, friendliness=12, self_control=12, attachment=20),
    ], env=DAY, vantage=(0, 12, 0, 20),
    reads=[('读三只状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..16]'),
           ('读蜂巢', 'data get block ~7 ~ ~0')],
    smoke=dict(ticks=4800,
               expect=[r'\[forage\][^\n]* wild take kind=(?:BERRY|HONEY|FLOWER)\b',
                       # The three ways with the field: the kind one goes round it, the ordinary one takes on the sly, the scoundrel claims it.
                       rf'\[forage\][^\n]*uuid={_WF_TXT["kind"]} [^\n]* left field be source=',
                       rf'\[forage\][^\n]*uuid={_WF_TXT["plain"]} [^\n]* wild take kind=(?:CROP|MELON) [^\n]*owned=true manner=SNEAK\b',
                       rf'\[forage\][^\n]*uuid={_WF_TXT["greedy"]} [^\n]* wild take kind=(?:CROP|MELON) [^\n]*owned=true manner=CLAIM\b'],
               forbid=[rf'\[forage\][^\n]*uuid={_WF_TXT["kind"]} [^\n]* wild take [^\n]*owned=true',
                       r'\[body\][^\n]* invariant\b']))

# Starved with nothing but droppings about, and starved with an apple beside them: only the first turns to the heap.
_LR_ONLY, _LR_APPLE = (_uuid_text('last_resort', name) for name in ('only', 'apple'))
add('last_resort', 'meadow', '走投无路：只有嗯嗯的与旁边有苹果的', '走投无路吃嗯嗯',
    '两间石头小围栏，里面各有一只饿到极点的灵梦和一坨嗯嗯。左边那间什么吃的都没有，它边哭边抱怨地吃下嗯嗯；右边那间地上有一个苹果，它只吃苹果，不碰嗯嗯。',
    '约 1 分钟', [
        box(-8, -1, -3, 8, -1, 3, 'minecraft:stone'),
        box(-8, 0, -3, 8, 2, 3, 'minecraft:stone', 'keep'),
        box(-7, 0, -2, -3, 2, 2, 'minecraft:air'), box(3, 0, -2, 7, 2, 2, 'minecraft:air'),
        box(-2, 0, -3, 2, 2, 3, 'minecraft:air'),
        block(-4, 0, 0, 'mcyukkuri:yukkuri_poop'), 'data merge block ~-4 ~ ~0 {Volume:3.0d}',
        block(4, 0, 0, 'mcyukkuri:yukkuri_poop'), 'data merge block ~4 ~ ~0 {Volume:3.0d}',
        'summon minecraft:item ~6.5 ~ ~1.5 {Item:{id:"minecraft:apple",count:1}}',
        yk('reimu', -6, 0, 'only', uuid=uid('last_resort', 'only'), label='什么都没有', nutrition=1, energy=95, yaw=-90, lead=True),
        yk('reimu', 6, 0, 'apple', uuid=uid('last_resort', 'apple'), label='旁边有苹果', nutrition=1, energy=95, yaw=90),
    ], env=DAY, vantage=(0, 10, 0, 30),
    reads=[('读两只状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..16]')],
    smoke=dict(ticks=900,
               expect=[rf'\[forage\][^\n]*uuid={_LR_ONLY} [^\n]* last resort heap=',
                       rf'\[meal\][^\n]*uuid={_LR_ONLY}[^\n]*swallowed item=mcyukkuri:yukkuri_waste\b',
                       rf'\[meal\][^\n]*uuid={_LR_APPLE}[^\n]*swallowed item=minecraft:apple\b'],
               forbid=[rf'\[forage\][^\n]*uuid={_LR_APPLE} [^\n]* last resort', r'\[body\][^\n]* invariant\b']))


_HS_NAMES = ('near', 'far', 'grass', 'sleep', 'wall', 'hunter')
_HS_IDS = {name: uid('hail_shout', name) for name in _HS_NAMES}
_HS_TXT = {name: _uuid_text('hail_shout', name) for name in _HS_NAMES}


def _hail_shout_verify(log):
    for marker in ('MCYHS_CLICK', 'MCYHS_SHOUT', 'MCYHS_HAIL'):
        if marker not in log:
            return f'missing marker {marker}'
    c_at = log.find('MCYHS_CLICK')
    s_at = log.find('MCYHS_SHOUT')
    h_at = log.find('MCYHS_HAIL')

    click_win = log[c_at:s_at]
    if not re.search(rf'\[social\][^\n]*uuid={_HS_TXT["near"]}[^\n]*greet reflex [^\n]*why=click[^\n]*hiding_giveaway=false muffled=false', click_win):
        return 'in-reach calm reimu standing in tall grass did not answer normally with why=click hiding_giveaway=false muffled=false'

    shout_win = log[s_at:h_at]
    if not re.search(rf'\[social\][^\n]*uuid={_HS_TXT["far"]}[^\n]*greet reflex [^\n]*why=shout', shout_win):
        return '10-block targeted shout did not make far marisa answer with why=shout'
    if not re.search(rf'\[predator\][^\n]*uuid={_HS_TXT["hunter"]}[^\n]*heard_shout come=true', shout_win):
        return 'hungry hunter did not decide to investigate the shout'

    hail_win = log[h_at:]
    near_h = re.search(rf'\[social\][^\n]*uuid={_HS_TXT["near"]}[^\n]* t=(\d+) [^\n]*greet reflex [^\n]*why=hail', hail_win)
    grass_h = re.search(rf'\[social\][^\n]*uuid={_HS_TXT["grass"]}[^\n]* t=(\d+) [^\n]*greet reflex [^\n]*why=hail[^\n]*hiding_giveaway=true (muffled=true|muffled=false muffle_queued=true)', hail_win)
    hunter_h = re.search(rf'\[social\][^\n]*uuid={_HS_TXT["hunter"]}[^\n]* t=(\d+) [^\n]*greet reflex [^\n]*why=hail', hail_win)
    if not near_h:
        return 'near reimu did not answer all-round hail'
    if not grass_h:
        return 'hiding grass chen did not answer muffled hail with hiding_giveaway=true and real muffled/muffle_queued flag'
    if not hunter_h:
        return 'hunter remilia did not answer all-round hail'
    if not re.search(rf'\[predator\][^\n]*uuid={_HS_TXT["hunter"]}[^\n]*heard_shout ignored reason=busy', hail_win):
        return 'hunter already investigating shout was restarted by second hail'
    if int(grass_h[1]) <= int(near_h[1]):
        return f'expected near quick reimu ({near_h[1]}) to answer hail before hidden timid chen ({grass_h[1]})'
    if re.search(rf'\[social\][^\n]*uuid={_HS_TXT["sleep"]}[^\n]*greet reflex [^\n]*why=hail', hail_win):
        return 'sleeping alice must not hear or answer hail'
    if re.search(rf'\[social\][^\n]*uuid={_HS_TXT["wall"]}[^\n]*greet reflex [^\n]*why=hail', hail_win):
        return 'wall-blocked patchouli at 10 blocks must not hear hail'
    return None


def _hs_grass_patch(x0, z0, x1, z1):
    out = []
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            out.append(f'setblock ~{x} ~0 ~{z} minecraft:tall_grass[half=lower] replace')
            out.append(f'setblock ~{x} ~1 ~{z} minecraft:tall_grass[half=upper] replace')
    return out


add('hail_shout', 'meadow', '打招呼与隔空喊话全景', '隔空喊话：近身、远视、草丛、睡者、隔墙与捕食种',
    '围绕原点摆出六只个体：近处伸手可及的灵梦、前方 10 格看得见的魔理沙、草丛里躲着的橙、地上睡着的爱丽丝、石墙后 10 格外的帕秋莉，以及数秒后从西北侧出现的饥饿捕食种蕾米莉亚。'
    '近身空手右键是普通打招呼；对准 10 格外的右键大声喊；不对准谁按住 R 选「打招呼」全院喊：听见的错开回礼，草丛里的发闷声颤抖、不弹气泡且暴露给捕食种，睡着和墙后远处的听不见，捕食种听见喊声会过来查看并回礼。',
    '约 1 分钟，按步骤操作', [
        box(6, 0, -3, 6, 2, 3, 'minecraft:stone_bricks'),
        box(12, 0, -3, 12, 2, 3, 'minecraft:stone_bricks'),
        box(6, 0, -3, 12, 2, -3, 'minecraft:stone_bricks'),
        box(6, 0, 3, 12, 2, 3, 'minecraft:stone_bricks'),
        # Leafy hedge hiding the hunter's ground line of sight on arrival while letting the shout pass at full range (BlockTags.LEAVES).
        box(-8, 0, -7, -8, 2, -1, 'minecraft:oak_leaves[persistent=true]'),
        box(-13, 0, -1, -8, 2, -1, 'minecraft:oak_leaves[persistent=true]'),
        box(-7, 0, 2, -7, 0, 6, 'minecraft:oak_fence'),
        box(-3, 0, 2, -3, 0, 6, 'minecraft:oak_fence'),
        box(-7, 0, 2, -3, 0, 2, 'minecraft:oak_fence'),
        box(-7, 0, 6, -3, 0, 6, 'minecraft:oak_fence'),
        *_hs_grass_patch(-6, 3, -4, 5),
        # Calm grass tuft under hs_near: standing in grass without hiding must answer normally (not muffled/trembling).
        *_hs_grass_patch(0, 2, 0, 2),
        yk('reimu', 0.0, 2.2, 'hs_near', uuid=_HS_IDS['near'], label='近处·伸手可及', nutrition=85, energy=95, rest_wait=12000,
           social_wait=0, boldness=80, friendliness=75, intelligence=80, self_control=65, attachment=65, yaw=180),
        yk('marisa', 0.0, 10.0, 'hs_far', uuid=_HS_IDS['far'], label='前方·10格看得见', nutrition=85, energy=95, rest_wait=12000,
           social_wait=0, boldness=60, friendliness=60, intelligence=55, self_control=50, attachment=50, yaw=180),
        yk('chen', -5.0, 4.0, 'hs_grass', uuid=_HS_IDS['grass'], label='草丛·躲藏闷声', nutrition=85, energy=95, rest_wait=12000,
           social_wait=0, boldness=25, friendliness=60, intelligence=35, self_control=45, attachment=50, yaw=-90),
        yk('alice', 5.0, 4.0, 'hs_sleep', uuid=_HS_IDS['sleep'], label='睡着·听不见', nutrition=85, energy=0,
           social_wait=0, boldness=50, friendliness=60, intelligence=60, self_control=60, attachment=50, yaw=90),
        yk('patchouli', 10.0, 0.0, 'hs_wall', uuid=_HS_IDS['wall'], label='墙后·听不见', nutrition=85, energy=95, rest_wait=12000,
           social_wait=0, boldness=50, friendliness=60, intelligence=65, self_control=60, attachment=50, yaw=-90),
    ], env={'time': 'morning'}, vantage=(0, 14, 180, 35),
    late=[Retry(yk('remilia', -11.0, -5.0, 'hs_hunter', uuid=_HS_IDS['hunter'], label='捕食种·闻声查看', nutrition=30, energy=95, rest_wait=12000,
                   social_wait=0, boldness=75, friendliness=30, intelligence=60, self_control=50, attachment=30, yaw=135),
                sel('hs_near'), tries=1, first=120)],
    reads=[('读六只状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..20]')],
    smoke=dict(ticks=400, verify=_hail_shout_verify,
               commands=[
                   (10, 'execute positioned ~0 ~ ~0 run yukkuri scenario tool_operator enter'),
                   (20, 'say MCYHS_CLICK'),
                   (22, f'yukkuri scenario tool_operator use_on {sel("hs_near")}'),
                   (170, 'say MCYHS_SHOUT'),
                   (172, f'yukkuri scenario tool_operator shout {sel("hs_far")}'),
                   (270, 'say MCYHS_HAIL'),
                   (272, 'yukkuri scenario tool_operator hail'),
                   (380, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[social\][^\n]* greet reflex [^\n]*why=click',
                       r'\[social\][^\n]* greet reflex [^\n]*why=shout',
                       r'\[social\][^\n]* hail all ',
                       r'\[social\][^\n]* hiding_giveaway=true (muffled=true|muffle_queued=true)',
                       r'\[predator\][^\n]* heard_shout come=true'],
               forbid=[r'\[body\][^\n]* death settled']))


# Treasures are for the young (user 12-27, 12-28): a juvenile goes after pretty things near home, lays them by the bed and plays with
# them, the baby plays in the nest, the grown mother walks past the same things.
_tr = {name: uid('treasures', name) for name in ('mother', 'child', 'baby')}
_tr_txt = {name: _uuid_text('treasures', name) for name in _tr}


def _treasures_verify(log):
    grown = re.search(rf'\[treasure\][^\n]*uuid={_tr_txt["mother"]} [^\n]*(picked up|stored item|play picked up)', log)
    if grown:
        return f'the grown mother took part: {grown.group(0)[:200]}'
    order = [rf'\[treasure\][^\n]*uuid={_tr_txt["child"]} [^\n]*picked up drop=',
             rf'\[treasure\][^\n]*uuid={_tr_txt["child"]} [^\n]*stored item=']
    at = 0
    for pattern in order:
        found = re.compile(pattern).search(log, at)
        if not found:
            return f'the child did not bring a treasure home: {pattern}'
        at = found.end()
    played = [who for who in ('child', 'baby')
              if re.search(rf'\[treasure\][^\n]*uuid={_tr_txt[who]} [^\n]*play laid down display=[0-9a-f]', log)]
    return None if played else 'neither child picked a kept treasure up to play and laid it down again'


add('treasures', 'meadow', '孩子捡宝物回窝、叼着玩，亲油不动心', '寻宝是孩子的事',
    '一家三口住在土丘洞里：亲油、子油和赤油，窝里摆着子油自己的一颗钻石，洞口外散着几样小东西。'
    '看子油走出去叼起一样，拖回窝边放下；无聊时把自己的宝物叼起来高兴一会儿又放回去，赤油也会在窝里玩。亲油不去捡。',
    '约 2 分钟', [
        # A south-facing earth mound with a room behind a one-cell doorway: a home the family can own.
        box(-4, 0, -8, 4, 2, 0, 'minecraft:dirt'), box(-4, 3, -8, 4, 3, 0, 'minecraft:grass_block'),
        box(0, 0, 0, 0, 3, 0, 'minecraft:air'), box(-2, 0, -5, 2, 1, -1, 'minecraft:air'),
        yk('reimu', 0, -2, 'tr_mother', uuid=_tr['mother'], label='亲油', yaw=0),
        yk('reimu', .6, -1.2, 'tr_child', uuid=_tr['child'], label='子油', stage='child', yaw=0, lead=True, boldness=60,
           intelligence=85, extra='YukkuriDailyLife:{Boredom:80}', kin=kin_of(Mother=_tr['mother'])),
        yk('reimu', -1, -3, 'tr_baby', uuid=_tr['baby'], label='赤油', stage='baby', yaw=0, intelligence=85,
           extra='YukkuriDailyLife:{Boredom:80}', kin=kin_of(Mother=_tr['mother'])),
        kept_treasure('minecraft:diamond', 1.5, -3.5, _tr['child'], 'tr_kept'),
        # Outside the doorway, inside the young one's tether round its mother.
        item('minecraft:emerald', 1, 0, 1, 'tr_emerald', lasting=True),
        item('minecraft:amethyst_shard', 1, -2, 1, 'tr_shard', lasting=True),
        item('minecraft:quartz', 1, 1, 1, 'tr_quartz', lasting=True),
    ], at_spawn=[home(who, 0, -1) for who in ('tr_mother', 'tr_child', 'tr_baby')], env=DAY, vantage=(0, 7, 180, 18),
    reads=[('读子油', f'yukkuri status {sel("tr_child")} raw'), ('读亲油', f'yukkuri status {sel("tr_mother")} raw')],
    smoke=dict(ticks=5000, verify=_treasures_verify,
               expect=[r'\[treasure\][^\n]* stored item=', r'\[treasure\][^\n]* play picked up item='],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled']))


# ---- MD-57: leaking as a physiological reaction, puddle life/rain wash, bystander reactions, scoundrel taunt pee ----
_PEE_NAMES = ('mother', 'baby', 'sib_bold', 'sib_timid', 'stranger', 'scoundrel_mom', 'scoundrel_kid')
_PEE_IDS = {name: uid('pee_reactions', name) for name in _PEE_NAMES}
_PEE_TXT = {name: _uuid_text('pee_reactions', name) for name in _PEE_NAMES}


def _verify_pee_reactions(window):
    baby = _PEE_TXT['baby']
    mother = _PEE_TXT['mother']
    if not re.search(rf'\[leak\][^\n]*uuid={baby} [^\n]*result=flow\b', window):
        return 'baby did not leak from the strong drop stimulus'
    if not re.search(rf'\[needs\][^\n]*uuid={baby}[^\n]* puddle placed\b', window):
        return 'no server-owned puddle was placed for the leaking baby'
    if not re.search(r'\[needs\][^\n]* puddle removed id=\d+ reason=rain\b', window):
        return 'rain did not wash away the ground puddle'
    if not re.search(rf'\[leak\][^\n]*uuid={baby}[^\n]* self_reaction style=', window):
        return 'leaker did not produce an age/character self reaction'
    bystanders = re.findall(r'\[leak\][^\n]* bystander id=\d+ leaker=' + baby + r' role=(\w+) action=(\w+)', window)
    seen_pairs = set(bystanders)
    for role, action in (('MOTHER', 'CLEAN'), ('SIBLING', 'LAUGH'), ('SIBLING', 'SHRINK'), ('STRANGER', 'DISGUST')):
        if (role, action) not in seen_pairs:
            return f'missing expected bystander reaction {role}/{action}; got {sorted(seen_pairs)}'
    if not re.search(rf'\[leak\][^\n]*uuid={mother}[^\n]* parent_care child={baby} clean=true puddle_wiped=\d+', window):
        return 'mother did not follow up to care for baby and wipe the puddle'
    if re.search(rf'\[needs\][^\n]*uuid={baby}[^\n]* puddle stepped\b', window):
        return 'baby must not be disgusted by stepping in its own puddle'
    if re.search(rf'\[needs\][^\n]*uuid={_PEE_TXT["scoundrel_mom"]}[^\n]* puddle stepped\b', window):
        return 'scoundrel mother must not be disgusted by stepping in her own puddle'
    return None


add('pee_reactions', 'meadow', '漏尿水印、旁观者反应、雨水冲刷与粪油幼体撒尿挑衅', '嘘嘘生理反应与水滩',
    '左边围栏里是灵梦一家与路人爱丽丝：赤油受惊落差漏尿后，看亲油过来安抚擦洗、嚣张手足嘲笑、胆小手足退缩、陌生油嫌弃；'
    '右边是粪油母子：幼体面对走近的人类或对手可能故意朝对方撒尿挑衅。稍后转雨，地上水滩会迅速被雨水冲淡消失；也可以用湿布清理。',
    '约 1 分钟看完漏尿、反应与雨水冲刷', [
        *(box(x, 0, -4, x, 2, 4, 'minecraft:glass_pane[north=true,south=true]') for x in (-6, 2, 10)),
        *(box(-6, 0, z, 10, 2, z, 'minecraft:glass_pane[east=true,west=true]') for z in (-4, 4)),
        yk('reimu', -2.5, -1.0, 'pee_mother', uuid=_PEE_IDS['mother'], label='温厚母油', friendliness=85, attachment=85, self_control=65, boldness=50, yaw=0),
        yk('reimu', -2.5, 0.5, 'pee_baby', stage='baby', uuid=_PEE_IDS['baby'], label='尿急赤油', kin=kin_of(Mother=_PEE_IDS['mother']),
           urine=65, self_control=0, boldness=5, energy=15, lead=True, yaw=180),
        yk('reimu', -4.2, 0.5, 'pee_sib_bold', stage='child', share=.25, uuid=_PEE_IDS['sib_bold'], label='嚣张手足', kin=kin_of(Mother=_PEE_IDS['mother']),
           friendliness=15, boldness=85, self_control=20, attachment=20, yaw=-90),
        yk('reimu', -0.8, 0.5, 'pee_sib_timid', stage='child', share=.25, uuid=_PEE_IDS['sib_timid'], label='胆小手足', kin=kin_of(Mother=_PEE_IDS['mother']),
           friendliness=75, boldness=15, self_control=70, attachment=60, yaw=90),
        yk('alice', -2.5, 2.5, 'pee_stranger', uuid=_PEE_IDS['stranger'], label='陌生油', friendliness=50, boldness=50, self_control=50, yaw=180),
        yk('marisa', 5.5, -1.5, 'pee_scoundrel_mom', uuid=_PEE_IDS['scoundrel_mom'], label='粪油母油', friendliness=15, self_control=15, boldness=85, urine=72, yaw=0),
        yk('marisa', 5.5, 0.8, 'pee_scoundrel_kid', stage='child', share=.30, uuid=_PEE_IDS['scoundrel_kid'], label='粪油幼体', kin=kin_of(Mother=_PEE_IDS['scoundrel_mom']),
           urine=60, friendliness=10, self_control=10, boldness=85, attachment=20, yaw=0),
    ], late=[
        *(Retry(f'execute as {sel("pee_baby")} at @s run tp @s ~ ~2.5 ~', sel('pee_baby'), tries=1, first=t) for t in (15, 110, 210, 310)),
        Retry('execute positioned ~5.5 ~ ~2.2 run yukkuri scenario tool_operator enter', sel('pee_scoundrel_kid'), tries=1, first=120),
        Retry('weather rain', sel('pee_baby'), tries=1, first=520),
        Retry('yukkuri scenario tool_operator leave', sel('pee_scoundrel_kid'), tries=1, first=660),
    ], env=DAY, vantage=(1, 10, 180, 22), give=['mcyukkuri:wash_cloth'],
    reads=[('读水滩与个体状态', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..20]')],
    smoke=dict(ticks=720, verify=_verify_pee_reactions,
               expect=[r'\[leak\][^\n]*result=flow\b',
                       r'\[needs\][^\n]* puddle placed\b',
                       r'\[needs\][^\n]* puddle removed id=\d+ reason=rain\b'],
               forbid=[r'\[body\][^\n]* death settled']))


# ---- MD-54: a juvenile alone in a walled hollow, and two single grown ones some way off ----
_ALONE = {name: uid('alone', name) for name in ('young', 'a', 'b')}
_ALONE_TXT = {name: _uuid_text('alone', name) for name in _ALONE}


def _verify_alone(window):
    young, a, b = (_ALONE_TXT[k] for k in ('young', 'a', 'b'))
    if not re.search(rf'\[mind\][^\n]*uuid={young} [^\n]*alone \d+ ticks, lonely \+', window):
        return 'juvenile in hollow never entered lonely state'
    if not re.search(rf'\[mind\][^\n]*uuid={young} [^\n]*lonely call ', window):
        return 'lonely juvenile never called or whimpered'
    if not re.search(rf'\[family\][^\n]*uuid={young} [^\n]*lost cry cue=LOST_CRY', window):
        return 'lonely juvenile never emitted LOST_CRY'
    if re.search(rf'\[mind\][^\n]*uuid={young} [^\n]*company=', window):
        return 'hollow juvenile unexpectedly saw or heard company'
    grows = [int(m.group(1)) for m in re.finditer(rf'uuid={young} [^\n]*growth\.stage_left_ticks: \d+ -> (\d+)', window)]
    if len(grows) < 2 or grows[-1] >= grows[0]:
        return f'lonely juvenile did not keep growing: {grows[:3]}..{grows[-3:]}'
    pair_re = rf'(?:{a}|{b})'
    if not re.search(rf'\[family\][^\n]*uuid={pair_re} [^\n]*(?:courtship acceptance started|courtship contact started|partnership formed)', window):
        return 'single grown pair never reached courtship'
    return None


add('alone', 'meadow', '幼体落单不安呼唤；单身成体相遇主动亲近求偶', '落单幼体与单身成体求偶',
    '西边木墙围出的凹坑里有一只落单的子油灵梦，看不到也听不到别的油或人：过了两三个游戏时辰就会越来越不安，左右张望、呼唤呜咽，但只要吃得上饭就不会停止长大。'
    '隔得很远的东边围栏里有两只互不相识的单身成体（灵梦与魔理沙），各自有一座相邻的小窝棚：见面后会有强烈的结伴愿望，主动走近、待在附近、反复问候攒好感，然后走进现有的求偶流程。',
    '约 2–3 分钟', [
        # West: solid walled hollow (5x5 inside, open top for daylight), isolated far from adults and spawn.
        box(-27, -1, -3, -21, -1, 3, 'minecraft:dirt'),
        box(-27, 0, -3, -21, 3, 3, 'minecraft:oak_planks'),
        box(-26, 0, -2, -22, 3, 2, 'minecraft:air'),
        yk('reimu', -24, 0, 'alone_young', uuid=_ALONE['young'], stage='child', share=.35, label='落单子油',
           boldness=20, attachment=90, self_control=25, friendliness=70, nutrition=95, energy=95, yaw=0, lead=True),
        item('minecraft:apple', 2, -25, 0, name='alone_apple'),
        # East: low fenced meadow with two nearby roofed nests and two single compatible adult strangers.
        box(4, 0, -7, 20, 0, 6, 'minecraft:oak_fence'),
        box(5, 0, -6, 19, 0, 5, 'minecraft:air'),
        *shed(9, -3),
        *shed(15, -3),
        yk('reimu', 8, 0, 'alone_a', uuid=_ALONE['a'], label='单身灵梦',
           boldness=70, friendliness=85, attachment=85, self_control=40, nutrition=95, energy=95, social_wait=0, yaw=-90),
        yk('marisa', 16, 0, 'alone_b', uuid=_ALONE['b'], label='单身魔理沙',
           boldness=70, friendliness=85, attachment=85, self_control=40, nutrition=95, energy=95, social_wait=0, yaw=90),
        home('alone_a', 9, -3),
        home('alone_b', 15, -3),
    ], env=DAY, vantage=(12, 16), note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读落单子油', f'yukkuri status {sel("alone_young")} raw'),
           ('读单身灵梦', f'yukkuri status {sel("alone_a")} raw'),
           ('读单身魔理沙', f'yukkuri status {sel("alone_b")} raw')],
    smoke=dict(ticks=5400, verify=_verify_alone,
               expect=[rf'\[mind\][^\n]*uuid={_ALONE_TXT["young"]} [^\n]*lonely \+',
                       rf'\[mind\][^\n]*uuid={_ALONE_TXT["young"]} [^\n]*lonely call '],
               forbid=[r'\[body\][^\n]* death settled',
                       rf'\[mind\][^\n]*uuid={_ALONE_TXT["a"]} [^\n]*lonely \+',
                       rf'\[mind\][^\n]*uuid={_ALONE_TXT["b"]} [^\n]*lonely \+']))
