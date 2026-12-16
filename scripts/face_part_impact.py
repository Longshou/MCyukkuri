#!/usr/bin/env python3
"""Usage map and blast radius of a face part or face: which faces, presentation rows, performance entries, clips, body
states, activities, ladder rungs and Java sites it reaches.

Reports use the existing scanners (check_face_parts.face_parts, face_catalog_data, asset_index, presentation_fit).
Meaning contracts live in standards/yukkuri-library/expressions/parts/catalog.json
(art.md). Derived faces are slot-aware: afraid copies only surprise's eyes, leak_startle only its brows, afraid_b adds
endure's trembling lip, squeezed_sob uses squeezed_frown's falling tears, sad takes teary's eyes and ashamed's mouth,
and leak_flow takes teary's brows and tears with neutral's eye colours and flushed_smile's blush.

    <py> scripts/face_part_impact.py <part|hash|face> [...] [--changed REV] [--ast]
    <py> scripts/face_part_impact.py --restore FACE
    <py> scripts/face_part_impact.py <part|hash|face> [...] --preview TOPIC --before-rev REV --decision QUESTION [--no-inbox] [--by TEXT]
"""
import argparse
import json
import re
import subprocess
import sys
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / 'scripts') not in sys.path:
    sys.path.insert(0, str(ROOT / 'scripts'))
import asset_index as AI  # noqa: E402
import check_face_parts as C  # noqa: E402
import face_catalog_data as D  # noqa: E402
import presentation_fit as pf  # noqa: E402

# Derived face -> {source face: slots the derived atlas copies from it}. The builders hard-code their sources
# (expressions/derived/faces.py); test_face_part_impact.py fails when a derived registry
# face has no entry here.
DERIVED_SLOTS = {
    'afraid': {'surprise': ['eye'], 'teary': ['brow', 'blush'], 'neutral': ['tear', 'effect']},
    'afraid_b': {'afraid': ['eye', 'brow', 'blush', 'tear', 'effect'], 'endure': ['mouth']},
    'squeezed_sob': {'squeezed_frown': ['eye', 'brow', 'blush', 'tear', 'effect']},
    'leak_flow': {'teary': ['brow', 'tear'], 'neutral': ['eye'], 'flushed_smile': ['blush']},
    'leak_startle': {'surprise': ['brow'], 'neutral': ['eye', 'tear', 'effect'], 'flushed_smile': ['blush']},
    'sad': {'teary': ['eye', 'brow', 'blush'], 'ashamed': ['mouth'], 'neutral': ['tear', 'effect']},
}
HIGH_REFS = 25          # rows + entries + clips + states + activities + clip fallbacks + ladders + Java sites
HIGH_FACES = 5          # a part used by this many faces is a broad change
PREVIEW_CAP = 8
SLOTS = tuple(slot for slot, _ in C.CATALOG_SLOTS)
CHANGED_PATHS = ('standards/yukkuri-library/expressions/presets',
                 'standards/yukkuri-library/expressions/parts',
                 'standards/yukkuri-library/expressions/parts/catalog.json')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


# ---- reuse of the existing scanners ---------------------------------------------------------------------------------

def _rows_by_face():
    out = defaultdict(list)
    for row in D.moment_rows():
        faces = {face for step in row['steps'] for _, face in step['faces']}
        if row['condition_face']:
            faces.add(row['condition_face'])
        for face in faces:
            out[face].append(row)
    return out


def _entries_by_row():
    out = defaultdict(list)
    for eid, entry in D.moments()['performances'].items():
        for spec in entry.get('rows', ()):
            out[spec['row']].append(eid)
    return out


def _clips_by_face():
    out = defaultdict(set)
    for _, clip, _, _, spans, _ in D.clip_faces():
        for _, _, face in spans:
            out[face].add(clip)
    return out


def _state_labels():
    """face -> ['state:id', 'activity:id(band=...)', 'fallback:clip']; the fallback table's 18 clips are faces no other row names."""
    data = read(D.LIB / 'presentation/state_overrides.json')
    out = defaultdict(set)
    for ident, row in data['states'].items():
        if row.get('face'):
            out[row['face']].add(f'state:{ident}')
        if row.get('aquatic_face'):
            out[row['aquatic_face']].add(f'state:{ident} (aquatic)')
    for ident, row in data['activities'].items():
        for step in row['rows']:
            band = step.get('when', {}).get('band')
            out[step['face']].add(f'activity:{ident}' + (f'(band={band})' if band else ''))
    for clip, face in data['clip_faces'].items():
        out[face].add(f'fallback:{clip}')
    return {face: sorted(labels) for face, labels in out.items()}


