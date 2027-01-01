# ====================================================================================================== vagrants and foraging
add('dig', 'forage', '野生：魔理沙在土丘挖洞安家', '野生：魔理沙在土丘挖洞安家', '没有家的野生成体走到土丘边，先挖通地面，再向上挖内部第二层。入口一格高、内部两格高，每块约 6 秒。',
    '约 10 秒后开挖，约一分半挖通（可倍速）', [
        yk('marisa', 0, 0, 'vagrant', yaw=180, lead=True, **pair_ready()),
        'gamerule mobGriefing true'], env=DAY, spot='dig', vantage=(0, 6, 180),
    reads=[('读挖穴阶段', f'yukkuri status {sel("vagrant")} raw')],
    # Give the digger the day to finish, then let the normal nighttime sleep drive test the bed it claimed.
    smoke=dict(ticks=3000, commands=[(2100, 'time set midnight')],
               forbid=[r'\[settlement\][^\n]* surface nest (begin|built)',
                       r'\[habitat\][^\n]* dig end doorway=[^\n]*outcome=claim_refused'],
               expect=[r'\[habitat\][^\n]* dig begin mouth=',
                       r'\[habitat\][^\n]* dig end doorway=[^\n]*(outcome=claimed|claimed=true)',
                       r'\[habitat\] marisa #\d+ uuid=(\S+)[^\n]* home chosen [^\n]*bed=(BlockPos\{[^}]+\})'
                       r'[\s\S]*?\[sleep\] marisa #\d+ uuid=\1 [^\n]*begin source=life occupancy=INSIDE_SUPPORTED bed=\2 ']))

_fm, _ff, _fc = uid('forage', 'mother'), uid('forage', 'father'), uid('forage', 'child')


def _saw_leave(kin, dx, dz):
    """NBT of one that saw {kin} leave for the meadow: the absence it counts, and the last point it saw it at ({dx}, {dz} from the spot)."""
    x, z = BY_ID['forage'].spots['forage']
    return (f'KinAbsence:[{{Kin:{uuid_nbt(kin)},Away:0,Phase:0}}]',
            f'KnownYoung:[{{Child:{uuid_nbt(kin)},Relation:"PARENT_OR_MATE",Maternal:0b,'
            f'NewbornCare:-1L,Dimension:"minecraft:overworld",'
            f'X:{x + dx}d,Y:{FEET}.0d,Z:{z + dz}d,Tick:0L,'
            'Mode:"CLEAR",Side:0.0d,Size:0.0f,Shore:0b,Home:0b,Attended:0b,'
            'Riding:0b,Carry:0b,Vacant:0b,Cry:-1L}]')


_father_left, _father_known = _saw_leave(_ff, 2.5, 4.5)
add('forage', 'forage', '野生：一方外出觅食，一方照看孩子', '野生：一方外出觅食，一方照看孩子',
    '土丘洞储粮空了。开场时父油魔理沙已到草场边采草，母油灵梦在洞口两侧巡视，间或回洞看赤油。看魔理沙先采浆果、花和蘑菇、不够才啃草，衔回粮堆，家里迎接归来，再用存粮喂赤油。',
    '数分钟（可倍速）', [
        box(9, 0, 6, 16, 0, 13, 'minecraft:short_grass', 'keep'),
        block(11, 0, 9, 'minecraft:sweet_berry_bush[age=3]'), block(13, 0, 8, 'minecraft:sweet_berry_bush[age=3]'),
        block(10, 0, 11, 'minecraft:dandelion'), block(12, 0, 12, 'minecraft:brown_mushroom'),
        yk('marisa', 8, 5, 'father', uuid=_ff, yaw=-90, lead=True, kin=f'Partner:{uuid_nbt(_fm)}', nutrition=80, energy=100,
           boldness=60, friendliness=100, attachment=95),
        yk('reimu', 0, -2, 'mother', uuid=_fm, yaw=0, kin=f'Partner:{uuid_nbt(_ff)},{_father_left}', extra=_father_known, nutrition=100, energy=100,
           boldness=20, friendliness=100, attachment=35, affection=0),
        yk('reimu', 1, -3, 'child', stage='baby', uuid=_fc, yaw=0, nutrition=68, self_control=96,
           childhood=CHILDHOOD_CRAWLING_READY,
           kin=f'Mother:{uuid_nbt(_fm)},Father:{uuid_nbt(_ff)},{_father_left}', extra=_father_known),
        ],
    # Housed from the start: a mother without a home sets off for the child's food herself, and nobody stays behind.
    # The father is already out: which parent goes is their own choice, and this scene is about the one who stays.
    at_spawn=[*(f'yukkuri scenario home {sel(n)} ~ ~ ~-1' for n in ('mother', 'father', 'child')),
              f'yukkuri scenario forage_out {sel("father")}'],
    env=DAY, spot='forage', vantage=(0, 9, -150, 12),
    # The baby at home welcoming a parent back from the meadow (inside the mound, so the camera follows it).
    capture=dict(shots=(1, 40, 600), sequences=((900, 2700, 6),), observe=False,
                 views={'child': dict(follow=f'@e[tag={tag("child")},limit=1]', offset=(.5, 1.2, 1.2))}),
    reads=[('读外出魔理沙', f'yukkuri status {sel("father")} raw'), ('读留守灵梦', f'yukkuri status {sel("mother")} raw'),
           ('读赤油进食', f'yukkuri status {sel("child")} raw')])


_absent, _stayer, _older, _baby = (uid('family_absence', n) for n in ('absent', 'stayer', 'older', 'baby'))
# The family remembers the last point before Reimu turned behind the bank.
_departure_memory, _departure_known = _saw_leave(_absent, 2.5, 4.5)
_absence_kin = f'Mother:{uuid_nbt(_absent)},Father:{uuid_nbt(_stayer)},{_departure_memory}'
add('family_absence', 'forage', '出门采草的亲油迟迟不归', '出门采草的亲油迟迟不归',
    '开场时灵梦已在土坡后的草场采草，家人记得她离开的方向。她在家人看不到的地方死亡。'
    '看子油在洞口内向外守望，赤油留在窝里等。魔理沙先巡视，亲油迟归后朝记得的方向扇形寻找并呼唤，发现遗体后哀悼，再去采草、照料饥饿的赤油。',
    '约 3–6 分钟（可倍速）', [
        # The bank hides the meadow from the den; its south face leaves the search fan's west stand (about -2.4, 7.4) clear.
        box(-3, 0, 5, 2, 2, 5, 'minecraft:dirt'),
        box(-8, 0, 15, 8, 0, 23, 'minecraft:short_grass', 'keep'),
        yk('reimu', 1, 11, 'absent', uuid=_absent, yaw=0, kin=f'Partner:{uuid_nbt(_stayer)}', nutrition=82, energy=100,
           boldness=100),
        yk('marisa', -1, -2, 'stayer', uuid=_stayer, yaw=0, kin=f'Partner:{uuid_nbt(_absent)},{_departure_memory}',
           extra=_departure_known, nutrition=100, energy=90, boldness=38, friendliness=100, attachment=0, affection=0, self_control=50),
        yk('reimu', 1, -2, 'older', stage='child', uuid=_older, kin=_absence_kin, extra=_departure_known,
           nutrition=76, boldness=20, self_control=35, childhood=CHILDHOOD_HOPPING, lead=True),
        yk('marisa', 1, -3, 'baby', stage='baby', uuid=_baby, kin=_absence_kin, extra=_departure_known,
           nutrition=15, childhood=CHILDHOOD_CRAWLING_READY),
        ],
    # They live here before their first plan: a homeless parent would set out to search the meadow for the hungry baby's food.
    # The absent one is out from the start too, or she would soon begin a trip of her own.
    at_spawn=[*(home(n, 0, -1) for n in ('absent', 'stayer', 'older', 'baby')), f'yukkuri scenario forage_out {sel("absent")}'],
    late=[Retry(f'kill @e[tag={tag("absent")},limit=1]', sel('absent'), tries=1, first=60)],
    # West of the bank's end, on its north row: the mouth, the patrol, the first search stand and the meadow behind the bank.
    env=DAY, spot='forage', vantage=(-10, 4, -80, 10),
    reads=[(label, f'yukkuri status {sel(n)} raw') for n, label in
           [('stayer', '读留守亲油'), ('older', '读子油寻亲'), ('baby', '读赤油等候')]])

_taste_actors = (
    ('easy', 'reimu', -12, 56, 12, 'SAVOUR'),
    ('plain', 'marisa', -8, 56, 45, 'PLAIN'),
    ('grudge', 'alice', -4, 56, 64, 'GRUMBLE'),
    ('reluctant', 'chen', 0, 22, 95, 'RELUCTANT'),
    ('picky', 'reimu', 4, 56, 95, 'REFUSE'),
)
add('graze', 'forage', '舌肥：同一份粗粮，五种反应', '舌肥：同一份粗粮，五种反应',
    '五只成体脚前各有一份预算粮。从右到左看开心蹦跳、平静吃完、嫌弃着慢嚼、饿得含泪吃下、抿嘴转开把粮留在地上。最左边两只舌肥都是 95，开场营养分别为 22 和 56。'
    '生存模式下也可进围栏亲手喂最左边那只，看它把粮含住再吐回地上。',
    '约 15–60 秒', [
        box(-13, 0, -1, 5, 0, 1, 'minecraft:air'),
        *(box(x, 0, -2, x, 0, 2, 'minecraft:oak_fence') for x in range(-14, 7, 4)),
        *(box(-14, 0, z, 6, 0, z, 'minecraft:oak_fence') for z in (-2, 2)),
        *(block(x, 0, -2, 'minecraft:oak_fence_gate[facing=south]') for _, _, x, *_ in _taste_actors),
        *(command for name, species, x, nutrition, taste, _ in _taste_actors for command in (
            yk(species, x, 0, f'taste_{name}', uuid=uid('graze', f'taste_{name}'), nutrition=nutrition, yaw=180,
               boldness=80 if name == 'picky' else 50, friendliness=30 if name == 'picky' else 50,
               self_control=25 if name == 'picky' else 40, intelligence=(45, 65),
               picky=taste, lead=name == 'grudge', label=f'舌肥 {taste}'),
            item('mcyukkuri:oil_grain_budget', 1, x, -.4, name=f'taste_grain_{name}')))],
    env=DAY, spot='graze', vantage=(-4, 12),
    give=['mcyukkuri:oil_grain_budget 4', 'mcyukkuri:oil_grain_premium 2'], note='待验证：尚未试玩。',
    reads=[(f'读舌肥 {taste}／起始营养 {nutrition}', f'yukkuri status {sel(f"taste_{name}")} raw')
           for name, _, _, nutrition, taste, _ in _taste_actors])

_glass_food_eater = uid('food_behind_glass', 'glass_food_eater')
add('food_behind_glass', 'forage', '隔着玻璃看见苹果', '隔着玻璃看见苹果',
    '灵梦隔着玻璃板看见苹果。看它走到玻璃前挤脸一次，退开继续找食，苹果留在窗内。',
    '约 10 秒', [box(-2, -1, -2, 2, 2, 2, 'minecraft:stone_bricks', 'hollow'),
        block(0, 0, 2, 'minecraft:glass_pane'), block(0, 1, 2, 'minecraft:glass_pane'),
        yk('reimu', 0, 5, 'glass_food_eater', uuid=_glass_food_eater, nutrition=60, yaw=180, lead=True),
        item('minecraft:apple', 1, 0, 1, name='glass_apple'),
        f'data modify entity {sel("glass_apple")} PickupDelay set value 32767s'],
    env=DAY, spot='forage', vantage=(4, 7, 155),
    reads=[('读窗外灵梦', f'yukkuri status {sel("glass_food_eater")} raw')])

# The same window at sill height: the pane's base is one block above the ground, over a stray's low eye, so it can be seen
# through only from a few blocks out and cannot be reached with the face. The visitor starts inside beside the pane with the apple; the
# door in the back wall leads out.
_sill_beggar = uid('food_sill_window', 'sill_beggar')
add('food_sill_window', 'forage', '窗台高的窗：远远望着窗里的苹果', '窗台高的窗：远远望着窗里的苹果',
    '你在石屋里，窗玻璃有窗台高。把苹果拿在手里、面朝窗户站着：窗外饿着的流浪灵梦走到离窗三四格的地方，面朝窗口流口水望着，'
    '够不着窗台所以不挤脸；一会儿后离开。屋后有门可以出去。',
    '约 15 秒', [box(-2, -1, -2, 2, 2, 2, 'minecraft:stone_bricks', 'hollow'),
        block(0, 1, 2, 'minecraft:glass_pane'),
        *(block(0, y, -2, f'minecraft:oak_door[facing=north,half={half}]') for y, half in ((0, 'lower'), (1, 'upper'))),
        yk('reimu', 0, 7, 'sill_beggar', uuid=_sill_beggar, nutrition=45, yaw=180, boldness=60, lead=True,
           extra='YukkuriPet:{TownRoots:1b}')],
    give=['minecraft:apple'], env=DAY, spot='forage', vantage=(0, 1, 0, 10, 0), note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读窗外灵梦', f'yukkuri status {sel("sill_beggar")} raw')])

# One-cell glass niches, three deep, with their glass back toward the visitor and open to the south (a yukkuri cannot see through
# glass). Each hungry body has one apple at the back of its niche and one out in the open south of it: it walks in and eats facing
# the visitor (wings, braid, side locks pressed in between the side panes), then turns round and walks out to the second apple,
# where they come free. Chen starts backed against the west pane facing east over its first apple, so the visitor sees it in profile and its tails
# curl up against the glass through the meal and uncurl as it leaves. A Remilia in the open does the same walk with nothing to
# yield to. A predator menaces ordinary bodies it sees or is within 6 blocks of (ThreatReaction): a stone wall running south from
# the middle of the row screens the ordinary niches (east) from the predator niches (west), 7 blocks apart.
_TUCK_ROW = (('marisa', 7, 'tuck_marisa', '魔理沙：辫子'), ('reimu', 5, 'tuck_reimu', '灵梦：鬓发'),
             ('chen', 3, 'tuck_chen', '橙：尾巴'), ('remilia', -4, 'tuck_remilia', '蕾米莉亚：翅膀'),
             ('flandre', -6, 'tuck_flandre', '芙兰：翅膀'), ('remilia', -10, 'tuck_open', '对照：空地蕾米莉亚'))


def _tuck_food(kind):
    return 'minecraft:beef' if kind in ('remilia', 'flandre') else 'minecraft:apple'


def _tuck_body(kind, x, name, label):
    # At nutrition 50, every body is above BadgeArcPolicy.beggingHunger (< 50) so neighbours do not beg across the glass panes,
    # yet still wants both portions (LifeMeal.FULL = 75, first apple/beef reaches 70/65). Predators follow Diet.CARNIVORE (beef)
    # and at boldness 0 want to hunt only below 45; at energy 45 (patrol needs above 45) they stay on the ground and keep arrival
    # energy above PredatorNeeds.TIRED (35) after eating so return-to-roof does not hijack the walk to the second beef.
    predator = kind in ('remilia', 'flandre')
    backed = name == 'tuck_chen'
    return yk(kind, x, 2 if backed else 5, name, uuid=uid('wall_tuck', name), label=label, yaw=270 if backed else 180,
              lead=name == 'tuck_marisa', nutrition=50, boldness=0 if predator else 55,
              energy=45 if predator else 95, social_wait=6000)


add('wall_tuck', 'forage', '贴墙收拢：辫子、翅膀、尾巴', '贴墙收拢：辫子、翅膀、尾巴',
    '饿油走进一格宽的玻璃墙槽，面朝你吃槽底的食物（草食种吃苹果，捕食种吃生牛肉）：看魔理沙的辫子与帽檐、灵梦的鬓发向内收，蕾米莉亚和芙兰的翅膀向下收拢；'
    '橙一开始就侧身背贴西侧玻璃朝东吃苹果，从正面隔着玻璃看它的侧面，两条尾巴离开头发向上弯成问号钩，尾尖越过头顶后部。吃完转身走出槽口去吃外面的第二份食物时各自复原。最右边空地上的蕾米莉亚走同样的路，翅膀一直张开，作对照。',
    '约 10–20 秒', [
        box(-12, 0, 0, 9, 1, 13, 'minecraft:air', 'replace minecraft:short_grass'),
        box(-7, 0, 0, 8, 1, 0, 'minecraft:glass'),
        box(0, 0, 0, 0, 1, 28, 'minecraft:stone_bricks'),
        *[box(x, 0, 1, x, 1, 3, 'minecraft:glass') for x in (2, 4, 6, 8, -3, -5, -7)],
        # Keep the predator lanes apart past the niches so a brief roam toward the neighbouring burrow's roof does not steer one onto a neighbour's beef.
        *[box(x, 0, 4, x, 1, 8, 'minecraft:glass') for x in (-5, -7)],
        *[_tuck_body(*entry) for entry in _TUCK_ROW],
        # Chen eats from where it stands: its apple lies just ahead (east), so it keeps its back against the west pane.
        *[item(_tuck_food(kind), 1, x + .3 if name == 'tuck_chen' else x, 2 if name == 'tuck_chen' else 1, f'{name}_inner') for kind, x, name, _ in _TUCK_ROW],
        # Outer food sits at z=8 (7 blocks from z=1), inside LifeMeal's 8-block loose-food scan so every body walks straight out to its own portion.
        *[item(_tuck_food(kind), 1, x, 8, f'{name}_outer') for kind, x, name, _ in _TUCK_ROW]],
    env=DAY, spot='wall_tuck', vantage=(-1, -7, 0, 12), note='待验证：新场景，尚未在游戏里实测。',
    capture=dict(shots=(1, 500), sequences=((2, 360, 4),), observe=False,
                 views={'': {}, 'locks': dict(position=(5.5, 1.9, -1.2), look_at=(5.5, .3, 2)),
                        # Chen in profile through the front glass at about 4.5 blocks, and from behind over the screen wall.
                        'tail': dict(position=(3.5, .8, -2), look_at=(3.4, .4, 2.5)),
                        'tail_back': dict(position=(.5, 2.6, 2.5), look_at=(3.5, .5, 2.5)),
                        'wings': dict(position=(-5.5, 1.9, -1.2), look_at=(-5.5, .3, 2))}),
    smoke=dict(ticks=750, forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[meal\][^\n]*uuid={_uuid_text("wall_tuck", name)}[^\n]* swallowed item={_tuck_food(kind)}\b'
                       for kind, _, name, _ in _TUCK_ROW]),
    reads=[('读魔理沙', f'yukkuri status {sel("tuck_marisa")} raw'), ('读橙', f'yukkuri status {sel("tuck_chen")} raw'),
           ('读蕾米莉亚', f'yukkuri status {sel("tuck_remilia")} raw')])


