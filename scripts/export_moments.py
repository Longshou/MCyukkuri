"""Export presentation rows, the face hold bands (holds.json), the body-state overrides and the fit table (presentation_fit.json:
face tags and intensity, clip fit classes, entry causes, the transition rules and the mood response, read by PresentationFit, FaceRules
and MindMood); the runtime rows add the generated crossing lead-ins of every performance row (`lead_variants`); --check validates
references and byte-for-byte freshness."""
import argparse
import json
import math
from pathlib import Path

from face_usage import check_coverage

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
SOURCE = ROOT/'standards/yukkuri-library/presentation/moments.json'
TARGET = ASSETS/'yukkuri_presentation/moments.json'
HOLDS_SOURCE = ROOT/'standards/yukkuri-library/presentation/holds.json'
HOLDS_TARGET = ASSETS/'yukkuri_presentation/holds.json'
STATE_SOURCE = ROOT/'standards/yukkuri-library/presentation/state_overrides.json'
STATE_TARGET = ASSETS/'yukkuri_presentation/state_overrides.json'
FIT_TARGET = ASSETS/'yukkuri_presentation/presentation_fit.json'
RECIPE = ROOT/'standards/yukkuri-library/motions/variants/lore/recipe.json'
FACT_KEYS = ('stage', 'state', 'band', 'witnessed', 'relation', 'capability', 'mood', 'reason', 'phase', 'tone')
# The derived fact a performance row variant is chosen by: the crossing lead-in the admission asked for (FaceRules.lead).
LEAD_FACT = 'lead'
STAGES = ('young', 'adult')
HOLD_TIERS = ('SHORT', 'MEDIUM', 'LONG')
LEAN_TRAITS = ('attachment', 'self_control', 'boldness', 'friendliness')


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def clip_bases():
    """The shared base action of every clip that names one: the runtime fallback behind a form lacking the clip."""
    return {name: row['base'] for name, row in read(RECIPE)['clips'].items() if 'base' in row}


def validate_performances(data):
    """A semantic id selects ordered rows by the fixed fact vocabulary; the last row is the default one."""
    moments, families, performances = data['moments'], data['families'], data['performances']
    for name, family in families.items():
        if family['default'] not in moments:
            raise ValueError(f'families/{name}: unknown default row {family["default"]}')
        if moments[family['default']].get('hold') not in HOLD_TIERS:
            raise ValueError(f'families/{name}: the default row needs a hold tier')
    for semantic, entry in performances.items():
        if entry['family'] not in families:
            raise ValueError(f'performances/{semantic}: unknown family {entry["family"]}')
        if not semantic.startswith(entry['family']+'.'):
            raise ValueError(f'performances/{semantic}: id outside its family {entry["family"]}')
        rows = entry['rows']
        if not rows or 'when' in rows[-1]:
            raise ValueError(f'performances/{semantic}: the last row must be the unconditional one')
        for spec in rows:
            when = spec.get('when')
            if when is not None:
                if not when:
                    raise ValueError(f'performances/{semantic}: an empty when')
                for key, value in when.items():
                    if key not in FACT_KEYS:
                        raise ValueError(f'performances/{semantic}: unknown fact {key}')
                    if key == 'stage' and value not in STAGES:
                        raise ValueError(f'performances/{semantic}: unknown stage {value}')
                    if key == 'witnessed' and not isinstance(value, bool):
                        raise ValueError(f'performances/{semantic}: witnessed must be a boolean')
            row = moments.get(spec['row'])
            if row is None:
                raise ValueError(f'performances/{semantic}: unknown row {spec["row"]}')
            if row.get('hold') not in HOLD_TIERS:
                raise ValueError(f'performances/{semantic}: row {spec["row"]} needs a hold tier')
            if len(row['steps']) != 1:
                raise ValueError(f'performances/{semantic}: row {spec["row"]} must play one clip')


