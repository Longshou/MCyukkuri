# The sweetness of the filling (field `body`, scenes BD-29..34 (BD-31 is stench_niche); docs/features/behavior-and-mind.md#情绪链): sweetness rises only in distress,
# by how deep (`[mind] sweet` minute lines), falls only by the comfort a calm body feels (the same minute line, and `[mind] sweet relief` for a
# one-off comfort), and each body breaks at its own point B = 88 + 8 x self-control / 100. A perceived shock only moves unease (`[mind] shock`).
# The operator is the scenario player (`tool_operator`); rubs and the hat taken and given back are the real actions.
_SWEET_OPERATOR = 'yukkuri scenario tool_operator enter'
_SWEET_SHOCK = r'\[mind\][^\n]* uuid=%s t=(\d+) [^\n]*? shock ch=(\w+) mag=([\d.]+) felt=([\d.]+) h=([\d.]+) f=([\d.]+) hope=([\d.]+) unease=([\d.]+)'
_SWEET_MINUTE = (r'\[mind\][^\n]* uuid=%s t=(\d+) [^\n]*? sweet gain=([\d.]+) steady=([\d.]+) relief=([\d.]+) unease=([\d.]+) B=([\d.]+) '
                 r'sweetness=([\d.]+)')
_SWEET_RELIEF = r'\[mind\][^\n]* uuid=%s t=(\d+) [^\n]*? sweet relief cause=(\S+) relief=([\d.]+) fall=([\d.]+) unease=([\d.]+) sweetness=([\d.]+)'


def _sweet_shocks(window, who):
    """Every logged shock of one body: (tick, channel, magnitude, felt, h, f, hope used, unease after)."""
    return [(int(m[1]), m[2], *(float(v) for v in m.groups()[2:])) for m in re.finditer(_SWEET_SHOCK % who, window)]


def _sweet_minutes(window, who):
    """Every `[mind] sweet` minute line of one body: (tick, gain, steady fall, one-off fall, unease, B, sweetness)."""
    return [(int(m[1]), *(float(v) for v in m.groups()[1:])) for m in re.finditer(_SWEET_MINUTE % who, window)]


def _sweet_reliefs(window, who):
    """Every one-off comfort that took a point or more: (tick, cause, relief, fall, unease, sweetness)."""
    return [(int(m[1]), m[2], *(float(v) for v in m.groups()[2:])) for m in re.finditer(_SWEET_RELIEF % who, window)]


def _sweet_read(sel_name):
    """Readout of the saved sweetness of one body (``data get`` prints ``... has the following entity data: 50.0f``)."""
    return f'data get entity {sel(sel_name)} YukkuriMind.Sweetness'


def _sweet_of(readout, index):
    values = re.findall(r'entity data: ([\d.]+)f', readout)
    return float(values[index]) if index < len(values) else None


def _glass_pen(x):
    """Four glass walls around (x, 0) and nothing else: a filled outline would lay its floor and roof through the body."""
    return [box(x - 2, 0, -2, x + 2, 1, -2, 'minecraft:glass'), box(x - 2, 0, 2, x + 2, 1, 2, 'minecraft:glass'),
            box(x - 2, 0, -1, x - 2, 1, 1, 'minecraft:glass'), box(x + 2, 0, -1, x + 2, 1, 1, 'minecraft:glass')]


# ---- BD-32: only distress sweetens, by its depth; the breaking point is each body's own ---------------------------------------------------------
_SHD = {name: uid('sweet_hold', name) for name in ('sedated', 'hatless', 'calm', 'breaker')}
_SHD_LOG = {name: _uuid_text('sweet_hold', name) for name in _SHD}
_SHD_TICKS = 3600


def _pin(name):
    """The pin tool from the scenario operator, held over the body: the untimed binding that presses on it the whole scene."""
    return f'execute at {sel(name)} positioned ~ ~1 ~ run yukkuri scenario tool_click {sel(name)} pin'


def _verify_sweet_hold(window):
    rows = {name: _sweet_minutes(window, who) for name, who in _SHD_LOG.items()}
    pins = {}
    for name in ('sedated', 'breaker'):
        pin = re.search(rf'\[interaction\][^\n]* uuid={_SHD_LOG[name]} t=(\d+) [^\n]* binding wound; pose=PIN ', window)
        if not pin:
            return f'The {name} body was never pinned'
        pins[name] = int(pin[1])
    sedated = rows['sedated']
    top = [row for row in sedated if row[4] >= row[5]]
    if not top:
        return f'The sedated body never closed a minute at or past its breaking point: {sedated}'
    if not any(7.9 <= row[1] <= 8.05 for row in top):
        return f'At the top a sedated adult sweetens 8 a minute (8 x size 1): {top}'
    for name in ('sedated', 'hatless', 'breaker'):
        if any(row[2] or row[3] for row in rows[name]):
            return f'The {name} body lost sweetness in distress: {rows[name]}'
    hatless = rows['hatless']
    if not hatless:
        return 'The hatless hungry body never sweetened'
    for row in hatless:
        if not (0 < row[1] < 4 and 60 <= row[4] < row[5] - 8):
            return f'The hatless hungry body must sweeten slowly (under 4 a minute) in light distress, off the edge: {row}'
    if rows['calm']:
        return f'The calm body sweetened or fell: {rows["calm"]}'
    onset = re.search(rf'\[mind\][^\n]* uuid={_SHD_LOG["breaker"]} t=(\d+) [^\n]*? non-yukkuri onset unease=([\d.]+) B=([\d.]+) sweetness=([\d.]+)', window)
    if not onset:
        return 'The pinned body with no self-control never broke'
    if float(onset[3]) != 88.0 or float(onset[2]) < 88:
        return f'It must break at its own point 88 (self-control 0), at or past it: unease {onset[2]} B {onset[3]}'
    # Below 88 before the pin, it breaks no sooner than the 1200-tick onset clock after the pin's own fright crosses its point.
    if int(onset[1]) - pins['breaker'] < 1199:
        return f'It broke {int(onset[1]) - pins["breaker"]} ticks after the pin, sooner than a minute at its point allows'
    breaker = rows['breaker']
    if not any(row[1] > 0 and row[0] <= int(onset[1]) for row in breaker):
        return f'The breaker never sweetened before it broke: {breaker}'
    frozen = float(onset[4])
    late = [row for row in breaker if row[0] > int(onset[1])]
    if any(abs(row[6] - frozen) > .011 for row in late):
        return f'Broken at sweetness {frozen}, it must neither rise nor fall after: {late}'
    return None


