"""Export presentation rows and the face hold bands (holds.json); --check validates references and byte-for-byte freshness."""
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


def read(path):
    return json.loads(path.read_text(encoding='utf-8'))


def validate(data):
    clips = {}
    for path in (ASSETS/'yukkuri').glob('*.json'):
        model = read(path)
        clips.update(model.get('clips', {}))
        clips.update(model.get('behavior_clips', {}))
    for model in read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models'].values():
        clips.update(model['clips'])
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
        if 'condition_face' in row:
            usage.setdefault(row['condition_face'], set()).add(ident)
    for face in data['predator_faces'].values():
        usage.setdefault(face, set()).add('predator_faces')
    for table in ('behaviors', 'reactions', 'groups', 'conditions'):
        for key, ident in data[table].items():
            if ident not in data['moments']:
                raise ValueError(f'{table}/{key}: unknown moment {ident}')
    check_coverage(read(ASSETS/'yukkuri_presentation/face_library.json'), usage)
    return data


def validate_holds(data):
    """Three bands in ascending order that do not overlap, each with a tail; a calming window that can be clamped."""
    previous = 0
    for name in ('SHORT', 'MEDIUM', 'LONG'):
        band = data['tiers'][name]
        if not previous < band['lo'] < band['hi']:
            raise ValueError(f'holds {name}: bands must be ascending and not overlap')
        if band['tail'] <= 0:
            raise ValueError(f'holds {name}: tail must be positive')
        previous = band['hi']
    fade = data['fade']
    if not 0 < fade['share'] <= 1 or not 0 < fade['min'] <= fade['max']:
        raise ValueError('holds fade: share in (0,1], 0 < min <= max')
    return data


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
    emit(TARGET, data, args.check)
    emit(HOLDS_TARGET, validate_holds(read(HOLDS_SOURCE)), args.check)
    print(f'Moments: {len(data["moments"])} rows and the hold bands '+('verified' if args.check else 'exported'))


if __name__ == '__main__':
    main()
