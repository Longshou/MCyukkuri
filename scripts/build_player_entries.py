"""Build live player entries from packaged models, moments, props and sounds.

A showcase's title is in `SHOWCASES`; a row's or a clip's sits beside its definition (`asset_index.names()`). Entries support
`held` (`mesh`, `joint`:
`mouth` or `item`), `hat` (`mesh`, `form` from `hat_vessel.json`, `damage` 0..3), and `partner` (`model`, `clip`,
`scale`, or synchronized two-actor `steps` with `stance` rules solved by the shared Java pose core).
"""
import json
from math import ceil

from build_review_catalog import ASSETS, ROOT, read
from face_usage import resolve

# The showcases this file defines (MOMENTS, ATTACHMENT_MOMENTS, staged_performances, strike_scratches, emotion_regulation_showcase, meal_mood_showcase):
# one Chinese name and a one-line description each (presentation/README.md 命名).
SHOWCASES = {
    'leak': ('受惊漏尿', '猛然受惊、开始漏尿、事后含泪'),
    'wet_relief': ('湿透后缓过来', '湿透后撑地、甩掉身上的水、终于放松'),
    'rain_huddle': ('雨中蜷缩', '缩起身体避雨'),
    'cower': ('畏缩', '缩着身子发抖'),
    'wake_stretch': ('醒来伸懒腰', '从睡梦中醒来，打哈欠并伸展'),
    'fright_vomit': ('受惊吐馅', '受惊后吐出馅料'),
    'held_kanroken': ('叼着棍剑走动', '妖梦叼着棍剑走'),
    'worn_damaged_hat': ('戴着破帽摇头', '魔理沙戴着破了的帽子摇头'),
    'peer_nuzzle': ('并排贴脸蹭', '两只并排贴着脸蹭'),
    'family-feed': ('林缘育幼：亲代递喂', '亲代走近、咀嚼、递喂，幼体吞咽后亲子停留'),
    'adult-pairing': ('普通配对', '双方回应、并排蹭脸、绕到身后配对，分开后的反应'),
    'alice-rapem': ('爱丽丝袭击', '爱丽丝宣言、追击、从后方压制，分离后各自恢复'),
    'strike_scratches': ('受击后的擦伤', '受击后脸颊与头发留下擦伤'),
    'meal_mood_showcase': ('丧亲后吃到好吃的：三只', '同一份好食物，深陷丧亲的、快平复的、没心没肺的各吃一口，咽下时各露出自己收得下的脸，`GladFaceTest` 逐拍核实'),
    'cross_showcase': ('情绪管理六段：胆大与胆小', '六段情绪变化里胆大（左）与胆小（右）每张脸的真实停留，`EmotionWalkthroughTest` 逐拍核实'),
}


def title(kind, ident):
    """The Chinese title of a showcase, a presentation row or a clip."""
    if kind == 'showcase':
        return SHOWCASES[ident][0]
    import asset_index
    return asset_index.names()[kind][ident][0]


# Captions describe the moments; packaged tracks supply the body and face cues.
MOMENTS = {
    'leak': (None, ('猛然受惊', '开始漏尿', '事后含泪')),
    'wet_relief': ('wet_relief', ('湿透后撑地', '甩掉身上的水', '终于放松下来')),
    'rain_huddle': ('behavior_rain_huddle_left', ('缩起身体避雨',)),
    'cower': ('behavior_cower', ('畏缩', '缩着身子发抖')),
    'wake_stretch': ('behavior_wake', ('从睡梦中醒来，打哈欠并伸展',)),
    'fright_vomit': ('reaction_afraid', ('受惊后吐出馅料',)),
}

# These feature entries already play the authored row. The filling performance
# adds an effect to reaction_afraid, so the unmodified reaction has its own entry.
MOMENT_ALIASES = {source: ident for ident, (source, _) in MOMENTS.items()
                  if source and ident != 'fright_vomit'}


def moment_clip_durations():
    # ClipMarkers takes the first authored correction for each name, then Reimu's base clips.
    revisions = read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models']
    sources = [model['clips'] for model in revisions.values()]
    sources.append(read(ASSETS/'yukkuri/reimu.json')['clips'])
    durations = {}
    for clips in sources:
        for name, clip in clips.items():
            durations.setdefault(name, clip['duration'])
    return durations


LEAK = dict(growth=1.0, selfControl=50, boldness=50, energy=80, intensity=0.73, suddenness=0.90, seed=1, pressure=65)
SPEECH = dict(leak='afraid', wet_relief='self_rescue_safe', rain_huddle='cold',
              cower='afraid', wake_stretch='awake', fright_vomit='afraid')

