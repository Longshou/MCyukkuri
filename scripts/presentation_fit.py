"""The classification layer of assembled presentation, shared by check_presentation.py, import_presentation_classes.py and
export_moments.py (presentation/README.md, 组装模型). Pure reads: the vocabulary (presentation/emotions.json), the transition rules
(presentation/transitions.json), the faces' tags and intensity (expressions/registry.json), the clips' fit (motions/tiers.json) and the
performance entries' cause (presentation/moments.json).

Every finding is a stable string that names its ids, so a baseline can hold the ones that exist and refuse new ones.
"""
import json
import re
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

import face_catalog_data as D

LIB = D.LIB
VOCABULARY = LIB/'presentation/emotions.json'
TRANSITIONS = LIB/'presentation/transitions.json'
TIERS = LIB/'motions/tiers.json'
FACE_KEYS = ('tags', 'intensity', 'scope', 'reads_as', 'stands_for')
READS_VERDICTS = {'series', 'acceptable', 'redraw'}
STAGES = ('ONSET', 'PEAK', 'EASING', 'FADING')
# The reasons of the runtime `[presentation] fit` trace (PresentationFit); transitions.json `cites` maps each to its rule entry.
REASONS = ('scope', 'cause', 'course', 'hold', 'rise', 'cross', 'clip', 'repeat')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


@lru_cache(None)
def vocabulary():
    return read(VOCABULARY)


@lru_cache(None)
def transitions():
    return read(TRANSITIONS)


def tag_table(vocab):
    """tag -> (family, fits, [low, high]); tag ids are unique across families."""
    return {tag: (family, set(row['fits']), row['intensity'])
            for family, spec in vocab['families'].items() for tag, row in spec['tags'].items()}


def pole_of(trans):
    return {family: pole for pole, families in trans['poles'].items() for family in families}


# ---- scopes ------------------------------------------------------------------------------------------------------------------------

def scope_problems(scope, vocab, where):
    found = []
    if not isinstance(scope, dict) or not scope:
        return [f'{where}: scope must be a non-empty object']
    for key, value in scope.items():
        if key == 'forms':
            if isinstance(value, str) and value not in vocab['scopes']['forms']:
                found.append(f'{where}: unknown forms scope {value!r}')
            elif not isinstance(value, (str, list)):
                found.append(f'{where}: forms scope is a scope id or a list of forms')
        elif key == 'stage':
            if value not in vocab['scopes']['stage']:
                found.append(f'{where}: unknown stage scope {value!r}')
        elif key == 'behavior':
            if not isinstance(value, list) or not value:
                found.append(f'{where}: behavior scope is a non-empty list')
        else:
            found.append(f'{where}: unknown scope key {key!r}')
    return found


def scope_forms(scope, vocab, all_forms):
    """The forms a scope allows (all of them when it names none)."""
    value = (scope or {}).get('forms')
    if value is None:
        return set(all_forms)
    if isinstance(value, list):
        return set(value)
    spec = vocab['scopes']['forms'][value]
    if 'forms' in spec:
        return set(spec['forms'])
    import presentation_atoms_data as P
    return set(P.group_members(P.recipe()['groups'][spec['group']], all_forms))


# ---- faces -------------------------------------------------------------------------------------------------------------------------

