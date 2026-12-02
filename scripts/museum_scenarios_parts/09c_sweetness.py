# The sweetness of the filling (field `body`, scenes BD-26..30; docs/features/behavior-and-mind.md#情绪链): one mind, perceived shocks, habituation,
# hope, dilution at the meal and the snapshot that freezes it. The operator is the scenario player (`tool_operator`); a blow here is the mind side
# of a strike without the damage (`yukkuri scenario blow`), because three minutes of real strikes would kill the subject. Rubs, taunts, the hat
# taken and given back and the basket are the real actions.
_SWEET_OPERATOR = 'yukkuri scenario tool_operator enter'
_SWEET_SHOCK = (r'\[mind\][^\n]* uuid=%s t=(\d+) [^\n]*? shock ch=(\w+) mag=([\d.]+) felt=([\d.]+) h=([\d.]+) f=([\d.]+) hope=([\d.]+) '
                r'sweet \+([\d.]+) -> ([\d.]+)')


def _sweet_shocks(window, who):
    """Every logged shock of one body: (tick, channel, magnitude, felt, h, f, hope used, gain, sweetness after)."""
    return [(int(m[1]), m[2], float(m[3]), float(m[4]), float(m[5]), float(m[6]), float(m[7]), float(m[8]), float(m[9]))
            for m in re.finditer(_SWEET_SHOCK % who, window)]


def _sweet_read(sel_name):
    """Readout of the saved sweetness of one body (``data get`` prints ``... has the following entity data: 50.0f``)."""
    return f'data get entity {sel(sel_name)} YukkuriMind.Sweetness'


def _sweet_of(readout, index):
    values = re.findall(r'entity data: ([\d.]+)f', readout)
    return float(values[index]) if index < len(values) else None


# ---- SW-01: the same blow spammed, or varied with a rub and a taunt ---------------------------------------------------------------------------
_SV = {name: uid('sweet_vary', name) for name in ('spam', 'vary')}
_SV_LOG = {name: _uuid_text('sweet_vary', name) for name in _SV}
_SV_FIRST, _SV_ACTS = 120, 60
_sv_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("spam")} watch'), (4, f'yukkuri scenario owner_at {sel("vary")} watch')]
_sv_commands += [(_SV_FIRST + 60 * i, f'yukkuri scenario blow {sel("spam")} 10') for i in range(_SV_ACTS)]
for _i in range(15):
    _t = _SV_FIRST + 240 * _i
    if _i % 3 == 0:
        _sv_commands.append((_t, f'yukkuri scenario care_click {sel("vary")} rub'))
    elif _i % 3 == 1:
        _sv_commands.append((_t, f'yukkuri scenario blow {sel("vary")} 10'))
    else:
        _sv_commands += [(_t, f'yukkuri scenario owner_at {sel("vary")} watch'), (_t + 4, f'yukkuri scenario care_click {sel("vary")} dislike')]
_sv_commands.sort(key=lambda command: command[0])


def _verify_sweet_vary(window):
    spam, vary = _sweet_shocks(window, _SV_LOG['spam']), _sweet_shocks(window, _SV_LOG['vary'])
    if len(spam) < _SV_ACTS - 3:
        return f'The spammed juvenile felt only {len(spam)} of {_SV_ACTS} blows'
    first = spam[0]
    if first[1] != 'PAIN' or first[7] != 0 or first[3] != first[2]:
        return f'The first blow on a calm body must be felt in full and deposit nothing: {first}'
    # C2: after the first minute the spam is felt at no more than one magnitude per 30 s, and one blow at 15 % or less.
    t0 = spam[0][0]
    for start in range(t0 + 1200, t0 + 3600, 600):
        felt = sum(row[3] for row in spam if start <= row[0] < start + 600)
        if felt > first[2]:
            return f'The spam is felt at {felt:.2f} per 30 s from tick {start}, over one magnitude ({first[2]})'
    late = [row for row in spam if row[0] >= t0 + 1200]
    if any(row[3] > .15 * first[2] for row in late):
        return f'A spammed blow after the first minute is still felt at {max(row[3] for row in late):.2f} of {first[2]}'
    channels = {row[1] for row in vary}
    if not {'PAIN', 'HUMILIATION'} <= channels:
        return f'The varied operator must land both a blow and a taunt: {channels}'
    # C4: a blow right after a rub is the betrayal (hope used, up to double); a shock after it is plain again.
    betrayed = [i for i, row in enumerate(vary) if row[6] > 0]
    if not betrayed:
        return 'No shock of the varied juvenile used any hope: the rub raised none'
    if any(row[6] > 1 for row in vary) or any(vary[i + 1][6] > 0 for i in betrayed if vary[i][1] == 'PAIN' and i + 1 < len(vary) and vary[i + 1][1] == 'HUMILIATION'):
        return 'Hope above 1, or the taunt after the betrayal still found hope that was used up'
    return None


