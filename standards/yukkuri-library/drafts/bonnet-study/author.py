"""Isolated block-cut hair study. All generated files stay in the current worktree's .local."""
from pathlib import Path
import base64
import hashlib
import argparse
import tempfile
from concurrent.futures import ThreadPoolExecutor
from functools import cache
import json
import shutil
import sys
from unittest.mock import patch

from PIL import Image
from hair import hairstyle
from finish import decorate, stock

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
import preview

TOPIC = 'bonnet-study'
OUT = ROOT / '.local/tmp/ordinary-review' / TOPIC
STAGE = ROOT / '.local/tmp/ordinary-models'
SOURCE = Path(sys.argv[sys.argv.index('--source')+1]).resolve() if '--source' in sys.argv else ROOT
ASSETS = Path('src/main/resources/assets/mcyukkuri')
NAMES = {'reimu':'灵梦', 'alice':'爱丽丝', 'myon':'妖梦', 'chen':'橙', 'patchouli':'帕秋莉', 'marisa':'魔理沙'}
MODELS = tuple(NAMES)
if '--model' in sys.argv:
    # A single revised model must not overwrite the other comparison inputs.
    model = sys.argv[sys.argv.index('--model')+1]
    NAMES = {model:NAMES[model]}
    MODELS = (model,)
    TOPIC += '-'+model
    OUT = OUT.with_name(TOPIC)
    STAGE = STAGE.with_name(STAGE.name+'-'+model)


def customize(species, fit, source, textures, variant=None):
    model = preview.read(source)
    # Myon uses an Alice-derived runtime model with its own extra parts.
    # Its editable version comes directly from the fitted Blender export.
    bb = None if variant or species == 'myon' else preview.read(LIB / f'assembled/{species}/{species}.bbmodel')
    study = variant.profile(species) if variant else hairstyle(species)
    changed = set()
    shells = {p['name']:p for p in fit['parts']}
    mount = preview.read(SOURCE / ASSETS / 'yukkuri/badge_mounts.json')['variants'][species]['part']
    prefixes = preview.read(SOURCE / ASSETS / 'yukkuri_presentation/living.json')['variants'][study.species]['accessory_prefixes']
    original = Image.open(SOURCE / ASSETS / 'textures/entity' / species / 'neutral.png').convert('RGBA')
    if variant:
        variant.detail(study,model,shells)
    finish = decorate(study,model,shells,original,mount,prefixes,variant)
    files = sorted((SOURCE / ASSETS / 'textures/entity' / species).glob('*.png'))
    if variant:
        variant.pack(study,files,original.width)
    slices = sorted((b['pivot'][1],i) for i,b in enumerate(model['bones'])
                    if b['name'].startswith('soft_head_slice_'))

    def binding(y):
        # Match the existing fit layer's two-slice skinning, including
        # clamping above the last slice under the headwear.
        i = max(0,min(len(slices)-2,sum(h<=y for h,_ in slices)-1))
        lo,a = slices[i]
        hi,b = slices[i+1]
        return [a,b,round(max(0,min(1,(y-lo)/(hi-lo))),7)]

    for index,raw in enumerate(model['parts']):
        name = raw['name']
        if name not in study.parts:
            continue
        if name.startswith(('chen_side_lock_', 'chen_tuft_', 'chen_hat_scallop_')) or (
                variant and name in study.rigid):
            weights = {tuple(r[5:]) for r in stock(raw,shells.get(name),model)}
            assert len(weights)==1
            weight = weights.pop()
            study.parts[name] = [[(*v,*weight) for v in tri] for tri in study.parts[name]]
            finish[name]='mesh'
        p = shells.get(name)
        if p is None:
            p = dict(name=name, part_index=index)
            fit['parts'].append(p)
        assert p['part_index']==index
        changed.add(index)
        mesh, points, faces, indices = {}, {}, {}, []
        for j,triangle in enumerate(study.parts[name]):
            tri, uv = [], {}
            for v in triangle:
                row = tuple(round(x,7) for x in v) if len(v)==5 else tuple(v)
                indices.append(mesh.setdefault(row, len(mesh)))
                pt = tuple(round(row[i], 6) for i in range(3))
                key = points.setdefault(pt, str(len(points)))
                tri.append(key)
                uv[key] = [c * 256 for c in row[3:5]]
            if len(set(tri)) < 3:
                assert name in finish
                continue
            faces[str(j)] = dict(vertices=tri, uv=uv, texture=0)
        # Replacement parts retain their original slots and outliner IDs.
        p.update(inplace=name in finish and len(indices)==raw['count'],
                 vertices=[x for row in mesh for x in row[:5]],
                 indices=indices, weights=[w for row in mesh for w in (row[5:] or binding(row[1]))])
        if bb is None:
            continue
        e = bb['elements'][index]
        assert name == e['name']
        bb['elements'][index] = dict(name=name, type='mesh', origin=[0]*3, rotation=[0]*3,
                                     vertices={key: pt for pt, key in points.items()}, faces=faces,
                                     bone=e['bone'], uuid=e['uuid'])
    assert len(study.parts) == len(changed) > 0, set(study.parts)-set(shells)
    preview.write_json(STAGE / ASSETS / (species+'-finish.json'),finish)
    if original.width != 128:
        assert max(model['vertices'][4::8]) < .75
        assert all(max(p['vertices'][4::5]) < .75 for p in fit['parts'] if p['part_index'] not in changed)
    textures.mkdir(parents=True, exist_ok=True)
    for path in files:
        tex = Image.open(path).convert('RGBA')
        if variant:
            assert not Image.composite(tex,Image.new('RGBA',tex.size),study.strip.getchannel('A')).getbbox()
            tex.paste(study.strip,mask=study.strip.getchannel('A'))
        else:
            assert tex.size == (256, 256) and tex.crop((0, 192, 256, 256)).getbbox() is None
            tex.paste(study.strip, (0, 192))
        tex.save(textures / path.name)
    neutral = (textures / 'neutral.png').read_bytes()
    if bb is not None:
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


