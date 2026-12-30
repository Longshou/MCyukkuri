# ====================================================================================================== weather and predators
add('rain_shelter', 'weather', '下雨跑去远处石顶下躲雨', '下雨跑去远处石顶下躲雨',
    '三只性格各异的油库里在石顶右侧淋雨，按个性先后起跑：胆小的灵梦最先，往顶内深处躲；魔理沙居中；胆大的橙多淋一会儿，停在靠外的地方。彼此错开并排，到顶下后朝着外面的雨安顿下来',
    '约 30 秒', [
        yk('reimu', 17, -1, 'a', yaw=90, boldness=5, lead=True, uuid=uid('rain_shelter', 'a')),
        yk('marisa', 18, 1, 'b', yaw=90, boldness=50, uuid=uid('rain_shelter', 'b')),
        yk('chen', 17, 2, 'c', yaw=90, boldness=90, uuid=uid('rain_shelter', 'c'))],
    env={'time': 'noon', 'weather': 'rain'}, spot='roof', vantage=(9, 14, 180, 12),
    reads=[('读反应（behavior.reaction）', f'yukkuri status {sel("a")} raw')],
    smoke=dict(ticks=750,
               expect=[r'\[weather\][^\n]* shelter response started ',
                       r'\[weather\][^\n]* cover chosen [^\n]*depth=\d+ preferred=',
                       r'\[weather\][^\n]* shelter response ended '],
               forbid=[r'\[body\][^\n]* invariant\b']))


def _rain_motion_faults(trace, actors, idle_streak):
    """Trace ticks where a run body shows its standing clip while its own legs move it, and where it shows a walk clip
    standing still.

    A neighbour's separation or shove moves a body while its own horizontal velocity stays zero (Motor.groundStep
    clears the contact step before vanilla integrates it), and the presentation deliberately keeps the standing clip
    for such a contact tick. Only the body's own travel counts as walking, so being shifted aside is not "idle while
    moving"; a real idle clip on a driven walk has the body's own velocity."""
    rev = {u: name for name, u in actors.items()}
    prev_pos = {name: None for name in rev.values()}
    idle_run = {name: 0 for name in rev.values()}
    still_run = {name: 0 for name in rev.values()}
    idle_while_moving, run_on_spot = [], []
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] != 'st' or row['u'] not in rev:
            continue
        name = rev[row['u']]
        state = row['st']
        p = state.get('p')
        if not p:
            continue
        behavior, animation = state.get('behavior'), state.get('animation')
        if prev_pos[name] is not None and state.get('g'):
            step = math.hypot(p[0] - prev_pos[name][0], p[2] - prev_pos[name][2])
            v = state.get('v') or (0, 0, 0)
            own = math.hypot(v[0], v[2]) > 0.015
            idle_run[name] = idle_run[name] + 1 if behavior == 'rain_run' and own and step > 0.015 and animation == 'idle' else 0
            if idle_run[name] >= idle_streak:
                idle_while_moving.append((name, row['t'], round(step, 4)))
            # A body that has stopped (or only turns on the spot) shows a standing clip from its fourth still tick: the shared gait
            # rule bridges three ticks of shuffle (GaitHysteresis.STOP_TICKS).
            still_run[name] = still_run[name] + 1 if step <= 0.001 and animation in ('run', 'waddle') else 0
            if still_run[name] > 3:
                run_on_spot.append((name, row['t']))
        prev_pos[name] = p
    return idle_while_moving, run_on_spot


def _verify_rain_shelter(window, trace):
    actors = {name: _uuid_text('rain_shelter', name) for name in ('a', 'b', 'c')}
    depths, preferreds, end_ticks, end_cells = {}, {}, {}, {}
    for name, u in actors.items():
        m_cover = re.search(rf'\[weather\][^\n]* uuid={u} [^\n]*cover chosen pos=(-?\d+,\s*-?\d+,\s*-?\d+) depth=(\d+) preferred=([0-9.]+)', window)
        if not m_cover:
            return f'{name} ({u}) never logged cover chosen'
        depths[name] = int(m_cover.group(2))
        preferreds[name] = float(m_cover.group(3))
        m_end = re.search(rf'\[weather\][^\n]* uuid={u} t=(\d+)[^\n]* shelter response ended [^\n]*at=(-?\d+),\s*(-?\d+),\s*(-?\d+)', window)
        if not m_end:
            return f'{name} ({u}) never ended shelter response under cover'
        end_ticks[name] = int(m_end.group(1))
        end_cells[name] = (int(m_end.group(2)), int(m_end.group(4)))
        if not (-326 <= end_cells[name][0] <= -318 and 296 <= end_cells[name][1] <= 304):
            return f'{name} ended outside the stone roof at {end_cells[name]}'
        if not re.search(rf'\[choreo\][^\n]* uuid={u} t=\d+[^\n]*beat=rain_\w+ face=\S+ line=\S+', window):
            return f'{name} logged no weather beat'
    if not (preferreds['a'] > preferreds['b'] > preferreds['c']):
        return f'preferred depth not ordered by boldness: {preferreds}'
    if not (depths['a'] > depths['b'] > depths['c']):
        return f'chosen depths not strictly ordered timid > mid > bold: {depths}'
    if len(set(end_cells.values())) < 3:
        return f'two bodies ended in the same cover cell: {end_cells}'
    # Check trace: no actor left in the rain > 100 ticks after first arrival, no run-clip restart loop, and no idle while moving.
    first_under = None
    last_in_rain = {}
    run_starts = {name: 0 for name in actors}
    prev_anim = {name: None for name in actors}
    rev = {u: name for name, u in actors.items()}
    idle_while_moving, _ = _rain_motion_faults(trace, actors, 1)
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] != 'st' or row['u'] not in rev:
            continue
        name = rev[row['u']]
        t = row['t']
        p = row['st'].get('p')
        beh, anim = row['st'].get('behavior'), row['st'].get('animation')
        if p:
            under = -326 <= math.floor(p[0]) <= -318 and 296 <= math.floor(p[2]) <= 304
            if under:
                if first_under is None or t < first_under:
                    first_under = t
            elif t <= end_ticks[name]:
                last_in_rain[name] = t
        if beh == 'rain_run' and anim == 'run' and prev_anim[name] != 'run':
            run_starts[name] += 1
        prev_anim[name] = anim
    if first_under is None:
        return 'no actor appeared under the roof in trace'
    for name, t_rain in last_in_rain.items():
        if t_rain - first_under > 100:
            return f'{name} stayed in the rain {t_rain - first_under} ticks after first arrival (t={t_rain}, first={first_under})'
    if idle_while_moving:
        return f'idle clip shown while moving during rain_run: {idle_while_moving[:5]}'
    for name, starts in run_starts.items():
        if starts > 2:
            return f'{name} restarted run clip {starts} times during rain_run (clip restart loop)'


next(s for s in S if s.id == 'rain_shelter').smoke.update(verify=_verify_rain_shelter, verify_trace=True)


add('rain_shelter_full', 'weather', '满顶躲雨：先到者往里让位，无位者另找掩体', '满顶躲雨让位与另找掩体',
    '一格宽、两格深的石檐下：先到的大胆橙停在入口格；后到的灵梦要进来，请它往里挪，橙转身走进内格，灵梦接着站进入口；第三只魔理沙见两格都占满，跑去后面的小顶躲雨，不留在雨中',
    '约 30 秒', [
        # 2-cell deep, 1-cell wide stone alcove open to the east (+x): covered stands at (0,0) and (-1,0)
        box(-2, 0, -1, 0, 1, -1, 'minecraft:stone_bricks'),
        box(-2, 0, 1, 0, 1, 1, 'minecraft:stone_bricks'),
        box(-2, 0, 0, -2, 1, 0, 'minecraft:stone_bricks'),
        box(-1, 2, 0, 0, 2, 0, 'minecraft:stone_bricks'),
        # Backup 3x3 roof 14 blocks north so the 3rd body that finds no room in the full alcove shelters there instead of soaking.
        box(-1, 2, -15, 1, 2, -13, 'minecraft:stone_bricks'),
        box(-1, 0, -15, -1, 1, -15, 'minecraft:stone_brick_wall'),
        box(1, 0, -15, 1, 1, -15, 'minecraft:stone_brick_wall'),
        box(-1, 0, -13, -1, 1, -13, 'minecraft:stone_brick_wall'),
        box(1, 0, -13, 1, 1, -13, 'minecraft:stone_brick_wall'),
        yk('chen', 2, 0, 'front', yaw=90, boldness=90, lead=True, uuid=uid('rain_shelter_full', 'front')),
        yk('reimu', 5, 0, 'second', yaw=90, boldness=85, uuid=uid('rain_shelter_full', 'second')),
        yk('marisa', 9, 0, 'third', yaw=90, boldness=50, uuid=uid('rain_shelter_full', 'third')),
        # Damp when the scene opens, between the bold bodies' rain tolerance (~4.6) and SHAKE_WETNESS (10) with margin on
        # both sides, so both turn for cover at once instead of shaking first: the front is three blocks nearer and settles
        # in the entrance before the second reaches it. The third, still dry, turns later.
        set_status('front', 'needs.wetness', 6), set_status('second', 'needs.wetness', 6)],
    env={'time': 'noon', 'weather': 'rain'}, spot='open', vantage=(4, 7, 180, 14),
    reads=[('读让位与避雨状态', 'yukkuri status @e[tag=scn,distance=..32] raw')],
    smoke=dict(ticks=700,
               expect=[r'\[move\][^\n]* action=give_way_notice [^\n]* person=false\b',
                       r'\[move\][^\n]* action=give_way_done '],
               forbid=[r'\[body\][^\n]* invariant\b']))


def _verify_rain_shelter_full(window, trace):
    front = _uuid_text('rain_shelter_full', 'front')
    second = _uuid_text('rain_shelter_full', 'second')
    third = _uuid_text('rain_shelter_full', 'third')
    stepped = re.search(rf'\[move\][^\n]* uuid={front} [^\n]* pos=(-?\d+), -?\d+, (-?\d+) action=give_way_done walker={second} ', window)
    if not stepped:
        return f'front ({front}) never stepped aside for the arrival ({second})'
    # Who ends where: the first body went deeper into the back cell, the arrival took the cell it left, the third found no room and sheltered on the backup roof.
    ends = {}
    for name, u in (('front', front), ('second', second), ('third', third)):
        m_end = re.search(rf'\[weather\][^\n]* uuid={u} [^\n]* shelter response ended [^\n]*at=(-?\d+),\s*(-?\d+),\s*(-?\d+)', window)
        if not m_end:
            return f'{name} ({u}) never ended its shelter response under cover'
        ends[name] = (int(m_end.group(1)), int(m_end.group(3)))
        if not re.search(rf'\[choreo\][^\n]* uuid={u} t=\d+[^\n]*beat=rain_\w+ face=\S+ line=\S+', window):
            return f'{name} logged no weather beat'
    ends['front'] = int(stepped[1]), int(stepped[2])
    if ends['front'] != (-275, 294) or ends['second'] != (-274, 294):
        return f'the arrival did not get the freed cell: ends={ends} (want front=(-275, 294) second=(-274, 294))'
    if not (-277 <= ends['third'][0] <= -271 and ends['third'][1] <= 285):
        return f'third ended at {ends["third"]}, not under the backup roof'
    # Verify no idle while moving during rain_run.
    idle_moving, run_on_spot = _rain_motion_faults(trace, {'front': front, 'second': second, 'third': third}, 3)
    if idle_moving:
        return f'idle clip shown while moving in rain_shelter_full: {idle_moving[:5]}'
    if run_on_spot:
        return f'walk clip shown on the spot after a stop in rain_shelter_full: {run_on_spot[:5]}'


next(s for s in S if s.id == 'rain_shelter_full').smoke.update(verify=_verify_rain_shelter_full, verify_trace=True)

_rain_fam_parent = uid('rain_shelter_family', 'mother')
add('rain_shelter_family', 'weather', '下雨带赤油去石顶下躲雨', '下雨带赤油躲雨',
    '灵梦与两只赤油在石顶外面淋雨。亲油顺手抱起还不会跳的赤油跑到石顶下放下，会跳的那只自己跑过去。只是躲雨，亲油不喊逃命的话。',
    '约 20 秒', [
        yk('reimu', 16, 0, 'mother', uuid=_rain_fam_parent, yaw=90, lead=True, boldness=75, attachment=85),
        yk('reimu', 15.1, 0, 'baby_a', stage='baby', uuid=uid('rain_shelter_family', 'baby_a'),
           kin=kin_of(Mother=_rain_fam_parent), childhood=CHILDHOOD_CRAWLING_READY),
        yk('reimu', 18.0, 0, 'baby_b', stage='baby', uuid=uid('rain_shelter_family', 'baby_b'),
           kin=kin_of(Mother=_rain_fam_parent), childhood=CHILDHOOD_HOPPING)],
    env={'time': 'noon', 'weather': 'rain'}, spot='roof', vantage=(10, 14, 180, 20),
    reads=[('读避雨与承托', 'yukkuri status @e[tag=scn,distance=..48] raw')],
    smoke=dict(ticks=1200,
               expect=[r'\[family\][^\n]*carry flight choice cause=weather gather=true [^\n]*patience=80\b',
                       r'\[family\][^\n]*carry pickup hold=mouth purpose=PROTECT\b',
                       r'\[family\][^\n]*carry set down started reason=reached_cover\b'],
               forbid=[r'\[family\][^\n]*carry flight leaves\b',
                       r'\[choreo\][^\n]* beat=abandon_look\b',
                       r'protect_child_worry|protect_child_flee']))

# No roof in reach: two dry ones search while running; two already near-soaked ones (wetness 97 and 98.5, +3 a second in rain)
# show the damage that only comes at 100.
add('rain_open', 'weather', '空地淋雨找掩体，湿透掉血', '空地淋雨找掩体，湿透掉血',
    '下雨时附近没有屋顶：近处两只边跑边找，发现够得着的屋顶后转过去避雨，雨停后抖掉水。远处两只已经快湿透，湿透后才开始掉血。可以中途给它们搭个顶或放晴，干了就不再掉血；'
    '不管它们，找不到屋顶的会死',
    '约 30 秒看雨伤；找掩体持续', [
        yk('reimu', 0, 0, 'a', yaw=-90, lead=True), yk('marisa', 2, 3, 'b', yaw=-90),
        yk('reimu', -3, 7, 'wet_ordinary', label='湿度97', nutrition=90, energy=90, uuid=uid('rain_open', 'wet_ordinary')),
        yk('marisa', 3, 7, 'wet_control', label='湿度98.5', nutrition=90, energy=90, uuid=uid('rain_open', 'wet_control')),
        set_status('wet_ordinary', 'needs.wetness', 97), set_status('wet_control', 'needs.wetness', 98.5)],
    env={'time': 'noon', 'weather': 'rain'}, spot='open', vantage=(0, 16),
    reads=[('读找掩体状态', f'yukkuri status {sel("a")} raw'), ('读湿度97的雨伤', f'yukkuri status {sel("wet_ordinary")} raw'),
           ('读湿度98.5的雨伤', f'yukkuri status {sel("wet_control")} raw')])

add('pred_watch', 'weather', '不饿的捕食种在旁，普通油后退', '不饿的捕食种在旁，普通油后退',
    '不饿的蕾米莉亚停在 12 格外：油库里们还没挨打就开始后退，离开后躲起来；她不饿，不会主动追。很虚弱的灵梦同样后退，但只能蹒跚走，跑不起来',
    '约 1 分钟', [
        yk('reimu', 0, 0, 'a', yaw=-90, lead=True, uuid=uid('pred_watch', 'a')), yk('marisa', 0, 2, 'b', yaw=-90),
        yk('reimu', 0, -2, 'weak', label='营养5·虚弱', yaw=-90, nutrition=5, energy=90, uuid=uid('pred_watch', 'weak')),
        yk('remilia', 12, 0, 'pred', yaw=90, nutrition=100, energy=100)],
    env=DAY, spot='pred', vantage=(6, 14), reads=[('读反应', f'yukkuri status {sel("a")} raw')],
    smoke=dict(ticks=1200, expect=[r'\[species\] remilia #\d+ uuid=(?P<pred>[0-9a-f-]{36})\b[\s\S]*?'
                                   r'\[threat\] reimu #\d+ [^\n]* response started source=(?P=pred) stage=RETREAT\b'],
               forbid=[r'\[body\][^\n]* invariant\b']))

_HOP_CLIPS = ('run', 'hop', 'hop_leg', 'joy_jump', 'hat_hop_up')


def _clips(trace, actor):
    """Every (tick, behavior, animation) the dense trace sampled for one actor."""
    rows = []
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and row['u'] == actor:
            rows.append((row['t'], row['st']['behavior'], row['st']['animation']))
    return rows


# The per-tick faces of the dense trace (E11/E12): a free dance wears one happy face, and every logged hit shows the hit face.
_DANCE_CLIPS = ('rump_dance', 'rump_dance_aq', 'boat_rump_dance')
_STRUCK_FACES = ('impact', 'impact_teary')


def _face_rows(trace, actor):
    """Every (tick, behavior, animation, face) the dense trace sampled for one actor."""
    rows = []
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and row['u'] == actor and 'face' in row['st']:
            rows.append((row['t'], row['st']['behavior'], row['st']['animation'], row['st']['face']))
    return rows


def _dance_face_problem(trace, actor):
    """E11: from its first to its last tick the dance clip shows the happy face, never pursed, chewing or a plain one. The printed
    line is the per-face tick count of the whole dance."""
    rows = _face_rows(trace, actor)
    # The clip changes one tick after the behaviour: on that hand-off tick the dance is already over and the face is the next one's.
    dance = [row for row, after in zip(rows, rows[1:] + [(0, '', '', '')])
             if row[2] in _DANCE_CLIPS and not (row[1] == 'idle' and after[2] not in _DANCE_CLIPS)]
    counts = {}
    for row in dance:
        counts[row[3]] = counts.get(row[3], 0) + 1
    print(f'FACES dance {actor}: {len(dance)} ticks {counts}', flush=True)
    if not dance:
        return f'{actor} never played a dance clip in the dense trace'
    if wrong := [row for row in dance if row[3] != 'happy']:
        return f'{actor} showed {wrong[0][3]} at t={wrong[0][0]} during {wrong[0][2]} ({len(wrong)} of {len(dance)} dance ticks are not happy: {counts})'
    return None


def _hit_face_problem(window, trace, need=1, actors=None):
    """E12: every logged hit (`struck beat`) shows the hit face on the struck body within three ticks and nothing else from the next tick for
    the span the log names (the held, pinned, frozen and broken bodies that keep their own face are not in these scenes).
    ``need``: the fewest logged hits the scene must show (a scene without a hit proves nothing); ``actors``: only the hits on these
    uuids are judged. The printed line is the hit count."""
    hits = [(m[1], int(m[2]), int(m[6]), m[3], m[4]) for m in re.finditer(
        r'\[body\] \w+ #\d+ uuid=(\S+) t=(\d+) [^\n]*struck beat cause=(\S+) kind=(\w+) loss=(\S+) span=(\d+)', window)
            if actors is None or m[1] in actors]
    print(f'FACES hits: {len(hits)}', flush=True)
    if len(hits) < need:
        return f'only {len(hits)} logged hits (struck beat), the scene needs {need}'
    rows = {}
    for who in {hit[0] for hit in hits}:
        rows[who] = _face_rows(trace, who)
    for who, t, span, cause, kind in hits:
        shown = [row for row in rows[who] if t <= row[0] < t + span]
        if not shown:
            return f'no trace sample of {who} in the hit at t={t} ({cause} {kind})'
        if not any(row[3] in _STRUCK_FACES for row in shown if row[0] <= t + 3):
            return f'{who} did not show a hit face within 3 ticks of the hit at t={t} ({cause} {kind}): {[(row[0], row[3]) for row in shown[:6]]}'
        # The sample of the hit's own tick is taken before the blow lands; from the next tick on the whole span is the hit face.
        if other := [row for row in shown if row[0] > t and row[3] not in _STRUCK_FACES]:
            return f'{who} showed {other[0][3]} at t={other[0][0]} inside the hit at t={t} ({cause} {kind}, span {span})'
    return None


def _verify_pred_watch_gait(window, trace):
    weak, ordinary = _clips(trace, _uuid_text('pred_watch', 'weak')), _clips(trace, _uuid_text('pred_watch', 'a'))
    retreats = [row for row in weak if row[1] == 'threat_retreat']
    if not retreats:
        return 'The frail body never retreated from the predator'
    if hops := [row for row in weak if row[2] in _HOP_CLIPS]:
        return f'The frail body hopped: {hops[0]}'
    if not any(row[1] == 'threat_retreat' and row[2] == 'run' for row in ordinary):
        return 'The healthy control did not retreat with the hop-run gait'
    if not any(row[1] == 'threat_retreat' and row[2] == 'frail_walk' for row in weak):
        return 'The frail body did not retreat on the frail-walk gait'