def _verify_sweet_hold_readout(readout):
    sedated, hatless, calm, breaker = (_sweet_of(readout, i) for i in range(4))
    if None in (sedated, hatless, calm, breaker):
        return f'Four sweetness readings needed: {readout[:400]}'
    if calm != 0:
        return f'The calm body must stay at 0: {calm}'
    if not sedated > breaker > 0 or not sedated > hatless > 0:
        return f'The sedated body at the top must be the sweetest, and the slow and the broken ones above 0: sedated {sedated} hatless {hatless} breaker {breaker}'
    return None


add('sweet_hold', 'body', '甜度：只有苦闷才变甜，越深越快；崩溃点因自制而异', '甜度：苦闷越深越快变甜',
    '四只成年灵梦，甜度都从 0 开始；用望远镜看它们的甜度和不安。最左被钉住、不能动、自制低（崩溃点 88）：不安很快升到 88 以上，'
    '再撑约一分钟就崩成非油症（尖叫乱抖），甜度从那一刻起不再变。左二同样被钉住，但入店时做过非油症预防（镇静）：不安一直顶到 100 也不发病，'
    '甜度按最快的每分钟约 8 涨。右二没有头饰、肚子渐渐饿了，在玻璃围栏里轻度苦闷（不安 62 起慢慢上升）：甜度每分钟只涨 1～3。'
    '最右在玻璃围栏里平静（不安 10）：甜度一直是 0。日志 [mind] sweet 每分钟一行，给出涨了多少、不安和这只的崩溃点 B。',
    '约 3 分钟', [
        yk('reimu', -9, 0, 'breaker', label='钉住·自制低', uuid=_SHD['breaker'], self_control=0, lead=True),
        yk('reimu', -5, 0, 'sedated', label='钉住·已镇静', uuid=_SHD['sedated'], self_control=70),
        *_glass_pen(3),
        # Nutrition 40: hungry (under 25) by mid-scene; it searches the pen once per hunger step and otherwise mopes, far from starving by the end.
        yk('reimu', 3, 0, 'hatless', label='没头饰·渐饿', uuid=_SHD['hatless'], accessory=False, nutrition=40, self_control=70),
        *_glass_pen(9),
        yk('reimu', 9, 0, 'calm', label='平静', uuid=_SHD['calm'], self_control=70),
        set_status('breaker', 'mood.unease', 80), set_status('sedated', 'mood.unease', 85),
        set_status('hatless', 'mood.unease', 62), set_status('calm', 'mood.unease', 10),
        set_status('sedated', 'mood.syndrome_prevention', 1)],
    env=DAY, vantage=(0, 12), note=NEW, give=['minecraft:spyglass'],
    late=[_pin('breaker'), _pin('sedated')],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw')
           for name, label in (('breaker', '自制低的'), ('sedated', '镇静的'), ('hatless', '没头饰的'), ('calm', '平静的'))],
    smoke=dict(ticks=_SHD_TICKS, readout=[_sweet_read(name) for name in ('sedated', 'hatless', 'calm', 'breaker')],
               forbid=[r'\[body\][^\n]* invariant\b',
                       rf'\[mind\][^\n]* uuid=(?:{_SHD_LOG["sedated"]}|{_SHD_LOG["hatless"]}|{_SHD_LOG["calm"]}) [^\n]*? non-yukkuri onset'],
               expect=[rf'\[interaction\][^\n]* uuid={_SHD_LOG["sedated"]} [^\n]* binding wound; pose=PIN ',
                       rf'\[mind\][^\n]* uuid={_SHD_LOG["sedated"]} [^\n]*? sweet gain=',
                       rf'\[mind\][^\n]* uuid={_SHD_LOG["hatless"]} [^\n]*? sweet gain=',
                       rf'\[mind\][^\n]* uuid={_SHD_LOG["breaker"]} [^\n]*? non-yukkuri onset '],
               verify=_verify_sweet_hold, verify_readout=_verify_sweet_hold_readout))


# ---- BD-33: a calm body loses sweetness only by the comfort it feels ---------------------------------------------------------------------------------
_SC = {name: uid('sweet_calm', name) for name in ('rubbed', 'hat', 'boxed')}
_SC_LOG = {name: _uuid_text('sweet_calm', name) for name in _SC}
# A rub holds its pose 40 ticks and the next one waits out the 20-tick contact pause; every 80 ticks lands each rub.
_SC_RUBS = range(100, 1900, 80)
_SC_TAKE, _SC_RETURN, _SC_TICKS = 2000, 2100, 2500
_sc_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("rubbed")} watch')]
_sc_commands += [(t, f'yukkuri scenario care_click {sel("rubbed")} rub') for t in _SC_RUBS]
_sc_commands += [(_SC_TAKE - 6, f'yukkuri scenario owner_at {sel("hat")} watch'), (_SC_TAKE, f'yukkuri scenario care_click {sel("hat")} take_accessory'),
                 (_SC_RETURN - 6, f'yukkuri scenario owner_at {sel("hat")} watch'), (_SC_RETURN, f'yukkuri scenario care_click {sel("hat")} return_accessory'),
                 (_SC_TICKS - 20, 'yukkuri scenario tool_operator leave')]


