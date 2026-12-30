"""Pictures of the draft roots (build.py) through the project's own renderer, one process per design and clip.

shots.py <out.png> [--designs today,A] [--clip idle] [--times 0,.4] [--motion hop] [--scale 1] [--views front,side] [--size W H]
lays every design in a row per view and time.
"""
import argparse
from concurrent.futures import ThreadPoolExecutor
import math
from pathlib import Path
import sys
import tempfile

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts'))
import preview

DRAFTS = ROOT/'.local/tmp/reimu-locks'
# azimuth, elevation, centre, radius: the lock on the left of the picture is the one modelled (x > 0)
VIEWS = {
    'front': (0, 4, (0, 6, 0), 8.8), 'three': (38, 7, (0, 6, 0), 8.8), 'side': (90, 4, (0, 6, 0), 8.8), 'back': (180, 6, (0, 6, 0), 8.8),
    'root': (52, 10, (6.6, 6.7, -3.1), 3.3), 'rootfront': (8, 4, (6.4, 6.4, -3.1), 3.3), 'rootback': (118, 12, (6.6, 6.7, -3.1), 3.3),
    'film': (34, 8, (0, 6.2, 0), 11),
    'pair': (10, 7, (8, 6, 0), 14),
    'lock': (40, 5, (6.8, 4.6, -3.3), 4.6), 'lockside': (90, 3, (6.8, 4.6, -3.3), 4.6), 'under': (40, -22, (6.8, 3.4, -3.3), 3.6),
}
NAMES = {'today': '现在', 'A': 'A', 'B': 'B', 'C': 'C'}


def render(design, clip='idle', times=(0,), clocks=None, motion=None, scale=1, views=('front',), size=(420, 420), step=None, partner=None, belly=None):
    """Frames by view: [[image per time] per view]; partner is the size of a second Reimu on the other side of a nuzzle."""
    root = DRAFTS/design
    assets = root/'src/main/resources/assets/mcyukkuri'
    library = preview.read(assets/'yukkuri_presentation/face_library.json')
    actors, textures = [], []
    for index, own in enumerate([scale]+([partner] if partner else [])):
        name = preview.NUZZLE.get(clip, clip) if index else clip
        actor, images = preview.actor('reimu', None, name, [20*index, 0, 0], root)
        spans = preview.resolved_clip(root, 'reimu', name).get('expression_spans', [])
        if spans:
            names = {'neutral'} | {face for *_, face in spans}
            names |= {f for face in list(names) for f in library['animations'].get(face, {}).get('frames', [])}
            names = sorted(n for n in names if (assets/f'textures/entity/reimu/{n}.png').is_file())
            images = [(assets/f'textures/entity/reimu/{n}.png', None, [0, 0], [1, 1]) for n in names]
            actor['faceSlots'] = {n: len(textures)+i for i, n in enumerate(names)}
        actor.update(scale=own, slots=[len(textures)+i for i in range(len(images))], **({'motion': motion} if motion else {}))
        textures += images
        if belly and not index:
            actor.update(belly=[[belly, 0]]*len(times), bellySlot=len(textures))
            textures.append((assets/'textures/entity/belly.png', None, [0, 0], [1, 1]))
        actors.append(actor)
    cameras = []
    for view in views:
        az, el, centre, radius = VIEWS[view]
        cameras.append(dict(az=math.radians(az), el=math.radians(el), center=[c*scale for c in centre], radius=radius*scale))
    fields = dict(camera=cameras[0], views=cameras, **({'clocks': list(clocks)} if clocks else {}), **({'step': step} if step else {}))
    stage = ROOT/'.local/tmp'
    with tempfile.TemporaryDirectory(dir=stage) as work:
        return preview.raster(root, actors, textures, list(times), Path(work), size, [0, 0], 'node', fields)


def on_paper(image, label=''):
    canvas = Image.new('RGB', image.size, preview.REVIEW_BG)
    canvas.paste(image, (0, 0), image)
    if label:
        ImageDraw.Draw(canvas).text((8, 5), label, font=preview.font(max(14, image.height//22)), fill='#222', stroke_width=2, stroke_fill=preview.REVIEW_BG)
    return canvas


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('out')
    parser.add_argument('--designs', default='today,A,B,C')
    parser.add_argument('--clip', default='idle')
    parser.add_argument('--times', default='0')
    parser.add_argument('--motion')
    parser.add_argument('--scale', type=float, default=1)
    parser.add_argument('--views', default='front,three,side,root')
    parser.add_argument('--size', type=int, nargs=2, default=(420, 420))
    args = parser.parse_args()
    designs, views, times = args.designs.split(','), args.views.split(','), [float(t) for t in args.times.split(',')]
    duration = preview.resolved_clip(ROOT, 'reimu', args.clip)['duration']
    with ThreadPoolExecutor(3) as pool:
        taken = list(pool.map(lambda d: render(d, args.clip, [t % duration if t >= duration else t for t in times], times if args.motion else None,
                                               args.motion, args.scale, views, args.size), designs))
    w, h = args.size
    rows = [(v, t) for v in range(len(views)) for t in range(len(times))]
    sheet = Image.new('RGB', (w*len(designs), h*len(rows)))
    for y, (v, t) in enumerate(rows):
        for x, design in enumerate(designs):
            sheet.paste(on_paper(taken[x][v][t], f'{design} {views[v]} {times[t]:g}s'), (x*w, y*h))
    sheet.save(args.out)


if __name__ == '__main__':
    main()