ATTACHMENT_MOMENTS = {
    'held_kanroken': dict(model='myon', loop=True,
                         steps=[dict(clip='waddle', faces=[], tempo=1)],
                         held=dict(mesh='kanroken', joint='mouth')),
    'worn_damaged_hat': dict(model='marisa', moment='reaction_hat_jostle',
                             hat=dict(mesh='aquatic_basin_hat', form='aquatic_marisa', damage=2)),
    # MD-28 east pair after both adults reach the same level.
    'peer_nuzzle': dict(model='reimu', loop=True,
                        steps=[dict(clip='snuggle_left', faces=[], tempo=1)],
                        partner=dict(model='reimu', clip='snuggle_right', scale=1)),
}

def staged_performances(models):
    clips = {model['id']: model['clips'] for model in models}

    def length(model, clip):
        return clips[model][clip]['duration']

    def entry(ident, first, second, scale, phases):
        steps, peer_steps = [], []
        for stance, duration, action, peer_action, face, peer_face, caption in phases:
            steps.append(dict(clip=action, duration=duration, tempo=1, faces=[[0, face]] if face else [],
                              stance=stance, caption=caption))
            peer_steps.append(dict(clip=peer_action, duration=duration, tempo=1,
                                   faces=[[0, peer_face]] if peer_face else []))
        return dict(id=ident, title=title('showcase', ident), category='performances', tag='look-only', loop=False, model=first,
                    steps=steps, partner=dict(model=second, scale=scale, loop=False, steps=peer_steps))

    court_cycle = length('marisa', 'sukkiri_pair_loop')
    pin_cycle = length('alice', 'sukkiri_alice_loop')
    return [
        entry('family-feed', 'reimu', 'reimu', .20, [
            ('feed-approach', 1.8, 'waddle', 'newborn_crawl', None, 'open_smile', '亲代走近'),
            ('feed-chew', 1.5, 'eat', 'newborn_crawl', 'mouth_full', 'open_smile', '取食并咀嚼'),
            ('feed-offer', length('reimu', 'mouth_feed_press'), 'mouth_feed_press', 'mouth_fed_press', None, None, '贴着嘴喂'),
            ('feed-finish', 1.1, 'idle', 'idle', 'happy', 'satisfied', '亲子停留'),
        ]),
        entry('adult-pairing', 'marisa', 'reimu', 1, [
            ('court-greet', 1.4, 'greet', 'greet', 'happy', 'happy', '双方回应'),
            ('court-aside', .8, 'waddle', 'idle', 'closed_smile', 'closed_smile', '靠向身侧'),
            ('rub', length('marisa', 'snuggle_left'), 'snuggle_left', 'snuggle_right', None, None, '贴脸蹭'),
            ('court-rear', 1.6, 'waddle', 'idle', 'closed_smile', 'closed_smile', '绕到身后'),
            ('court-contact', ceil(5 / court_cycle)*court_cycle, 'sukkiri_pair_loop', 'sukkiri_mamu_loop', None, None, '后方接触'),
            ('court-contact', length('marisa', 'sukkiri_pair_climax'), 'sukkiri_pair_climax', 'sukkiri_mamu_climax',
             None, None, '配对动作'),
            ('court-release', length('marisa', 'sukkiri_after_tender'), 'sukkiri_after_tender', 'sukkiri_after_tender',
             None, None, '分开后的反应'),
        ]),
        entry('alice-rapem', 'alice', 'reimu', 1, [
            ('pin-warn', 1, 'anatomy_peni_extend', 'idle', 'sukkiri_manic', 'surprise', '宣言'),
            ('pin-chase', 3, 'sukkiri_alice_chase', 'flee', 'sukkiri_manic', 'teary', '追击与逃跑'),
            ('pin-contact', ceil(5 / pin_cycle)*pin_cycle, 'sukkiri_alice_loop', 'sukkiri_held_loop',
             None, None, '从后方压制'),
            ('pin-contact', length('alice', 'sukkiri_pair_climax'), 'sukkiri_pair_climax', 'sukkiri_held_climax',
             None, None, '压制动作与挣扎'),
            ('pin-release', length('alice', 'sukkiri_after_manic'), 'sukkiri_after_manic', 'droop',
             None, 'teary', '分离与恢复'),
        ]),
    ]