def _verify_sweet_calm(window):
    rubbed = _sweet_minutes(window, _SC_LOG['rubbed'])
    rubs = len(re.findall(rf'\[interaction\][^\n]*care result; actor=\S+ action=RUB success=true', window))
    if rubs < len(_SC_RUBS) // 2:
        return f'Only {rubs} of {len(_SC_RUBS)} rubs landed'
    if not any(row[2] > 0 and row[1] == 0 and row[4] < 35 for row in rubbed):
        return f'The rubbed child, calm, must lose sweetness to the steady comfort of the hand: {rubbed}'
    if any(row[1] > 0 for row in rubbed):
        return f'A calm body sweetened: {rubbed}'
    hat = _sweet_reliefs(window, _SC_LOG['hat'])
    returned = [row for row in hat if row[1] == 'returned_accessory']
    if not returned or not 6.9 <= returned[0][3] <= 7.1:
        return f'The hat given back must take 7 (0.35 x 20) in one step: {hat}'
    loss = [row for row in _sweet_shocks(window, _SC_LOG['hat']) if row[1] == 'LOSS']
    if not loss or loss[0][0] > returned[0][0]:
        return 'The hat was never felt as taken before it came back'
    if _sweet_minutes(window, _SC_LOG['boxed']) or _sweet_reliefs(window, _SC_LOG['boxed']):
        return 'The child alone in the empty glass box lost or gained sweetness'
    return None


def _verify_sweet_calm_readout(readout):
    first, _, last = readout.partition('MCYSMOKE_READOUT')[2].partition('MCYSMOKE_READOUT')
    if re.findall(r'sleeping:(\d)b', first)[:1] != ['1']:
        return f'The boxed child was not asleep at the first reading: {first[:300]}'
    rubbed, hat, boxed = (_sweet_of(last, i) for i in range(3))
    if None in (rubbed, hat, boxed):
        return f'Three sweetness readings needed at the end: {last[:300]}'
    if not rubbed < 58:
        return f'Two minutes of rubbing must take more than 2 from 60: {rubbed}'
    # 7 for the hat; a calm child that wanders home (at home -1 a minute) may lose a few tenths more.
    if not 52 <= hat <= 53.5:
        return f'The hat given back takes 7 from 60: {hat}'
    if boxed != 60.0:
        return f'Dozing and sitting alone in an empty box is no comfort: {boxed}'
    return None


add('sweet_calm', 'body', '甜度：平静时只随舒心回落，空笼里呆着不降', '甜度：平静时随舒心回落',
    '三只子油，甜度都是 60、都很平静（不安 10）；用望远镜看甜度。右边和中间两只是你家的。右边的：你一直摸它，每被摸一下甜度就降一点，摸着的时候也在慢慢降。'
    '中间的：你取下它的头饰，过 5 秒还给它，还回去那一下甜度一次降约 7。左边的在空玻璃围栏里独自打个盹、醒来呆坐（它不黏人，也不闷得慌，不会自己找乐子）：没有谁安抚它，甜度一直是 60。'
    '日志 [mind] sweet 每分钟一行（steady 是持续的舒心降了多少，relief 是一次性的开心事降了多少），[mind] sweet relief 给出每次降甜的起因。',
    '约 2 分钟', [
        yk('reimu', -6, 0, 'rubbed', stage='child', label='一直被摸', uuid=_SC['rubbed'], self_control=70, lead=True),
        yk('reimu', 0, 0, 'hat', stage='child', label='取走又还回头饰', uuid=_SC['hat'], self_control=70),
        *_glass_pen(7),
        # Detached (attachment 20: company wanted from affection 55) and starting at affection 0: no solo leisure, itself a real comfort, starts in two minutes.
        yk('reimu', 7, 0, 'boxed', stage='child', label='独自在空笼', uuid=_SC['boxed'], energy=0, rest_wait=0, self_control=70, attachment=20, affection=0),
        *own('rubbed'), *own('hat'),
        *[set_status(name, 'mood.sweetness', 60) for name in _SC], *[set_status(name, 'mood.unease', 10) for name in _SC]],
    env=DAY, vantage=(0, 10), note=NEW, give=['minecraft:spyglass'],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('rubbed', '被摸的'), ('hat', '头饰的'), ('boxed', '空笼里的'))],
    smoke=dict(ticks=_SC_TICKS, commands=_sc_commands, readout_at=(300,),
               readout=[_sweet_read('rubbed'), _sweet_read('hat'), _sweet_read('boxed'), f'yukkuri status {sel("boxed")} raw'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[mind\][^\n]* non-yukkuri onset'],
               expect=[rf'\[mind\][^\n]* uuid={_SC_LOG["rubbed"]} [^\n]*? sweet gain=',
                       rf'\[mind\][^\n]* uuid={_SC_LOG["hat"]} [^\n]*? sweet relief cause=returned_accessory ',
                       rf'\[interaction\][^\n]*care result; actor=\S+ action=RUB success=true'],
               verify=_verify_sweet_calm, verify_readout=_verify_sweet_calm_readout))


