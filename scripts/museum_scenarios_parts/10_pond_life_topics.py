from functools import cache

# ---- daily life on the water (refactor WP6a): one aquatic goal runs one drive over real desires; no scene names a goal or an intent.
_DESIRE_NOTE = '读 aquatic.desire 看每个欲望的得分与来由、正在做的意图和刚失败的意图；[intent] start 行带 top=[前三名] 与 why=。'


def _aquatic_young(sid, slot, dx, dz, stage, parent, **kw):
    """A young of ``parent`` (kin written into NBT): a child that hops, or a crawling newborn (baby) that has to be carried."""
    extra = dict(childhood=CHILDHOOD_CRAWLING_READY) if stage == 'baby' else {}
    extra.update(kw)
    return yk('marisa', dx, dz, slot, stage=stage, aquatic=True, yaw=-90, uuid=uid(sid, slot),
              kin=f'Mother:{uuid_nbt(uid(sid, parent))}', **extra, **pair_ready())


pond('water_colony', '自然生成就坐在自己帽里', '自然生成就坐在自己帽里',
     '四只成体水生魔理沙按自然生成的方式加入世界：水边的三只第 0 tick 就坐在自己放在身旁静水上的帽子里漂着（不先站在岸上、没有延迟的上船）；离水 5 格以外的第四只没有水面可放帽，留在岸上并在日志里说明原因。帽里没有木棍和粮，她们之后在水上漂着歇息',
     '约 30 秒',
     [*[aquatic_spawn(bank_dx(dz), dz) for dz in (-4, 0, 4)], aquatic_spawn(-6, 0)],
     note='日志：[aquatic] spawn afloat hat=… own=true cause=natural，[hat] placed … water=true，[hat] boarded … own=true；第四只 [aquatic] spawn refused reason=no_water。'
          '自然生成只放帽并坐上，不另生成聚落；场景按自然生成路径调用同一钩子。' + _DESIRE_NOTE,
     reads=[('读最近的水生魔理沙', 'yukkuri status @e[type=mcyukkuri:marisa,distance=..24,limit=1,sort=nearest] raw'),
            ('读最近的帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=200, expect=[r'(?:\[aquatic\][^\n]* spawn afloat [^\n]*own=true[^\n]*cause=natural[\s\S]*?){3}',
                                   r'\[aquatic\][^\n]* spawn refused reason=no_water\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[hat\][^\n]* capsized [^\n]*form=cone_basin\b']))

pond('sail', '捡棍放帽出航，饿了返岸', '捡棍放帽出航，饿了返岸',
     '成体水生魔理沙在岸上，几格外有一根木棍，帽里没有粮，池塘四边的岸上各放着一个苹果：她捡起木棍收进帽里，走到有静水和船位的岸边把帽子放到水面上，跳进帽里；之后在已加载的静水上划桨（每划一下花体力）、漂着歇息。饿到一定程度、帽里和水面都没吃的而岸上有，就划回最近能靠的岸边跳上岸，空帽留在岸边泊着不收，上岸去吃；岸上没有她的食物时饥饿不拉她回岸',
     '约 2–3 分钟（可倍速）',
     [yk('marisa', bank_dx(0) - 5, 0, 'a', aquatic=True, yaw=-90, lead=True, nutrition=56, energy=100, hygiene=100),
      item('minecraft:stick', 1, bank_dx(0) - 3, 2, 'stick'),
      *_bank_food()],
     # On the south bank behind her first strokes north along the shore: her braid side and the stick toward the open water.
     vantage=(2, 6, 180, 15),
     capture=dict(shots=(1, 40, 200, 600), sequences=((220, 420, 2),)),
     note='每阶段一条日志：[headwear] kit stowed → [aquatic] berth → [hat] placed … water=true kit=… → [hat] boarded → [intent] start id=cruise → '
          '[aquatic] route purpose=cruise → [intent] start id=come_ashore（why 中 hunger、food_aboard=false、land_food=true）→ [aquatic] route purpose=come_ashore → [hat] left → '
          '空帽留在岸边泊着不收（再出航时直接上船）。取到棍后木棍始终握在辫梢（划桨、坐着、待机都不松手），读 aquatic.stick_in_braid=true，帽内腔不再另画一根。上岸后饥饿仍压住出航欲望，不会马上再上船。' + _DESIRE_NOTE,
     reads=[('读船主', f'yukkuri status {sel("a")} raw'), ('读帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=3600,
                expect=[r'\[intent\][^\n]* start id=set_out\b',
                                    r'\[hat\][^\n]* placed [^\n]*water=true kit=minecraft:stick\b',
                                    r'\[body\][^\n]* mount [^\n]*cause=hop_contact\b',
                                    r'\[intent\][^\n]* end id=set_out result=DONE\b',
                                    r'\[status\][^\n]* aquatic\.stick_in_braid: false -> true\b',
                                    r'\[intent\][^\n]* end id=come_ashore result=DONE\b',
                                    # Ordinary paddling in calm water must reach cruise without capsizing.
                                    r'\A(?:(?!\[hat\][^\n]* capsized [^\n]*form=cone_basin\b)[\s\S])*\[intent\][^\n]* start id=cruise\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[hat\][^\n]* pickup cause=grounded',
                        r'\[body\][^\n]* death settled into remains'], readout=_HULL_READOUT))

def bank_boarding_result(window):
    """After the parent boards her hull the young is lifted from the bank into its seat: no hop ashore and no blocked step in
    between, and the set-out completes with it aboard."""
    board = re.search(r'\[hat\][^\n]* boarded rider=\S+[^\n]*own=true', window)
    if board is None:
        return 'the parent never boarded her own hull'
    after = window[board.end():]
    end = re.search(r'\[aquatic\][^\n]* set_out complete', after)
    if end is None:
        return 'set_out never completed after the boarding'
    between = after[:end.start()]
    ashore = re.search(r'\[action\][^\n]* start id=hop owner=[^\n]* bank=', between)
    if ashore:
        return 'a hop ashore was taken between boarding and the seat: ' + ashore[0][-90:]
    if 'NO_PROGRESS' in between:
        return 'a step ended BLOCKED(NO_PROGRESS) between boarding and the seat'
    return water_aftermath(window)


def _to_water_chain(sid, may_hop=False):
    """Reunion, then the lift to the water, the set-down at the berth, the hat, the lift aboard and the launch: one parent, one child, in order.

    ``may_hop``: a newborn hops from birth, so it may board the placed hat as a guest by itself instead of being carried to the
    berth; the reunion, set_out, the placed hat and the full launch stay required either way. The reunion is either the greeting
    of a young that stood still for the parent (``child search reunited``) or the lift that retrieves it
    (``carry lift started ... purpose=RETRIEVE``, FamilyLife.tickLandChildSearch takes the pickup before the greeting when the
    parent wants to carry the young home: no reunion line is logged then)."""
    a, c = _uuid_text(sid, 'a'), _uuid_text(sid, 'c1')
    carried = (rf'\[aquatic\][^\n]*uuid={a}[^\n]* set_out carry child={c} purpose=to_water\b'
               rf'[\s\S]*\[family\][^\n]*uuid={a}[^\n]* carry grip [^\n]*uuid={c}'
               rf'[\s\S]*\[action\][^\n]*uuid={a}[^\n]* end id=release outcome=DONE'
               rf'[\s\S]*\[hat\][^\n]* placed owner={a}\b[^\n]*water=true'
               rf'[\s\S]*\[family\][^\n]*uuid={a}[^\n]* carry grip [^\n]*uuid={c}[^\n]*hold=braid')
    hopped = (rf'\[hat\][^\n]* placed owner={a}\b[^\n]*water=true'
              rf'[\s\S]*\[hat\][^\n]* boarded rider={c} own=false\b')
    reunion = (rf'(?:\[family\][^\n]*uuid={a}[^\n]* child search reunited child={c}\b'
               rf'|\[family\][^\n]*uuid={a}[^\n]* carry lift started [^\n]*purpose=RETRIEVE child={c}\b)')
    return (reunion +
            rf'[\s\S]*\[intent\][^\n]*uuid={a}[^\n]* start id=set_out\b'
            rf'[\s\S]*' + (rf'(?:{carried}|{hopped})' if may_hop else carried)
            + rf'[\s\S]*\[aquatic\][^\n]*uuid={a}[^\n]* set_out complete [^\n]*aboard=1/1\b')


_FED_NEWBORN = 'Version:2,Newborn:1b,Landed:1b,FirstMealDone:1b,FirstToiletDone:1b,Crawled:0b'
pond('afloat_family', '亲油用辫子抱赤油上帽船', '亲油用辫子抱赤油上帽船',
     '亲油与一只已完成首餐、首便的螺壳形态赤油（不会跳）在岸边，附近有木棍：亲油取棍、集合、放帽，用辫子抓起岸边赤油带它跳上近侧帽檐，再降到前座，最后自己到船尾座位；两只实际入座后出航',
     '约 1–2 分钟',
     [yk('marisa', bank_dx(0) - 1, 0, 'a', aquatic=True, yaw=-90, lead=True, uuid=uid('afloat_family', 'a'), **pair_ready()),
      _aquatic_young('afloat_family', 'c1', bank_dx(1), 1, 'baby', 'a', childhood=_FED_NEWBORN, form='SHELL_MARISA'),
      item('minecraft:stick', 1, bank_dx(0) - 1, -1, 'stick')],
     note='日志：set_out → placed → grab reach=braid → carry grip → 亲油 mount → carry lowering → 赤油 seat landed → 亲油 hop 到座位 → set_out complete aboard=1/1。' + _DESIRE_NOTE,
     vantage=(bank_dx(0) - 4, 4, -135, 18),
     capture=dict(shots=(1, 40, 2400), sequences=((40, 2400, 4),), observe=False,
                  views={'port': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(1.15, .55, -.75)),
                         'starboard': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(-1.15, .55, .75))}),
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读赤油', f'yukkuri status {sel("c1")} raw'),
            ('读帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=3600, expect=[r'\[intent\][^\n]* start id=set_out\b', r'\[intent\][^\n]* end id=set_out result=DONE\b',
                                   r'\[aquatic\][^\n]* set_out complete [^\n]*aboard=1/1\b',
                                   r'\[hat\][^\n]* boarded rider=[^\n]*own=true\b[\s\S]*'
                                   r'\[body\][^\n]* seat landed [^\n]*cause=braid_set_down',
                                   r'\[family\][^\n]* carry grip [^\n]*hold=braid\b[\s\S]*'
                                   r'\[family\][^\n]* carry lowering hold=braid\b[\s\S]*'
                                   r'\[body\][^\n]* seat landed [^\n]*cause=braid_set_down'],
                forbid=[r'death settled into remains', r'\[body\][^\n]* invariant\b', r'\[aquatic\][^\n]* set_out left_ashore=',
                        r'\[action\][^\n]* end id=grab outcome=BLOCKED [^\n]*detail=braid_grip_out_of_reach',
                        r'\[intent\][^\n]* start id=set_out\b[\s\S]*\[intent\][^\n]* start id=set_out\b',
                        r'\[action\][^\n]* start id=take_prop\b', r'\[intent\][^\n]* end id=set_out result=EXHAUSTED\b',
                        r'\[hat\][^\n]* pickup cause=grounded'],
                verify=bank_boarding_result,
                readout=_HULL_READOUT + [f'yukkuri status {sel("c1")} raw']))

pond('afloat_family_gather', '内陆赤油爬不来，亲油抱去上船', '内陆赤油爬不来，亲油抱去上船',
     '亲油在南岸泊位旁，螺壳形态的赤油（不会跳）在岸边内陆、来不及在集合期爬到：亲油先走到泊位呼叫，再走近抱回赤油，在泊位放下后放帽、跳上近侧帽檐把它托入前座，最后自己到船长座位；帽子漂远时先招帽',
     '约 1–2 分钟',
     [yk('marisa', bank_dx(0) - 1, 0, 'a', aquatic=True, yaw=90, lead=True, uuid=uid('afloat_family_gather', 'a'), **pair_ready()),
      _aquatic_young('afloat_family_gather', 'c1', bank_dx(-4) - 10, -4, 'baby', 'a', childhood=_FED_NEWBORN, form='SHELL_MARISA'),
      item('minecraft:stick', 1, bank_dx(0) - 1, -1, 'stick')],
     vantage=(-9, 9, -140, 12), note='日志先有 set_out gather start、set_out carry … purpose=to_water、carry grip、gathered、release DONE，再有 placed、亲油 mount、carry grip、seat landed、亲油 hop 与 set_out complete aboard=1/1；集合超时不丢下爬不来的孩子。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读赤油', f'yukkuri status {sel("c1")} raw'),
            ('读帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=3600, expect=[r'\[aquatic\][^\n]* set_out gather start\b', r'\[aquatic\][^\n]* set_out gathered\b',
                                   r'\[aquatic\][^\n]* set_out carry [^\n]*purpose=to_water\b[\s\S]*\[family\][^\n]* carry grip [\s\S]*\[action\][^\n]* end id=release outcome=DONE[\s\S]*\[hat\][^\n]* placed [^\n]*water=true',
                                   r'\[intent\][^\n]* end id=set_out result=DONE\b',
                                   r'\[aquatic\][^\n]* set_out complete [^\n]*aboard=1/1\b',
                                   r'\[family\][^\n]* carry grip [^\n]*hold=braid',
                                   r'\[body\][^\n]* seat landed [^\n]*cause=braid_set_down'],
                forbid=[r'death settled into remains', r'\[body\][^\n]* invariant\b', r'\[aquatic\][^\n]* set_out left_ashore=',
                        r'\[intent\][^\n]* start id=set_out\b[\s\S]*\[intent\][^\n]* start id=set_out\b',
                        r'\[action\][^\n]* start id=take_prop\b', r'\[intent\][^\n]* end id=set_out result=EXHAUSTED\b'],
                verify=bank_boarding_result))

pond('afloat_stick', '划去捞水面上的木棍', '划去捞水面上的木棍',
     '亲油坐在自己的帽船里漂在静水上，帽里没有木棍；几格外的水面上漂着一根真木棍。没有木棍（从没有或翻船失去是同一状态）的亲油看到水上的木棍就划过去、用辫子或嘴取到收进帽里；水上没有木棍时则不会专门去找',
     '约 1 分钟',
     [captain(dx=bank_dx(0)),
      afloat_now('a', water_at(0, 3), True),
      item('minecraft:stick', 1, bank_dx(0) + 8, 0, 'stick', dy=-.15)],
     note='日志：[intent] start id=fetch_stick（why 里 item at=）→ [aquatic] stick target chosen … afloat=true → [action] start id=paddle → [action] start id=pick → [aquatic] stick taken … stowed_in=hat；'
          '取到后 aquatic.stick_in_braid 在取到并收进帽后变 true。木棍是原版掉落物，浮在水面上；准备放帽成功不算取棍成功。' + _DESIRE_NOTE,
     reads=[('读船主', f'yukkuri status {sel("a")} raw'), ('读帽子', f'data get entity {_HAT}'),
            ('读水上物品', 'execute as @e[type=minecraft:item,distance=..48] run data get entity @s Pos')],
     smoke=dict(ticks=1200, expect=[r'\[intent\][^\n]* start id=fetch_stick\b', r'\[aquatic\][^\n]* stick target chosen [^\n]*afloat=true',
                                   r'\[aquatic\][^\n]* stick taken [^\n]*stowed_in=hat'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[hat\][^\n]* capsized\b', r'\[body\][^\n]* death settled into remains',
                        r'\[action\][^\n]* start id=place_prop\b', r'prop_not_worn']))

def rain_ashore_prompt(window, who):
    """The soaked captain hurries and does not give up: her rain reaction is followed within a few evaluations by come_ashore (no
    sustain wait), a stand the young holds never ends in a bank wait that times out, and she never goes back to cruising in the rain
    once she has started the landing."""
    m = re.search(rf'\[aquatic\][^\n]*uuid={who} t=(\d+)[^\n]* rain reaction [^\n]*reason=ashore\b', window)
    if m is None:
        return 'the captain never showed the rain reaction before turning for the bank'
    s = re.search(rf'\[intent\][^\n]*uuid={who} t=(\d+)[^\n]* start id=come_ashore\b', window[m.start():])
    if s is None:
        return 'the captain showed the rain reaction but never started come_ashore'
    if int(s[1]) - int(m[1]) > 30:
        return f'come_ashore began {int(s[1]) - int(m[1])} ticks after the rain reaction (the weather pull must not wait out the sustain)'
    after = window[m.start() + s.end():]
    if re.search(rf'\[action\][^\n]*uuid={who}[^\n]* end id=await outcome=BLOCKED[^\n]* why=boat_drift\b', after):
        return 'the captain waited out a bank wait that timed out (boat_drift) instead of changing the landing'
    # A failed landing may move her on (cruise changes the hull's region, which reopens the desire); it must not stay there.
    for cruise in re.finditer(rf'\[intent\][^\n]*uuid={who} t=(\d+)[^\n]* start id=cruise\b', after):
        if not re.search(rf'\[intent\][^\n]*uuid={who} t=(\d+)[^\n]* start id=come_ashore\b', after[cruise.end():]) or                 int(re.search(rf'\[intent\][^\n]*uuid={who} t=(\d+)[^\n]* start id=come_ashore\b', after[cruise.end():])[1]) - int(cruise[1]) > 60:
            return 'the captain went back to cruising in the rain after turning for the bank'
    return None


def kid_play_shelter(window):
    """Verify the full PD-09 weather arc: brim play -> the rain wets both riders (brim kid back inside, head kid tucked) ->
    perceived lightning clap -> boldness-scaled hide beats (their shown faces) -> real cabin/head shelter -> storm passes ->
    bold calms before timid -> timid returns to brim play."""
    for request in re.finditer(r'uuid=(\S+)[^\n]* play stays on brim [^\n]*cabin=none head=free reason=fear:thunder', window):
        child = request[1]
        after = window[request.end():]
        # the young huddled against her keeps its seat through the thunder and hides there on the brim (PD-09), it is not lifted
        if child == _uuid_text('kid_boat_play', 'c2'):
            if not re.search(rf'\[aquatic\][^\n]*uuid={child}[^\n]* play kind=kid_hide_behind start spot=brim reason=fear:thunder', after):
                return 'c2 did not hide on its huddle seat in the thunder'
            continue
        if not re.search(rf'carry lowering [^\n]*child={child}[^\n]*clip=braid_head_set'
                         rf'[\s\S]*uuid={child}[^\n]* seat landed [^\n]*place=HEAD cause=braid_set_down'
                         rf'[\s\S]*uuid={child}[^\n]* play kind=kid_hide_behind start spot=head reason=fear:thunder', after):
            return f'frightened brim child {child} was not lifted to the free head and sheltered there'
    # Calm beats may show a calmer face than a smile: FaceRules keeps a body that was just frightened from jumping straight
    # to a smile (PERFORMANCE_RULES E7/T1), so only the hide beats name their exact faces below.
    c1, c2 = _uuid_text('kid_boat_play', 'c1'), _uuid_text('kid_boat_play', 'c2')
    def find_tick(pattern, text=window):
        m = re.search(pattern, text)
        return (int(m[1]), m) if m else (None, None)
    brim_before, m_brim = find_tick(rf'\[aquatic\][^\n]*uuid={c1} t=(\d+)[^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle) start spot=brim\b')
    if brim_before is None:
        return 'c1 never played on the brim before thunder'
    c1_heard, m_c1_heard = find_tick(rf'\[weather\][^\n]*uuid={c1} t=(\d+)[^\n]* thunder clap heard distance=\d+ via=(?:HEARD|SAW)\b')
    c2_heard, m_c2_heard = find_tick(rf'\[weather\][^\n]*uuid={c2} t=(\d+)[^\n]* thunder clap heard distance=\d+ via=(?:HEARD|SAW)\b')
    if c1_heard is None or c2_heard is None:
        return f'thunder clap not perceived by both kids (c1={c1_heard} c2={c2_heard})'
    if c1_heard < brim_before:
        return f'thunder clap ({c1_heard}) fired before c1 brim play ({brim_before})'
    wet_line = r'[^\n]* rain reaction [^\n]*line=rain_run [^\n]*wetness=([1-9]\d*) [^\n]*boldness='
    c1_wet, m_c1_wet = find_tick(rf'\[aquatic\][^\n]*uuid={c1} t=(\d+){wet_line}', window)
    c2_wet, m_c2_wet = find_tick(rf'\[aquatic\][^\n]*uuid={c2} t=(\d+){wet_line}', window)
    if c1_wet is None or c2_wet is None:
        return f"missing a wet rider's rain reaction (c1={c1_wet} c2={c2_wet})"
    if c1_wet >= c1_heard or c2_wet >= c2_heard:
        return f'rain reactions did not come before the thunder clap (c1={c1_wet}/{c1_heard} c2={c2_wet}/{c2_heard})'
    if not re.search(rf'\[aquatic\][^\n]*uuid={c1}[^\n]* play return inside [^\n]*place=cabin reason=fear:rain\b', window[m_c1_wet.end():m_c1_heard.start()]):
        return 'c1 did not return into the free cabin place when the rain wet it'
    if re.search(rf'\[aquatic\][^\n]*uuid={c1}[^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle) start spot=brim\b', window[m_c1_wet.end():m_c1_heard.start()]):
        return 'c1 left the cabin to play on the brim while it was still raining'
    if re.search(rf'\[aquatic\][^\n]*uuid={c1}[^\n]* play kind=kid_hide_behind end [^\n]*fear=none\b', window[m_c1_wet.end():m_c1_heard.start()]):
        return 'c1 dried out and cleared rain fear inside the open cabin while it was still raining'
    # The captain turns for the bank on her own wetness and the young follows her instead of crouching on a hull she is leaving:
    # the head rider's calm play ends on the rain (no rain huddle), and its thunder hide below still shows the open head place.
    # Which comes first is the two bodies' own wetness: a head rider wet before the captain turns crouches (start fear:rain); one wet
    # after she turned only stops its play (end fear=rain) and goes ashore with her.
    if not re.search(rf'\[aquatic\][^\n]*uuid={c2}[^\n]* play (?:kind=kid_hide_behind start spot=head reason=fear:rain|kind=hat_cradle end spot=head result=(?:DONE|INTERRUPTED) fear=rain'
                     rf'|huddle leap [^\n]*reason=fear:rain)\b', window[m_c2_wet.end():m_c2_heard.start()]):
        return 'c2 kept playing on its head place while the rain wet it'
    # PD-09 (user 12-08): the head rider the cabin could not take leaps onto the brim beside her and huddles there, in the cold
    # face, until the thunder (or the end of the rain) replaces it; it never slides off the brim and she never turns on her seat.
    leap = re.search(rf'\[aquatic\][^\n]*uuid={c2} t=(\d+)[^\n]* play huddle leap ', window)
    start = re.search(rf'\[aquatic\][^\n]*uuid={c2} t=(\d+)[^\n]* play kind=kid_brim_huddle start spot=brim [^\n]*reason=fear:rain huddle', window)
    if (leap is None) != (start is None):
        return f'c2 huddle half done (leap={bool(leap)} start={bool(start)})'
    if leap and not int(leap[1]) < int(start[1]) <= int(leap[1]) + 120:
        return f'c2 huddle did not start within 6 s of the leap (leap={leap[1]} start={start[1]})'
    ended = re.search(rf'\[aquatic\][^\n]*uuid={c2} t=(\d+)[^\n]* play kind=kid_brim_huddle end spot=brim result=DONE', window[start.end():]) if start else None
    if start and ended is None:
        return 'c2 huddle never ended'
    if ended and int(ended[1]) - int(start[1]) < 150:
        return f'c2 huddle lasted {int(ended[1]) - int(start[1])} ticks, too short to be seen'
    c1_hide, _ = find_tick(rf'\[choreo\][^\n]*uuid={c1} t=(\d+)[^\n]* beat=thunder_hide face=horrified line=afraid\b', window[m_c1_heard.end():])
    c2_hide, _ = find_tick(rf'\[choreo\][^\n]*uuid={c2} t=(\d+)[^\n]* beat=thunder_hide face=surprise line=thunder\b', window[m_c2_heard.end():])
    if c1_hide is None or c2_hide is None:
        return f'missing thunder_hide beat with exact face/line (c1={c1_hide} c2={c2_hide})'
    c1_calm, m_c1_calm = find_tick(rf'\[choreo\][^\n]*uuid={c1} t=(\d+)[^\n]* beat=thunder_calm face=\S+ line=none\b', window[m_c1_heard.end():])
    c2_calm, _ = find_tick(rf'\[choreo\][^\n]*uuid={c2} t=(\d+)[^\n]* beat=thunder_calm face=\S+ line=none\b', window[m_c2_heard.end():])
    if c1_calm is None or c2_calm is None:
        return f'missing thunder_calm beat after storm cleared (c1={c1_calm} c2={c2_calm})'
    if not (c2_calm < c1_calm):
        return f'bold c2 did not calm before timid c1 (c2={c2_calm} c1={c1_calm})'
    after_calm = window[m_c1_heard.end() + m_c1_calm.end():]
    a = _uuid_text('kid_boat_play', 'a')
    landed = re.search(rf'\[intent\][^\n]*uuid={a}[^\n]* end id=come_ashore result=DONE\b', window)
    clock = re.search(rf'\[family\][^\n]*uuid={a}[^\n]* child search clock started\b', window)
    # She must not call for young she watched go ashore instead of landing with them (or while still landing with them). Once the
    # landing is done and she has gone back aboard and left, the ordinary separation clock runs again if contact is not renewed.
    if clock is not None and (landed is None or clock.start() < landed.start()):
        return 'the captain raised a lost-child search for young she watched go ashore'
    if landed is not None:
        return None
    lifted_to_head = re.search(rf'\[aquatic\][^\n]* care transfer end kind=shelter_young child={c1} result=DONE released=true ground=false head=true\b', window[m_c1_heard.end():])
    if lifted_to_head:
        if not re.search(rf'\[aquatic\][^\n]*uuid={c1}[^\n]* play kind=hat_cradle start spot=head reason=head_dry\b', after_calm):
            return 'c1 sheltered on head did not resume head play after the storm passed'
    elif not re.search(rf'\[aquatic\][^\n]*uuid={c1}[^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle) start spot=brim\b', after_calm):
        return 'c1 did not return to brim play after the storm passed'


# The scripted pond strike's bolt carries this tag: the storm-clearing check reacts only to it, never to a natural or other bolt.
_KID_STRIKE = 'kid_boat_play_strike'

