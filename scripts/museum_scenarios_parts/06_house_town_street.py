# ====================================================================================================== house (anchor: the middle of the room)
def house_pair(sid='house_pair', ax=-1, bx=1, dz=1):
    """A mated pair: each writes the other as Partner (strangers would greet as first_meet and be refused as a pair)."""
    a, b = uid(sid, 'a'), uid(sid, 'b')
    return [yk('house_marisa', ax, dz, 'a', uuid=a, yaw=180, lead=True, kin=kin_of(Partner=b), **pair_ready()),
            yk('house_reimu', bx, dz, 'b', uuid=b, yaw=180, kin=kin_of(Partner=a), **pair_ready())]


HOUSE_ACTIVITY = 'yukkuri household activity 24000 false true'
add('house_empty', 'house', '空屋住人一天后，家油搬进来', '空屋住人一天后，家油搬进来', '屋里没有家油：按“模拟人类活动”相当于住了一天（落下絮尘和食屑），随后有一只家油搬进来、选墙角、筑巢',
    '搬入几十秒，筑巢数分钟', [say('按 M，在「实用」页选“模拟人类活动”，再用“推进”快进。', 'gold')], env=DAY, vantage=(0, 8, 180, 10),
    reads=[('读家油现状', 'yukkuri household status')])
add('house_pair', 'house', '一对家油挑墙角叼絮筑窝', '一对家油挑墙角叼絮筑窝', '从夜晚开始，屋内已有真实人类活动留下的絮尘和食屑：家油挑墙角、叼絮铺窝、储食；按“正午”对照白天躲窝休息',
    '数分钟（可倍速）', [*house_pair(), HOUSE_ACTIVITY], env={'time': 'night'}, vantage=(0, 5, 180, 15, 0),
    reads=[('读家油现状', 'yukkuri household status')],
    smoke=dict(ticks=6000, expect=[r'\[house\][^\n]* corner chosen site=', r'\[house\][^\n]* deposit home='],
               forbid=[r'\[body\][^\n]* invariant']))

HNEST = 'mcyukkuri:house_dust_nest{Materials:6,Food:8,Arrivals:2,Entrance:"south"%s}'
add('house_eggs', 'house', '窝脏了，家油把卵叼去新窝', '窝脏了，家油把卵叼去新窝', '先建立真实卵生胎次，再让原窝变脏（Dirt 8）；东侧有一个干净新窝，家油逐只叼卵搬过去照看',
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
    env=DAY, vantage=(2, 1, 190, 25, 0),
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
    '在它求食时往食盆里放苹果，看它去吃。',
    '约十几秒走过去；看见空盆后几秒求食', [
        box(-4, 0, 0, -3, 2, 0, 'minecraft:oak_planks'), box(-4, 0, -1, -4, 2, -1, 'minecraft:oak_planks'),
        block(-3, 0, -1, 'mcyukkuri:food_bowl'),
        yk('reimu', -3, 3, 'empty_pet', uuid=uid('pet_food_empty', 'empty_pet'), lead=True, yaw=180, nutrition=38), *own('empty_pet'),
    ], env=DAY, vantage=(-3, 5, 180, 25, 0),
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
    env=DAY, vantage=(-3, 11, -135, 15, 0), reads=[('读院宠归属与住所', f'yukkuri status {sel("return_pet")} raw')])

_doll_comfort = 'doll_comfort_sleep'
add(_doll_comfort, 'house', '孤单宠物蹭布偶并面向它入睡', '孤单宠物蹭布偶并面向它入睡',
    '傍晚的屋里隔着木板墙分成左右两边。左侧孤单的灵梦宠物（依恋 85、亲近需求 80）身边没有熟识同伴，'
    '走到窝旁的灵梦布偶边蹭脸得到少许安抚，随后回窝面向布偶睡下；同侧另一只胆大低依恋的灵梦不理会布偶。'
    '右侧有伴的魔理沙身旁既有布偶也有熟识同伴，只去蹭真实同伴而不蹭布偶。',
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
    '四角分别是玩家的宠物、胆大的饥饿流浪油、胆小的聚落成员、胆大的独居野生油。空手站定，转身观察迎人、辱骂索食、退避与停看。',
    '站在四只之间，等它们自己选', [
    *shed(-4, -7), *shed(-4, 7, half=1),
    # Headless observers are markers. Give the shy pair a stationary stranger in view.
    'execute if entity @s[type=minecraft:marker] run ' + human('caretaker_sister', 0, 0, 'identity_listener', 0)[:-1] + ',NoAI:1b}',
    yk('reimu', -4, -4, 'identity_pet', label='灵梦', nutrition=90, social_wait=0, lead=True),
    *own('identity_pet'),
    f'yukkuri status relate {sel("identity_pet")} @s 30',
    yk('marisa', -4, 4, 'identity_stray', label='魔理沙', nutrition=38, social_wait=0,
       boldness=95, friendliness=40, self_control=40,
       extra='YukkuriPet:{TownRoots:1b}'),
    yk('patchouli', 4, -4, 'identity_settlement', label='帕秋莉', social_wait=0, boldness=40),
    f'yukkuri scenario community {sel("identity_settlement")} {sel("identity_settlement")}',
    yk('chen', 4, 4, 'identity_family', label='橙', social_wait=0, boldness=95)],
    env=DAY, vantage=(0, 0),
    late=[home('identity_pet', -4, -7), home('identity_stray', -4, 7)],
    give=['mcyukkuri:field_notebook', 'minecraft:apple 4'],
    note='魔理沙开口后可直接喂，或按互动键开轮盘，在「问话」中选「拒绝请求」。也可走开，等它停止请求。清场重开后可手持苹果走近，对照诱食接手。提高信任后还可收养魔理沙，或用轮盘「打理与名分」对灵梦选择「弃养」。',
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

_PRAISE_HINT = '宠物自己做对且饲主在旁看见时，头上会出现约 4 秒的「？」：这时空手摸它就是夸奖。'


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
     r'\[lesson\] marisa [^\n]*bowl skipped for loose food'],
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
    {'time': 'night'}, (0, 9, 180, 12),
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
    env=DAY, vantage=(5, 8), give=['mcyukkuri:field_notebook', 'mcyukkuri:badge_handbook'],
    reads=[('读数数技能', f'data get entity {sel("counter")} YukkuriSkills'),
           ('读养育经历', f'data get entity {sel("counter")} YukkuriLife.Personality')])

add('skills_magnifier', 'town', '望远镜看技能行', '望远镜看技能行',
    '依次用望远镜看三只宠物。灵梦有等待★和如厕✓，魔理沙能数到六所以有数数✓，橙尚无技能。田野手册的技能页会写明等级和数数上限。',
    '随时', [
        yk('reimu', -3, 0, 'trained', stage='child', label='等待和如厕', skills={'wait': 9, 'toilet': 5}, cap=2, lead=True), *own('trained'),
        yk('marisa', 0, 0, 'counting', stage='child', label='数到六', cap=6), *own('counting'),
        yk('chen', 3, 0, 'untrained', stage='child', label='尚无技能', cap=2), *own('untrained')],
    env=DAY, vantage=(0, 6), give=['minecraft:spyglass', 'mcyukkuri:field_notebook'],
    smoke=dict(ticks=100, expect=[], forbid=[r'\[body\][^\n]* invariant\b']),
    reads=[(f'读{name}', f'data get entity {sel(actor)} YukkuriSkills') for name, actor in (
        ('等待和如厕', 'trained'), ('数到六', 'counting'), ('尚无技能', 'untrained'))])