def _ladder_labels():
    """face -> ['calming', 'scold.brace', ...]: a top-level string/list is the ladder itself, dict rungs are name.key."""
    out = defaultdict(set)
    ladders = pf.transitions()['ladders']

    def walk(name, node, keys, inside_list):
        label = 'ladder:' + '.'.join((name, *keys))
        if isinstance(node, str):
            out[node].add(label)
        elif isinstance(node, list):
            for child in node:
                walk(name, child, keys, True)
        elif isinstance(node, dict):
            for key, child in node.items():
                walk(name, child, keys if inside_list else keys + (str(key),), inside_list)

    for name, node in ladders.items():
        walk(name, node, (), False)
    return {face: sorted(labels) for face, labels in out.items()}


def build_usage_map(root=ROOT, ast=False):
    """The whole map in memory: {'parts': {part_id: {...}}, 'faces': {face_id: {...}}}.

    `root` selects the checkout for the part/catalog layer (the presets, parts and catalog); the presentation, motion
    and Java layers always read this module's checkout. `ast` adds the interprocedural emitter scan of FaceUsage.java
    (about a minute, needs the repo JDK).
    """
    root = Path(root)
    lib = root / 'standards/yukkuri-library'
    registry = D.registry()
    catalog = C.load_catalog(lib)['parts']
    face_parts = C.face_parts(root)
    rows = _rows_by_face()
    row_entries = _entries_by_row()
    clips = _clips_by_face()
    labels = _state_labels()
    for face, labels_here in _ladder_labels().items():
        labels.setdefault(face, [])
        labels[face] = sorted(set(labels[face]) | set(labels_here))
    code = AI.face_code({face for face, row in registry.items() if not row.get('frame_of')})
    entry_sites = AI.entry_code()
    ast_usage = {}
    if ast:
        import face_usage
        ast_usage = face_usage.emitted_faces()
    scene_usage = AI.scenes(set(registry))

    def state_parts(labels_here):
        states = [label for label in labels_here if label.startswith('state:')]
        activities = [label for label in labels_here if label.startswith('activity:')]
        fallbacks = [label for label in labels_here if label.startswith('fallback:')]
        ladders = [label for label in labels_here if label.startswith('ladder:')]
        return states, activities, fallbacks, ladders

    faces = {}
    for fid, row in sorted(registry.items()):
        if row.get('frame_of'):
            continue
        face_rows = rows.get(fid, [])
        entries = sorted({eid for r in face_rows for eid in row_entries.get(r['id'], ())})
        states, activities, fallbacks, ladders = state_parts(labels.get(fid, []))
        java = code.get(fid, [])
        java_ast = sorted(ast_usage.get(fid, ()))
        dependents = sorted([derived, slot] for derived, sources in DERIVED_SLOTS.items()
                            for source, slots in sources.items() if source == fid for slot in slots)
        counts = dict(rows=len({r['id'] for r in face_rows}), entries=len(entries),
                      clips=len(clips.get(fid, ())), states=len(states), activities=len(activities),
                      clip_faces=len(fallbacks), ladders=len(ladders), java_sites=len(java))
        faces[fid] = dict(kind=row.get('kind'), family=row.get('family'), tags=row.get('tags'),
                          intensity=row.get('intensity'), situation=row.get('situation'),
                          parts=dict(face_parts.get(fid, {})),
                          derived_dependents=dependents,
                          rows=sorted({r['id'] for r in face_rows}), entries=entries,
                          clips=sorted(clips.get(fid, ())), states=states, activities=activities,
                          clip_faces=fallbacks, ladders=ladders,
                          java_sites=[list(site) for site in java],
                          entry_java_sites={eid: [list(site) for site in entry_sites.get(eid, ())] for eid in entries},
                          java_ast=java_ast, scenes=sorted(scene_usage.get(fid, ())),
                          counts=counts, total=sum(counts.values()),
                          high=sum(counts.values()) >= HIGH_REFS or bool(dependents))

    users = defaultdict(list)
    for fid, slots in face_parts.items():
        for slot, pid in slots.items():
            if pid in catalog:
                users[pid].append(fid)

    def union(ids, key):
        seen = set()
        for face in ids:
            seen.update(faces[face][key])
        return sorted(seen)

    parts = {}
    for pid, entry in sorted(catalog.items()):
        base = entry.get('frame_of')
        base_id = base if base in catalog else pid
        slot = catalog[base_id]['slot']
        used = sorted(users.get(base_id, ()))
        derived = sorted({name for face in used for name, sources in DERIVED_SLOTS.items()
                          if slot in sources.get(face, ())})
        java = set()
        for face in used:
            java.update(tuple(site) for site in faces[face]['java_sites'])
        counts = dict(faces=len(used), rows=len(union(used, 'rows')), entries=len(union(used, 'entries')),
                      clips=len(union(used, 'clips')), states=len(union(used, 'states')),
                      activities=len(union(used, 'activities')), clip_faces=len(union(used, 'clip_faces')),
                      ladders=len(union(used, 'ladders')), java_sites=len(java))
        parts[pid] = dict(slot=slot, files=entry['files'], fits=catalog[base_id].get('fits'),
                          intensity=catalog[base_id].get('intensity'), forbid=catalog[base_id].get('forbid') or [],
                          desc=catalog[base_id].get('desc'), frame_of=base,
                          faces=used, derived_faces=derived,
                          rows=union(used, 'rows'), entries=union(used, 'entries'), clips=union(used, 'clips'),
                          states=union(used, 'states'), activities=union(used, 'activities'),
                          clip_faces=union(used, 'clip_faces'), ladders=union(used, 'ladders'),
                          java_sites=sorted(java), counts=counts,
                          total=sum(v for k, v in counts.items() if k != 'faces'),
                          high=(sum(v for k, v in counts.items() if k != 'faces') >= HIGH_REFS
                                or len(used) >= HIGH_FACES or bool(derived)))
    return dict(parts=parts, faces=faces)