pond('kid_boat_play', '赤油在帽檐玩耍，打雷躲避', '赤油在帽檐玩耍，打雷躲避',
     '静水亲帽停在离岸十四格的水面，胆大的亲油坐在船长位置面朝船首，帽里没有木棍（她只能用辫子慢慢划）、有四份苹果；两只赤油都已学会短跳，个头小些的胆小那只在舱内（舱内能转身的位置只容得下它这么大）、胆大的在头顶，都已吃饱。'
     '舱内那只先跳上帽檐，辫子朝外对着水面拍水（亲油划桨时改成学划水）；头顶那只安静静坐。'
     '第 8 秒起天暗下雨：帽船露天，舱口和帽檐都淋得到雨，两只赤油都按自己淋到的雨躲——胆小的舱内那只先露出受惊表情说 `rain_run`，舱内还有它自己的空位，就跳回舱里缩身；亲油（沉稳的船长）淋到自己的耐雨量就转向岸边（她不等孩子的雷，赶紧带全家躲雨），头顶那只淋到雨而舱内容不下它：从她头顶跳到她无辫一侧的帽檐位，挨着她瑟瑟发抖（`kid_brim_huddle`），她改演护住它的 `boat_shelter` 并继续划向岸边、不在座位上转身；雷声里它在帽檐上躲雷，雷声过后雨还在则回到依偎；雨起后远处池塘水面真实落雷（不伤人不引火；亲油划离落点的快慢决定第几次重试落下）：两只听到雷声后按各自胆量改演受惊表情与台词，胆大那只仍在头顶缩身；落雷后约 5 秒转晴，雨一停，胆大那只先舒气平静；舱里的胆小那只按自己更长的雷声余量稍晚才平静。'
     '帽船靠岸停稳后两只先后跳上岸，亲油等它们离开后也跟着上岸，不为亲眼看着上岸的孩子起找娃警报（上岸以后她再出海离开时，按通常的亲子分隔规则：超过目击宽限仍没有重新看见或听见孩子才起找娃计时）。空手右击赤油看问候',
     '约 1 分钟；可按「附近落雷」再看受惊',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, friendliness=100, boldness=100,
         uuid=uid('kid_boat_play', 'a'), **pair_ready()),
      # 0.16: the cabin in front of the seated captain has a place where a young can turn round (hair included) up to about this
      # size; the default 0.18 newborn could only stand pressed to the bow wall there, so it is seated on the head instead.
      _aquatic_young('kid_boat_play', 'c1', bank_dx(1), 1, 'baby', 'a', boldness=20, childhood=CHILDHOOD_HOPPING, also=('crew',),
                     fam=_seat_family(.16, 22909, 36000)),
      _aquatic_young('kid_boat_play', 'c2', bank_dx(2), 2, 'baby', 'a', boldness=75, childhood=CHILDHOOD_HOPPING, also=('crew',)),
      # PD-09 (user 12-08): farther out and a bolder captain, so she rows home through the rain long enough for the huddle to be seen
      afloat_now('a', water_at(0, 14), True, sel_all('crew'), food=4, stick=False)],
     vantage=(-2, 2, -105, 16),
     late=['schedule function mcylab:util/weather_thunder 120t replace',
           # The strike retry lands the bolt once the boat has left the 8-block radius round the strike point; its twin check runs on
           # the very same ticks right after it (TimerQueue keeps same-tick order), sees the bolt it just summoned — tagged, so an
           # unrelated bolt can never end the storm — and schedules the clear 100 ticks after the actual clap, replacing this
           # fallback. The storm therefore outlasts the thunder whatever the captain's pace, and the sky clears well before the boat
           # lands (a storm still raining on the shore would send the landed young under cover). The fallback only fires if no
           # strike ever succeeds.
           'schedule function mcylab:util/weather_clear 1100t replace',
           Retry(f'execute positioned ~12 ~-1 ~ unless entity @e[distance=..8] run summon minecraft:lightning_bolt ~ ~ ~ {{Tags:["{_KID_STRIKE}"]}}',
                 sel('a'), tries=16, every=50, first=300),
           Retry(f'execute if entity @e[type=minecraft:lightning_bolt,tag={_KID_STRIKE},distance=..96] run schedule function mcylab:util/weather_clear 100t replace',
                 sel('a'), tries=16, every=50, first=300)],
     note='日志：舱内赤油自己 hop 上帽檐 → [aquatic] play kind=kid_brim_splash start spot=brim reason=brim_water braid_out=true（亲油在划桨时是 kind=kid_mimic_paddle reason=captain_paddle，两者都是水上动作）'
          '→ 头顶那只 play kind=hat_cradle start spot=head reason=head_dry（静坐，不做水上动作）。'
          '第 8 秒转雷暴（起雨预警）：帽船露天，帽檐那只先按自己淋到的雨受惊，[aquatic] rain reaction（teary/rain_run）→ [choreo] beat=rain_hide→ 舱内还有它的空位，play return inside place=cabin reason=fear:rain 后跳回舱里缩身；亲油自己的 rain reaction（neutral/rain_run，reason=ashore）与 start id=come_ashore 同刻，头顶那只 play huddle leap（reason=fear:rain）→ play kind=kid_brim_huddle start spot=brim ... huddle，至少持续 150 tick（一整圈 7.2 秒），随后雷声里 play kind=kid_hide_behind start spot=brim reason=fear:thunder。'
          '雨起后池塘远水真实落雷（重试从 late+300 起每 50 tick 一次，共 16 次，召出的落雷带 kid_boat_play_strike 标签；同一 tick 紧随其后的检查只认这枚标签落雷，看到它就在 100 tick 后转晴，别处的落雷不算，最迟一次尝试后的 late+1100 兜底）：[weather] thunder clap heard via=HEARD|SAW（共享感知层）→ 躲雨改成躲雷，[choreo] beat=thunder_hide（胆小 horrified/afraid，胆大 surprise/thunder）'
          '→ 帽檐那只舱内有空位时 play return inside place=cabin reason=fear:thunder，再 play kind=kid_hide_behind start spot=cabin；舱内无位且 head=free 时先在帽檐缩身，亲油 shelter_young → carry lowering clip=braid_head_set → seat landed place=HEAD，随后在头顶缩身。'
          '雨停转晴：头顶那只先按自己较短的雷声余量平静（happy）；舱里的胆小那只按更长的雷声余量（胆量越小越久）稍晚再平静（closed_smile）。'
          '帽船靠岸停稳后两只先后跳上岸，亲油等它们离开后跟着上岸（come_ashore result=DONE），不留下看着孩子上岸自己却划走的空档，也不为亲眼看着上岸的孩子起找娃警报（找娃计时如出现在 come_ashore DONE 之后，是她再出海离开、过了头数宽限的宽限期：不超过 HeadcountMath.grace 的近期目击窗，只有靠共享 Senses 重新看见或听见孩子才续上）。'
          '读 hat.float 的 play：各类演出开始次数、fear_* 原因次数；body.attach 看实际帽内坐标。点击赤油与点击空帽檐不同：前者问候，后者摇船；准备入座不算行为成功。' + _DESIRE_NOTE,
     reads=[('附近落雷', f'execute positioned ~12 ~-1 ~ unless entity @e[distance=..8] run summon minecraft:lightning_bolt ~ ~ ~ {{Tags:["{_KID_STRIKE}"]}}'),
            ('读舱内赤油动作与点击', f'yukkuri status {sel("c1")} raw'), ('读头顶赤油', f'yukkuri status {sel("c2")} raw'),
            ('读演出与受惊计数', f'yukkuri status {sel("a")} raw'), ('读帽子乘员', f'data get entity {_HAT} Riders')],
     capture=dict(shots=(1, 40, 2400), sequences=((40, 2400, 4),), observe=False,
                  views={'port': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(1.15, .55, -.75)),
                         'starboard': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(-1.15, .55, .75))}),
     smoke=dict(ticks=1800,
                expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true[^\n]*young=2\b',
                        r'\[hat\][^\n]* scenario place [^\n]*place=CABIN\b',
                        r'\[hat\][^\n]* scenario place [^\n]*place=HEAD\b',
                        r'\[aquatic\][^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle) start spot=brim [^\n]*braid_out=true\b',
                        r'\[aquatic\][^\n]* play kind=hat_cradle start spot=head reason=head_dry\b',
                        r'\[aquatic\][^\n]* rain reaction [^\n]*line=rain_run [^\n]*wetness=[1-9]\d* [^\n]*boldness=',
                        # PD-09: the soaked captain hurries ashore on the same evaluation as her rain reaction (the weather pull is a danger-class desire)
                        rf'\[aquatic\][^\n]*uuid={_uuid_text("kid_boat_play", "a")} t=\d+[^\n]* rain reaction [^\n]*reason=ashore\b',
                        rf'\[intent\][^\n]*uuid={_uuid_text("kid_boat_play", "a")} t=\d+[^\n]* start id=come_ashore\b[^\n]* weather=70',
                        rf'\[intent\][^\n]*uuid={_uuid_text("kid_boat_play", "a")} t=\d+[^\n]* end id=come_ashore result=DONE\b',
                        r'\[aquatic\][^\n]* play return inside [^\n]*place=cabin reason=fear:rain\b',
                        r'\[aquatic\][^\n]* play (?:kind=kid_hide_behind start spot=head reason=fear:rain|kind=hat_cradle end spot=head result=(?:DONE|INTERRUPTED) fear=rain|huddle leap [^\n]*reason=fear:rain)\b',
                        # PD-09 (user 12-08): the head rider the cabin cannot take leaps to the brim and huddles against her
                        r'\[aquatic\][^\n]* play huddle leap [^\n]*reason=fear:rain\b',
                        r'\[aquatic\][^\n]* play kind=kid_brim_huddle start spot=brim [^\n]*reason=fear:rain huddle\b',
                        r'\[weather\][^\n]* thunder clap heard distance=\d+ via=(?:HEARD|SAW)\b',
                        r'\[choreo\][^\n]* beat=thunder_hide face=horrified line=afraid\b',
                        r'\[choreo\][^\n]* beat=thunder_hide face=surprise line=thunder\b',
                        r'\[aquatic\][^\n]* play kind=kid_hide_behind start spot=\w+ reason=fear:thunder\b',
                        r'\[aquatic\][^\n]*(?: play (?:return inside [^\n]*place=cabin|stays on brim [^\n]*cabin=none head=none|kind=kid_hide_behind start spot=cabin) [^\n]*reason=fear:thunder\b| care transfer end kind=shelter_young [^\n]*result=DONE released=true [^\n]*head=true)',
                        r'\[aquatic\][^\n]* play kind=kid_hide_behind end [^\n]*result=DONE\b',
                        r'\[choreo\][^\n]* beat=thunder_calm face=\S+ line=none\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled into remains', r'\[aquatic\][^\n]* play fall_in\b',
                        r'\[hat\][^\n]* capsized\b', r'damage cause=(?:inFire|onFire|lightningBolt)\b', r'\bon_fire\b',
                        r'\[aquatic\][^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle) start spot=head\b',
                        r'\[aquatic\][^\n]* play kind=kid_hide_behind end result=(?:EXHAUSTED|LOST)\b'],
                verify=kid_play_shelter,
                readout=[f'yukkuri status {sel("a")} raw', f'yukkuri status {sel("c1")} raw',
                         f'yukkuri status {sel("c2")} raw', f'data get entity {_HAT} Riders']))


def rain_ashore_result(window):
    """A captain soaked by the rain takes her hull and her newborn ashore on her own wetness; on land the shared
    weather arbiter takes her under the bank tree and settles her there."""
    a, c1 = _uuid_text('rain_ashore', 'a'), _uuid_text('rain_ashore', 'c1')
    prompt = rain_ashore_prompt(window, a)
    if prompt:
        return prompt
    if not re.search(rf'\[status\][^\n]*uuid={a}[^\n]*come_ashore:70\([^)]*weather=70\b[^)]*rain=true\b', window):
        return 'the captain never wanted the bank on her own rain wetness'
    started = re.search(rf'\[intent\][^\n]*uuid={a}[^\n]* start id=come_ashore\b[^\n]* top=\[come_ashore:70\b[^\n]* weather=70\b', window)
    if started is None:
        return 'the soaked captain never started the rain landing'
    landed = re.search(rf'\[intent\][^\n]*uuid={a}[^\n]* end id=come_ashore result=DONE\b', window[started.end():])
    if landed is None:
        return 'the rain landing never completed'
    landing = window[started.end(): started.end() + landed.start()]
    # A newborn hops from birth: it leaves the hull by its own hop. A hop the crowded brim refuses (NO_ROOM: no room to turn) or a bank
    # beyond its reach from any brim is the geometry's answer, and then she takes it ashore herself; never a brim walk.
    hopped = re.search(rf'\[action\][^\n]*uuid={c1}[^\n]* end id=hop outcome=DONE\b', landing)
    carried = re.search(rf'(?:\[action\][^\n]*uuid={c1}[^\n]* end id=hop outcome=BLOCKED reason=NO_ROOM\b|\[aquatic\][^\n]*uuid={c1}[^\n]* hop ashore unavailable\b)[\s\S]*'
                        rf'\[family\][^\n]*uuid={a}[^\n]* carry grip [^\n]*uuid={c1}\b', landing)
    if not hopped and not carried:
        return 'the newborn neither hopped off the hull nor was taken ashore after a refused hop on the rain landing'
    if re.search(rf'\[family\][^\n]*uuid={a}[^\n]* brim lift child={c1}\b[^\n]* walk=[1-9]', window):
        return 'the newborn was walked along the brim instead of hopping'
    if not re.search(rf'\[action\][^\n]*uuid={a}[^\n]* end id=take_prop outcome=DONE\b', landing):
        return 'the captain did not take her hat back after the rain landing'
    after = window[started.end() + landed.end():]
    cover = re.search(rf'\[weather\][^\n]*uuid={a}[^\n]*cover chosen pos=(-?\d+),\s*(-?\d+),\s*(-?\d+) depth=\d+ preferred=', after)
    # A hull docked already under a roof lands her already dry: the response then ends on the spot with no cover chosen
    # (cover=null); the settled stand below is judged the same either way.
    if cover is not None:
        if not (-160 <= int(cover.group(1)) <= -156 and 310 <= int(cover.group(3)) <= 314):
            return f'the captain chose an open stand at {cover.group(1)},{cover.group(3)}, not the bank tree'
        if not re.search(rf'\[weather\][^\n]*uuid={a}[^\n]* shelter response started [^\n]*cover=', after):
            return 'the land weather response never started for the captain'
    settled = re.search(rf'\[weather\][^\n]*uuid={a}[^\n]* shelter response ended [^\n]*at=(-?\d+),\s*(-?\d+),\s*(-?\d+)', after)
    if settled is None and cover is None and not re.search(rf'\[weather\][^\n]*uuid={a}[^\n]* shelter response started', after):
        # A landing already under the tree needs no response: she stays dry there. Her last logged stand is judged the same way.
        stands = list(re.finditer(rf'uuid={a} t=\d+ dim=\S+ pos=(-?\d+),\s*(-?\d+),\s*(-?\d+)\s', after))
        settled = stands[-1] if stands else None
    if settled is None:
        return 'the captain never settled on her covered stand'
    if not (-160 <= int(settled.group(1)) <= -156 and 310 <= int(settled.group(3)) <= 314):
        return f'the captain walked out of the tree cover and settled at {settled.group(1)},{settled.group(3)}'
    if re.search(rf'\[intent\][^\n]*uuid={a}[^\n]* start id=set_out\b', after):
        return 'the captain started set_out again while it was still raining'
    return None


pond('rain_ashore', '雨中湿透的亲油把全家带上岸躲雨', '雨中湿透的亲油把全家带上岸躲雨',
     '雨天，胆小的亲油一开始是干的，和一只刚出生的赤油坐在近岸水面的帽船上，帽里有木棍和四份苹果。雨还在下，亲油按自己淋到的雨（`status/RainShelter` 的区间，不是固定数）露出受惊表情、生出去岸的欲望（`wet_need` 压过水上闲游）：把帽靠到最近岸，刚出生的赤油天生会跳，自己小跳上岸（不在帽檐上平移；离岸稍远、跳不过去时由亲油带着一起跳上岸），她收回帽子戴上。上陆后共享的陆上避雨（`status/Reactions`）把湿透的她带到岸边树冠下的干地，在树下安顿（WAIT 30 刻）；雨还下着，她只走干地，不踏回雨里',
     '约 1 分钟',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, boldness=25,
         uuid=uid('rain_ashore', 'a'), **pair_ready()),
      _aquatic_young('rain_ashore', 'c1', bank_dx(1), 1, 'baby', 'a', childhood=_FED_NEWBORN, also=('crew',),
                     fam=_seat_family(.16, 22909, 36000)),
      afloat_now('a', water_at(4, 2), True, sel_all('crew'), food=4, stick=True)],
     env={'time': 'noon', 'weather': 'rain'}, vantage=(-6, 6, -90),
     note='日志：亲油胆小（耐雨量约 0.8），一开始是干的，淋到第一批雨滴（湿度 1.5）就过了自己的耐雨量：[status] aquatic.desire 的 come_ashore 出现 weather=70、rain=true（旧的固定 60 要淋近 800 tick，场景里等不到）→ '
          '[aquatic] rain reaction … reason=ashore（亲油自己的受惊表情与台词）→ [intent] start id=come_ashore → paddle 到最近的岸 → [action] end id=hop（刚出生的赤油自己小跳上岸，`brim lift` 的 walk 不大于 0）→ '
          '[action] end id=take_prop（收回帽子戴上）→ [intent] end id=come_ashore result=DONE → 上陆后 [weather] shelter response started / '
          'cover chosen（树冠下的干地）→ 在树下 settle（WAIT 30 刻后 response ended，at 仍是树冠格）。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读赤油', f'yukkuri status {sel("c1")} raw'),
            ('读帽子乘员', f'data get entity {_HAT} Riders')],
     smoke=dict(ticks=1200,
                expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true[^\n]*young=1\b',
                        r'\[status\][^\n]*come_ashore:70\([^)]*weather=70\b',
                        r'\[intent\][^\n]* start id=come_ashore\b',
                        r'\[intent\][^\n]* end id=come_ashore result=DONE\b',
                        r'\[aquatic\][^\n]* rain reaction [^\n]*line=rain_run [^\n]*wetness=[1-9]\d* [^\n]*reason=ashore\b',
                        ],
                # the newborn's hop or braid ride, the captain's hat, the cover and the settled stand are judged by uuid in rain_ashore_result
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled into remains',
                        r'\[intent\][^\n]* end id=come_ashore result=(?:EXHAUSTED|BLOCKED|NO_PROGRESS)\b',
                        r'\[action\][^\n]* end id=await outcome=BLOCKED[^\n]* why=boat_drift\b',
                        r'\[intent\][^\n]* start id=set_out\b',
                        r'\[hat\][^\n]* capsized\b'],
                verify=rain_ashore_result,
                readout=[f'yukkuri status {sel("a")} raw', f'yukkuri status {sel("c1")} raw']))

def _own_hat_stack(scene, slot):
    """The aquatic hat item as it leaves its owner (``AccessoryItem.markSource``): the stack records who it left."""
    return ('{id:"mcyukkuri:marisa_aquatic_hat",count:1,components:{"minecraft:custom_data":'
            f'{{Variant:"marisa",SourceModel:"marisa",Owner:{uuid_nbt(uid(scene, slot))},HatScale:1.4f}}}}}}')


def rain_hat_fetch_result(window):
    a = _uuid_text('rain_hat_fetch', 'a')
    started = re.search(rf'\[headwear\][^\n]*uuid={a}[^\n]* loose accessory retrieval started item=', window)
    if started is None:
        return 'the hatless owner never set out for her own hat lying in the rain'
    if not re.search(rf'\[headwear\][^\n]*uuid={a}[^\n]* custody LOST -> WORN why=received\b', window[started.end():]):
        return 'she never took her own hat back'
    return None


_FETCH_X = bank_dx(-3) - 6
pond('rain_hat_fetch', '雨里去捡自己掉在地上的帽子', '雨里去捡自己掉在地上的帽子',
     '雨天，没有帽子的亲油（胆小，平时不愿踏进雨里）站在一小块屋檐下，朝东望得见四格外的雨地里躺着她自己的帽子（物品，记着是她的）。去拿自己的饰品对油库是很高的事：她看见帽子就走进雨里取回，不被「保持干燥」拦住，叼起戴上。别的油的帽子她不当成自己的',
     '约 20 秒',
     [yk('marisa', _FETCH_X, -3, 'a', aquatic=True, accessory=False, yaw=-90, boldness=30, uuid=uid('rain_hat_fetch', 'a'), **pair_ready()),
      box(_FETCH_X - 1, 2, -4, _FETCH_X + 1, 2, -2, 'minecraft:oak_planks'),
      f'summon minecraft:item ~{_FETCH_X + 4.5} ~.05 ~{-3 + .5} {{Tags:["scn","{tag("hat")}"],PickupDelay:0s,Motion:[0d,0d,0d],'
      f'Item:{_own_hat_stack("rain_hat_fetch", "a")}}}'],
     env={'time': 'noon', 'weather': 'rain'}, vantage=(-4, 5, 180, 14),
     note='日志：[headwear] loose accessory retrieval started item=（她自己看见帽子，经共享感知层）→ 走进雨地，不出现 `weather` 拒绝 → [headwear] received loose accessory → custody LOST -> WORN why=received。'
          '帽子物品的数据里记着 Owner（离开头顶时记下）；准备放帽不算行为成功。',
     reads=[('读亲油', f'yukkuri status {sel("a")} raw')],
     smoke=dict(ticks=600,
                expect=[r'\[headwear\][^\n]* loose accessory retrieval started item=',
                        r'\[headwear\][^\n]* received loose accessory ',
                        r'\[headwear\][^\n]* custody LOST -> WORN why=received\b'],
                forbid=[r'\[headwear\][^\n]* loose accessory unreachable', r'\[headwear\][^\n]* loose accessory retrieval ended',
                        r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled into remains'],
                verify=rain_hat_fetch_result,
                readout=[f'yukkuri status {sel("a")} raw']))


def own_hat_placed_result(window):
    a = _uuid_text('own_hat_placed', 'a')
    seen = re.search(rf'\[hat\][^\n]*uuid={a}[^\n]* recognised own placed hat hat=', window)
    if seen is None:
        return 'the hatless owner never knew her own hat set down on the water'
    if not re.search(rf'\[headwear\][^\n]*uuid={a}[^\n]* custody LOST -> DEPLOYED why=recognised\b', window[:seen.end()]):
        return 'recognising the hat did not make it her set-down hat again'
    # her set-down hat floats upright, so the ordinary owner life takes it as her boat: she brings it in and boards it
    if not re.search(rf'\[hat\][^\n]* boarded rider={a} own=true\b', window[seen.end():]):
        return 'she never took her recognised hat back as her boat'
    return None


pond('own_hat_placed', '玩家放在水面的帽子，亲油认得是自己的', '玩家放在水面的帽子，亲油认得是自己的',
     '没有帽子的水生亲油站在岸边，约三格外的水面上漂着一顶空帽（玩家右键水面放下的，帽子的数据里记着它原是这只亲油的）。她看见了就认出是自己的帽子，帽子重新成为她放在水上的帽（`HatCustody` 回到 DEPLOYED），走上现有的出航路径：岸边拨水把帽引近、跳上自己的帽船（帽子是漂在水上的空帽，不倒扣，她取回的是自己的帽船）。别的油看见这顶帽只当是一顶帽子',
     '约 20–40 秒',
     [captain(dx=bank_dx(0), accessory=False, uuid=uid('own_hat_placed', 'a')),
      f'summon mcyukkuri:placed_hat ~{bank_dx(0) + 3.7} ~-.11 ~.5 {{Tags:["scn","{tag("hat")}"],HullForm:"cone_basin",HullScale:1.4f,'
      f'State:"CRADLE",Role:"SELF",Accessory:{_own_hat_stack("own_hat_placed", "a")}}}'],
     note='这顶帽的数据里没有帽主实体（玩家放下的空帽），帽主是物品里记的 Owner：她经共享感知层看见它才认出（[hat] recognised own placed hat），随后走现有的出航（[intent] set_out，岸边拨水 [action] beckon 把帽引近）直到 [hat] boarded … own=true。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=2400,
                expect=[r'\[hat\][^\n]* recognised own placed hat hat=',
                        r'\[headwear\][^\n]* custody LOST -> DEPLOYED why=recognised\b',
                        r'\[intent\][^\n]* end id=set_out result=DONE\b',
                        r'\[hat\][^\n]* boarded rider=\S+ own=true\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled into remains', r'\[body\][^\n]* cause=drown'],
                verify=own_hat_placed_result, readout=[f'yukkuri status {sel("a")} raw', f'data get entity {_HAT} Pos']))

def boat_toilet_result(window):
    """Every stool leaves the body's own rear (the release point is the drawn stool, inside the rim for the hollow), really comes down
    in the water outside the rim when the clip ends, and the young goes back into the hollow afterwards."""
    drops = re.findall(r'uuid=(\S+)[^\n]* boat_toilet dropped hat=\S+ place=(\w+) at=[^\n]*? release_distance=([\d.]+)/([\d.]+)'
                       r' push=([\d.]+) lands=[^\n]*? land_distance=([\d.]+)/[\d.]+', window)
    if len({d[0] for d in drops}) < 2:
        return f'expected the owner and the young to relieve themselves, got {len(drops)} drop(s)'
    landed = {who: (float(at), float(rim), wet == 'true')
              for who, at, rim, wet in re.findall(r'uuid=(\S+)[^\n]* boat_toilet stool hat=\S+ at=[^\n]*? hull_distance=([\d.]+)/([\d.]+)'
                                                  r' in_water=(\w+)', window)}
    for who, place, release, rim, push, plan in drops:
        if float(plan) < float(rim):
            return f'{who} planned its stool to come down inside the rim ({plan} < {rim})'
        if who not in landed:
            return f'{who} released a stool that was never seen after the clip'
        at, edge, wet = landed[who]
        # The real item, not the plan: where vanilla item motion actually took it by the clip's end.
        if at < edge or not wet:
            return f'{who} stool ended at {at:.2f} of rim {edge:.2f} in_water={wet}'
        # From the hollow the rear is well inside the rim: the stool has to fly out, never be placed outside.
        if place == 'cabin' and not (float(release) < float(rim) and float(push) > 0):
            return f'{who} released at {release} of rim {rim} with push {push}: not from the body in the hollow'
    if not any(place == 'brim' for _, place, *_ in drops):
        return 'the young never relieved itself on the brim'
    if not any(place == 'cabin' for _, place, *_ in drops):
        return 'the owner never relieved herself from the hollow'
    if not re.search(r'\[aquatic\][^\n]* boat_toilet back [^\n]*place=cabin', window):
        return 'the young stayed on the brim after relieving itself'
    return None


pond('boat_toilet', '帽船上朝帽外排便', '帽船上朝帽外排便',
     '亲油坐在静水上的帽船里，帽里有一只会跳的赤油，两只的膀胱都已很满。亲油在舱里转身，把屁股朝向帽外的水面撅起来排便，粪便落进帽外的水里；赤油先跳到亲油前方的帽檐上，转身朝外撅起屁股排便，之后回到舱里。',
     '几秒内就开始，约 20 秒看完',
     [captain(dx=bank_dx(0), bladder=92, uuid=uid('boat_toilet', 'a')),
      # 0.16: the cabin in front of the seated captain has a turn-round place only up to about this size (as in kid_boat_play); the
      # default 0.18 newborn is seated on her head instead, where it never goes to the brim to relieve itself.
      _aquatic_young('boat_toilet', 'c1', bank_dx(1), 1, 'baby', 'a', childhood=CHILDHOOD_HOPPING, bladder=90,
                     fam=_seat_family(.16, 22909, 36000)),
      afloat_now('a', water_at(0, 3), True, sel('c1'), food=4, stick=True)],
     note='日志：[aquatic] boat_toilet turn（rear_out 是朝水的方向）→ boat_toilet dropped place=cabin|brim at=… release_distance=出粪点/船沿（就是画面上屁股排出的位置，舱内 < 船沿）push=推出速度 lands=… land_distance=落水点/船沿 air_ticks=飞行 tick'
          ' → boat_toilet stool at=… hull_distance=动作结束时粪便的实际位置/船沿 in_water=true（≥ 船沿且在水里才是落到帽外水中）→ boat_toilet back place=cabin → [needs] relieved source=boat bladder=前 -> 后；'
          '赤油先有 hop 上帽檐，place=brim，排完再跳回舱内。读 hat 乘员与膀胱数值。粪便是真实掉落物，落点在水里；准备入座不算行为成功。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读子油', f'yukkuri status {sel("c1")} raw'), ('读帽子乘员', f'data get entity {_HAT} Riders'),
            ('读水上物品', 'execute as @e[type=minecraft:item,distance=..48] run data get entity @s Pos')],
     # Side views of the hull: the owner raises her rear and the stool flies over the stern rim (ticks 1-40); the young does the same on
     # the bow brim (about 40-80); one frame a tick so the few-tick flights are seen. The wide view goes first (the first view's opening
     # frames can stall while the client loads); port shows her left profile, bow looks from off the bow quarter at the young's hop out,
     # its raised rear and its stool.
     capture=dict(shots=(1, 200), sequences=((2, 110, 1),), observe=False,
                  views={'wide': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(3.2, 1.3, 0)),
                         'port': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(1.5, .55, 0)),
                         'bow': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(1.1, .45, 1.5))}),
     smoke=dict(ticks=1800, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true[^\n]*young=1\b',
                                   r'\[aquatic\][^\n]* boat_toilet turn [^\n]*place=brim',
                                   r'\[aquatic\][^\n]* boat_toilet dropped [^\n]*place=brim',
                                   r'\[needs\][^\n]* relieved source=boat\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled', r'\[hat\][^\n]* capsized\b',
                        r'\[aquatic\][^\n]* boat_toilet refused\b'],
                verify=boat_toilet_result,
                readout=[f'yukkuri status {sel("a")} raw', f'yukkuri status {sel("c1")} raw', f'data get entity {_HAT} Riders']))