next(s for s in S if s.id == 'pred_watch').smoke.update(verify=_verify_pred_watch_gait, verify_trace=True)
# Two portions or more are stashed inside the cheeks: the face is the neutral full-mouth one, and a real danger makes
# the body spit the food onto the ground before it cries out (`mouth drop ... purpose=STASH` ahead of the alarm line).
_MFA_MOUTH = 'YukkuriMouth:{Purpose:"STASH",Items:[{id:"minecraft:apple",count:%d}]}'
add('mouth_full_alarm', 'weather', '含满食物的油：险情先吐掉再喊', '含满食物的油：险情先吐掉再喊',
    '灵梦双颊含着 3 个苹果，脸鼓鼓的，嘴外什么也不叼；蕾米莉亚走近被她看见时，她先把苹果吐在脚边再逃。旁边的魔理沙只含 1 个苹果，叼在唇间，脸不鼓。',
    '约 1 分钟', [
        yk('reimu', 0, 0, 'a', yaw=-90, lead=True, uuid=uid('mouth_full_alarm', 'a'), label='含3个苹果', extra=_MFA_MOUTH % 3),
        yk('marisa', 0, 2, 'b', yaw=-90, uuid=uid('mouth_full_alarm', 'b'), label='含1个苹果', extra=_MFA_MOUTH % 1),
        yk('remilia', 12, 0, 'pred', yaw=90, nutrition=100, energy=100)],
    env=DAY, spot='pred', vantage=(6, 14), reads=[('读反应', f'yukkuri status {sel("a")} raw')],
    smoke=dict(ticks=1200, expect=[], forbid=[r'\[body\][^\n]* invariant\b']))


def _verify_mouth_full_alarm(window, trace):
    full, one = _uuid_text('mouth_full_alarm', 'a'), _uuid_text('mouth_full_alarm', 'b')
    drop = re.search(rf'\[body\][^\n]* uuid={full} [^\n]*mouth drop item=minecraft:apple count=3 purpose=STASH ', window)
    if not drop:
        return 'The three-portion body never spat its stash'
    voiced = re.search(rf'\[speech\][^\n]* uuid={full} [^\n]*line event=(?!mouth_muffle)', window)
    if not voiced or voiced.start() < drop.start():
        return 'The stash was not on the ground before the first spoken line'
    rows = {}
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and row['u'] in (full, one):
            rows.setdefault(row['u'], []).append((row['t'], row['st'].get('face'), row['st'].get('hold', {}).get('mouth')))
    if not any(face == 'mouth_full' and mouth for _, face, mouth in rows.get(full, ())):
        return 'The three-portion body never showed mouth_full with food in its mouth'
    if any(face == 'mouth_full' for _, face, _ in rows.get(one, ())):
        return 'The one-portion control showed the full-mouth face'


next(s for s in S if s.id == 'mouth_full_alarm').smoke.update(verify=_verify_mouth_full_alarm, verify_trace=True)



def _verify_nutrition_age(window, trace):
    starving = _clips(trace, _uuid_text('nutrition_age', 'starving'))
    if not starving:
        return 'The starving body left no trace samples'
    if hops := [row for row in starving if row[2] in _HOP_CLIPS]:
        return f'The starving body hopped: {hops[0]}'
    if not re.search(rf'\[body\][^\n]* uuid={_uuid_text("nutrition_age", "starving")} [^\n]*frail body withholds hop beat=frail_clip clip=joy_jump\b', window):
        return 'The requested joy clip on the starving body was not withheld'
    tired, control = (_clips(trace, _uuid_text('nutrition_age', name)) for name in ('tired', 'tired_ctl'))
    if hops := [row for row in tired if row[2] in _HOP_CLIPS]:
        return f'The exhausted body hopped: {hops[0]}'
    if not any(row[2] == 'joy_jump' for row in control):
        return 'The healthy control never hopped for joy'
    tired_id = _uuid_text('nutrition_age', 'tired')
    if not re.search(rf'\[body\][^\n]* uuid={tired_id} [^\n]*frail body withholds hop beat=frail_clip clip=joy_jump behavior=swallow [^\n]*face=\S+ line=', window):
        return 'The exhausted body\'s joy hop was not withheld in the log'
    # Under the one-line speech queue (wp-one-line-queue-1224), food_delight may wait behind the control's line and speak after frail_clip.
    if not (re.search(rf'\[body\][^\n]* uuid={tired_id} [^\n]*frail body withholds hop beat=frail_clip clip=joy_jump [^\n]*line=\S*food_delight\b', window)
            or re.search(rf'\[speech\][^\n]* uuid={tired_id} [^\n]*line event=food_delight\b', window)):
        return 'The exhausted body never said food_delight for its withheld joy hop'


next(s for s in S if s.id == 'nutrition_age').smoke = dict(
    ticks=1200, expect=[], forbid=[r'\[body\][^\n]* invariant\b'], verify=_verify_nutrition_age, verify_trace=True,
    # A requested joy clip (the path pet praise, lessons, badges, shop and owner welcome all use) on the starving body.
    commands=[(300, f'yukkuri action {sel("starving")} joy_jump')],
    allow_fate=[dict(kind='starve', who=f'uuid={_uuid_text("nutrition_age", "starving")} ',
                     why='the scene starts one body at nutrition 0 to show the starvation damage')])


# The staged prey is a default wild body (`museum_dsl.yk`: intelligence 55, boldness 55, no salient need), so its
# unvigilant sight is Sight.range(55, false) = 13.5 blocks; the alarm logs feet-to-feet distance, at most a few
# centimetres past the eye-to-centre sight test. The vigilance multiplier 1.15..1.30 lifts it to 16.48 in these
# scenes; the shared cap is Sight.MAX_VIGILANT_RANGE = 20.
_PREY_BASE_SIGHT = 13.5 + .1
_MAX_VIGILANT_SIGHT = 20 + .5


def _vigilant_alarm_bound(window, prey_uuid, base_sight=_PREY_BASE_SIGHT):
    """Every alarm this prey raises must honour its actual sight (perception/Vigilance, project design 张望=警戒):
    an unvigilant alarm stays within the body's 13.5-block sight (M4 negative control: a leaked range bonus shows up
    as an unvigilant alarm past it), a vigilant one within the shared 20-block cap. No hard count on how many alarms,
    or which way any one of them goes."""
    for vigilant, d in re.findall(rf'\[threat\] reimu #\d+ uuid={prey_uuid} [^\n]* alarm threat #\d+ vigilant=(true|false) d=([\d.]+)', window):
        bound = _MAX_VIGILANT_SIGHT if vigilant == 'true' else base_sight
        if float(d) > bound:
            return f'alarm threat vigilant={vigilant} d={d} exceeds its sight bound {bound}'
    return None


def _range_pursuit(window, trace):
    lock = re.search(r'\[predator\] flandre #\d+ uuid=([\da-f-]+) [^\n]* prey selected target=([\da-f-]+) [^\n]* distance=(?:4[2-9]|5[0-4])\.', window)
    if not lock:
        return 'No long-range acquisition'
    hunter, prey = lock.groups()
    if bound_failure := _vigilant_alarm_bound(window, prey):
        return bound_failure
    episode = window[lock.end():]
    flee = re.search(rf'\[threat\] reimu #\d+ uuid={prey} t=(\d+) [^\n]* flight away [^\n]* danger={hunter}\b', episode)
    bites = [int(t) for t in re.findall(
        rf'\[predator\] flandre #\d+ uuid={hunter} t=(\d+) [^\n]* prey bite target=#\d+ uuid={prey}[^\n]* accepted=true', episode)]
    if not flee or not bites:
        return 'Selected Reimu must flee this Flandre and be bitten by it'
    start = None
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        # Up to the last bite: one that has turned her back only notices the dive at contact and runs after the first bite.
        if row['k'] == 'st' and row['u'] == prey and int(flee[1]) <= row['t'] < bites[-1]:
            state = row['st']
            if state['behavior'] in ('flee', 'threat_retreat'):
                x, _, z = state['p']
                if start is None:
                    start = x, z
                elif math.dist(start, (x, z)) > 1:
                    return
    return 'Prey did not run a block while it was being bitten down'


add('pred_range', 'weather', '饥饿芙兰远远飞来追猎灵梦', '饥饿芙兰远远飞来追猎灵梦',
    '芙兰与灵梦相距 48 格：芙兰站稳后开始饥饿，张望、发现远处的灵梦、起飞追来；灵梦发现后逃跑，被追上咬倒，芙兰再吃她的遗体',
    '约 1–2 分钟', [
        yk('reimu', -24, 0, 'range_prey', uuid=uid('pred_range', 'range_prey'), yaw=-90, **pair_ready()),
        yk('flandre', 24, 0, 'range_pred', yaw=90, lead=True, nutrition=100, energy=100)],
    late=[set_status('range_pred', 'needs.nutrition', 10)],
    env=DAY, spot='pred', vantage=(-12, -40, 0, 10),
    reads=[('读远猎', f'yukkuri status {sel("range_pred")} raw'), ('读远猎猎物', f'yukkuri status {sel("range_prey")} raw')])


# WT-18: two staged pairs, one real look-around each (WildLookAroundGoal made due by `scenario look_around`, not a commanded clip).
# Both prey: intelligence 80 (unvigilant sight 16.0), boldness 45 (cone half angle ~93 degrees, watch triangle ~52 degrees, head
# sweep +-60 degrees), so the longest vigilant sight is the shared 20-block cap. The front prey faces its Flandre 19.5 blocks
# away: only the lengthened sight ahead can see it that far (16.0 -> 20), and it then stands startled for a beat before it
# runs. The turned-away prey has its back to its Flandre, which starts only 8.5 blocks behind (inside its unvigilant sight, so
# the Flandre reaches it while the 80-tick look still holds the body facing away): the sweep (60) plus the cone (93) reaches 153
# degrees at most, so the Flandre behind (180) is only noticed when it is within the 2.5-block near zone.
_WATCH_BASE_SIGHT = 16.0 + .1
_WATCH_NEAR = 2.5 + 1.0


def _watch_lines(window, prey_uuid, what):
    return re.findall(rf'\[threat\] reimu #\d+ uuid={prey_uuid} t=(\d+) [^\n]* {what}', window)


def _verify_watch_cone(window):
    front, back = _uuid_text('pred_range_watch', 'watch_prey'), _uuid_text('pred_range_watch', 'turn_prey')
    for name, uuid_text in (('front', front), ('turned-away', back)):
        if not _watch_lines(window, uuid_text, 'look around sweep='):
            return f'The {name} prey never looked around (no [threat] look around sweep line)'
    alarms = re.findall(rf'\[threat\] reimu #\d+ uuid={front} [^\n]* alarm threat #\d+ vigilant=(true|false) d=([\d.]+)', window)
    if not alarms:
        return 'No alarm threat logged for the front prey'
    # The proof of the feature: an alarm the front prey could not have raised without the lengthened sight ahead (its
    # unvigilant sight reaches 16.0 blocks; the staged Flandre takes off 19.5 blocks away).
    if not any(vigilant == 'true' and float(d) > _WATCH_BASE_SIGHT for vigilant, d in alarms):
        return 'The look-around did not lengthen the front prey\'s sight (no vigilant=true alarm past its unvigilant sight)'
    if problem := _vigilant_alarm_bound(window, front, _WATCH_BASE_SIGHT):
        return problem
    # The startle beat: the front prey stands startled (logged with its hold) and the flight follows only after it.
    startles = re.findall(rf'\[threat\] reimu #\d+ uuid={front} t=(\d+) [^\n]* startle before flight threat #\d+ hold=(\d+) d=([\d.]+)', window)
    if not startles:
        return 'The front prey spotted the Flandre while watching but showed no startle beat before running'
    at, hold, _ = startles[0]
    flights = [int(t) for t in _watch_lines(window, front, 'flight away') if int(t) >= int(at)]
    if not flights or not int(hold) <= flights[0] - int(at) <= int(hold) + 10:
        return f'The flight did not follow the startle beat (hold={hold}, flights after it at {flights[:2]}, startle at {at})'
    # The turned-away prey: its back is not covered, so it only notices the Flandre at the near zone (or never, bitten first);
    # the Flandre must really have reached it (a bite), or the comparison is empty.
    if not re.search(rf'\[predator\] flandre #\d+ uuid=\S+ [^\n]* prey bite target=#\d+ uuid={back}', window):
        return 'The Flandre behind the turned-away prey never bit it (nothing was compared)'
    for vigilant, d in re.findall(rf'\[threat\] reimu #\d+ uuid={back} [^\n]* alarm threat #\d+ vigilant=(true|false) d=([\d.]+)', window):
        if float(d) > _WATCH_NEAR:
            return f'The turned-away prey noticed the Flandre behind it at d={d} (vigilant={vigilant}), past the near zone'
    return None


def _watch_pair(prey, pred, z, side, gap, lead=False):
    """The Reimu always faces east and her Flandre stands ``gap`` blocks away: east of her when side is 1 (the Reimu looks at her),
    west of her when side is -1 (the Flandre is behind her). The pairs are 26 blocks apart and run opposite ways, so neither
    Flandre nor flight crosses the other pair."""
    return [yk('reimu', -gap / 2 * side, z, prey, uuid=uid('pred_range_watch', prey), yaw=-90, intelligence=80, boldness=45, **pair_ready()),
            yk('flandre', gap / 2 * side, z, pred, yaw=90 * side, lead=lead, nutrition=10, energy=100)]


add('pred_range_watch', 'weather', '张望只看远正前方：前面来的先被发现，背后来的要到贴身', '张望只看远正前方：前面来的先被发现，背后来的要到贴身',
    '两只灵梦都在左右张望，各有一只饿着的芙兰起飞。左边那只面朝芙兰，隔着近二十格就发现了，先惊愕站定一下再逃；右边那只背对芙兰，明明只隔八九格也发现不了，要到贴身才察觉，常常已经被咬。',
    '约 20 秒', _watch_pair('watch_prey', 'watch_pred', -13, 1, 19.5, lead=True) + _watch_pair('turn_prey', 'turn_pred', 13, -1, 8.5),
    # The look-around is the real WildLookAroundGoal: `scenario look_around` (at summon, no landing needed) only makes it due, and
    # it starts the moment the scenario hold ends (it is registered before RoamingGoal, so a due look goes before the first
    # stroll). The hungry Flandres lock their prey as the hold ends too, so the hunts begin while the looks are sweeping.
    at_spawn=[f'yukkuri scenario look_around {sel("watch_prey")}', f'yukkuri scenario look_around {sel("turn_prey")}'],
    env=DAY, spot='pred', vantage=(-24, 0, -90, 8), protagonists=['watch_prey', 'turn_prey'],
    reads=[('读面朝芙兰的灵梦', f'yukkuri status {sel("watch_prey")} raw'), ('读背对芙兰的灵梦', f'yukkuri status {sel("turn_prey")} raw')],
    smoke=dict(ticks=600, expect=[], forbid=[r'\[body\][^\n]* invariant\b'], verify=_verify_watch_cone,
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_range_watch", prey)} ',
                                match=r'cause=(?:mob\b|generic internal=leak\b)',
                                why='the watching prey flees the predator it spotted (or never sees the one behind it) and may be run down and killed')
                           for prey in ('watch_prey', 'turn_prey')]))

def _flight_face_problem(trace, actors):
    """E3: a prey in flight is frightened, not focused: no tick it flees shows the work face pursed. The printed line is the
    face count of the flight."""
    rows = [(row[0], row[1], row[3]) for who in actors for row in _face_rows(trace, who)
            if row[1] == 'flee' or row[2] == 'run']
    counts = {}
    for row in rows:
        counts[row[2]] = counts.get(row[2], 0) + 1
    print(f'FACES flight: {len(rows)} ticks {counts}', flush=True)
    if not rows:
        return 'no flight tick in the dense trace'
    if bad := [row for row in rows if row[2] == 'pursed']:
        return f'{len(bad)} of {len(rows)} flight ticks show the work face pursed (first at t={bad[0][0]}, {bad[0][1]})'
    return None


def _verify_watch_cone_and_hit_faces(window, trace):
    prey = (_uuid_text('pred_range_watch', 'watch_prey'), _uuid_text('pred_range_watch', 'turn_prey'))
    return _verify_watch_cone(window) or _hit_face_problem(window, trace) or _flight_face_problem(trace, prey)


next(s for s in S if s.id == 'pred_range_watch').smoke.update(verify=_verify_watch_cone_and_hit_faces, verify_trace=True)

add('pred_spent', 'weather', '饥饿又疲惫的芙兰：慢步巡游，体力再低就地躺下', '饥饿又疲惫的芙兰：慢步巡游，体力再低就地躺下',
    '无家的芙兰又饿又累，附近什么吃的都没有：她不发呆，落地慢慢巡游找食；累到不行了就地躺下睡一觉（约 20 秒），醒来恢复体力，再接着找',
    '约 1 分钟', [
        yk('flandre', 0, 0, 'spent_pred', lead=True, nutrition=10, energy=23, boldness=50, rest_wait=0)],
    env=DAY, spot='pred', vantage=(0, 14),
    reads=[('读疲惫芙兰', f'yukkuri status {sel("spent_pred")} raw')],
    smoke=dict(ticks=1500, expect=[r'\[predator\] flandre [^\n]* activity started; task=PROWL [^\n]* energy=2\d',
                                   r'\[sleep\] flandre [^\n]* begin source=life [^\n]* energy=1[5-9]'],
               forbid=[r'\[body\][^\n]* invariant\b', r'accepted damage cause=starve'],
               readout=[f'yukkuri status {sel("spent_pred")} raw']))

add('pred_spawn_nest', 'grove', '捕食种自然生成，带着巢出现在树冠', '捕食种自然生成，带着巢出现在树冠',
    '看林子那头正前方的大橡树：蕾米莉亚刚在林子里出现，就自己选好树枝，和一个枝巢一起停在树冠里。飞近可以看清它站着的枝巢',
    '一进来就能看到', [yk('remilia', 0, 0, 'spawn_pred', nutrition=100, energy=100, lead=True,
    # She brings a nest along only while no player is within 32 blocks of the place she appears at (PredatorLife.playerNear).
                     extra='YukkuriPredator:{NaturalSpawn:1b}')], env=DAY, spot='spawn', vantage=(20, 28, 142, -8),
    reads=[('读枝巢住所', f'yukkuri status {sel("spawn_pred")} raw')],
    smoke=dict(ticks=100, expect=[r'\[predator\] remilia [^\n]* spawn nest placed site=[^\n]* tree_height=(?:[4-9]|1[0-2])\b',
                                  r'\[home\] remilia [^\n]* assigned kind=care',
                                  r'\[body\] remilia [^\n]* relocate cause=spawn_nest_perch'],
               forbid=[r'\[predator\] remilia [^\n]* spawn nest refused'],
               readout=[f'yukkuri status {sel("spawn_pred")} raw']),
    capture=dict(shots=(1, 40, 100), sequences=(),
                 views={'canopy': dict(position=(-1.5, 7.1, -3.2), look_at=(.5, 6.45, .5))}))


def _verify_predator_build(window, trace):
    twigs = re.findall(r'\[predator\] flandre [^\n]* nest frame twigs=(\d+) site=([^\r\n]+)', window)
    sources = re.findall(r'\[predator\] flandre [^\n]* nest twig taken source=(stick|leaf)\b', window)
    completed = re.findall(r'\[predator\] flandre [^\n]* nest built home=([^\n]+) twigs=8', window)
    if [int(count) for count, _ in twigs] != list(range(1, 8)) or len(completed) != 1 or any(site != completed[0] for _, site in twigs):
        return f'Expected seven increasing stages and one completed nest at the same site, got {twigs}, {completed}'
    if sources != ['stick'] * 3 + ['leaf'] * 5:
        return f'Expected three loose sticks followed by five plucked twigs, got {sources}'
    claim = re.findall(r'\[home\] flandre [^\n]* assigned kind=care [^\n]* home=[^\n]*' + re.escape(completed[0]), window)
    finish = re.search(r'\[predator\] flandre [^\n]* uuid=(\S+) t=(\d+) [^\n]* nest built home=', window)
    if len(claim) != 1:
        return f'Expected one Flandre home claim at the finished pad, got {claim}'
    founder, end_tick = finish.group(1), int(finish.group(2))
    asleep, woke = False, None
    for line in trace:
        if f'"u":"{founder}"' not in line or '"k":"st"' not in line:
            continue
        state = json.loads(line.split('[trace] ', 1)[1])
        if state['t'] >= end_tick:
            break
        if state['st']['sleeping']:
            asleep = True
        elif asleep:
            woke = state['t']
            break
    work = re.findall(r'\[predator\] flandre [^\n]* t=(\d+) [^\n]* nest work chosen site=([^\n]+?) twigs=([1-7])', window)
    if woke is None or not any(woke <= int(tick) < end_tick and site == completed[0] for tick, site, _ in work):
        return 'Flandre did not wake and choose the same frame before finishing it'
    adopted = re.findall(r'\[predator\] remilia [^\n]* nest frame adopted site=([^\n]+?) kept_twigs=4\b', window)
    finished = re.findall(r'\[predator\] remilia [^\n]* nest built home=([^\n]+) twigs=8', window)
    progress = re.findall(r'\[predator\] remilia [^\n]* nest frame twigs=(\d+) site=([^\r\n]+)', window)
    if len(adopted) != 1 or finished != adopted or progress != [(str(i), adopted[0]) for i in (5, 6, 7)]:
        return f'Expected Remilia to inherit four twigs, add stages 5–7 and finish that frame, got {adopted}, {progress}, {finished}'
    if len(re.findall(r'\[home\] remilia [^\n]* assigned kind=care [^\n]* home=[^\n]*' + re.escape(adopted[0]), window)) != 1:
        return 'Remilia did not claim the inherited frame on completion'
    return None