# ---- target resolution ------------------------------------------------------------------------------------------------

def _stems(catalog):
    out = defaultdict(list)
    for pid, entry in catalog.items():
        for stem in entry['files']:
            out[stem].append(pid)
    return {stem: sorted(set(pids)) for stem, pids in out.items()}


def resolve(targets, catalog, registry):
    """[(kind, id, notes)] for readable part ids, hex stems/prefixes (6+ chars) and face ids; ValueError on an unknown."""
    stems = _stems(catalog)
    out = []
    for target in targets:
        if target in catalog:
            out.append(('part', target, []))
        elif target in registry:
            frame = registry[target].get('frame_of')
            if frame:
                out.append(('face', frame, [f'{target} is a B frame of {frame}; its usage is the A face\'s']))
            else:
                out.append(('face', target, []))
        elif re.fullmatch(r'[0-9a-f]{6,}', target):
            hit = sorted({pid for stem, pids in stems.items() if stem.startswith(target) for pid in pids})
            if not hit:
                raise ValueError(f'no catalog entry binds a stem starting with {target!r}')
            shared = sorted({stem for stem in stems if stem.startswith(target)})
            notes = []
            if len(hit) > 1:
                notes.append(f'shared tile {", ".join(shared)} is bound by {", ".join(hit)}'
                             ' (the brow twins differ only in tile order)')
            out += [('part', pid, notes) for pid in hit]
        else:
            raise ValueError(f'unknown target {target!r} (a part id, a hex stem of 6+ chars or a face id)')
    return out


# ---- --changed --------------------------------------------------------------------------------------------------------

def _git_show(root, rev, rel):
    result = subprocess.run(['git', 'show', f'{rev}:{rel}'], cwd=root, capture_output=True, text=True)
    return result.stdout if result.returncode == 0 else None