_BORED_DANCER = dict(friendliness=95, boldness=85, extra='YukkuriDailyLife:{Boredom:100,Affection:0}')


def _boat_dance_clips(trace, who):
    """The animations the dense trace sampled for ``who``: the boat dance clip played, and never the standing rump_dance aboard."""
    clips = {animation for _, _, animation in _clips(trace, who)}
    if not trace:
        return 'no dense trace to read the clip from'
    if 'boat_rump_dance' not in clips:
        return f'{who} never played boat_rump_dance (saw {sorted(clips)})'
    if 'rump_dance' in clips:
        return f'{who} played the standing rump_dance in the hull'
    return None


def _gate_face_problem(window):
    """E3: the face gate never presses a face down to the work face pursed: a smile held below a low falls to a calmer look."""
    gated = re.findall(r'\[face\][^\n]* gated want=(\S+) shown=(\S+)', window)
    print(f'FACES gate: {len(gated)} substitutions {gated[:6]}', flush=True)
    if bad := [row for row in gated if row[1] == 'pursed']:
        return f'the face gate pressed {bad[0][0]} to the work face pursed ({len(bad)} substitutions): {bad[:4]}'
    return None


def rump_dance_boat_result(window, trace):
    """The captain danced in her hull (the boat clip), let go mid-dance and her stool flew out over the rim into the water."""
    a = _uuid_text('rump_dance_boat', 'a')
    start = re.search(rf'uuid={a} [^\n]*boat_dance start ', window)
    if not start:
        return 'the captain never began the boat dance'
    after = window[start.end():]
    if not re.search(rf'uuid={a} [^\n]*boat_dance loosened ', after):
        return 'the captain danced but never let go'
    drop = re.search(rf'uuid={a}[^\n]* boat_toilet dropped hat=\S+ place=(\w+) [^\n]*? push=([\d.]+) [^\n]*? land_distance=([\d.]+)/([\d.]+)', after)
    if not drop:
        return 'no stool released by the boat toilet after the dance began'
    if drop[1] != 'cabin' or float(drop[2]) <= 0 or float(drop[3]) < float(drop[4]):
        return f'the stool was not thrown from the hollow to beyond the rim: {drop.group(0)}'
    stool = re.search(rf'uuid={a}[^\n]* boat_toilet stool hat=\S+ at=[^\n]*? hull_distance=([\d.]+)/([\d.]+) in_water=(\w+)', after)
    if not stool or float(stool[1]) < float(stool[2]) or stool[3] != 'true':
        return f'the stool did not end in the water outside the rim: {stool and stool.group(0)}'
    return _boat_dance_clips(trace, a) or _dance_face_problem(trace, a) or _gate_face_problem(window)


pond('rump_dance_boat', '帽船上摇臀舞：脸埋帽里、屁股翘出帽沿', '帽船上摇臀舞，憋不住朝帽外拉',
     '开朗、无聊又毫无自制力的水生魔理沙坐在静水上的帽船里，帽檐上坐着她的一只子油，她肚子里有存货（还没到要上厕所的程度）：她在舱里前扑，把脸埋进帽里、屁股撅过帽沿平面左甩甩右甩甩，帽船跟着轻轻摇，帽檐上的子油不会被甩出去，帽船也不会翻；摇着摇着憋不住，坐回去转身把屁股朝向帽外的水面，粪便飞过帽沿落进水里，不落进帽里。',
     '约 40 秒',
     [captain(dx=bank_dx(0), bladder=66, self_control=0, uuid=uid('rump_dance_boat', 'a'), **_BORED_DANCER),
      _aquatic_young('rump_dance_boat', 'c1', bank_dx(1), 1, 'child', 'a'),
      afloat_now('a', water_at(0, 3), True, sel('c1'), food=4, stick=True)],
     note='日志：[daily] seated dance begun → [aquatic] boat_dance start shows=…（跳几遍由热衷度定）→ 每 20 tick 一次憋不住的判定 → [aquatic] boat_dance loosened → '
          'boat_toilet turn → boat_toilet dropped place=cabin … land_distance=落水点/船沿 → boat_toilet stool … in_water=true → boat_dance end reason=loosened。'
          '帽船随舞者左右多摇约 5°（绕她自己的前后轴，不计入摇船次数），不会 capsized，帽檐上的子油不会 fall_in（scenario place … place=BRIM）。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读帽子', f'data get entity {_HAT}')], protagonists=['a'],
     capture=dict(shots=(1, 200), sequences=((40, 200, 2),), observe=False,
                  views={'stern': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(-1.6, .9, 0)),
                         'port': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(0, .7, 1.6))}),
     smoke=dict(ticks=1200, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true[^\n]*young=1\b',
                                   rf'\[daily\][^\n]*uuid={_uuid_text("rump_dance_boat", "a")} [^\n]*seated dance begun ',
                                   rf'\[aquatic\][^\n]*uuid={_uuid_text("rump_dance_boat", "a")} [^\n]*boat_dance end [^\n]*reason=loosened'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled', r'\[hat\][^\n]* capsized\b',
                        r'\[aquatic\][^\n]* play fall_in ', r'\[aquatic\][^\n]* boat_toilet refused\b'],
                verify=rump_dance_boat_result, verify_trace=True,
                readout=[f'yukkuri status {sel("a")} raw', f'data get entity {_HAT} Riders']))


def rump_dance_boat_carrying_result(window, trace):
    """The baby rode on her head the whole time and her leisure asked for the dance, which the child on her body refused."""
    a = _uuid_text('rump_dance_boat_carrying', 'a')
    if re.search(rf'uuid={a} [^\n]*(?:boat_dance start|seated dance begun)', window):
        return 'the captain danced with a child on her head'
    if not re.search(rf'\[daily\][^\n]*uuid={a} [^\n]*seated dance withheld reason=carrying ', window):
        return 'no record that the child on her head kept her from the dance'
    return None


pond('rump_dance_boat_carrying', '帽船上头顶有孩子：不摇臀', '头顶背着孩子不摇臀',
     '同样开朗、无聊、想跳舞的水生魔理沙坐在帽船里，一只还不会跳的赤油坐在她头顶上：身上挂着孩子，她不跳摇臀舞（陆地种同样）；舱里或帽檐上坐着的孩子不算挂在身上。',
     '约 30 秒',
     [captain(dx=bank_dx(0), self_control=20, uuid=uid('rump_dance_boat_carrying', 'a'), **_BORED_DANCER),
      _aquatic_young('rump_dance_boat_carrying', 'c1', bank_dx(1), 1, 'baby', 'a'),
      afloat_now('a', water_at(0, 3), True, sel('c1'), food=4, stick=True)],
     note='日志：[hat] scenario place … place=HEAD（赤油在她头顶）→ [daily] seated dance withheld reason=carrying；不应出现 seated dance begun 或 boat_dance start。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读帽子乘员', f'data get entity {_HAT} Riders')],
     smoke=dict(ticks=600, expect=[r'\[hat\][^\n]* scenario place [^\n]*place=HEAD\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled', r'\[hat\][^\n]* capsized\b'],
                verify=rump_dance_boat_carrying_result, verify_trace=True,
                readout=[f'yukkuri status {sel("a")} raw', f'data get entity {_HAT} Riders']))

pond('shore_family', '饿了带孩子划回岸边', '饿了带孩子划回岸边',
     '亲油和一只子油在离岸 3 格的帽子上，帽里有木棍、没有粮，水上也没有吃的，岸边草地上放着一个苹果；亲油已经饿了：她划回岸边；子油站在帽檐上，船靠岸后自己跳上干地，亲油也上岸，空帽留在岸边泊着不收，走去吃那个苹果，不往内陆游荡找草（她不吃陆地草）',
     '约 1 分钟',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, nutrition=35, energy=100, hygiene=100),
      item('minecraft:apple', 1, bank_dx(0) - 7, 0, 'food'),
      yk('marisa', bank_dx(1), 1, 'c1', aquatic=True, fam=_seat_family(), childhood=CHILDHOOD_CRAWLING_READY, yaw=-90,
         uuid=uid('shore_family', 'c1'), **pair_ready()),
      afloat_now('a', water_at(0, 3), True, sel('c1'), stick=True)],
     note='饥饿只在岸上有她的食物时才拉她回岸（come_ashore 的 why 中 land_food=true）。日志 come_ashore → paddle → 子油 hop（dismount cause=hop_takeoff）先上干地 → 亲油 hop → [meal] swallowed item=minecraft:apple（空帽留在岸边泊着，不收：岸上做事不必收帽）。'
          '头顶座位只给赤油坐（PlacedHatEntity.places），这只子油会跳、站在帽檐上，自己跳上干地；观察子油与亲油都真实离帽，空船留在水边。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读子油', f'yukkuri status {sel("c1")} raw'), ('读帽子', f'data get entity {_HAT}')],
     capture=dict(shots=(1, 40, 600), sequences=((170, 260, 3),)),
     smoke=dict(ticks=1800, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*young=1\b',
                                   rf'uuid={_uuid_text("shore_family", "c1")}[^\n]* dismount [^\n]*cause=hop_takeoff'
                                   rf'[\s\S]*\[action\][^\n]*uuid={_uuid_text("shore_family", "c1")}[^\n]* end id=hop outcome=DONE',
                                   # The empty hull is left moored where it lies while she walks to the apple: nothing is taken up
                                   # between the landing and the meal.
                                   r'\[intent\][^\n]* end id=come_ashore result=DONE\b(?:(?!\[action\][^\n]* id=take_prop)[\s\S])*?\[meal\][^\n]* swallowed item=minecraft:apple\b',
                                   r'\[intent\][^\n]* start id=come_ashore [^\n]*land_food=true\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[intent\][^\n]* end id=come_ashore result=EXHAUSTED\b',
                        r'\[forage\][^\n]* food search started\b'],
                readout=[f'yukkuri status {sel("a")} raw', f'yukkuri status {sel("c1")} raw']))


def _rest_aboard_order(window):
    """Energy gives out before the bank does (inv-afloat-weak-starve): she cannot make any stand, gives up the landing, rests on
    her moored hull instead of drifting there starving, wakes and only then tries the bank again and eats. Never the same order
    read from a different body: the window has one actor."""
    a = _uuid_text('rest_aboard', 'a')
    steps = [
        ('started come_ashore hungry', rf'\[intent\][^\n]*uuid={a}[^\n]* start id=come_ashore [^\n]*land_food=true'),
        ('gave up the first landing exhausted', rf'\[intent\][^\n]*uuid={a}[^\n]* end id=come_ashore result=EXHAUSTED'),
        ('asked for the carrier rest', rf'\[aquatic\][^\n]*uuid={a}[^\n]* rest_aboard asked'),
        ('lay down for the full sleep', rf'\[sleep\][^\n]*uuid={a}[^\n]* begin source=fatigue full=true [^\n]*carrier=true'),
        ('woke rested', rf'\[sleep\][^\n]*uuid={a}[^\n]* end source=fatigue full=true cause=rested'),
        ('landed once awake', rf'\[intent\][^\n]*uuid={a}[^\n]* end id=come_ashore result=DONE'),
        ('ate the apple ashore', rf'\[meal\][^\n]*uuid={a}[^\n]* swallowed item=minecraft:apple\b'),
    ]
    pos = 0
    for name, pattern in steps:
        found = re.search(pattern, window[pos:])
        if found is None:
            return f'{name}: not logged ({pattern[-60:]})'
        pos += found.end()
    return None


pond('rest_aboard', '体力耗尽上不了岸：先在停稳的帽船上歇一会，醒来再上岸', '体力耗尽上不了岸：先在停稳的帽船上歇一会，醒来再上岸',
     '亲油坐在离岸 3 格的自己帽船里，帽里没有木棍（赤手划水体力耗得更快）；体力只有 22，已经饿了，岸上不远处放着一个苹果。体力低于 25 起跳能力归零，她划去能划到的岸边却怎么也跳不上去，体力耗到更低后放弃这次上岸；帽船停稳、她又犯困，就在帽船上躺下歇息（与夜泊同一套机制 askCarrierRest，只是发生在白天）；睡足整觉、体力恢复，起跳能力回来，原本失败的上岸被重新评估——这次从停稳的帽船上跳上刚才够不着的岸，收帽，走去吃苹果',
     '约 1–2 分钟（可倍速）',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, uuid=uid('rest_aboard', 'a'), nutrition=30, energy=22, hygiene=100, rest_wait=0),
      item('minecraft:apple', 1, bank_dx(0) - 4, 0, 'food'),
      afloat_now('a', water_at(0, 3), True)],
     note='日志顺序：[intent] start id=come_ashore（why 中 land_food=true）→ 划去岸边，起跳能力归零（ability=cannot_jump），反复换岸都上不去 → [intent] end id=come_ashore result=EXHAUSTED → '
          '[aquatic] rest_aboard asked → [sleep] begin source=fatigue full=true … carrier=true（躺下，帽内睡姿）→ [sleep] end source=fatigue full=true cause=rested … → '
          '体力恢复后原本失败的上岸被重新评估（AquaticGoal.owner 的 tired 世界事实翻转）：[intent] start id=come_ashore → [intent] end id=come_ashore result=DONE → [meal] swallowed item=minecraft:apple。'
          '读 aquatic.desire 看 rest_aboard 欲望的得分与来由，得分总低于同一刻还可行的 come_ashore。' + _DESIRE_NOTE,
     reads=[('读船主', f'yukkuri status {sel("a")} raw'), ('读帽子', f'data get entity {_HAT}')],
     # The window ends at the meal: one apple feeds her through the landing, and a longer tail would only watch the pond's
     # missing food supply starve her, not this intent chain.
     smoke=dict(ticks=2400,
                expect=[rf'\[intent\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* start id=come_ashore [^\n]*land_food=true\b',
                        rf'\[intent\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* end id=come_ashore result=EXHAUSTED\b',
                        rf'\[aquatic\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* rest_aboard asked\b',
                        rf'\[sleep\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* begin source=fatigue full=true [^\n]*carrier=true\b',
                        rf'\[sleep\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* end source=fatigue full=true cause=rested\b',
                        rf'\[intent\][^\n]*uuid={_uuid_text("rest_aboard", "a")} [^\n]* end id=come_ashore result=DONE\b',
                        r'\[meal\][^\n]* swallowed item=minecraft:apple\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true',
                        r'\[body\][^\n]* death settled into remains'],
                verify=_rest_aboard_order,
                readout=[f'yukkuri status {sel("a")} raw']))

# ---- food, care, rescue and birth on the hat boat (refactor WP6b): real starting states only; who helps and when is the helpers' own decision.
_INCIDENT_NOTE = ('每次落水由落水者自己开一个事件（[incident] open id=water#…），近旁的亲油各自只决定一次救不救（[incident] decide … chance= roll= accepted=）；'
                  '不能自救的孩子亲油必定接下（chance=1），会操帽的孩子一律不救（chance=0，含泪围观），落水者上船、被叼出水、上岸或死亡时关闭（[incident] close … reason= decided=[…]）。'
                  '读 aquatic.rescue 看这件事与每个救助者的回答、那一次运行的结果（如 accepted/DONE rescued）。')


def _kin_young(sid, slot, dx, dz, stage, mother, father, **kw):
    """A young of both parents (kin written into NBT), tagged ``kids``."""
    extra = dict(childhood=CHILDHOOD_CRAWLING_READY) if stage == 'baby' else {}
    return yk('marisa', dx, dz, slot, stage=stage, aquatic=True, yaw=-90, uuid=uid(sid, slot), also=('kids',),
              kin=f'Mother:{uuid_nbt(uid(sid, mother))},Father:{uuid_nbt(uid(sid, father))}', **extra, **pair_ready(), **kw)


RIM_DX = .35                # a young's centre 0.15 inside the bank edge (the bank cell's centre is 0.5 inside)
RESCUE_BABY_DELAY = 190     # ticks the infant waits on the bank, so the first rescue is over before the second fall


def pushed(name, dx, dz=0.0):
    """A late shove off the bank into the pond through the body's own push (the nudge another body would give). A hopper's shove
    carries it about 0.45 blocks whatever the strength (measured: 0.5 and 1.0 both end 0.45 away), so the young stand at the rim
    (``RIM_DX``: centre 0.15 inside the edge) and the shove puts the whole body over the water."""
    return f'yukkuri scenario push {sel(name)} {dx} {dz}'


def _rescue_smoke(sid, slot):
    """The same child's rescue chain: lifted by the braid and lowered into a seat aboard, or (when she stands on the bank and it is
    within a hold's reach of a dry stand, FEATURES 落水救助) taken out over the bank and set down ashore."""
    child, parent = _uuid_text(sid, slot), _uuid_text(sid, 'a')
    return [rf'\[incident\][^\n]* open id=water#[^\n]*subject={child}',
            rf'\A(?=[\s\S]*?\[incident\][^\n]* open id=(?P<incident>water#\S+) [^\n]*subject={child})'
            rf'[\s\S]*\[incident\][^\n]* decide id=(?P=incident) helper={parent} requester={child} [^\n]*accepted=true'
            rf'[\s\S]*rescue start faller={child} incident=(?P=incident)\b'
            rf'[\s\S]*\[action\][^\n]* start id=grab [^\n]*target={child}'
            rf'[\s\S]*\[family\][^\n]* carry grip [^\n]*uuid={child}'
            rf'[\s\S]*\[action\][^\n]* start id=release [^\n]*child={child}'
            rf'(?:[\s\S]*\[body\][^\n]* uuid={child} [^\n]* seat landed '
            rf'[\s\S]*rescue end result=DONE outcome=rescued faller={child} incident=(?P=incident) aboard=true'
            rf'|[\s\S]*rescue end result=DONE outcome=set_down faller={child} incident=(?P=incident) aboard=false)']


pond('rescue_child', '亲油用辫子救起落水的子油和赤油', '亲油用辫子救起落水的子油和赤油',
     '亲油坐在近岸的自己的帽船里，帽里有木棍。先有一只 0.35 体型的小子油在岸边被撞出岸沿落水（孩子站在岸沿上，被撞时整个身体一步就越过岸沿）：亲油接下救援后连续划近，转身伸辫，抓住孩子提出水面，提过帽檐再降低到帽内净空。救完后岸边的一只赤油也被同样撞下水，亲油同样划近救起，降低到前座；她这时若已在岸上，赤油又在岸边站位的辫子够得着处（辫长约 0.6 格，沉到池底的够不着），就直接从岸边捞出水面放到干地，否则跳进泊在岸边的帽船划过去救。真实阻挡仍会失败，孩子自行上岸不算救起',
     '约 1–3 分钟',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, friendliness=100, uuid=uid('rescue_child', 'a'), **pair_ready()),
      _aquatic_young('rescue_child', 'c1', bank_dx(1) + RIM_DX, 1, 'child', 'a', fam=_seat_family(), childhood=CHILDHOOD_CRAWLING_READY),
      _aquatic_young('rescue_child', 'k1', bank_dx(-1) + RIM_DX, -1, 'baby', 'a'),
      afloat_now('a', water_at(0, 3), True, sel('a'), stick=True)],
     late=[pushed('c1', .5), Retry(pushed('k1', .5), sel('k1'), tries=1, first=RESCUE_BABY_DELAY)], vantage=(bank_dx(0) - 2, 1, -90, 18),
     note=_INCIDENT_NOTE + '0.35 子油按真实身体净空与载重找落点。同一孩子 UUID：rescue start → grab reach=braid → carry grip → release → seat landed → rescue end result=DONE outcome=rescued aboard=true；self_climbed 只算自行脱险。赤油在子油救完之后才被推下水，走同一条链；亲油那时若已站在岸上、赤油在岸边站位够得着，则 grab → carry grip → release（放到干地）→ rescue end result=DONE outcome=set_down aboard=false，不再 start id=launch。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读子油', f'yukkuri status {sel("c1")} raw'),
            ('读赤油', f'yukkuri status {sel("k1")} raw'), ('读帽子', f'data get entity {_HAT}')],
     capture=dict(shots=(1, 40, 1800), sequences=((40, 1800, 4),), observe=False,
                  views={'': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(-1.5, 1.4, 1.5)),
                         'parent': dict(follow='@e[tag=scn_a,limit=1]', offset=(-1.5, 1.1, 1.4))}),
     smoke=dict(ticks=RESCUE_BABY_DELAY + 1800, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true',
                                   r'\[water\][^\n]* phase=\w+ -> RECOVER',
                                   *_rescue_smoke('rescue_child', 'c1'), *_rescue_smoke('rescue_child', 'k1')],
                forbid=_WATER_SMOKE_FORBID, verify=water_aftermath, readout=_water_readouts('a', 'c1', 'k1')))

def _reunion_once(window):
    """The missing child is settled as reunited exactly once: a second reunion line means she went looking again."""
    settled = (rf'\[family\][^\n]*uuid={_uuid_text("afloat_family_ashore", "a")}[^\n]* '
               rf'headcount settled child={_uuid_text("afloat_family_ashore", "c1")} how=reunited\b')
    count = len(re.findall(settled, window))
    return None if count == 1 else f'expected the reunion once, found {count}'


