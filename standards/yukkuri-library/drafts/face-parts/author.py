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
    # Lips pushed out: four pixels wide, in the middle.
    'mouth.pout_lips': mouth(4, '......WW......', '.....WSSW.....', '......WW......'),
    # "Eh?": a small open mouth, narrow above and round below, no corner sticks out.
    'mouth.eh': mouth(3, '......WW......', '.....WMMW.....', '....WMMMMW....', '....WMTTMW....', '.....WWWW.....'),
    'mouth.eh_small': mouth(3, '......WW......', '.....WMMW.....', '.....WMMW.....', '......WW......'),
    # The standard eye with a small glint: it hangs on one thing, and is still alive.
    'eye.small_glint': eye(2, '......AAA......', '.....ACCCA.....', '....ACBBCCA....', '...ACCBBCCCA...', '...ACCCCCCCA...', '...ACCCCCCCA...',
                           '...ACCCCCCCA...', '....ACCCCDA....', '.....EEEEA.....', '......AAA......'),
}
# Pairs of parts that differ from side to side.
PAIRS = {'brow.one_up': ('brow.worry_calm', 'brow.perked')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect)
FACES = {
    'pout_small': ('噘着小嘴', '嘴缩小了，只有四格宽，正在脸中间；眉毛压低。', 'neutral', 'angry_strong', 'normal', 'none', 'pout_lips', 'none'),
    'pout_look_away': ('噘着小嘴，不看你', '同一张小嘴，眼睛扭开，脸憋红了。', 'peek', 'angry_strong', 'flush', 'none', 'pout_lips', 'none'),
    'eh': ('诶？', '去掉了三角的尖角：上面窄、下面圆的小嘴。', 'peek', 'one_up', 'normal', 'none', 'eh', 'none'),
    'eh_small': ('诶？嘴更小', '嘴再小一圈，只张一条小圆缝。', 'peek', 'one_up', 'normal', 'none', 'eh_small', 'none'),
    'starved_dazed': ('盯得发直', '眼睛留着一点亮光，脸上还有血色，只是盯住不动，口水拉成一条线。', 'small_glint', 'worry_tall_calm', 'normal', 'none', 'slack_wet', 'thread'),
    'starved_listless': ('饿得没精神', '去掉了眼睛下面的黑影：眼皮耷拉下来，嘴合不上。', 'downcast', 'worry_tall_calm', 'none', 'none', 'slack_wet', 'drop'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'r4': [
        ('噘嘴赌气', '抢床输了、不给它吃，不服气，噘着嘴生闷气。小脾气，不是真发火。', 'down_angry', ['pout_small', 'pout_look_away']),
        ('咦，人呢', '回头数孩子，发现少了一个：还没着急，只是对不上数。', 'look_down', ['eh', 'eh_small']),
        ('饿得眼发直', '饿到极点，看着吃的。已通过的“翻白眼”用在最重的时候，这两张用在那之前。', 'open_drool', ['starved_dazed', 'starved_listless']),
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
