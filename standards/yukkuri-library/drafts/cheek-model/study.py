"""Reimu puff modelling trials. Only the preview's right-hand actor gets a draft."""
from argparse import Namespace
from pathlib import Path
import sys
from unittest.mock import patch

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[4]
sys.path.insert(0, str(ROOT / 'scripts'))
import preview

WORK = ROOT / '.local/tmp/cheek-model'
# The cheek bones use model left/right, the blush is named from the front.
SIDES = [('puff_left', -1, 'face_blush_right'), ('puff_right', 1, 'face_blush_left')]


def cheek():
    # Clockwise from the top. The back rim sits inside the head, the front
    # bevel frames the original blush, the widest corner clears the hair tie.
    rings = np.array([
        [(2.18, 4.58, -4.78), (4.7, 4.58, -4.78), (5.38, 3.5, -4.49), (5.1, 1.6, -4.22),
         (3.78, .38, -4), (1.6, .38, -4), (.72, 1.45, -4.62), (.72, 3.34, -4.77)],
        [(2.65, 3.94, -5.15), (5.04, 3.94, -5.15), (6.02, 3.15, -5.07), (6.02, 1.94, -5.07),
         (4.85, .98, -4.94), (2.23, .98, -4.94), (1.64, 1.94, -5.16), (1.64, 3.15, -5.16)],
        [(3.25, 3.3, -5.6), (4.92, 3.3, -5.6), (5.38, 3.04, -5.6), (5.38, 2.25, -5.6),
         (4.92, 1.97, -5.6), (3.25, 1.97, -5.6), (2.75, 2.25, -5.6), (2.75, 3.04, -5.6)],
    ])
    for back, front in zip(rings, rings[1:]):
        for i in range(8):
            yield back[i-1], back[i], front[i-1]
            yield back[i], front[i], front[i-1]
    for i in range(1, 7):
        yield rings[-1, 0], rings[-1, i], rings[-1, i+1]


def paired(model, bones, animate):
    for bone, sign, blush in SIDES:
        tris = np.array(list(cheek()))[:, ::sign] * [sign, 1, 1]
        points = tris.reshape(-1, 3)
        skin = np.tile(model['vertices'][:8], (len(points), 1))
        skin[:, :3] = points
        normals = np.cross(tris[:, 1]-tris[:, 0], tris[:, 2]-tris[:, 0])
        skin[:, 5:] = np.repeat(normals / np.linalg.norm(normals, axis=1)[:, None], 3, axis=0)
        model['parts'].append(dict(name=bone, start=len(model['weights']), count=len(points), anatomy=''))
        model['vertices'].extend(skin.ravel().tolist())
        model['weights'].extend([[bones[bone], bones[bone], 0]] * len(points))
        animate(bone, 'scale', [.57, .55, .1], [1, 1, 1])
        animate(bone, 'position', [0, 0, .15], [0, 0, 0])
        animate(blush, 'position', [0, 0, 0], [.15*sign, 0, -.77])


def band(a, b, c, d):
    # Cut only the broad front quads. Mirror the diagonals around the mouth.
    if a[0] < 0 < b[0] and a[1] <= 4 and a[2] < 0:
        for x in (-2.45, -1.12, 1.12, 2.45):
            r, s = b.copy(), d.copy()
            r[0] = s[0] = x
            yield from (a, r, s, a, s, c) if x < 0 else (a, r, c, r, s, c)
            a, c = r, s
    yield from (a, b, c, b, d, c)


def lower_face(body):
    # Keep the ring at blush height complete. HairSim uses whole cross sections.
    for a, b, c, _, d, _ in body.reshape(-1, 6, 8):
        if a[1] == 4:
            l, r = a*.55 + c*.45, b*.55 + d*.45
            yield from band(a, b, l, r)
            a, b = l, r
        yield from band(a, b, c, d)


