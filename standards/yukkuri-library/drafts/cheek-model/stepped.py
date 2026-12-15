"""Stepped puff study. Run the standard video comparison with draft cheeks on the right."""
from contextlib import contextmanager
import json
from pathlib import Path
import shutil
import sys
import tempfile
from unittest.mock import patch

import numpy as np

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path[:0] = [str(ROOT / 'scripts'), str(LIB / 'drafts/block-props')]
import kit
import preview

MODELS = ('reimu', 'marisa')
PRESENTATION = preview.ASSETS / 'yukkuri_presentation'


def cheek():
    """One stepped volume, with a broad seat in the jaw and a short outer lip ahead of the hair."""
    block = kit.Block('cheek')
    shape = block.part('cheek')
    skin = kit.Clear()  # Only the merged exterior mesh is needed. UVs come from the head.
    # Recess the inner edge beside the mouth. The top step is outboard of
    # the tear pool when the eyes turn sideways at the end of puff_teary.
    shape.box((-3, -3, -2), (3, 2, 5), skin)
    shape.box((-4, -2, -1), (4, 2, 5), skin)
    shape.box((-3, -2, -2), (5, 2, 1), skin)
    shape.box((-1, 2, 0), (3, 3, 5), skin)
    # Reimu's cuff swings inward during the pressure dip in puff_teary.
    shape.box((5, -1, -1), (6, 1, 0), skin)
    return np.array(block.mesh()['vertices']).reshape(-1, 3, 8)


def surface(model):
    """Same puff_surface, puff_offsets and pressure interpolation as contact-safe/author.py."""
    assert model['id'] in MODELS
    vertices = np.array(model['vertices']).reshape(-1, 8)
    body = model['parts'][0]
    skin = vertices[body['start']:body['start'] + body['count']]
    uv = skin[0, 3:5] + .5 / model['texture_size']
    rows = [np.column_stack((skin, np.zeros_like(skin[:, :3])))]
    cards = []
    mesh = cheek()
    for sign, slot in ((-1, 'right'), (1, 'left')):
        # Reflection reverses the winding. Both forms share a 12.8-unit head.
        side = np.array([sign, 1, 1])
        plane = mesh[:, ::sign].reshape(-1, 8)
        grid = plane[:, :3]
        full = ([4.20, 1.55, -5.42] + grid * [.44, .4, .43]) * side
        normal = plane[:, 5:] * side
        # The rest copy fits just under the skin. The same envelope inflates
        # the whole silhouette and brings the existing blush to its front.
        rest = ([4.08, 2.575, -4.58] + grid * [.16, .19, .09]) * side
        rows.append(np.column_stack((rest, np.tile(uv, (len(rest), 1)), normal, full-rest)))
        index = next(i for i, p in enumerate(model['parts']) if p['name'] == 'face_blush_' + slot)
        part = model['parts'][index]
        card = vertices[part['start']:part['start'] + part['count'], :3]
        move = np.tile([.16*sign, -.94, 0.], (len(card), 1))
        move[:, 2] = full[:, 2].min() - .05 - card[:, 2]
        cards.append(dict(part_index=index, offsets=move.round(7).ravel().tolist()))
    corners, indices = np.unique(np.vstack(rows).round(7), axis=0, return_inverse=True)
    root = next(i for i, b in enumerate(model['bones']) if b['name'] == 'root')
    body = dict(part_index=0, bone=root, vertices=corners[:, :8].ravel().tolist(),
                indices=indices.ravel().tolist(), offsets=corners[:, 8:].ravel().tolist())
    return dict(puff_surface=body, puff_offsets=cards)


@contextmanager
def draft():
    """Give only the after renderer a private copy of its presentation inputs."""
    tmp = ROOT / '.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)
    write = preview.write_json

    def job(path, data):
        if path.name == 'job.json' and data['root'] == str(ROOT):
            data = dict(data, root=str(work))
        write(path, data)

    with tempfile.TemporaryDirectory(dir=tmp) as folder:
        work = Path(folder)
        target = work / PRESENTATION.relative_to(ROOT)
        target.mkdir(parents=True)
        for src in (LIB / 'runtime/render.js', PRESENTATION / 'face_library.json',
                    PRESENTATION / 'placement_fit.json', PRESENTATION / 'living.json',
                    PRESENTATION / 'house_ecology.json', PRESENTATION / 'toilet_contact.json'):
            dst = work / src.relative_to(ROOT)
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dst)
        name = 'motion_corrections.json'
        active = preview.read(PRESENTATION / name)['models']
        models = {}
        for ident in MODELS:
            model = preview.read(preview.ASSETS / 'yukkuri' / f'{ident}.json')
            models[ident] = {**active[ident], **surface(model)}
        (target / name).write_text(json.dumps(dict(models=models), separators=(',', ':')), encoding='utf-8')
        with patch.object(preview, 'write_json', job):
            yield


def main():
    args = ['scripts/preview.py', 'video', 'cheek-stepped', '--model', *MODELS,
            '--title', '方块鼓腮 · 灵梦与魔理沙（全身和近景）',
            '--before-rev', 'origin/main', '--view', '0', '4', '--view', '44', '4',
            '--clip', 'puff', 'puff@puff_open', 'puff_teary', '--fps', '20',
            '--decision', '两颊是否读成和方块身体协调的鼓起（不是光滑圆球、不是蚊子包、不是多面体）？',
            *sys.argv[1:]]
    with draft():
        sys.argv = [*args, '--size', '320', '300', '--no-inbox']
        if preview.main():
            return 1
        sys.argv = [*args, '--size', '480', '348', '--camera', '0', '4.8', '-2.6', '7.4', '--append']
        return preview.main()


if __name__ == '__main__':
    sys.exit(main())
