# ====================================================================================================== family and growth
# Newborns carry no scn tag; the selector finds them by stage instead (the function runs positioned at the anchor).
NEWBORNS = '@e[type=#mcylab:yukkuri,distance=..48,nbt={YukkuriFamily:{Stage:"BABY"}}]'


def _caught_birth_release_verify(log):
    # A caught newborn waits to be lifted out of the hat by its parent (cause=release) before the catcher takes the empty hat back.
    events = list(re.finditer(r'\[(family|headwear|body)\] \w+ #\d+ uuid=(\S+)[^\n]*', log))
    caught = [e for e in events if e[1] == 'family' and ' birth landed ' in e[0] and 'outcome=HAT' in e[0]]
    if not caught:
        return 'no newborn caught in hat'
    for birth in caught:
        child = birth[2]
        off = next((e for e in events if e.start() > birth.start() and e[1] == 'body' and e[2] == child
                    and ' dismount ' in e[0] and re.search(r'cause=release\b', e[0])), None)
        if off is None:
            return f'caught newborn never left the hat: {child}'
        recovered = next((e for e in events if e.start() > birth.start() and e[1] == 'headwear'
                          and 'custody DEPLOYED -> WORN' in e[0]), None)
        if recovered is None or recovered.start() < off.start():
            return f'caught newborn not off the hat before first hat recovery: {child}'


_LAND_BIRTH_SMOKE = dict(ticks=6000, verify=_caught_birth_release_verify,
    expect=[r'\[family\][^\n]* birth landed [^\n]*outcome=HAT\b',
            r'\[action\][^\n]* end id=take_prop outcome=DONE detail=prop=hat worn=true\b',
            r'\[intent\][^\n]* end id=take_hat result=DONE\b'],
    forbid=[r'\[body\][^\n]* invariant\b', r'\[family\][^\n]* carry put down (?![^\n]*\bhold=brim\b)[^\n]*\bforward=-[0-9]',
            r'\[hat\][^\n]* settled rider=', r'catch cleanup gave up', r'death settled', r'starvation damage accepted=true'],
    readout=[f'yukkuri status {sel("mother")} raw', f'yukkuri status {sel("father")} raw',
             f'yukkuri status {NEWBORNS} raw'])


def land_birth(sid, title, hint, outcome, father_kind, watch, spot, smoke=None, wait='约 1–2 分钟临产，之后看照护', capture=None, sizes=''):
    add(sid, 'family', title, hint, watch, wait, [
        *shed(8, 0),
        yk_on_nest('reimu', 8, 0, 'mother', yaw=-90, lead=True, **pair_ready()),
        yk(father_kind, 4, 1, 'father', yaw=-90, **pair_ready()),
        f'yukkuri scenario bond {sel("mother")} {sel("father")}',
        # Both live in this nest: a homeless father would build a second one in the wait and the newborn would land on its cushion.
        home('mother', 8, 0), home('father', 8, 0),
        f'yukkuri scenario birth {sel("mother")} {sel("father")} {outcome}{sizes}'], spot=spot,
        vantage=(-3, -6, -90, 14),  # From the side: the mother walks out of the shed's north side, up to a dozen blocks on.
        reads=[('读母油产程', f'yukkuri status {sel("mother")} raw'), ('读父油托帽', f'yukkuri status {sel("father")} raw'),
               ('读所有赤油', f'yukkuri status {NEWBORNS} raw')], smoke=smoke, capture=capture)


land_birth('birth_land_caught', '父油摘帽接住新生儿再戴回', '父油摘帽接住新生儿再戴回', 'caught', 'marisa',
           '父油（戴帽魔理沙）察觉母油快生了，先走到她身边，两只一起走到安全的地方。父油守在一旁看着她，快生时才摘下帽子翻过来放好、站定。母油走到帽子后面转过身生产，新生儿落进帽里；'
    '之后父油把孩子一只只取出来（够得着就用嘴叼，够不着就伸辫子卷），放到地上，再走回去把帽子戴上。', 'land_caught', smoke=_LAND_BIRTH_SMOKE, wait='约 30 秒临产，之后看照护',
           # Include attending, birth, supported releases and empty-hat recovery.
           capture=dict(shots=(1, 40, 200, 420, _LAND_BIRTH_SMOKE['ticks']),
                        sequences=((40, 2400, 4), (2400, _LAND_BIRTH_SMOKE['ticks'], 20)), observe=False,
                        follow='@e[tag=scn_father,limit=1]', offset=(1.8, 1.4, 1.8),
                        views={'catch': dict(follow=f'@e[tag={tag("father")},limit=1]', offset=(2.4, 1.1, .8),
                                             criteria='父油守在母油身旁看着她，快生了才摘帽；放帽后站定看着母油，不来回抖动；帽子接住新生儿')}))
land_birth('birth_land_missed', '没帽接生，新生儿落地摔伤', '没帽接生，新生儿落地摔伤', 'natural', 'reimu',
           '灵梦父油没有帽子接不了生，单人软垫窝也接不住新生儿：母油临产先走出窝，新生儿直接落地，摔伤哭泣，父母赶来安抚。', 'land_missed',
           smoke=dict(ticks=_LAND_BIRTH_SMOKE['ticks'],
                      expect=[r'birth landed [^\n]*outcome=GROUND\b', r'birth impact injury '],
                      forbid=[r'birth landed [^\n]*outcome=(?:HAT|WATER)\b', r'\[body\][^\n]* invariant\b']))
def _passer_by(enter, points, walk_at, leave):
    """A person who stands in the way at the first point, from ``walk_at`` on walks past the others at a player's walking pace, and stands at the
    last until ``leave``."""
    at = lambda x, z: f'execute positioned ~{x:.2f} ~ ~{z:.2f} run yukkuri scenario tool_operator'
    commands, tick = [(enter, f'{at(*points[0])} enter')], walk_at
    for (x0, z0), (x1, z1) in zip(points, points[1:]):
        steps = math.ceil(math.hypot(x1 - x0, z1 - z0) / .43)
        for step in range(1, steps + 1):
            tick += 2
            commands.append((tick, f'{at(x0 + (x1 - x0) * step / steps, z0 + (z1 - z0) * step / steps)} move'))
    return commands + [(leave, 'yukkuri scenario tool_operator leave')]


def _birth_family_ring(sid, far):
    key = 'birth_family' if far else 'birth_family_near'
    bf = {k: uid(key, k) for k in ('mother', 'father', 'warm', 'cold', 'far')}
    mother_kin = f'Mother:{uuid_nbt(bf["mother"])},Father:{uuid_nbt(bf["father"])}'
    title = '母油临产，全家按亲疏围上来' + ('' if far else '（孩子都在身边）')
    text = ('棚下大窝里的灵梦母油快生了。家人听见动静，自己走过来：黏她的孩子和父油贴近围成一圈，盯着她等；冷淡的孩子留在原地，不凑过来。'
            + ('右边远处还有一只走散的黏人孩子，父油可能先去把它找回来，再一起等。' if far else '')
            + '孩子落地后，围着的家人各按性情迎接：欢喜、好奇、吃醋，或者没什么反应。')

    def verify(log):
        # The mate attends above habitat upkeep (goal priority 3); only a young that is really lost is searched for first, and nobody
        # who began the attendance may stay short of the ring: begun -> in place, and every ended line says in_place=true.
        def lines(actor, message):
            return [m[0] for m in re.finditer(rf'\[family\][^\n]*uuid={_uuid_text(key, actor)} [^\n]*{message}[^\n]*', log)]
        def comfort_after(line, actor):
            # The mate of a newborn that fell hard answers its comfort errand (FamilyLife.comfort) even mid-walk; his own state
            # line then reads task=COMFORT, and that end is the designed takeover, not a walk pulled off the ring.
            at = int(re.search(r' t=(\d+) ', line)[1])
            return any(f'uuid={_uuid_text(key, actor)}' in m[0] and 'task=COMFORT' in m[0]
                       and int(re.search(r' t=(\d+) ', m[0])[1]) >= at for m in re.finditer(r'\[status\][^\n]*', log))
        if not lines('warm', 'birth attendance in place '):
            return 'the warm child never stood in the ring'

        def search_takeover(line, actor):
            # The 40-tick missing-dependent check can end the ring walk for a young that is really lost: search comes before ring by
            # design, and that actor's own search follows the end.
            at = int(re.search(r' t=(\d+) ', line)[1])
            return any(f'uuid={_uuid_text(key, actor)}' in m[0] and 'family search started ' in m[0]
                       and int(re.search(r' t=(\d+) ', m[0])[1]) >= at for m in re.finditer(r'\[family\][^\n]*', log))

        def pos_near(actor, tick):
            # The last logged position of this body at or before the tick (every body logs a [move] or [status] line when it ticks).
            found = None
            for m in re.finditer(rf'\[(?:move|status)\][^\n]*uuid={_uuid_text(key, actor)}[^\n]* t=(\d+) [^\n]*pos=(-?[\d.]+), (-?[\d.]+), (-?[\d.]+)', log):
                if int(m[1]) > tick:
                    break
                found = (float(m[2]), float(m[4]))
            return found
        landings = [int(m[1]) for m in re.finditer(r'\[family\][^\n]* t=(\d+) [^\n]*birth landed ', log)]

        def over(line):
            # A joiner whose attendance ends after the last newborn landed (the labour is over) is natural; one that ends while a
            # later newborn is still to land was pulled off the ring walk.
            return int(re.search(r' t=(\d+) ', line)[1]) >= max(landings, default=0)
        for name in ('father', 'warm', 'far'):
            begun, placed, ended = (lines(name, f'birth attendance {what} ') for what in ('begun', 'in place', 'ended'))
            if begun and not placed and (not ended or not all(over(line) or comfort_after(line, name) or search_takeover(line, name) for line in ended)):
                return f'{name} began the attendance but never stood in the ring'
        # A short second turn after the body already stood in place is the hurt newborn's comfort taking over (BirthGoal, priority 2).
        if any(' in_place=false' in line and not over(line) and not comfort_after(line, name) and not search_takeover(line, name)
               and not lines(name, 'birth attendance in place ')
               for name in ('father', 'warm', 'cold', 'far') for line in lines(name, 'birth attendance ended ')):
            return 'someone left the ring walk unfinished while the labour ran'
        # Once the labour is perceived (the first attendance begins) a young beside its mother is not searched for; the bedtime carry
        # before that is a different errand.
        labour = min((int(re.search(r' t=(\d+) ', line)[1]) for name in ('father', 'warm', 'cold', 'far')
                      for line in lines(name, 'birth attendance begun ')), default=0)
        labour_end = max((int(re.search(r' t=(\d+) ', line)[1]) for name in ('father', 'warm', 'cold', 'far')
                          for line in lines(name, 'birth attendance ended ')), default=0)
        # Search outranks the ring. The father cannot use a child's unseen return to its mother.
        for name in ('warm', 'cold'):
            for line in lines('father', 'family search started '):
                if f'target={_uuid_text(key, name)}' not in line:
                    continue
                tick = int(re.search(r' t=(\d+) ', line)[1])
                if not labour <= tick <= labour_end:
                    continue
                child_at, mother_at = pos_near(name, tick), pos_near('mother', tick)
                if child_at is not None and mother_at is not None and (child_at[0] - mother_at[0]) ** 2 + (child_at[1] - mother_at[1]) ** 2 > 8.5 ** 2:
                    continue
                # Require both the father's missing evidence and a waypoint outside the child's actual cell.
                old = re.search(r'lastKnownPosition=\(([-\d.]+), [-\d.]+, ([-\d.]+)\)', line)
                if old and child_at is not None and 'sight=HIDDEN settled=false' in line:
                    if tuple(math.floor(float(n)) for n in old.groups()) != tuple(map(math.floor, child_at)):
                        continue
                return 'the father searched for a young that was with its mother'
        if not lines('father', 'birth attendance begun ') and not (far and lines('father', 'family search started ')):
            return 'the father neither attended nor searched for the missing young'

    add(sid, 'family', title, title, text, '约 1 分钟后家人围上来，再过十几秒孩子落地', [
            *shed(8, 0, half=4), *large_nest(8, 0, 'mcyukkuri:large_yukkuri_nest'),
            yk_on_nest('reimu', 8, 0, 'mother', large=True, uuid=bf['mother'], yaw=-90, lead=True, **pair_ready()),
            yk('reimu', 4, 1, 'father', uuid=bf['father'], yaw=-90, **pair_ready()),
            yk('reimu', 6, -3, 'warm', uuid=bf['warm'], stage='child', friendliness=92, attachment=92, kin=mother_kin, **pair_ready()),
            yk('reimu', 5, 4, 'cold', uuid=bf['cold'], stage='child', friendliness=8, attachment=8, boldness=55 if far else 10, kin=mother_kin, **pair_ready()),
            *([yk('reimu', -9, 0, 'far', uuid=bf['far'], stage='child', friendliness=92, attachment=92, kin=mother_kin, **pair_ready())] if far else []),
            f'yukkuri scenario bond {sel("mother")} {sel("father")}',
            f'yukkuri scenario birth {sel("mother")} {sel("father")} natural'], spot='land_missed', vantage=(4, 12),
        at_spawn=[home('mother', 8, 0), home('father', 8, 0)],
        reads=[('读母油产程', f'yukkuri status {sel("mother")} raw'), ('读亲近的孩子', f'yukkuri status {sel("warm")} raw'),
               ('读冷淡的孩子', f'yukkuri status {sel("cold")} raw'), ('读所有赤油', f'yukkuri status {NEWBORNS} raw')],
        smoke=dict(ticks=3600, verify=verify,
            # Somebody stands on the lost child's way to its mother and later walks along the shed's open side.
            commands=_passer_by(40, [(-3, .2), (-3, 5), (3, 6), (-3, 5), (-3, 0)], 1500, 3580) if far else [],
            expect=[rf'\[family\][^\n]*uuid={_uuid_text(key, "warm")} [^\n]*birth attendance begun ',
                    rf'\[family\][^\n]*uuid={_uuid_text(key, "warm")} [^\n]*birth attendance in place ',
                    rf'\[family\][^\n]*uuid={_uuid_text(key, "warm")} [^\n]*birth attendance greets newborn=',
                    r'\[family\][^\n]* birth landed '],
            forbid=[rf'\[family\][^\n]*uuid={_uuid_text(key, "cold")} [^\n]*birth attendance (?:begun|gave up) ',
                    r'\[family\][^\n]* birth attendance gave up ']))