def _wall_tuck_verify(log):
    # The exhibit is both portions of every body (a body may share its second one with a neighbour: it counts once picked up): the inner one at the wall, the outer one in the open. Fed bodies that later roam
    # round the end of the screen meet the predators and back off for real; that may come after, never before.
    threat = re.search(r'\[threat\][^\n]* response started ', log)
    calm = log[:threat.start()] if threat else log
    for kind, _, name, _ in _TUCK_ROW:
        food = _tuck_food(kind)
        meals = re.findall(rf'\[meal\][^\n]*uuid={_uuid_text("wall_tuck", name)}[^\n]* received item={food}\b', calm)
        if len(meals) < 2:
            return f'{name} ate {len(meals)} of its two {food} portions before the first threat response'


next(s for s in S if s.id == 'wall_tuck').smoke['verify'] = _wall_tuck_verify


def carton_shell(x, z):
    return [block(x + dx, dy, z, f'mcyukkuri:cardboard_shelter[facing=south,part={dx + 12 + 25*dy}]')
            for dy in range(2) for dx in range(-1, 2)]


def street_stray(scene, kind, x, z, name, **kwargs):
    former = uuid_nbt(uid(scene, 'former_owner'))
    return yk(kind, x, z, name, uuid=uid(scene, name), extra=f'YukkuriPet:{{FormerOwner:{former}}}', **kwargs)


def garbage_bin(x, z, items, tipped):
    """A street bin with real contents; a tipped one lies with its mouth toward +z (south)."""
    stock = ','.join(f'{{Slot:{i}b,id:"{item}",count:{n}}}' for i, (item, n) in enumerate(items))
    return [block(x, 0, z, f'mcyukkuri:garbage_bin[facing=south,tipped={str(tipped).lower()}]'),
            f'data merge block ~{x} ~ ~{z} {{Items:[{stock}]}}']


_stray_mother = uid('stray_boxes', 'mother')
_stray_mother_log = _uuid_text('stray_boxes', 'mother')
_stray_child_log = _uuid_text('stray_boxes', 'child')
_stray_mother_family = ('Version:2,Initialized:1b,Stage:"ADULT",Age:672000L,Nourishment:672000L,'
                       'Maturity:336000L,Lifespan:1056000L,AdultScale:0.84f,Scale:0.84f')


def _stray_box_arrival(events, ready):
    first_resident = mouth = direct_entry = None
    beckon = None
    for row in events:
        actor, tick, msg = row['u'], row['t'], row['msg']
        if actor == _stray_mother_log:
            if msg.startswith('found approach '):
                # A new walk starts a new decision; an earlier mouth arrival or call is over.
                mouth = direct_entry = None
                beckon = None
            sniff = re.fullmatch(r'found sniff shelter=(.+)', msg)
            if sniff:
                mouth = sniff[1]
                direct_entry = beckon = None
            elif mouth and msg == f'found no beckon shelter={mouth}':
                direct_entry = row['seq']
            elif msg.startswith(f'found beckon child={_stray_child_log} '):
                direct_entry = None
                beckon = 'called'
            # A child already in the opening answers by taking its place, without walking to her first.
            elif (msg.startswith(f'found beckon answered child={_stray_child_log} ') and tick >= ready
                  and (beckon == 'heard' or first_resident and first_resident[:2] == (_stray_child_log, mouth))):
                beckon = 'answered'
            elif msg.startswith('found beckon unanswered '):
                beckon = None
        elif (actor == _stray_child_log and beckon == 'called'
              and msg.startswith(f'child heard parent call parent={_stray_mother_log} ') and msg.endswith('beckon=true')):
            beckon = 'heard'

        if first_resident and actor == first_resident[0] and msg.startswith(('found leaving ', 'found exited ', 'found ejected ')):
            first_resident = None
        settled = re.fullmatch(r'found settled shelter=(.+) kind=CARDBOARD occupants=(\d+)', msg)
        if not settled:
            continue
        box, occupants = settled.groups()
        if occupants == '1':
            first_resident = (actor, box, row['seq']) if tick >= ready else None
        elif occupants == '2' and first_resident and mouth:
            resident, first_box, arrived = first_resident
            child_first = resident == _stray_child_log and direct_entry is not None and arrived < direct_entry
            if resident != actor and first_box == box == mouth and (beckon == 'answered' or child_first):
                return
    return 'Both must settle in the same carton after an answered beckon or a no-beckon decision with the child already settled'


def _stray_child_flight(window, trace):
    hit = re.search(rf'\[threat\][^\n]* uuid={_stray_child_log} t=(\d+)[^\n]* struck stance=(\w+) [^\n]* duration=(\d+) dialogue=(\S+)', window)
    if not hit or hit[2] not in ('FLEE', 'FREEZE'):
        return 'The baby must flee or briefly freeze on the first hit'
    tick, stance, duration, key = int(hit[1]), hit[2], int(hit[3]), hit[4]
    lines = re.findall(rf'\[speech\][^\n]* uuid={_stray_child_log} t={tick} [^\n]* line event=(\S+) (?:line=\S+ )?key=(\S+)', window)
    if lines != [('wounded' if stance == 'FLEE' else 'hurt_freeze', key)]:
        return f'The struck baby must give one cry matching {stance}: {lines}'
    mother = _stray_mother_log
    pairs = {}
    events = []
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['u'] not in (mother, _stray_child_log) or row['t'] < tick:
            continue
        if row['k'] == 'ev' and row['cat'] in ('habitat', 'family'):
            events.append(row)
        elif row['k'] == 'st' and row['t'] <= tick + 101:
            pairs.setdefault(row['t'], {})[row['u']] = row['st']
    if stance == 'FREEZE':
        child = [(t, bodies[_stray_child_log]) for t, bodies in pairs.items() if _stray_child_log in bodies]
        held = [t for t, s in child if s['behavior'] == 'struck' and s['animation'] in ('brace', 'tremble')]
        if not 0 < duration <= 100 or not held or held[-1] - held[0] + 1 > 100 or held[-1] > tick + 100:
            return 'The baby must show a freeze lasting at most 100 ticks'
        recovered = next((t for t, s in child if t > held[-1] and s['behavior'] != 'struck'), None)
        if recovered is None:
            return 'The baby did not recover from the freeze within 100 ticks'
        return _stray_box_arrival(events, recovered)
    flight = [(t, bodies[_stray_child_log]['p'], bodies[mother]['p']) for t, bodies in pairs.items()
              if t < tick + 96 and len(bodies) == 2 and bodies[_stray_child_log]['behavior'] == 'flee']
    if not flight:
        return 'The baby never entered flight'
    begun, start, parent = flight[0]
    def gap(child):
        return math.hypot(child[0] - parent[0], child[2] - parent[2])
    # The operator strikes from three blocks south. A mother that bolts without the baby, or that goes for the person (family/KinStand), is no
    # longer where it could run to: then it runs off from the blow.
    def from_blow(child):
        return math.hypot(child[0] - start[0], child[2] - start[2] - 3)
    left = any(row['u'] == mother and row['msg'].startswith('carry flight leaves') for row in events) \
        or re.search(rf'\[kin\][^\n]* uuid={mother} [^\n]* stands kin=\d+ victim={_stray_child_log} choice=(?!FLEE)', window) is not None
    if not any(gap(child) <= gap(start) - .4 or left and from_blow(child) >= from_blow(start) + .4 for _, child, _ in flight):
        return 'The fleeing baby moved neither toward its mother nor, with her gone or busy with the person, away from the blow'
    # A mother reaching for her young in the flight has it stand still for the lift (bracingForPickup); its steering is judged from the
    # moment her reach ends (a lift, or she leaves it), otherwise from where the flight begins: the blow itself lifts and staggers it first.
    freed = max((row['t'] for row in events if row['u'] == mother and row['msg'].startswith('carry flight')
                 and row['msg'].split(' ')[2] in ('pickup', 'leaves', 'bound')), default=begun)
    if not any(t <= max(begun, freed) + 50 and math.hypot(child[0] - start[0], child[2] - start[2]) >= .4 for t, child, _ in flight):
        return 'The flight did not steer the baby after it landed from the blow'
    return _stray_box_arrival(events, tick)