# The six walkthroughs of emotion regulation P2 (user 12-16; design emotion-regulation §5), quoted phase for phase from
# EmotionWalkthroughTest.theShowcaseQuotesTheseTrajectories (not hand-picked): (title, bold phases, timid phases), each phase a face and
# its ticks. The last phase of a story is where the face stays; it is shown for LAST_HOLD seconds.
WALKTHROUGHS = (
    ('笑着看孩子受伤', [('happy', 20), ('surprise', 100), ('afraid', 138), ('wary_turned', 220), ('confused_small', 142)],
     [('happy', 20), ('surprise', 16), ('horrified', 357), ('teary', 227)]),
    ('平静时一声雷', [('neutral', 20), ('surprise', 100), ('afraid', 84), ('wary_turned', 133), ('confused_small', 116), ('neutral', 167)],
     [('neutral', 20), ('surprise', 16), ('horrified', 84), ('afraid', 174), ('wary_turned', 277), ('confused_small', 49)]),
    ('哭着被亲油安慰', [('teary', 20), ('neutral', 10), ('teary_smile', 20), ('closed_smile', 47), ('neutral', 12), ('satisfied', 10),
                     ('closed_smile', 511)],
     [('teary', 20), ('neutral', 10), ('teary_smile', 20), ('closed_smile', 47), ('neutral', 53), ('satisfied', 10), ('closed_smile', 470)]),
    ('噗咕比拼输了', [('puff_open', 40), ('braced_glare', 40), ('surprise', 12), ('afraid', 79), ('neutral', 421)],
     [('puff_open', 20), ('braced_glare', 40), ('surprise', 12), ('afraid', 121), ('neutral', 379)]),
    ('满足时慢慢冻僵', [('satisfied', 20), ('neutral', 20), ('endure', 20), ('cold', 100), ('neutral', 10), ('endure', 290), ('neutral', 10),
                     ('cold', 790), ('frozen', 100)],
     [('satisfied', 20), ('neutral', 20), ('afraid', 20), ('cold', 100), ('afraid', 300), ('cold', 800), ('frozen', 100)]),
    ('开心时被弹得发懵', [('happy', 20), ('blank_confused', 20), ('flick_dull', 45), ('neutral', 82), ('satisfied', 228), ('happy', 25)],
     [('happy', 20), ('blank_confused', 20), ('flick_dull', 45), ('neutral', 211), ('satisfied', 124)]),
)
LAST_HOLD = 3


def emotion_regulation_showcase():
    """Package wp-emotion-p2 (user 12-16: 不会从极端情绪变成另一个极端情绪; bold and timid visibly differ): one page, the six walkthroughs
    back to back, the bold Marisa on the left and the timid Reimu on the right, each with its own face steps and their real durations
    (a story's last face stays LAST_HOLD seconds). Static `side-by-side` stance (both face the camera), `idle` clip throughout: a face-only showcase. A caption
    changes whenever either face does and names both faces and how long each stands."""
    import asset_index
    names = asset_index.names()['face']
    ordinal = '一二三四五六'
    steps, peer_steps = [], []

    def seconds(ticks):
        return round(ticks / 20, 2)

    for number, (story, bold, timid) in enumerate(WALKTHROUGHS):
        bold = [list(phase) for phase in bold]
        timid = [list(phase) for phase in timid]
        for phases in (bold, timid):
            phases[-1][1] = LAST_HOLD * 20
        total = max(sum(t for _, t in bold), sum(t for _, t in timid))
        for phases in (bold, timid):
            phases[-1][1] += total - sum(t for _, t in phases)
        peer_steps += [dict(clip='idle', duration=seconds(t), tempo=1, faces=[[0, face]]) for face, t in timid]

        def at(phases, tick):
            start = 0
            for i, (face, t) in enumerate(phases):
                if tick < start + t:
                    return face, '此后保持' if i == len(phases) - 1 else f'{seconds(t)} 秒'
                start += t
            return phases[-1][0], '此后保持'

        cuts = sorted({0, total, *[sum(t for _, t in bold[:i]) for i in range(len(bold))],
                       *[sum(t for _, t in timid[:i]) for i in range(len(timid))]})
        for a, b in zip(cuts, cuts[1:]):
            face, own = at(bold, a)
            peer, peer_own = at(timid, a)
            caption = f'第{ordinal[number]}段 {story} —— 胆大：{names[face][0]}（{own}）｜胆小：{names[peer][0]}（{peer_own}）'
            steps.append(dict(clip='idle', duration=seconds(b - a), tempo=1, faces=[[0, face]], stance='side-by-side', caption=caption))
    return [dict(id='cross_showcase', title=title('showcase', 'cross_showcase'), category='performances', tag='look-only',
                 loop=False, model='marisa', steps=steps, partner=dict(model='reimu', scale=1, loop=False, steps=peer_steps))]


