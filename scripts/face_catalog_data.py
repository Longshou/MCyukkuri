"""Data side of the face and fixed-emotion catalogue (`preview.py face-catalog`): reads the sources of truth, scans the Java
emitters as text, and returns the face index, the presentation rows and the inconsistency findings. Read-only; no HTML here.

Sources: `expressions/{registry,index,runtime}.json`, presets and thumbnails, `provenance/standard-expressions.json`,
`presentation/{moments,expressions}.json`, lore and toilet-contact recipes, `motions/tiers.json`, the runtime `face_library.json`
and `motion_corrections.json`, and the Java sources under `src/main/java` (text scan; never `.local/`).
"""
import json
import re
import subprocess
from collections import defaultdict
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT/'standards/yukkuri-library'
ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
JAVA = ROOT/'src/main/java'
PKG = JAVA/'io/github/longshou/mcyukkuri'

KIND_LABEL = dict(standard='标准', derived='派生', adult='成年状态', corpse='遗骸', domain='专属')
TIER_TICKS = dict(SHORT=(30, 60), MEDIUM=(70, 130), LONG=(160, 320))   # mirrors FaceTier; checked against the source below
EMIT = ('showReaction', 'forceReaction', 'holdReaction', 'showReactionDelayed', 'showAmbient', 'showAmbientCue',
        'showReactionCue', 'struckReaction', 'startReaction')


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def rel(path):
    return Path(path).relative_to(ROOT).as_posix()


# ---- Java text scan -----------------------------------------------------------------------------------------------------------

@lru_cache(None)
def java_files():
    return sorted(JAVA.rglob('*.java'))


@lru_cache(None)
def java_text(path):
    return Path(path).read_text(encoding='utf-8')


@lru_cache(None)
def java_lines(path):
    return java_text(path).splitlines()


@lru_cache(None)
def blank_lines(path):
    return blank_comments(java_text(path)).splitlines()


@lru_cache(None)
def blank_comments(text):
    """Same length, comments and char literals replaced by spaces so offsets and line numbers stay valid; strings are kept."""
    out, i, n = [], 0, len(text)
    while i < n:
        c = text[i]
        if text.startswith('//', i):
            j = text.find('\n', i)
            j = n if j < 0 else j
            out.append(' '*(j-i)); i = j
        elif text.startswith('/*', i):
            j = text.find('*/', i+2)
            j = n if j < 0 else j+2
            out.append(re.sub(r'[^\n]', ' ', text[i:j])); i = j
        elif c == '"':
            j = i+1
            while j < n and text[j] != '"':
                j += 2 if text[j] == '\\' else 1
            out.append(text[i:j+1]); i = j+1
        elif c == "'":
            j = i+1
            while j < n and text[j] != "'":
                j += 2 if text[j] == '\\' else 1
            out.append(' '*(j+1-i)); i = j+1
        else:
            out.append(c); i += 1
    return ''.join(out)


def split_args(body):
    args, depth, cur, i = [], 0, [], 0
    while i < len(body):
        c = body[i]
        if c == '"':
            j = i+1
            while j < len(body) and body[j] != '"':
                j += 2 if body[j] == '\\' else 1
            cur.append(body[i:j+1]); i = j+1; continue
        if c in '([{<' and not (c == '<' and not re.match(r'<[A-Z]', body[i:i+2])):
            depth += 1
        elif c in ')]}>' and not (c == '>' and depth == 0):
            depth -= 1
        if c == ',' and depth == 0:
            args.append(''.join(cur).strip()); cur = []
        else:
            cur.append(c)
        i += 1
    if ''.join(cur).strip():
        args.append(''.join(cur).strip())
    return args