add('pred_build_nest', 'grove', '无巢捕食种选树、衔枝筑巢', '无巢捕食种选树、衔枝筑巢',
    '右边大橡树下没有巢的芙兰先绕着树冠盘旋选树，捡起地上的三根木棍搭架，再落到叶子上啄细枝；困了就歇一会儿，醒后接着搭，第八枝落下就认作自己的巢。'
    '左边远处那棵树上，蕾米莉亚接着搭一个别人弃置的、只有四枝的巢架，约 1 分钟先搭好',
    '约 1–2 分钟', [yk('flandre', 0, 0, 'build_pred', nutrition=100, energy=82, lead=True),
                    item('minecraft:stick', 3, -1, 3, name='build_sticks'),
                    # Repeat the western oak's reachable shelf beyond the first founder's survey.
                    box(-36, 0, 17, -24, 12, 28, 'minecraft:air'),
                    box(-31, 0, 22, -31, 10, 22, 'minecraft:oak_log'),
                    box(-30, 5, 22, -27, 5, 23, 'minecraft:oak_log[axis=x]'),
                    box(-29, 8, 21, -27, 8, 24, 'minecraft:oak_leaves[persistent=true]'),
                    box(-34, 8, 19, -28, 9, 25, 'minecraft:oak_leaves[persistent=true]', 'keep'),
                    box(-33, 10, 20, -29, 11, 24, 'minecraft:oak_leaves[persistent=true]', 'keep'),
                    box(-28, 4, 24, -28, 4, 26, 'minecraft:oak_leaves[persistent=true]'),
                    block(-28, 6, 22, 'mcyukkuri:predator_nest_frame[twigs=4]'),
                    yk('remilia', -27, 26, 'adopt_pred', nutrition=100, energy=100, uuid=uid('pred_build_nest', 'adopter')),
                    item('minecraft:stick', 4, -28, 25, name='adopt_sticks')],
    env={'time': 'dusk'}, spot='build', vantage=(2, 20, 128, -10), reads=[
        ('读筑巢活动与住所', f'yukkuri status {sel("build_pred")} raw'),
        ('读接手巢架的蕾米莉亚', f'yukkuri status {sel("adopt_pred", 100)} raw')],
    smoke=dict(ticks=3000, expect=[r'\[predator\] flandre [^\n]* nest survey begin',
                                   r'\[predator\] flandre [^\n]* nest built home=', r'\[home\] flandre [^\n]* assigned kind=care'],
               forbid=[r'\[predator\] flandre [^\n]* spawn nest placed'],
               verify=_verify_predator_build, verify_trace=True,
               readout=[f'yukkuri status {sel("build_pred")} raw', f'yukkuri status {sel("adopt_pred", 100)} raw']))

def _perch_resident(nutrition):
    # The western oak's roofed shelf, at the exact pad used by the natural-spawn scene (now the 2x2 aerie):
    # widen the branch under z=1, clear the low dy=7 leaf ceiling so an adult + cap fits, and keep shade leaves at dy=8.
    return [box(-1, 5, 0, 1, 5, 1, 'minecraft:oak_log[axis=x]'),
            box(-1, 6, -1, 2, 7, 2, 'minecraft:air', 'replace minecraft:oak_leaves'),
            box(-1, 8, -1, 2, 8, 2, 'minecraft:oak_leaves[persistent=true]', 'keep'),
            *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=6),
            yk_on_nest('remilia', 0, 0, 'perch_pred', aerie=True, dy=6, lead=True, nutrition=nutrition, energy=100, boldness=55),
            f'yukkuri scenario home {sel("perch_pred")} ~ ~6 ~']


def _clearing_children():
    return [yk('reimu', x, 6, name, stage='child', nutrition=46, childhood=CHILDHOOD_CRAWLING_READY,
               uuid=uid('pred_perch_hunt', name)) for x, name in [(5, 'forager_a'), (9, 'forager_b')]]


def _verify_perch_hunt(window):
    # She starts in her nest and may stoop from it as well as from a branch, and after the meal either is home. Prey she eats is
    # dead, whatever killed it (a bite, a press, the drop from a lift, or its wounds), so the meal stands for the kill.
    beats = [r'\[predator\] remilia [^\n]* prey selected ', r'\[predator\] remilia [^\n]* phase CHASE -> DIVE',
             r'\[meal\] remilia [^\n]* swallowed bodyFood',
             r'\[predator\] remilia [^\n]* (?:perch begin |activity stopped; task=RETURN )']
    for beat in beats:
        event = re.search(beat, window)
        if not event:
            return f'Missing next event in branch hunt: {beat}'
        window = window[event.end():]
    return None


add('pred_perch_hunt', 'grove', '高枝守望，俯冲捕猎', '高枝守望，俯冲捕猎',
    '从橡树枝巢望向林间空地。蕾米莉亚先在高枝收翅张望，两只觅食的子油出现后，看她飞离枝头、俯冲咬住一只（她不太饿，先玩闹几回才真正咬死）、落地进食，吃完再慢慢回树上。'
    '她飞远了就跟过去看。拆掉枝巢可以看她重新找地方',
    '约 1–3 分钟（先玩闹几回，偶尔中途看丢猎物要重新追）', _perch_resident(40), spot='spawn', vantage=(7, 8, 177, 4), env={'time': 'dawn'},
    demo_stop=(r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* (?:prey bite |play nip n=1 |swat impact |pin (?:press|released) |lift drop )', 70),
    late=[Retry(child, sel('perch_pred'), first=240, tries=1) for child in _clearing_children()],
    reads=[('读守望与追猎', f'yukkuri status {sel("perch_pred")} raw')],
    # wp-pred-play: a not-very-hungry catch (nutrition=40 sits inside the play band) now plays before the kill, and a
    # playful withdraw can lose sight of the prey and restart the hunt from the perch; the budget allows for that. A
    # spent hunter may also sleep and re-hunt, so the closing flight back to the branch after the meal needs the margin.
    smoke=dict(ticks=5000, expect=[r'\[home\] remilia [^\n]* assigned kind=care', r'\[meal\] remilia [^\n]* swallowed bodyFood'],
               forbid=[r'\[predator\] remilia [^\n]* combat strike '],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_perch_hunt", n)} ', match=r'cause=(?:mob\b|generic internal=leak|fall)',
                                why='the perched hunt catches and eats the child it stoops at, whether the kill is the last bite, a leak death between bites or the drop from a lift in play') for n in ('forager_a', 'forager_b')],
               verify=_verify_perch_hunt))

def _relish_lane(dx, name, sweetness):
    """One isolated predator (nutrition well below its hunt line) landed beside fresh remains of a fixed, frozen sweetness
    (wp-pred-relish): the predator's carrion offer finds them within its 3-block reach and eats bite by bite via the ordinary EAT pause."""
    return [yk('remilia', dx, 5, name, nutrition=20, energy=95, boldness=50, uuid=uid('pred_relish_contrast', name)),
            remains(dx + 1.5, 5, f'{name}_food', food=6, capacity=6, sweetness=sweetness)]


def _verify_relish_contrast(window):
    plain = _uuid_text('pred_relish_contrast', 'plain')
    sweet = _uuid_text('pred_relish_contrast', 'sweet')
    swallow = r'\[meal\][^\n]* uuid={} [^\n]* swallowed bodyFood portions=([\d.]+) odor=\d+ nutrition=([\d.]+) -> ([\d.]+)'
    plain_swallow = re.search(swallow.format(plain), window)
    sweet_swallow = re.search(swallow.format(sweet), window)
    if not plain_swallow:
        return 'The plain lane never swallowed a bite of its remains'
    if not sweet_swallow:
        return 'The sweet lane never swallowed a bite of its remains'
    if round(float(plain_swallow[3]) - float(plain_swallow[2]), 3) != round(float(sweet_swallow[3]) - float(sweet_swallow[2]), 3):
        return f'The same portion must give the same nutrition whatever its sweetness: plain {plain_swallow.groups()} sweet {sweet_swallow.groups()}'
    relish = r'\[meal\][^\n]* uuid={} [^\n]* predator relish sweetness=(\d+) tasty=(true|false) relief=([\d.]+)'
    if re.search(relish.format(plain), window):
        return 'The plain (sweetness=0) lane must never log a relish beat'
    sweet_relish = re.search(relish.format(sweet), window)
    if not sweet_relish:
        return 'The sweet lane (sweetness=65) never logged its relish beat'
    if sweet_relish[1] != '65' or sweet_relish[2] != 'true':
        return f'Wrong relish reading for the sweet lane: {sweet_relish.groups()}'
    if float(sweet_relish[3]) <= 3:
        return f'A sweet bite must relieve more than a plain one (plain relief is 3): {sweet_relish.groups()}'
    return None


add('pred_relish_contrast', 'grove', '对照：甜与不甜的猎物，吃起来更满足', '对照：吃甜猎物更满足，营养不变',
    '林地两端各有一只不太饿的蕾米莉亚，身边都是刚死不久的完整遗体：左边的遗体平淡，右边的遗体生前被吓得发甜。看两边吃的时候表情有什么不同',
    '约 20–30 秒', [*_relish_lane(-10, 'plain', 0), *_relish_lane(10, 'sweet', 65)],
    spot='spawn', vantage=(0, 18, 180, 6),
    reads=[('读左侧（平淡）', f'yukkuri status {sel("plain")} raw'), ('读右侧（发甜）', f'yukkuri status {sel("sweet")} raw')],
    smoke=dict(ticks=1200, expect=[r'\[meal\][^\n]* swallowed bodyFood'],
               forbid=[r'\[face\][^\n]* ambient_dropped [^\n]*', r'\[body\][^\n]* invariant\b'],
               verify=_verify_relish_contrast))


# A predator demo's follow camera hangs wide and high on the prey's front-left, so the hunter that hovers, skims or stoops
# beside the prey stays a body next to it instead of filling the lens (the default close-up sits 1.6 blocks ahead of the prey).
_PRED_DEMO_CAM = (2.4, 1.4, 2.6)


def _verify_hunt_kill(window):
    """A hungry hunter (nutrition well below its own play floor) never plays: straight dive-bite-bite-kill, the
    `biting` face throughout, kill eaten at once (lead review 12-07: the hungry scene stays alone, no contrast)."""
    pred, prey = _uuid_text('pred_hunt_kill', 'pred'), _uuid_text('pred_hunt_kill', 'prey')
    sel_match = re.search(rf'\[predator\] \S+ #\d+ uuid={pred} [^\n]* prey selected target={prey} ', window)
    if not sel_match:
        return 'The hunter never selected its prey'
    after = window[sel_match.end():]
    if re.search(rf'\[predator\] \S+ #\d+ uuid={pred} [^\n]* play (?:started|nip|move chosen|ended)', after):
        return 'A hungry hunter (below the play band) must never play while catching its own prey'
    kill = re.search(rf'\[predator\] \S+ #\d+ uuid={pred} [^\n]* prey bite target=\S+ uuid={prey} [^\n]* alive=false ', after)
    if not kill:
        return 'The hungry hunter never finished its kill'
    if not re.search(rf'\[meal\] \S+ #\d+ uuid={pred} [^\n]* swallowed bodyFood', after[kill.end():]):
        return 'The hungry hunter never ate its kill'
    return None


add('pred_hunt_kill', 'weather', '很饿时直接咬死', '很饿时直接咬死就地吃掉',
    '平坦旱地上一只很饿的芙兰，盯住九格外一只慢爬的子油。逮到后一路直咬到死，不玩闹、不停顿，咬死当场就地吃掉。',
    '约 30–60 秒', [yk('reimu', -9, 0, 'prey', stage='child', nutrition=46, childhood=CHILDHOOD_CRAWLING_READY,
                       uuid=uid('pred_hunt_kill', 'prey'), yaw=-90),
                    yk('flandre', 0, 0, 'pred', yaw=90, nutrition=5, energy=98, uuid=uid('pred_hunt_kill', 'pred'))],
    env=DAY, spot='pred', vantage=(-13, -21, 5, 12), demo_ticks=320,
    demo_stop=(r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* prey bite ', 36), demo_offset=_PRED_DEMO_CAM,
    reads=[('读捕食种', f'yukkuri status {sel("pred")} raw')],
    smoke=dict(ticks=1200, expect=[r'\[meal\][^\n]* swallowed bodyFood'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[predator\][^\n]* play (?:started|nip|move chosen|ended)'],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_hunt_kill", "prey")} ', match=r'cause=mob\b',
                                why='the hungry hunter kills and eats the child it stoops at, as any hunt always has')],
               verify=_verify_hunt_kill))


# Two not-very-hungry hunters (one flandre, one remilia) on an open dry meadow, each with its own crawling child 9
# blocks away. Nothing about the play is scripted: every pass, starting from the very first one, is picked by
# PredatorPlayMove.weight from the hunter's own personality and kind flavour alone. Each of the four move scenes below
# only differs in which (boldness, self_control) corner it pins its hunters to and in its nutrition (which sets the
# satiety PredatorPlayMove.weight also reads); the four corners are built to sum their shares to 1 (NIP: low/low,
# SWAT: high/low, PIN: high/high, LIFT: low/high), so each scene's own move wins from the first pass in the large
# majority of draws without forcing it (lead review 12-07 & audit #2; PredatorPlayMoveTest pins the exact shares).
_MOVE_LANES = (('west', 'flandre', -18, -9, -4), ('east', 'remilia', 18, 9, 4))


def _move_lane(scene_id, species, pred_dx, prey_dx, dz, name, boldness, friendliness, self_control, nutrition,
               prey_stats=None, pred_stats=None):
    toward = -90 if prey_dx > pred_dx else 90   # the hunter faces its child, the child faces the hunter
    prey = dict(stage='child', nutrition=46, childhood=CHILDHOOD_CRAWLING_READY,
                uuid=uid(scene_id, f'{name}_prey'), yaw=-toward)
    prey.update(prey_stats or {})
    pred = dict(yaw=toward, nutrition=nutrition, energy=98, boldness=boldness, friendliness=friendliness,
                self_control=self_control, uuid=uid(scene_id, f'{name}_pred'))
    pred.update(pred_stats or {})
    return [yk('reimu', prey_dx, dz, f'{name}_prey', **prey),
            yk(species, pred_dx, dz, f'{name}_pred', **pred)]


def _move_lanes(scene_id, boldness, friendliness, self_control, nutrition, prey_stats=None, pred_stats=None, lanes=_MOVE_LANES):
    return [command for name, species, pred_dx, prey_dx, dz in lanes
            for command in _move_lane(scene_id, species, pred_dx, prey_dx, dz, name, boldness, friendliness, self_control, nutrition,
                                      (prey_stats or {}).get(name), (pred_stats or {}).get(name))]


def _lane_pairs(scene_id):
    return [(_uuid_text(scene_id, f'{name}_pred'), _uuid_text(scene_id, f'{name}_prey')) for name, *_ in _MOVE_LANES]


def _line(category, actor_uuid, rest):
    return rf'\[{category}\] \S+ #\d+ uuid={actor_uuid} [^\n]* {rest}'


def _first_choice_is(window, pred, target):
    """The scene's named move is the hunter's main play move under strict no-repeat: it never repeats back-to-back,
    appears at least once, and holds at least (n-1)/2 of the picks (so a rare non-target opening like PIN -> LIFT_DROP -> PIN
    still passes when the target takes every eligible alternating slot)."""
    choices = re.findall(rf'\[predator\] \S+ #\d+ uuid={pred} [^\n]* play move chosen move=(\S+) ', window)
    if not choices:
        return f'The hunter never chose a play move: {pred}'
    if any(a == b for a, b in zip(choices, choices[1:])):
        return f'A play move repeated back-to-back ({", ".join(choices)}): {pred}'
    if target not in choices or 2 * choices.count(target) < len(choices) - 1:
        return f'{target} was not the main play move ({", ".join(choices)}): {pred}'
    return None


def _first_hit_is_nip(window, pred):
    """The hunter's first landed contact of any kind is the light nip (not a swat, pin, lift or kill bite)."""
    first = re.search(_line('predator', pred, r'(play nip n=\d+|swat impact|pin press|lift snatch|prey bite) '), window)
    if not first:
        return f'The hunter never landed a first hit: {pred}'
    if first.group(1) != 'play nip n=1':
        return f'The first hit was "{first.group(1)}", not the light nip: {pred}'
    return None


def _each_lane_resolved_and_fed(window, pairs):
    for pred, prey in pairs:
        if not re.search(_line('predator', pred, rf'prey selected target={prey} '), window):
            return f'The hunter never selected its own child: {pred}'
        settled = re.search(_line('body', prey, r'death settled (?:into remains|without remains)'), window)
        escaped = re.search(_line('predator', pred, rf'pursuit ended; prey={prey} prey_alive=true '), window)
        if not settled and not escaped:
            return f'The child neither died nor ended its pursuit alive: {prey}'
    if not re.search(r'\[meal\] \S+ #\d+ uuid=\S+ [^\n]* swallowed bodyFood', window):
        return 'No hunter ate its kill'
    return None


def _allow_play_kill(scene_id):
    # Every move scene's hunter keeps a nonzero, floor-weight LIFT_DROP available (PredatorPlayMove.weight never
    # truly zeroes a feasible move), so any of them may end in a real fall death, not only pred_tease_drop's own
    # (review 12-07: a drop that kills is a legitimate play kill). RemainsCause.CRUSHED is logged under
    # `category=`, not `cause=`; the raw damage source tag there is `fall`.
    cause = r'cause=(?:mob\b|(?:generic|mcyukkuri\.internal_loss) internal=leak|fall)'
    return [dict(kind='death', who=f'uuid={_uuid_text(scene_id, f"{name}_prey")} ', match=cause,
                 why='the move may kill the child it is played with, and the kill is eaten once it settles')
            for name, *_ in _MOVE_LANES]


def _tease_chase_faces(window, pred):
    # Each lane's finishing bite belongs to the hunt after its own play ends.
    play = re.split(_line('predator', pred, 'play ended '), window, maxsplit=1)[0]
    return re.findall(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+)\b[^\n]*? beat=predator_chase face=(\S+) line=none ', play)


def _verify_tease_nip(window):
    """NIP's own corner: as low a boldness as a hunter can be and still hunt at all (boldness=36, just clear of
    Temperament.Gate.TIMID's 35 cutoff), friendly, low self-control, close to its own floor; with those numbers a first
    pass picks the nip about 94% of the time per lane (PredatorPlayMoveTest). Every feasible move keeps a floor weight, so
    one lane may open with another move (it must still be mostly nipping); the scene's FIRST hit must be a nip in one lane."""
    pairs = _lane_pairs('pred_tease_nip')
    openings = [_first_hit_is_nip(window, pred) for pred, _ in pairs]
    if all(openings):
        return openings[0]
    repeated = False
    for pred, prey in pairs:
        err = _first_choice_is(window, pred, 'NIP')
        if err:
            return err
        # `n` counts every landed play hit (a swat or pin between two nips takes the n=2 slot), so a repeat is a second
        # nip line, not the literal n=2. A lane whose later turn went to a floor-weight move may run out of play budget
        # first; the cycle must still be seen in one lane.
        if len(re.findall(_line('predator', pred, r'play nip n=\d+ prey_health='), window)) >= 2:
            repeated = True
        elif (re.search(_line('predator', pred, r'play nip n=\d+ prey_health='), window)
              and re.search(_line('predator', pred, r'(?:swat impact|pin press|lift snatch) '), window)):
            repeated = True
        elif not re.search(_line('predator', pred, r'play move chosen move=(?!NIP\b)\S+ '), window):
            return f'The light nip never repeated (it must read as a cycle, not one catch): {pred}'
        if not re.search(_line('predator', pred, r'play nip watch begin '), window):
            return f'The light nip never hung back watching its released prey before the next pass: {pred}'
        # The nip is its own move now (user 12-08: "和普通攻击差别太小"): a light 1.25 bite, a low pass instead of the
        # hunting climb, and a watch of the nip clip's 1.6 s sway plus up to 1.7 s more (PredatorPlayMove.nipWatchExtra).
        damages = re.findall(_line('predator', pred, r'play nip n=\d+ prey_health=\S+ damage=([\d.]+) '), window)
        if any(float(d) != 1.25 for d in damages):
            return f'A play nip hurt for {damages}, not the light 1.25 bite: {pred}'
        if not re.search(_line('predator', pred, r'nip pass low prey=\S+ height=([\d.]+) '), window):
            return f'The nip never came in on its own low pass: {pred}'
        heights = [float(h) for h in re.findall(_line('predator', pred, r'nip pass low prey=\S+ height=([\d.]+) '), window)]
        if any(h > 2.2 + 1e-6 for h in heights):
            return f'A nip pass came in above its 2.2-block escort band ({heights}): {pred}'
        watches = [int(t) for t in re.findall(_line('predator', pred, r'play nip watch begin prey=\S+ ticks=(\d+)'), window)]
        if any(not 32 <= t <= 66 for t in watches):
            return f'A nip watch ran {watches} ticks, outside its 32..66 band: {pred}'
        # The tease chase shows the play smile, not the hunt's glare (a close sibling may show for one sub-beat).
        shown = {face for _, face in _tease_chase_faces(window, pred)}
        if 'open_smile' not in shown or 'biting' in shown:
            return f'The nip chase must show open_smile and avoid biting (saw {sorted(shown)}): {pred}'
    if not repeated:
        return 'The light nip never repeated in either lane'
    return _each_lane_resolved_and_fed(window, pairs)


