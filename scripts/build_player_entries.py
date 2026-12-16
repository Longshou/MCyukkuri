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

# The showcases this file defines (MOMENTS, ATTACHMENT_MOMENTS, staged_performances, strike_scratches): one Chinese name and a one-line
# description each (presentation/README.md 命名).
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


LEAK = dict(stage='adult', selfControl=50, stimulus='drop', seed=1, pressure=65)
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
            ('feed-offer', 1.4, 'feed_child', 'drink', 'satisfied', 'open_smile', '近身递喂'),
            ('feed-finish', 1.4, 'nuzzle', 'joy_hop', 'happy', 'satisfied', '幼体吞咽'),
            ('feed-finish', 1.1, 'idle', 'idle', 'happy', 'satisfied', '亲子停留'),
        ]),
        entry('adult-pairing', 'marisa', 'reimu', 1, [
            ('court-greet', 1.4, 'greet', 'greet', 'happy', 'happy', '双方回应'),
            ('court-aside', .8, 'waddle', 'idle', 'closed_smile', 'closed_smile', '靠向身侧'),
            ('rub', length('marisa', 'snuggle_left'), 'snuggle_left', 'snuggle_right',
             'closed_smile', 'closed_smile', '并排蹭脸'),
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
            dict(clip=clip, tempo=1, intensity=1, faces=[])
            for clip in ('startle', 'brace', 'idle')])
        steps = [dict(step, caption=caption) for step, caption in zip(row['steps'], captions, strict=True)]
        leak_faces = ('leak_startle', 'leak_flow', 'side_teary') if not source else ()
        variants = compatible_models(models, faces, steps, leak_faces)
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
        if source in MOMENT_ALIASES:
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
        expressions=faces['models'][model['id']]['selectable']) for model in models},
        momentClips=moment_clip_durations(), faceAnimations=faces['animations'],
        faceLabels={ident: ' · '.join(label) for ident, label in faces['labels'].items()})


def write_entries(catalog, items, out):
    data = build_entries(catalog, items)
    temporary = out/'entries.tmp'
    temporary.write_text(json.dumps(data, ensure_ascii=False, separators=(',', ':'))+'\n', encoding='utf-8')
    temporary.replace(out/'entries.json')
    print(f"Indexed {len(data['entries'])} live player entries.")
    return data
