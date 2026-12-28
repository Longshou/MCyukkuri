"""Approved face selection, shared by the ecology exporter and offline directory."""
import copy
import io
import json
import sys
from functools import lru_cache
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / 'standards/yukkuri-library'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
sys.path[:0] = [str(LIB), str(LIB/'body-standard'), str(LIB/'ecology/house-yukkuri')]
from character_appearance import apply_style, own_faces
import hair_swatches
from expression_geometry import geometry_fingerprint, offset_element, offset_vertices, preset_changes, profile_point
from mesh_geometry import vertices as mesh_vertices

def read(path):
    return json.loads(path.read_text(encoding='utf-8'))

def encoded(value):
    return (json.dumps(value, ensure_ascii=False, separators=(',', ':'))+'\n').encode()


@lru_cache(None)
def body_bake(model_id, library):
    root = library/'body-standard'
    config = read(root/'recipe.json')
    spec = config['sources'].get(model_id)
    if spec is None:
        return None
    source = library/spec['export']
    fingerprints = read(source/'expression-inputs.json')['presets']
    profile = read((root/config['body_source']).resolve())['body_profile']
    return config, spec, source, fingerprints, profile


@lru_cache(None)
def source_bbmodel(source, model_id):
    return read(source/(model_id+'.bbmodel'))


def rebake_patch(model, bake, index, delta):
    config, spec, source, _, profile = bake
    bb = source_bbmodel(source, model['id'])
    overall_scale = spec.get('overall_scale', 1)
    element = copy.deepcopy(bb['elements'][index])
    # The source BBModel is after overall sizing; the expression bake is before it.
    for key in ('from', 'to', 'origin'):
        if key in element:
            element[key] = [value/overall_scale for value in element[key]]
    for point in element.get('vertices', {}).values():
        point[:] = [value/overall_scale for value in point]
    patched = offset_element(element, delta, config['face_scale'],
                             lambda y: -profile_point(profile, y)[2]-config['face_clearance'])
    values = mesh_vertices(patched, bb['resolution']['width'])
    # Shipped patches stay in bake space; the runtime exporter divides by overall_scale itself.
    for index in range(0, len(values), 8):
        values[index:index+3] = [round(value, 7) for value in values[index:index+3]]
    return values


def preset_bake_changed(model_id, preset, library=LIB):
    bake = body_bake(model_id, library)
    if bake is None:
        bake = body_bake('reimu', library)
    recorded = bake[3].get(preset['id']) if bake is not None else None
    return recorded is not None and recorded != geometry_fingerprint(preset)


def face_boxes(model, size):
    """Atlas cell of each face part."""
    boxes = {}
    for p in model['parts']:
        if not p['name'].startswith('face_'):
            continue
        v = model['vertices'][p['start']*8:(p['start']+p['count'])*8]
        # Front-facing triangles carry the expression; side UVs can point at a palette texel.
        front = [v[k:k+8] for k in range(0,len(v),8) if v[k+7] < -.5]
        boxes[p['name']] = tuple(round(f([v[c] for v in front])*size) for c,f in [(3,min),(4,min),(3,max),(4,max)])
    return boxes


def compose_preset(model, preset, neutral_source, common, with_texture=True, library=LIB):
    """Compose one preset for a model; also used for draft previews."""
    assert any(p['name'].startswith('face_') for p in model['parts']), model['id']+' needs an explicit face_fallback row'
    atlas = None
    if with_texture:
        size = Image.open(neutral_source).width
        atlas = Image.open(neutral_source).convert('RGBA')
        assert atlas.size == (size,size)
        for name, box in face_boxes(model, size).items():
            im = Image.open(library/preset['parts'][name]).convert('RGBA')
            atlas.paste(im.resize((box[2]-box[0],box[3]-box[1]),Image.Resampling.NEAREST),box[:2])
        atlas = apply_style(model['id'], atlas)
    changes = preset_changes(preset)
    baked = {entry['index']: entry['vertices'] for entry in model.get('expression_patches', {}).get(preset['id'], [])}
    bake = body_bake(model['id'], library)
    changed_bake = preset_bake_changed(model['id'], preset, library)
    entries = []
    for i,p in enumerate(model['parts']):
        if p['name'] not in changes:
            continue
        if changed_bake and bake is not None:
            entries.append(dict(index=i,vertices=rebake_patch(model, bake, i, changes[p['name']])))
            continue
        if not changed_bake and i in baked:
            # An unchanged bake, or a patch retained by the normal exporter, is authoritative.
            entries.append(dict(index=i,vertices=baked[i].copy()))
            continue
        delta = changes[p['name']]
        v = model['vertices'][p['start']*8:(p['start']+p['count'])*8].copy()
        src = common[p['name']]
        ratio = [(max(v[c::8])-min(v[c::8]))/(src['to'][c]-src['from'][c]) for c in range(2)]
        entries.append(dict(index=i,vertices=offset_vertices(v, delta, ratio)))
    return atlas, entries


