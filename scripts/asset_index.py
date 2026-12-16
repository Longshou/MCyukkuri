"""The asset index: every face, clip, presentation row and their small atoms (family, situation, hold, cue, capability tag, coverage
tier) with one Chinese name, both-direction relations, uniform pictures and artist worklists. Read-only over the sources.

    <py> scripts/asset_index.py --check            # every id named, names unique, no dangling reference; exit 1 on a problem
    <py> scripts/asset_index.py --report           # counts and worklist sizes
    <py> scripts/asset_index.py --render [--force] # draw missing or stale pictures into <previews>/wiki/media/index/
    <py> scripts/asset_index.py --json FILE        # write the index JSON (the wiki build writes <previews>/wiki/data/asset-index.json)

Only the names are hand-written, each beside the id it names as `name: [name, description]` (presentation/README.md 命名; the
`names()` sources below). Everything else is derived at build time from the face registry, the clip data of the runtime models and
the lore recipe, the presentation data
(`moments.json`, `holds.json`, `coverage.json`, `expressions.json`), the emote table, a text scan of the Java sources (reaction calls,
face literals, `YukkuriAction` uses, `Performances.play`) and the museum scenarios (log fields their smoke expectations name).
Pages: `wiki_assets.py` renders the expression / motion / performance parts of the wiki from the same dict.
"""
import argparse
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
import fnmatch
import hashlib
from functools import lru_cache
import json
import os
from pathlib import Path
import re
import subprocess
import sys

import check_presentation as CP
import face_catalog_data as D
import presentation_atoms_data as P

ROOT = D.ROOT
LIB = D.LIB
ASSETS = D.ASSETS
PRESENTATION = ASSETS/'yukkuri_presentation'

# Kinds named in the index. Vocabulary kinds first, then the assets.
VOCAB = ('kind', 'family', 'situation', 'face_kind', 'motion_family', 'motion_tier', 'row_kind', 'hold', 'cue', 'tag', 'tier',
         'emotion_tag', 'cause', 'intensity', 'scope', 'motion_fit')
ASSET_KINDS = ('face', 'clip', 'row', 'entry', 'showcase')
# The vocabulary this index defines itself: the kinds, the row kinds it derives (build) and its fallback motion family and tier for a
# clip the motion catalogue gives none.
KIND_NAMES = {
    'face': ('表情', '一张脸：眼、眉、嘴、泪与腮红的组合，双帧脸的第二帧随第一帧'),
    'clip': ('动作片段', '一段身体动作，长度、循环与标记点由片段数据给出'),
    'row': ('演出行', '把动作片段、节奏、表情时间线与提示排成步骤的一段演出'),
    'entry': ('演出入口', '代码请求的语义编号，按当时的事实选出一条演出行'),
    'showcase': ('放映室组合', '只在放映室里组合播放的演示，不是游戏数据行'),
    'family': ('情绪族', '一张脸表达的情绪大类'),
    'situation': ('身体情境', '只有身体处在某种处境时才显示的脸'),
    'face_kind': ('表情来源', '表情是标准认可、派生合成、成年状态、遗骸还是种族专属'),
    'motion_family': ('动作族', '动作片段按用途分的大类'),
    'motion_tier': ('动作分级', '基本、组合、专用或未分级'),
    'row_kind': ('演出行类别', '演出行由谁请求：行为、反应、群体、身体状态、入口或兜底'),
    'hold': ('停留档', '演出脸停留多久的三档范围'),
    'cue': ('提示符号', '头顶出现的情绪符号'),
    'tag': ('能力标签', '片段要求的身体结构或身份，决定哪些形态能做'),
    'tier': ('覆盖级', '某类形态要能直接播放哪些演出'),
    'emotion_tag': ('含义标签', '情绪族内更细的情绪含义，写明适合哪些起因'),
    'cause': ('起因', '个体此刻遇到了什么，含义标签按它判断是否贴切'),
    'intensity': ('强度', '情绪有多强的五级刻度，与好受程度的梯子档位分开'),
    'scope': ('专属范围', '表情或动作只给哪些形态、成长阶段、行为或性格使用'),
    'motion_fit': ('动作情绪适配', '一段动作能承载哪些情绪与强度'),
}
ROW_KIND_NAMES = {
    'behavior': ('行为演出', '某个行为进行中时播放'),
    'reaction': ('反应演出', '对白事件触发的短反应'),
    'group': ('群体演出', '两只以上个体一起做'),
    'condition': ('状态演出', '身体状态成立时优先显示'),
    'entry': ('入口选用', '由演出入口按事实选中'),
    'family': ('族默认', '情绪族的默认演出，回退链的落点'),
    'fallback': ('兜底', '找不到演出时的最后兜底'),
    'standalone': ('独立演出', '由代码或放映室直接点名'),
}
FALLBACK_NAMES = dict(motion_family={'other': ('未分类', '分级表没有登记用途的运行片段')}, motion_tier={'runtime': ('未分级', '运行模型里有、分级表未登记')})
REFERENCE_FORMS = ('reimu', 'marisa', 'alice', 'patchouli', 'chen', 'myon', 'flandre', 'remilia')
LATIN = re.compile(r'[A-Za-z]')
# Log fields that name a presentation id in a scenario's smoke expectations or notes.
SCENE_FIELDS = re.compile(r'\b(face|shown|from|to|clip|beat|behavior|expression)(?:=|: )\\?\(?\??(?::)?([a-z][a-z0-9_]+(?:\|[a-z][a-z0-9_]+)*)')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def named(rows):
    """{id: (name, description)} of the definitions in `rows` that carry a `name`."""
    return {i: tuple(row['name']) for i, row in rows.items() if 'name' in row}