def _verify_sweet_vary_readout(readout):
    spam, vary = _sweet_of(readout, 0), _sweet_of(readout, 1)
    if spam is None or vary is None:
        return f'No sweetness in the readout: {readout[:300]}'
    if not vary >= 20:
        return f'The varied juvenile must reach 甜化 (sweetness >= 20) in 3 minutes: {vary}'
    if not spam < 20:
        return f'The spammed juvenile must stay under 20: {spam}'
    return None


add('sweet_vary', 'body', '甜度：连打一种不如换着来', '甜度：连打一种不如换着来',
    '两只一样的子油并排，都不安但还平静（mood.unease 22）。左边的被每 3 秒打一下，右边的每 12 秒依次被摸、被打、被说「讨厌」，共 3 分钟。'
    '「打」只给心里那一下（不扣血，否则子油撑不过三分钟）；摸和「讨厌」是真实操作。看头顶外的 spyglass 或读数：左边越挨越没感觉，右边每一下都新鲜，甜度到 20 以上，'
    '左边仍在 20 以下。日志 [mind] shock 每行给出 felt、h、f、hope 和甜度增量。',
    '约 3 分钟', [
        yk('reimu', -6, 0, 'spam', stage='child', label='每 3 秒打', uuid=_SV['spam'], lead=True),
        yk('reimu', 6, 0, 'vary', stage='child', label='摸·打·说讨厌', uuid=_SV['vary']),
        set_status('spam', 'mood.unease', 22), set_status('vary', 'mood.unease', 22)],
    env=DAY, vantage=(0, 12), note=NEW,
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('spam', '连打的'), ('vary', '换着来的'))],
    smoke=dict(ticks=_SV_FIRST + 240 * 15 + 60, commands=_sv_commands,
               readout=[_sweet_read('spam'), _sweet_read('vary')],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[mind\][^\n]* non-yukkuri onset'],
               expect=[rf'\[mind\][^\n]* uuid={_SV_LOG["spam"]} [^\n]*? shock ch=PAIN ', rf'\[mind\][^\n]* uuid={_SV_LOG["vary"]} [^\n]*? shock ch=HUMILIATION ',
                       rf'\[interaction\][^\n]*care result; actor=\S+ action=RUB success=true',
                       rf'\[interaction\][^\n]*care result; actor=\S+ action=DISLIKE success=true'],
               verify=_verify_sweet_vary, verify_readout=_verify_sweet_vary_readout))


# ---- SW-01b: the hat taken and given back every 10 s ---------------------------------------------------------------------------------------
_SH = uid('sweet_hatloop', 'pet')
_SH_LOG = _uuid_text('sweet_hatloop', 'pet')
_SH_FIRST, _SH_CYCLES = 120, 18
_sh_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("pet")} watch')]
for _i in range(_SH_CYCLES):
    _t = _SH_FIRST + 200 * _i
    _sh_commands += [(_t, f'yukkuri scenario owner_at {sel("pet")} watch'), (_t + 4, f'yukkuri scenario care_click {sel("pet")} take_accessory'),
                     (_t + 100, f'yukkuri scenario owner_at {sel("pet")} watch'), (_t + 104, f'yukkuri scenario care_click {sel("pet")} return_accessory')]


