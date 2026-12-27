"""The one presentation checker: face timing (FACE-MOTION.md), the face registry, the presentation atoms and the Java literals they own.

    python scripts/check_presentation.py --check                 # exit 1 on any problem (there is no baseline)
    python scripts/check_presentation.py --report                # coverage tiers, classification counts, blind readings
    python scripts/check_presentation.py --transitions ID ...    # spans and eye metrics of one clip or row (source:id or id)

Every rule holds at zero; a finding is fixed in the data (or the rule is wrong and changes here), never recorded.
  registry  expressions/registry.json against presets, approvals, thumbnails, runtime textures and the generated face library; id
            spelling and A/_b frames; every face Java, a clip span, a row or the hair wounds emit is registered, and every registered
            face is emitted or says why it is `reserved` (the Java scan runs scripts/FaceUsage.java on the project JDK).
  faces     every A face has a `family` and a `rung` (-1..1), an optional `situation` of the registry's vocabulary; a B frame has none.
  holds     presentation/holds.json: three ascending disjoint bands, the hit and flinch bands.
  clips     every lore clip resolves `requires` (own or through its `base` chain) to recipe groups; every form has exactly the clips
            its tags allow.
  coverage  presentation/coverage.json tiers: every full form plays every row it can request, every aquatic form every aquatic row.
  selector  every semantic id is passed by a literal `Performances.play` call, every such literal is an id, each id ends with an
            unconditional row, and the exported runtime moments carry every id and row.
  states    presentation/state_overrides.json faces and clips are selectable / playable on the forms of their tier; priorities ascend.
  classes   every A face, clip and semantic id is classified in the vocabulary (the registry `families` with their meaning tags,
            presentation/emotions.json); a row's faces fit its
            clips (motions/tiers.json `fit`); some row of each entry opens with a face that fits the entry's cause (the others are
            the individual's own feeling); every row keeps transitions.json `entry`; a forms- or stage-scoped face or clip stays in rows
            only those bodies play, and Java names it only inside the packages its scope lists; the ladders keep the transition rules.
  face fit  clip and row face timelines (lore and toilet-contact recipes, the predator rig, presentation/expressions.json and
            moments.json) keep a MIN_SPAN hold, at most MAX_RATE changes a second, and no eye jump (anchor MAX_ANCHOR, height
            MAX_SIZE) between two open-eyed faces; the runtime ladders of transitions.json (course, recovery, hunger) and the generated
            crossing lead-ins keep the same eye rule.
  actions   YukkuriAction carries no clip length or loop (ClipMarkers reads them from the clip data).
"""
import argparse
import fnmatch
import json
import re
import sys
from collections import Counter, defaultdict
from functools import lru_cache
from pathlib import Path

import face_catalog_data as D
import presentation_atoms_data as P
import presentation_fit as F

ROOT = D.ROOT
LIB = D.LIB
ASSETS = D.ASSETS
PRESENTATION = LIB/'presentation'

# FACE-MOTION.md section 2 explains each number.
MIN_SPAN = 0.5      # seconds a face must be visible; the tier floor (SHORT 30 ticks = 1.5 s) is for reactions, a clip beat is shorter
MAX_RATE = 1.5      # face changes per second over a whole loop or row
MAX_ANCHOR = 0.45   # model units; the eye box is 3.75 x 3.18 and an open eye ink 2.25 x 2.65
MAX_SIZE = 0.9      # model units of eye ink height change
BLINK = 0.25        # seconds; a closed-eye span this short between two spans of one look is a blink, not a face change


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


# ---- the registry ----------------------------------------------------------------------------------------------------------------

NAME = re.compile(r'^[a-z][a-z0-9]*(_[a-z0-9]+)*$')
# N-01: model names and age words never appear in a face id; one legacy id is allowed.
FORBIDDEN = {'reimu', 'marisa', 'alice', 'chen', 'flandre', 'remilia', 'patchouli', 'myon', 'adult', 'child', 'young', 'baby'}
LEGACY = {'alice_agitated'}
# Atlases of the remains entity, not expressions.
NOT_FACES = {'remains_offered', 'remains_retained', 'remains_stem_fruit'}