def outputs(bases=False):
    """Every runtime face file; bases=True gives only the textures of models composed here, which the forms derived
    from them (texture_source) need before they can be rebuilt for a new face."""
    index = read(LIB/'expressions/index.json')
    approved = read(LIB/index['standard_set'])['entries']
    selection = read(LIB/'expressions/runtime.json')
    faces = {r['id']: read(LIB/r['preset']) for r in approved}
    registry = read(LIB/'expressions/registry.json')['faces']
    files = {}
    models = {}
    common = {e['name']: e for e in read(LIB/'components/common/face.json')['elements']}
    for ident, row in selection['models'].items():
        if bases and 'texture_source' in row:
            continue
        model = read(ROOT/row['model'])
        for name, source in row['retained_textures'].items():
            data = (ROOT/source).read_bytes()
            files[ASSETS/'textures/entity'/ident/(name+'.png')] = data if name.startswith(hair_swatches.GRADED) else hair_swatches.stamped(ident, data)
        patches = {}
        # A face drawn for some forms only (registry `models`) stays off every other one.
        own = {name: preset for name, preset in faces.items() if ident in registry[name].get('models', [ident])}
        selectable = sorted(set(own)|set(row['existing_textures'])|set(row['legacy_faces']))
        if drawn := own_faces(ident):
            # A form with a few faces of its own: every id wears one of them, on the eyes' one place (no general patch moves them).
            rest = Image.open(drawn.rest).convert('RGBA')
            living = {name for name in selectable if not name.startswith(hair_swatches.GRADED)}
            assert {name for name in living if name.removesuffix('_b') == name or name[:-2] not in living} == set(drawn.WEARS), \
                f'{ident}: {row["own_faces"]} must give every face id a key: {sorted(living ^ set(drawn.WEARS))}'
            atlases = {}
            for key in drawn.FRAMES:
                buf = io.BytesIO(); hair_swatches.stamp(ident, drawn.paint(rest, face_boxes(model, rest.width), key)).save(buf, format='PNG')
                atlases[key] = buf.getvalue()
            for name in sorted(living):
                files[ASSETS/'textures/entity'/ident/(name+'.png')] = atlases[drawn.key_of(name)]
            models[ident] = dict(bone_names=[b['name'] for b in model['bones']],clips={},
                                expression_patches={name: [] for name in model.get('expression_patches', {})},selectable=selectable)
            continue
        for name, preset in own.items():
            assert preset['status'] == 'accepted', name
            composed = None
            if 'texture_source' in row:
                files[ASSETS/'textures/entity'/ident/(name+'.png')] = hair_swatches.stamped(ident, (ROOT/row['texture_source']/(name+'.png')).read_bytes())
            elif name not in row['existing_textures']:
                if name == 'angry' and 'angry_source' in row:
                    # Keep the form's own eyes, brows and cheeks around the shared open scowl.
                    atlas = Image.open(ROOT/row['angry_source']).convert('RGBA')
                    mouth = Image.open(LIB/preset['parts']['face_mouth'])
                    atlas.paste(mouth.resize((28,24), Image.Resampling.NEAREST), (0,0))
                else:
                    composed = compose_preset(model, preset, ROOT/row['neutral_source'], common)
                    atlas = composed[0]
                buf = io.BytesIO(); hair_swatches.stamp(ident, atlas).save(buf,format='PNG')
                files[ASSETS/'textures/entity'/ident/(name+'.png')] = buf.getvalue()
            in_model = name in model.get('expression_patches', {})
            changed = in_model and preset_bake_changed(ident, preset)
            if in_model and not changed:
                continue
            if composed is None:
                composed = compose_preset(model, preset, ROOT/row['neutral_source'], common, with_texture=False)
            if changed or composed[1]:
                patches[name] = composed[1]
        models[ident] = dict(bone_names=[b['name'] for b in model['bones']],clips={},
                            expression_patches=patches,
                            selectable=selectable)
    if bases:
        return files
    animations = {a: dict(frames=[a, a+'_b'], frame_ticks=row['frame_ticks']) for a, row in registry.items() if 'frame_ticks' in row}
    for face, animation in animations.items():
        if registry[face].get('hold_last'):
            animation['hold_last'] = True
    # One duration (ticks) per frame; the client cycles them in order. Frames are approved faces or derived faces
    # selectable on every model.
    shared = set.intersection(*(set(m['selectable']) for m in models.values()))
    assert all(a == b['frames'][0] and set(b['frames']) <= shared and len(b['frame_ticks']) == len(b['frames']) >= 2
               and all(t > 0 for t in b['frame_ticks']) for a,b in animations.items())
    files[ASSETS/'yukkuri_presentation/face_library.json'] = encoded(dict(format=1,faces=list(faces),animations=animations,open_mouth=[a for a, row in registry.items() if row.get('open_mouth')],
        marks={a: mark for a, row in registry.items() if (mark := registry[row.get('frame_of', a)].get('mark'))},models=models,labels={n:[p['group'],p['label']] for n,p in faces.items()},face_fallback=selection['face_fallback']))
    ledger = read(ROOT/'art/runtime-sources.json')
    ledger['face_library'] = dict(selection='standards/yukkuri-library/expressions/runtime.json',
        exporter='scripts/export_ecology_expressions.py', helper='scripts/runtime_face_library.py',
        approval='standards/yukkuri-library/provenance/standard-expressions.json',
        runtime=[p.relative_to(ROOT).as_posix() for p in files])
    files[ROOT/'art/runtime-sources.json'] = (json.dumps(ledger,ensure_ascii=False,indent=2)+'\n').encode()
    return files