def _verify_sweet_hatloop(window):
    shocks = [row for row in _sweet_shocks(window, _SH_LOG) if row[1] == 'LOSS']
    taken = len(re.findall(rf'\[headwear\][^\n]* uuid={_SH_LOG} [^\n]* taken player=', window))
    given = len(re.findall(rf'\[headwear\][^\n]* uuid={_SH_LOG} [^\n]* (?:returned|received loose accessory) ', window))
    if taken < _SH_CYCLES - 2 or given < _SH_CYCLES - 2:
        return f'The loop must run: hat taken {taken}, given back {given} of {_SH_CYCLES}'
    if len(shocks) < _SH_CYCLES - 2:
        return f'Every taking is a loss shock: {len(shocks)} of {_SH_CYCLES}'
    if shocks[-1][0] - shocks[0][0] < 3000:
        return f'The loop must last three minutes: {shocks[-1][0] - shocks[0][0]} ticks'
    top = max(row[8] for row in shocks)
    if top >= 55:
        return f'浓甜 (55) reached inside three minutes of the hat loop: {top}'
    return None


add('sweet_hatloop', 'body', '甜度：拿走头饰再还回去，三分钟甜不到浓甜', '甜度：拿走头饰再还回去，三分钟甜不到浓甜',
    '一只有些不安（mood.unease 50）的子油，你每 10 秒取下它的头饰、5 秒后再还给它，共 3 分钟。取走是「丢失」冲击，还回去是大大的松口气（希望），'
    '紧接着再取走就是被辜负，会感觉得更重；但同一件事一再发生，感觉会钝，一分钟内能攒的甜度也有上限。日志 [mind] shock ch=LOSS 逐次给出，3 分钟内甜度应当没到 55。',
    '约 3 分钟', [
        yk('reimu', 0, 0, 'pet', stage='child', label='取走·还回', uuid=_SH, lead=True),
        set_status('pet', 'mood.unease', 50)],
    env=DAY, vantage=(0, 8), note=NEW, reads=[('读子油', f'yukkuri status {sel("pet")} raw')],
    smoke=dict(ticks=_SH_FIRST + 200 * _SH_CYCLES + 60, commands=sorted(_sh_commands, key=lambda command: command[0]),
               readout=[f'yukkuri status {sel("pet")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[mind\][^\n]* non-yukkuri onset'],
               expect=[rf'\[mind\][^\n]* uuid={_SH_LOG} [^\n]*? shock ch=LOSS '],
               verify=_verify_sweet_hatloop))


# ---- SW-03: an adult at 60 eats; a drink does not dilute ---------------------------------------------------------------------------------------
_SD = {name: uid('sweet_dilute', name) for name in ('eater', 'fader')}
_SD_LOG = {name: _uuid_text('sweet_dilute', name) for name in _SD}
# The eater is the operator's pet (it eats the apples where they lie); a pet takes a dose only from its owner's hand.
_sd_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("eater")} watch'), (3290, set_status('eater', 'needs.dryness', 60)),
                (3304, f'yukkuri scenario care_click {sel("eater")} owner_yogurt_drink'), (3320, f'yukkuri scenario care_click {sel("eater")} owner_yogurt_drink')]


def _verify_sweet_dilute(window):
    eater = _SD_LOG['eater']
    dilutes = [(int(m[1]), float(m[2]), float(m[3]), float(m[4])) for m in re.finditer(
        rf'\[mind\][^\n]* uuid={eater} t=(\d+) [^\n]*? dilute gain=([\d.]+) sweet ([\d.]+) -> ([\d.]+)', window)]
    meals = [int(m[1]) for m in re.finditer(rf'\[meal\][^\n]* uuid={eater} t=(\d+) [^\n]*swallowed item=minecraft:apple ', window)]
    if len(dilutes) < 2:
        return f'At least two apples must dilute: {len(dilutes)} dilute lines'
    if len(dilutes) != len(meals):
        return f'One dilution per swallowed apple: {len(dilutes)} dilute lines for {len(meals)} meals'
    first = dilutes[0]
    if not 59.7 <= first[2] <= 60.0:
        return f'The sweetness must still be about 60 at the first meal (a calm body fades 0.2 a minute): {first}'
    for before, after in zip(dilutes, dilutes[1:]):
        fade = .2 * (after[0] - before[0]) / 1200 + .06   # only the 0.2 a minute calm fade may lie between two meals
        if not 0 <= before[3] - after[2] <= fade or not after[3] < after[2]:
            return f'Each meal dilutes from where the last left it: {before} then {after}'
    for row in dilutes:
        # Sweetness.diluted: sweetness * (1 - clamp(gain / (40 * capacity^0.7), 0, .4)); an adult reimu has capacity 6 portions.
        want = 1 - min(.4, row[1] / (40 * 6 ** .7))
        if abs(row[3] / row[2] - want) > .01:
            return f'A meal of {row[1]} nutrition must leave {want:.3f} of the sweetness: {row}'
    drink = re.search(rf'\[meal\][^\n]* uuid={eater} t=(\d+) [^\n]*oral dose resolved item=mcyukkuri:yogurt_drink ', window)
    if not drink:
        return 'The juice drink was never swallowed'
    if any(row[0] >= int(drink[1]) - 5 for row in dilutes):
        return f'A drink diluted: {[row for row in dilutes if row[0] >= int(drink[1]) - 5]}'
    return None