def changed_targets(root, rev):
    """(part ids, face ids) whose presets, part PNGs or catalog entry the diff against rev touches.

    Preset changes report both the old and the new part of every changed slot; a new hash has no old binding and a
    deleted hash no new one.
    """
    root = Path(root)
    files = subprocess.run(['git', 'diff', '--name-only', rev, '--', *CHANGED_PATHS],
                           cwd=root, capture_output=True, text=True, check=True).stdout.split()
    lib_rel = 'standards/yukkuri-library'
    news = C.load_catalog(root / lib_rel)
    old_text = _git_show(root, rev, f'{lib_rel}/expressions/parts/catalog.json')
    olds = json.loads(old_text) if old_text else news
    bindings = {}
    for catalog in (olds, news):
        for pid, entry in catalog['parts'].items():
            bindings.setdefault((entry.get('slot'), tuple(entry.get('files', ()))), pid)
    old_stems, new_stems = _stems(olds['parts']), _stems(news['parts'])
    parts, faces = set(), set()
    for path in files:
        if path.startswith(f'{lib_rel}/expressions/presets/') and path.endswith('.json'):
            fid = Path(path).stem
            faces.add(fid)
            old_text = _git_show(root, rev, path)
            old = json.loads(old_text) if old_text else None
            new = read(root / path) if (root / path).is_file() else None
            for slot, keys in C.CATALOG_SLOTS:
                old_parts = tuple(Path((old or {}).get('parts', {}).get(key, '')).stem for key in keys)
                new_parts = tuple(Path((new or {}).get('parts', {}).get(key, '')).stem for key in keys)
                if old_parts == new_parts:
                    continue
                for stems, by_stem in ((old_parts, old_stems), (new_parts, new_stems)):
                    pid = bindings.get((slot, stems)) or next((p for stem in stems for p in by_stem.get(stem, ())), None)
                    if pid:
                        parts.add(pid)
        elif path.startswith(f'{lib_rel}/expressions/parts/') and path.endswith('.png'):
            stem = Path(path).stem
            parts.update(old_stems.get(stem, ()))
            parts.update(new_stems.get(stem, ()))
        elif path == f'{lib_rel}/expressions/parts/catalog.json':
            for pid in set(olds['parts']) | set(news['parts']):
                if olds['parts'].get(pid) != news['parts'].get(pid):
                    parts.add(pid)
    return sorted(parts), sorted(faces)


# ---- report -----------------------------------------------------------------------------------------------------------

def _counts_line(counts):
    faces = 'face' if counts['faces'] == 1 else 'faces'
    return (f"{counts['faces']} {faces} | {counts['rows']} rows | {counts['entries']} entries | "
            f"{counts['clips']} clips | {counts['states']} states | {counts['activities']} activities | "
            f"{counts['ladders']} ladders | {counts['java_sites']} Java sites")


def _report_usage(lines, usage, high):
    counts = dict(usage['counts'], faces=usage['counts'].get('faces', 1))
    lines.append(f'BLAST RADIUS [{"HIGH" if high else "normal"}]: {_counts_line(counts)}')
    if high:
        lines.append('WARNING: HIGH BLAST RADIUS')
    if usage['rows']:
        lines.append(f'rows ({len(usage["rows"])}):')
        row_index = {row['id']: row for row in D.moment_rows()}
        for rid in usage['rows']:
            row = row_index[rid]
            tables = ', '.join(f'{table}:{key}' for table, key in row['maps']) or 'no table'
            lines.append(f'  {rid} ({tables})')
            entries = [f'{eid} ({D.moments()["performances"][eid].get("family", "?")}, '
                       f'{D.moments()["performances"][eid].get("cause", "?")}, '
                       f'{D.moments()["performances"][eid].get("tag", "?")} '
                       f'{D.moments()["performances"][eid].get("intensity", "?")})'
                       for eid in usage['entries'] if rid in
                       [spec['row'] for spec in D.moments()['performances'][eid]['rows']]]
            if entries:
                lines.append(f'    entries: {", ".join(entries)}')
    if usage['clips']:
        tiers = D.tiers()
        lines.append(f'clips ({len(usage["clips"])}):')
        for clip in usage['clips']:
            fit = tiers.get(clip, {}).get('fit')
            lines.append(f'  clip:{clip} (fit {fit or "untyped"})')
    for key, prefix in (('states', 'state:'), ('activities', 'activity:'), ('clip_faces', 'fallback:'), ('ladders', 'ladder:')):
        values = [v if v.startswith(prefix) else f'{prefix}{v}' for v in usage[key]]
        if values:
            lines.append(f'{key.replace("_", " ")} ({len(values)}): {", ".join(values)}')
    if usage['java_sites']:
        lines.append(f'Java sites ({len(usage["java_sites"])}):')
        lines += [f'  {site[0]}:{site[1]} [{site[2]}]' for site in usage['java_sites']]
        for eid, sites in usage.get('entry_java_sites', {}).items():
            lines += [f'  {site[0]}:{site[1]} [entry {eid}]' for site in sites]
    if usage.get('java_ast'):
        lines.append(f'Java emitters [ast] ({len(usage["java_ast"])}):')
        lines += [f'  {site} [ast]' for site in usage['java_ast']]
    if usage.get('scenes'):
        lines.append(f'museum scenarios: {", ".join(usage["scenes"])}')


