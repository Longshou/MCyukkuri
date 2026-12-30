"""Build the adult Nitori study without registering a live species."""
import base64
from pathlib import Path
import sys
import uuid

from PIL import Image

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
OUT = HERE / 'output'
sys.path[:0] = [str(LIB / 'body-standard'), str(LIB / 'presentation/placement-fit/styles'),
                str(LIB / 'tools')]
import build as standard
import face_palette
import kit
import shape

DONOR = LIB / 'assembled/alice'
HAT = ('hat_', 'brim_')


def uid(key):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, 'mcyukkuri/drafts/nitori/' + key))


def surface(name, faces):
    points, indices, uvs = {}, [], []
    for tri in faces:
        indices.append([points.setdefault(tuple(round(v, 6) for v in p[:3]), len(points)) for p in tri])
        uvs.append([[round(v*256, 5) for v in p[3:5]] for p in tri])
    e = standard.mesh(name, list(points), indices, uvs)
    if name.startswith(HAT):
        e['bone'] = 'nitori_cap'
    elif name.startswith('bang_'):
        e['bone'] = 'bangs'
    elif name.startswith(('hair_bunch_', 'hair_tie_')):
        e['bone'] = 'bunch_left' if 'left' in name else 'bunch_right'
    else:
        e['bone'] = 'hair'
    return e


def atlas(face, strip):
    # Reuse the library's open-eye masks, highlights, shading and brow slots.
    image = Image.open(DONOR / 'textures' / (face+'.png')).convert('RGBA')
    image.paste(strip, (0, 192))
    colours = {(15, 40, 238, 255): (28, 89, 154, 255), (83, 106, 255, 255): (49, 174, 212, 255),
               (141, 141, 255, 255): (101, 211, 237, 255),
               face_palette.SPECIES_BROWS['alice']['calm']: (47, 103, 153, 255),
               face_palette.SPECIES_BROWS['alice']['strong']: (29, 64, 103, 255)}
    for y in range(12):
        for x in range(58, 119):
            px = image.getpixel((x, y))
            if px in colours:
                image.putpixel((x, y), colours[px])
    return image


def build():
    OUT.mkdir(exist_ok=True)
    bb = standard.read(DONOR / 'alice.bbmodel')
    base = standard.read(DONOR / 'runtime.model.json')
    rig = standard.read(LIB / 'body-standard/rigs/alice.json')
    # The standard body, curved face and hidden anatomy have identical part order
    # across the component, rig and expression patches. Stop before donor hair.
    body = standard.read(LIB / 'body-standard/components/alice.json')['elements']
    elements = [e for e in body if e['name'].startswith(('rounded_', 'face_', 'mamu_', 'peni_'))]
    model = {k: base[k] for k in ('format', 'units_per_block', 'house', 'texture_size',
                                   'bones', 'clips', 'expression_patches')}
    model.update(id='nitori', body_profile='rounded_standard_v1', form_scale=1,
                 parts=base['parts'][:len(elements)])
    count = sum(p['count'] for p in model['parts'])
    model.update(vertices=base['vertices'][:8*count], weights=base['weights'][:count])
    bones = {b['name']: i for i, b in enumerate(rig['bones'])}
    cap = bones.pop('alice_headband')
    bones['nitori_cap'] = cap
    for tree in (rig, model):
        tree['bones'][cap].update(name='nitori_cap', pivot=[0, 9.66, .17])
    # Both ties ride the head at their own height. The bunch under each is
    # a single short hanging piece, independent of the cap and of the cheek.
    root = min((b for b in rig['bones'] if b['name'].startswith('soft_head_slice_')),
               key=lambda b: abs(b['pivot'][1]-7.84))['name']
    for side, x in (('left', -7.22), ('right', 7.22)):
        name = 'bunch_'+side
        bones[name] = len(rig['bones'])
        rig['bones'].append(dict(name=name, parent=root, pivot=[x, 7.84, .71]))
        model['bones'].append(dict(name=name, parent=bones[root], pivot=[x, 7.84, .71]))

    h = kit.Hair('nitori', shape, model, {})
    shape.hair(h)
    shape.cap(h)
    for name, faces in h.parts.items():
        element = surface(name, faces)
        elements.append(element)
        vv = standard.vertices(element, 256)
        model['parts'].append(dict(name=name, start=len(model['weights']), count=len(vv)//8, anatomy=''))
        model['vertices'].extend(round(v, 7) for v in vv)
        joint = bones[element['bone']]
        for y in vv[1::8]:
            model['weights'].append([joint, joint, 0] if element['bone'].startswith(('nitori_cap', 'bunch_'))
                                    else standard.continuous_binding(y, bones))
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
    for face in ('neutral', 'closed_smile', 'angry'):
        atlas(face, h.strip).save(OUT / ('nitori.png' if face == 'neutral' else face+'.png'))
    tex = bb['textures'][0]
    tex.update(name='nitori.png', path='nitori.png', uuid=uid('atlas'),
               source='data:image/png;base64,'+base64.b64encode((OUT/'nitori.png').read_bytes()).decode())
    bb.update(name='Nitori', elements=elements, animations=[], outliner=[nodes['world_motion']])
    for name, data in [('nitori.bbmodel', bb), ('animation-rig.json', rig), ('runtime.model.json', model)]:
        standard.save(OUT/name, data)
    print(OUT/'nitori.bbmodel')


if __name__ == '__main__':
    build()