def runtime_clips():
    """Every clip the runtime models and the motion corrections carry, by name."""
    clips = {}
    for path in (ASSETS/'yukkuri').glob('*.json'):
        model = read(path)
        clips.update(model.get('clips', {}))
        clips.update(model.get('behavior_clips', {}))
    for model in read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models'].values():
        clips.update(model['clips'])
    return clips


def validate(data):
    clips = runtime_clips()
    emotes = {r['id'] for r in read(ASSETS/'textures/emote/emotes.json')['emotes']}
    usage = {}
    for ident, row in data['moments'].items():
        if not row['steps']:
            raise ValueError(f'{ident}: empty steps')
        for step in row['steps']:
            if step['clip'] not in clips:
                raise ValueError(f'{ident}: unknown clip {step["clip"]}')
            for key in ('tempo', 'intensity'):
                if not math.isfinite(step[key]) or step[key] <= 0:
                    raise ValueError(f'{ident}: invalid {key}')
            duration = clips[step['clip']]['duration']/step['tempo']
            previous = -1
            for at, face in step['faces']:
                if not math.isfinite(at) or at < 0 or at <= previous or at >= duration:
                    raise ValueError(f'{ident}: invalid face time {at}')
                usage.setdefault(face, set()).add(ident)
                previous = at
            if step.get('emote') and step['emote'] not in emotes:
                raise ValueError(f'{ident}: unknown emote {step["emote"]}')
            for key in ('particle', 'sound'):
                if step.get(key) and not step[key].startswith('minecraft:'):
                    raise ValueError(f'{ident}: {key} must be a vanilla resource id')
        for key in ('ticks', 'delay'):
            if key in row and (isinstance(row[key], bool) or not isinstance(row[key], int) or row[key] <= 0):
                raise ValueError(f'{ident}: {key} must be a positive integer')
        for key in ('decorative', 'cue', 'force'):
            if key in row and not isinstance(row[key], bool):
                raise ValueError(f'{ident}: {key} must be a boolean')
        if 'after' in row and row['after'] not in clips:
            raise ValueError(f'{ident}: unknown after clip {row["after"]}')
        if 'condition_face' in row:
            usage.setdefault(row['condition_face'], set()).add(ident)
        if 'lean' in row:
            if not row['lean']:
                raise ValueError(f'{ident}: empty lean')
            for trait, weight in row['lean'].items():
                if trait not in LEAN_TRAITS:
                    raise ValueError(f'{ident}: unknown lean trait {trait}')
                if isinstance(weight, bool) or not isinstance(weight, (int, float)) or not math.isfinite(weight):
                    raise ValueError(f'{ident}: lean weight must be a number')
    for face in data['predator_faces'].values():
        usage.setdefault(face, set()).add('predator_faces')
    for family in data['families'].values():
        usage.setdefault(family['face'], set()).add('families')
    for table in ('behaviors', 'reactions', 'groups', 'conditions'):
        for key, ident in data[table].items():
            if ident not in data['moments']:
                raise ValueError(f'{table}/{key}: unknown moment {ident}')
    validate_performances(data)
    check_coverage(read(ASSETS/'yukkuri_presentation/face_library.json'), usage)
    return data


def validate_holds(data):
    """Three bands in ascending order that do not overlap, each with a tail; the hit and flinch bands above the reading floor."""
    previous = 0
    for name in ('SHORT', 'MEDIUM', 'LONG'):
        band = data['tiers'][name]
        if not previous < band['lo'] < band['hi']:
            raise ValueError(f'holds {name}: bands must be ascending and not overlap')
        if band['tail'] <= 0:
            raise ValueError(f'holds {name}: tail must be positive')
        previous = band['hi']
    for name in ('struck', 'flinch'):
        band = data[name]
        if not 10 <= band['lo'] < band['hi']:
            raise ValueError(f'holds {name}: lo must be at least the 10-tick floor a face needs to read, below hi')
    return data