def report_part(pid, part, lines):
    head = f'== {pid} [{part["slot"]}]' + (f' (B frame of {part["frame_of"]})' if part['frame_of'] else '')
    lines.append(head)
    lines.append(f'files  {", ".join(part["files"])}')
    lines.append(f'desc   {part["desc"]}')
    forbid = f' forbid [{", ".join(part["forbid"])}]' if part['forbid'] else ''
    lines.append(f'fits   {part["fits"] if part["fits"] == "*" else ", ".join(part["fits"])}'
                 f'  intensity {part["intensity"]}{forbid}')
    lines.append(f'faces  {", ".join(part["faces"]) or "none"}')
    if part['derived_faces']:
        lines.append(f'derived dependents  {", ".join(part["derived_faces"])}')
    _report_usage(lines, part, part['high'])


def report_face(fid, face, parts, lines):
    meaning = face['family'] or '?'
    if face['tags']:
        meaning += f' [{", ".join(face["tags"])}] intensity {face["intensity"]}'
    if face['situation']:
        meaning += f' situation:{face["situation"]}'
    lines.append(f'== {fid} [{face["kind"]}] {meaning}')
    if face['parts']:
        lines.append('parts  ' + ' '.join(f'{slot}={face["parts"].get(slot)}' for slot in SLOTS))
        lines.append('contracts:')
        for slot in SLOTS:
            pid = face['parts'].get(slot)
            part = parts[pid]
            forbid = f' forbid [{", ".join(part["forbid"])}]' if part['forbid'] else ''
            fits = part['fits'] if part['fits'] == '*' else ', '.join(part['fits'])
            lines.append(f'  {slot}: {pid}  fits {fits}  intensity {part["intensity"]}{forbid}')
    else:
        lines.append('no part contract (not a standard A face)')
    if face['derived_dependents']:
        lines.append('derived dependents  ' + ', '.join(f'{d}:{slot}' for d, slot in face['derived_dependents']))
    _report_usage(lines, face, face['high'])


# ---- preview ----------------------------------------------------------------------------------------------------------

def affected_faces(resolved, usage):
    """The A faces whose runtime atlas changes, most referenced first: part users plus derived faces copying the slot."""
    faces = set()
    for kind, ident, _ in resolved:
        if kind == 'part':
            faces.update(usage['parts'][ident]['faces'])
            faces.update(usage['parts'][ident]['derived_faces'])
        else:
            face = usage['faces'][ident]
            if face['parts']:
                faces.add(ident)
            faces.update(derived for derived, _ in face['derived_dependents'])
    return sorted(faces, key=lambda fid: (-usage['faces'][fid]['total'], fid))


PREVIEW_USES = 8


@lru_cache(None)
def _names_at_rev(rev):
    """{face: [name, description]} of the registry at `rev` (a face's name sits in its registry row)."""
    result = subprocess.run(['git', 'show', f'{rev}:standards/yukkuri-library/expressions/registry.json'],
                            cwd=ROOT, capture_output=True, text=True, encoding='utf-8')
    faces = json.loads(result.stdout)['faces'] if result.returncode == 0 else {}
    if faces and not any('name' in row for row in faces.values()):  # A before-image may predate inline names.
        table = subprocess.run(['git', 'show', f'{rev}:standards/yukkuri-library/presentation/names.json'], cwd=ROOT, capture_output=True)
        return json.loads(table.stdout)['face'] if table.returncode == 0 else {}
    return {face: row['name'] for face, row in faces.items() if 'name' in row}


