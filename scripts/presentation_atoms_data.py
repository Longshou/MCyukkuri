"""Data side of the presentation-atoms preview (`preview.py presentation-atoms`): the proposed classification computed from the real
sources (per-form clip availability, capability groups of the lore recipe, face registry and FaceMood, the face-catalogue audit).
Read-only: it proposes, it never changes game code or data. Reuses face_catalog_data / face_catalog_audit.
"""
import fnmatch
import json
import re
from collections import Counter, defaultdict
from functools import lru_cache

import face_catalog_audit as A
import face_catalog_data as D

# The proposed emotion families. Each face of the registry is assigned from its preset group (art side) and its FaceMood
# (code side); where the two disagree or the code has no mood for it, the face is listed as "classification pending".
FAMILY_OF_GROUP = {
    '日常': '平常', '笑脸': '喜悦', '哭泣': '悲伤', '生气 / 鼓脸': '生气', '惊吓 / 困惑': '惊吓与困惑',
    '睡眠 / 生理': '身体状态（睡眠、饥饿、不适）', '动作表情': '动作中的脸（咀嚼、舔、喘、舌）', '特殊状态': '特殊状态（濒死、失神、被按住、僵硬）',
    '派生表情': '派生（由其他脸合成）', '成年状态': '成年状态', '专属': '专属', '遗骸': '遗骸',
}
FAMILY_ORDER = ['平常', '喜悦', '悲伤', '生气', '惊吓与困惑', '身体状态（睡眠、饥饿、不适）', '动作中的脸（咀嚼、舔、喘、舌）',
                '特殊状态（濒死、失神、被按住、僵硬）', '派生（由其他脸合成）', '成年状态', '专属', '遗骸']
MOOD_FAMILY = dict(SAD='悲伤', ANGRY='生气', FEAR='惊吓与困惑', JOY='喜悦', BITTERSWEET='苦乐（含泪笑）')

# Fallback target when a form lacks a clip and the clip has no `base`: the family default. The proposal, not current behaviour.
STAT_PROFILES = [('胆小/依恋深/自制弱', dict(boldness=10, attachment=90, selfControl=15, friendliness=30)),
                 ('普通', dict(boldness=50, attachment=50, selfControl=50, friendliness=50)),
                 ('胆大/疏离/自制强', dict(boldness=90, attachment=15, selfControl=85, friendliness=80))]


@lru_cache(None)
def forms():
    """[(id, name, group)] of the 24 runtime forms."""
    from build_review_catalog import current_roles
    return current_roles()


@lru_cache(None)
def form_clips():
    """form -> set of clip ids it can play (its own clips, behavior clips and corrections: the same set the runtime model carries)."""
    corrections = json.loads((D.ASSETS/'yukkuri_presentation/motion_corrections.json').read_text(encoding='utf-8'))['models']
    out = {}
    for form, row in corrections.items():
        base = json.loads((D.ASSETS/f'yukkuri/{form}.json').read_text(encoding='utf-8'))
        out[form] = set(base.get('clips', {})) | set(base.get('behavior_clips', {})) | set(row['clips'])
    return out


@lru_cache(None)
def recipe():
    return D.read(D.LIB/'motions/variants/lore/recipe.json')


def group_members(spec, all_forms):
    if isinstance(spec, list):
        return {f for f in all_forms if any(fnmatch.fnmatch(f, p) for p in spec)}
    only = {f for f in all_forms if any(fnmatch.fnmatch(f, p) for p in spec['only'])}
    return {f for f in only if not any(fnmatch.fnmatch(f, p) for p in spec.get('except', []))}


GROUP_LABEL = {
    'all': '所有形态', 'not_house': '非家油', 'prey': '非捕食种', 'breeding': '可繁殖（非家油/稀毛/歪脸/豆形）',
    'live_birth': '可胎生', 'marisa_braid': '魔理沙辫子', 'marisa_hat': '魔理沙帽子', 'aquatic_marisa': '帽船魔理沙',
    'marisa_midwife': '魔理沙接生', 'chen_tailed': '橙的尾巴', 'braid_feeders': '辫子递喂', 'reimu_mouth': '灵梦口含',
    'alice': '爱丽丝', 'patchouli': '帕秋莉'}