pond('afloat_family_ashore', '岸上走远的赤油：清点、应答、去找再出航', '岸上走远的赤油：清点、应答、去找再出航',
     '亲油在岸边带着帽里的木棍准备出航，刚出生的赤油在她身边；赤油走开十几格、出了她的视线。她出航前数了数，发现少了一个：环顾、担心、呼唤；赤油在远处应答，她就记住它在哪（依恋高，放不下刚出生的孩子），真走到应答处找到它，要带回去的抱起带到水边，否则打招呼，然后放帽、带它上船出航。她只凭自己见过、听见过的事行动，不读赤油现在在哪',
     '约 2–3 分钟',
     [yk('marisa', bank_dx(0) - 1, 0, 'a', aquatic=True, yaw=90, lead=True, uuid=uid('afloat_family_ashore', 'a'), attachment=70,
         kit='minecraft:stick', **pair_ready()),
      _aquatic_young('afloat_family_ashore', 'c1', bank_dx(0) - 3, 1, 'baby', 'a', childhood=_FED_NEWBORN)],
     late=[# the child walks off out of her sight (the history a count needs: she saw it, then she did not); no goal is started
           Retry(f'execute as {sel("c1")} at @s run tp @s ~-9 ~ ~12', sel('c1'), tries=1, first=40)],
     vantage=(bank_dx(0) - 8, 1, -90, 14),
     note='日志顺序：[family] headcount tally expected=1 perceived=0 → headcount noticed missing=[赤油] basis=departure（环顾、担心、呼唤）→ 赤油应答 headcount settled child=… how=answered（她记住它在哪，决定去找）→ headcount search（真走到应答处；赤油自己走过来时没有这一步）→ headcount settled how=reunited（只一次）→ 带它回水边（要带回去就走 carry lift started … purpose=RETRIEVE，抱到岸边后赤油自己从帽檐跳下，日志 hop owner=brim_release），否则打招呼 → [hat] placed（先前放好的空帽仍泊在岸边时直接上船，不再重放）→ 刚出生的赤油天生会跳，自己跳上帽（[hat] boarded rider=赤油），或由亲油抱到泊位放下再托上帽（set_out carry … purpose=to_water、carry grip、release DONE）→ set_out complete aboard=1/1。亲油途中不划去闲游。赤油离开视线由场景在开场 40 tick 后的一次 tp 提供（只提供“她见过它再看不见”的前提），不指定任何 Goal；准备成功不算行为成功。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读赤油', f'yukkuri status {sel("c1")} raw')],
     # The answer comes first either way; the walk to where it answered is only one of the ways to the reunion -- a child that
     # comes to her by itself is found where it stands, without a search line. Everything else keeps its order. The hull placed
     # before the count is left moored at the bank (8bafac4b9), so setting out after the reunion boards it instead of placing it again.
     smoke=dict(ticks=3600, expect=[rf'\[hat\][^\n]* placed owner={_uuid_text("afloat_family_ashore", "a")}\b[^\n]*water=true',
                                   rf'\[family\][^\n]*uuid={_uuid_text("afloat_family_ashore", "a")}[^\n]* headcount noticed missing=\[{_uuid_text("afloat_family_ashore", "c1")}\] basis=departure'
                                   rf'[\s\S]*headcount settled child={_uuid_text("afloat_family_ashore", "c1")} how=answered\b'
                                   rf'(?:[\s\S]*?headcount search child={_uuid_text("afloat_family_ashore", "c1")})?'
                                   rf'[\s\S]*headcount settled child={_uuid_text("afloat_family_ashore", "c1")} how=reunited\b'
                                   rf'[\s\S]*\[aquatic\][^\n]*uuid={_uuid_text("afloat_family_ashore", "a")}[^\n]* set_out complete [^\n]*aboard=1/1\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'death settled into remains'], verify=_reunion_once))

# The count (FEATURES 家庭清点, PD-40): three families set out from the west bank, each short of a child it cannot see. Whoever is not in
# her view when she counts is noticed once (a look round, worry, a call), and what she does about it follows her own numbers. The far
# shore is 28 blocks off (out of every call and of sight), so nothing answers; the missing child is never read from the world.
def _far_fence(dx, dz):
    fence = 'minecraft:oak_fence'
    return [box(dx - 1, 0, dz - 1, dx + 1, 0, dz - 1, fence), box(dx - 1, 0, dz + 1, dx + 1, 0, dz + 1, fence),
            box(dx - 1, 0, dz, dx - 1, 0, dz, fence), box(dx + 1, 0, dz, dx + 1, 0, dz, fence)]


def _headcount_households(window):
    sid = 'hat_headcount'
    for parent, far, beats in (('a', 'a2', ['WAIT', 'LEAVE']), ('b', 'b2', ['SEARCH'])):
        owner, kid = _uuid_text(sid, parent), _uuid_text(sid, far)
        head = r'\[family\][^\n]*uuid=' + owner + r' [^\n]* headcount '
        if len(re.findall(head + r'noticed missing=\[[^\]]*' + kid + r'[^\]]*\] basis=departure', window)) != 1:
            return f'{parent}: the missing child must be noticed exactly once at departure'
        noticed = re.search(head + r'noticed missing=\[[^\]]*' + kid, window)
        tail = window[noticed.end():]
        decisions = re.findall(head + r'decision child=' + kid + r' choice=(\w+)', tail)
        if decisions[:len(beats)] != beats:
            return f'{parent}: decisions for the missing child {decisions}, expected {beats}'
        if any(a == b == 'WAIT' for a, b in zip(decisions, decisions[1:])):
            return f'{parent}: waited for the same child twice in a row'
        if not re.search(head + r'(?:left child=' + kid + r' reason=\w+ returns=false|settled child=' + kid + r' how=\w+)', tail):
            return f'{parent}: the missing child was neither settled nor left'
        if 'SEARCH' in beats and not re.search(head + r'search child=' + kid, tail):
            return f'{parent}: decided to search but never walked to where she last saw it'
        if 'SEARCH' not in beats and re.search(head + r'search child=' + kid, tail):
            return f'{parent}: walked to look for a child she decided to wait for or leave'
        if re.search(head + r'reopened child=' + kid, window):
            return f'{parent}: the account of the far child was reopened with no evidence from it'
        if len(re.findall(r'\[aquatic\][^\n]*uuid=' + owner + r' [^\n]* set_out complete', window)) != 1:
            return f'{parent}: departure must settle once'
        if len(re.findall(r'\[family\][^\n]*uuid=' + owner + r' [^\n]* carry lift started[^\n]*purpose=RETRIEVE', window)) > 1:
            return f'{parent}: carried a child home more than once'
    owner = _uuid_text(sid, 'c')
    if not re.search(r'\[family\][^\n]*uuid=' + owner + r' [^\n]* headcount tally expected=3 perceived=2 cap=1 exact=false', window):
        return 'c: no tally of three expected, two perceived, counting one'
    if re.search(r'\[family\][^\n]*uuid=' + owner + r' [^\n]* headcount noticed [^\n]*basis=departure', window):
        return 'c: noticed a gap in a family she cannot count'
    trips = list(re.finditer(r'\[aquatic\][^\n]*uuid=' + owner + r' [^\n]* set_out complete[^\n]*', window))
    if len(trips) == 2:
        # One countable sight after "many" gives her a reason to look, never the identity of the missing child.
        # After landing she can find the other locals. A sleeper is counted but stays on the bank.
        first, second = trips
        if not re.search(r'\[family\][^\n]*uuid=' + owner + r' [^\n]* headcount gap unnamed basis=DEPARTURE', window[:first.start()]):
            return 'c: extra voyage without witnessing an unnamed gap'
        if not re.search(r'\[intent\][^\n]*uuid=' + owner + r' [^\n]* end id=come_ashore result=DONE\b', window[first.end():second.start()]):
            return 'c: duplicate departure without a completed landing'
        local = {_uuid_text(sid, slot) for slot in ('c1', 'c3')}
        for trip in trips:
            manifest = re.search(r' t=(\d+) .* aboard=(\d+)/(\d+) children=\[([^\]]*)\]', trip[0])
            if not manifest:
                return 'c: no boarding manifest for voyage'
            tick, aboard, counted, riders = manifest.groups()
            riding = set(riders.split(', ')) if riders else set()
            sleeping = set(re.findall(rf'\[family\][^\n]*uuid={owner} t={tick} [^\n]* headcount left child=(\S+) reason=asleep ', window))
            known = riding | sleeping
            if (len(riding) != int(aboard) or len(known) != int(counted) or riding & sleeping
                    or not known <= local or trip is second and known != local):
                return 'c: each counted local must board or be seen asleep, both accounted for on the second voyage'
    elif len(trips) != 1:
        return 'c: departure must settle once per voyage'
    if len(re.findall(r'\[family\][^\n]*uuid=' + owner + r' [^\n]* carry lift started[^\n]*purpose=RETRIEVE', window)) > 1:
        return 'c: carried a child home more than once'
    return None


def _headcount_family(parent, dz, label, near, far, away_after=None, **traits):
    """One family on the west bank: the parent ashore beside her stick, the children near her, and one more child on the far shore (28
    blocks off, in a fence ring). A child with ``away_after`` first stands beside her and is moved out of her sight by a late tp."""
    sid = 'hat_headcount'
    # The mother remembers the birth, with no location for a child she never saw on this bank.
    known = f'KnownYoung:[{{Child:{uuid_nbt(uid(sid, far[2]))},Maternal:1b}}]' if not away_after else ''
    out = [yk('marisa', bank_dx(dz) - 1, dz, parent, aquatic=True, yaw=90, lead=True, uuid=uid(sid, parent), label=label,
              extra=known, **traits, **pair_ready()),
           item('minecraft:stick', 1, bank_dx(dz) - 1, dz - 1, 'stick_' + parent)]
    for i, (slot, stage) in enumerate(near):
        grown = dict(childhood=CHILDHOOD_HOPPING, fam=_seat_family(.28, 80000, 72000)) if stage == 'child' else dict(childhood=_FED_NEWBORN)
        out.append(_aquatic_young(sid, slot, bank_dx(dz) - 3, dz + 1 + i, stage, parent, **grown))
    fx, fz, slot, stage = far
    out += _far_fence(fx, fz)
    here = (bank_dx(dz) - 4, dz) if away_after else (fx, fz)
    out.append(_aquatic_young(sid, slot, here[0], here[1], stage, parent, childhood=_FED_NEWBORN))
    return out


pond('hat_headcount', '出航前清点：少了一个，等、找还是放弃', '出航前清点：少了一个，等、找还是放弃',
     '三位亲油各在西岸，木棍在脚边，带着孩子要出航。冷淡亲油（依恋 15）身边只有一只赤油，另一只在对岸近三十格外、她记得自己生过它，却没看见它去了哪里：她数了数，发现少了一个，环顾、担心、呼唤，没人应答；意愿不高，先站着等一会儿，再等也等不来就回头看一眼放弃，出航。含泪亲油（依恋 65）的第二只赤油先在她身边、再走出她的视线到对岸：她同样发现少了一个，意愿高，真走到最后看见它的地方再叫一次，仍无应答就含泪回头一看，再出航。第三位低智力亲油数不过一只，身边两只、对岸一只：看见两只仍算“很多”，只看见一只或没看见时会回头看，不能点名；若先离岸，后来亲眼看到孩子，可以靠岸接齐再走，睡着的留在岸上。每趟只结算一次，不来回抱孩子',
     '约 3–4 分钟，建议倍速',
     [*_headcount_family('a', -8, '冷淡·等了放弃', [('a1', 'baby')], (24, 12, 'a2', 'baby'),
                         attachment=15, intelligence=55, friendliness=20, self_control=40),
      *_headcount_family('b', 9, '含泪·去找', [('b1', 'baby')], (24, -12, 'b2', 'baby'), away_after=60,
                         attachment=65, intelligence=55, friendliness=20, self_control=45),
      *_headcount_family('c', 4, '智20·数不清', [('c1', 'child'), ('c3', 'child')], (12, -12, 'c2', 'baby'),
                         attachment=60, intelligence=20, friendliness=70, self_control=60)],
     vantage=(-6, 6, -109), late=[Retry(f'execute as {sel("b2")} at @s run tp @s ~{24 - (bank_dx(9) - 4)} ~ ~-21', sel('b2'), tries=1, first=60)],
     note='日志：每位亲油 [family] headcount tally expected=N perceived=M cap=C exact=… → 少了且数得清才有 headcount noticed missing=[…] basis=departure（环顾、担心、呼唤；一次）→ headcount decision … choice=WAIT|SEARCH|LEAVE（will/weight/pressure/self_control/wait 读数）→ （等：站着按间隔呼唤，等后再选只能找或放；找：headcount search 真走到最后看见处）→ headcount left … reason=gave_up returns=false 或 headcount settled。冷淡亲油 WAIT→LEAVE，含泪亲油 SEARCH；智20 亲油 cap=1，expected=3 perceived=2 不发现、不点名，直接出航。每趟 set_out complete 一次；智20 亲油察觉无名缺员后若有第二趟，须真正靠岸，近岸两只各自上船或在出航当刻被亲眼看见睡在岸上。不能 RETRIEVE 来回抱。对岸的赤油在围栏里，不被任何亲油从世界里读到。含泪亲油的第二只赤油由场景在开场 60 tick 后 tp 到对岸（只提供“她见过它再看不见”的前提）。' + _DESIRE_NOTE,
     reads=[('读冷淡亲油', f'yukkuri status {sel("a")} raw'), ('读含泪亲油', f'yukkuri status {sel("b")} raw'),
            ('读智20亲油', f'yukkuri status {sel("c")} raw')],
     smoke=dict(ticks=6000,
                expect=[rf'\[family\][^\n]*uuid={_uuid_text("hat_headcount", who)} [^\n]* headcount noticed missing=\[[^\]]*{_uuid_text("hat_headcount", kid)}[^\]]*\] basis=departure'
                        for who, kid in (('a', 'a2'), ('b', 'b2'))]
                       + [rf'\[aquatic\][^\n]*uuid={_uuid_text("hat_headcount", who)} [^\n]* set_out complete' for who in ('a', 'b', 'c')],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true',
                        rf'\[family\][^\n]*uuid={_uuid_text("hat_headcount", "c")} [^\n]* headcount noticed [^\n]*basis=departure'],
                verify=_headcount_households,
                readout=[f'yukkuri status {sel(who)} raw' for who in ('a', 'b', 'c', 'a2', 'b2', 'c2')]))

# The ferry (FEATURES 分批摆渡, PD-29): the west bank has no food and the family is hungry; across the water lies a small island with real
# apples and a nest. The hat takes only what her read of its load accepts, so one child is left at the berth (told to wait) and the
# rest cross. They eat; she goes back for the child she left, empty, the others staying at the food; the child boards, they cross
# again, and the family eats together.
_FERRY = 'hat_ferry'
# The island: dirt up from the pond floor and grass at the pond's ground layer, five wide, eight blocks off the west rim.
_ISLAND = (9, 13)


def _ferry_island():
    lo, hi = _ISLAND
    return [box(lo, -4, -2, hi, -2, 2, 'minecraft:dirt'), box(lo, -1, -2, hi, -1, 2, 'minecraft:grass_block'),
            # enough for the three of them through the whole window (about one apple per 2700 ticks each), still a finite heap
            item('minecraft:apple', 5, 11, -1, 'far_food_1', lasting=True), item('minecraft:apple', 5, 11, 1, 'far_food_2', lasting=True),
            item('minecraft:apple', 4, 12, 0, 'far_food_3', lasting=True), item('minecraft:apple', 4, 10, 0, 'far_food_4', lasting=True),
            block(13, 0, 2, 'mcyukkuri:yukkuri_nest')]


def _ferry_trips(window):
    """One family's two trips, in order and on the logged facts: the hull left a child at the berth, she looked back and told it to
    wait, crossed hungry for the far food, unloaded and ate; she went back for that child alone (the first batch told to stay at the
    food), met it on the near bank, it boarded, and on the far bank the family was together again. Never the same child left twice for
    the same refusal, no child carried home, nobody lost."""
    a = _uuid_text(_FERRY, 'a')
    left = re.search(r'\[aquatic\][^\n]*uuid=' + a + r' [^\n]* set_out left_ashore=\{(?:[^}]*, )?(\S+)=hull_full', window)
    if left is None:
        return 'the hull never left a child at the berth for its load (set_out left_ashore ... hull_full)'
    kid = left[1]
    pos = left.end()
    steps = [
        ('looked back at the child and told it to wait', r'\[family\][^\n]*uuid=' + a + r' [^\n]* overload beat start child=' + kid + r' verdict=KEEP ferry=true'),
        ('the child answered by its own temperament', r'\[family\][^\n]*overload left ashore child answers parent=' + a + r' answer=(?:CALM_WAIT|TEARY_WAIT|PUFF_WAIT|SHRUG_WAIT)\b'),
        ('crossed for the food on the far bank', r'\[intent\][^\n]*uuid=' + a + r' [^\n]* start id=come_ashore [^\n]*land_food=true'),
        ('unloaded the first batch on the far bank', r'\[intent\][^\n]*uuid=' + a + r' [^\n]* end id=come_ashore result=DONE'),
        ('ate on the far bank', r'\[meal\][^\n]*uuid=' + a + r' [^\n]* swallowed item=minecraft:apple'),
        ('set out for the child with the first batch staying', r'\[aquatic\][^\n]*uuid=' + a + r' [^\n]* set_out left_ashore=\{[^}]*=ferry_stay'),
        ('the child boarded the hat', r'\[hat\][^\n]* boarded rider=' + kid + r' '),
    ]
    landed = r'\[intent\][^\n]*uuid=' + a + r' [^\n]* end id=come_ashore result=DONE'
    # the reunion is logged as the child boards her hull (contact with it), not from a landing of her own
    for name, pattern in steps:
        found = re.search(pattern, window[pos:])
        if found is None:
            return f'{name}: not logged after line {window[:pos].count(chr(10))} of the window ({pattern[-70:]})'
        if name == 'set out for the child with the first batch staying':
            stayed = re.search(r'set_out left_ashore=\{(?:[^}]*, )?(\S+)=ferry_stay', window[pos + found.start():])[1]
        if name == 'the child boarded the hat':
            fetch = window[pos:pos + found.start()]
            if re.search(r'\[hat\][^\n]* boarded rider=' + stayed + r' ', fetch):
                return 'the first batch boarded her hull after she told it to wait at the food'
            # She brings the hull to the near bank and calls the child aboard from it (the shared family call); the child boards by
            # its own checks. She does not land and walk back for it.
            if not re.search(r'\[aquatic\][^\n]*uuid=' + a + r' [^\n]* fetch call child=' + kid + r'\b', fetch):
                return 'did not call the child aboard from the hull'
            if re.search(r'\[intent\][^\n]*uuid=' + a + r' [^\n]* start id=come_ashore', fetch):
                return 'landed on the near bank to fetch the child instead of calling it aboard'
            # She is aboard the hull, so her count reads the child as with her only once it is on her hull (contact): the reunion is
            # logged with its boarding, before her next set_out complete
            after = window[pos + found.end():]
            sailed = re.search(r'\[aquatic\][^\n]*uuid=' + a + r' [^\n]* set_out complete', after)
            if not re.search(r'\[family\][^\n]*uuid=' + a + r' [^\n]* headcount settled child=' + kid + r' how=reunited',
                             fetch + (after[:sailed.start()] if sailed else after)):
                return 'reunited with the child she left: not logged by the time it boarded'
        pos += found.end()
    # the crossing back: from the child's boarding (she is already aboard and sails from where she called it, so no new set_out
    # complete need follow) to the end of the window
    back = window[pos:]
    if not re.search(landed, back):
        return 'landed on the far bank: no come_ashore DONE after the child boarded'
    if not re.search(r'\[family\][^\n]*uuid=' + a + r' [^\n]* headcount settled child=' + stayed + r' how=reunited', back):
        return 'the first batch was not reunited with her on the far bank'
    pos += re.search(landed, back).end()
    if len(re.findall(r'set_out left_ashore=\{[^}]*' + kid + r'=hull_full', window)) > 1:
        return 'left the same child at the berth for the same full hull more than once (no errand to set out for)'
    if len(re.findall(r'\[family\][^\n]*uuid=' + a + r' [^\n]* carry lift started[^\n]*purpose=RETRIEVE', window)) > 1:
        return 'carried a child home more than once'
    if re.search(r'child separation lost=true', window[left.end():pos]):
        return 'a child was lost while it was told to wait or fetched'
    return None


# A clever, cautious parent (read error sigma .043) reads the two children together (1.16 of the hull's capacity) as past her limit
# (warning .85 plus her margin .175 = 1.025) and either alone as within it. Attached and friendly, she never severs the child she
# leaves (SeveranceVerdict.leftAshoreLimit is 0: resolve at most .15+.06+.35-.45+.15 = .26 < .40), so the left child is waited for, not dismissed, and
# once the family is together on the island she does not set out again for the same refusal (Headcount.noRoomHeld).
_FERRY_TRAITS = dict(intelligence=90, boldness=30, attachment=80, friendliness=95)


def _ferry_kid(slot, dz, size, nourishment):
    """A hungry juvenile of hers (nutrition 60) that hops: the one that reaches the hat first is carried, the other waits. Age 100000
    (past maturity/4=84000, nourishment past maturity*3/16=63000) so FamilyLife.needsMash() is false and her ordinary rest threshold is
    the juvenile's 35, not a weanling's 65: a real juvenile waiting an unhurried while does not doze off mid-wait before she is back."""
    return yk('marisa', bank_dx(0) - 3, dz, slot, stage='child', aquatic=True, yaw=-90, uuid=uid(_FERRY, slot), label='孩子' + slot[1:],
              kin=f'Mother:{uuid_nbt(uid(_FERRY, "a"))}', fam=_seat_family(size, nourishment, 100000), childhood=CHILDHOOD_HOPPING,
              nutrition=60, energy=100, hygiene=100, attachment=60, friendliness=60, boldness=40, self_control=75)

pond(_FERRY, '分批摆渡：帽船载不下全家，先渡一批再回头接', '分批摆渡：帽船载不下全家，先渡一批再回头接',
     '西岸没有吃的，亲油和两个孩子都饿了；水中隔着几格有一座小岛，岛上有苹果和一张窝。亲油带孩子出航，帽船按她读到的载重只载得下一个孩子：载不下的孩子留在泊位旁，她在帽上回头叮嘱它等着，孩子按性格回应（平静点头、含泪点头、鼓腮、转开），站在岸边张望、不挡路；她划到岛上卸下先到的孩子，大家去吃苹果；吃完她空船划回西岸，留在岛上的孩子也被告知原地等，不跟上船；她到岸边与留下的孩子重逢，孩子自己跳上帽，再划回岛上，全家在岛上团聚、一起吃',
     '约 6–8 分钟，建议倍速',
     [*_ferry_island(),
      yk('marisa', bank_dx(0) - 1, 0, 'a', aquatic=True, yaw=-90, lead=True, uuid=uid(_FERRY, 'a'), label='饿·载不下全家', nutrition=40,
         energy=100, hygiene=100, kit='minecraft:stick', **_FERRY_TRAITS),
      # Each alone is well within her limit (HullBounds capacity at her scale 1.0 is 0.0635: 0.30**3/.0635=.43, 0.36**3/.0635=.73);
      # together (ratio 1.16) they clear her 1.025 limit by more than three of her read errors, so the split at departure is
      # deterministic. Both keep their size through the window: nourishment 84000 puts the growth curve at .20-.24 (juvenile span
      # .20-.80 over nourishment .25-1.0 of maturity 336000), below both saved scales, and growth never shrinks a body (an a3 at
      # nourishment 157500 grew from .33 to .39 within 8000 ticks and outgrew her solo limit).
      # Whichever reaches her first boards; the other is the one her load rule refuses (the verifier reads which from the log).
      _ferry_kid('a2', 1, .30, _YOUNG2_NOURISHMENT), _ferry_kid('a3', -4, .36, _YOUNG2_NOURISHMENT)],
     vantage=(-9, 6, -115, 14),
     note='日志顺序：[aquatic] set_out left_ashore={孩子=hull_full}（载不下的孩子留岸，[family] headcount left … reason=hull_full returns=true）→ overload beat start … ferry=true（她回头叮嘱，孩子 overload left ashore child answers … answer=CALM_WAIT|TEARY_WAIT|PUFF_WAIT|SHRUG_WAIT，child told to wait）'
          '→ [intent] start id=come_ashore … land_food=true（饿，隔水看得见岛上的食物）→ 在岛边靠岸、孩子先跳上岸、亲油上岸 end id=come_ashore result=DONE → 亲油 [meal] swallowed item=minecraft:apple → '
          '亲油再出航：set_out left_ashore={岛上的孩子=ferry_stay, 西岸的孩子=left}（岛上的孩子被告知原地等，她回来前不跟上船；空船）→ set_out fetch children=[西岸的孩子]（这趟就是去接它）→ call_aboard 划回西岸、在船上呼唤 → [hat] boarded rider=留岸的孩子，接触时 headcount settled child=… how=reunited（重逢，child search reunited 招呼） → '
          'set_out fetch children=[岛上的孩子] → 亲油带它再渡到岛上 → 岛上的孩子重逢（headcount settled … how=reunited）→ 全家在岛上吃，帽船载不下两个孩子，她不再带全家出航。留下的是哪个孩子由谁先上帽决定（先到的上船，载不下的留岸）。她饿的程度由场景设定（营养 40，饥饿拉力约 45），不靠运气。' + _DESIRE_NOTE,
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读孩子2', f'yukkuri status {sel("a2")} raw'),
            ('读孩子3', f'yukkuri status {sel("a3")} raw'), ('读帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=16000,
                expect=[rf'\[aquatic\][^\n]*uuid={_uuid_text(_FERRY, "a")} [^\n]* set_out left_ashore=\{{[^}}]*=hull_full',
                        rf'\[intent\][^\n]*uuid={_uuid_text(_FERRY, "a")} [^\n]* start id=come_ashore [^\n]*land_food=true',
                        rf'\[aquatic\][^\n]*uuid={_uuid_text(_FERRY, "a")} [^\n]* set_out left_ashore=\{{[^}}]*=ferry_stay'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true', r'event=mold_child_cry\b',
                        r'\[family\][^\n]* parent dismissed child=', r'\[hat\][^\n]* capsized cause=(?:shake|turbulence|too_heavy)\b'],
                verify=_ferry_trips,
                readout=[f'yukkuri status {sel(who)} raw' for who in ('a', 'a2', 'a3')]))

# Left ashore again and again (FEATURES 超载断亲, PD-43): three families on the west bank, each with a child too big for the hull on its own
# (1.25 of capacity) and a small sibling it does carry. The parent has already left the big one ashore on earlier departures (the
# scenario `lefts` seeds that history, since each real departure is minutes apart): the first has one to go before her limit (the visible
# last warning), the second is at it (she turns back, lands and severs), the third is a kind, attached parent who never severs.
_LEFT_BIG = (.43, 180500)
_LEFT_FAMILIES = (
    # parent, dz, label, seeded departures, traits
    ('last', -8, '冷淡寡情·上限前最后一次', 1, dict(intelligence=60, friendliness=0, boldness=30, attachment=0, self_control=80)),
    ('cut', 0, '冷淡寡情·到上限断亲', 2, dict(intelligence=60, friendliness=0, boldness=30, attachment=0, self_control=80)),
    ('keep', 5, '友善依恋·永远等着', 7, dict(intelligence=60, friendliness=85, boldness=20, attachment=60, self_control=45)))


def _left_family(sid, parent, dz, label, **traits):
    return [yk('marisa', bank_dx(dz) - 1, dz, parent, aquatic=True, yaw=90, lead=True, uuid=uid(sid, parent), label=label, **traits, **pair_ready()),
            item('minecraft:stick', 1, bank_dx(dz) - 1, dz - 1, 'stick_' + parent),
            _aquatic_young(sid, parent + '2', bank_dx(dz) - 3, dz + 1, 'child', parent, childhood=CHILDHOOD_HOPPING,
                           fam=_seat_family(.20, _YOUNG2_NOURISHMENT, 72000)),
            _aquatic_young(sid, parent + '3', bank_dx(dz) - 3, dz - 1, 'child', parent, childhood=CHILDHOOD_HOPPING,
                           fam=_seat_family(_LEFT_BIG[0], _LEFT_BIG[1], 72000), label='最大的孩子')]


def _left_ashore_sever(window):
    sid = 'hat_left_ashore_sever'
    for parent, _dz, _label, seeded, _traits in _LEFT_FAMILIES:
        owner, big = _uuid_text(sid, parent), _uuid_text(sid, parent + '3')
        fam = r'\[family\][^\n]*uuid=' + owner + r' [^\n]* '
        lefts = [(m.start(), int(m[1]), int(m[2])) for m in re.finditer(fam + r'overload left ashore child=' + big + r' count=(\d+) limit=(\d+)', window)]
        if not lefts:
            return f'{parent}: never set out leaving the big child ashore'
        if lefts[0][1] != seeded + 1:
            return f'{parent}: first departure counted {lefts[0][1]}, expected the seeded {seeded} plus one'
        verdicts = [m.start() for m in re.finditer(fam + r'overload verdict child=' + big + r' [^\n]*cause=left_ashore count=(\d+) limit=(\d+)', window)]
        cuts = re.findall(fam + r'parent dismissed child=' + big + r' [^\n]*direction=both', window)
        if parent == 'keep':
            if lefts[0][2] != 0:
                return f'{parent}: a kind attached parent has a severing limit {lefts[0][2]}'
            if re.search(fam + r'overload verdict child=', window) or cuts:
                return f'{parent}: a kind attached parent played a severance'
            if not re.search(fam + r'overload left ashore AGAIN child=' + big, window):
                return f'{parent}: no heavier look back at a child left again'
            # Hungry with nothing to eat ashore she still crosses to look for food (dd4c5cd46a); any other later departure is the fault.
            starts = [(m.start(), int(m[1]), m[2]) for m in re.finditer(
                r'\[intent\][^\n]*uuid=' + owner + r' [^\n]*start id=set_out [^\n]*?hunger=(\d+) land_food=(\w+)', window)]
            for at, _count, _limit in lefts[1:]:
                errand = [s for s in starts if s[0] < at]
                if not errand or errand[-1][1] == 0 or errand[-1][2] == 'true':
                    return f'{parent}: a parent who never severs set out again for the same refusal ({len(lefts)} departures)'
            if not re.search(fam + r'overload beat start child=' + big + r' verdict=KEEP ferry=true', window):
                return f'{parent}: left the big child ashore without looking back at it'
            continue
        limit = lefts[0][2]
        if limit < 3 or limit > 6:
            return f'{parent}: severing limit {limit} outside 3..6'
        if parent == 'last':
            if lefts[0][1] != limit - 1:
                return f'{parent}: the first departure was not her last warning (count {lefts[0][1]}, limit {limit})'
            if not re.search(fam + r'overload left ashore LAST child=' + big + r' count=' + str(limit - 1), window):
                return f'{parent}: no last-warning beat at departure {limit - 1}'
            if verdicts and verdicts[0] < lefts[0][0]:
                return f'{parent}: severed before her last warning'
            continue
        if lefts[0][1] != limit:
            return f'{parent}: the first departure was not her limit (count {lefts[0][1]}, limit {limit})'
        if not verdicts:
            return f'{parent}: at her limit she never played the overload verdict'
        if len(verdicts) > 1 or len(cuts) != 1:
            return f'{parent}: the severance repeated (verdicts {len(verdicts)}, cuts {len(cuts)})'
        tail = window[verdicts[0]:]
        for beat in (r'overload beat start child=' + big + r' verdict=DRIVE_COLD ferry=false', r'overload orders child out child=' + big):
            if not re.search(fam + beat, tail):
                return f'{parent}: the severance missed {beat}'
        if re.search(fam + r'overload leaves child ashore', tail):
            return f'{parent}: set out again after the verdict'
    return None


pond('hat_left_ashore_sever', '一次次留岸的最大孩子：数到上限就断亲', '一次次留岸的最大孩子：数到上限就断亲',
     '三位亲油各在西岸，木棍在脚边，最大的孩子体型已超过一只帽单独载得动的量（载重约 1.25），小孩子载得下。她们之前已多次出航把大孩子留在岸上：北侧冷淡寡情的亲油离自己的上限还差一次，这次回头看孩子的神情比头一次更久更沉，是她最后一次警告；中间冷淡寡情的亲油这次已到上限，不再一走了之，回头靠岸带全家上岸，转向孩子冷冷说帽子满了、自己想办法，孩子按性格答话、走远，彻底断亲（演出同翻船断亲）；南侧友善依恋的亲油留岸次数再多也不断亲，这次回头叮嘱它等着，神情比头一次重，回岸后带全家在岸上等它长大，不再为它反复出航',
     '约 15 秒三家先后出航，约 1–2 分钟看完',
     [y for parent, dz, label, _seeded, traits in _LEFT_FAMILIES for y in _left_family('hat_left_ashore_sever', parent, dz, label, **traits)],
     late=[Retry(f'yukkuri scenario lefts {sel(parent)} {sel(parent + "3")} {seeded}', sel(parent), tries=4, every=20, first=20)
           for parent, _dz, _label, seeded, _traits in _LEFT_FAMILIES],
     vantage=(-10, -1, -90, 14),
     note='三家同一布置（0.43 体型的大孩子单独就超过载重上限，0.20 的小孩子载得下），亲油此前已把大孩子留岸若干次（场景用 `yukkuri scenario lefts` 写入历次留岸，真实的每次出航相隔数分钟）。日志 [family] overload left ashore child=… count=… limit=…（limit 由她的自利、耐性、依恋与对孩子的好感算出，3 到 6；0 即永不断亲）。'
          '北侧：count=limit-1 → overload left ashore LAST → overload beat start … ferry=true（久而沉的回头看）。中间：count=limit → overload verdict … cause=left_ashore → 靠岸卸人 → overload beat start … verdict=DRIVE_COLD ferry=false → overload orders child out → … → parent dismissed … direction=both。'
          '南侧：limit=0，只有一次 AGAIN 的回头看，回岸后不再为它出航（孩子没长大 10%），没有 overload verdict。整窗不得有人饿死或溺水。' + _DESIRE_NOTE,
     reads=[(f'读{name}亲油', f'yukkuri status {sel(p)} raw') for p, name in (('last', '北侧'), ('cut', '中间'), ('keep', '南侧'))]
           + [('读中间亲油的大孩子', f'yukkuri status {sel("cut3")} raw')],
     capture=dict(shots=(1, 600, 2400, 5400), sequences=((600, 5400, 200),)),
     smoke=dict(ticks=7200,
                expect=[rf'\[family\][^\n]*uuid={_uuid_text("hat_left_ashore_sever", p)} [^\n]* overload left ashore child=\S+ count=\d+ limit=\d+' for p in ('last', 'cut', 'keep')],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true',
                        r'\[hat\][^\n]* capsized cause=(?:shake|turbulence)\b',
                        r'\[body\][^\n]* death settled'],
                verify=_left_ashore_sever,
                readout=[f'yukkuri status {sel(who + n)} raw' for who in ('last', 'cut', 'keep') for n in ('', '2', '3')]))