def replacement_name(old, new, rev=None, registry=None, names=None, rev_faces=None):
    """Chinese name of the removed face `new` replaced or merged (None when old is unchanged or still in the registry)."""
    registry = D.registry() if registry is None else registry
    names = AI.names() if names is None else names
    if old == new or old in registry:
        return None
    face_names = names.get('face', {})
    if old in face_names:
        return face_names[old][0]
    if rev_faces is None and rev:
        rev_faces = _names_at_rev(rev)
    entry = (rev_faces or {}).get(old)
    if entry:
        return entry[0]
    return old


def preview_usage_line(fid, usage, replaced=None, registry=None, names=None):
    """The Chinese `用在：…` line of a review page item: the face's description, up to PREVIEW_USES named entries/rows
    (or, with no rows, its state / activity / clip-fallback overrides and Java sites in plain words), the total place
    count (rows + state overrides + Java sites) and the removed face it replaced."""
    registry = D.registry() if registry is None else registry
    names = AI.names() if names is None else names

    def named(kind, ident):
        entry = names.get(kind, {}).get(ident)
        return entry[0] if entry else ''

    def described(ident):
        entry = names.get('face', {}).get(ident)
        return entry[1] if entry and len(entry) > 1 else ''

    owner = registry.get(fid, {}).get('frame_of') or fid
    face = usage['faces'].get(owner)
    if face is None:
        return ''
    desc = (described(fid) or described(owner)).rstrip('。；;，,')
    counts = face['counts']
    total = (counts['rows'] + counts['states'] + counts['activities']
             + counts['clip_faces'] + counts['java_sites'])
    suffix = f'（替代原来的“{replaced}”）' if replaced else ''
    head = f'用在：{desc}' if desc else '用在：'
    if face['rows']:
        labels = []
        for kind, keys in (('entry', face['entries']), ('row', face['rows'])):
            for key in keys:
                name = named(kind, key)
                if name and name not in labels:
                    labels.append(name)
        shown = '、'.join(labels[:PREVIEW_USES]) + ('等' if len(labels) > PREVIEW_USES else '')
        body = f'{head}：{shown}；共 {total} 处' if desc else f'{head}{shown}；共 {total} 处'
        return body + suffix + '。'
    parts = []
    if face['states']:
        parts.append('状态覆盖 ' + '、'.join(s.removeprefix('state:') for s in face['states']))
    if face['activities']:
        parts.append('活动覆盖 ' + '、'.join(a.removeprefix('activity:') for a in face['activities']))
    if face['clip_faces']:
        clips = [named('clip', f.removeprefix('fallback:')) or f.removeprefix('fallback:')
                 for f in face['clip_faces']]
        parts.append('片段回退 ' + '、'.join(clips))
    if face['java_sites']:
        parts.append(f'Java 直接调用 {counts["java_sites"]} 处')
    body = f'{head}。' if desc else head
    if not parts:
        return body + f'没有演出行、状态覆盖或 Java 直接调用{suffix}。'
    return body + '；'.join(parts) + f'；共 {total} 处' + suffix + '。'


def preview_command(root, topic, rev, decision, face_ids, no_inbox=False, by=None):
    cmd = [sys.executable, str(Path(root) / 'scripts/preview.py'), 'faces', topic,
           '--before-rev', rev, '--decision', decision]
    if no_inbox:
        cmd.append('--no-inbox')
    if by:
        cmd += ['--by', by]
    for fid in face_ids:
        name = AI.name_of('face', fid) or fid
        cmd += ['--pair', f'{name} ({fid})|idle|{fid}|{fid}']
    return cmd