add('stray_boxes', 'forage', '流浪：母子找纸箱', '流浪：母子找纸箱',
    '夜里，孩子还在箱外时，流浪母油会在箱口转身招呼它；孩子先在箱内歇下时，母油会直接进去。看母子并排歇脚时，两顶头饰是否与箱壁和彼此留有空隙。',
    '约半分钟至一分钟', [
        *carton_shell(-5, -1),
        street_stray('stray_boxes', 'reimu', -5, 0, 'mother', energy=28, rest_wait=0, lead=True, fam=_stray_mother_family),
        street_stray('stray_boxes', 'reimu', -5, 2.5, 'child', stage='baby', energy=48, rest_wait=0,
                     kin=f'Mother:{uuid_nbt(_stray_mother)}', childhood=CHILDHOOD_HOPPING),
    ], env={'time': 'night'}, spot='street', vantage=(-5, 5, 180, 15),
    capture=dict(shots=(1, 40, 1000), sequences=((60, 460, 10),), observe=False,
                 views={'carton': dict(position=(-3.2, 1, 2.1), look_at=(-4.5, .55, -.4))}),
    # Leave time for the child's post-flight fear and the original two-occupant settlement check.
    smoke=dict(ticks=1600, forbid=[r'\[habitat\][^\n]* home chosen '], verify_trace=True, verify=_stray_child_flight,
               commands=[
                   (44, set_status('child', 'personality.boldness', 55)),
                   (45, f'execute at {sel("child")} positioned ~ ~ ~3 run yukkuri scenario tool_operator enter'),
                   (46, f'damage {sel("child")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                   (150, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[habitat\][^\n]* found settled .*kind=CARDBOARD occupants=2\b']))

add('stray_rain', 'forage', '流浪：纸箱湿透，先离开再塌', '流浪：纸箱湿透，先离开再塌',
    '看纸箱里的流浪油歇脚。纸箱受潮后，它沿开口离开，去别处避雨。空纸箱泡透塌下，留下纸片。左侧另一只魔理沙会沿墙去捡苹果。',
    '约一分钟', [
        *carton_shell(-4, -1),
        # Start near the open edge with clearance behind the brim and to the wall.
        street_stray('stray_rain', 'marisa', -4.18, -.6875, 'rain_stray', energy=25, rest_wait=0, lead=True),
        box(-14, 0, -3, -14, 1, 3, 'minecraft:cobblestone'),
        street_stray('stray_rain', 'marisa', -13, -2, 'wall_stray', yaw=0, nutrition=24),
        item('minecraft:apple', 1, -13, 2, 'wall_apple'),
    ], env={'time': 'noon', 'weather': 'rain'}, spot='street', vantage=(-2, 6, 164, 12),
    capture=dict(shots=(1, 590, 700, 850, 1050, 1300), sequences=(), observe=False,
                 views={'carton': dict(position=(-2.35, 1.1, 2.1), look_at=(-3.5, .55, -.4)),
                        'wall': dict(follow=sel('wall_stray'), offset=(2.3, .9, -.65))}),
    smoke=dict(ticks=1300, forbid=[r'\[habitat\][^\n]* found ejected .*reason=rain_collapse'],
               commands=[(1, block(-5, 0, -2, 'mcyukkuri:cardboard_shelter[facing=south,part=6]')),
                         (1, block(-3, 1, 0, 'mcyukkuri:cardboard_shelter[facing=south,part=43]')),
                         # A live carton always saves LiningMaterials, so a merge must use that key; FoundBedding is only read from old chunks.
                         (1, 'data merge block ~-4 ~ ~-1 {Condition:0,Lining:1,LiningMaterials:[{id:"minecraft:wheat",count:1}]}'),
                         (140, 'execute if block ~-5 ~ ~-2 minecraft:air if block ~-3 ~1 ~ minecraft:air '
                               'if data block ~-4 ~ ~-1 {Condition:100,Lining:1} run say CARTON_LEGACY_RETAINED'),
                         (1120, 'execute positioned ~-3.5 ~ ~-0.5 '
                                'if entity @e[type=minecraft:item,distance=..4,nbt={Item:{id:"minecraft:paper",count:1}}] '
                                'if entity @e[type=minecraft:item,distance=..4,nbt={Item:{id:"minecraft:wheat",count:1}}] run say CARTON_REAL_DROPS')],
               expect=[r'\[habitat\][^\n]* found settled .*kind=CARDBOARD',
                                  r'\[Not Secure\].*CARTON_LEGACY_RETAINED|\[.*\] CARTON_LEGACY_RETAINED',
                                  r'\[Not Secure\].*CARTON_REAL_DROPS|\[.*\] CARTON_REAL_DROPS',
                                  r'\[habitat\][^\n]* found rain stage=0 -> 1',
                                  r'\[habitat\][^\n]* found leaving .*reason=soaked_or_unsafe',
                                  r'\[habitat\][^\n]* found exited ',
                                  r'\[habitat\][^\n]* found rain stage=1 -> 2',
                                  r'\[habitat\][^\n]* drop item=minecraft:paper count=1 source=shelter .*reason=rain_collapse',
                                  r'\[habitat\][^\n]* found removed .*reason=rain_collapse']))

_rubbish_stock = [('minecraft:apple', 1), ('minecraft:paper', 5), ('minecraft:stick', 5)]
add('stray_rubbish', 'forage', '流浪：翻垃圾桶，胆大的撞倒、胆小的放弃', '流浪：翻垃圾桶，撞倒或放弃',
    '右边两只立着的桶里只有一个苹果或一张废纸，桶轻，胆大的灵梦撞一两下就倒，再钻进桶口吃、衔纸走开放下。左边两只立着、装得满满的桶前，胆大的魔理沙撞倒桶再绕到桶口吃，胆小的撞几下推不动就放弃。'
    '中间倒着的桶里只有一件垃圾头饰，没有头饰的低自尊灵梦会直接戴上。立着的桶可右键打开，倒着的右键扶起。五处隔得远，走近了看。',
    '约半分钟', [
        *garbage_bin(-12, -1, [('minecraft:apple', 1)], False),
        *garbage_bin(-26, -1, [('minecraft:paper', 1)], False),
        *garbage_bin(0, -1, [('mcyukkuri:junk_headwear', 1)], True),
        *garbage_bin(12, -1, _rubbish_stock, False),
        *garbage_bin(26, -1, _rubbish_stock, False),
        street_stray('stray_rubbish', 'reimu', -12, 3, 'open_stray', nutrition=24, boldness=80, lead=True),
        street_stray('stray_rubbish', 'reimu', -26, 3, 'paper_stray', nutrition=24, boldness=80),
        street_stray('stray_rubbish', 'reimu', 0, 3, 'junk_stray', nutrition=24, accessory=False, boldness=0, friendliness=100,
                     label='失饰的低自尊者'),
        set_status('junk_stray', 'marks.dirt', 3),
        street_stray('stray_rubbish', 'marisa', 12, 3, 'timid_stray', nutrition=24, boldness=25, label='胆小的'),
        street_stray('stray_rubbish', 'marisa', 26, 3, 'bold_stray', nutrition=24, boldness=90, label='胆大的'),
    ], env=DAY, spot='street', vantage=(0, 12),
    capture=dict(shots=(35,), sequences=((40, 255, 2), (260, 420, 5)),
                 views={'': dict(position=(23.6, 1.0, -1.5), look_at=(26.4, .5, -.9),
                                  criteria='从侧面看冲到桶面、桶晃和倒下，再看辫梢取苹果并送到嘴边。')}),
    smoke=dict(ticks=700, forbid=[r'\[forage\][^\n]* garbage ram .*count=4'],
               expect=[r'\[forage\][^\n]* garbage pickup item=[^\n]* food=true',
                                  r'\[meal\][^\n]* swallowed item=',
                                  r'\[forage\][^\n]* garbage pickup item=minecraft:paper [^\n]*food=false',
                                  r'\[habitat\][^\n]* drop item=minecraft:paper count=1 holder=mouth',
                                  r'\[forage\][^\n]* garbage pickup item=mcyukkuri:junk_headwear [^\n]*holder=head',
                                  r'\[headwear\][^\n]* junk equipped variant=\S+ source=ground',
                                  r'\[forage\][^\n]* garbage ram [^\n]*tipped=false rock=(strong|weak) strokeTravel=0\.0*[1-9]',
                                  r'\[forage\][^\n]* garbage ram [^\n]*tipped=true',
                                  r'\[forage\][^\n]* garbage gave_up .*reason=too_heavy rams=3']))

_junk_scene = 'stray_junk_headwear'
add(_junk_scene, 'forage', '流浪：用垃圾顶替失去的头饰', '流浪：垃圾头饰',
    '右前方两只还没戴：外侧低自尊的捡起假帽就戴上，旁边中等自尊的先叼着低头犹豫，再戴上。正前方戴瓶盖的被邻居嘲笑时含泪忍着，左边骄横的会把头上的纸盒摇掉。'
    '左后方是骄横的失饰者：拿手里的假帽右键它，它会鼓腹回绝并回嘴。也可用互动轮盘取下，或换回真饰。',
    '手动试戴与取回', [
        item('mcyukkuri:junk_headwear', 1, -15, 5, name='junk_supply'),
        # The lowly one has its own fenced nook with the piece in it, so its treasure scan finds the piece before it wanders off.
        box(-16, 0, 4, -13, 1, 4, 'minecraft:oak_fence'),
        box(-16, 0, 7, -13, 1, 7, 'minecraft:oak_fence'),
        box(-16, 0, 4, -16, 1, 7, 'minecraft:oak_fence'),
        box(-13, 0, 4, -13, 1, 7, 'minecraft:oak_fence'),
        street_stray(_junk_scene, 'reimu', -14, 6, 'quiet_stray', accessory=False, boldness=0,
                     friendliness=100, label='低自尊失饰者', lead=True),
        set_status('quiet_stray', 'marks.dirt', 3),
        box(-11, 0, 4, -8, 1, 4, 'minecraft:oak_fence'),
        box(-11, 0, 7, -8, 1, 7, 'minecraft:oak_fence'),
        box(-11, 0, 4, -11, 1, 7, 'minecraft:oak_fence'),
        box(-8, 0, 4, -8, 1, 7, 'minecraft:oak_fence'),
        item('mcyukkuri:junk_headwear', 1, -10, 5, name='hesitant_supply'),
        street_stray(_junk_scene, 'reimu', -9, 6, 'hesitant_stray', accessory=False, boldness=45,
                     friendliness=65, label='中等自尊失饰者'),
        street_stray(_junk_scene, 'reimu', 14, 6, 'proud_stray', accessory=False, boldness=100,
                     friendliness=65, label='骄横失饰者'),
        street_stray(_junk_scene, 'reimu', 10, -2, 'shaking_stray', accessory=False, boldness=100,
                     friendliness=50, label='戴纸盒的骄横油').replace('Accessory:0b,',
                     'Accessory:0b,HatCustody:{State:"LOST",JunkHeadwear:"paper_box"},')[:-1]
                     + ',YukkuriMind:{Unease:48f,Migrated:1b,Course:"NONE"}}',
        street_stray(_junk_scene, 'marisa', 0, -2, 'covered_stray', accessory=False, boldness=30,
                     label='戴瓶盖的流浪油').replace('Accessory:0b,',
                     'Accessory:0b,HatCustody:{State:"LOST",JunkHeadwear:"bottle_cap"},'),
        # The wearer and the mocking neighbour share one fenced nook, so the neighbour's nearest junk wearer cannot wander off.
        box(-1, 0, -4, 2, 1, -4, 'minecraft:oak_fence'),
        box(-1, 0, -1, 2, 1, -1, 'minecraft:oak_fence'),
        box(-1, 0, -4, -1, 1, -1, 'minecraft:oak_fence'),
        box(2, 0, -4, 2, 1, -1, 'minecraft:oak_fence'),
        street_stray(_junk_scene, 'reimu', 1, -2, 'mocking_stray', friendliness=20, boldness=65,
                     yaw=90, label='会嘲笑的邻居'),
    ], give=['mcyukkuri:reimu_ribbon', 'mcyukkuri:junk_headwear 2', 'minecraft:spyglass'], env=DAY, spot='street', vantage=(0, 11),
    smoke=dict(ticks=1400, forbid=[],
               commands=[(300, 'damage ' + sel('covered_stray') + ' 100 minecraft:generic_kill'),
                         (340, 'execute if entity @e[type=mcyukkuri:yukkuri_remains,distance=..12,nbt={Remains:{components:{"minecraft:custom_data":{JunkHeadwear:"bottle_cap"}}}}] run say MCYJUNK_REMAINS'),
                         (600, 'execute unless entity @e[type=minecraft:item,tag=scn_junk_supply,distance=..25] run say MCYJUNK_NO_DUPLICATE')],
               expect=[r'\[contempt\][^\n]* junk mocked .*variant=bottle_cap affinity=0 -> -1',
                       r'\[headwear\][^\n]* junk mock wince variant=bottle_cap\b',
                       r'\[treasure\][^\n]* picked up drop=\S+ item=mcyukkuri:junk_headwear remaining=0 holder=mouth',
                       r'\[headwear\][^\n]* junk equipped variant=\S+ source=ground',
                       r'\[action\][^\n]* start id=think owner=headwear[^\n]*\n[\s\S]*?\[headwear\][^\n]* junk equipped variant=\S+ source=mouth [^\n]*band=hesitant',
                       r'\[action\][^\n]* start id=shake owner=headwear[^\n]*\n[\s\S]*?\[headwear\][^\n]* junk shaken_off variant=paper_box',
                       r'MCYJUNK_REMAINS', r'MCYJUNK_NO_DUPLICATE']))

_wind_stray = _uuid_text('stray_wind', 'wind_stray')
_wind_plain = _uuid_text('stray_wind', 'wind_plain')
add('stray_wind', 'forage', '流浪：钻进木板缝挡风', '流浪：钻进木板缝挡风',
    '冷夜里，聪明的幼体灵梦从空地叼起一张纸，带进低木板缝披上；另一只钻进木板缝缩身发抖。可在低缝外点篝火看纸落回地上。',
    '约半分钟', [
        'fillbiome ~-16 56 ~-6 ~16 80 ~9 minecraft:snowy_plains',
        block(-10, 1, -1, 'minecraft:spruce_planks'),
        box(-10, 0, -2, -10, 1, -2, 'minecraft:spruce_planks'),
        block(10, 1, -1, 'minecraft:spruce_planks'),
        box(10, 0, -2, 10, 1, -2, 'minecraft:spruce_planks'),
        item('minecraft:paper', 1, -10, 1, name='wind_paper'),
        street_stray('stray_wind', 'reimu', -10, 3, 'wind_stray', stage='child', intelligence=90, energy=58,
                     rest_wait=0, label='叼纸灵梦', lead=True),
        street_stray('stray_wind', 'reimu', 10, 3, 'wind_plain', stage='child', intelligence=20, energy=58,
                     rest_wait=0, label='缩身灵梦'),
    ], give=['minecraft:campfire', 'minecraft:spyglass'], env={'time': 'night'}, spot='street', vantage=(0, 14, 180, 15),
    smoke=dict(ticks=460,
               commands=[(320, 'setblock ~-10 ~ ~ minecraft:campfire[lit=true]')],
               forbid=[r'\[habitat\][^\n]* home chosen ', r'\[sleep\][^\n]* woken by danger reason=environment',
                       rf'\[habitat\][^\n]* uuid={_wind_plain} [^\n]* (?:wind cover paper approach|gathered item=minecraft:paper|paper cover draped)'],
               expect=[rf'\[habitat\][^\n]* uuid={_wind_stray} [^\n]* gathered item=minecraft:paper count=1 .*left=0',
                       rf'\[habitat\][^\n]* uuid={_wind_stray} [^\n]* paper bedding placed',
                       rf'\[habitat\][^\n]* uuid={_wind_stray} [^\n]* wind cover settled .*paper=true',
                       rf'\[habitat\][^\n]* uuid={_wind_stray} [^\n]* paper cover draped source=bedding item=minecraft:paper count=1',
                       rf'\[habitat\][^\n]* uuid={_wind_stray} [^\n]* paper cover drop item=minecraft:paper count=1 reason=(?:warmed|left_cover)',
                       rf'\[habitat\][^\n]* uuid={_wind_plain} [^\n]* wind cover settled .*paper=false']))

_bold_paper = _uuid_text('stray_paper', 'bold_paper')
_tired_paper = _uuid_text('stray_paper', 'tired_paper')
_loose_paper_id = _uuid_text('stray_paper', 'loose_paper')
def _wearing_paper_at(log, wearer, sheets, drape, at):
    covers = list(re.finditer(drape + rf'item=minecraft:paper count={sheets}\b', log[:at]))
    return bool(covers) and not re.search(rf'uuid={wearer} [^\n]* paper cover drop', log[covers[-1].end():at])

def _paper_sleep_phases(log):
    """Marisa finishes collecting before sleeping. Reimu is covered at the start of its exhausted nap."""
    marker = log.find('MCYPAPER_STACKS_EMPTY')
    if marker >= 0 and re.search(rf'\[sleep\][^\n]* uuid={_bold_paper} [^\n]* begin', log[:marker]):
        return 'bold paper slept before both stacks were empty'
    nap = re.search(rf'\[sleep\][^\n]* uuid={_tired_paper} [^\n]* begin', log)
    drape = rf'uuid={_tired_paper} [^\n]* paper cover draped source=bedding '
    if nap and not _wearing_paper_at(log, _tired_paper, 2, drape, nap.start()):
        return 'tired Reimu lacked its two-sheet cover when it fell asleep'
    return None
add('stray_paper', 'forage', '流浪：抽报纸铺垫，冬夜盖纸发抖', '流浪：抽报纸盖身',
    '雪原冬夜，疲倦的亚成灵梦从西边报纸堆取两张盖身，体力耗尽后睡着。东边魔理沙衔走散纸和最后一张报纸，两张只够垫身。看完盖纸，用打火石点亮东边篝火，观察魔理沙在火外一圈歇脚。',
    '约半分钟', [
        'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains',
        block(-6, 1, -1, 'minecraft:spruce_planks'),
        box(-6, 0, -2, -6, 1, -2, 'minecraft:spruce_planks'),
        block(6, 1, -1, 'minecraft:spruce_planks'),
        box(6, 0, -2, 6, 1, -2, 'minecraft:spruce_planks'),
        block(-6, 0, 2, 'mcyukkuri:newspaper_stack[bundles=1,facing=south,taken=2]'),
        block(6, 0, 2, 'mcyukkuri:newspaper_stack[bundles=1,facing=south,taken=3]'),
        item('minecraft:paper', 1, 7, 0, name='loose_paper').replace(
            'PickupDelay:', f'UUID:{uuid_nbt(uid("stray_paper", "loose_paper"))},PickupDelay:'),
        block(9, 0, 2, 'minecraft:campfire[lit=false]'),
        street_stray('stray_paper', 'marisa', 6, 3, 'bold_paper', intelligence=90, boldness=75, energy=70,
                     rest_wait=0, yaw=180, label='垫纸魔理沙'),
        street_stray('stray_paper', 'reimu', -6, 3, 'tired_paper', stage='teen', intelligence=90, boldness=25, energy=28,
                     rest_wait=0, yaw=180, label='疲惫灵梦', lead=True),
    ], give=['minecraft:flint_and_steel', 'mcyukkuri:cardboard_shelter', 'minecraft:spyglass'],
    env={'time': 'night'}, spot='street', vantage=(0, 8, 180, 15),
    reads=[('读垫纸魔理沙', f'yukkuri status {sel("bold_paper")} raw'),
           ('读盖纸灵梦', f'yukkuri status {sel("tired_paper")} raw')],
    smoke=dict(ticks=1120,
               commands=[(760, 'execute if block ~-6 ~ ~2 minecraft:air if block ~6 ~ ~2 minecraft:air run say MCYPAPER_STACKS_EMPTY'),
                         (770, block(9, 0, 2, 'minecraft:campfire[lit=true]'))],
               readout=[f'yukkuri status {sel("bold_paper")} raw', f'yukkuri status {sel("tired_paper")} raw'],
               forbid=[r'\[habitat\][^\n]* home chosen ', r'\[sleep\][^\n]* woken by danger reason=environment',
                       r'\[body\][^\n]* (?:burn remembered|sole burned|accepted damage cause=(?:inFire|onFire|hotFloor|campfire))',
                       rf'\[habitat\][^\n]* uuid={_bold_paper} [^\n]* paper cover draped'],
               expect=[rf'\[habitat\][^\n]* uuid={_bold_paper} [^\n]* wind cover paper approach',
                       rf'\[habitat\][^\n]* uuid={_bold_paper} [^\n]* gathered item=minecraft:paper count=1 source={_loose_paper_id} left=0',
                       rf'\[habitat\][^\n]* uuid={_bold_paper} [^\n]* paper bedding placed',
                       rf'\[habitat\][^\n]* uuid={_tired_paper} [^\n]* paper cover fetch',
                       rf'\[habitat\][^\n]* uuid={_tired_paper} [^\n]* paper cover draped source=bedding item=minecraft:paper count=2',
                       rf'\[habitat\][^\n]* uuid={_tired_paper} [^\n]* cold paper exhausted sleep',
                       rf'\[sleep\][^\n]* uuid={_tired_paper} [^\n]* begin source=life',
                       r'\[temperature\][^\n]* cold complaint .*line=dialogue\.mcyukkuri\.',
                       rf'\[temperature\][^\n]* uuid={_bold_paper} [^\n]* fire rest .*ring=2\..*rate=-',
                       r'MCYPAPER_STACKS_EMPTY'],
               verify=_paper_sleep_phases))

_devoted_mother = uid('stray_paper_young', 'devoted_parent')
_self_mother = uid('stray_paper_young', 'self_parent')
_devoted_parent_txt = _uuid_text('stray_paper_young', 'devoted_parent')
_devoted_baby_txt = _uuid_text('stray_paper_young', 'devoted_baby')
_self_parent_txt = _uuid_text('stray_paper_young', 'self_parent')
_self_baby_txt = _uuid_text('stray_paper_young', 'self_baby')
_paper_young_covered = ' '.join(f'if data entity {sel(mother)} YukkuriLife.PaperCover' for mother in ('devoted_parent', 'self_parent'))
def _paper_young_fire_phases(log):
    """Check the covers at the lighting boundary; then the baby warms itself at the fire or sleeps under its sheet, as it likes."""
    lighting = log.find('MCYPAPER_YOUNG_FIRE_LIT')
    if lighting < 0:
        return 'missing the fire lighting marker'
    for wearer, sheets in ((_devoted_parent_txt, 3), (_devoted_baby_txt, 1), (_self_parent_txt, 3)):
        drape = (rf'paper cover draped on child={wearer} ' if wearer == _devoted_baby_txt else
                 rf'uuid={wearer} [^\n]* paper cover draped source=bedding ')
        if not _wearing_paper_at(log, wearer, sheets, drape, lighting):
            return f'{wearer} lacked its {sheets}-sheet cover when the fire was lit'
    if not re.search(rf'\[(?:temperature|sleep)\][^\n]* uuid={_devoted_baby_txt} [^\n]* (?:fire rest|begin )', log):
        return 'the covered baby neither warmed itself at the fire nor fell asleep'
    return None
add('stray_paper_young', 'forage', '流浪：亲油抽报纸先盖赤油，自利者先盖自身', '流浪：亲油叼纸盖赤油',
    '雪原冬夜，东西两处矮木板檐缝各歇着一户母子，中央有两捆报纸。西侧重亲情的魔理沙先叼一张给赤油披上，再逐张叼三张盖自己。东侧自利的灵梦先盖自己。听赤油哭诉，披好纸后点亮西侧篝火，观察赤油朝火、亲油靠外。',
    '约一分钟', [
        'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains',
        # Three places under each eave: whichever two the family takes, the mother lies between her young and the paper.
        box(-5, 0, -2, 5, 1, -2, 'minecraft:spruce_planks'),
        box(-4, 1, -1, -2, 1, -1, 'minecraft:spruce_slab[type=top]'),
        box(2, 1, -1, 4, 1, -1, 'minecraft:spruce_slab[type=top]'),
        box(-5, 0, -1, -5, 1, -1, 'minecraft:spruce_planks'),
        box(5, 0, -1, 5, 1, -1, 'minecraft:spruce_planks'),
        # A bundle each, so the two mothers do not queue for one while the young chill.
        block(-1, 0, 0, 'mcyukkuri:newspaper_stack[bundles=1,facing=south,taken=0]'),
        block(1, 0, 0, 'mcyukkuri:newspaper_stack[bundles=1,facing=south,taken=0]'),
        block(-3, 0, 3, 'minecraft:campfire[lit=false]'),
        street_stray('stray_paper_young', 'marisa', -2, 2, 'devoted_parent', intelligence=90, boldness=65, attachment=85, friendliness=85,
                     energy=88, rest_wait=0, yaw=180, label='重亲情魔理沙', lead=True),
        street_stray('stray_paper_young', 'marisa', -4, 0, 'devoted_baby', stage='baby', energy=58, rest_wait=0, yaw=180,
                     kin=f'Mother:{uuid_nbt(_devoted_mother)}', childhood=CHILDHOOD_HOPPING, label='披纸赤油'),
        street_stray('stray_paper_young', 'reimu', 2, 2, 'self_parent', intelligence=90, boldness=65, attachment=18, friendliness=18,
                     energy=88, rest_wait=0, yaw=180, label='自利灵梦'),
        street_stray('stray_paper_young', 'reimu', 4, 0, 'self_baby', stage='baby', energy=58, rest_wait=0, yaw=180,
                     kin=f'Mother:{uuid_nbt(_self_mother)}', childhood=CHILDHOOD_HOPPING, label='发抖赤油'),
    ], give=['minecraft:flint_and_steel', 'mcyukkuri:cardboard_shelter', 'minecraft:spyglass'],
    env={'time': 'night'}, spot='street', vantage=(0, 5, 180, 16),
    reads=[('读重亲情魔理沙（给赤油盖完再盖自己）', f'yukkuri status {sel("devoted_parent")} raw'),
           ('读披纸赤油（寒战减轻）', f'yukkuri status {sel("devoted_baby")} raw'),
           ('读自利灵梦（盖纸自身）', f'yukkuri status {sel("self_parent")} raw'),
           ('读无纸赤油（继续发抖）', f'yukkuri status {sel("self_baby")} raw')],
    capture=dict(shots=(1, 140, 240, 500), sequences=((80, 300, 4),), observe=False,
                 views={'side': dict(position=(-2.4, .75, 1.35), look_at=(-3.55, .28, -.5))}),
    smoke=dict(ticks=1620,
               # The fire is lit when both mothers lie covered, as the text has it: at a fixed time a slow family was still
               # fetching paper, or its young was already close to going stiff on its way to the fire.
               commands=[(tick, f'execute if block ~-3 ~ ~3 minecraft:campfire[lit=false] {_paper_young_covered} run {command}')
                         for tick in range(1000, 1300, 10) for command in (
                             'execute if block ~-1 ~ ~ minecraft:air if block ~1 ~ ~ mcyukkuri:newspaper_stack[bundles=1,taken=3]'
                             ' run say MCYPAPER_YOUNG_ONE_LEFT',
                             'say MCYPAPER_YOUNG_FIRE_LIT',
                             block(-3, 0, 3, 'minecraft:campfire[lit=true]'))],
               readout=[f'yukkuri status {sel("devoted_parent")} raw', f'yukkuri status {sel("devoted_baby")} raw',
                        f'yukkuri status {sel("self_parent")} raw', f'yukkuri status {sel("self_baby")} raw'],
               forbid=[r'\[habitat\][^\n]* home chosen ', r'\[sleep\][^\n]* woken by danger reason=environment',
                       r'\[body\][^\n]* (?:burn remembered|sole burned|accepted damage cause=(?:inFire|onFire|hotFloor|campfire))',
                       rf'\[habitat\][^\n]* uuid={_self_parent_txt} [^\n]* paper cover draped on child='],
               expect=[rf'\[habitat\][^\n]* uuid={_devoted_parent_txt} [^\n]* wind cover paper approach',
                       rf'\[habitat\][^\n]* uuid={_devoted_parent_txt} [^\n]* baby paper cover approach child={_devoted_baby_txt}',
                       rf'\[habitat\][^\n]* uuid={_devoted_parent_txt} [^\n]* paper cover draped on child={_devoted_baby_txt} item=minecraft:paper count=1',
                       rf'\[habitat\][^\n]* uuid={_devoted_parent_txt} [^\n]* paper cover draped source=bedding item=minecraft:paper count=3',
                       rf'\[habitat\][^\n]* uuid={_self_parent_txt} [^\n]* paper cover draped source=bedding item=minecraft:paper count=3',
                       rf'\[temperature\][^\n]* uuid={_devoted_baby_txt} [^\n]* cold complaint .*line=dialogue\.mcyukkuri\..*\.baby\.s_cold parent={_devoted_parent_txt}',
                       r'MCYPAPER_YOUNG_ONE_LEFT'],
               verify=_paper_young_fire_phases))

# A forest burrow on the family mound with two beds and a stocked store, the way the mold scenes place one: the beds are the
# whole capacity, so two residents fill it. The pile is a real forage pile the burrow adopts at its store cell. Lining and
# branches are preset full: a resident that still wants bedding leaves the burrow to gather grass and its habitat errand holds
# the body for hundreds of ticks, which keeps a scene that wants it at home (or free for its own drama) from ever catching it in.
def _two_bed_burrow(stock):
    beds = f'{_den_cell(-1, -3)},{_den_cell(1, -3)}'
    lines = [block(0, 0, -1, f'mcyukkuri:forest_burrow[facing=south]{{Condition:100,Lining:4,Branches:3,NaturalBeds:[L;{beds}],'
                   f'NaturalPile:{_den_cell(-2, -4)},NaturalPileStand:{_den_cell(-1, -4)}}}')]
    if stock:
        items = ','.join(f'{{Slot:{slot}b,id:"minecraft:short_grass",count:{stock}}}' for slot in range(3))
        lines.append(block(-2, 0, -4, f'mcyukkuri:forage_pile{{Items:[{items}]}}'))
    return lines


# Three adults travel from open ground alongside the four-pillar roof. They are a band, not friendly strays: a bold,
# unfriendly boss (front, low self-control: BanditLook picks it by its own numbers and the scene hands it the march anyway),
# a harsh bruiser (left, down_angry) and a wary lookout (right, thinking); both followers' self-esteem (SocialDisposition)
# lands under JunkHeadwear's haughty line, so BanditLook.outfit equips both of them with a scavenged junk piece once the
# community command runs, leaving only the boss in its own (heavily torn) native headwear.
_BAND = ('front', 'left', 'right')
_BAND_STATS = {'front': dict(boldness=80, friendliness=20, self_control=25),
               'left': dict(boldness=34, friendliness=55, self_control=20),
               'right': dict(boldness=30, friendliness=55, self_control=50)}
_RAIN, _CLEAR = 260, 940


def _band_trace(trace, actors):
    names = {who: name for name, who in actors.items()}
    frames = {name: {} for name in actors}
    beats = {}
    for line in trace:
        rec = json.loads(line.split('[trace] ', 1)[1])
        name = names.get(rec['u'])
        if name is None:
            continue
        if rec['k'] == 'st':
            frames[name][rec['t']] = rec['st']
        elif rec['k'] == 'pf' and rec['shown']:
            beats.setdefault((name, rec['sem']), []).append((rec['t'], rec['row']))
    return frames, beats


def _band_tears(window, trace, actors, allowed_from=None):
    """No band member wears a crying face (E1, E5): a follower's resting and travelling face is its rough look, never tears. A real
    fright may turn one afraid from the tick its own bout tips it (`allowed_from`)."""
    frames, _ = _band_trace(trace, actors)
    allowed_from = allowed_from or {}
    for name, states in frames.items():
        print(f'{name} faces={",".join(sorted({st["face"] for st in states.values()}))}')
        for t, st in states.items():
            face = st['face']
            if ('cry' in face or 'tear' in face) and t < allowed_from.get(name, 1 << 62):
                return f'{name} wore a crying face {face} at {t}'


def _roam_beats(window, trace):
    pack = {name: _uuid_text('bandit_roam', name) for name in _BAND}
    problem = _band_tears(window, trace, pack)
    if problem:
        return problem
    frames, _ = _band_trace(trace, pack)
    move = re.search(r't=(\d+)[^\n]*band camp moved from=(-?\d+), \d+, (-?\d+) to=(-?\d+), \d+, (-?\d+)', window)
    if not move or not all(frames.values()):
        return 'Missing camp move or pack positions'
    moved, x, z, tx, tz = map(int, move.groups())
    dx, dz = tx - x, tz - z
    length = math.hypot(dx, dz)
    if not 20 <= length <= 32:
        return f'Camp moved {length} blocks'
    start = min(frames['front'])
    rain, clear = start + _RAIN, start + _CLEAR
    rx, rz = BY_ID['weather'].spot('roof')
    def roof(p):
        return rx - 4 <= p[0] < rx + 5 and rz - 4 <= p[2] < rz + 5 and FEET <= p[1] < FEET + 2

    travel, rest = [], []
    for name, who in pack.items():
        states = frames[name]
        if any(st['home'] is not None for st in states.values()):
            return f'{name} took a home'
        follow = re.search(rf'uuid={who} t=(\d+)[^\n]*band follows camp to={tx}, \d+, {tz}\b', window)
        settled = re.search(rf'uuid={who} t=(\d+)[^\n]*wind cover settled', window)
        if not follow or not settled or not moved <= int(follow[1]) < rain <= int(settled[1]) < clear:
            return f'{name} did not follow the new camp before rain and settle in rain ({moved}, {rain}, {clear})'
        travel.append(int(follow[1]))
        rest.append(int(settled[1]))
        cover = [t for t, st in states.items() if int(settled[1]) <= t < clear and roof(st['p'])]
        left = [t for t, st in states.items() if t > clear and not roof(st['p'])]
        if not cover or cover[-1] < clear - 2 or not left or math.dist(states[cover[-1]]['p'], states[left[-1]]['p']) < 3:
            return f'{name} did not rest under the roof through rain and leave after clear'
        print(f'{name} follows={follow[1]} wet cover={cover[0]}..{cover[-1]} exits={left[0]}')
    together = set.intersection(*(set(states) for states in frames.values()))
    def positions(t):
        return [states[t]['p'] for states in frames.values()]
    def advancing(t):
        a, b = positions(t - 60), positions(t)
        return all(((q[0] - p[0]) * dx + (q[2] - p[2]) * dz) / length >= 2 for p, q in zip(a, b)) and all(
            math.dist(p, q) <= 8 for p in b for q in b)
    if not any(advancing(t) for t in together if max(travel) + 60 <= t < rain and t - 60 in together):
        return 'No shared 60-tick walk toward camp before rain'
    if not all(t in together and all(map(roof, positions(t))) for t in range(clear - 42, clear - 2)) or max(rest) > clear - 42:
        return 'The band did not spend two seconds together under the roof in rain'


add('bandit_roam', 'weather', '匪帮结伴换营，雨中借石棚歇脚', '结伴走远的匪帮会在哪里躲雨？',
    '右边的三只成年匪徒结伴向新营地走：身上有泥尘和旧疤；老大保着自己的真头饰（破烂），冷笑睨人；两名跟班自尊低，'
    '已经戴上捡来的垃圾头饰（纸盒／瓶盖／蛋筒），一个低吼瞪人一个强撑凶相。约十秒后下雨，看它们拐进左边的石棚歇脚，雨停后又走出棚子，始终没有认窝。',
    '约一分钟', [
        # Open the camera side of the rain shelter. Keep the back supports and the entire roof.
        *(box(x, 0, 4, x, 1, 4, 'minecraft:air') for x in (-4, 4)),
        # The scout picks the new camp the way she is facing; her mates stand south of her, so she looks and leads that way, and every
        # camp there lies farther from the shelter than the band strolls: after the rain it has to walk on.
        *(yk(kind, x, z, name, uuid=uid('bandit_roam', name), label='匪帮', nutrition=98, energy=100, yaw=0,
             lead=name == 'front', also=('band',), **_BAND_STATS[name])
          for name, kind, x, z in zip(_BAND, ('marisa', 'reimu', 'chen'), (12, 11, 13), (-6, -3, -3))),
        f'execute positioned ~12 ~ ~-6 run yukkuri scenario community {sel("front")} {sel_all("band")} bandits',
        f'schedule function mcylab:util/weather_rain {_RAIN}t replace',
        f'schedule function mcylab:util/weather_clear {_CLEAR}t replace',
    ], env=DAY, spot='roof', vantage=(6, 15, 165, 12), protagonists=('front', 'right'), demo_ticks=1120,
    demo_tracks=(((0, (2.35, 1.85, 4.9), (0, .55, 0)),), ((0, (3.5, 1.85, -1.5), (0, .55, .4)),)),
    reads=[('读匪帮去向和住所', f'yukkuri status {sel("front")} raw')],
    smoke=dict(ticks=1400, verify_trace=True, verify=_roam_beats,
               expect=[r'band camp moved [^\n]* distance=(?:2\d|3[012])\b'],
               forbid=[r'home chosen|assigned kind=roof|migration reached|found settled', r'\[body\][^\n]* invariant\b']))


_NIGHT = 260


def _night_beats(window, trace):
    for name in _BAND:
        who = _uuid_text('bandit_night', name)
        for row in re.findall(rf'(?m)^.*\[(?:sleep|habitat|settlement|shelter)\][^\n]* uuid={who} [^\n]*$', window)[-6:]:
            print(f'night {name} {row.split("]: ", 1)[-1].strip()[:200]}')
        if not re.search(rf'\[sleep\] [^\n]*uuid={who} [^\n]* begin source=', window):
            return f'{name} did not go to sleep after nightfall'
add('bandit_night', 'weather', '匪帮赶路时天黑', '赶路的匪帮天黑了怎么办？',
    '三只匪帮结伴向新营地走，约十秒后天黑：它们不再赶路，拐进左边的石棚歇下，没有认窝。', '约一分钟',
    [*(box(x, 0, 4, x, 1, 4, 'minecraft:air') for x in (-4, 4)),
     *(yk(kind, x, -4, name, uuid=uid('bandit_night', name), label='匪帮', nutrition=98, energy=60, rest_wait=0, yaw=0,
          lead=name == 'front', also=('band',), **_BAND_STATS[name]) for name, kind, x in zip(_BAND, ('marisa', 'reimu', 'chen'), (10, 8, 12))),
     f'execute positioned ~10 ~ ~-4 run yukkuri scenario community {sel("front")} {sel_all("band")} bandits',
     f'schedule function mcylab:util/time_night {_NIGHT}t replace'],
    env=DAY, spot='roof', vantage=(6, 15, 165, 12), protagonists=('front', 'right'), demo_ticks=1120,
    reads=[('读匪帮去向和住所', f'yukkuri status {sel("front")} raw')],
    smoke=dict(ticks=1800, expect=[r'band camp moved '], verify_trace=True, verify=_night_beats,
               forbid=[r'home chosen|assigned kind=roof|migration reached|found settled', r'\[body\][^\n]* invariant\b']))


# A linked store just inside the opening. Tired residents stay out of harvest work. The approach is bare.
_RAID = {name: uid('den_raid', name) for name in ('raider', 'mate', 'fed', 'host', 'guest')}
_RAID_MOTHER = uid('den_raid', 'mother')
_RAID_TXT = {name: _uuid_text('den_raid', name) for name in _RAID}
_STAND = {name: uid('den_raid_stand', name) for name in ('raider', 'mate', 'fed', 'host')}
_STAND_TXT = {name: _uuid_text('den_raid_stand', name) for name in _STAND}
_STAND_MOTHER = uid('den_raid_stand', 'mother')


def _raid_tears(window, trace):
    return _band_tears(window, trace, {name: _RAID_TXT[name] for name in ('raider', 'mate', 'fed')})


def _stand_tears(window, trace):
    """A band member wears no crying face (E1/E5): the healthy boss and its two followers keep their rough looks through
    the stand-off; a real terror course of its own is the only thing that may turn one afraid from that tick on."""
    # The passing run's own log is deleted with its instance; print the beats' ticks here so the smoke stdout carries them.
    for line in re.findall(r'(?m)^.*\[(?:settlement|social)\][^\n]*(?:den raid|contest)[^\n]*$', window):
        print(f'stand beat {line.split("]: ", 1)[-1].strip()[:240]}')
    allowed = {}
    for name in ('raider', 'mate', 'fed'):
        terror = re.search(rf'uuid={_STAND_TXT[name]} t=(\d+)[^\n]*course (?:begun|stage) kind=terror', window)
        if terror: allowed[name] = int(terror[1])
    return _band_tears(window, trace, {name: _STAND_TXT[name] for name in ('raider', 'mate', 'fed')}, allowed)


def _raid_den(items):
    """The den, its heap just inside the opening (``items`` are the portions) and the bare approach the raiders cross."""
    stock = ','.join(f'{{Slot:{i}b,id:"minecraft:{item}",count:1}}' for i, item in enumerate(items))
    return [
        # An open apron lets a fleeing thief pass the carrier. The roof and both earth banks stay intact.
        box(-2, 0, 0, 2, 3, 0, 'minecraft:air'),
        block(0, 0, -1, f'mcyukkuri:forest_burrow[facing=south]{{Condition:100,Lining:4,Branches:3,'
              f'NaturalBeds:[L;{_den_cell(-1, -4)},{_den_cell(1, -4)},{_den_cell(-1, -5)},{_den_cell(1, -5)}],NaturalPile:{_den_cell(-1, -2)},'
              f'NaturalPileStand:{_den_cell(0, -2)},Pile:{_den_cell(-1, -2)}}}'),
        block(-1, 0, -2, f'mcyukkuri:forage_pile{{Owner:{_den_cell(0, -1)},Approach:3,Items:[{stock}]}}'),
        box(-15, 0, -7, 17, 0, 23, 'minecraft:air', 'replace minecraft:short_grass'),
        box(-3, 0, 10, 1, 6, 14, 'minecraft:air'),  # The oak beside the rendezvous hides the apple and the meal.
    ]


# The band's own real numbers (bold, unfriendly, loose self-control); BanditLook.outfit (run by the community command below) reads them
# for the boss's torn real hat, the dirt and scars, and which low-esteem follower ends up in a junk piece.
add('den_raid', 'den', '匪帮踩点劫粮，胆小的住户退缩', '匪帮抢走存粮，胆小的住户怎样回应？',
    '三只匪帮身上有泥尘旧疤：老大灵梦戴着自己破旧的头饰，一脸轻蔑的冷笑；吃饱的同伙自尊低，戴着捡来的垃圾头饰。看洞外饿极的老大伏低观察，招呼半饿的魔理沙冲进洞。'
    '老大当场咬住西瓜吃掉，又叼走苹果，跑到远处吃完再得意；魔理沙赶到时粮堆已空，吃饱的同伙不抢。洞里两只住户都胆小：看见匪徒抢粮不敢上前，发抖退缩；'
    '匪徒走后它们回看空粮堆，难过。胆大住户的反应见下一个场景。',
    '约半分钟', [
        *_raid_den(('melon_slice', 'apple')),
        yk('reimu', -1, -4, 'host', uuid=_RAID['host'], label='住户·胆小', nutrition=100, energy=32, rest_wait=0, boldness=22, yaw=0,
           kin=kin_of(Mother=_RAID_MOTHER)),
        yk('marisa', 1, -4, 'guest', uuid=_RAID['guest'], label='住户·更胆小', nutrition=100, energy=32, rest_wait=0, boldness=18, yaw=0,
           kin=kin_of(Mother=_RAID_MOTHER)),
        # A desperate scout takes the melon. Its choosier mate passes up that dropped slice for the apple.
        yk('reimu', 0, 7, 'raider', uuid=_RAID['raider'], label='匪帮·饿极', nutrition=25, energy=100, boldness=75, friendliness=24,
           picky=65, lead=True, also=('band',)),
        yk('marisa', 1, 8, 'mate', uuid=_RAID['mate'], label='匪帮·半饿', nutrition=50, energy=100, boldness=65, friendliness=34,
           self_control=36, picky=95, also=('band',)),
        yk('marisa', 4, 8, 'fed', uuid=_RAID['fed'], label='匪帮·吃饱', nutrition=95, energy=100, boldness=35, friendliness=50,
           self_control=35, also=('band',)),
    ], at_spawn=[home('host', 0, -1), home('guest', 0, -1),
                 # The fed visitor can hear the call but its camp stroll stays clear of the guarded doorway.
                 f'execute positioned ~ ~ ~16 run yukkuri scenario community {sel("raider")} {sel_all("band")} bandits'],
    env=DAY, spot='family', vantage=(0, 15, 180, 8), protagonists=('mate', 'host'), demo_ticks=1400,
    # Look out past the queue for the retreat. Opposite it, frame the scout head-on before cutting to the heap.
    demo_tracks=(((0, (-1.5, 1.25, 1.9), (0, .45, -.5)), (272, (-.3, 1.85, -2.1), (.95, .53, 1.65)),
                  (428, (-1.5, 1.25, 1.9), (0, .45, -.5))),
                 ((0, (-.2, 1.35, 7.8), (1, .48, 10.4)), (184, (-1.33, 1.42, 1.65), (.84, .43, .95)))),
    reads=[('读粮堆', 'data get block ~-1 ~ ~-2'), ('读饿极的灵梦', f'yukkuri status {sel("raider")} raw'),
           ('读半饿的魔理沙', f'yukkuri status {sel("mate")} raw'), ('读吃饱的魔理沙', f'yukkuri status {sel("fed")} raw')],
    smoke=dict(ticks=2400, verify_trace=True, verify=_raid_tears,
               expect=[rf'\[settlement\][^\n]* uuid={_RAID_TXT["raider"]} [^\n]*den raid approach den=',
                                   rf'\[settlement\][^\n]* uuid={_RAID_TXT["raider"]} [^\n]*den raid bite den=[^\n]*item=minecraft:melon_slice count=1 ',
                                   rf'uuid={_RAID_TXT["raider"]} [^\n]*den raid grab [^\n]*item=minecraft:apple count=1 holder=STALL_FOOD ',
                                   rf'uuid={_RAID_TXT["raider"]} [^\n]*den raid escape reason=rally [^\n]*eating=true distance=1[0-6]\.',
                                   rf'uuid={_RAID_TXT["raider"]} [^\n]*swallowed item=minecraft:apple count=1',
                                   rf'uuid={_RAID_TXT["host"]} [^\n]*pile theft noticed ',
                                   r'den raid loss inspected [^\n]*stock=0 shown=true'],
               forbid=[rf'\[settlement\][^\n]* uuid={_RAID_TXT["fed"]} [^\n]*den raid', r'\[body\][^\n]* invariant\b',
                       # Timid keepers never puff: no stand-off, no warning, no chase.
                       r'contest begin prize=den_food', r'den raid repelled',
                       *(rf'territory (?:warn|puff|chase) target={_RAID_TXT[name]}' for name in ('raider', 'mate')),
                       r'territory offended [^\n]*pile=true']))

# A bold keeper stands up to a raid, but the numbers say who out-puffs whom. The keeper (Chen: a frailer body, boldness 60 and
# friendliness 60, an ordinary resident woken from its bed) faces a healthy bold boss (Reimu, boldness 82, unfriendliness 18,
# nutrition 40) whose two hungry followers (nutrition 50 each) answered the call and stand by the den watching it: the crew
# backing raises the boss's will, and the boss's Reimu body is the mightier. The keeper still stands and puffs, is out-puffed,
# startles, folds and cowers; the boss keeps the apple, the crew jeers and swaggers off toward the moved camp, the keeper later
# inspects the empty heap and is sad. A clearly bigger, bolder keeper wins the reverse case (ContestOddsTest).
add('den_raid_stand', 'den', '匪帮劫粮，胆大的住户噗咕落败', '匪帮抢粮，胆大的住户怎样回应？',
    '同一伙匪帮踩点后冲进洞，老大灵梦叼起洞里唯一的苹果，两只饿着的跟班赶到洞口看着老大助威。洞里刚被惊醒的住户橙胆子够大，站稳了和老大比噗咕：老大有同伙撑腰又更强壮，噗咕更大，橙先吓一跳、缩回去认输发抖。'
    '老大叼着苹果跑出洞外吃完得意，两只跟班叫好后随它大摇大摆离开；橙随后回看空粮堆，难过。',
    '约半分钟', [
        # The host sleeps on its deep bed; the escaping boss turns south for its rally while the woken keeper holds the den,
        # so both followers waiting by the den stay in the boss's sight when the puff bout opens.
        *_raid_den(('apple',)),
        yk('chen', -1, -4, 'host', uuid=_STAND['host'], label='住户·胆大', nutrition=100, energy=32, rest_wait=0, boldness=60, friendliness=60, yaw=0,
           kin=kin_of(Mother=_STAND_MOTHER)),
        yk('reimu', 0, 7, 'raider', uuid=_STAND['raider'], label='匪帮·老大', nutrition=40, energy=100, boldness=82, friendliness=18,
           self_control=30, intelligence=55, picky=40, lead=True, also=('band',)),
        # Both followers are hungry enough to answer the rally, so they run in and wait by the heap as the boss's crew.
        yk('marisa', -3, 7, 'mate', uuid=_STAND['mate'], label='匪帮·跟班', nutrition=50, energy=100, boldness=70, friendliness=30,
           self_control=36, picky=95, also=('band',)),
        yk('marisa', -2, 8, 'fed', uuid=_STAND['fed'], label='匪帮·跟班', nutrition=50, energy=100, boldness=66, friendliness=32,
           self_control=40, picky=95, also=('band',)),
    ], at_spawn=[home('host', 0, -1),
                 f'execute positioned ~ ~ ~16 run yukkuri scenario community {sel("raider")} {sel_all("band")} bandits'],
    env=DAY, spot='family', vantage=(0, 15, 180, 8), protagonists=('raider', 'host'), demo_ticks=1600,
    demo_tracks=(((0, (-1.5, 1.25, 1.9), (0, .45, -.5)), (272, (-.3, 1.85, -2.1), (.95, .53, 1.65))),
                 ((0, (-.2, 1.35, 7.8), (1, .48, 10.4)), (184, (-1.33, 1.42, 1.65), (.84, .43, .95)))),
    reads=[('读粮堆', 'data get block ~-1 ~ ~-2'), ('读老大灵梦', f'yukkuri status {sel("raider")} raw'),
           ('读住户橙', f'yukkuri status {sel("host")} raw')],
    smoke=dict(ticks=2600, verify_trace=True, verify=_stand_tears,
               expect=[rf'uuid={_STAND_TXT["raider"]} [^\n]*den raid grab [^\n]*item=minecraft:apple count=1 holder=STALL_FOOD ',
                       r'contest begin prize=den_food [^\n]*level=PUFF_DECIDE [^\n]*crew=0/2 ',
                       r'contest puff beat=',
                       rf'contest verdict prize=den_food [^\n]*winner={_STAND_TXT["raider"]} loser={_STAND_TXT["host"]}',
                       rf'uuid={_STAND_TXT["mate"]} [^\n]*den raid crew wait ',
                       rf'uuid={_STAND_TXT["fed"]} [^\n]*den raid crew wait ',
                       rf'uuid={_STAND_TXT["host"]} [^\n]*contest beat=contest_falter [^\n]*role=loser',
                       rf'uuid={_STAND_TXT["host"]} [^\n]*contest beat=contest_lost [^\n]*role=loser',
                       rf'uuid={_STAND_TXT["raider"]} [^\n]*den raid escape reason=rally [^\n]*eating=true distance=1[0-6]\.',
                       rf'uuid={_STAND_TXT["raider"]} [^\n]*swallowed item=minecraft:apple count=1',
                       rf'uuid={_STAND_TXT["host"]} [^\n]*den raid loss inspected [^\n]*stock=0 shown=true'],
               forbid=[r'\[body\][^\n]* invariant\b', r'territory offended [^\n]*pile=true',
                       r'den raid warning', r'den raid repelled',
                       rf'contest verdict [^\n]*winner={_STAND_TXT["host"]}',
                       r'contest begin prize=den_food [^\n]*crew=0/[01] ']))

# One hungry bandit walks off with the only apple of a timid den; the two scenes below disturb it while it carries.
def _carry_raid(scene):
    names = ('raider', 'host', 'guest')
    who = {name: uid(scene, name) for name in names}
    mother = uid(scene, 'mother')
    return [
        *_raid_den(('apple',)),
        yk('reimu', -1, -4, 'host', uuid=who['host'], label='住户·胆小', nutrition=100, energy=32, rest_wait=0, boldness=22, yaw=0,
           kin=kin_of(Mother=mother)),
        yk('marisa', 1, -4, 'guest', uuid=who['guest'], label='住户·更胆小', nutrition=100, energy=32, rest_wait=0, boldness=18, yaw=0,
           kin=kin_of(Mother=mother)),
        yk('reimu', 0, 7, 'raider', uuid=who['raider'], label='匪帮·叼粮', nutrition=40, energy=100, boldness=75, friendliness=24,
           lead=True, also=('band',)),
    ]


_CARRY_AT = [home('host', 0, -1), home('guest', 0, -1),
             f'execute positioned ~ ~ ~16 run yukkuri scenario community {sel("raider")} {sel_all("band")} bandits']
_CARRY_FORBID = [r'\[body\][^\n]* invariant\b']


def _carry_beats(window, trace):
    # A passing run's log is deleted with its instance: the beats go to the smoke stdout.
    for line in re.findall(r'(?m)^.*\[(?:settlement|meal|body|threat)\][^\n]*(?:den raid|pickup|mouth drop|flight away|struck)[^\n]*$', window):
        print(f'carry beat {line.split("]: ", 1)[-1].strip()[:220]}')


def _melon_beats(window, trace):
    broken = next((json.loads(line.split('[trace] ', 1)[1]) for line in trace
                   if '"item":"minecraft:melon_slice"' in line), None)
    taken = re.search(r'\[meal\] [^\n]* t=(\d+) [^\n]* pickup item=minecraft:melon_slice ', window)
    if broken and taken:
        print(f'melon slices out t={broken["t"]} first pickup t={taken[1]} after {int(taken[1]) - broken["t"]} ticks')
    for line in re.findall(r'(?m)^.*\[meal\][^\n]*(?:pickup|strange_food_pause|food_plan_refused)[^\n]*$', window):
        print(f'melon beat {line.split("]: ", 1)[-1].strip()[:220]}')

add('den_raid_struck', 'den', '匪帮叼着苹果挨打，苹果掉地上', '叼着偷来的苹果挨打会怎样？',
    '饿着的匪帮灵梦从胆小住户的粮堆叼走苹果往外跑，半路挨了一下：苹果掉在它脚下，它受惊逃开；地上的苹果按普通食物算，谁饿了都能吃。',
    '约半分钟', _carry_raid('den_raid_struck'), at_spawn=_CARRY_AT,
    env=DAY, spot='family', vantage=(0, 15, 180, 8), protagonists=('raider',), demo_ticks=1000,
    reads=[('读匪帮灵梦', f'yukkuri status {sel("raider")} raw')],
    smoke=dict(ticks=1400, commands=[(330, f'damage {sel("raider")} 1 minecraft:generic')], verify_trace=True, verify=_carry_beats,
               expect=[r'den raid grab [^\n]*item=minecraft:apple count=1 holder=STALL_FOOD ',
                       r'mouth drop item=minecraft:apple count=1 purpose=STALL_FOOD '],
               forbid=_CARRY_FORBID))

add('den_raid_reload', 'den', '匪帮叼着苹果跑时存档重载', '叼着偷来的苹果时重载世界',
    '饿着的匪帮灵梦叼着苹果跑向洞外，途中存档重载：苹果仍在它嘴里，它接着跑到远处吃掉。',
    '约半分钟', _carry_raid('den_raid_reload'), at_spawn=_CARRY_AT,
    env=DAY, spot='family', vantage=(0, 15, 180, 8), protagonists=('raider',), demo_ticks=1000,
    reads=[('读匪帮灵梦', f'yukkuri status {sel("raider")} raw')],
    smoke=dict(ticks=1400, reload=(330, sel('raider')), reload_paths=('YukkuriMouth', 'YukkuriLife.RaidEscape.Den'),
               verify_trace=True, verify=_carry_beats,
               expect=[r'den raid grab [^\n]*item=minecraft:apple count=1 holder=STALL_FOOD ',
                       r'den raid escape reason=rally [^\n]*eating=true ',
                       r'swallowed item=minecraft:apple count=1'],
               forbid=_CARRY_FORBID + [r'mouth drop item=minecraft:apple']))

add('bandit_melon', 'den', '匪帮吃刚打碎的西瓜', '饿着的匪帮会马上吃打碎的西瓜吗？',
    '西瓜在饿着的匪帮魔理沙面前碎开，瓜片一能拾取它就叼起来吃。', '约十秒',
    # A hungry bandit starts its search at once: the pen keeps it in sight of the melon, which breaks two seconds after the start.
    [*(box(x, 0, 1, x, 0, 9, 'minecraft:oak_fence') for x in (-3, 3)), *(box(-3, 0, z, 3, 0, z, 'minecraft:oak_fence') for z in (1, 9)),
     block(0, 0, 3, 'minecraft:melon'),
     yk('marisa', 0, 6, 'raider', uuid=uid('bandit_melon', 'raider'), label='匪帮·饿着', nutrition=28, energy=100, boldness=65,
        also=('band',), lead=True)],
    at_spawn=[f'yukkuri scenario community {sel("raider")} {sel_all("band")} bandits'],
    late=[Retry('setblock ~ ~ ~3 minecraft:air destroy', sel('raider'), tries=1, first=1)],
    env=DAY, spot='family', vantage=(0, 12, 180, 14), protagonists=('raider',), demo_ticks=600,
    reads=[('读匪帮魔理沙', f'yukkuri status {sel("raider")} raw')],
    smoke=dict(ticks=800, verify_trace=True, verify=_melon_beats,
               expect=[r'pickup item=minecraft:melon_slice count=1 '], forbid=_CARRY_FORBID))

# ---------------------------------------------------------------------------------------------------- gang raids on player yard/field/bowl (MD-80, MD-81)
_GY = {name: uid('gang_yard_raid', name) for name in ('pet', 'boss', 'mate', 'fed')}
_GY_TXT = {name: _uuid_text('gang_yard_raid', name) for name in _GY}


def _gang_yard_verify(window):
    for line in re.findall(r'(?m)^.*\[(?:settlement|home-guard)\][^\n]*(?:bandit sign|heard bandit sign|den raid|bandit breakup)[^\n]*$', window):
        print(f'gang_yard {line.split("]: ", 1)[-1].strip()[:220]}')
    return None


add('gang_yard_raid', 'meadow', '匪帮摸向院子食盆与田地，宠物听见动静', '院外的匪帮会怎样摸过来？',
    '只有条件没有脚本：院子里有敞开的栅栏门、放满苹果的食盆、成熟小麦田、窝和在家宠物；约 11 格外有三只饿着的匪帮。匪帮踩点、自夸、窸窣声与招呼会被宠物听见。',
    '约半分钟', [
        # Open-gated fenced yard around (0, 0, -2) with bowl, ripe wheat field, and pet nest
        *shed(-1, -3, half=1),
        *(box(x, 0, -6, x, 0, 2, 'minecraft:oak_fence') for x in (-5, 5)),
        box(-5, 0, -6, 5, 0, -6, 'minecraft:oak_fence'),
        box(-5, 0, 2, -2, 0, 2, 'minecraft:oak_fence'),
        box(2, 0, 2, 5, 0, 2, 'minecraft:oak_fence'),
        block(-1, 0, -3, 'mcyukkuri:yukkuri_nest[facing=south]'),
        block(0, 0, 0, 'mcyukkuri:food_bowl'),
        'item replace block ~0 ~ ~0 container.0 with minecraft:apple 4',
        box(2, -1, -4, 4, -1, -2, 'minecraft:farmland[moisture=7]'),
        box(2, 0, -4, 4, 0, -2, 'minecraft:wheat[age=7]'),
        box(-12, 0, -7, 12, 0, 18, 'minecraft:air', 'replace minecraft:short_grass'),
        yk('reimu', -1, -2, 'gy_pet', uuid=_GY['pet'], label='在家宠物', grade=1,
           boldness=62, friendliness=60, self_control=60, attachment=75, nutrition=85, energy=95),
        *own('gy_pet'),
        yk('reimu', 0, 7, 'gy_boss', uuid=_GY['boss'], label='匪帮·老大', nutrition=30, energy=100, yaw=180,
           boldness=82, friendliness=18, self_control=30, lead=True, also=('gy_band',)),
        yk('marisa', -2, 8, 'gy_mate', uuid=_GY['mate'], label='匪帮·跟班', nutrition=42, energy=100, yaw=180,
           boldness=65, friendliness=28, self_control=35, also=('gy_band',)),
        yk('marisa', 2, 8, 'gy_fed', uuid=_GY['fed'], label='匪帮·吃饱', nutrition=88, energy=100, yaw=180,
           boldness=42, friendliness=45, self_control=45, also=('gy_band',)),
    ], at_spawn=[
        home('gy_pet', -1, -3),
        f'execute positioned ~ ~ ~8 run yukkuri scenario community {sel("gy_boss")} {sel_all("gy_band")} bandits',
    ], env=DAY, vantage=(0, 14, 180, 10), protagonists=('gy_boss', 'gy_pet'), demo_ticks=1200,
    reads=[('读宠物', f'yukkuri status {sel("gy_pet")} raw'), ('读老大', f'yukkuri status {sel("gy_boss")} raw')],
    smoke=dict(ticks=1800, verify=_gang_yard_verify,
               commands=[
                   (1, 'yukkuri scenario tool_operator enter'),
                   (1, 'tp @p[name=MuseumOperator,distance=..32] ~-20 ~ ~-20'),
                   (2, f'data modify entity {sel("gy_pet")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..48] UUID'),
               ],
               expect=[r'\[settlement\][^\n]* bandit sign kind=(?:boast|peep|rustle|call)\b',
                       r'\[home-guard\][^\n]* heard bandit sign\b'],
               forbid=[r'\[body\][^\n]* invariant\b']))

_GA = {name: uid('gang_answers', name) for name in ('sealed', 'food', 'scold_b', 'scold_f', 'hit_b', 'hit_f')}
_GA_TXT = {name: _uuid_text('gang_answers', name) for name in _GA}


def _gang_answers_verify(window):
    for line in re.findall(r'(?m)^.*\[settlement\][^\n]*(?:den raid|bandit breakup|bandit distract)[^\n]*$', window):
        print(f'gang_ans {line.split("]: ", 1)[-1].strip()[:220]}')
    return None


add('gang_answers', 'meadow', '应对匪帮：关门栅栏、丢食物、喝止与打老大', '怎么赶走或分化来抢的匪帮？',
    '四组演示玩家的应对：关起的栅栏挡住食盆、在饿着的匪徒旁边丢下西瓜片吸引注意、喝止吓散匪徒、击打老大让胆小跟班与大胆老大先后散开。',
    '约半分钟', [
        # West (-12): closed fence around bowl
        *(box(x, 0, -2, x, 0, 2, 'minecraft:oak_fence') for x in (-14, -10)),
        box(-14, 0, -2, -10, 0, -2, 'minecraft:oak_fence'),
        box(-14, 0, 2, -10, 0, 2, 'minecraft:oak_fence'),
        block(-12, 0, 0, 'mcyukkuri:food_bowl'),
        'item replace block ~-12 ~ ~0 container.0 with minecraft:apple 4',
        yk('marisa', -12, 5, 'ga_sealed', uuid=_GA['sealed'], label='被栅栏挡住', nutrition=30, energy=100,
           boldness=75, friendliness=22, self_control=30, lead=True, also=('ga_b1',)),
        # Center-west (-4): thrown food distracts hungry bandit
        block(-4, 0, 0, 'mcyukkuri:food_bowl'),
        'item replace block ~-4 ~ ~0 container.0 with minecraft:apple 4',
        yk('reimu', -4, 6, 'ga_food', uuid=_GA['food'], label='被丢食引开', nutrition=28, energy=100,
           boldness=58, friendliness=25, self_control=30, lead=True, also=('ga_b2',)),
        # Center-east (4): scold/noise scares off band member
        block(4, 0, 0, 'mcyukkuri:food_bowl'),
        'item replace block ~4 ~ ~0 container.0 with minecraft:apple 4',
        yk('reimu', 4, 5, 'ga_scold_b', uuid=_GA['scold_b'], label='受喝止·大胆', nutrition=45, energy=100,
           boldness=78, friendliness=20, self_control=30, lead=True, also=('ga_b3',)),
        yk('marisa', 5, 6, 'ga_scold_f', uuid=_GA['scold_f'], label='受喝止·胆小', nutrition=55, energy=100,
           boldness=28, friendliness=30, self_control=35, also=('ga_b3',)),
        # East (12): hitting leader breaks band up in pieces
        block(12, 0, 0, 'mcyukkuri:food_bowl'),
        'item replace block ~12 ~ ~0 container.0 with minecraft:apple 4',
        yk('reimu', 12, 5, 'ga_hit_b', uuid=_GA['hit_b'], label='挨打老大', nutrition=26, energy=100,
           boldness=86, friendliness=18, self_control=30, lead=True, also=('ga_b4',)),
        yk('marisa', 13, 6, 'ga_hit_f', uuid=_GA['hit_f'], label='目击跟班', nutrition=52, energy=100,
           boldness=34, friendliness=30, self_control=35, also=('ga_b4',)),
        box(-16, 0, -5, 16, 0, 12, 'minecraft:air', 'replace minecraft:short_grass'),
    ], at_spawn=[
        f'execute positioned ~-12 ~ ~10 run yukkuri scenario community {sel("ga_sealed")} {sel_all("ga_b1")} bandits',
        f'execute positioned ~-4 ~ ~10 run yukkuri scenario community {sel("ga_food")} {sel_all("ga_b2")} bandits',
        f'execute positioned ~4 ~ ~10 run yukkuri scenario community {sel("ga_scold_b")} {sel_all("ga_b3")} bandits',
        f'execute positioned ~12 ~ ~10 run yukkuri scenario community {sel("ga_hit_b")} {sel_all("ga_b4")} bandits',
    ], env=DAY, vantage=(0, 16, 180, 12), protagonists=('ga_food', 'ga_hit_f'), demo_ticks=1000,
    smoke=dict(ticks=1000, verify=_gang_answers_verify,
               commands=[
                   (1, 'yukkuri scenario tool_operator enter'),
                   (110, f'execute at {sel("ga_food")} run summon minecraft:item ~ ~0.2 ~1.2 {{Item:{{id:"minecraft:melon_slice",count:1}}}}'),
                   (220, f'yukkuri scenario owner_at {sel("ga_scold_f")} watch'),
                   (222, f'yukkuri scenario care_click {sel("ga_scold_f")} cold'),
                   (260, f'yukkuri scenario owner_at {sel("ga_hit_b")} watch'),
                   (262, f'damage {sel("ga_hit_b")} 2 minecraft:generic'),
                   (320, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[settlement\][^\n]* bandit breakup cause=(?:scold|member_hit|self_hit) choice=(?:RETREAT|FLEE)\b',
                       r'\[(?:settlement|meal)\][^\n]* (?:den raid distract|pickup) item=minecraft:melon_slice\b'],
               forbid=[r'\[body\][^\n]* invariant\b']))

# A selfish, tired owner and its sister fill a two-bed burrow. The owner (friendliness 5, self control 10: top selfish gate; energy 45 < 50)
# keeps its sister out of the burrow for 600-900 ticks (600 + 3 * (100 - friendliness) = 885) or until it has slept and woken. The owner
# itself is not part of the scene: it uses its own bed as usual. No dice: the scene is there as soon as the two are in the burrow.
# Sisters by a shared mother: the card bars only kin (Bonds.careKin), a partner's kin roster is empty.
_MONO = {name: uid('den_monopoly', name) for name in ('owner', 'mate')}
_MONO_MOTHER = uid('den_monopoly', 'mother')
add('den_monopoly', 'den', '自私又累的油占着窝，不让姐妹用', '自私又累的油占窝',
    '两张床的洞里住着一对姐妹：灵梦自私，魔理沙友善，两只都累了。灵梦开场后不久就占着窝不让进：魔理沙被挡在外面，走到洞口外两格站着等，一脸“等轮到我”的哭相，灵梦照常用自己的床，头顶显示“我的”，魔理沙对它的好感慢慢下降。'
    '约 45 秒后（或灵梦睡醒一觉）结束：两只若已经闹僵，灵梦垂泪道歉、魔理沙开心起来；否则只是“守住了窝”。',
    '约 15–60 秒；没看到可按 M 重开', [
        *_two_bed_burrow(16),
        yk('reimu', -1, -3, 'owner', uuid=_MONO['owner'], label='自私·累 精力38', nutrition=100, energy=38, friendliness=5, self_control=10,
           social_wait=0, yaw=180, lead=True, kin=kin_of(Mother=_MONO_MOTHER)),
        yk('marisa', 1, -3, 'mate', uuid=_MONO['mate'], label='姐妹·友善', nutrition=100, energy=36, friendliness=80, social_wait=0,
           yaw=180, kin=kin_of(Mother=_MONO_MOTHER)),
        home('owner', 0, -1), home('mate', 0, -1),
    ], env=DAY, spot='family', vantage=(0, 10),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读自私的灵梦', f'yukkuri status {sel("owner")} raw'), ('读姐妹', f'yukkuri status {sel("mate")} raw')],
    smoke=dict(ticks=1400, expect=[r'\[wild-event\][^\n]*event=started[^\n]*card=nest-monopoly',
                                   r'\[wild-event\][^\n]*event=ended[^\n]*card=nest-monopoly'],
               forbid=[r'\[body\][^\n]* invariant\b']))

# Cold stiffening (docs/features/wild-ecology.md, 低温僵直). A body is started with a cold backlog just under the 2400 that freezes it
# (status needs.cold_exposure) on open snow at night, where nothing warms it: the exposure then climbs for real, the body shivers as
# ever, freezes where it stands, and from then on only the temperature layer runs. The scene writes the backlog, never the freeze.
_CS_ROW = re.compile(r'\[(?P<cat>[\w-]+)\] \S+ #\d+ uuid=(?P<uuid>[0-9a-f-]{36}) t=(?P<t>\d+) dim=\S+ '
                     r'pos=(?P<pos>-?\d+, -?\d+, -?\d+) (?P<msg>[^\n]*)')
# Lines a body that decides, moves or eats prints; a stiff body prints none of them.
_CS_ACTING = ('action', 'meal', 'duty', 'habitat', 'sleep', 'social', 'family', 'home', 'needs')


def _cs_still(log, uuid, ended=True):
    """From the stiff begin to its end (a thaw or the freeze death; with ``ended`` False the body may still be stiff when the scene ends)
    the body stays on one block, starts no action and eats nothing: only the temperature layer prints for it. A problem text, or None."""
    rows = [m for m in _CS_ROW.finditer(log) if m['uuid'] == uuid]
    first = next((i for i, m in enumerate(rows) if m['cat'] == 'temperature' and m['msg'].startswith('stiff begin ')), None)
    if first is None:
        return f'{uuid} never froze stiff'
    last = next((i for i, m in enumerate(rows) if i > first and m['cat'] == 'temperature'
                 and m['msg'].startswith(('stiff end ', 'freeze death '))), None)
    if ended and last is None:
        return f'{uuid} stayed stiff to the end of the scene'
    for m in rows[first + 1:last]:
        if int(m['t']) > int(rows[first]['t']) + 2 and m['pos'] != rows[first]['pos']:
            return f'{uuid} moved while stiff: {rows[first]["pos"]} -> {m["pos"]} ({m["msg"][:60]})'
        if m['cat'] in _CS_ACTING:
            return f'{uuid} acted while stiff: [{m["cat"]}] {m["msg"][:80]}'
    return None


_cs_alone = _uuid_text('cold_stiff_stray', 'stiff_alone')
_cs_warmed = _uuid_text('cold_stiff_stray', 'stiff_warmed')


def _cs_stray_verify(log):
    """The lone body freezes stiff, stays put and dies with its window; the one by the fire freezes first, then thaws only after the fire is lit."""
    for uuid in (_cs_alone, _cs_warmed):
        problem = _cs_still(log, uuid)
        if problem:
            return problem
    lit = log.find('MCYSTIFF_LIT')
    begin = re.search(rf'\[temperature\][^\n]* uuid={_cs_warmed} [^\n]* stiff begin ', log)
    end = re.search(rf'\[temperature\][^\n]* uuid={_cs_warmed} [^\n]* stiff end reason=warmed ', log)
    if lit < 0 or not begin or not end:
        return 'missing the fire-lit marker, or the warmed body never froze or never thawed'
    if not begin.start() < lit < end.start():
        return 'the body by the fire must freeze before the fire is lit and thaw only after it'
    return None


add('cold_stiff_stray', 'forage', '流浪：雪夜冻僵，无人管冻死，点火的解冻', '流浪：雪夜冻僵',
    '雪夜里两只成年灵梦都快冻僵了，几秒后各自发抖，随即闭眼定住不动。左边那只孤零零的，约一分钟后冻死，留下冻死的遗体；右边那只等你来救：走到它身边放一堆篝火，用打火石点燃，几十秒内它解冻，继续发抖找暖。'
    '用望远镜看状态卡，写着“低温僵直，剩余约 N 秒”，点火后改为“回暖中”。冻僵时喂食、摸、开照护菜单都会被拒，提示“它冻僵了”。',
    '约 6 秒后冻僵，约 1 分钟内冻死或解冻', [
        'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains',
        street_stray('cold_stiff_stray', 'reimu', -8, 3, 'stiff_alone', nutrition=60, energy=70, rest_wait=0, yaw=180,
                     label='孤零零灵梦', lead=True),
        set_status('stiff_alone', 'needs.cold_exposure', 2250),
        street_stray('cold_stiff_stray', 'reimu', 8, 3, 'stiff_warmed', nutrition=60, energy=70, rest_wait=0, yaw=180,
                     label='火边灵梦'),
        set_status('stiff_warmed', 'needs.cold_exposure', 2250),
    ], give=['minecraft:campfire', 'minecraft:flint_and_steel', 'minecraft:spyglass'], env={'time': 'night'}, spot='street', vantage=(0, 13, 180, 12),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读孤零零灵梦', f'yukkuri status {sel("stiff_alone")} raw'), ('读火边灵梦', f'yukkuri status {sel("stiff_warmed")} raw')],
    smoke=dict(ticks=1900,
               # Leave a full block clear of the frozen body. At two blocks the weaker heat needs a longer thaw.
               commands=[(360, f'execute at {sel("stiff_warmed")} run setblock ~2 ~ ~ minecraft:campfire[lit=true]'),
                         (361, f'execute at {sel("stiff_warmed")} if block ~2 ~ ~ minecraft:campfire[lit=true] run say MCYSTIFF_LIT')],
               readout=[f'yukkuri status {sel("stiff_alone")} raw', f'yukkuri status {sel("stiff_warmed")} raw'],
               allow_fate=[dict(kind='death', who=f'uuid={_cs_alone} ', match=r'cause=freeze\b',
                                why='nothing warms the lone body: its stiff window runs out and the cold kills it')],
               forbid=[rf'\[temperature\][^\n]* uuid={_cs_warmed} [^\n]* freeze death', rf'\[body\][^\n]* uuid={_cs_warmed} [^\n]* death settled',
                       rf'\[temperature\][^\n]* uuid={_cs_alone} [^\n]* stiff end', r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[temperature\][^\n]* uuid={_cs_alone} [^\n]* stiff begin ',
                       rf'\[choreo\][^\n]* uuid={_cs_alone} [^\n]* beat=stiff_enter face=frozen line=none',
                       rf'\[temperature\][^\n]* uuid={_cs_alone} [^\n]* freeze death reason=window_spent stiff=true ',
                       rf'\[body\][^\n]* uuid={_cs_alone} [^\n]* death settled into remains; cause=freeze [^\n]*category=frozen',
                       rf'\[temperature\][^\n]* uuid={_cs_warmed} [^\n]* stiff begin ',
                       rf'\[choreo\][^\n]* uuid={_cs_warmed} [^\n]* beat=stiff_enter face=frozen line=none',
                       rf'\[temperature\][^\n]* uuid={_cs_warmed} [^\n]* stiff end reason=warmed ',
                       r'MCYSTIFF_LIT'],
               verify=_cs_stray_verify))

# The reload check unloads the field and loads it back: a stiff body must keep its stiffness and its window across it, and still run
# its window out afterwards (a body whose stiffness the load cleared would walk off and never die of the cold).
_cs_reload = _uuid_text('cold_stiff_reload', 'stiff_reload')
add('cold_stiff_reload', 'forage', '流浪：冻僵后存档重载，仍僵着', '流浪：冻僵后重载',
    '雪夜里一只成年灵梦快冻僵了，几秒后定住不动。可以退出世界再进来：它仍僵在原地，用望远镜看状态卡，剩余秒数接着走，走完后冻死。',
    '约 6 秒后冻僵，之后一分钟左右冻死', [
        'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains',
        street_stray('cold_stiff_reload', 'reimu', 0, 3, 'stiff_reload', nutrition=60, energy=70, rest_wait=0, yaw=180,
                     label='冻僵灵梦', lead=True),
        set_status('stiff_reload', 'needs.cold_exposure', 2250),
    ], give=['minecraft:spyglass'], env={'time': 'night'}, spot='street', vantage=(0, 9, 180, 15),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读冻僵灵梦', f'yukkuri status {sel("stiff_reload")} raw')],
    smoke=dict(ticks=2400, reload=(400, sel('stiff_reload')), reload_paths=('YukkuriLife.Temperature.Stiff', 'YukkuriLife.Temperature.StiffMax', 'YukkuriLife.Temperature.ColdExposure'),
               readout=[f'yukkuri status {sel("stiff_reload")} raw'],
               allow_fate=[dict(kind='death', who=f'uuid={_cs_reload} ', match=r'cause=freeze\b',
                                why='the reloaded body keeps its window and the cold kills it when it runs out')],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[temperature\][^\n]* uuid={_cs_reload} [^\n]* stiff begin ',
                       rf'\[temperature\][^\n]* uuid={_cs_reload} [^\n]* freeze death reason=window_spent stiff=true '],
               verify=lambda log: _cs_still(log, _cs_reload)))

# Negatives: a body by a lit fire is never frozen however much cold it carries; a stiff body stays on its block and starts nothing,
# and is still stiff when the scene ends. (The refusal of a player's hand, food and care menu sits on the interaction event, which no scenario command raises.)
_cs_fire = _uuid_text('cold_stiff_negative', 'stiff_fire')
_cs_hungry = _uuid_text('cold_stiff_negative', 'stiff_hungry')


def _cs_negative_verify(log):
    if re.search(rf'\[temperature\][^\n]* uuid={_cs_fire} [^\n]* stiff begin ', log):
        return 'the body beside the lit fire froze stiff'
    return _cs_still(log, _cs_hungry, ended=False)


add('cold_stiff_negative', 'forage', '流浪：暖处不冻僵，冻僵的不动不进食', '流浪：暖处与冻僵对照',
    '雪夜里两只成年灵梦都快冻僵了。右边那只身旁点着篝火，一直不会冻僵。左边那只在空地上，约 6 秒后冻僵，之后不动、不说话，也不进食。',
    '开场约 6 秒后冻僵，之后看 15 秒', [
        'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains',
        block(9, 0, 3, 'minecraft:campfire[lit=true]'),
        street_stray('cold_stiff_negative', 'reimu', 8, 3, 'stiff_fire', nutrition=60, energy=70, rest_wait=0, yaw=180,
                     label='火边灵梦'),
        set_status('stiff_fire', 'needs.cold_exposure', 2300),
        street_stray('cold_stiff_negative', 'reimu', -8, 3, 'stiff_hungry', nutrition=45, energy=70, rest_wait=0, yaw=180,
                     label='冻僵灵梦', lead=True),
        set_status('stiff_hungry', 'needs.cold_exposure', 2250),
    ], give=['minecraft:spyglass'], env={'time': 'night'}, spot='street', vantage=(0, 13, 180, 12),
    note='待验证：新场景，尚未在游戏里实测。', protagonists=['stiff_hungry', 'stiff_fire'],
    reads=[('读火边灵梦', f'yukkuri status {sel("stiff_fire")} raw'), ('读冻僵灵梦', f'yukkuri status {sel("stiff_hungry")} raw')],
    smoke=dict(ticks=900,
               readout=[f'yukkuri status {sel("stiff_fire")} raw', f'yukkuri status {sel("stiff_hungry")} raw'],
               forbid=[rf'\[temperature\][^\n]* uuid={_cs_fire} [^\n]* stiff begin ', rf'\[meal\][^\n]* uuid={_cs_hungry} ',
                       rf'\[temperature\][^\n]* uuid={_cs_hungry} [^\n]* (?:stiff end|freeze death)',
                       r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[temperature\][^\n]* uuid={_cs_hungry} [^\n]* stiff begin '],
               verify=_cs_negative_verify))


# ---- Cold stiffening P3: a body frozen stiff is lifted in the basket or chiselled to pieces (docs/features/wild-ecology.md, 低温僵直). ----
# Every body is started with a cold backlog just under the 2400 that freezes it (as in cold_stiff_stray); the player's part is a real
# swing (`scenario chisel` raises the AttackEntityEvent through Player#attack) or the real basket click, once the bodies are stiff.
# The same 41 x 16 x 38 field as the first three scenes: fillbiome refuses more than 32768 blocks and the scene would stay temperate.
_CS_FIELD = 'fillbiome ~-20 56 ~-18 ~20 71 ~19 minecraft:snowy_plains'
_CS_HITS = 'yukkuri scenario chisel'


def _cs_swings(name, tool, first, count, gap):
    return [(first + i * gap, f'{_CS_HITS} {sel(name)} {tool}') for i in range(count)]


def _cs_shattered(log, uuid):
    """The shell broke: a shatter line, a death without remains, and not one accepted blow on the body (the swings did no damage)."""
    for pattern, what in ((rf'\[temperature\][^\n]* uuid={uuid} [^\n]* chisel shatter ', 'a chisel shatter line'),
                          (rf'\[body\][^\n]* uuid={uuid} [^\n]* death settled without remains; cause=player ', 'a death without remains by the player')):
        if not re.search(pattern, log):
            return f'{uuid}: missing {what}'
    if re.search(rf'\[body\][^\n]* uuid={uuid} [^\n]* death settled into remains', log):
        return f'{uuid}: left remains'
    if re.search(rf'\[body\][^\n]* uuid={uuid} [^\n]* accepted damage cause=player', log):
        return f'{uuid}: a swing did health damage'
    return None


_cm_pick = _uuid_text('cold_stiff_mined', 'mine_pick')
_cm_hand = _uuid_text('cold_stiff_mined', 'mine_hand')
_cm_sword = _uuid_text('cold_stiff_mined', 'mine_sword')
_cm_junk = _uuid_text('cold_stiff_mined', 'mine_junk')


def _cs_mined_verify(log):
    for uuid in (_cm_pick, _cm_hand, _cm_junk):
        problem = _cs_shattered(log, uuid)
        if problem:
            return problem
    # Swing counts are read from the hits themselves: the pickaxe never breaks a shell in fewer than three, a bare hand needs nine.
    for uuid, swings in ((_cm_pick, 3), (_cm_junk, 3), (_cm_hand, 9)):
        hits = re.findall(rf'\[temperature\][^\n]* uuid={uuid} [^\n]* chisel hit ', log)
        if len(hits) != swings:
            return f'{uuid}: {len(hits)} chisel swings, expected {swings}'
    # The sword body is cracked, then mends with no further swing, and is still stiff when the scene ends.
    if not re.search(rf'\[temperature\][^\n]* uuid={_cm_sword} [^\n]* chisel hit [^\n]*crack=1 ', log):
        return 'the sword body never showed a first crack'
    if not re.search(rf'\[temperature\][^\n]* uuid={_cm_sword} [^\n]* chisel mended progress=[^\n]* crack=0\b', log):
        return 'the idle cracks of the sword body never mended'
    if re.search(rf'\[(?:temperature|body)\][^\n]* uuid={_cm_sword} [^\n]* (?:chisel shatter|death settled)', log):
        return 'the sword body died'
    return _cs_still(log, _cm_sword, ended=False)


add('cold_stiff_mined', 'forage', '流浪：冻僵的被镐、拳、剑凿，镐三下碎，空手九下碎', '流浪：凿冻僵的',
    '雪夜里四只成年灵梦约 6 秒后冻成冰块。冻僵的可以凿：铁镐三下就碎；空手九下，每两三下多一级裂纹（冰屑与玻璃声）；铁剑两下只裂一级，停手 5 秒后裂纹自己退回去。'
    '最右一只戴着垃圾头饰，凿碎时头饰掉在原处。碎裂的直接死，没有遗体；创造模式一下就碎。',
    '约 6 秒冻僵，之后随你凿', [
        _CS_FIELD,
        street_stray('cold_stiff_mined', 'reimu', -12, 3, 'mine_pick', nutrition=60, energy=70, rest_wait=0, yaw=180, label='挨镐灵梦', lead=True),
        set_status('mine_pick', 'needs.cold_exposure', 2250),
        street_stray('cold_stiff_mined', 'reimu', -6, 3, 'mine_hand', nutrition=60, energy=70, rest_wait=0, yaw=180, label='挨拳灵梦'),
        set_status('mine_hand', 'needs.cold_exposure', 2250),
        street_stray('cold_stiff_mined', 'reimu', 0, 3, 'mine_sword', nutrition=60, energy=70, rest_wait=0, yaw=180, label='挨剑灵梦'),
        set_status('mine_sword', 'needs.cold_exposure', 2250),
        street_stray('cold_stiff_mined', 'reimu', 6, 3, 'mine_junk', nutrition=60, energy=70, rest_wait=0, yaw=180, accessory=False,
                     label='戴垃圾头饰灵梦'),
        f'data merge entity {sel("mine_junk")} {{YukkuriLife:{{HatCustody:{{State:"LOST",JunkHeadwear:"paper_box"}}}}}}',
        set_status('mine_junk', 'needs.cold_exposure', 2250),
    ], give=['minecraft:spyglass', 'minecraft:iron_pickaxe', 'minecraft:iron_sword'], env={'time': 'night'}, spot='street', vantage=(-3, 14, 180, 15),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in
           (('mine_pick', '挨镐灵梦'), ('mine_hand', '挨拳灵梦'), ('mine_sword', '挨剑灵梦'), ('mine_junk', '戴垃圾头饰灵梦'))],
    smoke=dict(ticks=900,
               commands=[*_cs_swings('mine_pick', 'iron_pickaxe', 330, 3, 15), *_cs_swings('mine_junk', 'iron_pickaxe', 340, 3, 15),
                         *_cs_swings('mine_hand', 'hand', 330, 9, 12), *_cs_swings('mine_sword', 'iron_sword', 330, 2, 15)],
               readout=[f'yukkuri status {sel("mine_sword")} raw'],
               allow_fate=[dict(kind='death', who=f'uuid={uuid} ', match=r'cause=player\b',
                                why='the player chiselled the stiff body to pieces: the real result of the scene')
                           for uuid in (_cm_pick, _cm_hand, _cm_junk)],
               forbid=[r'\[body\][^\n]* invariant\b', rf'\[temperature\][^\n]* uuid={_cm_sword} [^\n]* freeze death',
                       r'\[scenario\][^\n]* action=chisel [^\n]*stiff=false'],
               expect=[*(rf'\[temperature\][^\n]* uuid={uuid} [^\n]* stiff begin ' for uuid in (_cm_pick, _cm_hand, _cm_sword, _cm_junk)),
                       rf'\[choreo\][^\n]* uuid={_cm_hand} [^\n]* beat=chisel_crack_1 face=frozen line=none',
                       rf'\[choreo\][^\n]* uuid={_cm_hand} [^\n]* beat=chisel_crack_2 face=frozen line=none',
                       rf'\[choreo\][^\n]* uuid={_cm_hand} [^\n]* beat=chisel_crack_3 face=frozen line=none',
                       rf'\[choreo\][^\n]* uuid={_cm_pick} [^\n]* beat=chisel_shatter face=frozen line=none',
                       rf'\[headwear\][^\n]* uuid={_cm_junk} [^\n]* junk death transfer item=\S*junk_headwear destination=world'],
               verify=_cs_mined_verify))

# Kin witness: the mate beside a fire sees the break and grieves; the mate far away does not (the scene reads that, not a wait for its search to end).
_cw_seen = _uuid_text('cold_stiff_witness', 'witness_body')
_cw_mate = _uuid_text('cold_stiff_witness', 'witness_mate')
_cw_far = _uuid_text('cold_stiff_witness', 'far_body')
_cw_far_mate = _uuid_text('cold_stiff_witness', 'far_mate')
_cw_seen_id, _cw_mate_id = uid('cold_stiff_witness', 'witness_body'), uid('cold_stiff_witness', 'witness_mate')
_cw_far_id, _cw_far_mate_id = uid('cold_stiff_witness', 'far_body'), uid('cold_stiff_witness', 'far_mate')


def _cs_witness_verify(log):
    for uuid in (_cw_seen, _cw_far):
        problem = _cs_shattered(log, uuid)
        if problem:
            return problem
    if not re.search(rf'\[family\][^\n]* uuid={_cw_mate} [^\n]* witnessed kin death dead={_cw_seen} ', log):
        return 'the mate beside the fire did not witness the break'
    if re.search(rf'\[family\][^\n]* uuid={_cw_far_mate} [^\n]* witnessed kin death', log):
        return 'the mate out of sight grieved at a death it did not see'
    for uuid in (_cw_mate, _cw_far_mate):
        if re.search(rf'\[temperature\][^\n]* uuid={uuid} [^\n]* stiff begin ', log):
            return f'{uuid}: the warm mate froze stiff'
    return None


add('cold_stiff_witness', 'forage', '流浪：伴侣眼前冻僵的被凿碎，伴侣悲痛；远处的不知道', '流浪：凿碎时伴侣在场与不在场',
    '雪夜里约 6 秒后左右两只灵梦冻僵。左边那只旁边六格外的篝火边是它的伴侣魔理沙；右边那只的伴侣在十五格外自己的篝火边。用铁镐把两只都凿碎：左边的伴侣亲眼看到，悲痛并防着你；'
    '右边的伴侣没看见，不会悲痛。',
    '约 6 秒冻僵，凿碎后看 20 秒', [
        _CS_FIELD,
        block(-2, 0, 3, 'minecraft:campfire[lit=true]'),
        block(14, 0, -13, 'minecraft:campfire[lit=true]'),
        yk('reimu', -8, 3, 'witness_body', uuid=_cw_seen_id, yaw=180, nutrition=60, energy=70, rest_wait=0, lead=True, label='西边冻僵灵梦',
           kin=f'Partner:{uuid_nbt(_cw_mate_id)}'),
        # Just under the line: the body near a fire would otherwise walk toward it and freeze late, after the swings (it must be stiff first).
        set_status('witness_body', 'needs.cold_exposure', 2390),
        yk('marisa', -3, 3, 'witness_mate', uuid=_cw_mate_id, yaw=90, nutrition=80, energy=100, rest_wait=2400, label='西边伴侣',
           kin=f'Partner:{uuid_nbt(_cw_seen_id)}'),
        yk('reimu', 14, 3, 'far_body', uuid=_cw_far_id, yaw=180, nutrition=60, energy=70, rest_wait=0, label='东边冻僵灵梦',
           kin=f'Partner:{uuid_nbt(_cw_far_mate_id)}'),
        set_status('far_body', 'needs.cold_exposure', 2390),
        yk('marisa', 14, -12, 'far_mate', uuid=_cw_far_mate_id, yaw=0, nutrition=80, energy=100, rest_wait=2400, label='东边伴侣',
           kin=f'Partner:{uuid_nbt(_cw_far_id)}'),
    ], give=['minecraft:spyglass', 'minecraft:iron_pickaxe'], env={'time': 'night'}, spot='street', vantage=(3, 16, 180, 15),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in
           (('witness_body', '西边冻僵灵梦'), ('witness_mate', '西边伴侣'), ('far_body', '东边冻僵灵梦'), ('far_mate', '东边伴侣'))],
    smoke=dict(ticks=900,
               commands=[*_cs_swings('witness_body', 'iron_pickaxe', 330, 3, 15), *_cs_swings('far_body', 'iron_pickaxe', 335, 3, 15)],
               readout=[f'yukkuri status {sel("witness_mate")} raw', f'yukkuri status {sel("far_mate")} raw'],
               allow_fate=[dict(kind='death', who=f'uuid={uuid} ', match=r'cause=player\b',
                                why='the player chiselled the stiff body to pieces: the real result of the scene')
                           for uuid in (_cw_seen, _cw_far)],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[scenario\][^\n]* action=chisel [^\n]*stiff=false',
                       rf'\[emotion\][^\n]* uuid={_cw_far_mate} [^\n]* course begun kind=grief'],
               expect=[rf'\[temperature\][^\n]* uuid={_cw_seen} [^\n]* stiff begin ', rf'\[temperature\][^\n]* uuid={_cw_far} [^\n]* stiff begin ',
                       rf'\[family\][^\n]* uuid={_cw_mate} [^\n]* witnessed kin death dead={_cw_seen} ',
                       rf'\[threat\][^\n]* uuid={_cw_mate} [^\n]* response started source=',
                       rf'\[emotion\][^\n]* uuid={_cw_mate} [^\n]* course begun kind=grief [^\n]*about={_cw_seen}'],
               verify=_cs_witness_verify))