def capability_groups():
    """group id -> dict(members, clips) from the lore recipe's `groups` and each clip's `requires` tags."""
    all_forms = [f for f, _, _ in forms()]
    groups = recipe()['groups']
    clips_of = defaultdict(list)
    for name, row in recipe()['clips'].items():
        for tag in row.get('requires') or ['all']:
            clips_of[tag].append(name)
    return {g: dict(members=sorted(group_members(spec, all_forms)), clips=sorted(clips_of.get(g, []))) for g, spec in groups.items()}


def form_matrix():
    """[(form id, name, group, {group id: member?}, clip count, playable moment rows, missing rows)] for the capability matrix."""
    caps = capability_groups()
    rows = D.moment_rows()
    out = []
    for form, name, group in forms():
        have = form_clips().get(form, set())
        playable = [r['id'] for r in rows if {s['clip'] for s in r['steps']} <= have]
        out.append(dict(id=form, name=name, group=group, member={g: form in c['members'] for g, c in caps.items()},
                        clips=len(have), playable=len(playable), missing=[r['id'] for r in rows if r['id'] not in set(playable)]))
    return out


def clip_class():
    """How the clips split by the set of forms that have them: universal / form-limited, with the groups that explain each."""
    sets = defaultdict(list)
    union = set().union(*form_clips().values())
    for clip in union:
        who = tuple(sorted(f for f, c in form_clips().items() if clip in c))
        sets[who].append(clip)
    return sets


def partial_rows():
    """Moment rows some form cannot play from its own clips: [(row id, [form ids that can], [form ids that cannot])]."""
    all_forms = [f for f, _, _ in forms()]
    out = []
    for r in D.moment_rows():
        clips = {s['clip'] for s in r['steps']}
        ok = [f for f in all_forms if clips <= form_clips().get(f, set())]
        if len(ok) < len(all_forms):
            out.append((r['id'], ok, [f for f in all_forms if f not in ok], sorted(clips - set.intersection(*(form_clips()[f] for f in all_forms)))))
    return out


def fallback_clip(clip):
    """The shared base action a missing clip falls back to: its recipe `base` chain, else idle."""
    row = recipe()['clips'].get(clip, {})
    return row.get('base') or 'idle'


def hold_ticks(face_mood, tier, stats):
    """FaceTier.hold with no jitter: the tier's range at the lean the mood takes from the traits (mirrors FaceTier.lean)."""
    lo, hi = D.TIER_TICKS[tier]
    a, s, b, f = stats['attachment'], stats['selfControl'], stats['boldness'], stats['friendliness']
    lean = dict(SAD=.6*a/100+.4*(1-s/100), ANGRY=1-s/100, FEAR=1-b/100, JOY=f/100).get(face_mood, .5)
    return round(lo+(hi-lo)*max(0, min(1, lean)))


def faces_by_family(index):
    """family -> [entries], plus the faces whose art group and FaceMood disagree (classification pending)."""
    fam = defaultdict(list)
    pending = []
    for e in index:
        if e['frame_of']:
            continue
        family = FAMILY_OF_GROUP.get(e['group'], e['group'])
        mood_family = MOOD_FAMILY.get(e['mood'])
        if mood_family and e['mood'] != 'NEUTRAL':
            agree = mood_family == family or (mood_family.startswith('苦乐') and family in ('悲伤', '喜悦'))
            if not agree:
                pending.append((e['id'], family, mood_family, '艺术分组与 FaceMood 不一致'))
        elif family in ('悲伤', '生气', '喜悦') and e['mood'] == 'NEUTRAL':
            pending.append((e['id'], family, '无', 'FaceMood 表里没有这张脸（按平常处理）'))
        fam[family].append(e)
    for rows in fam.values():
        rows.sort(key=lambda e: (e['valence'] if e['valence'] is not None else 0, e['id']))
    return fam, pending


