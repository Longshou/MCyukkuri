"""Side-by-side model sheets using the library's offline orthographic renderer."""
from io import BytesIO
import json
from pathlib import Path
import runpy
import subprocess
import tempfile

from PIL import Image, ImageDraw, ImageFont

from adult_study import HAT, LIB

ROOT = LIB.parents[1]
RENDER = runpy.run_path(str(LIB / 'body-standard/features/alice-hakkei/preview.py'))['render']
PAPER = '#f6f4ee'
INK = '#233046'


def text(canvas, x, y, label, size, fill=INK, bold=False):
    font = ImageFont.truetype('C:/Windows/Fonts/msyh'+('bd' if bold else '')+'.ttc', size)
    ImageDraw.Draw(canvas).text((x, y), label, font=font, fill=fill)


def read(path, rev):
    if not rev:
        return path.read_bytes()
    name = path.relative_to(ROOT).as_posix()
    return subprocess.run(['git', 'show', rev+':'+name], cwd=ROOT, check=True,
                          stdout=subprocess.PIPE).stdout


def sheet(path, title, subtitle, rows, columns, span, cy, accent):
    """Rows share a scale. Each column supplies its own angle, expression and hat visibility."""
    models, jobs = {}, []
    size = (490, 395)
    for i, (_, out, rev) in enumerate(rows):
        model = json.loads(read(out/'runtime.model.json', rev))
        for j, (_, face, hat, az, el) in enumerate(columns):
            key = str(i)+face+str(hat)
            if key not in models:
                parts = [p for p in model['parts'] if hat or not p['name'].startswith(HAT)]
                file = model['id'] if face == 'neutral' else face
                texture = Image.open(BytesIO(read(out/(file+'.png'), rev))).convert('RGBA')
                models[key] = ({**model, 'parts': parts}, texture)
            jobs.append(dict(key=key, az=az, el=el, span=span, cy=cy, file=f'{i}-{j}'))
    temp = ROOT/'.local/tmp'
    temp.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=temp, prefix='adult-study-') as tmp:
        tiles = RENDER(models, jobs, size, Path(tmp))
    width = 40+500*len(columns)
    canvas = Image.new('RGB', (width, 1050), PAPER)
    draw = ImageDraw.Draw(canvas)
    text(canvas, 43, 20, title, 42, bold=True)
    text(canvas, width-50-draw.textlength(subtitle, font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 23)),
         38, subtitle, 23, accent)
    draw.line((42, 96, width-42, 96), fill=accent, width=2)
    for j, (label, *_) in enumerate(columns):
        text(canvas, 43+j*500, 108, label, 22, '#5a646d')
    for i, (label, *_) in enumerate(rows):
        y = 151+i*449
        text(canvas, 43, y-6, label, 24, accent, True)
        for j in range(len(columns)):
            tile = tiles[f'{i}-{j}']
            canvas.paste(tile, (25+j*500, y+30), tile)
        if i == 0:
            draw.line((42, y+436, width-42, y+436), fill='#d6d6d2', width=2)
    path.parent.mkdir(exist_ok=True, parents=True)
    canvas.save(path)
    print(path)


def hat_detail(path, out, title, caption, accent, azimuth=.55):
    """Isolate the removable group at high magnification, including its real attachment."""
    model = json.loads((out/'runtime.model.json').read_bytes())
    model['parts'] = [p for p in model['parts'] if p['name'].startswith(HAT)]
    texture = Image.open(out/(model['id']+'.png')).convert('RGBA')
    jobs = [dict(key='cap', az=az, el=el, span=7.2, cy=12.4, file=str(i))
            for i, (az, el) in enumerate(((azimuth, .18), (1.570796, .015)))]
    with tempfile.TemporaryDirectory(dir=ROOT/'.local/tmp', prefix='hat-') as tmp:
        tiles = RENDER({'cap': (model, texture)}, jobs, (960, 640), Path(tmp))
    canvas = Image.new('RGB', (1800, 785), '#e2e8ee')
    text(canvas, 50, 26, title, 40, bold=True)
    text(canvas, 50, 96, caption, 24, accent)
    ImageDraw.Draw(canvas).line((50, 156, 1750, 156), fill=accent, width=2)
    for i, label in enumerate(('斜前', '正侧')):
        tile = tiles[str(i)]
        tile = tile.crop(tile.getbbox())
        canvas.paste(tile, (470+875*i-tile.width//2, 435-tile.height//2), tile)
        text(canvas, 446+875*i, 710, label, 24, accent)
    canvas.save(path)
    print(path)


if __name__ == '__main__':
    import argparse

    parser = argparse.ArgumentParser(description='Compare makeup on the two special adults.')
    parser.add_argument('--before-rev', required=True)
    before = parser.parse_args().before_rev
    output = ROOT / '.local/previews/special-makeup'
    front = ('正面', 'neutral', True, 0, .02)
    for name, title, style, folder, accent, views in [
        ('01-幽幽子', '幽幽子种', '樱粉眼影与梅色眼线', 'yuyuko/output/yuyuko_waves', '#994661',
         [front, ('想吃', 'open_drool', True, -.24, .105), ('咀嚼', 'chewing_closed', True, .27, .08),
          ('满足', 'satisfied', True, .12, .05)]),
        ('02-八云蓝', '八云蓝种', '琥珀眼影与朱色眼尾', 'ran/output', '#ab5024',
         [front, ('得意', 'smug', True, .24, .105), ('开口笑', 'open_smile', True, -.23, .08),
          ('闭眼笑', 'closed_smile', True, -.12, .05)])]:
        out = LIB / 'drafts' / folder
        sheet(output/(name+'.png'), title, style, [('素颜', out, before), ('上妆后', out, None)],
              views, 5.1, 4.65, accent)