def face_problems(faces, vocab, registry=None):
    """(problems, unclassified A faces). A classified face has 1-3 known tags, the first of its own family and at most one other
    family, an intensity inside every tag's range, and an optional scope and reads_as of the vocabulary's shape."""
    tags = tag_table(vocab)
    found, unclassified = [], []
    for face, row in faces.items():
        where = f'face {face}'
        if row.get('frame_of'):
            found += [f'{where}: a B frame follows its A frame and has no {k}' for k in FACE_KEYS if k in row]
            continue
        if 'tags' not in row and 'intensity' not in row:
            unclassified.append(face)
            for key in ('scope', 'reads_as'):
                if key in row:
                    found.append(f'{where}: {key} without tags and intensity')
            continue
        own, level = row.get('tags'), row.get('intensity')
        if not isinstance(own, list) or not 1 <= len(own) <= 3 or len(set(own)) != len(own):
            found.append(f'{where}: tags must be 1-3 distinct meaning tags')
            continue
        if isinstance(level, bool) or not isinstance(level, int) or not 0 <= level <= 4:
            found.append(f'{where}: intensity {level!r} must be an integer 0-4')
            continue
        unknown = [t for t in own if t not in tags]
        if unknown:
            found.append(f'{where}: unknown tags {unknown}')
            continue
        if tags[own[0]][0] != row['family']:
            found.append(f'{where}: the first tag {own[0]} is of {tags[own[0]][0]}, not of the face family {row["family"]}')
        if len({tags[t][0] for t in own}) > 2:
            found.append(f'{where}: tags span more than two families')
        for t in own:
            low, high = tags[t][2]
            if not low <= level <= high:
                found.append(f'{where}: intensity {level} is outside {t} [{low}, {high}]')
        if 'scope' in row:
            found += scope_problems(row['scope'], vocab, where)
        if 'stands_for' in row:
            other = (registry or faces).get(row['stands_for'])
            if 'forms' not in row.get('scope', {}):
                found.append(f'{where}: stands_for is the look of another face on the forms of a forms scope; it needs one')
            elif other is None or other.get('frame_of') or 'tags' not in other or other.get('scope') or other.get('situation'):
                found.append(f'{where}: stands_for {row["stands_for"]!r} must be a classified A face with no scope or situation')
            elif other['family'] != row['family']:
                found.append(f'{where}: stands_for {row["stands_for"]} is of {other["family"]}, not of {row["family"]}')
        if 'reads_as' in row:
            read_as = row['reads_as']
            required = {'blind', 'family', 'tag', 'intensity', 'verdict', 'why'}
            if not isinstance(read_as, dict) or set(read_as) != required:
                found.append(f'{where}: reads_as is {sorted(required)}')
            elif tags.get(read_as['tag'], (None,))[0] != read_as['family']:
                found.append(f'{where}: reads_as tag {read_as["tag"]} is not of {read_as["family"]}')
            elif read_as['verdict'] not in READS_VERDICTS:
                found.append(f'{where}: reads_as verdict {read_as["verdict"]!r} is not one of {sorted(READS_VERDICTS)}')
    return found, unclassified


def classified_faces(faces, vocab):
    """The A faces with a classification the vocabulary accepts (a broken one is a hard problem of face_problems, not a fit)."""
    return {face: row for face, row in faces.items() if not row.get('frame_of') and 'tags' in row and 'intensity' in row
            and not face_problems({face: row}, vocab, faces)[0]}


# ---- clips -------------------------------------------------------------------------------------------------------------------------

def resolved_fit(row, vocab):
    """A clip's fit class with the clip's own narrowing applied: families {family: set of tags or {'*'}}, intensity, carry, repeat,
    situation, scope (the class scope, then the clip's)."""
    spec = vocab['motion_fit']['classes'][row['fit']]
    families = {f: set(t) for f, t in (row.get('families') or spec['families']).items()}
    return dict(fit=row['fit'], families=families, intensity=row.get('intensity', spec['intensity']), carry=spec.get('carry', -1),
                repeat=row.get('repeat', spec.get('repeat', 0)), situation=spec.get('situation'), scope={**spec.get('scope', {}), **row.get('scope', {})},
                other=row.get('else'))


def clip_classes(tiers, vocab):
    """({clip: resolved fit}, unclassified clips) over motions/tiers.json."""
    fits, unclassified = {}, []
    for clip, row in tiers['clips'].items():
        if 'fit' in row and row['fit'] in vocab['motion_fit']['classes']:
            fits[clip] = resolved_fit(row, vocab)
        elif 'fit' not in row:
            unclassified.append(clip)
    return fits, unclassified


def face_fits_clip(face, fit, tags):
    """Whether a classified face may ride on a clip of this fit: its family carries one of the face's tags at the face's intensity,
    or the face is the clip's own situation, or the clip lets any feeling of this intensity ride on it (`carry`)."""
    if fit['situation'] and face.get('situation') == fit['situation']:
        return True
    low, high = fit['intensity']
    level = face['intensity']
    if low <= level <= high:
        for tag in face['tags']:
            allowed = fit['families'].get(tags[tag][0])
            if allowed is not None and ('*' in allowed or tag in allowed):
                return True
    return level <= fit['carry']


# ---- rows and entries -------------------------------------------------------------------------------------------------------------