add('pred_tease_nip', 'weather', '戏弄猎物：轻咬放跑再追回', '戏弄猎物：轻咬放跑再追回',
    '左右各一只不太饿、很友善的捕食种，盯住一只慢爬的子油。它笑着贴地低空飞过去，绕到子油斜前方轻轻啄一口，松口后向后上方退开，歪头晃着看它哭着逃开一段，再绕到前面啄下一口，如此反复，玩够了才真的咬死吃掉；'
    '玩闹中也可能失手弄死。',
    '约 1–2 分钟', _move_lanes('pred_tease_nip', boldness=36, friendliness=90, self_control=20, nutrition=20),
    env=DAY, spot='pred', vantage=(0, -20, 5, 8), protagonists=['west_prey', 'east_prey'], demo_ticks=400,
    demo_stop=(r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* play nip n=1 ', 60), demo_offset=_PRED_DEMO_CAM,
    reads=[(f'读{name}', f'yukkuri status {sel(f"{name}_pred")} raw') for name, *_ in _MOVE_LANES],
    smoke=dict(ticks=2500, expect=[r'\[meal\][^\n]* swallowed bodyFood'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               allow_fate=_allow_play_kill('pred_tease_nip'),
               verify=_verify_tease_nip))


def _verify_tease_swat(window):
    """SWAT's own corner: bold, impulsive, low self-control (boldness=90, friendliness=20, self_control=20)."""
    pairs = _lane_pairs('pred_tease_swat')
    for pred, prey in pairs:
        err = _first_choice_is(window, pred, 'SWAT')
        if err:
            return err
        if re.search(_line('predator', pred, r'play swat watch begin\b'), window):
            return f'The predator still hovered in a swat watch after swatting: {pred}'
        impacts = re.findall(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+)\b[^\n]*? swat impact prey=#\d+ uuid={prey} '
                             r'accepted=(true|false) damage=([\d.]+) wound=(\S+) [^\n]* alive=(true|false) '
                             r'toss=\S+ toss_up=([-\d.]+) distance=\S+ knocked=(true|false)\b', window)
        if not impacts:
            return f'The wing swat never landed an impact: {pred}'
        if not any(acc == 'true' for _, acc, *_ in impacts):
            return f'No wing swat impact was accepted by the prey: {pred}'
        for _, _, damage, wound, alive, up, knocked in impacts:
            if float(damage) != 1.5 or wound != 'blunt':
                return f'A swat hit for {damage} ({wound}), not the blunt 1.5 blow: {pred}'
            if alive == 'true' and (float(up) <= 0 or knocked != 'true'):
                return f'A swat that left the prey alive did not throw it up off its feet: {pred}'
            if alive == 'false' and (float(up) != 0 or knocked != 'false'):
                return f'A killing swat threw its dead prey: {pred}'
        # Assert the prey's own [body] wound line records a blunt dent (not a bite tear) for the 1.5 blow (review #3).
        if not re.search(_line('body', prey,
                               r'wound (?:(?:placed|deepened) dent/dent:\d+|unchanged after hit dent/dent) '
                               r'[^\n]*hit loss 1\.5\b'), window):
            return f'The prey never logged its own blunt 1.5 dent wound: {prey}'
        # A blow the prey survives hurts it audibly: its own hurt_plea line (the shared StruckResponse blow branch) within
        # 20 ticks of that swat impact, not any later plea from a finishing bite or a pin (round 3 review #4).
        landed = [int(t) for t, acc, _, _, alive, _, _ in impacts if acc == alive == 'true']
        if landed:
            first = landed[0]
            pleas = [int(t) for t in re.findall(rf'\[speech\] \S+ #\d+ uuid={prey} t=(\d+)\b[^\n]*? line event=hurt_plea ', window)]
            if not any(0 <= t - first <= 20 for t in pleas):
                return f'The prey survived the blunt swat at t={first} without its own hurt_plea line within 20 ticks: {prey}'
            faces = _tease_chase_faces(window, pred)
            if next((face for t, face in faces if int(t) >= first), None) != 'open_smile':
                return f'The hunter did not hold its amused play face while banking out after the swat: {pred}'
            if not re.search(rf'\[motor\] \S+ #\d+ uuid={prey} t={first}\b[^\n]* body tumble started cause=predator_swat\b', window):
                return f'The prey survived the blunt swat at t={first} without starting a knock-tumble: {prey}'
            events = re.compile(
                rf'\[motor\] \S+ #\d+ uuid={prey} t=(\d+) [^\n]*body '
                r'(?:tumble started cause=predator_swat\b'
                r'|supine slide start cause=predator_swat attempts=(\d+)\b'
                r'|supine struggle start cause=predator_swat attempts=(\d+) failed=(\d+) ticks=(\d+)\b'
                r'|supine getup start cause=predator_swat attempts=(\d+) failed=(\d+)\b'
                r'|tumble settled cause=predator_swat reason=(\S+) ticks=(\d+) turns=([\d.]+)\b)')
            sequence, slides, recovered, interrupted = {}, 0, 0, 0
            settled = []
            for line in window.splitlines():
                match = events.search(line)
                if not match:
                    continue
                kind = line.split(' body ', 1)[1]
                if kind.startswith('tumble settled'):
                    reason, turns = match.group(8), float(match.group(10))
                    settled.append((reason, match.group(9), turns))
                    if reason == 'upright':
                        return f'The swat knock-down still turned the prey back to upright: {prey} {match.group(9)} ticks, {turns} turns'
                    if reason == 'recovered' and sequence.get('stage') != 'getup':
                        return f'The prey recovered without its supine get-up sequence: {prey}'
                    if reason == 'recovered':
                        if int(match.group(1)) - sequence['getup_at'] != 39:
                            return f'The supine get-up ran {int(match.group(1)) - sequence["getup_at"]} ticks, not its 39-tick clip: {prey}'
                        if not 0.0 < turns < 0.5:
                            return f'The recovered swat knock-down logged {turns} turns instead of the quarter-turn onto its back: {prey}'
                        recovered += 1
                    elif reason in ('interrupted', 'death') and sequence:
                        # Carried, pinned, hit to death or otherwise taken over before the get-up ends: its own clip takes over.
                        interrupted += 1
                    sequence = {}
                elif kind.startswith('supine slide start'):
                    n = int(match.group(2))
                    if not 1 <= n <= 5:
                        return f'The supine slide attempts fell outside 1..5: {prey} attempts={n}'
                    slides += 1
                    sequence = {'stage': 'slide', 'attempts': n, 'slide_at': int(match.group(1))}
                elif kind.startswith('supine struggle start'):
                    n, failed, ticks = int(match.group(3)), int(match.group(4)), int(match.group(5))
                    if sequence.get('stage') != 'slide' or n != sequence.get('attempts'):
                        return f'A supine struggle did not follow its own slide: {prey} attempts={n} {sequence}'
                    if int(match.group(1)) - sequence['slide_at'] != 28:
                        return f'The supine slide ran {int(match.group(1)) - sequence["slide_at"]} ticks before struggling, not its 28-tick clip: {prey}'
                    if failed != n - 1 or ticks != 20 * failed:
                        return f'A supine struggle logged failed={failed} ticks={ticks} for attempts={n} instead of {n - 1} failures of 20 ticks: {prey}'
                    sequence.update(stage='struggle', struggle_at=int(match.group(1)), struggle_ticks=ticks)
                elif kind.startswith('supine getup start'):
                    n, failed = int(match.group(6)), int(match.group(7))
                    tick = int(match.group(1))
                    if sequence.get('stage') == 'slide':
                        if sequence['attempts'] != 1 or n != 1 or failed != 0:
                            return f'A supine get-up skipped the failed struggles its attempts asked for: {prey} attempts={n} failed={failed}'
                        if tick - sequence['slide_at'] != 28:
                            return f'The one-attempt supine slide ran {tick - sequence["slide_at"]} ticks before getting up, not its 28-tick clip: {prey}'
                    elif sequence.get('stage') == 'struggle':
                        if n != sequence['attempts'] or failed != n - 1:
                            return f'A supine get-up did not follow its struggle count: {prey} attempts={n} failed={failed}'
                        if tick - sequence['struggle_at'] != sequence['struggle_ticks']:
                            return f'The supine struggle ran {tick - sequence["struggle_at"]} ticks, not the {sequence["struggle_ticks"]} its attempts asked for: {prey}'
                    else:
                        return f'A supine get-up started without its slide: {prey}'
                    sequence.update(stage='getup', getup_at=tick, attempts=n)
            if not slides:
                return f'The swatted prey never slid supine after its knock-tumble: {prey}'
            if not recovered and not interrupted:
                return f'The supine prey never finished getting up or was taken over mid-sequence: {prey} {settled}'
    return _each_lane_resolved_and_fed(window, pairs)


# The two prey differ on purpose so the stat-chosen get-up struggles read on camera (audit 12-15 #3). Reimu might is
# 1.0 (strength .333); a 1.5 swat off health 10 leaves .85 and off health 5 leaves .35, energy is the fraction at the knock.
# West prey: bold, rested, full health (timid 0, attached 0): hardiness .35*.333 + .35*.85 + .30*.99 = .71, expected
# struggles 4*(1-.71) = 1.16, draw +/-1 => 0..2 failures, N 1..3 (most often 2). East prey: weak (health 5), tired
# (energy 38), timid (boldness 25 -> .92) and clingy (attachment 85 -> 1): hardiness .35*.333 + .35*.35 + .30*.38 = .35,
# expected struggles 4*(1-.35) + .96 = 3.55, draw +/-1 => 3..4 failures, N 4..5. The bolder west prey also runs faster,
# so the two hunters by their own chase land their first swats on different ticks without any scripted sync.
_SWAT_PREY_STATS = {'west': dict(boldness=80, attachment=20, energy=100),
                    'east': dict(boldness=25, attachment=85, energy=38, extra='Health:5.0f')}
# The weather field around the 'pred' spot is 88x56 blocks and the west lane's knocked prey flees up to ~37 blocks south
# as it is tossed and chased; the lanes sit 30 blocks north of the default ones so the whole episode stays on the loaded
# field (and clear of the stone roof to the west), instead of a fleeing prey crossing into an un-ticked chunk.
_SWAT_LANES = (('west', 'flandre', -18, -9, -34), ('east', 'remilia', 18, 9, -26))
add('pred_tease_swat', 'weather', '戏弄猎物：翅膀拍打', '戏弄猎物：翅膀拍打',
    '左右各一只不太饿、很凶的捕食种，盯住一只慢爬的子油，贴地从它身侧掠过去，先张开双翼高高扬起右翼，掠过时一翅扫下，把子油拍得腾空翻倒，留下的是钝伤而不是咬痕；'
    '拍中后顺势拉高、兜一个大弯再扑。左边的子油胆大、满血，倒下后很快挣扎起来；右边的虚弱、犯困、胆小，要挣扎好几次。拍打比真咬轻，也可能失手拍死，死了当场吃掉。',
    '约 1–2 分钟', _move_lanes('pred_tease_swat', boldness=90, friendliness=20, self_control=20, nutrition=48,
                              prey_stats=_SWAT_PREY_STATS, lanes=_SWAT_LANES),
    env=DAY, spot='pred', vantage=(0, -8, -175, 8), protagonists=['west_prey', 'east_prey'], demo_ticks=520,
    # The weak east prey takes longer to struggle up (N 4..5), so the predator may bank around and press again before it
    # rises: stop a short tail after the east prey's knock-tumble settles (recovered, interrupted by the next pass, or killed).
    demo_stop=(rf'\[motor\] \S+ #\d+ uuid={_uuid_text("pred_tease_swat", "east_prey")} t=(\d+) '
               r'[^\n]*body tumble settled cause=predator_swat reason=(?:recovered|interrupted|death) ', 60),
    # World-axis side-front tracks on each prey: the pair flies in toward the lens, the sideways wing sweep and the
    # knock onto its back read side-on from the front as the hunter banks away.
    demo_tracks=(((0, (1.8, 0.95, 1.05), (-0.2, 0.35, -0.3)),),
                 ((0, (-1.8, 0.95, -1.05), (0.2, 0.35, 0.3)),)),
    reads=[(f'读{name}', f'yukkuri status {sel(f"{name}_pred")} raw') for name, *_ in _MOVE_LANES],
    smoke=dict(ticks=2500, expect=[r'\[meal\][^\n]* swallowed bodyFood'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               allow_fate=_allow_play_kill('pred_tease_swat'),
               verify=_verify_tease_swat))


def _verify_tease_pin(window):
    """PIN's own corner: bold and self-controlled (boldness=90, self_control=90)."""
    pairs = _lane_pairs('pred_tease_pin')
    for pred, prey in pairs:
        err = _first_choice_is(window, pred, 'PIN')
        if err:
            return err
        contact = re.search(_line('predator', pred, rf'pounce land target={prey} [^\n]* reason=contact '), window)
        if not contact:
            return f'The pin never landed on its own child: {pred}'
        if not re.search(_line('predator', pred, rf'pin (?:press prey=#\d+ uuid={prey}|released prey={prey}) '),
                         window[contact.end():]):
            return f'The ground pin never released the child it landed on: {pred}'
        holds = [m.start() for m in re.finditer(_line('action', prey, r'start id=pinned\b'), window)]
        releases = len(re.findall(_line('action', prey, r'end id=pinned\b'), window))
        unheld = len(holds) - releases
        if unheld < 0 or unheld > 1:
            return f'A finished pin left its child held ({len(holds)} holds, {releases} releases): {prey}'
        if unheld == 1:
            pin_ends = [m.start() for m in re.finditer(_line('action', pred, r'end id=pin\b'), window)]
            if pin_ends and pin_ends[-1] > holds[-1]:
                return f'A finished pin left its child held ({len(holds)} holds, {releases} releases): {prey}'
    if not re.search(r'\[threat\] \S+ #\d+ uuid=\S+ [^\n]* pin struggle predator=', window):
        return 'The pinned child never struggled in its own threat goal'
    return _each_lane_resolved_and_fed(window, pairs)


add('pred_tease_pin', 'weather', '戏弄猎物：扑倒按住', '戏弄猎物：扑倒按住',
    '左右各一只不太饿、很凶、很沉得住气的捕食种，盯住一只慢爬的子油。它落到猎物身后一把按住，猎物在地上挣扎求饶，过一会儿才松开再飞走，如此反复，玩够了才真的咬死吃掉；'
    '玩闹中也可能失手弄死。',
    '约 1–2 分钟', _move_lanes('pred_tease_pin', boldness=90, friendliness=50, self_control=90, nutrition=41),
    env=DAY, spot='pred', vantage=(0, -20, 5, 8), protagonists=['west_prey', 'east_prey'], demo_ticks=450,
    demo_stop=(r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* pin (?:press|released) ', 70), demo_offset=_PRED_DEMO_CAM,
    reads=[(f'读{name}', f'yukkuri status {sel(f"{name}_pred")} raw') for name, *_ in _MOVE_LANES],
    smoke=dict(ticks=2500, expect=[r'\[meal\][^\n]* swallowed bodyFood'],
               forbid=[r'\[body\][^\n]* invariant\b'],
               allow_fate=_allow_play_kill('pred_tease_pin'),
               verify=_verify_tease_pin))


def _verify_tease_drop(window, trace):
    """LIFT's own corner: as low a boldness as a hunter can be and still hunt (boldness=38), but curious
    (self_control=90)."""
    pairs = _lane_pairs('pred_tease_drop')

    frames = {}
    for raw in trace:
        row = json.loads(raw.split('[trace] ', 1)[1])
        if row['k'] == 'st':
            frames.setdefault(row['u'], {})[row['t']] = row['st']
    drops = []
    for pred, prey in pairs:
        err = _first_choice_is(window, pred, 'LIFT_DROP')
        if err:
            return err
        settled = re.search(_line('body', prey, r'death settled (?:into remains|without remains)'), window)
        escaped = re.search(_line('predator', pred, rf'pursuit ended; prey={prey} prey_alive=true '), window)
        if not settled and not escaped:
            return f'The child neither died nor ended its pursuit alive: {prey}'
        mounted = re.search(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+) [^\n]* lift mounted prey=#\d+ uuid={prey} '
                            rf'ground=([-\d.]+) height=([-\d.]+) hover=(\d+) lift_ticks=(\d+)', window)
        drop = re.search(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+) [^\n]* lift drop prey=#\d+ uuid={prey} '
                         rf'at=\(([-\d.]+),([-\d.]+),([-\d.]+)\) clip=predator_tease_drop release=(\d+) height=([-\d.]+)', window)
        if not mounted or not drop:
            continue
        mount_tick, drop_tick = int(mounted[1]), int(drop[1])
        if mount_tick >= drop_tick:
            return f'The drop came before the lift mount: {prey}'
        if not 10 <= int(mounted[4]) <= 18 or int(mounted[5]) <= 0:
            return f'The lift mount had no real hover or lift path: {prey}'
        hover = [m for m in re.finditer(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+) [^\n]* lift hover prey={prey} '
                                        rf'height=([-\d.]+) ground=([-\d.]+) ticks=(\d+)', window)
                 if mount_tick < int(m[1]) < drop_tick]
        if not hover:
            return f'The prey was dropped without its taunting hover: {prey}'
        if not 10 <= int(hover[-1][4]) <= 18:
            return f'The lift hover was {hover[-1][4]} ticks, outside its 10..18 band: {prey}'
        if int(drop[5]) <= 0:
            return f'The drop played without a release marker: {prey}'
        height = float(drop[6])
        if not 3.1 <= height <= 4.3:
            return f'The drop height {height} is outside the hold band: {prey}'
        at = (float(drop[2]), float(drop[3]), float(drop[4]))
        hold = frames.get(prey, {})
        before, after = hold.get(drop_tick - 1), hold.get(drop_tick)
        if not before or before['veh'] != pred:
            return f'The trace does not show the child in the mouth just before the drop: {prey}'
        if not after or after['veh'] is not None:
            return f'The drop left the child mounted: {prey}'
        if math.dist(after['p'], at) > .5:
            return f'The child was not let go at its true position: {prey}'
        landed = next((t for t in sorted(hold) if t > drop_tick and hold[t].get('g')), None)
        if landed is None or landed > drop_tick + 40:
            return f'The dropped child never landed: {prey}'
        fall = at[1] - hold[landed]['p'][1]
        if not 2.6 <= fall <= 4.7:
            return f'The child fell {fall:.2f} blocks, not from the hold height: {prey}'
        # The fall must now be a real injury (user 12-07: "摔下去也应该有摔伤吧我也没看到"), not a no-op below the
        # safe-fall line; a separate death (allow_fate below) is a possible, not a required, outcome.
        if not settled and not re.search(_line('body', prey, r'accepted damage cause=fall health=[\d.]+ -> [\d.]+ loss=([\d.]+)'),
                                          window[drop.end():]):
            return f'The drop never caused a real fall injury: {prey}'
        # The landing fright is the bolt itself; a weak crawler may still cover little ground, so the choice to flee is
        # read from the threat goal, and the trace only has to show it really left the drop spot.
        if not settled and not re.search(_line('threat', prey, rf'flight away [^\n]* danger={pred} '), window[drop.end():]):
            return f'The dropped child never bolted from its landing: {prey}'
        if not settled and not any(math.dist(hold[t]['p'], hold[landed]['p']) > .2 for t in hold if landed < t <= landed + 60):
            return f'The dropped child did not leave where it landed: {prey}'
        drops.append((drop_tick, pred, prey))
    if not drops:
        return 'No playful lift-and-drop happened'
    for pred, prey in pairs:
        ended = [int(m[1]) for m in re.finditer(rf'\[predator\] \S+ #\d+ uuid={pred} t=(\d+) [^\n]* play ended reason=\S+', window)]
        if ended and any(t > max(ended) and frame['veh'] == pred for t, frame in frames.get(prey, {}).items()):
            return f'A child stayed in the mouth after play ended: {prey}'
    if not re.search(r'\[meal\] \S+ #\d+ uuid=\S+ [^\n]* swallowed bodyFood', window):
        return 'No hunter ate its kill'
    return None