# The basket lifts a stiff body like one out cold and sets it down beside a lit fire, where it thaws; the same body is first refused a flame
# to be set down in. A stiff body left ~13 blocks from the same fire (outside both its warmth reach and cold-seek search) stays stiff.
_cf_lift = _uuid_text('cold_stiff_rewarm_fire', 'lift_body')
_cf_left = _uuid_text('cold_stiff_rewarm_fire', 'left_body')


def _cs_rewarm_verify(log):
    begin = re.search(rf'\[temperature\][^\n]* uuid={_cf_lift} [^\n]* stiff begin ', log)
    lift = re.search(rf'\[carrier\][^\n]* action=capture result=committed target={_cf_lift} [^\n]*admission=UNCONSCIOUS stiff=true', log)
    refused = re.search(r'\[transport\][^\n]* action=release result=refused [^\n]*reason=fire', log)
    released = re.search(rf'\[transport\][^\n]* uuid={_cf_lift} [^\n]* action=release result=committed ', log)
    thawed = re.search(rf'\[temperature\][^\n]* uuid={_cf_lift} [^\n]* stiff end reason=warmed ', log)
    if not (begin and lift and refused and released and thawed):
        return f'missing a step: begin={bool(begin)} lift={bool(lift)} fire refusal={bool(refused)} release={bool(released)} thaw={bool(thawed)}'
    if not begin.start() < lift.start() < refused.start() < released.start() < thawed.start():
        return 'the steps are out of order (freeze, lift, refused flame, release, thaw)'
    if re.search(rf'\[(?:choreo|speech)\][^\n]* uuid={_cf_lift} [^\n]*(?:basket_out|basket_exit|basket_enter|request_thanks)', log):
        return 'the lifted stiff body performed a basket reaction'
    return _cs_still(log, _cf_left, ended=False)