_birth_family_ring('birth_family_ring', True)
_birth_family_ring('birth_family_ring_near', False)

# A person strikes an expecting mother before her family, stays a moment and goes. Four kin with different numbers: who stands up to the
# person, who begs, who runs; and who comes back once the person is gone. They live in the nest under the open roof, so they stay about it; the
# leaf walls north are somewhere to hide.
_ks = {k: uid('kin_stand', k) for k in ('mother', 'mate', 'teen_fond', 'teen_shy', 'teen_cool')}
_ks_kin = f'Mother:{uuid_nbt(_ks["mother"])},Father:{uuid_nbt(_ks["mate"])}'
_ks_txt = {k: _uuid_text('kin_stand', k) for k in _ks}


def _kin_stand_verify(log):
    """Each of the four makes up its own mind at the first blow, not all alike, and whoever ran goes back."""
    first = {}
    for m in re.finditer(r'\[kin\][^\n]*uuid=(\S+) [^\n]*stands kin=\d+ victim=\S+ choice=(\w+)', log):
        first.setdefault(m[1], m[2])
    choices = {name: first.get(_ks_txt[name]) for name in ('mate', 'teen_fond', 'teen_shy', 'teen_cool')}
    if not all(choices.values()):
        return f'someone who saw the blow gave no answer: {choices}'
    if choices['mate'] not in ('RAM', 'PUFF', 'SHIELD'):
        return f'the bold mate did not stand up to the person: {choices}'
    if len(set(choices.values())) < 2:
        return f'all of them did the same: {choices}'
    ran = {m[1] for m in re.finditer(r'\[kin\][^\n]*uuid=(\S+) [^\n]*stands kin=\d+ victim=\S+ choice=FLEE', log)}
    for who in ran:
        if not re.search(rf'\[kin\][^\n]*uuid={who} [^\n]*(?:goes back|came back|found nobody) ', log):
            return f'one that ran never set out to come back: {who}'
    return None


add('kin_stand', 'family', '你打怀孕的灵梦：家人各有各的反应', '你打怀孕的灵梦：家人各有各的反应',
    '怀孕的灵梦在棚下的大窝里，胆大的伴侣和三只大孩子都在旁边。你走近时，它们先看你：有的只是盯着，有的退开，有的挡到自己人前面。你打灵梦一下，胆大的伴侣冲上来顶你或挡在中间，'
    '黏它的孩子护着它或哭着求你别打，胆小又冷淡的逃到树叶后面躲着看。你走远以后，逃走的确认你不在了，再一点点挪回来，舔舔受伤的灵梦。',
    '走近、打一下、走开，各看约 20 秒', [
        *shed(0, -1, half=4), *large_nest(0, -1, 'mcyukkuri:large_yukkuri_nest'),
        yk_on_nest('reimu', 0, -1, 'mother', large=True, uuid=_ks['mother'], label='怀孕的灵梦', yaw=0, lead=True, boldness=45,
                   kin=f'Partner:{uuid_nbt(_ks["mate"])}', **pair_ready()),
        yk('marisa', 3, -1, 'mate', uuid=_ks['mate'], label='伴侣·胆大', yaw=0, boldness=92, friendliness=60, attachment=70,
           kin=f'Partner:{uuid_nbt(_ks["mother"])}', **pair_ready()),
        yk('reimu', -2, 1, 'teen_fond', uuid=_ks['teen_fond'], stage='teen', label='大孩子·黏妈妈', yaw=0, boldness=50, friendliness=80,
           attachment=90, kin=_ks_kin, **pair_ready()),
        yk('reimu', -2, -2, 'teen_shy', uuid=_ks['teen_shy'], stage='teen', label='大孩子·胆小黏人', yaw=0, boldness=8, friendliness=80,
           attachment=92, kin=_ks_kin, **pair_ready()),
        yk('marisa', 3, 2, 'teen_cool', uuid=_ks['teen_cool'], stage='teen', label='大孩子·胆小冷淡', yaw=0, boldness=8, friendliness=35,
           attachment=30, kin=_ks_kin, **pair_ready()),
        box(-7, 0, -8, -3, 1, -8, 'minecraft:oak_leaves[persistent=true]'), box(3, 0, -8, 7, 1, -8, 'minecraft:oak_leaves[persistent=true]'),
        f'yukkuri scenario birth {sel("mother")} {sel("mate")} pregnant'], env=DAY, spot='hurt_kin', vantage=(0, 13),
    at_spawn=[home(name, 0, -1) for name in _ks],
    reads=[('读怀孕的灵梦', f'yukkuri status {sel("mother")} raw'), ('读伴侣', f'yukkuri status {sel("mate")} raw'),
           ('读胆小冷淡的', f'yukkuri status {sel("teen_cool")} raw')],
    smoke=dict(ticks=3400, verify=_kin_stand_verify,
        commands=[*_passer_by(10, [(0, 12), (0, 12), (.4, 3)], 30, 860)[:-1],   # before anyone has strolled off
                  *((t, f'execute at {sel("mother")} positioned ~ ~ ~1.4 run yukkuri scenario tool_operator move') for t in (109, 229)),
                  *((t, f'damage {sel("mother")} 1 minecraft:player_attack by {OPERATOR}') for t in (110, 230)),
                  *_passer_by(0, [(.4, 3), (.4, 3), (0, 26)], 430, 740)[1:]],
        expect=[r'\[person\][^\n]* attitude \w+ -> \w+ person=',
                r'\[kin\][^\n]* stands kin=\d+ victim=\S+ choice=(?:RAM|SHIELD|PUFF) ',
                r'\[person\][^\n]* looks whether it has gone ',
                r'\[kin\][^\n]* (?:came back|stays by kin) '],
        forbid=[r'\[body\][^\n]* death settled']))
land_birth('birth_stem_caught','茎生实子落进父油的帽子', '茎生实子落进父油的帽子', 'stem', 'marisa',
           '魔理沙父油把帽子放到茎下，帽口对准果实。果实熟了各自脱落：落在帽上的都坐上帽子，落在帽檐上的先坐一下再滚进帽里，帽里挤满时从外侧滚落、落地摔伤；'
    '落到帽外的也摔伤。每次落点都不同，可以重开多看几次。',
           'land_caught', smoke=dict(ticks=6000,
               expect=[r'birth landed [^\n]*outcome=HAT\b'],
               forbid=[r'birth landed [^\n]*outcome=WATER\b', r'\[body\][^\n]* invariant\b']),
           wait='约 20 秒成熟。五颗果比帽口宽，接住的进帽，外侧的落地', sizes=' "0.13,0.15,0.17,0.18,0.19"')

add('feed', 'family', '饿赤油求食，亲油找粮嚼糜喂', '饿赤油求食，亲油找粮嚼糜喂',
    '三家饥饿的赤油：正前方一家孩子在窝里，它后面一家亲油在窝里，最远处偏右一家亲油不友善，作对照。粮只有右手边远处地上的两个苹果，另有一株草：看亲油答应求食后去找粮、叼起、嚼糜，再从窝里或窝外喂给孩子。'
    '不友善的亲油也可能答应；找不到粮时会空手停下，可手动补苹果再看',
    '约 1–3 分钟', [
    block(3, 0, 0, 'mcyukkuri:yukkuri_nest'),
    yk('chen', 0, 0, 'mom', yaw=-90, friendliness=95, **pair_ready()),
    yk_on_nest('reimu', 3, 0, 'baby', stage='baby', nutrition=25, yaw=90, lead=True),
    f'yukkuri scenario kin {sel("mom")} {sel("baby")} false',
    block(0, 0, 7, 'mcyukkuri:yukkuri_nest'),
    yk_on_nest('chen', 0, 7, 'mom_in', friendliness=95, **pair_ready()),
    yk('reimu', 3, 7, 'baby_out', stage='baby', nutrition=25),
    f'yukkuri scenario kin {sel("mom_in")} {sel("baby_out")} false',
    yk('chen', -5, 12, 'reluctant', friendliness=0, self_control=0, **pair_ready()),
    yk('reimu', -2, 12, 'requester', stage='baby', nutrition=25),
    f'yukkuri scenario kin {sel("reluctant")} {sel("requester")} false',
    item('minecraft:apple', 2, -16, 0), block(-10, 0, 7, 'minecraft:short_grass')],
    spot='feed', vantage=(0, 12), give=['minecraft:apple 4'],
    reads=[(label, f'yukkuri status {sel(name)} raw') for label,name in
           [('读窝外亲油','mom'),('读窝内赤油','baby'),('读窝内亲油','mom_in'),('读窝外赤油','baby_out'),
            ('读低友善亲油','reluctant'),('读低友善子代','requester')]],
    smoke=dict(ticks=3600,
               expect=[r'feed mash prepared child=', r'feed handed to meal child=',
                       r'\[meal\][^\n]*swallowed item=[^\n]*feeder=[0-9a-f-]{36}\b'],
               forbid=[r'\[body\][^\n]* invariant\b']))

add('bean_bow', 'family', '豆形弯下身子吃东西', '豆形弯下身子吃东西',
    '最左边饿着的豆形成油去吃地上的苹果，它右边一只去吃食盆：先往下沉一点，再把身子向前弯，还够不着就整个身子往前倾，嘴到了才咬，嚼的时候直起来。'
    '最右边是普通亲油喂饿着的豆形孩子，孩子弯下来凑近亲油的嘴。',
    '约 1–2 分钟', [
    yk('reimu', -9, 0, 'floor', uuid=uid('bean_bow', 'floor'), congenital='BEAN_BODY', nutrition=25, energy=95, lead=True),
    item('minecraft:apple', 2, -9, 3),
    block(-4, 0, 3, 'mcyukkuri:food_bowl{Items:[{Slot:0b,id:"minecraft:apple",count:4}]}'),
    yk('reimu', -4, 0, 'dish', uuid=uid('bean_bow', 'dish'), congenital='BEAN_BODY', nutrition=25, energy=95),
    yk('reimu', 2, 0, 'mom', uuid=uid('bean_bow', 'mom'), yaw=-90, friendliness=95, **pair_ready()),
    yk('reimu', 4, 0, 'bean_kid', stage='baby', congenital='BEAN_BODY', nutrition=20, yaw=90),
    f'yukkuri scenario kin {sel("mom")} {sel("bean_kid")} false', item('minecraft:apple', 2, 3, 4)],
    env=DAY, spot='feed', vantage=(0, 14), give=['minecraft:apple 8'],
    reads=[(label, f'yukkuri status {sel(name)} raw') for label, name in
           [('读吃地上的', 'floor'), ('读吃食盆的', 'dish'), ('读普通亲油', 'mom'), ('读豆形孩子', 'bean_kid')]],
    smoke=dict(ticks=3600,
               expect=[*(rf'\[meal\] reimu #\d+ uuid={_uuid_text('bean_bow', name)} [^\n]*pickup item=minecraft:apple [^\n]*holder=mouth'
                         for name in ('floor', 'dish')),
                       rf'\[family\] reimu #\d+ uuid={_uuid_text('bean_bow', 'mom')} [^\n]*feed handed to meal child='],
               forbid=[r'\[body\][^\n]* invariant\b']))

add('first_toilet', 'family', '新生儿吃第一口后才首次排便', '新生儿吃第一口后才首次排便', '新生赤油尚未吃过第一餐，会求食但不排便。亲油自己去找草，嚼碎了凑近喂给它；孩子吃下第一口后才请求首便，亲油马上过来帮忙。也可以把手里的苹果丢到亲油身边，看它改喂苹果', '约 20 秒吃上第一口，接着就是首便', [
    yk('chen', 0, 0, 'mom', yaw=-90, **pair_ready()),
    yk('reimu', 3, 0, 'baby', stage='baby', nutrition=32, bladder=30, yaw=90, lead=True),
    f'yukkuri scenario kin {sel("mom")} {sel("baby")} true'], give=['minecraft:apple 3'], spot='first_toilet', vantage=(0, 10),
    reads=[('读首餐与首便', f'data get entity {sel("baby")} YukkuriChildhood'),
           ('读亲代照护决定', f'yukkuri status {sel("mom")} raw')],
    smoke=dict(ticks=2400,commands=[(100,item('minecraft:apple',3,0,0))],
               expect=[r'first toilet completed',r'poop placed [^\n]*volume='],forbid=[]))

add('growth', 'family', '五只差1 tick到龄：长大、变老、寿终', '五只差1 tick到龄：长大、变老、寿终',
    '五只灵梦开场的一瞬间各长一级：赤油变子油、子油变亚成、亚成变成体、成体变老，最后一只寿终。没吃饱也照样长大。之后它们按年龄继续成长，可用倍速看',
    '一开场就发生', [
        *[command for n, age in enumerate((71999, 215999, 335999, 947999, 1055999))
          for command in (yk('reimu', (n - 2) * 3, 0, f'age{n}', label=str(age), lead=n == 2, nutrition=70),
                          set_status(f'age{n}', 'growth.age_ticks', age))],
        item('minecraft:apple', 8, 0, 4)], env=DAY, spot='growth',
    reads=[('读年龄与阶段', 'yukkuri status @e[tag=scn,type=mcyukkuri:reimu,distance=..40] raw')])

# Leaf swaddle (docs/FEATURES.md): leaf bushes are the real material; a worn wrap is a starting state only.
LEAF_BUSH = 'minecraft:oak_leaves[persistent=true]'


def leaf_wrap(soil=0, open_=False, neglect=0):
    """A wrap already on the child: one real oak leaf inside, ``soil`` stool loads held, ``neglect`` ticks of dirty closed wear so far."""
    return (f'YukkuriLeafSwaddle:{{Worn:1b,Open:{1 if open_ else 0}b,Soil:{soil},Neglect:{neglect},'
            'Material:[{id:"minecraft:oak_leaves",count:1}]}')


