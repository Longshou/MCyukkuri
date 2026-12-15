"""Read-only data-side checks of the presentation atoms (design: presentation-atoms, section 5), with the coverage report by tier.

    python scripts/check_presentation.py --check           # exit 1 on a problem above the baseline
    python scripts/check_presentation.py --report          # the coverage tiers and the clip counts, no exit code
    python scripts/check_presentation.py --write-baseline  # tighten the identical-face baseline (it may only shrink)

Checks:
  faces    every face of the registry except a B frame has a `family` and a `rung` (a `situation` is optional); the vocabulary is the
           registry's own `families` / `situations`; a B frame has none. Java reads `family` and `rung` (FaceRules: the mood of a face
           off the plain rung, its valence). No two faces look exactly alike (eye, brow and mouth image and geometry) except the pairs
           in the baseline.
  holds    presentation/holds.json has three ascending, disjoint bands, a calming window and the hit and flinch bands (the
           exporter checks the runtime copy).
  clips    every clip of the lore recipe resolves `requires` (own, or its `base` chain's) to known recipe groups; `base` exists,
           has no cycle and is available to at least the forms that have the clip (requires of the base is a subset); every form has
           exactly the clips whose tags it has (none missing, none stray).
  coverage presentation/coverage.json tiers: the full forms are the recipe group `breeding`; every full form can play every row it
           can request; every aquatic form can play every aquatic row. A row a basic form cannot play directly is reported as a
           fallback row, not a gap.
  selector every semantic id is passed by a literal `Performances.play` call and every such literal names a semantic id; each id
           ends with an unconditional row, so the selector finds a row for every combination of facts.
  states   presentation/state_overrides.json: every state face and clip fallback is a registry face the forms of its coverage tier
           can select, every state clip is a recipe clip those forms can play, and the priorities ascend in file order.
  entries  every face of the rows a performance entry selects keeps transitions.json `entry` (no stronger than the entry on its
           default row, no tears for a cause they do not fit): the runtime shows the authored face, so a breach fails here.
ladders  presentation/transitions.json `ladders` (calming, gate, course, hunger) name registry faces and keep the transition rules
         (scripts/presentation_fit.py, the same swings FaceRules bridges where the face is shown); check_face_fit.py --calming checks
         their eye rule. Java holds no ladder.
"""
import argparse
import fnmatch
import json
import re
import sys
from collections import Counter, defaultdict
from functools import lru_cache
from pathlib import Path

import check_face_fit as fit
import face_catalog_data as D
import presentation_atoms_data as P
import presentation_fit as F
import presentation_literal as L

LIB = D.LIB
PRESENTATION = LIB/'presentation'


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def face_problems(doc=None):
    """Problems of the face atoms; the arguments let a test feed a broken registry."""
    doc = doc or read(LIB/'expressions/registry.json')
    faces = doc['faces']
    found = []
    for face, row in faces.items():
        if row.get('frame_of'):
            for key in ('family', 'situation', 'rung'):
                if key in row:
                    found.append(f'{face}: a B frame follows its A frame and has no {key}')
            continue
        if row.get('family') not in doc['families']:
            found.append(f'{face}: family {row.get("family")!r} is not one of the registry families')
        if 'situation' in row and row['situation'] not in doc['situations']:
            found.append(f'{face}: situation {row["situation"]!r} is not one of the registry situations')
        rung = row.get('rung')
        if isinstance(rung, bool) or not isinstance(rung, (int, float)) or not -1 <= rung <= 1:
            found.append(f'{face}: rung {rung!r} must be a number from -1 to 1')
    return found


def tear_look(face):
    """The tear layers of a preset: tears are part of what a viewer reads, so a teary face is not its dry twin."""
    preset = read(LIB/f'expressions/presets/{face}.json')
    names = ('face_tear_left', 'face_tear_right')
    return json.dumps([[preset['parts'].get(n) for n in names], [preset.get('geometry_offsets', {}).get(n) for n in names]], sort_keys=True)


def identical_pairs():
    """[[a, b]] of faces that look exactly alike (eye, brow, mouth and tear image and geometry; blush and effects follow the face);
    a B frame is its A frame's."""
    by_look = defaultdict(list)
    for face, row in read(LIB/'expressions/registry.json')['faces'].items():
        if not row.get('frame_of') and (LIB/f'expressions/presets/{face}.json').is_file():
            by_look[fit.look(face) + tear_look(face)].append(face)
    return sorted(sorted(group)[i:i+2] for group in by_look.values() for i in range(0, len(group)-1))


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
        for tag in tags_of(clips, name):
            if tag not in groups:
                found.append(f'{name}: requires {tag!r}, which is not a recipe group')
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


def unshared_bases(recipe, form_tags):
    """{clip: base} for a clip some form has but whose `base` that form lacks: the base cannot stand in for it there."""
    clips = recipe['clips']
    return {name: row['base'] for name, row in clips.items() if row.get('base') in clips
            and any(tags_of(clips, name) <= tags and not tags_of(clips, row['base']) <= tags for tags in form_tags.values())}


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
             'predator': [f for f in forms if 'prey' not in tags[f]]}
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
    return found


