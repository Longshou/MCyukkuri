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
    # The upside-down triangle of mouth.angry, in the middle of the face and without the needle at its tip.
    'mouth.pout_triangle': mouth(3, '......WW......', '.....W..W.....', '....W....W....', '...W......W...'),
    # A small open mouth, both corners pulled down: a first worry.
    'mouth.worry_open': mouth(3, '.....WWWW.....', '....WMMMMW....', '...WMMWWMMW...', '...WWW..WWW...'),
    'mouth.gape_wet': mouth(2, '....AAAAAA....', '...AMMMMMMA...', '...AMMMMMMA...', '...AMTTTTMA...', '...ATTTTUTA...', '....AATTUA....', '......AAUO....'),
    # eye.listen and eye.peek turned to the other side.
    'eye.listen_back': eye(2, '......AAA......', '.....ACCBA.....', '....ACCCBBA....', '...ACCCBCBBA...', '...ACCCCCBBA...', '...ACCCCCBBA...',
                           '...ABCCCBBBA...', '....ABEEEBA....', '.....BBBBB.....', '......AAA......'),
    'eye.peek_back': eye(2, '......AAA......', '.....ACCCA.....', '....ACBBCCA....', '...ACBBCCBBA...', '...ACCCCCBBA...', '...ACCCCCBBA...',
                         '...ACCCCCCBA...', '....ADCCCCA....', '.....AEEEE.....', '......AAA......'),
}
# Pairs of parts that differ from side to side: both eyes on one thing before the nose.
PAIRS = {'eye.fixed_before': ('eye.peek', 'eye.peek_back')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    'pout_triangle': ('倒三角嘴，修过', '还是原来那张倒三角嘴，只修了嘴：挪到脸正中，尖顶改钝，两边一样长。', 'downcast', 'angry_strong', 'normal', 'none', 'pout_triangle', 'none'),
    'where_gone': ('人呢？有点慌', '眼珠转到一边去找，眉头皱起，脸上没了血色，嘴角往下张开。', 'listen', 'knit_calm', 'none', 'none', 'worry_open', 'none'),
    'where_gone_back': ('先看一边', '同一张脸，两拍：先看一边没有，再转去看另一边。', 'listen_back', 'knit_calm', 'none', 'none', 'worry_open', 'none'),
    'starved_locked': ('眼睛被食物勾住', '两只眼都盯住鼻子前面那一点，挪不开；脸发青，口水拉成一条线。亮光还在，不吓人。', 'fixed_before', 'worry_tall_calm', 'pallor', 'none',
                       'slack_wet', 'thread'),
    'starved_gaping': ('勾住了，嘴也合不上', '同样挪不开眼，嘴张大了等着，口水往下淌。', 'fixed_before', 'worry_tall_calm', 'pallor', 'none', 'gape_wet', 'drop_low'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'r5': [
        ('噘嘴赌气', '抢床输了、不给它吃，不服气，噘着嘴生闷气。小脾气，不是真发火。', 'down_angry', ['pout_triangle']),
        ('咦，人呢', '回头数孩子，发现少了一个：想不通，也开始担心，四处找。', 'look_down', ['where_gone', 'where_gone_back>where_gone']),
        ('饿得眼发直', '饿到极点，盯着吃的，什么都听不进去。', 'open_drool', ['starved_locked', 'starved_gaping']),
    ],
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
