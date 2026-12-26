"""Draft: the storyboard of a birth (user 2026-12-26 on the four versions before: 「都不行 包子褶那个有漩涡花纹很丑 那个弹射更是有夸张的水波纹效果
而且凸出来有点恶心的感觉」). Her skin stays as it is; the opening is a flat pixel drawing in the outline and the colours of our mouths; the acting tells the rest.

`<py> standards/yukkuri-library/drafts/birth-board/board.py [--only 3 4]` draws the sheet into .local/tmp/birth-board/. Nothing here is read by the game.
"""
import argparse
import math
import os
from pathlib import Path
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts'))
import preview as P

ASSETS = ROOT/'src/main/resources/assets/mcyukkuri'
OUT = ROOT/'.local/tmp/birth-board'
BIRTH = P.read(ASSETS/'yukkuri_presentation/family.json')['growth']['birth']['live']['scale']
MOTHER, CHILD, PAD = 'reimu', 'marisa', 'nest_lining'
PAD_AT = [0, 0, -12.6]
# One pixel of the face's mouths on her body, and the middle of the mark under her mouth.
PIXEL, MARK = [.255, .286], [0, 3.75]
# The outline and the inside of the face's open mouths (tools/face_palette.py, mouth.open_oval_wide), the soft outline of the closed ones,
# then the two greens of the floor.
PALETTE = [[72, 53, 46], [166, 84, 72], [220, 137, 116], [128, 80, 68], [176, 190, 148], [168, 182, 141]]

# The drawn stages: rows from the top, `above` = rows over the mark. A outline, B the dark inside, C the light one, D the line of a closed mouth.
LINE = dict(rows=['DDDDD'], above=.5, mark=[0, 3.08])
SLIT = dict(rows=['.AAAAA.', 'ABBBBBA', '.AAAAA.'], above=1.5)
HALF = dict(rows=['..AAAAAA..', '.ABBBBBBA.', 'ABBBBBBBBA', 'ABBBBBBBBA', '.ABCCCCBA.', '..AAAAAA..'], above=1.5)
WIDE = dict(rows=['...AAAAAAAA...', '..ABBBBBBBBA..', '.ABBBBBBBBBBA.', 'ABBBBBBBBBBBBA', 'ABBBBBBBBBBBBA', 'ABBBCCCCCCBBBA', '.ABCCCCCCCCBA.', '..AAAAAAAAAA..'], above=.75)


def mum(face, press=0., belly=1., **more):
    """`press` > 0: she presses, lower and wider; < 0: she draws a breath, taller and slimmer."""
    return dict(face=face, belly=belly, wide=1+.45*press, tall=1-press, **more)


def kid(face, at, **more): return dict(id=CHILD, face=face, at=at, **more)


PANELS = [
    ('憋一口气，身子拔高', mum('pursed', -.05), None, None),
    ('一使劲，整个身子压下去', mum('landing', .11), SLIT, None),
    ('探出半个头，眨眨眼', mum('concerned', .03), WIDE, kid('waking', [0, -.35], out=.45)),
    ('又缩回去，她喘口气', mum('confused', -.04), HALF, kid('sleep', [0, -1.5], out=.2)),
    ('最使劲的一下，眼泪都出来了', mum('squeezed_cry_tears', .13), WIDE, kid('neutral', [0, -.5], out=.5)),
    ('左扭一下', mum('squeezed_frown', .07, roll=-2), WIDE, kid('landing', [.3, -.1], out=.8, turn=[0, 0, 18])),
    ('右扭一下，快出来了', mum('landing', .1, roll=2), WIDE, kid('landing', [-.35, -.55], out=1.3, turn=[0, 0, -22], over=True)),
    ('啵，落在软垫上', mum('closed_smile', -.05, belly=.62), LINE, kid('sleep', [0, 1.0, -12.4], flat=.28)),
    ('打个滚，抬头看妈妈', mum('look_down', 0., belly=.4), None, kid('waking', [1.3, 1.0, -12.8], turn=[0, 0, 118])),
    ('妈妈低头看它', mum('fond_look', .02, belly=.22, bow=7), None, kid('open_smile', [-2.3, 1.0, -12.4], turn=[-12, -100, 0])),
]
VIEWS = [dict(name='front', az=0, el=8, center=[0, 5.0, -7], radius=7.3), dict(name='above', az=34, el=34, center=[0, 4.6, -5.5], radius=9.2)]