def calls(path):
    """[(line, method, [args])] of every emitter call in one file (declarations skipped)."""
    text = blank_comments(java_text(path))
    out = []
    for m in re.finditer(r'(?<![\w$])(' + '|'.join(EMIT) + r')\s*\(', text):
        start, depth, i = m.end(), 1, m.end()
        while i < len(text) and depth:
            c = text[i]
            if c == '"':
                i += 1
                while i < len(text) and text[i] != '"':
                    i += 2 if text[i] == '\\' else 1
            elif c == '(':
                depth += 1
            elif c == ')':
                depth -= 1
            i += 1
        args = split_args(text[start:i-1])
        if args and re.match(r'^(final\s+)?[A-Z][\w.<>]*\s+\w+$|^(String|int|boolean|long|float)\s+\w+$', args[0]):
            continue                    # a declaration
        before = text[max(0, m.start()-24):m.start()].rstrip()
        if re.search(r'\b(void|boolean|String|public|private|static)$', before):
            continue
        out.append((text.count('\n', 0, m.start())+1, m.group(1), args))
    return out


@lru_cache(None)
def constants():
    """name -> string / int value of every `static final` constant whose name is unique across the sources."""
    seen = defaultdict(set)
    for path in java_files():
        for name, value in re.findall(r'static\s+final\s+String\s+(\w+)\s*=\s*("(?:[^"\\]|\\.)*")\s*;', java_text(path)):
            seen[name].add(json.loads(value))
        for name, value in re.findall(r'static\s+final\s+int\s+(\w+)\s*=\s*(\d+)\s*;', java_text(path)):
            seen[name].add(int(value))
    return {k: next(iter(v)) for k, v in seen.items() if len(v) == 1}


STRING = re.compile(r'"(?:[^"\\]|\\.)*"')
CONST = re.compile(r'(?:[A-Za-z]\w*\.)*[A-Z][A-Z0-9_]+')


def branches(expr):
    """The alternatives of a conditional expression (`c ? a : b`, nested), conditions dropped; any other expression is one branch."""
    expr = expr.strip()
    while expr.startswith('(') and expr.endswith(')'):
        depth = 0
        for i, c in enumerate(expr):
            depth += c == '('
            depth -= c == ')'
            if depth == 0 and i < len(expr)-1:
                break
        else:
            expr = expr[1:-1].strip()
            continue
        break
    depth, q, i = 0, -1, 0
    while i < len(expr):
        c = expr[i]
        if c == '"':
            i = (STRING.match(expr, i) or re.compile('.*', re.S).match(expr, i)).end(); continue
        depth += c in '([{'
        depth -= c in ')]}'
        if c == '?' and depth == 0:
            q = i
            break
        i += 1
    if q < 0:
        return [expr]
    depth, nest, i = 0, 0, q+1
    while i < len(expr):
        c = expr[i]
        if c == '"':
            i = (STRING.match(expr, i) or re.compile('.*', re.S).match(expr, i)).end(); continue
        depth += c in '([{'
        depth -= c in ')]}'
        if depth == 0 and c == '?':
            nest += 1
        elif depth == 0 and c == ':':
            if nest == 0:
                return branches(expr[q+1:i]) + branches(expr[i+1:])
            nest -= 1
        i += 1
    return [expr]


def strings(arg):
    """The string values an argument can take: literal and constant alternatives (calls and variables are not looked into)."""
    out = set()
    for branch in branches(arg):
        if STRING.fullmatch(branch):
            out.add(json.loads(branch))
        elif CONST.fullmatch(branch) and isinstance(constants().get(branch.rsplit('.', 1)[-1]), str):
            out.add(constants()[branch.rsplit('.', 1)[-1]])
    return out


def local_values(path, line, arg):
    """Strings a plain identifier argument can hold: its assignments between its declaration and the call (same file, 80 lines at most)."""
    name = arg.strip()
    if not re.fullmatch(r'[a-z]\w*', name):
        return set()
    out = set()
    for text in reversed(blank_lines(path)[max(0, line-81):line-1]):
        m = re.search(r'(?<![\w.])' + re.escape(name) + r'\s*=(?!=)\s*([^;]*)', text)
        if m:
            out |= strings(m.group(1))
            if re.search(r'\b(String|var)\s+' + re.escape(name) + r'\s*=', text):
                break
    return out


def literal_only(arg):
    return all(STRING.fullmatch(b) or CONST.fullmatch(b) for b in branches(arg))


def number(arg):
    arg = arg.strip()
    if arg.isdigit():
        return int(arg)
    value = constants().get(arg.rsplit('.', 1)[-1])
    return value if isinstance(value, int) else None


