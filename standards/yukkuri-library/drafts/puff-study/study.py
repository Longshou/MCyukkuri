"""Draft puff faces for the stock preview.py video renderer."""
from argparse import Namespace
from math import copysign
from pathlib import Path
import sys
from unittest.mock import patch

import numpy as np
from PIL import Image

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path[:0] = [str(ROOT / 'scripts'), str(LIB / 'tools')]
import face_palette as ink
import preview

WORK = ROOT / '.local/tmp/puff-study'
FACES = ('puff_open', 'puff')
# One continuous seam on the 14 x 12 mouth tile. Both eye states use the same tile.
LIPS = {
    'pinch': ('puff_open', (
        '....##..##....',
        '.....####.....',
        '....##..##....')),
    'pleat': ('pink', (
        '....###.###...',
        '...##.###.##..',
        '.......#......')),
    'pout': ('puff', (
        '.....###......',
        '.......##.....',
        '......##......',
        '.......##.....',
        '.....###......')),
}


def atlas(model, face, design):
    source = preview.ASSETS / 'textures/entity' / model
    image = Image.open(source / f'{face}.png').convert('RGBA')
    if design == 'baseline':
        # Round three reuses the closed-eye mouth, including on a pre-round-three checkout.
        image.paste(Image.open(source / 'puff.png').crop((0, 0, 28, 24)), (0, 0))
    else:
        blush, rows = LIPS[design]
        mouth = Image.new('RGBA', ink.SLOT_SIZES['face_mouth'])
        for y, row in enumerate(rows, 4 - len(rows)//2):
            for x, pixel in enumerate(row):
                if pixel == '#':
                    mouth.putpixel((x, y), ink.MOUTH_SOFT_INK)
        image.paste(mouth.resize((28, 24), Image.Resampling.NEAREST), (0, 0))
        # Use the library's mirrored 7 x 3 ovals without tracing the jaw.
        cheek = Image.open(source / ('puff_open.png' if blush == 'puff_open' else 'puff.png')).crop((88, 11, 98, 17))
        if blush == 'pink':
            cheek.paste(ink.BLUSH_HAPPY, (0, 0, 10, 6), cheek.getchannel('A'))
        image.paste(cheek, (88, 11))
        image.paste(cheek.transpose(Image.Transpose.FLIP_LEFT_RIGHT), (58, 12))
    path = WORK / f'{design}-{model}-{face}.png'
    image.save(path)
    return path


def pressure(y):
    # Fade between the chin bevel and the eye line, fullest at the blush.
    return max(0, 1 - ((y - 2.26) / 1.55)**2)**2


def bulge(x, y, z):
    # Two soft domes, leaving the mouth, foot and back still in head space.
    radius = max(0, 1 - ((abs(x) - 3.9) / 2.8)**2)
    front = min(1, max(0, -z / 4.83))
    outward = min(1, max(0, (abs(x) - 3.8) / 2))
    return [copysign(1.08 * pressure(y) * front * outward, x), 0,
            -.78 * pressure(y) * front**2 * radius]


def refine(body):
    # Reimu's front panel spans the full face in two triangles per ring.
    # Sample those panels and their two adjoining bevels on either side.
    for quad in body.reshape(-1, 6, 8):
        a, b, c, _, d, _ = quad
        if a[1] not in (2, 4, 6.4) or max(a[2], b[2]) > 0:
            yield from quad
            continue
        cols = 24 if a[0] < 0 < b[0] else 4
        u = np.linspace(0, 1, cols + 1)[:, None]
        top, bottom = a + (b-a)*u, c + (d-c)*u
        grid = np.linspace(top, bottom, 6)
        for high, low in zip(grid, grid[1:]):
            for i in range(cols):
                yield from (high[i], high[i+1], low[i], high[i+1], low[i+1], low[i])


def mesh():
    model = preview.read(preview.ASSETS / 'yukkuri/reimu.json')
    clip = preview.resolved_clip(ROOT, 'reimu', 'puff')
    # Same root keys. Start filling on the inhale, vent at the release.
    clip['puff_envelope'] = [.32, 2.56, .18]
    model['clips']['study'] = clip
    body = model['parts'][0]
    vertices = np.array(model['vertices']).reshape(-1, 8)
    skin = list(refine(vertices[:body['count']]))
    model['puff_surface'] = dict(part_index=0, start=len(vertices), count=len(skin),
                                 offsets=[k for v in skin for k in bulge(*v[:3])])
    model['vertices'].extend(np.ravel(skin).tolist())
    model['weights'].extend([[1, 1, 0]] * len(skin))
    # The open-eye patch starts at y=3.08. Carry its bottom row with the
    # cheek, then taper the lift one texel higher so the lid stays flat.
    model['puff_offsets'] = []
    for i, part in enumerate(model['parts']):
        if part['name'].startswith(('face_blush', 'face_eye')):
            card = vertices[part['start']:part['start'] + part['count']]
            if part['name'].startswith('face_eye'):
                offsets = [k for _, y, *_ in card for k in (0, 0, -.78 * pressure(max(3.08, y - .35)))]
            else:
                offsets = [k for x, y, *_ in card for k in (copysign(.18, x), 0, -.78 * pressure(y))]
            model['puff_offsets'].append(dict(part_index=i, offsets=offsets))
    preview.write_json(WORK / 'reimu.json', model)


def trial_actor(*args):
    actor, images = original_actor(*args)
    actor.update(path=str(WORK / 'reimu.json'), clip='study')
    return actor, images


original_actor = preview.actor
original_render = preview.render_strip

OPTIONS = {
    'baseline': ('0 · 原嘴', '沿用闭眼噗咕的嘴，只靠身体鼓起，能看出在鼓腮吓唬对方吗？'),
    'pinch': ('1 · 收紧嘴角', '小小的交叉嘴配深红腮，像在使劲憋住一口气吗？'),
    'pleat': ('2 · 双峰抿嘴', '上唇挤出两个小尖，配粉腮，能看出又可爱又想吓唬人的劲儿吗？'),
    'pout': ('3 · 嘟嘴', '嘴唇向前嘟起、两腮浅桃色，看起来像在噗咕吗？'),
    'volume': ('4 · 灵梦立体鼓腮，魔理沙保留平面作对照', '和方案 2 相比，灵梦两腮随动作向前鼓起再收回，像在鼓气吗？'),
}


def paired(args, stage, times):
    # Same camera and same clock for open and squeezed eyes. Turn the second
    # view in the last section so the depth of the cheeks can be judged.
    volume = args.face == 'volume'
    design = 'pleat' if volume else args.face
    actor = trial_actor if volume and args.model == 'reimu' else original_actor
    width, height = args.size
    frames = [Image.new('RGBA', (width, height)) for _ in times]
    for side, face in enumerate(FACES):
        opts = Namespace(**vars(args))
        opts.size = (width//2, height)
        opts.face = face
        opts.texture = atlas(args.model, face, design)
        if side and volume:
            opts.view = [42, 4]
        with patch.object(preview, 'actor', actor):
            images = original_render(opts, stage, times)
        for frame, image in zip(frames, images):
            frame.paste(image, (side * (width//2), 0))
    return frames


if __name__ == '__main__':
    WORK.mkdir(parents=True, exist_ok=True)
    mesh()
    labels = preview.zh_labels()
    labels[2].update({key: label for key, (label, _) in OPTIONS.items()})
    sys.argv = ['scripts/preview.py', 'video', 'puff-study', '--no-inbox',
                '--title', '噗咕试画 · 左边睁眼，右边闭眼，最后一组右边看侧面',
                '--model', 'reimu', 'marisa', '--fps', '20', '--size', '928', '352',
                '--camera', '0', '7', '0', '8.65', '--view', '0', '4',
                '--clip', *('puff@' + key for key in OPTIONS)]
    for _, question in OPTIONS.values():
        sys.argv.extend(['--decision', question])
    with patch.object(preview, 'render_strip', paired), patch.object(preview, 'zh_labels', return_value=labels):
        sys.exit(preview.main())