@lru_cache(None)
def names():
    """{kind: {id: (name, description)}}, each read beside its definition: the face registry (faces, families and their meaning
    tags, situations, kinds), motions/tiers.json (clips and the runtime-only clips, families, tiers, capability groups),
    moments.json (rows, entries), holds.json, coverage.json, emotions.json (causes, intensity, scopes, fit classes), the emote
    source and the showcase table of build_player_entries.py."""
    import runpy
    import build_player_entries
    reg = read(LIB/'expressions/registry.json')
    tiers = read(LIB/'motions/tiers.json')
    vocab = read(LIB/'presentation/emotions.json')
    moments = D.moments()
    scopes = vocab['scopes']
    icons = runpy.run_path(str(LIB/'emotes/emotes.py'))['ICONS']
    return dict(kind=dict(KIND_NAMES), row_kind=dict(ROW_KIND_NAMES),
                face=named({f: row for f, row in reg['faces'].items() if not row.get('frame_of')}), family=named(reg['families']),
                emotion_tag={t: v for spec in reg['families'].values() for t, v in named(spec['tags']).items()},
                situation=named(reg['situations']), face_kind=named(reg['kinds']),
                clip=named(tiers['clips']) | named(tiers['runtime_clips']),
                motion_family=named(tiers['families']) | FALLBACK_NAMES['motion_family'],
                motion_tier=named(tiers['tier_rule']) | FALLBACK_NAMES['motion_tier'], tag=named(tiers['groups']),
                row=named(moments['moments']), entry=named(moments['performances']),
                hold=named(read(LIB/'presentation/holds.json')['tiers']), tier=named(read(LIB/'presentation/coverage.json')['tiers']),
                cause=named(vocab['causes']), intensity=named(vocab['intensity']),
                scope=named(scopes['forms']) | named(scopes['stage']) | named(scopes['temper']),
                motion_fit=named(vocab['motion_fit']['classes']), cue={i['id']: tuple(i['name']) for i in icons},
                showcase=dict(build_player_entries.SHOWCASES))


def name_of(kind, ident):
    return names().get(kind, {}).get(ident, ('', ''))[0]


def desc_of(kind, ident):
    return names().get(kind, {}).get(ident, ('', ''))[1]


# ---- forms -----------------------------------------------------------------------------------------------------------------------

@lru_cache(None)
def forms():
    """[dict(id, name, group, tier, tags, clips)] of the runtime forms; tier is full / basic by coverage.json."""
    cfg = read(LIB/'presentation/coverage.json')
    ids, tags = CP.forms_and_tags()
    have = {f: set(clips) for f, clips in runtime_specs().items()}
    roles = {f: (n, g) for f, n, g in P.forms()}
    out = []
    for f in ids:
        basic = any(fnmatch.fnmatch(f, p) for p in cfg['basic_forms'])
        out.append(dict(id=f, name=roles[f][0], group=roles[f][1], tier='basic' if basic else 'full',
                        aquatic=bool(tags[f] & set(cfg['aquatic_tags'])), tags=sorted(tags[f]), clips=have[f]))
    return out


# ---- code scan -------------------------------------------------------------------------------------------------------------------

KIND_EN = {'反应调用': 'call', '提供者返回': 'provider', '比较/集合': 'compare', '表格': 'table', '其他': 'other'}


def face_code(ids):
    """face id -> [(file, line, kind)] from the reaction-call scan and the quoted face literals (kind: call / provider / compare /
    table / other)."""
    out = defaultdict(set)
    for s in D.reaction_sites(frozenset(ids)):
        for f in s['faces']:
            out[f].add((s['file'], s['line'], 'call'))
    for f, places in D.java_literals(frozenset(ids)).items():
        for file, line, kind in places:
            out[f].add((file, line, KIND_EN[kind]))
    return {f: sorted(v) for f, v in out.items()}


CLIP_LINE = re.compile(r'playAction|\bact\(|Action|[Cc]lip|motion|Reaction\(|[Bb]eat|Gesture')


@lru_cache(None)
def action_constants():
    """`YukkuriAction` constant name -> clip id."""
    text = D.java_text(D.PKG/'entity/YukkuriAction.java')
    return dict(re.findall(r'^\s+([A-Z][A-Z0-9_]*)\("([a-z0-9_.]+)"', text, re.M))


@lru_cache(None)
def behavior_constants():
    """`Behaviors` constant name -> behaviour id (the presentation arbiter plays a behaviour id of the same name as its clip)."""
    return dict(re.findall(r'static\s+final\s+String\s+([A-Z][A-Z0-9_]*)\s*=\s*"([a-z0-9_]+)"', D.java_text(D.PKG/'entity/Behaviors.java')))


def clip_code(clip_ids):
    """clip id -> [(file, line, kind)]: `YukkuriAction.X` uses (enum), `Behaviors.X` uses whose behaviour id is the clip's name
    (behavior: the arbiter plays it as the clip), and quoted clip ids (literal) — anywhere for an id with an underscore, and for a
    one-word id (`eat`, `run`) only on a line that plays or names a clip. The two constant files themselves are skipped."""
    consts = action_constants()
    behaviors = {k: v for k, v in behavior_constants().items() if v in clip_ids}
    pattern = re.compile(r'"(' + '|'.join(sorted(map(re.escape, clip_ids), key=len, reverse=True)) + r')"')
    use = re.compile(r'\b(YukkuriAction|Behaviors)\.([A-Z][A-Z0-9_]*)\b')
    skip = {'entity/YukkuriAction.java', 'entity/Behaviors.java'}
    out = defaultdict(set)
    for path in D.java_files():
        rel = D.rel(path)
        if any(rel.endswith(s) for s in skip):
            continue
        for number, line in enumerate(D.blank_lines(path), 1):
            for owner, name in use.findall(line):
                if owner == 'YukkuriAction' and name in consts:
                    out[consts[name]].add((rel, number, 'enum'))
                elif owner == 'Behaviors' and name in behaviors:
                    out[behaviors[name]].add((rel, number, 'behavior'))
            for clip in set(pattern.findall(line)):
                if '_' in clip or CLIP_LINE.search(line):
                    out[clip].add((rel, number, 'literal'))
    return {c: sorted(v) for c, v in out.items()}


def entry_code():
    """semantic id -> [(file, line)] of the literal `Performances.play` calls."""
    out = defaultdict(set)
    for path in D.java_files():
        text = D.java_text(path)
        for match in CP.PLAY.finditer(text):
            args = CP.call_arguments(text, match.end())
            if len(args) >= 2:
                for literal in re.findall(r'"([^"\\]*)"', args[1]):
                    out[literal].add((D.rel(path), text.count('\n', 0, match.start())+1))
    return {k: sorted(v) for k, v in out.items()}