def build(variant=None):
    OUT.mkdir(parents=True, exist_ok=True)
    for relative in ['standards/yukkuri-library/runtime/render.js', *[
            ASSETS / 'yukkuri_presentation' / (name + '.json')
            for name in ('living', 'face_library', 'motion_corrections', 'house_ecology', 'toilet_contact')]]:
        dest = STAGE / relative
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(SOURCE / relative, dest)
    fit_path = ASSETS / 'yukkuri_presentation/placement_fit.json'
    fits = preview.read(SOURCE / fit_path)
    for species in MODELS:
        rel = ASSETS / 'yukkuri' / f'{species}.json'
        (STAGE / rel).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(SOURCE / rel, STAGE / rel)
        fit = fits['models'].setdefault(species, dict(parts=[],bone_pivots=[],
                     base_sha256=hashlib.sha256((SOURCE / rel).read_bytes()).hexdigest()))
        customize(species, fit, SOURCE / rel, STAGE / ASSETS / 'textures/entity' / species,variant)
    preview.write_json(STAGE / fit_path, fits)


def compare(video):
    # Use the shared offline renderer for both sides. Only the candidate's asset root changes.
    launch = preview.subprocess.run

    def local_node(cmd, *a, **kw):
        if cmd[0]=='git' and kw.get('cwd')==STAGE:
            kw['cwd'] = ROOT
        return launch([str(ROOT / 'scripts/render_preview_strip.cjs') if str(c).endswith('render_preview_strip.cjs')
                       else c for c in cmd], *a, **kw)

    make_video = preview.video
    def by_species(args, stage):
        # Separate scratch cameras, one shared revision and the normal video layout.
        with preview.before_rev_checkout(args.before_rev, TOPIC, MODELS) as original:
            def one(model):
                opts = argparse.Namespace(**{**vars(args), 'model':[model], 'before':str(original), 'before_rev':None})
                with tempfile.TemporaryDirectory(dir=stage) as work:
                    body = make_video(opts, Path(work))
                    for path in Path(work).glob('*.mp4'):
                        shutil.copyfile(path,stage/path.name)
                    print(model, 'videos ready', flush=True)
                    return body
            with ThreadPoolExecutor(6) as pool:
                return ''.join(pool.map(one, MODELS))

    title = '普通种发型与头饰 · 六种成体对照' if len(MODELS)>1 else NAMES[MODELS[0]]+' · 发型与头饰对照'
    common = [TOPIC, '--title', title, '--before-rev', 'origin/main',
              '--size', '420', '380', '--no-inbox', '--model', *MODELS]
    read = preview.read
    cached = cache(read)
    def read_source(path):
        # The 35 MB motion table is immutable during a render. Cameras change every shot.
        return cached(path) if Path(path).name in ('motion_corrections.json','face_library.json') else read(path)

    with patch.object(preview, 'ROOT', STAGE), patch.object(preview.subprocess, 'run', local_node), \
            patch.object(preview, 'read', read_source), \
            patch.object(preview, 'video', by_species), patch.object(preview, 'OUT', OUT.parent):
        cmds = [['faces', *common, '--view', '16', '9', '--pair', '待机|idle|neutral|neutral|0s',
                 '--decision', '左为原版，右为候选。请看灵梦刘海、六种发饰和帽子，以及头顶、鬓发、辫子和后发是否合适。']]
        if '--append' in sys.argv:
            cmds.clear()
        if video:
            cmds.append(['video', *common, '--append', '--view', '0', '8', '--view', '48', '13', '--view', '145', '12',
                         '--clip', 'waddle@open_smile', 'stretch@angry'])
        for args in cmds:
            with patch.object(sys, 'argv', ['preview.py', *args]):
                if preview.main():
                    raise RuntimeError('preview failed')