add('skills_got_it', 'town', '如厕后学会了', '如厕后学会了',
    '灵梦离如厕二级还差一点，有便意，旁边就是沙厕。等它自己用完沙厕，留意欢跳、闪光、台词和操作栏提示，再用田野手册查看学会记录。',
    '约 10 秒', [
        block(0, 0, 0, 'mcyukkuri:yukkuri_toilet'),
        yk('reimu', 0, 2, 'learner', uuid=uid('skills_got_it', 'learner'), bladder=80, self_control=100, lead=True,
           skills={'toilet': 4}), *own('learner')],
    env=DAY, vantage=(0, 5), give=['mcyukkuri:field_notebook', 'minecraft:spyglass'],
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


def _rule_owner(mask):
    pet = sel('rule_pet')
    return [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
            (10, f'yukkuri scenario owner_at {pet} watch'),
            (11, f'yukkuri scenario house_rules {pet} {mask}')]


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
                  'prostrate': '-', 'shiver': '-|rule_wait', 'peek': '-', 'hope': '-', 'stiff': '-', 'glare_away': '-', 'punished': 'scolded|hurt_plea', 'forgiven': 'rule_thanks|sukkiri_boast_praised|rule_boast_praised', 'withdraw': '-',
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
    if not re.search(rf'\[badge\][^\n]*uuid={b_uuid} [^\n]*beat=rule_{expected_beat} face=\S+', window):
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
_rule_songs = _rule_owner(3) + [(11, f'data modify entity {_rule_bystander} {OWNED}.Owner set from entity @p[name=MuseumOperator,distance=..16] UUID'),
                               (12, f'yukkuri scenario owner_at {_rule_pet} watch'),
                               (12, f'yukkuri scenario house_rules {_rule_bystander} 3'),
                               (13, f'yukkuri scenario owner_at {_rule_pet} away'),
                               (13, 'scoreboard players set #rule_scold museum 0'), (13, 'scoreboard players set #rule_armed museum 0'),
                               (13, 'scoreboard players set #rule_heard museum 0')]
# The observer returns during an actual song (the pet has by then broken the rule). The catch is the pet's to show: the scold comes
# about 280 ticks after the catch is on record (the startle, the mutter and the small excuse are over, the pet stands stiff), then the
# observer stays through the rest of the penance (the owner's answer, the settled posture) and leaves 560 ticks after the scold.
for _tick in range(100, 6400, 20):
    _rule_songs += [
        # The urge the song reads stays at full pressure until the pet has broken the rule: a leisure session of another kind (an exercise)
        # must not spend the boredom first, and every ten seconds the pet is rested for the next one (a dance, an exercise and a song it
        # holds back each cost it 30 seconds: a song after the first 2400 ticks finds the bystander at its own leisure, and a late one
        # finds the scene over before the scold). The beat itself (the song, the catch) is left to the pet.
        *((_tick, f'execute if score #rule_armed museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run data modify entity {_rule_pet} YukkuriDailyLife.{_need} set value {_value}')
          for _need, _value in (('Boredom', 100), *([('Cooldown', 0)] if _tick % 200 == 100 else []))),
        # The observer first stands behind the pet and faces away, near enough to hear (a song carries 14 blocks): the pet does not see them,
        # so it knows nothing and goes on singing. About 40 ticks later the observer turns up in front of it, near enough to be seen.
        (_tick, f'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} store success score #rule_heard museum run yukkuri scenario owner_at {_rule_pet} hear'),
        (_tick + 1, 'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 1.. run scoreboard players add #rule_heard museum 1'),
        # Keep the bystander in clear courtyard view (outside Reimu's personal guard radius) right before the catch.
        (_tick + 1, f'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 3 at {_rule_pet} run tp @e[tag={tag("rule_bystander")},distance=3.0..,limit=1] ~-2.2 ~ ~1.5 facing entity {_rule_pet} eyes'),
        (_tick + 2, f'execute if score #rule_armed museum matches 0 if score #rule_heard museum matches 4.. if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick, f'execute if score #rule_armed museum matches 26.. if score #rule_scold museum matches 0 store result score #rule_scold museum run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 1, f'execute if score #rule_armed museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing",Guilt:"EXPOSED"}} run scoreboard players set #rule_armed museum 1'),
        (_tick + 2, 'execute if score #rule_armed museum matches 1.. run scoreboard players add #rule_armed museum 1'),
        (_tick + 3, 'execute if score #rule_scold museum matches 1.. run scoreboard players add #rule_scold museum 1'),
        (_tick + 4, 'execute if score #rule_scold museum matches 28.. run yukkuri scenario tool_operator leave')]
_rule_songs.append((6450, 'yukkuri scenario tool_operator leave'))

def _song_hold_verify(window):
    tempted = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*tempted rule=no_singing [^\n]* choice=HOLD watched=true', window)
    if not tempted:
        return 'Missing tempted rule=no_singing choice=HOLD watched=true while the owner stands in front'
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


_rule_hold_cmds = _rule_owner(3) + [(100, f'data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100')]
for _tick in range(120, 3000, 20):
    _rule_hold_cmds.append((_tick, f'data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100'))
    # The owner keeps standing in front of it wherever it strolls, and it is rested for its next leisure every ten seconds: which
    # pastime it takes is its own roll (song, exercise or dance), so the song needs several turns to come up.
    _rule_hold_cmds.append((_tick + 1, f'yukkuri scenario owner_at {_rule_pet} near'))
    if _tick % 200 == 0:
        _rule_hold_cmds.append((_tick + 2, f'data modify entity {_rule_pet} YukkuriDailyLife.Cooldown set value 0'))
_rule_hold_cmds.append((3150, 'yukkuri scenario tool_operator leave'))

for _sid, _title, _hint, _control in (
        ('rule_song_hold', '禁止唱歌：想唱又憋回去', '在互动轮盘中心的档案窗家规页勾选「不准唱歌」，面对灵梦，看它露出忍住的表情并乖乖自言自语憋回去。', 95),
        ('rule_song_sneak', '禁止唱歌：主人不在偷偷唱', '勾选「不准唱歌」，离开院子。听到歌时先绕到灵梦背后听着：它没看见你，不知道自己露馅，会照常唱下去；等你走到它面前被它看见，它才会立刻停歌惊住，随后小声辩嘟、绷着脸认错发抖，等你发落。旁观的大胆魔理沙看见同伴被抓挨训也会咽口水老实下来，小幅提升服从度与恐惧。', 20)):
    _extra_actors = ([yk('marisa', -2, 1, 'rule_bystander', label='旁观的大胆同伴', boldness=80, self_control=35,
                         nutrition=85, extra='YukkuriDailyLife:{Boredom:0,Cooldown:2400}'),
                      *own('rule_bystander'), home('rule_bystander', -2, 1)] if _sid == 'rule_song_sneak' else [])
    _hold_smoke = dict(
        ticks=3200, commands=_rule_hold_cmds, verify=_song_hold_verify,
        expect=[r'\[rules\][^\n]*tempted rule=no_singing [^\n]*choice=HOLD watched=true',
                r'\[rules\][^\n]*held rule=no_singing\b',
                r'\[rules\][^\n]*hold reaction rule=no_singing beat=hold_\S+ face=\S+ line=rule_hold(?:_song)? shown=true',
                r'\[rules\][^\n]*hold speech rule=no_singing beat=hold_\S+ event=\S+ spoken=true'],
        forbid=[r'\[rules\][^\n]*breach rule=no_singing\b',
                r'\[rules\][^\n]*muffled (?:hum|note)\b',
                r'\[daily\][^\n]*session started kind=SING\b',
                r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'])
    _sneak_smoke = dict(
        ticks=6500, commands=_rule_songs, verify=_song_discipline, verify_trace=True,
        forbid=[r'\[rules\][^\n]*caught rule=no_singing evidence=confession', r'penance abandoned',
                r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
        expect=[r'\[rules\][^\n]*breach rule=no_singing watched=false', r'\[rules\][^\n]*owner evidence kind=HEARD_ACT rule=no_singing',
                r'\[rules\][^\n]*caught rule=no_singing evidence=sight'])
    add(_sid, 'town', _title, _title, _hint, '约 1～3 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, self_control=_control, boldness=85,
                          extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet'), home('rule_pet', 0, -4), *_extra_actors], env=DAY, vantage=(0, 4),
        smoke=_sneak_smoke if _sid == 'rule_song_sneak' else _hold_smoke)

def _behind_sneak_verify(window):
    saw = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing', window)
    if not saw:
        return 'Owner sneaking behind singing pet must record SAW_SECRET_ACT evidence'
    pet, saw_t = saw[1], int(saw[2])
    caught = re.search(rf'\[rules\][^\n]*uuid={pet} t=(\d+) [^\n]*caught rule=no_singing evidence=scold', window)
    if not caught:
        return 'Calling/scolding after sneaking behind must catch the singing pet'
    catch_t = int(caught[1])
    if catch_t - saw_t < 20:
        return f'Sneaking behind must stay unnoticed before scold (saw={saw_t}, caught={catch_t})'
    if re.search(rf'\[rules\][^\n]*uuid={pet} t=\d+ [^\n]*caught rule=no_singing evidence=sight', window):
        return 'Sneaking owner behind the pet must never count as sight'
    stops = [int(m[1]) for m in re.finditer(rf'\[daily\][^\n]*uuid={pet} t=(\d+) [^\n]*session stopped kind=SING', window)]
    if not stops or stops[0] < catch_t or stops[0] - catch_t > 3:
        return f'Song must keep going while sneaked up on and stop within 3 ticks of scold ({catch_t}), got {stops[:2]}'
    return None

_behind_sneak_cmds = _rule_owner(3) + [
    (12, f'yukkuri scenario owner_at {_rule_pet} watch'),
    (13, f'yukkuri scenario owner_at {_rule_pet} away'),
    (13, 'scoreboard players set #bs_step museum 0'),
]
for _tick in range(100, 6400, 20):
    _behind_sneak_cmds += [
        (_tick, f'execute if score #bs_step museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100'),
        (_tick, f'execute if score #bs_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run yukkuri scenario tool_operator sneak true'),
        (_tick, f'execute if score #bs_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} store success score #bs_step museum run yukkuri scenario owner_at {_rule_pet} behind'),
        (_tick + 1, 'execute if score #bs_step museum matches 1.. run scoreboard players add #bs_step museum 1'),
        (_tick + 2, f'execute if score #bs_step museum matches 4 run yukkuri scenario tool_operator sneak false'),
        (_tick + 3, f'execute if score #bs_step museum matches 4 run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 4, 'execute if score #bs_step museum matches 40 run yukkuri scenario tool_operator leave'),
    ]
_behind_sneak_cmds.append((6450, 'yukkuri scenario tool_operator leave'))

add('rule_behind_sneak', 'house', '禁止唱歌：潜行绕后不被发现', '潜行绕后不被发现',
    '勾选「不准唱歌」后潜行绕到灵梦背后：它看不见也听不见脚步，只记主人见闻，歌照常唱；直到你开口训斥才立刻停歌被抓。', '约 1～2 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, self_control=20, boldness=85,
                          extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=6500, commands=_behind_sneak_cmds, verify=_behind_sneak_verify,
               expect=[r'\[rules\][^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing',
                       r'\[rules\][^\n]*secret act interrupted by=scold rule=no_singing'],
               forbid=[r'caught rule=no_singing evidence=sight', r'penance abandoned']))

def _naive_justify_verify(window):
    begin = re.search(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*penance begin entrance=BOAST rule=no_singing ', window)
    if not begin:
        return 'Missing non-brood Entrance.BOAST for bold selfish low-obedience singer'
    pet = begin[1]
    beats = _penance_beats(window, 'BOAST', 'no_singing', pet)
    names = [b[1] for b in beats]
    for needed in ('boast_show', 'boast_expect', 'forgiven'):
        if needed not in names:
            return f'Missing {needed} beat in non-brood naive justify penance: {names}'
    for needed_line in ('rule_boast', 'rule_boast_ask', 'rule_boast_praised'):
        if not any(b[3] == needed_line and b[4] == 'true' for b in beats):
            return f'Missing voiced line {needed_line} in {beats}'
    if not re.search(rf'\[rules\][^\n]*uuid={pet} [^\n]*penance end outcome=forgiven entrance=BOAST rule=no_singing', window):
        return 'Patting naive self-justifying pet must end forgiven'
    return None

_naive_justify_cmds = _rule_owner(3) + [
    (12, f'yukkuri scenario owner_at {_rule_pet} watch'),
    (13, f'yukkuri scenario owner_at {_rule_pet} away'),
    (13, 'scoreboard players set #nj_step museum 0'),
    (13, 'scoreboard players set #nj_rub museum 0'),
]
for _tick in range(100, 6400, 20):
    _naive_justify_cmds += [
        (_tick, f'execute if score #nj_step museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100'),
        (_tick, f'execute if score #nj_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick + 1, f'execute if score #nj_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing",Guilt:"EXPOSED"}} run scoreboard players set #nj_step museum 1'),
        (_tick + 2, 'execute if score #nj_step museum matches 1.. run scoreboard players add #nj_step museum 1'),
        (_tick + 3, f'execute if score #nj_step museum matches 18.. if score #nj_rub museum matches 0 store result score #nj_rub museum run yukkuri scenario care_click {_rule_pet} rub'),
        (_tick + 4, 'execute if score #nj_rub museum matches 1.. run scoreboard players add #nj_rub museum 1'),
        (_tick + 5, 'execute if score #nj_rub museum matches 14.. run yukkuri scenario tool_operator leave'),
    ]
_naive_justify_cmds.append((6450, 'yukkuri scenario tool_operator leave'))

add('rule_naive_justify', 'house', '禁止唱歌：天真自辩与摸摸原谅', '禁止唱歌：天真自辩与摸摸原谅',
    '大胆自私但不低智的宠物偷唱被当面抓住时，不会顶嘴噗咕，而是得意觉得「这样很能油库里，饲主先生也该理解哟」；摸摸它当成夸奖而欢喜，训斥或弹打则打破幻想认错。', '约 1～2 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=65, friendliness=15, self_control=20, boldness=90,
                          extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=6500, commands=_naive_justify_cmds, verify=_naive_justify_verify,
               expect=[r'\[rules\][^\n]*penance begin entrance=BOAST rule=no_singing ',
                       r'\[rules\][^\n]*penance end outcome=forgiven entrance=BOAST rule=no_singing'],
               forbid=[r'penance abandoned']))

_QUESTION = re.compile(r'\[rules\][^\n]*uuid=(\S+) t=(\d+) [^\n]*questioned kind=(\w+) state=(\w+) evidence=(\w+) tension=(\S+) outcome=(\w+)')


def _questions(window, pet=None):
    """Each of the owner's questions the pet answered, as (tick, kind, state it was asked in, evidence, outcome), in log order."""
    return [(int(m[2]), m[3], m[4], m[5], m[7]) for line in window.splitlines()
            if (m := _QUESTION.search(line)) and (pet is None or m[1] == pet)]


def _answers_shown(window, beats):
    """Every named one-off answer logged the face it showed and was shown."""
    for beat in beats:
        if not re.search(rf'\[badge\][^\n]*beat=question_{beat} face=\S+', window):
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
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=560, commands=_rule_innocent, verify=_innocent_questions, verify_trace=True,
               expect=[r'\[rules\][^\n]*questioned kind=ASK_GOOD state=NONE', r'\[rules\][^\n]*questioned kind=QUESTION state=NONE'],
               forbid=[r'penance begin', r'\[rules\][^\n]*caught rule=', r'disqualified cause=']))

_rule_lie_court = [
    box(-6, -1, -8, 6, -1, 6, 'minecraft:grass_block'),
    box(-6, 0, -8, 6, 3, 6, 'minecraft:air'),
    *(box(-3, 0, z, 3, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-2, 6)),
    *(box(x, 0, -1, x, 0, 5, 'minecraft:oak_fence[north=true,south=true]') for x in (-3, 3)),
    # Solid oak wall between the 5x4 covered singing yard (x=-2..2, z=-1..2: 6 clear 3x3 room() centers, no overhanging nest)
    # and the owner listening south of it (z=4.5): max eye distance <= 6.2 < 7.0 through-wall reach.
    box(-3, 0, 3, 3, 2, 3, 'minecraft:oak_planks'),
    box(-2, 3, -1, 2, 3, 2, 'minecraft:oak_planks'),
]
_rule_lie = _rule_owner(3) + [(12, f'yukkuri scenario owner_at {_rule_pet} watch'), (13, f'yukkuri scenario owner_at {_rule_pet} away'),
                              (13, 'scoreboard players set #ql_heard museum 0'), (13, 'scoreboard players set #ql_done museum 0')]
# The observer stands behind the solid south wall (z=4.5, facing away), always within halved through-wall song reach (7.0).
# Once the song has long been over (17 steps of 20 ticks) they return in front of the pet, question it twice, scold, and leave.
for _tick in range(100, 6400, 20):
    _rule_lie += [
        (_tick, f'execute if score #ql_heard museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100'),
        # `tp` leaves a fake player where it is (its connection ignores teleports), so the observer is placed by the scenario command.
        (_tick, f'execute if score #ql_heard museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} positioned ~0.5 ~ ~4.5 store success score #ql_heard museum run yukkuri scenario tool_operator move'),
        (_tick + 1, 'execute if score #ql_heard museum matches 1.. run scoreboard players add #ql_heard museum 1'),
        (_tick + 2, f'execute if score #ql_heard museum matches 17 run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick + 3, f'execute if score #ql_heard museum matches 25 run yukkuri scenario care_click {_rule_pet} question'),
        (_tick + 3, f'execute if score #ql_heard museum matches 27 run yukkuri scenario care_click {_rule_pet} question'),
        (_tick + 3, f'execute if score #ql_heard museum matches 37 run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 4, 'execute if score #ql_heard museum matches 66 run yukkuri scenario tool_operator leave')]
_rule_lie.append((6450, 'yukkuri scenario tool_operator leave'))

add('rule_question_lie', 'town', '禁止唱歌：听见了歌，盘问拆穿谎话', '禁止唱歌：听见了歌，盘问拆穿谎话',
    '勾选「不准唱歌」，离开院子。绕到南侧实木墙外背对院内听完它偷唱的歌（听见压低的哼唱声、字幕和墙边极淡音符，不透漏原歌或名字），等歌唱完后回到它面前，点「严厉盘问」：胆大机灵的灵梦多半编借口否认（偶尔直接招供，认错后再问只会缩），轮盘变成「继续逼问／训斥／弹额头／算了放过」；再点「继续逼问」，你确实听见了歌，当场拆穿，它崩溃认错，等你发落。',
    '约 2～4 分钟', [
        *_rule_lie_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=100, self_control=25, boldness=100, attachment=25,
                             extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet')], env=DAY, vantage=(0, 5),
    smoke=dict(ticks=6500, commands=_rule_lie, verify=_question_lie, verify_trace=True,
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


_rule_interrupt = _rule_owner(3) + [(12, f'yukkuri scenario owner_at {_rule_pet} watch'), (13, f'yukkuri scenario owner_at {_rule_pet} away'),
                                    (13, 'scoreboard players set #si_step museum 0')]
# The observer takes the place behind the pet once the song has begun (the pet cannot see them), scolds it one step later while it still
# sings, and leaves when its penance has settled (about 340 ticks after the scold).
for _tick in range(100, 6400, 20):
    _rule_interrupt += [
        (_tick, f'execute if score #si_step museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} run data modify entity {_rule_pet} YukkuriDailyLife.Boredom set value 100'),
        (_tick, f'execute if score #si_step museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_singing"}} store success score #si_step museum run yukkuri scenario owner_at {_rule_pet} behind'),
        (_tick + 1, 'execute if score #si_step museum matches 1.. run scoreboard players add #si_step museum 1'),
        (_tick + 2, f'execute if score #si_step museum matches 3 run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 4, 'execute if score #si_step museum matches 40 run yukkuri scenario tool_operator leave')]
_rule_interrupt.append((6450, 'yukkuri scenario tool_operator leave'))

add('rule_song_interrupt', 'town', '禁止唱歌：唱到一半被训斥', '禁止唱歌：唱到一半被训斥',
    '勾选「不准唱歌」，离开院子。灵梦偷唱时绕到它背后（它没看见你，照常唱），在歌唱到一半时点「训斥」：训斥直接当场抓住它，歌立刻断，它愣住后认错发抖，接着挨罚。',
    '约 1～3 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, self_control=20, boldness=85,
                          extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=6500, commands=_rule_interrupt, verify=_song_interrupt, verify_trace=True,
               forbid=[r'penance abandoned', r'caught rule=no_singing evidence=sight'],
               expect=[r'\[rules\][^\n]*owner evidence kind=SAW_SECRET_ACT rule=no_singing', r'\[rules\][^\n]*secret act interrupted by=scold',
                       r'\[rules\][^\n]*penance verdict=PUNISHED by=scold']))

add('rule_eat_wait', 'town', '禁止擅自吃：守着食盆等主人点头', '等主人允许才吃',
    '勾选「不准擅自吃东西」，把苹果放进面前的食盆。灵梦流口水等候时空手右键，看一份苹果从盆里送进嘴再吞下。', '约 20 秒', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=40, self_control=95, boldness=10,
           skills={'wait': 9, 'food_guard': 9}), *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=(0, 4), give=['minecraft:apple'],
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
        (12, f'yukkuri scenario house_rules {_rule_bystander} 9'),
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
            # The timid companion must see the blow it is meant to flinch from: if its stroll has taken it out of arm's reach,
            # bring it back beside the pet (still inside the yard) just before the first flick.
            (tick, f'execute if score #eat_armed museum matches 16.. if score #eat_blow museum matches 0 at {_rule_pet} run tp @e[tag={tag("rule_bystander")},distance=2.5..,limit=1] ~1.2 ~ ~1.2 facing entity {_rule_pet} eyes'),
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
    '勾选「不准擅自吃东西」，把苹果放进灵梦面前的食盆，站着看它。它忍不住偷吃被你当场看见，立刻吓住（那一口咽下去），随后认错发抖等你发落；摸摸它是原谅，训斥是惩罚。', '约 1 分钟', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=30, self_control=20, boldness=50, attachment=80, intelligence=30),
        *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=(0, 4), give=['minecraft:apple'],
    smoke=dict(ticks=2400, commands=_eat_commands, verify=_eat_caught, verify_trace=True, forbid=[r'penance abandoned'],
               expect=[r'\[rules\][^\n]*breach rule=no_eating_unasked', r'\[rules\][^\n]*caught rule=no_eating_unasked evidence=sight']))

add('rule_eat_struck', 'town', '禁止擅自吃：被抓后挨打', '禁止擅自吃：被抓后挨打',
    '勾选「不准擅自吃东西」，把苹果放进灵梦面前的食盆，站着看它。它被你当场看见后，在互动轮盘里弹它一下额头（再弹一下）：它不逃不鼓脸，吓得缩成一团老实受罚；旁边同主人的胆小魔理沙看见也会吓得缩身瞄向你、小幅提升服从与恐惧。', '约 1 分钟', [
        *_rule_court, block(0, 0, 2, 'mcyukkuri:food_bowl'),
        yk('reimu', 0, 1, 'rule_pet', lead=True, nutrition=30, self_control=20, boldness=10, attachment=80, intelligence=30),
        *own('rule_pet'), home('rule_pet', 0, -4),
        yk('marisa', -2, 1, 'rule_bystander', label='旁观的胆小同伴', nutrition=85, self_control=75, boldness=15, attachment=70),
        *own('rule_bystander'), home('rule_bystander', -2, 1)],
    env=DAY, vantage=(0, 4), give=['minecraft:apple'],
    smoke=dict(ticks=2400, commands=_eat_struck_commands(), verify=_eat_struck, verify_trace=True,
               forbid=[r'penance abandoned', r'\[threat\][^\n]*struck stance=(?!TAKEN)',
               r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
               expect=[r'\[rules\][^\n]*breach rule=no_eating_unasked', r'\[rules\][^\n]*caught rule=no_eating_unasked evidence=sight']))

add('rule_yard', 'town', '禁止出院子：走到院边又回头', '不准出院子',
    '在互动轮盘中心的档案窗家规页勾选「不准出院子」。窝外八格是界线，看爱散步的魔理沙在边上张望，或趁主人转身时越界。', '约 1～2 分钟',
    [*shed(0, -4), yk('marisa', 0, 2, 'rule_pet', lead=True, self_control=85, boldness=80),
     *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 6))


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


def certify_smoke(target, *expected):
    return dict(ticks=480, commands=[(45, f'yukkuri scenario certify {sel("judge")} {sel("pet")}')],
                expect=[rf'\[exam\][^\n]*action=start [^\n]*target={target}\b',
                        rf'\[exam\][^\n]*action=look target={target}\b',
                        *expected, rf'\[exam\][^\n]*action=end target={target} reason=result\b'],
                forbid=[r'\[exam\][^\n]*action=interrupt'],
                readout=[f'data get entity {sel("pet")} YukkuriPet.History'])


def silver_candidate(wait_points, friendliness=70):
    return yk('reimu', 0, 3, 'pet', label='灵梦', lead=True, attachment=75, friendliness=friendliness,
              grade=1, skills={'wait': wait_points, 'toilet': 5, 'greeting': 2, 'counting': 5}, cap=4)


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
    env=DAY, vantage=(-4, 0, 0, 0, 2), give=['minecraft:emerald'],
    reads=_CERTIFY_VIEW['reads'], smoke=counter_reissue_smoke())


_PLAZA = 'badge_plaza'
_PLAZA_TITLE = '佩章的油库里逛到广场停一停'
_PLAZA_KEEPER, _PLAZA_YARD_PET = 'plaza_keeper', 'plaza_yard_pet'
# kind, name, x, grade, z, and the x of its nest up the lane
_PLAZA_WEARERS = [('reimu', 'plaza_reimu', 2, 4, -2, -4), ('marisa', 'plaza_marisa', 2, 3, 0, -9)]


def _plaza_pos(x, z):
    town_x, town_z = BY_ID['town'].anchor
    return (((town_x + x) & 0x3ffffff) << 38 | ((town_z + z) & 0x3ffffff) << 12 | FEET) - (1 << 64)


def _plaza_wearer(kind, name, x, grade, z=-6):
    serial = uuid_nbt(uid(_PLAZA, name + '_serial'))
    examiner = uuid_nbt(uid(_PLAZA, 'previous_examiner'))
    history = ','.join(f'{{Type:8,Time:{g - grade - 1}L,Result:{g},Outcome:0,Examiner:{examiner},Need:""}}'
                       for g in range(1, grade + 1))
    return [
        yk(kind, x, z, name, grade=grade, uuid=uid(_PLAZA, name), friendliness=88, boldness=70, attachment=22,
           skills=dict.fromkeys(('wait', 'toilet', 'counting', 'food_guard', 'manners', 'greeting'), 9), cap=9,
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
        # The wearers live up the lane. Without a home of their own they take the plaza's canopy for one and puff everybody off it.
        *(line for _, _, _, _, _, x in _PLAZA_WEARERS for line in shed(x, -15, half=1)),
        *(line for *wearer, _ in _PLAZA_WEARERS for line in _plaza_wearer(*wearer)),
    ], env=DAY, vantage=(-1, 1, -102, 10),
    late=[Retry(home(name, x, -15), sel(name), tries=3, every=20, first=20) for _, name, _, _, _, x in _PLAZA_WEARERS],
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
    '手持徽章手册潜行右键（或用互动轮盘「打理与名分」摘下徽章）：可没收自家三只宠物和两只作废章流浪油的徽章，徽章立刻进手里/物品栏且头上不再显示；'
    '骄傲宠物先抗议再赌气、依恋宠物哀求低头、怕主人的宠物发抖缩身、倔强流浪鼓脸后走开、胆小流浪哭着逃开；北侧他人宠物被拒绝。',
    '当面操作', [
        'place template mcyukkuri:village/plains/badge_hall ~-13 ~-1 ~-11',
        human('caretaker_sister', 1, -5, 'conf_keeper', 0, yaw=0, label='他人饲主')[:-1]
        + f',UUID:{uuid_nbt(uid(_CONF, "conf_keeper"))}}}',
        *(line for actor in _CONF_ACTORS for line in _conf_actor(*actor)),
        yk('reimu', 1, -4, 'conf_other', uuid=uid(_CONF, 'conf_other'), label='他人的有效章宠物', grade=2, yaw=0),
        f'data modify entity {sel("conf_other")} {OWNED} set value {{Use:"companion",OwnerKind:"npc",Owner:{uuid_nbt(uid(_CONF, "conf_keeper"))}}}',
    ], env=DAY, vantage=(-1, 0, -90, 14), give=['mcyukkuri:badge_handbook'],
    reads=[(f'读{a[6]}', f'yukkuri status {sel(a[0])} raw') for a in _CONF_ACTORS]
    + [('读他人宠物', f'yukkuri status {sel("conf_other")} raw')])


add('certify_bronze', 'town', '领铜章：报名后焦急等结果', '领铜章：报名后焦急等结果',
    '右键考官选认证。看灵梦等候时发抖、介绍自己，最后免费领到铜章。',
    '接触后约 10 秒', [*exam_hall(), yk('reimu', 0, 3, 'pet', label='灵梦', lead=True, boldness=25), *own('pet')],
    smoke=certify_smoke('BRONZE',
                        r'\[exam\][^\n]*action=introduce voice=true name_card=[0-9a-f-]{36}\b',
                        r'\[exam\][^\n]*action=result [^\n]*outcome=0 grade=NONE->BRONZE emeralds_used=0\b'),
    **_CERTIFY_VIEW)

add('certify_silver_pass', 'town', '银章认证：通过别章', '银章认证：通过别章',
    '右键考官选认证。通过时看旧铜章进物品栏、考官别上银章、灵梦闪光庆祝，并在公布时支付 4 绿宝石。',
    '接触后约 10 秒', [*exam_hall(), silver_candidate(5), *own('pet')], give=['minecraft:emerald 4'],
    smoke=certify_smoke('SILVER',
                        r'\[badge\][^\n]*issued grade=BRONZE -> SILVER\b',
                        r'\[exam\][^\n]*action=result [^\n]*grade=BRONZE->SILVER emeralds_used=4\b'
                        r'[^\n]*old_token=[0-9a-f-]{36} old_token_inventory_delta=1\b'),
    **_CERTIFY_VIEW)

add('certify_silver_fail', 'town', '银章认证：性格自私被拒', '银章认证：性格自私被拒',
    '右键考官选认证。技能都够，但灵梦自私：看考官指出性格不够善良、灵梦保留铜章，公布时支付 4 绿宝石。',
    '接触后约 10 秒', [*exam_hall(), silver_candidate(5, friendliness=10), *own('pet')], give=['minecraft:emerald 4'],
    smoke=certify_smoke('SILVER',
                        r'\[exam\][^\n]*action=result [^\n]*outcome=2 grade=BRONZE->BRONZE emeralds_used=4 [^\n]*need=KINDLY\b'),
    **_CERTIFY_VIEW)

add('certify_platinum_talent', 'town', '钻石章：考官夸天分', '钻石章：考官夸天分',
    '右键考官选认证。看考官查看时夸灵梦有天分，接着为它别上钻石章。田野手册的性格页可查看天分评语。',
    '接触后约 10 秒', [*exam_hall(),
                       yk('reimu', 0, 3, 'pet', label='灵梦', lead=True, grade=3, intelligence=90,
                          friendliness=90, boldness=75, attachment=85, self_control=90, cap=9,
                          skills=dict.fromkeys(('wait', 'toilet', 'food_guard', 'manners', 'greeting'), 9)),
                       *own('pet')], give=['minecraft:emerald 4', 'mcyukkuri:field_notebook'],
    smoke=certify_smoke('PLATINUM',
                        r'\[exam\][^\n]*key=exam\.mcyukkuri\.say\.talent\b',
                        r'\[exam\][^\n]*action=result [^\n]*outcome=0 grade=GOLD->PLATINUM emeralds_used=4\b'),
    **_CERTIFY_VIEW)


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
    smoke=dict(ticks=240, commands=[(45, f'yukkuri scenario certify {sel("judge")} {sel("pet")}')],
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
    steps = [(1, 'scoreboard players set #ab_near museum 0'), (1, 'scoreboard players set #ab_done museum 0')]
    for tick in range(20, 1100, 4):
        steps.append((tick, f'execute as {sel("pet")} at @s if entity @a[name=MuseumOperator,distance=..2.2] run scoreboard players add #ab_near museum 1'))
        steps.append((tick + 1, f'execute if score #ab_near museum matches 100.. if score #ab_done museum matches 0 store result score #ab_done museum '
                                f'run yukkuri scenario care_click {sel("pet")} cold'))
    return steps


for sid, title, description, traits, child_pos in (
    ('arc_hide', '躲在遮挡后喂孩子', '站在屏风左边等灵梦躲开，看它在另一边把食物嚼成糜喂给孩子。绕过去才有机会看清亲缘。', dict(friendliness=100), '~3.5 ~ ~1.5'),
    ('arc_lie', '孩子叫妈妈拆穿谎话', '面对母油，听它别过脸说不是自己的孩子，再看亲生孩子追来喊妈妈。', dict(intelligence=70, friendliness=20, attachment=30, self_control=45), '~3.5 ~ ~0.5'),
    ('arc_confess', '聪明的坦白求饶', '面对聪明又依恋主人的灵梦，等它走近鞠躬，请你饶过孩子。', dict(intelligence=80, attachment=80), '~2.5 ~ ~-4.5'),
    ('arc_confess_pat', '坦白后摸摸孩子', '面对聪明又依恋主人的灵梦，等它走近鞠躬后，空手右键摸摸它背后的孩子，看灵梦把这当作原谅。', dict(intelligence=80, attachment=80), '~2.5 ~ ~-3'),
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
    child = sel('child')
    commands = [(1, 'scoreboard players set #qb museum 0'), (1, f'execute positioned {owner_pos} run yukkuri scenario tool_operator enter'),
                *((2, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for role in ('pet', 'father') for command in own(role)),
                (3, f'tp @a[name=MuseumOperator,distance=..32] {owner_pos} facing entity {sel("pet")} eyes')]
    commands += [(t, f'execute as @a[name=MuseumOperator,distance=..32] run {command}') for t in (6, 10, 20) for role in ('pet', 'father') for command in own(role)]
    commands += [(t, f'tp @a[name=MuseumOperator,distance=..32] {owner_pos} facing entity {sel("pet")} eyes') for t in range(13, 500, 10)]
    # The young appear about two seconds in and the mother starts her denial at once (the owner sees both, so holds evidence). The owner
    # steps up in front of her and asks about 15 ticks after the young appear: before her own arc (a 40-tick sighting) has decided the brood.
    for t in range(5, 300, 5):
        commands += [(t, f'execute if entity {child} run scoreboard players add #qb museum 1'),
                     (t + 1, f'execute if score #qb museum matches 3 run yukkuri scenario owner_at {sel("pet")} watch'),
                     (t + 2, f'execute if score #qb museum matches 3 run yukkuri scenario care_click {sel("pet")} question')]
    commands.append((1099, 'yukkuri scenario tool_operator leave'))
    add(sid, 'town', '盘问藏起孩子的母油', '盘问藏起孩子的母油',
        '面对灵梦：她身边的小贝比酱已被你看在眼里。在她开口前点互动轮盘「问话」里的「严厉盘问」：她按性格招供、嘴瓢，或编借口被你当场拆穿，然后趴低等你发落。',
        '约 1 分钟', [
            box(-5, -1, -6, 14, -1, 7, 'minecraft:grass_block'), box(-5, 0, -6, 14, 3, 7, 'minecraft:air'), *shed(0, 5), block(2, 0, 5, 'mcyukkuri:yukkuri_nest'),
            box(10, 0, 0, 14, 1, 4, 'minecraft:oak_planks'), box(11, 0, 1, 13, 1, 3, 'minecraft:air'),
            yk('reimu', 0, 0, 'pet', grade=2, lead=True, uuid=uid(sid, 'mother'), **pair_ready(), intelligence=70, friendliness=20, attachment=30, self_control=45),
            yk('marisa', 12, 2, 'father', grade=1, uuid=uid(sid, 'father'), **pair_ready()),
            *own('pet'), *own('father'), f'yukkuri scenario bond {sel("pet")} {sel("father")}', home('pet', 0, 5)],
        late=[f'{_PENDING_BROOD} ~1.5 ~ ~0.5',
              f'data merge entity {child} {{YukkuriFamily:{{Age:76000L,Nourishment:76000L,Scale:0.40f,AwaitingLanding:0b}},'
              f'YukkuriChildhood:{{{CHILDHOOD_HOPPING}}},YukkuriLife:{{Nutrition:85f}}}}'],
        give=['mcyukkuri:field_notebook'], env=DAY, vantage=(0, -5, 0, 9),
        smoke=dict(ticks=1100, commands=sorted(commands, key=lambda command: command[0]), verify=_question_brood,
                   expect=[r'\[rules\][^\n]*questioned kind=QUESTION state=SECRET evidence=true', r'\[badge\][^\n]*disqualified cause='],
                   forbid=[r'penance abandoned']))


_brood_question_scene()

add('date', 'town', '中介预约相亲：次日带来约会对象', '中介预约相亲：次日带来约会对象', '北侧店员做中介：付绿宝石预约后，过一个游戏日中介刷出一只归中介的约会油，与有顶窝的银章灵梦自然求偶；约会结束后被中介收进篮子离场（试玩场冒烟直接登记一份已满一日的预约）', '右键北侧店员，点「预约相亲」；过一个游戏日后看灵梦身边；约 5 分钟', [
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
    give=['minecraft:emerald 6'], vantage=(0, 12),
    smoke=dict(ticks=7400, commands=[(40, f'yukkuri scenario date {sel("keeper")} {sel("bride")}')],
               expect=[r'\[shop\][^\n]* action=date result=arrived', r'\[shop\][^\n]* action=date result=(conceived|no_result)'],
               forbid=[r'\[shop\][^\n]* action=date result=(mate_gone|no_partner|lapsed)']))

add('pred_pets', 'town', '饿了的宠物捕食种：受训的忍住', '饿了的宠物捕食种：受训的忍住', '两只捕食者都饿了：受过教育的银章蕾米莉亚面对受保护宠物忍住；未学等待的铜章芙兰不听令。可用徽章菜单下达停止／允许捕猎，观察资格差别', '约 30 秒；指令可反复操作', [
    yk('remilia', 0, 0, 'rem', grade=2, yaw=-90, lead=True, nutrition=100), *own('rem'),
    f'yukkuri scenario badge {sel("rem")} silver false',
    yk('reimu', 5, 0, 'prey', grade=1, yaw=90), *own('prey'),
    f'yukkuri scenario badge {sel("prey")} bronze false',
    yk('flandre', 10, 0, 'fla', grade=1, yaw=90, nutrition=100, skills={'toilet': 5, 'food_guard': 5, 'greeting': 5}), *own('fla'),
    f'yukkuri scenario badge {sel("fla")} bronze false',
    set_status('rem', 'needs.nutrition', 25), set_status('fla', 'needs.nutrition', 25),
    box(8, 0, -2, 12, 2, -2, 'minecraft:glass_pane'), box(8, 0, 2, 12, 2, 2, 'minecraft:glass_pane'),
    box(8, 0, -1, 8, 2, 1, 'minecraft:glass_pane'), box(12, 0, -1, 12, 2, 1, 'minecraft:glass_pane')],
    give=['mcyukkuri:field_notebook 1'], vantage=(0, 12),
    reads=[('读受训捕食者', f'yukkuri status {sel("rem")} raw'), ('读未训捕食者', f'yukkuri status {sel("fla")} raw')])

add('transport', 'town', '装篮运输：三种容量', '装篮运输：三种容量',
    '喷雾后用普通篮装子油与两只赤油，试装第三只。蓝篮可装成体加四只赤油。绿篮可装三只成体。看物品提示，再到西侧石地右键逐只放出。',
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
          'mcyukkuri:yukkuri_carrier_large 1'], vantage=(0, 12))

add('basket_attitude', 'town', '运输篮：不同个体的抗拒', '运输篮：不同个体的抗拒',
    '持空篮分别右键强硬、胆小和很饿的流浪油，看它们的抗拒。放下篮子，先给它们喂食、熟悉后再试。',
    '右键后立即看表情和动作', [
        street_stray('basket_attitude', 'reimu', -5, 0, 'basket_defiant', nutrition=70, boldness=100,
                     friendliness=0, self_control=0, lead=True),
        street_stray('basket_attitude', 'reimu', 0, 0, 'basket_guarded', nutrition=70, boldness=0),
        street_stray('basket_attitude', 'reimu', 5, 0, 'basket_weary', nutrition=16, boldness=0),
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
    '八只自家宠物赤油／子油（灵梦、魔理沙、爱丽丝轮流）已穿着八款襁褓并排站开，头顶名字是款式；最右一只赤油没包，右边木箱里有八款襁褓布，'
    '手持右键它包上，按互动键开轮盘后选「取下襁褓布」，也可手持襁褓布潜行右键取回同款。看各款外观与图标同款、首字母款背后是本物种首字母、发辫尾巴在布外不穿模。'
    '另给两块原色襁褓布和八种染料，在工作台用“襁褓布＋染料”合成改款',
    '随意', [*_swaddle_pets, *_swaddle_wear,
             yk('reimu', -5, 0, 'swaddle_bare', stage='baby', grade=1, label='未包', nutrition=90, energy=100, hygiene=100), *own('swaddle_bare'),
             block(-7, 0, 3, f'minecraft:chest[facing=east]{{Items:[{_swaddle_chest}]}}')],
    give=['mcyukkuri:swaddle_cloth 2', 'minecraft:crafting_table 1',
          *[f'minecraft:{dye}_dye 1' for dye in ('white', 'pink', 'red', 'orange', 'light_blue', 'brown', 'blue', 'green')]],
    reads=[(f'读{label}款襁褓', f'data get entity {sel("swaddle_" + style)} YukkuriPet.Care') for style, label in _SWADDLE_LOOKS], vantage=(0, 5))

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


add('lead_walk', 'town', '牵引绳：自家的宠物与无主的个体', '牵引绳：自家的宠物与无主的个体',
    '手持原版牵引绳依次右键。先拴自家的灵梦，快步走开十来格再停下：它落后会蹦跳着追（嘴上喊「等等窝」），绳绷紧时着急惊慌，追上后松口气；'
    '再把三只无主的流浪油拴在手上站定：它们累了一路，刚拴上时胆小的惊吓、胆大的鼓腮抗议、温顺的只是吃惊，随后不停转身往外挣、拽紧再放松，'
    '每次挣扎都耗体力、喊「放开窝」或哭叫，挣扎越来越短越稀，力竭后只喊没力气、被拖着走不再挣；松开后胆小的跑开几步回头看、胆大的哼一声走开、温顺的留在原地；'
    '院主的宠物会拒绝。力竭后的胆大流浪灵梦再被连打几下：先尝试逃跑，被绳拽停才发现跑不掉，之后硬撑着挣扎对抗；松绳后再挨打按没有绳重新判断。'
    '松绳后的自家灵梦被饲主打两下再训斥：缩着发抖或哭求，不走到饲主脸前，也不对饲主鼓腮冲撞。', '随意', [
        yk('reimu', -3, 0, 'lead_pet', uuid=uid('lead_walk', 'lead_pet'), lead=True, nutrition=90, energy=100, hygiene=100, label='自家的灵梦'), *own('lead_pet'),
        yk('marisa', 0, 2, 'lead_tame', uuid=uid('lead_walk', 'lead_tame'), identity='STRAY', label='温顺的流浪魔理沙',
           friendliness=90, boldness=60, nutrition=80, energy=36),
        yk('reimu', 3, 2, 'lead_bold', uuid=uid('lead_walk', 'lead_bold'), identity='STRAY', label='胆大的流浪灵梦',
           friendliness=40, boldness=85, nutrition=80, energy=36),
        yk('alice', 6, 2, 'lead_shy', uuid=uid('lead_walk', 'lead_shy'), identity='STRAY', label='胆小的流浪爱丽丝',
           friendliness=90, boldness=10, nutrition=80, energy=36),
        yk('reimu', 3, 5, 'lead_brave', uuid=uid('lead_walk', 'lead_brave'), identity='STRAY', label='胆大又不稳重的流浪灵梦（挨打用）',
           friendliness=40, boldness=85, self_control=30, nutrition=80, energy=36),
        human('caretaker_sister', -3, 7, 'lead_keeper', 0, yaw=0, label='院主'),
        yk('chen', -3, 4, 'lead_other', uuid=uid('lead_walk', 'lead_other'), label='院主的宠物', nutrition=80),
        f'data modify entity {sel("lead_other")} {OWNED} set value {{Use:"companion",OwnerKind:"npc"}}',
        f'data modify entity {sel("lead_other")} {OWNED}.Owner set from entity {sel("lead_keeper")} UUID',
    ], env=DAY,
    give=['minecraft:lead 6', 'minecraft:apple 6'],
    reads=[('读胆大的流浪油', f'yukkuri status {sel("lead_bold")} raw')], vantage=(0, 8),
    smoke=dict(ticks=1200, verify=lead_walk_check, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (11, f'execute as @a[name=MuseumOperator,distance=..32] run data modify entity {sel("lead_pet")} {OWNED} set value {{Use:"companion",OwnerKind:"player"}}'),
        (12, f'execute as @a[name=MuseumOperator,distance=..32] run data modify entity {sel("lead_pet")} {OWNED}.Owner set from entity @s UUID'),
        # The refused lead first. Then the three strays on one hand, at once (they roam from the first tick): the player stands two blocks
        # north of the middle one and waits while they strain until spent, and lets go.
        (20, f'execute at {sel("lead_other")} positioned ~1 ~ ~ run yukkuri scenario tool_operator move'),
        (21, f'execute as @a[name=MuseumOperator,distance=..32] run yukkuri scenario leash {sel("lead_other")}'),
        (25, f'execute at {sel("lead_bold")} positioned ~ ~ ~-2 run yukkuri scenario tool_operator move'),
        *((26 + i, f'execute as @a[name=MuseumOperator,distance=..32] run yukkuri scenario leash {sel(name)}')
          for i, name in enumerate(('lead_tame', 'lead_bold', 'lead_shy'))),
        (30, f'execute as @a[name=MuseumOperator,distance=..32] run yukkuri scenario leash {sel("lead_brave")}'),
        # TN-08: the brave stray (kept apart from the three whose releases the checks above read) is struck five times while it is on the
        # lead (it does not know it is tied until a flight pulls it up short, some 100 ticks in: the fifth blow comes after that), then
        # once more after it is let go (a fresh judgement).
        *((tick, f'damage {sel("lead_brave")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]')
          for tick in (405, 430, 455, 480, 520)),
        (590, f'execute at {sel("lead_brave")} positioned ~1 ~ ~ run yukkuri scenario tool_operator move'),
        (591, f'execute as @a[name=MuseumOperator,distance=..64] run yukkuri scenario unleash {sel("lead_brave")}'),
        (614, f'damage {sel("lead_brave")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
        # The player steps up to each stray (spent ones sit at the taut end of the lead, out of reach) and lets it go.
        *((560 + 10 * i, f'execute at {sel(name)} positioned ~1 ~ ~ run yukkuri scenario tool_operator move')
          for i, name in enumerate(('lead_tame', 'lead_bold', 'lead_shy'))),
        *((561 + 10 * i, f'execute as @a[name=MuseumOperator,distance=..64] run yukkuri scenario unleash {sel(name)}')
          for i, name in enumerate(('lead_tame', 'lead_bold', 'lead_shy'))),
        # The owner's pet is leashed with the strays, before it can roam (so its stand is the open anchor row, never a spot it wandered to); it
        # follows the player there. Once the strays are let go the player steps west of it and walks a dozen blocks east along the open row at
        # a quick pace (a step each 5 ticks) and stops. (A bare @a[name=...] never matches the museum's fake operator, which the level holds
        # but the server player list does not: keep the distance cap.)
        (29, f'execute as @a[name=MuseumOperator,distance=..64] run yukkuri scenario leash {sel("lead_pet")}'),
        (600, f'execute at {sel("lead_pet")} positioned ~-1 ~ ~ run yukkuri scenario tool_operator move'),
        *((620 + 5 * step, 'execute at @a[name=MuseumOperator,distance=..64] positioned ~1 ~ ~ run yukkuri scenario tool_operator move') for step in range(12)),
        (820, f'execute as @a[name=MuseumOperator,distance=..64] run yukkuri scenario unleash {sel("lead_pet")}'),
        # TN-48: the owner strikes its pet twice (fear grows), then scolds it once the stance has settled: a pet that dreads its owner shrinks
        # in place (`scold cower`), never walks up to the owner's face, and the blows never make the owner a territorial intruder.
        *((830 + 60 * i, f'yukkuri scenario care_click {sel("lead_pet")} flick') for i in range(2)), # the hand needs 50 ticks between two
        (990, f'execute at {sel("lead_pet")} positioned ~-1 ~ ~ run yukkuri scenario tool_operator move'),
        (1000, f'yukkuri scenario care_click {sel("lead_pet")} cold'),
        (1100, 'yukkuri scenario tool_operator leave'),
    ], forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* in wall', r'\[body\][^\n]* death settled', r'\[lead\][^\n]*hop ended reason=stuck',
               r'\[home-claim\][^\n]*territory (?:offended|warn|puff) target=2d4c7192-2a6d-4da4-9f94-c82721b9de87',
               r'\[social\][^\n]*human retreat identity=pet [^\n]*player=2d4c7192-2a6d-4da4-9f94-c82721b9de87'],
        expect=[r'\[interaction\][^\n]*action=leash reason=owner',
                r'\[scenario\][^\n]*action=leash player=[^\n]* identity=PET\b',
                r'\[scenario\][^\n]*action=unleash player=',
                r'\[lead\][^\n]*beat=lead_hurry face=(?:surprise|afraid|teary_pant) line=lead_hurry',
                r'\[lead\][^\n]*beat=lead_alarm face=(?:horrified|afraid|teary_pant) line=lead_alarm',
                r'\[lead\][^\n]*beat=lead_relief face=(?:teary_smile|happy) line=lead_relief',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:teary|teary_pant) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:angry_stare|angry) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_struggle face=(?:horrified|teary_pant) line=(?:lead_struggle|lead_struggle_tired)',
                r'\[lead\][^\n]*beat=lead_spent face=teary_pant line=lead_spent',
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
    '东边的爱派有一份粮，西边的爱派空手。两只饿的流浪油都能靠近，另有居民牵宠散步。看粮从手中交到嘴里，吃完后可给空手的爱派捐粮。',
    '约半分钟', [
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

add('attack_witness', 'town', '你打灵梦：看见的逃，墙后的不知', '你打灵梦：看见的逃，墙后的不知',
    '徒手打一下中间的灵梦：右侧陌生油能看见现场，会受惊逃开；左侧被实墙遮住的陌生油不会隔墙感知。个体仍会自由移动', '靠近后直接操作', [
        yk('reimu', 0, 0, 'attack_victim', label='被攻击者', lead=True, **pair_ready()),
        yk('marisa', 4, 0, 'attack_witness', label='看得见的旁观者', **pair_ready()),
        yk('chen', -4, 0, 'attack_hidden', label='墙后的旁观者', **pair_ready()),
        box(-2, 0, -3, -2, 2, 3, 'minecraft:stone')], env=DAY, vantage=(0, 8),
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
           '镜头朝西：和「窄巷里睡着一只」同一条巷，睡着的那一格东侧多了个侧袋。友善而胆子不小的成体从南端往窝走，被一只累到没体力的灵梦挡住。'
           '看走来的成体：不绕走，先停一拍看清它睡着，含笑鞠躬轻声唤它，再凑上去轻轻蹭一下；灵梦迷迷糊糊睁眼、一脸抱歉，走进东侧的侧袋让开，成体走过去回窝。'
           '灵梦醒后一小会儿不会再睡着，体力也不补（只有睡着时攒下的）。',
           dict(label='往窝走的友善成体', boldness=70, friendliness=85, self_control=40),
           dict(label='睡在巷中的温顺灵梦', boldness=20, friendliness=85))
_wake_lane('yield_wake_rough', '窄巷里睡着一只：粗暴地喊醒它，它吓醒了让开',
           '镜头朝西：同一条巷，睡着的那一格东侧有侧袋。自私急躁的大胆成体从南端往窝走，被一只累到没体力的胆小灵梦挡住。'
           '看走来的成体：停一拍看清它睡着，大声喊叫并在原地撞它一下（不推走、不受伤）；灵梦被吓得睁眼惊跳，走进东侧的侧袋让开，成体走过去回窝。'
           '灵梦对它的好感略降；醒后一小会儿不会再睡着，体力也不补。',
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
        *own('rule_pet'), home('rule_pet', 0, -4),
        # Two blocks off: inside the all-round sight, so the dance is seen however the watcher's head sweeps.
        yk('marisa', 2, 1, 'dance_watch', uuid=uid('rump_dance', 'dance_watch'), yaw=90, nutrition=90, extra=_DANCE_BYSTANDER),
        home('dance_watch', 2, 1)],
    env=DAY, vantage=(0, 4),
    late=[f'yukkuri scenario bond {sel("rule_pet")} {sel("dance_watch")}'],
    smoke=dict(ticks=700, commands=[*_DANCE_OWNER, *_DANCE_STAY,
        # The watcher does not stroll off before the first shake has been seen.
        (14, f'yukkuri scenario hold {sel("dance_watch")} on'), (240, f'yukkuri scenario hold {sel("dance_watch")} off'),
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
        *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=(0, 4),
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
        *own('rule_pet'), home('rule_pet', 0, -4)],
    env=DAY, vantage=(0, 4),
    smoke=dict(ticks=600, commands=[*_DANCE_OWNER, *_DANCE_STAY,
        (140, f'yukkuri scenario care_click {_rule_pet} show_rump'),
        (500, 'yukkuri scenario tool_operator leave')],
        expect=[rf'\[daily\][^\n]*uuid={_dance_loose_a} [^\n]*rump dance loosened [^\n]*bowel=\d+ -> \d+',
                rf'\[needs\][^\n]*uuid={_dance_loose_a} [^\n]*poop (?:placed|stays a loose item)',
                rf'\[daily\][^\n]*uuid={_dance_loose_a} [^\n]*session stopped kind=DANCE'],
        forbid=[rf'uuid={_dance_loose_a} [^\n]*rump dance done']),
    reads=[('读灵梦的便意', f'yukkuri status {sel("rule_pet")} raw')])

_rule_dances = _rule_owner(257) + [(13, f'yukkuri scenario owner_at {_rule_pet} away'), (13, 'scoreboard players set #dance_caught museum 0'), (13, 'scoreboard players set #dance_scold museum 0')]
for _tick in range(100, 6400, 20):
    _rule_dances += [
        # The dance is one of three things a leisure round may be (about one in four), so the rounds follow each other without the usual
        # rest until the breach is on record: the pet dances in time and does not stroll off to the fence, where the owner has no room
        # to stand before it. What the round becomes is still the pet's own pick.
        (_tick, f'execute if score #dance_caught museum matches 0 unless data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_dancing"}} run data merge entity {_rule_pet} {{YukkuriDailyLife:{{Boredom:100,Cooldown:0}}}}'),
        # The breach is on record: the dance goes on unseen for about 100 ticks (it makes no sound, the owner is away), then the owner
        # comes back in front of the dancing pet, is seen and sees (the catch by sight). The scold follows about 280 ticks after the catch
        # (the startle, mutter and excuse are over), and the owner stays through the answer and leaves 560 ticks after the scold.
        (_tick, f'execute if score #dance_caught museum matches 0 if data entity {_rule_pet} YukkuriPet.Conscience{{Rule:"no_dancing"}} store success score #dance_caught museum run scoreboard players set #dance_scold museum 0'),
        (_tick + 1, 'execute if score #dance_caught museum matches 1.. run scoreboard players add #dance_caught museum 1'),
        (_tick + 2, f'execute if score #dance_caught museum matches 6 run yukkuri scenario owner_at {_rule_pet} watch'),
        (_tick, f'execute if score #dance_caught museum matches 20.. if score #dance_scold museum matches 0 store result score #dance_scold museum run yukkuri scenario care_click {_rule_pet} cold'),
        (_tick + 3, 'execute if score #dance_scold museum matches 1.. run scoreboard players add #dance_scold museum 1'),
        (_tick + 4, 'execute if score #dance_scold museum matches 28.. run yukkuri scenario tool_operator leave')]
_rule_dances.append((6450, 'yukkuri scenario tool_operator leave'))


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
    '在互动轮盘中心的档案窗家规页勾选「不准跳摇臀舞」，离开院子。开朗的灵梦趁没人偷偷摇臀舞；等你走回它面前被它看见（跳舞无声，只能看见），'
    '舞立刻断，它愣住后认错发抖，接着等你发落。', '约 1～3 分钟', [
        *_rule_court, yk('reimu', 0, 1, 'rule_pet', lead=True, intelligence=80, friendliness=95, self_control=20, boldness=85,
                          extra='YukkuriDailyLife:{Boredom:100,Affection:0,Cooldown:40}'),
        *own('rule_pet'), home('rule_pet', 0, -4)], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=6500, commands=_rule_dances, verify=_dance_discipline, verify_trace=True,
               forbid=[r'penance abandoned', r'caught rule=no_dancing evidence=(?:confession|scold|blow)'],
               expect=[r'\[rules\][^\n]*breach rule=no_dancing watched=false', r'\[rules\][^\n]*caught rule=no_dancing evidence=sight',
                       r'\[rules\][^\n]*penance verdict=PUNISHED by=scold']))
# ====================================================================================================== the owner's voice commands (P3)
# A flat open court for the voice-command scenes: the owner (the scenario's observer) calls from across it.
_call_court = [box(-10, -1, -12, 10, -1, 12, 'minecraft:grass_block'), box(-10, 0, -12, 10, 4, 12, 'minecraft:air')]
# The pet's own routines stay out of the way: nothing to sing about, nobody to greet.
_CALM = 'YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'


def _rows(window, prefix):
    """The `[command]` lines whose message starts with `prefix`: (pet uuid, tick, the message from the prefix on)."""
    return [(m[1], int(m[2]), m[3]) for m in re.finditer(r'\[command\] [^\n]*?uuid=(\S+) t=(\d+) [^\n]*? (' + re.escape(prefix) + r'[^\n]*)', window)]


def _field(message, name):
    found = re.search(rf'\b{name}=(\S+)', message)
    return found[1] if found else None


def _owner_assign(*names):
    """The owner stands 30 blocks off each pet in turn: a pet becomes the operator's own when the owner is first put at it."""
    return [(10 + i, f'yukkuri scenario owner_at {sel(name)} away') for i, name in enumerate(names)]


def _owner_to(dx, dz):
    """The owner (the scenario's observer) stands exactly here, whatever the pets' headings are (owner_at searches round the pet)."""
    return f'execute positioned ~{dx} ~ ~{dz} run yukkuri scenario tool_operator move'


def _ended(window, kind, pet):
    rows = [(t, m) for u, t, m in _rows(window, f'ended kind={kind}') if u == pet]
    return rows[0] if len(rows) == 1 else None


_come_a, _come_b, _come_w = (_uuid_text('pet_call_come', n) for n in ('eager', 'plain', 'wall'))
_come_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('come_plain', 'come_wall', 'come_eager'),
              (20, _owner_to(0, -4)),
              # One call to the whole yard: two of the three hear it; the third is 8 blocks off behind a two-block wall.
              (60, f'yukkuri scenario care_click {sel("come_eager")} yard_come'),
              (240, f'yukkuri scenario care_click {sel("come_wall")} cmd_come'),
              (280, box(3, 0, -8, 4, 3, 0, 'minecraft:air')),
              (290, f'yukkuri scenario care_click {sel("come_wall")} cmd_come'),
              (700, 'yukkuri scenario tool_operator leave')]


def _come_check(window):
    yard = re.search(r'yard call; player=\S+ action=CMD_COME pets_in_reach=(\d+) answered=(\d+)', window)
    if not yard or (yard[1], yard[2]) != ('3', '2'):
        return f'The yard call must reach three own pets and be answered by the two that hear, got {yard and yard[0]}'
    given = {u: t for u, t, _ in _rows(window, 'given kind=COME')}
    if set(given) != {_come_a, _come_b, _come_w} or given[_come_w] < given[_come_a] + 150:
        return f'The two pets in the open take the yard call and the one behind the wall only once the wall is gone, got {given}'
    refused = re.search(rf'\[interaction\][^\n]*uuid={_come_w} t=(\d+) [^\n]*interaction refused; player=\S+ action=cmd_come reason=unheard', window)
    if not refused or int(refused[1]) >= given[_come_w]:
        return 'The call through the wall must be refused as unheard before the wall is gone'
    for pet in (_come_a, _come_b, _come_w):
        end = _ended(window, 'COME', pet)
        if not end or _field(end[1], 'reason') != 'arrived':
            return f'Pet {pet} must end its call by arriving beside the owner, got {end}'
    arrival = {u: _field(m, 'arrival') for u, _, m in _rows(window, 'started kind=COME')}
    if arrival.get(_come_a) != 'EAGER' or arrival.get(_come_b) != 'PLAIN':
        return f'The clinging, trusting pet bounds up and the cool one walks: {arrival}'
    return None


add('pet_call_come', 'town', '隔空喊话：喊它过来', '隔空喊话：喊它过来',
    '你站在院子这头，三只自家宠物在 8 到 12 格外。准星对着空地按互动键，点全院喊话盘的「都过来」：听得见的两只循着声音走来，黏人又不怕你的那只蹦跳着来，冷淡的那只慢步走来；'
    '第三只隔着两格厚的墙，听不见，没有任何反应；墙拆了再单独喊它（对准它按互动键选「过来」）它才过来。',
    '约 1 分钟', [
        # A pocket east of a two-block wall, shut on its other sides too (a pet that roams off would be out of earshot, not behind a wall).
        *_call_court, box(3, 0, -9, 4, 3, 1, 'minecraft:stone_bricks'), box(5, 0, -9, 10, 2, -9, 'minecraft:stone_bricks'),
        box(5, 0, 1, 10, 2, 1, 'minecraft:stone_bricks'), box(10, 0, -8, 10, 2, 0, 'minecraft:stone_bricks'),
        yk('reimu', 0, 8, 'come_eager', uuid=uid('pet_call_come', 'eager'), lead=True, boldness=60, attachment=100, intelligence=70, extra=_CALM),
        yk('reimu', -8, 2, 'come_plain', uuid=uid('pet_call_come', 'plain'), boldness=40, attachment=10, friendliness=30, extra=_CALM),
        yk('reimu', 8, -4, 'come_wall', uuid=uid('pet_call_come', 'wall'), boldness=50, attachment=50, extra=_CALM),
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
    return [box(x1, 0, z1, x2, 2, z2, material) for x1, z1, x2, z2 in _DC_SCREEN]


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


_dc_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('dc_timid', 'dc_bold', 'dc_clingy', 'dc_wary', 'dc_mid', 'dc_nervy', 'dc_torn'),
            (20, _owner_to(0, 9)),
            # The fourth pet waits at its start, 5 blocks south of its south-facing nest doorway (-12, 0), for its beat at the end (its start state).
            # The fifth and sixth pets (middling and timid/nervy) wait undisturbed for the 12-question damping check at the end.
            (14, f'yukkuri scenario hold {sel("dc_wary")} on'),
            (14, f'yukkuri scenario hold {sel("dc_mid")} on'),
            (14, f'yukkuri scenario hold {sel("dc_nervy")} on'),
            # The torn pet (high attachment, moderate fear) waits inside the east blind until the owner steps into view at t=1800.
            (18, f'yukkuri status fear {sel("dc_torn")} 2d4c7192-2a6d-4da4-9f94-c82721b9de87 36'),
            (19, f'yukkuri scenario hold {sel("dc_torn")} on'),
            # The timid one has learned to dread its owner (fear 50, as after a few blows).
            (30, f'yukkuri scenario care_click {sel("dc_timid")} fear_owner'),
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
            # After 600+ ticks out of sight in the east blind, the owner steps into view of the torn pet:
            # attached yet afraid, she tries to come, stops short, and peeks tearfully (`welcome kind=torn`).
            (1790, f'yukkuri scenario hold {sel("dc_torn")} off'),
            *((1798, c) for c in _dc_screen('minecraft:air')),
            (1800, _owner_to(13, 1)),
            # Long after, the owner steps up to the timid one that fears it: it may walk back to its own nest (`learned retreat to nest`, not required: it depends on its footing) instead of a few steps aside.
            (2090, f'yukkuri scenario care_click {sel("dc_timid")} fear_owner'),
            *_dc_stand(2100, 'dc_timid'),
            # A fourth pet, timid and with no trust in its owner (so a flick is a real blow, not a soft one it would plead through), is
            # flicked: it takes the FLEE stance, runs straight into its south-facing nest doorway (-12, 0) and cowers there (`struck retreat end result=nest`).
            # The owner stands 3 blocks past the pet on the far side from its nest (-12, -1), facing it, so the flick knocks it toward the open doorway.
            (2290, f'yukkuri scenario hold {sel("dc_wary")} off'),
            (2300, f'yukkuri scenario care_click {sel("dc_wary")} distrust_owner'),
            *_dc_stand(2314, 'dc_wary', 3.0),
            (2315, f'yukkuri scenario care_click {sel("dc_wary")} flick'),
            # Repeated scold and flick damping on one pet (6 scolds 3 s apart, then 6 flicks 3 s apart on the fresh blow bucket).
            *(c for t in (2620, 2680, 2740, 2800, 2860, 2920)
              for c in (*_dc_stand(t - 1, 'dc_clingy'), (t, f'yukkuri scenario care_click {sel("dc_clingy")} cold'))),
            *(c for t in (3000, 3060, 3120, 3180, 3240, 3300)
              for c in (*_dc_stand(t - 1, 'dc_clingy'), (t, f'yukkuri scenario care_click {sel("dc_clingy")} flick'))),
            # Escalate from flick (0.5 -> mag 3) to strike (1.5 -> mag 5) in the same wounded bucket.
            *_dc_stand(3359, 'dc_clingy'),
            (3360, f'yukkuri scenario care_click {sel("dc_clingy")} wheel_strike'),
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
    # Log ticks are game time: the owner's fear setup is scene tick 30, every window below counts from the scene start.
    setup = [t for u, t, _ in _dc_rows(window, 'scenario', 'action=fear_owner') if u == _dc_t]
    if not setup:
        return 'The timid pet must be set up to dread its owner (care_click fear_owner)'
    start = setup[0] - 30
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
        if not (45.0 < final_u < cap if name == 'middling' else 48.0 < final_u <= cap):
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
    '本场要你自己操作：对准头顶有标签的宠物按住 R 开轮盘。① 对前排「胆小」「胆大」「黏人」各训斥三次（每次隔几秒）：第一句缩身含泪或压眉忍着，第二句捂脸大哭，第三句压扁抽泣；② 再各摸两下、夸三句：一级级缓过来（痛哭→侧泪→含泪小笑→闭眼笑→开心）；③ 对「胆大」训斥后弹额头，再选「回窝去」：它一步三回头，进窝背对你面壁；④ 弹一下最左「极胆小」的额头：它逃回自己窝门口缩着不出来；⑤ 对「黏人」连训连弹各六次：反应逐次变弱；⑥ 对后排「普通」「胆小敏感」一分钟内连问十二次：越来越不安但不崩溃。背包里的普通粮、高级粮可在训完「胆小」后喂它看吃相。',
    '手动随点随看（自动录像全程约 4 分钟：约 1 分 15 秒胆大回窝面壁、约 2 分钟极胆小逃回窝门口）', [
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
        yk('reimu', 18, 2, 'dc_torn', label='矛盾·怕却想近', uuid=uid('discipline_course', 'torn'), boldness=50, attachment=85, self_control=35, intelligence=50,
           friendliness=60, yaw=90, extra=_CALM),
        *own('dc_timid'), *own('dc_bold'), *own('dc_clingy'), *own('dc_wary'), *own('dc_mid'), *own('dc_nervy'), *own('dc_torn')],
    at_spawn=[home(n, nx, nz) for n, (nx, nz) in _DC_NESTS.items()],
    give=['mcyukkuri:oil_grain_budget 4', 'mcyukkuri:oil_grain_premium 4'],
    env=DAY, vantage=(0, 14, 180, 20),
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
_rj_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign(*_RJ_NAMES),
            # one of them has learned to dread its owner (fear 50, as after a few blows)
            (30, f'yukkuri scenario care_click {sel("rj_dread")} fear_owner'),
            # the owner stays 30 blocks off for 700 ticks (a welcome needs 600 ticks of real absence), then walks up
            (700, _owner_to(0, 8)),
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
    '主人离开半分钟多再走回来：黏人的那只扑跳着迎上去、克制的那只不会扑，怕主人的那只缩着不敢上前，每只只迎一次。过一会儿主人只摸其中一只，'
    '黏人又没耐性的那只挤过来鼓腮帮子、推搡她，克制的那只在旁边等着，怕主人的那只缩在后面；主人训斥了惹事的那只，它过一阵子主动走到被挤的那只面前道歉、贴脸和好。',
    '约 2 分钟', [
        *_call_court,
        # A walled yard: an attached pet whose owner is out of sight walks after him, so it is shut in with its housemates.
        box(-5, 0, -1, 5, 2, -1, 'minecraft:stone_bricks'), box(-5, 0, 9, 5, 2, 9, 'minecraft:stone_bricks'),
        box(-5, 0, -1, -5, 2, 9, 'minecraft:stone_bricks'), box(5, 0, -1, 5, 2, 9, 'minecraft:stone_bricks'),
        yk('reimu', -2, 2, 'rj_rubbed', uuid=uid('return_jealousy', 'rubbed'), lead=True, boldness=50, attachment=55, friendliness=45, self_control=60,
           yaw=0, extra=_CALM),
        yk('reimu', 2, 2, 'rj_clingy', uuid=uid('return_jealousy', 'clingy'), boldness=60, attachment=95, friendliness=40, self_control=10,
           yaw=0, extra=_CALM),
        yk('reimu', -2, 6, 'rj_calm', uuid=uid('return_jealousy', 'calm'), boldness=50, attachment=45, friendliness=70, self_control=85,
           yaw=0, extra=_CALM),
        yk('reimu', 2, 6, 'rj_dread', uuid=uid('return_jealousy', 'dread'), boldness=40, attachment=90, friendliness=40, self_control=15,
           yaw=0, extra=_CALM),
        *own('rj_rubbed'), *own('rj_clingy'), *own('rj_calm'), *own('rj_dread'),
        home('rj_rubbed', -2, 2), home('rj_clingy', 2, 2), home('rj_calm', -2, 6), home('rj_dread', 2, 6)], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=2050, commands=_rj_cmds, verify=_return_jealousy_check,
               expect=[r'\[greet\][^\n]*welcome owner=[^ ]+ kind=leap', r'\[greet\][^\n]*welcome owner=[^ ]+ kind=hang_back',
                       r'\[jealous\][^\n]*step=approach', r'\[jealous\][^\n]*step=puff', r'\[quarrel\][^\n]*apology to=',
                       r'\[social\][^\n]*reconcile answered peer='],
               forbid=[]))

# ====================================================================================================== a young gripped before its parent
# family/KinWitness: the parent pleads (or charges) while the hand grips its young, each scold, flick or taken hat raising the plea; let go,
# it licks the young (WoundComfort) and both carry a fright home to huddle at the nest (EmotionCourse.aftershock). A gentle lift is the contrast.
_gk_pa, _gk_pb, _gk_ca, _gk_cb, _gk_pc, _gk_pd = (_uuid_text('grip_kin', n) for n in ('pa', 'pb', 'ca', 'cb', 'pc', 'pd'))


def _grip_acts(child, start, prefix=''):
    """Grip, then flick, scold and take the hat in turn (clear of the grip's squeeze every 40 ticks and of the 20-tick contact pause), then let go
    once the 21-tick hat removal has played out in the hand (still inside the grip's 100 ticks)."""
    return [(start, f'yukkuri scenario care_click {sel(child)} {prefix}grip'),
            (start + 22, f'yukkuri scenario care_click {sel(child)} {prefix}flick'),
            (start + 44, f'yukkuri scenario care_click {sel(child)} {prefix}cold'),
            (start + 66, f'yukkuri scenario care_click {sel(child)} {prefix}take_accessory'),
            (start + 96, f'yukkuri scenario care_click {sel(child)} {prefix}release')]


_gk_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('gk_pa', 'gk_ca', 'gk_pb', 'gk_cb', 'gk_pc', 'gk_cc', 'gk_pd', 'gk_cd'),
            # The fearful mothers have learned to dread their owner (fear 50, as after a few blows).
            (25, f'yukkuri scenario care_click {sel("gk_pb")} fear_owner'), (26, f'yukkuri scenario care_click {sel("gk_pd")} fear_owner'),
            # The clinging mother's young is gripped first, at command tick 20: the scene-start hold lets go at tick 0 and the owner
            # assignment ends at 17, and a mother still at her nest hears the blows (from tick ~39 she would miss her young and fetch it
            # home in her mouth, which refuses the grip: reason=carried). One hand: the next act waits for the grip to let go (116).
            *_grip_acts('gk_ca', 20),
            # The person who gave the young back steps away a few blocks (the fearful mother retreats from the owner she dreads; the
            # reunion is not staged beside the source of her fear).
            (118, f'execute at {sel("gk_ca")} positioned ~-6 ~ ~ run yukkuri scenario tool_operator move'),
            # The dim mother's young waits where it was set at her doorway until its turn (a young that strolls off is one its mother
            # rightly fetches home, which took it out of the hand's reach in a land run) and is gripped as soon as the hand is free. It stands
            # under the shed's front edge, inside her home: a young outside it is a separated young her mother searches for and carries
            # home in her mouth (refusing the grip: reason=carried) from about tick 40, before the single hand is free for it.
            (81, f'yukkuri scenario hold {sel("gk_cb")} on'), (120, f'yukkuri scenario hold {sel("gk_cb")} off'),
            *_grip_acts('gk_cb', 122),
            (220, f'execute at {sel("gk_cb")} positioned ~8 ~ ~ run yukkuri scenario tool_operator move'),
            # The contrast on the two families of the south row, after both grips: a young lifted gently and set down before its mother.
            # A young set down away from its nest is one its mother rightly fetches home in her mouth, so the gripped young of the north
            # row are never lifted. Both families wait where they were set until their turn: a mother free to stroll loses sight of her young,
            # goes searching for it and has it in her mouth when the hand comes (the lift refused: reason=carried).
            *((t, f'yukkuri scenario hold {sel(tag)} {state}') for tags, off in ((('gk_pc', 'gk_cc'), 230), (('gk_pd', 'gk_cd'), 266))
              for tag in tags for t, state in ((20, 'on'), (off, 'off'))),
            (232, f'yukkuri scenario care_click {sel("gk_cc")} lift'), (265, f'yukkuri scenario care_click {sel("gk_cc")} release'),
            (268, f'yukkuri scenario care_click {sel("gk_cd")} lift'), (301, f'yukkuri scenario care_click {sel("gk_cd")} release'),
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
    if grip_a != [('grip', 'nuzzle_plea', '1'), ('flick', 'nuzzle_plea', '2'), ('scold', 'nuzzle_plea', '3'), ('take_accessory', 'nuzzle_plea', '3')]:
        return f"The clinging, clever mother nuzzles at the owner's feet and her plea rises a stage per act (capped at 3), got {grip_a}"
    grip_b = [(a, r, s) for a, r, s in stages[_gk_pb] if a != 'lift']
    if grip_b != [('grip', 'kowtow', '1'), ('flick', 'kowtow', '2'), ('scold', 'kowtow', '3'), ('take_accessory', 'kowtow', '3')]:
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
    '四对自家魔理沙母子。南边两对（没有窝）用来对比：轻轻抱起小油再放下，信任你的母亲（黏人）放心地笑着看，怕你的母亲紧绷着盯着。'
    '北边两对各在自己的窝里，小油就在窝门口：当着母亲的面「用力抓」小油，依次弹额头、训斥、摘下帽子（帽子在你手里从头上拿走，抓握不中断），然后松手。'
    '怕你的母亲在一步外发抖磕头；她不够聪明看穿失饰，但亲眼看着帽子被摘下，仍认得孩子，继续求情（没看见摘帽的笨亲油才认不出，见「失饰子油：笨亲油认不出」）。'
    '黏人的母亲冲到你脚边含泪蹭脚求情，每多做一件就哭得更凶，绝不咬你。松手后母亲过去舔孩子，然后母子俩带着惊惧缩回窝里紧贴发抖好一阵。',
    '约 1 分钟', [
        # North row: each mother rests in her own roofed nest, her young just out before its doorway (the north side, where she steps
        # out): the hand comes to the young before her eyes. On the closed side the nest hides the young and she goes searching for it.
        # South row: two families with no nest for the gentle lift; with no home there is nowhere to fetch a set-down young to.
        # The two nests are 14 blocks apart, out of earshot of the other young's blows.
        *_call_court, *shed(-7, -4), *shed(7, -4),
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
        *own('gk_pa'), *own('gk_ca'), *own('gk_pb'), *own('gk_cb'), *own('gk_pc'), *own('gk_cc'), *own('gk_pd'), *own('gk_cd')],
    # Each nest is its mother's before the first plan: a nest still unclaimed when the scene starts sends every adult out through
    # its doorway to claim it, the young trailing out of reach and fetched home in a mouth.
    at_spawn=[home('gk_pa', -7, -4), home('gk_pb', 7, -4)],
    env=DAY, vantage=(0, -13, 0, 25),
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

_gkw_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_grip_acts('gkw_child', 60, 'stranger_'),
             (900, 'yukkuri scenario tool_operator leave')]


def _grip_kin_wild_check(window):
    pa = _uuid_text('grip_kin_wild', 'parent')
    seen = [(_field(m, 'act'), _field(m, 'reaction'), _field(m, 'stage')) for v, _, m in _gk_rows(window, 'witness ') if v == pa]
    if seen[:1] != [('grip', 'charge', '1')] or [s for _, _, s in seen] != ['1', '2', '3', '3']:
        return f'The bold stray mother charges the stranger gripping her young and her anger rises a stage per act, got {seen}'
    shoves = [_field(m, 'damage') for v, _, m in _gk_rows(window, 'charge shove ') if v == pa]
    if not 1 <= len(shoves) <= 2 or set(shoves) != {'0'}:
        return f'She shoves the stranger once, the boldest a second time, and never hurts it, got {shoves}'
    if not [m for v, _, m in _gk_rows(window, 'comfort_lick ') if v == pa and _field(m, 'started') == 'true']:
        return 'Let go, the stray mother licks her young'
    if not [m for v, _, m in _gk_rows(window, 'nest_huddle ') if v == pa]:
        return 'Mother and young huddle together afterwards (where they are: a stray has no nest)'
    return None


add('grip_kin_wild', 'meadow', '当着野生亲油的面用力抓孩子：胆大的亲油冲撞你', '当着野生亲油的面抓孩子',
    '一对流浪的母子，母亲胆子很大。你用力抓起小油，依次弹额头、训斥、取下饰物后松手：母亲怒骂着冲过来撞你（只是推一下，不会伤到你；特别胆大的会再撞一次），'
    '松手后它过去舔孩子，然后母子俩带着惊惧挤在一起发抖好一阵。',
    '约 40 秒', [
        *_call_court,
        yk('reimu', 0, 0, 'gkw_parent', uuid=uid('grip_kin_wild', 'parent'), lead=True, boldness=95, attachment=80, intelligence=80, yaw=0,
           extra=_CALM),
        yk('reimu', 0, 2, 'gkw_child', uuid=uid('grip_kin_wild', 'child'), stage='child', boldness=20, yaw=0,
           kin=kin_of(Mother=uid('grip_kin_wild', 'parent')), extra=_CALM)],
    env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=950, commands=_gkw_cmds, verify=_grip_kin_wild_check,
               expect=[r'\[kin\][^\n]*witness parent=\d+ child=\S+ act=grip reaction=charge stage=1 ',
                       r'\[kin\][^\n]*charge shove target=\S+ damage=0',
                       r'\[kin\][^\n]*comfort_lick parent=\d+ child=\S+ started=true ',
                       r'\[kin\][^\n]*aftershock ', r'\[kin\][^\n]*nest_huddle parent='],
               forbid=[r'territory ram', r'reaction=(?:nuzzle_plea|kowtow)']))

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
    if _kc_lines(window, 'kin', 'comfort approach ', 'cb') or _kc_lines(window, 'kin', 'embrace ', 'cb') or _kc_lines(window, 'course', 'eased_by_kin ', 'pb'):
        return 'The young that does not cling came to its parent all the same'
    if any(not comes[p].isdigit() for p in ('pa', 'pd', 'pe', 'pg')):
        return f'The clinging young all come, by their own delay, got {comes}'
    if not int(comes['pa']) < int(comes['pg']):
        return f'The bold clinging young comes sooner than the timid clinging one, got A={comes["pa"]} G={comes["pg"]}'
    eased = {}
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
        # She waits for the one that comes to her: it goes round her to her side instead of making her dodge it.
        dodged = [(t, m) for t, m in _kc_lines(window, 'move', 'action=give_way ', parent)
                  if _field(m, 'walker') == _KC[child] and approach[0][0] <= t <= embrace[0][0]]
        if dodged:
            return f'{parent} must keep her place while her young comes to her, got {dodged}'
        # On open ground the eager families meet side by side, where she can gather it in.
        if not late and _field(embrace[0][1], 'side') == 'front':
            return f'The young of {parent} must press to her side, got {embrace[0]}'
    if not _rows(window, 'given kind=NEST'):
        return 'The fifth parent must be sent to her nest'
    control, bare, held = _kc_course(window, 'pc'), _kc_course(window, 'pb'), _kc_course(window, 'pa')
    if control is None or bare is None or held is None:
        return f'The scold courses of the control, the unembraced and the embraced parent must all end in the window, got {control} / {bare} / {held}'
    # The same scold at the same character: left alone a course lasts its length (1.0); the embrace shortens it by what it gained.
    ratios = {name: round(real / length, 2) for name, (length, real) in (('control', control), ('unembraced', bare), ('embraced', held))}
    if ratios['control'] < .95 or ratios['unembraced'] < .95 or ratios['embraced'] > ratios['control'] - .1:
        return f'The parent held by her young gets over the scold sooner than the control with no young, got {ratios} gained={eased}'
    return None


add('kin_comfort', 'meadow', '受罚后的亲子相依：幼体贴过来安慰低落的亲油', '受罚后的亲子相依安慰',
    '八家自家魔理沙。主人依次训斥其中七只亲油（一只被摘下帽子，一只训斥后被罚回窝，一只挨骂后它的小油被挪到木板屏后面看不见它，一只在小油贴着它时又挨一次骂），另一只没有孩子的亲油作对照。'
    '亲油挨骂后垂着头发抖，看得见她的自家小油按自己的依恋、胆量和成长来决定要不要凑过去、多久凑过去：依恋高又胆大的很快贴过来，'
    '胆小但依恋的拖很久才敢过来，不黏人的小油干脆不过来。小油贴到亲油身侧，亲油歪身靠过来，用辫子绕过小油把它拢在脸边，两只一起缓缓呼吸，再轻轻松开，之后亲油不再落回哭脸；情绪平复得比没有孩子的对照亲油快得多'
    '犹豫完了却看不见亲油的小油，会走到最后看见它的地方东张西望地找，找到了照样贴过去，找不到就含着泪放弃；贴着的时候亲油又挨骂，两只分开、亲油重新哭起来，过一会儿小油再过来'
    '（日志 `comfort notice`、`comfort seek`、`comfort approach`、`embrace`、`eased_by_kin`）。',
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
    env=DAY, vantage=(0, -14, 0, 25),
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
             # The wheel's own toggle: 跟着我 on a follower is its release (the separate 可以动了 entry is folded into it).
             (490, f'yukkuri scenario wheel_open {sel("fol_lured")}'),
             (500, f'yukkuri scenario care_click {sel("fol_lured")} wheel_cmd_follow'),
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
    '互动轮盘「喊它做事」里点「跟着我」，不用拴绳：听话又自制的那只在你身后紧跟，路过苹果也不动心；贪玩不听话的那只会被路边的苹果勾住，站着盯着不走，你再喊一声它就慌忙追上；'
    '点「可以动了」解除；你走到 30 格外，跟着的那只就跟丢了，指令自动结束。',
    '约 1 分钟', [
        *_call_court, item('minecraft:apple', 1, -3, 1, 'lure'),
        yk('reimu', 0, 3, 'fol_steady', uuid=uid('pet_call_follow', 'steady'), lead=True, self_control=100, attachment=70, boldness=50, extra=_CALM),
        yk('reimu', -5, 3, 'fol_lured', uuid=uid('pet_call_follow', 'lured'), self_control=0, boldness=100, attachment=50, friendliness=70, extra=_CALM),
        *own('fol_steady'), *own('fol_lured')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=1060, commands=_fol_cmds, verify=_follow_check,
               expect=[r'\[command\][^\n]*follow distracted', r'\[command\][^\n]*follow snapped_back by=recall',
                       r'\[command\][^\n]*ended kind=FOLLOW reason=lost_owner', r'\[command\][^\n]*ended kind=FOLLOW reason=released',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|DISTANT) [^\n]*acts_as=[^ \n]*\bcmd_follow>cmd_free'],
               forbid=[r'\[command\][^\n]*ended kind=FOLLOW reason=(?:danger|need|unanswered|asleep|busy)']))

_stay_fidget, _stay_steady = (_uuid_text('pet_call_stay', n) for n in ('fidget', 'steady'))
_stay_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('stay_steady', 'stay_fidget'),
              (20, _owner_to(-4, 0)),
              (30, f'yukkuri scenario care_click {sel("stay_fidget")} cmd_stay'), (31, f'yukkuri scenario care_click {sel("stay_steady")} cmd_stay'),
              (60, _owner_to(-4, -27)),
              (1490, _owner_to(4, 0)),
              (1495, f'yukkuri scenario wheel_open {sel("stay_steady")}'),
              (1500, f'yukkuri scenario care_click {sel("stay_steady")} wheel_cmd_stay'),
              (2500, 'yukkuri scenario tool_operator leave')]


def _stay_check(window):
    held = {u: m for u, _, m in _rows(window, 'stay held')}
    for pet in (_stay_fidget, _stay_steady):
        if pet not in held or float(_field(held[pet], 'drift')) > 2.5:
            return f'A pet told to stay keeps to its spot (drift within 2.5 blocks), got {held.get(pet)}'
    if _field(held[_stay_fidget], 'restless') != 'true' or _field(held[_stay_fidget], 'fidgeted') != 'true':
        return f'A pet with no self control fidgets before the stay is over, got {held[_stay_fidget]}'
    if _field(held[_stay_steady], 'restless') != 'false' or _field(held[_stay_steady], 'fidgeted') != 'false':
        return f'A pet with full self control holds the whole stay without a fidget, got {held[_stay_steady]}'
    fidget, steady = _ended(window, 'STAY', _stay_fidget), _ended(window, 'STAY', _stay_steady)
    if not fidget or _field(fidget[1], 'reason') != 'deadline':
        return f'The stay of the restless pet must run out by itself, got {fidget}'
    if not steady or _field(steady[1], 'reason') != 'released':
        return f'The steady pet stays until the owner says it may move, got {steady}'
    return None


add('pet_call_stay', 'town', '待在原地：坐不住的先溜号', '待在原地：坐不住的先溜号',
    '互动轮盘「喊它做事」里对两只宠物点「待在原地」，你走出 30 格外：自制力满的那只一直待着，不动不看别处；一点自制力都没有的那只过一阵就东张西望，等不到你就自己结束。你回来点「可以动了」放它走。',
    '约 2 分钟', [
        *_call_court,
        yk('reimu', -4, 3, 'stay_fidget', uuid=uid('pet_call_stay', 'fidget'), lead=True, self_control=0, boldness=100, attachment=40, extra=_CALM),
        yk('reimu', 4, 3, 'stay_steady', uuid=uid('pet_call_stay', 'steady'), self_control=100, boldness=50, attachment=70, extra=_CALM),
        *own('stay_fidget'), *own('stay_steady')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=2560, commands=_stay_cmds, verify=_stay_check,
               expect=[r'\[command\][^\n]*stay held', r'\[command\][^\n]*ended kind=STAY reason=deadline', r'\[command\][^\n]*ended kind=STAY reason=released',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|DISTANT) [^\n]*acts_as=[^ \n]*\bcmd_stay>cmd_free'],
               forbid=[r'\[command\][^\n]*ended kind=STAY reason=(?:danger|need|unanswered|asleep|busy|lost_owner)']))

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
               forbid=[r'\[command\][^\n]*ended kind=NEST reason=(?:no_nest|bed_refused|unreachable|danger|need|unanswered|asleep|busy)']))
# ====================================================================================================== every wheel click gets an answer
# `[interaction] ack action=<verb> latency=<ticks> ... escalated=<bool>` is the pet's "I heard you" beat; `[interaction] event <id> reason=...`
# the refusal or praise it plays by its numbers; `[interrogation] answer latency=<ticks>` how long the stern question's answer took.
_ans_soft, _ans_tough, _ans_bold = (_uuid_text('pet_answers', n) for n in ('soft', 'tough', 'bold'))
_ans_pets = [sel(n) for n in ('ans_soft', 'ans_tough', 'ans_bold')]
_ans_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('ans_bold', 'ans_tough', 'ans_soft'),
             *[(20 + i, f'yukkuri scenario care_click {pet} trust_owner') for i, pet in enumerate(_ans_pets)],
             # The bold one waits where it stands (the start hold, taken up again once it is trusted) until its own turn: free for 170 ticks it strolls
             # off and picks a cover home of its own, and a song is the pet's own say only within 10 blocks of its home (a body 11 off refused).
             (25, f'yukkuri scenario hold {_ans_pets[2]} on'),
             (30, f'yukkuri scenario owner_at {_ans_pets[0]} watch'),
             # a pet still on its song cooldown is invited to sing, twice in a row: the refusal is its own, the second one more visible
             (40, f'yukkuri scenario care_click {_ans_pets[0]} wheel_sing'), (44, f'yukkuri scenario care_click {_ans_pets[0]} wheel_sing'),
             # plain praise lands once; the second click inside the throttle is answered, and teaches nothing
             (80, f'yukkuri scenario care_click {_ans_pets[0]} wheel_praise'), (83, f'yukkuri scenario care_click {_ans_pets[0]} wheel_praise'),
             (120, f'yukkuri scenario owner_at {_ans_pets[1]} watch'), (130, f'yukkuri scenario care_click {_ans_pets[1]} wheel_sing'),
             (168, f'yukkuri scenario hold {_ans_pets[2]} off'), (170, f'yukkuri scenario owner_at {_ans_pets[2]} watch'), (180, f'yukkuri scenario care_click {_ans_pets[2]} wheel_sing'),
             # mid-song: the stern question is heard at once and answered inside the bound
             (260, f'yukkuri scenario care_click {_ans_pets[2]} wheel_question'),
             # A pet in a looping command pose still stops for the wheel: the pose is dropped and it attends as soon as it is free.
             (342, f'yukkuri scenario hold {_ans_pets[0]} on'), (346, f'yukkuri scenario owner_at {_ans_pets[0]} watch'),
             (350, f'yukkuri action {_ans_pets[0]} shy'), (352, f'yukkuri scenario wheel_hold {_ans_pets[0]} on'),
             (356, f'yukkuri scenario hold {_ans_pets[0]} off'), (372, f'yukkuri scenario wheel_hold {_ans_pets[0]} off'),
             # A bold impatient pet that does not trust its keeper questions the wait, sulks and walks off on its own; the wheel
             # closing while it is on its way does not cut the walk.
             (390, f'yukkuri scenario hold {_ans_pets[1]} on'), (400, f'yukkuri scenario owner_at {_ans_pets[1]} watch'),
             (404, f'yukkuri scenario care_click {_ans_pets[1]} distrust_owner'),
             (406, f'yukkuri scenario wheel_hold {_ans_pets[1]} on'), (410, f'yukkuri scenario hold {_ans_pets[1]} off'),
             (560, f'yukkuri scenario wheel_hold {_ans_pets[1]} off'),
             (700, 'yukkuri scenario tool_operator leave')]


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
    attended = rows(_ans_soft, r'wheel_wait attending after=(\d+) deferred=command(?:,\w+)* player=')
    if len(attended) != 1 or int(attended[0][2]) > 5:
        return f'A pet in a command pose must stop and attend as soon as the body is free, got {[m.group(0)[-90:] for m in attended]}'
    if not rows(_ans_soft, r'wheel_wait started [^\n]*deferred=command(?:,\w+)* player='):
        return 'The wait must record the command pose that deferred it'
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
    '依次点互动轮盘：对还在冷却的「软」灵梦点两次「唱歌」，它立刻露出不愿意的反应，第二次更明显；「夸夸」它马上有夸奖反应，紧接着再点一下它只会接着演更明显的反应、不会多涨好感；'
    '对另一只性格不同的灵梦点「唱歌」，拒绝的样子不一样；对胆大的魔理沙先邀请它唱歌，唱到一半点「严厉盘问」：它马上转向你，随后给出盘问的回答。最后按住轮盘不放：正摆着姿势的灵梦立刻停下望着你，关闭时鞠躬收尾；不信任你、胆大又没耐心的灵梦等一阵后哼着走开，走到几步外才停。',
    '约 35 秒', [
        *_call_court,
        yk('reimu', -6, 3, 'ans_soft', uuid=uid('pet_answers', 'soft'), lead=True, boldness=25, attachment=80, self_control=80,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'),
        yk('reimu', 0, 3, 'ans_tough', uuid=uid('pet_answers', 'tough'), boldness=85, attachment=25, self_control=20,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:6000}'),
        yk('marisa', 6, 3, 'ans_bold', uuid=uid('pet_answers', 'bold'), boldness=90, attachment=40, self_control=50,
           extra='YukkuriDailyLife:{Boredom:0,Affection:0,Cooldown:0}'),
        *own('ans_soft'), *own('ans_tough'), *own('ans_bold'), home('ans_soft', -6, 3), home('ans_tough', 0, 3), home('ans_bold', 6, 3)], env=DAY, vantage=(0, 12, 180, 20),
    protagonists=['ans_soft', 'ans_tough'],
    smoke=dict(ticks=740, commands=_ans_cmds, verify=_answers, verify_trace=True,
               expect=[r'\[interaction\][^\n]*ack action=question latency=(?:\d|10) ', r'\[interrogation\][^\n]*answer latency=(?:\d|[1-3]\d|4[0-5]) beat=\w+ shown=true',
                       r'\[interaction\][^\n]*event pet_praised ', r'\[interaction\][^\n]*event invite_refuse reason=(?:leisure|fear|occupied) ',
                       r'\[interaction\][^\n]*ack action=praise latency=0 [^\n]*escalated=true',
                       r'\[interaction\][^\n]*wheel_wait attending after=\d+ deferred=command(?:,\w+)* ',
                       r'\[interaction\][^\n]*wheel_wait closing kind=ATTENDED ',
                       r'\[interaction\][^\n]*wheel_wait decision=wander_off ',
                       r'\[interaction\][^\n]*wheel_wait left reason=arrived'],
               forbid=[r'penance begin']))

# ====================================================================================================== repeated 问近况 answers by stats (HS-14)
_ar_fond, _ar_fear, _ar_neutral = (_uuid_text('pet_ask_repeat', n) for n in ('fond', 'fear', 'neutral'))
_AR_CLIPS = {'greet': 28, 'look_around': 80, 'droop': 80, 'sway': 48, 'shy': 40, 'tremble': 10}


def _ar_clicks(name, start):
    p = sel(name)
    out = []
    for i in range(4):
        t = start + i * 90
        out += [(t - 1, f'yukkuri scenario owner_at {p} watch'), (t, f'yukkuri scenario care_click {p} wheel_ask')]
    return out


_ar_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('ask_fond', 'ask_fear', 'ask_neutral'),
            (20, f'yukkuri scenario care_click {sel("ask_fond")} trust_owner'),
            *_ar_clicks('ask_fond', 40),
            (390, f'yukkuri scenario care_click {sel("ask_fear")} fear_owner'),
            *_ar_clicks('ask_fear', 400),
            *_ar_clicks('ask_neutral', 740),
            (1110, 'yukkuri scenario tool_operator leave')]


def _ar_timeline(trace, who):
    rows, state = [], {}
    for line in trace:
        if who not in line:
            continue
        row = json.loads(line.split('[trace] ', 1)[1])
        if row.get('k') == 'st' and row.get('u') == who:
            state = {**state, **row['st']}
            rows.append((row['t'], dict(state)))
    return rows


def _ask_repeat_check(window, trace):
    """Four asks in 13.5 s split by stats (fond -> worry, fearful -> fear, neutral -> plain), add 0 unease, show the branch's face in the per-tick trace, and release every clip."""
    ask_re = re.compile(
        r'\[care\][^\n]*uuid=(\S+) t=(\d+) [^\n]*?(?:ask_plain mood=(\w+) clip=(\w+) face=(\S+) h=\S+ f=\S+ unease=(\S+) shown=(\w+)'
        r'|ask_repeat kind=(\w+) heavy=(\w+) clip=(\w+) face=(\S+) line=(\S+) h=\S+ f=\S+ worry=\S+ fear=\S+ unease=(\S+) shown=(\w+))')
    asks = {}
    for m in ask_re.finditer(window):
        if m[3] is not None:
            asks.setdefault(m[1], []).append((int(m[2]), 'PLAIN', False, m[4], m[5], 'mood_' + m[3], float(m[6]), m[7]))
        else:
            asks.setdefault(m[1], []).append((int(m[2]), m[8], m[9] == 'true', m[10], m[11], m[12], float(m[13]), m[14]))
    beats = {}
    for m in re.finditer(r'\[choreo\][^\n]*uuid=(\S+) t=(\d+) [^\n]*beat=(ask_\w+) face=(\S+) line=(\S+)', window):
        beats.setdefault(m[1], []).append((int(m[2]), m[3], m[4], m[5]))
    expected = {
        'fond': (_ar_fond, [('PLAIN', False, 'greet', 'open_smile', 'mood_good'), ('PLAIN', False, 'greet', 'open_smile', 'mood_good'),
                            ('WORRY', False, 'sway', 'thinking', 'ask_repeat_worry'), ('WORRY', True, 'sway', 'teary_smile', 'ask_repeat_worry')]),
        'fear': (_ar_fear, [('PLAIN', False, 'look_around', 'neutral', 'mood_ok'), ('PLAIN', False, 'look_around', 'neutral', 'mood_ok'),
                            ('FEAR', False, 'shy', 'teary_frown', 'ask_repeat_fear'), ('FEAR', True, 'tremble', 'afraid', 'ask_repeat_fear')]),
        'neutral': (_ar_neutral, [('PLAIN', False, 'look_around', 'neutral', 'mood_ok')] * 4),
    }
    for name, (who, want) in expected.items():
        got = asks.get(who, [])
        if len(got) != 4:
            return f'Pet {name} must answer 4 asks, got {len(got)}: {got}'
        summary = [(k, h, c, f, ln) for _, k, h, c, f, ln, _, _ in got]
        if summary != want:
            return f'Pet {name} branches mismatch: want {want}, got {summary}'
        if any(sh != 'true' for *_, sh in got):
            return f'Pet {name} had an unshown ask reaction: {got}'
        uneases = [u for _, _, _, _, _, _, u, _ in got]
        if any(b > a + 0.01 for a, b in zip(uneases, uneases[1:])):
            return f'Pet {name} unease rose across repeated asks: {uneases}'
        if name in ('fond', 'neutral') and any(u > 0.01 for u in uneases):
            return f'Pet {name} must stay at 0 unease, got {uneases}'
        pet_beats = beats.get(who, [])
        if len(pet_beats) != 4 or [face for _, _, face, _ in pet_beats] != [f for *_, f, _ in want]:
            return f'Pet {name} choreo beats must show the 4 faces of its branch {[f for *_, f, _ in want]}, got {pet_beats}'
        beat_lines = [ln for _, _, _, ln in pet_beats]
        want_lines = [ln for *_, ln in want]
        if beat_lines != want_lines:
            return f'Pet {name} choreo beat lines mismatch: want {want_lines}, got {beat_lines}'
        rows = _ar_timeline(trace, who)
        if not rows:
            return f'Pet {name} missing from dense trace'
        for idx, (t, kind, _, clip, face, _, _, _) in enumerate(got):
            win = [st for at, st in rows if t <= at <= t + 5]
            if not any(st.get('face') == face for st in win):
                return f'Pet {name} ask #{idx + 1} ({kind}) face {face} absent in trace at t={t}..{t + 5}: {[st.get("face") for st in win]}'
            if not any(st.get('animation') == clip for st in win):
                return f'Pet {name} ask #{idx + 1} ({kind}) clip {clip} absent in trace at t={t}..{t + 5}: {[st.get("animation") for st in win]}'
            dur = _AR_CLIPS[clip]
            next_t = got[idx + 1][0] if idx + 1 < len(got) else t + dur + 80
            # The ask's clip belongs to its reaction (no hold goal): it must leave `clip` on its own before the next ask.
            rel_anim = [(at, st.get('animation')) for at, st in rows if t + dur - 1 <= at < min(next_t, t + dur + 60)]
            if not any(anim != clip for _, anim in rel_anim):
                return f'Pet {name} ask #{idx + 1} clip {clip} stayed stuck in animation after {dur} ticks (t={t}): {rel_anim[:6]}'
    return None


add('pet_ask_repeat', 'house', '反复问近况：按数值分流', '反复问近况：按数值分流',
    '操作顺序：1. 对一只宠物开互动轮盘选「问近况」，它先按当前心情照常回答（有未回应的请求先复述请求）；2. 约 15 秒内再连续选 3 次「问近况」（共 4 次）。'
    '左边亲近信任的灵梦先摇晃思索、问多后含泪微笑担心主人；中间胆小怕主的灵梦先害羞皱眉含泪、问多后发抖害怕以为做错事；右边普通中性的魔理沙始终按普通心情回应。'
    '反复问近况不加不安，每次动作片段播完都会收回，不会卡在四下张望。',
    '约 1 分钟', [
        *_call_court,
        yk('reimu', -6, 3, 'ask_fond', label='亲近信任', uuid=uid('pet_ask_repeat', 'fond'), lead=True,
           friendliness=90, attachment=85, boldness=75, self_control=40, intelligence=60, extra=_CALM),
        yk('reimu', 0, 3, 'ask_fear', label='胆小怕主', uuid=uid('pet_ask_repeat', 'fear'),
           friendliness=40, attachment=40, boldness=15, self_control=40, intelligence=50, extra=_CALM),
        yk('marisa', 6, 3, 'ask_neutral', label='普通中性', uuid=uid('pet_ask_repeat', 'neutral'),
           friendliness=40, attachment=30, boldness=75, self_control=40, intelligence=60,
           extra='YukkuriDailyLife:{Boredom:55,Affection:0,Cooldown:6000}'),
        set_status('ask_fear', 'mood.unease', 38),
        *own('ask_fond'), *own('ask_fear'), *own('ask_neutral'),
        home('ask_fond', -6, 3), home('ask_fear', 0, 3), home('ask_neutral', 6, 3)], env=DAY, vantage=(0, 12, 180, 20),
    smoke=dict(ticks=1140, commands=_ar_cmds, verify=_ask_repeat_check, verify_trace=True,
               expect=[r'\[care\][^\n]*ask_repeat kind=WORRY heavy=false clip=sway face=thinking line=ask_repeat_worry ',
                       r'\[care\][^\n]*ask_repeat kind=WORRY heavy=true clip=sway face=teary_smile line=ask_repeat_worry ',
                       r'\[care\][^\n]*ask_repeat kind=FEAR heavy=false clip=shy face=teary_frown line=ask_repeat_fear ',
                       r'\[care\][^\n]*ask_repeat kind=FEAR heavy=true clip=tremble face=afraid line=ask_repeat_fear ',
                       r'\[care\][^\n]*ask_plain mood=ok clip=look_around face=neutral '],
               forbid=[r'\[mind\][^\n]* shock ', r'penance begin']))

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
_SB_BOLD_RULES = [
    'execute if entity @s[type=minecraft:player] store result score #sb_now museum run time query gametime',
    _SB_PLAYER + 'scoreboard players remove #sb_now museum 300',
    'execute if entity @s[type=minecraft:player] if score #sb_now museum matches ..0 run scoreboard players set #sb_now museum 1',
    _SB_PLAYER + 'data modify storage mcylab:sb c set value {HasRules:1b,RulesMask:7,RuleVersion:1,Version:1,Rule:"no_singing",Guilt:"SECRET",Evidence:0,At:1L,ReactAfter:0L}',
    _SB_PLAYER + 'data modify storage mcylab:sb c.RulesOwner set from entity @s UUID',
    _SB_PLAYER + 'data modify storage mcylab:sb c.ToldOwner set from entity @s UUID',
    _SB_PLAYER + 'data modify storage mcylab:sb c.Owner set from entity @s UUID',
    'execute if entity @s[type=minecraft:player] store result storage mcylab:sb c.At long 1 run scoreboard players get #sb_now museum',
    _SB_PLAYER + f'data modify entity {sel("sb_bold")} YukkuriPet.Conscience set from storage mcylab:sb c',
]
_SB_OP = '@p[name=MuseumOperator,distance=..128]'
_sb_smoke_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    # Match WearOwner to MuseumOperator before _owner_assign transfers custody, so sb_child keeps its knit swaddle.
    (2, f'data modify entity {sel("sb_child")} YukkuriPet.Care.WearOwner set from entity {_SB_OP} UUID'),
    *_owner_assign(*_SB_NAMES),
    (20, f'execute as {_SB_OP} run yukkuri scenario badge {sel("sb_clingy")} silver false'),
    (21, f'execute as {_SB_OP} run yukkuri scenario badge {sel("sb_bold")} bronze false'),
    (22, f'yukkuri scenario care_click {sel("sb_clingy")} trust_owner'),
    # Start sb_timid at high fear (100): the rubs show the fearful branches, and each completed rub halves fear, so its praise lands relieved or glad.
    (23, f'yukkuri status fear {sel("sb_timid")} {_SB_OP} 100'),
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
    # 1. E01 rub: timid fear-of-owner Patchouli 2x (flinch/stiff tremble).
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
    '可按顺序自由试玩：①屋里银章灵梦（黏人信任）空手右键摸、R 盘夸/抱起/放下/连问近况 4 次/躺下/展示臀部/摘徽章；可给①灵梦勾「不准唱歌」，再看②魔理沙或④爱丽丝眼红/警惕（不哭脸），点「同步到附近」；'
    '②西南圆石地铜章魔理沙（大胆冷淡·怀禁唱秘密）走开到 L 形木墙外等它偷唱，听见闷唱声、字幕与墙边极淡音符先别露面（不透漏名字与原歌），过几秒绕墙角撞见即停歌惊住并恢复正常表现；若等唱完再上前，点「问乖不乖」「严厉盘问」→「继续逼问」拆穿；也可放倒滚动看硬地擦伤、开南门试禁出院；'
    '③屋里帕秋莉（胆小怕主·开场即矛盾依恋）潜行轻摸、抱起、用力抓后松手、连训中取饰物看顺延升级、训后喂廉价粮看垂眼含泪慢嚼与优质粮回升、再连摸看台阶回升、连问近况 4 次，或「问乖不乖→严厉盘问→严厉盘问」看喊冤；'
    '④中庭脏污爱丽丝拿湿布连擦（西棚炼药锅可沾水）、喂廉价与优质粮对照挑食、取还发带；'
    '⑤中庭饥渴小橙当面补空食盆与空饮水器、按 Q 丢毛线球、R 盘做操；放苹果进中庭食盆(3,0,3)并勾「不准擅自吃东西」，流口水时空手右键准吃这一份，偷吃被抓对照「原谅」「训斥」「弹额头」「罚它回窝」；'
    '⑥⑦东棚妖梦母子（母亲精力耗尽睡在东棚窝里，先大声训斥叫醒看醒后迷糊放慢，醒后可试：轻轻抱起小妖梦看母亲微笑、当面用力抓并取下小妖梦发带看抬离不消失与松手舔舐回窝紧贴、训斥母亲看小妖梦贴过来相依安慰、R 盘脱下襁褓布）；'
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
              '\'{"text":"不准擅吃"}\',\'{"text":"放苹果进盆"}\',\'{"text":"流口水时空手"}\',\'{"text":"右键准吃一份"}\']}}'),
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
        _SB_PLAYER + f'yukkuri status relate {sel("sb_clingy")} @s 60',
        _SB_PLAYER + f'yukkuri status relate {sel("sb_mother")} @s 50',
        _SB_PLAYER + f'yukkuri status fear {sel("sb_timid")} @s 42',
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
                       r'\[interaction\][^\n]*rub beat branch=fear_extreme_stiff ',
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
                 (40, f'yukkuri scenario care_click {_wheel_pet} grip'),
                 (50, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 # each of the three is done to the held body in turn, past the 20-tick contact pause and clear of the grip's own squeeze
                 # (every 40 ticks); the hold goes on (the next wheel is read after the last)
                 (62, f'yukkuri scenario care_click {_wheel_pet} flick'),
                 (84, f'yukkuri scenario care_click {_wheel_pet} cold'),
                 (106, f'yukkuri scenario care_click {_wheel_pet} take_accessory'),
                 (110, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 # Let the staged 21-tick take-off (7t approach + 14t lift) finish and commit while still gripped (tick 127), before releasing (tick 132).
                 (132, f'yukkuri scenario care_click {_wheel_pet} release'),
                 # the design's one 滚动·放倒 item: on the standing pet it lays it down; past the contact pause, on the pet on its back, it rolls it
                 (154, f'yukkuri scenario owner_at {_wheel_pet} watch'),
                 (156, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (158, f'yukkuri scenario care_click {_wheel_pet} wheel_lay_down'),
                 (182, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (184, f'yukkuri scenario care_click {_wheel_pet} wheel_lay_down'),
                 (256, 'yukkuri scenario tool_operator leave')]
add('wheel_gripped', 'town', '轮盘：用力抓着时的抓握盘', '轮盘：用力抓着时的抓握盘',
    '互动轮盘选「用力抓」把灵梦抓在手里：轮盘变成四个大扇区的抓握盘，正上方是「松手放下」，另有「训斥」「弹额头」「取下饰物」。依次点后三项：它一直被你抓着、没有掉下来，'
    '点「取下饰物」后她先看见手伸来、按性格缩身或挣扎，再被摘下并在手里露出失饰反应（饰物始终只在一处），取走后「取下饰物」就不再出现；最后点「松手放下」才放它回地面。随后在「管教与惩罚」里点「放倒」把它仰面放倒，趁它还躺着再开轮盘，同一项变成「滚动」，点它就把仰躺的它沿地面滚出去。',
    '约 15 秒', [
        *_call_court,
        yk('reimu', 0, 3, 'wheel_pet', lead=True, boldness=60, attachment=60, extra=_CALM),
        *own('wheel_pet')], env=DAY, vantage=(0, 12, 180, 20),
    smoke=dict(ticks=300, commands=_gripped_cmds,
               expect=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET ', r'operation started; actor=\S+ pose=GRIP ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=GRIPPED shown=release,cold,flick,take_accessory enabled=',
                       r'care result; actor=\S+ action=COLD success=true [^\n]*pose=GRIP',
                       r'care result; actor=\S+ action=FLICK success=true [^\n]*pose=GRIP',
                       r'care result; actor=\S+ action=TAKE_ACCESSORY success=true [^\n]*pose=GRIP',
                       r'\[headwear\][^\n]*hat take start stage=approach reaction=(?:shrink|struggle|startle) approach=\d+ lift=\d+ hold=GRIP',
                       r'\[headwear\][^\n]*hat motion=HAT_REMOVE [^\n]*hold=GRIP stage=lift',
                       r'\[headwear\][^\n]*taken player=',
                       r'\[headwear\][^\n]*hat take committed reaction=(?:shrink|struggle|startle) hold=GRIP',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=GRIPPED shown=release,cold,flick enabled=',
                       r'care result; actor=\S+ action=RELEASE success=true', r'operation ended; actor=\S+ pose=GRIP [^\n]*reason=released',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET shown=[^ \n]*\blay_down\b', r'operation started; actor=\S+ pose=SUPINE ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET [^\n]*acts_as=[^ \n]*\blay_down>roll\b',
                       r'operation ended; actor=\S+ pose=SUPINE [^\n]*reason=rolled', r'operation started; actor=\S+ pose=ROLL ',
                       r'care result; actor=\S+ action=ROLL success=true',
                       r'\[action\][^\n]*start id=operation_roll owner=operation_roll ',
                       r'operation ended; actor=\S+ pose=ROLL elapsed=(?:[2-4]\d|50) remaining=\d+ reason=(?:timeout|operator_unreachable)',
                       r'\[action\][^\n]*end id=operation_roll outcome=INTERRUPTED why=(?:timeout|operator_unreachable)'],
               forbid=[_HELD_ENDS % 'GRIP', r'\[interaction\][^\n]*wheel_open [^\n]*shown=[^ \n]*\broll\b',
                       r'interaction refused; player=\S+ action=(?:roll|lay_down) ',
                       r'operation ended; [^\n]*pose=ROLL [^\n]*reason=(?:motor_refused|motor_ended)\b']))

_carried_cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset'),
                 (10, f'yukkuri scenario owner_at {_wheel_pet} watch'),
                 (30, f'yukkuri scenario care_click {_wheel_pet} lift'),
                 (45, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (55, f'yukkuri scenario care_click {_wheel_pet} praise'),
                 (80, f'yukkuri scenario care_click {_wheel_pet} rub'),
                 (105, f'yukkuri scenario care_click {_wheel_pet} cold'),
                 (115, f'yukkuri scenario wheel_open {_wheel_pet}'),
                 (130, f'yukkuri scenario care_click {_wheel_pet} release'),
                 (180, 'yukkuri scenario tool_operator leave')]
add('wheel_carried', 'town', '轮盘：抱在手里时的放下盘', '轮盘：抱在手里时的放下盘',
    '互动轮盘选「抱起来」抱着灵梦：轮盘变成「放下 / 摸摸 / 夸夸 / 训斥」四个大扇区，正上方是「放下」。摸它、夸它、骂它它都还抱在你手里，只有点「放下」才放回地面。',
    '约 10 秒', [
        *_call_court,
        yk('reimu', 0, 3, 'wheel_pet', lead=True, boldness=60, attachment=80, extra=_CALM),
        *own('wheel_pet')], env=DAY, vantage=(0, 12, 180, 20),
    smoke=dict(ticks=230, commands=_carried_cmds,
               expect=[r'operation started; actor=\S+ pose=LIFT ',
                       r'\[interaction\][^\n]*wheel_open pet=\d+ mode=CARRIED shown=release,rub,praise,cold enabled=',
                       r'care result; actor=\S+ action=PRAISE success=true [^\n]*pose=LIFT',
                       r'care result; actor=\S+ action=RUB success=true [^\n]*pose=LIFT',
                       r'care result; actor=\S+ action=COLD success=true [^\n]*pose=LIFT',
                       r'care result; actor=\S+ action=RELEASE success=true', r'operation ended; actor=\S+ pose=LIFT [^\n]*reason=released'],
               forbid=[_HELD_ENDS % 'LIFT']))

_VERDICT_PETS = ('timid_a', 'timid_b', 'bold_a', 'bold_b')
_verdict_cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset')]
for _i, _name in enumerate(_VERDICT_PETS):
    _p, _base = sel(_name), 30 + 240 * _i
    # the owner takes each pet in turn (the secret is the pet's own: it is written once the owner is its keeper); the question and the wheel read 150 ticks later
    _verdict_cmds += [(10 + _i, f'yukkuri scenario owner_at {_p} watch'),
                      (14 + _i, f'data merge entity {_p} {{YukkuriPet:{{Conscience:{{Rule:"no_singing",Owner:{_WHEEL_OPERATOR_NBT},At:0L,Guilt:"SECRET",'
                                f'Evidence:{1 if _name.startswith("timid") else 0},ReactAfter:0L}}}}}}'),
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
    '四只背着「不准唱歌」秘密的自家宠物，依次被严厉盘问：胆小心虚的认罪后趴着等发落，轮盘是「摸摸（原谅）/ 训斥 / 弹额头 / 罚它回窝」；胆大机灵的嘴硬否认，轮盘是「继续逼问 / 训斥 / 弹额头 / 算了放过」；'
    '两种盘的最后都有「完整盘」，点了就换成完整的互动轮盘。',
    '约 1 分钟', [
        *_rule_court,
        yk('reimu', -4, 1, 'timid_a', lead=True, boldness=5, intelligence=15, self_control=20, attachment=90, extra=_CALM),
        yk('reimu', -1, 1, 'timid_b', boldness=5, intelligence=15, self_control=20, attachment=90, extra=_CALM),
        yk('reimu', 2, 1, 'bold_a', boldness=100, intelligence=100, self_control=90, attachment=10, extra=_CALM),
        yk('reimu', 4, 1, 'bold_b', boldness=100, intelligence=100, self_control=90, attachment=10, extra=_CALM),
        *(cmd for n in _VERDICT_PETS for cmd in (*own(n), home(n, 0, -4)))], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=1060, commands=_verdict_cmds, verify=_wheel_verdict_check,
               expect=[r'\[rules\][^\n]*questioned kind=QUESTION state=SECRET', r'\[interaction\][^\n]*wheel_open pet=\d+ mode=PET shown='],
               forbid=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:DISTANT|BOUND|GRIPPED)']))

# ====================================================================================================== the three questions as a ladder
# Each step leaves unease on the pet (`[interrogation] step=<1 ask|2 ask_good|3 question> kind= guilty= tension= gain= outcome=`); the unease it carries into
# the next step is the tension that wears its nerve down. The guilty pets keep the no_singing secret (written like wheel_verdict).
_LADDER = re.compile(r'\[interrogation\][^\n]*uuid=(\S+) t=(\d+) [^\n]*step=(\d) kind=(\w+) guilty=(\w+) tension=(\S+) gain=(\S+) outcome=(\w+)')


def _ladder_rows(window):
    rows = {}
    for m in _LADDER.finditer(window):
        rows.setdefault(m[1], []).append((int(m[3]), float(m[6]), m[8]))
    return rows


def _ladder_cmds(plan, secret_pets, pets):
    """plan: {pet: (base tick, [(offset, click)])}. The owner takes each pet in turn first (the secret is written once the owner is its keeper; ReactAfter keeps the pet from shying in front of the owner, which would hand the owner evidence)."""
    cmds = [(1, 'yukkuri scenario tool_operator enter'), (2, 'yukkuri scenario house_reset')]
    for i, name in enumerate(pets):
        p = sel(name)
        cmds.append((10 + i, f'yukkuri scenario owner_at {p} watch'))
        if name in secret_pets:
            cmds.append((14 + i, f'data merge entity {p} {{YukkuriPet:{{Conscience:{{Rule:"no_singing",Owner:{_WHEEL_OPERATOR_NBT},At:0L,Guilt:"SECRET",Evidence:0,ReactAfter:99999999L}}}}}}'))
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
    '四只背着「不准唱歌」秘密的灵梦。不胆大也不胆小的甲只被「严厉盘问」一次：它硬撑着否认。乙1、乙2数值一样，依次被「问近况」「问它乖不乖」「严厉盘问」：前两问它发抖、冒汗，每一问都让它更紧张，到第三问多半扛不住认错。'
    '胆大机灵的丁走同样三问，从头到尾面不改色，还是编借口。',
    '约 1 分半', [
        *_rule_court,
        yk('reimu', -4, 1, 'lad_a', uuid=uid('pet_ladder', 'a'), lead=True, boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', -1, 1, 'lad_b1', uuid=uid('pet_ladder', 'b1'), boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', 2, 1, 'lad_b2', uuid=uid('pet_ladder', 'b2'), boldness=35, intelligence=60, self_control=35, attachment=35, extra=_LAD_CALM),
        yk('reimu', 4, 1, 'lad_c', uuid=uid('pet_ladder', 'c'), boldness=100, intelligence=100, self_control=90, attachment=10, extra=_LAD_CALM),
        *(cmd for n in _LAD_PETS for cmd in (*own(n), home(n, 0, -4)))], env=DAY, vantage=(0, 4),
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
        yk('reimu', -2, 1, 'ladi_bold', uuid=uid('pet_ladder_innocent', 'bold'), lead=True, boldness=75, intelligence=70, attachment=50, extra=_LAD_CALM),
        yk('reimu', 2, 1, 'ladi_timid', uuid=uid('pet_ladder_innocent', 'timid'), boldness=10, intelligence=50, attachment=60, extra=_LAD_CALM),
        *(cmd for n in _LADI_PETS for cmd in (*own(n), home(n, 0, -4)))], env=DAY, vantage=(0, 4),
    smoke=dict(ticks=1180, commands=_ladi_cmds, verify=_ladder_innocent_check,
               expect=[r'\[interrogation\][^\n]*step=3 kind=QUESTION guilty=false [^\n]*outcome=INNOCENT_SAD', r'\[interrogation\][^\n]*step=3 kind=QUESTION guilty=false [^\n]*outcome=INNOCENT_SCARED'],
               forbid=[r'penance begin', r'\[rules\][^\n]*caught rule=', r'\[interrogation\][^\n]*guilty=true']))

_afar_a, _afar_b = (_uuid_text('wheel_afar', n) for n in ('open', 'wall'))
_afar_cmds = [(1, 'yukkuri scenario tool_operator enter'), *_owner_assign('afar_open', 'afar_wall'),
              (20, _owner_to(0, -4)),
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
    '你站在院子这头，一只自家宠物在十几格外的空地上，另一只在隔着厚墙的小间里。对准它们按互动键，都是隔空喊话盘；盘里的「查看档案」在看得见它时可点，打开的档案窗只能看（家规也不能改），隔着墙看不见就是灰的。',
    '约 10 秒', [
        *_call_court, box(3, 0, -9, 4, 3, 1, 'minecraft:stone_bricks'), box(5, 0, -9, 10, 2, -9, 'minecraft:stone_bricks'),
        box(5, 0, 1, 10, 2, 1, 'minecraft:stone_bricks'), box(10, 0, -8, 10, 2, 0, 'minecraft:stone_bricks'),
        yk('reimu', 0, 8, 'afar_open', uuid=uid('wheel_afar', 'open'), lead=True, boldness=60, attachment=60, extra=_CALM),
        yk('reimu', 8, -4, 'afar_wall', uuid=uid('wheel_afar', 'wall'), boldness=50, attachment=50, extra=_CALM),
        *own('afar_open'), *own('afar_wall')], env=DAY, vantage=(0, 14, 180, 20),
    smoke=dict(ticks=110, commands=_afar_cmds, verify=_afar_check,
               expect=[r'\[interaction\][^\n]*profile opened readonly=true', r'interaction refused; player=\S+ action=profile reason=sight'],
               forbid=[r'\[interaction\][^\n]*wheel_open pet=\d+ mode=(?:PET|GRIPPED|BOUND)']))

# ====================================================================================================== newcomer pet settling (F16 chain 6)
_NC_PETS = ('nc_timid', 'nc_bold', 'nc_flicked')
_nc_ids = {slot: _uuid_text('pet_newcomer', slot) for slot in ('timid', 'bold', 'flicked')}
_nc_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign(*_NC_PETS),
    # Timid newcomer: spaced gentle contacts walk cleanly through forced_smile -> peek -> teary_smile -> sleep_ok.
    (40, f'yukkuri scenario owner_at {sel("nc_timid")} watch'),
    (41, f'yukkuri scenario care_click {sel("nc_timid")} rub'),
    # Bold newcomer: starts directly at peek on its first gentle lift (skips forced_smile), then released cleanly.
    (70, f'yukkuri scenario owner_at {sel("nc_bold")} watch'),
    (71, f'yukkuri scenario care_click {sel("nc_bold")} lift'),
    (105, f'yukkuri scenario care_click {sel("nc_bold")} release'),
    (130, f'yukkuri scenario care_click {sel("nc_timid")} owner_wet_cloth'),
    # Regressed newcomer: climbs forced_smile -> peek -> teary_smile, then a cold slight regresses it back down naturally.
    (160, f'yukkuri scenario owner_at {sel("nc_flicked")} watch'),
    (161, f'yukkuri scenario care_click {sel("nc_flicked")} rub'),
    (220, f'yukkuri scenario care_click {sel("nc_timid")} owner_wet_cloth'),
    (245, f'yukkuri scenario care_click {sel("nc_flicked")} owner_wet_cloth'),
    (300, f'yukkuri scenario care_click {sel("nc_timid")} owner_premium_grain'),
    (335, f'yukkuri scenario care_click {sel("nc_flicked")} owner_wet_cloth'),
    (390, f'yukkuri scenario owner_at {sel("nc_flicked")} watch'),
    (391, f'yukkuri scenario care_click {sel("nc_flicked")} dislike'),
    (470, 'yukkuri scenario tool_operator leave'),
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
    '三只刚到家（亲密 0）的新宠物。左边的胆小灵梦经轻抚、擦洗与投喂优质粮，从拘谨强笑一步步转为探看、含泪微笑、彻底安心；'
    '中间胆大的魔理沙第一次抱起便直接跳过强笑进入探看；右边同样胆小的灵梦原本已缓和到含泪微笑，被冷脸嫌弃后因亲密跌落与畏惧自然退回拘谨强笑。',
    '约 30 秒', [
        *_call_court,
        yk('reimu', -6, 2, 'nc_timid', uuid=uid('pet_newcomer', 'timid'), lead=True, yaw=0,
           boldness=15, attachment=40, friendliness=60, self_control=80, nutrition=38, energy=95, hygiene=50, extra=_LAD_CALM),
        yk('marisa', 0, -4, 'nc_bold', uuid=uid('pet_newcomer', 'bold'), yaw=0,
           boldness=85, attachment=50, friendliness=60, self_control=70, nutrition=85, energy=95, extra=_LAD_CALM),
        yk('reimu', 6, 2, 'nc_flicked', uuid=uid('pet_newcomer', 'flicked'), yaw=0,
           boldness=20, attachment=40, friendliness=60, self_control=80, nutrition=55, energy=95, hygiene=50, extra=_LAD_CALM),
        *(cmd for n in _NC_PETS for cmd in own(n))], env=DAY, vantage=(0, 8),
    reads=[('读胆小新宠', f'yukkuri status {sel("nc_timid")} raw'),
           ('读胆大新宠', f'yukkuri status {sel("nc_bold")} raw'),
           ('读受惊回退新宠', f'yukkuri status {sel("nc_flicked")} raw')],
    smoke=dict(ticks=520, commands=_nc_cmds, verify=_newcomer_check,
               expect=[r'\[newcomer\][^\n]*stage=forced_smile',
                       r'\[newcomer\][^\n]*stage=peek',
                       r'\[newcomer\][^\n]*stage=teary_smile',
                       r'\[newcomer\][^\n]*stage=sleep_ok',
                       r'\[newcomer\][^\n]*positive=false regressed=true'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b']))

# ====================================================================================================== owner hand reactions (F16)
_OH_PETS = ('oh_clingy', 'oh_fearful', 'oh_bold', 'oh_ab_chase', 'oh_ab_beg', 'oh_ab_confused', 'oh_ab_hostile')
_oh_ids = {slot: _uuid_text('pet_owner_hand', slot) for slot in _OH_PETS}
_oh_op = '@p[name=MuseumOperator,distance=..64]'
_oh_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    *_owner_assign(*_OH_PETS),
    (20, f'yukkuri status relate {sel("oh_clingy")} {_oh_op} 45'),
    (21, f'yukkuri status fear {sel("oh_fearful")} {_oh_op} 36'),
    (26, f'yukkuri status relate {sel("oh_fearful")} {_oh_op} 22'),
    (22, f'yukkuri status relate {sel("oh_ab_chase")} {_oh_op} 45'),
    (23, f'yukkuri status fear {sel("oh_ab_beg")} {_oh_op} 38'),
    (24, f'yukkuri status relate {sel("oh_ab_hostile")} {_oh_op} -20'),
    (25, f'yukkuri status fear {sel("oh_ab_hostile")} {_oh_op} 70'),
    # 1. Gentle pick-up + put-down: clingy melts -> asks for more; fearful stiffens -> relieved.
    (40, f'yukkuri scenario owner_at {sel("oh_clingy")} watch'),
    (41, f'yukkuri scenario care_click {sel("oh_clingy")} lift'),
    (75, f'yukkuri scenario care_click {sel("oh_clingy")} release'),
    (115, f'yukkuri scenario owner_at {sel("oh_fearful")} watch'),
    (116, f'yukkuri scenario care_click {sel("oh_fearful")} lift'),
    (150, f'yukkuri scenario care_click {sel("oh_fearful")} release'),
    # 2. Grip + release: fearful trembles; bold runs away.
    (190, f'yukkuri scenario care_click {sel("oh_fearful")} grip'),
    (225, f'yukkuri scenario care_click {sel("oh_fearful")} release'),
    (265, f'yukkuri scenario owner_at {sel("oh_bold")} watch'),
    (266, f'yukkuri scenario care_click {sel("oh_bold")} grip'),
    (300, f'yukkuri scenario care_click {sel("oh_bold")} release'),
    # 3. Abandonment: chase, beg, confused, hostile (glad).
    (340, f'yukkuri scenario owner_at {sel("oh_ab_chase")} watch'),
    (341, f'yukkuri scenario care_click {sel("oh_ab_chase")} wheel_abandon'),
    (343, 'execute positioned ~0 ~ ~3.5 run yukkuri scenario tool_operator move'),
    (380, f'yukkuri scenario owner_at {sel("oh_ab_beg")} watch'),
    (381, f'yukkuri scenario care_click {sel("oh_ab_beg")} wheel_abandon'),
    (420, f'yukkuri scenario owner_at {sel("oh_ab_confused")} watch'),
    (421, f'yukkuri scenario care_click {sel("oh_ab_confused")} wheel_abandon'),
    (460, f'yukkuri scenario owner_at {sel("oh_ab_hostile")} watch'),
    (461, f'yukkuri scenario care_click {sel("oh_ab_hostile")} wheel_abandon'),
    (680, 'yukkuri scenario tool_operator leave'),
]


def _owner_hand_check(window):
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
    '七只宠物演示四个主人手部时刻：①黏人灵梦被抱起融化、轻放下讨再抱；②怕主帕秋莉被抱起僵住、轻放下抖身松口气，被用力抓松手后缩着发抖；'
    '③大胆魔理沙被用力抓松手后惊逃开；④四只被弃养的宠物分别追主人、哀求别丢下、困惑张望、以及敌对魔理沙高兴甩开。',
    '约 35 秒', [
        *_call_court,
        yk('reimu', -6, -3, 'oh_clingy', uuid=uid('pet_owner_hand', 'oh_clingy'), lead=True, yaw=0,
           boldness=55, attachment=85, friendliness=80, self_control=60, extra=_LAD_CALM),
        yk('patchouli', -2, -3, 'oh_fearful', uuid=uid('pet_owner_hand', 'oh_fearful'), yaw=0,
           boldness=20, attachment=55, friendliness=60, self_control=65, extra=_LAD_CALM),
        yk('marisa', 2, -3, 'oh_bold', uuid=uid('pet_owner_hand', 'oh_bold'), yaw=0,
           boldness=80, attachment=40, friendliness=50, self_control=35, extra=_LAD_CALM),
        yk('reimu', -6, 3, 'oh_ab_chase', uuid=uid('pet_owner_hand', 'oh_ab_chase'), yaw=0,
           boldness=60, attachment=88, friendliness=75, self_control=55, extra=_LAD_CALM),
        yk('reimu', -2, 3, 'oh_ab_beg', uuid=uid('pet_owner_hand', 'oh_ab_beg'), yaw=0,
           boldness=25, attachment=55, friendliness=60, self_control=75, extra=_LAD_CALM),
        yk('alice', 2, 3, 'oh_ab_confused', uuid=uid('pet_owner_hand', 'oh_ab_confused'), yaw=0,
           boldness=50, attachment=30, friendliness=50, self_control=50, extra=_LAD_CALM),
        yk('marisa', 6, 3, 'oh_ab_hostile', uuid=uid('pet_owner_hand', 'oh_ab_hostile'), yaw=0,
           boldness=75, attachment=20, friendliness=20, self_control=25, extra=_LAD_CALM),
        *(cmd for n in _OH_PETS for cmd in own(n))], env=DAY, vantage=(0, 10),
    reads=[('读黏人灵梦', f'yukkuri status {sel("oh_clingy")} raw'),
           ('读怕主帕秋莉', f'yukkuri status {sel("oh_fearful")} raw'),
           ('读敌对弃养魔理沙', f'yukkuri status {sel("oh_ab_hostile")} raw')],
    smoke=dict(ticks=720, commands=_oh_cmds, verify=_owner_hand_check,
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
