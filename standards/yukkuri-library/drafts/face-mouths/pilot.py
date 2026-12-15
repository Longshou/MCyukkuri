"""Draw the four candidate tiles for the two pilot atlases only."""
from pathlib import Path
import sys
import tempfile
from unittest.mock import patch

from PIL import Image

LIB = Path(__file__).resolve().parents[2]
ROOT = LIB.parents[1]
sys.path[:0] = [str(ROOT / 'scripts'), str(LIB / 'tools'), str(LIB / 'expressions/derived')]
import preview
from face_palette import ALLOWED_SLOT_COLORS, SLOT_SIZES, draw_grid, read_json
from faces import boxes

MODELS = ('reimu', 'marisa')

# A tight double bend pinches the lip seam in the middle. Keep it closed.
PRESSED = draw_grid([
    '..............',
    '..............',
    '..............',
    '..............',
    '....WW..WW....',
    '...W..WW..W...',
    '..............',
    '..............',
    '..............',
    '..............',
    '..............',
    '..............',
])

# Keep the two trembling peaks of the opening gasp. The tongue rests against
# the lower lip, with a strip of cavity still visible at either corner.
GASP = draw_grid([
    '..............',
    '..............',
    '....WW..WW....',
    '...WMMWWMMW...',
    '..WMMMMMMMMW..',
    '..WMMTTTTMMW..',
    '..WMTTTTTTMW..',
    '...WWWWWWWW...',
    '..............',
    '..............',
    '..............',
    '..............',
])

# Both eyes glance the same way. Keep the neutral contour and lower reflection,
# with the white confined to the side and a separate catchlight on the iris.
PEEK = draw_grid([
    '...............',
    '...............',
    '......AAA......',
    '.....ACCCA.....',
    '....ACCBBCA....',
    '...ABBCCBBCA...',
    '...ABBCCCCCA...',
    '...ABBCCCCCA...',
    '...ABCCCCCCA...',
    '....ACCCCDA....',
    '.....EEEEA.....',
    '......AAA......',
])


def tiles():
    sibling = read_json(LIB / 'expressions/presets/mouth_full.json')
    with Image.open(LIB / sibling['parts']['face_mouth']) as image:
        full = image.convert('RGBA')
    return {'pursed': {'face_mouth': PRESSED}, 'afraid': {'face_mouth': GASP},
            'mouth_full_worried': {'face_mouth': full},
            'shy_peek': {'face_eye_left': PEEK, 'face_eye_right': PEEK}}


def build(work):
    for model in MODELS:
        mesh = read_json(preview.ASSETS / 'yukkuri' / f'{model}.json')
        for face, changes in tiles().items():
            name = f'{model}/{face}.png'
            with Image.open(preview.ASSETS / 'textures/entity' / name) as image:
                atlas = image.convert('RGBA')
            slots = boxes(mesh, atlas.width, exact=True)
            for slot, tile in changes.items():
                assert tile.size == SLOT_SIZES[slot]
                assert {c for _, c in tile.getcolors()} <= ALLOWED_SLOT_COLORS[slot] | {(0, 0, 0, 0)}
                x, y, right, bottom = slots[slot]
                atlas.paste(tile.resize((right-x, bottom-y), Image.Resampling.NEAREST), (x, y))
            (work / model).mkdir(exist_ok=True)
            atlas.save(work / name)


def main():
    tmp = ROOT / '.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)
    render = preview.render_strip

    def draft(args, stage, times, before=False):
        if not before:
            args.texture = work / args.model / f'{args.face}.png'
        return render(args, stage, times, before)

    with tempfile.TemporaryDirectory(dir=tmp) as folder:
        work = Path(folder)
        build(work)
        sys.argv = ['scripts/preview.py', 'faces', 'face-mouths-r6', '--model', *MODELS,
                    '--before-rev', 'origin/main', '--size', '420', '420', '--view', '0', '5',
                    '--title', '嘴型与偷看眼神 · 第六轮（灵梦、魔理沙）',
                    '--pair', '睁眼抿嘴|idle|pursed|pursed',
                    '--decision', '小嘴能看出上下唇抿紧、正在用力吗？',
                    '--pair', '受惊瞬间|idle|afraid|afraid|0.2',
                    '--decision', '张嘴受惊的第一拍，舌头是否连成一片，自然地贴着下唇？',
                    '--pair', '焦急含食|idle|mouth_full_worried|mouth_full_worried',
                    '--decision', '去掉左下斜线后，嘴型和普通含食是否一致，焦急感还在吗？',
                    '--pair', '害羞偷看|idle|shy_peek|shy_peek',
                    '--decision', '眼白收在侧边后，眼睛是否和其他表情画法一致，看得出在偷看吗？',
                    *sys.argv[1:]]
        with patch.object(preview, 'render_strip', draft):
            return preview.main()


if __name__ == '__main__':
    sys.exit(main())