def jaw(model, bones, animate):
    body = model['parts'][0]
    count = body['count']
    skin = np.array(list(lower_face(np.array(model['vertices'][:count*8]))))
    model['vertices'][:count*8] = skin.ravel().tolist()
    model['weights'][:count] = [[bones['root'], bones['root'], 0]] * len(skin)
    body['count'] = len(skin)
    for part in model['parts'][1:]:
        part['start'] += len(skin) - count
    # The cheek bones advance the blush. Their children widen the jaw as well.
    for bone, sign, blush in SIDES:
        animate(bone, 'scale', [1, 1, 1], [1, 1, 1])
        animate(bone, 'position', [0, 0, 0], [0, 0, -.92])
        animate(bone + '_0', 'position', [0, 0, 0], [.94*sign, 0, 0])
        animate(blush, 'position', [0, 0, 0], [.56*sign, 0, 0])
    vertices = np.array(model['vertices']).reshape(-1, 8)
    for part in [body, *model['parts'][7:9]]:
        start = part['start']
        for i in range(start, start+part['count']):
            x, y, z = vertices[i, :3]
            if abs(x) < 2 or z > -4:
                continue
            bone = 'puff_left' if x < 0 else 'puff_right'
            weight = np.interp(y, [0, .7, 2, 3.1, 4], [0, .55, 1, .78, 0])
            model['weights'][i] = [bones['root'], bones[bone + '_0' if part is body else bone], weight]


def build(design):
    model = preview.read(preview.ASSETS / 'yukkuri/reimu.json')
    clip = preview.resolved_clip(ROOT, 'reimu', 'puff')
    bones = {b['name']: i for i, b in enumerate(model['bones'])}
    # Eight ticks on the inhale, then vent before the eyes reopen.
    begin, finish, _ = clip['expression_spans'][0]
    times = np.array(clip['tracks'][0]['keys'])[:, 0]
    t = np.clip(np.minimum(times-begin, finish-times)/.4, 0, 1)
    pressure = t*t*(3-2*t)

    def animate(name, channel, start, end):
        values = np.array(start) + pressure[:, None] * (np.array(end) - start)
        clip['tracks'].append(dict(bone=bones[name], channel=channel,
                                   keys=np.column_stack((times, values)).round(7).tolist()))

    design(model, bones, animate)
    model['clips']['trial'] = clip
    preview.write_json(WORK / f'{design.__name__}.json', model)


OPTIONS = {
    paired: ('A · 两边鼓起', 'A 的两颊鼓起来时，和原来的脸型搭吗？'),
    jaw: ('B · 下脸撑开', 'B 的脸颊向两边撑开，能看出灵梦在鼓气示威吗？'),
}


def video():
    original_actor = preview.actor
    render = preview.render_strip

    def views(args, stage, times, before=False):
        # Use @ as a section label only. Both actors play puff's own face timeline.
        def actor(*spec):
            a, images = original_actor(*spec)
            if not before:
                a.update(path=str(WORK / f'{args.face}.json'), clip='trial')
            return a, images

        width, height = args.size
        frames = [Image.new('RGBA', args.size) for _ in times]
        opts = Namespace(**vars(args))
        opts.face = None
        opts.size = (width//2, height)
        with patch.object(preview, 'actor', actor):
            for i, angle in enumerate((0, 44)):
                opts.view = (angle, 4)
                for frame, image in zip(frames, render(opts, stage, times, before)):
                    frame.paste(image, (i * width//2, 0))
        return frames

    WORK.mkdir(parents=True, exist_ok=True)
    labels = preview.zh_labels()
    sys.argv = ['scripts/preview.py', 'video', 'cheek-model', '--no-inbox',
                '--title', '灵梦噗咕 · 改前和改后各看正面与斜侧面',
                '--model', 'reimu', '--before-rev', 'main', '--fps', '20',
                '--size', '688', '272', '--camera', '0', '7', '0', '8.65', '--view', '0', '4',
                '--clip', *('puff@' + design.__name__ for design in OPTIONS)]
    for design, (label, question) in OPTIONS.items():
        build(design)
        labels[2][design.__name__] = label
        sys.argv.extend(['--verdict-item', f'{label}|{question}'])
    with patch.object(preview, 'render_strip', views), patch.object(preview, 'zh_labels', return_value=labels):
        return preview.main()


if __name__ == '__main__':
    sys.exit(video())