def tier_of(arg):
    m = re.search(r'Tier\.(SHORT|MEDIUM|LONG)\b', arg)
    return m.group(1) if m else None


def is_tier(arg):
    return bool(re.search(r'Tier|(?<!\w)tier(?!\w)', arg))


def site(path, line, method, args):
    """Normalise one emitter call to dict(file, line, method, clip, face, event, ticks, tier); values are raw argument text."""
    n = len(args)
    s = dict(file=rel(path), line=line, method=method, clip=None, face=None, event=None, ticks=None, tier=None)
    pick = lambda i: args[i] if i < n else None
    if method in ('showReaction', 'forceReaction'):
        tier_at = next((i for i in (4, 3, 2) if i < n and is_tier(args[i])), None)
        if tier_at == 2:
            s.update(face=args[0], event=args[1], tier=args[2])
        elif tier_at == 3:
            s.update(clip=args[0], face=args[1], event=args[2], tier=args[3])
        elif tier_at == 4:
            s.update(clip=args[0], face=args[1], event=args[2], ticks=args[3], tier=args[4])
        elif n >= 3:
            s.update(clip=args[0], face=args[1], event=args[2])
        else:
            return None
    elif method == 'holdReaction':
        if n == 3:
            s.update(face=args[0], event=args[1], ticks=args[2])
        elif n >= 4:
            s.update(clip=args[0], face=args[1], event=args[2], ticks=args[3])
    elif method == 'showReactionDelayed':
        if n < 4 or args[0] == 'null':
            return None
        s.update(face=args[0], event=args[1], ticks=args[2])
    elif method == 'showAmbient':
        s.update(face=pick(0), event=pick(1), ticks=pick(2))
    elif method in ('showAmbientCue', 'showReactionCue'):
        s.update(clip=pick(0), face=pick(1), event=pick(2))
    elif method == 'struckReaction':
        s.update(clip=pick(0), face=pick(1), event=pick(2), ticks=pick(3))
    elif method == 'startReaction':
        s.update(face=pick(0), event=pick(1), ticks=pick(2), tier=pick(3))
    return s


@lru_cache(None)
def reaction_sites(registry_ids):
    """Every emitter call as a dict with resolved face / event value sets; `dynamic_face` when the face is not a plain literal."""
    out = []
    for path in java_files():
        if 'client/' in rel(path) and 'ViewerStage' in path.name:
            continue
        for line, method, args in calls(path):
            s = site(path, line, method, args)
            if not s or s['face'] is None:
                continue
            faces = {f for f in strings(s['face'])|local_values(path, line, s['face']) if f in registry_ids}
            s['faces'] = sorted(faces)
            s['dynamic_face'] = not literal_only(s['face'])
            s['face_text'] = s['face']
            events = (strings(s['event'])|local_values(path, line, s['event'])) if s['event'] else set()
            s['events'] = sorted(e for e in events if e)
            s['dynamic_event'] = bool(s['event']) and s['event'] != 'null' and not literal_only(s['event'])
            s['paired'] = len(branches(s['face'])) > 1 and bool(s['event']) and len(branches(s['event'])) > 1
            s['tick_value'] = number(s['ticks']) if s['ticks'] else None
            s['tier_name'] = tier_of(s['tier'] or '')
            clip = s['clip']
            s['clip_text'] = clip
            out.append(s)
    return out


# ---- sources of truth ------------------------------------------------------------------------------------------------------------

@lru_cache(None)
def registry():
    return read(LIB/'expressions/registry.json')['faces']


@lru_cache(None)
def face_library():
    return read(ASSETS/'yukkuri_presentation/face_library.json')


@lru_cache(None)
def moments():
    return read(LIB/'presentation/moments.json')