add('pred_tease_drop', 'weather', '戏弄猎物：叼起摔下', '戏弄猎物：叼起摔下',
    '左右各一只不太饿、胆小但好奇的捕食种，盯住一只慢爬的子油。它叼起子油升到三格多高，悬停一会儿抖一抖，再松口让它摔回地上，子油爬起来惊慌逃开；摔伤是真的，如此反复，玩够了才真的咬死吃掉；'
    '玩闹中也可能失手弄死。',
    '约 1–2 分钟', _move_lanes('pred_tease_drop', boldness=38, friendliness=20, self_control=90, nutrition=27),
    env=DAY, spot='pred', vantage=(0, -20, 5, 8), protagonists=['west_prey', 'east_prey'], demo_ticks=450,
    demo_stop=(r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* lift drop ', 80), demo_offset=_PRED_DEMO_CAM,
    reads=[(f'读{name}', f'yukkuri status {sel(f"{name}_pred")} raw') for name, *_ in _MOVE_LANES],
    smoke=dict(ticks=2500, expect=[r'\[predator\][^\n]* lift drop prey=#\d+ uuid=\S+ [^\n]* clip=predator_tease_drop release=\d+ height='],
               forbid=[r'\[body\][^\n]* invariant\b'], verify_trace=True, verify=_verify_tease_drop,
               allow_fate=_allow_play_kill('pred_tease_drop')))


def _tree_family(sid, height, feeding):
    mother, father = uid(sid, 'mother'), uid(sid, 'father')
    young_kin = kin_of(Mother=mother, Father=father)
    # A real platform under all four aerie cells (the old 1x1 footprint only needed the x=0,z=0 corner): the fledging
    # branch clears a flight hole above it first, nest placement below overwrites the platform's own footprint after.
    shelf = ([box(-1, height, -1, 2, height + 1, 2, 'minecraft:air', 'replace minecraft:oak_leaves'),
              box(-1, height + 2, -1, 2, height + 2, 2, 'minecraft:oak_leaves[persistent=true]', 'keep'),
              box(-1, height - 1, -1, 2, height - 1, 2, 'minecraft:oak_log')] if feeding else
             [box(-1, height, -1, 1, height + 1, 1, 'minecraft:air'),
              box(-1, height - 1, -1, 2, height - 1, 2, 'minecraft:oak_log[axis=x]')])
    actors = [*shelf, *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=height),
              yk('remilia', 4 if feeding else -1, 4 if feeding else 0, 'mother', dy=0 if feeding else height,
                 nutrition=98, energy=98, yaw=-90, uuid=mother, lead=feeding,
                 friendliness=90, attachment=90, kin=kin_of(Partner=father), also=('canopy_parent',))]
    if feeding:
        actors.append(yk('flandre', -2, 0, 'father', dy=height, uuid=father, kin=kin_of(Partner=mother), also=('canopy_parent',)))
    else:
        actors.append(f'yukkuri scenario home {sel("mother")} ~ ~{height} ~')
    x, z = BY_ID['grove'].spots['spawn']
    pad = (x << 38) | ((z & 0x3ffffff) << 12) | (FEET + height)
    resident = f'@e[tag=scn_canopy_parent,distance=..48,limit=1,nbt={{YukkuriLife:{{NaturalHome:0b,HomeDimension:"minecraft:overworld",HomePos:{pad}L}}}}]'
    young = []
    # Offsets are relative to the aerie's own centre (its shared corner, one block in from the nest origin at 0,0),
    # so the +.5 below realigns the same lateral spread that used to sit on the old 1x1 pad's single-cell centre.
    for name, offset, boldness in [('bold', -.22, 85), ('timid', .22, 25)]:
        child = yk('remilia', .5 + offset, .5 + (-.22 if feeding else .12), name, dy=height + 3.0 / 16,
                   stage='baby' if feeding else 'child', share=0 if feeding else .44,
                   uuid=uid(sid, name), kin=young_kin, boldness=boldness, nutrition=24 if feeding else 92,
                   childhood=None if feeding else 'WingPractice:0.45d',
                   # The fledging scene is about the children taking off: the bold one leads, never the mother.
                   lead=not feeding and name == 'bold')
        young.append(Retry(child, resident, first=5, tries=16 if feeding else 1))
    return actors, young


_feeding_parents, _feeding_young = _tree_family('pred_nest_feeding', 6, True)
_fledge_parent, _fledge_young = _tree_family('pred_fledging', 7, False)


def _verify_feeding_home(window):
    x, z = BY_ID['grove'].spots['spawn']
    pad = re.escape(f'BlockPos{{x={x}, y={FEET + 6}, z={z}}}')
    for role in ('mother', 'father', 'bold', 'timid'):
        actor = _uuid_text('pred_nest_feeding', role)
        if not re.search(rf'\[home\] [^\n]*uuid={actor} [^\n]* assigned kind=care [^\n]* home=[^\n]*{pad}', window):
            return f'{role} did not acquire the family canopy home'


add('pred_nest_feeding', 'grove', '育雏：叼小猎物回巢', '亲油叼小猎物回枝巢，赤油在巢里吃糜',
    '抬头看枝巢上的两只赤油，树下有一具幼小的遗体。看亲油在哪里叼起猎物、从哪边落到枝上、放下后怎样嚼成糜对嘴喂食',
    '约一至两分钟', [*_feeding_parents,
                   remains(4.41, 4, 'small_prey', age='juvenile', scale=.4, dimensions=(.30, .138), food=3, capacity=3),
                   yk('reimu', 9, 6, 'forager', stage='child', uuid=uid('pred_nest_feeding', 'forager'), childhood=CHILDHOOD_CRAWLING_READY)],
    spot='spawn', vantage=(10, 14, 155, -4), env={'time': 'dawn'},
    late=[*_feeding_young, Retry(f'execute if entity {sel("bold")} run ' + set_status('mother', 'needs.nutrition', 65), sel('timid'), first=6)],
    reads=[('读亲油口中猎物', f'yukkuri status {sel("mother")} raw'), ('读赤油进食', f'yukkuri status {sel("bold")} raw')],
    smoke=dict(ticks=2100, forbid=[], expect=[r'prey lifted remains=', r'prey carried to nest child=', r'feed portion from prey ',
                                  r'feed mash prepared child=', r'feed handed to meal child=',
                                  r'\[meal\] remilia [^\n]* swallowed item=[^\n]*prepared=true'],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_nest_feeding", "forager")} ', match=r'cause=(?:mob\b|generic internal=leak)',
                                why='a hungry canopy parent may hunt the nearby child prey while provisioning the nest')],
               verify=_verify_feeding_home))

add('pred_fledging', 'grove', '雏鸟学飞：扑翅、跳枝、首飞', '枝巢里的两只子油试着起飞',
    '七格高的巢垫上，两只子油都练过几次扑翅。看大胆的一只何时离枝、胆小的一只还要练多久；失足掉下去时，看亲油会不会飞到树下守护',
    '约一至两分钟', _fledge_parent, late=_fledge_young, protagonists=['bold', 'timid'],
    spot='spawn', vantage=(7, 8, 145, 2), env={'time': 'dawn'},
    reads=[('读大胆子油', f'yukkuri status {sel("bold")} raw'), ('读胆小子油', f'yukkuri status {sel("timid")} raw')],
    smoke=dict(ticks=2000, forbid=[], expect=[r'fledge flap progress=', r'fledge hop progress=',
               r'first flight circuit waypoints=', r'first flight leg=',
               r'first flight outcome=(?:landed|falling|fluttered)',
               rf'uuid={_uuid_text("pred_fledging","bold")} [^\n]*first flight outcome=(?:landed|falling|fluttered)',
               rf'uuid={_uuid_text("pred_fledging","timid")} [^\n]*first flight outcome=(?:landed|falling)'],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_fledging", slot)} ', match=r'cause=fall\b',
                                why='a real fledgling fall from the branch') for slot in ('bold', 'timid')]))

def _birth_tree(sid, height=7):
    """Her canopy pad on a branch platform, Remilia on the platform beside it and Flandre below."""
    mother, father = uid(sid, 'mother'), uid(sid, 'father')
    # Five logs wide: her body at term is wider than one block and needs a branch that holds it whole.
    shelf = [box(-2, height, -2, 2, height + 1, 2, 'minecraft:air'), box(-2, height - 1, -2, 2, height - 1, 2, 'minecraft:oak_log[axis=x]')]
    return [*shelf, *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=height),
            yk('remilia', -1.2, 0, 'mother', dy=height, yaw=-90, uuid=mother, lead=True, kin=kin_of(Partner=father), **pair_ready()),
            yk('flandre', -3, 3, 'father', yaw=-90, uuid=father, kin=kin_of(Partner=mother), **pair_ready())]


def _birth_commands(height=7):
    # In the summon tick, before either predator has begun a patrol or perch (their activity ends courtship readiness).
    return [f'yukkuri scenario bond {sel("mother")} {sel("father")}',
            f'yukkuri scenario home {sel("mother")} ~ ~{height} ~',
            f'yukkuri scenario birth {sel("mother")} {sel("father")} natural']


def _verify_predator_birth(window):
    mother = _uuid_text('pred_birth', 'mother')
    conceived = re.findall(rf'\[family\] remilia [^\n]* uuid={mother} [^\n]* conceived brood=(\S+) father=\S+ kind=(\w+) children=(\d+)', window)
    if len(conceived) != 1 or conceived[0][1] != 'LIVE' or conceived[0][2] not in ('1', '2'):
        return f'Expected one LIVE conception of 1 or 2 young, got {conceived}'
    brood, count = conceived[0][0], int(conceived[0][2])
    born = re.findall(rf'born brood={brood} index=(\d+) kind=LIVE mother={mother}', window)
    if len(born) != count:
        return f'Expected {count} live births from the brood, got {born}'
    landed = re.findall(rf'birth landed brood={brood} [^\n]*outcome=(\w+)', window)
    if len(landed) != count or 'UNKNOWN' in landed:
        return f'Every newborn must come down with a recorded landing, got {landed}'
    if any(outcome != 'CUSHION' for outcome in landed):
        return f'The mother now labours at the aerie centre; every newborn should land outcome=CUSHION (no fall damage), got {landed}'
    if not re.search(rf'\[family\] remilia [^\n]* uuid={mother} [^\n]* delivery complete brood={brood}\b', window):
        return 'The mother never finished her delivery'
    return None


add('pred_birth', 'grove', '捕食种在树冠上胎生', '蕾米莉亚在枝巢旁生下一到两只赤油',
    '七格高的枝巢，蕾米莉亚怀着孕站在巢旁的枝台上、芙兰在树下。看她足月后生下一到两只赤油（脚下放不稳孩子时飞到附近干燥的空地上生）',
    '约一至两分钟', _birth_tree('pred_birth'), at_spawn=_birth_commands(),
    spot='spawn', vantage=(7, 8, 145, 2), env={'time': 'dawn'},
    reads=[('读母油产程', f'yukkuri status {sel("mother")} raw')],
    smoke=dict(ticks=3200, forbid=[r'kind=STEM', r'stem sprouted', r'\[family\][^\n]* birth lost aim', r'\[family\][^\n]* cancelled brood'],
               expect=[r'\[family\][^\n]* delivery labor started [^\n]*kind=LIVE', r'\[family\][^\n]* birth landed '],
               verify=_verify_predator_birth, readout=[f'yukkuri status {sel("mother")} raw']))

add('pred_fall_tend', 'grove', '落地的雏鸟：亲油飞下照料并叼回巢', '树下的赤油被亲油飞来照料并叼回巢',
    '七格高的枝巢上蕾米莉亚守着巢，一只还不会飞的赤油从枝上失足摔下来；树枝挡住了她的视线，她是听见哭叫才发觉的。看她飞下树、落在孩子身旁安抚舔伤，等它平静后叼起它飞回枝巢，稳稳放下',
    '约一分钟', [box(-1, 7, -1, 1, 8, 1, 'minecraft:air'), box(-2, 7, 1, 0, 10, 3, 'minecraft:air'),  # the south side stays open for her take-off
                 box(-1, 6, 0, 1, 6, 0, 'minecraft:oak_log[axis=x]'),
                 *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=7),
                 yk('remilia', -1, 0, 'mother', dy=7, nutrition=98, energy=98, yaw=-90, uuid=uid('pred_fall_tend', 'mother'), lead=True,
                    friendliness=90, attachment=90, kin=kin_of(Partner=uid('pred_fall_tend', 'father'))),
                 f'yukkuri scenario home {sel("mother")} ~ ~7 ~',
                 yk('remilia', 2, 1, 'fallen', dy=6, stage='child', share=.44, nutrition=70, uuid=uid('pred_fall_tend', 'fallen'),
                    kin=kin_of(Mother=uid('pred_fall_tend', 'mother'), Father=uid('pred_fall_tend', 'father')),
                    childhood='WingPractice:0.1d')],
    spot='spawn', vantage=(7, 8, 145, 2), env={'time': 'dawn'},
    reads=[('读亲油', f'yukkuri status {sel("mother")} raw'), ('读落地赤油', f'yukkuri status {sel("fallen")} raw')],
    smoke=dict(ticks=1500, forbid=[r'\[family\][^\n]* carry put down forced\b'],
               expect=[rf'\[threat\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "fallen")} [^\n]* struck stance=STAY cause=fall',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* fallen young perceived; going child={_uuid_text("pred_fall_tend", "fallen")}',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* landed beside grounded young child={_uuid_text("pred_fall_tend", "fallen")}\b',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* tending done child={_uuid_text("pred_fall_tend", "fallen")}\b',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* carry young lift started child={_uuid_text("pred_fall_tend", "fallen")}\b',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* carry young takeoff child={_uuid_text("pred_fall_tend", "fallen")}\b',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* carry young landed at nest child={_uuid_text("pred_fall_tend", "fallen")}\b',
                       rf'\[predator\] remilia [^\n]* uuid={_uuid_text("pred_fall_tend", "mother")} [^\n]* carry young delivered child={_uuid_text("pred_fall_tend", "fallen")} [^\n]* occupancy=INSIDE_SUPPORTED\b']))


def _family_night_uuid(role):
    return _uuid_text('pred_family_night', role)


def _verify_family_night(window):
    roles = ('mother', 'father', 'young_a', 'young_b')
    for role in roles:
        u = _family_night_uuid(role)
        if not re.search(rf'\[home\][^\n]* uuid={u} [^\n]* assigned kind=care', window):
            return f'{role} never claimed the shared aerie as its home'
        if re.search(rf'\[home\][^\n]* uuid={u} [^\n]* (?:nest_no_body_space|nest no longer fits)\b', window):
            return f'{role} was refused the aerie it should fit in'
        if re.search(rf'\[sleep\][^\n]* uuid={u} [^\n]* begin source=life occupancy=(?!INSIDE_SUPPORTED|PARTIAL)', window):
            return f'{role} slept beside the aerie it should fit in'
        if not re.search(rf'\[home\][^\n]* uuid={u} [^\n]* aerie rain check isRainingAt=false rainOnBody=false', window):
            return f'{role} was not confirmed dry (isRainingAt=false rainOnBody=false) once the rain started'
        if re.search(rf'\[sleep\][^\n]* uuid={u} [^\n]* woken by danger reason=environment', window):
            return f'{role} was woken by the rain it should be sheltered from'
    # User 12-08: the two parents' faces meet at an obtuse angle with the young between them, not face to face (180) and not
    # side by side (0). Wider than a right angle is what the eye calls obtuse; seats a little off their places (108 degrees) still show it.
    yaws = {}
    for role in ('mother', 'father'):
        found = re.findall(rf'\[home\][^\n]* uuid={_family_night_uuid(role)} [^\n]* aerie sleep facing seat=\([^)]*\) yaw=(-?[\d.]+)', window)
        if found:
            yaws[role] = float(found[-1])
    if len(yaws) == 2:
        between = abs((yaws['mother'] - yaws['father'] + 180) % 360 - 180)
        if not 90 < between <= 160:
            return f'The parents sleep {between:.1f} degrees apart; they should lie at an obtuse angle (over 90, up to 160) around the young'
    return None


add('pred_family_night', 'grove', '傍晚转雨：全家分头飞回，共眠巢中', '傍晚转雨：母/父从枝头与树下飞回，与巢内两只赤油各自安顿共眠',
    '橡树上的大巢里已有两只赤油；傍晚转雨，母亲从邻枝、父亲从树下分头飞回，各自找到自己的睡位，四只一起睡下，谁都没被雨惊醒',
    '约 1 分钟（傍晚渐暗转雨）', [
        # Headroom and side room first (the grove's natural terrain is not pre-cleared): adults and their hats need real space
        # above and around the four cells, or BedContainer.spaceFits turns them away.
        box(-2, 6, -2, 3, 10, 3, 'minecraft:air'),
        *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=6),
        box(-3, 6, -1, -3, 8, 1, 'minecraft:air'),
        box(-3, 5, -1, -3, 5, 1, 'minecraft:oak_leaves[persistent=true]', 'keep'),
        block(-3, 5, 0, 'minecraft:oak_log[axis=x]'),  # the branch mother perches on before flying home
        yk('remilia', -3, 0, 'mother', dy=6, yaw=90, nutrition=95, energy=50, boldness=55, lead=True,
           uuid=uid('pred_family_night', 'mother'), friendliness=90, attachment=90,
           kin=kin_of(Partner=uid('pred_family_night', 'father'))),
        yk('flandre', 3, 2, 'father', dy=0, yaw=-135, nutrition=95, energy=50, boldness=55,
           uuid=uid('pred_family_night', 'father'), kin=kin_of(Partner=uid('pred_family_night', 'mother'))),
        # The young are already resting in the aerie (0.40-width red share=0, docs/features), offset from its true centre
        # (the shared corner, one block in from the nest origin) the same way _tree_family spreads them.
        yk('remilia', .5 - .22, .5 - .22, 'young_a', dy=6 + 3.0 / 16, stage='baby', share=0, nutrition=70, energy=75,
           uuid=uid('pred_family_night', 'young_a'),
           kin=kin_of(Mother=uid('pred_family_night', 'mother'), Father=uid('pred_family_night', 'father'))),
        yk('remilia', .5 + .22, .5 + .22, 'young_b', dy=6 + 3.0 / 16, stage='baby', share=0, nutrition=70, energy=75,
           uuid=uid('pred_family_night', 'young_b'),
           kin=kin_of(Mother=uid('pred_family_night', 'mother'), Father=uid('pred_family_night', 'father'))),
    ],
    # Claim order (the young settle first, then mother, then father): any order now fits (NestLayoutTest's
    # motherFatherAndTwoRedYoungFitInEveryArrivalOrder), this one just matches how the family actually flies home.
    at_spawn=[f'yukkuri scenario home {sel(n)} ~0 ~6 ~0' for n in ('young_a', 'young_b', 'mother', 'father')],
    late=[Retry('weather rain 1000000', sel('mother'), tries=1, first=1000)],
    env={'time': 'dusk'}, spot='spawn', vantage=(7, 8, 150, 4),
    reads=[('读母亲', f'yukkuri status {sel("mother")} raw'), ('读父亲', f'yukkuri status {sel("father")} raw')],
    smoke=dict(ticks=2600,
               expect=[rf'\[home\][^\n]* uuid={_family_night_uuid(role)} [^\n]* assigned kind=care' for role in ('mother', 'father', 'young_a', 'young_b')]
                      + [rf'\[home\][^\n]* uuid={_family_night_uuid(role)} [^\n]* aerie sleep facing seat=' for role in ('mother', 'father', 'young_a', 'young_b')],
               forbid=[r'\[sleep\][^\n]* woken by danger reason=environment'],
               verify=_verify_family_night))

_territory = 'pred_tree_territory'
_territory_resident = _uuid_text(_territory, 'resident')
_territory_intruder = _uuid_text(_territory, 'intruder')
_grove_pad = [
    *large_nest(0, 0, 'mcyukkuri:predator_nest', dy=8),
    block(0, 7, -1, 'minecraft:oak_log[axis=z]'),
    # Widened to z=0..1: the old 1x1 footprint only needed its single z=0 corner supported.
    box(-1, 7, 0, 4, 7, 1, 'minecraft:oak_log[axis=x]'),
    box(-1, 9, -1, 0, 9, 0, 'minecraft:oak_leaves[persistent=true]'),
    block(0, 8, -1, 'minecraft:air'),
    # The south flight corridor starts past the aerie's own z=1 row now, so clearing it never strips the nest's support.
    box(0, 4, 2, 0, 9, 4, 'minecraft:air', 'replace minecraft:oak_leaves'),
]
_grove_xz = r'BlockPos\{x=(-?\d+), y=-?\d+, z=(-?\d+)\}'