# ---- SW-03b: asleep, only pain lands --------------------------------------------------------------------------------------------------------------
_SS = uid('sweet_sleep', 'sleeper')
_SS_LOG = _uuid_text('sweet_sleep', 'sleeper')
_SS_INSULT, _SS_STRIKE = 300, 500
_ss_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("sleeper")} watch'),
                (_SS_INSULT - 6, f'yukkuri scenario owner_at {sel("sleeper")} watch'), (_SS_INSULT, f'yukkuri scenario care_click {sel("sleeper")} dislike'),
                (_SS_STRIKE, f'damage {sel("sleeper")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                (_SS_STRIKE + 180, 'yukkuri scenario tool_operator leave')]


def _verify_sweet_sleep(window):
    shocks = _sweet_shocks(window, _SS_LOG)
    if any(row[1] == 'HUMILIATION' for row in shocks):
        return 'A sleeping body felt a word'
    pain = [row for row in shocks if row[1] == 'PAIN']
    if not pain:
        return 'The blow on the sleeper was not felt'
    if not re.search(rf'\[interaction\][^\n]*care result; actor=\S+ action=DISLIKE success=true', window):
        return 'The insult was never said'
    if not pain[0][3] > 0:
        return f'The sleeper felt nothing of its pain: {pain[0]}'
    if not re.search(rf'\[status\][^\n]* uuid={_SS_LOG} t=\d+ [^\n]*needs.sleeping: true -> false', window):
        return 'The blow did not wake the sleeper'
    return None


def _verify_sweet_sleep_readout(readout):
    sleeping = re.findall(r'sleeping:(\d)b', readout)
    if sleeping[:1] != ['1']:
        return f'The subject was not asleep at the first reading: {sleeping}'
    return None


add('sweet_sleep', 'body', '甜度：睡着时说话没反应，挨打才有', '甜度：睡着时说话没反应，挨打才有',
    '你家一只很累、睡着的子油，不安 50。先对它「冷落它」：睡着没听到，不会有冲击（日志里没有 shock ch=HUMILIATION）；再打它一下：疼是会传到睡着的身上的（shock ch=PAIN），并把它打醒。',
    '约 40 秒', [
        yk('reimu', 0, 0, 'sleeper', stage='child', label='睡着的', uuid=_SS, energy=0, rest_wait=0, lead=True), *own('sleeper'),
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
    if re.search(rf'\[mind\][^\n]* uuid={_SF_LOG} [^\n]*? (?:shock|sweet) ', window):
        return 'The frozen body was shocked or its sweetness moved'
    return None


add('sweet_freeze', 'body', '甜度：装进篮子，放出来甜度不变', '甜度：装进篮子，放出来甜度不变',
    '一只子油（甜度 50，不安 40）。用弹珠汽水喷雾喷睡它，拿运输篮端起来，在篮里等 20 秒，再放回草地：用望远镜看，放出后甜度仍是 50。',
    '约 30 秒', [
        yk('reimu', 0, 0, 'captive', stage='child', label='篮中', uuid=_SF, lead=True),
        set_status('captive', 'mood.sweetness', 50), set_status('captive', 'mood.unease', 40)],
    env=DAY, vantage=(0, 8), note=NEW, give=['mcyukkuri:yukkuri_carrier', 'mcyukkuri:sleep_spray 2', 'minecraft:spyglass'],
    reads=[('读子油', f'yukkuri status {sel("captive")} raw')],
    smoke=dict(ticks=1100, readout_at=(20,), readout=[_sweet_read('captive')],
               commands=[(110, 'yukkuri scenario basket plain'), (115, f'yukkuri scenario basket spray {sel("captive")}'),
                         (320, f'yukkuri scenario basket capture {sel("captive")}'),
                         (800, 'yukkuri scenario basket release ~0 ~-1 ~5')],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[carrier\][^\n]* action=capture result=committed target={_SF_LOG} '],
               verify=_verify_sweet_freeze, verify_readout=_verify_sweet_freeze_readout))


# ---- BD-34: the warning before the break, and the betrayal --------------------------------------------------------------------------------------------
_SE = {name: uid('sweet_edge', name) for name in ('edge', 'low', 'high', 'betrayed')}
_SE_LOG = {name: _uuid_text('sweet_edge', name) for name in _SE}
_SE_PIN, _SE_TAKE, _SE_RETURN, _SE_BLOW, _SE_TICKS = 300, 200, 300, 310, 3600
_se_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("betrayed")} watch'),
                (_SE_TAKE - 6, f'yukkuri scenario owner_at {sel("betrayed")} watch'), (_SE_TAKE, f'yukkuri scenario care_click {sel("betrayed")} take_accessory'),
                (_SE_RETURN - 6, f'yukkuri scenario owner_at {sel("betrayed")} watch'), (_SE_RETURN, f'yukkuri scenario care_click {sel("betrayed")} return_accessory'),
                (_SE_BLOW, f'yukkuri scenario blow {sel("betrayed")} 12'),
                # The edge pin (a late line, counted from about 40 ticks after these commands) leaves the operator hovering over that body: set it
                # back on the ground after the pin, or the next scene starts with it in the air.
                (_SE_PIN + 100, f'yukkuri scenario owner_at {sel("betrayed")} watch'),
                (_SE_TICKS - 20, 'yukkuri scenario tool_operator leave')]


def _onset(window, who):
    onset = re.search(rf'\[mind\][^\n]* uuid={who} t=(\d+) [^\n]*? non-yukkuri onset unease=([\d.]+) B=([\d.]+) ', window)
    return int(onset[1]) if onset else None


def _verify_sweet_edge(window):
    # (a) a calm body already in its band mutters with the glazed face before it breaks.
    broke = _onset(window, _SE_LOG['edge'])
    if broke is None:
        return 'The restrained body in its band never broke'
    mutters = list(re.finditer(rf'\[mind\][^\n]* uuid={_SE_LOG["edge"]} t=(\d+) [^\n]*? edge mutter face=(\S+) line=(\S+) unease=([\d.]+) B=([\d.]+)', window))
    if not mutters:
        return 'The body on the edge never muttered to itself before it broke'
    first = mutters[0]
    if int(first[1]) >= broke:
        return f'It muttered at {first[1]}, not before the onset at {broke}'
    if first[2] != 'glazed_teary' or first[3] != 'edge_mutter':
        return f'The edge mutter must be the glazed face with its own line: {first[0][-120:]}'
    if float(first[4]) < float(first[5]) - 8:
        return f'It muttered below the warning band: unease {first[4]} B {first[5]}'
    # (b) the same restraint: the lower self-control breaks first.
    low, high = _onset(window, _SE_LOG['low']), _onset(window, _SE_LOG['high'])
    if low is None:
        return 'The restrained body with self-control 15 never broke'
    if high is not None and high <= low:
        return f'The body with self-control 85 must break after the one with 15: low {low} high {high}'
    # (c) the hand that comforted it strikes.
    if _onset(window, _SE_LOG['betrayed']) is not None:
        return 'The betrayed child broke'
    felt = re.search(rf'\[mind\][^\n]* uuid={_SE_LOG["betrayed"]} t=(\d+) [^\n]*? betrayed hope=([\d.]+) actor=(\S+)', window)
    if not felt:
        return 'The hand that had just comforted it struck, and it never felt betrayed'
    if float(felt[2]) < .5:
        return f'Betrayal needs 0.5 hope used up: {felt[2]}'
    shocks = [row for row in _sweet_shocks(window, _SE_LOG['betrayed']) if row[1] == 'PAIN']
    # The betrayal shows on the tick after the shock (after a real hit's own reaction).
    if not shocks or not 0 <= int(felt[1]) - shocks[0][0] <= 1 or shocks[0][6] < .5:
        return f'The betrayal must follow the blow own shock with hope used: {shocks}'
    return None


add('sweet_edge', 'body', '甜度：崩溃前眼神发直、喃喃自语；刚被温柔对待又挨打会愣住喊背叛', '甜度：濒溃前的预警，和背叛',
    '最右：玻璃围栏里的成年灵梦，不安已在崩溃点附近的预警带里（自制低，崩溃点约 89）、没做过非油症预防：脸换成眼神发直的含泪脸、嘴里喃喃自语；约 15 秒后它被钉住，不安冲过崩溃点，再撑约一分钟崩成非油症。'
    '中间两只同样被钉住、没做过预防，只是自制不同（低的崩溃点约 89，高的约 95）：自制低的先崩。'
    '最左是你家的子油：你取下它的头饰、5 秒后还给它（它开心起来），紧接着又打它一下：它愣住（羞愧或发呆）并说出背叛的话。'
    '日志：[mind] edge mutter 给出脸和台词；[mind] betrayed 给出用掉的希望；喃喃自语在 non-yukkuri onset 之前。',
    '约 3 分钟', [
        *_glass_pen(-12),
        yk('reimu', -12, 0, 'edge', label='预警带·先被钉住前', uuid=_SE['edge'], self_control=15, lead=True),
        yk('reimu', -7, 0, 'low', label='钉住·自制低', uuid=_SE['low'], self_control=15),
        yk('reimu', -3, 0, 'high', label='钉住·自制高', uuid=_SE['high'], self_control=85),
        yk('reimu', 3, 0, 'betrayed', stage='child', label='被安抚又挨打', uuid=_SE['betrayed'], self_control=70), *own('betrayed'),
        set_status('edge', 'mood.unease', 85), set_status('low', 'mood.unease', 70), set_status('high', 'mood.unease', 70),
        set_status('betrayed', 'mood.unease', 10)],
    env=DAY, vantage=(-3, 14), note=NEW, give=['minecraft:spyglass'],
    # The pin goes through the ribbon seven times in ten, and a frayed ribbon weighs as much as the pair's breaking points differ: both
    # get the same frayed ribbon and the same unease after the pin, so only the self-control tells them apart.
    late=[_pin('low'), _pin('high'), *(Retry(set_status(name, key, value), sel(name), tries=1, first=first) for name in ('low', 'high')
                                       for key, value, first in (('accessory.damage', 1, 5), ('mood.unease', 78, 10))),
          Retry(_pin('edge'), sel('edge'), tries=1, first=_SE_PIN)],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('edge', '预警带的'), ('low', '自制低的'), ('high', '自制高的'), ('betrayed', '挨打的'))],
    smoke=dict(ticks=_SE_TICKS, commands=_se_commands,
               forbid=[r'\[body\][^\n]* invariant'],
               expect=[rf'\[mind\][^\n]* uuid={_SE_LOG["edge"]} [^\n]*? edge mutter ',
                       rf'\[mind\][^\n]* uuid={_SE_LOG["edge"]} [^\n]*? non-yukkuri onset ',
                       rf'\[mind\][^\n]* uuid={_SE_LOG["betrayed"]} [^\n]*? betrayed hope='],
               verify=_verify_sweet_edge))