def event_code(ids):
    """dialogue event -> [(file, line)] of the reaction calls that pass it (the reactions table maps events to rows)."""
    out = defaultdict(set)
    for s in D.reaction_sites(frozenset(ids)):
        for e in s['events']:
            out[e].add((s['file'], s['line']))
    return {k: sorted(v) for k, v in out.items()}


def row_literals(row_ids):
    """row id -> [(file, line)] where Java names a row directly (fallback rows, condition rows)."""
    pattern = re.compile(r'"(' + '|'.join(sorted(map(re.escape, row_ids), key=len, reverse=True)) + r')"')
    out = defaultdict(set)
    for path in D.java_files():
        for number, line in enumerate(D.blank_lines(path), 1):
            for row in set(pattern.findall(line)):
                out[row].add((D.rel(path), number))
    return {k: sorted(v) for k, v in out.items()}


def scenes(ids):
    """id -> [scenario ids] whose smoke expectations, watch notes or notes name it in a log field."""
    import museum_scenarios as MS
    out = defaultdict(list)
    for s in MS.S:
        text = ' '.join([s.watch or '', s.note or '', *map(str, (s.smoke or {}).get('expect', ())), *map(str, (s.smoke or {}).get('forbid', ()))])
        found = set()
        for m in SCENE_FIELDS.finditer(text):
            found |= set(m.group(2).split('|')) & ids
        for i in sorted(found):
            out[i].append(s.id)
    return out


# ---- the index -------------------------------------------------------------------------------------------------------------------

@lru_cache(None)
def runtime_specs():
    """form -> {clip: dict(duration, loop)} exactly as the runtime model carries it (own clips, compatible revisions, behavior clips)."""
    from review_models import compatible_revisions
    out = {}
    for form in P.form_clips():
        model = read(ASSETS/f'yukkuri/{form}.json')
        clips = dict(model.get('clips', {}))
        for revision in compatible_revisions(form, model):
            clips.update(revision['clips'])
        clips.update(model.get('behavior_clips', {}))
        out[form] = {c: dict(duration=v['duration'], loop=v.get('loop', False)) for c, v in clips.items()}
    return out


def tags_of(clip):
    return sorted(CP.tags_of(P.recipe()['clips'], clip)) or []


def is_showcase(entry):
    """A live-player performance entry that is not a data row's own entry nor a single clip."""
    return entry['category'] == 'performances' and not entry['id'].startswith(('moment-', 'motion-'))


def player_performances():
    """The showcase entries of the live player, built from the same catalogue the hub uses (about 20 seconds)."""
    import build_review_catalog
    import build_player_entries
    return [e for e in build_player_entries.build_entries(build_review_catalog.catalog(), [])['entries'] if is_showcase(e)]