# The three eaters of wp-emotion-meal (user 11-29: 丧亲之后进食，吃到好吃的应该是比较平淡或者比较开心，不应该欣喜若狂), quoted from
# GladFaceTest.theThreeEatersOfThePreviewCardQuotedByTheShowcase: a face and its ticks per phase, the same liked food (a fine bite).
MEAL_EATERS = (
    ('深陷丧亲', [('teary', 20), ('teary_smile', 20), ('side_teary', 100)]),
    ('快平复', [('neutral', 20), ('closed_smile', 8), ('satisfied', 60), ('neutral', 52)]),
    ('没心没肺', [('neutral', 20), ('sparkle', 8), ('satisfied', 60), ('neutral', 52)]),
)


def meal_mood_showcase():
    """Package wp-emotion-meal: one page, the three eaters two at a time (the player draws two bodies): Marisa on the left and Reimu on
    the right, deep grief with near rest, near rest with carefree, deep grief with carefree, each face with its real stay. Static
    `side-by-side` stance, `idle` clip: a face-only showcase. A caption changes whenever either face does and names both eaters."""
    import asset_index
    names = asset_index.names()['face']
    steps, peer_steps = [], []
    for left, right in ((0, 1), (1, 2), (0, 2)):
        (left_name, left_phases), (right_name, right_phases) = MEAL_EATERS[left], MEAL_EATERS[right]

        def at(phases, tick):
            start = 0
            for face, ticks in phases:
                if tick < start + ticks:
                    return face
                start += ticks
            return phases[-1][0]

        total = sum(t for _, t in left_phases)
        assert total == sum(t for _, t in right_phases)
        cuts = sorted({0, total, *[sum(t for _, t in p[:i]) for p in (left_phases, right_phases) for i in range(len(p))]})
        for a, b in zip(cuts, cuts[1:]):
            face, peer = at(left_phases, a), at(right_phases, a)
            caption = f'{left_name}：{names[face][0]}｜{right_name}：{names[peer][0]}'
            steps.append(dict(clip='idle', duration=round((b - a) / 20, 2), tempo=1, faces=[[0, face]], stance='side-by-side', caption=caption))
            peer_steps.append(dict(clip='idle', duration=round((b - a) / 20, 2), tempo=1, faces=[[0, peer]]))
    return [dict(id='meal_mood_showcase', title=title('showcase', 'meal_mood_showcase'), category='performances', tag='look-only',
                 loop=False, model='marisa', steps=steps, partner=dict(model='reimu', scale=1, loop=False, steps=peer_steps))]


def moment_entry_id(ident):
    if ident == 'excited_leak':
        return 'leak'
    if ident in MOMENTS or ident in ATTACHMENT_MOMENTS:
        return ident
    return MOMENT_ALIASES.get(ident, 'moment-'+ident)


def compatible_models(models, faces, steps, extra_faces=()):
    clips = {step['clip'] for step in steps}
    expressions = {face for step in steps for _, face in step['faces']}.union(extra_faces)
    return [model['id'] for model in models if clips <= model['clips'].keys() and all(
        resolve(faces, model['id'], face) in model['textures'] for face in expressions)]


def performance_lines(audio, event):
    lines = {}
    candidates = sorted((line for line in audio if line['age'] == 'adult' and event in line['events']),
                        key=lambda line: (line['shared'], line['events'][0] != event))
    for line in candidates:
        lines.setdefault(line['species'], dict(text=line['zh'], duration=line['ticks'] / 20, audio=line['url']))
    return lines