# ---- BD-35 / BD-36: the 非油症 course (docs/features/behavior-and-mind.md#情绪链) --------------------------------------------------------------------------
# After onset a broken body wears one face (glazed eyes, open raving mouth) from the first tick to the last whatever is done to it, never walks to
# food, bowl or bed, takes nothing by mouth, and alternates tremble and lock-up where it stands until it dies. The face and the pose are read from
# the per-tick trace (`face`, `behavior`, `goals`, `p`); the screams from the `[speech] line` log; the rest from the mod's own log lines.
_NY_FACE = 'non_yukkuri_rave'
_NY_POSES = ('non_yukkuri', 'non_yukkuri_rigid')


def _ny_timeline(trace, who):
    """One body's trace rows folded into its last known state: (tick, state) at every tick a row changed it."""
    state, rows = {}, []
    for line in trace:
        if who not in line:
            continue
        row = json.loads(line.split('[trace] ', 1)[1])
        if row.get('k') == 'st' and row.get('u') == who:
            state = {**state, **row['st']}
            rows.append((row['t'], dict(state)))
    return rows


def _ny_state_at(rows, tick):
    last = {}
    for at, state in rows:
        if at > tick:
            break
        last = state
    return last


def _ny_face_problem(rows, who_name, from_tick, until=None):
    """The held face on every row from ``from_tick`` to the tick it died (``until``, exclusive: the dead body's own row shows the remains' face)."""
    held = [(at, state.get('face')) for at, state in rows if at >= from_tick and (until is None or at < until)]
    if len(held) < 5:
        return f'Only {len(held)} trace rows of the {who_name} body after the onset: the face was not observed'
    other = [row for row in held if row[1] != _NY_FACE]
    if other:
        return f'The {who_name} body must keep {_NY_FACE} from the onset to the end: {other[:4]}'
    return None