def build(player_entries=None):
    """The whole index as one JSON-ready dict. `player_entries`: the live player's showcase entries when the caller has them."""
    reg = D.registry()
    face_ids = [f for f, r in reg.items() if not r.get('frame_of')]
    moments = D.moments()
    tiers_map = D.tiers()
    recipe = P.recipe()['clips']
    form_rows = forms()
    form_ids = [f['id'] for f in form_rows]
    have = {f['id']: f['clips'] for f in form_rows}
    lib = D.face_library()
    selectable = {m: set(row['selectable']) for m, row in lib['models'].items()}

    clip_ids = sorted(set().union(*have.values()) | set(tiers_map) | set(recipe))
    rows_src = D.moment_rows()
    row_ids = [r['id'] for r in rows_src]

    # -- clips (their own face spans first: faces read them) --
    spans = defaultdict(list)
    for source, clip, _, _, sp, _ in D.clip_faces():
        for a, b, face in sp:
            spans[clip].append(dict(t0=round(a, 3), t1=round(b, 3), face=face, source=source))
    ccode = clip_code(clip_ids)
    clips = {}
    for c in clip_ids:
        t = tiers_map.get(c, {})
        # ClipMarkers' table first (what the game times), else the first form that carries the clip (house, toilet revisions)
        table = D.clip_table().get(c) or next((runtime_specs()[f][c] for f in form_ids if c in runtime_specs()[f]), None)
        r = recipe.get(c, {})
        seconds = table['duration'] if table else r.get('duration')
        clips[c] = dict(name=name_of('clip', c), desc=desc_of('clip', c), family=t.get('family') or 'other', tier=t.get('tier') or 'runtime',
                        seconds=round(float(seconds), 3) if seconds else None,
                        loop=bool(table['loop'] if table else r.get('loop', False)),
                        requires=tags_of(c), base=r.get('base'), forms=[f for f in form_ids if c in have[f]],
                        faces=spans.get(c, []), rows=[], code=[list(x) for x in ccode.get(c, [])], callers=t.get('callers', []),
                        scenes=[], image=None, in_recipe=c in recipe, library_only=r.get('library_only', ''))

    # -- rows --
    keys = defaultdict(list)
    for table in ('behaviors', 'reactions', 'groups', 'conditions'):
        for key, row in moments[table].items():
            keys[row].append(dict(table=table, key=key))
    entry_of = defaultdict(list)
    for sid, e in moments['performances'].items():
        for r in e['rows']:
            entry_of[r['row']].append(sid)
    family_default = {v['default']: k for k, v in moments['families'].items()}
    ecode = event_code(set(reg))
    rlit = row_literals(row_ids)
    raw = moments['moments']
    rows = {}
    for r in rows_src:
        rid = r['id']
        src = raw[rid]
        k = keys.get(rid, [])
        kind = (k[0]['table'][:-1] if k else 'entry' if rid in entry_of else 'family' if rid in family_default
                else 'fallback' if rid.startswith('fallback_') else 'standalone')
        steps = []
        for s in r['steps']:
            steps.append(dict(clip=s['clip'], tempo=s['tempo'], intensity=s['intensity'], seconds=round(s['seconds'], 3),
                              faces=s['faces'], emote=s['emote'], particle=s['particle'], sound=s['sound']))
        clip_set = {s['clip'] for s in r['steps']}
        code = sorted({tuple(x) for kk in k if kk['table'] == 'reactions' for x in ecode.get(kk['key'], [])} | set(rlit.get(rid, [])))
        rows[rid] = dict(name=name_of('row', rid), desc=desc_of('row', rid), kind=kind, loop=r['loop'], seconds=round(r['seconds'], 3),
                         steps=steps, keys=k, entries=entry_of.get(rid, []), family=family_default.get(rid),
                         hold=src.get('hold'), lean=src.get('lean'), bound=bool(src.get('bound')),
                         condition=src.get('face_condition'), condition_face=src.get('condition_face'),
                         clips=sorted(clip_set), faces=sorted({f for s in r['steps'] for _, f in s['faces']} | ({src['condition_face']} if src.get('condition_face') else set())),
                         code=[list(x) for x in code], scenes=[], play={}, showcases=[])
        for c in clip_set:
            if c in clips:
                clips[c]['rows'].append(rid)

    # -- per-form play: same rule as check_presentation.coverage --
    cfg = read(LIB/'presentation/coverage.json')
    aquatic = set(cfg['aquatic_tags'])
    row_tags = {rid: set().union(*(CP.tags_of(recipe, c) for c in rows[rid]['clips'])) for rid in rows}
    for f in form_rows:
        tags = set(f['tags'])
        for rid, row in rows.items():
            need = row_tags[rid]
            if need & aquatic and not tags & aquatic:
                state = 'never'
            elif not need <= tags:
                state = 'never'
            elif set(row['clips']) <= have[f['id']]:
                state = 'direct'
            else:
                state = 'fallback' if f['tier'] == 'basic' else 'gap'
            row['play'][f['id']] = state

    # -- semantic entries --
    pcode = entry_code()
    entries = {sid: dict(name=name_of('entry', sid), desc=desc_of('entry', sid), family=e['family'], rows=e['rows'],
                         code=[list(x) for x in pcode.get(sid, [])])
               for sid, e in moments['performances'].items()}

    # -- showcases: live-player compositions that are not data rows --
    showcases = {}
    for e in player_entries if player_entries is not None else player_performances():
        sid = e['id']
        steps = []
        for s in e.get('steps', []):
            sec = s.get('duration') or D.clip_seconds(s['clip'])/(s.get('tempo') or 1)
            steps.append(dict(clip=s['clip'], tempo=s.get('tempo', 1), intensity=s.get('intensity', 1), seconds=round(sec, 3),
                              faces=[list(f) for f in s.get('faces', [])], emote=s.get('emote', ''), particle=s.get('particle', ''),
                              sound=s.get('sound', ''), caption=s.get('caption', '')))
        partner = e.get('partner') or {}
        clip_set = {s['clip'] for s in steps} | {s['clip'] for s in partner.get('steps', [])} | ({partner['clip']} if partner.get('clip') else set())
        face_set = {f for s in steps for _, f in s['faces']} | {f for s in partner.get('steps', []) for _, f in s.get('faces', [])}
        if e.get('leak'):
            face_set |= {'leak_startle', 'leak_flow', 'side_teary'}
        showcases[sid] = dict(name=name_of('showcase', sid), desc=desc_of('showcase', sid), row=e.get('moment'), steps=steps,
                              clips=sorted(clip_set), faces=sorted(face_set), loop=bool(e.get('loop')),
                              seconds=round(sum(s['seconds'] for s in steps), 3),
                              models=list(e.get('variants') or ([e['model']] if 'model' in e else [])),
                              partner=dict(model=partner['model']) if partner.get('model') else None)
    for sid, s in showcases.items():
        if s['row'] in rows:
            rows[s['row']]['showcases'].append(sid)
        for c in s['clips']:
            if c in clips:
                clips[c].setdefault('showcases', []).append(sid)

    # -- faces --
    fcode = face_code(set(reg))
    refs = D.data_refs(frozenset(reg))
    dynamic = D.dynamic_uses(frozenset(reg))
    pred = moments.get('predator_faces', {})
    faces = {}
    for f in face_ids:
        r = reg[f]
        frames = [f] + ([f+'_b'] if f+'_b' in reg and reg[f+'_b'].get('frame_of') == f else [])
        code = sorted({tuple(x) for fr in frames for x in fcode.get(fr, [])})
        faces[f] = dict(name=name_of('face', f), desc=desc_of('face', f), family=r.get('family'), situation=r.get('situation'),
                        rung=r.get('rung'), kind=r['kind'], frames=frames, frame_ticks=r.get('frame_ticks'),
                        open_mouth=bool(r.get('open_mouth')), reserved=r.get('reserved', ''), restricted=r.get('models'),
                        forms=[m for m in form_ids if f in selectable.get(m, set())],
                        clips=sorted({c for c, row in clips.items() if any(s['face'] in frames for s in row['faces'])}),
                        rows=sorted(rid for rid, row in rows.items() if set(frames) & set(row['faces'])),
                        code=[list(x) for x in code], data=sorted({d for fr in frames for d in refs.get(fr, [])}),
                        dynamic=any(fr in dynamic for fr in frames),
                        predator=[[a, b] for a, b in pred.items() if f in (a, b)], scenes=[], image=None,
                        showcases=sorted(sid for sid, s in showcases.items() if set(frames) & set(s['faces'])))

    # -- scenes --
    found = scenes(set(faces) | set(clips) | {k['key'] for rr in rows.values() for k in rr['keys']} | set(rows))
    for f, rec in faces.items():
        rec['scenes'] = sorted({s for fr in rec['frames'] for s in found.get(fr, [])})
    for c, rec in clips.items():
        rec['scenes'] = sorted(found.get(c, []))
    for rid, rec in rows.items():
        rec['scenes'] = sorted({s for k in rec['keys'] for s in found.get(k['key'], [])} | set(found.get(rid, [])))

    vocab = {k: {i: dict(name=v[0], desc=v[1]) for i, v in names().get(k, {}).items()} for k in VOCAB}
    holds = read(LIB/'presentation/holds.json')['tiers']
    for h, band in holds.items():
        if h in vocab['hold']:
            vocab['hold'][h].update(lo=band['lo'], hi=band['hi'], tail=band['tail'])
    emotes = {e['id']: e for e in read(ASSETS/'textures/emote/emotes.json')['emotes']}
    index = dict(format=1, vocab=vocab, forms=[{k: v for k, v in f.items() if k != 'clips'} | dict(clips=len(f['clips'])) for f in form_rows],
                 faces=faces, clips=clips, rows=rows, entries=entries, showcases=showcases,
                 cues=sorted(emotes), predator_faces=pred, identical=[list(p) for p in D.identical_pairs()])
    index['worklists'] = worklists(index)
    index['counts'] = counts(index)
    return index


