"""Offline model sheets for the standard preview collection."""
import argparse
from math import pi
from pathlib import Path
import runpy
import tempfile

from PIL import Image, ImageDraw, ImageFont

from author import OUT
from adult_study import HAT, LIB, standard
import adult_sheets

ROOT = LIB.parents[1]
OUTPUT = ROOT / '.local/previews/nitori-refined'
RENDER = runpy.run_path(str(LIB / 'body-standard/features/alice-hakkei/preview.py'))['render']
PAPER = '#f4f3e9'
INK = '#183f3c'


def text(image, x, y, label, size, fill=INK, bold=False):
    font = ImageFont.truetype('C:/Windows/Fonts/msyh'+('bd' if bold else '')+'.ttc', size)
    ImageDraw.Draw(image).text((x, y), label, font=font, fill=fill)


def sheet(title, rows, tmp):
    size = 500, 400
    models = {}
    jobs = []
    model = standard.read(OUT/'runtime.model.json')
    for i, (_, face, hat, az, el) in enumerate(rows):
        key = face+str(hat)
        parts = [p for p in model['parts'] if hat or not p['name'].startswith(HAT)]
        filename = 'nitori.png' if face == 'neutral' else face+'.png'
        models[key] = ({**model, 'parts': parts}, Image.open(OUT/filename).convert('RGBA'))
        jobs.append(dict(key=key, az=az, el=el, span=8.85, cy=6.07, file=str(i)))
    tiles = RENDER(models, jobs, size, tmp)
    image = Image.new('RGB', (1560, 1020), PAPER)
    d = ImageDraw.Draw(image)
    text(image, 46, 25, '荷取种', 39, bold=True)
    text(image, 204, 39, 'NITORI    /    '+title, 22, '#41756b')
    d.line((45, 98, 1515, 98), fill='#b7ccc2', width=2)
    for i, (label, *_) in enumerate(rows):
        x, y = 30+500*(i%3), 110+445*(i//3)
        tile = tiles[str(i)]
        image.paste(tile, (x,y), tile)
        text(image, x+28, y+384, f'{i+1:02}', 19, '#448473', True)
        text(image, x+70, y+379, label, 24)
    return image


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--before-rev')
    args = parser.parse_args()
    OUTPUT.mkdir(exist_ok=True, parents=True)
    if args.before_rev:
        adult_sheets.sheet(OUTPUT/'00-精修对比.png', '荷取种', 'NITORI    /    无背包成体',
                           [('初版', OUT, args.before_rev), ('精修', OUT, None)],
                           [('正面', 'neutral', True, 0, .025), ('斜前', 'neutral', True, .61, .23),
                            ('帽冠与双束', 'neutral', True, -.72, .67)], 8.9, 6.1, '#23715d')
    temp_root = ROOT/'.local/tmp'
    temp_root.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=temp_root, prefix='nitori-') as tmp:
        sheet('成体造型', [
            ('正面', 'neutral', True, 0, .04), ('斜前', 'neutral', True, .68, .22),
            ('正侧', 'neutral', True, pi/2, .065), ('背面', 'neutral', True, pi, .12),
            ('斜后', 'neutral', True, 2.39, .31), ('俯视', 'neutral', True, -.42, .94)],
            Path(tmp)).save(OUTPUT/'01-成体.png')
        sheet('发型与表情', [
            ('摘帽 · 正面', 'neutral', False, 0, .09), ('摘帽 · 斜侧', 'neutral', False, -.86, .32),
            ('摘帽 · 发顶', 'neutral', False, 2.63, .75), ('低视角', 'neutral', True, -.31, -.12),
            ('闭眼笑', 'closed_smile', True, .30, .08), ('生气', 'angry', True, -.44, .21)],
            Path(tmp)).save(OUTPUT/'02-摘帽与表情.png')
    print(OUTPUT)


if __name__ == '__main__':
    main()