# ---- classification (presentation/emotions.json, transitions.json) ----------------------------------------------------------------

# A row is unclassified while one of its faces or clips is: a new row on an unclassified clip fails even when the clip is in the baseline.
CLASS_KEYS = ('unclassified_faces', 'unclassified_clips', 'unclassified_entries', 'unclassified_rows', 'row_misfits', 'entry_misfits',
              'scope_rows')


def classification(doc=None, tiers=None, moments=None, form_clips=None):
    """(hard problems, {baseline key: findings}, {file: count} of Java literals of a forms-scoped face or clip). The arguments let a
    test feed broken data."""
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
    found += entry_found + F.transition_problems(trans, faces, vocab)
    if set(vocab['families']) != set(doc['families']):
        found.append(f'emotions.json families differ from the registry families: {sorted(set(vocab["families"]) ^ set(doc["families"]))}')
    soft = dict(unclassified_faces=faces_open, unclassified_clips=clips_open, unclassified_entries=entries_open,
                unclassified_rows=rows_open, row_misfits=misfits, entry_misfits=entry_misfits, scope_rows=scoped)
    return found, soft, F.java_scope_literals(faces, tiers, vocab)


def class_gate(allow, soft, java):
    """Findings above the baseline: a new unclassified item, a new misfit or scope finding, a file with more literals."""
    base = allow['data'].get('classes', {})
    found = []
    for key in CLASS_KEYS:
        found += [f'{key}: {item}' for item in soft[key] if item not in base.get(key, [])]
    allowed = allow['data'].get('scope_java', {})
    found += [f'scope_java: {file} names the forms-scoped {ident} {n} times (baseline {allowed.get(file, {}).get(ident, 0)})'
              for file, ids in sorted(java.items()) for ident, n in ids.items() if n > allowed.get(file, {}).get(ident, 0)]
    return found


def shrunk_classes(allow, soft, java, opened=False):
    """The classification baseline after an import or a fix: only what is still found stays. A category the baseline no longer
    holds is strict (a rule that reached zero is locked; any finding is a problem, never written back). With `opened`, a misfit
    or scope finding that names an id the old baseline held as unclassified may enter (classifying it is what reveals it);
    nothing else may grow."""
    if 'classes' not in allow['data']:
        # The first baseline of the classification gate holds everything found when the gate was introduced.
        return {key: sorted(soft[key]) for key in CLASS_KEYS if soft[key]}, dict(sorted(java.items())), []
    base = allow['data']['classes']
    was_open = set(base.get('unclassified_faces', [])) | set(base.get('unclassified_clips', [])) | set(base.get('unclassified_entries', []))
    out, refused = {}, []
    for key in CLASS_KEYS:
        keep = []
        for item in soft[key]:
            if item in base.get(key, []):
                keep.append(item)
            elif opened and not key.startswith('unclassified') and set(re.findall(r'\b(?:face|clip|entry) ([\w.]+)', item)) & was_open:
                keep.append(item)
            else:
                refused.append(f'{key}: {item}')
        if keep:
            out[key] = sorted(keep)
    allowed = allow['data'].get('scope_java', {})
    scope_java = {}
    for file, ids in sorted(java.items()):
        for ident, n in ids.items():
            had = allowed.get(file, {}).get(ident, 0)
            if n > had and not (opened and ident in was_open):
                refused.append(f'scope_java: {file} {ident}')
            scope_java.setdefault(file, {})[ident] = n
    return out, scope_java, refused


def runtime_problems():
    """Every semantic id Java requests and every row it can select exists in the exported runtime moments: the game reads that
    file, so a source-only entry or row (or a stale export) would leave `Performances.play` without a row."""
    path = D.ASSETS/'yukkuri_presentation/moments.json'
    if not path.is_file():
        return [f'{path}: the exported runtime moments are missing']
    runtime = read(path)
    data, requested = D.moments(), requested_ids()
    found = []
    for semantic in sorted(set(requested)):
        entry = data['performances'].get(semantic)
        if entry is None:
            continue  # selector_problems reports the missing source entry
        if semantic not in runtime.get('performances', {}):
            found.append(f'{semantic}: requested by Java but not in the exported runtime performances')
            continue
        for spec in entry['rows']:
            if spec['row'] not in runtime.get('moments', {}):
                found.append(f'{semantic}: row {spec["row"]} is not in the exported runtime moments')
    for semantic, entry in sorted(runtime.get('performances', {}).items()):
        for spec in entry['rows']:
            if spec['row'] not in runtime.get('moments', {}):
                found.append(f'{semantic}: exported row {spec["row"]} is not in the exported runtime moments')
    return found


def problems(allow):
    found = face_problems() + hold_problems() + state_override_problems() + selector_problems() + runtime_problems()
    hard, soft, java = classification()
    found += hard + class_gate(allow, soft, java)
    pairs = identical_pairs()
    found += [f'faces {a} and {b} look exactly alike: keep one (the baseline lists the pairs that still exist)'
              for a, b in pairs if [a, b] not in allow['data']['identical_faces']]
    _, tags = forms_and_tags()
    found += clip_problems(P.recipe(), tags, P.form_clips())
    bases = unshared_bases(P.recipe(), tags)
    found += [f'{name}: its base {base} is missing on some form that has the clip, so it cannot stand in there'
              for name, base in sorted(bases.items()) if name not in allow['data']['unshared_bases']]
    found += coverage()['gaps']
    return found, pairs, bases, soft, java