# ---- worklists -------------------------------------------------------------------------------------------------------------------

def base_clips():
    """Clips every form must have: those whose requires is just `all` (the shared base actions)."""
    recipe = P.recipe()['clips']
    return sorted(c for c in recipe if CP.tags_of(recipe, c) == {'all'} and 'library_only' not in recipe[c])


def worklists(ix):
    faces, clips, rows = ix['faces'], ix['clips'], ix['rows']
    form_by = {f['id']: f for f in ix['forms']}
    have = {f: set(clips) for f, clips in runtime_specs().items()}
    out = {}

    # 1. per-form missing clips, by tier
    family_clips = {c for rid, r in rows.items() if r['family'] for c in r['clips']}
    need_basic = (set(base_clips()) | family_clips) & set(clips)
    missing = defaultdict(lambda: dict(forms=set(), rows=set()))
    fallback = defaultdict(lambda: dict(forms=set(), rows=set()))
    for rid, r in rows.items():
        for f, state in r['play'].items():
            if state in ('gap', 'fallback'):
                bucket = missing if state == 'gap' else fallback
                for c in set(r['clips']) - have[f]:
                    bucket[(f, c)]['rows'].add(rid)
    gaps = []
    for (f, c), v in sorted(missing.items()):
        gaps.append(dict(form=f, tier=form_by[f]['tier'], clip=c, rows=sorted(v['rows'])))
    for f in form_by.values():
        if f['tier'] == 'basic':
            for c in sorted(need_basic - have[f['id']]):
                gaps.append(dict(form=f['id'], tier='basic', clip=c, rows=sorted(rid for rid, r in rows.items() if c in r['clips'])))
    out['form_gaps'] = gaps
    later = defaultdict(lambda: dict(forms=set(), rows=set()))
    for (f, c), v in fallback.items():
        later[c]['forms'].add(f)
        later[c]['rows'] |= v['rows']
    out['basic_later'] = [dict(clip=c, forms=sorted(v['forms']), rows=sorted(v['rows'])) for c, v in sorted(later.items(), key=lambda kv: (-len(kv[1]['rows']), kv[0]))]
    aquatic_forms = [f['id'] for f in ix['forms'] if f['aquatic']]
    out['aquatic'] = [dict(row=rid, forms=[f for f in aquatic_forms if rows[rid]['play'][f] == 'direct'],
                           missing=[f for f in aquatic_forms if rows[rid]['play'][f] != 'direct'])
                      for rid in CP.coverage()['aquatic']['rows']]
    out['form_matrix'] = [dict(form=f['id'], tier=f['tier'], clips=f['clips'],
                               **{state: sum(r['play'][f['id']] == state for r in rows.values()) for state in ('direct', 'fallback', 'gap', 'never')})
                          for f in ix['forms']]

    # 2. names and pictures
    unnamed = []
    for kind, table in (('face', faces), ('clip', clips), ('row', rows), ('entry', ix['entries']), ('showcase', ix['showcases'])):
        for i, rec in table.items():
            if not rec['name'] or not rec['desc']:
                unnamed.append(dict(kind=kind, id=i))
    for kind in VOCAB:
        for i in vocab_ids(ix, kind):
            if i not in names().get(kind, {}):
                unnamed.append(dict(kind=kind, id=i))
    out['unnamed'] = unnamed
    out['unrendered'] = [dict(kind='face', id=f) for f, r in faces.items() if not r['image']] + \
                        [dict(kind='clip', id=c) for c, r in clips.items() if r['forms'] and not r['image']]

    # 3. faces only code reaches (migration targets)
    out['code_only_faces'] = [dict(face=f, sites=len(r['code'])) for f, r in sorted(faces.items(), key=lambda kv: -len(kv[1]['code']))
                              if r['code'] and not r['rows'] and not r['clips']]
    out['code_heavy_faces'] = [dict(face=f, sites=len(r['code']), rows=len(r['rows'])) for f, r in sorted(faces.items(), key=lambda kv: -len(kv[1]['code']))
                               if len(r['code']) >= 10]

    # 4. orphans
    out['orphan_faces'] = [dict(face=f, reserved=r['reserved']) for f, r in faces.items()
                           if not (r['code'] or r['rows'] or r['clips'] or r['data'] or r['dynamic'] or r['predator'] or r['showcases'])]
    bases = {c['base'] for c in clips.values() if c['base']}
    out['orphan_clips'] = [dict(clip=c, forms=len(r['forms'])) for c, r in clips.items()
                           if not (r['code'] or r['rows'] or r['callers'] or c in bases or r.get('showcases'))]
    recipe = P.recipe()['clips']
    out['stray_clips'] = [dict(form=f, clip=c, missing=sorted(CP.tags_of(recipe, c) - set(form_by[f]['tags'])))
                          for f in form_by for c in sorted(have[f]) if c in recipe and 'library_only' not in recipe[c]
                          and not CP.tags_of(recipe, c) <= set(form_by[f]['tags'])]
    out['formless_clips'] = [dict(clip=c, in_recipe=r['in_recipe'], library_only=r['library_only']) for c, r in clips.items() if not r['forms']]
    out['orphan_rows'] = [dict(row=rid) for rid, r in rows.items()
                          if not (r['keys'] or r['entries'] or r['family'] or r['code'] or r['showcases'])]

    # 5. dangling references
    dangling = []
    for rid, r in rows.items():
        for c in r['clips']:
            if c not in clips:
                dangling.append(dict(where=f'row {rid}', missing=f'clip {c}'))
        for f in r['faces']:
            if f not in D.registry():
                dangling.append(dict(where=f'row {rid}', missing=f'face {f}'))
    for c, r in clips.items():
        for s in r['faces']:
            if s['face'] not in D.registry():
                # An authoring span the motion exporter resolves through face_fallback (else neutral): reported, not a failure.
                dangling.append(dict(where=f'clip {c} ({s["source"]})', missing=f'face {s["face"]}', export_fallback=True))
    for name, clip in action_constants().items():
        if clip not in clips:
            dangling.append(dict(where=f'YukkuriAction.{name}', missing=f'clip {clip}'))
    for sid, e in ix['entries'].items():
        for r in e['rows']:
            if r['row'] not in rows:
                dangling.append(dict(where=f'entry {sid}', missing=f'row {r["row"]}'))
    for s in D.reaction_sites(frozenset(D.registry())):
        if not s['dynamic_face']:
            for value in D.strings(s['face_text']):
                if value and value not in D.registry():
                    dangling.append(dict(where=f'{s["file"]}:{s["line"]}', missing=f'face {value}'))
    for sid, s in ix['showcases'].items():
        if s['row'] and s['row'] not in rows:
            dangling.append(dict(where=f'showcase {sid}', missing=f'row {s["row"]}'))
        for c in s['clips']:
            if c not in clips:
                dangling.append(dict(where=f'showcase {sid}', missing=f'clip {c}'))
        for f in s['faces']:
            if f not in D.registry():
                dangling.append(dict(where=f'showcase {sid}', missing=f'face {f}'))
    out['dangling'] = dangling

    # 6. duplicates
    near = D.near_faces()
    out['identical_faces'] = [dict(a=a, b=b) for a, b in ix['identical']]
    out['near_faces'] = sorted({tuple(sorted((a, b))) + (why,) for a, rows_ in near.items() for b, why in rows_ if why != '完全相同'})
    out['near_faces'] = [dict(a=a, b=b) for a, b, _ in out['near_faces']]
    same = defaultdict(list)
    for rid, r in rows.items():
        sig = json.dumps([r['loop'], r['hold'], r['lean'], r['bound'], r['condition'], r['condition_face'],
                          [[s['clip'], s['tempo'], s['intensity'], s['faces'], s['emote']] for s in r['steps']]])
        same[sig].append(rid)
    out['same_rows'] = [sorted(v) for v in same.values() if len(v) > 1]

    # 7. other label fields that differ from the name table
    out['name_copies'] = name_copies(ix)
    return out