@lru_cache(None)
def clip_table():
    """Game clip lengths exactly as ClipMarkers reads them: motion_corrections.json (first model wins), then reimu `clips`, then
    remilia `behavior_clips`; a clip in none of them counts as one second."""
    out = {}
    for model, row in read(ASSETS/'yukkuri_presentation/motion_corrections.json')['models'].items():
        for name, clip in row.get('clips', {}).items():
            out.setdefault(name, dict(duration=clip['duration'], loop=clip.get('loop', False), model=model))
    for species, group in (('reimu', 'clips'), ('remilia', 'behavior_clips')):
        for name, clip in read(ASSETS/f'yukkuri/{species}.json').get(group, {}).items():
            out.setdefault(name, dict(duration=clip['duration'], loop=clip.get('loop', False), model=species))
    return out


def clip_seconds(name):
    return clip_table().get(name, dict(duration=1.0))['duration']   # ClipMarkers.MISSING is one second


@lru_cache(None)
def mood_tables():
    """FaceMood.OF and VALENCE read as text: face -> (mood name, valence)."""
    text = (PKG/'entity/presentation/FaceMood.java').read_text(encoding='utf-8')
    of_block = text[text.index('OF = Map.ofEntries'):text.index('public static FaceMood of')]
    mood = {f: m for f, m in re.findall(r'Map\.entry\("(\w+)", (\w+)\)', of_block)}
    val_block = text[text.index('VALENCE = Map.ofEntries'):text.index('public static float valence')]
    valence = {f: float(v) for f, v in re.findall(r'Map\.entry\("(\w+)", (-?[\d.]+)f\)', val_block)}
    return mood, valence


MOOD_LABEL = dict(SAD='悲伤', ANGRY='生气', FEAR='惊吓', JOY='喜悦', BITTERSWEET='苦乐', NEUTRAL='平常')


def mood_of(face):
    mood, _ = mood_tables()
    return mood.get(face, 'NEUTRAL')


def tier_check():
    """FaceTier's three ranges, to confirm TIER_TICKS still mirrors the source."""
    text = (PKG/'entity/presentation/FaceTier.java').read_text(encoding='utf-8')
    found = {k: (int(a), int(b)) for k, a, b in re.findall(r'(SHORT|MEDIUM|LONG)\((\d+), (\d+)\)', text)}
    return found == TIER_TICKS


def labels():
    """face id -> (label, group, code, meaning text)."""
    out = {}
    for row in read(LIB/'provenance/standard-expressions.json')['entries']:
        out[row['id']] = dict(label=row['label'], code=row.get('code', ''))
    for face, preset in read(LIB/'expressions/index.json')['presets'].items():
        data = read(LIB/preset)
        row = out.setdefault(face, dict(label=data.get('label', face), code=''))
        row['group'] = data.get('group', '')
        row['meaning'] = (data.get('semantic_usage') or '') if isinstance(data.get('semantic_usage'), str) else \
            '；'.join(map(str, data.get('semantic_usage') or []))
    fl = face_library().get('labels', {})
    for face, label in fl.items():
        if isinstance(label, str):
            out.setdefault(face, dict(label=label, code=''))
    return out


def derived_notes():
    path = LIB/'expressions/derived/manifest.json'
    return read(path).get('recipe', {}) if path.is_file() else {}


def clip_faces():
    """Authored face spans of clips: [(source, clip, duration, loop, spans[[start, end, face]])]."""
    out = []
    recipe = read(LIB/'motions/variants/lore/recipe.json')['clips']

    def resolve(name, seen=()):
        row = recipe[name]
        if 'base' not in row or row['base'] in seen or row['base'] not in recipe:
            return row
        return {**resolve(row['base'], seen+(name,)), **{k: v for k, v in row.items() if k != 'base'}}
    for name in recipe:
        row = resolve(name)
        if row.get('faces'):
            out.append(('lore 片段', name, row['duration'], row.get('loop', False), [list(s) for s in row['faces']],
                        row.get('expression_yield')))
    toilet = read(LIB/'interactions/toilet-contact/recipe.json')['clips']
    for name, row in toilet.items():
        if row.get('faces'):
            out.append(('如厕接触', name, row['duration_ticks']/20, row.get('loop', False), [list(s) for s in row['faces']], None))
    for name, rows in read(LIB/'presentation/expressions.json').items():
        out.append(('演出表情叠加', name, clip_seconds(name), False,
                    [[r['from'], r['to'], r['expression']] for r in rows], None))
    pred = LIB/'subspecies/predator/assembled/remilia/animation-rig.json'
    if pred.is_file():
        for name, row in read(pred)['clips'].items():
            if name.startswith('predator_') and row.get('expression_spans'):
                out.append(('捕食种片段', name, row['duration'], row.get('loop', False),
                            [list(s) for s in row['expression_spans']], row.get('expression_yield')))
    return out


