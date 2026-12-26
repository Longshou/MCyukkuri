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


# Part id -> rows. Both eyes take the same rows; a tear is mirrored for the right side. A predator gets the exporter's fangs in an open mouth.
ART = {
    # Lids that hang to the outer side, a dull iris with one small glint left in it.
    'eye.droop_l': eye(4, '........AAA....', '.....AAAPPPA...', '..AAAPPPPPPA...', '...APPDPPPPA...', '...APPPPPPPA...', '....AHHHHHA....', '.....AAAAA.....'),
    'eye.droop_r': eye(4, '....AAA........', '...APPPAAA.....', '...APPPPPPAAA..', '...APPPPDPPA...', '...APPPPPPPA...', '....AHHHHHA....', '.....AAAAA.....'),
    'mouth.limp': mouth(4, '.....WWWW.....', '....WMMMMW....', '....WMTTMW....', '.....WWWW.....'),
    # As large as an eye gets (eye.sparkle), nothing in it but the food.
    'eye.swirl': eye(1, '.....AAAAA.....', '....ACCCCCA....', '...ACBBBBBCA...', '..ACBCCCCCBCA..', '..ACBCBBBCBCA..', '..ACBCBCBCBCA..', '..ACBCBCCCBCA..', '..ACCBBBBBBCA..',
                     '...ACCCCCCCA...', '....AEEEEEA....', '.....AAAAA.....'),
    'eye.wide_dark': eye(1, '.....AAAAA.....', '....ABBCCCA....', '...ABBBBCCCA...', '..ACBBBBCCCCA..', '..ACBBBCCCCCA..', '..ACCCCCCCCCA..', '..ACCCCCCCCCA..', '..ACCCCCCCBCA..',
                         '...ACCCCCBCA...', '....AEEEEEA....', '.....AAAAA.....'),
    'mouth.ravenous': mouth(1, '.AAAAAAAAAAAA.', '.AMMMMMMMMMMA.', '.AMMMMMMMMMMA.', '.AMMTTTTTTMMA.', '.AUTTLTTTTTUA.', '.OUTTTTTTTTUO.', '..AAATTTTAAA..', '.....ATTA.....', '......AA......'),
    'effect.flood': grid(14, 11, 4, '.O..........O.', 'OUO........OUO', 'OUO........OUO', 'OBO........OUO', '.O.........OBO', '............O.'),
    # eye.peek turned to the other side.
    'eye.peek_back': eye(2, '......AAA......', '.....ACCCA.....', '....ACBBCCA....', '...ACBBCCBBA...', '...ACCCCCBBA...', '...ACCCCCBBA...', '...ACCCCCCBA...', '....ADCCCCA....', '.....AEEEE.....', '......AAA......'),
}
# Pairs of parts that differ from side to side.
PAIRS = {'eye.droop': ('eye.droop_l', 'eye.droop_r')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    'hungry_listless': ('饿得没精神', '眼皮往下耷拉，眼里只剩一点小光，嘴松松地张着。', 'droop', 'worry_calm', 'normal', 'none', 'limp', 'none'),
    'hungry_crazed': ('见了吃的，饿疯了', '眼睛转成圈，大张着嘴，舌头伸出来，口水从两边往下淌。', 'swirl', 'angry_strong', 'normal', 'none', 'ravenous', 'flood'),
    'hungry_greedy': ('见了吃的，激动坏了', '眼睛瞪到最大，同样张着大嘴淌口水。', 'wide_dark', 'angry_strong', 'normal', 'none', 'ravenous', 'flood'),
    # Two halves of one look round: the eyes go ahead of the head.
    'search_here': ('四处找', '焦急的脸，眼睛先往要看的那边转。', 'peek_back', 'worry_calm', 'normal', 'none', 'waver', 'none'),
    'search_there': ('四处找', '转向另一边。', 'peek', 'worry_calm', 'normal', 'none', 'waver', 'none'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'r6': [('很饿，没东西吃', '饿了很久，周围什么吃的都看不到。', 'teary', ['hungry_listless']),
           ('很饿，看见吃的', '饿了很久，忽然看见吃的。', 'open_drool', ['hungry_crazed', 'hungry_greedy'])],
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