def front_views():
    """Use fixed camera distance so the brim cannot change the framing."""
    size = (420, 266)
    def pair(model):
        with tempfile.TemporaryDirectory(dir=OUT) as tmp:
            work = Path(tmp)
            preview.write_json(work / 'camera.json', {'center':[0,5.7,-3], 'radius':6.0})
            frames = []
            for source in (SOURCE, STAGE):
                opts = argparse.Namespace(model=model, prop=None, clip='idle', face='neutral',
                                          before=str(source), partner=None, size=size, view=[0,0], node='node')
                frames.extend(preview.render_strip(opts,work,[0],before=True))
            return frames
    with ThreadPoolExecutor(2) as pool:
        frames = [image for row in pool.map(pair,MODELS) for image in row]
    labels = [name+' · '+side for name in NAMES.values() for side in ('游戏原版','本次调整')]
    preview.sheet(frames,labels,OUT/'fringe.png',columns=2,cell=size)


def attach_portraits():
    """Append studio stills only to the page for the same hair export."""
    target = OUT / 'index.html'
    page = target.read_text(encoding='utf-8')
    images = ''
    for species, name in NAMES.items():
        image = OUT / (species+'.png')
        if image.stat().st_mtime_ns < (STAGE / ASSETS / 'textures/entity' / species / 'neutral.png').stat().st_mtime_ns:
            raise ValueError('Stale portrait: ' + species)
        images += preview.media(image.name, name+' · Blender 静态模型')
    front = preview.media('fringe.png', '正面同机位 · 刘海与眉眼')
    if front not in page:
        page = page.replace('<h2>', front+'<h2>', 1)
    if images not in page:
        page = page.replace('</body>', images+'</body>')
    preview.atomic_write_text(target, page)


if __name__ == '__main__':
    if '--front' in sys.argv:
        front_views()
    elif '--portraits' in sys.argv:
        attach_portraits()
    else:
        if '--render' not in sys.argv:
            build()
        if '--build' not in sys.argv:
            compare('--video' in sys.argv)
