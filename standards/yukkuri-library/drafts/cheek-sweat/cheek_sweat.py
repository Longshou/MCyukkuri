"""Drafts of the fine sweat of a nervous face, for the user's choice (second round).

The user on the first round (three large drops at the side of the face): 「挂在脸旁边，这种就像是一种尴尬或者无语的场景……它们是比较细小的汗滴挂在脸的下面，有点像你腮红那一块的地方」,
「你应该去研究网上这种紧张的画法」. How it is drawn by the authors we follow (wiki/art-references: ehentai EH02/006, EH33/003, EH23/005, images M09/002): one thin
hooked stroke, open above and round below, nothing but a glint inside, about half an eye high, LOW on the face below the blush and near its
edge; more fear is more of them (temple, both cheeks), never a larger one. One large drop beside the head means embarrassed or speechless.

`python cheek_sweat.py <folder>` writes one picture a take: the faces that would keep it on Reimu, Marisa, Remilia and a young Reimu,
without and with it. A chosen take is wired in as a mark of the face; what is not chosen is deleted.
"""
from pathlib import Path
from types import SimpleNamespace
import sys, tempfile
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.path.insert(0, str(ROOT/'scripts'))
import preview  # noqa: E402

INK = dict(x=(84, 124, 158), w=(236, 247, 250), y=(178, 214, 228))
# A drop: rows of face pixels. Its place counts from the outer upper corner of an eye outward and down, mirrored on the right side.
HOOK = ('x..', 'x..', 'xw.', 'xyx', '.x.')
SMALL = ('x..', 'xw.', 'xyx', '.x.')
TAKES = {
    'one': dict(about='腮红下面细细一滴', drops=[('left', HOOK, 1, 17)]),
    'two': dict(about='腮红下面一滴，另一边眼角外再一小滴', drops=[('left', HOOK, 1, 17), ('right', SMALL, 4, 4)]),
    'more': dict(about='两边脸颊都有，一共三滴，更紧张', drops=[('left', HOOK, 1, 17), ('left', SMALL, 5, 10), ('right', HOOK, 2, 15)]),
}
FACES = ['confused_small', 'anxious_wait', 'afraid']
SIZE, VIEW, TILE = (720, 720), [0, 5], 220


def marked(still, take, eyes):
    still, pixel = still.copy(), sum(e[2]-e[0] for e in eyes)/22
    for side, rows, outward, down in take['drops']:
        eye = eyes[side == 'right']
        for y, row in enumerate(rows):
            for x, c in enumerate(row):
                if c != '.':
                    left = eye[0]+(x-outward-2)*pixel if side == 'left' else eye[2]+(outward+1-x)*pixel
                    top = eye[1]+(down+y)*pixel
                    still.paste(INK[c], (round(left), round(top), round(left+pixel), round(top+pixel)))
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
    sheets = {name: Image.new('RGB', (TILE*2*len(FACES)+20*(len(FACES)-1), TILE*4), preview.REVIEW_BG) for name in TAKES}
    with tempfile.TemporaryDirectory(dir=folder) as stage:
        camera = {}
        for line, (model, scale) in enumerate([('reimu', None), ('marisa', None), ('remilia', None), ('reimu', .4)]):
            stills, seen = preview.face_stills(model, [*FACES, 'neutral', 'blank_confused'], args, Path(stage), scale, camera.get(model) if scale else None)
            camera.setdefault(model, seen)
            eyes = preview.eye_boxes(stills['neutral'], stills['blank_confused'])
            for name, take in TAKES.items():
                for column, face in enumerate(FACES):
                    left = column*(TILE*2+20)
                    for k, picture in enumerate((stills[face], marked(stills[face], take, eyes))):
                        sheets[name].paste(cut(picture, eyes, scale), (left+k*TILE, line*TILE))
    for name, sheet in sheets.items():
        sheet.save(folder/f'{name}.png')


if __name__ == '__main__':
    main(Path(sys.argv[1]))