def registry_problems(usage=None):
    """The registry against its files and emitters; `usage` is face_usage.emitted_faces() ({face: sources}), None skips the emitters."""
    registry = read(LIB/'expressions/registry.json')['faces']
    approved = {e['id'] for e in read(LIB/'provenance/standard-expressions.json')['entries']}
    index = read(LIB/'expressions/index.json')
    library = read(ASSETS/'yukkuri_presentation/face_library.json')
    found = []
    standard = {i for i, row in registry.items() if row['kind'] == 'standard'}
    for label, ids in (('approved entries', approved), ('index presets', set(index['presets']))):
        found += [f'registry standard faces and {label} differ: {i}' for i in sorted(standard ^ ids)]
    for i in sorted(standard):
        if not (LIB/f'expressions/presets/{i}.json').is_file():
            found.append(f'{i}: no preset file')
        if not (LIB/f'expressions/thumbnails/{i}.png').is_file():
            found.append(f'{i}: no thumbnail')
    found += [f'{i}: preset file without registry row' for i in sorted({p.stem for p in (LIB/'expressions/presets').glob('*.json')} - standard)]
    found += [f'index.json still has {i}' for i in sorted(set(index) & {'aliases', 'effects', 'effect_aliases'})]
    if library.get('aliases') or any(m.get('face_aliases') for m in library['models'].values()):
        found.append('face library still carries aliases')
    for model, row in library['models'].items():
        expected = sorted(i for i, r in registry.items() if model in r.get('models', [model]))
        if row['selectable'] != expected:
            found.append(f'{model}: selectable differs from the registry: {sorted(set(row["selectable"]) ^ set(expected))}')
        found += [f'{model}/{i}: no runtime texture' for i in row['selectable'] if not (ASSETS/'textures/entity'/model/f'{i}.png').is_file()]
        found += [f'{model}/{p.stem}: texture without registry row' for p in (ASSETS/'textures/entity'/model).glob('*.png')
                  if p.stem not in registry and p.stem not in NOT_FACES]
    for i, row in registry.items():
        if not NAME.match(i) or '__' in i:
            found.append(f'{i}: bad id')
        if set(i.split('_')) & FORBIDDEN and i not in LEGACY:
            found.append(f'{i}: forbidden word in id')
        if row.get('frame_of'):
            a = registry.get(row['frame_of'])
            if not i.endswith('_b') or a is None or 'frame_ticks' not in a:
                found.append(f'{i}: frame_of needs an A frame with frame_ticks')
        if 'frame_ticks' in row and i + '_b' not in registry:
            found.append(f'{i}: frame_ticks without a _b frame')
        if i.endswith('_b') and 'frame_of' not in row:
            found.append(f'{i}: _b face without frame_of')
    if usage is not None:
        hair = {f for grades in read(ASSETS/'yukkuri_presentation/hair_wounds.json')['dry_faces'].values() for ids in grades.values() for f in ids}
        found += [f'hair_wounds dry face not registered: {i}' for i in sorted(hair - set(registry))]
        for i, sources in sorted(usage.items()):
            if i not in registry:
                found.append(f'emitted but not registered: {i} ({sorted(sources)[0]})')
            elif 'frame_of' in registry[i]:
                found.append(f'{i}: a B frame is emitted directly ({sorted(sources)[0]})')
        found += [f'{i}: no emitter and no reserved reason' for i, row in sorted(registry.items())
                  if i not in usage and 'frame_of' not in row and i not in hair and not row.get('reserved')]
    return found


def face_problems(doc=None):
    """Problems of the face atoms Java reads (FaceRules: the mood of a face off the plain rung, its valence); a test feeds a broken doc."""
    doc = doc or read(LIB/'expressions/registry.json')
    temple = {icon['id'] for icon in read(ASSETS/'textures/emote/emotes.json')['emotes'] if 'pieces' in icon}
    found = [f'{face}: mark {row["mark"]!r} is not one of the marks on the face {sorted(temple)}'
             for face, row in doc['faces'].items() if 'mark' in row and row['mark'] not in temple]
    for face, row in doc['faces'].items():
        if row.get('frame_of'):
            found += [f'{face}: a B frame follows its A frame and has no {key}' for key in ('family', 'situation', 'rung', 'mark') if key in row]
            continue
        if row.get('family') not in doc['families']:
            found.append(f'{face}: family {row.get("family")!r} is not one of the registry families')
        if 'situation' in row and row['situation'] not in doc['situations']:
            found.append(f'{face}: situation {row["situation"]!r} is not one of the registry situations')
        rung = row.get('rung')
        if isinstance(rung, bool) or not isinstance(rung, (int, float)) or not -1 <= rung <= 1:
            found.append(f'{face}: rung {rung!r} must be a number from -1 to 1')
    return found