def emotion_vocab_ids(kind):
    """The ids of a kind of the emotion vocabulary (the registry's families and their tags, presentation/emotions.json)."""
    doc = read(LIB/'presentation/emotions.json')
    if kind == 'emotion_tag':
        return {t for f in read(LIB/'expressions/registry.json')['families'].values() for t in f['tags']}
    if kind == 'cause':
        return set(doc['causes'])
    if kind == 'intensity':
        return set(doc['intensity'])
    if kind == 'scope':
        s = doc['scopes']
        return set(s['forms']) | set(s['stage']) | set(s['temper'])
    return set(doc['motion_fit']['classes'])


def vocab_ids(ix, kind):
    """The ids a vocabulary kind must name, from the data."""
    reg = read(LIB/'expressions/registry.json')
    if kind == 'family':
        return set(reg['families'])
    if kind == 'situation':
        return set(reg['situations'])
    if kind == 'face_kind':
        return {f['kind'] for f in ix['faces'].values()}
    if kind == 'motion_family':
        return {c['family'] for c in ix['clips'].values()}
    if kind == 'motion_tier':
        return {c['tier'] for c in ix['clips'].values()}
    if kind == 'row_kind':
        return {r['kind'] for r in ix['rows'].values()}
    if kind == 'hold':
        return set(read(LIB/'presentation/holds.json')['tiers'])
    if kind == 'cue':
        return set(ix['cues'])
    if kind == 'tag':
        return set(P.recipe()['groups'])
    if kind == 'tier':
        return {'full', 'basic', 'aquatic'}
    if kind in ('emotion_tag', 'cause', 'intensity', 'scope', 'motion_fit'):
        return emotion_vocab_ids(kind)
    if kind == 'kind':
        return set(ASSET_KINDS) | set(VOCAB) - {'kind'}
    return set()


def name_copies(ix):
    """[dict(kind, id, file, value, name)]: label fields elsewhere (presets, the in-game viewer catalog, the lore recipe) that differ
    from the name table. They are older copies; the table is the authority."""
    out = []
    index = read(LIB/'expressions/index.json')['presets']
    for f, rec in ix['faces'].items():
        if f in index and rec['name']:
            label = read(LIB/index[f]).get('label')
            if label and label != rec['name']:
                out.append(dict(kind='face', id=f, file=index[f], value=label, name=rec['name']))
    viewer = {c: n for fam in read(PRESENTATION/'viewer_catalog.json')['families'] for c, n in fam['clips']}
    recipe = P.recipe()['clips']
    for c, rec in ix['clips'].items():
        if c in viewer and viewer[c] != rec['name']:
            out.append(dict(kind='clip', id=c, file='yukkuri_presentation/viewer_catalog.json', value=viewer[c], name=rec['name']))
    return out


def counts(ix):
    rel = sum(len(r['clips']) + len(r['rows']) + len(r['code']) + len(r['scenes']) + len(r['data']) for r in ix['faces'].values())
    rel += sum(len(r['faces']) + len(r['rows']) + len(r['code']) + len(r['scenes']) + len(r['forms']) for r in ix['clips'].values())
    rel += sum(len(r['steps']) + len(r['keys']) + len(r['entries']) + len(r['scenes']) for r in ix['rows'].values())
    w = ix['worklists']
    return dict(faces=len(ix['faces']), clips=len(ix['clips']), rows=len(ix['rows']), entries=len(ix['entries']),
                showcases=len(ix['showcases']), named=sum(len(v) for v in names().values()), relations=rel,
                code_sites=sum(len(r['code']) for t in ('faces', 'clips', 'rows') for r in ix[t].values()),
                scenes_linked=len({s for t in ('faces', 'clips', 'rows') for r in ix[t].values() for s in r['scenes']}),
                **{k: len(v) for k, v in w.items()})