def print_classes(soft, java):
    faces = read(LIB/'expressions/registry.json')['faces']
    a_faces = [f for f, row in faces.items() if not row.get('frame_of')]
    tiers = read(F.TIERS)['clips']
    entries = D.moments()['performances']
    rows = D.moments()['moments']
    _, _, open_rows = F.row_findings(D.moments(), faces, F.clip_classes(read(F.TIERS), F.vocabulary())[0], F.vocabulary(), P.form_clips())
    print(f'classified: faces {len(a_faces) - len(soft["unclassified_faces"])}/{len(a_faces)}, '
          f'clips {len(tiers) - len(soft["unclassified_clips"])}/{len(tiers)}, '
          f'entries {len(entries) - len(soft["unclassified_entries"])}/{len(entries)}, '
          f'rows (all faces and clips classified) {len(rows) - len(open_rows)}/{len(rows)}')
    print(f'findings: {len(soft["row_misfits"])} row misfits, {len(soft["entry_misfits"])} entry misfits, '
          f'{len(soft["scope_rows"])} rows outside a scope, {sum(n for ids in java.values() for n in ids.values())} Java literals of a forms-scoped id in {len(java)} files')
    tag_family = {t: spec[0] for t, spec in F.tag_table(F.vocabulary()).items()}
    refile = sorted(s for s, e in entries.items() if e.get('tag') in tag_family and tag_family[e['tag']] != e['family'])
    if refile:
        print(f'{len(refile)} entries carry a tag of another family than their own (to refile): {", ".join(refile[:20])}')
    reads = {f: row['reads_as'] for f, row in faces.items() if 'reads_as' in row}
    if reads:
        judged = {v: sorted(f for f, row in reads.items() if row['verdict'] == v) for v in ('series', 'acceptable', 'redraw')}
        print(f'{len(reads)} faces blind-read as another family than their own: {len(judged["series"])} judged in their series, '
              f'{len(judged["acceptable"])} acceptable in their uses, {len(judged["redraw"])} for art to redraw: '
              + ', '.join(f'{f} ({reads[f]["blind"]}; {reads[f]["why"]})' for f in judged['redraw']))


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


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--check', action='store_true', help='Exit 1 on a problem above the baseline.')
    ap.add_argument('--report', action='store_true', help='Print the coverage tiers.')
    ap.add_argument('--write-baseline', action='store_true',
                    help='Tighten the baselines (never adds a pair, a base or a classification finding).')
    ap.add_argument('--shrink-classes', action='store_true',
                    help='After an import: drop what is now classified, admit only findings that name a formerly unclassified id.')
    args = ap.parse_args(argv)
    allow = L.load()
    found, pairs, bases, soft, java = problems(allow)
    if args.write_baseline or args.shrink_classes:
        grown = [p for p in pairs if p not in allow['data']['identical_faces']] + [b for b in bases if b not in allow['data']['unshared_bases']]
        classes, scope_java, refused = shrunk_classes(allow, soft, java, opened=args.shrink_classes)
        if grown or refused:
            print(f'refusing to add to the baseline: {grown + refused}')
            return 1
        allow['data'].update(identical_faces=pairs, unshared_bases=sorted(bases), classes=classes)
        if scope_java:
            allow['data']['scope_java'] = scope_java
        else:
            allow['data'].pop('scope_java', None)
        L.save(allow)
        print(f'Wrote baseline: {len(pairs)} identical face pairs, {len(bases)} clips with an unshared base, '
              + ', '.join(f'{len(v)} {k}' for k, v in classes.items()) + f', {sum(n for ids in scope_java.values() for n in ids.values())} scoped Java literals')
        return 0
    if args.report:
        print_report(coverage())
        print_classes(soft, java)
    for line in found:
        print('FAIL', line)
    stale = [p for p in allow['data']['identical_faces'] if p not in pairs] + [b for b in allow['data']['unshared_bases'] if b not in bases]
    base = allow['data'].get('classes', {})
    stale += [f'{key}: {item}' for key in CLASS_KEYS for item in base.get(key, []) if item not in soft[key]]
    stale += [f'scope_java: {file} {ident}' for file, ids in allow['data'].get('scope_java', {}).items()
              for ident, n in ids.items() if java.get(file, {}).get(ident, 0) < n]
    if stale:
        print(f'baseline can be lowered: {len(stale)} entries are fixed (--write-baseline): {stale[:8]}')
    print(f'presentation data: {len(found)} problems, {len(pairs)} identical face pairs and {len(bases)} unshared bases '
          f'(baseline {len(allow["data"]["identical_faces"])} and {len(allow["data"]["unshared_bases"])})')
    return 1 if (args.check and found) else 0


if __name__ == '__main__':
    raise SystemExit(main())