def leaf_reads(*names):
    return [(f'读{label}襁褓与需要', f'yukkuri status {sel(name)} raw') for label, name in names]


add('leaf_swaddle', 'family', '亲油采叶包襁褓、解开换便', '亲油采叶包襁褓、解开换便',
    '右边友善、聪明的亲油先照护两只已裹着树叶襁褓的子油：憋着求解开的一只被解开（这片叶摊在身下），亲油陪它走开去排，回来舔净；天冷才重新包好，天暖就收掉这片叶；已经弄脏的一只解开时积便落地、脏叶作废，舔净后要另采叶子。'
    '随后亲油从右侧叶丛衔下一片叶（那块叶子真的少掉）、原地整理，走到赤油和脏襁褓子油身后包上：叶柄在身后，叶片兜过底部包到前下方。亚成油不包；左侧低友善亲油不制作。'
    '丢苹果喂子油可再次积起便意',
    '约 2–4 分钟（可倍速）', [
        yk('reimu', 0, 0, 'mom', yaw=-90, friendliness=85, intelligence=75, **pair_ready()),
        yk('reimu', 2, -2, 'baby', stage='baby', yaw=90, nutrition=90, hygiene=70),
        yk('reimu', 2, 1, 'kid', stage='child', yaw=90, lead=True, nutrition=80, bladder=75, hygiene=60,
           boldness=85, self_control=20, extra=leaf_wrap()),
        yk('reimu', 2, 3, 'kid_soiled', stage='child', yaw=90, nutrition=80, bladder=20, hygiene=45, extra=leaf_wrap(soil=2)),
        yk('reimu', 2, 5, 'teen', stage='teen', yaw=90, nutrition=80, bladder=10, hygiene=70),
        *[f'yukkuri scenario kin {sel("mom")} {sel(k)} false' for k in ('baby', 'kid', 'kid_soiled', 'teen')],
        *[block(-4, 0, dz, LEAF_BUSH) for dz in (1, 2, 3, 4)], block(-3, 0, 4, LEAF_BUSH),
        yk('marisa', 10, 0, 'cold', yaw=-90, friendliness=20, intelligence=30, **pair_ready()),
        yk('reimu', 12, 0, 'cold_baby', stage='baby', yaw=90, nutrition=90, hygiene=70),
        f'yukkuri scenario kin {sel("cold")} {sel("cold_baby")} false',
        block(9, 0, 3, LEAF_BUSH), block(10, 0, 3, LEAF_BUSH)],
    give=['minecraft:apple 4'], env=DAY, spot='leaf_swaddle', vantage=(5, 10),
    reads=leaf_reads(('亲油', 'mom'), ('赤油', 'baby'), ('便意子油', 'kid'), ('积便子油', 'kid_soiled'), ('亚成油', 'teen'), ('低友善亲油', 'cold')),
    smoke=dict(ticks=2400,expect=[r'leaf swaddle opened [^\n]*soil=2',r'leaf swaddle taking to toilet',r'poop placed [^\n]*volume='],forbid=[]))

_fd = {k: uid('family_distance', k) for k in ('parent_near', 'child_near', 'parent_bold', 'child_bold')}
add('family_distance', 'family', '胆大子油跑得远，普通的早回来', '胆大子油跑得远，普通的早回来',
    '两家亲子都相距 4 格：普通子油更早回到亲油身边，大胆子油可以多活动一段；亲油尊重孩子的活动范围，离得过远才主动寻回',
    '约 30–60 秒', [
        yk('reimu', -7, -5, 'parent_near', uuid=_fd['parent_near'], label='普通亲油', **pair_ready()),
        yk('reimu', -3, -5, 'child_near', uuid=_fd['child_near'], stage='child', label='普通子油', boldness=40,
           kin=f'Mother:{uuid_nbt(_fd["parent_near"])}', lead=True, **pair_ready()),
        yk('reimu', -7, 5, 'parent_bold', uuid=_fd['parent_bold'], label='另一亲油', **pair_ready()),
        yk('reimu', -3, 5, 'child_bold', uuid=_fd['child_bold'], stage='child', label='大胆子油', boldness=95,
           friendliness=70, attachment=35, self_control=70, kin=f'Mother:{uuid_nbt(_fd["parent_bold"])}', **pair_ready())],
    env=DAY, spot='hurt_kin', vantage=(-6, 14),
    reads=[('读普通子油', f'yukkuri status {sel("child_near")} raw'), ('读大胆子油', f'yukkuri status {sel("child_bold")} raw')])

_fs = {k: uid('family_search', k) for k in ('parent', 'child')}
_fsg = {k: uid('family_search_glass', k) for k in ('mother', 'child')}
_fsp = {k: uid('family_search_pane', k) for k in ('parent', 'child')}
_fs_x, _fs_z = BY_ID['family'].spots['hurt_kin']
# The north mother saw her child around the south end of the wall before the child turned behind it.
_fs_seen_x, _fs_seen_z = _fs_x + 2, _fs_z + 8
_fs_sighting = (f'KnownYoung:[{{Child:{uuid_nbt(_fs["child"])},Maternal:1b,Dimension:"minecraft:overworld",'
                f'X:{_fs_seen_x + .5}d,Y:{FEET}d,Z:{_fs_seen_z + .5}d,Heading:180f,Mode:"CLEAR",Tick:0L,Cry:-1L}}]')


def _uuid_of(ints):
    return str(uuid.UUID(bytes=b''.join((n & 0xffffffff).to_bytes(4, 'big') for n in ints)))


def _family_search_order(log, steps, once=(), absent=()):
    def pattern(actor, event):
        return rf'uuid={_uuid_of(actor)}[^\n]* {event}'

    after = 0
    for actor, event, *optional in steps:
        found = re.search(pattern(actor, event), log[after:])
        if found is None:
            if optional:
                continue  # a step marked optional (a third item) may be skipped; the steps after it still have to follow in order
            return f'{_uuid_of(actor)} never reached {event} in order'
        after += found.end()
    for actor, event in once:
        count = len(re.findall(pattern(actor, event), log))
        if count != 1:
            return f'{_uuid_of(actor)} reached {event} {count} times'
    for actor, event in absent:
        if re.search(pattern(actor, event), log):
            return f'{_uuid_of(actor)} unexpectedly reached {event}'


def _family_worry_kept(log, trace):
    """From her first call until she has it back in sight the mother neither falls silent nor walks about untroubled."""
    mother = _uuid_of(_fs['parent'])
    calls = [int(t) for t in re.findall(rf'uuid={mother} t=(\d+) [^\n]* child call started ', log)]
    found = re.search(rf'uuid={mother} t=(\d+) [^\n]* (?:missing child spotted|child search reunited) ', log)
    # A call after that belongs to another search.
    calls = [t for t in calls if found and t < int(found[1])]
    if not calls:
        return 'the mother never called for her child and found it'
    for one, other in zip(calls, calls[1:] + [int(found[1])]):
        if other - one > 600:
            return f'the mother fell silent for {other - one} ticks after her call at t={one} with her child still missing'
    face, since = None, None
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] != 'st' or row['u'] != mother or not calls[0] <= row['t'] <= int(found[1]):
            continue
        face = row['st'].get('face', face)
        if face != 'neutral':
            since = None
        elif since is None:
            since = row['t']
        elif row['t'] - since > 40:
            return f'the mother walked about untroubled from t={since} with her child still missing'


def _family_call_verify(log, trace):
    parent, child = _fs['parent'], _fs['child']
    mother_id, child_id = _uuid_of(parent), _uuid_of(child)
    seen = re.escape(f'({_fs_seen_x + .5:.2f},{FEET:.2f},{_fs_seen_z + .5:.2f})')
    # The north pair can meet by sight after an inaudible call across stone.
    # A later beckon or a new search must never supply the answer to this one.
    end = re.search(rf'uuid={mother_id}[^\n]* child search reunited child={child_id} [^\n]*', log)
    if not end:
        return 'north pair never reunited'
    search = log[:end.end()]
    start = (parent, rf'child call started child={child_id} .*lastKnown={seen} ')
    if re.search(rf'uuid={child_id}[^\n]* child heard parent call parent={mother_id} [^\n]*beckon=false', search):
        steps = [start, (child, rf'child heard parent call parent={mother_id} .*beckon=false')]
    elif re.search(rf'uuid={mother_id}[^\n]* missing child spotted child={child_id} ', search):
        steps = [start, (parent, rf'missing child spotted child={child_id} ')]
    else:
        steps = [(child, rf'call unheard parent={mother_id} kind=SEARCH '), start,
                 (parent, rf'child call unanswered child={child_id} round=1/'),
                 (parent, rf'headcount settled child={child_id} how=reunited '),
                 (parent, rf'child search reunited child={child_id} .*via=SIGHT')]
    failure = _family_search_order(search, steps)
    if failure:
        return failure
    # Pressed together once, they go home together: she does not lose it again on the way.
    walk = re.search(rf'uuid={child_id}[^\n]* embrace child=([\s\S]*?)uuid={mother_id}[^\n]* home together ', log)
    if not walk:
        return 'the pair never came home together after the embrace'
    if 'child call started' in walk.group(1) or 'child search clock started' in walk.group(1):
        return 'the mother lost her child again on the way home'
    return _family_worry_kept(log, trace)


def _family_glass_verify(log):
    mother, child = _fsg['mother'], _fsg['child']
    return _family_search_order(log, [
        (mother, 'glass approach'),
        (mother, 'start id=glass_press'),
        (mother, 'glass vigil started'),
        (mother, 'glass call .*spoken=true'),
        (child, 'glass answer .*spoken=true'),
        (child, 'glass child at stand'),
        # Both faces on the glass at once: she answers the child's press with her own.
        (child, 'start id=glass_press'),
        (mother, 'start id=glass_press'),
        (mother, 'end id=glass_press outcome=DONE'),
        (mother, 'glass farewell .*reason=vigil_elapsed spoken=true'),
        (mother, 'parent dismissed .*reason=vigil_elapsed'),
    ], [(mother, 'glass vigil started'), (mother, 'glass farewell')],
        [(mother, 'child search reunited'), (mother, 'start id=bash'), (mother, 'child search clock started')])


def _family_pane_verify(log):
    parent, child = _fsp['parent'], _fsp['child']
    actor = rf'uuid={_uuid_of(parent)}[^\n]*'
    # After the pane breaks, the child can wander out of sight and genuinely go missing.
    early_clock = re.search(rf'{actor} child search clock started[^\n]*[\s\S]*{actor} break id=bash', log)
    if early_clock:
        return f'{_uuid_of(parent)} started a child search clock before breaking the pane'
    return _family_search_order(log, [
        (parent, 'glass approach'),
        (parent, 'start id=glass_press'),
        (parent, 'end id=glass_press outcome=DONE'),
        (parent, 'glass vigil started'),
        (parent, 'glass call .*spoken=true'),
        (child, 'glass answer .*spoken=true'),
        (child, 'glass child at stand'),
        # A bold parent may break through before the two have pressed their faces to the pane together.
        (child, 'start id=glass_press', True),
        (parent, 'start id=glass_press', True),
        (parent, 'glass pane choice .*chosen=true'),
        (parent, 'hit id=bash'),
        (parent, 'break id=bash'),
        # The child may step into the broken opening and block the parent's walk beyond it; she still reunites after the break.
        (parent, 'glass crossed', True),
        (parent, 'child search reunited'),
    ], [(parent, 'glass vigil started'), (parent, 'break id=bash')], [(parent, 'parent dismissed')])


add('family_search', 'family', '走散亲子：绕墙重逢', '走散亲子：绕墙重逢',
    '左边的亲油在窝边找不到孩子了：孩子在石墙右边的夹道深处，隔着墙互相看不见。亲油朝最后看见它的地方找，喊一声停下来听，越找越急；拐进夹道再喊，孩子听见了答应，两边都跑过去抱在一起，然后一同回窝。',
    '约 10 秒开始呼唤，一分钟左右重逢', [
        *shed(-15, -4),
        yk('reimu', -15, -2, 'search_parent', uuid=_fs['parent'], label='寻子亲油·友善95', friendliness=95, lead=True,
           extra=_fs_sighting, **pair_ready()),
        yk('reimu', 3, -4, 'search_child', uuid=_fs['child'], stage='child', label='走散子油', boldness=40,
           kin=f'Mother:{uuid_nbt(_fs["parent"])}', **pair_ready()),
        # From where she last saw it the child is round one more corner: she calls into the lane and it answers from behind there.
        box(1, 0, 2, 4, 1, 2, 'minecraft:stone_bricks'),
        # Open only at the south end of the west wall, out of view from where the mother calls: a child that strays out meets her
        # on the way. The fence cannot be hopped (a low wall is a step up onto the high one).
        box(0, 0, -12, 0, 1, 8, 'minecraft:stone_bricks'),
        box(1, 0, -12, 6, 1, -12, 'minecraft:stone_bricks'),
        box(6, 0, -11, 6, 1, 11, 'minecraft:stone_bricks'),
        box(0, 0, 12, 6, 0, 12, 'minecraft:oak_fence')],
    at_spawn=[home('search_parent', -15, -4), home('search_child', -15, -4)],
    env=DAY, spot='hurt_kin', vantage=(1, 16, 180, 12),   # from the lane's open end: the mother, the child and where they meet
    # The calls: once following the warm parent (in front of her face while she calls), once following the north child.
    capture=dict(shots=(1, 40, 600), sequences=((100, 340, 3),), observe=False,
                 views={'parent': dict(follow=f'@e[tag={tag("search_parent")},limit=1]', offset=(0, .9, 2.4), criteria='亲油的呼唤、伸长身体和左右张望能看清；不要求这一机位同时看见远处孩子。'),
                        'child': dict(follow=f'@e[tag={tag("search_child")},limit=1]', offset=(0, .5, 1.5), criteria='孩子转向、回应和接近亲油的动作能看清；只判断当前时刻已经发生的动作，不要求早期画面已经重逢。')}),
    reads=[('读亲油最后目击点', f'yukkuri status {sel("search_parent")} raw'), ('读寻亲子油', f'yukkuri status {sel("search_child")} raw')])

