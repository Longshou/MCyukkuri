"""Drafts of a drop of sweat at the cheek (user 2026-12-27, reference wiki/art-references/ehentai/images/EH01/008.jpg), for the user's choice.

Each take is drawn like the icons of emotes.py (16x16, the face's own pixels) with the eye and the spot it stands by. `python
cheek_sweat.py <folder>` writes one picture a take: the faces that would keep it on Reimu, Marisa, Remilia and a young Reimu, without
a mark, with today's drop at the temple and with the take. A `slide` too near the eye reads as a tear, so all stand at the outer edge.
A chosen take moves into emotes.py as an icon of its own; what is not chosen is deleted.
"""
from pathlib import Path
from types import SimpleNamespace
import sys, tempfile
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts'))
import preview  # noqa: E402

BLUE = dict(k=(38, 74, 112), x=(70, 132, 176), y=(140, 200, 226), w=(255, 255, 255))
EMPTY = '................'
TAKES = {
    'one': dict(about='一大滴，挂在脸颊外侧', eye='left', spot=(-10, 1),
                rows=['.....k..........', '....kyk.........', '....kyk.........', '...kyyyk........', '...kyyyk........', '..kyyyyyk.......', '..kwyyyyk.......', '.kwwyyyyyk......',
                      '.kwwyyyyyk......', '.kwyyyyyyk......', '.kyyyyyxyk......', '..kyyyxyk.......', '...kkkkk........']),
    'pair': dict(about='一高一低两滴，挂在脸边（最像你给的那张）', eye='left', spot=(-14, -4),
                 rows=['..k.............', '.kyk............', '.kyk.....k......', 'kyyyk...kyk.....', 'kwyyk...kyk.....', 'kwyyk..kyyyk....', 'kyyyk..kyyyk....', '.kkk..kwyyyyk...',
                       '......kwyyyyk...', '......kwyyyyk...', '......kyyyyyk...', '.......kyyyk....', '........kkk.....']),
    'slide': dict(about='一滴从鬓角顺着脸颊滑下来，拖一道水痕', eye='left', spot=(-9, -4),
                  rows=['...y............', '...y............', '...y............', '...yx...........', '...yx...........', '...yx...........', '...yx...........', '...yx...........',
                        '..kyyk..........', '..kyyk..........', '.kwyyyk.........', '.kwyyyk.........', '.kwyyyk.........', '.kyyyyk.........', '..kkkk..........']),
}
FACES = ['confused_small', 'anxious_wait']
SIZE, VIEW, TILE = (720, 720), [0, 5], 220


def icon(take):
    image = Image.new('RGBA', (16, 16))
    for y, row in enumerate(take['rows']):
        assert len(row) == 16, (take['about'], y)
        for x, c in enumerate(row):
            if c != '.':
                image.putpixel((x, y), BLUE[c]+(255,))
    return image


def marked(still, image, row, eyes):
    still, eye, pixel = still.copy(), eyes[row['eye'] == 'right'], sum(e[2]-e[0] for e in eyes)/22
    image = image.resize((round(16*pixel),)*2, Image.Resampling.NEAREST)
    still.paste(image, (round(eye[0]+(row['spot'][0]-2)*pixel), round(eye[1]+(row['spot'][1]-1)*pixel)), image)
    return still


def cut(still, eyes, young):
    """The face alone, a young one half as large as a grown one."""
    wide = eyes[1][2]-eyes[0][0]
    x, y, half = (eyes[0][0]+eyes[1][2])//2, (eyes[0][1]+eyes[0][3])//2, round(wide*1.05)
    side = TILE//2 if young else TILE
    face = still.crop((x-half, y-half, x+half, y+half)).resize((side, side), Image.Resampling.LANCZOS)
    tile = Image.new('RGB', (TILE, TILE), preview.REVIEW_BG)
    tile.paste(face, ((TILE-side)//2, (TILE-side)//2))
    return tile


def main(folder):
    folder.mkdir(parents=True, exist_ok=True)
    args = SimpleNamespace(size=SIZE, view=VIEW, node='node')
    emotes = preview.read(ROOT/'standards/yukkuri-library/emotes/assembled/emotes.json')['emotes']
    today = next(e for e in emotes if e['id'] == 'sweat')
    with Image.open(ROOT/'standards/yukkuri-library/emotes/assembled/sweat.png') as known:
        temple = known.convert('RGBA')
    sheets = {name: Image.new('RGB', (TILE*3*len(FACES)+20*(len(FACES)-1), TILE*4), preview.REVIEW_BG) for name in TAKES}
    with tempfile.TemporaryDirectory(dir=folder) as stage:
        camera = {}
        for line, (model, scale) in enumerate([('reimu', None), ('marisa', None), ('remilia', None), ('reimu', .4)]):
            stills, seen = preview.face_stills(model, FACES+['neutral', 'blank_confused'], args, Path(stage), scale, camera.get(model) if scale else None)
            camera.setdefault(model, seen)
            eyes = preview.eye_boxes(stills['neutral'], stills['blank_confused'])
            for name, take in TAKES.items():
                for column, face in enumerate(FACES):
                    left = column*(TILE*3+20)
                    for k, picture in enumerate((stills[face], marked(stills[face], temple, today, eyes), marked(stills[face], icon(take), take, eyes))):
                        sheets[name].paste(cut(picture, eyes, scale), (left+k*TILE, line*TILE))
    for name, sheet in sheets.items():
        sheet.save(folder/f'{name}.png')


if __name__ == '__main__':
    main(Path(sys.argv[1]))
