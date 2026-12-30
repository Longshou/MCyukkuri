"""Build the draft side locks into asset roots of their own, .local/tmp/reimu-locks/<today|new>: the renderer inputs of this checkout
with only Reimu's model (nine fine joints more on each side), placement fit and face atlases exchanged. The game model is not touched.

The root "gate" is the draft among all other forms, for the unit tests that read them (gate.py).
"""
import hashlib
import json
import os
from pathlib import Path
import shutil
import sys

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path[:0] = [str(HERE), str(ROOT/'scripts')]
import locks

ASSETS = Path('src/main/resources/assets/mcyukkuri')
OUT = ROOT/'.local/tmp/reimu-locks'
MODEL = 'reimu'


def read(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def write(path, value):
    path.unlink(missing_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')


def link(source, target):
    """The unchanged inputs are the same files."""
    target.parent.mkdir(parents=True, exist_ok=True)
    target.unlink(missing_ok=True)
    os.link(source, target)


def joints(model):
    """The model with the fine joints after its other bones; the hand bone and its joints by side."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    bones, chains = list(model['bones']), {}
    for s, side in ((-1, 'left'), (1, 'right')):
        chain = chains[side] = [names[f'hand_{side}']]
        for k, (y, x, z, _) in enumerate(locks.JOINTS, 1):
            bones.append(dict(name=f'hand_{side}_strand_{k}', parent=chain[-1], pivot=[s*x, y, z]))
            chain.append(len(bones)-1)
    return dict(model, bones=bones), chains


def follow(model):
    """The weights styles/build.py gives the head's own hair, by height."""
    slices = sorted((b['pivot'][1], i) for i, b in enumerate(model['bones']) if b['name'].startswith('soft_head_slice_'))

    def weight(y):
        i = max(0, min(len(slices)-2, sum(height <= y for height, _ in slices)-1))
        (low, a), (high, b) = slices[i:i+2]
        return a, b, round(max(0, min(1, (y-low)/(high-low))), 6)
    return weight


def mesh(entry, triangles, keep):
    """The entry with these triangles in place of its own, or after them."""
    vertices, weights = (list(entry['vertices']), list(entry['weights'])) if keep else ([], [])
    indices = list(entry['indices']) if keep else []
    seen = {}
    for triangle in triangles:
        for row in triangle:
            if row not in seen:
                seen[row] = len(vertices)//5
                vertices.extend(row[:5])
                weights.extend(row[5:])
            indices.append(seen[row])
    return dict(entry, inplace=False, vertices=vertices, weights=weights, indices=indices)


def tube(entry, chains):
    """The paper tube on its own joint, between the heights the design gives it."""
    bone = chains['left' if entry['name'].endswith('-1') else 'right'][1+next(k for k, j in enumerate(locks.JOINTS) if j[0] < locks.TUBE[1]+.3)]
    v = list(entry['vertices'])
    low, high = 1.73, 4.0
    v[1::5] = [round(locks.TUBE[0]+(y-low)*(locks.TUBE[1]-locks.TUBE[0])/(high-low), 5) for y in v[1::5]]
    return dict(entry, vertices=v, weights=[bone, bone, 0]*(len(v)//5))


def drafted(model, fit, sheet):
    model, chains = joints(model)
    parts = locks.build(chains, follow(model), sheet)
    entries = [mesh(e, parts[e['name']], e['name'].startswith('forehead_root')) if e['name'] in parts
               else tube(e, chains) if e['name'].startswith('cuff_') else e for e in fit['parts']]
    return model, dict(fit, parts=entries)


def build(design, out):
    presentation = ROOT/ASSETS/'yukkuri_presentation'
    source = ROOT/ASSETS/f'yukkuri/{MODEL}.json'
    shutil.rmtree(out, ignore_errors=True)
    for path in [*presentation.rglob('*'), *((ROOT/ASSETS).rglob('*.json') if design == 'gate' else [source])]:
        if path.is_file():
            link(path, out/path.relative_to(ROOT))
    link(ROOT/ASSETS/'textures/entity/belly.png', out/ASSETS/'textures/entity/belly.png')
    link(ROOT/'standards/yukkuri-library/runtime/render.js', out/'standards/yukkuri-library/runtime/render.js')
    atlases = sorted((ROOT/ASSETS/'textures/entity'/MODEL).glob('*.png'))
    if design == 'today':
        for path in atlases:
            link(path, out/ASSETS/'textures/entity'/MODEL/path.name)
        return
    fits = read(presentation/'placement_fit.json')
    sheet = Image.new('RGBA', (256, 64))
    model, fit = drafted(read(source), fits['models'][MODEL], sheet)
    target = out/ASSETS/f'yukkuri/{MODEL}.json'
    write(target, model)
    fit['base_sha256'] = hashlib.sha256(target.read_bytes()).hexdigest()
    keep = (lambda layers, value: dict(layers, models=dict(layers['models'], **{MODEL: value}))) if design == 'gate' else \
        (lambda layers, value: dict(layers, models={MODEL: value}))
    write(out/ASSETS/'yukkuri_presentation/placement_fit.json', keep(fits, fit))
    names = [b['name'] for b in model['bones']]
    for name in ('motion_corrections', 'house_ecology', 'toilet_contact', 'face_library'):    # the layers that fit one skeleton
        layers = read(presentation/f'{name}.json')
        if 'bone_names' in layers['models'].get(MODEL, {}):
            write(out/ASSETS/f'yukkuri_presentation/{name}.json', keep(layers, dict(layers['models'][MODEL], bone_names=names)))
    textures = out/ASSETS/'textures/entity'/MODEL
    textures.mkdir(parents=True, exist_ok=True)
    for path in atlases:
        atlas = Image.open(path).convert('RGBA')
        atlas.paste(sheet, (0, 192), sheet)
        atlas.save(textures/path.name, compress_level=1)
    print(sum(len(e['indices']) for e in fit['parts'] if e['name'].startswith(locks.REPLACED))//3, 'triangles in both locks,',
          len(list(locks.strands())), 'strands a side,', len(locks.JOINTS)+1, 'bones a side')


if __name__ == '__main__':
    for name in sys.argv[1:] or ('today', 'new'):
        build(name, OUT/name)