# ---- checker ---------------------------------------------------------------------------------------------------------------------

def name_problems(ix):
    """Missing names, stale ids, Latin letters and duplicate names within a kind."""
    found = [f'{u["kind"]} {u["id"]}: no name or no description beside its definition' for u in ix['worklists']['unnamed']]
    live = dict(face=set(ix['faces']), clip=set(ix['clips']), row=set(ix['rows']), entry=set(ix['entries']), showcase=set(ix['showcases']))
    for kind in VOCAB:
        live[kind] = vocab_ids(ix, kind)
    for kind, table in names().items():
        if kind not in live:
            found.append(f'names: unknown kind {kind!r}')
            continue
        for i in sorted(set(table) - live[kind]):
            found.append(f'{kind} {i}: named but no such id (stale)')
        seen = defaultdict(list)
        for i, (name, desc) in table.items():
            if LATIN.search(name):
                found.append(f'{kind} {i}: name {name!r} has Latin letters')
            if LATIN.search(re.sub(r'`[^`]*`', '', desc)):
                found.append(f'{kind} {i}: description has Latin letters outside backquotes')
            seen[name].append(i)
        for name, ids in seen.items():
            if name and len(ids) > 1:
                found.append(f'{kind}: {len(ids)} ids share the name {name!r}: {", ".join(sorted(ids))}')
    return found


def problems(ix):
    found = name_problems(ix)
    found += [f'dangling: {d["where"]} names a missing {d["missing"]}' for d in ix['worklists']['dangling'] if not d.get('export_fallback')]
    return found


# Visible text of an index page that still shows an id: a Latin token outside an id marker (`class="aid"`), <code> or <small class="aid">.
class TextScan:
    def __init__(self):
        from html.parser import HTMLParser

        class Parser(HTMLParser):
            def __init__(p):
                super().__init__()
                p.skip, p.depth, p.hits = 0, [], []

            def handle_starttag(p, tag, attrs):
                if tag in ('br', 'img', 'input', 'meta', 'link', 'hr', 'source', 'wbr'):
                    return
                cls = (dict(attrs).get('class') or '').split()
                # ids and source notes (class aid), code, and the scene and archive-topic cards (their own titles) are not index labels
                hide = tag in ('code', 'script', 'style') or 'aid' in cls or 'vcard-scene' in cls or 'vcard-topic' in cls
                p.depth.append(hide)
                p.skip += hide

            def handle_endtag(p, tag):
                if tag in ('br', 'img', 'input', 'meta', 'link', 'hr', 'source', 'wbr') or not p.depth:
                    return
                p.skip -= p.depth.pop()

            def handle_data(p, data):
                if not p.skip and re.search(r'[a-z]{2,}_[a-z0-9_]+|\b[a-z]{3,}\b', data):
                    p.hits.append(data.strip()[:60])
        self.Parser = Parser

    def untranslated(self, html):
        """Visible text fragments that look like an id (snake_case or a bare lowercase word)."""
        main = html[html.find('<main'):html.find('<footer')] if '<main' in html else html
        p = self.Parser()
        p.feed(main)
        return p.hits


def page_problems(out):
    """Untranslated labels on the generated index pages under <out>/wiki."""
    scan = TextScan()
    found = []
    wiki = Path(out)/'wiki'
    pages = [wiki/'cat'/n for n in ('expressions.html', 'motions.html', 'asset-index.html', 'asset-worklists.html')]
    for sub in ('expression', 'motion', 'performance'):
        pages += sorted((wiki/sub).glob('*.html'))
    for page in pages:
        if page.is_file():
            for hit in scan.untranslated(page.read_text(encoding='utf-8')):
                found.append(f'{page.relative_to(out).as_posix()}: untranslated label {hit!r}')
    return found


# ---- pictures --------------------------------------------------------------------------------------------------------------------

PICTURE = dict(size=160, view=[0, 5], camera=[0, 7.2, 0.72, 13.2], background=(0xee, 0xe8, 0xdd), frames=4)