def _territory_sweeps_clear(states, sizes, start, end):
    # Sweep the two body boxes together using their relative motion between dense trace samples.
    for tick in range(start, end):
        r0, r1 = states[_territory_resident][tick]['p'], states[_territory_resident][tick + 1]['p']
        i0, i1 = states[_territory_intruder][tick]['p'], states[_territory_intruder][tick + 1]['p']
        rw, rh, rd = sizes[_territory_resident]
        iw, ih, id_ = sizes[_territory_intruder]
        limits = ((-(rw+iw)/2, (rw+iw)/2), (-ih, rh), (-(rd+id_)/2, (rd+id_)/2))
        first, last = 0, 1
        for a, b, c, d, (lo, hi) in zip(r0, r1, i0, i1, limits):
            origin, step = c - a, (d - c) - (b - a)
            if step:
                enter, leave = sorted(((lo - origin) / step, (hi - origin) / step))
                first, last = max(first, enter), min(last, leave)
            elif not lo < origin < hi:
                break
        else:
            if first < last:
                return False
    return True


def _verify_territory(window, trace):
    resident, intruder = _territory_resident, _territory_intruder
    log = rf'\[predator\] remilia #\d+ uuid={resident} t=(\d+) [^\n]*?'
    warn = re.search(log + rf' territory screech target={intruder}\b', window)
    pull = re.search(log + rf' territory pull-up target={intruder} feet=\([^,]+, ([^,]+), [^)]+\) target_top=(\S+)', window)
    departure = re.search(rf'\[predator\] flandre #\d+ uuid={intruder} t=(\d+) [^\n]*? intruder left pad={_grove_xz}', window)
    if not warn or not pull or not departure or not warn.start() < pull.start() < departure.start():
        return 'Remilia must screech, pull up above Flandre, and send her out of the territory in that order'
    if float(pull[2]) - float(pull[3]) < 1.5:
        return 'The threat pass pulled up less than 1.5 blocks over Flandre'
    start, end = int(warn[1]), int(pull[1])
    left, pad_x, pad_z = map(int, departure.groups())

    def inside_pad(x, z):
        return math.hypot(x-pad_x-.5, z-pad_z-.5) <= 10

    states = {resident: {}, intruder: {}}
    sizes = {}
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] != 'st' or row['u'] not in states:
            continue
        if row['u'] == intruder and row['t'] >= left:
            x, _, z = row['st']['p']
            if inside_pad(x, z):
                return 'Flandre returned to the foreign territory after leaving'
        if start <= row['t'] <= end:
            states[row['u']][row['t']] = row['st']
    for match in re.finditer(r'MCYGEOMETRY (\{[^\n]+\})', window):
        row = json.loads(match[1])
        if row['uuid'] in states and row['uuid'] not in sizes:
            sizes[row['uuid']] = tuple(row['box'][i + 3] - row['box'][i] for i in range(3))
    if any(who not in sizes or set(samples) != set(range(start, end + 1)) for who, samples in states.items()):
        return 'Missing dense trace or body dimensions for the warning and flight sweeps'
    first = states[resident][start]
    if first['face'] != 'angry_stare' or first['animation'] != 'predator_flap':
        return 'Remilia must show the angry stare (no puffed cheeks) and flap her wings during the screech'
    if not _territory_sweeps_clear(states, sizes, start, end):
        return 'The warned body intersected Remilia’s takeoff or approach sweep'
    roof = None
    settled = False
    address = (rf'\[home\] flandre #\d+ uuid={intruder} [^\n]*? (?:assigned kind=roof [^\n]*?'
               r'BlockPos\{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}|released home=|assigned kind=\w+)')
    for match in re.finditer(address + r'|MCYGEOMETRY (\{[^\n]+\})', window):
        if match[4] is None:
            roof = tuple(map(int, match.groups()[:3])) if match[1] is not None else None
            continue
        if match.start() < departure.end():
            continue
        row = json.loads(match[4])
        if row['uuid'] == intruder:
            x, y, z, x2, _, z2 = row['box']
            feet = ((x+x2)/2, y, (z+z2)/2)
            if inside_pad(feet[0], feet[2]):
                return 'Flandre returned to the foreign territory after leaving'
            if row['supported'] and tuple(map(math.floor, feet)) == roof:
                settled = True
    if not settled:
        return 'Flandre must reach her claimed alternative roof on supported feet'


add(_territory, 'grove', '领地：尖叫驱赶闯入的捕食种', '领地：尖叫驱赶闯入的捕食种',
    '看蕾米莉亚张翅尖叫，在芙兰上方拉起。芙兰飞出巢树，到领地外另一片叶檐下歇息',
    '约半分钟', [
        *_grove_pad,
        box(4, 7, 1, 4, 7, 3, 'minecraft:oak_log[axis=z]'),
        block(4, 12, 3, 'minecraft:oak_leaves[persistent=true]'),
        box(13, 3, 4, 15, 3, 6, 'minecraft:oak_leaves[persistent=true]'),
        yk_on_nest('remilia', 0, 0, 'territory_resident', aerie=True, dy=8, lead=True, nutrition=100, energy=34,
                   boldness=65, uuid=uid(_territory, 'resident')),
        f'yukkuri scenario home {sel("territory_resident")} ~ ~8 ~',
    ],
    late=[Retry(yk('flandre', 4, 3, 'territory_intruder', dy=8, nutrition=100, energy=32,
                   boldness=25, uuid=uid(_territory, 'intruder')), sel('territory_resident'), first=1, tries=1)],
    spot='spawn', vantage=(6, 8, 145, -25), env={'time': 'dawn'},
    reads=[('读巢主', f'yukkuri status {sel("territory_resident")} raw'),
           ('读闯入者', f'yukkuri status {sel("territory_intruder")} raw')],
    smoke=dict(ticks=800, expect=[], forbid=[r'\[predator\] [^\n]* (?:combat strike|prey bite) '],
               verify=_verify_territory, verify_trace=True),
    capture=dict(shots=(60, 90, 120, 160, 240, 400), sequences=((55, 400, 5),),
                 views={'shelf': dict(position=(5, 10.5, 7), look_at=(1.5, 8.4, 1.5))}))

_pad_cleanup = 'pred_pad_cleanup'


def _verify_pad_cleanup(window):
    resident = _uuid_text(_pad_cleanup, 'resident')
    pushed = re.search(rf'\[predator\] remilia #\d+ uuid={resident} [^\n]*?'
                       r'leftovers pushed off pad=[^\n]*? remains=(\S+)', window)
    if pushed:
        for match in re.finditer(r'MCYGEOMETRY (\{[^\n]+\})', window[pushed.end():]):
            row = json.loads(match[1])
            if (row['uuid'] == pushed[1] and 'scn_pad_leftovers' in row['tags']
                    and row['supported'] and row['box'][1] == FEET):
                return
    return 'Remilia must push the staged remains and the same body must land on supported ground below the nest'


add(_pad_cleanup, 'grove', '清理枝巢：把空遗体推下树', '清理枝巢：把空遗体推下树',
    '看蕾米莉亚从枝上绕到空遗体后面，把同一具遗体推出巢垫，遗体落到树下地面',
    '约半分钟', [
        *_grove_pad,
        box(1, 4, 2, 1, 9, 4, 'minecraft:air', 'replace minecraft:oak_leaves'),
        remains(1, .9, 'pad_leftovers', dy=8 + 3.0 / 16, food=0, scale=.4, dimensions=(.30, .138)),
        yk('remilia', 1, 0, 'pad_cleaner', dy=8 + 3.0 / 16, lead=True, nutrition=100, energy=100,
           uuid=uid(_pad_cleanup, 'resident')),
        f'yukkuri scenario home {sel("pad_cleaner")} ~ ~8 ~',
    ],
    spot='spawn', vantage=(6, 8, 145, -25), env={'time': 'dawn'},
    reads=[('读巢主', f'yukkuri status {sel("pad_cleaner")} raw')],
    smoke=dict(ticks=650, expect=[], forbid=[], verify=_verify_pad_cleanup))

_grove_forage = 'pred_forage_avoidance'
_grove_forage_x, _grove_forage_z = BY_ID['grove'].spots['spawn']
_grove_forage_den, _ = den(_grove_forage_x + 12, _grove_forage_z + 18, half=1, length=4)
_grove_unsafe, _grove_safe = (8, 14), (5, 17)
_grove_forager, _grove_mate = (uid(_grove_forage, slot) for slot in ('forager', 'mate'))


def _verify_grove_forage(window):
    family = '|'.join(_uuid_text(_grove_forage, slot) for slot in ('forager', 'mate'))
    predator = _uuid_text(_grove_forage, 'predator')
    seen = re.search(rf'\[settlement\] \w+ #\d+ uuid=(?:{family}) [^\n]*? predator sighted predator={predator} site={_grove_xz}', window)
    if not seen:
        return 'The family must see the staged predator and record the real sighting before choosing grass'
    unsafe = (_grove_forage_x + _grove_unsafe[0], _grove_forage_z + _grove_unsafe[1])
    safe = (_grove_forage_x + _grove_safe[0], _grove_forage_z + _grove_safe[1])
    sighting = tuple(map(int, seen.groups()))
    if math.dist(sighting, unsafe) > 10 or math.dist(sighting, safe) <= 10:
        return 'The two staged tufts must fall on opposite sides of the real sighting’s threat zone'
    skipped = set()
    gathered = False
    actor = rf'\[(?:forage|habitat)\] \w+ #\d+ uuid=({family}) [^\n]*?'
    for match in re.finditer(actor + rf'(?:forage skipped reason=threat_zone site={_grove_xz} sighting={_grove_xz}|'
                             rf'gathered item=minecraft:short_grass count=\d+ source={_grove_xz})', window[seen.end():]):
        who, ux, uz, sx, sz, gx, gz = match.groups()
        if sx is not None:
            if (int(ux), int(uz)) == unsafe and (int(sx), int(sz)) == sighting:
                skipped.add(who)
        elif (int(gx), int(gz)) == unsafe:
            return 'A family member harvested the threatened tuft after the sighting'
        elif who in skipped and (int(gx), int(gz)) == safe:
            gathered = True
    if not gathered:
        return 'The same family member must skip the threatened tuft and harvest the staged safe one'


add(_grove_forage, 'grove', '林间采草：绕开目击捕食种的地方', '林间采草：绕开目击捕食种的地方',
    '一家看见高枝上的蕾米莉亚后，觅食或采寝草时绕过靠近目击处的一簇草，采走安全处的一簇',
    '约半分钟', [
        *_grove_forage_den,
        box(0, 0, 3, 21, 0, 23, 'minecraft:air', 'replace minecraft:short_grass'),
        box(8, 0, 5, 8, 7, 5, 'minecraft:oak_log'),
        # A real fork under all four aerie cells. The aerie reaches north of the trunk (cells z 4..5), so the predator stands on
        # its south rim facing the family, where the old 1x1 pad had her: a body further in is hidden from the ground below by
        # the platform itself (its 3u slab cuts the eye line), the way a bird sitting deep in a big nest is.
        box(8, 7, 4, 9, 7, 5, 'minecraft:oak_log'),
        *large_nest(8, 4, 'mcyukkuri:predator_nest', dy=8),
        block(7, 7, 5, 'minecraft:oak_log[axis=x]'),
        box(7, 9, 4, 8, 9, 5, 'minecraft:oak_leaves[persistent=true]'),
        yk('remilia', 8, 5.33, 'grass_predator', dy=8 + 3.0 / 16, yaw=0, nutrition=100, energy=34, uuid=uid(_grove_forage, 'predator')),
        f'yukkuri scenario home {sel("grass_predator")} ~8 ~8 ~4',
        yk('reimu', 8, 13, 'grass_forager', yaw=180, nutrition=35, lead=True, uuid=_grove_forager,
           kin=kin_of(Partner=_grove_mate), also=('grass_family',)),
        yk('marisa', 8, 15, 'grass_mate', yaw=180, nutrition=78, uuid=_grove_mate,
           kin=kin_of(Partner=_grove_forager), also=('grass_family',)),
        # The community is centred where the command runs: at the family's own den, or "home" would pull them there from everywhere.
        f'execute positioned ~12 ~ ~17 run yukkuri scenario community {sel("grass_mate")} {sel_all("grass_family")}',
        *[f'yukkuri scenario home {sel(name)} ~12 ~ ~17' for name in ('grass_forager', 'grass_mate')],
    ],
    # The family samples sightings every 100 ticks; the late function starts at tick 40.
    late=[Retry(block(x, 0, z, 'minecraft:short_grass'), sel('grass_forager'), first=161, tries=1)
          for x, z in (_grove_unsafe, _grove_safe)],
    spot='spawn', vantage=(2, 20, -152, 0), env={'time': 'dawn'},
    reads=[('读灵梦', f'yukkuri status {sel("grass_forager")} raw'),
           ('读魔理沙', f'yukkuri status {sel("grass_mate")} raw')],
    smoke=dict(ticks=700, expect=[], forbid=[], verify=_verify_grove_forage))

add('pred_noon_shade', 'grove', '正午歇息，黄昏出猎', '正午歇息，黄昏出猎',
    '正午树下已有子油。看半饱的蕾米莉亚在叶荫下的巢里白天歇息入睡，不理树下的子油。用「实用」切到黄昏，再看她醒来盯上猎物，离枝去捕食',
    '白天歇息约一分钟后切换时间', [*_perch_resident(50), yk('reimu', 5, 6, 'shade_prey', stage='child', nutrition=46, uuid=uid('pred_noon_shade', 'shade_prey'))],
    spot='spawn', vantage=(7, 8, 135, 0), env=DAY, reads=[('读正午歇息', f'yukkuri status {sel("perch_pred")} raw')],
    smoke=dict(ticks=3200, commands=[(1500, 'time set 12500'), (1500, 'say MCYSHADE_DUSK')],
               expect=[r'\[home\] remilia [^\n]* assigned kind=care',
                       r'\[sleep\] remilia [^\n]* begin [^\n]*reason=rest_time',
                       r'MCYSHADE_DUSK[\s\S]*\[sleep\] remilia [^\n]* end ',
                       r'MCYSHADE_DUSK[\s\S]*\[predator\] remilia [^\n]* prey selected '],
               forbid=[r'\[predator\] remilia [^\n]* prey selected [\s\S]*MCYSHADE_DUSK',
                       r'\[sleep\] remilia [^\n]* end [\s\S]*MCYSHADE_DUSK']))