@lru_cache(None)
def tiers():
    return read(LIB/'motions/tiers.json')['clips']


def moment_rows():
    """One dict per presentation row with the real step lengths (clip length / tempo, as Moments.duration) and the tables mapping to it."""
    data = moments()
    maps = defaultdict(list)
    for table in ('behaviors', 'reactions', 'groups', 'conditions'):
        for key, row in data[table].items():
            maps[row].append((table, key))
    out = []
    for ident, row in data['moments'].items():
        steps, total = [], 0.0
        for step in row['steps']:
            length = clip_seconds(step['clip'])/step['tempo']
            steps.append(dict(clip=step['clip'], tempo=step['tempo'], intensity=step['intensity'], clip_seconds=clip_seconds(step['clip']),
                              seconds=length, faces=[list(f) for f in step['faces']], emote=step.get('emote', ''),
                              particle=step.get('particle', ''), sound=step.get('sound', ''), start=total,
                              clip_loop=clip_table().get(step['clip'], {}).get('loop', False),
                              tier=tiers().get(step['clip'], {}).get('tier', '')))
            total += length
        out.append(dict(id=ident, loop=row['loop'], steps=steps, seconds=total, maps=maps.get(ident, []),
                        face_condition=row.get('face_condition', ''), condition_face=row.get('condition_face', '')))
    return out


# ---- face usage ------------------------------------------------------------------------------------------------------------------

FACE_TABLE_FILES = ('entity/presentation/FaceMood.java', 'entity/presentation/FaceGate.java', 'mind/CourseFaces.java',
                    'social/HungerFace.java')


def java_literals(ids):
    """face id -> [(file, line, kind)]: every quoted face id outside the reaction calls, kind guessed from the line."""
    pattern = re.compile(r'"(' + '|'.join(sorted(map(re.escape, ids), key=len, reverse=True)) + r')"')
    call_lines = set()
    for s in reaction_sites(frozenset(ids)):
        call_lines.add((s['file'], s['line']))
    out = defaultdict(list)
    for path in java_files():
        for number, line in enumerate(blank_lines(path), 1):
            for face in set(pattern.findall(line)):
                if re.search(r'(showReaction|forceReaction|holdReaction|showAmbient|startReaction|struckReaction|beat)\w*\s*\(', line):
                    kind = '反应调用'
                elif re.search(r'->\s*"|return\s+[^;]*"|:\s*"', line) and not re.search(r'equals|Map\.entry', line):
                    kind = '提供者返回'
                elif re.search(r'equals|==|case\s+"|contains\(|Set\.of|startsWith', line):
                    kind = '比较/集合'
                elif re.search(r'Map\.entry|Map\.of|List\.of|new Row\(|Map\.ofEntries', line):
                    kind = '表格'
                else:
                    kind = '其他'
                out[face].append((rel(path), number, kind))
    return out


DATA_SKIP = {'face_library.json', 'moments.json', 'motion_corrections.json', 'placement_fit.json', 'viewer_catalog.json'}


def data_refs(ids):
    """face id -> [runtime data file]: faces named in the other presentation data (remains forms, toilet contact, hair wounds...)."""
    out = defaultdict(set)

    def walk(value, name):
        if isinstance(value, dict):
            for key, child in value.items():
                if key != 'expression_patches':
                    walk(child, name)
        elif isinstance(value, list):
            for child in value:
                walk(child, name)
        elif isinstance(value, str) and value in ids:
            out[value].add(name)
    for path in sorted((ASSETS/'yukkuri_presentation').glob('*.json')):
        if path.name not in DATA_SKIP:
            walk(read(path), path.name)
    return {k: sorted(v) for k, v in out.items()}


