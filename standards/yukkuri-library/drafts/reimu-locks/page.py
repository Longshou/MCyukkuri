"""The comparison page of the draft locks: .local/previews/reimu-locks-r1/ of the main checkout, today beside A, B and C.

Every column is drawn by the same renderer with the same cameras and light; run build.py first."""
from concurrent.futures import ThreadPoolExecutor
import json

from PIL import Image

import shots
from shots import preview

TOPIC = 'reimu-locks-r1'
OUT = preview.OUT/TOPIC
BIG = 900, 780
STILLS = (('front', '正面'), ('three', '斜前方'), ('side', '侧面'), ('back', '背面'), ('root', '发根近景'), ('lock', '整条近景'))
AGES = ((1, '成体'), (.5, '子油'), (.2, '赤油'))
FILM = (('hop', 'hop', 2.4), ('rump_dance', None, 2.4), ('side_bend', None, 2.35))   # hop, dance, tilt
FPS, FILM_SIZE = 20, (560, 460)
shots.VIEWS['film'] = 34, 8, (0, 6.2, 0), 9.6
# one camera for the three ages, so the sizes compare (render() scales a camera with the body)
shots.VIEWS.update({f'age{scale}': (32, 7, (0, 5.4/scale, 0), 8.2/scale) for scale, _ in AGES})
DESIGNS = (
    ('today', '现在', '两根细方柱叠在一起，发根缩在刘海后面，从侧面能看到露出的皮肤。'),
    ('A', 'A　层层收束', '发根最厚。三层发束像瓦片一样一层压一层，往下越收越窄，最后进纸筒。方块最少，最干净；筒下是两绺平头发尾。'),
    ('B', 'B　扇形发根', '发根沿着鬓角铺成扇形，往下聚拢；外面再斜着搭一缕，从后面绕到前面。侧面看最宽，正面和 A 差得不多。'),
    ('C', 'C　错落发绺', '一把细长的发绺并排垂下，中间有缝，每一绺剪在不同高度；筒下的发梢最蓬。丝缕感最强。'),
)


def stills(design):
    for (view, _), (image,) in zip(STILLS, shots.render(design, views=[v for v, _ in STILLS], size=BIG)):
        shots.on_paper(image).save(OUT/f'{design}-{view}.png', optimize=True)
    row = Image.new('RGB', (1080, 330), preview.REVIEW_BG)
    draw = preview.ImageDraw.Draw(row)
    for i, (scale, name) in enumerate(AGES):
        (image,), = shots.render(design, views=[f'age{scale}'], size=(360, 330), scale=scale)
        row.paste(image, (360*i, 0), image)
        draw.text((360*i+10, 6), name, font=preview.font(22), fill='#222')
    row.save(OUT/f'{design}-ages.png', optimize=True)


def film(design):
    frames = []
    for clip, motion, seconds in FILM:
        times = [i/FPS for i in range(round(seconds*FPS))]
        duration = preview.resolved_clip(shots.ROOT, 'reimu', clip)['duration']
        (whole,) = shots.render(design, clip, [t % duration for t in times], times, motion, 1, ['film'], FILM_SIZE, 1/FPS)
        frames += [shots.on_paper(image) for image in whole]
    preview.encode_video(frames, OUT/f'{design}.mp4', FPS)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(3) as pool:
        list(pool.map(lambda job: job[0](job[1]), [(work, d[0]) for work in (film, stills) for d in DESIGNS]))
    cell = lambda html: '<td>'+html+'</td>'
    shown = lambda d, view: cell(f'<a href="{d}-{view}.png" target="_blank"><img src="{d}-{view}.png" loading="lazy"></a>')
    rows = ['<tr><th></th>'+''.join(f'<th><h2>{name}</h2><p>{text}</p></th>' for _, name, text in DESIGNS)+'</tr>']
    rows += [f'<tr><td class="n">{label}</td>'+''.join(shown(d[0], view) for d in DESIGNS)+'</tr>' for view, label in STILLS[:3]+STILLS[4:]]
    rows.append('<tr><td class="n">动起来<br><small>跳、摇臀、侧倾</small></td>'+''.join(cell(f'<video autoplay loop muted playsinline controls src="{d[0]}.mp4"></video>') for d in DESIGNS)+'</tr>')
    rows += [f'<tr><td class="n">{label}</td>'+''.join(shown(d[0], view) for d in DESIGNS)+'</tr>' for view, label in (('back', '背面'), ('ages', '成体、子油、赤油<br><small>同一比例</small>'))]
    (OUT/'index.html').write_text(f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
<title>灵梦鬓发：三种做法挑一种</title><style>{preview.REVIEW_STYLE}
body{{margin:16px}}table{{width:100%;table-layout:fixed}}th,td{{padding:4px;vertical-align:top}}th:first-child,td.n{{width:72px;vertical-align:middle}}
th p{{text-align:left;font-size:15px;min-height:5em}}th h2{{margin:8px 0 2px}}img,video{{width:100%;height:auto;image-rendering:auto}}</style>
<h1>灵梦鬓发：三种做法挑一种</h1>
<p>鬓发要不要换、换成哪一种？三种都只用方块，纸筒的位置、骨骼和发梢带头的动法都没变。点图可看大图。</p>
<p><b>我推荐 C</b>：竖着的发绺和缝最像头发，不再是一整根方柱，发根也接上了。想要发根最厚、方块最少，就选 A。</p>
<table>{''.join(rows)}</table>
<p>这一页只是对比，游戏里的模型还没有改；选定后再铺到灵梦的各种体型。</p></html>''', encoding='utf-8')
    preview.write_json(OUT/'questions.json', [
        dict(q='鬓发用哪一种？', options=['A', 'B', 'C', '都不行'], recommended=2),
        dict(q='发根够厚实吗？', options=['可以', '还要更厚', '太厚'])])
    print(json.dumps(sorted(p.name for p in OUT.iterdir()), ensure_ascii=False))


if __name__ == '__main__':
    main()