def _verify_sweet_dilute_readout(readout):
    fader = _sweet_of(readout, 1)
    if fader is None or not 59.0 < fader < 59.8:
        return f'A calm body that eats nothing fades 0.2 a minute, not a point a minute: {fader}'
    return None


add('sweet_dilute', 'body', '甜度：吃饭冲淡，喝饮料不冲淡', '甜度：吃饭冲淡，喝饮料不冲淡',
    '两只甜度 60 的成年灵梦，都很平静。左边的营养 0，周围的苹果逐个吃：每吃一个，甜度按吃下的营养比例降下去（日志 [mind] dilute），吃几个看它的胃口，每一餐剩下的比例都按吃下的营养算；'
    '之后它渴了，你喂它酸奶饮料，喝饮料不冲淡。右边的什么也不吃，只每分钟慢慢褪 0.2。',
    '约 2 分钟', [
        yk('reimu', -4, 0, 'eater', label='吃苹果', uuid=_SD['eater'], nutrition=0, lead=True),
        *[item('minecraft:apple', 1, -9 + 2 * i, 4, 'food') for i in range(6)],
        # Four glass walls only: a filled outline would also lay its floor and roof through the fader.
        box(4, 0, -2, 8, 1, -2, 'minecraft:glass'), box(4, 0, 2, 8, 1, 2, 'minecraft:glass'),
        box(4, 0, -1, 4, 1, 1, 'minecraft:glass'), box(8, 0, -1, 8, 1, 1, 'minecraft:glass'),
        yk('reimu', 6, 0, 'fader', label='不吃（玻璃里）', uuid=_SD['fader'], nutrition=100),
        set_status('eater', 'mood.sweetness', 60), set_status('fader', 'mood.sweetness', 60),
        set_status('eater', 'mood.unease', 15), set_status('fader', 'mood.unease', 15)],
    env=DAY, vantage=(0, 10), note=NEW, give=['mcyukkuri:yogurt_drink 4'],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('eater', '吃的'), ('fader', '不吃的'))],
    smoke=dict(ticks=3500, commands=_sd_commands,
               readout=[_sweet_read('eater'), _sweet_read('fader')],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[mind\][^\n]* uuid={_SD_LOG["eater"]} [^\n]*? dilute gain='],
               verify=_verify_sweet_dilute, verify_readout=_verify_sweet_dilute_readout))


# ---- SW-03b: asleep, only pain lands --------------------------------------------------------------------------------------------------------------
_SS = uid('sweet_sleep', 'sleeper')
_SS_LOG = _uuid_text('sweet_sleep', 'sleeper')
_SS_INSULT, _SS_STRIKE = 300, 500
_ss_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("sleeper")} watch'),
                (_SS_INSULT - 6, f'yukkuri scenario owner_at {sel("sleeper")} watch'), (_SS_INSULT, f'yukkuri scenario care_click {sel("sleeper")} dislike'),
                (_SS_STRIKE, f'damage {sel("sleeper")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]')]


def _verify_sweet_sleep(window):
    shocks = _sweet_shocks(window, _SS_LOG)
    if any(row[1] == 'HUMILIATION' for row in shocks):
        return 'A sleeping body felt a word'
    pain = [row for row in shocks if row[1] == 'PAIN']
    if not pain:
        return 'The blow on the sleeper was not felt'
    if not re.search(rf'\[interaction\][^\n]*care result; actor=\S+ action=DISLIKE success=true', window):
        return 'The insult was never said'
    if not pain[0][7] > 0:
        return f'The uneasy sleeper deposited nothing for its pain: {pain[0]}'
    if not re.search(rf'\[status\][^\n]* uuid={_SS_LOG} t=\d+ [^\n]*needs.sleeping: true -> false', window):
        return 'The blow did not wake the sleeper'
    return None