def row_findings(moments, faces, fits, vocab, form_clips):
    """(misfits, scope findings, rows still unclassified). Misfit: a step's face does not fit its clip. Scope: a face or clip with a
    forms scope sits in a row some form outside the scope can play, or a face with a stage scope in a row an entry selects for
    every stage."""
    tags = tag_table(vocab)
    classified = classified_faces(faces, vocab)
    all_forms = sorted(form_clips)
    staged = defaultdict(set)
    for entry in moments['performances'].values():
        for spec in entry['rows']:
            staged[spec['row']].add(spec.get('when', {}).get('stage', 'any'))
    misfits, scoped, unclassified = [], [], []
    for row_id, row in moments['moments'].items():
        clips = [step['clip'] for step in row['steps']]
        forms = {f for f in all_forms if set(clips) <= form_clips[f]}
        row_scope = row.get('scope', {})
        allowed_forms = scope_forms(row_scope, vocab, all_forms) if 'forms' in row_scope else set(all_forms)
        missing = False
        for step in row['steps']:
            fit = fits.get(step['clip'])
            if fit is None:
                missing = True
            elif 'forms' in fit['scope']:
                outside = forms & allowed_forms - scope_forms(fit['scope'], vocab, all_forms)
                if outside:
                    scoped.append(f'row {row_id}: clip {step["clip"]} is scoped to {fit["scope"]["forms"]} but {len(outside)} other forms can play the row')
            for _, face in step['faces']:
                spec = classified.get(face)
                if spec is None:
                    missing = True
                    continue
                if fit is not None and not face_fits_clip(spec, fit, tags):
                    misfits.append(f'row {row_id}: face {face} does not fit clip {step["clip"]} ({fit["fit"]})')
                scope = spec.get('scope', {})
                if 'forms' in scope:
                    outside = forms & allowed_forms - scope_forms(scope, vocab, all_forms)
                    if outside:
                        scoped.append(f'row {row_id}: face {face} is scoped to {scope["forms"]} but {len(outside)} other forms can play the row')
                if 'stage' in scope and row_scope.get('stage') != scope['stage'] and staged.get(row_id, set()) - {scope['stage']}:
                    scoped.append(f'row {row_id}: face {face} is scoped to the {scope["stage"]} stage but an entry selects the row for any stage')
        if missing:
            unclassified.append(row_id)
    return sorted(set(misfits)), sorted(set(scoped)), unclassified


def cap(face_id, entry, classified, tags, trans):
    """The face shown for face_id while the entry runs: the Python twin of PresentationFit.cap (transitions.json step_down)."""
    face = classified.get(face_id)
    if face is None:
        return face_id
    step = trans['step_down']
    cries = lambda f: f['family'] in step['tears']['families'] and f['intensity'] >= step['tears']['from']
    fits = lambda f: any(entry['cause'] in tags[t][1] for t in f['tags'])
    if face['intensity'] <= entry['intensity'] and not (cries(face) and not fits(face)):
        return face_id
    most = min(face['intensity'], entry['intensity'])
    best = None
    for order, (cid, c) in enumerate(classified.items()):
        if c.get('scope') or c['intensity'] > most or cries(c) and not fits(c):
            continue
        tag = entry['tag'] in c['tags']
        if c.get('situation'):
            rank = 3 if tag else 4
        else:
            rank = 0 if tag else 4 if not fits(c) else 1 if c['family'] == face['family'] else 2 if c['family'] == tags[entry['tag']][0] else 4
        key = (rank, -c['intensity'], -len(set(c['tags']) & set(face['tags'])), order)
        if rank < 4 and (best is None or key < best[0]):
            best = (key, cid)
    return best[1] if best else step['floor']