def previews_dir():
    shared = Path(subprocess.check_output(['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=ROOT, text=True).strip()).parent
    return Path(os.environ.get('MCYUKKURI_PREVIEWS', shared/'.local/previews')).resolve()


def media_dir(out):
    return Path(out)/'wiki/media/index'


def picture_form(forms_list):
    """The reference form among those that have an asset: reimu first, then a fixed order, then the first by id."""
    for f in REFERENCE_FORMS:
        if f in forms_list:
            return f
    return sorted(forms_list)[0] if forms_list else None


def clip_times(seconds, loop):
    n = PICTURE['frames']
    return [round(seconds*i/n, 3) for i in range(n)] if loop else [round(seconds*i/(n-1), 3) for i in range(n)]


@lru_cache(None)
def renderer_digest():
    h = hashlib.sha256(json.dumps(PICTURE).encode())
    for p in (ROOT/'scripts/render_preview_strip.cjs', ROOT/'scripts/preview.py', ROOT/'standards/yukkuri-library/runtime/render.js'):
        if p.is_file():
            h.update(p.read_bytes())
    return h.hexdigest()


def file_digest(*paths):
    h = hashlib.sha256(renderer_digest().encode())
    for p in paths:
        h.update(str(p).encode())
        if Path(p).is_file():
            h.update(Path(p).read_bytes())
    return h.hexdigest()[:20]


def picture_jobs(ix):
    """[(kind, id, form, digest, spec)] of every picture the index wants."""
    jobs = []
    tex = ASSETS/'textures/entity'
    for f, rec in ix['faces'].items():
        form = picture_form(rec['forms'])
        if not form:
            continue
        for fr in rec['frames']:
            jobs.append(('face', fr, form, file_digest(ASSETS/f'yukkuri/{form}.json', tex/form/f'{fr}.png'), dict(face=fr)))
    revisions = [PRESENTATION/n for n in ('motion_corrections.json', 'toilet_contact.json', 'house_ecology.json', 'face_library.json')]
    for c, rec in ix['clips'].items():
        form = picture_form(rec['forms'])
        if not form or rec['seconds'] is None:
            continue
        jobs.append(('clip', c, form, file_digest(ASSETS/f'yukkuri/{form}.json', *revisions), dict(clip=c)))
    return jobs


def manifest(out):
    path = media_dir(out)/'manifest.json'
    return read(path) if path.is_file() else {}


def attach_images(ix, out):
    """Mark each face / clip record with its picture (relative to <out>) when the picture is present and current."""
    have = manifest(out)
    jobs = {(k, i): (form, digest) for k, i, form, digest, _ in picture_jobs(ix)}
    stale = []
    for kind, table in (('face', ix['faces']), ('clip', ix['clips'])):
        for i, rec in table.items():
            frames = rec['frames'] if kind == 'face' else [i]
            pics = []
            for fr in frames:
                job = jobs.get((kind, fr))
                entry = have.get(f'{kind}:{fr}')
                if job and entry and (media_dir(out)/entry['file']).is_file():
                    pics.append(dict(src=f'wiki/media/index/{entry["file"]}', form=entry['form']))
                    if entry['digest'] != job[1]:
                        stale.append(dict(kind=kind, id=fr))
            if kind == 'face':
                rec['image'] = pics[0] if pics else None
                rec['image_b'] = pics[1] if len(pics) > 1 else None
            else:
                rec['image'] = pics[0] if pics else None
    ix['worklists']['unrendered'] = [dict(kind='face', id=f) for f, r in ix['faces'].items() if not r['image'] and r['forms']] + \
                                    [dict(kind='clip', id=c) for c, r in ix['clips'].items() if r['forms'] and r['seconds'] and not r['image']]
    ix['worklists']['stale_pictures'] = stale
    ix['counts'].update(unrendered=len(ix['worklists']['unrendered']), stale_pictures=len(stale))
    return ix


def render(ix, out, node='node', force=False, workers=3):
    """Draw every missing or stale picture with the shared offline renderer; returns the number drawn."""
    import argparse as ap
    import tempfile
    from PIL import Image
    import preview

    target = media_dir(out)
    for sub in ('faces', 'clips'):
        (target/sub).mkdir(parents=True, exist_ok=True)
    have = manifest(out)
    todo = [j for j in picture_jobs(ix) if force or have.get(f'{j[0]}:{j[1]}', {}).get('digest') != j[3]
            or not (target/have.get(f'{j[0]}:{j[1]}', {}).get('file', '-')).is_file()]
    size = PICTURE['size']
    bg = PICTURE['background']
    tmp = ROOT/'.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)

    def one(job):
        kind, ident, form, digest, spec = job
        with tempfile.TemporaryDirectory(prefix='asset-index-', dir=tmp) as d:
            stage = Path(d)
            if kind == 'face':
                opts = ap.Namespace(model=form, prop=None, clip='idle', face=spec['face'], partner=None, before=None,
                                    size=[size, size], view=PICTURE['view'], node=node, camera=PICTURE['camera'])
                frames = preview.render_strip(opts, stage, [0])
            else:
                seconds = preview.clip_seconds(ROOT, form, ident)
                loop = preview.resolved_clip(ROOT, form, ident).get('loop', False)
                opts = ap.Namespace(model=form, prop=None, clip=ident, face=None, partner=None, before=None,
                                    size=[size, size], view=PICTURE['view'], node=node, camera=PICTURE['camera'])
                frames = preview.render_strip(opts, stage, clip_times(seconds, loop))
        sheet = Image.new('RGB', (size*len(frames), size), bg)
        for i, fr in enumerate(frames):
            sheet.paste(fr, (i*size, 0), fr)
        name = f'{kind}s/{ident}.png'
        sheet.save(target/name)
        return f'{kind}:{ident}', dict(file=name, form=form, digest=digest)

    done = 0
    with ThreadPoolExecutor(max_workers=workers) as pool:
        for key, entry in pool.map(one, todo):
            have[key] = entry
            done += 1
            if done % 20 == 0:
                print(f'  {done}/{len(todo)} pictures', file=sys.stderr)
                (target/'manifest.json').write_text(json.dumps(have, ensure_ascii=False, indent=0, sort_keys=True), encoding='utf-8')
    (target/'manifest.json').write_text(json.dumps(have, ensure_ascii=False, indent=0, sort_keys=True), encoding='utf-8')
    return done


# ---- CLI -------------------------------------------------------------------------------------------------------------------------

def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--check', action='store_true', help='exit 1 on a missing / duplicate / Latin name, a stale id or a dangling reference')
    ap.add_argument('--pages', action='store_true', help='with --check: also scan the generated index pages for untranslated labels')
    ap.add_argument('--report', action='store_true', help='print counts and worklist sizes')
    ap.add_argument('--render', action='store_true', help='draw missing or stale pictures')
    ap.add_argument('--force', action='store_true', help='with --render: redraw every picture')
    ap.add_argument('--json', help='write the index JSON to this file')
    ap.add_argument('--out', help='previews directory (default: MCYUKKURI_PREVIEWS or the main checkout .local/previews)')
    ap.add_argument('--node', default='node')
    ap.add_argument('--workers', type=int, default=3)
    args = ap.parse_args(argv)
    out = Path(args.out).resolve() if args.out else previews_dir()
    ix = build()
    if args.render:
        n = render(ix, out, args.node, args.force, args.workers)
        print(f'rendered {n} pictures into {media_dir(out)}')
    attach_images(ix, out)
    if args.json:
        Path(args.json).write_text(json.dumps(ix, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')
    if args.report or not (args.check or args.render or args.json):
        for k, v in ix['counts'].items():
            print(f'{k:<18} {v}')
    if args.check:
        found = problems(ix) + (page_problems(out) if args.pages else [])
        for p in found:
            print(p)
        print(f'asset index: {len(found)} problem(s)')
        return 1 if found else 0
    return 0


if __name__ == '__main__':
    sys.exit(main())
