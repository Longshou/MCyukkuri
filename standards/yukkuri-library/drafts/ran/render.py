"""Offline model turnarounds and a temporary joint exercise for comparing two rigs."""
import argparse
from io import BytesIO
import json
from math import cos, pi
from pathlib import Path
from tempfile import TemporaryDirectory

from PIL import Image, ImageDraw

from author import OUT, shape
from adult_sheets import HAT, PAPER, ROOT, RENDER, hat_detail, read, sheet as comparison, text
from adult_study import standard

OUTPUT = ROOT / '.local/previews/ran-seals'
ACCENT = '#4b548a'


def exercise(model, solo):
    """Match the reach of the old rigid sweep with a tip-led wave. Only the preview gets keys."""
    names = {b['name']: i for i, b in enumerate(model['bones'])}
    tracks = []
    beats = [(0, 0), (.58, 1), (1.36, -.92), (2.12, .35), (2.63, 0)]
    for root, chain in shape.CHAINS.items():
        if solo and root != 'tail_0':
            continue
        x = shape.LOCK_PIVOTS[root][0]
        # The lowest pair starts close to the floor, especially when swung from the root.
        swing = 1 if solo else .64 - .046*x*x
        bends = (0, .5, 2, 5, 8, 14, 20) if chain[-1] in names else (15,)
        for k, angle in enumerate(bends):
            if not angle:
                continue
            delay = .14 + .04*x + .045*(len(bends)-1-k)
            keys = []
            for (t, a), (u, b) in zip(beats, beats[1:]):
                for step in range(12):
                    q = step/12
                    turn = a+(b-a)*(.5-.5*cos(pi*q))
                    keys.append([delay+t+(u-t)*q, 0, 0, angle*swing*turn])
            keys.append([delay+beats[-1][0], 0, 0, 0])
            tracks.append(dict(bone=names[chain[k]], channel='rotation', keys=keys))
    return dict(duration=3.2, loop=False, tracks=tracks)


def compare_tails(rev, tmp):
    from preview import encode_video

    output = ROOT/'.local/previews/ran-tail'
    output.mkdir(exist_ok=True, parents=True)
    models = {}
    for label, ref in [('old', rev), ('new', None)]:
        data = json.loads(read(OUT/'runtime.model.json', ref))
        atlas = Image.open(BytesIO(read(OUT/'ran.png', ref))).convert('RGBA')
        models[label] = (data, atlas)

    def frames():
        for solo, title in [(True, '中尾近看'), (False, '九尾背面')]:
            take = {}
            for label, (data, atlas) in models.items():
                parts = [p for p in data['parts'] if not solo or p['name'].startswith('tail_0')]
                clips = dict(idle=data['clips']['idle'], bend=exercise(data, solo))
                take[label] = (dict(data, parts=parts, clips=clips, expression_patches={}), atlas)
            jobs = [dict(key=label, action='bend', t=i/30, az=pi, el=.09,
                         span=8.3 if solo else 11.4, cy=9.45 if solo else 8, file=f'{label}{i}')
                    for label in take for i in range(96)]
            tiles = RENDER(take, jobs, (720, 490), tmp)
            canvas = Image.new('RGB', (1440, 620), PAPER)
            text(canvas, 44, 22, '八云蓝种  /  '+title, 32, bold=True)
            draw = ImageDraw.Draw(canvas)
            draw.line((44, 80, 1396, 80), fill=ACCENT, width=2)
            draw.line((720, 105, 720, 585), fill='#d6d6d2', width=2)
            text(canvas, 44, 98, '原版    整条绕尾根转动', 23)
            text(canvas, 764, 98, '新版    尾根固定，尾尖带动中段', 23, ACCENT, True)
            for i in range(96):
                frame = canvas.copy()
                for j, label in enumerate(take):
                    tile = tiles[f'{label}{i}']
                    frame.paste(tile, (720*j, 130), tile)
                yield frame

    path = output/'九尾关节对照.mp4'
    encode_video(frames(), path, 30)
    print(path)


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
    parser.add_argument('--tails', action='store_true', help='compare the tail rig with --before-rev')
    args = parser.parse_args()
    scratch = ROOT/'.local/tmp'
    scratch.mkdir(exist_ok=True, parents=True)
    if args.tails:
        if not args.before_rev:
            parser.error('--tails needs --before-rev')
        with TemporaryDirectory(dir=scratch, prefix='ran-tail-') as d:
            compare_tails(args.before_rev, Path(d))
        raise SystemExit
    OUTPUT.mkdir(exist_ok=True, parents=True)
    if args.before_rev:
        comparison(OUTPUT/'00-帽饰对照.png', '八云蓝种', 'RAN    /    帽冠与符纸',
                   [('上一版', OUT, args.before_rev), ('新版 · 帽面短符与浅蓝穗子', OUT, None)],
                   [('正面', 'neutral', True, 0, .035), ('斜前', 'neutral', True, .60, .18),
                    ('正侧', 'neutral', True, pi/2, .07)], 12.90, 8.50, ACCENT)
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
