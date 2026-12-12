"""Isolated bow and felt study. All generated files stay in the current worktree's .local."""
from pathlib import Path
import base64
import json
import shutil
import sys
from unittest.mock import patch

from PIL import Image
from millinery import accessories

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
import preview

TOPIC = 'bonnet-study'
OUT = ROOT / '.local/previews' / TOPIC
STAGE = ROOT / '.local/tmp' / TOPIC
ASSETS = Path('src/main/resources/assets/mcyukkuri')
MODELS = ('reimu', 'marisa')


def customize(species, fit, source, textures):
    model = preview.read(source)
    bb = preview.read(LIB / f'assembled/{species}/{species}.bbmodel')
    study = accessories(species)
    changed = set()
    pivots = {b['index']: b['pivot'] for b in fit['bone_pivots']}
    for p in fit['parts']:
        name, index = p['name'], p['part_index']
        if name not in study.parts:
            continue
        e, raw = bb['elements'][index], model['parts'][index]
        assert name == e['name'] == raw['name']
        changed.add(index)
        bone = p['weights'][0]
        assert p['weights'] == [bone,bone,0]*(len(p['weights'])//3)
        assert e['bone'] == model['bones'][bone]['name']
        offset = [a-b for a,b in zip(model['bones'][bone]['pivot'],pivots[bone])]
        mesh, points, faces, indices = {}, {}, {}, []
        for j,triangle in enumerate(study.parts[name]):
            tri, uv = [], {}
            for v in triangle:
                row = tuple(round(x,7) for x in v)
                indices.append(mesh.setdefault(row, len(mesh)))
                pt = tuple(round(row[i] + offset[i], 6) for i in range(3))
                key = points.setdefault(pt, str(len(points)))
                tri.append(key)
                uv[key] = [c * 256 for c in row[3:]]
            assert len(set(tri)) == 3
            faces[str(j)] = dict(vertices=tri, uv=uv, texture=0)
        # Expanded parts use the loader's replacement mesh path. Each binding
        # remains on the exact same rigid bone as its original cubic shell.
        p.update(inplace=False, vertices=[x for row in mesh for x in row],
                 indices=indices, weights=[bone,bone,0]*len(mesh))
        bb['elements'][index] = dict(name=name, type='mesh', origin=[0]*3, rotation=[0]*3,
                                     vertices={key: pt for pt, key in points.items()}, faces=faces,
                                     bone=e['bone'], uuid=e['uuid'])
    assert len(study.parts) == len(changed) == (36 if species == 'reimu' else 21)
    assert max(model['vertices'][4::8]) < .75
    assert all(max(p['vertices'][4::5]) < .75 for p in fit['parts'] if p['part_index'] not in changed)
    files = sorted((ROOT / ASSETS / 'textures/entity' / species).glob('*.png'))
    textures.mkdir(parents=True, exist_ok=True)
    for path in files:
        tex = Image.open(path).convert('RGBA')
        assert tex.size == (256, 256) and tex.crop((0, 192, 256, 256)).getbbox() is None
        tex.paste(study.strip, (0, 192))
        tex.save(textures / path.name)
    neutral = (textures / 'neutral.png').read_bytes()
    bb['textures'][0]['source'] = 'data:image/png;base64,' + base64.b64encode(neutral).decode()
    (OUT / f'{species}.bbmodel').write_text(json.dumps(bb, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    # The loader applies these revisions in order. Check every indexed track and face patch.
    bones = [b['name'] for b in model['bones']]
    clips = dict(model['clips'])
    for name in (None, 'motion_corrections', 'house_ecology', 'toilet_contact', 'face_library'):
        revision = model if name is None else preview.read(
            source.parents[1] / 'yukkuri_presentation' / f'{name}.json')['models'].get(species)
        if not revision:
            continue
        if name is not None:
            assert revision['bone_names'] == bones
        clips.update(revision.get('clips', {}))
        for seq in revision.get('expression_patches', {}).values():
            for row in seq:
                assert row['index'] not in changed
                assert len(row['vertices']) == model['parts'][row['index']]['count'] * 8
        for face in revision.get('selectable', []):
            assert (textures / f'{face}.png').is_file()
    assert all(0 <= track['bone'] < len(bones) for clip in clips.values() for track in clip['tracks'])
    print(species, len(changed), 'parts,', len(files), 'atlases,', len(clips), 'clips')


def build():
    OUT.mkdir(parents=True, exist_ok=True)
    for relative in ['standards/yukkuri-library/runtime/render.js', *[
            ASSETS / 'yukkuri_presentation' / (name + '.json')
            for name in ('living', 'face_library', 'motion_corrections', 'house_ecology', 'toilet_contact')]]:
        dest = STAGE / relative
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / relative, dest)
    fit_path = ASSETS / 'yukkuri_presentation/placement_fit.json'
    fits = preview.read(ROOT / fit_path)
    for species in MODELS:
        rel = ASSETS / 'yukkuri' / f'{species}.json'
        (STAGE / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / rel, STAGE / rel)
        customize(species, fits['models'][species], ROOT / rel, STAGE / ASSETS / 'textures/entity' / species)
    preview.write_json(STAGE / fit_path, fits)


def compare(video):
    # Use the shared offline renderer for both sides. Only the candidate's asset root changes.
    renderer = preview.render_strip
    launch = preview.subprocess.run

    def render(*args, **kwargs):
        def local_node(cmd, *a, **kw):
            return launch([str(ROOT / 'scripts/render_preview_strip.cjs') if str(c).endswith('render_preview_strip.cjs')
                           else c for c in cmd], *a, **kw)
        with patch.object(preview, 'ROOT', STAGE), patch.object(preview.subprocess, 'run', local_node):
            return renderer(*args, **kwargs)

    common = [TOPIC, '--title', '灵梦与魔理沙 · 蝴蝶结和魔女帽', '--before-rev', 'origin/main',
              '--size', '420', '380', '--no-inbox', '--model', *MODELS]
    with patch.object(preview, 'render_strip', render), patch.object(preview, 'OUT', OUT.parent):
        cmds = [['faces', *common, '--view', '16', '9', '--pair', '待机|idle|neutral|neutral|0s',
                 '--decision', '请看右侧红结、卷檐和帽尖的轮廓，以及动作中头饰与头发的贴合。现用模型未替换。']]
        if video:
            cmds.append(['video', *common, '--append', '--view', '0', '8', '--view', '48', '13', '--view', '145', '12',
                         '--clip', 'waddle@open_smile', 'stretch@angry'])
        for args in cmds:
            with patch.object(sys, 'argv', ['preview.py', *args]):
                if preview.main():
                    raise RuntimeError('preview failed')


if __name__ == '__main__':
    build()
    compare('--video' in sys.argv)