def _ny_clip_problem(rows, who_name, from_tick, until):
    """With nothing done to it, the only clips a broken body plays are its two seizure clips (no mood or weakness slump over them)."""
    other = sorted({(state.get('animation')) for at, state in rows if from_tick <= at < until and state.get('animation') not in ('seize_tremble', 'seize_rigid')})
    return f'The {who_name} body played {other} between its seizure clips' if other else None


def _ny_shares(rows, from_tick):
    """Ticks spent in the two course poses (tremble, lock-up) from ``from_tick`` to the last row, and how often it changed pose."""
    spent = dict.fromkeys(_NY_POSES, 0)
    changes, last_pose = 0, None
    for (at, state), (after, _) in zip(rows, rows[1:]):
        pose = state.get('behavior')
        if at >= from_tick and pose in _NY_POSES:
            spent[pose] += after - at
            if last_pose is not None and pose != last_pose:
                changes += 1
            last_pose = pose
    return spent, changes


def _ny_speech_in_lockup(window, rows, who, dying_from=None):
    """Ticks at which the body spoke while its pose row said lock-up before, at and after the tick (the pose row may lag a tick).
    Its last cry once the core is hurt (``dying_from``) is let through on purpose."""
    bad = []
    for hit in re.finditer(rf'\[speech\][^\n]* uuid={who} t=(\d+) [^\n]*? line event=', window):
        tick = int(hit[1])
        if dying_from is not None and tick >= dying_from:
            continue
        if all(_ny_state_at(rows, at).get('behavior') == 'non_yukkuri_rigid' for at in (tick - 1, tick, tick + 1)):
            bad.append(tick)
    return bad


# ---- BD-35: a body that breaks stays glazed and raving and in place, whatever is done to it ------------------------------------------------------------
_NYC = {name: uid('non_yukkuri_course', name) for name in ('broken', 'hungry', 'witness')}
_NYC_LOG = {name: _uuid_text('non_yukkuri_course', name) for name in _NYC}
_NYC_LIFT, _NYC_RELEASE, _NYC_RUB, _NYC_FLICK, _NYC_HIT, _NYC_GRAIN, _NYC_YOGURT, _NYC_APPLE, _NYC_TICKS = 1550, 1610, 1700, 1800, 1900, 2000, 2100, 1450, 3600
_nyc_commands = [(1, _SWEET_OPERATOR), (3, f'yukkuri scenario owner_at {sel("broken")} watch'),
                 (_NYC_APPLE, f'execute at {sel("hungry")} run ' + item('minecraft:apple', 1, 1, 0, 'ny_apple')),
                 (_NYC_LIFT - 6, f'yukkuri scenario owner_at {sel("broken")} watch'), (_NYC_LIFT, f'yukkuri scenario care_click {sel("broken")} lift'),
                 (_NYC_RELEASE, f'yukkuri scenario care_click {sel("broken")} release'),
                 (_NYC_RUB - 6, f'yukkuri scenario owner_at {sel("broken")} watch'), (_NYC_RUB, f'yukkuri scenario care_click {sel("broken")} rub'),
                 (_NYC_FLICK - 6, f'yukkuri scenario owner_at {sel("broken")} watch'), (_NYC_FLICK, f'yukkuri scenario care_click {sel("broken")} flick'),
                 (_NYC_HIT, f'damage {sel("broken")} 1 minecraft:player_attack by @e[type=minecraft:player,name=MuseumOperator,distance=..64,limit=1]'),
                 (_NYC_GRAIN - 6, f'yukkuri scenario owner_at {sel("broken")} watch'), (_NYC_GRAIN, f'yukkuri scenario care_click {sel("broken")} owner_budget_grain'),
                 (_NYC_YOGURT, f'yukkuri scenario care_click {sel("broken")} owner_yogurt_drink'),
                 (_NYC_TICKS - 20, 'yukkuri scenario tool_operator leave')]


def _verify_ny_course(window, trace):
    broken, hungry, witness = (_NYC_LOG[name] for name in ('broken', 'hungry', 'witness'))
    onsets = {name: _onset(window, _NYC_LOG[name]) for name in ('broken', 'hungry')}
    for name, tick in onsets.items():
        if tick is None:
            return f'The {name} body never broke'
    if _onset(window, witness) is not None:
        return 'The calm witness broke from the screams alone'
    for name in ('broken', 'hungry'):
        problem = _ny_face_problem(_ny_timeline(trace, _NYC_LOG[name]), name, onsets[name] + 2)
        if problem:
            return problem
    rows = _ny_timeline(trace, broken)
    # In place: from the onset to the end it travels no more than a block while its own goal holds it (a lift, the hand's stroke and a real
    # blow's knockback are the world moving it, not its own walk).
    blows = [int(m[1]) for m in re.finditer(rf'\[threat\][^\n]* uuid={broken} t=(\d+) [^\n]*struck stance=BROKEN ', window)]
    own = lambda state: any(g.startswith('FrenzyGoal') for g in state.get('goals', []))  # noqa: E731
    if sum(own(state) for at, state in rows if at >= onsets['broken'] + 2) < 5:
        return 'Its own FrenzyGoal ran on too few trace rows after the onset'
    walked = 0.0
    for (at, state), (_, next_state) in zip(rows, rows[1:]):
        if at < onsets['broken'] + 2 or not (own(state) and own(next_state)) or any(blow <= at <= blow + 60 for blow in blows):
            continue
        walked += math.hypot(next_state['p'][0] - state['p'][0], next_state['p'][2] - state['p'][2])
    if walked > 1.0:
        return f'The broken body walked {walked:.2f} blocks on its own after the onset'
    spent, changes = _ny_shares(rows, onsets['broken'] + 2)
    if min(spent.values()) < 60 or changes < 4:
        return f'Tremble and lock-up must alternate in place: ticks {spent}, {changes} changes'
    bad = _ny_speech_in_lockup(window, rows, broken)
    if bad:
        return f'The broken body spoke while locked rigid at {bad[:5]}'
    screams = [m for m in re.finditer(rf'\[speech\][^\n]* uuid={broken} t=(\d+) [^\n]*? line event=(\S+)', window) if int(m[1]) >= onsets['broken']]
    if len(screams) < 3:
        return f'The broken body screamed only {len(screams)} times in its tremble bouts'
    for action in ('LIFT', 'RUB', 'FLICK'):
        if not re.search(rf'\[interaction\][^\n]* uuid={broken} t=(\d+) [^\n]*care result; actor=\S+ action={action} success=true', window):
            return f'The {action} was never done to the broken body'
    if not re.search(rf'\[threat\][^\n]* uuid={broken} t=\d+ [^\n]*struck stance=BROKEN ', window):
        return 'The real blow never reached the broken body'
    # A broken mind refuses what is held out and nothing is eaten: both offers are logged as refused (the forbid lines cover any swallow or pickup).
    if len(re.findall(rf'\[interaction\][^\n]* uuid={broken} [^\n]*(?:food|dose) refused; [^\n]*reason=non_yukkuri', window)) < 2:
        return 'The grain and the yogurt were not both refused for the broken mind'
    # The witness perceived the seizure (by sight or hearing: Senses.witnesses does not distinguish) at least once and reacted, and
    # only up to uneasy. How many times is not pinned: a listener standing right at the edge of earshot may catch only one scream.
    heard = [(float(m[1]), float(m[2])) for m in
             re.finditer(rf'\[mind\][^\n]* uuid={witness} t=\d+ [^\n]*? heard non-yukkuri scream unease ([\d.]+) -> ([\d.]+)', window)]
    if not heard:
        return 'The witness never perceived the screams'
    if not any(after > before for before, after in heard):
        return f'The witness perceived the screams but never reacted: {heard}'
    if max(after for _, after in heard) > 35.01:
        return f'A scream must never lift a listener past 35 (uneasy): {max(after for _, after in heard)}'
    return None