def build_entries(catalog, items):
    authored = read(ASSETS/'yukkuri_presentation/moments.json')['moments']
    faces = read(ASSETS/'yukkuri_presentation/face_library.json')
    models = catalog['models']
    entries = []

    for ident, (source, captions) in MOMENTS.items():
        row = authored[source] if source else dict(loop=False, steps=[
            dict(clip=clip, tempo=1, intensity=1, faces=[[0, face]])
            for clip, face in (('startle', 'surprise'), ('brace', 'teary'), ('idle', 'side_teary'))])
        steps = [dict(step, caption=caption) for step, caption in zip(row['steps'], captions, strict=True)]
        variants = compatible_models(models, faces, steps)
        if not source:  # a form whose leak starts below its mouth card has no layer to show
            variants = [model for model in variants if (ASSETS/f'textures/props/leak/{model}_stream.png').is_file()]
        assert variants, ident
        entry = dict(id=ident, category='performances', tag='look-only', title=title('showcase', ident),
                     variants=variants, steps=steps, loop=row['loop'], moment=source,
                     speech=performance_lines(catalog['audio'], SPEECH[ident]))
        if not source:
            entry['leak'] = LEAK
        if ident == 'fright_vomit':
            entry.update(loop=False, filling=True)
        entries.append(entry)

    for ident, row in ATTACHMENT_MOMENTS.items():
        moment = authored[row['moment']] if 'moment' in row else {}
        entries.append(dict(id=ident, category='performances', tag='look-only', title=title('showcase', ident), **{**moment, **row}))
    entries.extend(staged_performances(models))
    entries.extend(emotion_regulation_showcase())
    entries.extend(meal_mood_showcase())

    # Aim below the eyes on the cheek, then at the shipped hair-wound sample site.
    hair_site = read(ASSETS/'yukkuri_presentation/hair_wounds.json')['models']['reimu']['sample_sites']['hair']
    scratch = dict(grade=2, sites=[(.42, -1.7), (hair_site['az'], hair_site['y'])])
    entries.append(dict(id='strike_scratches', category='performances', tag='look-only',
                        title=title('showcase', 'strike_scratches'), model='reimu', loop=False, steps=[
        dict(clip='idle', faces=[], tempo=1, duration=.45),
        dict(clip='startle', faces=[[0, 'surprise']], tempo=1, scratch=scratch, caption='受击'),
        dict(clip='idle', faces=[[0, 'side_teary']], tempo=1, duration=2.5, scratch=scratch, caption='脸颊与头发留下擦伤'),
    ]))

    for source, row in authored.items():
        # A generated crossing lead-in (`lead`, export_moments.lead_variants) is its row played after a few faces, not a row of its own.
        if source in MOMENT_ALIASES or row.get('lead'):
            continue
        variants = compatible_models(models, faces, row['steps'],
                                     [row['condition_face']] if 'condition_face' in row else ())
        assert variants, source
        entries.append(dict(id=moment_entry_id(source), category='performances', tag='look-only',
                            title=title('row', source), variants=variants, moment=source, **row))

    for model in models:
        ident = model['id']
        entries.append(dict(id='model-'+ident, category='models', tag='look-only', title=model['name'],
                            model=ident, clip='idle', detail=model['group']))
        for clip in model['clips']:
            entries.append(dict(id=f'motion-{clip}-{ident}', category='performances', tag='look-only',
                                title=title('clip', clip), model=ident, clip=clip))

    for item in items:
        entries.append(dict(id=item['id'].replace(':', '-', 1), category='props',
                            tag='look-only' if item['image'] else 'behaviour',
                            title=item['title'], image=item['image'], detail=item['visual'], summary=item['summary']))

    names = {model['id']: model['name'] for model in models}
    ages = {'adult': '成体', 'young': '幼语', 'juvenile': '子体', 'baby': '赤体', 'song': '哼唱'}
    for sound in catalog['audio']:
        entries.append(dict(id='sound-'+sound['id'], category='sounds', tag='look-only',
                            title=sound['zh'] or sound['ja'] or sound['id'],
                            speaker=names[sound['species']], detail=ages[sound['age']],
                            japanese=sound['ja'], audio=sound['url']))

    assert len({entry['id'] for entry in entries}) == len(entries)
    return dict(entries=entries, models={model['id']: dict(
        name=model['name'], scale=model['formScale'], textures=model['textures'],
        expressions=faces['models'][model['id']]['selectable'], eyes=eye_corners(model['id'])) for model in models},
        momentClips=moment_clip_durations(), faceAnimations=faces['animations'], faceMarks=faces['marks'],
        faceLabels={ident: ' · '.join(label) for ident, label in faces['labels'].items()})


def eye_corners(ident):
    """{left, right: vertices at the upper left, upper right and lower left corner of an eye card's front} (YukkuriModel.eyeCorners);
    the player puts the marks at the temple by them. Empty for a form without eye cards."""
    model = read(ASSETS/f'yukkuri/{ident}.json')
    found = {}
    for part in model['parts']:
        side = part['name'].removeprefix('face_eye_')
        if side in ('left', 'right'):
            front = [(i, *model['vertices'][i*8+3:i*8+5]) for i in range(part['start'], part['start']+part['count']) if model['vertices'][i*8+7] < -.5]
            found[side] = [min(front, key=key)[0] for key in (lambda p: p[1]+p[2], lambda p: p[2]-p[1], lambda p: p[1]-p[2])]
    return found


def write_entries(catalog, items, out):
    data = build_entries(catalog, items)
    temporary = out/'entries.tmp'
    temporary.write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':'))+'\n', encoding='utf-8')
    temporary.replace(out/'entries.json')
    print(f"Indexed {len(data['entries'])} live player entries.")
    return data
