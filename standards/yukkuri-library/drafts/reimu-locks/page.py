"""The page of the new side locks: .local/previews/reimu-locks-r3/ of the main checkout. First the new lock below the pictures it is made after,
then one figure under the other, in each today's lock on the left and the new one on the right, by one renderer, camera and light. Also the
overview for the lead, .local/refactor/shots/locks-r3-overview.png. Run build.py first; page.py [pictures|swing|hop|struggle ...] makes only these."""
from concurrent.futures import ThreadPoolExecutor
import json
import subprocess
import sys

from PIL import Image

import beside as pictures
import shots
import struggle
from shots import preview

TOPIC = 'reimu-locks-r3'
OUT = preview.OUT/TOPIC
OVERVIEW = preview.OUT.parent/'refactor/shots/locks-r3-overview.png'
SIDES = ('today', '现在'), ('new', '新的')
STILL, FILM, FPS = (900, 760), (720, 620), 30
shots.VIEWS['near'] = 38, 4, (6.9, 3.7, -3.6), 4.2
STILLS = (('three', '整体，斜前方'), ('front', '整体，正面'), ('side', '整体，侧面'), ('back', '整体，背面'), ('near', '近景：从头发到发梢'))
FILMS = (('swing', '轻轻摆：左右歪身子、转身', (('side_bend', None, 2.36), ('idle', 'turn', 3.4))), ('hop', '跳', (('hop', 'hop', 3.2),)))
HANDS = 'struggle', '被双手捏住时挣扎'


def beside(images):
    """Both sides in one picture, each under its name."""
    w, h = images[0].size
    sheet = Image.new('RGB', (2*w, h))
    for i, (image, (_, name)) in enumerate(zip(images, SIDES)):
        sheet.paste(image if image.mode == 'RGB' else shots.on_paper(image), (i*w, 0))
        preview.ImageDraw.Draw(sheet).text((i*w+18, 12), name, font=preview.font(34), fill='#222', stroke_width=3, stroke_fill=preview.REVIEW_BG)
    return sheet


def stills():
    views = [view for view, _ in STILLS]
    taken = [shots.render(design, views=views, size=STILL) for design, _ in SIDES]
    for i, view in enumerate(views):
        beside([side[i][0] for side in taken]).save(OUT/f'{view}.png', optimize=True)


def compared():
    """The new lock below three of the chosen pictures, and the overview: crops above, the model below them, whole and near."""
    with ThreadPoolExecutor(3) as pool:
        three, whole, near = pool.map(lambda a: pictures.sheet('new', *a), (((0, 2, 4), 'lock', (560, 520)), ((0, 1, 2, 4, 7, 14), 'whole', (420, 400)), ((0, 1, 2, 4, 7, 14), 'lock', (420, 400))))
    three.save(OUT/'pictures.png', optimize=True)
    sheet = Image.new('RGB', (whole.width, whole.height+near.height))
    sheet.paste(whole, (0, 0))
    sheet.paste(near, (0, whole.height))
    sheet.save(OVERVIEW, optimize=True)


def film(name, plays):
    frames = []
    for clip, motion, seconds in plays:
        times = [i/FPS for i in range(round(seconds*FPS))]
        duration = preview.resolved_clip(shots.ROOT, 'reimu', clip)['duration']
        both = [shots.render(design, clip, [t % duration for t in times], times, motion, 1, ['film'], FILM, 1/FPS)[0] for design, _ in SIDES]
        frames += [beside(pair) for pair in zip(*both)]
    preview.encode_video(frames, OUT/f'{name}.mp4', FPS)


def hands():
    sides = []
    for design, _ in SIDES:
        path = struggle.build.OUT/f'struggle-{design}.mp4'
        struggle.film(design, path, 1, 4, 1, 'reimu:1:bold:front:squeezed_frown:3')
        raw = subprocess.run([str(struggle.FFMPEG), '-loglevel', 'error', '-i', str(path), '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-'], capture_output=True, check=True).stdout
        size = 480*480*3
        sides.append([Image.frombytes('RGB', (480, 480), raw[k:k+size]).resize((720, 720), Image.Resampling.LANCZOS) for k in range(0, len(raw), size)])
    preview.encode_video([beside(pair) for pair in zip(*sides)], OUT/f'{HANDS[0]}.mp4', FPS)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    jobs = {'pictures': lambda: (stills(), compared()), HANDS[0]: hands, **{name: (lambda n=name, p=plays: film(n, p)) for name, _, plays in FILMS}}
    for name in sys.argv[1:] or jobs:
        jobs[name]()
    picture = lambda view, label: f'<figure><img src="{view}.png" alt="{label}"><figcaption>{label}</figcaption></figure>'
    clip = lambda name, label: f'<figure><video src="{name}.mp4" controls loop muted autoplay playsinline></video><figcaption>{label}</figcaption></figure>'
    (OUT/'index.html').write_text(f'''<!doctype html>
<html lang="zh-CN">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width">
<title>灵梦鬓发：照你选的画做</title>
<style>
body{{font:17px/1.6 system-ui,"Microsoft YaHei",sans-serif;max-width:1100px;margin:24px auto;padding:0 20px;background:#fff;color:#222}}
h1{{font-size:24px;margin-bottom:8px}}
h2{{font-size:19px;margin-top:34px;border-top:2px solid #e2e6ee;padding-top:14px}}
figure{{margin:14px 0 24px}}
video,img{{display:block;width:100%;height:auto;border:1px solid #d5dae3;border-radius:6px}}
figcaption{{font-weight:600;margin-top:6px;color:#333}}
</style>
<h1>灵梦鬓发：照你选的画做</h1>
<p>看了你选作造型的十五格灵梦。画里的鬓发都是一只红袖子，从刘海和侧发之间的头发底下出来，上窄下宽，下口一圈花边；发梢从花边里鼓出来，是一整团，末端收成几个尖。</p>
<p>上一版错在：红筒上面露出一大截黑发，红筒太短，发梢散成一根根细条。这一版按画重做。</p>
<h2>1. 和画放在一起</h2>
{picture('pictures', '上面是画，下面是新的，同一个角度')}
<h2>2. 整体</h2>
<p>下面每张图、每段视频都是左边现在、右边新的。</p>
{chr(10).join(picture(*s) for s in STILLS[:4])}
<h2>3. 近景</h2>
{picture(*STILLS[4])}
<h2>4. 动起来</h2>
<p>红袖子是软的，会跟着弯。</p>
{chr(10).join(clip(name, label) for name, label, _ in FILMS)}
{clip(*HANDS)}
<p>挣扎的动作这次没有改，只换了鬓发。现在只做了成体灵梦的样品，游戏里还没有换。</p>
</html>
''', encoding='utf-8')
    print(json.dumps({p.name: p.stat().st_size for p in sorted(OUT.iterdir())}, ensure_ascii=False))


if __name__ == '__main__':
    main()