def restore_preset(lib, face, source):
    """Bring back the preset and its content-addressed parts, keeping other faces' bindings."""
    expressions = lib / 'expressions'
    path = lib / read(expressions / 'index.json')['presets'][face]
    data = source(path)
    preset = json.loads(data)
    parts = set(preset['parts'].values())
    replaced = set(read(path)['parts'].values()) - parts if path.exists() else set()
    for other in (expressions / 'presets').glob('*.json'):
        if other != path:
            replaced.difference_update(read(other)['parts'].values())

    files = {lib / rel: source(lib / rel) for rel in parts}
    files[path] = data
    removed = {Path(rel).stem for rel in replaced}

    index = expressions / 'parts/index.json'
    entries, old_entries = read(index), json.loads(source(index))
    for stem in removed:
        entries.pop(stem, None)
    for stem in sorted({Path(rel).stem for rel in parts}):
        entries[stem] = old_entries[stem]

    catalog = expressions / 'parts/catalog.json'
    current, old = read(catalog), json.loads(source(catalog))
    current['parts'] = {k: v for k, v in current['parts'].items() if removed.isdisjoint(v['files'])}
    bindings = C.catalog_bindings(old)
    for slot in sorted(C.preset_slot_stems(preset).items() - C.catalog_bindings(current).keys()):
        key = bindings[slot]
        if key in current['parts']:
            raise ValueError(f'{key} now binds different parts used by another face')
        current['parts'][key] = old['parts'][key]

    provenance = lib / 'provenance/standard-expressions.json'
    hashes, reviewed = read(provenance), json.loads(source(provenance))
    refs = parts | {path.relative_to(lib).as_posix(), f'expressions/thumbnails/{face}.png'}
    for key in ('files', 'file_sha256'):
        recorded = reviewed.get(key, {})
        for rel in replaced | (refs - recorded.keys()):
            hashes[key].pop(rel, None)
        hashes[key].update({k: v for k, v in recorded.items() if k in refs})

    for target, obj, indent in ((index, entries, 2), (catalog, current, 1), (provenance, hashes, 2)):
        files[target] = (json.dumps(obj, ensure_ascii=False, indent=indent) + '\n').encode()
    for target, blob in files.items():
        if not target.exists() or target.read_bytes() != blob:
            target.write_bytes(blob)
    for rel in replaced:
        (expressions / 'parts' / Path(rel).name).unlink(missing_ok=True)


def restore_approved(root, face):
    lib = root / 'standards/yukkuri-library'
    row = read(lib / 'expressions/registry.json')['faces'].get(face, {})
    if 'approved' not in row:
        raise ValueError(f'{face}: no approved review recorded')
    approved = row['approved']

    @lru_cache(None)
    def source(path):
        spec = approved['rev'] + ':' + path.relative_to(root).as_posix()
        return subprocess.check_output(['git', 'show', spec], cwd=root)

    def restore_block(path, pattern):
        # The shared builders also contain other faces approved in different rounds.
        block = re.compile(pattern, re.MULTILINE | re.DOTALL)
        text = path.read_text(encoding='utf-8')
        old, now = block.search(source(path).decode()), block.search(text)
        if not old or not now:
            raise ValueError(f'{face}: cannot locate the recipe in {path}')
        if now.group() != old.group():
            path.write_bytes((text[:now.start()] + old.group() + text[now.end():]).encode())

    def run(script, *args):
        subprocess.run([sys.executable, script, *args], cwd=root, check=True)

    print(f"Restoring {face} from {approved['card']} ({approved['rev']})", flush=True)
    if row['kind'] == 'standard':
        restore_preset(lib, face, source)
        run(lib / 'tools/sync_expression_exports.py', '--thumbnails-only', face)
        run('scripts/export_ecology_expressions.py', '--bases')
    else:
        builder = root / row['builder']
        if row['kind'] == 'corpse':
            name = face.removeprefix('remains_')
            restore_block(builder.with_name('recipe.json'), rf'^    "{name}": \{{.*?^    \}}')
            paint = json.loads(source(builder.with_name('recipe.json')))['forms'][name].get('face_paint')
            if paint:
                restore_block(builder, rf"^        elif paint == '{paint}':.*?(?=\n        elif |\n\n)")
            run(builder)
            run(builder.with_name('export.py'))
            return
        if face in ('afraid', 'squeezed_sob'):
            grid = 'FEAR' if face == 'afraid' else 'SOB'
            restore_block(builder, rf'^{grid} = draw_grid\(.*?^\]\)')
            if f'FANGED_{grid} ='.encode() in source(builder):
                restore_block(builder, rf'^FANGED_{grid} = [^\n]+')
        elif face == 'sad':
            restore_block(builder, r'^LID = [^\n]+')
            restore_block(builder, r'^def lower_lid\(.*?(?=\n\n)')
            restore_block(builder, r"^        sad = .*?^        faces\['sad'\] = sad")
        elif face == 'afraid_b':
            restore_block(builder, r"^        held = .*?^        faces\['afraid_b'\] = held")
        else:
            raise ValueError(f'{face}: unknown derived recipe')
        run(builder)
    # Rare forms take their textures from the freshly exported base atlases.
    run(lib / 'subspecies/rare-forms/build.py')
    run('scripts/export_rare_forms.py')
    if row['kind'] == 'standard':
        run('scripts/export_ecology_expressions.py')
        run(lib / 'expressions/derived/faces.py')


