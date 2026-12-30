"""Build the draft side locks into asset roots of their own, .local/tmp/reimu-locks/<today|A|B|C>: the renderer inputs of this
checkout with only Reimu's placement fit and face atlases exchanged. The game model is not touched."""
import json
import os
from pathlib import Path
import runpy
import shutil
import sys

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path[:0] = [str(HERE), str(ROOT/'scripts')]
import locks

ASSETS = Path('src/main/resources/assets/mcyukkuri')
OUT = ROOT/'.local/tmp/reimu-locks'
CHAINS = runpy.run_path(str(ROOT/'standards/yukkuri-library/body-standard/features/hair-chains/author.py'))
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


def bindings(model):
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    slices = sorted((b['pivot'][1], i) for i, b in enumerate(model['bones']) if b['name'].startswith('soft_head_slice_'))

    def bind(part, side, y):
        a, b, q = CHAINS['binding'](MODEL, part, f'hand_{side}', y, names)
        return a, b, round(q, 6)

    def follow(y):    # as styles/build.py binds the head's hair
        i = max(0, min(len(slices)-2, sum(height <= y for height, _ in slices)-1))
        (low, a), (high, b) = slices[i:i+2]
        return a, b, round(max(0, min(1, (y-low)/(high-low))), 6)
    return bind, follow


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


def fitted(design, fit, model, sheet):
    parts = locks.build(design, *bindings(model), sheet)
    return dict(fit, parts=[mesh(e, parts[e['name']], e['name'].startswith('forehead_root')) if e['name'] in parts else e
                            for e in fit['parts']])


def root(design, fits, corrections):
    out = OUT/design
    shutil.rmtree(out, ignore_errors=True)
    presentation = ROOT/ASSETS/'yukkuri_presentation'
    for path in presentation.rglob('*'):
        if path.is_file() and path.name not in ('placement_fit.json', 'motion_corrections.json'):
            link(path, out/ASSETS/'yukkuri_presentation'/path.relative_to(presentation))
    link(ROOT/ASSETS/f'yukkuri/{MODEL}.json', out/ASSETS/f'yukkuri/{MODEL}.json')
    link(ROOT/'standards/yukkuri-library/runtime/render.js', out/'standards/yukkuri-library/runtime/render.js')
    model, fit = read(ROOT/ASSETS/f'yukkuri/{MODEL}.json'), fits['models'][MODEL]
    sheet = Image.new('RGBA', (256, 64))
    if design != 'today':
        fit = fitted(design, fit, model, sheet)
    write(out/ASSETS/'yukkuri_presentation/placement_fit.json', dict(fits, models={MODEL: fit}))
    write(out/ASSETS/'yukkuri_presentation/motion_corrections.json', corrections)
    atlases = out/ASSETS/'textures/entity'/MODEL
    atlases.mkdir(parents=True)
    for path in (ROOT/ASSETS/'textures/entity'/MODEL).glob('*.png'):
        if design == 'today':
            link(path, atlases/path.name)
        else:
            atlas = Image.open(path).convert('RGBA')
            atlas.paste(sheet, (0, 192), sheet)
            atlas.save(atlases/path.name, compress_level=1)
    return sum(len(e['indices']) for e in fit['parts'] if e['name'].startswith(locks.REPLACED))//3


def main():
    fits = read(ROOT/ASSETS/'yukkuri_presentation/placement_fit.json')
    corrections = read(ROOT/ASSETS/'yukkuri_presentation/motion_corrections.json')
    corrections = dict(corrections, models={MODEL: corrections['models'][MODEL]})
    for design in sys.argv[1:] or ['today', *locks.DESIGNS]:
        print(design, root(design, fits, corrections), 'triangles in both locks,', len(locks.DESIGNS.get(design, ())), 'cubes a side')


if __name__ == '__main__':
    main()
