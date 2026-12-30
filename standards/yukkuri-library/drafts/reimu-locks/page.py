"""The review page of the new side locks: .local/previews/reimu-locks-r2/ of the main checkout. One figure under the other, in each
today's lock on the left and the new one on the right, by one renderer, camera and light. Run build.py first."""
import json
import subprocess

from PIL import Image

import shots
import struggle
from shots import preview

TOPIC = 'reimu-locks-r2'
OUT = preview.OUT/TOPIC
SIDES = ('today', '现在'), ('new', '新的')
STILL, FILM, FPS = (900, 760), (720, 620), 30
shots.VIEWS['tuft'] = 38, 2, (6.9, 1.7, -3.5), 2.6
STILLS = (('three', '整体，斜前方'), ('front', '整体，正面'), ('side', '整体，侧面'), ('back', '整体，背面'), ('root', '发根近景：从头发到纸筒'), ('tuft', '发梢近景：纸筒下面'))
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
    stills()
    for name, _, plays in FILMS:
        film(name, plays)
    hands()
    picture = lambda view, label: f'<figure><img src="{view}.png" alt="{label}"><figcaption>{label}</figcaption></figure>'
    clip = lambda name, label: f'<figure><video src="{name}.mp4" controls loop muted autoplay playsinline></video><figcaption>{label}</figcaption></figure>'
    (OUT/'index.html').write_text(f'''<!doctype html>
<html lang="zh-CN">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width">
<title>灵梦鬓发：关节更多、过渡自然、发梢蓬松</title>
<style>
body{{font:17px/1.6 system-ui,"Microsoft YaHei",sans-serif;max-width:1100px;margin:24px auto;padding:0 20px;background:#fff;color:#222}}
h1{{font-size:24px;margin-bottom:8px}}
h2{{font-size:19px;margin-top:34px;border-top:2px solid #e2e6ee;padding-top:14px}}
figure{{margin:14px 0 24px}}
video,img{{display:block;width:100%;height:auto;border:1px solid #d5dae3;border-radius:6px}}
figcaption{{font-weight:600;margin-top:6px;color:#333}}
</style>
<h1>灵梦鬓发：关节更多、过渡自然、发梢蓬松</h1>
<p>每张图、每段视频都是左边现在、右边新的。</p>
<p>弯：每边从 7 节加到 10 节，弯起来是一条弧；纸筒不变形，跟着弧走。<br>
发根：几绺头发从刘海边和鬓角后面长出来，一路收窄进纸筒，粗细和颜色跟旁边的头发一样。<br>
发梢：出了纸筒散开成一簇，每绺长短不同。为了留出位置，纸筒短了一点。</p>
<h2>1. 整体</h2>
{chr(10).join(picture(*s) for s in STILLS[:4])}
<h2>2. 发根近景</h2>
{picture(*STILLS[4])}
<h2>3. 发梢近景</h2>
{picture(*STILLS[5])}
<h2>4. 动起来</h2>
{chr(10).join(clip(name, label) for name, label, _ in FILMS)}
{clip(*HANDS)}
<p>现在只做了成体灵梦的样品，游戏里还没有换。你点头后再铺到其他灵梦。</p>
</html>
''', encoding='utf-8')
    preview.write_json(OUT/'questions.json', [
        dict(q='弯起来够软、够灵活吗？', options=['可以', '还是硬', '太软']),
        dict(q='从头发到辫子接得自然吗？', options=['可以', '还不自然']),
        dict(q='发梢的蓬松程度？', options=['可以', '再蓬一点', '太蓬'])])
    print(json.dumps({p.name: p.stat().st_size for p in sorted(OUT.iterdir())}, ensure_ascii=False))


if __name__ == '__main__':
    main()