def _verify_sweet_sleep_readout(readout):
    sleeping = re.findall(r'sleeping:(\d)b', readout)
    if sleeping[:1] != ['1']:
        return f'The subject was not asleep at the first reading: {sleeping}'
    return None


add('sweet_sleep', 'body', '甜度：睡着时说话没反应，挨打才有', '甜度：睡着时说话没反应，挨打才有',
    '一只很累、睡着的子油，不安 50。先对它说「讨厌」：睡着没听到，不会有冲击（日志里没有 shock ch=HUMILIATION）；再打它一下：疼是会传到睡着的身上的（shock ch=PAIN），并把它打醒。',
    '约 40 秒', [
        yk('reimu', 0, 0, 'sleeper', stage='child', label='睡着的', uuid=_SS, energy=0, rest_wait=0, lead=True),
        set_status('sleeper', 'mood.unease', 50)],
    env={'time': 'night'}, vantage=(0, 6), note=NEW, reads=[('读睡着的', f'yukkuri status {sel("sleeper")} raw')],
    smoke=dict(ticks=_SS_STRIKE + 200, commands=_ss_commands, readout_at=(100,),
               readout=[f'yukkuri status {sel("sleeper")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[mind\][^\n]* uuid={_SS_LOG} [^\n]*? shock ch=PAIN '],
               verify=_verify_sweet_sleep, verify_readout=_verify_sweet_sleep_readout))


# ---- SW-14: the basket holds the sweetness still --------------------------------------------------------------------------------------------------------------------------
_SF = uid('sweet_freeze', 'captive')
_SF_LOG = _uuid_text('sweet_freeze', 'captive')


def _verify_sweet_freeze_readout(readout):
    before, after = _sweet_of(readout, 0), _sweet_of(readout, 1)
    if before is None or after is None:
        return f'Two sweetness readings needed: {readout[:300]}'
    if not before == after == 50.0:
        return f'Sweetness must be 50.0 before the basket and after the release: {before} then {after}'
    return None


def _verify_sweet_freeze(window):
    captured = re.search(rf'\[carrier\][^\n]* action=capture result=committed target={_SF_LOG} ', window)
    released = re.search(rf'\[transport\][^\n]* uuid={_SF_LOG} [^\n]* action=release result=committed ', window)
    if not (captured and released and captured.start() < released.start()):
        return f'The body must be captured, then released: captured={bool(captured)} released={bool(released)}'
    if re.search(rf'\[mind\][^\n]* uuid={_SF_LOG} [^\n]*? (?:shock|dilute) ', window):
        return 'The frozen body was shocked or fed'
    return None


add('sweet_freeze', 'body', '甜度：装进篮子，放出来甜度不变', '甜度：装进篮子，放出来甜度不变',
    '一只被喷雾睡着的子油（甜度 50，不安 40）。篮子端起它、放在篮里等 20 秒，再放回草地：存档快照里它的甜度不变，放出后仍是 50.0。',
    '约 30 秒', [
        yk('reimu', 0, 0, 'captive', stage='child', label='篮中', uuid=_SF, lead=True),
        set_status('captive', 'mood.sweetness', 50), set_status('captive', 'mood.unease', 40)],
    env=DAY, vantage=(0, 8), note=NEW, give=['mcyukkuri:yukkuri_carrier', 'mcyukkuri:sleep_spray 2'],
    reads=[('读子油', f'yukkuri status {sel("captive")} raw')],
    smoke=dict(ticks=1100, readout_at=(20,), readout=[_sweet_read('captive')],
               commands=[(110, 'yukkuri scenario basket plain'), (115, f'yukkuri scenario basket spray {sel("captive")}'),
                         (320, f'yukkuri scenario basket capture {sel("captive")}'),
                         (800, 'yukkuri scenario basket release ~0 ~-1 ~5')],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[carrier\][^\n]* action=capture result=committed target={_SF_LOG} '],
               verify=_verify_sweet_freeze, verify_readout=_verify_sweet_freeze_readout))