def hold_problems():
    import export_moments
    try:
        export_moments.validate_holds(read(PRESENTATION/'holds.json'))
    except (ValueError, KeyError) as error:
        return [f'holds.json: {error}']
    return []


# ---- the selector --------------------------------------------------------------------------------------------------------------

PLAY = re.compile(r'Performances\.play(?:Noticed)?\(')  # play, and playNoticed for one of several bodies


def call_arguments(text, start):
    """The top-level arguments of the call whose opening parenthesis ends at `start` (string literals stay whole)."""
    args, depth, current, i = [], 1, [], start
    while i < len(text):
        char = text[i]
        if char == '"':
            j = i+1
            while j < len(text) and text[j] != '"':
                j += 2 if text[j] == '\\' else 1
            current.append(text[i:j+1])
            i = j+1
            continue
        if char == '(':
            depth += 1
        elif char == ')':
            depth -= 1
            if depth == 0:
                args.append(''.join(current))
                return args
        elif char == ',' and depth == 1:
            args.append(''.join(current))
            current = []
            i += 1
            continue
        current.append(char)
        i += 1
    return args


def requested_ids():
    """{semantic id: files} of every string literal Java passes as the semantic argument of `Performances.play`."""
    out = defaultdict(list)
    for path in D.java_files():
        text = D.java_text(path)
        for match in PLAY.finditer(text):
            args = call_arguments(text, match.end())
            if len(args) < 2:
                continue
            for literal in re.findall(r'"([^"\\]*)"', args[1]):
                out[literal].append(D.rel(path))
    return out


def selector_problems(doc=None, requested=None):
    """Every id is requested by a call site and every request resolves; every id has an unconditional row (the selector never misses)."""
    doc = doc or D.moments()
    data, families = doc['performances'], doc['families']
    requested = requested if requested is not None else requested_ids()
    found = []
    for semantic in sorted(set(requested) - set(data)):
        found.append(f'{semantic}: requested by {" and ".join(sorted(set(requested[semantic])))}, but not in the performances')
    for semantic in sorted(set(data) - set(requested)):
        found.append(f'{semantic}: no Performances.play call requests it')
    for semantic, entry in data.items():
        if not entry['rows'] or 'when' in entry['rows'][-1]:
            found.append(f'{semantic}: no unconditional last row, so the selector can miss')
        if entry['family'] not in families:
            found.append(f'{semantic}: family {entry["family"]!r} is not in the families')
    return found


def runtime_problems():
    """Every semantic id Java requests and every row it can select exists in the exported runtime moments: the game reads that
    file, so a source-only entry or row (or a stale export) would leave `Performances.play` without a row."""
    path = ASSETS/'yukkuri_presentation/moments.json'
    if not path.is_file():
        return [f'{path}: the exported runtime moments are missing']
    runtime = read(path)
    data = D.moments()
    found = []
    for semantic in sorted(set(requested_ids())):
        entry = data['performances'].get(semantic)
        if entry is None:
            continue  # selector_problems reports the missing source entry
        if semantic not in runtime.get('performances', {}):
            found.append(f'{semantic}: requested by Java but not in the exported runtime performances')
            continue
        found += [f'{semantic}: row {spec["row"]} is not in the exported runtime moments' for spec in entry['rows']
                  if spec['row'] not in runtime.get('moments', {})]
    for semantic, entry in sorted(runtime.get('performances', {}).items()):
        found += [f'{semantic}: exported row {spec["row"]} is not in the exported runtime moments' for spec in entry['rows']
                  if spec['row'] not in runtime.get('moments', {})]
    return found


# ---- clips and coverage --------------------------------------------------------------------------------------------------------

def tags_of(clips, name, seen=()):
    """The capability tags of a clip: its own `requires`, else its `base` chain's, else none (a clip outside the recipe)."""
    row = clips.get(name)
    if row is None:
        return set()
    if 'requires' in row:
        return set(row['requires'])
    if 'base' in row and name not in seen:
        return tags_of(clips, row['base'], seen + (name,))
    return set()