add('cold_stiff_rewarm_fire', 'forage', '流浪：篮子端起冻僵的放到篝火边解冻，不放进火里，留在冷处的仍僵', '流浪：端到火边解冻',
    '雪夜里两只成年灵梦都快冻僵了，约 6 秒后冻成冰块。正前方点着一堆篝火，左边那只离火很远：用运输篮把它端起来（它不跳进篮子、不笑、不道谢），先试着放进左前方单独烧着的那格火里（放不进去，它还在篮里），再放到篝火边：'
    '它先还僵着，十来秒后冰壳化开，抖着缓过来。右边那只离火较远，留在原处一直僵着。',
    '开场约 6 秒冻僵，端起放下在约 6 秒后，之后看半分钟', [
        _CS_FIELD,
        block(0, 0, 8, 'minecraft:campfire[lit=true]'),
        block(-16, -1, 12, 'minecraft:netherrack'),
        block(-16, 0, 12, 'minecraft:fire'),
        street_stray('cold_stiff_rewarm_fire', 'reimu', -10, 3, 'lift_body', nutrition=60, energy=70, rest_wait=0, yaw=180, label='被端起的灵梦', lead=True),
        set_status('lift_body', 'needs.cold_exposure', 2250),
        street_stray('cold_stiff_rewarm_fire', 'reimu', 12, 14, 'left_body', nutrition=60, energy=70, rest_wait=0, yaw=180, label='留在冷处的灵梦'),
        set_status('left_body', 'needs.cold_exposure', 2250),
    ], give=['minecraft:spyglass', 'mcyukkuri:yukkuri_carrier'], env={'time': 'night'}, spot='street', vantage=(-3, 19, 195, 15),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读被端起的灵梦', f'yukkuri status {sel("lift_body")} raw'), ('读留在冷处的灵梦', f'yukkuri status {sel("left_body")} raw')],
    smoke=dict(ticks=1300,
               commands=[(300, 'yukkuri scenario basket plain'), (330, f'yukkuri scenario basket capture {sel("lift_body")}'),
                         (345, 'yukkuri scenario basket release ~-16 ~-1 ~12'), (360, 'yukkuri scenario basket release ~1 ~-1 ~8')],
               readout=[f'yukkuri status {sel("lift_body")} raw', f'yukkuri status {sel("left_body")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b', rf'\[temperature\][^\n]* uuid={_cf_left} [^\n]* (?:stiff end|freeze death)',
                       rf'\[temperature\][^\n]* uuid={_cf_lift} [^\n]* freeze death'],
               expect=[rf'\[temperature\][^\n]* uuid={_cf_lift} [^\n]* stiff begin ', rf'\[temperature\][^\n]* uuid={_cf_left} [^\n]* stiff begin ',
                       rf'\[temperature\][^\n]* uuid={_cf_lift} [^\n]* stiff end reason=warmed ',
                       rf'\[choreo\][^\n]* uuid={_cf_lift} [^\n]* beat=stiff_lift face=frozen line=none'],
               verify=_cs_rewarm_verify))

