"""The classification layer of assembled presentation, shared by check_presentation.py and export_moments.py (presentation/README.md,
组装模型). Pure reads: the vocabulary (the emotion families and their meaning tags of expressions/registry.json `families`, the
rest in presentation/emotions.json), the transition rules (presentation/transitions.json), the faces' tags and intensity
(expressions/registry.json), the clips' fit (motions/tiers.json) and the performance entries' cause (presentation/moments.json).
Every finding is a string that names its ids.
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
FACE_KEYS = ('tags', 'intensity', 'scope', 'reads_as')
READS_VERDICTS = {'series', 'acceptable', 'redraw'}
STAGES = ('ONSET', 'PEAK', 'EASING', 'FADING')
# The reasons of the runtime `[presentation] fit` lines (FaceRules holds a background face to its floor, keeps it within the
# individual's mood (reach) and bridges a background crossing; PresentationFit traces the rest); transitions.json `cites` maps each to
# its rule entry.
REASONS = ('scope', 'cause', 'hold', 'reach', 'cross', 'clip', 'repeat')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


@lru_cache(None)
def vocabulary():
    """presentation/emotions.json with the face registry's `families`: each family's meaning tags sit beside the faces that carry them."""
    return {**read(VOCABULARY), 'families': read(LIB/'expressions/registry.json')['families']}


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

def face_problems(faces, vocab):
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
            and not face_problems({face: row}, vocab)[0]}


# ---- clips -------------------------------------------------------------------------------------------------------------------------

def resolved_fit(row, vocab):
    """A clip's fit class with the clip's own narrowing applied: families {family: set of tags or {'*'}}, intensity, carry, repeat,
    situation, scope (the class scope, then the clip's)."""
    spec = vocab['motion_fit']['classes'][row['fit']]
    families = {f: set(t) for f, t in (row.get('families') or spec['families']).items()}
    return dict(fit=row['fit'], families=families, intensity=row.get('intensity', spec['intensity']), carry=spec.get('carry', -1),
                repeat=row.get('repeat', spec.get('repeat', 0)), situation=spec.get('situation'), scope={**spec.get('scope', {}), **row.get('scope', {})})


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


def entry_break(face_id, entry, classified, tags, trans, chosen):
    """Why face_id may not show in a row the entry selects (transitions.json `entry`), or None: on the entry's default row a face
    stronger than its intensity (a row a fact chose is that individual's own feeling, at any intensity), on any row a crying face
    for a cause none of its tags fits. The runtime shows the authored face, so the data is fixed here."""
    face = classified.get(face_id)
    if face is None:
        return None
    tears = trans['entry']['tears']
    if face['family'] in tears['families'] and face['intensity'] >= tears['from'] and not any(entry['cause'] in tags[t][1] for t in face['tags']):
        return f'cries ({face_id}) for the cause {entry["cause"]}, which none of its tags fits'
    if not chosen and face['intensity'] > entry['intensity']:
        return f'shows {face_id} (intensity {face["intensity"]}) above the entry intensity {entry["intensity"]}'
    return None


def entry_findings(moments, faces, vocab, trans=None):
    """(problems, unclassified entries, misfits). An entry names a known cause, a tag that fits it and an intensity in the tag's
    range, and every face of the rows it selects keeps the entry rule (entry_break); misfit: no row the entry selects opens with a
    face that carries a tag fitting the entry's cause. The rows of one event differ by the individual (an unattached one stays plain,
    a bold one glares), so one row showing the cause's feeling is enough; each row's faces still fit its clips (row_findings)."""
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
        openers = []
        for spec in entry['rows']:
            steps = moments['moments'][spec['row']]['steps']
            openers.append(next((f for s in steps for _, f in s['faces']), None))
            for face_id in dict.fromkeys(f for s in steps for _, f in s['faces']):
                why = entry_break(face_id, entry, classified, tags, trans or transitions(), 'when' in spec)
                if why:
                    found.append(f'{where}: row {spec["row"]} {why}')
        judged = [f for f in openers if f in classified]
        if judged and not any(cause in tags[t][1] for f in judged for t in classified[f]['tags']):
            misfits.append(f'entry {semantic}: no row opens with a face that fits the cause {cause} ({", ".join(dict.fromkeys(judged))})')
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


# ---- transitions and the ladders ---------------------------------------------------------------------------------------------------

def ladder_faces(ladders):
    """Every face id a ladder names, in the order met."""
    out = []

    def walk(node):
        if isinstance(node, str):
            out.append(node)
        elif isinstance(node, dict):
            for value in node.values():
                walk(value)
        elif isinstance(node, list):
            for value in node:
                walk(value)
    for key, value in ladders.items():
        if key == 'course_rows':
            for _, _, usual, other in value:
                walk([usual, other])
        else:
            walk(value)
    return out


def ladder_face_problems(ladders, faces):
    """A ladder names only faces of the registry (a B frame is not a rung)."""
    return [f'transitions.json ladders: {face} is not a face of the registry' for face in ladder_faces(ladders)
            if face not in faces or faces[face].get('frame_of')]


def transition_problems(trans, faces, vocab):
    """The rules file is well formed, every face it names is in the registry, and every ladder step keeps the rules: a course's stages
    never rise, and a ladder that crosses between the poles of an `exits` pair passes a calm face of the neutral or mixed pole on the
    way. The crossing routes are faces any form may show, no stronger than `bridge_max`; the response ranges are pairs of numbers."""
    found = []
    families = set(vocab['families'])
    poles = pole_of(trans)
    if set(poles) != families:
        found.append(f'transitions.json poles must place every family once: {sorted(families ^ set(poles))}')
    tags = tag_table(vocab)
    if set(trans['cites']['reasons']) != set(REASONS):
        found.append(f'transitions.json cites must name every trace reason {REASONS}')
    found += [f'transitions.json entry.tears: unknown family {f}' for f in trans['entry']['tears']['families'] if f not in families]
    cross = trans['cross']
    bridge = faces.get(cross.get('bridge'))
    if bridge is None or 'tags' not in bridge or bridge.get('scope') or bridge.get('situation') or poles.get(bridge['family']) != 'neutral':
        found.append('transitions.json cross.bridge must be a classified face of the neutral pole with no scope or situation')
    for pair in cross['exits']:
        if len(pair) != 2 or any(pole not in trans['poles'] for pole in pair) or pair[0] == pair[1]:
            found.append(f'transitions.json cross.exits: {pair} must name two different poles')
    for family, resolved in cross['resolves'].items():
        if family not in families:
            found.append(f'transitions.json cross.resolves: unknown family {family}')
        found += [f'transitions.json cross.resolves: unknown tag {t}' for t in resolved if t not in tags]
    classified = classified_faces(faces, vocab)
    for family, routes in cross['routes'].items():
        if family not in families:
            found.append(f'transitions.json cross.routes: unknown family {family}')
        if '*' not in routes:
            found.append(f'transitions.json cross.routes.{family}: needs a `*` route for any other family')
        for origin, route in routes.items():
            if origin != '*' and origin not in families:
                found.append(f'transitions.json cross.routes.{family}: unknown family {origin}')
            for face in route:
                if face not in classified or classified[face]['intensity'] > cross['bridge_max'] or classified[face].get('scope') \
                        or faces[face].get('situation'):
                    found.append(f'transitions.json cross.routes.{family}: {face} must be a classified face with no scope or situation '
                                 f'at most bridge_max')
    response = trans['response']
    for key in ('fall', 'recover', 'soothe', 'settle', 'excite', 'calm'):
        value = response[key]
        if len(value) != 2 or not all(isinstance(v, (int, float)) and v > 0 for v in value):
            found.append(f'transitions.json response.{key}: a range of two positive numbers')
    for family, rest in response['faces'].items():
        if family not in families:
            found.append(f'transitions.json response.faces: unknown family {family}')
        found += [f'transitions.json response.faces.{family}: {f} is not a classified face of its family' for f in rest
                  if f not in classified or classified[f]['family'] != family]
    found += ladder_face_problems(trans['ladders'], faces)

    def level(face):
        return classified[face]['intensity'] if face in classified else None

    def pole(face):
        return poles.get(faces[face]['family']) if face in faces else None

    by_kind = defaultdict(dict)
    for kind, stage, usual, other in trans['ladders']['course_rows']:
        by_kind[kind][stage] = [f for f in (usual, other) if f]
    for kind, stages in by_kind.items():
        order = [stages[s] for s in ('ONSET', 'PEAK', 'EASING', 'FADING') if s in stages]
        for now, nxt in zip(order, order[1:]):
            top_now = max((level(f) for f in now if level(f) is not None), default=None)
            for f in nxt:
                if top_now is not None and level(f) is not None and level(f) > top_now:
                    found.append(f'ladder course {kind}: {f} rises above the stage before it')
    exits = {tuple(pair) for pair in cross['exits']}
    ladder = trans['ladders']['recovery']
    for i, a in enumerate(ladder):
        for j in range(i+1, len(ladder)):
            b = ladder[j]
            if level(a) is None or level(b) is None or (pole(a), pole(b)) not in exits:
                continue
            between = ladder[i+1:j]
            if not any(pole(f) in ('neutral', 'mixed') and level(f) is not None and level(f) <= cross['bridge_max'] for f in between):
                found.append(f'ladder recovery: {a} -> {b} crosses poles without a bridge face')
    return found


# ---- runtime table -----------------------------------------------------------------------------------------------------------------

def eye_bridges(faces, vocab, trans):
    """The eye bridges the runtime shows between two faces whose eyes cannot jump straight (check_presentation's eye rule), computed
    from the face geometry: ({"a>b": c}, unmeasured, unbridged). c is the calmest face (lowest intensity, then the smallest jump) that
    reads as plain (the neutral, shy or mixed families, or a family of either end), at most `bridge_max`, with no scope or situation,
    and both legs a>c and c>b pass the rule. Faces with no ink metrics (derived faces without a preset, leaks, remains) cannot be
    measured, so they get no bridge and are listed; a measured pair with no bridge face is listed too (the check wants those to be
    states of the body only)."""
    import check_presentation as C   # the eye metrics live there; it imports this module
    classified = classified_faces(faces, vocab)
    names = [f for f, row in faces.items() if not row.get('frame_of')]
    unmeasured = sorted(f for f in names if D.eye(f) is None)
    seen = [f for f in names if D.eye(f) is not None and not D.closed(f)]
    pool = [f for f in seen if f in classified and classified[f]['intensity'] <= trans['cross']['bridge_max']
            and not classified[f].get('scope') and not faces[f].get('situation')]
    plain = ('neutral', 'shy', 'bittersweet')

    def jump(a, c):
        shift, size = D.anchor_shift(a, c)
        return max(shift/C.MAX_ANCHOR, size/C.MAX_SIZE)

    bridges, unbridged = {}, []
    for a in seen:
        for b in seen:
            if a == b or not C.eye_findings(a, b):
                continue
            ends = {faces[a]['family'], faces[b]['family']}
            options = [c for c in pool if c not in (a, b) and (faces[c]['family'] in plain or faces[c]['family'] in ends)
                       and not C.eye_findings(a, c) and not C.eye_findings(c, b)]
            if options:
                bridges[f'{a}>{b}'] = min(options, key=lambda c: (classified[c]['intensity'], max(jump(a, c), jump(c, b)), c))
            else:
                unbridged.append(f'{a}>{b}')
    return bridges, unmeasured, unbridged


def leads(faces, vocab, trans, eye):
    """The lead-in a beat opens with when it would cross from the side the body last showed (transitions.json cross.routes), computed
    once here and shared by the generated row variants (export_moments.py) and FaceRules: ({face reached: {family left: lead id}},
    {lead id: [[face, ticks], ...]}). A lead passes the route of the reached face's family for the family left (`*`: any other), drops
    the reached face itself and any face of its own family no weaker than it (a mild face is its own first step), holds each route face
    `bridge_hold` ticks and puts a generated eye bridge (`eye`, the floor's ticks) between two faces whose eyes cannot jump; a face
    whose tag resolves the family left (the triumph of the quarrel) and an onset face (a startle, itself the in-between step) need
    none. The lead id is its faces joined by `+`."""
    classified = classified_faces(faces, vocab)
    poles = pole_of(trans)
    cross = trans['cross']
    exits = {tuple(pair) for pair in cross['exits']}
    floor = trans['min_hold']['ticks']['0']
    lead_of, lead_faces = {}, {}
    onset = set(trans['onset']['tags'])
    for target, row in sorted(classified.items()):
        routes = cross['routes'].get(row['family'])
        if routes is None or onset & set(row['tags']):
            continue
        per = {}
        for origin in sorted(vocab['families']):
            if (poles[origin], poles[row['family']]) not in exits or set(row['tags']) & set(cross['resolves'].get(origin, ())):
                continue
            steps = [f for f in routes.get(origin, routes['*']) if f != target
                     and not (classified[f]['family'] == row['family'] and classified[f]['intensity'] >= row['intensity'])]
            if not steps:
                continue
            chain, sequence = steps + [target], []
            for a, b in zip(chain, chain[1:]):
                sequence.append([a, cross['bridge_hold']])
                if f'{a}>{b}' in eye:
                    sequence.append([eye[f'{a}>{b}'], floor])
            ident = '+'.join(face for face, _ in sequence)
            lead_faces[ident] = sequence
            per[origin] = ident
        if per:
            lead_of[target] = per
    return lead_of, lead_faces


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
        out_clips[clip] = spec
    situations = {face: row['situation'] for face, row in faces.items() if row.get('situation') and not row.get('frame_of')}
    causes = {s: e['cause'] for s, e in moments['performances'].items() if 'cause' in e}
    # 'motions', not 'clips': motions/check_tiers.py reads every runtime 'clips' object as exported tracks.
    # The ladder faces: the faces off the plain rung (and the mixed face), by family and rung; FaceRules reads them with `ladders`.
    rungs = {face: [row['family'], row['rung']] for face, row in faces.items()
             if not row.get('frame_of') and (row['rung'] != 0 or row['family'] == 'bittersweet')}
    eye, unmeasured, unbridged = eye_bridges(faces, vocab, trans)
    lead_of, lead_faces = leads(faces, vocab, trans, eye)
    return dict(format=1, faces=out_faces, rungs=rungs, ladders=trans['ladders'], situations=situations, motions=out_clips,
                tags={t: dict(family=f, fits=sorted(c)) for t, (f, c, _) in tags.items()}, causes=causes,
                cites=trans['cites']['reasons'], poles=pole_of(trans), min_hold=trans['min_hold']['ticks'],
                hold_from=trans['min_hold']['from'], onset={k: trans['onset'][k] for k in ('tags', 'ticks')},
                cross={**{k: trans['cross'][k] for k in ('window', 'bridge_max', 'bridge_hold', 'bridge', 'exits', 'resolves')},
                       'eye': eye, 'unmeasured': unmeasured, 'unbridged': unbridged, 'leads': lead_of, 'lead_faces': lead_faces},
                response={k: v for k, v in trans['response'].items() if k != 'means'})