_KID_SIZE = _seat_family(.20, _YOUNG2_NOURISHMENT, 72000)


def _sailing_family(sid, young):
    """A parent on the bank with her stick and the sailing young (``label, slot, traits``) that learned sailing on their first voyage."""
    return [yk('marisa', bank_dx(0) - 1, 0, 'a', aquatic=True, yaw=90, lead=True, uuid=uid(sid, 'a'), kit='minecraft:stick', **pair_ready()),
            *[_aquatic_young(sid, slot, bank_dx(0) - 3, dz, 'child', 'a', childhood=CHILDHOOD_HOPPING, fam=_KID_SIZE, skills={'sailing': 2},
                             kit='minecraft:stick', label=label, **traits)
              for (label, slot, traits), dz in zip(young, (1, -1))]]


def _carried_ashore(window, young, parent):
    """After the young boarded by its own hop: her grip took it and her own set-down put it on the ground, with no other way off her
    hold in between (not dropped, thrown off or moved)."""
    child = r'\[body\][^\n]*uuid=' + young + r'\b[^\n]* '
    mother = r'\[family\][^\n]*uuid=' + parent + r'\b[^\n]* '
    boarded = re.search(child + r'mount [^\n]*cause=hop_contact', window)
    if boarded is None:
        return False
    window = window[boarded.end():]
    grip = re.search(mother + r'carry grip [^\n]*uuid=' + young, window)
    if grip is None:
        return False
    window = window[grip.end():]
    off = re.search(child + r'dismount [^\n]*cause=(\w+)', window)
    return (off is not None and off[1] == 'release'
            and re.search(mother + r'carry release target child=' + young + r' placement=ground', window[:off.start()]) is not None)


def _kid_sails_family(window):
    sid = 'kid_sails_family'
    bold, timid, parent = (_uuid_text(sid, n) for n in ('bold', 'timid', 'a'))
    aq = r'\[aquatic\][^\n]*uuid=%s\b[^\n]* '
    for who, name, want in ((bold, 'bold', 'CONVOY'), (timid, 'timid', 'SQUEEZE')):
        m = re.search(aq % who + r'convoy choice choice=(\w+)', window)
        if m is None:
            return f'{name}: never chose how to go out with her'
        if m[1] != want:
            return f'{name}: chose {m[1]}, expected {want}'
    if re.search(aq % timid + r'convoy start', window):
        return 'the timid young convoyed after choosing the boat'
    if not re.search(r'\[intent\][^\n]*uuid=' + timid + r'\b[^\n]* start id=board_parent', window):
        return 'the timid young never squeezed aboard'
    start = re.search(aq % bold + r'convoy start mode=convoy', window)
    if start is None:
        return 'the bold young never started its convoy'
    leashes = [(float(m[1]), float(m[2])) for m in re.finditer(aq % bold + r'convoy leash distance=([\d.]+) limit=([\d.]+)', window)]
    if not leashes:
        return 'the convoy never read its leash beside her hull'
    for distance, limit in leashes:
        if not 3 <= limit <= 6 or distance > limit + 1.05:
            return f'convoy leash {distance} outside its limit {limit} (3..6 plus one block of slack)'
    # while it paddles alongside (convoy start to the next convoy end) she never takes it for a missing child; after she lands and the
    # family wanders ashore her ordinary count is none of this scene's business
    spans, begun = [], None
    for m in re.finditer(aq % bold + r't=(\d+)[^\n]* convoy (start|end)\b', window):
        if m[2] == 'start':
            begun = int(m[1])
        elif begun is not None:
            spans.append((begun, int(m[1])))
            begun = None
    for m in re.finditer(r'\[family\][^\n]*uuid=' + parent + r' t=(\d+)[^\n]* headcount noticed missing=\[[^\]]*' + bold, window):
        if any(a <= int(m[1]) <= b for a, b in spans):
            return 'she took the convoying young for a missing child'
    tail = window[start.start():]
    if not re.search(r'\[intent\][^\n]*uuid=' + bold + r'\b[^\n]* start id=come_ashore', tail):
        return 'the convoying young never came ashore after her'
    # Her hull may stop a little too far out for its hop: then she carries it ashore, the other designed way.
    if (not re.search(r'\[intent\][^\n]*uuid=' + timid + r'\b[^\n]* start id=follow_ashore', tail)
            and not _carried_ashore(tail, timid, parent)):
        return 'the squeezed young neither followed her ashore nor was carried ashore by her'
    return None