# Conditions-only rescue: a frozen child, a kind adult stranger, a cold adult stranger, and a sibling too small to carry.
_cr_mom_id = uid('cold_stiff_rescue', 'mom')
_cr_child = _uuid_text('cold_stiff_rescue', 'frozen_child')
_cr_sib = _uuid_text('cold_stiff_rescue', 'small_sibling')
_cr_kind = _uuid_text('cold_stiff_rescue', 'kind_stranger')
_cr_cold = _uuid_text('cold_stiff_rescue', 'cold_stranger')


def _cs_rescue_verify(log):
    stiff = re.search(rf'\[temperature\][^\n]* uuid={_cr_child} [^\n]* stiff begin ', log)
    kind_go = re.search(rf'\[cold_rescue\][^\n]* uuid={_cr_kind} [^\n]* rescue begin child={_cr_child} ', log)
    cold_go = re.search(rf'\[cold_rescue\][^\n]* uuid={_cr_cold} [^\n]* rescue begin child={_cr_child} ', log)
    pickup = re.search(rf'\[family\][^\n]* uuid={_cr_kind} [^\n]* carry pickup [^\n]*purpose=RESCUE_COLD child={_cr_child} ', log)
    warmed = re.search(rf'\[temperature\][^\n]* uuid={_cr_child} [^\n]* stiff end reason=warmed ', log)
    if cold_go:
        return 'the cold stranger started rescuing the frozen child'
    if not (stiff and kind_go):
        return f'missing core step: stiff={bool(stiff)} kind_go={bool(kind_go)} pickup={bool(pickup)} warmed={bool(warmed)}'
    if not (pickup and warmed):
        return f'rescue did not finish warming: pickup={bool(pickup)} warmed={bool(warmed)}'
    return None