def clip_problems(recipe, form_tags=None, form_clips=None):
    """Problems of the clip schema; with form_tags and form_clips also whether each form has exactly the clips its tags allow."""
    clips, groups = recipe['clips'], recipe['groups']
    found = []
    for name, row in clips.items():
        chain, at = [name], row
        while 'requires' not in at and 'base' in at:
            if at['base'] not in clips:
                found.append(f'{name}: base {at["base"]!r} is not a recipe clip')
                break
            if at['base'] in chain:
                found.append(f'{name}: base chain loops ({" -> ".join(chain)})')
                break
            chain.append(at['base'])
            at = clips[at['base']]
        else:
            if 'requires' not in at:
                found.append(f'{name}: no requires (own or through its base chain)')
        found += [f'{name}: requires {tag!r}, which is not a recipe group' for tag in tags_of(clips, name) if tag not in groups]
    for form, tags in (form_tags or {}).items():
        for name, row in clips.items():
            if 'library_only' in row:
                continue
            allowed = tags_of(clips, name) <= tags
            if allowed and name not in form_clips[form]:
                found.append(f'{form}: lacks {name}, which its tags require')
            if not allowed and name in form_clips[form]:
                found.append(f'{form}: has {name} without the tags {sorted(tags_of(clips, name) - tags)}')
    return found


@lru_cache(None)
def forms_and_tags():
    """(form ids, {form: tags}) from the recipe groups over the 24 runtime models."""
    forms = sorted(P.form_clips())
    groups = P.recipe()['groups']
    return forms, {f: {g for g, spec in groups.items() if f in P.group_members(spec, forms)} for f in forms}


def coverage(rows=None, cfg=None):
    """Report dict per tier (forms, rows asked, rows played directly, fallback rows); `gaps` lists the problems."""
    rows = rows or D.moment_rows()
    cfg = cfg or read(PRESENTATION/'coverage.json')
    forms, tags = forms_and_tags()
    recipe = P.recipe()
    clips = recipe['clips']
    basic = [f for f in forms if any(fnmatch.fnmatch(f, p) for p in cfg['basic_forms'])]
    full = [f for f in forms if f not in basic]
    have = P.form_clips()
    aquatic = set(cfg['aquatic_tags'])
    gaps = []
    report = dict(full=dict(forms=full), basic=dict(forms=basic), aquatic=dict(forms=[f for f in forms if tags[f] & aquatic]))
    row_tags = {r['id']: set().union(*(tags_of(clips, s['clip']) for s in r['steps'])) for r in rows}
    clips_of = {r['id']: {s['clip'] for s in r['steps']} for r in rows}
    aquatic_rows = [rid for rid, t in row_tags.items() if t & aquatic]
    for name, group in (('full', full), ('basic', basic)):
        asked = playable = 0
        fallback = Counter()
        for form in group:
            for rid, needs in row_tags.items():
                if needs & aquatic or not needs <= tags[form]:
                    continue
                asked += 1
                if clips_of[rid] <= have[form]:
                    playable += 1
                elif name == 'full':
                    gaps.append(f'{form}: cannot play {rid} (missing {sorted(clips_of[rid] - have[form])})')
                else:
                    fallback[rid] += 1
        report[name].update(asked=asked, playable=playable, fallback_rows=sorted(fallback))
    asked = playable = 0
    for form in report['aquatic']['forms']:
        for rid in aquatic_rows:
            asked += 1
            if clips_of[rid] <= have[form]:
                playable += 1
            else:
                gaps.append(f'{form}: cannot play the aquatic row {rid} (missing {sorted(clips_of[rid] - have[form])})')
    report['aquatic'].update(rows=aquatic_rows, asked=asked, playable=playable)
    breeding = set(P.group_members(recipe['groups']['breeding'], forms))
    if set(full) != breeding:
        gaps.append(f'coverage.json basic_forms differ from the recipe group breeding: {sorted(set(full) ^ breeding)}')
    report['gaps'] = gaps
    return report