def opening_face(row, family_face):
    """The face a row shows at its first tick (Performances.face): its first step's face at 0, else its family's face."""
    face = family_face
    for at, ident in row['steps'][0]['faces']:
        if at <= 0:
            face = ident
    return face


def lead_variants(data, fit, clips):
    """The runtime rows and performance entries with the crossing lead-ins (presentation/README.md 过渡规则): for each performance row
    whose opening face a crossing can reach (presentation_fit.json cross.leads), a variant `<row>~<lead>` whose first step (`lead`: 1, the
    one-shot steps before the row) shows the lead's faces on the idle clip for their ticks, then the row's own steps exactly as authored,
    selected by the derived fact `lead` just before the row it varies (the row's own facts still choose which row). A decorative row gets
    none: a flourish that would need one is refused."""
    moments = dict(data['moments'])
    lead_of, lead_faces = fit['cross']['leads'], fit['cross']['lead_faces']
    idle = clips['idle']['duration']
    performances = {}
    for semantic, entry in data['performances'].items():
        family_face = data['families'][entry['family']]['face']
        rows = []
        for spec in entry['rows']:
            row = data['moments'][spec['row']]
            # A decorative flourish that would need a lead-in is refused, never led in (Performances.play).
            leads = () if row.get('decorative') else sorted(set(lead_of.get(opening_face(row, family_face), {}).values()))
            for ident in leads:
                variant = f'{spec["row"]}~{ident}'
                if variant not in moments:
                    seconds, faces = 0, []
                    for face, ticks in lead_faces[ident]:
                        faces.append([round(seconds, 4), face])
                        seconds += ticks/20
                    lead = dict(clip='idle', tempo=round(idle/seconds, 6), intensity=1, faces=faces)
                    moments[variant] = {**row, 'lead': 1, 'steps': [lead] + row['steps'],
                                        **({'ticks': row['ticks'] + round(seconds*20)} if 'ticks' in row else {})}
                rows.append({'when': {**spec.get('when', {}), LEAD_FACT: ident}, 'row': variant})
            rows.append(spec)
        performances[semantic] = {**entry, 'rows': rows}
    return moments, performances


def unnamed(table):
    """A table of objects without their display `name` (the asset index reads names from the source; the game never shows them)."""
    return {key: {k: v for k, v in row.items() if k != 'name'} for key, row in table.items()}


def emit(path, data, check):
    encoded = (json.dumps(data, ensure_ascii=False, separators=(',', ':'))+'\n').encode('utf-8')
    if check:
        if path.read_bytes() != encoded:
            raise ValueError(f'Outdated {path.name} runtime; run scripts/export_moments.py')
    else:
        path.write_bytes(encoded)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    data = validate(read(SOURCE))
    data['clip_bases'] = clip_bases()
    # The classification and transition rules the runtime `[presentation] fit` trace reads (presentation_fit.py).
    import presentation_atoms_data as P
    import presentation_fit as F
    fit = F.runtime_table(read(F.LIB/'expressions/registry.json')['faces'], read(F.TIERS), data, F.vocabulary(), F.transitions(),
                          sorted(P.form_clips()))
    moments, performances = lead_variants(data, fit, runtime_clips())
    emit(TARGET, {**data, 'moments': unnamed(moments), 'performances': unnamed(performances)}, args.check)
    holds = validate_holds(read(HOLDS_SOURCE))
    emit(HOLDS_TARGET, {**holds, 'tiers': unnamed(holds['tiers'])}, args.check)
    states = read(STATE_SOURCE)
    emit(STATE_TARGET, states, args.check)
    emit(FIT_TARGET, fit, args.check)
    print(f'Moments: {len(data["moments"])} rows and {len(moments) - len(data["moments"])} lead-ins, the hold bands, {len(states["states"])} body states and the fit table '
          f'({len(fit["faces"])} faces, {len(fit["motions"])} clips) ' + ('verified' if args.check else 'exported'))


if __name__ == '__main__':
    main()