def entry_findings(moments, faces, vocab, trans=None):
    """(problems, unclassified entries, misfits). An entry names a known cause, a tag that fits it and an intensity in the tag's
    range; misfit: the first face of a row the entry selects carries no tag that fits the entry's cause."""
    tags = tag_table(vocab)
    classified = classified_faces(faces, vocab)
    found, unclassified, misfits = [], [], []
    for semantic, entry in moments['performances'].items():
        where = f'entry {semantic}'
        keys = [k for k in ('cause', 'tag', 'intensity') if k in entry]
        if not keys:
            unclassified.append(semantic)
            continue
        if len(keys) < 3:
            found.append(f'{where}: cause, tag and intensity go together')
            continue
        cause, tag, level = entry['cause'], entry['tag'], entry['intensity']
        if cause not in vocab['causes']:
            found.append(f'{where}: unknown cause {cause!r}')
            continue
        if tag not in tags:
            found.append(f'{where}: unknown tag {tag!r}')
            continue
        if cause not in tags[tag][1]:
            found.append(f'{where}: tag {tag} does not fit the cause {cause}')
        if isinstance(level, bool) or not isinstance(level, int) or not tags[tag][2][0] <= level <= tags[tag][2][1]:
            found.append(f'{where}: intensity {level!r} is outside {tag} {tags[tag][2]}')
        for spec in entry['rows']:
            steps = moments['moments'][spec['row']]['steps']
            first = next((f for s in steps for _, f in s['faces']), None)
            # A row a fact chose is that individual's own feeling: only its tears are held to the cause (PresentationFit.feeling).
            felt = entry if 'when' not in spec else dict(entry, intensity=4)
            # The runtime steps a too strong or wrongly crying face down (PresentationFit.cap, logged `fit enforced`): only a face
            # it leaves standing is a misfit here.
            if cap(first, felt, classified, tags, trans or transitions()) != first:
                continue
            face = classified.get(first)
            if face is not None and not any(cause in tags[t][1] for t in face['tags']):
                misfits.append(f'entry {semantic}: row {spec["row"]} opens with face {first}, which does not fit the cause {cause}')
    return found, unclassified, sorted(set(misfits))


# ---- Java literals of an exclusive face or clip --------------------------------------------------------------------------------------

def java_scope_literals(faces, tiers, vocab):
    """{file: {id: count}} of Java string literals naming a face or clip with a forms scope: Java cannot know the form, so such a face or
    clip comes through a data row whose scope or `when` keeps it to its forms. Code under a package the forms scope names in `java`
    runs only for those forms and may name it."""
    scopes = {f: row['scope']['forms'] for f, row in classified_faces(faces, vocab).items() if 'forms' in row.get('scope', {})}
    scopes |= {c: row['scope']['forms'] for c, row in tiers['clips'].items() if 'forms' in row.get('scope', {})}
    if not scopes:
        return {}
    pattern = re.compile(r'"(' + '|'.join(sorted(map(re.escape, scopes), key=len, reverse=True)) + r')"')
    home = D.rel(D.PKG) + '/'
    out = {}
    for path in D.java_files():
        where = D.rel(path).removeprefix(home)
        counts = defaultdict(int)
        for line in D.blank_lines(path):
            for ident in pattern.findall(line):
                scope = scopes[ident]
                allowed = vocab['scopes']['forms'][scope].get('java', []) if isinstance(scope, str) else []
                if not any(where.startswith(prefix) for prefix in allowed):
                    counts[ident] += 1
        if counts:
            out[D.rel(path)] = dict(sorted(counts.items()))
    return out


# ---- transitions and the Java ladders ---------------------------------------------------------------------------------------------

def java_ladders():
    """The Java face ladders read as text, in the shape of transitions.json `ladders`."""
    src = D.PKG
    mood = (src/'entity/presentation/FaceMood.java').read_text(encoding='utf-8')
    body = mood[mood.index('List<String> calming('):]
    calming = []
    for case in re.split(r'\n\s+(?=case |default)', body)[1:]:
        label, _, result = case.partition('->')
        if not label.startswith('case'):
            continue
        chains = [re.findall(r'"([a-z_]+)"', c) for c in re.findall(r'List\.of\(([^)]*)\)', result)]
        row = dict(faces=re.findall(r'"([a-z_]+)"', label), steps=chains[-1])
        if len(chains) == 2:
            row['long'] = chains[0]
        calming.append(row)
    gate = (src/'entity/presentation/FaceGate.java').read_text(encoding='utf-8')
    upper = re.findall(r'"([a-z_]+)"', re.search(r'UPPER = List\.of\(([^)]*)\)', gate).group(1))
    floor = dict(re.findall(r'FaceMood\.(\w+), "([a-z_]+)"', re.search(r'FLOOR = Map\.of\(([^;]*)\);', gate).group(1)))
    course = (src/'mind/CourseFaces.java').read_text(encoding='utf-8')
    rows = [[k, s, u, None if o == 'null' else o.strip('"')]
            for k, s, u, o in re.findall(r'new Row\(Kind\.(\w+), Stage\.(\w+), "([a-z_]+)", (null|"[a-z_]+")', course)]
    tail = re.search(r'TAIL = "([a-z_]+)"', course).group(1)
    recovery = re.findall(r'"([a-z_]+)"', re.search(r'LADDER = List\.of\(([^)]*)\)', course).group(1))
    return dict(calming=calming, gate_upper=upper, gate_floor=floor, course_rows=rows, course_tail=tail, recovery=recovery)