def state_override_problems(doc=None):
    """The body-state override table: every face is a registry face selectable on every form of the state's coverage tier,
    every state and clip fallback names a recipe clip playable on those forms, and the priorities ascend in file order."""
    doc = doc or read(PRESENTATION/'state_overrides.json')
    registry = read(LIB/'expressions/registry.json')['faces']
    library = D.face_library()['models']
    cfg = read(PRESENTATION/'coverage.json')
    forms, tags = forms_and_tags()
    clips, have = P.recipe()['clips'], P.form_clips()
    basic = [f for f in forms if any(fnmatch.fnmatch(f, p) for p in cfg['basic_forms'])]
    aquatic = set(cfg['aquatic_tags'])
    tiers = {'all': forms, 'full': [f for f in forms if f not in basic], 'basic': basic,
             'aquatic': [f for f in forms if tags[f] & aquatic],
             'predator': [f for f in forms if 'prey' not in tags[f]],
             'deibu': F.vocabulary()['scopes']['forms']['deibu']['forms']}
    found = []

    def selectable(face, where, tier_forms):
        if face not in registry:
            found.append(f'{where}: face {face!r} is not in the registry')
            return
        found.extend(f'{where}: {form} cannot select {face}' for form in tier_forms if face not in library[form]['selectable'])

    last = 0
    for state, row in doc['states'].items():
        priority = row.get('priority')
        if isinstance(priority, bool) or not isinstance(priority, int) or priority <= last:
            found.append(f'state {state}: priority {priority!r} must ascend above {last}')
        if isinstance(priority, int) and not isinstance(priority, bool):
            last = priority
        tier = row.get('forms', 'all')
        if tier not in tiers:
            found.append(f'state {state}: unknown coverage tier {tier!r}')
            continue
        for face in (row.get('face'), row.get('aquatic_face')):
            if face:
                selectable(face, f'state {state}', tiers[tier])
        clip = row.get('clip')
        if clip:
            if clip not in clips:
                found.append(f'state {state}: clip {clip!r} is not a recipe clip')
            else:
                found.extend(f'state {state}: {form} lacks the clip {clip}' for form in tiers[tier] if clip not in have[form])
    for activity, entry in doc.get('activities', {}).items():
        tier = entry.get('forms', 'all')
        rows = entry.get('rows') or []
        if tier not in tiers:
            found.append(f'activity {activity}: unknown coverage tier {tier!r}')
            continue
        if not rows or 'when' in rows[-1]:
            found.append(f'activity {activity}: the last row must have no when (and there must be rows)')
        for row in rows:
            if set(row.get('when', {})) - {'band'}:
                found.append(f'activity {activity}: when may only name band')
            selectable(row.get('face'), f'activity {activity}', tiers[tier])
    for clip, face in doc['clip_faces'].items():
        if clip not in clips:
            found.append(f'clip_faces {clip}: not a recipe clip')
            continue
        selectable(face, f'clip_faces {clip}', [form for form in forms if clip in have[form]])
    # The acts between parent and young ask for the face of their clip by name; without an entry the server stops at the first tick of one.
    source = (ROOT/'src/main/java/io/github/longshou/mcyukkuri/family/CareAct.java').read_text(encoding='utf-8')
    played = {clip for pair in re.findall(r'\b[A-Z_]+\("([a-z_]+)", "([a-z_]+)"\)', source) for clip in pair}
    played |= set(re.findall(r'String [A-Z_]+ = "([a-z_]+)"', source))
    played |= {'boat_'+clip for clip in played} & set(clips)
    found.extend(f'clip_faces: no face for the care clip {clip}' for clip in sorted(played - set(doc['clip_faces'])))
    if not played:
        found.append('clip_faces: found no clip of a care act in CareAct.java')
    return found


# ---- classification (presentation/emotions.json, transitions.json) ----------------------------------------------------------------

def classification(doc=None, tiers=None, moments=None, form_clips=None):
    """Every classification problem; the arguments let a test feed broken data."""
    vocab, trans = F.vocabulary(), F.transitions()
    doc = doc or read(LIB/'expressions/registry.json')
    tiers = tiers or read(F.TIERS)
    moments = moments or D.moments()
    form_clips = form_clips or P.form_clips()
    faces = doc['faces']
    found, faces_open = F.face_problems(faces, vocab)
    fits, clips_open = F.clip_classes(tiers, vocab)
    misfits, scoped, rows_open = F.row_findings(moments, faces, fits, vocab, form_clips)
    entry_found, entries_open, entry_misfits = F.entry_findings(moments, faces, vocab)
    found += entry_found + F.transition_problems(trans, faces, vocab) + misfits + scoped + entry_misfits
    found += [f'face {i}: not classified (tags, intensity)' for i in faces_open]
    found += [f'clip {i}: not classified (motions/tiers.json fit)' for i in clips_open]
    found += [f'entry {i}: not classified (cause, tag, intensity)' for i in entries_open]
    found += [f'row {i}: a face or clip of it is not classified' for i in rows_open]
    found += [f'{file} names the forms-scoped {ident} {n} times outside the packages its scope lists'
              for file, ids in sorted(F.java_scope_literals(faces, tiers, vocab).items()) for ident, n in ids.items()]
    return found


# ---- face fit (FACE-MOTION.md) --------------------------------------------------------------------------------------------------

