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
    # Down and in: both eyes on its own mouth. The outline of eye.downcast, the white above and on the outside.
    'eye.at_mouth_l': eye(2, '.....AAAAA.....', '....ABBBBBA....', '...ABBBBBBBA...', '...ABBCCCCCA...', '...ABCBBCCCA...', '...ABCCCCCCA...', '...ABCCCCCCA...', '...ABCCCCCDA...', '....AEEEEEA....', '.....AAAAA.....'),
    'eye.at_mouth_r': eye(2, '.....AAAAA.....', '....ABBBBBA....', '...ABBBBBBBA...', '...ACCCCCBBA...', '...ACBBCCCBA...', '...ACCCCCCBA...', '...ACCCCCCBA...', '...ACCCCCDBA...', '....AEEEEEA....', '.....AAAAA.....'),
    # The word is out: a small round hole that opened by itself, or both lips sucked in, too late.
    'mouth.blurt': mouth(3, '.....WWWW.....', '....WMMMMW....', '....WMMMMW....', '....WMTTMW....', '.....WWWW.....'),
    'mouth.clamped': mouth(4, '....W....W....', '....WWWWWW....', '....W....W....'),
    # A voice that is gone: open and slack, both lips quiver.
    'mouth.rasp': mouth(3, '....AAA.......', '...AMMMAAAA...', '...AMMMMMMMA..', '..AMMTTTTMMA..', '..AMAATTAAMA..', '..AA..AA..AA..'),
    # The corners are pulled up, the line between them shakes; or a stiff grin on clenched teeth.
    'mouth.tremble_smile': mouth(3, '.W..........W.', '.W..WW..WW..W.', '..WW..WW..WW..'),
    'mouth.tooth_smile': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WBBBBBBBBW..', '..WWWWWWWWWW..'),
    # Both rows of teeth shut, the corners down: the words come through them.
    'mouth.teeth': mouth(3, '....WWWWWW....', '...WBBBBBBW...', '..WWWWWWWWWW..', '..WBBBBBBBBW..', '..WWWWWWWWWW..'),
}
# Mouths that show teeth but not the inside: how a predator wears them, the fangs over the lower lip.
FANGS = {
    'mouth.tooth_smile': mouth(3, '.WW........WW.', '..WWWWWWWWWW..', '..WBBBBBBBBW..', '..WWBWWWWBWW..', '....W....W....'),
    'mouth.teeth': mouth(3, '....WWWWWW....', '...WBBBBBBW...', '..WWWWWWWWWW..', '..WBBBBBBBBW..', '..WWBWWWWBWW..', '....W....W....'),
}
# Pairs of parts that differ from side to side.
PAIRS = {'eye.at_mouth': ('eye.at_mouth_l', 'eye.at_mouth_r')}
# id: (label, what it says, eye, brow, blush, tear, mouth, effect[, the mark it keeps at the temple])
FACES = {
    'blurted_look': ('低头盯着自己的嘴', '两只眼一起往下盯着自己的嘴，嘴还张着：刚才是谁在说话？', 'at_mouth', 'soft_tall_calm', 'normal', 'none', 'blurt', 'none'),
    'blurted_clamp': ('赶紧把嘴抿住', '话已经出口了，才把两片嘴唇抿进去，脸红、冒汗。', 'neutral', 'worry_tall_strong', 'flush', 'none', 'clamped', 'none', 'sweat'),
    'hoarse_open': ('眼皮撑不住，嗓子哑了', '哭得眼皮都塌了，嘴张着合不拢，嘴唇一直抖。', 'lid_heavy', 'worry_tall_strong', 'none', 'pool', 'rasp', 'none'),
    'hoarse_shut': ('闭着眼，哑着嗓子应', '眼睛睁不开了，眼泪直流，嘴还在跟着说。', 'sleep', 'worry_tall_strong', 'none', 'cry_stream', 'rasp', 'none'),
    'forced_smile_teary': ('含着泪硬笑', '嘴角使劲往上提，嘴唇抖成波浪，眼里含泪，脸发青。', 'neutral', 'worry_tall_strong', 'pallor', 'sheen', 'tremble_smile', 'none'),
    'forced_smile_teeth': ('吓坏了还咧着嘴', '眼睛吓得瞪圆，嘴硬咧开露着牙，笑得僵住了，脸发青。', 'wide_pinpoint_white', 'worry_tall_strong', 'pallor', 'none', 'tooth_smile', 'none'),
    'forced_smile_pain': ('疼得睁不开眼还在笑', '疼得两眼挤成一团，嘴角还往上提着发抖。', 'squeeze', 'worry_tall_strong', 'none', 'sheen', 'tremble_smile', 'none'),
    'through_teeth': ('瞪着眼，咬牙挤出来', '眼睛直瞪着对方，上下牙咬紧，脸气红了。', 'neutral', 'angry_strong', 'flush', 'none', 'teeth', 'none', 'vein'),
    'through_teeth_aside': ('斜着眼，咬牙挤出来', '眼皮压下来斜着瞟人，从牙缝里应一声。', 'side_lidded', 'angry_strong', 'normal', 'none', 'teeth', 'none', 'vein'),
}
# Page -> [(what is asked for, the scene, the face shown there now, the proposals[, the one form it is about])]. A proposal is a face, `face@degrees` with the body
# turned that far, or `face>face` for two beats after each other.
PAGES = {
    'greet': [
        ('说完被自己的嘴吓一跳', '有人打招呼，它没想应，嘴却自己先应了。', 'confused_small', ['blurted_look', 'blurted_clamp']),
        ('嗓子哑了还得应', '被人一遍遍打招呼，哭到没声了，嘴还停不下来。', 'squeezed_sob', ['hoarse_open', 'hoarse_shut']),
        ('又怕又疼，还得笑着应', '刚挨了打，或者怕得要命，还得赔着笑应一声。', 'afraid', ['forced_smile_teary', 'forced_smile_teeth', 'forced_smile_pain']),
        ('气得从牙缝里应', '正在气头上，不想理人，嘴还是应了。', 'angry', ['through_teeth', 'through_teeth_aside']),
    ],
}


def outputs():
    catalog = read_json(LIB/'expressions/parts/catalog.json')['parts']
    files, tiles = {}, {}
    for ident, rows in [*ART.items(), *((name+'/fangs', rows) for name, rows in FANGS.items())]:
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
        more = dict(mark=names[6]) if len(names) > 6 else {}
        if slots['mouth'] in FANGS:
            more['fang_mouth'] = part(slots['mouth']+'/fangs')
        parts = {f'face_{slot}_{side}': part(slots[slot], side[0]) for slot in ('eye', 'brow', 'blush', 'tear') for side in ('left', 'right')}
        parts |= dict(face_mouth=part(slots['mouth']), face_effect_mouth=part(slots['effect']))
        preset = dict(id=ident, label=label, about=about, recipe=dict(source='drafts/face-parts/author.py', **slots), parts=parts,
                      open_mouth=opens(slots['mouth']), status='draft', origin='project design', **more)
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
