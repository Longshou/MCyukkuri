"""The new lock beside the pictures the user chose, at the same angle and size: beside.py <out.png> [lock|whole] [--only 0,2,7] [--design new].

A crop lies above, the model turned the same way below it. MATCH: number in the list of confirmed Reimu model panels of
wiki/art-references/uses.json, camera of the model (azimuth, elevation), box of the lock in the panel (shares of the panel).
"""
import argparse
import json
import math

from PIL import Image

import shots

MATCH = {
    0: ('M04 第 5 页', -34, 16, (.52, .42, .98, .97)), 2: ('M04 第 7 页', -58, 14, (.48, .33, .98, .74)), 1: ('M05 第 6 页', -22, 10, (.66, .42, .98, 1)),
    4: ('EH37 第 3 页', -30, 10, (.52, .36, .82, .85)), 7: ('EH33 第 4 页', -78, 20, (.36, .28, .62, .74)), 5: ('M11 第 4 页', -40, 12, (.46, .52, .82, .95)),
    12: ('EH31 第 2 页', 0, 8, (.0, .55, .28, .88)), 14: ('八景', 0, 4, (.12, .48, .36, .95)), 8: ('EH37 第 7 页', 200, 8, (.06, .38, .32, .72))}
HEAD = 10.6   # from the floor to the crown of the model


def panels():
    listed = json.loads((shots.ROOT/'wiki/art-references/uses.json').read_text(encoding='utf-8'))['panels']
    return [p for p in listed if p['kind'] == 'model' and p['status'] == 'confirmed' and p['who'] == '灵梦']


def crop(number, part, size):
    panel, box = panels()[number], MATCH[number][3]
    image = Image.open(shots.ROOT/panel['image']).convert('RGB')
    a, b, c, d = panel['box']
    if part == 'lock':
        a, b, c, d = a+(c-a)*box[0], b+(d-b)*box[1], a+(c-a)*box[2], b+(d-b)*box[3]
    image = image.crop((int(a*image.width), int(b*image.height), int(c*image.width), int(d*image.height)))
    scale = min(size[0]/image.width, size[1]/image.height)
    image = image.resize((round(image.width*scale), round(image.height*scale)), Image.Resampling.LANCZOS)
    canvas = Image.new('RGB', size, shots.preview.REVIEW_BG)
    canvas.paste(image, ((size[0]-image.width)//2, (size[1]-image.height)//2))
    return canvas


def model(design, numbers, part, size):
    """The model from the side of each picture; the lock that the picture shows is the one toward the camera."""
    views = []
    for n in numbers:
        name, az, el, _ = MATCH[n]
        views.append(f'{part}{n}')
        lock = -1 if az < 0 or az > 180 else 1
        shots.VIEWS[views[-1]] = (az, el, (lock*7, 3.9, -3.5), 3.9) if part == 'lock' else (az, el, (0, 5.7, 0), 8.6)
    return [shots.on_paper(v[0]) for v in shots.render(design, views=views, size=size)]


def sheet(design, numbers, part, size, names=True):
    below = model(design, numbers, part, size)
    out = Image.new('RGB', (size[0]*len(numbers), size[1]*2), shots.preview.REVIEW_BG)
    for i, n in enumerate(numbers):
        out.paste(crop(n, part, size), (i*size[0], 0))
        out.paste(below[i], (i*size[0], size[1]))
        if names:
            shots.ImageDraw.Draw(out).text((i*size[0]+10, 6), MATCH[n][0], font=shots.preview.font(22), fill='#222', stroke_width=3, stroke_fill=shots.preview.REVIEW_BG)
    return out


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('out')
    parser.add_argument('part', nargs='?', default='whole')
    parser.add_argument('--only', default='0,2,4,7,14')
    parser.add_argument('--design', default='new')
    args = parser.parse_args()
    sheet(args.design, [int(n) for n in args.only.split(',')], args.part, (400, 400)).save(args.out)
