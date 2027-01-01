"""Offline model turnarounds. All views on a sheet share one scale."""
import argparse
from math import pi
from pathlib import Path
from tempfile import TemporaryDirectory

from PIL import Image, ImageDraw

from author import OUT
from adult_sheets import HAT, PAPER, ROOT, RENDER, hat_detail, sheet as comparison, text
from adult_study import standard

OUTPUT = ROOT / '.local/previews/ran-seals'
ACCENT = '#4b548a'


def sheet(filename, title, views, tmp):
    model = standard.read(OUT/'runtime.model.json')
    models, jobs = {}, []
    for i, (_, face, hat, az, el) in enumerate(views):
        key = face+str(hat)
        parts = [p for p in model['parts'] if hat or not p['name'].startswith(HAT)]
        texture = 'ran' if face == 'neutral' else face
        models[key] = ({**model, 'parts': parts}, Image.open(OUT/(texture+'.png')).convert('RGBA'))
        jobs.append(dict(key=key, az=az, el=el, span=16, cy=8.5, file=str(i)))
    tiles = RENDER(models, jobs, (720, 600), tmp)
    canvas = Image.new('RGB', (1812, 1130), PAPER)
    draw = ImageDraw.Draw(canvas)
    text(canvas, 48, 23, '八云蓝种', 42, bold=True)
    text(canvas, 265, 39, 'RAN     /     '+title, 23, ACCENT)
    draw.line((48, 100, 1764, 100), fill=ACCENT, width=2)
    for i, (label, *_) in enumerate(views):
        x, y = 18+592*(i%3), 115+500*(i//3)
        tile = tiles[str(i)]
        box = tile.getbbox()
        assert box[0] and box[1] and box[2] < tile.width and box[3] < tile.height, label
        tile = tile.crop(box)
        canvas.paste(tile, (x+(592-tile.width)//2, y+(431-tile.height)//2), tile)
        text(canvas, x+35, y+443, f'{i+1:02}', 19, ACCENT, True)
        text(canvas, x+83, y+438, label, 24)
    canvas.save(OUTPUT/filename)
    print(OUTPUT/filename)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--before-rev')
    args = parser.parse_args()
    OUTPUT.mkdir(exist_ok=True, parents=True)
    if args.before_rev:
        comparison(OUTPUT/'00-帽饰对照.png', '八云蓝种', 'RAN    /    帽冠与符纸',
                   [('上一版', OUT, args.before_rev), ('新版 · 帽面短符与浅蓝穗子', OUT, None)],
                   [('正面', 'neutral', True, 0, .035), ('斜前', 'neutral', True, .60, .18),
                    ('正侧', 'neutral', True, pi/2, .07)], 12.90, 8.50, ACCENT)
    scratch = ROOT/'.local/tmp'
    scratch.mkdir(exist_ok=True, parents=True)
    with TemporaryDirectory(dir=scratch, prefix='ran-') as d:
        sheet('01-九尾成体.png', '特殊油库里 · 九尾成体', [
            ('正面', 'neutral', True, 0, .035), ('斜前', 'neutral', True, .60, .18),
            ('正侧', 'neutral', True, pi/2, .07), ('背面', 'neutral', True, pi, .08),
            ('斜后', 'neutral', True, 2.50, .32), ('俯视', 'neutral', True, -.26, 1.05)], Path(d))
        sheet('02-狐耳与表情.png', '狐耳与表情', [
            ('摘帽 · 正面', 'neutral', False, 0, .04), ('摘帽 · 斜前', 'neutral', False, -.68, .21),
            ('摘帽 · 侧面', 'neutral', False, pi/2, .14), ('得意', 'smug', True, .25, .13),
            ('闭眼笑', 'closed_smile', True, -.43, .04), ('开口笑', 'open_smile', True, 0, .13)], Path(d))
    hat_detail(OUTPUT/'03-符咒.png', OUT, '八云蓝种  /  符咒',
               '短符分贴在帽冠前方和侧后方，纸尾略微翘起。耳套尖端垂着浅蓝色穗子。', ACCENT, azimuth=.26)
