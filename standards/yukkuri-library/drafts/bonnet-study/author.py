"""Isolated bow and felt study. All generated files stay in the current worktree's .local."""
from pathlib import Path
import base64
import json
import math
import shutil
import sys
from unittest.mock import patch

from PIL import Image

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
import preview

TOPIC = 'bonnet-study'
OUT = ROOT / '.local/previews' / TOPIC
STAGE = ROOT / '.local/tmp' / TOPIC
ASSETS = Path('src/main/resources/assets/mcyukkuri')
MODELS = ('reimu', 'marisa')


def shape(species, name, x, y, z):
    """Keep the anchor, hem contact, braid, hair, face and broad hat brim fixed."""
    if species == 'reimu':
        # Lift the loops and roll them away from the hair during a full-body stretch.
        a = max(0, abs(x) - 1.5) / 7
        y += a * (1.05 + .17 * (y - 9.5))
        z += .44 * a * a
    elif name.startswith('bow_'):
        a = max(0, abs(x + 1.01333) - .78) / 3.45
        y += (.46 - .30 * a) * a * (y - 12.0) + .42 * a
        z -= .38 * a * a
    elif name.startswith('hat_taper_'):
        # Narrow the upper edge of each felt tier, leaving a one-step lip.
        i = int(name[-1]) - 1
        t = (y - (11.6758, 14.241, 16.4564)[i]) / (2.5652, 2.2154, 1.8656)[i]
        x = x * (1 - .135 * t) + (.09, .38, .51)[i] * t
        z += (1.05 - z) * .12 * t
    elif name.startswith('hat_tip'):
        t = max(0, x - 2.8) / 3.4
        y -= .86 * t
        x += .35 * t
    return [round(v, 6) for v in (x, y, z)]


def swatch(species, name):
    """Hand-picked shadow, base and top-light steps for one fold of the ribbon or hat."""
    felt = name.startswith('hat_') and name != 'hat_band'
    red = species == 'reimu' and not name.startswith(('bow_frill', 'bow_hem'))
    if felt:
        colors = ['#252331', '#312f3e', '#393747', '#424052', '#535064']
    elif red:
        colors = ['#91182e', '#b51d35', '#d72738', '#ee3b45', '#fb6260']
    else:
        colors = ['#ad8c77', '#d3b99a', '#efdbc1', '#fff0d7', '#fff9e9']
    tile = Image.new('RGBA', (16, 16))
    for v in range(16):
        for u in range(16):
            if felt:
                tone = 1 if v >= 13 else 2
                if v == 0 or (v in (3, 4) and 2 <= u < 9 - v // 2):
                    tone = 3
                if u == 15 or v == 15:
                    tone = 0
            elif 'fold' in name or 'edge' in name:
                tone = 0 if red else 1
            elif 'knot' in name or 'frill' in name or 'hem' in name or 'band' in name:
                tone = 1 if v >= 13 else (4 if v < 3 or 2 <= u <= 4 else 3)
            else:
                # Low-res fan fold and a narrow reflected highlight at the rolled edge.
                crease = abs(v - 8)
                tone = 2 if red else 3
                if crease <= u // 6 and u >= 3:
                    tone -= 1
                elif v in (1, 2) and 3 < u < 14 or (v == 5 and u > 8):
                    tone += 1
                if v >= 14 or u == 15:
                    tone -= 1
                if 'outer' in name and u in (1, 2):
                    tone = 4
            tile.putpixel((u, v), (*bytes.fromhex(colors[tone][1:]), 255))
    return tile


def customize(species, fit, source, textures):
    model = preview.read(source)
    bb = preview.read(LIB / f'assembled/{species}/{species}.bbmodel')
    strip = Image.new('RGBA', (256, 64))
    changed = set()
    for p in fit['parts']:
        name, index = p['name'], p['part_index']
        if not name.startswith(('bow_', 'hat_')) or name.startswith('bow_tail_'):
            continue
        e, raw = bb['elements'][index], model['parts'][index]
        assert p['inplace'] and name == e['name'] == raw['name']
        assert len(p['indices']) == raw['count'] == 36 and e['type'] == 'cube'
        cell = len(changed)
        changed.add(index)
        left, top = (cell % 16) * 16, 16 * (cell // 16)
        strip.paste(swatch(species, name), (left, top))
        v = p['vertices']
        u0, v0 = min(v[3::5]), min(v[4::5])
        assert math.isclose(max(v[3::5]) - u0, 16/256) and math.isclose(max(v[4::5]) - v0, 16/256)
        # Only coordinates and material change. All indexes, skin weights and pivots remain intact.
        offsets = [e['from'][k] - min(v[k::5]) for k in range(3)]
        for j in range(0, len(v), 5):
            x, y, z, u, w = v[j:j + 5]
            u = (u - u0) * 256
            if ('outer' in name or 'inner' in name or 'middle' in name) and x < 0:
                u = 16 - u
            v[j:j + 5] = [*shape(species, name, x, y, z),
                           (left + .5 + 15 * u / 16) / 256, (192 + top + .5 + 240 * (w - v0)) / 256]
        # Store the same deformation relative to the pre-fit Blockbench pivots.
        points, faces = {}, {}
        for k in range(0, len(p['indices']), 3):
            tri, uv = [], {}
            for idx in p['indices'][k:k + 3]:
                row = v[5 * idx:5 * idx + 5]
                pt = tuple(round(row[i] + offsets[i], 6) for i in range(3))
                key = points.setdefault(pt, str(len(points)))
                tri.append(key)
                uv[key] = [c * 256 for c in row[3:]]
            assert len(set(tri)) == 3
            faces[str(k//3)] = dict(vertices=tri, uv=uv, texture=0)
        bb['elements'][index] = dict(name=name, type='mesh', origin=[0]*3, rotation=[0]*3,
                                     vertices={key: pt for pt, key in points.items()}, faces=faces,
                                     bone=e['bone'], uuid=e['uuid'])
    assert len(changed) == (28 if species == 'reimu' else 17)
    assert max(model['vertices'][4::8]) < .75
    assert all(max(p['vertices'][4::5]) < .75 for p in fit['parts'] if p['part_index'] not in changed)
    files = sorted((ROOT / ASSETS / 'textures/entity' / species).glob('*.png'))
    textures.mkdir(parents=True, exist_ok=True)
    for path in files:
        tex = Image.open(path).convert('RGBA')
        assert tex.size == (256, 256) and tex.crop((0, 192, 256, 256)).getbbox() is None
        tex.paste(strip, (0, 192))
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
                 '--decision', '保留原造型，还是采用右侧的帽饰与蝴蝶结？']]
        if video:
            cmds.append(['video', *common, '--append', '--view', '0', '8', '--view', '145', '12',
                         '--clip', 'waddle@open_smile', 'stretch@angry'])
        for args in cmds:
            with patch.object(sys, 'argv', ['preview.py', *args]):
                if preview.main():
                    raise RuntimeError('preview failed')


if __name__ == '__main__':
    build()
    compare('--video' in sys.argv)