def dynamic_uses(ids):
    """Faces reached by a built name rather than a literal: `remains_<cause>` textures that RemainsAssets names from RemainsCause."""
    assets = java_text(PKG/'client/RemainsAssets.java')
    causes = set(re.findall(r'"(\w+)"', java_text(PKG/'body/RemainsCause.java')))
    built = 'remains_"' in assets
    return {f for f in ids if f.startswith('remains_') and (f'{f}.png' in assets or built and f[len('remains_'):] in causes)}


def face_usage(ids):
    """face id -> dict(moments=[row ids], clips=[(source, clip)], condition=[row], predator=[...], java=[(file, line, kind)])."""
    use = {f: dict(moments=[], clips=[], predator=[], java=java_literals(ids).get(f, [])) for f in ids}
    data = moments()
    for ident, row in data['moments'].items():
        faces = {face for step in row['steps'] for _, face in step['faces']}
        if row.get('condition_face'):
            faces.add(row['condition_face'])
        for face in faces:
            if face in use:
                use[face]['moments'].append(ident)
    for source, name, _, _, spans, _ in clip_faces():
        for span in spans:
            if span[2] in use:
                entry = (source, name)
                if entry not in use[span[2]]['clips']:
                    use[span[2]]['clips'].append(entry)
    refs = data_refs(ids)
    dynamic = dynamic_uses(ids)
    for face in use:
        use[face]['data'] = refs.get(face, [])
        use[face]['dynamic'] = face in dynamic
    for old, new in data['predator_faces'].items():
        for face in (old, new):
            if face in use and (old, new) not in use[face]['predator']:
                use[face]['predator'].append((old, new))
    return use


def face_index():
    """Every registry face with kind, label, group, thumbnail availability, models and usage."""
    reg = registry()
    ids = frozenset(reg)
    meta = labels()
    use = face_usage(ids)
    mood, valence = mood_tables()
    library = face_library()
    forms = {m: set(row['selectable']) for m, row in library['models'].items()}
    near = near_faces()
    rows = []
    for face, row in reg.items():
        info = meta.get(face, {})
        kind = row['kind']
        group = info.get('group') or {'derived': '派生表情', 'adult': '成年状态', 'corpse': '遗骸', 'domain': '专属'}.get(kind, '其他')
        frames = row.get('frame_ticks')
        models = sorted(m for m, sel in forms.items() if face in sel)
        rows.append(dict(
            id=face, kind=kind, kind_label=KIND_LABEL[kind], label=info.get('label', ''), code=info.get('code', ''), group=group,
            meaning=info.get('meaning', ''), mood=mood.get(face, 'NEUTRAL'), valence=valence.get(face), frame_ticks=frames,
            frame_of=row.get('frame_of'), open_mouth=bool(row.get('open_mouth')), reserved=row.get('reserved', ''),
            builder=row.get('builder', ''), restricted=row.get('models'), models=models, model_count=len(models),
            thumb=(LIB/f'expressions/thumbnails/{face}.png').is_file(), usage=use[face], near=near.get(face, [])))
    return rows


def near_faces():
    """face id -> other faces that read the same: identical eye/brow/mouth look, or the same brows and mouth with eyes within 0.1."""
    import check_face_fit as fit
    reg = registry()
    base = [f for f in reg if not reg[f].get('frame_of') and (LIB/f'expressions/presets/{f}.json').is_file()]
    parts = {}
    for f in base:
        preset = read(LIB/f'expressions/presets/{f}.json')
        names = ('face_brow_left', 'face_brow_right', 'face_mouth')
        parts[f] = (tuple(preset['parts'].get(n) for n in names), tuple(json.dumps(preset.get('geometry_offsets', {}).get(n), sort_keys=True) for n in names))
    out = defaultdict(list)
    for i, a in enumerate(base):
        for b in base[i+1:]:
            if fit.look(a) == fit.look(b):
                out[a].append((b, '完全相同')); out[b].append((a, '完全相同')); continue
            if parts[a] != parts[b]:
                continue
            shift, size = fit.anchor_shift(a, b)
            if shift <= .1 and size <= .1:
                out[a].append((b, '眉嘴相同眼位近')); out[b].append((a, '眉嘴相同眼位近'))
    return out