pond('kid_sails_family', '会操帽的子油仍是家里的孩子：并行划自己的帽或挤上亲船', '会操帽的子油仍是家里的孩子：并行划自己的帽或挤上亲船',
     '亲油带着两只会划船的子油出航。大胆的那只自己放下帽子，划着跟在亲船旁边；胆小黏人的那只挤上亲船，坐在帽里。'
     '约一分半钟后亲油饿了，划回岸边找苹果：大胆的那只也划回来收好帽子，胆小的那只跳上岸，跳不到就由亲油抱上岸。',
     '几秒后出航，约一分半钟后返岸',
     [*_sailing_family('kid_sails_family', (('大胆·不依恋', 'bold', dict(boldness=90, attachment=10)), ('胆小·依恋', 'timid', dict(boldness=10, attachment=90)))),
      *_bank_food()],
     late=[Retry(set_status('a', 'needs.nutrition', 30), sel('a'), tries=1, first=1760)],
     vantage=(bank_dx(0) - 8, 1, -90, 14),
     note='初态：亲油在西岸，两只子油已学会操帽（技能 sailing），各戴着夹木棍的帽子，体型 0.20，亲油的帽载得下两只。每只子油按自己的数值选一次（日志 [aquatic] convoy choice choice= convoy= squeeze=）：'
          '大胆的 CONVOY：[aquatic] convoy start mode=convoy → 放帽上帽（[hat] placed owner=子油）→ [aquatic] convoy leash distance= limit=（limit 在 3..6）；胆小的 SQUEEZE：[intent] start id=board_parent。'
          '第 1800 tick 亲油营养降到 30，岸上有苹果，她返岸：并行的子油 [intent] start id=come_ashore，挤上船的 id=follow_ashore，或被亲油抱上岸（[family] carry grip → carry release target placement=ground）。亲油的 headcount 里并行的子油不记走失。' + _DESIRE_NOTE,
     reads=[('读大胆子油', f'yukkuri status {sel("bold")} raw'), ('读胆小子油', f'yukkuri status {sel("timid")} raw'),
            ('读亲油', f'yukkuri status {sel("a")} raw'), ('读最近的帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=5400,
                expect=[rf'\[aquatic\][^\n]*uuid={_uuid_text("kid_sails_family", "bold")}\b[^\n]* convoy choice choice=CONVOY',
                        rf'\[aquatic\][^\n]*uuid={_uuid_text("kid_sails_family", "timid")}\b[^\n]* convoy choice choice=SQUEEZE'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true', r'\[body\][^\n]* death settled',
                        r'\[hat\][^\n]* capsized cause=(?:shake|turbulence)\b'],
                verify=_kid_sails_family,
                readout=[f'yukkuri status {sel(n)} raw' for n in ('a', 'bold', 'timid')]))


def _kid_sails_independent(window):
    sid = 'kid_sails_independent'
    dep, ind = _uuid_text(sid, 'dep'), _uuid_text(sid, 'ind')
    if not re.search(r'\[aquatic\][^\n]*uuid=' + dep + r'\b[^\n]* convoy choice choice=', window):
        return 'the family child never chose how to go out with her'
    if re.search(r'\[aquatic\][^\n]*uuid=' + ind + r'\b[^\n]* convoy choice', window):
        return 'the independent young was treated as a family child'
    if re.search(r'\[intent\][^\n]*uuid=' + dep + r'\b[^\n]* start id=(?:set_out|cruise)\b[^\n]*source=drive:aquatic', window):
        return 'the family child lived its own owner life'
    if not re.search(r'\[intent\][^\n]*uuid=' + ind + r'\b[^\n]* start id=set_out\b[^\n]*source=drive:aquatic', window):
        return 'the independent young never set out on its own hat'
    return None


pond('kid_sails_independent', '独立的子油自己出航，没离巢的仍跟着家', '独立的子油自己出航，没离巢的仍跟着家',
     '岸上的亲油带着两只会划船的子油，名牌写着谁是谁。「已独立」的那只已经离家：自己把帽子放上水、自己划走，想去哪去哪。'
     '「没离巢」的那只还是家里的孩子：跟着亲油一起出航。',
     '几秒后开始下水，前两分钟看点最多',
     [*_sailing_family('kid_sails_independent', (('没离巢', 'dep', dict(boldness=90, attachment=10)),
                                                  ('已独立', 'ind', dict(boldness=70, attachment=30, extra='YukkuriIndependence:{Independent:1b}'))))],
     vantage=(bank_dx(0) - 8, 1, -90, 14),
     note='独立由离巢这一共用的生活阶段决定（`IndependenceLife.independent`，场景直接写入存档里的 Independent 标志，没有另建洞穴去走告别；离巢本身见“亚成离巢”场景）。'
          '独立的那只：[intent] start id=set_out（自己的出航欲望），没有 convoy choice；没离巢的那只：[aquatic] convoy choice，没有自己的 set_out / cruise。' + _DESIRE_NOTE,
     reads=[('读没离巢的子油', f'yukkuri status {sel("dep")} raw'), ('读已独立的子油', f'yukkuri status {sel("ind")} raw'),
            ('读亲油', f'yukkuri status {sel("a")} raw')],
     smoke=dict(ticks=3000,
                expect=[rf'\[intent\][^\n]*uuid={_uuid_text("kid_sails_independent", "ind")}\b[^\n]* start id=set_out\b[^\n]*source=drive:aquatic'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[needs\][^\n]* starvation damage accepted=true', r'\[body\][^\n]* death settled'],
                verify=_kid_sails_independent,
                readout=[f'yukkuri status {sel(n)} raw' for n in ('a', 'dep', 'ind')]))

pond('rescue_no_seat', '满载亲帽救起新生儿送上岸', '满载亲帽救起新生儿送上岸',
     '1.0 体型亲油的帽船载着四只自己的孩子：0.10 舱内赤油、0.19 和 0.285 幼体在头顶、0.28 会跳的子油在帽檐，载重 0.0530，在普通亲油的载重警戒线 0.0540（容量 0.0635 的 85%）之下，只差一只新生赤油的重量。尚未学爬的 0.19 体型新生赤油在离岸约九格的开阔水面上漂着，离最近的干岸七格开外，自己爬不出去；亲油聪明谨慎（智力 90、胆量 20、依恋 35），读帽船吃水读得准、不赌：划近后帽内、头顶、帽檐虽各有空位，她读到再多一只的载重越过自己能接受的上限，按满船处理：辫子托着它不放，把整只帽船划到岸边，靠岸后船停稳，帽檐上的子油先自己跳上岸，亲油再嘴叼起舱内赤油，带着辫中、嘴里和头顶的孩子经帽檐跳上岸，逐只放到干地，全家都在岸上，空帽留在岸边泊着不收。必须看见真实接起、离船和放下，孩子自己上岸不算救起',
     '约 30–90 秒',
     [],
     late=[yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=90, lead=True, uuid=uid('rescue_no_seat', 'a'),
              intelligence=90, boldness=20, attachment=35,
              fam='Version:3,Initialized:1b,Age:400000L,Nourishment:400000L,AdultScale:1f,Scale:1f', **pair_ready()),
           *[yk('marisa', bank_dx(0) - 2 - i, -i, f'crew{i}', stage='baby', aquatic=True,
                childhood=CHILDHOOD_HOPPING if size == .28 else 'Version:2,Newborn:1b,Landed:1b', also=('crew',),
                fam=_seat_family(size, 0, 0) + f',BirthScale:{size}f', **pair_ready())
             for i, size in enumerate((.10, .19, .285, .28))],
           f'execute as {sel_all("crew")} run yukkuri status set @s needs.nutrition 40',
           afloat('a', water_at(0, 3), True, sel_all('crew'), stick=True),
           _aquatic_young('rescue_no_seat', 'c1', bank_dx(0) + 9.5, 0, 'baby', 'a', dy=-.5,
                          fam=_seat_family(.19, 0, 0) + ',BirthScale:0.19f', childhood='Version:2,Newborn:1b,Landed:1b')],
     note=_INCIDENT_NOTE + '满船按她读到的载重判定（LoadSense）：除船长外每名乘员按体型^3 计重（1.0 体型帽容量 0.06352），她读到的是真实载重比×(1±σ)，σ 随智力缩小（智力 90 约 0.043），能接受的上限是警戒线 0.85 加胆量与依恋给的余量（这里只有 0.0375，上限 0.8875）。四只孩子的真实载重比 0.834（0.0530），她读到 0.80–0.87，照常带着；再加 0.19 孩子是 0.942（0.0599），她读到 0.90–0.98，越过上限，日志 [aquatic] load estimate … accept=false，按满船处理走送岸路线（放到帽上的 Release 若走到，也给 refused id=release … NO_ROOM … hull_full load=… capacity=… limit=…）。默认胆量与依恋的普通亲油上限约 1.04，会把它放上帽檐，不是本场景；智力≤25 且友善≥75 的亲油不读载重，照旧放置并照旧抽翻船概率。载重留一只孩子的余量，是因为抱起孩子本身也算一次载重变化：再往上加，抓取那一刻的翻船概率就会升到几个百分点，真实翻船又会把帽檐幼体甩进水里。乘员营养 40、无储粮，不靠成长撑满。逐只 scenario place 显示 CABIN/HEAD/BRIM。新生赤油在亲帽放下后才入水。观察同一孩子 grab → 划回岸边、船停稳 → 帽檐子油 follow_ashore 自己 hop 落岸 → 舱内赤油 carry grip hold=mouth → 亲油 hop → 四次 release → rescue end outcome=set_down（空帽留在岸边泊着，不收）；帽上不留孩子，送岸期间无 child separation lost=true。',
     reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读子油', f'yukkuri status {sel("c1")} raw')],
     capture=dict(shots=(1, 40, 200, 400, 600, 800, 1000), sequences=((140, 1000, 5),), observe=False,
                  views={'wide': dict(follow='@e[type=mcyukkuri:placed_hat,limit=1]', offset=(3.0, 1.6, 0)),
                         'parent': dict(follow='@e[tag=scn_a,limit=1]', offset=(-1.5, 1.1, 1.4))}),
     smoke=dict(ticks=1800, expect=[r'\[hat\][^\n]* scenario place [^\n]*place=CABIN\b[\s\S]*\[hat\][^\n]* scenario place [^\n]*place=HEAD\b[\s\S]*\[hat\][^\n]* scenario place [^\n]*place=BRIM\b',
                                    r'\[hat\][^\n]* scenario afloat prepared [^\n]*young=4\b',
                                    rf'\[aquatic\][^\n]*uuid={_uuid_text("rescue_no_seat", "a")} [^\n]* load estimate [^\n]*accept=false',
                                    r'\[incident\][^\n]* decide [^\n]*chance=1 [^\n]*accepted=true',
                                    rf'carry grip [^\n]*uuid={_uuid_text("rescue_no_seat", "c1")}[^\n]*hold=braid'
                                    r'[\s\S]*\[family\][^\n]* carry grip [^\n]*hold=mouth',
                                    rf'carry grip [^\n]*uuid={_uuid_text("rescue_no_seat", "c1")}'
                                    rf'[\s\S]*\[action\][^\n]*uuid={_uuid_text("rescue_no_seat", "a")}[^\n]* end id=hop outcome=DONE'
                                    rf'[\s\S]*\[action\][^\n]*uuid={_uuid_text("rescue_no_seat", "a")}[^\n]* end id=release outcome=DONE detail=released'
                                    rf'[\s\S]*rescue end result=DONE outcome=set_down faller={_uuid_text("rescue_no_seat", "c1")}',
                                    r'\[water\][^\n]* phase=\w+ -> RECOVER',
                                    # The brim young hops ashore by itself, before the parent follows with the carried ones.
                                    rf'end id=follow_ashore result=DONE[\s\S]*\[action\][^\n]*uuid={_uuid_text("rescue_no_seat", "a")}[^\n]* end id=hop outcome=DONE'],
                forbid=[*_WATER_SMOKE_FORBID, r'rescue refused', r'\[body\][^\n]* death settled\b', r'cause=inWall'],
                verify=seat_unload_result, readout=_water_readouts('a', 'c1')))



# Smoke windows allow 1.5 times the three-minute upper bound, at 20 ticks per second.
_BOAT_SMOKE_START = (r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true'
                     r'[\s\S]*\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=true')
_BOAT_SMOKE_FORBID = [r'\[hat\][^\n]* scenario afloat prepared [^\n]*owner_aboard=false',
                      r'\[aquatic\][^\n]* spawn refused reason=(?:no_hat|no_water|no_floor)\b']


def _boarding_other_parent(window, left, child, parents, newborns):
    """One captain's manifest can close while a newborn is already boarding the other hull, or asleep beside the other parent."""
    captain, tick = left.groups()
    if captain not in parents:
        return False
    other = next(parent for parent in parents if parent != captain)
    before, after = window[:left.start()], window[left.end():]
    manifest = r' set_out complete hat=(\S+) aboard=\d+/\d+ children=\[([^\]\n]*)\]'
    # A young that dozed off after the captain stepped aboard is not lifted in its sleep: the other parent takes it once it is awake.
    if f'{child}=asleep' in left[0]:
        return any(child in ride[2] for ride in re.finditer(rf'uuid={other} [^\n]*' + manifest, after))
    if f'{child}=did_not_board' not in left[0]:
        return False
    first = re.search(rf'uuid={captain} t={tick} [^\n]*' + manifest, before)
    second = re.search(rf'uuid={other} [^\n]*' + manifest, after)
    if not first or not second or first[1] == second[1]:
        return False
    rides = set(second[2].split(', '))
    if child not in rides or not newborns <= rides.union(first[2].split(', ')):
        return False
    # Both attempts must span the first departure. A later rescue cannot clear a missed ride.
    def overlaps(actor, intent, why=''):
        event = rf'\[intent\][^\n]*uuid={actor} [^\n]* (?:start|end) id={intent}\b[^\n]*'
        prior, following = re.findall(event, before), re.search(event, after)
        if (prior and f' start id={intent} ' in prior[-1] and why in prior[-1]
                and following and f' end id={intent} result=DONE' in following[0]):
            return following.start()
        return None

    sailed = overlaps(other, 'set_out')
    boarded = overlaps(child, 'board_parent', f'why=parent={other} parent_aboard=true doing=set_out')
    if sailed is None or sailed >= second.start() or boarded is None:
        return False
    attachments = list(re.finditer(rf'uuid={child} [^\n]* (mount host=\S+|dismount at=\S+)', after[:second.start()]))
    return bool(attachments) and attachments[-1].start() < boarded and attachments[-1][1] == f'mount host={second[1]}'


def _stopped_by_her_count(window, mother, departure):
    """A newborn her companion memory has let go of no longer holds her ashore: the count before she casts off does (aquatic-marisa.md)."""
    end = re.compile(rf'\[intent\][^\n]*uuid={mother} [^\n]* end id=set_out result=(\w+)').search(window, departure.end())
    if 'id=set_out' not in departure[0] or end is None or end[1] != 'INTERRUPTED':
        return False
    stood = window[departure.end():end.start()]
    if re.search(rf'\[action\][^\n]*uuid={mother} [^\n]* start id=(?!await\b|face\b)|uuid={mother} [^\n]* mount host=', stood):
        return False
    then = re.compile(rf'\[intent\][^\n]*uuid={mother} [^\n]* start id=(\S+)[^\n]*').search(window, end.end())
    return then is not None and then[1] == 'count_young' and 'basis=DEPARTURE' in then[0]


def shore_birth_result(window):
    """Every child is aquatic, born clear on land after the mother's exit, and survives."""
    problem = water_aftermath(window)
    if problem:
        return problem
    expected = re.search(r'uuid=(\S+)[^\n]*conceived brood=(\S+)[^\n]*children=(\d+)', window)
    born = re.findall(r'\[family\][^\n]*uuid=(\S+)[^\n]* born brood=(\S+)[^\n]*', window)
    if expected is None or len(born) != int(expected[3]) or any(brood != expected[2] for _, brood in born):
        return 'birth count differs from the conceived brood'
    mother = expected[1]
    late = re.search(r'\[aquatic\][^\n]* birth shore return brood=\S+ remaining=(\d+)', window)
    if late is None:
        return 'the late interval never announced her shore return'
    first_departure = re.search(rf'uuid={mother}[^\n]* start id=come_ashore\b', window)
    if first_departure is None or first_departure.start() < late.start():
        return 'the mother left the water before the late interval'
    if not re.search(rf'uuid={mother}[^\n]* dismount [^\n]*cause=hop_takeoff'
                     rf'[\s\S]*uuid={mother}[^\n]* end id=hop outcome=DONE'
                     rf'[\s\S]*uuid={mother}[^\n]* delivery labor started', window):
        return 'mother did not hop ashore before labour'
    completed = re.search(rf'uuid={mother}[^\n]* delivery complete', window)
    if re.search(rf'uuid={mother}[^\n]* start id=set_out\b', window[late.end():completed.start()]):
        return 'mother tried to set out again after the shore-birth trigger'
    for child, _ in born:
        line = re.search(rf'\[family\][^\n]*uuid={child}[^\n]* born [^\n]*', window)[0]
        if 'subspecies=AQUATIC_MARISA' not in line or 'motherGrounded=true' not in line or 'bodyClear=true' not in line:
            return f'newborn {child} is not aquatic, ashore and clear of bodies'
        if not re.search(rf'uuid={child}[^\n]* birth landed [^\n]*water=false[^\n]*outcome=(?:GROUND|HAT|NEST)\b', window):
            return f'newborn {child} never landed safely'
        if re.search(rf'\[water\][^\n]*uuid={child}[^\n]* entered at=', window):
            return f'newborn {child} entered water after its dry birth'
        for health in re.findall(rf'uuid={child}[^\n]* damage cause=drown health=[\d.]+ -> ([\d.]+)', window):
            if float(health) < 8:
                return f'newborn {child} fell below health 8 from water'
        if not re.search(rf'uuid={child}[^\n]* first meal swallowed', window):
            return f'newborn {child} did not swallow its first meal'
        if not re.search(rf'uuid={child}[^\n]* first toilet completed', window):
            return f'newborn {child} did not complete newborn care'
    if not re.search(rf'scenario afloat prepared [^\n]*young=2\b', window):
        return 'initial rider count differs'
    parents = re.search(r' born brood=[^\n]* mother=(\S+) father=(\S+)', window).groups()
    labour = re.search(rf'uuid={mother}[^\n]* delivery labor started', window)
    # Both initial young are juveniles, so each takes the brim and hops ashore on its own (the head is offered only to a baby).
    for child, place in re.findall(r'uuid=(\S+)[^\n]* scenario place [^\n]*place=(HEAD|CABIN|BRIM)\b', window):
        if child in parents:
            continue
        if place != 'BRIM':
            return f'initial rider {child} took {place}, not the brim a hopping juvenile takes'
        if not re.search(rf'uuid={child}[^\n]* dismount [^\n]*cause=hop_takeoff'
                         rf'[\s\S]*uuid={child}[^\n]* end id=hop outcome=DONE', window[:labour.start()]):
            return f'initial rider {child} never hopped ashore before labour'
    if re.search(r'\[body\][^\n]* death settled|cause=starv|brood cancelled', window):
        return 'birth family died, starved or lost its brood'
    postpartum = window[completed.end():]
    if not re.search(rf'uuid={mother}[^\n]* set_out held reason=newborn_care', postpartum):
        return 'mother did not remain ashore for newborn care'
    for departure in re.finditer(rf'uuid={mother}[^\n]* start id=(?:set_out|resolve_own_hat)\b', postpartum):
        if any(not re.search(rf'uuid={child}[^\n]* first toilet completed', postpartum[:departure.start()]) for child, _ in born) \
                and not _stopped_by_her_count(postpartum, mother, departure):
            return 'mother tried to leave the newborn care phase for her boat'
        if 'id=resolve_own_hat' in departure[0]:
            for child, _ in born:
                attachments = re.findall(rf'uuid={child}[^\n]* (mount host=\S+|dismount at=\S+)', postpartum[:departure.start()])
                if not attachments or not attachments[-1].startswith('mount '):
                    return 'mother reclaimed alone while a newborn was still unboarded'
    newborns = {child for child, _ in born}
    for left in re.finditer(r'\[aquatic\][^\n]*uuid=(\S+) t=(\d+) [^\n]* set_out left_ashore=[^\n]*', postpartum):
        for child in newborns:
            if child in left[0] and not _boarding_other_parent(postpartum, left, child, parents, newborns):
                return 'a newborn was excused from family loading and left ashore'


pond('birth_boat_missed', '临产划回岸边，放下孩子再生产', '临产划回岸边，放下孩子再生产',
     '水生母油先照常在水上活动（划船、吃帽里的粮、出航），临产准备时才停出航、划回岸边，经帽檐下船，'
     '随后按陆地接生帽／窝／地面规则分娩。'
     '初始两只子油都坐在帽檐上，随母船返岸时各自跳上岸。'
     '每只新生儿都应戴水生圆帽、在身体外出生并落在岸上；本窗口观察出生与留岸照护。幼体完成首餐、首便、能集合后才走普通亲子装载，全部新生儿上船才算出航完成。'
     '双亲同时出航时，先走一方未载的幼体须已在登另一方的帽，且确实随船出发；登船时睡着的幼体留给还在岸上的另一方，醒后随它出航。',
     '约 3–5 分钟（先水上生活，进入临产准备后返岸，留岸继续孕程）',
     [yk('marisa', bank_dx(0), 0, 'mother', aquatic=True, yaw=-90, lead=True, **pair_ready()),
      yk('marisa', bank_dx(4), 4, 'father', aquatic=True, yaw=-90, **pair_ready()),
      *[yk('marisa', bank_dx(dz), dz, name, stage=stage, aquatic=True,
           childhood=readiness, fam=_seat_family(size, nourishment, age), also=('crew',), label=label, **pair_ready())
        for name, dz, stage, size, nourishment, age, readiness, label in (
            # Each with its own size's nourishment, else it grows on the first tick. These two weigh about 0.55 of her hull's capacity
            # and with both newborns 0.70, so the family still fits, under the load warning (0.85), after the meals of the scene.
            ('k1', 1, 'child', .30, 126000, 144000, CHILDHOOD_CRAWLING_READY, '较大的子油'),
            ('k2', -1, 'child', .20, 84000, 144000, CHILDHOOD_HOPPING, '会跳的小子油'))],
      item('minecraft:apple', 8, bank_dx(0) - 2, 0),
      *pond_rim_seagrass(),
      f'yukkuri scenario bond {sel("mother")} {sel("father")}',
      afloat_now('mother', water_at(0, 3), True, sel_all('crew'), stick=True),
      afloat_now('father', water_at(4, 3), True, sel('father'), stick=True)],
     late=[*[f'yukkuri scenario kin {sel("mother")} {sel(k)} false' for k in ('k1', 'k2')],
           f'yukkuri scenario birth {sel("mother")} {sel("father")} near_term "0.16,0.17"'],
     note='开场实体全部可见，准备后坐进各自浮着的帽子；岸上有八个真实苹果供孕期取食，整圈岸边浅水里是真实海草，是产后水生的食物。'
          '本胎两只出生体型 0.16、0.17，不符合自帽分娩空间；读 birth route=shore 的 growth/growth_max。先看母油照常在水上活动，`[aquatic] birth shore return` 之后才 come_ashore '
          '→ hop 离船落地 → delivery labor started → born → birth landed；'
          '出生数对照 conceived children 与 born index，“读本胎新生儿”排除初始 crew；产后应见 set_out held reason=newborn_care，母油留岸，不重新登船离开新生儿。'
          '产后喂食只看水草与帽内存粮：`feed source selected … source=plant 1 minecraft:seagrass`（她落在别处够不到水草时 `source=hat larder`），'
          '不得走回岸上苹果那头。' + _DESIRE_NOTE,
     reads=[('读母油与产程', f'yukkuri status {sel("mother")} raw'), ('读父油', f'yukkuri status {sel("father")} raw'),
            ('读本胎新生儿', f'yukkuri status {NEWBORNS[:-1]},tag=!crew] raw'),
            ('读初始乘员', f'yukkuri status {sel_all("crew")} raw')],
     smoke=dict(ticks=7200, expect=[_BOAT_SMOKE_START, r'\[choreo\][^\n]* beat id=live_birth\b',
                                   r'\[aquatic\][^\n]* birth shore return brood=\S+ remaining=\d+',
                                   r'\[intent\][^\n]* start id=come_ashore[^\n]*birth=[1-9]',
                                   r'\[family\][^\n]* feed source selected [^\n]*source=(?:plant 1 minecraft:seagrass|hat larder)\b',
                                   r'\[family\][^\n]* delivery complete\b',
                                   r'\[family\][^\n]* birth landed [^\n]*outcome=(?:HAT|GROUND|NEST)\b'],
                forbid=_BOAT_SMOKE_FORBID + [r'\[body\][^\n]* death settled\b', r'birth landed [^\n]*outcome=WATER\b',
                                            r'\[water\][^\n]* entered at=[^\n]*action=walk owner=drive:aquatic\b'],
                verify=shore_birth_result,
                readout=_water_readouts('mother', 'father', 'k1', 'k2') + [f'yukkuri status {NEWBORNS[:-1]},tag=!crew] raw']),
     capture=dict(shots=(1, 40, 600, 1200, 1800, 2400, 4800), sequences=((600, 1800, 5),),
                  views={'': dict(follow='@e[tag=scn_mother,limit=1]', offset=(-1.0, 1.8, 1.2))}))


def hat_birth_result(window):
    born = re.findall(r'\[family\][^\n]*uuid=(\S+)[^\n]* born [^\n]*index=(\d+)[^\n]*kind=LIVE', window)
    if len(born) != 2:
        return f'expected two newborns, got {len(born)}'
    mother = re.search(r' born brood=[^\n]* mother=(\S+)', window)[1]
    care_done = []
    for child, index in born:
        landing = re.search(rf'uuid={child}[^\n]* birth landed [^\n]*outcome=(HAT|WATER)\b', window)
        if not landing:
            return f'newborn {index} never landed'
        # A newborn may miss the hollow and come down in the water (the user's rule); the ordinary rescue then takes it.
        if landing[1] == 'HAT':
            if not re.search(rf'uuid={child}[^\n]* birth landed [^\n]*water=false[^\n]*outcome=HAT\b', window):
                return f'newborn {index} HAT landing was not dry'
            if not re.search(rf'uuid={child}[^\n]* contact host=', window):
                return f'newborn {index} has no real hull contact'
            if re.search(rf'\[water\][^\n]*uuid={child}[^\n]* (?:entered at=|damage cause=drown)', window):
                return f'newborn {index} entered the water after a hat landing'
        else:
            if not re.search(rf'\[aquatic\][^\n]* rescue start [^\n]*faller={child}\b', window):
                return f'newborn {index} landed in the water and no rescue started'
            if not re.search(rf'\[aquatic\][^\n]* rescue end [^\n]*outcome=\S+ [^\n]*faller={child}\b', window):
                return f'newborn {index} rescue never ended'
        if not re.search(rf'uuid={child}[^\n]* first meal swallowed', window):
            return f'newborn {index} did not swallow its first meal'
        toilet = re.search(rf'uuid={child}[^\n]* first toilet completed', window)
        if not toilet:
            return f'newborn {index} did not complete newborn care'
        care_done.append(toilet.end())
    if re.search(rf'turn push [^\n]*(?:by={mother}|rider={mother})\b', window[:max(care_done)]):
        return 'mother moved or pushed a rider during cabin care'
    if re.search(r'\[body\][^\n]* death settled|starvation damage|brood cancelled', window):
        return 'birth family died, starved or lost its brood'


pond('birth_hat_own', '独自在自己帽里生下两只赤油', '独自在自己帽里生下两只赤油',
     '临产水生母油独坐自己的浮帽；本胎两只出生体型 0.12、0.125，按真实空间判定留在水上。'
     '母油面向船头分娩，赤油从出口落到帽内空处，触布后才附着；落点偏了也可落水，落水赤油走正常救援。'
     '父油有自己的浮帽，产程里划到她帽旁守候。产后用真实粮食嚼糜喂幼、护理首便。',
     '约 3–6 分钟',
     [yk('marisa', bank_dx(0), 0, 'mother', aquatic=True, yaw=-90, lead=True, **pair_ready()),
      yk('marisa', bank_dx(4), 4, 'father', aquatic=True, yaw=-90, **pair_ready()),
      *pond_rim_seagrass(),
      f'yukkuri scenario bond {sel("mother")} {sel("father")}',
      afloat_now('mother', water_at(0, 3), True, sel('mother'), food=8, stick=True),
      afloat_now('father', water_at(4, 3), True, sel('father'), food=4, stick=True)],
     late=[
           f'yukkuri scenario birth {sel("mother")} {sel("father")} near_term "0.12,0.125"'],
     note='看 birth route=own_hat 的胎数、体型与空间判定；hat birth exit 的产程与片段时刻；'
          '父油 [aquatic] guard start → guard arrive（划到她帽旁、不在出口那侧）→ guard end；'
          '新生儿 birth landed outcome=HAT 触布附着，或落水 outcome=WATER 后走正常救援（rescue start/end），然后首餐首便。'
          '帽形和普通分娩时钟不变，初态没有新生儿。'
          '五秒后三下摇翻父油那只帽（母亲的分娩不受影响）：木棍与粮随翻覆漂出，父油游回扶正、爬回帽里，再没木棍就去水上把漂着的木棍取回帽里。'
          '岸边浅水里有真实海草，是本场景水生家庭上岸后唯一的水草食源。',
     reads=[('读母油与产程', f'yukkuri status {sel("mother")} raw'),
            ('读本胎新生儿', f'yukkuri status {NEWBORNS} raw')],
     smoke=dict(ticks=7200,
                commands=[(tick, f'execute at {sel("father")} run yukkuri scenario shake '
                                '@e[type=mcyukkuri:placed_hat,distance=..8,sort=nearest,limit=1]') for tick in (60, 70, 80)],
                expect=[_BOAT_SMOKE_START, r'scenario afloat prepared [^\n]*food=8', r'birth route=own_hat reason=fit',
                                  r'\[aquatic\][^\n]* guard start mate=\S+ mother=\S+',
                                  r'\[aquatic\][^\n]* guard arrive mate=\S+ mother=\S+',
                                  r'hat birth exit index=0', r'hat birth exit index=1', r'delivery complete',
                                  r'departure held reason=newborn_care',
                                  r'\[hat\][^\n]* capsized cause=shake[\s\S]*\[hat\][^\n]* righted cause=\w+'
                                  r'[\s\S]*\[hat\][^\n]* boarded rider=\S+[^\n]*own=true'
                                  r'[\s\S]*\[intent\][^\n]* start id=fetch_stick\b'
                                  r'[\s\S]*\[aquatic\][^\n]* stick taken [^\n]*stowed_in=hat'],
                forbid=_BOAT_SMOKE_FORBID + [r'\[body\][^\n]* death settled'],
                verify=hat_birth_result,
                readout=_water_readouts('mother', 'father') + [f'yukkuri status {NEWBORNS} raw']))

pond('first_voyage', '子油跳上岸，自己放帽划一圈', '子油跳上岸，自己放帽划一圈',
     '亲油与处于初航欲望带的子油已坐在近岸亲帽里；子油能自己吃、会跳和学习，戴着夹有一根木棍的帽子，'
     '还没自己操过帽。晴天静水里，子油想试试自己的帽子（越大胆越想）：先从亲帽跳上岸，再走到有静水和船位的地方把自己的帽子放到水面上、'
     '跳进去，用木棍划到亲船旁两三格外的开阔水面绕一下，再划回岸边跳上岸，从岸沿把帽子收回戴上；回到岸上戴好帽子才算学会操帽，之后仍是家里的孩子，落水能自己爬回、'
     '扶正帽子。路上翻帽或滑落是真实的，这次初航失败；落水救助按功能说明的水生规则执行',
     '约 2–4 分钟（可倍速）',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=0, lead=True, uuid=uid('first_voyage', 'a'), kit='minecraft:stick',
         **{**pair_ready(), 'energy': 20}),
      _aquatic_young('first_voyage', 'c1', bank_dx(1), 1, 'child', 'a', fam=_seat_family(.34), kit='minecraft:stick', boldness=75),
      afloat('a', water_at(0, 1.45), True, sel('c1'))],
     note='初态：子油位于初航欲望带，尚未学会航行，固食、跳跃与学习条件已具备，自己的帽里有真实木棍。亲油近岸低体力歇泊，子油从亲帽的真实座位开始初航。'
          '日志：子油 [intent] start id=first_voyage（why 中 boldness、size、ratio）→ [aquatic] first_voyage start … from=parent_hat → [action] end id=hop outcome=DONE（离亲帽）→ [action] start id=walk（找船位）→ '
          '[aquatic] berth → [hat] placed … water=true kit=minecraft:stick → [action] start id=hop → [body] mount … → [aquatic] route purpose=first_voyage → '
          '[action] start id=paddle → [aquatic] first_voyage rounded → [intent] start id=come_ashore → [action] start id=hop → [intent] start id=resolve_own_hat → [action] start id=take_prop → '
          '[skill] learned ability=SAILING grade=1 source=voyage → [aquatic] first_voyage success。帽子漂离岸沿时子油或亲油在岸边俯身用辫子划水把帽子招回：[action] start id=beckon … → '
          '[action] end id=beckon outcome=DONE detail=at_bank（招失败后同一次不再招，改等漂近）；帽子靠岸记 [hat] moored，帽檐搭上岸沿记 [hat] beached。'
          '初航记 [aquatic] first_voyage fail … in_water=true 与 first_voyage cooldown（第二天早上前不再试）。' + _DESIRE_NOTE,
     reads=[('读子油', f'yukkuri status {sel("c1")} raw'), ('读航行技能', f'data get entity {sel("c1")} YukkuriSkills'),
            ('读亲油', f'yukkuri status {sel("a")} raw'), ('读最近的帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=4800, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*young=1\b',
                                   rf'\[aquatic\][^\n]*uuid={_uuid_text("first_voyage", "c1")}[^\n]* first_voyage start [^\n]*from=parent_hat\b'
                                   rf'[\s\S]*\[action\][^\n]*uuid={_uuid_text("first_voyage", "c1")}[^\n]* end id=hop outcome=DONE'
                                   rf'[\s\S]*\[hat\][^\n]* placed owner={_uuid_text("first_voyage", "c1")}\b',
                                   r'\[body\][^\n]* mount [^\n]*cause=hop_contact\b',
                                   r'\[aquatic\][^\n]* first_voyage success\b',
                                   r'\[skill\][^\n]* learned ability=SAILING grade=1 source=voyage'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b'], readout=[f'yukkuri status {sel("c1")} raw']))


pond('first_voyage_brim', '子油在帽檐脱帽放水划一圈', '子油在帽檐脱帽放水划一圈',
     '亲油坐在离岸四格以外的开阔静水里歇泊，帽里有粮和木棍；处于初航欲望带的子油站在亲帽的帽檐上（它太大，帽里容不下），能自己吃、会跳和学习，戴着夹有一根木棍的帽子，'
     '还没自己操过帽。周围没有一跳够得着的岸，子油想试试自己的帽子（越大胆越想）：在帽檐上面向水面脱下自己的帽子放到亲船旁的静水上，'
     '再一步从亲帽帽檐跳进自己的帽子（跳向与朝向一致），用木棍划到亲船旁两三格外的开阔水面绕一下，再划回岸边跳上岸，从岸沿把帽子收回戴上；'
     '回到岸上戴好帽子才算学会操帽；会操帽不等于独立，之后它仍是家里的孩子，出航时自己选并行或挤上亲船（见“会操帽的子油仍是家里的孩子”）。路上翻帽或滑落是真实的，这次初航失败；落水救助按功能说明的水生规则执行',
     '约 2–4 分钟（可倍速）',
     [yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=0, lead=True, uuid=uid('first_voyage_brim', 'a'), kit='minecraft:stick',
         **{**pair_ready(), 'energy': 20}),
      _aquatic_young('first_voyage_brim', 'c1', bank_dx(1), 1, 'child', 'a', fam=_seat_family(.34), kit='minecraft:stick', boldness=75),
      afloat('a', water_at(0, 6), True, sel('c1'), food=4)],
     note='初态：子油位于初航欲望带，尚未学会航行，固食、跳跃与学习条件已具备，自己的帽里有真实木棍；亲油在离岸 4 格以外的静水里低体力歇泊，'
          '帽里有四份苹果和一根木棍，子油站在亲帽帽檐的真实位置上，岸边没有可跳的落点。'
          '日志：子油 [intent] start id=first_voyage → [aquatic] first_voyage start … from=parent_hat → [aquatic] first_voyage route=brim reason=no_bank_in_hop_reach → '
          '[action] end id=face → [action] start id=place_prop → [hat] placed … water=true kit=minecraft:stick → '
          '[aquatic] first_voyage hat set on water → [action] start id=hop（亲帽帽檐跳进自己的帽，hop_leg 片段）→ [body] mount … cause=hop_contact → '
          '[aquatic] first_voyage hopped onto own hat … aboard=true → [aquatic] route purpose=first_voyage → [action] start id=paddle → [aquatic] first_voyage rounded → '
          '[intent] start id=come_ashore → … → [intent] start id=resolve_own_hat → [action] start id=take_prop → [skill] learned ability=SAILING grade=1 source=voyage → [aquatic] first_voyage success … route=brim。'
          '两顶帽子的帽檐相距 0.05 格并排漂着，不重叠；亲船静止（速度极小）时才出发。' + _DESIRE_NOTE,
     reads=[('读子油', f'yukkuri status {sel("c1")} raw'), ('读亲油', f'yukkuri status {sel("a")} raw'), ('读最近的帽子', f'data get entity {_HAT}')],
     smoke=dict(ticks=4800, expect=[r'\[hat\][^\n]* scenario afloat prepared [^\n]*young=1\b',
                                   rf'\[aquatic\][^\n]*uuid={_uuid_text("first_voyage_brim", "c1")}[^\n]* first_voyage start [^\n]*from=parent_hat\b'
                                   rf'[\s\S]*\[aquatic\][^\n]*uuid={_uuid_text("first_voyage_brim", "c1")}[^\n]* first_voyage route=brim\b'
                                   rf'[\s\S]*\[hat\][^\n]* placed owner={_uuid_text("first_voyage_brim", "c1")} hat=(\S+)[^\n]* water=true'
                                   rf'[\s\S]*\[body\][^\n]*uuid={_uuid_text("first_voyage_brim", "c1")}[^\n]* mount host=\1 cause=hop_contact'
                                   rf'[\s\S]*\[aquatic\][^\n]*uuid={_uuid_text("first_voyage_brim", "c1")}[^\n]* first_voyage hopped onto own hat [^\n]*aboard=true\b',
                                   r'\[aquatic\][^\n]* first_voyage success [^\n]*route=brim\b'],
                forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled\b', r'\[aquatic\][^\n]* first_voyage route=bank\b'],
                readout=[f'yukkuri status {sel("c1")} raw']))


# R6 (ruling 2026-11-27): the family sleeps on the water. Dusk starts the scene; the one time command lapses the night.
_NB = 'night_boat'
add(_NB, 'pond', '黄昏帽船泊静水，全家睡到天亮', '黄昏帽船泊静水，全家睡到天亮',
    '黄昏，亲油和两只赤油坐在离岸 3 格的帽船上（帽里有木棍），池中央是静水：亲油不上岸，场景几秒后天黑，她在原处等孩子坐稳、帽船停稳，然后躺下睡；两只赤油各自在舱里躺下睡。'
    '过一阵（场景用一条时间命令快进整夜）天亮，亲油先醒、说早安，赤油也醒，一家照常继续白天',
    '约 2–3 分钟（夜里的睡眠已快进）',
    [*BY_ID['pond'].biome_commands(),
     yk('marisa', bank_dx(0), 0, 'a', aquatic=True, yaw=-90, lead=True, uuid=uid(_NB, 'a'), nutrition=100, energy=60, hygiene=100),
     *[yk('marisa', bank_dx(dz), dz, name, stage='baby', aquatic=True, yaw=-90, uuid=uid(_NB, name), also=('crew',),
          kin=f'Mother:{uuid_nbt(uid(_NB, "a"))}', fam=_seat_family(size, nourishment, age), childhood=CHILDHOOD_CRAWLING_READY, **pair_ready())
       for name, dz, size, nourishment, age in (('k1', 1, .16, 22909, 36000), ('k2', -1, .20, 84000, 76000))],
     afloat_now('a', water_at(0, 3), True, sel_all('crew'), stick=True)],
    env={'time': 'dusk'}, vantage=(-6, 6, -90),
    # the museum clock stands still: 12500 is dusk (still day for the body), 13000 is night, 23800 is the next morning
    late=[Retry('time set 13000', sel('a'), tries=1, first=200), Retry('time set 23800', sel('a'), tries=1, first=2200)],
    note='日志：[aquatic] night_rest berth=…（stay=true：她这格本就是静水，原处不动）→ night_rest asked captain=true（亲油，要等帽船停稳）与 captain=false（赤油）→ '
         '[sleep] begin source=fatigue full=true … carrier=true → [sleep] beat=lie_down face=sleep line=sleep；天亮 [sleep] end source=fatigue full=true cause=rested → '
         '[sleep] beat=wake face=neutral line=awake。下雨、打雷、帽船被晃或孩子落水会先把亲油叫醒（[sleep] woken by danger reason=…），之后按白天的欲望处理（回岸或救孩子）。'
         + _DESIRE_NOTE,
    reads=[('读亲油', f'yukkuri status {sel("a")} raw'), ('读赤油一', f'yukkuri status {sel("k1")} raw'), ('读赤油二', f'yukkuri status {sel("k2")} raw'),
           ('读帽子', f'data get entity {_HAT}')],
    capture=dict(shots=(1, 600, 1500, 2000), sequences=((300, 2000, 100),)),
    smoke=dict(ticks=3200,
               expect=[r'\[aquatic\][^\n]* night_rest berth=[^\n]*stay=true',
                       r'\[aquatic\][^\n]* night_rest asked captain=true\b',
                       r'\[aquatic\][^\n]* night_rest asked captain=false\b',
                       r'\[sleep\][^\n]* begin source=fatigue full=true [^\n]*carrier=true',
                       r'\[sleep\][^\n]* beat=lie_down face=sleep line=sleep carrier=true',
                       r'\[sleep\][^\n]* end source=fatigue full=true cause=rested\b',
                       r'\[sleep\][^\n]* beat=wake face=neutral line=awake carrier=true cause=rested'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[body\][^\n]* death settled', r'\[sleep\][^\n]* woken by danger',
                       r'\[intent\][^\n]* start id=come_ashore\b', r'\[intent\][^\n]* start id=set_out\b',
                       r'\[aquatic\][^\n]* night_rest end result=(?:EXHAUSTED|LOST)',
                       r'\[needs\][^\n]* starvation damage accepted=true'],
               readout=[f'yukkuri status {sel(who)} raw' for who in ('a', 'k1', 'k2')] + [f'data get entity {_HAT} Riders']))

# Deck order of the pond field: solo life, family on the boat, falling in and rescue, birth, then hat handling and hull physics.
POND_TOUR = (
    'water_colony', 'sail', 'afloat_stick', 'cargo', 'hat_larder',
    'afloat_family', 'afloat_family_gather', 'afloat_family_ashore', 'shore_family', 'rest_aboard', 'night_boat',
    'kid_boat_play', 'rain_ashore', 'rain_hat_fetch', 'own_hat_placed', 'boat_toilet', 'rump_dance_boat', 'rump_dance_boat_carrying', 'first_voyage', 'first_voyage_brim', 'kid_sails_family', 'kid_sails_independent',
    'hat_sever_tearful', 'hat_sever_cold', 'hat_sever_freeze', 'hat_sever_sulk', 'hat_sever_dim', 'hat_load_warning', 'hat_load_misjudge', 'hat_headcount', 'hat_ferry', 'hat_left_ashore_sever',
    'self_rescue', 'shake_ashore', 'ledge_spit', 'worn_hat_boat', 'rescue_child', 'rescue_no_seat',
    'birth_boat_missed', 'birth_hat_own', 'shore_capsized', 'shore_hat_beckon', 'shore_capsized_far',
    'hat_swap', 'shake_capsize', 'hat_push', 'hat_current',
    'hat_grounded_capsized')
assert sorted(POND_TOUR) == sorted(scenario.id for scenario in BY_ID['pond'].scenarios), 'the pond tour must list every pond scene'
BY_ID['pond'].scenarios.sort(key=lambda scenario: POND_TOUR.index(scenario.id))



# A weak body (health 30%) crawls to its food; a starving one has an apple only on top of a two-block pillar (a hop it no longer has)
# and a second one on the ground nearer than the pillar's foot; it turns to that one and eats it.
_FG = {name: uid('frail_gait', name) for name in ('weak', 'gap')}
add('frail_gait', 'body', '重伤爬着去吃，饿虚弱的够不到高处', '重伤爬行、虚弱不蹦跳',
    '右边：生命只有 3/10 的灵梦离苹果 5 格，改用爬行走过去吃。远处中间：很饿很虚弱的灵梦只有两格高的石柱顶上有苹果（它不再蹦跳，上不去），身边地面另有一个，看它改去吃地面的那个',
    '约 1 分钟', [
        yk('reimu', -10, 0, 'weak', label='生命3·爬行', nutrition=40, energy=95, uuid=_FG['weak'], lead=True),
        yk('reimu', -10, 14, 'gap', label='营养5·虚弱', nutrition=5, energy=95, uuid=_FG['gap'], yaw=-90),
        block(-5, 0, 14, 'minecraft:stone'), block(-5, 1, 14, 'minecraft:stone'), item('minecraft:apple', 1, -5, 14, 'gap_food', dy=2.05),
        # A low wall parts the two lanes: otherwise whichever finishes first walks over and takes the other one's apple.
        box(-19, 0, 7, 2, 0, 7, 'minecraft:stone'),
        item('minecraft:apple', 1, -8, 12, 'gap_ground'),],
    # The apple is put down once it is hurt, or it walks over and eats it before there is anything to crawl for.
    late=[set_status('weak', 'health.health', 3), item('minecraft:apple', 1, -5, 0, 'weak_food')],
    env=DAY, vantage=(0, 16), reads=[(f'读{n}', f'yukkuri status {sel(n)} raw') for n in ('weak', 'gap')])


def _verify_frail_gait(window, trace):
    weak, gap = _clips(trace, _uuid_text('frail_gait', 'weak')), _clips(trace, _uuid_text('frail_gait', 'gap'))
    # The health is set a few seconds after spawn: judge the weak body from the tick its weakness began.
    began = re.search(rf'\[body\][^\n]* uuid={_uuid_text("frail_gait", "weak")} t=(\d+) [^\n]*weakness false -> true', window)
    if not began:
        return 'The weak body never became weak'
    ended = re.search(rf'\[body\][^\n]* uuid={_uuid_text("frail_gait", "weak")} t=(\d+) [^\n]*weakness true -> false', window)
    weak = [row for row in weak if int(began[1]) <= row[0] < (int(ended[1]) if ended else 1 << 60)]
    # It stays frail only while starving: its first swallow lifts it above the starvation line.
    fed = re.search(rf'\[meal\][^\n]* uuid={_uuid_text("frail_gait", "gap")} t=(\d+) [^\n]*swallowed', window)
    gap = [row for row in gap if row[0] < (int(fed[1]) if fed else 1 << 60)]
    if not re.search(rf'\[move\][^\n]* uuid={_uuid_text("frail_gait", "weak")} [^\n]*gait crawl cause=weak\b', window):
        return 'The weak body never crawled'
    for name, rows in (('weak', weak), ('gap', gap)):
        if hops := [row for row in rows if row[2] in _HOP_CLIPS]:
            return f'The {name} body hopped: {hops[0]}'
    if not re.search(rf'uuid={_uuid_text("frail_gait", "weak")} [^\n]*swallowed item=minecraft:apple', window):
        return 'The weak body never reached its apple'
    if not fed:
        return 'The starving body never ate the ground apple (it cannot reach the pillar apple)'


next(s for s in S if s.id == 'frail_gait').smoke = dict(
    # A crawl covers a few blocks a minute, and it may have wandered off before the apple is down.
    ticks=3000, expect=[], forbid=[r'\[body\][^\n]* invariant\b'], verify=_verify_frail_gait, verify_trace=True)


def _number_scenes():
    """Give every scene the number the registry holds, and refuse a registry that breaks the append-only rule."""
    codes, numbers = NUMBERS['fields'], NUMBERS['numbers']
    # Retired field codes stay reserved with their existing scene numbers.
    assert {field.id for field in FIELDS} <= set(codes), 'every active field needs a scene-number code'
    field_of = {code: fid for fid, code in codes.items()}
    assert len(field_of) == len(codes), 'two fields share a scene-number code'
    last = dict.fromkeys(codes, 0)
    used = {}
    for sid, number in numbers.items():
        match = re.fullmatch(r'([A-Z]{1,2})-(\d\d)', number)
        assert match and match[1] in field_of, (sid, number, 'a number is a known field code, a dash and two digits')
        assert number not in used, (sid, number, 'two scenes share a number', used.get(number))
        used[number] = sid
        assert int(match[2]) > last[field_of[match[1]]], \
            (sid, number, 'numbers are append-only: an entry takes a new index after the ones before it')
        last[field_of[match[1]]] = int(match[2])
    for scenario in S:
        assert scenario.id in numbers, f'scene {scenario.id} has no number in museum_scene_numbers.json'
        scenario.number = numbers[scenario.id]
        assert field_of[scenario.number.split('-')[0]] == scenario.field, (scenario.id, scenario.number, scenario.field)


_foster_parent = uid('kindness_adoption', 'missing')
_foster_adult = uid('kindness_adoption', 'foster')
_foster_child = uid('kindness_adoption', 'orphan')
_orphan_memory = (f'Mother:{uuid_nbt(_foster_parent)},KinAbsence:[{{Kin:{uuid_nbt(_foster_parent)},'
                  'Seen:0L,Dimension:"minecraft:overworld",Away:2100,Phase:5,Confirmed:1b}]')
add('kindness_adoption', 'family', '孤儿分食与认养亲', '孤儿分食与认养亲',
    '赤油确认原来的亲油已死。邻居嘴里只有一份苹果，先看她肯不肯递给赤油。赤油吃下后，看邻居是否接纳它，再到族谱里看养亲和原有亲缘。',
    '约 10–30 秒', [
        *shed(0, 0, half=4), *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest'),
        yk('reimu', -1.8, 0, 'foster', uuid=_foster_adult, friendliness=100, yaw=-90, lead=True,
           extra='YukkuriMouth:{Purpose:"MEAL",Items:[{id:"minecraft:apple",count:1}]}'),
        yk('reimu', -1.37, 0, 'orphan', uuid=_foster_child, stage='baby', nutrition=23, yaw=90, kin=_orphan_memory,
           childhood=CHILDHOOD_CRAWLING_READY),
        f'data merge entity {sel("foster")} {{YukkuriLife:{{MealTicks:1}}}}',
        home('foster', 0, 0),
    ], env=DAY, spot='pet_birth', vantage=(-5, 2, -120), reads=[
        ('读赤油营养', f'yukkuri status {sel("orphan")} raw'), ('读邻居照护', f'yukkuri status {sel("foster")} raw')])

_basket_comparison = 'basket_weakness'
_basket_display_yukkuri = [
    ('marisa', 'adult', True), ('reimu', 'adult', True),
    ('reimu', 'baby', True), ('chen', 'child', True), ('marisa', 'child', False),
]
_basket_display_frames = ['empty', 'plain', 'fine', 'large']
_basket_display_shopkeeper = 'basket_display_shopkeeper'
_basket_display_plain_frame = sel('basket_frame_plain')
_basket_display_fine_frame = sel('basket_frame_fine')
add(_basket_comparison, 'town', '运输篮：健康、受伤与药睡', '运输篮：健康、受伤与药睡',
    '先用空篮点健康油，再看受伤油的入篮反应。去石地放出受伤油。给第三只喷雾，趁没睡点一次，睡着后再试，随后也放回石地。用另一排药睡的个体试三种篮，先在手上看，再把装好的篮放上展示框，从正面辨认篮里的个体。',
    '喷雾约 5 秒后入睡', [
        yk('reimu', -5, 0, 'basket_healthy', uuid=uid(_basket_comparison, 'basket_healthy'), label='健康·陌生', lead=True),
        yk('reimu', 0, 0, 'basket_injured', uuid=uid(_basket_comparison, 'basket_injured'), label='受伤·陌生', extra='Health:4.0f'),
        yk('reimu', 5, 0, 'basket_sprayed', uuid=uid(_basket_comparison, 'basket_sprayed'), label='待喷雾·陌生'),
        box(-6, -1, 4, -2, -1, 7, 'minecraft:stone'),
        box(-2, 1, -8, 1, 1, -8, 'minecraft:stripped_oak_wood'),
        *[f'summon minecraft:item_frame ~{i - 1.5} ~1.5 ~-8.5 '
          f'{{Facing:2b,Tags:["scn","{tag("basket_frame_" + name)}"]'
          + (',Item:{id:"mcyukkuri:yukkuri_carrier",count:1}' if name == 'empty' else '') + '}'
          for i, name in enumerate(_basket_display_frames)],
        *[yk(kind, -3 + 1.5 * i, 2, f'basket_display_{i}', stage=stage, accessory=accessory,
             uuid=uid(_basket_comparison, f'basket_display_{i}'),
             extra='YukkuriBody:{HairLoss:1}' if not accessory else '')
          for i, (kind, stage, accessory) in enumerate(_basket_display_yukkuri)],
        *[f'data merge entity {sel(f"basket_display_{i}")} {{YukkuriLife:{{DrugSleep:600}}}}'
          for i in range(len(_basket_display_yukkuri))],
    ], give=['mcyukkuri:yukkuri_carrier', 'mcyukkuri:sleep_spray 1',
             'mcyukkuri:yukkuri_carrier_fine', 'mcyukkuri:yukkuri_carrier_large'], env=DAY, vantage=(0, 7),
    capture=dict(shots=(240,), sequences=(), observe=False, views={
        'player': dict(first_person_hand=True, prepare=(220, [
            f'item replace entity @p weapon.mainhand from entity {_basket_display_plain_frame} container.0',
            f'item replace entity {_basket_display_plain_frame} container.0 with minecraft:air',
        ])),
        'shopkeeper': dict(position=(5.15, 1.20, -1.15), look_at=(5.15, 1.02, -2.25), prepare=(220, [
            human('caretaker_sister', 5, -3, _basket_display_shopkeeper, 1, yaw=0)[:-1] + ',NoAI:1b}',
            f'item replace entity {sel(_basket_display_shopkeeper)} weapon.mainhand from entity {_basket_display_fine_frame} container.0',
            f'item replace entity {_basket_display_fine_frame} container.0 with minecraft:air',
        ])),
        'frame': dict(position=(1.5, 1.5, -9.8), look_at=(1.5, 1.5, -8.5)),
    }),
    smoke=dict(ticks=240, commands=[
        (50, 'yukkuri scenario basket plain'),
        (55, f'yukkuri scenario basket capture {sel("basket_healthy")}'),
        (60, f'yukkuri scenario basket capture {sel("basket_injured")}'),
        (70, 'yukkuri scenario basket release ~-6 ~-1 ~5'),
        (75, f'yukkuri scenario basket spray {sel("basket_sprayed")}'),
        (76, f'yukkuri scenario basket capture {sel("basket_sprayed")}'),
        (180, f'yukkuri scenario basket capture {sel("basket_sprayed")}'),
        (190, 'yukkuri scenario basket release ~-2 ~-1 ~5'),
        (196, f'yukkuri scenario basket capture {sel("basket_display_0")}'),
        (197, f'yukkuri scenario basket frame {sel("basket_frame_plain")}'),
        (198, 'yukkuri scenario basket fine'),
        (199, f'yukkuri scenario basket capture {sel("basket_display_1")}'),
        (200, f'yukkuri scenario basket frame {sel("basket_frame_fine")}'),
        (201, 'yukkuri scenario basket large'),
        *[(202 + i, f'yukkuri scenario basket capture {sel(f"basket_display_{i + 2}")}') for i in range(3)],
        (205, f'yukkuri scenario basket frame {sel("basket_frame_large")}'),
    ], expect=[
        rf'\[carrier\][^\n]* action=capture result=refused target={_uuid_text(_basket_comparison, "basket_healthy")} [^\n]* weakness=0\.0 ',
        rf'\[carrier\][^\n]* action=capture result=refused target={_uuid_text(_basket_comparison, "basket_sprayed")} [^\n]* spray_delay=[1-9]\d* ',
        *[rf'\[carrier\][^\n]* action=capture result=committed target={_uuid_text(_basket_comparison, name)} [^\n]* admission={admission}\b'
          for name, admission in (('basket_injured', 'WEAK'), ('basket_sprayed', 'UNCONSCIOUS'))],
        *[rf'\[carrier\][^\n]* action=release result=committed target={_uuid_text(_basket_comparison, name)} [^\n]* remaining=0\b'
          for name in ('basket_injured', 'basket_sprayed')],
        *[rf'\[scenario\][^\n]* action=basket_frame item=mcyukkuri:yukkuri_carrier{suffix} occupants={count}\b'
          for suffix, count in (('', 1), ('_fine', 1), ('_large', 3))],
        *[rf'\[carrier\][^\n]* action=capture result=committed target={_uuid_text(_basket_comparison, f"basket_display_{i}")} [^\n]* load={before}->{after} capacity=12\b'
          for i, before, after in ((2, 0, 1), (3, 1, 3), (4, 3, 5))],
    ], forbid=[rf'\[carrier\][^\n]* action=capture result=committed target={_uuid_text(_basket_comparison, "basket_healthy")}\b']))

add('oversized_nest', 'family', '灵胖进大草窝过夜', '灵胖进大草窝过夜',
    '体长到成体上限的胖灵梦从低沿迈进大草窝，躺下睡觉。天亮后窝外有食物，观察它从同一侧出窝。',
    '约 1 分钟', [*shed(0, 0, half=5), *large_nest(0, 0, 'mcyukkuri:large_wild_nest'),
        yk('reimu', .5, 3, 'deibu', lead=True, nutrition=72, rest_wait=60, adult_scale=1.2, deibu=True),
        *own('deibu'), home('deibu', 0, 0)],
    late=[Retry('function mcylab:util/time_dawn', sel('deibu'), tries=1, first=800),
          Retry(set_status('deibu', 'needs.nutrition', 25), sel('deibu'), tries=1, first=800),
          Retry(item('minecraft:apple', 1, .5, 4), sel('deibu'), tries=1, first=800)],
    env={'time': 'night'}, spot='pet_birth', vantage=(4, 6, 140),
    smoke=dict(ticks=1600, expect=[r'bed crossing [^\n]*direction=in [^\n]*opening=true source=walk',
        r'begin source=life occupancy=INSIDE_SUPPORTED', r'bed crossing [^\n]*direction=out [^\n]*opening=true source=walk'],
        forbid=[r'nest doorway too narrow', r'bed crossing [^\n]*opening=false']))

_bold_bed = _uuid_text('single_bed_contest', 'bold')
_shy_bed = _uuid_text('single_bed_contest', 'shy')
_CONTEST_BEATS = r'\[choreo\][^\n]*uuid=([\w-]+) [^\n]*beat=((?:contest|sumo)_\w+) face=(\w+) line=(\w+)'


@cache
def _contest_impact_ticks():
    """Match ClipMarkers' first authored clip and Math.round(seconds * 20) in the runtime export."""
    motions = Path(__file__).parents[1] / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'
    models = json.loads(motions.read_text(encoding='utf-8'))['models']
    ram = next(m['clips']['lunge_ram'] for m in models.values() if 'lunge_ram' in m.get('clips', {}))
    return math.floor(ram['markers']['impact'] * 20 + .5)


def _contest_facing(log, won, lost, start, end, attack):
    """Each actual pair of poses needs its own contact sample. Recoil must follow the windup, never lead it."""
    actor = rf'\[social\][^\n]*uuid={won} t=(\d+) [^\n]*contest '
    samples = re.findall(actor + rf'facing phase=(\w+) peer={lost} errors=(\S+)/(\S+) tolerance=(\S+) distance=(\S+) reach=(\S+)'
                         r'(?: clips=(\w+)/(\w+) starts=(\d+)/(\d+))?', log)
    observed = []
    for tick, phase, a, b, tolerance, distance, reach, clip_a, clip_b, start_a, start_b in samples:
        if start <= int(tick) < end:
            if not (0 <= float(a) <= float(tolerance) and 0 <= float(b) <= float(tolerance)):
                return f'{phase} at {tick} was off axis: {a}/{b} degrees'
            if attack and not 0 < float(distance) <= float(reach):
                return f'{phase} at {tick} was out of reach: {distance}/{reach}'
            if not start_a:
                return f'{phase} at {tick}: log lacks published clip starts, unable to verify synchronization'
            # A charge's clip starts at its windup; both puffs start afresh together at the opening puff.
            expected_clip = 'lunge_ram' if attack else 'puff'
            expected_start = int(tick) - (_contest_impact_ticks() if phase == 'impact' else 0)
            expected = [expected_start, expected_start]
            if clip_a != expected_clip or clip_b != expected_clip or int(start_a) != expected[0] or int(start_b) != expected[1]:
                return f'{phase} at {tick}: expected paired {expected_clip} at {expected}, saw {clip_a}@{start_a}/{clip_b}@{start_b}'
            observed.append((int(tick), phase))
    beat = 'contest_attack' if attack else 'contest_puff'
    starts = [int(t) for t in re.findall(actor + rf'beat={beat} ', log) if start <= int(t) < end]
    if not starts:
        return f'no {beat} between opening and verdict'
    peer = rf'\[social\][^\n]*uuid={lost} t=(\d+) [^\n]*contest beat={beat} '
    if starts != [int(t) for t in re.findall(peer, log) if start <= int(t) < end]:
        return f'the two {beat} beats were out of step'
    if not attack:
        return None if observed == [(t, 'puff') for t in starts] else 'missing paired puff alignment'
    hits = [(int(t), hit) for t, hit in re.findall(actor + r'attack round=\d+ hit=(\w+)', log) if start <= int(t) < end]
    if len(hits) != len(starts) or any(hit != 'true' for _, hit in hits):
        return 'a charge did not land'
    expected = []
    for windup, (impact, _) in zip(starts, hits):
        if impact - windup != _contest_impact_ticks():
            return f'the blow landed {impact - windup} ticks into the lunge, expected {_contest_impact_ticks()}'
        expected.extend(((windup, 'windup'), (impact, 'impact')))
    if observed != expected:
        return 'missing or mistimed charge alignment'


def _puff_bout(log, won, lost, begin, verdict):
    """The puff bout's one sequence: both open at one even size, the winner presses on to a bigger one, then the loser falters,
    startles and gives way (never puffing again) while the winner stares; the two swollen bodies never pass through each other."""
    def beats(who, name):
        return [int(t) for t in re.findall(rf'\[social\][^\n]*uuid={who} t=(\d+) [^\n]*contest beat={name} ', log) if begin <= int(t) < verdict]
    sizes = [(name, int(w), int(l)) for t, name, w, l in re.findall(
        rf'\[social\][^\n]*uuid={won} t=(\d+) [^\n]*contest puff beat=(\w+) sizes=(\d+)/(\d+) ', log) if begin <= int(t) < verdict]
    if [name for name, _, _ in sizes] != ['open', 'press']:
        return f'the bout showed puff beats {sizes}, expected open then press'
    (_, opening, peer), (_, bigger, held) = sizes
    if not opening == peer == held < bigger:
        return f'the bout did not open even and press on bigger: {sizes}'
    press, falter, startle = beats(won, 'contest_press'), beats(lost, 'contest_falter'), beats(lost, 'contest_startle')
    give, watch = beats(lost, 'contest_lost'), beats(won, 'contest_watch')
    if not press or not falter or not startle or not give or not watch:
        return (f'the winner pressed {len(press)}, the loser faltered {len(falter)}, startled {len(startle)}, gave way {len(give)} '
                f'and the winner stared {len(watch)} times')
    if not press[0] < falter[0] < startle[0] < give[0] or any(t >= falter[0] for t in beats(lost, 'contest_puff')):
        return 'the loser faltered, startled and gave way out of order, or puffed again after it faltered'
    if watch[0] < startle[0]:
        return 'the winner stopped pressing before the loser startled'
    if re.search(rf'\[social\][^\n]*uuid={won} [^\n]*contest puff_gap min=\S+ caps=\S+ overlap=true', log):
        return 'the two bodies, swollen to their biggest puffs, passed through each other'
    return None


def _contest_core(log, prize, level, winner=None, pair=None):
    """One staged contest over ``prize`` (the shared ``Contest`` log lines): the way the odds chose to settle it, a verdict after the
    begin, the loser never puffing at its loss and the level's own exchange with its lines. ``pair`` picks the contest of two
    known bodies when one scene stages more than one. Returns ``(error, None)`` or
    ``(None, (begin tick, verdict tick, winner, loser))``."""
    begins = re.findall(rf'\[social\][^\n]* t=(\d+) [^\n]*contest begin prize={prize} [^\n]* level=(\w+) [^\n]* winner=([\w-]+) loser=([\w-]+)', log)
    verdicts = re.findall(rf'\[social\][^\n]* t=(\d+) [^\n]*contest verdict prize={prize} [^\n]* level=(\w+) winner=([\w-]+) loser=([\w-]+)', log)
    if pair is not None:
        begins = [m for m in begins if {m[2], m[3]} == pair]
        verdicts = [m for m in verdicts if {m[2], m[3]} == pair]
    if len(begins) != 1 or len(verdicts) != 1:
        return f'expected one contest begin and one verdict, saw {len(begins)} and {len(verdicts)}', None
    if begins[0][1] != level or verdicts[0][1] != level:
        return f'contest level {begins[0][1]}/{verdicts[0][1]}, expected {level}', None
    if int(verdicts[0][0]) <= int(begins[0][0]):
        return 'the verdict did not come after the contest began', None
    won, lost = verdicts[0][2], verdicts[0][3]
    if winner and won != winner:
        return f'{won} won the {prize}, expected {winner}', None
    beats = [b for b in re.findall(_CONTEST_BEATS, log) if pair is None or b[0] in pair]
    for who, beat, shown, line in beats:
        if beat == 'contest_lost' and (shown == 'puff_open' or line in ('puff', 'contest_puff')):
            return f'{who} beat=contest_lost regressed to puff_open/puff ({shown}/{line})', None
    for who in (won, lost):
        if 'contest_faceoff' not in [beat for u, beat, *_ in beats if u == who]:
            return f'{who} never played the face-off', None
    if re.search(r'contest beat=\w+ [^\n]*accepted=false', log):
        return 'a contest beat was refused by the face layer', None

    def has(who, beat):
        return any(u == who and b == beat for u, b, *_ in beats)

    def line_of(who, beat):
        return next((line for u, b, _, line, *_ in beats if u == who and b == beat), None)

    def spoke(who, event):
        role = 'winner' if who == won else 'loser'
        return re.search(rf'\[social\][^\n]*uuid={who} [^\n]*contest speech prize={prize} role={role} event={event} spoken=true\b', log)

    win_event = f'contest_won_{prize}'
    if level in ('PUFF_DECIDE', 'ATTACK_DECIDE'):
        error = _contest_facing(log, won, lost, int(begins[0][0]), int(verdicts[0][0]), level == 'ATTACK_DECIDE')
        if error:
            return error, None
    if level == 'POLITE_YIELD':
        if not has(lost, 'contest_lost') or line_of(lost, 'contest_lost') != 'contest_yield_polite':
            return f'the loser never bowed with {line_of(lost, "contest_lost")}', None
        if not has(won, 'contest_thanks'):
            return 'the winner never thanked the one who bowed', None
        if has(won, 'contest_won'):
            return 'a polite yield still claimed the prize aloud', None
        for who, event in ((lost, 'contest_yield_polite'), (won, 'contest_thanks')):
            if not spoke(who, event):
                return f'{who} never spoke {event}', None
    elif level == 'COMPLAIN_YIELD':
        if not has(lost, 'contest_lost') or line_of(lost, 'contest_lost') != 'contest_yield_complain':
            return f'the loser never complained with {line_of(lost, "contest_lost")}', None
        if not has(won, 'contest_won') or line_of(won, 'contest_won') != win_event:
            return f'the winner never claimed with {win_event}', None
        for who, event in ((lost, 'contest_yield_complain'), (won, win_event)):
            if not spoke(who, event):
                return f'{who} never spoke {event}', None
    elif level == 'SUMO_DECIDE':
        for who in (won, lost):
            if not has(who, 'sumo_start'):
                return f'{who} never took the sumo start', None
        if not has(won, 'sumo_win') or not has(lost, 'sumo_push_out'):
            return 'the sumo never showed its win and push-out', None
        if not any(b == 'sumo_pushed_back' for _, b, *_ in beats):
            return 'the sumo never pushed anyone back', None
        pushed = re.findall(rf'\[social\][^\n]*uuid={lost} [^\n]*sumo pushed_back face=\w+ round=(\d+) pusher=([\w-]+)', log)
        if not pushed or any(pusher != won for _, pusher in pushed):
            return 'the sumo push did not come from the verdict winner', None
        if not re.search(rf'\[social\][^\n]*sumo completed prize={prize} winner={won} loser={lost}\b', log):
            return 'the sumo never completed its verdict', None
        for who, event in ((won, win_event), (lost, 'contest_yield_complain')):
            if not spoke(who, event):
                return f'{who} never spoke {event}', None
    elif level == 'PUFF_DECIDE':
        puffed = {u for u, b, *_ in beats if b == 'contest_puff'}
        if len(puffed) < 2:
            return 'both bodies never puffed at each other', None
        error = _puff_bout(log, won, lost, int(begins[0][0]), int(verdicts[0][0]))
        if error:
            return error, None
        said = [line for line in (line_of(lost, 'contest_falter'), line_of(lost, 'contest_startle'), line_of(lost, 'contest_lost'))
                if line not in (None, 'none')]
        if not has(lost, 'contest_lost') or len(said) != 1 or said[0] not in ('contest_yield_complain', 'contest_puff_fold'):
            return f'the loser never gave way with exactly one line: {said}', None
        if not has(won, 'contest_won') or line_of(won, 'contest_won') != win_event:
            return f'the winner never claimed with {win_event}', None
        for who, event in ((lost, said[0]), (won, 'contest_puff'), (won, win_event)):
            if not spoke(who, event):
                return f'{who} never spoke {event}', None
    elif level == 'ATTACK_DECIDE':
        if not has(won, 'contest_threat'):
            return 'the attacker never gave its warning', None
        if not has(won, 'contest_attack') or not has(lost, 'contest_attack'):
            return 'the pair never traded a charge', None
        if not has(lost, 'contest_lost') or line_of(lost, 'contest_lost') != 'contest_lost':
            return f'the beaten loser never fled with {line_of(lost, "contest_lost")}', None
        if not has(won, 'contest_won') or line_of(won, 'contest_won') != win_event:
            return f'the winner never claimed with {win_event}', None
        rounds = re.findall(rf'\[social\][^\n]*uuid={won} [^\n]*contest attack round=(\d+) hit=(\w+) loserHealth=([\d.]+)/', log)
        if not rounds:
            return 'the fight never landed a round', None
        if min(float(health) for _, _, health in rounds) <= 3.0:
            return 'the fight hit the loser to the give-up floor', None
        for who, event in ((lost, 'contest_lost'), (won, win_event)):
            if not spoke(who, event):
                return f'{who} never spoke {event}', None
    return None, (int(begins[0][0]), int(verdicts[0][0]), won, lost)


def _verify_bed_contest(log, level, winner=None):
    """A bed contest settled the expected way, then the loser at another free bed."""
    error, facts = _contest_core(log, 'bed', level, winner)
    if error:
        return error
    _, _, won, lost = facts
    failed = {}
    for who, tick, event, nest, side in re.findall(r'uuid=([\w-]+) t=(\d+) [^\n]*?(refused bed approach|approaching unclaimed bed) nest=(BlockPos\{[^}]+\}) side=(\w+)', log):
        opening = (who, nest, side)
        if event == 'refused bed approach':
            failed[opening] = int(tick)
        elif opening in failed and int(tick) - failed[opening] < 1200:
            return f'{who} retried the blocked {side} opening at {nest}'
    loss = re.search(rf'uuid={lost} t=(\d+) [^\n]*yielded contested bed nest=(BlockPos\{{[^}}]+\}}) rival={won}', log)
    alternative = re.search(rf'uuid={lost} t=(\d+) [^\n]*approaching unclaimed bed nest=(BlockPos\{{[^}}]+\}})', log[loss.end():]) if loss else None
    if not alternative or int(alternative[1]) - int(loss[1]) < 1200 or loss[2] == alternative[2]:
        return 'The losing adult did not approach a different free bed after sixty seconds'
    for actor, nest in ((won, loss[2]), (lost, alternative[2])):
        if not re.search(rf'uuid={actor} [^\n]*assigned kind=care [^\n]*{re.escape(nest)}', log):
            return f'{actor} did not claim {nest}'


# A low fence round the shed: a bed is only found nearby, so whoever lost must not stroll out of sight of the one put up a minute later.
_bed_yard = [box(-7, 0, -7, 7, 0, 6, 'minecraft:oak_fence'), box(-6, 0, -6, 6, 0, 5, 'minecraft:air')]

add('single_bed_contest', 'family', '两个成油争一个软垫窝', '两个成油争一个软垫窝',
    '围栏里的棚内只有一个空窝。看两个互不相识的成油走到窝前，胆大的和胆小的在窝前对峙，数值悬殊；胆小的性情温和，朝胆大的鞠一躬让开，胆大的道谢后认窝。一分钟后棚里添一个空窝，落选者可以改去那里。',
    '约 1 分半钟', [*_bed_yard, *shed(0, 0, half=4),
        *[line for name, x, bold in [('bold', -.65, 95), ('shy', .65, 12)] for line in
          (yk('reimu', x, -2.3, name, uuid=uid('single_bed_contest', name), boldness=bold,
              label='胆大' if name=='bold' else '胆小', lead=name=='shy'), *own(name))]],
    late=[Retry(block(2, 0, 0, 'mcyukkuri:yukkuri_nest'), sel('shy'), tries=1, first=1250)],
    env=DAY, spot='pet_birth', vantage=(0, -5, 0),
    smoke=dict(ticks=2000, expect=[rf'uuid={who} [^\n]*approaching unclaimed bed' for who in (_bold_bed, _shy_bed)],
               forbid=[rf'uuid={_bold_bed} [^\n]*yielded contested bed'],
               verify=lambda log: _verify_bed_contest(log, 'POLITE_YIELD', winner=_bold_bed)))

_even_a = _uuid_text('bed_contest_even', 'a')
_even_b = _uuid_text('bed_contest_even', 'b')
add('bed_contest_even', 'family', '两个同样胆大的成油争一个窝', '两个同样胆大的成油争一个窝',
    '围栏里的棚内只有一个空窝。两个同样胆大的成油（分属两位饲主）同时走到窝前，数值相当，先面对面对峙，再贴身相扑三轮：互相推挤，最后一推把输的推出窝边。'
    '赢的得意认窝，输的按性格表态。一分钟后棚里添一个空窝，落选者改去那里。',
    '约 1 分半钟', [*_bed_yard, *shed(0, 0, half=4),
        # Neither may find out about den sealing as it appears: its remark about that would still sound over the first beat of the bout.
        *[line for name, x in [('a', -.65), ('b', .65)] for line in
          (yk('reimu', x, -2.3, name, uuid=uid('bed_contest_even', name), boldness=85, label='甲' if name == 'a' else '乙', lead=name == 'b',
              extra=_seal_assessed),)],
        # Two homeless pets of two different hands: owned, so the habitat does not take the loser, and not one hand's, so they may tussle.
        *own('a'), f'data modify entity {sel("b")} {OWNED} set value {{Use:"companion",Owner:[I;2,2,2,2]}}'],
    late=[Retry(block(2, 0, 0, 'mcyukkuri:yukkuri_nest'), sel('b'), tries=1, first=1250)],
    env=DAY, spot='pet_birth', vantage=(0, -5, 0), protagonists=['a', 'b'],
    smoke=dict(ticks=2000, expect=[rf'uuid={who} [^\n]*approaching unclaimed bed' for who in (_even_a, _even_b)],
               forbid=[r'contest beat=\w+ [^\n]*accepted=false'],
               verify=lambda log: _verify_bed_contest(log, 'SUMO_DECIDE')))


def _verify_food_contest(log):
    """One contest over the one apple; the winner takes and eats it, the loser never touches that portion and walks off alive."""
    error, facts = _contest_core(log, 'food', 'PUFF_DECIDE')
    if error:
        return error
    _, verdict_at, won, lost = facts
    return _contest_apple(log, verdict_at, won, lost)


def _contest_apple(log, verdict_at, won, lost):
    taken = re.findall(rf'\[meal\][^\n]* uuid={won} t=(\d+) [^\n]*pickup item=minecraft:apple count=1 source=([\w-]+)', log)
    taken = [(int(t), source) for t, source in taken if int(t) > verdict_at]
    if not taken:
        return 'the winner did not pick up the apple after the verdict'
    pickup_at, source = taken[0]
    swallowed = [int(t) for t in re.findall(rf'\[meal\][^\n]* uuid={won} t=(\d+) [^\n]*swallowed item=minecraft:apple\b', log)
                 if int(t) > pickup_at]
    if not swallowed:
        return 'the winner did not eat the apple'
    begs = re.findall(rf'\[badge\][^\n]* uuid={lost} t=(\d+) [^\n]*beg approach pet={won}\b[^\n]* item=minecraft:apple\b', log)
    if any(pickup_at <= int(t) <= swallowed[0] for t in begs):
        return 'the loser begged the winner for the contested apple'
    if re.search(rf'\[meal\][^\n]* uuid={lost} [^\n]*pickup item=minecraft:apple count=1 source={source}', log):
        return 'the loser took the contested apple'
    if not re.search(rf'\[meal\][^\n]* uuid={lost} [^\n]*yielded contested food [^\n]*rival={won}\b', log):
        return 'the loser did not give the portion away'


add('food_contest', 'forage', '两个同样饿的成油争一个苹果', '两个同样饿的成油争一个苹果',
    '街中间地上只有一个苹果，两个同样饿的流浪成油（营养 38 与 44）从两侧走来。看它们先看一眼苹果，再在苹果旁面对面对峙：谁也不让，'
    '站定怒视，离得太近的各退一步站开；两只同时鼓起同样大，其中一只接着越鼓越大，另一只撑一会儿就露怯：腮帮泄下去、强撑着瞪眼冒汗、'
    '往后挪半步，随后吓得一弹、缩起让开，说出认输的话，不再噗咕；鼓得更大的一只泄了气稳稳盯住它，再挺身得意认下苹果吃掉，输的不碰这个苹果，转身走远。',
    '约 40 秒', [
        item('minecraft:apple', 1, 0, 0, name='contest_apple'),
        street_stray('food_contest', 'reimu', -3, 0, 'a', nutrition=38, boldness=85, yaw=-90, label='甲', lead=True),
        street_stray('food_contest', 'reimu', 3, 0, 'b', nutrition=44, boldness=85, yaw=90, label='乙'),
    ], env=DAY, spot='street', vantage=(0, 9), protagonists=['a', 'b'],
    reads=[('读甲', f'yukkuri status {sel("a")} raw'), ('读乙', f'yukkuri status {sel("b")} raw')],
    smoke=dict(ticks=900, expect=[], forbid=[r'contest beat=\w+ [^\n]*accepted=false', r'food_order wait_behind'], verify=_verify_food_contest))

_toy_a = _uuid_text('toy_contest', 'a')
_toy_b = _uuid_text('toy_contest', 'b')
_toy_c = _uuid_text('toy_contest', 'c')
_toy_d = _uuid_text('toy_contest', 'd')


def _won_station_played(log, winner, verdict_at=None, *, finish_slide=False):
    """Check the winner's first session after each applicable win against the won station's kind and position."""
    actor = rf'\[play\][^\n]* uuid={winner} t=(\d+) [^\n]*'
    wins = list(re.finditer(actor + r'contested station won kind=(\w+) at=([^\n]+?) rival=', log))
    if verdict_at is not None:
        wins = [won for won in wins if int(won[1]) == verdict_at]
        if not wins:
            return 'the contest winner logged no won station at the verdict'
    for won in wins:
        after = log[won.end():]
        first = re.search(actor + r'facility session started kind=(\w+) at=([^\n]+?) energy=', after)
        if not first:
            return f'the winner did not start playing after winning {won[2]} at {won[3]}'
        if (first[2], first[3]) != (won[2], won[3]):
            return f'the winner played {first[2]} at {first[3]} after winning {won[2]} at {won[3]}'
        if finish_slide:
            if first[2] != 'SLIDE' or int(first[1]) <= int(won[1]):
                return 'the slide contest winner did not start playing after the verdict'
            end = re.search(actor + r'facility session ended kind=(\w+) at=([^\n]+?) completed=(\w+)', after[first.end():])
            if not end or (end[2], end[3], end[4]) != ('SLIDE', first[3], 'true'):
                return 'the slide contest winner did not finish a full round in the won session'


def _verify_toy_contest(log):
    """The trampoline pair sumo over it: the winner plays first, the loser gives it way and takes its own turn after. The pair by the
    slide settles by a complaining yield instead: the bolder body plays, the one that complained lets the station be."""
    error, facts = _contest_core(log, 'toy', 'SUMO_DECIDE', pair={_toy_a, _toy_b})
    if error:
        return error
    _, verdict_at, won, lost = facts
    started = {who: [int(t) for t in re.findall(rf'\[play\][^\n]* uuid={who} t=(\d+) [^\n]*facility session started', log)] for who in (won, lost)}
    first = [t for t in started[won] if t > verdict_at]
    if not first:
        return 'the trampoline winner did not start playing after the verdict'
    error = _won_station_played(log, won, verdict_at)
    if error:
        return error
    if [t for t in started[lost] if t <= verdict_at]:
        return 'the trampoline loser started a session before the verdict'
    later = [t for t in started[lost] if t > verdict_at]
    if not later or min(later) <= min(first):
        return 'the trampoline loser did not take its own turn after the winner'
    if not re.search(rf'\[play\][^\n]* uuid={lost} [^\n]*contested station yielded [^\n]*rival={won}\b', log):
        return 'the trampoline loser did not give the station way'
    error, facts = _contest_core(log, 'toy', 'COMPLAIN_YIELD', pair={_toy_c, _toy_d})
    if error:
        return error
    _, slide_at, slide_won, slide_lost = facts
    error = _won_station_played(log, slide_won, slide_at, finish_slide=True)
    if error:
        return error
    if not re.search(rf'\[play\][^\n]* uuid={slide_lost} [^\n]*contested station yielded [^\n]*rival={slide_won}\b', log):
        return 'the slide contest loser did not give the slide way'


add('toy_contest', 'park', '两个无聊的成油争一个游具', '两个无聊的成油争一个游具',
    '蹦床前的空地上两个同样无聊的流浪成油并肩站着，都想玩蹦床：数值相当，先对峙再贴身相扑三轮，赢的先上床玩，'
    '输的让开、歇一会儿再玩自己的那一轮。南边滑梯前另有两个无聊的成油，一个胆大好胜、一个胆小：胆大的先占下滑梯，'
    '胆小的抱怨着让开。',
    '约 1 分半钟', [
        # Covered nests keep the four actors housed so vagrant nest construction does not pull winners off the approach lawn.
        *shed(-5, -8, half=1), *shed(-1, -8, half=1), *shed(7, -16, half=1), *shed(11, -17, half=1),
        street_trial('toy_contest', 'marisa', -.7, -3, 'a', boldness=85, intelligence=70, adult_scale=.9, nutrition=95, energy=100, yaw=0,
                     label='甲', lead=True, extra='YukkuriDailyLife:{Boredom:98,Affection:20,Cooldown:2400}'),
        # No songs or dances of their own: a loser that entertains itself while it sulks is no longer bored when its turn comes.
        street_trial('toy_contest', 'marisa', .7, -3, 'b', boldness=85, intelligence=70, adult_scale=.9, nutrition=95, energy=96, yaw=0,
                     label='乙', extra='YukkuriDailyLife:{Boredom:95,Affection:20,Cooldown:2400}'),
        # South of the slide, out of the trampoline's and the tube's reach: only the slide is a candidate for these two.
        street_trial('toy_contest', 'marisa', 7, -9, 'c', boldness=95, friendliness=30, intelligence=70, adult_scale=.9,
                     nutrition=90, energy=90, yaw=0, label='丙',
                     extra='YukkuriDailyLife:{Boredom:70}'),
        street_trial('toy_contest', 'marisa', 9, -9, 'd', boldness=10, friendliness=30, intelligence=70, adult_scale=.9,
                     nutrition=90, energy=90, yaw=0, label='丁',
                     extra='YukkuriDailyLife:{Boredom:70}'),
    ], at_spawn=[home('a', -5, -8), home('b', -1, -8), home('c', 7, -16), home('d', 11, -17)],
    env=DAY, spot='trampoline', vantage=(6, 6, 180, 18), protagonists=['a', 'b'],
    reads=[('读甲', f'yukkuri status {sel("a")} raw'), ('读乙', f'yukkuri status {sel("b")} raw'),
           ('读丙', f'yukkuri status {sel("c")} raw'), ('读丁', f'yukkuri status {sel("d")} raw')],
    smoke=dict(ticks=2400, expect=[rf'uuid={who} [^\n]*facility session started' for who in (_toy_a, _toy_b, _toy_c)],
               forbid=[r'contest beat=\w+ [^\n]*accepted=false'], verify=_verify_toy_contest))

_doll_puff_a = _uuid_text('doll_contest', 'calm_a')
_doll_puff_b = _uuid_text('doll_contest', 'calm_b')
_doll_hot_a = _uuid_text('doll_contest', 'fierce_a')
_doll_hot_b = _uuid_text('doll_contest', 'fierce_b')


def _verify_doll_contest(log):
    """Two pairs of adults come for two ownerless dolls on one lawn. A warm, evenly matched pair settles it by puffing; a hot, fierce
    pair charges. Each doll changes hands exactly once, and both verdicts land in the keepsake that carried each pair there."""
    for level, pair, label in (('PUFF_DECIDE', {_doll_puff_a, _doll_puff_b}, 'puff'),
                               ('ATTACK_DECIDE', {_doll_hot_a, _doll_hot_b}, 'fight')):
        error, facts = _contest_core(log, 'doll', level, pair=pair)
        if error:
            return f'the {label} doll contest: {error}'
        _, verdict_at, won, lost = facts
        doll = None
        for who, victory, rival in ((won, 'true', lost), (lost, 'false', won)):
            result = re.search(rf'\[keepsake\][^\n]*uuid={who} t={verdict_at} [^\n]*contested doll=([\w-]+) won={victory} rival={rival}\b', log)
            if not result or doll and result[1] != doll:
                return f'{who} did not settle the {label} doll contest as won={victory}'
            doll = result[1]
        beats = (m for m in _KEEPSAKE_BEAT_RE.finditer(log) if m[1] == won and int(m[2]) > verdict_at
                 and m[3] in ('pick_up', 'set_down'))
        pick, drop = next(beats, None), next(beats, None)
        if not pick or pick[3] != 'pick_up' or f'doll={doll}' not in pick[8]:
            return f'the {label} winner did not pick up the contested doll'
        if not drop or drop[3] != 'set_down' or drop[6] != 'bed':
            return f'the {label} doll contest winner {won} did not finish setting the doll down beside its bed'
        problem = _keepsake_set_down_problem(drop[8])
        if problem:
            return f'the {label} doll contest: {problem}'


add('doll_contest', 'park', '两对成油争两只无主布偶', '两对成油争两只无主布偶',
    '凉亭南面草坪上放着两只无主的魔理沙布偶。西边一对同样依恋布偶、脾气都冲但不至于动真格：都想要同一只，同时动身去叼，'
    '面对面站定（离得太近的各退一步），同时鼓起，鼓得更大的一只接着越鼓越大，另一只撑一会儿就露怯：腮帮泄下去、强撑着瞪眼冒汗、往后挪半步，'
    '随后吓得一弹、缩起让开；鼓得更大的一只泄了气稳稳盯住它，再得意叼走布偶。东边一对脾气更凶：同样争同一只，先低声警告，再短促冲撞至多三轮，'
    '输的掉血后逃走，赢的叼走布偶。两只布偶各归一只。',
    '约 1 分钟', [
        # Clear the two tufts in the side view of the east pair.
        box(15, 0, 9, 15, 0, 9, 'minecraft:air', 'replace minecraft:short_grass'),
        box(16, 0, 8, 16, 0, 8, 'minecraft:air', 'replace minecraft:short_grass'),
        doll('mcyukkuri:marisa_doll', 5, 9, 'puff_doll'),
        doll('mcyukkuri:marisa_doll', 17, 9, 'hot_doll'),
        yk('marisa', 3, 8, 'calm_a', uuid=uid('doll_contest', 'calm_a'), boldness=90, friendliness=20, self_control=20,
           attachment=85, nutrition=90, energy=95, yaw=-90, label='气鼓鼓的魔理沙', lead=True,
           extra='YukkuriDailyLife:{Boredom:44}'),
        yk('marisa', 3, 10, 'calm_b', uuid=uid('doll_contest', 'calm_b'), boldness=90, friendliness=20, self_control=20,
           attachment=85, nutrition=90, energy=95, yaw=-90, label='气鼓鼓的魔理沙',
           extra='YukkuriDailyLife:{Boredom:44}'),
        yk('marisa', 15, 8, 'fierce_a', uuid=uid('doll_contest', 'fierce_a'), boldness=100, friendliness=0, self_control=0,
           attachment=85, nutrition=90, energy=95, yaw=-90, label='凶悍的魔理沙',
           extra='YukkuriDailyLife:{Boredom:44}'),
        yk('marisa', 15, 10, 'fierce_b', uuid=uid('doll_contest', 'fierce_b'), boldness=100, friendliness=0, self_control=0,
           attachment=85, nutrition=90, energy=95, yaw=-90, label='凶悍的魔理沙',
           extra='YukkuriDailyLife:{Boredom:44}'),
        *shed(1, 12, half=1),
        *shed(5, 12, half=1),
        *shed(13, 12, half=1),
        *shed(17, 12, half=1),
    ], at_spawn=[home('calm_a', 1, 12), home('calm_b', 5, 12), home('fierce_a', 13, 12), home('fierce_b', 17, 12)],
    env=DAY, spot='pavilion', vantage=(7, 17, 180, 13), protagonists=['calm_a', 'fierce_a'], demo_ticks=800,
    demo_offset=(-1.90, 0.80, 0.52),
    reads=[('读西边一对', f'yukkuri status {sel("calm_a")} raw'), ('读东边一对', f'yukkuri status {sel("fierce_a")} raw')],
    smoke=dict(ticks=1600,
               expect=[r'contest begin prize=doll [^\n]* level=PUFF_DECIDE ', r'contest begin prize=doll [^\n]* level=ATTACK_DECIDE ',
                       r'contest verdict prize=doll [^\n]* level=PUFF_DECIDE ', r'contest verdict prize=doll [^\n]* level=ATTACK_DECIDE '],
               forbid=[r'contest beat=\w+ [^\n]*accepted=false', r'\[body\][^\n]* death settled\b'],
               verify=_verify_doll_contest))

def _verify_doll_contest_hit_faces(window, trace):
    return _verify_doll_contest(window) or _hit_face_problem(window, trace)


next(s for s in S if s.id == 'doll_contest').smoke.update(verify=_verify_doll_contest_hit_faces, verify_trace=True)

_number_scenes()


# Topic codes are shared by the scene buttons, signs, and readouts.
TOPICS = {
    'factory_line': 'M2', 'factory_back_half': 'M2', 'factory_cull': 'M2', 'factory_exits': 'M2',
    'oversized_nest': 'D1',
    'single_bed_contest': 'D1',
    'bed_contest_even': 'D1',
    'food_contest': 'D1',
    'toy_contest': 'D1',
    'kindness_adoption': 'F4',
    'home_pane': 'W7', 'home_open': 'W7',
    'balance_traits': 'N1', 'balance_relation': 'N1', 'balance_forms': 'N1', 'balance_deibu': 'N1',
    'waste_demo': 'F5', 'family_walk_home': 'F4', 'family_flight_home': 'F4', 'family_flight_timid': 'F4', 'family_flight_hat': 'F4',
    'choice_nest': 'D1', 'choice_food': 'D1', 'choice_tool': 'D1', 'choice_snatch': 'D1', 'choice_toilet': 'D1',
    'agitation_relief': 'D2', 'adult_pairing': 'F6', 'widow_repair': 'F6', 'alice_hunt': 'R4', 'aftermath_growth': 'F7', 'aftermath_depletion': 'F7',
    'pentup_heat': 'F6', 'pentup_hold': 'F6', 'pentup_breach': 'F6', 'rule_breed_allowed': 'F6', 'rule_breed_denied': 'F6', 'rule_change_other': 'F6', 'rule_sync_nearby': 'F6',
    'den_family': 'W1', 'den_mold_exile': 'W1', 'dig': 'W2', 'indep_near': 'W3', 'den_move': 'W4', 'home_greedy': 'W4', 'forage': 'W5', 'graze': 'W6', 'food_behind_glass': 'W6', 'food_sill_window': 'W6',
    'den_barrier': 'W8', 'den_barrier_predator': 'W8', 'den_barrier_threat': 'W8', 'den_lead_away': 'W8', 'den_call_timeout': 'W8', 'den_collapse': 'W8',
    'pile_guard': 'W5', 'den_mold_child_exile': 'W1', 'den_mold_keep': 'W1', 'den_raid': 'W1', 'den_raid_stand': 'W1', 'den_raid_struck': 'W1', 'den_raid_reload': 'W1', 'bandit_melon': 'W1', 'den_monopoly': 'W1',
    'family_absence': 'W9', 'bandit_roam': 'R1', 'bandit_night': 'R1',
    'wall_tuck': 'M5',
    'stray_boxes': 'M5', 'stray_strange_food': 'D1','stray_rain': 'R1', 'stray_rubbish': 'M5', 'stray_junk_headwear': 'M5', 'stray_wind': 'R1', 'stray_paper': 'M5', 'stray_paper_young': 'M5',
    'cold_stiff_stray': 'R1', 'cold_stiff_reload': 'R1', 'cold_stiff_negative': 'R1',
    'cold_stiff_mined': 'R1', 'cold_stiff_witness': 'R1', 'cold_stiff_rewarm_fire': 'R1',
    'oni_shop': 'M1', 'oni_stress_room': 'M1', 'shop_care': 'M1', 'shop_water': 'M1', 'shop_kin_room': 'M1', 'pet_water': 'M1', 'pet_water_away': 'M1', 'pet_food_walled': 'M1', 'pet_food_empty': 'M1',
    'street_give_way': 'M4', 'street_corridor': 'M4', 'street_dead_end': 'M4', 'yield_lock_lane': 'M4', 'yield_wake_gentle': 'M4', 'yield_wake_rough': 'M4', 'oni_street_scrap': 'M1', 'street_crops': 'M4', 'street_furniture': 'M5', 'street_tidy': 'M5',
    'stall_theft': 'M5', 'counter_buy': 'M5', 'counter_shoo': 'M5', 'pocket_park_rest': 'M5',
    'shelter_cartons': 'M5', 'shelter_cartons_blocked': 'M5',
    'yard_owner_return': 'M5', 'yard_stray_scold': 'M5', 'park_walk': 'M5', 'park_play': 'M5', 'park_stray_play': 'M5', 'park_wait_switch': 'M5', 'park_recall_play': 'M5', 'park_slide': 'M5', 'park_tube': 'M5', 'park_rolling_toys': 'M5', 'park_trampoline_contrast': 'M5', 'park_picnic': 'M5', 'park_aid': 'M5', 'juice_bath': 'M5', 'doll_carry': 'M5', 'doll_carry_interrupt': 'M5', 'doll_comfort_sleep': 'M5', 'doll_comfort_friend': 'M5', 'doll_talk': 'M5', 'doll_talk_giveup': 'M5', 'doll_snatch': 'M5', 'doll_take': 'M5', 'doll_contest': 'M5', 'bully_strike': 'M5', 'treasure_bully': 'M5',
    'sleep': 'D1', 'night_sleep': 'D1', 'nest_overflow': 'D1', 'nest_grades': 'D1', 'night_hungry_child': 'D1', 'meal_content': 'D1', 'fatigue': 'R1', 'fatigue_predator': 'R2', 'nutrition_age': 'D1', 'frail_gait': 'D1', 'meet': 'D1', 'greet_close': 'D1', 'nuzzle_shapes': 'D1', 'company_visit': 'D1', 'quarrel_makeup': 'D1', 'toilet': 'F5', 'pred_toilet': 'F5', 'hurt': 'F3',
    'birth_land_caught': 'F1', 'birth_land_missed': 'F1', 'birth_family_ring': 'F1', 'birth_family_ring_near': 'F1', 'feed': 'F2', 'first_toilet': 'F2', 'growth': 'F4',
    'leaf_swaddle': 'F2', 'leaf_swaddle_neglect': 'F2', 'leaf_swaddle_neglect_stages': 'F2', 'family_distance': 'F8', 'family_tether': 'F8', 'family_search': 'F8', 'family_search_glass': 'F8', 'family_search_pane': 'F8', 'birth_nest_safe': 'F1', 'birth_nest_stem': 'F1', 'birth_stem_caught': 'F1', 'family_nests': 'F4', 'carry_home': 'F4', 'infant_starvation': 'F2',
    'excited_leak': 'D1', 'need_tell': 'D1', 'care_attitude': 'D1', 'basket_attitude': 'M5', 'basket_weakness': 'M5',
    'forage_empty': 'R1', 'rain_life': 'R1', 'rain_huddle': 'R1', 'storm_cower': 'R1', 'marisa_explore': 'R1', 'rain_shelter': 'R1', 'rain_shelter_family': 'R1', 'rain_shelter_full': 'R1', 'rain_open': 'R1', 'pred_watch': 'R2', 'mouth_full_alarm': 'R2', 'pred_range': 'R2', 'pred_range_watch': 'R2', 'pred_spent': 'R2', 'pred_pets': 'R2', 'shared_body': 'R3',
    'marisa_explore_danger': 'R2', 'marisa_explore_lost': 'R1', 'marisa_explore_loss': 'R2',
    'pred_spawn_nest': 'R2', 'pred_build_nest': 'R2', 'pred_perch_hunt': 'R2', 'pred_noon_shade': 'R2',
    'pred_nest_feeding': 'R2', 'pred_fledging': 'R2', 'pred_tree_territory': 'R2',
    'pred_pad_cleanup': 'R2', 'pred_forage_avoidance': 'R2', 'pred_birth': 'R2', 'pred_fall_tend': 'R2', 'pred_relish_contrast': 'R2', 'pred_family_night': 'R2',
    'pred_tease_drop': 'R2', 'pred_tease_nip': 'R2', 'pred_tease_swat': 'R2', 'pred_tease_pin': 'R2', 'pred_hunt_kill': 'R2',
    'house_empty': 'H1', 'resident_house_lint': 'H1', 'house_pair': 'H2', 'house_eggs': 'H3', 'pet_door_return': 'D1',
    'shop_build': 'M1', 'shop_window': 'M1', 'shop_buy': 'M1', 'shop_browse': 'M1', 'shop_pick': 'M1', 'shop_fetch': 'M1', 'shop_restock': 'M1', 'lead_walk': 'M3', 'swaddle_worn': 'M3', 'feed_wild': 'M3', 'oniisan_prey': 'M4', 'attack_witness': 'M4', 'street_stop': 'M4',
    'wild': 'M5', 'wild_beg_refuse': 'M5', 'wild_beg_snatch': 'M5', 'wild_beg_help': 'M5',
    'badge': 'M5', 'training_bowl': 'M5', 'training_toilet': 'M5', 'training_bed': 'M5', 'training_walk': 'M5', 'training_study': 'M5', 'skills_magnifier': 'M5', 'skills_got_it': 'M5',
    'date': 'M5', 'transport': 'M5', 'custody_death': 'M5', 'social_identity': 'M5',
    'certify_bronze': 'M5', 'certify_silver_pass': 'M5', 'certify_silver_fail': 'M5', 'certify_platinum_talent': 'M5',
    'badge_counter_reissue': 'M5', 'badge_plaza': 'M5', 'badge_plaza_stray': 'M5', 'badge_confiscate': 'M5',
    'exam_caught': 'M5', 'brood_unseen': 'M5',
    'arc_hide': 'M5', 'arc_lie': 'M5', 'arc_confess': 'M5', 'arc_confess_pat': 'M5', 'arc_confess_hit': 'M5', 'arc_naive': 'M5', 'arc_boast': 'M5',
    'rule_song_hold': 'M5', 'rule_song_sneak': 'M5', 'rule_behind_sneak': 'M5', 'rule_naive_justify': 'M5', 'rule_ask_innocent': 'M5', 'rule_question_lie': 'M5', 'rule_question_brood': 'M5', 'rule_song_interrupt': 'M5', 'rump_dance': 'M5', 'rump_dance_shy': 'M5', 'rump_dance_loose': 'M5', 'rule_dance_sneak': 'M5', 'rule_eat_wait': 'M5', 'rule_eat_caught': 'M5', 'rule_eat_struck': 'M5', 'rule_yard': 'M5', 'wheel_gripped': 'M5', 'wheel_carried': 'M5', 'wheel_verdict': 'M5', 'wheel_afar': 'M5', 'pet_call_come': 'M5', 'pet_call_follow': 'M5', 'pet_call_stay': 'M5', 'pet_call_nest': 'M5', 'pet_wake_scold': 'M5', 'pet_answers': 'M5', 'pet_ask_repeat': 'M5', 'pet_sandbox_yard': 'M5', 'pet_newcomer': 'M5', 'pet_owner_hand': 'M5', 'pet_ladder': 'M5', 'pet_ladder_innocent': 'M5', 'discipline_course': 'M5', 'return_jealousy': 'M5', 'grip_kin': 'M5', 'grip_kin_wild': 'M5', 'kin_comfort': 'M5', 'pet_wetcloth': 'M5', 'pet_aftermath': 'M5', 'pet_tease_feed': 'M5', 'pet_evening_sleep': 'M5', 'elope': 'M5', 'elope_leave': 'M5',
    'airborne': 'R8', 'house_health': 'R9',
    'body_mold': 'R5', 'wound_materials': 'R5', 'thermal_body': 'R5', 'wound_sources': 'R5', 'punishment': 'R5', 'learned_holder': 'R5', 'hook_kin_rescue': 'R5', 'learned_fire': 'R5', 'wound_leak': 'R5', 'treatment_severe': 'R5', 'treatment_scars': 'R5', 'treatment_care': 'R5', 'magma_sole': 'R5', 'core_exposed': 'R5', 'core_filling': 'R5', 'remains_rot': 'R6', 'stench_niche': 'R6', 'remains_forms': 'R6', 'carrion': 'R6', 'carrion_predator': 'R6', 'cannibal_hunt': 'R6',
    'last_words': 'R7', 'offering': 'R7', 'sacrifice': 'R7', 'sacrifice_carry': 'R7', 'sacrifice_hide': 'R7', 'sacrifice_lure': 'R7',
    'hat_push': 'A1', 'hat_current': 'A1', 'hat_grounded_capsized': 'A4', 'cargo': 'A2', 'hat_larder': 'A2', 'hat_sever_tearful': 'A3', 'hat_sever_cold': 'A3', 'hat_sever_freeze': 'A3', 'hat_sever_sulk': 'A3', 'hat_load_warning': 'A3', 'hat_load_misjudge': 'A3', 'hat_left_ashore_sever': 'A3', 'hat_ferry': 'A3', 'hat_sever_dim': 'A3', 'hat_headcount': 'A3', 'shake_capsize': 'A4',
    'water_colony': 'A6', 'sail': 'A6', 'afloat_stick': 'A6', 'afloat_family': 'A6', 'afloat_family_gather': 'A6', 'afloat_family_ashore': 'A6', 'shore_family': 'A6', 'rest_aboard': 'A6', 'night_boat': 'A6', 'kid_boat_play': 'A6', 'rain_ashore': 'A6', 'boat_toilet': 'A6', 'rump_dance_boat': 'M5', 'rump_dance_boat_carrying': 'M5', 'rump_dance_aq': 'M5',
    'rescue_child': 'A5', 'rescue_no_seat': 'A5', 'birth_boat_missed': 'A6', 'birth_hat_own': 'A6', 'first_voyage': 'A6', 'first_voyage_brim': 'A6', 'kid_sails_family': 'A6', 'kid_sails_independent': 'A6',
    'self_rescue': 'A5', 'shake_ashore': 'A5', 'ledge_spit': 'A5', 'shore_capsized': 'A5', 'shore_hat_beckon': 'A5', 'shore_capsized_far': 'A5', 'rain_hat_fetch': 'A5', 'own_hat_placed': 'A5', 'worn_hat_boat': 'A5', 'hat_swap': 'C1', 'hat_damage': 'C1', 'hat_shatter': 'C1', 'hatless_kin': 'C2', 'hatless_scorn': 'C2',
    'hatless_monster': 'C2', 'puff_response': 'C2',
    'myon_stick': 'S1', 'myon_brave': 'S1', 'species_fatigue': 'S1', 'rare_forms': 'S2', 'kotatsu_winter': 'S2', 'kotatsu_summer': 'S2', 'sunbathe': 'S2',
    'alice_chores': 'S3', 'patchouli_vomit': 'S3', 'chen_speed': 'S3', 'marisa_sumo': 'S3',
    'colony_hunt': 'B2', 'colony_ration': 'B2', 'colony_migrate': 'B2', 'colony_mold_exile': 'B2',
    'perf_crowd_30': 'B2', 'perf_crowd_60': 'B2', 'perf_crowd_100': 'B2',
    'sweet_sleep': 'R5', 'sweet_freeze': 'R5', 'sweet_hold': 'R5', 'sweet_calm': 'R5', 'sweet_edge': 'R5',
    'non_yukkuri_course': 'R5', 'non_yukkuri_death': 'R5',
}
for _s in S:
    _s.asks = TOPICS.get(_s.id) or ('B1' if _s.id.startswith('settle_') else '')
    assert _s.asks, _s.id
