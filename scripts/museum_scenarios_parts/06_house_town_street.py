# ====================================================================================================== house (anchor: the middle of the room)
def house_pair(sid='house_pair', ax=-1, bx=1, dz=1):
    """A mated pair: each writes the other as Partner (strangers would greet as first_meet and be refused as a pair)."""
    a, b = uid(sid, 'a'), uid(sid, 'b')
    return [yk('house_marisa', ax, dz, 'a', uuid=a, yaw=180, lead=True, kin=kin_of(Partner=b), **pair_ready()),
            yk('house_reimu', bx, dz, 'b', uuid=b, yaw=180, kin=kin_of(Partner=a), **pair_ready())]


HOUSE_ACTIVITY = 'yukkuri household activity 24000 false true'
add('house_empty', 'house', '空屋住人一天后，家油搬进来', '空屋住人一天后，家油搬进来', '屋里还没有家油，像是有人住了一天，留下絮尘和食屑；随后有一只家油搬进来、选墙角、筑巢',
    '搬入几十秒，筑巢数分钟', [say('按 M，在「实用」页选“模拟人类活动”，再用“推进”快进。', 'gold')], env=DAY, vantage=(0, 8, 180, 10),
    reads=[('读家油现状', 'yukkuri household status')])
add('house_pair', 'house', '一对家油挑墙角叼絮筑窝', '一对家油挑墙角叼絮筑窝', '从夜晚开始，屋里有人住过，留下絮尘和食屑：家油挑墙角、叼絮铺窝、储食。在「实用」页按“正午”，看它们白天躲在窝里休息',
    '数分钟（可倍速）', [*house_pair(), HOUSE_ACTIVITY], env={'time': 'night'}, vantage=(0, 5, 180, 15, 0),
    reads=[('读家油现状', 'yukkuri household status')],
    smoke=dict(ticks=6000, expect=[r'\[house\][^\n]* corner chosen site=', r'\[house\][^\n]* deposit home='],
               forbid=[r'\[body\][^\n]* invariant']))

HNEST = 'mcyukkuri:house_dust_nest{Materials:6,Food:8,Arrivals:2,Entrance:"south"%s}'
add('house_eggs', 'house', '窝脏了，家油把卵叼去新窝', '窝脏了，家油把卵叼去新窝', '家油生下一窝卵后，原来的窝脏了；另一边有一个干净的新窝，看它一颗颗叼着卵搬过去照看',
    '数分钟（可倍速）', [block(-5, 0, -2, HNEST % ''), block(5, 0, -2, HNEST % ''),
                       *house_pair('house_eggs', -4, -5, -1), HOUSE_ACTIVITY,
                       f'yukkuri scenario home {sel("a")} ~-5 ~ ~-2', f'yukkuri scenario home {sel("b")} ~-5 ~ ~-2',
                       f'yukkuri scenario eggs {sel("b")} {sel("a")}'],
    env={'time': 'night'}, vantage=(0, 5, 180, 15, 0), reads=[('读家油现状', 'yukkuri household status'),
        ('读迁卵与亲代住所', 'yukkuri status @e[type=#mcylab:yukkuri,distance=..18] raw'),
        ('读原窝卵与迁卵记录', 'data get block ~-5 ~ ~-2'),
        ('读新窝卵与接收记录', 'data get block ~5 ~ ~-2')],
    late=['execute if data block ~-5 ~ ~-2 EggSlots[{Present:1b}] run data merge block ~-5 ~ ~-2 {Dirt:8}'],
    smoke=dict(ticks=9000, expect=[r'\[house\][^\n]* egg relocation begin ', r'\[house\][^\n]* egg deposited '],
               forbid=[r'\[body\][^\n]* invariant']))

_water_pet = _uuid_text('pet_water', 'water_pet')
add('pet_water', 'house', '宠物渴了求水，玩家用水桶加满饮水器', '宠物渴了求水，玩家用水桶加满饮水器',
    '看屋里右侧的灵梦抿嘴向你求水，头顶亮出饮水器图样。等它开口后，拿水桶右键旁边的空饮水器。'
    '看提示消失、灵梦自己去喝，水位从八份降到七份。生存模式会收回空桶。重开也可以试一瓶清水，加三份并收回玻璃瓶。',
    '约几秒求水；加水后几秒喝水', [
        block(3, 0, 0, 'mcyukkuri:waterer'),
        yk('reimu', 2, -1, 'water_pet', uuid=uid('pet_water', 'water_pet'), lead=True, yaw=0),
        set_status('water_pet', 'needs.dryness', 50), *own('water_pet'),
    ], give=['minecraft:water_bucket', 'minecraft:potion[minecraft:potion_contents={potion:"minecraft:water"}]'],
    env=DAY, vantage=(2, 1, 190, 25, 0),
    reads=[('读饮水器余水', 'data get block ~3 ~ ~ Water'), ('读灵梦的口渴与请求', f'yukkuri status {sel("water_pet")} raw')])

_away_pet = _uuid_text('pet_water_away', 'away_pet')
add('pet_water_away', 'house', '宠物渴了被关在屋外，玩家先加水再开门，它进屋才发现', '宠物渴了被关在屋外，玩家先加水再开门，它进屋才发现',
    '灵梦渴了，被屋口三扇关着的栅栏门挡在门前的小篱笆院里，从没看过屋里的饮水器，只在门外等着往屋里看。你站在屋里的空饮水器旁，先用水桶把它加满，'
    '再去把门打开：灵梦在门外看不见也听不见加水，没有反应。门一开它自己走进来，看见满水，不会谢你，只露出满意的样子，然后自己去喝。',
    '加水和开门随你；开门后几秒喝水', [
        *(block(x, 0, 7, 'minecraft:oak_fence_gate[facing=south]') for x in (-1, 0, 1)),
        box(-1, 1, 7, 1, 2, 7, 'minecraft:oak_planks'),
        # A small fenced doorstep: its strolls stay where the opened gates show it the room.
        *(box(x, 0, 8, x, 0, 11, 'minecraft:oak_fence[north=true,south=true]') for x in (-2, 2)),
        box(-2, 0, 12, 2, 0, 12, 'minecraft:oak_fence[east=true,west=true]'),
        block(3, 0, 0, 'mcyukkuri:waterer'),
        yk('reimu', 0, 10, 'away_pet', uuid=uid('pet_water_away', 'away_pet'), lead=True, yaw=180),
        set_status('away_pet', 'needs.dryness', 50), *own('away_pet'),
    ], give=['minecraft:water_bucket'],
    env=DAY, vantage=(2, -2, -8, 22, 0),
    reads=[('读饮水器余水', 'data get block ~3 ~ ~ Water'), ('读灵梦的口渴与请求', f'yukkuri status {sel("away_pet")} raw')])

_walled_pet = _uuid_text('pet_food_walled', 'walled_pet')
add('pet_food_walled', 'house', '饿坏的宠物看不见墙后的食盆，自己绕过去吃', '饿坏的宠物看不见墙后的食盆，自己绕过去吃',
    '灵梦很饿，屋子西北角的墙后有一只装着苹果的食盆，从它站的地方看不见。看它不求食，自己走到墙边绕过去，看见食盆后吃苹果。',
    '约十几秒到半分钟', [
        box(-4, 0, 0, -3, 2, 0, 'minecraft:oak_planks'), box(-4, 0, -1, -4, 2, -1, 'minecraft:oak_planks'),
        block(-3, 0, -1, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"minecraft:apple",count:8}]}'),
        yk('reimu', -3, 3, 'walled_pet', uuid=uid('pet_food_walled', 'walled_pet'), lead=True, yaw=180, nutrition=20), *own('walled_pet'),
    ], env=DAY, vantage=(-3, 5, 180, 25, 0),
    reads=[('读灵梦营养与请求', f'yukkuri status {sel("walled_pet")} raw')])

_empty_pet = _uuid_text('pet_food_empty', 'empty_pet')
add('pet_food_empty', 'house', '饿坏的宠物走到墙后，看见食盆是空的才向你求食', '饿坏的宠物走到墙后，看见食盆是空的才向你求食',
    '灵梦很饿，屋子西北角的墙后有一只空食盆，从它站的地方看不见。看它不求食，自己绕过墙去看；看见盆是空的，才抿嘴向你求食。'
    '它求食时，右键食盆把苹果放进去，看它去吃。',
    '约十几秒走过去；看见空盆后几秒求食', [
        box(-4, 0, 0, -3, 2, 0, 'minecraft:oak_planks'), box(-4, 0, -1, -4, 2, -1, 'minecraft:oak_planks'),
        block(-3, 0, -1, 'mcyukkuri:food_bowl'),
        yk('reimu', -3, 3, 'empty_pet', uuid=uid('pet_food_empty', 'empty_pet'), lead=True, yaw=180, nutrition=38), *own('empty_pet'),
    ], give=['minecraft:apple 2'], env=DAY, vantage=(-3, 5, 180, 25, 0),
    reads=[('读灵梦营养与请求', f'yukkuri status {sel("empty_pet")} raw')])

_return_pet = _uuid_text('pet_door_return', 'return_pet')
add('pet_door_return', 'house', '困倦的院宠穿门回屋睡觉', '困倦的院宠穿门回屋睡觉',
    '灵梦在南门外，自己的窝在屋里。看它从斜侧走到敞开的橡木门前，挪进门缝，再走进自己的窝睡下。', '约半分钟', [
        *(box(x, 0, 7, x, 2, 7, 'minecraft:oak_planks') for x in (-1, 1)),
        block(0, 2, 7, 'minecraft:oak_planks'),
        *(block(0, dy, 7, f'minecraft:oak_door[facing=south,hinge=left,half={half},open=true]')
          for dy, half in enumerate(('lower', 'upper'))),
        block(0, 0, 4, 'mcyukkuri:yukkuri_nest[facing=south]'),
        yk('reimu', 2, 12, 'return_pet', uuid=uid('pet_door_return', 'return_pet'), label='回窝的院宠',
           lead=True, nutrition=100, rest_wait=0), *own('return_pet'),
    ], late=[home('return_pet', 0, 4), set_status('return_pet', 'needs.energy', 30)],
    env=DAY, vantage=(-3, 11, -111, 15, 0), reads=[('读院宠归属与住所', f'yukkuri status {sel("return_pet")} raw')])

_doll_comfort = 'doll_comfort_sleep'
add(_doll_comfort, 'house', '孤单宠物蹭布偶并面向它入睡', '孤单宠物蹭布偶并面向它入睡',
    '傍晚的屋里隔着木板墙分成左右两边。左边孤单黏人的灵梦宠物身边没有熟识的同伴，走到窝旁的灵梦布偶边蹭脸，得到一点安抚，随后回窝朝着布偶睡下；同一侧另一只胆大、不黏人的灵梦不理会布偶。'
    '右边有伴的魔理沙身旁既有布偶也有熟识的同伴，只去蹭真的同伴。',
    '约半分钟', [
        box(0, 0, -2, 0, 2, 6, 'minecraft:oak_planks'),
        *(block(x, 0, 7, 'minecraft:oak_fence_gate[facing=south]') for x in (-1, 0, 1)),
        block(-2, 0, -1, 'mcyukkuri:yukkuri_nest[facing=south]'),
        doll('mcyukkuri:reimu_doll', -3, 0, 'comfort_doll'),
        yk('reimu', -3, 2, 'comfort_reimu', uuid=uid(_doll_comfort, 'comfort_reimu'), yaw=180, lead=True,
           label='孤单的灵梦', attachment=85, boldness=40, friendliness=70, affection=80,
           nutrition=95, energy=45, rest_wait=260),
        *own('comfort_reimu'),
        yk('reimu', -4, 3, 'bold_reimu', uuid=uid(_doll_comfort, 'bold_reimu'), yaw=180,
           label='胆大低依恋灵梦', attachment=15, boldness=90, friendliness=40, affection=80,
           nutrition=95, energy=95, rest_wait=1200),
        doll('mcyukkuri:marisa_doll', 4, -1, 'pair_doll'),
        yk('marisa', 3, -1, 'paired_marisa', uuid=uid(_doll_comfort, 'paired_marisa'), yaw=0,
           label='有伴的魔理沙', attachment=85, boldness=50, friendliness=80, affection=80,
           nutrition=95, energy=95, rest_wait=1200),
        *own('paired_marisa'),
        yk('reimu', 3, 1, 'paired_peer', uuid=uid(_doll_comfort, 'paired_peer'), yaw=180,
           label='熟识同伴', attachment=100, boldness=50, friendliness=80, affection=0,
           nutrition=95, energy=95, rest_wait=1200),
        *own('paired_peer'),
        f'yukkuri scenario bond {sel("paired_marisa")} {sel("paired_peer")}',
    ], at_spawn=[home('comfort_reimu', -2, -1)],
    env={'time': 'night'}, vantage=(-2, 5, 180, 20, 0),
    reads=[('读孤单灵梦', f'yukkuri status {sel("comfort_reimu")} raw'),
           ('读有伴魔理沙', f'yukkuri status {sel("paired_marisa")} raw'),
           ('读胆大灵梦', f'yukkuri status {sel("bold_reimu")} raw')])

# The plains template starts its caretaker on (5,1,9). Keep the cottage in the next activity
# column east of the empty house, with the observer out on the lane.
_occupied_house = 'execute positioned ~14 ~ ~6 run yukkuri household status'
_empty_house = 'yukkuri household status'
_cottage_x, _cottage_z = BY_ID['house'].anchor
_cottage_x += 9
_cottage_z -= 3
_caretaker_home = ((_cottage_x + 5) << 38) | ((_cottage_z + 9) << 12) | FEET
_yard_pet_selector = ('@e[type=#mcylab:yukkuri,type=!mcyukkuri:house_reimu,type=!mcyukkuri:house_marisa,'
                     f'x={_cottage_x + 6},y={FEET},z={_cottage_z + 4},distance=..10,limit=1,sort=nearest]')
add('resident_house_lint', 'house', '居民在家留下絮尘，家油叼絮筑窝', '居民在家留下絮尘，家油叼絮筑窝',
    '地毯上的居民在家过夜。先在屋外等絮尘积起，再从窗外看家油叼起一份絮尘带回墙角铺窝。对照隔壁无人住的屋。'
    '观察积尘时先留在起点，等搬入后再靠近。', '约三分钟，可用场内调速', [
        box(9, 0, -3, 17, 8, 9, 'minecraft:air'),
        'place template mcyukkuri:village/plains/home_yard ~9 ~-1 ~-3',
    ], env={'time': 'night', 'spawn_window': (60, 4400)}, vantage=(16, -15, 0, 8, 0),
    reads=[('读居民家的絮尘与窝', _occupied_house), ('读空屋的絮尘与活动', _empty_house)])

# ====================================================================================================== town
add('social_identity', 'town', '宠物、流浪与野生四类对照', '宠物、流浪与野生四类对照',
    '你站在四只中间：前面是饿着肚子、胆子大的流浪魔理沙和胆小的野生帕秋莉，背后是你自己的灵梦和胆大的野生橙。谁也不用你招呼，它们各自拿主意怎么对你。',
    '约 10 秒', [
    *shed(-4, -7), *shed(-4, 7, half=1),
    # Headless observers are markers. Give the shy pair a stationary stranger in view.
    'execute if entity @s[type=minecraft:marker] run ' + human('caretaker_sister', 0, 0, 'identity_listener', 0)[:-1] + ',NoAI:1b}',
    yk('reimu', -4, -4, 'identity_pet', label='灵梦', nutrition=90, social_wait=0, lead=True),
    *own('identity_pet'),
    f'yukkuri status relate {sel("identity_pet")} @s 30',
    yk('marisa', -4, 4, 'identity_stray', label='魔理沙', nutrition=38, social_wait=0,
       boldness=95, friendliness=40, self_control=40,
       extra='YukkuriPet:{TownRoots:1b}'),
    yk('patchouli', 4, 4, 'identity_settlement', label='帕秋莉', social_wait=0, boldness=40),
    f'yukkuri scenario community {sel("identity_settlement")} {sel("identity_settlement")}',
    yk('chen', 4, -4, 'identity_family', label='橙', social_wait=0, boldness=95)],
    env=DAY, vantage=(0, 0),
    late=[home('identity_pet', -4, -7), home('identity_stray', -4, 7)],
    reads=[('读四只的身份', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..24]'),
           ('读魔理沙的自尊与关系', f'yukkuri status {sel("identity_stray")} raw')])

def begging_scene(sid, title, watch, pet_traits, stray_traits, helper=False, vantage=(5, -8, 0, 15)):
    start = [yk('marisa', 7, -4, 'wild', uuid=uid(sid, 'wild'), yaw=90, picky=0, **stray_traits),
             yk('reimu', 3, -4, 'pet', uuid=uid(sid, 'pet'), yaw=-90, picky=0, **pet_traits,
                extra='YukkuriMouth:{Purpose:"MEAL",Items:[{id:"minecraft:apple",count:1}]}')]
    if helper:
        start += [human('caretaker_brother', 3, -10, 'beg_keeper', 0, label='灵梦的饲主').removesuffix('}')
                  + ',StreetHomePause:-6000}',
                  f'data modify entity {sel("pet")} {OWNED} set value {{Use:"companion",OwnerKind:"npc"}}',
                  f'data modify entity {sel("pet")} {OWNED}.Owner set from entity @e[tag={tag("beg_keeper")},limit=1] UUID']
    else:
        start += own('pet')
    start += [f'data merge entity {sel("pet")} {{YukkuriLife:{{MealTicks:1}}}}']
    add(sid, 'town', title, title, watch, '约 20–45 秒', start, env=DAY,
        vantage=vantage,
        reads=[('读灵梦的营养与关系', f'yukkuri status {sel("pet")} raw'),
               ('读魔理沙的营养与关系', f'yukkuri status {sel("wild")} raw')])


begging_scene('wild', '流浪油讨食：分享苹果', '看魔理沙隔开一段距离开口，灵梦分出苹果。魔理沙道谢、吃掉一份，离开前回望。',
              dict(nutrition=54, boldness=60, friendliness=90), dict(nutrition=29, boldness=55, friendliness=65))
begging_scene('wild_beg_refuse', '流浪油讨食：拒绝后纠缠', '看灵梦护住苹果并扭开，魔理沙绕到侧面求食、跺地哭泣，最后慢慢走开。',
              dict(nutrition=52, boldness=60, friendliness=15), dict(nutrition=30, boldness=60, friendliness=50),
              vantage=(-2, -6, -89, 14))
begging_scene('wild_beg_snatch', '流浪油讨食：抢走苹果', '看饥饿的魔理沙扑近抢食，灵梦惊叫追赶，随后记仇。',
              dict(nutrition=52, boldness=70, friendliness=15), dict(nutrition=18, boldness=85, friendliness=5, self_control=18))
begging_scene('wild_beg_help', '流浪油讨食：跑到饲主脚边求助', '看胆小的灵梦叼着苹果跑到饲主脚边，饲主走过来喝斥赶开魔理沙，再安抚灵梦。',
              dict(nutrition=52, boldness=20, friendliness=45, attachment=80),
              dict(nutrition=29, boldness=65, friendliness=50), helper=True, vantage=(11, -7, 83, 12))

add('badge', 'town', '钻石章灵梦遇到嫉妒的野油', '钻石章灵梦遇到嫉妒的野油', '野生魔理沙看见灵梦佩戴的钻石章，鼓脸或闹别扭。看灵梦按自尊与关系友善回礼、得意展示或退缩。', '约 1 分钟', [
    *(block(x, 0, z, 'minecraft:oak_fence') for x in range(-1, 5) for z in range(-2, 3)
      if x in (-1, 4) or abs(z) == 2),
    # The pet looks away from three blocks off: the wild one sees the badge first, not the pet the stranger it would show it to.
    yk('reimu', 0, 0, 'pet', yaw=90, lead=True, friendliness=53, boldness=35), *own('pet'),
    yk('marisa', 3, 0, 'wild', yaw=90, nutrition=84, boldness=68, friendliness=0, attachment=0, self_control=38),
    f'yukkuri scenario badge {sel("pet")} platinum false'], env=DAY, vantage=(1, 8))

_PRAISE_HINT = '宠物自己做对且饲主在旁看见时，头上会出现约 4 秒的「？」：这时按住 R 选「亲近」→「夸夸它」就是夸奖。'


def _practice_scene(sid, title, hint, wait, props, env, vantage, expect, **need):
    """A practised reimu (west) and a novice marisa (east) with the same need and the same furniture: one daily routine per scene."""
    lines = []
    for x, kind, name, points in ((-7, 'reimu', 'practised', 8), (7, 'marisa', 'novice', 0)):
        lines += [
            *shed(x, -4), *props(x, name),
            yk(kind, x, 3, name, rest_wait=0, lead=x < 0, yaw=0, uuid=uid(sid, name),
               label='练过的宠物' if x < 0 else '刚开始练习', self_control=95 if x < 0 else 24,
               skills={'food_guard': points, 'toilet': points}, extra=f'YukkuriPet:{{Neglect:{0 if points else 60}}}',
               **need),
            *own(name), home(name, x, -4)]
    add(sid, 'town', title, title, hint, wait, lines, env=env, vantage=vantage,
        give=['mcyukkuri:field_notebook', 'mcyukkuri:badge_handbook', 'mcyukkuri:sweet_candy 6'],
        reads=[('读熟手技能', f'data get entity {sel("practised")} YukkuriSkills'),
               ('读新手技能', f'data get entity {sel("novice")} YukkuriSkills')],
        smoke=dict(ticks=2100, expect=expect, forbid=[r'\[body\][^\n]* invariant\b'],
                   readout=[f'data get entity {sel(n)} YukkuriSkills' for n in ('practised', 'novice')]))


_practice_scene(
    'training_bowl', '宠物日常练习：吃食盆还是吃散食',
    '两只一样饿的宠物面前各有一个装着苹果的食盆，旁边地上还有两个散落的苹果。左边练过的灵梦到食盆吃，右边刚开始练习的魔理沙略过食盆去吃地上的。' + _PRAISE_HINT,
    '约 1 分钟',
    lambda x, name: [block(x, 0, 5, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"minecraft:apple",count:8}]}'),
                     item('minecraft:apple', 2, x - 1, 4, name + '_apples')],
    DAY, (0, 12, 180, 15),
    [r'\[skill\][^\n]* practice ability=FOOD_GUARD source=daily points=8 -> 9',
     r'\[lesson\] marisa [^\n]*bowl skipped for loose food',
     r'\[presentation\][^\n]* play semantic=joy\.(?:lesson_learned|skill_shine)\b[^\n]* shown=true'],
    nutrition=48)


def _verify_bowl_treats(window):
    pet = _uuid_text('training_bowl', 'practised')
    actor = rf'[^\n]* uuid={pet} t=(\d+) [^\n]* '
    wait = re.search(r'\[lesson\]' + actor + r'wait treat taken owner=(\S+) early=(true|false)', window)
    if not wait:
        return 'Missing the trained pet’s wait treat handover'
    owner, early = wait[2], wait[3] == 'true'
    treat = rf' item=mcyukkuri:sweet_candy count=1[^\n]* feeder={owner}\b'
    received = re.findall(r'\[meal\]' + actor + r'received' + treat, window)
    swallowed = re.findall(r'\[meal\]' + actor + r'swallowed' + treat, window)
    learned = re.findall(r'\[rules\]' + actor + rf'obedience reason=(\w+) owner={owner} shift=(-?\d+) -> (-?\d+)', window)
    shift = '-3' if early else '1'
    if len(received) != 2 or wait[1] != received[0] or learned != [
            (received[0], 'sweet' if early else 'reward', '0', shift),
            (received[1], 'sweet', shift, str(int(shift) - 3))]:
        return f'Expected exactly one obedience update per handover: received={received}, learned={learned}'
    upbringing = re.findall(r'\[upbringing\]' + actor + r'cause=(waited|surplus_sweet) trait=(\w+)', window)
    if len(swallowed) != 2:
        return f'Expected both sweets to be swallowed: {swallowed}'
    expected = [(swallowed[0], 'waited', 'SELF_CONTROL')]
    if early:
        expected = [(swallowed[0], 'surplus_sweet', trait) for trait in ('FRIENDLINESS', 'SELF_CONTROL')]
    expected += [(swallowed[1], 'surplus_sweet', trait) for trait in ('FRIENDLINESS', 'SELF_CONTROL')]
    if upbringing != expected:
        return f'Expected the wait and surplus upbringing to settle only at swallow: {upbringing}'


_bowl_smoke = next(s for s in S if s.id == 'training_bowl').smoke
_bowl_pet = sel('practised')
_bowl_owner = '@p[name=MuseumOperator,distance=..48]'
_bowl_smoke['commands'] = [
    (440, f'execute at {_bowl_pet} positioned ~ ~ ~1 run yukkuri scenario tool_operator enter'),
    (441, f'data modify entity {_bowl_pet} {OWNED}.Owner set from entity {_bowl_owner} UUID'),
    (441, f'data modify entity {_bowl_pet} YukkuriSkills.Points.wait set value 9'),
    (442, set_status('practised', 'needs.nutrition', 82)),
    (442, f'item replace entity {_bowl_owner} weapon.offhand with mcyukkuri:sweet_candy'),
    (443, f'yukkuri scenario badge_lesson_click {_bowl_pet}'),
    (930, f'execute at {_bowl_pet} positioned ~ ~ ~1 run yukkuri scenario tool_operator move'),
    (930, f'item replace entity {_bowl_owner} hotbar.0 with mcyukkuri:sweet_candy'),
    (931, f'yukkuri scenario shop_stock_click {_bowl_pet}'),
    (1100, 'yukkuri scenario tool_operator leave'),
]
_bowl_smoke['verify'] = _verify_bowl_treats


_practice_scene(
    'training_toilet', '宠物日常练习：去沙厕还是拉在地上',
    '两只宠物便意一样急，斜前方各有一个沙厕。左边练过的灵梦走进沙厕解决，右边刚开始练习的魔理沙就地拉在地上，留下要清理的排泄物。' + _PRAISE_HINT,
    '约 1 分钟',
    lambda x, name: [block(x + 2, 0, 4, 'mcyukkuri:yukkuri_toilet')],
    DAY, (0, 12, 180, 15),
    [r'\[needs\][^\n]*relieved source=facility',
     r'\[needs\] marisa [^\n]*poop (?:placed|stays a loose item) ',
     r'\[needs\] marisa [^\n]*relieved source=ground [^\n]*accident=true'],
    bladder=73)

_practice_scene(
    'training_bed', '宠物日常练习：回窝睡觉',
    '入夜，两只一样困的宠物身后各有一间带软窝的小棚。看灵梦和魔理沙各自去哪儿睡下。',
    '入夜开始，约 1–2 分钟',
    lambda x, name: [],
    {'time': 'night'}, (0, 12, 180, 12),
    [r'\[sleep\][^\n]*begin source=life'],
    energy=52)
add('training_study', 'town', '宠物数苹果', '宠物数苹果',
    '魔理沙面前有六个苹果，超过上限时会说「好多」，也可能困惑答错。约 20 秒后漏斗收走黄垫上的三个，看它下次能否数清剩下的三个。',
    '约 1 分钟', [
        *(block(x, 0, z, 'minecraft:oak_fence') for x in range(3, 9) for z in range(-2, 4)
          if x in (3, 8) or z in (-2, 3)),
        block(5, 0, 3, 'minecraft:oak_fence_gate[facing=south]'),
        item('minecraft:apple', 3, 6, 0, 'count_apples'),
        block(6, -1, 2, 'minecraft:hopper{TransferCooldown:400}'),
        block(6, 0, 2, 'minecraft:yellow_carpet'),
        item('minecraft:apple', 3, 6, 2, 'hopper_apples', dy=.1),
        yk('marisa', 5, 0, 'counter', nutrition=96, social_wait=0, lead=True, intelligence=90, self_control=86,
           skills={'counting': 8}, cap=3), *own('counter')],
    env=DAY, vantage=(5, 8),
    reads=[('读数数技能', f'data get entity {sel("counter")} YukkuriSkills'),
           ('读养育经历', f'data get entity {sel("counter")} YukkuriLife.Personality')])

add('skills_magnifier', 'town', '望远镜看技能行', '望远镜看技能行',
    '用望远镜依次看三只宠物，屏幕下方的「技能」一行写着它会什么、练到什么程度：· 刚会，✓ 熟练，★ 精通。',
    '随时', [
        yk('reimu', -3, 0, 'trained', stage='child', label='等待和如厕', skills={'wait': 9, 'toilet': 5}, cap=2, lead=True), *own('trained'),
        yk('marisa', 0, 0, 'counting', stage='child', label='数到六', cap=6), *own('counting'),
        yk('chen', 3, 0, 'untrained', stage='child', label='尚无技能', cap=2), *own('untrained')],
    env=DAY, vantage=(0, 6), give=['minecraft:spyglass'],
    smoke=dict(ticks=100, expect=[], forbid=[r'\[body\][^\n]* invariant\b']),
    reads=[(f'读{name}', f'data get entity {sel(actor)} YukkuriSkills') for name, actor in (
        ('等待和如厕', 'trained'), ('数到六', 'counting'), ('尚无技能', 'untrained'))])

add('skills_got_it', 'town', '如厕后学会了', '如厕后学会了',
    '灵梦离如厕二级还差一点，有便意，旁边就是沙厕。它自己去用，用完就学会了：蹦起来、闪光、喊一句。',
    '约 10 秒', [
        block(0, 0, 0, 'mcyukkuri:yukkuri_toilet'),
        yk('reimu', 0, 2, 'learner', uuid=uid('skills_got_it', 'learner'), bladder=80, self_control=100, lead=True,
           skills={'toilet': 4}), *own('learner')],
    env=DAY, vantage=(0, 5), give=['minecraft:spyglass'],
    reads=[('读如厕技能', f'data get entity {sel("learner")} YukkuriSkills')],
    smoke=dict(ticks=320, expect=[r'\[needs\][^\n]* relieved source=facility',
                                  r'\[skill\][^\n]* learned ability=TOILET grade=2 source=daily'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               readout=[f'data get entity {sel("learner")} YukkuriSkills']))

def exam_hall():
    return [block(-3, 0, 0, 'mcyukkuri:exam_podium[facing=east]'),
            human('caretaker_brother', 0, 0, 'judge', 3, yaw=180, label='考官')]


_rule_court = [
    box(-6, -1, -8, 6, -1, 6, 'minecraft:grass_block'),
    box(-6, 0, -8, 6, 3, 6, 'minecraft:air'),
    *(box(-5, 0, z, 5, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-7, 5)),
    *(box(x, 0, -6, x, 0, 4, 'minecraft:oak_fence[north=true,south=true]') for x in (-5, 5)),
    block(0, 0, 5, 'minecraft:oak_fence_gate[facing=south]'), *shed(0, -4)]
# The visitor stands at the gate and looks north; north of the nest he would land on its roof.
_YARD_VIEW = (0, 4, 180, 20)


def _owner_assign(*names):
    """The owner stands 30 blocks off each pet in turn: a pet becomes the operator's own when the owner is first put at it."""
    return [(10 + i, f'yukkuri scenario owner_at {sel(name)} away') for i, name in enumerate(names)]


def _look_op(pet, right, ahead):
    """The finger goes to a place on the ground as seen by one who faces this pet: so many blocks to the right and ahead."""
    return (f'execute at @p[name=MuseumOperator,distance=..48] facing entity {sel(pet)} feet rotated ~ 0 '
            f'positioned ^{-right} ^-0.05 ^{ahead} run yukkuri scenario tool_operator look_pos')


def _finger(x, y, z):
    """The owner's finger goes to exactly this point."""
    return f'execute positioned ~{x} ~{y} ~{z} run yukkuri scenario tool_operator look_pos'


def _owner_to(dx, dz, dy=0):
    """The owner (the scenario's observer) stands exactly here, whatever the pets' headings are (owner_at searches round the pet)."""
    return f'execute positioned ~{dx} ~{dy or ""} ~{dz} run yukkuri scenario tool_operator move'


def _rule_owner(mask, at=11):
    pet = sel('rule_pet')
    return [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
            (10, f'yukkuri scenario owner_at {pet} watch'),
            (at, f'yukkuri scenario house_rules {pet} {mask}')]


# The pet of a forbidden song or dance: bored from the start, and rested by the time a player has ticked the rule and walked off.
_RESTLESS = 'YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:400}'


def _keeps_wanting(name, every, until=4000):
    """Late commands of a pet in an empty yard with nothing else to do: it is bored and rested again every ``every`` ticks (what it holds
    back or does instead costs it half a minute of rest each time), so that the first forbidden song or dance comes within a minute. What
    each turn becomes and whether it holds back stays the pet's own roll. The urge ends with the breach, and for good with its first lesson."""
    pet = sel(name)
    return [Retry(f'execute if data entity {pet} YukkuriPet{{Obedience:0}} unless data entity {pet} YukkuriPet.Conscience.Rule '
                  f'run data merge entity {pet} {{YukkuriDailyLife:{{Boredom:100,Cooldown:0}}}}', pet, tries=1, first=tick)
            for tick in range(400, until, every)]


_PENANCE_BEAT = re.compile(r'\[rules\][^\n]*? t=(\d+) [^\n]*penance beat=(\w+) face=(\S+) line=(\S+) spoke=(\w+) '
                           r'clip=(\S+) declaredClip=(\S+) entrance=(\w+) rule=(\S+)')
# Faces of pleasure and pout: nothing between the catch (or the bow) and the owner's answer may show one.
_PLEASED_OR_POUTING = {'happy', 'open_smile', 'satisfied', 'smug', 'closed_smile', 'pursed', 'angry', 'puff_open', 'puff', 'sneer',
                       'hmph', 'blank_happy', 'flushed_smile', 'sukkiri_grin', 'sukkiri_smug'}
# Lines of the interrogation performances (docs/features/care-and-life.md). Their dialogue lines come from a separate dialogue package: until
# it lands the events are silent, so a beat with one of them is not required to have been voiced (set True once the lines exist).
_INTERROGATE_LINES = {'lie_broken', 'question_slip', 'question_confess'}
_INTERROGATE_VOICED = True
_PENANCE_LINES = {'startle': '-|rule_gasp|lie_broken|question_slip', 'bow': 'confess|confess_mate|rule_confess|question_confess', 'mutter': 'rule_mutter', 'afraid': '-|sukkiri_boast_shock|rule_boast_shock', 'plea': 'rule_beg', 'apology': 'caught_guilty',
                  'excuse': 'rule_excuse', 'vow': 'rule_vow', 'settle': '-|rule_accept|rule_withdraw',
                  'prostrate': '-', 'shiver': '-|rule_wait', 'peek': '-', 'hope': '-', 'stiff': '-', 'glare_away': '-', 'punished': 'scolded|hurt_plea', 'badge_lost': 'badge_taken', 'forgiven': 'rule_thanks|sukkiri_boast_praised|rule_boast_praised', 'withdraw': '-',
                  'boast_show': 'sukkiri_boast|rule_boast', 'boast_expect': 'sukkiri_boast_ask|rule_boast_ask', 'boast_wait': '-', 'boast_puzzle': '-|sukkiri_boast_wait|rule_boast_wait', 'boast_uneasy': '-',
                  # The answer came through the child: the struggle, how it ends, and the silent ache that follows.
                  'torn': '-', 'shield': 'protect_taunt|protect_shield|protect_threat', 'plead': 'plea_spare', 'submit': '-', 'flee': '-', 'ache': '-'}


def _penance_beats(window, entrance, rule, pet=None):
    """One pet's penance beats as (tick, name, shown face, line, spoke, clip, declared clip), in log order."""
    return [(int(m[1]), *m.groups()[1:7]) for line in window.splitlines()
            if (pet is None or f'uuid={pet} ' in line) and (m := _PENANCE_BEAT.search(line)) and m[8] == entrance and m[9] == rule]


def _penance_problem(beats, first, last):
    """The beats must start with ``first``, end with one of ``last``, pair each with its line, and never
    show a pleased or pouting face (the one logged mutter beat excepted). After the verdict beat the pet settles into a held posture
    (the settle beat) unless it is a parent that ached for its punished child."""
    names = [b[1] for b in beats]
    core = names[:-1] if names and names[-1] == 'settle' else names
    if names[:len(first)] != first or not names or not core or core[-1] not in last or (core == names and core[-1] != 'ache'):
        return f'Penance beats {names} must start {first}, end {last} and then settle'
    for tick, name, shown, line, spoke, clip, declared_clip in beats:
        if not re.fullmatch(_PENANCE_LINES[name], line):
            return f'Beat {name} at {tick} carries line {line}, expected {_PENANCE_LINES[name]}'
        if line != '-' and spoke != 'true' and not (line in _INTERROGATE_LINES and not _INTERROGATE_VOICED):
            return f'Beat {name} at {tick} line {line} was not voiced'
        if name not in ('mutter', 'settle', 'forgiven', 'boast_show', 'boast_expect', 'boast_wait') and shown in _PLEASED_OR_POUTING:
            return f'Beat {name} at {tick} shows {shown}'
    return None


def _answer_tick(window):
    """The tick the owner's stroke, scold or blow reached the pet: the owner's own hand (a stroke's closed smile) is the answer, not part of the wait."""
    return int(re.search(r'\[rules\][^\n]* t=(\d+) [^\n]*penance verdict=', window)[1]) - 1


def _pleased_between(trace, start, end, pet=None):
    """The first pleased or pouting face the body really showed in the sampled state between two ticks (or None)."""
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and (pet is None or row['u'] == pet) and start <= row['t'] <= end and row['st'].get('face') in _PLEASED_OR_POUTING:
            return f'Face {row["st"]["face"]} shown at {row["t"]} between {start} and {end}'
    return None


def _bystander_check(window, expected_beat, expected_event):
    """Same-owner bystander learns obedience/fear/caution and plays its stat-driven flinch+glance+line."""
    learned = re.findall(rf'\[rules\][^\n]*uuid=(\S+) [^\n]*bystander learned event={expected_event} rule=\S+ target=\S+ via=(?:SAW|HEARD) ob=(\d+) -> (\d+) fear=(\d+) -> (\d+) caution=(\d+)', window)
    if not learned:
        return f'Missing bystander learned log for event={expected_event}'
    b_uuid, ob0, ob1, f0, f1, caution = learned[0]
    if int(ob1) <= int(ob0) or int(f1) <= int(f0) or int(caution) <= 0:
        return f'Bystander must gain obedience, fear and caution: {learned[0]}'
    react = re.search(rf'\[rules\][^\n]*uuid={b_uuid} [^\n]*bystander reaction event={expected_event} rule=\S+ beat={expected_beat} face=(\S+) line=(\S+) shown=true', window)
    if not react:
        return f'Missing bystander reaction beat={expected_beat} for {b_uuid}'
    if not re.search(rf'\[rules\][^\n]*uuid={b_uuid} [^\n]*bystander speech event={expected_event} beat={expected_beat} [^\n]*spoken=true', window):
        return f'Bystander beat {expected_beat} was never spoken'
    if not re.search(rf'\[choreo\][^\n]*uuid={b_uuid} [^\n]*beat=rule_{expected_beat} face=\S+', window):
        return f'Bystander beat {expected_beat} never showed its face'
    return None


def _song_discipline(window, trace):
    catch = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*caught rule=no_singing evidence=sight', window)
    if not catch:
        return 'Missing caught rule=no_singing'
    victim_id, catch_tick = catch[1], int(catch[2])
    # The owner first heard the song from behind, out of the pet's sight: that is the owner's evidence only. The pet knows nothing, so it
    # goes on singing until the owner stands in front of it and is seen.
    heard = re.search(rf'\[rules\][^\n]*uuid={victim_id} t=(\d+) [^\n]*owner evidence kind=HEARD_ACT rule=no_singing', window)
    if not heard or catch_tick - int(heard[1]) < 30:
        return f'The song heard from behind must be on record well before the catch ({catch_tick}), got {heard and heard[1]}'
    # Option B: no muffled note before heard (out of earshot) or once caught in sight.
    notes = [int(m[1]) for m in re.finditer(rf'\[rules\][^\n]*uuid={victim_id} t=(\d+) [^\n]*muffled note sent rule=no_singing ', window)]
    bad_notes = [t for t in notes if t < int(heard[1]) or t >= catch_tick]
    if bad_notes:
        return f'Muffled note must not be sent while out of earshot or once seen (heard={heard[1]}, catch={catch_tick}), got {bad_notes}'
    for early in re.finditer(rf'\[daily\][^\n]*uuid={victim_id} t=(\d+) [^\n]*session stopped kind=SING', window):
        if int(early[1]) < catch_tick:
            return f'The pet stopped singing at {early[1]}, before it perceived the catch at {catch_tick}: it must not know what the owner heard'
    changes = re.findall(rf'\[rules\][^\n]*uuid={victim_id} [^\n]* obedience reason=(caught|scold) [^\n]*shift=(-?\d+) -> (-?\d+)[^\n]*closeness=(-?\d+) fear=(\d+)', window)
    if len(changes) != 2 or [row[0] for row in changes] != ['caught', 'scold']:
        return f'Expected one catch followed by one reprimand, got {changes}'
    caught, scold = changes
    if any(int(row[2]) - int(row[1]) != 4 for row in changes) or caught[2] != scold[1] or caught[3] != scold[3] or int(scold[4]) <= int(caught[4]):
        return f'Wrong learning, closeness or fear after catch and reprimand: {changes}'
    # The song stops at the catch and nothing pleased follows: no completed session, no welcome, no stranger retreat after it.
    after = '\n'.join(line for line in window[catch.end():].splitlines()
                      if f'uuid={victim_id} ' in line and (stamp := re.search(r' t=(\d+) ', line)) and int(stamp[1]) <= catch_tick + 400)
    stopped = re.search(r'\[daily\][^\n]* t=(\d+) [^\n]*session stopped kind=SING', after)
    if not stopped or int(stopped[1]) - catch_tick > 3:
        return 'The song must stop within three ticks of the catch'
    for pattern in (r'session result kind=SING', r'owner return approach', r'human retreat', r'owner return greeted'):
        if re.search(pattern, after):
            return f'After the catch the pet must not show {pattern}'
    # A bold, disobedient pet that does not fear its owner mutters once, stands stiff, then turns afraid when scolded and takes it.
    beats = _penance_beats(window, 'CAUGHT', 'no_singing', victim_id)
    problem = _penance_problem(beats, ['startle', 'mutter', 'excuse', 'stiff'], ['punished'])
    if problem:
        return problem
    if [b[1] for b in beats[-3:]] != ['afraid', 'punished', 'settle'] or [b[1] for b in beats].count('mutter') != 1:
        return f'The scold must turn the stiff pet afraid before it takes the punishment: {[b[1] for b in beats]}'
    bystander_err = _bystander_check(window, 'bystander_gulp', 'caught')
    if bystander_err:
        return bystander_err
    return _pleased_between(trace, catch_tick, _answer_tick(window), victim_id)


def _permitted_meal(window):
    beats = re.findall(r'\[(?:rules|meal)\] reimu [^\n]*? (waiting rule=no_eating_unasked|permitted rule=no_eating_unasked|pickup item=minecraft:apple count=1|swallowed item=minecraft:apple count=1)', window)
    expected = ['waiting rule=no_eating_unasked', 'permitted rule=no_eating_unasked', 'pickup item=minecraft:apple count=1', 'swallowed item=minecraft:apple count=1']
    if beats != expected:
        return f'Expected one wait, permission, transfer and swallow in order, got {beats}'


_rule_pet = sel('rule_pet')
_rule_bystander = sel('rule_bystander')
_rule_songs = _rule_owner(3, 200) + [(11, f'data modify entity {_rule_bystander} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..16] UUID'),
                                    (240, f'yukkuri scenario owner_at {_rule_pet} away'),
                                    *((240, f'scoreboard players set #rule_{_step} museum 0') for _step in ('scold', 'armed', 'heard'))]
# The observer comes back during the song. The catch is the pet's to show: the scold comes about 500 ticks after the catch is on record
# (the startle, the mutter and the small excuse are over, the pet stands stiff), then the observer stays through the rest of the penance
# (the owner's answer, the settled posture) and leaves 560 ticks after the scold.
for _tick in range(260, 3900, 20):
    _rule_songs += [
        # On the way back the observer first comes within hearing behind the pet (a song carries 14 blocks): the pet does not see them, so it
        # knows nothing and goes on singing. About 40 ticks later the observer is in front of it, near enough to be seen.
        (_tick, f'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} store success score #rule_heard museum run yukkuri scenario owner_at {_rule_pet} hear'),
        (_tick + 1, 'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 1.. run scoreboard players add #rule_heard museum 1'),
        (_tick + 2, f'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 4.. if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick, f'execute if score #rule_armed museum matches 26.. if score #rule_scold museum matches 0 store result score #rule_scold museum run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 1, f'execute if score #rule_armed museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing",Guilt:"EXPOSED"}} run scoreboard players set #rule_armed museum 1'),
        (_tick + 2, 'execute if score #rule_armed museum matches 1.. run scoreboard players add #rule_armed museum 1'),
        (_tick + 3, 'execute if score #rule_scold museum matches 1.. run scoreboard players add #rule_scold museum 1'),
        (_tick + 4, 'execute if score #rule_scold museum matches 28.. run yukkuri scenario tool_operator leave')]
_rule_songs.append((3950, 'yukkuri scenario tool_operator leave'))

def _song_hold_verify(window):
    tempted = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*tempted rule=no_singing [^\n]* choice=HOLD watched=true', window)
    if not tempted:
        return 'Missing tempted rule=no_singing choice=HOLD watched=true while the owner stands in front'
    if re.search(r'\[rules\][^\n]*breach rule=no_singing\b', window[:tempted.start()]):
        return 'It sang before it ever held back in front of its owner'
    pet = tempted[1]
    react = re.search(rf'\[rules\][^\n]*uuid={pet} t=(\d+) [^\n]*hold reaction rule=no_singing beat=(hold_\S+) face=(\S+) line=(rule_hold(?:_song)?) shown=true', window)
    if not react:
        return f'Missing shown hold reaction for {pet}'
    if react[3] in _PLEASED_OR_POUTING:
        return f'Hold reaction showed wrong face {react[3]} (beat={react[2]})'
    speech = re.search(rf'\[rules\][^\n]*uuid={pet} t=\d+ [^\n]*hold speech rule=no_singing beat={react[2]} event=\S+ spoken=true', window)
    if not speech:
        return f'Hold restraint line was not spoken for {pet} (beat={react[2]})'
    return None


_rule_hold_cmds = _rule_owner(3, 200)
# The owner keeps standing in front of it wherever it strolls.
_rule_hold_cmds += [(_tick, f'yukkuri scenario owner_at {_rule_pet} near') for _tick in range(221, 2400, 20)]
_rule_hold_cmds.append((2450, 'yukkuri scenario tool_operator leave'))

for _sid, _title, _hint, _control in (
        ('rule_song_hold', '禁止唱歌：想唱又憋回去',
         '给灵梦勾上「不准唱歌」，站在它面前看着它：它想唱又憋回去，低着头自言自语说要忍住。', 95),
        ('rule_song_sneak', '禁止唱歌：主人不在偷偷唱',
         '给灵梦勾上「不准唱歌」，走出它的视线。它以为你不在，偷偷唱起歌来；你跑到它面前被它看见，它才猛地停下，小声辩解，伏下等你发落。旁边的魔理沙看见同伴挨训，也老实下来。', 20)):
    _extra_actors = ([yk('marisa', -2, 1, 'rule_bystander', label='旁观的大胆同伴', boldness=80, self_control=35,
                         nutrition=85, extra='YukkuriDailyLife:{Boredom:0,Cooldown:2400}'),
                      *own('rule_bystander'), home('rule_bystander', -2, 1)] if _sid == 'rule_song_sneak' else [])
    _hold_smoke = dict(
        ticks=2500, commands=_rule_hold_cmds, verify=_song_hold_verify,
        expect=[r'\[rules\][^\n]*tempted rule=no_singing [^\n]*choice=HOLD watched=true',
                r'\[rules\][^\n]*held rule=no_singing\b',
                r'\[rules\][^\n]*hold reaction rule=no_singing beat=hold_\S+ face=\S+ line=rule_hold(?:_song)? shown=true',
                r'\[rules\][^\n]*hold speech rule=no_singing beat=hold_\S+ event=\S+ spoken=true'],
        # It may still sing while its back is turned to the owner (a roll it takes unwatched), never with the owner before its eyes.
        forbid=[r'\[rules\][^\n]*breach rule=no_singing watched=true',
                r'\[rules\][^\n]*muffled (?:hum|note)\b',
                r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'])
    _sneak_smoke = dict(
        ticks=4000, commands=_rule_songs, verify=_song_discipline, verify_trace=True,
        forbid=[r'\[rules\][^\n]*caught rule=no_singing evidence=confession', r'penance abandoned',
                r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
        expect=[r'\[rules\][^\n]*breach rule=no_singing watched=false', r'\[rules\][^\n]*owner evidence kind=HEARD_ACT rule=no_singing',
                r'\[rules\][^\n]*caught rule=no_singing evidence=sight'])
    add(_sid, 'town', _title, _title, _hint, '约 1～2 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, self_control=_control, boldness=85, extra=_RESTLESS),
        *own('rule_pet'), home('rule_pet', 0, -4), *_extra_actors],
        # A held song is worth a look of its own, so its turns are further apart.
        late=_keeps_wanting('rule_pet', 100 if _sid == 'rule_song_sneak' else 200), env=DAY, vantage=_YARD_VIEW,
        smoke=_sneak_smoke if _sid == 'rule_song_sneak' else _hold_smoke)

def _behind_sneak_verify(window):
    # Two of them may sing at once: the check follows the one that was scolded.
    caught = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*caught rule=no_singing evidence=scold', window)
    if not caught:
        return 'Calling/scolding after sneaking behind must catch the singing pet'
    pet, catch_t = caught[1], int(caught[2])
    saw = re.search(rf'\[rules\][^\n]*uuid={pet} t=(\d+) [^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing', window)
    if not saw:
        return 'Owner sneaking behind singing pet must record SAW_SECRET_ACT evidence'
    saw_t = int(saw[1])
    if catch_t - saw_t < 20:
        return f'Sneaking behind must stay unnoticed before scold (saw={saw_t}, caught={catch_t})'
    if re.search(rf'\[rules\][^\n]*uuid={pet} t=\d+ [^\n]*caught rule=no_singing evidence=sight', window):
        return 'Sneaking owner behind the pet must never count as sight'
    stops = [int(m[1]) for m in re.finditer(rf'\[daily\][^\n]*uuid={pet} t=(\d+) [^\n]*session stopped kind=SING', window)]
    if not stops or stops[0] < catch_t or stops[0] - catch_t > 3:
        return f'Song must keep going while sneaked up on and stop within 3 ticks of scold ({catch_t}), got {stops[:2]}'
    return None

# A walled room with one door on the owner's side. Four pets know the rule and stand with their backs to the door until 18 s after the start,
# when the player has read the steps; then boredom drives each of them. Which one gives in, and to a song, a dance or exercise, is its own
# roll (a song about 0.4 each): with four of them the first song mostly comes at once, with the back still to the door. Until one has sung
# they are bored and rested again every 5 s, so nobody waits half a minute for the next roll. The song is heard through the wall before
# anyone is seen.
_SONG_ROOM_PETS = {'rule_pet': -1, 'rule_pet_b': -3, 'rule_pet_c': 1, 'rule_pet_d': 3}
_SONG_RULES = [line for n in _SONG_ROOM_PETS for line in house_rules(n, 2)]


def _song_room(sid, **traits):
    return [
        box(-6, -1, -8, 6, -1, 6, 'minecraft:grass_block'), box(-6, 0, -8, 6, 3, 6, 'minecraft:air'),
        # Three free blocks before their faces, for whoever comes round to the front; a ceiling, so that they can live here.
        *(box(-5, 0, z, 5, 2, z, 'minecraft:oak_planks') for z in (-5, 3)), *(box(x, 0, -4, x, 2, 2, 'minecraft:oak_planks') for x in (-5, 5)),
        box(-5, 3, -5, 5, 3, 3, 'minecraft:oak_planks'), *(block(x, 2, -4, 'minecraft:lantern[hanging=true]') for x in (-4, 4)),
        *(block(0, y, 3, f'minecraft:oak_door[facing=north,half={half}]') for y, half in ((0, 'lower'), (1, 'upper'))),
        *(yk('reimu', dx, -1, name, uuid=uid(sid, name), lead=name == 'rule_pet', also=('song_room',), yaw=180, self_control=20,
             extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:0}', **traits) for name, dx in _SONG_ROOM_PETS.items()),
        *(line for n in _SONG_ROOM_PETS for line in (*own(n), home(n, 0, -3))), *for_visitor(_SONG_RULES),
        f'yukkuri scenario hold {sel_all("song_room")} on']


_SONG_BREAKER = f'{sel_all("song_room")[:-1]},nbt={{YukkuriPet:{{Conscience:{{Rule:"no_singing"}}}}}},limit=1]'
_SONG_ROOM = dict(late=[
    Retry(f'yukkuri scenario hold {sel_all("song_room")} off', sel('rule_pet'), tries=1, first=320),
    *(Retry(f'execute unless entity {_SONG_BREAKER} as {sel_all("song_room")} run data merge entity @s {{YukkuriDailyLife:{{Boredom:100,Cooldown:0}}}}',
            sel('rule_pet'), tries=1, first=tick) for tick in range(440, 2000, 100))], env=DAY, vantage=(0, 5, 180, 0, 0))
_SINGER = '@e[tag=scn_singer,distance=..48,limit=1]'


def _song_room_cmds(act):
    """The owner stands outside the door until the first forbidden song (the pet that sings is tagged); ``act(tick)`` then runs every 10 ticks
    with score #sr_step: 1 at the hum, one more every 10 ticks."""
    cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign(*_SONG_ROOM_PETS), *for_operator(20, _SONG_RULES),
            (21, _owner_to(.5, 5.5)), (21, 'scoreboard players set #sr_step museum 0')]
    for tick in range(300, 3000, 10):
        cmds += [(tick, 'execute if score #sr_step museum matches 1..200 run scoreboard players add #sr_step museum 1'),
                 (tick, f'execute if score #sr_step museum matches 0 as {_SONG_BREAKER} '
                        'store success score #sr_step museum run tag @s add scn_singer'),
                 *act(tick)]
    return [*cmds, (3020, 'yukkuri scenario tool_operator leave')]


_behind_sneak_cmds = _song_room_cmds(lambda t: [
    (t + 1, 'execute if score #sr_step museum matches 2 run yukkuri scenario tool_operator sneak true'),
    (t + 1, f'execute if score #sr_step museum matches 2 run {_owner_to(.5, 4.5)}'),
    (t + 1, 'execute if score #sr_step museum matches 3 run yukkuri scenario shop_block_click ~0 ~ ~3 south'),
    (t + 1, f'execute if score #sr_step museum matches 4 run {_owner_to(.5, 2.6)}'),
    (t + 2, f'execute if score #sr_step museum matches 4..9 run yukkuri scenario tool_operator look {_SINGER}'),
    (t + 3, f'execute if score #sr_step museum matches 9 run yukkuri scenario care_click {_SINGER} cold'),
    (t + 3, 'execute if score #sr_step museum matches 10 run yukkuri scenario tool_operator sneak false')])

add('rule_behind_sneak', 'house', '禁止唱歌：潜行绕后不被发现', '潜行绕后不被发现',
    '四只灵梦都知道「不准唱歌」，背对着门待在屋里。你在门外等：总有一只憋不住，先听见压低的哼唱声。按住 Shift 开门走到它背后：它看不见也听不见脚步，歌照常唱；直到你开口训斥，歌才立刻停下，它被抓个正着。', '约半分钟到一分钟', [
        *_song_room('rule_behind_sneak', intelligence=80, boldness=85, friendliness=15)], **_SONG_ROOM,
    smoke=dict(ticks=3050, commands=_behind_sneak_cmds, verify=_behind_sneak_verify,
               expect=[r'\[rules\][^\n]*muffled hum heard rule=no_singing [^\n]*through_wall=true',
                       r'\[rules\][^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing',
                       r'\[rules\][^\n]*secret act interrupted by=scold rule=no_singing'],
               forbid=[r'caught rule=no_singing evidence=sight', r'penance abandoned']))

_QUESTION = re.compile(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*questioned kind=(\w+) state=(\w+) evidence=(\w+) tension=(\S+) outcome=(\w+)')


def _questions(window, pet=None):
    """Each of the owner's questions the pet answered, as (tick, kind, state it was asked in, evidence, outcome), in log order."""
    return [(int(m[2]), m[3], m[4], m[5], m[7]) for line in window.splitlines()
            if (m := _QUESTION.search(line)) and (pet is None or m[1] == pet)]


def _answers_shown(window, beats):
    """Every named one-off answer logged the face it showed and was shown."""
    for beat in beats:
        if not re.search(rf'\[choreo\][^\n]*beat=question_{beat} face=\S+', window):
            return f'Answer {beat} logged no shown face'
        spoken = re.search(rf'\[rules\][^\n]*question answer beat={beat} face=\S+ line=\S+ shown=true', window)
        if not spoken:
            return f'Answer {beat} was never shown'
    return None


def _innocent_questions(window, trace):
    """A pet with nothing to hide never owns up: it brags when asked if it has been good, is puzzled by a stern question and wronged when asked again."""
    rows = _questions(window)
    if [(row[1], row[2], row[3], row[4]) for row in rows] != [('ASK_GOOD', 'NONE', 'false', 'INNOCENT_PROUD'), ('QUESTION', 'NONE', 'false', 'INNOCENT_CONFUSED'),
                                                              ('QUESTION', 'NONE', 'false', 'INNOCENT_SAD'), ('ASK', 'NONE', 'false', 'PLAIN')]:
        return f'Expected proud, puzzled, wronged and a plain answer for a pet with nothing to hide, got {rows}'
    for pattern in (r'penance begin', r'\[rules\][^\n]*(?:caught|breach) rule=', r'disqualified cause=', r'question answer beat=(?:deny|excuse|sweat|bluff)'):
        if re.search(pattern, window):
            return f'A pet with nothing to hide must not show {pattern}'
    return _answers_shown(window, ('proud', 'confused', 'wronged'))


def _question_lie(window, trace):
    """The owner heard the secret song from behind, long after it was over. The pet's own numbers pick the first answer: an excuse (then the next question, with the owner's real evidence, breaks the lie) or, rarely, owning up at once (an accused penance; asked again it only flinches)."""
    heard = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*owner evidence kind=HEARD_ACT rule=no_singing', window)
    if not heard:
        return 'Missing the owner evidence of the heard song'
    pet = heard[1]
    rows = _questions(window, pet)
    shape = [(row[1], row[2], row[3], row[4]) for row in rows]
    lied = shape == [('QUESTION', 'SECRET', 'true', 'LIE'), ('QUESTION', 'SUSPECTED', 'true', 'EXPOSED_LIE')]
    owned = shape == [('QUESTION', 'SECRET', 'true', 'CONFESS_UNDER_PRESSURE'), ('QUESTION', 'EXPOSED', 'false', 'INNOCENT_SCARED')]
    if not (lied or owned):
        return f'Expected an excuse then the lie broken by the evidence, or owning up at once then a flinch, got {rows}'
    if int(rows[0][0]) - int(heard[2]) < 200 or re.search(r'secret act interrupted', window):
        return 'The questions must come after the song is over (the act is no longer fresh), not interrupt it'
    heard_t, first_q_t = int(heard[2]), int(rows[0][0])
    notes = [int(m[1]) for m in re.finditer(rf'\[rules\][^\n]*uuid={pet} t=(\d+) [^\n]*muffled note sent rule=no_singing owner=\S+ through_wall=true', window)]
    if not any(heard_t <= t < first_q_t for t in notes):
        return f'Expected a muffled note sent through the wall while heard (heard={heard_t}, first_q={first_q_t}), got {notes}'
    bad_notes = [t for t in notes if t < heard_t or t >= first_q_t]
    if bad_notes:
        return f'Muffled note sent outside wall-heard window (heard={heard_t}, first_q={first_q_t}): {bad_notes}'
    entrance, first, learn = ('CAUGHT_LIE', ['startle'], 'lie_exposed') if lied else ('ACCUSED', ['bow'], 'caught')
    if lied:
        problem = _answers_shown(window, ('excuse',))
        if problem:
            return problem
    if not re.search(rf'uuid={pet} t=\d+ [^\n]*caught rule=no_singing evidence=(?:lie_broken|question_confess) owner=\S+ entrance={entrance}', window):
        return f'The catch must be a {entrance} one'
    problem = _penance_problem(_penance_beats(window, entrance, 'no_singing', pet), first, ['punished'])
    if problem:
        return problem
    gains = {reason: (int(a), int(b)) for reason, a, b in re.findall(rf'uuid={pet} t=\d+ [^\n]*obedience reason=(lie_exposed|lie_punished|caught) owner=\S+ shift=(-?\d+) -> (-?\d+)', window)}
    want = {'lie_exposed': 5, 'lie_punished': 2} if lied else {'caught': 4}
    if {reason: b - a for reason, (a, b) in gains.items()} != want:
        return f'The lesson must be {want}, got {gains}'
    return _pleased_between(trace, rows[1][0], _answer_tick(window), pet)


_rule_innocent = _rule_owner(3)
for _at, _click in ((40, 'ask_good'), (160, 'question'), (280, 'question'), (400, 'ask')):
    _rule_innocent += [(_at - 1, f'yukkuri scenario owner_at {_rule_pet} watch'), (_at, f'yukkuri scenario care_click {_rule_pet} {_click}')]
_rule_innocent.append((520, 'yukkuri scenario tool_operator leave'))

add('rule_ask_innocent', 'town', '盘问清白的宠物', '盘问清白的宠物',
    '灵梦没有犯规。依次点互动轮盘「问话」里的「问它乖不乖」「严厉盘问」「严厉盘问」「问近况」：它没做错事，先得意邀功，再困惑，被连着盘问就委屈大哭，不会凭空认罪。',
    '约 30 秒', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, boldness=70, intelligence=70,
                          extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:2400}'),
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=_YARD_VIEW,
    smoke=dict(ticks=560, commands=_rule_innocent, verify=_innocent_questions, verify_trace=True,
               expect=[r'\[rules\][^\n]*questioned kind=ASK_GOOD state=NONE', r'\[rules\][^\n]*questioned kind=QUESTION state=NONE'],
               forbid=[r'penance begin', r'\[rules\][^\n]*caught rule=', r'disqualified cause=']))

_rule_lie_court = [
    box(-6, -1, -8, 6, -1, 6, 'minecraft:grass_block'),
    box(-6, 0, -8, 6, 3, 6, 'minecraft:air'),
    box(-3, 0, -2, 3, 0, -2, 'minecraft:oak_fence[east=true,west=true]'),
    *(box(x, 0, -1, x, 0, 2, 'minecraft:oak_fence[north=true,south=true]') for x in (-3, 3)),
    # Solid oak wall between the 5x4 covered singing yard (x=-2..2, z=-1..2: 6 clear 3x3 room() centers, no overhanging nest)
    # and the owner listening south of it (z=4.5): max eye distance <= 6.2 < 7.0 through-wall reach.
    box(-3, 0, 3, 3, 2, 3, 'minecraft:oak_planks'),
    box(-2, 3, -1, 2, 3, 2, 'minecraft:oak_planks'),
]
_rule_lie = _rule_owner(3, 200) + [(200, 'scoreboard players set #ql_heard museum 0'),
                                  # `tp` leaves a fake player where it is (its connection ignores teleports): the observer is placed by command.
                                  # Behind the solid south wall (z=4.5) it stands within halved through-wall song reach (7.0) of the whole yard.
                                  (240, 'execute positioned ~0.5 ~ ~4.5 run yukkuri scenario tool_operator move')]
# Once the song has been heard and has long been over (17 steps of 20 ticks) the observer returns in front of the pet, questions it twice,
# scolds, and leaves.
for _tick in range(260, 3900, 20):
    _rule_lie += [
        (_tick, f'execute if score #ql_heard museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing",Evidence:1}} run scoreboard players set #ql_heard museum 1'),
        (_tick + 1, 'execute if score #ql_heard museum matches 1.. run scoreboard players add #ql_heard museum 1'),
        (_tick + 2, f'execute if score #ql_heard museum matches 17 run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick + 3, f'execute if score #ql_heard museum matches 25 run yukkuri scenario care_click {_rule_pet} question'),
        (_tick + 3, f'execute if score #ql_heard museum matches 27 run yukkuri scenario care_click {_rule_pet} question'),
        (_tick + 3, f'execute if score #ql_heard museum matches 37 run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 4, 'execute if score #ql_heard museum matches 66 run yukkuri scenario tool_operator leave')]
_rule_lie.append((3950, 'yukkuri scenario tool_operator leave'))

add('rule_question_lie', 'town', '禁止唱歌：听见了歌，盘问拆穿谎话', '禁止唱歌：听见了歌，盘问拆穿谎话',
    '给灵梦勾上「不准唱歌」，绕到她身后的木板墙背面听。她偷唱完，你回到她面前「严厉盘问」：她多半嘴硬；再「继续逼问」，你亲耳听见的歌当场拆穿谎话，她认错，伏下等你发落。',
    '约 2 分钟', [
        *_rule_lie_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=100, self_control=25, boldness=100, attachment=25, extra=_RESTLESS),
        *own('rule_pet')], late=_keeps_wanting('rule_pet', 100), env=DAY, vantage=(0, 5),
    smoke=dict(ticks=4000, commands=_rule_lie, verify=_question_lie, verify_trace=True,
               forbid=[r'penance abandoned', r'secret act interrupted', r'caught rule=no_singing evidence=(?:sight|scold|blow)'],
               expect=[r'\[rules\][^\n]*owner evidence kind=HEARD_ACT rule=no_singing', r'\[rules\][^\n]*questioned kind=QUESTION state=SECRET evidence=true',
                       r'\[rules\][^\n]*caught rule=no_singing evidence=(?:lie_broken|question_confess)', r'\[rules\][^\n]*penance verdict=PUNISHED by=scold']))

def _song_interrupt(window, trace):
    """The owner stands behind the singing pet where it cannot see them (only evidence), then scolds it mid-song: the scold is the catch, the song stops at once."""
    catch = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*caught rule=no_singing evidence=scold owner=\S+ entrance=CAUGHT', window)
    if not catch:
        return 'Missing the catch by the scold'
    pet, tick = catch[1], int(catch[2])
    saw = re.search(rf'\[rules\][^\n]*uuid={pet} t=(\d+) [^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing', window)
    if not saw or tick - int(saw[1]) < 10:
        return f'The owner must see the song from behind (evidence only) before the scold ({tick}), got {saw and saw[1]}'
    if not re.search(rf'\[rules\][^\n]*uuid={pet} t={tick} [^\n]*secret act interrupted by=scold rule=no_singing', window):
        return 'The scold must be logged as the interruption of the secret act'
    stops = [int(m[1]) for m in re.finditer(rf'\[daily\][^\n]*uuid={pet} t=(\d+) [^\n]*session stopped kind=SING', window)]
    if not stops or stops[0] < tick or stops[0] - tick > 3:
        return f'The song must go on until the scold and stop within three ticks of it ({tick}), got {stops[:2]}'
    beats = _penance_beats(window, 'CAUGHT', 'no_singing', pet)
    problem = _penance_problem(beats, ['startle'], ['punished'])
    if problem:
        return problem
    if len(re.findall(rf'\[rules\][^\n]*uuid={pet} t=\d+ [^\n]*obedience reason=caught ', window)) != 1:
        return 'The catch teaches once'
    return _pleased_between(trace, tick, _answer_tick(window), pet)


_rule_interrupt = _rule_owner(3, 200) + [(200, 'scoreboard players set #si_step museum 0'), (240, f'yukkuri scenario owner_at {_rule_pet} away')]
# The observer takes the place behind the pet once the song has begun (the pet cannot see them), scolds it one step later while it still
# sings, and leaves when its penance has settled (about 340 ticks after the scold).
for _tick in range(260, 3900, 20):
    _rule_interrupt += [
        (_tick, f'execute if score #si_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} store result score #si_step museum run yukkuri scenario owner_at {_rule_pet} behind'),
        (_tick + 1, 'execute if score #si_step museum matches 1.. run scoreboard players add #si_step museum 1'),
        (_tick + 2, f'execute if score #si_step museum matches 3 run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 4, 'execute if score #si_step museum matches 40 run yukkuri scenario tool_operator leave')]
_rule_interrupt.append((3950, 'yukkuri scenario tool_operator leave'))

add('rule_song_interrupt', 'town', '禁止唱歌：唱到一半被训斥', '禁止唱歌：唱到一半被训斥',
    '给灵梦勾上「不准唱歌」，走出它的视线。它偷唱时从背后走近，趁它没唱完点「训斥」：歌立刻断，它吓一跳，认错挨罚。',
    '约 1～2 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, self_control=20, boldness=85, extra=_RESTLESS),
        *own('rule_pet'), home('rule_pet', 0, -4)], late=_keeps_wanting('rule_pet', 100), env=DAY, vantage=_YARD_VIEW,
    smoke=dict(ticks=4000, commands=_rule_interrupt, verify=_song_interrupt, verify_trace=True,
               forbid=[r'penance abandoned', r'caught rule=no_singing evidence=sight'],
               expect=[r'\[rules\][^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing', r'\[rules\][^\n]*secret act interrupted by=scold',
                       r'\[rules\][^\n]*penance verdict=PUNISHED by=scold']))

add('rule_eat_wait', 'town', '禁止擅自吃：守着食盆等主人点头', '等主人允许才吃',
    '勾选「不准擅自吃东西」，把苹果放进面前的食盆。灵梦流口水等候时按住 R 选最上方的「准它吃」，看一份苹果从盆里送进嘴再吞下。', '约 20 秒', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=40, self_control=95, boldness=10,
           skills={'wait': 9, 'food_guard': 9}), *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=_YARD_VIEW, give=['minecraft:apple'],
    smoke=dict(ticks=700, expect=[r'\[rules\][^\n]*permitted rule=no_eating_unasked', r'\[meal\][^\n]*swallowed item=minecraft:apple'],
               forbid=[r'\[rules\][^\n]*breach rule=no_eating_unasked'], verify=_permitted_meal,
               commands=_rule_owner(9) + [(15, 'item replace block ~ ~ ~2 container.0 with minecraft:apple 1')] +
               [(t, 'execute if data block ~ ~ ~2 Items[{Slot:0b,id:"minecraft:apple",count:1}] '
                    f'run yukkuri scenario care_click {_rule_pet} serving') for t in range(20, 640, 5)] +
               [(660, 'yukkuri scenario tool_operator leave')]))

def _eat_caught(window, trace):
    """An impulsive but attached, middling pet that is caught at the bowl bows its apology, lies low and shivers, and the stroke forgives it."""
    catch = re.search(r'\[rules\][^\n]* t=(\d+) [^\n]*caught rule=no_eating_unasked evidence=sight', window)
    beats = _penance_beats(window, 'CAUGHT', 'no_eating_unasked')
    problem = _penance_problem(beats, ['startle', 'apology'], ['forgiven'])
    if problem:
        return problem
    if re.search(r'\[pet\][^\n]*owner return approach', window[catch.end():]):
        return 'After the catch the owner-return welcome must not play'
    # The bite is swallowed as before, but from the catch tick on no chewing or savouring face may show.
    if not re.search(r'\[meal\][^\n]* t=(\d+) [^\n]*swallowed item=minecraft:apple', window[catch.end():]):
        return 'The caught bite was never swallowed'
    return _pleased_between(trace, int(catch[1]), _answer_tick(window))


def _eat_struck(window, trace):
    """A timid pet caught at the bowl and hit twice by its owner cowers and pleads, takes the blows as its punishment (no flight, no angry puff), shows the punished beat; a timid same-owner bystander learns and cowers."""
    catch = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*caught rule=no_eating_unasked evidence=sight', window)
    if not catch:
        return 'Missing caught rule=no_eating_unasked'
    victim_id, catch_tick = catch[1], int(catch[2])
    beats = _penance_beats(window, 'CAUGHT', 'no_eating_unasked', victim_id)
    problem = _penance_problem(beats, ['startle', 'plea'], ['punished'])
    if problem:
        return problem
    if not re.search(rf'uuid={victim_id} [^\n]*penance begin entrance=CAUGHT [^\n]*posture=cower ', window):
        return 'A timid pet must cower and plead (posture=cower)'
    if not re.search(rf'uuid={victim_id} [^\n]*penance verdict=PUNISHED by=blow', window) or not re.search(rf'uuid={victim_id} [^\n]*penance end outcome=punished_blow', window):
        return 'The blow must be the verdict and the penance must end punished_blow'
    taken = re.findall(rf'\[threat\][^\n]*uuid={victim_id} [^\n]*struck stance=TAKEN [^\n]*cause=penance', window)
    if len(taken) != 2:
        return f'Both blows must be taken as punishment, got {len(taken)}'
    bystander_err = _bystander_check(window, 'bystander_cower', 'punished_blow')
    if bystander_err:
        return bystander_err
    return _pleased_between(trace, catch_tick, _answer_tick(window), victim_id)


def _eat_struck_commands():
    commands = _rule_owner(9) + [
        (11, f'data modify entity {_rule_bystander} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..16] UUID'),
        (12, 'scoreboard players set #eat_armed museum 0'), (12, 'scoreboard players set #eat_blow museum 0'),
        (12, 'scoreboard players set #eat_blow2 museum 0'), (15, 'item replace block ~ ~ ~2 container.0 with minecraft:apple 1'),
        # Stand south behind the bowl so Reimu faces the owner directly across it (mutual sight).
        (15, f'execute positioned ~0 ~ ~4 run yukkuri scenario tool_operator move'),
        (16, f'yukkuri scenario tool_operator look {_rule_pet}')]
    for tick in range(40, 2300, 20):
        commands += [
            # The first blow comes about 320 ticks after the catch is on record (the gasp and the plea are said, the pet lies low), the second 80 ticks later.
            # The observer stands in front of the pet when the blow lands (the pet may have walked to the bowl since the start).
            (tick, f'execute if score #eat_armed museum matches 16.. if score #eat_blow museum matches 0 run yukkuri scenario owner_at {_rule_pet} watch'),
            (tick, f'execute if score #eat_blow museum matches 4.. if score #eat_blow2 museum matches 0 run yukkuri scenario owner_at {_rule_pet} watch'),
            (tick, f'execute if score #eat_armed museum matches 16.. if score #eat_blow museum matches 0 store result score #eat_blow museum run yukkuri scenario care_click {_rule_pet} flick'),
            (tick, f'execute if score #eat_blow museum matches 4.. if score #eat_blow2 museum matches 0 store result score #eat_blow2 museum run yukkuri scenario care_click {_rule_pet} flick'),
            (tick + 1, f'execute if score #eat_armed museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_eating_unasked",Guilt:"EXPOSED"}} run scoreboard players set #eat_armed museum 1'),
            (tick + 2, 'execute if score #eat_armed museum matches 1.. run scoreboard players add #eat_armed museum 1'),
            (tick + 3, 'execute if score #eat_blow museum matches 1.. run scoreboard players add #eat_blow museum 1'),
            (tick + 4, 'execute if score #eat_blow museum matches 28.. run yukkuri scenario tool_operator leave')]
    return [*commands, (2390, 'yukkuri scenario tool_operator leave')]


# The pet is caught breaking the eating rule with the owner in view; a stroke (one to two steps after the catch is on record) forgives it.
_eat_commands = _rule_owner(9) + [
    (12, 'scoreboard players set #eat_armed museum 0'), (12, 'scoreboard players set #eat_rub museum 0'),
    (15, 'item replace block ~ ~ ~2 container.0 with minecraft:apple 1'),
    # Stand south behind the bowl so Reimu faces the owner directly across it (mutual sight).
    (15, f'execute positioned ~0 ~ ~4 run yukkuri scenario tool_operator move'),
    (16, f'yukkuri scenario tool_operator look {_rule_pet}')]
for _tick in range(40, 2300, 20):
    _eat_commands += [
        # The stroke comes about 540 ticks after the catch is on record: the gasp, the apology and the oath are said and the pet is lying low and shivering.
        (_tick, f'execute if score #eat_armed museum matches 27.. if score #eat_rub museum matches 0 run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick, f'execute if score #eat_armed museum matches 27.. if score #eat_rub museum matches 0 store result score #eat_rub museum run yukkuri scenario care_click {_rule_pet} rub'),
        (_tick + 1, f'execute if score #eat_armed museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_eating_unasked",Guilt:"EXPOSED"}} run scoreboard players set #eat_armed museum 1'),
        (_tick + 2, 'execute if score #eat_armed museum matches 1.. run scoreboard players add #eat_armed museum 1'),
        (_tick + 3, 'execute if score #eat_rub museum matches 1.. run scoreboard players add #eat_rub museum 1'),
        (_tick + 4, 'execute if score #eat_rub museum matches 28.. run yukkuri scenario tool_operator leave')]
_eat_commands.append((2390, 'yukkuri scenario tool_operator leave'))
add('rule_eat_caught', 'town', '禁止擅自吃：当场被抓', '禁止擅自吃：当场被抓',
    '给灵梦勾上「不准擅自吃东西」，把苹果放进食盆，站着看它。它忍不住偷吃，一看见你就僵住，随后认错发抖，等你发落：按住 R 选「原谅它（摸摸）」是原谅，训斥是惩罚。', '约 1 分钟', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        # Hungry enough that it seldom holds back, and not yet starving (from 10 on the rule no longer binds it).
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=24, self_control=20, boldness=50, attachment=80, intelligence=30),
        *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=_YARD_VIEW, give=['minecraft:apple'],
    smoke=dict(ticks=2400, commands=_eat_commands, verify=_eat_caught, verify_trace=True, forbid=[r'penance abandoned'],
               expect=[r'\[rules\][^\n]*owner told how=broken rule=no_eating_unasked', r'\[rules\][^\n]*obedience reason=indulged',
                       r'\[rules\][^\n]*breach rule=no_eating_unasked', r'\[rules\][^\n]*caught rule=no_eating_unasked evidence=sight']))

def _eat_badge(window, trace):
    """A silver pet caught at the bowl whose owner takes its badge: that is the punishment, performed by the penance itself, and the owner has it."""
    beats = _penance_beats(window, 'CAUGHT', 'no_eating_unasked')
    problem = _penance_problem(beats, ['startle', 'apology'], ['badge_lost'])
    if problem:
        return problem
    shifts = re.findall(r'\[rules\][^\n]*obedience reason=(caught|scold|badge_taken) [^\n]*shift=(-?\d+) -> (-?\d+)', window)
    gains = {reason: int(after) - int(before) for reason, before, after in shifts}
    return None if gains == {'caught': 4, 'scold': 4, 'badge_taken': 2} else f'Unexpected lessons {gains}'


add('rule_eat_badge', 'house', '禁止擅自吃：被抓后没收徽章', '禁止擅自吃：被抓后没收徽章',
    '给戴银章的灵梦勾上「不准擅自吃东西」，把苹果放进食盆，站着看它。它偷吃被你看见时，物品栏上方写出它违反了哪条；伏下认错时按住 R 选「没收徽章」：它大哭求还，章到了你手里。想还给它，拿着章右键它就别回去。', '约 1 分钟', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=24, self_control=20, boldness=50, attachment=80, intelligence=30, grade=2),
        *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=_YARD_VIEW, give=['minecraft:apple'],
    smoke=dict(ticks=2400, commands=[(tick, command.replace(f'care_click {_rule_pet} rub', f'care_click {_rule_pet} confiscate_badge_own'))
                                     for tick, command in _eat_commands], verify=_eat_badge, verify_trace=True, forbid=[r'penance abandoned', r'confiscate_react'],
               expect=[r'\[rules\][^\n]*owner told how=broken rule=no_eating_unasked', r'\[rules\][^\n]*penance verdict=PUNISHED by=badge',
                       r'\[badge\][^\n]*confiscated by=player [^\n]*grade=SILVER', r'\[rules\][^\n]*penance end outcome=punished_badge']))

add('rule_eat_struck', 'town', '禁止擅自吃：被抓后挨打', '禁止擅自吃：被抓后挨打',
    '给灵梦勾上「不准擅自吃东西」，把苹果放进食盆，站着看它。它偷吃被你看见，伏下认错时弹它两下额头：它不逃也不鼓脸，缩成一团老实受罚；旁边胆小的魔理沙看见了，也吓得缩起来。', '约 1 分钟', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=24, self_control=20, boldness=10, attachment=80, intelligence=30),
        *own('rule_pet'), home('rule_pet', 0, -4),
        yk('marisa', -2, 1, 'rule_bystander', label='旁观的胆小同伴', nutrition=85, self_control=75, boldness=15, attachment=70,
           extra='YukkuriDailyLife:{Boredom:0,Cooldown:2400}'),
        *own('rule_bystander'), home('rule_bystander', -2, 1)],
    env=DAY, vantage=_YARD_VIEW, give=['minecraft:apple'],
    smoke=dict(ticks=2400, commands=_eat_struck_commands(), verify=_eat_struck, verify_trace=True,
               forbid=[r'penance abandoned', r'\[threat\][^\n]*struck stance=(?!TAKEN)',
               r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
               expect=[r'\[rules\][^\n]*breach rule=no_eating_unasked', r'\[rules\][^\n]*caught rule=no_eating_unasked evidence=sight']))

add('rule_yard', 'town', '禁止出院子：走到院边又回头', '不准出院子',
    '在互动轮盘中心的档案窗家规页勾选「不准出院子」。窝外八格是界线，看爱散步的魔理沙在边上张望，或趁主人转身时越界。', '约 1～2 分钟',
    [*shed(0, -4), yk('marisa', 0, 2, 'rule_pet', lead=True, self_control=85, boldness=80),
     *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 6, 180, 20),
    smoke=dict(ticks=2600, commands=[*_rule_owner(5, 20), (2550, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[rules\][^\n]*tempted rule=no_leaving_yard', r'\[rules\][^\n]*(?:hold reaction|breach) rule=no_leaving_yard'], forbid=[r'\[body\][^\n]* invariant\b']))


def elopement_result(log, sid, prior_returns):
    pet, wild = (_uuid_text(sid, role) for role in ('pet', 'wild'))
    point = r'\(([-.\d]+), ([-.\d]+), ([-.\d]+)\)'
    stage, returns = '', prior_returns
    last_return = None
    for line in log.splitlines():
        if '[rules]' not in line:
            continue
        if f'uuid={wild} ' in line and f'tryst approach pet={pet} ' in line:
            stage = 'approaching'
        call = re.search(rf'uuid={wild} t=(\d+) [^\n]*tryst call pet={pet} at={point} yard={point} spoke=true', line)
        if call and stage == 'approaching':
            tick, wx, _, wz, hx, _, hz = map(float, call.groups())
            if math.hypot(wx-hx, wz-hz) <= 8 or last_return is not None and tick-last_return < 3000:
                return 'The wild partner must come back to the yard edge on a separate visit'
            stage = 'called'
        elif f'uuid={pet} ' in line:
            if 'breach rule=no_leaving_yard watched=false ' in line and stage == 'called':
                stage = 'crossed'
            met = re.search(rf't=(\d+) [^\n]*tryst met partner={wild} petAt={point} wildAt={point}', line)
            if met and stage == 'crossed':
                met_tick, px, py, pz, wx, wy, wz = map(float, met.groups())
                if min(math.hypot(px-hx, pz-hz), math.hypot(wx-hx, wz-hz)) <= 8 or math.dist((px, py, pz), (wx, wy, wz)) > 1.5:
                    return 'The pet and its caller must actually meet outside the yard'
                stage = 'met'
            draw = re.search(rf't=(\d+) [^\n]*departure opportunity partner={wild} visits=(\d+) chance=(\S+) roll=(\S+) '
                             r'[^\n]* bond=(-?\d+) ownerTrust=(-?\d+)', line)
            if draw and stage == 'met':
                draw_tick, n, chance, roll, bond, trust = map(float, draw.groups())
                if draw_tick - met_tick < 80:
                    return 'The pair must spend the tryst together before deciding'
                if prior_returns and 'pressure=100.0 neglect=100 attachment=0 obedience=0 selfControl=0 ' not in line:
                    return 'The eligible opportunity must show the neglected pet’s staged values'
                pull = min(1, max(0, (bond-trust)/30)) if n >= 2 else 0
                if n != returns or not math.isclose(chance, pull*pull*(3-2*pull)):
                    return 'The departure opportunity did not use the saved returns and current bond'
                stage = 'accepted' if roll < chance else 'staying'
            returned = re.search(rf'uuid={pet} t=(\d+) [^\n]*tryst returned partner={wild} visits=(\d+) bond=-?\d+ petAt={point} yard={point}', line)
            if returned:
                tick, n, px, _, pz, yard_x, _, yard_z = map(float, returned.groups())
                if (stage not in ('staying', 'accepted') or n != returns + 1 or tick <= draw_tick or
                        (yard_x, yard_z) != (hx, hz) or math.hypot(px-hx, pz-hz) > 2.02):
                    return 'A counted return needs its own invitation, unwitnessed breach, meeting and physical homecoming'
                if not prior_returns:
                    return None
                last_return = tick
                returns += 1
            if f'departure started partner={wild} ' in line:
                if not prior_returns or stage != 'accepted':
                    return 'The departure needs a fresh accepted meeting with the staged partner'
                stage = 'leaving'
            if 'departure ended reason=' in line and ' reason=arrived ' not in line:
                stage = ''
    if not prior_returns:
        return 'Missing the first secret tryst and return'
    if stage != 'leaving':
        return 'Missing the departure after the new invitation'
    issued = re.search(rf'uuid={pet} [^\n]*issued grade=NONE -> BRONZE [^\n]*serial=([\w-]+)', log)
    arrival = re.search(rf'uuid={pet} [^\n]*departure ended reason=arrived partner={wild} petAt={point} wildAt={point}', log)
    if not (issued and arrival):
        return 'Missing the issued token or joint arrival for the staged pair'
    px, py, pz, wx, wy, wz = map(float, arrival.groups())
    if min(math.hypot(px-hx, pz-hz), math.hypot(wx-hx, wz-hz)) <= 24 or math.dist((px, py, pz), (wx, wy, wz)) > 4:
        return 'The two bodies did not arrive together beyond their yard'
    events = re.findall(rf'uuid={pet} [^\n]*? (departure started partner=|departure ended reason=arrived|changed from=pet to=wild_family cause=eloped|disqualified cause=eloped|eloped partner=)', log)
    if events != ['departure started partner=', 'departure ended reason=arrived', 'changed from=pet to=wild_family cause=eloped', 'disqualified cause=eloped', 'eloped partner=']:
        return f'Expected one joint departure, arrival, release and permanent verdict in order, got {events}'
    if not re.search(rf'uuid={pet} [^\n]*eloped partner={wild} [^\n]*identity=wild_family token=BRONZE serial={issued[1]}\b', log):
        return 'Former pet did not retain the issued physical badge'


def elopement_readout(readout, prior_returns):
    identities = re.findall(r'\bidentity:\{[^}]*\bkind:"([a-z_]+)"[^}]*\bowner:"([^"]*)",pet_grade:"([a-z]+)"', readout)
    wild = ('wild_family', '', 'none')
    reimu = wild if prior_returns else ('pet', '2d4c7192-2a6d-4da4-9f94-c82721b9de87', 'bronze')
    if identities != [reimu, wild]:
        return f'Expected the staged identities and grades {[reimu, wild]}, got {identities}'


_elope_yard = [
    box(-18, -1, -8, 22, -1, 7, 'minecraft:grass_block'), box(-18, 0, -8, 22, 5, 7, 'minecraft:air'),
    *(box(-18, 0, z, 22, 0, z, 'minecraft:oak_fence') for z in (-8, 7)),
    *(box(x, 0, -8, x, 0, 7, 'minecraft:oak_fence') for x in (-18, 22)),
    box(-2, 0, -8, -2, 0, -6, 'minecraft:oak_fence'), box(-2, 0, 5, -2, 0, 7, 'minecraft:oak_fence'),
    box(-2, -1, -5, -2, -1, 4, 'minecraft:coarse_dirt'),
    box(1, 0, 18, 3, 7, 20, 'minecraft:oak_planks')]
# The roofs cover each nest entrance. Their posts sit on the back rail, clear of the callers' eye-level route.
for _x in (-10, 18):
    _elope_yard += [*(box(x, 0, -8, x, 2, -8, 'minecraft:oak_log') for x in (_x-2, _x+2)),
                    box(_x-2, 3, -8, _x+2, 3, -4, 'minecraft:oak_planks'), block(_x, 0, -6, 'mcyukkuri:yukkuri_nest[facing=south]'),
                    block(_x, 0, 5, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"minecraft:apple",count:32}]}'),
                    block(_x, 0, 6, 'mcyukkuri:waterer{Water:8}'), block(_x+1, 0, 6, 'mcyukkuri:yukkuri_toilet')]

for _sid, _title, _returns, _pet_bond, _pet_boldness, _watch in (
        ('elope', '被勾引，偷偷私会', 0, 30, 20, '灵梦平时不爱走远，却很喜欢篱笆外的魔理沙。看魔理沙从右侧招呼、灵梦从左院溜出去贴贴，又独自回窝。'),
        # Neglected for long, attached to nobody at home, without self-control and well past its trust in the owner in its bond: each
        # factor of the departure chance is full, so this pet leaves at the first tryst.
        ('elope_leave', '跟野生伴侣离家', 2, 40, 95, '两只已有两次私会。看冷落已久的灵梦再次应邀越界，回望原窝，随魔理沙走向右侧远窝，再核对灵梦的原铜章和归属。')):
    _pet, _wild = sel('pet'), sel('wild')
    _wild_bond = 8 + 6 * _returns
    _restraint, _neglect = (0, 100) if _returns else (5, 85)
    _history = ',Conscience:{Trysts:[{Partner:' + uuid_nbt(uid(_sid, 'wild')) + ',Returns:2}]}' if _returns else ''
    add(_sid, 'town', _title, _title,
        '先在互动轮盘中心的档案窗家规页告诉灵梦「不准出院子」，再退到远台。' + _watch, '约 1～5 分钟，可用倍速观察', [
            *_elope_yard,
            yk('reimu', -7, -1, 'pet', label='家养灵梦', lead=True, uuid=uid(_sid, 'pet'), self_control=_restraint, boldness=_pet_boldness,
               attachment=_restraint, kin='PentUp:100f', extra=f'YukkuriPet:{{Neglect:{_neglect},Obedience:-50{_history}}}', **pair_ready()),
            yk('marisa', 5, 0, 'wild', label='野生魔理沙', uuid=uid(_sid, 'wild'), boldness=90, kin='PentUp:100f,Recovery:24000', **pair_ready()),
            *own('pet'), f'yukkuri scenario badge {_pet} bronze false',
            f'yukkuri status relate {_pet} {_wild} {_pet_bond}', f'yukkuri status relate {_wild} {_pet} {_wild_bond}',
            home('pet', -10, -6), home('wild', 18, -6)],
        env=DAY, vantage=(2, 19, 180, 24, 8), give=['mcyukkuri:field_notebook', 'mcyukkuri:household_guard', 'minecraft:oak_planks 8'],
        reads=[('读私会次数', f'data get entity {_pet} YukkuriPet.Conscience.Trysts'),
               ('读灵梦归属', f'yukkuri status {_pet} raw'), ('读魔理沙归属', f'yukkuri status {_wild} raw')],
        smoke=dict(ticks=6000, commands=[(1, 'yukkuri scenario tool_operator enter'),
                                         (2, f'yukkuri scenario owner_at {_pet} watch'), (3, f'yukkuri scenario house_rules {_pet} 5'),
                                         (4, 'execute positioned ~ ~ ~-32 run yukkuri scenario tool_operator move'),
                                         # Assigning the smoke player clears neglect for the new household.
                                         (4, f'data modify entity {_pet} YukkuriPet.Neglect set value {_neglect}'),
                                         (5999, 'yukkuri scenario tool_operator leave')],
                   expect=[r'\[rules\][^\n]*tryst call pet=[^\n]*spoke=true'],
                   forbid=[r'cause=lost_contact', r'\[badge\][^\n]*revoked grade='] + ([] if _returns else [r'departure started partner=', r'cause=eloped']),
                   readout=[f'yukkuri status {actor} raw' for actor in (_pet, _wild)],
                   verify=lambda log, sid=_sid, n=_returns: elopement_result(log, sid, n),
                   verify_readout=lambda readout, n=_returns: elopement_readout(readout, n)))


def certify_smoke(target, *expected, ticks=1600, outcome=0, also=(), hall=False):
    """The scripted owner looks now and then whether the examiner asks for a command of the wheel and gives that one. For bronze it walks
    between two spots, so every call comes from a distance and every stay is left alone; for silver it stands by and points to either side."""
    pet, silver = sel('pet'), target == 'SILVER'
    spots = ((3.5, .5, 2), (-5, .5, 2)) if hall else ((-1, 9), (5, 1))
    if silver: owner = [(56 if hall else 20, _owner_to(*((-2, -2.4, 2) if hall else (0, 6))))]
    else: owner = [(t, _owner_to(*spots[t // 260 % 2])) for t in range(280 if hall else 20, ticks - 20, 260)]
    clicks = [(t, f'yukkuri scenario care_click {pet} exam_asked') for t in range(60, ticks - 40, 40)]
    finger = [(t, _look_op('pet', 2.4 if (t // 90) % 2 else -2.4, 2.8 if hall else 3.2)) for t in range(75, ticks - 20, 90)] if silver else []
    # In the real hall the owner signs up over the counter; on the bare ground the examiner is booked directly.
    booking = [*counter_owner_setup(), (5, f'item replace entity {_COUNTER_OWNER} hotbar.1 with minecraft:emerald 4'),
               *counter_action(40, 'open', 1), *counter_action(44, 'certify', 1)] if hall else [
        (1, 'yukkuri scenario tool_operator enter'), (45, f'yukkuri scenario certify {sel("judge")} {pet}')]
    return dict(ticks=ticks, commands=[*booking, *owner, *also, *clicks, *finger,
                                       (ticks - 10, 'yukkuri scenario tool_operator leave')],
                expect=[rf'\[exam\][^\n]*action=start [^\n]*target={target}\b',
                        rf'\[exam\][^\n]*action=look target={target}\b',
                        *expected, rf'\[exam\][^\n]*action=result [^\n]*outcome={outcome}\b',
                        rf'\[exam\][^\n]*action=end target={target} reason=result\b'],
                forbid=[r'\[exam\][^\n]*action=interrupt'],
                readout=[f'data get entity {pet} YukkuriPet.History'])


def gold_smoke(*expected, ticks=3600, outcome=0, hall=False, box=(3.5, .5, 5.5), rules=129, forbid=()):
    """The scripted owner stands by, goes off and turns its back while the cookie lies there, and points first at the stick, then at the chest."""
    pet = sel('pet')
    cookie, stick = (f'@e[type=item,nbt={{Item:{{id:"minecraft:{what}",components:{{"minecraft:custom_data":{{ExamProp:1b}}}}}}}},distance=..24,limit=1]'
                     for what in ('cookie', 'stick'))
    near, away, beyond = ((-2, -2.4, 2), (6, 1, 2), (12, 2, 1)) if hall else ((0, 6), (0, 11), (0, 0, 22))
    turns = [line for t in range(120, ticks - 60, 40) for line in (
        (t, f'execute if entity {cookie} run ' + _owner_to(*away)),
        (t + 1, f'execute if entity {cookie} run ' + _finger(*beyond)),
        (t + 2, f'execute if entity {stick} at {pet} unless entity @p[name=MuseumOperator,distance=..4] run yukkuri scenario owner_at {pet} watch'),
        (t + 3, f'execute at {stick} run yukkuri scenario tool_operator look_pos'),
        (t + 4, f'yukkuri scenario care_click {pet} exam_asked'),
        (t + 5, f'execute unless entity {cookie} unless entity {stick} run ' + _finger(*box)))]
    told = (14, f'yukkuri scenario house_rules {pet} {rules}')
    booking = [*counter_owner_setup(), (5, f'item replace entity {_COUNTER_OWNER} hotbar.1 with minecraft:emerald 4'), told,
               *counter_action(40, 'open', 1), *counter_action(44, 'certify', 1)] if hall else [
        (1, 'yukkuri scenario tool_operator enter'), *_owner_assign('pet'), told, (45, f'yukkuri scenario certify {sel("judge")} {pet}')]
    return dict(ticks=ticks, commands=[*booking, (56 if hall else 20, _owner_to(*near)), *turns, (ticks - 10, 'yukkuri scenario tool_operator leave')],
                expect=[r'\[exam\][^\n]*action=start [^\n]*target=GOLD\b', *expected,
                        rf'\[exam\][^\n]*action=result [^\n]*outcome={outcome}\b', r'\[exam\][^\n]*action=end target=GOLD reason=result\b'],
                forbid=[r'\[exam\][^\n]*action=interrupt', *forbid], readout=[f'data get entity {pet} YukkuriPet.History'])


def gold_candidate(x=0, z=3, obedience=50, **place):
    """Brought up well: patient, obedient, kind, and taught to greet, to eat politely, to read the finger and to tidy."""
    traits = dict(attachment=80, intelligence=80, self_control=95, friendliness=80, boldness=45, nutrition=80, grade=2,
                  skills=dict.fromkeys(('wait', 'read_hand', 'greeting', 'food_guard', 'tidying'), 9))
    return yk('reimu', x, z, 'pet', label='灵梦', lead=True, **{**traits, **place}).replace(',Worn:1b,', f',Obedience:{obedience},Worn:1b,', 1)


def silver_candidate(intelligence, practised, x=0, z=3, **place):
    return yk('reimu', x, z, 'pet', **place, label='灵梦', lead=True, attachment=75, intelligence=intelligence, self_control=95, nutrition=70,
              grade=1, skills={'wait': practised, 'read_hand': practised, 'counting': 9}, cap=4 if intelligence > 30 else 3)


_CERTIFY_VIEW = dict(env={'time': 'dawn'}, vantage=(0, 5),
                     reads=[('读考生档案', f'data get entity {sel("pet")} YukkuriPet'),
                            ('读考生技能', f'data get entity {sel("pet")} YukkuriSkills')])


_COUNTER_HALL = 'place template mcyukkuri:village/plains/badge_hall ~-10 ~-1 ~-23'
_COUNTER_CLERK = '@e[type=mcyukkuri:caretaker_sister,nbt={SiteRole:"badge_counter"},distance=..30,limit=1]'
_COUNTER_OWNER = '@p[name=MuseumOperator,distance=..40]'
_COUNTER_STAND = '~-3.5 ~2 ~0.5'
_COUNTER_MENU = 'yukkuri scenario exam_counter'
_COUNTER_PET = sel('pet')
_COUNTER_BRONZE = 'mcyukkuri:bronze_yukkuri_badge'


def counter_subject(sid, wait_points):
    return yk('reimu', -2, 1, 'pet', dy=2, label='灵梦', lead=True, attachment=75, boldness=25, grade=1,
              uuid=uid(sid, 'pet'), skills={'wait': wait_points, 'toilet': 5, 'greeting': 2, 'counting': 5}, cap=4)


def counter_owner_setup():
    return [(1, f'execute positioned {_COUNTER_STAND} run yukkuri scenario tool_operator enter'),
            *((2, f'execute as {_COUNTER_OWNER} run {command}') for command in own('pet'))]


def counter_action(tick, action, result, check=''):
    command = f'{_COUNTER_MENU} {action}' + (f' {_COUNTER_CLERK}' if action == 'open' else '')
    key = f'#counter_{tick}'
    return [(tick, f'execute store result score {key} museum run {command}'),
            (tick + 1, f'execute if score {key} museum matches {result} {check}run say COUNTER_OK_{tick}')]


def counter_reissue_smoke():
    dropped = f'type=item,nbt={{Item:{{id:"{_COUNTER_BRONZE}"}}}},distance=..8'
    drop = f'@e[{dropped},limit=1]'
    ground_serial = f'entity {drop} Item.components."minecraft:custom_data".BadgeSerial'
    return dict(ticks=180, commands=[
        *counter_owner_setup(),
        (3, f'execute as {_COUNTER_OWNER} run yukkuri scenario badge {_COUNTER_PET} bronze true'),
        (4, f'data modify storage mcylab:counter serial set from entity {_COUNTER_PET} YukkuriPet.Serial'),
        (4, block(19, 0, 0, 'mcyukkuri:exam_podium[facing=east]')),
        (4, human('caretaker_brother', 20, 0, 'decoy_judge', 3)),
        (4, 'execute if block ~-2 ~2 ~ mcyukkuri:exam_podium[facing=south] run say COUNTER_PODIUM_AT_DESK'),
        *counter_action(6, 'open', 1),
        *counter_action(8, 'certify', 0, 'if score #counter_6 museum matches 1 '),
        *counter_action(10, 'reissue', 0, 'if score #counter_6 museum matches 1 '),
        (11, f'execute store success score #counter_changed museum run data modify storage mcylab:counter serial '
             f'set from entity {_COUNTER_PET} YukkuriPet.Serial'),
        (12, f'execute if score #counter_6 museum matches 1 if score #counter_changed museum matches 0 if items entity {_COUNTER_OWNER} hotbar.0 {_COUNTER_BRONZE} '
             'run say COUNTER_UNFUNDED_INTACT'),
        (12, f'item replace entity {_COUNTER_OWNER} hotbar.1 with minecraft:emerald'),
        *counter_action(14, 'reissue', 1, f'if items entity {_COUNTER_OWNER} hotbar.1 {_COUNTER_BRONZE} '),
        *counter_action(16, 'close', 1),
        (17, f'gamemode creative {_COUNTER_OWNER}'),
        (18, f'execute if score #counter_14 museum matches 1 run yukkuri scenario shop_stock_click {_COUNTER_PET}'),
        (19, f'execute if items entity {_COUNTER_OWNER} hotbar.0 {_COUNTER_BRONZE} '
             f'if data entity {_COUNTER_PET} YukkuriPet{{Grade:1,Worn:0b}} run say COUNTER_STALE_REFUSED'),
        (20, 'yukkuri scenario tool_operator select 1'),
        (21, f'execute if score #counter_14 museum matches 1 run yukkuri scenario shop_stock_click {_COUNTER_PET}'),
        (22, f'execute unless items entity {_COUNTER_OWNER} hotbar.1 {_COUNTER_BRONZE} '
             f'if data entity {_COUNTER_PET} YukkuriPet{{Grade:1,Worn:1b}} run say COUNTER_PINNED'),
        (24, f'item replace entity {_COUNTER_OWNER} hotbar.1 with minecraft:emerald 2'),
        *((24, f'item replace entity {_COUNTER_OWNER} {slot} with minecraft:stone 64')
          for slot in [*(f'hotbar.{i}' for i in range(2, 9)), *(f'inventory.{i}' for i in range(27))]),
        *counter_action(30, 'open', 1),
        *counter_action(32, 'reissue', 1),
        (33, f'execute store result score #counter_drops museum if entity @e[{dropped}]'),
        (33, f'data modify storage mcylab:counter serial set from entity {_COUNTER_PET} YukkuriPet.Serial'),
        (33, f'execute store success score #counter_changed museum run data modify storage mcylab:counter serial set from {ground_serial}'),
        (34, f'execute if score #counter_drops museum matches 1 if entity @e[type=item,nbt={{Item:{{id:"{_COUNTER_BRONZE}",count:1}}}},distance=..8] '
             f'if score #counter_changed museum matches 0 if data {ground_serial} if entity @p[name=MuseumOperator,distance=..40,gamemode=creative] '
             f'if data entity {_COUNTER_PET} YukkuriPet{{Grade:1,Worn:0b}} '
             f'if data entity {_COUNTER_OWNER} Inventory[{{Slot:1b,id:"minecraft:emerald",count:1}}] run say COUNTER_GROUND_DROP'),
        (34, 'execute positioned ~-0.5 ~4.5 ~2.5 if entity @e[type=minecraft:item_frame,distance=..0.5,'
             'nbt={Item:{id:"mcyukkuri:bronze_yukkuri_badge",count:1}}] run say COUNTER_TRAY_INTACT'),
        *counter_action(36, 'close', 1),
        (47, f'execute store result score #counter_pickup museum run yukkuri scenario tool_operator pick_up {drop}'),
        (48, f'execute if score #counter_pickup museum matches 0 if entity {drop} run say COUNTER_FULL_PICKUP_REFUSED'),
        (49, f'item replace entity {_COUNTER_OWNER} hotbar.2 with minecraft:air'),
        (50, f'execute store result score #counter_pickup museum run yukkuri scenario tool_operator pick_up {drop}'),
        (51, f'execute if score #counter_pickup museum matches 1 unless entity {drop} '
             f'if items entity {_COUNTER_OWNER} hotbar.2 {_COUNTER_BRONZE} run say COUNTER_PICKED_UP'),
        (52, 'yukkuri scenario tool_operator leave')],
        expect=[*(f'COUNTER_OK_{tick}' for tick in (6, 8, 10, 14, 16, 30, 32, 36)),
                'COUNTER_UNFUNDED_INTACT', 'COUNTER_STALE_REFUSED', 'COUNTER_PINNED', 'COUNTER_GROUND_DROP', 'COUNTER_TRAY_INTACT',
                'COUNTER_FULL_PICKUP_REFUSED', 'COUNTER_PICKED_UP', 'COUNTER_PODIUM_AT_DESK',
                r'\[exam\][^\n]*action=counter_refused [^\n]*reason=no_fee\b',
                r'\[badge\][^\n]*reissued [^\n]*fee=1 [^\n]*grade=BRONZE destination=inventory remaining=0',
                r'\[badge\][^\n]*reissued [^\n]*fee=1 [^\n]*grade=BRONZE destination=ground remaining=1'],
        forbid=[r'\[exam\][^\n]*action=start ', r'\[exam\][^\n]*action=counter_refused [^\n]*reason=no_hall\b'])


_counter_reissue = 'badge_counter_reissue'
add(_counter_reissue, 'town', '在会馆柜台补发徽章，再给它别上', '会馆柜台补发徽章',
    '从柜台外侧右键姐姐，选灵梦并补发，再试旧铜章和新铜章。旧章保留在原处，只有新章能别回去。',
    '当面办理', [_COUNTER_HALL, counter_subject(_counter_reissue, 5), *own('pet'),
                f'execute if entity @s[type=minecraft:player] run yukkuri scenario badge {_COUNTER_PET} bronze true'],
    env=DAY, vantage=(-3, -2, 0, 10, 2), give=['minecraft:emerald'],
    reads=_CERTIFY_VIEW['reads'], smoke=counter_reissue_smoke())


_PLAZA = 'badge_plaza'
_PLAZA_TITLE = '佩章的油库里逛到广场停一停'
_PLAZA_KEEPER, _PLAZA_YARD_PET = 'plaza_keeper', 'plaza_yard_pet'
# kind, name, x, grade, z, and the x of its nest up the lane
_PLAZA_WEARERS = [('reimu', 'plaza_reimu', 2, 4, -2), ('marisa', 'plaza_marisa', 2, 3, 0)]


def _plaza_pos(x, z):
    town_x, town_z = BY_ID['town'].anchor
    return (((town_x + x) & 0x3ffffff) << 38 | ((town_z + z) & 0x3ffffff) << 12 | FEET) - (1 << 64)


def _plaza_wearer(kind, name, x, grade, z=-6):
    serial = uuid_nbt(uid(_PLAZA, name + '_serial'))
    examiner = uuid_nbt(uid(_PLAZA, 'previous_examiner'))
    history = ','.join(f'{{Type:8,Time:{g - grade - 1}L,Result:{g},Outcome:0,Examiner:{examiner},Items:""}}'
                       for g in range(1, grade + 1))
    return [
        yk(kind, x, z, name, grade=grade, uuid=uid(_PLAZA, name), friendliness=88, boldness=70, attachment=22,
           skills=dict.fromkeys(('wait', 'toilet', 'counting', 'food_guard', 'greeting'), 9), cap=9,
           nutrition=100, extra='YukkuriDailyLife:{Boredom:90,Affection:45}')
        .replace('Worn:1b,IssuedAt:0L,Source:3,Cooldown:0,History:[]',
                 f'Worn:1b,IssuedAt:-1L,Source:8,Cooldown:0,History:[{history}],Serial:{serial},Issuer:{examiner}'),
        f'data modify entity {sel(name)} {OWNED} set value {{Use:"companion",Owner:{uuid_nbt(uid(_PLAZA, "pet_owner"))}}}',
        f'execute if entity @s[type=minecraft:player] run {own(name)[1]}',
    ]


def _plaza_yard(with_pet=True):
    return [
        box(2, 0, -20, 8, 2, -12, 'minecraft:air'),
        box(2, 0, -20, 8, 0, -20, 'minecraft:oak_fence[east=true,west=true]'),
        *(box(x, 0, -19, x, 0, -13, 'minecraft:oak_fence[north=true,south=true]') for x in (2, 8)),
        box(2, 0, -12, 3, 0, -12, 'minecraft:oak_fence[east=true,west=true]'),
        box(7, 0, -12, 8, 0, -12, 'minecraft:oak_fence[east=true,west=true]'),
        block(4, 0, -18, 'mcyukkuri:food_bowl'),
        block(6, 0, -18, 'mcyukkuri:yukkuri_nest[facing=south]'),
        'summon minecraft:marker ~5.5 ~ ~-16.5 {Rotation:[180f,0f],Tags:["mcy_no_carton","mcy_yard_pet_spawned"],'
        'data:{Low:[-2,-1,-2],High:[2,3,4]}}',
        human('caretaker_sister', 5, -17, _PLAZA_KEEPER, 0, yaw=0, label='院主')[:-1]
        + f',UUID:{uuid_nbt(uid(_PLAZA, _PLAZA_KEEPER))},HumanHome:{_plaza_pos(5, -17)}L,YardBowl:{_plaza_pos(4, -18)}L}}',
        *(_plaza_companion(_PLAZA_YARD_PET, yk('reimu', 4, -15, _PLAZA_YARD_PET, uuid=uid(_PLAZA, _PLAZA_YARD_PET), label='院宠',
                                                lead=True, nutrition=100, energy=100, boldness=35, attachment=80,
                                                extra='YukkuriDailyLife:{Boredom:95,Affection:60,Cooldown:2400}')) if with_pet else []),
    ]


def _plaza_companion(name, line, keeper=_PLAZA_KEEPER):
    """The keeper's own companion."""
    owner = uuid_nbt(uid(_PLAZA, keeper))
    return [line, f'data modify entity {sel(name)} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{owner}}}']


add(_PLAZA, 'town', _PLAZA_TITLE, _PLAZA_TITLE,
    '两只佩章宠物从街巷各自散步，可能在白篷西边停步。院主也可能牵着无章院宠过来，看佩章者的章色，然后各自继续走。',
    '约 1 分钟', [
        'place template mcyukkuri:village/plains/badge_hall ~-13 ~-1 ~-11',
        *_plaza_yard(),
        *(line for wearer in _PLAZA_WEARERS for line in _plaza_wearer(*wearer)),
    ], env=DAY, vantage=(-1, 1, -102, 10),
    reads=[('读灵梦的徽章档案', f'data get entity {sel("plaza_reimu")} YukkuriPet'),
           ('读魔理沙的徽章档案', f'data get entity {sel("plaza_marisa")} YukkuriPet'),
           ('读院宠的牵引与状态', f'yukkuri status {sel(_PLAZA_YARD_PET)} raw')])

_RING = 'badge_plaza_stray'
_RING_HOLDER = 'ring_holder'
# The keeper is its own slot: 'plaza_keeper' hashes to the third of the three bench cells the plaza keeps, while 'plaza_owner'
# hashes to the second, the north bench whose sitter faces the paving the pet rests on.
_RING_KEEPER = 'plaza_owner'
# name, kind, x, z, label, values. The scene starts where its play does: ring_cocky and ring_voided stand on the ring cells
# their own numbers send them to (boldness 90 leaves no shyness, so their ring gap is 1 and the nearest stand outside the
# paving is the cell they start on), facing the paving where the badged pet rests within BadgeSocial SCAN_RADIUS (8); the
# voided badge is read as no badge. Both are bold and low in self-control, so whichever sighting turns into an arc sneers.
# ring_timid starts far off on the east side, in the camera's view across the plaza: its own shyness keeps it at a gap of five
# and its drive under it, so it only logs the decision and strolls where it is.
_RING_STRAYS = [
    ('ring_cocky', 'reimu', 2, -5, '嚣张的流浪油', dict(nutrition=90, friendliness=5, boldness=90, self_control=20)),
    ('ring_timid', 'marisa', 11, -7, '胆小的流浪油', dict(nutrition=60, friendliness=90, boldness=15, self_control=70)),
    ('ring_voided', 'reimu', 6, -5, '戴作废章的嚣张前宠物', dict(nutrition=90, friendliness=5, boldness=90, self_control=20)),
]


def _ring_yard():
    """The keeper's yard north of the plaza: its home and bowl, and the walk home the visit ends with."""
    return [
        box(2, 0, -13, 8, 2, -8, 'minecraft:air'),
        box(2, 0, -13, 8, 0, -13, 'minecraft:oak_fence[east=true,west=true]'),
        *(box(x, 0, -12, x, 0, -9, 'minecraft:oak_fence[north=true,south=true]') for x in (2, 8)),
        box(2, 0, -8, 3, 0, -8, 'minecraft:oak_fence[east=true,west=true]'),
        box(7, 0, -8, 8, 0, -8, 'minecraft:oak_fence[east=true,west=true]'),
        'summon minecraft:marker ~5.5 ~ ~-10.5 {Rotation:[180f,0f],Tags:["mcy_no_carton","mcy_yard_pet_spawned"],'
        'data:{Low:[-3,-1,-2],High:[3,3,2]}}',
    ]


def _ring_keeper():
    """The keeper starts on the cell beside the north bench it takes, facing it, with its home and bowl in the yard. It is
    scn_free, so it is not held for the start countdown: the plaza_rest hook (at_spawn) walks it to the bench and sits it down
    while the strays are still held."""
    return [human('caretaker_sister', 7, 2, _RING_KEEPER, 0, yaw=180, label='院主')[:-1]
            + f',UUID:{uuid_nbt(uid(_PLAZA, _RING_KEEPER))},HumanHome:{_plaza_pos(5, -10)}L,YardBowl:{_plaza_pos(4, -11)}L}}',
            f'tag {sel(_RING_KEEPER)} add scn_free']


def _ring_stray(scene, name, kind, x, z, label, values):
    yaw = -22 if name == 'ring_cocky' else 22 if name == 'ring_voided' else 41
    att = 5 if name in ('ring_cocky', 'ring_voided') else 40
    if name != 'ring_voided':
        return yk(kind, x, z, name, uuid=uid(scene, name), label=label, intelligence=55, attachment=att,
                  identity='STRAY', yaw=yaw, **values)
    # A former companion's badge: still worn and visible, but void since the owner abandoned it.
    line = yk(kind, x, z, name, uuid=uid(scene, name), label=label, intelligence=55, attachment=att, grade=1, identity='STRAY', yaw=yaw, **values)
    return line.replace('Cooldown:0,History:[],Permits:[]}', 'Cooldown:0,History:[],Permits:[],VoidBadge:1b}')


add(_RING, 'town', '流浪油在广场边盯上佩章的宠物', '流浪油盯着广场边佩章的宠物',
    '开场院主在白篷下的长椅边坐下，白金章灵梦伏在长椅西边的石板上。西北、东北两只嚣张流浪油（东北那只戴着作废章）就在广场外圈，看见章色后盯住灵梦，'
    '胆小的魔理沙远远站住；其中一只气鼓鼓地冷嘲，灵梦和气回应，院主从长椅上听见后喝止它一次、把灵梦搂住安抚。',
    '开场约 2 秒院主落座；约 4 秒流浪油站上外圈，约 6 秒冷嘲，约 10 秒院主喝止并安抚灵梦；约 2 分钟后院主带灵梦从北边走回院子。', [
        'place template mcyukkuri:village/plains/badge_hall ~-13 ~-1 ~-11',
        # A bell at the southeast plaza edge and a bed make the lot a village street whose heart keeps the strays near the benches.
        block(6, 0, 3, 'minecraft:bell[attachment=floor,facing=north]'),
        block(-13, 0, -10, 'minecraft:red_bed[facing=east,part=foot]'), block(-12, 0, -10, 'minecraft:red_bed[facing=east,part=head]'),
        *_ring_yard(),
        *_ring_keeper(),
        # The badged pet rests on the paving beside the bench, where the plaza rest leaves it: bored enough for an outing and on daily cooldown so it doesn't start a solo song on tick 3.
        *_plaza_companion(_RING_HOLDER, _plaza_wearer('reimu', _RING_HOLDER, 4, 4, z=0)[0]
                          .replace('Innate:[I;55,88,70,22,70]', 'Innate:[I;55,88,35,80,70]')
                          .replace('Boredom:90,Affection:45', 'Boredom:90,Affection:45,Cooldown:2400'), _RING_KEEPER),
        # Free of the start hold like the keeper: a held pet is inert and fails the keeper's escort check (PetOuting.fit), so the
        # keeper would turn home on the first check; the strays stay held, so the keeper sits before the first sneer.
        f'tag {sel(_RING_HOLDER)} add scn_free',
        *(_ring_stray(_RING, *stray) for stray in _RING_STRAYS),
    ], env=DAY, vantage=(-4, -3, -80, 8),
    at_spawn=[f'yukkuri human plaza_rest {sel(_RING_KEEPER)}'],
    reads=[('读佩章宠物', f'yukkuri status {sel(_RING_HOLDER)} raw'),
           *((f'读{stray[4]}', f'yukkuri status {sel(stray[0])} raw') for stray in _RING_STRAYS)])


def _pet_strays_verify(window):
    proud = _uuid_text('pet_strays', 'ps_proud')
    bold_stray = _uuid_text('pet_strays', 'ps_dirty_bold')
    kind = _uuid_text('pet_strays', 'ps_kind')
    bonded = _uuid_text('pet_strays', 'ps_bonded')
    if not re.search(rf'\[social\][^\n]*uuid={proud}[^\n]* stray avoid target={bold_stray} [^\n]*style=speak\b', window):
        return f'expected proud pet {proud} to avoid {bold_stray} with style=speak'
    if not re.search(rf'\[speech\][^\n]*uuid={proud}[^\n]*event=pet_stray_disgust\b', window):
        return f'expected proud pet {proud} to speak pet_stray_disgust'
    if not re.search(rf'\[contempt\][^\n]*uuid={bold_stray}[^\n]* stray shun answered source={proud} reply=retort\b', window):
        return f'expected bold stray {bold_stray} to answer with reply=retort'
    if not re.search(rf'\[social\][^\n]*uuid={kind}[^\n]* stray avoid [^\n]*style=distance_only\b', window):
        return f'expected kind pet {kind} to avoid silently with style=distance_only'
    if re.search(rf'\[speech\][^\n]*uuid={kind}[^\n]*event=pet_stray_disgust\b', window):
        return f'kind pet {kind} must not voice pet_stray_disgust'
    if re.search(rf'\[social\][^\n]*uuid={bonded}[^\n]* stray avoid\b', window):
        return f'bonded pet {bonded} must not avoid its stray friend'
    return None


add('pet_strays', 'meadow', '宠物嫌弃流浪油：拉开距离、喝开与熟识', '宠物嫌弃流浪油',
    '从左到右三对宠物与脏流浪油：左边骄傲宠物拉开距离并冷脸喝开，胆大流浪油鼓脸顶嘴；中间善良高数值宠物只默默拉开距离、不出言厌恶；右边已经熟识的宠物照常靠近相处。',
    '开场约 10 秒内三对分别表现。', [
        # West: proud pet + bold dirty stray
        yk('reimu', -12, 0, 'ps_proud', uuid=uid('pet_strays', 'ps_proud'), yaw=-90, label='骄傲宠物', lead=True,
           grade=1, boldness=88, friendliness=15, self_control=20, intelligence=50, attachment=30, nutrition=80, energy=80),
        *own('ps_proud'),
        yk('marisa', -9.5, 0, 'ps_dirty_bold', uuid=uid('pet_strays', 'ps_dirty_bold'), yaw=90, label='嚣张脏流浪油',
           identity='STRAY', boldness=80, friendliness=15, self_control=20, intelligence=50, attachment=20, nutrition=80, energy=80),
        set_status('ps_dirty_bold', 'marks.dirt', 3),
        # Center: kind high-numbers pet + timid dirty stray
        yk('reimu', 0, 0, 'ps_kind', uuid=uid('pet_strays', 'ps_kind'), yaw=-90, label='善良高数值宠物',
           grade=1, boldness=35, friendliness=88, self_control=80, intelligence=75, attachment=75, nutrition=80, energy=80),
        *own('ps_kind'),
        yk('marisa', 2.5, 0, 'ps_dirty_timid', uuid=uid('pet_strays', 'ps_dirty_timid'), yaw=90, label='胆小脏流浪油',
           identity='STRAY', boldness=20, friendliness=70, self_control=60, intelligence=55, attachment=40, nutrition=80, energy=80),
        set_status('ps_dirty_timid', 'marks.dirt', 3),
        # East: bonded pet + dirty stray friend
        yk('reimu', 12, 0, 'ps_bonded', uuid=uid('pet_strays', 'ps_bonded'), yaw=-90, label='熟识宠物',
           grade=1, boldness=88, friendliness=15, self_control=20, intelligence=50, attachment=30, nutrition=80, energy=80),
        *own('ps_bonded'),
        yk('marisa', 14.5, 0, 'ps_friend_stray', uuid=uid('pet_strays', 'ps_friend_stray'), yaw=90, label='熟识脏流浪油',
           identity='STRAY', boldness=50, friendliness=60, self_control=50, intelligence=50, attachment=50, nutrition=80, energy=80),
        set_status('ps_friend_stray', 'marks.dirt', 3),
        f'yukkuri scenario relate {sel("ps_bonded")} {sel("ps_friend_stray")} 25',
        f'yukkuri scenario relate {sel("ps_friend_stray")} {sel("ps_bonded")} 25',
    ], env=DAY, vantage=(1, 18),
    reads=[('读骄傲宠物', f'yukkuri status {sel("ps_proud")} raw'),
           ('读善良宠物', f'yukkuri status {sel("ps_kind")} raw'),
           ('读熟识宠物', f'yukkuri status {sel("ps_bonded")} raw')],
    smoke=dict(ticks=360, forbid=[], verify=_pet_strays_verify,
               expect=[r'\[social\][^\n]* stray avoid [^\n]*style=speak\b',
                       r'\[social\][^\n]* stray avoid [^\n]*style=distance_only\b',
                       r'\[contempt\][^\n]* stray shun answered [^\n]*reply=retort\b']))


def _pet_guard_home_verify(window):
    bold = _uuid_text('pet_guard_home', 'hg_bold')
    timid = _uuid_text('pet_guard_home', 'hg_timid')
    friendly = _uuid_text('pet_guard_home', 'hg_friendly')
    if not re.search(rf'\[home-guard\][^\n]*uuid={bold}[^\n]* weigh [^\n]*choice=BLOCK_PUFF\b', window):
        return f'expected bold strict pet {bold} to weigh BLOCK_PUFF'
    if not re.search(rf'\[home-guard\][^\n]*uuid={timid}[^\n]* weigh [^\n]*choice=(?:CALL_MASTER|HIDE)\b', window):
        return f'expected timid pet {timid} to weigh CALL_MASTER or HIDE'
    if not re.search(rf'\[home-guard\][^\n]*uuid={friendly}[^\n]* weigh [^\n]*choice=JOIN_MEAL\b', window):
        return f'expected hungry friendly lenient pet {friendly} to weigh JOIN_MEAL'
    if not re.search(rf'\[home-guard\][^\n]* intruder answer=(?:FLEE|PUFF_BACK|BEG)\b', window) and not re.search(
            r'\[social\][^\n]* contest begin prize=home_guard\b', window):
        return 'expected either a home_guard puff contest or an intruder answer'
    return None


def _hg_cell(dx):
    return [
        *shed(dx, -1, half=2),
        block(dx, 0, -1, 'minecraft:air'),
        block(dx - 1, 0, -1, 'mcyukkuri:yukkuri_nest[facing=east]'),
        block(dx, 0, 1, 'mcyukkuri:food_bowl'),
        f'item replace block ~{dx} ~ ~1 container.0 with minecraft:apple 4',
    ]


_hg_commands = [
    (1, 'yukkuri scenario tool_operator enter'),
    (2, f'data modify entity {sel("hg_bold")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..32] UUID'),
    (2, f'data modify entity {sel("hg_timid")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..32] UUID'),
    (2, f'data modify entity {sel("hg_friendly")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..32] UUID'),
    (3, f'yukkuri scenario relate {sel("hg_bold")} @p[name=MuseumOperator,distance=..32] 40'),
    (3, f'yukkuri scenario relate {sel("hg_timid")} @p[name=MuseumOperator,distance=..32] 45'),
    (3, f'yukkuri scenario relate {sel("hg_friendly")} @p[name=MuseumOperator,distance=..32] 10'),
    (4, 'tp @p[name=MuseumOperator,distance=..32] ~0.5 ~ ~10.5'),
    (180, f'yukkuri scenario owner_at {sel("hg_bold")} watch'),
    (181, f'yukkuri scenario care_click {sel("hg_bold")} praise'),
    (210, f'yukkuri scenario owner_at {sel("hg_friendly")} watch'),
    (211, f'yukkuri scenario care_click {sel("hg_friendly")} cold'),
    (260, 'yukkuri scenario tool_operator leave'),
]

add('pet_guard_home', 'meadow', '在家护窝与护食：三性格面对闯入流浪油', '在家护窝与护食',
    '从左到右三间窝与食盆：左边勇敢严格管教的妖梦宠物面对闯入流浪油鼓脸拦截比拼；中间胆小依恋的宠物面对两只流浪油喊主人或躲开；右边饥饿友善管教偏宽且与来客有旧交的宠物放下戒备一起吃。',
    '开场约 10 秒内三组分别权衡；可上前对拦截／喊人的宠物夸奖，或对一起吃的宠物训斥。', [
        *_hg_cell(-12),
        *_hg_cell(0),
        *_hg_cell(12),
        # West: bold strict Myon pet + stray
        yk('myon', -11.5, 0, 'hg_bold', uuid=uid('pet_guard_home', 'hg_bold'), yaw=0, label='勇敢护家妖梦', lead=True,
           grade=1, boldness=92, friendliness=30, self_control=70, intelligence=55, attachment=55, nutrition=85, energy=90,
           extra='YukkuriPet:{Obedience:25}'),
        *own('hg_bold'),
        yk('marisa', -12, 2.5, 'hg_stray_bold', uuid=uid('pet_guard_home', 'hg_stray_bold'), yaw=180, label='闯入流浪油',
           identity='STRAY', boldness=55, friendliness=40, self_control=45, intelligence=50, attachment=30, nutrition=75, energy=85),
        # Center: timid attached pet + two strays
        yk('reimu', 0.5, 0, 'hg_timid', uuid=uid('pet_guard_home', 'hg_timid'), yaw=0, label='胆小依恋宠物', lead=True,
           grade=1, boldness=20, friendliness=65, self_control=60, intelligence=55, attachment=92, nutrition=80, energy=85),
        *own('hg_timid'),
        yk('marisa', -0.8, 2.5, 'hg_stray_mid_1', uuid=uid('pet_guard_home', 'hg_stray_mid_1'), yaw=180, label='闯入流浪油一',
           identity='STRAY', boldness=55, friendliness=40, self_control=45, intelligence=50, attachment=30, nutrition=60, energy=85),
        yk('marisa', 0.8, 2.5, 'hg_stray_mid_2', uuid=uid('pet_guard_home', 'hg_stray_mid_2'), yaw=180, label='闯入流浪油二',
           identity='STRAY', boldness=50, friendliness=40, self_control=45, intelligence=50, attachment=30, nutrition=60, energy=85),
        # East: hungry friendly lenient pet + former stray friend
        yk('reimu', 12.5, 0, 'hg_friendly', uuid=uid('pet_guard_home', 'hg_friendly'), yaw=0, label='饥饿友善宠物', lead=True,
           grade=1, boldness=45, friendliness=90, self_control=25, intelligence=50, attachment=30, nutrition=35, energy=85,
           extra='YukkuriPet:{Obedience:-25}'),
        *own('hg_friendly'),
        yk('marisa', 12, 2.5, 'hg_stray_friend', uuid=uid('pet_guard_home', 'hg_stray_friend'), yaw=180, label='旧交流浪油',
           identity='STRAY', boldness=45, friendliness=75, self_control=50, intelligence=50, attachment=40, nutrition=35, energy=85),
        f'yukkuri scenario relate {sel("hg_friendly")} {sel("hg_stray_friend")} 25',
        f'yukkuri scenario relate {sel("hg_stray_friend")} {sel("hg_friendly")} 25',
    ], at_spawn=[home('hg_bold', -13, -1), home('hg_timid', -1, -1), home('hg_friendly', 11, -1)],
    env=DAY, vantage=(0, 14),
    reads=[('读勇敢妖梦', f'yukkuri status {sel("hg_bold")} raw'),
           ('读胆小宠物', f'yukkuri status {sel("hg_timid")} raw'),
           ('读友善宠物', f'yukkuri status {sel("hg_friendly")} raw')],
    smoke=dict(ticks=320, forbid=[], verify=_pet_guard_home_verify, commands=_hg_commands,
               expect=[r'\[home-guard\][^\n]* weigh [^\n]*choice=BLOCK_PUFF\b',
                       r'\[home-guard\][^\n]* weigh [^\n]*choice=(?:CALL_MASTER|HIDE)\b',
                       r'\[home-guard\][^\n]* weigh [^\n]*choice=JOIN_MEAL\b']))

# ---------------------------------------------------------------------------------------------------- spoiled pet escalation & recovery (MD-82)
_SP = {name: uid('spoil_recovery', name) for name in ('pet', 'peer')}


def _spoil_verify(window):
    for line in re.findall(r'(?m)^.*\[(?:spoil|meal|request|upbringing)\][^\n]*(?:step from=|day_recovery|brag|bowl push|food_complain|demand_unrewarded|restraint_praise|declined)[^\n]*$', window):
        print(f'spoil {line.split("]: ", 1)[-1].strip()[:220]}')
    return None


def _spoil_owner():
    """A real owner's hand: sweets on the first day, then firmness, praise and the ordinary bowl."""
    pet = sel('sp_pet')
    near = f'execute at {pet} run tp @p[name=MuseumOperator,distance=..32] ~ ~ ~1.5'
    hand = 'yukkuri scenario tool_operator '
    out = []
    # A right click puts one carrot in (a sneaking hand would skip the dish), so a helping is a dozen clicks.
    for t in range(100, 72000, 6000):
        out += [(t, 'tp @p[name=MuseumOperator,distance=..32] ~0.5 ~ ~3.5'), (t + 1, hand + 'clear_hand'),
                (t + 2, hand + 'give "minecraft:carrot" 12'),
                *((t + 3 + n, 'yukkuri scenario shop_block_click ~0 ~ ~1') for n in range(12)),
                (t + 16, hand + 'clear_hand'), (t + 17, hand + 'give "minecraft:water_bucket"'),
                (t + 18, 'yukkuri scenario shop_block_click ~2 ~ ~3'), (t + 19, hand + 'clear_hand')]
    # Day one: a sweet whenever the hand is free of the bowl.
    for t in range(600, 13000, 800):
        out += [(t, near), (t + 1, hand + 'give "mcyukkuri:sweet_candy"'), (t + 2, f'{hand}use_on {pet}'),
                (t + 3, hand + 'clear_hand')]
    # After that no sweets: a shouted demand is turned down, and held-back waiting is praised within its short window.
    # An owner looks up now and then, not on every tick: a shout lasts long enough to be turned down late.
    for t in range(13640, 72000, 190):
        out += [(t, near), (t + 2, f'{hand}action praise {pet}')]
    for t in range(13700, 72000, 760):
        out += [(t, near), (t + 1, f'{hand}action decline_event {pet}')]
    return out


add('spoil_recovery', 'meadow', '宠坏分步显现，经管教与数日恢复', '宠坏的宠物怎么一步步变坏又怎么挽回？',
    '一只有点任性的宠物在围栏院子里和同伴过日子：第一天主人有求必应地喂糖，它一步步变坏（挑食、顶嘴、炫耀、推开同伴）；此后主人照常往食盆和水盆里添东西，不再给糖，不理会吵闹的讨要，在它忍住时夸奖，几天后逐步恢复。',
    '自动推进数日观察状态变化。', [
        *_hg_cell(0),
        block(1, 0, -1, 'mcyukkuri:yukkuri_nest[facing=west]'),
        'item replace block ~0 ~ ~1 container.0 with minecraft:carrot 8',
        *(box(x, 0, -4, x, 0, 5, 'minecraft:oak_fence') for x in (-4, 4)),
        box(-4, 0, -4, 4, 0, -4, 'minecraft:oak_fence'),
        box(-4, 0, 5, 4, 0, 5, 'minecraft:oak_fence'),
        block(2, 0, 3, 'mcyukkuri:waterer{Water:8}'),
        block(-2, 0, 3, 'mcyukkuri:yukkuri_toilet'),
        yk('reimu', 0, 2, 'sp_pet', uuid=_SP['pet'], label='被宠坏的宠物', grade=1,
           boldness=68, friendliness=55, self_control=52, attachment=55, nutrition=60, energy=95,
           picky=48),
        *own('sp_pet'),
        yk('marisa', -1.8, 3.0, 'sp_peer', uuid=_SP['peer'], label='同屋同伴', grade=1,
           boldness=45, friendliness=70, self_control=60, attachment=55, nutrition=55, energy=95),
        *own('sp_peer'),
    ], at_spawn=[home('sp_pet', -1, -1), home('sp_peer', 1, -1)],
    env=DAY, vantage=(0, 10),
    reads=[('读宠坏宠物', f'yukkuri status {sel("sp_pet")} raw')],
    smoke=dict(ticks=74000, verify=_spoil_verify,
               commands=[
                   (1, 'yukkuri scenario tool_operator enter'),
                   (2, f'data modify entity {sel("sp_pet")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..32] UUID'),
                   (2, f'data modify entity {sel("sp_peer")} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..32] UUID'),
                   *_spoil_owner(),
                   (72000, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[r'\[spoil\][^\n]* step from=\w+ to=picky\b',
                       r'\[spoil\][^\n]* step from=picky to=(?:defiant|bully)\b',
                       r'\[spoil\][^\n]* step from=(?:defiant|bully) to=(?:picky|defiant)\b',
                       r'\[spoil\][^\n]* demand_unrewarded\b',
                       r'restraint_praise',
                       r'\[spoil\][^\n]* day_recovery\b'],
               forbid=[r'\[body\][^\n]* invariant\b']))


_CONF = 'badge_confiscate'
_CONF_ACTORS = [
    ('conf_proud', 'reimu', 3, -2, 2, False, '骄傲的自家宠物', dict(boldness=85, friendliness=60, attachment=25, self_control=20)),
    ('conf_attached', 'marisa', 3, 0, 1, False, '依恋的自家宠物', dict(boldness=35, friendliness=85, attachment=90, self_control=70)),
    ('conf_fearful', 'reimu', 3, 1, 1, False, '怕主人的自家宠物', dict(boldness=15, friendliness=50, attachment=40, self_control=50)),
    ('conf_stray_bold', 'reimu', 5, -2, 1, True, '倔强的作废章流浪油', dict(boldness=85, friendliness=20, attachment=30, self_control=20)),
    ('conf_stray_timid', 'marisa', 5, 0, 1, True, '胆小的作废章流浪油', dict(boldness=15, friendliness=85, attachment=60, self_control=70)),
]


def _conf_actor(name, kind, x, z, grade, stray, label, values):
    if stray:
        line = yk(kind, x, z, name, uuid=uid(_CONF, name), label=label, intelligence=55, grade=grade, identity='STRAY', yaw=90, **values)
        return [line.replace('Cooldown:0,History:[],Permits:[]}', 'Cooldown:0,History:[],Permits:[],VoidBadge:1b}')]
    serial = uuid_nbt(uid(_CONF, name + '_serial'))
    examiner = uuid_nbt(uid(_PLAZA, 'previous_examiner'))
    line = yk(kind, x, z, name, uuid=uid(_CONF, name), label=label, intelligence=55, grade=grade, yaw=90, **values)
    line = line.replace('Worn:1b,IssuedAt:0L,Source:3,Cooldown:0,History:[]',
                        f'Worn:1b,IssuedAt:-1L,Source:8,Cooldown:0,History:[],Serial:{serial},Issuer:{examiner}')
    return [line, *own(name)]


add(_CONF, 'town', '没收自家宠物与流浪油的徽章', '没收自家宠物与流浪油的徽章',
    '按 R 从自家三只宠物和两只流浪油身上摘下徽章：徽章回到你手里，头上不再有。骄傲的抗议后赌气，依恋的哀求低头，怕主人的发抖，倔强的流浪油鼓起脸，胆小的哭着躲开。别人的宠物摘不了。', '当面操作', [
        'place template mcyukkuri:village/plains/badge_hall ~-13 ~-1 ~-11',
        human('caretaker_sister', 1, -5, 'conf_keeper', 0, yaw=0, label='他人饲主')[:-1]
        + f',UUID:{uuid_nbt(uid(_CONF, "conf_keeper"))}}}',
        *(line for actor in _CONF_ACTORS for line in _conf_actor(*actor)),
        *for_visitor([dread('conf_fearful', 50)]),
        yk('reimu', 1, -4, 'conf_other', uuid=uid(_CONF, 'conf_other'), label='他人的有效章宠物', grade=2, yaw=0),
        f'data modify entity {sel("conf_other")} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{uuid_nbt(uid(_CONF, "conf_keeper"))}}}',
    ], env=DAY, vantage=(-5, 0, -90, 10), give=['mcyukkuri:badge_handbook'],
    reads=[(f'读{a[6]}', f'yukkuri status {sel(a[0])} raw') for a in _CONF_ACTORS]
    + [('读他人宠物', f'yukkuri status {sel("conf_other")} raw')])


add('certify_bronze', 'town', '铜章考试：报名字、叫过来、待着', '铜章考试：报名字、叫过来、待着',
    '右键考官选认证。灵梦先报名字、认主人；然后照考官说的，退开几步用轮盘叫它「过来」，再叫它「待在这儿」、自己走开。全做到就免费领铜章，做错的可以再来一次。旁边的豆形不足油去报名会被拒绝。',
    '约 1 分钟', [*exam_hall(), yk('reimu', 0, 3, 'pet', label='灵梦', lead=True, boldness=25, self_control=80, skills={'wait': 9}), *own('pet'),
                 yk('marisa', 4, 4, 'bean', label='豆形不足油', congenital='BEAN_BODY'), *own('bean')],
    smoke=certify_smoke('BRONZE',
                        r'\[exam\][^\n]*action=reply event=exam_intro voice=true\b',
                        r'\[exam\][^\n]*action=reply event=exam_answer_owner voice=true\b',
                        r'\[exam\][^\n]*action=item item=COME [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=item item=STAY [^\n]*ok=true\b',
                        r'[^\n]*认证[^\n]*deficient',
                        r'\[exam\][^\n]*action=result [^\n]*grade=NONE->BRONZE emeralds_used=0\b',
                        also=[(30, f'yukkuri scenario certify {sel("judge")} {sel("bean")}')]),
    **_CERTIFY_VIEW)

add('certify_silver_pass', 'town', '银章考试：数苹果、看手势、等点心', '银章考试：数苹果、看手势、等点心',
    '右键考官选认证。考官摆五个苹果让灵梦数；然后你用轮盘指一个地方让它过去；最后考官拿出饼干，说安静等着才给。全做到就换上银章，公布时支付 4 绿宝石。',
    '约 1 分钟', [*exam_hall(), silver_candidate(85, 9), *own('pet')], give=['minecraft:emerald 4'],
    smoke=certify_smoke('SILVER',
                        r'\[exam\][^\n]*action=item item=COUNT [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=item item=POINT [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=item item=SNACK [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=result [^\n]*grade=BRONZE->SILVER emeralds_used=4\b'
                        r'[^\n]*old_token=[0-9a-f-]{36} old_token_inventory_delta=1\b'),
    **_CERTIFY_VIEW)

_HALL_VIEW = dict(env=DAY, vantage=(1, -3, 25, 12, 2), reads=_CERTIFY_VIEW['reads'])
add('badge_counter_certify', 'town', '在会馆考铜章', '在会馆考铜章',
    '从柜台外侧右键姐姐，选灵梦报名。她走出柜台，在讲台旁问名字和主人；你在大厅里退开几步叫它过来，再叫它待着、自己走开。',
    '约 1 分钟', [_COUNTER_HALL, yk('reimu', -2, 1, 'pet', dy=2, label='灵梦', lead=True, attachment=75, boldness=25, self_control=80,
                                    uuid=uid('badge_counter_certify', 'pet'), skills={'wait': 9}), *own('pet')],
    smoke=certify_smoke('BRONZE', 'COUNTER_OK_44',
                        r'\[exam\][^\n]*action=item item=COME [^\n]*ok=true\b', r'\[exam\][^\n]*action=item item=STAY [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=counter_return result=arrived\b', ticks=1700, hall=True),
    **_HALL_VIEW)
add('badge_counter_silver', 'town', '在会馆考银章', '在会馆考银章',
    '从柜台外侧右键姐姐，选戴铜章的灵梦报名。她在地上摆五个苹果让灵梦数，请你指一个地方让它过去，再拿出饼干让它安静等着。',
    '约 1 分钟', [_COUNTER_HALL, silver_candidate(85, 9, x=-2, z=1, dy=2, uuid=uid('badge_counter_silver', 'pet')), *own('pet')],
    give=['minecraft:emerald 4'],
    smoke=certify_smoke('SILVER', 'COUNTER_OK_44',
                        r'\[exam\][^\n]*action=item item=COUNT [^\n]*ok=true\b', r'\[exam\][^\n]*action=item item=POINT [^\n]*ok=true\b',
                        r'\[exam\][^\n]*action=item item=SNACK [^\n]*ok=true\b', ticks=1700, hall=True),
    **_HALL_VIEW)

add('certify_silver_fail', 'town', '银章考试：太笨的做不到', '银章考试：太笨的做不到',
    '右键考官选认证。这只灵梦练得再久也很笨：数苹果只会说「好多」，看不懂手指，一听见「给点心」就扑上去。每项都给第二次机会，最后仍留着铜章，考官逐项说明，照收 4 绿宝石。',
    '约 1 分半', [*exam_hall(), silver_candidate(4, 9), *own('pet')], give=['minecraft:emerald 4'],
    smoke=certify_smoke('SILVER',
                        r'\[exam\][^\n]*action=item item=COUNT try=2 ok=false\b',
                        r'\[exam\][^\n]*action=item item=POINT try=2 ok=false\b',
                        r'\[exam\][^\n]*action=result [^\n]*grade=BRONZE->BRONZE emeralds_used=4 [^\n]*count:miss,point:miss,snack:miss\b',
                        ticks=1900, outcome=2),
    **_CERTIFY_VIEW)


_GOLD_ITEMS = [rf'\[exam\][^\n]*action=item item={item} [^\n]*ok=true\b' for item in ('MANNERS', 'SHARE', 'KEEP', 'TIDY')]


def _gold_foul_check(log):
    """Hungry and without patience it steals the cookie about every other time; when it does, that ends the exam there and then."""
    foul = re.search(r'\[exam\][^\n]*action=foul rule=(\w+)', log)
    ended = re.search(r'\[exam\][^\n]*action=result [^\n]*rules:miss\b', log)
    if bool(foul) != bool(ended):
        return 'A broken rule and a result that says so go together'
    if foul and 'action=item item=' in log[foul.end():]:
        return 'Nothing more is examined after a broken rule'
    return None


def gold_hall():
    judge, (podium, examiner) = uuid_nbt(uid('certify_gold', 'judge')), exam_hall()
    return [box(-7, -1, -4, 7, -1, 14, 'minecraft:grass_block'),
            *(box(-7, 0, z, 7, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-4, 14)),
            *(box(x, 0, -4, x, 0, 14, 'minecraft:oak_fence[north=true,south=true]') for x in (-7, 7)), podium, f'{examiner[:-1]},UUID:{judge}}}', block(3, 0, 5, 'minecraft:chest[facing=west]'),
            yk('marisa', -3, 5, 'hall_pet', uuid=uid('certify_gold', 'hall_pet'), label='考官的宠物', grade=1, friendliness=75, boldness=50, self_control=80, attachment=70, nutrition=70),
            f'data modify entity {sel("hall_pet")} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{judge}}}']


add('certify_gold_pass', 'meadow', '金章考试：让路、分点心、不偷吃、收拾东西', '金章考试：让路、分点心、不偷吃、收拾东西',
    '先在家规页勾上「给人让路」，再右键考官选认证。考官迎面走来，看灵梦让不让开、问不问好；给它一块点心，考官养的魔理沙会凑来讨；把曲奇留在地上，你走开、别看着它；最后用轮盘「指那边」先指地上的木棍、再指箱子。全做到就换上金章，公布时支付 4 绿宝石。',
    '约 2 分钟', [*gold_hall(), gold_candidate(uuid=uid('certify_gold_pass', 'pet')), *own('pet')], give=['minecraft:emerald 4'],
    smoke=gold_smoke(*_GOLD_ITEMS, r'\[exam\][^\n]*action=result [^\n]*grade=SILVER->GOLD emeralds_used=4\b'), **_CERTIFY_VIEW)
add('certify_gold_foul', 'meadow', '金章考试：偷吃就落榜', '金章考试：偷吃就落榜',
    '右键考官选认证。这只灵梦饿着肚子又没耐心：曲奇留在地上，你一转身它常会趁机吃掉（有时忍住，可重开）。吃了考官当场判落榜，后面的不再考，银章还在，照收 4 绿宝石。',
    '约 1 分半', [*gold_hall(), gold_candidate(self_control=0, nutrition=52, obedience=-80), *own('pet')], give=['minecraft:emerald 4'],
    smoke={**gold_smoke(outcome=2, rules=1), 'verify': _gold_foul_check}, **_CERTIFY_VIEW)
add('badge_counter_gold', 'meadow', '在会馆考金章', '在会馆考金章',
    '从柜台外侧右键姐姐，选戴银章的灵梦报名。会馆养的那只平时住在大厅西侧的角落，考分点心时会过来讨；收拾东西用门边的箱子。',
    '约 2 分钟', [_COUNTER_HALL, gold_candidate(x=-2, z=1, dy=2, uuid=uid('badge_counter_gold', 'pet')), *own('pet')], give=['minecraft:emerald 4'],
    smoke=gold_smoke('COUNTER_OK_44', r'action=yard_pet result=spawned', *_GOLD_ITEMS, hall=True, box=(1.5, 2.5, -2.5)), **_HALL_VIEW)


def brood_parents(scene):
    return [box(-3, -1, -1, 5, -1, 8, 'minecraft:grass_block'), box(-3, 0, 2, 5, 3, 8, 'minecraft:air'), *shed(0, 6),
            block(-2, 0, 6, 'mcyukkuri:yukkuri_nest'), block(2, 0, 6, 'mcyukkuri:yukkuri_nest'),
            yk('reimu', 0, 3, 'pet', grade=2, lead=True, uuid=uid(scene, 'mother'), **pair_ready()),
            yk('marisa', 4, 4, 'father', grade=1, uuid=uid(scene, 'father'), **pair_ready()), *own('pet'), *own('father'),
            f'yukkuri scenario bond {sel("pet")} {sel("father")}', home('pet', 0, 6)]


_PENDING_BROOD = f'yukkuri scenario pending {sel("pet")} {sel("father")}'
_BROOD_STANDING = [f'yukkuri status {sel(role)} raw' for role in ('pet', 'father')]


def brood_standing(readout, expected):
    actual = re.findall(r'pet_grade:"([a-z]+)"', readout)
    return None if actual == expected else f'parent standings {actual}, expected {expected}'


add('exam_caught', 'town', '检查时看出有孕', '检查时看出有孕',
    '站在屏风北边右键考官，让他先走到窝边查看银章灵梦。看考官收章后再查看双亲的档案和手册。',
    '报名后约十秒', [*exam_hall(), *brood_parents('exam_caught'), box(-1, 0, 1, 1, 1, 1, 'minecraft:oak_planks')],
    late=[_PENDING_BROOD], give=['minecraft:emerald 4', 'mcyukkuri:field_notebook'], env={'time': 'dawn'}, vantage=(0, -2, 0),
    smoke=dict(ticks=240, commands=[(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('pet', 'father'), (20, _owner_to(0, -2)),
                                    (45, f'yukkuri scenario certify {sel("judge")} {sel("pet")}'), (235, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[badge\].*pending brood=', r'mother_grade=SILVER father_grade=BRONZE', r'\[exam\].*action=look target=GOLD',
                       *(rf'disqualified cause=exam .*parent={_uuid_text("exam_caught", role)} .*evidence=pregnancy .*observed=40'
                         for role in ('mother', 'father')), r'\[badge\].*advancement=caught_at_exam', r'\[badge\].*advancement=unauthorized_found',
                       r'\[exam\].*action=interrupt reason=disqualified phase=LOOK', r'\[badge\].*revoked grade=SILVER',
                       rf'\[badge\].*collected pet={_uuid_text("exam_caught", "mother")} .*item=.*silver_yukkuri_badge'],
               forbid=[r'\[exam\].*action=result', r'disqualified cause=(pregnancy|babies)'],
               readout=_BROOD_STANDING, verify_readout=lambda result: brood_standing(result, ['none', 'none'])))

add('brood_unseen', 'town', '主人离开后，双亲照常佩章', '主人离开后，双亲照常佩章',
    '先在远处查看双亲的等级，再走近看灵梦隆起的肚子。留意判定前后的佩章和手册记录。',
    '看见后约两秒', brood_parents('brood_unseen'), late=[_PENDING_BROOD], give=['mcyukkuri:field_notebook'],
    env=DAY, vantage=(0, -15), reads=[('读双亲资格', 'yukkuri status @e[type=#mcylab:yukkuri,distance=..28] raw')],
    smoke=dict(ticks=230, expect=[r'\[badge\].*pending brood=', r'mother_grade=SILVER father_grade=BRONZE'],
               forbid=[r'\[badge\].*(disqualified cause=|revoked grade=|pending expired)'], readout=_BROOD_STANDING,
               verify_readout=lambda result: brood_standing(result, ['silver', 'bronze'])))

def arc_exchange(log):
    events = re.findall(r'arc spoke=(sukkiri_lie|addr_mother)|disqualified cause=(lie_exposed)|advancement=(lie_exposed)', log)
    order = [next(value for value in event if value) for event in events]
    expected = ['sukkiri_lie', 'addr_mother', 'lie_exposed', 'lie_exposed', 'lie_exposed']
    return None if order == expected else f'Expected denial, child call, both verdicts and one award; got {order}'


def arc_response(log, line, cause, mother):
    events = re.findall(rf'arc spoke=({line})\b|disqualified cause=({cause})\b|advancement=(unauthorized_found|confession)\b', log)
    records = [spoken or verdict for spoken, verdict, _ in events if spoken or verdict]
    awards = [award for _, _, award in events if award]
    expected_awards = ['unauthorized_found', 'confession'] if cause == 'confession' else ['unauthorized_found']
    if events[:2] != [(line, '', ''), ('', cause, '')] or records != [line, cause, cause] or awards != expected_awards:
        return f'Expected {line}, then both {cause} parent records and {expected_awards}; got {events}'
    if cause == 'naive_introduction':
        children = re.findall(rf'\[family\].*uuid=(\S+) .*born brood=\S+ .*mother={mother}\b', log)
        subjects = re.findall(r'disqualified cause=naive_introduction .*subject=(\S+)', log)
        if len(children) != 1 or subjects != children * 2:
            return f'Expected both records to cite the actual child {children}; got {subjects}'


def arc_confession(log, trace, mother):
    problem = arc_response(log, 'confess', 'confession', mother)
    if problem:
        return problem
    admission = re.search(rf'uuid={mother} t=(\d+) [^\n]*pos=(-?\d+), (-?\d+), (-?\d+) [^\n]*arc spoke=confess\b', log)
    if not admission:
        return 'Missing admission from the mother'
    admit = int(admission[1])
    released = re.search(r'\[scenario\] t=(\d+) [^\n]*hold off\b', log)
    if not released:
        return 'Missing the scene recording window start'
    recording = int(released[1])
    end = re.search(r'MCYSMOKE_END_TICK (\d+)', log)
    if not end:
        return 'Missing the scene window end tick'
    # She notices her secret brood, owns up to the RULES duty, walks across to the owner and bows within the window.
    claim = re.search(rf'\[duty\][^\n]*uuid={mother} t=(\d+) [^\n]*pos=(-?\d+), (-?\d+), (-?\d+)[^\n]*claimed kind=RULES ticks=\d+ why=CONFESS\b', log)
    if not claim:
        return 'The mother never claimed the RULES duty to confess (why=CONFESS)'
    claim_tick = int(claim[1])
    if claim_tick < recording:
        return f'The confession duty must start inside the recording window at {recording}, got {claim_tick}'
    if admit - recording > 300:
        return f'The mother took {admit - recording} ticks from the window start to confess, expected at most 300'
    if admit <= claim_tick:
        return f'The mother must walk to the owner before confessing (claim {claim_tick}, spoke {admit})'
    moved = math.hypot(int(admission[2]) - int(claim[2]), int(admission[4]) - int(claim[4]))
    if moved < 2:
        return f'The mother must walk up to the owner between the duty claim and the confession, moved {moved:.1f} blocks'
    states = [row for line in trace if (row := json.loads(line.split('[trace] ', 1)[1]))['k'] == 'st' and row['u'] == mother]
    walked = sum(1 for row in states if claim_tick <= row['t'] < admit and row['st'].get('animation') == 'waddle')
    if walked < 10:
        return f'The mother must walk to the owner before confessing, saw {walked} waddling ticks'
    # Bow, lie low and shiver, peek up and show hope, shrink back again, wait for an owner who does nothing, then withdraw and settle.
    beats = _penance_beats(log, 'CONFESSION', 'secret_brood', mother)
    problem = _penance_problem(beats, ['bow', 'prostrate', 'shiver'], ['withdraw'])
    if problem:
        return problem
    for tick, name, *_rest, clip, declared_clip in beats:
        if clip != declared_clip:
            return f'Beat {name} at {tick} played clip {clip} instead of the declared {declared_clip}'
    names = [b[1] for b in beats]
    peeks = [b for b in beats if b[1] == 'peek']
    hopes = [b for b in beats if b[1] == 'hope']
    if not peeks or not hopes:
        return f'The confession wait must show hope as well as fear (peek and hope beats), got {names}'
    if any(b[2] != 'shy_peek' or b[5] != 'shy' for b in peeks):
        return f'A peek beat must show shy_peek on shy, got {[(b[2], b[5]) for b in peeks]}'
    if any(b[2] != 'teary_smile' or b[5] not in ('hop', 'sway') for b in hopes):
        return f'A hope beat must show teary_smile on hop or sway, got {[(b[2], b[5]) for b in hopes]}'
    withdraw = next(b[0] for b in beats if b[1] == 'withdraw')
    if not any(b[1] == 'prostrate' and hopes[0][0] < b[0] <= withdraw for b in beats):
        return f'The hope beat at {hopes[0][0]} must shrink back into a later prostrate beat before {withdraw}'
    verdict = re.search(rf'uuid={mother} t=(\d+) [^\n]*penance verdict=IGNORED by=none phase=WAIT after=\d+', log)
    if not verdict or not admit <= int(verdict[1]) <= withdraw:
        return f'The unanswered wait must end as IGNORED by=none before the withdraw beat, got {verdict and verdict.groups()}'
    hold = withdraw - admit
    if hold < 160:
        return f'The mother waited {hold} ticks for the verdict, expected at least eight seconds'
    # The badge verdict follows the resolution, not the bow.
    verdicts = [int(t) for t in re.findall(r' t=(\d+) [^\n]*disqualified cause=confession', log)]
    if not verdicts or min(verdicts) < withdraw - 4:
        return f'The confession verdict {verdicts} must come with the resolution at {withdraw}, not with the bow'
    release = re.search(rf'\[duty\][^\n]*uuid={mother} t=(\d+) [^\n]*released kind=RULES end=(\w+) why=(\w+)', log)
    if not release or release[2] != 'DONE' or release[3] != 'withdrew':
        return f'The duty must end done with the penance outcome, got {release and release.groups()}'
    ending = re.search(rf'uuid={mother} t=(\d+) [^\n]*penance end outcome=withdrew entrance=CONFESSION rule=secret_brood\b', log)
    if not ending or int(ending[1]) > int(end[1]):
        return f'The penance must end with withdrew inside the scene window by {end[1]}, got {ending and ending.groups()}'
    # Guilt comes first: her calm child in the glass pen neither starts a lost-child clock nor draws her to the pane before the penance ends.
    early = re.search(rf'uuid={mother} t=(\d+) [^\n]*(?:child search clock started|glass approach|glass vigil started)', log)
    if early and int(early[1]) <= int(ending[1]):
        return f'The mother turned to her penned child before the penance ended at {ending[1]}: {early[0][-60:]}'
    if beats[-1][1] != 'settle' or beats[-1][0] > int(end[1]):
        return f'The closing reaction (settle beat) must fall inside the scene window by {end[1]}, got {beats[-1][:2]}'
    shown = {row['st'].get('animation') for row in states if admit <= row['t'] <= withdraw}
    if not {'bow', 'tremble'} <= shown or not shown & {'hide_face', 'droop', 'cower'}:
        return f'Missing the bow, the low posture and the shiver on the body, saw {sorted(s for s in shown if s)}'
    if not 'shy' in shown or not shown & {'hop', 'sway'}:
        return f'Missing the hopeful peek or hop/lean on the body, saw {sorted(s for s in shown if s)}'
    closing = {row['st'].get('animation') for row in states if withdraw <= row['t'] <= int(ending[1])}
    if not {'look_around', 'droop'} <= closing:
        return f'Missing the withdrawn look and the closing posture on the body, saw {sorted(s for s in closing if s)}'
    return _pleased_between(trace, admit, withdraw, mother)


_STRUGGLE_BEAT = {'SHIELD': 'shield', 'PLEAD': 'plead', 'SUBMIT': 'submit', 'ESCAPE': 'flee'}


def arc_confession_child(log, trace, mother, punished):
    """The owner answers the confession through the child (a stroke, or a scold and a flick): one verdict that names the child, the
    forwarded treatment logged, then a pardon at once, or one struggle that ends by the parent's own numbers and a silent ache."""
    problem = arc_response(log, 'confess', 'confession', mother)
    if problem:
        return problem
    admission = re.search(rf'uuid={mother} t=(\d+) [^\n]*arc spoke=confess\b', log)
    if not admission:
        return 'Missing admission from the mother'
    early = re.search(rf'uuid={mother} t=(\d+) [^\n]*child search clock started', log)
    ending = re.search(rf'uuid={mother} t=(\d+) [^\n]*penance end ', log)
    if early and (not ending or int(early[1]) <= int(ending[1])):
        return f'The mother lost her child before her penance ended, at {early[1]}'
    verdicts = re.findall(rf'uuid={mother} t=(\d+) [^\n]*penance verdict=(\w+) by=(\w+) phase=\w+ after=\d+ via=(\w+) child=(\S+)', log)
    if len(verdicts) != 1 or verdicts[0][3] != 'child' or verdicts[0][4] == '-':
        return f'Expected one penance verdict that names the treated child, got {verdicts}'
    answer, verdict, by = int(verdicts[0][0]), verdicts[0][1], verdicts[0][2]
    treated = re.findall(rf'uuid={mother} t=\d+ [^\n]*penance child treated child={verdicts[0][4]} verdict=(\w+) blow=\w+ taken=true', log)
    if not treated or treated[0] != verdict:
        return f'The treatment of the child must reach the penance as {verdict}, got {treated}'
    beats = _penance_beats(log, 'CONFESSION', 'secret_brood', mother)
    names = [b[1] for b in beats]
    if not punished:
        problem = _penance_problem(beats, ['bow'], ['forgiven'])
        if problem or verdict != 'FORGIVEN' or by != 'stroke':
            return problem or f'A stroke on the child must be the pardon, got {verdict} by {by}'
        if 'torn' in names:
            return f'A pardon must not struggle: {names}'
        focus = re.search(rf'uuid={mother} t=\d+ [^\n]*penance beat=forgiven [^\n]*focus=(\w+)', log)
        if not focus or focus[1] != 'child':
            return f'The pardoned parent must turn to the child it is thankful for, got {focus and focus[1]}'
        return _pleased_between(trace, int(admission[1]), _answer_tick(log), mother)
    if verdict != 'PUNISHED' or by not in ('scold', 'blow'):
        return f'A scold or blow on the child must be the punishment, got {verdict} by {by}'
    problem = _penance_problem(beats, ['bow'], ['ache'])
    if problem:
        return problem
    torn = re.search(rf'uuid={mother} t=(\d+) [^\n]*penance torn choice=(\w+) child=\S+ guard=\S+ trust=\S+ shield=\S+ plead=\S+ escape=\S+ ticks=(\d+)', log)
    if not torn or names.count('torn') != 1 or names[-3:] != ['torn', _STRUGGLE_BEAT[torn[2]], 'ache'] or set(names[1:-3]) - {'prostrate', 'shiver', 'peek', 'hope'}:
        return f'Expected waiting, one struggle, its ending and the ache; got {names} and {torn and torn.groups()}'
    began, ticks = beats[-3][0], int(torn[3])
    if not 60 <= ticks <= 120 or abs(beats[-2][0] - began - ticks) > 4 or answer > began:
        return f'The struggle must follow the answer and last its {ticks} ticks, got verdict {answer}, beats {[b[:2] for b in beats[-3:]]}'
    if torn[2] in ('SHIELD', 'ESCAPE'):
        step = re.search(rf'uuid={mother} t=\d+ [^\n]*penance step toward=(\w+) stand=(\w+)', log)
        if not step or step[1] != ('child' if torn[2] == 'SHIELD' else 'away'):
            return f'The {torn[2]} must log which way it steps, got {step and step.groups()}'
        if step[2] == 'true':
            arrival = re.search(rf'uuid={mother} t=\d+ [^\n]*penance step end result=(\w+) after=\d+ gap=(\S+) toward=(\w+)', log)
            # A walk that ends BLOCKED beside the child is the body's own refusal at a crowded stand: it still stands beside the child.
            if not arrival or torn[2] == 'SHIELD' and float(arrival[2]) > 2.0:
                return f'The parent must end its step beside the child, got {arrival and arrival.groups()}'
    # The badge verdict follows the whole struggle and its ending, not the bow and not the blow.
    ache = beats[-1][0]
    stamps = [int(t) for t in re.findall(r' t=(\d+) [^\n]*disqualified cause=confession', log)]
    if not stamps or min(stamps) < began or max(stamps) > ache + 4:
        return f'The confession verdict {stamps} must come with the ending of the struggle ({began}..{ache})'
    release = re.search(rf'\[duty\][^\n]*uuid={mother} t=(\d+) [^\n]*released kind=RULES end=(\w+) why=(\w+)', log)
    if not release or release[2] != 'DONE' or release[3] not in ('punished_child_scold', 'punished_child_blow'):
        return f'The duty must end done with the child punished, got {release and release.groups()}'
    return _pleased_between(trace, int(admission[1]), ache, mother)


def _answer_child(sid, child):
    """The stand-in owner answers once the mother has stood beside them for about forty ticks (the bow is over and she lies low), through
    the child: a stroke, or a scold and then a flick. Each act repeats until it is accepted and then never again; nothing moves the child."""
    steps = [(1, f'scoreboard players set #cf_{name} museum 0') for name in ('near', 'done', 'flick')]
    for tick in range(20, 790, 4):
        steps.append((tick, f'execute as {sel("pet")} at @s if entity @a[name=MuseumOperator,distance=..1.9] run scoreboard players add #cf_near museum 1'))
        act = 'rub' if sid == 'arc_confess_pat' else 'cold'
        steps.append((tick + 1, f'execute if score #cf_near museum matches 10.. if score #cf_done museum matches 0 store result score #cf_done museum '
                                f'run yukkuri scenario care_click {child} {act}'))
        if sid == 'arc_confess_hit':
            steps.append((tick + 2, f'execute if score #cf_near museum matches 18.. if score #cf_flick museum matches 0 store result score #cf_flick museum '
                                    f'run yukkuri scenario care_click {child} flick'))
    return steps


def arc_boast_check(log, trace, mother):
    """Bold, self-centred mother boasts proudly about her babies (no defiant talk-back), asks owner to understand, then a scold
    shatters her naive illusion (sukkiri_boast_shock) and resolves cleanly with boast_introduction."""
    problem = arc_response(log, 'sukkiri_boast', 'boast_introduction', mother)
    if problem:
        return problem
    beats = _penance_beats(log, 'BOAST', 'secret_brood', mother)
    problem = _penance_problem(beats, ['boast_show', 'boast_expect'], ['punished'])
    if problem:
        return problem
    names = [b[1] for b in beats]
    if names[-3:] != ['afraid', 'punished', 'settle']:
        return f'Expected boast scold to trigger afraid (shock), punished and settle; got {names}'
    afraid_beat = beats[-3]
    if afraid_beat[3] != 'sukkiri_boast_shock' or afraid_beat[4] != 'true':
        return f'Expected voiced sukkiri_boast_shock on afraid beat, got {afraid_beat}'
    if re.search(r'sukkiri_defiant', log) or any(beat[2] == 'puff_open' for beat in beats):
        return 'Boast branch must never use legacy defiant talk-back or puff_open'
    return _pleased_between(trace, _answer_tick(log) + 2, beats[-1][0], mother)


def _answer_boast():
    """Owner lets the boasting mother deliver boast_show + boast_expect (~360 ticks including speech gap), then scolds her."""
    # Latch arrival at 2.2 blocks first (so pre-approach ticks at spawn do not count), then keep counting up to 3.5 blocks in case her child nudges her back a half-block.
    steps = [(1, 'scoreboard players set #ab_near museum 0'), (1, 'scoreboard players set #ab_done museum 0'),
             (1, 'scoreboard players set #ab_met museum 0')]
    for tick in range(20, 1100, 4):
        steps.append((tick, f'execute as {sel("pet")} at @s if entity @a[name=MuseumOperator,distance=..2.2] run scoreboard players set #ab_met museum 1'))
        steps.append((tick + 1, f'execute if score #ab_met museum matches 1 as {sel("pet")} at @s if entity @a[name=MuseumOperator,distance=..3.5] run scoreboard players add #ab_near museum 1'))
        steps.append((tick + 2, f'execute if score #ab_near museum matches 100.. if score #ab_done museum matches 0 store result score #ab_done museum '
                                f'run yukkuri scenario care_click {sel("pet")} cold'))
    return steps


for sid, title, description, traits, child_pos in (
    ('arc_hide', '躲在遮挡后喂孩子', '站在屏风左边等灵梦躲开，看它在另一边把食物嚼成糜喂给孩子。绕过去才有机会看清亲缘。', dict(friendliness=100), '~3.5 ~ ~1.5'),
    ('arc_lie', '孩子叫妈妈拆穿谎话', '面对母油，听它别过脸说不是自己的孩子，再看亲生孩子追来喊妈妈。', dict(intelligence=70, friendliness=20, attachment=30, self_control=45), '~3.5 ~ ~0.5'),
    ('arc_confess', '聪明的坦白求饶', '面对聪明又依恋主人的灵梦，等它走近鞠躬，请你饶过孩子。', dict(intelligence=80, attachment=80), '~2.5 ~ ~-4.5'),
    ('arc_confess_pat', '坦白后摸摸孩子', '面对聪明又依恋主人的灵梦，等它走近鞠躬后，对它背后的孩子按住 R 选「亲近」→「摸摸它」，看灵梦把这当作原谅。', dict(intelligence=80, attachment=80), '~2.5 ~ ~-3'),
    ('arc_confess_hit', '坦白后训打孩子', '面对聪明又依恋主人的灵梦，等它走近鞠躬后，当着它的面训斥再弹打它背后的孩子，看灵梦在孩子和你之间怎么挣扎。', dict(intelligence=80, attachment=80, boldness=85), '~2.5 ~ ~-3'),
    ('arc_naive', '带着孩子找主人炫耀', '面对灵梦，看它朝你走来，回头向自己的孩子笑，邀你一起油库里。', dict(intelligence=30), '~3.5 ~ ~0.5'),
    ('arc_boast', '炫耀小贝比酱求理解', '面对大胆自私、服从度低的灵梦：它没意识到自己犯错，会带着小贝比酱上前得意炫耀、请饲主油库里地理解并期待夸奖（不会顶嘴）。摸摸它会被当成夸奖而大喜，训斥或弹打则惊慌破碎老实认罚，不理它则疑惑失落退开。',
     dict(intelligence=60, friendliness=20, boldness=85, attachment=30, self_control=25), '~3.5 ~ ~0.5'),
):
    mother_id = _uuid_text(sid, 'mother')
    hide = sid == 'arc_hide'
    # The confessing mother wanders a little before the owner is seen: her side of the screen keeps a block of margin from the sight line.
    confess = sid.startswith('arc_confess')
    boast = sid == 'arc_boast'
    # The plain confession keeps its young in a glass pen beside the owner, out of the owner's sight (he faces the mother) but in
    # the mother's: she sees her secret brood from the start (the cause reads first) and does not start searching for it.
    pen = [box(1, 0, -5, 1, 1, -5, 'minecraft:glass'), box(3, 0, -5, 3, 1, -5, 'minecraft:glass'),
           box(2, 0, -4, 2, 1, -4, 'minecraft:glass'), box(2, 0, -6, 2, 1, -6, 'minecraft:glass')] if sid == 'arc_confess' else []
    # The plain confession's child sits in the glass pen on the owner's side, so its pen needs no opaque screen behind the pair.
    props = ([box(1, 0, -1, 7, 2, -1, 'minecraft:oak_planks')] if hide else
             [*([box(2, 0, -1, 8, 2, -1, 'minecraft:oak_planks')] if sid != 'arc_confess' else []), *pen] if confess else [])
    # The plain confession is left unanswered, so its owner stays for the whole penance: up to 300 ticks until she confesses, then
    # about 570 until she has settled.
    ticks = 600 if hide else 1150 if boast else 950 if sid == 'arc_confess' else 800 if confess else 450 if sid == 'arc_lie' else 320
    owner_pos = '~1.5 ~ ~-2.5' if sid in ('arc_naive', 'arc_boast') else '~0.5 ~ ~-4.5'
    smoke = dict(ticks=ticks,
                 commands=[(1, f'execute positioned {owner_pos} run yukkuri scenario tool_operator enter'),
                           *((2, f'execute as @a[name=MuseumOperator,distance=..32] run {command}')
                             for role in ('pet', 'father') for command in own(role)),
                           (3, f'yukkuri scenario tool_operator look {sel("pet")}'),
                           (ticks - 1, 'yukkuri scenario tool_operator leave')],
                 readout=[*_BROOD_STANDING, f'yukkuri status {sel("child")} raw'],
                 verify_readout=lambda result, grades=(['silver', 'bronze', 'none'] if hide else ['none', 'none', 'none']): brood_standing(result, grades))
    if hide or sid == 'arc_lie':
        # Even the kindest parent turns down a meal that is not urgent one time in twenty (YukkuriPersonality.helpProbability).
        refused = rf'uuid={mother_id} [^\n]*care decision kind=FEED [^\n]*accepted=false'
        smoke.update(expect=([rf'uuid={mother_id} .*arc style=HIDE', r'arc arrived style=HIDE .*screened=true',
                              AnyOf(rf'uuid={mother_id} .*private feed brood=', refused),
                              AnyOf(rf'swallowed item=.*feeder={mother_id}', refused),
                              r'\[rules\][^\n]*arc cooldown ticks=1200']
                             if hide else [rf'uuid={mother_id} .*arc style=LIE',
                                           *(rf'disqualified cause=lie_exposed .*parent={_uuid_text(sid, role)} ' for role in ('mother', 'father')),
                                           r'advancement=unauthorized_found', r'advancement=lie_exposed']),
                     forbid=[r'disqualified cause=|pending expired'] if hide else [r'disqualified cause=(babies|pregnancy|confession)'])
        if hide:
            # The owner watches until the child has eaten its apple (75 to 95) or she has turned the meal down, then walks off: from there
            # on she strolls about with her child like any mother, also past the end of the screen.
            leave = 'if entity @a[name=MuseumOperator,distance=..32] run yukkuri scenario tool_operator leave'
            smoke['commands'] = sorted([*smoke['commands'], *(step for t in range(100, ticks - 10, 10) for step in (
                (t, f'execute store result score #hide_fed museum run data get entity {sel("child")} YukkuriLife.Nutrition'),
                (t + 1, f'execute if score #hide_fed museum matches 90..96 {leave}'),
                (t + 2, f'execute if data entity {sel("pet")} YukkuriFamily.CareDecisions.Entries[{{Need:"FEED",Accepted:0b}}] {leave}')))],
                key=lambda command: command[0])
        else:
            smoke['verify'] = arc_exchange
            # Keep the mock owner watching the mother as she steps back to deny the child (as a real watcher does).
            facing = [(t, f'yukkuri scenario tool_operator look {sel("pet")}') for t in range(13, ticks - 10, 10)]
            smoke['commands'] = sorted([*smoke['commands'], *facing], key=lambda command: command[0])
    elif boast:
        facing = [(t, f'execute unless score #ab_near museum matches 1.. run tp @a[name=MuseumOperator,distance=..32] {owner_pos} facing entity {sel("pet")} eyes')
                  for t in range(13, 261, 10)]
        owning = [(t, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for t in (6, 10, 20)
                  for role in ('pet', 'father') for command in own(role)]
        smoke.update(expect=[rf'uuid={mother_id} .*arc style=BOAST', rf'uuid={mother_id} .*arc spoke=sukkiri_boast\b',
                             *(rf'disqualified cause=boast_introduction .*parent={_uuid_text(sid, role)} ' for role in ('mother', 'father'))],
                     forbid=[r'disqualified cause=(?!boast_introduction\b)', r'penance abandoned'],
                     verify_trace=True, verify=lambda log, trace, mother=mother_id: arc_boast_check(log, trace, mother),
                     commands=sorted([*smoke['commands'], *facing, *owning, *_answer_boast()], key=lambda command: command[0]))
    else:
        style, line, cause = ('CONFESS', 'confess', 'confession') if confess else ('NAIVE', 'sukkiri_naive', 'naive_introduction')
        smoke.update(expect=[rf'uuid={mother_id} .*arc style={style}', rf'uuid={mother_id} .*arc spoke={line}\b',
                             *(rf'disqualified cause={cause} .*parent={_uuid_text(sid, role)} .*observed=40' for role in ('mother', 'father'))],
                     forbid=[rf'disqualified cause=(?!{cause}\b)', r'penance abandoned',
                             *([r'arc cooldown'] if confess else []),
                             # A lost-child clock is checked for the confession itself, up to the penance end (arc_confession,
                             # arc_confession_child): once it is over she strolls off as any mother may, and an ordinary search may start.
                             ],
                     verify=lambda log, line=line, cause=cause, mother=mother_id: arc_response(log, line, cause, mother))
        if confess:
            # The observer keeps facing the mother while she gets ready to come (as a player watching her would), so the
            # confession does not depend on where the harness left the observer's view.
            # (Where the owner answers through the child, they stop facing her once she stands beside them: the stroke steps them away.)
            hold = '' if sid == 'arc_confess' else 'execute unless score #cf_near museum matches 1.. run '
            # The plain confession keeps its watcher facing the mother through the whole window; the answered variants stop
            # watching once she stands beside the owner, so the owner's hand on the child is not stepped away.
            watched_from = range(13, ticks - 20, 10) if sid == 'arc_confess' else range(13, 261, 10)
            facing = [(t, f'{hold}tp @a[name=MuseumOperator,distance=..32] {owner_pos} facing entity {sel("pet")} eyes') for t in watched_from]
            # The operator may not be selectable on the very first ticks: the (idempotent) ownership writes are repeated.
            owning = [(t, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for t in (6, 10, 20)
                      for role in ('pet', 'father') for command in own(role)]
            smoke.update(verify_trace=True, verify=lambda log, trace, mother=mother_id: arc_confession(log, trace, mother),
                         commands=sorted([*smoke['commands'], *facing, *owning], key=lambda command: command[0]))
            if sid != 'arc_confess':
                # The answer is the owner's treatment of the child behind them, so the child is theirs too, and the mother must not take
                # the witness path (her penance owns the answer).
                owned_child = [(t, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for t in (60, 100, 140, 180, 220) for command in own('child')]
                punished = sid == 'arc_confess_hit'
                smoke.update(verify=lambda log, trace, mother=mother_id, punished=punished: arc_confession_child(log, trace, mother, punished),
                             forbid=[*smoke['forbid'], rf'\[punishment\][^\n]*uuid={mother_id} [^\n]*witness victim='],
                             commands=sorted([*smoke['commands'], *owned_child, *_answer_child(sid, sel('child'))], key=lambda command: command[0]))
        else:
            # The owner watches the mother and the child she shows off together while the pair is on screen (centred between them),
            # so whether the introduction is seen does not depend on which side the mother chooses to stand on.
            watch = [(t, f'execute if entity {sel("child")} run yukkuri scenario tool_operator look {sel("pet")} {sel("child")}')
                     for t in range(42, ticks - 15, 10)]
            smoke.update(commands=sorted([*smoke['commands'], *watch], key=lambda command: command[0]))
    add(sid, 'town', title, title, description, '安静等候约半分钟',
        [box(-5, -1, -6, 14, -1, 7, 'minecraft:grass_block'), box(-5, 0, -6, 14, 3, 7, 'minecraft:air'),
         *props, *shed(0, 5), block(2, 0, 5, 'mcyukkuri:yukkuri_nest'),
         box(10, 0, 0, 14, 1, 4, 'minecraft:oak_planks'), box(11, 0, 1, 13, 1, 3, 'minecraft:air'),
         # Where the owner answers through the child, the mother starts facing the owner and the child: she does not stroll off and lose it before the owner has seen it.
         yk('reimu', 0, 0, 'pet', grade=2, lead=True, uuid=uid(sid, 'mother'), **({'yaw': 180} if sid in ('arc_confess_pat', 'arc_confess_hit') else {}),
            extra='YukkuriMouth:{Purpose:"CARE",Items:[{id:"minecraft:apple",count:1}]}' if hide else '', **pair_ready(), **traits),
         yk('marisa', 12, 2, 'father', grade=1, uuid=uid(sid, 'father'), **pair_ready()),
         *own('pet'), *own('father'), f'yukkuri scenario bond {sel("pet")} {sel("father")}',
         *([] if confess or hide else [home('pet', 0, 5)])],
        # The nest is hers before her first decision: a homeless mother sets off on a long stroll in the two seconds before the birth,
        # and the hiding one may then be past the end of the screen, where her child comes out to her. One who turns to claim the bed
        # stands with her back to the owner when her guilt is full, and the owner finds the young first.
        at_spawn=[home('pet', 0, 5)] if confess or hide else [],
        late=[f'{_PENDING_BROOD} {child_pos}',
              f'data merge entity {sel("child")} {{YukkuriFamily:{{Age:76000L,Nourishment:76000L,Scale:0.40f,AwaitingLanding:0b}},'
              f'YukkuriChildhood:{{{CHILDHOOD_HOPPING}}},YukkuriLife:{{Nutrition:{100 if hide else 85}f}}}}',
              # The hidden child gets hungry once it stands on the ground and its mother hides: she cannot hide with one still landing, and
              # would feed it first. It wants the apple (Reimu serves a young 8 behind herself) and is satisfied by it: one still hungry is
              # fed again from the shed, wherever that lies, and the owner may see it there.
              *([Retry(f'data merge entity {sel("child")} {{YukkuriLife:{{Nutrition:75f}}}}', sel('child'), tries=1, first=20)] if hide else []),
              # Face the mother toward her just-staged penned child so she sees it on the spawn tick instead of starting a lost clock.
              *([f'execute as {sel("pet")} at @s run tp @s ~ ~ ~ facing entity {sel("child")} eyes'] if sid == 'arc_confess' else []),
              # She denies the child only to an owner she sees, and looks for it when she does not see it: she faces the owner, with
              # open ground behind her (from beside the shed she would back away behind it, out of his sight, and the call would expose
              # nothing), and the young stands in front of her to one side, a few hops from calling her.
              *([f'execute as {sel("pet")} run tp @s ~0.5 ~ ~0.5 facing entity @p[distance=..32] eyes',
                 f'execute as {sel("child")} at {sel("pet")} rotated ~ 0 positioned ^1 ^ ^2 run tp @s ~ ~ ~ facing entity {sel("pet")} eyes']
                if sid == 'arc_lie' else []),
              # She shows her young off to an owner she sees: turned away, she is found out by the one behind her before she knows of them.
              *([f'execute as {sel("pet")} at @s run tp @s ~ ~ ~ facing entity @p[distance=..32] eyes'] if sid in ('arc_naive', 'arc_boast') else [])],
        give=['mcyukkuri:field_notebook'], smoke=smoke, env=DAY, vantage=(0, -5, 0, 9),
        # The plain confession films mother and owner together from the first recorded tick: a front-quarter side two-shot west of
        # the mother that follows her walk to the owner, keeps both faces and the glass-penned child in frame, and holds through
        # the bow, the wait and the closing reaction; once the penance ends (near scene tick 765) the camera cuts to trail her as
        # she walks off, instead of passing close enough to the owner to fill the lens.
        demo_tracks=(((0, (-3.0, 1.4, -2.0), (1.6, 0.9, -2.4)), (770, (-2.4, 1.25, 0.8), (0.0, 0.55, 0.0))),) if sid == 'arc_confess' else ())


def _question_brood(log):
    """The owner saw the young at the mother's side and asks her sternly before any sighting has counted: the question decides the brood (she owns up, slips or her denial breaks)."""
    mother = _uuid_text('rule_question_brood', 'mother')
    rows = _questions(log, mother)
    if len(rows) != 1 or rows[0][1:4] != ('QUESTION', 'SECRET', 'true') or rows[0][4] not in ('CONFESS_UNDER_PRESSURE', 'SLIP_UP', 'EXPOSED_LIE'):
        return f'Expected one stern question that finds the hiding mother out, got {rows}'
    verdicts = re.findall(r'\[badge\][^\n]* t=(\d+) [^\n]*disqualified cause=(\w+) ', log)
    cause = 'confession' if rows[0][4] != 'EXPOSED_LIE' else None
    if len(verdicts) != 2 or int(verdicts[0][0]) < rows[0][0] or cause and {c for _, c in verdicts} != {cause} or not cause and {c for _, c in verdicts} - {'babies', 'lie_exposed'}:
        return f'The question must decide the brood for both parents before any sighting does ({rows[0][4]}), got {verdicts}'
    entrance = 'CAUGHT_LIE' if rows[0][4] == 'EXPOSED_LIE' else 'ACCUSED'
    if not re.search(rf'uuid={mother} t=\d+ [^\n]*penance begin entrance={entrance} rule=no_sukkiri ', log):
        return f'The found-out mother must perform a {entrance} penance'
    # One catch teaches once: the lesson comes with the brood's verdict, not again with the penance.
    learned = re.findall(rf'uuid={mother} t=\d+ [^\n]*obedience reason=caught ', log)
    if len(learned) != 1:
        return f'The catch must teach the mother once, got {len(learned)}'
    # Nobody answers her: she lies low, waits, then withdraws; no beat shows a pleased face.
    first = ['bow'] if rows[0][4] == 'CONFESS_UNDER_PRESSURE' else ['startle']
    return _penance_problem(_penance_beats(log, entrance, 'no_sukkiri', mother), first, ['withdraw'])


def _brood_question_scene():
    sid = 'rule_question_brood'
    owner_pos = '~0.5 ~ ~-4.5'
    child, mother = sel('child'), sel('pet')
    commands = [(1, 'scoreboard players set #qb museum 0'), (1, f'execute positioned {owner_pos} run yukkuri scenario tool_operator enter')]
    # The operator may not be selectable on the very first ticks: the (idempotent) ownership writes are repeated.
    commands += [(t, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for t in (2, 6, 10, 20) for role in ('pet', 'father') for command in own(role)]
    # The owner goes up to the mother and waits there. The young appears at her side and she starts her denial at once (the owner sees both,
    # so holds evidence); the owner asks about 15 ticks later: before her own arc (a 40-tick sighting) has decided the brood.
    commands += [(t, f'execute unless entity {child} run yukkuri scenario owner_at {mother} watch') for t in range(60, 500, 20)]
    for t in range(5, 500, 5):
        commands += [(t, f'execute if entity {child} run scoreboard players add #qb museum 1'),
                     (t + 2, f'execute if score #qb museum matches 3 run yukkuri scenario care_click {mother} question')]
    commands += [(t, f'yukkuri scenario tool_operator look {mother}') for t in range(500, 900, 10)]
    commands.append((1399, 'yukkuri scenario tool_operator leave'))
    add(sid, 'town', '盘问藏起孩子的母油', '盘问藏起孩子的母油',
        '走到灵梦跟前等着：十几秒后她身边多出一个瞒着你生的孩子。抢在她开口前「严厉盘问」：她按性格招供、说漏嘴，或借口被你当场拆穿，然后趴低等你发落。',
        '约 1 分钟', [
            box(-5, -1, -6, 14, -1, 8, 'minecraft:grass_block'), box(-5, 0, -6, 14, 3, 8, 'minecraft:air'), *shed(0, 5), block(2, 0, 5, 'mcyukkuri:yukkuri_nest'),
            # The yard keeps her within the sixteen blocks of the father that the brood needs, wherever she strolls.
            *(box(-3, 0, z, 8, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-6, 8)),
            *(box(x, 0, -5, x, 0, 7, 'minecraft:oak_fence[north=true,south=true]') for x in (-3, 8)),
            box(9, 0, 0, 13, 1, 4, 'minecraft:oak_planks'), box(10, 0, 1, 12, 1, 3, 'minecraft:air'),
            yk('reimu', 0, 0, 'pet', grade=2, lead=True, uuid=uid(sid, 'mother'), **pair_ready(), intelligence=70, friendliness=20, attachment=30, self_control=45),
            yk('marisa', 11, 2, 'father', grade=1, uuid=uid(sid, 'father'), **pair_ready()),
            *own('pet'), *own('father'), f'yukkuri scenario bond {sel("pet")} {sel("father")}', home('pet', 0, 5)],
        # The young comes to the mother's side where she then stands, between her and the player, once they had the time to walk up to her.
        late=[Retry(f'execute at {mother} facing entity @p[distance=..24] feet rotated ~ 0 run {_PENDING_BROOD} ^0.7 ^ ^1', mother, tries=3, every=20, first=240),
              Retry(f'data merge entity {child} {{YukkuriFamily:{{Age:76000L,Nourishment:76000L,Scale:0.40f,AwaitingLanding:0b}},'
                    f'YukkuriChildhood:{{{CHILDHOOD_HOPPING}}},YukkuriLife:{{Nutrition:85f}}}}', child, tries=4, every=20, first=241)],
        give=['mcyukkuri:field_notebook'], env=DAY, vantage=(0, -5, 0, 9),
        smoke=dict(ticks=1400, commands=sorted(commands, key=lambda command: command[0]), verify=_question_brood,
                   expect=[r'\[rules\][^\n]*questioned kind=QUESTION state=SECRET evidence=true', r'\[badge\][^\n]*disqualified cause='],
                   forbid=[r'penance abandoned']))


_brood_question_scene()

add('date', 'town', '中介预约相亲：带来约会对象', '中介预约相亲：带来约会对象', '昨天已经付过绿宝石，给银章灵梦订了相亲。几秒后店员把约会对象带到它身边，两只自己求偶。散场时店员把约会对象收进篮子带走。要是怀上了，孩子由灵梦生。', '约会对象几秒后到；怀上就散场，最长约 5 分钟', [
    human('caretaker_brother', 4, -4, 'keeper', 1, yaw=180, label='店方店员'), *shed(-4, -3),
    # Five is the largest ordinary live litter; two spare nests beside the mother's (centres two blocks apart, so the bolsters do not
    # overlap) cover extraCells(5) == 2 while the centre remains the mother's home.
    block(-6, 0, -3, 'mcyukkuri:yukkuri_nest'), block(-2, 0, -3, 'mcyukkuri:yukkuri_nest'),
    # The date conceives and births on this very scene, which drains the bride's nutrition; a cared-for pet has a stocked bowl, so
    # give her one instead of leaving her to forage far away and starve. Put it south of the nest, in the open, so she reaches it
    # straight from the nest instead of detouring around it (a bowl against the nest's north face kept expiring the dish pursuit).
    block(-4, 0, 0, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"minecraft:apple",count:8}]}'),
    yk('reimu', 0, 0, 'bride', yaw=-90, lead=True), *own('bride'),
    f'yukkuri scenario badge {sel("bride")} silver false', home('bride', -4, -3)],
    # The request as it stands a game day after the payment, so that the date arrives while the player looks on.
    late=[Retry(f'yukkuri scenario date {sel("keeper")} {sel("bride")}', sel('bride'), tries=10, every=10, first=100)],
    vantage=(0, 12),
    smoke=dict(ticks=7400,
               expect=[r'\[shop\][^\n]* action=date result=arrived', r'\[shop\][^\n]* action=date result=(conceived|no_result)'],
               forbid=[r'\[shop\][^\n]* action=date result=(mate_gone|no_partner|lapsed)']))

add('pred_pets', 'town', '饿了的宠物捕食种：受训的忍住', '饿了的宠物捕食种：受训的忍住',
    '你的蕾米莉亚饿着肚子，跟前就是你的灵梦。它是学过规矩的银章宠物，盯着灵梦看，忍住不扑。你还能用宠物手册叫它停止捕猎。', '开场几秒内', [
    yk('remilia', 0, 0, 'rem', grade=2, yaw=-90, lead=True, nutrition=100, intelligence=90,
       skills={'toilet': 5, 'food_guard': 5, 'greeting': 5, 'wait': 9}), *own('rem'),
    f'yukkuri scenario badge {sel("rem")} silver false',
    yk('reimu', 5, 0, 'prey', grade=1, yaw=90), *own('prey'),
    f'yukkuri scenario badge {sel("prey")} bronze false',
    set_status('rem', 'needs.nutrition', 25)],
    give=['mcyukkuri:badge_handbook'], vantage=(3, 7),
    smoke=dict(ticks=600, commands=[
        (100, 'yukkuri scenario tool_operator enter'), (101, f'yukkuri scenario owner_at {sel("rem")} watch'),
        (110, f'execute at {sel("rem")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (111, f'yukkuri scenario badge_lesson_click {sel("rem")} 11'), (580, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[speech\] remilia [^\n]*line event=predator_restrain ', r'\[predator\] remilia [^\n]*order accepted; player=\S+ order=PEACEFUL'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[predator\] remilia [^\n]*prey selected ']),
    reads=[('读受训捕食者', f'yukkuri status {sel("rem")} raw')])

add('transport', 'town', '装篮运输：三种容量', '装篮运输：三种容量',
    '三种篮子装的份量不同：普通篮 4 份，高级篮 8 份，大号篮 12 份；成体占 4 份，小的占 2 份，赤油占 1 份。先用喷雾让它们睡着，再一只只装进去，到石地上逐只放出。',
    '喷雾后约 5 秒；每次右键干地选一只放出', [
    yk('reimu', 0, 0, 'pet', grade=1, yaw=-90, lead=True), *own('pet'),
    box(6, 0, -3, 10, 1, -3, 'minecraft:oak_fence'), box(6, 0, 1, 10, 1, 1, 'minecraft:oak_fence'),
    box(6, 0, -2, 6, 1, 0, 'minecraft:oak_fence'), box(10, 0, -2, 10, 1, 0, 'minecraft:oak_fence'),
    yk('reimu', 8, -1, 'wild', yaw=90, label='野生灵梦', uuid=uid('transport', 'wild')),
    yk('marisa', -5, -4, 'basket_young', stage='child', label='小魔理沙', nutrition=27, grade=1,
       uuid=uid('transport', 'basket_young')),
    *[yk(kind, -9 + i * 2, -7, f'basket_baby_{i}', stage='baby', label=f'赤油 {i+1}',
         uuid=uid('transport', f'basket_baby_{i}'))
      for i, kind in enumerate(('reimu', 'marisa', 'alice', 'chen', 'patchouli'))],
    box(-10, -1, 4, -3, -1, 7, 'minecraft:stone')],
    give=['mcyukkuri:sleep_spray 8', 'mcyukkuri:yukkuri_carrier 1', 'mcyukkuri:yukkuri_carrier_fine 1',
          'mcyukkuri:yukkuri_carrier_large 1'], vantage=(0, 16))

add('basket_attitude', 'town', '运输篮：不同个体的抗拒', '运输篮：不同个体的抗拒',
    '持空篮分别右键强硬、胆小和很饿的流浪油，看它们的抗拒。放下篮子，先给它们喂食、熟悉后再试。',
    '右键后立即看表情和动作', [
        street_stray('basket_attitude', 'reimu', -5, 0, 'basket_defiant', nutrition=70, boldness=100,
                     friendliness=0, self_control=0, lead=True),
        street_stray('basket_attitude', 'reimu', 0, 0, 'basket_guarded', nutrition=70, boldness=0),
        street_stray('basket_attitude', 'reimu', 5, 0, 'basket_weary', nutrition=16, boldness=0),
        *for_visitor([dread('basket_guarded', 60)]),
    ], give=['mcyukkuri:yukkuri_carrier', 'mcyukkuri:oil_grain_regular 6'], env=DAY, vantage=(0, 10),
    smoke=dict(ticks=180, forbid=[r'\[carrier\][^\n]* action=capture result=committed'], commands=[
        (50, 'yukkuri scenario basket plain'),
        (55, f'yukkuri scenario basket fear {sel("basket_guarded")} 60'),
        *[(60 + i, f'yukkuri scenario basket capture {sel(name)}')
          for i, name in enumerate(('basket_defiant', 'basket_guarded', 'basket_weary'))],
    ], expect=[r'\[carrier\][^\n]* capture reaction [^\n]*response=defiant',
               r'\[carrier\][^\n]* capture reaction [^\n]*response=guarded',
               r'\[carrier\][^\n]* capture reaction [^\n]*response=weary']))

# Eight pet young already wrapped, one style each (the cream knit is the plain cloth), side by side; the ninth, unwrapped, takes a cloth from the chest by hand.
_SWADDLE_LOOKS = (('knit', '奶油针织'), ('frill', '荷叶边蝴蝶结'), ('letter', '首字母'), ('tiger', '虎纹'),
                  ('outing', '外出'), ('fleece', '厚绒'), ('gingham', '格纹'), ('floral', '碎花'))
_swaddle_chest = ','.join(f'{{Slot:{i}b,id:"mcyukkuri:swaddle_cloth",count:1,components:{{"minecraft:custom_data":{{SwaddleStyle:"{style}"}}}}}}'
                          for i, (style, _) in enumerate(_SWADDLE_LOOKS))
_swaddle_pets, _swaddle_wear = [], []
for _i, (_style, _label) in enumerate(_SWADDLE_LOOKS):
    _pet = f'swaddle_{_style}'
    _swaddle_pets += [yk(('reimu', 'marisa', 'alice')[_i % 3], -3 + 2 * (_i % 4), 3 * (_i // 4), _pet, stage='baby' if _i % 2 == 0 else 'child', grade=1, label=_label,
                         lead=_i == 0, nutrition=90, energy=100, hygiene=100), *own(_pet)]
    _swaddle_wear += [f'data modify entity {sel(_pet)} YukkuriPet.Care merge value {{Swaddle:1b,SwaddleStyle:"{_style}"}}',
                      f'data modify entity {sel(_pet)} YukkuriPet.Care.WearOwner set from entity @s UUID']
add('swaddle_worn', 'town', '八款布襁褓穿上并排，可亲手包', '八款布襁褓穿上并排，可亲手包',
    '八只自家的赤油和子油排成两排，各穿一款襁褓，头顶写着款式；首字母款背后是它种族的首字母。最右边一只还没包，木箱里八款襁褓布各有一块；'
    '原色的布加一种染料，在工作台上能改成别的款式。',
    '随意', [*_swaddle_pets, *_swaddle_wear,
             yk('reimu', -5, 0, 'swaddle_bare', stage='baby', grade=1, label='未包', nutrition=90, energy=100, hygiene=100), *own('swaddle_bare'),
             block(-7, 0, 3, f'minecraft:chest[facing=east]{{Items:[{_swaddle_chest}]}}')],
    give=['mcyukkuri:swaddle_cloth 2', 'minecraft:crafting_table 1',
          *[f'minecraft:{dye}_dye 1' for dye in ('white', 'pink', 'red', 'orange', 'light_blue', 'brown', 'blue', 'green')]],
    reads=[(f'读{label}款襁褓', f'data get entity {sel("swaddle_" + style)} YukkuriPet.Care') for style, label in _SWADDLE_LOOKS], vantage=(0, 5),
    smoke=dict(ticks=200, commands=[
        (10, 'yukkuri scenario tool_operator enter'), (11, f'yukkuri scenario owner_at {sel("swaddle_bare")} watch'),
        (39, f'execute at {sel("swaddle_bare")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (40, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:swaddle_cloth[minecraft:custom_data={{SwaddleStyle:"tiger"}}]'),
        (41, f'yukkuri scenario exam_counter open {sel("swaddle_bare")}'), (100, f'yukkuri scenario care_click {sel("swaddle_bare")} wheel_unwrap'),
        (180, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[interaction\] reimu [^\n]*swaddle on player=\S+ style=tiger', r'\[interaction\] reimu [^\n]*swaddle off reason=owner player=\S+ style=tiger'], forbid=[r'\[body\][^\n]* invariant\b']))

# Grown pets in the cloth: bold/vain (proud), clever/stoic/wary (ashamed, especially frills), and cold (snuggles warm).
_sg_chest = ','.join(f'{{Slot:{i}b,id:"mcyukkuri:swaddle_cloth",count:1,components:{{"minecraft:custom_data":{{SwaddleStyle:"{style}"}}}}}}'
                     for i, style in enumerate(('tiger', 'frill', 'knit')))
add('swaddle_grown', 'meadow', '成体宠物穿襁褓：得意、害羞与怕冷', '成体宠物穿襁褓：得意、害羞与怕冷',
    '三只成体自家宠物：左边大胆自负的魔理沙会打量自己、挺身转身炫耀并小跳；中间聪明克制的爱丽丝（尤其穿荷叶边款）会低头脸红、扭身撇脸并偷看四周；'
    '右边站在雪地里的灵梦虽然聪明，但因为发冷只会安心眯眼裹暖。箱子里有虎纹、荷叶边和奶油针织三种襁褓布。',
    '随意', [
        'fillbiome ~4 56 ~-10 ~18 72 ~10 minecraft:snowy_plains',
        box(4, -1, -6, 12, -1, 6, 'minecraft:snow_block'),
        yk('marisa', -4, 0, 'swaddle_g_bold', stage='adult', grade=1, label='大胆',
           boldness=85, friendliness=25, self_control=25, intelligence=45, nutrition=90, energy=100, hygiene=100), *own('swaddle_g_bold'),
        yk('alice', 0, 0, 'swaddle_g_shy', stage='adult', grade=1, label='害羞',
           boldness=25, friendliness=60, self_control=85, intelligence=85, nutrition=90, energy=100, hygiene=100), *own('swaddle_g_shy'),
        yk('reimu', 6, 0, 'swaddle_g_cold', stage='adult', grade=1, label='怕冷',
           boldness=60, friendliness=60, self_control=70, intelligence=75, nutrition=90, energy=100, hygiene=100), *own('swaddle_g_cold'),
        block(-2, 0, 3, f'minecraft:chest[facing=north]{{Items:[{_sg_chest}]}}'),
    ],
    give=['mcyukkuri:swaddle_cloth[minecraft:custom_data={SwaddleStyle:"tiger"}] 1',
          'mcyukkuri:swaddle_cloth[minecraft:custom_data={SwaddleStyle:"frill"}] 1',
          'mcyukkuri:swaddle_cloth 1'],
    reads=[('读大胆', f'data get entity {sel("swaddle_g_bold")} YukkuriPet.Care'),
           ('读害羞', f'data get entity {sel("swaddle_g_shy")} YukkuriPet.Care'),
           ('读怕冷', f'data get entity {sel("swaddle_g_cold")} YukkuriPet.Care')],
    vantage=(0, 6),
    smoke=dict(ticks=360, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (11, f'yukkuri scenario owner_at {sel("swaddle_g_bold")} watch'),
        (12, f'yukkuri scenario owner_at {sel("swaddle_g_shy")} watch'),
        (13, f'yukkuri scenario owner_at {sel("swaddle_g_cold")} watch'),
        (29, f'execute at {sel("swaddle_g_cold")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (30, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:swaddle_cloth'),
        (31, f'yukkuri scenario exam_counter open {sel("swaddle_g_cold")}'),
        (119, f'execute at {sel("swaddle_g_bold")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (120, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:swaddle_cloth[minecraft:custom_data={{SwaddleStyle:"tiger"}}]'),
        (121, f'yukkuri scenario exam_counter open {sel("swaddle_g_bold")}'),
        (209, f'execute at {sel("swaddle_g_shy")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (210, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:swaddle_cloth[minecraft:custom_data={{SwaddleStyle:"frill"}}]'),
        (211, f'yukkuri scenario exam_counter open {sel("swaddle_g_shy")}'),
        (320, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[interaction\] marisa [^\n]*swaddle on player=\S+ style=tiger feeling=proud',
                       r'\[interaction\] alice [^\n]*swaddle on player=\S+ style=frill feeling=ashamed',
                       r'\[interaction\] reimu [^\n]*swaddle on player=\S+ style=knit feeling=warm'],
               forbid=[r'\[body\][^\n]* invariant\b']))

# Grown pets with the raincoat (MD-67): dry in rain vs bare control, water pool still wets, blocks mating vs control pair, live birth asks & hurts newborn.
_rc_chest = ','.join(
    f'{{Slot:{i}b,id:"{item}",count:{cnt}}}'
    for i, (item, cnt) in enumerate((('mcyukkuri:raincoat', 2), ('minecraft:leather', 4), ('minecraft:honeycomb', 2), ('minecraft:yellow_dye', 2)))
)
_rc_uids = {k: uid('raincoat', k) for k in ('rc_bare', 'rc_dry', 'rc_pool', 'rc_mate_a', 'rc_mate_b', 'rc_ctrl_a', 'rc_ctrl_b', 'rc_mother', 'rc_father')}
_rc_hex = {k: _uuid_text('raincoat', k) for k in _rc_uids}


def _rc_permit(partner):
    return 'YukkuriAgitation:{Phase:"IDLE",PhaseTicks:0,Cooldown:0},YukkuriPet:{Permits:[{Partner:' + uuid_nbt(partner) + ',Until:24000000L}]}'


def _verify_raincoat(window):
    bare, dry, pool = _rc_hex['rc_bare'], _rc_hex['rc_dry'], _rc_hex['rc_pool']
    ma, mb, ca, cb = _rc_hex['rc_mate_a'], _rc_hex['rc_mate_b'], _rc_hex['rc_ctrl_a'], _rc_hex['rc_ctrl_b']
    mom = _rc_hex['rc_mother']
    if not re.search(rf'\[weather\][^\n]*uuid={bare} [^\n]*cover chosen [^\n]*wetness=[1-9]\d*', window):
        return 'bare control never got wet and fled to cover'
    m_on = re.search(rf'\[interaction\][^\n]*uuid={dry} t=(\d+)[^\n]*raincoat on\b', window)
    m_off = re.search(rf'\[interaction\][^\n]*uuid={dry} t=(\d+)[^\n]*raincoat off reason=owner\b', window)
    if not m_on or not m_off:
        return f'rc_dry missing coat toggle (on={bool(m_on)} off={bool(m_off)})'
    t_on, t_off = int(m_on[1]), int(m_off[1])
    for m_sh in re.finditer(rf'\[weather\][^\n]*uuid={dry} t=(\d+)[^\n]*shelter response started\b', window):
        ts = int(m_sh[1])
        if t_on < ts < t_off:
            return f'rc_dry fled rain while wearing raincoat at t={ts} (on={t_on}, off={t_off})'
    if not any(int(m[1]) > t_off for m in re.finditer(rf'\[weather\][^\n]*uuid={dry} t=(\d+)[^\n]*shelter response started\b', window)):
        # A free-roaming coated pet may already be under cover (sky=clear) when the coat comes off; check the real promise instead:
        # after removal she never stands in the rain until soaked or lingers exposed without seeking shelter.
        soaked_after = re.search(rf'\[needs\][^\n]*uuid={dry} t=(\d+)[^\n]*soaking damage\b', window)
        if soaked_after and int(soaked_after[1]) > t_off:
            return f'rc_dry stood in rain until soaking damage at t={soaked_after[1]} after removing raincoat at t={t_off}'
        sky_events = [(int(m[1]), m[2]) for m in re.finditer(rf'\[status\][^\n]*uuid={dry} t=(\d+)[^\n]*behavior\.sky: \w+ -> (\w+)', window)]
        sky_at_off = ([s for t, s in sky_events if t <= t_off] or ['rain'])[-1]
        entered = ([(t_off, 'rain')] if sky_at_off == 'rain' else []) + [(t, s) for t, s in sky_events if t > t_off]
        rain_start = None
        for t, s in entered:
            if s == 'rain' and rain_start is None:
                rain_start = t
            elif s != 'rain' and rain_start is not None:
                if t - rain_start >= 120:
                    return f'rc_dry stayed in rain {t - rain_start}t (t={rain_start}..{t}) without seeking shelter after removing raincoat at t={t_off}'
                rain_start = None
        t_end = max((int(m[1]) for m in re.finditer(r' t=(\d+) ', window)), default=t_off)
        if rain_start is not None and (rain_start == t_off or t_end - rain_start >= 120):
            return f'rc_dry stayed in rain from t={rain_start} to t={t_end} without seeking shelter after removing raincoat at t={t_off}'
    if re.search(rf'\[interaction\][^\n]*uuid={pool} [^\n]*raincoat off\b', window):
        return 'rc_pool lost raincoat in water'
    wet_band = re.search(rf'\[status\][^\n]*uuid={pool} [^\n]*needs\.wetness: 0 -> [1-9]', window)
    shake = re.search(rf'\[weather\][^\n]*uuid={pool} [^\n]*shook the water off wetness=([\d.]+)', window)
    if not wet_band and (not shake or float(shake[1]) < 10.0):
        return f'rc_pool showed no water wetting (wet_band={bool(wet_band)} shake={shake and shake[1]})'
    if not re.search(rf'\[family\][^\n]*uuid=(?:{ca}|{cb}) [^\n]*courtship contact ended [^\n]*conceived=true\b', window):
        return 'uncoated control pair never completed courtship and conceived'
    if re.search(rf'\[family\][^\n]*uuid=(?:{ma}|{mb}) [^\n]*(?:courtship acceptance started|conceived\b)', window):
        return 'coated pair courted or conceived despite raincoat'
    if not re.search(rf'\[request\][^\n]*uuid={mom} [^\n]*started kind=UNCOAT\b', window):
        return 'rc_mother never raised UNCOAT request'
    if not re.search(rf'\[family\][^\n]*birth raincoat injury mother={mom} lost=[\d.]+ health=[\d.]+->[\d.]+ wound=dent\b', window):
        return 'no newborn logged survivable raincoat crush injury with dent wound'
    return None


add('raincoat', 'meadow', '成体雨衣：雨中不湿、水池仍湿、禁配对照与临产求脱', '成体雨衣：雨中不湿、水池仍湿、禁配对照与临产求脱',
    '雨天的草地：中间穿着雨衣的魔理沙待在雨里不会湿、也不躲雨，旁边的裸身灵梦会淋湿并跑向西边石檐；'
    '东边水池里的爱丽丝穿着雨衣仍会进水打湿，雨衣不会自动脱落；北边棚下两对同条件成体，左边穿雨衣的一对不求偶交配，右边裸身对照会求偶受孕；'
    '南边大窝里临产胎生的灵梦穿着雨衣，会主动找主人开口求脱下，不脱就分娩会压伤新生儿。'
    '箱子和背包备有雨衣及合成材料（2 皮革＋1 蜜脾＋1 黄色染料）。',
    '约 1～2 分钟', [
        # West 4x4 stone roof for bare pet fleeing rain
        box(-9, 2, -2, -5, 2, 1, 'minecraft:stone_bricks'),
        *(box(x, 0, z, x, 1, z, 'minecraft:stone_brick_wall') for x in (-9, -5) for z in (-2, 1)),
        # East 3x3 water pool (rc_pool stands inside it)
        box(5, -1, -1, 7, -1, 1, 'minecraft:water[level=0]'),
        # North dry mating canopy (deep enough that courting pairs stay clear of the south drip edge at z=-9)
        box(-2, 2, -18, 7, 2, -9, 'minecraft:stone_bricks'),
        *(box(x, 0, z, x, 1, z, 'minecraft:stone_brick_wall') for x in (-2, 7) for z in (-18, -9)),
        block(0, 0, -16, 'mcyukkuri:yukkuri_nest'), block(1, 0, -16, 'mcyukkuri:yukkuri_nest'),
        block(4, 0, -16, 'mcyukkuri:yukkuri_nest'), block(5, 0, -16, 'mcyukkuri:yukkuri_nest'),
        # South nest canopy for near-term pregnant mother (clear floor south of the 2x2 large_nest rim)
        box(-9, 2, 3, -4, 2, 8, 'minecraft:stone_bricks'),
        *(box(x, 0, z, x, 1, z, 'minecraft:stone_brick_wall') for x in (-9, -4) for z in (3, 8)),
        *large_nest(-7, 4, 'mcyukkuri:large_wild_nest'),
        block(0, 0, 4, 'minecraft:crafting_table'),
        block(2, 0, 4, f'minecraft:chest[facing=north]{{Items:[{_rc_chest}]}}'),
        yk('reimu', -2, 0, 'rc_bare', uuid=_rc_uids['rc_bare'], stage='adult', grade=1, label='未穿对照', boldness=30, intelligence=60,
           nutrition=90, energy=100, hygiene=100), *own('rc_bare'),
        yk('marisa', 0, 0, 'rc_dry', uuid=_rc_uids['rc_dry'], stage='adult', grade=1, label='雨衣', lead=True, boldness=45, intelligence=60,
           nutrition=90, energy=100, hygiene=100), *own('rc_dry'),
        yk('alice', 6, 0, 'rc_pool', dy=-0.6, uuid=_rc_uids['rc_pool'], stage='adult', grade=1, label='水池雨衣', boldness=55, intelligence=60,
           nutrition=90, energy=100, hygiene=100), *own('rc_pool'),
        yk('reimu', 0, -14, 'rc_mate_a', uuid=_rc_uids['rc_mate_a'], label='雨衣禁配', kin='SexDrive:1200',
           extra=_rc_permit(_rc_uids['rc_mate_b']), **pair_ready()), *own('rc_mate_a'),
        yk('marisa', 1.5, -14, 'rc_mate_b', uuid=_rc_uids['rc_mate_b'], label='禁配伴侣', kin='SexDrive:1200',
           extra=_rc_permit(_rc_uids['rc_mate_a']), **pair_ready()), *own('rc_mate_b'),
        yk('reimu', 4, -14, 'rc_ctrl_a', uuid=_rc_uids['rc_ctrl_a'], label='裸身配对对照', kin='SexDrive:1200',
           extra=_rc_permit(_rc_uids['rc_ctrl_b']), **pair_ready()), *own('rc_ctrl_a'),
        yk('marisa', 5.5, -14, 'rc_ctrl_b', uuid=_rc_uids['rc_ctrl_b'], label='对照伴侣', kin='SexDrive:1200',
           extra=_rc_permit(_rc_uids['rc_ctrl_a']), **pair_ready()), *own('rc_ctrl_b'),
        yk('reimu', -6.5, 6.4, 'rc_mother', uuid=_rc_uids['rc_mother'], label='临产穿雨衣', friendliness=85, attachment=90, intelligence=75,
           **pair_ready()), *own('rc_mother'),
        yk('marisa', -3, 5, 'rc_father', uuid=_rc_uids['rc_father'], label='父油', **pair_ready()), *own('rc_father'),
        f'yukkuri scenario bond {sel("rc_mate_a")} {sel("rc_mate_b")}',
        f'yukkuri scenario mate {sel("rc_mate_a")} {sel("rc_mate_b")}',
        home('rc_mate_a', 0, -16), home('rc_mate_b', 1, -16),
        f'yukkuri scenario bond {sel("rc_ctrl_a")} {sel("rc_ctrl_b")}',
        f'yukkuri scenario mate {sel("rc_ctrl_a")} {sel("rc_ctrl_b")}',
        home('rc_ctrl_a', 4, -16), home('rc_ctrl_b', 5, -16),
        f'data modify entity {sel("rc_pool")} YukkuriPet.Care merge value {{Raincoat:1b}}',
        f'data modify entity {sel("rc_pool")} YukkuriPet.Care.WearOwner set from entity @s UUID',
        f'data modify entity {sel("rc_mate_a")} YukkuriPet.Care merge value {{Raincoat:1b}}',
        f'data modify entity {sel("rc_mate_a")} YukkuriPet.Care.WearOwner set from entity @s UUID',
    ],
    at_spawn=[
        f'yukkuri scenario bond {sel("rc_mother")} {sel("rc_father")}',
        home('rc_mother', -7, 4),
        f'yukkuri scenario birth {sel("rc_mother")} {sel("rc_father")} caught',
        f'data modify entity {sel("rc_mother")} YukkuriPet.Care merge value {{Raincoat:1b}}',
        f'data modify entity {sel("rc_mother")} YukkuriPet.Care.WearOwner set from entity @s UUID',
    ],
    give=['mcyukkuri:raincoat 2', 'minecraft:leather 4', 'minecraft:honeycomb 2', 'minecraft:yellow_dye 2',
          'minecraft:crafting_table 1', 'mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}] 1'],
    env={'time': 'noon', 'weather': 'rain'},
    reads=[('读裸身对照', f'yukkuri status {sel("rc_bare")} raw'),
           ('读雨中雨衣', f'yukkuri status {sel("rc_dry")} raw'),
           ('读水池雨衣', f'yukkuri status {sel("rc_pool")} raw'),
           ('读禁配对', f'yukkuri status {sel("rc_mate_a")} raw'),
           ('读对照配对', f'yukkuri status {sel("rc_ctrl_a")} raw'),
           ('读临产母油', f'yukkuri status {sel("rc_mother")} raw')],
    vantage=(0, 8, 180, 20),
    smoke=dict(ticks=2400, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (11, f'yukkuri scenario owner_at {sel("rc_bare")} watch'),
        (12, f'yukkuri scenario owner_at {sel("rc_dry")} watch'),
        # Leave rc_pool and the north mating pairs owned by @s so their at_spawn raincoats/permits stay untouched.
        (16, f'yukkuri scenario owner_at {sel("rc_mother")} watch'),
        (17, f'yukkuri scenario owner_at {sel("rc_father")} watch'),
        (18, f'execute at {sel("rc_mother")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (19, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:raincoat'),
        (20, f'yukkuri scenario exam_counter open {sel("rc_mother")}'),
        (29, f'execute at {sel("rc_dry")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (30, f'item replace entity {OPERATOR} weapon.mainhand with mcyukkuri:raincoat'),
        (31, f'yukkuri scenario exam_counter open {sel("rc_dry")}'),
        (90, f'execute at {sel("rc_mother")} positioned ~ ~ ~-1.8 run yukkuri scenario tool_operator move'),
        (450, f'execute at {sel("rc_dry")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (451, f'yukkuri scenario care_click {sel("rc_dry")} wheel_remove_raincoat'),
        (2300, 'yukkuri scenario tool_operator leave')],
               allow_fate=[dict(kind='drown', who=f'uuid={_rc_hex["rc_pool"]} ',
                                why='alice stands in the water pool wearing a raincoat to show water still wets without stripping the coat')],
               expect=[r'\[interaction\] marisa [^\n]*raincoat on player=\S+ wetness=',
                       r'\[interaction\] marisa [^\n]*raincoat off reason=owner player=\S+',
                       r'\[request\][^\n]*started kind=UNCOAT owner=\S+',
                       r'\[family\][^\n]*courtship contact ended [^\n]*conceived=true',
                       r'\[family\][^\n]*birth raincoat injury mother=\S+ lost='],
               forbid=[r'\[body\][^\n]* invariant\b',
                       r'\[interaction\] alice [^\n]*raincoat off\b'],
               verify=_verify_raincoat))

def lead_walk_check(window):
    """The refused lead is tried once; the owner's pet hops, is alarmed and relieved in order;
    every stray strains in bouts that each end, is spent once, and never strains after that; every stray answered snap-on and release."""
    refusals = re.findall(r'\[interaction\][^\n]*action=leash reason=', window)
    if len(refusals) > 1: return f'the refused lead was tried {len(refusals)} times'
    for beat in ('stranger_leashed', 'stranger_released'):
        found = len(re.findall(rf'\[lead\][^\n]*beat={beat} ', window))
        if found < 3: return f'only {found} of the three strays answered {beat}'
    if not re.search(r'\[lead\][^\n]*beat=stranger_release_look ', window): return 'the frightened stray never looked back'
    pet = _uuid_of(uid('lead_walk', 'lead_pet'))
    seen = sorted((int(t), beat) for t, beat in re.findall(rf'\[lead\][^\n]*uuid={pet} t=(\d+)[^\n]* beat=(lead_hurry|lead_alarm|lead_relief) ', window))
    order = [beat for _, beat in seen]
    for beat in ('lead_hurry', 'lead_alarm', 'lead_relief'):
        if beat not in order: return f"the owner's pet never showed {beat}"
    if any('hop=true' not in line for line in re.findall(rf'\[lead\][^\n]*uuid={pet} [^\n]* beat=lead_hurry [^\n]*', window)):
        return "the owner's pet hurried without hopping"
    # One episode must run hurry, then alarm, then relief in order (a yank may skip the hurry; the catch-up after the lead goes on is an episode of its own).
    rest = iter(order)
    if not all(any(beat == want for beat in rest) for want in ('lead_hurry', 'lead_alarm', 'lead_relief')):
        return f"the owner's pet beats never ran hurry, alarm, relief in order {order}"
    # The faces are not enough: each beat's line must really be spoken (a refused line is only logged as asked).
    for event in ('lead_hurry', 'lead_alarm', 'lead_relief'):
        if not re.search(rf'\[speech\][^\n]*uuid={pet}[^\n]* line event={event} ', window): return f'the owner\'s pet never spoke {event}'
    if not re.search(r'\[speech\][^\n]* line event=lead_stranger_on ', window):
        return 'no stray spoke lead_stranger_on'
    for stray in ('lead_tame', 'lead_bold', 'lead_shy'):
        who = _uuid_of(uid('lead_walk', stray))
        bouts = [int(t) for t in re.findall(rf'\[lead\][^\n]*uuid={who} t=(\d+)[^\n]* beat=lead_struggle ', window)]
        ends = re.findall(rf'\[lead\][^\n]*uuid={who} [^\n]*struggle ended reason=(\w+)[^\n]* pulled=(-?[\d.]+)', window)
        spent = re.search(rf'\[lead\][^\n]*uuid={who} t=(\d+)[^\n]* beat=lead_spent ', window)
        if not bouts: return f'{stray} never strained against the lead'
        if not re.search(rf'\[speech\][^\n]*uuid={who}[^\n]* line event=(?:lead_struggle|lead_struggle_tired) ', window): return f'{stray} never spoke while it strained'
        if not re.search(rf'\[speech\][^\n]*uuid={who}[^\n]* line event=lead_spent ', window): return f'{stray} never spoke its spent line'
        if not re.search(rf'\[speech\][^\n]*uuid={who}[^\n]* line event=lead_stranger_off ', window): return f'{stray} never spoke lead_stranger_off'
        snapped = re.search(rf'\[lead\][^\n]*uuid={who} t=(\d+)[^\n]* beat=stranger_leashed ', window)
        if not snapped or int(snapped[1]) > bouts[0]: return f'{stray} strained before it answered the snap-on'
        if len(ends) != len(bouts): return f'{stray} began {len(bouts)} bouts but {len(ends)} ended'
        if max(float(pulled) for _, pulled in ends) < .3: return f'{stray} never pulled away from the holder (best {max(float(p) for _, p in ends)})'
        if not spent: return f'{stray} was never spent'
        if bouts[-1] > int(spent[1]): return f'{stray} strained after it was spent'
    return lead_struck_check(window)


def lead_struck_check(window):
    """TN-08: the struck brave stray judges its way out from what it perceives, never from knowing it is tied. Its first blow is judged with
    an open way out; a flight that the lead pulls up short is found out (one `flight held back by lead` row) and remembered, and the
    next blows are judged held (a bold body strains and fights, the held stance is not a fresh flight); after the lead comes off the
    blow is judged afresh."""
    bold = _uuid_of(uid('lead_walk', 'lead_brave'))
    rows = [(int(t), rest) for t, rest in re.findall(rf'\[threat\][^\n]*uuid={bold} t=(\d+)[^\n]* (struck stance=\w+[^\n]*)', window)]
    held = [int(t) for t in re.findall(rf'\[threat\][^\n]*uuid={bold} t=(\d+)[^\n]* flight held back by lead ', window)]
    released = re.search(rf'\[lead\][^\n]*uuid={bold} t=(\d+)[^\n]* beat=stranger_released ', window)
    if len(rows) < 4 or not released: return f'the struck brave stray judged only {len(rows)} blows (released={bool(released)})'
    on_lead = [(t, rest) for t, rest in rows if t < int(released[1])]
    if not on_lead or 'blocked=lead_held_it' in on_lead[0][1]:
        return 'the first blow was judged as held by a lead the body had not found out yet'
    if not held: return 'the leashed brave stray never ran into the lead (no flight held back)'
    later = [rest for t, rest in on_lead if t > held[0]]
    if not later or not all('blocked=lead_held_it' in rest for rest in later):
        return 'the blows after the lead held the flight were not judged held'
    if any('stance=FLEE' in rest for rest in later): return 'the held body ran the same flight again'
    if not any('stance=PUFF_FIGHT' in rest and 'held=true' in rest for rest in later): return 'the held brave stray never strained against the lead'
    after = [rest for t, rest in rows if t > int(released[1])]
    if not after: return 'the released stray was not judged again'
    if any('blocked=lead_held_it' in rest for rest in after): return 'the lead came off but its memory still blocked the way out'
    return None


def _by_lead(tick, name, dx, act='leash'):
    """The player steps up beside the body and right-clicks it with the lead in hand."""
    return [(tick, f'execute at {sel(name)} positioned ~{dx} ~ ~ run yukkuri scenario tool_operator move'),
            (tick + 1, f'execute as @a[name=MuseumOperator,distance=..64] run yukkuri scenario {act} {sel(name)}')]


add('lead_walk', 'town', '拴绳：自家的宠物与无主的个体', '拴绳：自家的宠物与无主的个体',
    '拿着拴绳右键它们。自家的灵梦落后了会蹦着追，绳子绷紧时发慌，追上后松口气。无主的流浪油不停往外挣，越挣越没力气，最后只能被拖着走；松开后有的跑开，有的哼一声走开，有的留在原地。'
    '挨打的那只先想逃，被绳子拽住才知道跑不掉，转身鼓脸对抗。院主的宠物拴不上。', '随意', [
        yk('reimu', -3, 0, 'lead_pet', uuid=uid('lead_walk', 'lead_pet'), lead=True, nutrition=90, energy=100, hygiene=100, label='自家的灵梦'), *own('lead_pet'),
        yk('marisa', 0, 2, 'lead_tame', uuid=uid('lead_walk', 'lead_tame'), identity='STRAY', label='温顺的流浪魔理沙',
           friendliness=90, boldness=60, nutrition=80, energy=38),
        yk('reimu', 3, 2, 'lead_bold', uuid=uid('lead_walk', 'lead_bold'), identity='STRAY', label='胆大的流浪灵梦',
           friendliness=40, boldness=85, nutrition=80, energy=38),
        yk('alice', 6, 2, 'lead_shy', uuid=uid('lead_walk', 'lead_shy'), identity='STRAY', label='胆小的流浪爱丽丝',
           friendliness=90, boldness=10, nutrition=80, energy=38),
        yk('reimu', 3, 5, 'lead_brave', uuid=uid('lead_walk', 'lead_brave'), identity='STRAY', label='胆大又不稳重的流浪灵梦（挨打用）',
           friendliness=40, boldness=85, self_control=30, nutrition=80, energy=38),
        human('caretaker_sister', -3, 7, 'lead_keeper', 0, yaw=0, label='院主'),
        yk('chen', -3, 4, 'lead_other', uuid=uid('lead_walk', 'lead_other'), label='院主的宠物', nutrition=80),
        f'data modify entity {sel("lead_other")} {OWNED} set value {{Use:"companion",OwnerKind:"npc"}}',
        f'data modify entity {sel("lead_other")} {OWNED}.Owner set from entity {sel("lead_keeper")} UUID',
    # The strays are worn (two or three pulls and they are spent), yet not so tired that they go off to sleep on a bench before their turn.
    ], late=[Retry(f'execute unless data entity {sel(name)} leash run {set_status(name, "needs.energy", 38)}', sel(name), tries=1, first=tick)
             for tick in range(300, 3600, 320) for name in ('lead_tame', 'lead_bold', 'lead_shy', 'lead_brave')],
    env=DAY,
    give=['minecraft:lead 6', 'minecraft:apple 6'],
    reads=[('读胆大的流浪油', f'yukkuri status {sel("lead_bold")} raw')], vantage=(0, 8),
    smoke=dict(ticks=1860, verify=lead_walk_check, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (11, f'execute as @a[name=MuseumOperator,distance=..32] run data modify entity {sel("lead_pet")} {OWNED} set value {{Use:"companion",OwnerKind:"player"}}'),
        (12, f'execute as @a[name=MuseumOperator,distance=..32] run data modify entity {sel("lead_pet")} {OWNED}.Owner set from entity @s UUID'),
        # The three strays first, while they still stand together: the player steps up to each, waits two blocks north of the middle one while
        # they strain until spent, and steps up to each again (spent ones sit at the taut end of the lead, out of reach) to let it go.
        # (A bare @a[name=...] never matches the museum's fake operator, which the level holds but the server player list does not: keep the
        # distance cap.)
        *(command for i, name in enumerate(('lead_tame', 'lead_bold', 'lead_shy')) for command in _by_lead(20 + 10 * i, name, 1)),
        (50, f'execute at {sel("lead_bold")} positioned ~ ~ ~-2 run yukkuri scenario tool_operator move'),
        *(command for i, name in enumerate(('lead_tame', 'lead_bold', 'lead_shy')) for command in _by_lead(560 + 10 * i, name, 1, 'unleash')),
        # Then the owner's pet: the player snaps the lead on beside it, walks a dozen blocks east along the open row at a quick pace (a step
        # each 5 ticks, a moment's halt after the fifth), stops until it has caught up, and lets it go.
        *_by_lead(595, 'lead_pet', -1),
        *((675 + 5 * step + (10 if step > 4 else 0), 'execute at @a[name=MuseumOperator,distance=..64] positioned ~1 ~ ~ run yukkuri scenario tool_operator move') for step in range(12)),
        *_by_lead(845, 'lead_pet', -1, 'unleash'),
        # TN-08: the brave stray is struck five times while it is on the lead (it does not know it is tied until a flight pulls it up short,
        # some 100 ticks in: the fifth blow comes after that), then once more after it is let go (a fresh judgement).
        *_by_lead(860, 'lead_brave', 1),
        *((tick, f'damage {sel("lead_brave")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]')
          for tick in (1235, 1260, 1285, 1310, 1350)),
        *_by_lead(1420, 'lead_brave', 1, 'unleash'),
        (1444, f'damage {sel("lead_brave")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
        # The keeper's pet refuses the lead.
        *_by_lead(1470, 'lead_other', 1),
        # TN-48: the owner strikes its pet twice (fear grows), then scolds it once the stance has settled: a pet that dreads its owner shrinks
        # in place (`scold cower`), never walks up to the owner's face, and the blows never make the owner a territorial intruder.
        *(command for i in range(2) for command in (  # the hand needs 50 ticks between two
            (1489 + 60 * i, f'execute at {sel("lead_pet")} positioned ~-1 ~ ~ run yukkuri scenario tool_operator move'),
            (1490 + 60 * i, f'yukkuri scenario care_click {sel("lead_pet")} flick'))),
        (1659, f'execute at {sel("lead_pet")} positioned ~-1 ~ ~ run yukkuri scenario tool_operator move'),
        (1660, f'yukkuri scenario care_click {sel("lead_pet")} cold'),
        (1760, 'yukkuri scenario tool_operator leave'),
    ], forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* in wall', r'\[body\][^\n]* death settled', r'\[lead\][^\n]*hop ended reason=stuck',
               r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87',
               r'\[social\][^\n]*human retreat identity=pet [^\n]*player=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
        expect=[r'\[interaction\][^\n]*action=leash reason=owner',
                r'\[scenario\][^\n]*action=leash player=[^\n]* identity=PET\b',
                r'\[scenario\][^\n]*action=unleash player=',
                r'\[lead\][^\n]*beat=lead_hurry face=(?:surprise|afraid|teary_pant|winded_\w+) line=lead_hurry',
                r'\[lead\][^\n]*beat=lead_alarm face=(?:horrified|afraid|teary_pant|winded_\w+) line=lead_alarm',
                r'\[lead\][^\n]*beat=lead_relief face=(?:teary_smile|happy) line=lead_relief',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:teary|teary_pant|winded_\w+) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:angry_stare|angry) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:horrified|teary_pant|winded_\w+) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_spent face=(?:teary_pant|winded_\w+) line=lead_spent',
                r'\[lead\][^\n]*beat=stranger_leashed face=surprise line=lead_stranger_on',
                r'\[lead\][^\n]*beat=stranger_leashed face=(?:puff_open|angry_stare) line=lead_stranger_on',
                r'\[lead\][^\n]*beat=stranger_leashed face=horrified line=lead_stranger_on',
                r'\[lead\][^\n]*beat=stranger_released face=teary_smile line=lead_stranger_off',
                r'\[lead\][^\n]*beat=stranger_released face=hmph line=lead_stranger_off',
                r'\[lead\][^\n]*beat=stranger_released face=horrified line=lead_stranger_off',
                # sad.stranger_look is cause danger / tag pleading: its teary opening face is capped to the pleading blank_frown.
                r'\[lead\][^\n]*beat=stranger_release_look face=blank_frown line=lead_stranger_look',
                # TN-08: the struck brave stray tries to run, is pulled up short, remembers it, then strains instead of running again.
                r'\[threat\][^\n]*struck stance=FLEE [^\n]*exit=true blocked=null held=false',
                r'\[threat\][^\n]*flight held back by lead ',
                r'\[threat\][^\n]*struck stance=PUFF_FIGHT [^\n]*exit=false blocked=lead_held_it held=true',
                # TN-48: a scolded pet that dreads its owner shrinks in place.
                r'\[social\][^\n]*scold cower owner=2d4c7192-2a6d-4da4-9f94-c82721b9de87 dread=[^\n]* response=(?:tremble|plead)']))

add('training_walk', 'town', '牵引转弯：停等或走偏', '牵引转弯：停等或走偏',
    '两位居民分别带自制力高的灵梦和自制力低的魔理沙散步。观察转弯时宠物会停下来等主人，还是沿旧方向多走几步再跟上。', '约 1–2 分钟', [
        'yukkuri human walker ~-10 ~ ~-14 brother reimu',
        'tag @e[type=mcyukkuri:reimu,distance=..30,sort=nearest,limit=1] add scn_walk_practised',
        f'tag {sel("walk_practised")} add scn',
        f'tag {sel("walk_practised")} add scn_lead',
        f'yukkuri status set {sel("walk_practised")} personality.self_control 95',
        'yukkuri human walker ~10 ~ ~-14 sister marisa',
        'tag @e[type=mcyukkuri:marisa,distance=..30,sort=nearest,limit=1] add scn_walk_novice',
        f'tag {sel("walk_novice")} add scn',
        f'yukkuri status set {sel("walk_novice")} personality.self_control 24',
    ], env=DAY, vantage=(0, 8),
    reads=[(label, f'yukkuri status {sel(name)} raw')
           for label, name in (('读高自制力灵梦', 'walk_practised'), ('读低自制力魔理沙', 'walk_novice'))])

def street_trial(scene, kind, x, z, name, *, extra='', boldness=90, **kwargs):
    return yk(kind, x, z, name, uuid=uid(scene, name), boldness=boldness,
              extra='YukkuriPet:{TownRoots:1b}' + (',' + extra if extra else ''), **kwargs)


def street_abuser(x, z, name, **kwargs):
    return human('oniisan', x, z, name, 0, attitude=0, yaw=-90, **kwargs)


add('feed_wild', 'town', '爱派居民：一份粮与空手摸头', '爱派居民：一份粮与空手摸头',
    '左边的爱派有一份粮，右边的爱派空着手，两人跟前各有一只饿肚子的流浪油。有粮的把粮喂到它嘴里，空手的只能摸摸它的头；你可以送他油粮。',
    '开场几秒内', [
        human('caretaker_sister', 5, 0, 'street_lover', 0, grain=1, yaw=-90, label='有一份粮的爱派'),
        human('caretaker_brother', -6, 0, 'street_empty', 0, yaw=-90, label='空手的爱派'),
        street_trial('feed_wild', 'marisa', 6, 0, 'street_hungry', nutrition=34, yaw=90, lead=True),
        street_trial('feed_wild', 'reimu', -5, 0, 'street_nofood', nutrition=34, yaw=90),
        'yukkuri human walker ~ ~ ~-10 brother',
    ], env=DAY, vantage=(0, 11), give=['mcyukkuri:oil_grain_regular 8'],
    reads=[('读递粮者存量', f'data get entity {sel("street_lover")} CareFood'),
           ('读流浪油进食', f'yukkuri status {sel("street_hungry")} raw')])

add('oniisan_prey', 'town', '虐派居民喝斥挡路的爱丽丝', '虐派居民喝斥挡路的爱丽丝',
    '看眼前的居民挥手喝斥「离远一点」，胆小的流浪爱丽丝抬头露出泪眼。',
    '开场几秒内', [
        street_abuser(-1, 0, 'street_warning_npc', label='虐派居民'),
        street_trial('oniisan_prey', 'alice', 0, 0, 'street_free', yaw=90, boldness=15, lead=True),
    ], env=DAY, vantage=(-2, -4, -22, 16),
    reads=[('读爱丽丝血量', f'data get entity {sel("street_free")} Health')])

add('street_stop', 'town', '爱派居民喝止虐派', '爱派居民喝止虐派',
    '虐派居民面前是挡路的流浪灵梦，三格外站着看得见他们的爱派居民。看爱派皱眉喝止，虐派停手，这一天不再找灵梦的麻烦。',
    '开场几秒内', [
        street_abuser(-1, 0, 'street_stopped', label='虐派居民'),
        human('caretaker_sister', 0, 3, 'street_helper', 0, label='目击的爱派'),
        street_trial('street_stop', 'reimu', 0, 0, 'street_intervened', yaw=90, lead=True),
    ], env=DAY, vantage=(-2, -4, -22, 16),
    reads=[('读灵梦血量', f'data get entity {sel("street_intervened")} Health')])

_shelter_template = 'place template mcyukkuri:village/plains/shelter ~-14 ~-1 ~-12'
_shelter_crate = '~1 ~1 ~-2'
_shelter_bay = '~ ~ ~'
_shelter_volunteer = '@e[tag=mcy_shelter_volunteer,distance=..24]'
_shelter_holder = _shelter_volunteer[:-1] + ',nbt={HandItems:[{id:"mcyukkuri:cardboard_shelter",count:1}]}]'
_shelter_pickup = r'\[shelter\][^\n]* uuid=(?P<volunteer>[0-9a-f-]+) [^\n]* carton picked up [^\n]* stock=1->0 hand=1'
_shelter_reads = [
    ('读捐赠箱库存', f'data get block {_shelter_crate} Items'),
    ('读志愿者手持物', f'execute as {_shelter_volunteer} run data get entity @s HandItems'),
    ('读箱位住客', f'data get block {_shelter_bay}'),
]


def _one_shelter_pickup(log):
    if len(re.findall(_shelter_pickup, log)) != 1:
        return 'Exactly one volunteer must take the single carton'


_shelter_stray = _uuid_text('shelter_cartons', 'shelter_stray')
_shelter_x, _shelter_z = BY_ID['town'].anchor
_shelter_cell = re.escape(f'BlockPos{{x={_shelter_x}, y={FEET}, z={_shelter_z}}}')
_shelter_parts = [(f'~ ~{dy} ~{dz}', 12 + 25 * dy + 5 * dz) for dy in range(2) for dz in (-1, 0, 1)]
_shelter_shell = ' '.join(f'if block {pos} mcyukkuri:cardboard_shelter[facing=west,part={part}]'
                          for pos, part in _shelter_parts)
_shelter_placed = (r'\[shelter\][^\n]* uuid=(?P=volunteer) [^\n]* '
                   rf'carton placed bay={_shelter_x}, {FEET}, {_shelter_z} facing=west hand=0')

add('shelter_cartons', 'town', '志愿者从货箱取出纸箱，放到棚下', '志愿者从货箱取出纸箱，放到棚下',
    '看志愿者出门去捐赠箱取出最后一个纸箱，拿到棚下朝着小路放好。再看困倦的灵梦自己走进这个箱子。',
    '约半分钟', [
        _shelter_template,
        street_stray('shelter_cartons', 'reimu', -8, -2, 'shelter_rest_north', energy=25, rest_wait=0, adult_scale=.78),
        street_stray('shelter_cartons', 'reimu', -8, 1, 'shelter_rest_south', energy=25, rest_wait=0, adult_scale=.78),
        # Awake and drowsy on the north side, looking across the open bay away from the low overhang.
        street_stray('shelter_cartons', 'reimu', -.8, -1.4, 'shelter_stray', stage='baby', energy=48, rest_wait=520, yaw=-45,
                     boldness=70, childhood=CHILDHOOD_HOPPING, lead=True),
    ], env=DAY, vantage=(-4, -3, -53, 8), reads=_shelter_reads,
    smoke=dict(ticks=650, verify=_one_shelter_pickup,
               expect=[_shelter_pickup + r'[\s\S]*?' + _shelter_placed + r'[\s\S]*?'
                       + rf'\[habitat\][^\n]* uuid={_shelter_stray} [^\n]* found settled shelter={_shelter_cell} kind=CARDBOARD',
                       r'MCYSHELTER_PLACED'],
               forbid=[r'\[shelter\][^\n]* carton (?:returned|dropped)\b'],
               readout=[f'execute {_shelter_shell} '
                        f'unless data block {_shelter_crate} Items[0] unless entity {_shelter_holder} run say MCYSHELTER_PLACED']))

_shelter_blocker = 'minecraft:oak_planks'
_shelter_obstructed, _ = _shelter_parts[-1]
_shelter_empty_parts = ' '.join(f'if block {pos} minecraft:air' for pos, _ in _shelter_parts[:-1])
add('shelter_cartons_blocked', 'town', '箱位被占，志愿者把纸箱送回', '箱位被占，志愿者把纸箱送回',
    '等志愿者从捐赠箱拿起纸箱，把给你的木板放到空箱位中央，让出小路。看志愿者带着同一个纸箱走回捐赠箱。拆掉木板可再观察一次。',
    '取箱后放下木板', [_shelter_template], give=[_shelter_blocker], env=DAY,
    vantage=(-3, -2, -56, 8), reads=_shelter_reads,
    smoke=dict(ticks=560, verify=_one_shelter_pickup,
               commands=[(t, f'execute if entity {_shelter_holder} if block {_shelter_obstructed} minecraft:air '
                             f'run setblock {_shelter_obstructed} {_shelter_blocker}') for t in range(40, 400, 5)],
               expect=[_shelter_pickup + r'[\s\S]*?\[shelter\][^\n]* uuid=(?P=volunteer) [^\n]* '
                       r'carton delivery interrupted [^\n]* reason=(?:bay_unavailable|route_ended) hand=1[\s\S]*?'
                       r'\[shelter\][^\n]* uuid=(?P=volunteer) [^\n]* carton returned [^\n]* hand=0',
                       r'MCYSHELTER_RETURNED'],
               forbid=[r'\[shelter\][^\n]* carton (?:placed|dropped)\b'],
               readout=[f'execute if block {_shelter_obstructed} {_shelter_blocker} {_shelter_empty_parts} '
                        f'if data block {_shelter_crate} Items[{{id:"mcyukkuri:cardboard_shelter",count:1}}] '
                        f'unless entity {_shelter_holder} run say MCYSHELTER_RETURNED']))

add('attack_witness', 'town', '你打灵梦：看见的吓住，墙后的不知', '你打灵梦：看见的吓住，墙后的不知',
    '打一下中间的灵梦，它会逃跑。左边的魔理沙看得见，当场吓得僵住；右边的橙在石墙后面，没看见。', '打了马上看', [
        yk('reimu', 0, 0, 'attack_victim', label='被攻击者', lead=True, **pair_ready()),
        yk('marisa', 4, 0, 'attack_witness', label='看得见的旁观者', **pair_ready()),
        yk('chen', -4, 0, 'attack_hidden', label='墙后的旁观者', **pair_ready()),
        box(-2, 0, -3, -2, 2, 3, 'minecraft:stone')], env=DAY, vantage=(0, 8),
    smoke=dict(ticks=260, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (59, f'execute at {sel("attack_victim")} positioned ~ ~ ~-1.5 run yukkuri scenario tool_operator move'),
        (60, f'damage {sel("attack_victim")} 1 minecraft:player_attack by {OPERATOR}'),
        (240, 'yukkuri scenario tool_operator leave')],
               expect=[r'\[punishment\] marisa [^\n]*witness victim=\S+ actor=\S+ incident=hurt response=FREEZE\b'],
               forbid=[r'\[punishment\] chen [^\n]*witness victim=']),
    reads=[('读可见旁观者', f'yukkuri status {sel("attack_witness")} raw'), ('读墙后旁观者', f'yukkuri status {sel("attack_hidden")} raw')])

_pass_x, _pass_z = BY_ID['town'].anchor
_pass_home = (((_pass_x + 4) & 0x3ffffff) << 38) | ((_pass_z & 0x3ffffff) << 12) | FEET
_pass_home_south = (((_pass_x + 4) & 0x3ffffff) << 38) | (((_pass_z + 4) & 0x3ffffff) << 12) | FEET
if _pass_home >= 1 << 63:
    _pass_home -= 1 << 64
if _pass_home_south >= 1 << 63:
    _pass_home_south -= 1 << 64
add('street_give_way', 'town', '街上挡路：敬畏的人才让路', '街上挡路：敬畏的人才让路',
    '两只受了伤、在路边歇着的油库里，两个居民从西边十来格处沿两条砖路走来：北边胆小的灵梦先转身，再朝路边挪开一步；南边好强的魔理沙不把居民放在眼里，站在原地一动不动，居民从她身边擦过。',
    '居民几秒内走过，可重开对比', [
        box(-11, -1, -2, 6, -1, 6, 'minecraft:stone_bricks'),
        box(-11, -1, 0, 6, -1, 0, 'minecraft:polished_andesite'),
        box(-11, -1, 4, 6, -1, 4, 'minecraft:polished_andesite'),
        human('caretaker_brother', -9, 0, 'pass_resident', 0, attitude=2, yaw=-90, label='北边回家的居民'),
        f'data merge entity {sel("pass_resident")} {{HumanHome:{_pass_home}L,StreetHomePause:-600}}',
        human('caretaker_brother', -9, 4, 'pass_resident_south', 0, attitude=2, yaw=-90, label='南边回家的居民'),
        f'data merge entity {sel("pass_resident_south")} {{HumanHome:{_pass_home_south}L,StreetHomePause:-600}}',
        # Both rest at the road's edge: in the residents' notice corridor yet clear of the cells they walk through,
        # so the awed body's short step finishes at a hurt body's own shuffle before the resident reaches it.
        yk('reimu', 0, .55, 'pass_reimu', uuid=uid('street_give_way', 'reimu'), boldness=12,
           extra='Health:2.8f', **pair_ready()),
        yk('marisa', 0, 4.5, 'pass_marisa', uuid=uid('street_give_way', 'marisa'), label='站着不动的大胆魔理沙',
           boldness=90, friendliness=20, extra='Health:2.8f', **pair_ready()),
    ], env=DAY, vantage=(-5, 3, -90, 10))

# A one-cell lane (z -5..5) between a stone wall (west) and a glass shop front (east, the observer's side): each tired adult starts
# at one end of the lane, its own nest in the roofed end room beyond the other, and walks the lane alone (nutrition 45: neither is
# fed enough to go and keep the other company, which would end in contact instead of a meeting). The glass pocket in the south half
# is exactly one cell (one adult body plus margin) deep, so the yielder on that side turns round and walks into it; the other
# side has only its end room. The end rooms are three cells wide because a Reimu's ribbon needs side room to lie in a nest; the
# roof covers nest and doorway (a home must be covered).
_corridor = 'street_corridor'
_corridor_set = [box(-3, -1, -11, 3, -1, 11, 'minecraft:stone_bricks'),
                 box(-1, 0, -5, -1, 1, 5, 'minecraft:stone_bricks'),
                 box(1, 0, -5, 1, 1, 1, 'minecraft:glass'), box(1, 0, 5, 1, 1, 5, 'minecraft:glass'),
                 box(2, 0, 2, 2, 1, 4, 'minecraft:glass')]
for _s in (-1, 1):
    _corridor_set += [box(-2, 0, 6 * _s, -2, 1, 9 * _s, 'minecraft:stone_bricks'),
                      box(2, 0, 6 * _s, 2, 1, 9 * _s, 'minecraft:glass'),
                      box(-2, 0, 10 * _s, 2, 1, 10 * _s, 'minecraft:stone_bricks'),
                      box(-2, 2, 6 * _s, 2, 2, 10 * _s, 'minecraft:oak_planks'),
                      block(0, 0, 8 * _s, f'mcyukkuri:yukkuri_nest[facing={"south" if _s < 0 else "north"}]')]
add(_corridor, 'town', '窄巷迎面相遇：让路者转身走到会车处', '窄巷迎面相遇：让路者转身走到会车处',
    '镜头朝西：石墙与玻璃橱窗夹出一格宽的窄巷，南半段东侧有一个浅侧袋。两只疲倦、互不相识的成体分别从巷子的北端和南端出发，各自的窝在对面巷底的小屋里，走到巷中迎面相遇：看谁让路——让路者先转身，再走进较近的侧袋（或巷底小屋），另一只走过，然后各自回窝；全程不倒退、不呆站，相遇时动作与头顶符号应保持连续。谁让路随体型与胆量变化，可重开对比。',
    '约 40 秒', [
        *_corridor_set,
        yk(('reimu', 'marisa'), 0, -5, 'corridor_north', uuid=uid(_corridor, 'corridor_north'), label='北端回窝的成体',
           lead=True, yaw=0, energy=30, rest_wait=60, boldness=(20, 90), nutrition=45),
        yk(('reimu', 'marisa'), 0, 5, 'corridor_south', uuid=uid(_corridor, 'corridor_south'), label='南端回窝的成体',
           yaw=180, energy=30, rest_wait=60, boldness=(20, 90), nutrition=45),
    ], at_spawn=[home('corridor_north', 0, 8), home('corridor_south', 0, -8)], env=DAY,
    vantage=(10, 0, 90, 8),
    reads=[('读北侧成体', f'yukkuri status {sel("corridor_north")} raw'),
           ('读南侧成体', f'yukkuri status {sel("corridor_south")} raw')])

# A one-cell lane with no pocket: its south end is a closed stub holding the bold marisa's nest (z 7), its north end opens into the
# timid marisa's roofed room 8 blocks up (z -8..-11). The two start 8 apart and meet near the middle. The timid one (in the stub) has a
# wall behind it, a known dead end, so it is not sent into it: the bold one, whose way back is open, turns round, walks out to the room
# and lets it by, then walks back to its own nest. (A hand-over for a dead end beyond the 12-block search reach exists but no scene
# reaches it.) Neither is fed enough (nutrition 45) to go and keep the other company.
_dead_end = 'street_dead_end'
_dead_end_set = [box(-3, -1, -13, 3, -1, 10, 'minecraft:stone_bricks'),
                 box(-1, 0, -7, -1, 1, 7, 'minecraft:stone_bricks'), box(1, 0, -7, 1, 1, 7, 'minecraft:glass'),
                 box(-1, 0, 8, 1, 1, 8, 'minecraft:stone_bricks'), box(-1, 2, 4, 1, 2, 8, 'minecraft:oak_planks'),
                 block(0, 0, 7, 'mcyukkuri:yukkuri_nest[facing=north]'),
                 box(-2, 0, -11, -2, 1, -8, 'minecraft:stone_bricks'), box(2, 0, -11, 2, 1, -8, 'minecraft:glass'),
                 box(-2, 0, -12, 2, 1, -12, 'minecraft:stone_bricks'), box(-2, 2, -12, 2, 2, -8, 'minecraft:oak_planks'),
                 block(0, 0, -10, 'mcyukkuri:yukkuri_nest[facing=south]')]
add(_dead_end, 'town', '死胡同里迎面相遇：身后有路的一只转身让开', '死胡同里迎面相遇：身后有路的一只转身让开',
    '镜头朝西：一格宽的窄巷，南端是封死的短巷（里面有大胆的魔理沙的窝），北端 8 格外是胆小的魔理沙的小屋，巷中没有侧袋。两只疲倦的成体从巷子两头出发，在巷中迎面相遇：胆小的一只身后是死胡同，没有地方可让；大胆的一只虽然更强，身后却有路，于是它转身沿巷走回北边小屋口让开，胆小的一只走过去回窝，大胆的一只再走回自己的窝。大胆的一只性子急（自制力低）：站在北边小屋口等胆小的一只走过的那几秒里，会露出一次不耐烦的表情、动作并抱怨一句。全程不倒退，也不会把谁送进死胡同又退出来。',
    '约 60 秒', [
        *_dead_end_set,
        yk('marisa', 0, -3, 'dead_north', uuid=uid(_dead_end, 'dead_north'), label='北端回窝的大胆成体',
           lead=True, yaw=0, energy=30, rest_wait=60, boldness=90, self_control=10, nutrition=45),
        yk('marisa', 0, 5, 'dead_south', uuid=uid(_dead_end, 'dead_south'), label='死胡同里回窝的胆小成体',
           yaw=180, energy=30, rest_wait=60, boldness=15, nutrition=45),
    ], at_spawn=[home('dead_north', 0, 7), home('dead_south', 0, -10)], env=DAY,
    vantage=(10, -2, 90, 8),
    reads=[('读北侧成体', f'yukkuri status {sel("dead_north")} raw'),
           ('读南侧成体', f'yukkuri status {sel("dead_south")} raw')])

# A one-cell lane (x 0, z -5..9) between a stone wall (west) and a glass front (east, the observer's side), closed at the south end; its
# north end opens into a roofed three-cell room with a nest (z -8), as in street_corridor. One two-by-two side pocket (x 1..2, z 2..3) lies
# in the lane's south half (two cells deep: a body that sleeps off the lane's centre moves the stand with it). A tired adult starts at the south end and walks home; two seconds later a pet that has dropped from
# exhaustion sleeps in the middle of the lane (a fatigue sleep at energy 0: 28 s for a bold one, summoned late so the walk was planned over
# a free lane, as a body that falls asleep in a lane mid-walk would be). The sleeper cannot be asked to move and there is no way round. The
# window runs past the old 1200-tick refusal (and past the sleeper's wake): the walker must not be sent at it again until it really moves.
# The walker is steady and careful (boldness 55, self-control 95): not pushy enough to wake the sleeper (WakeMath drive 0.27 against 0.38; a timid
# walker's is 0.11), so it turns back as it always did; the bolder walkers that wake the sleeper are yield_wake_gentle and yield_wake_rough, on the
# same lane. (A boldness-15 walker also turns back but its give-up sulk then meets a 5-tick landing face held by the T3 minimum at the tick.)
_lock_lane = 'yield_lock_lane'
_lock_set = [box(-3, -1, -11, 3, -1, 11, 'minecraft:stone_bricks'),
             box(-1, 0, -5, -1, 1, 9, 'minecraft:stone_bricks'),
             box(1, 0, -5, 1, 1, 1, 'minecraft:glass'), box(1, 0, 4, 1, 1, 9, 'minecraft:glass'),
             box(2, 0, 1, 2, 1, 1, 'minecraft:glass'), box(2, 0, 4, 2, 1, 4, 'minecraft:glass'), box(3, 0, 2, 3, 1, 3, 'minecraft:glass'),
             box(-1, 0, 10, 1, 1, 10, 'minecraft:stone_bricks'),
             box(-2, 0, -9, -2, 1, -6, 'minecraft:stone_bricks'), box(2, 0, -9, 2, 1, -6, 'minecraft:glass'),
             box(-2, 0, -10, 2, 1, -10, 'minecraft:stone_bricks'), box(-2, 2, -10, 2, 2, -6, 'minecraft:oak_planks'),
             block(0, 0, -8, 'mcyukkuri:yukkuri_nest[facing=south]')]
add(_lock_lane, 'town', '窄巷里睡着一只：走不过去的退到侧袋，这一趟先放弃', '窄巷里睡着一只：走不过去的退到侧袋，这一趟先放弃',
    '镜头朝西：一格宽的窄巷，北端小屋里有疲倦成体的窝，南半段东侧有一个浅侧袋。稳重谨慎的成体从南端往窝走，两秒后一只困极的宠物倒在巷子中间睡着（约 28 秒），巷里没有别的路。'
    '看走来的成体：被睡着的挡住后几秒内转过身、走进身后的侧袋，放弃这一趟回窝（头顶符号与台词），不去吵醒它，不顶着睡着的抖、不倒退；之后在侧袋里待着，睡着的只是醒来、人还挡在原处也不往里挤，直到它真的挪开（超过约 1.5 格）才再往窝走。',
    '约 65 秒', [
        *_lock_set,
        yk('marisa', 0, 8, 'lane_walker', uuid=uid(_lock_lane, 'lane_walker'), label='往窝走的稳重成体', lead=True, yaw=180,
           energy=30, rest_wait=60, nutrition=45, boldness=55, self_control=95),
    ], at_spawn=[home('lane_walker', 0, -8)],
    # Sleeper nutrition 48 (< 50): not fed enough to start Kindness(COMPANY) on the tired walker once it wakes (same rule as street_corridor/street_dead_end), while staying >= 30 across the 2500-tick window.
    late=[Retry(yk('reimu', 0, -1, 'lane_sleeper', uuid=uid(_lock_lane, 'lane_sleeper'), label='睡在巷中的宠物', yaw=180,
                   energy=0, nutrition=48, boldness=90), sel('lane_walker'), tries=1, first=40)],
    env=DAY, vantage=(10, 0, 90, 8),
    reads=[('读往窝走的成体', f'yukkuri status {sel("lane_walker")} raw'),
           ('读睡着的宠物', f'yukkuri status {sel("lane_sleeper")} raw')])

# The same lane for the two wake scenes, with the side pocket (x 1..2, z -2..-1) beside the sleeper's own place instead of south of the walker,
# so a woken sleeper has room to step into it (a one-cell lane has none, and then the lock goes on as in yield_lock_lane). A tired adult walks
# home from the south end; two seconds later a body that has dropped from exhaustion (energy 0) sleeps in the middle of the lane.
_wake_set = [box(-3, -1, -11, 3, -1, 11, 'minecraft:stone_bricks'),
             box(-1, 0, -5, -1, 1, 9, 'minecraft:glass'),
             box(1, 0, -5, 1, 1, -3, 'minecraft:glass'), box(1, 0, 0, 1, 1, 9, 'minecraft:glass'),
             box(2, 0, -3, 2, 1, -3, 'minecraft:glass'), box(2, 0, 0, 2, 1, 0, 'minecraft:glass'), box(3, 0, -2, 3, 1, -1, 'minecraft:glass'),
             box(-1, 0, 10, 1, 1, 10, 'minecraft:glass'),
             box(-2, 0, -9, -2, 2, -6, 'minecraft:glass'), box(2, 0, -9, 2, 2, -6, 'minecraft:glass'),
             box(-2, 0, -10, 2, 2, -10, 'minecraft:glass'), box(-2, 3, -10, 2, 3, -6, 'minecraft:glass'),
             block(0, 0, -8, 'mcyukkuri:yukkuri_nest[facing=south]')]


def _wake_lane(sid, title, watch, walker, sleeper):
    add(sid, 'meadow', title, title, watch, '约 40 秒', [
        *_wake_set,
        yk('marisa', 0, 8, 'lane_walker', uuid=uid(sid, 'lane_walker'), label=walker['label'], lead=True, yaw=180,
           energy=30, rest_wait=60, nutrition=45, boldness=walker['boldness'], friendliness=walker['friendliness'], self_control=walker['self_control']),
    ], at_spawn=[home('lane_walker', 0, -8)],
        late=[Retry(yk('reimu', 0, -1, 'lane_sleeper', uuid=uid(sid, 'lane_sleeper'), label=sleeper['label'], yaw=-45,
                       energy=0, nutrition=60, boldness=sleeper['boldness'], friendliness=sleeper['friendliness'], self_control=70),
                    sel('lane_walker'), tries=1, first=40)],
        env=DAY, vantage=(10, 0, 90, 8),
        # The demo films the waker and the woken side by side: one camera behind the pair put the sleeper's hair across the lens at the wake.
        protagonists=['lane_walker', 'lane_sleeper'],
        reads=[('读往窝走的成体', f'yukkuri status {sel("lane_walker")} raw'),
               ('读睡着的成体', f'yukkuri status {sel("lane_sleeper")} raw')])


_wake_lane('yield_wake_gentle', '窄巷里睡着一只：温柔叫醒它，它迷糊着让开',
           '一格宽的窄巷里睡着一只累坏的灵梦，它东侧有个侧袋。友善、胆子不小的成体从南端往窝走，被它挡住：先停一拍看清它睡着，含笑鞠躬轻声唤它，再凑上去轻轻蹭一下。'
    '灵梦迷迷糊糊睁眼、一脸抱歉，走进侧袋让开，成体走过去回窝。',
           dict(label='往窝走的友善成体', boldness=70, friendliness=85, self_control=40),
           dict(label='睡在巷中的温顺灵梦', boldness=20, friendliness=85))
_wake_lane('yield_wake_rough', '窄巷里睡着一只：粗暴地喊醒它，它吓醒了让开',
           '一格宽的窄巷里睡着一只累坏的胆小灵梦，它东侧有个侧袋。自私急躁的大胆成体从南端往窝走，被它挡住：停一拍看清它睡着，大声喊叫并撞它一下（不推走、不受伤）。'
    '灵梦被吓得睁眼惊跳，走进侧袋让开，成体走过去回窝，灵梦从此不太喜欢它。',
           dict(label='往窝走的暴躁成体', boldness=85, friendliness=10, self_control=15),
           dict(label='睡在巷中的胆小灵梦', boldness=10, friendliness=85))

_yard_x, _yard_z = BY_ID['town'].anchor


def _yard_pos(dx, dz):
    return ((((_yard_x + dx) & 0x3ffffff) << 38 | ((_yard_z + dz) & 0x3ffffff) << 12 | FEET)
            - (1 << 64))


def _yard_ground(open_gate):
    return [
        box(-19, -1, -3, 9, -1, 4, 'minecraft:stone_bricks'),
        box(-19, 0, -3, 9, 2, 4, 'minecraft:air'),
        box(0, 0, -3, 8, 0, -3, 'minecraft:oak_fence[east=true,west=true]'),
        box(0, 0, 3, 8, 0, 3, 'minecraft:oak_fence[east=true,west=true]'),
        box(8, 0, -2, 8, 0, 2, 'minecraft:oak_fence[north=true,south=true]'),
        box(0, 0, -2, 0, 0, -1, 'minecraft:oak_fence[north=true,south=true]'),
        box(0, 0, 1, 0, 0, 2, 'minecraft:oak_fence[north=true,south=true]'),
        block(0, 0, 0, f'minecraft:oak_fence_gate[facing=east,open={str(open_gate).lower()}]'),
        box(2, 3, -2, 7, 3, 2, 'minecraft:oak_planks'),
        block(5, 0, 2, 'mcyukkuri:food_bowl'),
    ]


_yard_bond_owner = uid('yard_owner_return', 'keeper')
_yard_scold_owner = uid('yard_stray_scold', 'keeper')
_yard_pet_pick = '@e[type=#mcylab:yukkuri,distance=..14,sort=nearest,limit=1]'
_yard_marker = 'summon minecraft:marker ~3.5 ~ ~0.5 {Rotation:[180f,0f],'
_yard_bounds = 'data:{Low:[-2,-1,-2],High:[4,3,2]}'
add('yard_owner_return', 'town', '宠物院子：主人归来，宠物上前迎接', '宠物院子：主人归来，宠物上前迎接',
    '院宠留在院内，主人在街另一端。约半分钟后主人步行回院，看宠物转身迎上、欢跳问候，再贴近蹭一下，接着恢复日常活动。',
    '约 1 分钟', [
        *_yard_ground(False),
        block(4, 0, -2, 'mcyukkuri:yukkuri_nest[facing=south]'),
        block(7, 0, 2, 'mcyukkuri:yukkuri_toilet'),
        human('caretaker_brother', -16, 0, 'yard_keeper', 0, yaw=-90, label='院子主人')[:-1]
        + f',UUID:{uuid_nbt(_yard_bond_owner)},HumanHome:{_yard_pos(6, 0)}L,NoAI:1b}}',
        f'tag {sel("yard_keeper")} add mcy_yard_owner',
        _yard_marker + 'Tags:["mcy_no_carton"],' + _yard_bounds + '}',
        _yard_marker + 'Tags:["mcy_yard_pet"],data:{Owner:[3,0,0],Bowl:[2,0,2]}}',
    ], late=[
        f'tag {_yard_pet_pick} add scn_yard_pet',
        f'tag {sel("yard_pet")} add scn',
        f'tag {sel("yard_pet")} add scn_lead',
        f'yukkuri status set {sel("yard_pet")} personality.attachment 95',
        f'data merge entity {sel("yard_pet")} {{YukkuriDailyLife:{{Affection:95,Boredom:0}}}}',
        Retry(block(0, 0, 0, 'minecraft:oak_fence_gate[facing=east,open=true]'), sel('yard_keeper'), tries=1, first=680),
        Retry(f'data merge entity {sel("yard_keeper")} {{NoAI:0b,StreetHomePause:-1200}}',
              sel('yard_keeper'), tries=1, first=680),
    ], env=DAY, vantage=(-4, 8, -155, 16),
    reads=[('读院宠状态', f'yukkuri status {sel("yard_pet")} raw'),
           ('读院宠日常技能', f'data get entity {sel("yard_pet")} YukkuriSkills')])


# ================================================================================================= the rump-shake dance (摇臀舞)
_DANCE_DAILY = 'YukkuriDailyLife:{Boredom:0,Affection:0}'
_DANCE_BYSTANDER = 'YukkuriDailyLife:{Boredom:0,Cooldown:2400},YukkuriGroupInteraction:{Cooldown:2400}'
_dance_a = _uuid_text('rump_dance', 'rule_pet')
_dance_shy = _uuid_text('rump_dance_shy', 'rule_pet')
_dance_loose_a = _uuid_text('rump_dance_loose', 'rule_pet')
# The owner enters, then stays away until the care click brings it up to the pet (a pet that finds a stranger at its door fights it).
_DANCE_OWNER = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
                (13, f'yukkuri scenario owner_at {_rule_pet} away')]
# The dancer waits in the middle of the yard until just before the click: beside the fence it has no room to dance.
_DANCE_STAY = [(14, f'yukkuri scenario hold {_rule_pet} on'), (130, f'yukkuri scenario hold {_rule_pet} off')]

add('rump_dance', 'town', '展示臀部：愿意的宠物摇臀舞', '展示臀部：愿意的宠物摇臀舞',
    '对信任你的宠物用互动轮盘「展示臀部」：开朗、自制低的灵梦先转身把屁股对着你，稍前倾左甩甩右甩甩地摇臀舞，舞完转回来面向你；起舞时旁边相识的魔理沙看着、露出笑脸；舞完灵梦压力降低，魔理沙对它多一点好感。',
    '约 1 分钟', [
        *_rule_court,
        yk('reimu', 0, 1, 'rule_pet', uuid=uid('rump_dance', 'rule_pet'), lead=True, intelligence=80, friendliness=95, self_control=20, boldness=85,
           skills={'wait': 5}, extra=_DANCE_DAILY),
        *own('rule_pet'), *for_visitor([close('rule_pet', 10)]), home('rule_pet', 0, -4),
        # Two blocks off: inside the all-round sight, so the dance is seen however the watcher's head sweeps.
        # Owned by the same visitor so the night decision on noticing and sizing up strangers does not drive the housemate away.
        yk('marisa', 2, 1, 'dance_watch', uuid=uid('rump_dance', 'dance_watch'), yaw=90, nutrition=90, extra=_DANCE_BYSTANDER),
        *own('dance_watch'), home('dance_watch', 2, 1)],
    env=DAY, vantage=_YARD_VIEW,
    late=[f'yukkuri scenario bond {sel("rule_pet")} {sel("dance_watch")}'],
    smoke=dict(ticks=700, commands=[*_DANCE_OWNER, *_DANCE_STAY,
        # The watcher does not stroll off before the first shake has been seen.
        (14, f'yukkuri scenario hold {sel("dance_watch")} on'), (180, f'yukkuri scenario hold {sel("dance_watch")} off'),
        (140, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (600, 'yukkuri scenario tool_operator leave')],
        expect=[rf'\[daily\][^\n]*uuid={_dance_a} [^\n]*session reserved kind=DANCE',
                rf'\[daily\][^\n]*uuid={_dance_a} [^\n]*dance turn round ',
                rf'\[daily\][^\n]*uuid={_dance_a} [^\n]*dance turn back ',
                rf'\[daily\][^\n]*uuid={_dance_a} [^\n]*rump dance done [^\n]*watchers=1 fond=1',
                rf'\[daily\][^\n]*uuid={_dance_a} [^\n]*session result kind=DANCE'],
        forbid=[rf'uuid={_dance_a} [^\n]*rump dance loosened', rf'uuid={_dance_a} [^\n]*dance turn \w+ given up']),
    reads=[('读灵梦的日常与压力', f'yukkuri status {sel("rule_pet")} raw')])

def _rump_dance_faces(window, trace):
    return _dance_face_problem(trace, _dance_a)


next(s for s in S if s.id == 'rump_dance').smoke.update(verify=_rump_dance_faces, verify_trace=True)

add('rump_dance_shy', 'town', '展示臀部：害羞的只摆静止姿势', '展示臀部：害羞的只摆静止姿势',
    '对信任你的宠物用互动轮盘「展示臀部」：意愿够跳舞、却胆小又依恋的帕秋莉仍不跳舞，只摆出静止的亮臀姿势并红着脸（受伤的宠物则哭着摆）。', '约 30 秒', [
        *_rule_court,
        yk('patchouli', 0, 1, 'rule_pet', uuid=uid('rump_dance_shy', 'rule_pet'), lead=True, friendliness=95, self_control=90, boldness=20,
           skills={'wait': 5}, extra=_DANCE_DAILY),
        *own('rule_pet'), *for_visitor([close('rule_pet', 10)]), home('rule_pet', 0, -4)],
    env=DAY, vantage=_YARD_VIEW,
    smoke=dict(ticks=500, commands=[*_DANCE_OWNER,
        # Three asks, 80+ ticks apart (a still pose lasts 80 ticks): the pet strolls between them, so this covers the moments it is
        # free, and a dance on any ask would show in the log.
        (140, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (240, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (320, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (400, 'yukkuri scenario tool_operator leave')],
        expect=[rf'\[interaction\][^\n]*uuid={_dance_shy} [^\n]*action=SHOW_RUMP success=true [^\n]*pose=RUMP'],
        forbid=[rf'uuid={_dance_shy} [^\n]*session reserved kind=DANCE']))

add('rump_dance_loose', 'town', '摇臀舞：自制低的憋不住拉大便', '摇臀舞：自制低的憋不住拉大便',
    '肚子里有存货（便意未到上厕所的程度）、自制力为 0 的灵梦被要求「展示臀部」：摇着摇着憋不住，在原地真的拉出大便，舞就此停下，它哭丧着脸。', '约 30 秒', [
        *_rule_court,
        yk('reimu', 0, 1, 'rule_pet', uuid=uid('rump_dance_loose', 'rule_pet'), lead=True, intelligence=80, friendliness=95, self_control=0, boldness=90,
           bladder=66, skills={'wait': 5}, extra=_DANCE_DAILY),
        *own('rule_pet'), *for_visitor([close('rule_pet', 10)]), home('rule_pet', 0, -4)],
    env=DAY, vantage=_YARD_VIEW,
    smoke=dict(ticks=600, commands=[*_DANCE_OWNER, *_DANCE_STAY,
        (140, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (500, 'yukkuri scenario tool_operator leave')],
        expect=[rf'\[daily\][^\n]*uuid={_dance_loose_a} [^\n]*rump dance loosened [^\n]*bowel=\d+ -> \d+',
                rf'\[needs\][^\n]*uuid={_dance_loose_a} [^\n]*poop (?:placed|stays a loose item)',
                rf'\[daily\][^\n]*uuid={_dance_loose_a} [^\n]*session stopped kind=DANCE'],
        forbid=[rf'uuid={_dance_loose_a} [^\n]*rump dance done']),
    reads=[('读灵梦的便意', f'yukkuri status {sel("rule_pet")} raw')])

_rule_dances = _rule_owner(257, 200) + [(240, f'yukkuri scenario owner_at {_rule_pet} away'),
                                        (240, 'scoreboard players set #dance_caught museum 0'), (240, 'scoreboard players set #dance_scold museum 0')]
for _tick in range(260, 3900, 20):
    _rule_dances += [
        # The breach is on record: the dance goes on unseen for about 100 ticks (it makes no sound, the owner is away), then the owner
        # comes back in front of the dancing pet, is seen and sees (the catch by sight). The scold follows about 280 ticks after the catch
        # (the startle, mutter and excuse are over), and the owner stays through the answer and leaves 560 ticks after the scold.
        (_tick, f'execute if score #dance_caught museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_dancing"}} store success score #dance_caught museum run scoreboard players set #dance_scold museum 0'),
        (_tick + 1, 'execute if score #dance_caught museum matches 1.. run scoreboard players add #dance_caught museum 1'),
        (_tick + 2, f'execute if score #dance_caught museum matches 6 run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick, f'execute if score #dance_caught museum matches 20.. if score #dance_scold museum matches 0 store result score #dance_scold museum run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 3, 'execute if score #dance_scold museum matches 1.. run scoreboard players add #dance_scold museum 1'),
        (_tick + 4, 'execute if score #dance_scold museum matches 28.. run yukkuri scenario tool_operator leave')]
_rule_dances.append((3950, 'yukkuri scenario tool_operator leave'))


def _dance_discipline(window, trace):
    catch = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*caught rule=no_dancing evidence=sight', window)
    if not catch:
        return 'Missing caught rule=no_dancing'
    victim, caught_at = catch[1], int(catch[2])
    breach = re.search(rf'\[rules\][^\n]*uuid={victim} t=(\d+) [^\n]*breach rule=no_dancing watched=false', window)
    if not breach or caught_at - int(breach[1]) < 60:
        return f'The dance must go on unseen for at least 60 ticks before the catch ({caught_at}), breach at {breach and breach[1]}'
    # The dance makes no sound and the owner was away: the pet knows nothing until it sees the owner, so it dances on up to the catch.
    stops = [int(m[1]) for m in re.finditer(rf'\[daily\][^\n]*uuid={victim} t=(\d+) [^\n]*session stopped kind=DANCE', window)]
    if any(int(breach[1]) <= t < caught_at - 3 for t in stops):
        return f'The pet stopped dancing at {stops}, before it perceived the catch at {caught_at}'
    if not any(caught_at - 3 <= t <= caught_at + 3 for t in stops):
        return f'The dance must stop within three ticks of the catch at {caught_at}, stops {stops}'
    after = '\n'.join(line for line in window[catch.end():].splitlines()
                      if f'uuid={victim} ' in line and (stamp := re.search(r' t=(\d+) ', line)) and int(stamp[1]) <= caught_at + 400)
    if re.search(r'session result kind=DANCE|rump dance done', after):
        return 'After the catch the pet must not finish the dance'
    beats = _penance_beats(window, 'CAUGHT', 'no_dancing', victim)
    if not beats:
        return 'No penance beats after the catch'
    return None


add('rule_dance_sneak', 'town', '禁止摇臀舞：主人不在偷偷跳，被看见当场抓住', '禁止摇臀舞：主人不在偷偷跳，被看见当场抓住',
    '给灵梦勾上「不准跳摇臀舞」，走出它的视线。它闲不住，唱两句、动两下，没人看着就偷偷摇臀舞（没有声音，只能看见）；你跑到它面前被它看见，舞立刻断，它找着借口等你发落。',
    '约 1～2 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, friendliness=95, self_control=20, boldness=85, extra=_RESTLESS),
        *own('rule_pet'), home('rule_pet', 0, -4)],
    # The dance is only one of three things a turn may be (about one in four): the turns follow each other faster than those of a song.
    late=_keeps_wanting('rule_pet', 60), env=DAY, vantage=_YARD_VIEW,
    smoke=dict(ticks=4000, commands=_rule_dances, verify=_dance_discipline, verify_trace=True,
               forbid=[r'penance abandoned', r'caught rule=no_dancing evidence=(?:confession|scold|blow)'],
               expect=[r'\[rules\][^\n]*breach rule=no_dancing watched=false', r'\[rules\][^\n]*caught rule=no_dancing evidence=sight',
                       r'\[rules\][^\n]*penance verdict=PUNISHED by=scold']))
# ====================================================================================================== the owner's voice commands (P3)
# A flat open court for the voice-command scenes: the owner (the scenario's observer) calls from across it.
_call_court = [box(-10, -1, -12, 10, -1, 12, 'minecraft:grass_block'), box(-10, 0, -12, 10, 4, 12, 'minecraft:air')]
# A stone hut with a shut door, some twelve blocks before the caller at (0, 14): wall and door halve a call (16 blocks in the open), so it is
# not heard from there. A pet does not open a door.
_CALL_HUT = [box(3, 0, 1, 9, 2, 7, 'minecraft:stone_bricks'), box(4, 0, 2, 8, 2, 6, 'minecraft:air')]
def _call_door(open_): return [block(6, y, 7, f'minecraft:oak_door[facing=south,half={half},open={open_}]') for y, half in enumerate(('lower', 'upper'))]
_CALL_HUT += _call_door('false')
# The pet's own routines stay out of the way: nothing to sing about, nobody to greet.
_CALM = 'YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'


def _rows(window, prefix):
    """The `[command]` lines whose message starts with `prefix`: (pet uuid, tick, the message from the prefix on)."""
    return [(m[1], int(m[2]), m[3]) for m in re.finditer(r'\[command\] [^\n]*?uuid=(\S+) t=(\d+) [^\n]*? (' + re.escape(prefix) + r'[^\n]*)', window)]


def _field(message, name):
    found = re.search(rf'\b{name}=(\S+)', message)
    return found[1] if found else None


def _ended(window, kind, pet):
    rows = [(t, m) for u, t, m in _rows(window, f'ended kind={kind}') if u == pet]
    return rows[0] if len(rows) == 1 else None


_come_a, _come_b, _come_w = (_uuid_text('pet_call_come', n) for n in ('eager', 'plain', 'wall'))
_come_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('come_plain', 'come_wall', 'come_eager'),
              (20, _owner_to(0, 14)),
              # One call to the whole yard: two of the three hear it; the third is in the hut behind a shut door.
              (60, f'yukkuri scenario care_click {sel("come_eager")} yard_come'),
              (240, f'yukkuri scenario care_click {sel("come_wall")} cmd_come'),
              # The shut door goes first: a half placed beside the other takes over whether that one is open.
              (270, _owner_to(6, 8)), (279, box(6, 0, 7, 6, 1, 7, 'minecraft:air')), *((280, door) for door in _call_door('true')),
              (300, f'yukkuri scenario care_click {sel("come_wall")} cmd_come'),
              (700, 'yukkuri scenario tool_operator leave')]


def _come_check(window):
    yard = re.search(r'yard call; player=\S+ action=CMD_COME pets_in_reach=(\d+) answered=(\d+)', window)
    if not yard or (yard[1], yard[2]) != ('3', '2'):
        return f'The yard call must reach three own pets and be answered by the two that hear, got {yard and yard[0]}'
    given = {u: t for u, t, _ in _rows(window, 'given kind=COME')}
    if set(given) != {_come_a, _come_b, _come_w} or given[_come_w] < given[_come_a] + 150:
        return f'The two pets in the open take the yard call and the one in the hut only once its door is open, got {given}'
    refused = re.search(rf'\[interaction\][^\n]*uuid={_come_w} t=(\d+) [^\n]*interaction refused; player=\S+ action=cmd_come reason=unheard', window)
    if not refused or int(refused[1]) >= given[_come_w]:
        return 'The call through the shut door must be refused as unheard before the door is open'
    for pet in (_come_a, _come_b, _come_w):
        end = _ended(window, 'COME', pet)
        if not end or _field(end[1], 'reason') != 'arrived':
            return f'Pet {pet} must end its call by arriving beside the owner, got {end}'
    arrival = {u: _field(m, 'arrival') for u, _, m in _rows(window, 'started kind=COME')}
    if arrival.get(_come_a) != 'EAGER' or arrival.get(_come_b) != 'PLAIN':
        return f'The clinging, trusting pet bounds up and the cool one walks: {arrival}'
    return None


add('pet_call_come', 'town', '隔空喊话：喊它过来', '隔空喊话：喊它过来',
    '三只自家宠物都在十来格外。喊一声「都过来」：空地上的两只听见了，黏人的蹦跳着来，冷淡的慢慢走来；石屋里的那只关着门听不见。替它打开门再喊，它才过来。',
    '约 1 分钟', [
        *_call_court, *_CALL_HUT,
        yk('reimu', 0, 3, 'come_eager', uuid=uid('pet_call_come', 'eager'), label='黏人的', lead=True, boldness=60, attachment=100, intelligence=70, extra=_CALM),
        yk('reimu', -7, 4, 'come_plain', uuid=uid('pet_call_come', 'plain'), label='冷淡的', boldness=40, attachment=10, friendliness=30, extra=_CALM),
        yk('reimu', 6, 3, 'come_wall', uuid=uid('pet_call_come', 'wall'), label='石屋里的', boldness=50, attachment=50, extra=_CALM),
        *own('come_eager'), *own('come_plain'), *own('come_wall')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=760, commands=_come_cmds, verify=_come_check,
               expect=[r'\[command\][^\n]*given kind=COME', r'\[command\][^\n]*ended kind=COME reason=arrived'],
               forbid=[r'\[command\][^\n]*ended kind=COME reason=(?:unreachable|unanswered|deadline|danger)']))

_wake_t, _wake_b, _wake_w = (_uuid_text('pet_wake_scold', n) for n in ('timid', 'bold', 'wall'))
_wake_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('wake_timid', 'wake_bold', 'wake_wall'),
              (20, _owner_to(0, -4)),
              # Asleep from the start (no energy): a mild call from 8 blocks is not heard; the same call and a scold through a thick wall are not either.
              (120, f'yukkuri scenario care_click {sel("wake_timid")} cmd_come'),
              (130, f'yukkuri scenario care_click {sel("wake_wall")} cold'),
              (140, f'yukkuri scenario care_click {sel("wake_wall")} cmd_come'),
              (170, f'yukkuri scenario care_click {sel("wake_timid")} cold'),
              (210, f'yukkuri scenario care_click {sel("wake_bold")} cold'),
              (520, 'yukkuri scenario tool_operator leave')]


def _wake_check(window):
    def rows(pet, pattern):
        return [(int(m[1]), m) for m in re.finditer(rf'\[(?:sleep|interaction)\][^\n]*uuid={pet} t=(\d+) [^\n]*?({pattern})', window)]
    for pet in (_wake_t, _wake_b, _wake_w):
        if not rows(pet, r'begin source=fatigue'):
            return f'Pet {pet} must be asleep before the calls, got no sleep begin'
    faces = {}
    for pet in (_wake_t, _wake_b):
        woke = rows(pet, r'woke by=owner_scold wake_face=\w+ groggy_ticks=\d+ groggy_speed=[\d.]+')
        if len(woke) != 1:
            return f'Pet {pet} must be woken once by the scold, got {[m[2] for _, m in woke]}'
        faces[pet] = _field(woke[0][1][2], 'wake_face')
    if faces[_wake_t] != 'startle' or faces[_wake_b] != 'grumpy':
        return f'The timid sleeper wakes startled and the bold one grumpy, got {faces}'
    timid_woke = rows(_wake_t, r'woke by=owner_scold wake_face=startle groggy_ticks=(\d+) groggy_speed=([\d.]+)')[0]
    bold_woke = rows(_wake_b, r'woke by=owner_scold wake_face=grumpy groggy_ticks=(\d+) groggy_speed=([\d.]+)')[0]
    if int(_field(timid_woke[1][2], 'groggy_ticks')) < 16 or float(_field(timid_woke[1][2], 'groggy_speed')) >= 0.9:
        return f'The timid deep sleeper must wake groggy and slowed, got {timid_woke[1][2]}'
    if int(_field(bold_woke[1][2], 'groggy_ticks')) != 0 or float(_field(bold_woke[1][2], 'groggy_speed')) != 1.0:
        return f'The bold sleeper must snap awake without grogginess, got {bold_woke[1][2]}'
    landed = rows(_wake_t, r'groggy ended scold_landed after=\d+')
    if len(landed) != 1 or landed[0][0] <= timid_woke[0]:
        return f'The scold must land on the timid sleeper only after its groggy window, got woke={timid_woke[0]} landed={landed}'
    if rows(_wake_t, r'end source=fatigue[^\n]*cause=rested'):
        return 'The timid sleeper must wake by the scold, not by finishing its sleep'
    if not rows(_wake_t, r'action=cmd_come reason=unheard'):
        return 'The mild call at a sleeper 8 blocks away must be refused as unheard'
    if rows(_wake_w, r'woke by=owner_scold') or rows(_wake_w, r'end source=fatigue[^\n]*cause=(?!rested)'):
        return 'The sleeper behind the thick wall must not be woken'
    if not rows(_wake_w, r'action=cold reason=unheard'):
        return 'The scold through a thick wall must be refused as unheard'
    return None


add('pet_wake_scold', 'town', '大声训斥叫醒睡着的宠物', '大声训斥叫醒睡着的宠物',
    '三只自家宠物睡在你 8 格外。对睡着的它选「过来」没有任何反应；对它「训斥」则把它吵醒：胆小的惊得睁眼、先迷糊放慢一阵再落回训斥，胆大的皱眉嘟囔、直接清醒；隔着三格厚的墙的那只，喊也好骂也好都听不见，继续睡。',
    '约 30 秒', [
        *_call_court, box(-6, 0, -9, -4, 3, 1, 'minecraft:stone_bricks'),
        yk('reimu', 0, 4, 'wake_timid', uuid=uid('pet_wake_scold', 'timid'), lead=True, boldness=15, attachment=60, energy=0, extra=_CALM),
        yk('reimu', 8, -4, 'wake_bold', uuid=uid('pet_wake_scold', 'bold'), boldness=95, attachment=30, energy=0, extra=_CALM),
        yk('reimu', -8, -4, 'wake_wall', uuid=uid('pet_wake_scold', 'wall'), boldness=50, energy=0, extra=_CALM),
        *own('wake_timid'), *own('wake_bold'), *own('wake_wall')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=560, commands=_wake_cmds, verify=_wake_check,
               expect=[r'\[sleep\][^\n]*woke by=owner_scold wake_face=startle groggy_ticks=[1-9]\d* groggy_speed=0\.\d+',
                       r'\[sleep\][^\n]*groggy ended scold_landed after=\d+',
                       r'\[sleep\][^\n]*woke by=owner_scold wake_face=grumpy groggy_ticks=0 groggy_speed=1\.0',
                       r'interaction refused; player=\S+ action=cold reason=unheard'],
               forbid=[r'\[command\][^\n]*given kind=COME']))

# ====================================================================================================== the aftermath of discipline
# EmotionCourse.disciplined / soothed: scolds in a row deepen one course, kindness lifts its recovery ladder one rung at a time.
_dc_t, _dc_b, _dc_c, _dc_w, _dc_m, _dc_n, _dc_torn = (_uuid_text('discipline_course', n) for n in ('timid', 'bold', 'clingy', 'wary', 'mid', 'nervy', 'torn'))
_DC_NAMES = {'dc_timid': 0, 'dc_bold': 40, 'dc_clingy': 80}
# Six roofed south-facing nests (doorways face the front courtyard and vantage, so pets never have to detour past a closed back wall).
_DC_NESTS = {'dc_timid': (-6, 0), 'dc_bold': (0, -6), 'dc_clingy': (6, 0), 'dc_wary': (-12, -1), 'dc_mid': (-6, -10), 'dc_nervy': (6, -10), 'dc_torn': (19, -1)}


def _dc_shed(dx, dz):
    """Roofed shed with a south-facing nest so the open doorway faces the pets and the scene vantage."""
    return [*shed(dx, dz), block(dx, 0, dz, 'mcyukkuri:yukkuri_nest[facing=south]')]


# The torn pet's blind: a lone screen leaks sight past its ends, and one glimpse restarts her owner-absence clock. (x1, z1, x2, z2)
_DC_SCREEN = ((15, -4, 15, 6), (16, -4, 22, -4), (16, 6, 21, 6), (22, -3, 22, 6))


def _dc_screen(material):
    return [*(box(x1, 0, z1, x2, 2, z2, material) for x1, z1, x2, z2 in _DC_SCREEN),
            *(block(15, y, 3, f'minecraft:oak_door[facing=east,half={half}]') for y, half in ((0, 'lower'), (1, 'upper')))]


def _dc_air_box(r):
    """Relative `positioned` walk checking all four corners of a `2r x 2r` square at the current Y are `minecraft:air`, returning to centre."""
    d = 2 * r
    return (f'positioned ~{-r:.2f} ~ ~{-r:.2f} if block ~ ~ ~ minecraft:air '
            f'positioned ~{d:.2f} ~ ~ if block ~ ~ ~ minecraft:air '
            f'positioned ~ ~ ~{d:.2f} if block ~ ~ ~ minecraft:air '
            f'positioned ~{-d:.2f} ~ ~ if block ~ ~ ~ minecraft:air '
            f'positioned ~{r:.2f} ~ ~{-r:.2f}')


def _dc_stand_cmd(name, dist, side=0):
    """Place the owner `dist` blocks past `name` on the far side from its nest, only when the sightline (y+1) and feet box (y) are clear."""
    nx, nz = _DC_NESTS[name]
    s3, d3 = side / 3, dist / 3
    ray, feet = _dc_air_box(0.28), _dc_air_box(0.35)
    return (f'execute positioned ~{nx + .5} ~ ~{nz + .5} facing entity {sel(name)} feet rotated ~ 0 '
            f'positioned as {sel(name)} '
            f'positioned ^{s3:.3f} ^ ^{d3:.3f} positioned ~ {FEET + 1} ~ {ray} '
            f'positioned ^{s3:.3f} ^ ^{d3:.3f} positioned ~ {FEET + 1} ~ {ray} '
            f'positioned ^{s3:.3f} ^ ^{d3:.3f} positioned ~ {FEET} ~ {feet} '
            'run yukkuri scenario tool_operator move')


def _dc_stand(t, name, dist=2.0):
    """Move the owner to the clear side of `name` away from its nest (same-tick fallbacks if a shed pillar crosses the sightline) and face the pet."""
    face = f'execute at @a[name=MuseumOperator,distance=..128] run tp @a[name=MuseumOperator,distance=..128] ~ ~ ~ facing entity {sel(name)} eyes'
    cands = ((0.0, -1.2), (0.0, 1.2), (0.4, -1.5), (0.4, 1.5), (1.2, -1.1), (1.2, 1.1), (1.2, 0.0), (dist, -1.2), (dist, 1.2), (dist, 0.0))
    return (*( (t, _dc_stand_cmd(name, d, s)) for d, s in cands ), (t, face))


_DC_BONDS = [dread('dc_timid', 50), dread('dc_torn', 36), close('dc_wary', -20)]
_dc_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('dc_timid', 'dc_bold', 'dc_clingy', 'dc_wary', 'dc_mid', 'dc_nervy', 'dc_torn'),
            (20, _owner_to(0, 9)),
            # The fourth pet waits at its start, 5 blocks south of its south-facing nest doorway (-12, 0), for its beat at the end (its start state).
            # The fifth and sixth pets (middling and timid/nervy) wait undisturbed for the 12-question damping check at the end.
            (14, f'yukkuri scenario hold {sel("dc_wary")} on'),
            (14, f'yukkuri scenario hold {sel("dc_mid")} on'),
            (14, f'yukkuri scenario hold {sel("dc_nervy")} on'),
            # The torn pet (high attachment, moderate fear) waits inside the east blind until the owner opens its door at t=1800.
            *for_operator(18, _DC_BONDS),
            (19, f'yukkuri scenario hold {sel("dc_torn")} on'),
            # Three scolds in a row at each pet, 5 s apart.
            # (the owner steps up on the far side of each pet from its nest, facing it: a scold must be heard and within reach, and the way home stays open)
            *(c for t in (60, 160, 260) for n, off in _DC_NAMES.items()
              for c in (*_dc_stand(t + off - 1, n), (t + off, f'yukkuri scenario care_click {sel(n)} cold'))),
            # The ladder: two strokes, then three praises (praise does not speed the clock the way a stroke's contact does); praise is
            # said within arm's reach, so the owner steps up on the side away from the nest first.
            *((t + off, f'yukkuri scenario care_click {sel(n)} rub') for t in (400, 530) for n, off in _DC_NAMES.items()),
            *(c for t in (660, 790, 920) for n, off in _DC_NAMES.items()
              for c in (*_dc_stand(t + off, n), (t + off + 1, f'yukkuri scenario care_click {sel(n)} praise'))),
            # The timid one is scolded again and eats: plain grain with tears, then the fine grain lifts it a rung.
            *_dc_stand(1299, 'dc_timid'),
            (1300, f'yukkuri scenario care_click {sel("dc_timid")} cold'),
            (1340, f'yukkuri scenario care_click {sel("dc_timid")} budget_grain'),
            (1520, f'yukkuri scenario care_click {sel("dc_timid")} premium_grain'),
            # The bold one: a scold (beat=1), wait past onset into peak (110 ticks), take her ornament (beat=2, act=ORNAMENT, keeps stage=peak),
            # then a flick on top of it (beat=cry_out), then sent to its nest to sulk facing the wall.
            *_dc_stand(1329, 'dc_bold'),
            (1330, f'yukkuri scenario care_click {sel("dc_bold")} cold'),
            *_dc_stand(1439, 'dc_bold'),
            (1440, f'yukkuri scenario care_click {sel("dc_bold")} wheel_take_accessory'),
            *_dc_stand(1479, 'dc_bold'),
            (1480, f'yukkuri scenario care_click {sel("dc_bold")} flick'),
            # Wait past her fright before calling her back to face the wall: a 104-tick bolt, which starts anew after some 36 ticks when the
            # owner stands too near her way to the nest.
            *_dc_stand(1649, 'dc_bold', 3.0),
            (1650, f'yukkuri scenario care_click {sel("dc_bold")} cmd_nest'),
            # The clingy one is stroked into a happy mood, then scolded out of it (before the bold one's flick: a pet that sees a
            # blow starts a fright course of its own and would not be happy to begin with).
            *_dc_stand(1040, 'dc_clingy'),
            *((t, f'yukkuri scenario care_click {sel("dc_clingy")} rub') for t in (1060, 1140, 1220)),
            *_dc_stand(1259, 'dc_clingy'),
            (1260, f'yukkuri scenario care_click {sel("dc_clingy")} cold'),
            # After 600+ ticks out of sight in the east blind, the owner opens the door before the torn pet:
            # attached yet afraid, she tries to come, stops short, and peeks tearfully (`welcome kind=torn`).
            (1790, f'yukkuri scenario hold {sel("dc_torn")} off'),
            (1799, _owner_to(13, 3.5)), (1800, 'yukkuri scenario shop_block_click ~15 ~ ~3 west'),
            # A fourth pet, timid and with no trust in its owner from the start (so a flick is a real blow, not a soft one it would plead through), is
            # flicked: it takes the FLEE stance, runs straight into its south-facing nest doorway (-12, 0) and cowers there (`struck retreat end result=nest`).
            # The owner stands 3 blocks past the pet on the far side from its nest (-12, -1), facing it, so the flick knocks it toward the open doorway.
            (2290, f'yukkuri scenario hold {sel("dc_wary")} off'),
            *_dc_stand(2314, 'dc_wary', 3.0),
            (2315, f'yukkuri scenario care_click {sel("dc_wary")} flick'),
            # Repeated scold and flick damping on one pet (6 scolds 3 s apart, then 6 flicks 3 s apart on the fresh blow bucket).
            *(c for t in (2620, 2680, 2740, 2800, 2860, 2920)
              for c in (*_dc_stand(t - 1, 'dc_clingy'), (t, f'yukkuri scenario care_click {sel("dc_clingy")} cold'))),
            *(c for t in (3000, 3060, 3120, 3180, 3240, 3300)
              for c in (*_dc_stand(t - 1, 'dc_clingy'), (t, f'yukkuri scenario care_click {sel("dc_clingy")} flick'))),
            # Escalate from flick (0.5 -> mag 3) to strike (1.5 -> mag 5) in the same wounded bucket.
            *_dc_stand(3359, 'dc_clingy'),
            (3360, f'damage {sel("dc_clingy")} 1.5 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
            # Repeated stern questioning from unease 37 (12 questions in 60 s, every 5 s): middling stays below distress 60, timid stays <= ~60.
            (3440, f'yukkuri scenario hold {sel("dc_mid")} off'),
            (3440, f'yukkuri scenario hold {sel("dc_nervy")} off'),
            (3442, f'yukkuri status set {sel("dc_mid")} mood.unease 37'),
            (3442, f'yukkuri status set {sel("dc_nervy")} mood.unease 37'),
            (3442, f'yukkuri status fear {sel("dc_nervy")} 2d4c7192-2a6d-4da4-9f94-c82721b9de87 30'),
            *(c for i in range(12) for n, base in (('dc_mid', 3460), ('dc_nervy', 3510))
              for c in (*_dc_stand(base + i * 100 - 1, n),
                        (base + i * 100, f'yukkuri scenario care_click {sel(n)} question'))),
            # An ornament broken during an aftermath by something other than her owner's hand is still mourned (the torn pet still wears hers).
            *_dc_stand(4639, 'dc_torn'),
            (4640, f'yukkuri scenario care_click {sel("dc_torn")} cold'),
            (4670, f'yukkuri status set {sel("dc_torn")} accessory.state shatter'),
            (4700, 'yukkuri scenario tool_operator leave')]


def _dc_rows(window, category, prefix):
    """`[category]` lines whose message starts with `prefix`: (pet uuid, tick, the message from the prefix on)."""
    return [(m[1], int(m[2]), m[3]) for m in re.finditer(r'\[' + category + r'\] [^\n]*?uuid=(\S+) t=(\d+) [^\n]*?(' + re.escape(prefix) + r'[^\n]*)', window)]


def _discipline_check(window):
    pets = {_dc_t: 'timid', _dc_b: 'bold', _dc_c: 'clingy'}
    # Log ticks are game time: the timid pet's first scold is scene tick 60 and its offset, every window below counts from the scene start.
    setup = [t for u, t, _ in _dc_rows(window, 'course', 'disciplined beat=') if u == _dc_t]
    if not setup:
        return 'The first scold must open an aftermath in the timid pet'
    start = setup[0] - 60 - _DC_NAMES['dc_timid']
    beats = {u: [] for u in pets}
    for u, t, m in _dc_rows(window, 'course', 'disciplined beat='):
        if u in beats:
            beats[u].append((t - start, _field(m, 'beat'), _field(m, 'face'), int(_field(m, 'length'))))
    first, lengths = {}, {}
    for u, name in pets.items():
        early = [b for b in beats[u] if b[0] < 400]
        if [b[1] for b in early] != ['1', '2', '3']:
            return f'The {name} pet must take three scolds in a row as beats 1, 2, 3 of one course (no replay of beat 1), got {early}'
        first[name], lengths[name] = early[0][2], early[0][3]
    if first != {'timid': 'teary_frown', 'bold': 'endure', 'clingy': 'endure'}:
        return f'The first scold shrinks the timid, dreading pet and the others endure it, got {first}'
    if max(lengths.values()) < 1.5 * min(lengths.values()) or lengths['clingy'] <= lengths['bold']:
        return f'The aftermath lasts by character (clingy and impulsive longest, at least 1.5x the shortest), got {lengths}'
    ladder = ['cry', 'side_teary', 'teary_smile', 'closed_smile', 'open_smile', 'happy']
    for u, name in pets.items():
        steps = [(t, _field(m, 'from'), _field(m, 'to'), _field(m, 'by'), int(_field(m, 'held')), int(_field(m, 'min')))
                 for v, t, m in _dc_rows(window, 'course', 'face_step ') if v == u and 400 <= t - start < 1300]
        walk = [steps[0][1]] + [s[2] for s in steps] if steps else []
        if walk != ladder:
            return f'Kindness must walk the {name} pet up the whole ladder one rung at a time, got {walk}'
        late = [s for s in steps if s[3] != 'time' and s[4] < s[5]]
        if late:
            return f'A rung of the {name} pet was lifted before its minimum hold: {late}'
    bold_late = [b for b in beats[_dc_b] if b[0] >= 1300]
    bold_late_acts = [(b[1], _field(m, 'act'), _field(m, 'stage'))
                      for u, t, m in _dc_rows(window, 'course', 'disciplined beat=')
                      if u == _dc_b and t - start >= 1300
                      for b in [(_field(m, 'beat'), _field(m, 'beat'))]]
    if ([x[0] for x in bold_late_acts][:3] not in (['1', '2', 'cry_out'], ['contrast', '2', 'cry_out'])
            or bold_late_acts[1][1] != 'ORNAMENT' or bold_late_acts[1][2] != 'peak'):
        return f'Ornament take after a scold must escalate as beat=2 act=ORNAMENT keeping stage=peak before flick cry_out, got {bold_late_acts}'
    nest = [m for u, _, m in _dc_rows(window, 'command', 'nest sulk lookback=') if u == _dc_b]
    if not nest or int(_field(nest[0], 'lookback')) < 3 or _field(nest[0], 'facing') != 'wall':
        return f'Sent to its nest after the scold, the bold pet looks back three times and then faces the wall, got {nest}'
    meals = [(t, m) for u, t, m in _dc_rows(window, 'meal', 'eat tearful=') if u == _dc_t]
    if [(_field(m, 'tearful'), _field(m, 'ceiling_raised')) for _, m in meals] != [('true', 'false'), ('false', 'true')]:
        return f'While cowed the timid pet eats plain grain with tears, then the fine grain lifts it a rung, got {meals}'
    contrast = [(t, m) for u, t, m in _dc_rows(window, 'course', 'contrast startle') if u == _dc_c and t - start >= 1260]
    after = [b for b in beats[_dc_c] if b[0] >= 1260]
    if not contrast or _field(contrast[0][1], 'face') != 'confused_small' or not after or after[0][1] != 'contrast':
        return f'Scolded out of its happy mood the clingy pet first stares blankly, then the aftermath begins, got {contrast} / {after}'
    if not re.search(rf'\[course\][^\n]*uuid={_dc_c} [^\n]*disciplined beat=contrast [^\n]*kind=(?:grief|terror)', window):
        return 'The contrast must open a sorrow or fright aftermath'
    scold_fears = [int(m.group(2)) - int(m.group(1))
                   for u, t, msg in _dc_rows(window, 'care', 'scold ')
                   if u == _dc_c and 2610 <= t - start < 2980
                   for m in [re.search(r'fear=(\d+) -> (\d+)', msg)] if m]
    scold_felts = [float(_field(msg, 'felt'))
                   for u, t, msg in _dc_rows(window, 'mind', 'shock ')
                   if u == _dc_c and 2610 <= t - start < 2980 and _field(msg, 'act') == 'cold']
    if len(scold_fears) != 6 or not (scold_fears[0] >= 5 and scold_fears[1] >= scold_fears[0] * .5 and scold_fears[0] > scold_fears[1] and sum(scold_fears) < 28):
        return f'Six scolds 3 s apart must yield smoothly diminishing fear gains (no cliff), got {scold_fears}'
    if len(scold_felts) != 6 or any(a <= b for a, b in zip(scold_felts, scold_felts[1:])) or scold_felts[1] < scold_felts[0] * .55 or scold_felts[-1] <= 0 or scold_felts[-1] >= scold_felts[0] / 4:
        return f'Six scolds 3 s apart must yield gradually diminishing unease shocks, got {scold_felts}'
    flick_fears = [int(m.group(2)) - int(m.group(1))
                   for u, t, msg in _dc_rows(window, 'punishment', 'victim ')
                   if u == _dc_c and 2990 <= t - start < 3340 and _field(msg, 'incident') == 'hurt'
                   for m in [re.search(r'fear=(\d+) -> (\d+)', msg)] if m]
    flick_shocks = [(t - start, _field(msg, 'act'), float(_field(msg, 'mag')), float(_field(msg, 'felt')), _field(msg, 'event'))
                    for u, t, msg in _dc_rows(window, 'mind', 'shock ')
                    if u == _dc_c and 2990 <= t - start < 3340 and _field(msg, 'act') != 'lost_accessory']
    flick_felts = [s[3] for s in flick_shocks]
    if len(flick_fears) != 6 or not (flick_fears[0] >= 10 and flick_fears[1] >= flick_fears[0] * .5 and flick_fears[0] > flick_fears[1] and 2.5 * flick_fears[0] <= sum(flick_fears) <= 4.2 * flick_fears[0]):
        return f'Six flicks 3 s apart must yield gradually diminishing fear gains (~3-4x total), got {flick_fears}'
    if len(flick_shocks) != 6 or any(s[1] != 'wounded' or abs(s[2] - 3.0) > .05 or not s[4].startswith('owner_act:') for s in flick_shocks):
        return f'Six flicks must log one deduped wounded shock (mag=3.0, owner_act:) per blow tick, got {flick_shocks}'
    if any(a <= b for a, b in zip(flick_felts, flick_felts[1:])) or flick_felts[1] < flick_felts[0] * .55 or flick_felts[-1] <= 0 or flick_felts[-1] >= flick_felts[0] / 4:
        return f'Six flicks 3 s apart must yield gradually diminishing wound unease shocks, got {flick_felts}'
    strike_shocks = [(t - start, _field(msg, 'act'), float(_field(msg, 'mag')), float(_field(msg, 'felt')), _field(msg, 'event'))
                     for u, t, msg in _dc_rows(window, 'mind', 'shock ')
                     if u == _dc_c and 3340 <= t - start < 3420 and _field(msg, 'act') != 'lost_accessory']
    if len(strike_shocks) != 1 or strike_shocks[0][1] != 'wounded' or abs(strike_shocks[0][2] - 5.0) > .05 or not strike_shocks[0][4].startswith('owner_act:') or strike_shocks[0][3] <= flick_felts[-1]:
        return f'Strike after six flicks must log one deduped wounded shock (mag=5.0) escalating above last flick {flick_felts[-1]}, got {strike_shocks}'
    q_shocks = {}
    for u, t, m in _dc_rows(window, 'mind', 'shock '):
        if u in (_dc_m, _dc_n) and _field(m, 'act') == 'question':
            q_shocks.setdefault(u, []).append((t - start, float(_field(m, 'felt')), float(_field(m, 'unease'))))
    for u, name, cap in ((_dc_m, 'middling', 60.0), (_dc_n, 'timid', 61.0)):
        hits = q_shocks.get(u, [])
        if len(hits) != 12:
            return f'The {name} pet must take 12 stern questions from unease 37, got {len(hits)} shocks: {hits}'
        if hits[0][1] < 7.0 or hits[-1][1] >= hits[0][1] * .25:
            return f'Repeated questioning must diminish for the {name} pet, got first={hits[0][1]} last={hits[-1][1]}'
        final_u = hits[-1][2]
        if not (43.0 < final_u < cap if name == 'middling' else 45.5 < final_u <= cap):
            return f'12 stern questions from unease 37 must leave the {name} pet within cap {cap}, got {final_u}'
        if re.search(rf'\[mind\][^\n]*uuid={u} [^\n]*non-yukkuri onset', window):
            return f'12 stern questions from unease 37 must not break the {name} pet'
    if q_shocks[_dc_m][-1][2] >= q_shocks[_dc_n][-1][2]:
        return f'The timid pet must end higher than the middling one, got mid={q_shocks[_dc_m][-1][2]} timid={q_shocks[_dc_n][-1][2]}'
    scolded = [t for u, t, _ in _dc_rows(window, 'course', 'disciplined beat=') if u == _dc_torn and t - start >= 4600]
    broken = [t for u, t, _ in _dc_rows(window, 'headwear', 'accessory destroyed ') if u == _dc_torn]
    mourned = [t for u, t, m in _dc_rows(window, 'emotion', 'course ') if u == _dc_torn and broken and t >= broken[0] and ' kind=grief ' in m]
    if not scolded or not broken or not mourned:
        return f'An ornament broken during an aftermath must still be mourned (grief course), got scold={scolded} broken={broken} grief={mourned}'
    torn_welcomes = [(t, _field(m, 'kind')) for u, t, m in _dc_rows(window, 'greet', 'welcome owner=') if u == _dc_torn]
    # Once she has seen the owner strike another she fears him more (36 to 47) and may hang back the next time he returns.
    afraid = min((t for u, t, _ in _dc_rows(window, 'threat', 'fear learned ') if u == _dc_torn), default=math.inf)
    if not torn_welcomes or any(k != 'torn' and (k != 'hang_back' or t < afraid) for t, k in torn_welcomes) \
            or torn_welcomes[0][1] != 'torn' or any(b[0] - a[0] < 600 for a, b in zip(torn_welcomes, torn_welcomes[1:])):
        return f'The torn pet (attached yet afraid) must welcome with kind=torn (at most once per 600t absence), got {torn_welcomes}'
    torn_stop = [m for u, _, m in _dc_rows(window, 'pet', 'owner return torn ') if u == _dc_torn]
    if not torn_stop or any(float(_field(m, 'distance')) > 3.6 for m in torn_stop):
        return f'The torn pet must come forward and stop short on return (`owner return torn`), got {torn_stop}'
    return None


add('discipline_course', 'meadow', '管教余波：连训、弹额头、回窝面壁与台阶回暖', '管教余波：连训、弹额头、回窝面壁与台阶回暖',
    '本场要你自己操作：对准头顶有标签的宠物按住 R 开轮盘。① 对前排「胆小」「胆大」「黏人」各训斥三次（每次隔几秒）：第一句缩身含泪或压眉忍着，第二句捂脸大哭，第三句压扁抽泣；② 再各摸两下、夸三句：一级级缓过来（痛哭→侧泪→含泪小笑→闭眼笑→开心）；③ 对「胆大」训斥后弹额头，再选「回窝去」：它一步三回头，进窝背对你面壁；④ 弹一下最左「极胆小」的额头：它逃回自己窝门口缩着不出来；⑤ 对「黏人」连训连弹各六次：反应逐次变弱；⑥ 对后排「普通」「胆小敏感」一分钟内连问十二次：越来越不安但不崩溃。快捷栏里的廉价油粮、高级油粮可在训完「胆小」后喂它看吃相；⑦ 最后打开右边石墙小院的木门：「矛盾·怕却想近」想迎上来，走到一半停住，含泪偷看你。',
    '随点随看，全部做完约 4 分钟', [
        *_call_court, box(11, -1, -4, 22, -1, 6, 'minecraft:grass_block'), box(11, 0, -4, 22, 4, 6, 'minecraft:air'),
        *_dc_screen('minecraft:stone_bricks'),
        *(b for nx, nz in _DC_NESTS.values() for b in _dc_shed(nx, nz)),
        # Six roofed south-facing nests for six pets, all claimed via at_spawn before the start hold ends so no pet hunts for an unclaimed bed.
        # Front row (z=5, left to right): wary, timid, bold, clingy; back row (z=-6): mid, nervy; the bold one has the far center shed (0, -6).
        yk('reimu', -6, 5, 'dc_timid', label='胆小', uuid=uid('discipline_course', 'timid'), lead=True, boldness=5, attachment=40, self_control=50,
           intelligence=40, nutrition=45, picky=0, yaw=0, extra=_CALM),
        yk('reimu', 0, 5, 'dc_bold', label='胆大', uuid=uid('discipline_course', 'bold'), boldness=95, attachment=20, self_control=70, yaw=0, extra=_CALM),
        yk('reimu', 6, 5, 'dc_clingy', label='黏人·低自制', uuid=uid('discipline_course', 'clingy'), boldness=50, attachment=95, self_control=10, intelligence=30,
           yaw=0, extra=_CALM),
        yk('reimu', -12, 5, 'dc_wary', label='极胆小·低依恋', uuid=uid('discipline_course', 'wary'), boldness=5, attachment=10, self_control=0, intelligence=40,
           picky=0, yaw=0, extra=_CALM),
        yk('reimu', -6, -6, 'dc_mid', label='普通性格', uuid=uid('discipline_course', 'mid'), boldness=50, attachment=50, self_control=50, intelligence=50,
           yaw=0, extra=_CALM),
        yk('reimu', 6, -6, 'dc_nervy', label='胆小敏感', uuid=uid('discipline_course', 'nervy'), boldness=15, attachment=50, self_control=25, intelligence=50,
           yaw=0, extra=_CALM),
        yk('reimu', 18, 3, 'dc_torn', label='矛盾·怕却想近', uuid=uid('discipline_course', 'torn'), boldness=50, attachment=85, self_control=35, intelligence=50,
           friendliness=60, yaw=90, extra=_CALM),
        *own('dc_timid'), *own('dc_bold'), *own('dc_clingy'), *own('dc_wary'), *own('dc_mid'), *own('dc_nervy'), *own('dc_torn'), *for_visitor(_DC_BONDS)],
    at_spawn=[home(n, nx, nz) for n, (nx, nz) in _DC_NESTS.items()],
    give=['mcyukkuri:oil_grain_budget 4', 'mcyukkuri:oil_grain_premium 4'],
    env=DAY, vantage=(2, 18, 180, 15),
    smoke=dict(ticks=4800, commands=_dc_cmds, verify=_discipline_check,
               expect=[r'\[course\][^\n]*disciplined beat=3 ', r'\[course\][^\n]*disciplined beat=2 act=ORNAMENT [^\n]*stage=peak ', r'\[course\][^\n]*disciplined beat=cry_out ',
                       r'\[course\][^\n]*face_step from=open_smile to=happy ', r'\[meal\][^\n]*eat tearful=true ',
                       r'\[meal\][^\n]*chew slowed extra=\d+ [^\n]*slow=true ', r'\[meal\][^\n]*eat tearful=false ceiling_raised=true ', r'\[command\][^\n]*nest sulk lookback=\d+ facing=wall',
                       r'\[course\][^\n]*contrast startle face=confused_small ', rf'\[threat\][^\n]*uuid={_dc_w} [^\n]*struck stance=FLEE ',
                       rf'\[threat\][^\n]*uuid={_dc_w} [^\n]*struck retreat end result=nest ',
                       rf'\[greet\][^\n]*uuid={_dc_torn} [^\n]*welcome owner=\S+ kind=torn '],
               forbid=[r'\[course\][^\n]*face_step from=cry to=(?!side_teary )', r'\[course\][^\n]*disciplined kept=']))

# ====================================================================================================== the owner comes home: welcome, jealous crowding, making up
# `[greet] welcome owner= kind=leap|bow|greet|hang_back`, `[jealous] attended= step=urge|wait|hang_back|approach|puff`, `[quarrel] owner verdict=` and `apology to=`.
_rj = {n: _uuid_text('return_jealousy', n) for n in ('rubbed', 'clingy', 'calm', 'dread')}
_RJ_NAMES = ('rj_rubbed', 'rj_clingy', 'rj_calm', 'rj_dread')
_RJ_BONDS = [dread('rj_dread', 50)]   # one of them has learned to dread its owner, as after a few blows
_rj_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign(*_RJ_NAMES), *for_operator(20, _RJ_BONDS),
            # the owner waits outside the wall for 700 ticks (a welcome needs 600 ticks of real absence), then comes in and shuts the door
            (30, _owner_to(.5, 14.5)),
            (690, _owner_to(.5, 9.5)), (691, 'yukkuri scenario shop_block_click ~0 ~ ~7 south'),
            (700, _owner_to(.5, 6)), (701, 'yukkuri scenario shop_block_click ~0 ~ ~7 north'),
            # long after the welcome: a stroke for the rubbed pet, the clingy one crowds in, then the owner scolds it
            (1000, f'yukkuri scenario owner_at {sel("rj_rubbed")} watch'),
            (1001, f'yukkuri scenario care_click {sel("rj_rubbed")} rub'),
            (1330, f'yukkuri scenario owner_at {sel("rj_clingy")} watch'),
            (1331, f'yukkuri scenario care_click {sel("rj_clingy")} cold'),
            (2000, 'yukkuri scenario tool_operator leave')]


def _rj_rows(window, category, prefix):
    return [(m[1], int(m[2]), m[3]) for m in re.finditer(r'\[' + category + r'\] [^\n]*?uuid=(\S+) t=(\d+) [^\n]*?(' + re.escape(prefix) + r'[^\n]*)', window)]


def _return_jealousy_check(window):
    welcomes = {n: [(t, _field(m, 'kind')) for u, t, m in _rj_rows(window, 'greet', 'welcome owner=') if u == uuid_] for n, uuid_ in _rj.items()}
    if [k for _, k in welcomes['clingy']] != ['leap']:
        return f'The clinging, attached pet must leap to welcome the owner home, got {welcomes["clingy"]}'
    if [k for _, k in welcomes['dread']] != ['hang_back']:
        return f'The pet that dreads the owner must hang back, once, got {welcomes["dread"]}'
    again = {n: w for n, w in welcomes.items() if len(w) > 1}
    if again:
        return f'One welcome per real absence, never a repeat: {again}'
    if any(k == 'leap' for _, k in welcomes['calm']):
        return f'The calm, restrained pet must not leap, got {welcomes["calm"]}'
    steps = {n: [(t, _field(m, 'step')) for u, t, m in _rj_rows(window, 'jealous', 'attended=') if u == uuid_] for n, uuid_ in _rj.items()}
    if [s for _, s in steps['clingy']] != ['urge', 'approach', 'puff']:
        return f'The attached, impulsive pet must crowd in on the stroked one (urge, approach, one puff), got {steps["clingy"]}'
    if 'approach' in [s for _, s in steps['calm']] or 'puff' in [s for _, s in steps['calm']]:
        return f'The calm pet waits and never crowds, got {steps["calm"]}'
    if [s for _, s in steps['dread']] not in (['hang_back'], []):
        return f'The pet that dreads the owner hangs back and never crowds, got {steps["dread"]}'
    if steps['rubbed']:
        return f'The stroked pet is nobody\'s rival, got {steps["rubbed"]}'
    verdict = [(t, m) for u, t, m in _rj_rows(window, 'quarrel', 'owner verdict=') if u == _rj['clingy']]
    apology = [(t, m) for u, t, m in _rj_rows(window, 'quarrel', 'apology to=') if u == _rj['clingy']]
    if len(verdict) != 1 or len(apology) != 1 or _field(apology[0][1], 'to') != _rj['rubbed'] or apology[0][0] <= verdict[0][0]:
        return f'The scolded instigator must apologise once to the one it crowded, after the scold, got {verdict} / {apology}'
    made_up = [t for u, t, m in _rj_rows(window, 'social', 'reconcile answered peer=')
               if u == _rj['rubbed'] and _field(m, 'peer') == _rj['clingy'] and _field(m, 'accepted') == 'true']
    if not made_up or made_up[0] < apology[0][0]:
        return 'The apology must end in the reconcile contact with the crowded pet'
    return None


add('return_jealousy', 'meadow', '主人回家：迎接、争宠推搡与道歉和好', '主人回家：迎接、争宠推搡与道歉和好',
    '你离开半分钟多再开门回来：「黏人」的扑跳着迎上来，「稳重」的不会扑，「怕你」的缩着不敢上前，每只只迎一次。过一会儿你只摸「普通」的那只，'
    '「黏人」的挤过来鼓腮帮子、推搡它，「稳重」的在旁边等着，「怕你」的缩在后面；你训斥了惹事的，它过一阵子主动走到被挤的那只面前道歉、贴脸和好。',
    '约 2 分钟', [
        *_call_court,
        # A walled yard sized inside OwnerAttention.CLOSE (8b) so housemates never drift out of sight of a rub.
        box(-3, 0, 1, 3, 2, 1, 'minecraft:stone_bricks'), box(-3, 0, 7, 3, 2, 7, 'minecraft:stone_bricks'),
        box(-3, 0, 1, -3, 2, 7, 'minecraft:stone_bricks'), box(3, 0, 1, 3, 2, 7, 'minecraft:stone_bricks'),
        *(block(0, y, 7, f'minecraft:oak_door[facing=north,half={half}]') for y, half in ((0, 'lower'), (1, 'upper'))),
        yk('reimu', -2, 2, 'rj_rubbed', label='普通', uuid=uid('return_jealousy', 'rubbed'), lead=True, boldness=50, attachment=55, friendliness=45, self_control=60,
           yaw=0, extra=_CALM),
        yk('reimu', 2, 2, 'rj_clingy', label='黏人', uuid=uid('return_jealousy', 'clingy'), boldness=60, attachment=95, friendliness=40, self_control=10,
           yaw=0, extra=_CALM),
        yk('reimu', -2, 6, 'rj_calm', label='稳重', uuid=uid('return_jealousy', 'calm'), boldness=50, attachment=45, friendliness=70, self_control=85,
           yaw=0, extra=_CALM),
        yk('reimu', 2, 6, 'rj_dread', label='怕你', uuid=uid('return_jealousy', 'dread'), boldness=40, attachment=90, friendliness=40, self_control=15,
           yaw=0, extra=_CALM),
        *own('rj_rubbed'), *own('rj_clingy'), *own('rj_calm'), *own('rj_dread'),
        home('rj_rubbed', -2, 2), home('rj_clingy', 2, 2), home('rj_calm', -2, 6), home('rj_dread', 2, 6), *for_visitor(_RJ_BONDS)], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=2050, commands=_rj_cmds, verify=_return_jealousy_check,
               expect=[r'\[greet\][^\n]*welcome owner=[^ ]+ kind=leap', r'\[greet\][^\n]*welcome owner=[^ ]+ kind=hang_back',
                       r'\[jealous\][^\n]*step=approach', r'\[jealous\][^\n]*step=puff', r'\[quarrel\][^\n]*apology to=',
                       r'\[social\][^\n]*reconcile answered peer='],
               forbid=[]))

# ====================================================================================================== a young gripped before its parent
# family/KinWitness: the parent pleads (or charges) while the hand grips its young, each scold, flick or taken hat raising the plea; let go,
# it licks the young (WoundComfort) and both carry a fright home to huddle at the nest (EmotionCourse.aftershock). A gentle lift is the contrast.
_gk_pa, _gk_pb, _gk_ca, _gk_cb, _gk_pc, _gk_pd = (_uuid_text('grip_kin', n) for n in ('pa', 'pb', 'ca', 'cb', 'pc', 'pd'))


def _grip_acts(child, start, act, prefix=''):
    """Grip, one more act on the held young (clear of the 20-tick contact pause), then let go once the 21-tick hat removal has played
    out in the hand."""
    return [(start, f'yukkuri scenario care_click {sel(child)} {prefix}grip'),
            (start + 22, f'yukkuri scenario care_click {sel(child)} {prefix}{act}'),
            (start + 60, f'yukkuri scenario care_click {sel(child)} {prefix}release')]


_GK_BONDS = [dread('gk_pb', 50), dread('gk_pd', 50)]   # the fearful mothers have learned to dread their owner, as after a few blows
_gk_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('gk_pa', 'gk_ca', 'gk_pb', 'gk_cb', 'gk_pc', 'gk_cc', 'gk_pd', 'gk_cd'),
            *for_operator(18, _GK_BONDS),
            # The clinging mother's young is gripped first, while her mother still sees it before the nest. One hand: the next act waits for
            # the grip to let go.
            *_grip_acts('gk_ca', 20, 'take_accessory'),
            # The person who gave the young back steps away a few blocks (the fearful mother retreats from the owner she dreads; the
            # reunion is not staged beside the source of her fear).
            (82, f'execute at {sel("gk_ca")} positioned ~-6 ~ ~ run yukkuri scenario tool_operator move'),
            *_grip_acts('gk_cb', 90, 'take_accessory'),
            (152, f'execute at {sel("gk_cb")} positioned ~8 ~ ~ run yukkuri scenario tool_operator move'),
            # The contrast on the two families of the south row, after both grips: a young lifted gently and set down before its mother.
            (170, f'yukkuri scenario care_click {sel("gk_cc")} lift'), (205, f'yukkuri scenario care_click {sel("gk_cc")} release'),
            (240, f'yukkuri scenario care_click {sel("gk_cd")} lift'), (275, f'yukkuri scenario care_click {sel("gk_cd")} release'),
            (1500, 'yukkuri scenario tool_operator leave')]


def _gk_rows(window, prefix):
    return _dc_rows(window, 'kin', prefix)


def _grip_kin_check(window):
    stages = {u: [(_field(m, 'act'), _field(m, 'reaction'), _field(m, 'stage')) for v, _, m in _gk_rows(window, 'witness ') if v == u]
              for u in (_gk_pa, _gk_pb, _gk_pc, _gk_pd)}
    lifts = {u: [r for a, r, _ in rows if a == 'lift'] for u, rows in stages.items()}
    if lifts != {_gk_pa: [], _gk_pb: [], _gk_pc: ['calm_smile'], _gk_pd: ['tense_watch']}:
        return f'A gentle lift: the trusting mother smiles, the fearful one watches tense, got {lifts}'
    grip_a = [(a, r, s) for a, r, s in stages[_gk_pa] if a != 'lift']
    if grip_a != [('grip', 'nuzzle_plea', '1'), ('take_accessory', 'nuzzle_plea', '2')]:
        return f"The clinging, clever mother nuzzles at the owner's feet and her plea rises a stage with the second act, got {grip_a}"
    grip_b = [(a, r, s) for a, r, s in stages[_gk_pb] if a != 'lift']
    if grip_b != [('grip', 'kowtow', '1'), ('take_accessory', 'kowtow', '2')]:
        return f'The fearful mother kowtows from a step away, and she saw the hat come off so her plea goes on, got {grip_b}'
    known = {v: _field(m, 'via') for v, _, m in _gk_rows(window, 'recognize ')}
    if known != {_gk_pa: 'sees_past', _gk_pb: 'witnessed_loss'}:
        return f'The clever mother knows her bare young by sight, the dim one because she saw its hat taken, got {known}'
    after = [_field(m, 'reason') for v, _, m in _gk_rows(window, 'comfort_lick ') if v == _gk_pa]
    if after != ['none']:
        return f'Let go, the clinging mother goes to lick her young at once, got {after}'
    if 'unrecognized' in [_field(m, 'reason') for v, _, m in _gk_rows(window, 'comfort_lick ') if v == _gk_pb]:
        return 'The dim mother that saw the hat taken still knows her young when she comes to it'
    if sorted(v for v, _, _ in _gk_rows(window, 'release ')) != sorted([_gk_pa, _gk_pb]):
        return 'Both mothers, still pleading, answer the release'
    shock = [(_field(m, 'parent_course'), _field(m, 'child_course')) for v, _, m in _gk_rows(window, 'aftershock ') if v == _gk_pa]
    # A young that lost its hat to the hand may already grieve it (the deeper feeling, one course at a time): its huddle is the same.
    if len(shock) != 1 or shock[0][0] != 'terror' or shock[0][1] not in ('terror', 'grief'):
        return f'After the lick the mother carries a fright home, the young a fright or its grief over the hat, got {shock}'
    reunions = {u: [_field(m, 'reunion') for v, _, m in _gk_rows(window, 'aftershock ') if v == u] for u in (_gk_pa, _gk_pb)}
    if reunions != {_gk_pa: ['licked'], _gk_pb: ['licked']}:
        return f'Let go, each mother reaches her young and licks it before they go home, got {reunions}'
    if not [m for v, _, m in _gk_rows(window, 'nest_huddle ') if v == _gk_pa and _field(m, 'nest') != 'none']:
        return 'The clinging mother takes her young home and huddles at her own nest'
    return None


add('grip_kin', 'meadow', '当着亲油的面用力抓孩子：哀求、舔舐与回窝紧贴', '当着亲油的面用力抓孩子',
    '四对自家魔理沙母子。近处两对各在自己的窝里，小油就在窝门口：当着母亲的面把小油拿起来捏，再摘下它的帽子（帽子在你手里从头上拿走，它一直在你手里），然后放下。'
    '怕你的母亲在一步外发抖磕头；她不够聪明看穿失饰，但亲眼看着帽子被摘下，仍认得孩子，继续求情（没看见摘帽的笨亲油才认不出，见「失饰子油：笨亲油认不出」）。'
    '黏人的母亲冲到你脚边含泪蹭脚求情，每多做一件就哭得更凶，绝不咬你。松手后母亲过去舔孩子，然后母子俩带着惊惧缩回窝里紧贴发抖好一阵。'
    '远处围栏里的两对用来对比：轻轻抱起小油再放下，信任你的母亲放心地笑着看，怕你的母亲紧绷着盯着。',
    '约 1 分钟', [
        # North row: each mother rests in her own roofed nest, her young just out before its doorway (the north side, where she steps
        # out): the hand comes to the young before her eyes. On the closed side the nest hides the young and she goes searching for it.
        # South row: two families with no nest for the gentle lift; with no home there is nowhere to fetch a set-down young to. Each has a
        # pen of its own: a mother free to stroll loses sight of her young, goes searching and has it in her mouth when the hand comes.
        # The two nests are 14 blocks apart, out of earshot of the other young's blows.
        *_call_court, *shed(-7, -4), *shed(7, -4),
        *(line for x in (-6, 6) for line in (
            box(x - 2, 0, 4, x + 2, 0, 4, 'minecraft:oak_fence[east=true,west=true]'), box(x - 2, 0, 8, x + 2, 0, 8, 'minecraft:oak_fence[east=true,west=true]'),
            box(x - 2, 0, 5, x - 2, 0, 7, 'minecraft:oak_fence[north=true,south=true]'), box(x + 2, 0, 5, x + 2, 0, 7, 'minecraft:oak_fence[north=true,south=true]'))),
        yk_on_nest('marisa', -7, -4, 'gk_pa', uuid=uid('grip_kin', 'pa'), lead=True, boldness=50, attachment=95, intelligence=80, self_control=50,
           yaw=180, extra=_CALM),
        yk('marisa', -7, -7, 'gk_ca', uuid=uid('grip_kin', 'ca'), stage='child', boldness=20, yaw=0, kin=kin_of(Mother=uid('grip_kin', 'pa')),
           extra=_CALM),
        yk_on_nest('marisa', 7, -4, 'gk_pb', uuid=uid('grip_kin', 'pb'), boldness=20, attachment=25, intelligence=50, self_control=50, yaw=180, extra=_CALM),
        yk('marisa', 7, -6, 'gk_cb', uuid=uid('grip_kin', 'cb'), stage='child', boldness=20, yaw=0, kin=kin_of(Mother=uid('grip_kin', 'pb')),
           extra=_CALM),
        yk('marisa', -6, 5, 'gk_pc', uuid=uid('grip_kin', 'pc'), boldness=50, attachment=95, intelligence=80, self_control=50, yaw=0, extra=_CALM),
        yk('marisa', -6, 7, 'gk_cc', uuid=uid('grip_kin', 'cc'), stage='child', boldness=20, yaw=180, kin=kin_of(Mother=uid('grip_kin', 'pc')),
           extra=_CALM),
        yk('marisa', 6, 5, 'gk_pd', uuid=uid('grip_kin', 'pd'), boldness=20, attachment=25, intelligence=50, self_control=50, yaw=0, extra=_CALM),
        yk('marisa', 6, 7, 'gk_cd', uuid=uid('grip_kin', 'cd'), stage='child', boldness=20, yaw=180, kin=kin_of(Mother=uid('grip_kin', 'pd')),
           extra=_CALM),
        *own('gk_pa'), *own('gk_ca'), *own('gk_pb'), *own('gk_cb'), *own('gk_pc'), *own('gk_cc'), *own('gk_pd'), *own('gk_cd'), *for_visitor(_GK_BONDS)],
    # Each nest is its mother's before the first plan: a nest still unclaimed when the scene starts sends every adult out through
    # its doorway to claim it, the young trailing out of reach and fetched home in a mouth.
    at_spawn=[home('gk_pa', -7, -4), home('gk_pb', 7, -4)],
    env=DAY, vantage=(0, -15, 0, 25),
    # Near the fearful mother's young under the front edge of her shed (7, -6), clear of the shed's front post: the grip, the hat lifted off in the hand, her kowtow, the release, the
    # lick and the huddle in her nest behind it.
    # Capture ticks run 80 ahead of the command ticks (the hold before the scene starts): the grip is near 202, the hat taken near 268
    # and the young let go near 298,
    # so that window is sampled every 2 ticks (capture with --tick-rate 2 so the frames keep up).
    capture=dict(shots=(150,), sequences=((150, 198, 10), (200, 310, 2), (320, 1250, 20)), observe=False,
                 views={'': dict(position=(7, 1.6, -11.5), look_at=(7, .5, -5.5),
                                 criteria='近机位看怕主人的笨母亲一家：小油被用力抓起悬空哭喊，帽子在手里从头上拿走、抓握不中断；母亲在一步外磕头求情、'
                                          '帽子摘下后仍继续；松手后母亲过去舔孩子，然后母子回窝紧贴发抖。')}),
    smoke=dict(ticks=1550, commands=_gk_cmds, verify=_grip_kin_check,
               expect=[r'\[kin\][^\n]*witness parent=\d+ child=\S+ act=lift reaction=calm_smile ',
                       r'\[kin\][^\n]*witness parent=\d+ child=\S+ act=grip reaction=nuzzle_plea stage=1 ',
                       r'\[kin\][^\n]*witness parent=\d+ child=\S+ act=grip reaction=kowtow stage=1 ',
                       r'\[kin\][^\n]*saw_bare parent=\d+ young=\S+ via=(?:saw|heard) cause=taken',
                       r'\[headwear\][^\n]*hat motion=HAT_REMOVE [^\n]*hold=GRIP',
                       r'\[kin\][^\n]*comfort_lick parent=\d+ child=\S+ started=true ',
                       r'\[comfort\][^\n]*mouth contact started',
                       r'\[kin\][^\n]*aftershock [^\n]*parent_course=terror child_course=(?:terror|grief) ',
                       r'\[kin\][^\n]*nest_huddle parent=', r'\[kin\][^\n]*huddle joined child='],
               forbid=[r'\[kin\][^\n]*charge shove', r'territory ram', r'reaction=charge', r'reaction=unrecognized',
                       # A mother pleading for her young answers through the plea, not with a witness flinch of her own.
                       rf'\[punishment\][^\n]*uuid={_gk_pa} [^\n]*witness victim={_gk_ca} ',
                       rf'\[punishment\][^\n]*uuid={_gk_pb} [^\n]*witness victim={_gk_cb} ']))

_GKW_GRIP, _GKW_LET_GO, _GKW_STROKE, _GKW_MATE = 110, 1300, 1180, 2300
_gkw_cmds = [(1, 'yukkuri scenario tool_operator enter'),
             # The stranger stands in front of the family so a silent lift happens before their eyes, not behind the mother's back.
             (2, f'execute at {sel("gkw_child")} positioned ~ ~ ~2 run yukkuri scenario tool_operator move'),
             (60, f'yukkuri scenario care_click {sel("gkw_child")} stranger_lift'),
             # Squeezed for a moment and flicked, then only held on to for a minute, stroked twice near the end.
             (_GKW_GRIP, f'yukkuri scenario care_click {sel("gkw_child")} hand_squeeze'), (_GKW_GRIP + 30, f'yukkuri scenario care_click {sel("gkw_child")} hand_ease'),
             (_GKW_GRIP + 70, f'yukkuri scenario care_click {sel("gkw_child")} stranger_flick'),
             (_GKW_STROKE, f'yukkuri scenario care_click {sel("gkw_child")} hand_stroke'),
             (_GKW_STROKE + 30, f'yukkuri scenario care_click {sel("gkw_child")} hand_stroke'),
             (_GKW_LET_GO, f'yukkuri scenario care_click {sel("gkw_child")} hand_end'),
             # Once they have calmed down together, the mother herself is taken up: her mate watches that hand.
             (_GKW_MATE - 1, f'execute at {sel("gkw_parent")} run tp {sel("gkw_father")} ~-2 ~ ~ facing entity {sel("gkw_parent")} eyes'),
             (_GKW_MATE, f'execute at {sel("gkw_parent")} positioned ~2 ~ ~ run yukkuri scenario tool_operator move'),
             (_GKW_MATE + 1, f'yukkuri scenario care_click {sel("gkw_parent")} stranger_lift'),
             (_GKW_MATE + 500, f'yukkuri scenario care_click {sel("gkw_parent")} hand_end'),
             (_GKW_MATE + 600, 'yukkuri scenario tool_operator leave')]


def _grip_kin_wild_check(window):
    pa, dad, sis, child = (_uuid_text('grip_kin_wild', n) for n in ('parent', 'father', 'sister', 'child'))
    def acts_of(who, young):
        return [(t, _field(m, 'act'), _field(m, 'reaction'), _field(m, 'stage')) for v, t, m in _gk_rows(window, 'witness ')
                if v == who and _field(m, 'child') == young]
    def steps(who):
        return [_field(m, 'step') for v, _, m in _gk_rows(window, 'held step ') if v == who and _field(m, 'child') == child]
    acts = acts_of(pa, child)
    if [a[1] for a in acts[:1]] != ['lift']:
        return f'The mother answers the lift already, got {acts}'
    seen = [a[1:] for a in acts[1:]]
    if seen != [('grip', 'charge', '1'), ('flick', 'charge', '2')]:
        return f'The bold stray mother charges the stranger squeezing her young and her anger rises a stage per act, got {seen}'
    for name, who in (('father', dad), ('sister', sis)):
        if not acts_of(who, child):
            return f'The {name} of the held young answers too, got nothing'
        if not steps(who):
            return f'The {name} does not stay at its first answer while the hand holds on, got {acts_of(who, child)}'
    if 'ram' in steps(dad) + steps(sis):
        return f'The timid father and the little sister never ram, got {steps(dad)} {steps(sis)}'
    if 'weep' not in steps(pa):
        return f'The mother who has spent herself on the stranger ends up weeping beside it, got {steps(pa)}'
    held = [_field(m, 'step') for v, _, m in _dc_rows(window, 'interaction', 'held step ') if v == child]
    if not held:
        return 'The held young itself moves on from its first answer'
    let_go = [t for v, t, m in _gk_rows(window, 'release ') if v == pa]
    if len(let_go) != 1 or let_go[0] - acts[1][0] < _GKW_LET_GO - _GKW_GRIP - 20:
        return f'However long the hand holds on, she is still at it when it opens, got release={let_go} after {acts}'
    if not [m for v, _, m in _gk_rows(window, 'comfort_lick ') if v == pa and _field(m, 'started') == 'true']:
        return 'Let go, the stray mother licks her young'
    if not [m for v, _, m in _gk_rows(window, 'nest_huddle ') if v == pa]:
        return 'Mother and young huddle together afterwards (where they are: a stray has no nest)'
    if not acts_of(dad, pa):
        return 'Her mate answers when the mother herself is lifted'
    return None


add('grip_kin_wild', 'meadow', '当着一家人的面一直拿着孩子：撞、骂、求、挪近、守着哭', '当着一家人的面拿着孩子不放',
    '一家流浪灵梦：胆大的亲油、胆小的另一位亲油、小姐姐和小油。你把小油拿起来捏一下、弹它额头，然后一直不放：胆大的怒骂着冲过来撞你，撞累了守在脚边哭；'
    '胆小的先不敢靠近，担心越来越重才一点点挪过来、哀求；小姐姐也按自己的胆量反应，小油自己从喊放开到喊家里人、最后没了力气。轻点左键摸它，大家会缓一些；放下后亲油过去舔它。'
    '等它们缓过来，再拿起胆大的亲油：它的伴侣同样担心。',
    '约 3 分钟', [
        *_call_court,
        yk('reimu', 0, 0, 'gkw_parent', uuid=uid('grip_kin_wild', 'parent'), lead=True, boldness=95, attachment=80, intelligence=80, yaw=0,
           kin=kin_of(Partner=uid('grip_kin_wild', 'father')), extra=_CALM),
        yk('reimu', -3, 1, 'gkw_father', uuid=uid('grip_kin_wild', 'father'), boldness=20, attachment=85, intelligence=60, yaw=270,
           kin=kin_of(Partner=uid('grip_kin_wild', 'parent')), extra=_CALM),
        yk('reimu', 0, 2, 'gkw_child', uuid=uid('grip_kin_wild', 'child'), stage='child', boldness=20, yaw=0,
           kin=kin_of(Mother=uid('grip_kin_wild', 'parent'), Father=uid('grip_kin_wild', 'father')), extra=_CALM),
        yk('reimu', 2, 2, 'gkw_sister', uuid=uid('grip_kin_wild', 'sister'), stage='child', boldness=55, attachment=80, yaw=90,
           kin=kin_of(Mother=uid('grip_kin_wild', 'parent'), Father=uid('grip_kin_wild', 'father')), extra=_CALM)],
    env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=3000, commands=_gkw_cmds, verify=_grip_kin_wild_check,
               expect=[r'\[kin\][^\n]*witness parent=\d+ child=\S+ act=grip reaction=charge stage=1 ',
                       r'\[home-claim\][^\n]*territory ram target=\S+ damage=(?:0(?:\.0)?|0\.5)',
                       r'\[kin\][^\n]*held step parent=', r'\[interaction\][^\n]*held step holder=',
                       r'\[kin\][^\n]*comfort_lick parent=\d+ child=\S+ started=true ',
                       r'\[kin\][^\n]*aftershock ', r'\[kin\][^\n]*nest_huddle parent='],
               forbid=[r'\[kin\][^\n]*charge shove', r'reaction=(?:nuzzle_plea|kowtow)']))

# ====================================================================================================== a cowed parent comforted by its young
# social/WoundComfort (the young as licker) + family/KinComfort: after the owner scolds a parent, takes its hat or sends it to its nest, its
# own young that sees it comes by its own numbers (clinging, nerve, growth; a parent's dread of the owner and a harder blow draw it sooner),
# presses its face to it, and the embrace runs the parent's course faster by how close the pair is (EmotionCourse.tick). Two more families:
# one whose young is moved behind a screen, out of sight of its parent, before its hesitation ends (it goes to where it last saw her, then comforts her), and one scolded
# again while its young is pressed to it (the embrace breaks, it cries again, the young comes back).
_KC = {n: _uuid_text('kin_comfort', n) for n in
       ('pa', 'pb', 'pc', 'pd', 'pe', 'pg', 'pw', 'ps', 'ca', 'cb', 'cd', 'ce', 'cg', 'cw', 'cs')}
_KC_PARENT = dict(boldness=50, attachment=80, intelligence=60, self_control=50, extra=_CALM)
_kc_cmds = [(1, 'yukkuri scenario tool_operator enter'),
            *_owner_assign('kc_pa', 'kc_ca', 'kc_pb', 'kc_cb', 'kc_pc', 'kc_pd', 'kc_cd', 'kc_pe', 'kc_ce', 'kc_pg', 'kc_cg', 'kc_pw', 'kc_cw',
                           'kc_ps', 'kc_cs'),
            # One scold at each parent in turn (the owner steps up first, then back to the middle of the court): the same blow at the
            # eager family, the family whose young does not cling, the family with no young (the control) and the timid-but-clinging one.
            (59, f'yukkuri scenario owner_at {sel("kc_pa")} watch'), (60, f'yukkuri scenario care_click {sel("kc_pa")} cold'), (80, _owner_to(0, 0)),
            (119, f'yukkuri scenario owner_at {sel("kc_pb")} watch'), (120, f'yukkuri scenario care_click {sel("kc_pb")} cold'), (140, _owner_to(0, 0)),
            (179, f'yukkuri scenario owner_at {sel("kc_pc")} watch'), (180, f'yukkuri scenario care_click {sel("kc_pc")} cold'), (200, _owner_to(0, 0)),
            # The hat taken from the fourth parent; the fifth is scolded and sent to her nest.
            (239, f'yukkuri scenario owner_at {sel("kc_pd")} watch'), (240, f'yukkuri scenario care_click {sel("kc_pd")} take_accessory'),
            (260, _owner_to(0, 0)),
            (299, f'yukkuri scenario owner_at {sel("kc_pe")} watch'), (300, f'yukkuri scenario care_click {sel("kc_pe")} cold'),
            (330, f'yukkuri scenario care_click {sel("kc_pe")} cmd_nest'), (350, _owner_to(0, 0)),
            (419, f'yukkuri scenario owner_at {sel("kc_pg")} watch'), (420, f'yukkuri scenario care_click {sel("kc_pg")} cold'), (440, _owner_to(0, 0)),
            # The sixth parent is scolded and, once its slow young has seen it, the young is put beyond the screen to its south: it cannot see its
            # parent from there. Both are held on their spots up to the scold (a held body is taken for a frightened one and not gone to), and the
            # parent, cowed, then stays by itself.
            (2, f'yukkuri scenario hold {sel("kc_pw")} on'), (2, f'yukkuri scenario hold {sel("kc_cw")} on'),
            (476, f'yukkuri scenario hold {sel("kc_pw")} off'), (476, f'yukkuri scenario hold {sel("kc_cw")} off'),
            (479, f'yukkuri scenario owner_at {sel("kc_pw")} watch'), (480, f'yukkuri scenario care_click {sel("kc_pw")} cold'), (500, _owner_to(0, 0)),
            # Its wait runs out after some 500 ticks; a young that follows its parent about would be back beside her long before, so both are held
            # where they are until then.
            (600, f'yukkuri scenario hold {sel("kc_pw")} on'), (600, f'yukkuri scenario hold {sel("kc_cw")} on'),
            (630, f'tp {sel("kc_cw")} ~0 ~ ~-2'),
            (1080, f'yukkuri scenario hold {sel("kc_cw")} off'),
            # The parent stays until her young is back, or she would set out herself to look for it and carry it home first.
            (1250, f'yukkuri scenario hold {sel("kc_pw")} off'),
            # The seventh is scolded, then scolded again (below) when its young has held it for a while: its tears then give way to a teary smile (rung 2).
            (559, f'yukkuri scenario owner_at {sel("kc_ps")} watch'), (560, f'yukkuri scenario care_click {sel("kc_ps")} cold'), (580, _owner_to(0, 0)),
            (600, 'scoreboard players set #kc_held museum 0'),
            (3100, 'yukkuri scenario tool_operator leave')]
for _tick in range(610, 2400, 10):
    _kc_cmds += [
        (_tick, f'execute if score #kc_held museum matches 0 if data entity {sel("kc_ps")} YukkuriMind.Feeling{{Rung:2}} run scoreboard players set #kc_held museum 1'),
        (_tick + 1, f'execute if score #kc_held museum matches 1 run yukkuri scenario owner_at {sel("kc_ps")} watch'),
        (_tick + 2, f'execute if score #kc_held museum matches 1 run yukkuri scenario care_click {sel("kc_ps")} cold'),
        (_tick + 2, f'execute if score #kc_held museum matches 3 run {_owner_to(0, 0)}'),
        (_tick + 3, 'execute if score #kc_held museum matches 1..3 run scoreboard players add #kc_held museum 1')]
_kc_cmds.sort(key=lambda command: command[0])


def _kc_lines(window, category, prefix, who):
    return [(t, m) for u, t, m in _dc_rows(window, category, prefix) if u == _KC[who]]


def _kc_course(window, parent):
    """The scold's course of one parent: (its length, the ticks it really lasted); None while it has not ended in the window."""
    first = _kc_lines(window, 'course', 'disciplined beat=1 ', parent)
    ended = [t for t, _ in _kc_lines(window, 'emotion', 'course ended kind=', parent)]
    if not first or not [t for t in ended if t > first[0][0]]:
        return None
    return int(_field(first[0][1], 'length')), [t for t in ended if t > first[0][0]][0] - first[0][0]


def _kc_hidden_and_rescolded(window):
    seek = _kc_lines(window, 'kin', 'comfort seek child=', 'cw')
    found = _kc_lines(window, 'kin', 'comfort seek found ', 'cw')
    pressed = _kc_lines(window, 'kin', 'embrace ', 'cw')
    if not (seek and found and pressed and seek[0][0] < found[0][0] <= pressed[0][0]):
        return f'The young of the walled-off parent goes to where it last saw her, finds her and presses to her, got {seek} / {found} / {pressed}'
    broken = [(t, m) for t, m in _kc_lines(window, 'comfort', 'interrupted; ', 'cs') if ' condition=scolded ' in m]
    pressed = _kc_lines(window, 'kin', 'embrace ', 'cs')
    if not (broken and len(pressed) >= 2 and pressed[0][0] < broken[0][0] < pressed[-1][0]):
        return f'A new scold breaks the embrace and the young comes back later, got embraces={pressed} broken={broken}'
    return None


def _kin_comfort_check(window):
    lost = _kc_hidden_and_rescolded(window)
    if lost:
        return lost
    pairs = {'pa': 'ca', 'pb': 'cb', 'pd': 'cd', 'pe': 'ce', 'pg': 'cg'}
    comes = {}
    for parent, child in pairs.items():
        notice = _kc_lines(window, 'kin', 'comfort notice ', child)
        if not notice:
            return f'The young of {parent} must notice its cowed parent, got none'
        comes[parent] = _field(notice[0][1], 'delay')
        # A notice read again after a long gap (the young lost sight of her) reads the same numbers; only its growth drifts a tick or two.
        delays = {_field(m, 'delay') for _, m in notice}
        if delays != {'never'} and ('never' in delays or max(map(int, delays)) - min(map(int, delays)) > 5):
            return f'The young of {parent} must read the same delay from the same numbers, got {notice}'
    if comes['pb'] != 'never':
        return f'A young that does not cling never comes to its parent, got delay={comes["pb"]}'
    # A parent it lost on the way and found again it embraces like any young: that is no comforting, though it shortens her course too.
    refound = any(' cause=reunited ' in m for _, m in _kc_lines(window, 'comfort', 'approach started; ', 'cb'))
    embraced = _kc_lines(window, 'kin', 'embrace ', 'cb') or _kc_lines(window, 'course', 'eased_by_kin ', 'pb')
    if _kc_lines(window, 'kin', 'comfort approach ', 'cb') or embraced and not refound:
        return 'The young that does not cling came to its parent all the same'
    if any(not comes[p].isdigit() for p in ('pa', 'pd', 'pe', 'pg')):
        return f'The clinging young all come, by their own delay, got {comes}'
    if not int(comes['pa']) < int(comes['pg']):
        return f'The bold clinging young comes sooner than the timid clinging one, got A={comes["pa"]} G={comes["pg"]}'
    eased, sides = {}, {}
    for parent, child in pairs.items():
        if parent == 'pb':
            continue
        approach = _kc_lines(window, 'kin', 'comfort approach ', child)
        embrace = _kc_lines(window, 'kin', 'embrace ', child)
        shown = _kc_lines(window, 'course', 'eased_by_kin ', parent)
        # The nest family and the timid young may honestly not make it (the parent busy at her nest, the young carried off or too
        # late): then the young names why it held back. The eager families of the comparison must come.
        late = parent in ('pe', 'pg')
        if late and not approach:
            if not _kc_lines(window, 'kin', 'comfort held back ', child):
                return f'The young of {parent} neither came nor said why it held back'
            continue
        if not approach or not embrace or not shown:
            return f'The young of {parent} comes, presses to its parent and the course is eased, got {approach} / {embrace} / {shown}'
        if approach[0][0] > embrace[0][0] or sum(int(_field(m, 'gained')) for _, m in shown) < (1 if late else 200):
            return f'The embrace of {parent} must follow the approach and ease the course (by at least 200 ticks unless late), got {shown}'
        eased[parent] = sum(int(_field(m, 'gained')) for _, m in shown)
        # She waits for the one that comes to her: it goes round her to her side instead of making her dodge it. Counted from the last time
        # it set out; a step begun on that very tick is broken off on the next, so only what goes on after it is a dodge.
        set_out = max((t for t, _ in approach if t <= embrace[0][0]), default=approach[0][0])
        dodged = [(t, m) for step in ('action=give_way ', 'action=give_way_done ') for t, m in _kc_lines(window, 'move', step, parent)
                  if _field(m, 'walker') == _KC[child] and set_out < t <= embrace[0][0]]
        if dodged:
            return f'{parent} must keep her place while her young comes to her, got {dodged}'
        if not late:
            sides[parent] = _field(embrace[0][1], 'side')
    # On open ground the eager families meet side by side, where she can gather it in. One of them may find both her sides stood about by
    # other bodies and lick her from the front.
    if all(side == 'front' for side in sides.values()):
        return f'The eager young must press to their parents\' sides, got {sides}'
    if not _rows(window, 'given kind=NEST'):
        return 'The fifth parent must be sent to her nest'
    control, bare, held = _kc_course(window, 'pc'), _kc_course(window, 'pb'), _kc_course(window, 'pa')
    if control is None or bare is None or held is None:
        return f'The scold courses of the control, the unembraced and the embraced parent must all end in the window, got {control} / {bare} / {held}'
    # The same scold at the same character: left alone a course lasts its length (1.0); the embrace shortens it by what it gained.
    ratios = {name: round(real / length, 2) for name, (length, real) in (('control', control), ('unembraced', bare), ('embraced', held))}
    if ratios['control'] < .95 or ratios['unembraced'] < .95 and not refound or ratios['embraced'] > ratios['control'] - .1:
        return f'The parent held by her young gets over the scold sooner than the control with no young, got {ratios} gained={eased}'
    return None


add('kin_comfort', 'meadow', '受罚后的亲子相依：幼体贴过来安慰低落的亲油', '受罚后的亲子相依安慰',
    '八家自家魔理沙。训斥一位妈妈，她垂着头发抖；看得见她的自家孩子按自己的性格决定要不要过来：黏人又胆大的很快贴过来，胆小但黏人的拖很久才敢过来，不黏人的干脆不过来。'
    '孩子贴到身侧，妈妈歪身靠过来，用辫子把它拢在脸边，两只一起缓缓呼吸，再轻轻松开，之后妈妈不再哭，平复得比没有孩子的那位快得多。看不见妈妈的孩子会去最后看见她的地方找，找到了照样贴过去，找不到就含着泪放弃；'
    '贴着的时候妈妈又挨骂，两只分开、妈妈重新哭起来，过一会儿孩子再过来。',
    '约 2 分半', [
        *_call_court, *shed(-7, 8),
        yk('marisa', -7, -9, 'kc_pa', uuid=uid('kin_comfort', 'pa'), lead=True, yaw=180, **_KC_PARENT),
        yk('marisa', -7, -7, 'kc_ca', uuid=uid('kin_comfort', 'ca'), stage='child', boldness=60, attachment=95, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'pa')), extra=_CALM),
        yk('marisa', 7, -9, 'kc_pb', uuid=uid('kin_comfort', 'pb'), yaw=180, **_KC_PARENT),
        yk('marisa', 7, -7, 'kc_cb', uuid=uid('kin_comfort', 'cb'), stage='child', boldness=20, attachment=25, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'pb')), extra=_CALM),
        yk('marisa', -7, -2, 'kc_pc', uuid=uid('kin_comfort', 'pc'), yaw=180, **_KC_PARENT),
        yk('marisa', 7, -2, 'kc_pd', uuid=uid('kin_comfort', 'pd'), yaw=180, **_KC_PARENT),
        yk('marisa', 7, 0, 'kc_cd', uuid=uid('kin_comfort', 'cd'), stage='child', boldness=60, attachment=95, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'pd')), extra=_CALM),
        yk_on_nest('marisa', -7, 8, 'kc_pe', uuid=uid('kin_comfort', 'pe'), yaw=180, **_KC_PARENT),
        yk('marisa', -7, 6, 'kc_ce', uuid=uid('kin_comfort', 'ce'), stage='child', boldness=60, attachment=95, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'pe')), extra=_CALM),
        yk('marisa', 7, 7, 'kc_pg', uuid=uid('kin_comfort', 'pg'), yaw=180, **_KC_PARENT),
        yk('marisa', 7, 9, 'kc_cg', uuid=uid('kin_comfort', 'cg'), stage='child', boldness=15, attachment=90, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'pg')), extra=_CALM),
        box(-2, 0, -5, 2, 1, -5, 'minecraft:oak_planks'),
        yk('marisa', 0, -9, 'kc_pw', uuid=uid('kin_comfort', 'pw'), yaw=180, **_KC_PARENT),
        yk('marisa', 0, -7, 'kc_cw', uuid=uid('kin_comfort', 'cw'), stage='child', boldness=15, attachment=90, intelligence=80, yaw=180,
           kin=kin_of(Mother=uid('kin_comfort', 'pw')), extra=_CALM),
        yk('marisa', 0, 7, 'kc_ps', uuid=uid('kin_comfort', 'ps'), yaw=180, **_KC_PARENT),
        yk('marisa', 0, 9, 'kc_cs', uuid=uid('kin_comfort', 'cs'), stage='child', boldness=60, attachment=95, intelligence=80, yaw=0,
           kin=kin_of(Mother=uid('kin_comfort', 'ps')), extra=_CALM),
        *(c for n in ('kc_pa', 'kc_ca', 'kc_pb', 'kc_cb', 'kc_pc', 'kc_pd', 'kc_cd', 'kc_pe', 'kc_ce', 'kc_pg', 'kc_cg', 'kc_pw', 'kc_cw',
                      'kc_ps', 'kc_cs') for c in own(n))],
    at_spawn=[home('kc_pe', -7, 8)],
    env=DAY, vantage=(0, -17, 0, 22),
    # Near the eager family's pair: the scold, the parent drooping, the young coming over and pressing to her. Capture ticks run 80 ahead of
    # the command ticks: the scold is near 140; the young comes within about 300 ticks of it.
    capture=dict(shots=(150,), sequences=((140, 200, 10), (200, 700, 20)), observe=False,
                 views={'': dict(position=(-3.8, 1.5, -9.5), look_at=(-7, .5, -8),
                                 criteria='近机位看左上角这一家：主人训斥亲油后她垂着头发抖，不远处的小油看见后走到她身侧贴上，亲油用辫子把它拢在脸边。')}),
    smoke=dict(ticks=3200, commands=_kc_cmds, verify=_kin_comfort_check,
               expect=[r'\[kin\][^\n]*comfort notice child=\d+ parent=\d+ eager=\S+ delay=\d+ ',
                       r'\[kin\][^\n]*comfort notice child=\d+ parent=\d+ eager=\S+ delay=never ',
                       r'\[kin\][^\n]*comfort approach child=\d+ parent=\d+ waited=\d+ ',
                       r'\[kin\][^\n]*embrace child=\d+ parent=\d+ warmth=\S+ rate=[345] ',
                       r'\[course\][^\n]*eased_by_kin parent=\d+ child=\d+ contact=\d+ gained=\d+ len=\d+ ',
                       r'\[comfort\][^\n]*mouth contact started'],
               forbid=[]))

_fol_steady, _fol_lured = (_uuid_text('pet_call_follow', n) for n in ('steady', 'lured'))
_fol_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('fol_lured', 'fol_steady'),
             (20, _owner_to(0, 0)),
             (30, f'yukkuri scenario care_click {sel("fol_steady")} cmd_follow'), (31, f'yukkuri scenario care_click {sel("fol_lured")} cmd_follow'),
             # The owner calls the lured one again and again: whichever moment the apple took its mind, the next call brings it back.
             *((t, f'yukkuri scenario care_click {sel("fol_lured")} cmd_follow') for t in range(140, 460, 60)),
             # The wheel marks the running command; the use button on the pet ends it.
             (490, f'yukkuri scenario wheel_open {sel("fol_lured")}'),
             (500, f'yukkuri scenario care_click {sel("fol_lured")} hand_end'),
             (520, _owner_to(0, -9)),
             (900, _owner_to(0, -30)),
             (1000, 'yukkuri scenario tool_operator leave')]


def _follow_check(window):
    given = {u for u, _, _ in _rows(window, 'given kind=FOLLOW')}
    if given != {_fol_steady, _fol_lured}:
        return f'Both pets must be told to follow, got {sorted(given)}'
    lured = [(t, m) for u, t, m in _rows(window, 'follow distracted') if u == _fol_lured]
    snapped = [(t, _field(m, 'by')) for u, t, m in _rows(window, 'follow snapped_back') if u == _fol_lured]
    if not lured or not any(by == 'recall' for _, by in snapped):
        return f'The loose, unruly pet must be led off by the apple and brought back by the next call, got distracted={lured} snapped={snapped}'
    if any(u == _fol_steady for u, _, _ in _rows(window, 'follow distracted')):
        return 'The steady pet was led off by the apple although its obedience and self control leave no chance'
    steady = [(t, _field(m, 'trailing')) for u, t, m in _rows(window, 'follow trailing') if u == _fol_steady]
    if not any(flag == 'true' and t >= 520 for t, flag in steady) or not any(flag == 'false' and t > 520 for t, flag in steady):
        return f'The steady pet must fall in behind the owner who walked off and then settle at its heel, got {steady}'
    free = _ended(window, 'FOLLOW', _fol_lured)
    lost = _ended(window, 'FOLLOW', _fol_steady)
    if not free or _field(free[1], 'reason') != 'released' or not lost or _field(lost[1], 'reason') != 'lost_owner':
        return f'The called-off follower ends released and the one left 30 blocks behind ends having lost its owner, got {free} / {lost}'
    return None


add('pet_call_follow', 'town', '无绳跟随：被苹果勾走，喊一声回来', '无绳跟随：被苹果勾走，喊一声回来',
    '互动轮盘「指挥」里选「跟着我」，不用拴绳：听话又自制的那只在你身后紧跟，路过苹果也不动心；贪玩不听话的那只会被路边的苹果勾住，站着盯着不走，你再喊一声它就慌忙追上；'
    '空手对准它按右键就不跟了；你走到 30 格外，跟着的那只就跟丢了，指令自动结束。',
    '约 1 分钟', [
        *_call_court, item('minecraft:apple', 1, -3, 1, 'lure'),
        yk('reimu', 0, 3, 'fol_steady', uuid=uid('pet_call_follow', 'steady'), lead=True, self_control=100, attachment=70, boldness=50, extra=_CALM),
        yk('reimu', -5, 3, 'fol_lured', uuid=uid('pet_call_follow', 'lured'), self_control=0, boldness=100, attachment=50, friendliness=70, extra=_CALM),
        *own('fol_steady'), *own('fol_lured')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=1060, commands=_fol_cmds, verify=_follow_check,
               expect=[r'\[command\][^\n]*follow distracted', r'\[command\][^\n]*follow snapped_back by=recall',
                       r'\[command\][^\n]*ended kind=FOLLOW reason=lost_owner', r'\[command\][^\n]*ended kind=FOLLOW reason=released',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|DISTANT) [^\n]*running=cmd_follow\b'],
               forbid=[r'\[command\][^\n]*ended kind=FOLLOW reason=(?:danger|need|unanswered|asleep|busy)']))

_stay_fidget, _stay_steady = (_uuid_text('pet_call_stay', n) for n in ('fidget', 'steady'))
_stay_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('stay_steady', 'stay_fidget'),
              (20, _owner_to(-4, 0)),
              (30, f'yukkuri scenario care_click {sel("stay_fidget")} cmd_stay'), (31, f'yukkuri scenario care_click {sel("stay_steady")} cmd_stay'),
              (60, _owner_to(-4, -27)),
              (1490, _owner_to(4, 0)),
              (1495, f'yukkuri scenario wheel_open {sel("stay_steady")}'),
              (1500, f'yukkuri scenario care_click {sel("stay_steady")} hand_end'),
              (2500, 'yukkuri scenario tool_operator leave')]


def _stay_check(window):
    held = {u: m for u, _, m in _rows(window, 'stay held')}
    if _stay_fidget not in held or _stay_steady not in held or float(_field(held[_stay_steady], 'drift')) > 2.5:
        return f'The steady pet keeps to its spot (drift within 2.5 blocks), got {held}'
    if _field(held[_stay_fidget], 'restless') != 'true':
        return f'A pet with no self control is restless, got {held[_stay_fidget]}'
    if _field(held[_stay_steady], 'restless') != 'false' or _field(held[_stay_steady], 'fidgeted') != 'false':
        return f'A pet with full self control holds the whole stay without a fidget, got {held[_stay_steady]}'
    fidget, steady = _ended(window, 'STAY', _stay_fidget), _ended(window, 'STAY', _stay_steady)
    if not fidget or _field(fidget[1], 'reason') not in ('strayed', 'deadline'):
        return f'The restless untaught pet leaves its spot once its owner is gone, or its stay runs out by itself, got {fidget}'
    if not steady or _field(steady[1], 'reason') != 'released':
        return f'The steady pet stays until the owner says it may move, got {steady}'
    return None


add('pet_call_stay', 'town', '待在原地：坐不住的先溜号', '待在原地：坐不住的先溜号',
    '互动轮盘「指挥」里对两只宠物选「待在这儿」，你走出 30 格外：自制力满的那只一直待着，不动不看别处；一点自制力都没有、又没教过等待的那只多半待不住，过几秒就追着你跑或自己溜走，偶尔硬撑着东张西望。你回来空手对准它按右键，它就可以动了。',
    '约 2 分钟', [
        *_call_court,
        yk('reimu', -4, 3, 'stay_fidget', uuid=uid('pet_call_stay', 'fidget'), lead=True, self_control=0, boldness=100, attachment=40, extra=_CALM),
        yk('reimu', 4, 3, 'stay_steady', uuid=uid('pet_call_stay', 'steady'), self_control=100, skills={'wait': 9}, boldness=50, attachment=70, extra=_CALM),
        *own('stay_fidget'), *own('stay_steady')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=2560, commands=_stay_cmds, verify=_stay_check,
               expect=[r'\[command\][^\n]*stay held', r'\[command\][^\n]*ended kind=STAY reason=(?:strayed|deadline)', r'\[command\][^\n]*ended kind=STAY reason=released',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|DISTANT) [^\n]*running=cmd_stay\b'],
               forbid=[r'\[command\][^\n]*ended kind=STAY reason=(?:danger|need|unanswered|asleep|busy|lost_owner)']))

# ====================================================================================================== tidying up for the owner (badge three)
def _lying(item_id, count, x, z, name):
    """A thing that has lain here long enough to be forgotten."""
    return item(item_id, count, x, z, name).replace('PickupDelay:0s,', 'PickupDelay:0s,Age:400s,')


_tidy_pupil = _uuid_text('pet_tidy_teach', 'pupil')
_tidy_teach_cmds = [
    (1, 'yukkuri scenario tool_operator enter'), *_owner_assign('tidy_pupil'),
    # Each round the owner comes up to it: the thing, then the barrel; a sweet for putting it in.
    *((start + t, line) for start, at in ((40, (-2.5, .1, 4.5)), (700, (-1.5, .1, 6.5)), (1360, (-3.5, .1, 7.5))) for t, line in (
        (-12, f'yukkuri scenario owner_at {sel("tidy_pupil")} watch'),
        (0, f'yukkuri scenario care_click {sel("tidy_pupil")} cmd_point'),
        (6, _finger(*at)),
        (180, _finger(3.5, .5, 5.0)),
        *((offset, f'yukkuri scenario care_click {sel("tidy_pupil")} owner_sweet_candy') for offset in range(345, 560, 50)),
        (580, f'yukkuri scenario care_click {sel("tidy_pupil")} hand_end'),
        (600, f'yukkuri scenario care_click {sel("tidy_pupil")} hand_end'))),
    (2700, 'yukkuri scenario tool_operator leave')]


def _tidy_rows(window, pet, prefix):
    return re.findall(rf'\[tidy\] [^\n]*?uuid={pet} t=\d+ [^\n]*?({re.escape(prefix)}[^\n]*)', window)


def _tidy_teach_check(window):
    if not _tidy_rows(window, _tidy_pupil, 'picked up '):
        return 'The pet takes the thing the finger rests on into its mouth'
    if not _tidy_rows(window, _tidy_pupil, 'learned box='):
        return 'It keeps in mind the barrel it was shown'
    if not re.search(rf'\[skill\][^\n]*uuid={_tidy_pupil} [^\n]*practice ability=TIDYING source=feedback', window):
        return 'Praise or a sweet for it teaches tidying'
    return None


add('pet_tidy_teach', 'meadow', '教它收拾：先指东西，再指木桶', '教它收拾：先指东西，再指木桶',
    '会看手势的灵梦：轮盘「指那边」先指地上的圆石，它叼起来望着你；再指木桶，它送过去放进桶里（没弄懂的放在桶边）。放进去后四秒内夸它或给甜食，两三次就学会，之后院里剩下的东西它自己去收拾。',
    '约 2 分钟', [
        *_call_court, block(3, 0, 5, 'minecraft:barrel[facing=up]'),
        yk('reimu', 0, 3, 'tidy_pupil', uuid=uid('pet_tidy_teach', 'pupil'), lead=True, intelligence=85, self_control=95, boldness=45, attachment=85,
           skills={'read_hand': 9}, extra=_CALM), *own('tidy_pupil'),
        item('minecraft:cobblestone', 5, -3, 4, 'tidy_a', lasting=True), item('minecraft:stick', 3, -2, 6, 'tidy_b', lasting=True),
        item('minecraft:oak_log', 4, -4, 7, 'tidy_c', lasting=True),
        _lying('minecraft:feather', 4, 1, 7, 'tidy_d')], env=DAY, vantage=(0, 8, 180, 20), give=['mcyukkuri:sweet_candy 8'],
    smoke=dict(ticks=2720, commands=_tidy_teach_cmds, verify=_tidy_teach_check,
               expect=[r'\[command\][^\n]*point settled [^\n]*thing=minecraft:', r'\[command\][^\n]*point settled [^\n]*box=-?\d',
                       r'\[tidy\][^\n]*put in box='],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled']))

_TIDY_YARD = {name: _uuid_text('pet_tidy_yard', name) for name in ('clever', 'dull', 'greedy')}


def _tidy_pen(x, seeds, things):
    return [*(block(x + dx, 0, -4, 'minecraft:chest[facing=south]') for dx in seeds),
            *(f'item replace block ~{x + dx} ~ ~-4 container.0 with {what} 4' for dx, what in seeds.items()),
            *(_lying(what, count, x + dx, dz, f'tidy_yard_{x}_{i}'.replace('-', 'm')) for i, (what, count, dx, dz) in enumerate(things))]


def _tidy_yard_check(window):
    clever, dull, greedy = (_TIDY_YARD[name] for name in ('clever', 'dull', 'greedy'))
    put = _tidy_rows(window, clever, 'put in ')
    if len(put) < 2:
        return f'The clever one puts its things into the chests by itself, got {put}'
    if not _tidy_rows(window, dull, 'laid beside ') and not _tidy_rows(window, dull, 'put in '):
        return 'The dull one tidies too, in its own way'
    if not _tidy_rows(window, greedy, 'ate ') and not re.search(rf'\[rules\][^\n]*uuid={greedy} [^\n]*breach rule=no_eating_unasked', window):
        return 'The greedy one eats what it was to put away, out of its mouth or off the floor'
    return None


add('pet_tidy_yard', 'meadow', '自己收拾院子：聪明的分箱，笨的乱放，贪吃的偷吃', '自己收拾院子：三只各有各的收拾法',
    '三间院子，各住一只学会收拾的灵梦，两只箱子一只装石头、一只装木头。左边聪明的把石头和木头分开放；中间笨的常放错箱子或放在箱子旁边；右边贪吃的被立了「不准擅自吃东西」，叼着苹果走几步就吃掉了。',
    '约 1 分钟', [
        *_call_court, *(box(x, 0, -6, x, 2, 7, 'minecraft:stone_bricks') for x in (-10, -4, 4, 10)),
        *(box(-10, 0, z, 10, 2, z, 'minecraft:stone_bricks') for z in (-6, 7)),
        *_tidy_pen(-7, {-2: 'minecraft:stone', 2: 'minecraft:oak_log'}, [('minecraft:birch_log', 3, -2, 1), ('minecraft:stone', 6, 2, 2)]),
        *_tidy_pen(0, {-2: 'minecraft:stone', 2: 'minecraft:oak_log'}, [('minecraft:birch_log', 3, -2, 1), ('minecraft:stone', 6, 2, 2)]),
        *_tidy_pen(7, {0: 'minecraft:apple'}, [('minecraft:apple', 1, dx, dz) for dx, dz in ((-2, 1), (2, 2), (-1, 4), (1, 5))]),
        yk('reimu', -7, 3, 'tidy_clever', uuid=uid('pet_tidy_yard', 'clever'), label='聪明的', lead=True, intelligence=95, self_control=95,
           attachment=85, skills={'tidying': 9}, extra=_CALM), *own('tidy_clever'),
        yk('reimu', 0, 3, 'tidy_dull', uuid=uid('pet_tidy_yard', 'dull'), label='笨的', intelligence=24, self_control=90, attachment=85,
           skills={'tidying': 9}, extra=_CALM), *own('tidy_dull'),
        yk('reimu', 7, 3, 'tidy_greedy', uuid=uid('pet_tidy_yard', 'greedy'), label='贪吃的', intelligence=60, self_control=40, boldness=80,
           nutrition=75, attachment=60, skills={'tidying': 9}, extra=_CALM + ',YukkuriPet:{Obedience:-25}'), *own('tidy_greedy')],
    late=[*(f'yukkuri scenario tidy_box {sel("tidy_clever")} ~{x} ~ ~-4' for x in (-9, -5)),
          *(f'yukkuri scenario tidy_box {sel("tidy_dull")} ~{x} ~ ~-4' for x in (-2, 2)),
          f'yukkuri scenario tidy_box {sel("tidy_greedy")} ~7 ~ ~-4'],
    env=DAY, vantage=(0, 11, 180, 25),
    smoke=dict(ticks=2000, commands=[(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('tidy_clever', 'tidy_dull', 'tidy_greedy'),
                                     (18, f'yukkuri scenario house_rules {sel("tidy_greedy")} 8'), (20, _owner_to(0, 11)),
                                     (1990, 'yukkuri scenario tool_operator leave')],
               verify=_tidy_yard_check, expect=[r'\[tidy\][^\n]*chose box=[^\n]*sorts=true'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled']))

_nest_scold, _nest_plain = (_uuid_text('pet_call_nest', n) for n in ('scold', 'plain'))
_nest_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('nest_plain', 'nest_scold'),
              (20, _owner_to(-5, 8)),
              (40, f'yukkuri scenario care_click {sel("nest_scold")} cold'),
              (70, f'yukkuri scenario care_click {sel("nest_scold")} cmd_nest'), (71, f'yukkuri scenario care_click {sel("nest_plain")} cmd_nest'),
              (2200, 'yukkuri scenario tool_operator leave')]


def _nest_check(window):
    start = {u: _field(m, 'scolded') for u, _, m in _rows(window, 'started kind=NEST')}
    if start != {_nest_scold: 'true', _nest_plain: 'false'}:
        return f'Only the pet that was just scolded takes the order as a time-out, got {start}'
    reached = {u: (int(_field(m, 'hold')), int(_field(m, 'after'))) for u, _, m in _rows(window, 'nest reached')}
    if set(reached) != {_nest_scold, _nest_plain}:
        return f'Both pets must reach their nests, got {reached}'
    (hold_s, walk_s), (hold_p, walk_p) = reached[_nest_scold], reached[_nest_plain]
    if hold_s < 780 or hold_p > 400 or hold_s <= hold_p:
        return f'The scolded pet sulks in its nest far longer than the other rests, got hold {hold_s} vs {hold_p}'
    if walk_s <= walk_p:
        return f'The scolded pet drags its feet: it takes longer over the same walk, got {walk_s} vs {walk_p} ticks'
    for pet in (_nest_scold, _nest_plain):
        end = _ended(window, 'NEST', pet)
        if not end or _field(end[1], 'reason') != 'deadline':
            return f'The time-out in the nest ends by itself, got {end}'
    return None


add('pet_call_nest', 'town', '回窝去：挨了骂的垂头丧气面壁', '回窝去：挨了骂的垂头丧气面壁',
    '先点「训斥」骂灵梦一句，马上点「回窝去」：它垂着头、慢吞吞走回窝，一步三回头，进窝后缩着好一阵；旁边没挨骂的那只被叫回窝，正常走回去，歇一小会儿就自己出来。',
    '约 1 分钟', [
        *_call_court, *shed(-5, -6), *shed(5, -6),
        # They face south, the owner stands south of them and the nests are north: nobody is in the way of the walk.
        yk('reimu', -5, 5, 'nest_scold', uuid=uid('pet_call_nest', 'scold'), lead=True, boldness=50, attachment=70, yaw=0, extra=_CALM),
        yk('reimu', 5, 5, 'nest_plain', uuid=uid('pet_call_nest', 'plain'), boldness=50, attachment=70, yaw=0, extra=_CALM),
        *own('nest_scold'), *own('nest_plain'), home('nest_scold', -5, -6), home('nest_plain', 5, -6)], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=2260, commands=_nest_cmds, verify=_nest_check,
               expect=[r'\[command\][^\n]*started kind=NEST', r'\[command\][^\n]*nest reached', r'\[command\][^\n]*ended kind=NEST reason=deadline'],
               forbid=[r'\[command\][^\n]*ended kind=NEST reason=(?:no_nest|unreachable|danger|need|unanswered|asleep|busy)']))
# ====================================================================================================== every wheel click gets an answer
# `[interaction] ack action=<verb> latency=<ticks> ... escalated=<bool>` is the pet's "I heard you" beat; `[interaction] event <id> reason=...`
# the refusal or praise it plays by its numbers; `[interrogation] answer latency=<ticks>` how long the stern question's answer took.
_ans_soft, _ans_tough, _ans_bold = (_uuid_text('pet_answers', n) for n in ('soft', 'tough', 'bold'))
_ans_pets = [sel(n) for n in ('ans_soft', 'ans_tough', 'ans_bold')]
_ANS_BONDS = [close('ans_soft', 10), close('ans_tough', -20), close('ans_bold', 10)]
_ans_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('ans_bold', 'ans_tough', 'ans_soft'), *for_operator(20, _ANS_BONDS),
             # The bold one sings first: free for long it strolls off, and a song is the pet's own say only within 10 blocks of its home.
             (39, f'yukkuri scenario owner_at {_ans_pets[2]} watch'), (40, f'yukkuri scenario care_click {_ans_pets[2]} wheel_sing'),
             # mid-song: the stern question is heard at once and answered inside the bound
             (120, f'yukkuri scenario care_click {_ans_pets[2]} wheel_question'),
             # a pet still on its song cooldown is invited to sing, twice in a row: the refusal is its own, the second one more visible
             (219, f'yukkuri scenario owner_at {_ans_pets[0]} watch'),
             (220, f'yukkuri scenario care_click {_ans_pets[0]} wheel_sing'), (224, f'yukkuri scenario care_click {_ans_pets[0]} wheel_sing'),
             (289, f'yukkuri scenario owner_at {_ans_pets[1]} watch'), (290, f'yukkuri scenario care_click {_ans_pets[1]} wheel_sing'),
             # plain praise lands once; the second click inside the throttle is answered, and teaches nothing
             (359, f'yukkuri scenario owner_at {_ans_pets[0]} watch'),
             (360, f'yukkuri scenario care_click {_ans_pets[0]} wheel_praise'), (363, f'yukkuri scenario care_click {_ans_pets[0]} wheel_praise'),
             # The wheel held open without a choice, then closed: the pet stops, attends and closes with a bow.
             (459, f'yukkuri scenario owner_at {_ans_pets[0]} watch'),
             (460, f'yukkuri scenario wheel_hold {_ans_pets[0]} on'), (500, f'yukkuri scenario wheel_hold {_ans_pets[0]} off'),
             # A bold impatient pet that does not trust its keeper questions the wait, sulks and walks off on its own; the wheel
             # closing while it is on its way does not cut the walk.
             (559, f'yukkuri scenario owner_at {_ans_pets[1]} watch'),
             (560, f'yukkuri scenario wheel_hold {_ans_pets[1]} on'), (710, f'yukkuri scenario wheel_hold {_ans_pets[1]} off'),
             (850, 'yukkuri scenario tool_operator leave')]


def _answers(window, trace):
    """Each click is acknowledged or answered at once, by the pet's own numbers; the run escalates the beat and teaches nothing."""
    def rows(pet, pattern):
        return [m for m in re.finditer(rf'\[interaction\][^\n]*uuid={pet} t=(\d+) [^\n]*? {pattern}', window)]
    acks = rows(_ans_bold, r'ack action=(\w+) latency=(\d+) variant=(\w+) face=(\S+) shown=(\w+) escalated=(\w+)')
    if not any(m[2] == 'sing' for m in acks) or not any(m[2] == 'question' and int(m[3]) <= 10 for m in acks):
        return f'The sing invite and the stern question must each be acknowledged within 10 ticks, got {[(m[2], m[3]) for m in acks]}'
    answered = [(int(m[1]), m[2]) for m in re.finditer(rf'\[interrogation\][^\n]*uuid={_ans_bold} [^\n]*? answer latency=(\d+) beat=\w+ shown=(\w+)', window)]
    if len(answered) != 1 or answered[0][0] > 45 or answered[0][1] != 'true':
        return f'The stern question must be answered once, shown, within 45 ticks, got {answered}'
    refusals = rows(_ans_soft, r'event invite_refuse reason=(\w+) action=sing variant=(\w+) face=(\S+) shown=(\w+) escalated=(\w+)')
    if len(refusals) != 2 or [m[6] for m in refusals] != ['false', 'true']:
        return f'The refused invite must be answered twice, the second click escalated, got {[m.group(0)[-60:] for m in refusals]}'
    tough = rows(_ans_tough, r'event invite_refuse reason=(\w+) action=sing variant=(\w+) ')
    if len(tough) != 1 or tough[0][3] == refusals[0][3]:
        return f'A pet with other numbers must refuse another way, got {[m[3] for m in tough]} and {refusals[0][3]}'
    praised = rows(_ans_soft, r'event pet_praised variant=(\w+) face=(\S+) ')
    if len(praised) != 1:
        return f'Plain praise must be answered once, got {len(praised)}'
    throttled = rows(_ans_soft, r'ack action=praise latency=0 variant=(\w+) face=(\S+) shown=(\w+) escalated=true')
    if len(throttled) != 1:
        return f'The click inside the throttle must be answered with an escalated beat, got {len(throttled)}'
    if len(re.findall(rf'care result; actor=\S+ action=PRAISE success=true', window)) != 1:
        return 'Only the first praise may be performed (the throttled one teaches and gains nothing)'
    attended = rows(_ans_soft, r'wheel_wait attending after=(\d+) ')
    if len(attended) != 1:
        return f'The pet must stop and attend once while the wheel is open, got {[m.group(0)[-90:] for m in attended]}'
    closing = rows(_ans_soft, r'wheel_wait closing kind=ATTENDED face=closed_smile clip=bow [^\n]*reason=closed')
    if len(closing) != 1:
        return f'Closing before the question must play the small bow with its own face, got {[m.group(0)[-90:] for m in rows(_ans_soft, r"wheel_wait closing ")]}'
    if not rows(_ans_soft, r'wheel_wait ended reason=closed [^\n]*attended=true'):
        return 'The normal close must end after its beat'
    decision = rows(_ans_tough, r'wheel_wait decision=wander_off [^\n]*face=hmph clip=look_around line=wait_impatient')
    if len(decision) != 1:
        return f'A bold impatient pet must show its own hesitation before leaving, got {[m.group(0)[-100:] for m in rows(_ans_tough, r"wheel_wait decision=")]}'
    leaving = rows(_ans_tough, r'wheel_wait leaving stand=\S+ face=hmph shown=(\w+)')
    if len(leaving) != 1 or leaving[0][2] != 'true':
        return f'The walk-off must turn into a real walk with the look-back clip, got {[m.group(0)[-90:] for m in leaving]}'
    ignored = [m.start() for m in re.finditer(rf'\[interaction\][^\n]*uuid={_ans_tough} [^\n]*wheel_wait release_ignored reason=closed', window)]
    left = [m.start() for m in re.finditer(rf'\[interaction\][^\n]*uuid={_ans_tough} [^\n]*wheel_wait left reason=arrived', window)]
    if len(ignored) != 1 or len(left) != 1 or ignored[0] > left[0]:
        return 'A close while it is walking away must not cut the walk'
    if not rows(_ans_tough, r'wheel_wait ended reason=wandered_off'):
        return 'The walk-off must end by arriving'
    return None


add('pet_answers', 'house', '点轮盘：宠物立刻有回应', '点轮盘：宠物立刻有回应',
    '请胆大的魔理沙唱歌，唱到一半「严厉盘问」它：歌停下，它马上转向你，随后答话。请软性子的灵梦唱歌，它正不想唱，婉拒你；再请一次，拒绝得更明显。换不信任你的那只灵梦，拒绝的样子又不一样。'
    '连着夸软性子的灵梦两次：第一次就高兴，第二次演得更明显。最后按住轮盘不选：软性子的停下来望着你，松开时行礼收尾；不信任你又没耐心的那只等一阵后哼着走开，走到几步外才停。',
    '约 40 秒', [
        *_rule_court,
        yk('reimu', -3, 0, 'ans_soft', label='软性子', uuid=uid('pet_answers', 'soft'), lead=True, yaw=0, boldness=25, attachment=80, self_control=80,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'),
        yk('reimu', 0, 0, 'ans_tough', label='不信任你', uuid=uid('pet_answers', 'tough'), yaw=0, boldness=85, attachment=25, self_control=20,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'),
        yk('marisa', 3, 0, 'ans_bold', label='胆大', uuid=uid('pet_answers', 'bold'), yaw=0, boldness=90, attachment=40, self_control=50,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:0}'),
        *own('ans_soft'), *own('ans_tough'), *own('ans_bold'), home('ans_soft', 0, -4), home('ans_tough', 0, -4), home('ans_bold', 0, -4), *for_visitor(_ANS_BONDS)],
    env=DAY, vantage=(0, 4, 180, 20, 0),
    protagonists=['ans_soft', 'ans_tough'],
    smoke=dict(ticks=890, commands=_ans_cmds, verify=_answers, verify_trace=True,
               expect=[r'\[interaction\][^\n]*ack action=question latency=(?:\d|10) ', r'\[interrogation\][^\n]*answer latency=(?:\d|[1-3]\d|4[0-5]) beat=\w+ shown=true',
                       r'\[interaction\][^\n]*event pet_praised ', r'\[interaction\][^\n]*event invite_refuse reason=(?:leisure|fear|occupied) ',
                       r'\[interaction\][^\n]*ack action=praise latency=0 [^\n]*escalated=true',
                       r'\[interaction\][^\n]*wheel_wait attending after=\d+ ',
                       r'\[interaction\][^\n]*wheel_wait closing kind=ATTENDED ',
                       r'\[interaction\][^\n]*wheel_wait decision=wander_off ',
                       r'\[interaction\][^\n]*wheel_wait left reason=arrived'],
               forbid=[r'penance begin']))

# ====================================================================================================== standard pet free-play sandbox (HS-15)
# Exempt from 一场一出戏 by user order: 9 pets (8 owned with contrasting stats + 1 non-owned free adult) in the 23x19 fenced yard (House spot `sandbox_yard`),
# hotbar slot 0 empty hand + 1..8 care tools, and 3 labeled supply chests with verified registered ids.
_SB_NAMES = ('sb_clingy', 'sb_bold', 'sb_timid', 'sb_picky', 'sb_greedy', 'sb_mother', 'sb_child', 'sb_newcomer', 'sb_brat')
_SB_UID = {name: uid('pet_sandbox_yard', name) for name in _SB_NAMES}
_SB_PLAYER = 'execute if entity @s[type=minecraft:player] run '


def _sb_chest(dx, dz, title, entries):
    q = lambda value: "'" + value.replace('\\', '\\\\').replace("'", "\\'") + "'"
    items = ','.join(f'{{Slot:{i}b,id:"{item_id}",count:{count}}}' for i, (item_id, count) in enumerate(entries))
    sign_lines = ','.join(q(json.dumps({'text': line}, ensure_ascii=False, separators=(',', ':'))) for line in ('', title, '', ''))
    return [
        block(dx, 0, dz, f'minecraft:chest[facing=north,type=single]{{CustomName:{q(_text(title))},Items:[{items}]}}'),
        block(dx, 0, dz - 1, f'minecraft:oak_wall_sign[facing=north]{{front_text:{{messages:[{sign_lines}]}}}}'),
    ]


_SB_CHESTS = [
    *_sb_chest(3, 7, '食水照料与玩具', [
        ('mcyukkuri:custard_pudding', 16), ('minecraft:cookie', 16), ('mcyukkuri:oil_grain_regular', 16), ('minecraft:apple', 16),
        ('minecraft:water_bucket', 1), ('minecraft:water_bucket', 1),
        ('mcyukkuri:orange_juice', 8), ('mcyukkuri:flour_paste', 8), ('mcyukkuri:mold_remover', 8),
        ('mcyukkuri:swaddle_cloth', 4), ('mcyukkuri:glass_marble', 4), ('mcyukkuri:marisa_doll', 1),
    ]),
    *_sb_chest(5, 7, '名分与收纳', [
        ('mcyukkuri:badge_handbook', 1), ('mcyukkuri:yukkuri_carrier', 1), ('mcyukkuri:yukkuri_carrier_fine', 1),
        ('mcyukkuri:yukkuri_carrier_large', 1), ('minecraft:shears', 1), ('mcyukkuri:companion_cord', 1),
        ('mcyukkuri:yogurt_drink', 4), ('mcyukkuri:sleep_spray', 2), ('mcyukkuri:spicy_grain', 4),
    ]),
    *_sb_chest(7, 7, '管教与束缚', [
        ('mcyukkuri:pin_tool', 4), ('mcyukkuri:care_awl', 1), ('mcyukkuri:wrap_sling', 1), ('mcyukkuri:hanging_hook', 1),
        ('mcyukkuri:care_vibrator', 1), ('mcyukkuri:iron_enclosure', 1), ('minecraft:campfire', 1),
    ]),
]


def _sb_time_button(dx, dz, command, line1, line2):
    q = lambda value: "'" + value.replace('\\', '\\\\').replace("'", "\\'") + "'"
    sign_lines = ','.join(q(json.dumps({'text': line}, ensure_ascii=False, separators=(',', ':'))) for line in ('', line1, line2, ''))
    return [
        block(dx, 0, dz, f'minecraft:command_block[facing=north]{{Command:{q(command)}}}'),
        block(dx, 0, dz - 1, 'minecraft:oak_button[face=wall,facing=north]'),
        block(dx, 1, dz, 'minecraft:oak_planks'),
        block(dx, 1, dz - 1, f'minecraft:oak_wall_sign[facing=north]{{front_text:{{messages:[{sign_lines}]}}}}'),
    ]


_SB_TIME_BUTTONS = [
    *_sb_time_button(-4, 7, 'time set 12200', '切到傍晚', '12200·安睡'),
    *_sb_time_button(-6, 7, 'time set day', '切到天亮', '醒来消散'),
]
_SB_HOTBAR = [
    _SB_PLAYER + 'item replace entity @s hotbar.0 with minecraft:air',
    _SB_PLAYER + 'item replace entity @s hotbar.1 with mcyukkuri:sweet_candy 16',
    _SB_PLAYER + 'item replace entity @s hotbar.2 with mcyukkuri:oil_grain_premium 16',
    _SB_PLAYER + 'item replace entity @s hotbar.3 with mcyukkuri:oil_grain_budget 16',
    _SB_PLAYER + 'item replace entity @s hotbar.4 with mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}] 1',
    _SB_PLAYER + 'item replace entity @s hotbar.5 with mcyukkuri:yarn_ball 4',
    _SB_PLAYER + 'item replace entity @s hotbar.6 with minecraft:lead 2',
    _SB_PLAYER + 'item replace entity @s hotbar.7 with mcyukkuri:field_notebook 1',
    _SB_PLAYER + 'item replace entity @s hotbar.8 with minecraft:spyglass 1',
]
# Bind sb_bold (Marisa) to NO_SUKKIRI(1)|NO_SINGING(2)|NO_LEAVING_YARD(4)=7 and seed an undiscovered no_singing secret atomically.
_SB_BOLD_RULES = for_visitor(house_rules('sb_bold', 7, 'no_singing'))
_SB_BONDS = [close('sb_clingy', 60), close('sb_mother', 50), dread('sb_timid', 42)]
_SB_OP = '@p[name=MuseumOperator,distance=..128]'
_sb_smoke_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    # Match WearOwner to MuseumOperator before _owner_assign transfers custody, so sb_child keeps its knit swaddle.
    (2, f'data modify entity {sel("sb_child")} YukkuriPet.Care.WearOwner set from entity {_SB_OP} UUID'),
    *_owner_assign(*_SB_NAMES),
    (20, f'execute as {_SB_OP} run yukkuri scenario badge {sel("sb_clingy")} silver false'),
    (21, f'execute as {_SB_OP} run yukkuri scenario badge {sel("sb_bold")} bronze false'),
    *for_operator(22, _SB_BONDS),
    # A scripted hand cannot follow a pet that strolls off or is crowded between two clicks as a player would: each pet stands still (scene
    # hold) while the script rubs or praises it, and goes back to its own doings afterwards.
    # 1. E01 rub: clingy/trusting Reimu 4x (nuzzle -> warm -> melt).
    (28, f'yukkuri scenario hold {sel("sb_clingy")} on'),
    (30, f'yukkuri scenario owner_at {sel("sb_clingy")} watch'),
    (40, f'yukkuri scenario care_click {sel("sb_clingy")} rub'),
    (95, f'yukkuri scenario care_click {sel("sb_clingy")} rub'),
    (150, f'yukkuri scenario care_click {sel("sb_clingy")} rub'),
    (230, f'yukkuri scenario care_click {sel("sb_clingy")} rub'),
    (300, f'yukkuri scenario hold {sel("sb_clingy")} off'),
    # 1. E01 rub: bold/cold Marisa 4x (polite x3 -> frown/enough).
    (335, f'yukkuri scenario owner_at {sel("sb_bold")} watch'),
    (345, f'yukkuri scenario care_click {sel("sb_bold")} rub'),
    (400, f'yukkuri scenario care_click {sel("sb_bold")} rub'),
    (455, f'yukkuri scenario care_click {sel("sb_bold")} rub'),
    (510, f'yukkuri scenario care_click {sel("sb_bold")} rub'),
    # 1. E01 rub: timid fear-of-owner Patchouli 2x (startles, then a teary shy look).
    (613, f'yukkuri scenario hold {sel("sb_timid")} on'),
    (615, f'yukkuri scenario owner_at {sel("sb_timid")} watch'),
    (625, f'yukkuri scenario care_click {sel("sb_timid")} rub'),
    (695, f'yukkuri scenario care_click {sel("sb_timid")} rub'),
    (740, f'yukkuri scenario hold {sel("sb_timid")} off'),
    # 2. E02 praise: praise each pet twice in a row (55t apart: inside RUN_WINDOW=60, past cooldown=20; plain praise never teaches).
    (783, f'yukkuri scenario hold {sel("sb_clingy")} on'),
    (785, f'yukkuri scenario owner_at {sel("sb_clingy")} watch'),
    (795, f'yukkuri scenario care_click {sel("sb_clingy")} wheel_praise'),
    (850, f'yukkuri scenario care_click {sel("sb_clingy")} wheel_praise'),
    (880, f'yukkuri scenario hold {sel("sb_clingy")} off'),
    (945, f'yukkuri scenario owner_at {sel("sb_bold")} watch'),
    (955, f'yukkuri scenario care_click {sel("sb_bold")} wheel_praise'),
    (1010, f'yukkuri scenario care_click {sel("sb_bold")} wheel_praise'),
    (1098, f'yukkuri scenario hold {sel("sb_timid")} on'),
    (1100, f'yukkuri scenario owner_at {sel("sb_timid")} watch'),
    (1110, f'yukkuri scenario care_click {sel("sb_timid")} wheel_praise'),
    (1165, f'yukkuri scenario care_click {sel("sb_timid")} wheel_praise'),
    # 4. Discipline course: scold timid Patchouli once, wait past minHold, then rub to show the recovery ladder step up.
    (1195, f'yukkuri scenario hold {sel("sb_timid")} off'),
    (1270, f'yukkuri scenario owner_at {sel("sb_timid")} watch'),
    (1275, f'yukkuri scenario care_click {sel("sb_timid")} cold'),
    (1385, f'yukkuri scenario care_click {sel("sb_timid")} rub'),
    (1490, 'yukkuri scenario tool_operator leave'),
]

add('pet_sandbox_yard', 'house', '宠物互动自由试玩院', '宠物互动自由试玩院',
    '院内共 10 只（9 只自家宠物 + 1 只非自家自由成油）；0 槽空手，1–8 槽备好糖/粮/满水湿布/毛线球/拴绳/笔记/望远镜，南栏旁 3 口标牌箱按类别放齐补给，南栏西侧还有「切到傍晚 / 切到天亮」按钮供试玩傍晚抱睡与醒后消散。'
    '可按顺序自由试玩：①屋里银章灵梦（黏人信任）空手右键打招呼、R 盘摸/夸/抱起/放下/连问近况 4 次/躺下/展示臀部/摘徽章；可给①灵梦勾「不准唱歌」，再看②魔理沙或④爱丽丝眼红/警惕（不哭脸），点「同步到附近」；'
    '②西南圆石地铜章魔理沙（大胆冷淡·怀禁唱秘密）走开到 L 形木墙外等它偷唱，听见闷唱声、字幕与墙边极淡音符先别露面（不透漏名字与原歌），过几秒绕墙角撞见即停歌惊住并恢复正常表现；若等唱完再上前，点「问乖不乖」「严厉盘问」→「继续逼问」拆穿；也可放倒滚动看硬地擦伤、开南门试禁出院；'
    '③屋里帕秋莉（胆小怕主·开场即矛盾依恋）潜行轻摸、拿起来捏一下再放下、连训中取饰物看顺延升级、训后喂廉价粮看垂眼含泪慢嚼与优质粮回升、再连摸看台阶回升、连问近况 4 次，或「问乖不乖→严厉盘问→严厉盘问」看喊冤；'
    '④中庭脏污爱丽丝拿湿布连擦（西棚炼药锅可沾水）、喂廉价与优质粮对照挑食、取还发带；'
    '⑤中庭饥渴小橙当面补空食盆与空饮水器、按 Q 丢毛线球、R 盘做操；放苹果进中庭食盆(3,0,3)并勾「不准擅自吃东西」，流口水时按住 R 选「准它吃」准吃这一份，偷吃被抓对照「原谅」「训斥」「弹额头」「罚它回窝」；'
    '⑥⑦东棚妖梦母子（母亲精力耗尽睡在东棚窝里，先大声训斥叫醒看醒后迷糊放慢，醒后可试：把小妖梦拿起来看母亲微笑、当面捏它并取下发带看抬离不消失与放下后舔舐回窝紧贴、训斥母亲看小妖梦贴过来相依安慰、R 盘脱下襁褓布）；'
    '⑧中庭西南自由成油灵梦（非自家宠物）按住 R 也可看她等待并保持距离；'
    '⑨东侧新领养灵梦（亲密 0）：依次轻抚、湿布擦洗、喂优质粮看强笑→探看→含泪笑→安心；按南栏「切到傍晚」按钮再对困倦宠物喊「回窝去」试打哈欠安睡；'
    '⑩中庭南侧闹事油·低素质（自家灵梦）：勾家规后严厉盘问看鼓脸噗咕；对比②魔理沙/①灵梦绝不噗咕，只会嘴硬歪头或天真自辩；'
    '⑪走北门沿北侧小径离院 24 格等约 30 秒再回院，看回家迎接、争宠和解与心虚嘀咕。',
    '自由试玩，时长随意', [
        # Cottage interior props (dx -4..+2, dz -8..-4). Keep Reimu's velvet_nest and Patchouli's yukkuri_nest 1 block off all walls
        # (non-yielding headwear reach > 0.5); place Marisa's straw_nest inside the roofed west tool shed near her cobble pad.
        block(-3, 0, -7, 'mcyukkuri:velvet_nest[facing=south]'),
        block(0, 0, -7, 'mcyukkuri:yukkuri_nest[facing=south]'),
        block(-8, 0, -1, 'mcyukkuri:straw_nest[facing=south]'),
        block(5, 0, -5, 'mcyukkuri:straw_nest[facing=south]'),
        # Tiny roof over sb_newcomer's nest so home assignment sees a covered, collision-free approach.
        box(4, 0, -6, 4, 2, -6, 'minecraft:stripped_oak_log[axis=y]'),
        box(4, 3, -6, 6, 3, -4, 'minecraft:oak_slab[type=bottom]'),
        block(2, 0, -8, 'mcyukkuri:yukkuri_toilet'),
        block(-4, 0, -4, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"mcyukkuri:oil_grain_regular",count:8}]}'),
        block(-2, 0, -4, 'mcyukkuri:waterer{Water:4}'),
        doll('mcyukkuri:marisa_doll', 2, -4, 'sb_doll', yaw=180),
        # West tool-shed restraint table, east canopy 2x2 family nest + child nest, courtyard empty bowl & waterer, 3 supply chests + 2 time buttons.
        block(-9, 0, 1, 'mcyukkuri:restraint_frame[occupied=false]'),
        *large_nest(7, -1, 'mcyukkuri:large_yukkuri_nest'),
        block(9, 0, 1, 'mcyukkuri:yukkuri_nest[facing=south]'),
        block(3, 0, 3, 'mcyukkuri:food_bowl'),
        block(4, 0, 3, 'mcyukkuri:waterer'),
        block(2, 0, 3, 'minecraft:oak_sign[rotation=0]{front_text:{messages:['
              '\'{"text":"不准擅吃"}\',\'{"text":"放苹果进盆"}\',\'{"text":"流口水时按住R"}\',\'{"text":"选「准它吃」"}\']}}'),
        block(-5, 0, 5, 'minecraft:oak_wall_sign[facing=east]{front_text:{messages:['
              '\'{"text":"偷唱小角"}\',\'{"text":"关好不准唱歌"}\',\'{"text":"绕东边听闷唱"}\',\'{"text":"再转角抓现行"}\']}}'),
        block(5, 0, -8, 'minecraft:oak_wall_sign[facing=south]{front_text:{messages:['
              '\'{"text":"离院小径 →"}\',\'{"text":"走到尽头等30秒"}\',\'{"text":"再回院看迎接"}\',\'{"text":"和心虚嘀咕"}\']}}'),
        block(5, 1, -32, 'minecraft:oak_wall_sign[facing=south]{front_text:{messages:['
              '\'{"text":"离院尽头"}\',\'{"text":"在此站约30秒"}\',\'{"text":"再走回院门"}\',\'{"text":""}\']}}'),
        *_SB_CHESTS,
        *_SB_TIME_BUTTONS,
        # 10 pets with distinct starting numbers (9 owned + 1 non-owned free adult).
        yk('reimu', -3, -5, 'sb_clingy', label='①黏人信任·银章', uuid=_SB_UID['sb_clingy'], yaw=0, lead=True,
           attachment=85, friendliness=80, boldness=55, self_control=75, intelligence=65,
           skills={'wait': 5, 'toilet': 5, 'food_guard': 5, 'greeting': 5}, cap=5),
        yk('marisa', -9, 6, 'sb_bold', label='②大胆冷淡·秘密', uuid=_SB_UID['sb_bold'], yaw=-90,
           boldness=82, attachment=38, friendliness=60, self_control=22, intelligence=70, picky=78,
           skills={'toilet': 5}, extra='YukkuriDailyLife:{Boredom:90,Cooldown:40}'),
        yk('patchouli', 0, -5, 'sb_timid', label='③胆小怕主', uuid=_SB_UID['sb_timid'], yaw=0,
           boldness=18, attachment=65, friendliness=68, self_control=60, intelligence=82),
        yk('alice', -2, 1, 'sb_picky', label='④脏污挑食', uuid=_SB_UID['sb_picky'], yaw=0,
           boldness=42, attachment=45, friendliness=65, self_control=70, intelligence=72, picky=82, hygiene=40),
        yk('chen', 2, 1, 'sb_greedy', stage='child', label='⑤饿馋子油', uuid=_SB_UID['sb_greedy'], yaw=0,
           boldness=68, attachment=75, friendliness=78, self_control=25, intelligence=38, nutrition=48,
           skills={'wait': 0}),
        yk('myon', 7, 2, 'sb_mother', label='⑥困倦亲油', uuid=_SB_UID['sb_mother'], yaw=90,
           boldness=60, attachment=88, friendliness=80, self_control=68, intelligence=55, energy=0),
        yk('myon', 9, 2.2, 'sb_child', stage='child', label='⑦襁褓幼体', uuid=_SB_UID['sb_child'], yaw=90,
           boldness=35, attachment=85, friendliness=75, self_control=40, intelligence=45,
           kin=kin_of(Mother=_SB_UID['sb_mother'])),
        # Non-owned free adult for testing wheel wait on another/unowned yukkuri.
        yk('reimu', -5, 3, 'sb_stray', label='⑧非自家成油', uuid=uid('pet_sandbox_yard', 'stray'), yaw=0,
           boldness=45, attachment=40, friendliness=55, self_control=60, intelligence=55),
        yk('reimu', 5, -3, 'sb_newcomer', label='⑨新领养·适应', uuid=_SB_UID['sb_newcomer'], yaw=0,
           boldness=20, attachment=42, friendliness=60, self_control=78, nutrition=42, energy=95, hygiene=50),
        # Low-quality owned brat for threat-puff vs normal sulk/boast parity (total 10 bodies).
        yk('reimu', 0, 3, 'sb_brat', label='⑩闹事油·低素质', uuid=_SB_UID['sb_brat'], yaw=0,
           boldness=85, attachment=30, friendliness=15, self_control=20, intelligence=20),
        # Ownership, starting states, real badges, rules+secret, swaddle, and hotbar.
        *[cmd for name in _SB_NAMES for cmd in own(name)],
        *for_visitor(_SB_BONDS),
        set_status('sb_timid', 'mood.unease', 38),
        set_status('sb_picky', 'marks.dirt', 2),
        set_status('sb_greedy', 'needs.dryness', 45),
        _SB_PLAYER + f'yukkuri scenario badge {sel("sb_clingy")} silver false',
        _SB_PLAYER + f'yukkuri scenario badge {sel("sb_bold")} bronze false',
        *_SB_BOLD_RULES,
        f'data modify entity {sel("sb_child")} YukkuriPet.Care merge value {{Swaddle:1b,SwaddleStyle:"knit"}}',
        _SB_PLAYER + f'data modify entity {sel("sb_child")} YukkuriPet.Care.WearOwner set from entity @s UUID',
        *_SB_HOTBAR],
    at_spawn=[home('sb_clingy', -3, -7), home('sb_timid', 0, -7), home('sb_bold', -8, -1), home('sb_mother', 7, -1), home('sb_child', 9, 1), home('sb_newcomer', 5, -5)],
    spot='sandbox_yard', env=DAY, vantage=(0, 7, 180, 14, 0),
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (
        ('sb_clingy', '①灵梦'), ('sb_bold', '②魔理沙'), ('sb_timid', '③帕秋莉'), ('sb_picky', '④爱丽丝'),
        ('sb_greedy', '⑤小橙'), ('sb_mother', '⑥妖梦母'), ('sb_child', '⑦小妖梦'), ('sb_stray', '⑧非自家成油'), ('sb_newcomer', '⑨新领养'), ('sb_brat', '⑩闹事油'))],
    smoke=dict(ticks=1520, commands=_sb_smoke_cmds,
               expect=[r'\[interaction\][^\n]*rub beat branch=trust_nuzzle ',
                       r'\[interaction\][^\n]*rub beat branch=trust_warm ',
                       r'\[interaction\][^\n]*rub beat branch=trust_melt ',
                       r'\[interaction\][^\n]*rub beat branch=cold_polite ',
                       r'\[interaction\][^\n]*rub beat branch=cold_enough ',
                       r'\[interaction\][^\n]*rub beat branch=fear_flinch ',
                       r'\[interaction\][^\n]*event pet_praised variant=glad ',
                       r'\[interaction\][^\n]*event pet_praised variant=proud ',
                       # The timid pet's praise follows its fear at that moment: two gentle rubs before it may already have eased it from relieved to glad.
                       rf'\[interaction\][^\n]*uuid={_uuid_text("pet_sandbox_yard", "sb_timid")} [^\n]*event pet_praised variant=(?:relieved|glad) [^\n]*deep=false ',
                       rf'\[interaction\][^\n]*uuid={_uuid_text("pet_sandbox_yard", "sb_timid")} [^\n]*event pet_praised variant=(?:relieved|glad) [^\n]*deep=true ',
                       r'\[interaction\][^\n]*ack action=praise latency=0 [^\n]*escalated=true ',
                       r'\[course\][^\n]*disciplined beat=\S+ act=SCOLD ',
                       r'\[course\][^\n]*face_step from=\S+ to=\S+ by=RUB '],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled', r'penance begin',
                       r'\[scenario\][^\n]*refused prefix=指定窝位', r'\[interaction\][^\n]*swaddle off reason=owner_changed',
                       r'\[weather\][^\n]*stage=FLOOD']))

# ====================================================================================================== the care wheel's situation wheels
# `yukkuri scenario wheel_open <pet> [full]` logs the wheel the server would send the observer: `wheel_open pet=<id> mode=<MODE> shown=<keys> enabled=<keys>`.
_WHEEL_OPERATOR = uuid.UUID('2d4c7192-2a6d-4da4-9f94-c82721b9de87')
_WHEEL_OPERATOR_NBT = uuid_nbt([int.from_bytes(_WHEEL_OPERATOR.bytes[i:i + 4], 'big', signed=True) for i in range(0, 16, 4)])
_wheel_pet = sel('wheel_pet')
_HELD_ENDS = r'operation ended; actor=\S+ pose=%s elapsed=\d+ remaining=\d+ reason=(?:interrupted|impact|contact_lost|timeout|operator_unreachable|danger|support_lost)'
_gripped_cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
                 (10, f'yukkuri scenario owner_at {_wheel_pet} watch'),
                 (30, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (40, f'yukkuri scenario care_click {_wheel_pet} lift'),
                 (50, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (62, f'yukkuri scenario care_click {_wheel_pet} hand_squeeze'),
                 # each of the three is done to the squeezed body in turn, past the 20-tick contact pause and clear of the squeeze's own harm
                 # (every 40 ticks); the hold goes on (the next wheel is read after the last)
                 (84, f'yukkuri scenario care_click {_wheel_pet} flick'),
                 (106, f'yukkuri scenario care_click {_wheel_pet} cold'),
                 (128, f'yukkuri scenario care_click {_wheel_pet} take_accessory'),
                 (132, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 # Let the staged 21-tick take-off (7t approach + 14t lift) finish and commit in the squeezing hand (tick 149); then the hand eases and sets her down.
                 (154, f'yukkuri scenario care_click {_wheel_pet} hand_ease'),
                 (170, f'yukkuri scenario care_click {_wheel_pet} hand_end'),
                 # the design's one 滚动·放倒 item: on the standing pet it presses it down, for as long as the hand stays; on the pet on its back, it rolls it
                 (210, f'yukkuri scenario owner_at {_wheel_pet} watch'),
                 (212, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (214, f'yukkuri scenario care_click {_wheel_pet} wheel_lay_down'),
                 (330, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (332, f'yukkuri scenario care_click {_wheel_pet} wheel_lay_down'),
                 (404, 'yukkuri scenario tool_operator leave')]
add('wheel_gripped', 'town', '拿在手里捏、按倒与滚动', '拿在手里捏、按倒与滚动',
    '互动轮盘选「拿起来」，灵梦就一直在你手里：按住左键捏它，松开就不捏；捏着时弹额头、训斥、取下饰物，它都不会掉下来。'
    '点「取下饰物」后她先看见手伸来、按性格缩身或挣扎，再被摘下并在手里露出失饰反应（饰物始终只在一处），取走后「取下饰物」就不再出现；按右键才放它回地面。随后在「管教」里选「放倒」把它仰面按住，你不松手它就不起来；这时再开轮盘，同一项变成「滚动」，点它就把仰躺的它沿地面滚出去。',
    '约 15 秒', [
        *_call_court,
        yk('reimu', 0, 3, 'wheel_pet', lead=True, boldness=60, attachment=60, extra=_CALM),
        *own('wheel_pet')], env=DAY, vantage=(0, 12, 180, 20),
    smoke=dict(ticks=450, commands=_gripped_cmds,
               expect=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET ', r'operation started; actor=\S+ pose=LIFT duration=untimed ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=CARRIED shown=praise,profile,take_accessory,flick,cold enabled=',
                       r'\[interaction\][^\n]*squeeze started; ', r'\[interaction\][^\n]*squeeze eased; actor=\S+ ticks=9\d',
                       r'care result; actor=\S+ action=COLD success=true [^\n]*pose=GRIP',
                       r'care result; actor=\S+ action=FLICK success=true [^\n]*pose=GRIP',
                       r'care result; actor=\S+ action=TAKE_ACCESSORY success=true [^\n]*pose=GRIP',
                       r'\[headwear\][^\n]*hat take start stage=approach reaction=(?:shrink|struggle|startle) approach=\d+ lift=\d+ hold=GRIP',
                       r'\[headwear\][^\n]*hat motion=HAT_REMOVE [^\n]*hold=GRIP stage=lift',
                       r'\[headwear\][^\n]*taken player=',
                       r'\[headwear\][^\n]*hat take committed reaction=(?:shrink|struggle|startle) hold=GRIP',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=CARRIED shown=praise,profile,flick,cold enabled=',
                       r'\[interaction\][^\n]*let go; ', r'operation ended; actor=\S+ pose=LIFT [^\n]*reason=released',
                       r'\[interaction\][^\n]*owner_hand moment=grip_release ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET shown=[^ \n]*\blay_down\b', r'operation started; actor=\S+ pose=SUPINE ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET [^\n]*acts_as=[^ \n]*\blay_down>roll\b',
                       r'operation ended; actor=\S+ pose=SUPINE elapsed=1[12]\d [^\n]*reason=rolled', r'operation started; actor=\S+ pose=ROLL ',
                       r'care result; actor=\S+ action=ROLL success=true',
                       r'\[action\][^\n]*start id=operation_roll owner=operation_roll ',
                       r'operation ended; actor=\S+ pose=ROLL elapsed=(?:[2-5]\d|60) remaining=\d+ reason=(?:timeout|operator_unreachable)',
                       r'\[action\][^\n]*end id=operation_roll outcome=INTERRUPTED why=(?:timeout|operator_unreachable)'],
               forbid=[_HELD_ENDS % '(?:LIFT|GRIP|SUPINE)', r'\[interaction\][^\n]*wheel_open [^\n]*shown=[^ \n]*\broll\b',
                       r'interaction refused; player=\S+ action=(?:roll|lay_down) ',
                       r'operation ended; [^\n]*pose=ROLL [^\n]*reason=(?:motor_refused|motor_ended)\b']))

_carried_cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
                 (10, f'yukkuri scenario owner_at {_wheel_pet} watch'),
                 (30, f'yukkuri scenario care_click {_wheel_pet} lift'),
                 # The first two seconds in the air are left alone: it flies, then takes the hand for what it is.
                 (90, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (100, f'yukkuri scenario care_click {_wheel_pet} praise'),
                 (125, f'yukkuri scenario care_click {_wheel_pet} hand_stroke'),
                 (150, f'yukkuri scenario care_click {_wheel_pet} cold'),
                 (160, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 # Far past the eight seconds a lift once lasted: only the hand ends it.
                 (430, f'yukkuri scenario care_click {_wheel_pet} hand_end'),
                 (480, 'yukkuri scenario tool_operator leave')]
def _flew_first(window, uid_s):
    """The relationship answer to a lift (the owner's beat, or a newcomer's) comes only once the logged flight is over."""
    flying = re.search(rf'\[interaction\][^\n]*uuid={uid_s} t=(\d+)[^\n]* flying; actor=\S+ ticks=(\d+) ', window)
    if not flying:
        return 'never flew when lifted'
    start, ticks = int(flying[1]), int(flying[2])
    beat = re.search(rf'uuid={uid_s} t=(\d+)[^\n]* (?:owner_hand moment=picked_up |beat=newcomer_lift_)', window[flying.end():])
    # The flight's first tick is the body's own tick of the lift itself.
    if not beat or int(beat[1]) - start < ticks - 1:
        return f'the answer to the lift must follow the {ticks} ticks of flight, got {beat and int(beat[1]) - start}'
    return None


def _wheel_carried_check(window):
    return _flew_first(window, _uuid_text('wheel_carried', 'wheel_pet'))


add('wheel_carried', 'town', '拿在手里：抚摸、夸、骂，右键才放下', '拿在手里：抚摸、夸、骂，右键才放下',
    '互动轮盘选「拿起来」，灵梦就在你手里，头两秒闪亮眼欢跳着喊“好像在天上飞”，之后才按跟你的关系反应；屏幕下方写着怎么放下。轻点左键抚摸它，轮盘里夸它、骂它，它都还在你手里；多久都不会自己掉，按右键才放到你看着的地方。',
    '约 25 秒', [
        *_call_court,
        yk('reimu', 0, 3, 'wheel_pet', uuid=uid('wheel_carried', 'wheel_pet'), lead=True, boldness=60, attachment=80, extra=_CALM),
        *own('wheel_pet')], env=DAY, vantage=(0, 12, 180, 20),
    smoke=dict(ticks=530, commands=_carried_cmds, verify=_wheel_carried_check,
               expect=[r'operation started; actor=\S+ pose=LIFT duration=untimed ',
                       r'\[interaction\][^\n]*flying; actor=\S+ ticks=\d+ since_held=-1',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=CARRIED shown=praise,profile,take_accessory,flick,cold enabled=',
                       r'care result; actor=\S+ action=PRAISE success=true [^\n]*pose=LIFT',
                       r'care result; actor=\S+ action=RUB success=true [^\n]*pose=LIFT',
                       r'care result; actor=\S+ action=COLD success=true [^\n]*pose=LIFT',
                       r'\[interaction\][^\n]*let go; ', r'operation ended; actor=\S+ pose=LIFT elapsed=4\d\d [^\n]*reason=released'],
               forbid=[_HELD_ENDS % 'LIFT']))

# The first two seconds in a hand: a timid wild one, a wild baby, a freshly flicked scared pet, a pet lifted twice over and a pet set down while still in the air.
_lf_ids = {n: _uuid_text('lifted', n) for n in ('lf_wild', 'lf_baby', 'lf_scared', 'lf_twice', 'lf_brief')}
_lf_cmds = [(1, 'yukkuri scenario tool_operator enter'),
            (2, f'execute at {sel("lf_wild")} positioned ~ ~ ~2 run yukkuri scenario tool_operator move'),
            (3, f'yukkuri scenario tool_operator look {sel("lf_wild")}'),
            (10, f'yukkuri scenario care_click {sel("lf_scared")} fear_owner'),
            (40, f'yukkuri scenario care_click {sel("lf_wild")} stranger_lift'), (130, f'yukkuri scenario care_click {sel("lf_wild")} hand_end'),
            (150, f'execute at {sel("lf_baby")} positioned ~ ~ ~2 run yukkuri scenario tool_operator move'),
            (151, f'yukkuri scenario tool_operator look {sel("lf_baby")}'),
            (180, f'yukkuri scenario care_click {sel("lf_baby")} stranger_lift'), (270, f'yukkuri scenario care_click {sel("lf_baby")} hand_end'),
            (320, f'yukkuri scenario owner_at {sel("lf_scared")} watch'), (321, f'yukkuri scenario care_click {sel("lf_scared")} flick'),
            (360, f'yukkuri scenario owner_at {sel("lf_scared")} watch'), (361, f'yukkuri scenario care_click {sel("lf_scared")} lift'),
            (450, f'yukkuri scenario care_click {sel("lf_scared")} hand_end'),
            (500, f'yukkuri scenario owner_at {sel("lf_twice")} watch'), (501, f'yukkuri scenario care_click {sel("lf_twice")} lift'),
            (580, f'yukkuri scenario care_click {sel("lf_twice")} hand_end'),
            (620, f'yukkuri scenario care_click {sel("lf_twice")} lift'), (700, f'yukkuri scenario care_click {sel("lf_twice")} hand_end'),
            (750, f'yukkuri scenario owner_at {sel("lf_brief")} watch'), (751, f'yukkuri scenario care_click {sel("lf_brief")} lift'),
            (782, f'yukkuri scenario care_click {sel("lf_brief")} hand_end'),
            (870, 'yukkuri scenario tool_operator leave')]


def _lifted_check(window):
    def rows(n, what):
        return [(int(m[1]), m[2]) for m in re.finditer(rf'uuid={_lf_ids[n]} t=(\d+)[^\n]* {what}', window)]

    def flights(n):
        return [(t, int(ticks), int(since), face, clip, muffled) for t, ticks, since, face, clip, muffled in
                ((int(m[1]), m[2], m[3], m[4], m[5], m[6]) for m in re.finditer(
                    rf'uuid={_lf_ids[n]} t=(\d+)[^\n]* flying; actor=\S+ ticks=(\d+) since_held=(-?\d+) face=(\S+) clip=(\S+) muffled=(\S+)', window))]

    for n in ('lf_wild', 'lf_baby', 'lf_scared', 'lf_twice', 'lf_brief'):
        flew = flights(n)
        if not flew:
            return f'{n} must trigger the flying reflex when lifted'
        bad = [f for f in flew if f[3] != 'sparkle' or f[4] != 'joy_hop' or f[5] != 'false']
        if bad:
            return f'{n} must beam sparkle with joy_hop unmuffled on lift, got {bad}'
    for n in ('lf_wild', 'lf_baby'):
        flew, answered = flights(n), rows(n, r'lifted beat=0 ()')
        if not rows(n, r'line event=lifted_sky ()'):
            return f'{n} must shout that it flies in the sky when a stranger lifts it, got {flew}'
        if not answered or answered[0][0] - flew[0][0] < flew[0][1] - 1:
            return f'{n} must answer the stranger only after its flight {flew}, got {answered}'
    scared_flew, scared_ans = flights('lf_scared'), rows('lf_scared', r'(?:owner_hand moment=picked_up |beat=newcomer_lift_)()')
    if not rows('lf_scared', r'line event=lifted_sky ()'):
        return 'lf_scared must shout that it flies in the sky even after being flicked while dreading its owner'
    if not scared_ans or scared_ans[0][0] - scared_flew[0][0] < scared_flew[0][1] - 1:
        return f'lf_scared must answer its owner only after its flight {scared_flew}, got {scared_ans}'
    twice = flights('lf_twice')
    if len(twice) != 2 or twice[0][2] != -1 or twice[1][2] < 0 or twice[1][1] >= twice[0][1]:
        return f'the pet lifted again knows the hand: two flights, the second shorter, got {twice}'
    if len(rows('lf_twice', r'line event=lifted_sky ()')) < 2:
        return f'the pet lifted twice must shout that it flies in the sky both times, got {rows("lf_twice", r"line event=lifted_sky ()")}'
    brief = flights('lf_brief')
    if len(brief) != 1:
        return f'the pet set down in mid-flight must have flown once, got {brief}'
    if not rows('lf_brief', r'set down mid flight()'):
        return 'the pet was not set down while still in the air'
    answers = rows('lf_brief', r'(?:owner_hand moment=|beat=newcomer_lift_|semantic=joy\.feel_valued)()')
    if answers:
        return f'set down in mid-flight there is no lift or put-down answer, got {answers}'
    return None


add('lifted', 'meadow', '刚被抱起的头两秒：闪亮眼喊在天上飞', '抱起两秒：好像在天上飞',
    '胆小野生灵梦、野生赤油、怕主人且刚挨弹的宠物、抱两次的宠物、马上放下的宠物。不论情绪和谁抱，抱起头两秒一律闪亮眼欢跳着响亮喊“好像在天上飞”，两秒后再按害怕或亲疏反应；'
    '同一只马上再抱仍会喊但时间更短；两秒没到就放下，当场收起且不讨抱。',
    '约 46 秒', [
        *_call_court,
        yk('reimu', -8, 2, 'lf_wild', label='胆小野生', uuid=uid('lifted', 'lf_wild'), lead=True, yaw=0, boldness=20, extra=_CALM),
        yk('reimu', -4, 2, 'lf_baby', label='野生赤油', uuid=uid('lifted', 'lf_baby'), stage='baby', yaw=0, boldness=60, extra=_CALM),
        yk('alice', 0, 2, 'lf_scared', label='怕主人挨弹', uuid=uid('lifted', 'lf_scared'), yaw=0, boldness=15, attachment=30, extra=_CALM),
        yk('reimu', 4, 2, 'lf_twice', label='抱两次', uuid=uid('lifted', 'lf_twice'), yaw=0, boldness=60, attachment=80, extra=_CALM),
        yk('marisa', 8, 2, 'lf_brief', label='马上放下', uuid=uid('lifted', 'lf_brief'), yaw=0, boldness=60, attachment=80, extra=_CALM),
        *own('lf_scared'), *own('lf_twice'), *own('lf_brief')], env=DAY, vantage=(0, 10),
    smoke=dict(ticks=910, commands=_lf_cmds, verify=_lifted_check,
               expect=[r'\[interaction\][^\n]*flying; actor=\S+ ticks=\d+ since_held=-1 face=sparkle clip=joy_hop muffled=false'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))

_VERDICT_PETS = ('timid_a', 'timid_b', 'bold_a', 'bold_b')


def _sang_in_secret(name): return house_rules(name, 2, 'no_singing', shies=False)


_verdict_cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset')]
for _i, _name in enumerate(_VERDICT_PETS):
    _p, _base = sel(_name), 30 + 240 * _i
    # The check's hand takes the pets over with their secret; then the question to each, and its wheel read 150 ticks later.
    _verdict_cmds += [(10, f'data modify entity {_p} {OWNED}.Owner set from entity {OPERATOR} UUID'), *for_operator(12, _sang_in_secret(_name)),
                      (_base, f'yukkuri scenario owner_at {_p} watch'), (_base + 1, f'yukkuri scenario care_click {_p} question'),
                      (_base + 150, f'yukkuri scenario owner_at {_p} watch'), (_base + 151, f'yukkuri scenario wheel_open {_p}'),
                      (_base + 152, f'yukkuri scenario wheel_open {_p} full'), (_base + 153, f'yukkuri scenario wheel_open {_p}')]
_verdict_cmds.append((1010, 'yukkuri scenario tool_operator leave'))


def _wheel_verdict_check(window):
    """Each pet's wheel after the stern question follows the answer it gave: an owned-up pet gets the penance wheel, a denying one the denial wheel; the full wheel replaces either and stays until the verdict changes."""
    answers = {}
    for m in re.finditer(r'\[rules\][^\n]*uuid=(\S+) t=\d+ [^\n]*questioned kind=QUESTION state=SECRET evidence=\w+ tension=\S+ outcome=(\w+)', window):
        answers.setdefault(m[1], m[2])
    wheels = {}
    for m in re.finditer(r'\[interaction\][^\n]*uuid=(\S+) t=\d+ [^\n]*wheel_open pet=\d+ mode=(\w+) shown=(\S*) enabled=(\S*)', window):
        wheels.setdefault(m[1], []).append((m[2], m[3]))
    if len(answers) != len(_VERDICT_PETS):
        return f'Every pet must be questioned once, got {answers}'
    seen = set()
    for pet, outcome in answers.items():
        rows = wheels.get(pet, [])
        want = {'DENY': 'SUSPECTED', 'LIE': 'SUSPECTED', 'SLIP_UP': 'PENANCE', 'CONFESS_UNDER_PRESSURE': 'PENANCE'}.get(outcome)
        if want is None:
            return f'Pet {pet} answered {outcome}: neither a denial nor an owning up'
        if [row[0] for row in rows] != [want, 'PET', 'PET'] or 'full_wheel' not in rows[0][1] or 'full_wheel' in rows[1][1] or 'lift' not in rows[1][1]:
            return f'Pet {pet} answered {outcome}: expected the {want} wheel with its way back, then the full wheel twice, got {rows}'
        seen.add(want)
    if seen != {'PENANCE', 'SUSPECTED'}:
        return f'The four pets must show both a penance wheel and a denial wheel, got {sorted(seen)} from {answers}'
    return None


add('wheel_verdict', 'town', '轮盘：发落盘、对峙盘与切回完整盘', '轮盘：发落盘、对峙盘与切回完整盘',
    '四只宠物都瞒着你偷偷唱过歌。对它们「严厉盘问」：胆小的认了，趴下等你发落，轮盘变成原谅、训斥、弹额头、罚它回窝；胆大的嘴硬，轮盘变成继续逼问、训斥、弹额头、算了放过。选「完整盘」就换回平常的轮盘。',
    '约 1 分钟', [
        *_rule_court,
        *(yk('reimu', dx, 1, n, label='胆小的', lead=n == 'timid_a', boldness=5, intelligence=15, self_control=20, attachment=90, extra=_CALM)
          for dx, n in ((-4, 'timid_a'), (-1, 'timid_b'))),
        *(yk('reimu', dx, 1, n, label='胆大的', boldness=100, intelligence=100, self_control=90, attachment=10, extra=_CALM)
          for dx, n in ((2, 'bold_a'), (4, 'bold_b'))),
        *(cmd for n in _VERDICT_PETS for cmd in (*own(n), *for_visitor(_sang_in_secret(n)), home(n, 0, -4)))], env=DAY, vantage=(0, 7, 180, 20),
    smoke=dict(ticks=1060, commands=_verdict_cmds, verify=_wheel_verdict_check,
               expect=[r'\[rules\][^\n]*questioned kind=QUESTION state=SECRET', r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET shown='],
               forbid=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:DISTANT|BOUND|CARRIED)']))

# ====================================================================================================== the three questions as a ladder
# Each step leaves unease on the pet (`[interrogation] step=<1 ask|2 ask_good|3 question> kind= guilty= tension= gain= outcome=`); the unease it carries into
# the next step is the tension that wears its nerve down. The guilty pets keep the no_singing secret (written like wheel_verdict).
_LADDER = re.compile(r'\[interrogation\][^\n]*uuid=(\S+) t=(\d+) [^\n]*step=(\d) kind=(\w+) guilty=(\w+) tension=(\S+) gain=(\S+) outcome=(\w+)')


def _ladder_rows(window):
    rows = {}
    for m in _LADDER.finditer(window):
        rows.setdefault(m[1], []).append((int(m[3]), float(m[6]), m[8]))
    return rows


def _lad_secret(name):
    """It sang against the rule, unseen, and waits to be asked."""
    return house_rules(name, 2, 'no_singing', shies=False)


def _ladder_cmds(plan, secret_pets, pets):
    """plan: {pet: (base tick, [(offset, click)])}. The owner takes each pet in turn first (the secret is written once the owner is its keeper)."""
    cmds = [(1, 'yukkuri scenario tool_operator enter')]
    for i, name in enumerate(pets):
        cmds.append((10 + i, f'yukkuri scenario owner_at {sel(name)} watch'))
        if name in secret_pets:
            cmds += for_operator(14 + i, _lad_secret(name))
    for name, (base, clicks) in plan.items():
        for offset, click in clicks:
            cmds += [(base + offset - 1, f'yukkuri scenario owner_at {sel(name)} watch'), (base + offset, f'yukkuri scenario care_click {sel(name)} {click}')]
    return cmds


_LAD_PETS = ('lad_a', 'lad_b1', 'lad_b2', 'lad_c')
_LAD_STEPS = [(0, 'ask'), (150, 'ask_good'), (300, 'question')]
_ladder_cmds_list = _ladder_cmds({'lad_a': (40, [(0, 'question')]), 'lad_b1': (260, _LAD_STEPS), 'lad_b2': (760, _LAD_STEPS), 'lad_c': (1260, _LAD_STEPS)},
                                 _LAD_PETS, _LAD_PETS) + [(1740, 'yukkuri scenario tool_operator leave')]
_lad_ids = {slot: _uuid_text('pet_ladder', slot) for slot in ('a', 'b1', 'b2', 'c')}


def _ladder_check(window):
    """Identical borderline pets, one asked cold and two led up the ladder: the tension rises step by step, the cold one holds and a laddered one breaks; a bold clever pet lies through the same ladder."""
    rows = _ladder_rows(window)
    for slot, want in (('a', [3]), ('b1', [1, 2, 3]), ('b2', [1, 2, 3]), ('c', [1, 2, 3])):
        got = [step for step, _, _ in rows.get(_lad_ids[slot], [])]
        if got != want:
            return f'Pet {slot} must be asked steps {want}, got {got}'
    for slot in ('b1', 'b2', 'c'):
        tensions = [t for _, t, _ in rows[_lad_ids[slot]]]
        if not tensions[0] < tensions[1] < tensions[2]:
            return f'Pet {slot} tension must rise with every step, got {tensions}'
    cold = rows[_lad_ids['a']][0]
    if cold[1] > .1:
        return f'The cold pet carries no tension into its only question, got {cold}'
    laddered = [rows[_lad_ids[s]][2][2] for s in ('b1', 'b2')]
    # The numbers are odds (about one cold question in fourteen breaks a borderline pet, about seven in eight do after the ladder; see
    # InterrogationTest.aBorderlinePetDeniesWhenAskedColdButBreaksAfterTheLadder): a cold break
    # is only a draw when both laddered pets break too, and a cold hold needs at least one of the two to break.
    if cold[2] == 'CONFESS_UNDER_PRESSURE':
        if laddered != ['CONFESS_UNDER_PRESSURE'] * 2:
            return f'The cold pet broke, so both laddered pets must break too, got {laddered}'
    elif cold[2] not in ('DENY', 'LIE') or 'CONFESS_UNDER_PRESSURE' not in laddered:
        return f'A borderline pet asked cold holds (deny or excuse) and at least one of two identical ones breaks after the ladder, got {cold[2]} / {laddered}'
    if rows[_lad_ids['c']][2][2] not in ('LIE', 'DENY'):
        return f'The bold clever pet lies through the ladder, got {rows[_lad_ids["c"]]}'
    return None


_LAD_CALM = 'YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:9000}'
add('pet_ladder', 'house', '三问逐级施压：紧张累积', '三问逐级施压：紧张累积',
    '四只灵梦都背着你偷偷唱过歌。「甲」只被「严厉盘问」一次：它硬撑着否认。「乙一」「乙二」和甲性格一样，依次被「问近况」「问它乖不乖」「严厉盘问」：前两问它发抖、冒汗，一问比一问紧张，到第三问多半扛不住认错。'
    '胆大机灵的「丁」走同样三问，从头到尾面不改色，还是编借口。',
    '约 1 分半', [
        *_rule_court,
        yk('reimu', -4, -1, 'lad_a', label='甲', uuid=uid('pet_ladder', 'a'), yaw=0, lead=True, boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', -1, -1, 'lad_b1', label='乙一', uuid=uid('pet_ladder', 'b1'), yaw=0, boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', 2, -1, 'lad_b2', label='乙二', uuid=uid('pet_ladder', 'b2'), yaw=0, boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', 4, -1, 'lad_c', label='丁·胆大机灵', uuid=uid('pet_ladder', 'c'), yaw=0, boldness=100, intelligence=100, self_control=90, attachment=10, extra=_LAD_CALM),
        *(cmd for n in _LAD_PETS for cmd in (*own(n), home(n, 0, -4), *for_visitor(_lad_secret(n))))], env=DAY, vantage=(0, 4, 180, 20, 0),
    smoke=dict(ticks=1780, commands=_ladder_cmds_list, verify=_ladder_check,
               expect=[r'\[interrogation\][^\n]*step=1 kind=ASK guilty=true', r'\[interrogation\][^\n]*step=3 kind=QUESTION guilty=true'],
               forbid=[r'\[interrogation\][^\n]*guilty=false',
                       # One owner's pets share the yard: none guards the spot she stands on against another.
                       r'\[home-claim\][^\n]*territory (?:warn|puff|chase) ']))

_LADI_PETS = ('ladi_bold', 'ladi_timid')
_LADI_STEPS = [*_LAD_STEPS, (450, 'question')]
_ladi_cmds = _ladder_cmds({'ladi_bold': (40, _LADI_STEPS), 'ladi_timid': (620, _LADI_STEPS)}, (), _LADI_PETS) + [(1140, 'yukkuri scenario tool_operator leave')]
_ladi_ids = {slot: _uuid_text('pet_ladder_innocent', slot) for slot in ('bold', 'timid')}


def _ladder_innocent_check(window):
    """Nothing to hide: the bold one brags, is puzzled by the first stern question and wronged and crying at the second; the timid one is afraid of the asking. Neither ever owns up."""
    rows = _ladder_rows(window)
    bold = [(s, out) for s, _, out in rows.get(_ladi_ids['bold'], [])]
    if bold != [(1, 'PLAIN'), (2, 'INNOCENT_PROUD'), (3, 'INNOCENT_CONFUSED'), (3, 'INNOCENT_SAD')]:
        return f'The bold innocent pet: plain, proud, puzzled, then wronged; got {bold}'
    timid = [(s, out) for s, _, out in rows.get(_ladi_ids['timid'], [])]
    # The probe is the pet's own call to refuse when it is busy (reason=occupied): then only the two stern questions are on record.
    if timid[-2:] != [(3, 'INNOCENT_SCARED')] * 2 or any(s == 2 and out not in ('INNOCENT_PROUD', 'INNOCENT_SCARED') for s, out in timid):
        return f'The timid innocent pet is afraid of the stern questions instead of crying wronged, got {timid}'
    if re.search(r'questioned kind=\w+ state=(?!NONE)', window):
        return 'A pet with nothing to hide has no secret'
    return None


add('pet_ladder_innocent', 'house', '三问清白：困惑到委屈', '三问清白：困惑到委屈',
    '两只没犯错的灵梦，依次被「问近况」「问它乖不乖」「严厉盘问」「严厉盘问」。胆大的先得意邀功，被严厉盘问先困惑，再被盘问就委屈大哭，不会凭空认罪；胆小的只会越问越害怕。',
    '约 1 分钟', [
        *_rule_court,
        yk('reimu', -2, 1, 'ladi_bold', label='胆大', uuid=uid('pet_ladder_innocent', 'bold'), yaw=0, lead=True, boldness=75, intelligence=70, attachment=50, extra=_LAD_CALM),
        yk('reimu', 2, 1, 'ladi_timid', label='胆小', uuid=uid('pet_ladder_innocent', 'timid'), yaw=0, boldness=10, intelligence=50, attachment=60, extra=_LAD_CALM),
        *(cmd for n in _LADI_PETS for cmd in (*own(n), home(n, 0, -4)))], env=DAY, vantage=(0, 4, 180, 20, 0),
    smoke=dict(ticks=1180, commands=_ladi_cmds, verify=_ladder_innocent_check,
               expect=[r'\[interrogation\][^\n]*step=3 kind=QUESTION guilty=false [^\n]*outcome=INNOCENT_SAD', r'\[interrogation\][^\n]*step=3 kind=QUESTION guilty=false [^\n]*outcome=INNOCENT_SCARED'],
               forbid=[r'penance begin', r'\[rules\][^\n]*caught rule=', r'\[interrogation\][^\n]*guilty=true']))

_afar_a, _afar_b = (_uuid_text('wheel_afar', n) for n in ('open', 'wall'))
_afar_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('afar_open', 'afar_wall'),
              (20, _owner_to(0, 14)),
              (40, f'yukkuri scenario wheel_open {sel("afar_open")}'), (41, f'yukkuri scenario care_click {sel("afar_open")} profile'),
              (50, f'yukkuri scenario wheel_open {sel("afar_wall")}'), (51, f'yukkuri scenario care_click {sel("afar_wall")} profile'),
              (70, 'yukkuri scenario tool_operator leave')]


def _afar_check(window):
    wheels = {}
    for m in re.finditer(r'\[interaction\][^\n]*uuid=(\S+) t=\d+ [^\n]*wheel_open pet=\d+ mode=(\w+) shown=(\S*) enabled=(\S*)', window):
        wheels.setdefault(m[1], []).append((m[2], m[3].split(','), m[4].split(',')))
    for pet, visible in ((_afar_a, True), (_afar_b, False)):
        rows = wheels.get(pet)
        if not rows or rows[0][0] != 'DISTANT' or 'profile' not in rows[0][1]:
            return f'Pet {pet} is out of arm reach: the distant wheel with its profile item, got {rows}'
        if ('profile' in rows[0][2]) != visible:
            return f'The profile item of pet {pet} must be {"clickable" if visible else "greyed"}, got enabled={rows[0][2]}'
    opened = re.findall(r'\[interaction\][^\n]*uuid=(\S+) t=\d+ [^\n]*profile opened readonly=(\w+)', window)
    refused = re.findall(r'\[interaction\][^\n]*uuid=(\S+) t=\d+ [^\n]*interaction refused; player=\S+ action=profile reason=(\w+)', window)
    if opened != [(_afar_a, 'true')] or refused != [(_afar_b, 'sight')]:
        return f'Only the pet in sight opens its profile, read-only; the one behind the wall is refused as unseen, got opened={opened} refused={refused}'
    return None


add('wheel_afar', 'town', '轮盘：隔空喊话盘与只读档案', '轮盘：隔空喊话盘与只读档案',
    '隔着十来格对准自家宠物按住 R，出来的是喊话用的轮盘。看得见它时「查看档案」能打开，但只能看，家规改不了；石屋里那只看不见，「查看档案」是灰的。',
    '约 10 秒', [
        *_call_court, *_CALL_HUT,
        yk('reimu', 0, 3, 'afar_open', uuid=uid('wheel_afar', 'open'), label='空地上的', lead=True, boldness=60, attachment=60, extra=_CALM),
        yk('reimu', 6, 3, 'afar_wall', uuid=uid('wheel_afar', 'wall'), label='石屋里的', boldness=50, attachment=50, extra=_CALM),
        *own('afar_open'), *own('afar_wall')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=110, commands=_afar_cmds, verify=_afar_check,
               expect=[r'\[interaction\][^\n]*profile opened readonly=true', r'interaction refused; player=\S+ action=profile reason=sight'],
               forbid=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|CARRIED|BOUND)']))

# ====================================================================================================== newcomer pet settling (F16 chain 6)
_NC_PETS = ('nc_timid', 'nc_bold', 'nc_flicked')
_nc_ids = {slot: _uuid_text('pet_newcomer', slot) for slot in ('timid', 'bold', 'flicked')}
_nc_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign(*_NC_PETS),
    # Timid newcomer: spaced gentle contacts walk cleanly through forced_smile -> peek -> teary_smile -> sleep_ok.
    (40, f'yukkuri scenario owner_at {sel("nc_timid")} watch'),
    (41, f'yukkuri scenario care_click {sel("nc_timid")} rub'),
    (130, f'yukkuri scenario care_click {sel("nc_timid")} owner_wet_cloth'),
    (220, f'yukkuri scenario care_click {sel("nc_timid")} owner_wet_cloth'),
    (310, f'yukkuri scenario care_click {sel("nc_timid")} owner_premium_grain'),
    # Bold newcomer: starts directly at peek on its first gentle lift (skips forced_smile), then released cleanly.
    (400, f'yukkuri scenario owner_at {sel("nc_bold")} watch'),
    (401, f'yukkuri scenario care_click {sel("nc_bold")} lift'),
    (465, f'yukkuri scenario care_click {sel("nc_bold")} release'),
    # Regressed newcomer: climbs forced_smile -> peek -> teary_smile, then a cold slight regresses it back down naturally.
    (490, f'yukkuri scenario owner_at {sel("nc_flicked")} watch'),
    (491, f'yukkuri scenario care_click {sel("nc_flicked")} rub'),
    (580, f'yukkuri scenario care_click {sel("nc_flicked")} owner_wet_cloth'),
    (670, f'yukkuri scenario care_click {sel("nc_flicked")} owner_wet_cloth'),
    (760, f'yukkuri scenario owner_at {sel("nc_flicked")} watch'),
    (761, f'yukkuri scenario care_click {sel("nc_flicked")} dislike'),
    (840, 'yukkuri scenario tool_operator leave'),
]


def _newcomer_check(window):
    rows = {}
    for m in re.finditer(r'\[newcomer\][^\n]*uuid=(\S+) t=\d+ [^\n]*stage=(\w+) prev=(\w+) positive=(\w+) regressed=(\w+)', window):
        rows.setdefault(m[1], []).append((m[2], m[3], m[4], m[5]))
    timid = rows.get(_nc_ids['timid'], [])
    if [r[0] for r in timid] != ['forced_smile', 'peek', 'teary_smile', 'sleep_ok']:
        return f'nc_timid must climb forced_smile -> peek -> teary_smile -> sleep_ok, got {timid}'
    if any(r[2] != 'true' or r[3] != 'false' for r in timid):
        return f'nc_timid gentle contacts must not regress, got {timid}'
    bold = rows.get(_nc_ids['bold'], [])
    if not bold or bold[0][0] != 'peek' or bold[0][2] != 'true':
        return f'nc_bold must start at peek on first gentle lift (skip forced_smile), got {bold}'
    flicked = rows.get(_nc_ids['flicked'], [])
    if [r[0] for r in flicked] != ['forced_smile', 'peek', 'teary_smile', 'forced_smile']:
        return f'nc_flicked must climb to teary_smile then regress to forced_smile after slight, got {flicked}'
    if flicked[-1][2] != 'false' or flicked[-1][3] != 'true':
        return f'nc_flicked final slight must log positive=false regressed=true, got {flicked[-1]}'
    return None


add('pet_newcomer', 'house', '新领养宠物适应：强笑→探看→含泪笑→安心', '新领养宠物适应阶梯',
    '三只刚到家的新宠物。「胆小·甲」被轻轻摸、擦洗、喂高级粮，从拘谨强笑一步步转为探看、含泪微笑、彻底安心；'
    '「胆大」的魔理沙第一次被抱起就不强笑，直接探头看你；「胆小·乙」已经缓和到含泪微笑，被你冷落后又退回拘谨强笑。',
    '约 45 秒', [
        *_call_court,
        yk('reimu', -6, 2, 'nc_timid', label='胆小·甲', uuid=uid('pet_newcomer', 'timid'), lead=True, yaw=0,
           boldness=15, attachment=40, friendliness=60, self_control=80, nutrition=38, energy=95, hygiene=50, extra=_LAD_CALM),
        yk('marisa', 0, -4, 'nc_bold', label='胆大', uuid=uid('pet_newcomer', 'bold'), yaw=0,
           boldness=85, attachment=50, friendliness=60, self_control=70, nutrition=85, energy=95, extra=_LAD_CALM),
        yk('reimu', 6, 2, 'nc_flicked', label='胆小·乙', uuid=uid('pet_newcomer', 'flicked'), yaw=0,
           boldness=20, attachment=40, friendliness=60, self_control=80, nutrition=55, energy=95, hygiene=50, extra=_LAD_CALM),
        *(cmd for n in _NC_PETS for cmd in own(n))],
    give=['mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]', 'mcyukkuri:oil_grain_premium 2'], env=DAY, vantage=(0, 8),
    reads=[('读胆小新宠', f'yukkuri status {sel("nc_timid")} raw'),
           ('读胆大新宠', f'yukkuri status {sel("nc_bold")} raw'),
           ('读受惊回退新宠', f'yukkuri status {sel("nc_flicked")} raw')],
    smoke=dict(ticks=880, commands=_nc_cmds, verify=_newcomer_check,
               expect=[r'\[newcomer\][^\n]*stage=forced_smile',
                       r'\[newcomer\][^\n]*stage=peek',
                       r'\[newcomer\][^\n]*stage=teary_smile',
                       r'\[newcomer\][^\n]*stage=sleep_ok',
                       r'\[newcomer\][^\n]*positive=false regressed=true'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))

# ====================================================================================================== owner hand reactions (F16)
_OH_PETS = ('oh_clingy', 'oh_fearful', 'oh_bold', 'oh_ab_chase', 'oh_ab_beg', 'oh_ab_confused', 'oh_ab_hostile')
_oh_ids = {slot: _uuid_text('pet_owner_hand', slot) for slot in _OH_PETS}
_OH_BONDS = [close('oh_clingy', 45), dread('oh_fearful', 36), close('oh_fearful', 22), close('oh_ab_chase', 45), dread('oh_ab_beg', 38),
             close('oh_ab_hostile', -20), dread('oh_ab_hostile', 70)]
_oh_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign(*_OH_PETS),
    *for_operator(20, _OH_BONDS),
    # 1. Gentle pick-up + put-down: clingy melts -> asks for more; fearful stiffens -> relieved once set down.
    (40, f'yukkuri scenario owner_at {sel("oh_clingy")} watch'),
    (41, f'yukkuri scenario care_click {sel("oh_clingy")} lift'),
    (115, f'yukkuri scenario care_click {sel("oh_clingy")} release'),
    (125, f'yukkuri scenario owner_at {sel("oh_fearful")} watch'),
    (126, f'yukkuri scenario care_click {sel("oh_fearful")} lift'),
    (286, f'yukkuri scenario care_click {sel("oh_fearful")} release'),
    # 2. Let go after a hard grip: fearful trembles; bold runs away.
    (340, f'yukkuri scenario care_click {sel("oh_fearful")} grip'),
    (440, f'yukkuri scenario care_click {sel("oh_fearful")} release'),
    (490, f'yukkuri scenario owner_at {sel("oh_bold")} watch'),
    (491, f'yukkuri scenario care_click {sel("oh_bold")} grip'),
    (591, f'yukkuri scenario care_click {sel("oh_bold")} release'),
    # 3. Abandonment: chase, beg, confused, hostile (glad).
    (640, f'yukkuri scenario owner_at {sel("oh_ab_chase")} watch'),
    (641, f'yukkuri scenario care_click {sel("oh_ab_chase")} abandon'),
    (643, 'execute positioned ~0 ~ ~3.5 run yukkuri scenario tool_operator move'),
    (720, f'yukkuri scenario owner_at {sel("oh_ab_beg")} watch'),
    (721, f'yukkuri scenario care_click {sel("oh_ab_beg")} abandon'),
    (780, f'yukkuri scenario owner_at {sel("oh_ab_confused")} watch'),
    (781, f'yukkuri scenario care_click {sel("oh_ab_confused")} abandon'),
    (840, f'yukkuri scenario owner_at {sel("oh_ab_hostile")} watch'),
    (841, f'yukkuri scenario care_click {sel("oh_ab_hostile")} abandon'),
    (1000, 'yukkuri scenario tool_operator leave'),
]


def _owner_hand_check(window):
    for pet in ('oh_clingy', 'oh_fearful'):
        refusal = _flew_first(window, _oh_ids[pet])
        if refusal:
            return f'{pet} {refusal}'
        if not re.search(rf'uuid={_oh_ids[pet]} [^\n]*line event=owner_picked_up ', window):
            return f'{pet} must still say its pick-up line after the flight'
    checks = [
        ('oh_clingy', 'picked_up', 'melt'),
        ('oh_clingy', 'put_down', 'more'),
        ('oh_fearful', 'picked_up', 'stiff'),
        ('oh_fearful', 'put_down', 'relieved'),
        ('oh_fearful', 'grip_release', 'tremble'),
        ('oh_bold', 'grip_release', 'run'),
        ('oh_ab_chase', 'abandoned', 'chase'),
        ('oh_ab_beg', 'abandoned', 'beg'),
        ('oh_ab_confused', 'abandoned', 'confused'),
        ('oh_ab_hostile', 'abandoned', 'hostile'),
    ]
    for pet, moment, variant in checks:
        uid_s = _oh_ids[pet]
        if not re.search(rf'\[interaction\][^\n]*uuid={uid_s}[^\n]* owner_hand moment={moment} variant={variant} ', window):
            return f'{pet} expected owner_hand moment={moment} variant={variant}'
    return None


add('pet_owner_hand', 'house', '抱起、放下、松手与弃养：按关系与数值反应', '抱起放下松手弃养',
    '前排：抱起来的头两秒，每只都先闪亮眼欢跳着喊“好像在天上飞”，之后：「黏人」的灵梦眯眼融化，放下还讨着再抱；「怕主」的帕秋莉僵住，落地抖抖身子松口气，被捏过后缩着发抖；「胆大」的魔理沙被捏过后惊得逃开。'
    '后排四只逐个弃养：舍不得你的追着你跑，胆小的哀求别丢下，淡淡的困惑张望，讨厌你的高兴地甩开你。',
    '约 1 分钟', [
        *_call_court,
        yk('reimu', -6, -3, 'oh_clingy', label='黏人', uuid=uid('pet_owner_hand', 'oh_clingy'), lead=True, yaw=0,
           boldness=55, attachment=85, friendliness=80, self_control=60, extra=_LAD_CALM),
        yk('patchouli', -2, -3, 'oh_fearful', label='怕主', uuid=uid('pet_owner_hand', 'oh_fearful'), yaw=0,
           boldness=20, attachment=55, friendliness=60, self_control=65, extra=_LAD_CALM),
        yk('marisa', 2, -3, 'oh_bold', label='胆大', uuid=uid('pet_owner_hand', 'oh_bold'), yaw=0,
           boldness=80, attachment=40, friendliness=50, self_control=35, extra=_LAD_CALM),
        yk('reimu', -6, 3, 'oh_ab_chase', label='弃养·舍不得你', uuid=uid('pet_owner_hand', 'oh_ab_chase'), yaw=0,
           boldness=60, attachment=88, friendliness=75, self_control=55, extra=_LAD_CALM),
        yk('reimu', -2, 3, 'oh_ab_beg', label='弃养·胆小', uuid=uid('pet_owner_hand', 'oh_ab_beg'), yaw=0,
           boldness=25, attachment=55, friendliness=60, self_control=75, extra=_LAD_CALM),
        yk('alice', 2, 3, 'oh_ab_confused', label='弃养·淡淡的', uuid=uid('pet_owner_hand', 'oh_ab_confused'), yaw=0,
           boldness=50, attachment=30, friendliness=50, self_control=50, extra=_LAD_CALM),
        yk('marisa', 6, 3, 'oh_ab_hostile', label='弃养·讨厌你', uuid=uid('pet_owner_hand', 'oh_ab_hostile'), yaw=0,
           boldness=75, attachment=20, friendliness=20, self_control=25, extra=_LAD_CALM),
        *(cmd for n in _OH_PETS for cmd in own(n)), *for_visitor(_OH_BONDS)], env=DAY, vantage=(0, 10),
    reads=[('读黏人灵梦', f'yukkuri status {sel("oh_clingy")} raw'),
           ('读怕主帕秋莉', f'yukkuri status {sel("oh_fearful")} raw'),
           ('读敌对弃养魔理沙', f'yukkuri status {sel("oh_ab_hostile")} raw')],
    smoke=dict(ticks=1040, commands=_oh_cmds, verify=_owner_hand_check,
               expect=[r'\[interaction\][^\n]*owner_hand moment=picked_up variant=melt ',
                       r'\[interaction\][^\n]*owner_hand moment=put_down variant=more ',
                       r'\[interaction\][^\n]*owner_hand moment=picked_up variant=stiff ',
                       r'\[interaction\][^\n]*owner_hand moment=put_down variant=relieved ',
                       r'\[interaction\][^\n]*owner_hand moment=grip_release variant=tremble ',
                       r'\[interaction\][^\n]*owner_hand moment=grip_release variant=run ',
                       r'\[interaction\][^\n]*owner_hand moment=abandoned variant=chase ',
                       r'\[interaction\][^\n]*owner_hand moment=abandoned variant=beg ',
                       r'\[interaction\][^\n]*owner_hand moment=abandoned variant=confused ',
                       r'\[interaction\][^\n]*owner_hand moment=abandoned variant=hostile '],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))

# ====================================================================================================== the hand on the pet: stroke, wipe, feed, flick
# One pen each, open to the sky, with room for the owner inside: nobody walks between the hand and the one it is for.
_TOUCH_PENS = [*_call_court,
               *(box(-8, 0, z, 8, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-2, 5)),
               *(box(x, 0, -1, x, 0, 4, 'minecraft:oak_fence[north=true,south=true]') for x in (-8, -4, 0, 4, 8))]


def _touched(kind, dx, tag, scene='pet_touch', **numbers):
    numbers = {'boldness': 60, 'attachment': 80, 'friendliness': 80, 'self_control': 60, 'extra': _LAD_CALM, **numbers}
    return yk(kind, dx, 0, tag, uuid=uid(scene, tag), yaw=0, **numbers)


def _touch_course(first, *beats):
    """One pet after the other: the owner stands before it, then its hand does these things, each after so many ticks."""
    commands, tick = [], first
    for tag, *acts in beats:
        commands.append((tick, f'yukkuri scenario owner_at {sel(tag)} near'))
        tick += 14
        for act, wait in acts:
            if act is not None:
                commands.append((tick, f'yukkuri scenario care_click {sel(tag)} {act}'))
            tick += wait
    return commands, tick


_TP_EXTRA_PENS = [
    *(box(x0, 0, z, x0 + 4, 0, z, 'minecraft:oak_fence[east=true,west=true]') for x0 in (-8, 4) for z in (-9, -5)),
    *(box(x, 0, -8, x, 0, -6, 'minecraft:oak_fence[north=true,south=true]') for x in (-8, -4, 4, 8)),
]
_TP_PETS = ('tp_reimu', 'tp_marisa', 'tp_baby', 'tp_timid', 'tp_cold', 'tp_sleepy')
_TP_BONDS = [close('tp_reimu', 45), close('tp_marisa', 40), close('tp_baby', 45), dread('tp_timid', 36), close('tp_timid', 15),
             close('tp_cold', 20), close('tp_sleepy', 45)]
_tp_cmds, _tp_end = _touch_course(
    40,
    ('tp_sleepy', ('rub', 80)),
    ('tp_reimu', ('rub', 25), ('rub', 80), ('rub', 80)),
    ('tp_marisa', ('rub', 25), ('owner_wet_cloth', 80), ('owner_wet_cloth', 80), ('owner_sweet_candy', 110)),
    ('tp_baby', ('rub', 80), ('rub', 80), ('lift', 80), ('hand_stroke', 70), ('release', 50)),
    ('tp_timid', (None, 70), ('rub', 130), ('owner_wet_cloth', 80), ('rub', 25), ('flick', 110)),
    ('tp_cold', ('rub', 25), ('rub', 25), ('rub', 25), ('rub', 80)))

add('pet_touch', 'house', '你的手碰到它：摸、擦、喂、弹', '手碰到它：摸擦喂弹',
    '六只自家宠物等着你的手：亲你的灵梦、戴着大帽子的魔理沙、灵梦幼油、怕你的帕秋莉、胆大疏离的爱丽丝、犯困的灵梦。每只按信任、心情、脾气和是否重复互动给出不同回应；'
    '还会测试连摸打断、摸转擦、摸转弹、怕凉喊冷与擦身舒缓。',
    '约 1 分 20 秒', [
        *_TOUCH_PENS, *_TP_EXTRA_PENS,
        _touched('reimu', -6, 'tp_reimu', label='亲你的', lead=True, attachment=88),
        _touched('marisa', -2, 'tp_marisa', label='戴帽子的', boldness=70, hygiene=15, nutrition=70),
        _touched('reimu', 2, 'tp_baby', label='幼油', stage='baby'),
        _touched('patchouli', 6, 'tp_timid', label='怕你的', boldness=20, attachment=45, friendliness=60, hygiene=15),
        yk('alice', -6, -7, 'tp_cold', uuid=uid('pet_touch', 'tp_cold'), label='胆大疏离', yaw=0,
           boldness=80, attachment=20, friendliness=30, self_control=45, extra=_LAD_CALM),
        yk('reimu', 6, -7, 'tp_sleepy', uuid=uid('pet_touch', 'tp_sleepy'), label='犯困的', yaw=0,
           boldness=55, attachment=80, friendliness=80, self_control=60, energy=28, rest_wait=12000, extra=_LAD_CALM),
        *(cmd for n in _TP_PETS for cmd in own(n)), *for_visitor(_TP_BONDS)], env=DAY, vantage=(0, 8),
    give=['mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]', 'mcyukkuri:sweet_candy 2'],
    smoke=dict(ticks=_tp_end + 20, commands=[
        (1, 'yukkuri scenario tool_operator enter'), *_owner_assign(*_TP_PETS), *for_operator(20, _TP_BONDS), *_tp_cmds,
        (_tp_end + 5, 'yukkuri scenario tool_operator leave')],
        expect=[r'\[interaction\][^\n]*rub beat branch=trust_nuzzle ',
                r'\[interaction\][^\n]*operation ended;[^\n]*pose=RUB[^\n]*reason=interrupted',
                r'\[interaction\][^\n]*operation ended;[^\n]*pose=RUB[^\n]*reason=washed',
                r'line event=rub_more ',
                r'\[choreo\][^\n]*beat=pet_rub_fear_flinch face=teary_frown ',
                r'line event=gentle_owner_flinch ',
                r'\[choreo\][^\n]*beat=pet_rub_peek face=shy_peek ',
                r'line event=rub_peek ',
                r'\[interaction\][^\n]*rub beat branch=cold_enough ',
                r'line event=rub_enough ',
                r'\[interaction\][^\n]*rub beat branch=sleepy_ease ',
                r'\[wash\][^\n]*stage=ease ',
                r'line event=wash_cold ',
                r'line event=wash_ease ',
                r'\[meal\][^\n]* swallowed item=mcyukkuri:sweet_candy '],
        forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))


# The same hand at longer work: a dirty pet wiped from place to place, a little one taken up and kneaded, a grown one lifted, and two whose table and shell the
# hands have to go under.
_TW_PETS = ('tw_dirty', 'tw_baby', 'tw_reimu', 'tw_table', 'tw_shell')
_TW_BONDS = [close('tw_dirty', 40), close('tw_baby', 45), close('tw_reimu', 45), close('tw_table', 40), close('tw_shell', 40)]
_tw_cmds, _tw_end = _touch_course(
    40,
    ('tw_dirty', ('owner_wet_cloth', 100), ('owner_wet_cloth', 100), ('owner_wet_cloth', 120)),
    ('tw_baby', ('rub', 170), ('rub', 60), ('hand_stroke', 130), ('hand_end', 60)),
    ('tw_reimu', ('lift', 90), ('hand_end', 60)),
    ('tw_table', ('lift', 70), ('grip', 90), ('hand_end', 60)),
    ('tw_shell', ('lift', 70), ('grip', 90), ('hand_end', 60)))
# Each keeps its place until the owner has come to it: neighbours do not play before the hand.
_tw_cmds = [*((25, f'yukkuri scenario hold {sel(n)} on') for n in _TW_PETS), *((t + 12, f'yukkuri scenario hold {cmd.split("owner_at ")[1].rsplit(" ", 1)[0]} off') for t, cmd in _tw_cmds if 'owner_at' in cmd), *_tw_cmds]

add('hand_work', 'house', '擦身、揉捏、拿起来，手绕开桌子和螺壳', '擦身揉捏拿起来',
    '五只亲你的自家宠物：一身泥的爱丽丝、灵梦幼油、灵梦、背着被炉的魔理沙、住螺壳的魔理沙。湿布贴着身体一处一处来回擦，泥跟着没了；'
    '幼油太小，摸它就是拿到手心里揉一揉再放回去；拿起来的喊好像在天上飞；被炉和螺壳的从边沿下面托住，手不穿过去。',
    '约 1 分 10 秒', [
        *_call_court,
        _touched('alice', -8, 'tw_dirty', 'hand_work', label='一身泥', lead=True, boldness=40, hygiene=5, nutrition=80),
        _touched('reimu', -4, 'tw_baby', 'hand_work', label='幼油', stage='baby', attachment=88),
        _touched('reimu', 0, 'tw_reimu', 'hand_work', label='亲你的', attachment=88),
        _touched('marisa', 4, 'tw_table', 'hand_work', label='背被炉', form='KOTATSU_MARISA'),
        _touched('marisa', 8, 'tw_shell', 'hand_work', label='住螺壳', form='SHELL_MARISA'),
        set_status('tw_dirty', 'marks.dirt', 3), *(cmd for n in _TW_PETS for cmd in own(n)), *for_visitor(_TW_BONDS)], env=DAY, vantage=(0, 8),
    give=['mcyukkuri:wash_cloth[minecraft:custom_data={Water:8}]'],
    smoke=dict(ticks=_tw_end + 20, commands=[
        (1, 'yukkuri scenario tool_operator enter'), *_owner_assign(*_TW_PETS), *for_operator(20, _TW_BONDS), *_tw_cmds,
        (_tw_end + 5, 'yukkuri scenario tool_operator leave')],
        expect=[r'\[wash\][^\n]*stage=\w+ streak=2 ', r'line event=kneaded_glad ', r'line event=lifted_sky ', r'\[interaction\][^\n]*squeeze started; '],
        forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))


# ====================================================================================================== pointing for pets & player arm (MD-73)
_hp_untaught = _uuid_text('hand_point', 'untaught')
_hp_taught = _uuid_text('hand_point', 'taught')
_hp_baby = _uuid_text('hand_point', 'baby')


def _sweep(first, pet, *places):
    """The finger runs over these places without resting anywhere for a second (13 ticks from one to the next)."""
    return [(first + 13 * i, _look_op(pet, *place)) for i, place in enumerate(places)]


# The same course for the headless check (acts at once) and for the film through the owner's eyes (`demo --view first`: turning, aiming and the
# wheel take a good second there), so every beat has room for both.
_hp_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign('hp_untaught', 'hp_taught', 'hp_baby'),
    # Phase 1a: the untaught one watches the finger, is puzzled by the place it rests on; praise after the hand is down teaches +1 (0 -> 1).
    (25, f'yukkuri scenario owner_at {sel("hp_untaught")} watch'),
    (40, f'yukkuri scenario care_click {sel("hp_untaught")} cmd_point'),
    *_sweep(48, 'hp_untaught', (1.6, 3.2), (-1.4, 3.2), (1.2, 3.8), (-1, 3.4)),
    (100, _look_op('hp_untaught', 1.7, 3.6)),
    (185, f'yukkuri scenario care_click {sel("hp_untaught")} hand_end'),
    (205, f'yukkuri scenario care_click {sel("hp_untaught")} wheel_praise'),
    # Phase 2: the trained one follows the sweeping finger with its eyes only, walks to spot A, is waved back, walks to spot B, stays there when
    # the hand goes down and is freed by the second right click.
    (290, f'yukkuri scenario owner_at {sel("hp_taught")} watch'),
    (330, f'yukkuri scenario care_click {sel("hp_taught")} cmd_point'),
    *_sweep(338, 'hp_taught', (1.8, 3.4), (-1.6, 3.4), (1.4, 4), (-1.2, 3.8), (1.6, 3.4), (-1.4, 3.8)),
    (416, _look_op('hp_taught', 2.4, 4.6)),
    (590, f'yukkuri scenario care_click {sel("hp_taught")} hand_beckon'),
    *_sweep(655, 'hp_taught', (1, 3.8), (-1.5, 3.4)),
    (681, _look_op('hp_taught', -3.4, 3.4)),
    (850, f'yukkuri scenario care_click {sel("hp_taught")} hand_end'),
    (900, f'yukkuri scenario care_click {sel("hp_taught")} hand_end'),
    # Phase 1b (the 200-tick lesson cooldown is over): point again, take the hand down, feed a sweet (+2 -> 3, grade 1).
    (950, f'yukkuri scenario owner_at {sel("hp_untaught")} watch'),
    (975, f'yukkuri scenario care_click {sel("hp_untaught")} cmd_point'),
    *_sweep(983, 'hp_untaught', (-1.6, 3.2), (1.4, 3.2), (-1.2, 3.8), (1, 3.4)),
    (1035, _look_op('hp_untaught', 1.7, 3.6)),
    (1110, f'yukkuri scenario care_click {sel("hp_untaught")} hand_end'),
    (1130, f'yukkuri scenario care_click {sel("hp_untaught")} owner_sweet_candy'),
    # Phase 3: a small simple one takes the finger for something to sniff at (the finger rests close by, so its owner sees it do so); then it lies in one hand, the grown one in two, both are squeezed.
    (1230, f'yukkuri scenario owner_at {sel("hp_baby")} watch'),
    (1255, f'yukkuri scenario care_click {sel("hp_baby")} cmd_point'),
    *_sweep(1263, 'hp_baby', (1.4, 2.8), (-1.2, 2.8), (1.1, 2.4), (-.9, 2)),
    (1315, _look_op('hp_baby', .9, 1.6)),
    (1460, f'yukkuri scenario care_click {sel("hp_baby")} hand_end'),
    (1490, f'yukkuri scenario care_click {sel("hp_baby")} lift'),
    (1590, f'yukkuri scenario care_click {sel("hp_baby")} grip'),
    (1630, f'yukkuri scenario care_click {sel("hp_baby")} release'),
    (1680, f'yukkuri scenario owner_at {sel("hp_taught")} watch'),
    (1710, f'yukkuri scenario care_click {sel("hp_taught")} lift'),
    (1810, f'yukkuri scenario care_click {sel("hp_taught")} grip'),
    (1855, f'yukkuri scenario care_click {sel("hp_taught")} release'),
    (1910, 'yukkuri scenario tool_operator leave'),
]


def _hand_point_check(window):
    # Untaught pet must watch the hand rather than walk on the settled point, then learn read_hand grade 1 via spaced praise + sweet.
    if not re.search(rf'\[command\][^\n]*uuid={_hp_untaught} [^\n]*point attempt grade=0 result=LOOK_HAND ', window):
        return 'Untaught pet must stare at the pointing hand (result=LOOK_HAND)'
    if re.search(rf'\[command\][^\n]*uuid={_hp_untaught} [^\n]*point attempt grade=\d+ result=DONE ', window):
        return 'Untaught pet must not understand and walk to the pointed spot before learning'
    if not re.search(rf'\[command\][^\n]*uuid={_hp_taught} [^\n]*point beckoned back ', window):
        return 'Taught pet must come back to its owner when the hand waves it over'
    if not re.search(rf'\[skill\][^\n]*uuid={_hp_untaught} [^\n]*learned ability=READ_HAND grade=1 source=feedback', window):
        return 'Untaught pet must learn READ_HAND grade 1 from praise and sweet feedback'
    if re.search(rf'\[skill\][^\n]*uuid={_hp_taught} [^\n]*practice ability=READ_HAND source=daily', window):
        return 'Taught pet must not farm READ_HAND points merely by walking between pointed spots'
    # Taught pet: quick sweep stops must NOT settle; strictly the two expected spots (A and B) may settle.
    settled = re.findall(rf'\[command\][^\n]*uuid={_hp_taught} t=(\d+) [^\n]*point settled seq=(\d+) spot=\(([-\d.]+),([-\d.]+),([-\d.]+)\) still=(\d+)', window)
    if len(settled) != 2 or [int(s[1]) for s in settled] != [1, 2]:
        return f'Taught pet must receive strictly two settled points (seq 1 and 2, none from quick sweeps), got {settled}'
    if int(settled[0][5]) < 21 or int(settled[1][5]) < 21:
        return f'Points must settle strictly after 1 second (>= 21 ticks), got {settled}'
    dx = float(settled[1][2]) - float(settled[0][2])
    dz = float(settled[1][4]) - float(settled[0][4])
    if dx * dx + dz * dz < 9.0:
        return f'Settled spots A and B must be distinct (>= 3 blocks apart), got {settled}'
    if not re.search(rf'\[command\][^\n]*uuid={_hp_taught} [^\n]*point arrived seq=1 [^\n]*looked_back=true', window):
        return 'Taught pet must arrive at spot A and look back'
    if not re.search(rf'\[command\][^\n]*uuid={_hp_taught} [^\n]*point arrived seq=2 [^\n]*looked_back=true', window):
        return 'Taught pet must arrive at spot B and look back'
    if not re.search(rf'\[command\][^\n]*uuid={_hp_taught} [^\n]*point lowered -> STAY ', window):
        return 'Right click must lower the hand and leave the pet staying at the last understood spot'
    if not re.search(rf'\[command\][^\n]*uuid={_hp_taught} [^\n]*ended kind=STAY reason=released ', window):
        return 'Second right click must free the pet from STAY'
    return None


add('hand_point', 'meadow', '指路与手臂：停稳一秒才认、教看手势、单双手', '指路与玩家手臂',
    '对一只宠物选「指挥」→「指那边」，手臂抬起，地上的黄圈就是你指的地方；停稳 1 秒、圈走满一圈才算数。'
    '左边没学过的灵梦弄不懂你要什么，歪头看你；收手后夸它、喂甜食就能学会。右边熟练的魔理沙眼睛跟着你的手，看懂了点点头走过去，再回头看你；左键招手叫它回来，右键收手它就待在那儿。'
    '中间的小灵梦当手指是给它闻的。把小的（单手）和魔理沙（双手）拿起来，按住左键捏一捏。',
    '约 1 分半钟', [
        *_call_court,
        # A yard: they stroll while the owner is busy with another one.
        *(box(x, 0, -9, x, 0, 11, 'minecraft:oak_fence') for x in (-10, 10)), *(box(-10, 0, z, 10, 0, z, 'minecraft:oak_fence') for z in (-9, 11)),
        yk('reimu', -3, 2, 'hp_untaught', uuid=uid('hand_point', 'untaught'), label='未学·灵梦', lead=True, yaw=0,
           boldness=60, attachment=80, intelligence=60, self_control=75, nutrition=50, extra=_CALM),
        yk('marisa', 3, 1, 'hp_taught', uuid=uid('hand_point', 'taught'), label='熟练·魔理沙', yaw=0,
           boldness=50, attachment=90, intelligence=80, self_control=100, friendliness=80, skills={'read_hand': 9}, extra=_CALM),
        yk('reimu', 0, 2, 'hp_baby', uuid=uid('hand_point', 'baby'), stage='baby', label='单手·赤油', yaw=0,
           boldness=65, attachment=80, intelligence=30, extra=_CALM),
        *own('hp_untaught'), *own('hp_taught'), *own('hp_baby')],
    give=['mcyukkuri:sweet_candy 16'], env=DAY, vantage=(0, 8, 180, 22),
    smoke=dict(ticks=1930, commands=_hp_cmds, verify=_hand_point_check,
               expect=[r'\[command\][^\n]*point settled seq=1 ',
                       r'\[command\][^\n]*point attempt grade=0 result=LOOK_HAND ',
                       r'\[skill\][^\n]*learned ability=READ_HAND grade=1 source=feedback',
                       r'\[command\][^\n]*point arrived seq=1 [^\n]*looked_back=true',
                       r'\[command\][^\n]*point arrived seq=2 [^\n]*looked_back=true',
                       r'\[command\][^\n]*point lowered -> STAY ',
                       r'\[command\][^\n]*ended kind=STAY reason=released '],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))

# ====================================================================================================== squeeze life, death & ground roll (MD-74)
_sr_baby = _uuid_text('squeeze_roll', 'baby')
_sr_teen = _uuid_text('squeeze_roll', 'teen')
_sr_grown = _uuid_text('squeeze_roll', 'grown')
_sr_kin = _uuid_text('squeeze_roll', 'kin')
_sr_roll = _uuid_text('squeeze_roll', 'roll')


def _sr_bay(cx):
    """Isolated 8x8 open-top smooth-stone bay (3-block walls) so no other body is in sight or greets during a squeeze."""
    return [
        box(cx - 4, -1, -4, cx + 4, -1, 4, 'minecraft:smooth_stone'),
        box(cx - 3, 0, -3, cx + 3, 3, 3, 'minecraft:air'),
        box(cx - 4, 0, -4, cx + 4, 2, -4, 'minecraft:smooth_stone'),
        box(cx - 4, 0, 4, cx + 4, 2, 4, 'minecraft:smooth_stone'),
        box(cx - 4, 0, -4, cx - 4, 2, 4, 'minecraft:smooth_stone'),
        box(cx + 4, 0, -4, cx + 4, 2, 4, 'minecraft:smooth_stone'),
    ]


def _sr_squeeze_phase(t0, cx, role, look_dist, hold_ticks=32, put_down_directly=False):
    """First-person friendly sequence at normal level gaze (pitch=0): lift -> squeeze -> ease/put-down."""
    target = sel(role)
    cmds = [
        (t0 - 2, f'execute positioned ~{cx} ~0 ~0 run tp {target} ~ ~ ~ 90 0'),
        (t0, f'execute positioned ~{cx - 1.5} ~0 ~0 run yukkuri scenario tool_operator move'),
        (t0 + 2, f'yukkuri scenario tool_operator look {target}'),
        # After a bay cut (>7m) FirstPersonDirector turns at 13 deg/tick; give 18t so crosshair always lands on target before opening the wheel.
        (t0 + 20, f'yukkuri scenario care_click {target} lift'),
        # Wheel takes ~35-45t; wait until body is held, then look level (pitch=0) at the game's own held distance.
        (t0 + 76, f'execute at @p rotated ~ 0 positioned ^ ^0 ^{look_dist} run yukkuri scenario tool_operator look_pos'),
        (t0 + 90, f'yukkuri scenario care_click {target} hand_squeeze'),
    ]
    if put_down_directly:
        cmds.append((t0 + 90 + hold_ticks, f'yukkuri scenario care_click {target} hand_end'))
    else:
        cmds += [
            (t0 + 90 + hold_ticks, f'yukkuri scenario care_click {target} hand_ease'),
            (t0 + 90 + hold_ticks + 30, f'yukkuri scenario care_click {target} hand_end'),
        ]
    return cmds


_sr_roll_spawn = yk('marisa', 17.2, -0.5, 'sr_roll', dy=1.0625, uuid=uid('squeeze_roll', 'roll'), stage='adult', label='成体·推滚', yaw=90,
                    boldness=30, attachment=90, intelligence=60, self_control=90, extra=_CALM)

_sr_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign('sr_baby', 'sr_teen', 'sr_grown'),
    # Bay 1: baby Reimu (one hand) + mother watching -> splits 1-3, paste lumps, burst death collapse, dead hint, put down remains.
    *_sr_squeeze_phase(20, -18, 'sr_baby', 2.0, hold_ticks=400, put_down_directly=True),
    # Bay 2: half-grown Reimu (two hands) -> struggle, splits 1-3 on the skin, paste lumps, stained chin, splats, saved alive.
    *_sr_squeeze_phase(600, -6, 'sr_teen', 2.0, hold_ticks=260),
    # Still in bay 2: look at the stained hand, then step into the basin in the corner; the stain comes off in the water.
    (1085, 'execute positioned ~-7.4 ~0.0 ~1.4 run yukkuri scenario tool_operator move'),
    (1087, 'execute positioned ~-8.2 ~-1.0 ~3.0 run yukkuri scenario tool_operator look_pos'),
    (1130, 'execute positioned ~-8.25 ~-1.0 ~2.75 run yukkuri scenario tool_operator move'),
    (1132, 'execute positioned ~-8.25 ~-0.5 ~3.7 run yukkuri scenario tool_operator look_pos'),
    # Bay 3: grown Marisa with hat (two hands) -> braid thrash, splits 1-3 on the skin, paste lumps, stained chin, splats, saved alive.
    *_sr_squeeze_phase(1250, 6, 'sr_grown', 2.0, hold_ticks=320),
    # Bay 4: spawn a fresh calm Marisa directly on the carpeted drop platform (roughness=0, zero hurt before the brick wall at x=21).
    (1740, _sr_roll_spawn),
    (1743, 'execute positioned ~15.7 ~1.0 ~-0.5 run yukkuri scenario tool_operator move'),
    (1745, f'yukkuri scenario tool_operator look {sel("sr_roll")}'),
    (1748, f'yukkuri scenario care_click {sel("sr_roll")} wheel_lay_down'),
    (1793, f'yukkuri scenario tool_operator look {sel("sr_roll")}'),
    (1813, f'yukkuri scenario care_click {sel("sr_roll")} wheel_lay_down'),
    (1855, 'execute positioned ~19.4 ~0.0 ~2.05 run yukkuri scenario tool_operator move'),
    (1857, 'execute positioned ~19.0 ~0.5 ~-0.5 run yukkuri scenario tool_operator look_pos'),
    (1965, 'yukkuri scenario tool_operator leave'),
]


def _squeeze_roll_check(window):
    for label, uid_text in (('baby', _sr_baby), ('teen', _sr_teen), ('grown', _sr_grown)):
        if not re.search(rf'\[interaction\][^\n]*uuid={uid_text} [^\n]*squeeze started;', window):
            return f'{label} must enter GRIP squeeze'
        if not re.search(rf'\[interaction\][^\n]*uuid={uid_text} [^\n]*let go;', window):
            return f'{label} must be released/put down cleanly'
    for label, uid_text in (('teen', _sr_teen), ('grown', _sr_grown)):
        if not re.search(rf'\[interaction\][^\n]*uuid={uid_text} [^\n]*squeeze eased;', window):
            return f'{label} must ease out of GRIP squeeze for spring rebound'
        if not re.search(rf'\[interaction\][^\n]*uuid={uid_text} [^\n]*squeeze tear;', window):
            return f'{label} sustained squeeze must open vertical skin clefts'
        if not re.search(rf'\[body\][^\n]*uuid={uid_text} [^\n]*squeeze_vomit ', window):
            return f'{label} sustained squeeze must spit filling from mouth'
    if not re.search(rf'\[body\][^\n]*uuid={_sr_baby} [^\n]*squeeze death burst;', window):
        return 'baby bay must cross state-driven squeeze death burst'
    if not re.search(rf'\[body\][^\n]*uuid={_sr_baby} [^\n]*death settled into remains; [^\n]*internal=squeeze category=crushed', window):
        return 'dead squeezed baby must settle into one crushed remains with squeeze cause'
    if not re.search(rf'\[interaction\][^\n]*uuid={_sr_roll} [^\n]*roll started; [^\n]*from_supine=true [^\n]*start_angle=90\b', window):
        return 'roll Marisa must hand over from SUPINE into ROLL at start_angle=90 with zero snap'
    m = re.search(rf'\[motor\][^\n]*uuid={_sr_roll} [^\n]*operation roll settled reason=upright ticks=(\d+) angle=(-?\d+) turns=([-\d.]+)', window)
    if not m:
        return 'roll Marisa must settle upright through BodyRoll'
    end_angle = int(m.group(2))
    if abs(end_angle) % 360 != 0 or abs(float(m.group(3))) < 0.9:
        return f'roll must complete at least ~1 turn and finish upright at a multiple of 360, got angle={end_angle} turns={m.group(3)}'
    return None


add('squeeze_roll', 'meadow', '挤压裂痕、吐馅、致死塌陷与推滚：幼体、半大与成体', '捏的形变、裂痕、吐馅、致死与推滚',
    '四间互相隔开的测试间（70 视野、平视正常持握距离）：第一间在亲油旁久捏幼体灵梦直至越过致死线，看脸皮上横着的裂痕渗馅、鼓腮后分三下挤出连着的馅团、嘴角到下巴沾馅、爆裂塌陷闭眼瘫软挂在手里、提示已死并放下成单一遗体；'
    '第二间久捏半大灵梦、第三间久捏戴帽成体魔理沙，看甩辫挣扎、竖着的裂痕逐级加深渗馅与一次次挤出馅团，放下后仍活着可照料；手上沾的馅放下后还在，半大那间墙角有水池，站进去就洗掉；'
    '最后转到白地毯独立滚道，放倒另一只魔理沙并推滚过台阶抵墙翻正。',
    '约 91 秒', [
        *_sr_bay(-18), *_sr_bay(-6), *_sr_bay(6),
        # A basin a block deep in the corner of bay 2, to wash the hands in.
        box(-10, -2, 1, -7, -2, 4, 'minecraft:smooth_stone'),
        box(-9, -1, 2, -8, -1, 3, 'minecraft:water'),
        # Bay 4: carpeted upper platform (x=15..18, y=1.0625) dropping onto lower carpet course (x=19..20, y=0.0625) into brick wall (x=21).
        box(13, -1, -3, 23, -1, 5, 'minecraft:smooth_stone'),
        box(13, 0, -3, 23, 4, 5, 'minecraft:air'),
        box(13, 0, -3, 13, 2, 5, 'minecraft:smooth_stone'),
        box(15, 0, -2, 18, 0, 3, 'minecraft:smooth_stone'),
        box(15, 1, -2, 18, 1, 1, 'minecraft:white_carpet'),
        box(19, 0, -2, 20, 0, 1, 'minecraft:white_carpet'),
        box(21, 0, -2, 21, 1, 1, 'minecraft:stone_bricks'),
        yk('reimu', -18.0, 0.0, 'sr_baby', uuid=uid('squeeze_roll', 'baby'), stage='baby', label='幼体·挤压致死', lead=True, yaw=90,
           boldness=20, attachment=90, intelligence=60, self_control=80, kin=kin_of(Mother=uid('squeeze_roll', 'kin')), extra=_CALM),
        yk('reimu', -16.2, 0.0, 'sr_kin', uuid=uid('squeeze_roll', 'kin'), stage='adult', label='亲油·目睹', yaw=90,
           boldness=40, attachment=95, intelligence=60, self_control=60, extra=_CALM),
        yk('reimu', -6.0, 0.0, 'sr_teen', uuid=uid('squeeze_roll', 'teen'), stage='teen', label='半大·裂口吐馅', yaw=90,
           boldness=75, attachment=90, intelligence=60, self_control=35, extra=_CALM),
        yk('marisa', 6.0, 0.0, 'sr_grown', uuid=uid('squeeze_roll', 'grown'), stage='adult', label='成体·裂口吐馅', yaw=90,
           boldness=80, attachment=90, intelligence=60, self_control=35, extra=_CALM),
        *own('sr_baby'), *own('sr_teen'), *own('sr_grown')],
    env=DAY, vantage=(18.9, 2.8, 180, 10, 1.45),
    smoke=dict(ticks=1985, commands=_sr_cmds, verify=_squeeze_roll_check,
               allow_fate=[dict(kind='death', who=f'uuid={_sr_baby} ',
                                why='bay 1 squeezes baby reimu until state-driven squeeze death burst and puts down the single crushed remains')],
               expect=[r'\[interaction\][^\n]*squeeze started;',
                       rf'\[interaction\][^\n]*uuid={_sr_teen} [^\n]*squeeze tear;',
                       rf'\[body\][^\n]*uuid={_sr_teen} [^\n]*squeeze_vomit ',
                       rf'\[interaction\][^\n]*uuid={_sr_grown} [^\n]*squeeze tear;',
                       rf'\[body\][^\n]*uuid={_sr_grown} [^\n]*squeeze_vomit ',
                       rf'\[body\][^\n]*uuid={_sr_baby} [^\n]*squeeze death burst;',
                       rf'\[body\][^\n]*uuid={_sr_baby} [^\n]*death settled into remains; [^\n]*internal=squeeze category=crushed',
                       rf'\[interaction\][^\n]*uuid={_sr_roll} [^\n]*roll started; [^\n]*from_supine=true [^\n]*start_angle=90\b',
                       rf'\[motor\][^\n]*uuid={_sr_roll} [^\n]*operation roll settled reason=upright '],
               forbid=[r'\[body\][^\n]* invariant\b',
                       rf'\[body\][^\n]*uuid={_sr_teen} [^\n]*death settled\b',
                       rf'\[body\][^\n]*uuid={_sr_grown} [^\n]*death settled\b',
                       rf'\[body\][^\n]*uuid={_sr_roll} [^\n]*death settled\b',
                       rf'\[threat\][^\n]*uuid={_sr_roll} [^\n]*struck ']))


# ====================================================================================================== squeezed hard, it may wet itself (MD-77)
_sl_baby = _uuid_text('squeeze_leak', 'baby')
_sl_young = _uuid_text('squeeze_leak', 'young')
_sl_grown = _uuid_text('squeeze_leak', 'grown')


def _sl_hold(t0, cx, role, urine, hold_ticks, soft=75):
    """Lift in the owner's hands, a soft hold, a squeeze of ``hold_ticks``, ease, a soft hold of ``soft`` ticks again, set down to one side and a
    look down at what lies below the place where it was held. The bladder is filled only as the hand takes it: left full on the ground it would simply have
    gone where it stood."""
    target = sel(role)
    squeeze = t0 + 140
    return [
        (t0, f'execute positioned ~{cx - 1.5} ~0 ~0 run yukkuri scenario tool_operator move'),
        # It has been strolling about its bay until now: back within the hand's reach.
        (t0 + 1, f'execute positioned ~{cx} ~ ~0 run tp {target} ~ ~ ~'),
        (t0 + 2, f'yukkuri scenario tool_operator look {target}'),
        (t0 + 20, f'yukkuri scenario care_click {target} lift'),
        (t0 + 20, set_status(role, 'urine', urine)),
        (t0 + 76, 'execute at @p rotated ~ 0 positioned ^ ^0 ^2.0 run yukkuri scenario tool_operator look_pos'),
        (squeeze, f'yukkuri scenario care_click {target} hand_squeeze'),
        (squeeze + hold_ticks, f'yukkuri scenario care_click {target} hand_ease'),
        (squeeze + hold_ticks, f'execute at {target} positioned over motion_blocking run summon minecraft:marker ~ ~ ~ {{Tags:["{role}_below"]}}'),
        (squeeze + hold_ticks + soft - 15, f'execute positioned ~{cx + .3} ~0 ~1.8 run yukkuri scenario tool_operator look_pos'),
        (squeeze + hold_ticks + soft, f'yukkuri scenario care_click {target} hand_end'),
        (squeeze + hold_ticks + soft + 1, set_status(role, 'urine', 10)),
        # Hands empty again: the head bows to what came out, which is already drying, then the eyes follow the body.
        (squeeze + hold_ticks + soft + 24, f'execute at @e[type=minecraft:marker,tag={role}_below] run yukkuri scenario tool_operator look_pos'),
        (squeeze + hold_ticks + soft + 25, f'kill @e[type=minecraft:marker,tag={role}_below]'),
        *_eyes_after(role, squeeze + hold_ticks + soft + 70, 90),
    ]


def _eyes_after(role, t0, ticks):
    """The one that was put down gets away or crumples: the eyes stay on it for this long."""
    return [(t, f'yukkuri scenario tool_operator look {sel(role)}') for t in range(t0, t0 + ticks, 12)]


_sl_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign('sl_baby', 'sl_young', 'sl_grown'),
    # Bay 1: a baby taken into the palm and kneaded, as full as the others: a soft hold, nothing comes of it.
    (10, 'execute positioned ~-13.5 ~0 ~0 run yukkuri scenario tool_operator move'),
    (12, f'yukkuri scenario tool_operator look {sel("sl_baby")}'),
    (30, f'yukkuri scenario care_click {sel("sl_baby")} rub'),
    # Filled once it is in the palm: with a full bladder on the ground it is too busy to be taken up.
    (30, set_status('sl_baby', 'urine', 95)),
    (190, set_status('sl_baby', 'urine', 10)),
    # Bay 2: a timid young one squeezed for a while, then held softly until what ran down it has faded.
    *_sl_hold(200, 0, 'sl_young', 100, 80, 770),
    # Bay 3: a grown, proud one squeezed very long: it holds out for many seconds.
    *_sl_hold(1500, 12, 'sl_grown', 100, 300),
    (2330, 'yukkuri scenario tool_operator leave'),
]


def _squeeze_leak_check(window, trace):
    def leaks(who):
        return re.findall(rf'\[leak\][^\n]*uuid={who} [^\n]*stimulus=(\w+) result=flow', window)
    if not re.search(rf'\[interaction\][^\n]*uuid={_sl_baby} [^\n]*operation started;[^\n]*pose=LIFT', window):
        return 'The baby was never taken into the palm'
    if leaks(_sl_baby):
        return f'A kneaded baby must not wet itself: {leaks(_sl_baby)}'
    for who in (_sl_young, _sl_grown):
        if not re.search(rf'\[interaction\][^\n]*uuid={who} [^\n]*squeeze started;', window):
            return f'{who} was never squeezed'
        if not re.search(rf'\[leak\][^\n]*uuid={who} [^\n]*stimulus=squeeze result=(?:dry|flow) ', window):
            return f'The squeeze of {who} never asked the bladder'
        if who == _sl_grown and re.search(rf'\[leak\][^\n]*uuid={who} [^\n]*squeezed=(?:[1-7]?\d) [^\n]*result=flow', window):
            return 'A grown one must hold out longer than four seconds'
        if leaks(who) not in ([], ['squeeze']):
            return f'{who} may leak once, under the squeeze only: {leaks(who)}'
        if leaks(who):
            flow = re.search(rf'\[leak\][^\n]*uuid={who} [^\n]*result=flow [^\n]*pressure=([\d.]+) -> ([\d.]+) released=([\d.]+)', window)
            before, after, out = (float(g) for g in flow.groups())
            if abs(before - after - out) > .01 or out <= 0:
                return f'The bladder must lose what came out: {before} -> {after} released={out}'
            if not re.search(rf'\[needs\][^\n]*uuid={who} [^\n]*puddle placed', window):
                return f'{who} flowed without a puddle below'
            if not re.search(rf'\[leak\][^\n]*uuid={who} [^\n]*self_reaction ', window):
                return f'{who} never took in that it had leaked'
            # It happens to it: the answer waits until it is out of the hand.
            if window.index('self_reaction ', flow.end()) < window.index('operation ended', flow.end()):
                return f'{who} answered its leak in the hand'
            if re.search(rf'uuid={who} [^\n]*(?:pee_leak_shrug|release_puff)', window):
                return f'{who} turned on the hand that had just crushed it'
    # Each squeeze is a chance, so either may hold out; both holding out this full would mean the squeeze is not asking in earnest.
    if not leaks(_sl_young) and not leaks(_sl_grown):
        return 'Neither squeezed body gave way'
    return hand_timeline.verify('squeeze_leak', window, trace)


add('squeeze_leak', 'meadow', '捏狠了会漏尿：揉着的赤油、胆小的子油、要强的成体', '挤压漏尿：脸不变，皮肤上一道尿，水滩，放下之后',
    '三间互相隔开的测试间，三只都憋得很满。第一间把赤油拿到手心里揉，不会漏；第二间双手拿起胆小的子油按住左键捏：它挤着眼哭喊，捏狠了身下淌出一道黄色的尿、脚下的地上积一滩，脸还是原来那张；尿在身上留约 40 秒，再一级一级淡掉；放下以后才按年龄与性格哭或害臊；'
    '第三间久捏要强的成体魔理沙：先挤着眼忍，捏久了张嘴哭喊，要捏得很久（好几秒）才可能失守；从头到尾不冲你发火。松开左键后继续轻拿着，右键放下，它先逃开或缩成一团。',
    '约 1 分钟', [
        *_sr_bay(-12), *_sr_bay(0), *_sr_bay(12),
        yk('reimu', -12.0, 0.0, 'sl_baby', uuid=uid('squeeze_leak', 'baby'), stage='baby', label='赤油·揉一揉', lead=True, yaw=90,
           boldness=30, attachment=90, intelligence=40, self_control=10, urine=10, extra=_CALM),
        yk('reimu', 0.0, 0.0, 'sl_young', uuid=uid('squeeze_leak', 'young'), stage='child', label='子油·胆小', yaw=90,
           boldness=10, attachment=90, intelligence=40, self_control=5, friendliness=60, urine=10, energy=30, extra=_CALM),
        yk('marisa', 12.0, 0.0, 'sl_grown', uuid=uid('squeeze_leak', 'grown'), stage='adult', label='成体·要强', yaw=90,
           boldness=70, attachment=30, intelligence=60, self_control=45, friendliness=20, urine=10, energy=20, extra=_CALM),
        *own('sl_baby'), *own('sl_young'), *own('sl_grown')],
    env=DAY, vantage=(0, 3, 180, 20),
    smoke=dict(ticks=2350, commands=_sl_cmds, verify=_squeeze_leak_check, verify_trace=True,
               expect=[rf'\[interaction\][^\n]*uuid={_sl_young} [^\n]*squeeze started;',
                       rf'\[leak\][^\n]*stimulus=squeeze result=flow ',
                       rf'\[interaction\][^\n]*uuid={_sl_grown} [^\n]*squeeze started;'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b',
                       rf'\[leak\][^\n]*uuid={_sl_baby} [^\n]*result=flow ']))


# ====================================================================================================== squeezed harder and harder (MD-86)
_sp_reimu = _uuid_text('squeeze_pain', 'reimu')
_sp_table = _uuid_text('squeeze_pain', 'table')
_sp_baby = _uuid_text('squeeze_pain', 'baby')


def _sp_hold(t0, cx, role, long=130):
    """A stranger's hands: a soft hold, then three squeezes, each longer than the one before, with a breath between; put down, and what it does then."""
    target = sel(role)
    out = [
        (t0, f'execute positioned ~{cx - 1.5} ~0 ~0 run yukkuri scenario tool_operator move'),
        (t0 + 2, f'yukkuri scenario tool_operator look {target}'),
        (t0 + 20, f'yukkuri scenario care_click {target} stranger_lift'),
        (t0 + 60, 'execute at @p rotated ~ 0 positioned ^ ^0 ^2.0 run yukkuri scenario tool_operator look_pos'),
    ]
    at = t0 + 110
    for squeeze, rest in ((24, 60), (60, 70), (long, 80)):
        out += [(at, f'yukkuri scenario care_click {target} hand_squeeze'), (at + squeeze, f'yukkuri scenario care_click {target} hand_ease')]
        at += squeeze + rest
    return out + [
        (at, f'execute positioned ~{cx + .3} ~0 ~1.8 run yukkuri scenario tool_operator look_pos'),
        (at + 15, f'yukkuri scenario care_click {target} hand_end'),
        *_eyes_after(role, at + 24, 150),
    ]


_sp_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_sp_hold(10, -12, 'sp_reimu'),
    *_sp_hold(740, 0, 'sp_table'),
    *_sp_hold(1470, 12, 'sp_baby', 90),
    (2160, 'yukkuri scenario tool_operator leave'),
]


def _squeeze_pain_check(window, trace):
    for who in (_sp_reimu, _sp_table, _sp_baby):
        if len(re.findall(rf'\[interaction\][^\n]*uuid={who} [^\n]*squeeze started;', window)) != 3:
            return f'{who} was not squeezed three times'
        if not re.search(rf'\[leak\][^\n]*uuid={who} [^\n]*stimulus=squeeze result=(?:dry|flow) ', window):
            return f'The squeeze of {who} never asked the bladder'
        released = re.search(rf'\[interaction\][^\n]*uuid={who} [^\n]*grip released [^\n]*variant=(\w+)', window)
        if not released or released.group(1) not in ('run', 'tremble', 'shaken'):
            return f'{who} must get away or crumple when it is put down'
    # The faces, clips and moments of the original, none lost, and no angry face in the hand that hurts it.
    return hand_timeline.verify('squeeze_pain', window, trace)


add('squeeze_pain', 'meadow', '越捏越疼：胆大的灵梦、被炉魔理沙、赤油', '捏在手里的疼：挤着眼忍、张嘴哭喊、喘、鼓腮忍吐、吐馅，放下后先逃开',
    '三间互相隔开的测试间，三只都不认得你，前两只胆大。拿起来，按住左键捏三次，一次比一次久，中间松一松。胆大的先挤着眼抿嘴忍，捏得久了张嘴哭喊，挣扎一阵喘一阵；'
    '捏得很久时馅涌上来，瞪着白眼鼓着腮忍，然后吐出来。放下后先跑开或缩成一团发抖，不会当场骂你。',
    '约 1 分钟', [
        *_sr_bay(-12), *_sr_bay(0), *_sr_bay(12),
        yk('reimu', -12.0, 0.0, 'sp_reimu', uuid=uid('squeeze_pain', 'reimu'), stage='adult', label='胆大的灵梦', lead=True, yaw=90,
           boldness=88, attachment=30, intelligence=50, self_control=45, friendliness=25, urine=5, energy=90, extra=_CALM),
        yk('marisa', 0.0, 0.0, 'sp_table', uuid=uid('squeeze_pain', 'table'), stage='adult', form='KOTATSU_MARISA', label='被炉魔理沙', yaw=90,
           boldness=70, attachment=40, intelligence=50, self_control=40, friendliness=30, urine=5, energy=90, extra=_CALM),
        yk('reimu', 12.0, 0.0, 'sp_baby', uuid=uid('squeeze_pain', 'baby'), stage='baby', label='赤油', yaw=90,
           boldness=30, attachment=60, intelligence=40, self_control=10, urine=5, energy=90, extra=_CALM)],
    env=DAY, vantage=(0, 3, 180, 20),
    smoke=dict(ticks=2180, commands=_sp_cmds, verify=_squeeze_pain_check, verify_trace=True,
               expect=[rf'\[interaction\][^\n]*uuid={_sp_reimu} [^\n]*squeeze eased;', rf'\[interaction\][^\n]*uuid={_sp_table} [^\n]*squeeze eased;'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))
