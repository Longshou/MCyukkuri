"""Source-level emitted face coverage, deliberately checked on every runtime model."""
import json
import os
from pathlib import Path
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'


def resolve(library, model, face):
    """Identity face resolver kept for preview/player callers after E-03 removed aliases."""
    return face


def emitted_faces():
    shared = Path(subprocess.check_output(['git','rev-parse','--path-format=absolute','--git-common-dir'],cwd=ROOT,text=True).strip()).parent
    suffix = '.exe' if os.name == 'nt' else ''
    candidates = sorted((shared/'.local/tools/java').rglob('java' + suffix))
    if os.environ.get('JAVA_HOME'):
        candidates.append(Path(os.environ['JAVA_HOME'])/'bin'/('java' + suffix))
    java = next((p for p in candidates if p.is_file()), None) or shutil.which('java')
    if not java:
        raise RuntimeError('JDK missing: set JAVA_HOME or install under .local/tools/java')
    result = subprocess.run([str(java),'-Dstdout.encoding=UTF-8','-Dstderr.encoding=UTF-8',str(ROOT/'scripts/FaceUsage.java'),str(ROOT/'src/main/java')],
                            capture_output=True,text=True,encoding='utf-8',check=True)
    usage = {}
    for line in result.stdout.splitlines():
        if line.startswith('[') and ']' in line and '\t' not in line:
            continue
        face, sources = line.split('\t',1)
        usage.setdefault(face,set()).update(sources.split(';'))

    def spans(value, source):
        if isinstance(value,dict):
            for span in value.get('expression_spans',[]):
                usage.setdefault(span[2],set()).add(source)
            for key,child in value.items():
                if key!='expression_spans': spans(child,source)
        elif isinstance(value,list):
            for child in value: spans(child,source)
    # Includes base/behavior clips and every presentation revision, even overridden spans.
    for directory in ('yukkuri','yukkuri_presentation'):
        for path in sorted((ASSETS/directory).glob('*.json')):
            spans(json.loads(path.read_text(encoding='utf-8')),path.relative_to(ROOT).as_posix())
    # Moment rows are data emitters, including condition overrides and predator remaps.
    moments = ASSETS/'yukkuri_presentation/moments.json'
    if moments.is_file():
        data = json.loads(moments.read_text(encoding='utf-8'))
        for ident,row in data['moments'].items():
            for step in row['steps']:
                for _,face in step['faces']: usage.setdefault(face,set()).add('moment:'+ident)
            if 'condition_face' in row: usage.setdefault(row['condition_face'],set()).add('moment:'+ident)
        for face in data['predator_faces'].values(): usage.setdefault(face,set()).add('moment:predator_faces')
    # The body-state override table is a data emitter too: its states and clip fallbacks are the only home of their faces.
    states = ASSETS/'yukkuri_presentation/state_overrides.json'
    if states.is_file():
        data = json.loads(states.read_text(encoding='utf-8'))
        for ident,row in data['states'].items():
            for key in ('face','aquatic_face'):
                if key in row: usage.setdefault(row[key],set()).add('state:'+ident)
        for clip,face in data['clip_faces'].items(): usage.setdefault(face,set()).add('clip_face:'+clip)
        # Activity rows (StateOverrides.activity) hold the faces the activity-face providers return.
        for ident,row in data['activities'].items():
            for step in row['rows']: usage.setdefault(step['face'],set()).add('activity:'+ident)
    # The faces after a live birth, one of which each birth draws.
    ladders = json.loads((ROOT/'standards/yukkuri-library/presentation/transitions.json').read_text(encoding='utf-8'))['ladders']
    for face in ladders['birth_rest']: usage.setdefault(face,set()).add('ladder:birth_rest')
    return usage


def resolve(data, model, face):
    face = data.get('aliases', {}).get(face, face)
    return data.get('models', {}).get(model, {}).get('face_aliases', {}).get(face, face)


def check_coverage(data, usage, generated=None):
    registry = json.loads((ROOT/'standards/yukkuri-library/expressions/registry.json').read_text(encoding='utf-8'))['faces']
    for model,row in data['models'].items():
        for face,sources in sorted(usage.items()):
            # A face carried by named models only (registry models) is emitted only by code that checks the form.
            if model not in registry.get(face,{}).get('models',[model]): continue
            selected = face
            if selected not in row['selectable']:
                raise ValueError(f'Unselectable emitted face id={face} model={model} source={sorted(sources)[0]}')
            path = ASSETS/'textures/entity'/model/(selected+'.png')
            if not (generated is not None and path in generated) and not path.is_file():
                raise ValueError(f'Missing emitted face texture id={face} model={model}')