add('forage_empty','weather','没粮的饿灵梦四处找吃的','没粮的饿灵梦四处找吃的',
    '开始没有食物：先切到空手，看饥饿的灵梦马上动身到处找，脸从看着地面渐渐变成含泪，搜不到也不停下发呆。你手里拿着苹果时它立刻走过来；丢下苹果，看它凑近、吞下、缓过来。',
    '约30秒后丢食物',[yk('reimu',0,0,'seeker',nutrition=18,energy=90,lead=True)],
    env=DAY,spot='pred',give=['minecraft:apple 3'],reads=[('读主动寻粮',f'yukkuri status {sel("seeker")} raw')],
    # Open ground: the hungry seeker walks real sweep legs (or finds a plant) and never takes its search for a searched-out pen.
    # The apple falls where it looks, as a visitor would drop it.
    smoke=dict(ticks=1000, commands=[(500, f'execute at {sel("seeker")} rotated ~ 0 positioned ^ ^ ^3 run ' + item('minecraft:apple', 1, 0, 0))],
               expect=[r'\[forage\][^\n]* food search started\b',
                       r'\[forage\][^\n]* (?:search sweep destination=BlockPos|food found target=)',
                       r'\[meal\][^\n]* swallowed item=minecraft:apple\b'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[forage\][^\n]* search came up empty\b']))

# Sheltered actors are a legitimate start for testing activity after the run has ended.
_rain_life = []
for _name, _x, _nutrition in (('ordinary', -12, 90), ('hungry', 12, 10)):
    _rain_life += [box(_x-3, 3, -3, _x+3, 3, 3, 'minecraft:stone_bricks'),
                   yk('reimu', _x, 0, _name, nutrition=_nutrition, energy=95, lead=_name=='ordinary'),
                   item('minecraft:apple', 2, _x+7, 0, _name+'_food')]
add('rain_life', 'weather', '屋檐下躲雨，饿的冒雨吃苹果', '屋檐下躲雨，饿的冒雨吃苹果',
    '左右都有屋顶，屋外各有两枚苹果：右边吃饱的留在干的地方活动，左边饿着的会冒雨去找吃的。可以在「实用」页切成雷暴，看它们不安起来。',
    '约1–2分钟', _rain_life, env={'time':'noon','weather':'rain'}, spot='dry_life', vantage=(0,14),
    reads=[('读普通雨天活动', f'yukkuri status {sel("ordinary")} raw'), ('读饿油冒雨', f'yukkuri status {sel("hungry")} raw')])

# Under the field's stone roof in the rain: a timid, already uneasy Marisa and her calm mate, and a timid stranger alone.
# Nothing is told to huddle: the uneasy one seeks its kin, the mate has her, the stranger has nobody (trust 0) and trembles.
_hm, _hr = uid('rain_huddle', 'shy'), uid('rain_huddle', 'mate')
_hm_t, _hr_t = (str(uuid.UUID(bytes=b''.join((n & 0xffffffff).to_bytes(4, 'big') for n in u))) for u in (_hm, _hr))
add('rain_huddle', 'weather', '屋檐下怕雨的贴着伴侣发抖', '屋檐下怕雨的贴着伴侣发抖',
    '下雨了，三只油库里在石顶下避雨。胆小的魔理沙心里不安，走到伴侣灵梦身边侧身贴紧，两只一起发抖。'
    '后排那只胆小的灵梦没有亲友在场，只能自己抖。大约半分钟后附近落下一道雷：贴着的两只一起受惊，再贴紧。',
    '几秒后贴上，约 35 秒时落雷', [
        yk('marisa', 1, 0, 'shy', uuid=_hm, yaw=180, lead=True, boldness=20, kin=kin_of(Partner=_hr), **pair_ready()),
        yk('reimu', -1, 0, 'mate', uuid=_hr, yaw=180, boldness=70, kin=kin_of(Partner=_hm), **pair_ready()),
        yk('reimu', 0, -3, 'alone', yaw=180, boldness=20, **pair_ready()),
        set_status('shy', 'mood.unease', 30), set_status('alone', 'mood.unease', 30)],
    env={'time': 'noon', 'weather': 'rain'}, spot='roof', vantage=(0, 9),
    late=[Retry('summon minecraft:lightning_bolt ~14 ~ ~6', sel('shy'), tries=1, first=660)],
    reads=[('附近落雷', 'summon minecraft:lightning_bolt ~14 ~ ~6'), ('读贴靠的魔理沙', f'yukkuri status {sel("shy")} raw'),
           ('读伴侣灵梦', f'yukkuri status {sel("mate")} raw'), ('读独处灵梦', f'yukkuri status {sel("alone")} raw')],
    capture=dict(shots=(1, 40, 200, 400, 700, 900), sequences=((60, 900, 6),),
                 views={'front': dict(follow='@e[tag=scn_shy,limit=1]', offset=(.6, 1.0, 3.0), criteria='看清屋檐下魔理沙靠向伴侣、两者表情和发抖；独处灵梦不必在此镜头内。'),
                        'above': dict(follow='@e[tag=scn_shy,limit=1]', offset=(1.0, 1.7, 1.6), criteria='看清两者侧面贴靠关系、帽和身体轮廓；屋顶遮挡时只报机位问题。'),
                        'roof': dict(look_at=(0, 3, 0), criteria='看清遮雨屋顶与屋檐的空间关系；此机位不要求看见屋顶下个体的细小表情。')}),
    smoke=dict(ticks=1200,
               expect=[rf'\[weather\] marisa [^\n]*uuid={_hm_t} [^\n]* huddle sought partner={_hr_t} kin=true',
                       rf'\[weather\] marisa [^\n]*uuid={_hm_t} [^\n]* huddle pressed partner={_hr_t} ',
                       r'\[weather\] reimu [^\n]* sheltered alone pose=tremble',
                       rf'\[weather\] marisa [^\n]*uuid={_hm_t} [^\n]* thunder clap heard [^\n]*stage=HUDDLE partner={_hr_t}'],
               forbid=[r'\[body\][^\n]* invariant\b', r'\[weather\][^\n]* huddle stand unavailable']))

# A thunderstorm: a timid one under the roof cowers flat; a bold one under the same roof only waits; one caught out in the open
# runs in under the roof, flinching at the claps.
add('storm_cower', 'weather', '雷暴：胆小的缩成一团，淋雨的跑进石顶', '雷暴：胆小的缩成一团，淋雨的跑进石顶',
    '打雷下雨。石顶下，胆小的灵梦压扁身子发抖，偷看一眼又缩回去；同在顶下的胆大魔理沙只是等雨停。'
    '远处空地上的灵梦冒雨往石顶下跑。大约 15 秒时附近落下一道雷，看它们各自受惊的样子。',
    '约 15 秒时落雷，全程半分钟', [
        yk('reimu', -1, 0, 'timid', yaw=180, lead=True, boldness=15, **pair_ready()),
        yk('marisa', 2, -2, 'bold', yaw=180, boldness=85, **pair_ready()),
        yk('reimu', 12, 0, 'runner', yaw=90, boldness=55, **pair_ready())],
    env={'time': 'noon', 'weather': 'thunder'}, spot='roof', vantage=(-7, 3, -112, 6),
    late=[Retry('summon minecraft:lightning_bolt ~16 ~ ~8', sel('timid'), tries=1, first=260)],
    reads=[('附近落雷', 'summon minecraft:lightning_bolt ~16 ~ ~8'), ('读缩身的灵梦', f'yukkuri status {sel("timid")} raw'),
           ('读胆大魔理沙', f'yukkuri status {sel("bold")} raw'), ('读冒雨跑来的', f'yukkuri status {sel("runner")} raw')],
    capture=dict(shots=(1, 40, 200, 400, 600, 800), sequences=((60, 800, 6),),
                 views={'front': dict(follow='@e[tag=scn_timid,limit=1]', offset=(0, .8, 2.6)),
                        'back': dict(follow='@e[tag=scn_timid,limit=1]', offset=(0, .8, -2.6))}),
    smoke=dict(ticks=1000,
               expect=[r'\[weather\] reimu [^\n]* sheltered alone pose=cower',
                       # vanilla ramps the thunder level up over a few seconds after `weather thunder`: the first run may still read RAIN
                       r'\[weather\] reimu [^\n]* shelter response started sky=(?:RAIN|STORM)',
                       r'\[weather\][^\n]* thunder clap heard '],
               forbid=[r'\[body\][^\n]* invariant\b']))

def _explorers(scene):
    # The party is small juvenile (子油) Marisas only, the captain too; subadults no longer set out. The timid one stays home as a small
    # child beside the mother, inside the den.
    stage = 'child'
    # The family lives in the den: the captain and her sibling scout stand just outside its door (the doorway faces the trail), the mother
    # is inside beside her sleeping baby. The dangerous walk's pair stands in the open as before.
    cx, cz = (-18, 2) if scene == 'marisa_explore' else (-12, 1)
    mother = kin_of(Mother=uid(scene, 'parent')) if scene == 'marisa_explore' else ''
    return [yk('marisa', cx, cz, 'captain', uuid=uid(scene, 'captain'), lead=True, label='队长', yaw=-90, stage=stage,
               boldness=85, intelligence=75, kin=mother,
               self_control=92, extra='YukkuriDailyLife:{Boredom:98,Affection:10}', **pair_ready()),
            yk('marisa', cx + 1 if scene == 'marisa_explore' else cx + 1, 2 if scene == 'marisa_explore' else 0, 'scout', kin=mother, uuid=uid(scene, 'scout'), label='好奇的魔理沙', yaw=90, stage=stage,
               boldness=75, intelligence=80, self_control=92, extra='YukkuriDailyLife:{Boredom:40,Affection:10}', **pair_ready())]


def _explore_trace(window, trace):
    from demo_digest import moment_line
    from presentation_fit import read
    scene = next((s for s in (_trip, _danger) if _uuid_text(s, 'captain') in window), None)
    if not scene:
        return 'no expedition captain in the log'
    danger = scene == 'marisa_explore_danger'
    actors = {_uuid_text(scene, name): name for name in ('captain', 'scout', 'parent', 'timid', 'neighbour')}
    shard_owner = _uuid_text(scene, 'captain')
    lying = []  # the kept shard's samples: (tick, state)
    # Colab's sparse checkout carries the runtime classifications and transitions.
    assets = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation'
    rows = read(assets / 'moments.json')['moments']
    required = {('captain', 'joy.explore_spark'), ('captain', 'joy.explore_rally'),
                ('captain', 'joy.explore_depart'), ('scout', 'joy.explore_depart')}
    if not danger:
        required.update({('captain', 'joy.treasure_found'), ('captain', 'joy.explore_return')})
    def event(actor, category, pattern):
        match = re.search(rf'\[{category}\] \S+ #\d+ uuid={_uuid_text(scene, actor)} t=(\d+) [^\n]* {pattern}', window)
        return int(match[1]) if match else None

    team = ('captain', 'scout')
    captain_id = _uuid_text(scene, "captain")
    if event('scout', 'explore', rf'decision=join caller={captain_id}\b') is None:
        return 'scout did not join the party'
    if not danger and event('parent', 'explore', r'see-off captain='):
        required.add(('parent', 'fear.explore_family_watch'))
    if re.search(rf'\[family\] \S+ #\d+ uuid={_uuid_text(scene, "timid")} t=\d+ [^\n]* child separation lost=true', window):
        return 'the timid child was logged lost while her family was home'
    playing, seen, opening, alarm = {}, {}, {}, {}
    samples = {name: [] for name in ('captain', 'scout', 'parent')}
    found = discovered = None
    call_at = None  # tick the captain's rally call performance began (its speech may resolve on the same tick)
    greetings = []  # (actor, semantic, tick) of shown family welcome beats after the find is stored
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and row['st'].get('owner') == shard_owner:
            lying.append((row['t'], row['st']))
        actor = actors.get(row.get('u'))
        if not actor:
            continue
        tick = row['t']
        if row['k'] == 'pf':
            sem = row['sem']
            if sem.startswith('joy.explore_') and actor not in ('captain', 'scout'):
                return f'{actor} took part in {sem}'
            if row['shown']:
                playing[actor] = row
                if actor == 'captain' and sem == 'joy.treasure_found':
                    if row['facts']['line'] != 'thing_san':
                        return f"wrong find line {row['facts']['line']}"
                    if found is None:
                        found = tick
                if actor == 'captain' and sem == 'joy.good_thing_found' and discovered is None:
                    discovered = tick
                if actor == 'captain' and sem == 'joy.explore_rally' and row['row'] == 'joy_explore_rally' and call_at is None:
                    call_at = tick
                if actor in ('parent', 'timid') and sem in ('joy.kin_return', 'fear.explore_family_watch', 'joy.family_together'):
                    greetings.append((actor, sem, tick))
            if 'explore_' in sem or sem in ('joy.kin_return', 'joy.treasure_found', 'joy.good_thing_found'):
                print(moment_line(dict(row, kind='perform', actor=actor, pos=f't={tick}')))
            if sem in ('fear.explore_danger', 'fear.alarm_notice'):
                alarm.setdefault(actor, tick)
        if row['k'] != 'st':
            continue
        state = row['st']
        face, clip = state['face'], state['animation']
        if actor in samples:
            samples[actor].append((tick, state))
        if actor in alarm and tick - alarm[actor] <= 200 and face in ('open_smile', 'closed_smile', 'happy', 'smug', 'sparkle'):
            return f'{actor} smiled {face} at {tick} after alarm {alarm[actor]}'
        beat = playing.get(actor)
        if not beat or 'explore_' not in beat['sem'] and beat['sem'] not in ('joy.kin_return', 'joy.treasure_found'):
            continue
        step = rows[beat['row']]['steps'][0]
        expected = step['faces'][-1][1]
        if face == expected and (step['clip'] == 'idle' or clip == step['clip']):
            seen.setdefault((actor, beat['sem']), tick)
            if actor == 'captain':
                opening.setdefault(beat['row'], tick)
            print(moment_line(dict(kind='face', pos=f't={tick}', actor=actor, face=face, clip=clip,
                                   sem=beat['sem'], id=beat['row'], **{'from': 'row'})))
            del playing[actor]
    if required - seen.keys():
        return f'missing face and clip for {sorted(required - seen.keys())}'
    # The bold step is a strut or a beam by the captain's own cockiness.
    chest = 'joy_explore_rally_proud' if 'joy_explore_rally_proud' in opening else 'joy_explore_rally_beaming'
    poses = ('joy_explore_spark', 'joy_explore_spark_high', chest, 'joy_explore_rally')
    if not all(row in opening for row in poses) or any(opening[a] >= opening[b] for a, b in zip(poses, poses[1:])):
        return f'expected look, hop, proud and call in order, saw {opening}'
    call = opening[poses[-1]]
    if not danger:
        # The parent sees the party leave when she stands within 5 blocks of the captain at the call: then she must log the see-off.
        nearest = lambda name: min(samples[name], key=lambda ts: abs(ts[0] - call), default=None)
        parent_at, captain_at = nearest('parent'), nearest('captain')
        if parent_at and captain_at and abs(parent_at[0] - call) <= 40 and abs(captain_at[0] - call) <= 40 \
                and (parent_at[1]['p'][0] - captain_at[1]['p'][0]) ** 2 + (parent_at[1]['p'][2] - captain_at[1]['p'][2]) ** 2 <= 25 \
                and not event('parent', 'explore', r'see-off captain=') \
                and not event('parent', 'family', rf'headcount saw out child={captain_id}\b'):
            return f'the parent stood within 5 blocks of the captain at the call {call} but logged no see-off'
    if not danger and event('scout', 'explore', rf'decision=(?:join|stay|undecided) caller={_uuid_text(scene, "captain")}\b') is None:
        # A recruit hears the call only inside its reach (10 blocks, halved through walls): out of it there is nothing to decide.
        near = lambda name: min(samples[name], key=lambda ts: abs(ts[0] - call), default=None)
        scout_at, captain_at = near('scout'), near('captain')
        if not scout_at or not captain_at or (scout_at[1]['p'][0] - captain_at[1]['p'][0]) ** 2 \
                + (scout_at[1]['p'][2] - captain_at[1]['p'][2]) ** 2 <= 36:
            return 'the scout stood within 6 blocks of the call but logged no expedition decision'
    join = event('scout', 'explore', rf'decision=join caller={_uuid_text(scene, "captain")}\b')
    depart = seen['captain', 'joy.explore_depart']
    if opening.get('joy_explore_depart') != depart:
        return 'captain must nod to depart after the proud rally'
    reply = seen['scout', 'joy.explore_depart'] if 'scout' in team else depart
    call_start = call_at if call_at is not None else call
    if 'scout' in team and (join is None or not call_start <= join <= reply) or depart <= call_start:
        return f'out of order call={call_start} join={join} reply={reply} departure={depart}'

    def walked(name, until):
        # More than a block of the way east by her own steps, past where the captain set out: a member who had strolled ahead of the call
        # comes back to meet the captain first, then goes on with her.
        path = [s['p'][0] for t, s in samples[name] if max(depart, reply) <= t < until]
        if not path:
            return False
        start = min(samples['captain'], key=lambda ts: abs(ts[0] - depart))[1]['p'][0]
        # Only what she does after that westernmost point counts: having been far east before she came back is not going on.
        west = path.index(min(path))
        east = max(path[west:])
        return east - path[west] > 1 and east - start > 1

    if danger:
        if not any((name, 'fear.explore_danger') in seen for name in team):
            return 'missing visible expedition alarm'
        alarms = [event(name, 'explore', r'turn reason=alarm\b') for name in team]
        if None in alarms:
            return f'missing captain or scout alarm {alarms}'
        first = min(*alarms, *alarm.values())
        if first <= max(depart, reply) or not all(walked(name, first) for name in team):
            return f'alarm {first} before both walked out after departure={depart} reply={reply}'
        for name, warned in zip(team, alarms):
            visible = seen.get((name, 'fear.explore_danger'))
            flight = event(name, 'threat', 'flight away ')
            regroup = seen.get((name, 'fear.explore_regroup'))
            home = event(name, 'explore', r'ended reason=home [^\n]*homeward=shaken\b')
            if None in (flight, regroup, home) or not warned <= flight < regroup < home:
                return f'{name} expected alarm, flight, visible regroup and shaken arrival, saw {warned}, {flight}, {regroup}, {home}'
            if visible is not None and not warned <= visible < flight:
                return f'{name} visible alarm {visible} outside alarm turn {warned} to flight {flight}'
            for t, state in samples[name]:
                if warned <= t < regroup and state['behavior'] == 'shaken' and state['face'] in ('wary_turned', 'confused_small'):
                    return f'{name} calmed during peak cowering at {t}'
                if first <= t <= max(home, warned + 200) and state['face'] in ('open_smile', 'closed_smile', 'happy', 'smug', 'sparkle'):
                    return f"{name} smiled {state['face']} at {t} after alarm {first} through arrival {home}"
            print(f'{name} departed={depart} replied={reply} warned={warned} visible={visible} flight={flight} regroup={regroup} home={home}')
    else:
        pickup = event('captain', 'treasure', r'picked up [^\n]*item=minecraft:amethyst_shard remaining=0 holder=mouth')
        deposit = event('captain', 'treasure', 'stored item=minecraft:amethyst_shard count=1 held=1')
        first = max(depart, reply)
        if None in (discovered, pickup) or not first < discovered < pickup:
            return f'discovery {discovered} must come after depart/reply {first} and before pickup {pickup}'
        if None in (pickup, found, deposit) or not pickup < deposit <= found:
            return f'captain shard pickup={pickup}, find={found}, deposit={deposit}'
        if not any(actor in ('parent', 'timid') and sem == 'joy.kin_return' and tick >= deposit for actor, sem, tick in greetings):
            return 'no parent or timid welcomed the captain with joy.kin_return after the treasure was stored'
        if ('parent', 'fear.explore_family_watch') in required:
            watch = seen['parent', 'fear.explore_family_watch']
            if not call_start <= watch < pickup:
                return f'parent see-off {watch} outside call {call_start} to pickup {pickup}'
        if not all(walked(name, pickup) for name in team):
            return 'the captain (and the scout, if it joined) must walk east before the find'
        shard = [{'item': 'minecraft:amethyst_shard', 'n': 1}]
        holds = [(t, s['hold']) for t, s in samples['captain']]
        for t, h in holds:
            if sum(stack['n'] for stack in h['mouth'] + h['treasure'] if stack['item'] == 'minecraft:amethyst_shard') > 1:
                return f'duplicate captain shard at {t}: {h}'
        if not any(pickup <= t < deposit and h['mouth'] == shard and not h['treasure'] for t, h in holds):
            return 'no single shard in the captain mouth before deposit'
        # The shard is carried into the den and set down beside the bed with the mouth, then rests there as a flat display.
        placed = re.search(rf'\[treasure\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* display placed drop=\S+ item=minecraft:amethyst_shard count=1 owner={shard_owner}\b', window)
        if not placed or not pickup < int(placed[1]) <= deposit:
            return f'shard display placed at {placed and placed[1]}, outside pickup {pickup} to deposit {deposit}'
        lowered = [t for t, s in samples['captain'] if pickup <= t <= int(placed[1]) and s['animation'] == 'mouth_item_place']
        if not lowered:
            return 'captain never lowered her head with the mouth-item set-down clip before the display appeared'
        # A child may pick the stored shard up to play; it then rests until the first such pick-up, and every one of them ends with the
        # shard lying again as the captain's own.
        plays = [int(t) for t in re.findall(r'\[treasure\] [^\n]* t=(\d+) [^\n]* play picked up item=minecraft:amethyst_shard '
                                            rf'owner={shard_owner}\b', window)]
        laid = [int(t) for t in re.findall(r'\[treasure\] [^\n]* t=(\d+) [^\n]* display placed drop=\S+ item=minecraft:amethyst_shard '
                                           rf'count=1 owner={shard_owner}\b', window)]
        end = max(t for t, _ in samples['captain'])
        for start in plays:
            if start + 600 <= end and not any(start < t <= start + 600 for t in laid):
                return f'the shard picked up to play at {start} was never laid down again'
        until = min((t for t in plays if t > int(placed[1])), default=end + 1)
        resting = [(t, s) for t, s in lying if int(placed[1]) <= t < until]
        if not resting or len({tuple(s['p']) for t, s in resting}) != 1 or resting[0][1]['item'] != 'minecraft:amethyst_shard':
            return f'no single resting shard display after tick {placed[1]}: {resting[:3]}'
        if any(int(placed[1]) <= t < until and h['mouth'] for t, h in holds):
            return 'captain mouth not empty after the shard was set down'
        celebrated = seen['captain', 'joy.treasure_found']
        if any(seen.get((name, 'joy.explore_return'), celebrated + 1) <= celebrated for name in team) or seen.get(('parent', 'joy.kin_return'), celebrated + 1) <= celebrated:
            return 'return or welcome before the stored find was shown'
        # The parent welcomes the return when she was near enough to perceive it (within 5 blocks of the captain at her arrival);
        # out in the yard with no sight of the den mouth, no welcome is correct.
        arrival = event('captain', 'explore', r'ended reason=home\b')
        parent_at = min(samples['parent'], key=lambda ts: abs(ts[0] - arrival), default=None) if arrival else None
        captain_at = min(samples['captain'], key=lambda ts: abs(ts[0] - arrival), default=None) if arrival else None
        close = parent_at and captain_at and abs(parent_at[0] - arrival) <= 40 and abs(captain_at[0] - arrival) <= 40 and \
            (parent_at[1]['p'][0] - captain_at[1]['p'][0]) ** 2 + (parent_at[1]['p'][2] - captain_at[1]['p'][2]) ** 2 <= 25
        parent_greeted = any(actor == 'parent' and tick >= deposit for actor, sem, tick in greetings)
        if close and (not parent_greeted or not event('parent', 'explore', r'welcome captain=')):
            return f'the parent stood within 5 blocks of the captain at her arrival {arrival} but gave no welcome'
        # The scout waits outside while the captain is inside her den, out of sight: she either greets the return (still with the captain)
        # or, after her sight memory ran out, goes home alone (lost_captain) -- never stays out.
        if 'scout' in team and event('scout', 'explore', r'ended reason=(?:home|rejoined_home)\b') is None:
            return 'scout never came home from the walk'
        print(f'captain departed={depart} scout replied={reply} both walked out, shard mouth={pickup} lowered={lowered[0]} '
              f'display={placed[1]} held={deposit} resting at {resting[0][1]["p"]} through {resting[-1][0]}')


_trip_forbid = [r'expedition_roster_separated', r'\[body\][^\n]* invariant\b', r'\[explore\] (?:reimu|chen) [^\n]* decision=join']
_trip = 'marisa_explore'
_trip_x, _trip_z = BY_ID['weather'].spots['roaming']
_trip_den, _ = den(_trip_x - 18, _trip_z)
_trip_neighbours = ('captain', 'scout', 'timid', 'parent')
# Scene ticks since the scene start (including the 80-tick start hold) of the return and the put-down, measured from the smoke trace:
# the shard is picked up near scene tick 920, stored on the bed near 1465, and the party is welcomed home near 1640.
from museum_dsl import HOLD_TICKS as _TRIP_HOLD
_trip_stored = 1465          # scene tick the shard is stored on the bed
_trip_home = 923             # scene tick the walk home (facing -x) begins
# Demo camera tracks, per view (0 = scout, 1 = captain). Track ticks are game ticks since the scene start; demo_track cuts count
# after the release hold, so they use the same scene ticks minus the hold. The view 1 side profile sits west of the captain at the
# bed, .6 high, aimed at the display in front of her; the view 0 still anchor aims from the sleeping baby at the display.
_trip_tracks = (
    ((0, (2.2, .9, .8), (0, .4, 0)),
     (_trip_home, (-2.2, .9, .8), (0, .4, 0)),
     (_trip_stored - 100, (0.42, 1.3, 1.09), (0.42, 0, -.11)),
     (_trip_stored + 300, (-2.2, .9, .8), (0, .4, 0))),
    ((0, (2.2, .9, .8), (0, .4, 0)),
     (_trip_home, (-2.2, .9, .8), (0, .4, 0)),
     (_trip_stored - 80, (-1.2, .6, .02), (0, .05, .23)),
     (_trip_stored + 60, (-2.2, .9, .8), (0, .4, 0))),
)
_trip_track = ((_trip_stored - _TRIP_HOLD - 100, 'baby'), (_trip_stored - _TRIP_HOLD + 300, 'scout'))
add(_trip, 'weather', '子油魔理沙招伴探险，衔宝回家放在床边', '张望招伴、家人目送、床边放下宝物与归来',
    '一家住在洞里：灵梦亲油守着睡着的赤油。洞口外的子油魔理沙队长（亲生的姐妹是队员）无聊又好奇，朝东张望后招呼妹妹。好奇的妹妹应声跟上，胆小的小魔理沙留在洞里。'
    '看灵梦亲油担心地目送。跟着队长走：她沿途发现紫水晶碎片，停下高兴一下，走近用嘴叼起，衔回洞里，在自己的床边低头用嘴放下，宝物平摊在地上；'
    '家人看见或听见她回来，先围到她身边，再按各自性子欢迎她，随后她回到洞前挺胸。',
    '约一分钟', [
        *_trip_den,
        # The family lives in the den; nobody is fenced. The mother tends a sleeping baby (a parent of unweaned young strolls within
        # 2-4 blocks of it), so she stays by the bed and the den door shows her the trail.
        *_explorers(_trip),
        yk('reimu', -18, -2, 'parent', label='亲油', uuid=uid(_trip, 'parent'), yaw=0, boldness=18, attachment=95,
           extra='YukkuriDailyLife:{Affection:0}'),
        yk('reimu', -19, -3, 'baby', label='睡着的赤油', uuid=uid(_trip, 'baby'), yaw=0, stage='baby', energy=20,
           kin=kin_of(Mother=uid(_trip, 'parent'))),
        yk('marisa', -17, -2, 'timid', label='胆小的魔理沙', uuid=uid(_trip, 'timid'), yaw=0, stage='child',
           boldness=15, intelligence=25, friendliness=20, kin=kin_of(Mother=uid(_trip, 'parent'))),
        item('minecraft:amethyst_shard', 1, 10, 1)],
    at_spawn=[*[home(who, -18, -1) for who in ('parent', 'baby', 'captain', 'timid', 'scout')],
              *[f'yukkuri scenario relate {sel(a)} {sel(b)} 15'
                for i, a in enumerate(_trip_neighbours) for b in _trip_neighbours[i+1:]]],
    env=DAY, spot='roaming', vantage=(-7, -5, 40, 10),
    protagonists=('scout', 'captain'), demo_offset=(-.7, .82, 1.65),
    demo_tracks=_trip_tracks, demo_ticks=_trip_stored - _TRIP_HOLD + 600,
    # Teen juveniles: the see-off is near scene tick 210, the shard is picked up near 920 and stored on the bed near 1465.
    demo_track=_trip_track,
    reads=[(f'读{label}', f'yukkuri status {sel(name)} raw') for name, label in
           (('captain', '队长与宝物'), ('scout', '队友'), ('timid', '留守的魔理沙'), ('parent', '亲油'))],
    # The shard is spotted and picked up near scene tick 920, set down in the den near 1465, and the family welcomes her after that.
    # The spark waits for the captain's own boredom check, so the shard can be stored late; the walk home and the welcome follow it.
    smoke=dict(ticks=max(2600, _trip_stored + 1200), verify=_explore_trace, verify_trace=True,
               expect=[r'\[treasure\] marisa [^\n]*picked up [^\n]*amethyst_shard remaining=0 holder=mouth',
                       r'\[treasure\] marisa [^\n]*stored item=[^\n]*amethyst_shard count=1 held=1'],
               forbid=_trip_forbid))

_danger = 'marisa_explore_danger'
add(_danger, 'weather', '魔理沙探险遇蕾米，受惊逃回家', '遇险示警、逃跑和惊后收拢',
    '两只小子油魔理沙结伴向东走，绕过土坡才看见路旁玻璃房里饥饿的蕾米。看谁先惊叫，两只如何逃开，'
    '危险过去后仍然惊魂未定，收拢折返，不会马上笑起来。',
    '约两分钟', [
        *_explorers(_danger),
        # Fence the rally yard on north, west, and south so the only open route leads east past the glass room;
        # the low oak fence stays below the camera sightline.
        box(-15, 0, -2, 24, 0, -2, 'minecraft:oak_fence'),
        box(-15, 0, -2, -15, 0, 4, 'minecraft:oak_fence'),
        box(-15, 0, 4, -6, 0, 4, 'minecraft:oak_fence'),
        # Screen the glass room from the rally, leaving the eastbound path along the north face in view of the scout.
        box(-5, 0, 2, -4, 2, 10, 'minecraft:dirt'), box(-5, 3, 2, -4, 3, 10, 'minecraft:grass_block'),
        box(13, 0, 3, 23, 4, 10, 'minecraft:glass'), box(14, 0, 4, 22, 3, 9, 'minecraft:air'),
        yk('remilia', 17, 5, 'hunter', label='饿着的蕾米', uuid=uid(_danger, 'hunter'), yaw=90, nutrition=25, energy=95)],
    at_spawn=[f'yukkuri scenario relate {sel("captain")} {sel("scout")} 15'],
    env=DAY, spot='roaming', vantage=(0, -14, 0, 10), protagonists=('scout', 'captain'),
    demo_track=((265, 'hunter'), (410, 'scout')), demo_offset=(-.6, .75, 1.65), demo_ticks=1760,
    reads=[('读队长', f'yukkuri status {sel("captain")} raw'), ('读队友', f'yukkuri status {sel("scout")} raw')],
    # A second sighting on the way back can add another 700-tick fright before the final walk home.
    smoke=dict(ticks=2600, verify=_explore_trace, verify_trace=True,
               expect=[r'\[explore\] marisa [^\n]*decision=join', r'\[threat\] marisa [^\n]* flight away ',
                       r'\[explore\] marisa [^\n]*turn reason=shaken', r'\[explore\] marisa [^\n]*ended reason=home [^\n]*homeward=shaken'],
               forbid=_trip_forbid + [r'\[explore\] [^\n]*welcome captain=']))


def _explore_lost_trace(window, trace):
    scene = 'marisa_explore_lost'
    captain_id = _uuid_text(scene, 'captain')
    scout_id = _uuid_text(scene, 'scout')
    def event(who, category, pattern, after=0):
        for match in re.finditer(rf'\[{category}\] \S+ #\d+ uuid={who} t=(\d+) [^\n]* {pattern}', window):
            t = int(match[1])
            if t >= after:
                return t
        return None
    joined = event(scout_id, 'explore', rf'decision=join caller={captain_id}\b')
    ate = event(scout_id, 'explore', rf'stops for food captain={captain_id}\b', after=joined or 0)
    lost_cap = event(scout_id, 'explore', r'turn reason=lost_captain\b', after=ate or 0)
    sep_lost = event(scout_id, 'family', r'child separation lost=true\b', after=lost_cap or 0)
    cry = event(scout_id, 'family', r'lost cry cue=LOST_CRY\b', after=lost_cap or 0)
    home = event(scout_id, 'explore', r'ended reason=home [^\n]*homeward=lost_captain\b', after=lost_cap or 0)
    if None in (joined, ate, lost_cap, sep_lost, cry, home):
        return f'expected join/stop for food/lost_captain/sep_lost/cry/home, saw {joined}, {ate}, {lost_cap}, {sep_lost}, {cry}, {home}'
    if not lost_cap <= sep_lost <= home:
        return f'out of order join={joined} lost_captain={lost_cap} sep_lost={sep_lost} home={home}'
    shown = [row['t'] for line in trace for row in (json.loads(line.split('[trace] ', 1)[1]),)
             if row['k'] == 'pf' and row.get('u') == scout_id and row['sem'] == 'fear.explore_lost' and row['shown'] and row['t'] >= lost_cap]
    if not shown:
        return 'scout never showed fear.explore_lost'
    print(f'scout joined={joined} stopped={ate} lost_captain={lost_cap} sep_lost={sep_lost} cry={cry} shown={shown[0]} home={home}')


_lost = 'marisa_explore_lost'
add(_lost, 'weather', '子油魔理沙探险走散哭喊回家', '停下来吃东西的队员与粗心的队长',
    '两只小子油魔理沙结伴离开洞口向东走，亲油在家等着。肚子饿的妹妹绕过第一道土埂，看见埂后角落里掉着瓜果，便跑过去吃；粗心的队长没有回头，绕过后面两道土埂走远了。'
    '妹妹吃完回到最后看见队长的地方，四面张望仍不见她，知道自己走散了，哭喊着独自回家。',
    '约两分钟', [
        *_trip_den,
        # The mother keeps house, rested and hardly fuller than her hungry child (she would fetch it food), with no wish to cuddle and not
        # one to tag along after them: she sees them off and waits.
        yk('reimu', -18, -3, 'parent', label='亲油', uuid=uid(_lost, 'parent'), yaw=0, boldness=18, attachment=60, nutrition=56, energy=100,
           extra='YukkuriDailyLife:{Boredom:20,Affection:0}'),
        # A bold captain who minds others little (low attachment, friendliness and wits): she hardly looks back.
        yk('marisa', -18, 2, 'captain', uuid=uid(_lost, 'captain'), lead=True, label='队长', yaw=-90, stage='child',
           boldness=95, intelligence=38, friendliness=40, attachment=15, self_control=60, kin=kin_of(Mother=uid(_lost, 'parent')),
           extra='YukkuriDailyLife:{Boredom:98,Affection:10}', **pair_ready()),
        yk('marisa', -17, 2, 'scout', uuid=uid(_lost, 'scout'), label='走散的魔理沙', yaw=90, stage='child',
           boldness=60, intelligence=60, self_control=92, kin=kin_of(Mother=uid(_lost, 'parent')), nutrition=49, energy=100,
           extra='YukkuriDailyLife:{Boredom:60,Affection:10}'),
        # Windfall in the far corner behind the first ridge, out of sight from the den: the hungry follower runs over to it, the sated
        # captain walks on round two more corners in the meantime.
        item('minecraft:apple', 1, -8, -6, 'apple_d'), item('minecraft:melon_slice', 1, -7, -7, 'melon_a'),
        item('minecraft:melon_slice', 1, -8, -7, 'melon_b'), item('minecraft:melon_slice', 1, -9, -7, 'melon_c'),
        box(-27, 0, -9, 30, 0, -9, 'minecraft:oak_fence'),
        box(-27, 0, -9, -27, 0, 15, 'minecraft:oak_fence'),
        box(-27, 0, 15, 30, 0, 15, 'minecraft:oak_fence'),
        box(30, 0, -9, 30, 0, 15, 'minecraft:oak_fence'),
        # Three earth ridges: the way east goes round the south end of the first, the north end of the second and the south end of the third.
        box(-10, 0, -9, -10, 2, 6, 'minecraft:dirt'), box(-10, 3, -9, -10, 3, 6, 'minecraft:grass_block'),
        box(-6, 0, 2, -6, 2, 15, 'minecraft:dirt'), box(-6, 3, 2, -6, 3, 15, 'minecraft:grass_block'),
        box(-3, 0, -9, -3, 2, 4, 'minecraft:dirt'), box(-3, 3, -9, -3, 3, 4, 'minecraft:grass_block')],
    at_spawn=[home('parent', -18, -1), home('captain', -18, -1), home('scout', -18, -1),
              f'yukkuri scenario relate {sel("captain")} {sel("scout")} 15',
              f'yukkuri scenario relate {sel("captain")} {sel("parent")} 15',
              f'yukkuri scenario relate {sel("scout")} {sel("parent")} 15'],
    env=DAY, spot='roaming', vantage=(-8, -11, 24, 10), protagonists=('scout', 'captain'),
    reads=[('读队长', f'yukkuri status {sel("captain")} raw'), ('读走散妹妹', f'yukkuri status {sel("scout")} raw')],
    smoke=dict(ticks=3600, verify=_explore_lost_trace, verify_trace=True,
               expect=[r'\[explore\] marisa [^\n]*decision=join',
                       r'\[explore\] marisa [^\n]*turn reason=lost_captain',
                       r'\[family\] marisa [^\n]*child separation lost=true',
                       r'\[family\] marisa [^\n]*lost cry cue=LOST_CRY',
                       r'\[explore\] marisa [^\n]*ended reason=home [^\n]*homeward=lost_captain'],
               forbid=_trip_forbid))


def _explore_loss_trace(window, trace):
    scene = 'marisa_explore_loss'
    actors = {_uuid_text(scene, name): name for name in ('captain', 'scout')}
    dead = []
    for name, uid_str in ((n, _uuid_text(scene, n)) for n in ('captain', 'scout')):
        m = re.search(rf'\[body\] \S+ #\d+ uuid={uid_str} t=(\d+) [^\n]* death settled', window)
        if m:
            dead.append((name, uid_str, int(m[1])))
    if not dead:
        return 'neither explorer died to the predator'
    survivor = next((n for n in ('scout', 'captain') if all(n != d[0] for d in dead)), None)
    if survivor is None:
        return 'both explorers died; no survivor left to mourn'
    surv_id = _uuid_text(scene, survivor)
    turn = re.search(rf'\[explore\] \S+ #\d+ uuid={surv_id} t=(\d+) [^\n]* turn reason=(?:friend_dead|member_dead)\b', window)
    if not turn:
        return f'{survivor} did not log turn reason=friend_dead|member_dead after {dead[0][0]} died at {dead[0][2]}'
    shown = [row['t'] for line in trace for row in (json.loads(line.split('[trace] ', 1)[1]),)
             if row['k'] == 'pf' and row.get('u') == surv_id and row['sem'] == 'sad.explore_member_dead' and row['shown']]
    if not shown:
        return f'{survivor} never showed sad.explore_member_dead'
    print(f'dead={dead[0][0]}@{dead[0][2]} survivor={survivor} turn={turn[1]} mourned={shown[0]}')


_loss = 'marisa_explore_loss'
add(_loss, 'weather', '子油魔理沙探险目击同伴遇害', '同伴死亡后的哀悼与折返',
    '两只非亲属的小子油魔理沙朋友绕过树篱向东走，走到开阔处才发现远处饿着的蕾米已经盯上它们，转身就逃。'
    '其中一只被咬死，另一只在逃跑中看见或听见了，脱险后为同伴难过，独自折返回家。',
    '约两分钟', [
        yk('marisa', -12, 1, 'captain', uuid=uid(_loss, 'captain'), lead=True, label='队长', yaw=-90, stage='child',
           boldness=85, intelligence=75, self_control=92, extra='YukkuriDailyLife:{Boredom:98,Affection:10},Health:3.4f', **pair_ready()),
        yk('marisa', -13, 0, 'scout', uuid=uid(_loss, 'scout'), label='队友', yaw=-90, stage='child',
           boldness=75, intelligence=80, self_control=92, extra='YukkuriDailyLife:{Boredom:40,Affection:10},Health:3.4f', **pair_ready()),
        # A hedge, too low to perch on, hides the party from the hunter until it has come round into the open; voices carry through leaves.
        # The way round its end is narrow: through a wide one the hunter would spy them out before they set off.
        box(-6, 0, -10, -6, 2, 8, 'minecraft:oak_leaves[persistent=true]'),
        # Wide enough that a captain looking round for somewhere to go finds it at her first look; room to run behind the start: a
        # survivor caught in a corner beside the fed hunter would cower there and never mourn.
        box(-32, 0, -10, 36, 0, -10, 'minecraft:oak_fence'), box(-32, 0, 13, 36, 0, 13, 'minecraft:oak_fence'),
        box(-32, 0, -10, -32, 0, 13, 'minecraft:oak_fence'), box(36, 0, -10, 36, 0, 13, 'minecraft:oak_fence'),
        # Too hungry and impatient to play with its prey, too tired to patrol; the one it catches fills it and it sleeps where it ate.
        # Far enough out that it takes them in the open: beside the hedge it cannot stoop low enough and tires before it has one.
        yk('remilia', 30, 2, 'hunter', label='饿着的蕾米', uuid=uid(_loss, 'hunter'), yaw=90, boldness=40, friendliness=10,
           self_control=20, nutrition=22, energy=41)],
    at_spawn=[f'yukkuri scenario relate {sel("captain")} {sel("scout")} 15',
              f'yukkuri scenario relate {sel("scout")} {sel("captain")} 15'],
    env=DAY, spot='roaming', vantage=(6, -20, -4, 10), protagonists=('scout', 'captain'),
    reads=[('读队长', f'yukkuri status {sel("captain")} raw'), ('读队友', f'yukkuri status {sel("scout")} raw')],
    smoke=dict(ticks=3000, verify=_explore_loss_trace, verify_trace=True,
               expect=[r'\[explore\] marisa [^\n]*decision=join',
                       r'\[explore\] marisa [^\n]*turn reason=(?:friend_dead|member_dead)\b'],
               forbid=_trip_forbid,
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text(_loss, who)} ',
                                match=r'cause=(?:mob\b|generic internal=leak\b)',
                                why='the hungry predator hunts and kills one exploring friend while the other witnesses and mourns')
                           for who in ('captain', 'scout')]))