def transition_problems(trans, faces, vocab):
    """The rules file is well formed, the Java ladders equal its `ladders`, and every ladder step keeps the rules: a calming chain
    and a course's stages never rise or change pole, the gate's upper rungs rise at most one level a rung, and a ladder that crosses
    from a strong negative to a strong positive face passes a bridge face on the way."""
    found = []
    families = set(vocab['families'])
    poles = pole_of(trans)
    if set(poles) != families:
        found.append(f'transitions.json poles must place every family once: {sorted(families ^ set(poles))}')
    tags = tag_table(vocab)
    found += [f'transitions.json sudden: unknown tag {t}' for t in trans['sudden']['tags'] if t not in tags]
    if set(trans['cites']['reasons']) != set(REASONS):
        found.append(f'transitions.json cites must name every trace reason {REASONS}')
    found += [f'transitions.json course: unknown family {f}' for f in trans['course']['kinds'].values() if f not in families]
    if set(trans['course']['stages']) != set(STAGES):
        found.append(f'transitions.json course stages must be {STAGES}')
    for mood, resolved in trans.get('gate', {}).get('resolves', {}).items():
        if mood not in trans['ladders']['gate_floor']:
            found.append(f'transitions.json gate.resolves: unknown mood {mood}')
        found += [f'transitions.json gate.resolves: unknown tag {t}' for t in resolved if t not in tags]
    first = trans.get('gate', {}).get('first_step')
    if not isinstance(first, dict) or first.get('family') not in families or not isinstance(first.get('intensity'), int):
        found.append('transitions.json gate.first_step needs a known family and an intensity')
    step = trans.get('step_down')
    if not isinstance(step, dict) or {'tears', 'floor', 'bridge'} - set(step):
        found.append('transitions.json step_down needs tears, floor and bridge')
    else:
        found += [f'transitions.json step_down.tears: unknown family {f}' for f in step['tears']['families'] if f not in families]
        for key in ('floor', 'bridge'):
            face = faces.get(step[key])
            if face is None or 'tags' not in face or face.get('scope') or face.get('situation') or poles.get(face['family']) != 'neutral':
                found.append(f'transitions.json step_down.{key} must be a classified face of the neutral pole with no scope or situation')
    classified0 = classified_faces(faces, vocab)
    for extreme, step in trans['rise'].get('steps', {}).items():
        a, b = classified0.get(extreme), classified0.get(step)
        if a is None or b is None or a['family'] != b['family'] or a['intensity'] < trans['rise']['into']                 or not trans['rise']['from'] <= b['intensity'] < trans['rise']['into']:
            found.append(f'transitions.json rise.steps: {extreme} -> {step} must step from the extreme to its own family at `from`')
    java = java_ladders()
    for key, value in java.items():
        if trans['ladders'][key] != value:
            found.append(f'transitions.json ladders.{key} differs from the Java table (Java keeps it until it reads this file)')
    classified = classified_faces(faces, vocab)

    def level(face):
        return classified[face]['intensity'] if face in classified else None

    def pole(face):
        return poles.get(faces[face]['family']) if face in faces else None

    for row in trans['ladders']['calming']:
        for chain in (row['steps'], row.get('long', [])):
            for a, b in zip([None] + chain, chain):
                for start in ([a] if a else row['faces']):
                    if level(start) is not None and level(b) is not None and level(b) > level(start):
                        found.append(f'ladder calming: {start} -> {b} rises ({level(start)} -> {level(b)})')
                    if pole(start) != pole(b) and pole(b) not in ('neutral', 'mixed'):
                        found.append(f'ladder calming: {start} -> {b} changes pole')
    upper = trans['ladders']['gate_upper']
    for a, b in zip(upper, upper[1:]):
        if level(a) is not None and level(b) is not None and level(b) - level(a) > 1:
            found.append(f'ladder gate_upper: {a} -> {b} rises more than one level')
    by_kind = defaultdict(dict)
    for kind, stage, usual, other in trans['ladders']['course_rows']:
        by_kind[kind][stage] = [f for f in (usual, other) if f]
    for kind, stages in by_kind.items():
        order = [stages[s] for s in ('PEAK', 'EASING', 'FADING') if s in stages]
        for now, nxt in zip(order, order[1:]):
            top_now = max((level(f) for f in now if level(f) is not None), default=None)
            for f in nxt:
                if top_now is not None and level(f) is not None and level(f) > top_now:
                    found.append(f'ladder course {kind}: {f} rises above the stage before it')
    cross = trans['cross']
    for name in ('recovery', 'gate_upper'):
        ladder = trans['ladders'][name]
        for i, a in enumerate(ladder):
            for j in range(i+1, len(ladder)):
                b = ladder[j]
                if level(a) is None or level(b) is None or {pole(a), pole(b)} != {'positive', 'negative'}:
                    continue
                if max(level(a), level(b)) < cross['from']:
                    continue
                between = ladder[i+1:j]
                if not any(pole(f) in ('neutral', 'mixed') and level(f) is not None and level(f) <= cross['bridge_max'] for f in between):
                    found.append(f'ladder {name}: {a} -> {b} crosses poles at strength without a bridge face')
    return found