add('non_yukkuri_course', 'body', '非油症：发作后脸不变、原地发抖与僵直交替、不进食', '非油症：发作后一张发疯脸，原地发抖和僵直交替',
    '右边木栏里的灵梦（你的宠物）不安已顶满：约一分钟后发作成非油症，不再闪「云朵眼」，脸直接变成失神眼加张大嘴的发疯脸，之后一直是这张脸。'
    '它原地发抖（只在发抖时尖叫）和僵直（静止不出声）交替，不走动。约 30 秒后：抱起它、放下、摸它、弹它、打它一下、递给它谷粒和酸奶——脸都不变，递的东西不被拿走、不演拒绝。'
    '左边玻璃围栏里的灵梦也发作，饿着肚子；约 25 秒后在它脚边放一个苹果：它不去吃。木围栏隔壁那只平静的灵梦听到尖叫，会不安起来，但最多到「有点不安」，不会跟着崩溃。'
    '日志：[mind] non-yukkuri onset；[speech] line（只在发抖时）；[interaction] … food refused … reason=non_yukkuri；[mind] heard non-yukkuri scream。',
    '约 3 分钟', [
        # Two small pens side by side: a scream carries eight blocks, and a free witness has strolled off by the time of the onset. The
        # fence between them keeps it from settling against the broken one, which it would then push about.
        *(box(-10, 0, z, -2, 0, z, 'minecraft:oak_fence[east=true,west=true]') for z in (-3, 4)),
        *(box(x, 0, -2, x, 0, 3, 'minecraft:oak_fence[north=true,south=true]') for x in (-10, -5, -2)),
        yk('reimu', -7, 0, 'broken', label='发作的宠物', uuid=_NYC['broken'], self_control=0, lead=True),
        yk('reimu', -4, 2, 'witness', label='平静的旁观者', uuid=_NYC['witness'], self_control=70),
        *_glass_pen(10),
        yk('reimu', 10, 0, 'hungry', label='发作·饿', uuid=_NYC['hungry'], self_control=0, nutrition=30),
        set_status('broken', 'mood.unease', 100), set_status('hungry', 'mood.unease', 100), set_status('witness', 'mood.unease', 10)],
    env=DAY, vantage=(2, 14), note=NEW, give=['minecraft:spyglass'],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('broken', '发作的'), ('hungry', '饿的'), ('witness', '旁观的'))],
    smoke=dict(ticks=_NYC_TICKS, commands=_nyc_commands,
               forbid=[r'\[body\][^\n]* invariant\b',
                       rf'\[meal\][^\n]* uuid=(?:{_NYC_LOG["broken"]}|{_NYC_LOG["hungry"]}) [^\n]*(?:swallowed|pickup item|received item)',
                       rf'\[mind\][^\n]* uuid={_NYC_LOG["witness"]} [^\n]*? non-yukkuri onset'],
               expect=[rf'\[mind\][^\n]* uuid={_NYC_LOG["broken"]} [^\n]*? non-yukkuri onset ',
                       rf'\[mind\][^\n]* uuid={_NYC_LOG["hungry"]} [^\n]*? non-yukkuri onset ',
                       rf'\[mind\][^\n]* uuid={_NYC_LOG["witness"]} [^\n]*? heard non-yukkuri scream '],
               verify_trace=True, verify=_verify_ny_course))


# ---- BD-36: it ends in death, the face held to the last --------------------------------------------------------------------------------------------------
_NYD = {name: uid('non_yukkuri_death', name) for name in ('adult', 'baby')}
_NYD_LOG = {name: _uuid_text('non_yukkuri_death', name) for name in _NYD}
_NYD_TICKS = 3600


def _ny_jitter(text):
    """mind/NonYukkuriCourse.jitter of a UUID text: the per-body plus or minus a tenth of its clocks."""
    mask = (1 << 64) - 1
    value = uuid.UUID(text).int
    msb, lsb = value >> 64, value & mask
    x = ((msb * 0x9E3779B97F4A7C15) & mask) ^ lsb
    x ^= x >> 31
    x = (x * 0xBF58476D1CE4E5B9) & mask
    x ^= x >> 29
    return ((x & 0xFFFF) / 65535 * 2 - 1) * .10