def draw(panels, size):
    """Per panel and view name one picture."""
    used = {(MOTHER, m['face']) for _, m, _, _ in panels} | {(c['id'], c['face']) for *_, c in panels if c}
    images = {f'{who}/{face}': (Image.open(ASSETS/f'textures/entity/{who}/{face}.png').convert('RGBA'), [0, 0]) for who, face in sorted(used)}
    images['belly'] = (Image.open(ASSETS/'textures/entity/belly.png').convert('RGBA'), [0, 0])
    _, textures = P.actor(None, PAD, None, [0, 0, 0]); slots = []
    for k, (path, tint, start, extent) in enumerate(textures):
        image = Image.open(path).convert('RGBA'); tiled = Image.new('RGBA', (image.width*extent[0], image.width*extent[1]))
        for a in range(extent[0]):
            for b in range(extent[1]): tiled.paste(image.crop((0, 0, image.width, image.width)), (a*image.width, b*image.width))
        if tint: tiled = Image.merge('RGBA', [c.point(lambda v, t=t: round(v*t/255)) for c, t in zip(tiled.split()[:3], tint)]+[tiled.split()[3]])
        images[f'pad:{k}'] = (tiled, start, image.width); slots.append(f'pad:{k}')
    side = max(max(i[0].size) for i in images.values()); columns = math.ceil(math.sqrt(len(images))); sheet = Image.new('RGBA', (side*columns,)*2); where = {}
    for n, (name, (image, start, *tile)) in enumerate(images.items()):
        x, y = n % columns*side, n//columns*side; sheet.paste(image, (x, y)); where[name] = dict(x=x, y=y, size=tile[0] if tile else image.width, low=start)
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUT) as work:
        work = Path(work); (work/'t.rgba').write_bytes(sheet.tobytes())
        P.write_json(work/'job.json', dict(root=str(ROOT), work=str(work), texture=str(work/'t.rgba'), textureSize=sheet.width, slots=where, width=size[0], height=size[1], views=VIEWS,
                                           palette=PALETTE, pixel=PIXEL, mark=MARK, mother=MOTHER, birth=BIRTH, ground=dict(y=0), props=[dict(id=PAD, slots=slots, at=PAD_AT, scale=[1, 1, 1])],
                                           frames=[dict(mother=m, opening=o, child=c) for _, m, o, c in panels]))
        subprocess.run([os.environ.get('NODE', 'node'), str(HERE/'board.cjs'), str(work/'job.json')], check=True)
        out = {}
        for i in range(len(panels)):
            for v in VIEWS:
                image = Image.frombytes('RGBA', size, (work/f"{i}-{v['name']}.rgba").read_bytes()); flat = Image.new('RGB', size, P.REVIEW_BG); flat.paste(image, (0, 0), image); out[i, v['name']] = flat
        return out


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter); ap.add_argument('--only', type=int, nargs='+'); ap.add_argument('--columns', type=int, default=5)
    args = ap.parse_args(); chosen = [(n, p) for n, p in enumerate(PANELS, 1) if not args.only or n in args.only]
    size, bar = (440, 380), 36; pictures = draw([p for _, p in chosen], size); w, h = size; columns = min(args.columns, len(chosen)); rows = math.ceil(len(chosen)/columns)
    sheet = Image.new('RGB', (columns*(w+8)-8, rows*(2*h+bar+14)), '#fff'); pen = ImageDraw.Draw(sheet)
    for i, (n, (text, *_)) in enumerate(chosen):
        x, y = i % columns*(w+8), i//columns*(2*h+bar+14); pen.text((x+6, y+4), f'{n} {text}', font=P.font(21), fill='#222')
        for k, v in enumerate(VIEWS): sheet.paste(pictures[i, v['name']], (x, y+bar+k*(h+2)))
    sheet.save(OUT/'board.png'); print(OUT/'board.png', sheet.size)


if __name__ == '__main__':
    main()