def main(argv=None, root=ROOT):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('targets', nargs='*', help='part id, hex stem/prefix (6+ chars) or face id')
    parser.add_argument('--restore', metavar='FACE', help='restore the reviewed sources and re-export atlases for every form')
    parser.add_argument('--changed', metavar='REV', help='also report every part and face changed against REV')
    parser.add_argument('--ast', action='store_true', help='add the interprocedural Java emitter scan (about a minute, needs the repo JDK)')
    parser.add_argument('--preview', metavar='TOPIC', help='build the before/after preview page with scripts/preview.py faces')
    parser.add_argument('--before-rev', help='Git revision for the 改前 column (with --preview)')
    parser.add_argument('--decision', help='the question shown at the top of the preview page (with --preview)')
    parser.add_argument('--no-inbox', action='store_true', help='keep the question box off the review inbox (tool self-check)')
    parser.add_argument('--by', help='model · effort responsible, passed to preview.py faces (required when registering an inbox card)')
    args = parser.parse_args(argv)
    if args.restore:
        try:
            restore_approved(Path(root), args.restore)
        except ValueError as error:
            parser.error(str(error))
        return 0
    if args.preview and not (args.before_rev and args.decision):
        parser.error('--preview needs --before-rev and --decision')
    if (args.before_rev or args.decision or args.no_inbox or args.by) and not args.preview:
        parser.error('--before-rev, --decision, --no-inbox and --by only apply with --preview')
    if not args.targets and not args.changed:
        parser.error('name a part, a hash prefix or a face, or pass --changed REV')

    registry = D.registry()
    catalog = C.load_catalog(Path(root) / 'standards/yukkuri-library')['parts']
    try:
        resolved = resolve(args.targets, catalog, registry)
    except ValueError as error:
        print(f'face_part_impact: {error}', file=sys.stderr)
        return 2
    usage = build_usage_map(root, ast=args.ast)

    lines = []
    if args.changed:
        parts, faces = changed_targets(root, args.changed)
        affected = set(faces)
        for pid in parts:
            if pid in usage['parts']:
                affected.update(usage['parts'][pid]['faces'])
        lines.append(f'changed against {args.changed}: parts [{", ".join(parts) or "none"}]; '
                     f'faces [{", ".join(sorted(affected)) or "none"}]')
        for pid in parts:
            if pid in usage['parts']:
                resolved.append(('part', pid, []))
        for fid in faces:
            frame = registry.get(fid, {}).get('frame_of') or fid
            if frame in usage['faces']:
                resolved.append(('face', frame, []))
    seen = set()
    for kind, ident, notes in resolved:
        if (kind, ident) in seen:
            continue
        seen.add((kind, ident))
        lines += [f'note: {note}' for note in notes]
        if kind == 'part':
            report_part(ident, usage['parts'][ident], lines)
        else:
            report_face(ident, usage['faces'][ident], usage['parts'], lines)
        lines.append('')
    print('\n'.join(lines).rstrip(), flush=True)
    if not resolved:
        print('no changed face part or face against ' + args.changed)

    if args.preview:
        faces = affected_faces(resolved, usage)[:PREVIEW_CAP]
        skipped = len(affected_faces(resolved, usage)) - len(faces)
        if not faces:
            print('preview: no affected A face to compare')
            return 1
        cmd = preview_command(root, args.preview, args.before_rev, args.decision, faces, args.no_inbox, args.by)
        if skipped:
            print(f'preview: {skipped} lower-referenced face(s) left out (cap {PREVIEW_CAP})')
        print('preview: ' + ' '.join(cmd), flush=True)
        return subprocess.run(cmd, cwd=root).returncode
    return 0


if __name__ == '__main__':
    sys.exit(main())
