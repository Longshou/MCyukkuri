"""按客户端的部件取舍与配色离线渲染普通种的同机位对照。"""
import argparse
from math import radians
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
ROOT = LIB.parents[1]
sys.path.insert(0, str(ROOT / 'scripts'))
import preview

OUTPUT = preview.SHARED / '.local/previews/ordinary-looks-work'
LOOK = ROOT / 'src/main/java/io/github/longshou/mcyukkuri/pose/IndividualLook.java'
FORMS = {
    # Title, framing radius, centre height, second camera azimuth.
    'chen': ('橙种  /  黑尾白尖与帽饰', 8.85, 6.45, -44),
    'reimu': ('灵梦  /  鬓发与蝴蝶结', 7.95, 6.8, -32),
    'marisa': ('魔理沙  /  单辫与帽带', 11.0, 10.1, 32),
    'alice': ('爱丽丝  /  刘海与发箍', 7.0, 5.65, -35),
    'patchouli': ('帕秋莉  /  发带与睡帽', 9.7, 7.5, -34),
    'myon': ('妖梦  /  短发与黑结', 7.4, 6.2, -34),
}
SIZE = (480, 390)


def swatches(model, parts, tmp):
    result = subprocess.run(['java', '-cp', tmp, 'PreviewTint', model], check=True, text=True,
                            stdout=subprocess.PIPE, input=''.join(p['name']+'\n' for p in parts))
    return [tuple(map(int, line.split())) for line in result.stdout.splitlines()]


def views(model, mesh, tints, tmp):
    # Use preview.raster's atlas tinting. Each batch keeps the original UVs, normals and winding.
    parts, slots, palette = [], [], {}
    for part, color in zip(mesh['parts'], tints, strict=True):
        if part.get('anatomy') or color == 0:
            continue
        slots.append(palette.setdefault(color, len(palette)))
        parts.append(part)
    file = tmp / 'rest.json'
    preview.write_json(file, dict(parts=parts, vertices=mesh['vertices']))
    actor, textures = preview.actor(model, None, 'idle', [0, 0, 0])
    actor.update(prop=True, path=str(file), slots=slots)
    atlas = [(textures[0][0], tuple(c.to_bytes(3, 'big')), [0, 0], [1, 1]) for c in palette]
    _, radius, y, turn = FORMS[model]
    poses = [(0, 5, [0, y, 0]), (turn, 12, [0, y, 1.8 if model == 'chen' else 0])]
    if model == 'chen':
        poses.append((126, 29, [0, 8.4, 3.3]))
    cameras = [dict(az=radians(az), el=radians(el), center=center, radius=radius) for az, el, center in poses]
    return [frames[0] for frames in preview.raster(ROOT, [actor], atlas, [0], tmp, SIZE, (0, 5), 'node',
                                                  dict(views=cameras))]


def sheet(model, columns):
    w, h = SIZE
    paper = Image.new('RGB', (len(columns)*w+80, len(columns[0])*h+175), '#d2dee5')
    d = ImageDraw.Draw(paper)
    accent = '#226755'
    ink = '#222c36'

    def label(x, y, text, size, color=ink, bold=False, anchor='lm'):
        font = ImageFont.truetype('C:/Windows/Fonts/msyh'+('bd' if bold else '')+'.ttc', size)
        d.text((x, y), text, font=font, fill=color, anchor=anchor)

    label(49, 52, FORMS[model][0], 36, ink, True)
    label(paper.width-49, 53, '正面　·　斜前' + ('　·　斜后' if model == 'chen' else ''), 22, accent, anchor='rm')
    d.line((49, 92, paper.width-49, 92), fill=accent, width=2)
    headings = ['基础款', 'A　暖色', 'B　冷色']
    if model == 'chen':
        headings.insert(0, '改前　棕尾')
    for i, (heading, group) in enumerate(zip(headings, columns, strict=True)):
        x = 40 + i*w
        label(x+w//2, 139, heading, 28, accent if i else ink, True, 'mm')
        for j, image in enumerate(group):
            x0, y0, x1, y1 = image.getbbox()
            if not (x0 and y0 and x1 < w and y1 < h):
                raise ValueError(f'Mesh cut off in view {j}: {image.getbbox()}')
            paper.paste(image, (x+(w-x1-x0)//2, 163+j*(h-20)+(h-y1-y0)//2), image)
    OUTPUT.mkdir(exist_ok=True, parents=True)
    out = OUTPUT / (model+'-compare.png')
    paper.save(out)
    print(out)


if __name__ == '__main__':
    # The library loader also applies the live placement_fit corrections.
    entry = runpy.run_path(str(LIB/'body-standard/features/alice-hakkei/preview.py'))['entry']
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model', nargs='+', choices=FORMS, default=['chen'])
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(dir=preview.SHARED/'.local/tmp', prefix='ordinary-looks-') as folder:
        work = Path(folder)
        subprocess.run(['javac', '-proc:none', '-d', work, LOOK, HERE / 'PreviewTint.java'], check=True)
        for model in args.model:
            mesh, _ = entry(model)
            palettes = list(zip(*swatches(model, mesh['parts'], work)))
            if model == 'chen':
                palettes.insert(0, [0xffffff]*len(mesh['parts']))
            sheet(model, [views(model, mesh, colors, work) for colors in palettes])