add('cold_stiff_rescue', 'forage', '流浪：冻僵的孩子，善良陌生人去救，冷漠陌生人不救，小兄妹太小不会搬', '流浪：谁来救冻僵的孩子',
    '雪夜里一只赤油冻僵在篝火外，旁边有一只搬不动它的子油兄妹、一只善良的陌生魔理沙成油，和一只冷漠的陌生爱丽丝成油。'
    '全程只给初始条件：子油会求救，善良的陌生人权衡后抱起孩子送到火边解冻，冷漠的不去救。',
    '约 6 秒冻僵，之后自然发生救援与解冻', [
        _CS_FIELD,
        block(0, 0, -5, 'minecraft:campfire[lit=true]'),
        yk('reimu', 0, 2, 'frozen_child', uuid=uid('cold_stiff_rescue', 'frozen_child'), stage='baby',
           nutrition=60, energy=80, rest_wait=2400, yaw=180, label='冻僵赤油', lead=True,
           kin=f'Mother:{uuid_nbt(_cr_mom_id)}'),
        set_status('frozen_child', 'needs.cold_exposure', 2390),
        yk('reimu', -2, 2, 'small_sibling', uuid=uid('cold_stiff_rescue', 'small_sibling'), stage='child',
           nutrition=75, energy=95, rest_wait=2400, friendliness=85, attachment=85, boldness=65, yaw=-90, label='子油兄妹',
           kin=f'Mother:{uuid_nbt(_cr_mom_id)}'),
        yk('marisa', -7, 1, 'kind_stranger', uuid=uid('cold_stiff_rescue', 'kind_stranger'), stage='adult',
           nutrition=80, energy=95, rest_wait=2400, friendliness=95, attachment=75, boldness=65, yaw=-90, label='善良陌生魔理沙'),
        yk('alice', 7, 1, 'cold_stranger', uuid=uid('cold_stiff_rescue', 'cold_stranger'), stage='adult',
           nutrition=80, energy=95, rest_wait=2400, friendliness=10, attachment=10, boldness=40, yaw=90, label='冷漠陌生爱丽丝'),
    ], give=['minecraft:spyglass'], env={'time': 'night'}, spot='street', vantage=(0, 14, 180, 20),
    note='待验证：新场景（条件驱动），需三组种子实测。',
    reads=[('读冻僵赤油', f'yukkuri status {sel("frozen_child")} raw'),
           ('读子油兄妹', f'yukkuri status {sel("small_sibling")} raw'),
           ('读善良陌生魔理沙', f'yukkuri status {sel("kind_stranger")} raw'),
           ('读冷漠陌生爱丽丝', f'yukkuri status {sel("cold_stranger")} raw')],
    smoke=dict(ticks=1600,
               readout=[f'yukkuri status {sel("frozen_child")} raw', f'yukkuri status {sel("kind_stranger")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b', rf'\[temperature\][^\n]* uuid={_cr_child} [^\n]* freeze death'],
               expect=[rf'\[temperature\][^\n]* uuid={_cr_child} [^\n]* stiff begin ',
                       rf'\[cold_rescue\][^\n]* uuid={_cr_kind} [^\n]* rescue begin child={_cr_child} ',
                       rf'\[temperature\][^\n]* uuid={_cr_child} [^\n]* stiff end reason=warmed '],
               verify=_cs_rescue_verify))