class Timeline:
    def __init__(self, source, ident, duration, loop, spans, covers=True):
        self.source, self.ident, self.duration, self.loop = source, ident, duration, loop
        self.spans = spans          # [[start, end, face]] sorted
        self.covers = covers        # False: gaps fall back to the body's own face, so only listed neighbours count

    def key(self):
        return f'{self.source}:{self.ident}'


def merged(spans, loop):
    """Neighbours with the same look (and a loop's last and first span) become one run; returns [[start, end, first face]]."""
    spans = [[a, b, D.base_face(face)] for a, b, face in spans]
    n = len(spans)
    for i in range(0 if loop else 1, n if loop else n-1):   # a blink belongs to the look around it
        a, b, face = spans[i]
        if n > 2 and b-a <= BLINK+1e-6 and D.closed(face) and D.look(spans[i-1][2]) == D.look(spans[(i+1) % n][2]):
            spans[i][2] = spans[i-1][2]
    out = []
    for a, b, face in spans:
        if out and D.look(out[-1][2]) == D.look(face) and abs(out[-1][1]-a) < 1e-6:
            out[-1][1] = b
        else:
            out.append([a, b, face])
    wrapped = loop and len(out) > 1 and D.look(out[0][2]) == D.look(out[-1][2])
    return out, wrapped


def wraps(t):
    """A loop whose faces end with the motion loop restarts its faces with it; a longer face clock (a performance that outlasts
    the motion loop) never wraps."""
    return t.loop and t.spans[-1][1] <= t.duration*1.01+1e-6


def lengths(t):
    """The timeline as looks held: ([[start, end, first face]], [seconds each is visible]); a wrapped loop joins its last and first run."""
    out, joined = merged(t.spans, wraps(t))
    sizes = [b-a for a, b, _ in out]
    if joined:
        sizes[0] += sizes.pop()
        out = out[:-1]
    return out, sizes


def resolve_clip(clips, name):
    entry = clips[name]
    if 'base' not in entry:
        return entry
    return {**resolve_clip(clips, entry['base']), **{k: v for k, v in entry.items() if k != 'base'}}


def clip_timelines():
    """The face timelines of the clips: the lore recipe (with `base` resolved), the toilet-contact recipe, the predator rig and the
    face overlays of presentation/expressions.json (which leave gaps to the body's own face)."""
    clips = P.recipe()['clips']
    out = [Timeline('clip', name, row['duration'], row.get('loop', False), [list(s) for s in row['faces']])
           for name in clips for row in [resolve_clip(clips, name)] if row.get('faces')]
    out += [Timeline('toilet', name, row['duration_ticks']/20, row.get('loop', False), [list(s) for s in row['faces']])
            for name, row in read(LIB/'interactions/toilet-contact/recipe.json')['clips'].items() if row.get('faces')]
    out += [Timeline('predator', name, row['duration'], row.get('loop', False), [list(s) for s in row['expression_spans']])
            for name, row in read(LIB/'subspecies/predator/assembled/remilia/animation-rig.json')['clips'].items()
            if name.startswith('predator_') and row.get('expression_spans')]
    known = {t.ident: t for t in out}
    for name, rows in read(PRESENTATION/'expressions.json').items():
        own = known.get(name)
        out.append(Timeline('expressions', name, own.duration if own else max(r['to'] for r in rows), own.loop if own else False,
                            [[r['from'], r['to'], r['expression']] for r in rows], covers=False))
    return out


def moment_timelines():
    """The face timelines of the presentation rows; a step whose faces are its clip's own (at tempo 1) is the clip's finding."""
    clips = P.recipe()['clips']
    out = []
    for row in D.moment_rows():
        spans, covered = [], True
        for step in row['steps']:
            own = resolve_clip(clips, step['clip']).get('faces') if step['clip'] in clips else None
            faces = step['faces']
            if not faces:
                covered = False
            elif own and step['tempo'] == 1 and [[a, face] for a, _, face in own] == [[a, f] for a, f in faces]:
                covered = False
            else:
                spans += [[step['start']+at, step['start']+(faces[i+1][0] if i+1 < len(faces) else step['seconds']), face]
                          for i, (at, face) in enumerate(faces)]
        if spans:
            out.append(Timeline('moment', row['id'], row['seconds'], row['loop'], spans, covers=covered and spans[0][0] == 0))
    return out