# ====================================================================================================== roof tactics (wp-predator-1227)
def _verify_roof_hunt(pred_uuid, prey_uuid, expect_narrow=False):
    def _verify(window):
        cry_hunt = re.findall(
            rf'\[predator\] \S+ #\d+ uuid={pred_uuid} [^\n]* beat=predator_(?:takeoff|chase|dive|search) face=(?:cry|open_cry|pressed_cry|side_teary|teary\w*|impact_teary)\b',
            window)
        if cry_hunt:
            return f'predator wore a crying/teary face during hunt: {cry_hunt[0]}'
        # Bound aerial circling: never loop indefinitely (open-air cap is 2 laps).
        laps = re.findall(rf'\[predator\] \S+ #\d+ uuid={pred_uuid} [^\n]* aerial search leg=\d+ lap=(\d+)', window)
        if any(int(lap) >= 2 for lap in laps):
            return f'predator circled endlessly aloft: laps={laps}'
        if expect_narrow:
            probed = re.search(rf'\[predator\] \S+ #\d+ uuid={pred_uuid} [^\n]* roof probed [^\n]* fly_in=(true|false) walk_in=(true|false)', window)
            if probed and probed[1] == 'true':
                return f'closed hut 1-wide door gap must not be marked fly_in=true: {probed.group(0)}'
        tactic = re.search(rf'\[predator\] \S+ #\d+ uuid={pred_uuid} [^\n]* roof tactic chosen tactic=(\w+)', window)
        bite = re.search(rf'\[predator\] \S+ #\d+ uuid={pred_uuid} [^\n]* prey bite [^\n]* uuid={prey_uuid}', window)
        if not tactic and not bite:
            return 'predator neither chose a roof tactic nor bit the prey inside'
        return None
    return _verify


_rs_pred, _rs_prey = uid('pred_roof_shed', 'pred'), uid('pred_roof_shed', 'prey')
add('pred_roof_shed', 'weather', '棚顶下的猎物：捕食种判断钻入、守候或放弃', '棚顶下的猎物',
    '四柱木棚下有只幼油，饿着的蕾米从外侧飞来：宽敞棚口能飞进追，或者看守、换目标、放弃；绝不哭脸绕飞。',
    '约 1 分钟', [
        # Four-post open nest shed matching life_woodland (half=3, height=3).
        box(-3, 0, -3, -3, 2, -3, 'minecraft:oak_log[axis=y]'),
        box(3, 0, -3, 3, 2, -3, 'minecraft:oak_log[axis=y]'),
        box(-3, 0, 3, -3, 2, 3, 'minecraft:oak_log[axis=y]'),
        box(3, 0, 3, 3, 2, 3, 'minecraft:oak_log[axis=y]'),
        box(-3, 3, -3, 3, 3, 3, 'minecraft:oak_planks'),
        *large_nest(-1, -1, 'mcyukkuri:large_yukkuri_nest'),
        yk('patchouli', 1, 1, 'rs_prey', uuid=_rs_prey, stage='child', boldness=20, intelligence=60, nutrition=90, energy=95),
        yk('remilia', 10, 0, 'rs_pred', uuid=_rs_pred, lead=True, yaw=90, boldness=65, intelligence=70,
           self_control=45, nutrition=18, energy=90),
    ],
    env=DAY, spot='pred', vantage=(6, -12, 0, 8),
    reads=[('读蕾米', f'yukkuri status {sel("rs_pred")} raw')],
    smoke=dict(ticks=1800, expect=[],
               forbid=[r'\[predator\][^\n]* beat=predator_(?:takeoff|chase|dive|search) face=(?:cry|open_cry|pressed_cry|teary\w*|impact_teary)\b'],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_roof_shed", "prey")} ',
                                match=r'cause=(?:mob\b|generic internal=leak\b)',
                                why='the hungry predator may enter the open shed and kill the prey inside')],
               verify=_verify_roof_hunt(_uuid_text('pred_roof_shed', 'pred'), _uuid_text('pred_roof_shed', 'prey'), expect_narrow=False)))


_rh_pred, _rh_prey = uid('pred_roof_hut', 'pred'), uid('pred_roof_hut', 'prey')
add('pred_roof_hut', 'weather', '小屋门缝里的猎物：捕食种落地走入或守候', '小屋门缝里的猎物',
    '四面封闭的小屋只在东侧留一格宽、两格高的门缝，屋里站着一只灵梦。饿着的芙兰判断飞不进去后，落地走入或守门。',
    '约 1 分钟', [
        # Closed hut (x=-3..1, z=-2..2), walls y=0..2, roof y=3, single 1x2 door gap at (1, 0..1, 0).
        box(-3, 0, -2, 1, 2, 2, 'minecraft:oak_planks'),
        box(-2, 0, -1, 0, 2, 1, 'minecraft:air'),
        box(1, 0, 0, 1, 1, 0, 'minecraft:air'),
        yk('reimu', -2, 0, 'rh_prey', uuid=_rh_prey, boldness=25, intelligence=60, nutrition=90, energy=95),
        yk('flandre', 6, 0, 'rh_pred', uuid=_rh_pred, lead=True, yaw=90, boldness=65, intelligence=85,
           self_control=40, nutrition=18, energy=90),
    ],
    env=DAY, spot='pred', vantage=(4, -10, 0, 8),
    reads=[('读芙兰', f'yukkuri status {sel("rh_pred")} raw')],
    smoke=dict(ticks=1800, expect=[],
               forbid=[r'\[predator\][^\n]* beat=predator_(?:takeoff|chase|dive|search) face=(?:cry|open_cry|pressed_cry|teary\w*|impact_teary)\b'],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("pred_roof_hut", "prey")} ',
                                match=r'cause=(?:mob\b|generic internal=leak\b)',
                                why='the hungry clever predator may land outside the door gap, walk in, and bite the prey')],
               verify=_verify_roof_hunt(_uuid_text('pred_roof_hut', 'pred'), _uuid_text('pred_roof_hut', 'prey'), expect_narrow=True)))