add('family_search_glass', 'family', '走散亲子：隔着玻璃贴脸，等不到再道别', '走散亲子：隔着玻璃贴脸，等不到再道别',
    '子油被关在一面玻璃板后面。亲油看见它，走到玻璃前把脸贴上去，再呼唤。孩子回应，跑到玻璃另一侧，两只隔着玻璃一起把脸挤上去；'
    '之后每次呼唤和回应都再贴一次，中间蹲着隔玻璃含泪对望。亲油等候到期后道别离开。'
    '可在道别后手动拆玻璃，让亲油看见实际通路再寻亲。',
    '约 30–70 秒', [
        box(-4, 0, -5, 4, 2, -5, 'minecraft:stone_bricks'),
        box(-4, 0, -4, -4, 2, 1, 'minecraft:stone_bricks'),
        box(4, 0, -4, 4, 2, 1, 'minecraft:stone_bricks'),
        # Thin panes: the two faces nearly touch. A mother this timid never rams them.
        box(-3, 0, 1, 3, 2, 1, 'minecraft:glass_pane[east=true,west=true]'),
        yk('reimu', 0, 7, 'glass_mother', uuid=_fsg['mother'], label='隔玻璃的亲油', yaw=180, friendliness=65, self_control=20,
           boldness=0, lead=True, **pair_ready()),
        yk('reimu', 0, -2, 'glass_child', uuid=_fsg['child'], stage='child', label='被围住的子油', boldness=0,
           kin=f'Mother:{uuid_nbt(_fsg["mother"])}', **pair_ready())],
    env=DAY, spot='hurt_kin', vantage=(5, 5, 106),
    # Each view looks along the pane from the other one's side: the followed face and the other's cheek meet on either side of it.
    protagonists=('glass_mother', 'glass_child'),
    demo_tracks=(((0, (1.2, .5, -1.1), (0, .3, -.4)),), ((0, (-1.2, .4, .66), (0, .2, .3)),)), demo_ticks=1600,
    demo_stop=(rf'\[family\] \S+ #\d+ uuid={_uuid_of(_fsg["mother"])} t=(\d+) [^\n]*glass farewell child=', 130),
    reads=[('读蹲守与寻亲记忆', f'yukkuri status {sel("glass_mother")} raw'), ('读被围子油不安', f'yukkuri status {sel("glass_child")} raw')])

add('family_search_pane', 'family', '走散亲子：撞碎玻璃板后重逢', '走散亲子：撞碎玻璃板后重逢',
    '成年魔理沙隔着玻璃板看见子油，走到窗边挤脸后呼唤。孩子回应并贴近内侧。亲油退到撞板站位，撞开玻璃后穿过开口重逢。',
    '约 10–30 秒', [
        box(-3, -1, -3, 3, 2, 3, 'minecraft:stone_bricks', 'hollow'),
        box(-2, 0, 3, 1, 1, 3, 'minecraft:iron_bars'),
        # The parent can drift a little while waiting for its first kin scan. Keep the child visible across that approach.
        box(-1, 0, 3, 1, 1, 3, 'minecraft:glass_pane'),
        yk('marisa', 0, 9, 'pane_parent', uuid=_fsp['parent'], label='撞玻璃板的亲油', yaw=180, boldness=100, lead=True, **pair_ready()),
        yk('marisa', 0, 0, 'pane_child', uuid=_fsp['child'], label='窗内的子油', stage='child', boldness=0,
           kin=f'Mother:{uuid_nbt(_fsp["parent"])}', **pair_ready())],
    env=DAY, spot='hurt_kin', vantage=(0, 12, 180),
    reads=[('读窗外亲油', f'yukkuri status {sel("pane_parent")} raw'), ('读窗内子油', f'yukkuri status {sel("pane_child")} raw')])

# Real initial conditions for the retained birth/growth rules; no goal or successful outcome is assigned.
add('birth_nest_safe', 'family', '母油走进大窝生产，赤油落垫上', '母油走进大窝生产，赤油落垫上',
    '母油从窝外走进大草窝（一步迈过窝沿），躺到窝心后生产，伴侣也挨着躺在同一个窝里。多数赤油落在垫子上不受伤，落在窝沿上的滚向窝心，少数飞出窝外、摔伤哭泣。',
    '约 2 分钟', [*shed(0, 0, half=4), *large_nest(0, 0, 'mcyukkuri:large_wild_nest'),
    yk('reimu', .5, 2, 'mother', yaw=180, lead=True, **pair_ready()),
    yk('reimu', 3, 2, 'father', **pair_ready()),
    f'yukkuri scenario bond {sel("mother")} {sel("father")}', home('mother', 0, 0),
    f'yukkuri scenario birth {sel("mother")} {sel("father")} natural'], spot='pet_birth',
    reads=[('读自然产程', f'yukkuri status {sel("mother")} raw'), ('读所有赤油', f'yukkuri status {NEWBORNS} raw')])

add('birth_nest_stem', 'family', '大窝里茎生，实子落在垫上', '大窝里茎生，实子落在垫上',
    '灵梦母油从窝外走进野生大草窝，把五颗果实摆在窝垫上方，果实熟了各自脱落：有的落在垫子上，有的偏到窝外。',
    '约 20 秒成熟', [*shed(0, 0, half=4), *large_nest(0, 0, 'mcyukkuri:large_wild_nest'),
    yk('reimu', .5, 2, 'mother', yaw=180, lead=True, **pair_ready()),
    yk('reimu', 3, 2, 'father', **pair_ready()),
    f'yukkuri scenario bond {sel("mother")} {sel("father")}', home('mother', 0, 0),
    f'yukkuri scenario birth {sel("mother")} {sel("father")} stem "0.105,0.1,0.107,0.102,0.104"'], spot='pet_birth',
    # Conception follows scene setup. Growth and the route to the nest start together.
    capture=dict(shots=(1, 40, 200, 480), sequences=((40, 240, 5), (480, 640, 4)), observe=False,
                 views={'nest': dict(follow=f'@e[tag={tag("mother")},limit=1]', offset=(1.6, 1.7, 1.4),
                                     criteria='母油走进大窝，沿窝垫长轴摆正实子，观察各自脱落与落点')}),
    reads=[('读母油产程', f'yukkuri status {sel("mother")} raw'), ('读所有赤油', f'yukkuri status {NEWBORNS} raw')])

_nest_ids={name:uid('family_nests',name) for name in ['mother','father','b0','b1','b2','b3']}
# Ages that cross BABY_END (72000) about 27 s / 45 s / 64 s into the scene's 3x clock, so three of the four young are released
# from the shared nest one after another while the observer watches; the fourth stays a baby in the same nest.
_NEST_SHARE={'b0':.2095,'b1':.2062,'b2':.2028,'b3':.18}
# The four young start on the four cells of the one large nest (an awake baby more than 1.5 blocks from its bed counts as lost and
# sends both parents off searching). yk_on_nest places a body on the real bed surface; the +1 offset is its large-nest centring.
_NEST_CELLS=((-0.5, -0.5), (0.5, -0.5), (-0.5, 0.5), (0.5, 0.5))
add('family_nests', 'family', '一家六口同窝，长大再分窝', '一家六口同窝，长大再分窝',
    '六口之家开场都不困：四只赤油平平地躺在大窝的四个格上，父母贴着窝边。时间会变成 3 倍速：约半分钟后开始有子油长大、大窝挤不下，一次一只自己走到两边空着的普通窝里住下；'
    '最后一只仍是赤油，留在大窝。困了会各回自己的窝。',
    '先看六口同窝，约 30 秒起一只只搬出去；在「实用」页选「1×」恢复正常速度', ['function mcylab:util/speed_3x',
    *shed(0, 0, half=5), *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest'),
    block(-3, 0, 0, 'mcyukkuri:yukkuri_nest'), block(3, 0, 0, 'mcyukkuri:yukkuri_nest'),
    yk('reimu', -1, -.5, 'mother', uuid=_nest_ids['mother'], adult_scale=.88, lead=True),
    yk('marisa', 2, 2, 'father', uuid=_nest_ids['father'], adult_scale=.88),
    f'yukkuri scenario bond {sel("mother")} {sel("father")}',
    *[yk_on_nest('reimu', x, z, f'b{i}', large=True, stage='baby', share=_NEST_SHARE[f'b{i}'], uuid=_nest_ids[f'b{i}'],
                 kin=f'Mother:{uuid_nbt(_nest_ids["mother"])},Father:{uuid_nbt(_nest_ids["father"])}') for i,(x,z) in enumerate(_NEST_CELLS)],
    *[home(name, 0, 0) for name in _nest_ids]], spot='pet_birth',
    give=['mcyukkuri:large_yukkuri_nest 2','mcyukkuri:large_wild_nest 2','mcyukkuri:yukkuri_nest 6'],
    reads=[('读同居与床位', f'yukkuri status @e[tag=scn,distance=..48] raw')])

_night_ids = {name: uid('night_sleep', name) for name in ('mother', 'father', 'b0', 'b1')}


