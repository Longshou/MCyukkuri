"""Inconsistency audit for the face catalogue: where Java bypasses the face and presentation configuration. Read-only.

Every finding is a dict(kind, rank, title, file, line, does, config, effect, owner, ids): rank 1 is what a player sees (the
preview shows one thing and the game another, or two places disagree), rank 2 is a hard-coded bypass whose effect depends on
the case, rank 3 is a note or a likely dead entry. Nothing here fixes anything.
"""
import json
import re
import subprocess
from collections import defaultdict
from pathlib import Path

import face_catalog_data as D

KINDS = {
    'clip-differs': 'Java 动作与演出行片段不同',
    'face-conflict': '反应脸与演出行脸情绪相反',
    'face-differs': '反应脸与演出行脸不同',
    'duration-differs': '反应时长与演出行时长不同',
    'event-conflict': '同一事件用了情绪相反的脸',
    'event-multi-face': '同一事件在多处用了不同的脸',
    'action-table': 'YukkuriAction 写死的片段时长/循环与数据不同',
    'arbiter-literal': '仲裁器写死的脸',
    'arbiter-fallback': '仲裁器取片段脸时的写死回退',
    'no-row': '反应事件没有演出行',
    'orphan-row': '无人引用的演出行',
    'dead-key': '映射表键在 Java 里找不到',
    'not-in-registry': '发出的 ID 不在登记表里',
    'registry-unused': '登记了但没有任何发出点',
    'hardcode-global': '写在 Java 常量里的演出参数',
    'mood-table': '表情情绪表缺项',
    'clip-multi-face': '同一片段在不同演出行配不同的脸',
}


def finding(kind, rank, title, does, config, effect, owner, file='', line=0, ids=()):
    return dict(kind=kind, rank=rank, title=title, file=file, line=line, does=does, config=config, effect=effect, owner=owner,
                ids=list(ids))


def short(path):
    return path.split('mcyukkuri/', 1)[-1] if path else ''


def snippet(path, line):
    return D.java_lines(D.ROOT/path)[line-1].strip()[:140]


def action_ids():
    """YukkuriAction constant name -> (clip id, seconds, loop, line), read from the enum text."""
    text = (D.PKG/'entity/YukkuriAction.java').read_text(encoding='utf-8')
    return {m.group(1): (m.group(2), float(m.group(3)), m.group(4) == 'true', text.count('\n', 0, m.start(1))+1)
            for m in re.finditer(r'\n\s+([A-Z][A-Z0-9_]*)\("(\w+)",\s*([\d.]+),\s*(true|false)\)', text)}


def clip_of(site, actions):
    """The clip id a call passes, when it names a YukkuriAction constant."""
    text = site['clip_text']
    if not text:
        return None
    m = re.search(r'YukkuriAction\.([A-Z][A-Z0-9_]*)\b', text)
    if m and m.group(1) in actions:
        return actions[m.group(1)][0]
    ids = D.strings(text)
    return next(iter(ids)) if len(ids) == 1 else None


def javac_emitted(ids):
    """Faces the JDK-parsed scanner (scripts/FaceUsage.java) finds, or None when the project JDK is not installed."""
    shared = Path(subprocess.check_output(['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'], cwd=D.ROOT,
                                          text=True).strip()).parent
    java = next((shared/'.local/tools/java').glob('*/bin/java.exe'), None)
    if java is None:
        return None
    done = subprocess.run([str(java), '-Dstdout.encoding=UTF-8', str(D.ROOT/'scripts/FaceUsage.java'), str(D.JAVA)],
                          capture_output=True, text=True, encoding='utf-8')
    if done.returncode:
        return None
    return {line.split('\t', 1)[0]: line.split('\t', 1)[1].split(';') for line in done.stdout.splitlines() if '\t' in line}


def mood_clash(a, b):
    """Two sets of faces carry opposite feelings: both have a non-neutral mood and share none."""
    ma = {D.mood_of(f) for f in a} - {'NEUTRAL'}
    mb = {D.mood_of(f) for f in b} - {'NEUTRAL'}
    return bool(ma and mb and not (ma & mb))