# Scripted player answering a small sibling's call for help: carry frozen child in basket to fire, caller follows and is relieved.
_cp_mom_id = uid('cold_stiff_call_player', 'mom')
_cp_child = _uuid_text('cold_stiff_call_player', 'p_child')
_cp_sib = _uuid_text('cold_stiff_call_player', 'p_sibling')


def _cs_call_player_verify(log):
    stiff = re.search(rf'\[temperature\][^\n]* uuid={_cp_child} [^\n]* stiff begin ', log)
    called = re.search(rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* call begin child={_cp_child} reason=stage ', log)
    spoke = re.search(rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* call speak child={_cp_child} ', log)
    carried = re.search(rf'\[carrier\][^\n]* action=capture result=committed target={_cp_child} [^\n]*stiff=true', log)
    follow = re.search(rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* caller follows player [^\n]*child={_cp_child}', log)
    warmed = re.search(rf'\[temperature\][^\n]* uuid={_cp_child} [^\n]* stiff end reason=warmed ', log)
    relieved = re.search(rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* end [^\n]*child={_cp_child} [^\n]*result=helped(?:_by_player)?\b', log)
    if not (stiff and called and spoke and carried and follow and warmed and relieved):
        return (f'missing step: stiff={bool(stiff)} called={bool(called)} spoke={bool(spoke)} '
                f'carried={bool(carried)} follow={bool(follow)} warmed={bool(warmed)} relieved={bool(relieved)}')
    return None


add('cold_stiff_call_player', 'forage', '流浪：小兄妹向玩家求救，玩家用篮子抱孩子到火边，它跟着并安心', '流浪：向玩家求救并获救',
    '雪夜里一只赤油冻僵在篝火外，旁边搬不动它的子油兄妹会跑向你、转向你呼救、往孩子方向跑几步再回头等你。'
    '用运输篮端起赤油放到篝火边，子油会跟过来并在孩子回暖后安心。',
    '约 6 秒冻僵后子油求救，端到火边后解冻安心', [
        _CS_FIELD,
        block(0, 0, -6, 'minecraft:campfire[lit=true]'),
        yk('reimu', 0, 2, 'p_child', uuid=uid('cold_stiff_call_player', 'p_child'), stage='baby',
           nutrition=60, energy=80, rest_wait=2400, yaw=180, label='冻僵赤油', lead=True,
           kin=f'Mother:{uuid_nbt(_cp_mom_id)}'),
        set_status('p_child', 'needs.cold_exposure', 2390),
        yk('reimu', -2, 2, 'p_sibling', uuid=uid('cold_stiff_call_player', 'p_sibling'), stage='child',
           nutrition=75, energy=95, rest_wait=2400, friendliness=85, attachment=85, boldness=65, yaw=0, label='求救子油',
           kin=f'Mother:{uuid_nbt(_cp_mom_id)}'),
    ], give=['minecraft:spyglass', 'mcyukkuri:yukkuri_carrier'], env={'time': 'night'}, spot='street', vantage=(0, 12, 180, 18),
    note='待验证：新场景（脚本玩家呼救），尚未在游戏里实测。',
    reads=[('读冻僵赤油', f'yukkuri status {sel("p_child")} raw'),
           ('读求救子油', f'yukkuri status {sel("p_sibling")} raw')],
    smoke=dict(ticks=1500,
               commands=[(5, 'execute positioned ~-3 ~ ~5 run yukkuri scenario tool_operator enter'),
                         (6, 'yukkuri scenario tool_operator give "mcyukkuri:yukkuri_carrier"'),
                         (300, f'execute at {sel("p_child")} positioned ~0 ~ ~1 run yukkuri scenario tool_operator move'),
                         (305, f'yukkuri scenario tool_operator use_on {sel("p_child")}'),
                         (380, 'execute positioned ~1 ~ ~-5 run yukkuri scenario tool_operator move'),
                         (385, 'yukkuri scenario tool_operator release ~1 ~-1 ~-6'),
                         (900, 'yukkuri scenario tool_operator leave')],
               readout=[f'yukkuri status {sel("p_child")} raw', f'yukkuri status {sel("p_sibling")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b', rf'\[temperature\][^\n]* uuid={_cp_child} [^\n]* freeze death'],
               expect=[rf'\[temperature\][^\n]* uuid={_cp_child} [^\n]* stiff begin ',
                       rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* call begin child={_cp_child} reason=stage ',
                       rf'\[cold_rescue\][^\n]* uuid={_cp_sib} [^\n]* caller follows player ',
                       rf'\[temperature\][^\n]* uuid={_cp_child} [^\n]* stiff end reason=warmed '],
               verify=_cs_call_player_verify))

# Hungry stray on a bare stone terrace enclosed by tall stone walls, separated from food on the far bank by a 2-block shallow water strip.
# Proves EgressGoal plans a multi-step shallow route via WadeAcross, actually crosses to the dry far bank, and does not stall in water.
_ew_wader = _uuid_text('egress_wade', 'wader')


def _ew_wade_verify(log):
    start = re.search(rf'\[egress\][^\n]* uuid={_ew_wader} [^\n]* wading across edge=BlockPos\{{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}} far=BlockPos\{{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}} steps=(\d+)', log)
    done = re.search(rf'\[egress\][^\n]* uuid={_ew_wader} [^\n]* waded across from=BlockPos\{{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}} to=BlockPos\{{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}} steps=(\d+) leftAnchor=(\w+)', log)
    if not (start and done):
        return f'expected full shallow crossing: start={bool(start)} done={bool(done)}'
    sx, fx = int(done[1]), int(done[4])
    if fx - sx < 3:
        return f'did not cross to far bank (from x={sx} to x={fx})'
    if done[8] != 'true':
        return f'expected leftAnchor=true after crossing (got {done[8]})'
    return None


add('egress_wade', 'forage', '受困涉水：饿油沿两格浅水走到对岸找吃的', '受困涉水：过浅水到对岸',
    '石墙围住的裸地里没有任何食物，东边隔着两格宽、一格深的浅水带，对岸长着蒲公英和甜浆果。饿灵梦无路可绕也挖不动石墙，'
    '等待片刻后会沿浅水一步步趟过、爬上对岸并去找吃的（若遇深水或湿透超限会折返）。',
    '约 8–15 秒后开始趟水过岸，之后观察它爬上对岸觅食', [
        'fill ~-5 ~-2 ~-4 ~5 ~-2 ~4 minecraft:stone',
        'fill ~-5 ~-1 ~-4 ~-1 ~-1 ~4 minecraft:stone',
        'fill ~2 ~-1 ~-4 ~5 ~-1 ~4 minecraft:grass_block',
        'fill ~0 ~-1 ~-4 ~1 ~-1 ~4 minecraft:water',
        'fill ~-4 ~0 ~-3 ~4 ~3 ~3 minecraft:air',
        'fill ~-5 ~0 ~-4 ~5 ~3 ~-4 minecraft:stone',
        'fill ~-5 ~0 ~4 ~5 ~3 ~4 minecraft:stone',
        'fill ~-5 ~0 ~-4 ~-5 ~3 ~4 minecraft:stone',
        'fill ~5 ~0 ~-4 ~5 ~3 ~4 minecraft:stone',
        block(3, 0, -1, 'minecraft:dandelion'),
        block(3, 0, 0, 'minecraft:sweet_berry_bush[age=3]'),
        block(3, 0, 1, 'minecraft:dandelion'),
        block(4, 0, 0, 'minecraft:dandelion'),
        yk('reimu', -2, 0, 'wader', uuid=uid('egress_wade', 'wader'), nutrition=12, energy=90, rest_wait=0, yaw=-90, label='涉水灵梦', lead=True),
    ], spot='street', vantage=(-1, 14, 180, 30),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读涉水灵梦', f'yukkuri status {sel("wader")} raw')],
    smoke=dict(ticks=1000,
               readout=[f'yukkuri status {sel("wader")} raw'],
               forbid=[r'\[body\][^\n]* death settled ', r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[egress\][^\n]* uuid={_ew_wader} [^\n]* wading across ',
                       rf'\[egress\][^\n]* uuid={_ew_wader} [^\n]* waded across ',
                       rf'\[meal\][^\n]* uuid={_ew_wader} '],
               verify=_ew_wade_verify))

# Two hungry strays at the bottom of two-block pits with bread well back from the rims: one pit all stone, one with a dirt floor inside
# stone walls. Proves the way out without digging through a wall: the bold one presses low and springs, the timid one sets a step of earth.
_eo_leaper = _uuid_text('egress_over', 'leaper')
_eo_builder = _uuid_text('egress_over', 'builder')

add('egress_over', 'forage', '受困深坑：蓄力跳出石坑，或垒一块土当台阶', '受困深坑：蓄力跳与垒土台阶',
    '两个两格深的坑，面包放在坑沿后面。左边整坑是石头，胆大的饿灵梦只能伏低蓄力往上弹（没够着会滑下来，歇够或换地方再试）；'
    '右边石壁泥地，胆小的饿魔理沙不敢跳那么高，从脚边含起一口土垒到壁前当台阶，再一步步走上去。',
    '约 10–40 秒：左坑伏低发抖后弹上坑沿，右坑含土垒台阶后走上来，上来后去吃面包', [
        'fill ~-10 ~-4 ~-7 ~10 ~-1 ~7 minecraft:stone',
        'fill ~-10 ~0 ~-7 ~10 ~4 ~7 minecraft:air',
        'fill ~-7 ~-2 ~-2 ~-3 ~-1 ~2 minecraft:air',
        'fill ~3 ~-2 ~-2 ~7 ~-1 ~2 minecraft:air',
        'fill ~3 ~-3 ~-2 ~7 ~-3 ~2 minecraft:dirt',
        item('minecraft:bread', 8, 0, 6, lasting=True),
        yk('reimu', -5, 0, 'leaper', dy=-2, uuid=uid('egress_over', 'leaper'), nutrition=14, energy=95, rest_wait=0, boldness=95,
           label='胆大灵梦', lead=True),
        yk('marisa', 5, 0, 'builder', dy=-2, uuid=uid('egress_over', 'builder'), nutrition=14, energy=95, rest_wait=0, boldness=5,
           label='胆小魔理沙', lead=True),
    ], env=DAY, spot='street', vantage=(0, 14, 180, 40),
    note='待验证：新场景，尚未在游戏里实测。',
    reads=[('读胆大灵梦', f'yukkuri status {sel("leaper")} raw'), ('读胆小魔理沙', f'yukkuri status {sel("builder")} raw')],
    smoke=dict(ticks=1800,
               readout=[f'yukkuri status {sel("leaper")} raw', f'yukkuri status {sel("builder")} raw'],
               forbid=[r'\[body\][^\n]* death settled ', r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[move\][^\n]* uuid={_eo_leaper} [^\n]* charged jump ',
                       rf'\[move\][^\n]* uuid={_eo_builder} [^\n]* place earth ',
                       rf'\[meal\][^\n]* uuid={_eo_leaper} ', rf'\[meal\][^\n]* uuid={_eo_builder} ']))