def eye_findings(x, y):
    """The eye rule between two adjacent faces: [(kind, excess, detail)]; a shut eye on either side bridges any jump."""
    if D.closed(x) or D.closed(y):
        return []
    shift, size = D.anchor_shift(x, y)
    if shift > MAX_ANCHOR:
        return [('eye-jump', shift-MAX_ANCHOR, f'{x} -> {y} anchor {shift:.2f}')]
    if size > MAX_SIZE:
        return [('eye-size', size-MAX_SIZE, f'{x} -> {y} size {size:.2f}')]
    return []


def findings(t):
    """[(kind, excess, detail)] of one timeline."""
    out = []
    spans, sizes = lengths(t)
    # A face id the registry does not know is shown as the neutral fallback by the exporter, silently.
    out += [('unknown-face', 100, f'{face} at {a:.2f}') for a, _, face in spans if face not in D.registry()]
    if len(spans) < 2:
        return out
    wrap = wraps(t)
    out += [('short-span', MIN_SPAN-size, f'{face} {size:.2f}s at {a:.2f}') for (a, b, face), size in zip(spans, sizes)
            if size < MIN_SPAN-1e-6]
    changes = len(spans)-1+(1 if wrap else 0)
    window = t.duration if wrap else spans[-1][0]+min(sizes[-1], 1.0)-spans[0][0]
    if window > 0 and changes/window > MAX_RATE+1e-6:
        out.append(('switch-rate', changes/window-MAX_RATE, f'{changes} changes in {window:.2f}s'))
    pairs = list(zip(spans, spans[1:])) + ([(spans[-1], spans[0])] if wrap else [])
    for (_, _, x), (_, _, y) in pairs:
        out += eye_findings(x, y)
    return out


def ladder_pairs():
    """[(ladder, face, next face)] of presentation/transitions.json `ladders`: the course stages every character can pick, the recovery
    and hunger ladders, and every generated crossing lead-in into the face it reaches. Java reads them exported (presentation_fit.json)."""
    trans = F.transitions()
    ladders = trans['ladders']
    pairs = []
    faces = read(LIB/'expressions/registry.json')['faces']
    eye = F.eye_bridges(faces, F.vocabulary(), trans)[0]
    lead_of, lead_faces = F.leads(faces, F.vocabulary(), trans, eye)
    for target, per in lead_of.items():
        for ident in set(per.values()):
            chain = [face for face, _ in lead_faces[ident]] + [target]
            pairs += [('lead ' + ident, a, b) for a, b in zip(chain, chain[1:])]
    rows = {}
    for kind, stage, usual, other in ladders['course_rows']:
        rows.setdefault(kind, {})[stage] = [usual]+([] if other is None else [other])
    for kind, stages in rows.items():
        order = [stages[st] for st in F.STAGES if st in stages] + ([[ladders['course_tail']]] if 'FADING' in stages else [])
        for now, nxt in zip(order, order[1:]):
            pairs += [('course ' + kind, a, b) for a in now for b in nxt if a != b]
    for name, ladder in (('course ladder', ladders['recovery']), ('hunger', ladders['hunger']['stages'])):
        pairs += [(name, a, b) for a, b in zip(ladder, ladder[1:])]
    return pairs


def eye_bridge_problems():
    """The generated eye bridges (presentation_fit.eye_bridges): both legs of each pass the eye rule, and a measured pair with no bridge
    face only ever involves a state of the body (a situation face, which a physical takeover enters and leaves)."""
    faces = read(LIB/'expressions/registry.json')['faces']
    bridges, _, unbridged = F.eye_bridges(faces, F.vocabulary(), F.transitions())
    found = [f'eye bridge {pair} -> {via}: a leg jumps' for pair, via in bridges.items()
             for a, b in [pair.split('>')] if eye_findings(a, via) or eye_findings(via, b)]
    found += [f'eye pair {pair} has no bridge face and neither is a state of the body' for pair in unbridged
              if not any(faces[f].get('situation') for f in pair.split('>'))]
    return found


def face_fit_problems():
    found = [f'{t.key()}: {kind} {detail}' for t in clip_timelines() + moment_timelines() for kind, _, detail in findings(t)]
    found += [f'ladder {source}: {detail}' for source, x, y in ladder_pairs() for _, _, detail in eye_findings(x, y)]
    return found


