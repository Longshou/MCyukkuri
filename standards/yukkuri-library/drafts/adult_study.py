"""Assemble fitted headwear and hair on the library's standard adult body and expression slots."""
import base64
from pathlib import Path
import sys
import uuid

from PIL import Image

LIB = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(LIB / 'body-standard'), str(LIB / 'presentation/placement-fit/styles'),
                str(LIB / 'tools')]
import build as standard
import face_palette
import kit

DONOR = LIB / 'assembled/alice'
HAT = ('hat_', 'brim_')


def surface(name, faces, cap_name):
    points, indices, uvs = {}, [], []
    for tri in faces:
        indices.append([points.setdefault(tuple(round(v, 6) for v in p[:3]), len(points)) for p in tri])
        uvs.append([[round(v*256, 5) for v in p[3:5]] for p in tri])
    e = standard.mesh(name, list(points), indices, uvs)
    if name.startswith(HAT):
        e['bone'] = cap_name
    elif name.startswith('bang_'):
        e['bone'] = 'bangs'
    elif name.startswith(('hair_bunch_', 'hair_tie_')):
        e['bone'] = 'bunch_left' if 'left' in name else 'bunch_right'
    else:
        e['bone'] = 'hair'
    return e


def atlas(face, strip, ink):
    # Reuse the library's open-eye masks, highlights, shading and brow slots.
    image = Image.open(DONOR / 'textures' / (face+'.png')).convert('RGBA')
    image.paste(strip, (0, 192))
    sources = [(15, 40, 238, 255), (83, 106, 255, 255), (141, 141, 255, 255),
               face_palette.SPECIES_BROWS['alice']['calm'], face_palette.SPECIES_BROWS['alice']['strong']]
    colours = {src: tuple(bytes.fromhex(rgb))+(255,) for src, rgb in zip(sources, ink, strict=True)}
    for x0, y0, x1, y1 in ((58, 0, 88, 12), *face_palette.BROW_BOXES):
        for y in range(y0, y1):
            for x in range(x0, x1):
                px = image.getpixel((x, y))
                if px in colours:
                    image.putpixel((x, y), colours[px])
    return image


def shade_eyes(image, rows, colours):
    """Mirror the lid accents only, keeping the original catchlights on the lit side."""
    palette = {key: tuple(bytes.fromhex(rgb))+(255,) for key, rgb in colours.items()}
    overlay = face_palette.draw_grid(rows, palette)
    assert overlay.size == face_palette.SLOT_SIZES['face_eye_left']
    for x, tile in zip((58, 73), face_palette.mirror_pair(overlay)):
        image.paste(tile, (x, 0), tile)


def build(out, ident, shape, *, style_face=True):
    def uid(key):
        return str(uuid.uuid5(uuid.NAMESPACE_URL, 'mcyukkuri/drafts/'+ident+'/'+key))

    cap_name = ident+'_cap'
    out.mkdir(parents=True, exist_ok=True)
    bb = standard.read(DONOR / 'alice.bbmodel')
    base = standard.read(DONOR / 'runtime.model.json')
    rig = standard.read(LIB / 'body-standard/rigs/alice.json')
    # The standard body, curved face and hidden anatomy have identical part order
    # across the component, rig and expression patches. Stop before donor hair.
    body = standard.read(LIB / 'body-standard/components/alice.json')['elements']
    elements = [e for e in body if e['name'].startswith(('rounded_', 'face_', 'mamu_', 'peni_'))]
    model = {k: base[k] for k in ('format', 'units_per_block', 'house', 'texture_size',
                                   'bones', 'clips', 'expression_patches')}
    model.update(id=ident, body_profile='rounded_standard_v1', form_scale=1,
                 parts=base['parts'][:len(elements)])
    count = sum(p['count'] for p in model['parts'])
    model.update(vertices=base['vertices'][:8*count], weights=base['weights'][:count])
    bones = {b['name']: i for i, b in enumerate(rig['bones'])}
    cap = bones.pop('alice_headband')
    bones[cap_name] = cap
    for tree in (rig, model):
        tree['bones'][cap].update(name=cap_name, pivot=shape.CAP_PIVOT)
    for name, pivot in shape.LOCK_PIVOTS.items():
        root = min((b for b in rig['bones'] if b['name'].startswith('soft_head_slice_')),
                   key=lambda b: abs(b['pivot'][1]-pivot[1]))['name']
        root = getattr(shape, 'PARENTS', {}).get(name, root)
        bones[name] = len(rig['bones'])
        rig['bones'].append(dict(name=name, parent=root, pivot=pivot))
        model['bones'].append(dict(name=name, parent=bones[root], pivot=pivot))

    h = kit.Hair(ident, shape, model, {})
    shape.hair(h)
    shape.cap(h)
    for name, faces in h.parts.items():
        element = surface(name, faces, cap_name)
        if name in shape.LOCK_PIVOTS:
            element['bone'] = name
        elements.append(element)
        vv = standard.vertices(element, 256)
        model['parts'].append(dict(name=name, start=len(model['weights']), count=len(vv)//8, anatomy=''))
        model['vertices'].extend(round(v, 7) for v in vv)
        # kit's weighted rows carry (bone A, bone B, blend) after XYZ and UV.
        if len(faces[0][0]) == 8:
            model['weights'].extend(p[5:] for tri in faces for p in tri)
        elif element['bone'] == cap_name or element['bone'] in shape.LOCK_PIVOTS:
            joint = bones[element['bone']]
            model['weights'].extend([[joint, joint, 0]] * (len(vv)//8))
        else:
            model['weights'].extend(standard.continuous_binding(y, bones) for y in vv[1::8])
    rig.update(groups=[e['bone'] for e in elements], vertex_weights=model['weights'],
               element_vertex_counts=[p['count'] for p in model['parts']])
    nodes = {b['name']: dict(name=b['name'], uuid=uid('bone/'+b['name']), origin=b['pivot'], children=[])
             for b in rig['bones']}
    for e in elements:
        e['uuid'] = uid(e['name'])
        if e['bone'].startswith('anatomy_'):
            e['visibility'] = False
        nodes[e['bone']]['children'].append(e['uuid'])
    for b in rig['bones']:
        if b['parent']:
            nodes[b['parent']]['children'].append(nodes[b['name']])
    for face in shape.FACES:
        image = atlas(face, h.strip, shape.FACE_INK)
        if style_face and hasattr(shape, 'finish_atlas'):
            shape.finish_atlas(face, image)
        image.save(out / ((ident if face == 'neutral' else face)+'.png'))
    png = out / (ident+'.png')
    tex = bb['textures'][0]
    tex.update(name=png.name, path=png.name, uuid=uid('atlas'),
               source='data:image/png;base64,'+base64.b64encode(png.read_bytes()).decode())
    bb.update(name=ident.replace('_', ' ').title(), elements=elements, animations=[], outliner=[nodes['world_motion']])
    for name, data in [(ident+'.bbmodel', bb), ('animation-rig.json', rig), ('runtime.model.json', model)]:
        standard.save(out/name, data)
    print(out/(ident+'.bbmodel'))