def _night_sleep_verify(log):
    """A night in the nest: both parents, full-grown, lie down inside it, and each one that lies down sleeps from the night rest time
    until dawn and never wakes by itself. A young still looked for is another module's work."""
    begins = re.findall(r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*begin source=life[^\n]*reason=(\w+)', log)
    actors = [actor for actor, _ in begins]
    inside = set(re.findall(r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*begin source=life occupancy=INSIDE_SUPPORTED', log))
    if missing := {_uuid_of(_night_ids['mother']), _uuid_of(_night_ids['father'])} - inside:
        return f'{len(missing)} parent(s) did not sleep inside the nest'
    if len(actors) != len(set(actors)):
        return 'a night sleep began twice: sleep/wake repeating'
    for actor, reason in begins:
        if reason != 'rest_time':
            return f'sleeper {actor} began with reason={reason}, not the night rest time'
    woken = {}
    for actor, cause, night in re.findall(r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*end source=life cause=(\w+) night=(\w+)', log):
        if cause != 'rested_dawn' or night != 'false':
            return f'sleeper {actor} woke cause={cause} night={night}, not rested at dawn'
        woken[actor] = cause
    asleep = [actor for actor in actors if actor not in woken]
    if asleep:
        return f'{len(asleep)} sleeper(s) never woke from the night sleep'
    return None


add('night_sleep', 'family', '夜里睡到天亮，惊扰才醒', '夜里睡到天亮，惊扰才醒',
    '夜里，父母和两只赤油都不累，到了作息时间照样认窝、进窝睡下；睡下的整夜不自己醒，约两分钟后天亮，它们伸懒腰、打哈欠醒来。还在储粮或找孩子的那只不一定整夜在窝里；'
    '打雷或拆掉窝会把它们提前吵醒。',
    '整夜约 2 分钟，天亮后自己醒', [*shed(0, 0, half=4), *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest'),
    yk('reimu', -1, -.5, 'mother', uuid=_night_ids['mother'], energy=100, nutrition=100, rest_wait=60, lead=True),
    yk('marisa', 2, 2, 'father', uuid=_night_ids['father'], energy=100, nutrition=100, rest_wait=60),
    f'yukkuri scenario bond {sel("mother")} {sel("father")}',
    *[yk('reimu', x, z, f'b{i}', stage='baby', uuid=_night_ids[f'b{i}'], energy=100, nutrition=100, rest_wait=60,
         kin=f'Mother:{uuid_nbt(_night_ids["mother"])},Father:{uuid_nbt(_night_ids["father"])}')
      for i, (x, z) in enumerate([(-.9, 2.1), (1.2, 2)])],
    *[home(name, 0, 0) for name in _night_ids]],
    env={'time': 'night'}, spot='pet_birth', vantage=(0, -7, 0, 10),
    late=['schedule function mcylab:util/time_dawn 2400t replace'],
    smoke=dict(ticks=3000,
               expect=[r'\[sleep\] [^\n]*begin source=life[^\n]*reason=rest_time',
                       r'\[sleep\] [^\n]*end source=life cause=rested_dawn night=false'],
               forbid=[r'\[sleep\] [^\n]*end source=life cause=rested night=true',
                       r'\[sleep\] [^\n]*begin source=life[^\n]*reason=energy'],
               readout=[f'yukkuri status {sel("mother")} raw'], verify=_night_sleep_verify),
    capture=dict(shots=(700,), sequences=(), views={view: dict(position=position, look_at=(1, .25, 1), criteria=criteria,
                                                 prepare=(1, ['setblock ~1 ~2 ~3 minecraft:light[level=15]']))
                                      for view, position, criteria in (
        ('front', (1, 1.5, 3.6), '父母隔着窝心相对，脸朝敞口张开，幼体在中间；头饰只有小处相碰'),
        ('top', (1, 2.8, 1.01), '四只身体互不相叠，都在窝里'))}),
    reads=[('读一家四口的睡眠与精力', f'yukkuri status @e[tag=scn,distance=..48] raw')])

_overflow_ids = {name: uid('nest_overflow', name) for name in ('mother', 'father', 'b0', 'b1', 'b2', 'b3')}


def _nest_overflow_verify(log):
    """A full large family nest admits overflow residency without losing the address, puts admitted members inside
    the nest and overflow members on dry ground beside the rim, and lets them sleep until rested_dawn."""
    if not re.search(r'\[home\][^\n]*assigned kind=care[^\n]*overflow=true\b', log):
        return 'no overflow family member kept residency on the full large nest'
    overflow_actors = set(re.findall(
        r'\[home\] \w+ #\d+ uuid=(\S+)[^\n]*nest overflow sleep nest=[^\n]*reason=no_space_tonight\b', log))
    if not overflow_actors:
        return 'no overflow family member settled into beside-nest overflow sleep'
    inside = set(re.findall(
        r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*begin source=life occupancy=INSIDE_SUPPORTED[^\n]*reason=rest_time\b', log))
    beside = set(re.findall(
        r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*begin source=life occupancy=none[^\n]*reason=rest_time\b', log))
    if not inside:
        return 'nobody slept inside the large nest at night'
    if not (beside & overflow_actors):
        return 'no overflow member began night sleep beside the nest'
    woken = set(re.findall(
        r'\[sleep\] \w+ #\d+ uuid=(\S+)[^\n]*end source=life cause=rested_dawn night=false\b', log))
    if not (inside & woken):
        return 'no inside-nest sleeper woke rested at dawn'
    missing_overflow = (beside & overflow_actors) - woken
    if missing_overflow:
        return f'{len(missing_overflow)} overflow sleeper(s) never woke rested at dawn: {sorted(missing_overflow)}'
    return None


add('nest_overflow', 'family', '大家庭大窝坐满，多出的成员睡在窝边', '大家庭大窝溢出睡窝边',
    '夜里，一对大个头的亲油带着四只赤油回棚下的大窝睡觉。窝里挤不下全家：先到的睡进窝，多出来的不闹也不走，挨着窝边在棚下躺倒，一起睡到天亮。',
    '几秒内就睡下；整夜约 2 分钟，天亮自己醒', [*shed(0, 0, half=4), *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest'),
    yk('reimu', -1, -.5, 'mother', uuid=_overflow_ids['mother'], adult_scale=1.2, energy=100, nutrition=100, rest_wait=60, lead=True),
    yk('marisa', 2, 2, 'father', uuid=_overflow_ids['father'], adult_scale=1.2, energy=100, nutrition=100, rest_wait=60),
    f'yukkuri scenario bond {sel("mother")} {sel("father")}',
    *[yk('reimu', x, z, f'b{i}', stage='baby', uuid=_overflow_ids[f'b{i}'], energy=100, nutrition=100, rest_wait=60,
         kin=f'Mother:{uuid_nbt(_overflow_ids["mother"])},Father:{uuid_nbt(_overflow_ids["father"])}')
      for i, (x, z) in enumerate([(-1.2, 2.0), (-.2, 2.2), (.8, 2.2), (1.8, 1.8)])],
    *[home(name, 0, 0) for name in _overflow_ids]],
    env={'time': 'night'}, spot='pet_birth', vantage=(0, -7, 0, 10),
    late=['schedule function mcylab:util/time_dawn 2400t replace'],
    smoke=dict(ticks=3000,
               expect=[r'\[home\][^\n]*assigned kind=care[^\n]*overflow=true\b',
                       r'\[home\][^\n]*nest overflow sleep nest=[^\n]*reason=no_space_tonight\b',
                       r'\[sleep\] [^\n]*begin source=life occupancy=INSIDE_SUPPORTED\b',
                       r'\[sleep\] [^\n]*end source=life cause=rested_dawn night=false'],
               forbid=[r'\[home\][^\n]*assignment refused reason=claim_failed\b',
                       r'\[sleep\] [^\n]*end source=life cause=rested night=true'],
               verify=_nest_overflow_verify),
    reads=[('读大家庭睡眠与溢出', f'yukkuri status @e[tag=scn,distance=..48] raw')])

# Four owned pets, one bed each under one roof; the beds stand against stone bricks, so their rolls flatten on those sides and
# the one whose north side is walled turns its entrance east. Night makes all four go to bed at once (rest time).
_GRADE_BEDS = [('proud', 'mcyukkuri:straw_nest', -5, 1, [(-6, 1)]), ('plain', 'mcyukkuri:yukkuri_nest', -2, 1, []),
               ('humble', 'mcyukkuri:velvet_nest', 1, 1, [(0, 1), (2, 1)]), ('outcast', 'mcyukkuri:velvet_nest', 4, 0, [(4, -1), (4, 1)])]
_GRADE_PETS = {'proud': dict(x=-5, z=-1, label='傲慢', boldness=95, friendliness=5),
               'plain': dict(x=-2, z=-1, label='平常', boldness=55, friendliness=70),
               'humble': dict(x=1, z=-1, label='谦卑', boldness=20, friendliness=90),
               'outcast': dict(x=6, z=-1, label='落魄', boldness=20, friendliness=90, accessory=False)}
add('nest_grades', 'family', '三档宠物窝：贴墙变形，按自尊各有反应', '三档宠物窝：贴墙变形，按自尊各有反应',
    '夜里四只宠物各回自己的窝：墙角的草窝、背靠墙的软垫窝、两个夹在墙间的丝绒窝，贴墙一侧的软卷压平不穿墙。戴金章的「傲慢」嫌草窝，鼓脸不肯睡，半分钟后回来认命睡下；'
    '「平常」在软垫窝照常睡；「谦卑」睡进丝绒窝很开心；没了头饰的「落魄」在丝绒窝里四下张望、不自在。',
    '入夜后约 1 分钟', [
        *[box(-6, 0, 2, 6, 1, 2, 'minecraft:stone_bricks')],
        *[block(x, 0, z, 'minecraft:stone_bricks') for _, _, _, _, walls in _GRADE_BEDS for x, z in walls],
        box(-6, 0, -3, -6, 2, -3, 'minecraft:oak_log'), box(6, 0, -3, 6, 2, -3, 'minecraft:oak_log'),
        box(-6, 2, 2, 6, 2, 2, 'minecraft:stone_bricks'), box(-6, 3, -3, 6, 3, 2, 'minecraft:oak_planks'),
        *[block(x, 0, z, bed) for _, bed, x, z, _ in _GRADE_BEDS],
        *[yk('reimu', p['x'], p['z'], name, label=p['label'], boldness=p['boldness'], friendliness=p['friendliness'],
             accessory=p.get('accessory', True), self_control=95, intelligence=90, energy=95, rest_wait=60, yaw=180,
             lead=name == 'proud')
          for name, p in _GRADE_PETS.items()],
        *[line for name in _GRADE_PETS for line in own(name)],
        f'yukkuri scenario badge {sel("proud")} gold false',
        *[home(name, x, z) for name, _, x, z, _ in _GRADE_BEDS]],
    env={'time': 'night'}, spot='pet_birth', vantage=(0, -9),
    smoke=dict(ticks=2400,
               expect=[r'\[home\][^\n]*bed settle verdict=refuse[^\n]*grade=1',
                       r'\[home\][^\n]*bed settle verdict=give_in[^\n]*grade=1',
                       r'\[home\][^\n]*bed settle verdict=uneasy[^\n]*grade=3',
                       r'\[sleep\] [^\n]*begin source=life[^\n]*reason=rest_time'],
               forbid=[r'nest doorway too narrow', r'nest exit stopped reason=doorway_unreachable'],
               readout=[f'yukkuri status {sel(name)} raw' for name in _GRADE_PETS]),
    reads=[('读四只宠物的自尊、睡眠与不安来源', 'yukkuri status @e[tag=scn,type=#mcylab:yukkuri,distance=..24] raw')])

_night_feed_ids = {name: uid('night_hungry_child', name) for name in ('mother', 'baby')}
add('night_hungry_child', 'family', '夜里赤油饿了，睡着的亲油起来喂', '夜里赤油饿了，睡着的亲油起来喂',
    '夜里亲油累坏了，就地睡着；赤油不困，守在旁边。约 10 秒后孩子饿了开始求食，睡着的亲油为它醒来，去找粮、嚼糜、递到孩子嘴里。',
    '约 1–2 分钟', [*shed(0, 0, half=4), block(0, 0, 0, 'mcyukkuri:yukkuri_nest'),
    yk('chen', -1.5, .5, 'mother', uuid=_night_feed_ids['mother'], energy=0, nutrition=100, friendliness=95, lead=True),
    yk('reimu', 1.5, .5, 'baby', stage='baby', uuid=_night_feed_ids['baby'], energy=100, nutrition=100, rest_wait=1200,
       kin=f'Mother:{uuid_nbt(_night_feed_ids["mother"])}'),
    item('minecraft:apple', 2, 0, 3)],
    env={'time': 'night'}, spot='pet_birth', vantage=(0, -7, 0, 10),
    late=[Retry(f'yukkuri status set {sel("baby")} needs.nutrition 12', sel('baby'), tries=1, first=260)],
    smoke=dict(ticks=1800,
               expect=[r'\[sleep\] [^\n]*end source=fatigue[^\n]*cause=child_hungry',
                       r'\[family\][^\n]*feed started'],
               forbid=[r'\[sleep\] [^\n]*end source=fatigue[^\n]*cause=rested'],
               readout=[f'yukkuri status {sel("mother")} raw']),
    reads=[('读亲油与孩子的需要', f'yukkuri status @e[tag=scn,distance=..48] raw')])

add('infant_starvation', 'family', '饿极赤油：胆大的自己爬去吃草', '饿极赤油：胆大的自己爬去吃草',
    '三只赤油前面各有一株草：普通饥饿的那只不会自己吃；饿极又胆大的自己爬过去吃；饿极但胆小的不敢冒险。',
    '约 1–3 分钟', [
    *[yk('reimu',-8+i*8,0,f'infant{i}',stage='baby',nutrition=25 if i==0 else 5,
         boldness=5 if i==2 else 95,intelligence=5 if i==2 else 95,self_control=95 if i==2 else 20,
         childhood=CHILDHOOD_CRAWLING_READY,lead=i==0) for i in range(3)],
    *[block(-8+i*8,0,8,'minecraft:short_grass') for i in range(3)]],spot='feed',
    reads=[('读取食决定',f'yukkuri status @e[tag=scn,distance=..48] raw')])

# A warm parent against a cold one, both with a child five blocks out: only the warm parent looks over its young and calls it back.
_ft = {k: uid('family_tether', k) for k in ('warm_parent', 'warm_child', 'cold_parent', 'cold_child')}
add('family_tether', 'family', '暖亲油回头叫孩子，冷亲油不叫', '暖亲油回头叫孩子，冷亲油不叫',
    '两对亲子都从隔开五格外开始。右边亲油友善、耐心：子油走远了，亲油就回头看它、开口呼唤，子油听见后应声走近；左边亲油冷淡：不回头看也不叫，它的子油只能按自己的步调松散地跟。'
    '两边子油都围着自己的亲油走动，最远不超过 8 格；亲油一路走远时子油会落后，再自己跟上去或找回来。',
    '约 10–30 秒', [
        yk('reimu', -7, -2, 'warm_parent', uuid=_ft['warm_parent'], label='回暖亲油', friendliness=95, attachment=90,
           self_control=90, lead=True, **pair_ready()),
        yk('reimu', -2, -2, 'warm_child', uuid=_ft['warm_child'], stage='child', label='回暖子油', boldness=20,
           attachment=80, kin=f'Mother:{uuid_nbt(_ft["warm_parent"])}', **pair_ready()),
        yk('marisa', 2, -2, 'cold_parent', uuid=_ft['cold_parent'], label='冷淡亲油', friendliness=10, attachment=5,
           self_control=15, **pair_ready()),
        yk('marisa', 7, -2, 'cold_child', uuid=_ft['cold_child'], stage='child', label='冷淡子油', boldness=20,
           attachment=80, kin=f'Mother:{uuid_nbt(_ft["cold_parent"])}', **pair_ready())],
    env=DAY, spot='hurt_kin', vantage=(0, 14),
    reads=[('读暖亲油与子油', f'yukkuri status {sel("warm_parent")} raw'),
           ('读冷亲油与子油', f'yukkuri status {sel("cold_parent")} raw')],
    smoke=dict(ticks=2400,
               expect=[r'\[family\][^\n]*tether watch child=\S+',
                       r'\[family\][^\n]*beckon call child=\S+ round=1/',
                       r'\[family\][^\n]*child heard parent call [^\n]*beckon=true',
                       r'\[family\][^\n]*tether young anchor=BlockPos\{[^}]*\} parent=\S+ near=\d+ far=\d+ distance=[\d.]+'],
               forbid=[rf'uuid={_uuid_text("family_tether", "cold_parent")}[^\n]*tether watch',
                       r'death settled', r'\[body\][^\n]* invariant\b']))

# Four wild Reimu mothers (tender, proud, harsh/insolent, timid) each meet a hungry young, see it lifted, search and find it.
_TP_SPECS = (
    ('tender', '温柔', -27, dict(friendliness=85, boldness=50, attachment=85, self_control=70, intelligence=50)),
    ('proud', '骄傲', -9, dict(friendliness=35, boldness=85, attachment=55, self_control=55, intelligence=60)),
    ('harsh', '嚣张', 9, dict(friendliness=15, boldness=85, attachment=45, self_control=20, intelligence=45)),
    ('timid', '胆小', 27, dict(friendliness=55, boldness=15, attachment=80, self_control=50, intelligence=50)),
)
_tp_ids = {name: uid('temper_parents', f'm_{name}') for name, _, _, _ in _TP_SPECS}
_tp_kids = {name: uid('temper_parents', f'b_{name}') for name, _, _, _ in _TP_SPECS}
_tp_cmds = [
    (1, 'yukkuri scenario tool_operator enter'),
    # Gentle lift of each young before its own mother's eyes (one hand: staggered 50 ticks apart).
    *[cmd for i, (name, _, _, _) in enumerate(_TP_SPECS) for cmd in (
        (80 + i * 50, f'yukkuri scenario care_click {sel(f"tp_b_{name}")} lift'),
        (115 + i * 50, f'yukkuri scenario care_click {sel(f"tp_b_{name}")} release'),
    )],
    # Hide each young behind a 3-tall planks screen so the mother searches, then return it right before her eyes.
    *[(420, f'execute at {sel(f"tp_m_{name}")} run tp {sel(f"tp_b_{name}")} ~ ~ ~-16') for name, _, _, _ in _TP_SPECS],
    *[(580, f'execute at {sel(f"tp_m_{name}")} run tp {sel(f"tp_b_{name}")} ~ ~ ~-2') for name, _, _, _ in _TP_SPECS],
    (720, 'yukkuri scenario tool_operator leave'),
]


def _temper_parents_verify(log):
    seen = {}
    for name, _, _, _ in _TP_SPECS:
        m_uid = _uuid_text('temper_parents', f'm_{name}')
        tones = re.findall(rf'\[presentation\][^\n]*uuid={m_uid} [^\n]*play semantic=\S+ row=\S+ face=\S+ tone=(\w+)', log)
        seen[name] = sorted(set(tones))
    want = {'tender': 'welcoming', 'proud': 'proud', 'harsh': 'insolent', 'timid': 'timid'}
    missing = {k: v for k, v in want.items() if v not in seen[k]}
    if missing:
        return f'missing expected parent tones {missing}; got {seen}'
    return None


add('temper_parents', 'meadow', '四种性情亲油带孩子：同一件事各自不同的脸与台词', '四种性情亲油带孩子',
    '四对野生灵梦母子隔开站立：温柔、骄傲、嚣张、胆小。场景依次让每对经历喂食/讨食、在亲油面前轻轻抱起小油、孩子躲到墙后走失又被寻回，'
    '看四位亲油按各自性情露出不同的脸与台词。',
    '约 50 秒，自动演示', [
        *[line for name, label, x, traits in _TP_SPECS for line in (
            yk('reimu', x, 0, f'tp_m_{name}', uuid=_tp_ids[name], label=f'{label}亲油',
               yaw=180, lead=(name == 'tender'), **traits, **pair_ready()),
            yk('reimu', x, -2, f'tp_b_{name}', uuid=_tp_kids[name], stage='baby', label=f'{label}小油',
               nutrition=25, energy=95, yaw=0, kin=kin_of(Mother=_tp_ids[name])),
            item('minecraft:apple', 2, x, 2),
            box(x - 2, 0, -10, x + 2, 2, -10, 'minecraft:oak_planks'),
        )],
    ],
    env=DAY, vantage=(0, 14, 180, 12),
    reads=[(f'读{label}亲油', f'yukkuri status {sel(f"tp_m_{name}")} raw') for name, label, _, _ in _TP_SPECS],
    smoke=dict(ticks=950, commands=_tp_cmds, verify=_temper_parents_verify,
               expect=[r'\[presentation\][^\n]*play semantic=joy\.(?:kin_lift_calm|family_share|kin_feed|child_found)\b'],
               forbid=[r'death settled', r'\[body\][^\n]* invariant\b']))

_fr_ids = {name: uid('fat_reimu', name) for name in ('deibu_m', 'partner_f', 'pair_baby', 'solo_m', 'solo_baby')}


def _fat_reimu_verify(log):
    deibu_m = _uuid_text('fat_reimu', 'deibu_m')
    partner_f = _uuid_text('fat_reimu', 'partner_f')
    solo_m = _uuid_text('fat_reimu', 'solo_m')
    pair_baby = _uuid_text('fat_reimu', 'pair_baby')
    solo_baby = _uuid_text('fat_reimu', 'solo_baby')
    kind_chances = [float(x) for x in re.findall(rf'uuid={deibu_m} [^\n]*care decision kind=FEED [^\n]*chance=([0-9.]+)', log)]
    solo_chances = [float(x) for x in re.findall(rf'uuid={solo_m} [^\n]*care decision kind=FEED [^\n]*chance=([0-9.]+)', log)]
    partner_chances = [float(x) for x in re.findall(rf'uuid={partner_f} [^\n]*care decision kind=FEED [^\n]*chance=([0-9.]+)', log)]
    fat_speech = re.findall(rf'\[speech\][^\n]*uuid=(?:{deibu_m}|{solo_m}) [^\n]*shown=([^\n]*)', log)
    partner_fed = re.search(rf'uuid={partner_f} [^\n]*feed (?:started|handed to meal) child={pair_baby}', log)
    if not kind_chances or not solo_chances:
        return f'missing FEED care decision for kind={kind_chances} or ordinary={solo_chances} fat mother'
    if not (0.55 <= min(kind_chances) and max(kind_chances) <= 0.80):
        return f'expected kind fat mother FEED chance in [0.55, 0.80] (softened from 0.88-0.95), got {kind_chances}'
    if max(solo_chances) >= 0.45:
        return f'expected ordinary fat mother FEED chance (<0.45), got {solo_chances}'
    if min(kind_chances) - max(solo_chances) < 0.20:
        return f'expected clear gap between kind {kind_chances} and ordinary {solo_chances} fat mothers'
    if not any('灵胖' in s for s in fat_speech):
        return f'no fat mother line showed self-name 灵胖; got {fat_speech[:5]}'
    if not partner_chances and not partner_fed:
        return f'Marisa partner did not step in for {pair_baby}'
    if partner_chances and min(partner_chances) < 0.70:
        return f'expected unshifted partner FEED chance (>=0.70), got {partner_chances}'
    if re.search(rf'death settled[^\n]*{solo_baby}', log):
        return 'solo baby died unexpectedly'
    return None


add('fat_reimu', 'meadow', '灵胖脾气与带娃：和善灵胖（有伴侣）vs 普通单亲灵胖', '灵胖：和善与普通对照及带娃',
    '左右两家相隔 28 格：左边是原本和善（友善 85）的胖灵梦妈妈、正常伴侣魔理沙和饿着的宝宝；右边是原本普通（友善 50）的单亲胖灵梦妈妈和饿着的宝宝，各放四个苹果。'
    '观察两只灵胖都自称「灵胖」、性格变差并先吃苹果，但和善的偏得轻仍时常会管娃，普通的更常拒喂；左边魔理沙伴侣会补位照顾，右边单亲宝宝明显更难等到喂食。',
    '约 1 分钟，自动观察', [
        yk('reimu', -14, 0, 'fr_deibu_m', uuid=_fr_ids['deibu_m'], label='和善灵胖妈妈',
           yaw=180, lead=True, deibu=True, nutrition=55, energy=95, hygiene=100,
           friendliness=85, self_control=70, boldness=50, attachment=85, intelligence=50),
        yk('marisa', -12, 0, 'fr_partner_f', uuid=_fr_ids['partner_f'], label='伴侣魔理沙',
           yaw=180, nutrition=55, energy=95, hygiene=100,
           friendliness=65, self_control=60, boldness=55, attachment=65, intelligence=50),
        yk('reimu', -13, -2, 'fr_pair_baby', uuid=_fr_ids['pair_baby'], stage='baby', label='有人补位的宝宝',
           nutrition=20, energy=95, yaw=0, kin=kin_of(Mother=_fr_ids['deibu_m'], Father=_fr_ids['partner_f'])),
        f'yukkuri scenario bond {sel("fr_deibu_m")} {sel("fr_partner_f")}',
        item('minecraft:apple', 4, -13, 2),
        yk('reimu', 14, 0, 'fr_solo_m', uuid=_fr_ids['solo_m'], label='普通单亲灵胖',
           yaw=180, deibu=True, nutrition=55, energy=95, hygiene=100,
           friendliness=50, self_control=50, boldness=50, attachment=50, intelligence=50),
        yk('reimu', 14, -2, 'fr_solo_baby', uuid=_fr_ids['solo_baby'], stage='baby', label='单亲宝宝',
           nutrition=20, energy=95, yaw=0, kin=kin_of(Mother=_fr_ids['solo_m'])),
        item('minecraft:apple', 4, 14, 2),
    ],
    env=DAY, vantage=(0, 18, 180, 14),
    # The demo follows the kind one; the other view stays with the ordinary one, 28 blocks away.
    capture=dict(views={'': {}, 'solo': dict(follow=f'@e[tag={tag("fr_solo_m")},limit=1]')}),
    reads=[('读左家和善灵胖', f'yukkuri status {sel("fr_deibu_m")} raw'),
           ('读左家魔理沙', f'yukkuri status {sel("fr_partner_f")} raw'),
           ('读右家普通灵胖', f'yukkuri status {sel("fr_solo_m")} raw'),
           ('读两只宝宝', f'yukkuri status {sel("fr_pair_baby")} raw')],
    smoke=dict(ticks=1200, verify=_fat_reimu_verify,
               expect=[r'\[family\][^\n]*care decision kind=FEED'],
               readout=[f'yukkuri status {sel("fr_deibu_m")} raw',
                        f'yukkuri status {sel("fr_partner_f")} raw',
                        f'yukkuri status {sel("fr_solo_m")} raw',
                        f'yukkuri status {sel("fr_pair_baby")} raw',
                        f'yukkuri status {sel("fr_solo_baby")} raw'],
               forbid=[r'death settled', r'\[body\][^\n]* invariant\b']))

_nest_wake_ids = {name: uid('nest_exit_wakes_mate', name) for name in ('trapped', 'sleeper')}
add('nest_exit_wakes_mate', 'family', '大窝出口被睡着的伴侣堵住，饿油叫醒它再出去吃草', '大窝出口被堵：叫醒伴侣去吃草',
    '白天，一只饿着肚子的胆小帕秋莉站在大窝里，出口被睡着的伴侣爱丽丝堵住了。帕秋莉试过所有出口位置都过不去，于是轻声叫醒爱丽丝；爱丽丝让出窝口后，帕秋莉顺利出门吃草。',
    '约 20–40 秒', [
        *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest'),
        yk('patchouli', 0.5 - 0.419, 0.5 - 0.313, 'trapped', dy=0.125, uuid=_nest_wake_ids['trapped'],
           energy=95, nutrition=80, boldness=12, self_control=85, rest_wait=1200, lead=True),
        yk('alice', 0.5 - 0.3385937254131, 0.5 + 0.4617187164724, 'sleeper', dy=0.125, uuid=_nest_wake_ids['sleeper'],
           energy=0, nutrition=100, rest_wait=0),
        f'yukkuri scenario bond {sel("trapped")} {sel("sleeper")}',
        home('trapped', 0, 0), home('sleeper', 0, 0),
        *[block(x, 0, z, 'minecraft:short_grass') for x in range(-1, 3) for z in (3, 4)]],
    env=DAY, spot='pet_birth', vantage=(1, -6, 0, 8),
    late=[Retry(f'yukkuri status set {sel("trapped")} needs.nutrition 15', sel('trapped'), tries=1, first=120)],
    smoke=dict(ticks=1200,
               expect=[rf'\[home\][^\n]*uuid={_uuid_text("nest_exit_wakes_mate", "trapped")} [^\n]*nest exit waking sleeper',
                       rf'\[home\][^\n]*uuid={_uuid_text("nest_exit_wakes_mate", "trapped")} [^\n]*bed crossing nest=[^\n]*direction=out',
                       rf'\[forage\][^\n]*uuid={_uuid_text("nest_exit_wakes_mate", "trapped")} [^\n]*gathered item=minecraft:short_grass'],
               forbid=[r'death settled', r'\[body\][^\n]* invariant\b'],
               readout=[f'yukkuri status {sel("trapped")} raw', f'yukkuri status {sel("sleeper")} raw']),
    reads=[('读帕秋莉与爱丽丝', f'yukkuri status @e[tag=scn,distance=..24] raw')])


# ---- MD-58: up to three stalks side by side, repeat conception by courtship, nutrition drain & forced death, size by load, 80% survival & stunted adult ----
_SM_NAMES = ('trio', 'dad', 'forced', 'alice', 'split', 'stunt_kid')
_SM_IDS = {name: uid('stalks_multi', 'trio_v2' if name == 'trio' else name) for name in _SM_NAMES}
_SM_TXT = {name: _uuid_text('stalks_multi', 'trio_v2' if name == 'trio' else name) for name in _SM_NAMES}


def _verify_stalks_multi(window):
    trio, forced, split, stunt = (_SM_TXT[n] for n in ('trio', 'forced', 'split', 'stunt_kid'))
    if not re.search(rf'\[family\][^\n]*uuid={trio} [^\n]*courtship contact ended [^\n]*mother={trio} [^\n]*conceived=true\b', window):
        return 'trio carrying 1 stalk (with UUID > dad) must voluntarily initiate courtship and conceive stalk 2 as mother'
    trio_stalks = [int(m) for m in re.findall(rf'\[family\][^\n]*uuid={trio} [^\n]*conceived [^\n]*stalks=(\d+)\b', window)]
    if not trio_stalks or max(trio_stalks) < 3:
        return f'trio must reach 3 stalks side by side, saw stalks={trio_stalks}'
    if not re.search(rf'\[body\][^\n]*uuid={trio} [^\n]*condition malnutrition false->true\b', window):
        return 'trio carrying 3 stalks must enter present malnutrition state'
    if not re.search(rf'\[body\][^\n]*uuid={forced} [^\n]*death settled into remains;[^\n]*internal=stem_nutrition_depletion\b', window):
        return 'forced hungry mother given 3 aftermath stalks must die of stem_nutrition_depletion'
    if not re.search(rf'\[family\][^\n]*early fall survival [^\n]*mother={split}\b', window):
        return 'split mother stalk at 80%+ own growth must produce surviving stunted newborn(s)'
    if not re.search(rf'\[family\][^\n]*mother={split} [^\n]*unborn=\d+ reason=mother_died\b', window):
        return 'split mother stalk under 80% own growth must be cancelled on mother death'
    if not re.search(rf'\[family\][^\n]*born [^\n]*mother={trio} [^\n]*crowded=true cause=crowded_stalk\b', window):
        return 'trio crowded multi-stalk load must mark born children crowded_stalk'
    if not re.search(rf'\[family\][^\n]*born [^\n]*mother={split} [^\n]*early=true [^\n]*cause=mother_died\b', window):
        return 'split surviving newborn must record early=true'
    if not re.search(rf'\[body\][^\n]*condition malnutrition false->true [^\n]*cause=early_fall\b', window):
        return 'early-fall survivor must enter malnutrition with cause=early_fall'
    if not re.search(rf'\[body\][^\n]*condition malnutrition false->true [^\n]*cause=crowded_stalk\b', window):
        return 'crowded-stalk newborn must enter malnutrition with cause=crowded_stalk'
    stunted = re.search(rf'\[growth\][^\n]*uuid={stunt} [^\n]*adult stunted cause=early_fall [^\n]*adultScale=1\.000->([0-9.]+)', window)
    if not stunted:
        return 'stunt_kid becoming adult while malnourished (early_fall) must log adult stunted'
    final_scale = float(stunted.group(1))
    if not (0.80 <= final_scale <= 0.90):
        return f'stunted adultScale must stay within 0.80..0.90, saw {final_scale}'
    return None


add('stalks_multi', 'meadow', '额头并排多根茎：吸干致死、按数变小与发育不良', '多根茎与发育不良',
    '左前灵梦（trio）先怀一根茎，再主动求偶怀上第二根、叠到第三根并排长在额头，抽干营养进入现有营养不良（干皱脸、不改体型），孩子因总数多而更小并带发育不良；'
    '右前灵梦（forced）饿着被爱丽丝强迫连上三根茎，营养见底宽限 3 秒后死于枯竭；'
    '左后灵梦（split）先后怀上两根茎，在第一根超过 80%、第二根不到 40% 时死去：成熟那根的孩子活下来并带发育不良（空茎仍掉落），未熟那根枯死在遗体上；'
    '右后亚成灵梦（stunt_kid）带着 early_fall 营养不良成年，最终成体停在原体型的 80%–90%。',
    '约 45 秒看清求偶再怀、三根并排、枯竭死亡、80% 存活与偏小成体', [
        *shed(-4, 0, half=3), *large_nest(-4, 0, 'mcyukkuri:large_wild_nest'),
        yk('reimu', -3.5, 2, 'trio', uuid=_SM_IDS['trio'], yaw=0, adult_scale=1.0, self_control=0, friendliness=100,
           kin='PentUp:95f', lead=True, label='三根茎·灵梦', **pair_ready()),
        yk('marisa', -2, 2, 'dad', uuid=_SM_IDS['dad'], yaw=90, self_control=0, friendliness=100,
           kin='PentUp:95f', **pair_ready()),
        f'yukkuri scenario bond {sel("trio")} {sel("dad")}',
        yk('reimu', 8, 0, 'forced', uuid=_SM_IDS['forced'], yaw=0, nutrition=10, energy=80, label='强迫三茎·灵梦'),
        yk('alice', 10, 0, 'alice', uuid=_SM_IDS['alice'], yaw=90, nutrition=100, energy=90),
        yk('reimu', -14, -12, 'split', uuid=_SM_IDS['split'], yaw=0, nutrition=100, energy=90, label='八成存活·灵梦'),
        yk('reimu', 4, -6, 'stunt_kid', uuid=_SM_IDS['stunt_kid'], yaw=0, nutrition=75, energy=90, adult_scale=1.0, label='发育不良·成年'),
        set_status('stunt_kid', 'growth.age_ticks', 335999),
        set_status('stunt_kid', 'health.malnutrition', 28),
        set_status('stunt_kid', 'health.malnutrition_cause', 'early_fall'),
    ], env=DAY, vantage=(0, 12, 180, 10),
    at_spawn=[home('trio', -4, 0), home('dad', -4, 0),
              f'yukkuri scenario birth {sel("trio")} {sel("dad")} stem "0.18"'],
    late=[
        f'yukkuri scenario aftermath {sel("split")} {sel("alice")} 1',
    ],
    capture=dict(shots=(1, 160, 400, 620), sequences=((120, 460, 5),), observe=False,
                 views={'trio': dict(follow=f'@e[tag={tag("trio")},limit=1]', offset=(-1.4, 1.9, 2.2),
                                     criteria='额头并排长出三根茎，各带自己的孩子与进度，母体进入干皱脸但不改体型')}),
    reads=[('读三茎母油', f'yukkuri status {sel("trio")} raw'),
           ('读强迫母油', f'yukkuri status {sel("forced")} raw'),
           ('读偏小成体', f'yukkuri status {sel("stunt_kid")} raw')],
    smoke=dict(ticks=1000, verify=_verify_stalks_multi,
               allow_fate=[
                   dict(kind='death', who=rf'uuid={_SM_TXT["forced"]}\b', match=r'internal=stem_nutrition_depletion\b',
                        why='forced into three stalks while hungry'),
                   dict(kind='starve', who=rf'uuid={_SM_TXT["forced"]}\b',
                        why='forced stalks drain her nutrition to zero'),
                   dict(kind='death', who=rf'uuid={_SM_TXT["split"]}\b',
                        why='killed mid-growth to verify 80% early-fall survival vs unripe death'),
               ],
               commands=[
                   (15, f'yukkuri scenario aftermath {sel("forced")} {sel("alice")} 1'),
                   (25, f'yukkuri scenario aftermath {sel("forced")} {sel("alice")} 1'),
                   (35, f'yukkuri scenario aftermath {sel("forced")} {sel("alice")} 1'),
                   (250, f'yukkuri scenario aftermath {sel("split")} {sel("alice")} 1'),
                   (310, f'yukkuri scenario birth {sel("trio")} {sel("dad")} stem "0.13,0.12,0.12"'),
                   (355, f'yukkuri scenario care_click {sel("trio")} premium_grain'),
                   (385, f'damage {sel("split")} 50 minecraft:generic'),
                   (520, f'yukkuri scenario care_click {sel("trio")} premium_grain'),
                   (780, f'yukkuri scenario care_click {sel("trio")} premium_grain'),
               ],
               expect=[
                   rf'\[family\][^\n]*uuid={_SM_TXT["trio"]} [^\n]*courtship contact ended [^\n]*mother={_SM_TXT["trio"]} [^\n]*conceived=true\b',
                   rf'\[family\][^\n]*uuid={_SM_TXT["trio"]} [^\n]*conceived [^\n]*stalks=3\b',
                   rf'\[body\][^\n]*uuid={_SM_TXT["forced"]} [^\n]*death settled into remains;[^\n]*internal=stem_nutrition_depletion\b',
                   rf'\[family\][^\n]*early fall survival [^\n]*mother={_SM_TXT["split"]}\b',
                   rf'\[growth\][^\n]*uuid={_SM_TXT["stunt_kid"]} [^\n]*adult stunted cause=early_fall\b',
               ],
               forbid=[r'\[body\][^\n]* invariant\b']))


# ---- MD-59: cut stalk in orange juice vs sugar water, birth family choice (foster pet owner, all refuse stray, player owner, alone stray) ----
_SV_NAMES = ('src_foster', 'dad_foster', 'pet_mom', 'src_refuse', 'dad_refuse', 'cold_aunt', 'hungry_aunt',
             'src_owner', 'dad_owner', 'src_alone', 'dad_alone')
_SV_IDS = {name: uid('stalk_vase', name) for name in _SV_NAMES}
_SV_TXT = {name: _uuid_text('stalk_vase', name) for name in _SV_NAMES}


def _sv_pen(cx, cz, half=4):
    return [
        box(cx - half, 0, cz - half, cx + half, 2, cz - half, 'minecraft:stone_bricks'),
        box(cx - half, 0, cz + half, cx + half, 2, cz + half, 'minecraft:stone_bricks'),
        box(cx - half, 0, cz - half, cx - half, 2, cz + half, 'minecraft:stone_bricks'),
        box(cx + half, 0, cz - half, cx + half, 2, cz + half, 'minecraft:stone_bricks'),
        box(cx - half + 1, 0, cz - half + 1, cx + half - 1, 2, cz + half - 1, 'minecraft:air'),
    ]


def _verify_stalk_vase(window):
    pet_mom, cold_aunt, hungry_aunt = (_SV_TXT[n] for n in ('pet_mom', 'cold_aunt', 'hungry_aunt'))
    juice_cuts = re.findall(r'\[family\][^\n]*stem cut [^\n]*bottled=true juice=1\b', window)
    water_cuts = re.findall(r'\[family\][^\n]*stem cut [^\n]*bottled=true juice=0\b', window)
    if len(juice_cuts) < 3 or len(water_cuts) < 1:
        return f'expected 3 orange-juice cuts and 1 water cut, saw juice={len(juice_cuts)} water={len(water_cuts)}'
    juice_births = re.findall(r'\[family\][^\n]*stem culture birth [^\n]*culture=orange_juice [^\n]*nutrition=90 energy=100\b', window)
    sugar_births = re.findall(r'\[family\][^\n]*stem culture birth [^\n]*culture=sugar_water [^\n]*nutrition=60 energy=80\b', window)
    if len(juice_births) < 3 or len(sugar_births) < 1:
        return f'expected 3 orange_juice births (90/100) and 1 sugar_water birth (60/80), saw juice={len(juice_births)} sugar={len(sugar_births)}'
    foster = re.search(rf'\[family\][^\n]*stem birth choice outcome=foster [^\n]*foster={pet_mom} owner=([0-9a-f-]+) identity=pet\b', window)
    if not foster:
        return 'NW orange-juice baby must be fostered by warm pet_mom and inherit her owner as PET'
    if not re.search(rf'\[family\][^\n]*uuid={cold_aunt} [^\n]*stem foster weighed [^\n]*accepted=false [^\n]*reason=cold\b', window):
        return 'NE cold_aunt must hear and refuse the sugar-water baby with reason=cold'
    if not re.search(rf'\[family\][^\n]*uuid={hungry_aunt} [^\n]*stem foster weighed [^\n]*accepted=false [^\n]*reason=hungry\b', window):
        return 'NE hungry_aunt must hear and refuse the sugar-water baby with reason=hungry'
    if not re.search(r'\[family\][^\n]*stem birth choice outcome=stray_refused [^\n]*identity=stray\b', window):
        return 'NE sugar-water baby refused by all adults must become stray'
    if not re.search(r'\[family\][^\n]*stem birth choice outcome=player_owner [^\n]*identity=pet\b', window):
        return 'SW orange-juice baby near player with no yukkuri must take player as owner and become PET'
    if not re.search(r'\[family\][^\n]*stem birth choice outcome=stray_alone [^\n]*identity=stray\b', window):
        return 'SE orange-juice baby with nobody near must become stray alone'
    # Verify orange-juice babies actually hatched earlier than the sugar-water baby
    j_pos = window.find('culture=orange_juice')
    s_pos = window.find('culture=sugar_water')
    if s_pos < j_pos:
        return 'orange-juice cut stalk must finish ripening before the sugar-water stalk'
    return None


add('stalk_vase', 'meadow', '剪茎橙汁水培与出生认亲：养亲传主、拒绝流浪、认玩家为宠、独处流浪', '剪茎橙汁水培与认亲',
    '四间墙隔草坪演示剪茎水培与出生认亲：'
    '左上（NW）橙汁瓶里的宝宝醒来喊妈妈，被温暖的自家宠物（pet_mom）按养亲规则接纳并继承同一主人成为宠物；'
    '右上（NE）糖水瓶作为对照（更慢、营养更低），宝宝醒来被冷淡的（cold_aunt）和饥饿的（hungry_aunt）双双拒绝，成为流浪油；'
    '左下（SW）橙汁瓶旁没有油库里只有玩家，宝宝直接认最近玩家为主人并立刻成为宠物（可用档案窗弃养）；'
    '右下（SE）橙汁瓶旁没有任何人或油库里，宝宝独自醒来成为流浪油并进入孤单规则。'
    '中间石屋安全安置已剪茎的亲油。',
    '约 30 秒看清橙汁与糖水快慢/状态对比及全部出生认亲去处', [
        *_sv_pen(0, 0, 3),
        *_sv_pen(-14, -14, 5), *large_nest(-17, -17, 'mcyukkuri:large_wild_nest'),
        *_sv_pen(14, -14, 5), *large_nest(16, -17, 'mcyukkuri:large_wild_nest'), *large_nest(12, -17, 'mcyukkuri:large_wild_nest'),
        *_sv_pen(-14, 14, 5), *large_nest(-17, 16, 'mcyukkuri:large_wild_nest'),
        *_sv_pen(14, 14, 5), *large_nest(16, 16, 'mcyukkuri:large_wild_nest'),
        yk('reimu', -14, -14, 'src_foster', uuid=_SV_IDS['src_foster'], **pair_ready()),
        yk('marisa', -13, -14, 'dad_foster', uuid=_SV_IDS['dad_foster'], **pair_ready()),
        yk('reimu', -16, -12, 'pet_mom', uuid=_SV_IDS['pet_mom'], lead=True, label='温暖宠物·养亲',
           friendliness=85, attachment=80, self_control=75, nutrition=95, energy=95),
        *own('pet_mom'),
        yk('reimu', 14, -14, 'src_refuse', uuid=_SV_IDS['src_refuse'], **pair_ready()),
        yk('marisa', 15, -14, 'dad_refuse', uuid=_SV_IDS['dad_refuse'], **pair_ready()),
        yk('reimu', 12, -12, 'cold_aunt', uuid=_SV_IDS['cold_aunt'], label='冷淡拒绝',
           friendliness=15, attachment=15, self_control=20, boldness=70, nutrition=85, energy=90),
        yk('marisa', 16, -12, 'hungry_aunt', uuid=_SV_IDS['hungry_aunt'], label='饥饿拒绝',
           friendliness=55, attachment=50, self_control=50, nutrition=22, energy=70),
        yk('reimu', -14, 14, 'src_owner', uuid=_SV_IDS['src_owner'], **pair_ready()),
        yk('marisa', -13, 14, 'dad_owner', uuid=_SV_IDS['dad_owner'], **pair_ready()),
        yk('reimu', 14, 14, 'src_alone', uuid=_SV_IDS['src_alone'], **pair_ready()),
        yk('marisa', 15, 14, 'dad_alone', uuid=_SV_IDS['dad_alone'], **pair_ready()),
        f'yukkuri scenario bond {sel("src_foster")} {sel("dad_foster")}',
        f'yukkuri scenario bond {sel("src_refuse")} {sel("dad_refuse")}',
        f'yukkuri scenario bond {sel("src_owner")} {sel("dad_owner")}',
        f'yukkuri scenario bond {sel("src_alone")} {sel("dad_alone")}',
    ], give=['minecraft:shears', 'mcyukkuri:orange_juice', 'minecraft:potion[minecraft:potion_contents={potion:"minecraft:water"}]', 'minecraft:sugar'],
    env=DAY, vantage=(0, 18, 180, 35),
    at_spawn=[
        home('src_foster', -17, -17), home('dad_foster', -17, -17),
        home('src_refuse', 16, -17), home('dad_refuse', 16, -17),
        home('cold_aunt', 12, -17), home('hungry_aunt', 12, -17),
        home('src_owner', -17, 16), home('dad_owner', -17, 16),
        home('src_alone', 16, 16), home('dad_alone', 16, 16),
    ],
    capture=dict(shots=(1, 140, 360, 560), sequences=((260, 420, 5),), observe=False,
                 views={'cut': dict(position=(-10.2, 2.2, -10.2), look_at=(-14.2, 0.5, -14.8),
                                    criteria='剪茎动作与橙汁瓶清晰入镜，瓶内呈现高于水瓶的橙色液面'),
                        'foster': dict(position=(-10.0, 2.6, -10.0), look_at=(-14.5, 0.4, -15.0),
                                       criteria='西北宝宝与温暖宠物养亲（pet_mom）同框，养亲接纳并传主'),
                        'refuse': dict(position=(10.2, 2.8, -10.2), look_at=(15.8, 0.4, -14.2),
                                       criteria='东北糖水瓶宝宝与冷淡/饥饿两位阿姨同框，分别因冷淡和饥饿拒绝'),
                        'owner': dict(position=(-10.2, 2.8, 14.8), look_at=(-14.6, 0.7, 14.5),
                                      criteria='西南橙汁瓶宝宝与玩家（MuseumOperator）同框，宝宝直接认玩家为主人成为宠物')}),
    reads=[('读养亲宠物', f'yukkuri status {sel("pet_mom")} raw'),
           ('读冷淡成体', f'yukkuri status {sel("cold_aunt")} raw')],
    smoke=dict(ticks=650, verify=_verify_stalk_vase,
               commands=[
                   (1, 'yukkuri scenario tool_operator enter'),
                   (5, f'yukkuri scenario birth {sel("src_foster")} {sel("dad_foster")} stem "0.17"'),
                   (6, f'yukkuri scenario birth {sel("src_refuse")} {sel("dad_refuse")} stem "0.17"'),
                   (7, f'yukkuri scenario birth {sel("src_owner")} {sel("dad_owner")} stem "0.17"'),
                   (8, f'yukkuri scenario birth {sel("src_alone")} {sel("dad_alone")} stem "0.17"'),
                   (76, f'execute positioned ~-14 ~ ~-14 run tp {sel("src_foster")} ~ ~ ~'),
                   (76, f'execute positioned ~14 ~ ~-14 run tp {sel("src_refuse")} ~ ~ ~'),
                   (76, f'execute positioned ~-14 ~ ~14 run tp {sel("src_owner")} ~ ~ ~'),
                   (76, f'execute positioned ~14 ~ ~14 run tp {sel("src_alone")} ~ ~ ~'),
                   (78, f'execute at {sel("src_foster")} run yukkuri scenario tool_click {sel("src_foster")} bottle_stem orange_juice'),
                   (79, f'execute at {sel("src_refuse")} run yukkuri scenario tool_click {sel("src_refuse")} bottle_stem water'),
                   (80, f'execute at {sel("src_refuse")} run yukkuri scenario stem_supply_near sugar 10'),
                   (81, f'execute at {sel("src_owner")} run yukkuri scenario tool_click {sel("src_owner")} bottle_stem orange_juice'),
                   (82, f'execute at {sel("src_alone")} run yukkuri scenario tool_click {sel("src_alone")} bottle_stem orange_juice'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("src_foster")} ~-1 ~ ~-1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("dad_foster")} ~1 ~ ~-1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("src_refuse")} ~-1 ~ ~1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("dad_refuse")} ~1 ~ ~1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("src_owner")} ~0 ~ ~-1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("dad_owner")} ~0 ~ ~1'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("src_alone")} ~-1 ~ ~0'),
                   (84, f'execute positioned ~0 ~ ~0 run tp {sel("dad_alone")} ~1 ~ ~0'),
                   (86, 'execute positioned ~-14 ~ ~17 run yukkuri scenario tool_operator move'),
                   (640, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[
                   r'\[family\][^\n]*stem cut [^\n]*bottled=true juice=1\b',
                   r'\[family\][^\n]*stem culture birth [^\n]*culture=orange_juice\b',
                   r'\[family\][^\n]*stem culture birth [^\n]*culture=sugar_water\b',
                   r'\[family\][^\n]*stem birth choice outcome=foster [^\n]*identity=pet\b',
                   r'\[family\][^\n]*stem birth choice outcome=stray_refused [^\n]*identity=stray\b',
                   r'\[family\][^\n]*stem birth choice outcome=player_owner [^\n]*identity=pet\b',
                   r'\[family\][^\n]*stem birth choice outcome=stray_alone [^\n]*identity=stray\b',
               ],
               forbid=[r'\[body\][^\n]* invariant\b']))


_TC_NAMES = ('stalk_only', 'belly_only', 'both_cut', 'dad_stalk', 'dad_belly', 'dad_both', 'alice')
_TC_IDS = {name: uid('two_cuts', name) for name in _TC_NAMES}
_TC_TXT = {name: _uuid_text('two_cuts', name) for name in _TC_NAMES}


def _verify_two_cuts(window):
    so, bo, bc = (_TC_TXT[n] for n in ('stalk_only', 'belly_only', 'both_cut'))
    if not re.search(rf'\[family\][^\n]*uuid={so} [^\n]*sterilized way=stalk stalkCut=true bellyCut=false fullySterile=false\b', window):
        return 'stalk_only must have only stalk cut from forehead'
    if not re.search(rf'\[family\][^\n]*uuid={bo} [^\n]*sterilized way=belly stalkCut=false bellyCut=true fullySterile=false\b', window):
        return 'belly_only must have only belly cut from birth opening'
    if not re.search(rf'\[family\][^\n]*uuid={bc} [^\n]*sterilized way=stalk stalkCut=true bellyCut=false fullySterile=false\b', window):
        return 'both_cut first cut must sever stalk only'
    if not re.search(rf'\[family\][^\n]*uuid={bc} [^\n]*sterilized way=belly stalkCut=true bellyCut=true fullySterile=true\b', window):
        return 'both_cut second cut must sever belly and reach fullySterile=true'
    if len(re.findall(r'\[scenario\][^\n]*refused prefix=接生场景 reason=真实受孕条件未满足：cannot_conceive', window)) < 2:
        return 'stalk_only (STEM) and belly_only (LIVE) must both refuse with cannot_conceive'
    if not re.search(rf'\[family\][^\n]*uuid={so} [^\n]*conceived [^\n]*kind=LIVE\b', window):
        return 'stalk_only must still conceive LIVE through belly'
    if not re.search(rf'\[family\][^\n]*uuid={bo} [^\n]*conceived [^\n]*kind=STEM\b', window):
        return 'belly_only must still conceive STEM through stalk'
    if not re.search(rf'\[family\][^\n]*uuid={bc} [^\n]*stem delivery complete\b', window):
        return 'both_cut running STEM brood before the cut must still complete'
    refusals = re.findall(rf'\[interaction\][^\n]*uuid={so} [^\n]*interaction refused; [^\n]*action=sterilize_stalk reason=condition\b', window)
    if len(refusals) < 2:
        return f'expected both unstimulated and rear sterilize_stalk refusals on stalk_only, saw {len(refusals)}'
    if re.search(rf'\[family\][^\n]*uuid={so} [^\n]*aftermath reserved\b', window):
        return 'stalk_only must refuse forced aftermath STEM conception'
    return None


add('two_cuts', 'meadow', '两种去势：额头剪茎根与腹部剪产口各自永久断一种', '两种去势与瞄准提示',
    '左（stalk_only）：先验证未振动与从背面剪都被拒，再振动后对准额头剪茎根，永久断茎生（连爱丽丝强迫茎生也拒），橙汁愈合后胎生照常；'
    '中（belly_only）：振动后对准腹部产口剪断，永久断胎生，橙汁愈合后茎生照常；'
    '右（both_cut）：先怀上一根茎再剪茎根（已有胎次继续完成），再振动剪产口，两处都断后不能再振动或受孕。',
    '持剪刀分别瞄准额头与腹部下方观察 HUD 提示，右键打开菜单确认只列出当前瞄准处', [
        box(-6, 0, -2, 6, 0, -2, 'minecraft:oak_fence'),
        box(-6, 0, 5, 6, 0, 5, 'minecraft:oak_fence'),
        box(-6, 0, -2, -6, 0, 5, 'minecraft:oak_fence'),
        box(6, 0, -2, 6, 0, 5, 'minecraft:oak_fence'),
        *large_nest(-4, 0, 'mcyukkuri:large_wild_nest'),
        *large_nest(0, 0, 'mcyukkuri:large_wild_nest'),
        *large_nest(4, 0, 'mcyukkuri:large_wild_nest'),
        yk('reimu', -4, 2, 'stalk_only', uuid=_TC_IDS['stalk_only'], yaw=0, lead=True, label='只断茎生·灵梦', **pair_ready()),
        yk('marisa', -5, 2, 'dad_stalk', uuid=_TC_IDS['dad_stalk'], yaw=0, **pair_ready()),
        yk('reimu', 0, 2, 'belly_only', uuid=_TC_IDS['belly_only'], yaw=0, label='只断胎生·灵梦', **pair_ready()),
        yk('marisa', -1, 2, 'dad_belly', uuid=_TC_IDS['dad_belly'], yaw=0, **pair_ready()),
        yk('reimu', 4, 2, 'both_cut', uuid=_TC_IDS['both_cut'], yaw=0, label='双断·灵梦', **pair_ready()),
        yk('marisa', 3, 2, 'dad_both', uuid=_TC_IDS['dad_both'], yaw=0, **pair_ready()),
        yk('alice', -4, 4, 'alice', uuid=_TC_IDS['alice'], yaw=0, nutrition=100, energy=90),
    ], env=DAY, vantage=(0, 9, 180, 14),
    at_spawn=[
        home('stalk_only', -4, 0), home('dad_stalk', -4, 0),
        home('belly_only', 0, 0), home('dad_belly', 0, 0),
        home('both_cut', 4, 0), home('dad_both', 4, 0),
    ],
    capture=dict(shots=(1, 210, 260, 690), observe=False,
                 views={'stalk_only': dict(follow=f'@e[tag={tag("stalk_only")},limit=1]', offset=(0.0, 0.7, 1.8),
                                           criteria='持剪刀瞄准额头显示额头茎根提示、瞄准腹部显示产口提示；档案与望远镜写明断了哪一种')}),
    reads=[('读只断茎生', f'yukkuri status {sel("stalk_only")} raw'),
           ('读只断胎生', f'yukkuri status {sel("belly_only")} raw'),
           ('读双断', f'yukkuri status {sel("both_cut")} raw')],
    smoke=dict(ticks=940, verify=_verify_two_cuts,
               commands=[
                   (1, 'execute positioned ~0 ~0 ~3.5 run yukkuri scenario tool_operator enter'),
                   (2, 'yukkuri scenario tool_operator mode creative'),
                   (10, f'yukkuri scenario birth {sel("both_cut")} {sel("dad_both")} stem "0.18"'),
                   (15, f'execute at {sel("stalk_only")} rotated ~ 0 positioned ^ ^ ^1.2 run yukkuri scenario tool_click {sel("stalk_only")} sterilize_stalk'),
                   (20, f'execute at {sel("stalk_only")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_click {sel("stalk_only")} vibrate'),
                   (142, f'execute at {sel("stalk_only")} rotated ~ 0 positioned ^ ^ ^-1.6 run yukkuri scenario tool_click {sel("stalk_only")} sterilize_stalk'),
                   (145, f'execute at {sel("stalk_only")} rotated ~ 0 positioned ^ ^ ^1.2 run yukkuri scenario tool_click {sel("stalk_only")} sterilize_stalk'),
                   (155, f'yukkuri scenario care_click {sel("stalk_only")} profile'),
                   (240, f'execute at {sel("belly_only")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_click {sel("belly_only")} vibrate'),
                   (362, f'execute at {sel("belly_only")} rotated ~ 0 positioned ^ ^ ^1.2 run yukkuri scenario tool_click {sel("belly_only")} sterilize_belly'),
                   (372, f'yukkuri scenario care_click {sel("belly_only")} profile'),
                   (380, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_click {sel("both_cut")} vibrate'),
                   (502, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^1.2 run yukkuri scenario tool_click {sel("both_cut")} sterilize_stalk'),
                   (505, 'yukkuri scenario tool_operator leave'),
                   (510, f'yukkuri scenario care_click {sel("stalk_only")} orange_juice'),
                   (515, f'yukkuri scenario care_click {sel("belly_only")} orange_juice'),
                   (520, f'yukkuri scenario care_click {sel("both_cut")} orange_juice'),
                   (540, f'yukkuri scenario birth {sel("stalk_only")} {sel("dad_stalk")} stem "0.18"'),
                   (545, f'yukkuri scenario aftermath {sel("stalk_only")} {sel("alice")} 1'),
                   (550, f'yukkuri scenario birth {sel("stalk_only")} {sel("dad_stalk")} natural'),
                   (555, f'yukkuri scenario birth {sel("belly_only")} {sel("dad_belly")} natural'),
                   (560, f'yukkuri scenario birth {sel("belly_only")} {sel("dad_belly")} stem "0.18"'),
                   (565, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_operator enter'),
                   (566, 'yukkuri scenario tool_operator mode creative'),
                   (570, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_click {sel("both_cut")} vibrate'),
                   (692, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^1.2 run yukkuri scenario tool_click {sel("both_cut")} sterilize_belly'),
                   (705, f'execute at {sel("both_cut")} rotated ~ 0 positioned ^ ^ ^0.8 run yukkuri scenario tool_click {sel("both_cut")} vibrate'),
                   (710, f'yukkuri scenario birth {sel("both_cut")} {sel("dad_both")} natural'),
                   (715, 'yukkuri scenario tool_operator leave'),
               ],
               expect=[
                   rf'\[family\][^\n]*uuid={_TC_TXT["stalk_only"]} [^\n]*sterilized way=stalk stalkCut=true bellyCut=false fullySterile=false\b',
                   rf'\[family\][^\n]*uuid={_TC_TXT["belly_only"]} [^\n]*sterilized way=belly stalkCut=false bellyCut=true fullySterile=false\b',
                   rf'\[family\][^\n]*uuid={_TC_TXT["both_cut"]} [^\n]*sterilized way=belly stalkCut=true bellyCut=true fullySterile=true\b',
                   rf'\[family\][^\n]*uuid={_TC_TXT["both_cut"]} [^\n]*stem delivery complete\b',
               ],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled']))