def print_transitions(wanted):
    for t in clip_timelines() + moment_timelines():
        if t.key() in wanted or t.ident in wanted:
            spans, sizes = lengths(t)
            print(f'{t.key()} duration={t.duration} loop={t.loop} covers={t.covers}')
            for (a, b, face), size in zip(spans, sizes):
                e = D.eye(face)
                print(f'  {a:6.2f}-{b:6.2f} held {size:5.2f}s {face:<16} eye {e[0][0]:+.2f},{e[0][1]:+.2f} h{e[0][3]:.2f}' if e else f'  {face} (no preset)')
            for (_, _, x), (_, _, y) in zip(spans, spans[1:]):
                shift, size = D.anchor_shift(x, y)
                print(f'  {x} -> {y}: anchor/size {shift:.2f}/{size:.2f} closed={D.closed(x) or D.closed(y)}')
            for kind, _, detail in findings(t):
                print('  FINDING', kind, detail)


# ---- Java ----------------------------------------------------------------------------------------------------------------------

ACTION_WITH_NUMBER = re.compile(r'\n\s+[A-Z][A-Z0-9_]*\(\s*"\w+"\s*,\s*[\d.]+')


def action_problems():
    """YukkuriAction names clips only: their length and loop are the clip data's (ClipMarkers)."""
    text = D.java_text(D.PKG/'entity/YukkuriAction.java')
    return [f'YukkuriAction.java: {n} constants carry a number; the clip data owns length and loop'
            for n in [len(ACTION_WITH_NUMBER.findall(text))] if n]


# ---- the whole check -----------------------------------------------------------------------------------------------------------

def problems():
    from face_usage import emitted_faces
    _, tags = forms_and_tags()
    return (registry_problems(emitted_faces()) + face_problems() + hold_problems() + state_override_problems() + selector_problems()
            + runtime_problems() + classification() + clip_problems(P.recipe(), tags, P.form_clips()) + coverage()['gaps']
            + face_fit_problems() + eye_bridge_problems() + action_problems())


def print_report(report):
    for name in ('full', 'basic', 'aquatic'):
        tier = report[name]
        line = f'{name:<8} {len(tier["forms"])} forms ({", ".join(tier["forms"])}): {tier["playable"]}/{tier["asked"]} requested rows play directly'
        if name == 'basic':
            line += f'; {len(tier["fallback_rows"])} distinct rows go through the fallback chain (not gaps)'
        if name == 'aquatic':
            line += f'; {len(tier["rows"])} aquatic rows'
        print(line)
    clips = P.recipe()['clips']
    limited = [c for c in clips if tags_of(clips, c) - {'all'}]
    based = [c for c in limited if 'base' in clips[c]]
    print(f'clips: {len(clips)} in the recipe, {len(limited)} need a tag beyond all, {len(based)} of those name a base fallback')
    faces = read(LIB/'expressions/registry.json')['faces']
    entries = D.moments()['performances']
    tag_family = {t: spec[0] for t, spec in F.tag_table(F.vocabulary()).items()}
    refile = sorted(s for s, e in entries.items() if e.get('tag') in tag_family and tag_family[e['tag']] != e['family'])
    if refile:
        print(f'{len(refile)} entries carry a tag of another family than their own (to refile): {", ".join(refile[:20])}')
    _, unmeasured, unbridged = F.eye_bridges(faces, F.vocabulary(), F.transitions())
    print(f'{len(unmeasured)} faces have no ink metrics (no eye bridge is generated for them): {", ".join(unmeasured)}; '
          f'{len(unbridged)} measured pairs have no bridge face: {", ".join(unbridged)}')
    reads = {f: row['reads_as'] for f, row in faces.items() if 'reads_as' in row}
    if reads:
        judged = {v: sorted(f for f, row in reads.items() if row['verdict'] == v) for v in ('series', 'acceptable', 'redraw')}
        print(f'{len(reads)} faces blind-read as another family than their own: {len(judged["series"])} judged in their series, '
              f'{len(judged["acceptable"])} acceptable in their uses, {len(judged["redraw"])} for art to redraw: '
              + ', '.join(f'{f} ({reads[f]["blind"]}; {reads[f]["why"]})' for f in judged['redraw']))


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--check', action='store_true', help='Exit 1 on any problem.')
    ap.add_argument('--report', action='store_true', help='Print the coverage tiers, the refile list and the blind readings.')
    ap.add_argument('--transitions', nargs='+', metavar='ID', help='Print spans and per-pair eye metrics of these clips or rows.')
    args = ap.parse_args(argv)
    if args.transitions:
        print_transitions(set(args.transitions))
        return 0
    if args.report:
        print_report(coverage())
    found = problems()
    for line in found:
        print('FAIL', line)
    print(f'presentation: {len(found)} problems')
    return 1 if (args.check and found) else 0


if __name__ == '__main__':
    raise SystemExit(main())
