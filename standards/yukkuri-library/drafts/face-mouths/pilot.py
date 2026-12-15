"""Preview the opening gasp on three temporary atlases, including Remilia’s fangs."""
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
from faces import boxes, with_fangs

MODELS = ('reimu', 'marisa', 'remilia')
NORMAL, CLOSE = .2, .25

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


def build(work):
    for model in MODELS:
        mesh = read_json(preview.ASSETS / 'yukkuri' / f'{model}.json')
        name = f'{model}/afraid.png'
        with Image.open(preview.ASSETS / 'textures/entity' / name) as image:
            atlas = image.convert('RGBA')
        tile = with_fangs(GASP, 4, 3) if model == 'remilia' else GASP
        assert tile.size == SLOT_SIZES['face_mouth']
        assert {c for _, c in tile.getcolors()} <= ALLOWED_SLOT_COLORS['face_mouth'] | {(0, 0, 0, 0)}
        x, y, right, bottom = boxes(mesh, atlas.width, exact=True)['face_mouth']
        atlas.paste(tile.resize((right-x, bottom-y), Image.Resampling.NEAREST), (x, y))
        (work / model).mkdir(exist_ok=True)
        atlas.save(work / name)


def main():
    tmp = ROOT / '.local/tmp'
    tmp.mkdir(parents=True, exist_ok=True)
    render = preview.render_strip

    def draft(args, stage, times, before=False):
        if not before:
            args.texture = work / args.model / 'afraid.png'
            if times == [CLOSE]:
                # preview.faces reuses this camera for the matching before frame.
                args.camera = [0, 4.2, -4.85, 4.9]
        return render(args, stage, times, before)

    with tempfile.TemporaryDirectory(dir=tmp) as folder:
        work = Path(folder)
        build(work)
        sys.argv = ['scripts/preview.py', 'faces', 'face-afraid-r7', '--model', *MODELS,
                    '--before-rev', 'origin/main', '--size', '420', '420', '--view', '0', '5',
                    '--title', '受惊瞬间 · 灵梦、魔理沙与蕾米莉亚',
                    '--pair', f'受惊瞬间 · 全身|idle|afraid|afraid|{NORMAL}',
                    '--pair', f'受惊瞬间 · 近景|idle|afraid|afraid|{CLOSE}',
                    '--decision', '受惊瞬间：舌头是否协调？捕食种的虎牙拆分是否自然？',
                    *sys.argv[1:]]
        with patch.object(preview, 'render_strip', draft):
            return preview.main()


if __name__ == '__main__':
    sys.exit(main())
