"""Draft faces waiting for the user's choice (preview.py faces takes their ids like any face).

ART holds the new parts on the standard grids (tools/face_palette.py keys), FACES one recipe per face from part ids: `eye.neutral`
and the like come from expressions/parts/catalog.json, the others from ART. The rules they follow are in EXPRESSION-SYSTEM.md: the
eye keeps the outline of eye.neutral, the mouth and the brows carry the feeling.
A chosen face moves to the standard set, its parts to expressions/parts; what is not chosen is deleted.

    python standards/yukkuri-library/drafts/face-parts/author.py [--check | --pairs PAGE]   # --pairs prints a page's --pair arguments
"""
from pathlib import Path
import argparse, json, sys

HERE = Path(__file__).resolve().parent
LIB = HERE.parents[1]
sys.path.insert(0, str(LIB/'tools'))
from face_palette import PALETTE, draw_grid, encode_part, mirror_lr, read_json  # noqa: E402


def grid(width, height, start, *rows):
    return ['.'*width]*start + list(rows) + ['.'*width]*(height-start-len(rows))


def eye(start, *rows): return grid(15, 12, start, *rows)
def mouth(start, *rows): return grid(14, 12, start, *rows)
def tear(start, *rows): return grid(15, 16, start, *rows)


# Part id -> rows. Both eyes take the same rows, PAIRS says otherwise; a tear is mirrored for the right side. A predator gets the exporter's fangs in an open mouth.
ART = {
    # Awaiting a birth: lifted to the child, the light high in the eye, a spark of gold under it.
    'eye.await': eye(2,
        '......AAA......',
        '.....ABBBA.....',
        '....ABBBBBA....',
        '...ACBBBBBCA...',
        '...ACCBBBCCA...',
        '...ACCCCCYCA...',
        '...ACYCCYBYA...',
        '....ACCCCYA....',
        '.....EEEEA.....',
        '......AAA......'),
    'eye.await_wet': eye(2,
        '......AAA......',
        '.....ABBBA.....',
        '....ABBBBBA....',
        '...ACBBBBBCA...',
        '...ACCBBBCCA...',
        '...ACCCCCCCA...',
        '...ACCCCCBBA...',
        '....ACBCCBA....',
        '.....EEEEA.....',
        '......AAA......'),
    # The breath held, the smile already in the corners.
    'mouth.held_smile': mouth(3,
        '..W........W..',
        '..WW......WW..',
        '....WWWWWW....'),
    # A smile that trembles.
    'mouth.moved_smile': mouth(3,
        '..W........W..',
        '..WW..WW..WW..',
        '....WW..WW....'),
    # Wet along the lower lid only: it does not run.
    'tear.brim': tear(3,
        '...O.......O...',
        '...OBUUUUUBO...',
        '.....OOOOO.....'),
}
# Pairs of parts that differ from side to side.
PAIRS = {}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    'birth_await': ('屏息盼着', '抬眼望着就要出生的孩子，眼里发光，抿着嘴忍不住笑', 'await', 'soft_tall_calm', 'happy', 'none', 'held_smile', 'none'),
    'birth_await_moved': ('盼得眼眶湿了', '抬眼望着孩子，眼底一汪亮光，笑得嘴唇发颤', 'await_wet', 'worry_calm', 'happy', 'brim', 'moved_smile', 'none'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
}


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in ART.items():
        image = draw_grid(rows, PALETTE)
        for side, im in (('l', image), ('r', mirror_lr(image) if ident.startswith('tear.') else image)):
            name, data = encode_part(im)
            path = 'drafts/face-parts/parts/'+Path(name).name
            files[LIB/path] = data
            tiles[ident, side] = path

    def part(ident, side='l'):
        if ident in PAIRS:
            return part(PAIRS[ident][side == 'r'], side)
        if (ident, side) in tiles:
            return tiles[ident, side]
        stems = catalog[ident]['files']
        return f'expressions/parts/{stems[-1 if side == "r" else 0]}.png'

    def opens(ident):
        """New mouths that show the inside: predators get their fangs in them."""
        return ident in ART and any('M' in row for row in ART[ident])

    for ident, (label, about, *names) in FACES.items():
        slots = {slot: f'{slot}.{name}' for slot, name in zip(('eye', 'brow', 'blush', 'tear', 'mouth', 'effect'), names)}
        parts = {f'face_{slot}_{side}': part(slots[slot], side[0]) for slot in ('eye', 'brow', 'blush', 'tear') for side in ('left', 'right')}
        parts |= dict(face_mouth=part(slots['mouth']), face_effect_mouth=part(slots['effect']))
        preset = dict(id=ident, label=label, about=about, recipe=dict(source='drafts/face-parts/author.py', **slots), parts=parts,
                      open_mouth=opens(slots['mouth']), status='draft', origin='project design')
        files[HERE/'presets'/(ident+'.json')] = (json.dumps(preset, ensure_ascii=False, indent=2)+'\n').encode()
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--pairs', choices=PAGES)
    args = parser.parse_args()
    if args.pairs:
        sys.stdout.reconfigure(encoding='utf-8')
        print('\n'.join(f'{name} / {scene}|idle|{now}|{",".join(proposals)}'+(f'|{own[0]}' if own else '') for name, scene, now, proposals, *own in PAGES[args.pairs]))
        sys.exit()
    files = outputs()
    present = {p for folder in ('parts', 'presets') for p in (HERE/folder).glob('*.*')}
    if args.check:
        assert present == set(files) and all(p.read_bytes() == data for p, data in files.items()), 'Outdated draft faces'
    else:
        for path in present-set(files):
            path.unlink()
        for path, data in files.items():
            path.parent.mkdir(exist_ok=True)
            path.write_bytes(data)
    print(f'{len(FACES)} draft faces', 'verified' if args.check else 'written')