# A baby with no self-control that is 1500 ticks short of its cap (NonYukkuriCourse.fatalTicks(baby, 0, j) = 24000 x (1 + j)): already withering, and it
# dies of the sickness itself because a baby's hunger never kills it.
_NYD_BABY_SEED = round(24000 * (1 + _ny_jitter(_NYD_LOG['baby']))) - 1500


def _verify_ny_death(window, trace):
    adult, baby = _NYD_LOG['adult'], _NYD_LOG['baby']
    onset = _onset(window, adult)
    if onset is None:
        return 'The starving adult never broke'
    deaths = {}
    for name, who in (('adult', adult), ('baby', baby)):
        found = re.search(rf'\[body\][^\n]* uuid={who} t=(\d+) [^\n]*? death settled (?:into|without) remains', window)
        if not found:
            return f'The {name} never died'
        deaths[name] = int(found[1])
    if not re.search(rf'\[needs\][^\n]* uuid={adult} t=\d+ [^\n]*starvation damage accepted=true', window):
        return 'The adult did not die of its starvation'
    if not re.search(rf'\[mind\][^\n]* uuid={adult} t=\d+ [^\n]*? non-yukkuri withering', window):
        return 'The adult already weak at the onset did not wither at once'
    hurt = re.search(rf'\[body\][^\n]* uuid={baby} t=(\d+) [^\n]*? core hurt \(non_yukkuri\), dying for ', window)
    if not hurt:
        return 'The baby did not die of the sickness itself (the core hurt by non_yukkuri)'
    adult_rows, baby_rows = _ny_timeline(trace, adult), _ny_timeline(trace, baby)
    problem = _ny_face_problem(adult_rows, 'adult', onset + 2, deaths['adult']) or _ny_face_problem(baby_rows, 'baby', 0, deaths['baby'])
    if problem:
        return problem
    problem = _ny_clip_problem(adult_rows, 'adult', onset + 2, deaths['adult']) or _ny_clip_problem(baby_rows, 'baby', 0, int(hurt[1]))
    if problem:
        return problem
    # The face holds through the dying collapse itself.
    if not any(int(hurt[1]) <= at <= deaths['baby'] and state.get('face') == _NY_FACE for at, state in baby_rows):
        return "No trace row shows the baby's face during its dying collapse"
    spent, changes = _ny_shares(baby_rows, 0)
    if min(spent.values()) < 40 or spent['non_yukkuri_rigid'] <= spent['non_yukkuri'] or changes < 3:
        return f'A withering baby locks rigid more than it trembles, in turns: ticks {spent}, {changes} changes'
    for name, who, rows, dying in (('adult', adult, adult_rows, None), ('baby', baby, baby_rows, int(hurt[1]))):
        bad = _ny_speech_in_lockup(window, rows, who, dying)
        if bad:
            return f'The {name} spoke while locked rigid at {bad[:5]}'
    return None


def _verify_ny_death_readout(readout):
    foul = re.findall(r'entity data: (\d)b', readout)
    if foul != ['1', '1']:
        return f'Both remains must hold the foul filling (FoodFoul 1b twice): {readout[:300]}'
    return None


_NYD_FOUL = 'data get entity @e[type=mcyukkuri:yukkuri_remains,distance=..48,sort=%s,limit=1] Remains.components."minecraft:custom_data".FoodFoul'
add('non_yukkuri_death', 'body', '非油症：直到死亡，脸一直不变，遗体馅料腐败', '非油症：死前脸不变，遗体馅料腐败',
    '左边的成年灵梦饿到零、只剩 2 点生命，不安顶满：约一分钟后发作，一发作就进入衰竭，几乎一直僵直、夹着短促发抖，约 20 秒后饿死；右边的子油早已病入膏肓，一直僵直，约 25 秒后由病变伤中枢而死。'
    '两只从发作到断气，脸都是那张失神眼加张大嘴的发疯脸；留下的遗体馅料都是腐败的。日志：[mind] non-yukkuri onset／withering；[body] core hurt (non_yukkuri)；death settled。',
    '约 3 分钟', [
        yk('reimu', -5, 0, 'adult', label='饿到零·将死', uuid=_NYD['adult'], self_control=0, nutrition=0, lead=True),
        yk('reimu', 5, 0, 'baby', stage='baby', label='病入膏肓的子油', uuid=_NYD['baby'], self_control=0, childhood=CHILDHOOD_CRAWLING_READY,
           extra='YukkuriMind:{Unease:100f,Migrated:1b,Course:"WITHERING",CourseTicks:' + str(_NYD_BABY_SEED) + '}'),
        set_status('adult', 'mood.unease', 100), set_status('adult', 'health.health', 2)],
    env=DAY, vantage=(0, 12), note=NEW, give=['minecraft:spyglass'],
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in (('adult', '成年的'), ('baby', '子油的'))],
    smoke=dict(ticks=_NYD_TICKS, verify_trace=True, verify=_verify_ny_death, verify_readout=_verify_ny_death_readout,
               readout=[_NYD_FOUL % 'nearest', _NYD_FOUL % 'furthest'],
               allow_fate=[dict(kind='death', who=f'uuid={_NYD_LOG["adult"]} ', why='it is irreversibly broken and starved to zero: hunger finishes it'),
                           dict(kind='starve', who=f'uuid={_NYD_LOG["adult"]} ', why='it refuses all food after onset and starves'),
                           dict(kind='death', who=f'uuid={_NYD_LOG["baby"]} ',
                                why='a baby never starves; the sickness itself reaches its core at the cap')],
               forbid=[r'\[body\][^\n]* invariant\b'],
               expect=[rf'\[mind\][^\n]* uuid={_NYD_LOG["adult"]} [^\n]*? non-yukkuri onset ',
                       rf'\[body\][^\n]* uuid={_NYD_LOG["baby"]} [^\n]*? core hurt \(non_yukkuri\)']))