# ---- runtime table -----------------------------------------------------------------------------------------------------------------

def runtime_table(faces, tiers, moments, vocab, trans, all_forms):
    """The compact table the runtime trace reads (yukkuri_presentation/presentation_fit.json)."""
    tags = tag_table(vocab)
    fits, _ = clip_classes(tiers, vocab)
    out_faces = {}
    for face, row in classified_faces(faces, vocab).items():
        spec = dict(family=row['family'], tags=row['tags'], intensity=row['intensity'])
        scope = row.get('scope', {})
        if 'forms' in scope:
            spec['forms'] = sorted(scope_forms(scope, vocab, all_forms))
        if 'stage' in scope:
            spec['stage'] = scope['stage']
        if 'stands_for' in row:
            spec['stands_for'] = row['stands_for']
        if row.get('situation'):
            spec['situation'] = row['situation']
        out_faces[face] = spec
    out_clips = {}
    for clip, fit in fits.items():
        spec = dict(fit=fit['fit'], families={f: sorted(t) for f, t in fit['families'].items()}, intensity=fit['intensity'],
                    carry=fit['carry'])
        if fit['repeat']:
            spec['repeat'] = fit['repeat']
        if fit['situation']:
            spec['situation'] = fit['situation']
        if 'forms' in fit['scope']:
            spec['forms'] = sorted(scope_forms(fit['scope'], vocab, all_forms))
        if 'stage' in fit['scope']:
            spec['stage'] = fit['scope']['stage']
        if fit['other']:
            spec['else'] = fit['other']
        out_clips[clip] = spec
    situations = {face: row['situation'] for face, row in faces.items() if row.get('situation') and not row.get('frame_of')}
    entries = {s: dict(cause=e['cause'], tag=e['tag'], intensity=e['intensity']) for s, e in moments['performances'].items() if 'cause' in e}
    # 'motions', not 'clips': motions/check_tiers.py reads every runtime 'clips' object as exported tracks.
    return dict(format=1, faces=out_faces, situations=situations, motions=out_clips,
                tags={t: dict(family=f, fits=sorted(c)) for t, (f, c, _) in tags.items()}, entries=entries,
                cites=trans['cites']['reasons'], poles=pole_of(trans), sudden=trans['sudden']['tags'], min_hold=trans['min_hold']['ticks'],
                rise={k: trans['rise'][k] for k in ('into', 'from', 'window', 'steps', 'hold')}, hold_from=trans['min_hold']['from'],
                cross={k: trans['cross'][k] for k in ('from', 'window', 'bridge_max', 'bridge_hold')},
                course=dict(kinds=trans['course']['kinds'],
                            stages={s: v['opposite_max'] for s, v in trans['course']['stages'].items()}),
                step_down={k: trans['step_down'][k] for k in ('tears', 'floor', 'bridge')}, gate_resolves=trans['gate']['resolves'],
                gate_first_step={k: trans['gate']['first_step'][k] for k in ('family', 'intensity')})