def audit(index, rows):
    registry = D.registry()
    ids = frozenset(registry)
    data = D.moments()
    row_by = {r['id']: r for r in rows}
    reactions = data['reactions']
    sites = D.reaction_sites(ids)
    actions = action_ids()
    out = []
    by_event = defaultdict(list)
    for s in sites:
        if s['paired']:
            continue                    # face and event vary together (adult ? a : b): no pairing can be read from text
        for e in s['events']:
            by_event[e].append(s)

    # 1. reaction events that have a row: clip, face, duration against what the call passes
    for event, row_id in sorted(reactions.items()):
        row = row_by[row_id]
        calls = by_event.get(event, [])
        if not calls:
            continue
        row_faces = [f for st in row['steps'] for _, f in st['faces']]
        row_clip = row['steps'][0]['clip']
        java_faces = sorted({f for c in calls for f in c['faces']})
        for c in calls:
            clip = clip_of(c, actions)
            if clip and clip != row_clip:
                out.append(finding(
                    'clip-differs', 1, f'{event}：Java 播 {clip}，演出行 {row_id} 的片段是 {row_clip}',
                    f'调用 {c["method"]} 传入动作 {clip}（{snippet(c["file"], c["line"])}）',
                    f'reactions.{event} → {row_id}，第一步片段 {row_clip}',
                    '游戏只在播放的动作等于演出行第一步片段时才启用该行：不等则该行的符号、粒子、声音和脸整行不生效；放映室放的却是该行。',
                    '演出行（改成同一片段）或共享层（反应调用读演出行的片段）', c['file'], c['line'], [row_id, event]))
            if c['tick_value'] and row['seconds']:
                row_ticks = row['seconds']*20
                if abs(c['tick_value']-row_ticks) > max(10, .25*row_ticks):
                    out.append(finding(
                        'duration-differs', 1, f'{event}：Java 写 {c["tick_value"]} tick，演出行 {row_id} 是 {row["seconds"]:.2f} 秒',
                        f'{c["method"]} 的时长字面量 {c["tick_value"]} tick（{c["tick_value"]/20:.2f} 秒）',
                        f'{row_id} 总长 {row["seconds"]:.2f} 秒（{row_ticks:.0f} tick）',
                        '玩家看到的反应时长与放映室里的不同。', '演出行（时长由片段/tempo 推出）或共享层', c['file'], c['line'], [row_id, event]))
        if row_faces and java_faces and not set(java_faces) & set(row_faces):
            clash = mood_clash(java_faces, row_faces)
            first = calls[0]
            out.append(finding(
                'face-conflict' if clash else 'face-differs', 1 if clash else 2,
                f'{event}：Java 传入 {"/".join(java_faces)}，演出行 {row_id} 配 {"/".join(dict.fromkeys(row_faces))}',
                f'{len(calls)} 处反应调用把脸写成字面量 {"/".join(java_faces)}（例 {short(first["file"])}:{first["line"]}）'
                + (f'；另有 {sum(1 for c in calls if not c["faces"])} 处的脸来自变量或函数，文本里看不出' if any(not c['faces'] for c in calls) else ''),
                f'{row_id} 的脸时间线 {"→".join(dict.fromkeys(row_faces))}',
                '反应脸在仲裁里排在演出行脸之前，所以游戏显示 Java 传入的脸，放映室和数据里看到的是另一张'
                + ('，且情绪方向相反。' if clash else '。'),
                '演出行（脸）或共享层（反应调用不再传脸）', first['file'], first['line'], [row_id, event]))

    # 2. the same event with several faces
    for event, calls in sorted(by_event.items()):
        faces = sorted({f for c in calls for f in c['faces']})
        if len(faces) < 2:
            continue
        clash = len({D.mood_of(f) for f in faces} - {'NEUTRAL'}) > 1
        first = calls[0]
        where = '；'.join(f'{short(c["file"])}:{c["line"]} {"/".join(c["faces"])}' for c in calls[:6] if c['faces'])
        out.append(finding(
            'event-conflict' if clash else 'event-multi-face', 2 if clash else 3,
            f'事件 {event} 用了 {len(faces)} 种脸：{"/".join(faces)}',
            f'{len(calls)} 处调用：{where}{"…" if len(calls) > 6 else ""}',
            f'reactions 表{"有" if event in reactions else "无"}该事件的行' + (f'（{reactions[event]}）' if event in reactions else ''),
            '同一个事件在不同场合显示不同的脸' + ('，且包含相反情绪（' + '/'.join(sorted({D.MOOD_LABEL[D.mood_of(f)] for f in faces})) + '）。' if clash else '；可能是按个体状态有意分流，需要逐处确认。'),
            '数据行（统一脸，按数值分流写进数据）或共享层', first['file'], first['line'], [event]))

    # 3. reaction events without a row
    no_row = sorted(e for e in by_event if e not in reactions)
    with_clip = [e for e in no_row if any(c['clip_text'] for c in by_event[e])]
    out.append(finding(
        'no-row', 3, f'{len(no_row)} 个反应事件没有 reactions 行（其中 {len(with_clip)} 个由 Java 指定动作）',
        '脸、动作、时长都只在 Java 调用里；放映室无法预览', f'reactions 表只有 {len(reactions)} 行',
        '这些反应的脸与动作只能进游戏看，无法在预览页核对。', '数据行（补 reactions 行）', ids=no_row[:60]))

    # 4. YukkuriAction table against the clip data
    table = D.clip_table()
    action_file = 'src/main/java/io/github/longshou/mcyukkuri/entity/YukkuriAction.java'
    for name, (clip, seconds, loop, at) in actions.items():
        if clip not in table:
            out.append(finding('action-table', 2, f'YukkuriAction.{name}：片段 {clip} 在动作数据里不存在',
                               f'枚举写死 {seconds:g} 秒', 'ClipMarkers 找不到该片段，按 1 秒计',
                               '用 action.duration() 的反应和用 ClipMarkers 的演出行长度不一致。', '共享层', action_file, at, [clip]))
            continue
        real = table[clip]
        if abs(real['duration']-seconds) > .02:
            out.append(finding('action-table', 1, f'YukkuriAction.{name}：枚举 {seconds:g} 秒，片段数据 {real["duration"]:g} 秒',
                               f'枚举写死时长 {seconds:g} 秒（反应 tick 由它算）', f'ClipMarkers/片段数据 {real["duration"]:g} 秒（演出行时长由它算）',
                               '动作被截断或空等；同一动作在反应里和演出行里长度不同。', '共享层（枚举不再存时长，读 ClipMarkers）',
                               action_file, at, [clip]))
        if real['loop'] != loop:
            out.append(finding('action-table', 2, f'YukkuriAction.{name}：枚举 loop={str(loop).lower()}，片段数据 loop={str(real["loop"]).lower()}',
                               f'枚举写死循环标志 {loop}', f'片段数据循环标志 {real["loop"]}', '循环动作被当成单次播放或相反。',
                               '共享层', action_file, at, [clip]))

    # 5. rows whose clip is missing from the clip data (counted as one second)
    for r in rows:
        for st in r['steps']:
            if st['clip'] not in table:
                out.append(finding('action-table', 1, f'{r["id"]}：片段 {st["clip"]} 没有数据，按 1 秒计', '', '', '演出行时长错误。', '数据行', ids=[r['id']]))

    # 6. hard-coded face literals in the arbiter and the face-owning tables
    arbiter = 'src/main/java/io/github/longshou/mcyukkuri/entity/presentation/PresentationArbiter.java'
    literals = D.java_literals(ids)
    seen = set()
    for face, places in literals.items():
        for file, line, kind in places:
            if file == arbiter and (file, line) not in seen and kind in ('提供者返回', '其他', '比较/集合'):
                text = snippet(file, line)
                if '"' + face + '"' not in text or text.startswith('*') or text.startswith('//'):
                    continue
                seen.add((file, line))
                m = re.search(r'ExpressionClips\.(?:sample|sukkiri)\((?:[^;]*?,)\s*"(\w+)"', text)
                fallback = bool(m)
                out.append(finding(
                    'arbiter-fallback' if fallback else 'arbiter-literal', 2,
                    f'仲裁器 {line} 行写死 {face}', text,
                    '数据里没有对应的状态→脸行' if not fallback else '该片段的 expression_spans 为准，写死的只是没有时的回退',
                    '玩家看到的是这张脸，改数据行改不了它。', '共享层（姿态/状态→脸做成数据表）或数据行', file, line, [face]))
    # 6b. other face-providing literals (activityFace, expression providers) outside the reaction calls
    providers = defaultdict(list)
    for face, places in literals.items():
        for file, line, kind in places:
            if kind == '提供者返回' and file != arbiter and re.search(r'/(social|life|mind|predator|pet|settlement|aquatic|entity|status|body|care|house|intent|pose)/', file):
                text = snippet(file, line)
                if re.search(r'return\s+[^;]*"' + face + r'"|->\s*"' + face + r'"|\?\s*"' + face + '"', text):
                    providers[file].append((line, face))
    for file, places in sorted(providers.items(), key=lambda kv: -len(kv[1]))[:30]:
        out.append(finding(
            'arbiter-literal', 3, f'{short(file)}：{len(places)} 处面孔提供者返回写死的脸',
            '；'.join(f'{l} {f}' for l, f in places[:10]) + ('…' if len(places) > 10 else ''), '演出数据里没有对应的行',
            '这些脸来自 Java 的提供者（活动脸/情绪脸），在预览页无法核对。', '共享层或数据行', file, places[0][0], sorted({f for _, f in places})))

    # 7. orphan rows, dead keys
    mapped = {row for t in ('behaviors', 'reactions', 'groups', 'conditions') for row in data[t].values()}
    all_java = '\n'.join(D.java_text(p) for p in D.java_files())
    for r in rows:
        if r['id'] not in mapped and f'"{r["id"]}"' not in all_java and r['id'] not in (
                'leak', 'behavior_self_offer_give', 'behavior_self_offer_give_cry'):
            out.append(finding('orphan-row', 3, f'{r["id"]}：没有表映射也没有 Java 引用', '', f'行存在，{r["seconds"]:.2f} 秒，{len(r["steps"])} 步',
                               '游戏里不会播这一行（放映室可能仍在用）。', '数据行（删或接上）', ids=[r['id']]))
    constants_values = {v for v in D.constants().values() if isinstance(v, str)}
    for table in ('behaviors', 'reactions', 'groups', 'conditions'):
        for key in data[table]:
            if key not in constants_values and f'"{key}"' not in all_java:
                out.append(finding('dead-key', 3, f'{table}.{key}：Java 里没有这个键', '', f'{table} 表映射到 {data[table][key]}',
                                   '该映射可能永远不会被查到。', '数据行', ids=[data[table][key], key]))

    # 8. emitted ids not in the registry, registry ids with no emitter
    for s in sites:
        bad = sorted(f for f in D.strings(s['face_text']) if f not in registry and re.fullmatch(r'[a-z][a-z0-9]*(_[a-z0-9]+)*', f))
        for f in bad:
            out.append(finding('not-in-registry', 1, f'{f} 不在登记表里', f'{s["method"]} 传入 {f}', 'registry.json 无此 ID',
                               '客户端会报未知表情或退回默认脸。', '共享层或登记表', s['file'], s['line'], [f]))
    for name in D.FACE_TABLE_FILES:
        path = D.PKG/name
        if path.is_file():
            for number, line in enumerate(D.blank_lines(path), 1):
                for token in re.findall(r'"([a-z][a-z0-9]*(?:_[a-z0-9]+)*)"', line):
                    if token not in registry and token not in ('calming', 'neutral'):
                        out.append(finding('not-in-registry', 2, f'{name} 的表里有 {token}，不在登记表里', line.strip()[:120], 'registry.json 无此 ID',
                                           '该表项永远匹配不到真实表情。', '共享层', D.rel(path), number, [token]))
    javac = javac_emitted(ids)
    if javac:
        for f, where in sorted(javac.items()):
            if f not in registry and re.fullmatch(r'[a-z][a-z0-9_]*', f):
                out.append(finding('not-in-registry', 1, f'{f} 被 JDK 语法树扫描发现发出但不在登记表里', '；'.join(sorted(where))[:200],
                                   'registry.json 无此 ID', '同上。', '共享层或登记表', ids=[f]))
    for entry in index:
        u = entry['usage']
        if entry['frame_of']:
            continue
        if entry['reserved'] and (u['data'] or u['dynamic']):
            out.append(finding('registry-unused', 3, f'{entry["id"]}：登记写“保留、尚无发出点”，但运行数据已引用',
                               '、'.join(u['data']) or '按成因拼出的贴图名', f'registry.reserved = {entry["reserved"][:60]}',
                               '登记说明过时，不影响玩家。', '登记表（改说明）', ids=[entry['id']]))
        if not (u['moments'] or u['clips'] or u['predator'] or u['java'] or u['data'] or u['dynamic']):
            out.append(finding('registry-unused', 3 if entry['reserved'] else 2,
                               f'{entry["id"]}：没有任何发出点' + (f'（登记为保留：{entry["reserved"][:50]}）' if entry['reserved'] else ''),
                               '', f'registry.kind={entry["kind"]}', '玩家永远看不到这张脸。', '登记表（保留原因）或删除', ids=[entry['id']]))

    # 9. mood table gaps
    mood, _ = D.mood_tables()
    emitted = defaultdict(int)
    for s in sites:
        for f in s['faces']:
            emitted[f] += 1
    neutralish = {'neutral', 'sleep', 'sleepy', 'yawn', 'chewing', 'chewing_closed', 'thinking', 'look_down', 'drool', 'open_drool',
                  'waking', 'dull', 'confused', 'blank_confused', 'cold', 'frozen', 'dying', 'distaste', 'pursed'}
    gaps = sorted((f for f in emitted if f not in mood and f not in neutralish), key=lambda f: -emitted[f])
    out.append(finding('mood-table', 3, f'{len(gaps)} 张被反应调用发出的脸不在 FaceMood 情绪表里',
                       '、'.join(f'{f}×{emitted[f]}' for f in gaps[:25]), 'FaceMood.OF / VALENCE',
                       '不在表里的脸按“平常”处理：不参与持续时间随个性偏移、不参与平静回落和 FaceGate 限制。', '共享层（情绪表）', ids=gaps))

    # 10. global hard-coded numbers
    out.append(finding('hardcode-global', 2, '脸的停留时长是 Java 常量 FaceTier（30–60 / 70–130 / 160–320 tick）',
                       '反应的脸按档位和个性算停留，不读演出行时长', '演出行时长 = 片段长 / tempo',
                       '放映室里脸跟着演出行的时间线变；游戏里脸按档位持续再回落，两边节奏不同。', '共享层',
                       'src/main/java/io/github/longshou/mcyukkuri/entity/presentation/FaceTier.java', 14, ['FaceTier']))
    out.append(finding('hardcode-global', 2, '头顶符号：受惊漏尿的 leak_startle 写死为感叹号，符号只在步内前 2 秒显示',
                       'EmoteCue.select：leak_startle 脸 → exclaim；sweat 16 tick；step.seconds < 2 才显示', '演出行 step.emote 字段',
                       '同一符号在放映室按演出行显示，在游戏里受 2 秒窗口和 leak 特例影响。', '共享层',
                       'src/main/java/io/github/longshou/mcyukkuri/pose/EmoteCue.java', 11, ['EmoteCue']))

    # 11. same clip, different faces across rows
    clip_faces = defaultdict(lambda: defaultdict(set))
    for r in rows:
        for st in r['steps']:
            if st['faces']:
                clip_faces[st['clip']][tuple(f for _, f in st['faces'])].add(r['id'])
    for clip, variants in sorted(clip_faces.items()):
        flat = {f for key in variants for f in key}
        if len(variants) >= 3 and len({D.mood_of(f) for f in flat} - {'NEUTRAL'}) > 1:
            out.append(finding('clip-multi-face', 3, f'片段 {clip} 在 {sum(len(v) for v in variants.values())} 行里配了 {len(variants)} 套脸（情绪不止一种）',
                               '；'.join('/'.join(k) for k in list(variants)[:6]), '演出行各自配脸', '同一动作在不同行里表达不同情绪，需确认是有意分流。',
                               '数据行', ids=[clip]))
    out.sort(key=lambda f: (f['rank'], f['kind'], f['title']))
    return out