# ---- re-classifying the 168 audit findings --------------------------------------------------------------------------------------

CATEGORIES = [
    ('C1', '片段时长与循环只存一处', '共享层：Java 不再存时长，读 ClipMarkers', '共享层查表', 'action-table'),
    ('C2', '演出行是唯一权威（调用只传语义 ID）', '数据行：片段、时长、脸时间线由行给出，Java 调用不再写字面量', '数据行', 'clip-differs duration-differs face-conflict face-differs'),
    ('C3', '身体状态覆盖表', '数据表：姿态/状态 → 脸（带优先级），仲裁器读表，不写字面量', '数据行（状态覆盖表）', 'arbiter-literal:arbiter arbiter-fallback'),
    ('C4', '活动脸提供者改为声明演出 ID', '共享层：各系统声明“正在做的演出 ID”，脸来自行', '共享层查表', 'arbiter-literal:provider'),
    ('C5a', '一个事件在多个文件里重载（拆成语义 ID）', '数据行：按情境拆成多个语义 ID，对话事件与演出 ID 分开', '数据行', 'event:overloaded'),
    ('C5b', '同一处的个体分流（保留为选择规则）', '数据：选择器 when 条件 + lean 数值，规则可见', '选择规则（保留）', 'event:split'),
    ('C5c', '同一文件内多脸、无数值依据（逐处复核）', '先复核：是个体分流则进选择规则，不是则合并成一行', '待复核', 'event:review'),
    ('C6', '停留时长与情绪表等 Java 常量进数据', '数据：holds.json、注册表 family/rung 字段', '数据行', 'hardcode-global mood-table'),
    ('C7', '重复、无用、悬空的数据删除或登记', '数据清理：删除重复脸、孤行、死键；保留项写明原因', '删除重复原子', 'registry-unused dead-key orphan-row not-in-registry'),
    ('C8', '没有演出行的反应（补行或走家族默认行）', '数据行：补 reactions 行，或按（情绪族，强度）走家族默认行', '数据行', 'no-row'),
    ('C9', '同一片段在不同行配不同情绪（逐行确认）', '选择规则或拆片段：按情绪族选脸，不在行里混用', '待复核', 'clip-multi-face'),
]


def event_bucket(stats):
    """Preliminary bucket of an event shown with several faces: overloaded across files, split in one place, or unexplained."""
    sites, files, hinted = stats
    if files >= 3:
        return 'overloaded'
    if files == 1 and hinted:
        return 'split'
    return 'review'


@lru_cache(None)
def event_stats():
    ids = frozenset(D.registry())
    stat = re.compile(r'personality\(\)|selfControl|boldness|attachment|friendliness|unease|closeness|bond\.|BondLevels|temper|stage\(\)|newborn|adult|weak\(\)|young')
    by = defaultdict(list)
    for s in D.reaction_sites(ids):
        if not s['paired']:
            for e in s['events']:
                by[e].append(s)
    out = {}
    for event, calls in by.items():
        hints = 0
        for c in calls:
            lines = D.java_lines(D.ROOT/c['file'])
            hints += bool(stat.search(' '.join(lines[max(0, c['line']-14):c['line']+2])))
        out[event] = (len(calls), len({c['file'] for c in calls}), hints)
    return out


def classify(finding):
    """(category id, why) of one audit finding under the new model."""
    kind = finding['kind']
    if kind == 'action-table':
        return 'C1'
    if kind in ('clip-differs', 'duration-differs', 'face-conflict', 'face-differs'):
        return 'C2'
    if kind == 'arbiter-fallback':
        return 'C3'
    if kind == 'arbiter-literal':
        return 'C3' if finding['file'].endswith('PresentationArbiter.java') else 'C4'
    if kind in ('event-conflict', 'event-multi-face'):
        stats = event_stats().get(finding['ids'][0], (0, 0, 0))
        return {'overloaded': 'C5a', 'split': 'C5b', 'review': 'C5c'}[event_bucket(stats)]
    if kind in ('hardcode-global', 'mood-table'):
        return 'C6'
    if kind in ('registry-unused', 'dead-key', 'orphan-row', 'not-in-registry'):
        return 'C7'
    if kind == 'no-row':
        return 'C8'
    return 'C9'


def reclassified(findings):
    out = defaultdict(list)
    for f in findings:
        out[classify(f)].append(f)
    return out


# ---- worked examples ---------------------------------------------------------------------------------------------------------------

EXAMPLES = [
    ('ex-afraid', '害怕：同一演出，不同形态、不同胆量', 'reaction_afraid', 'FEAR', 'SHORT',
     ['reimu', 'marisa', 'chen_longtail', 'remilia', 'reimu_bean', 'house_reimu'],
     '全形态都可能害怕：动作必须每个形态都有（硬性覆盖）；停留长短由胆量（软权重）决定；捕食种经 predator_faces 换脸。'),
    ('ex-grief', '失去亲人：同一演出，依恋与自制不同', 'reaction_family_died', 'SAD', 'MEDIUM',
     ['reimu', 'marisa', 'alice', 'reimu_deibu', 'reimu_sparse', 'house_marisa'],
     '悲伤的停留由依恋与自制决定；眼泪强度（teary → cry）是同一家族梯子上的两级，由强度选，不由 Java 字面量选。'),
    ('ex-cold', '冷得发抖：家油没有这个动作', 'behavior_cold_shiver', 'NEUTRAL', 'MEDIUM',
     ['reimu', 'marisa', 'remilia', 'reimu_wasa', 'house_reimu', 'house_marisa'],
     '身体结构决定的能力缺口：家油形态没有该片段，必须回退到共享基础动作并记日志，而不是静默不演。'),
    ('ex-hat', '帽子滑落：只有戴帽的形态才有', 'reaction_hat_slipping', 'FEAR', 'SHORT',
     ['marisa', 'reimu', 'chen', 'house_marisa'],
     '附属物能力：要不要演由行为层先判断（有帽才会滑落），演出层只做“有帽形态”的覆盖检查，不做回退。'),
    ('ex-birth', '生产后：只有能繁殖的形态才会请求', 'reaction_birth', 'JOY', 'MEDIUM',
     ['reimu', 'marisa', 'remilia', 'reimu_bean', 'reimu_sparse', 'house_reimu'],
     '生态能力门：不能繁殖的形态根本不会走到这一行（行为层门控），所以不需要回退；检查器只验证“能请求的形态”都有数据。'),
]


def example_rows(example, rows_by_id, entries, predator_map, models):
    """Per-form resolution of one example row: clip availability and fallback, the face timeline after the predator remap, hold by stats."""
    _, _, row_id, mood, tier, form_ids, _ = example
    row = rows_by_id[row_id]
    names = {f: (n, g) for f, n, g in forms()}
    out = []
    for form in form_ids:
        have = form_clips()[form]
        steps = []
        for s in row['steps']:
            ok = s['clip'] in have
            steps.append(dict(clip=s['clip'], ok=ok, fallback=None if ok else fallback_clip(s['clip']), seconds=s['seconds'],
                              faces=[[t, predator_map.get(f, f) if form in ('remilia', 'flandre') else f] for t, f in s['faces']]))
        entry = entries.get('moment-'+row_id) if entries else None
        playable = entry is not None and form in entry
        out.append(dict(form=form, name=names[form][0], group=names[form][1], steps=steps, playable=playable))
    holds = [(label, hold_ticks(mood, tier, stats)) for label, stats in STAT_PROFILES]
    return row, out, holds
